/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Нативная стартовая страница: поиск, плитки частых сайтов, «недавно».
 * Рисуется локально, поэтому открывается мгновенно и работает без сети.
 */
class StartPageView(context: Context) : LinearLayout(context) {
    var onSearch: ((String) -> Unit)? = null

    private val palette = Palette()
    private lateinit var searchField: EditText
    private lateinit var tiles: LinearLayout
    private lateinit var recentContainer: LinearLayout
    private lateinit var tilesTitle: TextView
    private lateinit var recentTitle: TextView
    private lateinit var brand: TextView

    init {
        orientation = VERTICAL
        setBackgroundColor(palette.background)
        if (ThemeHelper.mode(context) == ThemeHelper.MODE_SAILOR_DARK) {
            background = SailorDotsDrawable(palette.background, 0x1AFFFFFF, resources.displayMetrics.density)
        } else if (ThemeHelper.mode(context) == ThemeHelper.MODE_SAILOR_PAPER) {
            background = SailorPaperDrawable(palette.background, 0x0A785A42, resources.displayMetrics.density)
        }        // Отступы задаём кодом: у <merge> атрибуты корня не применяются.
        setPadding(dp(18), 0, dp(18), 0)
        LayoutInflater.from(context).inflate(R.layout.start_page, this, true)
        searchField = findViewById(R.id.start_search)
        tiles = findViewById(R.id.start_tiles)
        recentContainer = findViewById(R.id.start_recent)
        tilesTitle = findViewById(R.id.start_tiles_title)
        recentTitle = findViewById(R.id.start_recent_title)
        brand = findViewById(R.id.start_brand)
        // Заголовки секций с засечками — только в Sailor-темах (после findViewById!).
        val sailor = ThemeHelper.mode(context) in setOf(ThemeHelper.MODE_SAILOR_DARK, ThemeHelper.MODE_SAILOR_PAPER)
        if (sailor) {
            tilesTitle.setTypeface(Typeface.SERIF)
            recentTitle.setTypeface(Typeface.SERIF)
            brand.visibility = View.VISIBLE
            brand.setTypeface(Typeface.SERIF)
            brand.setTextColor(palette.text)
            (searchField.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                params.topMargin = dp(14)
                searchField.layoutParams = params
            }
        }

        val goListener = TextView.OnEditorActionListener { textView, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH) {
                submitSearch(textView.text.toString())
                true
            } else {
                false
            }
        }
        searchField.setOnEditorActionListener(goListener)
        searchField.setOnKeyListener { view, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
            ) {
                submitSearch((view as EditText).text.toString())
                true
            } else {
                false
            }
        }
    }

    private fun submitSearch(raw: String) {
        if (raw.isBlank())
            return
        searchField.setText("")
        searchField.clearFocus()
        hideKeyboard()
        onSearch?.invoke(raw)
    }

    fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(searchField.windowToken, 0)
    }

    fun clearSearchFocus() {
        searchField.clearFocus()
    }

    /** Пересобирает плитки и «недавно» из локального журнала посещений. */
    fun refresh(store: VisitStore) {
        val minimal = BrowserPrefs.isMinimalStartPage(context)
        val frequent = store.frequent(if (minimal) MINIMAL_TILE_COUNT else TILE_COUNT)
        tiles.removeAllViews()
        tiles.visibility = if (frequent.isEmpty()) View.GONE else View.VISIBLE
        tilesTitle.visibility = tiles.visibility
        if (frequent.isNotEmpty()) {
            // Ряды по четыре плитки: ширина ячейки — вес, поэтому последняя плитка
            // не вылезает за край и подпись аккуратно обрезается многоточием.
            frequent.chunked(COLUMNS).forEach { chunk ->
                val row = LinearLayout(context)
                row.orientation = HORIZONTAL
                row.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                chunk.forEach { visit ->
                    val cell = makeTile(visit)
                    cell.layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                    row.addView(cell)
                }
                repeat(COLUMNS - chunk.size) {
                    val filler = View(context)
                    filler.layoutParams = LayoutParams(0, 1, 1f)
                    row.addView(filler)
                }
                tiles.addView(row)
            }
        }

        // В минимальном виде список «недавно» не показываем — только поиск и плитки.
        val recent = if (minimal) emptyList() else store.recent(RECENT_COUNT)
        recentContainer.removeAllViews()
        recentContainer.visibility = if (recent.isEmpty()) View.GONE else View.VISIBLE
        recentTitle.visibility = recentContainer.visibility
        recent.forEach { visit -> recentContainer.addView(makeRecentRow(visit)) }
    }

    /** Загружает сохранённую иконку сайта, если она есть. */
    private fun loadFavicon(path: String?): android.graphics.Bitmap? {
        if (path.isNullOrEmpty())
            return null
        return try {
            android.graphics.BitmapFactory.decodeFile(path)
        } catch (error: Exception) {
            null
        }
    }

    private fun makeTile(visit: VisitStore.Visit): View {
        val cell = LinearLayout(context)
        cell.orientation = VERTICAL
        cell.gravity = Gravity.CENTER_HORIZONTAL
        cell.setPadding(dp(2), 0, dp(2), dp(10))

        val size = dp(58)
        val box = android.widget.FrameLayout(context)
        box.layoutParams = LayoutParams(size, size)
        box.background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(palette.tile)
            setStroke(dp(1), palette.line)
        }
        val icon = loadFavicon(visit.faviconPath)
        if (icon != null) {
            val image = android.widget.ImageView(context)
            val imageSize = size - dp(26)
            image.layoutParams = android.widget.FrameLayout.LayoutParams(
                imageSize, imageSize, Gravity.CENTER
            )
            image.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            image.setImageBitmap(icon)
            box.addView(image)
        } else {
            // Без фавиконки — глобус, а не буква-заглушка.
            val fallbackIcon = android.widget.ImageView(context)
            val iconSize = size - dp(30)
            fallbackIcon.layoutParams = android.widget.FrameLayout.LayoutParams(
                iconSize, iconSize, Gravity.CENTER
            )
            fallbackIcon.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            fallbackIcon.setImageResource(R.drawable.ic_globe)
            fallbackIcon.setColorFilter(palette.dim)
            fallbackIcon.alpha = 0.85f
            box.addView(fallbackIcon)
        }
        box.isClickable = true
        box.setOnClickListener { onSearch?.invoke(visit.url) }

        val caption = TextView(context)
        caption.text = visit.host
        caption.setTextColor(palette.dim)
        caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        caption.gravity = Gravity.CENTER
        caption.maxLines = 1
        caption.isSingleLine = true
        caption.ellipsize = android.text.TextUtils.TruncateAt.END
        caption.setPadding(dp(4), dp(7), dp(4), 0)

        cell.addView(box)
        cell.addView(caption)
        cell.setOnClickListener { onSearch?.invoke(visit.url) }
        return cell
    }

    private fun makeRecentRow(visit: VisitStore.Visit): View {
        val row = LinearLayout(context)
        row.orientation = HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(12), dp(11), dp(12), dp(11))
        row.background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(palette.surface)
            setStroke(dp(1), palette.surfaceLine)
        }
        val rowParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        rowParams.bottomMargin = dp(9)
        row.layoutParams = rowParams

        val faviconSize = dp(32)
        val favicon = android.widget.FrameLayout(context)
        favicon.layoutParams = LayoutParams(faviconSize, faviconSize)
        favicon.background = GradientDrawable().apply {
            cornerRadius = dp(9).toFloat()
            setColor(palette.tile)
        }
        val recentIcon = loadFavicon(visit.faviconPath)
        if (recentIcon != null) {
            val image = android.widget.ImageView(context)
            val imageSize = faviconSize - dp(14)
            image.layoutParams = android.widget.FrameLayout.LayoutParams(
                imageSize, imageSize, Gravity.CENTER
            )
            image.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            image.setImageBitmap(recentIcon)
            favicon.addView(image)
        } else {
            // Без фавиконки — глобус, а не буква-заглушка.
            val fallbackIcon = android.widget.ImageView(context)
            val iconSize = faviconSize - dp(14)
            fallbackIcon.layoutParams = android.widget.FrameLayout.LayoutParams(
                iconSize, iconSize, Gravity.CENTER
            )
            fallbackIcon.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            fallbackIcon.setImageResource(R.drawable.ic_globe)
            fallbackIcon.setColorFilter(palette.dim)
            fallbackIcon.alpha = 0.85f
            favicon.addView(fallbackIcon)
        }

        val texts = LinearLayout(context)
        texts.orientation = VERTICAL
        val textsParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        textsParams.marginStart = dp(12)
        texts.layoutParams = textsParams
        val title = TextView(context)
        title.text = visit.host
        title.setTextColor(0xFFDCDCDC.toInt())
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        title.maxLines = 1
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        val subtitle = TextView(context)
        subtitle.text = visit.url
        subtitle.setTextColor(0xFF6E6E6E.toInt())
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        subtitle.maxLines = 1
        subtitle.ellipsize = android.text.TextUtils.TruncateAt.END
        texts.addView(title)
        texts.addView(subtitle)

        val chevron = View(context)
        chevron.setBackgroundResource(R.drawable.ic_chevron_right)
        val chevronSize = dp(14)
        chevron.layoutParams = LayoutParams(chevronSize, chevronSize)

        row.addView(favicon)
        row.addView(texts)
        row.addView(chevron)
        row.setOnClickListener { onSearch?.invoke(visit.url) }
        return row
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private inner class Palette {
        private val pal = ThemeHelper.palette(context)
        val background = pal.bg
        val surface = pal.surface
        val surfaceLine = pal.line
        val tile = pal.sheet
        val line = pal.line
        val text = pal.text
        val dim = pal.dim
    }

    private companion object {
        const val COLUMNS = 4
        const val MINIMAL_TILE_COUNT = 4
        const val TILE_COUNT = 8
        const val RECENT_COUNT = 3
    }

    /** Лёгкий точечный паттерн Sailor Dark: точки 1.2px с шагом 18px, alpha ~0.055. */
    private class SailorDotsDrawable(
        private val base: Int,
        private val dotColor: Int,
        private val density: Float,
    ) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint().apply { color = dotColor }
        override fun draw(canvas: android.graphics.Canvas) {
            // Фон обязателен: без него прозрачная область padding'а StartPageView показывала
            // сквозь себя соседнюю вкладку (старую страницу) по краям стартовой.
            canvas.drawColor(base)
            val step = (18 * density).toInt().coerceAtLeast(1)
            val r = (1.2f * density).toInt().coerceAtLeast(1)
            val bounds = bounds
            for (y in bounds.top until bounds.bottom step step) {
                for (x in bounds.left until bounds.right step step) {
                    canvas.drawCircle(x + step / 2f, y + step / 2f, r.toFloat(), paint)
                }
            }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** «Бумажная» зернистость Sailor Paper: редкие тёплые точки + мягкая виньетка снизу. */
    private class SailorPaperDrawable(
        private val base: Int,
        private val grainColor: Int,
        private val density: Float,
    ) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint().apply { color = grainColor }
        private val grad = android.graphics.Paint().apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, 0f, 1f,
                intArrayOf(0x0FFFFFFF, 0x0FFFFFFF, 0x30F4EDE3),
                floatArrayOf(0f, 0.7f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        override fun draw(canvas: android.graphics.Canvas) {
            canvas.drawColor(base)
            val step = (22 * density).toInt().coerceAtLeast(1)
            val r = (1.0f * density).toInt().coerceAtLeast(1)
            val bounds = bounds
            canvas.drawRect(bounds, grad)
            for (y in bounds.top until bounds.bottom step step) {
                for (x in bounds.left until bounds.right step step) {
                    if ((x + y * 31) % 7 < 2) {
                        canvas.drawCircle(x + step / 3f, y + step / 4f, r.toFloat(), paint)
                    }
                }
            }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

}
