/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import java.security.SecureRandom
import java.util.Random

/**
 * PW-145 (M3): генератор паролей «как в Chrome» — только Kotlin/SecureRandom, без Android API.
 *
 * Пароль состоит из [DEFAULT_LENGTH] символов (18, в диапазоне ТЗ 16–20) и обязательно содержит
 * хотя бы по одному символу каждого класса: заглавные латинские буквы, строчные, цифры, символы.
 * Похожие символы `0/O/o` и `1/l/I` исключены из всех алфавитов (см. [LOOKALIKES]).
 *
 * Длина настраивается в [MIN_LENGTH]..[MAX_LENGTH] (по умолчанию [DEFAULT_LENGTH]); UI вызывает
 * [generatePassword] без аргументов. Алфавит символов подобран так, чтобы не ломать формы, JSON и
 * URL: без кавычек, обратного слеша, пробела, угловых скобок и `|` (похож на l/I).
 *
 * Секреты нигде не логируются и не сохраняются: метод только возвращает строку вызывающему.
 */
object PasswordGenerator {
    /** Длина по умолчанию — 18 символов (ТЗ: 16–20, по умолчанию 16–18). */
    const val DEFAULT_LENGTH = 18
    const val MIN_LENGTH = 12
    const val MAX_LENGTH = 64

    /** Заглавные без `I` и `O`. */
    const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"

    /** Строчные без `l` и `o`. */
    const val LOWER = "abcdefghijkmnpqrstuvwxyz"

    /** Цифры без `0` и `1`. */
    const val DIGITS = "23456789"

    /** Символы: без кавычек, `\`, пробела, `<>` и `|`; ни один не совпадает с похожими буквами/цифрами. */
    const val SYMBOLS = "!@#\$%^&*()-_=+[]{};:,.?"

    /** Символы, которые нельзя спутать визуально: `0/O/o`, `1/l/I`. */
    const val LOOKALIKES = "0Oo1lI"

    private const val ALL = UPPER + LOWER + DIGITS + SYMBOLS

    private val secureRandom = SecureRandom()

    /**
     * Сгенерировать пароль длины [length] (по умолчанию [DEFAULT_LENGTH] = 18) с помощью
     * криптостойкого [SecureRandom]. Длина вне [MIN_LENGTH]..[MAX_LENGTH] → [IllegalArgumentException].
     */
    fun generatePassword(length: Int = DEFAULT_LENGTH): String = generatePassword(length, secureRandom)

    /**
     * Тот же алгоритм с переданным источником случайности — для JVM-тестов логики (детерминированный
     * seed/распределение). Продуктовый код вызывает перегрузку без `random` ([SecureRandom]).
     */
    internal fun generatePassword(length: Int, random: Random): String {
        require(length in MIN_LENGTH..MAX_LENGTH) { "length must be in $MIN_LENGTH..$MAX_LENGTH" }
        val chars = ArrayList<Char>(length)
        // По одному обязательному символу из каждого класса → пароль всегда содержит все 4 класса.
        chars.add(UPPER[random.nextInt(UPPER.length)])
        chars.add(LOWER[random.nextInt(LOWER.length)])
        chars.add(DIGITS[random.nextInt(DIGITS.length)])
        chars.add(SYMBOLS[random.nextInt(SYMBOLS.length)])
        while (chars.size < length)
            chars.add(ALL[random.nextInt(ALL.length)])
        // Равномерное перемешивание Фишера–Йетса: обязательные символы не остаются в начале.
        for (i in length - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = chars[i]
            chars[i] = chars[j]
            chars[j] = tmp
        }
        return String(chars.toCharArray())
    }
}
