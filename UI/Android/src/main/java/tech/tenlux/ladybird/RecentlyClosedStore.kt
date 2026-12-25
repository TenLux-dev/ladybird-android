/*
 * Недавно закрытые вкладки: список страниц, закрытых в обычных (не приватных) вкладках.
 * Хранится локально (SharedPreferences + JSON), без сети; лимит 25 записей (как
 * MAX_SESSION_RESULTS у WebExtension sessions), дубли по URL схлопываются — повторное
 * закрытие той же страницы поднимает её наверх с новым временем.
 *
 * NB: движковый backend (LibWebView/Rust/src/web_extensions/sessions.rs) — это
 * WebExtension sessions API: он лишь отдаёт расширению список, который держит UI
 * (ExtensionPlaces::set_ui_sessions_handler / closed_tabs_read). В Android-приложении
 * UI-обработчик не зарегистрирован (и Zygote-процесс не вызывает закрытие вкладок),
 * поэтому список ведёт сам UI (Kotlin) — как и предполагает контракт sessions.rs.
 */

package tech.tenlux.ladybird

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class RecentlyClosedStore(context: Context) {
    data class Entry(val url: String, val title: String, val closedAt: Long)

    private val prefs = context.getSharedPreferences("recently_closed", Context.MODE_PRIVATE)

    private fun load(): MutableList<Entry> {
        val raw = prefs.getString(KEY, "[]") ?: "[]"
        val result = mutableListOf<Entry>()
        try {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val url = item.optString("url", "")
                if (url.isEmpty())
                    continue
                result.add(
                    Entry(
                        url = url,
                        title = item.optString("title", ""),
                        closedAt = item.optLong("closedAt", 0L),
                    )
                )
            }
        } catch (_: Exception) {
            // Битый JSON — начинаем с чистого списка.
        }
        return result
    }

    private fun save(items: List<Entry>) {
        val array = JSONArray()
        for (item in items) {
            val objectItem = JSONObject()
            objectItem.put("url", item.url)
            objectItem.put("title", item.title)
            objectItem.put("closedAt", item.closedAt)
            array.put(objectItem)
        }
        // commit(): список должен пережить закрытие последней вкладки (finish процесса).
        prefs.edit().putString(KEY, array.toString()).commit()
    }

    /** Список, самые недавно закрытые первыми; дублей по URL нет. */
    fun all(): List<Entry> = load().sortedByDescending { it.closedAt }

    /**
     * Запомнить закрытую вкладку. Дубль по URL убирается: страница поднимается наверх
     * с новым заголовком и временем. Список ограничен [MAX_ENTRIES].
     */
    fun record(url: String, title: String, closedAt: Long = System.currentTimeMillis()) {
        if (url.isEmpty())
            return
        val entries = load().filter { it.url != url }.toMutableList()
        entries.add(0, Entry(url, title, closedAt))
        entries.sortByDescending { it.closedAt }
        save(entries.take(MAX_ENTRIES))
    }

    /** Убрать запись (после повторного открытия). */
    fun remove(url: String) {
        val entries = load()
        if (entries.none { it.url == url })
            return
        save(entries.filter { it.url != url })
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    companion object {
        const val MAX_ENTRIES = 25
        private const val KEY = "entries"
    }
}
