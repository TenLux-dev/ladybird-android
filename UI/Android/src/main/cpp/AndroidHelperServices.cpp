/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Android: сервисы Ladybird (WebContent, RequestServer, ImageDecoder) — это настоящие отдельные
// процессы. UI-процесс создаёт socketpair и просит Java привязать нужный сервис, передав ему
// второй конец сокета. Транспорт возвращается в LibWebView через хук Process.

#include <AK/Error.h>
#include <AK/Format.h>
#include <LibCore/Socket.h>
#include <LibCore/System.h>
#include <LibIPC/Transport.h>
#include <AK/HashMap.h>
#include <AK/Optional.h>
#include <LibWebView/Application.h>
#include <LibWebView/Process.h>
#include <LibWebView/ProcessManager.h>
#include <jni.h>
#include <unistd.h>

extern JavaVM* global_vm;

namespace Ladybird {

static jobject s_activity { nullptr };
static jclass s_launcher_class { nullptr };
static jmethodID s_bind_method { nullptr };
static jstring s_resource_dir { nullptr };

void install_android_helper_launcher(JNIEnv* env, jobject activity, jstring resource_dir);

// 0.2.7: связка «bind-токен → синтетический pid» и отчёт о выходе хелпера движку.
// Имя сервиса не годится как ключ: MediaServer/AudioServer — синглтоны, и новый bind перезаписывает
// pid старого процесса ещё до того, как UI-поток обработает его onServiceDisconnected. Тогда выход
// старого MediaServer мог отчитаться чужим pid (и движок считал упавшим живой WebContent).
static HashMap<u64, pid_t> s_pid_by_bind_token;
static HashMap<u64, ByteString> s_name_by_bind_token;
static HashMap<ByteString, u64> s_active_bind_token_by_service_name;
static u64 s_next_bind_token { 1 };
static u64 s_last_launched_bind_token { 0 };

void notify_helper_service_exited(ByteString const& service_name, u64 bind_token);
void rebind_helper_service(ByteString const& service_name);
Optional<ByteString> helper_service_name_for_pid(pid_t synthetic_pid);

// 0.2.7: слоты WebContent-процессов (WebContent + WebContent1..7). Занятые слоты не переиспользуем,
// иначе новый хелпер привязался бы к уже живому процессу (in-process second connection).
static Vector<ByteString> s_busy_web_content_slots;

static ByteString alloc_web_content_slot()
{
    static constexpr char const* names[] = {
        "WebContent", "WebContent1", "WebContent2", "WebContent3",
        "WebContent4", "WebContent5", "WebContent6", "WebContent7",
        "WebContent8", "WebContent9", "WebContent10", "WebContent11",
        "WebContent12", "WebContent13", "WebContent14", "WebContent15",
    };
    for (auto name : names) {
        ByteString slot { name };
        if (!s_busy_web_content_slots.contains_slow(slot)) {
            s_busy_web_content_slots.append(slot);
            return slot;
        }
    }
    // All slots are busy: fail the launch instead of reusing a live service (which would create a
    // second in-process connection on a running WebContent). The caller turns this into a failed
    // process launch, and the slot is released when a slot owner exits.
    return ByteString {};
}

void notify_helper_service_exited(ByteString const& service_name, u64 bind_token)
{
    auto bound_name = s_name_by_bind_token.take(bind_token);
    ByteString name = service_name;
    if (bound_name.has_value())
        name = bound_name.release_value();

    // Слот освобождаем только для той привязки, которая ещё владеет этим именем.
    if (auto active_token = s_active_bind_token_by_service_name.get(name); active_token.has_value() && *active_token == bind_token) {
        s_active_bind_token_by_service_name.remove(name);
        s_busy_web_content_slots.remove_all_matching([&](auto const& slot) { return slot == name; });
    }

    auto pid = s_pid_by_bind_token.take(bind_token);
    if (!pid.has_value())
        return;
    warnln("ANDROID helper exited: {} pid={}", name, *pid);
    WebView::Application::the().process_manager().report_process_exit(*pid, 0);
}

// 187: синтетический pid процесса движка -> имя Android-сервиса ("WebContent1" и т.п.) для
// экрана «Песочница на виду». Пока процесс жив, обе записи (s_pid_by_bind_token, s_name_by_bind_token) есть.
Optional<ByteString> helper_service_name_for_pid(pid_t synthetic_pid)
{
    for (auto const& entry : s_pid_by_bind_token) {
        if (entry.value != synthetic_pid)
            continue;
        if (auto name = s_name_by_bind_token.get(entry.key); name.has_value())
            return *name;
    }
    return {};
}

// 232: The old resume-rebind called launch_helper_service() directly and discarded the returned
// Transport. That started a fresh Android service with no engine client attached: after a transient
// WebContent slot had exited and released its name, a later resume re-created it as an orphan
// (~200 MB RSS) that no IPC peer owned. Only Process::spawn() may create a helper, because it keeps
// the transport and registers the synthetic PID with ProcessManager.
//
// A Binder connection loss does not imply the socketpair is gone; if the transport really failed,
// the engine reports the process exit and recovers through the normal, attached launch path. Never
// spawn an unattached replacement here. The entry point stays as a cheap diagnostic for older UI callers.
void rebind_helper_service(ByteString const& service_name)
{
    if (auto active_token = s_active_bind_token_by_service_name.get(service_name); active_token.has_value()) {
        warnln("ANDROID rebind: {} still owned by engine (bind_token={}); keeping the existing helper", service_name, *active_token);
        return;
    }
    warnln("ANDROID rebind: {} is no longer owned by engine; not spawning an unattached helper", service_name);
}

static char const* service_name_for_process_type(WebView::ProcessType type)
{
    switch (type) {
    case WebView::ProcessType::WebContent: {
        // 0.2.7: свободный слот из пула WebContent/WebContent1..15 (отдельные OS-процессы для per-origin swap
        // и фоновых страниц расширений; у расширения при загрузке может быть короткий транзиентный процесс).
        static thread_local ByteString s_last_allocated_web_content_slot;
        s_last_allocated_web_content_slot = alloc_web_content_slot();
        if (s_last_allocated_web_content_slot.is_empty())
            return nullptr;
        return s_last_allocated_web_content_slot.characters();
    }
    case WebView::ProcessType::RequestServer:
        return "RequestServer";
    case WebView::ProcessType::ImageDecoder:
        return "ImageDecoder";
    case WebView::ProcessType::Compositor:
        return "Compositor";
    case WebView::ProcessType::MediaServer:
        return "MediaServer";
    case WebView::ProcessType::AudioServer:
        return "AudioServer";
    case WebView::ProcessType::CameraServer:
        return "CameraServer";
    default:
        return nullptr;
    }
}

static ErrorOr<NonnullOwnPtr<IPC::Transport>> launch_helper_service(WebView::ProcessType type)
{
    if (!s_activity || !s_launcher_class || !s_bind_method)
        return Error::from_string_literal("Android: лончер сервисов не инициализирован");

    auto const* service_name = service_name_for_process_type(type);
    if (!service_name)
        return Error::from_string_literal("Android: нет свободного слота WebContent или сервис не поддерживается");

    auto socket_fds_holder = TRY(Core::System::socketpair(AF_LOCAL, SOCK_STREAM, 0));
    int socket_fds[2] = { socket_fds_holder[0].release(), socket_fds_holder[1].release() };

    {
        JavaVM* vm = global_vm;
        if (!vm)
            return Error::from_string_literal("Android: нет JavaVM");
        JNIEnv* env = nullptr;
        if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK)
            return Error::from_string_literal("Android: не удалось получить JNIEnv");

        // Токен привязки едет в Java вместе с сокетом и возвращается в onDisconnect: так выход
        // старого экземпляра синглтон-сервиса не путается с pid нового, даже если UI-поток
        // обработал onServiceDisconnected уже после следующего bind.
        auto bind_token = s_next_bind_token++;
        s_name_by_bind_token.set(bind_token, ByteString { service_name });
        s_active_bind_token_by_service_name.set(ByteString { service_name }, bind_token);
        s_last_launched_bind_token = bind_token;

        auto j_service_name = env->NewStringUTF(service_name);
        // Java забирает свою КОПИЮ fd через ParcelFileDescriptor.adoptFd, наш экземпляр
        // закрываем сами — иначе fdsan ругается на двойное владение.
        int java_fd = dup(socket_fds[1]);
        if (java_fd < 0) {
            env->DeleteLocalRef(j_service_name);
            MUST(Core::System::close(socket_fds[0]));
            MUST(Core::System::close(socket_fds[1]));
            return Error::from_errno(errno);
        }
        env->CallStaticVoidMethod(s_launcher_class, s_bind_method, s_activity, j_service_name, java_fd, s_resource_dir, static_cast<jlong>(bind_token));
        env->DeleteLocalRef(j_service_name);
        // Java владеет копией fd (dup) и закроет её сама после adoptFd; наш оригинал socket_fds[1]
        // больше не нужен — закрываем, иначе течёт по fd на каждый запуск сервиса.
        MUST(Core::System::close(socket_fds[1]));

        if (env->ExceptionCheck()) {
            env->ExceptionDescribe();
            env->ExceptionClear();
            MUST(Core::System::close(socket_fds[0]));
            MUST(Core::System::close(socket_fds[1]));
            return Error::from_string_literal("Android: Java не смогла привязать сервис");
        }
    }

    // ВАЖНО: второй конец сокета НЕ закрываем — его забирает Java-сторона через
    // ParcelFileDescriptor.adoptFd() уже после onServiceConnected, то есть асинхронно.
    auto socket = TRY(Core::LocalSocket::adopt_fd(socket_fds[0]));
    TRY(socket->set_blocking(true));
    // Android: Transport больше не имеет публичного конструктора от сокета — from_socket.
    return TRY(IPC::Transport::from_socket(move(socket)));
}

void install_android_helper_launcher(JNIEnv* env, jobject activity, jstring resource_dir)
{
    s_activity = env->NewGlobalRef(activity);
    s_resource_dir = reinterpret_cast<jstring>(env->NewGlobalRef(resource_dir));

    auto local_class = env->FindClass("tech/tenlux/ladybird/HelperServiceLauncher");
    if (!local_class) {
        warnln("Android: не найден HelperServiceLauncher");
        return;
    }
    s_launcher_class = reinterpret_cast<jclass>(env->NewGlobalRef(local_class));
    env->DeleteLocalRef(local_class);

    s_bind_method = env->GetStaticMethodID(s_launcher_class, "bind", "(Landroid/content/Context;Ljava/lang/String;ILjava/lang/String;J)V");
    if (!s_bind_method) {
        warnln("Android: не найден HelperServiceLauncher.bind");
        return;
    }

    WebView::Process::set_in_process_helper_launcher([](WebView::ProcessType type) {
        return launch_helper_service(type);
    });
    // 0.2.7: Process.cpp отдаёт синтетический pid сразу после запуска — привязываем его к токену
    // последнего запуска (а не к имени: у синглтон-сервисов имя переиспользуется новым bind).
    WebView::Process::set_android_helper_pid_observer([](pid_t pid) {
        auto bind_token = s_last_launched_bind_token;
        s_last_launched_bind_token = 0;
        if (bind_token != 0)
            s_pid_by_bind_token.set(bind_token, pid);
    });
}

}
