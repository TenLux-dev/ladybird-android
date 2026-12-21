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
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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
 */
class BookmarksActivity : Activity() {
    private val palette by lazy { ThemeHelper.palette(this) }
    private lateinit var store: BookmarksStore
    private var countText: TextView? = null
    private var exportButton: TextView? = null
    private var statusText: TextView? = null
    private var listContainer: LinearLayout? = null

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
        countText?.text = getString(R.string.bookmarks_count, items.size)
        exportButton?.let { button ->
            val enabled = items.isNotEmpty()
            button.isClickable = enabled
            button.isFocusable = enabled
            button.alpha = if (enabled) 1f else 0.45f
        }
        refreshList(items)
    }

    private fun refreshList(items: List<BookmarkItem> = store.all()) {
        val container = listContainer ?: return
        if (isFinishing || isDestroyed) return
        container.removeAllViews()
        if (items.isEmpty()) {
            container.addView(buildEmptyState())
        } else {
            for (bookmark in items)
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
        card.addView(texts)
        card.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_delete)
                setColorFilter(palette.dim)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                contentDescription = getString(R.string.bookmark_delete_title)
                setOnClickListener { confirmRemove(bookmark) }
            },
            LinearLayout.LayoutParams(dp(46), dp(46)),
        )
        return card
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
