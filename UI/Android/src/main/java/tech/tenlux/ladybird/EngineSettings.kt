package tech.tenlux.ladybird

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * Настройки движка, у которых пока нет своего UI: пишем прямо в config/Ladybird/Settings.json,
 * который читает LibWebView::Settings (те же ключи, что у десктопных настроек Ladybird).
 * Применяются после перезапуска браузера: Settings читаются один раз при старте приложения.
 */
object EngineSettings {
    private const val TAG = "LadybirdFeatures"
    private const val KEY_CONTENT = "content"
    private const val KEY_FORCE_DARK = "enableForceDark"
    private const val KEY_FORCE_DARK_PER_HOST = "forceDarkPerHost"
    const val AUTOPLAY_BLOCK = "block-audio"
    const val AUTOPLAY_ALLOW = "allow-audio-and-video"
    const val AUTOPLAY_BLOCK_ALL = "block-audio-and-video"

    // 0.3.1: Secure DNS. Ключи те же, что читает LibWebView::Settings (Libraries/LibWebView/Settings.cpp).
    // 0.3.2 (doh-136): добавлен DNS over HTTPS (RFC 8484) и сохранение auto/exceptions.
    const val DNS_MODE_SYSTEM = "system"
    const val DNS_MODE_CUSTOM = "custom"
    const val DNS_TYPE_TLS = "tls"
    const val DNS_TYPE_UDP = "udp"
    const val DNS_TYPE_HTTPS = "https"
    const val DNS_DEFAULT_PORT = 853
    const val DNS_DOH_PORT = 443
    const val DNS_DOH_PATH = "/dns-query"
    // DoT-пресеты: server — хост или IP, порт 853.
    const val DNS_CLOUDFLARE = "1.1.1.1"
    const val DNS_GOOGLE = "dns.google"
    const val DNS_QUAD9 = "9.9.9.9"
    // DoH-пресеты: server — только хостнейм (не URL): по нему движок проверяет TLS-сертификат,
    // а путь запроса живёт отдельно в path.
    const val DNS_DOH_CLOUDFLARE = "cloudflare-dns.com"
    const val DNS_DOH_GOOGLE = "dns.google"
    const val DNS_DOH_QUAD9 = "dns.quad9.net"
    // 0.5.10: блокирующие DoH-пресеты (иконки ic_dns_adguard / ic_dns_hagezi).
    const val DNS_DOH_ADGUARD = "dns.adguard-dns.com"
    const val DNS_DOH_HAGEZI = "root.hagezi.org"
    private const val KEY_DNS_SETTINGS = "dnsSettings"
    // Top-level, а не внутри dnsSettings: движок перезаписывает объект dnsSettings из DNSSettings при каждом
    // persist_settings() и потерял бы незнакомое поле.
    private const val KEY_DNS_FALLBACK = "dnsFallbackToSystem"
    // 0.6: свёрнутые группы компактных настроек (top-level, как dnsFallbackToSystem: движок
    // перезаписывает dnsSettings при каждом persist, а незнакомый top-level ключ просто игнорирует).
    private const val KEY_SETTINGS_COLLAPSED_GROUPS = "settingsCollapsedGroups"

    private fun settingsFile(context: Context): File =
        File(context.getExternalFilesDir(null)!!, "config/Ladybird/Settings.json")

    private fun read(context: Context): JSONObject {
        val file = settingsFile(context)
        if (!file.isFile) return JSONObject()
        return runCatching { JSONObject(file.readText()) }.getOrElse {
            Log.w(TAG, "Settings.json is unreadable, starting a fresh object: ${it.message}")
            JSONObject()
        }
    }

    private fun write(context: Context, root: JSONObject) {
        val file = settingsFile(context)
        file.parentFile?.mkdirs()
        file.writeText(root.toString(2))
    }

    private fun mutate(context: Context, block: (JSONObject) -> Unit) {
        val root = read(context)
        block(root)
        write(context, root)
        Log.i(TAG, "feature settings updated: $root")
    }

    /** Тёмная тема для сайтов (движковый force dark). */
    fun isForceDarkEnabled(context: Context): Boolean =
        read(context).optJSONObject(KEY_CONTENT)?.optBoolean(KEY_FORCE_DARK, false) == true

    fun setForceDarkEnabled(context: Context, enabled: Boolean) {
        mutate(context) { root ->
            val content = root.optJSONObject(KEY_CONTENT) ?: JSONObject()
            content.put(KEY_FORCE_DARK, enabled)
            root.put(KEY_CONTENT, content)
        }
    }

    /**
     * B9c: переопределения force-dark по хостам. true — сайт всегда тёмный, false — всегда светлый;
     * хоста нет в карте — действует глобальная настройка. Хранится в Settings.json в
     * content.forceDarkPerHost — тот же ключ, что читает и пишет движок (Settings::force_dark_per_host).
     */
    fun forceDarkOverrides(context: Context): Map<String, Boolean> {
        val map = read(context).optJSONObject(KEY_CONTENT)?.optJSONObject(KEY_FORCE_DARK_PER_HOST) ?: return emptyMap()
        val result = LinkedHashMap<String, Boolean>()
        for (host in map.keys()) {
            val value = map.opt(host)
            if (host.isNotEmpty() && value is Boolean)
                result[host] = value
        }
        return result
    }

    /**
     * B9c: применить force-dark к работающему движку без перезапуска и сохранить в Settings.json.
     * true — движок принял настройку сразу: set_content_settings() рассылает content_settings_changed()
     * всем вкладкам (они получают новые параметры до следующей отрисовки), новые вкладки — с первого
     * кадра; false — движок ещё не запущен/недоступен, значения записаны в Settings.json и применятся
     * при следующем старте (как раньше работал setForceDarkEnabled).
     */
    fun applyForceDark(context: Context, globalEnabled: Boolean, overrides: Map<String, Boolean>): Boolean {
        val file = settingsFile(context)
        val snapshot = if (file.isFile) runCatching { JSONObject(file.readText()) }.getOrNull() else null
        val live = runCatching { ForceDarkBridge.apply(globalEnabled, overrides) }.getOrDefault(false)
        if (live) {
            // Живой путь: set_content_settings() в движке сам делает persist_settings() и пишет
            // Settings.json из своего in-memory состояния. Настройки, которые Android пишет в файл
            // напрямую и которые движок применяет только после перезапуска (DNS, GPC, автозапуск),
            // могли измениться после старта движка — возвращаем их свежие значения из снимка, чтобы
            // persist движка их не затёр.
            val persisted = runCatching { JSONObject(file.readText()) }.getOrNull()
            if (snapshot != null && persisted != null && restoreDeferredSettings(snapshot, persisted))
                write(context, persisted)
            return true
        }
        mutate(context) { root ->
            val content = root.optJSONObject(KEY_CONTENT) ?: JSONObject()
            content.put(KEY_FORCE_DARK, globalEnabled)
            val hosts = JSONObject()
            for ((host, enabled) in overrides) {
                if (host.isNotEmpty())
                    hosts.put(host, enabled)
            }
            content.put(KEY_FORCE_DARK_PER_HOST, hosts)
            root.put(KEY_CONTENT, content)
        }
        return false
    }

    // Ключи Settings.json, которые Android правит напрямую и движок применяет только после перезапуска.
    private val DEFERRED_SETTINGS_KEYS = listOf("dnsSettings", "dnsFallbackToSystem", "globalPrivacyControl", "autoplay")

    private fun restoreDeferredSettings(snapshot: JSONObject, persisted: JSONObject): Boolean {
        var changed = false
        for (key in DEFERRED_SETTINGS_KEYS) {
            if (!snapshot.has(key))
                continue
            val before = snapshot.opt(key) ?: continue
            if (before.toString() != persisted.opt(key)?.toString()) {
                persisted.put(key, before)
                changed = true
            }
        }
        return changed
    }

    /** Global Privacy Control: браузер шлёт Sec-GPC и navigator.globalPrivacyControl = true. */
    fun isGpcEnabled(context: Context): Boolean = read(context).optBoolean("globalPrivacyControl", false)

    fun setGpcEnabled(context: Context, enabled: Boolean) {
        mutate(context) { root -> root.put("globalPrivacyControl", enabled) }
    }

    /** Автозапуск видео и звука: по умолчанию движок блокирует звук (block-audio). */
    fun autoplayPolicy(context: Context): String =
        read(context).optJSONObject("autoplay")?.optString("policy", AUTOPLAY_BLOCK) ?: AUTOPLAY_BLOCK

    fun setAutoplayPolicy(context: Context, policy: String) {
        mutate(context) { root ->
            val autoplay = root.optJSONObject("autoplay") ?: JSONObject()
            autoplay.put("policy", policy)
            root.put("autoplay", autoplay)
        }
    }

    /**
     * Текущие настройки DNS движка. По умолчанию (или при любом мусоре) — системный резолвер.
     * type: "tls" (DoT), "udp" или "https" (DoH; тогда path обязателен и начинается с «/»).
     * auto и exceptions — состояние движка (флаг DDR и список доменов «резолвить системно»):
     * Android их не редактирует, но чтение и запись обязаны их сохранять.
     */
    data class DnsConfig(
        val mode: String = EngineSettings.DNS_MODE_SYSTEM,
        val server: String = "",
        val port: Int = EngineSettings.DNS_DEFAULT_PORT,
        val type: String = EngineSettings.DNS_TYPE_TLS,
        val dnssec: Boolean = false,
        val path: String = "",
        val auto: Boolean = false,
        val exceptions: List<String> = emptyList(),
    ) {
        /**
         * Custom-режим ровно в тех случаях, когда его примет движок: parse_dns_settings для https
         * без path (или с путём не от «/») молча возвращает SystemDNS. Тогда и kill-switch не должен
         * считать такой конфиг custom.
         */
        val isCustom: Boolean
            get() = mode == EngineSettings.DNS_MODE_CUSTOM && server.isNotEmpty() && port in 1..65535 &&
                (when (type) {
                    EngineSettings.DNS_TYPE_TLS, EngineSettings.DNS_TYPE_UDP -> true
                    EngineSettings.DNS_TYPE_HTTPS -> path.startsWith("/")
                    else -> false
                })
    }

    /**
     * Читает dnsSettings: {"mode":"system","exceptions":[...]} либо
     * {"mode":"custom","server":...,"port":...,"type":"tls"|"udp"|"https","path":...,
     *  "auto":...,"exceptions":[...],"dnssec":...}. port и type обязательны для custom и у движка,
     * и здесь: без них parse_dns_settings вернёт system DNS, поэтому не подставляем 853/tls по умолчанию.
     */
    fun dnsSettings(context: Context): DnsConfig {
        val dns = read(context).optJSONObject(KEY_DNS_SETTINGS) ?: return DnsConfig()
        val auto = dns.optBoolean("auto", false)
        val exceptions = readDnsExceptions(dns)
        if (dns.optString("mode", DNS_MODE_SYSTEM) != DNS_MODE_CUSTOM) return DnsConfig(auto = auto, exceptions = exceptions)
        val server = dns.optString("server", "").trim()
        val port = dns.optInt("port", 0)
        val type = dns.optString("type", "").trim()
        if (server.isEmpty() || port !in 1..65535 || type.isEmpty()) return DnsConfig(auto = auto, exceptions = exceptions)
        return DnsConfig(
            mode = DNS_MODE_CUSTOM,
            server = server,
            port = port,
            type = type,
            dnssec = dns.optBoolean("dnssec", false),
            path = dns.optString("path", ""),
            auto = auto,
            exceptions = exceptions,
        )
    }

    private fun readDnsExceptions(dns: JSONObject): List<String> {
        val array = dns.optJSONArray("exceptions") ?: return emptyList()
        val result = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val value = array.opt(i)
            if (value is String && value.isNotEmpty()) result.add(value)
        }
        return result
    }

    /**
     * Копия текущего dnsSettings: правим только свои поля и не теряем чужие (exceptions, auto,
     * proxy, forciblyEnabled и всё, что движок или ручная правка положили в объект).
     */
    private fun existingDnsObject(root: JSONObject): JSONObject =
        root.optJSONObject(KEY_DNS_SETTINGS)?.let { JSONObject(it.toString()) } ?: JSONObject()

    /**
     * Custom DNS поверх HTTPS (DNS-over-HTTPS, RFC 8484). server — только хостнейм
     * (cloudflare-dns.com, dns.google, dns.quad9.net): движок резолвит его системным резолвером
     * и проверяет по нему TLS-сертификат; URL/порт/путь в server класть нельзя.
     * path обязателен и должен начинаться с «/»: без него движок молча уходит на system DNS.
     * port движок сам не подставляет (для DoH это 443).
     *
     * Остальные поля существующего dnsSettings (exceptions, auto, proxy, forciblyEnabled…)
     * сохраняются — меняем только транспорт.
     */
    fun setCustomDoh(context: Context, server: String, path: String = DNS_DOH_PATH, port: Int = DNS_DOH_PORT) {
        val host = server.trim()
        require(host.isNotEmpty()) { "DoH server host is empty" }
        require(port in 1..65535) { "DoH port out of range: $port" }
        // Путь всегда от «/»: «dns-query» движок отвергнет и снова уйдёт на system DNS.
        val queryPath = path.trim().ifEmpty { DNS_DOH_PATH }.let { if (it.startsWith("/")) it else "/$it" }
        mutate(context) { root ->
            val dns = existingDnsObject(root)
            dns.put("mode", DNS_MODE_CUSTOM)
            dns.put("type", DNS_TYPE_HTTPS)
            dns.put("server", host)
            dns.put("port", port)
            dns.put("path", queryPath)
            dns.put("dnssec", false)
            root.put(KEY_DNS_SETTINGS, dns)
        }
    }

    /**
     * Custom DNS: DNS over TLS (порт 853 по умолчанию), DNSSEC локально всегда выключен.
     * Правка поверх существующего dnsSettings: exceptions/auto и прочие поля сохраняются; path
     * от прежнего DoH остаётся в объекте, но для tls движок его не читает и игнорирует.
     */
    fun setCustomDns(context: Context, server: String, port: Int = DNS_DEFAULT_PORT) {
        mutate(context) { root ->
            val dns = existingDnsObject(root)
            dns.put("mode", DNS_MODE_CUSTOM)
            dns.put("server", server)
            dns.put("port", port)
            dns.put("type", DNS_TYPE_TLS)
            dns.put("dnssec", false)
            root.put(KEY_DNS_SETTINGS, dns)
        }
    }

    /**
     * Выкл в UI: движок резолвит имена системным резолвером. Transport-поля (server/port/type/path/
     * dnssec/forciblyEnabled) в system-режиме движок не пишет и не читает — убираем их, чтобы в
     * Settings.json не оставался старый DoH/DoT. auto и exceptions не трогаем: исключения движок
     * хранит отдельно от транспорта и вернёт при следующем включении custom, а auto пригодится,
     * если конфиг снова станет custom.
     */
    fun setSystemDns(context: Context) {
        mutate(context) { root ->
            val dns = existingDnsObject(root)
            dns.put("mode", DNS_MODE_SYSTEM)
            for (key in listOf("server", "port", "type", "path", "dnssec", "forciblyEnabled")) dns.remove(key)
            root.put(KEY_DNS_SETTINGS, dns)
        }
    }

    /**
     * Fallback на системный DNS, если настроенный сервер не ответил. По умолчанию false — это kill-switch:
     * при недоступном custom-сервере сайты не открываются. Читает Rust RequestServer (server.rs::lookup).
     */
    fun isDnsFallbackEnabled(context: Context): Boolean =
        read(context).optBoolean(KEY_DNS_FALLBACK, false)

    fun setDnsFallbackEnabled(context: Context, enabled: Boolean) {
        mutate(context) { root -> root.put(KEY_DNS_FALLBACK, enabled) }
    }

    // ------------------------------------------------------------------
    // 0.6: компактные настройки — свёрнутые группы. Новый top-level ключ Settings.json
    // `settingsCollapsedGroups: ["appearance", ...]`. Отсутствие ключа = дефолт вызывающего.
    // ВАЖНО: движок пересобирает Settings.json из своего serialize_json() и незнакомый ключ теряет,
    // поэтому SettingsActivity держит ещё и зеркало в BrowserPrefs (SharedPreferences) и
    // восстанавливает ключ, если он пропал.
    // ------------------------------------------------------------------
    /** Свёрнутые группы из Settings.json; null — ключа нет (старый файл / движок перезаписал). */
    fun settingsCollapsedGroups(context: Context): Set<String>? {
        val arr = read(context).optJSONArray(KEY_SETTINGS_COLLAPSED_GROUPS) ?: return null
        val result = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val name = arr.optString(i)
            if (name.isNotEmpty()) result.add(name)
        }
        return result
    }

    fun setSettingsCollapsedGroups(context: Context, groups: Set<String>) {
        mutate(context) { root ->
            val arr = org.json.JSONArray()
            for (name in groups.sorted()) arr.put(name)
            root.put(KEY_SETTINGS_COLLAPSED_GROUPS, arr)
        }
    }
}
