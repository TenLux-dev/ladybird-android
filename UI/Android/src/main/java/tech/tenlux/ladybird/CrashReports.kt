package tech.tenlux.ladybird

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.util.Log
import java.io.File

/**
 * Собирает сведения о прошлых завершениях процессов Ladybird (Android 11+ даёт историю exit info).
 *
 * Свой crash-репортер не поднимаем: системный ApplicationExitInfo уже содержит причину падения и
 * native-трейс для REASON_CRASH_NATIVE. Пишем короткую сводку в logcat и сохраняем трейс в
 * filesDir/crash-reports — оттуда его можно приложить к багрепорту.
 *
 * 0.5.10: latestCrashTimestamp() — самый свежий краш не раньше sinceTs; по нему StartupGuard
 * понимает, что прошлая попытка запуска закончилась падением, а не штатным выходом.
 */
object CrashReports {
    private const val TAG = "LadybirdCrash"
    private const val MAX_TRACE_BYTES = 128 * 1024
    private const val MAX_REPORTS_SAVED = 20

    /** Последние сохранённые отчёты: имя файла → текст. */
    fun recent(context: Context, limit: Int = 5): List<Pair<String, String>> {
        val dir = File(context.filesDir, "crash-reports")
        if (!dir.isDirectory)
            return emptyList()
        return dir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.take(limit)
            ?.mapNotNull { file ->
                try {
                    file.name to file.readText().take(MAX_TRACE_BYTES)
                } catch (_: Exception) {
                    null
                }
            }
            ?: emptyList()
    }

    fun collect(context: Context) {
        try {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val infos = manager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_REPORTS_SAVED)
            val reportDir = File(context.filesDir, "crash-reports").apply { mkdirs() }

            // Системная история завершений хранит старые падения и отдаёт их при каждом запуске.
            // Помним, что уже отчитали, иначе один и тот же краш попадает в логи и на экран снова и снова.
            val prefs = context.getSharedPreferences("crash-reports", Context.MODE_PRIVATE)
            val reported = prefs.getStringSet("reportedCrashes", emptySet())?.toMutableSet() ?: mutableSetOf()

            // packageName в ApplicationExitInfo нет: история уже запрошена по нашему пакету.
            for (info in infos) {
                if (!isCrash(info.reason))
                    continue

                val process = info.processName ?: "?"
                val key = "${info.timestamp}-${process}"
                if (!reported.add(key))
                    continue
                Log.e(TAG, "падение процесса $process: reason=${reasonName(info.reason)} status=${info.status} ts=${info.timestamp}")

                val trace = readTrace(info) ?: continue
                val name = "${info.timestamp}-${process.replace(':', '_')}.txt"
                File(reportDir, name).writeText(trace)
                // Первые строки трейса — в logcat: так падения видны и в QA без доступа к filesDir.
                trace.lineSequence().take(14).forEach { line -> Log.e(TAG, "  $line") }
                // Держим только последние отчёты, чтобы каталог не рос бесконечно.
                reportDir.listFiles()?.sortedByDescending { it.lastModified() }
                    ?.drop(MAX_REPORTS_SAVED)?.forEach { it.delete() }
            }
            prefs.edit().putStringSet("reportedCrashes", reported).apply()
        } catch (error: Exception) {
            Log.w(TAG, "не удалось прочитать историю завершений: $error")
        }
    }

    /** 0.5.10: timestamp самого свежего падения процесса не раньше [sinceTs] (или null). */
    fun latestCrashTimestamp(context: Context, sinceTs: Long): Long? {
        return try {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val infos = manager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_REPORTS_SAVED)
            infos.filter { isCrash(it.reason) && it.timestamp >= sinceTs }
                .maxOfOrNull { it.timestamp }
        } catch (_: Exception) {
            null
        }
    }

    private fun isCrash(reason: Int): Boolean =
        reason == ApplicationExitInfo.REASON_CRASH ||
            reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
            reason == ApplicationExitInfo.REASON_ANR

    private fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        else -> reason.toString()
    }

    private fun readTrace(info: ApplicationExitInfo): String? {
        return try {
            val bytes = info.traceInputStream?.use { input ->
                val buffer = ByteArray(MAX_TRACE_BYTES)
                var total = 0
                while (total < buffer.size) {
                    val read = input.read(buffer, total, buffer.size - total)
                    if (read <= 0)
                        break
                    total += read
                }
                buffer.copyOf(total)
            } ?: return null

            // traceInputStream отдаёт protobuf (android.app.ApplicationExitInfo), а не текст.
            // Достаём из него читаемые куски: сообщение о сигнале, abort message и кадры бэктрейса.
            val printable = StringBuilder()
            val run = StringBuilder()
            fun flush() {
                if (run.length >= 6) {
                    printable.append(run.toString().trim()).append('\n')
                }
                run.setLength(0)
            }
            for (byte in bytes) {
                val value = byte.toInt() and 0xFF
                if (value in 0x20..0x7E) {
                    run.append(value.toChar())
                } else {
                    flush()
                }
            }
            flush()
            printable.toString().takeIf { it.isNotBlank() }
        } catch (error: Exception) {
            Log.w(TAG, "трейс недоступен: $error")
            null
        }
    }
}
