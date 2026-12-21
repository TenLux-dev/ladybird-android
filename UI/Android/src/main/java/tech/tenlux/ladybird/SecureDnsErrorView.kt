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
 * 0.3.1: заглушка недоступного Secure DNS (kill-switch).
 *
 * Показывается поверх контента вкладки, когда главный фрейм не загрузился (движок показал
 * error page about:error), а в Settings.json выбраны custom DNS (DNS over TLS или DNS over HTTPS) и выключен fallback
 * (dnsFallbackToSystem=false). Скрывается при успешной загрузке/новом URL и на стартовой.
 * Стиль Lucent: цвета берём из ThemeHelper, поэтому заглушка следует теме и акценту.
 */
class SecureDnsErrorView(context: Context) : ScrollView(context) {
    /** «Повторить» — перезагрузить текущую вкладку. */
    var onRetry: (() -> Unit)? = null
    /** «Разрешить системный DNS» — включить fallback и перезапустить браузер. */
    var onAllowSystemDns: (() -> Unit)? = null
    /** «Настройки Secure DNS» — открыть SettingsActivity. */
    var onOpenDnsSettings: (() -> Unit)? = null

    private val palette = ThemeHelper.palette(context)
    private lateinit var messageView: TextView

    init {
        isFillViewport = true
        setBackgroundColor(palette.bg)
        // Заглушка непрозрачная и забирает тапы: под ней error page движка и кнопки страницы.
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
            setImageResource(R.drawable.ic_warning)
            imageTintList = ColorStateList.valueOf(palette.accent)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.accentSoft)
            }
            setPadding(dp(20), dp(20), dp(20), dp(20))
            contentDescription = context.getString(R.string.secure_dns_error_title)
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72))
        }
        column.addView(icon)

        val title = TextView(context).apply {
            text = context.getString(R.string.secure_dns_error_title)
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

        // Основное действие — залитая акцентом кнопка; остальные — Lucent-поверхности.
        buttons.addView(makeButton(
            R.string.secure_dns_error_retry,
            topMarginDp = 0,
            background = pill(palette.accent),
            textColor = palette.onAccent,
            bold = true,
        ) { onRetry?.invoke() })

        buttons.addView(makeButton(
            R.string.secure_dns_error_allow_system,
            topMarginDp = 10,
            background = pill(palette.surface, palette.line),
            textColor = palette.text,
        ) { onAllowSystemDns?.invoke() })

        buttons.addView(makeButton(
            R.string.secure_dns_error_settings,
            topMarginDp = 10,
            background = pill(palette.accentSoft),
            textColor = palette.accent,
        ) { onOpenDnsSettings?.invoke() })
    }

    /**
     * Обновляет текст с адресом сервера и показывает заглушку поверх вкладки.
     * server:port подходит обоим транспортам: DoT — host:853, DoH — host:443 (path движок
     * берёт из Settings.json, в тексте ошибки он не нужен).
     */
    fun showError(server: String, port: Int) {
        messageView.text = context.getString(
            R.string.secure_dns_error_message,
            formatHostPort(server, port),
        )
        visibility = View.VISIBLE
    }

    private fun makeButton(
        labelRes: Int,
        topMarginDp: Int,
        background: GradientDrawable,
        textColor: Int,
        bold: Boolean = false,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        setText(labelRes)
        gravity = Gravity.CENTER
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        includeFontPadding = false
        if (bold)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        this.background = background
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(50),
        ).apply { topMargin = dp(topMarginDp) }
        setOnClickListener { onClick() }
    }

    private fun pill(fill: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(fill)
            if (stroke != null)
                setStroke(dp(1), stroke)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun formatHostPort(host: String, port: Int): String =
        if (host.contains(':')) "[$host]:$port" else "$host:$port"
}
