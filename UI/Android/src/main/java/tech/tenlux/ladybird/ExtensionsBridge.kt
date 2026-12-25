/*
 * Copyright (c) 2026-present, the TenLux developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.os.Handler
import android.os.Looper

/**
 * 0.4.1+ (lb224): JNI-мост к реестру WebExtensions движка.
 *
 * Нативная сторона — UI/Android/src/main/cpp/LadybirdActivity.cpp:
 * native -> Kotlin идёт через статический [onEvent] (вызывается из UI-потока движка),
 * Kotlin -> native — обычные external-функции. Все методы, кроме [onEvent], вызывать из UI-потока.
 */
object ExtensionsBridge {
    init {
        System.loadLibrary("Ladybird")
    }

    /** JSON-массив установленных расширений (id, name, version, enabled, loaded, load_error, ...). */
    @JvmStatic external fun installedJson(): String?

    /**
     * B1 (lb248): JSON-массив кнопок-действий расширений для вкладки [viewId]:
     * `{id, name, title, popup_url, badge}` — только включённые кнопки, у которых есть попап.
     */
    @JvmStatic external fun actionsJson(viewId: Long): String?

    /** Начать установку XPI из файла (путь на файловой системе приложения). */
    @JvmStatic external fun install(path: String): Boolean

    @JvmStatic external fun answerInstall(requestId: Long, accepted: Boolean)

    @JvmStatic external fun answerPermission(requestId: Long, accepted: Boolean)

    @JvmStatic external fun setEnabled(id: String, enabled: Boolean)

    @JvmStatic external fun remove(id: String)

    /** Повторно показать промпт для установленного, но заблокированного пакета (can_review). */
    @JvmStatic external fun review(id: String)

    /** Разрешены ли неподписанные XPI (extensions.allow_unsigned, по умолчанию false). */
    @JvmStatic external fun isAllowUnsigned(): Boolean

    /** Сохранить в профиле extensions.allow_unsigned и сразу применить к реестру. */
    @JvmStatic external fun setAllowUnsigned(allow: Boolean)

    /**
     * Язык интерфейса (BCP 47, например "ru-RU") для собственных текстов движка о расширениях: промптов установки,
     * запросов разрешений и уведомлений. Русский переводится, остальные локали и незнакомые строки остаются английскими.
     */
    @JvmStatic external fun setUiLocale(locale: String)

    @JvmStatic fun prewarm(): Boolean = true

    private val mainHandler = Handler(Looper.getMainLooper())
    private var listener: ((type: String, requestId: Long, payload: String) -> Unit)? = null

    fun setListener(listener: ((String, Long, String) -> Unit)?) {
        this.listener = listener
    }

    @JvmStatic
    fun onEvent(type: String?, requestId: Long, payload: String?) {
        val eventType = type ?: return
        val eventPayload = payload ?: "{}"
        mainHandler.post { listener?.invoke(eventType, requestId, eventPayload) }
    }
}
