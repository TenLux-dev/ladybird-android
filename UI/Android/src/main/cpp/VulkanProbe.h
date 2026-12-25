/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

namespace AndroidVulkanProbe {

// Разовый опрос Vulkan-возможностей устройства. Нужен, чтобы понять, что мы можем
// использовать для GPU-пути (Skia Vulkan + AHardwareBuffer) и что придётся проверять.
void run_once();

}
