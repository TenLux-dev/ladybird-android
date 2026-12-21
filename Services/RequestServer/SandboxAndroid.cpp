/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <RequestServer/Sandbox.h>

// Android: песочница процессов (seccomp на Linux / sandbox_init на macOS) недоступна внутри APK-процесса.
namespace RequestServer {

ErrorOr<void> apply_sandbox(StringView, Vector<ByteString> const&, Vector<ByteString> const&, Optional<StringView>)
{
    return {};
}

}
