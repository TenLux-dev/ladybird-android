/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/**
 * PW-138 (M2): пилюля «🔑 Пароль» поверх контента (лежит в webViewContainer, как SecureDnsErrorView).
 *
 * Показывается, когда: активная вкладка не private, в документе есть видимая login-форма, а фокус —
 * на password-поле (is_sensitive из движка). Если сессия разблокирована и для точного https-origin
 * есть записи — тап открывает шторку выбора логина. Если сессия залочена, но vault существует
 * (PW-142) — пилюля показывается как приглашение: тап запускает разблокировку (BiometricPrompt),
 * затем шторку логинов. PW-143: при locked наличие записей для origin определяется по
 * несекретному индексу (id+origin+username, без паролей), поэтому для сайта без сохранённых
 * входов пилюля не показывается. Подстановка — только по явному тапу, без auto-submit.
 *
 * PW-145 (M3): для форм регистрации/смены пароля пилюля показывает «🔑 Сгенерировать пароль»
 * ([setGenerateMode]): тап генерирует пароль, подставляет его в новые password-поля и открывает
 * шторку «Пароль сгенерирован» («Другой» / «Скопировать» / «Готово»). Для login-форм текст и
 * поведение прежние — только подстановка сохранённых паролей.
 */
class PasswordPillView(context: Context) : TextView(context) {
    init {
        val palette = ThemeHelper.palette(context)
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        text = context.getString(R.string.password_pill)
        setTextColor(palette.onAccent)
        textSize = 14f
        gravity = Gravity.CENTER
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(14), dp(9), dp(16), dp(9))
        // Вместо emoji 🔑 — векторный ключ, окрашенный в цвет текста пилюли.
        val keyIcon = resources.getDrawable(R.drawable.ic_key, context.getTheme()).mutate()
        val keySize = dp(16)
        keyIcon.setBounds(0, 0, keySize, keySize)
        keyIcon.setTint(palette.onAccent)
        setCompoundDrawablesRelative(keyIcon, null, null, null)
        compoundDrawablePadding = dp(6)
        background = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(palette.accent)
            setStroke(dp(1), palette.accentDim)
        }
        elevation = dp(4).toFloat()
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.password_pill)
        visibility = GONE
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END,
        ).apply {
            topMargin = dp(12)
            marginEnd = dp(12)
        }
    }

    /**
     * PW-145: режим пилюли. `generate = true` — форма регистрации/смены пароля, текст
     * «🔑 Сгенерировать пароль»; `false` — прежний логин-режим «🔑 Пароль» (подстановка сохранённых).
     */
    fun setGenerateMode(generate: Boolean) {
        val label = context.getString(if (generate) R.string.password_generate_pill else R.string.password_pill)
        if (text.toString() != label) {
            text = label
            contentDescription = label
        }
    }
}
