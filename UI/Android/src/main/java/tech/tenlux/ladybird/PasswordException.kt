/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

/**
 * PW-137 (M1): типизированные ошибки менеджера паролей.
 *
 * Ни один сбой хранилища не должен приводить к молчаливой потере данных: битый/чужой
 * vault не перезаписывается и не удаляется, а превращается в один из этих типов.
 * Тексты здесь — русский fallback для логов/неизвестных мест; UI подставляет свои
 * локализованные строки по типу ошибки (см. PasswordsActivity.errorText).
 */
sealed class PasswordException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    // --- файл хранилища ---

    /** vault.json не JSON, без обязательных полей или с битыми base64/длинами. Файл не тронут. */
    class VaultCorrupt(message: String, cause: Throwable? = null) : PasswordException(message, cause)

    /** Envelope/plaintext-схема новее, чем понимает эта сборка: только чтение невозможно — отказ без записи. */
    class VaultUnsupportedVersion(val version: Int) : PasswordException(
        "Хранилище создано более новой версией приложения (версия $version). Файл не изменён; обновите приложение.",
    )

    class VaultUnsupportedFormat(val format: String) : PasswordException(
        "Неизвестный формат файла хранилища: \"$format\". Файл не изменён.",
    )

    /** Ошибка ввода-вывода при чтении/атомарной записи vault.json / vault.bak. */
    class VaultIo(message: String, cause: Throwable? = null) : PasswordException(message, cause)

    // --- крипто ---

    /** GCM не проверил тег: неверный ключ, подмена AAD или повреждённый ciphertext. */
    class DecryptionFailed(message: String, cause: Throwable? = null) : PasswordException(message, cause)

    class CryptoError(message: String, cause: Throwable? = null) : PasswordException(message, cause)

    // --- ключи AndroidKeyStore ---

    /** Envelope ссылается на ключ, которого нет в AndroidKeyStore (например, после восстановления данных). */
    class KeyMissing(val alias: String) : PasswordException(
        "Ключ хранилища не найден в AndroidKeyStore ($alias). Восстановите пароли из экспорта или сбросьте хранилище.",
    )

    /** KeyPermanentlyInvalidatedException: биометрия менялась, ключ аннулирован. Vault при этом цел. */
    class KeyInvalidated(message: String, cause: Throwable? = null) : PasswordException(message, cause)

    /** Ключ есть, но недоступен (железо/провайдер/заблокированный экран). */
    class KeyUnavailable(message: String, cause: Throwable? = null) : PasswordException(message, cause)

    /** На устройстве нет защищённой блокировки экрана — хранить пароли небезопасно. */
    class DeviceNotSecure : PasswordException("На устройстве не настроена блокировка экрана — пароли хранить небезопасно.")

    // --- аутентификация ---

    /** Пользователь нажал «Отмена»/negative button или система отменила промпт. */
    class AuthCancelled(message: String = "Аутентификация отменена") : PasswordException(message)

    /** Временная блокировка биометрии или иная ошибка промпта. */
    class AuthLockedOut(message: String, val permanent: Boolean = false) : PasswordException(message)

    class AuthFailed(message: String, val errorCode: Int? = null, cause: Throwable? = null) : PasswordException(message, cause)

    // --- сессия / операции ---

    class NotUnlocked : PasswordException("Хранилище заблокировано")

    class Busy : PasswordException("Дождитесь завершения текущей операции")

    /** Некорректная запись/аргумент (origin не https, пустой логин/пароль, дубликат id и т.п.). */
    class InvalidEntry(message: String) : PasswordException(message)

    // --- экспорт/импорт ---

    class ExportError(message: String, cause: Throwable? = null) : PasswordException(message, cause)

    class ImportInvalid(message: String, cause: Throwable? = null) : PasswordException(message, cause)

    class ImportUnsupported(message: String) : PasswordException(message)

    /**
     * PW-157: файл экспорта зашифрован (`encrypted:true`), а пароль экспорта не передан
     * (или пустой). UI спрашивает пароль и повторяет импорт; без пароля расшифровать нельзя.
     */
    class ImportEncrypted : PasswordException(
        "Файл экспорта зашифрован — введите пароль экспорта.",
    )

    /**
     * PW-157: не удалось расшифровать зашифрованный экспорт — неверный пароль экспорта,
     * подменённый AAD/шифртекст или повреждённый файл (GCM-тег не сошёлся). Vault не тронут.
     */
    class ImportDecryptFailed : PasswordException(
        "Не удалось расшифровать экспорт: неверный пароль экспорта или файл повреждён.",
    )

    /** Экспорт создан более новой версией приложения; файл не изменён. */
    class ImportNewerVersion(val version: Int) : PasswordException(
        "Экспорт создан более новой версией (version $version). Обновите приложение — файл не изменён.",
    )

    class ImportTooLarge(message: String) : PasswordException(message)

    // --- backend'ы ---

    /**
     * PW-157: операция backend'а ещё не реализована (сейчас — только заглушка [TenVaultBackend]).
     * Контракт [PasswordBackend] зафиксирован, сети/крипто TenVault в M4 нет; вызов такой
     * заглушки честно падает этим типом, а не притворяется пустым хранилищем.
     */
    class BackendNotImplemented(val backendId: String) : PasswordException(
        "Хранилище «$backendId» ещё не подключено в этой сборке.",
    )
}
