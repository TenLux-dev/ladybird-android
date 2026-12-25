/*
 * Per-site zoom (0.5.3, NIGHT-2): SharedPreferences map host -> percent (50..300, меню — шаг 10%).
 * Ключ сайта — только host в нижнем регистре: без схемы и порта, субдомены раздельно
 * (www.example.com != example.com; http и https одного хоста делят запись).
 * 100% — значение по умолчанию: запись для хоста удаляется (как и «Сбросить масштаб (100%)»).
 * Карта — единственный источник истины: WebView запоминает сюда масштаб при zoom in/out, pinch
 * и reset, а при завершении загрузки главного фрейма (навигация/reload/back-forward/новая
 * вкладка) применяет сохранённый для хоста процент через native set_zoom и синхронизирует
 * процент в меню с фактическим масштабом движка. Другие открытые вкладки не меняются, пока
 * сами не загрузятся (per-tab независимость). Очистка — clear() (системная очистка данных
 * приложения удаляет SharedPreferences site_zoom).
 */

package tech.tenlux.ladybird

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.util.Locale

class SiteZoomStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(host: String): Int? {
        val value = load()[host] ?: return null
        return value.coerceIn(MIN_PERCENT, MAX_PERCENT)
    }

    /** Сохранить масштаб хоста; 100% = значение по умолчанию — запись удаляется. */
    fun put(host: String, percent: Int) {
        if (host.isEmpty()) return
        val clamped = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
        val map = load()
        if (clamped == DEFAULT_PERCENT) {
            if (map.remove(host) == null) return
        } else {
            if (map[host] == clamped) return
            map[host] = clamped
        }
        save(map)
    }

    fun remove(host: String) {
        val map = load()
        if (map.remove(host) != null) save(map)
    }

    /** Полная очистка карты (например, «Очистить данные» / сброс настроек). */
    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    fun all(): Map<String, Int> = load()

    private fun load(): MutableMap<String, Int> {
        val raw = prefs.getString(KEY, "{}") ?: "{}"
        val result = LinkedHashMap<String, Int>()
        try {
            val obj = JSONObject(raw)
            for (key in obj.keys()) {
                val value = obj.optInt(key, -1)
                if (key.isNotEmpty() && value in MIN_PERCENT..MAX_PERCENT) result[key] = value
            }
        } catch (_: Exception) {
            // Битый JSON — начинаем с пустой карты.
        }
        return result
    }

    private fun save(map: Map<String, Int>) {
        val obj = JSONObject()
        for ((host, percent) in map) obj.put(host, percent)
        prefs.edit().putString(KEY, obj.toString()).apply()
    }

    companion object {
        const val MIN_PERCENT = 50
        const val MAX_PERCENT = 300
        const val DEFAULT_PERCENT = 100
        private const val PREFS = "site_zoom"
        private const val KEY = "hosts"

        /**
         * Ключ сайта для per-site zoom: только host в нижнем регистре, без схемы и порта;
         * субдомены раздельно. Для не-http(s) URL (about:, data:, srcdoc) — null (без записи).
         */
        fun hostKey(url: String?): String? {
            if (url.isNullOrEmpty()) return null
            return try {
                val uri = Uri.parse(url)
                val scheme = uri.scheme?.lowercase(Locale.ROOT)
                if (scheme != "http" && scheme != "https") return null
                uri.host?.lowercase(Locale.ROOT)?.trimEnd('.')?.takeIf { it.isNotEmpty() }
            } catch (_: Exception) {
                null
            }
        }
    }
}
