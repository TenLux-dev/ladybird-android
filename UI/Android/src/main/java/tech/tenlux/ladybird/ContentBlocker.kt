/*
 * Блокировка рекламы: включаем встроенный в движок content blocking.
 *
 * Настройки движка лежат в Settings.json профиля (userDir/config/Ladybird/Settings.json), списки фильтров —
 * в userDir/userdata/Ladybird/ContentBlocking/Lists/<id>.txt. Здесь правим JSON, скачиваем списки;
 * движок подхватывает их при следующем запуске.
 */

package tech.tenlux.ladybird

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object ContentBlocker {
    private const val TAG = "LadybirdAdblock"

    // Какие списки включаем. local=true — наши локальные списки: id выдуман нами и НЕ должен
    // совпадать ни с одним встроенным id из Libraries/LibWebView/Settings.cpp (иначе движок
    // отбрасывает запись: content_blocker_list(identifier) уже занят встроенным списком — на этом
    // когда-то потерялся RU-список).
    // Встроенные: easyList и easyPrivacy — их движок умеет обновлять сам (start_content_blocker_list_update),
    // наша загрузка — подстраховка. Остальные встроенные списки (easyListCookie, fanboyAnnoyances,
    // adblockWarningRemoval) НЕ включаем: их официальные URL (secure.fanboy.co.nz, adblockplus.org)
    // с телефона отваливаются по таймауту, а отсутствие файла ломает загрузку всего блока
    // («Unable to load all content blocker lists»). Вместо них — списки AdGuard с filters.adtidy.org.
    private data class ListSpec(val id: String, val label: String, val url: String, val local: Boolean)
    private val ENABLED_LISTS = listOf(
        ListSpec("easyList", "EasyList", "https://easylist.to/easylist/easylist.txt", false),
        ListSpec("easyPrivacy", "EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt", false),
        // Русские рекламные сети EasyList почти не покрывает: второй список — RU AdList.
        // ruadlist.txt с adblockplus.org из РФ недоступен; AdGuard Russian фильтр открывается стабильно.
        ListSpec("ruAdListLocal", "RU AdList (AdGuard Russian)", "https://filters.adtidy.org/extension/ublock/filters/1.txt", true),
        ListSpec("adguardAnnoyances", "AdGuard Annoyances", "https://filters.adtidy.org/extension/ublock/filters/14.txt", true),
        ListSpec("adguardCookies", "AdGuard Cookie Notices", "https://filters.adtidy.org/extension/ublock/filters/18.txt", true),
    )
    private const val LEGACY_RU_LIST_ID = "ruAdList"

    // LB221: RU AdList / AdGuard Annoyances содержат
    //   widgets.kinopoisk.ru,www.kinopoisk.ru,yandex.*##+js(abort-on-property-write, Object.prototype.adSystem)
    // На market.yandex.ru этот scriptlet ставит enumerable throwing setter на Object.prototype.adSystem.
    // React при копировании contextTypes делает for (f in c) e[f] = b[f], натыкается на унаследованный
    // enumerable setter, получает ReferenceError и не гидрирует страницу: остаются только статические
    // категории и пустое место. Исключение отменяет ровно этот scriptlet только на Маркете; остальные
    // правила списков и блокировка на других сайтах продолжают работать.
    private const val MARKET_AD_SYSTEM_SCRIPTLET_EXCEPTION =
        "market.yandex.ru#@#+js(abort-on-property-write, Object.prototype.adSystem)"

    private fun ensureCompatibilityFilters(blockers: JSONObject) {
        val existing = blockers.optString("customFilters", "")
        if (existing.lineSequence().any { it.trim() == MARKET_AD_SYSTEM_SCRIPTLET_EXCEPTION })
            return
        val separator = if (existing.isEmpty() || existing.endsWith("\n")) "" else "\n"
        blockers.put("customFilters", existing + separator + MARKET_AD_SYSTEM_SCRIPTLET_EXCEPTION + "\n")
    }

    private fun userDir(context: Context): File = context.getExternalFilesDir(null)!!

    // Профиль движка живёт в подкаталоге Ladybird: config/Ladybird/Settings.json и
    // userdata/Ladybird/ContentBlocking/Lists/<id>.txt. Раньше писали на уровень выше, и
    // движок этих настроек не видел (content blocking оставался Disabled).
    private fun settingsFile(context: Context) = File(userDir(context), "config/Ladybird/Settings.json")

    private fun listFile(context: Context, identifier: String) =
        File(userDir(context), "userdata/Ladybird/ContentBlocking/Lists/$identifier.txt")

    fun isEnabled(context: Context): Boolean = runCatching {
        val file = settingsFile(context)
        if (!file.isFile)
            return false
        val json = JSONObject(file.readText())
        json.optJSONObject("contentBlockers")?.optBoolean("enabled", false) == true
    }.getOrDefault(false)

    fun setEnabled(context: Context, enabled: Boolean) {
        val file = settingsFile(context)
        file.parentFile?.mkdirs()
        val root = if (file.isFile) runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() } else JSONObject()
        val blockers = root.optJSONObject("contentBlockers") ?: JSONObject()
        blockers.put("enabled", enabled)
        ensureCompatibilityFilters(blockers)

        // Список встроенных переписываем с нуля: только easyList и easyPrivacy.
        val builtIn = JSONObject()
        for (spec in ENABLED_LISTS) {
            if (!spec.local)
                builtIn.put(spec.id, enabled)
        }
        blockers.put("builtInLists", builtIn)

        val localSpecs = ENABLED_LISTS.filter { it.local }
        val localIds = localSpecs.map { it.id }.toSet()
        val oldLists = blockers.optJSONArray("localLists") ?: JSONArray()
        val localLists = JSONArray()
        val seen = mutableSetOf<String>()
        for (index in 0 until oldLists.length()) {
            val item = oldLists.optJSONObject(index) ?: continue
            val identifier = item.optString("identifier")
            if (identifier == LEGACY_RU_LIST_ID)
                continue
            if (identifier in localIds) {
                item.put("enabled", enabled)
                seen.add(identifier)
            }
            localLists.put(item)
        }
        for (spec in localSpecs) {
            if (spec.id in seen)
                continue
            val item = JSONObject()
            item.put("identifier", spec.id)
            item.put("name", spec.label)
            item.put("enabled", enabled)
            localLists.put(item)
        }
        blockers.put("localLists", localLists)
        root.put("contentBlockers", blockers)
        file.writeText(root.toString(2))
        Log.i(TAG, "content blocking enabled=$enabled, settings=${file.absolutePath}")
        if (enabled)
            startDownloads(context)
    }

    private fun startDownloads(context: Context) {
        Thread({
            for (spec in ENABLED_LISTS)
                downloadListIfNeeded(context, spec.id, spec.url)
        }, "adblock-download").start()
    }

    /**
     * Миграция для уже включённого адблока: у старых версий RU-список лежал под id "ruAdList",
     * который движок отбрасывал (конфликт со встроенным списком), из встроенных был включён
     * только EasyList, а теперь мы включаем easyPrivacy + локальные списки AdGuard. Если
     * настройки не совпадают с желаемым набором — переписываем их через setEnabled(true).
     */
    fun migrateIfNeeded(context: Context) {
        try {
            val file = settingsFile(context)
            if (!file.isFile)
                return
            val root = JSONObject(file.readText())
            val blockers = root.optJSONObject("contentBlockers") ?: return
            if (!blockers.optBoolean("enabled", false))
                return
            val builtIn = blockers.optJSONObject("builtInLists") ?: JSONObject()
            val builtInIds = ENABLED_LISTS.filter { !it.local }.map { it.id }.toSet()
            var needsMigration = blockers.optString("customFilters", "").lineSequence()
                .none { it.trim() == MARKET_AD_SYSTEM_SCRIPTLET_EXCEPTION }
            for (spec in ENABLED_LISTS) {
                if (spec.local)
                    continue
                if (!builtIn.optBoolean(spec.id, false))
                    needsMigration = true
            }
            val keys = builtIn.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key !in builtInIds && builtIn.optBoolean(key, false))
                    needsMigration = true
            }
            val localSpecs = ENABLED_LISTS.filter { it.local }
            val localById = HashMap<String, JSONObject>()
            val localLists = blockers.optJSONArray("localLists")
            if (localLists != null) {
                for (index in 0 until localLists.length()) {
                    val item = localLists.optJSONObject(index) ?: continue
                    val identifier = item.optString("identifier")
                    if (identifier == LEGACY_RU_LIST_ID)
                        needsMigration = true
                    if (identifier in localSpecs.map { it.id })
                        localById[identifier] = item
                }
            } else {
                needsMigration = true
            }
            for (spec in localSpecs) {
                val item = localById[spec.id]
                if (item == null || !item.optBoolean("enabled", false))
                    needsMigration = true
            }
            if (needsMigration) {
                Log.i(TAG, "migrate content blocking settings to new list set")
                setEnabled(context, true)
            }
        } catch (error: Exception) {
            Log.w(TAG, "migrate error: $error")
        }
    }

    /** Состояние одного списка фильтров для настроек. */
    data class FilterListInfo(val id: String, val label: String, val bytes: Long, val updatedAt: Long)

    /** Какие списки лежат на диске и когда обновлялись. */
    fun lists(context: Context): List<FilterListInfo> = buildList {
        for (spec in ENABLED_LISTS)
            add(FilterListInfo(spec.id, spec.label, listFile(context, spec.id).length(), listFile(context, spec.id).lastModified()))
    }

    /** Перекачиваем все списки принудительно (кнопка «Обновить списки»). */
    fun refreshLists(context: Context, onFinished: (() -> Unit)? = null) {
        Thread({
            for (spec in ENABLED_LISTS)
                downloadListIfNeeded(context, spec.id, spec.url, force = true)
            onFinished?.invoke()
        }, "adblock-refresh").start()
    }

    /** Скачиваем список, если файла нет (или он подозрительно мал). При ошибке файл удаляем, чтобы не остался обрезанный список. */
    private fun downloadListIfNeeded(context: Context, identifier: String, url: String, force: Boolean = false) {
        val target = listFile(context, identifier)
        if (!force && target.isFile && target.length() > 10_000) {
            Log.i(TAG, "список $identifier уже есть: ${target.length()} байт")
            return
        }
        target.parentFile?.mkdirs()
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Ladybird-Android")
            }
            connection.inputStream.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            if (target.length() <= 10_000)
                throw java.io.IOException("file too small: ${target.length()} bytes")
            Log.i(TAG, "список $identifier скачан: ${target.length()} байт (force=$force)")
        } catch (error: Exception) {
            Log.w(TAG, "не удалось скачать $identifier: $error")
            runCatching { target.delete() }
        } finally {
            connection?.disconnect()
        }
    }
}
