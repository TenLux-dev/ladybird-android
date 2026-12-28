/**
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.Context
import kotlin.math.abs
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.AttributeSet
import android.util.Log
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.InputMethodManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.util.Locale

/**
 * PW-138: результат `WebView.evaluateJavascript`.
 * ok=false — исключение/нестроковый результат в JS, таймаут, отмена навигацией или выгрузка вкладки.
 */
data class JsEvalResult(val ok: Boolean, val value: String, val error: String? = null)

// FIXME: This should (eventually) implement NestedScrollingChild3 and ScrollingView
class WebView(context: Context, attributeSet: AttributeSet) : View(context, attributeSet) {
    private val viewImpl = WebViewImplementation(this)
    private lateinit var contentBitmap: Bitmap
    // 0.3.1: dispose() вызывается и при выгрузке вкладки (не только при закрытии); повторный/поздний
    // вызов не должен трогать уже удалённый native-объект или дерегистрировать слушатель дважды.
    private var disposed: Boolean = false

    // PW-138: очередь evaluateJavascript — одна in-flight операция на вкладку.
    // Ответ приходит из native с requestId; чужие/устаревшие id игнорируются, ожидание
    // ограничено таймаутом (исключение в скрипте не вызывает JS-колбэк в движке).
    private data class JsRequest(
        val id: Int,
        val script: String,
        val timeoutMs: Long,
        val callback: (JsEvalResult) -> Unit,
        var busyRetries: Int = 0,
        // HUD-148: HUD-запросы не повторяются в busy-цикле — ждут следующего тика, не занимая очередь.
        val retryWhenBusy: Boolean = true,
    )
    private val jsHandler = Handler(Looper.getMainLooper())
    private val jsQueue = ArrayDeque<JsRequest>()
    private var jsInFlight: JsRequest? = null
    private var jsInFlightTimeout: Runnable? = null
    private var nextJsRequestId = 1

    // HUD-148: presented fps (LBSwap) в HUD страницы. Раз в ~секунду отдаём в main world
    // window.__lbPresented(fps, count); страница без этого хука получает no-op. Запрос ставим
    // только в пустую очередь evaluateJavascript: он не задерживает PasswordBridge и не копится
    // (одна попытка на тик; таймаут/ошибки/нестроковый результат игнорируем).
    private companion object {
        const val PRESENTED_HUD_INTERVAL_MS = 1_000L
        const val PRESENTED_HUD_FIRST_DELAY_MS = 1_200L
        const val PRESENTED_HUD_TIMEOUT_MS = 400L
        // Масштаб страницы: границы те же, что у щипка (50–300%), шаг меню — 10%.
        const val MIN_PAGE_ZOOM = 0.5
        const val MAX_PAGE_ZOOM = 3.0
        const val PAGE_ZOOM_STEP_PERCENT = 10
    }
    /** true, пока Activity считает вкладку видимой (setSystemVisibility): в фоне HUD молчит. */
    private var systemVisible = false
    private var presentedHudPosted = false
    private val presentedHudRunnable = object : Runnable {
        override fun run() {
            presentedHudPosted = false
            if (disposed)
                return
            presentedHudPosted = true
            jsHandler.postDelayed(this, PRESENTED_HUD_INTERVAL_MS)
            injectPresentedHud()
        }
    }

    // Состояние IME, которое сообщает движок.
    private var imeEnabled: Boolean = false
    // PW-138: фокус на password-поле (is_sensitive из движка).
    private var imeSensitive: Boolean = false
    private var imeCursor: Int = 0
    private var imeAnchor: Int = 0
    private var imeTextBefore: String = ""
    private var imeTextAfter: String = ""
    private var inputConnection: ImeInputConnection? = null
    // PiP variant A: while in PiP keep the View (and thus the compositor surface) at the last full-screen
    // size so the page does not relayout to the 480x270 PiP window and pause the video.
    private var pipFrozenWidth: Int = 0
    private var pipFrozenHeight: Int = 0
    private var lastNonPiPWidth: Int = 0
    private var lastNonPiPHeight: Int = 0

    fun freezeForPiP() {
        if (lastNonPiPWidth > 0 && lastNonPiPHeight > 0) { pipFrozenWidth = lastNonPiPWidth; pipFrozenHeight = lastNonPiPHeight }
        else { val m = resources.displayMetrics; pipFrozenWidth = m.widthPixels; pipFrozenHeight = m.heightPixels }
        requestLayout()
    }
    fun unfreezePiP() { pipFrozenWidth = 0; pipFrozenHeight = 0; requestLayout() }

    private val displayChangeListener = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == android.view.Display.DEFAULT_DISPLAY) {
                val rate = readSystemDisplayRefreshRate()
                if (rate != displayRefreshRate) applySystemDisplayRefreshRate()
            }
        }
    }

    init {
        // Страница сама скажет, забирает ли она жест: если вызвала preventDefault на пробном
        // touchmove — отдаём все движения ей (нативные карты панорамируются, а не скроллят).
        viewImpl.touchMoveHandledCallback = { cancelled ->
            gestureOwner = if (cancelled) GestureOwner.Page else GestureOwner.Scroll
        }
        isFocusable = true
        isFocusableInTouchMode = true
        (context.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager)
            ?.registerDisplayListener(displayChangeListener, android.os.Handler(android.os.Looper.getMainLooper()))
    }
    var onLoadStart: (url: String, isRedirect: Boolean) -> Unit = { _, _ -> }
    /**
     * 0.3.1: главный фрейм не загрузился — движок показал error page (about:error).
     * url — адрес, который не открылся (он же текущая запись истории).
     */
    var onMainFrameLoadFailed: (url: String) -> Unit = { }
    /** 0.3.1: главный фрейм завершил загрузку без сетевого сбоя (сбой приходит в onMainFrameLoadFailed). */
    var onMainFrameLoadFinished: (url: String) -> Unit = { }
    var onLoadingStateChanged: (isLoading: Boolean) -> Unit = { }
    var onNavigationStateChanged: (canGoBack: Boolean, canGoForward: Boolean) -> Unit = { _, _ -> }
    /** Пришла иконка страницы (PNG) или null, если её нет. */
    var onFaviconChanged: (png: ByteArray?) -> Unit = { }

    /** Прогресс загрузки по сетевым запросам: (в работе, завершено). */
    var onNetworkProgress: (active: Int, finished: Int) -> Unit = { _, _ -> }

    /** Движок просит открыть вкладку под всплывающее окно (activate, traversable) → идентификатор окна. */
    var onNewWebViewRequested: (activate: Boolean, traversable: Long) -> String = { _, _ -> "" }

    /** Страница закрыла своё окно — вкладку пора убрать. */
    var onClosed: () -> Unit = { }

    /** Движок отдал выделенный текст (после запроса копирования). */
    var onSelectedText: (text: String) -> Unit = { }

    /** Видео запросило полноэкранный режим (true) или вышло из него (false). */
    var onFullscreenChanged: (fullscreen: Boolean) -> Unit = { }
    /** screen.orientation.lock(): 0..7 — тип, 255 — unlock. */
    var onScreenOrientationLock: (lockType: Int) -> Unit = { }

    /** Процесс страницы умер — восстановить движок на месте нельзя. */
    var onProcessDied: () -> Unit = { }

    /** Контекстное меню: (вид, адрес ссылки, адрес страницы, выделенный текст). */
    var onContextMenu: (kind: Int, linkUrl: String, pageUrl: String, selectedText: String) -> Unit =
        { _, _, _, _ -> }

    /** Поиск по странице: (текущее совпадение, всего; -1 если неизвестно). */
    var onFindInPage: (current: Int, total: Int) -> Unit = { _, _ -> }

    /** Страница просит выбрать файлы: (accept-токены JSON, можно несколько). */
    var onFilePickerRequested: (acceptJson: String, allowMultiple: Boolean) -> Unit = { _, _ -> }

    /** JS-диалоги страницы. */
    var onAlertDialog: (message: String) -> Unit = { }
    var onConfirmDialog: (message: String) -> Unit = { }
    var onPromptDialog: (message: String, defaultText: String) -> Unit = { _, _ -> }
    var onSetPromptText: (text: String) -> Unit = { }
    var onAcceptDialog: () -> Unit = { }
    var onDismissDialog: () -> Unit = { }

    /** Выпадающий список <select>: id запроса движка и элементы JSON-массивом. */
    var onSelectDropdown: (requestId: Long, json: String) -> Unit = { _, _ -> }

    /** Заголовок страницы (для списка вкладок). */
    var onTitleChanged: (title: String) -> Unit = { }

    // --- B6a (PWA): Web App Manifest ---

    /**
     * Состояние Web App Manifest текущего документа (JSON; формат — WebView::WebAppManifestUpdate):
     * state = pending | none | ok | error | unsupported; для ok — name/short_name/start_url/scope/
     * display/theme_color/background_color/icons/icon_192/icon_512/best_icon/installable и др.
     */
    var onWebAppManifestChanged: (json: String) -> Unit = { }

    /** Последний JSON манифеста, присланный движком ("" — ещё не приходил). */
    var webAppManifestJson: String = ""
        private set

    /** PW-138: фокус перешёл на password-поле (true) или ушёл с него/из ввода (false). */
    var onSensitiveFocusChanged: (focused: Boolean) -> Unit = { }

    /** PW-138: событие PasswordBridge, пришедшее со страницы служебным prompt (nonce, JSON). */
    var onPasswordEvent: (nonce: String, payload: String) -> Unit = { _, _ -> }

    /** Поля формы: <input type=date/time/datetime-local> и <input type=color>. */
    var onRequestDatePicker: (inputType: String, value: String, minimum: String, maximum: String) -> Unit =
        { _, _, _, _ -> }
    var onRequestColorPicker: (currentColor: Int) -> Unit = { }
    // Направление прокрутки пальцем: -1 — вниз по странице (палец идёт вверх), +1 — обратно.
    var onScrollDirection: (direction: Int) -> Unit = { }
    /**
     * Насколько палец сдвинулся за событие, в пикселях экрана: отрицательное значение — палец идёт вверх,
     * то есть содержимое прокручивается вниз. Панель навигации решает по накопленному смещению, а не по знаку
     * одного события: иначе на границе порога она дёргается.
     */
    var onScrollDelta: (dy: Float) -> Unit = { }
    // Короткий тап по странице (без движения): по нему возвращается автоскрытая нижняя панель.
    // Клик страницы при этом не подавляется — колбэк только уведомляет Activity.
    var onPageTapped: () -> Unit = { }

    fun initialize(resourceDir: String) {
        viewImpl.initialize(resourceDir)
        startPresentedHudTicker()
    }

    /** B6a: переопросить Web App Manifest текущего документа (по кнопке «Установить приложение»). */
    fun requestWebAppManifest(force: Boolean = true) {
        viewImpl.requestWebAppManifest(force)
    }

    /** B6a: последний известный JSON манифеста (из движка, без ожидания колбэка). */
    fun currentWebAppManifestJson(): String = viewImpl.webAppManifestJson()

    /** Вызывается из WebViewImplementation (UI-поток): движок прислал состояние манифеста. */
    fun handleWebAppManifestChanged(json: String) {
        webAppManifestJson = json
        // One compact log line per manifest update: lets B6b and QA see the exact payload the
        // engine delivered over the bridge (tag: LadybirdManifest).
        Log.i("LadybirdManifest", json)
        onWebAppManifestChanged(json)
    }

    private fun startPresentedHudTicker() {
        if (disposed || presentedHudPosted)
            return
        presentedHudPosted = true
        jsHandler.postDelayed(presentedHudRunnable, PRESENTED_HUD_FIRST_DELAY_MS)
    }

    /** HUD-148: отдать presented fps/count в HUD страницы, если очередь evaluate свободна. */
    private fun injectPresentedHud() {
        if (disposed || !systemVisible || visibility != View.VISIBLE || !isAttachedToWindow || width <= 0 || height <= 0)
            return
        if (jsInFlight != null || jsQueue.isNotEmpty())
            return
        val fps = try {
            WebViewImplementation.presentedFps()
        } catch (_: Throwable) {
            -1.0
        }
        // Нативный presented ещё не приходил (нет GPU-композитора/старый APK) — HUD оставляет n/a.
        if (fps < 0.0)
            return
        val count = try {
            WebViewImplementation.presentedCount()
        } catch (_: Throwable) {
            0L
        }
        val fpsText = String.format(Locale.US, "%.1f", fps)
        val script = "(function(){try{if(typeof window.__lbPresented==='function'){window.__lbPresented($fpsText,$count);return '1'}return '0'}catch(e){return '0'}})()"
        enqueuePresentedHudJavascript(script)
    }

    /** HUD-148: тот же evaluate-канал, но без busy-retry: не получилось — попробуем следующим тиком. */
    private fun enqueuePresentedHudJavascript(script: String) {
        if (disposed)
            return
        jsQueue.addLast(JsRequest(nextJsRequestId++, script, PRESENTED_HUD_TIMEOUT_MS, { _ -> }, retryWhenBusy = false))
        pumpJavascriptQueue()
    }

    fun dispose() {
        if (disposed)
            return
        disposed = true
        presentedHudPosted = false
        jsHandler.removeCallbacks(presentedHudRunnable)
        cancelJavascriptRequests()
        // DisplayManager держит сильную ссылку на displayChangeListener (а он — на WebView с
        // contentBitmap). Без deregister выгруженная вкладка никогда не соберётся GC.
        try {
            (context.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager)
                ?.unregisterDisplayListener(displayChangeListener)
        } catch (_: Throwable) {
        }
        viewImpl.dispose()
    }

    /** Сайт просит разрешение: (id запроса, имя разрешения, origin). */
    var onPermissionPrompt: (promptId: Int, name: String, origin: String) -> Unit = { _, _, _ -> }

    /** Запрос разрешения больше не нужен: закрыть шторку. */
    var onCancelPermissionPrompt: () -> Unit = { }

    /** Системный буфер обмена: читаем текст для вставки и пишем скопированное движком. */
    fun readClipboardText(): String? {
        val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            ?: return null
        val clip = manager.primaryClip ?: return null
        if (clip.itemCount == 0)
            return null
        return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotEmpty() }
    }

    fun writeClipboardText(text: String) {
        val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            ?: return
        manager.setPrimaryClip(android.content.ClipData.newPlainText("Limes", text))
    }

    /** Команда «Вставить» из контекстного меню. */
    fun pasteFromClipboard() = viewImpl.pasteFromClipboard()

    /** Ответ на запрос разрешения: 0 — разрешить и запомнить, 2 — запретить, 3 — отменили. */
    fun permissionPromptOutcome(promptId: Int, outcome: Int) = viewImpl.permissionPromptOutcome(promptId, outcome)

    /** Сохранённые разрешения сайтов: JSON-список и управление ими. */
    fun sitePermissionsJson(): String = viewImpl.sitePermissionsJson()
    fun revokeSitePermission(entryIndex: Int) = viewImpl.revokeSitePermission(entryIndex)
    fun resetSitePermissions() = viewImpl.resetSitePermissions()

    /** Ответы на JS-диалоги. */
    fun alertClosed() = viewImpl.alertClosed()
    fun confirmClosed(accepted: Boolean) = viewImpl.confirmClosed(accepted)
    fun promptClosed(text: String?) = viewImpl.promptClosed(text)
    fun selectDropdownClosed(requestId: Long, itemId: Int) = viewImpl.selectDropdownClosed(requestId, itemId)
    fun datePickerClosed(value: String?) = viewImpl.datePickerClosed(value)
    fun colorPickerUpdate(argb: Int?, closed: Boolean) = viewImpl.colorPickerUpdate(argb, closed)

    /** Передать движку выбранные файлы (или пустые массивы, если выбор отменён). */
    fun filePickerClosed(names: Array<String>, fds: IntArray) {
        viewImpl.filePickerClosed(names, fds)
    }

    /** Инициализация вкладки под всплывающее окно: страница уже есть в движке. */
    fun initializeForPopup(resourceDir: String, traversable: Long) {
        viewImpl.initializeForPopup(traversable)
    }

    /** Применяет настройку «Версия для ПК»: десктопный UA и плотность 1 (широкий вьюпорт). */
    fun applyDesktopMode() {
        val desktop = BrowserPrefs.isDesktopMode(context)
        viewImpl.setDesktopMode(desktop)
        applyDevicePixelRatio()
    }

    // В режиме ПК плотность 1: те же физические пиксели дают широкий CSS-вьюпорт (~980–1080 px).
    private fun applyDevicePixelRatio() {
        viewImpl.setDevicePixelRatio(
            if (BrowserPrefs.isDesktopMode(context)) 1f else resources.displayMetrics.density
        )
    }

    fun selectAll() = viewImpl.selectAll()

    /** Выход из полноэкранного видео. */
    fun exitFullscreen() = viewImpl.exitFullscreen()
    fun setSystemFocus(focused: Boolean) = viewImpl.setSystemFocus(focused)

    /** Тема страницы для prefers-color-scheme: совпадает с темой приложения. */
    fun applyColorScheme() {
        val scheme = when (ThemeHelper.mode(context)) {
            ThemeHelper.MODE_LIGHT -> 1
            ThemeHelper.MODE_DARK, ThemeHelper.MODE_AMOLED -> 2
            else -> if (ThemeHelper.isDark(context)) 2 else 1
        }
        viewImpl.setPreferredColorScheme(scheme)
    }

    fun copySelectedText() = viewImpl.copySelectedText()

    fun findInPage(query: String) {
        if (query.isEmpty())
            viewImpl.endFindInPage()
        else
            viewImpl.findInPage(query)
    }

    fun findNext() = viewImpl.findNext()

    fun findPrevious() = viewImpl.findPrevious()

    fun endFindInPage() = viewImpl.endFindInPage()

    /** B1 (lb248): id вкладки в движке для extension action API. */
    fun viewId(): Long = viewImpl.viewId()

    fun loadURL(url: String) {
        ptrScrollEstimatePx = 0f
        onPageLoadStartedForZoom(url)
        viewImpl.loadURL(url)
    }

    /** Reader mode: показать готовый HTML как about:srcdoc в этой вкладке (push в историю). */
    fun loadHtml(html: String) {
        ptrScrollEstimatePx = 0f
        currentHostKey = null
        onPageLoadStartedForZoom()
        viewImpl.loadHtml(html)
    }

    fun canGoBack(): Boolean = viewImpl.canGoBack()

    fun canGoForward(): Boolean = viewImpl.canGoForward()

    fun historyJson(): String = viewImpl.historyJson()

    fun traverseToStep(step: Int) {
        onPageLoadStartedForZoom()
        viewImpl.traverseToStep(step)
    }

    fun goForward() {
        onPageLoadStartedForZoom()
        viewImpl.goForward()
    }

    fun goBack() {
        onPageLoadStartedForZoom()
        viewImpl.goBack()
    }

    fun reload() {
        ptrScrollEstimatePx = 0f
        onPageLoadStartedForZoom()
        viewImpl.reload()
    }

    fun stopLoading() {
        viewImpl.stopLoading()
    }

    fun setSystemVisibility(visible: Boolean) {
        systemVisible = visible
        viewImpl.setSystemVisibility(visible)
    }

    // --- PW-138: evaluateJavascript, nonce и события PasswordBridge ---

    /** Выполнить скрипт в main world верхнего документа; callback — на main thread, ровно один раз. */
    fun evaluateJavascript(script: String, timeoutMs: Long = 1500L, callback: (JsEvalResult) -> Unit) {
        if (disposed) {
            callback(JsEvalResult(false, "", "disposed"))
            return
        }
        jsQueue.addLast(JsRequest(nextJsRequestId++, script, timeoutMs.coerceAtLeast(100L), callback))
        pumpJavascriptQueue()
    }

    /**
     * Сбросить все ожидающие evaluate-запросы (новая навигация/выгрузка): колбэки получат
     * ok=false, error="cancelled". Нужно, чтобы ответы старого документа не попали в новый.
     */
    fun cancelJavascriptRequests() {
        val pending = ArrayList<JsRequest>()
        jsInFlightTimeout?.let { jsHandler.removeCallbacks(it) }
        jsInFlight?.let { pending.add(it) }
        jsInFlight = null
        jsInFlightTimeout = null
        while (true) {
            val request = jsQueue.removeFirstOrNull() ?: break
            pending.add(request)
        }
        for (request in pending) {
            try {
                request.callback(JsEvalResult(false, "", "cancelled"))
            } catch (_: Throwable) {
            }
        }
    }

    /** Nonce для служебного prompt-транспорта PasswordBridge (пустая строка — выключить). */
    fun setPasswordNonce(nonce: String) {
        if (!disposed)
            viewImpl.setPasswordNonce(nonce)
    }

    /** Вызывается из native (UI-поток): результат evaluateJavascript. */
    fun onJsResult(requestId: Int, value: String, isError: Boolean) {
        runOnMainThread {
            val request = jsInFlight ?: return@runOnMainThread
            if (request.id != requestId)
                return@runOnMainThread
            jsInFlightTimeout?.let { jsHandler.removeCallbacks(it) }
            jsInFlight = null
            jsInFlightTimeout = null
            if (isError && value == "busy") {
                // Native ещё не освободил канал: предыдущий скрипт не вернул результат
                // (Kotlin уже снял его по таймауту). Возвращаем запрос в начало очереди
                // и пробуем снова через 150 мс; native освобождает канал не позже 1.8 с.
                // HUD-148: HUD-запросы сюда не попадают (retryWhenBusy=false) — им хватит следующего тика.
                if (request.retryWhenBusy && request.busyRetries < 15) {
                    request.busyRetries += 1
                    jsQueue.addFirst(request)
                    jsHandler.postDelayed({ pumpJavascriptQueue() }, 150L)
                    return@runOnMainThread
                }
            }
            try {
                if (isError)
                    request.callback(JsEvalResult(false, "", "js_error"))
                else
                    request.callback(JsEvalResult(true, value, null))
            } catch (_: Throwable) {
            }
            pumpJavascriptQueue()
        }
    }

    /** Вызывается из native (UI-поток): событие PasswordBridge из служебного prompt. */
    fun handlePasswordEvent(nonce: String, payload: String) {
        runOnMainThread {
            try {
                onPasswordEvent(nonce, payload)
            } catch (_: Throwable) {
            }
        }
    }

    private fun runOnMainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper())
            block()
        else
            jsHandler.post(block)
    }

    private fun pumpJavascriptQueue() {
        if (jsInFlight != null || disposed)
            return
        val request = jsQueue.removeFirstOrNull() ?: return
        jsInFlight = request
        val timeout = Runnable {
            if (jsInFlight !== request)
                return@Runnable
            jsInFlight = null
            jsInFlightTimeout = null
            try {
                request.callback(JsEvalResult(false, "", "timeout"))
            } catch (_: Throwable) {
            }
            pumpJavascriptQueue()
        }
        jsInFlightTimeout = timeout
        jsHandler.postDelayed(timeout, request.timeoutMs)
        viewImpl.evaluateJavascript(request.id, request.script, request.timeoutMs)
    }

    // Просим движок полный кадр: после возврата из фона композитор перестаёт присылать
    // кадры, и страница висит чёрной, пока пользователь не тронет экран.
    fun forceRepaint() {
        val currentWidth = width
        val currentHeight = height
        if (currentWidth <= 0 || currentHeight <= 0)
            return
        viewImpl.setViewportGeometry(currentWidth, currentHeight + 1)
        viewImpl.setViewportGeometry(currentWidth, currentHeight)
        invalidate()
    }

    // --- IME ---

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // BACK не отдаём движку: его обрабатывает Activity (история вкладки, закрытие вкладки).
        if (keyCode == KeyEvent.KEYCODE_BACK)
            return false
        // Медиа-кнопки (локскрин, PiP-окно, гарнитура, adb): отдаём системной медиа-сессии страницы,
        // а не движку (движок отдаёт Key_Invalid и событие теряется).
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            || keyCode == KeyEvent.KEYCODE_MEDIA_STOP || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT || keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS
            || keyCode == KeyEvent.KEYCODE_MEDIA_REWIND || keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
            android.util.Log.i("LadybirdNav", "WebView onKeyDown media key " + keyCode + " -> MediaSessionBridge")
            MediaSessionBridge.dispatchMediaKey(keyCode)
            return true
        }
        // Кнопки громкости не отдаём странице: иначе WebView съедает их и системная громкость
        // (volumeControlStream = STREAM_MUSIC в Activity) не реагирует на нажатия.
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) {
            return false
        }
        val codePoint = event.unicodeChar
        viewImpl.keyEvent(keyCode, codePoint, event.metaState, true)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK)
            return false
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            || keyCode == KeyEvent.KEYCODE_MEDIA_STOP || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT || keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS
            || keyCode == KeyEvent.KEYCODE_MEDIA_REWIND || keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) {
            return false
        }
        viewImpl.keyEvent(keyCode, 0, event.metaState, false)
        return true
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        outAttrs.imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
        outAttrs.initialSelStart = imeCursor
        outAttrs.initialSelEnd = imeAnchor
        if (inputConnection == null)
            inputConnection = ImeInputConnection()
        return inputConnection
    }

    // Движок сообщает о фокусе на поле ввода через onImeStateChanged, но на Android этот
    // колбэк приходит не всегда. Как фолбэк: после тапа спрашиваем состояние IME у движка.
    private fun scheduleImeCheck() {
        Handler(Looper.getMainLooper()).postDelayed({
            if (!isAttachedToWindow || !viewImpl.isImeEnabled())
                return@postDelayed
            if (!hasFocus())
                requestFocus()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return@postDelayed
            imm.restartInput(this)
            imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }, 250)
    }

    // Вызывается из native: движок сменил состояние ввода (фокус на поле).
    fun onImeStateChanged(
        enabled: Boolean,
        isSensitive: Boolean,
        cursorPosition: Int,
        anchorPosition: Int,
        textBeforeCursor: String,
        textAfterCursor: String,
    ) {
        val wasEnabled = imeEnabled
        val wasSensitive = imeSensitive
        val wasSensitiveFocus = wasEnabled && wasSensitive
        imeEnabled = enabled
        imeSensitive = isSensitive
        imeCursor = cursorPosition
        imeAnchor = anchorPosition
        imeTextBefore = textBeforeCursor
        imeTextAfter = textAfterCursor

        // PW-138: фокус на password-поле (is_sensitive=true) — сигнал для подсказки «Пароль».
        val sensitiveFocus = enabled && isSensitive
        if (wasSensitiveFocus != sensitiveFocus) {
            try {
                onSensitiveFocusChanged(sensitiveFocus)
            } catch (_: Throwable) {
            }
        }

        // Колбэк приходит на каждое изменение состояния (каретка, текст, выделение), а не только
        // на переход фокуса. Реагируем ТОЛЬКО на смену "поле в фокусе / не в фокусе", иначе
        // restartInput вызывается бесконечно и ввод теряется.
        if (wasEnabled == enabled)
            return


        // Показ/скрытие клавиатуры нельзя делать синхронно из нативного колбэка —
        // откладываем на следующий тик UI-потока.
        Handler(Looper.getMainLooper()).post {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return@post
            if (!enabled) {
                imm.hideSoftInputFromWindow(windowToken, 0)
                return@post
            }
            if (!hasFocus())
                requestFocus()
            imm.restartInput(this)
            imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private inner class ImeInputConnection : BaseInputConnection(this@WebView, false) {
        // LB216: Yandex Keyboard on Tecno types numeric layers as a cumulative preedit:
        // setComposingText("1"), setComposingText("12"), ... (plus commitText/empty commit on Enter/focus loss).
        // Gboard sends commitText("1") directly. Both are plain digit commits for an OTP, not an editable
        // preedit: feed them through the normal key-input path as ordinary insertText edits. This tracks the
        // part of Yandex's cumulative preedit we have already turned into committed digits, so only the new
        // suffix is inserted and a later commitText of the same string is not duplicated.
        private var syntheticDigitPreedit = ""
        // LB219: Yandex may extend a synthetic digit preedit with letters ("1a", "1abc"). Its cumulative
        // string still contains the digits we already inserted as ordinary key input. Track that raw IME
        // preedit and how many leading characters are already committed, and give the engine only the suffix
        // that is actually new; otherwise the leading digit is inserted a second time.
        private var mixedPreedit = ""
        private var mixedCommittedPrefixLength = 0

        private fun updateMixedPreedit(value: String) {
            if (mixedPreedit.isEmpty())
                return
            val committedPrefix = mixedPreedit.substring(0, mixedCommittedPrefixLength)
            if (isAsciiDigits(value) && value.length <= mixedCommittedPrefixLength && committedPrefix.startsWith(value)) {
                // Backspaced all letters back to the synthetic digits: finish the marked suffix and return
                // to the pure-digit preedit state; delete any digit that was also removed.
                viewImpl.setMarkedText("")
                mixedPreedit = ""
                val removed = mixedCommittedPrefixLength - value.length
                mixedCommittedPrefixLength = 0
                syntheticDigitPreedit = value
                if (removed > 0)
                    deleteSyntheticDigits(removed)
                return
            }
            if (value.startsWith(committedPrefix)) {
                // Replace only the engine's marked suffix; committedPrefix is already ordinary field text.
                viewImpl.setMarkedText(value.substring(mixedCommittedPrefixLength))
                mixedPreedit = value
                return
            }
            // Yandex started an unrelated composition. Freeze the old marked suffix as ordinary text and
            // process the new value as a fresh preedit.
            viewImpl.unmarkText()
            mixedPreedit = ""
            mixedCommittedPrefixLength = 0
            viewImpl.setMarkedText(value)
        }

        private fun typeAsciiDigits(digits: String) {
            for (digit in digits) {
                if (digit !in '0'..'9')
                    continue
                val keyCode = KeyEvent.KEYCODE_0 + (digit - '0')
                viewImpl.keyEvent(keyCode, digit.code, 0, true)
                viewImpl.keyEvent(keyCode, 0, 0, false)
            }
        }

        private fun isAsciiDigits(value: String): Boolean = value.isNotEmpty() && value.all { it in '0'..'9' }

        // LB217: Yandex Backspace shrinks the cumulative preedit before commit. Synthetic digits live in separate
        // OTP cells and focus may already sit in the next (empty) cell. A raw Backspace there is ignored by OTPs
        // that don't implement keydown focus navigation; move focus to the previous cell with Shift+Tab first, then
        // delete its digit with the ordinary Backspace path. For a single input (or a filled last cell) Backspace
        // itself deletes the expected last character, so no focus move is issued. Never send more Backspaces than
        // the number of digits Yandex removed.
        private fun deleteSyntheticDigits(count: Int) {
            var remaining = count
            var focusOnNextEmptyCell = imeTextBefore.isEmpty()
            val singleInput = !focusOnNextEmptyCell && imeTextBefore.length >= syntheticDigitPreedit.length
            while (remaining > 0) {
                if (focusOnNextEmptyCell && !singleInput) {
                    viewImpl.keyEvent(KeyEvent.KEYCODE_TAB, 0, KeyEvent.META_SHIFT_ON, true)
                    viewImpl.keyEvent(KeyEvent.KEYCODE_TAB, 0, KeyEvent.META_SHIFT_ON, false)
                }
                viewImpl.deleteBackward()
                remaining--
                if (!singleInput)
                    focusOnNextEmptyCell = true
            }
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val value = text?.toString() ?: return true
            if (mixedPreedit.isNotEmpty()) {
                val committedLength = mixedCommittedPrefixLength
                val committedPrefix = mixedPreedit.substring(0, committedLength)
                mixedPreedit = ""
                mixedCommittedPrefixLength = 0
                if (value.startsWith(committedPrefix)) {
                    // The engine already holds committedPrefix as ordinary text and the rest as marked text.
                    // Commit only the suffix, not Yandex's whole cumulative string with the prefix again.
                    viewImpl.commitText(value.substring(committedLength), 0, 0)
                    return true
                }
                viewImpl.unmarkText()
            }
            // LB215/216: a plain ASCII-digit commit (Gboard numeric keys, or Yandex's final commit of its
            // preedit) must be an ordinary text insertion, not LibWeb's insertCompositionText session:
            // VK ID's controlled single-digit OTP cells ignore composition edits and reset on the next redraw.
            if (isAsciiDigits(value)) {
                val pending = syntheticDigitPreedit
                syntheticDigitPreedit = ""
                when {
                    pending.isEmpty() -> typeAsciiDigits(value)
                    value.startsWith(pending) -> typeAsciiDigits(value.substring(pending.length))
                    pending.startsWith(value) -> Unit // those prefixes were already inserted as ordinary digits
                    else -> typeAsciiDigits(value)
                }
                return true
            }
            // LB217: deleting the last digit of Yandex's numeric preedit arrives as commitText(""), not as a
            // shortened setComposingText. It cancels the synthetic preedit: remove the digits it stands for.
            if (value.isEmpty() && syntheticDigitPreedit.isNotEmpty()) {
                val previous = syntheticDigitPreedit
                syntheticDigitPreedit = ""
                deleteSyntheticDigits(previous.length)
                return true
            }
            // A non-digit commit ends any synthetic digit composition; those digits are already ordinary edits.
            syntheticDigitPreedit = ""
            viewImpl.commitText(value, 0, 0)
            return true
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val value = text?.toString() ?: ""
            if (mixedPreedit.isNotEmpty()) {
                updateMixedPreedit(value)
                return true
            }
            if (isAsciiDigits(value) || (value.isEmpty() && syntheticDigitPreedit.isNotEmpty())) {
                val previous = syntheticDigitPreedit
                syntheticDigitPreedit = value
                when {
                    previous.isEmpty() -> typeAsciiDigits(value)
                    value.startsWith(previous) -> typeAsciiDigits(value.substring(previous.length))
                    previous.startsWith(value) -> deleteSyntheticDigits(previous.length - value.length)
                    else -> typeAsciiDigits(value)
                }
                return true
            }
            // LB219: if letters extend a pure synthetic digit preedit, do not send the already committed
            // digit(s) to setMarkedText again. Start composition only with the new suffix.
            if (syntheticDigitPreedit.isNotEmpty()) {
                val committedPrefix = syntheticDigitPreedit
                if (value.startsWith(committedPrefix)) {
                    syntheticDigitPreedit = ""
                    mixedPreedit = value
                    mixedCommittedPrefixLength = committedPrefix.length
                    viewImpl.setMarkedText(value.substring(committedPrefix.length))
                    return true
                }
            }
            // Non-digit/empty composition is regular IME preedit: keep the existing engine path unchanged.
            syntheticDigitPreedit = ""
            viewImpl.setMarkedText(value)
            return true
        }

        override fun finishComposingText(): Boolean {
            // B1c (lb248): the IME may finish a composition after the view was disposed (e.g. a closed extension
            // popup that had focus): its native instance is gone then, so do not touch the engine.
            if (disposed)
                return true
            if (mixedPreedit.isNotEmpty()) {
                mixedPreedit = ""
                mixedCommittedPrefixLength = 0
                viewImpl.unmarkText()
                return true
            }
            if (syntheticDigitPreedit.isNotEmpty()) {
                // Digits of this composition were already inserted as ordinary typed edits.
                syntheticDigitPreedit = ""
                return true
            }
            viewImpl.unmarkText()
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            if (beforeLength > 0 && afterLength == 0) {
                if (syntheticDigitPreedit.isNotEmpty()) {
                    val count = minOf(beforeLength, syntheticDigitPreedit.length)
                    syntheticDigitPreedit = syntheticDigitPreedit.dropLast(count)
                    deleteSyntheticDigits(count)
                    if (count < beforeLength)
                        repeat(beforeLength - count) { viewImpl.deleteBackward() }
                    return true
                }
                // Движок сам применит удаление к композиции; для простых правок шлём backspace.
                repeat(beforeLength) { viewImpl.deleteBackward() }
                return true
            }
            syntheticDigitPreedit = ""
            return super.deleteSurroundingText(beforeLength, afterLength)
        }

        override fun getTextBeforeCursor(length: Int, flags: Int): CharSequence {
            val text = imeTextBefore
            return if (length >= text.length) text else text.takeLast(length)
        }

        override fun getTextAfterCursor(length: Int, flags: Int): CharSequence {
            val text = imeTextAfter
            return if (length >= text.length) text else text.take(length)
        }
    }

    // Последняя позиция пальца: нужна, чтобы превращать drag в прокрутку колесом.
    // Масштаб страницы и состояние жеста «щипок».
    private var currentZoom = 1.0

    // W2 (per-site zoom): ключ сайта (host) текущего документа и карта host→% в SharedPreferences.
    // Карта — единственный источник истины: масштаб применяется на завершении загрузки
    // (onPageLoadFinishedForZoom) и запоминается при zoom in/out/pinch/reset. Чужие вкладки
    // не меняются, пока сами не загрузятся/не перезагрузятся (per-tab независимость).
    private var currentHostKey: String? = null
    private val siteZoomStore: SiteZoomStore by lazy { SiteZoomStore(context) }
    private var pinchZoomChanged = false

    /** Текущий масштаб страницы в процентах (100 = 100%). Меняется и щипком, и меню. */
    val zoomPercent: Int
        get() = kotlin.math.round(currentZoom * 100.0).toInt()

    /** Можно ли ещё увеличить масштаб (на верхней границе пункт «Увеличить» недоступен). */
    val canZoomIn: Boolean
        get() = zoomPercent < (MAX_PAGE_ZOOM * 100).toInt()

    /** Можно ли ещё уменьшить масштаб (на нижней границе пункт «Уменьшить» недоступен). */
    val canZoomOut: Boolean
        get() = zoomPercent > (MIN_PAGE_ZOOM * 100).toInt()

    /**
     * Применить масштаб (доля единицы) тем же путём, что и pinch-жест (native set_zoom).
     * [remember] = true (меню): масштаб запоминается для текущего хоста в SharedPreferences
     * (host→%); при следующей загрузке/навигации/новой вкладке он применится автоматически.
     */
    private fun applyPageZoom(zoom: Double, remember: Boolean = true) {
        val clamped = zoom.coerceIn(MIN_PAGE_ZOOM, MAX_PAGE_ZOOM)
        val host = currentHostKey
        if (remember && host != null) {
            currentZoom = clamped
            viewImpl.setZoomLevel(clamped)
            rememberSiteZoom(host, zoomPercent)
            return
        }
        if (clamped == currentZoom)
            return
        currentZoom = clamped
        viewImpl.setZoomLevel(clamped)
    }

    /** W2: запись в SharedPreferences-зеркало; 100% = значение по умолчанию (запись удаляется). */
    private fun rememberSiteZoom(host: String, percent: Int) {
        if (percent == SiteZoomStore.DEFAULT_PERCENT)
            siteZoomStore.remove(host)
        else
            siteZoomStore.put(host, percent)
    }

    /** Увеличить масштаб на шаг 10%: 100→110, 137→140 (к следующей десятке процентов). */
    fun zoomIn() = applyPageZoom(
        (((zoomPercent / PAGE_ZOOM_STEP_PERCENT) + 1) * PAGE_ZOOM_STEP_PERCENT) / 100.0,
    )

    /** Уменьшить масштаб на шаг 10%: 100→90, 137→130 (к предыдущей десятке процентов). */
    fun zoomOut() = applyPageZoom(
        (((zoomPercent - 1).coerceAtLeast(0) / PAGE_ZOOM_STEP_PERCENT) * PAGE_ZOOM_STEP_PERCENT) / 100.0,
    )

    /**
     * W2: «Сбросить масштаб (100%)» — вернуть 100% И удалить запись сайта (host→zoom): после
     * сброса сайт больше не восстанавливает прежний масштаб на reload/навигации/новой вкладке.
     * Другие открытые вкладки этого сайта не трогаем (per-tab независимость); их zoom — свой.
     */
    fun resetPageZoom() {
        val host = currentHostKey
        if (host != null)
            siteZoomStore.remove(host)
        viewImpl.setZoomLevel(1.0)
        currentZoom = 1.0
    }

    /**
     * W2 (per-site zoom): начало загрузки нового документа. Здесь НЕ сбрасываем процент к 100%:
     * ключ сайта и процент для меню берём из карты хоста (если URL известен; для reload/back/
     * forward/traverse URL неизвестен до загрузки — процент не трогаем, фактический подтянет
     * onPageLoadFinishedForZoom). Сам масштаб движок на commit нового документа сбрасывает к
     * масштабу хоста по умолчанию (100%), поэтому сохранённый применяется в onPageLoadFinishedForZoom.
     * Вызывается на onLoadStart (ссылки, редиректы, формы, новые intent'ы, смены URL) и явно в
     * reload()/loadURL()/loadHtml()/goBack()/goForward()/traverseToStep().
     */
    internal fun onPageLoadStartedForZoom(url: String? = null) {
        if (url != null) {
            val host = SiteZoomStore.hostKey(url)
            currentHostKey = host
            currentZoom = (host?.let { siteZoomStore.get(it) } ?: SiteZoomStore.DEFAULT_PERCENT) / 100.0
        }
    }

    /**
     * W2: главный фрейм загружен — применяем сохранённый для хоста масштаб (если есть) и
     * синхронизируем процент в меню с фактическим масштабом движка. Вызывается для любого
     * завершения главного фрейма: обычная навигация, reload, back/forward, новая вкладка.
     * Движок к этому моменту уже сбросил масштаб нового документа к 100% (масштаб хоста по
     * умолчанию), так что setZoomLevel(saved) даёт нужный масштаб; без записи — 100%.
     * Чужие вкладки не затрагиваются (per-tab независимость).
     */
    internal fun onPageLoadFinishedForZoom(url: String) {
        val host = SiteZoomStore.hostKey(url)
        currentHostKey = host
        if (host != null) {
            val saved = siteZoomStore.get(host)
            val enginePercent = kotlin.math.round(viewImpl.zoomLevel() * 100.0).toInt()
            val wanted = saved ?: SiteZoomStore.DEFAULT_PERCENT
            if (enginePercent != wanted)
                viewImpl.setZoomLevel(wanted / 100.0)
        }
        currentZoom = viewImpl.zoomLevel().coerceIn(MIN_PAGE_ZOOM, MAX_PAGE_ZOOM)
    }

    /**
     * W2: главный фрейм не загрузился (error page about:error). Масштаб сайта к error-странице не
     * применяем (она показывается как 100%), ключ сайта сбрасываем; при повторе/переходе
     * сохранённый масштаб применится в onPageLoadFinishedForZoom.
     */
    internal fun onPageLoadFailedForZoom(url: String) {
        currentHostKey = null
        currentZoom = viewImpl.zoomLevel().coerceIn(MIN_PAGE_ZOOM, MAX_PAGE_ZOOM)
    }

    /** W2: конец щипка — запоминаем фактический масштаб для текущего хоста (в SharedPreferences). */
    private fun finishPinchZoom() {
        if (!pinchZoomChanged)
            return
        pinchZoomChanged = false
        val host = currentHostKey ?: return
        rememberSiteZoom(host, zoomPercent)
    }

    // Движок ждёт дельты колеса в CSS-пикселях, а MotionEvent даёт device-пиксели.
    private val cssPixelDensity: Float by lazy { resources.displayMetrics.density }

    // Частота обновления дисплея (Гц): fling-затухание считает от неё, а не от жёстких 60 Гц;
    // это же значение уходит в движок как maximum_frames_per_second (set_display_metadata).
    private var displayRefreshRate: Float = 60f

    private fun readSystemDisplayRefreshRate(): Float {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
        val display = displayManager?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
        val modeRate = display?.mode?.refreshRate ?: 0f
        @Suppress("DEPRECATION")
        val legacyRate = display?.refreshRate ?: 0f
        @Suppress("DEPRECATION")
        val wmRate = (context.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager)?.defaultDisplay?.refreshRate ?: 0f
        val rate = maxOf(modeRate, legacyRate, wmRate)
        android.util.Log.i("LBSwap", "REFRESH-RATE: mode=" + modeRate + " legacy=" + legacyRate + " wm=" + wmRate + " -> " + rate)
        return if (rate > 0f) rate else 60f
    }

    fun applySystemDisplayRefreshRate() {
        displayRefreshRate = readSystemDisplayRefreshRate()
        viewImpl.setDisplayRefreshRate(displayRefreshRate)
    }

    // Когда закончился жест прокрутки: тап сразу после него иначе только останавливает инерцию.
    private var lastScrollGestureEndAt = 0L
    // Был ли активен fling в момент ACTION_DOWN: тап, которым останавливают инерцию, не должен открывать ссылку.
    // 5b-3 scroll-physics (0.6 replay, default ON): инерция «как Firefox/Vedalia» — затухание по времени
    // exp(-k*dt) (единая физика 60/120 Гц) + quad-нормировка скорости + перенос импульса при повторном флике.
    // ВЫКЛ: ff-fling-off.flag; тюнинг-файлы: scroll-decay-k.flag, scroll-stop.flag, scroll-quad-{exp,vref}.flag,
    // scroll-carry-{factor,min-gesture,min-carried,cap}.flag, scroll-cadence-{off,alpha,ref}.flag.
    private fun flagExists(name: String): Boolean {
        return try {
            java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, name).exists()
        } catch (_: Exception) {
            false
        }
    }
    private fun scrollTune(name: String, default: Float): Float {
        return try {
            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            val f = java.io.File(dir, name)
            if (f.exists()) f.readText().trim().toFloatOrNull()?.takeIf { it > 0f && it.isFinite() } ?: default else default
        } catch (_: Exception) {
            default
        }
    }
    private val scrollPhysicsEnabled: Boolean by lazy { !flagExists("ff-fling-off.flag") }
    // k затухания, 1/с: 1.25 ≈ FF 162 Moto (dt-метрика); меньше k — дольше едет.
    private val spDecayK: Float by lazy { scrollTune("scroll-decay-k.flag", 1.25f) }
    private val spStop: Float by lazy { scrollTune("scroll-stop.flag", 25f) }
    // Quad-нормировка: v_eff = v0*(v0/vref)^(exp-1) — medium-фикс (как FF/Vedalia), exp 2.33/vref 10000.
    private val spQuadEnabled: Boolean by lazy { !flagExists("scroll-quad-off.flag") }
    private val spQuadExp: Float by lazy { scrollTune("scroll-quad-exp.flag", 2.33f) }
    private val spQuadVref: Float by lazy { scrollTune("scroll-quad-vref.flag", 10000f) }
    private val spMinFling: Float by lazy { scrollTune("scroll-min-fling.flag", 120f) }
    // Carry (повторный флик): жесты >=1500 и остаток >=1500 px/s, то же направление, factor 0.68, кап 22000.
    private val spCarryEnabled: Boolean by lazy { !flagExists("scroll-carry-off.flag") }
    private val spCarryFactor: Float by lazy { scrollTune("scroll-carry-factor.flag", 0.68f) }
    private val spCarryMinGesture: Float by lazy { scrollTune("scroll-carry-min-gesture.flag", 1500f) }
    private val spCarryMinCarried: Float by lazy { scrollTune("scroll-carry-min-carried.flag", 1500f) }
    private val spCarryCap: Float by lazy { scrollTune("scroll-carry-cap.flag", 22000f) }
    // Cadence-adapt: k_eff = kBase*(dtEma/8.33)^alpha (dt-метрика; present-метрика HUD-148 в 0.5.4 отсутствует).
    private val spCadenceAdapt: Boolean by lazy { !flagExists("scroll-cadence-off.flag") }
    private val spCadenceAlpha: Float by lazy { scrollTune("scroll-cadence-alpha.flag", 0.31f) }
    private val spCadenceRefMs: Float by lazy { scrollTune("scroll-cadence-ref.flag", 8.33f) }
    private var carriedFlingVx = 0f
    private var carriedFlingVy = 0f
    private var flingWasActiveAtDown = false
    // Порог касания платформы (8 dp на устройстве), измеряется от точки ACTION_DOWN, а не от предыдущего MOVE.
    private val touchSlopPx: Float get() = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    // Кому принадлежит текущий жест: странице (карты, слайдеры) или нам (прокрутка).
    private enum class GestureOwner { Undecided, Page, Scroll }
    private var gestureOwner = GestureOwner.Undecided
    // Контакт отменён (свайп): тогда touchend не шлём, иначе движок синтезирует клик по ссылке.
    private var touchContactCanceled = false
    // Долгое нажатие: таймер и координаты.
    private var longPressRunnable: Runnable? = null
    private var longPressX = 0f
    private var longPressY = 0f
    // Длинное нажатие начало выделение текста: движение расширяет его, а не прокручивает страницу.
    private var isSelecting = false
    private val longPressHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private var pinchStartDistance = 0f
    private var pinchStartZoom = 1.0
    private var isPinching = false

    /** Расстояние между первыми двумя пальцами — для жеста «щипок». */
    private fun pointerDistance(event: MotionEvent): Float {
        if (event.pointerCount < 2)
            return 0f
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return kotlin.math.hypot(dx, dy)
    }

    // Инерция: после отпускания пальца колесо докручивается с затуханием по кадрам Vsync.
    private val flingChoreographer = android.view.Choreographer.getInstance()
    private var flingCallback: android.view.Choreographer.FrameCallback? = null
    private var flingVelocityX = 0f
    private var flingVelocityY = 0f
    private var flingLastFrameMillis = 0L
    private var velocityTracker: android.view.VelocityTracker? = null

    /** Отменяет выделение и сразу начинает прокрутку с текущей позиции пальца. */
    private fun cancelSelectionForScroll(event: android.view.MotionEvent) {
        viewImpl.mouseEvent(MotionEvent.ACTION_UP, event.x, event.y, event.rawX, event.rawY)
        touchSlopReached = true
        lastTouchY = event.y
        lastTouchX = event.x
        velocityTracker?.recycle()
        velocityTracker = android.view.VelocityTracker.obtain().also { it.addMovement(event) }
    }

    private fun cancelFling() {
        val wasFlinging = flingCallback != null
        flingCallback?.let { flingChoreographer.removeFrameCallback(it) }
        flingCallback = null
        flingVelocityX = 0f
        flingVelocityY = 0f
        if (wasFlinging && width > 0 && height > 0) {
            viewImpl.setViewportGeometry(width, height + 1)
            viewImpl.setViewportGeometry(width, height)
            // Композитор уже прокрутил, а главный поток мог не успеть подхватить смещение.
            // Завершающее колесо с нулевой дельтой заставляет движок синхронизировать
            // смещения прокрутки — иначе тап сразу после инерции попадает в соседний элемент.
            viewImpl.wheelEvent(width / 2f, height / 2f, 0.0f, 0.0f, 3)
        }
    }

    // --- Pull-to-refresh helpers ---

    private val ptrTouchSlopPx: Float get() = 24f * resources.displayMetrics.density
    private val ptrThresholdPx: Float get() = 96f * resources.displayMetrics.density

    /**
     * Учитываем в оценке прокрутки ту же колесную дельту, что ушла движку, но в device-пикселях:
     * > 0 — содержимое прокручивается вниз (палец идёт вверх), < 0 — вверх (палец идёт вниз).
     * Оценка — «насколько страница прокручена от верха»: растёт при скролле вниз, уменьшается
     * при скролле вверх, снизу зажата на 0 (0 — страница у верха).
     */
    private fun ptrFeedScrollPx(wheelDeltaPx: Float) {
        ptrScrollEstimatePx = maxOf(0f, ptrScrollEstimatePx + wheelDeltaPx)
    }

    /** Индикатор-пилюля поверх контейнера вкладки (не в самом WebView: не режется его границами). */
    private fun ptrEnsureIndicator(): FrameLayout {
        val existing = ptrIndicator
        if (existing != null && existing.parent != null)
            return existing
        val density = resources.displayMetrics.density
        val pill = existing ?: FrameLayout(context).apply {
            tag = "ptr_pill"
            isClickable = false
            isFocusable = false
            isEnabled = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val bg = GradientDrawable()
            bg.shape = GradientDrawable.RECTANGLE
            bg.cornerRadius = 18f * density
            bg.setColor(Color.argb(205, 38, 40, 46))
            bg.setStroke((1f * density).toInt(), Color.argb(70, 255, 255, 255))
            background = bg
            val pad = (11 * density).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)

            val spinner = ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
                tag = "ptr_spinner"
                isIndeterminate = true
                indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                visibility = View.GONE
            }
            val label = TextView(context).apply {
                tag = "ptr_label"
                text = "Обновление…"
                setTextColor(Color.WHITE)
                textSize = 13f
                visibility = View.GONE
            }
            addView(spinner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                marginStart = (11 * density).toInt()
            })
            addView(label, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER
            })
        }
        (parent as? ViewGroup)?.let { container ->
            container.findViewWithTag<View>("ptr_pill")?.let { if (it !== pill) container.removeView(it) }
            if (pill.parent == null) {
                val lp: ViewGroup.LayoutParams = if (container is FrameLayout) {
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                        topMargin = (14 * density).toInt()
                    }
                } else {
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
                container.addView(pill, lp)
            }
        }
        ptrIndicator = pill
        return pill
    }

    private fun ptrShowPull(pullPx: Float) {
        val pill = ptrEnsureIndicator()
        pill.visibility = View.VISIBLE
        pill.animate().cancel()
        pill.translationY = pullPx
        pill.alpha = maxOf(0.15f, pullPx / ptrThresholdPx)
        ptrSetBusy(false)
    }

    private fun ptrShowRefreshing() {
        val pill = ptrEnsureIndicator()
        pill.visibility = View.VISIBLE
        pill.animate().cancel()
        pill.translationY = 0f
        pill.alpha = 1f
        ptrSetBusy(true)
    }

    private fun ptrSetBusy(refreshing: Boolean) {
        val pill = ptrIndicator ?: return
        pill.findViewWithTag<ProgressBar>("ptr_spinner")?.visibility = if (refreshing) View.VISIBLE else View.GONE
        pill.findViewWithTag<TextView>("ptr_label")?.visibility = View.VISIBLE
    }

    private fun ptrHideIndicator(animate: Boolean, delayMs: Long = 0L) {
        val pill = ptrIndicator
        if (pill == null) {
            ptrEngaged = false
            ptrStartedAtTop = false
            ptrPullPx = 0f
            return
        }
        ptrHideRunnable?.let { pill.removeCallbacks(it) }
        ptrHideRunnable = null
        if (delayMs > 0L) {
            ptrHideRunnable = Runnable { ptrHideIndicator(animate = true, delayMs = 0L) }
            pill.postDelayed(ptrHideRunnable!!, delayMs)
            return
        }
        ptrEngaged = false
        ptrStartedAtTop = false
        ptrPullPx = 0f
        if (animate && pill.visibility == View.VISIBLE) {
            pill.animate().cancel()
            pill.animate().translationY(0f).alpha(0f).setDuration(180L).withEndAction {
                pill.visibility = View.GONE
                pill.alpha = 1f
            }.start()
        } else {
            pill.animate().cancel()
            pill.visibility = View.GONE
            pill.translationY = 0f
            pill.alpha = 1f
        }
    }

    /** Скорость в пикселях в секунду; знак — как у колеса (вниз положительно). */
    private fun startFling(velocityX: Float, velocityY: Float) {
        val v0 = kotlin.math.hypot(velocityX, velocityY)
        if (v0 < (if (scrollPhysicsEnabled) spMinFling else 120f))
            return
        cancelFling()
        var vx = velocityX
        var vy = velocityY
        if (scrollPhysicsEnabled && spQuadEnabled && v0 > 0f) {
            val ratio = (v0 / spQuadVref).coerceIn(0.05f, 3.2f)
            val scale = Math.pow(ratio.toDouble(), (spQuadExp - 1f).toDouble()).toFloat()
            vx *= scale
            vy *= scale
            android.util.Log.i(
                "LadybirdScroll",
                "SCROLL-PHYS: quad v=$v0 -> ${kotlin.math.hypot(vx, vy).toInt()} px/s (exp=$spQuadExp vref=$spQuadVref)",
            )
        }
        if (scrollPhysicsEnabled) {
            android.util.Log.i(
                "LadybirdScroll",
                "SCROLL-PHYS: fling v=${v0.toInt()} -> ${kotlin.math.hypot(vx, vy).toInt()} px/s k=$spDecayK stop=$spStop",
            )
        }
        flingVelocityX = vx
        flingVelocityY = vy
        flingLastFrameMillis = 0L
        val centerX = width / 2f
        val centerY = height / 2f
        // 5b-3 cadence: статистика кадров этого флинга (для k_eff и лога).
        var flingFrames = 0
        var flingDtSum = 0f
        var flingStartMs = 0L
        var dtEmaMs = 0f
        var flingKEff = spDecayK
        val callback = object : android.view.Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val now = android.os.SystemClock.uptimeMillis()
                val last = flingLastFrameMillis
                flingLastFrameMillis = now
                val dtSeconds = if (last == 0L) 0.016f else ((now - last).coerceAtMost(50L)) / 1000f
                // 5b-3 cadence: фактический dt кадров флинга → EMA → k_eff = kBase*(dtEma/8.33)^alpha.
                flingFrames += 1
                flingDtSum += dtSeconds
                if (flingFrames == 1) {
                    flingStartMs = now
                    dtEmaMs = dtSeconds * 1000f
                } else if (flingFrames == 2) {
                    dtEmaMs = dtSeconds * 1000f
                } else {
                    dtEmaMs = dtEmaMs * 0.8f + dtSeconds * 1000f * 0.2f
                }
                flingKEff = if (scrollPhysicsEnabled && spCadenceAdapt) {
                    val ratio = (dtEmaMs / spCadenceRefMs).coerceIn(0.5f, 4f)
                    spDecayK * Math.pow(ratio.toDouble(), spCadenceAlpha.toDouble()).toFloat()
                } else {
                    spDecayK
                }
                val dx = flingVelocityX * dtSeconds
                val dy = flingVelocityY * dtSeconds
                // Дельты колеса движок ждёт в CSS-пикселях. Шлём как обычное продолжение
                // жеста (phase=1): страница прокручивается синхронно, без опоры на
                // momentum-логику композитора, которой у нас на Android нет.
                viewImpl.wheelEvent(centerX, centerY, -dx / cssPixelDensity, -dy / cssPixelDensity, 1)
                // Оценка «мы у верха» для pull-to-refresh: в оценку идёт та же колесная дельта,
                // что ушла движку (-dy), а не дельта пальца: при инерции вниз по странице она > 0.
                ptrFeedScrollPx(-dy)
                // Композитор колесо не обрабатывает: после каждого шага инерции просим
                // перерисовку сами, иначе кадр остаётся старым и инерция визуально «рвётся».
                invalidate()
                onScrollDirection(if (flingVelocityY < 0f) -1 else 1)
                // Знак как у драга (onScrollDelta(dy) при касании): при инерции вниз dy < 0. Раньше здесь
                // стоял минус, и панель навигации, спрятавшись при драге, на инерции выезжала обратно и
                // оставалась поверх футера страницы.
                onScrollDelta(dy * cssPixelDensity)
                // Затухание инерции: 5b-3 — exp(-k_eff*dt) (k_eff по фактической каденции), единая физика;
                // без физики (ff-fling-off.flag) — прежняя формула 0.975/кадр по реальной частоте.
                val decay = if (scrollPhysicsEnabled)
                    Math.exp(-flingKEff.toDouble() * dtSeconds.toDouble()).toFloat()
                else
                    Math.pow(0.975, dtSeconds * displayRefreshRate.toDouble()).toFloat()
                flingVelocityX *= decay
                flingVelocityY *= decay
                if (kotlin.math.hypot(flingVelocityX, flingVelocityY) < (if (scrollPhysicsEnabled) spStop else 25f)) {
                    if (scrollPhysicsEnabled) {
                        val dtAvg = if (flingFrames > 0) 1000f * flingDtSum / flingFrames else 0f
                        android.util.Log.i(
                            "LadybirdScroll",
                            "SCROLL-PHYS: fling end frames=$flingFrames dtAvg=${"%.2f".format(dtAvg)}ms dur=${now - flingStartMs}ms kBase=$spDecayK kEff=${"%.3f".format(flingKEff)} alpha=$spCadenceAlpha adapt=$spCadenceAdapt",
                        )
                    }
                    flingCallback = null
                    // Инерция закончилась — закрываем жест прокрутки, чтобы движок
                    // не считал его висящим (иначе следующий тап может промахиваться).
                    viewImpl.wheelEvent(width / 2f, height / 2f, 0.0f, 0.0f, 3)
                    return
                }
                flingChoreographer.postFrameCallback(this)
            }
        }
        flingCallback = callback
        flingChoreographer.postFrameCallback(callback)
    }

    // Пробный touchmove отправляем один раз: пока движок не ответил, кому принадлежит жест,
    // дальше не шлём движения, иначе страница успевает прокрутиться несколько шагов, а потом
    // мы начинаем колёсный скролл — получается двойная прокрутка и промахи нажатий.
    private var probeMoveSent = false

    private var lastTouchY: Float = 0f
    private var lastTouchX: Float = 0f
    private var touchSlopReached: Boolean = false
    private var downX: Float = 0f
    private var downY: Float = 0f

    // --- Pull-to-refresh (Chrome-like) ---
    // Движок не отдаёт смещение прокрутки через JNI, поэтому «у верха» — эвристика по тем
    // колесным дельтам, что реально уходят движку (в тех же единицах, что двигался палец):
    // скролл вниз (палец вверх, колесо > 0) увеличивает оценку, скролл вверх (палец вниз,
    // колесо < 0) уменьшает, снизу зажата на 0. Оценка 0 — страница у верха.
    // Важно: кормить оценку нужно КОЛЕСНОЙ дельтой (-dy), а не дельтой пальца (dy): иначе
    // прокрутка вниз обнуляет оценку и следующий свайп вверх принимается за pull вниз.
    // Эвристика дрейфует (докрутка за границу/вложенные скроллеры): при переполнении она
    // завышает прокрутку, поэтому PTR скорее не покажется, чем покажется ложно.
    // После навигации внутри движка (клик по ссылке, назад/вперёд) оценка не сбрасывается:
    // в Kotlin нет колбэка о смене документа, а сброс на каждый on_url_change ломал бы SPA
    // (pushState при прокрученной странице). Это тоже источник дрейфа.
    private var ptrScrollEstimatePx: Float = 0f
    private var ptrDownX: Float = 0f
    private var ptrDownY: Float = 0f
    private var ptrStartedAtTop: Boolean = false
    private var ptrEngaged: Boolean = false
    private var ptrPullPx: Float = 0f
    private var ptrIndicator: FrameLayout? = null
    private var ptrHideRunnable: Runnable? = null

    // Жест «назад» от края экрана, как в других мобильных браузерах.
    var onEdgeSwipeBack: () -> Unit = {}
    /** Pull-to-refresh: включён по умолчанию; стартовая страница и модальные окна его не вызывают,
     *  но флаг позволяет Activity явно глушить жест (dialogs, start page, PiP). */
    var pullToRefreshEnabled: Boolean = true
    private var edgeSwipeCandidate = false
    private var edgeSwipeConsumed = false
    private var edgeSwipeStartX = 0f
    private val edgeSwipeZone: Float get() = 24f * resources.displayMetrics.density
    private val edgeSwipeDistance: Float get() = 64f * resources.displayMetrics.density

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Щипок двумя пальцами: пока палец не один, прокрутку не отправляем,
        // а меняем масштаб страницы.
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    pinchStartDistance = pointerDistance(event)
                    pinchStartZoom = currentZoom
                    isPinching = true
                    pinchZoomChanged = false
                    touchSlopReached = true
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount - 1 < 2) {
                    isPinching = false
                    finishPinchZoom()
                }
                return true
            }
        }
        if (isPinching) {
            if (event.actionMasked == MotionEvent.ACTION_MOVE && event.pointerCount >= 2) {
                val distance = pointerDistance(event)
                if (pinchStartDistance > 0f) {
                    val zoom = (pinchStartZoom * (distance / pinchStartDistance))
                        .coerceIn(MIN_PAGE_ZOOM, MAX_PAGE_ZOOM)
                    currentZoom = zoom
                    viewImpl.setZoomLevel(zoom)
                    pinchZoomChanged = true
                }
                return true
            }
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                isPinching = false
                finishPinchZoom()
                touchSlopReached = false
                // Щипок не завершал touch-контакт: без touchcancel движок оставлял палец нажатым,
                // и следующее касание приходило как продолжение старого (промахи/ложные клики).
                if (!touchContactCanceled) {
                    touchContactCanceled = true
                    viewImpl.touchEvent(3, event.x, event.y, event.rawX, event.rawY)
                }
                return true
            }
        }

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                // Ключевой момент: мы перехватываем touch и не вызываем super.onTouchEvent(),
                // поэтому View сам не забирает фокус. Без Android-фокуса IME вообще не подключается
                // к нашему InputConnection (mServedView = null в dumpsys input_method).
                if (!hasFocus())
                    requestFocus()
                flingWasActiveAtDown = flingCallback != null
                if (scrollPhysicsEnabled && spCarryEnabled) {
                    carriedFlingVx = if (flingWasActiveAtDown) flingVelocityX else 0f
                    carriedFlingVy = if (flingWasActiveAtDown) flingVelocityY else 0f
                }
                cancelFling()
                gestureOwner = GestureOwner.Undecided
                probeMoveSent = false
                // Каждый новый жест начинается с живого контакта: без сброса после первой
                // прокрутки мы больше не отменяем контакт в движке, его touch-указатель
                // остаётся активным со старой целью, и тапы уходят в соседние элементы.
                touchContactCanceled = false
                // touchstart на ACTION_DOWN: без него страница не получит полноценный жест,
                // а движок выбрасывает touchmove без начатого контакта.
                viewImpl.touchEvent(0, event.x, event.y, event.rawX, event.rawY)
                velocityTracker?.recycle()
                velocityTracker = android.view.VelocityTracker.obtain().also { it.addMovement(event) }
                lastTouchY = event.y
                lastTouchX = event.x
                touchSlopReached = false
                // В движок «нажатие мыши» пока не отправляем: сначала выясним, тап это или жест.
                // Иначе движок видит зажатую кнопку на время всей прокрутки и залипает.
                downX = event.x
                downY = event.y
                edgeSwipeCandidate = downX <= edgeSwipeZone || downX >= width - edgeSwipeZone
                edgeSwipeConsumed = false
                edgeSwipeStartX = downX

                // Pull-to-refresh: запоминаем точку касания и «мы у верха» (эвристика, см. ptrScrollEstimatePx).
                ptrHideRunnable?.let { ptrIndicator?.removeCallbacks(it) }
                ptrHideRunnable = null
                ptrDownX = event.x
                ptrDownY = event.y
                ptrStartedAtTop = pullToRefreshEnabled && visibility == View.VISIBLE &&
                    (context as? android.app.Activity)?.isInPictureInPictureMode != true &&
                    ptrScrollEstimatePx <= 0f && !isSelecting && !isPinching
                ptrEngaged = false
                ptrPullPx = 0f

                // Долгое нажатие без движения — контекстное меню (как в мобильных браузерах).
                longPressX = event.x
                longPressY = event.y
                longPressRunnable?.let { longPressHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    if (touchSlopReached || isPinching)
                        return@Runnable
                    touchSlopReached = true
                    // Завершаем touch-контакт: иначе движок считает жест незакрытым и не отдаёт
                    // совместимые mouse-события, без которых не начать выделение.
                    viewImpl.touchEvent(3, longPressX, longPressY, longPressX, longPressY)
                    // Начинаем выделение: двойной клик выделяет слово под пальцем,
                    // дальнейшее движение с зажатой кнопкой расширит выделение.
                    isSelecting = true
                    viewImpl.mouseEvent(MotionEvent.ACTION_DOWN, longPressX, longPressY, longPressX, longPressY, clickCount = 2)
                }
                longPressRunnable = runnable
                longPressHandler.postDelayed(runnable, 500L)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                longPressRunnable?.let { longPressHandler.removeCallbacks(it) }
                longPressRunnable = null
                if (isSelecting) {
                    // Если после долгого нажатия палец пошёл вертикально — это попытка прокрутить,
                    // а не продлить выделение. На телефоне прокрутка важнее: отменяем выделение.
                    val movedY = event.y - lastTouchY
                    val movedX = event.x - lastTouchX
                    if (abs(movedY) > 24f && abs(movedY) > abs(movedX)) {
                        isSelecting = false
                        cancelSelectionForScroll(event)
                        return true
                    }
                    viewImpl.mouseMove(event.x, event.y, event.rawX, event.rawY)
                    lastTouchY = event.y
                    lastTouchX = event.x
                    return true
                }
                val dy = event.y - lastTouchY
                val dx = event.x - lastTouchX
                lastTouchY = event.y
                lastTouchX = event.x
                velocityTracker?.addMovement(event)

                // Свайп от края: уводим в историю назад, не отдавая жест странице.
                if (edgeSwipeCandidate && !edgeSwipeConsumed) {
                    val fromEdge = event.x - edgeSwipeStartX
                    val vertical = abs(event.y - downY)
                    if (abs(fromEdge) > edgeSwipeDistance && abs(fromEdge) > vertical * 1.5f) {
                        edgeSwipeConsumed = true
                        touchSlopReached = true
                        viewImpl.touchEvent(3, event.x, event.y, event.rawX, event.rawY)
                        touchContactCanceled = true
                        return true
                    }
                }
                if (edgeSwipeConsumed) {
                    if (ptrEngaged) {
                        ptrEngaged = false
                        ptrStartedAtTop = false
                        ptrPullPx = 0f
                        ptrHideIndicator(animate = false)
                    }
                    return true
                }

                if (!touchSlopReached) {
                    // ПЕРЕНОС: slop считается от точки ACTION_DOWN, а не от предыдущего MOVE. Медленный свайп
                    // приходит многими мелкими шагами (< 8 px за событие) — старый пер-событийный порог не
                    // срабатывал никогда: прокрутка не начиналась, а ACTION_UP обрабатывался как тап и
                    // открывал ссылку под пальцем. Берём платформенный 8 dp slop по расстоянию от DOWN.
                    if (abs(event.x - downX) < touchSlopPx && abs(event.y - downY) < touchSlopPx)
                        return true
                    touchSlopReached = true
                }

                // Pull-to-refresh: только у самого верха страницы (оценка прокрутки == 0),
                // вертикальный drag вниз за slop, не выделение/pinch/жест страницы; горизонталь
                // или возврат отменяют попытку и возвращают жест обычной прокрутке.
                val ptrAllowed = pullToRefreshEnabled && visibility == View.VISIBLE &&
                    (context as? android.app.Activity)?.isInPictureInPictureMode != true &&
                    !isSelecting && !isPinching && !edgeSwipeConsumed && gestureOwner != GestureOwner.Page
                // Если обычная прокрутка в этом жесте уже вернула страницу к верху (оценка дошла
                // до 0), разрешаем pull заново и отсчитываем его от текущей точки пальца, а не от
                // ACTION_DOWN: иначе «докрутил до верха и потянул вниз» не срабатывало бы до
                // следующего касания, а при завышенной оценке — стартовало бы с рывка.
                if (!ptrEngaged && ptrAllowed && !ptrStartedAtTop && ptrScrollEstimatePx <= 0f) {
                    ptrStartedAtTop = true
                    ptrDownX = event.x
                    ptrDownY = event.y
                }
                val ptrMovedY = event.y - ptrDownY
                val ptrMovedX = event.x - ptrDownX
                if (ptrEngaged || (ptrAllowed && ptrStartedAtTop && ptrScrollEstimatePx <= 0f)) {
                    if (!ptrEngaged && ptrMovedY > ptrTouchSlopPx && abs(ptrMovedY) > abs(ptrMovedX) * 1.3f) {
                        ptrEngaged = true
                        touchSlopReached = true
                        if (!touchContactCanceled) {
                            viewImpl.touchEvent(3, event.x, event.y, event.rawX, event.rawY)
                            touchContactCanceled = true
                        }
                    }
                    if (ptrEngaged) {
                        if (ptrMovedY < -ptrTouchSlopPx || abs(ptrMovedX) > abs(ptrMovedY) * 1.3f) {
                            ptrEngaged = false
                            ptrStartedAtTop = false
                            ptrHideIndicator(animate = true)
                            // дальше обычный dispatch: страница снова получает колесо
                        } else {
                            ptrPullPx = maxOf(0f, (ptrMovedY - ptrTouchSlopPx) * 0.45f).coerceAtMost(ptrThresholdPx * 1.5f)
                            ptrShowPull(ptrPullPx)
                            return true
                        }
                    }
                }

                when (gestureOwner) {
                    GestureOwner.Page -> {
                        // Страница владеет жестом: только touch, колесо не шлём.
                        viewImpl.touchEvent(1, event.x, event.y, event.rawX, event.rawY)
                    }
                    GestureOwner.Scroll -> {
                        if (!touchContactCanceled) {
                            viewImpl.touchEvent(3, event.x, event.y, event.rawX, event.rawY)
                            touchContactCanceled = true
                        }
                        // Композитор скроллит асинхронно и считает скорость для инерции.
                        viewImpl.wheelEvent(event.x, event.y, -dx / cssPixelDensity, -dy / cssPixelDensity, 1)
                        // Оценка «мы у верха» для pull-to-refresh: в неё идёт колесная дельта -dy,
                        // а не дельта пальца dy. Палец вверх (dy<0) → колесо >0 → страница едет вниз,
                        // оценка растёт; палец вниз (dy>0) → скролл вверх, оценка уменьшается.
                        ptrFeedScrollPx(-dy)
                    }
                    GestureOwner.Undecided -> {
                        // Первый шаг — проба: страница увидит touchmove и ответит, забирает ли жест.
                        // Дальше ждём ответ, движения не шлём (иначе страница прокрутится, а потом
                        // мы начнём колёсный скролл — двойная прокрутка и промахи).
                        if (!probeMoveSent) {
                            probeMoveSent = true
                            viewImpl.touchEvent(1, event.x, event.y, event.rawX, event.rawY)
                        }
                    }
                }
                if (dy != 0f) {
                    onScrollDirection(if (dy < 0f) -1 else 1)
                    onScrollDelta(dy)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                longPressRunnable?.let { longPressHandler.removeCallbacks(it) }
                longPressRunnable = null
                if (ptrEngaged || ptrPullPx > 0f) {
                    val triggered = ptrEngaged && ptrPullPx >= ptrThresholdPx
                    ptrEngaged = false
                    ptrStartedAtTop = false
                    val pullPx = ptrPullPx
                    ptrPullPx = 0f
                    if (triggered && pullToRefreshEnabled) {
                        // reload() возвращает страницу наверх — считаем оценку справедливой.
                        ptrScrollEstimatePx = 0f
                        ptrShowRefreshing()
                        reload()
                        ptrHideIndicator(animate = true, delayMs = 1600L)
                    } else {
                        ptrHideIndicator(animate = true)
                    }
                    velocityTracker?.recycle()
                    velocityTracker = null
                    touchSlopReached = false
                    return true
                }
                if (edgeSwipeConsumed) {
                    if (ptrEngaged) {
                        ptrEngaged = false
                        ptrStartedAtTop = false
                        ptrPullPx = 0f
                        ptrHideIndicator(animate = false)
                    }
                    edgeSwipeConsumed = false
                    edgeSwipeCandidate = false
                    touchSlopReached = false
                    onEdgeSwipeBack()
                    return true
                }
                if (isSelecting) {
                    isSelecting = false
                    touchSlopReached = false
                    viewImpl.mouseEvent(MotionEvent.ACTION_UP, event.x, event.y, event.rawX, event.rawY)
                    // Меню показываем после выделения: «Копировать выделенное», «Выделить всё» и т. д.
                    viewImpl.contextMenuEvent(event.x, event.y)
                    return true
                }
                // ПЕРЕНОС (r17 follow-up): тап — только если палец и в UP остался в пределах slop от ACTION_DOWN.
                // Очень быстрый флик может прийти как DOWN + UP без единого MOVE (Tecno: `input swipe ... 60`):
                // тогда touchSlopReached в MOVE не выставляется, и старый код считал это тапом → touchend → click
                // по ссылке в точке UP (scrollY=0). Теперь такой UP идёт в ветку жеста: touchcancel + докрутка.
                val upBeyondSlop = abs(event.x - downX) >= touchSlopPx || abs(event.y - downY) >= touchSlopPx
                if (!touchSlopReached && !upBeyondSlop) {
                    val now = android.os.SystemClock.uptimeMillis()
                    val soonAfterScroll = lastScrollGestureEndAt != 0L && now - lastScrollGestureEndAt < 1200L
                    lastScrollGestureEndAt = 0L
                    if (soonAfterScroll) {
                        // Тап, пока страница ещё доезжает после инерции: движок остановит прокрутку,
                        // но клик по элементу под пальцем может не сработать (цель «уехала» между
                        // down и up). Отменяем контакт и повторяем тап, когда прокрутка встала.
                        val x = event.x
                        val y = event.y
                        val rawX = event.rawX
                        val rawY = event.rawY
                        viewImpl.touchEvent(3, x, y, rawX, rawY)
                        if (!flingWasActiveAtDown) {
                            // Повторяем тап только если это не остановка инерции. Тап, которым палец
                            // просто останавливает fling, не должен открывать ссылку, которая успела
                            // уехать под палец: синтетический touchstart+touchend через 120 мс давал click.
                            postDelayed({
                                viewImpl.touchEvent(0, x, y, rawX, rawY)
                                viewImpl.touchEvent(2, x, y, rawX, rawY)
                            }, 120L)
                        }
                        scheduleImeCheck()
                        onPageTapped()
                        return true
                    }
                    // Короткое касание без движения — тап: touchstart уже ушёл на ACTION_DOWN,
                    // теперь завершаем контакт, клик LibWeb синтезирует сам.
                    viewImpl.touchEvent(2, event.x, event.y, event.rawX, event.rawY)
                    scheduleImeCheck()
                    onPageTapped()
                } else {
                    if (!touchContactCanceled) {
                        if (gestureOwner == GestureOwner.Page) {
                            // Страница владеет жестом (её touchmove отменён): завершаем контакт; click
                            // подавлен её preventDefault, поэтому touchend безопасен.
                            viewImpl.touchEvent(2, event.x, event.y, event.rawX, event.rawY)
                        } else {
                            // ПЕРЕНОС: жест после slop — не тап, поэтому контакт надо ОТМЕНИТЬ (touchcancel),
                            // а не завершить (touchend): LibWeb синтезирует click именно по touchend.
                            // Раньше touchcancel уходил только на следующем MOVE после вердикта пробы;
                            // если MOVE был один (быстрый флик, батчинг событий при занятом UI-потоке)
                            // или вердикт ещё не пришёл, на UP уходил touchend → свайп открывал ссылку.
                            touchContactCanceled = true
                            viewImpl.touchEvent(3, event.x, event.y, event.rawX, event.rawY)
                            if (gestureOwner != GestureOwner.Page) {
                                // Проба touchmove не успела перевести жест в Scroll: колесо за него ещё
                                // не отправлялось. Докручиваем накопленное от ACTION_DOWN расстояние
                                // одним шагом, чтобы короткий быстрый свайп всё-таки прокрутил страницу.
                                val totalDx = event.x - downX
                                val totalDy = event.y - downY
                                if (totalDx != 0f || totalDy != 0f) {
                                    viewImpl.wheelEvent(event.x, event.y, -totalDx / cssPixelDensity, -totalDy / cssPixelDensity, 1)
                                    ptrFeedScrollPx(-totalDy)
                                }
                            }
                        }
                    }
                    if (gestureOwner != GestureOwner.Page) {
                        lastScrollGestureEndAt = android.os.SystemClock.uptimeMillis()
                        // Конец жеста прокрутки. Композитор у нас колесо не обрабатывает
                        // (Android-ветка отдаёт его странице синхронно), поэтому инерцию
                        // докручиваем сами: берём скорость жеста и гасим её по кадрам.
                        var flingVx = 0f
                        var flingVy = 0f
                        velocityTracker?.let { tracker ->
                            tracker.computeCurrentVelocity(1000, 12000f)
                            flingVx = tracker.xVelocity
                            flingVy = tracker.yVelocity
                        }
                        // Сначала momentum-колесо, потом (по завершении инерции) Ended:
                        // если послать Ended раньше momentum, движок не докручивает.
                        // Знак: VelocityTracker отдаёт скорость пальца (вверх = минус),
                        // а startFling ожидает скорость колеса в тех же координатах, что и
                        // дельта жеста, — поэтому передаём как есть. Инверсия знака
                        // заставляла инерцию крутить страницу обратно к началу.
                        if (scrollPhysicsEnabled && spCarryEnabled) {
                            val carried = kotlin.math.hypot(carriedFlingVx, carriedFlingVy)
                            val gesture = kotlin.math.hypot(flingVx, flingVy)
                            if (carried >= spCarryMinCarried && gesture >= spCarryMinGesture) {
                                val dot = flingVx * carriedFlingVx + flingVy * carriedFlingVy
                                if (dot > 0f) {
                                    var nx = flingVx + carriedFlingVx * spCarryFactor
                                    var ny = flingVy + carriedFlingVy * spCarryFactor
                                    val mag = kotlin.math.hypot(nx, ny)
                                    if (mag > spCarryCap) {
                                        nx = nx / mag * spCarryCap
                                        ny = ny / mag * spCarryCap
                                    }
                                    flingVx = nx
                                    flingVy = ny
                                    android.util.Log.i(
                                        "LadybirdScroll",
                                        "SCROLL-PHYS: carry gesture=${gesture.toInt()} carried=${carried.toInt()} -> ${kotlin.math.hypot(nx, ny).toInt()} px/s",
                                    )
                                }
                            }
                        }
                        carriedFlingVx = 0f
                        carriedFlingVy = 0f
                        startFling(flingVx, flingVy)
                        // NB: forceRepaintAfterFling() здесь больше не вызываем: в движке
                        // 2026.50.1 смена высоты вьюпорта сбрасывает позицию скролла в начало,
                        // и страница «прыгала» наверх после каждого жеста.
                    }
                }
                velocityTracker?.recycle()
                velocityTracker = null
                touchSlopReached = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                longPressRunnable?.let { longPressHandler.removeCallbacks(it) }
                longPressRunnable = null
                if (ptrEngaged || ptrPullPx > 0f) {
                    ptrEngaged = false
                    ptrStartedAtTop = false
                    ptrPullPx = 0f
                    ptrHideIndicator(animate = false)
                }
                edgeSwipeConsumed = false
                edgeSwipeCandidate = false
                if (isSelecting) {
                    isSelecting = false
                    viewImpl.mouseEvent(MotionEvent.ACTION_UP, event.x, event.y, event.rawX, event.rawY)
                }
                cancelFling()
                velocityTracker?.recycle()
                velocityTracker = null
                touchSlopReached = false

                return true
            }

            else -> return super.onTouchEvent(event)
        }
    }

    /**
     * Заставляет движок пересчитать вьюпорт: после создания новой вкладки он иногда
     * рисует пустой кадр, пока размер не изменится хотя бы на пиксель.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (pipFrozenWidth > 0 && pipFrozenHeight > 0) {
            super.onMeasure(View.MeasureSpec.makeMeasureSpec(pipFrozenWidth, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(pipFrozenHeight, View.MeasureSpec.EXACTLY))
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    fun nudgeViewport() {
        if (width <= 0 || height <= 0)
            return
        viewImpl.setViewportGeometry(width, height + 1)
        viewImpl.setViewportGeometry(width, height)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Выгруженная WebView уже отделена от окна; не выделяем ей новый bitmap на late layout.
        if (disposed)
            return
        if ((context as? Activity)?.isInPictureInPictureMode != true) { lastNonPiPWidth = w; lastNonPiPHeight = h }
        android.util.Log.i("LadybirdGeo", "onSizeChanged ${oldw}x${oldh} -> ${w}x${h}" + if ((context as? Activity)?.isInPictureInPictureMode == true) " (PiP)" else "")
        contentBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // Кадр будет копироваться прямо в этот Bitmap: без второго прохода memcpy.
        viewImpl.setFrameTarget(contentBitmap)

        applyDevicePixelRatio()

        // Реальный экран (в физических пикселях) — движку для screen.* и полноэкранной вёрстки.
        val metrics = resources.displayMetrics
        viewImpl.setScreenSize(metrics.widthPixels, metrics.heightPixels, w, h)

        // FIXME: Account for scroll offset when view supports scrolling
        viewImpl.setViewportGeometry(w, h)
        // Перерисовываем, когда движок пришлёт кадр нового размера.
        invalidate()
    }

    /** Страницу показывае�� внешняя swapchain-презентация: свой битмап не трогаем. */
    var externalPresentationActive: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            runCatching { viewImpl.setExternalPresentationActive(value) }
        }

    private var drawCount = 0L
    private var lastDrawNanos = 0L
    private var drawIntervals = ArrayList<Long>()

    private fun recordDraw() {
        if (!perfStatsEnabled) return
        val now = System.nanoTime()
        if (lastDrawNanos != 0L) drawIntervals.add((now - lastDrawNanos) / 1000)
        lastDrawNanos = now
        drawCount += 1
        if (drawCount % 120 == 0L && drawIntervals.isNotEmpty()) {
            val sorted = drawIntervals.sorted()
            val p50 = sorted[sorted.size / 2]
            val p95 = sorted[(sorted.size * 95) / 100]
            val average = sorted.average().toLong()
            android.util.Log.i(
                "Ladybird",
                "DRAW-STATS: кадров=$drawCount средний_интервал=${average}мкс p50=${p50}мкс p95=${p95}мкс",
            )
            drawIntervals = ArrayList()
        }
    }

    private val frameCosts = ArrayList<Long>()
    // Отладочные счётчики кадров: только если рядом лежит perf-stats.flag.
    private val perfStatsEnabled: Boolean by lazy {
        java.io.File(context.getExternalFilesDir(null), "perf-stats.flag").exists()
    }

    override fun onDraw(canvas: Canvas) {
        if (disposed)
            return
        super.onDraw(canvas)
        val frameStarted = System.nanoTime()
        recordDraw()
        if (!externalPresentationActive) {
            viewImpl.drawIntoBitmap(contentBitmap)
            // Кадр растягиваем на весь View: во время смены размера (например, при уходе
            // в полный экран) битмап кадр может быть ещё старого размера, и без
            // масштабирования внизу оставалась неперерисованная полоса.
            if (contentBitmap.width > 0 && contentBitmap.height > 0) {
                canvas.drawBitmap(
                    contentBitmap,
                    null,
                    android.graphics.Rect(0, 0, width, height),
                    null,
                )
            }
        }
        if (perfStatsEnabled) {
            frameCosts.add((System.nanoTime() - frameStarted) / 1000)
        }
        if (perfStatsEnabled && frameCosts.size >= 120) {
            val sorted = frameCosts.sorted()
            val p50 = sorted[sorted.size / 2]
            val p95 = sorted[(sorted.size * 95) / 100]
            val average = sorted.average().toLong()
            android.util.Log.i(
                "Ladybird",
                "FRAME-COST(ui): n=${sorted.size} среднее=${average}мкс p50=${p50}мкс p95=${p95}мкс",
            )
            frameCosts.clear()
        }
    }

}
