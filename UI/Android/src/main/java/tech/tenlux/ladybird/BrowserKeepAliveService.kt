package tech.tenlux.ladybird

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import android.util.Log

/**
 * 114: foreground-сервис, который держит процесс браузера живым, пока открыты вкладки.
 *
 * Tecno Hiber замораживает uid в фоне и рвёт Binder-привязки хелперов (:WebContent1, :Compositor);
 * после возврата из фона — «Unbind failed: could not find connection», «has died :WebContent1»,
 * белый экран/шторка. FGS с IMPORTANCE_LOW-уведомлением «Браузер работает» выводит процесс из
 * фонового cgroup и не даёт системе заморозить/убить его при простое.
 *
 * Всё обёрнуто в runCatching: отсутствие разрешения FOREGROUND_SERVICE/канала/иконки не должно ронять браузер.
 */
class BrowserKeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForeground обязан выполниться в течение 5 секунд после старта сервиса.
        runCatching { startForeground(NOTIFICATION_ID, buildNotification()) }
            .onFailure { Log.w(BrowserKeepAliveService.TAG, "startForeground failed: $it") }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
                stopForeground(Service.STOP_FOREGROUND_REMOVE)
            else
                @Suppress("DEPRECATION") stopForeground(true)
        }
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null)
            return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.fg_keepalive_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Keeps Limes alive while tabs are open" }
        runCatching { manager.createNotificationChannel(channel) }
    }

    private fun buildNotification(): Notification {
        ensureChannel()
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, LadybirdActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_limes)
            .setLargeIcon(BitmapFactory.decodeResource(resources, R.drawable.ic_limes_notify_large))
            .setContentTitle(getString(R.string.fg_keepalive_title))
            .setContentText(getString(R.string.fg_keepalive_text))
            .setOngoing(true)
            .setContentIntent(contentIntent)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        const val TAG = "LadybirdFGS"
        private const val CHANNEL_ID = "browser-keepalive"
        private const val NOTIFICATION_ID = 1001
    }
}

/**
 * 114: управление foreground-сервисом из LadybirdActivity.
 * «Только из foreground» (Android 12+ фоновый старт FGS запрещён) и «только при вкладках».
 */
object KeepAlive {
    @JvmStatic
    @Volatile
    var appInForeground: Boolean = false

    @JvmStatic
    @Volatile
    var hasTabs: Boolean = false

    @JvmStatic
    private var started = false

    @JvmStatic
    fun startIfNeeded(context: Context?) {
        if (!hasTabs || context == null || !appInForeground)
            return
        if (started)
            return
        // Android 12+ (API 31): фоновый старт запрещён — поднимаем только когда приложение на переднем плане.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !appInForeground)
            return
        try {
            val intent = Intent(context, BrowserKeepAliveService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                context.startForegroundService(intent)
            else
                context.startService(intent)
            started = true
            Log.i(BrowserKeepAliveService.TAG, "FGS: start requested (tabs open)")
        } catch (t: Throwable) {
            Log.w(BrowserKeepAliveService.TAG, "FGS: start failed: $t")
        }
    }

    @JvmStatic
    fun stopIfNeeded(context: Context?) {
        if (!started || context == null)
            return
        started = false
        try {
            context.stopService(Intent(context, BrowserKeepAliveService::class.java))
        } catch (t: Throwable) {
            Log.w(BrowserKeepAliveService.TAG, "FGS: stop failed: $t")
        }
    }

    @JvmStatic
    fun update(context: Context?, inForeground: Boolean, tabsNonEmpty: Boolean) {
        appInForeground = inForeground
        hasTabs = tabsNonEmpty
        if (inForeground && tabsNonEmpty)
            startIfNeeded(context)
        else if (!tabsNonEmpty)
            stopIfNeeded(context)
    }
}
