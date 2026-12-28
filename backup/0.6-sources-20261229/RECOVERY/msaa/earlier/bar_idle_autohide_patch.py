#!/usr/bin/env python3
"""Address-bar (bottom bar) idle auto-hide: after 6 s without user interaction the bottom bar slides away
(reusing the scroll auto-hide), returns on page tap or scroll-up; never while editing URL / IME / start page /
loading / tray / menu / popups / fullscreen. Kotlin-only: WebView.kt (tap callback) + LadybirdActivity.kt."""
from pathlib import Path

ROOT = Path("/root/lb-sb")
A = ROOT / "UI/Android/src/main/java/tech/tenlux/ladybird/LadybirdActivity.kt"
W = ROOT / "UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt"


def rep(path, old, new, count=1):
    s = path.read_text()
    assert s.count(old) == count, (path.name, s.count(old), old[:70])
    path.write_text(s.replace(old, new, count))
    print("patched", path.name, "::", old.strip().splitlines()[0][:60])


# ---------- WebView.kt: tap callback ----------
rep(W,
    """    var onScrollDelta: (dy: Float) -> Unit = { }

    fun initialize(resourceDir: String) {""",
    """    var onScrollDelta: (dy: Float) -> Unit = { }
    // Короткий тап по странице (без движения): по нему возвращается автоскрытая нижняя панель.
    // Клик страницы при этом не подавляется — колбэк только уведомляет Activity.
    var onPageTapped: () -> Unit = { }

    fun initialize(resourceDir: String) {""")

rep(W,
    """                    // Короткое касание без движения — тап: touchstart уже ушёл на ACTION_DOWN,
                    // теперь завершаем контакт, клик LibWeb синтезирует сам.
                    viewImpl.touchEvent(2, event.x, event.y, event.rawX, event.rawY)
                    scheduleImeCheck()
                } else {""",
    """                    // Короткое касание без движения — тап: touchstart уже ушёл на ACTION_DOWN,
                    // теперь завершаем контакт, клик LibWeb синтезирует сам.
                    viewImpl.touchEvent(2, event.x, event.y, event.rawX, event.rawY)
                    scheduleImeCheck()
                    onPageTapped()
                } else {""")

# tap that stops a still-running fling: also counts as a tap for the chrome (reveal the hidden bar)
rep(W,
    """                        scheduleImeCheck()
                        return true
                    }
                    // Короткое касание без движения — тап: touchstart уже ушёл на ACTION_DOWN,""",
    """                        scheduleImeCheck()
                        onPageTapped()
                        return true
                    }
                    // Короткое касание без движения — тап: touchstart уже ушёл на ACTION_DOWN,""")

# ---------- LadybirdActivity.kt ----------
rep(A,
    """    private var bottomBarHidden = false
    private var bottomBarScrollAccumulator = 0f
""",
    """    private var bottomBarHidden = false
    private var bottomBarScrollAccumulator = 0f
    // Автоскрытие адресной панели по бездействию (идея владельца, 28.12.2026): если пользователь
    // не трогает экран и ничего не скроллит, панель сама уезжает через 6 с — тем же путём, что и
    // после скролла вниз. Возвращается тапом по странице или скроллом вверх. Пока идёт ввод
    // (фокус в адресной строке / клавиатура), открыт трей/меню/попап или страница грузится —
    // не прячем; на стартовой странице с поиском — тоже.
    private val bottomBarIdleHideDelayMs = 6000L
    private val bottomBarIdleHideRunnable = Runnable { maybeHideBottomBarByIdle() }
""")

rep(A,
    """        wv.onScrollDelta = { dy ->
            runOnUiThread {
                if (tab.webView === wv && !tab.discarded && tab === tabs.getOrNull(activeIndex))
                    onPageScrolledBy(dy)
            }
        }
""",
    """        wv.onScrollDelta = { dy ->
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
""")

rep(A,
    """    override fun onPause() {
        dismissExtensionPopup()
        ExtensionsBridge.setListener(null)
        isAppInForeground = false
""",
    """    override fun onPause() {
        dismissExtensionPopup()
        ExtensionsBridge.setListener(null)
        isAppInForeground = false
        cancelBottomBarIdleHide()
""")

rep(A,
    """        registerBackCallbackIfNeeded()
        // B6b: движок мог быть перепривязан к PwaActivity (тот же процесс) — возвращаем s_java_instance""",
    """        registerBackCallbackIfNeeded()
        scheduleBottomBarIdleHide()
        // B6b: движок мог быть перепривязан к PwaActivity (тот же процесс) — возвращаем s_java_instance""")

rep(A,
    """        bottomBarScrollAccumulator += dy
        if (!bottomBarHidden && bottomBarScrollAccumulator < -bottomBarToggleThreshold) {
            bottomBarScrollAccumulator = 0f
            setBottomBarHidden(true)
        } else if (bottomBarHidden && bottomBarScrollAccumulator > bottomBarToggleThreshold) {
            bottomBarScrollAccumulator = 0f
            setBottomBarHidden(false)
        }
    }
""",
    """        bottomBarScrollAccumulator += dy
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
""")

rep(A,
    """    /** Показать панель без анимации спора: например, при загрузке новой страницы или смене вкладки. */
    private fun revealBottomBar() {
        if (!bottomBarHidden)
            return
        bottomBarScrollAccumulator = 0f
        setBottomBarHidden(false)
    }
""",
    """    /** Показать панель без анимации спора: например, при загрузке новой страницы или смене вкладки. */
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

    /** Можно ли сейчас спрятать панель по бездействию: не ввод, не трей/меню, не стартовая, не загрузка. */
    private fun canAutoHideBottomBarByIdle(): Boolean {
        if (!::binding.isInitialized || !isAppInForeground || isFinishing || isDestroyed)
            return false
        if (bottomBarHidden || binding.bottomBar.visibility != View.VISIBLE || binding.bottomBar.height == 0)
            return false
        if (isBrowserFullscreen || trayExpanded || trayDragging || traySettling || trayPaletteOpen || trayPaletteAction != null)
            return false
        if (binding.urlEditText.hasFocus() || isImeVisible())
            return false
        if (extensionPopupOverlay != null || permissionPopup != null)
            return false
        val tab = tabs.getOrNull(activeIndex) ?: return false
        if (tab.discarded || tab.atStartPage || tab.webView == null || tab.isLoading)
            return false
        return true
    }

    /** Перезапускает отсчёт бездействия; если панель скрыта или прятать нельзя — не планирует. */
    private fun scheduleBottomBarIdleHide() {
        if (!::binding.isInitialized)
            return
        binding.root.removeCallbacks(bottomBarIdleHideRunnable)
        if (bottomBarHidden || !canAutoHideBottomBarByIdle())
            return
        binding.root.postDelayed(bottomBarIdleHideRunnable, bottomBarIdleHideDelayMs)
    }

    private fun maybeHideBottomBarByIdle() {
        if (!canAutoHideBottomBarByIdle())
            return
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
""")

rep(A,
    """    private fun showBottomBar() {
        // Явное действие пользователя (фокус адресной строки, смена/создание вкладки) показывает панель:
        // держим флаг скрытия в согласии с фактическим положением, иначе следующий свайп вниз не прячет её.
        bottomBarHidden = false
        bottomBarScrollAccumulator = 0f
        val bar = binding.bottomBar
        if (bar.translationY != 0f)
            bar.animate().translationY(0f).setDuration(150).start()
        syncTrayHandleVisibility()
    }
""",
    """    private fun showBottomBar() {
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
""")

print("ALL APPLIED")
