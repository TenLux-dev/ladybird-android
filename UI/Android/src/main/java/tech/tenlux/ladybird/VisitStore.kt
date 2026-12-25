/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/**
 * Локальный журнал посещений для плиток стартовой страницы.
 *
 * Хранится только на устройстве, никуда не отправляется. Для каждой страницы держим
 * хост, последний URL и счётчик заходов, чтобы плитки шли по частоте, а «недавно» — по времени.
 */
class VisitStore(context: Context) {
    private val prefs = context.getSharedPreferences("visits", Context.MODE_PRIVATE)

    data class Visit(
        val url: String,
        val host: String,
        val count: Int,
        val lastVisit: Long,
        val faviconPath: String? = null,
    )

    private fun load(): MutableList<Visit> {
        val raw = prefs.getString(KEY, "[]") ?: "[]"
        val result = mutableListOf<Visit>()
        try {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val url = item.optString("url", "")
                val host = item.optString("host", "")
                if (url.isEmpty() || host.isEmpty())
                    continue
                val icon = item.optString("icon", "")
                result.add(
                    Visit(url, host, item.optInt("count", 1), item.optLong("last", 0L), icon.ifEmpty { null })
                )
            }
        } catch (error: Exception) {
            android.util.Log.w("LadybirdStart", "журнал посещений не разобрался: $error")
        }
        return result
    }

    private fun save(visits: List<Visit>) {
        val array = JSONArray()
        visits.take(MAX_ENTRIES).forEach { visit ->
            array.put(JSONObject().apply {
                put("url", visit.url)
                put("host", visit.host)
                put("count", visit.count)
                put("last", visit.lastVisit)
                if (visit.faviconPath != null)
                    put("icon", visit.faviconPath)
            })
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    /** Запоминает заход на страницу. Служебные адреса (about:, file:) пропускаем. */
    fun record(rawUrl: String) {
        if (rawUrl.isEmpty() || rawUrl.startsWith("about:") || rawUrl.startsWith("file:") || rawUrl.startsWith("data:"))
            return
        val parsed = try {
            URI(rawUrl)
        } catch (error: Exception) {
            return
        }
        val host = parsed.host ?: return
        if (host.isEmpty())
            return

        val visits = load()
        val existing = visits.firstOrNull { it.host.equals(host, ignoreCase = true) }
        if (existing != null) {
            visits.remove(existing)
            visits.add(
                existing.copy(url = rawUrl, count = existing.count + 1, lastVisit = System.currentTimeMillis())
            )
        } else {
            visits.add(Visit(rawUrl, host, 1, System.currentTimeMillis()))
        }
        save(visits.sortedByDescending { it.lastVisit })
    }

    /** Запоминает путь к сохранённой иконке сайта. */
    fun setFavicon(host: String, path: String) {
        val visits = load()
        val index = visits.indexOfFirst { it.host.equals(host, ignoreCase = true) }
        if (index < 0)
            return
        visits[index] = visits[index].copy(faviconPath = path)
        save(visits)
    }

    /** Полностью очищает журнал посещений. */
    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    /** Самые частые сайты — для плиток. */
    fun frequent(limit: Int): List<Visit> =
        load().sortedWith(compareByDescending<Visit> { it.count }.thenByDescending { it.lastVisit }).take(limit)

    /** Последние заходы — для списка «недавно». */
    fun recent(limit: Int): List<Visit> =
        load().sortedByDescending { it.lastVisit }.take(limit)

    private companion object {
        const val KEY = "entries"
        const val MAX_ENTRIES = 60
    }
}
