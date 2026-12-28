# Gemini / GigaChat audit pack — «Пускач» MVP-1a: аудит медиа-стека Limes и план плеера/виджета

**Что это:** read-only аудит существующего медиа/аудио-стека Limes (Android-браузер, Ladybird) и рекомендации по реализации «Пускача» — нативного плеера интернет-радио + локальных аудиофайлов, фоновый сервис + MediaSession + уведомление + виджет 2×1 на стартовой. Код НЕ менять: нужен аудит/план/риски.
**Проект:** ветка `feat/059-0.5.10-rc` @ `ddf598ef20b6` (0.5.10), Android UI на Kotlin + нативный C++/Rust Ladybird. Спека: `release-058/GCH4-059-RADIO-PLAYER.md`, станции `release-058/radio-stations.json` (10 проверенных HTTPS-потоков: Radio Paradise MP3-192/AAC-128, BBC World Service 56, Classic FM 128, Radio Record Main/Big Hits/Deep AAC-96, Европа Плюс 128, Русское Радио MP3-128/AAC-96; проверены GET с хоста, на устройстве не проверялись). Дизайн виджета: `design/puskach-widget-*.html/.png`, ревью `DESIGN-REVIEW-PUSKACH*.md`. Задача: `task-260` (MVP-1a 1–2 дня; MVP-1b виджет/настройки; MVP-2 «слушать сайт в фоне» 3–5 дней — отдельно).
**Требования MVP-1a:** пресеты (5–10 встроенных + «+ Добавить станцию» имя/URL/логотип, валидация), фоновый нативный плеер: **foreground service** (тип `mediaPlayback`), **MediaSession + MediaStyle-уведомление**, audio focus (pause/duck на звонке/уведомлении), play/pause/stop, буфер/ошибка/повтор/реконнект, без autoplay; **локальные аудиофайлы** (SAF-пикер, persistable URI, MP3/AAC/OGG/FLAC — что поддерживает стек), прогресс/время; виджет «Пускач» 2×1 (и 1×1) на стартовой (после `task-259` или отдельно); RU/EN; тёмные темы (Velvet/Paper/AMOLED); 48dp; a11y; без записи эфира/DRM/гео/каталогов; HLS — не обещать в MVP.
**Факты по коду (проверено):**
- В `UI/Android/build.gradle.kts` **нет** Media3/ExoPlayer/androidx.media; зависимости: core-ktx 1.13.1, appcompat 1.6.1, material 1.12.0, constraintlayout 2.1.4, swiperefreshlayout 1.1.0, mlkit translate. В Kotlin-коде **нет** `android.media.MediaPlayer`, `AudioTrack`, `MediaExtractor` (grep пуст).
- В проекте уже есть **веб-медиа-стек**: `MediaSessionBridge.kt` (266 строк), `MediaActionReceiver.kt` (18), `MediaSessionBackendAndroid.{h,cpp}` (C++ JNI), `AudioServerService.kt` (27), `MediaServerService.kt` (21) — это сервисы для аудио/видео **веб-страниц** (MediaSession API, WebAudio/`<audio>`), отдельные процессы `:AudioServer`, `:MediaServer`; `MediaActionReceiver` — действия уведомления веб-медиа. В манифесте: сервисы MediaServerService/AudioServerService (exported=false, отдельные process), `BrowserKeepAliveService` (foregroundServiceType="specialUse", «browser with open tabs»), `MediaActionReceiver` (exported=false); разрешения: INTERNET, POST_NOTIFICATIONS, FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, RECORD_AUDIO, CAMERA, ACCESS_NETWORK_STATE, REQUEST_INSTALL_PACKAGES, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS и др.; **нет** FOREGROUND_SERVICE_MEDIA_PLAYBACK (для Android 14+ mediaPlayback FGS нужно добавить), нет `androidx.media`/MediaButtonReceiver.
- `MediaSessionBridge` — мост к веб-медиа-сессии (play/pause/metadata/artwork/position, actions, callbacks из C++), не самостоятельный плеер; вероятно, не переиспользовать для «Пускача» напрямую (или только идеи).
- Виджетов/AppWidgetProvider/Glance в проекте, судя по списку файлов, нет (проверить); стартовая сейчас `StartPageView` (LinearLayout, `start_page.xml`), task-259 делает новую редактируемую сетку.
**Вопросы на аудит (ответь по пунктам, с именами классов/файлов/зависимостей и оценкой):**
1. **Что переиспользовать из существующего медиа-стека** (MediaSessionBridge/MediaSessionBackendAndroid/AudioServerService/MediaServerService/MediaActionReceiver, LibMedia/LibWebView C++/Rust), а что не трогать? Есть ли готовый нативный аудио-декодер/плеер (LibMedia/MediaCodec/FFmpeg) для локальных файлов/потоков, или для MVP проще Kotlin-плеер?
2. **Выбор плеера для MVP-1a:** `android.media.MediaPlayer` (0 зависимостей, MP3/AAC/OGG/FLAC через платформу; HTTP/HTTPS/ICY; нюансы: reconnect/буфер, ошибки, `setDataSource`, `prepareAsync`) vs **androidx.media3 ExoPlayer** (+~2–4 МБ APK; HLS, реконнект, playlist, более предсказуемо) vs собственный LibMedia. Дай рекомендацию с плюсами/минусами и оценкой APK/времени; учти 10 потоков (MP3/AAC, HTTPS, вероятно ICY/redirects) и локальные файлы через SAF.
3. **Foreground service/уведомление/MediaSession:** какой тип сервиса и разрешения нужны для targetSdk (проверь targetSdk в build.gradle: если 34/35 — `foregroundServiceType="mediaPlayback"` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK`; POST_NOTIFICATIONS рантайм на 33+); как сделать MediaStyle-уведомление без androidx.media (NotificationCompat.MediaStyle? или platform `Notification.MediaStyle`), PendingIntent, действия play/pause/stop/next, канал важности LOW; как совместить с `BrowserKeepAliveService` (specialUse) — не конфликт process/типов; нужно ли отдельное разрешение/манифест-правки; как не нарушить правила Play/сторов (если применимо).
4. **Audio focus и звонки:** `AudioManager.requestAudioFocus` (AUDIOFOCUS_GAIN, AUDIOFOCUS_LOSS_TRANSIENT, CAN_DUCK), pause/resume на transient loss, duck; AudioAttributes (USAGE_MEDIA/CONTENT_TYPE_MUSIC или SPEECH); Bluetooth/наушники/`ACTION_AUDIO_BECOMING_NOISY`; поведение при звонке/другом плеере; что проверить на Moto/Tecno.
5. **Пресеты и станции:** `radio_presets.json` (id/name/url/logo/codec/lang/genre/builtin), 5–10 встроенных из `radio-stations.json`; «+ Добавить станцию» (имя/URL/логотип), валидация URL (https предпочтительно; http/cleartext — network security config?); ICY/редиректы; проверка потока при добавлении (HEAD/GET 200 audio/*, таймаут); дефолтная станция/последняя; без autoplay.
6. **Локальные аудиофайлы (SAF):** `ACTION_OPEN_DOCUMENT` (audio/*), persistable URI permission, метаданные (длительность/название/artist — MediaMetadataRetriever?), прогресс/seek, список; какие форматы реально (MP3/AAC/OGG/FLAC/WAV) на MediaPlayer vs Media3; как хранить (URI + имя) и не терять доступ; лимиты.
7. **Виджет «Пускач» 2×1/1×1:** AppWidgetProvider vs статический View на стартовой (task-259), RemoteViews/Glance (зависимость), обновление состояния (play/pause, название, буфер/ошибка), клики (PendingIntent broadcast), как обновлять из сервиса; если виджет только на стартовой — можно ли обойтись View + bound state (но фоновое воспроизведение → нужен источник состояния); рекомендация для MVP-1a vs 1b.
8. **Состояние/ошибки/реконнект:** состояния (idle/connecting/buffering/playing/paused/error), таймауты (5–10 с), backoff (1/2/4 с, max), потеря сети/airplane, переключение станций без утечек MediaPlayer, остановка при выгрузке задачи/свайпе из recents? (или «играть при свёрнутом приложении» + «остановить при выходе»), wake lock/baтарея; что не делать.
9. **Тесты/гейты** для MVP-1a (10 станций, pause/resume, switch, lock screen 5 мин, входящий звонок/другой плеер, потеря сети, локальные файлы, 0 FATAL/ANR, APK size/battery) и конкретный порядок шагов на 1–2 дня; что автоматизировать.
10. **Риски/подводные камни** (Android 14 FGS, targetSdk 35, MIC/phone state, cleartext, ICY, MediaPlayer bugs на G57/MTK, эмуляция звонка, Doze, OEM-агрессия Tecno, лицензии логотипов, HLS) и что НЕ делать в MVP-1.
Отвечай по-русски, конкретно, с именами классов/файлов/зависимостей; если чего-то нет в коде — говори «нужно проверить» и что именно.

---
## `MediaSessionBridge.kt` (полностью, 266 строк)
```kotlin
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

```

---
## `MediaActionReceiver.kt`
```kotlin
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

```

---
## `AudioServerService.kt`
```kotlin
/**
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.os.Message

class AudioServerService : LadybirdServiceBase("AudioServerService") {
    override fun handleServiceSpecificMessage(msg: Message): Boolean {
        return false
    }

    override fun onCreate() {
        super.onCreate()
        // Перечень аудиоустройств нужен движку для enumerateDevices/getUserMedia.
        AudioDevicesBridge.attach(applicationContext)
    }

    companion object {
        init {
            System.loadLibrary("audioserverservice")
        }
    }
}

```

---
## `MediaServerService.kt`
```kotlin
/**
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.os.Message

class MediaServerService : LadybirdServiceBase("MediaServerService") {
    override fun handleServiceSpecificMessage(msg: Message): Boolean {
        return false
    }

    companion object {
        init {
            System.loadLibrary("mediaserverservice")
        }
    }
}

```

---
## `BrowserKeepAliveService.kt` (существующий foreground-сервис; для сравнения)
```kotlin
package tech.tenlux.ladybird

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import android.util.Log

/**
 * 114: foreground-сервис, который держит процесс браузера живым, пока открыты вкладки.
 *
 * Tecno Hiber замораживает uid в фоне и рвёт Binder-привязки хелперов (:WebContent1, :Compositor);
 * после возврата из фона — «Unbind failed: could not find connection», «has died :WebContent1»,
 * белый экран/шторка. FGS с IMPORTANCE_LOW-уведомлением «Браузер работает» выводит процесс из
 * фонового cgroup и не даёт системе заморозить/убить его при простое.
 *
 * Всё обёрнуто в runCatching: отсутствие разрешения FOREGROUND_SERVICE/канала/иконки не должно ронять браузер.
 */
class BrowserKeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForeground обязан выполниться в течение 5 секунд после старта сервиса.
        runCatching { startForeground(NOTIFICATION_ID, buildNotification()) }
            .onFailure { Log.w(BrowserKeepAliveService.TAG, "startForeground failed: $it") }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
                stopForeground(Service.STOP_FOREGROUND_REMOVE)
            else
                @Suppress("DEPRECATION") stopForeground(true)
        }
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null)
            return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.fg_keepalive_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Keeps Limes alive while tabs are open" }
        runCatching { manager.createNotificationChannel(channel) }
    }

    private fun buildNotification(): Notification {
        ensureChannel()
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, LadybirdActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_limes)
            .setLargeIcon(BitmapFactory.decodeResource(resources, R.drawable.ic_limes_notify_large))
            .setContentTitle(getString(R.string.fg_keepalive_title))
            .setContentText(getString(R.string.fg_keepalive_text))
            .setOngoing(true)
            .setContentIntent(contentIntent)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        const val TAG = "LadybirdFGS"
        private const val CHANNEL_ID = "browser-keepalive"
        private const val NOTIFICATION_ID = 1001
    }
}

/**
 * 114: управление foreground-сервисом из LadybirdActivity.
 * «Только из foreground» (Android 12+ фоновый старт FGS запрещён) и «только при вкладках».
 */
object KeepAlive {
    @JvmStatic
    @Volatile
    var appInForeground: Boolean = false

    @JvmStatic
    @Volatile
    var hasTabs: Boolean = false

    @JvmStatic
    private var started = false

    @JvmStatic
    fun startIfNeeded(context: Context?) {
        if (!hasTabs || context == null || !appInForeground)
            return
        if (started)
            return
        // Android 12+ (API 31): фоновый старт запрещён — поднимаем только когда приложение на переднем плане.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !appInForeground)
            return
        try {
            val intent = Intent(context, BrowserKeepAliveService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                context.startForegroundService(intent)
            else
                context.startService(intent)
            started = true
            Log.i(BrowserKeepAliveService.TAG, "FGS: start requested (tabs open)")
        } catch (t: Throwable) {
            Log.w(BrowserKeepAliveService.TAG, "FGS: start failed: $t")
        }
    }

    @JvmStatic
    fun stopIfNeeded(context: Context?) {
        if (!started || context == null)
            return
        started = false
        try {
            context.stopService(Intent(context, BrowserKeepAliveService::class.java))
        } catch (t: Throwable) {
            Log.w(BrowserKeepAliveService.TAG, "FGS: stop failed: $t")
        }
    }

    @JvmStatic
    fun update(context: Context?, inForeground: Boolean, tabsNonEmpty: Boolean) {
        appInForeground = inForeground
        hasTabs = tabsNonEmpty
        if (inForeground && tabsNonEmpty)
            startIfNeeded(context)
        else if (!tabsNonEmpty)
            stopIfNeeded(context)
    }
}

```

---
## `AndroidManifest.xml` — сервисы/медиа (строки ~285–340)
```xml
            android:exported="false"
            android:process=":Compositor" />
        <service
            android:name=".ImageDecoderService"
            android:enabled="true"
            android:exported="false"
            android:process=":ImageDecoder" />
        <service
            android:name=".MediaServerService"
            android:enabled="true"
            android:exported="false"
            android:process=":MediaServer" />
        <service
            android:name=".AudioServerService"
            android:enabled="true"
            android:exported="false"
            android:process=":AudioServer" />
        <service
            android:name=".CameraServerService"
            android:enabled="true"
            android:exported="false"
            android:process=":CameraServer" />
        <!-- 114: foreground service «Браузер работает», пока открыты вкладки. specialUse ->
             не триггерит автозапуск при старте системы; поднимаем только из foreground активити. -->
        <service
            android:name=".BrowserKeepAliveService"
            android:enabled="true"
            android:exported="false"
            android:foregroundServiceType="specialUse">
            <property
                android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
                android:value="browser with open tabs" />
        </service>
        <receiver
            android:name=".NotificationDismissReceiver"
            android:exported="false" />

        <receiver
            android:name=".MediaActionReceiver"
            android:exported="false" />

        <!-- B6b: standalone-окно установленного PWA (Web App Manifest → display standalone/minimal-ui/fullscreen).
             Отдельный task (taskAffinity) с обычным process: движок один на процесс, s_java_instance
             перепривязывается между LadybirdActivity и PwaActivity (см. LadybirdActivity.cpp initNativeCode).
             exported=true нужен, чтобы лаунчер запускал pinned-ярлык; PwaActivity принимает только id/URL
             записи из локального PinnedSitesStore — произвольный URL снаружи не откроется. -->
        <activity
            android:name=".PwaActivity"
            android:exported="true"
            android:launchMode="singleTask"
            android:taskAffinity="tech.tenlux.ladybird.pwa"
            android:theme="@style/Theme_Ladybird"
            android:configChanges="orientation|uiMode|screenLayout|screenSize|smallestScreenSize|layoutDirection|locale|fontScale|keyboard|keyboardHidden|navigation|mcc|mnc|density"
            android:windowSoftInputMode="adjustResize"
            android:screenOrientation="unspecified" />
        <!-- B6b: колбэк requestPinShortcut — лаунчер подтвердил закрепление ярлыка. -->

```

---
## `MediaSessionBackendAndroid.h`
```cpp
#pragma once

#include <AK/Function.h>
#include <LibWebView/MediaSessionCoordinator.h>

namespace Ladybird {

// Медиа-сессия Android: сейчас играет страница — показываем уведомление в шторке
// с обложкой/названием и кнопками play/pause/next/prev, а нажатия возвращаем в движок.
class AndroidMediaSessionBackend final : public WebView::MediaSessionPlatformBackend {
public:
    AK_ALLOC_WITH_KMALLOC;

    AndroidMediaSessionBackend();
    virtual ~AndroidMediaSessionBackend() override = default;

    virtual void update(Optional<WebView::NowPlayingState> const&) override;

    // Из JNI: пользователь нажал кнопку в уведомлении/на наушниках.
    static void dispatch_action(int action);
};

}

```

---
## `MediaSessionBackendAndroid.cpp`
```cpp
#include "MediaSessionBackendAndroid.h"
#include "JNIHelpers.h"

#include <AK/Format.h>
#include <AK/StringView.h>
#include <LibWebCommon/Bindings/MediaSession.h>
#include <jni.h>

namespace Ladybird {

static jobject s_media_session_bridge = nullptr;
static jclass s_media_session_bridge_class = nullptr;
static AndroidMediaSessionBackend* s_backend = nullptr;

static jclass media_session_class()
{
    return s_media_session_bridge_class;
}

AndroidMediaSessionBackend::AndroidMediaSessionBackend()
{
    s_backend = this;
}

void AndroidMediaSessionBackend::update(Optional<WebView::NowPlayingState> const& state)
{
    auto* cls = media_session_class();
    if (!cls || !s_media_session_bridge)
        return;

    JavaEnvironment env(global_vm);
    auto* method = env.get()->GetMethodID(cls, "update", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ZZ)V");
    if (!method) {
        env.get()->ExceptionClear();
        return;
    }

    if (!state.has_value()) {
        auto* empty = env.jstring_from_ak_string(MUST(String::from_utf8(""sv)));
        env.get()->CallVoidMethod(s_media_session_bridge, method, empty, empty, empty, JNI_FALSE, JNI_FALSE);
        env.get()->DeleteLocalRef(empty);
        return;
    }

    auto playing = state->playback_state == Web::Bindings::MediaSessionPlaybackState::Playing;
    auto title = env.jstring_from_ak_string(state->title);
    auto artist = env.jstring_from_ak_string(state->artist);
    auto album = env.jstring_from_ak_string(state->album);
    env.get()->CallVoidMethod(s_media_session_bridge, method, title, artist, album,
        playing ? JNI_TRUE : JNI_FALSE, JNI_TRUE);
    env.get()->DeleteLocalRef(title);
    env.get()->DeleteLocalRef(artist);
    env.get()->DeleteLocalRef(album);
    if (env.get()->ExceptionCheck())
        env.get()->ExceptionClear();
}

void AndroidMediaSessionBackend::dispatch_action(int action)
{
    if (!s_backend || !s_backend->on_action)
        return;
    // Порядок значений MediaSessionAction совпадает с порядком в IDL:
    // play, pause, seekbackward, seekforward, previoustrack, nexttrack, skipad, stop, seekto, ...
    auto session_action = static_cast<Web::Bindings::MediaSessionAction>(action);
    s_backend->on_action(session_action, {}, {}, {});
}

}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MediaSessionBridge_nativeRegister(JNIEnv*, jobject);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MediaSessionBridge_nativeMediaAction(JNIEnv*, jobject, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MediaSessionBridge_nativeRegister(JNIEnv* env, jobject thiz)
{
    if (Ladybird::s_media_session_bridge)
        return;
    Ladybird::s_media_session_bridge = env->NewGlobalRef(thiz);
    auto* cls = env->GetObjectClass(thiz);
    Ladybird::s_media_session_bridge_class = reinterpret_cast<jclass>(env->NewGlobalRef(cls));
    env->DeleteLocalRef(cls);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MediaSessionBridge_nativeMediaAction(JNIEnv*, jobject, jint action)
{
    Ladybird::AndroidMediaSessionBackend::dispatch_action(static_cast<int>(action));
}

```
