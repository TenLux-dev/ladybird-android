/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import java.net.URLEncoder

/**
 * Поисковики по умолчанию и разбор того, что ввели в адресную строку.
 *
 * Шаблон содержит %s — туда подставляется URL-энкодированный запрос.
 * Пока дефолт DuckDuckGo (html-эндпоинт отдаёт готовый HTML без JS и стабильно рендерится),
 * но выбор уже хранится в настройках приложения и позже будет доступен в UI.
 */
object SearchEngine {
    private const val PREFS = "browser_prefs"
    private const val KEY_ENGINE = "search_engine"
    const val DEFAULT_ID = "duckduckgo"

    data class Engine(val id: String, val title: String, val template: String)

    val engines: List<Engine> = listOf(
        Engine("duckduckgo", "DuckDuckGo", "https://html.duckduckgo.com/html/?q=%s"),
        Engine("google", "Google", "https://www.google.com/search?q=%s"),
        Engine("yandex", "Yandex", "https://yandex.ru/search/?text=%s"),
        Engine("bing", "Bing", "https://www.bing.com/search?q=%s"),
        Engine("startpage", "Startpage", "https://www.startpage.com/sp/search?query=%s"),
        Engine("mailru", "Mail.ru", "https://go.mail.ru/search?q=%s"),
    )

    fun activeId(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ENGINE, DEFAULT_ID) ?: DEFAULT_ID

    fun setActiveId(context: Context, id: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ENGINE, id).apply()
    }

    fun active(context: Context): Engine =
        engines.firstOrNull { it.id == activeId(context) } ?: engines.first()

    fun searchUrl(context: Context, query: String): String =
        active(context).template.format(URLEncoder.encode(query, "UTF-8"))

    /**
     * Превращает то, что ввёл пользователь, в URL:
     * - полный URL со схемой — как есть;
     * - похоже на домен — добавляем https://;
     * - всё остальное — поисковый запрос в выбранном поисковике.
     */
    fun resolve(context: Context, raw: String): String {
        val input = raw.trim()
        if (input.isEmpty())
            return input
        if (input.startsWith("http://") || input.startsWith("https://") ||
            input.startsWith("about:") || input.startsWith("file:")
        )
            return input
        val looksLikeDomain = input.contains('.') && !input.contains(' ') &&
            Regex("^[A-Za-z0-9.-]+(?::[0-9]+)?(/.*)?$").matches(input)
        if (looksLikeDomain)
            return "https://$input"
        return searchUrl(context, input)
    }
}
