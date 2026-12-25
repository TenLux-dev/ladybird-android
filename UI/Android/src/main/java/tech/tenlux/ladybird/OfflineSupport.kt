/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.URI

/**
 * B6e (W3): общие правила для офлайн-заглушки и честной подсказки об офлайн-режиме.
 *
 * Движок на Android поддерживает service workers (B6d/W2: регистрация, fetch-перехват, Cache API,
 * персистентность), поэтому установленный PWA может открываться без сети — но только если сайт
 * сам сохранил страницы через service worker. Когда SW не ответил (или его нет), навигация падает,
 * движок показывает свою error page (about:error) и присылает onMainFrameLoadFailed. Тогда оболочка
 * показывает понятную офлайн-заглушку с «Повторить».
 *
 * Здесь — чистые функции (тестируются на JVM) + один запрос к ConnectivityManager.
 * Классификация ошибки идёт по DOM error page движка (класс body + текст `.network-message`):
 *   - `certificate-error` — TLS/сертификат: офлайн-заглушкой не подменяем (это не «нет сети»);
 *   - `network-error` — DNS/соединение/таймаут: показываем офлайн-заглушку;
 *   - `network-error` с TLS-текстом — движок на Moto отдал self-signed сертификат как
 *     `network-error` с сообщением «…certificate is self-signed» (проверено 21.12). Это тоже
 *     сертификатная ошибка: офлайн-заглушкой не подменяем, оставляем error page движка;
 *   - пусто/не прочиталось — консервативно: только если у устройства нет проверенной сети.
 */
object OfflineSupport {
    /**
     * Синхронно читает класс body error page движка и текст `.network-message`:
     * возвращает `"<body class>|<network message>"` (например `network-error|Request finished with error: Unable to connect`).
     */
    const val ERROR_PAGE_PROBE_JS =
        "(function(){try{var b=document.body;if(!b)return '';var c=String(b.className||'');var m=b.querySelector('.network-message');var t=m?String(m.textContent||''):'';return c+'|'+t.replace(/\\s+/g,' ').slice(0,300)}catch(e){return ''}})()"

    /** Синхронно проверяет, контролируется ли текущая страница service worker'ом. */
    const val SERVICE_WORKER_PROBE_JS =
        "(function(){try{return (navigator.serviceWorker&&navigator.serviceWorker.controller)?'controlled':'none'}catch(e){return 'none'}})()"

    enum class FailureKind { NETWORK, CERTIFICATE, UNKNOWN }

    /** Разбор значения ERROR_PAGE_PROBE_JS. Устойчив к кавычкам/JSON-обёртке. */
    fun classifyErrorPage(probeValue: String): FailureKind {
        val value = probeValue.trim()
        val lower = value.lowercase()
        if (lower.contains("certificate-error")) return FailureKind.CERTIFICATE
        // Текст ошибки — часть после первого '|' (если её нет — вся строка). TLS-ошибки движок
        // может отдать с классом network-error: на Moto self-signed дал
        // «network-error|Request finished with error: The server's certificate is self-signed».
        val bar = value.indexOf('|')
        val message = (if (bar >= 0) value.substring(bar + 1) else value).lowercase()
        if (isTlsOrCertificateMessage(message)) return FailureKind.CERTIFICATE
        if (lower.contains("network-error")) return FailureKind.NETWORK
        return FailureKind.UNKNOWN
    }

    /**
     * Похоже ли сообщение сетевой ошибки на TLS/сертификатную (а не на «нет связи»).
     * Строки — из Libraries/LibRequests/NetworkError.h: «SSL handshake failed»,
     * «SSL verification failed», «The server's certificate is …», «…trusted root certificates».
     * Проверяем только текст ошибки (не host/URL), чтобы домены вроде ssl.example.com не влияли.
     */
    fun isTlsOrCertificateMessage(message: String): Boolean {
        val m = message.lowercase()
        if (m.isEmpty()) return false
        return m.contains("certificate") || m.contains("self-signed") || m.contains("ssl") ||
            m.contains("tls") || m.contains("issuer") || m.contains("handshake")
    }

    /** true — страница под управлением активного SW (значение SERVICE_WORKER_PROBE_JS). */
    fun isServiceWorkerControlled(probeValue: String): Boolean =
        probeValue.trim().trim('"', '\'').lowercase() == "controlled"

    /**
     * Показывать ли офлайн-заглушку вместо штатной error page.
     * Сертификатные/TLS-ошибки не подменяем никогда. Остальные сетевые — да: движок зовёт
     * onMainFrameLoadFailed только для сбоев навигации (DNS, соединение, TLS), а не для HTTP
     * 4xx/5xx и не для заблокированных ответов (у них on_load_finish). Если страницу-ошибку не
     * удалось прочитать, показываем только при отсутствии проверенной сети.
     */
    fun shouldShowOfflineFallback(kind: FailureKind, hasValidatedInternet: Boolean): Boolean = when (kind) {
        FailureKind.NETWORK -> true
        FailureKind.CERTIFICATE -> false
        FailureKind.UNKNOWN -> !hasValidatedInternet
    }

    /** Короткая подпись адреса для текста заглушки: host[:port], иначе исходный URL. */
    fun targetLabel(url: String): String {
        val uri = try {
            URI(url.trim())
        } catch (_: Throwable) {
            null
        }
        val host = uri?.host
        if (host.isNullOrEmpty()) return url.trim()
        val port = uri.port
        return if (port > 0) "$host:$port" else host
    }

    /** Есть ли у устройства сеть с проверенным доступом в интернет (Android ConnectivityManager). */
    fun hasValidatedInternet(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Throwable) {
            false
        }
    }
}
