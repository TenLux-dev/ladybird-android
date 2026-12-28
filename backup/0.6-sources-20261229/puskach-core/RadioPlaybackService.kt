package tech.tenlux.ladybird

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log

/**
 * 0.6 «Пускач» MVP-1a: foreground-сервис интернет-радио (main process, mediaPlayback).
 * Один RadioPlayer (android.media.MediaPlayer), платформенные MediaSession + Notification.MediaStyle
 * (канал radio-playback LOW, id 4102 — НЕ page-уведомление 4101!), audio focus (GAIN / LOSS /
 * LOSS_TRANSIENT / DUCK / becoming-noisy), wakelock только playing, свайп из recents = stop,
 * без автостарта (START_NOT_STICKY). Веб-медиа-стек и MediaSessionBridge/4101 не трогаем.
 */
class RadioPlaybackService : Service() {
    private lateinit var player: RadioPlayer
    private lateinit var audioManager: AudioManager
    private var session: MediaSession? = null
    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnFocus = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var foregroundStarted = false
    private var noisyRegistered = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocus = false
                if (state == RadioPlayer.State.PLAYING || state == RadioPlayer.State.CONNECTING) player.pause()
                abandonFocus()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocus = state == RadioPlayer.State.PLAYING || state == RadioPlayer.State.CONNECTING
                if (resumeOnFocus) player.pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player.setVolume(DUCK_VOLUME)
            AudioManager.AUDIOFOCUS_GAIN -> {
                player.setVolume(1.0f)
                if (resumeOnFocus) {
                    resumeOnFocus = false
                    resumeOrPlay()
                }
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                Log.i(TAG, "becoming noisy -> pause")
                if (state == RadioPlayer.State.PLAYING || state == RadioPlayer.State.CONNECTING) player.pause()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        ensureChannel()
        ensureSession()
        player = RadioPlayer(this) { s, msg -> onPlayerState(s, msg) }
        try {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= 33)
                registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else
                registerReceiver(noisyReceiver, filter)
            noisyRegistered = true
        } catch (t: Throwable) {
            Log.w(TAG, "noisy receiver: $t")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        ensureSession()
        // startForeground обязан быть в течение 5 с после startForegroundService.
        try {
            startForeground(NOTIFICATION_ID, buildNotification())
            foregroundStarted = true
        } catch (t: Throwable) {
            Log.w(TAG, "startForeground: $t")
        }
        val action = intent?.action ?: ACTION_TOGGLE
        Log.i(TAG, "onStartCommand action=$action")
        when (action) {
            ACTION_PLAY -> playStation(intent?.getStringExtra(EXTRA_STATION_ID))
            ACTION_PAUSE -> player.pause()
            ACTION_TOGGLE -> {
                if (state == RadioPlayer.State.PLAYING || state == RadioPlayer.State.CONNECTING) player.pause()
                else resumeOrPlay()
            }
            ACTION_STOP -> player.stop()
            ACTION_NEXT -> step(+1)
            ACTION_PREV -> step(-1)
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Свайп из recents = stop (без автостарта/реконнекта после убийства).
        Log.i(TAG, "onTaskRemoved -> stop")
        player.stop()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        try {
            player.release()
        } catch (_: Throwable) {
        }
        releaseWakeLock()
        abandonFocus()
        if (noisyRegistered) {
            try {
                unregisterReceiver(noisyReceiver)
            } catch (_: Throwable) {
            }
            noisyRegistered = false
        }
        try {
            session?.isActive = false
            session?.release()
        } catch (_: Throwable) {
        }
        session = null
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---------- playback ----------

    private fun playStation(id: String?) {
        val stations = RadioStations.presets(this)
        if (stations.isEmpty()) {
            Log.w(TAG, "no stations")
            return
        }
        val requested = id ?: RadioStations.lastStationId(this) ?: currentStationId
        val station = stations.firstOrNull { it.id == requested } ?: stations.first()
        currentStationId = station.id
        nowPlayingName = station.name
        RadioStations.setLastStationId(this, station.id)
        if (!requestFocus()) {
            Log.w(TAG, "audio focus denied")
            state = RadioPlayer.State.ERROR
            updateNotification()
            stopSelf()
            return
        }
        updateSession()
        updateNotification()
        player.play(station.url)
    }

    private fun resumeOrPlay() {
        val stations = RadioStations.presets(this)
        if (stations.isEmpty()) return
        playStation(currentStationId ?: RadioStations.lastStationId(this))
    }

    private fun step(delta: Int) {
        val stations = RadioStations.presets(this)
        if (stations.isEmpty()) return
        val idx = stations.indexOfFirst { it.id == currentStationId }
        val n = stations.size
        val next = if (idx < 0) 0 else (((idx + delta) % n) + n) % n
        playStation(stations[next].id)
    }

    private fun onPlayerState(s: RadioPlayer.State, message: String?) {
        state = s
        Log.i(TAG, "state=$s${message?.let { " ($it)" } ?: ""}")
        when (s) {
            RadioPlayer.State.PLAYING -> {
                acquireWakeLock()
                updateSession()
                updateNotification()
            }
            RadioPlayer.State.CONNECTING -> {
                updateSession()
                updateNotification()
            }
            RadioPlayer.State.PAUSED -> {
                releaseWakeLock()
                abandonFocus()
                updateSession()
                updateNotification()
            }
            RadioPlayer.State.ERROR -> {
                resumeOnFocus = false
                releaseWakeLock()
                abandonFocus()
                updateSession()
                updateNotification()
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
            RadioPlayer.State.STOPPED -> {
                resumeOnFocus = false
                releaseWakeLock()
                abandonFocus()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            RadioPlayer.State.IDLE -> {}
        }
    }

    // ---------- audio focus ----------

    private fun requestFocus(): Boolean {
        if (focusRequest != null) return true
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        return try {
            val r = audioManager.requestAudioFocus(req)
            if (r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                focusRequest = req
                true
            } else {
                false
            }
        } catch (t: Throwable) {
            Log.w(TAG, "requestAudioFocus: $t")
            false
        }
    }

    private fun abandonFocus() {
        val req = focusRequest ?: return
        focusRequest = null
        try {
            audioManager.abandonAudioFocusRequest(req)
        } catch (_: Throwable) {
        }
    }

    // ---------- wakelock (только playing) ----------

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG)
            wl.setReferenceCounted(false)
            wl.acquire(WAKELOCK_TIMEOUT_MS)
            wakeLock = wl
        } catch (t: Throwable) {
            Log.w(TAG, "wakeLock: $t")
        }
    }

    private fun releaseWakeLock() {
        val wl = wakeLock
        wakeLock = null
        try {
            if (wl?.isHeld == true) wl.release()
        } catch (_: Throwable) {
        }
    }

    // ---------- notification / MediaSession ----------

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.radio_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.radio_channel_desc)
            setShowBadge(false)
        }
        try {
            nm.createNotificationChannel(ch)
        } catch (_: Throwable) {
        }
    }

    private fun ensureSession() {
        if (session != null) return
        val s = MediaSession(this, "PuskachRadio")
        s.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = resumeOrPlay()
            override fun onPause() = player.pause()
            override fun onStop() = player.stop()
            override fun onSkipToNext() = step(+1)
            override fun onSkipToPrevious() = step(-1)
        })
        s.isActive = true
        session = s
    }

    private fun updateSession() {
        val s = session ?: return
        try {
            s.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, nowPlayingName.ifEmpty { getString(R.string.radio_app_name) })
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, getString(R.string.radio_app_name))
                    .build(),
            )
            val ps = when (state) {
                RadioPlayer.State.PLAYING -> PlaybackState.STATE_PLAYING
                RadioPlayer.State.CONNECTING -> PlaybackState.STATE_BUFFERING
                RadioPlayer.State.PAUSED -> PlaybackState.STATE_PAUSED
                RadioPlayer.State.ERROR -> PlaybackState.STATE_ERROR
                else -> PlaybackState.STATE_STOPPED
            }
            s.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                    )
                    .setState(ps, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .build(),
            )
        } catch (t: Throwable) {
            Log.w(TAG, "updateSession: $t")
        }
    }

    private fun stateText(): String = when (state) {
        RadioPlayer.State.CONNECTING -> getString(R.string.radio_state_connecting)
        RadioPlayer.State.PLAYING -> getString(R.string.radio_state_playing)
        RadioPlayer.State.PAUSED -> getString(R.string.radio_state_paused)
        RadioPlayer.State.ERROR -> getString(R.string.radio_state_error)
        RadioPlayer.State.STOPPED -> getString(R.string.radio_state_stopped)
        RadioPlayer.State.IDLE -> getString(R.string.radio_state_idle)
    }

    private fun buildNotification(): Notification {
        val b = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_limes)
            .setContentTitle(nowPlayingName.ifEmpty { getString(R.string.radio_app_name) })
            .setContentText(stateText())
            .setContentIntent(contentIntent())
            .setOngoing(state == RadioPlayer.State.PLAYING || state == RadioPlayer.State.CONNECTING)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setDeleteIntent(servicePending(ACTION_STOP, 9))
        val s = session
        if (s != null)
            b.setStyle(Notification.MediaStyle().setMediaSession(s.sessionToken).setShowActionsInCompactView(0, 1, 2))
        b.addAction(Notification.Action.Builder(null, getString(R.string.radio_prev), servicePending(ACTION_PREV, 1)).build())
        val toggleLabel = if (state == RadioPlayer.State.PLAYING || state == RadioPlayer.State.CONNECTING)
            getString(R.string.radio_pause) else getString(R.string.radio_play)
        b.addAction(Notification.Action.Builder(null, toggleLabel, servicePending(ACTION_TOGGLE, 2)).build())
        b.addAction(Notification.Action.Builder(null, getString(R.string.radio_next), servicePending(ACTION_NEXT, 4)).build())
        b.addAction(Notification.Action.Builder(null, getString(R.string.radio_stop), servicePending(ACTION_STOP, 5)).build())
        return b.build()
    }

    private fun updateNotification() {
        if (!foregroundStarted) return
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.notify(NOTIFICATION_ID, buildNotification())
        } catch (t: Throwable) {
            Log.w(TAG, "notify: $t")
        }
    }

    private fun servicePending(action: String, requestCode: Int): PendingIntent {
        val i = Intent(this, RadioPlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun contentIntent(): PendingIntent {
        val i = Intent(this, RadioActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            this,
            40,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "Puskach"
        private const val CHANNEL_ID = "radio-playback"
        private const val NOTIFICATION_ID = 4102
        private const val WAKELOCK_TAG = "Puskach:playback"
        private const val WAKELOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L
        private const val DUCK_VOLUME = 0.2f

        const val ACTION_PLAY = "tech.tenlux.ladybird.puskach.PLAY"
        const val ACTION_PAUSE = "tech.tenlux.ladybird.puskach.PAUSE"
        const val ACTION_TOGGLE = "tech.tenlux.ladybird.puskach.TOGGLE"
        const val ACTION_STOP = "tech.tenlux.ladybird.puskach.STOP"
        const val ACTION_NEXT = "tech.tenlux.ladybird.puskach.NEXT"
        const val ACTION_PREV = "tech.tenlux.ladybird.puskach.PREV"
        const val EXTRA_STATION_ID = "station_id"

        @Volatile
        var state: RadioPlayer.State = RadioPlayer.State.IDLE
            private set

        @Volatile
        var currentStationId: String? = null
            private set

        @Volatile
        var nowPlayingName: String = ""
            private set

        /** Запуск/управление из UI: всегда startForegroundService (сервис сам делает startForeground). */
        fun send(context: Context, action: String, stationId: String? = null) {
            val i = Intent(context, RadioPlaybackService::class.java).setAction(action)
            if (stationId != null) i.putExtra(EXTRA_STATION_ID, stationId)
            try {
                context.startForegroundService(i)
            } catch (t: Throwable) {
                Log.w(TAG, "startForegroundService: $t")
            }
        }

        /** Сброс статики для тестов/после stop (активити не вызывает). */
        fun resetStateForTest() {
            state = RadioPlayer.State.IDLE
            currentStationId = null
            nowPlayingName = ""
        }
    }
}
