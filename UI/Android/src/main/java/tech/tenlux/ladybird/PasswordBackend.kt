/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.Context
import java.io.File

/**
 * PW-137 (M1): способ аутентификации/ключ vault.
 *
 * BIOMETRIC  — сильная биометрия, ключ auth-per-use (timeout 0): каждое шифрование/расшифровка
 *              идёт только через BiometricPrompt.CryptoObject.
 * CREDENTIAL — биометрия ИЛИ PIN/графический ключ/пароль устройства; ключ разблокируется на 30 с
 *              после системного промпта (CryptoObject с DEVICE_CREDENTIAL не поддерживается).
 *
 * wire — значение поля `auth` в VaultEnvelope; alias — имя ключа в AndroidKeyStore.
 */
enum class VaultAuth(val wire: String, val alias: String) {
    BIOMETRIC("biometric", "ladybird.passwords.bio.v1"),
    CREDENTIAL("credential", "ladybird.passwords.cred.v1");

    companion object {
        fun fromWire(value: String?): VaultAuth? = entries.firstOrNull { it.wire == value }
    }
}

/**
 * Результат успешной разблокировки backend'ом.
 * auth == null — хранилища ещё нет (пустое, ключ не создан); иначе — способ из envelope.
 */
data class UnlockedVault(
    val auth: VaultAuth?,
    val entries: List<PasswordEntry>,
)

/**
 * B8b: короткоживущая аренда (lease) учётных данных для ОДНОГО origin, выданная после
 * явного подтверждения пользователя во владельце хранилища (TenVault).
 *
 * В отличие от [UnlockedVault] здесь НЕТ всего хранилища и нет ключей/DEK: только записи,
 * которые строго подходят к [origin] по политике [TenVaultOriginPolicy], не больше
 * [TenVaultBridgeProtocol.MAX_ENTRIES] штук. Записи живут в памяти Limes только до
 * [expiresAtElapsedMs]; после истечения TTL или [PasswordBackend.releaseLease] они
 * отбрасываются и больше не подставляются.
 *
 * [grantedAtElapsedMs]/[expiresAtElapsedMs] — значения `SystemClock.elapsedRealtime()`
 * (общие монотонные часы устройства для обоих процессов).
 */
data class CredentialLease(
    val backendId: String,
    val leaseId: String,
    val origin: String,
    val grantedAtElapsedMs: Long,
    val expiresAtElapsedMs: Long,
    val entries: List<PasswordEntry>,
) {
    /** Жива ли аренда в момент [nowElapsedMs] (монотонные часы). */
    fun isValidAt(nowElapsedMs: Long): Boolean =
        nowElapsedMs >= grantedAtElapsedMs && nowElapsedMs < expiresAtElapsedMs

    /** Остаток TTL в миллисекундах (0, если истекла/ещё не началась). */
    fun remainingMs(nowElapsedMs: Long): Long =
        if (!isValidAt(nowElapsedMs)) 0L else expiresAtElapsedMs - nowElapsedMs
}

/**
 * PW-137 (M1): контракт подключения хранилища паролей.
 *
 * Реализация сейчас одна — [LocalVaultBackend] (AndroidKeyStore + filesDir/passwords/vault.json).
 * PW-157 (M4): в [TenVaultBackend] лежит заглушка-контракт будущего подключения TenVault
 * (без сети/крипто; любой вызов бросает PasswordException.BackendNotImplemented). Настоящий
 * backend подключается сюда же без изменений PasswordSession/UI: backend отвечает за unlock
 * (аутентификация → расшифрованные записи), seal (шифрование → durable-запись) и wipe.
 * CRUD/поиск/экспорт/импорт живут над расшифрованным списком в PasswordSession/PasswordExport.
 *
 * Все callback'и вызываются на main thread (BiometricPrompt вызывает свои колбэки на mainExecutor).
 * Реализация не должна логировать пароли/plaintext.
 */
interface PasswordBackend {
    val id: String

    /** Есть ли уже сохранённое хранилище (файл/запись backend'а). */
    fun hasVault(): Boolean

    /** Какой способ аутентификации доступен на устройстве сейчас; null — нет защищённой блокировки экрана. */
    fun availableAuth(): VaultAuth?

    /**
     * Аутентифицировать пользователя и вернуть расшифрованные записи.
     * Пустое хранилище (файла нет) → UnlockedVault(auth = null, entries = emptyList()) без промпта.
     * Ошибки — PasswordException.* (AuthCancelled, KeyInvalidated, VaultCorrupt, ...).
     */
    fun unlock(activity: Activity, callback: (Result<UnlockedVault>) -> Unit)

    /**
     * Зашифровать полный набор записей ключом [auth] и durable-записать.
     * Для BIOMETRIC каждый вызов показывает BiometricPrompt с CryptoObject; для CREDENTIAL
     * промпт показывается, только если 30-секундное окно после прошлой аутентификации истекло.
     */
    fun seal(activity: Activity, auth: VaultAuth, entries: List<PasswordEntry>, callback: (Result<Unit>) -> Unit)

    /** Полное удаление хранилища и ключей (только по явному подтверждению пользователя). */
    fun wipe()

    /**
     * B8b: origin-lease backend (TenVault). `true` — backend НЕ отдаёт всё хранилище через
     * [unlock]/[seal], а выдаёт короткоживущие аренды по одному origin через [requestLease]
     * после явного подтверждения во владельце хранилища. Локальный backend — `false`
     * (поведение по умолчанию не меняется).
     */
    val originLeased: Boolean get() = false

    /**
     * B8b: запросить у владельца хранилища (TenVault) аренду учётных данных строго для
     * [origin] (канонический https-origin). Для TenVault это показывает подтверждение в
     * самом TenVault; секреты приходят только после «Разрешить» и только для этого origin.
     * Callback — на main thread. Для backend'ов с [originLeased] == false не поддерживается.
     */
    fun requestLease(activity: Activity, origin: String, callback: (Result<CredentialLease>) -> Unit) {
        callback(Result.failure(PasswordException.BackendNotImplemented(id)))
    }

    /**
     * B8b: досрочно отозвать/забыть аренду (после подстановки, смены вкладки, уходе из
     * браузера или истечении TTL). Best-effort; секреты в аренде не логируются.
     */
    fun releaseLease(lease: CredentialLease) {}
}

/**
 * PW-137 (M1): локальный backend — AndroidKeyStore + AES-256-GCM envelope в filesDir/passwords/vault.json.
 *
 * Ключ не покидает AndroidKeyStore (аппаратно защищён, где есть Keystore); наружу торчит
 * только ciphertext. При первом сохранении, если ключа ещё нет, он создаётся для выбранного
 * auth; для уже существующего vault отсутствие/аннулирование ключа — ошибка (новый ключ не
 * создаём, иначе старый ciphertext стал бы навсегда нечитаемым, а данные — потерянными).
 */
class LocalVaultBackend(context: Context) : PasswordBackend {
    private val appContext = context.applicationContext
    private val store = PasswordStore(File(appContext.filesDir, PasswordStore.DIR_NAME))
    private val keys = PasswordKeyManager(appContext)

    override val id: String = "local"

    override fun hasVault(): Boolean = store.hasVault()

    override fun availableAuth(): VaultAuth? = keys.availableAuth()

    override fun unlock(activity: Activity, callback: (Result<UnlockedVault>) -> Unit) {
        val envelope: VaultEnvelope? = try {
            store.readEnvelope()
        } catch (e: PasswordException) {
            callback(Result.failure(e))
            return
        } catch (e: Exception) {
            callback(Result.failure(PasswordException.VaultCorrupt("Не удалось прочитать хранилище: ${e.javaClass.simpleName}", e)))
            return
        }
        if (envelope == null) {
            // Файла нет — пустое хранилище, ничего не расшифровываем и ключ не создаём.
            callback(Result.success(UnlockedVault(auth = null, entries = emptyList())))
            return
        }
        val auth = VaultAuth.fromWire(envelope.auth)
        if (auth == null || envelope.keyAlias != auth.alias) {
            callback(Result.failure(PasswordException.VaultCorrupt("Неизвестный ключ/способ аутентификации хранилища: ${envelope.keyAlias}")))
            return
        }
        val iv = PasswordCrypto.decodeBase64OrNull(envelope.iv)
        val ciphertext = PasswordCrypto.decodeBase64OrNull(envelope.ciphertext)
        if (iv == null || iv.size != PasswordCrypto.IV_BYTES || ciphertext == null || ciphertext.size <= PasswordCrypto.TAG_BYTES) {
            callback(Result.failure(PasswordException.VaultCorrupt("Повреждены поля шифрования в vault.json")))
            return
        }
        keys.decrypt(activity, auth, iv, ciphertext) { result ->
            result.fold(
                onSuccess = { plaintext ->
                    try {
                        val entries = VaultCodec.decodePlaintext(plaintext)
                        callback(Result.success(UnlockedVault(auth = auth, entries = entries)))
                    } catch (e: PasswordException) {
                        callback(Result.failure(e))
                    } catch (e: Exception) {
                        callback(Result.failure(PasswordException.VaultCorrupt("Не удалось разобрать расшифрованное хранилище", e)))
                    } finally {
                        plaintext.fill(0)
                    }
                },
                onFailure = { error -> callback(Result.failure(error)) },
            )
        }
    }

    override fun seal(activity: Activity, auth: VaultAuth, entries: List<PasswordEntry>, callback: (Result<Unit>) -> Unit) {
        try {
            // Существующий vault нельзя перезаписывать ключом, которого нет/который аннулирован.
            val existing = store.hasVault()
            when (keys.keyState(auth)) {
                PasswordKeyManager.KeyState.INVALIDATED -> {
                    callback(Result.failure(PasswordException.KeyInvalidated("Ключ хранилища аннулирован после изменения биометрии")))
                    return
                }
                PasswordKeyManager.KeyState.UNREADABLE -> {
                    callback(Result.failure(PasswordException.KeyUnavailable("Ключ хранилища недоступен")))
                    return
                }
                PasswordKeyManager.KeyState.MISSING -> {
                    if (existing) {
                        callback(Result.failure(PasswordException.KeyMissing(auth.alias)))
                        return
                    }
                    // Новое хранилище: ключ создаст PasswordKeyManager.encrypt (ensureKey).
                }
                PasswordKeyManager.KeyState.OK -> Unit
            }
            val plaintext = VaultCodec.encodePlaintext(entries)
            keys.encrypt(activity, auth, plaintext) { result ->
                plaintext.fill(0)
                result.fold(
                    onSuccess = { sealed ->
                        try {
                            val envelope = VaultEnvelope(
                                format = VaultCodec.ENVELOPE_FORMAT,
                                version = VaultCodec.ENVELOPE_VERSION,
                                keyAlias = auth.alias,
                                auth = auth.wire,
                                iv = PasswordCrypto.encodeBase64(sealed.iv),
                                ciphertext = PasswordCrypto.encodeBase64(sealed.ciphertext),
                                updatedAt = System.currentTimeMillis(),
                            )
                            store.writeEnvelope(envelope)
                            callback(Result.success(Unit))
                        } catch (e: PasswordException) {
                            callback(Result.failure(e))
                        } catch (e: Exception) {
                            callback(Result.failure(PasswordException.VaultIo("Не удалось сохранить хранилище: ${e.javaClass.simpleName}", e)))
                        }
                    },
                    onFailure = { error -> callback(Result.failure(error)) },
                )
            }
        } catch (e: PasswordException) {
            callback(Result.failure(e))
        } catch (e: Exception) {
            callback(Result.failure(PasswordException.CryptoError("Не удалось зашифровать хранилище: ${e.javaClass.simpleName}", e)))
        }
    }

    override fun wipe() {
        // Сначала ключи: даже если удаление файлов упадёт, без ключа ciphertext бесполезен.
        keys.deleteKey(VaultAuth.BIOMETRIC)
        keys.deleteKey(VaultAuth.CREDENTIAL)
        store.deleteAll()
    }
}
