package tech.tenlux.ladybird

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.io.File

/**
 * 0.5.10: защита от crash-loop и safe mode (CPU-рендер без GPU-композитора).
 *
 * Как работает:
 *  - beginAttempt() вызывается в LadybirdActivity.onCreate до старта композитора. Если прошлая
 *    попытка (pending=true) не была подтверждена markSuccess() и после её старта есть следы
 *    падения (crashlog.txt помолодел или системная история exit info содержит краш) — streak++.
 *    Два падения подряд (streak>=2) → offer=true: показываем «Limes не запустился два раза подряд».
 *  - markSuccess() — через 9 с после onResume: запуск удался, pending=false, streak=0.
 *  - enterSafeMode() — пишет gpu-compositor-off.flag (его читает libcompositorservice.so:
 *    SkiaVulkanTest → CPU-бэкенд), удаляет gpu-compositor-on.flag, ставит safe_mode=true и
 *    safe_hint_pending=true; затем LBA перезапускает процесс.
 *  - clearSafeMode() — вызывается из настроек при включении GPU обратно.
 *  - isSafeMode() — safe_mode=true И gpu-compositor-off.flag на месте (двойная проверка,
 *    чтобы сброс флага вручную/дев-шторкой не оставлял «safe mode» в отчётах).
 *  - consumeSafeHint() — одноразовая подсказка «Safe mode» после входа в safe mode.
 *  - safe-mode-test.flag (внешний files dir) — тест-хук: форсирует оффер safe mode.
 */
object StartupGuard {
    private const val PREFS = "startup_guard"
    private const val GRACE_MS = 4000L

    data class State(
        val streak: Int,
        val offer: Boolean,
        val forceOffer: Boolean,
        val exitEvidenceSince: Long,
        val safeHint: Boolean,
    )

    private fun dir(context: Context): File = context.getExternalFilesDir(null) ?: context.filesDir

    fun isSafeMode(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean("safe_mode", false) && File(dir(context), "gpu-compositor-off.flag").exists()
    }

    fun safeHintPending(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("safe_hint_pending", false)

    fun beginAttempt(context: Context): State {
        val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val flagsDir = dir(context)

        val wasPending = prefs.getBoolean("pending", false)
        val pendingTs = prefs.getLong("pending_ts", 0L)
        var streak = prefs.getInt("streak", 0)
        var exitSince = 0L
        if (wasPending && pendingTs > 0L) {
            val since = pendingTs - GRACE_MS
            val crashFile = CrashLog.file()
            val crashlog = crashFile != null && crashFile.exists() && crashFile.lastModified() >= since
            val exitTs = CrashReports.latestCrashTimestamp(context, since)
            if (crashlog || exitTs != null) {
                streak++
                exitSince = exitTs?.let { maxOf(since, it) } ?: 0L
                Log.i(
                    "LadybirdCrash",
                    "5A: previous attempt failed (streak=$streak, crashlog=$crashlog, exitReport=${exitTs != null})",
                )
            } else {
                if (streak != 0)
                    Log.i("LadybirdCrash", "5A: previous attempt ended without crash evidence -> streak reset")
                streak = 0
            }
        }
        val forceOffer = File(flagsDir, "safe-mode-test.flag").exists()
        if (forceOffer)
            Log.i("LadybirdCrash", "5A TEST: safe-mode-test.flag -> offer forced")
        prefs.edit()
            .putBoolean("pending", true)
            .putLong("pending_ts", now)
            .putInt("streak", streak)
            .commit()
        // Оффер safe mode — после двух падений подряд (или по тест-флагу).
        return State(
            streak = streak,
            offer = streak >= 2 || forceOffer,
            forceOffer = forceOffer,
            exitEvidenceSince = exitSince,
            safeHint = safeHintPending(context),
        )
    }

    fun markSuccess(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean("pending", false) || prefs.getInt("streak", 0) != 0) {
            prefs.edit().putBoolean("pending", false).putInt("streak", 0).commit()
        }
    }

    fun enterSafeMode(context: Context) {
        val flagsDir = dir(context)
        File(flagsDir, "gpu-compositor-off.flag").createNewFile()
        File(flagsDir, "gpu-compositor-on.flag").delete()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("safe_mode", true)
            .putBoolean("safe_hint_pending", true)
            .putBoolean("pending", false)
            .putInt("streak", 0)
            .commit()
    }

    fun clearSafeMode(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("safe_mode", false)
            .putBoolean("safe_hint_pending", false)
            .commit()
    }

    fun consumeSafeHint(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("safe_hint_pending", false))
            return false
        prefs.edit().putBoolean("safe_hint_pending", false).commit()
        return true
    }
}
