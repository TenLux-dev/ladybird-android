/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Production GPU-бэкенд композитора: Skia Ganesh поверх собственного VkDevice (Vulkan +
// AHardwareBuffer, без VkSurface). Экспериментальные прототипы (этапы 1–2, флаг-файл
// skia-vulkan-test.flag) удалены из clean-снимка Limes; остался только create_backend_context().
// Имя файла — историческое.

#include "AndroidHardwareBufferSurface.h"
#include "SkiaVulkanTest.h"

#include <AK/ByteString.h>
#include <AK/Format.h>
#include <AK/Time.h>
#include <LibFileSystem/FileSystem.h>
#include <Compositor/SkiaBackendContext.h>
#include <LibGfx/VulkanContext.h>

#define VK_USE_PLATFORM_ANDROID_KHR 1
#include <android/hardware_buffer.h>
#include <dlfcn.h>
#include <vulkan/vulkan.h>

#include <gpu/ganesh/GrDirectContext.h>
#include <gpu/ganesh/SkSurfaceGanesh.h>
#include <core/SkCanvas.h>
#include <core/SkColorSpace.h>
#include <core/SkPaint.h>
#include <gpu/ganesh/GrBackendSurface.h>
#include <gpu/ganesh/vk/GrVkBackendSurface.h>
#include <gpu/ganesh/vk/GrVkTypes.h>

namespace AndroidVulkan {

RefPtr<Gfx::SkiaBackendContext> create_backend_context()
{
    // GPU-композитор включён по умолчанию: растеризация Skia на GPU и zero-copy презентация
    // (раньше падало на ресайзе — вылечено отложенным разрушением backing store).
    // Аварийные выключатели: gpu-compositor-off.flag (принудительный CPU) и отсутствие
    // Vulkan-устройства — тогда автоматически CPU.
    auto const files_dir = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files"sv;
    // Явный включатель сильнее аварийного выключателя: нужен для тестов порта GPU-презентации,
    // когда на устройстве уже лежит gpu-compositor-off.flag.
    // Драйвер уже терял GPU-контекст — повторно не включаем, иначе цикл ANR.
    if (FileSystem::exists(ByteString::formatted("{}/gpu-compositor-failed.flag", files_dir))) {
        warnln("GPU-COMPOSITOR: GPU-путь отключён после потери контекста (удалите gpu-compositor-failed.flag для повтора)");
        return nullptr;
    }
    auto const on_flag = FileSystem::exists(ByteString::formatted("{}/gpu-compositor-on.flag", files_dir));
    if (!on_flag && FileSystem::exists(ByteString::formatted("{}/gpu-compositor-off.flag", files_dir))) {
        warnln("GPU-COMPOSITOR: стоит аварийный флаг, работаем на CPU");
        return nullptr;
    }
    // 0.2.0: GPU-путь (Vulkan-swapchain + Skia Ganesh, zero-copy презентация) стабилен после
    // фикса destroy-while-in-use и включён ПО УМОЛЧАНИЮ. Аварийные выключатели:
    // gpu-compositor-off.flag (принудительный CPU) и gpu-compositor-failed.flag (драйвер
    // уже терял контекст — проверка выше). GPU недоступен/не поднялся — автоматический CPU.
    dbgln("GPU-COMPOSITOR: GPU включён по умолчанию (отключить: gpu-compositor-off.flag)");

    // Одно общее Vulkan-устройство на весь процесс: на нём же живут AHB-поверхности
    // (Skia не может обернуть изображение, импортированное на другом VkDevice).
    auto* device = shared_device();
    if (!device) {
        warnln("GPU-COMPOSITOR: Vulkan-устройство не поднялось, остаёмся на CPU");
        return nullptr;
    }
    auto backend = device->create_skia_backend();
    if (!backend) {
        warnln("GPU-COMPOSITOR: Skia не создала контекст, остаёмся на CPU");
        return nullptr;
    }
    warnln("GPU-COMPOSITOR: Skia Vulkan-контекст готов, композитор пойдёт через GPU");
    return backend;
}

}
