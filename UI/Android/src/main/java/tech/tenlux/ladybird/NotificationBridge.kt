package tech.tenlux.ladybird

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build

/**
 * Мост к системной шторке Android для уведомлений сайтов.
 * Нативные методы вызываются из C++ (NotificationBackendAndroid.cpp).
 */
object NotificationBridge {
    const val EXTRA_NOTIFICATION_ID = "web_notification_id"
    private const val CHANNEL_ID = "site-notifications"

    private var appContext: Context? = null
    private var manager: NotificationManager? = null
    private var largeIconBitmap: Bitmap? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
        manager = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        createChannel()
        nativeRegister()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Site notifications",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifications from websites"
        }
        manager?.createNotificationChannel(channel)
    }

    /** Показывает уведомление сайта; false — показать не удалось. */
    fun show(id: Long, title: String, body: String, attribution: String): Boolean {
        val context = appContext ?: return false
        val systemManager = manager ?: return false
        if (!mayShowNotifications(context))
            return false
        return try {
            val notification = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_limes)
                .setLargeIcon(largeIcon(context))
                .setContentTitle(title.ifEmpty { attribution })
                .setContentText(body)
                .setSubText(attribution)
                .setAutoCancel(true)
                .setContentIntent(clickIntent(context, id))
                .setDeleteIntent(dismissIntent(context, id))
                .build()
            systemManager.notify(notificationTag(id), id.toInt(), notification)
            nativeShown(id)
            true
        } catch (error: Exception) {
            android.util.Log.w("LadybirdNotify", "не показать уведомление: $error")
            nativeFailed(id)
            false
        }
    }

    fun close(id: Long) {
        manager?.cancel(notificationTag(id), id.toInt())
    }

    fun closeFromUser(id: Long) {
        close(id)
    }

    /** Вызывается из Activity, когда пользователь тапнул по уведомлению. */
    fun handleClick(id: Long) {
        close(id)
        nativeClicked(id)
    }

    /** Вызывается из BroadcastReceiver, когда пользователь смахнул уведомление. */
    fun handleDismiss(id: Long) {
        nativeClosed(id, true)
    }

    private fun mayShowNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 33)
            context.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == android.content.pm.PackageManager.PERMISSION_GRANTED
        else
            true
    }

    fun osAuthorizationUndetermined(): Boolean {
        if (Build.VERSION.SDK_INT < 33)
            return false
        val context = appContext ?: return false
        return context.checkSelfPermission("android.permission.POST_NOTIFICATIONS") !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private fun notificationTag(id: Long): String = "site-$id"

    private fun largeIcon(context: Context): Bitmap? {
        largeIconBitmap?.let { return it }
        largeIconBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.ic_limes_notify_large)
        return largeIconBitmap
    }

    private fun clickIntent(context: Context, id: Long): PendingIntent {
        val intent = Intent(context, LadybirdActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(EXTRA_NOTIFICATION_ID, id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, id.toInt(), intent, flags)
    }

    private fun dismissIntent(context: Context, id: Long): PendingIntent {
        val intent = Intent(context, NotificationDismissReceiver::class.java).apply {
            putExtra(EXTRA_NOTIFICATION_ID, id)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, id.toInt(), intent, flags)
    }

    // --- методы, реализованные в C++ ---

    private external fun nativeRegister()
    private external fun nativeShown(id: Long)
    private external fun nativeFailed(id: Long)
    private external fun nativeClicked(id: Long)
    private external fun nativeClosed(id: Long, byUser: Boolean)
}
