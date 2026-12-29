package tech.tenlux.ladybird

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 0.6 «Эфир»: плейлист пользователя (кнопка «Плейлист» в radio.html).
 *
 * Хранится на Android-стороне в filesDir/radio/playlist.json:
 *   { version, urlStations:[{id,name,url}], localTracks:[{id,name,file}], hiddenBuiltin:[presetId…] }
 * Локальные файлы копируются в filesDir/radio/local/<id>.<ext> (SAF-доступ теряется, копия — нет)
 * и отдаются странице через RadioAssetServer: GET /local/<id> (с поддержкой Range).
 * Встроенные 10 станций берутся из assets/radio_presets.json; любую можно удалить — её id попадёт
 * в hiddenBuiltin (персист), а «Вернуть стандартные» очищает hiddenBuiltin (добавленные не трогает).
 * Очередь воспроизведения = items (встроенные видимые + url-станции + локальные треки).
 */
object RadioPlaylistStore {
    private const val TAG = "RadioPage"
    private const val DIR = "radio"
    private const val JSON_NAME = "playlist.json"
    private const val LOCAL_DIR = "local"

    data class Builtin(val id: String, val name: String, val url: String)

    private class State {
        val urls = ArrayList<JSONObject>()
        val locals = ArrayList<JSONObject>()
        val hidden = HashSet<String>()
    }

    private fun dir(ctx: Context): File = File(ctx.filesDir, DIR).apply { mkdirs() }
    private fun localDir(ctx: Context): File = File(dir(ctx), LOCAL_DIR).apply { mkdirs() }
    private fun jsonFile(ctx: Context): File = File(dir(ctx), JSON_NAME)

    private fun load(ctx: Context): State {
        val st = State()
        try {
            val f = jsonFile(ctx)
            if (f.exists()) {
                val o = JSONObject(f.readText(Charsets.UTF_8))
                o.optJSONArray("urlStations")?.let { arr -> for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { st.urls.add(it) } }
                o.optJSONArray("localTracks")?.let { arr -> for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { st.locals.add(it) } }
                o.optJSONArray("hiddenBuiltin")?.let { arr -> for (i in 0 until arr.length()) st.hidden.add(arr.optString(i)) }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "playlist load: ${t.message}")
        }
        return st
    }

    private fun save(ctx: Context, st: State) {
        try {
            val o = JSONObject()
            o.put("version", 1)
            o.put("urlStations", JSONArray(st.urls))
            o.put("localTracks", JSONArray(st.locals))
            o.put("hiddenBuiltin", JSONArray(st.hidden.toList()))
            val f = jsonFile(ctx)
            val tmp = File(dir(ctx), "$JSON_NAME.tmp")
            tmp.writeText(o.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(f)) {
                f.writeText(o.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "playlist save: ${t.message}")
        }
    }

    /** Встроенные станции из assets (10 шт.). */
    fun builtin(ctx: Context): List<Builtin> {
        try {
            val text = ctx.assets.open("radio_presets.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONObject(text).optJSONArray("stations") ?: return emptyList()
            val out = ArrayList<Builtin>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").ifBlank { "b$i" }
                out.add(Builtin(id, o.optString("name", id), o.optString("url", "")))
            }
            return out
        } catch (t: Throwable) {
            Log.w(TAG, "builtin: ${t.message}")
            return emptyList()
        }
    }

    /** JSON для страницы: {"items":[{id,name,url,kind}]} — встроенные видимые, затем URL-станции, затем локальные. */
    @Synchronized
    fun playlistJson(ctx: Context): String {
        val st = load(ctx)
        val items = JSONArray()
        for (b in builtin(ctx)) {
            if (st.hidden.contains(b.id)) continue
            items.put(JSONObject().put("id", b.id).put("name", b.name).put("url", b.url).put("kind", "builtin"))
        }
        for (u in st.urls) {
            items.put(JSONObject().put("id", u.optString("id")).put("name", u.optString("name")).put("url", u.optString("url")).put("kind", "url"))
        }
        for (l in st.locals) {
            items.put(JSONObject().put("id", l.optString("id")).put("name", l.optString("name")).put("url", "/local/" + l.optString("id")).put("kind", "local"))
        }
        return JSONObject().put("items", items).toString()
    }

    private fun newId(prefix: String, existing: Set<String>): String {
        var n = 0
        while (true) {
            val id = prefix + java.lang.Long.toString(System.currentTimeMillis(), 36) + "-" + n
            if (!existing.contains(id)) return id
            n += 1
        }
    }

    /** Добавить интернет-радио по ссылке. Возвращает JSON {ok, item|error}. */
    @Synchronized
    fun addUrl(ctx: Context, rawName: String, rawUrl: String): JSONObject {
        val url = rawUrl.trim()
        val rx = Regex("^https?://[^\\s]+$", RegexOption.IGNORE_CASE)
        if (!rx.matches(url)) return JSONObject().put("ok", false).put("error", "URL должен начинаться с http:// или https://")
        val st = load(ctx)
        val existing = HashSet<String>()
        for (u in st.urls) existing.add(u.optString("id"))
        for (l in st.locals) existing.add(l.optString("id"))
        val id = newId("u-", existing)
        var name = rawName.trim()
        if (name.isEmpty()) name = url.substringAfter("://").substringBefore("/").ifBlank { "Радио" }
        val item = JSONObject().put("id", id).put("name", name).put("url", url)
        st.urls.add(item)
        save(ctx, st)
        Log.i(TAG, "playlist add-url id=$id name=\"$name\" url=$url")
        return JSONObject().put("ok", true).put("item", JSONObject().put("id", id).put("name", name).put("url", url).put("kind", "url"))
    }

    /** Удалить элемент плейлиста (встроенный → скрыть; url → убрать; local → удалить файл). */
    @Synchronized
    fun remove(ctx: Context, id: String): Boolean {
        if (id.isBlank()) return false
        val st = load(ctx)
        var ok = false
        val bi = builtin(ctx).firstOrNull { it.id == id }
        if (bi != null) {
            st.hidden.add(id)
            ok = true
        } else {
            val ui = st.urls.indexOfFirst { it.optString("id") == id }
            if (ui >= 0) {
                st.urls.removeAt(ui)
                ok = true
            }
            val li = st.locals.indexOfFirst { it.optString("id") == id }
            if (li >= 0) {
                val file = st.locals[li].optString("file")
                st.locals.removeAt(li)
                try {
                    if (file.isNotBlank()) File(localDir(ctx), file).delete()
                } catch (_: Throwable) {
                }
                ok = true
            }
        }
        if (ok) {
            save(ctx, st)
            Log.i(TAG, "playlist remove id=$id ok=$ok")
        }
        return ok
    }

    /** «Вернуть стандартные»: снять скрытие со всех встроенных (добавленные/локальные не трогаем). */
    @Synchronized
    fun restoreBuiltin(ctx: Context): Int {
        val st = load(ctx)
        val n = st.hidden.size
        st.hidden.clear()
        save(ctx, st)
        Log.i(TAG, "playlist restore-builtin restored=$n")
        return n
    }

    /** Локальный файл по id (для /local/<id>). */
    @Synchronized
    fun localFile(ctx: Context, id: String): File? {
        if (id.isBlank() || id.contains('/') || id.contains("..")) return null
        val st = load(ctx)
        val l = st.locals.firstOrNull { it.optString("id") == id } ?: return null
        val f = File(localDir(ctx), l.optString("file"))
        return if (f.exists() && f.isFile) f else null
    }

    /**
     * Скопировать выбранные через SAF файлы в filesDir/radio/local и добавить в плейлист.
     * Возвращает human-строку (для лога/сообщения): "добавлено N, ошибок M".
     */
    @Synchronized
    fun addLocalFiles(ctx: Context, uris: List<Uri>): String {
        val st = load(ctx)
        var added = 0
        var failed = 0
        val existing = HashSet<String>()
        for (l in st.locals) existing.add(l.optString("id"))
        for (u in st.urls) existing.add(u.optString("id"))
        for ((idx, uri) in uris.withIndex()) {
            try {
                var display = ""
                try {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) display = c.getString(0) ?: ""
                    }
                } catch (_: Throwable) {
                }
                if (display.isBlank()) display = uri.lastPathSegment?.substringAfterLast('/') ?: ""
                display = display.trim()
                if (display.isBlank()) display = "трек ${idx + 1}"
                var mime = ""
                try {
                    mime = ctx.contentResolver.getType(uri) ?: ""
                } catch (_: Throwable) {
                }
                val extFromName = display.substringAfterLast('.', "").lowercase()
                val ext = when {
                    extFromName.matches(Regex("[a-z0-9]{1,5}")) && extFromName != display.lowercase() -> extFromName
                    mime == "audio/mpeg" -> "mp3"
                    mime == "audio/mp4" || mime == "audio/x-m4a" -> "m4a"
                    mime == "audio/aac" || mime == "audio/aacp" -> "aac"
                    mime == "audio/ogg" || mime == "audio/opus" -> "ogg"
                    mime == "audio/flac" || mime == "audio/x-flac" -> "flac"
                    mime == "audio/wav" || mime == "audio/x-wav" -> "wav"
                    else -> "mp3"
                }
                val id = newId("l-", existing)
                existing.add(id)
                val dest = File(localDir(ctx), "$id.$ext")
                var copied = 0L
                ctx.contentResolver.openInputStream(uri)?.use { inp ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            copied += n
                            if (copied > 400L * 1024 * 1024) throw java.io.IOException("файл больше 400 МБ")
                        }
                    }
                } ?: throw java.io.IOException("нет доступа к файлу")
                if (copied <= 0L) {
                    dest.delete()
                    throw java.io.IOException("пустой файл")
                }
                val title = display.substringBeforeLast('.', display).ifBlank { display }
                val o = JSONObject().put("id", id).put("name", title).put("file", dest.name)
                st.locals.add(o)
                save(ctx, st)
                added += 1
                Log.i(TAG, "playlist add-local id=$id name=\"$title\" file=${dest.name} bytes=$copied")
            } catch (t: Throwable) {
                failed += 1
                Log.w(TAG, "playlist add-local failed uri=$uri: ${t.message}")
            }
        }
        return "добавлено $added" + (if (failed > 0) ", ошибок $failed" else "")
    }
}
