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

/** B7 host unit tests for the pure translator text logic (no Android/ML Kit needed). */
class TranslateTextTest {
    @Test
    fun detectsRussianAndEnglishByScript() {
        assertEquals("ru", TranslateText.detectSource("Привет, мир! Это выделенный текст."))
        assertEquals("en", TranslateText.detectSource("Hello world, this is selected text."))
        assertEquals("ru", TranslateText.detectSource("Limes — браузер для Android: перевод страниц"))
        assertEquals("en", TranslateText.detectSource("Limes — browser for Android"))
    }

    @Test
    fun textWithoutLettersHasNoDetectedLanguage() {
        assertNull(TranslateText.detectSource("12345 … !!! 42%"))
        assertNull(TranslateText.detectSource("   "))
        // CJK does not vote for ru/en: default direction falls back to EN -> RU.
        val direction = TranslateText.pickDirection("こんにちは世界")
        assertEquals("en", direction.source)
        assertEquals("ru", direction.target)
    }

    @Test
    fun pickDirectionFollowsTextAndPreferredSource() {
        assertEquals("ru", TranslateText.pickDirection("Привет").source)
        assertEquals("en", TranslateText.pickDirection("Привет").target)
        assertEquals("en", TranslateText.pickDirection("Hello").source)
        assertEquals("ru", TranslateText.pickDirection("Hello").target)
        // Manual override (direction chip) wins over detection.
        val forced = TranslateText.pickDirection("Hello", preferredSource = "ru")
        assertEquals("ru", forced.source)
        assertEquals("en", forced.target)
        // Invalid override is ignored.
        assertEquals("en", TranslateText.pickDirection("Hello", preferredSource = "de").source)
    }

    @Test
    fun directionSwapAndLabel() {
        val ruEn = TranslateText.direction("ru", "en")
        assertEquals(TranslateText.direction("en", "ru"), ruEn.swapped)
        assertEquals("RU → EN", TranslateText.directionLabel(ruEn))
        assertEquals("EN → RU", TranslateText.directionLabel(ruEn.swapped))
        assertEquals("en", TranslateText.other("ru"))
        assertEquals("ru", TranslateText.other("en"))
    }

    @Test
    fun unsupportedDirectionIsRejected() {
        var thrown = false
        try {
            TranslateText.direction("ru", "de")
        } catch (e: IllegalArgumentException) {
            thrown = true
        }
        assertTrue(thrown)
    }

    @Test
    fun prepareNormalisesLineEndingsAndTrims() {
        val prepared = TranslateText.prepare("  Первая строка\r\nВторая строка\rТретья  \r\n")
        assertFalse(prepared.truncated)
        assertEquals("Первая строка\nВторая строка\nТретья", prepared.text)
    }

    @Test
    fun prepareTrimsLongSelectionAtWordBoundary() {
        val raw = ("слово ".repeat(60)).trim() // 359 chars
        val prepared = TranslateText.prepare(raw, maxChars = 100)
        assertTrue(prepared.truncated)
        assertTrue(prepared.text.length <= 100)
        assertTrue(prepared.text.endsWith("слово"))
        assertFalse(prepared.text.endsWith(" "))
        assertTrue(raw.startsWith(prepared.text))
    }

    @Test
    fun prepareKeepsShortSelectionIntact() {
        val raw = "Hello, world!"
        val prepared = TranslateText.prepare(raw, maxChars = 100)
        assertFalse(prepared.truncated)
        assertEquals(raw, prepared.text)
    }

    @Test
    fun chunkReturnsSinglePieceForShortText() {
        val text = "Короткий текст для перевода."
        assertEquals(listOf(text), TranslateText.chunk(text, maxChars = 500))
        assertTrue(TranslateText.chunk("", maxChars = 500).isEmpty())
    }

    @Test
    fun chunkSplitsLongParagraphIntoBoundedPiecesWithoutLosingWords() {
        val sentence = "This is a sentence that makes the paragraph long enough to need splitting. "
        val text = sentence.repeat(20).trim() // ~1560 chars
        val pieces = TranslateText.chunk(text, maxChars = 300)
        assertTrue(pieces.size >= 5)
        for (piece in pieces) {
            assertTrue("piece too long: ${piece.length}", piece.length <= 300)
            assertTrue(piece.isNotBlank())
        }
        // All words survive, in order, with no duplication at the boundaries.
        assertEquals(text.split(Regex("\\s+")).filter { it.isNotEmpty() }, pieces.joinToString(" ").split(Regex("\\s+")).filter { it.isNotEmpty() })
    }

    @Test
    fun chunkPrefersParagraphBoundaries() {
        val first = "Первый абзац. " + "а ".repeat(80)
        val second = "Второй абзац. " + "б ".repeat(80)
        val text = first.trim() + "\n\n" + second.trim()
        val pieces = TranslateText.chunk(text, maxChars = 220)
        assertEquals(2, pieces.size)
        assertEquals(first.trim(), pieces[0])
        assertEquals(second.trim(), pieces[1])
    }

    @Test
    fun chunkHardSplitsTextWithoutSpaces() {
        val text = "x".repeat(250)
        val pieces = TranslateText.chunk(text, maxChars = 100)
        assertEquals(listOf(100, 100, 50), pieces.map { it.length })
        assertEquals(text, pieces.joinToString(""))
    }

    @Test
    fun joinTranslatedKeepsOrderAndDropsBlankPieces() {
        assertEquals("Привет\nмир", TranslateText.joinTranslated(listOf(" Привет ", "", "мир\n")))
    }
}
