/*
 * Закладки: локальный список страниц (SharedPreferences + JSON), без синхронизации.
 * B5: импорт/экспорт — BookmarkTransfer (форматы JSON/Netscape HTML) + BookmarksActivity
 * (локальный файл через системный SAF); облака и сетевых запросов здесь нет.
 */

package tech.tenlux.ladybird

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class BookmarksStore(context: Context) {
    private val prefs = context.getSharedPreferences("bookmarks", Context.MODE_PRIVATE)

    private fun load(): MutableList<BookmarkItem> {
        val raw = prefs.getString(KEY, "[]") ?: "[]"
        val result = mutableListOf<BookmarkItem>()
        try {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val url = item.optString("url", "")
                if (url.isEmpty())
                    continue
                result.add(
                    BookmarkItem(
                        url = url,
                        title = item.optString("title", url),
                        addedAt = item.optLong("addedAt", 0L),
                    )
                )
            }
        } catch (_: Exception) {
            // Битый JSON — начинаем с чистого списка, не роняя настройки.
        }
        return result
    }

    private fun save(items: List<BookmarkItem>) {
        val array = JSONArray()
        for (item in items) {
            val objectItem = JSONObject()
            objectItem.put("url", item.url)
            objectItem.put("title", item.title)
            objectItem.put("addedAt", item.addedAt)
            array.put(objectItem)
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    fun all(): List<BookmarkItem> = load().sortedByDescending { it.addedAt }

    fun isBookmarked(url: String): Boolean = load().any { it.url == url }

    /** Добавляет страницу или убирает её из закладок. Возвращает true, если добавили. */
    fun toggle(url: String, title: String): Boolean {
        val items = load()
        val existing = items.firstOrNull { it.url == url }
        if (existing != null) {
            items.remove(existing)
            save(items)
            return false
        }
        items.add(BookmarkItem(url = url, title = title.ifEmpty { url }, addedAt = System.currentTimeMillis()))
        save(items)
        return true
    }

    fun remove(url: String) {
        val items = load()
        items.removeAll { it.url == url }
        save(items)
    }

    /**
     * B5: заменяет весь список одной операцией (результат BookmarkTransfer.merge для импорта).
     * Вызывать только с уже проверенными записями: URL http(s), без дублей.
     */
    fun replaceAll(items: List<BookmarkItem>) {
        save(items)
    }

    private companion object {
        const val KEY = "items"
    }
}
