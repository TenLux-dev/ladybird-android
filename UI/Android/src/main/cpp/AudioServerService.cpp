/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <AK/Atomic.h>
#include <AK/Mutex.h>
#include <AK/NeverDestroyed.h>
#include <AK/RefPtr.h>
#include "LadybirdServiceBase.h"
#include "AndroidHelperSandbox.h"
#include <AudioServer/ControlConnection.h>
#include <AudioServer/PlatformAudio.h>

#include <AudioServer/Tabs.h>
#include <LibAudio/AudioDevices.h>
#include <LibCore/EventLoop.h>
#include <LibCore/System.h>
#include <LibIPC/SingleServer.h>

// Android-сервис AudioServer: управляющее соединение держит UI, клиентов через ConnectNewClient
// получают UI и MediaServer. Устройство открывает AAudio-бэкенд (PlaybackStreamAAudio).

namespace {

// Android keeps the AudioServerService instance alive while its process lives, and every bind arrives as a
// new socket on a new thread. Serve all control connections on the event loop of the first one.
static NeverDestroyed<RefPtr<Core::WeakEventLoopReference>> s_loop_weak;

static ErrorOr<void> setup_control_connection(int ipc_socket)
{
    auto socket = TRY(Core::LocalSocket::adopt_fd(ipc_socket));
    auto transport = TRY(IPC::Transport::from_socket(move(socket)));
    auto client = IPC::new_client_connection<AudioServer::ControlConnection>(move(transport));
    AudioServer::Tabs::the().set_control_connection(*client);
    return {};
}

// A new bind can arrive while the first service_main is still setting up its loop. Queue the socket on that
// loop once it exists; close it only when the loop is no longer there to serve the connection.
static ErrorOr<void> attach_control_connection(int ipc_socket)
{
    auto loop_ref = *s_loop_weak;
    if (!loop_ref)
        return Core::System::close(ipc_socket);
    if (auto strong_loop = loop_ref->take()) {
        strong_loop->deferred_invoke([fd = ipc_socket] {
            if (auto result = setup_control_connection(fd); result.is_error())
                warnln("AudioServer: failed to set up a new control connection: {}", result.error());
        });
        return {};
    }
    return Core::System::close(ipc_socket);
}

}

ErrorOr<int> service_main(int ipc_socket)
{
    static Atomic<bool> s_initialized { false };
    static Mutex s_init_mutex;

    if (s_initialized.load()) {
        TRY(attach_control_connection(ipc_socket));
        return 0;
    }

    Core::EventLoop* event_loop = nullptr;
    {
        MutexLocker locker(s_init_mutex);
        if (s_initialized.load()) {
            TRY(attach_control_connection(ipc_socket));
            return 0;
        }

        // Android: W^X + запрет опасных системных вызовов для процесса AudioServer (полной песочницы в APK нет).
        install_android_helper_wx_filter("AudioServer"sv, "sandbox-audioserver-wx-off.flag"sv);

        event_loop = &Core::EventLoop::initialize_for_current_thread();
        // Publish the loop before marking initialization complete. Another bind waits on s_init_mutex, then
        // hands its socket to this loop instead of creating a second EventLoop in its own thread.
        *s_loop_weak = Core::EventLoop::current_weak();
        s_initialized.store(true);
    }

    // Android keeps the AudioServerService instance alive while its process lives: a second service_main in
    // the same process (the new WebContent's bind on a cross-origin swap or a new tab) only attaches its
    // control connection above and does not install the filter, restart device watching or replace Tabs.

    // Перечень аудиоустройств: движку (enumerateDevices/getUserMedia) нужен список,
    // иначе getUserMedia висит вечно. Как и в апстриме, наблюдение стартует на живом цикле.
    event_loop->deferred_invoke([] {
        Audio::watch_platform_audio_devices([](ErrorOr<Audio::AudioDeviceEnumeration> devices) {
            Audio::AudioDevices::the().report_device_list(move(devices));
        });
    });

    TRY(setup_control_connection(ipc_socket));

    return event_loop->exec();
}
