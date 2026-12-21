/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * PW-143 (B3): лёгкий НЕСЕКРЕТНЫЙ индекс записей vault — только `id`, `origin`, `username`.
 *
 * Зачем: пока сессия [PasswordSession] заблокирована, расшифрованного списка нет, но нужно
 * понимать, есть ли уже запись для origin (пилюля «🔑 Пароль») и для пары origin+username
 * (шторка «Обновить пароль?» вместо «Сохранить пароль?», тост «Пароль обновлён»). Индекс
 * лежит рядом с vault в `filesDir/passwords/index.json` (права 0600, атомарная запись через
 * `index.json.tmp` → rename). Паролей, title, url и любых иных секретов здесь нет.
 *
 * Источник правды — зашифрованный vault; индекс лишь производная от него:
 *  - пересобирается из расшифрованных записей при каждом успешном unlock ([replaceAll]);
 *  - обновляется после каждого успешного commit (add/update/delete/deleteAll/import);
 *  - очищается при wipe/сбросе и при отсутствии vault;
 *  - битый/отсутствующий/чужой индекс не ошибка: [isKnown] == false, UI откатывается к
 *    прежнему поведению, следующий успешный unlock пересоберёт индекс.
 *
 * Все методы — main thread (как и [PasswordSession]); @Synchronized — страховка от случайного
 * вызова не с main-потока.
 */
class PasswordIndex(private val directory: File) {
    /** Одна запись индекса: ровно то, что нужно для выбора текста шторки/пилюли. Без пароля. */
    data class Item(val id: String, val origin: String, val username: String)

    private var items: List<Item> = emptyList()
    private var known = false

    /** Читает `index.json`. Нет файла/битый/чужая версия → индекс «неизвестен» ([isKnown] == false). */
    @Synchronized
    fun load() {
        val file = File(directory, PasswordStore.INDEX_NAME)
        if (!file.exists()) {
            items = emptyList()
            known = false
            return
        }
        val parsed = try {
            parse(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
        if (parsed == null) {
            items = emptyList()
            known = false
            return
        }
        items = parsed
        known = true
    }

    /** true — индекс прочитан/построен и ему можно доверять; false — неизвестен (legacy/битый). */
    @Synchronized
    fun isKnown(): Boolean = known

    /** Есть ли в индексе хотя бы одна запись для точного origin. */
    @Synchronized
    fun hasOrigin(origin: String): Boolean = items.any { it.origin == origin }

    /** Есть ли в индексе запись ровно для пары origin+username (так же, как ищет [PasswordSession.add]). */
    @Synchronized
    fun hasEntry(origin: String, username: String): Boolean =
        items.any { it.origin == origin && it.username == username }

    /**
     * Заменяет индекс актуальным списком записей vault (id/origin/username) и атомарно пишет
     * `index.json`. Ошибку записи пробрасывает; in-memory состояние уже обновлено.
     */
    @Synchronized
    fun replaceAll(entries: List<PasswordEntry>) {
        val next = entries.map { Item(it.id, it.origin, it.username) }
        items = next
        known = true
        persist(next)
    }

    /** Полностью очищает индекс и удаляет его файлы (wipe/сброс, vault отсутствует/пуст). */
    @Synchronized
    fun clear() {
        items = emptyList()
        known = false
        for (name in listOf(PasswordStore.INDEX_NAME, PasswordStore.INDEX_TEMP_NAME)) {
            try {
                val file = File(directory, name)
                if (file.exists()) file.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun persist(list: List<Item>) {
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory)
            throw IOException("Не удалось создать каталог индекса паролей")
        if (!directory.isDirectory)
            throw IOException("Путь каталога индекса паролей занят файлом")
        val array = JSONArray()
        for (item in list) {
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("origin", item.origin)
                    put("username", item.username)
                },
            )
        }
        val text = JSONObject().apply {
            put("format", FORMAT)
            put("version", VERSION)
            put("entries", array)
        }.toString()
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES)
            throw IOException("Индекс паролей слишком большой (${bytes.size} байт)")
        val temp = File(directory, PasswordStore.INDEX_TEMP_NAME)
        val primary = File(directory, PasswordStore.INDEX_NAME)
        try {
            FileOutputStream(temp, false).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            restrictFilePermissions(temp)
            if (!temp.renameTo(primary)) {
                temp.delete()
                throw IOException("Не удалось заменить index.json (rename не выполнен)")
            }
            restrictFilePermissions(primary)
        } catch (e: IOException) {
            throw e
        } catch (e: SecurityException) {
            throw IOException("Нет доступа к каталогу индекса паролей: ${e.javaClass.simpleName}", e)
        }
    }

    /**
     * Разбор `index.json`. Строгая проверка формата/версии; отдельные невалидные элементы
     * пропускаются (индекс — вспомогательный). null — файл не наш/битый целиком.
     */
    private fun parse(text: String): List<Item>? {
        if (text.length > MAX_CHARS) return null
        val root = try {
            JSONObject(text)
        } catch (_: Exception) {
            return null
        }
        if (optText(root, "format") != FORMAT) return null
        if (root.optInt("version", -1) != VERSION) return null
        val array = root.optJSONArray("entries") ?: return null
        if (array.length() > VaultCodec.MAX_ENTRIES) return null
        val out = ArrayList<Item>(array.length())
        val seenIds = HashSet<String>()
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: continue
            val id = optText(obj, "id").trim()
            val origin = optText(obj, "origin").trim()
            val username = optText(obj, "username")
            if (id.isEmpty() || origin.isEmpty() || username.isEmpty()) continue
            if (origin.any { it.isWhitespace() || it.isISOControl() }) continue
            if (username.any { it.isISOControl() }) continue
            if (seenIds.add(id)) out.add(Item(id, origin, username))
        }
        return out
    }

    /** null/отсутствие → "", а не строка "null" (см. комментарий в VaultCodec.optText). */
    private fun optText(json: JSONObject, name: String): String {
        if (!json.has(name) || json.isNull(name)) return ""
        return json.optString(name, "")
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

    companion object {
        const val FORMAT = "ladybird-pw-index"
        const val VERSION = 1
        /** Верхний предел размера index.json (с запасом на 5000 записей). */
        const val MAX_BYTES = 4 * 1024 * 1024
        private const val MAX_CHARS = MAX_BYTES
    }
}
