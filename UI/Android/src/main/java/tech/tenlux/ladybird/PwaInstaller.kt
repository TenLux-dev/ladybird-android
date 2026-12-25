/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.util.Log
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * B6b: установка PWA / добавление ярлыка.
 *
 * Что делает installAsync:
 *  1) на фоне скачивает иконки манифеста (best_icon / best_maskable_icon / icon_192/512;
 *     если ничего не скачалось — favicon вкладки), строит legacy 192×192 и adaptive (из maskable);
 *  2) сохраняет PNG в filesDir/pwa/<id>/;
 *  3) на главном потоке просит лаунчер закрепить ярлык (ShortcutManager.requestPinShortcut, API 26+;
 *     иначе/если лаунчер не поддерживает — legacy-бродкаст INSTALL_SHORTCUT, best-effort);
 *  4) B6f: запись в PinnedSitesStore пишется только после подтверждения лаунчера
 *     (PendingIntent-колбэк → PwaPinReceiver → onPinConfirmed). Отмена диалога «Создание ярлыка»
 *     или таймаут → ok=false, via="cancelled", запись не появляется. Исключения: уже существующий
 *     pinned-ярлык, только что включённый обратно (via="shortcut-reenabled": значок уже рабочий),
 *     и legacy-бродкаст (подтверждения нет вовсе).
 *
 * PWA (kind=pwa) → ярлык открывает PwaActivity (отдельное окно без адресной строки).
 * Ярлык (kind=shortcut) → ярлык открывает обычную вкладку LadybirdActivity.
 */
object PwaInstaller {
    private const val TAG = "LadybirdPwa"
    private const val ACTION_PIN_RESULT = "tech.tenlux.ladybird.action.PWA_PIN_RESULT"
    private const val EXTRA_SITE_ID = "site_id"
    private const val EXTRA_SITE_NAME = "site_name"
    const val LEGACY_INSTALL_SHORTCUT = "com.android.launcher.action.INSTALL_SHORTCUT"

    // Имена extras, которые понимает PwaActivity.
    const val EXTRA_PWA_ID = "tech.tenlux.ladybird.extra.PWA_ID"
    const val EXTRA_PWA_URL = "tech.tenlux.ladybird.extra.PWA_URL"

    private const val ICON_SIZE = 192
    private const val ADAPTIVE_SIZE = 432
    private const val MAX_ICON_BYTES = 4 * 1024 * 1024
    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val READ_TIMEOUT_MS = 5_000
    /** B6f: сколько ждём колбэк лаунчера после возврата Activity из диалога «Создание ярлыка». */
    private const val PIN_RESUME_GRACE_MS = 1_000L
    /** B6f: абсолютный предохранитель ожидания подтверждения pin (на случай, если onResume не придёт). */
    private const val PIN_TIMEOUT_MS = 180_000L

    /** B6f: запрос pin принят ShortcutManager, но лаунчер ещё не подтвердил его (ждём PwaPinReceiver). */
    private class PendingPin(val site: PinnedSite, val iconSource: String, val onDone: (InstallResult) -> Unit) {
        var done = false
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingPin: PendingPin? = null
    private var pinTimeout: Runnable? = null
    private var pinResumeCheck: Runnable? = null

    /** B6f: последний запрошенный pin — нужен, если колбэк лаунчера пришёл уже после отмены ожидания. */
    private var lastRequestedSite: PinnedSite? = null

    data class Icons(val legacy: Bitmap?, val maskable: Bitmap?, val source: String)

    data class PinResult(val ok: Boolean, val via: String, val message: String = "")

    data class InstallResult(val ok: Boolean, val site: PinnedSite?, val via: String, val message: String)

    /** Итог установки с готовыми растровыми иконками (для меню/диалога). */
    private data class Prepared(
        val site: PinnedSite,
        val legacyIcon: Bitmap?,
        val adaptiveIcon: Bitmap?,
        val icons: Icons,
    )

    // ------------------------------------------------------------------
    // Поиск/иконки
    // ------------------------------------------------------------------

    /**
     * Скачивает иконки по URL из моста B6a. Порядок: best_icon → icon_512 → icon_192 →
     * maskable_icon_512 → maskable_icon_192 → best_maskable_icon; в конце — favicon вкладки.
     * Блокирующий вызов (сеть) — только из фонового потока.
     */
    fun fetchIcons(manifest: PwaManifest, fallbackFavicon: ByteArray?): Icons {
        var legacy: Bitmap? = null
        var source = "none"
        val legacyCandidates = listOfNotNull(
            manifest.bestIcon, manifest.icon512, manifest.icon192,
            manifest.maskableIcon512, manifest.maskableIcon192, manifest.bestMaskableIcon,
        ).distinct()
        for (url in legacyCandidates) {
            val bmp = downloadBitmap(url) ?: continue
            legacy = bmp
            source = "manifest:$url"
            break
        }
        if (legacy == null && fallbackFavicon != null && fallbackFavicon.isNotEmpty()) {
            val fav = try {
                BitmapFactory.decodeByteArray(fallbackFavicon, 0, fallbackFavicon.size)
            } catch (_: Throwable) {
                null
            }
            if (fav != null) {
                legacy = fav
                source = "favicon"
            }
        }

        var maskable: Bitmap? = null
        val maskableCandidates = listOfNotNull(
            manifest.bestMaskableIcon, manifest.maskableIcon512, manifest.maskableIcon192,
        ).distinct()
        for (url in maskableCandidates) {
            val bmp = downloadBitmap(url) ?: continue
            maskable = bmp
            break
        }
        return Icons(legacy = legacy, maskable = maskable, source = source)
    }

    private fun downloadBitmap(url: String): Bitmap? {
        if (!PwaUrls.isHttp(url)) return null
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "image/png,image/webp,image/*;q=0.8,*/*;q=0.5")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android ${Build.VERSION.RELEASE}) Limes")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.i(TAG, "icon http $code: $url")
                return null
            }
            val bytes = conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_ICON_BYTES) return null
                }
                out.toByteArray()
            }
            if (bytes.isEmpty()) null else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (error: Throwable) {
            Log.i(TAG, "icon fetch failed: $url (${error.message})")
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    /** Legacy-иконка 192×192: вписать исходник целиком (без обрезки), прозрачный фон. */
    fun scaleLegacyIcon(source: Bitmap, size: Int = ICON_SIZE): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val scale = minOf(size.toFloat() / source.width.coerceAtLeast(1), size.toFloat() / source.height.coerceAtLeast(1))
        val w = (source.width * scale).toInt().coerceAtLeast(1)
        val h = (source.height * scale).toInt().coerceAtLeast(1)
        val left = (size - w) / 2
        val top = (size - h) / 2
        canvas.drawBitmap(source, null, Rect(left, top, left + w, top + h), paint)
        return out
    }

    /**
     * Adaptive-иконка из maskable-источника: фон — background_color (или theme_color, или
     * нейтральный тёмный), maskable растягивается на весь 432×432 холст (у maskable-иконок
     * безопасная зона уже внутри центральных 80%). Система сама вырежет форму лаунчера.
     */
    fun buildAdaptiveIcon(maskable: Bitmap, background: Int?): Bitmap {
        val size = ADAPTIVE_SIZE
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val bg = if (background != null && Color.alpha(background) == 255) background else 0xFF202124.toInt()
        canvas.drawColor(bg)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val scale = maxOf(size.toFloat() / maskable.width.coerceAtLeast(1), size.toFloat() / maskable.height.coerceAtLeast(1))
        val w = (maskable.width * scale).toInt().coerceAtLeast(1)
        val h = (maskable.height * scale).toInt().coerceAtLeast(1)
        val left = (size - w) / 2
        val top = (size - h) / 2
        canvas.drawBitmap(maskable, null, Rect(left, top, left + w, top + h), paint)
        return out
    }

    /** Сохраняет иконки в filesDir/pwa/<id>/; возвращает пару абсолютных путей (или ""). */
    fun saveIconFiles(context: Context, id: String, legacy: Bitmap?, maskable: Bitmap?): Pair<String, String> {
        if (legacy == null && maskable == null) return Pair("", "")
        val dir = File(File(context.filesDir, "pwa"), id)
        if (!dir.exists() && !dir.mkdirs()) return Pair("", "")
        val legacyPath = if (legacy != null) writePng(File(dir, "icon.png"), legacy) else ""
        val maskablePath = if (maskable != null) writePng(File(dir, "maskable.png"), maskable) else ""
        return Pair(legacyPath, maskablePath)
    }

    private fun writePng(file: File, bitmap: Bitmap): String = try {
        val tmp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(tmp).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
        file.absolutePath
    } catch (error: Throwable) {
        Log.w(TAG, "icon save failed: ${file.absolutePath}: ${error.message}")
        ""
    }

    // ------------------------------------------------------------------
    // Интенты запуска и ярлыки
    // ------------------------------------------------------------------

    /** Интент запуска записи: PWA → PwaActivity, ярлык → LadybirdActivity (обычная вкладка). */
    fun launchIntent(context: Context, site: PinnedSite): Intent {
        val uri = Uri.parse(site.url)
        return if (site.isPwa) {
            Intent(Intent.ACTION_VIEW, uri).apply {
                setClass(context, PwaActivity::class.java)
                putExtra(EXTRA_PWA_ID, site.id)
                putExtra(EXTRA_PWA_URL, site.url)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Intent.ACTION_VIEW, uri).apply {
                setClass(context, LadybirdActivity::class.java)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun open(context: Context, site: PinnedSite) {
        try {
            context.startActivity(launchIntent(context, site))
        } catch (error: Throwable) {
            Log.w(TAG, "open pinned site failed: ${error.message}")
            Toast.makeText(context, R.string.pwa_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    fun shortcutId(siteId: String): String = "limes-pwa-$siteId"

    private fun shortLabel(name: String): String {
        val clean = name.trim().ifEmpty { "Limes" }
        return if (clean.length <= 24) clean else clean.substring(0, 23).trimEnd() + "…"
    }

    /**
     * B6f: просит лаунчер закрепить ярлык. API 26+: ShortcutManager.requestPinShortcut (с нашим
     * иконным Bitmap/Adaptive); если API < 26 или лаунчер не поддерживает pin — legacy-бродкаст
     * com.android.launcher.action.INSTALL_SHORTCUT (best-effort, подтверждения нет).
     *
     * B6f: «Убрать из списка» отключает pinned-ярлык (disableShortcuts), но не удаляет его: на Moto
     * значок остаётся на главном экране, но не реагирует на тап. Повторный requestPinShortcut с тем же
     * id падает «already exists but disabled», а при уже включённом pinned-ярлыке хотя и возвращает
     * requested=true с немедленным колбэком, лаунчер всё равно показывает диалог «Создание ярлыка» и
     * добавляет второй значок. Поэтому для существующего pinned-ярлыка pin не запрашиваем вовсе:
     *  - отключённый → enableShortcuts(id): значок на главном экране снова рабочий; via="shortcut-reenabled";
     *  - включённый («Обновить ярлык») → значок уже на месте; via="shortcut-already-pinned", обновляется
     *    только запись в store.
     * Для нового ярлыка (pinned нет) — обычный requestPinShortcut с диалогом и ожиданием колбэка
     * (onPinConfirmed). На API 26+ ошибка requestPinShortcut больше НЕ подменяется legacy-бродкастом:
     * Moto его игнорирует, а запись в store помечалась установленной без значка. Ошибка → PinResult(ok=false),
     * запись не пишется. Должно вызываться на главном потоке.
     */
    fun pinShortcut(context: Context, site: PinnedSite, legacyIcon: Bitmap?, adaptiveIcon: Bitmap?): PinResult {
        val launch = launchIntent(context, site)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(ShortcutManager::class.java)
            if (manager == null || !manager.isRequestPinShortcutSupported) {
                Log.i(TAG, "requestPinShortcut not supported by launcher, trying legacy broadcast")
                return legacyInstallShortcut(context, site, launch, legacyIcon ?: adaptiveIcon)
            }
            val info = buildShortcutInfo(context, site, launch, legacyIcon, adaptiveIcon)
            val callback = pinCallback(context, site)
            // B6f: если ярлык с нашим id уже pinned в ShortcutManager — НЕ зовём requestPinShortcut:
            //  - отключённый после «Убрать из списка» (disableShortcuts) включаем обратно
            //    (enableShortcuts) — существующий значок на главном экране снова рабочий;
            //  - включённый («Обновить ярлык» / повторная установка) уже на месте и работает.
            // На Moto 21.12 requestPinShortcut для уже pinned-ярлыка возвращал requested=true, колбэк
            // приходил сразу, но лаунчер всё равно показывал диалог «Создание ярлыка» и по подтверждению
            // добавлял ВТОРОЙ значок с тем же id (на главном экране оказывалось 2 иконки) — поэтому
            // для существующего pinned-ярлыка pin не запрашиваем вовсе.
            try {
                val existing = manager.getShortcuts(ShortcutManager.FLAG_MATCH_PINNED or ShortcutManager.FLAG_MATCH_DYNAMIC)
                    ?.firstOrNull { it.id == info.id }
                if (existing != null && existing.isPinned) {
                    if (!existing.isEnabled) {
                        manager.enableShortcuts(listOf(info.id))
                        Log.i(TAG, "pin: re-enabled disabled pinned shortcut id=${info.id} (was disabled by «Убрать из списка») — existing icon restored, no new pin requested")
                        return PinResult(true, "shortcut-reenabled", "reenabled")
                    }
                    Log.i(TAG, "pin: shortcut id=${info.id} already pinned+enabled — existing icon kept, no new pin requested")
                    return PinResult(true, "shortcut-already-pinned", "already pinned")
                }
            } catch (error: Throwable) {
                Log.w(TAG, "pin: inspect existing shortcut failed: ${error.message}")
            }
            try {
                val requested = manager.requestPinShortcut(info, callback.intentSender)
                Log.i(TAG, "requestPinShortcut id=${site.id} kind=${site.kind} requested=$requested name='${site.name}'")
                if (requested)
                    return PinResult(true, "shortcut-manager", "")
                Log.w(TAG, "requestPinShortcut rejected by launcher (requested=false)")
                return PinResult(false, "shortcut-manager", "request rejected")
            } catch (error: Throwable) {
                val message = error.message.orEmpty()
                Log.w(TAG, "requestPinShortcut failed: ${error.message}")
                // Гонка: ярлык уже pinned (enabled) — значок на месте, считаем установленным без диалога.
                if (message.contains("already exists but pinned")) {
                    Log.i(TAG, "pin: shortcut id=${info.id} already exists and is pinned — existing icon kept")
                    return PinResult(true, "shortcut-already-pinned", message)
                }
                // getShortcuts не показал отключённый pinned-ярлык — включаем по факту ошибки.
                if (message.contains("already exists but disabled")) {
                    try {
                        manager.enableShortcuts(listOf(info.id))
                        Log.i(TAG, "pin: re-enabled disabled shortcut id=${info.id} after failed pin — existing icon restored")
                        return PinResult(true, "shortcut-reenabled", message)
                    } catch (enableError: Throwable) {
                        Log.w(TAG, "pin: enableShortcuts failed: ${enableError.message}")
                    }
                }
                // B6f: на API 26+ ошибку pin НЕ подменяем legacy-бродкастом: Moto его игнорирует, а
                // store помечался установленным без значка. Честный отказ — запись не пишется.
                return PinResult(false, "shortcut-manager", message.ifEmpty { "pin failed" })
            }
        }
        return legacyInstallShortcut(context, site, launch, legacyIcon ?: adaptiveIcon)
    }

    private fun buildShortcutInfo(context: Context, site: PinnedSite, launch: Intent, legacyIcon: Bitmap?, adaptiveIcon: Bitmap?): ShortcutInfo {
        val builder = ShortcutInfo.Builder(context, shortcutId(site.id))
            .setShortLabel(shortLabel(site.name))
            .setLongLabel(site.name.ifEmpty { shortLabel(site.name) })
            .setIntent(launch)
        val icon: Icon? = when {
            adaptiveIcon != null -> Icon.createWithAdaptiveBitmap(adaptiveIcon)
            legacyIcon != null -> Icon.createWithBitmap(legacyIcon)
            else -> null
        }
        if (icon != null) builder.setIcon(icon)
        // PersistableBundle: пометка для отладки, какой это вид ярлыка.
        builder.setExtras(PersistableBundle().apply { putString("limes_kind", site.kind) })
        return builder.build()
    }

    private fun pinCallback(context: Context, site: PinnedSite): android.app.PendingIntent =
        android.app.PendingIntent.getBroadcast(
            context,
            site.id.hashCode(),
            Intent(context, PwaPinReceiver::class.java).apply {
                action = ACTION_PIN_RESULT
                putExtra(EXTRA_SITE_ID, site.id)
                putExtra(EXTRA_SITE_NAME, site.name)
            },
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )

    // ------------------------------------------------------------------
    // B6f: подтверждение pin от лаунчера (не пишем в store до колбэка)
    // ------------------------------------------------------------------

    private fun cancelPinTimers() {
        pinTimeout?.let { mainHandler.removeCallbacks(it) }
        pinResumeCheck?.let { mainHandler.removeCallbacks(it) }
        pinTimeout = null
        pinResumeCheck = null
    }

    private fun schedulePinTimeout(pending: PendingPin) {
        pinTimeout?.let { mainHandler.removeCallbacks(it) }
        val timeout = Runnable {
            if (pendingPin === pending && !pending.done) {
                pending.done = true
                pendingPin = null
                cancelPinTimers()
                Log.w(TAG, "pin not confirmed: timeout ${PIN_TIMEOUT_MS} ms id=${pending.site.id}")
                pending.onDone(InstallResult(false, pending.site, "cancelled", "pin timeout"))
            }
        }
        pinTimeout = timeout
        mainHandler.postDelayed(timeout, PIN_TIMEOUT_MS)
    }

    /**
     * B6f: лаунчер подтвердил закрепление (PendingIntent → PwaPinReceiver). Только теперь запись
     * попадает в PinnedSitesStore и onDone получает ok=true. Возвращает true, если колбэк завершил
     * ожидающую установку (тогда PwaPinReceiver не показывает свой toast — его покажет UI установки).
     */
    fun onPinConfirmed(context: Context, siteId: String): Boolean {
        val pending = pendingPin
        if (pending != null && pending.site.id == siteId && !pending.done) {
            pending.done = true
            pendingPin = null
            cancelPinTimers()
            val site = pending.site
            PinnedSitesStore(context).upsert(site)
            Log.i(
                TAG,
                "installed id=${site.id} kind=${site.kind} name='${site.name}' url=${site.url} scope=${site.scope} " +
                    "display=${site.display} theme=${site.themeColor} bg=${site.backgroundColor} icon=${pending.iconSource} " +
                    "via=shortcut-manager (confirmed by launcher callback)",
            )
            pending.onDone(InstallResult(true, site, "shortcut-manager", ""))
            return true
        }
        // Поздний колбэк (после отмены по onResume/таймауту): ярлык всё-таки закреплён — возвращаем
        // запись, чтобы значок работал. После «Убрать из списка» lastRequestedSite очищен — не воскрешаем.
        val late = lastRequestedSite
        if (late != null && late.id == siteId) {
            PinnedSitesStore(context).upsert(late)
            Log.i(TAG, "pin callback after pending cleared: store record restored id=$siteId kind=${late.kind}")
        }
        return false
    }

    /**
     * B6f: вызывать из Activity.onResume. Если шёл запрос pin и Activity вернулась из диалога
     * «Создание ярлыка», а подтверждение так и не пришло (пользователь отменил/закрыл диалог) —
     * завершаем установку как отменённую: запись в store не пишется, тоста об успехе нет.
     * Колбэку даём короткую фору: broadcast может прийти чуть позже onResume.
     */
    fun onHostResumed() {
        val pending = pendingPin ?: return
        if (pending.done) return
        pinResumeCheck?.let { mainHandler.removeCallbacks(it) }
        val check = Runnable {
            if (pendingPin === pending && !pending.done) {
                pending.done = true
                pendingPin = null
                cancelPinTimers()
                Log.w(TAG, "pin not confirmed: launcher prompt cancelled/dismissed id=${pending.site.id}")
                pending.onDone(InstallResult(false, pending.site, "cancelled", "pin not confirmed"))
            }
        }
        pinResumeCheck = check
        mainHandler.postDelayed(check, PIN_RESUME_GRACE_MS)
    }

    private fun legacyInstallShortcut(context: Context, site: PinnedSite, launch: Intent, icon: Bitmap?): PinResult {
        return try {
            val legacy = Intent(LEGACY_INSTALL_SHORTCUT).apply {
                putExtra(Intent.EXTRA_SHORTCUT_INTENT, launch)
                putExtra(Intent.EXTRA_SHORTCUT_NAME, site.name.ifEmpty { shortLabel(site.name) })
                putExtra("duplicate", false)
                if (icon != null) putExtra(Intent.EXTRA_SHORTCUT_ICON, icon)
            }
            context.sendBroadcast(legacy)
            Log.i(TAG, "legacy INSTALL_SHORTCUT broadcast sent id=${site.id} kind=${site.kind}")
            PinResult(true, "legacy-broadcast", "")
        } catch (error: Throwable) {
            Log.w(TAG, "legacy INSTALL_SHORTCUT failed: ${error.message}")
            PinResult(false, "none", error.message ?: "pin failed")
        }
    }

    /**
     * Удаление записи («Убрать из списка»): забываем в store и просим ShortcutManager отключить
     * pinned-ярлык (если умеет). Программно удалить pinned-ярлык Android не даёт: значок остаётся
     * на главном экране неактивным (у Moto — видимым, но не реагирует на тап) до долгого нажатия.
     * B6f: при повторной установке того же PWA pinShortcut сначала делает enableShortcuts и
     * возвращает ярлык в рабочее состояние (см. pinShortcut).
     */
    fun forget(context: Context, site: PinnedSite): Boolean {
        val removed = PinnedSitesStore(context).remove(site.id)
        if (lastRequestedSite?.id == site.id) lastRequestedSite = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                context.getSystemService(ShortcutManager::class.java)?.disableShortcuts(listOf(shortcutId(site.id)))
            } catch (_: Throwable) {
            }
        }
        return removed
    }

    // ------------------------------------------------------------------
    // Установка
    // ------------------------------------------------------------------

    /**
     * Полный цикл установки/добавления ярлыка. Сеть и запись файлов — на фоне, закрепление
     * ярлыка и запись в store — на главном потоке; onDone вызывается на главном потоке.
     */
    fun installAsync(
        activity: Activity,
        kind: String,
        manifest: PwaManifest,
        pageUrl: String,
        pageTitle: String,
        fallbackFavicon: ByteArray?,
        onDone: (InstallResult) -> Unit,
    ) {
        val appContext = activity.applicationContext
        val main = Handler(Looper.getMainLooper())
        Thread({
            try {
                val prepared = prepare(appContext, kind, manifest, pageUrl, pageTitle, fallbackFavicon)
                main.post {
                    if (activity.isFinishing || activity.isDestroyed) {
                        onDone(InstallResult(false, prepared.site, "cancelled", ""))
                        return@post
                    }
                    val pin = pinShortcut(activity, prepared.site, prepared.legacyIcon, prepared.adaptiveIcon)
                    if (!pin.ok) {
                        Log.w(TAG, "install failed: pin not possible (via=${pin.via} ${pin.message})")
                        onDone(InstallResult(false, prepared.site, pin.via, pin.message))
                        return@post
                    }
                    if (pin.via == "shortcut-manager") {
                        // B6f: запрос pin принят, но лаунчер ещё не подтвердил. НЕ пишем в store и не
                        // зовём onDone, пока не придёт PwaPinReceiver (onPinConfirmed). Отмена диалога
                        // или таймаут → onDone(false, via="cancelled"); запись не появляется.
                        lastRequestedSite = prepared.site
                        val pending = PendingPin(prepared.site, prepared.icons.source, onDone)
                        pendingPin = pending
                        schedulePinTimeout(pending)
                        Log.i(
                            TAG,
                            "pin requested id=${prepared.site.id} kind=${prepared.site.kind} name='${prepared.site.name}' " +
                                "— waiting for launcher confirmation (store not written yet)",
                        )
                        return@post
                    }
                    // via="shortcut-reenabled": отключённый после «Убрать из списка» pinned-ярлык только
                    // что включён обратно — значок на главном экране снова рабочий, диалог/колбэк не нужны.
                    // via="shortcut-already-pinned": ярлык уже был pinned и включён («Обновить ярлык») —
                    // значок на месте, обновляем только запись в store (без второго значка).
                    // via="legacy-broadcast": API<26 или лаунчер без pin API — отправка бродкаста без
                    // возможности подтверждения (best-effort, как и раньше).
                    PinnedSitesStore(appContext).upsert(prepared.site)
                    val viaNote = when (pin.via) {
                        "shortcut-reenabled" -> " (existing disabled shortcut re-enabled — icon restored)"
                        "shortcut-already-pinned" -> " (shortcut already pinned+enabled — record refreshed, icon kept)"
                        "legacy-broadcast" -> " (best-effort, no confirmation available)"
                        else -> ""
                    }
                    Log.i(
                        TAG,
                        "installed id=${prepared.site.id} kind=${prepared.site.kind} name='${prepared.site.name}' " +
                            "url=${prepared.site.url} scope=${prepared.site.scope} display=${prepared.site.display} " +
                            "theme=${prepared.site.themeColor} bg=${prepared.site.backgroundColor} icon=${prepared.icons.source} " +
                            "via=${pin.via}$viaNote",
                    )
                    onDone(InstallResult(true, prepared.site, pin.via, ""))
                }
            } catch (error: Throwable) {
                Log.w(TAG, "install exception: ${error.message}")
                main.post { onDone(InstallResult(false, null, "error", error.message ?: "error")) }
            }
        }, "limes-pwa-install").start()
    }

    private fun prepare(
        context: Context,
        kind: String,
        manifest: PwaManifest,
        pageUrl: String,
        pageTitle: String,
        fallbackFavicon: ByteArray?,
    ): Prepared {
        val isPwa = kind == PinnedSite.KIND_PWA
        val launchUrl = if (isPwa) manifest.launchUrl(pageUrl) else pageUrl
        val scope = if (isPwa) manifest.effectiveScope(launchUrl) else ""
        val key = PinnedSitesStore.keyFor(kind, launchUrl, scope)
        val id = PinnedSitesStore.idFor(key)
        val name = manifest.appLabel(pageTitle, pageUrl)
        val icons = fetchIcons(manifest, fallbackFavicon)
        val legacyFull = icons.legacy?.let { scaleLegacyIcon(it, ICON_SIZE) }
        val bg = manifest.backgroundColorArgb ?: manifest.themeColorArgb
        val adaptive = if (isPwa) icons.maskable?.let { buildAdaptiveIcon(it, bg) } else null
        val (iconPath, maskablePath) = saveIconFiles(context, id, legacyFull, adaptive)
        val site = PinnedSite(
            id = id,
            kind = kind,
            url = launchUrl,
            scope = scope,
            name = name,
            display = if (isPwa) manifest.display.ifEmpty { "standalone" } else "browser",
            themeColor = manifest.themeColorArgb,
            backgroundColor = manifest.backgroundColorArgb,
            iconPath = iconPath,
            maskablePath = maskablePath,
            manifestUrl = manifest.manifestUrl,
            createdAt = System.currentTimeMillis(),
        )
        return Prepared(site, legacyFull, adaptive, icons)
    }
}

/**
 * B6b: результат закрепления ярлыка от лаунчера (PendingIntent-колбэк requestPinShortcut).
 * B6f: это единственный сигнал, что ярлык действительно закреплён. PwaInstaller.onPinConfirmed
 * пишет запись в PinnedSitesStore и завершает установку; свой toast приёмник показывает только
 * для «поздних»/чужих колбэков, когда ожидающей установки уже нет.
 */
class PwaPinReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getStringExtra("site_id").orEmpty()
        val name = intent?.getStringExtra("site_name").orEmpty()
        val appContext = context.applicationContext
        val handled = PwaInstaller.onPinConfirmed(appContext, id)
        Log.i("LadybirdPwa", "pin callback: launcher confirmed shortcut id=$id name='$name' handled=$handled")
        if (!handled && name.isNotEmpty()) {
            try {
                Toast.makeText(appContext, appContext.getString(R.string.pwa_shortcut_added), Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
            }
        }
    }
}
