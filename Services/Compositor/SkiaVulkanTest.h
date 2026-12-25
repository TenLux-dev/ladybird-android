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

// Этап 2 прототипа GPU-пути: рисование Skia в AHardwareBuffer через собственный VkDevice.
// Возвращает true, если пиксель на месте; флаг-файл проверяется внутри.
bool run_skia_vulkan_test();

// Этап 3: Skia-бэкенд на нашем Vulkan-устройстве для настоящего композитора.
// nullptr — если флаг-файла нет или устройство не поднялось. VkDevice принадлежит Skia.
RefPtr<Gfx::SkiaBackendContext> create_backend_context();

}
