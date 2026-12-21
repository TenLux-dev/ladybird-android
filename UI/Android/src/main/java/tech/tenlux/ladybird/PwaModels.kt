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
import java.security.MessageDigest
import java.util.Locale

/**
 * B6b (PWA shell): модель Web App Manifest, разобранная из JSON-моста B6a
 * (`WebView::WebAppManifestUpdate::to_json` — см. B6A-MANIFEST-240.md §2.3).
 *
 * Мост присылает состояния `pending | none | ok | error | unsupported`. Поля `ok`:
 * name/short_name/display_name/start_url/scope/display/theme_color_argb/background_color_argb/
 * icons[]/icon_192/icon_512/best_icon/best_maskable_icon/installable/installability_blockers.
 * Здесь только чтение и правила (без Android-зависимостей, кроме org.json) — чтобы логику
 * можно было прогнать JVM-тестами.
 */
data class PwaManifest(
    val state: String = "none",
    val documentUrl: String = "",
    val manifestUrl: String = "",
    val error: String = "",
    val name: String = "",
    val shortName: String = "",
    val displayName: String = "",
    val startUrl: String = "",
    val scope: String = "",
    val display: String = "browser",
    val themeColorArgb: Int? = null,
    val backgroundColorArgb: Int? = null,
    val bestIcon: String? = null,
    val bestMaskableIcon: String? = null,
    val icon192: String? = null,
    val icon512: String? = null,
    val maskableIcon192: String? = null,
    val maskableIcon512: String? = null,
    val installable: Boolean = false,
    val blockers: List<String> = emptyList(),
) {
    val isOk: Boolean get() = state == "ok"

    /**
     * Честная «установка» возможна, только если движок сказал ok+installable и start_url
     * http(s). Иначе — ярлык (обычная вкладка Limes). Право на установку остаётся по манифесту
     * (B6a): service worker для отдельного окна не обязателен, но офлайн-режим (B6d/W2) работает,
     * только если сайт сам сохранил страницы через service worker — это и говорит подсказка
     * шторки установки (pwa_install_hint / pwa_install_hint_sw).
     */
    val effectivelyInstallable: Boolean
        get() = isOk && installable && PwaUrls.isHttp(startUrl) &&
            (documentUrl.isEmpty() || PwaUrls.origin(startUrl) == PwaUrls.origin(documentUrl))

    /** Имя для ярлыка/окна: display_name → name → short_name → заголовок страницы → хост. */
    fun appLabel(documentTitle: String, fallbackUrl: String): String {
        val candidate = displayName.trim().ifEmpty { name.trim() }.ifEmpty { shortName.trim() }
            .ifEmpty { documentTitle.trim() }.ifEmpty { PwaUrls.hostOf(fallbackUrl) }
        return candidate.ifEmpty { PwaUrls.hostOf(fallbackUrl) }.take(80)
    }

    /** URL, который открывает standalone-окно: start_url из манифеста, иначе адрес страницы. */
    fun launchUrl(documentUrl: String): String =
        if (isOk && PwaUrls.isHttp(startUrl)) startUrl else documentUrl

    /** Область навигации: scope из манифеста, иначе каталог start_url (как в спеке). */
    fun effectiveScope(launchUrl: String): String =
        if (isOk && scope.isNotEmpty()) scope else PwaUrls.defaultScope(launchUrl)

    companion object {
        val NONE = PwaManifest(state = "none")

        fun parse(json: String?): PwaManifest {
            if (json.isNullOrBlank())
                return NONE
            return try {
                val o = JSONObject(json)
                val icons = o.optJSONArray("icons")
                val blockers = o.optJSONArray("installability_blockers")
                PwaManifest(
                    state = str(o, "state").ifEmpty { "none" },
                    documentUrl = str(o, "document_url"),
                    manifestUrl = str(o, "manifest_url"),
                    error = str(o, "error"),
                    name = str(o, "name"),
                    shortName = str(o, "short_name"),
                    displayName = str(o, "display_name"),
                    startUrl = str(o, "start_url"),
                    scope = str(o, "scope"),
                    display = str(o, "display").ifEmpty { "browser" }.lowercase(Locale.ROOT),
                    themeColorArgb = intOrNull(o, "theme_color_argb"),
                    backgroundColorArgb = intOrNull(o, "background_color_argb"),
                    bestIcon = iconSrc(o, "best_icon"),
                    bestMaskableIcon = iconSrc(o, "best_maskable_icon"),
                    icon192 = iconSrc(o, "icon_192"),
                    icon512 = iconSrc(o, "icon_512"),
                    maskableIcon192 = iconSrc(o, "maskable_icon_192"),
                    maskableIcon512 = iconSrc(o, "maskable_icon_512"),
                    installable = o.optBoolean("installable", false),
                    blockers = stringList(blockers),
                ).also { _ -> icons?.let { /* icons[] не нужен: мост уже выбрал best/192/512 */ } }
            } catch (_: Throwable) {
                // Битый/неполный JSON не должен ронять меню: считаем, что манифеста нет.
                PwaManifest(state = "none")
            }
        }

        fun stateOf(json: String?): String = parse(json).state

        private fun str(o: JSONObject, key: String): String {
            val v = o.opt(key) ?: return ""
            if (v === JSONObject.NULL) return ""
            return v.toString()
        }

        private fun nullableStr(o: JSONObject, key: String): String? {
            if (!o.has(key)) return null
            val v = o.opt(key) ?: return null
            if (v === JSONObject.NULL) return null
            val s = v.toString()
            return s.ifBlank { null }
        }

        /**
         * URL иконки из поля моста B6a. В реальном JSON движка `best_icon`, `best_maskable_icon`,
         * `icon_192`, `icon_512`, `maskable_icon_192`, `maskable_icon_512` — это ОБЪЕКТЫ
         * `{src,type,sizes,purpose,...}` (или null), а не строки; строковую форму тоже принимаем.
         */
        private fun iconSrc(o: JSONObject, key: String): String? {
            if (!o.has(key) || o.isNull(key)) return null
            val v = o.opt(key) ?: return null
            if (v === JSONObject.NULL) return null
            if (v is JSONObject) {
                val src = v.optString("src", "")
                return src.ifBlank { null }
            }
            return v.toString().ifBlank { null }
        }

        private fun intOrNull(o: JSONObject, key: String): Int? {
            if (!o.has(key) || o.isNull(key)) return null
            val v = o.opt(key) ?: return null
            return when (v) {
                is Number -> v.toInt()
                is String -> v.toIntOrNull()
                else -> null
            }
        }

        private fun stringList(array: JSONArray?): List<String> {
            if (array == null) return emptyList()
            val out = ArrayList<String>(array.length())
            for (i in 0 until array.length()) {
                val s = array.optString(i, "")
                if (s.isNotEmpty()) out.add(s)
            }
            return out
        }
    }
}

/** B6b: разбор/сравнение URL без Android-зависимостей (java.net.URI). */
object PwaUrls {
    fun isHttp(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    private fun parse(url: String): URI? = try {
        URI(url.trim())
    } catch (_: Throwable) {
        null
    }

    /** scheme://host[:port] в нижнем регистре; null для неабсолютных/некорректных URL. */
    fun origin(url: String): String? {
        val u = parse(url) ?: return null
        val scheme = u.scheme?.lowercase(Locale.ROOT) ?: return null
        val host = u.host?.lowercase(Locale.ROOT) ?: return null
        val port = u.port
        val default = (scheme == "http" && port == 80) || (scheme == "https" && port == 443)
        return if (port < 0 || default) "$scheme://$host" else "$scheme://$host:$port"
    }

    fun hostOf(url: String): String = parse(url)?.host ?: url

    /** Путь для сравнения scope: пустой → "/". */
    fun path(url: String): String {
        val p = parse(url)?.rawPath.orEmpty()
        return if (p.isEmpty()) "/" else p
    }

    /** Без фрагмента (для идентичности «того же документа»). */
    fun withoutFragment(url: String): String {
        val i = url.indexOf('#')
        return if (i >= 0) url.substring(0, i) else url
    }

    /** Каталог start_url: origin + путь до последнего «/». */
    fun defaultScope(startUrl: String): String {
        val origin = origin(startUrl) ?: return startUrl
        val p = path(startUrl)
        val dir = p.substring(0, p.lastIndexOf('/') + 1)
        return origin + dir
    }

    /**
     * Внутри ли URL области приложения (W3C appmanifest: same-origin с scope и путь начинается
     * с пути scope). Не-http(s) внутренние адреса (about:blank и т.п.) не считаются выходом.
     */
    fun isInScope(url: String, scope: String?, startUrl: String?): Boolean {
        if (!isHttp(url)) return true
        if (url.startsWith("about:", ignoreCase = true)) return true
        val effective = scope?.takeIf { it.isNotEmpty() }
            ?: defaultScope(startUrl?.takeIf { it.isNotEmpty() } ?: url)
        val targetOrigin = origin(url) ?: return false
        val scopeOrigin = origin(effective) ?: return false
        if (targetOrigin != scopeOrigin) return false
        val scopePath = path(effective)
        val targetPath = path(url)
        return targetPath.startsWith(scopePath)
    }
}

/** B6b: запись о добавленном на главный экран приложении/ярлыке. */
data class PinnedSite(
    val id: String,
    val kind: String,
    /** start_url для PWA, адрес страницы для ярлыка. */
    val url: String,
    val scope: String = "",
    val name: String = "",
    val display: String = "browser",
    val themeColor: Int? = null,
    val backgroundColor: Int? = null,
    /** Абсолютные пути к сохранённым PNG (icon — обычная иконка, maskable — источник adaptive). */
    val iconPath: String = "",
    val maskablePath: String = "",
    val manifestUrl: String = "",
    val createdAt: Long = 0L,
) {
    val isPwa: Boolean get() = kind == KIND_PWA

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("kind", kind)
        put("url", url)
        put("scope", scope)
        put("name", name)
        put("display", display)
        if (themeColor != null) put("themeColor", themeColor) else put("themeColor", JSONObject.NULL)
        if (backgroundColor != null) put("backgroundColor", backgroundColor) else put("backgroundColor", JSONObject.NULL)
        put("iconPath", iconPath)
        put("maskablePath", maskablePath)
        put("manifestUrl", manifestUrl)
        put("createdAt", createdAt)
    }

    companion object {
        const val KIND_PWA = "pwa"
        const val KIND_SHORTCUT = "shortcut"

        fun fromJson(o: JSONObject): PinnedSite = PinnedSite(
            id = o.optString("id", ""),
            kind = o.optString("kind", KIND_SHORTCUT),
            url = o.optString("url", ""),
            scope = o.optString("scope", ""),
            name = o.optString("name", ""),
            display = o.optString("display", "browser"),
            themeColor = if (o.has("themeColor") && !o.isNull("themeColor")) o.optInt("themeColor") else null,
            backgroundColor = if (o.has("backgroundColor") && !o.isNull("backgroundColor")) o.optInt("backgroundColor") else null,
            iconPath = o.optString("iconPath", ""),
            maskablePath = o.optString("maskablePath", ""),
            manifestUrl = o.optString("manifestUrl", ""),
            createdAt = o.optLong("createdAt", 0L),
        )
    }
}

/**
 * B6b: локальное хранилище добавленных приложений/ярлыков (SharedPreferences + JSON-массив,
 * тот же приём, что BookmarksStore). Источник правды для меню/защиты от дублей:
 * ярлык в лаунчере может остаться после удаления записи — лаунчеры не дают удалять чужие
 * pinned-ярлыки, поэтому удаление у нас = забыть запись (и попытаться disableShortcuts на API 26+).
 */
class PinnedSitesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(): List<PinnedSite> {
        val raw = prefs.getString(KEY_SITES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<PinnedSite>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val s = PinnedSite.fromJson(o)
                if (s.id.isNotEmpty() && s.url.isNotEmpty()) out.add(s)
            }
            out
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun findById(id: String): PinnedSite? = all().firstOrNull { it.id == id }

    /**
     * Поиск записи для URL: PWA — если URL попадает в scope приложения; ярлык — точное
     * совпадение адреса (без фрагмента). Это защита от дублей при повторном «установить».
     */
    fun findByUrl(url: String): PinnedSite? {
        val clean = PwaUrls.withoutFragment(url)
        if (clean.isEmpty()) return null
        return all().firstOrNull { site ->
            if (site.isPwa) PwaUrls.isInScope(clean, site.scope, site.url) && PwaUrls.origin(clean) == PwaUrls.origin(site.url)
            else PwaUrls.withoutFragment(site.url) == clean
        }
    }

    fun isInstalled(url: String): Boolean = findByUrl(url) != null

    /** Добавить или обновить запись с тем же ключом (id) — дубли не растут. */
    @Synchronized
    fun upsert(site: PinnedSite) {
        val current = all().filter { it.id != site.id && !sameKey(it, site) }.toMutableList()
        current.add(site)
        write(current)
    }

    @Synchronized
    fun remove(id: String): Boolean {
        val current = all()
        val remaining = current.filter { it.id != id }
        if (remaining.size == current.size) return false
        write(remaining)
        return true
    }

    @Synchronized
    fun removeByUrl(url: String): PinnedSite? {
        val found = findByUrl(url) ?: return null
        remove(found.id)
        return found
    }

    private fun sameKey(a: PinnedSite, b: PinnedSite): Boolean = keyFor(a) == keyFor(b)

    private fun write(sites: List<PinnedSite>) {
        val array = JSONArray()
        for (site in sites) array.put(site.toJson())
        prefs.edit().putString(KEY_SITES, array.toString()).apply()
    }

    companion object {
        private const val PREFS = "pinned_sites_v1"
        private const val KEY_SITES = "sites"

        /** Стабильный ключ записи: PWA — scope, ярлык — URL без фрагмента. */
        fun keyFor(kind: String, url: String, scope: String): String =
            if (kind == PinnedSite.KIND_PWA) "pwa:" + PwaUrls.withoutFragment(scope.ifEmpty { PwaUrls.defaultScope(url) })
            else "shortcut:" + PwaUrls.withoutFragment(url)

        private fun keyFor(site: PinnedSite): String = keyFor(site.kind, site.url, site.scope)

        /** Детерминированный id (16 hex sha256) — годится и для ShortcutInfo.id, и для имени каталога. */
        fun idFor(key: String): String = try {
            val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            digest.take(8).joinToString("") { "%02x".format(it) }
        } catch (_: Throwable) {
            Integer.toHexString(key.hashCode())
        }
    }
}
