package tech.tenlux.ladybird

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * 0.6 «Эфир» (all-via-engine): крошечный loopback-сервер на 127.0.0.1:8141, который отдаёт движку
 * radio.html, radio_presets.json и плейлист пользователя.
 *
 *   GET  /radio.html, /radio_presets.json         — статика из assets
 *   GET  /playlist.json                            — items: встроенные видимые + URL-станции + локальные треки
 *   GET  /local/<id>                               — локальный трек из filesDir/radio/local (Range → 206)
 *   POST /log                                      — события страницы в logcat (RadioPage) + RadioWidgetState
 *   POST /playlist/add-url      {name,url}         — добавить интернет-радио по ссылке
 *   POST /playlist/remove       {id}               — удалить элемент (встроенный скрывается, local-файл удаляется)
 *   POST /playlist/restore-builtin                 — вернуть стандартные 10 станций (добавленные не трогаем)
 *   POST /pick-local                               — открыть системный file picker (audio mime), копирование в filesDir;
 *                                                    по завершении LadybirdActivity шлёт JS window.__radioPlaylistChanged()
 *
 * Живёт, пока жив процесс приложения (тот же процесс, что и браузер).
 */
object RadioAssetServer {
    private const val TAG = "RadioPage"
    const val PORT = 8141
    @Volatile
    private var started = false
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun url(): String = "http://127.0.0.1:$PORT/radio.html"

    @Synchronized
    fun start(context: Context) {
        if (started) return
        val app = context.applicationContext
        try {
            val ss = ServerSocket(PORT, 16, InetAddress.getByName("127.0.0.1"))
            server = ss
            started = true
            Thread({
                while (!ss.isClosed) {
                    try {
                        val s = ss.accept()
                        pool.execute { handle(app, s) }
                    } catch (t: Throwable) {
                        if (!ss.isClosed) Log.w(TAG, "accept: $t")
                    }
                }
            }, "RadioAssetServer").apply { isDaemon = true }.start()
            Log.i(TAG, "RadioAssetServer started on $PORT")
        } catch (t: Throwable) {
            Log.w(TAG, "start failed: $t")
        }
    }

    private fun handle(app: Context, socket: Socket) {
        try {
            socket.soTimeout = 8000
            val inp = socket.getInputStream()
            // Заголовок читаем побайтово (до пустой строки), тело — ровно contentLength БАЙТ (UTF-8 имена станций!).
            val headBuf = java.io.ByteArrayOutputStream()
            while (true) {
                val b = inp.read()
                if (b < 0) break
                headBuf.write(b)
                val arr = headBuf.toByteArray()
                val n = arr.size
                if (n >= 4 && arr[n - 1] == '\n'.code.toByte() && arr[n - 2] == '\r'.code.toByte() && arr[n - 3] == '\n'.code.toByte() && arr[n - 4] == '\r'.code.toByte()) break
            }
            val head = String(headBuf.toByteArray(), Charsets.UTF_8)
            val lines = head.split("\r\n")
            val parts = lines[0].split(" ")
            val method = parts.getOrElse(0) { "" }
            val rawPath = parts.getOrElse(1) { "/" }
            val path = rawPath.substringBefore('?')
            var contentLength = 0
            var rangeHeader: String? = null
            for (k in 1 until lines.size) {
                val h = lines[k]
                if (h.isEmpty()) continue
                val lower = h.lowercase()
                if (lower.startsWith("content-length:")) contentLength = h.substringAfter(':').trim().toIntOrNull() ?: 0
                if (lower.startsWith("range:")) rangeHeader = h.substringAfter(':').trim()
            }
            var body = ""
            if (contentLength > 0) {
                val bytes = ByteArray(contentLength)
                var off = 0
                while (off < contentLength) {
                    val n = inp.read(bytes, off, contentLength - off)
                    if (n < 0) break
                    off += n
                }
                body = String(bytes, 0, off, Charsets.UTF_8)
            }

            if (method == "POST" && path == "/log") {
                Log.i(TAG, body)
                try {
                    RadioWidgetState.onPageEvent(app, body)
                } catch (_: Throwable) {
                }
                respond(socket, 204, "text/plain", ByteArray(0))
                return
            }
            if (method == "POST") {
                when (path) {
                    "/playlist/add-url" -> {
                        val o = org.json.JSONObject(body.ifBlank { "{}" })
                        val res = RadioPlaylistStore.addUrl(app, o.optString("name", ""), o.optString("url", ""))
                        respondJson(socket, if (res.optBoolean("ok", false)) 200 else 400, res)
                        return
                    }
                    "/playlist/remove" -> {
                        val o = org.json.JSONObject(body.ifBlank { "{}" })
                        val ok = RadioPlaylistStore.remove(app, o.optString("id", ""))
                        respondJson(socket, 200, org.json.JSONObject().put("ok", ok))
                        return
                    }
                    "/playlist/restore-builtin" -> {
                        val n = RadioPlaylistStore.restoreBuiltin(app)
                        respondJson(socket, 200, org.json.JSONObject().put("ok", true).put("restored", n))
                        return
                    }
                    "/pick-local" -> {
                        val ok = try {
                            LadybirdActivity.requestRadioLocalPickerFromRadio()
                        } catch (t: Throwable) {
                            Log.w(TAG, "pick-local: ${t.message}")
                            false
                        }
                        Log.i(TAG, "pick-local requested ok=$ok")
                        respondJson(socket, 200, org.json.JSONObject().put("ok", ok).put("error", if (ok) "" else "радио-страница не активна"))
                        return
                    }
                }
            }
            if (method == "GET" && path.startsWith("/local/")) {
                val id = path.removePrefix("/local/").substringBefore('?')
                val f = RadioPlaylistStore.localFile(app, id)
                if (f == null) {
                    respond(socket, 404, "text/plain", "not found".toByteArray(Charsets.UTF_8))
                } else {
                    serveFile(socket, f, mimeFor(f.name), rangeHeader)
                }
                return
            }
            when (path) {
                "/radio.html" -> respond(socket, 200, "text/html; charset=utf-8", asset(app, "radio.html"))
                "/radio_presets.json" -> respond(socket, 200, "application/json; charset=utf-8", asset(app, "radio_presets.json"))
                "/playlist.json" -> respond(socket, 200, "application/json; charset=utf-8", RadioPlaylistStore.playlistJson(app).toByteArray(Charsets.UTF_8))
                else -> respond(socket, 404, "text/plain", "not found".toByteArray(Charsets.UTF_8))
            }
        } catch (t: Throwable) {
            Log.w(TAG, "handle: $t")
        } finally {
            try {
                socket.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "aac" -> "audio/aac"
        "m4a", "mp4" -> "audio/mp4"
        "ogg", "oga", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        else -> "application/octet-stream"
    }

    /** Отдаёт файл с поддержкой Range (206) — для <audio> и перемотки. */
    private fun serveFile(socket: Socket, f: File, type: String, rangeHeader: String?) {
        val size = f.length()
        var start = 0L
        var end = size - 1
        var partial = false
        if (rangeHeader != null && rangeHeader.lowercase().startsWith("bytes=")) {
            try {
                val spec = rangeHeader.substringAfter('=').substringBefore(',').trim()
                val a = spec.substringBefore('-').trim()
                val b = spec.substringAfter('-', "").trim()
                if (a.isEmpty()) {
                    val n = b.toLong()
                    if (n > 0) { start = (size - n).coerceAtLeast(0); end = size - 1; partial = true }
                } else {
                    start = a.toLong().coerceIn(0, (size - 1).coerceAtLeast(0))
                    end = if (b.isEmpty()) size - 1 else b.toLong().coerceIn(start, (size - 1).coerceAtLeast(0))
                    partial = true
                }
            } catch (_: Throwable) {
                start = 0; end = size - 1; partial = false
            }
        }
        val len = (end - start + 1).coerceAtLeast(0)
        val head = StringBuilder()
        head.append("HTTP/1.1 ").append(if (partial) "206 Partial Content" else "200 OK").append("\r\n")
        head.append("Content-Type: ").append(type).append("\r\n")
        head.append("Content-Length: ").append(len).append("\r\n")
        head.append("Accept-Ranges: bytes\r\n")
        if (partial) head.append("Content-Range: bytes ").append(start).append("-").append(end).append("/").append(size).append("\r\n")
        head.append("Cache-Control: no-store\r\nConnection: close\r\n\r\n")
        val out: OutputStream = socket.getOutputStream()
        out.write(head.toString().toByteArray(Charsets.UTF_8))
        RandomAccessFile(f, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(64 * 1024)
            var remaining = len
            while (remaining > 0) {
                val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n < 0) break
                out.write(buf, 0, n)
                remaining -= n
            }
        }
        out.flush()
    }

    private fun respondJson(socket: Socket, code: Int, json: org.json.JSONObject) {
        respond(socket, code, "application/json; charset=utf-8", json.toString().toByteArray(Charsets.UTF_8))
    }

    private fun asset(app: Context, name: String): ByteArray = try {
        app.assets.open(name).use { it.readBytes() }
    } catch (t: Throwable) {
        Log.w(TAG, "asset $name: $t")
        ByteArray(0)
    }

    private fun respond(socket: Socket, code: Int, type: String, body: ByteArray) {
        val reason = when (code) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Error"
        }
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        val out: OutputStream = socket.getOutputStream()
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
    }
}
