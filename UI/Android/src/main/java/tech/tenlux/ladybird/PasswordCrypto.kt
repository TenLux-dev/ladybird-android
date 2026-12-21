/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * PW-137 (M1): криптографические примитивы хранилища паролей.
 *
 * AES-256-GCM (`AES/GCM/NoPadding`), 12-байтовый IV, тег 128 бит, AAD `ladybird-vault:v1`.
 * Здесь только чистый JCA (работает и на обычной JVM): сырой ключ + IV. Привязка к
 * AndroidKeyStore (auth-per-use ключи, BiometricPrompt.CryptoObject) — в PasswordKeyManager;
 * она использует те же константы трансформации/IV/тега/AAD.
 *
 * AAD фиксирует формат и версию vault: blob, зашифрованный для другой версии/формата,
 * не пройдёт проверку тега.
 *
 * PW-157 (M4): здесь же PBKDF2-HMAC-SHA256 для шифрованного экспорта паролей —
 * AAD `ladybird-passwords:v1` (см. [exportAad]). Соль/IV/число итераций задаёт
 * PasswordExport; примитивы одинаково работают на JVM и Android (API 30+).
 */
object PasswordCrypto {
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val KEY_BITS = 256
    const val KEY_BYTES = KEY_BITS / 8
    const val IV_BYTES = 12
    const val TAG_BITS = 128
    const val TAG_BYTES = TAG_BITS / 8
    const val VAULT_AAD_TEXT = "ladybird-vault:v1"
    const val EXPORT_AAD_TEXT = "ladybird-passwords:v1"
    const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    const val KDF_ITERATIONS = 210_000
    const val EXPORT_SALT_BYTES = 16

    private val random = SecureRandom()

    /** AAD для vault-envelope (свежий массив на каждый вызов — Cipher.updateAAD его копирует). */
    fun vaultAad(): ByteArray = VAULT_AAD_TEXT.toByteArray(Charsets.UTF_8)

    /** PW-157: AAD для шифрованного экспорта (`ladybird-passwords:v1`), не хранится в файле. */
    fun exportAad(): ByteArray = EXPORT_AAD_TEXT.toByteArray(Charsets.UTF_8)

    fun newIv(): ByteArray = ByteArray(IV_BYTES).also { random.nextBytes(it) }

    /** PW-157: случайная соль PBKDF2 для шифрованного экспорта (16 байт). */
    fun newSalt(): ByteArray = ByteArray(EXPORT_SALT_BYTES).also { random.nextBytes(it) }

    /** Случайный 32-байтовый ключ (для будущего шифрованного экспорта/тестов; vault шифруется ключом AndroidKeyStore). */
    fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { random.nextBytes(it) }

    /**
     * PW-157: PBKDF2-HMAC-SHA256 → 32-байтовый ключ AES-256 для шифрованного экспорта.
     * Пароль не логируется и не покидает процесс; PBEKeySpec очищается в finally.
     * [passphrase] — пароль экспорта в виде CharArray (вызывающий сам решает, как его получить);
     * [iterations] по умолчанию [KDF_ITERATIONS] (210 000, как в контракте JSON v1).
     */
    fun deriveExportKey(passphrase: CharArray, salt: ByteArray, iterations: Int = KDF_ITERATIONS): ByteArray {
        require(passphrase.isNotEmpty()) { "Пароль экспорта не должен быть пустым" }
        require(salt.isNotEmpty()) { "Соль PBKDF2 не должна быть пустой" }
        require(iterations > 0) { "Число итераций PBKDF2 должно быть положительным" }
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(KDF_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /**
     * Шифрует [plaintext] сырым 32-байтовым ключом (AES-256-GCM). Если [iv] не задан —
     * генерирует случайный 12-байтовый. Возвращает IV и ciphertext (ciphertext || tag).
     */
    fun seal(key: ByteArray, plaintext: ByteArray, iv: ByteArray = newIv(), aad: ByteArray = vaultAad()): Sealed {
        require(key.size == KEY_BYTES) { "AES-256 требует 32-байтовый ключ" }
        require(iv.size == IV_BYTES) { "IV для GCM должен быть 12 байт" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return Sealed(iv.copyOf(), ciphertext)
    }

    /**
     * Расшифровывает AES-256-GCM. При неверном ключе, подменённом AAD или повреждённых
     * данных бросает javax.crypto.AEADBadTagException (вызывающий маппит в PasswordException.DecryptionFailed).
     */
    fun open(key: ByteArray, iv: ByteArray, ciphertext: ByteArray, aad: ByteArray = vaultAad()): ByteArray {
        require(key.size == KEY_BYTES) { "AES-256 требует 32-байтовый ключ" }
        require(iv.size == IV_BYTES) { "IV для GCM должен быть 12 байт" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    /** Base64 без переносов строк (стандартный алфавит с padding) — им кодируются iv/ciphertext в envelope. */
    fun encodeBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    /** Строгий Base64 (RFC 4648, стандартный алфавит); null для пустой/битой строки. */
    fun decodeBase64OrNull(text: String?): ByteArray? {
        if (text.isNullOrEmpty()) return null
        return try {
            Base64.getDecoder().decode(text)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    class Sealed(val iv: ByteArray, val ciphertext: ByteArray)
}
