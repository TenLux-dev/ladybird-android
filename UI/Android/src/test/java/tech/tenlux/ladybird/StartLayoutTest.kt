/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.6: host-тесты модели/валидации layout стартовой (без Android). */
class StartLayoutTest {
    private fun json(vararg pages: Pair<Int, String>): String {
        val arr = JSONArray()
        for ((id, items) in pages) arr.put(JSONObject().put("id", id).put("items", JSONArray(if (items.isBlank()) "[]" else items)))
        return JSONObject().put("version", 1).put("initialPage", 1).put("pages", arr).toString()
    }

    private fun item(id: String, type: String, span: String, order: Int = 0, params: String = "{}"): String =
        JSONObject().put("id", id).put("type", type).put("span", span).put("order", order).put("params", JSONObject(params)).toString()

    @Test
    fun defaultLayoutHasThreePagesSearchInCenter() {
        val layout = StartLayout.default()
        assertEquals(3, layout.pages.size)
        assertEquals(listOf(0, 1, 2), layout.pages.map { it.id })
        val search = layout.pages[1].items.first()
        assertEquals("search", search.type)
        assertEquals("2x1", search.span)
        assertTrue(layout.pages.sumOf { it.items.size } <= StartLayout.MAX_ITEMS)
        // поиск ровно один
        assertEquals(1, layout.pages.sumOf { p -> p.items.count { it.type == "search" } })
        // все 4 типа MVP-1 присутствуют в дефолте
        val types = layout.pages.flatMap { p -> p.items.map { it.type } }.toSet()
        assertEquals(setOf("search", "top_sites", "clock", "note"), types)
    }

    @Test
    fun roundTripPreservesItemsSpansAndNoteText() {
        val raw = json(
            0 to "[" + item("note-1", "note", "2x2", 0, "{\"text\":\"купить хлеб\"}") + "]",
            1 to "[" + item("search", "search", "2x1", 0) + "," + item("clock", "clock", "1x1", 1) + "]",
            2 to "[" + item("top_sites", "top_sites", "2x1", 0) + "]",
        )
        val first = StartLayout.parse(raw)
        val again = StartLayout.parse(first.toJson().toString())
        assertEquals(first.toJson().toString(), again.toJson().toString())
        val note = again.pages[0].items.single()
        assertEquals("note", note.type)
        assertEquals("2x2", note.span)
        assertEquals("купить хлеб", note.params.optString("text"))
        assertEquals("clock", again.pages[1].items[1].type)
        assertEquals("1x1", again.pages[1].items[1].span)
    }

    @Test
    fun missingSearchIsInsertedFirstOnCenter() {
        val layout = StartLayout.parse(json(0 to "", 1 to "[" + item("clock", "clock", "1x1") + "]", 2 to ""))
        val search = layout.pages[1].items.first()
        assertEquals("search", search.type)
        assertEquals("2x1", search.span)
        assertEquals(1, layout.pages.sumOf { p -> p.items.count { it.type == "search" } })
        assertEquals("clock", layout.pages[1].items[1].type)
    }

    @Test
    fun searchStaysWhereItWasPut() {
        // Поиск можно переместить на левую/правую страницу и вниз — валидация не тащит его на центр.
        val layout = StartLayout.parse(json(
            0 to "[" + item("clock", "clock", "1x1") + "," + item("search", "search", "2x1", 1) + "]",
            1 to "[" + item("top_sites", "top_sites", "2x1") + "]",
            2 to "",
        ))
        assertEquals(listOf("clock", "search"), layout.pages[0].items.map { it.type })
        assertEquals(1, layout.pages.sumOf { p -> p.items.count { it.type == "search" } })
        assertTrue(layout.pages[1].items.none { it.type == "search" })
    }

    @Test
    fun duplicateSearchIsDropped() {
        val layout = StartLayout.parse(json(
            0 to "[" + item("search", "search", "2x1") + "]",
            1 to "[" + item("search", "search", "2x1") + "]",
            2 to "",
        ))
        assertEquals(1, layout.pages.sumOf { p -> p.items.count { it.type == "search" } })
        // первый по порядку страниц остаётся (левая)
        assertEquals("search", layout.pages[0].items.single().type)
    }

    @Test
    fun unknownTypeIsSkippedAndBadSpanFallsBack() {
        val layout = StartLayout.parse(json(
            0 to "",
            1 to "[" + item("search", "search", "2x1") + "," + item("weather", "weather", "2x1") + "," + item("clock", "clock", "3x3") + "]",
            2 to "",
        ))
        val types = layout.pages[1].items.map { it.type }
        assertEquals(listOf("search", "clock"), types)
        assertEquals("1x1", layout.pages[1].items[1].span) // дефолт для clock
    }

    @Test
    fun limitsAreAppliedPerPageAndTotal() {
        val many = (0 until 12).joinToString(",") { item("clock-$it", "clock", "1x1", it) }
        val raw = json(
            0 to "[" + item("search", "search", "2x1", 0) + "," + many + "]",
            1 to "[" + (0 until 10).joinToString(",") { item("note-$it", "note", "2x1", it) } + "]",
            2 to "[" + (0 until 10).joinToString(",") { item("clock-z$it", "clock", "1x1", it) } + "]",
        )
        val layout = StartLayout.parse(raw)
        assertTrue(layout.pages.all { it.items.size <= StartLayout.MAX_PER_PAGE })
        assertTrue(layout.pages.sumOf { it.items.size } <= StartLayout.MAX_ITEMS)
        assertEquals(1, layout.pages.sumOf { p -> p.items.count { it.type == "search" } })
        // порядок = 0..n-1 в пределах страницы
        for (page in layout.pages) assertEquals(page.items.indices.toList(), page.items.map { it.order })
    }

    @Test
    fun brokenJsonFallsBackToDefault() {
        val layout = StartLayout.parse("{not a json")
        assertEquals(StartLayout.default().toJson().toString(), layout.toJson().toString())
        assertEquals(StartLayout.default().toJson().toString(), StartLayout.parse("").toJson().toString())
        assertEquals(StartLayout.default().toJson().toString(), StartLayout.parse(null).toJson().toString())
        assertEquals(StartLayout.default().toJson().toString(), StartLayout.parse("{\"version\":1}").toJson().toString())
    }

    @Test
    fun duplicateAndBlankIdsAreMadeUnique() {
        val layout = StartLayout.parse(json(
            0 to "",
            1 to "[" + item("search", "search", "2x1") + "," + item("clock", "clock", "1x1") + "," + item("clock", "clock", "1x1") + "," + item("", "note", "2x1") + "]",
            2 to "",
        ))
        val ids = layout.pages.flatMap { it.items.map { it.id } }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.none { it.isBlank() })
    }

    @Test
    fun storedOrderDefinesSequenceNotArrayOrder() {
        val layout = StartLayout.parse(json(
            0 to "",
            1 to "[" + item("clock", "clock", "1x1", 2) + "," + item("search", "search", "2x1", 0) + "," + item("top_sites", "top_sites", "2x1", 1) + "]",
            2 to "",
        ))
        assertEquals(listOf("search", "top_sites", "clock"), layout.pages[1].items.map { it.type })
        assertEquals(listOf(0, 1, 2), layout.pages[1].items.map { it.order })
    }

    @Test
    fun normalizeKeepsSearchAndSanitizesEdits() {
        val pages = listOf(
            StartPage(0, listOf(StartItem("note-1", "note", "2x2", 0))),
            StartPage(1, listOf(StartItem("clock", "clock", "1x1", 0), StartItem("bogus", "radio", "2x1", 1))),
            StartPage(2, listOf(StartItem("top_sites", "top_sites", "2x1", 0))),
        )
        val out = StartLayout.normalize(pages)
        assertEquals(3, out.pages.size)
        assertEquals(1, out.pages.sumOf { p -> p.items.count { it.type == "search" } })
        assertEquals("search", out.pages[1].items.first().type) // поиска не было → первым на центр
        assertTrue(out.pages.flatMap { it.items }.none { it.type == "radio" })
        assertFalse(out.pages[1].items.any { it.id == "bogus" })
    }
}
