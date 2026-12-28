/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * UX 0.5.6: «старое меню» — нижняя шторка с сеткой плиток 4×5 (5 колонок).
 *
 * Портировано из APK 0.5.10 (BrowserDrawer.java, jadx): Tile(title, iconRes, description,
 * enabled, accent, action), openGrid(rows), buildGridRow/bindGrid/buildTile. Шторка выезжает
 * снизу (translationY), скругляет только верхние углы и подгоняет высоту под содержимое
 * (не выше экрана − 24dp). Тап по плитке сначала закрывает шторку, затем выполняет действие.
 *
 * Взаимодействие с Activity:
 *  - LadybirdActivity.handleBack() при открытом меню вызывает close() и не трогает историю;
 *  - onPause/PiP/onDestroy вызывают close(immediate = true);
 *  - onSizeChanged() пересчитывает ширину/высоту при повороте (Activity объявляет configChanges);
 *  - при пересоздании Activity оверлей создаётся заново в закрытом состоянии.
 */
class BrowserDrawer(context: Context) : FrameLayout(context) {

    /** Одна плитка меню: подпись, иконка, необязательное описание для TalkBack, доступность, акцент и действие. */
    data class Tile(
        val title: String,
        val iconRes: Int,
        val description: String? = null,
        val enabled: Boolean = true,
        val accent: Boolean = false,
        val action: () -> Unit,
    )

    private val palette = ThemeHelper.palette(context)
    // Затемнение как у прежней шторки (setDimAmount(0.6f)), чуть мягче.
    private val scrimMaxAlpha = 0.55f

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private val scrim = View(context)
    private val panel = LinearLayout(context)
    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)
    private var panelWidth = 0

    /** Открыто ли меню (true с начала анимации открытия; false сразу с начала закрытия). */
    var isOpen: Boolean = false
        private set

    /** Колбэк после полного закрытия (0.5.10: трей/палитра ждали его; у нас пока не используется). */
    var onDismissed: (() -> Unit)? = null

    init {
        visibility = View.GONE
        // Касания за пределами шторки забирает scrim (лежит на весь экран), пустые места
        // самой панели — clickable-панель: до контента браузера тапы не доходят.
        scrim.setBackgroundColor(Color.BLACK)
        scrim.alpha = 0f
        scrim.isClickable = true
        scrim.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        scrim.setOnClickListener { close() }
        addView(
            scrim,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        panel.orientation = LinearLayout.VERTICAL
        panel.isClickable = true
        panel.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val corner = dp(22).toFloat()
        panel.background = GradientDrawable().apply {
            setColor(palette.sheet)
            // Шторка снизу: скругляем только верхние углы (0.5.10: dp(22)).
            cornerRadii = floatArrayOf(corner, corner, corner, corner, 0f, 0f, 0f, 0f)
        }
        panel.elevation = dp(16).toFloat()
        panel.clipToOutline = true
        addView(
            panel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ),
        )

        // Шапка: название меню и кнопка закрытия (дублирует тап по фону и Back — нужно TalkBack).
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(10), dp(8), dp(6))
        }
        header.addView(
            TextView(context).apply {
                text = context.getString(R.string.drawer_title)
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD))
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        header.addView(
            ImageButton(context).apply {
                setImageResource(R.drawable.ic_close)
                imageTintList = ColorStateList.valueOf(palette.dim)
                background = circleRipple()
                contentDescription = context.getString(R.string.drawer_close)
                setPadding(dp(11), dp(11), dp(11), dp(11))
                scaleType = ImageView.ScaleType.FIT_CENTER
                setOnClickListener { close() }
            },
            LinearLayout.LayoutParams(dp(44), dp(44)),
        )
        panel.addView(
            header,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        panel.addView(divider(top = 0, bottom = 2, horizontal = 12))

        content.orientation = LinearLayout.VERTICAL
        content.setPadding(0, dp(2), 0, dp(14))
        scroll.isFillViewport = false
        scroll.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        scroll.addView(
            content,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        panel.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }

    /** Круглый ripple для кнопки закрытия в цветах текущей темы. */
    private fun circleRipple(): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(palette.ripple),
            null,
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
            },
        )

    /** Ripple плитки: прямоугольник со скруглением 14dp (0.5.10). */
    private fun tileRipple(): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(palette.ripple),
            null,
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.WHITE)
            },
        )

    /** Тонкая линия-разделитель в цвете palette.line. */
    private fun divider(top: Int, bottom: Int, horizontal: Int): View = View(context).apply {
        setBackgroundColor(palette.line)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(1).coerceAtLeast(1),
        ).apply {
            topMargin = dp(top)
            bottomMargin = dp(bottom)
            marginStart = dp(horizontal)
            marginEnd = dp(horizontal)
        }
    }

    /**
     * Плитка: иконка 24dp + подпись 9.5sp в одну строку, по центру. Минимальная высота 64dp,
     * ripple 14dp; недоступная — alpha 0.38. Подпись/описание целиком уходит в contentDescription.
     */
    private fun buildTile(tile: Tile): View {
        val density = resources.displayMetrics.density
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            isEnabled = tile.enabled
            contentDescription = tile.description ?: tile.title
            background = tileRipple()
            minimumHeight = (64 * density).toInt()
            setPadding((1 * density).toInt(), (8 * density).toInt(), (1 * density).toInt(), (6 * density).toInt())
            alpha = if (tile.enabled) 1f else 0.38f
            setOnClickListener {
                // Сначала закрываем меню (анимация доигрывает под новой шторкой), затем действие.
                if (isOpen)
                    close()
                tile.action()
            }
        }
        val tint = if (tile.accent) palette.accent else palette.text
        cell.addView(
            ImageView(context).apply {
                setImageResource(tile.iconRes)
                setColorFilter(tint)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams((24 * density).toInt(), (24 * density).toInt()),
        )
        cell.addView(
            TextView(context).apply {
                text = tile.title
                setTextColor(tint)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = (4 * density).toInt() },
        )
        return cell
    }

    /** Ряд сетки: ровно [columns] ячеек равной ширины; пустые позиции — невидимые распорки. */
    private fun buildGridRow(row: List<Tile>, columns: Int = 5): View {
        val line = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), 0)
        }
        for (i in 0 until columns) {
            if (i < row.size) {
                line.addView(
                    buildTile(row[i]),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            } else {
                // Пустая ячейка: height=1, чтобы строка не схлопывала высоту (0.5.10).
                line.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            }
        }
        return line
    }

    private fun bindGrid(rows: List<List<Tile>>) {
        content.removeAllViews()
        var index = 0
        for (row in rows) {
            if (row.isEmpty())
                continue
            if (index > 0)
                content.addView(divider(top = 2, bottom = 2, horizontal = 14))
            content.addView(buildGridRow(row))
            index++
        }
    }

    /**
     * Показать меню с сеткой плиток. Повторный вызов, пока меню открыто, перестраивает
     * содержимое без повторной анимации.
     */
    fun openGrid(rows: List<List<Tile>>) {
        panel.animate().cancel()
        scrim.animate().cancel()
        bindGrid(rows)
        updatePanelWidth()
        fitSheetHeight()
        visibility = View.VISIBLE
        setAccessibilityPaneTitle(context.getString(R.string.drawer_title))
        val sheetHeight = measuredSheetHeight()
        if (isOpen) {
            panel.translationY = 0f
            scrim.alpha = scrimMaxAlpha
            return
        }
        isOpen = true
        scroll.scrollTo(0, 0)
        if (!ValueAnimator.areAnimatorsEnabled()) {
            panel.translationY = 0f
            scrim.alpha = scrimMaxAlpha
            return
        }
        // Старт за нижним краем: шторка выезжает снизу вверх, подложка проявляется.
        panel.translationY = sheetHeight.toFloat()
        scrim.alpha = 0f
        panel.animate()
            .translationY(0f)
            .setDuration(OPEN_DURATION_MS)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .withLayer()
            .start()
        scrim.animate()
            .alpha(scrimMaxAlpha)
            .setDuration(OPEN_DURATION_MS)
            .start()
    }

    /**
     * Закрыть меню. immediate = true — без анимации и даже если меню уже доигрывает закрытие
     * (onPause/onStop/PiP/onDestroy): так оверлей не застревает в фоне.
     */
    fun close(immediate: Boolean = false) {
        if (!isOpen) {
            if (immediate && visibility == View.VISIBLE) {
                panel.animate().cancel()
                scrim.animate().cancel()
                finishClose()
            }
            return
        }
        isOpen = false
        panel.animate().cancel()
        scrim.animate().cancel()
        if (immediate || !ValueAnimator.areAnimatorsEnabled()) {
            finishClose()
            return
        }
        panel.animate()
            .translationY(measuredSheetHeight().toFloat())
            .setDuration(CLOSE_DURATION_MS)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction { if (!isOpen) finishClose() }
            .start()
        scrim.animate()
            .alpha(0f)
            .setDuration(CLOSE_DURATION_MS)
            .start()
    }

    private fun finishClose() {
        visibility = View.GONE
        panel.translationX = 0f
        panel.translationY = 0f
        scrim.alpha = 0f
        onDismissed?.invoke()
    }

    /** Ширина шторки = вся доступная ширина (0.5.10: MATCH_PARENT + Gravity.BOTTOM). */
    private fun updatePanelWidth() {
        val available = availableWidth()
        if (available <= 0)
            return
        panelWidth = available
        val lp = panel.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.width == ViewGroup.LayoutParams.MATCH_PARENT && lp.gravity == Gravity.BOTTOM)
            return
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT
        lp.gravity = Gravity.BOTTOM
        panel.layoutParams = lp
    }

    /** Доступная высота: высота родителя минус 24dp, но не меньше 200dp. */
    private fun availableHeight(): Int {
        val parent = parent as? ViewGroup
        var height = parent?.height ?: 0
        if (height <= 0)
            height = resources.displayMetrics.heightPixels
        return (height - dp(24)).coerceAtLeast(dp(200))
    }

    /**
     * Подогнать высоту прокрутки под содержимое (не выше доступной высоты): сетка 4×5
     * занимает по высоте ровно столько, сколько нужно, и не оставляет пустого низа.
     */
    private fun fitSheetHeight() {
        val availableW = availableWidth()
        val availableH = availableHeight()
        if (availableW <= 0 || availableH <= 0)
            return
        content.measure(
            View.MeasureSpec.makeMeasureSpec(availableW, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val measured = content.measuredHeight
        if (measured <= 0)
            return
        val lp = scroll.layoutParams as? LinearLayout.LayoutParams ?: return
        val target = minOf(measured, availableH)
        if (lp.height == target)
            return
        lp.height = target
        scroll.layoutParams = lp
    }

    /** Высота панели для анимации выезда/закрытия (0.5.10: measuredSheetHeight). */
    private fun measuredSheetHeight(): Int {
        val width = availableWidth().coerceAtLeast(1)
        val availableH = availableHeight()
        try {
            panel.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(availableH, View.MeasureSpec.AT_MOST),
            )
            val measured = panel.measuredHeight
            if (measured > 0)
                return measured
        } catch (_: Exception) {
        }
        return availableH
    }

    private fun availableWidth(): Int {
        val p = parent as? View
        if (p != null && p.width > 0) {
            val own = layoutParams as? ViewGroup.MarginLayoutParams
            val margins = if (own != null) own.leftMargin + own.rightMargin else 0
            val available = p.width - p.paddingLeft - p.paddingRight - margins
            if (available > 0)
                return available
        }
        return resources.displayMetrics.widthPixels
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updatePanelWidth()
        if (isOpen) {
            // Поворот/ресайз при открытом меню: шторка уже у нижнего края.
            fitSheetHeight()
            panel.translationX = 0f
            panel.translationY = 0f
        } else if (visibility == View.VISIBLE) {
            // Ресайз во время анимации закрытия — держим шторку за нижним краем по новой высоте.
            panel.translationY = measuredSheetHeight().toFloat()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        panel.animate().cancel()
        scrim.animate().cancel()
    }

    private companion object {
        const val OPEN_DURATION_MS = 240L
        const val CLOSE_DURATION_MS = 180L
    }
}
