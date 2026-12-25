/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Android-сервис MediaServer: JNI-обвязка минимальна — сервис и декодеры живут в Rust-крейте
// mediaserver_service (Services/MediaServer/Rust). Первый service_main создаёт Core::EventLoop и
// передаёт управляющий сокет android_media_server_initialize(fd); Rust регистрирует декодеры
// ([MediaCodec, FFmpeg] по умолчанию или [FFmpeg, MediaCodec] при ffmpeg-first.flag) и обслуживает
// контроллер с grace-политикой 15 с. Повторный bind в тот же процесс приходит новым сокетом и
// привязывает ещё один контроллер к уже работающему циклу через android_media_server_attach_controller(fd).

#include "LadybirdServiceBase.h"
#include "AndroidHelperSandbox.h"
#include <AK/Atomic.h>
#include <AK/Format.h>
#include <AK/Mutex.h>
#include <LibCore/EventLoop.h>
#include <LibMediaCodecs/FFmpeg/BundledFFmpeg.h>

// Экспорты Rust-крейта mediaserver_service (Services/MediaServer/Rust/src/entry.rs, cfg(target_os = "android")).
// Оба забирают владение fd при любом исходе: при ошибке Rust закрывает дескриптор сам.
extern "C" int android_media_server_initialize(int fd);
extern "C" int android_media_server_attach_controller(int fd);

ErrorOr<int> service_main(int ipc_socket)
{
    static Atomic<bool> s_initialized { false };
    // Kotlin запускает каждый service_main в отдельном потоке пула. Второй bind не должен обгонять
    // завершение первой инициализации: ждём под mutex, пока Rust-цикл не опубликует EventLoopHandle.
    static Mutex s_init_mutex;

    if (!s_initialized.load()) {
        Core::EventLoop* event_loop = nullptr;
        {
            MutexLocker locker(s_init_mutex);
            if (!s_initialized.load()) {
                // Android: W^X + запрет опасных системных вызовов для процесса MediaServer (полной песочницы в APK нет).
                install_android_helper_wx_filter("MediaServer"sv, "sandbox-mediaserver-wx-off.flag"sv);

                // Android: FFmpeg собран и слинкован статически; init-вызов из main.cpp сервиса сюда не попадает —
                // без него FFmpegFunctions::bundled() падает с VERIFY (SIGTRAP). Rust-регистрации декодеров
                // вызываются ниже, уже после загрузки FFmpeg.
                TRY(Media::FFmpeg::load_bundled_ffmpeg());

                event_loop = &Core::EventLoop::initialize_for_current_thread();
                // Rust: install_media_server_decoders(), ConnectionFromController с LifecyclePolicy::Grace(15s),
                // фабрики AudioServer/VideoDecoderServer. Возвращает 0 после публикации loop handle.
                if (android_media_server_initialize(ipc_socket) != 0) {
                    warnln("MediaServer: не удалось инициализировать Rust-сервис");
                    return Error::from_string_literal("MediaServer: initialization failed");
                }
                s_initialized.store(true);
            }
        }
        if (event_loop)
            return event_loop->exec();
    }

    // Повторный bind (swap/новая вкладка): новый сокет на уже существующий цикл. fd закрыт Rust'ом при ошибке.
    if (android_media_server_attach_controller(ipc_socket) != 0) {
        warnln("MediaServer: не удалось подключить нового контроллера");
        return 0;
    }
    return 0;
}
