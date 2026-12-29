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
 *  [ Эфир / станция / статус ]
 *  [ ⏮ ] [ ▶/⏸ ] [ ⏭ ]
 *
 * Кнопки — PendingIntent.getBroadcast на этот же провайдер (ACTION_CONTROL + control):
 *  - радио открыто и страница жива (RadioWidgetState.isLive) -> in-app broadcast в приёмник
 *    LadybirdActivity (тот же, что у PiP-кнопок) -> evaluateJavascript -> window.__radioPip(action).
 *    Activity/задача НЕ поднимаются: домашний экран и PiP-окно остаются как были;
 *  - иначе -> провайдер стартует RadioActivity с extra widget_action: она откроет radio.html
 *    с ?autoplay=<последняя станция> (play/toggle/resume/next/prev) — звук стартует через
 *    синтетический тап в шапку страницы (движок требует user gesture для audio.play()).
 *    (PendingIntent виджета даёт приложению право на запуск Activity из фона.)
 * Тап по телу — PendingIntent.getActivity(RadioActivity без action): радио живо -> просто поднимает
 * окно браузера; иначе открывает «Эфир».
 *
 * Состояние: RadioWidgetState (события radio.html через RadioAssetServer -> updateAll()).
 */
class RadioWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_CONTROL) {
            val action = intent.getStringExtra(EXTRA_CONTROL) ?: return
            handleControl(context, action)
            return
        }
        super.onReceive(context, intent)
        if (intent.action == AppWidgetManager.ACTION_APPWIDGET_UPDATE) updateAll(context)
    }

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

    private fun handleControl(context: Context, action: String) {
        try {
            if (RadioWidgetState.isLive(context)) {
                // Радио живо (страница тикает — в т.ч. в PiP/фоне): маршрутизируем в radio.html.
                context.sendBroadcast(
                    Intent(ACTION_ROUTE).setPackage(context.packageName).putExtra(EXTRA_ROUTE_ACTION, action)
                )
                Log.i(TAG, "control $action -> route (live)")
                return
            }
            // Радио не запущено: стартуем RadioActivity (виджетный PendingIntent даёт BAL-исключение).
            val i = Intent(context, RadioActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_WIDGET_ACTION, action)
            }
            context.startActivity(i)
            Log.i(TAG, "control $action -> startActivity RadioActivity (cold)")
        } catch (t: Throwable) {
            Log.w(TAG, "control $action failed: ${t.message}")
        }
    }

    companion object {
        private const val TAG = "RadioWidget"
        // Пока страница «Эфира» жива (tick каждые 2 c), через 7 c перерисовываем виджет: если тики
        // прекратились (страницу выгрузили/ушли с неё, процесс жив), виджет сам станет idle/«нажмите».
        private val ANDROID_HANDLER = android.os.Handler(android.os.Looper.getMainLooper())
        const val EXTRA_WIDGET_ACTION = "widget_action"
        const val ACTION_CONTROL = "tech.tenlux.ladybird.action.RADIO_WIDGET_CONTROL"
        const val EXTRA_CONTROL = "control"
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
                if (RadioWidgetState.snapshot(ctx).live) {
                    ANDROID_HANDLER.removeCallbacksAndMessages(null)
                    ANDROID_HANDLER.postDelayed({ updateAll(ctx) }, 7000L)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "updateAll: ${t.message}")
            }
        }

        private fun controlIntent(ctx: Context, action: String, req: Int): PendingIntent {
            val i = Intent(ctx, RadioWidgetProvider::class.java).apply {
                this.action = ACTION_CONTROL
                putExtra(EXTRA_CONTROL, action)
            }
            return PendingIntent.getBroadcast(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun bodyIntent(ctx: Context): PendingIntent {
            val i = Intent(ctx, RadioActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            return PendingIntent.getActivity(ctx, REQ_BODY, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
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
            rv.setContentDescription(R.id.rw_play, ctx.getString(if (playingNow) R.string.radio_pause else R.string.radio_play))
            // Кнопка play/pause: играет -> pause; на паузе -> toggle (продолжит); остановлено/не живо -> resume/запуск.
            val playAction = when {
                playingNow -> "pause"
                s.live && s.cur >= 0 -> "toggle"
                else -> "resume"
            }
            rv.setOnClickPendingIntent(R.id.rw_root, bodyIntent(ctx))
            rv.setOnClickPendingIntent(R.id.rw_prev, controlIntent(ctx, "prev", REQ_PREV))
            rv.setOnClickPendingIntent(R.id.rw_play, controlIntent(ctx, playAction, REQ_PLAY))
            rv.setOnClickPendingIntent(R.id.rw_next, controlIntent(ctx, "next", REQ_NEXT))
            return rv
        }
    }
}
