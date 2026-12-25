/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** B8b: типизированные причины отказа моста TenVault (без секретов и деталей). */
enum class TenVaultBridgeFailure {
    DENIED,
    LOCKED,
    NO_VAULT,
    RATE_LIMITED,
    EMPTY,
    UNAVAILABLE,
    PROTOCOL,
    BAD_REQUEST,
}

/** B8b: ошибка запроса аренды. [detail] — только короткий технический код, никогда не секрет. */
class TenVaultBridgeException(val failure: TenVaultBridgeFailure, val detail: String? = null) :
    Exception("tenvault-bridge:" + failure.name + (detail?.let { ":" + it } ?: ""))

/**
 * B8b: клиент моста Limes → TenVault (manual Binder, протокол [TenVaultBridgeProtocol]).
 *
 * Что делает:
 *  - [resolve] ищет службу с action `ru.tenlux.tenvault.action.BRIDGE`, подписанную
 *    PIN-сертификатом TenVault (`27e03e9d…`, release-ключ TenVault — Limes и TenVault
 *    подписаны РАЗНЫМИ ключами, см. `B8B-PINNED-CERT-240.md`), либо (legacy) тем же
 *    сертификатом, что и Limes; предпочитает боевой пакет `ru.tenlux.tenvault`, иначе
 *    side-by-side тестовый пакет (`ru.tenlux.tenvault.b8bpin` / `.b8btest`);
 *  - [requestLease] асинхронно биндится и в фоновом потоке выполняет blocking-транзакцию
 *    REQUEST_LEASE: TenVault показывает своё подтверждение, после «Разрешить» возвращает
 *    аренду; результат проверяется [TenVaultLeasePolicy] и приходит в callback на main thread;
 *  - [revokeLease] best-effort отзывает аренду в TenVault (после подстановки/уходе/истечении);
 *  - пароли/дек/мастер-пароль не логируются; в запросе уходит только origin, случайный
 *    requestId и имя пакета Limes.
 */
class TenVaultBridgeClient(context: Context) {
    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Есть ли на устройстве подходящий (pin TenVault / та же подпись) TenVault с bridge-сервисом. */
    fun isAvailable(): Boolean = resolve(appContext) != null

    /**
     * Запросить аренду учётных данных строго для [origin]. Callback вызывается один раз на
     * main thread. Секреты приходят только в успешном [CredentialLease] и только после
     * явного подтверждения в TenVault.
     */
    fun requestLease(activity: Activity, origin: String, callback: (Result<CredentialLease>) -> Unit) {
        val canonical = PasswordOrigins.httpsOrigin(origin)
        if (canonical == null) {
            callback(Result.failure(TenVaultBridgeException(TenVaultBridgeFailure.BAD_REQUEST, "origin")))
            return
        }
        val component = resolve(appContext)
        if (component == null) {
            callback(Result.failure(TenVaultBridgeException(TenVaultBridgeFailure.UNAVAILABLE, "no_service")))
            return
        }
        val requestId = UUID.randomUUID().toString()
        val delivered = AtomicBoolean(false)
        val connRef = arrayOfNulls<ServiceConnection>(1)
        val finish: (Result<CredentialLease>) -> Unit = { result ->
            if (delivered.compareAndSet(false, true)) {
                connRef[0]?.let { c ->
                    try {
                        appContext.unbindService(c)
                    } catch (_: Exception) {
                    }
                }
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    callback(result)
                } else {
                    mainHandler.post { callback(result) }
                }
            }
        }
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                if (service == null) {
                    finish(Result.failure(TenVaultBridgeException(TenVaultBridgeFailure.UNAVAILABLE, "null_binder")))
                    return
                }
                // Binder transaction is blocking while TenVault waits for the user's explicit
                // confirmation; never run it on the main thread.
                Thread({
                    val result = try {
                        transactRequest(service, canonical, requestId)
                    } catch (e: TenVaultBridgeException) {
                        Result.failure(e)
                    } catch (_: Exception) {
                        Result.failure(TenVaultBridgeException(TenVaultBridgeFailure.UNAVAILABLE, "transact"))
                    }
                    finish(result)
                }, "tenvault-lease").start()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                finish(Result.failure(TenVaultBridgeException(TenVaultBridgeFailure.UNAVAILABLE, "disconnected")))
            }

            override fun onNullBinding(name: ComponentName?) {
                finish(Result.failure(TenVaultBridgeException(TenVaultBridgeFailure.UNAVAILABLE, "null_binding")))
            }
        }
        connRef[0] = conn
        val bound = try {
            appContext.bindService(Intent(TenVaultBridgeProtocol.ACTION).setComponent(component), conn, Context.BIND_AUTO_CREATE)
        } catch (_: Exception) {
            false
        }
        if (!bound) {
            // Do not unbind a connection that was never established; finish() tolerates it.
            connRef[0] = null
            finish(Result.failure(TenVaultBridgeException(TenVaultBridgeFailure.UNAVAILABLE, "bind_failed")))
        }
    }

    /** Best-effort отзыв аренды в TenVault (id аренды не секретен). Ошибки игнорируются. */
    fun revokeLease(leaseId: String) {
        if (leaseId.isEmpty() || leaseId.length > TenVaultBridgeProtocol.MAX_ID_CHARS) return
        val component = resolve(appContext) ?: return
        val selfRef = arrayOfNulls<ServiceConnection>(1)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                if (service == null) return
                Thread({
                    val data = Parcel.obtain()
                    val reply = Parcel.obtain()
                    try {
                        data.writeInterfaceToken(TenVaultBridgeProtocol.DESCRIPTOR)
                        data.writeInt(TenVaultBridgeProtocol.PROTOCOL_VERSION)
                        data.writeString(appContext.packageName)
                        data.writeString(leaseId)
                        service.transact(TenVaultBridgeProtocol.TRANSACT_REVOKE_LEASE, data, reply, 0)
                    } catch (_: Exception) {
                    } finally {
                        data.recycle()
                        reply.recycle()
                        mainHandler.post {
                            selfRef[0]?.let { c ->
                                try {
                                    appContext.unbindService(c)
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                }, "tenvault-revoke").start()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                selfRef[0]?.let { c ->
                    try {
                        appContext.unbindService(c)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        selfRef[0] = conn
        try {
            appContext.bindService(Intent(TenVaultBridgeProtocol.ACTION).setComponent(component), conn, Context.BIND_AUTO_CREATE)
        } catch (_: Exception) {
            selfRef[0] = null
        }
    }

    private fun transactRequest(service: IBinder, origin: String, requestId: String): Result<CredentialLease> {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(TenVaultBridgeProtocol.DESCRIPTOR)
            data.writeInt(TenVaultBridgeProtocol.PROTOCOL_VERSION)
            data.writeString(appContext.packageName)
            data.writeString(origin)
            data.writeString(requestId)
            if (!service.transact(TenVaultBridgeProtocol.TRANSACT_REQUEST_LEASE, data, reply, 0)) {
                return fail(TenVaultBridgeFailure.PROTOCOL, "no_reply")
            }
            reply.readException()
            val status = reply.readInt()
            if (status != TenVaultBridgeProtocol.STATUS_OK) {
                return Result.failure(TenVaultBridgeException(statusToFailure(status)))
            }
            val leaseId = reply.readString() ?: ""
            val ttlMs = reply.readLong()
            val expiresAtElapsedMs = reply.readLong()
            val replyOrigin = reply.readString() ?: ""
            val count = reply.readInt()
            if (count < 0 || count > TenVaultBridgeProtocol.MAX_ENTRIES) return fail(TenVaultBridgeFailure.PROTOCOL, "count")
            val items = ArrayList<TenVaultLeaseItem>(count)
            for (i in 0 until count) {
                val id = reply.readString() ?: ""
                val title = reply.readString() ?: ""
                val username = reply.readString() ?: ""
                val password = reply.readString() ?: ""
                val url = reply.readString() ?: ""
                items.add(TenVaultLeaseItem(id = id, title = title, username = username, password = password, url = url))
            }
            // Fail closed on any inconsistency between what we asked and what came back.
            if (replyOrigin != origin) return fail(TenVaultBridgeFailure.PROTOCOL, "origin")
            // Empty result is a valid "no entries for this origin" answer (status OK, zero entries).
            if (items.isEmpty()) return fail(TenVaultBridgeFailure.EMPTY)
            if (ttlMs <= 0L || ttlMs > TenVaultBridgeProtocol.LEASE_TTL_MS + TenVaultLeasePolicy.CLOCK_SKEW_MS) {
                return fail(TenVaultBridgeFailure.PROTOCOL, "ttl")
            }
            val grantedAtElapsedMs = expiresAtElapsedMs - ttlMs
            return TenVaultLeasePolicy.validateAndMap(
                originInput = origin,
                leaseId = leaseId,
                grantedAtElapsedMs = grantedAtElapsedMs,
                expiresAtElapsedMs = expiresAtElapsedMs,
                items = items,
                nowElapsedMs = SystemClock.elapsedRealtime(),
            )
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun fail(failure: TenVaultBridgeFailure, detail: String? = null): Result<CredentialLease> =
        Result.failure(TenVaultBridgeException(failure, detail))

    private fun statusToFailure(status: Int): TenVaultBridgeFailure = when (status) {
        TenVaultBridgeProtocol.STATUS_DENIED -> TenVaultBridgeFailure.DENIED
        TenVaultBridgeProtocol.STATUS_LOCKED -> TenVaultBridgeFailure.LOCKED
        TenVaultBridgeProtocol.STATUS_NO_VAULT -> TenVaultBridgeFailure.NO_VAULT
        TenVaultBridgeProtocol.STATUS_RATE_LIMITED -> TenVaultBridgeFailure.RATE_LIMITED
        TenVaultBridgeProtocol.STATUS_BAD_REQUEST -> TenVaultBridgeFailure.BAD_REQUEST
        else -> TenVaultBridgeFailure.UNAVAILABLE
    }

    companion object {
        /**
         * B8b pinned-cert (option b): SHA-256 сертификата release-подписи TenVault (lowercase hex).
         * Limes (`340eca92…`) и TenVault (`27e03e9d…`) подписаны разными ключами TenLux; этот пин —
         * якорь доверия Limes к сервису TenVault. Им подписаны боевой `ru.tenlux.tenvault` и
         * production-like side-by-side тестовый пакет `ru.tenlux.tenvault.b8bpin`. Источник:
         * `apksigner verify --print-certs` официального TenVault 0.1.14 и кандидатов B8a/B8b-pin
         * (`_private/tenvault-release.jks`, alias `tenvault`, DN `CN=TenLux, O=TenLux, C=RU`).
         * TenVault со своей стороны пинит сертификат Limes (`340eca92…`) в `TenVaultCallerPolicy`.
         */
        const val TENVAULT_RELEASE_CERT_SHA256: String =
            "27e03e9de5c0098f46ff597d4644a3fddf7241354c5477a9eb124f848fc7166a"

        /** Legacy side-by-side тестовый пакет B8b E2E (подписан ключом Limes, same-signer путь). */
        const val TENVAULT_LEGACY_SAME_SIGNER_TEST_PACKAGE: String = "ru.tenlux.tenvault.b8btest"

        /**
         * Чистый предикат доверия к подписи найденной bridge-службы (JVM-тест в
         * `TenVaultBackendTest`): принимаем пакет, подписанный PIN-сертификатом TenVault, ИЛИ
         * тем же сертификатом, что и Limes (legacy same-signer тестовый пакет / будущее
         * объединение ключей). Несколько подписантов дают comma-joined строку и не совпадут ни с
         * одним пином → отказ. Всё остальное отклоняется (fail-closed).
         */
        fun isTrustedBridgeSigner(candidateSignerDigest: String, ownSignerDigest: String): Boolean {
            val candidate = candidateSignerDigest.trim().lowercase()
            if (candidate.isEmpty()) return false
            if (candidate == TENVAULT_RELEASE_CERT_SHA256) return true
            val own = ownSignerDigest.trim().lowercase()
            return own.isNotEmpty() && candidate == own
        }

        /** Side-by-side тестовые пакеты (никогда не предпочитаются боевому `ru.tenlux.tenvault`). */
        fun isSideBySideTestPackage(packageName: String): Boolean =
            packageName == "ru.tenlux.tenvault.b8bpin" || packageName == TENVAULT_LEGACY_SAME_SIGNER_TEST_PACKAGE

        /** true, если на устройстве есть TenVault с bridge-сервисом, подписанным pin TenVault / как Limes. */
        fun isAvailable(context: Context): Boolean = resolve(context.applicationContext) != null

        /**
         * Находит bridge-сервис TenVault, подписанный PIN-сертификатом TenVault (`27e03e9d…`)
         * либо (legacy) тем же сертификатом, что и Limes. Предпочитает боевой пакет
         * `ru.tenlux.tenvault` с pin-подписью; затем любой другой пакет с pin-подписью
         * (production-like side-by-side `ru.tenlux.tenvault.b8bpin`); затем боевой пакет с
         * same-signer подписью; затем legacy same-signer тестовый пакет (`…b8btest`).
         *
         * Раньше требовалось `signer(candidate) == signer(Limes)`, что навсегда исключало
         * production TenVault с его собственным release-ключом; теперь якорь доверия — pin
         * сертификата TenVault (см. `B8B-PINNED-CERT-240.md`).
         */
        fun resolve(context: Context): ComponentName? {
            val pm = context.packageManager
            val own = signatureDigest(pm, context.packageName) ?: return null
            val services = try {
                pm.queryIntentServices(Intent(TenVaultBridgeProtocol.ACTION), 0)
            } catch (_: Exception) {
                null
            } ?: return null
            val candidates: List<Pair<ComponentName, String>> = services.mapNotNull { si ->
                val info = si.serviceInfo ?: return@mapNotNull null
                val cn = ComponentName(info.packageName, info.name)
                val other = signatureDigest(pm, cn.packageName) ?: return@mapNotNull null
                if (!isTrustedBridgeSigner(other, own)) return@mapNotNull null
                cn to other
            }
            val pinned = candidates.filter { it.second == TENVAULT_RELEASE_CERT_SHA256 }
            return pinned.firstOrNull { it.first.packageName == TenVaultBridgeProtocol.TENVAULT_PACKAGE }?.first
                ?: pinned.firstOrNull()?.first
                ?: candidates.firstOrNull { it.first.packageName == TenVaultBridgeProtocol.TENVAULT_PACKAGE }?.first
                ?: candidates.firstOrNull()?.first
        }

        /** SHA-256 отпечаток(и) подписи пакета (отсортированы, через запятую); null при ошибке. */
        private fun signatureDigest(pm: PackageManager, packageName: String): String? = try {
            @Suppress("DEPRECATION")
            val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signing = info.signingInfo
            val signers = signing?.apkContentsSigners ?: signing?.signingCertificateHistory
            if (signers == null || signers.isEmpty()) {
                null
            } else {
                val md = MessageDigest.getInstance("SHA-256")
                signers.map { sig ->
                    md.digest(sig.toByteArray()).joinToString("") { b -> "%02x".format(b) }
                }.sorted().joinToString(",")
            }
        } catch (_: Exception) {
            null
        }
    }
}
