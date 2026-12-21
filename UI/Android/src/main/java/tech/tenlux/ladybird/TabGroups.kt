/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

/**
 * B9b: закреплённые вкладки и группы вкладок.
 *
 * Чистая логика без Android-зависимостей — её гоняет host-тест `TabGroupsTest`.
 * Модель минимальная: группа — это просто имя в `TabState.group` (null — без группы),
 * отдельного реестра групп нет: группа существует, пока в ней есть хотя бы одна вкладка.
 * Закрепление (`TabState.isPinned`) независимо от группы: закреплённая вкладка показывается
 * в секции «Закреплённые» и возвращается в свою группу после открепления.
 *
 * Порядок показа (он же канонический порядок `tabs` в LadybirdActivity):
 *   1) закреплённые обычные вкладки — в порядке tabs;
 *   2) группы обычных незакреплённых вкладок — в порядке первого появления группы в tabs;
 *   3) остальные (без группы, включая приватные) — в порядке tabs.
 * Приватные вкладки в группы и закрепление не попадают никогда: даже если в модели у них
 * окажутся group/isPinned, [arrange] отправит их в «остальные».
 */
object TabGroups {
    /** Максимальная длина названия группы (символов, после схлопывания пробелов). */
    const val MAX_NAME_LENGTH = 40

    /** Вкладка для раскладки: только поля модели, без ссылки на WebView. */
    data class Tab(
        /** Индекс вкладки в tabs на момент вызова. */
        val index: Int,
        val group: String? = null,
        val pinned: Boolean = false,
        val isPrivate: Boolean = false,
    )

    enum class Kind { PINNED, GROUP, UNGROUPED }

    /** Строка списка: какая вкладка и в какой секции она показывается. */
    data class Row(val index: Int, val kind: Kind, val group: String? = null)

    /**
     * Название группы из пользовательского ввода: управляющие символы убираются, пробелы
     * схлопываются в один, края обрезаются, длина ограничена [MAX_NAME_LENGTH].
     * null — пустое/пробельное имя (группу с таким названием создать нельзя).
     */
    fun cleanName(raw: String?): String? {
        if (raw == null)
            return null
        val builder = StringBuilder()
        var pendingSpace = false
        for (char in raw) {
            val isSpace = (char.isWhitespace() && !char.isISOControl()) || char == ' ' || char == '\t' || char == '\n' || char == '\r'
            if (isSpace) {
                if (builder.isNotEmpty())
                    pendingSpace = true
                continue
            }
            if (char.code < 0x20 || char.code == 0x7f)
                continue
            if (pendingSpace) {
                builder.append(' ')
                pendingSpace = false
            }
            builder.append(char)
            if (builder.length >= MAX_NAME_LENGTH)
                break
        }
        return builder.toString().trim().ifEmpty { null }
    }

    /** Имена существующих групп в порядке первого появления (только обычные вкладки). */
    fun groupNames(tabs: List<Tab>): List<String> {
        val names = LinkedHashSet<String>()
        for (tab in tabs) {
            if (tab.isPrivate)
                continue
            val name = cleanName(tab.group) ?: continue
            names.add(name)
        }
        return names.toList()
    }

    /**
     * Раскладка вкладок по секциям: закреплённые → группы → остальные.
     * Возвращает все вкладки ровно по одному разу; [Row.group] заполнен только для Kind.GROUP.
     */
    fun arrange(tabs: List<Tab>): List<Row> {
        val rows = ArrayList<Row>(tabs.size)
        // 1) Закреплённые обычные вкладки.
        for (tab in tabs) {
            if (!tab.isPrivate && tab.pinned)
                rows.add(Row(tab.index, Kind.PINNED))
        }
        // 2) Группы обычных незакреплённых вкладок — в порядке первого появления группы.
        val names = LinkedHashSet<String>()
        for (tab in tabs) {
            if (tab.isPrivate || tab.pinned)
                continue
            val name = cleanName(tab.group) ?: continue
            names.add(name)
        }
        for (name in names) {
            for (tab in tabs) {
                if (tab.isPrivate || tab.pinned)
                    continue
                if (cleanName(tab.group) == name)
                    rows.add(Row(tab.index, Kind.GROUP, name))
            }
        }
        // 3) Остальные: без группы, плюс все приватные — в исходном относительном порядке.
        for (tab in tabs) {
            if (tab.isPrivate || (!tab.pinned && cleanName(tab.group) == null))
                rows.add(Row(tab.index, Kind.UNGROUPED))
        }
        return rows
    }

    /** Соседние строки в одной секции: только внутри неё имеет смысл «влево/вправо». */
    fun sameSection(a: Row, b: Row): Boolean = a.kind == b.kind && a.group == b.group
}
