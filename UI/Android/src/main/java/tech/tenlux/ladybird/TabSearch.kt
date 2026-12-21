/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

/**
 * B9a: поиск по вкладкам в шторке вкладок.
 *
 * Чистая логика без Android-зависимостей — её гоняет host-тест `TabSearchTest`.
 * Правила (решение владельца по B9):
 *  - ищем только среди обычных (не приватных) вкладок: приватные в поиске не участвуют;
 *  - совпадение — подстрока в последнем известном названии ИЛИ адресе, без учёта регистра;
 *  - выгруженные/ленивые вкладки ищутся по сохранённым названию и адресу, их WebView не
 *    поднимается (поиск вообще не трогает WebView и не ходит в сеть);
 *  - пустой запрос — полный исходный список, как до B9a (включая приватные вкладки).
 */
object TabSearch {
    /** Вкладка для поиска: только последние известные данные, без ссылки на WebView. */
    data class Entry(
        /** Индекс вкладки в tabs на момент открытия шторки. */
        val index: Int,
        /** Последнее известное название (то же, что строка вкладки в шторке). */
        val title: String,
        /** Текущий/последний известный адрес (lastCommittedUrl модели вкладки). */
        val url: String,
        val isPrivate: Boolean,
    )

    /** Запрос без пробелов по краям: случайные пробелы не мешают, регистр не важен. */
    fun normalize(query: String): String = query.trim()

    /**
     * Подходит ли вкладка под непустой запрос. Приватные не подходят никогда.
     * Для обычной вкладки совпадение ищется в названии или адресе (подстрока, без учёта регистра).
     */
    fun matches(entry: Entry, query: String): Boolean {
        if (entry.isPrivate)
            return false
        val needle = normalize(query)
        if (needle.isEmpty())
            return false
        return entry.title.contains(needle, ignoreCase = true) || entry.url.contains(needle, ignoreCase = true)
    }

    /**
     * Строки для показа: пустой (или из одних пробелов) запрос — все вкладки в исходном порядке;
     * непустой — только обычные вкладки, совпавшие по названию или адресу, в исходном порядке.
     */
    fun filter(entries: List<Entry>, query: String): List<Entry> {
        if (normalize(query).isEmpty())
            return entries
        return entries.filter { matches(it, query) }
    }
}
