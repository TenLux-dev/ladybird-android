/**
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.util.Log
import android.view.MotionEvent
import android.view.View
import java.net.URL

/**
 * Wrapper around WebView::ViewImplementation for use by Kotlin
 */
class WebViewImplementation(private val view: WebView) {
    // Instance Pointer to native object, very unsafe :)
    private var nativeInstance: Long = 0
    private lateinit var resourceDir: String
    private lateinit var connection: ServiceConnection

    fun initialize(resourceDir: String) {
        this.resourceDir = resourceDir
        nativeInstance = nativeObjectInit()
        // Движок по умолчанию держит 60 Гц: сообщаем реальную частоту дисплея (Android 120 Гц).
        view.applySystemDisplayRefreshRate()
    }

    /**
     * Вкладка под всплывающее окно: движок уже создал страницу, поэтому не заводим
     * свою, а привязываем существующую traversable к этому view.
     */
    fun initializeForPopup(traversable: Long) {
        nativeInstance = nativeObjectInitForPopup(traversable)
        view.applySystemDisplayRefreshRate()
    }

    /** Движок просит открыть вкладку под всплывающее окно; возвращаем идентификатор окна. */
    fun onNewWebViewRequested(activate: Boolean, traversable: Long): String =
        view.onNewWebViewRequested(activate, traversable)

    /** Страница закрыла окно (window.close) — вкладка больше не нужна. */
    fun onClosed() {
        view.onClosed()
    }

    /** B1 (lb248): id вкладки в движке (ViewImplementation::view_id); им же пользуются extension action API. */
    fun viewId(): Long = if (nativeInstance == 0L) 0L else nativeViewId(nativeInstance)

    fun dispose() {
        if (nativeInstance == 0L)
            return
        nativeObjectDispose(nativeInstance)
        nativeInstance = 0
    }

    /** Масштаб страницы: 1.0 — как есть, 1.8 — крупнее. */
    fun setZoomLevel(level: Double) {
        if (nativeInstance == 0L)
            return
        nativeSetZoomLevel(nativeInstance, level)
    }

    /** W2: фактический масштаб движка (доля единицы) — синхронизация процента в меню. */
    fun zoomLevel(): Double {
        if (nativeInstance == 0L)
            return 1.0
        return nativeGetZoomLevel(nativeInstance)
    }

    fun loadURL(url: String) {
        if (nativeInstance == 0L)
            return
        nativeLoadURL(nativeInstance, url)
    }

    // Zero-copy: true while the compositor presents frames itself via its AHB swapchain, so native can skip
    // copying each frame into the Android bitmap (10 MB/frame, ~6 ms on the UI main thread).
    fun setExternalPresentationActive(active: Boolean) {
        nativeSetExternalPresentationActive(nativeInstance, active)
    }

    fun setFrameTarget(bitmap: Bitmap) {
        if (nativeInstance == 0L)
            return
        nativeSetFrameTarget(nativeInstance, bitmap)
    }

    fun drawIntoBitmap(bitmap: Bitmap) {
        if (nativeInstance == 0L)
            return
        nativeDrawIntoBitmap(nativeInstance, bitmap)
    }

    /** Реальный размер экрана в физических пикселях: нужен движку для screen.* и полноэкранной вёрстки. */
    fun setScreenSize(width: Int, height: Int, availableWidth: Int, availableHeight: Int) {
        if (nativeInstance == 0L)
            return
        nativeSetScreenRect(nativeInstance, width, height, availableWidth, availableHeight)
    }

    fun setViewportGeometry(w: Int, h: Int) {
        if (nativeInstance == 0L)
            return
        nativeSetViewportGeometry(nativeInstance, w, h)
    }

    fun setDevicePixelRatio(ratio: Float) {
        if (nativeInstance == 0L)
            return
        nativeSetDevicePixelRatio(nativeInstance, ratio)
    }

    // Частота дисплея (Гц) -> движок: maximum_frames_per_second и композитор display_refresh_rate.
    fun setDisplayRefreshRate(hz: Float) {
        if (nativeInstance == 0L)
            return
        nativeSetDisplayRefreshRate(nativeInstance, hz)
    }

    fun mouseEvent(eventType: Int, x: Float, y: Float, rawX: Float, rawY: Float, clickCount: Int = 1) {
        if (nativeInstance == 0L)
            return
        nativeMouseEvent(nativeInstance, eventType, x, y, rawX, rawY, clickCount)
    }

    /** «Версия для ПК»: переключает UA процесса между мобильным и десктопным. */
    fun setDesktopMode(enabled: Boolean) {
        if (nativeInstance == 0L)
            return
        nativeSetDesktopMode(nativeInstance, enabled)
    }

    // --- B6a (PWA): Web App Manifest ---

    /**
     * Запросить у движка Web App Manifest текущего документа. Движок найдёт <link rel="manifest">,
     * страница скачает манифест, движок его разберёт; результат придёт в [onWebAppManifestChanged].
     * force=true — переопросить заново (например, по кнопке «Установить приложение»).
     */
    fun requestWebAppManifest(force: Boolean = false) {
        if (nativeInstance == 0L)
            return
        nativeRequestWebAppManifest(nativeInstance, force)
    }

    /** Последний JSON состояния Web App Manifest текущего документа ("" — опроса ещё не было). */
    fun webAppManifestJson(): String =
        if (nativeInstance == 0L) "" else nativeWebAppManifestJson(nativeInstance) ?: ""

    /** Вызывается из native: состояние Web App Manifest документа (JSON, см. WebView::WebAppManifestUpdate). */
    fun onWebAppManifestChanged(json: String) {
        view.handleWebAppManifestChanged(json)
    }

    /** Выход из полноэкранного видео (по кнопке Back). */
    /** Фокус окна: движок ждёт его, прежде чем, например, обрабатывать getUserMedia. */
    fun setSystemFocus(focused: Boolean) {
        nativeSetSystemFocus(nativeInstance, focused)
    }

    /** prefers-color-scheme страницы: 0 — авто, 1 — светлая, 2 — тёмная. */
    fun setPreferredColorScheme(scheme: Int) {
        if (nativeInstance == 0L)
            return
        nativeSetPreferredColorScheme(nativeInstance, scheme)
    }

    fun exitFullscreen() {
        if (nativeInstance == 0L)
            return
        nativeExitFullscreen(nativeInstance)
    }

    /** Движение с зажатой кнопкой: расширяет выделение текста. */
    fun mouseMove(x: Float, y: Float, rawX: Float, rawY: Float) {
        if (nativeInstance == 0L)
            return
        nativeMouseEvent(nativeInstance, 2, x, y, rawX, rawY, 1)
    }

    /** type: 0 = touchstart, 1 = touchmove, 2 = touchend, 3 = touchcancel. */
    fun touchEvent(type: Int, x: Float, y: Float, rawX: Float, rawY: Float) {
        if (nativeInstance == 0L)
            return
        nativeTouchEvent(nativeInstance, type, x, y, rawX, rawY)
    }

    /** Результат пробного touchmove: true — страница отменила touch и владеет жестом. */
    @Suppress("unused")
    private fun onTouchMoveHandled(cancelled: Boolean) {
        touchMoveHandledCallback?.invoke(cancelled)
    }

    /** Колбэк для WebView: сюда приходит вердикт страницы по пробному touchmove. */
    var touchMoveHandledCallback: ((Boolean) -> Unit)? = null

    fun wheelEvent(x: Float, y: Float, deltaX: Float, deltaY: Float, gesturePhase: Int = 0) {
        if (nativeInstance == 0L)
            return
        nativeWheelEvent(nativeInstance, x, y, deltaX, deltaY, gesturePhase)
    }

    fun canGoBack(): Boolean = nativeInstance != 0L && nativeCanGoBack(nativeInstance)

    fun canGoForward(): Boolean = nativeInstance != 0L && nativeCanGoForward(nativeInstance)

    // Список шагов истории текущей вкладки в виде JSON: [{"step":N,"url":"..."}]
    fun historyJson(): String = if (nativeInstance == 0L) "[]" else nativeHistoryJson(nativeInstance) ?: "[]"

    fun traverseToStep(step: Int) {
        if (nativeInstance == 0L)
            return
        nativeTraverseToStep(nativeInstance, step)
    }

    fun goForward() {
        if (nativeInstance == 0L)
            return
        nativeGoForward(nativeInstance)
    }

    // Состояние IME по данным движка: true — сфокусировано поле ввода.
    fun isImeEnabled(): Boolean = nativeInstance != 0L && nativeIsImeEnabled(nativeInstance)

    fun reload() {
        nativeReload(nativeInstance)
    }

    // Отменяет текущую загрузку: без этого движок игнорирует новый переход,
    // если предыдущая навигация ещё не закоммичена.
    fun stopLoading() {
        nativeStopLoading(nativeInstance)
    }

    // Сообщает движку, виден ли браузер: при скрытии страница перестаёт тратить CPU.
    fun setSystemVisibility(visible: Boolean) {
        if (nativeInstance == 0L)
            return
        nativeSetSystemVisibility(nativeInstance, visible)
    }

    // --- ввод текста (IME) ---

    fun commitText(text: String, replacementStart: Int, replacementLength: Int) {
        nativeCommitText(nativeInstance, text, replacementStart, replacementLength)
    }

    fun setMarkedText(text: String) {
        nativeSetMarkedText(nativeInstance, text)
    }

    fun unmarkText() {
        // B1c (lb248): stale IME callbacks can arrive after dispose (nativeInstance == 0): never call native with 0.
        if (nativeInstance == 0L)
            return
        nativeUnmarkText(nativeInstance)
    }

    fun deleteBackward() {
        nativeDeleteBackward(nativeInstance)
    }

    fun keyEvent(keyCode: Int, codePoint: Int, modifierState: Int, pressed: Boolean) {
        nativeKeyEvent(nativeInstance, keyCode, codePoint, modifierState, pressed)
    }

    // Вызывается из native при изменении состояния IME (фокус на поле ввода).
    fun onImeStateChanged(
        enabled: Boolean,
        isSensitive: Boolean,
        cursorPosition: Int,
        anchorPosition: Int,
        textBeforeCursor: String,
        textAfterCursor: String,
    ) {
        view.onImeStateChanged(enabled, isSensitive, cursorPosition, anchorPosition, textBeforeCursor, textAfterCursor)
    }

    // --- PW-138 (M2): evaluateJavascript и события PasswordBridge ---

    /**
     * Запускает скрипт в main world верхнего документа. Результат (строка) придёт в
     * [onJsResult] с тем же requestId; при исключении/синтаксической ошибке результата не
     * будет — очередь в WebView.kt снимает запрос по таймауту. timeoutMs — тот же таймаут,
     * что ждёт очередь: нативный guard канала = timeoutMs + 300 мс.
     */
    fun evaluateJavascript(requestId: Int, script: String, timeoutMs: Long) {
        if (nativeInstance == 0L)
            return
        nativeEvaluateJavascript(nativeInstance, script, requestId, timeoutMs.toInt())
    }

    /** Reader mode: показать HTML из UI как about:srcdoc в этой вкладке. */
    fun loadHtml(html: String) {
        if (nativeInstance == 0L)
            return
        nativeLoadHtml(nativeInstance, html)
    }

    /** Nonce служебного prompt-транспорта "__ladybird_pw__:<nonce>:<json>" для этой вкладки. */
    fun setPasswordNonce(nonce: String) {
        if (nativeInstance == 0L)
            return
        nativeSetPasswordNonce(nativeInstance, nonce)
    }

    /** Вызывается из native: результат evaluateJavascript (строковый DebuggerValue или isError). */
    fun onJsResult(requestId: Int, value: String, isError: Boolean) {
        view.onJsResult(requestId, value, isError)
    }

    /** Вызывается из native: страница прислала событие PasswordBridge служебным prompt. */
    fun onPasswordEvent(nonce: String, payload: String) {
        view.handlePasswordEvent(nonce, payload)
    }

    // --- выделение, копирование, поиск по странице ---

    fun selectAll() {
        if (nativeInstance == 0L)
            return
        nativeSelectAll(nativeInstance)
    }

    fun copySelectedText() {
        if (nativeInstance == 0L)
            return
        nativeCopySelectedText(nativeInstance)
    }

    fun findInPage(query: String) {
        if (nativeInstance == 0L)
            return
        nativeFindInPage(nativeInstance, query)
    }

    fun findNext() {
        if (nativeInstance == 0L)
            return
        nativeFindInPageNext(nativeInstance)
    }

    fun findPrevious() {
        if (nativeInstance == 0L)
            return
        nativeFindInPagePrevious(nativeInstance)
    }

    fun endFindInPage() {
        if (nativeInstance == 0L)
            return
        nativeFindInPageEnd(nativeInstance)
    }

    /** Движок прислал выделенный текст — отдаём его в WebView (там копируем в буфер). */
    /** Вызывается из native, когда движок просит полноэкранный режим. */
    @Suppress("unused")
    fun onFullscreenChanged(fullscreen: Boolean) {
        view.onFullscreenChanged(fullscreen)
    }

    /** screen.orientation.lock(): тип блокировки 0..7, 255 — unlock. */
    fun onScreenOrientationLock(lockType: Int) {
        view.onScreenOrientationLock(lockType)
    }

    fun onSelectedText(text: String) {
        view.onSelectedText(text)
    }

    /** Долгое нажатие: просим движок открыть контекстное меню в точке (x, y). */
    fun contextMenuEvent(x: Float, y: Float) {
        if (nativeInstance == 0L)
            return
        nativeContextMenuEvent(nativeInstance, x, y)
    }

    /** 0.2.7: движок сообщил о падении WebContent-процесса (страница потеряна). */
    fun onProcessDied() {
        view.onProcessDied()
    }

    /** Движок прислал данные контекстного меню. */
    fun onContextMenu(kind: Int, linkUrl: String, pageUrl: String, selectedText: String) {
        view.onContextMenu(kind, linkUrl, pageUrl, selectedText)
    }

    /** Движок сообщил, сколько совпадений нашлось при поиске по странице. */
    fun onFindInPage(current: Int, total: Int) {
        view.onFindInPage(current, total)
    }

    fun goBack() {
        nativeGoBack(nativeInstance)
    }

    // Functions called from native code
    fun bindWebContentService(ipcFd: Int) {
        val connector = LadybirdServiceConnection(view.context.applicationContext, ipcFd, resourceDir)
        connector.onDisconnect = {
            // Процесс страницы умер (Android его убил или он упал). Восстановить
            // движок на месте нельзя — предлагаем перезапустить браузер.
            Log.e("WebContentView", "WebContent Died! :(")
            view.onProcessDied()
        }
        // FIXME: Unbind this at some point maybe
        view.context.applicationContext.bindService(
            Intent(view.context.applicationContext, WebContentService::class.java),
            connector,
            Context.BIND_AUTO_CREATE
        )
        connection = connector
    }

    fun invalidateLayout() {
        // Новый кадр — это повод перерисовать, а не переразметить. requestLayout() здесь вызывал
        // полный проход measure/layout на каждый кадр, и в связке с пересчётом вьюпорта это
        // превращалось в бесконечную петлю «кадр -> layout -> новый кадр» (CPU 100% в простое).
        // При zero-copy презентации (externalPresentationActive) кадр показывает сам композитор в AHB,
        // а WebView.onDraw ничего не рисует: invalidate() на каждый кадр только заставлял Android
        // перерисовывать всё окно UI вхолостую.
        if (view.externalPresentationActive) {
            return
        }
        view.invalidate()
    }

    fun onLoadStart(url: String, isRedirect: Boolean) {
        // W2 (per-site zoom): запоминаем ключ сайта и показываем в меню сохранённый для хоста процент;
        // масштаб применяется по завершении загрузки (onPageLoadFinishedForZoom), а не сбросом к 100%.
        view.onPageLoadStartedForZoom(url)
        view.onLoadStart(url, isRedirect)
    }

    // 0.3.1: главный фрейм не загрузился (error page about:error); url — адрес, который не открылся.
    fun onMainFrameLoadFailed(url: String) {
        view.onPageLoadFailedForZoom(url)
        view.onMainFrameLoadFailed(url)
    }

    // 0.3.1: главный фрейм завершил загрузку без сетевого сбоя (error page сбоя приходит выше).
    fun onMainFrameLoadFinished(url: String) {
        view.onPageLoadFinishedForZoom(url)
        view.onMainFrameLoadFinished(url)
    }

    // Вызывается из native при смене состояния загрузки страницы.
    fun onLoadingStateChanged(isLoading: Boolean) {
        view.onLoadingStateChanged(isLoading)
    }

    // Вызывается из native: изменилась доступность переходов по истории.
    fun onNavigationStateChanged(canGoBack: Boolean, canGoForward: Boolean) {
        view.onNavigationStateChanged(canGoBack, canGoForward)
    }

    // Вызывается из native: движок отдал иконку страницы в виде PNG (или null).
    fun onFaviconChanged(png: ByteArray?) {
        view.onFaviconChanged(png)
    }

    // Вызывается из native: сколько запросов страницы ещё в работе и сколько уже завершилось.
    fun onNetworkProgress(active: Int, finished: Int) {
        view.onNetworkProgress(active, finished)
    }

    // Движок просит выбрать файлы: accept-токены JSON-массивом и флаг «можно несколько».
    fun onFilePickerRequested(acceptJson: String, allowMultiple: Boolean) {
        view.onFilePickerRequested(acceptJson, allowMultiple)
    }

    // --- JS-диалоги ---
    fun onAlertDialog(message: String) {
        view.onAlertDialog(message)
    }

    fun onConfirmDialog(message: String) {
        view.onConfirmDialog(message)
    }

    fun onPromptDialog(message: String, defaultText: String) {
        view.onPromptDialog(message, defaultText)
    }

    fun onSetPromptText(text: String) {
        view.onSetPromptText(text)
    }

    fun onAcceptDialog() {
        view.onAcceptDialog()
    }

    fun onDismissDialog() {
        view.onDismissDialog()
    }

    fun alertClosed() {
        if (nativeInstance != 0L)
            nativeAlertClosed(nativeInstance)
    }

    fun confirmClosed(accepted: Boolean) {
        if (nativeInstance != 0L)
            nativeConfirmClosed(nativeInstance, accepted)
    }

    fun promptClosed(text: String?) {
        if (nativeInstance != 0L)
            nativePromptClosed(nativeInstance, text)
    }

    // --- заголовок страницы и поля форм ---
    fun onTitleChanged(title: String) {
        view.onTitleChanged(title)
    }

    fun onRequestDatePicker(inputType: String, value: String, minimum: String, maximum: String) {
        view.onRequestDatePicker(inputType, value, minimum, maximum)
    }

    fun onRequestColorPicker(currentColor: Int) {
        view.onRequestColorPicker(currentColor)
    }

    fun datePickerClosed(value: String?) {
        if (nativeInstance != 0L)
            nativeDatePickerClosed(nativeInstance, value)
    }

    fun colorPickerUpdate(argb: Int?, closed: Boolean) {
        if (nativeInstance != 0L)
            nativeColorPickerUpdate(nativeInstance, argb ?: 0, argb != null, closed)
    }

    // Разрешения сайта: движок спрашивает, UI показывает шторку и отвечает.
    fun onPermissionPrompt(promptId: Int, name: String, origin: String) {
        view.onPermissionPrompt(promptId, name, origin)
    }

    fun onCancelPermissionPrompt() {
        view.onCancelPermissionPrompt()
    }

    fun permissionPromptOutcome(promptId: Int, outcome: Int) {
        if (nativeInstance != 0L)
            nativePermissionPromptOutcome(nativeInstance, promptId, outcome)
    }

    // Сохранённые разрешения сайтов: список для экрана управления и отзыв.
    fun sitePermissionsJson(): String =
        if (nativeInstance == 0L) "[]" else nativeSitePermissionsJson(nativeInstance)

    fun revokeSitePermission(entryIndex: Int) {
        if (nativeInstance != 0L)
            nativeRevokeSitePermission(nativeInstance, entryIndex)
    }

    fun resetSitePermissions() {
        if (nativeInstance != 0L)
            nativeResetSitePermissions(nativeInstance)
    }

    // Буфер обмена: движок читает системный текст и пишет в него скопированное.
    fun getClipboardText(): String? = view.readClipboardText()

    fun setClipboardText(text: String) {
        view.writeClipboardText(text)
    }

    fun pasteFromClipboard() {
        if (nativeInstance != 0L)
            nativePasteFromClipboard(nativeInstance)
    }

    // Screen Wake Lock: страница просит не гасить экран, пока идёт видео/презентация.
    fun onScreenWakeLockChanged(active: Boolean) {
        view.keepScreenOn = active
    }

    // --- выпадающий список <select> ---
    fun onSelectDropdown(requestId: Long, json: String) {
        view.onSelectDropdown(requestId, json)
    }

    fun selectDropdownClosed(requestId: Long, itemId: Int) {
        if (nativeInstance != 0L)
            nativeSelectDropdownClosed(nativeInstance, requestId, itemId)
    }

    // Kotlin выбрал файлы (или отменил выбор): отдаём имена и открытые дескрипторы движку.
    fun filePickerClosed(names: Array<String>, fds: IntArray) {
        if (nativeInstance != 0L)
            nativeFilePickerClosed(nativeInstance, names, fds)
    }

    // Functions implemented in native code
    private external fun nativeSelectAll(instance: Long)
    private external fun nativeCopySelectedText(instance: Long)
    private external fun nativeFindInPage(instance: Long, query: String)
    private external fun nativeFindInPageNext(instance: Long)
    private external fun nativeFindInPagePrevious(instance: Long)
    private external fun nativeFindInPageEnd(instance: Long)

    private external fun nativeContextMenuEvent(instance: Long, x: Float, y: Float)

    private external fun nativeExitFullscreen(instance: Long)
    private external fun nativeSetSystemFocus(instance: Long, focused: Boolean)
    private external fun nativeSetPreferredColorScheme(instance: Long, scheme: Int)

    private external fun nativeSetDesktopMode(instance: Long, enabled: Boolean)
    private external fun nativeSetZoomLevel(instance: Long, level: Double)
    private external fun nativeGetZoomLevel(instance: Long): Double

    private external fun nativeObjectInit(): Long
    private external fun nativeObjectInitForPopup(traversable: Long): Long
    private external fun nativeViewId(instance: Long): Long
    private external fun nativeObjectDispose(instance: Long)

    private external fun nativeSetFrameTarget(instance: Long, bitmap: Bitmap)
    private external fun nativeSetExternalPresentationActive(instance: Long, active: Boolean)

    private external fun nativeDrawIntoBitmap(instance: Long, bitmap: Bitmap)
    private external fun nativeSetScreenRect(instance: Long, width: Int, height: Int, availableWidth: Int, availableHeight: Int)
    private external fun nativeSetViewportGeometry(instance: Long, w: Int, h: Int)
    private external fun nativeSetDevicePixelRatio(instance: Long, ratio: Float)
    private external fun nativeSetDisplayRefreshRate(instance: Long, hz: Float)
    private external fun nativeLoadURL(instance: Long, url: String)
    private external fun nativeMouseEvent(instance: Long, eventType: Int, x: Float, y: Float, rawX: Float, rawY: Float, clickCount: Int)
    private external fun nativeWheelEvent(instance: Long, x: Float, y: Float, deltaX: Float, deltaY: Float, gesturePhase: Int)
    private external fun nativeTouchEvent(instance: Long, type: Int, x: Float, y: Float, rawX: Float, rawY: Float)
    private external fun nativeCanGoBack(instance: Long): Boolean
    private external fun nativeCanGoForward(instance: Long): Boolean
    private external fun nativeHistoryJson(instance: Long): String?
    private external fun nativeTraverseToStep(instance: Long, step: Int)
    private external fun nativeGoForward(instance: Long)
    private external fun nativeIsImeEnabled(instance: Long): Boolean
    private external fun nativeReload(instance: Long)
    private external fun nativeStopLoading(instance: Long)
    private external fun nativeSetSystemVisibility(instance: Long, visible: Boolean)
    private external fun nativeCommitText(instance: Long, text: String, replacementStart: Int, replacementLength: Int)
    private external fun nativeSetMarkedText(instance: Long, text: String)
    private external fun nativeUnmarkText(instance: Long)
    private external fun nativeDeleteBackward(instance: Long)
    private external fun nativeKeyEvent(instance: Long, keyCode: Int, codePoint: Int, modifierState: Int, pressed: Boolean)
    private external fun nativeGoBack(instance: Long)
    private external fun nativeFilePickerClosed(instance: Long, names: Array<String>, fds: IntArray)
    private external fun nativeAlertClosed(instance: Long)
    private external fun nativeConfirmClosed(instance: Long, accepted: Boolean)
    private external fun nativePromptClosed(instance: Long, text: String?)
    private external fun nativeSelectDropdownClosed(instance: Long, requestId: Long, itemId: Int)
    private external fun nativeDatePickerClosed(instance: Long, value: String?)
    private external fun nativePasteFromClipboard(instance: Long)
    private external fun nativePermissionPromptOutcome(instance: Long, promptId: Int, outcome: Int)
    private external fun nativeSitePermissionsJson(instance: Long): String
    private external fun nativeRevokeSitePermission(instance: Long, entryIndex: Int)
    private external fun nativeResetSitePermissions(instance: Long)
    private external fun nativeColorPickerUpdate(instance: Long, argb: Int, hasColor: Boolean, closed: Boolean)
    private external fun nativeEvaluateJavascript(instance: Long, script: String, requestId: Int, timeoutMs: Int)
    private external fun nativeLoadHtml(instance: Long, html: String)
    private external fun nativeSetPasswordNonce(instance: Long, nonce: String)
    private external fun nativeRequestWebAppManifest(instance: Long, force: Boolean)
    private external fun nativeWebAppManifestJson(instance: Long): String?

    companion object {
        // Права сайтов из настроек: обычная сессия целиком, без привязки к вкладке.
        // Решение: 0 — Allow, 1 — AllowOnce, 2 — Block, 3 — Ask (снять решение и эмбарго).
        const val SITE_PERMISSION_ALLOW = 0
        const val SITE_PERMISSION_ALLOW_ONCE = 1
        const val SITE_PERMISSION_BLOCK = 2
        const val SITE_PERMISSION_ASK = 3

        /** Все сохранённые решения сайтов: JSON-массив {origin, name, state}. */
        fun allSitePermissionsJson(): String = nativeAllSitePermissionsJson()

        /** Сменить одно разрешение сайта; false — движок ещё не готов или аргументы неверны. */
        fun setSitePermission(origin: String, name: String, decision: Int): Boolean =
            nativeSetSitePermission(origin, name, decision)

        /** Сбросить решения, счётчики отмен и эмбарго всех сайтов обычной сессии. */
        fun resetAllSitePermissions(): Boolean = nativeResetAllSitePermissions()

        /**
         * HUD-148: presented fps последнего секундного окна PresentStats (тег LBSwap) из процесса
         * композитора, приходит в UI по IPC. -1.0 — данных ещё не было (нативный presented
         * недоступен/композитор не презентует через swapchain); 0.0 — кадров в последнем окне нет;
         * иначе fps, совпадающий с последней строкой `LBSwap fps=` в logcat.
         */
        fun presentedFps(): Double = nativePresentedFps()

        /** HUD-148: накопленный счётчик presented-кадров (count= в LBSwap). */
        fun presentedCount(): Long = nativePresentedCount()

        private external fun nativeAllSitePermissionsJson(): String
        private external fun nativeSetSitePermission(origin: String, name: String, decision: Int): Boolean
        private external fun nativeResetAllSitePermissions(): Boolean
        private external fun nativePresentedFps(): Double
        private external fun nativePresentedCount(): Long

        /*
         * We use a static class initializer to allow the native code to cache some
         * field offsets. This native function looks up and caches interesting
         * class/field/method IDs. Throws on failure.
         */
        private external fun nativeClassInit()

        init {
            nativeClassInit()
        }
    }
};
