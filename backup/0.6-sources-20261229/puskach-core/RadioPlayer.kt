package tech.tenlux.ladybird

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * 0.6 «Пускач»/«Эфир» MVP-1a: один android.media.MediaPlayer за этим интерфейсом.
 * MediaPlayer создаётся и готовится в фоновом потоке (setDataSource/prepareAsync/release могут
 * блокироваться на сети — main-поток не должен страдать: ANR нет). Watchdog prepare 9 с и backoff
 * 1/2/4 с ×3 → ERROR идут по main-Handler; реконнект по onCompletion (MTK/вендор-потоки иногда
 * закрывают поток «успешно»). Состояния: IDLE → CONNECTING → PLAYING ⇄ PAUSED, ERROR, STOPPED.
 */
class RadioPlayer(context: Context, private val onState: (State, String?) -> Unit) {
    enum class State { IDLE, CONNECTING, PLAYING, PAUSED, ERROR, STOPPED }

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    @Volatile
    private var player: MediaPlayer? = null
    private var url: String? = null
    private var generation = 0
    private var retries = 0
    private var watchdog: Runnable? = null
    private var reconnect: Runnable? = null
    @Volatile
    private var volume: Float = 1.0f

    @Volatile
    var state: State = State.IDLE
        private set

    private val tag = "Puskach"

    fun play(newUrl: String) {
        if (!RadioStations.isAllowedUrl(newUrl)) {
            setState(State.ERROR, "https only")
            return
        }
        url = newUrl
        retries = 0
        startAttempt()
    }

    /** Повтор после ERROR (кнопка «Играть» / повторный тап по станции). */
    fun retry() {
        val u = url ?: return
        if (u.isEmpty()) return
        retries = 0
        startAttempt()
    }

    fun pause() {
        if (state != State.PLAYING && state != State.CONNECTING) return
        generation++
        cancelPending()
        releasePlayerAsync()
        setState(State.PAUSED, null)
    }

    fun stop() {
        generation++
        cancelPending()
        releasePlayerAsync()
        url = null
        setState(State.STOPPED, null)
    }

    /** Полный сброс без состояния STOPPED (onDestroy сервиса). */
    fun release() {
        generation++
        cancelPending()
        releasePlayerAsync()
        url = null
        state = State.IDLE
    }

    fun setVolume(v: Float) {
        volume = v.coerceIn(0f, 1f)
        try {
            player?.setVolume(volume, volume)
        } catch (_: Throwable) {
        }
    }

    private fun startAttempt() {
        val u = url ?: return
        val gen = ++generation
        cancelPending()
        setState(State.CONNECTING, null)
        // Watchdog ставим сразу на main — он сработает, даже если setDataSource/prepareAsync зависнут в сети.
        val wd = Runnable {
            if (gen == generation && state == State.CONNECTING) {
                Log.w(tag, "prepare watchdog (9s) -> reconnect")
                handleFailure(gen, "timeout")
            }
        }
        watchdog = wd
        main.postDelayed(wd, PREPARE_TIMEOUT_MS)
        Thread({
            try {
                releasePlayerSync()
                if (gen != generation) return@Thread
                val mp = MediaPlayer()
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                mp.setVolume(volume, volume)
                mp.setOnPreparedListener {
                    if (gen == generation) main.post { if (gen == generation) onPrepared(gen) }
                }
                mp.setOnErrorListener { _, what, extra ->
                    Log.w(tag, "MediaPlayer error what=$what extra=$extra")
                    main.post { if (gen == generation) handleFailure(gen, "error $what/$extra") }
                    true
                }
                mp.setOnCompletionListener {
                    main.post {
                        if (gen == generation) {
                            Log.i(tag, "MediaPlayer onCompletion -> reconnect")
                            handleFailure(gen, "completion")
                        }
                    }
                }
                player = mp
                mp.setDataSource(u)
                if (gen != generation) {
                    releasePlayerSync()
                    return@Thread
                }
                mp.prepareAsync()
            } catch (t: Throwable) {
                Log.w(tag, "startAttempt failed: $t")
                main.post { if (gen == generation) handleFailure(gen, t.message ?: "exception") }
            }
        }, "PuskachPlayer").start()
    }

    private fun onPrepared(gen: Int) {
        if (gen != generation) return
        cancelWatchdog()
        val mp = player ?: return
        try {
            mp.start()
            retries = 0
            setState(State.PLAYING, null)
        } catch (t: Throwable) {
            Log.w(tag, "start failed: $t")
            handleFailure(gen, t.message ?: "start exception")
        }
    }

    private fun handleFailure(gen: Int, reason: String) {
        if (gen != generation) return
        cancelPending()
        releasePlayerAsync()
        if (retries >= MAX_RETRIES) {
            Log.w(tag, "reconnect exhausted ($reason)")
            setState(State.ERROR, reason)
            return
        }
        val delay = BACKOFF_MS[retries]
        retries++
        Log.i(tag, "reconnect in ${delay}ms (attempt $retries/$MAX_RETRIES, $reason)")
        setState(State.CONNECTING, null)
        val r = Runnable {
            if (gen == generation && url != null) startAttempt()
        }
        reconnect = r
        main.postDelayed(r, delay)
    }

    private fun cancelWatchdog() {
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
    }

    private fun cancelPending() {
        cancelWatchdog()
        reconnect?.let { main.removeCallbacks(it) }
        reconnect = null
    }

    /** Освобождение старого инстанса — только с фонового потока (reset/release могут блокироваться). */
    private fun releasePlayerSync() {
        val mp = player
        player = null
        if (mp != null) {
            try {
                mp.setOnPreparedListener(null)
                mp.setOnErrorListener(null)
                mp.setOnCompletionListener(null)
                mp.reset()
            } catch (_: Throwable) {
            }
            try {
                mp.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun releasePlayerAsync() {
        if (player == null) return
        Thread({ releasePlayerSync() }, "PuskachPlayer-release").start()
    }

    private fun setState(s: State, message: String?) {
        state = s
        onState(s, message)
    }

    companion object {
        private const val PREPARE_TIMEOUT_MS = 9000L
        private const val MAX_RETRIES = 3
        private val BACKOFF_MS = longArrayOf(1000L, 2000L, 4000L)
    }
}
