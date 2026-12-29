package tech.tenlux.ladybird

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity

/**
 * 0.6 «Эфир» (all-via-engine): ярлык «Эфир» открывает локальную страницу-плеер движка
 * (radio.html с loopback-сервера RadioAssetServer) в штатной вкладке браузера.
 * Один движковый путь для всех станций (MP3+AAC+…): <audio> в LibWeb, MediaSession/уведомление 4101,
 * фон/локскрин — штатный media-путь. MediaPlayer/RadioPlaybackService не используются.
 *
 * Домашний виджет 2×1 (RadioWidgetProvider) тоже стартует через эту Activity с extra `widget_action`:
 *  - радио уже открыто и страница жива (RadioWidgetState.isLive) -> in-app broadcast в приёмник
 *    LadybirdActivity (тот же, что у PiP-кнопок) -> evaluateJavascript -> window.__radioPip(action);
 *  - иначе -> открываем radio.html с ?autoplay=<последняя станция> (play/toggle/resume/next/prev)
 *    или просто страницу (stop / тап по телу);
 *  - тап по телу при живом радио просто поднимает окно браузера на передний план.
 */
class RadioActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RadioAssetServer.start(this)
        val action = intent?.getStringExtra(RadioWidgetProvider.EXTRA_WIDGET_ACTION)
        val live = RadioWidgetState.isLive(this)
        try {
            if (action != null && live) {
                // Радио уже открыто и страница жива: маршрутизируем действие в radio.html тем же путём,
                // что и кнопки PiP-окна (in-app broadcast -> receiver LadybirdActivity -> evaluateJavascript).
                sendBroadcast(
                    Intent(RadioWidgetProvider.ACTION_ROUTE).setPackage(packageName)
                        .putExtra(RadioWidgetProvider.EXTRA_ROUTE_ACTION, action)
                )
                Log.i("RadioWidget", "live action=$action -> route broadcast")
                finish()
                return
            }
            if (action == null && live) {
                // Тап по виджету, радио уже играет/открыто: просто поднимаем окно браузера.
                startActivity(Intent(this, LadybirdActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                })
                finish()
                return
            }
            // Холодный запуск: play/toggle/resume/next/prev -> автоплей последней станции (или 0), stop -> просто открыть.
            val last = RadioWidgetState.lastIndex(this)
            val autoplay = if (action != null && action != "stop") "&autoplay=" + (if (last >= 0) last else 0) else ""
            val url = RadioAssetServer.url() + "?theme=" + radioTheme() + autoplay
            Log.i("RadioWidget", "open url action=$action live=$live $url")
            val i = Intent(this, LadybirdActivity::class.java).apply {
                this.action = Intent.ACTION_VIEW
                data = Uri.parse(url)
                // Reuse the existing LadybirdActivity when the radio is opened from the start-page widget
                // inside the browser: CLEAR_TOP delivers ACTION_VIEW to the existing instance instead of
                // stacking a second LadybirdActivity (which left a blank WebView / duplicated the task).
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            startActivity(i)
        } catch (t: Throwable) {
            Log.w("RadioPage", "launch: $t")
        }
        finish()
    }

    /** 0.6: тема приложения → скин «Эфира» (velvet/paper; прочее — прежний тёмный вид). */
    private fun radioTheme(): String = when (ThemeHelper.mode(this)) {
        ThemeHelper.MODE_VELVET -> "velvet"
        ThemeHelper.MODE_NEU_PAPER -> "paper"
        else -> "default"
    }
}
