package tech.tenlux.ladybird

import android.content.Context
import org.json.JSONObject

/** Станция «Пускача»: пресет из assets/radio_presets.json. */
data class RadioStation(
    val id: String,
    val name: String,
    val url: String,
    val codec: String = "",
    val bitrateKbps: Int = 0,
    val lang: String = "",
    val genre: String = "",
) {
    val subtitle: String
        get() = listOf(codec, if (bitrateKbps > 0) "$bitrateKbps kbps" else "", genre)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
}

/**
 * 0.6 «Пускач» MVP-1a: пресеты станций (10 проверенных из radio-stations.json) и последняя станция.
 * Пользовательские станции / SAF / виджет — шаг (B) / 1b.
 */
object RadioStations {
    private const val PREFS = "puskach_radio"
    private const val KEY_LAST = "last_station_id"
    private const val ASSET = "radio_presets.json"

    /** Только https: cleartext-потоки в 1a не открываем. */
    fun isAllowedUrl(url: String): Boolean {
        val u = url.trim()
        if (!u.startsWith("https://", ignoreCase = true)) return false
        val host = u.removePrefix("https://").substringBefore('/').substringBefore(':')
        return host.isNotBlank() && !host.contains(' ') && !host.contains('@')
    }

    fun presets(context: Context): List<RadioStation> {
        val out = ArrayList<RadioStation>()
        try {
            val text = context.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONObject(text).optJSONArray("stations") ?: return emptyList()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url", "").trim()
                val name = o.optString("name", "").trim()
                if (name.isEmpty() || !isAllowedUrl(url)) continue
                out.add(
                    RadioStation(
                        id = o.optString("id", "station-$i"),
                        name = name,
                        url = url,
                        codec = o.optString("codec", "").uppercase(),
                        bitrateKbps = o.optInt("bitrate_kbps", 0),
                        lang = o.optString("lang", ""),
                        genre = o.optString("genre", ""),
                    ),
                )
            }
        } catch (_: Throwable) {
        }
        return out
    }

    fun lastStationId(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST, null)

    fun setLastStationId(context: Context, id: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LAST, id).apply()
    }
}
