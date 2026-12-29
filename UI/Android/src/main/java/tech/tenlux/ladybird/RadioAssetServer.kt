package tech.tenlux.ladybird

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * 0.6 «Эфир» (all-via-engine): крошечный loopback-сервер на 127.0.0.1:8141, который отдаёт движку
 * radio.html и radio_presets.json из assets (движок не умеет file:///android_asset).
 * Плюс POST /log — события страницы в logcat (тег RadioPage) для PoC/автотестов.
 * Живёт, пока жив процесс приложения (тот же процесс, что и браузер); после гибели процесса
 * страница уже загружена в память и продолжает играть, перезагрузка потребует перезапуска.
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
            val ss = ServerSocket(PORT, 8, InetAddress.getByName("127.0.0.1"))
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
            socket.soTimeout = 5000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val line = reader.readLine() ?: return
            val parts = line.split(" ")
            val method = parts.getOrElse(0) { "" }
            val path = parts.getOrElse(1) { "/" }.substringBefore('?')
            var contentLength = 0
            while (true) {
                val h = reader.readLine() ?: break
                if (h.isEmpty()) break
                if (h.lowercase().startsWith("content-length:")) contentLength = h.substringAfter(':').trim().toIntOrNull() ?: 0
            }
            if (method == "POST" && path == "/log") {
                val body = CharArray(contentLength)
                var off = 0
                while (off < contentLength) {
                    val n = reader.read(body, off, contentLength - off)
                    if (n < 0) break
                    off += n
                }
                Log.i(TAG, String(body, 0, off))
                try { RadioWidgetState.onPageEvent(app, String(body, 0, off)) } catch (_: Throwable) {}
                respond(socket, 204, "text/plain", ByteArray(0))
                return
            }
            when (path) {
                "/radio.html" -> respond(socket, 200, "text/html; charset=utf-8", asset(app, "radio.html"))
                "/radio_presets.json" -> respond(socket, 200, "application/json; charset=utf-8", asset(app, "radio_presets.json"))
                else -> respond(socket, 404, "text/plain", "not found".toByteArray())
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
