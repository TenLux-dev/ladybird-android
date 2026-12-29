/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLConnection
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 0.5.10: классификация сбоя главного фрейма при активном Secure DNS kill-switch.
 *
 * Раньше любой сбой главного фрейма при custom DNS без fallback показывал «Secure DNS недоступен».
 * На деле движок зовёт onMainFrameLoadFailed и когда сам DoH-сервер жив, а домен заблокирован
 * выбранным фильтрующим пресетом (AdGuard/HaGeZi) или не существует. Тогда «Secure DNS недоступен»
 * вводит в заблуждение. Здесь — чистые правила и сетевая проба доступности DNS-сервера:
 *
 *  - CONNECT_FAILED  — TCP/TLS-соединение не установилось;
 *  - RESOLVE_FAILED  — не удалось разрешить имя/таймаут;
 *  - CERTIFICATE     — ошибка сертификата (не про DNS);
 *  - UNKNOWN         — страницу-ошибку не прочитать / прочее.
 *
 * decide(kind, reachable):
 *  - CONNECT_FAILED + сервер недоступен (false) -> SECURE_DNS_DOWN;
 *  - CONNECT_FAILED + сервер доступен (true/null) -> DOMAIN_BLOCKED (сайт не открылся, DNS жив);
 *  - RESOLVE_FAILED + сервер доступен -> RESOLVE_BLOCKED;
 *  - RESOLVE_FAILED + сервер недоступен -> SECURE_DNS_DOWN;
 *  - прочее -> AMBIGUOUS.
 */
object DnsFailureSupport {
    enum class ProbeKind { CONNECT_FAILED, RESOLVE_FAILED, CERTIFICATE, UNKNOWN }

    enum class StubMode { SECURE_DNS_DOWN, DOMAIN_BLOCKED, RESOLVE_BLOCKED, AMBIGUOUS }

    /** Разбор значения OfflineSupport.ERROR_PAGE_PROBE_JS: «<body class>|<network message>». */
    fun classifyErrorPage(probeValue: String): ProbeKind {
        val value = probeValue.trim()
        val lower = value.lowercase(Locale.ROOT)
        if (lower.contains("certificate-error")) return ProbeKind.CERTIFICATE
        val bar = value.indexOf('|')
        val message = (if (bar >= 0) value.substring(bar + 1) else value).lowercase(Locale.ROOT)
        if (OfflineSupport.isTlsOrCertificateMessage(message)) return ProbeKind.CERTIFICATE
        if (message.contains("unable to connect")) return ProbeKind.CONNECT_FAILED
        if (message.contains("unable to resolve host") ||
            message.contains("timeout reached") ||
            message.contains("unable to resolve proxy")
        ) return ProbeKind.RESOLVE_FAILED
        return ProbeKind.UNKNOWN
    }

    fun decide(kind: ProbeKind, reachable: Boolean?): StubMode = when (kind) {
        ProbeKind.CONNECT_FAILED -> if (reachable == false) StubMode.SECURE_DNS_DOWN else StubMode.DOMAIN_BLOCKED
        ProbeKind.RESOLVE_FAILED -> when (reachable) {
            true -> StubMode.RESOLVE_BLOCKED
            false -> StubMode.SECURE_DNS_DOWN
            null -> StubMode.AMBIGUOUS
        }
        ProbeKind.CERTIFICATE, ProbeKind.UNKNOWN -> StubMode.AMBIGUOUS
    }

    /**
     * Проба доступности настроенного DNS-сервера (синхронная, зовётся с фонового потока).
     * DoH: HTTPS GET с маленьким DNS-запросом (A example.com, wire-format base64url) — любой
     * HTTP-ответ > 0 означает, что сервер жив. DoT: TLS-соединение и handshake на host:port.
     * null — проверить нечем (не custom / пустой сервер / неизвестный транспорт).
     */
    fun probeServerReachable(dns: EngineSettings.DnsConfig, timeoutMs: Int = 2500): Boolean? {
        val raw = dns.server.trim().removePrefix("[").removeSuffix("]")
        if (raw.isEmpty()) return null
        val host = if (raw.contains(':')) "[$raw]" else raw
        try {
            if (dns.type == "https") {
                val path = if (dns.path.startsWith("/")) dns.path else EngineSettings.DNS_DOH_PATH
                val sep = if (path.contains('?')) "&" else "?"
                val url = "https://$host:${dns.port}$path${sep}dns=AAABAAABAAAAAAAAA3d3dwdleGFtcGxlA2NvbQAAAQAB"
                val connection: URLConnection = URL(url).openConnection()
                val https = connection as HttpsURLConnection
                https.connectTimeout = timeoutMs
                https.readTimeout = timeoutMs
                https.requestMethod = "GET"
                https.setRequestProperty("Accept", "application/dns-message")
                https.instanceFollowRedirects = false
                https.useCaches = false
                try {
                    return https.responseCode > 0
                } finally {
                    https.disconnect()
                }
            }
            if (dns.type != EngineSettings.DNS_TYPE_TLS) return null
            val socket = SSLSocketFactory.getDefault().createSocket() as SSLSocket
            try {
                socket.connect(InetSocketAddress(raw, dns.port), timeoutMs)
                socket.soTimeout = timeoutMs
                socket.startHandshake()
                return true
            } finally {
                try {
                    socket.close()
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
            return false
        }
    }
}
