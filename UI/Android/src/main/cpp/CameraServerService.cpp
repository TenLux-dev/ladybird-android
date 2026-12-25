/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include "LadybirdServiceBase.h"
#include "AndroidHelperSandbox.h"
#include <CameraServer/CameraBackend.h>
#include <CameraServer/ControlConnection.h>
#include <CameraServer/FrameConversion.h>
#include <CameraServer/Tabs.h>
#include <LibCore/EventLoop.h>
#include <LibCore/System.h>
#include <LibIPC/SingleServer.h>

// Android-сервис CameraServer: управляющее соединение держит UI, клиентов через
// ConnectNewClient получает UI (как AudioServer). Бэкенд - синтетический (тестовый
// паттерн I420): железо не открываем, но список устройств непустой и поток кадров
// есть, поэтому getUserMedia(video) резолвится, а не падает с No cameras available.
// watch_devices() сам стартует при первом подключении клиента (Tabs::connect_client),
// здесь его звать нельзя (приватный).

ErrorOr<int> service_main(int ipc_socket)
{
    // Android: W^X + запрет опасных системных вызовов для процесса CameraServer (полной песочницы в APK нет).
    // Ставим до prepare_frame_conversion(): libyuv и камера работают штатно, W+X им не нужен.
    install_android_helper_wx_filter("CameraServer"sv, "sandbox-cameraserver-wx-off.flag"sv);

    auto& event_loop = Core::EventLoop::initialize_for_current_thread();

    // libyuv и прочее для конвертации кадров грузим до того, как придут клиенты.
    CameraServer::prepare_frame_conversion();

    // Платформенный бэкенд: на Android это реальный Camera2 NDK (AndroidCameraBackend), на остальных - как в CMake.
    CameraServer::Tabs::the().set_backend(CameraServer::create_platform_camera_backend());

    auto socket = TRY(Core::LocalSocket::adopt_fd(ipc_socket));
    auto transport = TRY(IPC::Transport::from_socket(move(socket)));
    auto client = IPC::new_client_connection<CameraServer::ControlConnection>(move(transport));
    CameraServer::Tabs::the().set_control_connection(*client);

    return event_loop.exec();
}
