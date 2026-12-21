package tech.tenlux.ladybird

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Пользователь смахнул уведомление сайта: сообщаем движку, что оно закрыто. */
class NotificationDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(NotificationBridge.EXTRA_NOTIFICATION_ID, -1L)
        if (id >= 0)
            NotificationBridge.handleDismiss(id)
    }
}
