/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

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
 * v194: боковое выдвижное меню браузера (drawer).
 *
 * Раньше кнопка «Меню» открывала нижнюю шторку LucentDialogs.sheet с полутора десятками
 * пунктов: она занимала почти весь экран и не давала бегло окинуть взгляд действия.
 * Drawer — обычный View поверх корня разметки: затемняющая подложка на весь экран и панель
 * у правого края, которая выезжает translationX. androidx.drawerlayout в зависимостях нет,
 * и он здесь не нужен: оверлей живёт в том же окне Activity и не рискует WindowLeaked.
 *
 * Почему справа: кнопка меню — в правом нижнем углу нижней панели, панель выезжает
 * из-под большого пальца (как в Chrome), а слева остаётся широкая затемнённая полоса
 * контента, тап по которой закрывает меню.
 *
 * Взаимодействие с Activity:
 *  - LadybirdActivity.handleBack() при открытом меню вызывает close() и не трогает историю
 *    страницы (works и для onBackPressed, и для OnBackInvokedDispatcher на Android 13+);
 *  - Activity объявляет configChanges, поэтому при повороте меню не пересоздаётся:
 *    onSizeChanged() пересчитывает ширину панели, открытое меню остаётся на месте;
 *  - при пересоздании Activity (recreate) оверлей создаётся заново в закрытом состоянии;
 *  - onPause/PiP/onDestroy вызывают close(immediate = true) — меню не застревает.
 *
 * Содержимое (пункты, enabled, действия) Activity собирает заново при каждом открытии —
 * как раньше для LucentDialogs.sheet, поэтому доступность «Режима чтения», «Вперёд»
 * и «Закрыть вкладку» считается на момент открытия.
 */
class BrowserDrawer(context: Context) : FrameLayout(context) {

    /** Один пункт меню: подпись, иконка, доступность и действие (вызывается после закрытия). */
    data class Item(
        val title: String,
        val iconRes: Int,
        val enabled: Boolean = true,
        val action: () -> Unit,
    )

    /** Группа пунктов с необязательным заголовком (null — подвал без заголовка, после разделителя). */
    data class Section(
        val title: String?,
        val items: List<Item>,
    )

    private val palette = ThemeHelper.palette(context)
    // Затемнение как у прежней шторки (setDimAmount(0.6f)), чуть мягче: контент за меню
    // остаётся угадываемым, но не мешает читать пункты.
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

    init {
        visibility = View.GONE
        // Касания за пределами панели забирает scrim (он лежит на весь экран), а пустые
        // места самой панели — clickable-панель ниже: до контента браузера тапы не доходят.

        scrim.setBackgroundColor(Color.BLACK)
        scrim.alpha = 0f
        scrim.isClickable = true
        // Подложка декоративная: TalkBack не фокусируется на ней; закрыть можно кнопкой
        // «Закрыть меню», системным Back или тапом мимо панели.
        scrim.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        scrim.setOnClickListener { close() }
        addView(
            scrim,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        panel.orientation = LinearLayout.VERTICAL
        // Панель забирает тапы на своих пустых местах (шапка, отступы между секциями):
        // иначе они проваливались бы в scrim и закрывали меню. Для TalkBack сам контейнер
        // декоративный, а строки/кнопка закрытия внутри остаются доступны.
        panel.isClickable = true
        panel.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val corner = dp(18).toFloat()
        panel.background = GradientDrawable().apply {
            setColor(palette.sheet)
            // Панель прижата к правому краю: скругляем только левые углы.
            cornerRadii = floatArrayOf(corner, corner, 0f, 0f, 0f, 0f, corner, corner)
        }
        panel.elevation = dp(16).toFloat()
        panel.clipToOutline = true
        addView(
            panel,
            FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END),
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
        // Без явных LayoutParams: иначе потерялись бы горизонтальные отступы линии.
        panel.addView(divider(top = 0, bottom = 2, horizontal = 12))

        // Прокрутка обязательна: пунктов много, а при крупном системном шрифте или
        // в альбомной ориентации панель выше экрана.
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(0, dp(2), 0, dp(14))
        scroll.isFillViewport = true
        scroll.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        scroll.addView(
            content,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        panel.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
    }

    /** Круглый ripple для кнопки закрытия в цветах текущей темы (палитра Lucent). */
    private fun circleRipple(): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(palette.ripple),
            null,
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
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

    /** Пересобрать содержимое: заголовки секций + строки пунктов. */
    private fun bind(sections: List<Section>) {
        content.removeAllViews()
        for (section in sections) {
            if (section.items.isEmpty())
                continue
            // Секция без заголовка — подвал после остальных групп: отделяем тонкой линией.
            if (section.title == null && content.childCount > 0)
                content.addView(divider(top = 8, bottom = 2, horizontal = 16))
            section.title?.let { title ->
                content.addView(
                    TextView(context).apply {
                        text = title
                        setTextColor(palette.dim)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                        letterSpacing = 0.06f
                        isAllCaps = true
                        setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD))
                        setPadding(dp(20), dp(12), dp(20), dp(4))
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            for (item in section.items)
                content.addView(buildRow(item))
        }
    }

    /** Строка меню: иконка + подпись, как в LucentDialogs.sheet (тот же ripple и цвета). */
    private fun buildRow(item: Item): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(46)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = context.getDrawable(R.drawable.sheet_row_bg)
            isEnabled = item.enabled
            isClickable = item.enabled
            isFocusable = item.enabled
            alpha = if (item.enabled) 1f else 0.4f
            // Подпись целиком: при крупном шрифте TextView может обрезать текст, а TalkBack
            // всё равно должен прочитать пункт полностью. Иконка и TextView — декоративные.
            contentDescription = item.title
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            }
            setOnClickListener {
                if (!item.enabled || !isOpen)
                    return@setOnClickListener
                // Сначала закрываем меню, затем сразу выполняем действие — как раньше
                // dismiss() + onPick() у LucentDialogs.sheet: новая шторка открывается поверх,
                // а анимация закрытия меню доигрывает под ней.
                close()
                item.action()
            }
        }
        val icon = ImageView(context).apply {
            setImageResource(item.iconRes)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setColorFilter(palette.text)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
        val label = TextView(context).apply {
            text = item.title
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(
            label,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(14) },
        )
        return row
    }

    /**
     * Показать меню с новым набором пунктов. Повторный вызов, пока меню открыто, просто
     * перестраивает содержимое (актуальные enabled/подписи) без повторной анимации.
     */
    fun open(sections: List<Section>) {
        panel.animate().cancel()
        scrim.animate().cancel()
        bind(sections)
        updatePanelWidth()
        visibility = View.VISIBLE
        setAccessibilityPaneTitle(context.getString(R.string.drawer_title))
        if (isOpen) {
            panel.translationX = 0f
            scrim.alpha = scrimMaxAlpha
            return
        }
        isOpen = true
        // Старт за правым краем: панель выезжает справа налево, подложка проявляется.
        panel.translationX = panelWidth.toFloat()
        scrim.alpha = 0f
        panel.animate()
            .translationX(0f)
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
     * Закрыть меню. immediate = true — без анимации и даже если меню уже доигрывает
     * закрытие (onPause/onStop/PiP/onDestroy): так оверлей не застревает в фоне.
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
        if (immediate) {
            finishClose()
            return
        }
        panel.animate()
            .translationX(panelWidth.toFloat())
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
        panel.translationX = panelWidth.toFloat()
        scrim.alpha = 0f
    }

    /**
     * Ширина панели: 86% доступной ширины, но не больше 360dp (на планшетах и в альбомной
     * ориентации меню не растягивается на пол-экрана). Пересчитывается при каждом открытии
     * и при изменении размера окна — Activity объявляет configChanges и не пересоздаётся
     * при повороте.
     */
    private fun updatePanelWidth() {
        val available = availableWidth()
        if (available <= 0)
            return
        val target = minOf((available * 0.86f).toInt(), dp(360)).coerceAtLeast(1)
        if (target == panelWidth)
            return
        panelWidth = target
        val lp = panel.layoutParams as FrameLayout.LayoutParams
        if (lp.width != target) {
            lp.width = target
            panel.layoutParams = lp
        }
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
        val previousWidth = panelWidth
        updatePanelWidth()
        if (isOpen) {
            // Поворот/ресайз при открытом меню: панель уже у правого края (Gravity.END).
            panel.translationX = 0f
        } else if (visibility == View.VISIBLE && previousWidth != panelWidth) {
            // Ресайз во время анимации закрытия — держим панель за краем по новой ширине.
            panel.translationX = panelWidth.toFloat()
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
