/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Android: 0.3 seccomp-шаг. File broker на Android не запускается (см. SandboxAndroidStubs.cpp),
// поэтому Seccomp.cpp нужны заглушки его символов; SIGSYS-обработчик логирует нарушение и выходит.

#include <AK/Format.h>
#include <LibCore/CrashHandler.h>
#include <LibSandbox/FileBroker.h>
#include <signal.h>
#include <unistd.h>

namespace Sandbox {

bool file_broker_is_active()
{
    return false;
}

namespace Detail {

int file_broker_socket()
{
    return -1;
}

}

}

namespace Core {

[[noreturn]] void CrashHandler::handle_sandbox_violation(siginfo_t*, void*, char const* description)
{
    warnln("SANDBOX VIOLATION: {}", description);
    _exit(159);
}

}
