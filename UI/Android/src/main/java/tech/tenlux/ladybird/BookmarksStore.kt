/*
 * Закладки: локальный список страниц (SharedPreferences + JSON), без синхронизации.
 * B5: импорт/экспорт — BookmarkTransfer (форматы JSON/Netscape HTML) + BookmarksActivity
 * (локальный файл через системный SAF); облака и сетевых запросов здесь нет.
 * W1 (0.5.2): редактирование и порядок. Необязательное поле BookmarkItem.order задаёт
 * отображаемый порядок (0..n-1); записи без order (старые и импорт без порядка) идут после
 * них по addedAt desc — обратная совместимость. move() нормализует order для всего списка,
 * новая закладка встаёт наверх.
 */

package tech.tenlux.ladybird

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class BookmarksStore(context: Context) {
    private val prefs = context.getSharedPreferences("bookmarks", Context.MODE_PRIVATE)

    enum class UpdateResult { UPDATED, NOT_FOUND, DUPLICATE_URL }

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
                val order = if (item.has("order") && !item.isNull("order")) item.optLong("order", 0L) else null
                result.add(
                    BookmarkItem(
                        url = url,
                        title = item.optString("title", url),
                        addedAt = item.optLong("addedAt", 0L),
                        order = order,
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
            item.order?.let { objectItem.put("order", it) }
            array.put(objectItem)
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    /**
     * W1: текущий порядок показа. Записи с явным order — по возрастанию order; старые записи
     * без order (или импорт без порядка) — после них по addedAt desc (как раньше).
     */
    fun all(): List<BookmarkItem> {
        val items = load()
        val ordered = items.filter { it.order != null }
            .sortedWith(compareBy<BookmarkItem> { it.order ?: Long.MAX_VALUE }.thenByDescending { it.addedAt })
        val legacy = items.filter { it.order == null }.sortedByDescending { it.addedAt }
        return ordered + legacy
    }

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
        // W1: новая закладка встаёт наверх: если в списке уже есть явный порядок — order = min-1,
        // иначе остаётся legacy-записью с addedAt=сейчас (сортируется первой по addedAt desc).
        val minOrder = items.mapNotNull { it.order }.minOrNull()
        items.add(
            BookmarkItem(
                url = url,
                title = title.ifEmpty { url },
                addedAt = System.currentTimeMillis(),
                order = if (minOrder != null) minOrder - 1 else null,
            )
        )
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

    /**
     * W1: меняет название и/или URL закладки; addedAt и order сохраняются, поэтому позиция в списке
     * не меняется. Дубликат нового URL среди других закладок — DUPLICATE_URL (ничего не пишем).
     */
    fun update(oldUrl: String, newTitle: String, newUrl: String): UpdateResult {
        val items = load()
        val index = items.indexOfFirst { it.url == oldUrl }
        if (index < 0)
            return UpdateResult.NOT_FOUND
        if (newUrl != oldUrl && items.any { it.url == newUrl })
            return UpdateResult.DUPLICATE_URL
        items[index] = items[index].copy(title = newTitle, url = newUrl)
        save(items)
        return UpdateResult.UPDATED
    }

    /**
     * W1: сдвигает закладку на одну позицию вверх/вниз в текущем отображаемом порядке и
     * фиксирует порядок всего списка (order = 0..n-1). false — если закладки нет или она на краю.
     */
    fun move(url: String, up: Boolean): Boolean {
        val list = all().toMutableList()
        val index = list.indexOfFirst { it.url == url }
        if (index < 0)
            return false
        val other = if (up) index - 1 else index + 1
        if (other !in list.indices)
            return false
        val moved = list[index]
        list[index] = list[other]
        list[other] = moved
        replaceAll(list.mapIndexed { position, bookmark -> bookmark.copy(order = position.toLong()) })
        return true
    }

    private companion object {
        const val KEY = "items"
    }
}
