/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B9a: host-тест чистой логики поиска по вкладкам (без Android/эмулятора). */
class TabSearchTest {
    private fun entry(index: Int, title: String, url: String, private: Boolean = false) =
        TabSearch.Entry(index, title, url, private)

    private val tabs = listOf(
        entry(0, "Ozon — интернет-магазин", "https://www.ozon.ru/cart"),
        entry(1, "GitHub", "https://github.com/user/repo"),
        entry(2, "Новости", "https://example.org/news"),
        entry(3, "Секрет", "https://private.example/ozon", private = true),
        entry(4, "Новая вкладка", ""),
    )

    @Test
    fun emptyQueryReturnsAllTabsIncludingPrivate() {
        // Пустой запрос — привычная шторка вкладок целиком: приватные вкладки остаются доступны.
        assertEquals(listOf(0, 1, 2, 3, 4), TabSearch.filter(tabs, "").map { it.index })
        assertEquals(listOf(0, 1, 2, 3, 4), TabSearch.filter(tabs, "   ").map { it.index })
    }

    @Test
    fun matchesTitleCaseInsensitive() {
        assertEquals(listOf(0), TabSearch.filter(tabs, "OZON").map { it.index })
        assertEquals(listOf(0), TabSearch.filter(tabs, "интернет").map { it.index })
        assertEquals(listOf(1), TabSearch.filter(tabs, "github").map { it.index })
        assertEquals(listOf(1), TabSearch.filter(tabs, "GiThUb").map { it.index })
    }

    @Test
    fun matchesUrlSubstring() {
        assertEquals(listOf(1), TabSearch.filter(tabs, "github.com/user/repo").map { it.index })
        assertEquals(listOf(1), TabSearch.filter(tabs, "github.com/USER").map { it.index })
        assertEquals(listOf(2), TabSearch.filter(tabs, "example.org/news").map { it.index })
        assertEquals(listOf(0), TabSearch.filter(tabs, "ozon.ru").map { it.index })
        assertEquals(listOf(0), TabSearch.filter(tabs, "HTTPS://WWW.OZON").map { it.index })
    }

    @Test
    fun privateTabsNeverMatch() {
        // «ozon» есть и в названии обычной вкладки 0, и в адресе приватной 3 — приватная не попадает.
        assertEquals(listOf(0), TabSearch.filter(tabs, "ozon").map { it.index })
        // «private.example» и «Секрет» есть только у приватной вкладки — результатов нет.
        assertTrue(TabSearch.filter(tabs, "private.example").isEmpty())
        assertTrue(TabSearch.filter(tabs, "Секрет").isEmpty())
        assertFalse(TabSearch.matches(tabs[3], "ozon"))
        assertFalse(TabSearch.matches(tabs[3], "Секрет"))
    }

    @Test
    fun noMatchesReturnsEmpty() {
        assertTrue(TabSearch.filter(tabs, "no-such-tab").isEmpty())
        assertTrue(TabSearch.filter(tabs, "github.ru").isEmpty())
    }

    @Test
    fun queryIsTrimmed() {
        assertEquals(listOf(1), TabSearch.filter(tabs, "  github  ").map { it.index })
        assertEquals(listOf(0), TabSearch.filter(tabs, "\tozon\n").map { it.index })
    }

    @Test
    fun matchesEitherTitleOrUrlAndKeepsOriginalOrder() {
        assertEquals(listOf(2), TabSearch.filter(tabs, "example").map { it.index })
        // «нов» — и в названии «Новости», и в «Новая вкладка»; порядок исходный.
        assertEquals(listOf(2, 4), TabSearch.filter(tabs, "нов").map { it.index })
        // «http» есть в адресе каждой обычной вкладки, кроме стартовой; приватная отброшена.
        assertEquals(listOf(0, 1, 2), TabSearch.filter(tabs, "http").map { it.index })
    }

    @Test
    fun discardedLazyTabsMatchByStoredTitleAndUrl() {
        // У выгруженной вкладки нет WebView: поиск работает только с Entry (последние известные данные).
        val lazy = listOf(
            entry(0, "Статья про Android", "https://habr.com/ru/articles/123/"),
            entry(1, "Фото", "https://photos.example/gallery"),
        )
        assertEquals(listOf(0), TabSearch.filter(lazy, "habr.com").map { it.index })
        assertEquals(listOf(0), TabSearch.filter(lazy, "android").map { it.index })
        assertEquals(listOf(1), TabSearch.filter(lazy, "photos.example").map { it.index })
        assertTrue(TabSearch.filter(lazy, "ozon").isEmpty())
    }

    @Test
    fun matchAndFilterAgree() {
        for (tab in tabs) {
            assertEquals("ozon", TabSearch.matches(tab, "ozon"), TabSearch.filter(tabs, "ozon").contains(tab))
        }
    }
}
