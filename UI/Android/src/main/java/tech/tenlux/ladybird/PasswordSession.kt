/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet

/**
 * PW-143: результат [PasswordSession.add] — запись и признак того, что она обновила
 * существующую (true), а не создана заново (false). По нему выбирается тост после commit.
 */
data class SaveOutcome(
    val entry: PasswordEntry,
    val updated: Boolean,
)

/**
 * PW-137 (M1): сессия менеджера паролей — единственное место, где расшифрованные записи
 * живут в памяти main-процесса.
 *
 * Жизненный цикл:
 *  - LOCKED → unlock(activity): backend (AndroidKeyStore + BiometricPrompt) расшифровывает vault
 *    в список записей; пустое/отсутствующее хранилище разблокируется сразу, без промпта;
 *  - UNLOCKED → CRUD/поиск/экспорт/импорт по расшифрованному списку; каждая мутация
 *    шифруется заново (для bio-ключа это снова промпт) и только после успешной записи
 *    становится текущим состоянием (при отмене/ошибке — откат к прежнему списку);
 *  - lock(): забыть записи, отменить idle-таймер, увеличить generation (результаты
 *    незавершённых промптов/операций после lock() отбрасываются).
 *
 * Когда сессия блокируется: LadybirdActivity.onStop → lock() (уход браузера в фон),
 * PasswordsActivity.onStop (кроме SAF-пикера), выключение экрана (ACTION_SCREEN_OFF),
 * idle 60 секунд без операций (IDLE_TIMEOUT_MS), явная кнопка «Заблокировать».
 *
 * PW-142: пока идёт BiometricPrompt (backend.unlock/seal, включая CryptoObject), idle-таймер
 * стоит на паузе и не может залочить сессию; после завершения промпта отсчёт начинается заново.
 * Если сессию всё же залочили явно/экраном/фоном, а seal успел записать vault, мутация всё
 * равно возвращает success (запись durable), но состояние сессии остаётся locked.
 *
 * PW-164: idle-таймер — 60 секунд от ПОСЛЕДНЕГО взаимодействия, а не от unlock: UI зовёт
 * [noteUserActivity] на касание/ввод/onResume (старый [touch] — его синоним). На время открытых
 * диалогов/шторок, внешнего SAF-флоу и фоновых операций ([holdIdle]) автоблокировка
 * приостанавливается; после снятия последнего удержания отсчёт стартует заново на полные 60 с.
 * Удержания влияют только на idle: явный [lock], onStop реального ухода в фон и выключение
 * экрана по-прежнему блокируют сессию всегда.
 *
 * PW-143 (B3): рядом с vault ведётся лёгкий НЕСЕКРЕТНЫЙ индекс [PasswordIndex] — только
 * id + origin + username (без паролей). Он пересобирается при unlock и обновляется после
 * каждого успешного commit (add/update/delete/deleteAll/import), очищается при wipe/сбросе.
 * Благодаря индексу выбор «Сохранить/Обновить пароль?», locked-пилюля и тост работают и при
 * locked-сессии, без расшифровки vault.
 *
 * Секреты (пароли) не пишутся в Intent/Bundle/SharedPreferences/логи и не покидают этот объект,
 * кроме явного экспорта, инициированного пользователем. Все методы и колбэки — main thread.
 * Состояние намеренно не переживает смерть процесса: после перезапуска — снова LOCKED.
 */
object PasswordSession {
    const val IDLE_TIMEOUT_MS = 60_000L

    enum class State { LOCKED, UNLOCKED }

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val idleRunnable: Runnable by lazy {
        Runnable {
            // Страховка: если таймер уже стоял в очереди к моменту показа промпта/открытия
            // диалога/шторки/SAF или к началу фоновой операции — не блокируем, а переносим срок.
            if (activePromptToken != 0L || idleHolds.isNotEmpty() || busy) {
                scheduleIdle()
                return@Runnable
            }
            lock()
        }
    }
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    private var backend: PasswordBackend? = null
    /** PW-143: несекретный индекс (id/origin/username); переживает lock(), но не смерть процесса. */
    private var index: PasswordIndex? = null
    private var installed = false
    private var entries: List<PasswordEntry> = emptyList()
    private var unlockedAuth: VaultAuth? = null
    private var hasExistingVault = false
    private var generation = 0
    private var unlocked = false
    private var busy = false
    /** PW-142: токен активного backend.unlock/seal (BiometricPrompt/CryptoObject); 0 — не активен. */
    private var activePromptToken = 0L
    private var promptSeq = 0L
    /**
     * PW-164: именованные удержания idle-таймера (открытый диалог/шторка, SAF-флоу и т.п.).
     * Пока набор непуст, автоблокировка по бездействию не срабатывает; снимается ровно тем, кто
     * поставил удержание. На явный lock()/onStop/экран-off не влияет.
     */
    private val idleHolds = HashSet<String>()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) lock()
        }
    }

    /**
     * Инициализирует backend ([LocalVaultBackend]) и подписывается на выключение экрана.
     * Идемпотентно; вызывается из PasswordsActivity.onCreate и перед первым unlock/CRUD.
     * Состояние сессии при этом не меняется.
     */
    @Synchronized
    fun bind(context: Context) {
        if (installed) return
        val app = context.applicationContext
        backend = LocalVaultBackend(app)
        val loadedIndex = PasswordIndex(File(app.filesDir, PasswordStore.DIR_NAME))
        try {
            loadedIndex.load()
        } catch (_: Exception) {
        }
        index = loadedIndex
        // Vault — источник правды: если его нет, устаревший индекс не должен вводить UI в заблуждение.
        if (!(backend?.hasVault() ?: false)) {
            try {
                loadedIndex.clear()
            } catch (_: Exception) {
            }
        }
        try {
            app.registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        } catch (_: Exception) {
            // Не критично: остаются lock() по onStop и idle-таймер.
        }
        installed = true
    }

    private fun backendOrThrow(): PasswordBackend =
        backend ?: throw PasswordException.VaultIo("Хранилище не инициализировано (вызовите PasswordSession.bind)")

    // ---------------------------------------------------------------------------------------
    // Состояние / подписка
    // ---------------------------------------------------------------------------------------

    fun state(): State = if (unlocked) State.UNLOCKED else State.LOCKED

    fun isUnlocked(): Boolean = unlocked

    fun hasVault(): Boolean = backend?.hasVault() ?: false

    // ---------------------------------------------------------------------------------------
    // PW-143: несекретный индекс (доступен без расшифровки vault)
    // ---------------------------------------------------------------------------------------

    /**
     * Есть ли в индексе запись для точного https-origin: true — есть, false — нет, null —
     * индекс неизвестен (legacy vault без индекса / битый файл / сессия ещё не инициализирована).
     * Ответ не требует расшифровки и работает при locked-сессии.
     */
    fun indexedOriginState(origin: String?): Boolean? {
        val canonical = PasswordOrigins.httpsOrigin(origin) ?: return false
        val idx = index ?: return null
        if (!idx.isKnown()) return null
        return idx.hasOrigin(canonical)
    }

    /**
     * Есть ли в индексе запись ровно для origin+username (та же пара, по которой [add] решает,
     * обновлять или создавать): true/false; null — индекс неизвестен.
     */
    fun indexedEntryState(origin: String?, username: String?): Boolean? {
        val canonical = PasswordOrigins.httpsOrigin(origin) ?: return false
        if (username.isNullOrEmpty()) return false
        val idx = index ?: return null
        if (!idx.isKnown()) return null
        return idx.hasEntry(canonical, username)
    }

    fun availableAuth(): VaultAuth? = backend?.availableAuth()

    /** UI подписывается, чтобы перерисовать экран блокировки при lock() (idle/экран/Tab). */
    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    // ---------------------------------------------------------------------------------------
    // Unlock / lock / idle
    // ---------------------------------------------------------------------------------------

    /**
     * Разблокирует хранилище. Если уже разблокировано — сразу отдаёт текущие записи.
     * Пустое хранилище (файла ещё нет) → пустой список без аутентификации.
     * Ошибки аутентификации/ключа/формата приходят в callback как failure(PasswordException).
     */
    fun unlock(activity: Activity, callback: (Result<List<PasswordEntry>>) -> Unit) {
        bind(activity)
        if (unlocked) {
            noteUserActivity()
            callback(Result.success(entries))
            return
        }
        if (busy) {
            callback(Result.failure(PasswordException.Busy()))
            return
        }
        val b = try {
            backendOrThrow()
        } catch (e: PasswordException) {
            callback(Result.failure(e))
            return
        }
        val gen = generation
        busy = true
        val promptToken = beginPrompt()
        var callbackInvoked = false
        try {
            b.unlock(activity) { result ->
                callbackInvoked = true
                endPrompt(promptToken)
                if (gen != generation) {
                    // Пока шёл промпт, сессию заблокировали (onStop/экран/явный lock): результат не
                    // устанавливаем. Idle-таймер на время промпта остановлен (PW-142), так что
                    // сюда попадаем только при действительно внешнем lock.
                    callback(Result.failure(PasswordException.AuthCancelled("Хранилище заблокировано")))
                } else {
                    busy = false
                    result.fold(
                        onSuccess = { vault ->
                            installVault(vault)
                            callback(Result.success(entries))
                        },
                        onFailure = { error -> callback(Result.failure(error)) },
                    )
                }
            }
        } catch (e: PasswordException) {
            if (!callbackInvoked) {
                endPrompt(promptToken)
                if (gen == generation) busy = false
            }
            callback(Result.failure(e))
        } catch (e: Exception) {
            if (!callbackInvoked) {
                endPrompt(promptToken)
                if (gen == generation) busy = false
            }
            callback(Result.failure(PasswordException.CryptoError("Не удалось разблокировать хранилище: ${e.javaClass.simpleName}", e)))
        }
    }

    private fun installVault(vault: UnlockedVault) {
        entries = vault.entries
        unlockedAuth = vault.auth
        hasExistingVault = vault.auth != null
        unlocked = true
        // PW-143: свежий расшифрованный список — источник правды для индекса. Vault отсутствует
        // (auth == null) → индекс пуст/удалён; есть vault → пересобираем (лечим legacy/битый индекс).
        if (vault.auth == null) clearIndex() else syncIndex(vault.entries)
        scheduleIdle()
    }

    /**
     * Забыть расшифрованные записи и все незавершённые операции. Безопасно вызывать всегда
     * (в т.ч. до bind и повторно). Подписчики получают уведомление, если сессия была открыта.
     */
    fun lock() {
        val wasUnlocked = unlocked
        generation++
        unlocked = false
        entries = emptyList()
        unlockedAuth = null
        hasExistingVault = false
        busy = false
        // Старые колбэки промптов больше не управляют idle-таймером (их токены устареют).
        activePromptToken = 0L
        mainHandler.removeCallbacks(idleRunnable)
        if (wasUnlocked) {
            for (listener in listeners) {
                try {
                    listener()
                } catch (_: Exception) {
                }
            }
        }
    }

    /**
     * PW-164: пользователь что-то сделал на экране (касание, прокрутка, ввод, onResume) —
     * отсчитать 60 секунд бездействия заново. Когда сессия залочена или действует удержание
     * ([holdIdle]), таймер не ставится: после unlock/снятия удержания он стартует сам.
     */
    fun noteUserActivity() {
        if (unlocked) scheduleIdle()
    }

    /** Синоним [noteUserActivity] для существующих вызовов (поиск/ввод/действия в UI). */
    fun touch() {
        noteUserActivity()
    }

    /**
     * PW-164: приостановить автоблокировку по бездействию на время [tag] (открытый диалог/
     * шторка, внешний SAF-флоу, промпт, фоновая операция). Повторный вызов с тем же тегом
     * идемпотентен. Явный lock()/onStop/экран-off удержание не отменяет и не блокируется им.
     */
    fun holdIdle(tag: String) {
        if (!idleHolds.add(tag)) return
        mainHandler.removeCallbacks(idleRunnable)
    }

    /** Снять удержание [tag]; когда удержаний не осталось, отсчёт 60 с начинается заново. */
    fun releaseIdle(tag: String) {
        if (!idleHolds.remove(tag)) return
        if (unlocked) scheduleIdle()
    }

    private fun scheduleIdle() {
        mainHandler.removeCallbacks(idleRunnable)
        if (!unlocked || activePromptToken != 0L || idleHolds.isNotEmpty()) return
        mainHandler.postDelayed(idleRunnable, IDLE_TIMEOUT_MS)
    }

    /** PW-142: промпт открыт — снимаем idle-таймер; endPrompt запустит его заново, если сессия открыта. */
    private fun beginPrompt(): Long {
        val token = ++promptSeq
        activePromptToken = token
        mainHandler.removeCallbacks(idleRunnable)
        return token
    }

    private fun endPrompt(token: Long) {
        // Токен мог устареть (lock() или более новый промпт): чужой колбэк не трогает таймер.
        if (activePromptToken != token) return
        activePromptToken = 0L
        if (unlocked) scheduleIdle()
    }

    // ---------------------------------------------------------------------------------------
    // Чтение / поиск
    // ---------------------------------------------------------------------------------------

    /** Все записи, отсортированные по origin, затем по username (для UI). */
    fun entries(): List<PasswordEntry> {
        if (!unlocked) return emptyList()
        return entries.sortedWith(
            compareBy<PasswordEntry> { it.origin.lowercase(Locale.ROOT) }
                .thenBy { it.username.lowercase(Locale.ROOT) }
                .thenBy { it.id },
        )
    }

    /**
     * Записи для точного https-origin (для будущей подстановки M2). Поддомены не
     * совпадают: `https://example.com` ≠ `https://www.example.com`; http и не-origin — пусто.
     */
    fun credentialsFor(origin: String?): List<PasswordEntry> {
        if (!unlocked) return emptyList()
        val canonical = PasswordOrigins.httpsOrigin(origin) ?: return emptyList()
        return entries
            .filter { it.origin == canonical }
            .sortedBy { it.username.lowercase(Locale.ROOT) }
    }

    /** Поиск по origin/username/title/url (регистронезависимо, подстрока). Пустой запрос — все. */
    fun search(query: String): List<PasswordEntry> {
        if (!unlocked) return emptyList()
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return entries()
        return entries().filter { entry ->
            entry.origin.lowercase(Locale.ROOT).contains(q) ||
                entry.username.lowercase(Locale.ROOT).contains(q) ||
                entry.title?.lowercase(Locale.ROOT)?.contains(q) == true ||
                entry.url?.lowercase(Locale.ROOT)?.contains(q) == true
        }
    }

    // ---------------------------------------------------------------------------------------
    // CRUD (по расшифрованному списку; каждая мутация = повторное шифрование + запись)
    // ---------------------------------------------------------------------------------------

    /**
     * Добавляет запись (или обновляет пароль существующей с той же парой origin+username).
     * origin нормализуется и обязан быть https; username/password — непустые.
     * При отмене биометрического промпта/ошибке записи хранилища не меняются.
     * PW-143: в [SaveOutcome.updated] возвращается, обновлена ли существующая запись (true)
     * или создана новая (false) — по этому признаку выбирается тост «обновлён»/«сохранён».
     */
    fun add(
        activity: Activity,
        origin: String,
        username: String,
        password: String,
        title: String?,
        url: String?,
        callback: (Result<SaveOutcome>) -> Unit,
    ) {
        bind(activity)
        if (!unlocked) {
            callback(Result.failure(PasswordException.NotUnlocked()))
            return
        }
        val canonical = PasswordOrigins.httpsOrigin(origin)
        if (canonical == null) {
            callback(Result.failure(PasswordException.InvalidEntry("Укажите адрес сайта вида https://example.com")))
            return
        }
        val user = username.trim()
        if (user.isEmpty()) {
            callback(Result.failure(PasswordException.InvalidEntry("Укажите логин")))
            return
        }
        if (password.isEmpty()) {
            callback(Result.failure(PasswordException.InvalidEntry("Укажите пароль")))
            return
        }
        val now = System.currentTimeMillis()
        val cleanTitle = title?.trim()?.takeIf { it.isNotEmpty() }
        val cleanUrl = cleanHttpUrl(url)
        val existing = entries.firstOrNull { it.origin == canonical && it.username == user }
        val entry: PasswordEntry
        val next: List<PasswordEntry>
        if (existing != null) {
            entry = existing.copy(
                password = password,
                title = cleanTitle ?: existing.title,
                url = cleanUrl ?: existing.url,
                updatedAt = now,
            )
            next = entries.map { if (it.id == existing.id) entry else it }
        } else {
            if (entries.size >= VaultCodec.MAX_ENTRIES) {
                callback(Result.failure(PasswordException.InvalidEntry("Достигнут лимит записей (${VaultCodec.MAX_ENTRIES})")))
                return
            }
            entry = PasswordEntry(
                id = UUID.randomUUID().toString(),
                origin = canonical,
                username = user,
                password = password,
                title = cleanTitle,
                url = cleanUrl,
                createdAt = now,
                updatedAt = now,
            )
            next = entries + entry
        }
        commit(activity, next, { SaveOutcome(entry, updated = existing != null) }, callback)
    }

    /**
     * Обновляет запись по id (origin/username можно менять, если не заняты другой записью).
     * Для записей, импортированных с http-origin, http сохраняется; новые/изменённые origin — https.
     */
    fun update(activity: Activity, updated: PasswordEntry, callback: (Result<PasswordEntry>) -> Unit) {
        bind(activity)
        if (!unlocked) {
            callback(Result.failure(PasswordException.NotUnlocked()))
            return
        }
        val current = entries.firstOrNull { it.id == updated.id }
        if (current == null) {
            callback(Result.failure(PasswordException.InvalidEntry("Запись не найдена")))
            return
        }
        val origin = if (current.origin.startsWith("http://")) {
            PasswordOrigins.normalize(updated.origin)
        } else {
            PasswordOrigins.httpsOrigin(updated.origin)
        }
        if (origin == null) {
            callback(Result.failure(PasswordException.InvalidEntry("Укажите адрес сайта вида https://example.com")))
            return
        }
        val user = updated.username.trim()
        if (user.isEmpty()) {
            callback(Result.failure(PasswordException.InvalidEntry("Укажите логин")))
            return
        }
        if (updated.password.isEmpty()) {
            callback(Result.failure(PasswordException.InvalidEntry("Укажите пароль")))
            return
        }
        val clash = entries.firstOrNull { it.id != current.id && it.origin == origin && it.username == user }
        if (clash != null) {
            callback(Result.failure(PasswordException.InvalidEntry("Запись с таким сайтом и логином уже есть")))
            return
        }
        val nextEntry = current.copy(
            origin = origin,
            username = user,
            password = updated.password,
            title = updated.title?.trim()?.takeIf { it.isNotEmpty() },
            url = cleanHttpUrl(updated.url),
            updatedAt = System.currentTimeMillis(),
        )
        val next = entries.map { if (it.id == current.id) nextEntry else it }
        commit(activity, next, { nextEntry }, callback)
    }

    /** Удаляет запись по id (с перешифрованием хранилища; отмена промпта — запись остаётся). */
    fun delete(activity: Activity, id: String, callback: (Result<Unit>) -> Unit) {
        bind(activity)
        if (!unlocked) {
            callback(Result.failure(PasswordException.NotUnlocked()))
            return
        }
        if (entries.none { it.id == id }) {
            callback(Result.failure(PasswordException.InvalidEntry("Запись не найдена")))
            return
        }
        val next = entries.filterNot { it.id == id }
        commit(activity, next, { Unit }, callback)
    }

    /** Удаляет все записи (пустой зашифрованный vault остаётся; ключ и файл не стираются). */
    fun deleteAll(activity: Activity, callback: (Result<Unit>) -> Unit) {
        bind(activity)
        if (!unlocked) {
            callback(Result.failure(PasswordException.NotUnlocked()))
            return
        }
        if (entries.isEmpty()) {
            // PW-143: индекс мог остаться от прошлых записей — приводим к пустому/актуальному.
            if (hasVault()) syncIndex(emptyList()) else clearIndex()
            callback(Result.success(Unit))
            return
        }
        commit(activity, emptyList(), { Unit }, callback)
    }

    /**
     * Общий путь мутации: проверить занятость, зашифровать новый список (промпт для bio /
     * истёкшего cred-окна), записать атомарно; при успехе зафиксировать в памяти, при
     * ошибке — откатить к прежнему списку.
     */
    private fun <T> commit(activity: Activity, next: List<PasswordEntry>, successValue: () -> T, callback: (Result<T>) -> Unit) {
        if (busy) {
            callback(Result.failure(PasswordException.Busy()))
            return
        }
        val b = try {
            backendOrThrow()
        } catch (e: PasswordException) {
            callback(Result.failure(e))
            return
        }
        // Первое сохранение: unlockedAuth == null → выбираем доступный способ (bio или cred).
        // Дальше всегда используем тот же способ/ключ, что и envelope (смена способа — отдельная миграция).
        val auth = unlockedAuth ?: b.availableAuth()
        if (auth == null) {
            callback(Result.failure(PasswordException.DeviceNotSecure()))
            return
        }
        val gen = generation
        val previousEntries = entries
        val previousAuth = unlockedAuth
        val previousExisting = hasExistingVault
        busy = true
        entries = next
        unlockedAuth = auth
        val promptToken = beginPrompt()
        var callbackInvoked = false
        try {
            b.seal(activity, auth, next) { result ->
                callbackInvoked = true
                endPrompt(promptToken)
                result.fold(
                    onSuccess = {
                        // PW-143: vault durable записан — индекс повторяет новый список при любом
                        // исходе, даже если сессию успели залочить: он несекретный и нужен UI
                        // (шторка/пилюля/тост) именно в locked-состоянии.
                        syncIndex(next)
                        if (gen != generation) {
                            // PW-142: сессию залочили, пока шёл промпт (onStop/экран/явный lock), но
                            // backend уже durable записал vault. Не воскрешаем расшифрованное
                            // состояние, однако возвращаем success: запись реально сохранена,
                            // поэтому вызывающий покажет тост об успехе (по SaveOutcome.updated).
                            callback(Result.success(successValue()))
                        } else {
                            busy = false
                            hasExistingVault = true
                            scheduleIdle()
                            callback(Result.success(successValue()))
                        }
                    },
                    onFailure = { error ->
                        if (gen == generation) {
                            busy = false
                            entries = previousEntries
                            unlockedAuth = previousAuth
                            hasExistingVault = previousExisting
                        }
                        callback(Result.failure(error))
                    },
                )
            }
        } catch (e: PasswordException) {
            if (!callbackInvoked) {
                endPrompt(promptToken)
                if (gen == generation) {
                    busy = false
                    entries = previousEntries
                    unlockedAuth = previousAuth
                    hasExistingVault = previousExisting
                }
            }
            callback(Result.failure(e))
        } catch (e: Exception) {
            if (!callbackInvoked) {
                endPrompt(promptToken)
                if (gen == generation) {
                    busy = false
                    entries = previousEntries
                    unlockedAuth = previousAuth
                    hasExistingVault = previousExisting
                }
            }
            callback(Result.failure(PasswordException.CryptoError("Не удалось сохранить хранилище: ${e.javaClass.simpleName}", e)))
        }
    }

    // ---------------------------------------------------------------------------------------
    // Экспорт / импорт
    // ---------------------------------------------------------------------------------------

    /**
     * Экспорт всех записей в выбранном формате. [PasswordExportFormat.JSON] и CSV — открытый
     * текст (вызывающий предупреждает пользователя); [PasswordExportFormat.JSON_ENCRYPTED] —
     * шифрованный JSON v1 (PBKDF2-HMAC-SHA256 210k → AES-256-GCM), нужен непустой [passphrase]
     * (иначе ExportError). PBKDF2 синхронный и небыстрый, поэтому UI делает шифрованный экспорт
     * в фоновом потоке по снимку [entries], а не на main thread.
     */
    fun export(format: PasswordExportFormat, passphrase: String? = null): String {
        if (!unlocked) throw PasswordException.NotUnlocked()
        val list = entries()
        val text = when (format) {
            PasswordExportFormat.JSON -> PasswordExport.exportJson(list)
            PasswordExportFormat.CSV -> PasswordExport.exportCsv(list)
            PasswordExportFormat.JSON_ENCRYPTED ->
                PasswordExport.exportEncrypted(list, passphrase ?: throw PasswordException.ExportError("Не указан пароль экспорта"))
        }
        scheduleIdle()
        return text
    }

    /**
     * Импорт из текста (JSON v1 открытый или шифрованный, либо CSV RFC 4180 — формат
     * определяется по содержимому). PW-157: для `encrypted:true` нужен [passphrase] — пароль
     * экспорта (пустой/null → ImportEncrypted, неверный → ImportDecryptFailed).
     * Если сессия заблокирована (например, idle успел сработать, пока был открыт SAF-пикер),
     * сначала разблокирует её (промпт), затем применит импорт.
     *
     * Разбор/расшифровка (PBKDF2 210k + AES-GCM) выполняются в фоновом потоке, чтобы не
     * морозить UI; слияние и commit возвращаются на main thread. Если за это время сессию
     * залочили, результат отбрасывается (NotUnlocked), хранилище не меняется.
     *
     * Разбор и слияние выполняются целиком до записи; при фатальной ошибке (чужая версия,
     * неверный пароль/подмена, слишком большой файл, превышение лимита) хранилище не меняется.
     * Строки с невалидными полями пропускаются и попадают в ImportReport.skipped/errors.
     */
    fun importText(activity: Activity, text: String, passphrase: String? = null, callback: (Result<ImportReport>) -> Unit) {
        bind(activity)
        if (busy) {
            callback(Result.failure(PasswordException.Busy()))
            return
        }
        if (!unlocked) {
            unlock(activity) { result ->
                result.fold(
                    onSuccess = { importUnlocked(activity, text, passphrase, callback) },
                    onFailure = { error -> callback(Result.failure(error)) },
                )
            }
            return
        }
        importUnlocked(activity, text, passphrase, callback)
    }

    /** PW-157: разбор/расшифровка — в фоне (PBKDF2 210k), результат — обратно на main thread. */
    private fun importUnlocked(activity: Activity, text: String, passphrase: String?, callback: (Result<ImportReport>) -> Unit) {
        val gen = generation
        busy = true
        Thread({
            val parsed = try {
                Result.success(PasswordExport.parseImport(text, passphrase))
            } catch (e: Exception) {
                Result.failure<ParsedImport>(e)
            }
            mainHandler.post {
                if (gen != generation) {
                    // Пока шёл разбор/расшифровка, сессию залочили (onStop/экран/idle/явный lock):
                    // результат отбрасываем; busy уже сброшен в lock(), чужую операцию не трогаем.
                    callback(Result.failure(PasswordException.NotUnlocked()))
                    return@post
                }
                busy = false
                // PW-164: разбор/расшифровка могли идти дольше, чем оставалось до idle-срока;
                // после фоновой операции отсчёт 60 с начинается заново (commit сам снимет таймер
                // через beginPrompt, а ошибка/отчёт оставят этот свежий таймер).
                scheduleIdle()
                applyParsedImport(activity, parsed, callback)
            }
        }, "pw-import-parse").start()
    }

    /** PW-157: применение уже разобранного импорта на main thread (merge → commit). */
    private fun applyParsedImport(activity: Activity, parsed: Result<ParsedImport>, callback: (Result<ImportReport>) -> Unit) {
        parsed.fold(
            onFailure = { error ->
                callback(
                    Result.failure(
                        error as? PasswordException
                            ?: PasswordException.ImportInvalid("Не удалось разобрать файл: ${error.javaClass.simpleName}", error),
                    ),
                )
            },
            onSuccess = { importData ->
                if (importData.entries.isEmpty()) {
                    // Валидных записей нет: ничего не пишем, но отчёт с причинами пропуска показываем.
                    callback(Result.success(ImportReport(importData.format, added = 0, updated = 0, skipped = importData.skipped, errors = importData.errors)))
                    return@fold
                }
                val merged = try {
                    PasswordExport.merge(entries, importData.entries)
                } catch (e: PasswordException) {
                    callback(Result.failure(e))
                    return@fold
                }
                val report = ImportReport(importData.format, merged.added, merged.updated, importData.skipped, importData.errors)
                if (merged.added == 0 && merged.updated == 0) {
                    callback(Result.success(report))
                    return@fold
                }
                commit(activity, merged.entries, { report }, callback)
            },
        )
    }

    // ---------------------------------------------------------------------------------------
    // Полный сброс
    // ---------------------------------------------------------------------------------------

    /**
     * Полный сброс: удалить ключи AndroidKeyStore и файлы vault.json/vault.bak/vault.tmp.
     * Только по явному подтверждению пользователя (экран ошибки/«сбросить хранилище»).
     * Сессия в любом случае блокируется.
     */
    fun wipe() {
        try {
            backend?.wipe()
        } finally {
            // PW-143: индекс — производная vault; после сброса он не должен пережить хранилище.
            clearIndex()
            lock()
        }
    }

    // ---------------------------------------------------------------------------------------

    // ---------------------------------------------------------------------------------------
    // PW-143: обслуживание несекретного индекса
    // ---------------------------------------------------------------------------------------

    /** vault durable записан → индекс повторяет новый список. Сбой записи индекса не ломает сохранение. */
    private fun syncIndex(list: List<PasswordEntry>) {
        try {
            index?.replaceAll(list)
        } catch (_: Exception) {
            // Индекс вспомогательный: in-memory копия уже обновлена, на диске пересоберётся при unlock.
        }
    }

    private fun clearIndex() {
        try {
            index?.clear()
        } catch (_: Exception) {
        }
    }

    // ---------------------------------------------------------------------------------------

    /** Необязательная ссылка в записи: только http(s)-URL, иначе отбрасываем (не тащим мусор в экспорт). */
    private fun cleanHttpUrl(raw: String?): String? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (text.length > 2048) return null
        val uri = try {
            URI(text)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrEmpty()) return null
        return text
    }
}
