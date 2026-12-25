package tech.tenlux.ladybird

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Медиа-сессия Android: пока на странице играет видео/аудио, в шторке и на локскрине
 * показываем уведомление с названием и кнопками, а нажатия возвращаем в движок.
 *
 * Два источника состояния:
 *  1. Движок (MediaSession API страницы): MediaSessionBackendAndroid -> update(title, artist, album, playing, hasState).
 *  2. Аудиофолбэк: если AudioManager.isMusicActive() == true, а движок сессию не объявил
 *     (обычное видео/аудио без MediaSession API), сами поднимаем сессию и уведомление,
 *     чтобы управление работало на локскрине и dumpsys media_session видел наш пакет.
 *
 * Значения action совпадают с порядком MediaSessionAction в движке:
 * 0 play, 1 pause, 2 seekbackward, 3 seekforward, 4 previoustrack, 5 nexttrack, 7 stop.
 */
object MediaSessionBridge {
    private const val CHANNEL_ID = "media-playback"
    private const val NOTIFICATION_ID = 4101

    private var appContext: Context? = null
    private var session: MediaSession? = null
    private var manager: NotificationManager? = null
    private var largeIconBitmap: Bitmap? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    /** true, пока движок сам держит состояние (MediaSession API страницы). */
    private var engineActive = false
    /** true, пока мы сами показываем сессию по isMusicActive(). */
    private var fallbackActive = false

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
            "Media playback",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Playback controls for the page"
            setShowBadge(false)
        }
        manager?.createNotificationChannel(channel)
    }

    @Suppress("DEPRECATION")
    private fun ensureSession(context: Context): MediaSession {
        session?.let { return it }
        val created = MediaSession(context, "LadybirdPage")
        created.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = nativeMediaAction(0)
            override fun onPause() = nativeMediaAction(1)
            override fun onStop() = nativeMediaAction(7)
            override fun onSkipToNext() = nativeMediaAction(5)
            override fun onSkipToPrevious() = nativeMediaAction(4)
        })
        // Media-кнопки (в т.ч. KEYCODE_MEDIA_PAUSE из adb и кнопки гарнитуры) должны приходить
        // в сессию даже когда окно не в фокусе (PiP/локскрин).
        try {
            created.setMediaButtonReceiver(pendingFor(context, -1, 0))
        } catch (_: Throwable) {
        }
        session = created
        created.isActive = true
        return created
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    /**
     * Обновляет уведомление. hasState=false - воспроизведение закончилось, уведомление убираем.
     */
    fun update(title: String, artist: String, album: String, playing: Boolean, hasState: Boolean) {
        runOnMain {
            engineActive = hasState
            if (hasState)
                fallbackActive = false
            val context = appContext ?: return@runOnMain
            val systemManager = manager ?: return@runOnMain

            if (!hasState) {
                session?.isActive = false
                systemManager.cancel(NOTIFICATION_ID)
                return@runOnMain
            }

            val mediaSession = ensureSession(context)
            val metadata = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
                .build()
            mediaSession.setMetadata(metadata)

            val stateBuilder = PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                )
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    if (playing) 1f else 0f,
                )
            mediaSession.setPlaybackState(stateBuilder.build())
            showNotification(mediaSession, title.ifEmpty { context.getString(R.string.app_name) }, artist, album, playing, playing)
        }
    }

    /** Синтезируем сессию по активности аудиопотока, когда движок молчит. */
    fun syncFromAudio(audioManager: AudioManager?) {
        runOnMain {
            if (engineActive)
                return@runOnMain
            val context = appContext ?: return@runOnMain
            val active = audioManager?.isMusicActive == true
            android.util.Log.i("LadybirdMedia", "syncFromAudio: isMusicActive=$active, engineActive=false, fallbackActive=$fallbackActive")
            if (active == fallbackActive)
                return@runOnMain
            fallbackActive = active
            val systemManager = manager ?: return@runOnMain
            if (!active) {
                session?.isActive = false
                systemManager.cancel(NOTIFICATION_ID)
                return@runOnMain
            }
            val mediaSession = ensureSession(context)
            val metadata = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, context.getString(R.string.app_name))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, context.getString(R.string.app_name))
                .build()
            mediaSession.setMetadata(metadata)
            val state = PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP)
                .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build()
            mediaSession.setPlaybackState(state)
            showNotification(mediaSession, context.getString(R.string.app_name), context.getString(R.string.app_name), "", true, true)
        }
    }

    private fun showNotification(mediaSession: MediaSession, title: String, artist: String, album: String, playing: Boolean, ongoing: Boolean) {
        val context = appContext ?: return
        val systemManager = manager ?: return

        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_limes)
            .setLargeIcon(largeIcon(context))
            .setContentTitle(title)
            .setContentText(artist)
            .setContentIntent(contentIntent(context))
            .setOngoing(ongoing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )

        builder.addAction(Notification.Action.Builder(null, "prev", pendingFor(context, 4, 11)).build())
        builder.addAction(
            Notification.Action.Builder(
                null,
                if (playing) "pause" else "play",
                pendingFor(context, if (playing) 1 else 0, 12),
            ).build(),
        )
        builder.addAction(Notification.Action.Builder(null, "next", pendingFor(context, 5, 13)).build())

        systemManager.notify(NOTIFICATION_ID, builder.build())
    }

    private fun largeIcon(context: Context): Bitmap? {
        largeIconBitmap?.let { return it }
        largeIconBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.ic_limes_notify_large)
        return largeIconBitmap
    }

    private fun contentIntent(context: Context): PendingIntent {
        val intent = Intent(context, LadybirdActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun pendingFor(context: Context, action: Int, requestCode: Int): PendingIntent {
        val intent = Intent(context, MediaActionReceiver::class.java).apply {
            putExtra(MediaActionReceiver.EXTRA_ACTION, action)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Обложку пока не передаём: движок отдаёт её отдельно, добавим позже. */
    fun updateArtwork(bitmap: Bitmap?) {
        // Заглушка на будущее, чтобы не менять JNI-контракт.
    }

    fun hasEngineSession(): Boolean = engineActive

    /** Аппаратные медиа-кнопки (KEYCODE_MEDIA_*) из Activity.dispatchKeyEvent. */
    fun dispatchMediaKey(keyCode: Int) {
        val audioManager = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val action = when (keyCode) {
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> 0
            android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> 1
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (audioManager?.isMusicActive == true) 1 else 0
            android.view.KeyEvent.KEYCODE_MEDIA_STOP -> 7
            android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> 5
            android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> 4
            android.view.KeyEvent.KEYCODE_MEDIA_REWIND -> 2
            android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> 3
            else -> -1
        }
        if (action >= 0)
            dispatchAction(action)
    }

    /** Кнопки из уведомления (через MediaActionReceiver). */
    fun dispatchAction(action: Int) {
        nativeMediaAction(action)
    }

    private external fun nativeRegister()
    private external fun nativeMediaAction(action: Int)
}
