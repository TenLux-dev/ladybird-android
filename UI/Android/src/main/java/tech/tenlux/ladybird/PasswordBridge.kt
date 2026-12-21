/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/**
 * PW-138 (M2): мост «страница ↔ нативная часть» для менеджера паролей.
 *
 * Что делает:
 *  - после загрузки https-страницы (и периодически / при фокусе на password-поле) запускает DETECT_JS;
 *    нашёл парольную форму — инжектит ARM_JS (capture submit/click/Enter);
 *  - принимает от ARM_JS кандидата на сохранение через служебный prompt (native проверяет
 *    префикс+nonce и зовёт onPasswordEvent), держит PendingSave 15 с и после успешного входа
 *    (SPA-сигнал success / загрузка страницы без парольной формы) показывает шторку «Сохранить пароль?»;
 *  - при фокусе на password-поле (is_sensitive) показывает пилюлю «🔑 Пароль»: если сессия
 *    открыта и для точного https-origin есть записи — сразу шторка логинов; если сессия
 *    залочена (idle/onStop), но vault существует — пилюля приглашает разблокировать по тапу
 *    (PW-142), после чего показывает шторку логинов → FILL_JS (только по явному тапу, без
 *    auto-submit);
 *  - «Никогда для сайта» хранит origin в [BrowserPrefs] (не секрет); private-вкладки не
 *    инжектятся, не подсказываются и не сохраняются.
 *  - PW-143 (B3): при locked-сессии тексты шторки «Сохранить/Обновить пароль?», locked-пилюля
 *    и тост после commit выбираются по несекретному индексу [PasswordIndex] (id+origin+username,
 *    без паролей), а тост — ещё и по фактическому [SaveOutcome.updated] от [PasswordSession.add].
 *  - PW-145 (M3): на форме регистрации/смены пароля (kind=registration/change; сюда DETECT
 *    относит autocomplete=new-password, формы с 2 password-полями и смену пароля) пилюля
 *    показывает «🔑 Сгенерировать пароль». Тап → [PasswordGenerator.generatePassword] →
 *    GEN_FILL_JS подставляет пароль только в новые password-поля (main + confirm, без username
 *    и без поля текущего пароля) → шторка «Пароль сгенерирован»: «Другой» / «Скопировать» /
 *    «Готово». Login-формы генерацию не показывают (только прежняя подстановка сохранённых).
 *    После submit сгенерированный пароль попадает в pending через штатный ARM_JS (он читает
 *    фактические value полей) → «Сохранить/Обновить пароль?» без изменений в ARM.
 *
 * Секреты не логируются, не попадают в Intent/Toast/состояние сессии; живут в [PasswordUiState]
 * до подтверждения/отказа или TTL 15 с. Все методы — main thread (как и колбэки движка).
 */
class PasswordBridge(private val activity: Activity) {
    companion object {
        /** Как часто перепроверяем DOM активной https-вкладки (SPA-формы, ленивый рендер). */
        const val TICK_INTERVAL_MS = 4_000L

        /** Таймаут одного evaluateJavascript: исключение в JS не даёт результата вовсе. */
        const val EVAL_TIMEOUT_MS = 1_500L

        private const val SPA_REDETECT_DELAY_MS = 450L
        private const val BOOTSTRAP_DETECT_DELAY_MS = 700L
        private const val RESUME_DETECT_DELAY_MS = 250L

        /** PW-164: тег удержания idle-таймера, пока открыта одна из шторок моста. */
        private const val SHEET_IDLE_HOLD = "pw.bridge.sheet"

        private val KINDS = setOf("login", "registration", "change")
        private val SID_RE = Regex("^[a-z0-9]{8,64}$")

        /**
         * PW-145: уместна ли генерация пароля для формы. DETECT классифицирует как registration
         * любую форму с autocomplete=new-password, с двумя и более password-полями или с одним
         * new-password, а как change — смену пароля (current+new или ≥3 password-полей). Login
         * (одно обычное password-поле) сюда не попадает — там только подстановка сохранённых.
         */
        private fun isGenerationForm(form: DetectedForm): Boolean =
            form.kind == "registration" || form.kind == "change"
    }

    /**
     * Что показать в пилюле: origin, записи для него и форма.
     * При залоченной сессии entries пуст, а [locked] = true: записи появятся после разблокировки
     * по тапу (PW-142). При открытой сессии [locked] = false и entries — записи для origin.
     * PW-145: [generate] = true — форма регистрации/смены пароля: entries пуст, [locked] = false,
     * тап по пилюле «🔑 Сгенерировать пароль» запускает генерацию и подстановку, а не шторку логинов.
     */
    data class FillSuggestion(
        val origin: String,
        val entries: List<PasswordEntry>,
        val form: DetectedForm,
        val locked: Boolean = false,
        val generate: Boolean = false,
        /** B8b: предложение от TenVault (по аренде), а не из локального PasswordSession. */
        val tenvault: Boolean = false,
        /** B8b: аренда TenVault, к которой относятся [entries] (только при tenvault = true). */
        val lease: CredentialLease? = null,
    )

    /** Колбэк для Activity: показать/скрыть пилюлю. null — скрыть. */
    var onFillSuggestion: ((FillSuggestion?) -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val random = SecureRandom()
    private var nextRid = 1
    private var activeWebView: WebView? = null
    private var activePrivate = false
    private var resumed = true
    private var suggestion: FillSuggestion? = null
    /** PW-142: идёт разблокировка по тапу на пилюлю — повторные тапы игнорируем. */
    private var fillUnlockInFlight = false
    /** B8b: идёт запрос аренды в TenVault (подтверждение в TenVault) — повторные тапы игнорируем. */
    private var tenvaultLeaseInFlight = false
    /** B8b: последняя выданная TenVault аренда; живёт только в памяти до подстановки/TTL/ухода. */
    private var activeLease: CredentialLease? = null
    private var tickerPosted = false
    /** PW-164: теги idle-удержаний открытых шторок моста (fill/generated/save); уникальны. */
    private val sheetHoldTags = HashSet<String>()
    private var sheetHoldSeq = 0

    // ---------------------------------------------------------------------------------------
    // Таймер перепроверки DOM
    // ---------------------------------------------------------------------------------------

    private val tickRunnable = object : Runnable {
        override fun run() {
            tickerPosted = false
            if (!resumed)
                return
            val webView = activeWebView
            if (webView != null && !activePrivate) {
                val state = PasswordUiState.stateFor(webView)
                detect(webView, state, "tick", allowBootstrap = true)
            }
            scheduleTick()
        }
    }

    private fun scheduleTick() {
        if (tickerPosted || !resumed)
            return
        tickerPosted = true
        mainHandler.postDelayed(tickRunnable, TICK_INTERVAL_MS)
    }

    private fun stopTicker() {
        tickerPosted = false
        mainHandler.removeCallbacks(tickRunnable)
    }

    // ---------------------------------------------------------------------------------------
    // Жизненный цикл (зовёт LadybirdActivity)
    // ---------------------------------------------------------------------------------------

    /**
     * Активная вкладка сменилась. [url] — уже загруженный адрес, если он известен и страница
     * не пересоздаётся; для новой/восстановленной вкладки передаётся "" (детект придёт по onLoadFinished).
     */
    fun onActiveTabChanged(webView: WebView?, isPrivate: Boolean, url: String) {
        val previous = activeWebView
        if (previous != null && previous !== webView) {
            // Pending-кандидат и состояние фокуса остаются за вкладкой: при возврате
            // focusOnPassword сохранится (см. preserveFocus), pending живёт до TTL.
        }
        activeWebView = webView
        activePrivate = isPrivate && webView != null
        releaseActiveLease()
        setSuggestion(null)
        if (webView == null) {
            stopTicker()
            return
        }
        if (isPrivate) {
            // Private: никаких скриптов, nonce и кандидатов.
            PasswordUiState.remove(webView)
            stopTicker()
            return
        }
        val state = PasswordUiState.stateFor(webView)
        if (url.isEmpty()) {
            state.focusOnPassword = false
            state.pillSuppressed = false
            state.generation++
            state.origin = ""
            state.url = ""
            state.forms = emptyList()
            state.armed = false
            state.awaitingLoadDecision = false
            webView.setPasswordNonce("")
            webView.cancelJavascriptRequests()
            scheduleBootstrap(webView)
        } else {
            onPageReady(webView, false, url, preserveFocus = true)
        }
        if (resumed)
            scheduleTick()
    }

    /**
     * Главный фрейм завершил загрузку без сетевого сбоя. [preserveFocus] — переключение на уже
     * загруженную вкладку: поле пароля в ней могло остаться в фокусе, поэтому не сбрасываем флаг
     * (DETECT после возврата снова покажет пилюлю).
     */
    fun onPageReady(webView: WebView, isPrivate: Boolean, url: String, preserveFocus: Boolean = false) {
        if (isPrivate) {
            PasswordUiState.remove(webView)
            if (webView === activeWebView)
                setSuggestion(null)
            return
        }
        if (webView !== activeWebView) {
            // Фоновая вкладка: не инжектим и не копим кандидатов; при переключении всё пересчитаем.
            PasswordUiState.clearPending(webView)
            return
        }
        val state = PasswordUiState.stateFor(webView)
        val keepFocus = preserveFocus && state.focusOnPassword
        val keepSuppressed = preserveFocus && state.pillSuppressed
        state.generation++
        state.forms = emptyList()
        state.armed = false
        state.focusOnPassword = keepFocus
        state.pillSuppressed = keepSuppressed
        state.lastDetectAtMs = 0L
        state.awaitingLoadDecision = false
        setSuggestion(null)
        val origin = PasswordOrigins.httpsOrigin(url)
        val pending = PasswordUiState.pendingFor(webView)
        if (origin == null) {
            // http/about/не-origin: password manager выключен.
            state.origin = ""
            state.url = url
            if (pending != null)
                PasswordUiState.clearPending(webView)
            webView.setPasswordNonce("")
            webView.cancelJavascriptRequests()
            return
        }
        if (pending != null && pending.origin != origin) {
            // Ушли на другой origin (SSO/редирект) — кандидата не предлагаем.
            PasswordUiState.clearPending(webView)
        }
        state.origin = origin
        state.url = url
        if (pending != null && pending.origin == origin)
            state.awaitingLoadDecision = true
        if (state.nonce.isEmpty())
            state.nonce = newNonce()
        webView.setPasswordNonce(state.nonce)
        webView.cancelJavascriptRequests()
        detect(webView, state, "load_finished")
    }

    /** Адрес/история изменились (в т.ч. SPA pushState/replaceState). */
    fun onLoadStarted(webView: WebView, isActive: Boolean, isPrivate: Boolean, url: String) {
        if (isPrivate) {
            if (webView === activeWebView) {
                setSuggestion(null)
                PasswordUiState.remove(webView)
            }
            return
        }
        if (webView !== activeWebView) {
            if (!isActive)
                PasswordUiState.clearPending(webView)
            return
        }
        val state = PasswordUiState.stateOrNull(webView) ?: return
        state.focusOnPassword = false
        state.pillSuppressed = false
        setSuggestion(null)
        val pending = PasswordUiState.pendingFor(webView)
        if (pending != null) {
            val newOrigin = PasswordOrigins.httpsOrigin(url)
            if (newOrigin != null && newOrigin != pending.origin)
                PasswordUiState.clearPending(webView)
        }
        if (!isActive)
            return
        // SPA-навигация не шлёт onLoadFinished: перепроверим DOM чуть позже.
        val generation = state.generation
        mainHandler.postDelayed({
            if (!resumed || activePrivate || webView !== activeWebView)
                return@postDelayed
            val current = PasswordUiState.stateOrNull(webView) ?: return@postDelayed
            if (current.generation == generation)
                detect(webView, current, "after_url_change", allowBootstrap = current.origin.isEmpty())
        }, SPA_REDETECT_DELAY_MS)
    }

    /** Главный фрейм не загрузился (error page): подсказки и кандидаты этой загрузки неактуальны. */
    fun onLoadFailed(webView: WebView, isActive: Boolean, isPrivate: Boolean) {
        if (isPrivate || webView !== activeWebView) {
            PasswordUiState.clearPending(webView)
            return
        }
        val state = PasswordUiState.stateOrNull(webView) ?: return
        state.generation++
        state.forms = emptyList()
        state.armed = false
        state.focusOnPassword = false
        state.awaitingLoadDecision = false
        state.origin = ""
        setSuggestion(null)
        PasswordUiState.clearPending(webView)
        webView.cancelJavascriptRequests()
    }

    fun onPause() {
        resumed = false
        stopTicker()
        // B8b: уход из браузера (Home/фон/перекрытие) — TenVault-аренду не держим.
        releaseActiveLease()
        // Пилюлю прячем; focusOnPassword не сбрасываем — onResume перепроверит и вернёт её.
        setSuggestion(null)
    }

    fun onResume() {
        resumed = true
        val webView = activeWebView
        if (webView == null || activePrivate)
            return
        val state = PasswordUiState.stateFor(webView)
        updatePill(webView, state)
        mainHandler.postDelayed({
            if (!resumed || activePrivate || webView !== activeWebView)
                return@postDelayed
            detect(webView, PasswordUiState.stateFor(webView), "resume", allowBootstrap = true)
        }, RESUME_DETECT_DELAY_MS)
        scheduleTick()
    }

    /** Вкладку закрыли/выгрузили: забыть всё, что с ней связано (включая pending-пароль). */
    fun onTabDisposed(webView: WebView?) {
        if (webView == null)
            return
        releaseActiveLease()
        if (webView === activeWebView)
            setSuggestion(null)
        PasswordUiState.remove(webView)
    }

    /**
     * Сессия заблокировалась (onStop/idle/экран): расшифрованные записи недоступны, пилюлю
     * прячем. Но если браузер на экране и фокус всё ещё на password-поле, а vault существует —
     * сразу показываем locked-пилюлю (PW-142): тап по ней разблокирует хранилище.
     */
    fun onSessionLocked() {
        val webView = activeWebView
        if (!resumed || webView == null || activePrivate) {
            setSuggestion(null)
            return
        }
        val state = PasswordUiState.stateOrNull(webView)
        if (state == null) {
            setSuggestion(null)
            return
        }
        // PW-164: пересчитываем пилюлю сразу в новое состояние (locked-приглашение или
        // «Сгенерировать пароль»), без промежуточного setSuggestion(null): иначе открытая
        // locked-пилюля/пилюля генерации мигает и снимается на середине.
        updatePill(webView, state)
    }

    fun onDestroy() {
        resumed = false
        stopTicker()
        releaseActiveLease()
        releaseAllSheetIdle()
        mainHandler.removeCallbacksAndMessages(null)
        setSuggestion(null)
        activeWebView = null
        PasswordUiState.clearAll()
    }

    /**
     * PW-164: открыта шторка моста (список логинов, сгенерированный пароль, «Сохранить пароль?»).
     * Пока она открыта, idle-lock удерживается, чтобы не снять шторку/пилюлю посреди действия;
     * после выбора или закрытия тапом мимо (onDismiss) отсчёт 60 с начинается заново.
     * Тег уникален для каждого показа: если новая шторка закрывает предыдущую через
     * LucentDialogs.dismissCurrent(), onDismiss старой снимет только свой тег, а не новый hold.
     */
    private fun beginSheetHold(): String {
        val tag = "$SHEET_IDLE_HOLD#${++sheetHoldSeq}"
        sheetHoldTags.add(tag)
        PasswordSession.holdIdle(tag)
        return tag
    }

    /** Снять удержание конкретной шторки (выбор пункта, закрытие мимо окна). Идемпотентно. */
    private fun endSheetHold(tag: String) {
        if (!sheetHoldTags.remove(tag))
            return
        PasswordSession.releaseIdle(tag)
    }

    /** onDestroy: снять все оставшиеся удержания шторок этого моста. */
    private fun releaseAllSheetIdle() {
        for (tag in sheetHoldTags.toList())
            PasswordSession.releaseIdle(tag)
        sheetHoldTags.clear()
    }

    // ---------------------------------------------------------------------------------------
    // Фокус на password-поле (is_sensitive из движка)
    // ---------------------------------------------------------------------------------------

    fun onSensitiveFocusChanged(webView: WebView, focused: Boolean) {
        if (activePrivate || webView !== activeWebView)
            return
        val state = PasswordUiState.stateFor(webView)
        state.focusOnPassword = focused
        if (focused)
            state.pillSuppressed = false
        updatePill(webView, state)
        if (focused)
            detect(webView, state, "focus", allowBootstrap = true)
    }

    // ---------------------------------------------------------------------------------------
    // DETECT / ARM
    // ---------------------------------------------------------------------------------------

    private fun scheduleBootstrap(webView: WebView) {
        mainHandler.postDelayed({
            if (!resumed || activePrivate || webView !== activeWebView)
                return@postDelayed
            val state = PasswordUiState.stateOrNull(webView) ?: return@postDelayed
            detect(webView, state, "bootstrap", allowBootstrap = true)
        }, BOOTSTRAP_DETECT_DELAY_MS)
    }

    private fun newNonce(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        val out = StringBuilder(32)
        for (b in bytes)
            out.append(String.format("%02x", b.toInt() and 0xFF))
        return out.toString()
    }

    /**
     * Запускает DETECT_JS. [allowBootstrap] — можно звать, когда origin ещё неизвестен (popup,
     * пропущенный onLoadFinished, периодический тик): origin возьмём из ответа (только https).
     */
    private fun detect(webView: WebView, state: PasswordUiState.PageState, reason: String, allowBootstrap: Boolean = false) {
        if (activePrivate || webView !== activeWebView)
            return
        if (state.origin.isEmpty() && !allowBootstrap)
            return
        val generation = state.generation
        val rid = nextRid++
        webView.evaluateJavascript(PasswordScripts.detectScript(rid), EVAL_TIMEOUT_MS) { result ->
            if (activePrivate || webView !== activeWebView)
                return@evaluateJavascript
            val current = PasswordUiState.stateOrNull(webView) ?: return@evaluateJavascript
            if (current !== state || current.generation != generation)
                return@evaluateJavascript
            if (!result.ok)
                return@evaluateJavascript
            val parsed = parseDetect(result.value, rid) ?: return@evaluateJavascript
            val origin = PasswordOrigins.httpsOrigin(parsed.origin) ?: return@evaluateJavascript
            if (current.origin.isEmpty()) {
                if (!allowBootstrap)
                    return@evaluateJavascript
                val pendingBefore = PasswordUiState.pendingFor(webView)
                if (pendingBefore != null && pendingBefore.origin != origin)
                    PasswordUiState.clearPending(webView)
                current.origin = origin
                current.url = parsed.url
                current.title = parsed.title
                if (current.nonce.isEmpty())
                    current.nonce = newNonce()
                webView.setPasswordNonce(current.nonce)
            } else if (current.origin != origin) {
                // Документ уже другой (SPA-переход на чужой origin не бывает; значит, ответ устарел).
                return@evaluateJavascript
            } else {
                current.url = parsed.url
                current.title = parsed.title
            }
            current.forms = parsed.forms
            current.lastDetectAtMs = android.os.SystemClock.elapsedRealtime()
            if (!current.armed && parsed.forms.isNotEmpty())
                arm(webView, current, generation)
            // Решение «сохранить?» после загрузки: если формы с паролем больше нет — вход, похоже, удался
            // (в т.ч. POST на тот же URL и редирект на logged-in страницу). Если форма всё ещё есть —
            // скорее всего ошибка входа: кандидата забываем.
            val pending = PasswordUiState.pendingFor(webView)
            if (pending != null) {
                if (pending.origin != current.origin) {
                    PasswordUiState.clearPending(webView)
                } else if (current.awaitingLoadDecision) {
                    current.awaitingLoadDecision = false
                    PasswordUiState.clearPending(webView)
                    val hasPasswordForm = parsed.forms.any { it.pwIdx >= 0 }
                    if (!hasPasswordForm)
                        showSavePrompt(webView, pending)
                }
            }
            updatePill(webView, current)
        }
    }

    private fun arm(webView: WebView, state: PasswordUiState.PageState, generation: Int) {
        if (state.armed)
            return
        state.armed = true
        val rid = nextRid++
        webView.evaluateJavascript(PasswordScripts.armScript(state.nonce, rid), EVAL_TIMEOUT_MS) { result ->
            val ok = if (!result.ok) false else try {
                val obj = JSONObject(result.value)
                obj.optInt("rid", -1) == rid && obj.optBoolean("armed", false)
            } catch (_: Exception) {
                false
            }
            if (!ok && state.generation == generation)
                state.armed = false
        }
    }

    private fun parseDetect(json: String, expectedRid: Int): DetectResult? {
        if (json.length > 64 * 1024)
            return null
        return try {
            val obj = JSONObject(json)
            if (obj.optInt("rid", -1) != expectedRid)
                return null
            if (obj.optString("error").isNotEmpty())
                return null
            val origin = obj.optString("origin")
            val formsJson = obj.optJSONArray("forms") ?: JSONArray()
            val forms = ArrayList<DetectedForm>(formsJson.length())
            for (i in 0 until formsJson.length()) {
                val f = formsJson.optJSONObject(i) ?: continue
                val kind = f.optString("kind")
                if (kind !in KINDS)
                    continue
                val actionOrigin = f.optString("actionOrigin").ifEmpty { origin }
                if (actionOrigin != origin)
                    continue
                val fieldsJson = f.optJSONArray("fields") ?: JSONArray()
                val fields = ArrayList<DetectedField>(fieldsJson.length())
                for (j in 0 until fieldsJson.length()) {
                    val fld = fieldsJson.optJSONObject(j) ?: continue
                    fields.add(
                        DetectedField(
                            index = fld.optInt("index", -1),
                            role = fld.optString("role"),
                            type = fld.optString("type"),
                            name = fld.optString("name"),
                            id = fld.optString("id"),
                            autocomplete = fld.optString("autocomplete"),
                            placeholder = fld.optString("placeholder"),
                        ),
                    )
                }
                forms.add(
                    DetectedForm(
                        kind = kind,
                        formIndex = f.optInt("formIndex", -1),
                        actionOrigin = actionOrigin,
                        userIdx = f.optInt("userIdx", -1),
                        pwIdx = f.optInt("pwIdx", -1),
                        newPwIdx = f.optInt("newPwIdx", -1),
                        confirmIdx = f.optInt("confirmIdx", -1),
                        fields = fields,
                        focused = f.optBoolean("focused", false),
                    ),
                )
            }
            DetectResult(origin, obj.optString("url"), obj.optString("title"), forms)
        } catch (_: Exception) {
            null
        }
    }

    // ---------------------------------------------------------------------------------------
    // Пилюля «🔑 Пароль» и FILL_JS
    // ---------------------------------------------------------------------------------------

    private fun updatePill(webView: WebView, state: PasswordUiState.PageState) {
        if (!resumed || webView !== activeWebView || activePrivate) {
            setSuggestion(null)
            return
        }
        if (!state.focusOnPassword || state.pillSuppressed) {
            setSuggestion(null)
            return
        }
        val origin = PasswordOrigins.httpsOrigin(state.origin)
        if (origin == null) {
            setSuggestion(null)
            return
        }
        // B8b: режим TenVault — пилюля для login-форм на https; записи спрашиваем у TenVault
        // только по тапу (подтверждение в TenVault, аренда 60 с). Генерация пароля в этом
        // режиме не предлагается: сохранять сгенерированный пароль в локальный vault нельзя.
        if (PasswordBackendPrefs.isTenVaultEnabled(activity)) {
            if (!TenVaultBackend.isAvailable(activity)) {
                setSuggestion(null)
                return
            }
            val tvLogin = state.forms.firstOrNull { it.focused && it.kind == "login" && it.pwIdx >= 0 }
                ?: state.forms.firstOrNull { it.kind == "login" && it.pwIdx >= 0 }
            if (tvLogin == null) {
                setSuggestion(null)
                return
            }
            setSuggestion(FillSuggestion(origin, emptyList(), tvLogin, tenvault = true))
            return
        }
        // PW-145: форма выбирается по фокусу (DETECT отдаёт focused для формы с активным
        // password-полем). Если фокус в снимке неизвестен (страница ещё не переDETECTилась) —
        // прежний приоритет: login-форма, иначе первая форма регистрации/смены пароля.
        val focusedLogin = state.forms.firstOrNull { it.focused && it.kind == "login" && it.pwIdx >= 0 }
        val focusedGen = state.forms.firstOrNull { it.focused && isGenerationForm(it) }
        val loginForm = focusedLogin ?: if (focusedGen == null) state.forms.firstOrNull { it.kind == "login" && it.pwIdx >= 0 } else null
        val genForm = focusedGen ?: if (loginForm == null) state.forms.firstOrNull { isGenerationForm(it) } else null
        if (genForm != null) {
            // PW-145: генерация не требует разблокированного vault и не зависит от сохранённых
            // записей; для login-форм эта ветка недостижима (там — только подстановка).
            setSuggestion(FillSuggestion(origin, emptyList(), genForm, generate = true))
            return
        }
        if (loginForm == null) {
            setSuggestion(null)
            return
        }
        val entries = PasswordSession.credentialsFor(origin)
        if (entries.isNotEmpty()) {
            setSuggestion(FillSuggestion(origin, entries, loginForm))
            return
        }
        // PW-142/143: сессия залочилась (idle/onStop), vault есть. Несекретный индекс подсказывает,
        // есть ли записи для этого origin: true — показываем пилюлю-приглашение; false — для
        // origin записей нет, прячем; null (legacy vault без индекса) — прежнее поведение hasVault().
        if (!PasswordSession.isUnlocked() && PasswordSession.hasVault()) {
            val indexed = PasswordSession.indexedOriginState(origin)
            if (indexed != false) {
                setSuggestion(FillSuggestion(origin, emptyList(), loginForm, locked = true))
                return
            }
        }
        setSuggestion(null)
    }

    private fun setSuggestion(value: FillSuggestion?) {
        suggestion = value
        try {
            onFillSuggestion?.invoke(value)
        } catch (_: Throwable) {
        }
    }

    /**
     * Тап по пилюле. Login-форма: шторка со списком логинов для точного origin; если сессия
     * залочена (PW-142), сначала BiometricPrompt через [PasswordSession.unlock] (idle-таймер на
     * паузе), затем шторка; подстановка — только по явному выбору логина.
     * PW-145: на форме регистрации/смены пароля (suggestion.generate) — сразу генерация пароля,
     * подстановка в новые password-поля и шторка «Пароль сгенерирован» (без vault и без промпта).
     */
    fun onFillPillClicked() {
        val webView = activeWebView ?: return
        if (activePrivate)
            return
        val current = suggestion ?: return
        if (activity.isFinishing || activity.isDestroyed)
            return
        if (current.generate) {
            startGeneration(webView, current)
            return
        }
        if (current.tenvault) {
            requestTenVaultLease(webView, current)
            return
        }
        if (current.locked || !PasswordSession.isUnlocked()) {
            unlockForFill(webView, current)
            return
        }
        showFillSheet(webView, current)
    }

    /** PW-142: разблокировка по тапу на пилюлю → шторка логинов → FILL. */
    private fun unlockForFill(webView: WebView, current: FillSuggestion) {
        if (fillUnlockInFlight)
            return
        val state = PasswordUiState.stateOrNull(webView) ?: return
        val origin = current.origin
        if (state.origin != origin || !state.focusOnPassword || state.pillSuppressed) {
            updatePill(webView, state)
            return
        }
        if (PasswordSession.isUnlocked()) {
            // Сессию уже открыли в другом месте (например, в «Паролях»): просто показываем список.
            val entries = PasswordSession.credentialsFor(origin)
            val form = state.forms.firstOrNull { it.kind == "login" && it.pwIdx >= 0 }
            if (entries.isNotEmpty() && form != null)
                showFillSheet(webView, FillSuggestion(origin, entries, form))
            else
                updatePill(webView, state)
            return
        }
        fillUnlockInFlight = true
        val generation = state.generation
        try {
            PasswordSession.unlock(activity) { result ->
                fillUnlockInFlight = false
                if (activity.isFinishing || activity.isDestroyed || webView !== activeWebView || activePrivate)
                    return@unlock
                val live = PasswordUiState.stateOrNull(webView)
                if (live == null || live !== state || live.generation != generation || live.origin != origin) {
                    // Пока шёл промпт, документ/вкладка сменились: список логинов не показываем,
                    // пилюлю пересчитает ближайший DETECT.
                    if (live != null) updatePill(webView, live) else setSuggestion(null)
                    return@unlock
                }
                result.fold(
                    onSuccess = {
                        val entries = PasswordSession.credentialsFor(origin)
                        val form = live.forms.firstOrNull { it.kind == "login" && it.pwIdx >= 0 }
                        if (entries.isNotEmpty() && form != null && live.focusOnPassword && !live.pillSuppressed) {
                            val fresh = FillSuggestion(origin, entries, form)
                            setSuggestion(fresh)
                            showFillSheet(webView, fresh)
                        } else {
                            // Записей для этого origin нет (или форма/фокус уже сменились) — прячем пилюлю.
                            updatePill(webView, live)
                        }
                    },
                    onFailure = { error ->
                        // Отмена промпта — молча: пилюля остаётся, можно повторить.
                        updatePill(webView, live)
                        if (error !is PasswordException.AuthCancelled &&
                            error !is PasswordException.Busy &&
                            error !is PasswordException.NotUnlocked
                        ) {
                            val text = error.message?.takeIf { it.isNotBlank() }
                            if (text != null)
                                Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        } catch (e: Exception) {
            fillUnlockInFlight = false
            Toast.makeText(activity, e.message ?: activity.getString(R.string.password_save_failed), Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------------------------------------------------------------------------------
    // B8b: TenVault — origin-аренда с подтверждением в TenVault (read-only fill)
    // ---------------------------------------------------------------------------------------

    /**
     * Тап по пилюле в режиме TenVault: запрашиваем у TenVault аренду строго для current.origin.
     * TenVault сам показывает подтверждение (точный сайт + найденные записи, FLAG_SECURE);
     * только после «Разрешить» приходит аренда на 60 с (не более 5 записей), проверенная
     * [TenVaultLeasePolicy]. Пароли не логируются, в Intent/настройки не пишутся.
     */
    private fun requestTenVaultLease(webView: WebView, current: FillSuggestion) {
        if (tenvaultLeaseInFlight)
            return
        val state = PasswordUiState.stateOrNull(webView) ?: return
        val origin = current.origin
        if (webView !== activeWebView || activePrivate)
            return
        if (state.origin != origin || !state.focusOnPassword || state.pillSuppressed) {
            updatePill(webView, state)
            return
        }
        if (!PasswordBackendPrefs.isTenVaultEnabled(activity)) {
            updatePill(webView, state)
            return
        }
        val form = state.forms.firstOrNull { it.focused && it.kind == "login" && it.pwIdx >= 0 }
            ?: state.forms.firstOrNull { it.kind == "login" && it.pwIdx >= 0 }
            ?: current.form
        val generation = state.generation
        releaseActiveLease()
        tenvaultLeaseInFlight = true
        val backend = TenVaultBackend(activity)
        try {
            backend.requestLease(activity, origin) { result ->
                tenvaultLeaseInFlight = false
                if (activity.isFinishing || activity.isDestroyed || webView !== activeWebView || activePrivate)
                    return@requestLease
                val live = PasswordUiState.stateOrNull(webView)
                if (live == null || live !== state || live.generation != generation || live.origin != origin) {
                    result.getOrNull()?.let { backend.releaseLease(it) }
                    if (live != null) updatePill(webView, live) else setSuggestion(null)
                    return@requestLease
                }
                result.fold(
                    onSuccess = { lease ->
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (!lease.isValidAt(now) || lease.origin != origin || lease.entries.isEmpty()) {
                            backend.releaseLease(lease)
                            Toast.makeText(activity, activity.getString(R.string.password_tenvault_expired), Toast.LENGTH_SHORT).show()
                            updatePill(webView, live)
                            return@fold
                        }
                        activeLease = lease
                        val fresh = FillSuggestion(origin, lease.entries, form, tenvault = true, lease = lease)
                        setSuggestion(fresh)
                        showFillSheet(webView, fresh)
                    },
                    onFailure = { error ->
                        updatePill(webView, live)
                        toastTenVaultFailure(error)
                    },
                )
            }
        } catch (_: Exception) {
            tenvaultLeaseInFlight = false
            Toast.makeText(activity, activity.getString(R.string.password_tenvault_unavailable), Toast.LENGTH_SHORT).show()
        }
    }

    /** B8b: понятные тосты об отказе TenVault; «Отклонить» — молча (как отмена промпта). */
    private fun toastTenVaultFailure(error: Throwable) {
        val failure = (error as? TenVaultBridgeException)?.failure
        val textRes = when (failure) {
            TenVaultBridgeFailure.DENIED -> null
            TenVaultBridgeFailure.EMPTY -> R.string.password_tenvault_empty
            TenVaultBridgeFailure.LOCKED -> R.string.password_tenvault_locked
            TenVaultBridgeFailure.NO_VAULT -> R.string.password_tenvault_no_vault
            TenVaultBridgeFailure.RATE_LIMITED -> R.string.password_tenvault_rate_limited
            TenVaultBridgeFailure.UNAVAILABLE -> R.string.password_tenvault_unavailable
            else -> R.string.password_tenvault_failed
        }
        if (textRes != null) {
            Toast.makeText(activity, activity.getString(textRes), Toast.LENGTH_SHORT).show()
        }
    }

    /** B8b: досрочно отозвать активную аренду (best-effort) и забыть ссылки на записи. */
    private fun releaseActiveLease() {
        val lease = activeLease ?: return
        activeLease = null
        try {
            TenVaultBackend(activity).releaseLease(lease)
        } catch (_: Exception) {
        }
    }

    private fun showFillSheet(webView: WebView, current: FillSuggestion) {
        // B8b: в режиме TenVault записи берутся из проверенной аренды, а не из локального vault.
        val entries = if (current.tenvault) current.lease?.entries.orEmpty() else PasswordSession.credentialsFor(current.origin)
        if (current.tenvault) {
            val lease = current.lease
            val now = android.os.SystemClock.elapsedRealtime()
            if (lease == null || lease !== activeLease || lease.origin != current.origin || !lease.isValidAt(now) || entries.isEmpty()) {
                releaseActiveLease()
                Toast.makeText(activity, activity.getString(R.string.password_tenvault_expired), Toast.LENGTH_SHORT).show()
                val st = PasswordUiState.stateOrNull(webView)
                if (st != null) updatePill(webView, st)
                return
            }
        }
        if (entries.isEmpty()) {
            setSuggestion(null)
            return
        }
        if (activity.isFinishing || activity.isDestroyed)
            return
        val items = entries.map { entry ->
            LucentDialogs.Item(
                title = entry.username.ifEmpty { "—" },
                subtitle = entry.origin,
                iconRes = R.drawable.ic_key,
            )
        } + LucentDialogs.Item(activity.getString(R.string.action_cancel), iconRes = R.drawable.ic_close)
        // PW-164: пока шторка выбора логина открыта, idle-lock не срабатывает; выбор/отмена
        // отпускают hold (и перезапускают 60 с), после чего можно подставлять пароль.
        val holdTag = beginSheetHold()
        try {
            LucentDialogs.sheet(
                activity,
                activity.getString(R.string.password_fill_title),
                items,
                onDismiss = { endSheetHold(holdTag) },
            ) { index ->
                endSheetHold(holdTag)
                if (index in entries.indices)
                    fill(webView, current, entries[index])
            }
        } catch (e: Exception) {
            endSheetHold(holdTag)
            throw e
        }
    }

    private fun fill(webView: WebView, current: FillSuggestion, entry: PasswordEntry) {
        val state = PasswordUiState.stateOrNull(webView) ?: return
        if (webView !== activeWebView || activePrivate)
            return
        if (state.origin != current.origin || entry.origin != current.origin)
            return
        if (current.tenvault) {
            // B8b: перед подстановкой ещё раз проверяем, что аренда жива (TTL 60 с), относится к
            // этому origin и что запись действительно пришла в этой аренде. Истекла/отозвана —
            // ничего не подставляем и просим запросить заново.
            val lease = current.lease
            val now = android.os.SystemClock.elapsedRealtime()
            val stillValid = lease != null && lease === activeLease && lease.origin == current.origin &&
                lease.isValidAt(now) &&
                lease.entries.any { it.id == entry.id && it.username == entry.username && it.password == entry.password }
            if (!stillValid) {
                releaseActiveLease()
                Toast.makeText(activity, activity.getString(R.string.password_tenvault_expired), Toast.LENGTH_SHORT).show()
                updatePill(webView, state)
                return
            }
        } else if (!PasswordSession.isUnlocked()) {
            // PW-164: пока шторка была открыта, сессию могли залочить (экран/фон/явный lock):
            // не подставляем пароль из снимка entries, а сразу показываем locked-приглашение.
            updatePill(webView, state)
            return
        }
        val payload = try {
            JSONObject()
                .put("origin", current.origin)
                .put("username", entry.username)
                .put("password", entry.password)
                .put("userIdx", current.form.userIdx)
                .put("pwIdx", current.form.pwIdx)
                .put("kind", current.form.kind)
                .toString()
        } catch (_: Exception) {
            return
        }
        val rid = nextRid++
        webView.evaluateJavascript(PasswordScripts.fillScript(rid, payload), EVAL_TIMEOUT_MS) { result ->
            if (webView !== activeWebView || activePrivate)
                return@evaluateJavascript
            val ok = if (!result.ok) false else try {
                val obj = JSONObject(result.value)
                obj.optInt("rid", -1) == rid && obj.optBoolean("ok", false)
            } catch (_: Exception) {
                false
            }
            if (ok) {
                // Подставили: прячем пилюлю до следующего явного фокуса на пароле.
                state.focusOnPassword = false
                state.pillSuppressed = true
                // B8b: секрет уже в полях формы — аренда больше не нужна, отзываем и забываем.
                if (current.tenvault) releaseActiveLease()
                updatePill(webView, state)
                Toast.makeText(activity, activity.getString(R.string.password_fill_done), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(activity, activity.getString(R.string.password_fill_failed), Toast.LENGTH_SHORT).show()
                state.focusOnPassword = false
                updatePill(webView, state)
                detect(webView, state, "after_fill_failed", allowBootstrap = state.origin.isEmpty())
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // PW-145 (M3): генератор паролей — «как в Chrome»
    // ---------------------------------------------------------------------------------------

    /**
     * Тап по пилюле «🔑 Сгенерировать пароль»: генерируем пароль (SecureRandom), подставляем его
     * только в новые password-поля формы (main + confirm; в change-форме — без текущего пароля)
     * через GEN_FILL_JS и показываем шторку «Пароль сгенерирован». Username не трогаем; submit не
     * жмём — пользователь сам заполняет остальное и отправляет форму, после чего штатный ARM
     * читает фактические value полей и предлагает «Сохранить пароль?».
     */
    private fun startGeneration(webView: WebView, current: FillSuggestion) {
        if (webView !== activeWebView || activePrivate)
            return
        if (activity.isFinishing || activity.isDestroyed)
            return
        val state = PasswordUiState.stateOrNull(webView) ?: return
        if (!current.generate || state.origin != current.origin || !state.focusOnPassword || state.pillSuppressed) {
            updatePill(webView, state)
            return
        }
        val form = pickGenerationForm(state.forms, current.form) ?: return
        val password = PasswordGenerator.generatePassword()
        fillGenerated(webView, current.origin, form, password, state.generation)
    }

    /**
     * Актуальная форма генерации из свежего DETECT (индексы могли сдвинуться после перерисовки);
     * если DETECT ещё не видел эту форму — прежний снимок из подсказки (JS всё равно проверит DOM).
     */
    private fun pickGenerationForm(forms: List<DetectedForm>, preferred: DetectedForm): DetectedForm? {
        if (preferred.formIndex >= 0) {
            val same = forms.firstOrNull { isGenerationForm(it) && it.formIndex == preferred.formIndex }
            if (same != null)
                return same
        }
        return preferred.takeIf { isGenerationForm(it) } ?: forms.firstOrNull { isGenerationForm(it) }
    }

    /**
     * Подставить [password] в новые password-поля формы [form] в документе [documentGeneration].
     * Возвращает false, если вкладка/документ/форма уже сменились и скрипт не запускался. Успех
     * подтверждается ответом GEN_FILL_JS (rid + ok) — только тогда показываем шторку с паролем.
     */
    private fun fillGenerated(
        webView: WebView,
        origin: String,
        form: DetectedForm,
        password: String,
        documentGeneration: Int,
    ): Boolean {
        if (webView !== activeWebView || activePrivate)
            return false
        if (activity.isFinishing || activity.isDestroyed)
            return false
        val state = PasswordUiState.stateOrNull(webView) ?: return false
        if (state.origin != origin || state.generation != documentGeneration)
            return false
        if (!isGenerationForm(form))
            return false
        // Основное поле — новый пароль (newPwIdx); для change это именно новый, не текущий.
        val target = if (form.newPwIdx >= 0) form.newPwIdx else form.pwIdx
        if (target < 0)
            return false
        val payload = try {
            JSONObject()
                .put("origin", origin)
                .put("password", password)
                .put("kind", form.kind)
                .put("pwIdx", target)
                .put("confirmIdx", form.confirmIdx)
                .put("currentIdx", if (form.kind == "change") form.pwIdx else -1)
                .put("formIndex", form.formIndex)
                .toString()
        } catch (_: Exception) {
            return false
        }
        val rid = nextRid++
        webView.evaluateJavascript(PasswordScripts.generateFillScript(rid, payload), EVAL_TIMEOUT_MS) { result ->
            if (webView !== activeWebView || activePrivate)
                return@evaluateJavascript
            val live = PasswordUiState.stateOrNull(webView) ?: return@evaluateJavascript
            if (live !== state || live.generation != documentGeneration || live.origin != origin)
                return@evaluateJavascript
            val ok = if (!result.ok) false else try {
                val obj = JSONObject(result.value)
                obj.optInt("rid", -1) == rid && obj.optBoolean("ok", false)
            } catch (_: Exception) {
                false
            }
            if (ok) {
                // Пароль уже в полях; показываем шторку с ним. Пилюлю не прячем: после «Готово»
                // она позволит сгенерировать другой пароль, не теряя фокус на поле.
                showGeneratedSheet(webView, origin, form, password, documentGeneration)
            } else {
                Toast.makeText(activity, activity.getString(R.string.password_fill_failed), Toast.LENGTH_SHORT).show()
                state.focusOnPassword = false
                updatePill(webView, state)
                detect(webView, state, "after_generate_failed", allowBootstrap = state.origin.isEmpty())
            }
        }
        return true
    }

    /**
     * Шторка «Пароль сгенерирован»: сам пароль (моноширинно, выделяемо), «Другой» — новый пароль
     * и повторная подстановка, «Скопировать» — в системный буфер + тост (шторка остаётся), «Готово»
     * — закрыть. Пароль живёт только в замыкании этой шторки и в value полей страницы; не логируется.
     */
    private fun showGeneratedSheet(
        webView: WebView,
        origin: String,
        form: DetectedForm,
        password: String,
        documentGeneration: Int,
    ) {
        if (activity.isFinishing || activity.isDestroyed)
            return
        val items = listOf(
            LucentDialogs.Item(title = activity.getString(R.string.password_generate_another), iconRes = R.drawable.ic_refresh, accent = true),
            LucentDialogs.Item(title = activity.getString(R.string.password_generate_copy), iconRes = R.drawable.ic_copy),
            LucentDialogs.Item(title = activity.getString(R.string.password_generate_done), iconRes = R.drawable.ic_check),
        )
        // PW-164: пока шторка с паролем открыта, idle-lock удерживается; «Скопировать»
        // переоткрывает её (release → hold заново), «Готово»/тап мимо окна — release и отсчёт 60 с.
        val holdTag = beginSheetHold()
        try {
            LucentDialogs.sheet(
                activity,
                activity.getString(R.string.password_generate_title),
                items,
                onDismiss = { endSheetHold(holdTag) },
                body = password,
                bodyMonospace = true,
            ) { index ->
                endSheetHold(holdTag)
                when (index) {
                    0 -> {
                        // «Другой»: тот же документ/форма, новый пароль и повторное заполнение.
                        val live = PasswordUiState.stateOrNull(webView)
                        if (webView !== activeWebView || activePrivate || live == null ||
                            live.origin != origin || live.generation != documentGeneration
                        ) {
                            Toast.makeText(activity, activity.getString(R.string.password_fill_failed), Toast.LENGTH_SHORT).show()
                            return@sheet
                        }
                        val fresh = pickGenerationForm(live.forms, form) ?: form
                        val next = PasswordGenerator.generatePassword()
                        if (!fillGenerated(webView, origin, fresh, next, documentGeneration))
                            Toast.makeText(activity, activity.getString(R.string.password_fill_failed), Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        copyGeneratedPassword(password)
                        // LucentDialogs закрывает шторку при выборе пункта — показываем её снова,
                        // чтобы пароль оставался на экране до «Готово» (как в Chrome).
                        showGeneratedSheet(webView, origin, form, password, documentGeneration)
                    }
                    // 2 = «Готово»: шторка уже закрыта выбором пункта.
                }
            }
        } catch (e: Exception) {
            endSheetHold(holdTag)
            throw e
        }
    }

    /** PW-145: «Скопировать» сгенерированный пароль в системный буфер обмена (API 30+). */
    private fun copyGeneratedPassword(password: String) {
        try {
            val manager = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (manager == null) {
                Toast.makeText(activity, activity.getString(R.string.password_generate_copy_failed), Toast.LENGTH_SHORT).show()
                return
            }
            val clip = ClipData.newPlainText("Limes", password)
            // Android 13+ (API 33): помечаем клип секретным, чтобы система не показывала пароль
            // в превью буфера. На API 30–32 extras игнорируется; setPrimaryClip доступен с API 11.
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                try {
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                } catch (_: Throwable) {
                }
            }
            manager.setPrimaryClip(clip)
            Toast.makeText(activity, activity.getString(R.string.password_generate_copied), Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
            Toast.makeText(activity, activity.getString(R.string.password_generate_copy_failed), Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------------------------------------------------------------------------------
    // События страницы через служебный prompt (native уже проверил префикс и nonce)
    // ---------------------------------------------------------------------------------------

    fun onPasswordEvent(webView: WebView, nonce: String, payload: String) {
        if (activePrivate || webView !== activeWebView)
            return
        val state = PasswordUiState.stateOrNull(webView) ?: return
        if (state.origin.isEmpty() || state.nonce.isEmpty() || nonce != state.nonce)
            return
        if (payload.isEmpty() || payload.length > PasswordUiState.MAX_PAYLOAD_CHARS)
            return
        val obj = try {
            JSONObject(payload)
        } catch (_: Exception) {
            return
        }
        when (obj.optString("t")) {
            "submit" -> handleSubmitEvent(webView, state, obj)
            "success" -> handleSuccessEvent(webView, state, obj)
        }
    }

    private fun handleSubmitEvent(webView: WebView, state: PasswordUiState.PageState, obj: JSONObject) {
        val origin = PasswordOrigins.httpsOrigin(obj.optString("origin")) ?: return
        if (origin != state.origin)
            return
        // B8b: в режиме TenVault локальный vault не используется для сохранения (read-only fill):
        // кандидата на сохранение не держим и шторку «Сохранить пароль?» не показываем.
        if (PasswordBackendPrefs.isTenVaultEnabled(activity)) return
        val kind = obj.optString("kind")
        if (kind !in KINDS)
            return
        val sid = obj.optString("sid")
        if (!SID_RE.matches(sid))
            return
        val username = obj.optString("username").trim()
        if (username.isEmpty() || username.length > PasswordUiState.MAX_USERNAME_CHARS || username.any { it.isISOControl() })
            return
        val password = obj.optString("password")
        if (password.isEmpty() || password.length > PasswordUiState.MAX_PASSWORD_CHARS)
            return
        val href = obj.optString("href")
        if (href.isEmpty() || href.length > 2048)
            return
        if (PasswordOrigins.httpsOrigin(href) != origin)
            return
        val title = obj.optString("title").takeIf { it.isNotBlank() }?.take(200)
        if (origin in BrowserPrefs.passwordNeverOrigins(activity)) {
            // «Никогда для сайта»: кандидатов не держим и не предлагаем.
            PasswordUiState.clearPending(webView)
            return
        }
        PasswordUiState.putPending(
            webView,
            PasswordUiState.PendingSave(
                sid = sid,
                origin = origin,
                href = href,
                title = title,
                kind = kind,
                username = username,
                password = password,
                createdAtMs = android.os.SystemClock.elapsedRealtime(),
            ),
        )
    }

    private fun handleSuccessEvent(webView: WebView, state: PasswordUiState.PageState, obj: JSONObject) {
        val pending = PasswordUiState.pendingFor(webView) ?: return
        val sid = obj.optString("sid")
        if (pending.sid != sid)
            return
        val origin = PasswordOrigins.httpsOrigin(obj.optString("origin")) ?: return
        if (origin != pending.origin || origin != state.origin)
            return
        // SPA сообщила об успехе: URL изменился без # или password-поля исчезли.
        PasswordUiState.clearPending(webView)
        showSavePrompt(webView, pending)
    }

    // ---------------------------------------------------------------------------------------
    // «Сохранить пароль?»
    // ---------------------------------------------------------------------------------------

    private fun showSavePrompt(webView: WebView, pending: PasswordUiState.PendingSave) {
        if (webView !== activeWebView || activePrivate)
            return
        if (PasswordBackendPrefs.isTenVaultEnabled(activity)) {
            PasswordUiState.clearPending(webView)
            return
        }
        if (activity.isFinishing || activity.isDestroyed)
            return
        val origin = PasswordOrigins.httpsOrigin(pending.origin) ?: return
        if (origin in BrowserPrefs.passwordNeverOrigins(activity))
            return
        if (pending.username.isEmpty() || pending.password.isEmpty())
            return
        val locked = !PasswordSession.isUnlocked()
        // PW-143 (B3): при locked расшифрованного списка нет; наличие записи для origin+username
        // берём из несекретного индекса (id/origin/username, без паролей). Совпадение пароля при
        // locked проверить нельзя, поэтому шторка показывается (как и раньше для locked).
        val existing = if (locked) null else PasswordSession.credentialsFor(origin).firstOrNull { it.username == pending.username }
        if (existing != null && existing.password == pending.password) {
            // Уже сохранено ровно это — молчим.
            return
        }
        val indexed = if (locked) PasswordSession.indexedEntryState(origin, pending.username) else null
        // true — запись уже есть → «Обновить пароль?». false/null (записи нет или legacy-индекс
        // ещё неизвестен) → «Сохранить пароль?»; точный тост всё равно возьмём из SaveOutcome.
        val isUpdate = existing != null || indexed == true
        val action = when {
            isUpdate -> activity.getString(R.string.password_update_action)
            locked -> activity.getString(R.string.password_save_unlock_action)
            else -> activity.getString(R.string.password_save_action)
        }
        val body = buildString {
            append(pending.origin)
            append('\n')
            append(activity.getString(R.string.password_save_account, pending.username))
            append('\n')
            append(activity.getString(R.string.password_save_hidden))
            if (locked) {
                append('\n')
                append(activity.getString(R.string.password_save_locked_note))
            }
        }
        val items = listOf(
            LucentDialogs.Item(title = action, iconRes = R.drawable.ic_key, accent = true),
            LucentDialogs.Item(title = activity.getString(R.string.password_save_not_now), iconRes = R.drawable.ic_close),
            LucentDialogs.Item(title = activity.getString(R.string.password_save_never), iconRes = R.drawable.ic_block),
        )
        val titleRes = if (isUpdate) R.string.password_update_title else R.string.password_save_title
        // PW-164: пока шторка «Сохранить/Обновить пароль?» открыта, idle-lock удерживается;
        // выбор пункта/закрытие мимо окна отпускают hold и заново запускают отсчёт 60 с.
        val holdTag = beginSheetHold()
        try {
            LucentDialogs.sheet(
                activity,
                activity.getString(titleRes),
                items,
                onDismiss = { endSheetHold(holdTag) },
                body = body,
            ) { index ->
                endSheetHold(holdTag)
                when (index) {
                    0 -> savePending(pending)
                    2 -> {
                        BrowserPrefs.addPasswordNeverOrigin(activity, origin)
                        Toast.makeText(activity, activity.getString(R.string.password_never_done), Toast.LENGTH_SHORT).show()
                    }
                    else -> Unit
                }
            }
        } catch (e: Exception) {
            endSheetHold(holdTag)
            throw e
        }
    }

    /**
     * Сохранить кандидата в vault через PasswordSession.add. Если сессия заблокирована —
     * сначала штатный unlock (BiometricPrompt / PIN) прямо из браузера; при отмене ничего не пишем.
     * PW-143: тост выбирается по фактическому исходу commit ([SaveOutcome.updated]), а не по
     * догадке до разблокировки: обновлена существующая запись → «Пароль обновлён», создана новая
     * → «Пароль сохранён».
     */
    private fun savePending(pending: PasswordUiState.PendingSave) {
        val origin = PasswordOrigins.httpsOrigin(pending.origin) ?: return
        PasswordSession.bind(activity)
        val perform = {
            try {
                PasswordSession.add(activity, origin, pending.username, pending.password, pending.title, pending.href) { result ->
                    if (result.isSuccess) {
                        val updated = result.getOrNull()?.updated == true
                        val text = if (updated) R.string.password_save_updated else R.string.password_save_done
                        Toast.makeText(activity, activity.getString(text), Toast.LENGTH_SHORT).show()
                    } else {
                        val error = result.exceptionOrNull()
                        if (error !is PasswordException.AuthCancelled)
                            Toast.makeText(activity, activity.getString(R.string.password_save_failed), Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                Toast.makeText(activity, activity.getString(R.string.password_save_failed), Toast.LENGTH_SHORT).show()
            }
        }
        if (PasswordSession.isUnlocked()) {
            perform()
            return
        }
        try {
            PasswordSession.unlock(activity) { result ->
                if (result.isSuccess) {
                    perform()
                } else {
                    val error = result.exceptionOrNull()
                    if (error !is PasswordException.AuthCancelled)
                        Toast.makeText(activity, activity.getString(R.string.password_save_failed), Toast.LENGTH_SHORT).show()
                }
            }
        } catch (_: Exception) {
            Toast.makeText(activity, activity.getString(R.string.password_save_failed), Toast.LENGTH_SHORT).show()
        }
    }
}
