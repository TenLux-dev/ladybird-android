/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption


/** Log.w, безопасный для JVM unit-тестов (android.util.Log там не замокан). */
private fun startLogW(message: String) {
    try {
        Log.w("LBSwap", message)
    } catch (_: Throwable) {
    }
}

/** 0.6: типы виджетов стартовой (MVP-1: search / top_sites / clock / note). */
object StartWidgets {
    const val SEARCH = "search"
    const val TOP_SITES = "top_sites"
    const val CLOCK = "clock"
    const val NOTE = "note"
    /** 0.6: «Эфир» — мини-плеер интернет-радио (2×1 основной, 2×2, 1×1). */
    const val RADIO = "radio"

    val KNOWN = setOf(SEARCH, TOP_SITES, CLOCK, NOTE, RADIO)

    /** «Личные» виджеты: в приватном режиме не показываем (данные — из локального журнала/заметок). */
    val PERSONAL = setOf(TOP_SITES, NOTE)

    const val SPAN_1X1 = "1x1"
    const val SPAN_2X1 = "2x1"
    const val SPAN_2X2 = "2x2"
    val SPANS = setOf(SPAN_1X1, SPAN_2X1, SPAN_2X2)

    fun spansTwoColumns(span: String): Boolean = span != SPAN_1X1
    fun isTall(span: String): Boolean = span == SPAN_2X2

    fun defaultSpan(type: String): String = when (type) {
        CLOCK -> SPAN_1X1
        NOTE -> SPAN_2X1
        RADIO -> SPAN_2X1
        else -> SPAN_2X1
    }

    /** Допустимые размеры для adding: у поиска/топ-сайтов — только 2×1. */
    fun allowedSpans(type: String): List<String> = when (type) {
        SEARCH -> listOf(SPAN_2X1)
        TOP_SITES -> listOf(SPAN_2X1)
        CLOCK -> listOf(SPAN_1X1, SPAN_2X1)
        NOTE -> listOf(SPAN_2X1, SPAN_2X2, SPAN_1X1)
        RADIO -> listOf(SPAN_2X1, SPAN_2X2, SPAN_1X1)
        else -> emptyList()
    }

    fun titleRes(type: String): Int = when (type) {
        SEARCH -> R.string.start_widget_search
        TOP_SITES -> R.string.start_widget_top_sites
        CLOCK -> R.string.start_widget_clock
        NOTE -> R.string.start_widget_note
        RADIO -> R.string.radio_app_name
        else -> R.string.start_widget_unknown
    }
}

/** Один виджет в модели: id/type/span/order/params (см. JSON-схему start_layout.json). */
data class StartItem(
    val id: String,
    val type: String,
    val span: String,
    val order: Int = 0,
    val params: JSONObject = JSONObject(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("type", type)
        .put("span", span)
        .put("order", order)
        .put("params", params)
}

data class StartPage(val id: Int, val items: List<StartItem>)

/**
 * 0.6: layout стартовой — 3 страницы × сетка 2 колонки; файл `filesDir/start_layout.json` (tmp + rename).
 * Валидация всегда возвращает пригодную модель (3 страницы, поиск на месте, лимиты, известные типы).
 */
data class StartLayout(
    val version: Int = VERSION,
    val initialPage: Int = 1,
    val pages: List<StartPage> = emptyList(),
) {
    fun toJson(): JSONObject {
        val pagesArr = JSONArray()
        for (page in pages) {
            val items = JSONArray()
            for (item in page.items) items.put(item.toJson())
            pagesArr.put(JSONObject().put("id", page.id).put("items", items))
        }
        return JSONObject().put("version", version).put("initialPage", initialPage).put("pages", pagesArr)
    }

    companion object {
        const val VERSION = 1
        const val PAGE_COUNT = 3
        const val MAX_ITEMS = 16
        const val MAX_PER_PAGE = 8
        private const val TAG = "LBSwap"

        fun default(): StartLayout = StartLayout(
            VERSION,
            1,
            listOf(
                StartPage(0, listOf(StartItem("note-1", StartWidgets.NOTE, StartWidgets.SPAN_2X2, 0))),
                StartPage(
                    1,
                    listOf(
                        StartItem("search", StartWidgets.SEARCH, StartWidgets.SPAN_2X1, 0, JSONObject().put("required", true)),
                        StartItem("top_sites", StartWidgets.TOP_SITES, StartWidgets.SPAN_2X1, 1),
                        StartItem("clock", StartWidgets.CLOCK, StartWidgets.SPAN_1X1, 2),
                    ),
                ),
                StartPage(2, emptyList()),
            ),
        )

        fun parse(raw: String?): StartLayout {
            if (raw.isNullOrBlank()) return default()
            return try {
                fromJson(JSONObject(raw))
            } catch (error: Exception) {
                startLogW("start_layout: битый JSON — дефолт (${error.message})")
                default()
            }
        }

        fun fromJson(root: JSONObject): StartLayout {
            val pagesArr = root.optJSONArray("pages") ?: return default()
            val listed = ArrayList<MutableList<StartItem>>(PAGE_COUNT)
            repeat(PAGE_COUNT) { listed.add(ArrayList()) }
            for (pi in 0 until pagesArr.length()) {
                val pageObj = pagesArr.optJSONObject(pi) ?: continue
                val pageId = pageObj.optInt("id", pi)
                if (pageId !in 0 until PAGE_COUNT) continue
                val itemsArr = pageObj.optJSONArray("items") ?: continue
                val sorted = ArrayList<Pair<Int, StartItem>>()
                for (ii in 0 until itemsArr.length()) {
                    val obj = itemsArr.optJSONObject(ii) ?: continue
                    val type = obj.optString("type", "")
                    if (type !in StartWidgets.KNOWN) {
                        startLogW("start_layout: неизвестный тип '$type' пропущен")
                        continue
                    }
                    var span = obj.optString("span", "")
                    if (span !in StartWidgets.SPANS || span !in StartWidgets.allowedSpans(type)) {
                        startLogW("start_layout: span '$span' для '$type' недопустим — беру ${StartWidgets.defaultSpan(type)}")
                        span = StartWidgets.defaultSpan(type)
                    }
                    val params = obj.optJSONObject("params") ?: JSONObject()
                    sorted.add(obj.optInt("order", ii) to StartItem(obj.optString("id", ""), type, span, obj.optInt("order", ii), params))
                }
                sorted.sortBy { it.first }
                listed[pageId].addAll(sorted.map { it.second })
            }

            // Поиск: ровно один, required. Если он есть — остаётся где стоял; если нет — первым на центр.
            var chosen: StartItem? = null
            var chosenPage = 1
            var chosenIndex = 0
            outer@ for (p in 0 until PAGE_COUNT) {
                for ((i, item) in listed[p].withIndex()) {
                    if (item.type == StartWidgets.SEARCH) {
                        chosen = item
                        chosenPage = p
                        chosenIndex = i
                        break@outer
                    }
                }
            }
            for (p in 0 until PAGE_COUNT) listed[p].removeAll { it.type == StartWidgets.SEARCH }
            val search = chosen ?: StartItem("search", StartWidgets.SEARCH, StartWidgets.SPAN_2X1, 0, JSONObject().put("required", true))
            val searchPage = if (chosen != null) chosenPage else 1
            val searchAt = if (chosen != null) chosenIndex else 0
            listed[searchPage].add(searchAt.coerceIn(0, listed[searchPage].size), search)

            // id (уникальные), порядок (0..n-1), лимиты.
            val seen = HashSet<String>()
            var total = 0
            val out = ArrayList<StartPage>(PAGE_COUNT)
            for (p in 0 until PAGE_COUNT) {
                val items = ArrayList<StartItem>()
                for (item in listed[p]) {
                    if (total >= MAX_ITEMS || items.size >= MAX_PER_PAGE) {
                        startLogW("start_layout: лимит — '${item.id}' обрезан")
                        continue
                    }
                    var id = item.id
                    if (id.isBlank() || !seen.add(id)) {
                        var n = 1
                        do {
                            id = "${item.type}-$n"
                            n++
                        } while (!seen.add(id))
                    }
                    items.add(item.copy(id = id, order = items.size))
                    total++
                }
                out.add(StartPage(p, items))
            }
            return StartLayout(VERSION, 1, out)
        }

        /** Нормализует произвольный набор страниц (после правок в UI): размер, поиск, лимиты, порядок. */
        fun normalize(pages: List<StartPage>): StartLayout {
            val root = JSONObject()
            val arr = JSONArray()
            for (p in 0 until PAGE_COUNT) {
                val page = pages.getOrNull(p) ?: StartPage(p, emptyList())
                val items = JSONArray()
                for (item in page.items) items.put(item.toJson())
                arr.put(JSONObject().put("id", p).put("items", items))
            }
            root.put("version", VERSION).put("initialPage", 1).put("pages", arr)
            return fromJson(root)
        }
    }
}

/** Хранилище `filesDir/start_layout.json`: атомарная запись (tmp + fsync + rename). */
object StartLayoutStore {
    private const val TAG = "LBSwap"
    private const val FILE_NAME = "start_layout.json"

    fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    fun load(context: Context): StartLayout {
        return try {
            val f = file(context)
            if (f.exists()) StartLayout.parse(f.readText()) else StartLayout.default()
        } catch (error: Exception) {
            startLogW("start_layout: чтение не удалось — дефолт (${error.message})")
            StartLayout.default()
        }
    }

    fun save(context: Context, layout: StartLayout): Boolean {
        return try {
            val target = file(context)
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "$FILE_NAME.tmp")
            FileOutputStream(tmp).use { out ->
                out.write(layout.toJson().toString().toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (error: Exception) {
                if (!tmp.renameTo(target)) {
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
            true
        } catch (error: Exception) {
            startLogW("start_layout: запись не удалась (${error.message})")
            false
        }
    }
}
