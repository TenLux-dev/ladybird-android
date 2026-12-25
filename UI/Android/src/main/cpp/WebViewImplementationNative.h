/*
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/Mutex.h>
#include <LibCore/Timer.h>
#include <LibGfx/Forward.h>
#include <LibWebView/HeadlessWebView.h>
#include <android/bitmap.h>
#include <jni.h>

namespace Ladybird {

// A view that shows its page in an Android Bitmap. Frames arrive in the view's backing stores, which the Compositor
// paints into in CPU memory while the view is not showing frames in a remote layer.
class WebViewImplementationNative final : public WebView::HeadlessWebView {
public:
    static NonnullOwnPtr<WebViewImplementationNative> create(jobject thiz, Core::AnonymousBuffer theme, Web::DevicePixelSize viewport_size);
    // Вкладка под всплывающее окно: страница уже создана в процессе страницы, поэтому
    // собственную не заводим, а показываем ту же traversable.
    static NonnullOwnPtr<WebViewImplementationNative> create_for_popup(jobject thiz, Core::AnonymousBuffer theme, Web::DevicePixelSize viewport_size, WebView::CanonicalTraversable& traversable);
    virtual ~WebViewImplementationNative() override;

    jobject java_instance() const { return m_java_instance; }

    void paint_into_bitmap(void* android_bitmap_raw, AndroidBitmapInfo const& info);
    void set_frame_target(JNIEnv*, jobject bitmap);

    // Реальный размер экрана в физических пикселях: движок использует его для
    // screen.width/height и для полноэкранной вёрстки (например, мобильного YouTube).
    void set_screen_rect(int width, int height, int available_width, int available_height);
    virtual Optional<ScreenRects> screen_rects() const override;

    void set_viewport_geometry(int width, int height);
    // Zero-copy: the compositor shows frames itself in its AHB swapchain; the UI need not copy them into a bitmap.
    void set_external_presentation_active(bool active) { m_external_presentation_active = active; }
    void set_device_pixel_ratio(double device_pixel_ratio);
    // Частота обновления дисплея (Гц) -> движок maximum_frames_per_second и композитор display_refresh_rate.
    // 0 - не сообщать (движок остаётся на fallback 60).
    void set_display_refresh_rate(double refresh_rate);
    void set_zoom_level(double zoom_level);

    void mouse_event(Web::UIEvents::MouseButton button, bool pressed, float x, float y, float raw_x, float raw_y, int click_count = 1);
    // Движение с зажатой кнопкой: нужно для выделения текста перетаскиванием.
    void mouse_move(Web::UIEvents::MouseButton button, float x, float y, float raw_x, float raw_y);
    // Отправляет Backspace в движок (нужен IME для удаления символов).
    void send_backspace();
    // Клавиатурное событие из Android: key_code — android.view.KeyEvent.KEYCODE_*,
    // code_point — печатный символ (event.unicodeChar), pressed — true для down.
    void key_event(int android_key_code, u32 code_point, u32 modifier_state, bool pressed);
    void wheel_event(float x, float y, double delta_x, double delta_y, int modifiers, int gesture_phase);

    // Настоящие touch-события: 0 = touchstart, 1 = touchmove, 2 = touchend, 3 = touchcancel.
    void touch_event(int type, float x, float y, float raw_x, float raw_y);
    // Выделение и копирование: результат приходит колбэком onSelectedText в Kotlin.
    void select_all();
    void copy_selected_text();
    // Поиск по странице.
    void find_in_page(String const& query);
    void find_in_page_next_match();
    void find_in_page_previous_match();
    void find_in_page_end();
    // Долгое нажатие: просим движок показать контекстное меню в этой точке.
    void context_menu_event(float x, float y);
    // Выход из полноэкранного режима видео (по кнопке Back).
    void exit_fullscreen() { WebView::ViewImplementation::exit_fullscreen(); }

    // Состояние фокуса окна: движок ждёт его, прежде чем обрабатывать getUserMedia и подобное.
    void set_system_focus(bool focused) { set_has_system_focus(focused); }

    // prefers-color-scheme страницы: 0 — авто, 1 — светлая, 2 — тёмная.
    void set_preferred_color_scheme(int scheme);

    // «Версия для ПК»: UA процесса переключается между мобильным и десктопным.
    void set_desktop_mode(bool desktop);

    // B6a (PWA): Web App Manifest текущего документа. request_web_app_manifest запускает
    // (пере)опрос страницы: движок находит <link rel="manifest">, страница скачивает манифест,
    // движок парсит его и разрешает URL. Результат приходит в Kotlin onWebAppManifestChanged(json)
    // (см. WebView::WebAppManifestUpdate) и доступен через web_app_manifest_json().
    // force = true — опросить заново, даже если для этого документа опрос уже был.
    void request_web_app_manifest(bool force);
    // Последний известный JSON состояния манифеста текущего документа ("" — опроса ещё не было).
    String web_app_manifest_json() const { return m_web_app_manifest_json; }

    // PW-138 (M2): выполнить JS в main world верхнего документа и вернуть результат строкой
    // в Kotlin onJsResult(requestId, value, isError). Одна in-flight операция на вкладку —
    // очередь и таймаут живут в WebView.kt; при исключении в скрипте результата не будет.
    // timeout_ms — страховка нативного канала от «зависшего» id: не меньше таймаута Kotlin
    // (иначе результат долгого скрипта отбрасывается), с запасом сверху.
    void evaluate_javascript(String const& script, i32 request_id, i32 timeout_ms);

    // Reader mode: показать HTML из UI как документ about:srcdoc в этой вкладке.
    // Из загруженной вкладки это push в историю (Back возвращает исходную страницу).
    void load_html(String const& html);
    // PW-138: nonce для служебного prompt-транспорта страница→нативка. Пустая строка — выключен
    // (private-вкладки и всё, где PasswordBridge не работает).
    void set_password_nonce(String const& nonce);

    // Системный буфер обмена Android: текст читается и пишется через Kotlin.
    virtual Web::Clipboard::SystemClipboardItem clipboard_item() const override;
    virtual void read_clipboard_item(Function<void(Web::Clipboard::SystemClipboardItem)>) const override;
    virtual void insert_clipboard_item(Web::Clipboard::SystemClipboardItem) override;

    // Забрать колбэк ожидающего запроса разрешения (вызывает JNI после ответа пользователя).
    Optional<Function<void(Web::Permissions::PromptOutcome)>> take_permission_prompt_callback(i32 prompt_id);

    // Сохранённые решения по разрешениям сайтов: список и отзыв.
    String site_permissions_json() const;
    // Отзыв по индексу записи в списке разрешений (см. site_permissions_json).
    void revoke_site_permission(i32 entry_index);
    void reset_site_permissions();

    // Права сайтов из настроек: обычная сессия целиком, без привязки к конкретной вкладке.
    static String all_site_permissions_json();
    // 0 — Allow, 1 — AllowOnce, 2 — Block, 3 — Ask (сброс решения).
    static bool set_site_permission_for_origin(StringView origin, StringView name, i32 decision);
    static bool reset_all_site_permissions_global();

    // Забрать колбэк ожидающего запроса разрешения (вызывает JNI после ответа пользователя).

    static jclass global_class_reference;
    static jmethodID invalidate_layout_method;
    static jmethodID on_load_start_method;
    // 0.3.1: главный фрейм не загрузился (движок показал error page about:error) — URL, который не открылся.
    static jmethodID on_load_failed_method;
    // 0.3.1: главный фрейм завершил загрузку без сетевого сбоя (error page сбоя приходит в on_load_failed).
    static jmethodID on_load_finished_method;
    static jmethodID on_ime_state_method;
    // PW-138: результат evaluateJavascript (requestId, строка или пусто, isError).
    static jmethodID on_js_result_method;
    // PW-138: событие PasswordBridge, пришедшее служебным prompt (nonce, JSON).
    static jmethodID on_password_event_method;
    static jmethodID on_loading_state_method;
    static jmethodID on_navigation_state_method;
    // Фавиконка страницы: PNG-байты (или null, если иконки нет).
    static jmethodID on_favicon_method;
    // Прогресс загрузки: сколько запросов страницы ещё в работе и сколько уже готово.
    static jmethodID on_network_progress_method;
    // Всплывающее окно: просим Kotlin создать вкладку и вернуть её идентификатор.
    static jmethodID on_new_web_view_method;
    // Выделенный текст страницы (для «Копировать»).
    static jmethodID on_selected_text_method;
    // Поиск по странице: текущее совпадение и всего (всего = -1, если неизвестно).
    static jmethodID on_find_in_page_method;
    static jmethodID on_fullscreen_changed_method;
    static jmethodID on_screen_orientation_lock_method;
    // Страница просит выбрать файлы: JSON-массив accept-токенов и флаг «несколько».
    static jmethodID on_file_picker_requested_method;
    // JS-диалоги страницы.
    static jmethodID on_alert_dialog_method;
    static jmethodID on_confirm_dialog_method;
    static jmethodID on_prompt_dialog_method;
    static jmethodID on_set_prompt_text_method;
    static jmethodID on_accept_dialog_method;
    static jmethodID on_dismiss_dialog_method;
    // Выпадающий список <select>: элементы JSON-массивом.
    static jmethodID on_select_dropdown_method;
    // Поля форм: заголовок страницы, выбор даты/времени и цвета.
    static jmethodID on_title_change_method;
    static jmethodID on_request_date_picker_method;
    static jmethodID on_request_color_picker_method;
    // Screen Wake Lock: страница просит не гасить экран (видео, презентации).
    static jmethodID on_screen_wake_lock_changed_method;
    // Запрос разрешения сайта: id в Kotlin, имя разрешения и origin.
    static jmethodID on_permission_prompt_method;
    static jmethodID on_cancel_permission_prompt_method;
    // Запрос разрешения сайта: id в Kotlin, имя разрешения и origin.
    // Буфер обмена: чтение и запись системного текста.
    static jmethodID get_clipboard_text_method;
    static jmethodID set_clipboard_text_method;
    // Результат пробного touchmove: true — страница отменила touch и владеет жестом.
    static jmethodID on_touch_move_handled_method;
    static jmethodID on_process_died_method;
    // Контекстное меню (долгое нажатие): вид, ссылка, адрес страницы, выделенный текст.
    static jmethodID on_context_menu_method;
    // Окно закрыто страницей (window.close) — вкладку пора убрать.
    static jmethodID on_close_method;
    // B6a (PWA): состояние Web App Manifest документа — JSON (см. WebView::WebAppManifestUpdate).
    static jmethodID on_web_app_manifest_method;

private:
    WebViewImplementationNative(jobject thiz, Core::AnonymousBuffer theme, Web::DevicePixelSize viewport_size);

    // PW-138: отдать результат/ошибку evaluateJavascript в Kotlin onJsResult.
    void deliver_js_result(i32 request_id, String const& text, bool is_error);
    // Привязать к этой вкладке уже созданную движком traversable.
    void attach_traversable(WebView::CanonicalTraversable& traversable);
    // Общая часть создания вкладки: консоль и отрисовка в CPU-память.
    void finish_setup();

    // B6a (PWA): Web App Manifest.
    void cancel_web_app_manifest_timers();
    void reset_web_app_manifest_for_navigation(URL::URL const& document_url);
    void start_web_app_manifest_probe();
    void on_web_app_manifest_probe_payload(u64 probe_id, StringView payload_json);
    void deliver_web_app_manifest(String const& json);

    // ^WebView::ViewImplementation
    virtual void did_accept_presented_backing_store(i32 bitmap_id, Gfx::IntRect damage_rect) override;
    // Движок сообщает о смене состояния вкладки: обновляем доступность кнопок назад/вперёд.
    virtual void did_change_state() override;
    // Движок просит показать контекстное меню — отдаём данные в Kotlin.
    virtual void did_request_context_menu(WebView::ContextMenuRequest) override;

    jobject m_java_instance;
    Web::DevicePixelRect m_screen_rect;
    Web::DevicePixelRect m_available_screen_rect;
    bool m_have_screen_rect { false };

    // Ожидающие ответа запросы разрешений от сайтов: id → колбэк движка.
    HashMap<i32, Function<void(Web::Permissions::PromptOutcome)>> m_permission_prompt_callbacks;
    i32 m_next_permission_prompt_id { 1 };
    // «Версия для ПК»: сохранённое состояние (в теге его нет в базе).
    bool m_desktop_mode { false };

    // PW-138: id единственной in-flight JS-операции (0 — результата никто не ждёт) и nonce
    // prompt-транспорта. Оба поля читаются/пишутся только в UI-потоке (ALooper main looper):
    // JNI-вызовы приходят из Kotlin main, колбэки движка — из того же event loop.
    i32 m_pending_js_request_id { 0 };
    // Страховочный таймер «зависшего» запроса (результат может не прийти при исключении в JS).
    RefPtr<Core::Timer> m_js_result_timer;
    String m_password_nonce;

    // Счётчики сетевых запросов текущей загрузки для полосы прогресса.
    int m_active_requests { 0 };
    int m_finished_requests { 0 };
    Gfx::IntSize m_bitmap_size;
    // Собственная копия последнего кадра (RGBA8888): читать буфер кадра в момент Java-отрисовки небезопасно.
    // Последние кадры вкладки: защита от двойного unmap при отзыве буфера Compositor. Живут вместе
    // с вкладкой, а не в статике процесса (иначе после закрытия вкладки висели ~20 МБ).
    Vector<RefPtr<Gfx::Bitmap>> m_kept_frames;
    ByteBuffer m_snapshot;
    int m_snapshot_width { 0 };

    // Целевой Android Bitmap: кадр копируется прямо в его пиксели, второй проход не нужен.
    jobject m_target_bitmap_global { nullptr };
    int m_target_width { 0 };
    int m_target_height { 0 };
    bool m_target_frame_ready { false };
    bool m_external_presentation_active { false };

    // B6a (PWA): Web App Manifest текущего документа. Генерация растёт на каждый новый документ
    // (on_url_change), чтобы поздние ответы зонда от прошлой страницы отбрасывались; pending —
    // id единственного зонда в полёте. Результат хранится как готовый JSON для Kotlin-геттера.
    String m_web_app_manifest_json;
    u64 m_web_app_manifest_generation { 0 };
    u64 m_web_app_manifest_next_probe_id { 1 };
    Optional<u64> m_web_app_manifest_pending_probe;
    bool m_web_app_manifest_probed { false };
    int m_web_app_manifest_retries { 0 };
    // MonotonicTime::milliseconds() момента отправки зонда: по задержке ответа решаем, ретраить ли "none".
    i64 m_web_app_manifest_probe_started_ms { 0 };
    // Консоль обрезает строковые аргументы до 1024 UTF-16 code units, поэтому зонд шлёт JSON
    // кусками по 700 символов; здесь они собираются обратно (ключ — id зонда в полёте).
    u64 m_web_app_manifest_chunk_probe { 0 };
    u64 m_web_app_manifest_chunk_total { 0 };
    u64 m_web_app_manifest_chunks_received { 0 };
    Vector<String> m_web_app_manifest_chunk_parts;
    static constexpr int web_app_manifest_max_retries { 2 };
    RefPtr<Core::Timer> m_web_app_manifest_auto_probe_timer;
    RefPtr<Core::Timer> m_web_app_manifest_retry_timer;
    RefPtr<Core::Timer> m_web_app_manifest_timeout_timer;

    // Снимок согласован только после копирования целого кадра.
    bool m_snapshot_valid { false };
    int m_snapshot_height { 0 };
    // Кадр копируется в потоке IPC/EventLoop, а читается в Java-потоке при отрисовке.
    Mutex m_snapshot_mutex;
};

}
