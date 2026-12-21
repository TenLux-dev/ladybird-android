/*
 * Copyright (c) 2018-2020, Andreas Kling <andreas@ladybird.org>
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 * Copyright (c) 2023, Lucas Chollet <lucas.chollet@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include "LadybirdServiceBase.h"
#include "AndroidHelperSandbox.h"
#include <AK/Atomic.h>
#include <AK/NeverDestroyed.h>
#include <ImageDecoder/ConnectionFromClient.h>
#include <LibCore/EventLoop.h>
#include <LibCore/System.h>
#include <LibIPC/SingleServer.h>

namespace {

// Слабая ссылка на цикл событий первого соединения: остальные соединения принимаем на нём же.
static NeverDestroyed<RefPtr<Core::WeakEventLoopReference>> s_loop_weak;

// Живые соединения: если не держать ссылку, соединение умрёт сразу после настройки.
static Vector<RefPtr<ImageDecoder::ConnectionFromClient>>& live_connections()
{
    static auto* connections = new Vector<RefPtr<ImageDecoder::ConnectionFromClient>>();
    return *connections;
}

static void setup_connection(int ipc_socket)
{
    auto socket = MUST(Core::LocalSocket::adopt_fd(ipc_socket));
    auto transport = MUST(IPC::Transport::from_socket(move(socket)));
    auto client = IPC::new_client_connection<ImageDecoder::ConnectionFromClient>(move(transport));

    auto& live = live_connections();
    live.remove_all_matching([](auto& client) { return !client->is_open(); });
    live.append(client);
}

}

ErrorOr<int> service_main(int ipc_socket)
{
    // Второй и последующие сокеты (новый клиент из UI) приходят на потоке пула, где уже
    // может быть зарегистрирован другой цикл событий — заводить там EventLoop нельзя.
    static Atomic<bool> s_initialized { false };
    if (s_initialized.exchange(true)) {
        auto loop_ref = *s_loop_weak;
        if (!loop_ref) {
            MUST(Core::System::close(ipc_socket));
            return 0;
        }
        if (auto strong_loop = loop_ref->take())
            strong_loop->deferred_invoke([fd = ipc_socket] { setup_connection(fd); });
        return 0;
    }

    auto& event_loop = Core::EventLoop::initialize_for_current_thread();
    // Android: W^X + запрет опасных системных вызовов для процесса ImageDecoder (полной песочницы в APK нет).
    // Ставим один раз, после early-return для повторных соединений: фильтр действует на процесс целиком.
    install_android_helper_wx_filter("ImageDecoder"sv, "sandbox-imagedecoder-wx-off.flag"sv);

    *s_loop_weak = Core::EventLoop::current_weak();
    setup_connection(ipc_socket);

    return event_loop.exec();
}
