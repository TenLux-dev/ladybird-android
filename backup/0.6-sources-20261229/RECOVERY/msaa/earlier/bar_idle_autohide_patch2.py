#!/usr/bin/env python3
"""Fix: arm idle timer after loading finished; retry while temporarily blocked; log block reason."""
from pathlib import Path

ROOT = Path("/root/lb-sb")
A = ROOT / "UI/Android/src/main/java/tech/tenlux/ladybird/LadybirdActivity.kt"


def rep(old, new, count=1):
    s = A.read_text()
    assert s.count(old) == count, (s.count(old), old[:70])
    A.write_text(s.replace(old, new, count))
    print("patched ::", old.strip().splitlines()[0][:60])


# 1) schedule after load finishes (clears focus/keyboard right there too)
rep(
    """                    if (!loading) {
                        urlEditText.clearFocus()
                        hideSoftKeyboard()
                        wv.invalidate()
""",
    """                    if (!loading) {
                        urlEditText.clearFocus()
                        hideSoftKeyboard()
                        scheduleBottomBarIdleHide()
                        wv.invalidate()
""")

# 2) replace canAutoHide/schedule/maybeHide block with reason-based version
old_block_start = "    /** Можно ли сейчас спрятать панель по бездействию: не ввод, не трей/меню, не стартовая, не загрузка. */\n"
old_block_end = "    /** Тап по странице: вернуть панель, если она скрыта, иначе просто перезапустить отсчёт бездействия. */\n"
s = A.read_text()
i = s.index(old_block_start)
j = s.index(old_block_end)
new_block = '''    /** Почему панель сейчас нельзя спрятать по бездействию ("" — можно). */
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

'''
A.write_text(s[:i] + new_block + s[j:])
print("replaced block")
print("ALL APPLIED")
