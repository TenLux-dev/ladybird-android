/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 0.5.10: компактная верхняя шторка «Secure DNS недоступен» (не блокирует страницу).
 *
 * Показывается, когда выбран custom DNS без fallback (kill-switch) и фоновая проба сервера
 * дважды подряд не прошла. Содержит заголовок, причину «server:port is not responding — loading
 * was stopped (kill-switch)» и две кнопки высотой 44dp: «Повторить» (перепроба + reload) и
 * «Настройки» (SettingsActivity). Прячется сама, когда проба снова успешна, при уходе в фон,
 * на стартовой, при открытом PTR и когда уже показана полноэкранная заглушка ошибки.
 *
 * Портировано из DnsNotifyDrawer.java (0.5.10).
 */
class DnsNotifyDrawer(context: Context) : FrameLayout(context) {
    private val density: Float = resources.displayMetrics.density
    private val backgroundView: TopFlareBackgroundView = TopFlareBackgroundView(context)
    private val titleView: TextView = TextView(context).apply {
        tag = "dns_notify_title"
        text = context.getString(R.string.secure_dns_error_title)
        textSize = 15f
        typeface = android.graphics.Typeface.create(typeface, android.graphics.Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }
    private val reasonView: TextView = TextView(context).apply {
        tag = "dns_notify_reason"
        textSize = 12.5f
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }
    private val retryButton: TextView = TextView(context).apply {
        tag = "dns_notify_retry"
        text = context.getString(R.string.secure_dns_error_retry)
        textSize = 13f
        typeface = android.graphics.Typeface.create(typeface, android.graphics.Typeface.BOLD)
        gravity = Gravity.CENTER
        maxLines = 1
        includeFontPadding = false
        minHeight = (density * 44f).toInt()
        setPadding((density * 18f).toInt(), 0, (density * 18f).toInt(), 0)
        isClickable = true
        isFocusable = true
    }
    private val settingsButton: TextView = TextView(context).apply {
        tag = "dns_notify_settings"
        text = context.getString(R.string.dns_notify_settings)
        textSize = 13f
        typeface = android.graphics.Typeface.create(typeface, android.graphics.Typeface.BOLD)
        gravity = Gravity.CENTER
        maxLines = 1
        includeFontPadding = false
        minHeight = (density * 44f).toInt()
        setPadding((density * 16f).toInt(), 0, (density * 16f).toInt(), 0)
        isClickable = true
        isFocusable = true
    }
    private val column: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding((density * 20f).toInt(), (density * 20f).toInt(), (density * 20f).toInt(), (density * 14f).toInt())
        addView(titleView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(reasonView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (density * 3f).toInt()
        })
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(retryButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(settingsButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = (density * 10f).toInt()
            })
        }
        addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (density * 10f).toInt()
        })
    }
    private var fullHeightPx: Int = 0
    /** «Повторить»: перепроба сервера; при успехе шторка прячется и страница перезагружается. */
    var onRetry: (() -> Unit)? = null
    /** «Настройки»: открыть SettingsActivity. */
    var onSettings: (() -> Unit)? = null
    private var shownRequested: Boolean = false

    init {
        tag = "dns_notify_drawer"
        isClickable = false
        isFocusable = false
        clipChildren = true
        addView(backgroundView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        retryButton.setOnClickListener { onRetry?.invoke() }
        settingsButton.setOnClickListener { onSettings?.invoke() }
        visibility = View.GONE
        applyTheme()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val parentWidth = (parent as? ViewGroup)?.width?.takeIf { it > 0 }
        val specWidth = MeasureSpec.getSize(widthMeasureSpec).takeIf { it > 0 }
        val width = specWidth ?: parentWidth ?: resources.displayMetrics.widthPixels
        val exact = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        column.measure(exact, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val height = column.measuredHeight.coerceAtLeast(1)
        backgroundView.measure(exact, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        setMeasuredDimension(width, height)
    }

    fun applyTheme() {
        backgroundView.style = TrayStyleE.style(context)
        val palette = ThemeHelper.palette(context)
        titleView.setTextColor(palette.text)
        reasonView.setTextColor(palette.dim)
        retryButton.setTextColor(palette.onAccent)
        retryButton.background = pillBackground(palette.accent, palette.ripple)
        settingsButton.setTextColor(palette.text)
        settingsButton.background = pillBackground(palette.field, palette.ripple)
    }

    private fun pillBackground(fill: Int, ripple: Int): Drawable {
        val shape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = density * 14f
            setColor(fill)
        }
        return RippleDrawable(ColorStateList.valueOf(ripple), shape, null)
    }

    val isShownRequested: Boolean
        get() = shownRequested

    fun show(server: String, port: Int) {
        applyTheme()
        titleView.text = context.getString(R.string.secure_dns_error_title)
        reasonView.text = context.getString(R.string.dns_notify_reason, server, port)
        val parentWidth = (parent as? ViewGroup)?.width?.takeIf { it > 0 }
        val width = parentWidth ?: resources.displayMetrics.widthPixels
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val measured = measuredHeight.takeIf { it > 0 } ?: (density * 150f).toInt()
        fullHeightPx = measured
        if (shownRequested && visibility == View.VISIBLE) {
            translationY = 0f
            alpha = 1f
            return
        }
        shownRequested = true
        animate().cancel()
        visibility = View.VISIBLE
        if (!ValueAnimator.areAnimatorsEnabled()) {
            translationY = 0f
            alpha = 1f
        } else {
            translationY = -measured.toFloat()
            alpha = 1f
            animate().translationY(0f).setDuration(220L).setInterpolator(DecelerateInterpolator(1.4f)).start()
        }
    }

    @JvmOverloads
    fun hide(animate: Boolean = true) {
        if (!shownRequested && visibility != View.VISIBLE) return
        shownRequested = false
        animate().cancel()
        var height = fullHeightPx
        if (height <= 0) height = (density * 150f).toInt()
        if (animate && visibility == View.VISIBLE && ValueAnimator.areAnimatorsEnabled()) {
            animate().translationY(-height.toFloat()).setDuration(180L).setInterpolator(AccelerateInterpolator())
                .withEndAction(Runnable {
                    visibility = View.GONE
                    translationY = -height.toFloat()
                }).start()
        } else {
            visibility = View.GONE
            translationY = -height.toFloat()
        }
    }
}
