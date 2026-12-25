/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Android: file broker песочницы на Android не запускается (нет отдельного процесса-брокера).
// Ничего не удалено — заглушка для отсутствующего в сборке FileBroker.cpp. // Android:

#include <LibSandbox/FileBroker.h>
#include <LibSandbox/ConnectBroker.h>

namespace Sandbox {

ErrorOr<void> start_file_broker(ReadonlySpan<PathRule>)
{
    return {};
}

// Android: брокер не запускается — fd принять некому. Ничего не удалено. // Android:
void set_connect_broker_fd(int)
{
}

}
