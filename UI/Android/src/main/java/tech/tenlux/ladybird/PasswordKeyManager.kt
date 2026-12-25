/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.DialogInterface
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import java.security.GeneralSecurityException
import java.security.InvalidAlgorithmParameterException
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.NoSuchAlgorithmException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * PW-137 (M1): ключи vault в платформенном AndroidKeyStore и аутентификация через
 * `android.hardware.biometrics.BiometricPrompt` (API 30+, без androidx.biometric).
 *
 * Два ключа (см. [VaultAuth]):
 *  - `ladybird.passwords.bio.v1`: AES-256-GCM, auth-per-use
 *    (`setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)`), `setUnlockedDeviceRequired(true)`,
 *    `setInvalidatedByBiometricEnrollment(true)`. Шифрование/расшифровка — ТОЛЬКО через
 *    `BiometricPrompt.CryptoObject(cipher)`; промпт `setAllowedAuthenticators(BIOMETRIC_STRONG)`.
 *  - `ladybird.passwords.cred.v1`: AES-256-GCM,
 *    `setUserAuthenticationParameters(30, AUTH_BIOMETRIC_STRONG or AUTH_DEVICE_CREDENTIAL)`,
 *    `setUnlockedDeviceRequired(true)`. Промпт без CryptoObject (с DEVICE_CREDENTIAL платформа
 *    его не поддерживает), после успеха ключ доступен 30 с — шифр инициализируется в колбэке.
 *
 * `KeyPermanentlyInvalidatedException` (биометрия менялась/удалена) превращается в
 * [PasswordException.KeyInvalidated]; сам vault при этом не трогается.
 *
 * Все callback'и вызываются один раз на main thread. Секреты не логируются.
 */
class PasswordKeyManager(context: Context) {
    private val appContext = context.applicationContext

    enum class KeyState { MISSING, OK, INVALIDATED, UNREADABLE }

    /** IV + ciphertext (ciphertext || tag) для нового envelope. */
    class Sealed(val iv: ByteArray, val ciphertext: ByteArray)

    /**
     * Доступный сейчас способ аутентификации: сильная биометрия → BIOMETRIC, иначе
     * защищённый PIN/графический ключ/пароль → CREDENTIAL, иначе null (хранить пароли нельзя).
     */
    fun availableAuth(): VaultAuth? {
        val biometricOk = try {
            val manager = appContext.getSystemService(BiometricManager::class.java)
            manager != null && manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
        } catch (_: Exception) {
            false
        }
        if (biometricOk) return VaultAuth.BIOMETRIC
        val keyguard = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return if (keyguard?.isDeviceSecure == true) VaultAuth.CREDENTIAL else null
    }

    /** Состояние ключа в AndroidKeyStore без создания нового. */
    fun keyState(auth: VaultAuth): KeyState {
        return try {
            val keyStore = openKeyStore()
            if (!keyStore.containsAlias(auth.alias)) return KeyState.MISSING
            // getKey/containsAlias для аннулированного ключа на разных версиях ведут себя по-разному:
            // кто-то бросает KeyPermanentlyInvalidatedException/UnrecoverableKeyException, кто-то отдаёт ключ,
            // а падает уже cipher.init. Поэтому оба места маппятся в INVALIDATED/KeyInvalidated.
            keyStore.getKey(auth.alias, null)
            KeyState.OK
        } catch (e: KeyPermanentlyInvalidatedException) {
            KeyState.INVALIDATED
        } catch (e: Exception) {
            when {
                isInvalidated(e) -> KeyState.INVALIDATED
                e is UnrecoverableKeyException || e is KeyStoreException || e is NoSuchAlgorithmException -> KeyState.UNREADABLE
                else -> KeyState.UNREADABLE
            }
        }
    }

    /** Удалить ключ (при сбросе хранилища). Ошибки игнорируются: ключа может не быть. */
    fun deleteKey(auth: VaultAuth) {
        try {
            val keyStore = openKeyStore()
            if (keyStore.containsAlias(auth.alias))
                keyStore.deleteEntry(auth.alias)
        } catch (_: Exception) {
        }
    }

    // ---------------------------------------------------------------------------------------
    // Шифрование
    // ---------------------------------------------------------------------------------------

    /**
     * Шифрует [plaintext] ключом [auth]. Для BIOMETRIC всегда показывает BiometricPrompt
     * с CryptoObject; для CREDENTIAL — только если 30-секундное окно ещё не открыто.
     * При отсутствии ключа (первое сохранение нового хранилища) создаёт его.
     */
    fun encrypt(activity: Activity, auth: VaultAuth, plaintext: ByteArray, callback: (Result<Sealed>) -> Unit) {
        try {
            when (auth) {
                VaultAuth.BIOMETRIC -> encryptBiometric(activity, auth, plaintext, callback)
                VaultAuth.CREDENTIAL -> encryptCredential(activity, auth, plaintext, callback)
            }
        } catch (e: PasswordException) {
            callback(Result.failure(e))
        } catch (e: Exception) {
            callback(Result.failure(mapCryptoError(e)))
        }
    }

    private fun encryptBiometric(activity: Activity, auth: VaultAuth, plaintext: ByteArray, callback: (Result<Sealed>) -> Unit) {
        // Первое сохранение нового хранилища: bio-ключа ещё нет — создаём (для существующего vault
        // LocalVaultBackend.seal заранее проверил keyState и не пустит сюда с MISSING/INVALIDATED).
        ensureKey(auth)
        val key = loadKey(auth)
        val cipher = newEncryptCipher(key)
        val iv = cipher.iv
            ?: throw PasswordException.CryptoError("AndroidKeyStore не выдал IV для AES-GCM")
        if (iv.size != PasswordCrypto.IV_BYTES)
            throw PasswordException.CryptoError("Неожиданная длина IV: ${iv.size}")
        val prompt = buildPrompt(
            activity,
            auth,
            activity.getString(R.string.passwords_auth_save_title),
            activity.getString(R.string.passwords_auth_save_subtitle),
        )
        val authCallback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                callback(Result.failure(mapAuthError(errorCode, errString)))
            }

            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val unlocked = result.cryptoObject?.cipher
                if (unlocked == null) {
                    callback(Result.failure(PasswordException.KeyUnavailable("BiometricPrompt не вернул шифр для шифрования")))
                    return
                }
                try {
                    val ciphertext = encryptWith(unlocked, plaintext)
                    callback(Result.success(Sealed(iv.copyOf(), ciphertext)))
                } catch (e: Exception) {
                    callback(Result.failure(mapCryptoError(e)))
                }
            }
        }
        prompt.authenticate(BiometricPrompt.CryptoObject(cipher), CancellationSignal(), activity.mainExecutor, authCallback)
    }

    private fun encryptCredential(activity: Activity, auth: VaultAuth, plaintext: ByteArray, callback: (Result<Sealed>) -> Unit) {
        ensureKey(auth)
        // 30-секундное окно после прошлой аутентификации ещё открыто — промпт не нужен.
        val direct = try {
            val key = loadKey(auth)
            val cipher = newEncryptCipher(key)
            val iv = cipher.iv ?: throw PasswordException.CryptoError("AndroidKeyStore не выдал IV для AES-GCM")
            Sealed(iv.copyOf(), encryptWith(cipher, plaintext))
        } catch (e: Exception) {
            if (isNotAuthenticated(e)) null else throw e
        }
        if (direct != null) {
            callback(Result.success(direct))
            return
        }
        val prompt = buildPrompt(
            activity,
            auth,
            activity.getString(R.string.passwords_auth_save_title),
            activity.getString(R.string.passwords_auth_save_subtitle),
        )
        val authCallback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                callback(Result.failure(mapAuthError(errorCode, errString)))
            }

            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                try {
                    // Ключ разблокирован системным PIN/графическим ключом/паролем на 30 секунд:
                    // инициализируем шифр и шифруем прямо здесь, пока окно открыто.
                    val key = loadKey(auth)
                    val cipher = newEncryptCipher(key)
                    val iv = cipher.iv
                        ?: throw PasswordException.CryptoError("AndroidKeyStore не выдал IV для AES-GCM")
                    if (iv.size != PasswordCrypto.IV_BYTES)
                        throw PasswordException.CryptoError("Неожиданная длина IV: ${iv.size}")
                    val ciphertext = encryptWith(cipher, plaintext)
                    callback(Result.success(Sealed(iv.copyOf(), ciphertext)))
                } catch (e: Exception) {
                    callback(Result.failure(mapCryptoError(e)))
                }
            }
        }
        prompt.authenticate(CancellationSignal(), activity.mainExecutor, authCallback)
    }

    // ---------------------------------------------------------------------------------------
    // Расшифровка
    // ---------------------------------------------------------------------------------------

    /**
     * Расшифровывает ciphertext ключом [auth] (AAD фиксирован — `ladybird-vault:v1`).
     * BIOMETRIC — всегда через BiometricPrompt.CryptoObject(cipher, DECRYPT_MODE, iv);
     * CREDENTIAL — напрямую, если 30-секундное окно открыто, иначе через промпт.
     */
    fun decrypt(activity: Activity, auth: VaultAuth, iv: ByteArray, ciphertext: ByteArray, callback: (Result<ByteArray>) -> Unit) {
        if (iv.size != PasswordCrypto.IV_BYTES) {
            callback(Result.failure(PasswordException.VaultCorrupt("IV хранилища должен быть 12 байт")))
            return
        }
        try {
            when (auth) {
                VaultAuth.BIOMETRIC -> decryptBiometric(activity, auth, iv, ciphertext, callback)
                VaultAuth.CREDENTIAL -> decryptCredential(activity, auth, iv, ciphertext, callback)
            }
        } catch (e: PasswordException) {
            callback(Result.failure(e))
        } catch (e: Exception) {
            callback(Result.failure(mapCryptoError(e)))
        }
    }

    private fun decryptBiometric(activity: Activity, auth: VaultAuth, iv: ByteArray, ciphertext: ByteArray, callback: (Result<ByteArray>) -> Unit) {
        val key = loadKey(auth)
        val cipher = newDecryptCipher(key, iv)
        val prompt = buildPrompt(
            activity,
            auth,
            activity.getString(R.string.passwords_auth_title),
            activity.getString(R.string.passwords_auth_subtitle),
        )
        val authCallback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                callback(Result.failure(mapAuthError(errorCode, errString)))
            }

            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val unlocked = result.cryptoObject?.cipher
                if (unlocked == null) {
                    callback(Result.failure(PasswordException.KeyUnavailable("BiometricPrompt не вернул шифр для расшифровки")))
                    return
                }
                try {
                    callback(Result.success(decryptWith(unlocked, ciphertext)))
                } catch (e: Exception) {
                    callback(Result.failure(mapCryptoError(e)))
                }
            }
        }
        prompt.authenticate(BiometricPrompt.CryptoObject(cipher), CancellationSignal(), activity.mainExecutor, authCallback)
    }

    private fun decryptCredential(activity: Activity, auth: VaultAuth, iv: ByteArray, ciphertext: ByteArray, callback: (Result<ByteArray>) -> Unit) {
        val direct = try {
            val key = loadKey(auth)
            val cipher = newDecryptCipher(key, iv)
            decryptWith(cipher, ciphertext)
        } catch (e: PasswordException) {
            throw e
        } catch (e: Exception) {
            if (isNotAuthenticated(e)) null else throw e
        }
        if (direct != null) {
            callback(Result.success(direct))
            return
        }
        val prompt = buildPrompt(
            activity,
            auth,
            activity.getString(R.string.passwords_auth_title),
            activity.getString(R.string.passwords_auth_subtitle),
        )
        val authCallback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                callback(Result.failure(mapAuthError(errorCode, errString)))
            }

            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                try {
                    val key = loadKey(auth)
                    val cipher = newDecryptCipher(key, iv)
                    callback(Result.success(decryptWith(cipher, ciphertext)))
                } catch (e: Exception) {
                    callback(Result.failure(mapCryptoError(e)))
                }
            }
        }
        prompt.authenticate(CancellationSignal(), activity.mainExecutor, authCallback)
    }

    // ---------------------------------------------------------------------------------------
    // AndroidKeyStore
    // ---------------------------------------------------------------------------------------

    private fun openKeyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun loadKey(auth: VaultAuth): SecretKey {
        val keyStore = try {
            openKeyStore()
        } catch (e: Exception) {
            throw mapCryptoError(e)
        }
        if (!keyStore.containsAlias(auth.alias))
            throw PasswordException.KeyMissing(auth.alias)
        val key: java.security.Key? = try {
            keyStore.getKey(auth.alias, null)
        } catch (e: Exception) {
            throw mapCryptoError(e)
        }
        return key as? SecretKey
            ?: throw PasswordException.KeyUnavailable("Ключ ${auth.alias} в AndroidKeyStore не является AES SecretKey")
    }

    /** Создаёт ключ [auth], если его ещё нет. Для существующего vault вызывается только после проверки keyState. */
    @Synchronized
    private fun ensureKey(auth: VaultAuth) {
        val keyStore = try {
            openKeyStore()
        } catch (e: Exception) {
            throw mapCryptoError(e)
        }
        if (keyStore.containsAlias(auth.alias))
            return
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val builder = KeyGenParameterSpec.Builder(auth.alias, purposes)
            .setKeySize(PasswordCrypto.KEY_BITS)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
            .setUnlockedDeviceRequired(true)
        when (auth) {
            VaultAuth.BIOMETRIC -> builder
                // 0 секунд = auth-per-use: каждое использование ключа требует свежей биометрии.
                .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                // Новая биометрия инвалидирует ключ (KeyPermanentlyInvalidatedException при использовании).
                .setInvalidatedByBiometricEnrollment(true)

            VaultAuth.CREDENTIAL -> builder
                // 30 секунд после успешного PIN/графического ключа/пароля (или биометрии).
                .setUserAuthenticationParameters(
                    CREDENTIAL_AUTH_TIMEOUT_SECONDS,
                    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                )
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(builder.build())
        generator.generateKey()
    }

    private fun newEncryptCipher(key: SecretKey): Cipher {
        val cipher = Cipher.getInstance(PasswordCrypto.TRANSFORMATION)
        // Без GCMParameterSpec: AndroidKeyStore сам генерирует случайный 12-байтовый IV (cipher.iv).
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return cipher
    }

    private fun newDecryptCipher(key: SecretKey, iv: ByteArray): Cipher {
        val cipher = Cipher.getInstance(PasswordCrypto.TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(PasswordCrypto.TAG_BITS, iv))
        return cipher
    }

    /**
     * AAD задаётся в момент фактического использования ключа (после аутентификации), а не до
     * промпта: так auth-per-use ключ не трогается раньше, чем система подтвердила личность.
     */
    private fun encryptWith(cipher: Cipher, plaintext: ByteArray): ByteArray {
        cipher.updateAAD(PasswordCrypto.vaultAad())
        return cipher.doFinal(plaintext)
    }

    private fun decryptWith(cipher: Cipher, ciphertext: ByteArray): ByteArray {
        cipher.updateAAD(PasswordCrypto.vaultAad())
        return cipher.doFinal(ciphertext)
    }

    // ---------------------------------------------------------------------------------------
    // BiometricPrompt
    // ---------------------------------------------------------------------------------------

    /**
     * Платформенный промпт (android.hardware.biometrics, API 30+).
     * BIOMETRIC: только сильная биометрия + negative button (обязателен для bio-only промпта).
     * CREDENTIAL: BIOMETRIC_STRONG or DEVICE_CREDENTIAL, БЕЗ negative button
     * (с DEVICE_CREDENTIAL платформа запрещает его задавать).
     */
    private fun buildPrompt(activity: Activity, auth: VaultAuth, title: String, subtitle: String): BiometricPrompt {
        val builder = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle(subtitle)
        if (auth == VaultAuth.BIOMETRIC) {
            builder.setNegativeButton(
                activity.getString(R.string.passwords_auth_cancel),
                activity.mainExecutor,
                DialogInterface.OnClickListener { _, _ -> },
            )
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        } else {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
        }
        return builder.build()
    }

    // ---------------------------------------------------------------------------------------
    // Ошибки
    // ---------------------------------------------------------------------------------------

    private fun isInvalidated(error: Throwable?): Boolean {
        var current: Throwable? = error
        var guard = 0
        while (current != null && guard < 12) {
            if (current is KeyPermanentlyInvalidatedException) return true
            current = current.cause
            guard++
        }
        return false
    }

    private fun isNotAuthenticated(error: Throwable?): Boolean {
        var current: Throwable? = error
        var guard = 0
        while (current != null && guard < 12) {
            if (current is UserNotAuthenticatedException) return true
            current = current.cause
            guard++
        }
        return false
    }

    private fun hasCause(error: Throwable, type: Class<out Throwable>): Boolean {
        var current: Throwable? = error
        var guard = 0
        while (current != null && guard < 12) {
            if (type.isInstance(current)) return true
            current = current.cause
            guard++
        }
        return false
    }

    private fun mapAuthError(errorCode: Int, errString: CharSequence?): PasswordException {
        val detail = errString?.toString()?.trim().orEmpty()
        return when (errorCode) {
            BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
            BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
            ERROR_NEGATIVE_BUTTON,
            -> PasswordException.AuthCancelled()

            // Нажатие negative button приходит кодом 13 (BIOMETRIC_ERROR_NEGATIVE_BUTTON).

            BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT ->
                PasswordException.AuthLockedOut("Слишком много попыток. Попробуйте через 30 секунд.", permanent = false)

            BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT ->
                PasswordException.AuthLockedOut(
                    "Биометрия заблокирована. Разблокируйте устройство через PIN/графический ключ/пароль и попробуйте снова.",
                    permanent = true,
                )

            BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT ->
                PasswordException.AuthCancelled("Время ожидания подтверждения истекло")

            BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL ->
                PasswordException.DeviceNotSecure()

            BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS,
            BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT,
            -> PasswordException.AuthFailed("Биометрия не настроена или недоступна на устройстве", errorCode)


            else -> PasswordException.AuthFailed(
                if (detail.isNotEmpty()) detail else "Ошибка аутентификации (код $errorCode)",
                errorCode,
            )
        }
    }

    private fun mapCryptoError(error: Throwable): PasswordException {
        if (isInvalidated(error))
            return PasswordException.KeyInvalidated("Ключ хранилища аннулирован после изменения биометрии", error)
        if (isNotAuthenticated(error))
            return PasswordException.KeyUnavailable("Ключ хранилища заблокирован до подтверждения личности", error)
        if (error is AEADBadTagException || hasCause(error, AEADBadTagException::class.java) || hasCause(error, javax.crypto.BadPaddingException::class.java))
            return PasswordException.DecryptionFailed("Не удалось расшифровать хранилище: неверный ключ или повреждённые данные", error)
        if (error is UnrecoverableKeyException || error is KeyStoreException || error is NoSuchAlgorithmException || error is InvalidKeyException || error is InvalidAlgorithmParameterException)
            return PasswordException.KeyUnavailable("Ключ хранилища недоступен: ${error.javaClass.simpleName}", error)
        if (error is GeneralSecurityException)
            return PasswordException.CryptoError("Ошибка шифрования: ${error.javaClass.simpleName}", error)
        return PasswordException.CryptoError("Ошибка шифрования: ${error.javaClass.simpleName}", error)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val CREDENTIAL_AUTH_TIMEOUT_SECONDS = 30
        /** Платформенная константа BIOMETRIC_ERROR_NEGATIVE_BUTTON = 13 (в public SDK не экспортируется). */
        private const val ERROR_NEGATIVE_BUTTON = 13
    }
}
