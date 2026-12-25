/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Загрузка APK обновления и передача его системному установщику.
 *
 * Проверяем SHA-256: файл из сети без проверки подменять нельзя, тем более что ставим его от имени
 * пользователя. Установку подтверждает сам пользователь — Android не даёт ставить APK молча.
 *
 * Загрузка: если сервер умеет Range (Accept-Ranges: bytes), файл тянется в несколько потоков
 * (до 6) кусками в отдельные `.partN`; недокачанные куски при следующем запуске продолжаются с
 * места обрыва. Если Range недоступен или параллельная загрузка не задалась — одиночный поток.
 * При ошибке основного URL пробуются зеркала из latest.json (`mirrors` / `apk.mirrors`).
 */
object UpdateInstaller {
    private const val TAG = "LadybirdUpdate"

    private const val THREADS = 6
    private const val PARALLEL_MIN_BYTES = 4L * 1024 * 1024
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 60_000
    private const val PROGRESS_INTERVAL_MS = 500L
    private const val CHUNK_ATTEMPTS = 3

    private const val PART_PREFIX = "ladybird-download.tmp.part"
    private const val PARTINFO_NAME = "ladybird-download.tmp.partinfo"

    // Скачанное обновление, ожидающее разрешения «Установка неизвестных приложений».
    private var pendingApk: File? = null
    private var pendingActivity: Activity? = null

    /** Вызывается из onResume: после выдачи разрешения установку можно продолжить. */
    fun retryIfReady(activity: Activity) {
        val file = pendingApk ?: return
        if (!file.exists()) {
            pendingApk = null
            return
        }
        if (!canInstallPackages(activity))
            return
        pendingApk = null
        pendingActivity = null
        install(activity, file)
    }

    private fun canInstallPackages(activity: Activity): Boolean = try {
        activity.packageManager.canRequestPackageInstalls()
    } catch (error: Exception) {
        true
    }

    fun downloadAndInstall(activity: Activity, update: UpdateChecker.UpdateInfo) {
        // Окно прогресса появляется сразу: 95 МБ качаются не мгновенно, а молчащее приложение
        // выглядит зависшим — пользователь закрывает его вместе с загрузкой.
        val progress = LucentDialogs.progress(
            activity,
            activity.getString(R.string.update_available_title, update.versionName),
            activity.getString(R.string.update_downloading),
        )
        Thread({
            try {
                val startedAt = System.currentTimeMillis()
                val file = download(activity, update) { downloaded, total, bytesPerSec, etaSec ->
                    progress?.update(
                        percentOf(downloaded, total),
                        formatProgress(activity, downloaded, total, bytesPerSec, etaSec),
                    )
                }
                val elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1)
                val avgMbps = String.format(localeOf(activity), "%.2f", file.length() / 1000000.0 / (elapsedMs / 1000.0))
                Log.i(TAG, "download finished: ${file.length()} bytes in ${elapsedMs} ms, average ${avgMbps} MB/s")
                if (!update.sha256.isEmpty()) {
                    progress?.update(-1, activity.getString(R.string.update_verifying))
                    val actual = UpdateChecker.sha256OfFile(file)
                    if (!actual.equals(update.sha256, ignoreCase = true)) {
                        Log.e(TAG, "SHA-256 mismatch: expected ${update.sha256}, got $actual")
                        file.delete()
                        progress?.dismiss()
                        notify(activity, activity.getString(R.string.update_corrupted))
                        return@Thread
                    }
                }
                progress?.update(100, formatProgress(activity, file.length(), file.length(), 0, 0))
                activity.runOnUiThread {
                    progress?.dismiss()
                    install(activity, file)
                }
            } catch (error: Exception) {
                Log.e(TAG, "could not download the update: $error")
                progress?.dismiss()
                val message = error.message ?: error.toString()
                val text = if (message.contains("SHA-256", ignoreCase = true))
                    activity.getString(R.string.update_corrupted)
                else
                    activity.getString(R.string.update_download_failed, message)
                notify(activity, text)
            }
        }, "update-download").start()
    }

    private fun localeOf(activity: Activity): Locale =
        activity.resources.configuration.locales[0] ?: Locale.getDefault()

    private fun percentOf(downloaded: Long, total: Long): Int =
        if (total > 0) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else -1

    /** Текст строки прогресса: `42% · 2,42 МБ/с · осталось ~18 с · 38,2 / 95,2 МБ` (МБ = 10^6, как в Android). */
    private fun formatProgress(activity: Activity, downloaded: Long, total: Long, bytesPerSec: Long, etaSec: Long): String {
        val locale = localeOf(activity)
        // Скорость: до 10 МБ/с — два знака после запятой (3,42 МБ/с), выше — один (12,0 МБ/с).
        val speed = String.format(locale, if (bytesPerSec < 10_000_000) "%.2f" else "%.1f", bytesPerSec / 1_000_000.0)
        val percent = percentOf(downloaded, total).coerceAtLeast(0)
        if (total <= 0)
            return activity.getString(R.string.update_downloading_status_unknown, percent, speed)
        return activity.getString(
            R.string.update_downloading_status,
            percent,
            speed,
            etaSec.coerceAtLeast(0).toInt(),
            String.format(locale, "%.1f", downloaded / 1_000_000.0),
            String.format(locale, "%.1f", total / 1_000_000.0),
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Загрузка: кандидаты (primary + зеркала), Range/параллельно, докачка, одиночный fallback.
    // ---------------------------------------------------------------------------------------------

    private fun validateUrl(raw: String): URL {
        val url = URL(raw.trim())
        val isLocal = url.host == "127.0.0.1" || url.host == "localhost"
        require(isLocal || url.protocol == "https") { "updates are downloaded over HTTPS only" }
        return url
    }

    private fun candidateUrls(update: UpdateChecker.UpdateInfo): List<String> {
        val result = LinkedHashSet<String>()
        result.add(update.url)
        for (mirror in update.mirrors) {
            val trimmed = mirror.trim()
            if (trimmed.isNotEmpty())
                result.add(trimmed)
        }
        return result.toList()
    }

    /**
     * Скачивает обновление, пробуя primary URL, а при ошибке — зеркала из манифеста.
     * Каждый кандидат проверяется по SHA-256 (если он есть в манифесте): битый/подменённый файл
     * не принимается, пробуется следующий URL.
     */
    private fun download(activity: Activity, update: UpdateChecker.UpdateInfo, onProgress: (Long, Long, Long, Long) -> Unit): File {
        val dir = File(activity.filesDir, "updates").apply { mkdirs() }
        val target = File(dir, "ladybird-${update.versionName}-arm64.apk")
        val temp = File(dir, "ladybird-download.tmp")

        // Уже скачано и хэш совпал — не тянем те же 95 МБ второй раз.
        if (target.exists() && target.length() > 0 && update.sha256.isNotEmpty() &&
            UpdateChecker.sha256OfFile(target).equals(update.sha256, ignoreCase = true)
        ) {
            onProgress(target.length(), target.length(), 0, 0)
            return target
        }

        val urls = candidateUrls(update)
        var lastError: Exception? = null
        for ((index, raw) in urls.withIndex()) {
            val role = if (index == 0) "primary" else "mirror #$index"
            try {
                val url = validateUrl(raw)
                Log.i(TAG, "downloading update from $role: $raw")
                downloadFrom(url, update, dir, target, temp, onProgress)
                if (update.sha256.isNotEmpty()) {
                    val actual = UpdateChecker.sha256OfFile(target)
                    if (!actual.equals(update.sha256, ignoreCase = true)) {
                        Log.e(TAG, "SHA-256 mismatch from $role ($raw): expected ${update.sha256}, got $actual")
                        target.delete()
                        throw IOException("SHA-256 mismatch: expected ${update.sha256}, got $actual")
                    }
                }
                Log.i(TAG, "downloaded ${target.length()} bytes from $role (candidate ${index + 1}/${urls.size})")
                return target
            } catch (error: Exception) {
                lastError = error
                Log.w(TAG, "update download failed from $role ($raw): $error")
                cleanup(temp, dir, removeTemp = true)
                if (index + 1 < urls.size)
                    Log.i(TAG, "trying next update URL (${index + 2}/${urls.size})")
            }
        }
        throw lastError ?: IOException("no update URLs")
    }

    private fun downloadFrom(
        url: URL,
        update: UpdateChecker.UpdateInfo,
        dir: File,
        target: File,
        temp: File,
        onProgress: (Long, Long, Long, Long) -> Unit,
    ) {
        val probe = probe(url)
        Log.i(TAG, "probe: total=${probe.total} ranges=${probe.ranges}")
        var done = false
        if (probe.ranges && probe.total >= PARALLEL_MIN_BYTES) {
            try {
                downloadParallel(url, update, probe.total, dir, temp, onProgress)
                done = true
            } catch (error: Exception) {
                Log.w(TAG, "parallel download failed ($error); falling back to a single stream")
                cleanupPartFiles(dir)
                temp.delete()
            }
        }
        if (!done) {
            downloadSingle(url, temp, onProgress)
        }
        if (target.exists())
            target.delete()
        check(temp.renameTo(target)) { "could not save the update file" }
        onProgress(target.length(), target.length(), 0, 0)
    }

    private class Probe(val total: Long, val ranges: Boolean)

    private fun open(url: URL, method: String): HttpURLConnection {
        val connection = url.openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "Limes-Android-Updater")
        return connection
    }

    /** Узнаём размер файла и поддержку Range: HEAD, а если он не дал ответа — GET с `Range: bytes=0-0`. */
    private fun probe(url: URL): Probe {
        var total = -1L
        var ranges = false
        try {
            val head = open(url, "HEAD")
            try {
                if (head.responseCode == 200) {
                    total = head.contentLengthLong
                    ranges = head.getHeaderField("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                }
            } finally {
                head.disconnect()
            }
        } catch (_: Exception) {
        }
        if (total <= 0 || !ranges) {
            try {
                val get = open(url, "GET")
                get.setRequestProperty("Range", "bytes=0-0")
                try {
                    val code = get.responseCode
                    if (code == 206) {
                        val full = get.getHeaderField("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull()
                        if (full != null && full > 0) {
                            total = full
                            ranges = true
                        }
                    } else if (code == 200 && total <= 0) {
                        total = get.contentLengthLong
                        ranges = false
                    }
                } finally {
                    get.disconnect()
                }
            } catch (_: Exception) {
            }
        }
        return Probe(total, ranges)
    }

    private class Chunk(val index: Int, val start: Long, val end: Long) {
        val length: Long get() = end - start + 1
    }

    private fun partFile(dir: File, index: Int): File = File(dir, "$PART_PREFIX$index")

    private fun cleanupPartFiles(dir: File) {
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith(PART_PREFIX) || file.name == PARTINFO_NAME)
                file.delete()
        }
    }

    private fun cleanup(temp: File, dir: File, removeTemp: Boolean) {
        cleanupPartFiles(dir)
        if (removeTemp)
            temp.delete()
    }

    private fun partCount(total: Long): Int {
        val bySize = ((total + PARALLEL_MIN_BYTES - 1) / PARALLEL_MIN_BYTES).toInt()
        return bySize.coerceIn(2, THREADS)
    }

    private fun etaOf(remaining: Long, bytesPerSec: Long): Long {
        if (remaining <= 0)
            return 0
        if (bytesPerSec <= 0)
            return 0
        return (remaining + bytesPerSec - 1) / bytesPerSec
    }

    /**
     * Параллельная Range-загрузка: файл делится на [partCount] кусков, каждый пишется в свой
     * `.partN`; существующие `.partN` продолжаются с их текущего размера. В конце куски
     * склеиваются во временный файл и проверяется итоговый размер.
     */
    private fun downloadParallel(
        url: URL,
        update: UpdateChecker.UpdateInfo,
        total: Long,
        dir: File,
        temp: File,
        onProgress: (Long, Long, Long, Long) -> Unit,
    ) {
        val n = partCount(total)
        val chunkSize = total / n
        val chunks = (0 until n).map { i ->
            val start = i * chunkSize
            val end = if (i == n - 1) total - 1 else start + chunkSize - 1
            Chunk(i, start, end)
        }
        val partinfo = File(dir, PARTINFO_NAME)
        val expectedInfo = "$total|${total % n}|${update.sha256}"
        if (!partinfo.exists() || partinfo.readText() != expectedInfo) {
            cleanupPartFiles(dir)
            partinfo.writeText(expectedInfo)
        }
        val downloaded = AtomicLong(0)
        for (chunk in chunks) {
            val part = partFile(dir, chunk.index)
            var have = part.length()
            if (have > chunk.length) {
                part.delete()
                have = 0
            }
            downloaded.addAndGet(have)
        }
        Log.i(TAG, "parallel download: $n threads, $total bytes, already have ${downloaded.get()} bytes")

        val executor = Executors.newFixedThreadPool(n)
        val errors: MutableList<Exception> = Collections.synchronizedList(ArrayList())
        val latch = CountDownLatch(n)
        val startedAt = System.nanoTime()
        var lastTime = startedAt
        var lastBytes = downloaded.get()
        var lastSpeed = 0L
        try {
            for (chunk in chunks) {
                executor.execute {
                    try {
                        downloadChunk(url, chunk, dir, downloaded)
                    } catch (error: Exception) {
                        synchronized(errors) { errors.add(error) }
                    } finally {
                        latch.countDown()
                    }
                }
            }
            while (!latch.await(PROGRESS_INTERVAL_MS, TimeUnit.MILLISECONDS)) {
                val now = System.nanoTime()
                val bytes = downloaded.get()
                val dt = (now - lastTime) / 1_000_000_000.0
                if (dt > 0.05) {
                    val speed = ((bytes - lastBytes) / dt).toLong().coerceAtLeast(0)
                    lastSpeed = speed
                    lastTime = now
                    lastBytes = bytes
                    onProgress(bytes, total, speed, etaOf(total - bytes, speed))
                }
            }
            executor.shutdown()
        } finally {
            executor.shutdownNow()
        }
        if (errors.isNotEmpty()) {
            cleanupPartFiles(dir)
            throw IOException("chunks failed: ${errors[0].message ?: errors[0]}")
        }
        for (chunk in chunks) {
            val have = partFile(dir, chunk.index).length()
            if (have != chunk.length) {
                cleanupPartFiles(dir)
                throw IOException("chunk ${chunk.index} has $have of ${chunk.length} bytes")
            }
        }
        // Склейка кусков во временный файл.
        temp.delete()
        FileOutputStream(temp).use { output ->
            val buffer = ByteArray(1024 * 1024)
            for (chunk in chunks) {
                val part = partFile(dir, chunk.index)
                part.inputStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0)
                            break
                        output.write(buffer, 0, read)
                    }
                }
                part.delete()
            }
        }
        cleanupPartFiles(dir)
        if (temp.length() != total)
            throw IOException("incomplete download: ${temp.length()} of $total bytes")
        onProgress(total, total, lastSpeed, 0)
    }

    private fun downloadChunk(url: URL, chunk: Chunk, dir: File, downloaded: AtomicLong) {
        val part = partFile(dir, chunk.index)
        var have = part.length()
        if (have > chunk.length) {
            part.delete()
            have = 0
        }
        if (have == chunk.length)
            return
        var attempt = 0
        while (have < chunk.length) {
            attempt++
            try {
                val connection = open(url, "GET")
                connection.setRequestProperty("Range", "bytes=${chunk.start + have}-${chunk.end}")
                try {
                    val code = connection.responseCode
                    if (code == 206) {
                        val contentRange = connection.getHeaderField("Content-Range") ?: ""
                        if (!contentRange.startsWith("bytes ${chunk.start + have}-"))
                            throw IOException("unexpected Content-Range: $contentRange")
                        connection.inputStream.use { input ->
                            FileOutputStream(part, true).use { output ->
                                val buffer = ByteArray(256 * 1024)
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read <= 0)
                                        break
                                    output.write(buffer, 0, read)
                                    have += read
                                    downloaded.addAndGet(read.toLong())
                                }
                            }
                        }
                        if (have < chunk.length)
                            throw IOException("chunk ${chunk.index} ended at $have of ${chunk.length}")
                    } else if (code == 200) {
                        throw IOException("server ignored Range (HTTP 200) for chunk ${chunk.index}")
                    } else {
                        throw IOException("HTTP $code for chunk ${chunk.index}")
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (error: Exception) {
                if (attempt >= CHUNK_ATTEMPTS)
                    throw IOException("chunk ${chunk.index}: ${error.message ?: error}")
                Log.w(TAG, "chunk ${chunk.index} attempt $attempt failed: $error; retrying")
                Thread.sleep(300L * attempt)
                have = part.length().coerceAtMost(chunk.length)
            }
        }
    }

    /** Одиночный поток: fallback, если сервер не умеет Range или параллельная загрузка не задалась. */
    private fun downloadSingle(url: URL, temp: File, onProgress: (Long, Long, Long, Long) -> Unit) {
        val connection = open(url, "GET")
        try {
            val code = connection.responseCode
            require(code == 200) { "HTTP $code" }
            val total = connection.contentLengthLong
            var received = 0L
            var lastTime = System.nanoTime()
            var lastBytes = 0L
            var lastSpeed = 0L
            connection.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0)
                            break
                        output.write(buffer, 0, read)
                        received += read
                        val now = System.nanoTime()
                        val dt = (now - lastTime) / 1_000_000_000.0
                        if (dt >= PROGRESS_INTERVAL_MS / 1000.0) {
                            val speed = ((received - lastBytes) / dt).toLong().coerceAtLeast(0)
                            lastSpeed = speed
                            lastTime = now
                            lastBytes = received
                            onProgress(received, total, speed, if (total > 0) etaOf(total - received, speed) else 0)
                        }
                    }
                }
            }
            if (total > 0 && received != total)
                throw IOException("incomplete download: $received of $total bytes")
            onProgress(received, total, lastSpeed, 0)
        } finally {
            connection.disconnect()
        }
    }

    private fun install(activity: Activity, file: File) {
        if (!canInstallPackages(activity)) {
            // Android требует явно разрешить установку APK из этого приложения — ведём пользователя туда.
            pendingApk = file
            pendingActivity = activity
            try {
                val intent = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .setData(Uri.parse("package:${activity.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                activity.startActivity(intent)
                notify(activity, activity.getString(R.string.update_allow_install))
            } catch (error: Exception) {
                notify(activity, activity.getString(R.string.update_allow_install_settings))
            }
            return
        }
        try {
            val uri: Uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (error: Exception) {
            Log.e(TAG, "installer is unavailable: $error")
            notify(activity, activity.getString(R.string.update_installer_failed, error.message ?: error.toString()))
        }
    }

    private fun notify(activity: Activity, message: String) {
        activity.runOnUiThread {
            android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
