/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <Compositor/Sandbox.h>
#include <LibSandbox/Seccomp.h>

// Android: полноценная песочница (Landlock/file broker + seccomp-allowlist, как в SandboxLinux.cpp) для
// in-APK helper пока недоступна. Вместо неё ставим W^X-only seccomp-фильтр: рисующий процесс не может
// создать отображение, одновременно записываемое и исполняемое; остальные системные вызовы разрешены.
namespace Compositor {

ErrorOr<void> restrict_filesystem(StringView)
{
    return {};
}

ErrorOr<void> apply_sandbox(StringView, StringView, StringView)
{
    return Sandbox::install_wx_filter();
}

}
