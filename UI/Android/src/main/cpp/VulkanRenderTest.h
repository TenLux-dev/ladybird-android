/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/StringView.h>

namespace AndroidVulkan {

// Этап 1 прототипа GPU-пути: рисуем известный цвет в AHardwareBuffer через Vulkan,
// затем читаем его на CPU и проверяем, что пиксель совпал с ожидаемым.
// Возвращает true, если конвейер AHardwareBuffer → Vulkan → readback работает.
bool run_hardware_buffer_render_test(StringView user_dir);

}
