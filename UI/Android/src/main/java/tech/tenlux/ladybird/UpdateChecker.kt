package tech.tenlux.ladybird

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Проверка обновлений без Google Play.
 *
 * На сайте лежит `latest.json` с последней версией и ссылкой на APK. Приложение сверяет версию,
 * скачивает APK и отдаёт его системному установщику (Android сам попросит подтвердить установку —
 * обойти это без Play нельзя). SHA-256 обязателен: без него обновление не ставим.
 */
object UpdateChecker {
    // Прод-адрес задаётся в build.gradle.kts (BuildConfig.UPDATE_URL); для локальных тестов
    // разрешён http на 127.0.0.1/localhost.
    private const val PREFS = "update_checker"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    // Страница со всеми изменениями (раздел «Что нового» на странице продукта).
    const val CHANGELOG_URL = "https://tenlux.tech/ladybird/#changelog"

    data class UpdateInfo(
        val versionName: String,
        val versionCode: Long,
        val url: String,
        val sha256: String,
        val notes: String,
        val changelog: List<String>,
        // Запасные URL того же APK (GitHub Releases и т.п.): downloader пробует их, если основной
        // URL недоступен или файл не сошёлся по SHA-256. Старый latest.json без зеркал — пустой список.
        val mirrors: List<String> = emptyList(),
    )

    class CheckResult(val update: UpdateInfo?, val error: String?)

    fun check(context: Context, force: Boolean): CheckResult {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force) {
            val last = prefs.getLong(KEY_LAST_CHECK, 0)
            if (now - last < CHECK_INTERVAL_MS)
                return CheckResult(null, null)
        }

        return try {
            val language = context.resources.configuration.locales[0].language
            val json = fetch(BuildConfig.UPDATE_URL)
            val info = parse(json, language) ?: return CheckResult(null, context.getString(R.string.update_bad_manifest))
            prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
            if (info.versionCode <= currentVersionCode(context))
                CheckResult(null, null)
            else
                CheckResult(info, null)
        } catch (error: Exception) {
            // Неудачную проверку не запоминаем: сеть вернётся — попробуем при следующем запуске,
            // а не через шесть часов. Ручная проверка из настроек приходит с force = true.
            CheckResult(null, context.getString(R.string.update_check_failed, error.message ?: error.toString()))
        }
    }

    fun currentVersionName(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (error: Exception) {
        "?"
    }

    fun currentVersionCode(context: Context): Long = try {
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
    } catch (error: Exception) {
        0L
    }

    fun sha256OfFile(path: java.io.File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        path.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0)
                    break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fetch(url: String): String {
        val parsed = URL(url)
        val isLocal = parsed.host == "127.0.0.1" || parsed.host == "localhost"
        require(isLocal || parsed.protocol == "https") { "updates are downloaded over HTTPS only" }
        val connection = parsed.openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("User-Agent", "Ladybird/${currentVersionNameFallback()}")
        return try {
            val code = connection.responseCode
            require(code == 200) { "HTTP $code" }
            connection.inputStream.bufferedReader().readText()
        } finally {
            connection.disconnect()
        }
    }

    private fun currentVersionNameFallback(): String = "0.1.0"

    /**
     * Отдельный файл изменений (можно класть рядом с APK в GitHub Releases):
     * `{"ru": ["..."], "en": ["..."]}` или `{"versions": {"0.2.2": {"ru": [...]}}}`.
     */
    fun fetchChangelog(url: String, language: String): List<String> {
        return try {
            val root = JSONObject(fetch(url))
            localizedLines(root, language) ?: emptyList()
        } catch (error: Exception) {
            emptyList()
        }
    }

    private fun localizedLines(json: JSONObject, language: String): List<String>? {
        val preferred = json.optJSONArray(if (language == "ru") "ru" else "en")
            ?: json.optJSONArray("en") ?: json.optJSONArray("ru")
        if (preferred != null)
            return (0 until preferred.length()).mapNotNull { preferred.optString(it).takeIf { line -> line.isNotBlank() } }
        // Формат { "versions": { "<versionName>": { "ru": [...], "en": [...] } } }
        val versions = json.optJSONObject("versions") ?: return null
        var best: JSONObject? = null
        versions.keys().forEach { key -> best = versions.optJSONObject(key) }
        return best?.let { localizedLines(it, language) }
    }

    /**
     * Список изменений из latest.json: `"changelog": {"ru": ["..."], "en": ["..."]}`
     * (допустим и массив строк). Если поля нет — разбираем `notes` по строкам.
     */
    fun parseChangelog(jsonObject: JSONObject, language: String, notes: String = ""): List<String> {
        val fromJson = runCatching {
            val changelog = jsonObject.optJSONObject("changelog")
            if (changelog != null) {
                val preferred = changelog.optJSONArray(if (language == "ru") "ru" else "en")
                    ?: changelog.optJSONArray("en") ?: changelog.optJSONArray("ru")
                if (preferred != null)
                    (0 until preferred.length()).mapNotNull { preferred.optString(it).takeIf { line -> line.isNotBlank() } }
                else
                    emptyList()
            } else {
                val array = jsonObject.optJSONArray("changelog")
                if (array != null)
                    (0 until array.length()).mapNotNull { array.optString(it).takeIf { line -> line.isNotBlank() } }
                else
                    emptyList()
            }
        }.getOrDefault(emptyList())
        if (fromJson.isNotEmpty())
            return fromJson
        // Запасной вариант: notes, разбитые по строкам/маркерам.
        return notes.split('\n')
            .map { it.trim().removePrefix("•").removePrefix("-").removePrefix("*").trim() }
            .filter { it.isNotEmpty() }
    }

    private fun parse(json: String, language: String): UpdateInfo? {
        return try {
            val jsonObject = JSONObject(json)
            val code = jsonObject.optLong("versionCode", 0)
            val version = jsonObject.optString("version")
            val url = jsonObject.optString("url")
            if (code <= 0 || version.isEmpty() || url.isEmpty())
                return null
            val notes = jsonObject.optString("notes")
            val changelogUrl = jsonObject.optString("changelog_url")
            var changelog = parseChangelog(jsonObject, language)
            if (changelog.isEmpty() && changelogUrl.isNotEmpty())
                changelog = fetchChangelog(changelogUrl, language)
            if (changelog.isEmpty())
                changelog = parseChangelog(jsonObject, language, notes)
            // Зеркала: верхнеуровневый `mirrors`, `apk.mirrors`, а также `izzy.mirrors` (последними,
            // на случай если основной APK — izzy). Дубликаты и пустые строки отбрасываем; SHA-256
            // из манифеста остаётся обязательной проверкой для любого зеркала.
            val mirrors = LinkedHashSet<String>()
            fun addMirrors(value: org.json.JSONArray?) {
                if (value == null)
                    return
                for (i in 0 until value.length()) {
                    val mirror = value.optString(i).trim()
                    if (mirror.isNotEmpty())
                        mirrors.add(mirror)
                }
            }
            addMirrors(jsonObject.optJSONArray("mirrors"))
            addMirrors(jsonObject.optJSONObject("apk")?.optJSONArray("mirrors"))
            addMirrors(jsonObject.optJSONObject("izzy")?.optJSONArray("mirrors"))
            UpdateInfo(
                versionName = version,
                versionCode = code,
                url = url,
                sha256 = jsonObject.optString("sha256").lowercase(),
                notes = notes,
                changelog = changelog,
                mirrors = mirrors.toList(),
            )
        } catch (error: Exception) {
            null
        }
    }
}
