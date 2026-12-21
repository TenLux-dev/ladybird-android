/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.Locale
import java.util.UUID

/**
 * PW-137 (M1): модель записи менеджера паролей.
 *
 * Ключ записи — (origin, username); origin канонический (`scheme://host[:port]`, см. [PasswordOrigins]).
 * Пароль — обычная строка: в памяти он живёт только в [PasswordSession], на диск попадает
 * лишь внутри AES-GCM ciphertext, в Intent/Bundle/логи/SharedPreferences не кладётся.
 */
data class PasswordEntry(
    val id: String,
    val origin: String,
    val username: String,
    val password: String,
    val title: String? = null,
    val url: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

/**
 * Конверт зашифрованного хранилища (`filesDir/passwords/vault.json`).
 *
 * `iv` — Base64 от 12 байт, `ciphertext` — Base64 от AES-256-GCM ciphertext||tag(16).
 * AAD не хранится в файле: это константа `ladybird-vault:v1` (PasswordCrypto).
 */
data class VaultEnvelope(
    val format: String,
    val version: Int,
    val keyAlias: String,
    val auth: String,
    val iv: String,
    val ciphertext: String,
    val updatedAt: Long = 0L,
)

/**
 * Канонизация origin для ключа (origin, username) и поиска.
 *
 * Правила: только `http`/`https`; `scheme://host[:port]`; scheme и host — lower-case;
 * default-порт (443/80) отбрасывается; путь/query/fragment отбрасываются; userinfo
 * запрещён. Поддомены НЕ сворачиваются: `https://example.com` и `https://www.example.com` —
 * разные origin, сравнение всегда точное (строковое равенство канонических форм).
 */
object PasswordOrigins {
    const val HTTP = "http"
    const val HTTPS = "https"
    private const val MAX_LENGTH = 2048

    fun normalize(raw: String?): String? {
        val text = raw?.trim() ?: return null
        if (text.isEmpty() || text.length > MAX_LENGTH) return null
        if (text.any { it.isWhitespace() || it.isISOControl() }) return null
        val uri = try {
            URI(text)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != HTTP && scheme != HTTPS) return null
        if (uri.rawUserInfo != null) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host.isEmpty()) return null
        // Путь/query/fragment на origin не влияют и в каноническую форму не попадают.
        val port = uri.port
        if (port < -1 || port > 65535 || port == 0) return null
        val defaultPort = if (scheme == HTTPS) 443 else 80
        val authority = if (port == -1 || port == defaultPort) host else "$host:$port"
        if (authority.any { it == '/' || it == '?' || it == '#' || it == '@' || it == '\\' }) return null
        return "$scheme://$authority"
    }

    /** true, если строка — канонический https-origin. */
    fun isHttpsCanonical(origin: String?): Boolean = origin != null && origin.startsWith("https://") && normalize(origin) == origin

    /** Канонический origin, но только для https (ручной ввод и сохранение из формы — MVP только https). */
    fun httpsOrigin(raw: String?): String? = normalize(raw)?.takeIf { it.startsWith("https://") }
}

/**
 * Кодеки vault: JSON конверта (`VaultEnvelope`), JSON plaintext (`{schema:1, entries:[...]}`)
 * и цепочки миграций. Без Android-зависимостей, кроме org.json.
 */
object VaultCodec {
    const val ENVELOPE_FORMAT = "ladybird-vault"
    const val ENVELOPE_VERSION = 1
    const val PLAINTEXT_SCHEMA = 1
    const val MAX_ENTRIES = 5000
    const val MAX_PLAINTEXT_BYTES = 16 * 1024 * 1024
    const val MAX_ENVELOPE_BYTES = 64 * 1024 * 1024

    fun encodeEnvelope(envelope: VaultEnvelope): String = JSONObject().apply {
        put("format", envelope.format)
        put("version", envelope.version)
        put("keyAlias", envelope.keyAlias)
        put("auth", envelope.auth)
        put("iv", envelope.iv)
        put("ciphertext", envelope.ciphertext)
        put("updatedAt", envelope.updatedAt)
    }.toString()

    /**
     * Разбирает и валидирует envelope. Более новая версия/чужой формат — типизированный
     * отказ (VaultUnsupportedVersion / VaultUnsupportedFormat), битые поля — VaultCorrupt.
     */
    fun decodeEnvelope(text: String): VaultEnvelope {
        val json = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw PasswordException.VaultCorrupt("Файл хранилища не является корректным JSON", e)
        }
        val format = optText(json, "format")
        if (format != ENVELOPE_FORMAT)
            throw PasswordException.VaultUnsupportedFormat(format.ifEmpty { "<нет>" })
        val version = json.optInt("version", -1)
        if (version < 1)
            throw PasswordException.VaultCorrupt("Некорректная версия хранилища: $version")
        if (version > ENVELOPE_VERSION)
            throw PasswordException.VaultUnsupportedVersion(version)
        val migrated = migrateEnvelope(json, version)

        val keyAlias = optText(migrated, "keyAlias")
        val auth = optText(migrated, "auth")
        val iv = optText(migrated, "iv")
        val ciphertext = optText(migrated, "ciphertext")
        val updatedAt = optLong(migrated, "updatedAt")
        if (keyAlias.isEmpty()) throw PasswordException.VaultCorrupt("В vault.json нет keyAlias")
        if (auth.isEmpty()) throw PasswordException.VaultCorrupt("В vault.json нет auth")
        val ivBytes = PasswordCrypto.decodeBase64OrNull(iv)
            ?: throw PasswordException.VaultCorrupt("Поле iv в vault.json — не Base64")
        if (ivBytes.size != PasswordCrypto.IV_BYTES)
            throw PasswordException.VaultCorrupt("Поле iv в vault.json должно быть 12 байт (сейчас ${ivBytes.size})")
        val ciphertextBytes = PasswordCrypto.decodeBase64OrNull(ciphertext)
            ?: throw PasswordException.VaultCorrupt("Поле ciphertext в vault.json — не Base64")
        if (ciphertextBytes.size <= PasswordCrypto.TAG_BYTES)
            throw PasswordException.VaultCorrupt("Поле ciphertext в vault.json слишком короткое")
        return VaultEnvelope(
            format = format,
            version = version,
            keyAlias = keyAlias,
            auth = auth,
            iv = iv,
            ciphertext = ciphertext,
            updatedAt = updatedAt,
        )
    }

    /**
     * Цепочка миграций envelope. Сейчас актуальна только версия 1.
     * Для будущего v2: `1 -> 2` преобразует JSON и возвращает его; decodeEnvelope
     * продолжит читать уже канонические поля (при необходимости добавьте шаг 2 -> 3 и т.д.).
     */
    private fun migrateEnvelope(json: JSONObject, version: Int): JSONObject = when (version) {
        ENVELOPE_VERSION -> json
        else -> throw PasswordException.VaultUnsupportedVersion(version)
    }

    /** JSON plaintext: `{"schema":1,"entries":[{id,origin,username,password,title?,url?,createdAt,updatedAt}]}`. */
    fun encodePlaintext(entries: List<PasswordEntry>): ByteArray {
        val array = JSONArray()
        for (entry in entries)
            array.put(entryToJson(entry))
        val root = JSONObject()
        root.put("schema", PLAINTEXT_SCHEMA)
        root.put("entries", array)
        return root.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * Разбирает расшифрованный plaintext. `schema` новее поддерживаемой — read-only отказ
     * (VaultUnsupportedVersion), без частичного чтения. Любая битая запись — VaultCorrupt.
     */
    fun decodePlaintext(bytes: ByteArray): List<PasswordEntry> {
        if (bytes.size > MAX_PLAINTEXT_BYTES)
            throw PasswordException.VaultCorrupt("Расшифрованные данные хранилища слишком большие")
        val text = String(bytes, Charsets.UTF_8)
        val json = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw PasswordException.VaultCorrupt("Расшифрованные данные хранилища не JSON", e)
        }
        val schema = json.optInt("schema", -1)
        if (schema < 1) throw PasswordException.VaultCorrupt("В данных хранилища нет схемы")
        if (schema > PLAINTEXT_SCHEMA) throw PasswordException.VaultUnsupportedVersion(schema)
        val migrated = migratePlaintext(json, schema)
        val array = migrated.optJSONArray("entries")
            ?: throw PasswordException.VaultCorrupt("В данных хранилища нет списка записей")
        if (array.length() > MAX_ENTRIES)
            throw PasswordException.VaultCorrupt("Слишком много записей в хранилище: ${array.length()} (лимит $MAX_ENTRIES)")
        val now = System.currentTimeMillis()
        val result = ArrayList<PasswordEntry>(array.length())
        val seenIds = HashSet<String>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index)
                ?: throw PasswordException.VaultCorrupt("Запись #$index в хранилище — не объект")
            val entry = try {
                entryFromJson(item, generateIdIfMissing = false, now = now)
            } catch (e: PasswordException.InvalidEntry) {
                throw PasswordException.VaultCorrupt("Запись #$index в хранилище повреждена: ${e.message}", e)
            }
            if (!seenIds.add(entry.id))
                throw PasswordException.VaultCorrupt("В хранилище повторяется id записи: ${entry.id}")
            result.add(entry)
        }
        return result
    }

    /** Цепочка миграций plaintext по полю `schema`. Сейчас актуальна только схема 1. */
    private fun migratePlaintext(json: JSONObject, schema: Int): JSONObject = when (schema) {
        PLAINTEXT_SCHEMA -> json
        else -> throw PasswordException.VaultUnsupportedVersion(schema)
    }

    fun entryToJson(entry: PasswordEntry): JSONObject = JSONObject().apply {
        put("id", entry.id)
        put("origin", entry.origin)
        put("username", entry.username)
        put("password", entry.password)
        if (entry.title != null) put("title", entry.title)
        if (entry.url != null) put("url", entry.url)
        put("createdAt", entry.createdAt)
        put("updatedAt", entry.updatedAt)
    }

    /**
     * Разбирает одну запись (plaintext vault или элемент экспорта). Неизвестные поля
     * игнорируются; отсутствующий id генерируется только для импорта. Бросает
     * InvalidEntry с причиной — вызывающий решает: VaultCorrupt (vault) или skipped (импорт).
     */
    fun entryFromJson(json: JSONObject, generateIdIfMissing: Boolean, now: Long): PasswordEntry {
        val rawId = optText(json, "id").trim()
        if (rawId.isEmpty() && !generateIdIfMissing)
            throw PasswordException.InvalidEntry("нет id")
        val rawOrigin = optText(json, "origin")
        val origin = PasswordOrigins.normalize(rawOrigin)
            ?: throw PasswordException.InvalidEntry("origin не http(s)-адрес: \"${rawOrigin.take(80)}\"")
        val username = optText(json, "username")
        if (username.isEmpty())
            throw PasswordException.InvalidEntry("пустой логин")
        val password = optText(json, "password")
        if (password.isEmpty())
            throw PasswordException.InvalidEntry("пустой пароль")
        val title = optText(json, "title").takeIf { it.isNotEmpty() }
        val url = optText(json, "url").takeIf { it.isNotEmpty() }
        val createdAtRaw = optLong(json, "createdAt")
        val updatedAtRaw = optLong(json, "updatedAt")
        val created = if (createdAtRaw > 0) createdAtRaw else if (updatedAtRaw > 0) updatedAtRaw else now
        val updated = if (updatedAtRaw > 0) updatedAtRaw else created
        return PasswordEntry(
            id = rawId.ifEmpty { UUID.randomUUID().toString() },
            origin = origin,
            username = username,
            password = password,
            title = title,
            url = url,
            createdAt = created,
            updatedAt = updated,
        )
    }

    /**
     * Строковое поле, устойчивое к явному `null`: на Android org.json.optString для
     * `JSONObject.NULL` может вернуть строку "null", поэтому null/отсутствие — это "".
     */
    private fun optText(json: JSONObject, name: String): String {
        if (!json.has(name) || json.isNull(name)) return ""
        return json.optString(name, "")
    }

    private fun optLong(json: JSONObject, name: String): Long {
        if (!json.has(name) || json.isNull(name)) return 0L
        return when (val value = json.opt(name)) {
            is Number -> value.toLong()
            is String -> value.trim().toLongOrNull() ?: 0L
            else -> 0L
        }
    }
}

/**
 * PW-137 (M1): файловое хранилище `filesDir/passwords/vault.json`.
 *
 * Здесь нет ключей и расшифровки: только чтение/валидация/атомарная запись envelope.
 * Запись: temp в том же каталоге → fsync → (старый primary → `vault.bak`) → rename(temp, primary)
 * → best-effort fsync каталога. Права файлов — 0600 (owner rw), каталог — 0700.
 *
 * Битый/чужой/более новый файл НЕ удаляется и НЕ перезаписывается: readEnvelope бросает
 * типизированную PasswordException. Удаление — только явным PasswordStore.deleteAll()
 * (кнопка «Сбросить хранилище» после подтверждения).
 */
class PasswordStore(private val directory: File) {
    private val primary = File(directory, FILE_NAME)
    private val backup = File(directory, BACKUP_NAME)
    private val temp = File(directory, TEMP_NAME)
    private val backupTemp = File(directory, BACKUP_TEMP_NAME)

    fun vaultFile(): File = primary

    fun backupFile(): File = backup

    /** Есть ли на диске хоть что-то похожее на хранилище (primary или резервная копия). */
    fun hasVault(): Boolean = primary.exists() || backup.exists()

    /**
     * Читает и валидирует envelope. null — хранилища ещё нет (ни vault.json, ни vault.bak):
     * это штатное «пустое хранилище». Если primary пропал, а .bak остался — это не пустота,
     * а повреждённое состояние: VaultCorrupt (молча начинать с нуля нельзя — потеряем бэкап).
     */
    fun readEnvelope(): VaultEnvelope? {
        if (primary.exists()) {
            if (!primary.isFile) throw PasswordException.VaultCorrupt("vault.json — не файл")
            if (primary.length() > VaultCodec.MAX_ENVELOPE_BYTES)
                throw PasswordException.VaultCorrupt("Файл vault.json слишком большой (${primary.length()} байт)")
            val text = try {
                primary.readText(Charsets.UTF_8)
            } catch (e: IOException) {
                throw PasswordException.VaultIo("Не удалось прочитать vault.json", e)
            } catch (e: SecurityException) {
                throw PasswordException.VaultIo("Нет доступа к vault.json", e)
            }
            return VaultCodec.decodeEnvelope(text)
        }
        if (backup.exists()) {
            throw PasswordException.VaultCorrupt(
                "Основной файл vault.json отсутствует, но есть резервная копия vault.bak. Файл не изменён — восстановите хранилище из экспорта или сбросьте его.",
            )
        }
        return null
    }

    /**
     * Атомарно сохраняет envelope. Предыдущее поколение остаётся в `vault.bak`.
     * При любой ошибке бросает VaultIo/VaultCorrupt; существующий primary не удаляется
     * до успешной записи temp и обновления .bak.
     */
    @Synchronized
    fun writeEnvelope(envelope: VaultEnvelope) {
        val bytes = VaultCodec.encodeEnvelope(envelope).toByteArray(Charsets.UTF_8)
        if (bytes.size > VaultCodec.MAX_ENVELOPE_BYTES)
            throw PasswordException.VaultIo("Envelope слишком большой для записи (${bytes.size} байт)")
        ensureDirectory()
        try {
            // 1) Новое поколение целиком во временный файл + fsync.
            writeDurably(temp, bytes)
            // 2) Предыдущее поколение — в vault.bak (через temp + fsync + rename).
            if (primary.exists()) {
                val previous = try {
                    primary.readBytes()
                } catch (e: IOException) {
                    throw PasswordException.VaultIo("Не удалось прочитать предыдущее поколение vault.json для резервной копии", e)
                }
                writeDurably(backupTemp, previous)
                if (!backupTemp.renameTo(backup)) {
                    backupTemp.delete()
                    throw PasswordException.VaultIo("Не удалось заменить резервную копию vault.bak")
                }
            }
            // 3) Атомарная подмена primary (rename(2) в той же ФС; Android/Linux заменяет существующий файл).
            if (!temp.renameTo(primary)) {
                temp.delete()
                throw PasswordException.VaultIo("Не удалось заменить vault.json (rename не выполнен)")
            }
            syncDirectory()
        } catch (e: PasswordException) {
            throw e
        } catch (e: IOException) {
            throw PasswordException.VaultIo("Не удалось записать хранилище: ${e.javaClass.simpleName}", e)
        } catch (e: SecurityException) {
            throw PasswordException.VaultIo("Нет доступа к каталогу хранилища", e)
        }
    }

    /**
     * Удаляет vault.json, vault.bak, временные файлы и несекретный индекс PW-143 (`index.json`).
     * Вызывается ТОЛЬКО при явном сбросе хранилища пользователем (после подтверждения); при
     * ошибках чтения/расшифровки не используется.
     */
    @Synchronized
    fun deleteAll() {
        for (file in listOf(primary, backup, temp, backupTemp)) {
            try {
                if (file.exists() && !file.delete())
                    throw PasswordException.VaultIo("Не удалось удалить ${file.name}")
            } catch (e: SecurityException) {
                throw PasswordException.VaultIo("Нет доступа к ${file.name}", e)
            }
        }
        // PW-143: индекс несекретный и производный от vault — удаляем best-effort; его сбой
        // не должен превращать успешный сброс хранилища в ошибку (файл перезапишется/почистится
        // при следующем unlock/wipe, а битый индекс трактуется как неизвестный).
        for (file in listOf(File(directory, INDEX_NAME), File(directory, INDEX_TEMP_NAME))) {
            try {
                if (file.exists()) file.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun ensureDirectory() {
        if (directory.exists()) {
            if (!directory.isDirectory)
                throw PasswordException.VaultIo("Путь каталога хранилища занят файлом")
            return
        }
        if (!directory.mkdirs() && !directory.isDirectory)
            throw PasswordException.VaultIo("Не удалось создать каталог хранилища")
        // Каталог — только владельцу (0700); приложение и так в своей песочнице, это defense in depth.
        try {
            directory.setReadable(false, false)
            directory.setWritable(false, false)
            directory.setExecutable(false, false)
            directory.setReadable(true, true)
            directory.setWritable(true, true)
            directory.setExecutable(true, true)
        } catch (_: SecurityException) {
        }
    }

    private fun writeDurably(file: File, bytes: ByteArray) {
        FileOutputStream(file, false).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        restrictFilePermissions(file)
    }

    private fun restrictFilePermissions(file: File) {
        try {
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setExecutable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        } catch (_: SecurityException) {
        }
    }

    /** fsync каталога: best-effort (не на всех ФС/устройствах каталог открывается как файл). */
    private fun syncDirectory() {
        try {
            FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (_: Exception) {
        }
    }

    companion object {
        const val DIR_NAME = "passwords"
        const val FILE_NAME = "vault.json"
        const val BACKUP_NAME = "vault.bak"
        /** PW-143: несекретный индекс записей (id/origin/username) рядом с vault; см. [PasswordIndex]. */
        const val INDEX_NAME = "index.json"
        const val INDEX_TEMP_NAME = "index.json.tmp"
        private const val TEMP_NAME = "vault.json.tmp"
        private const val BACKUP_TEMP_NAME = "vault.bak.tmp"

        fun forApp(context: Context): PasswordStore = PasswordStore(File(context.applicationContext.filesDir, DIR_NAME))
    }
}
