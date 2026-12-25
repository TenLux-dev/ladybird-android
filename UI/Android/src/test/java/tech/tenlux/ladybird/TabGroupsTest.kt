/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B9b: host-тест чистой логики закреплённых вкладок и групп (без Android/эмулятора). */
class TabGroupsTest {
    private fun tab(index: Int, group: String? = null, pinned: Boolean = false, private: Boolean = false) =
        TabGroups.Tab(index, group, pinned, private)

    // ------------------------------------------------------------------
    // cleanName
    // ------------------------------------------------------------------

    @Test
    fun cleanNameTrimsAndCollapsesWhitespace() {
        assertEquals("Work", TabGroups.cleanName("  Work  "))
        assertEquals("My work tabs", TabGroups.cleanName("My\t\n  work   tabs"))
        assertEquals("Работа", TabGroups.cleanName(" Работа "))
        assertEquals("ab", TabGroups.cleanName("a\u0000b")) // управляющий символ выброшен без пробела
    }

    @Test
    fun cleanNameRejectsEmptyAndBlank() {
        assertNull(TabGroups.cleanName(null))
        assertNull(TabGroups.cleanName(""))
        assertNull(TabGroups.cleanName("   \t\n "))
        assertNull(TabGroups.cleanName("\u0001\u0002"))
    }

    @Test
    fun cleanNameCapsLength() {
        val long = "x".repeat(120)
        assertEquals(TabGroups.MAX_NAME_LENGTH, TabGroups.cleanName(long)!!.length)
        assertEquals("a".repeat(39) + "b", TabGroups.cleanName("a".repeat(39) + "b".repeat(40)))
        // Пробел на границе обрезки не остаётся висеть в конце.
        assertEquals("a".repeat(TabGroups.MAX_NAME_LENGTH), TabGroups.cleanName("a".repeat(40) + " b"))
    }

    // ------------------------------------------------------------------
    // arrange: без групп и закреплений — как раньше
    // ------------------------------------------------------------------

    @Test
    fun plainTabsKeepOrder() {
        val rows = TabGroups.arrange(listOf(tab(0), tab(1), tab(2)))
        assertEquals(listOf(0, 1, 2), rows.map { it.index })
        assertTrue(rows.all { it.kind == TabGroups.Kind.UNGROUPED })
        assertTrue(rows.all { it.group == null })
    }

    @Test
    fun emptyListGivesEmptyRows() {
        assertTrue(TabGroups.arrange(emptyList()).isEmpty())
    }

    // ------------------------------------------------------------------
    // arrange: закреплённые первыми
    // ------------------------------------------------------------------

    @Test
    fun pinnedTabsGoFirstInOriginalOrder() {
        // tabs: [A, B(pinned), C, D(pinned)] → D и B наверху, но в порядке tabs: B, D.
        val rows = TabGroups.arrange(listOf(tab(0), tab(1, pinned = true), tab(2), tab(3, pinned = true)))
        assertEquals(listOf(1, 3, 0, 2), rows.map { it.index })
        assertEquals(listOf(TabGroups.Kind.PINNED, TabGroups.Kind.PINNED, TabGroups.Kind.UNGROUPED, TabGroups.Kind.UNGROUPED), rows.map { it.kind })
    }

    @Test
    fun pinnedTabInGroupShowsOnlyInPinnedSection() {
        // Закреплённая вкладка группы показывается в «Закреплённых»; группа — в своей секции.
        val tabs = listOf(tab(0, group = "Work", pinned = true), tab(1, group = "Work"), tab(2))
        val rows = TabGroups.arrange(tabs)
        assertEquals(listOf(0, 1, 2), rows.map { it.index })
        assertEquals(TabGroups.Kind.PINNED, rows[0].kind)
        assertEquals(TabGroups.Kind.GROUP, rows[1].kind)
        assertEquals("Work", rows[1].group)
        // Группа только из закреплённых вкладок не даёт пустой секции.
        val onlyPinned = TabGroups.arrange(listOf(tab(0, group = "Solo", pinned = true), tab(1)))
        assertEquals(listOf(0, 1), onlyPinned.map { it.index })
        assertTrue(onlyPinned.none { it.kind == TabGroups.Kind.GROUP })
    }

    // ------------------------------------------------------------------
    // arrange: группы
    // ------------------------------------------------------------------

    @Test
    fun groupsFollowFirstAppearanceAndMembersKeepOrder() {
        // tabs: [U0, W1, R2, W3, U4] → Work[1,3], Reading[2], Other[0,4].
        val rows = TabGroups.arrange(
            listOf(tab(0), tab(1, group = "Work"), tab(2, group = "Reading"), tab(3, group = "Work"), tab(4)),
        )
        assertEquals(listOf(1, 3, 2, 0, 4), rows.map { it.index })
        assertEquals(
            listOf(TabGroups.Kind.GROUP, TabGroups.Kind.GROUP, TabGroups.Kind.GROUP, TabGroups.Kind.UNGROUPED, TabGroups.Kind.UNGROUPED),
            rows.map { it.kind },
        )
        assertEquals(listOf("Work", "Work", "Reading", null, null), rows.map { it.group })
    }

    @Test
    fun pinnedAndGroupsAndUngroupedAllTogether() {
        val tabs = listOf(
            tab(0),                              // ungrouped
            tab(1, group = "Work"),              // Work
            tab(2, group = "Read", pinned = true), // pinned (also Read)
            tab(3, group = "Work", pinned = true), // pinned (also Work)
            tab(4, group = "Read"),              // Read
            tab(5, group = "Work"),              // Work
            tab(6),                              // ungrouped
        )
        val rows = TabGroups.arrange(tabs)
        // pinned: 2, 3 (порядок tabs); Work: 1, 5; Read: 4; ungrouped: 0, 6.
        assertEquals(listOf(2, 3, 1, 5, 4, 0, 6), rows.map { it.index })
        assertEquals(
            listOf("PINNED", "PINNED", "GROUP", "GROUP", "GROUP", "UNGROUPED", "UNGROUPED"),
            rows.map { it.kind.name },
        )
        assertEquals(listOf(null, null, "Work", "Work", "Read", null, null), rows.map { it.group })
    }

    @Test
    fun everyTabAppearsExactlyOnceForMixedModel() {
        val tabs = listOf(
            tab(0, group = "B"),
            tab(1, group = "A", pinned = true),
            tab(2, pinned = true, private = true), // приватная с pinned — не закрепляется
            tab(3, group = "A"),
            tab(4, private = true),
            tab(5, group = " A "), // имя с пробелами = та же группа A
            tab(6),
            tab(7, group = "B", pinned = true),
        )
        val rows = TabGroups.arrange(tabs)
        assertEquals(tabs.indices.toList(), rows.map { it.index }.sorted())
        assertEquals(tabs.size, rows.size)
        assertEquals(rows.map { it.index }.distinct().size, rows.size)
    }

    // ------------------------------------------------------------------
    // arrange: приватные вкладки
    // ------------------------------------------------------------------

    @Test
    fun privateTabsStayUngroupedAndUnpinned() {
        // Даже если в модели у приватной вкладки окажутся group/pinned — она в «остальных».
        val tabs = listOf(
            tab(0, group = "Work", pinned = true, private = true),
            tab(1, group = "Work"),
            tab(2, pinned = true),
            tab(3, private = true),
        )
        val rows = TabGroups.arrange(tabs)
        assertEquals(listOf(2, 1, 0, 3), rows.map { it.index })
        assertEquals(TabGroups.Kind.PINNED, rows[0].kind)
        assertEquals(TabGroups.Kind.GROUP, rows[1].kind)
        assertEquals(TabGroups.Kind.UNGROUPED, rows[2].kind)
        assertEquals(TabGroups.Kind.UNGROUPED, rows[3].kind)
        assertTrue(rows.none { it.kind != TabGroups.Kind.UNGROUPED && (it.index == 0 || it.index == 3) })
    }

    @Test
    fun ungroupedIncludingPrivateKeepRelativeOrder() {
        // Без групп и закреплений приватная вкладка не переезжает: порядок ровно как в tabs.
        val rows = TabGroups.arrange(listOf(tab(0), tab(1, private = true), tab(2)))
        assertEquals(listOf(0, 1, 2), rows.map { it.index })
        // С группами приватная остаётся в «остальных» после обычных незакреплённых/без группы.
        val grouped = TabGroups.arrange(listOf(tab(0), tab(1, private = true), tab(2, group = "G"), tab(3)))
        assertEquals(listOf(2, 0, 1, 3), grouped.map { it.index })
        assertEquals(listOf(TabGroups.Kind.GROUP, TabGroups.Kind.UNGROUPED, TabGroups.Kind.UNGROUPED, TabGroups.Kind.UNGROUPED), grouped.map { it.kind })
    }

    // ------------------------------------------------------------------
    // groupNames: подсказки для выбора группы
    // ------------------------------------------------------------------

    @Test
    fun groupNamesAreDistinctInFirstAppearanceOrderAndSkipPrivate() {
        val tabs = listOf(
            tab(0, private = true, group = "Secret"),
            tab(1, group = "Work"),
            tab(2, group = "Read"),
            tab(3, group = "Work", pinned = true), // закреплённая вкладка тоже держит группу
            tab(4, group = "  "), // пустое имя — не группа
            tab(5, private = true, group = "Work"),
        )
        assertEquals(listOf("Work", "Read"), TabGroups.groupNames(tabs))
        assertTrue(TabGroups.groupNames(emptyList()).isEmpty())
    }

    // ------------------------------------------------------------------
    // sameSection: «влево/вправо» только внутри секции
    // ------------------------------------------------------------------

    @Test
    fun sameSectionOnlyWithinSameKindAndGroup() {
        val rows = TabGroups.arrange(
            listOf(
                tab(0, pinned = true),
                tab(1, pinned = true),
                tab(2, group = "A"),
                tab(3, group = "A"),
                tab(4, group = "B"),
                tab(5),
            ),
        )
        // [0 pinned, 1 pinned, 2 A, 3 A, 4 B, 5 ungrouped]
        assertEquals(listOf(0, 1, 2, 3, 4, 5), rows.map { it.index })
        assertTrue(TabGroups.sameSection(rows[0], rows[1]))
        assertFalse(TabGroups.sameSection(rows[1], rows[2])) // pinned → group
        assertTrue(TabGroups.sameSection(rows[2], rows[3]))
        assertFalse(TabGroups.sameSection(rows[3], rows[4])) // A → B
        assertFalse(TabGroups.sameSection(rows[4], rows[5])) // group → ungrouped
    }

    // ------------------------------------------------------------------
    // Канонический порядок: после сортировки по arrange раскладка стабильна
    // ------------------------------------------------------------------

    @Test
    fun canonicalOrderIsIdempotent() {
        val original = listOf(
            tab(0, group = "B"),
            tab(1, group = "A", pinned = true),
            tab(2, group = "A"),
            tab(3, private = true),
            tab(4, pinned = true),
            tab(5, group = "B"),
            tab(6),
        )
        val ordered = TabGroups.arrange(original).map { original[it.index] }
        val again = TabGroups.arrange(ordered.mapIndexed { i, t -> t.copy(index = i) })
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), again.map { it.index })
        // После канонизации секции идут подряд: pinned → group → ungrouped.
        assertEquals(
            listOf("PINNED", "PINNED", "GROUP", "GROUP", "GROUP", "UNGROUPED", "UNGROUPED"),
            again.map { it.kind.name },
        )
    }
}
