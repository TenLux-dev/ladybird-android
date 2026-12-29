/**
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.graphics.drawable.Icon
import android.content.IntentFilter
import android.content.BroadcastReceiver
import android.app.RemoteAction
import android.app.PendingIntent
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.media.AudioManager
import android.util.Rational
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.net.Uri
import android.net.ConnectivityManager
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONArray
import androidx.appcompat.app.AppCompatActivity
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlin.io.path.Path
import kotlin.io.path.inputStream
import kotlin.io.path.isDirectory
import kotlin.io.path.outputStream
import tech.tenlux.ladybird.databinding.ActivityMainBinding

// Пока активити пересоздаётся сама (смена темы/языка), старые вкладки закрываются и процесс
// WebContent завершается штатно — шторку «сервис упал» в этот момент не показываем.
// Флаг на уровне файла, потому что смерть процесса приходит уже в новую активити.
@Volatile
private var suppressServiceDeathUntil = 0L

// 112: фон-состояние процесса (не активити) — переживает пересоздание, как suppressServiceDeathUntil.
// onResume ставит true, onPause ставит false (PiP окно остаётся видимым — шторка там и не нужна).
@Volatile
private var isAppInForeground = false
// 112: когда приложение ушло в фон (onPause). Смерть сервиса в пределах ~60 с после фона — LMK/Hiber,
// не краш страницы; шторку не показываем, вкладку чиним тихо в onResume.
@Volatile
private var lastBackgroundedAtMs = 0L
// 0.5.10: пасхалка №1 — задержка сценки в hint поиска после показа стартовой (после первого кадра).
private const val PLACEHOLDER_EGG_DELAY_MS = 700L
// 112: в фоне пришла смерть сервиса/процесса — onResume один раз запускает тихое восстановление вкладки.
@Volatile
private var pendingBackgroundServiceDeath = false
// 112: окно тихого восстановления после возврата из фона (rebind/reload): смерть сервиса в этот момент
// ожидаема — шторку не показываем и не ставим pending-флаг повторно (анти-петля). 0 = окно не активно.
@Volatile
private var suppressServiceDeathDuringRecoveryUntil = 0L
private var lastResumedAtMs = 0L
private var lastRecoveryAttemptAtMs = 0L
private var silentRecoveryAttempts = 0

class LadybirdActivity : AppCompatActivity() {

    /** Цвет текущей темы: работает и внутри лямбд-билдеров, где this — уже не активность. */
    private fun themeColor(lightResource: Int, darkResource: Int): Int =
        ThemeHelper.color(this, lightResource, darkResource)
    private val palette: ThemeHelper.Palette
        get() = ThemeHelper.palette(this)

    /**
     * Состояние одной вкладки: своя web-view, своя история и свой движок.
     * 0.3.1: webView nullable — у выгруженной/ленивой вкладки его нет, остаётся модель
     * (lastCommittedUrl, pageTitle); при выборе WebView создаётся заново.
     */
    private inner class TabState(var webView: WebView? = null) {
        var lastCommittedUrl: String = ""
        var canGoForward: Boolean = false
        var isLoading: Boolean = false
        var pendingNavigationUrl: String? = null
        var lastNavigatedUrl: String = ""
        var lastNavigatedAt: Long = 0L
        var atStartPage: Boolean = false
        /** Иконка, пришедшая до того, как стал известен адрес страницы. */
        var pendingFaviconPng: ByteArray? = null
        /** Приватная вкладка: ничего не пишем в журнал, фавиконки и сессию. */
        var isPrivate: Boolean = false
        /** B9b: имя группы вкладки (null — без группы). Только для обычных; приватные не группируются. */
        var group: String? = null
        /** B9b: вкладка закреплена и показывается в секции «Закреплённые». Только для обычных. */
        var isPinned: Boolean = false
        /** 0.3.1: вкладка выгружена (или ещё не загружена): WebView освобождён, модель сохранена. */
        var discarded: Boolean = false
        /** 0.3.1: когда вкладка стала неактивной (0 — активна); LRU-порядок выгрузки. */
        var hiddenAt: Long = 0L
        /** B3: процесс скрытой вкладки умер — тихо перезагрузить её при следующем показе. */
        var needsReloadAfterProcessDeath: Boolean = false
        /** v186: вкладка показывает статью в режиме чтения (about:srcdoc через loadHtml). */
        var readerActive: Boolean = false
        /** v186: идёт извлечение статьи — повторный тап игнорируется. */
        var readerBusy: Boolean = false
        /** v186: rid последнего запроса извлечения (сверяется с ответом скрипта). */
        var readerRequestRid: Int = 0
        /** v186: URL страницы, с которой запущено извлечение. */
        var readerRequestUrl: String = ""
        /** v189: статья читалки этой вкладки (из неё собирается HTML для показа/восстановления). */
        var readerDoc: SessionStore.ReaderEntry? = null
        /** v189: восстановленная вкладка должна показать reader-документ после поднятия WebView. */
        var readerPendingRestore: Boolean = false
        /** Когда вкладка последний раз подавала признаки жизни (для watchdog). */
        var lastActivityAt: Long = System.currentTimeMillis()
        /** Шторка «страница не отвечает» по этой вкладке уже показана. */
        var hangSheetShown: Boolean = false
        /** Эта шторка сейчас открыта — её нужно закрыть, если загрузка всё-таки завершилась. */
        var hangSheetActive: Boolean = false
        /** 0.3.1: главный фрейм не загрузился — на вкладке показывается заглушка Secure DNS (kill-switch). */
        var secureDnsError: Boolean = false
        /** Сервер и порт из Settings.json в момент ошибки: их показываем в тексте заглушки. */
        var secureDnsErrorServer: String = ""
        var secureDnsErrorPort: Int = EngineSettings.DNS_DEFAULT_PORT
        /** 0.5.10: класс сбоя (SECURE_DNS_DOWN / DOMAIN_BLOCKED / RESOLVE_BLOCKED / AMBIGUOUS). */
        var secureDnsErrorMode: DnsFailureSupport.StubMode = DnsFailureSupport.StubMode.SECURE_DNS_DOWN

        /** B6e (W3): главный фрейм не загрузился из-за сетевого сбоя — показываем офлайн-заглушку. */
        var offlineFallback: Boolean = false
        /** Адрес, который не открылся (для «Повторить» и текста офлайн-заглушки). */
        var offlineFallbackUrl: String = ""

        /** Заголовок страницы из движка: показываем его, если он есть. */
        var pageTitle: String = ""

        /** B6b: последний JSON Web App Manifest этого документа (мост B6a; "" — ещё не приходил). */
        var manifestJson: String = ""

        val title: String
            get() {
                val base = when {
                    pageTitle.isNotEmpty() -> pageTitle
                    atStartPage -> getString(R.string.menu_new_tab)
                    lastCommittedUrl.isNotEmpty() -> lastCommittedUrl
                    else -> getString(R.string.menu_new_tab)
                }
                return if (isPrivate) "${getString(R.string.private_mode_short)} · $base" else base
            }
    }

    private val WATCHDOG_INTERVAL_MS = 5_000L
    private val HANG_TIMEOUT_MS = 30_000L

    private lateinit var binding: ActivityMainBinding
    private lateinit var resourceDir: String
    // B6b: путь userDir храним полем — нужен при перепривязке движка (onResume/rebindNativeToAlive).
    private lateinit var userDir: String
    private lateinit var urlEditText: EditText
    // v194: боковое меню браузера (вместо нижней шторки на 17 пунктов). Создаётся в onCreate
    // и живёт поверх корня разметки; null до onCreate и после onDestroy.
    private var browserDrawer: BrowserDrawer? = null
    // 0.5.10: полноэкранный свитчер вкладок (три сегмента, превью, группы, поиск).
    private var tabSwitcher: TabSwitcherView? = null
    private var tabSwitcherShown = false
    private var timerService = TimerExecutorService()

    private val tabs = mutableListOf<TabState>()
    // 0.5.10: миниатюры вкладок для превью в свитчере (не больше 12, LRU-вытеснение).
    private val tabThumbs = HashMap<TabState, android.graphics.Bitmap>()
    // 0.6 (tabs2): вкладки, в которых сейчас играет звук — заполняется JS-пробой <audio>/<video>
    // при открытом свитчере («Эфир»/radio.html — обычный <audio id="a">, ловится так же).
    private val playingTabs = HashSet<TabState>()
    private val mediaProbeHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var mediaProbeRunning = false
    private var mediaProbeGeneration = 0
    private val mediaProbeRunnable = object : Runnable {
        override fun run() {
            if (tabSwitcher?.isOpenNow != true) return
            probePlayingTabs()
            mediaProbeHandler.postDelayed(this, MEDIA_PROBE_INTERVAL_MS)
        }
    }
    // Надпись «2 из 7» в диалоге поиска по странице.
    private var findStatusView: TextView? = null
    private var activeIndex = 0

    // B6b: установка PWA/ярлыка. Ожидание ответа onWebAppManifestChanged после requestWebAppManifest(force=true)
    // и таймаут, чтобы шторка открылась даже если движок не ответил (тогда — как «манифеста нет»).
    private data class PendingPwaInstall(val webView: WebView, val url: String, val tab: TabState)
    private var pendingPwaInstall: PendingPwaInstall? = null
    private val pwaInstallTimeoutRunnable = Runnable {
        val pending = pendingPwaInstall ?: return@Runnable
        pendingPwaInstall = null
        finishPwaInstallWait(pending, null)
    }

    // 0.3.1: сессия вкладок (SessionStore) и выгрузка неактивных вкладок.
    private lateinit var sessionStore: SessionStore
    /** Пока идёт восстановление, onLoadStart/onTitleChanged не перезаписывают сессию (гонка active). */
    private var restoringSession = false
    /** Момент последней намеренной выгрузки: смерть её WebContent-процесса — не краш. */
    private var lastDeliberateDiscardAtMs = 0L

    private lateinit var startPage: StartPageView
    // 0.5.10: пасхалка №1 — сценка в hint поиска на первом запуске после обновления (1 раз на версию).
    private var placeholderEgg: PlaceholderEgg? = null
    private var placeholderEggPending = false
    private val placeholderEggScheduler = android.os.Handler(android.os.Looper.getMainLooper())
    private var placeholderEggRunnable: Runnable? = null
    // 0.3.1: заглушка «Secure DNS недоступен» (kill-switch); лежит в webViewContainer поверх страницы.
    private lateinit var secureDnsErrorView: SecureDnsErrorView
    // 0.5.10: компактная верхняя DNS-шторка, адаптивная проба сервера и авто-повтор загрузки.
    private lateinit var dnsNotifyDrawer: DnsNotifyDrawer
    private val dnsNotifyHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var dnsNotifyEnabled = true
    private var dnsNotifyIntervalMs = 60000L
    private var dnsNotifyFastIntervalMs = 5000L
    private val dnsNotifyFailThreshold = 2
    private val dnsNotifyTickRunnable = Runnable { dnsNotifyTick() }
    private val dnsAutoRetryDelaysMs = longArrayOf(1500L, 4000L, 8000L)
    private val dnsAutoRetryRunnable = Runnable { dnsAutoRetryTick() }
    private var dnsAutoRetryActive = false
    private var dnsAutoRetryAttempt = 0
    private var dnsAutoRetryWeb: WebView? = null
    private var dnsNotifyDisplayed = false
    private var dnsNotifyNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var dnsNotifyProbeInFlight = false
    private var dnsNotifyShown = false
    private var dnsNotifyStreak = 0
    private var dnsUxProbeGeneration = 0
    // B6e (W3): офлайн-заглушка обычных вкладок (сетевой сбой главного фрейма, SW не отдал страницу).
    private lateinit var offlineFallbackView: OfflineFallbackView
    /** Поколение JS-зонда error page: новый URL/загрузка отменяет устаревший ответ. */
    private var offlineProbeGeneration = 0
    /** Поколение зонда service worker в шторке установки PWA. */
    private var pwaSwProbeGeneration = 0
    // PW-138 (M2): пилюля «🔑 Пароль» поверх контента и мост форм (детект/подстановка/сохранение).
    private lateinit var passwordPill: PasswordPillView
    private lateinit var passwordBridge: PasswordBridge
    private val passwordSessionListener: () -> Unit = {
        runOnUiThread {
            if (::passwordBridge.isInitialized)
                passwordBridge.onSessionLocked()
        }
    }
    private lateinit var visitStore: VisitStore
    private lateinit var bookmarksStore: BookmarksStore
    private lateinit var recentlyClosedStore: RecentlyClosedStore
    private var lastBackPressAt = 0L
    private var backCallbackRegistered = false
    private var appliedThemeRevision = -1
    // v186: сквозной rid для evaluateJavascript-запросов режима чтения.
    private var nextReaderRid = 1

    // 0.5.10: crash-report + safe mode. StartupGuard.beginAttempt() в onCreate решает, показывать
    // ли оффер safe mode (2 падения подряд / safe-mode-test.flag); maybeShowStartupUi() затем
    // показывает отчёт о падении/подсказку safe mode. Поля — зеркало флагов 0.5.10 LBA.
    private var startupGuardOffer = false
    private var startupGuardExitSince = 0L
    private var startupOfferShown = false
    private var startupOfferShowing = false
    private var startupReportLaunched = false
    private var startupHintShown = false
    private var startupCrashCollectDone = false
    private var startupFallbackElapsed = false
    private var startupSuccessScheduled = false

    private val view: WebView
        get() = tabs[activeIndex].webView
            ?: error("у активной вкладки нет WebView")

    // Полноэкранный режим видео: Back должен выходить из него, а не уходить со страницы.
    private var isBrowserFullscreen = false
    private var isInPiP = false
    // PiP «Эфир»: приём действий из PiP-окна (PendingIntent broadcast -> JS window.__radioPip в radio.html).
    private val radioPipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val a = intent?.getStringExtra(RADIO_PIP_EXTRA) ?: return
            handleRadioPipAction(a)
        }
    }
    private var radioPipReceiverRegistered = false
    // Выход из PiP инициирован страницей: системный колбэк не должен повторно
    // сообщать движку о закрытии (иначе двойное close_all_windows = краш WebContent).
    private var pipExitRequestedByEngine = false

    // Android 13+ (predictive back): система больше не зовёт onBackPressed, если в манифесте
    // включён enableOnBackInvokedCallback — Activity просто закрывается. Регистрируем современный
    // колбэк, а onBackPressed остаётся запасным путём для старых версий.
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        handleBack()
    }

    // ------------------------------------------------------------------
    // Picture-in-Picture
    // ------------------------------------------------------------------

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isFinishing || isDestroyed || isInPictureInPictureMode)
            return
        if (suppressRadioPipOnce) {
            suppressRadioPipOnce = false
            return
        }
        // Сворачиваемся в PiP только если реально играет звук страницы: пустой
        // PiP-окошко без видео — бессмысленная трата экрана.
        val audio = getSystemService(AUDIO_SERVICE) as? AudioManager
        if (audio?.isMusicActive != true)
            return
        // «Эфир» (radio.html на loopback 8141): PiP 16:9 с кнопками play/pause/stop; страница в PiP
        // переключается в компактный мини-плеер (CSS @media max-height), звук/4101 остаются движковыми.
        val radioTab = tabs.getOrNull(activeIndex)
        if (radioTab != null && radioTab.lastCommittedUrl.startsWith(RADIO_PAGE_URL_PREFIX)) {
            try {
                // Страница переключается в компактный мини-плеер ДО входа в PiP: в PiP WebView заморожен
                // на полноэкранном layout, а evaluateJavascript из PiP может не дойти до движка.
                radioTab.webView?.evaluateJavascript("(function(){ try { window.__radioPipMode && window.__radioPipMode(true); } catch(e) {} return 'ok'; })()", 900L) { r ->
                    android.util.Log.i("LadybirdPiP", "radioPipMode(true) eval ok=${r.ok} err=${r.error}")
                }
                // Для «Эфира» НЕ замораживаем полноэкранный layout (в отличие от видео): WebView пересчитывается
                // на размер PiP-окна, и страница сама показывает компактный мини-плеер (body.pip / @media max-height),
                // заполняя всё окно. freezeForPiP skipped for radio.
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(android.util.Rational(16, 9))
                    .setActions(radioPipActions())
                    .build()
                enterPictureInPictureMode(params)
                android.util.Log.i("LadybirdPiP", "onUserLeaveHint: radio PiP 16:9 + actions (url=${radioTab.lastCommittedUrl})")
            } catch (e: Throwable) {
                android.util.Log.w("LadybirdPiP", "onUserLeaveHint: radio PiP не удался: ${e.message}")
            }
            return
        }
        try {
            val w = lastPiPVideoWidth.coerceAtLeast(1)
            val h = lastPiPVideoHeight.coerceAtLeast(1)
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(android.util.Rational(w, h))
                .build()
            tabs.getOrNull(activeIndex)?.webView?.freezeForPiP()
            enterPictureInPictureMode(params)
            android.util.Log.i("LadybirdPiP", "onUserLeaveHint: вошли в PiP (isMusicActive=true, ${w}x$h)")
        } catch (e: Throwable) {
            android.util.Log.w("LadybirdPiP", "onUserLeaveHint: enterPictureInPictureMode не удался: ${e.message}")
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPicture: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPicture, newConfig)
        isInPiP = isInPictureInPicture
        android.util.Log.i("LadybirdPiP", "onPictureInPictureModeChanged: isInPiP=$isInPictureInPicture")
        // В PiP страница остаётся видимой и в фокусе: движок должен продолжать отдавать кадры (и звук).
        val webView = tabs.getOrNull(activeIndex)?.webView
        // «Эфир»: сообщаем странице о PiP (WebView в PiP держит полноэкранный layout, поэтому CSS-медиазапрос
        // размера окна не срабатывает) -> radio.html включает компактный мини-плеер (body.pip).
        if (tabs.getOrNull(activeIndex)?.lastCommittedUrl?.startsWith(RADIO_PAGE_URL_PREFIX) == true) {
            try {
                webView?.evaluateJavascript("(function(){ try { window.__radioPipMode && window.__radioPipMode($isInPictureInPicture); } catch(e) {} return 'ok'; })()", 900L) { r ->
                    android.util.Log.i("LadybirdPiP", "radioPipMode($isInPictureInPicture) eval ok=${r.ok} err=${r.error}")
                }
            } catch (_: Throwable) {
            }
        }
        if (isInPictureInPicture) {
            webView?.setSystemVisibility(true)
            webView?.setSystemFocus(true)
            webView?.freezeForPiP()
            // В PiP показываем только картинку страницы: прячем панели браузера.
            hideChromeForPiP()
        } else {
            // Выходим из PiP: возвращаем обычный размер WebView и обычную композицию страницы.
            webView?.unfreezePiP()
            showChromeAfterPiP()
        }
        // Выход PiP система всегда подтверждает движку отдельным IPC (picture_in_picture_exit_completed ->
        // platform_exit_steps): в случае запроса страницы движок НЕ исполнял leave/сброс/резолв синхронно
        // (двухфазный выход), поэтому обязан получить подтверждение от onPictureInPictureModeChanged(false).
        // Повторный вход глушится флагом completing_exit в nativeOnPictureInPictureModeChanged.
        pipExitRequestedByEngine = false
        nativeOnPictureInPictureModeChanged(isInPictureInPicture)
    }

    // Движок просит войти в системный Picture-in-Picture (requestPictureInPicture() страницы).
    // Выход из системного PiP по запросу страницы (document.exitPictureInPicture -> движок -> сюда).
    fun exitPictureInPictureModeForEngine() {
        if (!isInPictureInPictureMode) {
            // Уже не в PiP (система вышла раньше): всё равно подтверждаем движку выход отдельным IPC, чтобы
            // двухфазный выход (pending exit-промис) не завис навсегда.
            nativeOnPictureInPictureModeChanged(false)
            return
        }
        pipExitRequestedByEngine = true
        val work = {
            // Публичного Activity.exitPictureInPictureMode() в Android нет. Разворачиваем PiP обратно
            // в полноэкранное приложение — системное PiP-окно закрывается, onPictureInPictureModeChanged(false)
            // придёт после onResume. Если по какой-то причине не вышло — дочищаем состояние движка вручную.
            try {
                startActivity(Intent(this, LadybirdActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                })
                android.util.Log.i("LadybirdPiP", "exitPictureInPictureModeForEngine: разворачиваю приложение")
            } catch (e: Throwable) {
                android.util.Log.w("LadybirdPiP", "exitPictureInPictureModeForEngine не удался: ${e.message}")
                nativeOnPictureInPictureModeChanged(false)
            }
        }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
            work()
        else
            runOnUiThread { work() }
    }

    // Последний реальный размер видео, который движок передал для PiP (Home-вход использует его же).
    private var lastPiPVideoWidth = 16
    private var lastPiPVideoHeight = 9

    // Движок просит обновить aspect ratio системного PiP (video_size_did_change страницы).
    fun updatePictureInPictureParamsForEngine(width: Int, height: Int) {
        if (!isInPictureInPictureMode)
            return
        runOnUiThread {
            if (isFinishing || isDestroyed || !isInPictureInPictureMode)
                return@runOnUiThread
            try {
                val w = width.coerceAtLeast(1)
                val h = height.coerceAtLeast(1)
                lastPiPVideoWidth = w
                lastPiPVideoHeight = h
                setPictureInPictureParams(PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(w, h)).build())
                android.util.Log.i("LadybirdPiP", "updatePictureInPictureParamsForEngine: aspect $w:$h")
            } catch (e: Throwable) {
                android.util.Log.w("LadybirdPiP", "updatePictureInPictureParamsForEngine не удался: ${e.message}")
            }
        }
    }

    fun enterPictureInPictureModeForEngine(width: Int, height: Int) {
        if (isFinishing || isDestroyed || isInPictureInPictureMode)
            return
        runOnUiThread {
            if (isFinishing || isDestroyed || isInPictureInPictureMode)
                return@runOnUiThread
            try {
                val w = width.coerceAtLeast(1)
                val h = height.coerceAtLeast(1)
                lastPiPVideoWidth = w
                lastPiPVideoHeight = h
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(android.util.Rational(w, h))
                    .build()
                tabs.getOrNull(activeIndex)?.webView?.freezeForPiP()
                enterPictureInPictureMode(params)
                android.util.Log.i("LadybirdPiP", "enterPictureInPictureModeForEngine: вошли в системный PiP (${w}x$h)")
            } catch (e: Throwable) {
                android.util.Log.w("LadybirdPiP", "enterPictureInPictureModeForEngine не удался: ${e.message}")
            }
        }
    }


    // Кнопки PiP-окна «Эфира»: play / pause / stop (broadcast -> JS window.__radioPip в radio.html).
    private fun radioPipActions(): List<RemoteAction> {
        fun act(iconRes: Int, label: String, key: String, code: Int): RemoteAction {
            val i = Intent(RADIO_PIP_ACTION).setPackage(packageName).putExtra(RADIO_PIP_EXTRA, key)
            val pi = PendingIntent.getBroadcast(this, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return RemoteAction(Icon.createWithResource(this, iconRes), label, label, pi)
        }
        return listOf(
            act(R.drawable.ic_play, "Играть", "play", 101),
            act(R.drawable.ic_pause, "Пауза", "pause", 102),
            act(R.drawable.ic_stop_radio, "Стоп", "stop", 103),
        )
    }

    private fun handleRadioPipAction(action: String) {
        val wv = tabs.getOrNull(activeIndex)?.webView ?: return
        val safe = action.filter { it.isLetterOrDigit() }
        android.util.Log.i("LadybirdPiP", "radioPiP action=$safe")
        try {
            wv.evaluateJavascript("(function(){ window.__radioPip && window.__radioPip('$safe'); return 'ok'; })()", 800L) { }
        } catch (t: Throwable) {
            android.util.Log.w("LadybirdPiP", "radioPiP js: ${t.message}")
        }
    }

    // ------------------------------------------------------------------
    // «Эфир»: автоплей с виджета/холодного старта (?autoplay=<i>) — движок блокирует audio.play()
    // без пользовательского жеста (NotAllowedError). Поэтому после загрузки страницы шлём в WebView
    // синтетический тап в область шапки (не кнопка): document click -> play(cur)/play(0), и для движка
    // это обычный touch = user activation. Повторяем, пока не заиграет (до 6 попыток).
    // ------------------------------------------------------------------
    private var radioAutoplayGeneration = 0

    private fun maybeScheduleRadioAutoplayTap(url: String) {
        if (!url.contains("autoplay=")) return
        radioAutoplayGeneration += 1
        val gen = radioAutoplayGeneration
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var attempts = 0
        val run = object : Runnable {
            override fun run() {
                if (gen != radioAutoplayGeneration || isFinishing || isDestroyed) return
                if (attempts >= 6) return
                if (RadioWidgetState.snapshot(this@LadybirdActivity).playing) return
                val wv = tabs.getOrNull(activeIndex)?.webView
                if (wv != null && wv.width > 0 && wv.height > 0 && RadioWidgetState.isLive(this@LadybirdActivity)) {
                    radioSimulateStartTap(wv, attempts)
                }
                attempts += 1
                handler.postDelayed(this, 1300L)
            }
        }
        handler.postDelayed(run, 3200L)
    }

    private fun radioSimulateStartTap(wv: WebView, attempt: Int) {
        try {
            // Тап в шапку страницы (h1/sub): не кнопка, document click -> play(cur)/play(0).
            val x = wv.width / 2f
            val y = kotlin.math.min(wv.height * 0.06f, 34f * resources.displayMetrics.density)
            val downTime = android.os.SystemClock.uptimeMillis()
            val down = android.view.MotionEvent.obtain(downTime, downTime, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
            wv.dispatchTouchEvent(down)
            down.recycle()
            wv.postDelayed({
                try {
                    val up = android.view.MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, x, y, 0)
                    wv.dispatchTouchEvent(up)
                    up.recycle()
                } catch (_: Throwable) {
                }
            }, 70L)
            android.util.Log.i("RadioWidget", "auto-tap attempt=$attempt at ${x.toInt()},${y.toInt()}")
        } catch (t: Throwable) {
            android.util.Log.w("RadioWidget", "auto-tap: ${t.message}")
        }
    }

    // ------------------------------------------------------------------
    // 0.6 «Эфир»: плейлист — выбор локальных треков (SAF) и уведомление страницы
    // ------------------------------------------------------------------
    private fun openRadioLocalPicker() {
        try {
            val l = radioLocalPicker
            if (l == null) {
                android.util.Log.w("RadioPage", "radioLocalPicker not registered")
                return
            }
            suppressRadioPipOnce = true
            l.launch(arrayOf("audio/*"))
            android.util.Log.i("RadioPage", "local picker opened")
        } catch (t: Throwable) {
            android.util.Log.w("RadioPage", "local picker: ${t.message}")
        }
    }

    private fun onRadioLocalPickerResult(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) {
            android.util.Log.i("RadioPage", "local picker cancelled")
            return
        }
        val res = try {
            RadioPlaylistStore.addLocalFiles(this, uris)
        } catch (t: Throwable) {
            "ошибка: ${t.message}"
        }
        android.util.Log.i("RadioPage", "local picker result: $res")
        notifyRadioPlaylistChanged()
    }

    private fun notifyRadioPlaylistChanged() {
        try {
            val wv = tabs.getOrNull(activeIndex)?.webView ?: return
            wv.evaluateJavascript("(function(){ window.__radioPlaylistChanged && window.__radioPlaylistChanged(); return 'ok'; })()", 900L) { r ->
                android.util.Log.i("RadioPage", "playlistChanged eval ok=${r.ok} err=${r.error}")
            }
        } catch (t: Throwable) {
            android.util.Log.w("RadioPage", "playlistChanged: ${t.message}")
        }
    }

    private fun hideChromeForPiP() {
        // v194: в PiP меню браузера не нужно — прячем вместе с нижней панелью.
        browserDrawer?.close(immediate = true)
        closeTabSwitcher(true)
        val bar = binding.bottomBar
        bar.animate().cancel()
        bar.visibility = View.GONE
        binding.urlPill.visibility = View.GONE
        if (trayExpanded) setTrayExpanded(false)
        bottomBarHidden = true
        syncTrayHandleVisibility()
    }

    private fun showChromeAfterPiP() {
        val bar = binding.bottomBar
        bar.visibility = View.VISIBLE
        bar.translationY = 0f
        bottomBarHidden = false
        binding.urlPill.visibility = View.VISIBLE
        syncTrayHandleVisibility()
        updateTrayLayout()
        // Выход из PiP: возвращаем странице обычный вид (список станций) — на случай, если вызов из
        // onPictureInPictureModeChanged не дошёл до движка.
        if (tabs.getOrNull(activeIndex)?.lastCommittedUrl?.startsWith(RADIO_PAGE_URL_PREFIX) == true) {
            try {
                tabs.getOrNull(activeIndex)?.webView?.evaluateJavascript("(function(){ try { window.__radioPipMode && window.__radioPipMode(false); } catch(e) {} return 'ok'; })()", 900L) { r ->
                    android.util.Log.i("LadybirdPiP", "radioPipMode(false) eval ok=${r.ok} err=${r.error}")
                }
            } catch (_: Throwable) {
            }
        }
    }

    // ------------------------------------------------------------------
    // Медиа-кнопки (KEYCODE_MEDIA_*): swip Home, PiP-окно и локскрин отдают
    // их в Activity; перенаправляем в MediaSessionBridge -> движок.
    // ------------------------------------------------------------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode != KeyEvent.KEYCODE_UNKNOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                -> {
                    android.util.Log.i("LadybirdNav", "dispatchKeyEvent media key ${event.keyCode} -> MediaSessionBridge")
                    MediaSessionBridge.dispatchMediaKey(event.keyCode)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun registerBackCallbackIfNeeded() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU)
            return
        if (backCallbackRegistered)
            return
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
        ) {
            handleBack()
        }
        backCallbackRegistered = true
    }

    private fun handleBack() {
        // 0.5.10: открытый свитчер вкладок — первый потребитель Back.
        if (tabSwitcher?.isOpenNow == true) {
            closeTabSwitcher(false)
            return
        }
        // B1 (lb248): открытый попап расширения закрывается первым.
        if (extensionPopupOverlay != null) {
            dismissExtensionPopup()
            return
        }
        // v194: открытое боковое меню — первый потребитель Back. Закрываем его, не трогая
        // историю страницы; сюда приходят и onBackPressed, и OnBackInvokedDispatcher (API 33+).
        if (browserDrawer?.isOpen == true) {
            browserDrawer?.close()
            return
        }
        // 0.5.10: открытая палитра трея / раскрытый трей — следующие потребители Back.
        if (trayPaletteOpen) {
            closeTrayPalette()
            return
        }
        if (trayExpanded) {
            setTrayExpanded(false)
            return
        }
        // В PiP Back закрывает PiP-окно (возвращаемся в приложение), а не листает историю.
        if (isInPictureInPictureMode) {
            exitPictureInPictureModeForEngine()
            return
        }
        if (isBrowserFullscreen) {
            tabs.getOrNull(activeIndex)?.webView?.exitFullscreen()
            setBrowserFullscreen(false)
            return
        }
        // 0.6: стартовая в режиме редактирования — Back сначала выходит из edit-mode (шаг 0).
        if (::startPage.isInitialized && startPage.visibility == View.VISIBLE && startPage.exitEditModeIfNeeded()) return
        val tab = tabs.getOrNull(activeIndex)
        android.util.Log.i(
            "LadybirdNav",
            "back: canGoBack=${view.canGoBack()} стартовая=${tab?.atStartPage} вкладок=${tabs.size}"
        )
        // v189: из читалки Back всегда выходит в обычную страницу. Если истории нет
        // (читалка восстановлена после холодного старта), exitReaderMode откроет исходный URL.
        if (tab != null && tab.readerActive) {
            exitReaderMode()
            return
        }
        // 1. Есть куда вернуться в истории страницы — идём назад.
        if (view.canGoBack()) {
            // 0.3.1: уходим с error page — заглушка Secure DNS больше не актуальна.
            clearSecureDnsError(tab)
            view.goBack()
            return
        }
        // 2. История кончилась — возвращаемся на стартовую страницу вкладки, как в мобильных браузерах.
        if (tab != null && !tab.atStartPage) {
            showStartPage(tab)
            return
        }
        // 3. Мы на стартовой: если вкладка не одна — закрываем её.
        if (tabs.size > 1) {
            closeTab(activeIndex)
            return
        }
        // 4. Осталась одна вкладка и она на стартовой — выходим по второму нажатию.
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastBackPressAt < DOUBLE_BACK_WINDOW_MS) {
            finish()
            return
        }
        lastBackPressAt = now
        android.widget.Toast.makeText(this, getString(R.string.press_back_again_to_exit), android.widget.Toast.LENGTH_SHORT).show()
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(ThemeHelper.wrap(LocaleHelper.wrap(newBase)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeHelper.themeRes(this))
        appliedThemeRevision = ThemeHelper.revision(this)
        super.onCreate(savedInstanceState)
        // 0.6: radio page is served on loopback:8141; start the asset server early so restored radio tabs
        // and the start-page widget (open/tap) load it successfully without going through RadioActivity.
        try { RadioAssetServer.start(applicationContext) } catch (_: Throwable) {}
        s_lastInstance = java.lang.ref.WeakReference(this)
        // PiP «Эфир»: приём действий play/pause/stop из PiP-окна.
        if (!radioPipReceiverRegistered) {
            try {
                val f = IntentFilter(RADIO_PIP_ACTION)
                if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(radioPipReceiver, f, Context.RECEIVER_NOT_EXPORTED)
                else registerReceiver(radioPipReceiver, f)
                radioPipReceiverRegistered = true
            } catch (e: Throwable) {
                android.util.Log.w("LadybirdPiP", "radioPip receiver: ${e.message}")
            }
        }
        // Адблок: миграция настроек content blocking (старый id RU-списка не загружался + встроенные списки).
        ContentBlocker.migrateIfNeeded(this)
        // Маркер GPU-презентации от прошлого запуска убираем ДО старта сервисов: композитор
        // заново отметит его, только если GPU-бэкенд поднялся. Если удалять позже (когда
        // композитор уже пишет маркер), UI не увидит его и уйдёт в CPU-отрисовку.
        // ВАЖНО: только один раз на процесс! При recreate() (смена темы/языка) CompositorService
        // в этом же процессе уже жив и маркер заново не пишет (он пишется только при старте
        // процесса CompositorService.cpp::service_main). Удалив маркер на recreate, UI через
        // 1.2 с уходил в CPU-fallback и снимал SurfaceView → чёрный экран/полосы при скролле.
        // Смерть композитора обрабатывает handleServiceDied: он сам удаляет маркер и
        // перезапускает браузер в CPU-режиме.
        if (!gpuMarkerClearedInProcess) {
            gpuMarkerClearedInProcess = true
            java.io.File(getExternalFilesDir(null), "gpu-compositor-active.flag").delete()
        }
        ThemeHelper.applySystemBars(this)
        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg

        // Пикер файлов: одиночный и множественный выбор. Регистрировать нужно до STARTED.
        filePickerSingle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            finishFilePicker(if (uri != null) listOf(uri) else emptyList())
        }
        filePickerMultiple = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            finishFilePicker(uris)
        }
        radioLocalPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            onRadioLocalPickerResult(uris)
        }

        // Системное разрешение под запрос сайта: получили — разрешаем сайту, отказали — блокируем.
        runtimePermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            answerPermission(if (granted) OUTCOME_ALLOW else OUTCOME_BLOCK)
        }

        microphonePermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val requestId = pendingMicrophoneRequestId
            pendingMicrophoneRequestId = -1L
            if (requestId >= 0)
                MicrophoneBridge.deliver(requestId, granted)
        }

        cameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val requestId = pendingCameraRequestId
            pendingCameraRequestId = -1L
            if (requestId >= 0)
                CameraBridge.deliver(requestId, granted)
        }


        resourceDir = TransferAssets.transferAssets(this)
        val testFile = File("$resourceDir/res/icons/48x48/app-browser.png")
        if (!testFile.exists())
        {
            ZipFile("$resourceDir/ladybird-assets.zip").use { zip ->
                zip.entries().asSequence().forEach { entry ->
                    val fileName = entry.name
                    val file = File("$resourceDir/$fileName")
                    if (!entry.isDirectory)
                    {
                        val parentFolder = File(file.parent!!)
                        if (!parentFolder.exists())
                            parentFolder.mkdirs()
                        zip.getInputStream(entry).use { input ->
                            file.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                    }
                }
            }

        }
        // curl на Android не видит системное хранилище: готовим файл доверенных корней сами.
        // Системные корни Android 12 устарели (нет, например, GlobalSign Root R46 — из-за него
        // не грузились картинки с CDN Яндекса), поэтому берём набор Mozilla из ассетов и
        // дописываем к нему корни устройства (корпоративные и вендорские).
        val certMain = File("$resourceDir/cacert.pem")
        val certIsFresh = certMain.exists() && certMain.length() > 100_000 &&
            certMain.readText().contains("GlobalSign Root R46")
        if (!certIsFresh) {
            certMain.outputStream().use { output ->
                try {
                    File("$resourceDir/res/certs/cacert.pem").inputStream()
                        .use { input -> input.copyTo(output) }
                } catch (error: Exception) {
                    android.util.Log.w("Ladybird", "не удалось открыть набор корней Mozilla: $error")
                }
                try {
                    Files.walk(Path("/system/etc/security/cacerts")).forEach { certPath ->
                        if (!certPath.isDirectory()) {
                            certPath.inputStream().use { input -> input.copyTo(output) }
                        }
                    }
                } catch (error: Exception) {
                    android.util.Log.w("Ladybird", "системные корни не добавились: $error")
                }
            }
        }

        // Диагностика TLS: видно, какой именно набор корней реально ушёл в curl.
        try {
            val certText = if (certMain.exists()) certMain.readText() else ""
            val count = Regex("BEGIN CERTIFICATE").findAll(certText).count()
            android.util.Log.i(
                "Ladybird",
                "CA bundle: size=${certMain.length()} certs=$count " +
                    "r6=${certText.contains("GlobalSign Root CA - R6")} " +
                    "r46=${certText.contains("GlobalSign Root R46")} " +
                    "isrg1=${certText.contains("ISRG Root X1")} " +
                    "alpha2025=${certText.contains("AlphaSSL CA 2025")}"
            )
        } catch (error: Exception) {
            android.util.Log.w("Ladybird", "CA bundle: не прочитать: $error")
        }

        // Геолокация: мост к LocationManager нужен до initNativeCode.
        LocationBridge.attach(applicationContext)
        NotificationBridge.attach(applicationContext)
        MicrophoneBridge.attach(this)
        CameraBridge.attach(this)
        MediaSessionBridge.attach(applicationContext)

        userDir = applicationContext.getExternalFilesDir(null)!!.absolutePath;
        // 188: путь к общей статистике нарушений песочницы (внутренний filesDir) и очистка слотов прошлой сессии.
        try {
            SandboxBridge.nativeInitStats(filesDir.absolutePath)
        } catch (_: Throwable) {
        }
        initNativeCode(resourceDir, "Ladybird", timerService, userDir)
        // 0.3.1: загрузки — применить выбранное число потоков к FileDownloader до первых загрузок.
        // Источник правды — SharedPreferences (BrowserPrefs); в Settings.json движка эти ключи не пишутся.
        DownloadsRepo.applyEngineSettings(this)

        // Запуск по тапу на уведомлении сайта.
        intent?.getLongExtra(NotificationBridge.EXTRA_NOTIFICATION_ID, -1L)?.let { id ->
            if (id >= 0) {
                intent.removeExtra(NotificationBridge.EXTRA_NOTIFICATION_ID)
                NotificationBridge.handleClick(id)
            }
        }

        // Аппаратные кнопки громкости управляют звуком страниц (медиа), а не звонком.
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        CrashLog.install(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // 0.5.10: нижний трей с шевроном — до бокового меню, чтобы меню оставалось поверх.
        setupTray()
        // v194: боковое меню кладём последним ребёнком корня — оно рисуется поверх контента,
        // нижней панели и панели читалки. В состоянии покоя GONE и касаний не забирает.
        val drawer = BrowserDrawer(this)
        binding.root.addView(
            drawer,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        browserDrawer = drawer
        // 0.5.10: пока меню открыто/закрывается — ручка трея скрыта; onDismissed вернёт её.
        drawer.onDismissed = { syncTrayHandleVisibility() }
        // 0.5.10: свитчер вкладок — последним ребёнком корня (поверх меню), в покое GONE.
        val switcher = TabSwitcherView(
            this,
            object : TabSwitcherView.Host {
                override fun onSwitcherClose() { closeTabSwitcher(false) }
                override fun onSwitcherNewTab(private: Boolean) {
                    closeTabSwitcher(true)
                    openNewTab(private = private)
                }
                override fun onSwitcherSwitchTab(index: Int) {
                    closeTabSwitcher(true)
                    switchToTab(index)
                }
                override fun onSwitcherCloseTab(index: Int) {
                    closeTab(index)
                    if (!isFinishing) refreshTabSwitcher()
                }
                override fun onSwitcherOverflow() { showSwitcherOverflowMenu() }
                override fun onSwitcherTabLongPress(index: Int) { showSwitcherTabActions(index) }
                override fun onSwitcherGroupMenu(name: String) { showSwitcherGroupMenu(name) }
                override fun onSwitcherGroupToggle(name: String) {
                    toggleGroupCollapsed(name)
                    refreshTabSwitcher()
                }
                override fun onSwitcherNewGroup() { promptNewGroup(activeIndex) }
            },
        ) { buildTabSwitcherModel() }
        binding.root.addView(
            switcher,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        switcher.elevation = dp(24).toFloat()
        switcher.visibility = View.GONE
        tabSwitcher = switcher
        // 0.5.10: защита от crash-loop. beginAttempt сверяет прошлую попытку с crashlog.txt и
        // системной историей выходов: два падения подряд → оффер «Запустить без GPU» (safe mode).
        val startupState = StartupGuard.beginAttempt(this)
        startupGuardOffer = startupState.offer
        startupGuardExitSince = startupState.exitEvidenceSince
        CrashLog.stage("onCreate")
        // История падений (ApplicationExitInfo) — в фоне; затем на UI показываем отчёт/оффер.
        Thread({
            try {
                CrashReports.collect(applicationContext)
            } catch (_: Throwable) {
            }
            runOnUiThread {
                startupCrashCollectDone = true
                maybeShowStartupUi()
            }
        }, "crash-reports").start()
        // Страховка: даже если сбор истории завис, через 1.5 с показываем startup UI.
        binding.root.postDelayed({
            startupFallbackElapsed = true
            maybeShowStartupUi()
        }, 1500L)
        // 0.5.10: тестовые триггеры (crash-loop-test.flag / crash-test-java.flag / crash-test-native.flag).
        binding.root.postDelayed({ maybeRunCrashTestFlags() }, 1600L)
        // 116: на Transsion (Tecno/Infinix/itel) один раз при первом запуске после первого
        // кадра показываем шторку «фоновая работа» — автозапуск + батарея, иначе вкладки
        // умирают в фоне (Hiber/LMK). Флаг bg_prompt_shown_v1 — показываем один раз.
        binding.root.postDelayed({
            if (isFinishing || isDestroyed)
                return@postDelayed
            maybeShowBgPrompt()
        }, 600L)
        maybeRunVulkanSwapchainTest()
        CrashLog.stage("compositor-start")
        maybeOfferPresentSurface()
        maybeOfferWebGpuLayer()
        maybeRunHardwareBufferShareTest()
        appliedLocaleTag = currentLocaleTag()

        // Watchdog: раз в 5 секунд смотрим, не зависла ли загрузка активной вкладки.
        watchdogHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)

        // Обновления проверяем в фоне, не чаще раза в 6 часов (если нет Google Play — это наш канал).
        // В сборке для IzzyOnDroid обновлениями занимается F-Droid, свой апдейтер там выключен.
        if (!BuildConfig.IZZY_BUILD) {
            checkForUpdates(force = false)
        }
        // Если сервисный процесс умрёт, вкладки зависнут — лучше честно предложить перезапуск.
        HelperServiceLauncher.onServiceDied = { name, bindToken ->
            runOnUiThread {
                // 0.2.7: сначала сообщаем движку, что Android-хелпер вышел (ProcessManager), затем — UI.
                nativeNotifyHelperExited(name, bindToken)
                handleServiceDied(if (name.startsWith("WebContent")) "WebContent" else name)
            }
        }

        // Тёмные системные панели со светлыми иконками: окно уже создано, контроллер доступен.
        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                0,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        }
        urlEditText = binding.urlEditText

        // Стартовая страница не должна открывать клавиатуру сама: фокус держим на корне.
        // Только скрыть клавиатуру на старте, не потеряв adjustResize из манифеста: без флага ADJUST_RESIZE
        // окно не ужималось под IME, и поля ввода внизу страницы оставались под клавиатурой.
        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN,
        )
        binding.root.isFocusableInTouchMode = true
        binding.root.requestFocus()
        urlEditText.clearFocus()

        // Стартовая страница живёт поверх web-view: она нативная и показывается, когда
        // вкладка «дома». Данные для плиток — из локального журнала посещений.
        visitStore = VisitStore(this)
        bookmarksStore = BookmarksStore(this)
        recentlyClosedStore = RecentlyClosedStore(this)
        sessionStore = SessionStore(this)
        startPage = StartPageView(this)
        startPage.onSearch = { raw -> navigateToUserInput(raw) }
        initPlaceholderEgg()
        binding.webViewContainer.addView(
            startPage,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        startPage.visibility = View.GONE

        // 0.3.1: заглушка недоступного Secure DNS (kill-switch). Живёт в контейнере контента,
        // поэтому нижняя панель остаётся доступной; при показе поднимаем её наверх (bringToFront).
        secureDnsErrorView = SecureDnsErrorView(this)
        secureDnsErrorView.onRetry = { retrySecureDnsLoad() }
        secureDnsErrorView.onAllowSystemDns = { allowSystemDnsAndRestart() }
        secureDnsErrorView.onOpenDnsSettings = {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.webViewContainer.addView(
            secureDnsErrorView,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        secureDnsErrorView.visibility = View.GONE

        // 0.5.10: компактная DNS-шторка «Secure DNS недоступен» (верхняя, не блокирует страницу).
        // Кнопки: «Повторить» (перепроба + reload) и «Настройки» (SettingsActivity), высота 44dp.
        dnsNotifyDrawer = DnsNotifyDrawer(this)
        dnsNotifyDrawer.onRetry = { dnsNotifyRetry() }
        dnsNotifyDrawer.onSettings = {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.webViewContainer.addView(
            dnsNotifyDrawer,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.TOP
            )
        )
        dnsNotifyReadConfig()

        // B6e (W3): офлайн-заглушка для обычных вкладок. Живёт в контейнере контента (нижняя
        // панель остаётся доступной), показывается только при сетевом сбое главного фрейма,
        // когда service worker не отдал сохранённую страницу. Сертификатные ошибки и Secure DNS
        // kill-switch её не показывают — их сообщения не маскируем.
        offlineFallbackView = OfflineFallbackView(this)
        offlineFallbackView.onRetry = { retryOfflineFallbackLoad() }
        binding.webViewContainer.addView(
            offlineFallbackView,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        offlineFallbackView.visibility = View.GONE

        // PW-138 (M2): менеджер паролей. Пилюля живёт в контейнере контента; при показе
        // поднимается наверх (web-view новых вкладок добавляются в контейнер позже).
        PasswordSession.bind(this)
        PasswordSession.addListener(passwordSessionListener)
        passwordPill = PasswordPillView(this)
        binding.webViewContainer.addView(passwordPill, passwordPill.layoutParams)
        passwordPill.setOnClickListener { passwordBridge.onFillPillClicked() }
        passwordBridge = PasswordBridge(this)
        passwordBridge.onFillSuggestion = { suggestion ->
            if (suggestion != null) {
                // PW-145: для registration/change — «🔑 Сгенерировать пароль», для login — «🔑 Пароль».
                passwordPill.setGenerateMode(suggestion.generate)
                passwordPill.visibility = View.VISIBLE
                passwordPill.bringToFront()
            } else {
                passwordPill.visibility = View.GONE
            }
        }

        binding.buttonMenu.setOnClickListener { openBrowserDrawer() }
        binding.buttonReload.setOnClickListener { reloadCurrentTabFromUi() }
        binding.buttonHome.setOnClickListener { goToStartPageInCurrentTab() }
        binding.buttonTabs.setOnClickListener { showTabsDialog() }
        // v186: панель режима чтения (видна только при TabState.readerActive).
        binding.readerExit.setOnClickListener { exitReaderMode() }
        binding.readerFontMinus.setOnClickListener { changeReaderFont(-BrowserPrefs.READER_FONT_STEP_PX) }
        binding.readerFontPlus.setOnClickListener { changeReaderFont(BrowserPrefs.READER_FONT_STEP_PX) }
        binding.readerTheme.setOnClickListener { toggleReaderTheme() }
        binding.readerShare.setOnClickListener { shareCurrentPage() }

        urlEditText.setOnFocusChangeListener { field, hasFocus ->
            if (hasFocus) {
                cancelPlaceholderEgg()
                showBottomBar()
                // Как в обычных браузерах: фокус в адресной строке выделяет весь адрес,
                // чтобы набор заменял его, а не дописывал в конец.
                field.post {
                    (field as? android.widget.EditText)?.selectAll()
                }
            }
        }
        urlEditText.setOnEditorActionListener { textView: TextView, actionId: Int, _: KeyEvent? ->
            when (actionId) {
                EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH -> navigateToUserInput(textView.text.toString())
            }
            false
        }

        // Аппаратная клавиша Enter (и часть клавиатур) не приходит как IME-действие,
        // поэтому переход по адресу вешаем ещё и на обычный key listener.
        urlEditText.setOnKeyListener { v, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                (v as EditText).clearFocus()
                navigateToUserInput(urlEditText.text.toString())
                true
            } else {
                false
            }
        }

        // 0.3.1: вкладки всегда создаём из tab_webview, а не из статического WebView в разметке:
        // после dispose на выгруженную вкладку не должно оставаться сильной ссылки из binding.
        val openUrlInNewTab = intent?.getBooleanExtra(EXTRA_OPEN_URL_NEW_TAB, false) == true
        val startUrl = if (openUrlInNewTab) "" else intent.dataString ?: ""
        if (startUrl.isNotEmpty()) {
            bindTab(TabState(newTabWebView()), startUrl, isFirst = true)
            maybeScheduleRadioAutoplayTap(startUrl)
        } else if (!restoreSession()) {
            // Сессии нет или файл битый — обычная стартовая вкладка, без краша.
            bindTab(TabState(newTabWebView()), "", isFirst = true)
        }
        CrashLog.stage("tabs-restored")
        updateTabsButton()
        startTabDiscardTimer()
        // onCreate тоже сохраняет снимок (стартовая вкладка / восстановленная сессия).
        saveSession()
        // lb225: «открыть в новой вкладке» из экрана расширений (в т.ч. холодный старт процесса).
        if (openUrlInNewTab) {
            intent?.dataString?.takeIf { it.isNotEmpty() }?.let { openNewTab(resolveUserInput(it)) }
        }
    }

    // ------------------------------------------------------------------
    // Вкладки
    // ------------------------------------------------------------------

    /** Подписывает колбэки движка вкладки и грузит в неё адрес. */
    // ------------------------------------------------------------------
    // Сессия: вкладки переживают закрытие приложения (0.3.1, SessionStore)
    // ------------------------------------------------------------------

    /** Снимок сессии: только обычные вкладки, порядок и активная; приватные не пишутся. */
    private fun buildSessionSnapshot(): SessionStore.Snapshot {
        val visibleTabs = tabs.filter { !it.isPrivate }
        val entries = visibleTabs.map { tab ->
            // v189: reader-состояние пишем только для НЕприватных вкладок (visibleTabs уже без них)
            // и только пока вкладка действительно в читалке или ждёт её показа после восстановления.
            val reader = tab.readerDoc?.takeIf {
                !tab.atStartPage && (tab.readerActive || tab.readerPendingRestore) && it.url == tab.lastCommittedUrl
            }
            val title = when {
                tab.atStartPage -> ""
                tab.readerActive && reader != null && reader.title.isNotEmpty() -> reader.title
                else -> tab.pageTitle
            }
            SessionStore.TabEntry(
                url = if (tab.atStartPage) "" else tab.lastCommittedUrl,
                title = title,
                reader = reader,
                // B9b: группа и закрепление — часть сессии; visibleTabs уже без приватных вкладок,
                // так что приватные группы/закрепления сюда не попадут даже при ошибке в модели.
                group = TabGroups.cleanName(tab.group),
                pinned = tab.isPinned,
            )
        }
        val activeVisible = visibleTabs.indexOf(tabs.getOrNull(activeIndex)).let { if (it < 0) 0 else it }
        return SessionStore.Snapshot(entries, activeVisible)
    }

    /** Дебаунс-сохранение: одна IO-очередь SessionStore, temp→rename, без блокировки UI. */
    private fun saveSession() {
        if (restoringSession || !::sessionStore.isInitialized)
            return
        sessionStore.save(buildSessionSnapshot())
    }

    /** Немедленная запись с fsync: onPause/restart — сессия уже на диске до возможного убийства процесса. */
    private fun saveSessionNow() {
        if (restoringSession || !::sessionStore.isInitialized)
            return
        sessionStore.save(buildSessionSnapshot())
        sessionStore.flush(sync = true)
    }

    /** Переносит запись из файла в модель вкладки: адрес и заголовок видны в tab strip сразу. */
    private fun applyRestoredEntry(tab: TabState, entry: SessionStore.TabEntry) {
        tab.isPrivate = false
        tab.discarded = true
        tab.webView = null
        tab.lastCommittedUrl = entry.url
        tab.pageTitle = entry.title
        // B9b: группа и закрепление из сессии (в старых файлах их нет → null/false).
        tab.group = entry.group
        tab.isPinned = entry.pinned
        tab.atStartPage = entry.url.isEmpty()
        tab.isLoading = false
        tab.pendingNavigationUrl = null
        tab.canGoForward = false
        tab.lastActivityAt = System.currentTimeMillis()
        tab.secureDnsError = false
        tab.secureDnsErrorServer = ""
        tab.secureDnsErrorPort = EngineSettings.DNS_DEFAULT_PORT
        tab.readerActive = false
        tab.readerBusy = false
        tab.readerRequestRid = 0
        tab.readerRequestUrl = ""
        // v189: статья из сессии; покажется после поднятия WebView (activateTab → loadRestoredReaderWhenReady).
        tab.readerDoc = entry.reader
        tab.readerPendingRestore = entry.reader != null
    }

    /**
     * 0.3.1: восстановление при старте без URL.
     * Модели и заголовки всех вкладок берём из файла сразу; активную поднимаем первой,
     * остальные создаются лениво (без WebView) при первом выборе. true — сессия восстановлена.
     */
    private fun restoreSession(): Boolean {
        val snapshot = try {
            sessionStore.load()
        } catch (error: Exception) {
            android.util.Log.w("LadybirdSession", "сессия не прочиталась: ${error.message}")
            null
        } ?: return false
        val restored = snapshot.tabs.take(MAX_RESTORED_TABS)
        if (restored.isEmpty())
            return false
        val active = snapshot.active.coerceIn(0, restored.lastIndex)
        restoringSession = true
        try {
            val now = android.os.SystemClock.elapsedRealtime()
            for ((index, entry) in restored.withIndex()) {
                val tab = TabState()
                applyRestoredEntry(tab, entry)
                tab.hiddenAt = if (index == active) 0L else now
                tabs.add(tab)
            }
            activeIndex = active
            // B9b: приводим порядок к каноническому (закреплённые → группы → остальные). Для файлов,
            // записанных нами, порядок уже такой; для старых/ручных — раскладка не разъедется с моделью.
            // Активная вкладка отслеживается по ссылке: после перестановки индекс пересчитывается.
            canonicalizeTabs(tabs[active])
            val restoredActive = tabs.getOrNull(activeIndex) ?: tabs[active]
            activateTab(restoredActive)
            android.util.Log.i(
                "LadybirdSession",
                "восстановлено вкладок: ${tabs.size}, активная: $activeIndex, ленивых: ${tabs.count { it.discarded && it !== restoredActive }}, reader: ${tabs.count { it.readerDoc != null }}, групп: ${tabs.mapNotNull { it.group }.distinct().size}, закреплено: ${tabs.count { it.isPinned }}",
            )
        } catch (error: Exception) {
            android.util.Log.w("LadybirdSession", "восстановление не удалось: ${error.message}")
            tabs.clear()
            activeIndex = 0
            return false
        } finally {
            restoringSession = false
        }
        updateTabsButton()
        saveSession()
        return tabs.getOrNull(activeIndex)?.webView != null
    }

    /** 0.3.1: hiddenAt — когда вкладка стала неактивной (0 только у активной), для LRU-выгрузки. */
    private fun updateTabVisibilityModel() {
        // elapsedRealtime: LRU-таймер не зависит от перевода системных часов.
        val now = android.os.SystemClock.elapsedRealtime()
        for ((index, tab) in tabs.withIndex()) {
            if (index == activeIndex)
                tab.hiddenAt = 0L
            else if (tab.hiddenAt == 0L)
                tab.hiddenAt = now
        }
    }

    // ------------------------------------------------------------------
    // B1 prototype (lb248): extension action button + popup overlay.
    // The popup page is an ordinary engine tab view (WebViewImplementationNative) shown as an overlay card,
    // loading moz-extension://<uuid>/<default_popup>. See _work/release-032/B1-EXT-POPUP-248.md.
    // ------------------------------------------------------------------
    private var extensionActionsCache: List<ExtensionAction> = emptyList()
    private var extensionPopupOverlay: android.widget.FrameLayout? = null
    private var extensionPopupWebView: WebView? = null
    // B1c: GPU-presentation handoff for the popup (see openExtensionPopup / dismissExtensionPopup).
    private var presentSurfaceView: android.view.SurfaceView? = null
    private var popupPresentationBorrowed = false
    private var popupPresentationWebView: WebView? = null
    private var popupPresentationShowWebOnDismiss = false

    private fun refreshExtensionActions() {
        if (!::binding.isInitialized)
            return
        binding.buttonExtensionActions.setOnClickListener { onExtensionActionButton() }
        val viewId = tabs.getOrNull(activeIndex)?.webView?.viewId() ?: 0L
        val actions = if (viewId == 0L) emptyList() else runCatching { ExtensionActions.load(this, viewId) }.getOrElse { e ->
            android.util.Log.w("LadybirdExt", "extension action scan failed: $e")
            emptyList()
        }
        extensionActionsCache = actions
        binding.buttonExtensionActions.visibility = if (actions.isEmpty()) View.GONE else View.VISIBLE
        binding.buttonExtensionActions.contentDescription =
            if (actions.size == 1) actions[0].title else getString(R.string.extensions_actions_button)
    }

    private fun onExtensionActionButton() {
        refreshExtensionActions()
        val actions = extensionActionsCache
        if (actions.isEmpty())
            return
        if (actions.size == 1) {
            openExtensionPopup(actions[0])
            return
        }
        // Several toolbar buttons: let the user pick the extension first (same sheet style as the app menu).
        val items = actions.map {
            LucentDialogs.Item(title = it.title.ifEmpty { it.name }, subtitle = it.name, bitmap = it.icon)
        }
        LucentDialogs.sheet(this, getString(R.string.extensions_actions_button), items) { index ->
            actions.getOrNull(index)?.let { openExtensionPopup(it) }
        }
    }

    /** Shows the extension's popup page in an overlay card above the bottom bar (scrim tap / Back closes it). */
    private fun openExtensionPopup(action: ExtensionAction) {
        dismissExtensionPopup()
        val density = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val scrim = android.widget.FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.argb(120, 0, 0, 0))
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            )
            isClickable = true
            setOnClickListener { dismissExtensionPopup() }
        }
        // Firefox clamps extension popups to 800x600 CSS px; on a phone 360dp wide is the natural reading width.
        val width = minOf((360 * density).toInt(), screenW - dp(16))
        val height = minOf((560 * density).toInt(), (screenH * 0.64).toInt())
        val bottomOffset = binding.bottomBar.height + dp(8)
        val card = android.widget.FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 16 * density
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            elevation = 14 * density
            clipToOutline = true
            setOnClickListener { }
        }
        val web = inflateTabView()
        web.visibility = View.VISIBLE
        card.addView(web, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
        ))
        scrim.addView(card, android.widget.FrameLayout.LayoutParams(width, height, android.view.Gravity.BOTTOM or android.view.Gravity.END).apply {
            bottomMargin = bottomOffset
            rightMargin = dp(8)
        })
        binding.root.addView(scrim)
        extensionPopupOverlay = scrim
        extensionPopupWebView = web
        syncTrayHandleVisibility()
        web.onClosed = {
            binding.root.post { if (extensionPopupWebView === web) dismissExtensionPopup() }
        }
        // B1c (lb248): in the default GPU zero-copy mode the Compositor presents through the shared swapchain
        // SurfaceView, while the CPU-bitmap frames of a view without external presentation are all zero — so a
        // plain overlay WebView stays blank. Borrow the presentation for the popup: hide the page underneath from
        // the engine, move/resize the existing SurfaceView to the popup rect on top of the window, and let the
        // popup view be the only visible context painting into the swapchain. The popup WebView still receives
        // the touches (forwarded from the card, which sits above the SurfaceView in the view hierarchy).
        // Without a present surface (CPU mode / GPU compositor off) the overlay WebView just paints by itself.
        val presentSurface = presentSurfaceView
        if (presentSurface != null && presentSurface.parent != null) {
            val activeWeb = tabs.getOrNull(activeIndex)?.webView
            popupPresentationWebView = activeWeb
            popupPresentationBorrowed = true
            popupPresentationShowWebOnDismiss = tabs.getOrNull(activeIndex)?.atStartPage != true
            runCatching {
                activeWeb?.setSystemVisibility(false)
                // Detach first (surfaceDestroyed -> clear_present_surface), then re-attach to the root above the
                // window content at the popup rect; the new surface has the popup size and z-order, and its
                // surfaceCreated re-sends present_surface so the Compositor recreates the swapchain for it.
                (presentSurface.parent as? android.view.ViewGroup)?.removeView(presentSurface)
                presentSurface.setZOrderOnTop(true)
                binding.root.addView(presentSurface, android.widget.FrameLayout.LayoutParams(
                    width, height, android.view.Gravity.BOTTOM or android.view.Gravity.END,
                ).apply {
                    rightMargin = dp(8)
                    bottomMargin = bottomOffset
                })
            }.onFailure { error ->
                popupPresentationBorrowed = false
                popupPresentationWebView = null
                android.util.Log.w("LadybirdExt", "popup presentation handoff failed: $error")
            }
            if (popupPresentationBorrowed) {
                // Touches on the popup rect go to the popup WebView (it is behind the SurfaceView layer); the card
                // itself is clickable and would otherwise swallow them. In CPU mode the card just consumes them.
                card.setOnTouchListener { _, event ->
                    if (popupPresentationBorrowed && extensionPopupWebView === web) {
                        runCatching { web.dispatchTouchEvent(android.view.MotionEvent.obtain(event)) }
                    }
                    true
                }
                android.util.Log.i("LadybirdExt", "extension popup: GPU presentation handed to popup surface (${width}x${height})")
            }
        }
        web.initialize(resourceDir)
        web.applyColorScheme()
        web.applyDesktopMode()
        web.setSystemVisibility(true)
        // Like a new tab (bindTab posts doNavigate 600 ms later), navigate only after the view is laid out and its
        // size/DPR/viewport have reached the engine; a loadURL in the same tick as addView never painted.
        web.postDelayed({
            if (extensionPopupWebView === web) {
                web.nudgeViewport()
                web.loadURL(action.popupUrl)
                android.util.Log.i("LadybirdExt", "extension popup opened: ${action.extensionId} -> ${action.popupUrl}")
            }
        }, 450)
    }

    private fun dismissExtensionPopup() {
        val overlay = extensionPopupOverlay ?: return
        val web = extensionPopupWebView
        extensionPopupOverlay = null
        extensionPopupWebView = null
        syncTrayHandleVisibility()
        if (web != null) {
            web.onClosed = { }
            // B1c: the popup WebView may hold focus/IME (taps were forwarded to it); drop focus before disposing so
            // the IME connection is closed while the native view is still alive.
            runCatching { web.clearFocus() }
            web.visibility = View.GONE
            runCatching { web.setSystemVisibility(false) }
            overlay.removeView(web)
            runCatching { web.dispose() }
        }
        (overlay.parent as? android.view.ViewGroup)?.removeView(overlay)
        // B1c: give the GPU presentation back to the tab's full-content SurfaceView and show the page again.
        if (popupPresentationBorrowed) {
            popupPresentationBorrowed = false
            runCatching {
                presentSurfaceView?.let { surface ->
                    // Detach first (surfaceDestroyed -> clear_present_surface), then leave z-order-on-top and
                    // re-attach full-size (surfaceCreated -> present_surface with the tab-sized surface).
                    (surface.parent as? android.view.ViewGroup)?.removeView(surface)
                    surface.setZOrderOnTop(false)
                    // Index 0, as when maybeOfferPresentSurface added it: below the start page and tab WebViews.
                    binding.webViewContainer.addView(
                        surface,
                        0,
                        android.widget.FrameLayout.LayoutParams(
                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        ),
                    )
                }
            }.onFailure { error -> android.util.Log.w("LadybirdExt", "popup presentation restore failed: $error") }
            // A start-page tab keeps its WebView hidden from the engine (as before the popup); a page tab is shown again.
            if (popupPresentationShowWebOnDismiss)
                popupPresentationWebView?.let { runCatching { it.setSystemVisibility(true) } }
            // B1d: a static page does not repaint by itself when it becomes visible again, and the Compositor only
            // applies the pending swapchain request for the restored surface when a frame arrives (otherwise the
            // page area stays black until the user reloads). Nudge the view (viewport 1px and back) so it repaints
            // into the restored swapchain without a reload; repeat once after the new surface was handed over.
            if (popupPresentationShowWebOnDismiss) {
                popupPresentationWebView?.let { wv ->
                    runCatching { wv.nudgeViewport() }
                    binding.root.postDelayed({
                        if (!popupPresentationBorrowed && extensionPopupOverlay == null && wv === tabs.getOrNull(activeIndex)?.webView)
                            runCatching { wv.nudgeViewport() }
                    }, 450)
                }
            }
            popupPresentationWebView = null
            popupPresentationShowWebOnDismiss = false
            android.util.Log.i("LadybirdExt", "extension popup closed: GPU presentation restored to tab")
        }
    }

    /**
     * Делает вкладку видимой: поднимает WebView выгруженной/ленивой вкладки, показывает
     * стартовую или страницу и запускает отложенную загрузку сохранённого адреса.
     * Инвариант: у активной вкладки webView всегда не null.
     */
    private fun activateTab(tab: TabState) {
        dismissExtensionPopup()
        val recreated = tab.discarded || tab.webView == null
        val web = ensureTabWebView(tab)
        refreshExtensionActions()
        if (tab.atStartPage) {
            tab.needsReloadAfterProcessDeath = false
            showStartPage(tab)
            updateTabsButton()
            syncReaderBar()
            return
        }
        startPage.visibility = View.GONE
        web.visibility = View.VISIBLE
        web.setSystemVisibility(true)
        urlEditText.setText(tab.lastCommittedUrl, TextView.BufferType.EDITABLE)
        urlEditText.clearFocus()
        hideSoftKeyboard()
        if (recreated) {
            binding.progressBar.startLoading()
            if (tab.readerPendingRestore && tab.readerDoc != null)
                loadRestoredReaderWhenReady(tab, web)
            else
                loadRestoredTabWhenReady(tab, web)
            scheduleTabRefresh(web)
        } else if (tab.needsReloadAfterProcessDeath) {
            // B3: скрытая вкладка потеряла WebContent-процесс, пока её не показывали. Движок уже
            // заменил страницу процесса; reload() из crash state поднимает сохранённый документ.
            tab.needsReloadAfterProcessDeath = false
            binding.progressBar.startLoading()
            web.reload()
            scheduleTabRefresh(web)
        } else if (tab.isLoading) {
            binding.progressBar.startLoading()
        } else {
            binding.progressBar.finishLoading()
        }
        updateTabsButton()
        showBottomBar()
        // 0.3.1: у вкладки могла остаться заглушка Secure DNS — показываем её только для активной.
        syncSecureDnsErrorOverlay()
        // PW-138: активная вкладка сменилась — подсказки старой прячем, для загруженной страницы
        // заново запускаем DETECT (ARM идемпотентен по nonce). Для пересозданной — ждём onLoadFinished.
        notifyPasswordActiveTab(tab, if (recreated) "" else tab.lastCommittedUrl)
        syncReaderBar()
    }

    /**
     * Поднимает новую WebView для выгруженной/ленивой вкладки: view, слушатели, initialize.
     * Адрес не грузит — это делает activateTab (активная грузится первой).
     */
    private fun ensureTabWebView(tab: TabState): WebView {
        val existing = tab.webView
        if (existing != null && !tab.discarded)
            return existing
        val webView = newTabWebView()
        webView.visibility = View.GONE
        tab.webView = webView
        tab.discarded = false
        tab.isLoading = false
        tab.pendingNavigationUrl = null
        tab.canGoForward = false
        tab.hangSheetShown = false
        tab.hangSheetActive = false
        tab.needsReloadAfterProcessDeath = false
        tab.readerActive = false
        tab.readerBusy = false
        tab.readerRequestRid = 0
        tab.readerRequestUrl = ""
        tab.lastActivityAt = System.currentTimeMillis()
        tab.secureDnsError = false
        tab.secureDnsErrorServer = ""
        attachTabListeners(tab)
        webView.initialize(resourceDir)
        webView.applyColorScheme()
        webView.applyDesktopMode()
        android.util.Log.i("LadybirdSession", "вкладка поднята заново: '${tab.lastCommittedUrl.take(120)}'")
        return webView
    }

    /**
     * Грузит сохранённый адрес после поднятия WebView. Небольшая задержка — как у openNewTab;
     * если пользователь уже успел перейти по другому адресу, отложенную загрузку отменяем.
     */
    private fun loadRestoredTabWhenReady(tab: TabState, webView: WebView) {
        val url = tab.lastCommittedUrl
        if (url.isEmpty() || tab.atStartPage)
            return
        val requestedAt = System.currentTimeMillis()
        webView.postDelayed({
            if (tab.webView !== webView || tab.discarded || tab.atStartPage)
                return@postDelayed
            // doNavigate обновляет lastNavigatedAt: ручная навигация пользователя уже была — не перебиваем.
            if (tab.lastNavigatedAt >= requestedAt)
                return@postDelayed
            if (tab.lastCommittedUrl != url)
                return@postDelayed
            android.util.Log.i("LadybirdNav", "отложенная загрузка восстановленной вкладки: $url")
            doNavigate(tab, url)
        }, RESTORED_TAB_LOAD_DELAY_MS)
    }

    /**
     * v189: показать восстановленную reader-статью после поднятия WebView. Ждём ту же паузу,
     * что и loadRestoredTabWhenReady (WebContent-клиент должен успеть подключиться). Если
     * пользователь уже ушёл по своему адресу или вкладка выгружена/сменила документ — отмена.
     */
    private fun loadRestoredReaderWhenReady(tab: TabState, webView: WebView) {
        val doc = tab.readerDoc ?: return
        if (!tab.readerPendingRestore)
            return
        val requestedAt = System.currentTimeMillis()
        webView.postDelayed({
            if (tab.webView !== webView || tab.discarded || tab.atStartPage)
                return@postDelayed
            if (!tab.readerPendingRestore || tab.readerDoc !== doc)
                return@postDelayed
            if (tab.lastNavigatedAt >= requestedAt || tab.lastCommittedUrl != doc.url) {
                // Пока поднимался WebView, пользователь уже перешёл по своему адресу — его навигация главнее.
                tab.readerPendingRestore = false
                return@postDelayed
            }
            showRestoredReader(tab, webView, doc)
        }, RESTORED_TAB_LOAD_DELAY_MS)
    }

    /**
     * v189: собрать HTML читалки из сохранённой статьи (текущие шрифт/тема из BrowserPrefs)
     * и показать в этой же вкладке через loadHtml. Original URL уже в lastCommittedUrl/адресной строке.
     */
    private fun showRestoredReader(tab: TabState, webView: WebView, doc: SessionStore.ReaderEntry) {
        if (tab.webView !== webView || tab.discarded || tab.atStartPage)
            return
        val html = try {
            ReaderMode.buildReaderHtml(this, doc)
        } catch (error: Exception) {
            android.util.Log.w("LadybirdReader", "restore: html build failed: ${error.message}")
            tab.readerPendingRestore = false
            loadRestoredTabWhenReady(tab, webView)
            return
        }
        tab.readerPendingRestore = false
        tab.readerDoc = doc
        tab.readerActive = true
        if (doc.title.isNotEmpty())
            tab.pageTitle = doc.title
        android.util.Log.i("LadybirdReader", "restored: chars=${doc.content.length} url=${doc.url}")
        webView.loadHtml(html)
        saveSession()
        syncReaderBar()
        updateTabsButton()
    }

    /**
     * 0.3.1: освобождает WebView вкладки, сохраняя её модель (url/title/порядок).
     * tab.discarded ставится ДО dispose: колбэки старой WebView (onProcessDied, onClosed,
     * onTitleChanged, onLoadStart…) не принимаются за падение и не портят модель.
     */
    private fun releaseTabWebView(tab: TabState) {
        tab.discarded = true
        val web = tab.webView ?: return
        if (::passwordBridge.isInitialized)
            passwordBridge.onTabDisposed(web)
        // Снимаем ссылку до dispose, чтобы поздние runOnUiThread-колбэки видели tab.webView !== wv.
        tab.webView = null
        tab.isLoading = false
        tab.pendingNavigationUrl = null
        tab.canGoForward = false
        tab.hangSheetShown = false
        tab.hangSheetActive = false
        tab.secureDnsError = false
        tab.secureDnsErrorServer = ""
        tab.readerActive = false
        tab.readerBusy = false
        tab.readerRequestRid = 0
        tab.readerRequestUrl = ""
        // v189: история WebView потеряна вместе с reader-документом — сохранённую статью не тянем.
        tab.readerDoc = null
        tab.readerPendingRestore = false
        // Смерть WebContent, которая может последовать за закрытием последней страницы процесса, —
        // следствие намеренной выгрузки, а не краш (см. handleServiceDied / onProcessDied).
        lastDeliberateDiscardAtMs = android.os.SystemClock.elapsedRealtime()
        try {
            web.visibility = View.GONE
            binding.webViewContainer.removeView(web)
            web.dispose()
        } catch (error: Throwable) {
            android.util.Log.w("LadybirdSession", "dispose выгруженной вкладки: ${error.message}")
        }
    }

    /** Общие условия выгрузки: никаких диалогов/выборов файлов/запросов разрешений/аудио/PiP. */
    private fun canDiscardInactiveTabs(): Boolean {
        if (isFinishing || isDestroyed)
            return false
        if (tabs.size <= 1)
            return false
        // Отдельного «играет ли звук именно эта вкладка» у UI нет — при любом звуке не трогаем ничего.
        val audio = getSystemService(AUDIO_SERVICE) as? AudioManager
        if (audio?.isMusicActive == true)
            return false
        if (isInPictureInPictureMode || isInPiP || isBrowserFullscreen)
            return false
        // Открытые диалоги: шторки LucentDialogs, поиск по странице (отдельный Dialog), JS-диалоги,
        // а также боковое меню (v194: раньше это была шторка LucentDialogs, она тоже блокировала выгрузку).
        if (LucentDialogs.isShowing() || findDialog?.isShowing == true || browserDrawer?.isOpen == true)
            return false
        // Выбор файла и запросы разрешений (сайтовые и системные) ещё не завершены.
        if (pendingFilePickerTab != null || pendingPromptWebView != null || permissionPopup != null)
            return false
        if (pendingMicrophoneRequestId >= 0L || pendingCameraRequestId >= 0L)
            return false
        return true
    }

    /** Можно ли выгрузить конкретную вкладку: только скрытая, не грузится, с адресом для возврата. */
    private fun canDiscardTab(tab: TabState): Boolean {
        if (tab.discarded || tab.webView == null)
            return false
        if (tab === tabs.getOrNull(activeIndex))
            return false
        // v186/v189: reader-страница (или восстановленная статья, ждущая показа) — не выгружаем:
        // пока вкладка в читалке, её WebView и история остаются живыми.
        if (tab.readerActive || tab.readerBusy || tab.readerPendingRestore)
            return false
        if (tab.isLoading || tab.pendingNavigationUrl != null)
            return false
        if (tab.hangSheetActive || tab.hangSheetShown)
            return false
        // Скрытая вкладка на стартовой: при возврате WebView не нужен, просто покажем стартовую.
        if (tab.atStartPage)
            return true
        // Без адреса страницу не вернуть: попапы с пустым URL и about:-вкладки не выгружаем.
        val url = tab.lastCommittedUrl.ifEmpty { tab.lastNavigatedUrl }
        if (url.isEmpty() || url.startsWith("about:"))
            return false
        return true
    }

    /**
     * 0.3.1: выгружает неактивные вкладки LRU (дольше всех скрытые — первыми).
     * minHiddenMs = 0 — по давлению памяти (onTrimMemory/onLowMemory); иначе таймер N минут.
     * Возвращает число выгруженных вкладок.
     */
    private fun discardInactiveTabs(reason: String, minHiddenMs: Long): Int {
        if (!canDiscardInactiveTabs())
            return 0
        val now = android.os.SystemClock.elapsedRealtime()
        val candidates = tabs.filter { tab ->
            tab.hiddenAt > 0L && now - tab.hiddenAt >= minHiddenMs && canDiscardTab(tab)
        }.sortedBy { it.hiddenAt }
        if (candidates.isEmpty())
            return 0
        var count = 0
        for (tab in candidates) {
            // Перепроверяем перед каждой: предыдущий dispose мог изменить состояние (диалог, загрузка).
            if (!canDiscardInactiveTabs() || !canDiscardTab(tab))
                continue
            android.util.Log.i(
                "LadybirdSession",
                "выгрузка вкладки ($reason): скрыта ${now - tab.hiddenAt}мс, url='${tab.lastCommittedUrl.take(120)}'",
            )
            releaseTabWebView(tab)
            count += 1
        }
        if (count > 0) {
            // Состав и порядок вкладок не меняются, но фиксируем актуальный снимок модели.
            saveSession()
        }
        return count
    }

    // ------------------------------------------------------------------
    // 0.3.1: таймер выгрузки неактивных вкладок и реакция на давление памяти
    // ------------------------------------------------------------------

    private val tabDiscardHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val tabDiscardRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed)
                return
            runTabDiscardTimer()
            tabDiscardHandler.postDelayed(this, TAB_DISCARD_CHECK_INTERVAL_MS)
        }
    }

    private fun startTabDiscardTimer() {
        tabDiscardHandler.removeCallbacks(tabDiscardRunnable)
        tabDiscardHandler.postDelayed(tabDiscardRunnable, TAB_DISCARD_CHECK_INTERVAL_MS)
    }

    /** Настройка читается на каждом тике/возврате — «Выкл / 30 мин / 2 ч / 24 ч» без рестарта. */
    private fun runTabDiscardTimer() {
        val minutes = BrowserPrefs.discardInactiveMinutes(this)
        if (minutes <= 0)
            return
        discardInactiveTabs("timer ${minutes}m", minutes * 60_000L)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Только «горячие» уровни давления, пока приложение на экране (как в задаче 0.3.1).
        // Фоновые TRIM_MEMORY_BACKGROUND/… не трогаем: в фоне работает только таймер N минут,
        // иначе обычный уход в фон сразу выгружал бы все скрытые вкладки.
        when (level) {
            android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                // «Выкл» в настройке = автоматическая выгрузка выключена полностью.
                if (BrowserPrefs.discardInactiveMinutes(this) > 0)
                    discardInactiveTabs("trimMemory $level", 0L)
            }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (BrowserPrefs.discardInactiveMinutes(this) > 0)
            discardInactiveTabs("onLowMemory", 0L)
    }

    /**
     * PW-138: сообщает PasswordBridge, какая вкладка активна. [urlOverride] — "" для
     * новой/восстановленной вкладки (страница ещё не загружена; детект придёт по onLoadFinished).
     */
    private fun notifyPasswordActiveTab(tab: TabState?, urlOverride: String? = null) {
        if (!::passwordBridge.isInitialized)
            return
        val wv = tab?.webView
        val url = urlOverride ?: when {
            tab == null || tab.atStartPage || tab.discarded -> ""
            else -> tab.lastCommittedUrl
        }
        passwordBridge.onActiveTabChanged(wv, tab?.isPrivate == true, url)
    }

    /** Подписка вкладки на события движка: общая часть для обычных вкладок и всплывающих окон. */
    private fun attachTabListeners(tab: TabState) {
        // 0.3.1: webView у TabState теперь nullable; слушатели навешиваются на конкретный view
        // и в каждом колбэке проверяют, что он всё ещё принадлежит вкладке и она не выгружена.
        val wv = tab.webView ?: return
        wv.applyDesktopMode()
        // 0.5.10: PTR в приоритете над DNS-шторкой — при изменении состояния пересинхронизируем.
        wv.onPtrStateChanged = {
            runOnUiThread { syncDnsNotifyOverlay() }
        }
        // PW-138: фокус на password-поле (is_sensitive) и события PasswordBridge из служебного prompt.
        wv.onSensitiveFocusChanged = { focused ->
            if (::passwordBridge.isInitialized)
                passwordBridge.onSensitiveFocusChanged(wv, focused)
        }
        wv.onPasswordEvent = { nonce, payload ->
            if (::passwordBridge.isInitialized)
                passwordBridge.onPasswordEvent(wv, nonce, payload)
        }
        wv.onLoadStart = { loadedUrl: String, _ ->
            runOnUiThread {
                if (tab.webView !== wv || tab.discarded)
                    return@runOnUiThread
                // PW-138: навигация/SPA-URL изменились — прячем пилюлю и проверяем pending-кандидата.
                if (::passwordBridge.isInitialized)
                    passwordBridge.onLoadStarted(wv, tab === tabs.getOrNull(activeIndex), tab.isPrivate, loadedUrl)
                // about:blank прилетает как промежуточное состояние и затирает реальный адрес.
                if (loadedUrl.isNotEmpty() && !loadedUrl.startsWith("about:")) {
                    tab.lastCommittedUrl = loadedUrl
                    // v189: обычная навигация (в т.ч. по ссылке из статьи) — вкладка больше не в
                    // читалке. Сбрасываем ДО saveSession, чтобы reader-HTML не записался под новым URL.
                    tab.readerActive = false
                    tab.readerPendingRestore = false
                    // 0.3.1: новый URL — заглушка Secure DNS больше не актуальна. Если загрузка
                    // снова упадёт, native пришлёт onMainFrameLoadFailed и она вернётся.
                    tab.secureDnsError = false
                    tab.secureDnsErrorServer = ""
                    // B6e: новый URL — старая офлайн-заглушка тоже не актуальна; устаревший
                    // зонд error page (если ещё летел) отменяем поколением.
                    tab.offlineFallback = false
                    tab.offlineFallbackUrl = ""
                    offlineProbeGeneration += 1
                    if (tab === tabs.getOrNull(activeIndex))
                        syncOfflineFallbackOverlay()
                    saveSession()
                    if (tab === tabs.getOrNull(activeIndex)) {
                        urlEditText.setText(loadedUrl, TextView.BufferType.EDITABLE)
                        refreshSecurityIndicator()
                        // URL меняется и внутри SPA (history API, отправка сообщения в веб-чате) — не выдёргиваем
                        // панель поверх поля ввода/контента. Если панель уже видна, она остаётся; вернуть её
                        // после скрытия можно свайпом вверх (onPageScrolledBy) или действиями вкладок.
                        syncSecureDnsErrorOverlay()
                    }
                }
                // v186/v189: about:srcdoc верхнего уровня — документ режима чтения (loadHtml в этой
                // вкладке; так же выглядит восстановление после рестарта и возврат по истории на
                // reader-запись). Любой обычный URL — обычная страница: панель читалки прячем.
                // about:blank не трогает флаг.
                if (loadedUrl == "about:srcdoc") {
                    // Возврат по истории на reader-запись после перехода по ссылке: движок снова
                    // прислал about:srcdoc, а lastCommittedUrl остался от ссылки. Возвращаем
                    // исходный URL статьи, чтобы адресная строка и сессия были верными.
                    val doc = tab.readerDoc
                    if (doc != null && doc.url.isNotEmpty() && tab.lastCommittedUrl != doc.url) {
                        tab.lastCommittedUrl = doc.url
                        if (tab === tabs.getOrNull(activeIndex)) {
                            urlEditText.setText(doc.url, TextView.BufferType.EDITABLE)
                            refreshSecurityIndicator()
                        }
                    }
                    if (!tab.readerActive) {
                        tab.readerActive = true
                        tab.readerPendingRestore = false
                        saveSession()
                    }
                }
                if (tab === tabs.getOrNull(activeIndex))
                    syncReaderBar()
            }
        }
        // 0.3.1: главный фрейм не загрузился — движок показал error page (about:error).
        // Заглушку Secure DNS показываем только при активном kill-switch (custom DNS без fallback).
        wv.onMainFrameLoadFailed = { failedUrl: String ->
            runOnUiThread {
                if (tab.webView !== wv || tab.discarded)
                    return@runOnUiThread
                if (::passwordBridge.isInitialized)
                    passwordBridge.onLoadFailed(wv, tab === tabs.getOrNull(activeIndex), tab.isPrivate)
                // Пока висел таймаут, пользователь мог ввести новый адрес: onLoadingStateChanged(false)
                // уже запустил отложенную навигацию (tab.isLoading=true). Старый сбой не показываем.
                if (tab.isLoading)
                    return@runOnUiThread
                val dns = EngineSettings.dnsSettings(this)
                val killSwitch = dns.isCustom && !EngineSettings.isDnsFallbackEnabled(this)
                if (!killSwitch) {
                    // Обычная ошибка без custom DNS или с включённым fallback: штатную error page
                    // движка заменяет офлайн-заглушка, только если сбой сетевой (не сертификат).
                    // B4: короткий локализованный тост поверх (error page движка англоязычная) —
                    // сразу понятно, что страница не открылась и какой хост не отвечает.
                    if (tab === tabs.getOrNull(activeIndex) && isAppInForeground)
                        showPageLoadFailedToast(failedUrl)
                    if (tab.secureDnsError) {
                        tab.secureDnsError = false
                        tab.secureDnsErrorServer = ""
                        if (tab === tabs.getOrNull(activeIndex))
                            syncSecureDnsErrorOverlay()
                    }
                    maybeShowOfflineFallback(tab, wv, failedUrl)
                    return@runOnUiThread
                }
                // B6e: при активном kill-switch показываем заглушку Secure DNS — офлайн-заглушку
                // (если была) убираем, чтобы не маскировать сообщение о DNS.
                tab.offlineFallback = false
                tab.offlineFallbackUrl = ""
                offlineProbeGeneration += 1
                // URL, который не открылся. Для перехода по ссылке адресная строка могла ещё не
                // обновиться — синхронизируем её и сессию, чтобы «Повторить» и перезапуск
                // перезагрузили именно этот адрес.
                if (failedUrl.isNotEmpty() && !failedUrl.startsWith("about:")) {
                    if (tab.lastCommittedUrl != failedUrl) {
                        tab.lastCommittedUrl = failedUrl
                        saveSession()
                    }
                    if (tab === tabs.getOrNull(activeIndex)) {
                        urlEditText.setText(failedUrl, TextView.BufferType.EDITABLE)
                        refreshSecurityIndicator()
                    }
                }
                tab.secureDnsErrorServer = dns.server
                tab.secureDnsErrorPort = dns.port
                tab.lastActivityAt = System.currentTimeMillis()
                android.util.Log.i(
                    "LadybirdDns",
                    "Secure DNS kill-switch: главный фрейм не загрузился (url='${failedUrl.take(160)}', server=${dns.server}:${dns.port}) — классифицирую сбой",
                )
                // 0.5.10: сначала читаем класс error page движка и пробуем сам DNS-сервер —
                // SECURE_DNS_DOWN / DOMAIN_BLOCKED / RESOLVE_BLOCKED / AMBIGUOUS.
                handleKillSwitchLoadFailed(tab, wv, failedUrl, dns)
            }
        }
        // Загрузка главного фрейма завершилась без сетевого сбоя (сбой приходит в
        // onMainFrameLoadFailed): прячем заглушку, если она была.
        wv.onMainFrameLoadFinished = { loadedUrl: String ->
            runOnUiThread {
                if (tab.webView !== wv || tab.discarded)
                    return@runOnUiThread
                // PW-138: после загрузки — DETECT/ARM и, если был submit, решение «сохранить?».
                if (::passwordBridge.isInitialized)
                    passwordBridge.onPageReady(wv, tab.isPrivate, loadedUrl)
                if (tab.secureDnsError) {
                    tab.secureDnsError = false
                    tab.secureDnsErrorServer = ""
                    if (tab === tabs.getOrNull(activeIndex))
                        syncSecureDnsErrorOverlay()
                }
                // 0.5.10: страница загрузилась — сбрасываем цепочку авто-повторов DNS.
                resetDnsAutoRetry("page-loaded")
                // B6e: страница успешно загрузилась (в т.ч. после «Повторить» или из SW-кэша) —
                // офлайн-заглушку и её зонд убираем.
                if (tab.offlineFallback || tab.offlineFallbackUrl.isNotEmpty()) {
                    tab.offlineFallback = false
                    tab.offlineFallbackUrl = ""
                    offlineProbeGeneration += 1
                    if (tab === tabs.getOrNull(activeIndex))
                        syncOfflineFallbackOverlay()
                }
                // v186: к этому моменту PasswordBridge.onPageReady(about:srcdoc) уже отменил
                // старые evaluate — шрифт/тему применяем только после load finished (кнопками).
                if (tab === tabs.getOrNull(activeIndex))
                    syncReaderBar()
            }
        }
        wv.onLoadingStateChanged = { loading ->
            runOnUiThread {
                if (tab.webView !== wv || tab.discarded)
                    return@runOnUiThread
                tab.isLoading = loading
                tab.lastActivityAt = System.currentTimeMillis()
                if (!loading) {
                    tab.hangSheetShown = false
                    // Страница догрузилась, пока висела шторка — убираем её сами.
                    if (tab.hangSheetActive) {
                        tab.hangSheetActive = false
                        LucentDialogs.dismissCurrent()
                    }
                }
                if (tab === tabs.getOrNull(activeIndex)) {
                    if (loading) binding.progressBar.startLoading() else binding.progressBar.finishLoading()
                    if (!loading) {
                        urlEditText.clearFocus()
                        hideSoftKeyboard()
                        scheduleBottomBarIdleHide()
                        wv.invalidate()
                        if (tab.lastCommittedUrl.isNotEmpty() && !tab.isPrivate) {
                            visitStore.record(tab.lastCommittedUrl)
                            tab.pendingFaviconPng?.let { storeFavicon(tab, it) }
                        }
                        // Пока грузилась предыдущая страница, движок игнорировал новый адрес.
                        tab.pendingNavigationUrl?.let { pending ->
                            tab.pendingNavigationUrl = null
                            if (tab.lastCommittedUrl != pending)
                                doNavigate(tab, pending)
                        }
                    }
                }
            }
        }
        wv.onNavigationStateChanged = { _, canGoForward ->
            runOnUiThread {
                if (tab.webView === wv && !tab.discarded) {
                    tab.canGoForward = canGoForward
                    tab.lastActivityAt = System.currentTimeMillis()
                }
            }
        }
        wv.onFaviconChanged = { png ->
            runOnUiThread {
                if (tab.webView === wv && !tab.discarded)
                    storeFavicon(tab, png)
            }
        }
        wv.onNetworkProgress = { active, finished ->
            runOnUiThread {
                if (tab.webView !== wv || tab.discarded)
                    return@runOnUiThread
                tab.lastActivityAt = System.currentTimeMillis()
                if (tab !== tabs.getOrNull(activeIndex))
                    return@runOnUiThread
                val total = active + finished
                if (tab.isLoading && total > 0)
                    binding.progressBar.setProgress(finished.toFloat() / total)
            }
        }
        wv.onScrollDirection = { direction ->
            runOnUiThread {
                if (tab.webView === wv && !tab.discarded && tab === tabs.getOrNull(activeIndex))
                    onPageScrolledBy(direction.toFloat())
            }
        }
        wv.onScrollDelta = { dy ->
            runOnUiThread {
                if (tab.webView === wv && !tab.discarded && tab === tabs.getOrNull(activeIndex))
                    onPageScrolledBy(dy)
            }
        }
        wv.onPageTapped = {
            runOnUiThread {
                if (tab.webView === wv && !tab.discarded && tab === tabs.getOrNull(activeIndex))
                    onPageTappedForBottomBar()
            }
        }

        wv.onNewWebViewRequested = { activate, traversable ->
            if (tab.webView === wv && !tab.discarded) createPopupTab(activate, traversable) else ""
        }
        wv.onSelectedText = { text ->
            runOnUiThread { if (tab.webView === wv && !tab.discarded) copyToClipboard(text) }
        }
        wv.onFullscreenChanged = { fullscreen ->
            runOnUiThread { if (tab.webView === wv && !tab.discarded) setBrowserFullscreen(fullscreen) }
        }
        // screen.orientation.lock() со страницы (YouTube в полном экране принудительно
        // просит ландшафт, независимо от системного автоповорота).
        wv.onScreenOrientationLock = { lockType ->
            runOnUiThread { if (tab.webView === wv && !tab.discarded) applyScreenOrientationLock(lockType) }
        }
        // Свайп от края экрана — назад по истории, как в мобильных браузерах.
        wv.onEdgeSwipeBack = {
            runOnUiThread { if (tab.webView === wv && !tab.discarded) handleBack() }
        }
        wv.onProcessDied = {
            runOnUiThread {
                // 0.3.1: намеренная выгрузка (dispose) идёт с tab.discarded = true ДО dispose —
                // смерть процесса выгруженной вкладки не считается падением страницы.
                if (tab.webView === wv && !tab.discarded)
                    handlePageProcessDied(tab)
                else
                    android.util.Log.i("LBSwap", "onProcessDied для выгруженной вкладки — подавлено")
            }
        }
        wv.onContextMenu = { kind, linkUrl, pageUrl, selectedText ->
            runOnUiThread {
                if (tab.webView === wv && !tab.discarded)
                    showContextMenu(kind, linkUrl, pageUrl, selectedText)
            }
        }
        wv.onFindInPage = { current, total ->
            runOnUiThread {
                if (tab.webView !== wv || tab.discarded)
                    return@runOnUiThread
                findStatusView?.text = when {
                    total < 0 -> ""
                    total == 0 -> getString(R.string.find_no_matches)
                    else -> getString(R.string.find_counter, current, total)
                }
            }
        }
        wv.onClosed = {
            // NB: колбэк вызывается из самого движка, а closeTab уничтожает объект, внутри которого
            // мы сейчас находимся. Поэтому удаление откладываем до следующего обхода очереди.
            binding.root.post {
                if (tab.webView === wv && !tab.discarded) {
                    val index = tabs.indexOf(tab)
                    if (index >= 0)
                        closeTab(index)
                }
            }
        }

        // Диалоги, поля формы и выбор файлов: одни и те же подписки нужны и обычным
        // вкладкам, и попапам — поэтому живут здесь, а не в bindTab.
        wv.onFilePickerRequested = { acceptJson, allowMultiple ->
            if (tab.webView === wv && !tab.discarded)
                openFilePicker(wv, acceptJson, allowMultiple)
        }
        wv.onAlertDialog = { message -> if (tab.webView === wv && !tab.discarded) showAlertDialog(wv, message) }
        wv.onConfirmDialog = { message -> if (tab.webView === wv && !tab.discarded) showConfirmDialog(wv, message) }
        wv.onPromptDialog = { message, defaultText ->
            if (tab.webView === wv && !tab.discarded)
                showPromptDialog(wv, message, defaultText)
        }
        // Страница просит закрыть диалог сама — например, документ выгружается.
        wv.onAcceptDialog = { if (tab.webView === wv && !tab.discarded) LucentDialogs.dismissCurrent() }
        wv.onDismissDialog = { if (tab.webView === wv && !tab.discarded) LucentDialogs.dismissCurrent() }
        wv.onSelectDropdown = { requestId, json -> if (tab.webView === wv && !tab.discarded) showSelectDropdown(wv, requestId, json) }
        wv.onTitleChanged = { title ->
            runOnUiThread {
                if (tab.webView === wv && !tab.discarded) {
                    tab.pageTitle = title
                    // 0.3.1: заголовок тоже часть сессии — сохраняем (дебаунс в SessionStore).
                    saveSession()
                    if (tab.readerActive && tab === tabs.getOrNull(activeIndex))
                        binding.readerTitle.text = title.ifEmpty { getString(R.string.menu_reader_mode) }
                }
            }
        }
        // B6b: состояние Web App Manifest документа (мост B6a). Держим последний JSON на вкладке —
        // меню по нему выбирает «Установить приложение» или «Добавить на главный экран», а ожидание
        // установки по этому колбэку узнаёт, что принудительный переопрос (force=true) завершён.
        wv.onWebAppManifestChanged = { manifestJson ->
            runOnUiThread {
                if (tab.webView !== wv || tab.discarded) return@runOnUiThread
                tab.manifestJson = manifestJson
                val pending = pendingPwaInstall
                if (pending != null && pending.webView === wv && PwaManifest.stateOf(manifestJson) != "pending") {
                    pendingPwaInstall = null
                    binding.root.removeCallbacks(pwaInstallTimeoutRunnable)
                    finishPwaInstallWait(pending, manifestJson)
                }
            }
        }
        wv.onRequestDatePicker = { inputType, value, minimum, maximum ->
            if (tab.webView === wv && !tab.discarded)
                showDatePicker(wv, inputType, value, minimum, maximum)
        }
        wv.onRequestColorPicker = { currentColor ->
            if (tab.webView === wv && !tab.discarded)
                showColorPicker(wv, currentColor)
        }
        wv.onPermissionPrompt = { promptId, name, origin ->
            if (tab.webView === wv && !tab.discarded)
                showPermissionPrompt(wv, promptId, name, origin)
        }
        // Движок сам снял запрос (страница ушла или запрос отменён): закрываем карточку
        // разрешения, а не только произвольную шторку LucentDialogs. Ожидание сбрасываем
        // без ответа: движок уже снял запрос и сам рассылает ожидающим Ignored.
        wv.onCancelPermissionPrompt = {
            if (tab.webView === wv && !tab.discarded) {
                if (pendingPromptWebView === wv) {
                    pendingPromptWebView = null
                    pendingPromptId = -1
                    pendingPromptName = ""
                    dismissPermissionPopup()
                }
                LucentDialogs.dismissCurrent()
            }
        }
    }


    // Выбор файлов для <input type=file>: запомнили вкладку, которую просил движок.
    private var pendingFilePickerTab: WebView? = null
    private lateinit var filePickerSingle: ActivityResultLauncher<Array<String>>
    // 0.6 «Эфир»: выбор локальных аудиотреков для плейлиста (SAF, несколько файлов).
    private var radioLocalPicker: ActivityResultLauncher<Array<String>>? = null
    // Подавить вход в PiP, пока открывается наш SAF-пикер локальных треков (иначе onUserLeaveHint уводит радио в PiP).
    private var suppressRadioPipOnce = false
    private lateinit var filePickerMultiple: ActivityResultLauncher<Array<String>>

    // Запрос разрешения от сайта, ожидающий ответа пользователя.
    private var pendingPromptWebView: WebView? = null
    private var pendingPromptId: Int = -1
    private var pendingPromptName: String = ""
    // Момент показа шторки запроса: нажатия Allow в первые ~500 мс игнорируем (защита от случайного тапа).
    private var permissionShownAtMs: Long = 0L
    private lateinit var runtimePermissionLauncher: ActivityResultLauncher<String>

    // Системный запрос микрофона от движка: помним, кому вернуть ответ.
    private var pendingMicrophoneRequestId: Long = -1L
    private lateinit var microphonePermissionLauncher: ActivityResultLauncher<String>

    /** Зовётся из MicrophoneBridge, когда движку нужно системное разрешение на микрофон. */
    fun requestMicrophonePermission(requestId: Long) {
        pendingMicrophoneRequestId = requestId
        microphonePermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
    }

    // Системный запрос камеры от движка.
    private var pendingCameraRequestId: Long = -1L
    private lateinit var cameraPermissionLauncher: ActivityResultLauncher<String>

    /** Зовётся из CameraBridge, когда движку нужно системное разрешение на камеру. */
    fun requestCameraPermission(requestId: Long) {
        pendingCameraRequestId = requestId
        cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
    }

    // Анимация индикатора у адреса: круг сертификата ↔ пилюля с разрешением.
    private var indicatorAnimator: android.animation.ValueAnimator? = null
    private var permissionPulse: android.animation.ObjectAnimator? = null
    private var permissionPopup: android.widget.PopupWindow? = null
    private var indicatorExpanded = false

    private fun bindTab(tab: TabState, url: String, isFirst: Boolean = false) {
        val webView = tab.webView ?: return
        tabs.add(tab)
        activeIndex = tabs.size - 1
        updateTabVisibilityModel()

        attachTabListeners(tab)
        // PW-138: новая вкладка стала активной; страница ещё не загружена — детект придёт по onLoadFinished.
        notifyPasswordActiveTab(tab, "")

        webView.initialize(resourceDir)
        webView.applyColorScheme()
        webView.applyDesktopMode()
        if (url.isEmpty()) {
            // Новая вкладка без адреса — стартовая страница.
            tab.atStartPage = true
            webView.visibility = View.GONE
            urlEditText.setText("", TextView.BufferType.EDITABLE)
            binding.progressBar.finishLoading()
            if (tab === tabs.getOrNull(activeIndex)) {
                showStartPage(tab)
                urlEditText.clearFocus()
            }
            return
        }
        webView.postDelayed({
            android.util.Log.i("LadybirdTab", "отложенный doNavigate")
            if (tab.webView !== webView || tab.discarded)
                return@postDelayed
            if (isFirst) {
                urlEditText.setText(url, TextView.BufferType.EDITABLE)
                urlEditText.clearFocus()
            }
            doNavigate(tab, url)
        }, if (isFirst) 1500 else 600)
    }

    // Экран сохранённых разрешений: список сайтов с возможностью отозвать доступ.
    private fun showSitePermissions(originFilter: String? = null) {
        val webView = tabs.getOrNull(activeIndex)?.webView
        if (webView == null) {
            Toast.makeText(this, getString(R.string.site_permissions_empty), Toast.LENGTH_SHORT).show()
            return
        }

        // origin, имя разрешения, состояние, индекс записи для отзыва.
        val entries = ArrayList<Array<Any>>()
        try {
            val array = JSONArray(webView.sitePermissionsJson())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                if (originFilter != null && item.optString("origin") != originFilter)
                    continue
                entries.add(
                    arrayOf(
                        item.optString("origin"),
                        item.optString("name"),
                        item.optString("decision"),
                        item.optInt("n", -1),
                    )
                )
            }
        } catch (_: Exception) {
        }

        if (entries.isEmpty()) {
            Toast.makeText(this, getString(R.string.site_permissions_empty), Toast.LENGTH_SHORT).show()
            return
        }

        val items = entries.map { entry ->
            LucentDialogs.Item(
                title = entry[0] as String,
                subtitle = sitePermissionLabel(entry[1] as String) + ": " + sitePermissionDecisionLabel(entry[2] as String),
                iconRes = permissionIconFor(entry[1] as String),
            )
        } + LucentDialogs.Item(getString(R.string.site_permissions_revoke_all), iconRes = R.drawable.ic_delete, accent = true)

        LucentDialogs.sheet(this, getString(R.string.menu_site_permissions), items) { index ->
            if (index < entries.size) {
                val entry = entries[index]
                confirmRevoke(webView, entry[0] as String, entry[1] as String, entry[3] as Int)
            } else {
                confirmRevokeAll(webView)
            }
        }
    }

    private fun confirmRevoke(webView: WebView, origin: String, name: String, entryIndex: Int) {
        LucentDialogs.sheet(
            this,
            origin,
            listOf(
                LucentDialogs.Item(sitePermissionLabel(name), iconRes = permissionIconFor(name), enabled = false),
                LucentDialogs.Item(getString(R.string.site_permissions_revoke), iconRes = R.drawable.ic_delete, accent = true),
                LucentDialogs.Item(getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
        ) { index ->
            if (index == 1) {
                webView.revokeSitePermission(entryIndex)
                Toast.makeText(this, getString(R.string.site_permissions_revoked), Toast.LENGTH_SHORT).show()
                refreshPermissionIndicator()
            }
        }
    }

    private fun confirmRevokeAll(webView: WebView) {
        LucentDialogs.sheet(
            this,
            getString(R.string.menu_site_permissions),
            listOf(
                LucentDialogs.Item(getString(R.string.site_permissions_revoke_all), iconRes = R.drawable.ic_delete, accent = true),
                LucentDialogs.Item(getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
        ) { index ->
            if (index == 0) {
                webView.resetSitePermissions()
                Toast.makeText(this, getString(R.string.site_permissions_revoked), Toast.LENGTH_SHORT).show()
                refreshPermissionIndicator()
            }
        }
    }

    private fun sitePermissionLabel(name: String): String = when (name) {
        "geolocation" -> getString(R.string.perm_geolocation)
        "microphone" -> getString(R.string.perm_microphone)
        "camera" -> getString(R.string.perm_camera)
        "notifications" -> getString(R.string.perm_notifications)
        else -> name
    }

    private fun sitePermissionDecisionLabel(decision: String): String = when (decision) {
        "once" -> getString(R.string.perm_decision_once)
        "block" -> getString(R.string.perm_decision_block)
        "embargo" -> getString(R.string.perm_decision_embargo)
        else -> getString(R.string.perm_decision_allow)
    }

    // Запрос разрешения сайта: пилюля вытягивается, из неё снизу-вверх выезжает
    // компактная карточка с вопросом. Ответ уходит в движок, карточка закрывается.
    private fun showPermissionPrompt(webView: WebView, promptId: Int, name: String, origin: String) {
        pendingPromptWebView = webView
        pendingPromptId = promptId
        pendingPromptName = name

        val what = when (name) {
            "geolocation" -> getString(R.string.perm_ask_geolocation)
            "microphone" -> getString(R.string.perm_ask_microphone)
            "camera" -> getString(R.string.perm_ask_camera)
            "notifications" -> getString(R.string.perm_ask_notifications)
            else -> name
        }
        val site = origin.ifEmpty { getString(R.string.app_name) }

        // Пилюля показывает, что именно просят, и пульсирует, пока ответа нет.
        expandIndicator(permissionIconFor(name))
        startPermissionPulse()

        // Тень не нужна (владелец попросил убрать), вместо неё — обводка.
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.accent)
            }
            setPadding(dp(16), dp(14), dp(16), dp(12))
            elevation = 0f
        }

        // Развёрнутый текст: «Сайт "…" запрашивает разрешение:» и что именно просит.
        card.addView(TextView(this).apply {
            text = getString(R.string.perm_site_asks, site)
            setTextColor(palette.text)
            textSize = 14f
            setPadding(0, 0, 0, dp(4))
        })
        card.addView(TextView(this).apply {
            text = what
            setTextColor(palette.accent)
            textSize = 15f
            setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dp(10))
        })

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.END
        }
        buttons.addView(TextView(this).apply {
            text = getString(R.string.perm_block)
            setTextColor(palette.dim)
            textSize = 14f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                answerPermission(OUTCOME_BLOCK)
            }
        })
        buttons.addView(TextView(this).apply {
            text = getString(R.string.perm_allow)
            setTextColor(palette.accent)
            textSize = 14f
            setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener {
                // Первые ~500 мс после показа шторки нажатие Allow игнорируем: защита от случайного тапа.
                if (android.os.SystemClock.elapsedRealtime() - permissionShownAtMs < 500L)
                    return@setOnClickListener
                dismissPermissionPopup()
                allowPermissionFlow()
            }
        })
        card.addView(buttons)

        permissionPopup?.dismiss()
        val popup = android.widget.PopupWindow(
            card,
            dp(260),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            true,
        )
        popup.isOutsideTouchable = true
        popup.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        popup.setOnDismissListener {
            permissionPopup = null
            permissionPulse?.cancel()
            permissionPulse = null
            // Если ответ ещё не дан — считаем запрос закрытым.
            answerPermission(OUTCOME_DISMISSED)
        }
        permissionPopup = popup
        permissionShownAtMs = android.os.SystemClock.elapsedRealtime()
        // Карточка живёт над панелью: измеряем её и показываем выше пилюли,
        // иначе у нижней панели она уходит под системную навигацию.
        card.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(dp(260), android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED),
        )
        val offsetY = -(binding.indicatorCapsule.height + card.measuredHeight + dp(10))
        popup.showAsDropDown(binding.indicatorCapsule, 0, offsetY)

        // Появление: карточка «выезжает» из пилюли.
        card.translationY = dp(10).toFloat()
        card.alpha = 0f
        card.animate().translationY(0f).alpha(1f).setDuration(180L)
            .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
    }

    private fun dismissPermissionPopup() {
        permissionShownAtMs = 0L
        val popup = permissionPopup
        permissionPopup = null
        popup?.setOnDismissListener(null)
        popup?.dismiss()
        permissionPulse?.cancel()
        permissionPulse = null
    }

    private fun allowPermissionFlow() {
        val androidPermission = when (pendingPromptName) {
            "geolocation" -> android.Manifest.permission.ACCESS_FINE_LOCATION
            "microphone" -> android.Manifest.permission.RECORD_AUDIO
            "camera" -> android.Manifest.permission.CAMERA
            "notifications" ->
                if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.POST_NOTIFICATIONS else null
            else -> null
        }
        if (androidPermission == null ||
            checkSelfPermission(androidPermission) == android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            answerPermission(OUTCOME_ALLOW)
            return
        }
        runtimePermissionLauncher.launch(androidPermission)
    }

    private fun answerPermission(outcome: Int) {
        val webView = pendingPromptWebView
        val promptId = pendingPromptId
        pendingPromptWebView = null
        pendingPromptId = -1
        pendingPromptName = ""
        dismissPermissionPopup()
        if (webView != null && promptId >= 0)
            webView.permissionPromptOutcome(promptId, outcome)
        // Геолокация: движок держит «система запретила», пока мы не сообщим об изменении.
        LocationBridge.notifyAuthorizationChanged()
        // Решение могло измениться: пилюля либо покажет разрешение, либо свернётся.
        binding.indicatorCapsule.post { refreshPermissionIndicator() }
    }

    private fun showAlertDialog(webView: WebView, message: String) {
        LucentDialogs.sheet(
            this,
            null,
            listOf(
                LucentDialogs.Item(title = message, iconRes = R.drawable.ic_info),
                LucentDialogs.Item(title = getString(android.R.string.ok), iconRes = R.drawable.ic_check, accent = true),
            ),
            onDismiss = { webView.alertClosed() },
        ) { webView.alertClosed() }
    }

    private fun showConfirmDialog(webView: WebView, message: String) {
        LucentDialogs.sheet(
            this,
            null,
            listOf(
                LucentDialogs.Item(title = message, iconRes = R.drawable.ic_info),
                LucentDialogs.Item(title = getString(android.R.string.ok), iconRes = R.drawable.ic_check, accent = true),
                LucentDialogs.Item(title = getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
            onDismiss = { webView.confirmClosed(false) },
        ) { index -> webView.confirmClosed(index == 1) }
    }

    private fun showPromptDialog(webView: WebView, message: String, defaultText: String) {
        LucentDialogs.prompt(this, null, message, defaultText) { result ->
            webView.promptClosed(result)
        }
    }

    // Элементы <select>: группы и разделители показываем как неактивные строки,
    // выбранный пункт отдаём движку по его id.
    // <input type=date/time/datetime-local>: системный диалог, значение отдаём строкой
    // в формате, который ждёт движок.
    private fun showDatePicker(webView: WebView, inputType: String, value: String, minimum: String, maximum: String) {
        val now = java.util.Calendar.getInstance()
        val initial = value.ifEmpty { "" }
        when (inputType) {
            "time" -> {
                val hour = initial.substringBefore(":").toIntOrNull() ?: now.get(java.util.Calendar.HOUR_OF_DAY)
                val minute = initial.substringAfter(":", "0").take(2).toIntOrNull() ?: now.get(java.util.Calendar.MINUTE)
                android.app.TimePickerDialog(this, { _, pickedHour, pickedMinute ->
                    webView.datePickerClosed(String.format("%02d:%02d", pickedHour, pickedMinute))
                }, hour, minute, true).apply {
                    setOnCancelListener { webView.datePickerClosed(null) }
                    show()
                }
            }
            "datetime-local" -> {
                val datePart = initial.substringBefore("T")
                showDateStep(webView, datePart, minimum, maximum) { pickedDate ->
                    val timePart = initial.substringAfter("T", "")
                    val hour = timePart.substringBefore(":").toIntOrNull() ?: 0
                    val minute = timePart.substringAfter(":", "0").take(2).toIntOrNull() ?: 0
                    android.app.TimePickerDialog(this, { _, pickedHour, pickedMinute ->
                        webView.datePickerClosed(String.format("%sT%02d:%02d", pickedDate, pickedHour, pickedMinute))
                    }, hour, minute, true).apply {
                        setOnCancelListener { webView.datePickerClosed(null) }
                        show()
                    }
                }
            }
            else -> showDateStep(webView, initial, minimum, maximum) { pickedDate ->
                if (inputType == "month") {
                    webView.datePickerClosed(pickedDate.substringBeforeLast("-"))
                } else {
                    webView.datePickerClosed(pickedDate)
                }
            }
        }
    }

    private fun showDateStep(webView: WebView, initial: String, minimum: String, maximum: String, onPicked: (String) -> Unit) {
        val calendar = java.util.Calendar.getInstance()
        val parsed = parseIsoDate(initial)
        if (parsed != null)
            calendar.time = parsed
        val minDate = parseIsoDate(minimum)?.time ?: 0L
        val maxDate = parseIsoDate(maximum)?.time ?: Long.MAX_VALUE
        val dialog = android.app.DatePickerDialog(
            this,
            { _, year, month, day ->
                onPicked(String.format("%04d-%02d-%02d", year, month + 1, day))
            },
            calendar.get(java.util.Calendar.YEAR),
            calendar.get(java.util.Calendar.MONTH),
            calendar.get(java.util.Calendar.DAY_OF_MONTH),
        )
        dialog.datePicker.minDate = minDate
        if (maxDate != Long.MAX_VALUE)
            dialog.datePicker.maxDate = maxDate
        dialog.setOnCancelListener { webView.datePickerClosed(null) }
        dialog.show()
    }

    private fun parseIsoDate(value: String): java.util.Date? {
        if (value.isEmpty())
            return null
        return try {
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(value.substringBefore("T"))
        } catch (_: Exception) {
            null
        }
    }

    // <input type=color>: свой выбор цвета — палитра быстрых оттенков плюс ползунки R/G/B.
    // Пока крутим ползунки, движок получает предпросмотр; по «Готово» — окончательный цвет.
    // <input type=color>: окно в стиле Lucent — ползунки R/G/B и живой предпросмотр.
    private fun showColorPicker(webView: WebView, currentColor: Int) {
        LucentDialogs.colorPicker(
            this,
            currentColor,
            onPreview = { color -> webView.colorPickerUpdate(color, false) },
            onDismiss = { webView.colorPickerUpdate(null, true) },
            onPick = { color -> webView.colorPickerUpdate(color, true) },
        )
    }

    private fun argb(red: Int, green: Int, blue: Int): Int {
        return (0xFF shl 24) or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)
    }

    private fun showSelectDropdown(webView: WebView, requestId: Long, json: String) {
        val items = ArrayList<LucentDialogs.Item>()
        val ids = ArrayList<Int>()
        try {
            val array = JSONArray(json)
            for (index in 0 until array.length()) {
                val element = array.optJSONObject(index) ?: continue
                when (element.optString("t")) {
                    "g" -> {
                        items.add(LucentDialogs.Item(title = element.optString("l"), enabled = false))
                        ids.add(-1)
                    }
                    "s" -> {
                        items.add(LucentDialogs.Item(title = "\u2014", enabled = false))
                        ids.add(-1)
                    }
                    else -> {
                        items.add(
                            LucentDialogs.Item(
                                title = element.optString("l"),
                                checked = element.optBoolean("s"),
                                enabled = !element.optBoolean("d"),
                            )
                        )
                        ids.add(element.optInt("id", -1))
                    }
                }
            }
        } catch (_: Exception) {
            webView.selectDropdownClosed(requestId, -1)
            return
        }
        if (items.isEmpty()) {
            webView.selectDropdownClosed(requestId, -1)
            return
        }
        LucentDialogs.sheet(
            this,
            null,
            items,
            onDismiss = { webView.selectDropdownClosed(requestId, -1) },
        ) { index -> webView.selectDropdownClosed(requestId, ids.getOrElse(index) { -1 }) }
    }

    private fun openFilePicker(webView: WebView, acceptJson: String, allowMultiple: Boolean) {
        pendingFilePickerTab = webView
        val mimeTypes = mimeTypesFromAccept(acceptJson)
        if (allowMultiple)
            filePickerMultiple.launch(mimeTypes)
        else
            filePickerSingle.launch(mimeTypes)
    }

    // Движок присылает accept-токены как есть: "image/*", "application/pdf", ".pdf".
    private fun mimeTypesFromAccept(acceptJson: String): Array<String> {
        val result = LinkedHashSet<String>()
        try {
            val array = JSONArray(acceptJson)
            for (index in 0 until array.length()) {
                val token = array.optString(index, "").trim()
                if (token.isEmpty())
                    continue
                when {
                    token.startsWith(".") -> {
                        val mime = MimeTypeMap.getSingleton()
                            .getMimeTypeFromExtension(token.drop(1).lowercase())
                        if (mime != null)
                            result.add(mime)
                    }
                    token.contains("/") -> result.add(token)
                    else -> result.add("$token/*")
                }
            }
        } catch (_: Exception) {
        }
        if (result.isEmpty())
            result.add("*/*")
        return result.toTypedArray()
    }

    private fun finishFilePicker(uris: List<Uri>) {
        val webView = pendingFilePickerTab
        pendingFilePickerTab = null
        if (webView == null)
            return

        val names = ArrayList<String>()
        val fds = ArrayList<Int>()
        for (uri in uris) {
            val name = displayName(uri) ?: uri.lastPathSegment ?: "file"
            val descriptor = try {
                contentResolver.openFileDescriptor(uri, "r")
            } catch (error: Exception) {
                android.util.Log.w("LadybirdFilePicker", "не открыть файл $uri: $error")
                null
            } ?: continue
            names.add(name)
            fds.add(descriptor.detachFd())
        }
        webView.filePickerClosed(names.toTypedArray(), fds.toIntArray())
        // Кадр после возврата из пикера просит onResume (forceRepaint), отдельный костыль не нужен.
    }

    private fun displayName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun inflateTabView(): WebView {
        val inflater = LayoutInflater.from(this)
        val inflated = inflater.inflate(R.layout.tab_webview, binding.webViewContainer, false)
        return inflated as WebView
    }

    /** Новая WebView вкладки, уже добавленная в контейнер (поверх стартовой страницы). */
    private fun newTabWebView(): WebView {
        val webView = inflateTabView()
        binding.webViewContainer.addView(webView)
        return webView
    }

    /** 0.6: «Эфир» со стартовой — переключиться на вкладку радио или открыть её в текущем окне. */
    fun openRadioFromStartPage() {
        runOnUiThread {
            try {
                // The radio page is served by RadioAssetServer(8141); RadioActivity starts it normally — start it here too.
                RadioAssetServer.start(this)
                // A radio tab whose Back went to the start page has atStartPage=true and lastCommittedUrl still radio.html:
                // do not switch to it (it would just show the start page again) — open a fresh radio tab instead.
                val idx = tabs.indexOfFirst { it.lastCommittedUrl.startsWith(RADIO_PAGE_URL_PREFIX) && !it.atStartPage }
                if (idx >= 0) {
                    switchToTab(idx)
                } else {
                    val theme = when (ThemeHelper.mode(this)) {
                        ThemeHelper.MODE_VELVET -> "velvet"
                        ThemeHelper.MODE_NEU_PAPER -> "paper"
                        else -> "default"
                    }
                    // openNewTab() does not hide the start-page overlay itself — hide it first so the
                    // radio tab is actually visible when opened from the start-page widget.
                    tabs.getOrNull(activeIndex)?.let { cur -> if (cur.atStartPage) hideStartPage(cur) }
                    openNewTab(RadioAssetServer.url() + "?theme=" + theme)
                }
            } catch (t: Throwable) {
                android.util.Log.w("StartRadio", "open from start: ${t.message}")
            }
        }
    }

    private fun openNewTab(url: String = "", private: Boolean = false) {
        installWarningShown = false
        val webView = newTabWebView()
        for (tab in tabs) {
            tab.webView?.visibility = View.GONE
            // Для движка старую вкладку тоже прячем: иначе Compositor считает видимой её
            // и не отдаёт кадры новой вкладке (белый экран до переключения).
            tab.webView?.setSystemVisibility(false)
        }
        webView.visibility = View.VISIBLE
        // Сначала поднимаем нативный объект вкладки: setSystemVisibility до инициализации
        // обращается к нулевому указателю и валит процесс.
        val newTab = TabState(webView)
        newTab.isPrivate = private
        bindTab(newTab, url)
        if (!newTab.atStartPage) {
            webView.setSystemVisibility(true)
            binding.progressBar.startLoading()
        }
        urlEditText.setText("", TextView.BufferType.EDITABLE)
        updateTabsButton()
        showBottomBar()
        // 0.3.1: открытие вкладки — сохраняем сессию (дебаунс).
        saveSession()
        syncSecureDnsErrorOverlay()
        syncReaderBar()
    }

    /**
     * Вкладка под всплывающее окно: страница уже создана движком (window.open / target=_blank),
     * поэтому адрес не грузим, а привязываем готовую traversable к новому view.
     */
    private fun createPopupTab(activate: Boolean, traversable: Long): String {
        val webView = newTabWebView()
        val tab = TabState(webView)
        tab.isPrivate = tabs.getOrNull(activeIndex)?.isPrivate == true
        tabs.add(tab)
        attachTabListeners(tab)
        webView.initializeForPopup(resourceDir, traversable)
        webView.applyDesktopMode()
        tab.atStartPage = false
        webView.visibility = View.GONE
        if (activate) {
            for (other in tabs) {
                if (other === tab)
                    continue
                other.webView?.visibility = View.GONE
                other.webView?.setSystemVisibility(false)
            }
            activeIndex = tabs.lastIndex
            webView.visibility = View.VISIBLE
            webView.setSystemVisibility(true)
            startPage.visibility = View.GONE
            binding.progressBar.startLoading()
            showBottomBar()
            notifyPasswordActiveTab(tab, "")
        } else {
            webView.setSystemVisibility(false)
        }
        updateTabVisibilityModel()
        updateTabsButton()
        // 0.3.1: всплывающая вкладка тоже часть сессии (если не приватная).
        saveSession()
        syncSecureDnsErrorOverlay()
        return "android-tab-" + tabs.size
    }

    private fun switchToTab(index: Int) {
        if (index !in tabs.indices || index == activeIndex)
            return
        tabs.getOrNull(activeIndex)?.webView?.let { old ->
            old.visibility = View.GONE
            old.setSystemVisibility(false)
        }
        activeIndex = index
        updateTabVisibilityModel()
        // Выгруженная/ленивая вкладка поднимется заново внутри activateTab и загрузит сохранённый адрес.
        activateTab(tabs[index])
        // 0.3.1: переключение меняет active — сохраняем сразу (дебаунс).
        saveSession()
    }

    /**
     * 0.6 (tabs2): «Закрыть все» закрывает ВСЕ вкладки — включая активную (её страница и звук тоже
     * останавливаются, как в Chrome) — и открывает одну новую вкладку со стартовой. Раньше активная
     * переиспользовалась (её страница оставалась в памяти), а при одной вкладке показывался тост
     * «нельзя закрыть последнюю». Приватная активная → новая приватная стартовая.
     */
    private fun closeAllTabs() {
        suppressServiceDeathUntil = System.currentTimeMillis() + 5000
        val wasPrivate = tabs.getOrNull(activeIndex)?.isPrivate == true
        for (tab in tabs.toList()) {
            // P4: «Закрыть все» — все обычные вкладки уходят в «Недавно закрытые».
            recordRecentlyClosed(tab)
            // Флаг до dispose: закрываемые вкладки не должны присылать onClosed/onProcessDied.
            tab.discarded = true
            val web = tab.webView
            if (web != null) {
                if (::passwordBridge.isInitialized)
                    passwordBridge.onTabDisposed(web)
                web.visibility = View.GONE
                binding.webViewContainer.removeView(web)
                web.dispose()
            }
            tab.webView = null
        }
        tabs.clear()
        tabThumbs.clear()
        playingTabs.clear()
        activeIndex = 0
        updateTabVisibilityModel()
        updateTabsButton()
        openNewTab(private = wasPrivate)
        saveSession()
    }

    private fun closeTab(index: Int, openReplacement: Boolean = true) {
        if (index !in tabs.indices)
            return
        installWarningShown = false
        val closing = tabs[index]
        tabThumbs.remove(closing)
        playingTabs.remove(closing)
        // P4: крестик/меню/шит/свайп → обычная вкладка попадает в «Недавно закрытые».
        recordRecentlyClosed(closing)
        // Флаг до dispose: закрывающаяся вкладка не должна присылать onClosed/onProcessDied.
        closing.discarded = true
        val closingView = closing.webView
        if (::passwordBridge.isInitialized)
            passwordBridge.onTabDisposed(closingView)
        closing.webView?.let { web ->
            web.visibility = View.GONE
            binding.webViewContainer.removeView(web)
            web.dispose()
        }
        closing.webView = null
        tabs.removeAt(index)

        if (tabs.isEmpty()) {
            // 0.6 (tabs2, фикс владельца): закрытие последней вкладки НЕ выходит из браузера —
            // как в Chrome, открываем новую вкладку со стартовой. Последняя приватная → новая
            // приватная (режим инкогнито не выходится сам собой); togglePrivateMode зовёт
            // closeTab(..., openReplacement = false) и сам открывает обычную стартовую.
            activeIndex = 0
            if (openReplacement) {
                updateTabVisibilityModel()
                updateTabsButton()
                openNewTab(private = closing.isPrivate)
            } else {
                updateTabVisibilityModel()
                updateTabsButton()
                saveSession()
            }
            return
        }

        if (activeIndex >= tabs.size)
            activeIndex = tabs.size - 1
        else if (index < activeIndex)
            activeIndex -= 1

        updateTabVisibilityModel()
        // Новая активная могла быть выгруженной/ленивой — activateTab поднимет её и загрузит адрес.
        activateTab(tabs[activeIndex])
        saveSession()
    }

    // Новая/возвращённая вкладка иногда показывает пустой кадр до первого «толчка»:
    // просим пересчитать разметку и перерисоваться после того, как view получит размеры.
    private fun scheduleTabRefresh(tabView: WebView) {
        // Движок отдаёт кадр только после «переподключения» отрисовки: мигание видимостью
        // заставляет вкладку запросить новый кадр (без этого новая вкладка показывает белый экран).
        for (delay in longArrayOf(200L, 900L, 1800L)) {
            binding.webViewContainer.postDelayed({
                if (tabView === tabs.getOrNull(activeIndex)?.webView) {
                    // Снимаем и возвращаем видимость именно у движка — это то же действие,
                    // которое делает ручное переключение вкладок и после которого кадр появляется.
                    tabView.setSystemVisibility(false)
                    tabView.postDelayed({
                        if (tabView === tabs.getOrNull(activeIndex)?.webView) {
                            tabView.setSystemVisibility(true)
                            tabView.nudgeViewport()
                        }
                    }, 120L)
                }
            }, delay)
        }
    }

    private fun updateTabsButton() {
        applyPrivateScreenSecurity()
        // Индикатор приватной вкладки: на кнопке вкладок — человек в шляпе и плаще.
        val privateTab = tabs.getOrNull(activeIndex)?.isPrivate == true
        binding.tabsIcon.setImageResource(if (privateTab) R.drawable.ic_incognito else R.drawable.ic_tabs)
        binding.tabsIcon.imageTintList = android.content.res.ColorStateList.valueOf(if (privateTab) palette.accent else palette.text)
        binding.tabCount.text = tabs.size.toString()
    }

    // 0.2.6: приватная вкладка — FLAG_SECURE: скриншоты/запись экрана и превью в «недавних» не показывают страницу.
    private var privateScreenSecure = false

    private fun applyPrivateScreenSecurity() {
        val shouldSecure = tabs.getOrNull(activeIndex)?.isPrivate == true
        if (shouldSecure == privateScreenSecure)
            return
        privateScreenSecure = shouldSecure
        if (shouldSecure)
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    /**
     * B9b: цель строки в шторке вкладок. Одна и та же таблица используется для выбора строки
     * и для долгого нажатия — индекс строки на экране не путается с индексом вкладки в tabs.
     */
    private sealed class TabSheetTarget {
        data class Tab(val index: Int) : TabSheetTarget()
        object NewTab : TabSheetTarget()
        object NewGroup : TabSheetTarget()
        object CloseAll : TabSheetTarget()
    }

    /** B9b: раскладка вкладок по секциям (закреплённые → группы → остальные); чистая логика в TabGroups. */
    private fun tabRows(): List<TabGroups.Row> =
        TabGroups.arrange(tabs.mapIndexed { index, tab -> TabGroups.Tab(index, tab.group, tab.isPinned, tab.isPrivate) })

    /**
     * B9b: физически приводит tabs к каноническому порядку показа (закреплённые → группы → остальные).
     * После любой операции с закреплением/группами порядок строк в шторке совпадает с порядком tabs,
     * поэтому «влево/вправо» и индексы активной вкладки остаются согласованными.
     * [activeTab] — вкладка, которая должна остаться активной после перестановки (по умолчанию
     * текущая активная, взятая по ссылке ДО перестановки); индекс пересчитывается по ссылке.
     */
    private fun canonicalizeTabs(activeTab: TabState? = tabs.getOrNull(activeIndex)) {
        if (tabs.size <= 1)
            return
        val reordered = tabRows().map { tabs[it.index] }
        if (reordered.indices.all { reordered[it] === tabs[it] })
            return
        tabs.clear()
        tabs.addAll(reordered)
        activeIndex = activeTab?.let { tabs.indexOf(it) }?.takeIf { it >= 0 } ?: 0
    }

    // ==================================================================
    // 0.5.10: свитчер вкладок «как в Chrome» (TabSwitcherView + обвязка LBA).
    // Модель (tabs/activeIndex/group/isPinned), TabGroups/TabSearch/SessionStore — уже были
    // в vc68; здесь — порт UI-слоя и LBA-методов из APK 0.5.10 (строки 5567–6862).
    // ==================================================================

    private fun openTabSwitcher() {
        val switcher = tabSwitcher ?: return
        if (switcher.isOpenNow || tabSwitcherShown) return
        tabSwitcherShown = true
        if (trayPaletteOpen) closeTrayPalette()
        val tab = tabs.getOrNull(activeIndex)
        var shown = false
        val showNow = {
            if (!shown) {
                shown = true
                showTabSwitcherNow()
            }
        }
        if (tab != null && tab.webView != null && !tab.atStartPage) {
            // 0.5.10: сначала просим свежий кадр активной вкладки (PixelCopy с SurfaceView
            // композитора), затем показываем свитчер; не дольше ~180 мс, если кадр не успел.
            captureTabThumbnail(tab) { ok ->
                if (ok) refreshTabSwitcher()
                showNow()
            }
            binding.root.postDelayed({ showNow() }, 180L)
            return
        }
        binding.root.post { showNow() }
    }

    private fun showTabSwitcherNow() {
        val switcher = tabSwitcher ?: return
        if (!::binding.isInitialized || isFinishing || isDestroyed) return
        switcher.show()
        syncTrayHandleVisibility()
        switcher.animate().cancel()
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {
            switcher.alpha = 1f
            switcher.translationY = 0f
        } else {
            val dy = resources.displayMetrics.density * 20f
            switcher.alpha = 0f
            switcher.translationY = dy
            switcher.animate().alpha(1f).translationY(0f).setDuration(200L)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        }
        android.util.Log.i("LadybirdTabs", "switcher open: tabs=${tabs.size} active=$activeIndex")
        // 0.6 (tabs2): сразу спрашиваем вкладки о звуке и продолжаем опрос, пока свитчер открыт.
        mediaProbeHandler.removeCallbacks(mediaProbeRunnable)
        probePlayingTabs()
        mediaProbeHandler.postDelayed(mediaProbeRunnable, MEDIA_PROBE_INTERVAL_MS)
    }

    private fun closeTabSwitcher(immediate: Boolean = false) {
        val switcher = tabSwitcher ?: return
        tabSwitcherShown = false
        mediaProbeHandler.removeCallbacks(mediaProbeRunnable)
        if (!switcher.isOpenNow) {
            switcher.visibility = View.GONE
            return
        }
        switcher.closeKeyboard()
        if (immediate || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
            switcher.animate().cancel()
            switcher.alpha = 1f
            switcher.translationY = 0f
            switcher.hide()
            syncTrayHandleVisibility()
            android.util.Log.i("LadybirdTabs", "switcher close (immediate)")
            return
        }
        switcher.animate().cancel()
        switcher.animate().alpha(0f).translationY(resources.displayMetrics.density * 22f)
            .setDuration(180L).setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction {
                switcher.alpha = 1f
                switcher.translationY = 0f
                switcher.hide()
                syncTrayHandleVisibility()
            }.start()
        android.util.Log.i("LadybirdTabs", "switcher close")
    }

    private fun refreshTabSwitcher() {
        val switcher = tabSwitcher ?: return
        if (switcher.isOpenNow) switcher.refresh()
    }

    /**
     * 0.6 (tabs2): «на какой вкладке играет звук». Спрашиваем каждый живой WebView, есть ли у него
     * <audio>/<video> в состоянии «играет» (не paused, не ended, readyState>=2). Один путь и для
     * обычных сайтов/видео, и для «Эфира» (radio.html — обычный <audio id="a">).
     * Опрос идёт раз в MEDIA_PROBE_INTERVAL_MS, пока открыт свитчер (и сразу при открытии),
     * поэтому старт/пауза/стоп/закрытие вкладки отражаются на индикаторе с задержкой ≤ ~1.2 с.
     */
    private fun probePlayingTabs() {
        if (mediaProbeRunning) return
        val live = tabs.filter { it.webView != null && !it.discarded && !it.atStartPage }
        if (live.isEmpty()) {
            if (playingTabs.isNotEmpty()) {
                playingTabs.clear()
                refreshTabSwitcher()
            }
            return
        }
        mediaProbeRunning = true
        val generation = ++mediaProbeGeneration
        val results = HashMap<TabState, Boolean>()
        var pending = live.size
        fun complete() {
            if (generation != mediaProbeGeneration) return
            mediaProbeRunning = false
            var changed = playingTabs.any { old -> live.none { it === old } || results[old] != true }
            if (!changed) {
                for ((tab, playing) in results) {
                    if (playing && tab !in playingTabs) {
                        changed = true
                        break
                    }
                }
            }
            if (!changed) return
            playingTabs.retainAll(live)
            for ((tab, playing) in results) {
                if (playing) playingTabs.add(tab) else playingTabs.remove(tab)
            }
            android.util.Log.i("LadybirdTabs", "media probe: playing=${playingTabs.map { tabTitle(it) }}")
            refreshTabSwitcher()
        }
        for (tab in live) {
            val web = tab.webView
            if (web == null) {
                pending -= 1
                if (pending == 0) complete()
                continue
            }
            try {
                web.evaluateJavascript(MEDIA_PROBE_JS, MEDIA_PROBE_TIMEOUT_MS) { r ->
                    runOnUiThread {
                        if (generation == mediaProbeGeneration) {
                            val v = r.value.trim().trim('"')
                            results[tab] = r.ok && (v == "1" || v == "true")
                            pending -= 1
                            if (pending <= 0) complete()
                        }
                    }
                }
            } catch (_: Throwable) {
                pending -= 1
                if (pending == 0) complete()
            }
        }
        // Страховка: колбэк не пришёл (native busy/умер) — не залипаем в «running».
        mediaProbeHandler.postDelayed({
            if (generation == mediaProbeGeneration && mediaProbeRunning) {
                mediaProbeRunning = false
                for ((tab, playing) in results) {
                    if (playing) playingTabs.add(tab) else playingTabs.remove(tab)
                }
                refreshTabSwitcher()
            }
        }, MEDIA_PROBE_TIMEOUT_MS + 350L)
    }

    private fun buildTabSwitcherModel(): TabSwitcherView.Model {
        val meta = BrowserPrefs.tabGroupMeta(this)
        val groupNames = TabGroups.groupNames(tabs.mapIndexed { i, t -> TabGroups.Tab(i, t.group, t.isPinned, t.isPrivate) })
        val colors = TabSwitcherView.GROUP_COLORS
        var metaChanged = false
        var k = 0
        for (name in groupNames) {
            k++
            if (!meta.containsKey(name)) {
                meta[name] = BrowserPrefs.TabGroupMeta(k % colors.size, false)
                metaChanged = true
            }
        }
        if (metaChanged) BrowserPrefs.setTabGroupMeta(this, meta)
        val rows = tabRows()
        fun item(index: Int): TabSwitcherView.TabItem? {
            val tab = tabs.getOrNull(index) ?: return null
            val url = tab.lastCommittedUrl
            val group = if (tab.isPrivate) null else TabGroups.cleanName(tab.group)
            val favicon = if (tab.isPrivate) null else faviconFor(url)
            return TabSwitcherView.TabItem(
                index = index,
                title = tabTitle(tab),
                url = url,
                host = recentHostOf(url),
                isPrivate = tab.isPrivate,
                isPinned = tab.isPinned,
                group = group,
                groupColor = if (group != null) (meta[group]?.color ?: -1) else -1,
                active = index == activeIndex,
                favicon = favicon,
                thumb = tabThumbs[tab],
                playing = tab in playingTabs,
            )
        }
        val regular = ArrayList<TabSwitcherView.TabItem>()
        val privateTabs = ArrayList<TabSwitcherView.TabItem>()
        val pinned = ArrayList<TabSwitcherView.TabItem>()
        val ungrouped = ArrayList<TabSwitcherView.TabItem>()
        val byIndex = HashMap<Int, TabSwitcherView.TabItem>()
        for (row in rows) {
            val it = item(row.index) ?: continue
            byIndex[row.index] = it
            if (it.isPrivate) {
                privateTabs.add(it)
            } else {
                regular.add(it)
                when (row.kind) {
                    TabGroups.Kind.PINNED -> pinned.add(it)
                    TabGroups.Kind.UNGROUPED -> ungrouped.add(it)
                    TabGroups.Kind.GROUP -> {}
                }
            }
        }
        val groups = ArrayList<TabSwitcherView.GroupItem>()
        for (name in groupNames) {
            val groupTabs = ArrayList<TabSwitcherView.TabItem>()
            for (row in rows) {
                if (row.kind == TabGroups.Kind.GROUP && row.group == name) {
                    byIndex[row.index]?.let { groupTabs.add(it) }
                }
            }
            if (groupTabs.isNotEmpty()) {
                val gm = meta[name]
                groups.add(TabSwitcherView.GroupItem(name, gm?.color ?: 0, gm?.collapsed == true, groupTabs))
            }
        }
        return TabSwitcherView.Model(regular, privateTabs, groups, ungrouped, pinned, recentlyClosedStore.all().size)
    }

    /**
     * 0.5.10: снимок активной вкладки для превью. Источник — SurfaceView композитора (zero-copy
     * презентация); PixelCopy даёт кадр, scaleThumb ужимает до 480×288 и отсеивает пустые кадры.
     */
    private fun captureTabThumbnail(tab: TabState, done: (Boolean) -> Unit) {
        if (tab.webView == null || tab.atStartPage) {
            done(false)
            return
        }
        val surface = presentSurfaceView
        if (surface == null || surface.width <= 0 || surface.height <= 0 || !surface.isAttachedToWindow) {
            done(false)
            return
        }
        try {
            val bitmap = android.graphics.Bitmap.createBitmap(surface.width, surface.height, android.graphics.Bitmap.Config.ARGB_8888)
            try {
                android.view.PixelCopy.request(
                    surface,
                    bitmap,
                    android.view.PixelCopy.OnPixelCopyFinishedListener { result ->
                        var ok = false
                        if (result == android.view.PixelCopy.SUCCESS) {
                            try {
                                val scaled = scaleThumb(bitmap)
                                if (scaled != null) {
                                    if (tabThumbs.size > 12) {
                                        tabThumbs.keys.firstOrNull()?.let { tabThumbs.remove(it) }
                                    }
                                    tabThumbs[tab] = scaled
                                    ok = true
                                }
                            } catch (_: Throwable) {
                            }
                        }
                        try {
                            bitmap.recycle()
                        } catch (_: Throwable) {
                        }
                        done(ok)
                    },
                    android.os.Handler(android.os.Looper.getMainLooper()),
                )
            } catch (_: Throwable) {
                try {
                    bitmap.recycle()
                } catch (_: Throwable) {
                }
                done(false)
            }
        } catch (_: Throwable) {
            done(false)
        }
    }

    /** 0.5.10: 480×288 (0.6 высоты), отбрасывает однотонные/пустые кадры (выборка 5×5). */
    private fun scaleThumb(src: android.graphics.Bitmap): android.graphics.Bitmap? {
        try {
            val w = src.width
            val h = src.height
            if (w <= 0 || h <= 0) return null
            val samples = ArrayList<Int>()
            for (i in 0 until 5) {
                for (j in 0 until 5) {
                    samples.add(src.getPixel((w - 1) * i / 4, (h - 1) * j / 4))
                }
            }
            val distinct = samples.distinct().size
            val lums = samples.map { TabSwitcherView.luminance(it) }
            val mean = lums.sum() / lums.size
            var sq = 0.0
            for (l in lums) {
                val d = l - mean
                sq += (d * d).toDouble()
            }
            val std = Math.sqrt(sq / lums.size).toFloat()
            if (distinct < 5 && std < 0.04f) return null
            val scaled = android.graphics.Bitmap.createScaledBitmap(src, 480, maxOf(h * 480 / w, 1), true)
            val cropped = android.graphics.Bitmap.createBitmap(scaled, 0, 0, 480, minOf((480 * 0.6f).toInt(), scaled.height))
            scaled.recycle()
            return cropped
        } catch (_: Throwable) {
            return null
        }
    }

    private fun showSwitcherOverflowMenu() {
        if (tabSwitcher?.isOpenNow != true) return
        val items = ArrayList<LucentDialogs.Item>()
        val actions = ArrayList<() -> Unit>()
        items.add(LucentDialogs.Item(getString(R.string.tabs_close_all), iconRes = R.drawable.ic_close))
        actions.add { confirmCloseAllTabs() }
        val recent = recentlyClosedStore.all().size
        if (recent > 0) {
            items.add(LucentDialogs.Item(getString(R.string.menu_recently_closed), subtitle = recent.toString(), iconRes = R.drawable.ic_history))
            actions.add {
                closeTabSwitcher(true)
                showRecentlyClosedDialog()
            }
        }
        items.add(LucentDialogs.Item(getString(R.string.tabs_new_group), iconRes = R.drawable.ic_layers, accent = true))
        actions.add { promptNewGroup(activeIndex) }
        LucentDialogs.sheet(this, getString(R.string.tabs_title), items) { pick ->
            actions.getOrNull(pick)?.invoke()
        }
    }

    private fun showSwitcherTabActions(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        val items = ArrayList<LucentDialogs.Item>()
        val actions = ArrayList<() -> Unit>()
        fun addAction(label: String, icon: Int, action: () -> Unit) {
            items.add(LucentDialogs.Item(label, iconRes = icon))
            actions.add(action)
        }
        if (!tab.isPrivate) {
            addAction(getString(if (tab.isPinned) R.string.tabs_unpin else R.string.tabs_pin), R.drawable.ic_pin) {
                setTabPinned(index, !tab.isPinned)
                refreshTabSwitcher()
            }
            addAction(getString(R.string.tabs_move_to_group), R.drawable.ic_layers) { showGroupPicker(index) }
            val group = TabGroups.cleanName(tab.group)
            if (group != null) {
                addAction(getString(R.string.tabs_remove_from_group), R.drawable.ic_close) {
                    assignTabGroup(index, null)
                    refreshTabSwitcher()
                }
            }
        }
        val rows = tabRows()
        val pos = rows.indexOfFirst { it.index == index }
        val left = if (pos > 0 && TabGroups.sameSection(rows[pos - 1], rows[pos])) rows[pos - 1].index else null
        val right = if (pos in 0 until rows.lastIndex && TabGroups.sameSection(rows[pos + 1], rows[pos])) rows[pos + 1].index else null
        if (left != null) {
            addAction(getString(R.string.tabs_move_left), R.drawable.ic_arrow_back) {
                moveTab(index, left)
                refreshTabSwitcher()
            }
        }
        if (right != null) {
            addAction(getString(R.string.tabs_move_right), R.drawable.ic_arrow_forward) {
                moveTab(index, right)
                refreshTabSwitcher()
            }
        }
        addAction(getString(R.string.tabs_close), R.drawable.ic_close) {
            closeTab(index)
            if (!isFinishing) refreshTabSwitcher()
        }
        LucentDialogs.sheet(this, tabTitle(tab), items) { pick -> actions.getOrNull(pick)?.invoke() }
    }

    private fun showSwitcherGroupMenu(name: String) {
        val meta = BrowserPrefs.tabGroupMeta(this)[name]
        val collapsed = meta?.collapsed == true
        val items = ArrayList<LucentDialogs.Item>()
        val actions = ArrayList<() -> Unit>()
        items.add(LucentDialogs.Item(getString(R.string.tabs_rename_group), iconRes = R.drawable.ic_edit))
        actions.add { promptRenameGroup(name) }
        items.add(LucentDialogs.Item(getString(R.string.tabs_group_change_color), iconRes = R.drawable.ic_palette))
        actions.add { showGroupColorPicker(name) }
        items.add(LucentDialogs.Item(getString(if (collapsed) R.string.tabs_group_expand else R.string.tabs_group_collapse), iconRes = R.drawable.ic_arrow_down))
        actions.add {
            toggleGroupCollapsed(name)
            refreshTabSwitcher()
        }
        items.add(LucentDialogs.Item(getString(R.string.tabs_group_ungroup), iconRes = R.drawable.ic_layers))
        actions.add {
            ungroupGroup(name)
            refreshTabSwitcher()
        }
        items.add(LucentDialogs.Item(getString(R.string.tabs_delete_group), iconRes = R.drawable.ic_delete))
        actions.add { confirmDeleteGroupWithTabs(name) }
        LucentDialogs.sheet(this, name, items) { pick -> actions.getOrNull(pick)?.invoke() }
    }

    private fun toggleGroupCollapsed(name: String) {
        val meta = BrowserPrefs.tabGroupMeta(this)
        val current = meta[name] ?: BrowserPrefs.TabGroupMeta(defaultGroupColor(name), false)
        meta[name] = current.copy(collapsed = !current.collapsed)
        BrowserPrefs.setTabGroupMeta(this, meta)
    }

    private fun defaultGroupColor(name: String): Int {
        BrowserPrefs.tabGroupMeta(this)[name]?.let { return it.color }
        val idx = TabGroups.groupNames(tabs.mapIndexed { i, t -> TabGroups.Tab(i, t.group, t.isPinned, t.isPrivate) }).indexOf(name)
        return maxOf(idx, 0) % TabSwitcherView.GROUP_COLORS.size
    }

    private fun nextGroupColor(): Int {
        val meta = BrowserPrefs.tabGroupMeta(this)
        val names = TabGroups.groupNames(tabs.mapIndexed { i, t -> TabGroups.Tab(i, t.group, t.isPinned, t.isPrivate) })
        val used = names.mapNotNull { meta[it]?.color }.toSet()
        for (i in TabSwitcherView.GROUP_COLORS.indices) {
            if (i !in used) return i
        }
        return names.size % TabSwitcherView.GROUP_COLORS.size
    }

    private val tabGroupColorNameRes = intArrayOf(
        R.string.tabs_color_blue, R.string.tabs_color_red, R.string.tabs_color_green, R.string.tabs_color_pink,
        R.string.tabs_color_purple, R.string.tabs_color_teal, R.string.tabs_color_orange, R.string.tabs_color_gray,
    )

    private fun showGroupColorPicker(name: String) {
        val current = BrowserPrefs.tabGroupMeta(this)[name]?.color ?: defaultGroupColor(name)
        val items = tabGroupColorNameRes.mapIndexed { i, res ->
            LucentDialogs.Item(getString(res), checked = i == current, accent = i == current)
        }
        LucentDialogs.sheet(this, getString(R.string.tabs_group_change_color_title), items) { pick ->
            if (pick !in tabGroupColorNameRes.indices) return@sheet
            val meta = BrowserPrefs.tabGroupMeta(this)
            val cur = meta[name] ?: BrowserPrefs.TabGroupMeta(pick, false)
            meta[name] = cur.copy(color = pick)
            BrowserPrefs.setTabGroupMeta(this, meta)
            refreshTabSwitcher()
        }
    }

    private fun showColorPickerForNewGroup(index: Int, name: String) {
        val next = nextGroupColor()
        val items = tabGroupColorNameRes.mapIndexed { i, res ->
            LucentDialogs.Item(getString(res), checked = i == next, accent = i == next)
        }
        LucentDialogs.sheet(this, getString(R.string.tabs_group_change_color_title), items) { pick ->
            if (pick !in tabGroupColorNameRes.indices) return@sheet
            val meta = BrowserPrefs.tabGroupMeta(this)
            if (!meta.containsKey(name)) {
                meta[name] = BrowserPrefs.TabGroupMeta(pick, false)
                BrowserPrefs.setTabGroupMeta(this, meta)
            }
            assignTabGroup(index, name)
            refreshTabSwitcher()
        }
    }

    private fun ungroupGroup(name: String) {
        for (tab in tabs) {
            if (!tab.isPrivate && TabGroups.cleanName(tab.group) == name)
                tab.group = null
        }
        canonicalizeTabs()
        updateTabsButton()
        saveSession()
        val meta = BrowserPrefs.tabGroupMeta(this)
        meta.remove(name)
        BrowserPrefs.setTabGroupMeta(this, meta)
    }

    /** 0.5.10: «Удалить группу» в меню группы — группа и все её вкладки закрываются (с подтверждением). */
    private fun confirmDeleteGroupWithTabs(name: String) {
        LucentDialogs.confirm(
            this,
            getString(R.string.tabs_group_delete_title2, name),
            getString(R.string.tabs_group_delete_body2),
            getString(R.string.tabs_group_delete_confirm2),
        ) {
            val meta = BrowserPrefs.tabGroupMeta(this)
            meta.remove(name)
            BrowserPrefs.setTabGroupMeta(this, meta)
            val victims = tabs.filter { !it.isPrivate && TabGroups.cleanName(it.group) == name }
            for (tab in victims) {
                val i = tabs.indexOf(tab)
                if (i >= 0) closeTab(i)
            }
            if (!isFinishing) refreshTabSwitcher()
        }
    }

    /** 0.5.10: «Закрыть все вкладки» — подтверждение с плюралами (tabs_close_all_confirm_message). */
    private fun confirmCloseAllTabs() {
        if (tabs.size <= 1) {
            closeAllTabs()
            return
        }
        val count = tabs.size
        LucentDialogs.confirm(
            this,
            getString(R.string.tabs_close_all_confirm_title),
            resources.getQuantityString(R.plurals.tabs_close_all_confirm_message, count, count),
            getString(R.string.tabs_close_all_confirm_ok),
        ) {
            closeAllTabs()
            if (!isFinishing) refreshTabSwitcher()
        }
    }

    /** 0.5.10: кнопка вкладок открывает полноэкранный свитчер (превью/сегменты/группы/поиск). */
    private fun showTabsDialog() {
        openTabSwitcher()
    }

    /**
     * B9b: меню вкладки (долгое нажатие в шторке). Обычным вкладкам добавляются закрепление и
     * группы; приватные — только перестановка и закрытие, как раньше («private stays private»).
     * Пункты и действия лежат в параллельных списках — срабатывание не зависит от текста строки.
     */
    private fun showTabActions(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        val items = mutableListOf<LucentDialogs.Item>()
        val actions = mutableListOf<() -> Unit>()
        fun add(item: LucentDialogs.Item, action: () -> Unit) {
            items += item
            actions += action
        }
        if (!tab.isPrivate) {
            if (tab.isPinned) {
                add(LucentDialogs.Item(getString(R.string.tabs_unpin), iconRes = R.drawable.ic_pin)) { setTabPinned(index, false) }
            } else {
                add(LucentDialogs.Item(getString(R.string.tabs_pin), iconRes = R.drawable.ic_pin)) { setTabPinned(index, true) }
            }
            val group = TabGroups.cleanName(tab.group)
            if (group == null) {
                add(LucentDialogs.Item(getString(R.string.tabs_move_to_group), iconRes = R.drawable.ic_layers)) { showGroupPicker(index) }
            } else {
                add(LucentDialogs.Item(getString(R.string.tabs_rename_group), subtitle = group, iconRes = R.drawable.ic_layers)) { promptRenameGroup(group) }
                add(LucentDialogs.Item(getString(R.string.tabs_move_to_group), iconRes = R.drawable.ic_layers)) { showGroupPicker(index) }
                add(LucentDialogs.Item(getString(R.string.tabs_remove_from_group), iconRes = R.drawable.ic_close)) { assignTabGroup(index, null) }
                add(LucentDialogs.Item(getString(R.string.tabs_delete_group), subtitle = group, iconRes = R.drawable.ic_delete)) { confirmDeleteGroup(group) }
            }
        }
        // «Влево/вправо» — только внутри своей секции: закреплённые, группы и остальные не смешиваются.
        val rows = tabRows()
        val position = rows.indexOfFirst { it.index == index }
        val left = if (position > 0 && TabGroups.sameSection(rows[position - 1], rows[position])) rows[position - 1].index else null
        val right = if (position >= 0 && position < rows.lastIndex && TabGroups.sameSection(rows[position + 1], rows[position])) rows[position + 1].index else null
        if (left != null)
            add(LucentDialogs.Item(getString(R.string.tabs_move_left), iconRes = R.drawable.ic_arrow_back)) { moveTab(index, left) }
        if (right != null)
            add(LucentDialogs.Item(getString(R.string.tabs_move_right), iconRes = R.drawable.ic_arrow_forward)) { moveTab(index, right) }
        if (tabs.size > 1)
            add(LucentDialogs.Item(getString(R.string.tabs_close), iconRes = R.drawable.ic_close)) { closeTab(index) }
        if (items.isEmpty()) {
            Toast.makeText(this, getString(R.string.tabs_cannot_close_last), Toast.LENGTH_SHORT).show()
            return
        }
        LucentDialogs.sheet(this, tabTitle(tab), items) { pick ->
            actions.getOrNull(pick)?.invoke()
        }
    }

    /** B9b: закрепить/открепить обычную вкладку. Закреплённая встаёт в конец блока «Закреплённые». */
    private fun setTabPinned(index: Int, pinned: Boolean) {
        val tab = tabs.getOrNull(index) ?: return
        if (tab.isPrivate || tab.isPinned == pinned)
            return
        tab.isPinned = pinned
        canonicalizeTabs()
        updateTabVisibilityModel()
        updateTabsButton()
        saveSession()
        refreshTabSwitcher()
    }

    /** B9b: назначить вкладке группу (null — убрать из группы). Имя чистится [TabGroups.cleanName]. */
    private fun assignTabGroup(index: Int, name: String?) {
        val tab = tabs.getOrNull(index) ?: return
        if (tab.isPrivate)
            return
        val cleaned = TabGroups.cleanName(name)
        if (tab.group == cleaned)
            return
        tab.group = cleaned
        canonicalizeTabs()
        updateTabsButton()
        saveSession()
        refreshTabSwitcher()
    }

    /** B9b: выбор существующей группы или создание новой для вкладки. */
    private fun showGroupPicker(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        if (tab.isPrivate)
            return
        val groups = TabGroups.groupNames(tabs.mapIndexed { i, t -> TabGroups.Tab(i, t.group, t.isPinned, t.isPrivate) })
        val current = TabGroups.cleanName(tab.group)
        if (groups.isEmpty() && current == null) {
            // Групп ещё нет — сразу спрашиваем имя новой, лишний шаг ни к чему.
            promptNewGroup(index)
            return
        }
        val items = mutableListOf<LucentDialogs.Item>()
        val actions = mutableListOf<() -> Unit>()
        for (group in groups) {
            val count = tabs.count { !it.isPrivate && TabGroups.cleanName(it.group) == group }
            items += LucentDialogs.Item(
                group,
                subtitle = getString(R.string.tabs_group_count, count),
                iconRes = R.drawable.ic_layers,
                checked = group == current,
                accent = group == current,
            )
            actions += { assignTabGroup(index, group) }
        }
        items += LucentDialogs.Item(getString(R.string.tabs_new_group), iconRes = R.drawable.ic_plus, accent = true)
        actions += { promptNewGroup(index) }
        if (current != null) {
            items += LucentDialogs.Item(getString(R.string.tabs_remove_from_group), iconRes = R.drawable.ic_close)
            actions += { assignTabGroup(index, null) }
        }
        LucentDialogs.sheet(this, getString(R.string.tabs_move_to_group), items) { pick ->
            actions.getOrNull(pick)?.invoke()
        }
    }

    /**
     * B9b: спросить имя новой группы и поместить в неё вкладку [index].
     * Если такое имя уже есть — вкладка просто переезжает в существующую группу (слияние).
     */
    private fun promptNewGroup(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        if (tab.isPrivate) {
            // Приватная вкладка остаётся приватной: в группы не попадает.
            Toast.makeText(this, getString(R.string.tabs_group_private), Toast.LENGTH_SHORT).show()
            return
        }
        LucentDialogs.inputSheet(
            this,
            getString(R.string.tabs_new_group_title),
            getString(R.string.tabs_group_name_hint),
            "",
            getString(R.string.tabs_group_save),
        ) { result ->
            if (result == null)
                return@inputSheet
            val name = TabGroups.cleanName(result)
            if (name == null) {
                Toast.makeText(this, getString(R.string.tabs_group_name_empty), Toast.LENGTH_SHORT).show()
                return@inputSheet
            }
            // 0.5.10: имя уже существует — вкладка переезжает в существующую группу (слияние);
            // затем спрашиваем цвет (для новой группы — первый свободный из палитры).
            if (tabs.any { !it.isPrivate && TabGroups.cleanName(it.group) == name }) {
                assignTabGroup(index, name)
                refreshTabSwitcher()
            }
            showColorPickerForNewGroup(index, name)
        }
    }

    /** B9b: пункт «Новая группа…» внизу шторки — создаёт группу для активной вкладки. */
    private fun promptNewGroupForActiveTab() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        if (tab.isPrivate) {
            // Приватная вкладка остаётся приватной: в группы не попадает.
            Toast.makeText(this, getString(R.string.tabs_group_private), Toast.LENGTH_SHORT).show()
            return
        }
        promptNewGroup(activeIndex)
    }

    /**
     * B9b: переименовать группу [oldName] во всех её вкладках. Совпадение с именем другой
     * группы — это слияние: вкладки обеих оказываются в одной секции.
     */
    private fun promptRenameGroup(oldName: String) {
        LucentDialogs.inputSheet(
            this,
            getString(R.string.tabs_rename_group_title),
            getString(R.string.tabs_group_name_hint),
            oldName,
            getString(R.string.tabs_group_save),
        ) { result ->
            if (result == null)
                return@inputSheet
            val name = TabGroups.cleanName(result)
            if (name == null) {
                Toast.makeText(this, getString(R.string.tabs_group_name_empty), Toast.LENGTH_SHORT).show()
                return@inputSheet
            }
            if (name == oldName)
                return@inputSheet
            for (tab in tabs) {
                if (!tab.isPrivate && TabGroups.cleanName(tab.group) == oldName)
                    tab.group = name
            }
            canonicalizeTabs()
            updateTabsButton()
            saveSession()
            // 0.5.10: цвет/свёрнутость группы переезжают на новое имя (если оно свободно).
            val meta = BrowserPrefs.tabGroupMeta(this)
            val moved = meta.remove(oldName)
            if (moved != null && !meta.containsKey(name)) meta[name] = moved
            BrowserPrefs.setTabGroupMeta(this, meta)
            refreshTabSwitcher()
        }
    }

    /** B9b: удалить группу — вкладки остаются открытыми и возвращаются в «Остальные вкладки». */
    private fun confirmDeleteGroup(name: String) {
        LucentDialogs.confirm(
            this,
            getString(R.string.tabs_delete_group_title, name),
            getString(R.string.tabs_delete_group_body),
            getString(R.string.tabs_delete_group_confirm),
        ) {
            for (tab in tabs) {
                if (!tab.isPrivate && TabGroups.cleanName(tab.group) == name)
                    tab.group = null
            }
            canonicalizeTabs()
            updateTabsButton()
            saveSession()
            val meta = BrowserPrefs.tabGroupMeta(this)
            meta.remove(name)
            BrowserPrefs.setTabGroupMeta(this, meta)
            refreshTabSwitcher()
        }
    }

    private fun moveTab(from: Int, to: Int) {
        if (from !in tabs.indices || to !in tabs.indices || from == to)
            return
        val tab = tabs.removeAt(from)
        tabs.add(to, tab)
        if (activeIndex == from)
            activeIndex = to
        else if (from < activeIndex && to >= activeIndex)
            activeIndex -= 1
        else if (from > activeIndex && to <= activeIndex)
            activeIndex += 1
        updateTabVisibilityModel()
        updateTabsButton()
        // 0.3.1: порядок вкладок в сессии — тоже состояние.
        saveSession()
        refreshTabSwitcher()
    }

    // ------------------------------------------------------------------
    // Навигация
    // ------------------------------------------------------------------

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Тап по уведомлению сайта: сообщаем движку и закрываем его.
        intent?.getLongExtra(NotificationBridge.EXTRA_NOTIFICATION_ID, -1L)?.let { id ->
            if (id >= 0) {
                intent.removeExtra(NotificationBridge.EXTRA_NOTIFICATION_ID)
                NotificationBridge.handleClick(id)
            }
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_TRAY_PALETTE, false)) {
            intent.removeExtra(EXTRA_OPEN_TRAY_PALETTE)
            pendingOpenTrayPalette = true
            setIntent(intent)
            return
        }
        setIntent(intent)
        // Ссылка из другого приложения открывается в активной вкладке;
        // lb225: с EXTRA_OPEN_URL_NEW_TAB (каталог AMO из экрана расширений) — в новой вкладке.
        val url = resolveUserInput(intent.dataString ?: return)
        if (intent.getBooleanExtra(EXTRA_OPEN_URL_NEW_TAB, false))
            openNewTab(url)
        else
            navigateToUserInput(url)
        maybeScheduleRadioAutoplayTap(url)
    }

    override fun onResume() {
        ThemeHelper.applySystemBars(this)
        super.onResume()
        suppressRadioPipOnce = false
        // 0.5.10: успешный запуск — если 9 с после onResume процесс жив, попытка засчитана
        // (StartupGuard.markSuccess сбрасывает pending/streak). До этого падение = ещё один streak.
        if (!startupSuccessScheduled && ::binding.isInitialized) {
            startupSuccessScheduled = true
            CrashLog.stage("resumed")
            binding.root.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    StartupGuard.markSuccess(this)
                    CrashLog.stage("idle")
                }
            }, 9000L)
        }
        // 0.5.10: onResume после сбора истории падений — второй шанс показать startup UI
        // (оффер safe mode / отчёт / подсказка), если он ещё не был показан.
        if (startupCrashCollectDone && ::binding.isInitialized) {
            binding.root.postDelayed({ maybeShowStartupUi() }, 700L)
        }
        registerBackCallbackIfNeeded()
        scheduleBottomBarIdleHide()
        // 0.5.10: трей и палитра перечитываются при каждом возврате (настройки/тема/слоты).
        refreshTraySlots()
        if (pendingOpenTrayPalette) {
            pendingOpenTrayPalette = false
            binding.root.post { openTrayPalette() }
        }
        // B6b: движок мог быть перепривязан к PwaActivity (тот же процесс) — возвращаем s_java_instance
        // себе. При s_initialized initNativeCode только перевязывает global ref и перечитывает jmethodID.
        if (::resourceDir.isInitialized && ::userDir.isInitialized) {
            runCatching { initNativeCode(resourceDir, "Ladybird", timerService, userDir) }
        }
        HelperServiceLauncher.onServiceDied = { name, bindToken ->
            runOnUiThread {
                nativeNotifyHelperExited(name, bindToken)
                handleServiceDied(if (name.startsWith("WebContent")) "WebContent" else name)
            }
        }
        // lb240: язык интерфейса для собственных промптов и уведомлений движка о расширениях (RU, иначе английский).
        ExtensionsBridge.setUiLocale(resources.configuration.locales[0].toLanguageTag())
        // lb224: extension prompts can be raised from any page; hand them to ExtensionsActivity,
        // which owns the dialogs and the native answer calls.
        ExtensionsBridge.setListener { type, requestId, payload ->
            if (type == "install_prompt" || type == "permission_prompt" || type == "notice") {
                startActivity(
                    Intent(this, ExtensionsActivity::class.java).apply {
                        putExtra(ExtensionsActivity.EXTRA_EVENT_TYPE, type)
                        putExtra(ExtensionsActivity.EXTRA_EVENT_REQUEST_ID, requestId)
                        putExtra(ExtensionsActivity.EXTRA_EVENT_PAYLOAD, payload)
                    },
                )
            }
        }
        // B1 (lb248): пересобрать кнопку действий расширений (установка/включение могла измениться).
        refreshExtensionActions()
        // 0.3.1: плашка «Скачивание» не должна висеть, если загрузку отменили/поставили на паузу
        // или она упала, пока пользователь был на экране «Загрузки».
        if (downloadNotice != null && DownloadsRepo.engineDownloads().none { it.isInProgress })
            dismissDownloadNotice()
        // Язык могли сменить в настройках, пока мы были в фоне: пересоздаёмся, чтобы строки обновились.
        if (appliedLocaleTag != null && appliedLocaleTag != currentLocaleTag()) {
            suppressServiceDeathUntil = System.currentTimeMillis() + 10_000L
            recreate()
            return
        }
        // Тему или акцент могли сменить в настройках: пересоздаёмся, чтобы применить новую палитру
        // и XML-атрибуты (иначе браузер остаётся в старой теме до перезапуска).
        if (appliedThemeRevision != ThemeHelper.revision(this)) {
            appliedThemeRevision = ThemeHelper.revision(this)
            suppressServiceDeathUntil = System.currentTimeMillis() + 10_000L
            recreate()
            return
        }
        view.setSystemVisibility(true)
        // 114: возврат из фона (>=5 c) — пересобираем оборванные привязки хелперов: Tecno Hiber рвёт
        // Binder-связь (Unbind failed: could not find connection), :WebContent1 умирает, вкладка белеет.
        // Свежие ServiceConnection + fd даёт nativeRebindHelper (движок создаёт новый socketpair).
        if (lastBackgroundedAtMs > 0L && tabs.isNotEmpty()) {
            val awayMs = System.currentTimeMillis() - lastBackgroundedAtMs
            if (awayMs >= 5_000L) {
                android.util.Log.i("LBSwap", "onResume: возврат из фона, пересобираю привязки хелперов (away=" + awayMs + "ms)")
                HelperServiceLauncher.reensureBindings(this)
            }
        }
        // Композитор после фона не присылает кадров сам: без перерисовки страница остаётся
        // чёрной до первого касания. Просим полный кадр, когда активити снова видима.
        val resumedView = tabs.getOrNull(activeIndex)?.webView ?: view
        resumedView.postDelayed({ resumedView.forceRepaint() }, 150)
        // Движок должен знать, что окно в фокусе (без этого getUserMedia ждёт focus-события).
        resumedView.setSystemFocus(true)
        isAppInForeground = true
        // 0.5.10: перечитываем флаги dns-notify, запускаем адаптивную пробу и синхронизируем шторку.
        dnsNotifyReadConfig()
        startDnsNotifyLoop()
        syncDnsNotifyOverlay()
        lastResumedAtMs = System.currentTimeMillis()
        // 114: пока открыты вкладки — держим foreground-сервис, чтобы Tecno Hiber не заморозил процесс в фоне.
        KeepAlive.update(this, true, tabs.isNotEmpty())
        // 112: вернулись из фона — если там умер сервис/процесс, чиним активную вкладку тихо, без шторки.
        val hadBackgroundDeath = pendingBackgroundServiceDeath
        if (hadBackgroundDeath) {
            pendingBackgroundServiceDeath = false
            suppressServiceDeathDuringRecoveryUntil = System.currentTimeMillis() + 10_000L
            android.util.Log.i("LBSwap", "onResume: смерть сервиса в фоне -> полный restartBrowser")
            restartBrowser()
        }
        // Если обновление ждало разрешения «установка из этого приложения» — продолжаем установку.
        UpdateInstaller.retryIfReady(this)
        // Права сайта могли изменить в настройках, пока браузер был в фоне: обновляем пилюлю.
        refreshPermissionIndicator()
        // 0.3.1: Secure DNS могли переключить в SettingsActivity (fallback/системный DNS) —
        // устаревшую заглушку прячем, актуальную обновляем по Settings.json.
        syncSecureDnsErrorOverlay()
        // 0.3.1: после возврата из фона/настроек сразу проверяем таймер выгрузки (настройка могла измениться).
        runTabDiscardTimer()
        // B6f: вернулись из диалога лаунчера «Создание ярлыка» — если подтверждение так и не пришло
        // (диалог отменён), установка завершается как отменённая: запись в store не пишется.
        PwaInstaller.onHostResumed()
        // PW-138: вернулись на экран — перепроверяем форму/фокус и возобновляем периодический DETECT.
        if (::passwordBridge.isInitialized)
            passwordBridge.onResume()
    }

    /** Режим языка + фактическая локаль: меняются — пересоздаём активити. */
    override fun onStart() {
        super.onStart()
        // 114: вкладки уже есть (сессия восстановлена в onCreate) — пробуем поднять FGS; onResume уточнит состояние.
        KeepAlive.update(this, isAppInForeground, tabs.isNotEmpty())
    }

    private fun currentLocaleTag(): String =
        LocaleHelper.mode(this) + "/" + resources.configuration.locales[0].toLanguageTag()

    private var appliedLocaleTag: String? = null

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Движок должен знать, что окно в фокусе: иначе он держит getUserMedia и часть
        // событий фокуса страницы, пока не придёт focus-событие.
        tabs.getOrNull(activeIndex)?.webView?.setSystemFocus(hasFocus)
        // Частота дисплея могла измениться (переключатель 60/120 Гц в настройках устройства).
        if (hasFocus)
            for (tab in tabs)
                tab.webView?.applySystemDisplayRefreshRate()
    }

    // ------------------------------------------------------------------
    // 0.5.10: пасхалка №1 — сценка в hint поиска на первом запуске после обновления
    // ------------------------------------------------------------------

    private fun appVersionCode(): Long = packageManager.getPackageInfo(packageName, 0).longVersionCode

    /** Создаёт контроллер сценки (hint обоих полей поиска: стартовая + адресная строка) и вешает стоп-хуки. */
    private fun initPlaceholderEgg() {
        val searchField = startPage.searchFieldForEgg()
        placeholderEgg = PlaceholderEgg(
            listOf(searchField, urlEditText),
            getString(R.string.url_edit_default),
            getString(R.string.placeholder_egg_help),
        )
        val stopOnInput = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (!s.isNullOrEmpty()) cancelPlaceholderEgg()
            }
        }
        searchField.addTextChangedListener(stopOnInput)
        urlEditText.addTextChangedListener(stopOnInput)
        searchField.setOnFocusChangeListener { _, hasFocus -> if (hasFocus) cancelPlaceholderEgg() }
        // 0.6 (rebuild 0.5.4): если стартовая уже показана до initPlaceholderEgg — планируем сценку сейчас.
        android.util.Log.i("LBSwap", "PLACEHOLDER-EGG: init (startPageVisible=${startPage.visibility == View.VISIBLE})")
        if (startPage.visibility == View.VISIBLE) schedulePlaceholderEgg()
    }

    /** Планирует сценку после первого кадра стартовой, если версия ещё не «видела» пасхалку. */
    private fun schedulePlaceholderEgg() {
        cancelPlaceholderEgg()
        val code = appVersionCode()
        android.util.Log.i("LBSwap", "PLACEHOLDER-EGG: schedule code=$code lastSeen=${BrowserPrefs.lastSeenVersionCode(this)} egg=${placeholderEgg != null} shown=${startPage.isShown} vis=${startPage.visibility}")
        if (BrowserPrefs.lastSeenVersionCode(this) == code) return
        val egg = placeholderEgg ?: return
        val searchField = startPage.searchFieldForEgg()
        // 0.6 (rebuild 0.5.4): schedule зовётся и из onCreate (окно ещё не показано, isShown=false), поэтому
        // isShown/hasFocus здесь не проверяем — их проверит egg.start() в runnable (с ретраями ~2 с).
        if (searchField.text.isNotEmpty() || urlEditText.text.isNotEmpty()) return
        placeholderEggPending = true
        val runnable = object : Runnable {
            private var attempts = 0

            override fun run() {
                placeholderEggPending = false
                placeholderEggRunnable = null
                if (isFinishing || isDestroyed) return
                if (startPage.visibility != View.VISIBLE) return
                if (BrowserPrefs.lastSeenVersionCode(this@LadybirdActivity) == code) return
                if (egg.start()) {
                    // Записываем версию только после фактического показа — второй запуск сценку не повторит.
                    BrowserPrefs.setLastSeenVersionCode(this@LadybirdActivity, code)
                    android.util.Log.i("LBSwap", "PLACEHOLDER-EGG: сценка показана (versionCode=$code)")
                    return
                }
                // 0.6 (rebuild 0.5.4): на холодном старте 0.5.4 поле поиска внутри ViewPager2 может ещё не быть
                // показано к +700 мс — пробуем ещё несколько раз (до ~2 с), потом сдаёмся.
                attempts += 1
                val sf = startPage.searchFieldForEgg()
                android.util.Log.i("LBSwap", "PLACEHOLDER-EGG: retry=$attempts startShown=${startPage.isShown} sfShown=${sf.isShown} sfFocus=${sf.hasFocus()} sfText=${sf.text.length} urlShown=${urlEditText.isShown} urlFocus=${urlEditText.hasFocus()} urlText=${urlEditText.text.length}")
                if (attempts < 10) {
                    placeholderEggPending = true
                    placeholderEggRunnable = this
                    placeholderEggScheduler.postDelayed(this, 200L)
                }
            }
        }
        placeholderEggRunnable = runnable
        placeholderEggScheduler.postDelayed(runnable, PLACEHOLDER_EGG_DELAY_MS)
    }

    /** Немедленно отменяет сценку (фокус/ввод/onPause/hideStartPage) и возвращает обычный hint. */
    private fun cancelPlaceholderEgg() {
        placeholderEggPending = false
        placeholderEggRunnable?.let { placeholderEggScheduler.removeCallbacks(it) }
        placeholderEggRunnable = null
        placeholderEgg?.cancel()
    }

    override fun onPause() {
        cancelPlaceholderEgg()
        if (::startPage.isInitialized) startPage.onPause()
        dismissExtensionPopup()
        ExtensionsBridge.setListener(null)
        isAppInForeground = false
        cancelBottomBarIdleHide()
        // 0.5.10: в фоне пробу не гоняем; DNS-шторку и авто-повтор сбрасываем.
        stopDnsNotifyLoop()
        resetDnsAutoRetry("pause")
        if (dnsNotifyDisplayed) {
            dnsNotifyDisplayed = false
            if (::dnsNotifyDrawer.isInitialized) dnsNotifyDrawer.hide(false)
        }
        dnsNotifyShown = false
        dnsNotifyStreak = 0
        lastBackgroundedAtMs = System.currentTimeMillis()
        // v194: ушли в фон/в другое Activity — меню закрываем сразу, без анимации, чтобы оно
        // не осталось висеть поверх браузера при возврате (и с актуальными enabled-состояниями).
        browserDrawer?.close(immediate = true)
        closeTabSwitcher(true)
        // PW-138: пилюлю «Пароль» прячем и останавливаем периодический DETECT (сессия паролей
        // при этом не блокируется — это делает onStop).
        if (::passwordBridge.isInitialized)
            passwordBridge.onPause()
        // 114: уходим в фон — FGS продолжает держать процесс живым, пока есть вкладки.
        KeepAlive.update(this, false, tabs.isNotEmpty())
        silentRecoveryAttempts = 0
        // 0.3.1: onPause — немедленная запись с fsync (дебаунс не ждём): процесс могут убить в фоне.
        saveSessionNow()
        // В PiP окно остаётся видимым: движок должен продолжать отдавать кадры (и звук).
        if (!isInPictureInPictureMode) {
            // Скрытый браузер не должен тратить CPU на таймеры и отрисовку.
            for (tab in tabs)
                tab.webView?.setSystemVisibility(false)
        }
        super.onPause()
    }

    override fun onStop() {
        // 0.3.1: onPause уже сбросил сессию с fsync; onStop — страховка, если состояние изменилось.
        saveSession()
        // pw-137 (M1): браузер ушёл в фон — забываем расшифрованные пароли (PasswordSession живёт в памяти main-процесса).
        PasswordSession.lock()
        super.onStop()
    }

    override fun onDestroy() {
        cancelPlaceholderEgg()
        // Пересоздание (recreate) не финиширует активити, но закрывает вкладки: процесс WebContent
        // умирает штатно, и без этого флага новая активити показала бы шторку «сервис упал».
        if (!isFinishing)
            suppressServiceDeathUntil = System.currentTimeMillis() + 10_000L
        watchdogHandler.removeCallbacks(watchdogRunnable)
        if (radioPipReceiverRegistered) {
            try { unregisterReceiver(radioPipReceiver) } catch (_: Throwable) {}
            radioPipReceiverRegistered = false
        }
        tabDiscardHandler.removeCallbacks(tabDiscardRunnable)
        stopDnsNotifyLoop()
        resetDnsAutoRetry("destroy")
        // PW-138: забываем pending-пароли/состояние вкладок и отписываемся от сессии.
        if (::passwordBridge.isInitialized) {
            PasswordSession.removeListener(passwordSessionListener)
            passwordBridge.onDestroy()
        }
        browserDrawer?.close(immediate = true)
        closeTabSwitcher(true)
        LucentDialogs.dismissCurrent()
        dismissDownloadNotice()
        findDialog?.dismiss()
        findDialog = null
        // B7: оверлей перевода — отдельное окно; закрываем вместе с активити (без WindowLeaked).
        translateOverlay?.dismiss()
        translateOverlay = null
        for (tab in tabs) {
            // Флаг до dispose: смерть WebContent при закрытии активити — не падение вкладки.
            tab.discarded = true
            tab.webView?.dispose()
            tab.webView = null
        }
        // 0.3.1: финальный сброс сессии (fsync) и остановка IO-очереди.
        if (::sessionStore.isInitialized)
            sessionStore.close()
        disposeNativeCode()
        super.onDestroy()
        // Нативная инициализация ставится один раз на процесс (EventLoopManager/плагины),
        // повторный запуск в живом процессе упирается в VERIFY(did_install). Пока
        // переинициализации нет — закрываем процесс вместе с браузером.
        if (isFinishing) {
            // 114: закрываемся совсем — foreground-сервис больше не нужен.
            KeepAlive.stopIfNeeded(this)
            // B6b: если в том же процессе ещё живо standalone-окно PWA — процесс не убиваем,
            // возвращаем движок ему (s_java_instance → PwaActivity). Иначе — штатный kill.
            if (PwaActivity.rebindNativeToAlive()) {
                android.util.Log.i("LadybirdPwa", "browser closed, engine handed back to PWA window")
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }

    /**
     * Превращает то, что ввёл пользователь, в URL.
     * - полный URL со схемой — как есть;
     * - похоже на домен («tenlux.tech», «example.com/path») — добавляем https://;
     * - всё остальное — поисковый запрос.
     */
    private fun navigateToUserInput(raw: String) {
        val tab = tabs.getOrNull(activeIndex) ?: return
        val url = resolveUserInput(raw)
        android.util.Log.i("LadybirdNav", "навигация: ввод='$raw' url='$url'")
        if (url.isEmpty())
            return
        val now = System.currentTimeMillis()
        if (url == tab.lastNavigatedUrl && now - tab.lastNavigatedAt < 700)
            return
        tab.lastNavigatedUrl = url
        tab.lastNavigatedAt = now

        hideStartPage(tab)
        urlEditText.setText(url, TextView.BufferType.EDITABLE)
        urlEditText.clearFocus()
        hideSoftKeyboard()

        // Движок не принимает browser-UI-навигацию, пока предыдущая загрузка не завершена:
        // begin_navigation уходит в никуда, а повторные вызовы отменяют уже начатый запрос.
        if (tab.isLoading) {
            tab.pendingNavigationUrl = url
            android.util.Log.i("LadybirdNav", "страница грузится — переход отложен")
            // Страховка: тяжёлые страницы могут держать isLoading часами (долгие запросы),
            // и тогда отложенный переход не срабатывает никогда. Через полторы секунды
            // пробуем перейти принудительно, если ожидание всё ещё актуально.
            val pendingView = tab.webView ?: ensureTabWebView(tab)
            pendingView.postDelayed({
                if (tab.pendingNavigationUrl == url) {
                    tab.pendingNavigationUrl = null
                    if (tab.lastCommittedUrl != url) {
                        // Останавливаем затянувшуюся загрузку: без этого движок игнорирует
                        // новый адрес, и вкладка остаётся пустой.
                        android.util.Log.i("LadybirdNav", "отложенный переход по таймауту: $url")
                        pendingView.stopLoading()
                        pendingView.postDelayed({
                            if (tab.lastCommittedUrl != url)
                                doNavigate(tab, url)
                        }, 400)
                    }
                }
            }, 1500)
            return
        }
        doNavigate(tab, url)
    }

    private fun doNavigate(tab: TabState, url: String) {
        android.util.Log.i("LadybirdNav", "loadURL($url)")
        // v189: ручная навигация отменяет отложенный показ восстановленной читалки.
        tab.readerPendingRestore = false
        tab.lastNavigatedUrl = url
        tab.lastNavigatedAt = System.currentTimeMillis()
        // 0.3.1: новый URL — старая заглушка Secure DNS больше не актуальна.
        clearSecureDnsError(tab)
        tab.webView?.loadURL(url)
    }

    private fun resolveUserInput(raw: String): String = SearchEngine.resolve(this, raw)

    // ------------------------------------------------------------------
    // Фавиконки
    // ------------------------------------------------------------------

    /**
     * Сохраняет иконку страницы в filesDir/favicons и привязывает её к хосту.
     * Если адрес ещё не известен — держим байты до конца загрузки.
     */
    private fun storeFavicon(tab: TabState, png: ByteArray?) {
        android.util.Log.i("LadybirdStart", "favicon: bytes=${png?.size} url='${tab.lastCommittedUrl}'")
        if (png == null || png.isEmpty())
            return
        if (tab.lastCommittedUrl.isEmpty()) {
            tab.pendingFaviconPng = png
            return
        }
        val host = try {
            java.net.URI(tab.lastCommittedUrl).host
        } catch (error: Exception) {
            null
        }
        if (host.isNullOrEmpty())
            return
        val dir = File(filesDir, "favicons")
        if (!dir.exists() && !dir.mkdirs())
            return
        val safeName = host.replace(Regex("[^A-Za-z0-9.-]"), "_") + ".png"
        val file = File(dir, safeName)
        try {
            file.writeBytes(png)
        } catch (error: Exception) {
            android.util.Log.w("LadybirdStart", "иконка не сохранилась: $error")
            return
        }
        android.util.Log.i("LadybirdStart", "favicon сохранена: host=$host path=${file.absolutePath}")
        visitStore.setFavicon(host, file.absolutePath)
        tab.pendingFaviconPng = null
        val active = tabs.getOrNull(activeIndex)
        if (active === tab && tab.atStartPage)
            startPage.refresh(visitStore)
    }

    // ------------------------------------------------------------------
    // Стартовая страница
    // ------------------------------------------------------------------

    /** Показывает стартовую страницу вкладки и прячет её web-view. */
    private fun showStartPage(tab: TabState) {
        tab.atStartPage = true
        // v186: стартовая — не reader-документ; панель читалки прячем.
        tab.readerActive = false
        tab.readerBusy = false
        tab.readerRequestRid = 0
        tab.readerDoc = null
        tab.readerPendingRestore = false
        // Стартовая страница — не страница: старый заголовок в tab strip не показываем.
        tab.pageTitle = ""
        // 0.3.1: на стартовой заглушка Secure DNS не показывается никогда.
        tab.secureDnsError = false
        tab.secureDnsErrorServer = ""
        // B6e: офлайн-заглушка на стартовой тоже не показывается.
        tab.offlineFallback = false
        tab.offlineFallbackUrl = ""
        offlineProbeGeneration += 1
        tab.webView?.visibility = View.GONE
        tab.webView?.setSystemVisibility(false)
        startPage.visibility = View.VISIBLE
        startPage.setPrivate(tab.isPrivate)
        startPage.refresh(visitStore)
        startPage.resetToCenter()
        val barInset = binding.bottomBar.height
        if (barInset > 0) {
            startPage.setBottomInset(barInset)
        } else {
            binding.bottomBar.post { if (::startPage.isInitialized) startPage.setBottomInset(binding.bottomBar.height) }
        }
        urlEditText.setText("", TextView.BufferType.EDITABLE)
        urlEditText.clearFocus()
        binding.progressBar.finishLoading()
        startPage.clearSearchFocus()
        hideSoftKeyboard()
        binding.root.requestFocus()
        updateTabsButton()
        // 0.3.1: уход на стартовую меняет сохраняемый url вкладки на пустой.
        saveSession()
        syncSecureDnsErrorOverlay()
        // PW-138: стартовая — не страница: прячем пилюлю и забываем формы этой вкладки.
        notifyPasswordActiveTab(tab, "")
        if (tab === tabs.getOrNull(activeIndex))
            syncReaderBar()
        schedulePlaceholderEgg()
    }

    /** Прячет стартовую страницу и возвращает web-view вкладки. */
    private fun hideStartPage(tab: TabState) {
        cancelPlaceholderEgg()
        startPage.cancelEditMode()
        revealBottomBar()
        tab.atStartPage = false
        startPage.visibility = View.GONE
        startPage.hideKeyboard()
        // Движку сообщаем видимость только про активную вкладку, иначе он начнёт
        // отдавать кадры скрытой вкладке.
        if (tab === tabs.getOrNull(activeIndex)) {
            val web = tab.webView ?: ensureTabWebView(tab)
            web.visibility = View.VISIBLE
            web.setSystemVisibility(true)
        }
    }

    // ------------------------------------------------------------------
    // 0.3.1: заглушка «Secure DNS недоступен» (kill-switch)
    // ------------------------------------------------------------------

    /** Kill-switch активен: выбран custom DNS и выключен fallback на системный DNS. */
    private fun isSecureDnsKillSwitchActive(): Boolean {
        val dns = EngineSettings.dnsSettings(this)
        return dns.isCustom && !EngineSettings.isDnsFallbackEnabled(this)
    }

    /**
     * Снимает признак ошибки Secure DNS у вкладки и, если она активна, сразу обновляет заглушку.
     * Вызывается при начале новой навигации/перезагрузки: пока страница грузится, старая
     * ошибка не должна висеть поверх.
     */
    private fun clearSecureDnsError(tab: TabState?) {
        if (tab == null || !tab.secureDnsError)
            return
        tab.secureDnsError = false
        tab.secureDnsErrorServer = ""
        if (tab === tabs.getOrNull(activeIndex))
            syncSecureDnsErrorOverlay()
    }

    // ------------------------------------------------------------------
    // 0.5.10: DNS-шторка, адаптивная проба сервера и авто-повтор загрузки
    // ------------------------------------------------------------------

    /**
     * Флаги из externalFilesDir: dns-notify.flag (on/off), dns-notify-interval.flag (секунды,
     * по умолчанию 60, допустимо 2..300). Здоровый интервал — 60 с, при streak>0 или
     * показанной шторке — 5 с; первая проба после возврата на экран — 1.2 с (или 5 с).
     */
    private fun dnsNotifyReadConfig() {
        val dir = getExternalFilesDir(null) ?: filesDir
        try {
            val enabledFlag = File(dir, "dns-notify.flag")
            var enabled = true
            if (enabledFlag.exists()) {
                val v = enabledFlag.readText().trim().lowercase()
                enabled = v != "0" && v != "false" && v != "off" && v != "no"
            }
            val intervalFlag = File(dir, "dns-notify-interval.flag")
            val seconds = if (intervalFlag.exists()) intervalFlag.readText().trim().toIntOrNull() ?: 60 else 60
            val intervalMs = seconds.coerceIn(2, 300) * 1000L
            dnsNotifyEnabled = enabled
            dnsNotifyIntervalMs = intervalMs
            dnsNotifyFastIntervalMs = minOf(5000L, intervalMs)
            android.util.Log.i(
                "LadybirdDns",
                "DNS-NOTIFY: config enabled=$dnsNotifyEnabled interval=${dnsNotifyIntervalMs}ms fast=${dnsNotifyFastIntervalMs}ms failThreshold=$dnsNotifyFailThreshold",
            )
        } catch (_: Exception) {
            dnsNotifyEnabled = true
            dnsNotifyIntervalMs = 60000L
            dnsNotifyFastIntervalMs = 5000L
        }
    }

    private fun startDnsNotifyLoop() {
        dnsNotifyHandler.removeCallbacks(dnsNotifyTickRunnable)
        if (!dnsNotifyEnabled) {
            unregisterDnsNotifyNetworkCallback()
            return
        }
        val first = if (dnsNotifyIntervalMs <= 5000L) 1200L else 5000L
        dnsNotifyHandler.postDelayed(dnsNotifyTickRunnable, first)
        registerDnsNotifyNetworkCallback()
        android.util.Log.i(
            "LadybirdDns",
            "DNS-NOTIFY: loop start interval=${dnsNotifyIntervalMs}ms fast=${dnsNotifyFastIntervalMs}ms first=${first}ms",
        )
    }

    private fun stopDnsNotifyLoop() {
        dnsNotifyHandler.removeCallbacks(dnsNotifyTickRunnable)
        dnsNotifyProbeInFlight = false
        unregisterDnsNotifyNetworkCallback()
        android.util.Log.i("LadybirdDns", "DNS-NOTIFY: loop stop")
    }

    private fun dnsNotifyNextDelayMs(): Long =
        if (dnsNotifyShown || dnsNotifyStreak > 0) dnsNotifyFastIntervalMs else dnsNotifyIntervalMs

    private fun registerDnsNotifyNetworkCallback() {
        if (dnsNotifyNetworkCallback != null) return
        try {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    dnsNotifyKick("network-available")
                }
                override fun onLost(network: android.net.Network) {
                    dnsNotifyKick("network-lost")
                }
            }
            cm.registerDefaultNetworkCallback(cb)
            dnsNotifyNetworkCallback = cb
        } catch (_: Throwable) {
            dnsNotifyNetworkCallback = null
        }
    }

    private fun unregisterDnsNotifyNetworkCallback() {
        val cb = dnsNotifyNetworkCallback ?: return
        dnsNotifyNetworkCallback = null
        try {
            (getSystemService(ConnectivityManager::class.java))?.unregisterNetworkCallback(cb)
        } catch (_: Throwable) {
        }
    }

    /** Внеочередная проба по network callback: через 1.5 с после смены сети. */
    private fun dnsNotifyKick(reason: String) {
        runOnUiThread {
            if (dnsNotifyEnabled && isAppInForeground) {
                dnsNotifyHandler.removeCallbacks(dnsNotifyTickRunnable)
                dnsNotifyHandler.postDelayed(dnsNotifyTickRunnable, 1500L)
                android.util.Log.i("LadybirdDns", "DNS-NOTIFY: kick reason=$reason next=1500ms")
            }
        }
    }

    private fun dnsNotifyTick() {
        if (!(dnsNotifyEnabled && isAppInForeground)) return
        dnsNotifyHandler.removeCallbacks(dnsNotifyTickRunnable)
        val killSwitch = isSecureDnsKillSwitchActive()
        val tab = tabs.getOrNull(activeIndex)
        if (!killSwitch || tab == null || tab.atStartPage || tab.discarded || tab.webView == null) {
            if (dnsNotifyStreak != 0 || dnsNotifyShown) {
                dnsNotifyStreak = 0
                if (dnsNotifyShown) {
                    dnsNotifyShown = false
                    android.util.Log.i("LadybirdDns", "DNS-NOTIFY: reset+hide reason=no-killswitch-or-no-page")
                    syncDnsNotifyOverlay()
                }
            }
            dnsNotifyHandler.postDelayed(dnsNotifyTickRunnable, dnsNotifyNextDelayMs())
            return
        }
        if (dnsNotifyProbeInFlight) {
            dnsNotifyHandler.postDelayed(dnsNotifyTickRunnable, dnsNotifyNextDelayMs())
            return
        }
        val dns = EngineSettings.dnsSettings(this)
        dnsNotifyProbeInFlight = true
        Thread {
            android.os.Process.setThreadPriority(10)
            val raw = DnsFailureSupport.probeServerReachable(dns, 2500)
            runOnUiThread {
                dnsNotifyProbeInFlight = false
                if (dnsNotifyEnabled) {
                    dnsNotifyOnProbeResult(raw == true, raw, dns, false)
                    dnsNotifyHandler.removeCallbacks(dnsNotifyTickRunnable)
                    if (isAppInForeground)
                        dnsNotifyHandler.postDelayed(dnsNotifyTickRunnable, dnsNotifyNextDelayMs())
                }
            }
        }.start()
    }

    private fun dnsNotifyOnProbeResult(ok: Boolean, raw: Boolean?, dns: EngineSettings.DnsConfig, fromRetry: Boolean) {
        val server = dns.server.trim()
        val port = dns.port
        if (ok) {
            dnsNotifyStreak = 0
            android.util.Log.i("LadybirdDns", "DNS-NOTIFY: probe server=$server:$port ok=true${if (fromRetry) " (retry)" else ""}")
            if (dnsNotifyShown) {
                dnsNotifyShown = false
                android.util.Log.i("LadybirdDns", "DNS-NOTIFY: auto-hide reason=probe-ok")
            }
            if (!fromRetry) {
                val tab = tabs.getOrNull(activeIndex)
                if (tab != null && tab.secureDnsError && !tab.discarded && tab.webView != null &&
                    isAppInForeground && tab.secureDnsErrorMode == DnsFailureSupport.StubMode.SECURE_DNS_DOWN
                ) {
                    android.util.Log.i(
                        "LadybirdDns",
                        "DNS-AUTO-RETRY: probe ok while stub shown — auto reload url='${tab.lastCommittedUrl.take(120)}'",
                    )
                    resetDnsAutoRetry("probe-ok-stub")
                    tab.secureDnsError = false
                    tab.secureDnsErrorServer = ""
                    syncSecureDnsErrorOverlay()
                    tab.webView?.reload()
                }
            }
        } else {
            dnsNotifyStreak += 1
            android.util.Log.i(
                "LadybirdDns",
                "DNS-NOTIFY: probe server=$server:$port ok=$raw streak=$dnsNotifyStreak shown=$dnsNotifyShown",
            )
            if (!dnsNotifyShown && dnsNotifyStreak >= dnsNotifyFailThreshold) {
                if (dnsAutoRetryActive) {
                    android.util.Log.i(
                        "LadybirdDns",
                        "DNS-AUTO-RETRY: curtain postponed (attempt $dnsAutoRetryAttempt/${dnsAutoRetryDelaysMs.size}, DoH ещё недоступен)",
                    )
                } else {
                    dnsNotifyShown = true
                    android.util.Log.i(
                        "LadybirdDns",
                        "DNS-NOTIFY: show reason=probe-fail server=$server:$port streak=$dnsNotifyStreak",
                    )
                }
            }
        }
        syncDnsNotifyOverlay()
    }

    /** Приводит компактную DNS-шторку в соответствие с состоянием пробы/вкладки/PTR. */
    private fun syncDnsNotifyOverlay() {
        if (!::dnsNotifyDrawer.isInitialized) return
        val tab = tabs.getOrNull(activeIndex)
        val web = tab?.webView
        val eligible = isSecureDnsKillSwitchActive() && tab != null && !tab.atStartPage && !tab.discarded &&
            web != null && !tab.secureDnsError
        val ptrActive = web?.isPtrActive() == true
        val want = dnsNotifyEnabled && isAppInForeground && dnsNotifyShown && eligible && !ptrActive
        if (want && !dnsNotifyDisplayed) {
            val dns = EngineSettings.dnsSettings(this)
            dnsNotifyDrawer.bringToFront()
            dnsNotifyDrawer.show(dns.server.trim(), dns.port)
            dnsNotifyDisplayed = true
            android.util.Log.i(
                "LadybirdDns",
                "DNS-NOTIFY: curtain show server=${dns.server}:${dns.port} streak=$dnsNotifyStreak",
            )
            return
        }
        if (want && dnsNotifyDisplayed) {
            val parent = dnsNotifyDrawer.parent as? android.view.ViewGroup
            if (parent == null || parent.indexOfChild(dnsNotifyDrawer) == parent.childCount - 1) return
            dnsNotifyDrawer.bringToFront()
            return
        }
        if (want || !dnsNotifyDisplayed) return
        dnsNotifyDrawer.hide(!isAppInForeground || android.animation.ValueAnimator.areAnimatorsEnabled())
        dnsNotifyDisplayed = false
        val reason = when {
            !dnsNotifyEnabled -> "disabled"
            !isAppInForeground -> "background"
            !dnsNotifyShown -> "probe-ok-or-reset"
            ptrActive -> "ptr-priority"
            tab != null && tab.secureDnsError -> "stub-shown"
            tab == null || tab.atStartPage -> "no-page"
            else -> "state"
        }
        android.util.Log.i("LadybirdDns", "DNS-NOTIFY: curtain hide reason=$reason")
    }

    /** «Повторить» на DNS-шторке: перепроба сервера; при успехе — reload текущей вкладки. */
    private fun dnsNotifyRetry() {
        if (dnsNotifyProbeInFlight) return
        val dns = EngineSettings.dnsSettings(this)
        android.util.Log.i("LadybirdDns", "DNS-NOTIFY: tap retry server=${dns.server}:${dns.port}")
        dnsNotifyProbeInFlight = true
        Thread {
            android.os.Process.setThreadPriority(10)
            val raw = DnsFailureSupport.probeServerReachable(dns, 2500)
            runOnUiThread {
                dnsNotifyProbeInFlight = false
                if (raw == true) {
                    dnsNotifyStreak = 0
                    dnsNotifyShown = false
                    resetDnsAutoRetry("user-retry-ok")
                    android.util.Log.i("LadybirdDns", "DNS-NOTIFY: retry ok — hide + reload current tab")
                    syncDnsNotifyOverlay()
                    val tab = tabs.getOrNull(activeIndex)
                    if (tab == null || tab.atStartPage || tab.discarded || tab.webView == null || tab.secureDnsError)
                        return@runOnUiThread
                    reloadCurrentTabFromUi()
                } else {
                    dnsNotifyStreak += 1
                    android.util.Log.i(
                        "LadybirdDns",
                        "DNS-NOTIFY: retry fail server=${dns.server}:${dns.port} — stay shown",
                    )
                }
            }
        }.start()
    }

    /**
     * SECURE_DNS_DOWN: вместо мгновенной заглушки пробуем перезагрузить страницу до 3 раз
     * (1.5 с / 4 с / 8 с) — вдруг DoH поднялся. После исчерпания показываем заглушку.
     */
    private fun scheduleDnsAutoRetry(tab: TabState, web: WebView, failedUrl: String): Boolean {
        val attempt = dnsAutoRetryAttempt
        if (attempt >= dnsAutoRetryDelaysMs.size) {
            dnsAutoRetryActive = false
            return false
        }
        val delay = dnsAutoRetryDelaysMs[attempt]
        dnsAutoRetryAttempt = attempt + 1
        dnsAutoRetryActive = true
        dnsAutoRetryWeb = web
        android.util.Log.i(
            "LadybirdDns",
            "DNS-AUTO-RETRY: attempt $dnsAutoRetryAttempt/${dnsAutoRetryDelaysMs.size} in ${delay}ms url='${failedUrl.take(120)}' (SECURE_DNS_DOWN; заглушка/шторка отложены)",
        )
        dnsNotifyHandler.removeCallbacks(dnsAutoRetryRunnable)
        dnsNotifyHandler.postDelayed(dnsAutoRetryRunnable, delay)
        return true
    }

    private fun dnsAutoRetryTick() {
        if (!isAppInForeground || !isSecureDnsKillSwitchActive()) {
            resetDnsAutoRetry("precondition")
            return
        }
        val web = dnsAutoRetryWeb
        if (web == null) {
            resetDnsAutoRetry("no-web")
            return
        }
        val tab = tabs.firstOrNull { it.webView === web }
        if (tab == null || tab.discarded || tab !== tabs.getOrNull(activeIndex)) {
            resetDnsAutoRetry("inactive")
            return
        }
        android.util.Log.i(
            "LadybirdDns",
            "DNS-AUTO-RETRY: reload attempt $dnsAutoRetryAttempt/${dnsAutoRetryDelaysMs.size} url='${tab.lastCommittedUrl.take(160)}'",
        )
        web.reload()
    }

    private fun resetDnsAutoRetry(reason: String) {
        val wasActive = dnsAutoRetryActive || dnsAutoRetryAttempt != 0
        dnsAutoRetryAttempt = 0
        dnsAutoRetryActive = false
        dnsAutoRetryWeb = null
        dnsNotifyHandler.removeCallbacks(dnsAutoRetryRunnable)
        if (wasActive) android.util.Log.i("LadybirdDns", "DNS-AUTO-RETRY: reset reason=$reason")
    }

    /**
     * 0.5.10: классификация сбоя главного фрейма при kill-switch.
     * Читаем error page движка (класс + текст), для CONNECT_FAILED/RESOLVE_FAILED с фонового
     * потока проверяем доступность DNS-сервера, затем решаем:
     *  - SECURE_DNS_DOWN -> авто-повторы, потом заглушка «Secure DNS недоступен»;
     *  - DOMAIN_BLOCKED / RESOLVE_BLOCKED / AMBIGUOUS -> заглушка с честным текстом
     *    («домен заблокирован», а не «DNS недоступен»).
     */
    private fun handleKillSwitchLoadFailed(tab: TabState, web: WebView, failedUrl: String, dns: EngineSettings.DnsConfig) {
        val generation = ++dnsUxProbeGeneration
        web.evaluateJavascript(OfflineSupport.ERROR_PAGE_PROBE_JS, 900L) { result ->
            runOnUiThread {
                if (generation != dnsUxProbeGeneration || tab.webView !== web || tab.discarded ||
                    tab.isLoading || tab !== tabs.getOrNull(activeIndex)
                ) return@runOnUiThread
                val killSwitch = isSecureDnsKillSwitchActive()
                val kind = if (result.ok) DnsFailureSupport.classifyErrorPage(result.value)
                else DnsFailureSupport.ProbeKind.UNKNOWN
                android.util.Log.i(
                    "LadybirdDns",
                    "DNS-UX probe: kind=$kind probe_ok=${result.ok} probe='${result.value.take(220)}' url='${failedUrl.take(160)}'",
                )
                if (!killSwitch) {
                    if (tab === tabs.getOrNull(activeIndex) && isAppInForeground)
                        showPageLoadFailedToast(failedUrl)
                    maybeShowOfflineFallback(tab, web, failedUrl)
                    return@runOnUiThread
                }
                if (kind == DnsFailureSupport.ProbeKind.CERTIFICATE) {
                    tab.secureDnsError = false
                    tab.secureDnsErrorServer = ""
                    syncSecureDnsErrorOverlay()
                    if (tab === tabs.getOrNull(activeIndex) && isAppInForeground)
                        showPageLoadFailedToast(failedUrl)
                    maybeShowOfflineFallback(tab, web, failedUrl)
                    return@runOnUiThread
                }
                if (kind != DnsFailureSupport.ProbeKind.RESOLVE_FAILED && kind != DnsFailureSupport.ProbeKind.CONNECT_FAILED) {
                    showSecureDnsStub(tab, DnsFailureSupport.decide(kind, null))
                } else {
                    Thread {
                        android.os.Process.setThreadPriority(10)
                        val raw = DnsFailureSupport.probeServerReachable(dns)
                        runOnUiThread {
                            if (generation != dnsUxProbeGeneration || tab.webView !== web || tab.discarded ||
                                tab.isLoading || tab !== tabs.getOrNull(activeIndex)
                            ) return@runOnUiThread
                            val mode = DnsFailureSupport.decide(kind, raw)
                            android.util.Log.i(
                                "LadybirdDns",
                                "DNS-UX decide: kind=$kind server=${dns.type}://${dns.server}:${dns.port} reachable=$raw mode=$mode",
                            )
                            if (mode == DnsFailureSupport.StubMode.SECURE_DNS_DOWN) {
                                if (scheduleDnsAutoRetry(tab, web, failedUrl)) return@runOnUiThread
                                android.util.Log.i(
                                    "LadybirdDns",
                                    "DNS-AUTO-RETRY: exhausted ($dnsAutoRetryAttempt/${dnsAutoRetryDelaysMs.size}) — показываем заглушку",
                                )
                            } else {
                                resetDnsAutoRetry("mode-$mode")
                            }
                            dnsAutoRetryActive = false
                            showSecureDnsStub(tab, mode)
                        }
                    }.start()
                }
            }
        }
    }

    private fun showSecureDnsStub(tab: TabState, mode: DnsFailureSupport.StubMode) {
        dnsAutoRetryActive = false
        dnsAutoRetryWeb = null
        dnsNotifyHandler.removeCallbacks(dnsAutoRetryRunnable)
        tab.secureDnsError = true
        tab.secureDnsErrorMode = mode
        android.util.Log.i(
            "LadybirdDns",
            "DNS-UX stub: mode=$mode url='${tab.lastCommittedUrl.take(160)}' server=${tab.secureDnsErrorServer}:${tab.secureDnsErrorPort}",
        )
        if (tab === tabs.getOrNull(activeIndex)) {
            binding.progressBar.finishLoading()
            revealBottomBar()
            showBottomBar()
            syncSecureDnsErrorOverlay()
        }
    }

    /**
     * Приводит заглушку в соответствие с активной вкладкой и текущим Settings.json.
     * Показываем только при ошибке главного фрейма и включённом kill-switch; на стартовой,
     * у неактивной вкладки, без custom DNS или с включённым fallback — скрыта.
     */
    private fun syncSecureDnsErrorOverlay() {
        if (!::secureDnsErrorView.isInitialized)
            return
        val killSwitch = isSecureDnsKillSwitchActive()
        if (!killSwitch) {
            // Настройки могли поменять, пока браузер был в фоне (в т.ч. вернувшись из SettingsActivity).
            for (tab in tabs) {
                tab.secureDnsError = false
                tab.secureDnsErrorServer = ""
            }
        }
        val tab = tabs.getOrNull(activeIndex)
        if (tab != null && killSwitch && tab.secureDnsError && !tab.atStartPage && !tab.discarded &&
            tab.webView != null && tab.secureDnsErrorServer.isNotEmpty()
        ) {
            secureDnsErrorView.show(tab.secureDnsErrorMode, tab.secureDnsErrorServer, tab.secureDnsErrorPort)
            secureDnsErrorView.visibility = View.VISIBLE
            secureDnsErrorView.bringToFront()
            revealBottomBar()
        } else {
            secureDnsErrorView.visibility = View.GONE
        }
        // B6e: офлайн-заглушка синхронизируется вместе с Secure DNS — на всех переходах
        // (смена вкладки, onResume, стартовая, начало/конец загрузки).
        syncOfflineFallbackOverlay()
        // 0.5.10: DNS-шторка зависит от тех же переходов (плюс PTR) — синхронизируем вместе.
        syncDnsNotifyOverlay()
    }

    // ------------------------------------------------------------------
    // B6e (W3): офлайн-заглушка обычных вкладок
    // ------------------------------------------------------------------

    /**
     * После сетевого сбоя главного фрейма читает класс error page движка (network-error /
     * certificate-error) и при необходимости показывает офлайн-заглушку с «Повторить».
     * Сертификатные ошибки оставляют штатную error page движка; Secure DNS kill-switch сюда не
     * попадает (у него своя заглушка). Если класс прочитать не удалось — показываем только при
     * отсутствии проверенной сети.
     */
    private fun maybeShowOfflineFallback(tab: TabState, web: WebView, failedUrl: String) {
        val generation = ++offlineProbeGeneration
        web.evaluateJavascript(OfflineSupport.ERROR_PAGE_PROBE_JS, 900L) { result ->
            runOnUiThread {
                if (generation != offlineProbeGeneration)
                    return@runOnUiThread
                if (tab.webView !== web || tab.discarded || tab.isLoading)
                    return@runOnUiThread
                if (tab !== tabs.getOrNull(activeIndex))
                    return@runOnUiThread
                val kind = if (result.ok) OfflineSupport.classifyErrorPage(result.value) else OfflineSupport.FailureKind.UNKNOWN
                val online = OfflineSupport.hasValidatedInternet(this)
                val show = OfflineSupport.shouldShowOfflineFallback(kind, online)
                android.util.Log.i(
                    "LadybirdOffline",
                    "main frame failed: error_kind=$kind probe_ok=${result.ok} probe='${result.value.take(220)}' " +
                        "validated_internet=$online show_offline=$show url='${failedUrl.take(160)}'",
                )
                if (show) {
                    tab.offlineFallback = true
                    tab.offlineFallbackUrl = failedUrl.ifEmpty { tab.lastCommittedUrl }
                } else {
                    tab.offlineFallback = false
                    tab.offlineFallbackUrl = ""
                }
                syncOfflineFallbackOverlay()
            }
        }
    }

    /** Приводит офлайн-заглушку в соответствие с активной вкладкой. */
    private fun syncOfflineFallbackOverlay() {
        if (!::offlineFallbackView.isInitialized)
            return
        val tab = tabs.getOrNull(activeIndex)
        if (tab != null && tab.offlineFallback && !tab.atStartPage && !tab.discarded &&
            tab.webView != null && tab.offlineFallbackUrl.isNotEmpty() && !tab.secureDnsError
        ) {
            offlineFallbackView.show(tab.offlineFallbackUrl)
            offlineFallbackView.visibility = View.VISIBLE
            offlineFallbackView.bringToFront()
            revealBottomBar()
        } else {
            offlineFallbackView.visibility = View.GONE
        }
    }

    /** «Повторить» на офлайн-заглушке: заново открыть недоступный адрес. Если сети всё ещё нет, заглушка вернётся. */
    private fun retryOfflineFallbackLoad() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        val web = tab.webView ?: return
        val url = tab.offlineFallbackUrl.ifEmpty { tab.lastCommittedUrl }
        tab.offlineFallback = false
        tab.offlineFallbackUrl = ""
        offlineProbeGeneration += 1
        syncOfflineFallbackOverlay()
        android.util.Log.i("LadybirdOffline", "retry: url='${url.take(160)}'")
        if (url.isNotEmpty()) {
            tab.pendingNavigationUrl = null
            web.loadURL(url)
        }
    }

    /** Снимает офлайн-заглушку у вкладки (например, перед перезагрузкой из UI). */
    private fun clearOfflineFallback(tab: TabState?) {
        if (tab == null || (!tab.offlineFallback && tab.offlineFallbackUrl.isEmpty()))
            return
        tab.offlineFallback = false
        tab.offlineFallbackUrl = ""
        offlineProbeGeneration += 1
        if (tab === tabs.getOrNull(activeIndex))
            syncOfflineFallbackOverlay()
    }

    /** «Повторить»: перезагрузить текущую вкладку. Если сервер всё ещё недоступен, заглушка вернётся. */
    private fun retrySecureDnsLoad() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        val web = tab.webView ?: return
        // 0.5.10: ручной повтор отключает оставшиеся авто-повторы до следующей ошибки.
        resetDnsAutoRetry("user-retry")
        dnsAutoRetryAttempt = dnsAutoRetryDelaysMs.size
        tab.secureDnsError = false
        tab.secureDnsErrorServer = ""
        syncSecureDnsErrorOverlay()
        android.util.Log.i("LadybirdDns", "Secure DNS kill-switch: «Повторить» — reload '${tab.lastCommittedUrl.take(160)}'")
        web.reload()
    }

    /**
     * «Разрешить системный DNS»: включаем dnsFallbackToSystem в Settings.json и перезапускаем
     * процесс (как «Перезапустить сейчас» в SettingsActivity): движок перечитает настройки,
     * а вкладка с ошибкой поднимется с сохранённого URL.
     */
    private fun allowSystemDnsAndRestart() {
        android.util.Log.i("LadybirdDns", "Secure DNS kill-switch: включаю fallback на системный DNS и перезапускаю браузер")
        EngineSettings.setDnsFallbackEnabled(this, true)
        for (tab in tabs) {
            tab.secureDnsError = false
            tab.secureDnsErrorServer = ""
        }
        syncSecureDnsErrorOverlay()
        // onPause при startActivity может не успеть до killProcess: сохраняем сессию с fsync,
        // чтобы после перезапуска загрузился именно URL, который не открылся.
        saveSessionNow()
        restartCurrentProcess(this)
    }

    /** Перезагрузка текущей вкладки из UI (кнопка в панели, меню): прячем заглушку сразу. */
    private fun reloadCurrentTabFromUi() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        val web = tab.webView ?: return
        // B6e: на офлайн-заглушке reload должен заново открыть недоступный адрес, а не error page.
        if (tab.offlineFallback) {
            clearSecureDnsError(tab)
            retryOfflineFallbackLoad()
            return
        }
        clearSecureDnsError(tab)
        web.reload()
    }

    // ------------------------------------------------------------------
    // Интерфейс
    // ------------------------------------------------------------------

    // Состояние панели навигации держим явно: раньше оно угадывалось по translationY, и во время анимации
    // «спрятана/показана» читалось неверно — панель дёргалась и выезжала через раз.
    private var bottomBarHidden = false
    private var bottomBarScrollAccumulator = 0f
    // Автоскрытие адресной панели по бездействию (идея владельца, 28.12.2026): если пользователь
    // не трогает экран и ничего не скроллит, панель сама уезжает через 6 с — тем же путём, что и
    // после скролла вниз. Возвращается тапом по странице или скроллом вверх. Пока идёт ввод
    // (фокус в адресной строке / клавиатура), открыт трей/меню/попап или страница грузится —
    // не прячем; на стартовой странице с поиском — тоже.
    private val bottomBarIdleHideDelayMs = 6000L
    private val bottomBarIdleHideRunnable = Runnable { maybeHideBottomBarByIdle() }
    private val bottomBarToggleThreshold by lazy { resources.displayMetrics.density * 48f }

    /**
     * Панель навигации сворачивается при прокрутке вниз и возвращается при прокрутке вверх, как в современных
     * мобильных браузерах. Решение принимается по накопленному смещению пальца: одиночное событие на границе
     * порога больше не переключает панель туда-обратно.
     */
    private fun onPageScrolledBy(dy: Float) {
        if (dy == 0f)
            return
        if (bottomBarHidden && dy > 0)
            bottomBarScrollAccumulator = 0f
        if (!bottomBarHidden && dy < 0)
            bottomBarScrollAccumulator = 0f
        bottomBarScrollAccumulator += dy
        if (!bottomBarHidden && bottomBarScrollAccumulator < -bottomBarToggleThreshold) {
            bottomBarScrollAccumulator = 0f
            setBottomBarHidden(true)
        } else if (bottomBarHidden && bottomBarScrollAccumulator > bottomBarToggleThreshold) {
            bottomBarScrollAccumulator = 0f
            setBottomBarHidden(false)
        }
        // Любой скролл — пользователь активен: отсчёт автоскрытия начинается заново (0 — если панель уже скрыта).
        scheduleBottomBarIdleHide()
    }

    private fun setBottomBarHidden(hidden: Boolean) {
        val bar = binding.bottomBar
        if (bar.height == 0)
            return
        // 0.5.10: скрывая панель, сворачиваем и трей; ручку-шеврон syncTrayHandleVisibility прячет.
        if (hidden && trayExpanded) setTrayExpanded(false)
        bottomBarHidden = hidden
        bar.animate().cancel()
        bar.animate().translationY(if (hidden) bar.height.toFloat() else 0f).setDuration(180).start()
        syncTrayHandleVisibility()
    }

    /** Показать панель без анимации спора: например, при загрузке новой страницы или смене вкладки. */
    private fun revealBottomBar() {
        bottomBarScrollAccumulator = 0f
        if (bottomBarHidden)
            setBottomBarHidden(false)
        // Панель видна — запускаем (перезапускаем) отсчёт автоскрытия по бездействию.
        scheduleBottomBarIdleHide()
    }

    private fun cancelBottomBarIdleHide() {
        if (::binding.isInitialized)
            binding.root.removeCallbacks(bottomBarIdleHideRunnable)
    }

    private fun isImeVisible(): Boolean {
        if (!::binding.isInitialized)
            return false
        val insets = binding.root.rootWindowInsets ?: return false
        return insets.isVisible(android.view.WindowInsets.Type.ime())
    }

    /** Почему панель сейчас нельзя спрятать по бездействию ("" — можно). */
    private fun bottomBarIdleBlockReason(): String {
        if (!::binding.isInitialized)
            return "no-binding"
        if (!isAppInForeground || isFinishing || isDestroyed)
            return "background"
        if (bottomBarHidden)
            return "already-hidden"
        if (binding.bottomBar.visibility != View.VISIBLE)
            return "bar-invisible"
        if (binding.bottomBar.height == 0)
            return "bar-zero"
        if (isBrowserFullscreen)
            return "fullscreen"
        // 0.5.10: раскрытый трей, его drag/анимация и палитра — автоскрытие панели ждёт.
        if (trayExpanded || trayDragging || traySettling || trayPaletteOpen || trayPaletteAction != null)
            return "tray"
        if (binding.urlEditText.hasFocus())
            return "url-focus"
        if (isImeVisible())
            return "ime"
        if (extensionPopupOverlay != null || permissionPopup != null)
            return "popup"
        val tab = tabs.getOrNull(activeIndex) ?: return "no-tab"
        if (tab.discarded)
            return "discarded"
        if (tab.atStartPage)
            return "start-page"
        if (tab.webView == null)
            return "no-webview"
        if (tab.isLoading)
            return "loading"
        return ""
    }

    private fun canAutoHideBottomBarByIdle(): Boolean = bottomBarIdleBlockReason().isEmpty()

    /** Перезапускает отсчёт бездействия; если панель скрыта — не планирует. */
    private fun scheduleBottomBarIdleHide() {
        if (!::binding.isInitialized)
            return
        binding.root.removeCallbacks(bottomBarIdleHideRunnable)
        if (bottomBarHidden)
            return
        binding.root.postDelayed(bottomBarIdleHideRunnable, bottomBarIdleHideDelayMs)
    }

    private fun maybeHideBottomBarByIdle() {
        val blocked = bottomBarIdleBlockReason()
        if (blocked.isNotEmpty()) {
            // Условия временно неподходящие (загрузка, клавиатура, трей/меню, фон): проверим ещё раз позже.
            if (::binding.isInitialized && isAppInForeground && !bottomBarHidden && binding.bottomBar.visibility == View.VISIBLE) {
                if (blocked != "tray" && blocked != "url-focus" && blocked != "ime" && blocked != "fullscreen" && blocked != "popup")
                    android.util.Log.i("LBChrome", "BOTTOM-BAR: idle postponed reason=$blocked")
                binding.root.postDelayed(bottomBarIdleHideRunnable, bottomBarIdleHideDelayMs)
            }
            return
        }
        android.util.Log.i("LBChrome", "BOTTOM-BAR: auto-hide idle (delay=${bottomBarIdleHideDelayMs}ms)")
        setBottomBarHidden(true)
    }

    /** Тап по странице: вернуть панель, если она скрыта, иначе просто перезапустить отсчёт бездействия. */
    private fun onPageTappedForBottomBar() {
        if (bottomBarHidden) {
            android.util.Log.i("LBChrome", "BOTTOM-BAR: reveal on page tap")
            revealBottomBar()
        } else {
            scheduleBottomBarIdleHide()
        }
    }

    /** Любое касание/клавиша в окне — пользователь активен: отсчёт бездействия начинается заново. */
    override fun onUserInteraction() {
        super.onUserInteraction()
        if (::binding.isInitialized && !bottomBarHidden)
            scheduleBottomBarIdleHide()
    }

    /**
     * Панель навигации сворачивается при прокрутке вниз и возвращается при прокрутке вверх,
     * как в современных мобильных браузерах.
     */
    /**
     * Индикатор соединения: движок не отдаёт содержимое сайта, пока RequestServer не проверит
     * цепочку сертификатов, поэтому загруженный https — это проверенный https.
     */
    private fun refreshSecurityIndicator() {
        val icon = binding.securityIcon
        val url = tabs.getOrNull(activeIndex)?.lastCommittedUrl.orEmpty()
        val (image, tint, description) = when {
            url.startsWith("https://") -> Triple(R.drawable.ic_lock, palette.accent, getString(R.string.security_secure))
            url.startsWith("http://") -> Triple(R.drawable.ic_warning, 0xFFFFA94D.toInt(), getString(R.string.security_insecure))
            else -> Triple(R.drawable.ic_globe, palette.dim, getString(R.string.security_local))
        }
        icon.setImageResource(image)
        icon.imageTintList = android.content.res.ColorStateList.valueOf(tint)
        icon.contentDescription = description
        icon.setOnClickListener { showSecuritySheet(url, description) }
        refreshPermissionIndicator()
    }

    // Правая часть индикатора: разрешения текущего сайта. Есть активные — пилюля
    // разворачивается и показывает иконку разрешения; нет — сворачивается в круг.
    private fun refreshPermissionIndicator() {
        val webView = tabs.getOrNull(activeIndex)?.webView
        val origin = currentOrigin()
        val granted = if (webView == null || origin == null) emptyList() else sitePermissionsForOrigin(webView, origin)
        val iconRes = permissionIconFor(granted.firstOrNull() ?: "")
        if (granted.isEmpty()) {
            collapseIndicator()
            return
        }
        expandIndicator(iconRes)
    }

    private fun currentOrigin(): String? {
        val url = tabs.getOrNull(activeIndex)?.lastCommittedUrl.orEmpty()
        if (url.isEmpty())
            return null
        return try {
            val uri = java.net.URI(url)
            val scheme = uri.scheme ?: return null
            val host = uri.host ?: return null
            val port = uri.port
            val defaultPort = (scheme == "http" && port == 80) || (scheme == "https" && port == 443)
            when {
                port < 0 || defaultPort -> "$scheme://$host"
                else -> "$scheme://$host:$port"
            }
        } catch (_: Exception) {
            null
        }
    }

    // Разрешения сайта из native-списка: имя разрешения, если доступ выдан.
    private fun sitePermissionsForOrigin(webView: WebView, origin: String): List<String> {
        val names = ArrayList<String>()
        try {
            val array = JSONArray(webView.sitePermissionsJson())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                if (item.optString("origin") != origin)
                    continue
                if (item.optString("decision") == "block" || item.optString("decision") == "embargo")
                    continue
                names.add(item.optString("name"))
            }
        } catch (_: Exception) {
        }
        return names
    }

    private fun permissionIconFor(name: String): Int = when (name) {
        "geolocation" -> R.drawable.ic_perm_location
        "microphone" -> R.drawable.ic_perm_mic
        "camera" -> R.drawable.ic_perm_mic
        "notifications" -> R.drawable.ic_perm_bell
        else -> R.drawable.ic_perm_location
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun expandIndicator(iconRes: Int) {
        val capsule = binding.indicatorCapsule
        val icon = binding.permissionIcon
        icon.setImageResource(iconRes)
        if (indicatorExpanded)
            return
        indicatorExpanded = true
        icon.visibility = android.view.View.VISIBLE
        animateCapsuleWidth(dp(24), dp(44))
        icon.alpha = 0f
        icon.scaleX = 0.5f
        icon.scaleY = 0.5f
        icon.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160L).start()
        capsule.setOnClickListener { showSitePermissionsForCurrentSite() }
        icon.setOnClickListener { showSitePermissionsForCurrentSite() }
    }

    private fun collapseIndicator() {
        if (!indicatorExpanded)
            return
        indicatorExpanded = false
        permissionPulse?.cancel()
        permissionPulse = null
        val icon = binding.permissionIcon
        icon.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f).setDuration(120L).withEndAction {
            if (!indicatorExpanded)
                icon.visibility = android.view.View.GONE
        }.start()
        animateCapsuleWidth(dp(44), dp(24))
    }

    private fun animateCapsuleWidth(from: Int, to: Int) {
        indicatorAnimator?.cancel()
        val capsule = binding.indicatorCapsule
        indicatorAnimator = android.animation.ValueAnimator.ofInt(from, to).apply {
            duration = 180L
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { animator ->
                val width = animator.animatedValue as Int
                capsule.layoutParams = capsule.layoutParams.also { it.width = width }
            }
            start()
        }
    }

    // Пульсация правой иконки, пока пользователь не ответил на запрос.
    private fun startPermissionPulse() {
        permissionPulse?.cancel()
        permissionPulse = android.animation.ObjectAnimator.ofFloat(binding.permissionIcon, "alpha", 1f, 0.35f).apply {
            duration = 520L
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            start()
        }
    }

    // Разрешения только для текущего сайта: тот же список, но отфильтрованный.
    private fun showSitePermissionsForCurrentSite() {
        val origin = currentOrigin() ?: return
        showSitePermissions(origin)
    }

    // ------------------------------------------------------------------
    // B9c: тёмная тема для сайта (per-site force-dark)
    // ------------------------------------------------------------------

    // Хост текущей страницы — ключ per-host настроек движка (host_for_settings(url) = serialized host).
    private fun currentSiteHost(): String? {
        val url = tabs.getOrNull(activeIndex)?.lastCommittedUrl.orEmpty()
        if (!url.startsWith("https://") && !url.startsWith("http://"))
            return null
        return try {
            java.net.URI(url).host?.lowercase()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * B9c: тёмная тема для текущего сайта. Три состояния, как в движке (forceDarkPerHost):
     * «как в настройках» — хоста нет в карте, действует глобальный тумблер; «всегда тёмная» /
     * «всегда светлая» — явное переопределение. Применяется сразу, без перезагрузки страницы:
     * движок перекрашивает активный документ и запоминает выбор для этого хоста (вкладки с тем же
     * хостом тоже обновляются — content_settings_changed рассылается всем ViewImplementation).
     */
    private fun showSiteForceDarkSheet(host: String) {
        val overrides = EngineSettings.forceDarkOverrides(this)
        val current = overrides[host]
        val global = EngineSettings.isForceDarkEnabled(this)
        val items = listOf(
            LucentDialogs.Item(
                getString(R.string.site_force_dark_default),
                subtitle = getString(if (global) R.string.site_force_dark_default_on else R.string.site_force_dark_default_off),
                iconRes = R.drawable.ic_settings,
                checked = current == null,
            ),
            LucentDialogs.Item(getString(R.string.site_force_dark_on), iconRes = R.drawable.ic_dark_mode, checked = current == true),
            LucentDialogs.Item(getString(R.string.site_force_dark_off), iconRes = R.drawable.ic_light_mode, checked = current == false),
            LucentDialogs.Item(getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
        )
        LucentDialogs.sheet(this, getString(R.string.site_force_dark_title), items, body = getString(R.string.site_force_dark_body, host)) { index ->
            when (index) {
                0 -> applySiteForceDark(host, null)
                1 -> applySiteForceDark(host, true)
                2 -> applySiteForceDark(host, false)
            }
        }
    }

    private fun applySiteForceDark(host: String, value: Boolean?) {
        val overrides = LinkedHashMap(EngineSettings.forceDarkOverrides(this))
        if (value == null)
            overrides.remove(host)
        else
            overrides[host] = value
        val applied = EngineSettings.applyForceDark(this, EngineSettings.isForceDarkEnabled(this), overrides)
        val message = if (applied) getString(R.string.site_force_dark_applied) else getString(R.string.settings_dev_restart_hint)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun showSecuritySheet(url: String, description: String) {
        val host = try {
            java.net.URI(url).host ?: url
        } catch (error: Exception) {
            url
        }
        val details = when {
            url.startsWith("https://") ->
                listOf(
                    LucentDialogs.Item(getString(R.string.security_secure), subtitle = host, iconRes = R.drawable.ic_lock),
                    LucentDialogs.Item(getString(R.string.security_cert_ok), subtitle = getString(R.string.security_tls), iconRes = R.drawable.ic_shield_check),
                    LucentDialogs.Item(getString(R.string.action_close), iconRes = R.drawable.ic_close),
                )
            url.startsWith("http://") ->
                listOf(
                    LucentDialogs.Item(getString(R.string.security_insecure), subtitle = host, iconRes = R.drawable.ic_warning),
                    LucentDialogs.Item(getString(R.string.security_http_warning), iconRes = R.drawable.ic_warning, accent = true),
                    LucentDialogs.Item(getString(R.string.action_close), iconRes = R.drawable.ic_close),
                )
            else ->
                listOf(
                    LucentDialogs.Item(description, iconRes = R.drawable.ic_info),
                    LucentDialogs.Item(getString(R.string.action_close), iconRes = R.drawable.ic_close),
                )
        }
        LucentDialogs.sheet(this, getString(R.string.security_title), details) { _ -> }
    }

    private fun showBottomBar() {
        // Явное действие пользователя (фокус адресной строки, смена/создание вкладки) показывает панель:
        // держим флаг скрытия в согласии с фактическим положением, иначе следующий свайп вниз не прячет её.
        bottomBarHidden = false
        bottomBarScrollAccumulator = 0f
        val bar = binding.bottomBar
        if (bar.translationY != 0f)
            bar.animate().translationY(0f).setDuration(150).start()
        syncTrayHandleVisibility()
        scheduleBottomBarIdleHide()
    }

    /**
     * Контекстное меню по долгому нажатию: ссылка, картинка или просто страница.
     * Набор пунктов зависит от того, на что нажали.
     */
    private fun showContextMenu(kind: Int, linkUrl: String, pageUrl: String, selectedText: String) {
        val items = mutableListOf<LucentDialogs.Item>()
        val actions = mutableListOf<() -> Unit>()

        if (linkUrl.isNotEmpty()) {
            items += LucentDialogs.Item(getString(R.string.ctx_open_new_tab), iconRes = R.drawable.ic_plus)
            actions += { openNewTab(linkUrl) }
            items += LucentDialogs.Item(getString(R.string.ctx_copy_link), iconRes = R.drawable.ic_copy)
            actions += { copyToClipboard(linkUrl) }
        }
        if (selectedText.isNotEmpty()) {
            items += LucentDialogs.Item(getString(R.string.ctx_copy_selection), iconRes = R.drawable.ic_copy)
            actions += { copyToClipboard(selectedText) }
            // B7: перевод выделенного на устройстве (ML Kit) — результат в оверлее, DOM не меняется.
            items += LucentDialogs.Item(getString(R.string.translate_menu), iconRes = R.drawable.ic_translate)
            actions += { openTranslation(selectedText) }
        }
        items += LucentDialogs.Item(getString(R.string.ctx_select_all), iconRes = R.drawable.ic_select)
        actions += { view.selectAll() }
        items += LucentDialogs.Item(getString(R.string.ctx_paste), iconRes = R.drawable.ic_paste)
        actions += { tabs.getOrNull(activeIndex)?.webView?.pasteFromClipboard() }
        items += LucentDialogs.Item(getString(R.string.ctx_copy_page_url), iconRes = R.drawable.ic_copy)
        actions += { copyToClipboard(pageUrl) }
        items += LucentDialogs.Item(getString(R.string.action_share), iconRes = R.drawable.ic_share)
        actions += { shareCurrentPage() }
        items += LucentDialogs.Item(getString(R.string.action_reload), iconRes = R.drawable.ic_reload)
        actions += { reloadCurrentTabFromUi() }

        if (items.isEmpty())
            return
        LucentDialogs.sheet(this, null, items) { index ->
            actions.getOrNull(index)?.invoke()
        }
    }

    /** Кладём текст в системный буфер обмена и коротко подтверждаем. */
    private fun copyToClipboard(text: String) {
        if (text.isEmpty()) {
            Toast.makeText(this, getString(R.string.nothing_to_copy), Toast.LENGTH_SHORT).show()
            return
        }
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        manager?.setPrimaryClip(ClipData.newPlainText("Limes", text))
        Toast.makeText(this, getString(R.string.copied), Toast.LENGTH_SHORT).show()
    }

    /**
     * B4: URL текущей страницы для «Поделиться»/«Копировать ссылку». Пусто на стартовой,
     * about:-страницах и когда адреса ещё нет — тогда честно говорим «нечем поделиться».
     */
    private fun shareablePageUrl(): String {
        val tab = tabs.getOrNull(activeIndex) ?: return ""
        if (tab.atStartPage)
            return ""
        val url = tab.lastCommittedUrl.ifEmpty { tab.lastNavigatedUrl }
        return if (url.isEmpty() || url.startsWith("about:")) "" else url
    }

    /**
     * B4: поделиться текущей страницей через системный шер-лист (Intent.ACTION_SEND).
     * Заголовок идёт в EXTRA_SUBJECT и первой строкой EXTRA_TEXT: большинство мессенджеров
     * показывают только текст. На стартовой/пустой странице — тост, без шер-листа с мусором;
     * если шер-листа нет — тост вместо падения.
     */
    private fun shareCurrentPage() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        val url = shareablePageUrl()
        if (url.isEmpty()) {
            Toast.makeText(this, getString(R.string.share_nothing), Toast.LENGTH_SHORT).show()
            return
        }
        val title = tab.pageTitle.replace(Regex("\\s+"), " ").trim()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, if (title.isNotEmpty() && title != url) "$title\n$url" else url)
            if (title.isNotEmpty())
                putExtra(Intent.EXTRA_SUBJECT, title)
        }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.ctx_share_link)))
        } catch (error: android.content.ActivityNotFoundException) {
            android.util.Log.w("Ladybird", "нечем поделиться страницей: ${error.message}")
            Toast.makeText(this, getString(R.string.share_no_app), Toast.LENGTH_SHORT).show()
        }
    }

    /** B4: короткое сообщение о сбое загрузки главного фрейма (штатная error page движка остаётся). */
    private fun showPageLoadFailedToast(failedUrl: String) {
        if (isFinishing || isDestroyed || failedUrl.isEmpty() || failedUrl.startsWith("about:"))
            return
        val target = Uri.parse(failedUrl).host?.takeIf { it.isNotEmpty() }
            ?: failedUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
        if (target.isEmpty())
            return
        Toast.makeText(this, getString(R.string.page_load_failed_toast, target.take(64)), Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------------
    // B7: перевод выделенного текста на устройстве (ML Kit, ru <-> en)
    // ------------------------------------------------------------------

    /** Текущий оверлей перевода; держим, чтобы закрыть в onDestroy (как findDialog). */
    private var translateOverlay: TranslateOverlay? = null

    /**
     * Открыть оверлей перевода для выделенного текста. DOM страницы не меняется:
     * результат показываем поверх (Lucent-шторка), оригинал остаётся как был.
     */
    private fun openTranslation(raw: String) {
        if (isFinishing || isDestroyed) return
        val prepared = TranslateText.prepare(raw)
        if (prepared.text.isEmpty()) {
            Toast.makeText(this, getString(R.string.translate_no_selection), Toast.LENGTH_SHORT).show()
            return
        }
        translateOverlay?.dismiss()
        val overlay = TranslateOverlay(this, prepared.text)
        translateOverlay = overlay
        overlay.show()
    }

    /**
     * Пункт меню «Перевести выделенное»: читаем текущее выделение из страницы через
     * существующий read-only мост evaluateJavascript (PW-138), затем открываем оверлей.
     * Долгое нажатие идёт другим путём: движок сам присылает selectedText в onContextMenu.
     */
    private fun translateSelectionFromDrawer() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        val wv = tab.webView ?: return
        if (tab.discarded || tab.atStartPage) {
            Toast.makeText(this, getString(R.string.translate_no_selection), Toast.LENGTH_SHORT).show()
            return
        }
        wv.evaluateJavascript(TRANSLATE_SELECTION_JS, 1500L) { result ->
            if (tab.webView !== wv || tab.discarded) return@evaluateJavascript
            val selected = if (result.ok) result.value else ""
            if (selected.isBlank()) {
                Toast.makeText(this, getString(R.string.translate_no_selection), Toast.LENGTH_SHORT).show()
                return@evaluateJavascript
            }
            openTranslation(selected)
        }
    }

    /**
     * Поиск по странице: поле ввода и кнопки «дальше/назад».
     * Диалог в стиле Lucent, чтобы не выбиваться из интерфейса.
     */
    // Диалог поиска держим полем, чтобы закрыть его при onDestroy (иначе WindowLeaked и Watcher на мёртвую вкладку).
    private var findDialog: Dialog? = null

    private fun showFindDialog() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        if (isFinishing || isDestroyed)
            return
        findDialog?.dismiss()
        val dialog = Dialog(this, ThemeHelper.sheetThemeRes(this))
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 48, 56, 40)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(palette.sheet)
                cornerRadius = 56f
                setStroke(2, palette.line)
            }
        }
        val title = TextView(this).apply {
            text = getString(R.string.find_title)
            setTextColor(palette.dim)
            textSize = 13f
            letterSpacing = 0.08f
        }
        val field = EditText(this).apply {
            hint = getString(R.string.find_hint)
            setTextColor(palette.text)
            setHintTextColor(palette.dim)
            setBackgroundColor(palette.field)
            setPadding(28, 20, 28, 20)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(palette.field)
                cornerRadius = 28f
            }
            textSize = 16f
            isSingleLine = true
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    tab.webView?.findInPage(s?.toString().orEmpty())
                }
            })
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 24, 0, 0)
        }
        fun actionButton(label: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(palette.accent)
                textSize = 16f
                setPadding(24, 16, 24, 16)
                setOnClickListener { onClick() }
            }
        }
        buttons.addView(actionButton(getString(R.string.find_previous)) { tab.webView?.findPrevious() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        buttons.addView(actionButton(getString(R.string.find_next)) { tab.webView?.findNext() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        buttons.addView(actionButton(getString(R.string.action_close)) { dialog.dismiss() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val status = TextView(this).apply {
            setTextColor(palette.dim)
            textSize = 13f
            setPadding(0, 8, 0, 0)
        }
        findStatusView = status

        content.addView(title)
        content.addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 16 })
        content.addView(status)
        content.addView(buttons)
        dialog.setContentView(content)
        dialog.setOnDismissListener {
            tab.webView?.endFindInPage()
            findStatusView = null
            if (findDialog === dialog)
                findDialog = null
        }
        findDialog = dialog
        dialog.show()
        val width = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        field.requestFocus()
        field.post { hideSoftKeyboard() }
    }

    /** Переключает режим «Версия для ПК» и перезагружает текущую вкладку. */
    private fun toggleDesktopMode() {
        val desktop = !BrowserPrefs.isDesktopMode(this)
        BrowserPrefs.setDesktopMode(this, desktop)
        for (tab in tabs)
            tab.webView?.applyDesktopMode()
        val tab = tabs.getOrNull(activeIndex)
        if (tab != null && tab.lastCommittedUrl.isNotEmpty())
            reloadCurrentTabFromUi()
        android.widget.Toast.makeText(
            this,
            if (desktop) getString(R.string.desktop_enabled) else getString(R.string.mobile_enabled),
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }

    /** Проверка обновлений: тихая при старте, с фидбеком — из настроек. */
    fun checkForUpdates(force: Boolean) {
        Thread({
            val result = UpdateChecker.check(applicationContext, force)
            runOnUiThread {
                val update = result.update
                if (update != null) {
                    showUpdateSheet(update)
                } else if (force) {
                    val message = result.error ?: getString(R.string.update_no_updates, UpdateChecker.currentVersionName(this))
                    android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
                } else if (result.error == null) {
                    // Автопроверка на старте: обновления нет — можно показать «что нового» после установки.
                    maybeShowWhatsNew()
                }
            }
        }, "update-check").start()
    }

    private fun showUpdateSheet(update: UpdateChecker.UpdateInfo) {
        if (isFinishing || isDestroyed)
            return
        val current = UpdateChecker.currentVersionName(this)
        LucentDialogs.changelogSheet(
            this,
            title = getString(R.string.update_available_title, update.versionName),
            subtitle = getString(R.string.update_you_have, current),
            lines = update.changelog,
            primary = getString(R.string.update_download_install),
            later = getString(R.string.update_later),
            onPrimary = { UpdateInstaller.downloadAndInstall(this, update) },
        )
    }

    /**
     * После установки новой версии один раз показываем «что нового». Текст берём из
     * assets/changelog.json (офлайн, к моменту запуска сети может не быть).
     */
    private fun maybeShowWhatsNew() {
        val prefs = getSharedPreferences("update_checker", MODE_PRIVATE)
        val shown = prefs.getLong("whats_new_version_code", 0L)
        val current = UpdateChecker.currentVersionCode(this)
        if (current <= 0L || shown >= current)
            return
        prefs.edit().putLong("whats_new_version_code", current).apply()
        val lines = loadBundledChangelog(current)
        if (lines.isEmpty())
            return
        val version = UpdateChecker.currentVersionName(this)
        binding.root.postDelayed({
            if (isFinishing || isDestroyed)
                return@postDelayed
            LucentDialogs.changelogSheet(
                this,
                title = getString(R.string.update_changelog_title, version),
                subtitle = null,
                lines = lines,
                primary = null,
                later = getString(R.string.update_close),
            )
        }, 1200)
    }

    private fun loadBundledChangelog(versionCode: Long): List<String> {
        return try {
            val json = assets.open("changelog.json").bufferedReader().use { it.readText() }
            val all = org.json.JSONObject(json)
            val entry = all.optJSONObject(versionCode.toString()) ?: return emptyList()
            val language = resources.configuration.locales[0].language
            val array = entry.optJSONArray(if (language == "ru") "ru" else "en")
                ?: entry.optJSONArray("en") ?: entry.optJSONArray("ru")
                ?: return emptyList()
            (0 until array.length()).mapNotNull { array.optString(it).takeIf { line -> line.isNotBlank() } }
        } catch (error: Exception) {
            emptyList()
        }
    }

    private val watchdogHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val watchdogRunnable = object : Runnable {
        override fun run() {
            checkHungTab()
            // Пока движок не объявил свою сессию (простое видео/аудио без MediaSession API),
            // поднимаем системную сессию по факту играющего аудиопотока — иначе на локскрине
            // нет ни уведомления, ни управления, и dumpsys media_session нас не видит.
            val audio = getSystemService(AUDIO_SERVICE) as? AudioManager
            android.util.Log.i("LadybirdMedia", "watchdog isMusicActive=${audio?.isMusicActive == true}, engineSession=${MediaSessionBridge.hasEngineSession()}")
            MediaSessionBridge.syncFromAudio(audio)
            watchdogHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
        }
    }

    /** Вкладка грузится слишком долго без событий — предлагаем перезагрузить именно её. */
    private fun checkHungTab() {
        if (isFinishing || isDestroyed)
            return
        val tab = tabs.getOrNull(activeIndex) ?: return
        if (!tab.isLoading || tab.hangSheetShown)
            return
        if (System.currentTimeMillis() - tab.lastActivityAt < HANG_TIMEOUT_MS)
            return
        tab.hangSheetShown = true
        tab.hangSheetActive = true
        LucentDialogs.sheet(
            this,
            getString(R.string.hang_title),
            listOf(
                LucentDialogs.Item(getString(R.string.hang_reload), iconRes = R.drawable.ic_refresh, accent = true),
                LucentDialogs.Item(getString(R.string.hang_wait), iconRes = R.drawable.ic_timer),
            ),
        ) { index ->
            tab.hangSheetActive = false
            if (index == 0) {
                restartTab(tab)
            } else {
                // «Подождать» — продлеваем окно и не спрашиваем снова до завершения загрузки.
                tab.lastActivityAt = System.currentTimeMillis()
            }
        }
    }

    /** Перезапуск одной вкладки: закрываем и открываем тот же адрес заново. */
    private fun restartTab(tab: TabState) {
        val url = tab.lastCommittedUrl.ifEmpty { tab.lastNavigatedUrl }
        val index = tabs.indexOf(tab)
        if (index < 0)
            return
        closeTab(index, openReplacement = false)
        if (tabs.isEmpty())
            openNewTab(url)
        else if (url.isNotEmpty())
            openNewTab(url)
    }

    /** Вход в приватный режим — новая вкладка-инкогнито; выход — закрыть приватную вкладку. */
    private fun togglePrivateMode() {
        val tab = tabs.getOrNull(activeIndex)
        if (tab?.isPrivate == true) {
            // «Выйти из инкогнито»: если приватная вкладка последняя — открываем обычную стартовую
            // (а не приватную, как при простом закрытии последней вкладки).
            closeTab(activeIndex, openReplacement = false)
            if (tabs.isEmpty())
                openNewTab()
            return
        }
        openNewTab(private = true)
        android.widget.Toast.makeText(this, getString(R.string.private_mode_toast), android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun currentPageUrl(): String {
        val tab = tabs.getOrNull(activeIndex) ?: return ""
        return tab.lastCommittedUrl.takeIf { it.isNotEmpty() } ?: tab.lastNavigatedUrl
    }

    private fun toggleBookmark() {
        val url = currentPageUrl()
        if (url.isEmpty() || !url.startsWith("http")) {
            android.widget.Toast.makeText(this, getString(R.string.bookmark_need_page), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val host = try {
            java.net.URI(url).host ?: url
        } catch (_: Exception) {
            url
        }
        val added = bookmarksStore.toggle(url, host)
        android.widget.Toast.makeText(
            this,
            if (added) getString(R.string.bookmark_added) else getString(R.string.bookmark_removed),
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }

    private fun showBookmarksDialog() {
        val items = bookmarksStore.all()
        // B5: пустой список — сразу экран закладок с импортом файла (раньше был только тост).
        if (items.isEmpty()) {
            startActivity(android.content.Intent(this, BookmarksActivity::class.java))
            return
        }
        val dialogItems = items.map { tablet ->
            LucentDialogs.Item(
                title = tablet.title,
                subtitle = tablet.url,
                bitmap = faviconFor(tablet.url),
                iconRes = R.drawable.ic_bookmark,
            )
        }.toMutableList()
        // B5: последним пунктом — вход на экран импорта/экспорта закладок (файл на устройстве).
        dialogItems.add(
            LucentDialogs.Item(
                title = getString(R.string.bookmarks_manage_entry),
                subtitle = getString(R.string.bookmarks_manage_entry_sub),
                iconRes = R.drawable.ic_upload,
            )
        )
        LucentDialogs.sheet(
            this,
            getString(R.string.menu_bookmarks),
            dialogItems,
            onLongPick = { index ->
                val bookmark = items.getOrNull(index) ?: return@sheet
                LucentDialogs.confirm(
                    this,
                    getString(R.string.bookmark_delete_title),
                    bookmark.url,
                    getString(R.string.action_delete),
                ) {
                    bookmarksStore.remove(bookmark.url)
                }
            },
        ) { index ->
            if (index >= items.size) {
                startActivity(android.content.Intent(this, BookmarksActivity::class.java))
                return@sheet
            }
            val bookmark = items.getOrNull(index) ?: return@sheet
            navigateToUserInput(bookmark.url)
        }
    }

    // ------------------------------------------------------------------
    // 0.5.10: нижний трей действий (ActionsTrayView + TrayPaletteView + шеврон).
    // Порт LBA-хуков 0.5.10: refreshTraySlots, drag/expand, settle, палитра,
    // назначение слотов, выполнение действий, автоскрытие нижней панели.
    // ------------------------------------------------------------------

    private var trayExpanded = false
    private var trayPaletteOpen = false
    private var trayPaletteAction: String? = null
    private var pendingOpenTrayPalette = false
    private var trayPalette: TrayPaletteView? = null
    private var trayDragging = false
    private var traySettling = false
    private var traySettleToOpen = false
    private var trayDragStartExpanded = false
    private var trayDragProgress = 0f
    private var trayDragDownY = 0f
    private var trayDragLastY = 0f
    private var trayDragLastT = 0L
    private var trayDragSpeedY = 0f
    private var trayDragSamples = 0
    private var trayDragVelocity: android.view.VelocityTracker? = null
    private val trayDragTouchSlop: Int by lazy { android.view.ViewConfiguration.get(this).scaledTouchSlop }
    private val trayHeightPx: Int get() = dp(57)

    private fun setupTray() {
        val tray = binding.actionsTray
        tray.onSlotTap = { index, action -> onTraySlotTap(index, action) }
        tray.onAssign = { index, action -> assignTraySlot(index, action) }
        tray.onSettingsTap = { if (trayPaletteOpen) closeTrayPalette() else openTrayPalette() }
        binding.trayHandle.setOnClickListener { setTrayExpanded(!trayExpanded) }
        TrayStyleE.applyHandle(binding.trayHandle)
        setupTrayHandleDrag()
        val palette = TrayPaletteView(this)
        trayPalette = palette
        palette.onTileTap = { action ->
            trayPaletteAction = action
            trayPalette?.setSelected(action)
            android.util.Log.i("LadybirdTray", "palette select=$action")
        }
        palette.onDismiss = { closeTrayPalette() }
        palette.visibility = View.GONE
        // Палитра — перед ручкой трея, но ПОД боковым меню (оно добавляется последним).
        binding.root.addView(palette, binding.root.indexOfChild(binding.trayHandle))
        binding.bottomBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateTrayLayout() }
        binding.bottomBar.post { refreshTraySlots() }
        if (intent?.getBooleanExtra(EXTRA_OPEN_TRAY_PALETTE, false) == true) {
            intent.removeExtra(EXTRA_OPEN_TRAY_PALETTE)
            pendingOpenTrayPalette = true
        }
    }

    private fun refreshTraySlots() {
        if (!::binding.isInitialized) return
        val actions = BrowserPrefs.trayActions(this)
        binding.actionsTray.setSlots(actions)
        binding.actionsTray.visibility = if (trayExpanded) View.VISIBLE else View.GONE
        syncTrayHandleVisibility()
        refreshTraySlotStates()
        updateTrayLayout()
        binding.bottomBar.post { updateTrayLayout() }
        android.util.Log.i("LadybirdTray", "refreshTraySlots: actions=$actions expanded=$trayExpanded palette=$trayPaletteOpen")
    }

    private fun setupTrayHandleDrag() {
        binding.trayHandle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> onTrayHandleDown(event)
                android.view.MotionEvent.ACTION_UP -> onTrayHandleUp(event)
                android.view.MotionEvent.ACTION_MOVE -> onTrayHandleMove(event)
                android.view.MotionEvent.ACTION_CANCEL -> onTrayHandleCancel()
                else -> false
            }
        }
    }

    private fun onTrayHandleDown(event: android.view.MotionEvent): Boolean {
        if (!::binding.isInitialized) return false
        if (browserDrawer?.isOpen == true || extensionPopupOverlay != null || tabSwitcher?.isOpenNow == true) return false
        if (traySettling) finalizeTraySettle()
        val expanded = trayExpanded
        trayDragStartExpanded = expanded
        trayDragProgress = if (expanded) 1f else 0f
        trayDragDownY = event.rawY
        trayDragLastY = event.rawY
        trayDragLastT = event.eventTime
        trayDragSpeedY = 0f
        trayDragSamples = 0
        trayDragging = false
        val vt = trayDragVelocity ?: android.view.VelocityTracker.obtain().also { trayDragVelocity = it }
        vt.clear()
        vt.addMovement(event)
        return true
    }

    private fun onTrayHandleMove(event: android.view.MotionEvent): Boolean {
        trayDragVelocity?.addMovement(event)
        sampleTrayDragSpeed(event)
        val rawDy = event.rawY - trayDragDownY
        if (!trayDragging) {
            if (kotlin.math.abs(rawDy) <= trayDragTouchSlop) return true
            beginTrayDrag()
        }
        if (trayDragging) {
            val p = ((if (trayDragStartExpanded) 1f else 0f) + (-rawDy / trayHeightPx)).coerceIn(0f, 1f)
            trayDragProgress = p
            applyTrayDragProgress(p)
        }
        return true
    }

    private fun sampleTrayDragSpeed(event: android.view.MotionEvent) {
        val time = event.eventTime
        val dt = time - trayDragLastT
        if (dt < 8) return
        var v = ((event.rawY - trayDragLastY) / dt) * 1000f
        if (trayDragSamples > 0) v = v * 0.6f + trayDragSpeedY * 0.4f
        trayDragSpeedY = v
        trayDragSamples++
        trayDragLastY = event.rawY
        trayDragLastT = time
    }

    private fun onTrayHandleUp(event: android.view.MotionEvent): Boolean {
        val vt = trayDragVelocity
        vt?.addMovement(event)
        vt?.computeCurrentVelocity(1000)
        var yVelocity = vt?.yVelocity ?: 0f
        vt?.recycle()
        trayDragVelocity = null
        sampleTrayDragSpeed(event)
        if (trayDragSamples > 0) yVelocity = trayDragSpeedY
        if (!trayDragging) {
            binding.trayHandle.performClick()
            return true
        }
        val limit = dp(350)
        val open = yVelocity < -limit || (yVelocity <= limit && trayDragProgress >= 0.45f)
        android.util.Log.i(
            "LadybirdTray",
            "drag end p=${String.format(java.util.Locale.US, "%.2f", trayDragProgress)} vy=${yVelocity.toInt()} -> ${if (open) "open" else "close"}",
        )
        settleTrayDrag(open)
        return true
    }

    private fun onTrayHandleCancel(): Boolean {
        trayDragVelocity?.recycle()
        trayDragVelocity = null
        if (!trayDragging) return true
        settleTrayDrag(trayDragStartExpanded)
        android.util.Log.i("LadybirdTray", "drag cancel -> return to ${if (trayDragStartExpanded) "expanded" else "collapsed"}")
        return true
    }

    private fun beginTrayDrag() {
        if (!::binding.isInitialized) return
        if (trayPaletteOpen) closeTrayPalette()
        trayDragging = true
        traySettling = false
        val tray = binding.actionsTray
        (tray.parent as? android.view.ViewGroup)?.removeView(tray)
        val lp = android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            trayHeightPx,
            android.view.Gravity.BOTTOM,
        )
        lp.bottomMargin = dp(60)
        tray.layoutParams = lp
        binding.root.addView(tray, 1)
        tray.visibility = View.VISIBLE
        tray.alpha = 1f
        binding.trayHandle.animate().cancel()
        tray.animate().cancel()
        applyTrayDragProgress(trayDragProgress)
        android.util.Log.i("LadybirdTray", "drag begin from=${if (trayDragStartExpanded) "expanded" else "collapsed"}")
    }

    private fun applyTrayDragProgress(p: Float) {
        val h = trayHeightPx.toFloat()
        binding.actionsTray.translationY = (1f - p) * h
        binding.trayHandle.translationY = if (!trayDragStartExpanded) -p * h else (1f - p) * h
    }

    private fun settleTrayDrag(open: Boolean) {
        if (!::binding.isInitialized) return
        trayDragging = false
        traySettling = true
        traySettleToOpen = open
        val tray = binding.actionsTray
        val h = trayHeightPx.toFloat()
        val rlp = binding.readerBar.layoutParams
        if (rlp is android.widget.FrameLayout.LayoutParams) {
            val target = dp(60) + (if (open) trayHeightPx else 0) + dp(16)
            if (rlp.bottomMargin != target) {
                rlp.bottomMargin = target
                binding.readerBar.layoutParams = rlp
            }
        }
        var handleTo = 0f
        val trayTo = if (open) 0f else h
        if (trayDragStartExpanded) {
            if (!open) handleTo = h
        } else if (open) {
            handleTo = -h
        }
        tray.animate().cancel()
        binding.trayHandle.animate().cancel()
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {
            tray.translationY = trayTo
            binding.trayHandle.translationY = handleTo
            finalizeTraySettle()
            return
        }
        val decel = android.view.animation.DecelerateInterpolator()
        tray.animate().translationY(trayTo).setDuration(170L).setInterpolator(decel).start()
        binding.trayHandle.animate().translationY(handleTo).setDuration(170L).setInterpolator(decel)
            .withEndAction { runOnUiThread { finalizeTraySettle() } }.start()
    }

    private fun finalizeTraySettle() {
        if (!::binding.isInitialized || !traySettling) return
        traySettling = false
        val open = traySettleToOpen
        val tray = binding.actionsTray
        tray.animate().cancel()
        binding.trayHandle.animate().cancel()
        tray.translationY = 0f
        binding.trayHandle.translationY = 0f
        (tray.parent as? android.view.ViewGroup)?.removeView(tray)
        binding.bottomBar.addView(
            tray, 0,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, trayHeightPx),
        )
        tray.visibility = if (open) View.VISIBLE else View.GONE
        tray.alpha = 1f
        trayExpanded = open
        binding.trayHandle.rotation = if (open) 180f else 0f
        binding.trayHandle.contentDescription =
            getString(if (open) R.string.tray_handle_expanded else R.string.tray_handle_collapsed)
        if (open) refreshTraySlotStates()
        binding.bottomBar.post { updateTrayLayout() }
        android.util.Log.i("LadybirdTray", "drag settle finalized open=$open")
    }

    /** 0.5.10: ручка-шеврон видна, только когда панель на месте и её не перекрывают меню/попап. */
    private fun syncTrayHandleVisibility() {
        if (!::binding.isInitialized) return
        val drawerShown = browserDrawer?.let { it.isOpen || it.visibility == View.VISIBLE } == true
        val popupShown = extensionPopupOverlay != null
        val switcherShown = tabSwitcher?.isOpenNow == true
        val visible = !bottomBarHidden && binding.bottomBar.visibility == View.VISIBLE && !drawerShown && !popupShown && !switcherShown
        binding.trayHandle.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun setTrayExpanded(expanded: Boolean) {
        if (!::binding.isInitialized || trayDragging || traySettling || trayExpanded == expanded) return
        if (!expanded) closeTrayPalette()
        trayExpanded = expanded
        binding.actionsTray.visibility = if (expanded) View.VISIBLE else View.GONE
        binding.trayHandle.rotation = if (expanded) 180f else 0f
        binding.trayHandle.contentDescription =
            getString(if (expanded) R.string.tray_handle_expanded else R.string.tray_handle_collapsed)
        if (expanded) {
            showBottomBar()
            refreshTraySlotStates()
            binding.actionsTray.alpha = 0f
            binding.actionsTray.animate().alpha(1f).setDuration(150L).start()
        } else {
            binding.actionsTray.animate().cancel()
            binding.actionsTray.alpha = 1f
        }
        updateTrayLayout()
        binding.bottomBar.post { updateTrayLayout() }
        android.util.Log.i("LadybirdTray", "tray expanded=$expanded")
    }

    private fun refreshTraySlotStates() {
        if (!::binding.isInitialized) return
        val actions = BrowserPrefs.trayActions(this)
        val tab = tabs.getOrNull(activeIndex)
        val web = tab?.webView
        val canBack = web != null && (web.canGoBack() || (tab != null && !tab.atStartPage))
        val canForward = web != null && web.canGoForward()
        for (i in 0 until 4) {
            val action = actions.getOrNull(i)
            val enabled = when (action) {
                BrowserPrefs.TRAY_ACTION_BACK -> canBack
                BrowserPrefs.TRAY_ACTION_FORWARD -> canForward
                else -> true
            }
            binding.actionsTray.setSlotEnabled(i, enabled)
        }
    }

    private fun updateTrayLayout() {
        if (!::binding.isInitialized || trayDragging || traySettling) return
        val height = binding.bottomBar.height
        if (height <= 0) return
        val handle = binding.trayHandle
        val handleHeight = if (handle.height > 0) handle.height else dp(48)
        val hlp = handle.layoutParams
        if (hlp is android.widget.FrameLayout.LayoutParams) {
            val target = height - handleHeight / 2
            if (hlp.bottomMargin != target) {
                hlp.bottomMargin = target
                handle.layoutParams = hlp
            }
        }
        val wlp = binding.webViewContainer.layoutParams
        if (wlp is android.widget.FrameLayout.LayoutParams && wlp.bottomMargin != 0) {
            wlp.bottomMargin = 0
            binding.webViewContainer.layoutParams = wlp
        }
        val palette = trayPalette
        if (palette != null) {
            val plp = palette.layoutParams
            if (plp is android.widget.FrameLayout.LayoutParams) {
                val target = if (trayPaletteOpen) height else 0
                if (plp.bottomMargin != target) {
                    plp.bottomMargin = target
                    palette.layoutParams = plp
                }
            }
        }
        val readerTarget = (if (trayExpanded) height else dp(60)) + dp(16)
        val rlp = binding.readerBar.layoutParams
        if (rlp is android.widget.FrameLayout.LayoutParams && rlp.bottomMargin != readerTarget) {
            rlp.bottomMargin = readerTarget
            binding.readerBar.layoutParams = rlp
        }
    }

    private fun openTrayPalette() {
        if (!::binding.isInitialized) return
        val palette = trayPalette ?: return
        if (!trayExpanded) setTrayExpanded(true)
        trayPaletteOpen = true
        trayPaletteAction = null
        palette.setSelected(null)
        binding.actionsTray.setEditing(true)
        palette.visibility = View.VISIBLE
        palette.bringToFront()
        binding.trayHandle.bringToFront()
        updateTrayLayout()
        binding.bottomBar.post { updateTrayLayout() }
        android.util.Log.i("LadybirdTray", "palette open")
    }

    private fun closeTrayPalette() {
        val palette = trayPalette ?: return
        if (!::binding.isInitialized || !trayPaletteOpen) return
        trayPaletteOpen = false
        trayPaletteAction = null
        palette.visibility = View.GONE
        binding.actionsTray.setEditing(false)
        updateTrayLayout()
        binding.bottomBar.post { updateTrayLayout() }
        android.util.Log.i("LadybirdTray", "palette close")
    }

    private fun onTraySlotTap(slotIndex: Int, action: String) {
        if (trayPaletteOpen) {
            val selected = trayPaletteAction
            if (selected != null) {
                assignTraySlot(slotIndex, selected)
                return
            }
            Toast.makeText(this, getString(R.string.tray_palette_pick_hint), Toast.LENGTH_SHORT).show()
            return
        }
        if (action == BrowserPrefs.TRAY_ACTION_NONE) {
            openTrayPalette()
        } else {
            performTrayAction(action)
        }
    }

    private fun assignTraySlot(slotIndex: Int, action: String) {
        if (slotIndex !in 0 until 4) return
        val slot = slotIndex + 1
        BrowserPrefs.setTrayAction(this, slot, action)
        android.util.Log.i("LadybirdTray", "assign slot=$slot action=$action")
        refreshTraySlots()
        closeTrayPalette()
        refreshTraySlotStates()
        updateTrayLayout()
        binding.bottomBar.post { updateTrayLayout() }
    }

    private fun performTrayAction(action: String) {
        android.util.Log.i("LadybirdTray", "tray action=$action")
        setTrayExpanded(false)
        val tab = tabs.getOrNull(activeIndex)
        when (action) {
            BrowserPrefs.TRAY_ACTION_READER -> if (tab != null) {
                if (!tab.readerActive) startReaderMode() else exitReaderMode()
            }
            BrowserPrefs.TRAY_ACTION_RELOAD -> reloadCurrentTabFromUi()
            BrowserPrefs.TRAY_ACTION_FORWARD -> tab?.webView?.let { if (it.canGoForward()) it.goForward() }
            BrowserPrefs.TRAY_ACTION_NEW_PRIVATE_TAB -> openNewTab(private = true)
            BrowserPrefs.TRAY_ACTION_BACK -> {
                val web = tab?.webView
                if (tab != null && web != null) {
                    if (tab.readerActive) {
                        exitReaderMode()
                    } else if (web.canGoBack()) {
                        clearSecureDnsError(tab)
                        web.goBack()
                    } else if (!tab.atStartPage) {
                        showStartPage(tab)
                    }
                }
            }
            BrowserPrefs.TRAY_ACTION_FIND_IN_PAGE -> showFindDialog()
            BrowserPrefs.TRAY_ACTION_SHARE -> shareCurrentPage()
            BrowserPrefs.TRAY_ACTION_HISTORY -> showHistoryDialog()
            BrowserPrefs.TRAY_ACTION_DOWNLOADS -> showDownloads()
            BrowserPrefs.TRAY_ACTION_NEW_TAB -> openNewTab()
            BrowserPrefs.TRAY_ACTION_BOOKMARKS -> showBookmarksDialog()
        }
    }

    /**
     * UX 0.5.6: «старое меню» 4×5 — нижняя шторка с сеткой плиток (порт openBrowserDrawer из 0.5.10).
     *
     * 4 ряда по 5 плиток в базовом наборе:
     *   1) New, Private, History, Bookmarks, Downloads
     *   2) Reload, Find, Share, Bookmark/Remove, Copy
     *   3) Paste, Home, [Reader], Mobile/Desktop, Translate
     *   4) [Install], Permissions, [Dark theme], Tests, Settings
     *  5-й ряд — только когда есть: Forward (если canGoForward), Zoom (если масштаб ≠ 100%).
     * Reader — на http(s)-странице; Install — не в приватной вкладке; Dark theme — если есть хост.
     * Состав, подписи и акценты считаются заново при каждом открытии. Тап: закрыть шторку → действие.
     */
    private fun openBrowserDrawer() {
        val drawer = browserDrawer ?: return
        if (drawer.isOpen)
            return
        val tab = tabs.getOrNull(activeIndex)
        val isPrivate = tab?.isPrivate == true
        val lastCommittedUrl = tab?.lastCommittedUrl.orEmpty()
        // «Режим чтения» — только на применимой http(s)-странице (не стартовая, не идёт
        // извлечение, читалка не открыта) — условие 0.5.10 один в один.
        val readerApplicable = tab != null && tab.webView != null && !tab.atStartPage && !tab.readerBusy &&
            !tab.readerActive && (lastCommittedUrl.startsWith("https://") || lastCommittedUrl.startsWith("http://"))
        val webView = tab?.webView
        val zoomPercent = webView?.zoomPercent ?: 100
        val siteHost = currentSiteHost()

        fun tile(
            title: String,
            iconRes: Int,
            description: String? = null,
            enabled: Boolean = true,
            accent: Boolean = false,
            action: () -> Unit,
        ) = BrowserDrawer.Tile(title, iconRes, description, enabled, accent, action)

        // Ряд 1: вкладки и данные.
        val row1 = listOf(
            tile(getString(R.string.grid_new), R.drawable.ic_plus, getString(R.string.menu_new_tab)) { openNewTab() },
            tile(
                getString(R.string.grid_private),
                R.drawable.ic_incognito,
                getString(if (isPrivate) R.string.private_mode_exit else R.string.private_mode_enter),
            ) { togglePrivateMode() },
            tile(getString(R.string.grid_history), R.drawable.ic_history, getString(R.string.menu_history)) { showHistoryDialog() },
            tile(getString(R.string.grid_bookmarks), R.drawable.ic_bookmarks, getString(R.string.menu_bookmarks)) { showBookmarksDialog() },
            tile(getString(R.string.grid_downloads), R.drawable.ic_download, getString(R.string.menu_downloads)) { showDownloads() },
        )

        // Ряд 2: действия со страницей. «Убрать»/«В закладки» — акцентная плитка, как в 0.5.10.
        val bookmarked = bookmarksStore.isBookmarked(currentPageUrl())
        val row2 = listOf(
            tile(getString(R.string.grid_reload), R.drawable.ic_reload, getString(R.string.action_reload)) { reloadCurrentTabFromUi() },
            tile(getString(R.string.grid_find), R.drawable.ic_find_in_page, getString(R.string.menu_find)) { showFindDialog() },
            tile(getString(R.string.grid_share), R.drawable.ic_share, getString(R.string.action_share)) { shareCurrentPage() },
            tile(
                getString(if (bookmarked) R.string.grid_bookmark_remove else R.string.grid_bookmark_add),
                R.drawable.ic_bookmark,
                getString(if (bookmarked) R.string.menu_bookmark_remove else R.string.menu_bookmark_add),
                accent = bookmarked,
            ) { toggleBookmark() },
            tile(getString(R.string.grid_copy), R.drawable.ic_copy, getString(R.string.ctx_copy_page_url)) {
                copyToClipboard(shareablePageUrl())
            },
        )

        // Ряд 3: навигация и режимы. Reader — условно.
        val row3 = mutableListOf(
            tile(getString(R.string.grid_paste), R.drawable.ic_paste, getString(R.string.ctx_paste)) {
                tabs.getOrNull(activeIndex)?.webView?.pasteFromClipboard()
            },
            tile(getString(R.string.grid_home), R.drawable.ic_home, getString(R.string.menu_home)) { goToStartPageInCurrentTab() },
        )
        if (readerApplicable) {
            row3.add(tile(getString(R.string.grid_reader), R.drawable.ic_article, getString(R.string.menu_reader_mode)) { startReaderMode() })
        }
        val desktop = BrowserPrefs.isDesktopMode(this)
        row3.add(
            tile(
                getString(if (desktop) R.string.grid_mobile else R.string.grid_desktop),
                if (desktop) R.drawable.ic_smartphone else R.drawable.ic_desktop,
                getString(if (desktop) R.string.menu_mobile_site else R.string.menu_desktop_site),
            ) { toggleDesktopMode() },
        )
        row3.add(tile(getString(R.string.grid_translate), R.drawable.ic_translate, getString(R.string.translate_menu)) { translateSelectionFromDrawer() })

        // Ряд 4: установка (условно), сайт, тесты, настройки.
        val row4 = mutableListOf<BrowserDrawer.Tile>()
        if (tab != null && !tab.isPrivate && tab.webView != null) {
            row4.add(
                tile(
                    getString(R.string.grid_install),
                    pwaInstallMenuIcon(tab),
                    pwaInstallMenuTitle(tab),
                ) { onPwaInstallAction() },
            )
        }
        row4.add(tile(getString(R.string.grid_permissions), R.drawable.ic_permissions, getString(R.string.menu_site_permissions)) { showSitePermissions() })
        if (siteHost != null) {
            row4.add(tile(getString(R.string.grid_dark_theme), R.drawable.ic_dark_mode, getString(R.string.menu_site_force_dark)) { showSiteForceDarkSheet(siteHost) })
        }
        row4.add(tile(getString(R.string.grid_tests), R.drawable.ic_article, getString(R.string.menu_benchmarks)) {
            openNewTab("https://tenlux.tech/limes/lab/")
        })
        row4.add(tile(getString(R.string.grid_settings), R.drawable.ic_settings, getString(R.string.menu_settings)) {
            startActivity(android.content.Intent(this, SettingsActivity::class.java))
        })

        // 5-й ряд: только условные плитки — «Вперёд» и текущий масштаб (если ≠ 100%).
        val row5 = mutableListOf<BrowserDrawer.Tile>()
        if (tab != null && tab.canGoForward) {
            row5.add(tile(getString(R.string.grid_forward), R.drawable.ic_forward, getString(R.string.action_forward)) {
                clearSecureDnsError(tabs.getOrNull(activeIndex))
                view.goForward()
            })
        }
        if (webView != null && zoomPercent != 100) {
            row5.add(tile(getString(R.string.grid_zoom), R.drawable.ic_search, getString(R.string.drawer_section_zoom, zoomPercent)) {
                showZoomTileSheet(webView, zoomPercent)
            })
        }

        val rows = mutableListOf(row1, row2, row3, row4)
        if (row5.isNotEmpty())
            rows.add(row5)
        drawer.openGrid(rows)
        // 0.5.10: пока открыт меню-оверлей, ручка трея скрыта (вернёт onDismissed).
        syncTrayHandleVisibility()
    }

    /**
     * UX 0.5.6: шторка масштаба из плитки «Zoom» (порт showZoomTileSheet 0.5.10).
     * Три пункта: +10%, −10% и сброс к 100%; доступность — по canZoomIn/canZoomOut и текущему проценту.
     */
    private fun showZoomTileSheet(webView: WebView, percent: Int) {
        val items = listOf(
            LucentDialogs.Item(
                title = getString(R.string.menu_zoom_in),
                iconRes = R.drawable.ic_plus,
                enabled = webView.canZoomIn,
            ),
            LucentDialogs.Item(
                title = getString(R.string.menu_zoom_out),
                iconRes = R.drawable.ic_minus,
                enabled = webView.canZoomOut,
            ),
            LucentDialogs.Item(
                title = getString(R.string.menu_zoom_reset),
                iconRes = R.drawable.ic_refresh,
                enabled = percent != 100,
            ),
        )
        LucentDialogs.sheet(this, getString(R.string.drawer_section_zoom, percent), items) { index ->
            when (index) {
                0 -> webView.zoomIn()
                1 -> webView.zoomOut()
                else -> webView.resetPageZoom()
            }
        }
    }

    // ------------------------------------------------------------------
    // B6b: установка PWA («Установить приложение») и ярлык на главный экран
    // ------------------------------------------------------------------

    /** Подпись пункта меню: установлено → «На главном экране»; ok+installable → «Установить приложение»; иначе ярлык. */
    private fun pwaInstallMenuTitle(tab: TabState): String {
        val url = currentPageUrl()
        if (url.isNotEmpty() && PinnedSitesStore(this).isInstalled(url))
            return getString(R.string.menu_pwa_installed)
        val manifest = PwaManifest.parse(tab.manifestJson.ifEmpty { tab.webView?.currentWebAppManifestJson().orEmpty() })
        return getString(if (manifest.effectivelyInstallable) R.string.menu_pwa_install else R.string.menu_pwa_add_shortcut)
    }

    private fun pwaInstallMenuIcon(tab: TabState): Int {
        val url = currentPageUrl()
        val installed = url.isNotEmpty() && PinnedSitesStore(this).isInstalled(url)
        return if (installed) R.drawable.ic_check_circle else R.drawable.ic_install
    }

    /**
     * Тап по «Установить приложение»/«Добавить на главный экран».
     * Приватная вкладка — отказ (private guard). Свежий ok-манифест уже есть → шторка сразу.
     * Иначе force-переопрос моста B6a и ожидание колбэка до 3.5 с; нет ответа — как «манифеста нет»
     * (ярлык на обычную вкладку, без обещаний standalone).
     */
    private fun onPwaInstallAction() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        val url = currentPageUrl()
        if (tab.isPrivate) {
            Toast.makeText(this, getString(R.string.pwa_private_guard), Toast.LENGTH_SHORT).show()
            return
        }
        if (tab.atStartPage || tab.webView == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
            Toast.makeText(this, getString(R.string.pwa_need_web_page), Toast.LENGTH_SHORT).show()
            return
        }
        val wv = tab.webView ?: return
        val cached = PwaManifest.parse(wv.currentWebAppManifestJson().ifEmpty { tab.manifestJson })
        if (cached.isOk) {
            showPwaInstallSheet(cached, url, tab)
            return
        }
        pendingPwaInstall = PendingPwaInstall(wv, url, tab)
        Toast.makeText(this, getString(R.string.pwa_checking_manifest), Toast.LENGTH_SHORT).show()
        binding.root.removeCallbacks(pwaInstallTimeoutRunnable)
        binding.root.postDelayed(pwaInstallTimeoutRunnable, PWA_MANIFEST_WAIT_MS)
        wv.requestWebAppManifest(force = true)
    }

    /** Колбэк манифеста (или таймаут): открываем шторку установки для той же вкладки/URL. */
    private fun finishPwaInstallWait(pending: PendingPwaInstall, json: String?) {
        val tab = pending.tab
        if (tab.isPrivate || tab.discarded || tab.webView !== pending.webView || tabs.getOrNull(activeIndex) !== tab)
            return
        if (isFinishing || isDestroyed)
            return
        val manifest = PwaManifest.parse(json ?: pending.webView.currentWebAppManifestJson())
        showPwaInstallSheet(manifest, pending.url, tab)
    }

    /**
     * B6e (W3): перед шторкой установки спрашиваем страницу, управляет ли ею service worker
     * (navigator.serviceWorker.controller — синхронно). Это уточняет только подсказку об офлайн-
     * режиме; право на установку остаётся по манифесту (B6a). Зонд не дольше 0.7 с; ошибка/таймаут —
     * показываем общую честную подсказку. Уже добавленное (PinnedSitesStore.findByUrl) не дублируем.
     */
    private fun showPwaInstallSheet(manifest: PwaManifest, url: String, tab: TabState) {
        if (isFinishing || isDestroyed)
            return
        val existing = PinnedSitesStore(this).findByUrl(url)
        if (existing != null) {
            showPwaManageSheet(existing, manifest, url, tab)
            return
        }
        if (!manifest.effectivelyInstallable) {
            showPwaInstallSheetWithHint(manifest, url, tab, serviceWorkerControlled = false)
            return
        }
        val wv = tab.webView
        if (wv == null) {
            showPwaInstallSheetWithHint(manifest, url, tab, serviceWorkerControlled = false)
            return
        }
        val generation = ++pwaSwProbeGeneration
        wv.evaluateJavascript(OfflineSupport.SERVICE_WORKER_PROBE_JS, 700L) { result ->
            runOnUiThread {
                if (isFinishing || isDestroyed)
                    return@runOnUiThread
                if (generation != pwaSwProbeGeneration)
                    return@runOnUiThread
                if (tab.webView !== wv || tab.discarded || tabs.getOrNull(activeIndex) !== tab)
                    return@runOnUiThread
                val controlled = result.ok && OfflineSupport.isServiceWorkerControlled(result.value)
                AndroidLogPwa("install sheet sw probe: ok=${result.ok} value='${result.value.take(40)}' controlled=$controlled")
                val again = PinnedSitesStore(this).findByUrl(url)
                if (again != null) {
                    showPwaManageSheet(again, manifest, url, tab)
                    return@runOnUiThread
                }
                showPwaInstallSheetWithHint(manifest, url, tab, controlled)
            }
        }
    }

    /**
     * Шторка установки. installable (ok + installable + http(s) start_url) — «Установить приложение»
     * (отдельное окно без адресной строки); иначе — «Добавить ярлык» (обычная вкладка Limes).
     * Подсказка об офлайн-режиме честная: он работает, только если сайт использует service worker;
     * если страница уже под управлением SW — говорим, что сохранённые им страницы откроются без сети.
     */
    private fun showPwaInstallSheetWithHint(manifest: PwaManifest, url: String, tab: TabState, serviceWorkerControlled: Boolean) {
        if (isFinishing || isDestroyed)
            return
        val existing = PinnedSitesStore(this).findByUrl(url)
        if (existing != null) {
            showPwaManageSheet(existing, manifest, url, tab)
            return
        }
        val installable = manifest.effectivelyInstallable
        val name = manifest.appLabel(tab.pageTitle, url)
        val host = PwaUrls.hostOf(url)
        val title = getString(if (installable) R.string.pwa_install_title else R.string.pwa_shortcut_title)
        val subtitle = getString(if (installable) R.string.pwa_install_subtitle else R.string.pwa_shortcut_subtitle, host)
        val confirm = getString(if (installable) R.string.pwa_install_confirm else R.string.pwa_shortcut_confirm)
        val hint = getString(
            when {
                !installable -> R.string.pwa_shortcut_hint
                serviceWorkerControlled -> R.string.pwa_install_hint_sw
                else -> R.string.pwa_install_hint
            },
        )
        AndroidLogPwa("install sheet hint: installable=$installable serviceWorkerControlled=$serviceWorkerControlled")
        val items = listOf(
            LucentDialogs.Item(title = name, subtitle = subtitle, iconRes = R.drawable.ic_install),
            LucentDialogs.Item(title = confirm, subtitle = hint, iconRes = R.drawable.ic_install, accent = true),
            LucentDialogs.Item(title = getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
        )
        AndroidLogPwa("install sheet: url=$url installable=$installable name='$name' state=${manifest.state} blockers=${manifest.blockers}")
        LucentDialogs.sheet(this, title, items) { index ->
            if (index == 1)
                confirmPwaInstall(manifest, url, tab, null)
        }
    }

    private fun showPwaManageSheet(existing: PinnedSite, manifest: PwaManifest, url: String, tab: TabState) {
        val openLabel = if (existing.isPwa) getString(R.string.pwa_open_app) else getString(R.string.pwa_open_in_browser)
        val items = listOf(
            LucentDialogs.Item(
                title = existing.name.ifEmpty { PwaUrls.hostOf(existing.url) },
                subtitle = getString(R.string.pwa_already_added_subtitle),
                iconRes = R.drawable.ic_check_circle,
            ),
            LucentDialogs.Item(title = openLabel, iconRes = R.drawable.ic_forward, accent = true),
            LucentDialogs.Item(title = getString(R.string.pwa_update_shortcut), iconRes = R.drawable.ic_reload),
            LucentDialogs.Item(title = getString(R.string.pwa_remove_entry), iconRes = R.drawable.ic_delete),
            LucentDialogs.Item(title = getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
        )
        AndroidLogPwa("manage sheet: existing id=${existing.id} kind=${existing.kind} url=${existing.url}")
        LucentDialogs.sheet(this, getString(R.string.pwa_already_added), items) { index ->
            when (index) {
                1 -> PwaInstaller.open(this, existing)
                2 -> confirmPwaInstall(manifest, url, tab, existing.kind)
                3 -> {
                    PwaInstaller.forget(this, existing)
                    Toast.makeText(this, getString(R.string.pwa_removed_entry), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** Favicon вкладки для запасной иконки ярлыка: из памяти или filesDir/favicons/<host>.png. */
    private fun tabFaviconBytes(tab: TabState, url: String): ByteArray? {
        tab.pendingFaviconPng?.let { if (it.isNotEmpty()) return it }
        val host = try {
            java.net.URI(url).host
        } catch (_: Exception) {
            null
        } ?: return null
        val safeName = host.replace(Regex("[^A-Za-z0-9.-]"), "_") + ".png"
        val file = File(File(filesDir, "favicons"), safeName)
        return try {
            if (file.exists()) file.readBytes() else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun confirmPwaInstall(manifest: PwaManifest, url: String, tab: TabState, forceKind: String?) {
        val kind = forceKind ?: if (manifest.effectivelyInstallable) PinnedSite.KIND_PWA else PinnedSite.KIND_SHORTCUT
        val favicon = tabFaviconBytes(tab, url)
        val progress = LucentDialogs.progress(
            this,
            getString(R.string.pwa_installing_title),
            getString(R.string.pwa_installing_message),
        )
        AndroidLogPwa("confirm install: kind=$kind url=$url name='${manifest.appLabel(tab.pageTitle, url)}' state=${manifest.state} installable=${manifest.installable}")
        PwaInstaller.installAsync(this, kind, manifest, url, tab.pageTitle, favicon) { result ->
            progress?.dismiss()
            if (isFinishing || isDestroyed)
                return@installAsync
            val text = when {
                result.ok && result.site?.isPwa == true -> getString(R.string.pwa_installed_toast, result.site?.name.orEmpty())
                result.ok -> getString(R.string.pwa_shortcut_added)
                result.via == "cancelled" -> ""
                else -> getString(R.string.pwa_install_failed)
            }
            AndroidLogPwa("install result: ok=${result.ok} via=${result.via} kind=$kind msg='${result.message}'")
            if (text.isNotEmpty())
                Toast.makeText(this, text, Toast.LENGTH_LONG).show()
        }
    }

    private fun AndroidLogPwa(message: String) {
        android.util.Log.i("LadybirdPwa", message)
    }

    // ------------------------------------------------------------------
    // v186: режим чтения (Reader mode, экспериментально)
    // ------------------------------------------------------------------

    /** Показать/скрыть панель читалки по состоянию активной вкладки. */
    private fun syncReaderBar() {
        if (!::binding.isInitialized)
            return
        val tab = tabs.getOrNull(activeIndex)
        val active = tab?.readerActive == true && tab.webView != null && !tab.atStartPage
        binding.readerBar.visibility = if (active) View.VISIBLE else View.GONE
        if (active)
            binding.readerTitle.text = tab?.pageTitle?.takeIf { it.isNotEmpty() } ?: getString(R.string.menu_reader_mode)
    }

    /**
     * Извлечь статью из текущей страницы (Mozilla Readability в main world через
     * evaluateJavascript), собрать чистый HTML и показать его в этой же вкладке как
     * about:srcdoc (loadHtml → push в историю, Back возвращает оригинал).
     */
    private fun startReaderMode() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        val wv = tab.webView ?: return
        if (tab.readerBusy)
            return
        val url = tab.lastCommittedUrl
        if (tab.atStartPage || !(url.startsWith("https://") || url.startsWith("http://"))) {
            Toast.makeText(this, getString(R.string.reader_not_article), Toast.LENGTH_SHORT).show()
            return
        }
        val rid = nextReaderRid++
        tab.readerBusy = true
        tab.readerRequestRid = rid
        tab.readerRequestUrl = url
        Toast.makeText(this, getString(R.string.reader_loading), Toast.LENGTH_SHORT).show()
        val script = ReaderMode.buildExtractionScript(this, rid)
        wv.evaluateJavascript(script, ReaderMode.EVAL_TIMEOUT_MS) { result ->
            // Колбэк приходит на main thread. Проверяем, что вкладка/запрос всё ещё те.
            if (tab.webView !== wv || tab.discarded)
                return@evaluateJavascript
            if (tab.readerRequestRid != rid)
                return@evaluateJavascript
            tab.readerRequestRid = 0
            tab.readerBusy = false
            // Пока шло извлечение, вкладка могла уйти на другой адрес/стартовую: результат устарел.
            if (tab.atStartPage || tab.lastCommittedUrl != url)
                return@evaluateJavascript
            if (!result.ok) {
                if (result.error == "cancelled" || result.error == "disposed")
                    return@evaluateJavascript
                android.util.Log.i("LadybirdReader", "extract failed: ${result.error}")
                Toast.makeText(this, getString(R.string.reader_not_article), Toast.LENGTH_SHORT).show()
                return@evaluateJavascript
            }
            val json = try {
                org.json.JSONObject(result.value)
            } catch (error: Exception) {
                android.util.Log.i("LadybirdReader", "bad json: ${error.message}")
                Toast.makeText(this, getString(R.string.reader_not_article), Toast.LENGTH_SHORT).show()
                return@evaluateJavascript
            }
            if (json.optInt("rid", -1) != rid) {
                android.util.Log.i("LadybirdReader", "stale rid, ignored")
                return@evaluateJavascript
            }
            if (!json.optBoolean("ok", false)) {
                val reason = json.optString("error", "unknown")
                android.util.Log.i("LadybirdReader", "extract ok=false: $reason")
                val msgRes = if (reason == "too_large") R.string.reader_too_large else R.string.reader_not_article
                Toast.makeText(this, getString(msgRes), Toast.LENGTH_SHORT).show()
                return@evaluateJavascript
            }
            android.util.Log.i(
                "LadybirdReader",
                "extracted: ms=${json.optLong("ms")} elements=${json.optInt("elements")} length=${json.optInt("length")} json=${result.value.length} chars url=$url"
            )
            val doc = ReaderMode.entryFromArticle(json, url)
            if (doc == null) {
                Toast.makeText(this, getString(R.string.reader_not_article), Toast.LENGTH_SHORT).show()
                return@evaluateJavascript
            }
            val html = try {
                ReaderMode.buildReaderHtml(this, doc)
            } catch (error: Exception) {
                android.util.Log.i("LadybirdReader", "html build failed: ${error.message}")
                Toast.makeText(this, getString(R.string.reader_not_article), Toast.LENGTH_SHORT).show()
                return@evaluateJavascript
            }
            tab.readerDoc = doc
            tab.readerPendingRestore = false
            tab.readerActive = true
            wv.loadHtml(html)
            // v189: состояние читалки должно попасть в сессию сразу (дебаунс SessionStore).
            saveSession()
            syncReaderBar()
        }
    }

    /** Выйти из режима чтения: Back по истории (оригинал), fallback — загрузить исходный URL. */
    private fun exitReaderMode() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        val wv = tab.webView ?: return
        if (!tab.readerActive)
            return
        if (wv.canGoBack()) {
            wv.goBack()
        } else {
            // истории нет (например, читалка восстановлена после cold start) — открываем оригинал.
            tab.readerActive = false
            tab.readerPendingRestore = false
            tab.readerDoc = null
            syncReaderBar()
            saveSession()
            val url = tab.lastCommittedUrl
            if (url.isNotEmpty()) doNavigate(tab, url) else goToStartPageInCurrentTab()
        }
    }

    /** A−/A+: размер шрифта читалки (корневой font-size, px) — SharedPreferences + evaluate. */
    private fun changeReaderFont(deltaPx: Int) {
        val tab = tabs.getOrNull(activeIndex) ?: return
        if (!tab.readerActive) return
        val current = BrowserPrefs.readerFontPx(this)
        val next = (current + deltaPx).coerceIn(BrowserPrefs.READER_FONT_MIN_PX, BrowserPrefs.READER_FONT_MAX_PX)
        if (next == current) return
        BrowserPrefs.setReaderFontPx(this, next)
        applyReaderStyle("document.documentElement.style.fontSize='" + next + "px';")
    }

    /** Тема по кругу: auto → light → sepia → dark → auto; выбор сохраняем. */
    private fun toggleReaderTheme() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        if (!tab.readerActive) return
        val next = ReaderMode.nextTheme(this)
        BrowserPrefs.setReaderTheme(this, next)
        val resolved = ReaderMode.resolvedTheme(this)
        applyReaderStyle("document.body.setAttribute('data-theme','" + resolved + "');")
        Toast.makeText(this, ReaderMode.themeLabel(this, next), Toast.LENGTH_SHORT).show()
    }

    /** Короткий evaluate на reader-документе (CSP у него нет). При cancelled — один повтор. */
    private fun applyReaderStyle(jsBody: String, retried: Boolean = false) {
        val tab = tabs.getOrNull(activeIndex) ?: return
        val wv = tab.webView ?: return
        if (!tab.readerActive) return
        val script = "(function(){try{" + jsBody + "return 'ok';}catch(e){return 'err';}})()"
        wv.evaluateJavascript(script, ReaderMode.STYLE_TIMEOUT_MS) { result ->
            if (!result.ok) {
                android.util.Log.i("LadybirdReader", "style evaluate failed: ${result.error}")
                if (result.error == "cancelled" && !retried) {
                    // PasswordBridge отменяет pending evaluate на onPageReady читалки — повторим.
                    binding.root.postDelayed({
                        if (tabs.getOrNull(activeIndex) === tab && tab.readerActive && tab.webView === wv)
                            applyReaderStyle(jsBody, true)
                    }, 150L)
                }
            }
        }
    }


    /**
     * Процесс страницы умер (нехватка памяти или падение). Движок нельзя поднять
     * заново в том же процессе, поэтому предлагаем перезапуск: вкладки вернутся
     * из сохранённой сессии.
     */
    // ------------------------------------------------------------------
    // 0.5.10: crash-report + safe mode (порт CrashReport/CrashReportActivity/StartupGuard).
    // ------------------------------------------------------------------

    /**
     * 0.5.10: показ стартового UI. Вызывается после сбора истории падений (startupCrashCollectDone)
     * или по таймауту 1.5 с (startupFallbackElapsed), а также из onResume/после закрытия оффера.
     * Порядок: оффер safe mode (2 падения подряд) → экран отчёта о падении → подсказка safe mode.
     */
    private fun maybeShowStartupUi() {
        if (!::binding.isInitialized || isFinishing || isDestroyed)
            return
        if (!(startupFallbackElapsed || startupCrashCollectDone) || startupOfferShowing)
            return
        if (!startupOfferShown && startupGuardOffer) {
            startupOfferShown = true
            showSafeModeOffer()
            return
        }
        if (!startupCrashCollectDone)
            return
        if (!startupReportLaunched) {
            val pending = runCatching { CrashReport.takePending(this, startupGuardExitSince) }.getOrNull()
            if (pending != null) {
                startupReportLaunched = true
                android.util.Log.i(
                    "LadybirdCrash",
                    "5A: show crash report fromCrashLog=${pending.fromCrashLog} exit=${pending.exitName}",
                )
                try {
                    startActivity(CrashReportActivity.intent(this, pending.text))
                    return
                } catch (_: Throwable) {
                    return
                }
            }
        }
        if (startupHintShown || !StartupGuard.consumeSafeHint(this))
            return
        startupHintShown = true
        showSafeModeHint()
    }

    /** 0.5.10: «Limes не запустился два раза подряд» — запустить без GPU (safe mode) или обычно. */
    private fun showSafeModeOffer() {
        startupOfferShowing = true
        val testFlag = java.io.File(getExternalFilesDir(null), "safe-mode-test.flag")
        LucentDialogs.sheet(
            this,
            getString(R.string.safe_mode_offer_title),
            listOf(
                LucentDialogs.Item(
                    getString(R.string.safe_mode_offer_start),
                    subtitle = getString(R.string.safe_mode_offer_start_sub),
                    iconRes = R.drawable.ic_shield,
                    accent = true,
                ),
                LucentDialogs.Item(
                    getString(R.string.safe_mode_offer_normal),
                    iconRes = R.drawable.ic_reload,
                ),
            ),
            onDismiss = {
                // Тап мимо: оффер закрыт, но запуск продолжается — решаем, что показать дальше.
                startupOfferShowing = false
                if (::binding.isInitialized) binding.root.post { maybeShowStartupUi() }
            },
            body = getString(R.string.safe_mode_offer_body),
        ) { index ->
            startupOfferShowing = false
            if (testFlag.exists()) testFlag.delete()
            if (index == 0) {
                android.util.Log.i("LadybirdCrash", "5A: safe mode chosen -> gpu-compositor-off.flag, restart")
                StartupGuard.enterSafeMode(this)
                restartCurrentProcess(this)
            } else {
                android.util.Log.i("LadybirdCrash", "5A: normal start chosen")
                if (::binding.isInitialized) binding.root.post { maybeShowStartupUi() }
            }
        }
    }

    /** 0.5.10: одноразовая подсказка после входа в safe mode; «Открыть настройки» → SettingsActivity. */
    private fun showSafeModeHint() {
        LucentDialogs.sheet(
            this,
            getString(R.string.safe_mode_hint_title),
            listOf(
                LucentDialogs.Item(getString(R.string.safe_mode_hint_open_settings), iconRes = R.drawable.ic_settings, accent = true),
                LucentDialogs.Item(getString(R.string.safe_mode_hint_ok), iconRes = R.drawable.ic_close),
            ),
            body = getString(R.string.safe_mode_hint_body),
        ) { index ->
            if (index == 0) {
                startActivity(android.content.Intent(this, SettingsActivity::class.java))
            }
        }
    }

    /**
     * 0.5.10: тестовые триггеры крашей (файлы во внешнем files dir). В обычной работе файлов нет.
     *  - crash-loop-test.flag: два запуска подряд падают SIGSEGV, на третьем флаг снимается →
     *    проверка StartupGuard (2 падения → оффер safe mode);
     *  - crash-test-java.flag: RuntimeException с URL в тексте → проверка crashlog/редакции;
     *  - crash-test-native.flag: SIGSEGV.
     */
    private fun maybeRunCrashTestFlags() {
        val dir = getExternalFilesDir(null) ?: return
        val loopFlag = java.io.File(dir, "crash-loop-test.flag")
        if (loopFlag.exists()) {
            val prefs = getSharedPreferences("crash_test", MODE_PRIVATE)
            val attempt = prefs.getInt("crash_loop_attempt", 0) + 1
            prefs.edit().putInt("crash_loop_attempt", attempt).apply()
            android.util.Log.i("LadybirdCrash", "5A TEST: crash-loop-test attempt=$attempt")
            if (attempt <= 2) {
                binding.root.postDelayed({
                    android.util.Log.i("LadybirdCrash", "5A TEST: crash-loop-test -> SIGSEGV (attempt $attempt)")
                    android.system.Os.kill(android.system.Os.getpid(), 11)
                }, 700L)
                return
            }
            loopFlag.delete()
            prefs.edit().putInt("crash_loop_attempt", 0).apply()
            android.util.Log.i("LadybirdCrash", "5A TEST: crash-loop-test finished (2 emulated crashes), flag removed")
        }
        val javaFlag = java.io.File(dir, "crash-test-java.flag")
        if (javaFlag.exists()) {
            javaFlag.delete()
            android.util.Log.i("LadybirdCrash", "5A TEST: crash-test-java -> RuntimeException")
            binding.root.postDelayed({
                throw RuntimeException("Limes crash test (java) at https://example.com/secret-page?token=abc123")
            }, 900L)
            return
        }
        val nativeFlag = java.io.File(dir, "crash-test-native.flag")
        if (nativeFlag.exists()) {
            nativeFlag.delete()
            android.util.Log.i("LadybirdCrash", "5A TEST: crash-test-native -> SIGSEGV")
            binding.root.postDelayed({
                android.system.Os.kill(android.system.Os.getpid(), 11)
            }, 900L)
        }
    }

    /** 116: один раз на Transsion (Tecno/Infinix/itel) показываем подсказку про фон. */
    private fun maybeShowBgPrompt() {
        if (isFinishing || isDestroyed)
            return
        val prefs = getSharedPreferences("bg_prompt", MODE_PRIVATE)
        if (prefs.getBoolean("bg_prompt_shown_v1", false))
            return
        if (!LucentDialogs.isTranssion())
            return
        prefs.edit().putBoolean("bg_prompt_shown_v1", true).apply()
        LucentDialogs.bgWorkSheet(this)
    }

    private fun handlePageProcessDied(fromTab: TabState? = null) {
        if (isFinishing || isDestroyed)
            return
        // 0.3.1: намеренная выгрузка вкладки (dispose) — не падение страницы: шторку не показываем.
        if (fromTab != null && (fromTab.discarded || fromTab.webView == null)) {
            android.util.Log.i("LBSwap", "handlePageProcessDied: вкладка выгружена намеренно — подавлено")
            return
        }
        // B3: смерть процесса скрытой (неактивной) вкладки не трогает видимую страницу. Не ставим
        // pendingBackgroundServiceDeath и не показываем шторку «СТРАНИЦА УПАЛА» — помечаем вкладку,
        // activateTab тихо перезагрузит её из crash state, когда пользователь её откроет. Если процесс
        // был общим с активной вкладкой, её собственный onProcessDied придёт отдельно и обработается ниже.
        if (fromTab != null && fromTab !== tabs.getOrNull(activeIndex)) {
            fromTab.needsReloadAfterProcessDeath = true
            android.util.Log.i("LBSwap", "handlePageProcessDied: умер процесс скрытой вкладки — шторку не показываем, reload при выборе")
            return
        }
        // 187: намеренное демо-убийство WebContent из «Песочницы на виду» (активной вкладки):
        // показываем шторку «Страница упала», даже если LadybirdActivity сейчас на паузе под экраном
        // песочницы/настроек. Для скрытых вкладок ветка выше уже вернула тихий reload; spare/iframe
        // сюда не приходят. Флаг одноразовый и живёт 15 секунд.
        val sandboxDemoAge = android.os.SystemClock.elapsedRealtime() - sandboxDemoKillAtMs
        if (sandboxDemoKillAtMs != 0L && sandboxDemoAge in 0L..15_000L) {
            sandboxDemoKillAtMs = 0L
            android.util.Log.i("LBSwap", "handlePageProcessDied: демо-убийство из песочницы -> шторка")
        } else if (!isAppInForeground && System.currentTimeMillis() - lastBackgroundedAtMs < 60_000L) {
            // 112: смерть WebContent, пришедшая пока приложение в фоне (LMK/Hiber), — не краш страницы.
            // Не будим пользователя шторкой; onResume тихо перезагрузит активную вкладку.
            pendingBackgroundServiceDeath = true
            android.util.Log.i("LBSwap", "handlePageProcessDied: foreground=false, шторку не показываем")
            return
        } else if (lastBackgroundedAtMs > 0L && lastResumedAtMs > lastBackgroundedAtMs && (System.currentTimeMillis() - lastResumedAtMs) < 8_000L && lastResumedAtMs - lastBackgroundedAtMs > 8_000L) {
            // 112b: смерть пришла уже после onResume, но мы только что вернулись из долгого фона
            // (Android/Hiber убивают сервис при возврате) — это не краш, тихо восстанавливаем вкладку.
            android.util.Log.i("LBSwap", "handlePageProcessDied: смерть сразу после возврата из фона -> полный restartBrowser")
            restartBrowser()
            return
        } else if (lastBackgroundedAtMs > 0L && lastResumedAtMs > lastBackgroundedAtMs && lastResumedAtMs - lastBackgroundedAtMs > 8_000L && (System.currentTimeMillis() - lastResumedAtMs) < 120_000L) {
            // 112d: «эпизод восстановления» — до 2 минут после возврата из долгого фона. Tecno/Hiber может
            // убивать WebContent повторно; сколько бы раз ни умер — не шторка: тихие попытки reload, а если
            // их лимит исчерпан — автоматический restartBrowser() (вкладки восстановятся из сессии).
            android.util.Log.i("LBSwap", "handlePageProcessDied: смерть в эпизоде после фона -> полный restartBrowser")
            restartBrowser()
            return
        } else if (System.currentTimeMillis() < suppressServiceDeathDuringRecoveryUntil) {
            // 112: гонка — смерть пришла в первые секунды после onResume (сервис ещё не переподнялся).
            android.util.Log.i("LBSwap", "handlePageProcessDied: подавлено окном восстановления")
            if (System.currentTimeMillis() - lastRecoveryAttemptAtMs > 2_000L && silentRecoveryAttempts < 3)
                silentlyRecoverActiveTab("retry inside recovery window")
            return
        }
        LucentDialogs.sheet(
            this,
            getString(R.string.crash_title),
            listOf(
                LucentDialogs.Item(getString(R.string.crash_restart), subtitle = getString(R.string.crash_restart_subtitle), iconRes = R.drawable.ic_refresh, accent = true),
                LucentDialogs.Item(getString(R.string.crash_stay), iconRes = R.drawable.ic_globe),
            ),
            onPick = { index ->
                if (index == 0)
                    restartBrowser()
            },
        )
    }

    private fun handleServiceDied(name: String) {
        if (isFinishing || isDestroyed)
            return
        // B3: "WebContent" сюда приходит для любого слота пула (WebContent, WebContent1..7) — имя
        // говорит лишь о том, что оборвалась Binder-привязка к процессу-хелперу. Тот же путь — у
        // штатного выхода процесса, который не показывает ни одной вкладки: старый процесс после
        // cross-origin swap или процесс стороннего iframe/рекламы (WebContent2 на habr). Он не
        // означает, что пострадала страница: нельзя ставить pendingBackgroundServiceDeath или
        // перезапускать браузер по имени слота. Реальную потерю страницы движок сообщает адресно —
        // onProcessDied → handlePageProcessDied(tab), и только для вкладки, отображавшей документ
        // этого процесса (см. WebContentClient::did_lose_process, shows_crash_screen).
        if (name == "WebContent") {
            if (lastDeliberateDiscardAtMs != 0L &&
                android.os.SystemClock.elapsedRealtime() - lastDeliberateDiscardAtMs < DISCARD_DEATH_SUPPRESS_WINDOW_MS) {
                android.util.Log.i("LBSwap", "handleServiceDied: WebContent завершился после намеренной выгрузки — подавлено")
            } else {
                // 0.2.7: выход хелпера уже сообщён движку (nativeNotifyHelperExited) до вызова этого метода.
                android.util.Log.w("Ladybird", "WebContent завершился: движок обработает выход/краш")
            }
            return
        }
        // 112: фоновое убийство сервиса (LMK/Hiber, «Stopping service due to app idle») — не краш.
        if (!isAppInForeground && System.currentTimeMillis() - lastBackgroundedAtMs < 60_000L) {
            pendingBackgroundServiceDeath = true
            android.util.Log.i("LBSwap", "handleServiceDied: foreground=false name=" + name + ", шторку не показываем")
            return
        }
        // 112b: смерть сервиса сразу после возврата из долгого фона — не краш, тихое восстановление.
        val nowAfterReturn2 = System.currentTimeMillis()
        if (lastBackgroundedAtMs > 0L && lastResumedAtMs > lastBackgroundedAtMs && nowAfterReturn2 - lastResumedAtMs < 8_000L && lastResumedAtMs - lastBackgroundedAtMs > 8_000L) {
            android.util.Log.i("LBSwap", "handleServiceDied: смерть сразу после возврата из фона name=" + name + " -> полный restartBrowser")
            restartBrowser()
            return
        }
        // 112d: тот же «эпизод восстановления» для handleServiceDied.
        val nowEp2 = System.currentTimeMillis()
        if (lastBackgroundedAtMs > 0L && lastResumedAtMs > lastBackgroundedAtMs && lastResumedAtMs - lastBackgroundedAtMs > 8_000L && nowEp2 - lastResumedAtMs < 120_000L) {
            android.util.Log.i("LBSwap", "handleServiceDied: смерть в эпизоде после фона name=" + name + " -> полный restartBrowser")
            restartBrowser()
            return
        }
        // 112: гонка после возврата из фона — смерть в окне тихого восстановления ожидаема.
        if (System.currentTimeMillis() < suppressServiceDeathDuringRecoveryUntil) {
            android.util.Log.i("LBSwap", "handleServiceDied: подавлено окном восстановления name=" + name)
            if (System.currentTimeMillis() - lastRecoveryAttemptAtMs > 2_000L && silentRecoveryAttempts < 3)
                silentlyRecoverActiveTab("retry inside recovery window")
            return
        }
        // Мы сами пересоздаём активити (смена темы/языка) или закрываем вкладки: смерть
        // вспомогательного сервиса в этот момент ожидаема, шторку «сервис упал» не показываем.
        if (System.currentTimeMillis() < suppressServiceDeathUntil)
            return
        // Смерть вспомогательных сервисов (медиа, аудио, запросы, декодер изображений) не ломает
        // вкладку: движок поднимет их заново по запросу. WebContent обработан выше, поэтому любой
        // выход медиасервера не пугает пользователя шторкой «MEDIASERVER STOPPED».
        if (name == "Compositor") {
            // Композитор вышел (например, потеря GPU-контекста). Перезапускаем браузер
            // сами, сразу в CPU-режиме, чтобы не ловить ANR по таймауту ввода.
            android.util.Log.w("Ladybird", "Композитор завершился — уходим в CPU и перезапускаемся")
            runCatching {
                java.io.File(getExternalFilesDir(null), "gpu-compositor-on.flag").delete()
                java.io.File(getExternalFilesDir(null), "gpu-compositor-active.flag").delete()
            }
            restartBrowser()
            return
        }
        // Остались только вспомогательные сервисы: движок поднимет их заново по запросу.
        android.util.Log.w("Ladybird", "Сервис $name завершился, движок поднимет его заново")
    }

    // 112: тихое восстановление после фонового убийства — перезапуск WebContent-сервиса и
    // перезагрузка активной вкладки с последнего закоммиченного адреса. Не показывает шторку.
    private fun silentlyRecoverActiveTab(reason: String) {
        if (tabs.isEmpty())
            return
        val tab = tabs.getOrNull(activeIndex) ?: return
        val nowSilent = System.currentTimeMillis()
        // Мгновенные дубли (WebContent+Compositor умирают парой) не считаем отдельными попытками.
        if (nowSilent - lastRecoveryAttemptAtMs < 2_000L)
            return
        lastRecoveryAttemptAtMs = nowSilent
        silentRecoveryAttempts += 1
        // Окно восстановления: держим его и после reload (сервис после заморозки может умереть ещё раз);
        // при повторной смерти в окне — ещё одна тихая попытка, но не больше 3 за цикл фона.
        suppressServiceDeathDuringRecoveryUntil = System.currentTimeMillis() + 45_000L
        android.util.Log.i("LBSwap", "silentlyRecoverActiveTab: " + reason)
        try {
            startService(android.content.Intent(this, WebContentService::class.java))
        } catch (_: Throwable) {
        }
        // Повторный bind идемпотентен (HelperServiceLauncher держит соединения в списке).
        val web = tab.webView
        if (!tab.atStartPage && web != null) {
            val url = tab.lastCommittedUrl.ifEmpty { tab.lastNavigatedUrl }
            if (url.isNotEmpty() && !url.startsWith("about:")) {
                android.util.Log.i("LBSwap", "silent reload active tab: " + url)
                web.postDelayed({
                    if (tab.webView !== web || tab.discarded)
                        return@postDelayed
                    web.reload()
                    // Окно подавления оставляем открытым ~45с: если WebContent умрёт повторно после
                    // возврата из фона, это тихо перезапустится (лимит попыток), без шторки.
                    suppressServiceDeathDuringRecoveryUntil = System.currentTimeMillis() + 45_000L
                }, 500L)
            } else {
                // startService сам мог спровоцировать смерть сервиса — держим окно ещё 2 с.
                suppressServiceDeathDuringRecoveryUntil = System.currentTimeMillis() + 2_000L
            }
        } else {
            suppressServiceDeathDuringRecoveryUntil = System.currentTimeMillis() + 2_000L
        }
    }

    private var autoRestartStarted = false
    private fun restartBrowser() {
        if (autoRestartStarted) return
        autoRestartStarted = true
        // 0.3.1: перед убийством процесса — синхронный сброс сессии с fsync.
        saveSessionNow()
        restartCurrentProcess(this)
    }

    /** Полноэкранный режим видео: скрываем панель браузера и системные бары. */
    /** Ориентация по запросу screen.orientation.lock(): 0..7 — тип, 255 — unlock. */
    private fun applyScreenOrientationLock(lockType: Int) {
        val orientation = when (lockType) {
            2, 6 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            7 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
            3 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            4 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            5 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        android.util.Log.i("Ladybird", "ORIENTATION-LOCK: тип $lockType -> $orientation")
        if (requestedOrientation != orientation)
            requestedOrientation = orientation
    }

    private fun setBrowserFullscreen(enabled: Boolean) {
        isBrowserFullscreen = enabled
        val controller = window.insetsController ?: return
        if (enabled) {
            binding.bottomBar.visibility = android.view.View.GONE
            // Панель скрылась и вьюпорт вырос: просим движок пересчитать геометрию,
            // иначе внизу остаётся неперерисованная полоса от старого кадра.
            binding.webViewContainer.post {
                tabs.getOrNull(activeIndex)?.webView?.let { web ->
                    web.nudgeViewport()
                    web.invalidate()
                }
            }
            // Порядок важен: сначала поведение «бары по свайпу», затем скрытие. На части прошивок
            // (проверено на Moto) insetsController.hide() без этого оставляет навигационную панель
            // видимой в ландшафте, окно получает односторонний inset 115 px — видео в полном экране
            // оказывается смещённым вправо относительно дисплея.
            controller.systemBarsBehavior =
                android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars())
            // Дополнительно ставим классические immersive-флаги: часть вендорных оболочек игнорирует
            // insetsController для навигационной панели в ландшафте.
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                    or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                )
            // В полноэкранном режиме контент должен занимать всё окно без системных вставок:
            // иначе web-контейнер получает ширину меньше окна, и видео (и любая разметка) смещается.
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
            binding.root.fitsSystemWindows = false
            binding.root.requestApplyInsets()
            binding.root.post {
                tabs.getOrNull(activeIndex)?.webView?.let { web ->
                    web.nudgeViewport()
                    web.invalidate()
                }
            }
        } else {
            binding.bottomBar.visibility = android.view.View.VISIBLE
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, true)
            binding.root.fitsSystemWindows = true
            binding.root.requestApplyInsets()
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_VISIBLE
            controller.show(android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars())
            // Выход из полного экрана снимает блокировку ориентации, запрошенную страницей.
            if (requestedOrientation != android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
                requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    /** Возвращаем текущую вкладку на стартовую страницу, не создавая новую. */
    private fun goToStartPageInCurrentTab() {
        val tab = tabs.getOrNull(activeIndex) ?: return
        tab.atStartPage = true
        tab.readerActive = false
        tab.readerBusy = false
        tab.readerRequestRid = 0
        tab.lastCommittedUrl = ""
        tab.pageTitle = ""
        val web = tab.webView ?: ensureTabWebView(tab)
        web.visibility = View.GONE
        urlEditText.setText("", TextView.BufferType.EDITABLE)
        urlEditText.clearFocus()
        showStartPage(tab)
        binding.progressBar.finishLoading()
        updateTabsButton()
        saveSession()
        syncReaderBar()
    }

    /**
     * Показывает историю текущей вкладки (движок отдаёт её как JSON).
     * Тап по записи переводит вкладку на нужный шаг истории.
     */
    /** Открываем список скачанных файлов. */
    private fun showDownloads() {
        startActivity(android.content.Intent(this, DownloadsActivity::class.java))
    }

    private fun showHistoryDialog() {
        val raw = view.historyJson()
        val entries = try {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                item.optInt("step", 0) to item.optString("url", "")
            }.filter { it.second.isNotEmpty() }
        } catch (error: Exception) {
            android.util.Log.w("LadybirdNav", "история не разобралась: $error")
            emptyList()
        }

        if (entries.isEmpty()) {
            android.widget.Toast.makeText(this, getString(R.string.history_empty), android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        // v190: документ читалки живёт по about:srcdoc (loadHtml); в списке истории вкладки
        // показываем вместо него исходный URL статьи — так же, как в адресной строке.
        val readerUrl = tabs.getOrNull(activeIndex)?.let { tab ->
            tab.readerDoc?.url?.takeIf { it.isNotEmpty() } ?: tab.lastCommittedUrl.takeIf { it.isNotEmpty() }
        }.orEmpty()
        val dialogItems = entries.map { (step, url) ->
            LucentDialogs.Item(
                if (url == "about:srcdoc" && readerUrl.isNotEmpty()) readerUrl else url,
                subtitle = if (step < 0) getString(R.string.history_back) else getString(R.string.history_forward),
                iconRes = R.drawable.ic_history,
            )
        }
        LucentDialogs.sheet(this, getString(R.string.menu_history), dialogItems) { index ->
            clearSecureDnsError(tabs.getOrNull(activeIndex))
            view.traverseToStep(entries[index].first)
        }
    }

    // ------------------------------------------------------------------
    // P4: «Недавно закрытые вкладки»
    // ------------------------------------------------------------------

    /**
     * Запомнить закрытую вкладку для списка «Недавно закрытые». Только обычные вкладки
     * (приватные не храним — как и WebExtension sessions), только http(s)-страницы;
     * у reader-режима lastCommittedUrl — исходный URL статьи.
     */
    private fun recordRecentlyClosed(tab: TabState) {
        if (tab.isPrivate || tab.atStartPage)
            return
        val url = tab.lastCommittedUrl.ifEmpty { tab.lastNavigatedUrl }
        if (url.isEmpty() || !(url.startsWith("http://") || url.startsWith("https://")))
            return
        val title = tab.pageTitle.ifEmpty { tab.title }
        recentlyClosedStore.record(url, title)
    }

    /**
     * Шторка «Недавно закрытые»: заголовок, домен и время закрытия. Тап по строке открывает
     * страницу в новой вкладке (шторка закрывается сама) и убирает запись из списка; после
     * повторного закрытия она вернётся наверх. Последняя строка — «Очистить список»;
     * пустое состояние — одна неактивная строка-подсказка.
     */
    private fun showRecentlyClosedDialog() {
        val now = System.currentTimeMillis()
        val entries = recentlyClosedStore.all()
        if (entries.isEmpty()) {
            LucentDialogs.sheet(
                this,
                getString(R.string.menu_recently_closed),
                listOf(
                    LucentDialogs.Item(
                        getString(R.string.recently_closed_empty),
                        iconRes = R.drawable.ic_history,
                        enabled = false,
                    ),
                ),
            ) { }
            return
        }
        val items = entries.map { entry ->
            val host = recentHostOf(entry.url)
            val timeText = recentlyClosedTimeText(entry.closedAt, now)
            val subtitle = if (host.isNotEmpty()) "$host · $timeText" else timeText
            val favicon = faviconFor(entry.url)
            LucentDialogs.Item(
                title = entry.title.ifEmpty { host.ifEmpty { entry.url } },
                subtitle = subtitle,
                iconRes = if (favicon == null) R.drawable.ic_history else null,
                bitmap = favicon,
            )
        } + LucentDialogs.Item(
            getString(R.string.recently_closed_clear),
            iconRes = R.drawable.ic_delete,
        )
        LucentDialogs.sheet(this, getString(R.string.menu_recently_closed), items) { index ->
            if (index >= entries.size) {
                recentlyClosedStore.clear()
                Toast.makeText(this, getString(R.string.recently_closed_cleared), Toast.LENGTH_SHORT).show()
                return@sheet
            }
            val entry = entries[index]
            // Повторно открытая вкладка уходит из списка; закроют снова — вернётся наверх.
            recentlyClosedStore.remove(entry.url)
            clearSecureDnsError(tabs.getOrNull(activeIndex))
            openNewTab(entry.url)
        }
    }

    /** Хост URL для подписи «домен · время»; пусто, если не разобрался. */
    private fun recentHostOf(url: String): String = try {
        java.net.URI(url).host.orEmpty()
    } catch (_: Exception) {
        ""
    }

    /** «только что» / «N мин назад» / «N ч назад» / «N дн назад». */
    private fun recentlyClosedTimeText(closedAt: Long, now: Long): String {
        val minutes = (now - closedAt).coerceAtLeast(0L) / 60_000L
        return when {
            minutes < 1 -> getString(R.string.recent_time_now)
            minutes < 60 -> getString(R.string.recent_time_minutes, minutes.toInt())
            minutes < 24 * 60 -> getString(R.string.recent_time_hours, (minutes / 60).toInt())
            else -> getString(R.string.recent_time_days, (minutes / (24 * 60)).toInt())
        }
    }

    // ------------------------------------------------------------------
    // Настройки
    // ------------------------------------------------------------------

    /** Заголовок вкладки для списка: хост страницы, иначе адрес. */
    // Подпись вкладки: заголовок страницы из движка, если он пришёл; иначе хост.
    // TabState.title уже учитывает стартовую страницу и пометку приватной вкладки.
    private fun tabTitle(tab: TabState): String = tab.title

    /** Иконка сайта для строки вкладки: берём сохранённую фавиконку по хосту. */
    private fun faviconFor(url: String): android.graphics.Bitmap? {
        if (url.isEmpty())
            return null
        val host = try {
            java.net.URI(url).host
        } catch (error: Exception) {
            null
        } ?: return null
        val visit = visitStore.frequent(60).firstOrNull { it.host.equals(host, ignoreCase = true) } ?: return null
        val path = visit.faviconPath ?: return null
        return try {
            android.graphics.BitmapFactory.decodeFile(path)
        } catch (error: Exception) {
            null
        }
    }

    private fun showSettingsDialog() {
        LucentDialogs.sheet(
            this,
            getString(R.string.menu_settings),
            listOf(
                LucentDialogs.Item(
                    getString(R.string.settings_search_engine),
                    subtitle = SearchEngine.active(this).title,
                    iconRes = R.drawable.ic_search,
                ),
                LucentDialogs.Item(
                    getString(R.string.settings_start_page),
                    subtitle = if (BrowserPrefs.isMinimalStartPage(this)) getString(R.string.settings_start_minimal_short) else getString(R.string.settings_start_full_short),
                    iconRes = R.drawable.ic_home,
                ),
                LucentDialogs.Item(getString(R.string.settings_clear_history), iconRes = R.drawable.ic_delete),
            )
        ) { index ->
            when (index) {
                0 -> showSearchEngineDialog()
                1 -> showStartPageDialog()
                2 -> clearVisits()
            }
        }
    }

    private fun showSearchEngineDialog() {
        val engines = SearchEngine.engines
        val activeId = SearchEngine.activeId(this)
        val dialogItems = engines.map { engine ->
            LucentDialogs.Item(engine.title, iconRes = R.drawable.ic_search, checked = engine.id == activeId)
        }
        LucentDialogs.sheet(this, getString(R.string.settings_search_engine_sheet), dialogItems) { index ->
            val engine = engines[index]
            SearchEngine.setActiveId(this, engine.id)
            android.widget.Toast.makeText(this, getString(R.string.settings_search_engine_prefix, engine.title), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun showStartPageDialog() {
        val minimal = BrowserPrefs.isMinimalStartPage(this)
        LucentDialogs.sheet(
            this,
            getString(R.string.settings_start_page),
            listOf(
                LucentDialogs.Item(getString(R.string.settings_start_page_full), subtitle = getString(R.string.settings_start_page_full_sub), iconRes = R.drawable.ic_home, checked = !minimal),
                LucentDialogs.Item(getString(R.string.settings_start_page_minimal), subtitle = getString(R.string.settings_start_page_minimal_sub), iconRes = R.drawable.ic_search, checked = minimal),
            )
        ) { index ->
            BrowserPrefs.setStartPageStyle(
                this,
                if (index == 0) BrowserPrefs.START_PAGE_FULL else BrowserPrefs.START_PAGE_MINIMAL
            )
            val active = tabs.getOrNull(activeIndex)
            if (active != null && active.atStartPage)
                startPage.refresh(visitStore)
        }
    }

    private fun clearVisits() {
        LucentDialogs.confirm(
            this,
            getString(R.string.settings_clear_history_confirm),
            getString(R.string.settings_clear_history_message),
            getString(R.string.settings_clear)
        ) {
            visitStore.clear()
            File(filesDir, "favicons").deleteRecursively()
            val active = tabs.getOrNull(activeIndex)
            if (active != null && active.atStartPage)
                startPage.refresh(visitStore)
        }
    }

    private fun hideSoftKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(binding.urlEditText.windowToken, 0)
    }

    // Плашка «Скачивание» над адресной строкой: движок не присылает прогресс в процентах,
    // поэтому индикатор неопределённый. Плашка не блокирует страницу и исчезает по готовности.
    // 0.3.1-fix: отдельного счётчика загрузок больше нет (он не уменьшался после завершения/отмены).
    // «Загрузка уже идёт» проверяем по реальному состоянию движка (DownloadsRepo: InProgress/Paused).
    // Предупреждение «это может установить приложение» уже показывали в этой сессии.
    private var installWarningShown: Boolean = false

    private var downloadNotice: android.view.View? = null
    // B4: имя/путь файла на плашке и таймаут-страховка. Нужны, чтобы снять плашку по failed/canceled
    // (раньше она висела до 10-минутного таймаута) и не держать Activity в Handler после onDestroy.
    private var downloadNoticeName: String = ""
    private var downloadNoticePath: String = ""
    private var downloadNoticeTimeout: Runnable? = null
    private val downloadNoticeHandler = android.os.Handler(android.os.Looper.getMainLooper())
    /** Путь, выданный downloadPathFor последней загрузке: имя движок может дедуплицировать (file-1.ext). */
    private var lastRequestedDownloadPath: String = ""

    /**
     * Куда сохранить скачиваемый файл. Пишем в каталог приложения для загрузок:
     * в общий Downloads на Android 10+ без MediaStore не записать.
     */
    /** Движок начал загрузку: показываем плашку «Скачивание» над адресной строкой. */
    fun onDownloadStarted(name: String) {
        showDownloadProgress(name, lastRequestedDownloadPath)
        lastRequestedDownloadPath = ""
    }

    /**
     * 0.3.1: движок прислал состояние загрузки (added/updated) — JSON из FileDownloader::Download.
     * Вызывается на главном потоке (native делает Core::deferred_invoke), поэтому можно сразу
     * уведомлять экран «Загрузки». Хранилище — DownloadsRepo, так что состояние живо и при закрытом экране.
     */
    fun onDownloadStateChanged(json: String) {
        DownloadsRepo.onEngineState(json)
        onDownloadOutcome(json)
    }

    /**
     * B4: видимый итог загрузки, кроме успеха. Старт показывает плашка (onDownloadStarted),
     * успех — шторка «Открыть/Поделиться» (onDownloadFinished). Неудача раньше была видна только
     * в списке «Загрузки»: плашка висела до 10-минутной страховки, а пользователь ничего не видел.
     * Теперь плашку этого файла снимаем (сверяем путь — имя движок мог дедуплицировать) и
     * показываем тост с именем файла; отмена — просто снимаем плашку без тоста.
     */
    private fun onDownloadOutcome(json: String) {
        val state = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return
        val status = state.optString("status")
        if (status != DownloadsRepo.STATUS_FAILED && status != DownloadsRepo.STATUS_CANCELED)
            return
        val name = state.optString("name")
        val path = state.optString("path")
        val isNoticeEntry = (downloadNoticePath.isNotEmpty() && path == downloadNoticePath) ||
            (downloadNoticeName.isNotEmpty() && name == downloadNoticeName)
        if (isNoticeEntry)
            dismissDownloadNotice()
        if (status != DownloadsRepo.STATUS_FAILED || isFinishing || isDestroyed)
            return
        val url = state.optString("url")
        val label = name.ifEmpty { url.substringAfterLast('/') }.take(60)
        val message = if (label.isEmpty()) getString(R.string.download_failed_generic)
            else getString(R.string.download_failed_toast, label)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    /** 0.3.1: запись загрузки убрана движком (download_removed). */
    fun onDownloadRemoved(id: Long) {
        DownloadsRepo.onEngineRemoved(id)
    }

    fun downloadPathFor(suggestedName: String): String {
        // «Загрузка уже идёт» — только если движок прямо сейчас держит InProgress/Paused загрузку.
        // Сверяемся со свежим снимком движка (а не с накопленным счётчиком): после Completed/Canceled/
        // Failed старая загрузка не должна давать ложную шторку «Скачать ещё один файл?».
        val pending = DownloadsRepo.syncFromEngineAndCheckActive()
        val path = makeDownloadPath(suggestedName)
        // B4: запоминаем выданный путь до onDownloadStarted (имя на плашке может отличаться из-за дедупликации).
        lastRequestedDownloadPath = path
        if (pending) {
            // Движок зовёт downloadPathFor на главном потоке, поэтому блокировать его нельзя: показываем
            // шторку «Скачать ещё один файл?» и возвращаем путь; при отказе удалим файл по завершении.
            anotherName = suggestedName
            anotherPath = path
            anotherDecision = null
            anotherFinishedPath = null
            showAnotherDownloadSheet(suggestedName)
        } else {
            // Активной загрузки нет — прошлый guard (например, отменённая вторая загрузка) больше не актуален.
            resetAnotherGuard()
        }
        return path
    }

    private fun isInstallerName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext == "apk" || ext == "apks" || ext == "xapk" || ext == "apkm" || ext == "obb"
    }

    private fun makeDownloadPath(suggestedName: String): String {
        val dir = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: filesDir
        if (!dir.exists())
            dir.mkdirs()
        val safe = suggestedName.replace(Regex("[^A-Za-zА-Яа-я0-9._ -]"), "_").ifEmpty { "download.bin" }
        val dot = safe.lastIndexOf('.')
        val base = if (dot > 0) safe.substring(0, dot) else safe
        val extension = if (dot > 0) safe.substring(dot) else ""
        var file = File(dir, safe)
        var index = 1
        while (file.exists()) {
            file = File(dir, "$base-$index$extension")
            index++
        }
        return file.absolutePath
    }

    // 0.2.6: асинхронные guard'ы загрузок. downloadPathFor вызывается на главном потоке — блокировать
    // его диалогом нельзя (был бы дедлок), поэтому вопрос задаём неблокирующей шторкой, а файл при
    // отказе удаляем по завершении загрузки.
    private var anotherName: String? = null
    private var anotherPath: String? = null
    private var anotherDecision: Boolean? = null
    private var anotherFinishedPath: String? = null

    private fun showAnotherDownloadSheet(name: String) {
        if (isFinishing || isDestroyed)
            return
        LucentDialogs.sheet(
            this,
            getString(R.string.download_another_title),
            listOf(
                LucentDialogs.Item(title = getString(R.string.download_another_message, name), iconRes = R.drawable.ic_download),
                LucentDialogs.Item(getString(R.string.download_another_download), iconRes = R.drawable.ic_download, accent = true),
                LucentDialogs.Item(getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
            onDismiss = { onAnotherDownloadAnswer(false) },
        ) { index -> onAnotherDownloadAnswer(index == 1) }
    }

    private fun onAnotherDownloadAnswer(confirmed: Boolean) {
        if (anotherDecision != null)
            return
        anotherDecision = confirmed
        val name = anotherName
        val path = anotherFinishedPath
        if (path != null && name != null) {
            // Файл уже скачался, пока спрашивали.
            resetAnotherGuard()
            if (confirmed) finishDownload(name, path) else deleteDownloadedFile(name, path)
        }
    }

    private fun resetAnotherGuard() {
        anotherName = null
        anotherPath = null
        anotherDecision = null
        anotherFinishedPath = null
    }

    private fun deleteDownloadedFile(name: String, path: String) {
        android.util.Log.i("LadybirdDownload", "отмена загрузки $name -> удаляю $path")
        try {
            File(path).delete()
        } catch (_: Exception) {
        }
        // Открытый экран «Загрузки» мог уже показать строку этого файла — просим пересканировать каталог.
        DownloadsRepo.notifyFilesChanged()
        android.widget.Toast.makeText(this, getString(R.string.download_cancelled), android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun showInstallWarning(name: String, path: String) {
        if (isFinishing || isDestroyed)
            return
        // 0.3.1-fix: файл уже скачан — это предложение установить приложение, а не «скачать».
        // «Не сейчас», тап мимо шторки и «Назад» только закрывают предложение: файл не удаляем,
        // установку не запускаем, cancelDownload не вызываем.
        LucentDialogs.sheet(
            this,
            getString(R.string.download_install_title),
            listOf(
                LucentDialogs.Item(title = name, subtitle = getString(R.string.download_install_message), iconRes = R.drawable.ic_download),
                LucentDialogs.Item(getString(R.string.download_install_install), iconRes = R.drawable.ic_check_circle, accent = true),
                LucentDialogs.Item(getString(R.string.download_install_later), iconRes = R.drawable.ic_close),
            ),
        ) { index ->
            if (index == 1)
                openDownloadedFile(name, path)
        }
    }

    private fun showDownloadedSheet(name: String, path: String) {
        // Копия в общую папку «Загрузки», чтобы файл был виден в системе.
        DownloadsRepo.publish(this, name, path)?.let { uri ->
            android.util.Log.i("LadybirdDownload", "опубликован в MediaStore: $uri")
        }
        val items = listOf(
            LucentDialogs.Item(getString(R.string.download_open), subtitle = name, iconRes = R.drawable.ic_download),
            LucentDialogs.Item(getString(R.string.download_share), iconRes = R.drawable.ic_share),
        )
        LucentDialogs.sheet(this, getString(R.string.download_title), items) { index ->
            when (index) {
                0 -> openDownloadedFile(name, path)
                1 -> shareDownloadedFile(name, path)
            }
        }
    }

    /** Установщик — предупреждаем один раз за сессию, иначе обычная шторка «Открыть/Поделиться». */
    private fun finishDownload(name: String, path: String) {
        if (isInstallerName(name) && !installWarningShown) {
            installWarningShown = true
            showInstallWarning(name, path)
            return
        }
        showDownloadedSheet(name, path)
    }

    /** Файл скачался: guard'ы (вторая загрузка/установщик), затем шторка «Открыть/Поделиться». */
    fun onDownloadFinished(name: String, path: String) {
        android.util.Log.i("LadybirdDownload", "скачан $name -> $path")
        dismissDownloadNotice()
        // Вторая и последующие загрузки: спрашиваем «Скачать ещё один?». Сопоставляем по выданному пути
        // (имя файла могло измениться из-за дедупликации: test1.txt → test1-1.txt). Если файл уже готов — ждём ответа.
        if (anotherPath != null && path == anotherPath) {
            when (anotherDecision) {
                null -> {
                    anotherFinishedPath = path
                    return
                }
                false -> {
                    resetAnotherGuard()
                    deleteDownloadedFile(name, path)
                    return
                }
                true -> {
                    resetAnotherGuard()
                }
            }
        }
        finishDownload(name, path)
    }

    /** Плашка о начале загрузки над адресной строкой: тап открывает список загрузок. */
    private fun showDownloadNotice(name: String, path: String) {
        android.util.Log.i("LadybirdDownload", "DL-NOTICE показываю плашку для $name")
        dismissDownloadNotice()
        if (isFinishing || isDestroyed)
            return

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.accent)
            }
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        row.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_download)
            setColorFilter(palette.accent)
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) }
        })
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        texts.addView(TextView(this).apply {
            text = getString(R.string.download_in_progress)
            setTextColor(palette.dim)
            textSize = 11f
            isAllCaps = true
            letterSpacing = 0.06f
            setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        })
        texts.addView(TextView(this).apply {
            text = name
            setTextColor(palette.text)
            textSize = 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        })
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(row)

        // Тонкая полоска неопределённого прогресса под текстом.
        card.addView(android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(
                palette.accent
            )
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(3),
        ).apply { topMargin = dp(10) })

        card.isClickable = true
        card.setOnClickListener {
            dismissDownloadNotice()
            startActivity(android.content.Intent(this, DownloadsActivity::class.java))
        }

        // Кладём плашку в контейнер страницы (над нижней панелью): PopupWindow поверх
        // SurfaceView с содержимым страницы на части устройств не рисуется.
        val container = findViewById<android.view.ViewGroup>(R.id.web_view_container)
        // Нижняя панель лежит поверх содержимого страницы, поэтому поднимаем плашку
        // на её высоту, иначе она прячется за адресной строкой.
        val barHeight = if (binding.bottomBar.height > 0) binding.bottomBar.height else dp(64)
        val params = android.widget.FrameLayout.LayoutParams(dp(260), android.widget.FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = android.view.Gravity.BOTTOM or android.view.Gravity.START
            leftMargin = dp(12)
            bottomMargin = barHeight + dp(10)
        }
        card.alpha = 1f
        container.addView(card, params)
        downloadNotice = card
        downloadNoticeName = name
        downloadNoticePath = path
        android.util.Log.i("LadybirdDownload", "DL-NOTICE плашка добавлена")
    }

    private fun dismissDownloadNotice() {
        downloadNoticeTimeout?.let { downloadNoticeHandler.removeCallbacks(it) }
        downloadNoticeTimeout = null
        downloadNoticeName = ""
        downloadNoticePath = ""
        val notice = downloadNotice ?: return
        downloadNotice = null
        (notice.parent as? android.view.ViewGroup)?.removeView(notice)
    }

    /** Неопределённый индикатор на время скачивания; страховка — 10 минут. */
    private fun showDownloadProgress(name: String, path: String) {
        showDownloadNotice(name, path)
        // B4: страховочный таймаут отменяем при закрытии плашки (dismissDownloadNotice), а onDestroy
        // снимает и плашку, и Runnable — старая Activity не висит в главном Handler 10 минут.
        val timeout = Runnable { dismissDownloadNotice() }
        downloadNoticeTimeout = timeout
        downloadNoticeHandler.postDelayed(timeout, 10 * 60 * 1000L)
    }

    /** MIME по расширению — чтобы система открыла файл нужным приложением. */
    private fun mimeTypeFor(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "zip" -> "application/zip"
            "txt" -> "text/plain"
            "html", "htm" -> "text/html"
            "json" -> "application/json"
            else -> "*/*"
        }
    }

    private fun fileUriFor(path: String): android.net.Uri {
        return androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", File(path))
    }

    private fun openDownloadedFile(name: String, path: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(fileUriFor(path), mimeTypeFor(name))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (error: Exception) {
            android.util.Log.w("LadybirdDownload", "не удалось открыть $path: ${error.message}")
            Toast.makeText(this, getString(R.string.download_no_app), Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareDownloadedFile(name: String, path: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeTypeFor(name)
                putExtra(Intent.EXTRA_STREAM, fileUriFor(path))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, getString(R.string.download_share)))
        } catch (error: Exception) {
            android.util.Log.w("LadybirdDownload", "не удалось поделиться $path: ${error.message}")
        }
    }

    /**
     * Внешняя ссылка (tel:, mailto:, market:, tg:, intent://) — отдаём системе.
     * Возвращаем true, если какое-то приложение согласилось её открыть.
     */
    // 0.2.5: intent:// с browser_fallback_url — показываем подтверждение (хост), а не навигируем молча.
    private fun confirmExternalFallback(fallback: String) {
        val host = try { android.net.Uri.parse(fallback).host ?: fallback } catch (error: Exception) { fallback }
        LucentDialogs.sheet(
            this,
            getString(R.string.external_link_title),
            listOf(
                LucentDialogs.Item(title = host, iconRes = R.drawable.ic_globe),
                LucentDialogs.Item(title = getString(R.string.external_link_open), iconRes = R.drawable.ic_forward, accent = true),
                LucentDialogs.Item(title = getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
        ) { index ->
            if (index == 1)
                navigateToUserInput(fallback)
        }
    }

    fun openExternalUrl(url: String): Boolean {
        return try {
            val intent = if (url.startsWith("intent:", ignoreCase = true)) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            } else {
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (error: Exception) {
            android.util.Log.w("LadybirdNav", "внешняя ссылка не открылась: $url (${error.message})")
            // Для intent:// с fallback-адресом пробуем открыть его как обычную ссылку.
            if (url.startsWith("intent:", ignoreCase = true)) {
                val fallback = try {
                    Intent.parseUri(url, Intent.URI_INTENT_SCHEME)?.getStringExtra("browser_fallback_url")
                } catch (inner: Exception) {
                    null
                }
                if (!fallback.isNullOrEmpty()) {
                    // 0.2.5: не открываем browser_fallback_url молча (open-redirect/phishing) — сначала спрашиваем.
                    runOnUiThread { confirmExternalFallback(fallback) }
                    return true
                }
            }
            false
        }
    }

    private fun scheduleEventLoop() {
        mainExecutor.execute {
            execMainEventLoop()
        }
    }




    /**
     * WebGPU Q6 A0 (Limes 0.5): zero-copy WebGPU-слой.
     * Флаг webgpu-layer.flag (opt-in, persistent; удалить файл — выключить). Отдельный SurfaceView
     * в области контента (поверх presentSurfaceView D2-композитора; окно остаётся сверху — тулбар
     * и подпись видны). Surface уходит в :Compositor → WebGpuLayer: wgpu 29 рендерит треугольник в
     * свой VkImage, Skia Ganesh на том же wgpu-VkDevice рисует его в VkSwapchainKHR на wgpu-VkDevice,
     * vkQueuePresentKHR презентует. Ни AHB, ни CPU-копий, ни второго VkDevice в горячем пути.
     * D2-композитор/страница/WebGL не меняются; CPU-copy-оверлей (webgpu-spike.flag) остаётся отдельно.
     */
    private var webGpuLayerView: android.view.SurfaceView? = null
    private var lastWebGpuLayerWidth = 0
    private var lastWebGpuLayerHeight = 0
    private var webGpuInlineVisible = false
    private var webGpuLastLeft = Int.MIN_VALUE
    private var webGpuLastTop = Int.MIN_VALUE
    private var webGpuLastWidth = -1
    private var webGpuLastHeight = -1

    // A1: rect элемента [data-webgpu] (или помеченного getContext("webgpu") канваса) в device px относительно viewport.
    private val WEBGPU_RECT_JS =
        "(function(){try{var e=document.querySelector('[data-webgpu],[data-limes-webgpu]');if(!e)return JSON.stringify({none:1});var r=e.getBoundingClientRect();var d=window.devicePixelRatio||1;return JSON.stringify({x:r.left*d,y:r.top*d,w:r.width*d,h:r.height*d,dpr:d});}catch(e){return JSON.stringify({none:1});}})()"

    // I5: все WebGPU-канвасы страницы: настоящие (помечены при getContext("webgpu")) плюс тестовые [data-webgpu].
    private val WEBGPU_CANVASES_JS =
        "(function(){try{var els=document.querySelectorAll('[data-limes-webgpu],[data-webgpu]');var out=[];var d=window.devicePixelRatio||1;for(var i=0;i<els.length;i++){var e=els[i];if(!e||!e.getBoundingClientRect)continue;var r=e.getBoundingClientRect();if(r.width<2||r.height<2)continue;out.push({x:r.left*d,y:r.top*d,w:r.width*d,h:r.height*d});}return JSON.stringify({list:out});}catch(e){return JSON.stringify({list:[]});}})()"

    private var webGpuLayerAutoMode = false
    private var webGpuLastLayoutKey = ""
    private var webGpuAutoPollHandler: android.os.Handler? = null

    // I5: creates the layer surface view (used by legacy inline mode and by auto mode on demand).
    private fun createWebGpuLayerSurfaceView(): android.view.SurfaceView {
        val surfaceView = android.view.SurfaceView(this)
        surfaceView.holder.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                try {
                    val intent = android.content.Intent(this@LadybirdActivity, CompositorService::class.java)
                    intent.putExtra("webgpu_surface", holder.surface)
                    val frame = holder.surfaceFrame
                    lastWebGpuLayerWidth = frame.width()
                    lastWebGpuLayerHeight = frame.height()
                    startService(intent)
                    android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: Surface отправлен композитору (${frame.width()}x${frame.height()})")
                } catch (error: Throwable) {
                    android.util.Log.w("Ladybird", "WGPU_ZC_LAYER: не удалось отдать Surface: $error")
                }
            }

            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) {
                if (width <= 0 || height <= 0)
                    return
                if (width == lastWebGpuLayerWidth && height == lastWebGpuLayerHeight)
                    return
                lastWebGpuLayerWidth = width
                lastWebGpuLayerHeight = height
                try {
                    val intent = android.content.Intent(this@LadybirdActivity, CompositorService::class.java)
                    intent.putExtra("webgpu_surface", holder.surface)
                    startService(intent)
                    android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: Surface обновлён под размер ${width}x${height}")
                } catch (error: Throwable) {
                    android.util.Log.w("Ladybird", "WGPU_ZC_LAYER: не удалось обновить Surface: $error")
                }
            }

            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                try {
                    val intent = android.content.Intent(this@LadybirdActivity, CompositorService::class.java)
                    intent.action = "clear_webgpu_surface"
                    startService(intent)
                    android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: Surface уничтожен, слой остановлен")
                } catch (error: Throwable) {
                    android.util.Log.w("Ladybird", "WGPU_ZC_LAYER: не удалось остановить слой: $error")
                }
            }
        })
        // Тач пробрасываем в активный WebView: offset = позиция слоя в WebView.
        surfaceView.setOnTouchListener { _, event ->
            val web = tabs.getOrNull(activeIndex)?.webView
            if (web != null) {
                val copy = android.view.MotionEvent.obtain(event)
                copy.offsetLocation(surfaceView.x - web.x, surfaceView.y - web.y)
                web.dispatchTouchEvent(copy)
                copy.recycle()
            }
            true
        }
        return surfaceView
    }

    /**
     * WebGPU Q6 A0/A1/I5: zero-copy WebGPU-слой.
     * - Если есть webgpu-layer.flag (debug/override): legacy-режим. webgpu-layer-inline.flag — inline по
     *   [data-webgpu]/[data-limes-webgpu]; без inline-флага — A0 full-content.
     * - Иначе (по умолчанию, без флагов): АВТО-режим — слой создаётся/показывается сам, когда на странице
     *   есть <canvas> с getContext("webgpu") (он помечается data-limes-webgpu в WebContent), и
     *   позиционируется по объединяющему rect'у WebGPU-канвасов; нет канвасов — слой скрыт/остановлен.
     */
    private fun maybeOfferWebGpuLayer() {
        val flag = java.io.File(getExternalFilesDir(null), "webgpu-layer.flag")
        val inlineFlag = java.io.File(getExternalFilesDir(null), "webgpu-layer-inline.flag")
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)) {
            android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: Vulkan недоступен, слой не создаём")
            return
        }
        if (flag.exists()) {
            val inlineMode = inlineFlag.exists()
            val surfaceView = createWebGpuLayerSurfaceView()
            webGpuLayerView = surfaceView
            if (inlineMode) {
                // A1 legacy: inline rect. SurfaceView стартует невидимым 8x8; rect из [data-webgpu] двигает его.
                surfaceView.visibility = android.view.View.INVISIBLE
                binding.webViewContainer.addView(surfaceView, android.widget.FrameLayout.LayoutParams(8, 8))
                val handler = android.os.Handler(mainLooper)
                val poll = object : Runnable {
                    override fun run() {
                        if (isFinishing || isDestroyed) return
                        val web = tabs.getOrNull(activeIndex)?.webView
                        if (web != null) {
                            try {
                                web.evaluateJavascript(WEBGPU_RECT_JS, 300L) { result ->
                                    if (result.ok) applyWebGpuInlineRect(result.value, web, surfaceView)
                                }
                            } catch (_: Throwable) {
                            }
                        }
                        handler.postDelayed(this, 120L)
                    }
                }
                handler.postDelayed(poll, 1500L)
                android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: inline-режим (webgpu-layer-inline.flag): rect из [data-webgpu]")
            } else {
                binding.webViewContainer.addView(
                    surfaceView,
                    android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
                android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: full-content SurfaceView добавлен (webgpu-layer.flag; HUD рисует Skia)")
            }
            return
        }
        // I5: auto mode — no flags: poll for real WebGPU canvases (marked in WebContent on getContext("webgpu")).
        webGpuLayerAutoMode = true
        android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: авто-режим (без флагов): слой включается при появлении canvas с getContext('webgpu')")
        val handler = android.os.Handler(mainLooper)
        webGpuAutoPollHandler = handler
        val poll = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                val web = tabs.getOrNull(activeIndex)?.webView
                if (web != null) {
                    try {
                        web.evaluateJavascript(WEBGPU_CANVASES_JS, 300L) { result ->
                            if (result.ok) applyWebGpuAutoCanvases(result.value, web)
                        }
                    } catch (_: Throwable) {
                    }
                }
                handler.postDelayed(this, 150L)
            }
        }
        handler.postDelayed(poll, 700L)
    }

    // I5: auto mode: one inline layer over the union of the WebGPU canvas rects; hidden when none.
    private fun applyWebGpuAutoCanvases(json: String, web: WebView) {
        try {
            val obj = org.json.JSONObject(json)
            val arr = obj.optJSONArray("list")
            var minX = Int.MAX_VALUE
            var minY = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var maxY = Int.MIN_VALUE
            var count = 0
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val x = o.optDouble("x", 0.0).toInt()
                    val y = o.optDouble("y", 0.0).toInt()
                    val w = o.optDouble("w", 0.0).toInt()
                    val h = o.optDouble("h", 0.0).toInt()
                    if (w < 16 || h < 16) continue
                    if (x < minX) minX = x
                    if (y < minY) minY = y
                    if (x + w > maxX) maxX = x + w
                    if (y + h > maxY) maxY = y + h
                    count++
                }
            }
            val existing = webGpuLayerView
            if (count == 0) {
                if (webGpuLastLayoutKey != "") {
                    webGpuLastLayoutKey = ""
                    try {
                        val li = android.content.Intent(this@LadybirdActivity, CompositorService::class.java)
                        li.action = "webgpu_layout"
                        li.putExtra("webgpu_rects", IntArray(0))
                        startService(li)
                    } catch (_: Throwable) {
                    }
                }
                if (existing != null) hideWebGpuInline(existing)
                return
            }
            val surfaceView = existing ?: createWebGpuLayerSurfaceView().also {
                webGpuLayerView = it
                it.visibility = android.view.View.INVISIBLE
                binding.webViewContainer.addView(it, android.widget.FrameLayout.LayoutParams(8, 8))
            }
            val webLoc = IntArray(2)
            web.getLocationInWindow(webLoc)
            val containerLoc = IntArray(2)
            binding.webViewContainer.getLocationInWindow(containerLoc)
            val left = minX + (webLoc[0] - containerLoc[0])
            val top = minY + (webLoc[1] - containerLoc[1])
            val w = maxX - minX
            val h = maxY - minY
            val cw = binding.webViewContainer.width
            val ch = binding.webViewContainer.height
            if (left + w <= 0 || top + h <= 0 || left >= cw || top >= ch) {
                hideWebGpuInline(surfaceView)
                return
            }
            // I5: layout of the canvases inside the union surface (surface pixels, canvas order).
            val rectList = ArrayList<Int>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val rx = o.optDouble("x", 0.0).toInt()
                    val ry = o.optDouble("y", 0.0).toInt()
                    val rw = o.optDouble("w", 0.0).toInt()
                    val rh = o.optDouble("h", 0.0).toInt()
                    if (rw < 16 || rh < 16) continue
                    rectList.add(rx - minX)
                    rectList.add(ry - minY)
                    rectList.add(rw)
                    rectList.add(rh)
                }
            }
            val layoutKey = rectList.joinToString(",")
            if (layoutKey != webGpuLastLayoutKey) {
                webGpuLastLayoutKey = layoutKey
                try {
                    val li = android.content.Intent(this@LadybirdActivity, CompositorService::class.java)
                    li.action = "webgpu_layout"
                    li.putExtra("webgpu_rects", rectList.toIntArray())
                    startService(li)
                    android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: auto layout отправлен: canvas'ов=$count rects=$layoutKey")
                } catch (_: Throwable) {
                }
            }
            if (!webGpuInlineVisible || left != webGpuLastLeft || top != webGpuLastTop || w != webGpuLastWidth || h != webGpuLastHeight) {
                webGpuLastLeft = left
                webGpuLastTop = top
                webGpuLastWidth = w
                webGpuLastHeight = h
                val params = android.widget.FrameLayout.LayoutParams(w, h)
                params.leftMargin = left
                params.topMargin = top
                surfaceView.layoutParams = params
                if (!webGpuInlineVisible) {
                    webGpuInlineVisible = true
                    surfaceView.visibility = android.view.View.VISIBLE
                    android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: auto inline rect показан: x=$left y=$top ${w}x$h (canvas'ов: $count)")
                } else {
                    android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: auto inline rect обновлён: x=$left y=$top ${w}x$h (canvas'ов: $count)")
                }
            }
        } catch (error: Throwable) {
            android.util.Log.w("Ladybird", "WGPU_ZC_LAYER: applyWebGpuAutoCanvases: $error")
        }
    }

    // A1: применяет rect канваса [data-webgpu] (device px относительно viewport WebView) к слою.
    private fun applyWebGpuInlineRect(json: String, web: WebView, surfaceView: android.view.SurfaceView) {
        try {
            val obj = org.json.JSONObject(json)
            if (obj.has("none")) {
                hideWebGpuInline(surfaceView)
                return
            }
            val w = obj.optDouble("w", 0.0).toInt()
            val h = obj.optDouble("h", 0.0).toInt()
            if (w < 16 || h < 16) {
                hideWebGpuInline(surfaceView)
                return
            }
            val webLoc = IntArray(2)
            web.getLocationInWindow(webLoc)
            val containerLoc = IntArray(2)
            binding.webViewContainer.getLocationInWindow(containerLoc)
            val left = obj.optDouble("x", 0.0).toInt() + (webLoc[0] - containerLoc[0])
            val top = obj.optDouble("y", 0.0).toInt() + (webLoc[1] - containerLoc[1])
            val cw = binding.webViewContainer.width
            val ch = binding.webViewContainer.height
            // Culling: rect целиком вне контентной области → скрываем слой (stop); вернётся — покажем.
            if (left + w <= 0 || top + h <= 0 || left >= cw || top >= ch) {
                hideWebGpuInline(surfaceView)
                return
            }
            if (!webGpuInlineVisible || left != webGpuLastLeft || top != webGpuLastTop || w != webGpuLastWidth || h != webGpuLastHeight) {
                webGpuLastLeft = left
                webGpuLastTop = top
                webGpuLastWidth = w
                webGpuLastHeight = h
                // Частично за пределами контента: rect остаётся полным; окно (тулбар/статус-бар) рисуется
                // над non-top SurfaceView, поэтому выход за контентную область визуально обрезается хромом.
                val params = android.widget.FrameLayout.LayoutParams(w, h)
                params.leftMargin = left
                params.topMargin = top
                surfaceView.layoutParams = params
                if (!webGpuInlineVisible) {
                    webGpuInlineVisible = true
                    surfaceView.visibility = android.view.View.VISIBLE
                    android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: inline rect показан: x=$left y=$top ${w}x$h")
                } else {
                    android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: inline rect обновлён: x=$left y=$top ${w}x$h")
                }
            }
        } catch (error: Throwable) {
            android.util.Log.w("Ladybird", "WGPU_ZC_LAYER: applyWebGpuInlineRect: $error")
        }
    }

    private fun hideWebGpuInline(surfaceView: android.view.SurfaceView) {
        if (webGpuInlineVisible) {
            webGpuInlineVisible = false
            webGpuLastWidth = -1
            webGpuLastHeight = -1
            surfaceView.visibility = android.view.View.INVISIBLE
            android.util.Log.i("Ladybird", "WGPU_ZC_LAYER: inline rect вне вьюпорта/скрыт — слой скрыт")
        }
    }

    /**
     * Zero-copy примитивы: создаём HardwareBuffer (RGBA), отдаём композитору по Binder (Parcelable
     * HardwareBuffer переносит fd), композитор рисует в него через Vulkan, а UI показывает
     * результат как hardware Bitmap — без копирования через CPU.
     */
    private fun maybeRunHardwareBufferShareTest() {
        // WebGPU Q6 spike: webgpu-spike.flag (opt-in, persistent — delete the file to disable).
        // The compositor draws the wgpu->readback->AHB->Skia image over the swapchain frame
        // (see Services/Compositor/WebGpuSpike.cpp); the UI only adds a caption label on top.
        val webgpuFlag = java.io.File(getExternalFilesDir(null), "webgpu-spike.flag")
        if (webgpuFlag.exists()) {
            android.os.Handler(mainLooper).postDelayed({
                try {
                    val label = android.widget.TextView(this)
                    label.text = "WebGPU Q6 · Limes + wgpu 29 → readback → AHB → Skia Vulkan"
                    label.setTextColor(android.graphics.Color.WHITE)
                    label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
                    label.setPadding(28, 16, 28, 16)
                    label.setBackgroundColor(0x99000000.toInt())
                    val params = android.widget.FrameLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        android.view.Gravity.TOP or android.view.Gravity.START)
                    params.topMargin = 360
                    addContentView(label, params)
                    android.util.Log.i("Ladybird", "WGPU_LIMES: подпись оверлея показана (webgpu-spike.flag)")
                } catch (error: Throwable) {
                    android.util.Log.w("Ladybird", "WGPU_LIMES: не удалось показать подпись: $error")
                }
            }, 4500L)
        }
        val flag = java.io.File(getExternalFilesDir(null), "ahb-share-test.flag")
        if (!flag.exists()) return
        flag.delete()
        if (android.os.Build.VERSION.SDK_INT < 26) return
        val width = 256
        val height = 256
        val buffer = android.hardware.HardwareBuffer.create(
            width,
            height,
            android.hardware.HardwareBuffer.RGBA_8888,
            1,
            android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or
                android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or
                android.hardware.HardwareBuffer.USAGE_CPU_READ_OFTEN or
                android.hardware.HardwareBuffer.USAGE_CPU_WRITE_OFTEN,
        )
        try {
            val intent = android.content.Intent(this, CompositorService::class.java)
            intent.putExtra("paint_buffer", buffer)
            startService(intent)
        } catch (error: Throwable) {
            android.util.Log.w("Ladybird", "AHB-SHARE: не удалось отдать буфер: $error")
            buffer.close()
            return
        }
        // Показываем результат через hardware Bitmap: HWUI семплирует текстуру на GPU.
        android.os.Handler(mainLooper).postDelayed({
            try {
                val hardwareBitmap = android.graphics.Bitmap.wrapHardwareBuffer(buffer, android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
                if (hardwareBitmap == null) {
                    android.util.Log.w("Ladybird", "AHB-SHARE: wrapHardwareBuffer вернул null")
                } else {
                    val image = android.widget.ImageView(this)
                    image.setImageBitmap(hardwareBitmap)
                    addContentView(image, android.view.ViewGroup.LayoutParams(256, 256))
                    android.util.Log.i("Ladybird", "AHB-SHARE: hardware Bitmap показан")
                }
            } catch (error: Throwable) {
                android.util.Log.w("Ladybird", "AHB-SHARE: не удалось показать bitmap: $error")
            }
        }, 2500)
    }

    /**
     * Zero-copy презентация: если включён GPU-композитор, отдаём Surface процесса :Compositor
     * через Intent (Surface — Parcelable), чтобы он поднял там swapchain и рисовал кадры прямо в него.
     */
    private var lastPresentSurfaceWidth = 0
    private var lastPresentSurfaceHeight = 0

    // Частота дисплея из DisplayManager (Moto G60s: 120 Гц в 120 Гц режиме; fallback 60).
    private fun currentDisplayRefreshRate(): Float {
        val displayManager = getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
        val rate = displayManager?.getDisplay(0)?.getMode()?.refreshRate ?: 0f
        return if (rate > 0f) rate else 60f
    }

    private fun maybeOfferPresentSurface() {
        // Отдельный флаг: swapchain-презентация ещё в разработке (падает на teardown),
        // поэтому не включаем её вместе с рабочим GPU-режимом.
        // Zero-copy презентация включена по умолчанию: без неё GPU-кадр пришлось бы
        // вытаскивать обратно в CPU. Выключатель — файл swapchain-present-off.flag.
        val offFlag = java.io.File(getExternalFilesDir(null), "swapchain-present-off.flag")
        // Явное включение: gpu-compositor-on.flag включает zero-copy презентацию даже при
        // аварийном выключателе (используется для теста порта GPU-презентации).
        val onFlag = java.io.File(getExternalFilesDir(null), "gpu-compositor-on.flag")
        if (offFlag.exists() && !onFlag.exists()) return
        // GPU-композитор выключен аварийным флагом: рисуем как раньше, через CPU-битмап.
        val gpuOffFlag = java.io.File(getExternalFilesDir(null), "gpu-compositor-off.flag")
        if (gpuOffFlag.exists() && !onFlag.exists()) {
            android.util.Log.i("Ladybird", "SWAPCHAIN: GPU-композитор выключен флагом, остаёмся на CPU-отрисовке")
            return
        }
        // На устройствах без Vulkan этот путь не работает — остаёмся на обычной отрисовке.
        // Драйвер уже терял GPU-контекст: не включаем zero-copy снова (иначе ANR-цикл).
        if (java.io.File(getExternalFilesDir(null), "gpu-compositor-failed.flag").exists()) {
            android.util.Log.w("Ladybird", "SWAPCHAIN: GPU-путь отключён после потери контекста, работаем на CPU")
            return
        }
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)) {
            android.util.Log.i("Ladybird", "SWAPCHAIN: Vulkan на устройстве недоступен, остаёмся на CPU-отрисовке")
            return
        }
        val surfaceView = android.view.SurfaceView(this)
        presentSurfaceView = surfaceView
        surfaceView.holder.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                try {
                    val intent = android.content.Intent(this@LadybirdActivity, CompositorService::class.java)
                    intent.putExtra("present_surface", holder.surface)
                    intent.putExtra("present_surface_frame_rate", currentDisplayRefreshRate())
                    val frame = holder.surfaceFrame
                    lastPresentSurfaceWidth = frame.width()
                    lastPresentSurfaceHeight = frame.height()
                    startService(intent)
                    // Частота могла прийти до создания контекста композитора: применяем заново,
                    // когда поверхность презентации (swapchain) уже существует.
                    tabs.forEach { it.webView?.applySystemDisplayRefreshRate() }
                    android.util.Log.i("Ladybird", "SWAPCHAIN: Surface отправлен композитору")
                } catch (error: Throwable) {
                    android.util.Log.w("Ladybird", "SWAPCHAIN: не удалось отдать Surface: $error")
                }
            }

            override fun surfaceChanged(
                holder: android.view.SurfaceHolder,
                format: Int,
                width: Int,
                height: Int,
            ) {
                if (width <= 0 || height <= 0)
                    return
                if (width == lastPresentSurfaceWidth && height == lastPresentSurfaceHeight)
                    return
                // Размер изменился: старый swapchain невалиден, отдаём Surface заново.
                lastPresentSurfaceWidth = width
                lastPresentSurfaceHeight = height
                try {
                    val intent = android.content.Intent(this@LadybirdActivity, CompositorService::class.java)
                    intent.putExtra("present_surface", holder.surface)
                    intent.putExtra("present_surface_frame_rate", currentDisplayRefreshRate())
                    startService(intent)
                    // Повторное применение на случай, если контекст появился после прошлого раза.
                    tabs.forEach { it.webView?.applySystemDisplayRefreshRate() }
                    android.util.Log.i("Ladybird", "SWAPCHAIN: Surface обновлён под новый размер ${width}x${height}")
                } catch (error: Throwable) {
                    android.util.Log.w("Ladybird", "SWAPCHAIN: не удалось обновить Surface: $error")
                }
            }

            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                // Surface уничтожен: композитор должен освободить swapchain, иначе будет
                // презентовать в мёртвую поверхность и падать.
                try {
                    val intent = android.content.Intent(this@LadybirdActivity, CompositorService::class.java)
                    intent.action = "clear_present_surface"
                    startService(intent)
                    android.util.Log.i("Ladybird", "SWAPCHAIN: Surface уничтожен, презентация остановлена")
                } catch (error: Throwable) {
                    android.util.Log.w("Ladybird", "SWAPCHAIN: не удалось остановить презентацию: $error")
                }
            }
        })
        // Для теста достаточно маленькой поверхности: swapchain проверит путь present.
        // Поверхность страницы: только область контента, панель браузера остаётся видимой.
        binding.webViewContainer.addView(
            surfaceView,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        // Страницу рисует композитор — но только если GPU-бэкенд действительно поднялся.
        // Композитор отмечает это файлом-маркером; без него кадры идут через CPU-битмап,
        // и UI обязан рисовать его сам, иначе экран останется чёрным.
        // Опрос маркера до ~4 с (40 × 100 мс): холодный старт CompositorService может занять
        // больше 1.2 с, а при recreate() (смена темы) маркер уже на месте — включаемся сразу.
        val gpuMarker = java.io.File(getExternalFilesDir(null), "gpu-compositor-active.flag")
        var gpuPollAttempts = 0
        val gpuPoll = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                if (gpuMarker.exists()) {
                    runCatching { view.externalPresentationActive = true }
                    android.util.Log.i(
                        "Ladybird",
                        "SWAPCHAIN: GPU-композитор активен, включаем zero-copy презентацию" +
                            " (poll=$gpuPollAttempts)",
                    )
                    return
                }
                if (gpuPollAttempts >= 40) {
                    android.util.Log.w("Ladybird", "SWAPCHAIN: GPU-композитор не поднялся, остаёмся на CPU-отрисовке")
                    runCatching { view.externalPresentationActive = false }
                    // Убираем SurfaceView: он бесполезен без GPU-кадров и закрывает CPU-битмап.
                    runCatching {
                        (surfaceView.parent as? android.view.ViewGroup)?.removeView(surfaceView)
                    }
                    if (presentSurfaceView === surfaceView)
                        presentSurfaceView = null
                    return
                }
                gpuPollAttempts++
                binding.root.postDelayed(this, 100L)
            }
        }
        binding.root.postDelayed(gpuPoll, 100L)
    }

    /**
     * Разовый тест zero-copy презентации: если рядом с файлами приложения лежит
     * vulkan-swapchain-test.flag, создаём маленький SurfaceView и проверяем, что Vulkan
     * умеет презентовать кадры прямо в Surface (без копирования через CPU).
     */
    private fun maybeRunVulkanSwapchainTest() {
        val flag = java.io.File(getExternalFilesDir(null), "vulkan-swapchain-test.flag")
        if (!flag.exists()) return
        flag.delete()
        val surfaceView = android.view.SurfaceView(this)
        surfaceView.holder.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                Thread {
                    val success = nativeVulkanSwapchainTest(holder.surface)
                    android.util.Log.i("Ladybird", "SWAPCHAIN-TEST: результат=$success")
                }.start()
            }

            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {}
        })
        addContentView(surfaceView, android.view.ViewGroup.LayoutParams(64, 64))
    }

    private external fun initNativeCode(
        resourceDir: String, tag: String, timerService: TimerExecutorService, userDir: String
    )

    private external fun nativeNotifyHelperExited(name: String, bindToken: Long)
    /** 114: движок пересоздаёт helper (socketpair + bind) для имени — чистый ServiceConnection + валидный fd. */
    external fun nativeRebindHelper(serviceName: String)
    private external fun nativeVulkanSwapchainTest(surface: android.view.Surface): Boolean

    // Система закрыла PiP (X на окне, выход из PiP): уведомляем движок.
    private external fun nativeOnPictureInPictureModeChanged(inPiP: Boolean)
    private external fun disposeNativeCode()
    private external fun execMainEventLoop()

    companion object {
    // PiP «Эфир»: действия play/pause/stop из PiP-окна (broadcast -> JS window.__radioPip), только для радио-страницы.
    private const val RADIO_PIP_ACTION = "tech.tenlux.ladybird.RADIO_PIP"
    private const val RADIO_PIP_EXTRA = "radio_pip_action"
    private const val RADIO_PAGE_URL_PREFIX = "http://127.0.0.1:8141/"

        /** 0.6 «Эфир»: открыть системный выбор локальных аудиотреков (вызывается из RadioAssetServer /pick-local). */
        fun requestRadioLocalPickerFromRadio(): Boolean {
            val activity = s_lastInstance?.get() ?: return false
            if (activity.isFinishing || activity.isDestroyed) return false
            activity.runOnUiThread {
                try {
                    activity.openRadioLocalPicker()
                } catch (t: Throwable) {
                    android.util.Log.w("RadioPage", "requestRadioLocalPicker: ${t.message}")
                }
            }
            return true
        }
    // 0.6 (tabs2): как часто опрашиваем вкладки об играющем звуке, пока открыт свитчер.
    private const val MEDIA_PROBE_INTERVAL_MS = 1200L
    private const val MEDIA_PROBE_TIMEOUT_MS = 700L
    // JS-проба: есть ли <audio>/<video> в состоянии «играет» (не paused, не ended, readyState>=2).
    private const val MEDIA_PROBE_JS =
        "(function(){try{var e=document.querySelectorAll('audio,video');for(var i=0;i<e.length;i++){var m=e[i];if(!m.paused&&!m.ended&&m.readyState>=2)return '1';}return '0';}catch(x){return '0';}})()"
        /** lb225: ACTION_VIEW-интент с этим extra открывает URL в новой вкладке (а не в активной). */
        const val EXTRA_OPEN_URL_NEW_TAB = "tech.tenlux.ladybird.extra.OPEN_URL_NEW_TAB"

        /** 0.5.10: интент с этим extra открывает палитру настройки трея (как из настроек). */
        const val EXTRA_OPEN_TRAY_PALETTE = "tech.tenlux.ladybird.extra.OPEN_TRAY_PALETTE"

        /**
         * Маркер gpu-compositor-active.flag удаляется только один раз на процесс (при первом
         * onCreate). При recreate() в том же процессе CompositorService уже жив и маркер не
         * переписывает — удалять его там нельзя, иначе UI уходит в CPU-fallback (чёрный экран).
         */
        @Volatile
        private var gpuMarkerClearedInProcess = false

        /** 187: когда из «Песочницы на виду» убили WebContent (демо); 0 — не было. */
        @Volatile
        var sandboxDemoKillAtMs: Long = 0L

        /** 187: живой экземпляр LadybirdActivity — для запроса private-вкладок экраном «Песочница на виду». */
        @Volatile
        private var s_lastInstance: java.lang.ref.WeakReference<LadybirdActivity>? = null

        /**
         * 187: URL private-вкладок (Kotlin-флаг isPrivate; engine-сессия на Android пока не private).
         * «Песочница на виду» маскирует процессы, чьи вкладки совпали с этими URL. Вызывать с main-потока.
         */
        fun sandboxPrivateTabUrls(): Set<String> {
            val activity = s_lastInstance?.get() ?: return emptySet()
            if (activity.isFinishing || activity.isDestroyed)
                return emptySet()
            val urls = HashSet<String>()
            for (tab in activity.tabs) {
                if (!tab.isPrivate)
                    continue
                if (tab.lastCommittedUrl.isNotEmpty())
                    urls.add(tab.lastCommittedUrl)
                if (tab.lastNavigatedUrl.isNotEmpty())
                    urls.add(tab.lastNavigatedUrl)
            }
            return urls
        }

        // PromptOutcome движка: 0 AllowAlways, 2 Block, 3 Dismissed.
        const val OUTCOME_ALLOW = 0
        const val OUTCOME_BLOCK = 2
        const val OUTCOME_DISMISSED = 3

        // Сколько вкладок максимум поднимать после перезапуска.
        private const val MAX_RESTORED_TABS = 8
        /** B6b: сколько ждём onWebAppManifestChanged после force-переопроса при установке, мс. */
        private const val PWA_MANIFEST_WAIT_MS = 3_500L
        // 0.3.1: выгрузка неактивных вкладок.
        /** Как часто таймер проверяет «скрыта ли вкладка дольше N минут» (настройка читается каждый тик). */
        private const val TAB_DISCARD_CHECK_INTERVAL_MS = 60_000L
        /** Пауза перед загрузкой восстановленной/поднятой вкладки (как у openNewTab). */
        private const val RESTORED_TAB_LOAD_DELAY_MS = 300L
        /** Окно, в котором штатный выход WebContent после выгрузки не считается падением. */
        private const val DISCARD_DEATH_SUPPRESS_WINDOW_MS = 10_000L
        /** Сколько ждём второе нажатие «назад» на стартовой странице, мс. */
        const val DOUBLE_BACK_WINDOW_MS = 2000L

        // Used to load the 'ladybird' library on application startup.
        init {
            System.loadLibrary("Ladybird")
        }

        /** B6b: жив ли экземпляр браузера в этом процессе. */
        fun hasAliveInstance(): Boolean {
            val activity = s_lastInstance?.get() ?: return false
            return !activity.isFinishing && !activity.isDestroyed
        }

        /**
         * B6b: вернуть нативный движок браузеру после закрытия standalone-окна PwaActivity
         * (оба окна живут в одном процессе и одном Application). true — перепривязка удалась,
         * процесс убивать нельзя.
         */
        fun rebindNativeToAlive(): Boolean {
            val activity = s_lastInstance?.get() ?: return false
            if (activity.isFinishing || activity.isDestroyed) return false
            if (!activity::resourceDir.isInitialized || !activity::userDir.isInitialized) return false
            return try {
                activity.initNativeCode(activity.resourceDir, "Ladybird", activity.timerService, activity.userDir)
                true
            } catch (error: Throwable) {
                android.util.Log.w("LadybirdPwa", "rebindNativeToAlive: ${error.message}")
                false
            }
        }

        /**
         * Полный перезапуск процесса: новая задача LadybirdActivity (вкладки восстановятся из сессии) и killProcess.
         * Общий путь для restartBrowser() и для «Перезапустить сейчас» из настроек: пока открыт SettingsActivity,
         * LadybirdActivity уже в onPause, поэтому сессия сохранена.
         */
        fun restartCurrentProcess(activity: android.app.Activity) {
            val intent = Intent(activity, LadybirdActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            activity.startActivity(intent)
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }
}
