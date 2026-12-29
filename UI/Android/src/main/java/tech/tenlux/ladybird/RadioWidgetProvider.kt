package tech.tenlux.ladybird

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.View
import android.widget.RemoteViews

/**
 * 0.6 «Эфир»: домашний виджет 2×1 (RemoteViews, без Glance/новых зависимостей).
 *
 *  [ Эфир / станция / статус ]  [⏮] [▶/⏸] [⏭]
 *
 * Кнопки — PendingIntent.getActivity на RadioActivity с extra widget_action:
 *  - радио уже открыто и страница жива (RadioWidgetState.isLive) -> RadioActivity рассылает
 *    in-app broadcast в приёмник LadybirdActivity (тот же, что у PiP-кнопок) -> evaluateJavascript
 *    -> window.__radioPip('toggle'|'resume'|'next'|'prev'|'stop'|'play'|'pause');
 *  - иначе -> RadioActivity открывает radio.html с ?autoplay=<последняя станция> (play/toggle/resume)
 *    или просто страницу (тап по телу/stop).
 * Тап по телу — RadioActivity без action: если радио живо, просто поднимает задачу браузера на передний план;
 * иначе открывает «Эфир».
 *
 * Состояние: RadioWidgetState (обновляется событиями radio.html через RadioAssetServer).
 */
class RadioWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            try {
                appWidgetManager.updateAppWidget(id, buildViews(context))
            } catch (t: Throwable) {
                Log.w(TAG, "onUpdate: ${t.message}")
            }
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        updateAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        // Любой другой broadcast (например, ручное обновление) — перерисовать.
        if (intent.action == AppWidgetManager.ACTION_APPWIDGET_UPDATE) updateAll(context)
    }

    companion object {
        private const val TAG = "RadioWidget"
        const val EXTRA_WIDGET_ACTION = "widget_action"
        const val ACTION_ROUTE = "tech.tenlux.ladybird.RADIO_PIP"
        const val EXTRA_ROUTE_ACTION = "radio_pip_action"
        private const val REQ_BODY = 2001
        private const val REQ_PREV = 2002
        private const val REQ_PLAY = 2003
        private const val REQ_NEXT = 2004

        fun updateAll(ctx: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, RadioWidgetProvider::class.java))
                if (ids == null || ids.isEmpty()) return
                val rv = buildViews(ctx)
                for (id in ids) mgr.updateAppWidget(id, rv)
            } catch (t: Throwable) {
                Log.w(TAG, "updateAll: ${t.message}")
            }
        }

        private fun activityIntent(ctx: Context, action: String?, req: Int): PendingIntent {
            val i = Intent(ctx, RadioActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (action != null) putExtra(EXTRA_WIDGET_ACTION, action)
            }
            return PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun buildViews(ctx: Context): RemoteViews {
            val s = RadioWidgetState.snapshot(ctx)
            val rv = RemoteViews(ctx.packageName, R.layout.radio_widget)
            val idle = ctx.getString(R.string.radio_widget_idle)
            val station = if (s.name.isNotBlank() && s.live) s.name else if (s.cur >= 0) RadioWidgetState.stationName(ctx, s.cur).ifBlank { idle } else idle
            val status = when {
                s.live && s.playing -> ctx.getString(R.string.radio_widget_playing)
                s.live && s.status == "loading" -> ctx.getString(R.string.radio_widget_loading)
                s.live && s.status == "blocked" -> ctx.getString(R.string.radio_widget_blocked)
                s.live && s.cur >= 0 -> ctx.getString(R.string.radio_widget_paused)
                s.name.isNotBlank() || s.cur >= 0 -> ctx.getString(R.string.radio_widget_tap)
                else -> ""
            }
            rv.setTextViewText(R.id.rw_station, station)
            if (status.isEmpty()) {
                rv.setViewVisibility(R.id.rw_status, View.GONE)
            } else {
                rv.setViewVisibility(R.id.rw_status, View.VISIBLE)
                rv.setTextViewText(R.id.rw_status, status)
            }
            val playingNow = s.live && s.playing
            rv.setImageViewResource(R.id.rw_play, if (playingNow) R.drawable.ic_pause else R.drawable.ic_play)
            // Кнопка play/pause: играет -> pause; на паузе -> toggle (продолжит); остановлено/не живо -> resume/запуск.
            val playAction = when {
                playingNow -> "pause"
                s.live && s.cur >= 0 -> "toggle"
                else -> "resume"
            }
            rv.setOnClickPendingIntent(R.id.rw_root, activityIntent(ctx, null, REQ_BODY))
            rv.setOnClickPendingIntent(R.id.rw_text, activityIntent(ctx, null, REQ_BODY))
            rv.setOnClickPendingIntent(R.id.rw_prev, activityIntent(ctx, "prev", REQ_PREV))
            rv.setOnClickPendingIntent(R.id.rw_play, activityIntent(ctx, playAction, REQ_PLAY))
            rv.setOnClickPendingIntent(R.id.rw_next, activityIntent(ctx, "next", REQ_NEXT))
            return rv
        }
    }
}
