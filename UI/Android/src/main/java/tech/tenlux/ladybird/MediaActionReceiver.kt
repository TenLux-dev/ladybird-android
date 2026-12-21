package tech.tenlux.ladybird

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Кнопки медиа-уведомления: play/pause/next/prev приходят сюда и уходят в движок. */
class MediaActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.getIntExtra(EXTRA_ACTION, -1)
        if (action >= 0)
            MediaSessionBridge.dispatchAction(action)
    }

    companion object {
        const val EXTRA_ACTION = "media_action"
    }
}
