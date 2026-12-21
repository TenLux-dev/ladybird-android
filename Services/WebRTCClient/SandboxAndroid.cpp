/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <WebRTCClient/Sandbox.h>

// Android: песочница процессов недоступна внутри APK-процесса — no-op (// Android:).
namespace WebRTCClient {

ErrorOr<void> apply_sandbox(StringView, NetworkAccess)
{
    return {};
}

}
