/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.os.SystemClock

/** PW-138 (M2): одно поле формы, как его увидел DETECT_JS (без значений!). */
data class DetectedField(
    val index: Int,
    val role: String,
    val type: String,
    val name: String,
    val id: String,
    val autocomplete: String,
    val placeholder: String,
)

/**
 * PW-138 (M2): распознанная форма с паролем. Индексы — глобальные среди `document.querySelectorAll("input")`
 * в рамках DOM-снимка; `kind`: login | registration | change. `pwIdx` — текущий/основной пароль
 * (для login — единственный, для registration/change — текущий или первый новый), `newPwIdx`/`confirmIdx` — новые поля.
 * PW-145: `focused` — в момент DETECT фокус (document.activeElement) был на password-поле этой
 * формы; нужно, чтобы на странице с несколькими формами выбрать именно ту, где уместна генерация.
 * Значения полей DETECT по-прежнему не читает.
 */
data class DetectedForm(
    val kind: String,
    val formIndex: Int,
    val actionOrigin: String,
    val userIdx: Int,
    val pwIdx: Int,
    val newPwIdx: Int,
    val confirmIdx: Int,
    val fields: List<DetectedField>,
    val focused: Boolean = false,
)

/** PW-138: результат DETECT_JS. */
data class DetectResult(
    val origin: String,
    val url: String,
    val title: String,
    val forms: List<DetectedForm>,
)

/**
 * PW-138 (M2): состояние PasswordBridge по вкладкам и pending-кандидат на сохранение.
 *
 * Пароль живёт в памяти только до подтверждения/отказа пользователя или TTL 15 с; никуда,
 * кроме `PasswordSession.add` (vault), не пишется и не логируется. Всё — только main thread.
 * Ключи HashMap — identity WebView (View не переопределяет equals/hashCode).
 */
object PasswordUiState {
    /** Сколько ждём подтверждения входа после submit, прежде чем забыть кандидата. */
    const val PENDING_SAVE_TTL_MS = 15_000L

    const val MAX_USERNAME_CHARS = 256
    const val MAX_PASSWORD_CHARS = 1024
    const val MAX_PAYLOAD_CHARS = 8192

    /** Кандидат на сохранение, присланный ARM_JS при отправке формы. */
    data class PendingSave(
        val sid: String,
        val origin: String,
        val href: String,
        val title: String?,
        val kind: String,
        val username: String,
        val password: String,
        val createdAtMs: Long,
    )

    /** Состояние одной вкладки/документа. */
    class PageState {
        var origin: String = ""
        var url: String = ""
        var title: String = ""
        var nonce: String = ""
        var forms: List<DetectedForm> = emptyList()
        var armed: Boolean = false
        var focusOnPassword: Boolean = false
        var pillSuppressed: Boolean = false
        /** Растёт на каждую завершённую загрузку: ответы evaluate от старого документа отбрасываются. */
        var generation: Int = 0
        var lastDetectAtMs: Long = 0L
        /** После onMainFrameLoadFinished с pending-кандидатом ждём первый DETECT: есть ли ещё форма с паролем. */
        var awaitingLoadDecision: Boolean = false
    }

    private val pages = HashMap<WebView, PageState>()
    private val pending = HashMap<WebView, PendingSave>()

    fun stateFor(webView: WebView): PageState = pages.getOrPut(webView) { PageState() }

    fun stateOrNull(webView: WebView): PageState? = pages[webView]

    fun putPending(webView: WebView, save: PendingSave) {
        pending[webView] = save
    }

    /** Живой кандидат (не старше TTL); просроченный молча удаляется. */
    fun pendingFor(webView: WebView, nowMs: Long = SystemClock.elapsedRealtime()): PendingSave? {
        val save = pending[webView] ?: return null
        if (nowMs - save.createdAtMs > PENDING_SAVE_TTL_MS) {
            pending.remove(webView)
            return null
        }
        return save
    }

    fun clearPending(webView: WebView) {
        pending.remove(webView)
    }

    fun remove(webView: WebView) {
        pages.remove(webView)
        pending.remove(webView)
    }

    fun clearAll() {
        pages.clear()
        pending.clear()
    }

    /** Только для отладки/тестов: сколько вкладок в состоянии и есть ли pending. Секреты не отдаёт. */
    fun debugSummary(): String = "pages=${pages.size},pending=${pending.size}"
}
