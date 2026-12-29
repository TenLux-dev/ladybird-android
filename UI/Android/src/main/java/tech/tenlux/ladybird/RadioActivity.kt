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
 */
class RadioActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RadioAssetServer.start(this)
        try {
            val i = Intent(this, LadybirdActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(RadioAssetServer.url() + "?theme=" + radioTheme())
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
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
