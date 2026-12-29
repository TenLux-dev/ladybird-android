package tech.tenlux.ladybird

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Отчёты о сбоях в файле: logcat быстро прокручивается, а файл остаётся.
 * Пишем и Java-исключения (UncaughtExceptionHandler), и нативные падения
 * (обработчики сигналов в CrashLog.cpp).
 *
 * 0.5.10: рядом с crashlog.txt пишем «стадию» запуска (crash-stage.txt) — последнюю точку,
 * до которой дошёл процесс. Её видно в crash-report и в «Настройки → Диагностика»,
 * а StartupGuard сверяет время падения с прошлой попыткой запуска.
 */
object CrashLog {
    private var crashFile: File? = null
    private var stageFile: File? = null
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    fun install(context: Context) {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val file = File(dir, "crashlog.txt")
        crashFile = file
        stageFile = File(dir, "crash-stage.txt")

        // Нативный обработчик: путь тот же, что у Java-части.
        installNativeCrashHandler(file.absolutePath)

        if (previousHandler != null)
            return
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            append(
                "stage=" + currentStage() +
                    "\nJava-исключение в потоке ${thread.name}:\n" + Log.getStackTraceString(throwable)
            )
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    /** 0.5.10: запомнить текущую стадию запуска (onCreate → compositor-start → tabs-restored → resumed → idle). */
    fun stage(name: String) {
        val file = stageFile ?: return
        try {
            file.writeText(System.currentTimeMillis().toString() + " " + name + "\n")
        } catch (_: Exception) {
        }
    }

    /** Последняя записанная стадия или пустая строка, если стадий ещё не было. */
    fun currentStage(): String {
        val file = stageFile ?: return ""
        return try {
            if (!file.exists()) "" else file.readText().trim().substringAfter(' ', "")
        } catch (_: Exception) {
            ""
        }
    }

    fun file(): File? = crashFile

    /** Содержимое отчёта, если он есть (и файл очищается, чтобы не показывать дважды). */
    fun takeReport(): String {
        val file = crashFile ?: return ""
        if (!file.exists())
            return ""
        val text = try {
            file.readText()
        } catch (_: Exception) {
            ""
        }
        try {
            file.delete()
        } catch (_: Exception) {
        }
        return text.trim()
    }

    private fun append(text: String) {
        val file = crashFile ?: return
        try {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            file.appendText("\n=== $stamp ===\n$text\n")
        } catch (_: Exception) {
        }
    }

    private external fun installNativeCrashHandler(path: String)
}
