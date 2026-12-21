/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * B6e (W3): офлайн-заглушка для обычных вкладок Limes.
 *
 * Показывается поверх контента вкладки, когда главный фрейм не загрузился из-за сетевого сбоя
 * (onMainFrameLoadFailed, error page движка с классом network-error), а service worker не отдал
 * сохранённую страницу. Сертификатные ошибки и заглушка Secure DNS (kill-switch) её не показывают:
 * там свои сообщения, которые нельзя маскировать. Стиль Lucent: цвета из ThemeHelper.
 * «Повторить» перезагружает недоступный адрес; при успешной загрузке или новом URL заглушка прячется.
 */
class OfflineFallbackView(context: Context) : ScrollView(context) {
    /** «Повторить» — перезагрузить недоступный адрес. */
    var onRetry: (() -> Unit)? = null

    private val palette = ThemeHelper.palette(context)
    private lateinit var messageView: TextView

    init {
        isFillViewport = true
        setBackgroundColor(palette.bg)
        // Заглушка непрозрачная и забирает тапы: под ней error page движка.
        isClickable = true
        isFocusable = true

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(24), dp(28), dp(24))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        addView(column)

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_offline)
            imageTintList = ColorStateList.valueOf(palette.accent)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.accentSoft)
            }
            setPadding(dp(20), dp(20), dp(20), dp(20))
            contentDescription = context.getString(R.string.offline_title)
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72))
        }
        column.addView(icon)

        val title = TextView(context).apply {
            text = context.getString(R.string.offline_title)
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(24) }
        }
        column.addView(title)

        messageView = TextView(context).apply {
            setTextColor(palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        }
        column.addView(messageView)

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(26) }
        }
        column.addView(buttons)

        // Основное действие — залитая акцентом кнопка (как у заглушки Secure DNS).
        buttons.addView(TextView(context).apply {
            setText(R.string.offline_retry)
            gravity = Gravity.CENTER
            setTextColor(palette.onAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            includeFontPadding = false
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(palette.accent)
            }
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(50),
            )
            setOnClickListener { onRetry?.invoke() }
        })
    }

    /** Показывает заглушку для недоступного адреса failedUrl. */
    fun show(failedUrl: String) {
        val target = OfflineSupport.targetLabel(failedUrl).ifEmpty { failedUrl }
        messageView.text = context.getString(R.string.offline_body, target)
        visibility = View.VISIBLE
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
