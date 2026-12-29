/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Полноэкранный экран настроек в стиле Lucent: секции с карточками и строками.
 * Раньше настройки были одной «шторкой» из трёх пунктов.
 */
class SettingsActivity : Activity() {
    private lateinit var visitStore: VisitStore
    private lateinit var body: LinearLayout
    // 0.2.6: дев-режим — 5 тапов по версии открывают тумблеры WebGL/GPU.
    private var versionTaps = 0
    private var lastVersionTapAt = 0L
    // 0.6: компактные настройки — 8 групп-аккордеонов + поиск (вариант B).
    private var compactMode = false
    // Скрытый дев-вход ×5: после него внизу появляется группа «Для разработчиков».
    private var devUnlocked = false
    private var query = ""
    private lateinit var searchBox: EditText
    private lateinit var searchClear: ImageButton
    private val collapsedGroups = mutableSetOf<String>()

    private val colorBg by lazy { ThemeHelper.palette(this).bg }
    private val colorCard by lazy { ThemeHelper.palette(this).sheet }
    private val colorLine by lazy { ThemeHelper.palette(this).line }
    private val colorText by lazy { ThemeHelper.palette(this).text }
    private val colorDim by lazy { ThemeHelper.palette(this).dim }
    private val colorAccent by lazy { ThemeHelper.palette(this).accent }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(ThemeHelper.wrap(LocaleHelper.wrap(newBase)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        android.util.Log.w("Ladybird", "THEME-DIAG: режим=${ThemeHelper.mode(this)} uiMode=${resources.configuration.uiMode} ночь=${resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK} цвет_фона=0x${Integer.toHexString(colorBg)}")

        setTheme(ThemeHelper.themeRes(this))
        super.onCreate(savedInstanceState)
        ThemeHelper.applySystemBars(this)
        window.statusBarColor = colorBg
        window.navigationBarColor = colorBg
        visitStore = VisitStore(this)
        compactMode = isCompactSettingsEnabled()
        if (compactMode) collapsedGroups.addAll(loadCollapsedGroups())

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorBg)
        }

        root.addView(buildTopBar())
        if (compactMode) root.addView(buildSearchBar())

        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(28))
        }
        val scroll = ScrollView(this).apply { addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        rebuild()
    }

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(16), dp(8))
            setBackgroundColor(colorBg)
        }
        val back = ImageView(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            setColorFilter(colorText)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            alpha = 0.9f
            contentDescription = getString(R.string.settings_back)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { finish() }
        }
        bar.addView(back)
        bar.addView(
            TextView(this).apply {
                text = getString(R.string.settings_title)
                setTextColor(colorText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            }
        )
        return bar
    }

    /**
     * 0.6: флаг A/B-отката компактных настроек. По умолчанию ON; файл settings_compact-off.flag в
     * каталоге флагов (devFlagsDir) возвращает старый плоский список (7 секций / 34 строки) без поиска.
     */
    private fun isCompactSettingsEnabled(): Boolean =
        !java.io.File(devFlagsDir(), "settings_compact-off.flag").exists()

    /** 0.6: строка поиска по настройкам. Живёт вне body, поэтому перестройка списка не сбивает фокус. */
    private fun buildSearchBar(): android.view.View {
        val wrap = FrameLayout(this).apply { setPadding(dp(16), dp(2), dp(16), dp(4)) }
        searchBox = EditText(this).apply {
            hint = getString(R.string.settings_search_hint)
            setHintTextColor(colorDim)
            setTextColor(colorText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(dp(16), 0, dp(44), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(ThemeHelper.palette(this@SettingsActivity).field)
                setStroke(dp(1), colorLine)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val text = s?.toString() ?: ""
                    if (text == query) return
                    query = text
                    if (::searchClear.isInitialized) searchClear.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
                    rebuild()
                }
            })
        }
        wrap.addView(searchBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))
        searchClear = ImageButton(this).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(colorDim)
            background = null
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = getString(R.string.settings_search_clear)
            visibility = View.GONE
            setOnClickListener {
                // query сбросит afterTextChanged (text "" != query) — он же перестроит список;
                // если сбросить query здесь заранее, afterTextChanged решит, что ничего не изменилось.
                searchBox.setText("")
                visibility = View.GONE
            }
        }
        wrap.addView(
            searchClear,
            FrameLayout.LayoutParams(dp(44), dp(44), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(1) },
        )
        return wrap
    }

    // B7-lang: подписка на статусы языковых пакетов, чтобы подпись «Языки» была актуальной.
    private val translateStatusListener: (String, TranslateEngine.Status) -> Unit = { _, _ ->
        runOnUiThread {
            if (!isFinishing && !isDestroyed && ::body.isInitialized) rebuild()
        }
    }

    override fun onStart() {
        super.onStart()
        TranslateEngine.addListener(translateStatusListener)
        TranslateEngine.refresh(this)
    }

    override fun onStop() {
        super.onStop()
        TranslateEngine.removeListener(translateStatusListener)
    }

    // ==================================================================
    // 0.6: компактные настройки — 8 групп-аккордеонов + поиск (вариант B).
    // Флаг отката: settings_compact-off.flag → старый плоский список (rebuildFlat).
    // Все 34 прежние строки на месте: 30 строк в группах + 4 инфо-строки в диалоге
    // «О движке» (бренд, движок, пакет, неофициальная сборка); «Эфир» — новая строка-ярлык.
    // ==================================================================

    private fun rebuild() {
        body.removeAllViews()
        if (!compactMode) {
            rebuildFlat()
            return
        }
        rebuildCompact()
    }

    /** Откат (settings_compact-off.flag): прежний плоский список — 7 секций / 34 строки. */
    private fun rebuildFlat() {
        body.addView(section(getString(R.string.settings_section_search)))
        body.addView(buildRow(RowId.SEARCH_ENGINE))

        body.addView(section(getString(R.string.settings_section_view)))
        for (id in listOf(
            RowId.START_PAGE, RowId.LANGUAGES, RowId.THEME, RowId.ACCENT,
            RowId.SITE_VERSION, RowId.GPU_COMPOSITOR, RowId.DISCARD_TABS,
        )) body.addView(buildRow(id))

        body.addView(section(getString(R.string.settings_section_reader)))
        for (id in listOf(RowId.READER_FONT, RowId.READER_THEME)) body.addView(buildRow(id))

        body.addView(section(getString(R.string.settings_section_privacy)))
        for (id in listOf(
            RowId.ADBLOCK, RowId.EXTENSIONS, RowId.SITE_PERMISSIONS, RowId.PASSWORDS, RowId.BOOKMARKS,
            RowId.PASSWORD_SOURCE, RowId.FORCE_DARK, RowId.GPC, RowId.AUTOPLAY, RowId.SECURE_DNS, RowId.DNS_FALLBACK,
        )) body.addView(buildRow(id))

        body.addView(section(getString(R.string.settings_section_downloads)))
        body.addView(buildRow(RowId.DOWNLOAD_THREADS))

        body.addView(section(getString(R.string.settings_section_data)))
        body.addView(buildRow(RowId.CLEAR_HISTORY))

        body.addView(section(getString(R.string.settings_section_about)))
        body.addView(buildRow(RowId.BRAND))
        body.addView(buildRow(RowId.VERSION))
        body.addView(buildRow(RowId.PACKAGE))
        body.addView(buildRow(RowId.ENGINE))
        body.addView(buildRow(RowId.UNOFFICIAL))
        body.addView(buildRow(RowId.DEFAULT_BROWSER))
        body.addView(buildRow(RowId.DIAGNOSTICS))
        if (LucentDialogs.isTranssion()) body.addView(buildRow(RowId.BG_WORK))
        if (!BuildConfig.IZZY_BUILD) body.addView(buildRow(RowId.UPDATES))
        body.addView(buildRow(RowId.FEEDBACK))
        body.addView(buildRow(RowId.SOURCE_CODE))
    }

    /** Идентификаторы строк настроек: одна фабрика на строку для обоих видов (компактный и плоский). */
    private enum class RowId {
        SEARCH_ENGINE, START_PAGE, LANGUAGES, THEME, ACCENT, SITE_VERSION, GPU_COMPOSITOR, DISCARD_TABS,
        READER_FONT, READER_THEME,
        ADBLOCK, EXTENSIONS, SITE_PERMISSIONS, PASSWORDS, BOOKMARKS, PASSWORD_SOURCE, FORCE_DARK, GPC, AUTOPLAY,
        SECURE_DNS, DNS_FALLBACK,
        DOWNLOAD_THREADS, CLEAR_HISTORY,
        BRAND, VERSION, PACKAGE, ENGINE, UNOFFICIAL, ABOUT_ENGINE, DEFAULT_BROWSER, DIAGNOSTICS, BG_WORK,
        UPDATES, FEEDBACK, SOURCE_CODE, RADIO,
        DEV_WEBGL, DEV_GPU, DEV_SANDBOX, DEV_GPU_RESET, DEV_SANDBOX_PANEL, DEV_SANDBOX_COUNT,
    }

    /** Группа компактного экрана: key — для персиста свёрнутости, summary — строка состояния у закрытой. */
    private data class CompactGroup(
        val key: String,
        val title: String,
        val summary: String = "",
        val alwaysOpen: Boolean = false,
        val rows: List<RowId>,
    )

    /** 0.6: свёрнутые по умолчанию группы (кроме «Часто используемых»). */
    private fun defaultCollapsedGroups(): Set<String> = setOf(
        "appearance", "tabs_reading", "privacy", "data", "browser", "about", "developer",
    )

    /**
     * Свёрнутые группы: источник правды — новый top-level ключ `settingsCollapsedGroups` в Settings.json
     * (отсутствие ключа = дефолт). Движок переписывает Settings.json своим serialize_json() и незнакомый
     * ключ теряет, поэтому держим зеркало в SharedPreferences (BrowserPrefs): если в JSON ключа нет, а
     * зеркало есть — возвращаем его и сразу восстанавливаем ключ в Settings.json.
     */
    private fun loadCollapsedGroups(): Set<String> {
        val fromJson = EngineSettings.settingsCollapsedGroups(this)
        val mirror = BrowserPrefs.settingsCollapsedGroups(this)
        if (fromJson == null && mirror != null) {
            EngineSettings.setSettingsCollapsedGroups(this, mirror)
        } else if (fromJson != null && mirror != fromJson) {
            BrowserPrefs.setSettingsCollapsedGroups(this, fromJson)
        }
        return fromJson ?: mirror ?: defaultCollapsedGroups()
    }

    private fun saveCollapsedGroups() {
        EngineSettings.setSettingsCollapsedGroups(this, collapsedGroups)
        BrowserPrefs.setSettingsCollapsedGroups(this, collapsedGroups)
    }

    /** Группы компактного экрана. «Часто используемые» всегда открыта; условные строки — внутри своих групп. */
    private fun buildCompactGroups(): List<CompactGroup> {
        val groups = ArrayList<CompactGroup>()
        groups.add(
            CompactGroup(
                key = "frequent",
                title = getString(R.string.settings_group_frequent),
                alwaysOpen = true,
                rows = listOf(RowId.THEME, RowId.START_PAGE, RowId.SECURE_DNS, RowId.LANGUAGES),
            )
        )
        groups.add(
            CompactGroup(
                key = "appearance",
                title = getString(R.string.settings_group_appearance),
                summary = "${themeSubtitle()} · ${accentSubtitle()}",
                rows = listOf(RowId.ACCENT, RowId.SEARCH_ENGINE, RowId.SITE_VERSION, RowId.GPU_COMPOSITOR),
            )
        )
        groups.add(
            CompactGroup(
                key = "tabs_reading",
                title = getString(R.string.settings_group_tabs_reading),
                summary = "${discardTabsLabel()} · ${readerFontSubtitle()} · ${ReaderMode.themeLabel(this, BrowserPrefs.readerTheme(this))}",
                rows = listOf(RowId.DISCARD_TABS, RowId.READER_FONT, RowId.READER_THEME),
            )
        )
        groups.add(
            CompactGroup(
                key = "privacy",
                title = getString(R.string.settings_group_privacy),
                summary = privacySummary(),
                rows = listOf(
                    RowId.ADBLOCK, RowId.EXTENSIONS, RowId.SITE_PERMISSIONS, RowId.PASSWORDS, RowId.PASSWORD_SOURCE,
                    RowId.FORCE_DARK, RowId.GPC, RowId.AUTOPLAY, RowId.DNS_FALLBACK,
                ),
            )
        )
        groups.add(
            CompactGroup(
                key = "data",
                title = getString(R.string.settings_group_data),
                summary = dataSummary(),
                rows = listOf(RowId.BOOKMARKS, RowId.DOWNLOAD_THREADS, RowId.CLEAR_HISTORY),
            )
        )
        val browserRows = ArrayList<RowId>()
        browserRows.add(RowId.RADIO)
        browserRows.add(RowId.DEFAULT_BROWSER)
        browserRows.add(RowId.DIAGNOSTICS)
        if (LucentDialogs.isTranssion()) browserRows.add(RowId.BG_WORK)
        if (!BuildConfig.IZZY_BUILD) browserRows.add(RowId.UPDATES)
        browserRows.add(RowId.FEEDBACK)
        browserRows.add(RowId.SOURCE_CODE)
        groups.add(
            CompactGroup(
                key = "browser",
                title = getString(R.string.settings_group_browser),
                summary = browserSummary(),
                rows = browserRows,
            )
        )
        groups.add(
            CompactGroup(
                key = "about",
                title = getString(R.string.settings_group_about),
                summary = "${getString(R.string.settings_version)} ${versionSubtitle()}",
                rows = listOf(RowId.VERSION, RowId.ABOUT_ENGINE),
            )
        )
        // «Для разработчиков» появляется только после скрытого входа ×5 по «Версия» (шторка ×5 работает как раньше).
        if (devUnlocked) {
            groups.add(
                CompactGroup(
                    key = "developer",
                    title = getString(R.string.settings_group_developer),
                    summary = developerSummary(),
                    rows = listOf(
                        RowId.DEV_WEBGL, RowId.DEV_GPU, RowId.DEV_SANDBOX, RowId.DEV_SANDBOX_COUNT,
                        RowId.DEV_GPU_RESET, RowId.DEV_SANDBOX_PANEL,
                    ),
                )
            )
        }
        return groups
    }

    private fun rebuildCompact() {
        val q = query.trim().lowercase()
        val searching = q.isNotEmpty()
        val tokens = if (searching) q.split(Regex("\\s+")).filter { it.isNotEmpty() } else emptyList()
        val built = HashMap<RowId, LinearLayout>()
        fun viewFor(id: RowId): LinearLayout = built.getOrPut(id) { buildRow(id) }
        fun rowMatches(id: RowId): Boolean {
            val v = viewFor(id)
            val hay = ((v.contentDescription?.toString().orEmpty()) + " " + aliasesFor(id)).lowercase()
            return tokens.all { hay.contains(it) }
        }
        fun groupMatches(g: CompactGroup): Boolean {
            val hay = (g.title + " " + groupAliases(g.key)).lowercase()
            return tokens.all { hay.contains(it) }
        }

        var rowsShown = 0
        var groupsShown = 0
        for (g in buildCompactGroups()) {
            val groupHit = searching && groupMatches(g)
            val shownRows: List<RowId> = when {
                !searching -> g.rows
                groupHit -> g.rows
                else -> g.rows.filter { rowMatches(it) }
            }
            if (searching && shownRows.isEmpty()) continue
            val open = searching || g.alwaysOpen || g.key !in collapsedGroups
            body.addView(groupHeaderView(g, open, searching))
            val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            for (id in shownRows) {
                content.addView(viewFor(id))
                rowsShown++
            }
            content.visibility = if (open) View.VISIBLE else View.GONE
            body.addView(content)
            groupsShown++
        }
        if (searching && groupsShown == 0) body.addView(searchEmptyView())
        android.util.Log.i(
            "LadybirdSettings",
            "compact: groups=$groupsShown rows=$rowsShown query=\"$q\" collapsed=${collapsedGroups.sorted()}",
        )
    }

    /** Шапка группы-аккордеона: заголовок + шеврон; у закрытой — сводка состояния. «Часто используемые» не сворачивается. */
    private fun groupHeaderView(g: CompactGroup, open: Boolean, searching: Boolean): LinearLayout {
        val state = getString(if (open) R.string.settings_group_state_expanded else R.string.settings_group_state_collapsed)
        val collapsible = !g.alwaysOpen && !searching
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(14), dp(6), dp(6))
            if (collapsible) {
                isClickable = true
                isFocusable = true
                contentDescription = if (open) "${g.title}, $state" else "${g.title}, ${g.summary}, $state"
                setOnClickListener {
                    if (g.key in collapsedGroups) collapsedGroups.remove(g.key) else collapsedGroups.add(g.key)
                    saveCollapsedGroups()
                    android.util.Log.i(
                        "LadybirdSettings",
                        "group ${g.key} ${if (g.key in collapsedGroups) "collapsed" else "expanded"}",
                    )
                    rebuild()
                }
            } else {
                contentDescription = g.title
            }
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(
            TextView(this).apply {
                text = g.title.uppercase()
                setTextColor(colorDim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                letterSpacing = 0.06f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        if (collapsible) {
            titleRow.addView(
                ImageView(this).apply {
                    setImageResource(R.drawable.ic_arrow_down)
                    setColorFilter(colorDim)
                    rotation = if (open) 180f else 0f
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(2) },
            )
        }
        box.addView(titleRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (collapsible && !open && g.summary.isNotEmpty()) {
            box.addView(
                TextView(this).apply {
                    text = g.summary
                    setTextColor(colorDim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(4), 0, dp(2))
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
        return box
    }

    private fun searchEmptyView(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(20), dp(48), dp(20), dp(24))
        addView(
            ImageView(this@SettingsActivity).apply {
                setImageResource(R.drawable.ic_search)
                setColorFilter(colorDim)
                alpha = 0.7f
            },
            LinearLayout.LayoutParams(dp(44), dp(44)),
        )
        addView(
            TextView(this@SettingsActivity).apply {
                text = getString(R.string.settings_search_empty)
                setTextColor(colorText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, 0)
            },
        )
        addView(
            TextView(this@SettingsActivity).apply {
                text = getString(R.string.settings_search_empty_body)
                setTextColor(colorDim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            },
        )
    }

    // ---- Сводки состояния закрытых групп (те же подписи, что в строках) ----

    private fun privacySummary(): String {
        val on = getString(R.string.settings_summary_on)
        val off = getString(R.string.settings_summary_off)
        val adblock = "AdBlock: " + (if (ContentBlocker.isEnabled(this)) on else off)
        val fallback = "fallback: " + (if (EngineSettings.isDnsFallbackEnabled(this)) on else off)
        return "$adblock · DNS: ${dnsSubtitle()} · $fallback"
    }

    private fun browserSummary(): String {
        val def = if (isDefaultBrowser()) getString(R.string.settings_default_browser_yes) else getString(R.string.settings_default_browser_no)
        return "${SearchEngine.active(this).title} · $def"
    }

    private fun dataSummary(): String =
        "${getString(R.string.settings_history_count, visitStore.frequent(500).size)} · ${getString(R.string.settings_download_threads)}: ${downloadThreadsLabel(BrowserPrefs.downloadThreads(this))}"

    private fun developerSummary(): String {
        val webgl = getString(if (devWebglOff()) R.string.settings_dev_webgl_off else R.string.settings_dev_webgl_on)
        val gpu = getString(if (isGpuCompositorEnabled()) R.string.settings_dev_gpu_on else R.string.settings_dev_gpu_off)
        val sandbox = getString(if (devSandboxOn()) R.string.settings_dev_sandbox_on else R.string.settings_dev_sandbox_off)
        return "$webgl · $gpu · $sandbox"
    }

    // ---- Поиск по настройкам: алиасы RU/EN (ключ — RowId/группа) ----

    private fun groupAliases(key: String): String = when (key) {
        "frequent" -> "часто используемые favorites частое избранное"
        "appearance" -> "вид appearance внешний вид оформление"
        "tabs_reading" -> "вкладки чтение tabs reading читалка"
        "privacy" -> "приватность безопасность privacy security"
        "data" -> "данные data"
        "browser" -> "браузер browser"
        "about" -> "о браузере about"
        "developer" -> "разработчики для разработчиков developer"
        else -> ""
    }

    private fun aliasesFor(id: RowId): String = when (id) {
        RowId.THEME -> "тёмная темная тема темы theme dark light светлая amoled sailor ночь night оформление"
        RowId.ACCENT -> "акцент accent цвет color palette палитра"
        RowId.START_PAGE -> "стартовая start home домашняя страница startpage"
        RowId.SEARCH_ENGINE -> "поиск поисковик search engine google yandex duckduckgo"
        RowId.LANGUAGES -> "язык языки language languages english русский перевод translate локаль locale"
        RowId.SITE_VERSION -> "версия сайта site version desktop мобильная full пк ua user agent"
        RowId.GPU_COMPOSITOR -> "gpu композитор аппаратное ускорение hardware acceleration графика"
        RowId.DISCARD_TABS -> "выгрузка вкладок скролл scroll память memory discard tabs выгружать"
        RowId.READER_FONT -> "читалка шрифт reader font"
        RowId.READER_THEME -> "читалка тема reader theme sepia сепия"
        RowId.ADBLOCK -> "adblock блокировка рекламы реклама tracker трекеры фильтры filters easylist"
        RowId.EXTENSIONS -> "расширения расширение extensions"
        RowId.SITE_PERMISSIONS -> "права сайтов permissions разрешения"
        RowId.PASSWORDS -> "пароли пароль passwords менеджер vault"
        RowId.BOOKMARKS -> "закладки закладка bookmarks"
        RowId.PASSWORD_SOURCE -> "источник паролей пароль tenvault passwords source"
        RowId.FORCE_DARK -> "тёмная темная dark force dark тема сайтов ночь тёмная тема"
        RowId.GPC -> "gpc global privacy control приватность"
        RowId.AUTOPLAY -> "автозапуск autoplay видео звук media"
        RowId.SECURE_DNS -> "dns днс secure dns doh dot adguard hagezi cloudflare google quad9 сервер"
        RowId.DNS_FALLBACK -> "dns днс fallback резервный системный kill-switch"
        RowId.DOWNLOAD_THREADS -> "загрузки потоки download threads скорость speed"
        RowId.CLEAR_HISTORY -> "очистить историю журнал история history clear"
        RowId.VERSION -> "версия version о браузере about сборка build"
        RowId.ABOUT_ENGINE -> "о движке engine ladybird о браузере about пакет package неофициальная сборка"
        RowId.DEFAULT_BROWSER -> "браузер по умолчанию default browser роль"
        RowId.DIAGNOSTICS -> "диагностика diagnostics отчёты краши crash"
        RowId.BG_WORK -> "фоновая работа батарея автозапуск battery background"
        RowId.UPDATES -> "обновления обновить update"
        RowId.FEEDBACK -> "обратная связь feedback баг bug vk"
        RowId.SOURCE_CODE -> "исходный код source code github"
        RowId.RADIO -> "эфир радио radio ether"
        RowId.DEV_WEBGL -> "webgl разработчик developer"
        RowId.DEV_GPU -> "gpu композитор разработчик developer"
        RowId.DEV_SANDBOX -> "песочница sandbox разработчик developer"
        RowId.DEV_GPU_RESET -> "gpu сброс reset разработчик developer"
        RowId.DEV_SANDBOX_PANEL -> "песочница sandbox панель panel разработчик developer"
        RowId.DEV_SANDBOX_COUNT -> "песочница sandbox подсчёт счётчик count разработчик developer"
        else -> ""
    }

    // ---- Фабрика строк: одна на строку, используется и компактным, и плоским видом ----

    private fun buildRow(id: RowId): LinearLayout = when (id) {
        RowId.SEARCH_ENGINE -> row(
            title = getString(R.string.settings_search_engine),
            subtitle = SearchEngine.active(this).title,
            iconRes = R.drawable.ic_search,
        ) { showSearchEngineSheet() }

        RowId.START_PAGE -> row(
            title = getString(R.string.settings_start_page),
            subtitle = if (BrowserPrefs.isMinimalStartPage(this)) getString(R.string.settings_start_minimal_short) else getString(R.string.settings_start_full_short),
            iconRes = R.drawable.ic_home,
        ) { showStartPageSheet() }

        RowId.LANGUAGES -> row(
            title = getString(R.string.settings_languages),
            subtitle = languagesSubtitle(),
            iconRes = R.drawable.ic_translate,
        ) { startActivity(Intent(this, TranslateActivity::class.java)) }

        RowId.THEME -> row(
            title = getString(R.string.settings_theme),
            subtitle = themeSubtitle(),
            iconRes = R.drawable.ic_theme,
        ) { showThemeSheet() }

        RowId.ACCENT -> row(
            title = getString(R.string.settings_accent),
            subtitle = accentSubtitle(),
            iconRes = R.drawable.ic_palette,
        ) { showAccentSheet() }

        RowId.SITE_VERSION -> row(
            title = getString(R.string.settings_site_version),
            subtitle = if (BrowserPrefs.isDesktopMode(this)) getString(R.string.settings_site_version_full_sub) else getString(R.string.settings_site_version_mobile_sub),
            iconRes = R.drawable.ic_desktop,
        ) { showDesktopModeSheet() }

        RowId.GPU_COMPOSITOR -> row(
            title = getString(R.string.settings_gpu_compositor),
            subtitle = if (isGpuCompositorEnabled()) getString(R.string.settings_gpu_compositor_on) else getString(R.string.settings_gpu_compositor_off),
            iconRes = R.drawable.ic_bolt,
        ) { toggleGpuCompositor() }

        RowId.DISCARD_TABS -> row(
            title = getString(R.string.settings_discard_tabs),
            subtitle = discardTabsSubtitle(),
            iconRes = R.drawable.ic_layers,
        ) { showDiscardTabsSheet() }

        RowId.READER_FONT -> row(
            title = getString(R.string.settings_reader_font),
            subtitle = readerFontSubtitle(),
            iconRes = R.drawable.ic_article,
        ) { showReaderFontSheet() }

        RowId.READER_THEME -> row(
            title = getString(R.string.settings_reader_theme),
            subtitle = ReaderMode.themeLabel(this, BrowserPrefs.readerTheme(this)),
            iconRes = R.drawable.ic_theme,
        ) { showReaderThemeSheet() }

        RowId.ADBLOCK -> row(
            title = getString(R.string.settings_adblock),
            subtitle = if (ContentBlocker.isEnabled(this)) getString(R.string.settings_adblock_on) else getString(R.string.settings_adblock_off),
            iconRes = R.drawable.ic_shield,
        ) { showAdblockSheet() }

        RowId.EXTENSIONS -> row(
            title = getString(R.string.settings_extensions),
            subtitle = getString(R.string.extensions_install_from_file),
            iconRes = R.drawable.ic_apps,
        ) { startActivity(Intent(this, ExtensionsActivity::class.java)) }

        RowId.SITE_PERMISSIONS -> row(
            title = getString(R.string.site_permissions_title),
            subtitle = getString(R.string.site_permissions_sub),
            iconRes = R.drawable.ic_permissions,
        ) { startActivity(Intent(this, SitePermissionsActivity::class.java)) }

        RowId.PASSWORDS -> row(
            title = getString(R.string.settings_passwords),
            subtitle = getString(R.string.settings_passwords_sub),
            iconRes = R.drawable.ic_key,
        ) { startActivity(Intent(this, PasswordsActivity::class.java)) }

        RowId.BOOKMARKS -> row(
            title = getString(R.string.settings_bookmarks),
            subtitle = getString(R.string.settings_bookmarks_sub),
            iconRes = R.drawable.ic_bookmarks,
        ) { startActivity(Intent(this, BookmarksActivity::class.java)) }

        RowId.PASSWORD_SOURCE -> row(
            title = getString(R.string.settings_password_source),
            subtitle = if (PasswordBackendPrefs.isTenVaultEnabled(this)) getString(R.string.settings_password_source_tenvault) else getString(R.string.settings_password_source_local),
            iconRes = R.drawable.ic_shield_check,
        ) { showPasswordSourceSheet() }

        RowId.FORCE_DARK -> row(
            title = getString(R.string.settings_force_dark),
            subtitle = if (EngineSettings.isForceDarkEnabled(this)) getString(R.string.settings_force_dark_on) else getString(R.string.settings_force_dark_off),
            iconRes = R.drawable.ic_dark_mode,
        ) { toggleForceDark() }

        RowId.GPC -> row(
            title = getString(R.string.settings_gpc),
            subtitle = if (EngineSettings.isGpcEnabled(this)) getString(R.string.settings_gpc_on) else getString(R.string.settings_gpc_off),
            iconRes = R.drawable.ic_visibility_off,
        ) { toggleFeature { EngineSettings.setGpcEnabled(this, !EngineSettings.isGpcEnabled(this)) } }

        RowId.AUTOPLAY -> row(
            title = getString(R.string.settings_autoplay),
            subtitle = if (EngineSettings.autoplayPolicy(this) == EngineSettings.AUTOPLAY_ALLOW) getString(R.string.settings_autoplay_on) else getString(R.string.settings_autoplay_off),
            iconRes = R.drawable.ic_play_circle,
        ) { toggleFeature {
            val allow = EngineSettings.autoplayPolicy(this) != EngineSettings.AUTOPLAY_ALLOW
            EngineSettings.setAutoplayPolicy(this, if (allow) EngineSettings.AUTOPLAY_ALLOW else EngineSettings.AUTOPLAY_BLOCK)
        } }

        RowId.SECURE_DNS -> row(
            title = getString(R.string.settings_secure_dns),
            subtitle = dnsSubtitle(),
            iconRes = R.drawable.ic_shield_check,
        ) { showSecureDnsSheet() }

        RowId.DNS_FALLBACK -> row(
            title = getString(R.string.settings_dns_fallback),
            subtitle = if (EngineSettings.isDnsFallbackEnabled(this)) getString(R.string.settings_dns_fallback_on) else getString(R.string.settings_dns_fallback_off),
            iconRes = R.drawable.ic_dns,
        ) {
            val enabled = !EngineSettings.isDnsFallbackEnabled(this)
            EngineSettings.setDnsFallbackEnabled(this, enabled)
            showDnsRestartPrompt(null)
        }

        RowId.DOWNLOAD_THREADS -> row(
            title = getString(R.string.settings_download_threads),
            subtitle = downloadThreadsSubtitle(),
            iconRes = R.drawable.ic_speed,
        ) { showDownloadThreadsSheet() }

        RowId.CLEAR_HISTORY -> row(
            title = getString(R.string.settings_clear_history),
            subtitle = getString(R.string.settings_history_count, visitStore.frequent(500).size),
            iconRes = R.drawable.ic_delete,
        ) { confirmClearVisits() }

        // --- инфо-строки «О браузере»: в компактном виде живут в диалоге «О движке», в плоском — как раньше ---
        RowId.BRAND -> row(getString(R.string.app_name), subtitle = getString(R.string.settings_brand_tagline), iconRes = R.drawable.ic_globe)
        RowId.PACKAGE -> row(getString(R.string.settings_package), subtitle = packageName, iconRes = R.drawable.ic_apps)
        RowId.ENGINE -> row(getString(R.string.settings_engine), subtitle = getString(R.string.settings_engine_value), iconRes = R.drawable.ic_memory)
        RowId.UNOFFICIAL -> row(getString(R.string.settings_unofficial_title), subtitle = getString(R.string.settings_unofficial), iconRes = R.drawable.ic_info)

        RowId.VERSION -> row(getString(R.string.settings_version), subtitle = versionSubtitle(), iconRes = R.drawable.ic_info) { onVersionTap() }
        RowId.ABOUT_ENGINE -> row(getString(R.string.settings_about_engine), subtitle = getString(R.string.settings_engine_value), iconRes = R.drawable.ic_memory) { showAboutEngineDialog() }

        RowId.DEFAULT_BROWSER -> row(
            title = getString(R.string.settings_default_browser),
            subtitle = if (isDefaultBrowser()) getString(R.string.settings_default_browser_yes) else getString(R.string.settings_default_browser_no),
            iconRes = R.drawable.ic_check_circle,
        ) { requestDefaultBrowser() }

        RowId.DIAGNOSTICS -> row(
            title = getString(R.string.settings_diagnostics),
            subtitle = getString(R.string.settings_diagnostics_sub),
            iconRes = R.drawable.ic_pulse,
        ) { startActivity(android.content.Intent(this, DiagnosticsActivity::class.java)) }

        RowId.BG_WORK -> row(
            title = getString(R.string.settings_bg_work),
            subtitle = getString(R.string.settings_bg_work_sub),
            iconRes = R.drawable.ic_battery,
        ) { LucentDialogs.bgWorkSheet(this) }

        RowId.UPDATES -> row(
            title = getString(R.string.settings_updates),
            subtitle = getString(R.string.settings_updates_sub, versionName()),
            iconRes = R.drawable.ic_refresh,
        ) { checkForUpdates() }

        RowId.FEEDBACK -> row(
            title = getString(R.string.settings_feedback),
            subtitle = getString(R.string.settings_feedback_sub),
            iconRes = R.drawable.ic_feedback,
        ) { showFeedbackSheet() }

        RowId.SOURCE_CODE -> row(
            title = getString(R.string.settings_source_code),
            subtitle = "github.com/LadybirdBrowser/ladybird",
            iconRes = R.drawable.ic_code,
        ) { openUrl("https://github.com/LadybirdBrowser/ladybird") }

        // 0.6: ярлык «Эфир» — discoverability интернет-радио (RadioActivity) из настроек.
        RowId.RADIO -> row(
            title = getString(R.string.settings_radio),
            subtitle = getString(R.string.radio_subtitle),
            iconRes = R.drawable.ic_play_circle,
        ) { startActivity(Intent(this, RadioActivity::class.java)) }

        // --- «Для разработчиков» (только после ×5 по «Версия»): те же флаги, что в шторке ---
        RowId.DEV_WEBGL -> row(
            title = getString(if (devWebglOff()) R.string.settings_dev_webgl_off else R.string.settings_dev_webgl_on),
            subtitle = getString(R.string.settings_dev_restart_hint),
            iconRes = R.drawable.ic_globe,
        ) { toggleDevWebgl(); toastRestartHint(); rebuild() }

        RowId.DEV_GPU -> row(
            title = getString(if (devGpuOff()) R.string.settings_dev_gpu_off else R.string.settings_dev_gpu_on),
            subtitle = getString(R.string.settings_dev_restart_hint),
            iconRes = R.drawable.ic_memory,
        ) { toggleDevGpu(); toastRestartHint(); rebuild() }

        RowId.DEV_SANDBOX -> row(
            title = getString(if (devSandboxOn()) R.string.settings_dev_sandbox_on else R.string.settings_dev_sandbox_off),
            subtitle = getString(R.string.settings_dev_restart_hint),
            iconRes = R.drawable.ic_shield,
        ) { toggleDevSandbox(); toastRestartHint(); rebuild() }

        RowId.DEV_SANDBOX_COUNT -> row(
            title = getString(if (devSandboxCountOn()) R.string.settings_dev_sandbox_count_on else R.string.settings_dev_sandbox_count_off),
            subtitle = getString(R.string.settings_dev_restart_hint),
            iconRes = R.drawable.ic_shield,
        ) { toggleDevSandboxCount(); toastRestartHint(); rebuild() }

        RowId.DEV_GPU_RESET -> row(
            title = getString(R.string.settings_dev_gpu_reset),
            subtitle = getString(R.string.settings_dev_restart_hint),
            iconRes = R.drawable.ic_refresh,
        ) { resetDevGpuFlags(); toastRestartHint(); rebuild() }

        RowId.DEV_SANDBOX_PANEL -> row(
            title = getString(R.string.settings_dev_sandbox_panel),
            iconRes = R.drawable.ic_pulse,
        ) { startActivity(android.content.Intent(this, SandboxActivity::class.java)) }
    }

    /** Скрытый вход в дев-режим: 5 тапов по «Версия» (как раньше) — открывает шторку и группу «Для разработчиков». */
    private fun onVersionTap() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastVersionTapAt > 3000) versionTaps = 0
        lastVersionTapAt = now
        versionTaps++
        if (versionTaps >= 5) {
            versionTaps = 0
            devUnlocked = true
            rebuild()
            showDeveloperSheet()
        }
    }

    /** «О движке»: 4 инфо-строки, которые в плоском виде стояли отдельными строками «О браузере». */
    private fun showAboutEngineDialog() {
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_about_engine),
            listOf(
                LucentDialogs.Item(getString(R.string.app_name), subtitle = getString(R.string.settings_brand_tagline), iconRes = R.drawable.ic_globe),
                LucentDialogs.Item(getString(R.string.settings_engine), subtitle = getString(R.string.settings_engine_value), iconRes = R.drawable.ic_memory),
                LucentDialogs.Item(getString(R.string.settings_package), subtitle = packageName, iconRes = R.drawable.ic_apps),
                LucentDialogs.Item(getString(R.string.settings_unofficial_title), subtitle = getString(R.string.settings_unofficial), iconRes = R.drawable.ic_info),
            ),
        ) { }
    }

    // ---- флаги дев-режима (общие для шторки ×5 и аккордеона «Для разработчиков») ----

    private fun devWebglOff(): Boolean = java.io.File(devFlagsDir(), "webgl-off.flag").exists()
    private fun devGpuOff(): Boolean = java.io.File(devFlagsDir(), "gpu-compositor-off.flag").exists()
    private fun devSandboxOn(): Boolean = !java.io.File(devFlagsDir(), "sandbox-webcontent-off.flag").exists()
    private fun devSandboxCountOn(): Boolean = java.io.File(devFlagsDir(), "sandbox-count.flag").exists()

    private fun toggleDevWebgl() {
        val f = java.io.File(devFlagsDir(), "webgl-off.flag")
        if (f.exists()) f.delete() else f.createNewFile()
    }

    private fun toggleDevGpu() {
        val dir = devFlagsDir()
        val off = java.io.File(dir, "gpu-compositor-off.flag")
        if (off.exists()) {
            off.delete()
            java.io.File(dir, "gpu-compositor-failed.flag").delete()
            // 0.5.10: GPU снова включён — safe mode больше не активен.
            StartupGuard.clearSafeMode(this)
        } else {
            off.createNewFile()
        }
    }

    private fun toggleDevSandbox() {
        val dir = devFlagsDir()
        val off = java.io.File(dir, "sandbox-webcontent-off.flag")
        if (off.exists()) off.delete() else off.createNewFile()
        // старый флаг включения больше не нужен
        java.io.File(dir, "sandbox-webcontent.flag").delete()
    }

    private fun toggleDevSandboxCount() {
        val f = java.io.File(devFlagsDir(), "sandbox-count.flag")
        if (f.exists()) f.delete() else f.createNewFile()
    }

    private fun resetDevGpuFlags() {
        val dir = devFlagsDir()
        java.io.File(dir, "gpu-compositor-off.flag").delete()
        java.io.File(dir, "gpu-compositor-failed.flag").delete()
        java.io.File(dir, "gpu-compositor-on.flag").delete()
        // 0.5.10: сброс GPU-флагов выводит и из safe mode.
        StartupGuard.clearSafeMode(this)
    }

    // 0.2.6: дев-режим (тап «Версия» 5 раз) — тумблеры WebGL и GPU-композитора через флаг-файлы.
    private fun devFlagsDir(): java.io.File = getExternalFilesDir(null) ?: filesDir

    private fun showDeveloperSheet() {
        val webglOff = devWebglOff()
        val gpuOff = devGpuOff()
        // 0.2.9: seccomp-фильтр WebContent включён по умолчанию; тумблер пишет off-флаг (выключить).
        val sandboxOn = devSandboxOn()
        // 188: подсчёт errno-отказов песочницы (W^X/deny) в общей статистике «Песочницы на виду»; по умолчанию выкл.
        val sandboxCountOn = devSandboxCountOn()
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_dev_title),
            listOf(
                LucentDialogs.Item(getString(if (webglOff) R.string.settings_dev_webgl_off else R.string.settings_dev_webgl_on), iconRes = R.drawable.ic_globe),
                LucentDialogs.Item(getString(if (gpuOff) R.string.settings_dev_gpu_off else R.string.settings_dev_gpu_on), iconRes = R.drawable.ic_memory),
                LucentDialogs.Item(getString(if (sandboxOn) R.string.settings_dev_sandbox_on else R.string.settings_dev_sandbox_off), iconRes = R.drawable.ic_shield),
                LucentDialogs.Item(getString(R.string.settings_dev_gpu_reset), iconRes = R.drawable.ic_refresh),
                // 187: «Песочница на виду» — только для опытных, вход из дев-шторки.
                LucentDialogs.Item(getString(R.string.settings_dev_sandbox_panel), iconRes = R.drawable.ic_pulse),
                // 188: тумблер файла files/sandbox-count.flag (включает подсчёт W^X/deny-отказов с trap-обработкой).
                LucentDialogs.Item(getString(if (sandboxCountOn) R.string.settings_dev_sandbox_count_on else R.string.settings_dev_sandbox_count_off), iconRes = R.drawable.ic_shield),
                LucentDialogs.Item(getString(R.string.settings_dev_close), iconRes = R.drawable.ic_close),
            ),
        ) { index ->
            when (index) {
                // Действия — общие функции (их же зовёт аккордеон «Для разработчиков»): флаги те же.
                0 -> { toggleDevWebgl(); toastRestartHint(); rebuild(); showDeveloperSheet() }
                1 -> { toggleDevGpu(); toastRestartHint(); rebuild(); showDeveloperSheet() }
                2 -> { toggleDevSandbox(); toastRestartHint(); rebuild(); showDeveloperSheet() }
                3 -> { resetDevGpuFlags(); toastRestartHint(); rebuild(); showDeveloperSheet() }
                4 -> startActivity(android.content.Intent(this, SandboxActivity::class.java))
                5 -> { toggleDevSandboxCount(); toastRestartHint(); rebuild(); showDeveloperSheet() }
            }
        }
    }

    private fun toastRestartHint() {
        android.widget.Toast.makeText(this, getString(R.string.settings_dev_restart_hint), android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun showAdblockSheet() {
        val enabled = ContentBlocker.isEnabled(this)
        val lists = ContentBlocker.lists(this)
        val totalBytes = lists.sumOf { it.bytes }
        val subtitle = if (totalBytes > 0L)
            getString(R.string.settings_adblock_lists, formatMegabytes(totalBytes))
        else
            getString(R.string.settings_adblock_lists_empty)
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_adblock),
            listOf(
                LucentDialogs.Item(getString(if (enabled) R.string.settings_adblock_disable else R.string.settings_adblock_enable), iconRes = R.drawable.ic_shield, accent = !enabled),
                LucentDialogs.Item(getString(R.string.settings_adblock_refresh), subtitle = subtitle, iconRes = R.drawable.ic_refresh),
                LucentDialogs.Item(getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
        ) { index ->
            when (index) {
                0 -> {
                    ContentBlocker.setEnabled(this, !enabled)
                    android.widget.Toast.makeText(
                        this,
                        if (enabled) getString(R.string.settings_adblock_disabled_toast) else getString(R.string.settings_adblock_enabled_toast),
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                    recreate()
                }
                1 -> {
                    ContentBlocker.setEnabled(this, true)
                    ContentBlocker.refreshLists(this) {
                        runOnUiThread {
                            android.widget.Toast.makeText(this, getString(R.string.settings_adblock_refreshed), android.widget.Toast.LENGTH_SHORT).show()
                            recreate()
                        }
                    }
                    android.widget.Toast.makeText(this, getString(R.string.settings_adblock_refreshing), android.widget.Toast.LENGTH_SHORT).show()
                    recreate()
                }
            }
        }
    }

    /** Применяет фичу, пишущую в Settings.json движка: подсказка о перезапуске + обновление подписи. */
    private fun toggleFeature(write: () -> Unit) {
        write()
        android.widget.Toast.makeText(this, getString(R.string.settings_dev_restart_hint), android.widget.Toast.LENGTH_SHORT).show()
        recreate()
    }

    /**
     * B9c: глобальный force-dark. В отличие от остальных фич из Settings.json применяется к
     * работающему движку сразу (ForceDarkBridge → Settings::set_content_settings): перезапуск не
     * нужен, открытые вкладки перекрашиваются, новые получают настройку с первого кадра. Если движок
     * ещё не поднят — пишем в файл и показываем прежнюю подсказку про перезапуск. Для отдельного
     * сайта — «Тёмная тема для сайта» в меню браузера.
     */
    private fun toggleForceDark() {
        val enabled = !EngineSettings.isForceDarkEnabled(this)
        val applied = EngineSettings.applyForceDark(this, enabled, EngineSettings.forceDarkOverrides(this))
        val message = if (applied) {
            getString(if (enabled) R.string.settings_force_dark_applied_on else R.string.settings_force_dark_applied_off)
        } else {
            getString(R.string.settings_dev_restart_hint)
        }
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
        recreate()
    }

    // ------------------------------------------------------------------
    // 0.3.2 (gpu-cpu-149): аппаратное ускорение — пользовательский тумблер GPU-композитора.
    // Нативный выбор (SkiaVulkanTest::create_backend_context): gpu-compositor-failed.flag —
    // всегда CPU; gpu-compositor-on.flag — GPU даже при off-флаге; gpu-compositor-off.flag —
    // принудительный CPU; без флагов — GPU по умолчанию. Флаги читаются один раз при старте
    // процессов, поэтому переключение перезапускает браузер целиком.
    // ------------------------------------------------------------------

    /** Включён ли GPU-композитор сейчас (та же приоритетность, что у нативного кода). */
    private fun isGpuCompositorEnabled(): Boolean {
        val dir = devFlagsDir()
        val onFlag = java.io.File(dir, "gpu-compositor-on.flag").exists()
        val offFlag = java.io.File(dir, "gpu-compositor-off.flag").exists()
        val failedFlag = java.io.File(dir, "gpu-compositor-failed.flag").exists()
        return !failedFlag && (onFlag || !offFlag)
    }

    /** Переключает аппаратное ускорение: пишет/убирает gpu-compositor-off.flag и перезапускает браузер. */
    private fun toggleGpuCompositor() {
        val dir = devFlagsDir()
        if (isGpuCompositorEnabled()) {
            // Выключаем: принудительный CPU-fallback. Отладочный on-флаг сильнее off-флага —
            // убираем его, иначе тумблер не сработал бы.
            java.io.File(dir, "gpu-compositor-on.flag").delete()
            java.io.File(dir, "gpu-compositor-off.flag").createNewFile()
        } else {
            // Включаем: снимаем аварийный выключатель, on-флаг и след прошлой потери GPU-контекста.
            java.io.File(dir, "gpu-compositor-off.flag").delete()
            java.io.File(dir, "gpu-compositor-on.flag").delete()
            java.io.File(dir, "gpu-compositor-failed.flag").delete()
            // 0.5.10: выход из safe mode — сбрасываем его состояние (иначе «Safe mode: yes» в отчётах
            // и одноразовая подсказка остались бы висеть после включения GPU обратно).
            StartupGuard.clearSafeMode(this)
        }
        // Сессия уже сохранена в LadybirdActivity.onPause, пока открыт экран настроек.
        LadybirdActivity.restartCurrentProcess(this)
    }

    /** Мегабайты для подписи списков: 2.9 МБ, 540 КБ и т. п. */
    private fun formatMegabytes(bytes: Long): String {
        return if (bytes >= 1_000_000L) String.format(java.util.Locale.US, "%.1f МБ", bytes / 1_000_000.0)
        else String.format(java.util.Locale.US, "%d КБ", bytes / 1000)
    }

    /** Роль браузера по умолчанию (Android 10+). */
    private fun isDefaultBrowser(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val manager = getSystemService(android.app.role.RoleManager::class.java)
            manager?.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER) == true
        } else {
            false
        }

    private fun requestDefaultBrowser() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            android.widget.Toast.makeText(this, getString(R.string.settings_default_browser_old), android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val manager = getSystemService(android.app.role.RoleManager::class.java)
        if (manager == null || !manager.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER)) {
            android.widget.Toast.makeText(this, getString(R.string.settings_default_browser_unavailable), android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (manager.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER))
            return
        startActivityForResult(manager.createRequestRoleIntent(android.app.role.RoleManager.ROLE_BROWSER), REQUEST_DEFAULT_BROWSER)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_DEFAULT_BROWSER)
            recreate()
    }

    private companion object {
        const val REQUEST_DEFAULT_BROWSER = 1001
        // 168: ссылки шторки «Обратная связь».
        const val FEEDBACK_ISSUES_URL = "https://github.com/TenLux-dev/ladybird-android/issues/new/choose"
        const val FEEDBACK_DISCUSSIONS_URL = "https://github.com/TenLux-dev/ladybird-android/discussions"
        const val FEEDBACK_VK_URL = "https://vk.com/tenlux.tech"
        const val FEEDBACK_SITE_URL = "https://tenlux.tech/ladybird/"
    }

    private fun section(title: String): TextView =
        TextView(this).apply {
            text = title.uppercase()
            setTextColor(colorDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            letterSpacing = 0.06f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(6), dp(18), dp(6), dp(8))
        }

    private fun row(title: String, subtitle: String? = null, iconRes: Int? = null, action: (() -> Unit)? = null): LinearLayout {
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(
                TextView(this@SettingsActivity).apply {
                    text = title
                    setTextColor(colorText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                }
            )
            if (subtitle != null) {
                addView(
                    TextView(this@SettingsActivity).apply {
                        text = subtitle
                        setTextColor(colorDim)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setPadding(0, dp(4), 0, 0)
                    }
                )
            }
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(colorCard)
                setStroke(dp(1), colorLine)
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = action != null
            contentDescription = if (subtitle != null) "$title, $subtitle" else title
        }
        if (iconRes != null) {
            container.addView(
                ImageView(this).apply {
                    setImageResource(iconRes)
                    setColorFilter(colorAccent)
                },
                LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(14) },
            )
        }
        container.addView(texts)
        if (action != null) {
            container.setOnClickListener { action() }
            container.isFocusable = true
        }
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(10)
        container.layoutParams = params
        return container
    }

    /** B7-lang: подпись строки «Языки» — «Русский · ru ⇄ en · готово офлайн». */
    private fun languagesSubtitle(): String {
        val status = when {
            !TranslateEngine.isGmsAvailable(this) -> getString(R.string.languages_sub_no_gms)
            TranslateEngine.LANGS.any { TranslateEngine.status(it).phase == TranslateEngine.Phase.DOWNLOADING } ->
                getString(R.string.languages_sub_downloading)
            TranslateEngine.LANGS.any {
                val phase = TranslateEngine.status(it).phase
                phase == TranslateEngine.Phase.UNKNOWN || phase == TranslateEngine.Phase.CHECKING
            } -> getString(R.string.languages_sub_checking)
            TranslateEngine.LANGS.all { TranslateEngine.status(it).phase == TranslateEngine.Phase.DOWNLOADED } ->
                getString(R.string.languages_sub_ready)
            TranslateEngine.LANGS.any { TranslateEngine.status(it).phase == TranslateEngine.Phase.DOWNLOADED } ->
                getString(R.string.languages_sub_partial)
            else -> getString(R.string.languages_sub_off)
        }
        return "${interfaceLanguageLabel()} · ru ⇄ en · $status"
    }

    /** B7-lang: язык интерфейса, который действует сейчас (для «Системный» — язык телефона). */
    private fun interfaceLanguageLabel(): String = when (LocaleHelper.mode(this)) {
        LocaleHelper.MODE_EN -> "English"
        LocaleHelper.MODE_RU -> "Русский"
        else -> when (resources.configuration.locales[0].language) {
            "ru" -> "Русский"
            "en" -> "English"
            else -> getString(R.string.settings_language_system)
        }
    }

    private fun showSearchEngineSheet() {
        val engines = SearchEngine.engines
        val activeId = SearchEngine.activeId(this)
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_search_engine_sheet),
            engines.map { LucentDialogs.Item(it.title, iconRes = R.drawable.ic_search, checked = it.id == activeId) }
        ) { index ->
            SearchEngine.setActiveId(this, engines[index].id)
            rebuild()
        }
    }

    /**
     * B8b: выбор источника автозаполнения паролей. Переключение — только флаг в
     * [PasswordBackendPrefs]; локальный vault/ключи/индекс не мигрируют и не удаляются,
     * возврат на «Локальное хранилище» полностью откатывает режим TenVault.
     */
    private fun showPasswordSourceSheet() {
        val tenvault = PasswordBackendPrefs.isTenVaultEnabled(this)
        val bridge = TenVaultBackend.isAvailable(this)
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_password_source),
            listOf(
                LucentDialogs.Item(
                    getString(R.string.settings_password_source_local),
                    subtitle = getString(R.string.settings_password_source_local_sub),
                    iconRes = R.drawable.ic_lock,
                    checked = !tenvault,
                ),
                LucentDialogs.Item(
                    getString(R.string.settings_password_source_tenvault),
                    subtitle = if (bridge) getString(R.string.settings_password_source_tenvault_sub) else getString(R.string.settings_password_source_tenvault_missing),
                    iconRes = R.drawable.ic_shield_check,
                    checked = tenvault,
                ),
            ),
        ) { index ->
            PasswordBackendPrefs.setTenVaultEnabled(this, index == 1)
            rebuild()
        }
    }

    private fun showStartPageSheet() {
        val minimal = BrowserPrefs.isMinimalStartPage(this)
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_start_page),
            listOf(
                LucentDialogs.Item(getString(R.string.settings_start_page_full), subtitle = getString(R.string.settings_start_page_full_sub), iconRes = R.drawable.ic_home, checked = !minimal),
                LucentDialogs.Item(getString(R.string.settings_start_page_minimal), subtitle = getString(R.string.settings_start_page_minimal_sub), iconRes = R.drawable.ic_search, checked = minimal),
            )
        ) { index ->
            BrowserPrefs.setStartPageStyle(
                this,
                if (index == 0) BrowserPrefs.START_PAGE_FULL else BrowserPrefs.START_PAGE_MINIMAL,
            )
            rebuild()
        }
    }

    private fun themeSubtitle(): String = when (ThemeHelper.mode(this)) {
        ThemeHelper.MODE_LIGHT -> getString(R.string.settings_theme_light)
        ThemeHelper.MODE_DARK -> getString(R.string.settings_theme_dark)
        ThemeHelper.MODE_AMOLED -> getString(R.string.settings_theme_amoled)
        ThemeHelper.MODE_SAILOR_DARK -> getString(R.string.settings_theme_sailor_dark)
        ThemeHelper.MODE_SAILOR_PAPER -> getString(R.string.settings_theme_sailor_paper)
        ThemeHelper.MODE_VELVET -> getString(R.string.settings_theme_velvet)
        ThemeHelper.MODE_NEU_PAPER -> getString(R.string.settings_theme_neu_paper)
        else -> getString(R.string.settings_theme_system)
    }

    private fun showThemeSheet() {
        val mode = ThemeHelper.mode(this)
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_theme),
            listOf(
                LucentDialogs.Item(
                    getString(R.string.settings_theme_system),
                    subtitle = getString(R.string.settings_theme_system_sub),
                    iconRes = R.drawable.ic_theme,
                    checked = mode == ThemeHelper.MODE_SYSTEM,
                ),
                LucentDialogs.Item(
                    getString(R.string.settings_theme_light),
                    subtitle = getString(R.string.settings_theme_light_sub),
                    iconRes = R.drawable.ic_light_mode,
                    checked = mode == ThemeHelper.MODE_LIGHT,
                ),
                LucentDialogs.Item(
                    getString(R.string.settings_theme_dark),
                    subtitle = getString(R.string.settings_theme_dark_sub),
                    iconRes = R.drawable.ic_dark_mode,
                    checked = mode == ThemeHelper.MODE_DARK,
                ),
                LucentDialogs.Item(
                    getString(R.string.settings_theme_amoled),
                    subtitle = getString(R.string.settings_theme_amoled_sub),
                    iconRes = R.drawable.ic_contrast,
                    checked = mode == ThemeHelper.MODE_AMOLED,
                ),
                LucentDialogs.Item(
                    getString(R.string.settings_theme_sailor_dark),
                    subtitle = getString(R.string.settings_theme_sailor_dark_sub),
                    iconRes = R.drawable.ic_palette,
                    checked = mode == ThemeHelper.MODE_SAILOR_DARK,
                ),
                LucentDialogs.Item(
                    getString(R.string.settings_theme_sailor_paper),
                    subtitle = getString(R.string.settings_theme_sailor_paper_sub),
                    iconRes = R.drawable.ic_article,
                    checked = mode == ThemeHelper.MODE_SAILOR_PAPER,
                ),
                LucentDialogs.Item(
                    getString(R.string.settings_theme_velvet),
                    subtitle = getString(R.string.settings_theme_velvet_sub),
                    iconRes = R.drawable.ic_palette,
                    checked = mode == ThemeHelper.MODE_VELVET,
                ),
                LucentDialogs.Item(
                    getString(R.string.settings_theme_neu_paper),
                    subtitle = getString(R.string.settings_theme_neu_paper_sub),
                    iconRes = R.drawable.ic_article,
                    checked = mode == ThemeHelper.MODE_NEU_PAPER,
                ),
            ),
        ) { index ->
            val chosen = when (index) {
                1 -> ThemeHelper.MODE_LIGHT
                2 -> ThemeHelper.MODE_DARK
                3 -> ThemeHelper.MODE_AMOLED
                4 -> ThemeHelper.MODE_SAILOR_DARK
                5 -> ThemeHelper.MODE_SAILOR_PAPER
                6 -> ThemeHelper.MODE_VELVET
                7 -> ThemeHelper.MODE_NEU_PAPER
                else -> ThemeHelper.MODE_SYSTEM
            }
            // Акцент глобальный: выбор темы его не сбрасывает (смена темы меняет только палитру;
            // если акцент в режиме «Авто», он сам следует дефолту новой темы).
            ThemeHelper.setMode(this, chosen)
            recreate()
        }
    }

    private fun accentSubtitle(): String {
        val chosen = ThemeHelper.accent(this)
        if (chosen == ThemeHelper.ACCENT_AUTO)
            return getString(R.string.settings_accent_auto)
        return when (chosen) {
            ThemeHelper.ACCENT_CYAN -> getString(R.string.settings_accent_cyan)
            ThemeHelper.ACCENT_BLUE -> getString(R.string.settings_accent_blue)
            ThemeHelper.ACCENT_VIOLET -> getString(R.string.settings_accent_violet)
            ThemeHelper.ACCENT_GREEN -> getString(R.string.settings_accent_green)
            ThemeHelper.ACCENT_AMBER -> getString(R.string.settings_accent_amber)
            ThemeHelper.ACCENT_ROSE -> getString(R.string.settings_accent_rose)
            ThemeHelper.ACCENT_CORAL -> getString(R.string.settings_accent_coral)
            else -> String.format("#%06X", chosen and 0xFFFFFF)
        }
    }

    private fun showAccentSheet() {
        val swatches = listOf(
            ThemeHelper.ACCENT_AUTO to R.string.settings_accent_auto,
            ThemeHelper.ACCENT_CYAN to R.string.settings_accent_cyan,
            ThemeHelper.ACCENT_BLUE to R.string.settings_accent_blue,
            ThemeHelper.ACCENT_VIOLET to R.string.settings_accent_violet,
            ThemeHelper.ACCENT_GREEN to R.string.settings_accent_green,
            ThemeHelper.ACCENT_AMBER to R.string.settings_accent_amber,
            ThemeHelper.ACCENT_ROSE to R.string.settings_accent_rose,
            ThemeHelper.ACCENT_CORAL to R.string.settings_accent_coral,
        )
        val current = ThemeHelper.accent(this)
        val effective = ThemeHelper.effectiveAccent(this)
        val items = swatches.map { (color, labelRes) ->
            val swatch = if (color == ThemeHelper.ACCENT_AUTO) effective else color
            LucentDialogs.Item(
                getString(labelRes),
                checked = current == color,
                swatch = swatch,
            )
        }.toMutableList()
        val customSwatch = if (current == ThemeHelper.ACCENT_AUTO || swatches.any { it.first == current }) effective else current
        items.add(LucentDialogs.Item(getString(R.string.settings_accent_custom), swatch = customSwatch))
        LucentDialogs.sheet(this, getString(R.string.settings_accent), items) { index ->
            if (index == swatches.size) {
                showCustomAccentPicker()
            } else {
                val (color, _) = swatches[index]
                ThemeHelper.setAccent(this, color)
                recreate()
            }
        }
    }

    private fun showCustomAccentPicker() {
        val initial = ThemeHelper.effectiveAccent(this)
        LucentDialogs.colorPicker(this, initial, onPreview = {}, onDismiss = {}, onPick = { color ->
            ThemeHelper.setAccent(this, color)
            recreate()
        })
    }

    private fun showDesktopModeSheet() {
        val desktop = BrowserPrefs.isDesktopMode(this)
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_site_version),
            listOf(
                LucentDialogs.Item(getString(R.string.settings_mobile), subtitle = getString(R.string.settings_mobile_sub), iconRes = R.drawable.ic_smartphone, checked = !desktop),
                LucentDialogs.Item(getString(R.string.settings_full), subtitle = getString(R.string.settings_full_sub), iconRes = R.drawable.ic_desktop, checked = desktop),
            )
        ) { index ->
            BrowserPrefs.setDesktopMode(this, index == 1)
            rebuild()
        }
    }

    // ------------------------------------------------------------------
    // 0.3.1: выгрузка неактивных вкладок — «Выкл / 30 мин / 2 ч / 24 ч» (BrowserPrefs, без рестарта)
    // ------------------------------------------------------------------

    /** Текущий интервал выгрузки вкладок: «Выкл» / «30 мин» / «2 ч» / «24 ч». */
    private fun discardTabsLabel(): String = when (BrowserPrefs.discardInactiveMinutes(this)) {
        BrowserPrefs.DISCARD_NEVER -> getString(R.string.settings_discard_tabs_off)
        BrowserPrefs.DISCARD_30_MIN -> getString(R.string.settings_discard_tabs_30m)
        BrowserPrefs.DISCARD_2_HOURS -> getString(R.string.settings_discard_tabs_2h)
        else -> getString(R.string.settings_discard_tabs_24h)
    }

    /** Подпись строки: текущий интервал + пояснение, что вкладка перезагрузится при возврате. */
    private fun discardTabsSubtitle(): String = getString(R.string.settings_discard_tabs_sub, discardTabsLabel())

    private fun showDiscardTabsSheet() {
        val current = BrowserPrefs.discardInactiveMinutes(this)
        val options = listOf(
            BrowserPrefs.DISCARD_NEVER to R.string.settings_discard_tabs_off,
            BrowserPrefs.DISCARD_30_MIN to R.string.settings_discard_tabs_30m,
            BrowserPrefs.DISCARD_2_HOURS to R.string.settings_discard_tabs_2h,
            BrowserPrefs.DISCARD_24_HOURS to R.string.settings_discard_tabs_24h,
        )
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_discard_tabs),
            options.map { (minutes, labelRes) ->
                LucentDialogs.Item(
                    getString(labelRes),
                    iconRes = if (minutes == BrowserPrefs.DISCARD_NEVER) R.drawable.ic_block else R.drawable.ic_timer,
                    checked = minutes == current,
                )
            },
            body = getString(R.string.settings_discard_tabs_hint),
        ) { index ->
            val chosen = options.getOrNull(index)?.first ?: return@sheet
            // Настройка читается LadybirdActivity на каждом тике таймера/onResume/onTrimMemory —
            // применяется без перезапуска. «Выкл» полностью отключает автоматическую выгрузку.
            BrowserPrefs.setDiscardInactiveMinutes(this, chosen)
            rebuild()
        }
    }

    // ------------------------------------------------------------------
    // v189: режим чтения — размер шрифта (15…26 px) и тема (auto / light / sepia / dark).
    // Значения общие с читалкой (BrowserPrefs), без перезапуска приложения.
    // ------------------------------------------------------------------

    private fun readerFontSubtitle(): String =
        getString(R.string.settings_reader_font_sub, BrowserPrefs.readerFontPx(this))

    private fun showReaderFontSheet() {
        val current = BrowserPrefs.readerFontPx(this)
        val sizes = (BrowserPrefs.READER_FONT_MIN_PX..BrowserPrefs.READER_FONT_MAX_PX).toList()
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_reader_font),
            sizes.map { px ->
                LucentDialogs.Item(
                    getString(R.string.settings_reader_font_item, px),
                    iconRes = R.drawable.ic_article,
                    checked = px == current,
                )
            },
            body = getString(R.string.settings_reader_font_hint),
        ) { index ->
            val chosen = sizes.getOrNull(index) ?: return@sheet
            BrowserPrefs.setReaderFontPx(this, chosen)
            rebuild()
        }
    }

    private fun showReaderThemeSheet() {
        val current = BrowserPrefs.readerTheme(this)
        val options = listOf(
            ReaderMode.READER_THEME_AUTO,
            ReaderMode.READER_THEME_LIGHT,
            ReaderMode.READER_THEME_SEPIA,
            ReaderMode.READER_THEME_DARK,
        )
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_reader_theme),
            options.map { theme ->
                LucentDialogs.Item(
                    ReaderMode.themeLabel(this, theme),
                    subtitle = if (theme == ReaderMode.READER_THEME_AUTO) getString(R.string.settings_reader_theme_auto_sub) else null,
                    iconRes = R.drawable.ic_theme,
                    checked = theme == current,
                )
            },
            body = getString(R.string.settings_reader_theme_hint),
        ) { index ->
            val chosen = options.getOrNull(index) ?: return@sheet
            BrowserPrefs.setReaderTheme(this, chosen)
            rebuild()
        }
    }

    // ------------------------------------------------------------------
    // 0.3.1: Secure DNS — выбор сервера (system / Cloudflare / Google / Quad9 / свой) и fallback
    // 0.3.2 (doh-136): добавлены DoH-пресеты; у каждого пункта (DoH или DoT) своя галочка.
    // 0.5.10: поисковая шторка с секциями, AdGuard DNS / HaGeZi Root DoH и предупреждением.
    // ------------------------------------------------------------------

    /** Пресеты шторки Secure DNS: транспорт + сервер. «Выкл» и «Свой сервер» сюда не входят. */
    private enum class DnsPreset {
        CLOUDFLARE_DOH, GOOGLE_DOH, QUAD9_DOH,
        ADGUARD_DOH, HAGEZI_DOH,
        CLOUDFLARE_DOT, GOOGLE_DOT, QUAD9_DOT,
    }

    /** 0.5.10: строка поисковой шторки Secure DNS — пункт + заголовок секции + действие. */
    private data class DnsSheetRow(
        val item: LucentDialogs.Item,
        val section: String?,
        val action: (() -> Unit)?,
    )

    /**
     * Какой пресет сейчас выбран. DoH узнаём по type=https + port=443 + path=/dns-query (ровно то,
     * что пишет setCustomDoh; иначе движок бы ушёл на system DNS), DoT — по type=tls + port=853.
     * Флаг auto на выбор не влияет: движок использует его только для отображения DDR.
     */
    private fun dnsPreset(dns: EngineSettings.DnsConfig): DnsPreset? {
        if (!dns.isCustom || dns.dnssec) return null
        if (dns.type == EngineSettings.DNS_TYPE_HTTPS &&
            dns.port == EngineSettings.DNS_DOH_PORT &&
            dns.path == EngineSettings.DNS_DOH_PATH
        ) {
            return when (dns.server) {
                EngineSettings.DNS_DOH_CLOUDFLARE -> DnsPreset.CLOUDFLARE_DOH
                EngineSettings.DNS_DOH_GOOGLE -> DnsPreset.GOOGLE_DOH
                EngineSettings.DNS_DOH_QUAD9 -> DnsPreset.QUAD9_DOH
                EngineSettings.DNS_DOH_ADGUARD -> DnsPreset.ADGUARD_DOH
                EngineSettings.DNS_DOH_HAGEZI -> DnsPreset.HAGEZI_DOH
                else -> null
            }
        }
        if (dns.type == EngineSettings.DNS_TYPE_TLS && dns.port == EngineSettings.DNS_DEFAULT_PORT) {
            return when (dns.server) {
                EngineSettings.DNS_CLOUDFLARE -> DnsPreset.CLOUDFLARE_DOT
                EngineSettings.DNS_GOOGLE -> DnsPreset.GOOGLE_DOT
                EngineSettings.DNS_QUAD9 -> DnsPreset.QUAD9_DOT
                else -> null
            }
        }
        return null
    }

    /** DoH-адрес для подсказки в шторке: cloudflare-dns.com:443/dns-query. */
    private fun dohAddress(host: String): String =
        formatHostPort(host, EngineSettings.DNS_DOH_PORT) + EngineSettings.DNS_DOH_PATH

    /** Адрес для подписи: host:port, а для DoH ещё и path (cloudflare-dns.com:443/dns-query). */
    private fun formatDnsAddress(dns: EngineSettings.DnsConfig): String {
        val hostPort = formatHostPort(dns.server, dns.port)
        return if (dns.type == EngineSettings.DNS_TYPE_HTTPS && dns.path.isNotEmpty()) hostPort + dns.path else hostPort
    }

    /** IPv6 в адресе сервера — в скобках, иначе host:port неоднозначен. */
    private fun formatHostPort(host: String, port: Int): String =
        if (host.contains(':')) "[$host]:$port" else "$host:$port"

    /** Подпись строки «Secure DNS»: «Выкл» для system, имя пресета либо «Свой сервер: host:port[/path]». */
    private fun dnsSubtitle(): String {
        val dns = EngineSettings.dnsSettings(this)
        if (!dns.isCustom) return getString(R.string.settings_secure_dns_off)
        return when (dnsPreset(dns)) {
            DnsPreset.CLOUDFLARE_DOH -> getString(R.string.settings_secure_dns_cloudflare_doh)
            DnsPreset.GOOGLE_DOH -> getString(R.string.settings_secure_dns_google_doh)
            DnsPreset.QUAD9_DOH -> getString(R.string.settings_secure_dns_quad9_doh)
            DnsPreset.ADGUARD_DOH -> getString(R.string.settings_secure_dns_adguard_doh)
            DnsPreset.HAGEZI_DOH -> getString(R.string.settings_secure_dns_hagezi_doh)
            DnsPreset.CLOUDFLARE_DOT -> getString(R.string.settings_secure_dns_cloudflare)
            DnsPreset.GOOGLE_DOT -> getString(R.string.settings_secure_dns_google)
            DnsPreset.QUAD9_DOT -> getString(R.string.settings_secure_dns_quad9)
            null -> getString(R.string.settings_secure_dns_custom_sub, formatDnsAddress(dns))
        }
    }

    private fun showSecureDnsSheet() {
        val dns = EngineSettings.dnsSettings(this)
        val preset = if (dns.isCustom) dnsPreset(dns) else null
        val custom = dns.isCustom && preset == null
        val sectionPlain = getString(R.string.settings_secure_dns_section_plain)
        val sectionBlock = getString(R.string.settings_secure_dns_section_block)
        val sectionDot = getString(R.string.settings_secure_dns_section_dot)
        val sectionCustom = getString(R.string.settings_secure_dns_section_custom)

        fun pickDoh(host: String): () -> Unit = {
            EngineSettings.setCustomDoh(this, host)
            showDnsRestartPrompt()
        }

        fun pickDot(host: String): () -> Unit = {
            EngineSettings.setCustomDns(this, host)
            showDnsRestartPrompt()
        }

        fun dohRow(
            labelRes: Int,
            host: String,
            iconRes: Int,
            presetValue: DnsPreset,
            section: String,
        ): DnsSheetRow = DnsSheetRow(
            LucentDialogs.Item(
                getString(labelRes),
                subtitle = dohAddress(host),
                iconRes = iconRes,
                checked = preset == presetValue,
            ),
            section,
            pickDoh(host),
        )

        fun dotRow(
            labelRes: Int,
            host: String,
            iconRes: Int,
            presetValue: DnsPreset,
            section: String,
        ): DnsSheetRow = DnsSheetRow(
            LucentDialogs.Item(
                getString(labelRes),
                iconRes = iconRes,
                checked = preset == presetValue,
            ),
            section,
            pickDot(host),
        )

        val rows: List<DnsSheetRow> = listOf(
            DnsSheetRow(
                LucentDialogs.Item(
                    getString(R.string.settings_secure_dns_off),
                    iconRes = R.drawable.ic_block,
                    checked = !dns.isCustom,
                ),
                null,
            ) {
                EngineSettings.setSystemDns(this)
                showDnsRestartPrompt()
            },
            dohRow(R.string.settings_secure_dns_cloudflare_doh, EngineSettings.DNS_DOH_CLOUDFLARE, R.drawable.ic_dns_cloudflare, DnsPreset.CLOUDFLARE_DOH, sectionPlain),
            dohRow(R.string.settings_secure_dns_google_doh, EngineSettings.DNS_DOH_GOOGLE, R.drawable.ic_dns_google, DnsPreset.GOOGLE_DOH, sectionPlain),
            dohRow(R.string.settings_secure_dns_quad9_doh, EngineSettings.DNS_DOH_QUAD9, R.drawable.ic_dns_quad9, DnsPreset.QUAD9_DOH, sectionPlain),
            dohRow(R.string.settings_secure_dns_adguard_doh, EngineSettings.DNS_DOH_ADGUARD, R.drawable.ic_dns_adguard, DnsPreset.ADGUARD_DOH, sectionBlock),
            dohRow(R.string.settings_secure_dns_hagezi_doh, EngineSettings.DNS_DOH_HAGEZI, R.drawable.ic_dns_hagezi, DnsPreset.HAGEZI_DOH, sectionBlock),
            dotRow(R.string.settings_secure_dns_cloudflare_dot, EngineSettings.DNS_CLOUDFLARE, R.drawable.ic_dns_cloudflare, DnsPreset.CLOUDFLARE_DOT, sectionDot),
            dotRow(R.string.settings_secure_dns_google_dot, EngineSettings.DNS_GOOGLE, R.drawable.ic_dns_google, DnsPreset.GOOGLE_DOT, sectionDot),
            dotRow(R.string.settings_secure_dns_quad9_dot, EngineSettings.DNS_QUAD9, R.drawable.ic_dns_quad9, DnsPreset.QUAD9_DOT, sectionDot),
            DnsSheetRow(
                LucentDialogs.Item(
                    getString(R.string.settings_secure_dns_custom),
                    subtitle = if (custom) formatDnsAddress(dns) else null,
                    iconRes = R.drawable.ic_dns,
                    checked = custom,
                ),
                sectionCustom,
            ) { promptCustomDnsServer() },
        )
        // Фильтр по названию/адресу/секции; sectionFor читает уже отфильтрованный список,
        // как в 0.5.10 (заголовок секции перед первой строкой своей секции).
        var filtered: List<DnsSheetRow> = rows
        LucentDialogs.searchSheet(
            this,
            getString(R.string.settings_secure_dns),
            getString(R.string.settings_secure_dns_search_hint),
            getString(R.string.settings_secure_dns_search_empty),
            getString(R.string.settings_secure_dns_search_empty_body),
            getString(R.string.settings_secure_dns_search_clear),
            rowsFor = { query ->
                val q = query.trim().lowercase()
                filtered = if (q.isEmpty()) rows else rows.filter { row ->
                    row.item.title.lowercase().contains(q) ||
                        row.item.subtitle?.lowercase()?.contains(q) == true ||
                        row.section?.lowercase()?.contains(q) == true
                }
                filtered.map { it.item }
            },
            onPick = { index -> filtered.getOrNull(index)?.action?.invoke() },
            sectionFor = { index -> filtered.getOrNull(index)?.section },
            footer = getString(R.string.settings_secure_dns_block_warning),
        )
    }

    private fun promptCustomDnsServer() {
        val current = EngineSettings.dnsSettings(this)
        // «Свой сервер» — это DoT (host:port, порт по умолчанию 853). Если сейчас выбран DoH,
        // не подставляем его https-адрес как DoT: иначе Cloudflare по умолчанию уехал бы на :443.
        val initial = if (current.isCustom && current.type != EngineSettings.DNS_TYPE_HTTPS) {
            formatHostPort(current.server, current.port)
        } else {
            formatHostPort(EngineSettings.DNS_CLOUDFLARE, EngineSettings.DNS_DEFAULT_PORT)
        }
        LucentDialogs.prompt(
            this,
            getString(R.string.settings_secure_dns_custom_title),
            getString(R.string.settings_secure_dns_custom_message),
            initial,
        ) { value ->
            if (value == null) {
                rebuild()
                return@prompt
            }
            val parsed = parseDnsServer(value)
            if (parsed == null) {
                android.widget.Toast.makeText(this, getString(R.string.settings_secure_dns_custom_invalid), android.widget.Toast.LENGTH_LONG).show()
                promptCustomDnsServer()
                return@prompt
            }
            EngineSettings.setCustomDns(this, parsed.first, parsed.second)
            showDnsRestartPrompt()
        }
    }

    /**
     * Разбирает ввод «host», «host:port», «[ipv6]:port», «ipv6». Без порта — 853 (DNS over TLS).
     * Возвращает null, если строка не похожа на адрес DNS-сервера.
     */
    private fun parseDnsServer(raw: String): Pair<String, Int>? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        var host = text
        var port = EngineSettings.DNS_DEFAULT_PORT
        if (text.startsWith("[")) {
            val close = text.indexOf(']')
            if (close <= 1) return null
            host = text.substring(1, close)
            val rest = text.substring(close + 1)
            if (rest.isNotEmpty()) {
                if (!rest.startsWith(":")) return null
                port = rest.substring(1).toIntOrNull() ?: return null
            }
        } else {
            val first = text.indexOf(':')
            if (first > 0 && first == text.lastIndexOf(':')) {
                host = text.substring(0, first)
                port = text.substring(first + 1).toIntOrNull() ?: return null
            }
        }
        if (host.isEmpty() || host.length > 253 || port !in 1..65535) return null
        // Только буквы/цифры/точка/дефис/подчёркивание/двоеточие (IPv6): без схемы, пути и пробелов.
        if (!host.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' || it == ':' }) return null
        return host to port
    }

    /**
     * После записи DNS-настройки: «Применится после перезапуска браузера» + «Перезапустить сейчас» / «Позже».
     * summary — что именно выбрано (для строки-пояснения); null — не показывать.
     */
    private fun showDnsRestartPrompt(summary: String? = dnsSubtitle()) {
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_dns_restart_title),
            listOf(
                LucentDialogs.Item(getString(R.string.settings_dns_restart_message), subtitle = summary, iconRes = R.drawable.ic_info),
                LucentDialogs.Item(getString(R.string.settings_dns_restart_now), iconRes = R.drawable.ic_refresh, accent = true),
                LucentDialogs.Item(getString(R.string.settings_dns_restart_later), iconRes = R.drawable.ic_timer),
            ),
            onDismiss = { rebuild() },
        ) { index ->
            when (index) {
                // Сессия уже сохранена в LadybirdActivity.onPause, пока открыт экран настроек.
                1 -> LadybirdActivity.restartCurrentProcess(this)
                else -> rebuild()
            }
        }
    }

    // ------------------------------------------------------------------
    // 0.3.1: «Загрузки» — потоки на загрузку (SharedPreferences + живой Settings движка)
    // ------------------------------------------------------------------

    private fun downloadThreadsLabel(value: Int): String = when (value) {
        BrowserPrefs.DOWNLOAD_THREADS_AUTO -> getString(R.string.settings_download_threads_auto)
        else -> getString(R.string.settings_download_threads_n, value)
    }

    private fun downloadThreadsSubtitle(): String =
        getString(R.string.settings_download_threads_sub, downloadThreadsLabel(BrowserPrefs.downloadThreads(this)))

    private fun showDownloadThreadsSheet() {
        val current = BrowserPrefs.downloadThreads(this)
        val options = listOf(
            1 to R.string.settings_download_threads_n,
            2 to R.string.settings_download_threads_n,
            4 to R.string.settings_download_threads_n,
            BrowserPrefs.DOWNLOAD_THREADS_AUTO to R.string.settings_download_threads_auto,
        )
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_download_threads),
            options.map { (value, labelRes) ->
                val label = if (value == BrowserPrefs.DOWNLOAD_THREADS_AUTO) getString(labelRes) else getString(labelRes, value)
                LucentDialogs.Item(label, iconRes = R.drawable.ic_speed, checked = value == current)
            },
            body = getString(R.string.settings_download_threads_hint),
        ) { index ->
            val chosen = options.getOrNull(index)?.first ?: return@sheet
            BrowserPrefs.setDownloadThreads(this, chosen)
            // Применяем сразу к живому Settings движка (в памяти), без перезапуска: действует на новые
            // загрузки, уже идущие сохраняют своё число соединений.
            DownloadsRepo.applyEngineSettings(this)
            rebuild()
        }
    }

    private fun confirmClearVisits() {
        LucentDialogs.confirm(
            this,
            getString(R.string.settings_clear_history_confirm),
            getString(R.string.settings_clear_history_message),
            getString(R.string.settings_clear),
        ) {
            visitStore.clear()
            java.io.File(filesDir, "favicons").deleteRecursively()
            rebuild()
        }
    }

    /**
     * 168: шторка «Обратная связь». LucentDialogs.sheet сам закрывает диалог перед вызовом onPick
     * (picked = true, поэтому onDismiss не срабатывает), а openUrl() запускает LadybirdActivity
     * с ACTION_VIEW и вызывает finish() — настройки и шторка закрываются, «Назад» возвращает в браузер.
     */
    private fun showFeedbackSheet() {
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_feedback),
            listOf(
                LucentDialogs.Item(getString(R.string.settings_feedback_bug), iconRes = R.drawable.ic_bug),
                LucentDialogs.Item(getString(R.string.settings_feedback_discussions), iconRes = R.drawable.ic_forum),
                LucentDialogs.Item(getString(R.string.settings_feedback_vk), iconRes = R.drawable.ic_vk),
                LucentDialogs.Item(getString(R.string.settings_feedback_site), iconRes = R.drawable.ic_globe),
            ),
        ) { index ->
            when (index) {
                0 -> openUrl(FEEDBACK_ISSUES_URL)
                1 -> openUrl(FEEDBACK_DISCUSSIONS_URL)
                2 -> openUrl(FEEDBACK_VK_URL)
                3 -> openUrl(FEEDBACK_SITE_URL)
            }
        }
    }

    private fun openUrl(url: String) {
        startActivity(
            Intent(this, LadybirdActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(Uri.parse(url))
        )
        finish()
    }

    private fun checkForUpdates() {
        android.widget.Toast.makeText(this, getString(R.string.update_checking), android.widget.Toast.LENGTH_SHORT).show()
        Thread({
            val result = UpdateChecker.check(applicationContext, force = true)
            runOnUiThread {
                val update = result.update
                if (update == null) {
                    val message = result.error ?: getString(R.string.update_no_updates, UpdateChecker.currentVersionName(this))
                    android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                LucentDialogs.changelogSheet(
                    this,
                    title = getString(R.string.update_available_title, update.versionName),
                    subtitle = getString(R.string.update_you_have, UpdateChecker.currentVersionName(this)),
                    lines = update.changelog,
                    primary = getString(R.string.update_download_install),
                    later = getString(R.string.update_later),
                    onPrimary = { UpdateInstaller.downloadAndInstall(this, update) },
                )
            }
        }, "update-check").start()
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (error: Exception) {
        "?"
    }

    private fun versionCode(): Long = try {
        packageManager.getPackageInfo(packageName, 0).longVersionCode
    } catch (error: Exception) {
        0L
    }

    /** Подпись строки «Версия»: 0.6.0 · vc80. */
    private fun versionSubtitle(): String = "${versionName()} · vc${versionCode()}"

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
