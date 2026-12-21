/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.time.Instant
import java.util.Locale
import java.util.UUID
import javax.crypto.AEADBadTagException

/**
 * Формат файла экспорта/импорта.
 * [JSON_ENCRYPTED] — только запрос на экспорт шифрованного JSON v1 (нужен пароль экспорта);
 * импорт по содержимому сам различает открытый/шифрованный JSON и CSV.
 */
enum class PasswordExportFormat { JSON, CSV, JSON_ENCRYPTED }

/** Итог импорта: сколько добавлено/обновлено/пропущено + до [MAX_REPORT_ERRORS] причин пропуска. */
data class ImportReport(
    val format: PasswordExportFormat,
    val added: Int,
    val updated: Int,
    val skipped: Int,
    val errors: List<String> = emptyList(),
)

/** Разобранный, но ещё не применённый к хранилищу импорт. */
internal data class ParsedImport(
    val format: PasswordExportFormat,
    val entries: List<PasswordEntry>,
    val skipped: Int,
    val errors: List<String>,
)

/** Результат слияния импорта с текущими записями. */
internal data class MergedImport(
    val entries: List<PasswordEntry>,
    val added: Int,
    val updated: Int,
)

/**
 * PW-137 (M1) + PW-157 (M4): экспорт/импорт паролей без Android-зависимостей (кроме org.json).
 *
 * JSON v1 (открытый текст):
 * `{"format":"ladybird-passwords","version":1,"exportedAt":"ISO-8601","entries":[
 *   {"origin","username","password","title","url","createdAt","updatedAt"}]}`
 * JSON v1 (шифрованный, PW-157):
 * `{"format":"ladybird-passwords","version":1,"encrypted":true,"kdf":"PBKDF2WithHmacSHA256",
 *   "iterations":210000,"salt":"b64(16B)","cipher":"AES-256-GCM","iv":"b64(12B)","ciphertext":"b64"}`
 * Ключ = PBKDF2-HMAC-SHA256(пароль экспорта, salt, 210000) → 32 байта; AES-256-GCM с AAD
 * `ladybird-passwords:v1`; внутри ciphertext — обычный открытый JSON v1 (format/version/exportedAt/entries).
 * CSV RFC 4180: заголовок `origin,username,password,title,url,createdAt,updatedAt`, поля
 * с запятой/кавычкой/переводом строки — в кавычках, кавычки удваиваются, строки — CRLF.
 *
 * Импорт:
 *  - формат определяется по содержимому: `{` → JSON, иначе CSV;
 *  - лимиты 2 МБ / 5000 записей (ImportTooLarge);
 *  - неизвестные поля игнорируются; битые/неполные строки пропускаются со счётчиком;
 *  - дубликаты (origin, username) обновляют существующую запись (id/createdAt сохраняются);
 *  - более новая версия / чужой format — отказ без частичной записи;
 *  - JSON понимается и открытый (v1), и `encrypted:true` (пароль экспорта передаёт вызывающий:
 *    [parseImport]/[PasswordSession.importText]); без пароля — ImportEncrypted, неверный
 *    пароль/подмена AAD или ciphertext — ImportDecryptFailed; в обоих случаях хранилище не меняется;
 *  - CSV остаётся открытым текстом (как §7 дизайна), JSON по умолчанию — шифрованный.
 */
object PasswordExport {
    const val FORMAT = "ladybird-passwords"
    const val VERSION = 1
    const val MAX_IMPORT_BYTES = 2 * 1024 * 1024
    const val MAX_IMPORT_ENTRIES = 5000
    const val CSV_HEADER = "origin,username,password,title,url,createdAt,updatedAt"
    /** PW-157: параметры шифрованного JSON v1 (контракт §7 дизайна pw-134). */
    const val KDF = PasswordCrypto.KDF_ALGORITHM
    const val CIPHER = "AES-256-GCM"
    const val PBKDF2_ITERATIONS = PasswordCrypto.KDF_ITERATIONS
    const val MIN_PBKDF2_ITERATIONS = 10_000
    const val MAX_PBKDF2_ITERATIONS = 1_000_000
    const val MIN_SALT_BYTES = 8
    const val MAX_SALT_BYTES = 64
    private const val MAX_REPORT_ERRORS = 8

    // ---------------------------------------------------------------------------------------
    // Экспорт
    // ---------------------------------------------------------------------------------------

    fun exportJson(entries: List<PasswordEntry>, exportedAt: Instant = Instant.now()): String {
        val array = JSONArray()
        for (entry in entries) {
            array.put(JSONObject().apply {
                put("origin", entry.origin)
                put("username", entry.username)
                put("password", entry.password)
                put("title", entry.title ?: "")
                put("url", entry.url ?: "")
                put("createdAt", entry.createdAt)
                put("updatedAt", entry.updatedAt)
            })
        }
        return JSONObject().apply {
            put("format", FORMAT)
            put("version", VERSION)
            put("exportedAt", exportedAt.toString())
            put("entries", array)
        }.toString(2)
    }

    fun exportCsv(entries: List<PasswordEntry>): String {
        val out = StringBuilder()
        out.append(CSV_HEADER).append("\r\n")
        for (entry in entries) {
            out.append(csvField(entry.origin)).append(',')
            out.append(csvField(entry.username)).append(',')
            out.append(csvField(entry.password)).append(',')
            out.append(csvField(entry.title ?: "")).append(',')
            out.append(csvField(entry.url ?: "")).append(',')
            out.append(entry.createdAt).append(',')
            out.append(entry.updatedAt).append("\r\n")
        }
        return out.toString()
    }

    /**
     * PW-157: шифрованный экспорт JSON v1.
     *
     * Ключ: PBKDF2-HMAC-SHA256(пароль экспорта, случайная соль 16 Б, [iterations]) → 32 Б.
     * Шифрование: AES-256-GCM, случайный IV 12 Б, AAD `ladybird-passwords:v1`.
     * В ciphertext лежит обычный JSON v1 ([exportJson]); пароль экспорта не сохраняется в файле
     * и не логируется. Пустой пароль запрещён (ExportError); [salt]/[iv]/[iterations] можно
     * передать для детерминированных JVM-тестов, по умолчанию — случайные/210 000.
     */
    fun exportEncrypted(
        entries: List<PasswordEntry>,
        passphrase: String,
        exportedAt: Instant = Instant.now(),
        iterations: Int = PBKDF2_ITERATIONS,
        salt: ByteArray = PasswordCrypto.newSalt(),
        iv: ByteArray = PasswordCrypto.newIv(),
    ): String {
        if (passphrase.isEmpty())
            throw PasswordException.ExportError("Пароль экспорта не должен быть пустым")
        if (iterations < MIN_PBKDF2_ITERATIONS || iterations > MAX_PBKDF2_ITERATIONS)
            throw PasswordException.ExportError("Недопустимое число итераций PBKDF2: $iterations")
        if (salt.size !in MIN_SALT_BYTES..MAX_SALT_BYTES)
            throw PasswordException.ExportError("Недопустимый размер соли PBKDF2")
        if (iv.size != PasswordCrypto.IV_BYTES)
            throw PasswordException.ExportError("Недопустимый размер IV")
        val plaintext = exportJson(entries, exportedAt).toByteArray(Charsets.UTF_8)
        val key = try {
            PasswordCrypto.deriveExportKey(passphrase.toCharArray(), salt, iterations)
        } catch (e: Exception) {
            plaintext.fill(0)
            throw PasswordException.ExportError("Не удалось получить ключ шифрованного экспорта: ${e.javaClass.simpleName}", e)
        }
        val sealed = try {
            PasswordCrypto.seal(key, plaintext, iv, PasswordCrypto.exportAad())
        } catch (e: Exception) {
            throw PasswordException.ExportError("Не удалось зашифровать экспорт: ${e.javaClass.simpleName}", e)
        } finally {
            key.fill(0)
            plaintext.fill(0)
        }
        return JSONObject().apply {
            put("format", FORMAT)
            put("version", VERSION)
            put("encrypted", true)
            put("kdf", KDF)
            put("iterations", iterations)
            put("salt", PasswordCrypto.encodeBase64(salt))
            put("cipher", CIPHER)
            put("iv", PasswordCrypto.encodeBase64(sealed.iv))
            put("ciphertext", PasswordCrypto.encodeBase64(sealed.ciphertext))
        }.toString(2)
    }

    /**
     * PW-157: true, если текст — JSON-экспорт с `encrypted:true` (для него UI спрашивает пароль
     * экспорта до импорта). Не бросает исключений: битый JSON/CSV → false; настоящую ошибку
     * разбора выдаст [parseImport].
     */
    fun isEncryptedJson(raw: String): Boolean {
        val text = raw.removePrefix("\uFEFF").trim()
        if (!text.startsWith("{")) return false
        return try {
            JSONObject(text).optBoolean("encrypted", false)
        } catch (_: JSONException) {
            false
        }
    }

    /** RFC 4180: кавычки, если есть запятая/кавычка/CR/LF или пробел по краям; `"` → `""`. */
    internal fun csvField(value: String): String {
        val needsQuote = value.isNotEmpty() && (
            value.any { it == ',' || it == '"' || it == '\r' || it == '\n' } ||
                value.first().isWhitespace() || value.last().isWhitespace()
            )
        if (!needsQuote) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    // ---------------------------------------------------------------------------------------
    // Импорт: разбор
    // ---------------------------------------------------------------------------------------

    /**
     * Определяет формат по содержимому и разбирает. Бросает PasswordException.Import* /
     * ImportTooLarge — без частичного применения (применение делает PasswordSession после
     * успешного разбора всего файла). PW-157: [passphrase] нужен только для `encrypted:true`
     * (для открытого JSON и CSV игнорируется); пустой/null для encrypted → ImportEncrypted.
     */
    internal fun parseImport(raw: String, passphrase: String? = null): ParsedImport {
        val text = raw.removePrefix("\uFEFF").trim()
        if (text.isEmpty()) throw PasswordException.ImportInvalid("Файл пуст")
        if (text.toByteArray(Charsets.UTF_8).size > MAX_IMPORT_BYTES)
            throw PasswordException.ImportTooLarge("Файл больше ${MAX_IMPORT_BYTES / 1024} КБ — импорт отклонён")
        return if (text.startsWith("{")) parseJson(text, passphrase) else parseCsv(text)
    }

    private fun parseJson(text: String, passphrase: String?): ParsedImport {
        val root = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw PasswordException.ImportInvalid("Некорректный JSON: ${e.message ?: "ошибка разбора"}", e)
        }
        checkExportHeader(root)
        if (root.optBoolean("encrypted", false))
            return parseEncryptedJson(root, passphrase)
        return parseEntries(root)
    }

    /** Общие поля шапки экспорта: format и version (для открытого JSON и для расшифрованного). */
    private fun checkExportHeader(root: JSONObject) {
        val format = if (root.isNull("format")) "" else root.optString("format", "")
        if (format != FORMAT)
            throw PasswordException.ImportInvalid("Неизвестный формат экспорта: \"$format\" (ожидается \"$FORMAT\")")
        val version = root.optInt("version", -1)
        if (version > VERSION)
            throw PasswordException.ImportNewerVersion(version)
        if (version != VERSION)
            throw PasswordException.ImportInvalid("Неподдерживаемая версия экспорта: $version")
    }

    /**
     * PW-157: расшифровка encrypted-envelope (PBKDF2-HMAC-SHA256 → AES-256-GCM, AAD
     * `ladybird-passwords:v1`) и разбор внутреннего открытого JSON v1. Ничего не применяется
     * к хранилищу до успешного разбора всего файла.
     */
    private fun parseEncryptedJson(root: JSONObject, passphrase: String?): ParsedImport {
        val kdf = root.optString("kdf", "")
        if (kdf != KDF)
            throw PasswordException.ImportInvalid("Неподдерживаемая KDF экспорта: \"$kdf\" (ожидается \"$KDF\")")
        val cipher = root.optString("cipher", "")
        if (cipher != CIPHER)
            throw PasswordException.ImportInvalid("Неподдерживаемый шифр экспорта: \"$cipher\" (ожидается \"$CIPHER\")")
        val iterations = root.optInt("iterations", -1)
        if (iterations < MIN_PBKDF2_ITERATIONS || iterations > MAX_PBKDF2_ITERATIONS)
            throw PasswordException.ImportInvalid("Недопустимое число итераций PBKDF2: $iterations")
        if (passphrase.isNullOrEmpty())
            throw PasswordException.ImportEncrypted()
        val salt = PasswordCrypto.decodeBase64OrNull(root.optString("salt", ""))
            ?: throw PasswordException.ImportInvalid("Повреждено поле salt шифрованного экспорта")
        if (salt.size !in MIN_SALT_BYTES..MAX_SALT_BYTES)
            throw PasswordException.ImportInvalid("Недопустимый размер salt шифрованного экспорта")
        val iv = PasswordCrypto.decodeBase64OrNull(root.optString("iv", ""))
            ?: throw PasswordException.ImportInvalid("Повреждено поле iv шифрованного экспорта")
        if (iv.size != PasswordCrypto.IV_BYTES)
            throw PasswordException.ImportInvalid("Недопустимый размер iv шифрованного экспорта")
        val ciphertext = PasswordCrypto.decodeBase64OrNull(root.optString("ciphertext", ""))
            ?: throw PasswordException.ImportInvalid("Повреждено поле ciphertext шифрованного экспорта")
        if (ciphertext.size <= PasswordCrypto.TAG_BYTES)
            throw PasswordException.ImportInvalid("Слишком короткий ciphertext шифрованного экспорта")
        val key = try {
            PasswordCrypto.deriveExportKey(passphrase.toCharArray(), salt, iterations)
        } catch (e: Exception) {
            throw PasswordException.CryptoError("Не удалось получить ключ для расшифровки экспорта: ${e.javaClass.simpleName}", e)
        }
        val plaintext = try {
            try {
                PasswordCrypto.open(key, iv, ciphertext, PasswordCrypto.exportAad())
            } catch (_: AEADBadTagException) {
                // Неверный пароль или подмена AAD/ciphertext: GCM-тег не сошёлся.
                throw PasswordException.ImportDecryptFailed()
            } catch (e: GeneralSecurityException) {
                throw PasswordException.CryptoError("Не удалось расшифровать экспорт: ${e.javaClass.simpleName}", e)
            }
        } finally {
            key.fill(0)
        }
        val innerText = try {
            String(plaintext, Charsets.UTF_8)
        } finally {
            plaintext.fill(0)
        }
        val inner = try {
            JSONObject(innerText)
        } catch (e: JSONException) {
            throw PasswordException.ImportInvalid("Расшифрованные данные не являются JSON: ${e.message ?: "ошибка разбора"}", e)
        }
        checkExportHeader(inner)
        if (inner.optBoolean("encrypted", false))
            throw PasswordException.ImportInvalid("Внутри зашифрованного экспорта ожидался открытый JSON v1")
        return parseEntries(inner)
    }

    private fun parseEntries(root: JSONObject): ParsedImport {
        val array = root.optJSONArray("entries")
            ?: throw PasswordException.ImportInvalid("В экспорте нет списка entries")
        if (array.length() > MAX_IMPORT_ENTRIES)
            throw PasswordException.ImportTooLarge("Слишком много записей в экспорте: ${array.length()} (лимит $MAX_IMPORT_ENTRIES)")
        val entries = ArrayList<PasswordEntry>()
        val errors = ArrayList<String>()
        var skipped = 0
        val now = System.currentTimeMillis()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index)
            if (item == null) {
                skipped++
                addError(errors, "entries[$index]: не объект")
                continue
            }
            try {
                entries.add(VaultCodec.entryFromJson(item, generateIdIfMissing = true, now = now))
            } catch (e: PasswordException.InvalidEntry) {
                skipped++
                addError(errors, "entries[$index]: ${e.message}")
            }
        }
        return ParsedImport(PasswordExportFormat.JSON, entries, skipped, errors)
    }

    private fun parseCsv(text: String): ParsedImport {
        val records = parseCsvRecords(text)
        if (records.isEmpty()) throw PasswordException.ImportInvalid("CSV пуст")
        val header = records[0].map { it.trim().lowercase(Locale.ROOT) }
        val hasHeader = header.isNotEmpty() && header[0] == "origin"
        val columns = HashMap<String, Int>()
        if (hasHeader) {
            for ((index, name) in header.withIndex()) {
                if (name.isNotEmpty() && !columns.containsKey(name))
                    columns[name] = index
            }
            for (required in listOf("origin", "username", "password")) {
                if (!columns.containsKey(required))
                    throw PasswordException.ImportInvalid("В заголовке CSV нет обязательной колонки $required")
            }
        } else {
            // Без заголовка — фиксированный порядок колонок нашего экспорта.
            columns["origin"] = 0
            columns["username"] = 1
            columns["password"] = 2
            columns["title"] = 3
            columns["url"] = 4
            columns["createdat"] = 5
            columns["updatedat"] = 6
        }
        val data = if (hasHeader) records.drop(1) else records
        if (data.size > MAX_IMPORT_ENTRIES)
            throw PasswordException.ImportTooLarge("Слишком много строк в CSV: ${data.size} (лимит $MAX_IMPORT_ENTRIES)")
        val entries = ArrayList<PasswordEntry>()
        val errors = ArrayList<String>()
        var skipped = 0
        val now = System.currentTimeMillis()
        for ((dataIndex, row) in data.withIndex()) {
            // Пустые строки (в т.ч. хвостовые переводы строк) не считаем ошибкой.
            if (row.isEmpty() || (row.size == 1 && row[0].isEmpty())) continue
            val lineNumber = dataIndex + (if (hasHeader) 2 else 1)
            fun cell(name: String): String? = columns[name]?.let { index -> row.getOrNull(index) }
            try {
                val originText = cell("origin")?.trim().orEmpty()
                if (originText.isEmpty()) throw PasswordException.InvalidEntry("пустой origin")
                val origin = PasswordOrigins.normalize(originText)
                    ?: throw PasswordException.InvalidEntry("origin не http(s)-адрес: \"${originText.take(80)}\"")
                val username = cell("username").orEmpty()
                if (username.isEmpty()) throw PasswordException.InvalidEntry("пустой логин")
                val password = cell("password").orEmpty()
                if (password.isEmpty()) throw PasswordException.InvalidEntry("пустой пароль")
                val title = cell("title")?.takeIf { it.isNotEmpty() }
                val url = cell("url")?.takeIf { it.isNotEmpty() }
                val createdRaw = cell("createdat")?.trim()?.toLongOrNull() ?: 0L
                val updatedRaw = cell("updatedat")?.trim()?.toLongOrNull() ?: 0L
                val created = if (createdRaw > 0) createdRaw else if (updatedRaw > 0) updatedRaw else now
                val updated = if (updatedRaw > 0) updatedRaw else created
                entries.add(
                    PasswordEntry(
                        id = UUID.randomUUID().toString(),
                        origin = origin,
                        username = username,
                        password = password,
                        title = title,
                        url = url,
                        createdAt = created,
                        updatedAt = updated,
                    ),
                )
            } catch (e: PasswordException.InvalidEntry) {
                skipped++
                addError(errors, "строка $lineNumber: ${e.message}")
            }
        }
        return ParsedImport(PasswordExportFormat.CSV, entries, skipped, errors)
    }

    /**
     * RFC 4180 parser: поля в кавычках могут содержать запятые, CR/LF и удвоенные кавычки.
     * Принимает CRLF, LF и CR как разделители записей; незакрытая кавычка — ImportInvalid.
     */
    internal fun parseCsvRecords(text: String): List<List<String>> {
        val records = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var index = 0
        val length = text.length
        fun endField() {
            row.add(field.toString())
            field.setLength(0)
        }
        fun endRecord() {
            endField()
            records.add(row)
            row = ArrayList()
        }
        while (index < length) {
            val c = text[index]
            if (inQuotes) {
                if (c == '"') {
                    if (index + 1 < length && text[index + 1] == '"') {
                        field.append('"')
                        index += 2
                    } else {
                        inQuotes = false
                        index++
                    }
                } else {
                    field.append(c)
                    index++
                }
                continue
            }
            when (c) {
                '"' -> {
                    if (field.isNotEmpty())
                        throw PasswordException.ImportInvalid("CSV: кавычка внутри незакавыченного поля (позиция $index)")
                    inQuotes = true
                    index++
                }
                ',' -> {
                    endField()
                    index++
                }
                '\r' -> {
                    if (index + 1 < length && text[index + 1] == '\n') index++
                    endRecord()
                    index++
                }
                '\n' -> {
                    endRecord()
                    index++
                }
                else -> {
                    field.append(c)
                    index++
                }
            }
        }
        if (inQuotes) throw PasswordException.ImportInvalid("CSV: незакрытая кавычка в поле")
        if (field.isNotEmpty() || row.isNotEmpty()) endRecord()
        return records
    }

    // ---------------------------------------------------------------------------------------
    // Импорт: слияние
    // ---------------------------------------------------------------------------------------

    /**
     * Сливает разобранные записи с текущими: ключ (origin, username). Совпадение обновляет
     * password/title/url и updatedAt, сохраняя id и createdAt; новая пара — добавляется.
     * Превышение лимита записей — ImportTooLarge (ничего не применяется).
     */
    internal fun merge(existing: List<PasswordEntry>, imported: List<PasswordEntry>): MergedImport {
        val result = existing.toMutableList()
        val byKey = HashMap<String, Int>()
        for ((index, entry) in result.withIndex())
            byKey[keyOf(entry.origin, entry.username)] = index
        var added = 0
        var updated = 0
        val now = System.currentTimeMillis()
        for (entry in imported) {
            val key = keyOf(entry.origin, entry.username)
            val index = byKey[key]
            if (index == null) {
                if (result.size >= VaultCodec.MAX_ENTRIES)
                    throw PasswordException.ImportTooLarge("Импорт превысит лимит записей (${VaultCodec.MAX_ENTRIES}); файл не применён")
                byKey[key] = result.size
                result.add(entry)
                added++
            } else {
                val old = result[index]
                result[index] = old.copy(
                    password = entry.password,
                    title = entry.title ?: old.title,
                    url = entry.url ?: old.url,
                    updatedAt = maxOf(old.updatedAt, entry.updatedAt, now),
                )
                updated++
            }
        }
        return MergedImport(result, added, updated)
    }

    private fun keyOf(origin: String, username: String): String = "$origin\u0000$username"

    private fun addError(errors: MutableList<String>, message: String) {
        if (errors.size < MAX_REPORT_ERRORS)
            errors.add(message)
    }
}
