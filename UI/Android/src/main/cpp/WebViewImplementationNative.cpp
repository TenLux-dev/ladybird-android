/*
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <AK/String.h>
#include <LibWebCommon/Loader/UserAgent.h>
#include "WebViewImplementationNative.h"
#include "JNIHelpers.h"
#include <AK/Format.h>
#include <AK/JsonArray.h>
#include <AK/JsonObject.h>
#include <AK/StringBuilder.h>
#include <AK/Time.h>
#if defined(__aarch64__)
#    include <arm_neon.h>
#endif
#include <LibCore/EventLoop.h>
#include <LibCore/Timer.h>
#include <LibFileSystem/FileSystem.h>
#include <LibGfx/Bitmap.h>
#include <LibGfx/ImageFormats/PNGWriter.h>
#include <LibGfx/SharedImageBuffer.h>
#include <LibWebCommon/Clipboard/SystemClipboard.h>
#include <LibWebCommon/Page/InputEvent.h>
#include <LibWebCommon/Permissions/Permissions.h>
#include <LibWebCommon/WebView/ConsoleOutput.h>
#include <LibWebView/PageBackingStores.h>
#include <LibWebView/ViewImplementation.h>
#include <LibWebView/WebAppManifest.h>
#include <LibWebView/Application.h>
#include <LibWebView/MediaSessionCoordinator.h>
#include <LibWebCommon/Bindings/MediaSession.h>
#include <LibURL/Parser.h>
#include <LibURL/URL.h>
#include <android/bitmap.h>
#include <sys/mman.h>
#include <unistd.h>
#include <jni.h>

namespace Ladybird {

NonnullOwnPtr<WebViewImplementationNative> WebViewImplementationNative::create(jobject thiz, Core::AnonymousBuffer theme, Web::DevicePixelSize viewport_size)
{
    auto view = adopt_own(*new WebViewImplementationNative(thiz, move(theme), viewport_size));
    MUST(view->initialize_tab(Web::HTML::VisibilityState::Visible));
    view->finish_setup();
    return view;
}

NonnullOwnPtr<WebViewImplementationNative> WebViewImplementationNative::create_for_popup(jobject thiz, Core::AnonymousBuffer theme, Web::DevicePixelSize viewport_size, WebView::CanonicalTraversable& traversable)
{
    auto view = adopt_own(*new WebViewImplementationNative(thiz, move(theme), viewport_size));
    view->attach_traversable(traversable);
    view->finish_setup();
    return view;
}

void WebViewImplementationNative::attach_traversable(WebView::CanonicalTraversable& traversable)
{
    // Страницу для всплывающего окна уже создал процесс страницы, поэтому не зовём
    // open_page_for_new_tab, а просто показываем существующую traversable.
    MUST(initialize_tab(Web::HTML::VisibilityState::Visible, traversable));
}

// «Версия для ПК»: Android-сборка по умолчанию притворяется мобильным браузером, поэтому
// для десктопного режима убираем токен Mobile и отдаём платформу как Linux. Настройка живёт в
// loader config процесса, поэтому действует на все вкладки и все запросы, включая navigator.userAgent
// и Sec-CH-UA-Mobile (движок вычисляет их из этой же строки).
void WebViewImplementationNative::set_preferred_color_scheme(int scheme)
{
    auto color_scheme = Web::CSS::PreferredColorScheme::Auto;
    if (scheme == 1)
        color_scheme = Web::CSS::PreferredColorScheme::Light;
    else if (scheme == 2)
        color_scheme = Web::CSS::PreferredColorScheme::Dark;
    WebView::ViewImplementation::set_preferred_color_scheme(color_scheme);
}

void WebViewImplementationNative::set_desktop_mode(bool desktop)
{
    // UA живёт в процессе WebContent, поэтому режим уходит туда IPC-сообщением.
    // В теге у ViewImplementation нет set_desktop_mode: держим состояние в самой вкладке
    // и шлём его странице. // Android:
    if (m_desktop_mode == desktop)
        return;
    m_desktop_mode = desktop;
    page().async_set_desktop_mode(desktop);
}

// PW-138: выполнить скрипт в main world верхнего документа. Результат придёт в
// on_received_js_console_result (строковый DebuggerValue) и уйдёт в Kotlin onJsResult.
// При исключении/синтаксической ошибке handle_result не вызывается — Kotlin сбросит
// запрос по таймауту. Очередь «одна in-flight на вкладку» обеспечивает WebView.kt.
// timeout_ms приходит из Kotlin: guard = timeout_ms + 300 мс, чтобы нативный id не обнулился
// раньше, чем Kotlin перестанет ждать (иначе результат долгого скрипта терялся).
void WebViewImplementationNative::evaluate_javascript(String const& script, i32 request_id, i32 timeout_ms)
{
    if (request_id <= 0)
        return;
    if (m_pending_js_request_id != 0) {
        // Предыдущая операция ещё не вернула результат (Kotlin уже мог снять её по таймауту).
        // Не перезаписываем id: иначе поздний ответ старого скрипта пришёл бы с чужим id.
        // Новый запрос сразу получает busy — очередь в WebView.kt повторит его чуть позже.
        deliver_js_result(request_id, "busy"_string, true);
        return;
    }
    if (timeout_ms <= 0)
        timeout_ms = 1800;
    m_pending_js_request_id = request_id;
    // Страховка от «зависшего» id: если движок не пришлёт результат вовсе (исключение/нет
    // console-клиента), освобождаем канал через timeout_ms + запас. Kotlin к этому моменту
    // уже снял запрос по своему таймауту и получит busy на следующий — очередь повторит.
    m_js_result_timer = Core::Timer::create_single_shot(AK::Duration::from_milliseconds(timeout_ms + 300), [this] {
        m_pending_js_request_id = 0;
    });
    m_js_result_timer->start();
    js_console_input(script);
}

// Reader mode: HTML, собранный в Kotlin, показываем как about:srcdoc в этой же вкладке.
// Движок делает push в историю (CanonicalNavigable::navigate, Auto): Back вернёт исходную
// страницу; origin документа — opaque; URL-бар/сессия остаются на исходном http(s)-адресе.
void WebViewImplementationNative::load_html(String const& html)
{
    WebView::ViewImplementation::load_html(html);
}

void WebViewImplementationNative::deliver_js_result(i32 request_id, String const& text, bool is_error)
{
    JavaEnvironment env(global_vm);
    auto* jni_env = env.get();
    auto value_string = env.jstring_from_ak_string(text);
    jni_env->CallVoidMethod(m_java_instance, on_js_result_method, static_cast<jint>(request_id), value_string, is_error ? JNI_TRUE : JNI_FALSE);
    jni_env->DeleteLocalRef(value_string);
}

void WebViewImplementationNative::set_password_nonce(String const& nonce)
{
    m_password_nonce = nonce;
}

void WebViewImplementationNative::finish_setup()
{
    // Консоль JS приходит в UI только по запросу: просим сообщения и ошибки,
    // чтобы видеть в logcat, почему страница осталась пустой.
    start_sending_console_output(true, true);
    // PW-138: результат evaluateJavascript. Движок присылает DebuggerValue в UI-поток;
    // строку возвращаем в Kotlin как есть, нестроковый результат/ошибка — isError=true.
    on_received_js_console_result = [this](WebView::DebuggerValue result) {
        auto request_id = m_pending_js_request_id;
        m_pending_js_request_id = 0;
        if (m_js_result_timer) {
            m_js_result_timer->stop();
            m_js_result_timer = nullptr;
        }
        if (request_id <= 0)
            return;
        if (result.type == WebView::DebuggerValueType::String) {
            deliver_js_result(request_id, result.text.to_utf8(), false);
        } else {
            deliver_js_result(request_id, "non-string result"_string, true);
        }
    };
    // На Android процесса Compositor нет: кадры должны приходить в CPU-память
    // (backing store), иначе рисовать нечего.
    set_presents_from_cpu_memory(true);

    // Результат touchmove из страницы: UI должен узнать, забирает ли страница жест.
    on_finish_handling_mouse_event = [this](Web::MouseEvent const& event, Web::EventResult result) {
        if (event.type != Web::MouseEvent::Type::MouseMove)
            return;
        Ladybird::JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_touch_move_handled_method,
            result == Web::EventResult::Cancelled ? JNI_TRUE : JNI_FALSE);
    };
    on_finish_handling_touch_event = [this](Web::MouseEvent const& event, Web::EventResult result) {
        if (event.type != Web::MouseEvent::Type::MouseMove)
            return;
        Ladybird::JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_touch_move_handled_method,
            result == Web::EventResult::Cancelled ? JNI_TRUE : JNI_FALSE);
    };

    // Видео просит полный экран: прячем панель браузера и системные бары (решает Kotlin-сторона),
    // а движку сообщаем, что вьюпорт действительно стал полноэкранным — без этого страница
    // считает запрос невыполненным и кнопка «во весь экран» (например, на YouTube) не срабатывает.
    on_fullscreen_window = [this] {
        set_is_fullscreen(Web::ViewportIsFullscreen::Yes);
        Ladybird::JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_fullscreen_changed_method, JNI_TRUE);
    };
    // Страница просит зафиксировать ориентацию (screen.orientation.lock): передаём тип в Kotlin,
    // там Activity.setRequestedOrientation — YouTube в полном экране принудительно уходит в ландшафт.
    on_screen_orientation_lock = [this](u8 lock_type) {
        Ladybird::JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_screen_orientation_lock_method, static_cast<jint>(lock_type));
    };
    on_exit_fullscreen_window = [this] {
        set_is_fullscreen(Web::ViewportIsFullscreen::No);
        Ladybird::JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_fullscreen_changed_method, JNI_FALSE);
    };

    // 0.2.7: движок сообщил о падении WebContent-процесса (страница потеряна) — показываем краш-шторку.
    on_web_content_crashed = [this](auto) {
        Ladybird::JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_process_died_method);
    };

    // Страница просит выбрать файлы (input type=file): отдаём Kotlin accept-токены
    // (image/*, audio/*, .pdf, application/pdf) и флаг «можно несколько».
    on_request_file_picker = [this](Web::HTML::FileFilter const& accepted_file_types, Web::HTML::AllowMultipleFiles allow_multiple_files) {
        auto append_token = [](StringBuilder& builder, StringView token, bool& first) {
            if (!first)
                builder.append(',');
            first = false;
            builder.append('"');
            builder.append(token);
            builder.append('"');
        };

        StringBuilder json;
        json.append('[');
        auto first = true;
        for (auto const& filter : accepted_file_types.filters) {
            filter.visit(
                [&](Web::HTML::FileFilter::FileType type) {
                    switch (type) {
                    case Web::HTML::FileFilter::FileType::Audio:
                        append_token(json, "audio/*"sv, first);
                        break;
                    case Web::HTML::FileFilter::FileType::Image:
                        append_token(json, "image/*"sv, first);
                        break;
                    case Web::HTML::FileFilter::FileType::Video:
                        append_token(json, "video/*"sv, first);
                        break;
                    }
                },
                [&](Web::HTML::FileFilter::MimeType const& mime) {
                    auto mime_string = mime.value.to_utf8();
                    append_token(json, mime_string.bytes_as_string_view(), first);
                },
                [&](Web::HTML::FileFilter::Extension const& extension) {
                    auto extension_string = extension.value.to_utf8();
                    StringBuilder token;
                    token.append('.');
                    token.append(extension_string.bytes_as_string_view());
                    append_token(json, token.string_view(), first);
                });
        }
        json.append(']');

        Ladybird::JavaEnvironment env(global_vm);
        auto json_string = env.jstring_from_ak_string(json.to_string_without_validation());
        env.get()->CallVoidMethod(m_java_instance, on_file_picker_requested_method, json_string,
            allow_multiple_files == Web::HTML::AllowMultipleFiles::Yes ? JNI_TRUE : JNI_FALSE);
        env.get()->DeleteLocalRef(json_string);
    };
}

WebViewImplementationNative::WebViewImplementationNative(jobject thiz, Core::AnonymousBuffer theme, Web::DevicePixelSize viewport_size)
    : HeadlessWebView(move(theme), viewport_size, WebView::IsPrivate::No)
    , m_java_instance(thiz)
{
    on_ready_to_paint = [this]() {
        JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, invalidate_layout_method);
    };

    // JS-диалоги: страница ждёт ответа, поэтому запрос уходит в Kotlin, а закрытие
    // возвращается вызовами alert_closed/confirm_closed/prompt_closed.
    on_request_alert = [this](Utf16String const& message) {
        auto utf8 = message.to_utf8();
        JavaEnvironment env(global_vm);
        auto text = env.jstring_from_ak_string(utf8);
        env.get()->CallVoidMethod(m_java_instance, on_alert_dialog_method, text);
        env.get()->DeleteLocalRef(text);
    };
    on_request_confirm = [this](Utf16String const& message) {
        auto utf8 = message.to_utf8();
        JavaEnvironment env(global_vm);
        auto text = env.jstring_from_ak_string(utf8);
        env.get()->CallVoidMethod(m_java_instance, on_confirm_dialog_method, text);
        env.get()->DeleteLocalRef(text);
    };
    on_request_prompt = [this](Utf16String const& message, Utf16String const& default_text) {
        auto message_utf8 = message.to_utf8();
        // PW-138: служебный prompt PasswordBridge — "__ladybird_pw__:<nonce>:<json>".
        // Перехватываем ТОЛЬКО при совпадении префикса и nonce текущей вкладки; иначе — обычный prompt.
        auto message_view = message_utf8.bytes_as_string_view();
        constexpr auto password_prompt_prefix = "__ladybird_pw__:"sv;
        if (!m_password_nonce.is_empty() && message_view.starts_with(password_prompt_prefix)) {
            auto rest = message_view.substring_view(password_prompt_prefix.length());
            size_t separator = 0;
            while (separator < rest.length() && rest[separator] != ':')
                ++separator;
            if (separator < rest.length() && rest.substring_view(0, separator) == m_password_nonce.bytes_as_string_view()) {
                auto payload = rest.substring_view(separator + 1);
                JavaEnvironment env(global_vm);
                auto nonce_string = env.jstring_from_ak_string(MUST(String::from_utf8(rest.substring_view(0, separator))));
                auto payload_string = env.jstring_from_ak_string(MUST(String::from_utf8(payload)));
                env.get()->CallVoidMethod(m_java_instance, on_password_event_method, nonce_string, payload_string);
                env.get()->DeleteLocalRef(nonce_string);
                env.get()->DeleteLocalRef(payload_string);
                // Странице отвечаем как на отменённый prompt: ждать пользователя она не должна.
                prompt_closed({});
                return;
            }
        }
        auto default_utf8 = default_text.to_utf8();
        JavaEnvironment env(global_vm);
        auto message_string = env.jstring_from_ak_string(message_utf8);
        auto default_string = env.jstring_from_ak_string(default_utf8);
        env.get()->CallVoidMethod(m_java_instance, on_prompt_dialog_method, message_string, default_string);
        env.get()->DeleteLocalRef(message_string);
        env.get()->DeleteLocalRef(default_string);
    };
    on_request_set_prompt_text = [this](Utf16String const& text) {
        auto utf8 = text.to_utf8();
        JavaEnvironment env(global_vm);
        auto text_string = env.jstring_from_ak_string(utf8);
        env.get()->CallVoidMethod(m_java_instance, on_set_prompt_text_method, text_string);
        env.get()->DeleteLocalRef(text_string);
    };
    // Страница просит закрыть диалог сама (например, документ выгружается).
    on_request_accept_dialog = [this] {
        JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_accept_dialog_method);
    };
    on_request_dismiss_dialog = [this] {
        JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_dismiss_dialog_method);
    };

    // Заголовок страницы: показываем во вкладке (в списке вкладок).
    on_title_change = [this](Utf16String const& title) {
        auto utf8 = title.to_utf8();
        JavaEnvironment env(global_vm);
        auto text_string = env.jstring_from_ak_string(utf8);
        env.get()->CallVoidMethod(m_java_instance, on_title_change_method, text_string);
        env.get()->DeleteLocalRef(text_string);
    };

    // <input type=date/time/datetime-local>: значение, минимум и максимум — строками как есть.
    on_request_date_picker = [this](Utf16String const& input_type, Utf16String const& value, Utf16String const& minimum, Utf16String const& maximum) {
        auto type_utf8 = input_type.to_utf8();
        auto value_utf8 = value.to_utf8();
        auto minimum_utf8 = minimum.to_utf8();
        auto maximum_utf8 = maximum.to_utf8();
        JavaEnvironment env(global_vm);
        auto type_string = env.jstring_from_ak_string(type_utf8);
        auto value_string = env.jstring_from_ak_string(value_utf8);
        auto minimum_string = env.jstring_from_ak_string(minimum_utf8);
        auto maximum_string = env.jstring_from_ak_string(maximum_utf8);
        env.get()->CallVoidMethod(m_java_instance, on_request_date_picker_method, type_string, value_string, minimum_string, maximum_string);
        env.get()->DeleteLocalRef(type_string);
        env.get()->DeleteLocalRef(value_string);
        env.get()->DeleteLocalRef(minimum_string);
        env.get()->DeleteLocalRef(maximum_string);
    };

    // Screen Wake Lock: держим экран включённым, пока страница просит.
    on_screen_wake_lock_state_changed = [this](Web::ScreenWakeLockState state) {
        JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_screen_wake_lock_changed_method,
            state == Web::ScreenWakeLockState::Acquired ? JNI_TRUE : JNI_FALSE);
    };

    // <input type=color>: текущий цвет как ARGB.
    on_request_color_picker = [this](Color current_color) {
        JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_request_color_picker_method, static_cast<jint>(current_color.value()));
    };

    // Разрешения сайта: движок спрашивает, можно ли геолокацию/микрофон/уведомления.
    // Каждому запросу даём id, чтобы ответ из Kotlin нашёл свой колбэк.
    on_request_permission = [this](WebView::PermissionPromptRequest const& request, WebView::PermissionPromptCallback callback) {
        auto id = m_next_permission_prompt_id++;
        m_permission_prompt_callbacks.set(id, move(callback));

        auto name = MUST(String::from_utf8(Web::Permissions::to_string(request.name)));
        auto origin = request.top_level_origin.serialize();
        JavaEnvironment env(global_vm);
        auto name_string = env.jstring_from_ak_string(name);
        auto origin_string = env.jstring_from_ak_string(origin);
        env.get()->CallVoidMethod(m_java_instance, on_permission_prompt_method, id, name_string, origin_string);
        env.get()->DeleteLocalRef(name_string);
        env.get()->DeleteLocalRef(origin_string);
    };

    // Страница ушла или запрос отменён: закрываем шторку.
    on_cancel_permission_prompt = [this](WebView::PermissionPromptRequest const&) {
        JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_cancel_permission_prompt_method);
    };

    // Выпадающий список <select>: JSON-массив элементов, группы раскрыты в плоский список.
    // request_id (2026.51) возвращаем в движок с выбранным пунктом или отменой: старые запросы игнорируются.
    on_request_select_dropdown = [this](u64 request_id, Gfx::IntPoint, i32, float, Vector<Web::HTML::SelectItem> items) {
        JsonArray values;
        auto append_option = [&](Web::HTML::SelectItemOption const& option) {
            JsonObject object;
            object.set("t"sv, "o"sv);
            object.set("id"sv, option.id);
            object.set("d"sv, option.disabled);
            object.set("s"sv, option.selected);
            object.set("l"sv, option.label.to_utf8());
            values.must_append(move(object));
        };
        for (auto const& item : items) {
            item.visit(
                [&](Web::HTML::SelectItemOption const& option) {
                    append_option(option);
                },
                [&](Web::HTML::SelectItemOptionGroup const& group) {
                    JsonObject object;
                    object.set("t"sv, "g"sv);
                    object.set("l"sv, group.label.to_utf8());
                    values.must_append(move(object));
                    for (auto const& option : group.items)
                        append_option(option);
                },
                [&](Web::HTML::SelectItemSeparator const&) {
                    JsonObject object;
                    object.set("t"sv, "s"sv);
                    values.must_append(move(object));
                });
        }

        JavaEnvironment env(global_vm);
        auto json_string = env.jstring_from_ak_string(values.serialized());
        env.get()->CallVoidMethod(m_java_instance, on_select_dropdown_method, static_cast<jlong>(request_id), json_string);
        env.get()->DeleteLocalRef(json_string);
    };

    // Адресная строка: обновляем её по on_url_change (в момент on_load_start url() ещё старый).
    on_url_change = [this](URL::URL const& url) {
        // Новая страница — начинаем считать прогресс заново.
        m_active_requests = 0;
        m_finished_requests = 0;
        // B6a: новый документ — старый манифест больше не его. Сразу отдаём в Kotlin «pending»
        // (или «unsupported» для about:/data:), а зонд запустим по on_load_finish; для SPA, где
        // load_finish не приходит, — по таймеру ниже.
        reset_web_app_manifest_for_navigation(url);
        if ((url.scheme() == "http"sv || url.scheme() == "https"sv) && !m_web_app_manifest_probed) {
            auto generation = m_web_app_manifest_generation;
            // ПЕРЕНОС: 900 -> 1500 мс. На тяжёлых страницах main thread в это время занят загрузкой/скриптами,
            // и зонд вставал в очередь до самого таймаута (GPUScore: probe 3 ушёл в 20-с Phase 1). Даём странице
            // шанс дойти до on_load_finish (он запускает зонд сам, когда main thread уже свободен).
            auto timer = Core::Timer::create_single_shot(AK::Duration::from_milliseconds(1500), [this, generation] {
                if (generation != m_web_app_manifest_generation)
                    return;
                if (m_web_app_manifest_pending_probe.has_value() || m_web_app_manifest_probed)
                    return;
                start_web_app_manifest_probe();
            });
            if (m_web_app_manifest_auto_probe_timer) {
                m_web_app_manifest_auto_probe_timer->stop();
                m_web_app_manifest_auto_probe_timer = nullptr;
            }
            m_web_app_manifest_auto_probe_timer = move(timer);
            m_web_app_manifest_auto_probe_timer->start();
        }
        JavaEnvironment env(global_vm);
        auto url_string = env.jstring_from_ak_string(url.serialize());
        env.get()->CallVoidMethod(m_java_instance, on_load_start_method, url_string, false);
        env.get()->DeleteLocalRef(url_string);
    };

    // Консоль страницы: ошибки и предупреждения JS уходят в logcat с тегом ANDROID js.
    // Без этого белый экран на SPA-сайтах невозможно объяснить.
    on_console_message = [this](WebView::ConsoleOutput const& output) {
        if (auto const* error = output.output.get_pointer<WebView::ConsoleError>()) {
            warnln("ANDROID js: {}: {}", error->name, error->message);
            for (auto const& frame : error->trace) {
                warnln("ANDROID js:   at {} ({}:{}:{})",
                    frame.function.value_or("?"_string),
                    frame.file.value_or("?"_string),
                    frame.line.value_or(0),
                    frame.column.value_or(0));
            }
            return;
        }
        if (auto const* log = output.output.get_pointer<WebView::ConsoleLog>()) {
            // B6a (PWA): ответ встроенного зонда Web App Manifest. Консоль обрезает строковые
            // аргументы до 1024 UTF-16 code units (preview_text в devtools_object_table.rs),
            // поэтому зонд шлёт JSON кусками по 700 символов в формате
            // "__LB_WAM_V1__:<probe_id>:<seq>:<total>:<chunk>". Здесь куски собираются обратно;
            // в logcat они не попадают и Kotlin их не видит.
            if (log->arguments.size() == 1 && log->arguments[0].is_string()) {
                auto text = log->arguments[0].as_string().bytes_as_string_view();
                if (text.starts_with("__LB_WAM_V1__:"sv)) {
                    auto rest = text.substring_view("__LB_WAM_V1__:"sv.length());
                    auto c1 = rest.find(':');
                    Optional<size_t> c2;
                    Optional<size_t> c3;
                    if (c1.has_value()) {
                        c2 = rest.find(':', *c1 + 1);
                        if (c2.has_value())
                            c3 = rest.find(':', *c2 + 1);
                    }
                    if (c1.has_value() && c2.has_value() && c3.has_value()) {
                        auto parse_digits = [](StringView digits) -> Optional<u64> {
                            if (digits.is_empty() || digits.length() > 12)
                                return {};
                            u64 value = 0;
                            for (char ch : digits) {
                                if (ch < '0' || ch > '9')
                                    return {};
                                value = value * 10 + static_cast<u64>(ch - '0');
                            }
                            return value;
                        };
                        auto probe_id = parse_digits(rest.substring_view(0, *c1));
                        auto sequence = parse_digits(rest.substring_view(*c1 + 1, *c2 - *c1 - 1));
                        auto total = parse_digits(rest.substring_view(*c2 + 1, *c3 - *c2 - 1));
                        if (probe_id.has_value() && sequence.has_value() && total.has_value()
                            && *total >= 1 && *total <= 64 && *sequence >= 1 && *sequence <= *total
                            && m_web_app_manifest_pending_probe.has_value() && *m_web_app_manifest_pending_probe == *probe_id) {
                            if (m_web_app_manifest_chunk_probe != *probe_id || m_web_app_manifest_chunk_total != *total) {
                                m_web_app_manifest_chunk_probe = *probe_id;
                                m_web_app_manifest_chunk_total = *total;
                                m_web_app_manifest_chunk_parts.clear();
                                m_web_app_manifest_chunk_parts.ensure_capacity(*total);
                                for (u64 index = 0; index < *total; ++index)
                                    m_web_app_manifest_chunk_parts.append({});
                                m_web_app_manifest_chunks_received = 0;
                            }
                            auto chunk = rest.substring_view(*c3 + 1);
                            auto& slot = m_web_app_manifest_chunk_parts[*sequence - 1];
                            if (slot.is_empty() && !chunk.is_empty()) {
                                // Кусок может разрезать суррогатную пару: WTF-8-байты склеиваются как есть.
                                slot = String::from_utf8_without_validation(chunk.bytes());
                                ++m_web_app_manifest_chunks_received;
                            }
                            if (m_web_app_manifest_chunks_received == m_web_app_manifest_chunk_total) {
                                StringBuilder payload_builder;
                                for (auto const& part : m_web_app_manifest_chunk_parts)
                                    payload_builder.append(part);
                                auto payload = payload_builder.to_string_without_validation();
                                m_web_app_manifest_chunk_probe = 0;
                                m_web_app_manifest_chunk_total = 0;
                                m_web_app_manifest_chunk_parts.clear();
                                m_web_app_manifest_chunks_received = 0;
                                on_web_app_manifest_probe_payload(*probe_id, payload.bytes_as_string_view());
                            }
                        }
                    }
                    return;
                }
            }
            // К релизу: в logcat пишем предупреждения и ошибки страницы; остальные уровни —
            // только если рядом лежит perf-stats.flag (диагностическая сборка).
            static bool const verbose_console = ::FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/perf-stats.flag"sv);
            auto const level = log->level;
            bool const important = level == WebView::ConsoleLogLevel::Error || level == WebView::ConsoleLogLevel::Warn;
            if (!important && !verbose_console)
                return;
            StringBuilder builder;
            for (size_t index = 0; index < log->arguments.size(); ++index) {
                if (index > 0)
                    builder.append(' ');
                builder.append(log->arguments[index].serialized());
            }
            warnln("ANDROID js: {}", builder.string_view());
        }
    };

    on_input_method_state_change = [this]() {
        JavaEnvironment env(global_vm);
        auto const& state = input_method_state();
        /* warnln("ANDROID ime: state enabled={} cursor={} anchor={} before_len={} after_len={}",
        state.is_enabled, state.cursor_position, state.anchor_position,
        state.text_before_cursor.length_in_code_units(),
        state.text_after_cursor.length_in_code_units()); */
        auto before = env.jstring_from_ak_string(state.text_before_cursor.to_utf8());
        auto after = env.jstring_from_ak_string(state.text_after_cursor.to_utf8());
        env.get()->CallVoidMethod(m_java_instance, on_ime_state_method, state.is_enabled,
            state.is_sensitive,
            static_cast<jint>(state.cursor_position), static_cast<jint>(state.anchor_position), before, after);
        env.get()->DeleteLocalRef(before);
        env.get()->DeleteLocalRef(after);
    };

    // Прогресс загрузки: считаем, сколько запросов страницы ещё в работе, а сколько уже завершилось.
    // Начало новой навигации сбрасывает счётчики (finished < active — значит, начали заново).
    on_network_request_started = [this](u64, URL::URL const&, ByteString const&, Vector<HTTP::Header> const&, ByteBuffer, Optional<String>, String, bool, Web::Fetch::Infrastructure::RequestPriority) {
        m_active_requests++;
        JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_network_progress_method,
            static_cast<jint>(m_active_requests), static_cast<jint>(m_finished_requests));
    };

    on_network_request_finished = [this](u64, u64, Requests::RequestTimingInfo const&, Optional<Requests::NetworkError> const&) {
        if (m_active_requests > 0)
            m_active_requests--;
        m_finished_requests++;
        JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_network_progress_method,
            static_cast<jint>(m_active_requests), static_cast<jint>(m_finished_requests));
    };

    // Фавиконка: движок уже скачал и декодировал иконку, нам остаётся отдать её
    // в Kotlin как PNG (Android-сторона хранит её по хосту для плиток).
    on_favicon_change = [this](Optional<Gfx::Bitmap const&> favicon, [[maybe_unused]] Optional<URL::URL const&> icon_url) {
        JavaEnvironment env(global_vm);
        auto* jni_env = env.get();
        if (!favicon.has_value()) {
            jni_env->CallVoidMethod(m_java_instance, on_favicon_method, nullptr);
            return;
        }
        Gfx::PNGWriter::Options options;
        options.compression = Gfx::PNGCompression::Fast;
        auto png = Gfx::PNGWriter::encode(*favicon, options);
        if (png.is_error())
            return;
        auto bytes = png.release_value();
        auto array = jni_env->NewByteArray(static_cast<jsize>(bytes.size()));
        if (!array)
            return;
        jni_env->SetByteArrayRegion(array, 0, static_cast<jsize>(bytes.size()), reinterpret_cast<jbyte const*>(bytes.data()));
        jni_env->CallVoidMethod(m_java_instance, on_favicon_method, array);
        jni_env->DeleteLocalRef(array);
    };

    on_loading_state_change = [this](bool is_loading) {
        warnln("ANDROID loading: view={} loading={}", view_id(), is_loading);
        JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_loading_state_method, is_loading ? JNI_TRUE : JNI_FALSE);
    };

    on_load_start = [this]() {
        // NB: url() на старте загрузки — это ещё СТАРЫЙ адрес. Обновлять адресную строку здесь
        // нельзя: она будет показывать предыдущую страницу. Источник истины — on_url_change.
        // B6a (PWA): новая загрузка — зонд манифеста от прошлого документа больше не ждём.
        m_web_app_manifest_pending_probe.clear();
        m_web_app_manifest_probed = false;
        m_web_app_manifest_retries = 0;
        cancel_web_app_manifest_timers();
    };

    // 0.3.1: главный фрейм не загрузился — движок показал свою error page (about:error).
    // Отдаём в Kotlin URL, который не открылся; показывать ли заглушку Secure DNS (kill-switch),
    // решает UI по текущему Settings.json.
    on_load_failed = [this](URL::URL const& failed_url) {
        JavaEnvironment env(global_vm);
        auto url_string = env.jstring_from_ak_string(failed_url.serialize());
        env.get()->CallVoidMethod(m_java_instance, on_load_failed_method, url_string);
        env.get()->DeleteLocalRef(url_string);
    };

    // Завершение главного фрейма. Error page сетевого сбоя сообщается через on_load_failed;
    // HTTP-error/заблокированная error page — обычное завершение (заглушку Secure DNS надо снять).
    on_load_finish = [this](URL::URL const& loaded_url) {
        if (has_traversable()) {
            auto const& document = traversable().active_document();
            if (document.creation_url() == URL::about_error() && document.is_navigation_failure_error_page())
                return;
        }
        JavaEnvironment env(global_vm);
        auto url_string = env.jstring_from_ak_string(loaded_url.serialize());
        env.get()->CallVoidMethod(m_java_instance, on_load_finished_method, url_string);
        env.get()->DeleteLocalRef(url_string);

        // B6a (PWA): документ загружен — ищем <link rel="manifest"> и скачиваем манифест.
        auto const scheme = loaded_url.scheme();
        if ((scheme == "http"sv || scheme == "https"sv) && !m_web_app_manifest_pending_probe.has_value() && !m_web_app_manifest_probed) {
            if (m_web_app_manifest_auto_probe_timer) {
                m_web_app_manifest_auto_probe_timer->stop();
                m_web_app_manifest_auto_probe_timer = nullptr;
            }
            start_web_app_manifest_probe();
        }
    };

    // Поиск по странице: сколько совпадений нашлось и какое сейчас выбрано.
    on_find_in_page = [this](size_t current_match_index, Optional<size_t> const& total_match_count) {
        JavaEnvironment env(global_vm);
        auto total = total_match_count.has_value() ? static_cast<jint>(*total_match_count) : -1;
        warnln("ANDROID find: совпадение {} из {}", current_match_index, total);
        env.get()->CallVoidMethod(m_java_instance, on_find_in_page_method, static_cast<jint>(current_match_index), total);
    };

    // Внешняя ссылка, требующая подтверждения (tel:, market:, tg: и т.п.): на телефоне
    // спрашивать отдельный диалог незачем — открываем сразу, система всё равно спросит
    // пользователя, если приложению нужно разрешение.
    on_request_external_url_confirmation = [](URL::URL const&, URL::Origin const&, WebView::ExternalURLHandler const&, Function<void(bool)> callback) {
        callback(true);
    };

    // Страница закрыла своё окно (window.close в попапе) — говорим Kotlin убрать вкладку.
    on_close = [this]() {
        JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_java_instance, on_close_method);
    };

    // Всплывающее окно (window.open, target=_blank): страница уже создана процессом страницы,
    // ему нужен только видимый view. Просим Kotlin открыть вкладку и вернуть её идентификатор.
    on_new_web_view = [this](Web::HTML::ActivateTab activate_tab, Web::HTML::WebViewHints, WebView::CanonicalTraversable& traversable) -> String {
        JavaEnvironment env(global_vm);
        auto* jni_env = env.get();
        auto handle = jni_env->CallObjectMethod(m_java_instance, on_new_web_view_method,
            static_cast<jboolean>(activate_tab == Web::HTML::ActivateTab::Yes),
            reinterpret_cast<jlong>(&traversable));
        if (!handle)
            return {};
        auto* string = static_cast<jstring>(handle);
        auto const* chars = jni_env->GetStringUTFChars(string, nullptr);
        String result;
        if (chars) {
            result = MUST(String::from_utf8(StringView { chars, strlen(chars) }));
            jni_env->ReleaseStringUTFChars(string, chars);
        }
        jni_env->DeleteLocalRef(handle);
        warnln("ANDROID popup: новая вкладка для всплывающего окна, handle={}", result);
        return result;
    };
}

WebViewImplementationNative::~WebViewImplementationNative()
{
    if (m_target_bitmap_global) {
        JavaEnvironment env(global_vm);
        env.get()->DeleteGlobalRef(m_target_bitmap_global);
        m_target_bitmap_global = nullptr;
    }
}

namespace {

// Пиксельный своп R<->B. NEON обрабатывает 4 пикселя за итерацию и заметно дешевле
// скалярного цикла на кадре 1080x2285.
ALWAYS_INLINE void swap_red_and_blue_pixels(u32* pixels, size_t count)
{
#if defined(__aarch64__)
    auto const* source = pixels;
    size_t index = 0;
    auto const lanes = 4;
    auto const vector_end = count > 0 ? count - (count % lanes) : 0;
    auto const mask_00ff_00ff = vdupq_n_u32(0x00FF00FFu);
    auto const mask_ff00_ff00 = vdupq_n_u32(0xFF00FF00u);
    for (; index < vector_end; index += lanes) {
        auto value = vld1q_u32(source + index);
        auto bones = vandq_u32(value, mask_00ff_00ff);
        auto swapped = vorrq_u32(vshlq_n_u32(bones, 16), vshrq_n_u32(bones, 16));
        auto result = vorrq_u32(vandq_u32(value, mask_ff00_ff00), swapped);
        vst1q_u32(pixels + index, result);
    }
    for (; index < count; ++index) {
        auto value = pixels[index];
        pixels[index] = (value & 0xFF00FF00u) | ((value & 0x000000FFu) << 16) | ((value >> 16) & 0x000000FFu);
    }
#else
    for (size_t index = 0; index < count; ++index) {
        auto value = pixels[index];
        pixels[index] = (value & 0xFF00FF00u) | ((value & 0x000000FFu) << 16) | ((value >> 16) & 0x000000FFu);
    }
#endif
}

}

void WebViewImplementationNative::set_frame_target(JNIEnv* env, jobject bitmap)
{
    if (m_target_bitmap_global)
        env->DeleteGlobalRef(m_target_bitmap_global);
    m_target_bitmap_global = bitmap ? env->NewGlobalRef(bitmap) : nullptr;
    AndroidBitmapInfo info = {};
    if (AndroidBitmap_getInfo(env, static_cast<jobject>(bitmap), &info) == ANDROID_BITMAP_RESULT_SUCCESS) {
        m_target_width = static_cast<int>(info.width);
        m_target_height = static_cast<int>(info.height);
    } else {
        m_target_width = 0;
        m_target_height = 0;
    }
    m_target_frame_ready = false;
}

void WebViewImplementationNative::did_accept_presented_backing_store(i32, Gfx::IntRect damage_rect)
{
    // Zero-copy (external) presentation: the compositor shows the presented frame itself via its AHB swapchain;
    // the Android Bitmap copy below (a full-frame 10 MB memcpy + BGRA->RGBA swap into the WebView bitmap) is
    // only needed for the !externalPresentationActive path where WebView.onDraw draws contentBitmap. Measured
    // on Moto: that copy took ~6 ms per frame on the UI main thread (UI-FRAME accept_us=6058) — pure waste
    // while zero-copy is showing the page.
    if (m_external_presentation_active) {
        if (on_ready_to_paint)
            on_ready_to_paint();
        return;
    }
    // Сразу забираем пиксели в собственный буфер: shared image buffer может быть отозван
    // до того, как Java попросит отрисовать кадр.
    if (auto frame = backing_stores().displayed_frame(); frame.has_value() && frame->shared_image_buffer && frame->bitmap_id.has_value()) {
        if (auto frame_bitmap = frame->shared_image_buffer->bitmap_if_present(); frame_bitmap) {
            // Держим ссылки на последние кадры (защита от двойного unmap при отзыве буфера).
            // Два кадра достаточно: 8 штук — это ~80 МБ лишней памяти на телефоне.
            if (m_kept_frames.size() >= 2)
                (void)m_kept_frames.take_first();
            m_kept_frames.append(frame_bitmap);
            auto const source_size = frame_bitmap->size();
            if (!source_size.is_empty()) {
                MutexLocker locker(m_snapshot_mutex);
                auto const needed_size = static_cast<size_t>(source_size.width()) * static_cast<size_t>(source_size.height()) * 4;
                // Сравниваем именно размеры: при повороте 1080x2400 ↔ 2400x1080 байтовый размер тот же,
                // и старые m_snapshot_width/height привели бы к чтению за границей нового битмапа.
                if (m_snapshot.size() != needed_size || m_snapshot_width != source_size.width() || m_snapshot_height != source_size.height()) {
                    m_snapshot = MUST(ByteBuffer::create_uninitialized(needed_size));
                    m_snapshot_width = source_size.width();
                    m_snapshot_height = source_size.height();
                    m_snapshot_valid = false;
                }
                // Проверяем, что память кадра целиком отображена: Compositor может отозвать буфер
                // в любой момент, и чтение из него даёт SEGV_ACCERR.
                bool mapping_is_valid = true;
                {
                    auto const* data = reinterpret_cast<char const*>(frame_bitmap->scanline(0));
                    auto const bytes = frame_bitmap->size_in_bytes();
                    auto const page_size = static_cast<size_t>(sysconf(_SC_PAGESIZE));
                    auto const aligned = reinterpret_cast<uintptr_t>(data) & ~(static_cast<uintptr_t>(page_size) - 1);
                    auto const offset = reinterpret_cast<uintptr_t>(data) - aligned;
                    auto const check_len = ((offset + bytes + page_size - 1) / page_size) * page_size;
                    auto vec = ByteBuffer::create_uninitialized(check_len / page_size);
                    if (vec.is_error() || mincore(reinterpret_cast<void*>(aligned), check_len, vec.value().data()) != 0)
                        mapping_is_valid = false;
                }
                if (!mapping_is_valid) {
/*                     warnln("ANDROID paint: буфер кадра уже отозван, кадр пропускаем"); */
                    if (on_ready_to_paint)
                        on_ready_to_paint();
                    return;
                }

                // Полный кадр 1080x2285 — ~10 МБ на кадр.
                auto const swap_red_and_blue = frame_bitmap->format() == Gfx::BitmapFormat::BGRA8888;
                auto const row_bytes = static_cast<size_t>(m_snapshot_width) * 4;

                // Быстрый путь: копируем кадр сразу в пиксели Android Bitmap (один проход вместо
                // двух). Если Bitmap ещё не задан или размер не совпал — падаем на снапшот.
                bool copied_into_target = false;
                if (m_target_bitmap_global && m_target_width == source_size.width() && m_target_height == source_size.height()) {
                    JavaEnvironment env(global_vm);
                    void* target_pixels = nullptr;
                    if (AndroidBitmap_lockPixels(env.get(), m_target_bitmap_global, &target_pixels) == ANDROID_BITMAP_RESULT_SUCCESS && target_pixels) {
                        auto* target = static_cast<u8*>(target_pixels);
                        auto const target_stride = static_cast<size_t>(m_target_width) * 4;
                        for (int y = 0; y < m_target_height; ++y) {
                            auto const* source_scanline = frame_bitmap->scanline(y);
                            auto* target_scanline = target + static_cast<size_t>(y) * target_stride;
                            memcpy(target_scanline, source_scanline, row_bytes);
                            if (swap_red_and_blue)
                                swap_red_and_blue_pixels(reinterpret_cast<u32*>(target_scanline), static_cast<size_t>(m_target_width));
                        }
                        AndroidBitmap_unlockPixels(env.get(), m_target_bitmap_global);
                        copied_into_target = true;
                        m_target_frame_ready = true;
                        m_snapshot_valid = false;
                    }
                }
                if (copied_into_target) {
                    if (on_ready_to_paint)
                        on_ready_to_paint();
                    return;
                }

                // Копируем кадр целиком: движок отдаёт кадры из двух буферов по очереди, а
                // частичное копирование по damage-области давало разрывы изображения на экране.
                (void)damage_rect;
                auto damage = Gfx::IntRect { 0, 0, static_cast<int>(m_snapshot_width), static_cast<int>(m_snapshot_height) };

                for (int y = damage.y(); y < damage.y() + damage.height(); ++y) {
                    auto const* source_scanline = frame_bitmap->scanline(y);
                    auto* target_scanline = m_snapshot.data() + static_cast<size_t>(y) * row_bytes;
                    auto const offset = static_cast<size_t>(damage.x()) * 4;
                    auto const length = static_cast<size_t>(damage.width()) * 4;
                    memcpy(target_scanline + offset, source_scanline + offset, length);
                    if (swap_red_and_blue) {
                        // BGRA -> RGBA через 32-битные маски: три операции на пиксель вместо
                        // трёх обращений к памяти.
                        auto* pixels = reinterpret_cast<u32*>(target_scanline + offset);
                        auto const count = static_cast<size_t>(damage.width());
                        for (size_t index = 0; index < count; ++index) {
                            auto value = pixels[index];
                            pixels[index] = (value & 0xFF00FF00u) | ((value & 0x000000FFu) << 16) | ((value >> 16) & 0x000000FFu);
                        }
                    }
                }
                m_snapshot_valid = true;
            }
        }
    }

    if (on_ready_to_paint)
        on_ready_to_paint();
}

void WebViewImplementationNative::paint_into_bitmap(void* android_bitmap_raw, AndroidBitmapInfo const& info)
{
    // Кадр уже скопирован прямо в этот Bitmap по приходу от композитора.
    if (m_target_frame_ready) {
        m_target_frame_ready = false;
        return;
    }


    MutexLocker locker(m_snapshot_mutex);
    if (m_snapshot.is_empty() || m_snapshot_width <= 0 || m_snapshot_height <= 0)
        return;

    auto target = MUST(Gfx::Bitmap::create_wrapper(Gfx::BitmapFormat::RGBA8888, Gfx::AlphaType::Premultiplied, { static_cast<int>(info.width), static_cast<int>(info.height) }, info.stride, android_bitmap_raw));

    auto const copy_width = min(m_snapshot_width, target->size().width());
    auto const copy_height = min(m_snapshot_height, target->size().height());

    for (int y = 0; y < copy_height; ++y) {
        auto const* source_scanline = m_snapshot.data() + static_cast<size_t>(y) * static_cast<size_t>(m_snapshot_width) * 4;
        auto* target_scanline = target->scanline(y);
        memcpy(target_scanline, source_scanline, static_cast<size_t>(copy_width) * 4);
    }
}

void WebViewImplementationNative::did_change_state()
{
    warnln("ANDROID state: view={} back={} fwd={}", view_id(), can_navigate_back(), can_navigate_forward());
    JavaEnvironment env(global_vm);
    env.get()->CallVoidMethod(m_java_instance, on_navigation_state_method,
        can_navigate_back() ? JNI_TRUE : JNI_FALSE,
        can_navigate_forward() ? JNI_TRUE : JNI_FALSE);
}

void WebViewImplementationNative::set_screen_rect(int width, int height, int available_width, int available_height)
{
    m_screen_rect = { { 0, 0 }, { width, height } };
    m_available_screen_rect = { { 0, 0 }, { available_width, available_height } };
    m_have_screen_rect = true;
    update_screen_rects();
}

Optional<WebView::ViewImplementation::ScreenRects> WebViewImplementationNative::screen_rects() const
{
    if (!m_have_screen_rect)
        return {};
    WebView::ViewImplementation::ScreenRects rects;
    rects.rects.append(m_screen_rect);
    rects.available_rects.append(m_available_screen_rect);
    rects.main_screen_index = 0;
    return rects;
}

void WebViewImplementationNative::set_viewport_geometry(int width, int height)
{
    reset_viewport_size({ width, height });
    m_bitmap_size = { width, height };
    // Без handle_resize() движок не пересоздаёт backing store под новый размер,
    // не присылает кадр, и после появления клавиатуры остаётся чёрный экран.
    handle_resize();
}

void WebViewImplementationNative::set_device_pixel_ratio(double device_pixel_ratio)
{
    m_device_pixel_ratio = device_pixel_ratio;
    handle_resize();
}

void WebViewImplementationNative::set_display_refresh_rate(double refresh_rate)
{
    // Android не сообщал движку частоту дисплея: страница и композитор оставались на 60 Гц,
    // хотя экран (например, Moto G60s) работает в режиме 120 Гц. Значение в Гц (float).
    if (refresh_rate > 0.0)
        WebView::ViewImplementation::set_display_metadata({}, refresh_rate, {});
}

void WebViewImplementationNative::set_zoom_level(double zoom_level)
{
    set_zoom(zoom_level);
}

void WebViewImplementationNative::mouse_event(Web::UIEvents::MouseButton button, bool pressed, float x, float y, float raw_x, float raw_y, int click_count)
{
/*     warnln("ANDROID input: mouse_event x={} y={} pressed={}", x, y, pressed); */
    Web::MouseEvent event {};
    event.type = pressed ? Web::MouseEvent::Type::MouseDown : Web::MouseEvent::Type::MouseUp;
    event.position = Gfx::IntPoint { static_cast<int>(x), static_cast<int>(y) }.to_type<Web::DevicePixels>();
    event.screen_position = Gfx::IntPoint { static_cast<int>(raw_x), static_cast<int>(raw_y) }.to_type<Web::DevicePixels>();
    event.button = button;
    event.buttons = pressed ? static_cast<Web::UIEvents::MouseButton>(static_cast<u32>(button)) : Web::UIEvents::MouseButton::None;
    event.modifiers = Web::UIEvents::KeyModifier::Mod_None;
    event.wheel_delta_x = 0;
    event.wheel_delta_y = 0;
    event.wheel_delta_precision = Web::WheelDeltaPrecision::Discrete;
    // NB: LibWeb в handle_mouseup отбрасывает событие, если click_count <= 0
    //     (m_mousedown_click_count), поэтому без этого клик никогда не синтезируется.
    //     Для выделения слова двойным нажатием клиент передаёт 2.
    event.click_count = click_count;

    enqueue_input_event(move(event));
}

void WebViewImplementationNative::mouse_move(Web::UIEvents::MouseButton button, float x, float y, float raw_x, float raw_y)
{
    Web::MouseEvent event {};
    event.type = Web::MouseEvent::Type::MouseMove;
    event.position = Gfx::IntPoint { static_cast<int>(x), static_cast<int>(y) }.to_type<Web::DevicePixels>();
    event.screen_position = Gfx::IntPoint { static_cast<int>(raw_x), static_cast<int>(raw_y) }.to_type<Web::DevicePixels>();
    event.button = button;
    // Кнопка остаётся зажатой: LibWeb по этому признаку расширяет выделение.
    event.buttons = static_cast<Web::UIEvents::MouseButton>(static_cast<u32>(button));
    event.modifiers = Web::UIEvents::KeyModifier::Mod_None;
    event.wheel_delta_x = 0;
    event.wheel_delta_y = 0;
    event.wheel_delta_precision = Web::WheelDeltaPrecision::Discrete;
    event.click_count = 0;

    enqueue_input_event(move(event));
}

static Web::UIEvents::KeyCode key_code_from_android(int android_key_code)
{
    using KeyCode = Web::UIEvents::KeyCode;
    switch (android_key_code) {
    // Буквы A-Z: 29..54
    case 29: return KeyCode::Key_A;
    case 30: return KeyCode::Key_B;
    case 31: return KeyCode::Key_C;
    case 32: return KeyCode::Key_D;
    case 33: return KeyCode::Key_E;
    case 34: return KeyCode::Key_F;
    case 35: return KeyCode::Key_G;
    case 36: return KeyCode::Key_H;
    case 37: return KeyCode::Key_I;
    case 38: return KeyCode::Key_J;
    case 39: return KeyCode::Key_K;
    case 40: return KeyCode::Key_L;
    case 41: return KeyCode::Key_M;
    case 42: return KeyCode::Key_N;
    case 43: return KeyCode::Key_O;
    case 44: return KeyCode::Key_P;
    case 45: return KeyCode::Key_Q;
    case 46: return KeyCode::Key_R;
    case 47: return KeyCode::Key_S;
    case 48: return KeyCode::Key_T;
    case 49: return KeyCode::Key_U;
    case 50: return KeyCode::Key_V;
    case 51: return KeyCode::Key_W;
    case 52: return KeyCode::Key_X;
    case 53: return KeyCode::Key_Y;
    case 54: return KeyCode::Key_Z;
    // Цифры 0-9: 7..16
    case 7: return KeyCode::Key_0;
    case 8: return KeyCode::Key_1;
    case 9: return KeyCode::Key_2;
    case 10: return KeyCode::Key_3;
    case 11: return KeyCode::Key_4;
    case 12: return KeyCode::Key_5;
    case 13: return KeyCode::Key_6;
    case 14: return KeyCode::Key_7;
    case 15: return KeyCode::Key_8;
    case 16: return KeyCode::Key_9;
    case 62: return KeyCode::Key_Space;
    case 66: return KeyCode::Key_Return;
    case 67: return KeyCode::Key_Backspace;
    case 61: return KeyCode::Key_Tab;
    case 111: return KeyCode::Key_Escape;
    case 19: return KeyCode::Key_Up;
    case 20: return KeyCode::Key_Down;
    case 21: return KeyCode::Key_Left;
    case 22: return KeyCode::Key_Right;
    case 122: return KeyCode::Key_Home;
    case 123: return KeyCode::Key_End;
    case 92: return KeyCode::Key_PageUp;
    case 93: return KeyCode::Key_PageDown;
    case 112: return KeyCode::Key_Delete;
    default: return KeyCode::Key_Invalid;
    }
}

static Optional<Web::Bindings::MediaSessionAction> media_session_action_from_android_key(int android_key_code)
{
    // Значения KEYCODE_MEDIA_* из <android/keycodes.h>:
    switch (android_key_code) {
    case 126: // KEYCODE_MEDIA_PLAY
        return Web::Bindings::MediaSessionAction::Play;
    case 127: // KEYCODE_MEDIA_PAUSE
        return Web::Bindings::MediaSessionAction::Pause;
    case 85: // KEYCODE_MEDIA_PLAY_PAUSE
        return Web::Bindings::MediaSessionAction::Pause;
    case 86: // KEYCODE_MEDIA_STOP
        return Web::Bindings::MediaSessionAction::Stop;
    case 87: // KEYCODE_MEDIA_NEXT
        return Web::Bindings::MediaSessionAction::Nexttrack;
    case 88: // KEYCODE_MEDIA_PREVIOUS
        return Web::Bindings::MediaSessionAction::Previoustrack;
    case 89: // KEYCODE_MEDIA_REWIND
        return Web::Bindings::MediaSessionAction::Seekbackward;
    case 90: // KEYCODE_MEDIA_FAST_FORWARD
        return Web::Bindings::MediaSessionAction::Seekforward;
    default:
        return {};
    }
}

void WebViewImplementationNative::key_event(int android_key_code, u32 code_point, u32 modifier_state, bool pressed)
{
    Web::KeyEvent event {};
    event.type = pressed ? Web::KeyEvent::Type::KeyDown : Web::KeyEvent::Type::KeyUp;
    event.key = key_code_from_android(android_key_code);
    event.code_point = code_point;
    // Печатный символ без управляющих модификаторов должен вставляться в поле.
    auto modifiers = static_cast<u32>(modifier_state);
    constexpr u32 ctrl_mask = 0x1000 | 0x2000; // META_CTRL_ON | META_ALT_ON в Android
    event.should_insert_text = pressed && code_point != 0 && (modifiers & ctrl_mask) == 0;
/* warnln("ANDROID key: android_code={} web_key={} code_point={} pressed={} insert={}",
        android_key_code, static_cast<int>(event.key), code_point, pressed, event.should_insert_text); */
    // Android meta state → Web-модификаторы. Без этого Ctrl/Shift/Alt не доходили до страницы:
    // не работали Ctrl+A/Ctrl+C, выделение Shift+стрелками и прочие хоткеи.
    constexpr u32 android_shift_mask = 0x1 | 0x40 | 0x80;
    constexpr u32 android_alt_mask = 0x2 | 0x10 | 0x20;
    constexpr u32 android_ctrl_mask = 0x1000 | 0x2000 | 0x4000;
    constexpr u32 android_meta_mask = 0x10000 | 0x20000 | 0x40000;
    auto web_modifiers = Web::UIEvents::Mod_None;
    if (modifiers & android_shift_mask)
        web_modifiers = static_cast<Web::UIEvents::KeyModifier>(web_modifiers | Web::UIEvents::Mod_Shift);
    if (modifiers & android_alt_mask)
        web_modifiers = static_cast<Web::UIEvents::KeyModifier>(web_modifiers | Web::UIEvents::Mod_Alt);
    if (modifiers & android_ctrl_mask)
        web_modifiers = static_cast<Web::UIEvents::KeyModifier>(web_modifiers | Web::UIEvents::Mod_Ctrl);
    if (modifiers & android_meta_mask)
        web_modifiers = static_cast<Web::UIEvents::KeyModifier>(web_modifiers | Web::UIEvents::Mod_Super);
    event.modifiers = web_modifiers;
    auto media_action = media_session_action_from_android_key(android_key_code);
    if (media_action.has_value()) {
        // Медиа-кнопки (гарнитура, PiP-окно, локскрин, adb) уходят в системную медиа-сессию
        // страницы, а не в поле ввода/сайтовый key handler.
        if (pressed)
            WebView::Application::the().media_session_coordinator().handle_action(media_action.release_value());
        return;
    }
    enqueue_input_event(move(event));
}

void WebViewImplementationNative::send_backspace()
{
    Web::KeyEvent down {};
    down.type = Web::KeyEvent::Type::KeyDown;
    down.key = Web::UIEvents::KeyCode::Key_Backspace;
    down.code_point = 8;
    enqueue_input_event(move(down));

    Web::KeyEvent up {};
    up.type = Web::KeyEvent::Type::KeyUp;
    up.key = Web::UIEvents::KeyCode::Key_Backspace;
    enqueue_input_event(move(up));
}

void WebViewImplementationNative::context_menu_event(float x, float y)
{
    // Движок открывает контекстное меню по нажатию правой кнопки — эмулируем её.
    mouse_event(Web::UIEvents::MouseButton::Secondary, true, x, y, x, y);
    mouse_event(Web::UIEvents::MouseButton::Secondary, false, x, y, x, y);
}

// RAII для JNI local ref: освобождает ссылку даже если между созданием и DeleteLocalRef
// что-то пойдёт не так (например, Java-исключение или ранний return).
namespace {

struct JniLocalRefGuard {
    JNIEnv* env { nullptr };
    jobject ref { nullptr };

    JniLocalRefGuard(JNIEnv* environment, jobject reference)
        : env(environment)
        , ref(reference)
    {
    }

    ~JniLocalRefGuard()
    {
        if (env && ref)
            env->DeleteLocalRef(ref);
    }

    JniLocalRefGuard(JniLocalRefGuard const&) = delete;
    JniLocalRefGuard& operator=(JniLocalRefGuard const&) = delete;
};

}

void WebViewImplementationNative::did_request_context_menu(WebView::ContextMenuRequest request)
{
    JavaEnvironment env(global_vm);

    auto kind = static_cast<jint>(request.kind);
    auto link_url = request.link_navigation.has_value()
        ? request.link_navigation->url.serialize()
        : String {};
    auto page_url = url().serialize();
    auto selected = request.selected_text.value_or(String {});

    auto j_link = env.jstring_from_ak_string(link_url);
    JniLocalRefGuard link_guard { env.get(), j_link };
    auto j_page = env.jstring_from_ak_string(page_url);
    JniLocalRefGuard page_guard { env.get(), j_page };
    auto j_selected = env.jstring_from_ak_string(selected);
    JniLocalRefGuard selected_guard { env.get(), j_selected };
    env.get()->CallVoidMethod(m_java_instance, on_context_menu_method, kind, j_link, j_page, j_selected);
}

void WebViewImplementationNative::select_all()
{
    ViewImplementation::select_all();
}

void WebViewImplementationNative::copy_selected_text()
{
    auto promise = selected_text();
    promise->when_resolved([this](ByteString const& text) {
        warnln("ANDROID copy: выделено {} байт", text.length());
        if (text.is_empty())
            return;
        JavaEnvironment env(global_vm);
        auto converted = String::from_utf8(StringView { text });
        if (converted.is_error()) {
            warnln("ANDROID copy: выделенный текст не в UTF-8, пропускаем");
            return;
        }
        auto string = env.jstring_from_ak_string(converted.release_value());
        JniLocalRefGuard string_guard { env.get(), string };
        env.get()->CallVoidMethod(m_java_instance, on_selected_text_method, string);
    });
    promise->when_rejected([](Error const&) {
        warnln("ANDROID copy: не удалось получить выделенный текст");
    });
}

void WebViewImplementationNative::find_in_page(String const& query)
{
    ViewImplementation::find_in_page(Utf16String::from_utf8(query.bytes_as_string_view()), AK::CaseSensitivity::CaseInsensitive);
}

void WebViewImplementationNative::find_in_page_next_match()
{
    ViewImplementation::find_in_page_next_match();
}

void WebViewImplementationNative::find_in_page_previous_match()
{
    ViewImplementation::find_in_page_previous_match();
}

void WebViewImplementationNative::find_in_page_end()
{
    ViewImplementation::find_in_page_end();
}

void WebViewImplementationNative::touch_event(int type, float x, float y, float raw_x, float raw_y)
{
    Web::MouseEvent event {};
    event.type = type == 2 ? Web::MouseEvent::Type::MouseUp : Web::MouseEvent::Type::MouseDown;
    if (type == 1)
        event.type = Web::MouseEvent::Type::MouseMove;
    if (type == 3)
        event.type = Web::MouseEvent::Type::MouseCancel;
    event.position = Gfx::IntPoint { static_cast<int>(x), static_cast<int>(y) }.to_type<Web::DevicePixels>();
    event.screen_position = Gfx::IntPoint { static_cast<int>(raw_x), static_cast<int>(raw_y) }.to_type<Web::DevicePixels>();
    event.button = Web::UIEvents::MouseButton::Primary;
    event.buttons = type == 2 ? Web::UIEvents::MouseButton::None : Web::UIEvents::MouseButton::Primary;
    event.modifiers = Web::UIEvents::KeyModifier::Mod_None;
    event.wheel_delta_x = 0;
    event.wheel_delta_y = 0;
    event.wheel_delta_precision = Web::WheelDeltaPrecision::Discrete;
    event.click_count = 1;

    // Помечаем указатель как палец: LibWeb тогда сам отправит странице touchstart/touchmove/touchend
    // (и синтезирует совместимые mouse-события, если страница не отменила touch).
    Web::PointerProperties properties {};
    properties.pointer_id = 1;
    properties.pointer_type = Web::PointerType::Touch;
    properties.width = 1;
    properties.height = 1;
    properties.pressure = type == 2 ? 0.0 : 1.0;
    event.pointer_data = Web::PointerInputData(properties);

    enqueue_input_event(move(event));
}

void WebViewImplementationNative::wheel_event(float x, float y, double delta_x, double delta_y, int, int gesture_phase)
{
    Web::MouseEvent event {};
    event.type = Web::MouseEvent::Type::MouseWheel;
    event.position = Gfx::IntPoint { static_cast<int>(x), static_cast<int>(y) }.to_type<Web::DevicePixels>();
    event.screen_position = event.position;
    event.button = Web::UIEvents::MouseButton::None;
    event.buttons = Web::UIEvents::MouseButton::None;
    event.modifiers = Web::UIEvents::KeyModifier::Mod_None;
    // Дельта — в CSS-пикселях и может быть дробной: при медленном движении пальца каждый шаг
    // меньше пикселя, и приведение к int молча съедало бы часть прокрутки.
    event.wheel_delta_x = delta_x;
    event.wheel_delta_y = delta_y;
    event.wheel_delta_precision = Web::WheelDeltaPrecision::Precise;
    switch (gesture_phase) {
    case 1:
        event.scroll_gesture_phase = Web::ScrollGesturePhase::Ongoing;
        break;
    case 2:
        event.scroll_gesture_phase = Web::ScrollGesturePhase::Momentum;
        break;
    case 3:
        event.scroll_gesture_phase = Web::ScrollGesturePhase::Ended;
        break;
    default:
        event.scroll_gesture_phase = Web::ScrollGesturePhase::None;
        break;
    }

    enqueue_input_event(move(event));
}

}

// Буфер обмена Android: движок спрашивает текст для вставки и отдаёт скопированный.
// Строки короткие, поэтому синхронный JNI-вызов допустим: он идёт с UI-потока.
static Optional<ByteString> read_java_clipboard(JNIEnv* env, jobject instance, jmethodID method)
{
    auto value = static_cast<jstring>(env->CallObjectMethod(instance, method));
    if (!value)
        return {};
    auto chars = env->GetStringUTFChars(value, nullptr);
    ByteString text { chars };
    env->ReleaseStringUTFChars(value, chars);
    env->DeleteLocalRef(value);
    if (text.is_empty())
        return {};
    return text;
}

Web::Clipboard::SystemClipboardItem Ladybird::WebViewImplementationNative::clipboard_item() const
{
    Ladybird::JavaEnvironment env(global_vm);
    auto text = read_java_clipboard(env.get(), m_java_instance, get_clipboard_text_method);
    if (!text.has_value())
        return {};

    Web::Clipboard::SystemClipboardRepresentation representation {
        MUST(String::from_utf8("text/plain"sv)),
        move(*text),
    };
    Web::Clipboard::SystemClipboardItem item;
    item.system_clipboard_representations.append(move(representation));
    return item;
}

void Ladybird::WebViewImplementationNative::read_clipboard_item(Function<void(Web::Clipboard::SystemClipboardItem)> callback) const
{
    // Android отдаёт буфер синхронно, поэтому отвечаем сразу.
    callback(clipboard_item());
}

void Ladybird::WebViewImplementationNative::insert_clipboard_item(Web::Clipboard::SystemClipboardItem item)
{
    for (auto& representation : item.system_clipboard_representations) {
        if (auto* text = representation.data.get_pointer<ByteString>()) {
            Ladybird::JavaEnvironment env(global_vm);
            auto value = env.jstring_from_ak_string(MUST(String::from_utf8(text->view())));
            env.get()->CallVoidMethod(m_java_instance, set_clipboard_text_method, value);
            env.get()->DeleteLocalRef(value);
            return;
        }
    }
}

Optional<Function<void(Web::Permissions::PromptOutcome)>> Ladybird::WebViewImplementationNative::take_permission_prompt_callback(i32 prompt_id)
{
    auto callback = m_permission_prompt_callbacks.take(prompt_id);
    return callback;
}

// Настройки открываются из SettingsActivity, где нет своей вкладки: проверяем, что движок уже
// поднят (есть хотя бы одна вкладка), и работаем с обычной сессией приложения.
static bool any_web_view_exists()
{
    bool found = false;
    WebView::ViewImplementation::for_each_view([&](WebView::ViewImplementation&) {
        found = true;
        return AK::IterationDecision::Break;
    });
    return found;
}

// Сохранённые решения сайтов: JSON-массив {origin, name, decision}.
// Decision: "allow" (разрешено), "once" (один раз), "block" (запрещено).
String Ladybird::WebViewImplementationNative::site_permissions_json() const
{
    // Берём snapshot(): в нём есть и записи без решения — например, «эмбарго» после
    // нескольких отмен, когда сайт временно вообще не спрашивает.
    JsonArray entries;
    auto& manager = *session().permission_manager;
    auto snapshot = manager.snapshot();
    i32 entry_index = 0;
    for (auto const& item : snapshot.entries) {
        auto decision = manager.decision(item.name, item.top_level_origin);
        auto state = "none"sv;
        if (decision == WebView::PermissionDecision::Allow)
            state = "allow"sv;
        else if (decision == WebView::PermissionDecision::AllowOnce)
            state = "once"sv;
        else if (decision == WebView::PermissionDecision::Block)
            state = "block"sv;
        else if (item.state == Web::Permissions::EffectiveState::Denied)
            state = "embargo"sv;
        if (state == "none"sv)
            continue;

        JsonObject entry;
        entry.set("origin"sv, item.top_level_origin.serialize());
        entry.set("name"sv, MUST(String::from_utf8(Web::Permissions::to_string(item.name))));
        entry.set("decision"sv, state);
        entry.set("n"sv, entry_index++);
        entries.must_append(move(entry));
    }
    return entries.serialized();
}

void Ladybird::WebViewImplementationNative::revoke_site_permission(i32 entry_index)
{
    auto& manager = *session().permission_manager;
    auto snapshot = manager.snapshot();
    i32 index = 0;
    for (auto const& item : snapshot.entries) {
        auto decision = manager.decision(item.name, item.top_level_origin);
        auto visible = decision.has_value()
            || item.state == Web::Permissions::EffectiveState::Denied;
        if (!visible)
            continue;
        if (index == entry_index) {
            // Снимаем только это разрешение (решение, счётчики отмен и эмбарго этого права).
            // Остальные разрешения сайта не трогаем: reset_origin здесь был бы слишком широким.
            manager.set_decision(item.name, item.top_level_origin, {});
            return;
        }
        ++index;
    }
}

void Ladybird::WebViewImplementationNative::reset_site_permissions()
{
    auto& manager = *session().permission_manager;
    manager.reset_all_site_permissions();
}

// Все сайты обычной сессии: для каждого из четырёх разрешений состояние
// "ask" | "allow" | "once" | "block" | "embargo". Формат: плоский JSON-массив
// {origin, name, state}; сайт попадает в список, если у него есть решение или живое эмбарго.
String Ladybird::WebViewImplementationNative::all_site_permissions_json()
{
    JsonArray entries;
    if (!any_web_view_exists())
        return entries.serialized();

    auto const& manager = *WebView::Application::the().default_session().permission_manager;
    auto records = manager.site_permission_records();

    Vector<URL::Origin> origins;
    for (auto const& record : records) {
        if (!origins.contains_slow(record.origin))
            origins.append(record.origin);
    }

    for (auto const& origin : origins) {
        for (auto name : Web::Permissions::PERMISSION_NAMES) {
            auto state = "ask"sv;
            for (auto const& record : records) {
                if (!record.origin.is_same_origin(origin) || record.name != name)
                    continue;
                if (record.decision == WebView::PermissionDecision::Allow)
                    state = "allow"sv;
                else if (record.decision == WebView::PermissionDecision::AllowOnce)
                    state = "once"sv;
                else if (record.decision == WebView::PermissionDecision::Block)
                    state = "block"sv;
                else if (record.embargoed)
                    state = "embargo"sv;
                break;
            }

            JsonObject entry;
            entry.set("origin"sv, origin.serialize());
            entry.set("name"sv, MUST(String::from_utf8(Web::Permissions::to_string(name))));
            entry.set("state"sv, state);
            entries.must_append(move(entry));
        }
    }
    return entries.serialized();
}

// Решение из настроек: 0 Allow, 1 AllowOnce, 2 Block, 3 Ask (снять решение и эмбарго).
bool Ladybird::WebViewImplementationNative::set_site_permission_for_origin(StringView origin_string, StringView name_string, i32 decision_code)
{
    if (!any_web_view_exists())
        return false;

    auto parsed_url = URL::Parser::basic_parse(origin_string);
    if (!parsed_url.has_value())
        return false;
    auto origin = parsed_url->origin();
    if (origin.is_opaque())
        return false;

    auto name = Web::Permissions::permission_name_from_string(name_string);
    if (!name.has_value())
        return false;

    Optional<WebView::PermissionDecision> decision;
    switch (decision_code) {
    case 0:
        decision = WebView::PermissionDecision::Allow;
        break;
    case 1:
        decision = WebView::PermissionDecision::AllowOnce;
        break;
    case 2:
        decision = WebView::PermissionDecision::Block;
        break;
    case 3:
        break;
    default:
        return false;
    }

    auto& manager = *WebView::Application::the().default_session().permission_manager;
    manager.set_decision(*name, origin, decision);
    return true;
}

bool Ladybird::WebViewImplementationNative::reset_all_site_permissions_global()
{
    if (!any_web_view_exists())
        return false;
    auto& manager = *WebView::Application::the().default_session().permission_manager;
    manager.reset_all_site_permissions();
    return true;
}


// ============================================================================================
// B6a (PWA): Web App Manifest — discovery probe, fetch orchestration, cache per document.
// ============================================================================================
//
// Discovery happens in the page: the engine cannot read the DOM from the browser process, and
// the devtools-console channel is already taken by Kotlin's evaluateJavascript. So we run a
// self-contained script with ViewImplementation::run_javascript(); it finds the first
// <link rel="manifest" href> (resolved against document.baseURI), fetches the manifest with
// the page's own fetch() (same CORS/credentials rules as the page), and reports one JSON line
// through console.log("__LB_WAM_V1__:<probe id>:<json>"). on_console_message() intercepts the
// marker; WebView::interpret_web_app_manifest_probe() + parse_web_app_manifest() do the rest
// (pure functions in LibWebView/WebAppManifest.cpp, host-tested).
//
// Caching: the last result is kept per document (m_web_app_manifest_json), invalidated on every
// navigation (on_url_change / on_load_start). "none" is retried twice (1.2 s, 2.8 s after the
// first answer) because SPA sites often inject the manifest link from script after load.
// No persistent/HTTP cache is involved yet.

static char const* const web_app_manifest_probe_js = R"JS(
    var PROBE_MARK = "__LB_WAM_V1__:" + PROBE + ":";
    function send(payload) {
        try {
            var line = JSON.stringify(payload);
            var chunk_size = 700;
            var total = Math.max(1, Math.ceil(line.length / chunk_size));
            for (var index = 0; index < total; ++index)
                console.log(PROBE_MARK + (index + 1) + ":" + total + ":" + line.substring(index * chunk_size, (index + 1) * chunk_size));
        } catch (e) {}
    }
    try {
        var doc = String(location.href);
        var links = document.querySelectorAll("link[rel][href]");
        var href = null;
        for (var i = 0; i < links.length; ++i) {
            var rel = String(links[i].getAttribute("rel") || "").toLowerCase().split(/\s+/);
            if (rel.indexOf("manifest") === -1)
                continue;
            var raw = String(links[i].getAttribute("href") || "").replace(/^\s+|\s+$/g, "");
            if (raw.length > 0) { href = raw; break; }
        }
        if (href === null) {
            send({ v: 1, state: "none", doc: doc });
            return;
        }
        var manifestUrl;
        try {
            manifestUrl = new URL(href, document.baseURI || doc).href;
        } catch (e) {
            send({ v: 1, state: "error", doc: doc, error: "invalid-manifest-url", detail: String(e) });
            return;
        }
        fetch(manifestUrl, { redirect: "follow" }).then(function (response) {
            var finalUrl = response.url || manifestUrl;
            if (!response.ok) {
                send({ v: 1, state: "error", doc: doc, manifest_url: finalUrl, error: "http-error", status: response.status });
                return;
            }
            return response.text().then(function (text) {
                if (text.length > 262144) {
                    send({ v: 1, state: "error", doc: doc, manifest_url: finalUrl, error: "too-large", status: response.status });
                    return;
                }
                send({ v: 1, state: "ok", doc: doc, manifest_url: finalUrl, status: response.status, text: text });
            });
        }).catch(function (e) {
            send({ v: 1, state: "error", doc: doc, manifest_url: manifestUrl, error: "fetch-failed", detail: String(e) });
        });
    } catch (e) {
        send({ v: 1, state: "error", doc: "", error: "probe-failed", detail: String(e) });
    }
)JS";

static String build_web_app_manifest_probe_script(u64 probe_id)
{
    StringBuilder builder;
    builder.append("(function(){"sv);
    builder.append("var PROBE="sv);
    builder.appendff("{}", probe_id);
    builder.append(';');
    builder.append(StringView { web_app_manifest_probe_js, strlen(web_app_manifest_probe_js) });
    builder.append("})();"sv);
    return builder.to_string_without_validation();
}

void Ladybird::WebViewImplementationNative::cancel_web_app_manifest_timers()
{
    if (m_web_app_manifest_auto_probe_timer) {
        m_web_app_manifest_auto_probe_timer->stop();
        m_web_app_manifest_auto_probe_timer = nullptr;
    }
    if (m_web_app_manifest_retry_timer) {
        m_web_app_manifest_retry_timer->stop();
        m_web_app_manifest_retry_timer = nullptr;
    }
    if (m_web_app_manifest_timeout_timer) {
        m_web_app_manifest_timeout_timer->stop();
        m_web_app_manifest_timeout_timer = nullptr;
    }
}

void Ladybird::WebViewImplementationNative::deliver_web_app_manifest(String const& json)
{
    if (m_web_app_manifest_json == json)
        return;
    m_web_app_manifest_json = json;
    JavaEnvironment env(global_vm);
    auto* jni_env = env.get();
    auto json_string = env.jstring_from_ak_string(json);
    jni_env->CallVoidMethod(m_java_instance, on_web_app_manifest_method, json_string);
    jni_env->DeleteLocalRef(json_string);
}

void Ladybird::WebViewImplementationNative::reset_web_app_manifest_for_navigation(URL::URL const& document_url)
{
    ++m_web_app_manifest_generation;
    m_web_app_manifest_pending_probe.clear();
    m_web_app_manifest_probed = false;
    m_web_app_manifest_retries = 0;
    cancel_web_app_manifest_timers();

    auto scheme = document_url.scheme();
    auto http_scheme = scheme == "http"sv || scheme == "https"sv;
    if (http_scheme) {
        deliver_web_app_manifest(WebView::WebAppManifestUpdate::pending(document_url).to_json_string());
    } else {
        m_web_app_manifest_probed = true;
        deliver_web_app_manifest(WebView::WebAppManifestUpdate::unsupported(document_url).to_json_string());
    }
}

void Ladybird::WebViewImplementationNative::start_web_app_manifest_probe()
{
    if (m_web_app_manifest_pending_probe.has_value())
        return;
    auto current = url();
    auto scheme = current.scheme();
    if (scheme != "http"sv && scheme != "https"sv)
        return;

    auto probe_id = m_web_app_manifest_next_probe_id++;
    m_web_app_manifest_pending_probe = probe_id;
    auto generation = m_web_app_manifest_generation;
    m_web_app_manifest_chunk_probe = 0;
    m_web_app_manifest_chunk_total = 0;
    m_web_app_manifest_chunk_parts.clear();
    m_web_app_manifest_chunks_received = 0;
    m_web_app_manifest_probe_started_ms = AK::MonotonicTime::now().milliseconds();

    if (m_web_app_manifest_timeout_timer) {
        m_web_app_manifest_timeout_timer->stop();
        m_web_app_manifest_timeout_timer = nullptr;
    }
    // Страховка: fetch() в странице может не завершиться (сеть/зависший запрос) — снимаем pending,
    // чтобы следующий load_finish или ручной refresh могли опросить заново.
    m_web_app_manifest_timeout_timer = Core::Timer::create_single_shot(AK::Duration::from_milliseconds(8000), [this, probe_id, generation] {
        if (generation != m_web_app_manifest_generation || m_web_app_manifest_pending_probe != probe_id)
            return;
        m_web_app_manifest_pending_probe.clear();
        m_web_app_manifest_probed = true;
        warnln("ANDROID manifest: probe timeout (probe {})", probe_id);
        auto update = WebView::WebAppManifestUpdate::failed(url(), "probe-timeout"_string, "the page did not answer the manifest probe in time"_string);
        deliver_web_app_manifest(update.to_json_string());
    });
    m_web_app_manifest_timeout_timer->start();

    run_javascript(build_web_app_manifest_probe_script(probe_id));
    warnln("ANDROID manifest: probe {} started for {}", probe_id, current.serialize());
}

void Ladybird::WebViewImplementationNative::on_web_app_manifest_probe_payload(u64 probe_id, StringView payload_json)
{
    if (!m_web_app_manifest_pending_probe.has_value() || *m_web_app_manifest_pending_probe != probe_id)
        return;
    m_web_app_manifest_pending_probe.clear();
    if (m_web_app_manifest_timeout_timer) {
        m_web_app_manifest_timeout_timer->stop();
        m_web_app_manifest_timeout_timer = nullptr;
    }
    m_web_app_manifest_probed = true;
    auto const probe_elapsed_ms = AK::MonotonicTime::now().milliseconds() - m_web_app_manifest_probe_started_ms;

    auto update = WebView::interpret_web_app_manifest_probe(payload_json);

    switch (update.state) {
    case WebView::WebAppManifestState::Ok: {
        auto const& manifest = *update.manifest;
        warnln("ANDROID manifest: ok document={} manifest={} name='{}' short_name='{}' display={} start_url={} scope={} icons={} installable={}",
            manifest.document_url.serialize(),
            manifest.manifest_url.serialize(),
            manifest.name,
            manifest.short_name,
            WebView::web_app_manifest_display_to_string(manifest.display),
            manifest.start_url.serialize(),
            manifest.scope.serialize(),
            manifest.icons.size(),
            manifest.is_installable());
        m_web_app_manifest_retries = 0;
        break;
    }
    case WebView::WebAppManifestState::None: {
        warnln("ANDROID manifest: none document={} retry={}", update.document_url.serialize(), m_web_app_manifest_retries);
        // SPA-сайты часто добавляют <link rel="manifest"> скриптом уже после load; даём два шанса.
        // ПЕРЕНОС: не ретраим, если проба ответила медленно (> 800 мс) — main thread занят тяжёлой страницей,
        // и ретраи только встают в очередь и шумят probe-timeout'ами. Быстрый ответ (< 100 мс на обычных
        // страницах) по-прежнему получает оба ретрая. Состояние manifest для PWA не меняется: как и раньше
        // при отсутствии <link rel="manifest"> отдаётся "none".
        if (m_web_app_manifest_retries < web_app_manifest_max_retries && probe_elapsed_ms <= 800 && !update.document_url.serialize().is_empty()) {
            ++m_web_app_manifest_retries;
            auto generation = m_web_app_manifest_generation;
            auto delay_ms = m_web_app_manifest_retries == 1 ? 1200 : 2800;
            if (m_web_app_manifest_retry_timer) {
                m_web_app_manifest_retry_timer->stop();
                m_web_app_manifest_retry_timer = nullptr;
            }
            m_web_app_manifest_retry_timer = Core::Timer::create_single_shot(AK::Duration::from_milliseconds(delay_ms), [this, generation] {
                if (generation != m_web_app_manifest_generation)
                    return;
                if (m_web_app_manifest_pending_probe.has_value())
                    return;
                m_web_app_manifest_probed = false;
                start_web_app_manifest_probe();
            });
            m_web_app_manifest_retry_timer->start();
        }
        break;
    }
    case WebView::WebAppManifestState::Error:
        warnln("ANDROID manifest: error={} detail='{}' manifest_url={}", update.error, update.detail, update.has_manifest_url ? update.manifest_url.serialize() : ""_string);
        break;
    default:
        break;
    }

    deliver_web_app_manifest(update.to_json_string());
}

void Ladybird::WebViewImplementationNative::request_web_app_manifest(bool force)
{
    auto current = url();
    auto scheme = current.scheme();
    if (scheme != "http"sv && scheme != "https"sv) {
        deliver_web_app_manifest(WebView::WebAppManifestUpdate::unsupported(current).to_json_string());
        return;
    }
    if (m_web_app_manifest_pending_probe.has_value() && !force)
        return;
    // Обычный запрос при уже готовом результате ничего не делает: Kotlin уже получил его
    // колбэком (или прочитает геттером). force=true — переопросить документ.
    if (!force && m_web_app_manifest_probed)
        return;

    m_web_app_manifest_pending_probe.clear();
    cancel_web_app_manifest_timers();
    m_web_app_manifest_probed = false;
    m_web_app_manifest_retries = 0;
    deliver_web_app_manifest(WebView::WebAppManifestUpdate::pending(current).to_json_string());
    start_web_app_manifest_probe();
}
