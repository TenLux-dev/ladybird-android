/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Android: песочница процесса внутри APK не применяется — no-op (см. журнал loop3). Ничего не удалено. // Android:

#include <ImageDecoder/Sandbox.h>

namespace ImageDecoder {

ErrorOr<void> apply_sandbox(StringView)
{
    return {};
}

}
