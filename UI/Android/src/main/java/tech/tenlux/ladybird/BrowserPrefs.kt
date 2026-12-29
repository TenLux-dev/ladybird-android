/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context

/** Общие настройки браузера: поисковик и вид стартовой страницы. */
object BrowserPrefs {
    private const val PREFS = "browser_prefs"
    private const val KEY_START_PAGE = "start_page_style"

    const val START_PAGE_FULL = "full"
    // 0.5.10: пасхалка №1 — версия, на которой уже показали сценку в hint поиска (1 раз на версию).
    private const val KEY_LAST_SEEN_VERSION_CODE = "last_seen_version_code"
    const val START_PAGE_MINIMAL = "minimal"
    private const val KEY_DESKTOP_MODE = "desktop_mode"
    // 0.5.10: метаданные групп вкладок (цвет 0..7 и свёрнутость) — JSON в browser_prefs.
    private const val KEY_TAB_GROUP_META = "tab_group_meta"
    // 0.6: зеркало свёрнутых групп компактных настроек (Settings.json движок может перезаписать).
    private const val KEY_SETTINGS_COLLAPSED_GROUPS = "settings_collapsed_groups"

    // 0.3.1: «Выгружать неактивные вкладки» — через сколько минут скрытости освобождать WebView.
    // 0 — никогда (выключено). Значение читается LadybirdActivity на каждом тике таймера и при
    // onTrimMemory, поэтому применяется без перезапуска приложения.
    private const val KEY_DISCARD_MINUTES = "discard_inactive_minutes"
    const val DISCARD_NEVER = 0
    const val DISCARD_30_MIN = 30
    const val DISCARD_2_HOURS = 120
    const val DISCARD_24_HOURS = 1440
    const val DISCARD_DEFAULT_MINUTES = DISCARD_2_HOURS
    val DISCARD_OPTIONS = intArrayOf(DISCARD_NEVER, DISCARD_30_MIN, DISCARD_2_HOURS, DISCARD_24_HOURS)

    fun lastSeenVersionCode(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_SEEN_VERSION_CODE, 0L)

    fun setLastSeenVersionCode(context: Context, code: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_SEEN_VERSION_CODE, code).apply()
    }

    fun startPageStyle(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_START_PAGE, START_PAGE_FULL) ?: START_PAGE_FULL

    fun setStartPageStyle(context: Context, style: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_START_PAGE, style).apply()
    }

    fun isMinimalStartPage(context: Context): Boolean =
        startPageStyle(context) == START_PAGE_MINIMAL

    /** «Версия для ПК»: десктопный User-Agent и широкий вьюпорт. */
    fun isDesktopMode(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DESKTOP_MODE, false)

    fun setDesktopMode(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DESKTOP_MODE, enabled).apply()
    }

    /** Минуты скрытости до выгрузки неактивной вкладки; 0 — выгрузка выключена. */
    fun discardInactiveMinutes(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_DISCARD_MINUTES, DISCARD_DEFAULT_MINUTES)
        return if (stored in DISCARD_OPTIONS) stored else DISCARD_DEFAULT_MINUTES
    }

    fun setDiscardInactiveMinutes(context: Context, minutes: Int) {
        val value = if (minutes in DISCARD_OPTIONS) minutes else DISCARD_DEFAULT_MINUTES
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_DISCARD_MINUTES, value).apply()
    }

    // 0.3.1: «Загрузки» — сколько соединений разрешить FileDownloader на одну загрузку.
    // 1/2/4 — конкретное число, 0 = «Авто» (движковый дефолт 4). Значение — источник правды:
    // DownloadsRepo.applyEngineSettings читает его при старте и применяет к Settings движка в памяти.
    private const val KEY_DOWNLOAD_THREADS = "download_threads"
    const val DOWNLOAD_THREADS_AUTO = 0
    const val DOWNLOAD_THREADS_DEFAULT = 4
    val DOWNLOAD_THREAD_OPTIONS = intArrayOf(1, 2, 4, DOWNLOAD_THREADS_AUTO)

    fun downloadThreads(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_DOWNLOAD_THREADS, DOWNLOAD_THREADS_AUTO)
        return if (stored in DOWNLOAD_THREAD_OPTIONS) stored else DOWNLOAD_THREADS_AUTO
    }

    fun setDownloadThreads(context: Context, threads: Int) {
        val value = if (threads in DOWNLOAD_THREAD_OPTIONS) threads else DOWNLOAD_THREADS_AUTO
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_DOWNLOAD_THREADS, value).apply()
    }

    /** Фактическое число соединений для движка: «Авто» = дефолт FileDownloader (4). */
    fun effectiveDownloadThreads(context: Context): Int {
        val value = downloadThreads(context)
        return if (value == DOWNLOAD_THREADS_AUTO) DOWNLOAD_THREADS_DEFAULT else value
    }

    // PW-138 (M2): «Никогда для сайта» — origin'ы, для которых не предлагаем сохранять пароли.
    // Не секрет, поэтому обычный SharedPreferences; сравнение — по каноническому https-origin.
    private const val KEY_PASSWORD_NEVER = "password_never_origins"

    fun passwordNeverOrigins(context: Context): Set<String> {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_PASSWORD_NEVER, null) ?: return emptySet()
        // Копия: внутренний Set из SharedPreferences мутировать нельзя.
        return HashSet(stored)
    }

    fun addPasswordNeverOrigin(context: Context, origin: String) {
        val canonical = PasswordOrigins.httpsOrigin(origin) ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val next = HashSet(prefs.getStringSet(KEY_PASSWORD_NEVER, null) ?: emptySet())
        next.add(canonical)
        prefs.edit().putStringSet(KEY_PASSWORD_NEVER, next).apply()
    }

    /**
     * PW-157: убрать origin из «Никогда не предлагать для сайтов» (экран «Пароли»).
     * Чистим и канонический https-origin, и исходную строку — на случай legacy-записи не в
     * канонической форме (addPasswordNeverOrigin всегда пишет canonical). После этого браузер
     * снова может предлагать сохранять/обновлять пароли для сайта. Возвращает true, если
     * запись реально была.
     */
    fun removePasswordNeverOrigin(context: Context, origin: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_PASSWORD_NEVER, null) ?: return false
        val next = HashSet(current)
        var changed = next.remove(origin)
        val canonical = PasswordOrigins.httpsOrigin(origin)
        if (canonical != null && canonical != origin)
            changed = next.remove(canonical) || changed
        if (!changed) return false
        prefs.edit().putStringSet(KEY_PASSWORD_NEVER, next).apply()
        return true
    }

    // v186: Reader mode — обычная (не экспериментальная) функция основного меню: пункт
    // «Режим чтения» виден, когда применим к текущей вкладке. Здесь — только настройки
    // читалки (шрифт/тема), общие и не приватные.
    private const val KEY_READER_FONT_PX = "reader_font_px"
    private const val KEY_READER_THEME = "reader_theme"
    const val READER_FONT_MIN_PX = 15
    const val READER_FONT_MAX_PX = 26
    const val READER_FONT_DEFAULT_PX = 19
    const val READER_FONT_STEP_PX = 1

    fun readerFontPx(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_READER_FONT_PX, READER_FONT_DEFAULT_PX)
        return stored.coerceIn(READER_FONT_MIN_PX, READER_FONT_MAX_PX)
    }

    fun setReaderFontPx(context: Context, px: Int) {
        val value = px.coerceIn(READER_FONT_MIN_PX, READER_FONT_MAX_PX)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_READER_FONT_PX, value).apply()
    }

    /** "auto" | "light" | "sepia" | "dark"; auto — по теме приложения. */
    fun readerTheme(context: Context): String {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_READER_THEME, ReaderMode.READER_THEME_AUTO) ?: ReaderMode.READER_THEME_AUTO
        return if (stored in setOf(
                ReaderMode.READER_THEME_AUTO, ReaderMode.READER_THEME_LIGHT,
                ReaderMode.READER_THEME_SEPIA, ReaderMode.READER_THEME_DARK)) stored
        else ReaderMode.READER_THEME_AUTO
    }

    fun setReaderTheme(context: Context, theme: String) {
        val value = if (theme in setOf(
                ReaderMode.READER_THEME_AUTO, ReaderMode.READER_THEME_LIGHT,
                ReaderMode.READER_THEME_SEPIA, ReaderMode.READER_THEME_DARK)) theme
        else ReaderMode.READER_THEME_AUTO
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_READER_THEME, value).apply()
    }

    // ------------------------------------------------------------------
    // 0.5.10: нижний трей действий (4 слота + «настроить»). Слоты хранятся
    // в SharedPreferences как tray_button_<1..4>; по умолчанию
    // Новая вкладка / Назад / Вперёд / Закладки (как в APK 0.5.10).
    // ------------------------------------------------------------------
    private const val KEY_TRAY_BUTTON_PREFIX = "tray_button_"
    const val TRAY_ACTION_NONE = "none"
    const val TRAY_ACTION_NEW_TAB = "new_tab"
    const val TRAY_ACTION_NEW_PRIVATE_TAB = "new_private_tab"
    const val TRAY_ACTION_BACK = "back"
    const val TRAY_ACTION_FORWARD = "forward"
    const val TRAY_ACTION_RELOAD = "reload"
    const val TRAY_ACTION_SHARE = "share"
    const val TRAY_ACTION_FIND_IN_PAGE = "find_in_page"
    const val TRAY_ACTION_READER = "reader"
    const val TRAY_ACTION_BOOKMARKS = "bookmarks"
    const val TRAY_ACTION_HISTORY = "history"
    const val TRAY_ACTION_DOWNLOADS = "downloads"

    val TRAY_ACTIONS: List<String> = listOf(
        TRAY_ACTION_NONE, TRAY_ACTION_NEW_TAB, TRAY_ACTION_NEW_PRIVATE_TAB, TRAY_ACTION_BACK,
        TRAY_ACTION_FORWARD, TRAY_ACTION_RELOAD, TRAY_ACTION_SHARE, TRAY_ACTION_FIND_IN_PAGE,
        TRAY_ACTION_READER, TRAY_ACTION_BOOKMARKS, TRAY_ACTION_HISTORY, TRAY_ACTION_DOWNLOADS,
    )
    val TRAY_DEFAULT_ACTIONS: List<String> = listOf(
        TRAY_ACTION_NEW_TAB, TRAY_ACTION_BACK, TRAY_ACTION_FORWARD, TRAY_ACTION_BOOKMARKS,
    )

    /** Действие слота 1..4; неизвестное/пустое значение — дефолт слота. */
    fun trayAction(context: Context, slot: Int): String {
        val default = TRAY_DEFAULT_ACTIONS[(slot - 1).coerceIn(0, TRAY_DEFAULT_ACTIONS.lastIndex)]
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TRAY_BUTTON_PREFIX + slot, null)
        return if (stored == null || stored !in TRAY_ACTIONS) default else stored
    }

    fun setTrayAction(context: Context, slot: Int, action: String) {
        if (slot !in 1..4) return
        val value = if (action in TRAY_ACTIONS) action else TRAY_ACTION_NONE
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TRAY_BUTTON_PREFIX + slot, value).apply()
    }

    /** Четыре действия слотов по порядку (для ActionsTrayView.setSlots). */
    fun trayActions(context: Context): List<String> = (1..4).map { trayAction(context, it) }

    // ------------------------------------------------------------------
    // 0.5.10: метаданные групп вкладок. Хранятся по имени группы: цвет (индекс в
    // TabSwitcherView.GROUP_COLORS, 0..7) и свёрнута ли группа в свитчере. Сами вкладки
    // помнят только имя группы (TabState.group).
    // ------------------------------------------------------------------
    data class TabGroupMeta(val color: Int, val collapsed: Boolean)

    fun tabGroupMeta(context: Context): MutableMap<String, TabGroupMeta> {
        val result = LinkedHashMap<String, TabGroupMeta>()
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TAB_GROUP_META, null) ?: return result
        try {
            val json = org.json.JSONObject(raw)
            val keys = json.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                val obj = json.optJSONObject(name) ?: continue
                result[name] = TabGroupMeta(
                    obj.optInt("c", 0).coerceIn(0, 7),
                    obj.optBoolean("k", false),
                )
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun setTabGroupMeta(context: Context, meta: Map<String, TabGroupMeta>) {
        val json = org.json.JSONObject()
        for ((name, value) in meta) {
            json.put(
                name,
                org.json.JSONObject().put("c", value.color.coerceIn(0, 7)).put("k", value.collapsed),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TAB_GROUP_META, json.toString()).apply()
    }

    // ------------------------------------------------------------------
    // 0.6: зеркало `settingsCollapsedGroups` из Settings.json. Движок переписывает Settings.json
    // своим serialize_json() и незнакомый ключ теряет — тогда берём состояние отсюда и
    // возвращаем ключ в Settings.json (см. SettingsActivity.loadCollapsedGroups).
    // null — зеркала ещё нет (первый запуск / чистая установка).
    // ------------------------------------------------------------------
    fun settingsCollapsedGroups(context: Context): Set<String>? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_SETTINGS_COLLAPSED_GROUPS)) return null
        return prefs.getStringSet(KEY_SETTINGS_COLLAPSED_GROUPS, null)?.toSet() ?: emptySet()
    }

    fun setSettingsCollapsedGroups(context: Context, groups: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_SETTINGS_COLLAPSED_GROUPS, HashSet(groups)).apply()
    }
}
