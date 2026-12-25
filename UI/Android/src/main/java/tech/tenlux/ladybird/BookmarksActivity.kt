/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * B5: экран «Закладки» — локальный импорт/экспорт без облака.
 *
 * Вход только из настроек и шторки закладок браузера (exported=false). Экспорт — через
 * системный SAF (ACTION_CREATE_DOCUMENT) в JSON v1 (родной формат Limes, без потерь) или
 * Netscape HTML (совместим с другими браузерами). Импорт — через ACTION_OPEN_DOCUMENT:
 * формат определяется по содержимому (JSON v1 или Netscape HTML), записи проверяются
 * (только http/https, лимиты 5 МБ / 10 000), затем при непустом хранилище предлагается
 * «Объединить» (текущие остаются, новые добавляются, названия существующих обновляются)
 * или «Заменить всё» (с отдельным подтверждением). Запись в хранилище — одна операция
 * replaceAll уже после успешного разбора и слияния; при ошибке файла/формата ничего не меняется.
 * Сетевых запросов и облачной синхронизации нет; файл сохраняется в выбранное пользователем
 * место через SAF. Копия файла остаётся на устройстве/в выбранном облачном диске — это выбор
 * пользователя в системном пикере, приложение само никуда не отправляет данные.
 *
 * W1 (0.5.2): меню действий на карточке («⋮» или long-press): Открыть / Изменить / Переместить
 * вверх / вниз / Удалить. Клик по карточке — открыть закладку в новой вкладке браузера.
 * Редактирование — шторка LucentDialogs.formSheet (Название + URL): только http/https, без схемы
 * добавляется https://, javascript:/file:/data: отклоняются, дубль URL запрещён, пустое название
 * заменяется URL. Перемещение нормализует order (0..n-1) и сохраняется в SharedPreferences;
 * старые записи без order идут по addedAt desc; JSON-экспорт несёт необязательный order.
 *
 * W2 (0.5.2): живой поиск по закладкам — поле «Поиск по закладкам» над списком (иконка ic_search,
 * кнопка очистки ×, IME Search закрывает клавиатуру). Фильтр по title и URL без учёта регистра
 * (в т.ч. RU, ё=е), несколько слов — все слова должны найтись в названии или адресе. При пустом
 * результате показывается «Ничего не найдено» (не путать с «Закладок пока нет»), счётчик —
 * «Найдено: N из M». Меню/редактирование/удаление/открытие работают на отфильтрованном списке,
 * «Переместить вверх/вниз» — относительно полного списка; импорт/экспорт всегда по всем закладкам.
 */
class BookmarksActivity : Activity() {
    private val palette by lazy { ThemeHelper.palette(this) }
    private lateinit var store: BookmarksStore
    private var countText: TextView? = null
    private var exportButton: TextView? = null
    private var statusText: TextView? = null
    private var listContainer: LinearLayout? = null

    /** W2: строка поиска и текущий запрос (живой фильтр по title/URL; не сохраняется между запусками). */
    private var searchRow: LinearLayout? = null
    private var searchInput: EditText? = null
    private var searchClear: ImageView? = null
    private var query: String = ""

    /** B5: формат незавершённого SAF-экспорта; переживает пересоздание активности. */
    private var pendingExportFormat: BookmarkFormat? = null
    private var lastStatus: String? = null

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(ThemeHelper.wrap(LocaleHelper.wrap(newBase)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeHelper.themeRes(this))
        super.onCreate(savedInstanceState)
        ThemeHelper.applySystemBars(this)
        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg
        store = BookmarksStore(this)
        pendingExportFormat = savedInstanceState?.getString(STATE_PENDING_FORMAT)?.let {
            try {
                BookmarkFormat.valueOf(it)
            } catch (_: Exception) {
                null
            }
        }
        lastStatus = savedInstanceState?.getString(STATE_LAST_STATUS)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
        }
        root.addView(buildTopBar())

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(12))
        }
        content.addView(
            styledText(getString(R.string.bookmarks_manage_hint), 13f, palette.dim).apply {
                setLineSpacing(0f, 1.15f)
                setPadding(0, dp(2), 0, dp(12))
            },
        )

        searchRow = buildSearchRow()
        content.addView(
            searchRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) },
        )

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
        actions.addView(
            buildPrimaryButton(getString(R.string.bookmarks_action_import), R.drawable.ic_download) { launchImportPicker() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) },
        )
        exportButton = buildSecondaryButton(getString(R.string.bookmarks_action_export), R.drawable.ic_upload) { showExportSheet() }
        actions.addView(
            exportButton,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        content.addView(actions)

        statusText = styledText(lastStatus.orEmpty(), 13f, palette.text).apply {
            setLineSpacing(0f, 1.15f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.accentDim)
            }
            visibility = if (lastStatus.isNullOrEmpty()) View.GONE else View.VISIBLE
            setTextIsSelectable(true)
        }
        content.addView(
            statusText,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) },
        )

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(28))
        }
        listContainer = list
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(list, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        content.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingExportFormat?.let { outState.putString(STATE_PENDING_FORMAT, it.name) }
        lastStatus?.let { outState.putString(STATE_LAST_STATUS, it) }
    }

    private fun render() {
        if (isFinishing || isDestroyed) return
        val items = store.all()
        // W2: если закладок нет совсем — поиск не нужен (и старый запрос сбрасываем).
        if (items.isEmpty() && query.isNotEmpty()) {
            query = ""
            searchClear?.visibility = View.GONE
            searchInput?.setText("")
        }
        val searching = query.trim().isNotEmpty()
        val visible = filterBookmarks(items, query)
        countText?.text = if (searching) {
            getString(R.string.bookmarks_search_found, visible.size, items.size)
        } else {
            getString(R.string.bookmarks_count, items.size)
        }
        exportButton?.let { button ->
            val enabled = items.isNotEmpty()
            button.isClickable = enabled
            button.isFocusable = enabled
            button.alpha = if (enabled) 1f else 0.45f
        }
        searchRow?.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        refreshList(items, visible, searching)
    }

    /** W2: живой фильтр по title и URL: без учёта регистра (RU/EN, ё→е), trim; несколько слов — AND. */
    private fun filterBookmarks(items: List<BookmarkItem>, rawQuery: String): List<BookmarkItem> {
        val normalized = normalizeSearchText(rawQuery.trim())
        if (normalized.isEmpty()) return items
        val tokens = normalized.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return items
        return items.filter { bookmark ->
            val haystack = normalizeSearchText(bookmark.title + "\n" + bookmark.url)
            tokens.all { haystack.contains(it) }
        }
    }

    private fun normalizeSearchText(text: String): String = text.lowercase(Locale.ROOT).replace('ё', 'е')

    private fun refreshList(
        items: List<BookmarkItem>,
        visible: List<BookmarkItem> = items,
        searching: Boolean = false,
    ) {
        val container = listContainer ?: return
        if (isFinishing || isDestroyed) return
        container.removeAllViews()
        when {
            items.isEmpty() -> container.addView(buildEmptyState())
            visible.isEmpty() -> container.addView(buildSearchEmptyState())
            else -> for (bookmark in visible)
                container.addView(buildBookmarkCard(bookmark))
        }
    }

    // ---------------------------------------------------------------------------------------
    // Верхняя панель / список
    // ---------------------------------------------------------------------------------------

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(16), dp(8))
            setBackgroundColor(palette.bg)
        }
        bar.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_arrow_back)
                setColorFilter(palette.text)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                alpha = 0.9f
                contentDescription = getString(R.string.bookmarks_back)
                setOnClickListener { finish() }
            },
            LinearLayout.LayoutParams(dp(48), dp(48)),
        )
        bar.addView(
            TextView(this).apply {
                text = getString(R.string.bookmarks_title)
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        countText = TextView(this).apply {
            setTextColor(palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(8), 0, 0, 0)
        }
        bar.addView(countText)
        return bar
    }

    /** W2: строка поиска в стиле полей приложения: иконка, EditText (живой ввод), кнопка очистки ×. */
    private fun buildSearchRow(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(palette.field)
                setStroke(dp(1), palette.line)
            }
            setPadding(dp(10), dp(2), dp(4), dp(2))
        }
        row.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_search)
                setColorFilter(palette.dim)
                contentDescription = null
            },
            LinearLayout.LayoutParams(dp(20), dp(20)),
        )
        val input = EditText(this).apply {
            hint = getString(R.string.bookmarks_search_hint)
            setHintTextColor(palette.dim)
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            background = null
            setPadding(dp(8), dp(10), dp(8), dp(10))
            contentDescription = getString(R.string.bookmarks_search_hint)
            setText(query)
            setSelection(query.length)
        }
        row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val clear = ImageView(this).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(palette.dim)
            setPadding(dp(9), dp(9), dp(9), dp(9))
            contentDescription = getString(R.string.bookmarks_search_clear)
            visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
            setOnClickListener {
                // Очистка: сбросить запрос (TextWatcher сам перерисует полный список) и убрать клавиатуру.
                input.setText("")
                hideKeyboard(input)
            }
        }
        row.addView(clear, LinearLayout.LayoutParams(dp(40), dp(40)))
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val next = s?.toString().orEmpty()
                if (next == query) return
                query = next
                clear.visibility = if (next.isEmpty()) View.GONE else View.VISIBLE
                render()
            }
        })
        input.setOnEditorActionListener { view, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard(view)
                true
            } else {
                false
            }
        }
        searchInput = input
        searchClear = clear
        return row
    }

    private fun hideKeyboard(view: View) {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    /** W2: пустое состояние поиска — «Ничего не найдено» (отличается от «Закладок пока нет»). */
    private fun buildSearchEmptyState(): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(36), dp(20), dp(20))
        }
        column.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_search)
                setColorFilter(palette.dim)
                alpha = 0.7f
            },
            LinearLayout.LayoutParams(dp(44), dp(44)),
        )
        column.addView(
            styledText(getString(R.string.bookmarks_search_empty), 17f, palette.text, bold = true, gravity = Gravity.CENTER).apply {
                setPadding(0, dp(12), 0, dp(6))
            },
        )
        column.addView(
            styledText(getString(R.string.bookmarks_search_empty_body), 13f, palette.dim, gravity = Gravity.CENTER).apply {
                setLineSpacing(0f, 1.15f)
            },
        )
        return column
    }

    private fun buildEmptyState(): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(36), dp(20), dp(20))
        }
        column.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_bookmarks)
                setColorFilter(palette.dim)
                alpha = 0.7f
            },
            LinearLayout.LayoutParams(dp(48), dp(48)),
        )
        column.addView(
            styledText(getString(R.string.bookmarks_empty), 17f, palette.text, bold = true, gravity = Gravity.CENTER).apply {
                setPadding(0, dp(12), 0, dp(6))
            },
        )
        column.addView(
            styledText(getString(R.string.bookmarks_empty_body), 13f, palette.dim, gravity = Gravity.CENTER).apply {
                setLineSpacing(0f, 1.15f)
            },
        )
        return column
    }

    private fun buildBookmarkCard(bookmark: BookmarkItem): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(4), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(
            styledText(bookmark.title, 15f, palette.text, bold = true).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        texts.addView(
            styledText(bookmark.url, 12f, palette.dim).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(0, dp(3), 0, 0)
            },
        )
        card.setOnClickListener { openBookmark(bookmark) }
        card.setOnLongClickListener {
            showBookmarkMenu(bookmark)
            true
        }
        card.addView(texts)
        // W1: кнопка «⋮» открывает меню действий (Открыть / Изменить / Переместить вверх/вниз / Удалить).
        card.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_dots)
                setColorFilter(palette.dim)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                contentDescription = getString(R.string.bookmarks_actions)
                setOnClickListener { showBookmarkMenu(bookmark) }
            },
            LinearLayout.LayoutParams(dp(46), dp(46)),
        )
        return card
    }

    // ---------------------------------------------------------------------------------------
    // W1: меню действий, редактирование, перемещение, открытие
    // ---------------------------------------------------------------------------------------

    /** W1: шторка действий для закладки; «вверх/вниз» недоступны на краях списка. */
    private fun showBookmarkMenu(bookmark: BookmarkItem) {
        val items = store.all()
        val index = items.indexOfFirst { it.url == bookmark.url }
        if (index < 0) {
            render()
            return
        }
        LucentDialogs.sheet(
            this,
            bookmark.title,
            listOf(
                LucentDialogs.Item(
                    getString(R.string.bookmark_action_open),
                    subtitle = bookmark.url,
                    iconRes = R.drawable.ic_globe,
                    accent = true,
                ),
                LucentDialogs.Item(getString(R.string.bookmark_action_edit), iconRes = R.drawable.ic_edit),
                LucentDialogs.Item(
                    getString(R.string.bookmark_action_move_up),
                    iconRes = R.drawable.ic_arrow_up,
                    enabled = index > 0,
                ),
                LucentDialogs.Item(
                    getString(R.string.bookmark_action_move_down),
                    iconRes = R.drawable.ic_arrow_down,
                    enabled = index < items.size - 1,
                ),
                LucentDialogs.Item(getString(R.string.action_delete), iconRes = R.drawable.ic_delete),
                LucentDialogs.Item(getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
        ) { picked ->
            when (picked) {
                0 -> openBookmark(bookmark)
                1 -> showEditSheet(bookmark)
                2 -> if (store.move(bookmark.url, up = true)) render()
                3 -> if (store.move(bookmark.url, up = false)) render()
                4 -> confirmRemove(bookmark)
            }
        }
    }

    /** W1: открывает закладку в браузере (новая вкладка) и закрывает экран закладок. */
    private fun openBookmark(bookmark: BookmarkItem) {
        if (isFinishing || isDestroyed) return
        try {
            startActivity(
                Intent(this, LadybirdActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                    data = Uri.parse(bookmark.url)
                    putExtra(LadybirdActivity.EXTRA_OPEN_URL_NEW_TAB, true)
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                },
            )
            finish()
        } catch (e: Exception) {
            toast(getString(R.string.bookmark_open_failed))
        }
    }

    /**
     * W1: шторка редактирования «Название» + «URL». Валидация: URL не пустой, только http/https
     * (без схемы добавляется https://; javascript:/file:/data: и прочие схемы отклоняются),
     * дубль URL среди других закладок запрещён; пустое название заменяется на URL. Ошибка
     * показывается в самой шторке, введённые значения сохраняются; при успехе — update, refresh, тост.
     */
    private fun showEditSheet(bookmark: BookmarkItem) {
        LucentDialogs.formSheet(
            this,
            getString(R.string.bookmark_edit_title),
            listOf(
                LucentDialogs.Field(
                    label = getString(R.string.bookmark_edit_name),
                    hint = getString(R.string.bookmark_edit_name_hint),
                    value = bookmark.title,
                ),
                LucentDialogs.Field(
                    label = getString(R.string.bookmark_edit_url),
                    hint = getString(R.string.bookmark_edit_url_hint),
                    value = bookmark.url,
                    uri = true,
                ),
            ),
            getString(R.string.bookmark_edit_save),
        ) { values ->
            val rawTitle = values.getOrNull(0).orEmpty()
            val rawUrl = values.getOrNull(1).orEmpty()
            if (rawUrl.isBlank())
                return@formSheet getString(R.string.bookmark_edit_invalid_url)
            val url = BookmarkTransfer.normalizeUserUrl(rawUrl)
                ?: return@formSheet getString(R.string.bookmark_edit_invalid_url)
            val title = BookmarkTransfer.sanitizeTitle(rawTitle).ifEmpty { url }
            if (url != bookmark.url && store.all().any { it.url == url })
                return@formSheet getString(R.string.bookmark_edit_duplicate)
            when (store.update(bookmark.url, title, url)) {
                BookmarksStore.UpdateResult.UPDATED -> {
                    render()
                    toast(getString(R.string.bookmark_updated))
                    null
                }
                BookmarksStore.UpdateResult.DUPLICATE_URL -> getString(R.string.bookmark_edit_duplicate)
                BookmarksStore.UpdateResult.NOT_FOUND -> {
                    render()
                    toast(getString(R.string.bookmark_edit_not_found))
                    null
                }
            }
        }
    }

    private fun confirmRemove(bookmark: BookmarkItem) {
        LucentDialogs.confirm(
            this,
            getString(R.string.bookmark_delete_title),
            bookmark.url,
            getString(R.string.action_delete),
        ) {
            store.remove(bookmark.url)
            render()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Экспорт через SAF
    // ---------------------------------------------------------------------------------------

    private fun showExportSheet() {
        val items = store.all()
        if (items.isEmpty()) {
            toast(getString(R.string.bookmarks_export_empty))
            return
        }
        LucentDialogs.sheet(
            this,
            getString(R.string.bookmarks_export_title),
            listOf(
                LucentDialogs.Item(
                    getString(R.string.bookmarks_export_json),
                    subtitle = getString(R.string.bookmarks_export_json_sub),
                    iconRes = R.drawable.ic_upload,
                    accent = true,
                ),
                LucentDialogs.Item(
                    getString(R.string.bookmarks_export_html),
                    subtitle = getString(R.string.bookmarks_export_html_sub),
                    iconRes = R.drawable.ic_globe,
                ),
                LucentDialogs.Item(getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
            body = getString(R.string.bookmarks_export_note),
        ) { index ->
            when (index) {
                0 -> launchExport(BookmarkFormat.JSON)
                1 -> launchExport(BookmarkFormat.NETSCAPE_HTML)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun launchExport(format: BookmarkFormat) {
        if (isFinishing || isDestroyed) return
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val isJson = format == BookmarkFormat.JSON
        pendingExportFormat = format
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (isJson) "application/json" else "text/html"
            putExtra(Intent.EXTRA_TITLE, "limes-bookmarks-$stamp" + if (isJson) ".json" else ".html")
        }
        try {
            startActivityForResult(intent, REQUEST_EXPORT)
        } catch (e: Exception) {
            pendingExportFormat = null
            toast(getString(R.string.bookmarks_export_failed))
        }
    }

    private fun finishExport(resultCode: Int, uri: Uri?) {
        val format = pendingExportFormat
        pendingExportFormat = null
        if (resultCode != RESULT_OK || uri == null || format == null)
            return
        val bookmarks = store.all()
        val text = try {
            when (format) {
                BookmarkFormat.JSON -> BookmarkTransfer.exportJson(bookmarks)
                BookmarkFormat.NETSCAPE_HTML -> BookmarkTransfer.exportNetscapeHtml(bookmarks)
            }
        } catch (e: Exception) {
            toast(getString(R.string.bookmarks_export_failed))
            return
        }
        try {
            val stream = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("openOutputStream returned null")
            stream.use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val message = getString(R.string.bookmarks_export_done, bookmarks.size)
            showStatus(message)
            toast(message)
        } catch (e: Exception) {
            toast(getString(R.string.bookmarks_export_failed))
        }
    }

    // ---------------------------------------------------------------------------------------
    // Импорт через SAF
    // ---------------------------------------------------------------------------------------

    @Suppress("DEPRECATION")
    private fun launchImportPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/json", "text/html", "application/xhtml+xml", "text/plain", "application/octet-stream"),
            )
        }
        try {
            startActivityForResult(intent, REQUEST_IMPORT)
        } catch (e: Exception) {
            toast(getString(R.string.bookmarks_import_failed, e.javaClass.simpleName))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_EXPORT -> finishExport(resultCode, data?.data)
            REQUEST_IMPORT -> {
                val uri = data?.data
                if (resultCode != RESULT_OK || uri == null)
                    return
                handleImportFile(uri)
            }
        }
    }

    private fun handleImportFile(uri: Uri) {
        val text = try {
            readImportFile(uri)
        } catch (e: BookmarkImportException) {
            toast(importErrorText(e))
            return
        } catch (e: Exception) {
            toast(getString(R.string.bookmarks_import_failed, e.message ?: e.javaClass.simpleName))
            return
        }
        val parsed = try {
            BookmarkTransfer.parse(text)
        } catch (e: BookmarkImportException) {
            toast(importErrorText(e))
            return
        } catch (e: Exception) {
            toast(getString(R.string.bookmarks_import_failed, e.message ?: e.javaClass.simpleName))
            return
        }
        if (parsed.items.isEmpty()) {
            toast(
                if (parsed.issues.isNotEmpty())
                    getString(R.string.bookmarks_import_nothing_valid, parsed.issues.size)
                else
                    getString(R.string.bookmarks_import_empty_file),
            )
            return
        }
        val existing = store.all()
        if (existing.isEmpty()) {
            applyImport(parsed, existing, BookmarkMergeMode.MERGE)
            return
        }
        showImportModeSheet(parsed, existing)
    }

    /** Читает выбранный файл, но не больше MAX_IMPORT_BYTES (5 МБ): больше — ImportTooLarge. */
    private fun readImportFile(uri: Uri): String {
        val input = contentResolver.openInputStream(uri) ?: throw IOException("openInputStream returned null")
        val bytes = input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > BookmarkTransfer.MAX_IMPORT_BYTES) {
                    throw BookmarkImportException(
                        BookmarkImportError.TOO_LARGE,
                        "${BookmarkTransfer.MAX_IMPORT_BYTES / 1024} KB",
                    )
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun showImportModeSheet(parsed: ParsedBookmarks, existing: List<BookmarkItem>) {
        LucentDialogs.sheet(
            this,
            getString(R.string.bookmarks_import_title),
            listOf(
                LucentDialogs.Item(
                    getString(R.string.bookmarks_import_merge),
                    subtitle = getString(R.string.bookmarks_import_merge_sub),
                    iconRes = R.drawable.ic_check_circle,
                    accent = true,
                ),
                LucentDialogs.Item(
                    getString(R.string.bookmarks_import_replace),
                    subtitle = getString(R.string.bookmarks_import_replace_sub),
                    iconRes = R.drawable.ic_warning,
                ),
                LucentDialogs.Item(getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
            body = getString(R.string.bookmarks_import_found, parsed.items.size, existing.size),
        ) { index ->
            when (index) {
                0 -> applyImport(parsed, existing, BookmarkMergeMode.MERGE)
                1 -> confirmReplace(parsed, existing)
            }
        }
    }

    /**
     * REPLACE удаляет текущие закладки — только после отдельного подтверждения.
     * Текст предупреждения передаём как body шторки (полностью, без обрезки в одну строку),
     * а не как subtitle строки confirm.
     */
    private fun confirmReplace(parsed: ParsedBookmarks, existing: List<BookmarkItem>) {
        LucentDialogs.sheet(
            this,
            getString(R.string.bookmarks_replace_confirm_title),
            listOf(
                LucentDialogs.Item(
                    getString(R.string.bookmarks_import_replace),
                    iconRes = R.drawable.ic_check_circle,
                    accent = true,
                ),
                LucentDialogs.Item(getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
            body = getString(R.string.bookmarks_replace_confirm_message, existing.size, parsed.items.size),
        ) { index ->
            if (index == 0)
                applyImport(parsed, existing, BookmarkMergeMode.REPLACE)
        }
    }

    /** Считает слияние и пишет новую базу одной операцией; при исключении хранилище не тронуто. */
    private fun applyImport(parsed: ParsedBookmarks, existing: List<BookmarkItem>, mode: BookmarkMergeMode) {
        val merged = try {
            BookmarkTransfer.merge(existing, parsed.items, mode)
        } catch (e: Exception) {
            toast(getString(R.string.bookmarks_import_failed, e.message ?: e.javaClass.simpleName))
            return
        }
        try {
            store.replaceAll(merged.bookmarks)
        } catch (e: Exception) {
            toast(getString(R.string.bookmarks_import_failed, e.message ?: e.javaClass.simpleName))
            return
        }
        val invalid = parsed.issues.count { it.reason != BookmarkIssueReason.DUPLICATE_IN_FILE }
        val duplicatesInFile = parsed.issues.count { it.reason == BookmarkIssueReason.DUPLICATE_IN_FILE } +
            merged.issues.count { it.reason == BookmarkIssueReason.DUPLICATE_IN_FILE }
        val alreadyPresent = merged.issues.count { it.reason == BookmarkIssueReason.ALREADY_PRESENT }
        val skipped = invalid + duplicatesInFile + alreadyPresent
        var message = getString(R.string.bookmarks_import_done, merged.added, merged.updated, skipped)
        if (skipped > 0)
            message += "\n" + getString(R.string.bookmarks_import_skipped_detail, invalid, duplicatesInFile, alreadyPresent)
        showStatus(message)
        toast(getString(R.string.bookmarks_import_done, merged.added, merged.updated, skipped))
        render()
    }

    private fun importErrorText(error: BookmarkImportException): String = when (error.reason) {
        BookmarkImportError.UNSUPPORTED_FORMAT -> getString(R.string.bookmarks_import_unsupported)
        BookmarkImportError.NEWER_VERSION -> getString(R.string.bookmarks_import_newer, error.detail ?: "?")
        BookmarkImportError.TOO_LARGE, BookmarkImportError.TOO_MANY_ENTRIES -> getString(R.string.bookmarks_import_too_large)
        BookmarkImportError.CORRUPT -> getString(R.string.bookmarks_import_corrupt)
    }

    private fun showStatus(message: String) {
        lastStatus = message
        statusText?.let { view ->
            view.text = message
            view.visibility = View.VISIBLE
        }
    }

    // ---------------------------------------------------------------------------------------
    // Мелкие UI-хелперы (в стиле PasswordsActivity/SettingsActivity)
    // ---------------------------------------------------------------------------------------

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun styledText(
        text: String,
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
        gravity: Int = Gravity.START,
    ): TextView = TextView(this).apply {
        this.text = text
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        this.gravity = gravity
    }

    private fun buildPrimaryButton(label: String, iconRes: Int?, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(palette.onAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(palette.accent)
            }
            if (iconRes != null) setLeadingIcon(iconRes, palette.onAccent)
            isClickable = true
            isFocusable = true
            contentDescription = label
            setOnClickListener { onClick() }
        }

    private fun buildSecondaryButton(label: String, iconRes: Int?, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            if (iconRes != null) setLeadingIcon(iconRes, palette.accent, 14, 4)
            isClickable = true
            isFocusable = true
            contentDescription = label
            setOnClickListener { onClick() }
        }

    private fun TextView.setLeadingIcon(iconRes: Int, tint: Int, sizeDp: Int = 16, gapDp: Int = 6) {
        val icon = resources.getDrawable(iconRes, theme).mutate()
        val size = dp(sizeDp)
        icon.setBounds(0, 0, size, size)
        icon.setTint(tint)
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = dp(gapDp)
    }

    private fun toast(message: String) {
        if (isFinishing || isDestroyed) return
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REQUEST_EXPORT = 4201
        private const val REQUEST_IMPORT = 4202
        private const val STATE_PENDING_FORMAT = "pending_export_format"
        private const val STATE_LAST_STATUS = "last_status"
    }
}
