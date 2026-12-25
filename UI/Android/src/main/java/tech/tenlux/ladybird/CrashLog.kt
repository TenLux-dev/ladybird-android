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
 */
object CrashLog {
    private var crashFile: File? = null
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    fun install(context: Context) {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val file = File(dir, "crashlog.txt")
        crashFile = file

        // Нативный обработчик: путь тот же, что у Java-части.
        installNativeCrashHandler(file.absolutePath)

        if (previousHandler != null)
            return
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            append("Java-исключение в потоке ${thread.name}:\n" + Log.getStackTraceString(throwable))
            previousHandler?.uncaughtException(thread, throwable)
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
