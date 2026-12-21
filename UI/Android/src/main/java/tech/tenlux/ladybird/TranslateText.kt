/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

/**
 * B7: pure text helpers for the on-device page translator (ML Kit, ru<->en).
 *
 * No Android/ML Kit imports live here on purpose: direction detection, selection trimming
 * and chunking are covered by fast host JUnit tests ([TranslateTextTest]).
 */
object TranslateText {
    const val LANG_RU = "ru"
    const val LANG_EN = "en"

    /**
     * ML Kit on-device translate is happy with a few thousand characters per call; longer
     * selections are split on natural boundaries instead of being sent as one huge string.
     */
    const val MAX_CHUNK_CHARS = 3000

    /** Selection-first MVP: very long selections are trimmed to keep latency and memory sane. */
    const val MAX_SELECTION_CHARS = 12000

    /** Translation direction: source language -> target language. */
    data class Direction(val source: String, val target: String) {
        val swapped: Direction get() = Direction(target, source)
    }

    /** Result of normalising a raw selection: the text to send and whether it was cut. */
    data class Prepared(val text: String, val truncated: Boolean)

    private val LANGS = listOf(LANG_RU, LANG_EN)

    fun other(lang: String): String = if (lang == LANG_RU) LANG_EN else LANG_RU

    fun isSupported(lang: String): Boolean = lang in LANGS

    fun direction(source: String, target: String): Direction {
        require(isSupported(source) && isSupported(target) && source != target) {
            "unsupported translation direction: $source -> $target"
        }
        return Direction(source, target)
    }

    private fun isCyrillicLetter(c: Char): Boolean = c in '\u0400'..'\u04FF'

    private fun isLatinLetter(c: Char): Boolean =
        (c in 'A'..'Z') || (c in 'a'..'z') || (c in '\u00C0'..'\u024F')

    /**
     * Counts Cyrillic vs Latin letters. Digits, punctuation, whitespace and other scripts
     * (CJK etc.) do not vote: ru/en is all the MVP translates.
     */
    fun scriptCounts(text: String): Pair<Int, Int> {
        var cyrillic = 0
        var latin = 0
        for (c in text) {
            if (isCyrillicLetter(c)) cyrillic++ else if (isLatinLetter(c)) latin++
        }
        return cyrillic to latin
    }

    /**
     * Best-effort source language: "ru" when Cyrillic letters dominate, "en" otherwise.
     * Returns null when the text has no Cyrillic/Latin letters at all (numbers, emoji, CJK).
     */
    fun detectSource(text: String): String? {
        val (cyrillic, latin) = scriptCounts(text)
        if (cyrillic == 0 && latin == 0) return null
        return if (cyrillic > latin) LANG_RU else LANG_EN
    }

    /**
     * Picks the direction for [text]. [preferredSource] forces a source language (used when
     * the user flips the direction chip); otherwise the script decides. Text with no letters
     * defaults to English -> Russian (the UI is Russian-first).
     */
    fun pickDirection(text: String, preferredSource: String? = null): Direction {
        val source = preferredSource?.takeIf { isSupported(it) } ?: detectSource(text) ?: LANG_EN
        return direction(source, other(source))
    }

    /**
     * Normalises a raw selection: unifies line endings, trims, and caps the length at a word
     * boundary. [Prepared.truncated] tells the UI to show a short "text was shortened" note.
     */
    fun prepare(raw: String, maxChars: Int = MAX_SELECTION_CHARS): Prepared {
        require(maxChars > 0) { "maxChars must be positive" }
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.length <= maxChars) return Prepared(normalized, false)
        var cut = maxChars
        val space = normalized.lastIndexOf(' ', maxChars)
        if (space > maxChars - 200) cut = space
        return Prepared(normalized.substring(0, cut).trimEnd(), true)
    }

    /**
     * Splits [text] into pieces of at most [maxChars] characters, preferring paragraph,
     * line, sentence, clause and word boundaries (in that order). Pieces are trimmed;
     * no attempt is made to keep the original whitespace between pieces.
     */
    fun chunk(text: String, maxChars: Int = MAX_CHUNK_CHARS): List<String> {
        require(maxChars >= 32) { "maxChars too small" }
        if (text.isEmpty()) return emptyList()
        if (text.length <= maxChars) return listOf(text)
        val pieces = ArrayList<String>()
        var rest = text
        val separators = arrayOf("\n\n", "\n", ". ", "! ", "? ", "; ", ", ", " ")
        while (rest.length > maxChars) {
            var cut = -1
            for (separator in separators) {
                val at = rest.lastIndexOf(separator, maxChars - separator.length)
                if (at >= maxChars / 2) {
                    cut = at + separator.length
                    break
                }
            }
            if (cut <= 0) cut = maxChars
            // Never split a surrogate pair.
            if (cut < rest.length && cut > 0 && Character.isHighSurrogate(rest[cut - 1])) cut -= 1
            val piece = rest.substring(0, cut).trim()
            if (piece.isNotEmpty()) pieces.add(piece)
            rest = rest.substring(cut).trimStart()
        }
        if (rest.isNotEmpty()) pieces.add(rest)
        return pieces
    }

    /** Joins translated pieces back into one readable block. */
    fun joinTranslated(pieces: List<String>): String =
        pieces.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /** "RU → EN" style label for the direction chip. */
    fun directionLabel(direction: Direction): String =
        "${direction.source.uppercase()} → ${direction.target.uppercase()}"
}
