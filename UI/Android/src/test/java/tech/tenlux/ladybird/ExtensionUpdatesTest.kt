/*
 * Copyright (c) 2026-present, the TenLux developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B2 (lb245): host-тест логики проверки обновлений расширений (без Android/эмулятора). */
class ExtensionUpdatesTest {
    @Test
    fun versionsCompareByNumericParts() {
        assertTrue(ExtensionUpdates.isNewer("1.77.4", "1.77.2"))
        assertFalse(ExtensionUpdates.isNewer("1.77.2", "1.77.4"))
        assertFalse(ExtensionUpdates.isNewer("1.77.4", "1.77.4"))
        assertTrue(ExtensionUpdates.isNewer("1.10", "1.9"))
        assertFalse(ExtensionUpdates.isNewer("1.9", "1.10"))
        assertTrue(ExtensionUpdates.isNewer("2.0", "1.99.99"))
        assertTrue(ExtensionUpdates.isNewer("1.77.4.1", "1.77.4"))
        assertTrue(ExtensionUpdates.isNewer("1.77.4b", "1.77.4"))
        assertEquals(0, ExtensionUpdates.compareVersions("1.77.4", "1.77.4"))
    }

    @Test
    fun sameOrOlderAmoVersionIsNotAnUpdate() {
        // Ответ AMO содержит актуальную версию; обновлением считается только строго более новая.
        val latest = "1.77.4"
        assertFalse(ExtensionUpdates.isNewer(latest, "1.77.4"))
        assertFalse(ExtensionUpdates.isNewer(latest, "1.77.4b"))
        assertFalse(ExtensionUpdates.isNewer(latest, "1.77.6"))
        assertTrue(ExtensionUpdates.isNewer(latest, "1.77.2"))
        assertTrue(ExtensionUpdates.isNewer(latest, "1.76.6"))
    }

    @Test
    fun amoUrlEncodesTheGuid() {
        assertEquals(
            "https://addons.mozilla.org/api/v5/addons/addon/uBlock0%40raymondhill.net/",
            ExtensionUpdates.amoUrl("uBlock0@raymondhill.net"),
        )
        assertTrue(ExtensionUpdates.amoUrl("a@b").startsWith("https://addons.mozilla.org/api/v5/addons/addon/"))
        assertTrue(ExtensionUpdates.amoUrl("a@b").endsWith("/"))
    }
}
