package tech.tenlux.ladybird

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * 0.6 «Эфир»: состояние радио для домашнего виджета 2×1.
 *
 * Источник событий — страница radio.html (POST /log -> RadioAssetServer): select/playing/pause_ev/stop/tick.
 * RadioAssetServer вызывает onPageEvent() в том же процессе, что и виджет; при изменении станции/игры
 * виджет обновляется через RadioWidgetProvider.updateAll().
 *
 * «Живость» (isLive) — по свежести последнего события страницы: tick приходит каждые 2 c, в том числе
 * в фоне/PiP. Если тиков нет > 6 c (страница закрыта/выгружена), виджет показывает последнюю станцию
 * и «Нажмите, чтобы слушать», а кнопка play запускает «Эфир» заново с автоплеем.
 */
object RadioWidgetState {
    private const val TAG = "RadioWidget"
    private const val PREFS = "radio_widget_state"
    private const val KEY_CUR = "cur"
    private const val KEY_NAME = "name"
    private const val KEY_LAST_INDEX = "last_index"
    private const val LIVE_MS = 6500L

    @Volatile private var lastEventAt = 0L
    @Volatile private var cur = -1
    @Volatile private var name = ""
    @Volatile private var playing = false
    @Volatile private var status = ""
    @Volatile private var loaded = false
    private var cachedNames: List<String>? = null
    private var cachedMeta: List<String>? = null

    data class Snapshot(val cur: Int, val name: String, val playing: Boolean, val status: String, val live: Boolean)

    private fun load(ctx: Context) {
        if (loaded) return
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        cur = p.getInt(KEY_CUR, -1)
        name = p.getString(KEY_NAME, "") ?: ""
        playing = false
        status = ""
        loaded = true
    }

    /** Радио-страница жива: последнее событие (tick) свежее. */
    fun isLive(ctx: Context): Boolean = loaded && lastEventAt > 0 && System.currentTimeMillis() - lastEventAt < LIVE_MS

    fun snapshot(ctx: Context): Snapshot {
        load(ctx)
        return Snapshot(cur, name, playing && isLive(ctx), status, isLive(ctx))
    }

    fun lastIndex(ctx: Context): Int {
        load(ctx)
        val v = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LAST_INDEX, -1)
        return if (v >= 0) v else cur
    }

    /** Имя станции из assets/radio_presets.json (кэш в памяти). */
    fun stationName(ctx: Context, i: Int): String {
        if (i < 0) return ""
        cachedNames?.let { return it.getOrElse(i) { "" } }
        try {
            val text = ctx.assets.open("radio_presets.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONObject(text).optJSONArray("stations") ?: JSONArray()
            val list = ArrayList<String>(arr.length())
            val metas = ArrayList<String>(arr.length())
            for (k in 0 until arr.length()) {
                val o = arr.optJSONObject(k)
                list.add(o?.optString("name", "") ?: "")
                val genre = o?.optString("genre", "") ?: ""
                val br = o?.optInt("bitrate_kbps", 0) ?: 0
                val codec = o?.optString("codec", "") ?: ""
                val parts = ArrayList<String>(3)
                if (genre.isNotBlank()) parts.add(genre)
                if (br > 0 || codec.isNotBlank()) parts.add((if (br > 0) "$br kbps" else "") + (if (codec.isNotBlank()) " $codec" else ""))
                metas.add(parts.joinToString(" · "))
            }
            cachedNames = list
            cachedMeta = metas
            return list.getOrElse(i) { "" }
        } catch (t: Throwable) {
            Log.w(TAG, "presets: ${t.message}")
            return ""
        }
    }

    /** Подпись станции для виджета стартовой: «жанр · битрейт кодек» (напр. «dance · 96 kbps AAC»). */
    fun stationMeta(ctx: Context, i: Int): String {
        if (i < 0) return ""
        cachedMeta?.let { return it.getOrElse(i) { "" } }
        stationName(ctx, i)
        return cachedMeta?.getOrElse(i) { "" } ?: ""
    }

    /** Событие страницы radio.html (JSON-строка из POST /log). */
    fun onPageEvent(ctx: Context, body: String) {
        if (!body.startsWith("{")) return
        try {
            load(ctx)
            val o = JSONObject(body)
            val ev = o.optString("ev")
            var changed = false
            when (ev) {
                "select" -> {
                    cur = o.optInt("i", cur)
                    name = o.optString("name", stationName(ctx, cur))
                    playing = false
                    status = "loading"
                    changed = true
                }
                "playing" -> {
                    val i = o.optInt("i", cur)
                    if (i >= 0) {
                        val evName = o.optString("name", "")
                        cur = i
                        name = if (evName.isNotBlank()) evName else if (name.isNotBlank()) name else stationName(ctx, i)
                        playing = true
                        status = "playing"
                        changed = true
                    }
                }
                "pause_ev" -> {
                    if (playing) {
                        playing = false
                        status = "paused"
                        changed = true
                    }
                }
                "stop" -> {
                    if (cur != -1 || playing || name.isNotEmpty()) {
                        cur = -1
                        name = ""
                        playing = false
                        status = ""
                        changed = true
                    }
                }
                "waiting", "stalled" -> {
                    if (status != "loading") {
                        status = "loading"
                        changed = true
                    }
                }
                "error" -> {
                    if (status != "error" || playing) {
                        status = "error"
                        playing = false
                        changed = true
                    }
                }
                "play_reject" -> {
                    if (status != "blocked" || playing) {
                        status = "blocked"
                        playing = false
                        changed = true
                    }
                }
                "tick" -> {
                    val i = o.optInt("i", -1)
                    val paused = o.optBoolean("paused", true)
                    val rs = o.optInt("rs", 0)
                    if (i < 0) {
                        if (cur != -1 || playing || name.isNotEmpty()) {
                            cur = -1
                            name = ""
                            playing = false
                            status = ""
                            changed = true
                        }
                    } else {
                        val newPlaying = !paused && rs >= 2
                        val newStatus = when {
                            newPlaying -> "playing"
                            paused -> "paused"
                            else -> "loading"
                        }
                        if (cur != i || playing != newPlaying || status != newStatus || name.isEmpty()) {
                            val stationChanged = cur != i
                            val evName = o.optString("name", "")
                            cur = i
                            if (name.isEmpty() || stationChanged) name = if (evName.isNotBlank()) evName else stationName(ctx, i)
                            playing = newPlaying
                            status = newStatus
                            changed = true
                        }
                    }
                }
            }
            lastEventAt = System.currentTimeMillis()
            if (changed) {
                val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val ed = p.edit().putInt(KEY_CUR, cur).putString(KEY_NAME, name)
                if (cur >= 0) ed.putInt(KEY_LAST_INDEX, cur)
                ed.apply()
                Log.i(TAG, "state ev=$ev cur=$cur playing=$playing status=$status name=\"$name\"")
                RadioWidgetProvider.updateAll(ctx)
            }
        } catch (t: Throwable) {
            // не JSON / не наше событие — молча
        }
    }
}
