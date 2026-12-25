/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.Context

/**
 * B8b: одна запись, пришедшая из TenVault по аренде. Только поля, нужные для подстановки в
 * веб-форму (минимум данных на проводе); `favorite`/`agent_allow`/`notes`/`updated_at` в
 * TenVault остаются и через мост не передаются (см. `B8B-TENVAULT-BACKEND-240.md`).
 */
data class TenVaultLeaseItem(
    val id: String,
    val title: String,
    val username: String,
    val password: String,
    val url: String,
)

/**
 * B8b: чистая (JVM-тестируемая) проверка аренды, полученной от TenVault, и отображение
 * TenVault-записей в [PasswordEntry] для существующего UI подстановки.
 *
 * Fail-closed: аренда принимается только если
 *  - [originInput] — канонический https-origin, а `leaseId` не пуст;
 *  - `grantedAtElapsedMs`/`expiresAtElapsedMs` согласованы: TTL не больше
 *    `LEASE_TTL_MS + CLOCK_SKEW_MS`, аренда ещё жива, выдана не в будущем;
 *  - записей от 1 до [TenVaultBridgeProtocol.MAX_ENTRIES];
 *  - КАЖДАЯ запись проходит [TenVaultOriginPolicy] для этого origin (пустой/битый/чужой URL
 *    или `android://` → вся аренда отклоняется, а не «частично подставляется»);
 *  - поля в пределах лимитов Limes, логин и пароль непустые (FILL_JS не должен затирать поле
 *    пустым логином).
 *
 * Отображение полей (явно, без потерь в хранилище — Limes ничего не пишет обратно):
 *  TenVault `id` → `PasswordEntry.id`; `title` → `title` (пусто → null); `login` → `username`;
 *  `password` → `password`; `url` → `url` (исходный URL TenVault сохраняется как есть);
 *  `PasswordEntry.origin` → канонический запрошенный origin (ключ подстановки Limes);
 *  `createdAt`/`updatedAt` → 0 (TenVault Android v0.1.14 не отдаёт их в модели);
 *  `favorite`/`agent_allow`/`notes` не входят в PasswordEntry и не покидают TenVault.
 */
object TenVaultLeasePolicy {
    /** Допустимое превышение TTL на расхождение часов/округление (оба процесса — одни часы). */
    const val CLOCK_SKEW_MS = 5_000L
    /** Насколько «из будущего» может быть grantedAt (защита от подмены времени). */
    const val MAX_FUTURE_SKEW_MS = 2_000L

    fun validateAndMap(
        originInput: String?,
        leaseId: String?,
        grantedAtElapsedMs: Long,
        expiresAtElapsedMs: Long,
        items: List<TenVaultLeaseItem>,
        nowElapsedMs: Long,
    ): Result<CredentialLease> {
        val origin = PasswordOrigins.httpsOrigin(originInput) ?: return fail("origin")
        if (leaseId.isNullOrBlank() || leaseId.length > TenVaultBridgeProtocol.MAX_ID_CHARS) return fail("lease")
        if (grantedAtElapsedMs > nowElapsedMs + MAX_FUTURE_SKEW_MS) return fail("granted")
        val ttl = expiresAtElapsedMs - grantedAtElapsedMs
        if (ttl <= 0L || ttl > TenVaultBridgeProtocol.LEASE_TTL_MS + CLOCK_SKEW_MS) return fail("ttl")
        if (expiresAtElapsedMs <= nowElapsedMs) return fail("expired")
        if (items.isEmpty() || items.size > TenVaultBridgeProtocol.MAX_ENTRIES) return fail("count")

        val policyOrigin = TenVaultOriginPolicy.webOrigin(origin) ?: return fail("origin")
        val matched = TenVaultOriginPolicy.select(policyOrigin, items.map { it.url to it }, TenVaultBridgeProtocol.MAX_ENTRIES)
        // Defense in depth: TenVault already filters before its own take(5); Limes re-checks and
        // rejects the whole lease if even one returned entry does not strictly match the origin.
        if (matched.size != items.size) return fail("origin_mismatch")

        val entries = ArrayList<PasswordEntry>(items.size)
        for (item in items) {
            if (item.id.isEmpty() || item.id.length > TenVaultBridgeProtocol.MAX_ID_CHARS) return fail("id")
            if (item.username.isBlank() || item.username.length > TenVaultBridgeProtocol.MAX_LOGIN_CHARS) return fail("username")
            if (item.password.isEmpty() || item.password.length > TenVaultBridgeProtocol.MAX_PASSWORD_CHARS) return fail("password")
            if (item.username.any { it.isISOControl() }) return fail("username")
            if (item.title.length > TenVaultBridgeProtocol.MAX_TITLE_CHARS) return fail("title")
            if (item.url.length > TenVaultBridgeProtocol.MAX_URL_CHARS) return fail("url")
            entries.add(
                PasswordEntry(
                    id = item.id,
                    origin = origin,
                    username = item.username,
                    password = item.password,
                    title = item.title.takeIf { it.isNotBlank() },
                    url = item.url.takeIf { it.isNotBlank() },
                    createdAt = 0L,
                    updatedAt = 0L,
                ),
            )
        }
        return Result.success(
            CredentialLease(
                backendId = TenVaultBackend.ID,
                leaseId = leaseId!!,
                origin = origin,
                grantedAtElapsedMs = grantedAtElapsedMs,
                expiresAtElapsedMs = expiresAtElapsedMs,
                entries = entries,
            ),
        )
    }

    private fun fail(reason: String): Result<CredentialLease> =
        Result.failure(TenVaultBridgeException(TenVaultBridgeFailure.PROTOCOL, reason))
}

/**
 * B8b: TenVault как источник учётных данных для in-page автозаполнения Limes (гибрид C).
 *
 * Это НЕ второй локальный vault и НЕ «разблокировка всего TenVault в Limes»:
 *  - `unlock`/`seal`/`wipe` намеренно не реализованы ([PasswordException.BackendNotImplemented]):
 *    отдать в Limes весь расшифрованный список или DEK/мастер-пароль нельзя — это обошло бы
 *    контракт аренды. Поэтому [PasswordSession] по-прежнему привязан только к
 *    [LocalVaultBackend]; TenVault используется исключительно через [requestLease] в
 *    [PasswordBridge] и только при включённой настройке [PasswordBackendPrefs].
 *  - [requestLease] показывает подтверждение в самом TenVault (его Activity, FLAG_SECURE,
 *    точный origin + найденные записи) и получает короткоживущую (60 с) аренду строго для
 *    одного origin, не более 5 записей, прошедших [TenVaultOriginPolicy].
 *  - [releaseLease] отзывает аренду в TenVault (best-effort) и забывает ссылку на записи.
 *  - `hasVault` здесь означает «мост TenVault доступен на устройстве» (подписанный тем же
 *    сертификатом TenVault с bridge-сервисом); состояние хранилища (locked/unlocked/none)
 *    приходит только в ответе на запрос аренды.
 *  - Limes ничего не пишет в TenVault в этом срезе: сохранение/редактирование/импорт/экспорт/
 *    wipe остаются у локального хранилища и в режиме TenVault не используются.
 */
class TenVaultBackend(context: Context) : PasswordBackend {
    private val appContext: Context = context.applicationContext
    private val bridge = TenVaultBridgeClient(appContext)

    override val id: String = ID

    /** B8b: backend отдаёт только origin-аренды; весь vault через него не разблокируется. */
    override val originLeased: Boolean = true

    /** «Мост TenVault установлен и подписан тем же сертификатом» (не состояние vault). */
    override fun hasVault(): Boolean = bridge.isAvailable()

    /** TenVault сам показывает свою разблокировку; AndroidKeyStore-способы Limes тут не применимы. */
    override fun availableAuth(): VaultAuth? = null

    override fun unlock(activity: Activity, callback: (Result<UnlockedVault>) -> Unit) {
        callback(Result.failure(notImplemented()))
    }

    override fun seal(activity: Activity, auth: VaultAuth, entries: List<PasswordEntry>, callback: (Result<Unit>) -> Unit) {
        callback(Result.failure(notImplemented()))
    }

    override fun wipe() {
        throw notImplemented()
    }

    override fun requestLease(activity: Activity, origin: String, callback: (Result<CredentialLease>) -> Unit) {
        bridge.requestLease(activity, origin, callback)
    }

    override fun releaseLease(lease: CredentialLease) {
        bridge.revokeLease(lease.leaseId)
    }

    private fun notImplemented(): PasswordException.BackendNotImplemented =
        PasswordException.BackendNotImplemented(ID)

    companion object {
        /** Стабильный id backend'а для логов/диагностики и выбора хранилища. */
        const val ID = "tenvault"

        /** Есть ли на устройстве TenVault с bridge-сервисом, подписанный тем же сертификатом. */
        fun isAvailable(context: Context): Boolean = TenVaultBridgeClient.isAvailable(context)
    }
}
