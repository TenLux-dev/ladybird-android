/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.Locale

/**
 * B5: перенос закладок без облака — только чистый Kotlin + org.json, без Android API,
 * чтобы логику можно было прогнать JVM-тестами вне Gradle (см. отчёт B5-IMPORT-EXPORT-240.md).
 *
 * Формат JSON v1 (родной, без потерь):
 * `{"format":"ladybird-bookmarks","version":1,"exportedAt":"ISO-8601",
 *   "bookmarks":[{"url":"https://…","title":"…","addedAt":1730000000000}]}`
 * `addedAt` — миллисекунды epoch (как в SharedPreferences хранилища закладок).
 *
 * Формат Netscape HTML (совместим с закладками Chrome/Firefox/прочих браузеров):
 * `<!DOCTYPE NETSCAPE-Bookmark-file-1>` … `<DL><p><DT><A HREF="…" ADD_DATE="секунды">Название</A></DL><p>`.
 * `ADD_DATE` в Netscape — секунды epoch; при импорте принимаются и секунды, и миллисекунды.
 *
 * Правила импорта (общие для обоих форматов):
 *  - принимаются только ссылки http:// и https:// (javascript:, file:, data: и т.п. отбрасываются);
 *  - битые записи и неподдерживаемые ссылки не роняют импорт: они считаются в skipped;
 *  - дубликаты внутри файла отбрасываются (побеждает первое вхождение);
 *  - MERGE: текущие закладки остаются; новая ссылка добавляется; для уже существующей ссылки
 *    обновляется только название, если в файле оно непустое и отличается (addedAt сохраняется);
 *    иначе запись считается skipped (уже есть);
 *  - REPLACE: текущие закладки заменяются содержимым файла (подтверждается в UI);
 *  - лимиты: 5 МБ и 10 000 записей; более новый version/чужой format — отказ без изменений.
 */
data class BookmarkItem(
    val url: String,
    val title: String,
    val addedAt: Long,
    /** W1: явный порядок показа (0..n-1); null — старая запись/импорт без порядка (по addedAt desc). */
    val order: Long? = null,
)

enum class BookmarkFormat { JSON, NETSCAPE_HTML }

enum class BookmarkMergeMode { MERGE, REPLACE }

/** Причина отказа импорта целиком; UI переводит её в строку R.string.bookmarks_import_*. */
enum class BookmarkImportError { UNSUPPORTED_FORMAT, NEWER_VERSION, TOO_LARGE, TOO_MANY_ENTRIES, CORRUPT }

class BookmarkImportException(val reason: BookmarkImportError, val detail: String? = null) : Exception(detail ?: reason.name)

/** Причина, по которой отдельная запись файла не попала в закладки. */
enum class BookmarkIssueReason { NOT_OBJECT, INVALID_URL, DUPLICATE_IN_FILE, ALREADY_PRESENT }

data class BookmarkIssue(val index: Int, val reason: BookmarkIssueReason)

/** Результат разбора файла до применения к хранилищу. */
data class ParsedBookmarks(
    val format: BookmarkFormat,
    val items: List<BookmarkItem>,
    val issues: List<BookmarkIssue>,
)

/** Результат слияния с текущими закладками; [bookmarks] — готовая новая база целиком. */
data class BookmarkImportResult(
    val bookmarks: List<BookmarkItem>,
    val added: Int,
    val updated: Int,
    val issues: List<BookmarkIssue>,
) {
    val skipped: Int get() = issues.size
}

object BookmarkTransfer {
    const val FORMAT = "ladybird-bookmarks"
    const val VERSION = 1
    const val MAX_IMPORT_BYTES = 5 * 1024 * 1024
    const val MAX_IMPORT_ENTRIES = 10_000
    const val MAX_URL_LENGTH = 8192
    const val MAX_TITLE_LENGTH = 1024

    private val ANCHOR = Regex("(?is)<a\\s+([^>]*)>(.*?)</a\\s*>")
    private val ATTR = Regex("([a-zA-Z_:][-a-zA-Z0-9_:.]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))")
    private val TAG = Regex("(?is)<[^>]*>")
    private val ENTITY = Regex("&#(\\d+);|&#[xX]([0-9a-fA-F]+);|&([a-zA-Z]+);")
    private val WHITESPACE = Regex("\\s+")

    /** Именованные HTML-сущности, которые реально встречаются в экспорте закладок браузеров. */
    private val NAMED_ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "laquo" to "\u00AB", "raquo" to "\u00BB", "mdash" to "\u2014", "ndash" to "\u2013",
        "hellip" to "\u2026", "lsquo" to "\u2018", "rsquo" to "\u2019", "ldquo" to "\u201C",
        "rdquo" to "\u201D", "bull" to "\u2022", "middot" to "\u00B7", "copy" to "\u00A9",
        "reg" to "\u00AE", "trade" to "\u2122", "deg" to "\u00B0", "euro" to "\u20AC",
        "pound" to "\u00A3", "yen" to "\u00A5", "sect" to "\u00A7", "para" to "\u00B6",
        "times" to "\u00D7", "divide" to "\u00F7", "plusmn" to "\u00B1", "frac12" to "\u00BD",
    )

    // ---------------------------------------------------------------------------------------
    // Экспорт
    // ---------------------------------------------------------------------------------------

    fun exportJson(bookmarks: List<BookmarkItem>, exportedAt: Instant = Instant.now()): String {
        val array = JSONArray()
        for (bookmark in bookmarks) {
            array.put(JSONObject().apply {
                put("url", bookmark.url)
                put("title", bookmark.title)
                put("addedAt", bookmark.addedAt)
                // W1: порядок пишем только если он явный; старые импортеры лишнее поле игнорируют.
                bookmark.order?.let { put("order", it) }
            })
        }
        return JSONObject().apply {
            put("format", FORMAT)
            put("version", VERSION)
            put("exportedAt", exportedAt.toString())
            put("bookmarks", array)
        }.toString(2)
    }

    fun exportNetscapeHtml(bookmarks: List<BookmarkItem>): String {
        val out = StringBuilder()
        out.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\r\n")
        out.append("<!-- This is an automatically generated file by Limes.\r\n")
        out.append("     It can be imported by Limes and other browsers. DO NOT EDIT! -->\r\n")
        out.append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\r\n")
        out.append("<TITLE>Bookmarks</TITLE>\r\n")
        out.append("<H1>Bookmarks</H1>\r\n")
        out.append("<DL><p>\r\n")
        for (bookmark in bookmarks) {
            val title = bookmark.title.replace(WHITESPACE, " ").trim().ifEmpty { bookmark.url }
            out.append("    <DT><A HREF=\"").append(escapeHtml(bookmark.url)).append('"')
            if (bookmark.addedAt > 0)
                out.append(" ADD_DATE=\"").append(bookmark.addedAt / 1000).append('"')
            out.append('>').append(escapeHtml(title)).append("</A>\r\n")
        }
        out.append("</DL><p>\r\n")
        return out.toString()
    }

    // ---------------------------------------------------------------------------------------
    // Разбор
    // ---------------------------------------------------------------------------------------

    fun detectFormat(text: String): BookmarkFormat? {
        val trimmed = stripBom(text).trimStart()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) return BookmarkFormat.JSON
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.contains("<!doctype netscape") || lower.contains("<dl") || lower.contains("<a ") || lower.contains("<a\t"))
            return BookmarkFormat.NETSCAPE_HTML
        return null
    }

    /**
     * Разбирает текст файла, но ничего не пишет в хранилище.
     * Бросает [BookmarkImportException] только если файл нельзя принять целиком.
     */
    fun parse(text: String, now: Long = System.currentTimeMillis()): ParsedBookmarks {
        if (text.toByteArray(Charsets.UTF_8).size > MAX_IMPORT_BYTES)
            throw BookmarkImportException(BookmarkImportError.TOO_LARGE, MAX_IMPORT_BYTES.toString())
        val clean = stripBom(text)
        return when (detectFormat(clean)) {
            BookmarkFormat.JSON -> parseJson(clean, now)
            BookmarkFormat.NETSCAPE_HTML -> parseNetscapeHtml(clean, now)
            null -> throw BookmarkImportException(BookmarkImportError.UNSUPPORTED_FORMAT)
        }
    }

    private fun parseJson(text: String, now: Long): ParsedBookmarks {
        val trimmed = text.trim()
        val root: Any = try {
            if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
        } catch (e: Exception) {
            throw BookmarkImportException(BookmarkImportError.CORRUPT, e.message)
        }
        val array: JSONArray
        if (root is JSONObject) {
            val format = root.optString("format", "")
            if (format != FORMAT)
                throw BookmarkImportException(BookmarkImportError.UNSUPPORTED_FORMAT, format)
            val version = root.optInt("version", -1)
            if (version < 1)
                throw BookmarkImportException(BookmarkImportError.CORRUPT, "version")
            if (version > VERSION)
                throw BookmarkImportException(BookmarkImportError.NEWER_VERSION, version.toString())
            val value = root.opt("bookmarks")
            if (value !is JSONArray)
                throw BookmarkImportException(BookmarkImportError.CORRUPT, "bookmarks")
            array = value
        } else {
            array = root as JSONArray
        }
        if (array.length() > MAX_IMPORT_ENTRIES)
            throw BookmarkImportException(BookmarkImportError.TOO_MANY_ENTRIES, array.length().toString())
        val items = ArrayList<BookmarkItem>()
        val issues = ArrayList<BookmarkIssue>()
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index)
            if (obj == null) {
                issues.add(BookmarkIssue(index, BookmarkIssueReason.NOT_OBJECT))
                continue
            }
            val url = optText(obj, "url")
            val title = optText(obj, "title")
            val addedAt = obj.optLong("addedAt", 0L)
            // W1: необязательный порядок из нового JSON-экспорта; в старых файлах его нет → null.
            val order = if (obj.has("order") && !obj.isNull("order")) {
                (obj.opt("order") as? Number)?.toLong()
            } else {
                null
            }
            val item = normalizeItem(url, title, addedAt, now, order)
            if (item == null) {
                issues.add(BookmarkIssue(index, BookmarkIssueReason.INVALID_URL))
                continue
            }
            items.add(item)
        }
        return ParsedBookmarks(BookmarkFormat.JSON, items, issues)
    }

    private fun parseNetscapeHtml(text: String, now: Long): ParsedBookmarks {
        val items = ArrayList<BookmarkItem>()
        val issues = ArrayList<BookmarkIssue>()
        var index = 0
        for (match in ANCHOR.findAll(text)) {
            if (index >= MAX_IMPORT_ENTRIES)
                throw BookmarkImportException(BookmarkImportError.TOO_MANY_ENTRIES, (index + 1).toString())
            val current = index++
            val attrs = match.groupValues[1]
            var href: String? = null
            var addDate = 0L
            for (attr in ATTR.findAll(attrs)) {
                val name = attr.groupValues[1].lowercase(Locale.ROOT)
                val value = when {
                    attr.groups[2] != null -> attr.groupValues[2]
                    attr.groups[3] != null -> attr.groupValues[3]
                    else -> attr.groupValues[4]
                }
                when (name) {
                    "href" -> href = value
                    "add_date" -> addDate = value.trim().toLongOrNull() ?: 0L
                }
            }
            val rawTitle = unescapeHtml(TAG.replace(match.groupValues[2], " "))
            val addedAtMs = when {
                addDate <= 0L -> now
                addDate < 100_000_000_000L -> addDate * 1000L
                else -> addDate
            }
            val item = normalizeItem(href?.let { unescapeHtml(it) }, rawTitle, addedAtMs, now)
            if (item == null) {
                issues.add(BookmarkIssue(current, BookmarkIssueReason.INVALID_URL))
                continue
            }
            items.add(item)
        }
        return ParsedBookmarks(BookmarkFormat.NETSCAPE_HTML, items, issues)
    }

    // ---------------------------------------------------------------------------------------
    // Слияние
    // ---------------------------------------------------------------------------------------

    /**
     * Применяет разобранные записи к [existing]. Чистая функция: хранилище не трогает.
     * Возвращает новую базу целиком и счётчики; [BookmarkImportResult.skipped] —
     * дубликаты в файле и (в режиме MERGE) уже существующие ссылки без изменений.
     */
    fun merge(
        existing: List<BookmarkItem>,
        incoming: List<BookmarkItem>,
        mode: BookmarkMergeMode,
        now: Long = System.currentTimeMillis(),
    ): BookmarkImportResult {
        val result = LinkedHashMap<String, BookmarkItem>()
        val issues = ArrayList<BookmarkIssue>()
        var added = 0
        var updated = 0
        if (mode == BookmarkMergeMode.MERGE) {
            for (bookmark in existing) {
                if (!result.containsKey(bookmark.url))
                    result[bookmark.url] = bookmark
            }
        }
        val seenIncoming = HashSet<String>()
        for ((index, bookmark) in incoming.withIndex()) {
            if (!seenIncoming.add(bookmark.url)) {
                issues.add(BookmarkIssue(index, BookmarkIssueReason.DUPLICATE_IN_FILE))
                continue
            }
            val existingItem = result[bookmark.url]
            if (existingItem == null) {
                result[bookmark.url] = if (bookmark.addedAt > 0) bookmark else bookmark.copy(addedAt = now)
                added++
                continue
            }
            val title = bookmark.title.trim()
            if (title.isNotEmpty() && title != existingItem.title) {
                result[bookmark.url] = existingItem.copy(title = title)
                updated++
            } else {
                issues.add(BookmarkIssue(index, BookmarkIssueReason.ALREADY_PRESENT))
            }
        }
        // W1: если во входящем файле есть порядок (новый JSON-экспорт), фиксируем порядок результата:
        // существующие (в их текущем порядке) + новые (в порядке файла). Без порядка — как раньше
        // (legacy-записи сортируются по addedAt desc, новые добавляются в конец/по addedAt).
        val merged = result.values.toList()
        val bookmarks = if (incoming.any { it.order != null }) {
            merged.mapIndexed { index, bookmark -> bookmark.copy(order = index.toLong()) }
        } else {
            merged
        }
        return BookmarkImportResult(bookmarks, added, updated, issues)
    }

    // ---------------------------------------------------------------------------------------
    // Нормализация/валидация
    // ---------------------------------------------------------------------------------------

    /**
     * W1: адрес, введённый пользователем при редактировании закладки. Пусто/пробелы → null;
     * http:// и https:// принимаются как есть; адрес без схемы получает https://; любые другие
     * схемы (javascript:, file:, data:, mailto:, ftp: …) отклоняются. Возвращает нормализованный
     * URL или null, если адрес недопустим (проверки длины/пробелов/хоста — как в normalizeUrl).
     */
    fun normalizeUserUrl(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > MAX_URL_LENGTH) return null
        for (ch in text) {
            if (ch.code <= 0x20 || ch.code == 0x7F) return null
        }
        val candidate: String = when {
            text.startsWith("//") -> "https:$text"
            text.contains("://") -> {
                val scheme = text.substring(0, text.indexOf("://")).lowercase(Locale.ROOT)
                if (scheme != "http" && scheme != "https") return null
                text
            }
            else -> {
                val schemeMatch = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):(.*)$").matchEntire(text)
                if (schemeMatch != null) {
                    val scheme = schemeMatch.groupValues[1]
                    val rest = schemeMatch.groupValues[2]
                    // host:port (example.com:8080, localhost:3000) — не схема: добавим https://.
                    val hostPort = (scheme.contains('.') || scheme.equals("localhost", ignoreCase = true)) &&
                        Regex("^[0-9]+([/?#].*)?$").matches(rest)
                    if (hostPort) "https://$text" else return null
                } else {
                    "https://$text"
                }
            }
        }
        return normalizeUrl(candidate)
    }

    /** Только http(s)-ссылки без пробелов/управляющих символов; возвращает trimmed URL или null. */
    fun normalizeUrl(raw: String?): String? {
        if (raw == null) return null
        val url = raw.trim()
        if (url.isEmpty() || url.length > MAX_URL_LENGTH) return null
        for (ch in url) {
            if (ch.code <= 0x20 || ch.code == 0x7F) return null
        }
        val lower = url.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        val afterScheme = url.substring(url.indexOf("://") + 3)
        val hostEnd = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val hostLength = if (hostEnd < 0) afterScheme.length else hostEnd
        if (hostLength == 0) return null
        return url
    }

    /** Название: управляющие символы → пробел, схлопывание пробелов, обрезка до MAX_TITLE_LENGTH. */
    fun sanitizeTitle(raw: String?): String {
        if (raw == null) return ""
        val builder = StringBuilder(raw.length)
        for (ch in raw) {
            builder.append(if (ch.code < 0x20 || ch.code == 0x7F) ' ' else ch)
        }
        val title = WHITESPACE.replace(builder.toString(), " ").trim()
        return if (title.length > MAX_TITLE_LENGTH) title.substring(0, MAX_TITLE_LENGTH).trim() else title
    }

    fun escapeHtml(text: String): String {
        val out = StringBuilder(text.length + 16)
        for (ch in text) {
            when (ch) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    fun unescapeHtml(text: String): String {
        if (!text.contains('&')) return text
        return ENTITY.replace(text) { match ->
            val decimal = match.groupValues[1]
            val hex = match.groupValues[2]
            val named = match.groupValues[3]
            when {
                decimal.isNotEmpty() -> codePoint(decimal.toIntOrNull())
                hex.isNotEmpty() -> codePoint(hex.toIntOrNull(16))
                else -> NAMED_ENTITIES[named.lowercase(Locale.ROOT)] ?: match.value
            }
        }
    }

    private fun codePoint(value: Int?): String {
        if (value == null || value <= 0 || value > 0x10FFFF || value in 0xD800..0xDFFF) return ""
        return String(Character.toChars(value))
    }

    private fun normalizeItem(rawUrl: String?, rawTitle: String?, addedAt: Long, now: Long, order: Long? = null): BookmarkItem? {
        val url = normalizeUrl(rawUrl) ?: return null
        val title = sanitizeTitle(rawTitle).ifEmpty { url }
        return BookmarkItem(url = url, title = title, addedAt = if (addedAt > 0) addedAt else now, order = order)
    }

    private fun optText(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return when (val value = obj.opt(key)) {
            is String -> value
            is Number -> value.toString()
            else -> null
        }
    }

    private fun stripBom(text: String): String = if (text.startsWith("\uFEFF")) text.substring(1) else text
}
