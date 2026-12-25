/*
 * Copyright (c) 2026-present, the TenLux developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import java.net.URLEncoder

/**
 * B2 (lb245): чистая (без Android/org.json) логика проверки обновлений расширений
 * через AMO API v5. JSON-разбор и сеть живут в ExtensionsActivity; здесь — то,
 * что можно проверить обычным host-тестом JUnit.
 */
internal object ExtensionUpdates {
    /** Результат запроса к addons.mozilla.org. */
    data class Lookup(val status: Status, val version: String = "", val url: String = "") {
        enum class Status { FOUND, NOT_FOUND, FAILED }
    }

    /** AMO API v5: карточка дополнения по GUID (browser_specific_settings.gecko.id). */
    fun amoUrl(guid: String): String =
        "https://addons.mozilla.org/api/v5/addons/addon/" + URLEncoder.encode(guid, "UTF-8") + "/"

    /**
     * Сравнивает версии по числовым частям ("1.77.4" > "1.77.2", "1.10" > "1.9").
     * Нечисловой хвост части отбрасывается; если числовые части равны — сравниваем строки.
     */
    fun compareVersions(a: String, b: String): Int {
        val left = a.trim().split('.')
        val right = b.trim().split('.')
        for (index in 0 until maxOf(left.size, right.size)) {
            val x = left.getOrNull(index)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
            val y = right.getOrNull(index)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
            if (x != y)
                return if (x < y) -1 else 1
        }
        return a.trim().compareTo(b.trim())
    }

    fun isNewer(candidate: String, installed: String): Boolean = compareVersions(candidate, installed) > 0
}
