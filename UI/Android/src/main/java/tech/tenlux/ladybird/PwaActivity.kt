/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.lang.ref.WeakReference
import java.util.zip.ZipFile
import kotlin.io.path.Path
import kotlin.io.path.inputStream
import kotlin.io.path.isDirectory
import kotlin.io.path.outputStream

/**
 * B6b: standalone-окно установленного PWA (Web App Manifest → display standalone/minimal-ui/
 * fullscreen). Отдельная Activity в том же процессе, что и браузер:
 *
 *  - собственный task (taskAffinity в AndroidManifest), без адресной строки/вкладок;
 *  - фон/статус-бар из background_color/theme_color манифеста, splash-заставка с иконкой и
 *    именем приложения, пока грузится start_url;
 *  - display: standalone/fullscreen — без элементов браузера; minimal-ui — узкая верхняя
 *    панель (назад, заголовок, обновить, открыть в Limes);
 *  - навигация ограничена scope манифеста: ссылки наружу открываются в обычном Limes
 *    (LadybirdActivity), окно остаётся на последней странице внутри scope;
 *  - запускается только по записи из PinnedSitesStore (id/URL start_url из ярлыка): чужой
 *    интент с произвольным URL не откроется — это же и приватный guard: приватные вкладки
 *    никогда не устанавливаются (проверка в LadybirdActivity.onPwaInstallAction);
 *  - движок инициализируется один раз на процесс (EventLoopManager/плагины). Если браузер уже
 *    жив, initNativeCode лишь перепривязывает s_java_instance к этой Activity (и обратно при
 *    выходе — LadybirdActivity.rebindNativeToAlive), так что один профиль/куки на оба окна;
 *    если процесс холодный — PWA сама поднимает движок и при закрытии убивает процесс
 *    (повторная инициализация в живом процессе запрещена VERIFY(did_install));
 *  - GPU zero-copy: как и браузер (maybeOfferPresentSurface), отдаём Compositor'у свой
 *    SurfaceView и после маркера gpu-compositor-active.flag включаем externalPresentationActive.
 *    В CPU-режиме (gpu-compositor-off.flag / нет Vulkan) SurfaceView убирается, WebView рисует
 *    битмап сам.
 *
 * B6e (W3): service workers/офлайн в движке работают (B6d/W2), поэтому установленный PWA может
 * открываться без сети — если сайт сам сохранил страницы через service worker. Если SW не ответил
 * (или его нет), onMainFrameLoadFailed показывает офлайн-заглушку «Нет связи с сайтом» с «Повторить»
 * (сертификатные ошибки — отдельный текст, без подмены на «нет сети»). Чего в этом срезе нет
 * (осознанно, см. отчёт B6B-PWA-SHELL-240.md): window.open/target=_blank внутри окна, установка
 * WebAPK, push, собственный splash API.
 */
class PwaActivity : AppCompatActivity() {

    private lateinit var resourceDir: String
    private lateinit var userDir: String
    private val timerService = TimerExecutorService()

    private var webView: WebView? = null
    private var site: PinnedSite? = null
    private var root: FrameLayout? = null
    private var splash: View? = null
    private var errorView: View? = null
    private var errorTitleView: TextView? = null
    private var errorBodyView: TextView? = null
    private var topBar: View? = null
    private var titleView: TextView? = null
    private var presentSurface: SurfaceView? = null
    private var lastPresentW = 0
    private var lastPresentH = 0
    private var lastInScopeUrl = ""
    private var currentUrl = ""
    private var blockedOutOfScopeCount = 0
    private var firstLoadFinished = false
    private var splashHidden = false
    private var initialized = false
    private var backPressedAt = 0L
    private var pendingFilePicker: WebView? = null
    private var filePickerSingle: ActivityResultLauncher<Array<String>>? = null
    private var filePickerMultiple: ActivityResultLauncher<Array<String>>? = null
    private var errorRetry: (() -> Unit)? = null
    private var errorOpenInBrowser = true
    /** B6e: URL, который не открылся последним (для «Повторить» офлайн-заглушки). */
    private var lastFailedUrl = ""

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(ThemeHelper.wrap(LocaleHelper.wrap(newBase)))
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        handleBack()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeHelper.themeRes(this))
        super.onCreate(savedInstanceState)
        s_lastInstance = WeakReference(this)
        val resolved = resolveSite(intent)
        if (resolved == null) {
            Log.w(TAG, "PWA: запуск без известной записи в PinnedSitesStore — закрываюсь")
            finish()
            return
        }
        site = resolved
        val palette = ThemeHelper.palette(this)
        val themeColor = resolved.themeColor ?: palette.accent
        val bgColor = resolved.backgroundColor ?: palette.bg
        ThemeHelper.applySystemBars(this)
        window.statusBarColor = resolved.themeColor ?: palette.bg
        window.navigationBarColor = resolved.backgroundColor ?: palette.bg
        window.setBackgroundDrawable(ColorDrawable(bgColor))
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN,
        )
        registerBackCallback()
        registerFilePickers()
        // Холодный старт: маркер GPU-композитора мог остаться от прошлого запуска. Браузер
        // удаляет его в своём onCreate до старта сервисов — делаем то же, если браузер не жив.
        if (!LadybirdActivity.hasAliveInstance()) {
            runCatching { File(getExternalFilesDir(null), "gpu-compositor-active.flag").delete() }
        }
        ensureEngine()
        buildUi(resolved, themeColor, bgColor)
        updateTaskDescription(resolved, themeColor)
        Log.i(
            TAG,
            "PWA start id=${resolved.id} kind=${resolved.kind} name='${resolved.name}' url=${resolved.url} " +
                "scope='${resolved.scope}' display=${resolved.display} theme=${resolved.themeColor} bg=${resolved.backgroundColor} " +
                "browserAlive=${LadybirdActivity.hasAliveInstance()}",
        )
        loadSite(resolved)
    }

    // ------------------------------------------------------------------
    // Движок (общий на процесс)
    // ------------------------------------------------------------------

    /**
     * Готовит ресурсы/корни сертификатов и поднимает (или перепривязывает) нативный движок.
     * Код повторяет существенную часть LadybirdActivity.onCreate: assets, cacert, мосты,
     * initNativeCode. При уже инициализированном процессе initNativeCode только перевязывает
     * s_java_instance на эту Activity (и перечитывает jmethodID под её класс).
     */
    private fun ensureEngine() {
        val startedAt = SystemClock.elapsedRealtime()
        resourceDir = TransferAssets.transferAssets(this)
        val testFile = File("$resourceDir/res/icons/48x48/app-browser.png")
        if (!testFile.exists()) {
            try {
                ZipFile("$resourceDir/ladybird-assets.zip").use { zip ->
                    zip.entries().asSequence().forEach { entry ->
                        val fileName = entry.name
                        val file = File("$resourceDir/$fileName")
                        if (!entry.isDirectory) {
                            val parentFolder = File(file.parent!!)
                            if (!parentFolder.exists()) parentFolder.mkdirs()
                            zip.getInputStream(entry).use { input ->
                                file.outputStream().use { output -> input.copyTo(output) }
                            }
                        }
                    }
                }
            } catch (error: Throwable) {
                Log.w(TAG, "assets extract failed: ${error.message}")
            }
        }
        val certMain = File("$resourceDir/cacert.pem")
        val certIsFresh = certMain.exists() && certMain.length() > 100_000 &&
            certMain.readText().contains("GlobalSign Root R46")
        if (!certIsFresh) {
            certMain.outputStream().use { output ->
                try {
                    File("$resourceDir/res/certs/cacert.pem").inputStream().use { input -> input.copyTo(output) }
                } catch (error: Exception) {
                    Log.w(TAG, "Mozilla CA bundle: $error")
                }
                try {
                    java.nio.file.Files.walk(Path("/system/etc/security/cacerts")).forEach { certPath ->
                        if (!certPath.isDirectory()) certPath.inputStream().use { input -> input.copyTo(output) }
                    }
                } catch (error: Exception) {
                    Log.w(TAG, "system CA bundle: $error")
                }
            }
        }
        // Мосты до initNativeCode (геолокация/уведомления/микрофон/камера/медиасессия).
        runCatching { LocationBridge.attach(applicationContext) }
        runCatching { NotificationBridge.attach(applicationContext) }
        runCatching { MicrophoneBridge.attach(this) }
        runCatching { CameraBridge.attach(this) }
        runCatching { MediaSessionBridge.attach(applicationContext) }
        userDir = applicationContext.getExternalFilesDir(null)!!.absolutePath
        initNativeCode(resourceDir, "LadybirdPwa", timerService, userDir)
        HelperServiceLauncher.onServiceDied = { name, bindToken ->
            runOnUiThread {
                runCatching { nativeNotifyHelperExited(name, bindToken) }
                Log.i(TAG, "helper died: $name (PWA)")
            }
        }
        initialized = true
        Log.i(TAG, "PWA engine ready in ${SystemClock.elapsedRealtime() - startedAt} ms")
    }

    /**
     * Полный перезапуск процесса PWA (после смерти WebContent): новая задача/окно и killProcess —
     * тем же приёмом, что restartCurrentProcess у браузера.
     */
    private fun restartPwa() {
        val current = site ?: return
        val intent = PwaInstaller.launchIntent(this, current).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        Log.i(TAG, "PWA restart: id=${current.id} url=${current.url}")
        startActivity(intent)
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    // ------------------------------------------------------------------
    // UI
    // ------------------------------------------------------------------

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun isDarkColor(color: Int): Boolean {
        val r = Color.red(color) / 255.0
        val g = Color.green(color) / 255.0
        val b = Color.blue(color) / 255.0
        return 0.299 * r + 0.587 * g + 0.114 * b < 0.55
    }

    private fun loadIconBitmap(site: PinnedSite): Bitmap? {
        if (site.iconPath.isEmpty()) return null
        return try {
            val file = File(site.iconPath)
            if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun buildUi(site: PinnedSite, themeColor: Int, bgColor: Int) {
        val container = FrameLayout(this).apply { setBackgroundColor(bgColor) }
        root = container
        // 1) Контент: [панель minimal-ui] + область страницы (SurfaceView для GPU + WebView).
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val minimal = site.display == "minimal-ui"
        if (minimal) {
            val bar = buildMinimalBar(site, themeColor)
            topBar = bar
            column.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        }
        // SurfaceView и WebView должны совпадать по рамке: zero-copy swapchain презентует кадр
        // страницы от начала SurfaceView. В minimal-ui SurfaceView живёт в области под панелью,
        // а не на весь экран — иначе страница уезжает под панель, а снизу остаётся чёрная полоса
        // (найдено на Moto 21.12: до фикса h1 был скрыт под панелью, низ ~116px чёрный).
        val contentHost = FrameLayout(this)
        column.addView(contentHost, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setupPresentSurface(contentHost)
        val wv = LayoutInflater.from(this).inflate(R.layout.tab_webview, contentHost, false) as WebView
        webView = wv
        contentHost.addView(wv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        container.addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // 3) Splash-заставка из background_color + иконки приложения (пока грузится start_url).
        val splashView = buildSplash(site, bgColor)
        splash = splashView
        container.addView(splashView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // 4) Экран ошибки загрузки/падения процесса (по умолчанию скрыт).
        val err = buildErrorOverlay(bgColor)
        errorView = err
        container.addView(err, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        err.visibility = View.GONE
        setContentView(container)
        wireWebView(wv, site)
        wv.initialize(resourceDir)
        wv.applyColorScheme()
        wv.applyDesktopMode()
        wv.setSystemVisibility(true)
        wv.setSystemFocus(true)
    }

    private fun buildSplash(site: PinnedSite, bgColor: Int): View {
        val darkBg = isDarkColor(bgColor)
        val textColor = if (darkBg) Color.WHITE else 0xFF10131A.toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(bgColor)
            setPadding(dp(32), dp(32), dp(32), dp(32))
            isClickable = true
            contentDescription = getString(R.string.pwa_splash_loading)
        }
        val icon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            val bmp = loadIconBitmap(site)
            if (bmp != null) setImageBitmap(bmp) else setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96))
        }
        box.addView(icon)
        box.addView(TextView(this).apply {
            text = site.name.ifEmpty { getString(R.string.app_name) }
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(6))
            maxLines = 2
        })
        box.addView(TextView(this).apply {
            text = PwaUrls.hostOf(site.url)
            setTextColor((textColor and 0x00FFFFFF) or 0x99000000.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            maxLines = 1
        })
        return box
    }

    private fun buildMinimalBar(site: PinnedSite, themeColor: Int): View {
        val dark = isDarkColor(themeColor)
        val fg = if (dark) Color.WHITE else 0xFF10131A.toInt()
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(themeColor)
            setPadding(dp(2), 0, dp(2), 0)
            elevation = dp(3).toFloat()
        }
        fun iconButton(res: Int, desc: String, onClick: () -> Unit): ImageButton = ImageButton(this).apply {
            setImageResource(res)
            setColorFilter(fg)
            background = null
            contentDescription = desc
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        }
        bar.addView(iconButton(R.drawable.ic_arrow_back, getString(R.string.pwa_back)) { handleBack() })
        val title = TextView(this).apply {
            text = site.name.ifEmpty { PwaUrls.hostOf(site.url) }
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(6), 0, dp(6), 0)
        }
        titleView = title
        bar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(iconButton(R.drawable.ic_reload, getString(R.string.action_reload)) { webView?.reload() })
        bar.addView(iconButton(R.drawable.ic_globe, getString(R.string.pwa_open_in_browser)) {
            openInBrowser(currentUrl.ifEmpty { site.url })
        })
        return bar
    }

    private fun buildErrorOverlay(bgColor: Int): View {
        val darkBg = isDarkColor(bgColor)
        val textColor = if (darkBg) Color.WHITE else 0xFF10131A.toInt()
        val palette = ThemeHelper.palette(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(bgColor)
            setPadding(dp(32), dp(32), dp(32), dp(32))
            isClickable = true
            visibility = View.GONE
        }
        // B6e: иконка «нет связи» над заголовком — как у офлайн-заглушки обычных вкладок.
        box.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_offline)
            setColorFilter(palette.accent)
            contentDescription = getString(R.string.offline_title)
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply { bottomMargin = dp(16) }
        })
        errorTitleView = TextView(this).apply {
            text = getString(R.string.pwa_error_title)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }
        errorBodyView = TextView(this).apply {
            setTextColor((textColor and 0x00FFFFFF) or 0xAA000000.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
        }
        val accent = palette.accent
        val retry = TextView(this).apply {
            text = getString(R.string.pwa_retry)
            setTextColor(accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { errorRetry?.invoke() }
        }
        val open = TextView(this).apply {
            text = getString(R.string.pwa_open_in_browser)
            setTextColor(accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { openInBrowser(currentUrl.ifEmpty { site?.url.orEmpty() }) }
        }
        box.addView(errorTitleView)
        box.addView(errorBodyView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        box.addView(retry)
        box.addView(open)
        return box
    }

    private fun showError(title: String, message: String, retry: () -> Unit) {
        errorTitleView?.text = title
        errorBodyView?.text = message
        errorRetry = retry
        errorView?.visibility = View.VISIBLE
        errorView?.bringToFront()
        hideSplash()
    }

    private fun hideError() {
        errorView?.visibility = View.GONE
    }

    private fun hideSplash() {
        if (splashHidden) return
        splashHidden = true
        val view = splash ?: return
        view.animate().alpha(0f).setDuration(220).withEndAction {
            if (splash === view) view.visibility = View.GONE
        }.start()
    }

    private fun showSplashAgain(site: PinnedSite, bgColor: Int) {
        splashHidden = false
        splash?.animate()?.cancel()
        splash?.alpha = 1f
        splash?.visibility = View.VISIBLE
        if (titleView != null) titleView?.text = site.name
    }

    private fun updateTaskDescription(site: PinnedSite, themeColor: Int) {
        try {
            @Suppress("DEPRECATION")
            setTaskDescription(
                android.app.ActivityManager.TaskDescription(
                    site.name.ifEmpty { getString(R.string.app_name) },
                    loadIconBitmap(site),
                    themeColor,
                ),
            )
        } catch (error: Throwable) {
            Log.w(TAG, "task description failed: ${error.message}")
        }
    }

    // ------------------------------------------------------------------
    // WebView: слушатели и навигация
    // ------------------------------------------------------------------

    private fun wireWebView(wv: WebView, site: PinnedSite) {
        wv.onLoadStart = { url, _ ->
            runOnUiThread {
                if (webView !== wv || url.isEmpty()) return@runOnUiThread
                if (url.startsWith("about:")) return@runOnUiThread
                val s = site
                if (PwaUrls.isHttp(url) && !PwaUrls.isInScope(url, s.scope, s.url)) {
                    // Выход за scope: открываем в обычном Limes, окно возвращаем на последнюю
                    // страницу внутри scope. Если сам start_url уводит наружу — не петлим, выходим.
                    blockedOutOfScopeCount += 1
                    Log.i(TAG, "PWA scope guard: $url вне scope '${s.scope}' (попытка $blockedOutOfScopeCount) — открываю в Limes")
                    openInBrowser(url)
                    if (blockedOutOfScopeCount > 2 || currentUrl.isEmpty()) {
                        Log.i(TAG, "PWA scope guard: уходим в Limes, окно закрываем")
                        finish()
                        return@runOnUiThread
                    }
                    wv.postDelayed({
                        if (webView !== wv || isFinishing || isDestroyed) return@postDelayed
                        val back = lastInScopeUrl.ifEmpty { s.url }
                        if (wv.canGoBack()) wv.goBack() else wv.loadURL(back)
                    }, 150)
                    return@runOnUiThread
                }
                blockedOutOfScopeCount = 0
                currentUrl = url
                if (PwaUrls.isHttp(url)) lastInScopeUrl = url
            }
        }
        wv.onMainFrameLoadFinished = { loadedUrl ->
            runOnUiThread {
                if (webView !== wv) return@runOnUiThread
                firstLoadFinished = true
                hideError()
                hideSplash()
                Log.i(TAG, "PWA main frame finished: ${loadedUrl.take(160)}")
            }
        }
        wv.onMainFrameLoadFailed = { failedUrl ->
            runOnUiThread {
                if (webView !== wv || isFinishing || isDestroyed) return@runOnUiThread
                Log.i(TAG, "PWA main frame failed: ${failedUrl.take(160)}")
                val target = failedUrl.ifEmpty { site.url }
                lastFailedUrl = target
                // B6e (W3): SW не отдал страницу (или его нет) — движок показал свою error page.
                // Читаем её класс: network-error → офлайн-заглушка; certificate-error → честный
                // текст про сертификат (не выдаём TLS-ошибку за «нет сети»); не прочиталось —
                // тоже офлайн-заглушка (onMainFrameLoadFailed приходит только при сбоях навигации).
                wv.evaluateJavascript(OfflineSupport.ERROR_PAGE_PROBE_JS, 900L) { probe ->
                    runOnUiThread {
                        if (webView !== wv || isFinishing || isDestroyed) return@runOnUiThread
                        val kind = if (probe.ok) OfflineSupport.classifyErrorPage(probe.value) else OfflineSupport.FailureKind.UNKNOWN
                        val targetLabel = OfflineSupport.targetLabel(target)
                        Log.i(TAG, "PWA load failure: kind=$kind probe_ok=${probe.ok} probe='${probe.value.take(220)}' url='${target.take(120)}'")
                        if (kind == OfflineSupport.FailureKind.CERTIFICATE) {
                            showError(
                                getString(R.string.pwa_error_title),
                                getString(R.string.pwa_error_cert_body, targetLabel),
                            ) { hideError(); wv.loadURL(target) }
                        } else {
                            showError(
                                getString(R.string.offline_title),
                                getString(R.string.offline_body, targetLabel),
                            ) { hideError(); wv.loadURL(target) }
                        }
                    }
                }
            }
        }
        wv.onLoadingStateChanged = { loading ->
            runOnUiThread {
                if (webView !== wv || loading) return@runOnUiThread
                // Загрузка завершилась (в т.ч. error page движка) — заставку убираем, чтобы был виден результат.
                hideSplash()
            }
        }
        wv.onNavigationStateChanged = { _, _ -> }
        wv.onTitleChanged = { title ->
            runOnUiThread {
                if (webView !== wv) return@runOnUiThread
                if (title.isNotEmpty()) titleView?.text = title
            }
        }
        wv.onFaviconChanged = { _ -> }
        wv.onWebAppManifestChanged = { json ->
            // Окно уже оформлено по сохранённому манифесту; обновления на лету только логируем.
            if (webView === wv) Log.i(TAG, "PWA manifest update: ${json.take(200)}")
        }
        wv.onClosed = {
            Log.i(TAG, "PWA page onClosed")
            runOnUiThread { if (webView === wv && !isFinishing) finish() }
        }
        wv.onProcessDied = {
            runOnUiThread {
                if (webView !== wv || isFinishing || isDestroyed) return@runOnUiThread
                Log.w(TAG, "PWA page process died")
                showError(getString(R.string.pwa_crashed_title), getString(R.string.pwa_crashed_body)) { restartPwa() }
            }
        }
        wv.onNewWebViewRequested = { activate, _ ->
            // window.open/target=_blank: отдельного окна у PWA нет. Возвращаем "" — движок
            // не получит view для нового окна (ограничение среза, описано в отчёте).
            Log.i(TAG, "PWA new-window request (activate=$activate) — не поддерживается в standalone-окне")
            ""
        }
        wv.onFilePickerRequested = { _, allowMultiple ->
            if (webView === wv) {
                pendingFilePicker = wv
                try {
                    val launcher = if (allowMultiple) filePickerMultiple else filePickerSingle
                    launcher?.launch(arrayOf("*/*"))
                } catch (error: Throwable) {
                    Log.w(TAG, "file picker failed: ${error.message}")
                    pendingFilePicker = null
                }
            }
        }
        // JS-диалоги: те же Lucent-шторки, что у браузера (иначе prompt/alert подвешивали бы страницу).
        wv.onAlertDialog = { message ->
            if (webView === wv) runOnUiThread {
                LucentDialogs.sheet(
                    this,
                    null,
                    listOf(
                        LucentDialogs.Item(title = message, iconRes = R.drawable.ic_info),
                        LucentDialogs.Item(title = getString(android.R.string.ok), iconRes = R.drawable.ic_check, accent = true),
                    ),
                    onDismiss = { wv.alertClosed() },
                ) { wv.alertClosed() }
            }
        }
        wv.onConfirmDialog = { message ->
            if (webView === wv) runOnUiThread {
                LucentDialogs.sheet(
                    this,
                    null,
                    listOf(
                        LucentDialogs.Item(title = message, iconRes = R.drawable.ic_info),
                        LucentDialogs.Item(title = getString(android.R.string.ok), iconRes = R.drawable.ic_check, accent = true),
                        LucentDialogs.Item(title = getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
                    ),
                    onDismiss = { wv.confirmClosed(false) },
                ) { index -> wv.confirmClosed(index == 1) }
            }
        }
        wv.onPromptDialog = { message, defaultText ->
            if (webView === wv) runOnUiThread {
                LucentDialogs.prompt(this, null, message, defaultText) { result -> wv.promptClosed(result) }
            }
        }
        wv.onAcceptDialog = { if (webView === wv) runOnUiThread { LucentDialogs.dismissCurrent() } }
        wv.onDismissDialog = { if (webView === wv) runOnUiThread { LucentDialogs.dismissCurrent() } }
        wv.onEdgeSwipeBack = {
            if (webView === wv) runOnUiThread { handleBack() }
        }
    }

    private fun loadSite(site: PinnedSite) {
        val wv = webView ?: return
        lastInScopeUrl = ""
        currentUrl = ""
        lastFailedUrl = ""
        blockedOutOfScopeCount = 0
        firstLoadFinished = false
        hideError()
        Log.i(TAG, "PWA load: ${site.url}")
        wv.loadURL(site.url)
    }

    private fun openInBrowser(url: String) {
        if (url.isEmpty()) return
        try {
            val intent = Intent(this, LadybirdActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(url)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            Log.i(TAG, "PWA → Limes: $url")
        } catch (error: Throwable) {
            Log.w(TAG, "PWA → Limes failed: ${error.message}")
        }
    }

    // ------------------------------------------------------------------
    // Назад / жизненный цикл
    // ------------------------------------------------------------------

    private fun registerBackCallback() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                ) { handleBack() }
            } catch (_: Throwable) {
            }
        }
    }

    private fun handleBack() {
        if (LucentDialogs.isShowing()) {
            LucentDialogs.dismissCurrent()
            return
        }
        if (errorView?.visibility == View.VISIBLE) {
            finish()
            return
        }
        val wv = webView
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - backPressedAt < DOUBLE_BACK_WINDOW_MS) {
            finish()
            return
        }
        backPressedAt = now
        Toast.makeText(this, getString(R.string.press_back_again_to_exit), Toast.LENGTH_SHORT).show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val resolved = resolveSite(intent) ?: return
        val old = site
        site = resolved
        val wv = webView ?: return
        val palette = ThemeHelper.palette(this)
        val themeColor = resolved.themeColor ?: palette.accent
        val bgColor = resolved.backgroundColor ?: palette.bg
        window.statusBarColor = resolved.themeColor ?: palette.bg
        window.navigationBarColor = resolved.backgroundColor ?: palette.bg
        root?.setBackgroundColor(bgColor)
        updateTaskDescription(resolved, themeColor)
        if (titleView != null) titleView?.text = resolved.name
        if (old?.id != resolved.id) {
            Log.i(TAG, "PWA onNewIntent: id=${resolved.id} url=${resolved.url}")
            // Новый app в том же task: пересоздаём окно целиком (инфраструктура движка остаётся).
            recreate()
            return
        }
        if (intent.dataString != old?.url) {
            loadSite(resolved)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!initialized) return
        // s_java_instance → эта Activity: колбэки движка (openExternalUrl, downloadPathFor, …)
        // должны идти в окно на переднем плане. Повторный initNativeCode безопасен: при
        // s_initialized он только перевязывает global ref и перечитывает jmethodID.
        runCatching { initNativeCode(resourceDir, "LadybirdPwa", timerService, userDir) }
        webView?.let { wv ->
            wv.setSystemVisibility(true)
            wv.setSystemFocus(true)
            wv.postDelayed({ if (!isFinishing && !isDestroyed) wv.forceRepaint() }, 150)
        }
        // Возврат из фона: SurfaceView пересоздаёт Surface → surfaceCreated → present_surface.
        // Подстрахуемся и повторим отправку, если surface уже валиден (гонка с clear_present_surface
        // от SurfaceView браузера, который уходит в фон одновременно с нашим onCreate).
        val surface = presentSurface?.holder?.surface
        if (surface != null && surface.isValid) {
            root?.postDelayed({
                if (!isFinishing && !isDestroyed && surface.isValid) sendPresentSurface(surface)
            }, 500)
        }
    }

    override fun onPause() {
        if (initialized) {
            runCatching { webView?.setSystemVisibility(false) }
        }
        super.onPause()
    }

    override fun onDestroy() {
        val finishing = isFinishing
        LucentDialogs.dismissCurrent()
        val wv = webView
        webView = null
        if (wv != null) {
            runCatching { wv.onClosed = { } }
            runCatching { wv.onProcessDied = { } }
            runCatching { wv.clearFocus() }
            runCatching { wv.setSystemVisibility(false) }
            runCatching { wv.dispose() }
        }
        runCatching { clearPresentSurface() }
        presentSurface = null
        runCatching { disposeNativeCode() }
        super.onDestroy()
        if (finishing) {
            // Если браузер жив в этом же процессе — возвращаем движок ему и процесс не трогаем.
            // Если PWA была единственным окном — закрываем процесс: повторная инициализация
            // нативного движка в живом процессе упирается в VERIFY(did_install).
            val handedBack = LadybirdActivity.rebindNativeToAlive()
            if (!handedBack) {
                Log.i(TAG, "PWA closed (browser not alive) — kill process")
                android.os.Process.killProcess(android.os.Process.myPid())
            } else {
                Log.i(TAG, "PWA closed, engine handed back to browser")
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (initialized) runCatching { webView?.setSystemFocus(hasFocus) }
    }

    // ------------------------------------------------------------------
    // Запуск только по известной записи (private/чужой URL guard)
    // ------------------------------------------------------------------

    private fun resolveSite(intent: Intent?): PinnedSite? {
        if (intent == null) return null
        val store = PinnedSitesStore(this)
        val id = intent.getStringExtra(PwaInstaller.EXTRA_PWA_ID)
        if (!id.isNullOrEmpty()) {
            val found = store.findById(id)
            if (found != null && found.isPwa && PwaUrls.isHttp(found.url)) return found
        }
        // Запасной путь: ярлык без id — только точное совпадение с start_url установленного PWA.
        val data = intent.dataString ?: intent.getStringExtra(PwaInstaller.EXTRA_PWA_URL)
        if (!data.isNullOrEmpty()) {
            val found = store.all().firstOrNull { it.isPwa && PwaUrls.withoutFragment(it.url) == PwaUrls.withoutFragment(data) }
            if (found != null && PwaUrls.isHttp(found.url)) return found
        }
        return null
    }

    // ------------------------------------------------------------------
    // Файловый пикер (input type=file)
    // ------------------------------------------------------------------

    private fun registerFilePickers() {
        filePickerSingle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            finishFilePicker(if (uri != null) listOf(uri) else emptyList())
        }
        filePickerMultiple = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            finishFilePicker(uris)
        }
    }

    private fun finishFilePicker(uris: List<Uri>) {
        val target = pendingFilePicker
        pendingFilePicker = null
        if (target == null) return
        val names = ArrayList<String>()
        val fds = ArrayList<Int>()
        for (uri in uris) {
            val name = uri.lastPathSegment ?: "file"
            val descriptor = try {
                contentResolver.openFileDescriptor(uri, "r")
            } catch (error: Exception) {
                Log.w(TAG, "file picker: не открыть $uri: $error")
                null
            } ?: continue
            names.add(name)
            fds.add(descriptor.detachFd())
        }
        target.filePickerClosed(names.toTypedArray(), fds.toIntArray())
    }

    // ------------------------------------------------------------------
    // Callback-и движка (s_java_instance): те же имена/сигнатуры, что у LadybirdActivity,
    // иначе JNI GetMethodID не найдёт метод при перепривязке.
    // ------------------------------------------------------------------

    fun openExternalUrl(url: String): Boolean {
        return try {
            val intent = if (url.startsWith("intent:", ignoreCase = true)) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (error: Exception) {
            Log.w(TAG, "внешняя ссылка не открылась: $url (${error.message})")
            false
        }
    }

    /** Куда сохранять загрузки из PWA: тот же каталог, что у браузера (files/Downloads). */
    fun downloadPathFor(suggestedName: String): String {
        val dir = File(getExternalFilesDir(null), "Downloads")
        if (!dir.exists()) dir.mkdirs()
        val safe = suggestedName.replace('/', '_').replace('\\', '_').trim().ifEmpty { "download.bin" }
        var candidate = File(dir, safe)
        if (candidate.exists()) {
            val dot = safe.lastIndexOf('.')
            val base = if (dot > 0) safe.substring(0, dot) else safe
            val ext = if (dot > 0) safe.substring(dot) else ""
            var index = 1
            while (candidate.exists() && index < 1000) {
                candidate = File(dir, "$base-$index$ext")
                index += 1
            }
        }
        Log.i(TAG, "PWA download path: $suggestedName -> ${candidate.absolutePath}")
        return candidate.absolutePath
    }

    fun onDownloadStarted(name: String) {
        Log.i(TAG, "PWA download started: $name")
    }

    fun onDownloadFinished(name: String, path: String) {
        Log.i(TAG, "PWA download finished: $name -> $path")
        Toast.makeText(this, getString(R.string.pwa_download_saved, name), Toast.LENGTH_LONG).show()
    }

    fun onDownloadStateChanged(json: String) {
        // Прогресс загрузок в standalone-окне не показываем; файл появится в files/Downloads.
    }

    fun onDownloadRemoved(id: Long) {
    }

    // PiP в standalone-окне не используется; методы обязательны для initNativeCode (опциональные — тоже).
    fun enterPictureInPictureModeForEngine(width: Int, height: Int) {
    }

    fun exitPictureInPictureModeForEngine() {
    }

    fun updatePictureInPictureParamsForEngine(width: Int, height: Int) {
    }

    private fun scheduleEventLoop() {
        mainExecutor.execute {
            execMainEventLoop()
        }
    }

    // ------------------------------------------------------------------
    // GPU zero-copy презентация (порт maybeOfferPresentSurface из LadybirdActivity)
    // ------------------------------------------------------------------

    private fun currentDisplayRefreshRate(): Float {
        val dm = getSystemService(android.content.Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
        val rate = dm?.getDisplay(0)?.getMode()?.refreshRate ?: 0f
        return if (rate > 0f) rate else 60f
    }

    private fun setupPresentSurface(container: FrameLayout) {
        val dir = getExternalFilesDir(null)
        val offFlag = File(dir, "swapchain-present-off.flag")
        val onFlag = File(dir, "gpu-compositor-on.flag")
        if (offFlag.exists() && !onFlag.exists()) {
            Log.i(TAG, "SWAPCHAIN(PWA): zero-copy выключен флагом")
            return
        }
        val gpuOffFlag = File(dir, "gpu-compositor-off.flag")
        if (gpuOffFlag.exists() && !onFlag.exists()) {
            Log.i(TAG, "SWAPCHAIN(PWA): GPU-композитор выключен флагом, CPU-отрисовка")
            return
        }
        if (File(dir, "gpu-compositor-failed.flag").exists()) {
            Log.w(TAG, "SWAPCHAIN(PWA): GPU-путь отключён после потери контекста, CPU-отрисовка")
            return
        }
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)) {
            Log.i(TAG, "SWAPCHAIN(PWA): Vulkan недоступен, CPU-отрисовка")
            return
        }
        val surfaceView = SurfaceView(this)
        presentSurface = surfaceView
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                sendPresentSurface(holder.surface)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (width <= 0 || height <= 0) return
                if (width == lastPresentW && height == lastPresentH) return
                lastPresentW = width
                lastPresentH = height
                sendPresentSurface(holder.surface)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                clearPresentSurface()
            }
        })
        container.addView(
            surfaceView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
        // Как и браузер: включаем zero-copy только если композитор реально поднял GPU-бэкенд
        // (маркер gpu-compositor-active.flag). Иначе убираем SurfaceView — WebView рисует сам.
        container.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            val marker = File(getExternalFilesDir(null), "gpu-compositor-active.flag")
            if (marker.exists()) {
                webView?.externalPresentationActive = true
                Log.i(TAG, "SWAPCHAIN(PWA): GPU-композитор активен — zero-copy презентация включена")
            } else {
                Log.w(TAG, "SWAPCHAIN(PWA): GPU-композитор не поднялся — CPU-отрисовка")
                runCatching { (surfaceView.parent as? ViewGroup)?.removeView(surfaceView) }
                if (presentSurface === surfaceView) presentSurface = null
            }
        }, GPU_MARKER_DELAY_MS)
    }

    private fun sendPresentSurface(surface: Surface) {
        try {
            val intent = Intent(this, CompositorService::class.java)
            intent.putExtra("present_surface", surface)
            intent.putExtra("present_surface_frame_rate", currentDisplayRefreshRate())
            startService(intent)
            Log.i(TAG, "SWAPCHAIN(PWA): Surface отправлен композитору (${surface.toString().take(40)})")
        } catch (error: Throwable) {
            Log.w(TAG, "SWAPCHAIN(PWA): не удалось отдать Surface: $error")
        }
    }

    private fun clearPresentSurface() {
        try {
            val intent = Intent(this, CompositorService::class.java)
            intent.action = "clear_present_surface"
            startService(intent)
            Log.i(TAG, "SWAPCHAIN(PWA): презентация остановлена")
        } catch (error: Throwable) {
            Log.w(TAG, "SWAPCHAIN(PWA): clear failed: $error")
        }
    }

    // ------------------------------------------------------------------
    // JNI (тонкие обёртки в LadybirdActivity.cpp → общий нативный init/loop)
    // ------------------------------------------------------------------

    private external fun initNativeCode(
        resourceDir: String, tag: String, timerService: TimerExecutorService, userDir: String,
    )

    private external fun nativeNotifyHelperExited(name: String, bindToken: Long)
    external fun nativeRebindHelper(serviceName: String)
    private external fun execMainEventLoop()
    private external fun disposeNativeCode()

    companion object {
        private const val TAG = "LadybirdPwa"
        private const val DOUBLE_BACK_WINDOW_MS = 2000L
        private const val GPU_MARKER_DELAY_MS = 1200L

        @Volatile
        private var s_lastInstance: WeakReference<PwaActivity>? = null

        /** Жив ли экземпляр PWA в этом процессе (нужно LadybirdActivity, чтобы не убить процесс). */
        fun hasAliveInstance(): Boolean {
            val activity = s_lastInstance?.get() ?: return false
            return !activity.isFinishing && !activity.isDestroyed
        }

        /**
         * Перепривязать движок к живому PWA-окну (если оно есть). Вызывается из
         * LadybirdActivity.onDestroy, когда браузер закрывается, а PWA ещё работает.
         */
        fun rebindNativeToAlive(): Boolean {
            val activity = s_lastInstance?.get() ?: return false
            if (activity.isFinishing || activity.isDestroyed || !activity::resourceDir.isInitialized || !activity.initialized)
                return false
            return try {
                activity.initNativeCode(activity.resourceDir, "LadybirdPwa", activity.timerService, activity.userDir)
                true
            } catch (error: Throwable) {
                Log.w(TAG, "rebindNativeToAlive failed: ${error.message}")
                false
            }
        }
    }
}
