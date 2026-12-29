package tech.tenlux.ladybird

import android.content.Context
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 0.5.10: сборка текста crash-report для экрана «Limes остановился», DiagnosticsActivity и GitHub.
 * Адреса страниц вырезаются (URL → <address hidden>); ничего не отправляется автоматически.
 */
object CrashReport {
    const val GITHUB_NEW_ISSUE = "https://github.com/TenLux-dev/ladybird-android/issues/new"
    const val MAX_ISSUE_BODY_CHARS = 5500
    const val MAX_REPORT_CHARS = 32000
    private val URL_RE = Regex("(?i)\\b(?:https?|file|data|about|javascript|chrome|blob):[^\\s\"'<>\\]\\)]+")

    /** Заменяет ссылки (включая file:/data:/javascript:) на <address hidden>. */
    fun redact(text: String): String = URL_RE.replace(text, "<address hidden>")

    private fun appVersion(context: Context): Pair<String, Long> {
        return try {
            val info: PackageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            (info.versionName ?: "?") to info.longVersionCode
        } catch (_: Exception) {
            "?" to 0L
        }
    }

    private fun flagsDir(context: Context): File =
        context.getExternalFilesDir(null) ?: context.filesDir

    /** Состояние GPU-композитора по тем же флагам, что читает нативный код (и наш тумблер). */
    fun gpuMode(context: Context): String {
        val dir = flagsDir(context)
        val on = File(dir, "gpu-compositor-on.flag").exists()
        val off = File(dir, "gpu-compositor-off.flag").exists()
        if (File(dir, "gpu-compositor-failed.flag").exists())
            return "CPU fallback (gpu-compositor-failed.flag: GPU context was lost earlier)"
        if (on)
            return "on (forced by gpu-compositor-on.flag)"
        if (off)
            return "off (gpu-compositor-off.flag" + (if (StartupGuard.isSafeMode(context)) ", safe mode" else "") + ")"
        return "on (Vulkan zero-copy, default)"
    }

    fun header(context: Context): String {
        val (versionName, versionCode) = appVersion(context)
        val generated = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
        // 0.5.10: EnvironmentCompat.MEDIA_UNKNOWN (= "unknown"), если стадия ещё не записана.
        val stage = CrashLog.currentStage().ifEmpty { "unknown" }
        val safeMode = if (StartupGuard.isSafeMode(context)) "yes" else "no"
        return buildString {
            appendLine("Limes crash report")
            appendLine("App: Limes $versionName (versionCode $versionCode), JIT on")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("GPU compositor: ${gpuMode(context)}")
            appendLine("Safe mode: $safeMode")
            appendLine("Last startup stage: $stage")
            appendLine("Generated: $generated")
            appendLine("Page addresses are removed from this report: links are replaced with <address hidden>.")
            appendLine("Nothing is sent automatically: you share it or post it as a public GitHub issue.")
        }
    }

    fun build(context: Context, crashLogText: String? = null, exitReport: Pair<String, String>? = null): String {
        val sb = StringBuilder(header(context))
        if (!crashLogText.isNullOrBlank()) {
            sb.append("\n---- crash log (app process) ----\n")
            sb.append(redact(crashLogText.trim()).take(MAX_REPORT_CHARS)).append('\n')
        }
        if (exitReport != null) {
            sb.append('\n')
            sb.append("---- system crash report (${exitReport.first}) ----").append('\n')
            sb.append(redact(exitReport.second.trim()).take(MAX_REPORT_CHARS)).append('\n')
        }
        return sb.toString().trimEnd() + "\n"
    }

    /** Полный отчёт для «Настройки → Диагностика»: заголовок + crashlog.txt + последние системные отчёты. */
    fun buildFull(context: Context): String {
        val sb = StringBuilder(header(context))
        val file = CrashLog.file()
        if (file != null && file.exists()) {
            val text = runCatching { file.readText().take(MAX_REPORT_CHARS) }.getOrNull()
            if (!text.isNullOrBlank()) {
                sb.append("\n---- crash log (app process) ----\n")
                sb.append(redact(text.trim())).append('\n')
            }
        }
        val reports = CrashReports.recent(context, 5)
        if (reports.isNotEmpty()) {
            for ((name, text) in reports) {
                sb.append('\n')
                sb.append("---- system crash report ($name) ----").append('\n')
                sb.append(redact(text.trim()).take(MAX_REPORT_CHARS)).append('\n')
            }
        } else if (file == null || !file.exists()) {
            sb.append("\nNo crash reports saved.\n")
        }
        return sb.toString().trimEnd() + "\n"
    }

    fun issueTitle(context: Context): String {
        val (name, code) = appVersion(context)
        return "Crash report: Limes $name (versionCode $code) on ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"
    }

    fun githubIssueUrl(context: Context, report: String): String {
        val title = Uri.encode(issueTitle(context))
        val body = if (report.length > MAX_ISSUE_BODY_CHARS)
            report.take(MAX_ISSUE_BODY_CHARS) + "\n... (truncated for the URL; the full report is in Limes: Settings -> Diagnostics)\n"
        else report
        return "$GITHUB_NEW_ISSUE?title=$title&body=${Uri.encode(body)}"
    }

    /** Ожидающий показа отчёт: из crashlog.txt (fromCrashLog=true) или из системного exit-отчёта. */
    data class Pending(val text: String, val fromCrashLog: Boolean, val exitName: String?)

    /**
     * 0.5.10: что показать на старте. crashlog.txt — один раз на версию файла (mtime);
     * системный отчёт — один раз на имя файла и только если он не старше [exitSinceTs]
     * (начала прошлой попытки запуска), чтобы не показывать старые падения.
     */
    fun takePending(context: Context, exitSinceTs: Long = 0L): Pending? {
        val prefs = context.getSharedPreferences("crash_ui", Context.MODE_PRIVATE)
        val file = CrashLog.file()
        if (file != null && file.exists()) {
            val mtime = file.lastModified()
            if (mtime != prefs.getLong("lastShownCrashLogMtime", -1L)) {
                val text = runCatching { file.readText() }.getOrNull()
                if (!text.isNullOrBlank()) {
                    prefs.edit().putLong("lastShownCrashLogMtime", mtime).apply()
                    return Pending(build(context, text, null), true, null)
                }
            }
        }
        if (exitSinceTs > 0L) {
            val files = File(context.filesDir, "crash-reports").listFiles()
                ?.filter { it.isFile && it.name.endsWith(".txt") }
                ?: return null
            val candidates = files.filter { f ->
                val ts = f.name.substringBefore('-').toLongOrNull() ?: 0L
                ts >= exitSinceTs
            }
            val latest = candidates.maxByOrNull { it.lastModified() } ?: return null
            if (latest.name == prefs.getString("lastShownExitReport", null))
                return null
            val text = runCatching { latest.readText() }.getOrNull() ?: return null
            prefs.edit().putString("lastShownExitReport", latest.name).apply()
            return Pending(build(context, null, Pair(latest.name, text)), false, latest.name)
        }
        return null
    }
}
