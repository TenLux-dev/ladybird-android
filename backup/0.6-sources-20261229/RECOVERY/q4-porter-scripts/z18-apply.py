import sys
R = "/root/lb020-gpu/"
D = R + "UI/Android/src/main/java/tech/tenlux/ladybird/"
C = R + "UI/Android/src/main/cpp/"

def rep(path, old, new, tag, count=1):
    t = open(path, encoding="utf-8").read()
    n = t.count(old)
    if n != count:
        print("MISMATCH", tag, n, "expected", count); sys.exit(1)
    open(path, "w", encoding="utf-8").write(t.replace(old, new, count))
    print("patched", tag)

# ---------------- SiteZoomStore.kt (new) ----------------
store = '''/*
 * Per-site zoom (0.5.3, NIGHT-2): SharedPreferences map host -> percent (50..300, меню — шаг 10%).
 * Ключ сайта — только host в нижнем регистре: без схемы и порта, субдомены раздельно
 * (www.example.com != example.com; http и https одного хоста делят запись).
 * 100% — значение по умолчанию: запись для хоста удаляется (как и «Сбросить масштаб (100%)»).
 * Движок сам применяет масштаб хоста при активации документа (zoom_per_host в Settings.json,
 * ViewImplementation::apply_zoom_for_current_host); этот map — Android-зеркало для процента в
 * меню сразу после навигации, сброса и очистки. Обе записи меняются вместе при zoom in/out,
 * pinch и reset.
 */

package tech.tenlux.ladybird

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.util.Locale

class SiteZoomStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(host: String): Int? {
        val value = load()[host] ?: return null
        return value.coerceIn(MIN_PERCENT, MAX_PERCENT)
    }

    /** Сохранить масштаб хоста; 100% = значение по умолчанию — запись удаляется. */
    fun put(host: String, percent: Int) {
        if (host.isEmpty()) return
        val clamped = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
        val map = load()
        if (clamped == DEFAULT_PERCENT) {
            if (map.remove(host) == null) return
        } else {
            if (map[host] == clamped) return
            map[host] = clamped
        }
        save(map)
    }

    fun remove(host: String) {
        val map = load()
        if (map.remove(host) != null) save(map)
    }

    /** Полная очистка карты (например, «Очистить данные» / сброс настроек). */
    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    fun all(): Map<String, Int> = load()

    private fun load(): MutableMap<String, Int> {
        val raw = prefs.getString(KEY, "{}") ?: "{}"
        val result = LinkedHashMap<String, Int>()
        try {
            val obj = JSONObject(raw)
            for (key in obj.keys()) {
                val value = obj.optInt(key, -1)
                if (key.isNotEmpty() && value in MIN_PERCENT..MAX_PERCENT) result[key] = value
            }
        } catch (_: Exception) {
            // Битый JSON — начинаем с пустой карты.
        }
        return result
    }

    private fun save(map: Map<String, Int>) {
        val obj = JSONObject()
        for ((host, percent) in map) obj.put(host, percent)
        prefs.edit().putString(KEY, obj.toString()).apply()
    }

    companion object {
        const val MIN_PERCENT = 50
        const val MAX_PERCENT = 300
        const val DEFAULT_PERCENT = 100
        private const val PREFS = "site_zoom"
        private const val KEY = "hosts"

        /**
         * Ключ сайта для per-site zoom: только host в нижнем регистре, без схемы и порта;
         * субдомены раздельно. Для не-http(s) URL (about:, data:, srcdoc) — null (без записи).
         */
        fun hostKey(url: String?): String? {
            if (url.isNullOrEmpty()) return null
            return try {
                val uri = Uri.parse(url)
                val scheme = uri.scheme?.lowercase(Locale.ROOT)
                if (scheme != "http" && scheme != "https") return null
                uri.host?.lowercase(Locale.ROOT)?.trimEnd('.')?.takeIf { it.isNotEmpty() }
            } catch (_: Exception) {
                null
            }
        }
    }
}
'''
open(D + "SiteZoomStore.kt", "w", encoding="utf-8").write(store)
print("wrote SiteZoomStore.kt")

# ---------------- WebView.kt ----------------
W = D + "WebView.kt"
rep(W, '''    fun loadURL(url: String) {
        ptrScrollEstimatePx = 0f
        onPageLoadStartedForZoom()
        viewImpl.loadURL(url)
    }
''', '''    fun loadURL(url: String) {
        ptrScrollEstimatePx = 0f
        onPageLoadStartedForZoom(url)
        viewImpl.loadURL(url)
    }
''', "loadURL")

rep(W, '''    fun loadHtml(html: String) {
        ptrScrollEstimatePx = 0f
        onPageLoadStartedForZoom()
        viewImpl.loadHtml(html)
    }
''', '''    fun loadHtml(html: String) {
        ptrScrollEstimatePx = 0f
        currentHostKey = null
        onPageLoadStartedForZoom()
        viewImpl.loadHtml(html)
    }
''', "loadHtml")

rep(W, '''    // Последняя позиция пальца: нужна, чтобы превращать drag в прокрутку колесом.
    // Масштаб страницы и состояние жеста «щипок».
    private var currentZoom = 1.0
''', '''    // Последняя позиция пальца: нужна, чтобы превращать drag в прокрутку колесом.
    // Масштаб страницы и состояние жеста «щипок».
    private var currentZoom = 1.0

    // W2 (per-site zoom): ключ сайта (host) текущего документа и Android-зеркало карты host→%.
    // Движок применяет масштаб хоста сам (zoom_per_host в Settings.json); карта нужна для
    // процента в меню сразу после навигации, для сброса и для очистки.
    private var currentHostKey: String? = null
    private val siteZoomStore: SiteZoomStore by lazy { SiteZoomStore(context) }
    private var pinchZoomChanged = false
''', "fields")

rep(W, '''    /** Применить масштаб (доля единицы) тем же путём, что и pinch-жест (native set_zoom). */
    private fun applyPageZoom(zoom: Double) {
        val clamped = zoom.coerceIn(MIN_PAGE_ZOOM, MAX_PAGE_ZOOM)
        if (clamped == currentZoom)
            return
        currentZoom = clamped
        viewImpl.setZoomLevel(clamped)
    }
''', '''    /**
     * Применить масштаб (доля единицы) тем же путём, что и pinch-жест (native set_zoom).
     * [remember] = true (меню): масштаб запоминается для текущего хоста (движок + SharedPreferences).
     */
    private fun applyPageZoom(zoom: Double, remember: Boolean = true) {
        val clamped = zoom.coerceIn(MIN_PAGE_ZOOM, MAX_PAGE_ZOOM)
        val host = currentHostKey
        if (remember && host != null) {
            currentZoom = clamped
            viewImpl.setZoomLevelForHost(clamped)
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
''', "applyPageZoom")

rep(W, '''    /** Сбросить масштаб страницы к 100%. */
    fun resetPageZoom() = applyPageZoom(1.0)
''', '''    /**
     * W2: «Сбросить масштаб (100%)» — вернуть 100% И удалить запись сайта (host→zoom): после
     * сброса сайт больше не восстанавливает прежний масштаб на reload/навигации/новой вкладке.
     */
    fun resetPageZoom() {
        val host = currentHostKey
        if (host != null) {
            siteZoomStore.remove(host)
            viewImpl.resetZoomForHost()
        } else {
            viewImpl.setZoomLevel(1.0)
        }
        currentZoom = 1.0
    }
''', "resetPageZoom")

rep(W, '''    /**
     * Новый документ в этой вкладке: движок при навигации/перезагрузке применяет масштаб хоста
     * из настроек (по умолчанию 100%), а не масштаб предыдущей страницы. Сбрасываем и наш
     * процент, чтобы меню не показывало старое значение (с pinch то же самое).
     * Вызывается на onLoadStart (ссылки, редиректы, формы, новые intent'ы) и явно в
     * reload()/loadURL()/loadHtml()/goBack()/goForward()/traverseToStep(): reload из UI
     * движок выполняет без onLoadStart, и без этого меню оставалось на старом проценте.
     */
    internal fun onPageLoadStartedForZoom() {
        currentZoom = 1.0
    }
''', '''    /**
     * W2 (per-site zoom): начало загрузки нового документа. Движок сам применяет сохранённый
     * для хоста масштаб при активации документа (ViewImplementation::apply_zoom_for_current_host),
     * поэтому здесь НЕ сбрасываем процент к 100%, а синхронизируем ключ сайта и процент для меню
     * (если URL известен — из карты хоста; для reload/back/forward/traverse URL неизвестен до
     * загрузки — процент не трогаем, фактический подтянет onPageLoadFinishedForZoom).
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
     * W2: главный фрейм загружен — сверяем фактический масштаб движка с картой хоста.
     * Движок уже применил zoom_for_host при активации документа; если запись появилась позже
     * или движок остался на другом значении (например, после нестандартного перехода), правим.
     * После этого процент в меню = фактический масштаб страницы.
     */
    internal fun onPageLoadFinishedForZoom(url: String) {
        val host = SiteZoomStore.hostKey(url)
        currentHostKey = host
        if (host != null) {
            val saved = siteZoomStore.get(host)
            val enginePercent = kotlin.math.round(viewImpl.zoomLevel() * 100.0).toInt()
            if (saved == null) {
                // Записи для сайта нет (100%): если движок остался на другом масштабе — вернуть 100%.
                if (enginePercent != SiteZoomStore.DEFAULT_PERCENT)
                    viewImpl.setZoomLevelForHost(SiteZoomStore.DEFAULT_PERCENT / 100.0)
            } else if (enginePercent != saved) {
                // Движок не применил сохранённый масштаб — применяем и запоминаем.
                viewImpl.setZoomLevelForHost(saved / 100.0)
            }
        }
        currentZoom = viewImpl.zoomLevel().coerceIn(MIN_PAGE_ZOOM, MAX_PAGE_ZOOM)
    }

    /**
     * W2: главный фрейм не загрузился (error page about:error). Масштаб сайта к error-странице не
     * применяем (она показывается как 100%), ключ сайта сбрасываем; при повторе/переходе движок
     * применит сохранённый для хоста масштаб сам.
     */
    internal fun onPageLoadFailedForZoom(url: String) {
        currentHostKey = null
        currentZoom = viewImpl.zoomLevel().coerceIn(MIN_PAGE_ZOOM, MAX_PAGE_ZOOM)
    }

    /** W2: конец щипка — запоминаем фактический масштаб для текущего хоста. */
    private fun finishPinchZoom() {
        if (!pinchZoomChanged)
            return
        pinchZoomChanged = false
        val host = currentHostKey ?: return
        if (zoomPercent == SiteZoomStore.DEFAULT_PERCENT) {
            siteZoomStore.remove(host)
            viewImpl.resetZoomForHost()
        } else {
            viewImpl.rememberZoomForHost()
            rememberSiteZoom(host, zoomPercent)
        }
    }
''', "onPageLoadStartedForZoom")

rep(W, '''            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    pinchStartDistance = pointerDistance(event)
                    pinchStartZoom = currentZoom
                    isPinching = true
                    touchSlopReached = true
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount - 1 < 2)
                    isPinching = false
                return true
            }
''', '''            MotionEvent.ACTION_POINTER_DOWN -> {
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
''', "pinch down/up")

rep(W, '''                    currentZoom = zoom
                    viewImpl.setZoomLevel(zoom)
                }
                return true
''', '''                    currentZoom = zoom
                    viewImpl.setZoomLevel(zoom)
                    pinchZoomChanged = true
                }
                return true
''', "pinch move")

rep(W, '''                isPinching = false
                touchSlopReached = false
                // Щипок не завершал touch-контакт: без touchcancel движок оставлял палец нажатым,
''', '''                isPinching = false
                finishPinchZoom()
                touchSlopReached = false
                // Щипок не завершал touch-контакт: без touchcancel движок оставлял палец нажатым,
''', "pinch up/cancel")

# ---------------- WebViewImplementation.kt ----------------
I = D + "WebViewImplementation.kt"
rep(I, '''    /** Масштаб страницы: 1.0 — как есть, 1.8 — крупнее. */
    fun setZoomLevel(level: Double) {
        if (nativeInstance == 0L)
            return
        nativeSetZoomLevel(nativeInstance, level)
    }
''', '''    /** Масштаб страницы: 1.0 — как есть, 1.8 — крупнее. */
    fun setZoomLevel(level: Double) {
        if (nativeInstance == 0L)
            return
        nativeSetZoomLevel(nativeInstance, level)
    }

    /** W2: применить масштаб и запомнить его для текущего хоста (zoom_per_host в Settings.json). */
    fun setZoomLevelForHost(level: Double) {
        if (nativeInstance == 0L)
            return
        nativeSetZoomLevelForHost(nativeInstance, level)
    }

    /** W2: запомнить уже применённый масштаб (конец pinch) для текущего хоста. */
    fun rememberZoomForHost() {
        if (nativeInstance == 0L)
            return
        nativeRememberZoomForHost(nativeInstance)
    }

    /** W2: сброс к 100% + удаление записи текущего хоста (движок). */
    fun resetZoomForHost() {
        if (nativeInstance == 0L)
            return
        nativeResetZoomForHost(nativeInstance)
    }

    /** W2: фактический масштаб движка (доля единицы). */
    fun zoomLevel(): Double {
        if (nativeInstance == 0L)
            return 1.0
        return nativeGetZoomLevel(nativeInstance)
    }
''', "impl zoom methods")

rep(I, '''    fun onLoadStart(url: String, isRedirect: Boolean) {
        // Новый документ: движок сбрасывает page zoom к масштабу хоста (обычно 100%), поэтому
        // и наш currentZoom сбрасываем — иначе меню показывало бы процент прошлой страницы.
        view.onPageLoadStartedForZoom()
        view.onLoadStart(url, isRedirect)
    }

    // 0.3.1: главный фрейм не загрузился (error page about:error); url — адрес, который не открылся.
    fun onMainFrameLoadFailed(url: String) {
        view.onMainFrameLoadFailed(url)
    }

    // 0.3.1: главный фрейм завершил загрузку без сетевого сбоя (error page сбоя приходит выше).
    fun onMainFrameLoadFinished(url: String) {
        view.onMainFrameLoadFinished(url)
    }
''', '''    fun onLoadStart(url: String, isRedirect: Boolean) {
        // W2 (per-site zoom): движок сам применяет сохранённый для хоста масштаб при активации
        // нового документа; здесь синхронизируем ключ сайта и процент для меню (не сбрасываем к 100%).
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
''', "impl callbacks")

rep(I, '''    private external fun nativeSetZoomLevel(instance: Long, level: Double)
''', '''    private external fun nativeSetZoomLevel(instance: Long, level: Double)
    private external fun nativeSetZoomLevelForHost(instance: Long, level: Double)
    private external fun nativeRememberZoomForHost(instance: Long)
    private external fun nativeResetZoomForHost(instance: Long)
    private external fun nativeGetZoomLevel(instance: Long): Double
''', "impl externals")

# ---------------- C++ header ----------------
H = C + "WebViewImplementationNative.h"
rep(H, '''    void set_zoom_level(double zoom_level);
''', '''    void set_zoom_level(double zoom_level);
    // W2 (per-site zoom): применить масштаб и запомнить его для текущего хоста (zoom_per_host).
    void set_zoom_level_for_host(double zoom_level);
    // W2: запомнить уже применённый масштаб (pinch) для текущего хоста.
    void remember_zoom_for_host();
    // W2: сброс к 100% + удаление записи текущего хоста.
    void reset_zoom_for_host();
''', "header")

# ---------------- C++ cpp ----------------
CP = C + "WebViewImplementationNative.cpp"
if "#include <LibWebView/Settings.h>" not in open(CP, encoding="utf-8").read():
    rep(CP, '''#include <LibWebView/Application.h>
''', '''#include <LibWebView/Application.h>
#include <LibWebView/Settings.h>
''', "cpp include Settings")
rep(CP, '''void WebViewImplementationNative::set_zoom_level(double zoom_level)
{
    set_zoom(zoom_level);
}
''', '''void WebViewImplementationNative::set_zoom_level(double zoom_level)
{
    set_zoom(zoom_level);
}

// W2 (per-site zoom): масштаб меняется из меню/жеста и запоминается для текущего хоста.
// Application::settings().set_zoom_for_host пишет zoom_per_host в Settings.json и уведомляет
// ViewImplementation, который применяет масштаб при активации следующего документа хоста.
void WebViewImplementationNative::set_zoom_level_for_host(double zoom_level)
{
    set_zoom(zoom_level);
    Application::settings().set_zoom_for_host(current_host_for_settings(), zoom_level(), is_private());
}

void WebViewImplementationNative::remember_zoom_for_host()
{
    Application::settings().set_zoom_for_host(current_host_for_settings(), zoom_level(), is_private());
}

void WebViewImplementationNative::reset_zoom_for_host()
{
    reset_zoom();
}
''', "cpp methods")

# ---------------- JNI ----------------
J = C + "WebViewImplementationNativeJNI.cpp"
rep(J, '''extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetZoomLevel(JNIEnv*, jobject, jlong instance, jdouble level)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->set_zoom_level(static_cast<double>(level));
}
''', '''extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetZoomLevel(JNIEnv*, jobject, jlong instance, jdouble level)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->set_zoom_level(static_cast<double>(level));
}

// W2 (per-site zoom): применить масштаб и запомнить его для текущего хоста.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetZoomLevelForHost(JNIEnv*, jobject, jlong instance, jdouble level)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->set_zoom_level_for_host(static_cast<double>(level));
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeRememberZoomForHost(JNIEnv*, jobject, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->remember_zoom_for_host();
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeResetZoomForHost(JNIEnv*, jobject, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->reset_zoom_for_host();
}

extern "C" JNIEXPORT jdouble JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeGetZoomLevel(JNIEnv*, jobject, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    return static_cast<jdouble>(impl->zoom_level());
}
''', "jni methods")

print("ALL APPLIED")
