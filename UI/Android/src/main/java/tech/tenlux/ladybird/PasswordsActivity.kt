/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.method.PasswordTransformationMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * PW-137 (M1) + PW-157 (M4): экран «Пароли» менеджера паролей.
 *
 * Умеет: разблокировать локальный vault (биометрия / PIN через платформенный BiometricPrompt),
 * показать список записей (origin, username, ••••), искать, добавить запись вручную,
 * открыть по тапу детали записи (origin, username, пароль скрыт/«Показать», даты),
 * отредактировать username/пароль, удалить запись / удалить всё, убрать origin из списка
 * «Никогда не предлагать для сайтов» (BrowserPrefs.passwordNeverOrigins), экспортировать
 * шифрованный JSON v1 (PBKDF2-HMAC-SHA256 210k → AES-256-GCM) или по явному подтверждению
 * открытый JSON v1 / CSV RFC 4180 через SAF (ACTION_CREATE_DOCUMENT) и импортировать JSON v1
 * (открытый или шифрованный — с вводом пароля экспорта) / CSV через SAF (ACTION_OPEN_DOCUMENT).
 *
 * Автозаполнение/сохранение со страниц и генератор пароля — в PasswordBridge/PasswordGenerator
 * (M2–M3); здесь только управление хранилищем, экспорт/импорт и список «никогда».
 *
 * Безопасность экрана: FLAG_SECURE (нет скриншотов/превью в Recents), вход только из
 * SettingsActivity (exported=false). Пароль показывается только в диалоге деталей по явному
 * тапу «Показать» (и в поле редактирования под маской); диалоги тоже FLAG_SECURE, не логируются.
 * Расшифрованные записи живут только в PasswordSession. Уход в фон / выключение экрана /
 * 60 секунд без действий → PasswordSession.lock() и возврат к экрану блокировки.
 * Исключение — открытый системный SAF-пикер (externalFlow): на это время onStop не блокирует
 * сессию, иначе экспорт/импорт не дожил бы до onActivityResult; idle-таймер и экран всё равно страхуют.
 * PW-142: возврат из «Паролей» в браузер по-прежнему блокирует сессию (onStop), это осознанная
 * защита; в браузере locked-сессию разблокирует тап по пилюле «🔑 Пароль» (PasswordBridge.unlockForFill).
 *
 * PW-164: idle-таймер — 60 с от последнего касания/ввода/возврата на экран, а не от unlock:
 * dispatchTouchEvent/dispatchKeyEvent/TextWatcher в полях и onResume зовут noteUserActivity().
 * Пока открыт диалог (детали/редактирование/добавление/пароль экспорта/импорта) или шторка
 * экспорта/подтверждения, а также пока идёт внешний SAF-флоу, idle-lock удерживается
 * (PasswordSession.holdIdle/releaseIdle); после закрытия/возврата отсчёт стартует заново.
 * onStop по-прежнему блокирует при реальном уходе (Home/фон/возврат), но не при SAF-пикере,
 * активном системном промпте и смене конфигурации; onActivityResult/onResume после SAF
 * перезапускают таймер и не дают сессии залочиться на возврате.
 */
class PasswordsActivity : Activity() {
    private val palette by lazy { ThemeHelper.palette(this) }

    private lateinit var content: LinearLayout
    private lateinit var lockAction: TextView
    private var listContainer: LinearLayout? = null
    private var searchInput: EditText? = null
    private var searchQuery: String = ""

    private var unlockInFlight = false
    private var promptActive = false
    private var externalFlow = false
    private var activityStopped = false
    private var lockError: PasswordException? = null
    private var pendingExportText: String? = null
    /** PW-163: открытый сейчас Lucent-диалог (детали/редактирование/пароль экспорта/импорта). */
    private var formDialog: Dialog? = null
    /** PW-157: фоновое шифрование экспорта (PBKDF2) уже идёт — второй запуск не нужен. */
    private var exportInFlight = false
    /** PW-157: открыт диалог пароля для импорта зашифрованного JSON (переживает onStart). */
    private var importPassphrasePending = false
    /** PW-164: теги активных удержаний idle на открытые шторки/подтверждения этого экрана. */
    private val sheetHoldTags = HashSet<String>()
    private var sheetHoldSeq = 0

    // Блокировка (idle/экран/кнопка) закрывает и открытый диалог: раскрытый пароль не должен
    // остаться на экране заблокированного хранилища.
    private val lockListener: () -> Unit = { dismissFormDialog(); dismissSheetForLock(); render() }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(ThemeHelper.wrap(LocaleHelper.wrap(newBase)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeHelper.themeRes(this))
        super.onCreate(savedInstanceState)
        // FLAG_SECURE: экран с паролями не попадает в скриншоты, запись экрана и превью Recents.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        ThemeHelper.applySystemBars(this)
        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
        }
        root.addView(buildTopBar())
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        PasswordSession.bind(this)
        render()
    }

    override fun onStart() {
        super.onStart()
        activityStopped = false
        PasswordSession.addListener(lockListener)
        // Вернулись на экран, а сессия уже заблокирована (onStop/экран/idle) — старые диалоги
        // (детали с показанным паролем, редактирование, пароль экспорта) закрываем. Если сессия
        // открыта (возврат из SAF/промпта) или это только что открытый в onActivityResult диалог
        // пароля импорта, его не трогаем: onActivityResult и onStart могут прийти в любом порядке.
        if (!PasswordSession.isUnlocked() && !importPassphrasePending) dismissFormDialog()
        render()
    }

    override fun onResume() {
        super.onResume()
        activityStopped = false
        // PW-164: возврат на экран (в т.ч. из SAF-пикера или после системного промпта) —
        // взаимодействие, отсчёт 60 с начинается заново. Если SAF ещё не вернул результат,
        // удержание externalFlow осталось, и таймер стартует сразу после onActivityResult.
        PasswordSession.noteUserActivity()
    }

    override fun onStop() {
        PasswordSession.removeListener(lockListener)
        activityStopped = true
        super.onStop()
        // Ушли из приложения / экран погас / вернулись в Настройки — забываем расшифрованные записи.
        // Во время системного SAF-пикера или промпта не блокируем: результат промпта/файла
        // обрабатывается в колбэке, который сам проверит activityStopped и заблокирует сессию.
        // PW-142: при возврате в браузер сессия остаётся locked намеренно — пилюля «🔑 Пароль»
        // умеет разблокировать её по тапу (BiometricPrompt), поэтому сценарий «Пароли → назад →
        // фокус на пароле → пилюля → разблокировка → список → подстановка» работает без послаблений.
        // PW-164: onStop бывает не только уходом в фон/Home, но и:
        //  - запуском системного SAF-пикера (externalFlow): ждём onActivityResult, не блокируем;
        //  - системным BiometricPrompt поверх экрана (promptActive): колбэк сам проверит
        //    activityStopped и залочит, если экран действительно ушёл;
        //  - пересозданием при смене конфигурации (isChangingConfigurations): это не уход.
        // В этих случаях idle-таймер уже на удержании и перезапустится на возврате.
        if (externalFlow || promptActive || isChangingConfigurations)
            return
        // Реальный уход в фон / Home / возврат в Настройки или браузер — блокируем как раньше.
        PasswordSession.lock()
        // onStop снял lockListener, поэтому lock() выше не закроет открытые диалоги/шторки;
        // делаем это здесь, чтобы раскрытый пароль не ждал возврата на экран.
        dismissFormDialog()
        dismissSheetForLock()
        importPassphrasePending = false
    }

    override fun onDestroy() {
        PasswordSession.removeListener(lockListener)
        if (isFinishing && !isChangingConfigurations)
            PasswordSession.lock()
        dismissFormDialog()
        dismissSheetForLock()
        releaseAllIdleHolds()
        pendingExportText = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------
    // PW-164: idle-таймер — 60 с от последнего касания/ввода; удержания на диалоги/шторки/SAF
    // ---------------------------------------------------------------------------------------

    /**
     * Любое касание экрана «Паролей» (тап, прокрутка, long-press) — взаимодействие:
     * перезапускаем отсчёт 60 с. Касания внутри AlertDialog приходят в окно диалога, а не сюда;
     * там таймер удерживается, пока диалог открыт, а ввод в поля ловит TextWatcher.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN ||
            ev.actionMasked == MotionEvent.ACTION_MOVE ||
            ev.actionMasked == MotionEvent.ACTION_UP
        ) {
            PasswordSession.noteUserActivity()
        }
        return super.dispatchTouchEvent(ev)
    }

    /** Аппаратные клавиши/навигация (в т.ч. ввод с физической клавиатуры) — тоже активность. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN)
            PasswordSession.noteUserActivity()
        return super.dispatchKeyEvent(event)
    }

    /** Тег удержания idle на конкретную открытую шторку/подтверждение (уникальный экземпляр). */
    private fun beginSheetHold(): String? {
        if (isFinishing || isDestroyed) return null
        val tag = "$HOLD_SHEET_PREFIX#${++sheetHoldSeq}"
        sheetHoldTags.add(tag)
        PasswordSession.holdIdle(tag)
        return tag
    }

    private fun endSheetHold(tag: String) {
        if (!sheetHoldTags.remove(tag)) return
        PasswordSession.releaseIdle(tag)
    }

    /** Снять все idle-удержания этого экрана (onDestroy): чужие удержания не трогаем. */
    private fun releaseAllIdleHolds() {
        PasswordSession.releaseIdle(HOLD_DIALOG)
        PasswordSession.releaseIdle(HOLD_EXTERNAL)
        PasswordSession.releaseIdle(HOLD_EXPORT)
        for (tag in sheetHoldTags.toList())
            PasswordSession.releaseIdle(tag)
        sheetHoldTags.clear()
    }

    /** Закрыть открытую шторку/подтверждение этого экрана (они — часть UI «Паролей»). */
    private fun dismissSheetForLock() {
        if (sheetHoldTags.isNotEmpty())
            LucentDialogs.dismissCurrent()
    }

    /**
     * PW-164: шторка/подтверждение «Паролей» — часть диалога с пользователем: пока она открыта,
     * idle-lock не срабатывает; после выбора или закрытия тапом мимо отсчёт 60 с стартует заново.
     */
    private fun guardedSheet(title: String?, items: List<LucentDialogs.Item>, body: String? = null, onPick: (Int) -> Unit) {
        val tag = beginSheetHold() ?: return
        var released = false
        fun release() {
            if (released) return
            released = true
            endSheetHold(tag)
        }
        try {
            LucentDialogs.sheet(this, title, items, onDismiss = { release() }, body = body) { index ->
                release()
                onPick(index)
            }
        } catch (e: Exception) {
            release()
            throw e
        }
    }

    /** PW-164: подтверждение в стиле LucentDialogs.confirm + удержание idle, пока оно открыто. */
    private fun guardedConfirm(title: String, message: String, positive: String, onPositive: () -> Unit) {
        guardedSheet(
            null,
            listOf(
                LucentDialogs.Item(title = title, subtitle = message, iconRes = R.drawable.ic_info),
                LucentDialogs.Item(title = positive, accent = true, iconRes = R.drawable.ic_check),
                LucentDialogs.Item(title = getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
        ) { index ->
            if (index == 1) onPositive()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Верхняя панель
    // ---------------------------------------------------------------------------------------

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(12), dp(8))
            setBackgroundColor(palette.bg)
        }
        bar.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_arrow_back)
                setColorFilter(palette.text)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                alpha = 0.9f
                contentDescription = getString(R.string.passwords_back)
                setOnClickListener { finish() }
            },
            LinearLayout.LayoutParams(dp(48), dp(48)),
        )
        bar.addView(
            TextView(this).apply {
                text = getString(R.string.passwords_title)
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        lockAction = TextView(this).apply {
            text = getString(R.string.passwords_action_lock)
            setTextColor(palette.accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), dp(8), dp(8), dp(8))
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener {
                PasswordSession.lock()
                render()
            }
        }
        bar.addView(lockAction)
        return bar
    }

    // ---------------------------------------------------------------------------------------
    // Рендер: LOCKED / UNLOCKED
    // ---------------------------------------------------------------------------------------

    private fun render() {
        if (isFinishing || isDestroyed) return
        if (!::content.isInitialized) return
        content.removeAllViews()
        listContainer = null
        searchInput = null
        val unlocked = PasswordSession.isUnlocked()
        lockAction.visibility = if (unlocked) View.VISIBLE else View.GONE
        if (unlocked) {
            lockError = null
            buildUnlockedUi()
        } else {
            searchQuery = ""
            buildLockedUi()
        }
    }

    private fun buildLockedUi() {
        val auth = PasswordSession.availableAuth()
        val vaultExists = PasswordSession.hasVault()
        val error = lockError

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }
        column.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_lock)
                setColorFilter(palette.accent)
                alpha = 0.9f
            },
            LinearLayout.LayoutParams(dp(44), dp(44)),
        )
        column.addView(
            styledText(getString(R.string.passwords_unlock_title), 20f, palette.text, bold = true, gravity = Gravity.CENTER)
                .apply { setPadding(0, dp(16), 0, 0) },
        )
        column.addView(
            styledText(getString(R.string.passwords_unlock_body), 14f, palette.dim, gravity = Gravity.CENTER)
                .apply { setPadding(0, dp(8), 0, 0); setLineSpacing(0f, 1.15f) },
        )
        if (error != null) {
            column.addView(
                styledText(errorText(error), 14f, palette.accent, gravity = Gravity.CENTER)
                    .apply { setPadding(0, dp(18), 0, 0); setLineSpacing(0f, 1.15f) },
            )
        }
        if (auth == null) {
            column.addView(
                styledText(getString(R.string.passwords_no_secure_lock), 14f, palette.dim, gravity = Gravity.CENTER)
                    .apply { setPadding(0, dp(20), 0, 0); setLineSpacing(0f, 1.15f) },
            )
        }
        // Терминальные ошибки (битый/более новый vault, аннулированный/пропавший ключ, нет
        // блокировки экрана) повторным промптом не лечатся: предлагаем только сброс/экспорт.
        val retryable = error == null ||
            error is PasswordException.AuthFailed ||
            error is PasswordException.AuthLockedOut ||
            error is PasswordException.KeyUnavailable ||
            error is PasswordException.VaultIo ||
            error is PasswordException.CryptoError
        if (auth != null && retryable) {
            val label = if (unlockInFlight) getString(R.string.passwords_unlocking) else unlockButtonLabel(auth)
            val button = buildPrimaryButton(label, iconRes = R.drawable.ic_lock, enabled = !unlockInFlight) { doUnlock() }
            column.addView(
                button,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(24)
                },
            )
        }
        if ((vaultExists || error != null) && !unlockInFlight) {
            val reset = buildTextButton(getString(R.string.passwords_reset), palette.accent) { confirmReset() }
            column.addView(
                reset,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(12)
                },
            )
        }
        content.addView(column, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Пустое хранилище (файла ещё нет) разблокируется без промпта: сразу показываем пустой список.
        if (!vaultExists && error == null && !unlockInFlight) {
            content.post {
                if (!isFinishing && !isDestroyed && !PasswordSession.isUnlocked() && lockError == null && !unlockInFlight)
                    doUnlock()
            }
        }
    }

    private fun unlockButtonLabel(auth: VaultAuth): String = when (auth) {
        VaultAuth.BIOMETRIC -> getString(R.string.passwords_unlock_bio)
        VaultAuth.CREDENTIAL -> getString(R.string.passwords_unlock_cred)
    }

    private fun doUnlock() {
        if (unlockInFlight) return
        if (PasswordSession.isUnlocked()) {
            render()
            return
        }
        unlockInFlight = true
        promptActive = true
        lockError = null
        render()
        PasswordSession.unlock(this) { result ->
            unlockInFlight = false
            promptActive = false
            result.fold(
                onSuccess = { lockError = null },
                onFailure = { error ->
                    lockError = when {
                        error is PasswordException.AuthCancelled || error is PasswordException.NotUnlocked -> null
                        error is PasswordException -> error
                        else -> PasswordException.CryptoError(error.message ?: error.javaClass.simpleName, error)
                    }
                },
            )
            if (activityStopped) PasswordSession.lock()
            render()
        }
    }

    private fun buildUnlockedUi() {
        val all = PasswordSession.entries()
        if (all.isNotEmpty()) {
            val field = EditText(this).apply {
                hint = getString(R.string.passwords_search_hint)
                setHintTextColor(palette.dim)
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                imeOptions = EditorInfo.IME_ACTION_SEARCH
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(palette.sheet)
                    setStroke(dp(1), palette.line)
                }
                setPadding(dp(14), dp(12), dp(14), dp(12))
                contentDescription = getString(R.string.passwords_search_hint)
                setText(searchQuery)
                setSelection(text.length)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        searchQuery = s?.toString().orEmpty()
                        PasswordSession.touch()
                        refreshEntries()
                    }
                })
                setOnEditorActionListener { _, actionId, _ ->
                    if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                        hideKeyboard()
                        true
                    } else {
                        false
                    }
                }
            }
            searchInput = field
            content.addView(
                field,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(dp(16), dp(2), dp(16), dp(6))
                },
            )
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(6), dp(16), dp(8))
        }
        actions.addView(
            buildPrimaryButton(getString(R.string.passwords_action_add)) { showAddDialog() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) },
        )
        actions.addView(
            buildSecondaryButton(getString(R.string.passwords_action_export), iconRes = R.drawable.ic_upload, enabled = all.isNotEmpty()) { showExportSheet() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) },
        )
        actions.addView(
            buildSecondaryButton(getString(R.string.passwords_action_import), iconRes = R.drawable.ic_download) { launchImportPicker() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        content.addView(actions)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(28))
        }
        listContainer = container
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(container, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        content.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        refreshEntries()
    }

    private fun refreshEntries() {
        val container = listContainer ?: return
        if (isFinishing || isDestroyed) return
        container.removeAllViews()
        val all = PasswordSession.entries()
        if (all.isEmpty()) {
            container.addView(buildEmptyState(getString(R.string.passwords_empty_title), getString(R.string.passwords_empty_body), R.drawable.ic_key))
        } else {
            val visible = PasswordSession.search(searchQuery)
            if (visible.isEmpty()) {
                container.addView(buildEmptyState(getString(R.string.passwords_search_empty), getString(R.string.passwords_search_empty_body), R.drawable.ic_search))
            } else {
                for (entry in visible)
                    container.addView(buildEntryCard(entry))
            }
            container.addView(buildDeleteAllRow())
        }
        // PW-157: «Никогда не предлагать для сайтов» — независимо от того, есть ли записи и поиск.
        container.addView(buildNeverOriginsSection())
    }

    // ---------------------------------------------------------------------------------------
    // Список: карточки/пустые состояния
    // ---------------------------------------------------------------------------------------

    private fun buildEntryCard(entry: PasswordEntry): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            setPadding(dp(14), dp(12), dp(8), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.passwords_entry_cd, entry.origin, entry.username)
            setOnClickListener { showEntryDetails(entry) }
        }
        card.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_key)
                setColorFilter(palette.accent)
                alpha = 0.9f
            },
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(12) },
        )
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(
            TextView(this).apply {
                text = entry.origin
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
        )
        if (!entry.title.isNullOrEmpty()) {
            texts.addView(
                TextView(this).apply {
                    text = entry.title
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(0, dp(2), 0, 0)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
            )
        }
        texts.addView(
            TextView(this).apply {
                text = "${entry.username}   $MASK"
                setTextColor(palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, dp(4), 0, 0)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
        )
        card.addView(texts)
        // Шеврон — подсказка, что тап по карточке открывает детали (удаление остаётся отдельной кнопкой).
        card.addView(
            TextView(this).apply {
                text = "›"
                setTextColor(palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setPadding(dp(8), 0, dp(2), 0)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
        )
        card.addView(
            TextView(this).apply {
                text = getString(R.string.action_delete)
                setTextColor(palette.accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(10), dp(12), dp(10), dp(12))
                isClickable = true
                isFocusable = true
                contentDescription = getString(R.string.passwords_delete_cd, entry.origin, entry.username)
                setOnClickListener { confirmDelete(entry) }
            },
        )
        return card
    }

    private fun buildEmptyState(title: String, body: String, iconRes: Int): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(56), dp(24), dp(24))
            addView(
                ImageView(this@PasswordsActivity).apply {
                    setImageResource(iconRes)
                    setColorFilter(palette.dim)
                    alpha = 0.7f
                },
                LinearLayout.LayoutParams(dp(40), dp(40)),
            )
            addView(
                TextView(this@PasswordsActivity).apply {
                    text = title
                    setTextColor(palette.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(14), 0, 0)
                },
            )
            addView(
                TextView(this@PasswordsActivity).apply {
                    text = body
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, 0)
                    setLineSpacing(0f, 1.15f)
                },
            )
        }

    private fun buildDeleteAllRow(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.passwords_action_delete_all)
            setOnClickListener { confirmDeleteAll() }
            addView(
                TextView(this@PasswordsActivity).apply {
                    text = getString(R.string.passwords_action_delete_all)
                    setTextColor(palette.accent)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                },
            )
            addView(
                TextView(this@PasswordsActivity).apply {
                    text = getString(R.string.passwords_delete_all_sub)
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(0, dp(4), 0, 0)
                },
            )
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
                bottomMargin = dp(10)
            }
        }

    // ---------------------------------------------------------------------------------------
    // PW-157: «Никогда не предлагать для сайтов» (BrowserPrefs.password_never_origins)
    // ---------------------------------------------------------------------------------------

    private fun buildNeverOriginsSection(): LinearLayout {
        val origins = BrowserPrefs.passwordNeverOrigins(this).sorted()
        val section = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, dp(4))
        }
        section.addView(
            TextView(this).apply {
                text = getString(R.string.passwords_never_title)
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            },
        )
        section.addView(
            TextView(this).apply {
                text = getString(R.string.passwords_never_sub)
                setTextColor(palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(0, dp(4), 0, dp(8))
                setLineSpacing(0f, 1.15f)
            },
        )
        if (origins.isEmpty()) {
            section.addView(
                TextView(this).apply {
                    text = getString(R.string.passwords_never_empty)
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(0, dp(2), 0, dp(6))
                    setLineSpacing(0f, 1.15f)
                },
            )
        } else {
            for (origin in origins)
                section.addView(buildNeverOriginRow(origin))
        }
        return section
    }

    private fun buildNeverOriginRow(origin: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            setPadding(dp(12), dp(8), dp(6), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
            addView(
                ImageView(this@PasswordsActivity).apply {
                    setImageResource(R.drawable.ic_block)
                    setColorFilter(palette.dim)
                    alpha = 0.9f
                },
                LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(10) },
            )
            addView(
                TextView(this@PasswordsActivity).apply {
                    text = origin
                    setTextColor(palette.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                },
            )
            addView(
                TextView(this@PasswordsActivity).apply {
                    text = getString(R.string.passwords_never_remove)
                    setTextColor(palette.accent)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    isClickable = true
                    isFocusable = true
                    contentDescription = getString(R.string.passwords_never_remove_cd, origin)
                    setOnClickListener { removeNeverOrigin(origin) }
                },
            )
        }

    /**
     * Убирает origin из «Никогда не предлагать» (только BrowserPrefs, vault не меняется и
     * биометрия не запрашивается). После этого браузер снова может предлагать сайт.
     */
    private fun removeNeverOrigin(origin: String) {
        PasswordSession.touch()
        val removed = BrowserPrefs.removePasswordNeverOrigin(this, origin)
        if (removed) {
            toast(getString(R.string.passwords_never_removed, origin))
            refreshEntries()
        }
    }

    // ---------------------------------------------------------------------------------------
    // PW-157: детали записи (показ пароля), редактирование username/пароля
    // ---------------------------------------------------------------------------------------

    // ---------------------------------------------------------------------------------------
    // PW-163: диалоги паролей в стиле Lucent — непрозрачная карточка + затемнение
    // ---------------------------------------------------------------------------------------

    /** Кнопка в подвале Lucent-диалога: подпись, акцентная ли, обработчик (диалог нужен для dismiss). */
    private data class FormAction(val label: String, val accent: Boolean, val onClick: (Dialog) -> Unit)

    /**
     * PW-163: раньше диалоги строились через AlertDialog.Builder(this, sheetThemeRes): у темы
     * «шторки» прозрачный windowBackground, поэтому AlertDialog оставался без подложки и текст
     * рисовался поверх списка. Теперь окно собирается вручную, как LucentDialogs.sheet/colorPicker:
     * Dialog со sheet-темой, непрозрачная скруглённая карточка palette.sheet + обводка palette.line,
     * заголовок, прокручиваемое содержимое и ряд кнопок. Прозрачно только окно снаружи карточки
     * (видно затемнённый список, dim 0.6); FLAG_SECURE вешает showFormDialog на окно диалога.
     */
    private fun createLucentFormDialog(
        title: String,
        content: View,
        actions: List<FormAction>,
        maxContentHeightFraction: Float = 0.38f,
    ): Dialog {
        val dialog = Dialog(this, ThemeHelper.sheetThemeRes(this))
        // PASSFIX (29.12.2026): «Сохранить»/«Отмена» пропадали при выезде клавиатуры.
        //
        // Раньше окно диалога было фиксированной высоты (root + 20dp) с gravity=BOTTOM и
        // SOFT_INPUT_ADJUST_PAN; при фокусе в поле старый фокус-пан ставил gravity=TOP, а клавиатура
        // всё равно перекрывала нижний ряд кнопок (особенно в «Новой записи» с 5 полями).
        //
        // Теперь окно диалога — полноэкранное и прозрачное (карточка по-прежнему одна, снизу,
        // скруглённая, с затемнением 0.6). Высоту доступной области задаёт IME-инсет:
        // OnApplyWindowInsetsListener на контейнере ставит padding = 10dp + max(systemBars, IME).
        // Карточка прижата к низу этого контейнера, поэтому её нижний ряд кнопок ВСЕГДА выше
        // клавиатуры, а ScrollView (см. onMeasure ниже) сжимается под остаток высоты и
        // прокручивает поля; заголовок остаётся на месте. Без клавиатуры всё как раньше
        // (padding = 10dp + системные бары, высота содержимого ограничена maxContentHeightFraction).
        val container = FrameLayout(this).apply {
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            setPadding(dp(18), dp(14), dp(18), dp(8))
        }
        val titleView = TextView(this).apply {
            text = title
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, dp(2), 0, dp(8))
        }
        card.addView(titleView)
        // Кнопки строим до ScrollView: их measuredHeight нужен в onMeasure скролла.
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        for (action in actions) {
            buttons.addView(
                TextView(this).apply {
                    text = action.label
                    setTextColor(if (action.accent) palette.accent else palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    setPadding(dp(8), dp(12), dp(8), dp(12))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { action.onClick(dialog) }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
        // Содержимое скроллится, если не влезает. Предел высоты — min(доля экрана,
        // доступная высота над клавиатурой минус заголовок/кнопки/паддинги карточки):
        // так карточка целиком помещается в видимую область, а поля прокручиваются.
        val scroll = object : ScrollView(this@PasswordsActivity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val screenH = resources.displayMetrics.heightPixels
                val fractionLimit = (screenH * maxContentHeightFraction).toInt()
                val available = if (container.height > 0)
                    container.height - container.paddingTop - container.paddingBottom
                else
                    screenH - dp(20)
                val fixed = titleView.measuredHeight + buttons.measuredHeight +
                    card.paddingTop + card.paddingBottom + dp(2)
                val dynamicLimit = (available - fixed).coerceAtLeast(dp(64))
                val limit = minOf(fractionLimit, dynamicLimit)
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST))
            }
        }
        scroll.addView(content, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        container.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ),
        )
        dialog.setContentView(container)
        // Только кнопки/Back/блокировка: случайный тап по затемнению не должен терять введённое.
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.let { window ->
            // Снаружи карточки окно прозрачное (видно затемнённый список), сама карточка непрозрачная.
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            window.setDimAmount(0.6f)
            // Окно не ресайзит и не панорамирует себя само: доступную область считаем по
            // IME-инсету (ниже), поэтому кнопки не уезжают за клавиатуру и не зависят от
            // размера/позиции окна. Фокус в поле клавиатуру по-прежнему открывает штатно.
            window.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED,
            )
            window.setDecorFitsSystemWindows(false)
            container.setOnApplyWindowInsetsListener { v, insets ->
                // Объединение типов даёт max по каждой стороне: снизу — max(nav bar, IME).
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
                val left = dp(10) + bars.left
                val top = dp(10) + bars.top
                val right = dp(10) + bars.right
                val bottom = dp(10) + bars.bottom
                if (v.paddingLeft != left || v.paddingTop != top || v.paddingRight != right || v.paddingBottom != bottom) {
                    v.setPadding(left, top, right, bottom)
                    // Пересчитать высоту скролла под новую доступную область (карточка — заново).
                    v.requestLayout()
                }
                insets
            }
            container.post { container.requestApplyInsets() }
        }
        return dialog
    }

    private fun showFormDialog(dialog: Dialog) {
        if (isFinishing || isDestroyed) return
        formDialog?.dismiss()
        formDialog = dialog
        // PW-164: пока открыт диалог (детали/редактирование/добавление/пароль экспорта/импорта),
        // idle-lock не срабатывает; закрытие диалога (в т.ч. из lockListener/onStop) отпускает hold.
        PasswordSession.holdIdle(HOLD_DIALOG)
        dialog.setOnDismissListener {
            if (formDialog === dialog) formDialog = null
            PasswordSession.releaseIdle(HOLD_DIALOG)
        }
        // Диалог — отдельное окно: FLAG_SECURE с окна Activity на него не переносится,
        // а в деталях/редактировании/вводе пароля экспорта бывают секреты. Закрываем и его.
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
    }

    private fun dismissFormDialog() {
        val dialog = formDialog ?: return
        formDialog = null
        try {
            dialog.dismiss()
        } catch (_: Exception) {
        }
        // Страховка на случай, если onDismiss не пришёл (исключение/уже закрыт): release идемпотентен.
        PasswordSession.releaseIdle(HOLD_DIALOG)
    }

    private fun addDetailRow(parent: LinearLayout, label: String, value: String, selectable: Boolean = false): TextView {
        parent.addView(
            TextView(this).apply {
                text = label
                setTextColor(palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(10), 0, dp(2))
            },
        )
        val content = TextView(this).apply {
            text = value
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            if (selectable) setTextIsSelectable(true)
            setLineSpacing(0f, 1.1f)
        }
        parent.addView(content)
        return content
    }

    private fun formatTimestamp(millis: Long): String {
        if (millis <= 0L) return "—"
        return try {
            SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(millis))
        } catch (_: Exception) {
            "—"
        }
    }

    /**
     * Детали записи по тапу на карточке: origin, title/url (если есть), username, пароль
     * (по умолчанию ••••••••, «Показать»/«Скрыть» — только по явному тапу), даты создания и
     * изменения. Отсюда же — «Редактировать» (username/пароль) и «Удалить» (с подтверждением).
     * Диалог закрывается при блокировке (lockListener/onStop → dismissFormDialog), чтобы
     * раскрытый пароль не остался на экране после lock().
     */
    private fun showEntryDetails(entry: PasswordEntry) {
        if (!PasswordSession.isUnlocked()) {
            render()
            return
        }
        val fresh = PasswordSession.entries().firstOrNull { it.id == entry.id }
        if (fresh == null) {
            render()
            return
        }
        PasswordSession.touch()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(4))
        }
        addDetailRow(column, getString(R.string.passwords_detail_origin), fresh.origin, selectable = true)
        if (!fresh.title.isNullOrEmpty())
            addDetailRow(column, getString(R.string.passwords_detail_title_label), fresh.title)
        if (!fresh.url.isNullOrEmpty())
            addDetailRow(column, getString(R.string.passwords_detail_url), fresh.url, selectable = true)
        addDetailRow(column, getString(R.string.passwords_field_username), fresh.username)
        // Пароль: по умолчанию скрыт; «Показать»/«Скрыть» — только по явному тапу.
        column.addView(
            TextView(this).apply {
                text = getString(R.string.passwords_field_password)
                setTextColor(palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(10), 0, dp(2))
            },
        )
        val passwordRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val passwordValue = TextView(this).apply {
            text = PASSWORD_MASK
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        var revealed = false
        val toggle = TextView(this).apply {
            text = getString(R.string.passwords_show)
            setTextColor(palette.accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), dp(8), dp(4), dp(8))
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.passwords_show)
        }
        toggle.setOnClickListener {
            PasswordSession.touch()
            revealed = !revealed
            passwordValue.text = if (revealed) fresh.password else PASSWORD_MASK
            passwordValue.setTextIsSelectable(revealed)
            val label = getString(if (revealed) R.string.passwords_hide else R.string.passwords_show)
            toggle.text = label
            toggle.contentDescription = label
        }
        passwordRow.addView(passwordValue)
        passwordRow.addView(toggle)
        column.addView(passwordRow)
        addDetailRow(column, getString(R.string.passwords_detail_created), formatTimestamp(fresh.createdAt))
        addDetailRow(column, getString(R.string.passwords_detail_updated), formatTimestamp(fresh.updatedAt))
        val dialog = createLucentFormDialog(
            title = getString(R.string.passwords_detail_title),
            content = column,
            actions = listOf(
                // [Удалить] [Закрыть] [Редактировать]
                FormAction(getString(R.string.action_delete), true) { d ->
                    d.dismiss()
                    confirmDelete(fresh)
                },
                FormAction(getString(R.string.action_close), false) { d -> d.dismiss() },
                FormAction(getString(R.string.passwords_edit), true) { d ->
                    d.dismiss()
                    showEditDialog(fresh)
                },
            ),
            // Детали без клавиатуры: показываем максимум строк, длинное прокручивается.
            maxContentHeightFraction = 0.68f,
        )
        showFormDialog(dialog)
    }

    /** PW-157: редактирование username/пароля записи (origin/title/url сохраняются как были). */
    private fun showEditDialog(entry: PasswordEntry) {
        if (!PasswordSession.isUnlocked()) {
            render()
            return
        }
        val fresh = PasswordSession.entries().firstOrNull { it.id == entry.id }
        if (fresh == null) {
            render()
            return
        }
        PasswordSession.touch()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(4))
        }
        column.addView(styledText(fresh.origin, 14f, palette.dim).apply { setPadding(0, dp(4), 0, dp(2)) })
        val userInput = buildDialogField(
            column,
            getString(R.string.passwords_field_username),
            "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )
        userInput.setText(fresh.username)
        userInput.setSelection(userInput.text.length)
        val passwordInput = buildDialogField(
            column,
            getString(R.string.passwords_field_password),
            "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            maskToggle = true,
        )
        passwordInput.setText(fresh.password)
        passwordInput.setSelection(passwordInput.text.length)
        val dialog = createLucentFormDialog(
            title = getString(R.string.passwords_edit_title),
            content = column,
            actions = listOf(
                FormAction(getString(R.string.action_cancel), false) { d -> d.dismiss() },
                FormAction(getString(R.string.passwords_save), true) { d ->
                    val username = userInput.text?.toString()?.trim().orEmpty()
                    val password = passwordInput.text?.toString().orEmpty()
                    when {
                        username.isEmpty() -> {
                            toast(getString(R.string.passwords_need_username))
                            userInput.requestFocus()
                        }
                        password.isEmpty() -> {
                            toast(getString(R.string.passwords_need_password))
                            passwordInput.requestFocus()
                        }
                        else -> {
                            val updated = fresh.copy(username = username, password = password)
                            d.dismiss()
                            saveEditedEntry(updated)
                        }
                    }
                },
            ),
        )
        showFormDialog(dialog)
    }

    /** Сохранение правки: PasswordSession.update (перешифрование + запись; отмена промпта — без изменений). */
    private fun saveEditedEntry(entry: PasswordEntry) {
        if (promptActive) return
        promptActive = true
        PasswordSession.update(this, entry) { result ->
            promptActive = false
            result.fold(
                onSuccess = {
                    toast(getString(R.string.passwords_entry_updated))
                    if (activityStopped) PasswordSession.lock()
                    render()
                },
                onFailure = { error -> handleOperationError(error) },
            )
        }
    }

    // ---------------------------------------------------------------------------------------
    // Удаление
    // ---------------------------------------------------------------------------------------

    private fun confirmDelete(entry: PasswordEntry) {
        guardedConfirm(
            getString(R.string.passwords_delete_title),
            getString(R.string.passwords_delete_message, entry.origin, entry.username),
            getString(R.string.action_delete),
        ) { deleteEntry(entry) }
    }

    private fun deleteEntry(entry: PasswordEntry) {
        if (promptActive) return
        promptActive = true
        PasswordSession.delete(this, entry.id) { result ->
            promptActive = false
            result.fold(
                onSuccess = {
                    toast(getString(R.string.passwords_entry_deleted))
                    if (activityStopped) PasswordSession.lock()
                    render()
                },
                onFailure = { error -> handleOperationError(error) },
            )
        }
    }

    private fun confirmDeleteAll() {
        guardedConfirm(
            getString(R.string.passwords_delete_all_title),
            getString(R.string.passwords_delete_all_message),
            getString(R.string.passwords_action_delete_all),
        ) { deleteAll() }
    }

    private fun deleteAll() {
        if (promptActive) return
        promptActive = true
        PasswordSession.deleteAll(this) { result ->
            promptActive = false
            result.fold(
                onSuccess = {
                    toast(getString(R.string.passwords_all_deleted))
                    searchQuery = ""
                    if (activityStopped) PasswordSession.lock()
                    render()
                },
                onFailure = { error -> handleOperationError(error) },
            )
        }
    }

    // ---------------------------------------------------------------------------------------
    // Добавление записи
    // ---------------------------------------------------------------------------------------

    private fun showAddDialog() {
        if (!PasswordSession.isUnlocked()) {
            render()
            return
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(4))
        }
        val originInput = buildDialogField(
            column,
            getString(R.string.passwords_field_origin),
            "https://example.com",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
        )
        val userInput = buildDialogField(
            column,
            getString(R.string.passwords_field_username),
            "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )
        val passwordInput = buildDialogField(
            column,
            getString(R.string.passwords_field_password),
            "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            maskToggle = true,
        )
        val titleInput = buildDialogField(
            column,
            getString(R.string.passwords_field_title),
            "",
            InputType.TYPE_CLASS_TEXT,
        )
        val urlInput = buildDialogField(
            column,
            getString(R.string.passwords_field_url),
            "https://example.com/login",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
        )
        val dialog = createLucentFormDialog(
            title = getString(R.string.passwords_add_title),
            content = column,
            actions = listOf(
                FormAction(getString(R.string.action_cancel), false) { d -> d.dismiss() },
                FormAction(getString(R.string.passwords_save), true) { d ->
                    val origin = originInput.text?.toString()?.trim().orEmpty()
                    val canonical = PasswordOrigins.httpsOrigin(origin)
                    val username = userInput.text?.toString()?.trim().orEmpty()
                    val password = passwordInput.text?.toString().orEmpty()
                    val title = titleInput.text?.toString()?.trim()
                    val url = urlInput.text?.toString()?.trim()
                    when {
                        canonical == null -> {
                            toast(getString(R.string.passwords_invalid_origin))
                            originInput.requestFocus()
                        }
                        username.isEmpty() -> {
                            toast(getString(R.string.passwords_need_username))
                            userInput.requestFocus()
                        }
                        password.isEmpty() -> {
                            toast(getString(R.string.passwords_need_password))
                            passwordInput.requestFocus()
                        }
                        !url.isNullOrEmpty() && !isHttpUrl(url) -> {
                            toast(getString(R.string.passwords_invalid_url))
                            urlInput.requestFocus()
                        }
                        else -> {
                            d.dismiss()
                            saveNewEntry(canonical, username, password, title, url)
                        }
                    }
                }
            ),
        )
        showFormDialog(dialog)
    }

    /**
     * Поле формы с подписью. [maskToggle] = true (PW-163) — у поля пароля справа в строке
     * подписи кнопка «Показать»/«Скрыть»; по умолчанию значение замаскировано.
     */
    private fun buildDialogField(
        parent: LinearLayout,
        label: String,
        placeholder: String,
        inputType: Int,
        maskToggle: Boolean = false,
    ): EditText {
        var toggle: TextView? = null
        if (maskToggle) {
            val labelRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(2))
            }
            labelRow.addView(
                TextView(this).apply {
                    text = label
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                },
            )
            val toggleButton = TextView(this).apply {
                text = getString(R.string.passwords_show)
                setTextColor(palette.accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(10), dp(4), dp(2), dp(4))
                isClickable = true
                isFocusable = true
                contentDescription = text
            }
            toggle = toggleButton
            labelRow.addView(toggleButton)
            parent.addView(labelRow)
        } else {
            parent.addView(
                TextView(this).apply {
                    text = label
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPadding(0, dp(10), 0, dp(4))
                },
            )
        }
        val input = EditText(this).apply {
            hint = placeholder
            setHintTextColor(palette.dim)
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            // PW-163: порядок важен. setSingleLine() ставит SingleLineTransformationMethod и
            // затирает маску, если inputType задан раньше: пароль показывался открытым текстом.
            isSingleLine = true
            this.inputType = inputType
            imeOptions = EditorInfo.IME_ACTION_NEXT
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(palette.field)
                setStroke(dp(1), palette.line)
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            // PW-164: каждый ввод в поле любого диалога (добавление/редактирование/пароль
            // экспорта/импорта) — взаимодействие: в дополнение к удержанию, пока диалог открыт,
            // перезапускаем отсчёт 60 с (ввод с клавиатуры не приходит в dispatchKeyEvent).
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    PasswordSession.noteUserActivity()
                }
            })
        }
        // Парольные поля маскируем явно (и после isSingleLine), чтобы маска не зависела от
        // порядка вызовов и поведения конкретной версии/прошивки.
        if (isMaskedPasswordInputType(inputType))
            input.transformationMethod = PasswordTransformationMethod.getInstance()
        parent.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val button = toggle
        if (button != null) {
            var masked = true
            button.setOnClickListener {
                PasswordSession.touch()
                masked = !masked
                input.transformationMethod = if (masked) PasswordTransformationMethod.getInstance() else null
                val labelText = getString(if (masked) R.string.passwords_show else R.string.passwords_hide)
                button.text = labelText
                button.contentDescription = labelText
            }
        }
        return input
    }

    /** Варианты TYPE_CLASS_TEXT, которые Android маскирует (пароль/пароль веб-формы). */
    private fun isMaskedPasswordInputType(inputType: Int): Boolean {
        if ((inputType and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT)
            return false
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
    }

    private fun saveNewEntry(origin: String, username: String, password: String, title: String?, url: String?) {
        if (promptActive) return
        promptActive = true
        PasswordSession.add(this, origin, username, password, title, url) { result ->
            promptActive = false
            result.fold(
                onSuccess = {
                    toast(getString(R.string.passwords_entry_added))
                    if (activityStopped) PasswordSession.lock()
                    render()
                },
                onFailure = { error -> handleOperationError(error) },
            )
        }
    }

    private fun isHttpUrl(text: String): Boolean {
        if (text.length > 2048) return false
        val uri = try {
            URI(text)
        } catch (_: Exception) {
            return false
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrEmpty()
    }

    // ---------------------------------------------------------------------------------------
    // Экспорт / импорт через SAF
    // ---------------------------------------------------------------------------------------

    private fun showExportSheet() {
        val entries = PasswordSession.entries()
        if (entries.isEmpty()) {
            toast(getString(R.string.passwords_export_empty))
            return
        }
        PasswordSession.touch()
        // PW-164: пока шторка экспорта открыта, idle-lock удерживается; выбор пункта/отмена
        // отпускает hold и заново запускает отсчёт 60 с.
        guardedSheet(
            getString(R.string.passwords_export_title),
            listOf(
                LucentDialogs.Item(getString(R.string.passwords_export_encrypted), subtitle = getString(R.string.passwords_export_encrypted_sub), iconRes = R.drawable.ic_lock, accent = true),
                LucentDialogs.Item(getString(R.string.passwords_export_json), subtitle = getString(R.string.passwords_export_plain_sub), iconRes = R.drawable.ic_upload),
                LucentDialogs.Item(getString(R.string.passwords_export_csv), subtitle = "CSV · RFC 4180", iconRes = R.drawable.ic_article),
                LucentDialogs.Item(getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            ),
            body = getString(R.string.passwords_export_warning),
        ) { index ->
            when (index) {
                0 -> showExportPassphraseDialog()
                1 -> confirmPlaintextExport(PasswordExportFormat.JSON)
                2 -> confirmPlaintextExport(PasswordExportFormat.CSV)
            }
        }
    }

    /** PW-157: открытый JSON/CSV — только после явного подтверждения (предупреждение в шторке). */
    private fun confirmPlaintextExport(format: PasswordExportFormat) {
        val label = when (format) {
            PasswordExportFormat.CSV -> getString(R.string.passwords_export_csv)
            else -> getString(R.string.passwords_export_json)
        }
        guardedConfirm(
            getString(R.string.passwords_export_plain_title),
            getString(R.string.passwords_export_plain_message, label),
            getString(R.string.passwords_export_plain_confirm),
        ) { beginExport(format) }
    }

    /** PW-157: пароль экспорта + подтверждение; пустой/несовпавший — шифрование не запускаем. */
    private fun showExportPassphraseDialog() {
        if (!PasswordSession.isUnlocked()) {
            render()
            return
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(4))
        }
        column.addView(
            styledText(getString(R.string.passwords_export_pass_hint), 13f, palette.dim).apply {
                setPadding(0, dp(4), 0, dp(4))
                setLineSpacing(0f, 1.15f)
            },
        )
        val passInput = buildDialogField(
            column,
            getString(R.string.passwords_export_pass_title),
            "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            maskToggle = true,
        )
        val repeatInput = buildDialogField(
            column,
            getString(R.string.passwords_export_pass_repeat),
            "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            maskToggle = true,
        )
        repeatInput.imeOptions = EditorInfo.IME_ACTION_DONE
        val dialog = createLucentFormDialog(
            title = getString(R.string.passwords_export_pass_title),
            content = column,
            actions = listOf(
                FormAction(getString(R.string.action_cancel), false) { d -> d.dismiss() },
                FormAction(getString(R.string.passwords_export_encrypt), true) { d ->
                    val passphrase = passInput.text?.toString().orEmpty()
                    when {
                        passphrase.isEmpty() -> {
                            toast(getString(R.string.passwords_export_pass_need))
                            passInput.requestFocus()
                        }
                        repeatInput.text?.toString().orEmpty() != passphrase -> {
                            toast(getString(R.string.passwords_export_pass_mismatch))
                            repeatInput.requestFocus()
                        }
                        else -> {
                            d.dismiss()
                            beginEncryptedExport(passphrase)
                        }
                    }
                }
            ),
        )
        showFormDialog(dialog)
    }

    private fun beginExport(format: PasswordExportFormat) {
        val text = try {
            PasswordSession.export(format)
        } catch (e: Exception) {
            toast(errorText(e as? PasswordException ?: PasswordException.ExportError(e.message ?: e.javaClass.simpleName, e)))
            return
        }
        launchExportSaver(text, format)
    }

    /**
     * PW-157: шифрованный экспорт — PBKDF2 210k + AES-256-GCM в фоновом потоке по снимку записей
     * (main thread не морозим). PasswordSession трогаем только на main thread: снимок [entries]
     * взят до запуска потока; после успеха — обычный SAF «Сохранить в…».
     */
    private fun beginEncryptedExport(passphrase: String) {
        if (exportInFlight) return
        val entries = PasswordSession.entries()
        if (entries.isEmpty()) {
            toast(getString(R.string.passwords_export_empty))
            return
        }
        exportInFlight = true
        // PW-164: PBKDF2 210k идёт в фоне — на это время idle-таймер удерживается, чтобы
        // шифрование не прервалось автоблокировкой; release сразу по завершении потока.
        PasswordSession.holdIdle(HOLD_EXPORT)
        toast(getString(R.string.passwords_export_encrypting))
        Thread({
            val outcome: Result<String> = try {
                Result.success(PasswordExport.exportEncrypted(entries, passphrase))
            } catch (e: Exception) {
                Result.failure(e)
            }
            runOnUiThread {
                exportInFlight = false
                PasswordSession.releaseIdle(HOLD_EXPORT)
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (activityStopped || !PasswordSession.isUnlocked()) {
                    // Пока шло шифрование, экран/фон/idle залочили сессию — экспорт не запускаем.
                    // Повторный lock(), если сессия уже залочена, не зовём: он бы сбросил
                    // generation у возможного нового unlock.
                    if (PasswordSession.isUnlocked()) PasswordSession.lock()
                    render()
                    return@runOnUiThread
                }
                outcome.fold(
                    onSuccess = { text ->
                        PasswordSession.touch()
                        launchExportSaver(text, PasswordExportFormat.JSON_ENCRYPTED)
                    },
                    onFailure = { error ->
                        toast(errorText(error as? PasswordException ?: PasswordException.ExportError(error.message ?: error.javaClass.simpleName, error)))
                    },
                )
            }
        }, "pw-export-encrypt").start()
    }

    @Suppress("DEPRECATION")
    private fun launchExportSaver(text: String, format: PasswordExportFormat) {
        if (isFinishing || isDestroyed) return
        pendingExportText = text
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val isJson = format != PasswordExportFormat.CSV
        val suffix = when (format) {
            PasswordExportFormat.JSON -> ".json"
            PasswordExportFormat.JSON_ENCRYPTED -> "-encrypted.json"
            PasswordExportFormat.CSV -> ".csv"
        }
        val name = "ladybird-passwords-$stamp$suffix"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (isJson) "application/json" else "text/csv"
            putExtra(Intent.EXTRA_TITLE, name)
        }
        // PW-164: пока открыт системный SAF-пикер, idle-таймер удерживается (иначе 60 с от
        // последнего касания истекают прямо в пикере и на возврате сессия уже locked).
        externalFlow = true
        PasswordSession.holdIdle(HOLD_EXTERNAL)
        try {
            startActivityForResult(intent, REQUEST_EXPORT)
        } catch (e: Exception) {
            externalFlow = false
            PasswordSession.releaseIdle(HOLD_EXTERNAL)
            pendingExportText = null
            toast(getString(R.string.passwords_export_failed))
        }
    }

    @Suppress("DEPRECATION")
    private fun launchImportPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/json", "text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream"),
            )
        }
        externalFlow = true
        PasswordSession.holdIdle(HOLD_EXTERNAL)
        try {
            startActivityForResult(intent, REQUEST_IMPORT)
        } catch (e: Exception) {
            externalFlow = false
            PasswordSession.releaseIdle(HOLD_EXTERNAL)
            toast(getString(R.string.passwords_import_failed, e.javaClass.simpleName))
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        externalFlow = false
        // PW-164: SAF вернулся — снимаем удержание и заново запускаем отсчёт 60 с (не lock!).
        // Сессия остаётся разблокированной, как и была до ухода в пикер.
        PasswordSession.releaseIdle(HOLD_EXTERNAL)
        PasswordSession.noteUserActivity()
        // onActivityResult приходит уже на возврате в наш экран (до или после onStart —
        // зависит от версии); считаем активность снова живой, иначе колбэк импорта/экспорта
        // принял бы её за ушедшую в фон и заблокировал сессию.
        activityStopped = false
        when (requestCode) {
            REQUEST_EXPORT -> finishExport(resultCode, data?.data)
            REQUEST_IMPORT -> {
                val uri = data?.data
                if (resultCode != RESULT_OK || uri == null) {
                    render()
                    return
                }
                val text = try {
                    readImportFile(uri)
                } catch (e: Exception) {
                    render()
                    val ex = e as? PasswordException ?: PasswordException.ImportInvalid(e.message ?: e.javaClass.simpleName, e)
                    toast(errorText(ex))
                    return
                }
                if (PasswordExport.isEncryptedJson(text)) {
                    // PW-157: зашифрованный JSON — сначала пароль экспорта (расшифровка в сессии).
                    render()
                    showImportPassphraseDialog(text, null)
                } else {
                    doImport(text, null)
                }
            }
            else -> render()
        }
    }

    private fun finishExport(resultCode: Int, uri: Uri?) {
        val text = pendingExportText
        pendingExportText = null
        if (resultCode != RESULT_OK || uri == null) {
            render()
            return
        }
        if (text == null) {
            toast(getString(R.string.passwords_export_failed))
            render()
            return
        }
        try {
            val stream = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("openOutputStream вернул null")
            stream.use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            toast(getString(R.string.passwords_export_done))
        } catch (e: Exception) {
            toast(getString(R.string.passwords_export_failed))
        }
        render()
    }

    /** Читает выбранный файл, но не больше MAX_IMPORT_BYTES (2 МБ): больше — ImportTooLarge. */
    private fun readImportFile(uri: Uri): String {
        val input = contentResolver.openInputStream(uri) ?: throw IOException("openInputStream вернул null")
        val bytes = input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > PasswordExport.MAX_IMPORT_BYTES)
                    throw PasswordException.ImportTooLarge("Файл больше ${PasswordExport.MAX_IMPORT_BYTES / 1024} КБ — импорт отклонён")
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        return String(bytes, Charsets.UTF_8)
    }

    /**
     * PW-157: импорт зашифрованного JSON — диалог пароля экспорта. При неверном пароле
     * (ImportDecryptFailed) диалог показывается снова с ошибкой и тем же текстом файла;
     * хранилище при этом не меняется. Отмена — ничего не импортируется.
     */
    private fun showImportPassphraseDialog(text: String, error: PasswordException?) {
        if (isFinishing || isDestroyed) return
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(4))
        }
        column.addView(
            styledText(getString(R.string.passwords_import_pass_hint), 13f, palette.dim).apply {
                setPadding(0, dp(4), 0, dp(4))
                setLineSpacing(0f, 1.15f)
            },
        )
        if (error != null) {
            column.addView(
                styledText(errorText(error), 13f, palette.accent).apply {
                    setPadding(0, dp(4), 0, dp(4))
                    setLineSpacing(0f, 1.15f)
                },
            )
        }
        val passInput = buildDialogField(
            column,
            getString(R.string.passwords_export_pass_title),
            "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            maskToggle = true,
        )
        passInput.imeOptions = EditorInfo.IME_ACTION_DONE
        val dialog = createLucentFormDialog(
            title = getString(R.string.passwords_import_pass_title),
            content = column,
            actions = listOf(
                FormAction(getString(R.string.action_cancel), false) { d -> d.dismiss() },
                FormAction(getString(R.string.passwords_import_decrypt), true) { d ->
                    val passphrase = passInput.text?.toString().orEmpty()
                    if (passphrase.isEmpty()) {
                        toast(getString(R.string.passwords_import_pass_need))
                        passInput.requestFocus()
                    } else {
                        d.dismiss()
                        doImport(text, passphrase)
                    }
                }
            ),
        )
        showFormDialog(dialog)
        // showFormDialog уже повесил onDismissListener (в т.ч. release idle-hold диалога);
        // дополняем его сбросом флага импорта (release здесь тоже нужен — мы заменили listener).
        dialog.setOnDismissListener {
            importPassphrasePending = false
            if (formDialog === dialog) formDialog = null
            PasswordSession.releaseIdle(HOLD_DIALOG)
        }
        importPassphrasePending = true
    }

    private fun doImport(text: String, passphrase: String?) {
        if (promptActive) return
        promptActive = true
        if (passphrase != null) toast(getString(R.string.passwords_import_decrypting))
        PasswordSession.importText(this, text, passphrase) { result ->
            promptActive = false
            result.fold(
                onSuccess = { report ->
                    if (activityStopped) {
                        PasswordSession.lock()
                        render()
                    } else {
                        render()
                        val summary = getString(R.string.passwords_import_done, report.added, report.updated, report.skipped)
                        val message = if (report.errors.isEmpty()) summary else summary + "\n" + report.errors.joinToString("\n")
                        toastLong(message)
                    }
                },
                onFailure = { error ->
                    if (error is PasswordException.ImportDecryptFailed && !activityStopped && !isFinishing && !isDestroyed) {
                        // Неверный пароль экспорта: хранилище не тронуто, даём ввести пароль ещё раз.
                        render()
                        showImportPassphraseDialog(text, error)
                    } else {
                        handleOperationError(error)
                    }
                },
            )
        }
    }

    // ---------------------------------------------------------------------------------------
    // Сброс хранилища
    // ---------------------------------------------------------------------------------------

    private fun confirmReset() {
        guardedConfirm(
            getString(R.string.passwords_reset_title),
            getString(R.string.passwords_reset_message),
            getString(R.string.passwords_reset),
        ) { doReset() }
    }

    private fun doReset() {
        lockError = null
        var failure: PasswordException? = null
        try {
            PasswordSession.wipe()
        } catch (e: Exception) {
            failure = e as? PasswordException ?: PasswordException.VaultIo(e.message ?: e.javaClass.simpleName, e)
        }
        if (failure != null) {
            lockError = failure
            toast(errorText(failure))
        } else {
            searchQuery = ""
            toast(getString(R.string.passwords_reset_done))
        }
        render()
    }

    // ---------------------------------------------------------------------------------------
    // Ошибки операций
    // ---------------------------------------------------------------------------------------

    private fun handleOperationError(error: Throwable) {
        val ex = error as? PasswordException
        if (activityStopped) {
            PasswordSession.lock()
            render()
            return
        }
        when (ex) {
            is PasswordException.AuthCancelled -> {
                // Пользователь передумал на промпте сохранения/удаления: записи не изменились.
                render()
            }
            is PasswordException.NotUnlocked -> {
                lockError = null
                render()
            }
            else -> {
                val shown = ex ?: PasswordException.CryptoError(error.message ?: error.javaClass.simpleName, error)
                toast(errorText(shown))
                render()
            }
        }
    }

    /** Локализованный текст ошибки по типу PasswordException (сообщения в исключениях — только fallback). */
    private fun errorText(error: PasswordException?): String = when (error) {
        null -> getString(R.string.passwords_error_unknown)
        is PasswordException.VaultCorrupt -> getString(R.string.passwords_error_corrupt)
        is PasswordException.VaultUnsupportedVersion -> getString(R.string.passwords_error_newer)
        is PasswordException.VaultUnsupportedFormat -> getString(R.string.passwords_error_format, error.format)
        is PasswordException.VaultIo -> getString(R.string.passwords_error_io)
        is PasswordException.DecryptionFailed -> getString(R.string.passwords_error_decrypt)
        is PasswordException.KeyMissing -> getString(R.string.passwords_error_key_missing)
        is PasswordException.KeyInvalidated -> getString(R.string.passwords_error_key_invalidated)
        is PasswordException.KeyUnavailable -> getString(R.string.passwords_error_key_unavailable)
        is PasswordException.DeviceNotSecure -> getString(R.string.passwords_no_secure_lock)
        is PasswordException.AuthCancelled -> getString(R.string.passwords_error_auth_cancelled)
        is PasswordException.AuthLockedOut -> if (error.permanent) getString(R.string.passwords_error_auth_locked_perm) else getString(R.string.passwords_error_auth_locked)
        is PasswordException.AuthFailed -> getString(R.string.passwords_error_auth_failed, error.errorCode?.toString() ?: "")
        is PasswordException.NotUnlocked -> getString(R.string.passwords_unlock_title)
        is PasswordException.Busy -> getString(R.string.passwords_error_busy)
        is PasswordException.InvalidEntry -> getString(R.string.passwords_error_generic, error.message.orEmpty())
        is PasswordException.ExportError -> getString(R.string.passwords_error_generic, error.message.orEmpty())
        is PasswordException.ImportInvalid -> getString(R.string.passwords_import_failed, error.message.orEmpty())
        is PasswordException.ImportUnsupported -> getString(R.string.passwords_error_generic, error.message.orEmpty())
        is PasswordException.ImportEncrypted -> getString(R.string.passwords_import_encrypted)
        is PasswordException.ImportDecryptFailed -> getString(R.string.passwords_import_decrypt_failed)
        is PasswordException.ImportNewerVersion -> getString(R.string.passwords_import_newer, error.version.toString())
        is PasswordException.ImportTooLarge -> getString(R.string.passwords_import_too_large)
        is PasswordException.CryptoError -> getString(R.string.passwords_error_crypto)
        is PasswordException.BackendNotImplemented -> getString(R.string.passwords_error_backend, error.backendId)
    }

    // ---------------------------------------------------------------------------------------
    // Мелкие UI-хелперы
    // ---------------------------------------------------------------------------------------

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun styledText(
        text: String,
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
        gravity: Int = Gravity.START,
    ): TextView = TextView(this).apply {
        this.text = text
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        this.gravity = gravity
    }

    private fun buildPrimaryButton(label: String, iconRes: Int? = null, enabled: Boolean = true, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(palette.onAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(palette.accent)
            }
            if (iconRes != null) setLeadingIcon(iconRes, palette.onAccent)
            isClickable = enabled
            isFocusable = enabled
            alpha = if (enabled) 1f else 0.45f
            contentDescription = label
            if (enabled) setOnClickListener { onClick() }
        }

    /** Маленькая векторная иконка слева от текста кнопки; красится в переданный цвет. */
    private fun TextView.setLeadingIcon(iconRes: Int, tint: Int, sizeDp: Int = 16, gapDp: Int = 6) {
        val icon = this@PasswordsActivity.resources.getDrawable(iconRes, this@PasswordsActivity.getTheme()).mutate()
        val size = dp(sizeDp)
        icon.setBounds(0, 0, size, size)
        icon.setTint(tint)
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = dp(gapDp)
    }

    private fun buildSecondaryButton(label: String, iconRes: Int? = null, enabled: Boolean = true, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            if (iconRes != null) setLeadingIcon(iconRes, palette.accent, 14, 4)
            isClickable = enabled
            isFocusable = enabled
            alpha = if (enabled) 1f else 0.45f
            contentDescription = label
            if (enabled) setOnClickListener { onClick() }
        }

    private fun buildTextButton(label: String, color: Int, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            isClickable = true
            isFocusable = true
            contentDescription = label
            setOnClickListener { onClick() }
        }

    private fun hideKeyboard() {
        val manager = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        manager.hideSoftInputFromWindow(searchInput?.windowToken ?: window.decorView.windowToken, 0)
        searchInput?.clearFocus()
    }

    private fun toast(message: String) {
        if (isFinishing || isDestroyed) return
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun toastLong(message: String) {
        if (isFinishing || isDestroyed) return
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val MASK = "••••"
        /** PW-157: пароль в деталях записи по умолчанию скрыт (8 точек). */
        private const val PASSWORD_MASK = "••••••••"
        /** PW-164: теги удержаний idle-таймера (см. PasswordSession.holdIdle). */
        private const val HOLD_DIALOG = "pw.passwords.dialog"
        private const val HOLD_SHEET_PREFIX = "pw.passwords.sheet"
        private const val HOLD_EXTERNAL = "pw.passwords.external"
        private const val HOLD_EXPORT = "pw.passwords.export"
        private const val REQUEST_EXPORT = 4101
        private const val REQUEST_IMPORT = 4102
    }
}
