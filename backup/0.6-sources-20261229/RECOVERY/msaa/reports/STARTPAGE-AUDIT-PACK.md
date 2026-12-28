# Gemini / GigaChat audit pack — Стартовая страница Limes: аудит текущего кода перед MVP-1 (3 экрана + редактируемая сетка)

**Что это:** read-only аудит текущей реализации стартовой и рекомендации по внедрению нового дизайна (3 горизонтальных экрана, редактируемая сетка 2 колонки, виджеты: поиск, топ-сайты, часы, заметка, «Пускач», закладки, история, «Продолжить чтение», недавно закрытые). Нужны: архитектурный план, минимальный путь, риски, конкретные файлы/классы/подход, что не сломать (пасхалка, сессия, темы, a11y, перф старта). Код НЕ менять — только аудит/план.

**Проект:** Limes — Android-браузер (Ladybird, Android UI Kotlin). Ветка релиза: `feat/059-0.5.10-rc` @ `ddf598ef20b6` (0.5.10). Спека: `release-058/GCH4-059-STARTPAGE-3SCREENS.md`; дизайн: `design/startpage-modules-*.html/.png` (Sailor Dark, Paper, AMOLED, Neumorphism Light, Velvet Bordeaux), ревью `DESIGN-REVIEW-STARTPAGE-MODULES.md`, `DESIGN-REVIEW-STARTPAGE-NEUMORPHISM.md`.
**Задача:** `task-259` (MVP-1, 1.5–2.5 дня): 3 экрана (ViewPager2/свой pager, initialPage=1), сетка 2 колонки, span 1×1/2×1/2×2; поиск required (нельзя удалить, нет ×, но можно перемещать, в т.ч. вниз), top_sites, clock, note; edit-mode: drag за ручку, ↑/↓, × (у поиска нет), «+» каталог, undo; JSON `start_layout.json` (version/pages/items/span/order); точки страниц в самом низу (bottom 14dp); приватный режим не сохраняет; a11y 48dp/TalkBack; reduced-motion; 390×844/320/fontScale; темы (Sailor Dark/Paper/AMOLED сейчас; позже Neumorphism/Velvet). В 0.5.10 не входит — 0.6.

**Что уже есть в коде (факты):**
- `StartPageView.kt` — `class StartPageView(context) : LinearLayout`, 370 строк; разметка `start_page.xml` (75 строк): EditText `start_search`, LinearLayout `start_tiles` (частые сайты), `start_recent` («недавно»), заголовки `start_tiles_title`/`start_recent_title`, `start_brand`; всё строится кодом (addView) из `VisitStore`/`BookmarksStore`; фон — `Palette` + `SailorDotsDrawable`/`SailorPaperDrawable` по `ThemeHelper.mode()`; поиск: `onSearch` callback, IME action / Enter; API: `refresh(visitStore)`, `searchFieldForEgg()`, `hideKeyboard()`, `clearSearchFocus()`, `onSearch`.
- Activity (`LadybirdActivity.kt`, 8540 строк) добавляет `startPage` в `binding.webViewContainer` (MATCH_PARENT) поверх WebView; `startPage.visibility = VISIBLE/GONE`; `showStartPage(tab)` (строка ~4038) / `hideStartPage(tab)` (~4077) управляют `tab.atStartPage`, WebView visibility, `urlEditText` (нижняя адресная строка), `refresh(visitStore)`, `schedulePlaceholderEgg()`, `cancelPlaceholderEgg()`; пасхалка (`PlaceholderEgg.kt`) хint'ит `start_search` и `urlEditText` — важно сохранить `searchFieldForEgg()` (EditText с id `start_search`) или дать совместимый API; `refresh(visitStore)` вызывается также при обновлении favicon/настроек (строки 4030, 7380, 7395).
- Внешний вид/темы: `ThemeHelper.mode()` (Sailor Dark/Paper/Flat/AMOLED и др.), `Palette`, кастомные drawable. `MainActivity` — `LadybirdActivity`; `start_page.xml` `<merge>` (корневой атрибуты не применяются, отступы кодом).
- Зависимости (`UI/Android/build.gradle.kts`): core-ktx 1.13.1, appcompat 1.6.1, material 1.12.0, constraintlayout 2.1.4, swiperefreshlayout 1.1.0, mlkit translate; **ViewPager2/RecyclerView явно не подключены** (проверить транзитивные; material может тянуть recyclerview). minSdk/target? — см. build.gradle.

**Вопросы на аудит (ответь по пунктам, с привязкой к файлам/строкам и оценкой):**
1. **Оценка текущей архитектуры и объём рефакторинга:** что оставить (Palette/ThemeHelper/VisitStore/BookmarksStore/egg-хук), что переписать; какие внешние контракты `StartPageView` (см. `startPage.*` выше) и `LadybirdActivity` критичны; риски регрессий (навигация back, восстановление вкладки, пасхалка, темы, поворот, приватный режим, session/save).
2. **Pager:** что выбрать для 3 экранов: ViewPager2 (добавить зависимость) / HorizontalScrollView+snap / свой pager на RecyclerView/ViewFlipper; учесть: свайп по горизонтали vs системный back-gesture (edge safe-area 24–32dp), вложенные горизонтальные свайпы (топ-сайты/карусель), сохранение позиции, ленивый inflate соседних страниц (offscreenPageLimit=1), жизненный цикл, доступность (TalkBack: «Страница 1 из 3»), накладные расходы на старте. Дай рекомендованный минимальный вариант (с учётом, что 0.6 — 1.5–2.5 дня на MVP-1).
3. **Сетка и edit-mode:** RecyclerView + GridLayoutManager + SpanSizeLookup (2 колонки, 1×1/2×1/2×2) или custom; как реализовать drag за ручку (ItemTouchHelper vs ручной long-press/drag), ↑/↓ (a11y), × (у search нет), «+», undo, пустую страницу; как не конфликтовать со скроллом страницы (NestedScroll), с pager-свайпом.
4. **Данные/персист:** `start_layout.json` (version/pages/items/span/params/order); валидация/миграции, атомарная запись (SharedPreferences/файл), приватный режим (не сохранять), синхронизация с существующими top_sites/visits/bookmarks; что делать с текущим «недавно»/плитками (оставить как модули или удалить).
5. **Темы:** как встроить токены Sailor Dark/Paper/Flat/AMOLED сейчас и Neumorphism/Velvet позже; текущие `ThemeHelper`/`Palette`/drawable; где хранить токены виджетов; неоновые/скан-линии темы — позже.
6. **Пасхалка:** `PlaceholderEgg` работает с `start_search` и `urlEditText`; как сохранить при рефакторинге (EditText id, `searchFieldForEgg()`, `clearSearchFocus`, `hideKeyboard`); не сломать сценку на первом запуске.
7. **Перф старта/память:** инфляция 3 страниц, ViewPager2 offscreen, тяжёлые drawable/тени, startup budget; как измерить; что не делать.
8. **Тесты/гейты:** конкретный чек-лист MVP-1 (390×844/320/fontScale 1.3–1.5/1440?; overflowX 0; 48dp; TalkBack; поворот; перезапуск; приватный; 0 FATAL; старт ≤ baseline) + что автоматизировать.
9. **Риски/подводные камни и что НЕ делать в MVP-1**; твоя рекомендация: с чего начать в первый день (порядок шагов).

Отвечай по-русски, конкретно, с именами классов/файлов; если чего-то нет в коде — скажи «нужно проверить» и что именно. Можно предложить альтернативу дизайну, если она дешевле/надёжнее.

---
## `StartPageView.kt` (полностью, 370 строк)
```kotlin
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

    /** Поле поиска стартовой — для пасхалки hint (0.5.10). */
    internal fun searchFieldForEgg(): EditText = searchField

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

```

---
## `start_page.xml` (полностью)
```xml
<?xml version="1.0" encoding="utf-8"?>
<!-- Нативная стартовая страница: поиск, частые сайты, недавно (токены Lucent, тёмная тема). -->
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:background="?attr/lucent_bg"
    android:paddingStart="18dp"
    android:paddingEnd="18dp"
    tools:context=".LadybirdActivity">

    <TextView
        android:id="@+id/start_brand"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="30dp"
        android:text="@string/start_brand"
        android:textColor="?attr/lucent_text"
        android:textSize="30sp"
        android:visibility="gone" />

    <EditText
        android:id="@+id/start_search"
        android:layout_width="match_parent"
        android:layout_height="54dp"
        android:layout_marginTop="34dp"
        android:background="@drawable/start_search_bg"
        android:drawableStart="@drawable/ic_search"
        android:drawablePadding="10dp"
        android:hint="@string/url_edit_default"
        android:imeOptions="actionGo"
        android:inputType="textUri"
        android:autofillHints="url"
        android:paddingStart="16dp"
        android:paddingEnd="16dp"
        android:singleLine="true"
        android:textColor="?attr/lucent_text"
        android:textColorHint="?attr/lucent_dim"
        android:textSize="15sp" />

    <TextView
        android:id="@+id/start_tiles_title"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="28dp"
        android:layout_marginBottom="12dp"
        android:letterSpacing="0.08"
        android:text="@string/start_frequent"
        android:textColor="?attr/lucent_dim"
        android:textSize="11.5sp" />

    <LinearLayout
        android:id="@+id/start_tiles"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical" />

    <TextView
        android:id="@+id/start_recent_title"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="30dp"
        android:layout_marginBottom="12dp"
        android:letterSpacing="0.08"
        android:text="@string/start_recent"
        android:textColor="?attr/lucent_dim"
        android:textSize="11.5sp" />

    <LinearLayout
        android:id="@+id/start_recent"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical" />

</LinearLayout>

```

---
## `LadybirdActivity.kt` — использования `startPage.*` (grep)
```text
UI/Android/src/main/java/tech/tenlux/ladybird/LadybirdActivity.kt:830:        startPage.onSearch = { raw -> navigateToUserInput(raw) }
...:839:        startPage.visibility = View.GONE
...:1385:        startPage.visibility = View.GONE
...:2717:            startPage.visibility = View.GONE
...:3762:        val searchField = startPage.searchFieldForEgg()
...:3789:        val searchField = startPage.searchFieldForEgg()
...:3799:            if (startPage.visibility != View.VISIBLE || !startPage.isShown) return@Runnable
...:4030:            startPage.refresh(visitStore)
...:4057:        startPage.visibility = View.VISIBLE
...:4058:        startPage.refresh(visitStore)
...:4062:        startPage.clearSearchFocus()
...:4081:        startPage.visibility = View.GONE
...:4082:        startPage.hideKeyboard()
...:7380:                startPage.refresh(visitStore)
...:7395:                startPage.refresh(visitStore)
```

---
## `LadybirdActivity.kt` — ключевые куски (onCreate/startPage, showStartPage/hideStartPage, egg-хуки; строки ~515–535, 820–845, 1370–1390, 3785–3840, 4025–4105)
```kotlin
            return
        }
        // 1. Есть куда вернуться в истории страницы — идём назад.
        if (view.canGoBack()) {
            // 0.3.1: уходим с error page — заглушка Secure DNS больше не актуальна.
            clearSecureDnsError(tab)
            view.goBack()
            return
        }
        // 2. История кончилась — возвращаемся на стартовую страницу вкладки, как в мобильных браузерах.
        if (tab != null && !tab.atStartPage) {
            showStartPage(tab)
            return
        }
        // 3. Мы на стартовой: если вкладка не одна — закрываем её.
        if (tabs.size > 1) {
            closeTab(activeIndex)
            return
        }
        // 4. Осталась одна вкладка и она на стартовой — выходим по второму нажатию.
        val now = android.os.SystemClock.elapsedRealtime()
        binding.root.requestFocus()
        urlEditText.clearFocus()

        // Стартовая страница живёт поверх web-view: она нативная и показывается, когда
        // вкладка «дома». Данные для плиток — из локального журнала посещений.
        visitStore = VisitStore(this)
        bookmarksStore = BookmarksStore(this)
        recentlyClosedStore = RecentlyClosedStore(this)
        sessionStore = SessionStore(this)
        startPage = StartPageView(this)
        startPage.onSearch = { raw -> navigateToUserInput(raw) }
        initPlaceholderEgg()
        binding.webViewContainer.addView(
            startPage,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        startPage.visibility = View.GONE

        // 0.3.1: заглушка недоступного Secure DNS (kill-switch). Живёт в контейнере контента,
        // поэтому нижняя панель остаётся доступной; при показе поднимаем её наверх (bringToFront).
        secureDnsErrorView = SecureDnsErrorView(this)
        secureDnsErrorView.onRetry = { retrySecureDnsLoad() }
        secureDnsErrorView.onAllowSystemDns = { allowSystemDnsAndRestart() }
     * стартовую или страницу и запускает отложенную загрузку сохранённого адреса.
     * Инвариант: у активной вкладки webView всегда не null.
     */
    private fun activateTab(tab: TabState) {
        dismissExtensionPopup()
        val recreated = tab.discarded || tab.webView == null
        val web = ensureTabWebView(tab)
        refreshExtensionActions()
        if (tab.atStartPage) {
            tab.needsReloadAfterProcessDeath = false
            showStartPage(tab)
            updateTabsButton()
            syncReaderBar()
            return
        }
        startPage.visibility = View.GONE
        web.visibility = View.VISIBLE
        web.setSystemVisibility(true)
        urlEditText.setText(tab.lastCommittedUrl, TextView.BufferType.EDITABLE)
        urlEditText.clearFocus()
        hideSoftKeyboard()
        cancelPlaceholderEgg()
        val code = appVersionCode()
        if (BrowserPrefs.lastSeenVersionCode(this) == code) return
        val egg = placeholderEgg ?: return
        val searchField = startPage.searchFieldForEgg()
        // isShown здесь ещё нельзя проверять: showStartPage зовут из onCreate, до прикрепления к окну;
        // показ стартовой (visibility) и isShown проверяются в отложенном runnable после первого кадра.
        if (searchField.text.isNotEmpty() || urlEditText.text.isNotEmpty()) return
        if (searchField.hasFocus() || urlEditText.hasFocus()) return
        placeholderEggPending = true
        val runnable = Runnable {
            placeholderEggPending = false
            placeholderEggRunnable = null
            if (isFinishing || isDestroyed) return@Runnable
            if (startPage.visibility != View.VISIBLE || !startPage.isShown) return@Runnable
            if (BrowserPrefs.lastSeenVersionCode(this) == code) return@Runnable
            if (egg.start()) {
                // Записываем версию только после фактического показа — второй запуск сценку не повторит.
                BrowserPrefs.setLastSeenVersionCode(this, code)
                android.util.Log.i("LBSwap", "PLACEHOLDER-EGG: сценка показана (versionCode=$code)")
            }
        }
        placeholderEggRunnable = runnable
        placeholderEggScheduler.postDelayed(runnable, PLACEHOLDER_EGG_DELAY_MS)
    }

    /** Немедленно отменяет сценку (фокус/ввод/onPause/hideStartPage) и возвращает обычный hint. */
    private fun cancelPlaceholderEgg() {
        val wasRunning = placeholderEgg?.isRunning == true
        placeholderEggPending = false
        placeholderEggRunnable?.let { placeholderEggScheduler.removeCallbacks(it) }
        placeholderEggRunnable = null
        placeholderEgg?.cancel()
        if (wasRunning)
            android.util.Log.i("LBSwap", "PLACEHOLDER-EGG: отменена (фокус/ввод/фон/скрытие стартовой)")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        // Поворот/смена конфигурации: активити не пересоздаётся (configChanges в манифесте) и onPause не зовётся,
        // поэтому сценку в hint гасим здесь (гейт «поворот отменяет»).
        cancelPlaceholderEgg()
        super.onConfigurationChanged(newConfig)
    }

    override fun onPause() {
        cancelPlaceholderEgg()
        dismissExtensionPopup()
        ExtensionsBridge.setListener(null)
        isAppInForeground = false
        cancelBottomBarIdleHide()
        // 0.5.7 DNS-NOTIFY: в фоне пробу не гоняем; шторку прячем мгновенно.
        stopDnsNotifyLoop()
        resetDnsAutoRetry("pause")
        if (dnsNotifyDisplayed) {
            dnsNotifyDisplayed = false
            dnsNotifyDrawer?.hide(animate = false)
        android.util.Log.i("LadybirdStart", "favicon сохранена: host=$host path=${file.absolutePath}")
        visitStore.setFavicon(host, file.absolutePath)
        tab.pendingFaviconPng = null
        val active = tabs.getOrNull(activeIndex)
        if (active === tab && tab.atStartPage)
            startPage.refresh(visitStore)
    }

    // ------------------------------------------------------------------
    // Стартовая страница
    // ------------------------------------------------------------------

    /** Показывает стартовую страницу вкладки и прячет её web-view. */
    private fun showStartPage(tab: TabState) {
        tab.atStartPage = true
        // v186: стартовая — не reader-документ; панель читалки прячем.
        tab.readerActive = false
        tab.readerBusy = false
        tab.readerRequestRid = 0
        tab.readerDoc = null
        tab.readerPendingRestore = false
        // Стартовая страница — не страница: старый заголовок в tab strip не показываем.
        tab.pageTitle = ""
        // 0.3.1: на стартовой заглушка Secure DNS не показывается никогда.
        tab.secureDnsError = false
        tab.secureDnsErrorServer = ""
        // B6e: офлайн-заглушка на стартовой тоже не показывается.
        tab.offlineFallback = false
        tab.offlineFallbackUrl = ""
        offlineProbeGeneration += 1
        tab.webView?.visibility = View.GONE
        tab.webView?.setSystemVisibility(false)
        startPage.visibility = View.VISIBLE
        startPage.refresh(visitStore)
        urlEditText.setText("", TextView.BufferType.EDITABLE)
        urlEditText.clearFocus()
        binding.progressBar.finishLoading()
        startPage.clearSearchFocus()
        hideSoftKeyboard()
        binding.root.requestFocus()
        updateTabsButton()
        // 0.3.1: уход на стартовую меняет сохраняемый url вкладки на пустой.
        saveSession()
        syncSecureDnsErrorOverlay()
        // PW-138: стартовая — не страница: прячем пилюлю и забываем формы этой вкладки.
        notifyPasswordActiveTab(tab, "")
        if (tab === tabs.getOrNull(activeIndex))
            syncReaderBar()
        schedulePlaceholderEgg()
    }

    /** Прячет стартовую страницу и возвращает web-view вкладки. */
    private fun hideStartPage(tab: TabState) {
        cancelPlaceholderEgg()
        revealBottomBar()
        tab.atStartPage = false
        startPage.visibility = View.GONE
        startPage.hideKeyboard()
        // Движку сообщаем видимость только про активную вкладку, иначе он начнёт
        // отдавать кадры скрытой вкладке.
        if (tab === tabs.getOrNull(activeIndex)) {
            val web = tab.webView ?: ensureTabWebView(tab)
            web.visibility = View.VISIBLE
            web.setSystemVisibility(true)
        }
    }

    // ------------------------------------------------------------------
    // 0.3.1: заглушка «Secure DNS недоступен» (kill-switch)
    // ------------------------------------------------------------------

    /** Kill-switch активен: выбран custom DNS и выключен fallback на системный DNS. */
    // ------------------------------------------------------------------
    // 0.5.7 DNS-NOTIFY: верхняя E-flared шторка «Secure DNS недоступен»
    // ------------------------------------------------------------------
    // Проактивно (в foreground, только при custom DNS + kill-switch) проверяем доступность настроенного
    // DoH/DoT-сервера (DnsFailureSupport.probeServerReachable, ≤2.5 с, фоновый поток с BACKGROUND-приоритетом).
    // 2 фейла подряд → шторка; успех → авто-скрытие.
    // vc49 (x500, QA: DNS-probe раз в 15 с ронял WebGL x500 104→~90, при dns-notify.flag=0 — 103.8):
    //   * здоровое состояние (streak==0, шторки нет) — проба раз в 60 с, первая через 5 с после onResume;
    //   * streak>0 или шторка показана — проба раз в 5 с (быстро дожидаемся 2-го фейла/восстановления);

```
