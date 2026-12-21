/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.os.SystemClock
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 0.3.1: надёжное хранилище сессии вкладок.
 *
 * Формат — versioned JSON в filesDir/session.json:
 *   { "version": 1, "active": 0, "tabs": [ { "url": "https://…", "title": "…" }, … ] }
 * Порядок вкладок — порядок элементов массива; пустой url — вкладка на стартовой странице.
 * B9b: у обычной вкладки могут быть необязательные поля "group" (имя группы, строка) и
 * "pinned" (true). Старые файлы без них читаются как раньше (без группы, не закреплена),
 * старые версии приложения лишние ключи игнорируют — version остаётся 1. Приватные вкладки
 * сюда не попадают (фильтрует LadybirdActivity), поэтому групп/закреплений у них нет.
 *
 * Запись идёт через одну IO-очередь (single-thread executor): дебаунс склеивает частые
 * вызовы save() (title/loadStart), а flush(sync = true) в onPause/restart гарантирует, что
 * последний снимок уже на диске. Файл пишется атомарно: temp → fsync → rename.
 * Битый/чужой файл не роняет приложение: load() возвращает null, старт идёт со стартовой.
 * Приватные вкладки сюда не попадают — фильтрует вызывающая сторона (LadybirdActivity).
 */
class SessionStore(context: Context) {
    /**
     * v189: статья читалки, которую вкладка показывает в момент сохранения сессии.
     * content — уже очищенный санитайзером ReaderMode HTML тела статьи; meta — для шапки
     * читалки и заголовка вкладки; url — исходный http(s)-адрес статьи (он же url вкладки).
     * Шрифт и тема сюда не пишутся: это глобальные BrowserPrefs, HTML пересобирается из них.
     */
    data class ReaderEntry(
        val content: String,
        val title: String = "",
        val byline: String = "",
        val siteName: String = "",
        val lang: String = "",
        val dir: String = "",
        val url: String = "",
    )
    data class TabEntry(
        val url: String,
        val title: String,
        val reader: ReaderEntry? = null,
        /** B9b: имя группы вкладки; null — без группы. */
        val group: String? = null,
        /** B9b: вкладка закреплена (секция «Закреплённые»). */
        val pinned: Boolean = false,
    )
    data class Snapshot(val tabs: List<TabEntry>, val active: Int)

    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, FILE_NAME)
    private val legacyPrefs = appContext.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)

    private val lock = Any()
    /** Последний снимок, отданный в save(): нужен, чтобы flush переписал его с fsync. */
    private var lastSnapshot: Snapshot? = null
    /** Снимок, ожидающий записи после дебаунса. */
    private var pending: Snapshot? = null
    private var firstPendingAt = 0L
    private var token = 0L
    private var scheduled: ScheduledFuture<*>? = null
    private var closed = false

    private val io: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "ladybird-session").apply { isDaemon = true }
    }

    // ------------------------------------------------------------------
    // Чтение и валидация
    // ------------------------------------------------------------------

    /**
     * Читает сессию с диска. null — файла нет, он битый, версия неизвестна или вкладок нет:
     * вызывающий открывает обычную стартовую страницу. Исключения наружу не выходят.
     */
    fun load(): Snapshot? {
        return try {
            if (file.exists()) {
                if (file.length() > MAX_FILE_BYTES) {
                    Log.w(TAG, "файл сессии слишком большой (${file.length()} байт) — игнорируем")
                    null
                } else {
                    parse(file.readText(Charsets.UTF_8))
                }
            } else {
                // Первый запуск после обновления со старой версии: перенос из SharedPreferences.
                loadLegacy()
            }
        } catch (error: Exception) {
            Log.w(TAG, "сессия не прочиталась: ${error.message}")
            null
        }
    }

    private fun parse(raw: String): Snapshot? {
        if (raw.isBlank())
            return null
        val root = JSONObject(raw)
        if (root.optInt("version", 0) != VERSION) {
            Log.w(TAG, "неизвестная версия сессии: ${root.optInt("version", 0)}")
            return null
        }
        val array = root.optJSONArray("tabs") ?: return null
        val tabs = ArrayList<TabEntry>()
        for (index in 0 until array.length()) {
            if (tabs.size >= MAX_STORED_TABS)
                break
            val item = array.optJSONObject(index) ?: continue
            // Кривая запись (не строка/недопустимая схема) пропускается, остальные вкладки живут.
            val url = validUrl(item.optString("url", "")) ?: continue
            val title = cleanTitle(item.optString("title", ""))
            // B9b: группа/закрепление необязательны; битое или пустое имя — просто без группы.
            val group = if (item.has("group") && !item.isNull("group")) TabGroups.cleanName(item.optString("group", "")) else null
            val pinned = item.optBoolean("pinned", false)
            tabs.add(TabEntry(url, title, parseReader(item.optJSONObject("reader"), url), group, pinned))
        }
        if (tabs.isEmpty())
            return null
        val active = root.optInt("active", 0).coerceIn(0, tabs.lastIndex)
        return Snapshot(tabs, active)
    }

    /** Старый формат: SharedPreferences("session") { urls: JSON-массив строк, active: int }. */
    private fun loadLegacy(): Snapshot? {
        val raw = legacyPrefs.getString(LEGACY_URLS, null) ?: return null
        val urls = ArrayList<String>()
        try {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                if (urls.size >= MAX_STORED_TABS)
                    break
                val url = validUrl(array.optString(index, "")) ?: continue
                urls.add(url)
            }
        } catch (error: Exception) {
            Log.w(TAG, "старая сессия не разобралась: ${error.message}")
            return null
        }
        if (urls.isEmpty())
            return null
        val active = legacyPrefs.getInt(LEGACY_ACTIVE, 0).coerceIn(0, urls.lastIndex)
        Log.i(TAG, "сессия перенесена из старого формата: вкладок ${urls.size}")
        return Snapshot(urls.map { TabEntry(it, "") }, active)
    }

    /**
     * Допустимый адрес для восстановления: пустая строка (стартовая), http/https/file/about/data/blob/content.
     * Всё прочее (javascript:, мусор, управляющие символы, гигантские строки) отбрасывается.
     */
    private fun validUrl(raw: String): String? {
        val url = raw.trim()
        if (url.isEmpty())
            return ""
        if (url.length > MAX_URL_LENGTH)
            return null
        if (url.any { it.code < 0x20 || it.code == 0x7f })
            return null
        val scheme = SCHEME.find(url)?.groupValues?.getOrNull(1)?.lowercase() ?: return null
        if (scheme !in ALLOWED_SCHEMES)
            return null
        return url
    }

    /** Заголовок вкладки: без управляющих символов, с разумным лимитом длины. */
    private fun cleanTitle(raw: String): String {
        val filtered = StringBuilder()
        for (char in raw) {
            if (char.code < 0x20 || char.code == 0x7f) {
                if (char == '\t' || char == '\n' || char == '\r')
                    filtered.append(' ')
            } else {
                filtered.append(char)
            }
        }
        return filtered.toString().trim().take(MAX_TITLE_LENGTH)
    }

    /**
     * v189: необязательный блок "reader" у вкладки. Битый/чужой/слишком большой блок не роняет
     * сессию — просто возвращает null, и вкладка восстановится оригиналом по своему url.
     * reader.url обязан совпадать с url вкладки, а url — быть http(s).
     */
    private fun parseReader(obj: JSONObject?, url: String): ReaderEntry? {
        if (obj == null)
            return null
        if (!isHttpUrl(url))
            return null
        return try {
            val content = obj.optString("content", "")
            if (content.isEmpty() || content.length > MAX_READER_CONTENT_CHARS)
                return null
            val sourceUrl = obj.optString("url", "").trim().ifEmpty { url }
            if (sourceUrl != url)
                return null
            ReaderEntry(
                content = content,
                title = cleanMeta(obj.optString("title", ""), MAX_READER_TITLE_LENGTH),
                byline = cleanMeta(obj.optString("byline", ""), MAX_READER_META_LENGTH),
                siteName = cleanMeta(obj.optString("siteName", ""), MAX_READER_META_LENGTH),
                lang = cleanMeta(obj.optString("lang", ""), MAX_READER_LANG_LENGTH).lowercase(),
                dir = cleanReaderDir(obj.optString("dir", "")),
                url = sourceUrl,
            )
        } catch (error: Exception) {
            Log.w(TAG, "reader-запись в сессии не разобралась: ${error.message}")
            null
        }
    }

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("https://") || url.startsWith("http://")

    /** Текст метаданных читалки: без управляющих символов, с разумным лимитом длины. */
    private fun cleanMeta(raw: String, maxLength: Int): String {
        val filtered = StringBuilder()
        for (char in raw) {
            if (char.code < 0x20 || char.code == 0x7f) {
                if (char == '\t' || char == '\n' || char == '\r')
                    filtered.append(' ')
            } else {
                filtered.append(char)
            }
        }
        return filtered.toString().trim().take(maxLength)
    }

    private fun cleanReaderDir(raw: String): String =
        raw.trim().lowercase().let { if (it == "ltr" || it == "rtl") it else "" }

    // ------------------------------------------------------------------
    // Запись: дебаунс, одна IO-очередь, атомарный temp → rename
    // ------------------------------------------------------------------

    /**
     * Ставит снимок в очередь. Частые вызовы (title, loadStart, switch) склеиваются:
     * запись произойдёт не раньше чем через DEBOUNCE_MS, но не позже MAX_DELAY_MS
     * после первого несохранённого изменения. Потокобезопасно.
     */
    fun save(snapshot: Snapshot) {
        val normalized = normalize(snapshot)
        synchronized(lock) {
            if (closed)
                return
            lastSnapshot = normalized
            pending = normalized
            val now = SystemClock.elapsedRealtime()
            if (firstPendingAt == 0L)
                firstPendingAt = now
            val due = minOf(now + DEBOUNCE_MS, firstPendingAt + MAX_DELAY_MS)
            val delay = (due - now).coerceAtLeast(0L)
            token += 1
            val myToken = token
            scheduled?.cancel(false)
            try {
                scheduled = io.schedule({ debounceWrite(myToken) }, delay, TimeUnit.MILLISECONDS)
            } catch (error: Exception) {
                Log.w(TAG, "не удалось запланировать сохранение сессии: ${error.message}")
                scheduled = null
                try {
                    io.execute { writeSnapshot(normalized, sync = false) }
                } catch (executeError: Exception) {
                    Log.w(TAG, "очередь сохранения сессии недоступна: ${executeError.message}")
                }
            }
        }
    }

    private fun debounceWrite(expectedToken: Long) {
        val snapshot: Snapshot?
        synchronized(lock) {
            if (closed || expectedToken != token)
                return
            snapshot = pending
            pending = null
            firstPendingAt = 0L
            scheduled = null
        }
        if (snapshot != null)
            writeSnapshot(snapshot, sync = false)
    }

    /**
     * Немедленно сбрасывает последний снимок на диск. sync = true — с fsync и ожиданием
     * завершения (onPause/restart): к возврату управления файл уже на диске.
     * Безопасно вызывать с главного потока: файл маленький, ожидание ограничено таймаутом.
     */
    fun flush(sync: Boolean = true) {
        val snapshot: Snapshot?
        val latch = CountDownLatch(1)
        synchronized(lock) {
            if (closed)
                return
            token += 1
            scheduled?.cancel(false)
            scheduled = null
            snapshot = pending ?: lastSnapshot
            pending = null
            firstPendingAt = 0L
            if (snapshot == null)
                return
            try {
                io.execute {
                    try {
                        writeSnapshot(snapshot, sync)
                    } finally {
                        latch.countDown()
                    }
                }
            } catch (error: Exception) {
                Log.w(TAG, "не удалось поставить сброс сессии в очередь: ${error.message}")
                return
            }
        }
        if (sync) {
            try {
                if (!latch.await(FLUSH_TIMEOUT_MS, TimeUnit.MILLISECONDS))
                    Log.w(TAG, "сброс сессии не успел за ${FLUSH_TIMEOUT_MS} мс")
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    /** Останавливает очередь после финального сброса (onDestroy). */
    fun close() {
        flush(sync = true)
        synchronized(lock) {
            if (closed)
                return
            closed = true
            token += 1
            scheduled?.cancel(false)
            scheduled = null
            pending = null
            firstPendingAt = 0L
        }
        io.shutdown()
        try {
            io.awaitTermination(1, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun normalize(snapshot: Snapshot): Snapshot {
        val source = snapshot.tabs.take(MAX_STORED_TABS)
        val active = if (source.isEmpty()) 0 else snapshot.active.coerceIn(0, source.lastIndex)
        // v189: бюджет на reader-HTML. Сначала активная вкладка, затем остальные по порядку:
        // гигантская статья не должна вытеснять читалку, открытую на экране.
        val readers = arrayOfNulls<ReaderEntry>(source.size)
        var budget = MAX_TOTAL_READER_CHARS
        fun keepReader(index: Int) {
            val entry = source[index]
            val url = validUrl(entry.url) ?: return
            val reader = entry.reader ?: return
            if (url.isEmpty() || !isHttpUrl(url) || reader.url != url)
                return
            if (reader.content.isEmpty() || reader.content.length > MAX_READER_CONTENT_CHARS)
                return
            if (reader.content.length > budget) {
                Log.i(TAG, "reader-состояние вкладки $index не сохранено: лимит размера сессии")
                return
            }
            budget -= reader.content.length
            readers[index] = reader.copy(
                title = cleanMeta(reader.title, MAX_READER_TITLE_LENGTH),
                byline = cleanMeta(reader.byline, MAX_READER_META_LENGTH),
                siteName = cleanMeta(reader.siteName, MAX_READER_META_LENGTH),
                lang = cleanMeta(reader.lang, MAX_READER_LANG_LENGTH).lowercase(),
                dir = cleanReaderDir(reader.dir),
                url = reader.url.trim(),
            )
        }
        if (source.isNotEmpty())
            keepReader(active)
        for (index in source.indices) {
            if (index != active)
                keepReader(index)
        }
        val tabs = ArrayList<TabEntry>(source.size)
        for ((index, entry) in source.withIndex()) {
            // Недопустимый адрес превращаем в стартовую вкладку, чтобы не сдвигать active/порядок.
            val url = validUrl(entry.url) ?: ""
            val title = if (url.isEmpty()) "" else cleanTitle(entry.title)
            val reader = if (url.isEmpty()) null else readers[index]
            // B9b: группа/закрепление переживают нормализацию; имя чистится теми же правилами, что и при вводе.
            tabs.add(TabEntry(url, title, reader, TabGroups.cleanName(entry.group), entry.pinned))
        }
        return Snapshot(tabs, active)
    }

    /** Синхронный писатель: вызывается только из IO-очереди (single-thread). */
    private fun writeSnapshot(snapshot: Snapshot, sync: Boolean) {
        val temp = File(file.parentFile, TEMP_FILE_NAME)
        try {
            val payload = serialize(snapshot).toByteArray(Charsets.UTF_8)
            FileOutputStream(temp).use { output ->
                output.write(payload)
                output.flush()
                if (sync)
                    output.fd.sync()
            }
            moveAtomically(temp, file)
            if (sync) {
                // rename мог не дойти до диска — после переименования просим fsync ещё раз.
                runCatching { FileInputStream(file).use { it.fd.sync() } }
            }
            // Основной файл записан успешно — старый формат больше не нужен.
            legacyPrefs.edit().remove(LEGACY_URLS).remove(LEGACY_ACTIVE).apply()
            Log.i(
                TAG,
                "сессия сохранена: вкладок ${snapshot.tabs.size}, активная ${snapshot.active}, " +
                    "reader ${snapshot.tabs.count { it.reader != null }}, " +
                    "групп ${snapshot.tabs.mapNotNull { it.group }.distinct().size}, " +
                    "закреплено ${snapshot.tabs.count { it.pinned }}, sync=$sync",
            )
        } catch (error: Exception) {
            // Старый файл остаётся целым: temp не переименован. Не роняем приложение.
            Log.w(TAG, "не удалось сохранить сессию: ${error.message}")
            runCatching { if (temp.exists()) temp.delete() }
        }
    }

    private fun moveAtomically(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            if (!from.renameTo(to)) {
                Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }

    private fun serialize(snapshot: Snapshot): String {
        val root = JSONObject()
        root.put("version", VERSION)
        root.put("active", snapshot.active)
        val array = JSONArray()
        for (entry in snapshot.tabs) {
            val item = JSONObject()
            item.put("url", entry.url)
            item.put("title", entry.title)
            // B9b: пишем только непустые значения — старый формат для вкладок без группы/закрепления не меняется.
            entry.group?.let { item.put("group", it) }
            if (entry.pinned) item.put("pinned", true)
            entry.reader?.let { reader ->
                val readerJson = JSONObject()
                readerJson.put("content", reader.content)
                readerJson.put("title", reader.title)
                readerJson.put("byline", reader.byline)
                readerJson.put("siteName", reader.siteName)
                readerJson.put("lang", reader.lang)
                readerJson.put("dir", reader.dir)
                readerJson.put("url", reader.url)
                item.put("reader", readerJson)
            }
            array.put(item)
        }
        root.put("tabs", array)
        return root.toString()
    }

    private companion object {
        const val TAG = "LadybirdSession"
        const val FILE_NAME = "session.json"
        const val TEMP_FILE_NAME = "session.json.tmp"
        const val VERSION = 1
        const val DEBOUNCE_MS = 300L
        const val MAX_DELAY_MS = 1_500L
        const val FLUSH_TIMEOUT_MS = 2_000L
        const val MAX_STORED_TABS = 64
        const val MAX_URL_LENGTH = 8_192
        const val MAX_TITLE_LENGTH = 512
        // v189: в файле теперь может лежать reader-HTML; лимиты — см. MAX_TOTAL_READER_CHARS.
        const val MAX_FILE_BYTES = 4_000_000L
        const val MAX_READER_CONTENT_CHARS = 300_000
        const val MAX_TOTAL_READER_CHARS = 1_000_000
        const val MAX_READER_TITLE_LENGTH = 512
        const val MAX_READER_META_LENGTH = 256
        const val MAX_READER_LANG_LENGTH = 20

        const val LEGACY_PREFS = "session"
        const val LEGACY_URLS = "urls"
        const val LEGACY_ACTIVE = "active"

        val SCHEME = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")
        val ALLOWED_SCHEMES = setOf("http", "https", "file", "about", "data", "blob", "content")
    }
}
