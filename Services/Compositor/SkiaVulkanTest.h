/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <Compositor/SkiaBackendContext.h>
#include <AK/RefPtr.h>
#include <AK/NonnullOwnPtr.h>

namespace AndroidVulkan {

// Production GPU-бэкенд композитора: Skia Ganesh на нашем Vulkan-устройстве.
// nullptr — если GPU-путь отключён аварийным флагом или устройство не поднялось. VkDevice принадлежит Skia.
RefPtr<Gfx::SkiaBackendContext> create_backend_context();

}
