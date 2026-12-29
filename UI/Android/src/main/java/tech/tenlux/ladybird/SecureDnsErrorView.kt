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
 * 0.3.1 / 0.5.10: полноэкранная заглушка сбоя главного фрейма при активном Secure DNS kill-switch.
 *
 * 0.5.10 добавил [show] с режимом [DnsFailureSupport.StubMode]:
 *  - SECURE_DNS_DOWN — «Secure DNS недоступен» + «Разрешить системный DNS»;
 *  - DOMAIN_BLOCKED  — «Сайт не открылся»: DNS-сервер ответил, но сайт недоступен
 *                      (заблокирован пресетом AdGuard/HaGeZi или лежит сам сайт);
 *  - RESOLVE_BLOCKED — «Домен заблокирован или не существует»: сервер жив, домен не разрешён;
 *  - AMBIGUOUS       — «Страница не загрузилась»: сервер мог быть недоступен ИЛИ домен заблокирован.
 * Кнопка «Разрешить системный DNS» показывается только в SECURE_DNS_DOWN и AMBIGUOUS.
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
    private lateinit var iconView: ImageView
    private lateinit var titleView: TextView
    private lateinit var messageView: TextView
    private lateinit var allowSystemButton: TextView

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

        iconView = ImageView(context).apply {
            setImageResource(R.drawable.ic_warning)
            imageTintList = ColorStateList.valueOf(palette.accent)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.accentSoft)
            }
            setPadding(dp(20), dp(20), dp(20), dp(20))
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72))
        }
        column.addView(iconView)

        titleView = TextView(context).apply {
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
        column.addView(titleView)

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

        allowSystemButton = makeButton(
            R.string.secure_dns_error_allow_system,
            topMarginDp = 10,
            background = pill(palette.surface, palette.line),
            textColor = palette.text,
        ) { onAllowSystemDns?.invoke() }
        buttons.addView(allowSystemButton)

        buttons.addView(makeButton(
            R.string.secure_dns_error_settings,
            topMarginDp = 10,
            background = pill(palette.accentSoft),
            textColor = palette.accent,
        ) { onOpenDnsSettings?.invoke() })
    }

    /** Старый вызов (0.3.1): режим SECURE_DNS_DOWN. */
    fun showError(server: String, port: Int) {
        show(DnsFailureSupport.StubMode.SECURE_DNS_DOWN, server, port)
    }

    /** 0.5.10: показывает заглушку с текстом под конкретный класс сбоя. */
    fun show(mode: DnsFailureSupport.StubMode, server: String, port: Int) {
        val hostPort = formatHostPort(server, port)
        val titleRes: Int
        when (mode) {
            DnsFailureSupport.StubMode.SECURE_DNS_DOWN -> {
                titleRes = R.string.secure_dns_error_title
                messageView.text = context.getString(R.string.secure_dns_error_message, hostPort)
                allowSystemButton.visibility = View.VISIBLE
            }
            DnsFailureSupport.StubMode.DOMAIN_BLOCKED -> {
                titleRes = R.string.secure_dns_blocked_title
                messageView.text = context.getString(R.string.secure_dns_blocked_message, hostPort)
                allowSystemButton.visibility = View.GONE
            }
            DnsFailureSupport.StubMode.RESOLVE_BLOCKED -> {
                titleRes = R.string.secure_dns_domain_title
                messageView.text = context.getString(R.string.secure_dns_domain_message, hostPort)
                allowSystemButton.visibility = View.GONE
            }
            DnsFailureSupport.StubMode.AMBIGUOUS -> {
                titleRes = R.string.secure_dns_ambiguous_title
                messageView.text = context.getString(R.string.secure_dns_ambiguous_message, hostPort)
                allowSystemButton.visibility = View.VISIBLE
            }
        }
        titleView.setText(titleRes)
        iconView.contentDescription = context.getString(titleRes)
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
