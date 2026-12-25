/*
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include "ALooperEventLoopImplementation.h"
#include "VulkanProbe.h"
#include "VulkanSwapchainTest.h"
#include <android/native_window_jni.h>
#include "VulkanRenderTest.h"
#include "JNIHelpers.h"
#include <AK/ByteString.h>
#include <AK/Format.h>
#include <AK/HashMap.h>
#include <AK/JsonArray.h>
#include <AK/JsonObject.h>
#include <AK/LexicalPath.h>
#include <AK/OwnPtr.h>
#include <LibCore/DirIterator.h>
#include <LibCore/Directory.h>
#include <LibCore/EventLoop.h>
#include <LibCore/Promise.h>
#include <LibCore/System.h>
#include <LibCore/Timer.h>
#include <LibFileSystem/FileSystem.h>
#include "AndroidPictureInPictureWindow.h"
#include <LibSandbox/SandboxStats.h>
#include <LibWebView/Application.h>
#include <LibWebView/ExtensionRegistry.h>
#include <LibWebView/Extension.h>
#include <LibWebView/ViewImplementation.h>
#include <LibWebView/PictureInPictureManager.h>
#include <LibWebView/ProcessSnapshot.h>
#include <LibWebView/WebContentClient.h>
#include <LibCore/GeolocationProvider.h>
#include "GeolocationProviderAndroid.h"
#include "NotificationBackendAndroid.h"
#include "CameraAuthorizerAndroid.h"
#include "MicrophoneAuthorizerAndroid.h"
#include "MediaSessionBackendAndroid.h"
#include "AndroidCaptureAuthorizer.h"
#include <LibWebView/NotificationManager.h>
#include <LibWebView/Utilities.h>

namespace Ladybird {
void install_android_helper_launcher(JNIEnv*, jobject activity, jstring resource_dir);
void notify_helper_service_exited(ByteString const& service_name, u64 bind_token);
void rebind_helper_service(ByteString const& service_name);
Optional<ByteString> helper_service_name_for_pid(pid_t synthetic_pid);
}
#include <jni.h>
#include <sys/stat.h>

JavaVM* global_vm;
static OwnPtr<WebView::Application> s_application;
// Слабая ссылка на главный цикл событий UI: нужна, чтобы Java scheduleEventLoop могла реально
// прокачивать очередь (Core::deferred_invoke из LibWebView), а не звать no-op.
static RefPtr<Core::WeakEventLoopReference> s_main_event_loop;
// Нативная инициализация живёт столько же, сколько процесс: повторный onCreate не должен
// заново ставить EventLoopManager (иначе VERIFY(did_install) и падение).
static bool s_initialized { false };
static jobject s_java_instance;
static jmethodID s_enter_picture_in_picture_mode_method;
static jmethodID s_exit_picture_in_picture_mode_method;
static jmethodID s_update_picture_in_picture_params_method;

void exit_picture_in_picture_for_engine();
static jmethodID s_schedule_event_loop_method;
// Внешние ссылки (tel:, mailto:, market:, tg:, intent://) открываем через Android Intent.
static jmethodID s_open_external_url_method;
// Скачивание: куда сохранять и сообщение о готовом файле.
static jmethodID s_download_path_method;
static jmethodID s_download_started_method;
static jmethodID s_download_finished_method;
// 0.3.1: состояние загрузок (прогресс/скорость/статус) и удаление записи из списка.
static jmethodID s_download_state_method;
static jmethodID s_download_removed_method;

// Внешняя ссылка: единственное, что нужно движку — знать, открылось ли приложение.
class AndroidExternalURLHandler final : public WebView::ExternalURLHandler {
public:
    AndroidExternalURLHandler()
        : ExternalURLHandler("Android"_string, false)
    {
    }

    virtual void launch(URL::URL const& url, LaunchCallback callback) const override
    {
        Ladybird::JavaEnvironment env(global_vm);
        auto* jni_env = env.get();
        auto jstring = env.jstring_from_ak_string(url.serialize());
        auto opened = jni_env->CallBooleanMethod(s_java_instance, s_open_external_url_method, jstring);
        jni_env->DeleteLocalRef(jstring);
        warnln("ANDROID external: открываю через систему url={} получилось={}", url.serialize(), opened == JNI_TRUE);
        callback(opened == JNI_TRUE);
    }
};

// Движок сообщает о прогрессе загрузок. 0.3.1: каждое изменение состояния (added/updated/removed)
// уходит в Kotlin одним JSON-объектом; Completed дополнительно закрывает старый сценарий
// «Открыть/Поделиться» (onDownloadFinished).

// Состояние FileDownloader::Download -> JSON для DownloadsRepo.onEngineState.
static JsonObject download_state_to_json(WebView::FileDownloader::Download const& download)
{
    auto destination = String::from_utf8(StringView { download.destination.string() });
    auto name = String::from_utf8(StringView { download.destination.basename() });

    StringView status = "in_progress"sv;
    switch (download.status) {
    case WebView::FileDownloader::DownloadStatus::InProgress:
        status = "in_progress"sv;
        break;
    case WebView::FileDownloader::DownloadStatus::Paused:
        status = "paused"sv;
        break;
    case WebView::FileDownloader::DownloadStatus::Completed:
        status = "completed"sv;
        break;
    case WebView::FileDownloader::DownloadStatus::Canceled:
        status = "canceled"sv;
        break;
    case WebView::FileDownloader::DownloadStatus::Failed:
        status = "failed"sv;
        break;
    }

    JsonObject object;
    object.set("id"sv, static_cast<i64>(download.id));
    object.set("name"sv, name.value_or(String {}));
    object.set("url"sv, StringView { download.url.serialize() });
    object.set("path"sv, destination.value_or(String {}));
    object.set("status"sv, status);
    object.set("downloaded"sv, download.downloaded_size);
    if (download.total_size.has_value())
        object.set("total"sv, *download.total_size);
    if (download.bytes_per_second.has_value())
        object.set("speed"sv, *download.bytes_per_second);
    object.set("canResume"sv, download.can_resume);
    // Upstream 2026.51 removed Download::connection_count; Kotlin reads a missing "connections" as 0 and hides it.
    object.set("waitingRetry"sv, download.is_waiting_to_retry);
    if (download.error.has_value())
        object.set("error"sv, *download.error);
    return object;
}

// Уведомляем Java на следующем витке цикла: внутри колбэка FileDownloader нельзя ни показывать UI,
// ни дёргать движок (AK::Function, внутри которого мы находимся, разрушается при возврате).
static void notify_java_download_state(WebView::FileDownloader::Download const& download)
{
    if (!global_vm || !s_download_state_method)
        return;

    auto json = download_state_to_json(download).serialized();
    Ladybird::JavaEnvironment env(global_vm);
    auto jjson = env.jstring_from_ak_string(json);
    jstring global_json = static_cast<jstring>(env.get()->NewGlobalRef(jjson));
    env.get()->DeleteLocalRef(jjson);

    Core::deferred_invoke([global_json] {
        if (!s_java_instance || !s_download_state_method)
            return;
        Ladybird::JavaEnvironment lambda_env(global_vm);
        lambda_env.get()->CallVoidMethod(s_java_instance, s_download_state_method, global_json);
        if (lambda_env.get()->ExceptionCheck())
            lambda_env.get()->ExceptionClear();
        lambda_env.get()->DeleteGlobalRef(global_json);
    });
}

static void notify_java_download_removed(u64 download_id)
{
    if (!global_vm || !s_download_removed_method)
        return;

    Core::deferred_invoke([download_id] {
        if (!s_java_instance || !s_download_removed_method)
            return;
        Ladybird::JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(s_java_instance, s_download_removed_method, static_cast<jlong>(download_id));
        if (env.get()->ExceptionCheck())
            env.get()->ExceptionClear();
    });
}

// Уведомляем Java о готовом файле на следующем витке цикла: показывать шторку синхронно внутри
// колбэка FileDownloader нельзя — движок разрушает Function, внутри которого мы находимся.
static void notify_java_download_finished(String name, String path)
{
    Ladybird::JavaEnvironment env(global_vm);
    auto jname = env.jstring_from_ak_string(name);
    auto jpath = env.jstring_from_ak_string(path);
    jstring global_name = static_cast<jstring>(env.get()->NewGlobalRef(jname));
    jstring global_path = static_cast<jstring>(env.get()->NewGlobalRef(jpath));
    env.get()->DeleteLocalRef(jname);
    env.get()->DeleteLocalRef(jpath);

    Core::deferred_invoke([global_name, global_path] {
        Ladybird::JavaEnvironment lambda_env(global_vm);
        lambda_env.get()->CallVoidMethod(s_java_instance, s_download_finished_method, global_name, global_path);
        lambda_env.get()->DeleteGlobalRef(global_name);
        lambda_env.get()->DeleteGlobalRef(global_path);
    });
}

class AndroidDownloadObserver final : public WebView::FileDownloaderObserver {
public:
    AndroidDownloadObserver() = default;

    virtual void download_added(WebView::FileDownloader::Download const& download) override
    {
        notify_java_download_state(download);
    }

    virtual void download_updated(WebView::FileDownloader::Download const& download) override
    {
        // Прогресс/скорость/статус — на экран «Загрузки».
        notify_java_download_state(download);

        if (download.status != WebView::FileDownloader::DownloadStatus::Completed)
            return;
        Ladybird::JavaEnvironment env(global_vm);
        auto name = String::from_utf8(StringView { download.destination.basename() });
        auto path = String::from_utf8(StringView { download.destination.string() });
        if (name.is_error() || path.is_error())
            return;
        warnln("ANDROID download: готов файл {} ({})", path.value(), name.value());
        notify_java_download_finished(name.value(), path.value());
    }

    virtual void download_removed(u64 download_id, WebView::IsPrivate) override
    {
        notify_java_download_removed(download_id);
    }
};

void exit_picture_in_picture_for_engine()
{
    if (!s_java_instance || !s_exit_picture_in_picture_mode_method)
        return;
    Ladybird::JavaEnvironment env(global_vm);
    env.get()->CallVoidMethod(s_java_instance, s_exit_picture_in_picture_mode_method);
    if (env.get()->ExceptionCheck())
        env.get()->ExceptionClear();
}

void enter_picture_in_picture_for_engine(Gfx::IntSize video_size);
void update_picture_in_picture_params_for_engine(Gfx::IntSize video_size);

// Phase 1 (lb224): WebExtensions bridge between the engine (WebView::Application) and Kotlin.
// Native -> Kotlin events go through static ExtensionsBridge.onEvent(type, requestId, payloadJson).
// Everything here runs on the UI thread.
static bool s_extension_ui_ready { false };
static jclass s_extensions_bridge_class { nullptr };
static jmethodID s_extensions_on_event_method { nullptr };

static JsonArray extension_groups_to_json(Vector<WebView::ExtensionPermissionGroup> const& groups)
{
    JsonArray result;
    for (auto const& group : groups) {
        JsonObject object;
        object.set("heading"sv, group.heading);
        JsonArray lines;
        for (auto const& line : group.lines)
            lines.must_append(line);
        object.set("lines"sv, move(lines));
        result.must_append(move(object));
    }
    return result;
}

static bool dispatch_extension_event(StringView type, u64 request_id, JsonObject const& payload)
{
    if (!global_vm || !s_extensions_bridge_class || !s_extensions_on_event_method) {
        warnln("EXT_BRIDGE: no Kotlin bridge for event {}", type);
        return false;
    }
    auto payload_string = payload.serialized();
    Ladybird::JavaEnvironment env(global_vm);
    auto jtype = env.jstring_from_ak_string(MUST(String::from_utf8(type)));
    auto jpayload = env.jstring_from_ak_string(payload_string);
    env.get()->CallStaticVoidMethod(s_extensions_bridge_class, s_extensions_on_event_method, jtype, static_cast<jlong>(request_id), jpayload);
    env.get()->DeleteLocalRef(jtype);
    env.get()->DeleteLocalRef(jpayload);
    if (env.get()->ExceptionCheck()) {
        env.get()->ExceptionDescribe();
        env.get()->ExceptionClear();
        warnln("EXT_BRIDGE: Kotlin onEvent threw for {}", type);
        return false;
    }
    return true;
}

static JsonObject extension_install_prompt_to_json(WebView::ExtensionInstallPrompt const& prompt)
{
    JsonObject object;
    object.set("request_id"sv, prompt.request_id);
    object.set("is_update"sv, prompt.is_update);
    object.set("title"sv, prompt.title);
    object.set("version_line"sv, prompt.version_line);
    object.set("intro"sv, prompt.intro);
    object.set("groups"sv, extension_groups_to_json(prompt.groups));
    if (prompt.kept_intro.has_value())
        object.set("kept_intro"sv, *prompt.kept_intro);
    object.set("kept_groups"sv, extension_groups_to_json(prompt.kept_groups));
    object.set("notice"sv, prompt.notice);
    object.set("is_signed"sv, prompt.is_signed);
    object.set("is_reapproval"sv, prompt.is_reapproval);
    object.set("replaces_folder_copy"sv, prompt.replaces_folder_copy);
    return object;
}

static JsonObject extension_permission_prompt_to_json(WebView::ExtensionPermissionPrompt const& prompt)
{
    JsonObject object;
    object.set("request_id"sv, prompt.request_id);
    object.set("title"sv, prompt.title);
    object.set("intro"sv, prompt.intro);
    object.set("groups"sv, extension_groups_to_json(prompt.groups));
    return object;
}

class Application : public WebView::Application {
    WEB_VIEW_APPLICATION(Application);

public:
    explicit Application();
    ~Application() override;
    void install_download_observer() { m_download_observer = new AndroidDownloadObserver(); }

    AndroidDownloadObserver* m_download_observer { nullptr };

private:
    virtual bool should_coordinate_browser_process() const override { return false; }

    // Phase 1 (lb224): the Android UI runs the engine in-process and does not coordinate a browser process,
    // but it is the only owner of its profile, so extensions may be installed from it.
    virtual bool profile_is_owner_for_extensions() const override { return true; }

    virtual void extensions_did_change() override
    {
        warnln("EXT_BRIDGE: extensions_did_change (ui_ready={})", s_extension_ui_ready);
        if (!s_extension_ui_ready)
            return;
        JsonObject payload;
        dispatch_extension_event("changed"sv, 0, payload);
    }

    virtual void show_extension_install_prompt(WebView::ExtensionInstallPrompt const& prompt) override
    {
        warnln("EXT_BRIDGE: install_prompt request_id={} title={} signed={}", prompt.request_id, prompt.title, prompt.is_signed);
        if (!s_extension_ui_ready || !dispatch_extension_event("install_prompt"sv, prompt.request_id, extension_install_prompt_to_json(prompt))) {
            WebView::Application::the().answer_extension_install(prompt.request_id, false);
            return;
        }
    }

    virtual void show_extension_permission_prompt(WebView::ExtensionPermissionPrompt const& prompt) override
    {
        warnln("EXT_BRIDGE: permission_prompt request_id={} title={}", prompt.request_id, prompt.title);
        if (!s_extension_ui_ready || !dispatch_extension_event("permission_prompt"sv, prompt.request_id, extension_permission_prompt_to_json(prompt))) {
            WebView::Application::the().answer_extension_permission_prompt(prompt.request_id, false);
            return;
        }
    }

    virtual void close_extension_permission_prompt(u64 request_id) override
    {
        warnln("EXT_BRIDGE: close_extension_permission_prompt request_id={}", request_id);
        JsonObject payload;
        dispatch_extension_event("permission_prompt_closed"sv, request_id, payload);
    }

    virtual void show_extension_notice(String const& title, String const& text) override
    {
        warnln("EXT_BRIDGE: notice title={} text={}", title, text);
        JsonObject payload;
        payload.set("title"sv, title);
        payload.set("text"sv, text);
        dispatch_extension_event("notice"sv, 0, payload);
    }

    // Системный Picture-in-Picture у Activity включён в манифесте (android:supportsPictureInPicture),
    // значит страница может просить PiP: Document.pictureInPictureEnabled == true, а запрос
    // requestPictureInPicture() доводим до Activity.enterPictureInPictureMode (см. create_picture_in_picture_window).
    virtual bool supports_picture_in_picture() const override { return true; }

    // Запрос страницы PiP -> системный PiP Activity (движок не создаёт отдельного окна на Android).
    virtual void platform_enter_picture_in_picture(Gfx::IntSize video_size) override
    {
        enter_picture_in_picture_for_engine(video_size);
    }

    // Выход по запросу страницы (document.exitPictureInPicture) -> закрываем системное PiP-окно.
    virtual void platform_exit_picture_in_picture() override
    {
        exit_picture_in_picture_for_engine();
    }

    // Вариант A: движку нужна заглушка окна (document.pictureInPictureWindow, маршрутизация выхода),
    // системный вход выполняет ТОЛЬКО platform_enter_picture_in_picture (ниже двойного входа нет).
    virtual OwnPtr<WebView::PictureInPictureWindow> create_platform_picture_in_picture_window(Gfx::IntSize video_size) override
    {
        return make<Ladybird::AndroidPictureInPictureWindow>(video_size);
    }

    // Upstream-путь (did_request_new_web_view с PiP-хинтами) на Android не используется (Android-ветка в
    // HTMLVideoElement::request_picture_in_picture его не зовёт): возвращаем заглушку без системного входа.
    virtual OwnPtr<WebView::PictureInPictureWindow> create_picture_in_picture_window(WebView::WebContentPage&, WebView::CanonicalTraversable&, Gfx::IntSize video_size) override
    {
        return make<Ladybird::AndroidPictureInPictureWindow>(video_size);
    }

    // Android присылает прокрутку шагами жеста, но momentum-событий не шлёт:
    // пусть инерцию после конца жеста синтезирует композитор.
    virtual bool platform_reports_scroll_momentum() const override { return false; }

    // Схемы вроде tel:, mailto:, market:, tg:, intent:// отдаём системе.
    virtual void resolve_external_url_handler(URL::URL const& url, WebView::ExternalURLHandlerCallback callback) const override
    {
        (void)url;
        callback(adopt_ref(*new AndroidExternalURLHandler()));
    }

    virtual void display_error_dialog(StringView message) const override
    {
        warnln("ANDROID external: {}", message);
    }

    // Скачивание: Android спрашивает, куда сохранить файл, у Kotlin
    // (каталог приложения — писать в общий Downloads без MediaStore нельзя).
    virtual NonnullRefPtr<Core::Promise<ByteString>> ask_user_for_download_path(ByteString const& file) const override
    {
        Ladybird::JavaEnvironment env(global_vm);
        auto name = String::from_utf8(StringView { file });
        if (name.is_error())
            return Core::Promise<ByteString>::rejected(Error::from_string_literal("bad file name"));
        auto jname = env.jstring_from_ak_string(name.value());
        auto result = env.get()->CallObjectMethod(s_java_instance, s_download_path_method, jname);
        env.get()->DeleteLocalRef(jname);
        if (!result)
            return Core::Promise<ByteString>::rejected(Error::from_string_literal("no download path"));
        auto* string = static_cast<jstring>(result);
        auto const* chars = env.get()->GetStringUTFChars(string, nullptr);
        ByteString path { chars ? chars : "" };
        if (chars)
            env.get()->ReleaseStringUTFChars(string, chars);
        env.get()->DeleteLocalRef(result);
        warnln("ANDROID download: сохраняю в {}", path);
        // NB: промис резолвим отложенно: если резолвить синхронно, движок разрушает Function,
        //     внутри которого мы ещё находимся, и падает с may_defer || !called_from_inside_function.
        auto promise = Core::Promise<ByteString>::construct();
        Core::deferred_invoke([promise, path] {
            promise->resolve(path);
        });
        return promise;
    }

    // Начало загрузки: движок сам выбирает путь (каталог приложения), поэтому
    // момент старта ловим здесь и показываем плашку «Скачивание» в UI.
    virtual ErrorOr<LexicalPath> default_path_for_downloaded_file(ByteString const& file) const override
    {
        auto name = String::from_utf8(StringView { file });
        if (name.is_error())
            return Error::from_string_literal("bad file name");
        Ladybird::JavaEnvironment env(global_vm);
        auto jname = env.jstring_from_ak_string(name.value());
        // 0.2.6: путь и подтверждения (вторая загрузка/установщик) — через Kotlin downloadPathFor;
        // пустая строка = пользователь отказался → ECANCELED (движок отменяет загрузку, файл не создаётся).
        auto result = env.get()->CallObjectMethod(s_java_instance, s_download_path_method, jname);
        if (!result) {
            env.get()->ExceptionClear();
            env.get()->DeleteLocalRef(jname);
            return Error::from_errno(ECANCELED);
        }
        auto* string = static_cast<jstring>(result);
        auto const* chars = env.get()->GetStringUTFChars(string, nullptr);
        ByteString path { chars ? chars : "" };
        if (chars)
            env.get()->ReleaseStringUTFChars(string, chars);
        env.get()->DeleteLocalRef(result);
        if (path.is_empty()) {
            env.get()->DeleteLocalRef(jname);
            return Error::from_errno(ECANCELED);
        }
        // Плашка «Скачивание» — только после подтверждения.
        env.get()->CallVoidMethod(s_java_instance, s_download_started_method, jname);
        if (env.get()->ExceptionCheck())
            env.get()->ExceptionClear();
        env.get()->DeleteLocalRef(jname);
        return LexicalPath { path };
    }

    // Захват устройств (микрофон/камера): системное разрешение Android спрашиваем через наш
    // combined authorizer, иначе движок использует NoOp и считает, что система уже всё разрешила.
    virtual NonnullOwnPtr<WebView::CaptureAuthorizer> create_capture_authorizer() override
    {
        return make<Ladybird::AndroidCaptureAuthorizer>();
    }

    // Медиа-сессия: показываем уведомление с управлением воспроизведением.
    virtual OwnPtr<WebView::MediaSessionPlatformBackend> create_media_session_platform_backend() override
    {
        return make<Ladybird::AndroidMediaSessionBackend>();
    }

    virtual void display_download_confirmation_dialog(StringView download_name, LexicalPath const& path) const override
    {
        Ladybird::JavaEnvironment env(global_vm);
        auto name = String::from_utf8(download_name);
        if (name.is_error())
            return;
        notify_java_download_finished(name.value(), MUST(String::from_utf8(StringView { path.string() })));
    }
};

Application::Application() = default;

Application::~Application()
{
    delete m_download_observer;
}

void notify_helper_service_exited(ByteString const& service_name, u64 bind_token);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_initNativeCode(JNIEnv*, jobject, jstring, jstring, jobject, jstring);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_nativeNotifyHelperExited(JNIEnv*, jobject, jstring, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_nativeRebindHelper(JNIEnv*, jobject, jstring);

extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_SandboxBridge_nativeSnapshotJson(JNIEnv*, jobject);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_SandboxBridge_nativeInitStats(JNIEnv*, jobject, jstring);

// 188: общая статистика песочницы. UI-процесс задаёт путь к файлу (внутренний filesDir) и очищает слоты
// умерших процессов прошлой сессии; sandbox-процессы делают это сами в LadybirdServiceBase.initNativeCode.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_SandboxBridge_nativeInitStats(JNIEnv* env, jobject, jstring directory)
{
    if (!directory)
        return;
    auto const* raw = env->GetStringUTFChars(directory, nullptr);
    if (!raw)
        return;
    Sandbox::Stats::set_directory(StringView { raw, __builtin_strlen(raw) });
    Sandbox::Stats::clear_stale_slots();
    env->ReleaseStringUTFChars(directory, raw);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_nativeOnPictureInPictureModeChanged(JNIEnv*, jobject, jboolean);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_initNativeCode(JNIEnv* env, jobject thiz, jstring resource_dir, jstring tag_name, jobject timer_service, jstring user_dir)
{
    // Диагностика Vulkan: один раз за процесс, результат уходит в logcat.
    AndroidVulkanProbe::run_once();

    // Прототип GPU-рендера в AHardwareBuffer запускается только при наличии флаг-файла
    // (создаётся вручную через adb run-as), чтобы не тратить GPU при обычном старте.
    if (user_dir) {
        auto* raw_user_dir = env->GetStringUTFChars(user_dir, nullptr);
        if (raw_user_dir) {
            AndroidVulkan::run_hardware_buffer_render_test(StringView { raw_user_dir, __builtin_strlen(raw_user_dir) });
            env->ReleaseStringUTFChars(user_dir, raw_user_dir);
        }
    }

    if (s_initialized) {
        // Процесс уже инициализирован: Activity пересоздали, ИЛИ в том же процессе открылось
        // standalone-окно PwaActivity (B6b). Перепривязываем активити, чтобы отложенные
        // JNI-вызовы (scheduleEventLoop, openExternalUrl, downloadPathFor, onDownload*,
        // enter/exitPictureInPicture…) шли в живое окно. jmethodID перечитываем из класса
        // НОВОГО экземпляра: у LadybirdActivity и PwaActivity методы с одинаковыми именами
        // и сигнатурами, но это разные классы, и ID от старого класса невалидны.
        env->DeleteGlobalRef(s_java_instance);
        s_java_instance = env->NewGlobalRef(thiz);
        jclass rebound_class = env->GetObjectClass(s_java_instance);
        VERIFY(rebound_class);
        s_enter_picture_in_picture_mode_method = env->GetMethodID(rebound_class, "enterPictureInPictureModeForEngine", "(II)V");
        s_exit_picture_in_picture_mode_method = env->GetMethodID(rebound_class, "exitPictureInPictureModeForEngine", "()V");
        s_update_picture_in_picture_params_method = env->GetMethodID(rebound_class, "updatePictureInPictureParamsForEngine", "(II)V");
        if (!s_update_picture_in_picture_params_method)
            env->ExceptionClear();
        if (!s_exit_picture_in_picture_mode_method)
            env->ExceptionClear();
        if (!s_enter_picture_in_picture_mode_method)
            env->ExceptionClear();
        s_schedule_event_loop_method = env->GetMethodID(rebound_class, "scheduleEventLoop", "()V");
        VERIFY(s_schedule_event_loop_method);
        s_open_external_url_method = env->GetMethodID(rebound_class, "openExternalUrl", "(Ljava/lang/String;)Z");
        VERIFY(s_open_external_url_method);
        s_download_path_method = env->GetMethodID(rebound_class, "downloadPathFor", "(Ljava/lang/String;)Ljava/lang/String;");
        VERIFY(s_download_path_method);
        s_download_started_method = env->GetMethodID(rebound_class, "onDownloadStarted", "(Ljava/lang/String;)V");
        if (!s_download_started_method)
            env->ExceptionClear();
        s_download_finished_method = env->GetMethodID(rebound_class, "onDownloadFinished", "(Ljava/lang/String;Ljava/lang/String;)V");
        VERIFY(s_download_finished_method);
        s_download_state_method = env->GetMethodID(rebound_class, "onDownloadStateChanged", "(Ljava/lang/String;)V");
        if (!s_download_state_method)
            env->ExceptionClear();
        s_download_removed_method = env->GetMethodID(rebound_class, "onDownloadRemoved", "(J)V");
        if (!s_download_removed_method)
            env->ExceptionClear();
        env->DeleteLocalRef(rebound_class);
        return;
    }

    char const* raw_resource_dir = env->GetStringUTFChars(resource_dir, nullptr);
    WebView::s_ladybird_resource_root = raw_resource_dir;
    env->ReleaseStringUTFChars(resource_dir, raw_resource_dir);

    // While setting XDG environment variables in order to store user data may seem silly
    // but in our case it seems to be the most rational idea.
    char const* raw_user_dir = env->GetStringUTFChars(user_dir, nullptr);
    setenv("XDG_CONFIG_HOME", ByteString::formatted("{}/config", raw_user_dir).characters(), 1);
    setenv("XDG_DATA_HOME", ByteString::formatted("{}/userdata", raw_user_dir).characters(), 1);
    // Android: /tmp и /run недоступны, поэтому runtime-каталог и TMPDIR держим в данных приложения.
    auto runtime_dir = ByteString::formatted("{}/runtime", raw_user_dir);
    (void)mkdir(runtime_dir.characters(), 0700);
    setenv("XDG_RUNTIME_DIR", runtime_dir.characters(), 1);
    setenv("TMPDIR", runtime_dir.characters(), 1);

    // Стандартный каталог загрузок движка: <files>/Downloads. Без него любое
    // скачивание файла падает с «Unable to find download folder».
    auto downloads_dir = ByteString::formatted("{}/Downloads", raw_user_dir);
    (void)mkdir(downloads_dir.characters(), 0700);

    // Android: у процесса нет нормального HOME, а StandardPaths строит от него кэш и профиль.
    setenv("HOME", raw_user_dir, 1);
    auto cache_dir = ByteString::formatted("{}/cache", raw_user_dir);
    (void)mkdir(cache_dir.characters(), 0700);
    setenv("XDG_CACHE_HOME", cache_dir.characters(), 1);
    // Временный канал диагностики для Rust-части: eprintln из Rust не попадает в logcat.
    env->ReleaseStringUTFChars(user_dir, raw_user_dir);

    char const* raw_tag_name = env->GetStringUTFChars(tag_name, nullptr);
    AK::set_log_tag_name(raw_tag_name);
    env->ReleaseStringUTFChars(tag_name, raw_tag_name);

    dbgln("Set resource dir to {}", WebView::s_ladybird_resource_root);

    auto file_or_error = Core::System::open(MUST(String::formatted("{}/res/icons/48x48/app-browser.png", WebView::s_ladybird_resource_root)), O_RDONLY);
    if (file_or_error.is_error()) {
        dbgln("No resource files, perhaps extracting went wrong?");
    } else {
        dbgln("Found app-browser.png");
        dbgln("Hopefully no developer changed the asset files and expected them to be re-extracted!");
    }

    env->GetJavaVM(&global_vm);
    VERIFY(global_vm);

    s_java_instance = env->NewGlobalRef(thiz);
    jclass clazz = env->GetObjectClass(s_java_instance);
    VERIFY(clazz);
    s_enter_picture_in_picture_mode_method = env->GetMethodID(clazz, "enterPictureInPictureModeForEngine", "(II)V");
    s_exit_picture_in_picture_mode_method = env->GetMethodID(clazz, "exitPictureInPictureModeForEngine", "()V");
    s_update_picture_in_picture_params_method = env->GetMethodID(clazz, "updatePictureInPictureParamsForEngine", "(II)V");
    if (!s_update_picture_in_picture_params_method)
        env->ExceptionClear();
    if (!s_exit_picture_in_picture_mode_method)
        env->ExceptionClear();
    if (!s_enter_picture_in_picture_mode_method)
        env->ExceptionClear();
    s_schedule_event_loop_method = env->GetMethodID(clazz, "scheduleEventLoop", "()V");
    VERIFY(s_schedule_event_loop_method);

    s_open_external_url_method = env->GetMethodID(clazz, "openExternalUrl", "(Ljava/lang/String;)Z");
    VERIFY(s_open_external_url_method);

    s_download_path_method = env->GetMethodID(clazz, "downloadPathFor", "(Ljava/lang/String;)Ljava/lang/String;");
    s_download_started_method = env->GetMethodID(clazz, "onDownloadStarted", "(Ljava/lang/String;)V");
    // Метод необязательный: без него загрузки работают, просто без плашки.
    if (!s_download_started_method) {
        env->ExceptionClear();
        warnln("Android: onDownloadStarted не найден, плашка загрузки отключена");
    }
    VERIFY(s_download_path_method);
    s_download_finished_method = env->GetMethodID(clazz, "onDownloadFinished", "(Ljava/lang/String;Ljava/lang/String;)V");
    VERIFY(s_download_finished_method);
    // 0.3.1: необязательные колбэки экрана «Загрузки»; без них старые загрузки продолжают работать.
    s_download_state_method = env->GetMethodID(clazz, "onDownloadStateChanged", "(Ljava/lang/String;)V");
    if (!s_download_state_method)
        env->ExceptionClear();
    s_download_removed_method = env->GetMethodID(clazz, "onDownloadRemoved", "(J)V");
    if (!s_download_removed_method)
        env->ExceptionClear();
    env->DeleteLocalRef(clazz);

    {
        auto bridge_class = env->FindClass("tech/tenlux/ladybird/ExtensionsBridge");
        if (bridge_class) {
            s_extensions_bridge_class = reinterpret_cast<jclass>(env->NewGlobalRef(bridge_class));
            s_extensions_on_event_method = env->GetStaticMethodID(s_extensions_bridge_class, "onEvent", "(Ljava/lang/String;JLjava/lang/String;)V");
            if (!s_extensions_on_event_method) {
                env->ExceptionClear();
                warnln("EXT_BRIDGE: static onEvent not found");
            }
            env->DeleteLocalRef(bridge_class);
        } else {
            env->ExceptionClear();
            warnln("EXT_BRIDGE: ExtensionsBridge class not found");
        }
    }

    jobject timer_service_ref = env->NewGlobalRef(timer_service);

    auto* event_loop_manager = new Ladybird::ALooperEventLoopManager(timer_service_ref);
    event_loop_manager->on_did_post_event = [] {
        Ladybird::JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(s_java_instance, s_schedule_event_loop_method);
    };
    Core::EventLoopManager::install(*event_loop_manager);
    // Application::create сам создаёт главный цикл событий (и проверяет, что текущего ещё нет),
    // поэтому свой EventLoop здесь не заводим.

    // The strings cannot be empty
    // На Android GPU-путь ещё не готов: просим CPU-отрисовку, иначе браузер ждёт GPU-кадры.
    static StringView s_arguments[] = { "ladybird"sv, "--force-cpu-painting"sv };
    Main::Arguments arguments = {
        .argc = 2,
        .argv = nullptr,
        .strings = Span<StringView> { s_arguments }
    };

    // FIXME: We are not making use of this Application object to track our processes.
    // So, right now, the Application's ProcessManager is constantly empty.
    // (However, LibWebView depends on an Application object existing, so we do have to actually create one.)
    // Лончер хелперов нужен ДО Application::create: оно само запускает RequestServer и ImageDecoder.
    Ladybird::install_android_helper_launcher(env, s_java_instance, resource_dir);

    // Геолокация: ставим Android-провайдер до создания Application, иначе движок
    // решит, что провайдера нет, и выставит геолокации глобальный «запрещено».
    Core::GeolocationProvider::set_provider_functions(&Ladybird::create_android_geolocation_provider, &Ladybird::android_geolocation_provider_is_available);

    auto application_or_error = Application::create(arguments);
    if (application_or_error.is_error()) {
        warnln("Android: не удалось создать Application: {}", application_or_error.error());
        return;
    }
    s_application = application_or_error.release_value();
    static_cast<Application&>(*s_application).install_download_observer();

    // Медиа-сессия: апстрим ставит бэкенд в Application::execute(), а Android-порт
    // execute() не вызывает, поэтому ставим здесь.
    // Вызовы через базовый класс: у нашего Application эти члены объявлены в закрытой части.
    static_cast<WebView::Application&>(*s_application).set_media_session_platform_backend(
        static_cast<WebView::Application&>(*s_application).create_media_session_platform_backend());

    // Уведомления сайтов: заменяем заглушку движка на системную шторку Android.
    auto notification_backend = adopt_own(*new Ladybird::AndroidNotificationBackend());
    Ladybird::AndroidNotificationBackend::set_instance(notification_backend.ptr());
    WebView::NotificationManager::the().set_backend(move(notification_backend));

    s_main_event_loop = Core::EventLoop::current_weak();
    s_initialized = true;
    s_extension_ui_ready = true;
    warnln("EXT_BRIDGE: ready");
/*     warnln("ANDROID uiloop: главный цикл сохранён для execMainEventLoop"); */

}

extern "C" JNIEXPORT jstring JNICALL Java_tech_tenlux_ladybird_ExtensionsBridge_installedJson(JNIEnv*, jclass);
extern "C" JNIEXPORT jboolean JNICALL Java_tech_tenlux_ladybird_ExtensionsBridge_install(JNIEnv*, jclass, jstring);
extern "C" JNIEXPORT void JNICALL Java_tech_tenlux_ladybird_ExtensionsBridge_answerInstall(JNIEnv*, jclass, jlong, jboolean);
extern "C" JNIEXPORT void JNICALL Java_tech_tenlux_ladybird_ExtensionsBridge_answerPermission(JNIEnv*, jclass, jlong, jboolean);
extern "C" JNIEXPORT void JNICALL Java_tech_tenlux_ladybird_ExtensionsBridge_setEnabled(JNIEnv*, jclass, jstring, jboolean);
extern "C" JNIEXPORT void JNICALL Java_tech_tenlux_ladybird_ExtensionsBridge_remove(JNIEnv*, jclass, jstring);
extern "C" JNIEXPORT void JNICALL Java_tech_tenlux_ladybird_ExtensionsBridge_review(JNIEnv*, jclass, jstring);
extern "C" JNIEXPORT jboolean JNICALL Java_tech_tenlux_ladybird_ExtensionsBridge_isAllowUnsigned(JNIEnv*, jclass);
extern "C" JNIEXPORT void JNICALL Java_tech_tenlux_ladybird_ExtensionsBridge_setAllowUnsigned(JNIEnv*, jclass, jboolean);
extern "C" JNIEXPORT void JNICALL Java_tech_tenlux_ladybird_ExtensionsBridge_setUiLocale(JNIEnv*, jclass, jstring);

static bool extension_path_from_jstring(JNIEnv* env, jstring jpath, ByteString& out)
{
    if (!jpath)
        return false;
    auto const* raw = env->GetStringUTFChars(jpath, nullptr);
    if (!raw)
        return false;
    out = ByteString { raw };
    env->ReleaseStringUTFChars(jpath, raw);
    return true;
}

// Phase 1 (lb224): JNI surface of the WebExtensions registry, called by tech.tenlux.ladybird.ExtensionsBridge.
extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_installedJson(JNIEnv*, jclass)
{
    if (!global_vm || !s_initialized || !s_application)
        return nullptr;
    JsonArray array;
    for (auto const& extension : WebView::Application::the().extension_registry().installed()) {
        JsonObject object;
        object.set("id"sv, extension.id);
        object.set("name"sv, extension.name);
        object.set("version"sv, extension.version);
        object.set("enabled"sv, extension.enabled);
        object.set("loaded"sv, extension.is_loaded);
        object.set("can_review"sv, extension.can_review);
        object.set("install_time"sv, extension.install_time);
        if (extension.load_error.has_value())
            object.set("load_error"sv, *extension.load_error);
        object.set("update_pending"sv, extension.is_update_pending);
        object.set("removed"sv, extension.removed);
        object.set("removal_pending"sv, extension.is_removal_pending);
        array.must_append(move(object));
    }
    Ladybird::JavaEnvironment env(global_vm);
    return env.jstring_from_ak_string(array.serialized());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_install(JNIEnv* env, jclass, jstring jpath)
{
    if (!s_initialized || !s_application)
        return JNI_FALSE;
    ByteString path;
    if (!extension_path_from_jstring(env, jpath, path))
        return JNI_FALSE;
    warnln("EXT_BRIDGE: begin_extension_install({})", path);
    WebView::Application::the().begin_extension_install(path);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_answerInstall(JNIEnv*, jclass, jlong request_id, jboolean accepted)
{
    if (!s_initialized || !s_application)
        return;
    warnln("EXT_BRIDGE: answer_extension_install({}, {})", static_cast<u64>(request_id), accepted == JNI_TRUE);
    WebView::Application::the().answer_extension_install(static_cast<u64>(request_id), accepted == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_answerPermission(JNIEnv*, jclass, jlong request_id, jboolean accepted)
{
    if (!s_initialized || !s_application)
        return;
    warnln("EXT_BRIDGE: answer_extension_permission_prompt({}, {})", static_cast<u64>(request_id), accepted == JNI_TRUE);
    WebView::Application::the().answer_extension_permission_prompt(static_cast<u64>(request_id), accepted == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_setEnabled(JNIEnv* env, jclass, jstring jid, jboolean enabled)
{
    if (!s_initialized || !s_application)
        return;
    ByteString id;
    if (!extension_path_from_jstring(env, jid, id))
        return;
    warnln("EXT_BRIDGE: set_installed_extension_enabled({}, {})", id, enabled == JNI_TRUE);
    WebView::Application::the().set_installed_extension_enabled(id, enabled == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_remove(JNIEnv* env, jclass, jstring jid)
{
    if (!s_initialized || !s_application)
        return;
    ByteString id;
    if (!extension_path_from_jstring(env, jid, id))
        return;
    warnln("EXT_BRIDGE: remove_installed_extension({})", id);
    WebView::Application::the().remove_installed_extension(id);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_review(JNIEnv* env, jclass, jstring jid)
{
    if (!s_initialized || !s_application)
        return;
    ByteString id;
    if (!extension_path_from_jstring(env, jid, id))
        return;
    warnln("EXT_BRIDGE: review installed extension {}", id);
    WebView::Application::the().begin_extension_install(id, WebView::Application::ExtensionInstallSource::Installed);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_isAllowUnsigned(JNIEnv*, jclass)
{
    if (!s_initialized || !s_application)
        return JNI_FALSE;
    return WebView::Application::settings().config_variable_as_bool(WebView::ConfigVariableID::AllowUnsignedExtensions) ? JNI_TRUE : JNI_FALSE;
}

// Limes B3 (lb240): the UI language for the browser's own extension text (install/permission prompts and notices).
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_setUiLocale(JNIEnv* env, jclass, jstring jlocale)
{
    if (!s_initialized || !s_application)
        return;
    ByteString locale;
    if (!extension_path_from_jstring(env, jlocale, locale))
        return;
    warnln("EXT_BRIDGE: set_ui_locale({})", locale);
    WebView::Application::the().extension_registry().set_ui_locale(locale);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_setAllowUnsigned(JNIEnv*, jclass, jboolean allow)
{
    if (!s_initialized || !s_application)
        return;
    auto value = allow == JNI_TRUE;
    WebView::Application::settings().set_config_variable(WebView::ConfigVariableID::AllowUnsignedExtensions, JsonValue { value }, WebView::Settings::PersistChange::Yes);
    WebView::Application::the().extension_registry().set_allow_unsigned(value);
    warnln("EXT_BRIDGE: set_allow_unsigned({})", value);
}

// B1 (lb248): toolbar actions of the loaded WebExtensions for one tab, as JSON for Kotlin.
// The engine is authoritative: Extension::action_state(tab_id) carries the title/badge/enabled state that the
// extension set (browserAction/action API), and Application::extension_popup_url() resolves the popup URL for the
// tab, including action.setPopup(). A tab has one popup; only extensions with a popup are listed (onClicked-only
// buttons are out of scope for the popup prototype). tab_id is the view id of our WebViewImplementationNative.
extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_actionsJson(JNIEnv*, jclass, jlong);

extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_ExtensionsBridge_actionsJson(JNIEnv*, jclass, jlong view_id)
{
    if (!global_vm || !s_initialized || !s_application)
        return nullptr;
    JsonArray array;
    auto& application = WebView::Application::the();
    if (auto owner_view = WebView::ViewImplementation::find_view_by_id(static_cast<u64>(view_id)); owner_view.has_value()) {
        auto& view = *owner_view;
        for (auto const& extension : application.extension_registry().extensions()) {
            if (!extension->is_loaded() || !extension->has_browser_action())
                continue;
            auto popup_url = application.extension_popup_url(view, extension->id());
            if (popup_url.is_error())
                continue;
            auto state = extension->action_state(view.view_id());
            if (!state.has_value() || !state->enabled)
                continue;
            JsonObject object;
            object.set("id"sv, extension->id());
            object.set("name"sv, extension->name());
            object.set("title"sv, state->title.is_empty() ? extension->name() : state->title);
            object.set("popup_url"sv, popup_url.value().serialize());
            object.set("badge"sv, state->badge_text);
            array.must_append(move(object));
        }
    }
    Ladybird::JavaEnvironment env(global_vm);
    return env.jstring_from_ak_string(array.serialized());
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_execMainEventLoop(JNIEnv*, jobject /* thiz */);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_execMainEventLoop(JNIEnv*, jobject /* thiz */)
{
    if (s_main_event_loop) {
        if (auto strong_loop = s_main_event_loop->take()) {
            Core::EventLoop::current().pump(Core::EventLoop::WaitMode::PollForEvents);
        }
    }
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_disposeNativeCode(JNIEnv*, jobject /* thiz */);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_disposeNativeCode(JNIEnv*, jobject /* thiz */)
{
    // Ничего не сбрасываем: нативное состояние (Application, EventLoopManager, main event loop, JNI
    // ссылки) живёт столько же, сколько процесс. Если активити пересоздаётся (смена языка, поворот,
    // ночная тема), initNativeCode выходит рано и только перепривязывает Activity — иначе новый
    // WebViewImplementationNative падает на обнулённых указателях.
    // EventLoopManager не удаляем по той же причине: LibCore держит его в статическом указателе.
}


void enter_picture_in_picture_for_engine(Gfx::IntSize video_size)
{
    if (!s_java_instance)
        return;
    Ladybird::JavaEnvironment env(global_vm);
    if (!s_enter_picture_in_picture_mode_method) {
        env.get()->ExceptionClear();
        return;
    }
    env.get()->CallVoidMethod(s_java_instance, s_enter_picture_in_picture_mode_method, video_size.width(), video_size.height());
    if (env.get()->ExceptionCheck())
        env.get()->ExceptionClear();
}

void update_picture_in_picture_params_for_engine(Gfx::IntSize video_size)
{
    if (!s_java_instance || !s_update_picture_in_picture_params_method)
        return;
    Ladybird::JavaEnvironment env(global_vm);
    env.get()->CallVoidMethod(s_java_instance, s_update_picture_in_picture_params_method, video_size.width(), video_size.height());
    if (env.get()->ExceptionCheck())
        env.get()->ExceptionClear();
}
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_nativeNotifyHelperExited(JNIEnv* env, jobject, jstring service_name, jlong bind_token)
{
    if (!service_name)
        return;
    auto const* raw = env->GetStringUTFChars(service_name, nullptr);
    if (!raw)
        return;
    Ladybird::notify_helper_service_exited(ByteString { raw }, static_cast<u64>(bind_token));
    env->ReleaseStringUTFChars(service_name, raw);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_nativeRebindHelper(JNIEnv* env, jobject, jstring service_name)
{
    if (!service_name)
        return;
    auto const* raw = env->GetStringUTFChars(service_name, nullptr);
    if (!raw)
        return;
    Ladybird::rebind_helper_service(ByteString { raw });
    env->ReleaseStringUTFChars(service_name, raw);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_nativeOnPictureInPictureModeChanged(JNIEnv*, jobject, jboolean in_picture_in_picture)
{
    if (in_picture_in_picture) {
        // PiP variant A: on entering PiP draw only the active video frame (letterboxed) into the presented window;
        // on exit return to normal page compositing. No-op until the compositor presentation client is connected.
        if (s_application) {
            static_cast<WebView::Application&>(*s_application).set_compositor_video_only_mode(true);
        }
        // The system reports the Activity entered PiP after the engine requested it (requestPictureInPicture ->
        // page_did_request_picture_in_picture -> enterPictureInPictureModeForEngine). Notify the engine via a
        // separate IPC so it creates the JS window (document.pictureInPictureWindow), dispatches
        // enterpictureinpicture and resolves the promise outside the click exec-context (otherwise the Android
        // event-loop coalesces the tasks and the engine aborts "a native function is called from a running
        // execution context").
        WebView::PictureInPictureManager::the().platform_enter_completed();
        return;
    }
    // The system left PiP (engine request document.exitPictureInPicture -> page_did_exit_picture_in_picture ->
    // exitPictureInPictureModeForEngine -> startActivity restore, or the user closed X/swiped/Back). Notify the
    // engine via the separate IPC (picture_in_picture_exit_completed, symmetric to enter-completed): outside the
    // click exec-context the engine dispatches leavepictureinpicture (PictureInPictureEvent with window), resets
    // pictureInPictureElement/document.pictureInPictureWindow to null, resolves the exit promise and closes the
    // window. Do not call close_all_windows() here: it sends window_did_close both to the engine /open_window and
    // the UI stub and would confuse the two-phase exit (double leave/reset). The platform stub window on the UI
    // side is removed by platform_exit_completed(). Guard against re-entering.
    static bool completing_exit = false;
    if (completing_exit)
        return;
    completing_exit = true;
    WebView::PictureInPictureManager::the().platform_exit_completed();
    completing_exit = false;
    // PiP variant A: leaving PiP returns to normal page compositing.
    if (s_application) {
        static_cast<WebView::Application&>(*s_application).set_compositor_video_only_mode(false);
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_nativeVulkanSwapchainTest(JNIEnv* env, jobject, jobject surface);

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_LadybirdActivity_nativeVulkanSwapchainTest(JNIEnv* env, jobject, jobject surface)
{
    if (!surface)
        return JNI_FALSE;
    auto* window = ANativeWindow_fromSurface(env, surface);
    if (!window) {
        warnln("SWAPCHAIN-TEST: ANativeWindow_fromSurface вернул null");
        return JNI_FALSE;
    }
    bool const success = AndroidVulkan::run_swapchain_test(window);
    ANativeWindow_release(window);
    return success ? JNI_TRUE : JNI_FALSE;
}

// ---------------------------------------------------------------------------
// 0.3.1: Загрузки. Kotlin (DownloadsRepo) управляет FileDownloader через эти JNI-методы.
// Все они вызываются с главного потока Java — он же прокачивает главный EventLoop движка
// (LadybirdActivity.scheduleEventLoop -> execMainEventLoop), поэтому это не реентерабельный
// вызов из колбэка движка и движок можно дёргать напрямую.
// ---------------------------------------------------------------------------

static WebView::FileDownloader* android_file_downloader()
{
    if (!s_initialized || !s_application)
        return nullptr;
    return &s_application->file_downloader();
}

// Потоки на загрузку из SharedPreferences: пишем в живой Settings в памяти, без persist_settings().
// PersistChange::No намеренно: Settings.json — вотчина EngineSettings (DNS/фичи пишутся туда напрямую),
// а полный persist_settings() перезаписал бы его устаревшими значениями из памяти.
extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativeApplyDownloadSettings(JNIEnv*, jobject, jint, jboolean);
extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativeDownloadSnapshot(JNIEnv*, jobject);
extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativePauseDownload(JNIEnv*, jobject, jlong);
extern "C" JNIEXPORT jlong JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativeContinueDownload(JNIEnv*, jobject, jlong);
extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativeCancelDownload(JNIEnv*, jobject, jlong);
extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativeDismissDownload(JNIEnv*, jobject, jlong);
extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativeApplyDownloadSettings(JNIEnv*, jobject, jint max_connections, jboolean split_without_validators)
{
    if (!s_initialized || !s_application)
        return JNI_FALSE;

    auto connections = static_cast<int>(max_connections);
    if (connections < 1)
        connections = 1;
    if (connections > 16)
        connections = 16;

    auto& settings = WebView::Application::settings();
    settings.set_config_variable(WebView::ConfigVariableID::MaximumConnectionsPerDownload, JsonValue { static_cast<i64>(connections) }, WebView::Settings::PersistChange::No);
    // Без валидаторов (ETag/Last-Modified) движок по умолчанию не делит файл на диапазоны; включаем
    // разбиение только когда пользователь выбрал больше одного потока (1 = всегда одно соединение).
    settings.set_config_variable(WebView::ConfigVariableID::SplitDownloadsWithoutValidators, JsonValue { split_without_validators == JNI_TRUE }, WebView::Settings::PersistChange::No);
    warnln("ANDROID download: настройки потоков: connections={}, split_without_validators={}", connections, split_without_validators == JNI_TRUE);
    return JNI_TRUE;
}

// 187: снимок процессов движка для «Песочницы на виду»: какие вкладки/URL держит каждый WebContent.
// Вызывать ТОЛЬКО с main-потока: ProcessManager::verify_event_loop() требует поток, где создан менеджер.
extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_SandboxBridge_nativeSnapshotJson(JNIEnv*, jobject)
{
    if (!global_vm)
        return nullptr;

    auto json = "[]"_string;
    if (s_initialized && s_application) {
        JsonArray array;
        for (auto const& snapshot : WebView::process_snapshots(WebView::Application::the().process_manager())) {
            JsonObject object;
            object.set("pid"sv, static_cast<i64>(snapshot.pid));
            object.set("type"sv, static_cast<i64>(snapshot.type));
            // Process::is_private() на Android не выставляется (set_is_private только в desktop HelperProcess.cpp),
            // поэтому private-флаг берём у живого WebContentClient (его сессия — private).
            bool is_private = snapshot.is_private == WebView::IsPrivate::Yes;
            if (snapshot.type == WebView::ProcessType::WebContent) {
                if (auto process = WebView::Application::the().process_manager().find_process(snapshot.pid); process.has_value()) {
                    if (auto client = process->client<WebView::WebContentClient>())
                        is_private = client->is_private() == WebView::IsPrivate::Yes;
                }
            }
            object.set("isPrivate"sv, is_private);
            if (auto name = Ladybird::helper_service_name_for_pid(snapshot.pid); name.has_value())
                object.set("serviceName"sv, name->view());
            if (snapshot.title.has_value())
                object.set("title"sv, snapshot.title->to_utf8());
            if (snapshot.site_url.has_value())
                object.set("siteUrl"sv, StringView { snapshot.site_url->serialize() });
            if (snapshot.page.has_value())
                object.set("pageUrl"sv, StringView { snapshot.page->url.serialize() });
            JsonArray tabs;
            for (auto const& tab : snapshot.tabs) {
                JsonObject tab_object;
                tab_object.set("title"sv, tab.title.to_utf8());
                tab_object.set("url"sv, StringView { tab.page.url.serialize() });
                tabs.must_append(move(tab_object));
            }
            object.set("tabs"sv, move(tabs));
            JsonArray frames;
            for (auto const& frame : snapshot.frames) {
                JsonObject frame_object;
                frame_object.set("url"sv, StringView { frame.url.serialize() });
                frame_object.set("sandboxed"sv, frame.is_sandboxed);
                frames.must_append(move(frame_object));
            }
            object.set("frames"sv, move(frames));
            array.must_append(move(object));
        }
        json = array.serialized();
    }
    Ladybird::JavaEnvironment env(global_vm);
    return env.jstring_from_ak_string(json);
}

// Снимок всех загрузок движка (включая восстановленные из DownloadStore после перезапуска).
extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativeDownloadSnapshot(JNIEnv*, jobject)
{
    if (!global_vm)
        return nullptr;

    auto json = "[]"_string;
    if (s_initialized && s_application) {
        JsonArray array;
        for (auto const& download : s_application->file_downloader().downloads())
            array.must_append(download_state_to_json(download));
        json = array.serialized();
    }
    Ladybird::JavaEnvironment env(global_vm);
    return env.jstring_from_ak_string(json);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativePauseDownload(JNIEnv*, jobject, jlong download_id)
{
    auto* downloader = android_file_downloader();
    if (!downloader || download_id < 0)
        return JNI_FALSE;

    auto id = static_cast<u64>(download_id);
    auto download = downloader->download(id);
    // pause_download работает только для InProgress с can_resume (сервер отдаёт диапазоны с валидатором).
    if (!download.has_value() || download->status != WebView::FileDownloader::DownloadStatus::InProgress || !download->can_resume)
        return JNI_FALSE;
    downloader->pause_download(id);
    return JNI_TRUE;
}

// «Продолжить»: Paused (в т.ч. поставленная движком при зависании) -> resume_download с докачкой;
// Failed -> движок удаляет временный файл и не умеет возобновлять, поэтому новый download_file по URL.
// Возвращает id загрузки, которую теперь надо показывать (для Paused — тот же), или -1.
extern "C" JNIEXPORT jlong JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativeContinueDownload(JNIEnv*, jobject, jlong download_id)
{
    auto* downloader = android_file_downloader();
    if (!downloader || download_id < 0)
        return -1;

    auto id = static_cast<u64>(download_id);
    auto download = downloader->download(id);
    if (!download.has_value())
        return -1;

    auto status = download->status;
    if (status == WebView::FileDownloader::DownloadStatus::Paused) {
        downloader->resume_download(id);
        return static_cast<jlong>(id);
    }

    if (status == WebView::FileDownloader::DownloadStatus::Failed) {
        // Копируем URL/путь до вызова: download_file добавляет запись в m_downloads и может перевыделить вектор.
        URL::URL url = download->url;
        LexicalPath destination = download->destination;
        auto new_id = downloader->download_file(WebView::IsPrivate::No, url, move(destination), WebView::FileDownloader::MayReplaceDestination::No);
        // Старую Failed-запись убираем, чтобы в списке не осталось двух строк одного файла.
        (void)downloader->remove_inactive_download(id);
        warnln("ANDROID download: перезапуск упавшей загрузки {} -> {}", id, new_id);
        return static_cast<jlong>(new_id);
    }

    return -1;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativeCancelDownload(JNIEnv*, jobject, jlong download_id)
{
    auto* downloader = android_file_downloader();
    if (!downloader || download_id < 0)
        return JNI_FALSE;

    auto id = static_cast<u64>(download_id);
    auto download = downloader->download(id);
    if (!download.has_value() || !WebView::FileDownloader::status_is_active(download->status))
        return JNI_FALSE;
    downloader->cancel_download(id);
    return JNI_TRUE;
}

// «Убрать» упавшую/отменённую загрузку из списка: удаляет только её запись в FileDownloader.
extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_DownloadsRepo_nativeDismissDownload(JNIEnv*, jobject, jlong download_id)
{
    auto* downloader = android_file_downloader();
    if (!downloader || download_id < 0)
        return JNI_FALSE;
    return downloader->remove_inactive_download(static_cast<u64>(download_id)) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_PwaActivity_initNativeCode(JNIEnv*, jobject, jstring, jstring, jobject, jstring);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_PwaActivity_nativeNotifyHelperExited(JNIEnv*, jobject, jstring, jlong);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_PwaActivity_nativeRebindHelper(JNIEnv*, jobject, jstring);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_PwaActivity_execMainEventLoop(JNIEnv*, jobject);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_PwaActivity_disposeNativeCode(JNIEnv*, jobject);

// ---------------------------------------------------------------------------
// B6b: standalone-окно PWA (PwaActivity) живёт в том же процессе и на том же движке, что и
// браузер. Его JNI-методы — тонкие обёртки над теми же функциями, что у LadybirdActivity:
// s_java_instance при initNativeCode перепривязывается к тому окну, которое сейчас на экране
// (см. ветку s_initialized выше), поэтому колбэки движка уходят в правильную Activity.
// ---------------------------------------------------------------------------
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_PwaActivity_initNativeCode(JNIEnv* env, jobject thiz, jstring resource_dir, jstring tag_name, jobject timer_service, jstring user_dir)
{
    Java_tech_tenlux_ladybird_LadybirdActivity_initNativeCode(env, thiz, resource_dir, tag_name, timer_service, user_dir);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_PwaActivity_nativeNotifyHelperExited(JNIEnv* env, jobject thiz, jstring service_name, jlong bind_token)
{
    Java_tech_tenlux_ladybird_LadybirdActivity_nativeNotifyHelperExited(env, thiz, service_name, bind_token);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_PwaActivity_nativeRebindHelper(JNIEnv* env, jobject thiz, jstring service_name)
{
    Java_tech_tenlux_ladybird_LadybirdActivity_nativeRebindHelper(env, thiz, service_name);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_PwaActivity_execMainEventLoop(JNIEnv* env, jobject thiz)
{
    Java_tech_tenlux_ladybird_LadybirdActivity_execMainEventLoop(env, thiz);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_PwaActivity_disposeNativeCode(JNIEnv* env, jobject thiz)
{
    Java_tech_tenlux_ladybird_LadybirdActivity_disposeNativeCode(env, thiz);
}
