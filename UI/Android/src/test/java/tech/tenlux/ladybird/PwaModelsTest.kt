package tech.tenlux.ladybird

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B6b: JVM-тесты логики оболочки PWA (без Android): разбор JSON моста B6a, правила scope,
 * ключи/идемпотентность записей PinnedSitesStore. Запуск:
 *   ./gradlew testStandardReleaseUnitTest --tests 'tech.tenlux.ladybird.PwaModelsTest'
 */
class PwaModelsTest {

    private val okJson = """
        {"state":"ok","document_url":"https://app.example.com/home","manifest_url":"https://app.example.com/manifest.json",
         "name":"Example App","short_name":"ExApp","description":"demo","display_name":"Example App",
         "start_url":"https://app.example.com/app/?source=pwa","start_url_defaulted":false,
         "scope":"https://app.example.com/app/","scope_defaulted":false,
         "display":"standalone","display_raw":"standalone",
         "theme_color":"#0f172a","theme_color_argb":-15788246,
         "background_color":"#ffffff","background_color_argb":-1,
         "icons":[{"src":"https://app.example.com/icons/i192.png","sizes":"192x192","purpose":"any"}],
         "icon_192":{"src":"https://app.example.com/icons/i192.png","type":"image/png","sizes":"192x192","purpose":"any","size_any":false,"sizes_parsed":[[192,192]],"purpose_any":true,"purpose_maskable":false,"purpose_monochrome":false},
         "icon_512":{"src":"https://app.example.com/icons/i512.png","type":"image/png","sizes":"512x512","purpose":"any"},
         "maskable_icon_192":null,
         "maskable_icon_512":{"src":"https://app.example.com/icons/m512.png","type":"image/png","sizes":"512x512","purpose":"maskable"},
         "best_icon":{"src":"https://app.example.com/icons/i512.png","type":"image/png","sizes":"512x512","purpose":"any"},
         "best_maskable_icon":{"src":"https://app.example.com/icons/m512.png","type":"image/png","sizes":"512x512","purpose":"maskable"},
         "installable":true,"installability_blockers":[],"warnings":[]}
    """.trimIndent()

    @Test
    fun parsesOkManifestFromBridge() {
        val m = PwaManifest.parse(okJson)
        assertEquals("ok", m.state)
        assertTrue(m.isOk)
        assertTrue(m.effectivelyInstallable)
        assertEquals("Example App", m.name)
        assertEquals("ExApp", m.shortName)
        assertEquals("https://app.example.com/app/?source=pwa", m.startUrl)
        assertEquals("https://app.example.com/app/", m.scope)
        assertEquals("standalone", m.display)
        assertEquals(-15788246, m.themeColorArgb)
        assertEquals(-1, m.backgroundColorArgb)
        assertEquals("https://app.example.com/icons/i512.png", m.bestIcon)
        assertEquals("https://app.example.com/icons/m512.png", m.bestMaskableIcon)
        assertEquals("https://app.example.com/icons/i192.png", m.icon192)
        assertNull(m.maskableIcon192)
        assertEquals("Example App", m.appLabel("Page title", "https://app.example.com/home"))
        assertEquals("https://app.example.com/app/?source=pwa", m.launchUrl("https://app.example.com/home"))
        assertEquals("https://app.example.com/app/", m.effectiveScope(m.launchUrl("https://app.example.com/home")))
        assertTrue(m.blockers.isEmpty())
    }

    @Test
    fun acceptsIconObjectsFromBridgeAndPlainStringUrls() {
        // B6a на устройстве отдаёт best_icon/icon_192/... ОБЪЕКТАМИ {src,...} (см. B6B report: найдено на Moto).
        val objects = """{"state":"ok","document_url":"https://x.test/","start_url":"https://x.test/","installable":true,"display":"standalone",
            "best_icon":{"src":"https://x.test/i512.png","type":"image/png","sizes":"512x512","purpose":"any"},
            "best_maskable_icon":{"src":"https://x.test/m512.png","purpose":"maskable"},
            "icon_192":{"src":"https://x.test/i192.png"},
            "icon_512":null,
            "maskable_icon_192":{"src":""},
            "maskable_icon_512":{"src":"https://x.test/m512.png"}}"""
        val b = PwaManifest.parse(objects)
        assertEquals("https://x.test/i512.png", b.bestIcon)
        assertEquals("https://x.test/m512.png", b.bestMaskableIcon)
        assertEquals("https://x.test/i192.png", b.icon192)
        assertNull(b.icon512)
        assertEquals("https://x.test/m512.png", b.maskableIcon512)
        assertNull(b.maskableIcon192)
        assertTrue(b.effectivelyInstallable)
        // строковая форма (на случай старого/упрощённого моста) тоже принимается
        val strings = """{"state":"ok","document_url":"https://x.test/","start_url":"https://x.test/","installable":true,"display":"standalone",
            "best_icon":"https://x.test/i.png","best_maskable_icon":"https://x.test/m.png","icon_192":"https://x.test/i192.png","icon_512":null,
            "maskable_icon_192":"https://x.test/m.png","maskable_icon_512":null}"""
        val a = PwaManifest.parse(strings)
        assertEquals("https://x.test/i.png", a.bestIcon)
        assertEquals("https://x.test/m.png", a.bestMaskableIcon)
        assertEquals("https://x.test/i192.png", a.icon192)
        assertNull(a.icon512)
        assertEquals("https://x.test/m.png", a.maskableIcon192)
        assertNull(a.maskableIcon512)
    }

    @Test
    fun displayNameFallsBackToNameThenShortNameThenTitleThenHost() {
        val base = JSONObject(okJson)
        base.put("display_name", "")
        val noDisplay = PwaManifest.parse(base.toString())
        assertEquals("Example App", noDisplay.appLabel("Page", "https://app.example.com/home"))
        base.put("name", "")
        assertEquals("ExApp", PwaManifest.parse(base.toString()).appLabel("Page", "https://app.example.com/home"))
        base.put("short_name", "")
        assertEquals("Page title", PwaManifest.parse(base.toString()).appLabel("Page title", "https://app.example.com/home"))
        assertEquals("app.example.com", PwaManifest.parse(base.toString()).appLabel("", "https://app.example.com/home"))
    }

    @Test
    fun nonInstallableManifestIsNotInstallableEvenIfFlagSet() {
        val o = JSONObject(okJson)
        o.put("start_url", "https://other.example.com/app/")
        val m = PwaManifest.parse(o.toString())
        assertTrue(m.isOk)
        assertTrue(m.installable)
        assertFalse("cross-origin start_url must not be installable", m.effectivelyInstallable)
        o.put("start_url", "https://app.example.com/app/?source=pwa")
        o.put("installable", false)
        o.put("installability_blockers", org.json.JSONArray().put("icon-512").put("display"))
        val notReady = PwaManifest.parse(o.toString())
        assertFalse(notReady.effectivelyInstallable)
        assertEquals(listOf("icon-512", "display"), notReady.blockers)
    }

    @Test
    fun pendingNoneErrorAndGarbage() {
        assertEquals("pending", PwaManifest.parse("""{"state":"pending","document_url":"https://x.test/"}""").state)
        assertFalse(PwaManifest.parse("""{"state":"pending"}""").effectivelyInstallable)
        val none = PwaManifest.parse("""{"state":"none","document_url":"https://x.test/"}""")
        assertEquals("none", none.state)
        assertFalse(none.effectivelyInstallable)
        assertEquals("https://x.test/", none.documentUrl)
        val err = PwaManifest.parse("""{"state":"error","error":"invalid-json","detail":"bad"}""")
        assertEquals("error", err.state)
        assertEquals("invalid-json", err.error)
        assertFalse(err.effectivelyInstallable)
        assertEquals("none", PwaManifest.parse("").state)
        assertEquals("none", PwaManifest.parse(null).state)
        assertEquals("none", PwaManifest.parse("{not json").state)
        assertEquals("none", PwaManifest.parse("[1,2,3]").state)
        assertEquals("none", PwaManifest.NONE.state)
    }

    @Test
    fun emptyManifestObjectDefaultsAreSafe() {
        // B6a отдаёт ok и для {} — все поля по умолчанию; установка невозможна (display=browser и т.п.).
        val m = PwaManifest.parse("""{"state":"ok","display":"browser","start_url":"https://x.test/","scope":"https://x.test/","installable":false,"best_icon":null,"best_maskable_icon":null,"theme_color_argb":null,"background_color_argb":null}""")
        assertTrue(m.isOk)
        assertFalse(m.effectivelyInstallable)
        assertNull(m.themeColorArgb)
        assertNull(m.bestIcon)
        assertEquals("x.test", m.appLabel("", "https://x.test/"))
        assertEquals("https://x.test/", m.launchUrl("https://x.test/"))
    }

    @Test
    fun urlsOriginDefaultScopeAndScopeConfinement() {
        assertEquals("https://app.example.com", PwaUrls.origin("https://App.Example.com/app/x?q=1#f"))
        assertEquals("http://localhost:8137", PwaUrls.origin("http://localhost:8137/pwa/"))
        assertEquals("http://example.com", PwaUrls.origin("http://example.com:80/"))
        assertNull(PwaUrls.origin("not a url"))
        assertEquals("https://app.example.com/app/", PwaUrls.defaultScope("https://app.example.com/app/start.html?x=1"))
        assertEquals("https://app.example.com/", PwaUrls.defaultScope("https://app.example.com"))
        assertEquals("https://app.example.com/", PwaUrls.defaultScope("https://app.example.com/index.html"))
        assertTrue(PwaUrls.isHttp("https://a.test/"))
        assertTrue(PwaUrls.isHttp("http://a.test/"))
        assertFalse(PwaUrls.isHttp("about:blank"))
        assertFalse(PwaUrls.isHttp("ftp://a.test/"))

        val scope = "https://app.example.com/app/"
        assertTrue(PwaUrls.isInScope("https://app.example.com/app/", scope, null))
        assertTrue(PwaUrls.isInScope("https://app.example.com/app/page2?x=1#y", scope, null))
        assertTrue(PwaUrls.isInScope("https://APP.example.com:443/app/page", scope, null))
        assertFalse("outside scope path", PwaUrls.isInScope("https://app.example.com/other", scope, null))
        assertFalse("prefix trick", PwaUrls.isInScope("https://app.example.com/app2/page", scope, null))
        assertFalse("other origin", PwaUrls.isInScope("https://evil.example.com/app/", scope, null))
        assertFalse("other port", PwaUrls.isInScope("https://app.example.com:8443/app/", scope, null))
        assertFalse("other scheme", PwaUrls.isInScope("http://app.example.com/app/", scope, null))
        // не-http внутренние адреса не считаются выходом наружу
        assertTrue(PwaUrls.isInScope("about:blank", scope, null))
        assertTrue(PwaUrls.isInScope("data:text/html,hi", scope, null))
        // scope не задан — выводим каталог из start_url
        assertTrue(PwaUrls.isInScope("https://app.example.com/app/x", "", "https://app.example.com/app/start.html"))
        assertFalse(PwaUrls.isInScope("https://app.example.com/x", "", "https://app.example.com/app/start.html"))
    }

    @Test
    fun pinnedSiteJsonRoundTrip() {
        val site = PinnedSite(
            id = "0123456789abcdef",
            kind = PinnedSite.KIND_PWA,
            url = "https://app.example.com/app/?source=pwa",
            scope = "https://app.example.com/app/",
            name = "Приложение — пример",
            display = "minimal-ui",
            themeColor = -15788246,
            backgroundColor = -1,
            iconPath = "/data/user/0/tech.tenlux.ladybird/files/pwa/0123456789abcdef/icon.png",
            maskablePath = "/data/user/0/tech.tenlux.ladybird/files/pwa/0123456789abcdef/maskable.png",
            manifestUrl = "https://app.example.com/manifest.json",
            createdAt = 1766000000000L,
        )
        val restored = PinnedSite.fromJson(JSONObject(site.toJson().toString()))
        assertEquals(site, restored)
        val bare = PinnedSite(id = "x", kind = PinnedSite.KIND_SHORTCUT, url = "https://site.test/page")
        val bareBack = PinnedSite.fromJson(JSONObject(bare.toJson().toString()))
        assertEquals(bare, bareBack)
        assertNull(bareBack.themeColor)
        assertNull(bareBack.backgroundColor)
        assertEquals("browser", bareBack.display)
    }

    @Test
    fun pinnedStoreKeysAndIdsAreStableAndKindsAreDistinct() {
        val pwaKey = PinnedSitesStore.keyFor(PinnedSite.KIND_PWA, "https://app.example.com/app/?a=1", "https://app.example.com/app/")
        val pwaKey2 = PinnedSitesStore.keyFor(PinnedSite.KIND_PWA, "https://app.example.com/app/other", "https://app.example.com/app/")
        assertEquals("pwa:https://app.example.com/app/", pwaKey)
        assertEquals("same scope -> same key (no duplicates on reinstall)", pwaKey, pwaKey2)
        val pwaKeyTrailing = PinnedSitesStore.keyFor(PinnedSite.KIND_PWA, "https://app.example.com/app/", "")
        assertEquals("pwa:https://app.example.com/app/", pwaKeyTrailing)
        val shortcutKey = PinnedSitesStore.keyFor(PinnedSite.KIND_SHORTCUT, "https://site.test/page#frag", "")
        assertEquals("shortcut:https://site.test/page", shortcutKey)
        assertNotEquals(
            "PWA and shortcut for the same URL are different records",
            PinnedSitesStore.keyFor(PinnedSite.KIND_PWA, "https://site.test/page", "https://site.test/"),
            PinnedSitesStore.keyFor(PinnedSite.KIND_SHORTCUT, "https://site.test/page", ""),
        )
        val id1 = PinnedSitesStore.idFor(pwaKey)
        val id2 = PinnedSitesStore.idFor(pwaKey2)
        assertEquals("deterministic id", id1, id2)
        assertEquals(16, id1.length)
        assertTrue(id1.all { it in "0123456789abcdef" })
        assertNotEquals(id1, PinnedSitesStore.idFor(shortcutKey))
        assertNotEquals(id1, PinnedSitesStore.idFor("pwa:https://other.example.com/app/"))
        assertNotNull(PinnedSitesStore.idFor(""))
    }

    // ------------------------------------------------------------------
    // B6e (W3): офлайн-заглушка и честная подсказка об офлайн-режиме
    // ------------------------------------------------------------------

    @Test
    fun classifiesEngineErrorPageKinds() {
        // Реальные классы body из Base/res/ladybird/templates/error.html (network-error / certificate-error).
        assertEquals(OfflineSupport.FailureKind.NETWORK, OfflineSupport.classifyErrorPage("network-error"))
        assertEquals(OfflineSupport.FailureKind.CERTIFICATE, OfflineSupport.classifyErrorPage("certificate-error"))
        // JSON-обёртка/кавычки/пробелы не ломают разбор.
        assertEquals(OfflineSupport.FailureKind.NETWORK, OfflineSupport.classifyErrorPage("\"network-error\"\n"))
        assertEquals(OfflineSupport.FailureKind.CERTIFICATE, OfflineSupport.classifyErrorPage(" class=\"certificate-error\" "))
        assertEquals(OfflineSupport.FailureKind.UNKNOWN, OfflineSupport.classifyErrorPage(""))
        assertEquals(OfflineSupport.FailureKind.UNKNOWN, OfflineSupport.classifyErrorPage("some-page"))
        // Ошибка сертификата не должна приниматься за сетевую, даже если в строке есть оба слова.
        assertEquals(OfflineSupport.FailureKind.CERTIFICATE, OfflineSupport.classifyErrorPage("network-error certificate-error"))
        // Формат зонда B6e: "<body class>|<текст .network-message>".
        assertEquals(
            OfflineSupport.FailureKind.NETWORK,
            OfflineSupport.classifyErrorPage("network-error|Request finished with error: Unable to connect"),
        )
        assertEquals(
            OfflineSupport.FailureKind.NETWORK,
            OfflineSupport.classifyErrorPage("network-error|Request finished with error: Unable to resolve host"),
        )
        assertEquals(
            OfflineSupport.FailureKind.NETWORK,
            OfflineSupport.classifyErrorPage("network-error|Request finished with error: Timeout reached"),
        )
        // Moto 21.12: self-signed сертификат движок отдал как network-error с TLS-текстом —
        // это не «нет сети», офлайн-заглушкой подменять нельзя.
        assertEquals(
            OfflineSupport.FailureKind.CERTIFICATE,
            OfflineSupport.classifyErrorPage("network-error|Request finished with error: The server's certificate is self-signed"),
        )
        assertEquals(
            OfflineSupport.FailureKind.CERTIFICATE,
            OfflineSupport.classifyErrorPage("network-error|Request finished with error: SSL handshake failed"),
        )
        assertEquals(
            OfflineSupport.FailureKind.CERTIFICATE,
            OfflineSupport.classifyErrorPage("network-error|Request finished with error: SSL verification failed"),
        )
        assertEquals(
            OfflineSupport.FailureKind.CERTIFICATE,
            OfflineSupport.classifyErrorPage("network-error|Request finished with error: The server's certificate comes from an issuer that isn't trusted"),
        )
        // «ssl» в домене (не в тексте ошибки) не должен превращать сетевой сбой в сертификатный.
        assertEquals(
            OfflineSupport.FailureKind.NETWORK,
            OfflineSupport.classifyErrorPage("network-error|Request finished with error: Unable to connect"),
        )
        assertTrue(OfflineSupport.isTlsOrCertificateMessage("The server's certificate has expired"))
        assertFalse(OfflineSupport.isTlsOrCertificateMessage("Request finished with error: Unable to connect"))
        assertFalse(OfflineSupport.isTlsOrCertificateMessage(""))
    }

    @Test
    fun offlineFallbackNeverMasksCertificateErrors() {
        // Сетевой сбой → офлайн-заглушка независимо от того, видит ли ConnectivityManager интернет
        // (сервер/порт могут быть недоступны при живом Wi-Fi).
        assertTrue(OfflineSupport.shouldShowOfflineFallback(OfflineSupport.FailureKind.NETWORK, hasValidatedInternet = true))
        assertTrue(OfflineSupport.shouldShowOfflineFallback(OfflineSupport.FailureKind.NETWORK, hasValidatedInternet = false))
        // Сертификатная ошибка → никогда: остаётся штатная error page движка.
        assertFalse(OfflineSupport.shouldShowOfflineFallback(OfflineSupport.FailureKind.CERTIFICATE, hasValidatedInternet = true))
        assertFalse(OfflineSupport.shouldShowOfflineFallback(OfflineSupport.FailureKind.CERTIFICATE, hasValidatedInternet = false))
        // Не прочитали класс error page → консервативно: только когда у устройства нет проверенной сети.
        assertTrue(OfflineSupport.shouldShowOfflineFallback(OfflineSupport.FailureKind.UNKNOWN, hasValidatedInternet = false))
        assertFalse(OfflineSupport.shouldShowOfflineFallback(OfflineSupport.FailureKind.UNKNOWN, hasValidatedInternet = true))
    }

    @Test
    fun serviceWorkerControlProbeIsParsedConservatively() {
        assertTrue(OfflineSupport.isServiceWorkerControlled("controlled"))
        assertTrue(OfflineSupport.isServiceWorkerControlled("\"controlled\"\n"))
        assertTrue(OfflineSupport.isServiceWorkerControlled("\"CONTROLLED\""))
        assertFalse(OfflineSupport.isServiceWorkerControlled("none"))
        assertFalse(OfflineSupport.isServiceWorkerControlled(""))
        assertFalse(OfflineSupport.isServiceWorkerControlled("controlled? no"))
        // Значения зондов — синхронные выражения, без переходов по сети/промисов.
        assertTrue(OfflineSupport.ERROR_PAGE_PROBE_JS.contains("document.body"))
        assertTrue(OfflineSupport.ERROR_PAGE_PROBE_JS.contains(".network-message"))
        assertTrue(OfflineSupport.SERVICE_WORKER_PROBE_JS.contains("serviceWorker.controller"))
    }

    @Test
    fun offlineTargetLabelShowsHostAndNonDefaultPort() {
        assertEquals("127.0.0.1:8174", OfflineSupport.targetLabel("http://127.0.0.1:8174/pwa/index.html"))
        assertEquals("example.com", OfflineSupport.targetLabel("https://example.com/some/path?x=1"))
        // Порт по умолчанию тоже можно показать (URL с явным :80/:443) — это всё ещё валидный хост.
        assertEquals("example.com:443", OfflineSupport.targetLabel("https://example.com:443/"))
        assertEquals("", OfflineSupport.targetLabel(""))
        assertEquals("not a url", OfflineSupport.targetLabel("not a url"))
    }
}
