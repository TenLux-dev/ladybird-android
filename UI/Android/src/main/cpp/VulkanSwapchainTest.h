/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Проверка выполнимости zero-copy презентации: Vulkan-swapchain на настоящем Surface
// (SurfaceView) внутри приложения. Если Mali отдаёт surface/swapchain и кадры презентуются,
// значит фаза 1 может идти через VkSurfaceKHR без readback и без копирования в UI.

#pragma once

struct ANativeWindow;

namespace AndroidVulkan {

// Возвращает true, если swapchain создан и N кадров отданы в Surface.
bool run_swapchain_test(ANativeWindow* window);

}
