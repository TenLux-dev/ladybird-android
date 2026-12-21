package tech.tenlux.ladybird

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Скачанные файлы в общей папке «Загрузки» через MediaStore: так их видно в системном
 * файловом менеджере, а не только внутри приложения.
 *
 * На Android 10+ (API 29) запись в MediaStore.Downloads не требует разрешений.
 * На более старых системах остаёмся на каталоге приложения — как было.
 */
object DownloadsRepo {
    data class Entry(
        val name: String,
        val uri: Uri,
        val sizeBytes: Long,
        val modifiedMillis: Long,
    )

    private const val RELATIVE_PATH = "Download/Ladybird"
    private const val MIME = "application/octet-stream"

    /** Копирует файл из каталога приложения в общую «Загрузки» и удаляет локальную копию. */
    fun publish(context: Context, name: String, localPath: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
            return null
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeTypeFor(name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        return try {
            val source = File(localPath)
            resolver.openOutputStream(uri)?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            } ?: return null
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            // Локальную копию оставляем: по ней работает экран «Загрузки»; в систему
            // попадает копия, чтобы файл был виден в «Загрузках» и файловом менеджере.
            uri
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    /** Список наших файлов в общей «Загрузках», свежие сверху. */
    fun list(context: Context): List<Entry> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
            return emptyList()
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        val selection = "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?"
        val args = arrayOf(context.packageName)
        val entries = mutableListOf<Entry>()
        runCatching {
            resolver.query(collection, projection, selection, args, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val name = cursor.getString(1) ?: continue
                    val size = cursor.getLong(2)
                    val modified = cursor.getLong(3) * 1000
                    val uri = android.content.ContentUris.withAppendedId(collection, id)
                    entries += Entry(name, uri, size, modified)
                }
            }
        }
        return entries
    }

    fun delete(context: Context, uri: Uri): Boolean {
        return runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
    }

    fun mimeTypeFor(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "zip" -> "application/zip"
            "txt" -> "text/plain"
            else -> MIME
        }
    }

    /** Запасной путь для Android 9 и ниже: каталог приложения. */
    fun legacyDirectory(context: Context): File? =
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)

    // ------------------------------------------------------------------
    // 0.3.1: загрузки движка (WebView::FileDownloader) — состояние, скорость, управление
    // ------------------------------------------------------------------

    private const val TAG = "LadybirdDownloads"
    /** Тег для событий движка загрузок: QA ищет download_added/updated/removed в logcat. */
    private const val ENGINE_LOG_TAG = "LBDownload"

    const val STATUS_IN_PROGRESS = "in_progress"
    const val STATUS_PAUSED = "paused"
    const val STATUS_COMPLETED = "completed"
    const val STATUS_CANCELED = "canceled"
    const val STATUS_FAILED = "failed"

    /** Снимок одной загрузки FileDownloader, полученный из native (JSON). */
    data class EngineDownload(
        val id: Long,
        val name: String,
        val url: String,
        val path: String,
        val status: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSecond: Long,
        val canResume: Boolean,
        val connections: Int,
        val waitingRetry: Boolean,
        val error: String,
    ) {
        val isInProgress: Boolean get() = status == STATUS_IN_PROGRESS
        val isPaused: Boolean get() = status == STATUS_PAUSED
        val isFailed: Boolean get() = status == STATUS_FAILED
        val isActive: Boolean get() = isInProgress || isPaused

        /** Завершённые и отменённые в списке активных не показываем: готовые файлы берутся с диска. */
        val isVisibleInList: Boolean get() = status != STATUS_COMPLETED && status != STATUS_CANCELED

        /** 0..100 или null, если сервер не прислал Content-Length. */
        val percent: Int?
            get() = if (totalBytes > 0)
                ((downloadedBytes.toDouble() / totalBytes.toDouble()) * 100.0).toInt().coerceIn(0, 100)
            else
                null
    }

    private data class RateSample(val downloadedBytes: Long, val atNanos: Long)

    private val engineLock = Any()
    private val engineEntries = LinkedHashMap<Long, EngineDownload>()
    private val rateSamples = HashMap<Long, RateSample>()
    private val fallbackSpeeds = HashMap<Long, Long>()
    /** Слушатель получает forceRefresh=true, когда нужно пересканировать и список готовых файлов. */
    private val engineListeners = CopyOnWriteArraySet<(Boolean) -> Unit>()

    init {
        // Тот же libLadybird, что грузит LadybirdActivity: native-методы ниже живут в нём.
        // runCatching: даже если библиотека недоступна, список готовых файлов должен открываться.
        runCatching { System.loadLibrary("Ladybird") }
    }

    /** Подписка экрана «Загрузки» на изменения; колбэки приходят на главном потоке. */
    fun addEngineListener(listener: (Boolean) -> Unit) {
        engineListeners.add(listener)
    }

    fun removeEngineListener(listener: (Boolean) -> Unit) {
        engineListeners.remove(listener)
    }

    /**
     * forceRefresh=true — пересканировать и готовые файлы (removed/terminal/sync/внешнее удаление),
     * а не только обновить тексты активных строк.
     */
    private fun notifyEngineListeners(forceRefresh: Boolean) {
        for (listener in engineListeners)
            runCatching { listener(forceRefresh) }.onFailure { Log.w(TAG, "engine listener failed: ${it.message}") }
    }

    /** Готовый файл удалён/изменён вне экрана «Загрузки» — просим открытый экран пересканировать каталог. */
    fun notifyFilesChanged() {
        notifyEngineListeners(true)
    }

    /** Текущие незавершённые загрузки (активные, на паузе, с ошибкой); завершённые показывает список файлов. */
    fun engineDownloads(): List<EngineDownload> = synchronized(engineLock) {
        engineEntries.values.sortedBy { it.id }
    }

    /** Скорость из download_updated; если движок ещё не успел её посчитать — оценка по приросту размера. */
    fun speedFor(entry: EngineDownload): Long? = synchronized(engineLock) {
        if (!entry.isInProgress || entry.waitingRetry) return null
        if (entry.speedBytesPerSecond >= 0) return entry.speedBytesPerSecond
        fallbackSpeeds[entry.id]?.takeIf { it > 0 }
    }

    /** Вызывается из native (AndroidDownloadObserver) при download_added/download_updated. */
    fun onEngineState(json: String) {
        val entry = runCatching { parseEngineDownload(JSONObject(json)) }.getOrElse {
            Log.w(TAG, "bad download state: ${it.message}; json=$json")
            return
        }
        var previous: EngineDownload? = null
        var changed = false
        var terminal = false
        var activeCount = 0
        synchronized(engineLock) {
            previous = engineEntries[entry.id]
            if (entry.isVisibleInList) {
                engineEntries[entry.id] = entry
                changed = previous != entry
            } else {
                changed = engineEntries.remove(entry.id) != null
                terminal = true
            }
            trackRate(entry)
            activeCount = engineEntries.values.count { it.isActive }
        }
        // QA: каждое событие движка видно в logcat (тег LBDownload). Completed/Canceled — это
        // по-прежнему download_updated (статус в строке), после них запись уходит из активных.
        val event = if (previous == null && !terminal) "download_added" else "download_updated"
        val label = entry.name.ifEmpty { entry.url.substringAfterLast('/') }
        Log.i(
            ENGINE_LOG_TAG,
            "$event id=${entry.id} name=\"$label\" status=${entry.status} " +
                "downloaded=${entry.downloadedBytes} total=${entry.totalBytes} " +
                "speed=${entry.speedBytesPerSecond} connections=${entry.connections} " +
                "waitingRetry=${entry.waitingRetry} active=$activeCount" +
                if (entry.error.isNotEmpty()) " error=\"${entry.error}\"" else "",
        )
        // Terminal (Completed/Canceled) требует пересканировать готовые файлы, даже если запись уже
        // успел убрать syncFromEngine: иначе строка скачанного файла не появится/не исчезнет.
        if (changed || terminal)
            notifyEngineListeners(terminal)
    }

    /** Вызывается из native при download_removed. */
    fun onEngineRemoved(id: Long) {
        val changed: Boolean
        val activeCount: Int
        synchronized(engineLock) {
            changed = engineEntries.remove(id) != null
            rateSamples.remove(id)
            fallbackSpeeds.remove(id)
            activeCount = engineEntries.values.count { it.isActive }
        }
        Log.i(ENGINE_LOG_TAG, "download_removed id=$id wasTracked=$changed active=$activeCount")
        // Всегда просим пересканировать список файлов: событие removed могло прийти уже после того,
        // как запись убрали из активных, а открытый экран «Загрузки» не должен держать stale-строку.
        notifyEngineListeners(true)
    }

    /**
     * Подтягивает снимок всех загрузок движка: восстановленные после перезапуска процесса
     * (DownloadStore -> Paused) и всё, что не попало в колбэки, пока экран был закрыт.
     */
    fun syncFromEngine() {
        val snapshot = runCatching { nativeDownloadSnapshot() }.getOrElse {
            Log.w(TAG, "download snapshot failed: ${it.message}")
            return
        } ?: return
        val parsed = runCatching {
            val array = JSONArray(snapshot)
            val entries = HashMap<Long, EngineDownload>()
            for (index in 0 until array.length()) {
                val entry = parseEngineDownload(array.getJSONObject(index))
                entries[entry.id] = entry
            }
            entries
        }.getOrElse {
            Log.w(TAG, "bad download snapshot: ${it.message}")
            return
        }
        synchronized(engineLock) {
            engineEntries.clear()
            for ((id, entry) in parsed) {
                if (entry.isVisibleInList) engineEntries[id] = entry
                trackRate(entry)
            }
            // оценка скорости для исчезнувших загрузок больше не нужна
            fallbackSpeeds.keys.retainAll(engineEntries.keys)
            rateSamples.keys.retainAll(engineEntries.keys)
        }
        Log.i(
            ENGINE_LOG_TAG,
            "sync_from_engine total=${parsed.size} visible=${parsed.values.count { it.isVisibleInList }} " +
                "active=${parsed.values.count { it.isActive }}",
        )
        // Снимок мог измениться, пока экран был закрыт, или во время удаления файла: пересканируем всё.
        notifyEngineListeners(true)
    }

    /**
     * Есть ли прямо сейчас реально идущая загрузка (InProgress или Paused). Перед проверкой
     * подтягиваем свежий снимок движка: так ложная шторка «Загрузка уже идёт» не появится после
     * Completed/Canceled/Failed из-за устаревшего счётчика или ещё не доставленного события.
     */
    fun syncFromEngineAndCheckActive(): Boolean {
        syncFromEngine()
        return synchronized(engineLock) { engineEntries.values.any { it.isActive } }
    }

    private fun parseEngineDownload(json: JSONObject): EngineDownload {
        return EngineDownload(
            id = json.getLong("id"),
            name = json.optString("name", ""),
            url = json.optString("url", ""),
            path = json.optString("path", ""),
            status = json.optString("status", STATUS_FAILED),
            downloadedBytes = json.optLong("downloaded", 0L),
            totalBytes = if (json.has("total")) json.optLong("total", 0L) else 0L,
            speedBytesPerSecond = if (json.has("speed")) json.optLong("speed", -1L) else -1L,
            canResume = json.optBoolean("canResume", false),
            connections = json.optInt("connections", 0),
            waitingRetry = json.optBoolean("waitingRetry", false),
            error = json.optString("error", ""),
        )
    }

    /**
     * Запасная оценка скорости (если движок ещё не прислал bytes_per_second): прирост downloaded_size
     * за время между обновлениями. Как только приходит скорость движка, используется она.
     */
    private fun trackRate(entry: EngineDownload) {
        if (!entry.isInProgress) {
            rateSamples.remove(entry.id)
            fallbackSpeeds.remove(entry.id)
            return
        }
        val now = System.nanoTime()
        val sample = rateSamples[entry.id]
        if (entry.speedBytesPerSecond >= 0) {
            fallbackSpeeds[entry.id] = entry.speedBytesPerSecond
            rateSamples[entry.id] = RateSample(entry.downloadedBytes, now)
            return
        }
        if (sample == null) {
            rateSamples[entry.id] = RateSample(entry.downloadedBytes, now)
            return
        }
        val elapsed = now - sample.atNanos
        if (elapsed < 300_000_000L)
            return
        val delta = entry.downloadedBytes - sample.downloadedBytes
        fallbackSpeeds[entry.id] = if (delta > 0) delta * 1_000_000_000L / elapsed else 0L
        rateSamples[entry.id] = RateSample(entry.downloadedBytes, now)
    }

    /**
     * Применяет выбор «Потоки на загрузку» к FileDownloader через JNI.
     * 1 -> MaximumConnectionsPerDownload=1 (без разбиения); 2/4/Авто -> N соединений и
     * SplitDownloadsWithoutValidators=true (иначе серверы без ETag/Last-Modified не делятся).
     * Меняет живой Settings движка в памяти — действует на новые загрузки без перезапуска.
     */
    fun applyEngineSettings(context: Context): Boolean {
        val threads = BrowserPrefs.effectiveDownloadThreads(context)
        val applied = runCatching { nativeApplyDownloadSettings(threads, threads > 1) }.getOrElse {
            Log.w(TAG, "download settings not applied: ${it.message}")
            false
        }
        Log.i(TAG, "download settings: threads=$threads applied=$applied")
        return applied
    }

    fun pauseEngineDownload(id: Long): Boolean =
        runCatching { nativePauseDownload(id) }.getOrElse {
            Log.w(TAG, "pause failed: ${it.message}")
            false
        }

    /**
     * «Продолжить». Paused (в т.ч. зависшая — движок ставит её на паузу с ошибкой) -> resume_download
     * с докачкой диапазонов. Failed -> движок удалил временный файл, поэтому новый download_file по URL
     * с нуля. Возвращает id загрузки, которую показывать, или -1.
     */
    fun continueEngineDownload(id: Long): Long =
        runCatching { nativeContinueDownload(id) }.getOrElse {
            Log.w(TAG, "continue failed: ${it.message}")
            -1L
        }

    fun cancelEngineDownload(id: Long): Boolean =
        runCatching { nativeCancelDownload(id) }.getOrElse {
            Log.w(TAG, "cancel failed: ${it.message}")
            false
        }

    fun dismissEngineDownload(id: Long): Boolean {
        val removed = runCatching { nativeDismissDownload(id) }.getOrElse {
            Log.w(TAG, "dismiss failed: ${it.message}")
            false
        }
        if (removed) onEngineRemoved(id)
        return removed
    }

    // Реализация — в UI/Android/src/main/cpp/LadybirdActivity.cpp (Java_tech_tenlux_ladybird_DownloadsRepo_*).
    private external fun nativeApplyDownloadSettings(maxConnections: Int, splitWithoutValidators: Boolean): Boolean
    private external fun nativeDownloadSnapshot(): String?
    private external fun nativePauseDownload(id: Long): Boolean
    private external fun nativeContinueDownload(id: Long): Long
    private external fun nativeCancelDownload(id: Long): Boolean
    private external fun nativeDismissDownload(id: Long): Boolean
}
