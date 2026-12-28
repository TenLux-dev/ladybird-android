/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.widget.EditText

/**
 * Пасхалка №1 Limes (0.5.10): сценка в hint поля поиска на первом запуске после обновления.
 *
 * Меняется ТОЛЬКО placeholder (hint) — значение полей, фокус, клавиатура и autofill не трогаются.
 * Сценарий: посимвольная печать «Помогите, я запер…» → пауза с мигающим курсором → backspace →
 * обычный hint. Reduced motion (аниматоры выключены) — статичный текст без печати/backspace.
 *
 * Владелец — LadybirdActivity: start()/cancel() зовутся с главного потока; cancel() немедленно
 * возвращает обычный hint и снимает таймеры (фокус/ввод/onPause/hideStartPage).
 */
class PlaceholderEgg(
    private val fields: List<EditText>,
    private val ordinaryHint: CharSequence,
    private val eggText: CharSequence,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0
    private var running = false
    private var step: Runnable? = null

    val isRunning: Boolean get() = running

    /** Запускает сценку, если все поля пусты, видны и ни одно не в фокусе. true — запущена. */
    fun start(): Boolean {
        if (running) return true
        if (fields.isEmpty()) return false
        if (fields.any { !it.isShown || it.hasFocus() || it.text.isNotEmpty() }) return false
        running = true
        val gen = ++generation
        if (!ValueAnimator.areAnimatorsEnabled()) {
            // Reduced motion: без посимвольной печати и backspace — статичный текст и обычный hint.
            setHint(eggText)
            schedule(gen, HOLD_STATIC_MS) { finish(gen) }
            return true
        }
        typeStep(gen, 0)
        return true
    }

    /** Немедленно отменяет сценку и возвращает обычный hint. */
    fun cancel() {
        if (!running) return
        generation += 1
        running = false
        step?.let { handler.removeCallbacks(it) }
        step = null
        setHint(ordinaryHint)
    }

    private fun finish(gen: Int) {
        if (gen != generation) return
        running = false
        step = null
        setHint(ordinaryHint)
    }

    private fun setHint(text: CharSequence) {
        val value = text.toString()
        for (field in fields) {
            if (field.hint?.toString() != value)
                field.hint = text
        }
    }

    private fun schedule(gen: Int, delayMs: Long, next: () -> Unit) {
        if (gen != generation) return
        val runnable = Runnable { if (gen == generation) next() }
        step = runnable
        handler.postDelayed(runnable, delayMs)
    }

    private fun typeStep(gen: Int, typed: Int) {
        if (gen != generation) return
        if (typed >= eggText.length) {
            holdStep(gen, 0)
            return
        }
        setHint(eggText.subSequence(0, typed + 1))
        schedule(gen, TYPE_MS) { typeStep(gen, typed + 1) }
    }

    private fun holdStep(gen: Int, blink: Int) {
        if (gen != generation) return
        if (blink * BLINK_MS >= HOLD_MS) {
            backStep(gen, eggText.length)
            return
        }
        setHint(if (blink % 2 == 0) "$eggText$CURSOR" else eggText)
        schedule(gen, BLINK_MS) { holdStep(gen, blink + 1) }
    }

    private fun backStep(gen: Int, remaining: Int) {
        if (gen != generation) return
        if (remaining <= 0) {
            setHint("")
            schedule(gen, END_PAUSE_MS) { finish(gen) }
            return
        }
        setHint(eggText.subSequence(0, remaining - 1))
        schedule(gen, BACKSPACE_MS) { backStep(gen, remaining - 1) }
    }

    private companion object {
        const val TYPE_MS = 60L
        const val HOLD_MS = 1700L
        const val HOLD_STATIC_MS = 2200L
        const val BLINK_MS = 425L
        const val BACKSPACE_MS = 30L
        const val END_PAUSE_MS = 200L
        const val CURSOR = "▌"
    }
}
