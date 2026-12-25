/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Этап 2 прототипа Vulkan-пути: Skia Ganesh поверх нашего собственного VkDevice.
// Цель — проверить, что Skia (тот же движок, которым Ladybird растеризует страницы)
// умеет рисовать прямо в импортированный AHardwareBuffer на Mali, без VkSurface.
// Запускается только при наличии флаг-файла в каталоге приложения.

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

namespace {

constexpr uint32_t WIDTH = 1080;
constexpr uint32_t HEIGHT = 2285;
constexpr uint8_t EXPECTED_RED = 200;
constexpr uint8_t EXPECTED_GREEN = 100;
constexpr uint8_t EXPECTED_BLUE = 50;

template<typename Function>
Function load_instance(VkInstance instance, PFN_vkGetInstanceProcAddr get_proc, char const* name)
{
    return get_proc ? reinterpret_cast<Function>(get_proc(instance, name)) : nullptr;
}

template<typename Function>
Function load_device(VkDevice device, PFN_vkGetDeviceProcAddr get_proc, char const* name)
{
    return get_proc ? reinterpret_cast<Function>(get_proc(device, name)) : nullptr;
}

bool extension_present(PFN_vkEnumerateDeviceExtensionProperties enumerate, VkPhysicalDevice device, char const* wanted)
{
    uint32_t count = 0;
    if (!enumerate || enumerate(device, nullptr, &count, nullptr) != VK_SUCCESS || count == 0)
        return false;
    auto* properties = static_cast<VkExtensionProperties*>(__builtin_alloca(sizeof(VkExtensionProperties) * count));
    if (enumerate(device, nullptr, &count, properties) != VK_SUCCESS)
        return false;
    for (uint32_t index = 0; index < count; ++index) {
        if (__builtin_strcmp(properties[index].extensionName, wanted) == 0)
            return true;
    }
    return false;
}

struct VulkanState {
    VkInstance instance { VK_NULL_HANDLE };
    VkPhysicalDevice physical_device { VK_NULL_HANDLE };
    VkDevice device { VK_NULL_HANDLE };
    VkQueue queue { VK_NULL_HANDLE };
    uint32_t graphics_family { 0 };
    Vector<char const*> enabled_extensions;
    PFN_vkDestroyInstance destroy_instance { nullptr };
    PFN_vkDestroyDevice destroy_device { nullptr };
    PFN_vkGetDeviceProcAddr get_device_proc { nullptr };
};

bool create_vulkan_state(VulkanState& state, void* library)
{
    auto get_instance_proc = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(library, "vkGetInstanceProcAddr"));
    if (!get_instance_proc) {
        warnln("SKIA-VULKAN: нет vkGetInstanceProcAddr");
        return false;
    }

    VkApplicationInfo application_info {};
    application_info.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    application_info.pApplicationName = "Ladybird";
    application_info.apiVersion = VK_API_VERSION_1_1;

    VkInstanceCreateInfo instance_info {};
    instance_info.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    instance_info.pApplicationInfo = &application_info;

    auto create_instance = load_instance<PFN_vkCreateInstance>(nullptr, get_instance_proc, "vkCreateInstance");
    if (!create_instance || create_instance(&instance_info, nullptr, &state.instance) != VK_SUCCESS) {
        warnln("SKIA-VULKAN: vkCreateInstance не удался");
        return false;
    }

    state.destroy_instance = load_instance<PFN_vkDestroyInstance>(state.instance, get_instance_proc, "vkDestroyInstance");
    state.get_device_proc = load_instance<PFN_vkGetDeviceProcAddr>(state.instance, get_instance_proc, "vkGetDeviceProcAddr");

    auto enumerate_devices = load_instance<PFN_vkEnumeratePhysicalDevices>(state.instance, get_instance_proc, "vkEnumeratePhysicalDevices");
    auto get_queue_families = load_instance<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(state.instance, get_instance_proc, "vkGetPhysicalDeviceQueueFamilyProperties");
    auto enumerate_extensions = load_instance<PFN_vkEnumerateDeviceExtensionProperties>(state.instance, get_instance_proc, "vkEnumerateDeviceExtensionProperties");
    auto create_device = load_instance<PFN_vkCreateDevice>(state.instance, get_instance_proc, "vkCreateDevice");
    if (!enumerate_devices || !get_queue_families || !create_device) {
        warnln("SKIA-VULKAN: не хватает функций экземпляра");
        return false;
    }

    uint32_t device_count = 0;
    if (enumerate_devices(state.instance, &device_count, nullptr) != VK_SUCCESS || device_count == 0) {
        warnln("SKIA-VULKAN: Vulkan-устройств нет");
        return false;
    }
    auto* devices = static_cast<VkPhysicalDevice*>(__builtin_alloca(sizeof(VkPhysicalDevice) * device_count));
    enumerate_devices(state.instance, &device_count, devices);
    state.physical_device = devices[0];

    uint32_t family_count = 0;
    get_queue_families(state.physical_device, &family_count, nullptr);
    auto* families = static_cast<VkQueueFamilyProperties*>(__builtin_alloca(sizeof(VkQueueFamilyProperties) * (family_count ? family_count : 1)));
    get_queue_families(state.physical_device, &family_count, families);
    state.graphics_family = UINT32_MAX;
    for (uint32_t index = 0; index < family_count; ++index) {
        if (families[index].queueFlags & VK_QUEUE_GRAPHICS_BIT) {
            state.graphics_family = index;
            break;
        }
    }
    if (state.graphics_family == UINT32_MAX) {
        warnln("SKIA-VULKAN: графической очереди нет");
        return false;
    }

    struct RequiredExtension {
        char const* name;
        bool required;
    };
    RequiredExtension wanted_extensions[] = {
        { "VK_KHR_external_memory", true },
        { "VK_ANDROID_external_memory_android_hardware_buffer", true },
        { "VK_KHR_dedicated_allocation", true },
        { "VK_KHR_get_memory_requirements2", true },
        { "VK_KHR_bind_memory2", true },
        { "VK_KHR_sampler_ycbcr_conversion", false },
        { "VK_KHR_maintenance1", false },
        { "VK_KHR_image_format_list", false },
        { "VK_EXT_queue_family_foreign", false },
    };
    for (auto const& extension : wanted_extensions) {
        if (!extension_present(enumerate_extensions, state.physical_device, extension.name)) {
            if (extension.required) {
                warnln("SKIA-VULKAN: нет обязательного расширения {}", extension.name);
                return false;
            }
            continue;
        }
        state.enabled_extensions.append(extension.name);
    }

    float priority = 1.0f;
    VkDeviceQueueCreateInfo queue_info {};
    queue_info.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
    queue_info.queueFamilyIndex = state.graphics_family;
    queue_info.queueCount = 1;
    queue_info.pQueuePriorities = &priority;

    VkPhysicalDeviceSamplerYcbcrConversionFeatures ycbcr_features {};
    ycbcr_features.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SAMPLER_YCBCR_CONVERSION_FEATURES;
    ycbcr_features.samplerYcbcrConversion = extension_present(enumerate_extensions, state.physical_device, "VK_KHR_sampler_ycbcr_conversion") ? VK_TRUE : VK_FALSE;

    VkDeviceCreateInfo device_info {};
    device_info.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
    device_info.pNext = ycbcr_features.samplerYcbcrConversion == VK_TRUE ? &ycbcr_features : nullptr;
    device_info.queueCreateInfoCount = 1;
    device_info.pQueueCreateInfos = &queue_info;
    device_info.enabledExtensionCount = static_cast<uint32_t>(state.enabled_extensions.size());
    device_info.ppEnabledExtensionNames = state.enabled_extensions.data();

    if (create_device(state.physical_device, &device_info, nullptr, &state.device) != VK_SUCCESS) {
        warnln("SKIA-VULKAN: vkCreateDevice не удался");
        return false;
    }
    state.destroy_device = load_device<PFN_vkDestroyDevice>(state.device, state.get_device_proc, "vkDestroyDevice");

    auto get_device_queue = load_device<PFN_vkGetDeviceQueue>(state.device, state.get_device_proc, "vkGetDeviceQueue");
    if (!get_device_queue)
        return false;
    get_device_queue(state.device, state.graphics_family, 0, &state.queue);
    return true;
}

}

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

bool run_skia_vulkan_test()
{
    // Смоук нового модуля AHB-поверхности (свой флаг-файл).
    run_hardware_buffer_surface_smoke_test();

    auto flag_path = ByteString::formatted("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/skia-vulkan-test.flag"sv);
    if (!FileSystem::exists(flag_path))
        return false;
    (void)FileSystem::remove(flag_path, FileSystem::RecursionMode::Disallowed);

    void* library = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
    if (!library)
        library = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!library) {
        warnln("SKIA-VULKAN: загрузчик Vulkan не найден");
        return false;
    }

    VulkanState state;
    bool success = false;
    AHardwareBuffer* buffer = nullptr;
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;

    do {
        if (!create_vulkan_state(state, library))
            break;

        auto& device = state.device;
        auto get_device_proc = state.get_device_proc;
        auto get_ahb_properties = load_device<PFN_vkGetAndroidHardwareBufferPropertiesANDROID>(device, get_device_proc, "vkGetAndroidHardwareBufferPropertiesANDROID");
        auto create_image = load_device<PFN_vkCreateImage>(device, get_device_proc, "vkCreateImage");
        auto get_image_memory_requirements = load_device<PFN_vkGetImageMemoryRequirements>(device, get_device_proc, "vkGetImageMemoryRequirements");
        auto allocate_memory = load_device<PFN_vkAllocateMemory>(device, get_device_proc, "vkAllocateMemory");
        auto bind_image_memory = load_device<PFN_vkBindImageMemory>(device, get_device_proc, "vkBindImageMemory");
        auto create_command_pool = load_device<PFN_vkCreateCommandPool>(device, get_device_proc, "vkCreateCommandPool");
        auto allocate_command_buffers = load_device<PFN_vkAllocateCommandBuffers>(device, get_device_proc, "vkAllocateCommandBuffers");
        auto begin_command_buffer = load_device<PFN_vkBeginCommandBuffer>(device, get_device_proc, "vkBeginCommandBuffer");
        auto end_command_buffer = load_device<PFN_vkEndCommandBuffer>(device, get_device_proc, "vkEndCommandBuffer");
        auto cmd_pipeline_barrier = load_device<PFN_vkCmdPipelineBarrier>(device, get_device_proc, "vkCmdPipelineBarrier");
        auto queue_submit = load_device<PFN_vkQueueSubmit>(device, get_device_proc, "vkQueueSubmit");
        auto queue_wait_idle = load_device<PFN_vkQueueWaitIdle>(device, get_device_proc, "vkQueueWaitIdle");
        if (!get_ahb_properties || !create_image || !allocate_memory || !bind_image_memory || !create_command_pool || !queue_submit || !queue_wait_idle) {
            warnln("SKIA-VULKAN: не удалось получить функции устройства");
            break;
        }

        AHardwareBuffer_Desc description {};
        description.width = WIDTH;
        description.height = HEIGHT;
        description.layers = 1;
        description.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
        description.usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT | AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN;
        if (AHardwareBuffer_allocate(&description, &buffer) != 0 || !buffer) {
            warnln("SKIA-VULKAN: AHardwareBuffer_allocate не удался");
            break;
        }

        VkExternalFormatANDROID external_format {};
        external_format.sType = VK_STRUCTURE_TYPE_EXTERNAL_FORMAT_ANDROID;
        VkExternalMemoryImageCreateInfo external_memory_info {};
        external_memory_info.sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO;
        external_memory_info.pNext = &external_format;
        external_memory_info.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;

        VkImageCreateInfo image_info {};
        image_info.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
        image_info.pNext = &external_memory_info;
        image_info.imageType = VK_IMAGE_TYPE_2D;
        image_info.format = VK_FORMAT_R8G8B8A8_UNORM;
        image_info.extent = { WIDTH, HEIGHT, 1 };
        image_info.mipLevels = 1;
        image_info.arrayLayers = 1;
        image_info.samples = VK_SAMPLE_COUNT_1_BIT;
        image_info.tiling = VK_IMAGE_TILING_OPTIMAL;
        // Skia требует, чтобы у изображения были биты TRANSFER_SRC/DST
        // ("everything must have transfer bits set"), иначе она не берёт внешнее изображение.
        image_info.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT
            | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        image_info.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        image_info.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        if (create_image(device, &image_info, nullptr, &image) != VK_SUCCESS) {
            warnln("SKIA-VULKAN: vkCreateImage не удался");
            break;
        }

        VkAndroidHardwareBufferPropertiesANDROID buffer_properties {};
        buffer_properties.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID;
        if (get_ahb_properties(device, buffer, &buffer_properties) != VK_SUCCESS) {
            warnln("SKIA-VULKAN: vkGetAndroidHardwareBufferPropertiesANDROID не удался");
            break;
        }

        VkMemoryRequirements requirements {};
        get_image_memory_requirements(device, image, &requirements);

        VkImportAndroidHardwareBufferInfoANDROID import_info {};
        import_info.sType = VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID;
        import_info.buffer = buffer;
        VkMemoryDedicatedAllocateInfo dedicated_info {};
        dedicated_info.sType = VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO;
        dedicated_info.pNext = &import_info;
        dedicated_info.image = image;

        VkMemoryAllocateInfo allocate_info {};
        allocate_info.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        allocate_info.pNext = &dedicated_info;
        allocate_info.allocationSize = buffer_properties.allocationSize;
        // Заголовки Vulkan в этой сборке называют поле memoryTypeIndex; по спецификации это маска.
        struct MemoryAllocateInfoCompat {
            VkStructureType sType;
            void const* pNext;
            VkDeviceSize allocationSize;
            uint32_t memoryTypeBits;
        };
        static_assert(sizeof(MemoryAllocateInfoCompat) == sizeof(VkMemoryAllocateInfo));
        reinterpret_cast<MemoryAllocateInfoCompat*>(&allocate_info)->memoryTypeBits = buffer_properties.memoryTypeBits;

        if (allocate_memory(device, &allocate_info, nullptr, &memory) != VK_SUCCESS) {
            warnln("SKIA-VULKAN: vkAllocateMemory не удался");
            break;
        }
        if (bind_image_memory(device, image, memory, 0) != VK_SUCCESS) {
            warnln("SKIA-VULKAN: vkBindImageMemory не удался");
            break;
        }

        // Переводим изображение в GENERAL и передаём владение графической очереди.
        auto command_pool_info = VkCommandPoolCreateInfo {};
        command_pool_info.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        command_pool_info.queueFamilyIndex = state.graphics_family;
        VkCommandPool command_pool = VK_NULL_HANDLE;
        if (create_command_pool(device, &command_pool_info, nullptr, &command_pool) != VK_SUCCESS) {
            warnln("SKIA-VULKAN: command pool не создался");
            break;
        }

        VkCommandBufferAllocateInfo command_buffer_info {};
        command_buffer_info.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        command_buffer_info.commandPool = command_pool;
        command_buffer_info.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        command_buffer_info.commandBufferCount = 1;
        VkCommandBuffer command_buffer = VK_NULL_HANDLE;
        allocate_command_buffers(device, &command_buffer_info, &command_buffer);

        VkCommandBufferBeginInfo begin_info {};
        begin_info.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
        begin_command_buffer(command_buffer, &begin_info);

        VkImageMemoryBarrier barrier {};
        barrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
        barrier.srcAccessMask = 0;
        barrier.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_SHADER_READ_BIT;
        barrier.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        barrier.newLayout = VK_IMAGE_LAYOUT_GENERAL;
        barrier.srcQueueFamilyIndex = VK_QUEUE_FAMILY_EXTERNAL;
        barrier.dstQueueFamilyIndex = state.graphics_family;
        barrier.image = image;
        barrier.subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
        cmd_pipeline_barrier(command_buffer, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, 0, nullptr, 0, nullptr, 1, &barrier);
        end_command_buffer(command_buffer);

        VkSubmitInfo submit_info {};
        submit_info.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
        submit_info.commandBufferCount = 1;
        submit_info.pCommandBuffers = &command_buffer;
        queue_submit(state.queue, 1, &submit_info, VK_NULL_HANDLE);
        queue_wait_idle(state.queue);

        // Теперь Skia: собственный Ganesh-контекст на нашем устройстве.
        Gfx::VulkanContext vulkan_context;
        vulkan_context.api_version = VK_API_VERSION_1_1;
        vulkan_context.instance = state.instance;
        vulkan_context.physical_device = state.physical_device;
        vulkan_context.logical_device = state.device;
        vulkan_context.graphics_queue = state.queue;
        vulkan_context.graphics_queue_family = state.graphics_family;
        vulkan_context.enabled_device_extensions = state.enabled_extensions.span();
        vulkan_context.can_sample_through_ycbcr_conversion = false;

        auto backend_context = Gfx::SkiaBackendContext::create_vulkan_context(vulkan_context);
        if (!backend_context) {
            warnln("SKIA-VULKAN: create_vulkan_context вернул null");
            break;
        }
        auto* context = backend_context->sk_context();
        if (!context) {
            warnln("SKIA-VULKAN: GrDirectContext пуст");
            break;
        }
        warnln("SKIA-VULKAN: Ganesh-контекст создан, рисуем в AHardwareBuffer");

        // Обёртка AHardwareBuffer в Skia: перебираем варианты, потому что Skia молча
        // возвращает null, если описание изображения ей не подходит.
        struct Variant {
            char const* name;
            VkImageLayout layout;
            bool with_alloc;
            bool as_texture;
        };
        Variant variants[] = {
            { "render-target, GENERAL, без alloc", VK_IMAGE_LAYOUT_GENERAL, false, false },
            { "render-target, GENERAL, с alloc", VK_IMAGE_LAYOUT_GENERAL, true, false },
            { "render-target, COLOR_ATTACHMENT_OPTIMAL, с alloc", VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, true, false },
            { "texture, GENERAL, с alloc", VK_IMAGE_LAYOUT_GENERAL, true, true },
        };

        sk_sp<SkSurface> surface;
        char const* used_variant = "нет";
        for (auto const& variant : variants) {
            GrVkImageInfo skia_image_info {};
            skia_image_info.fImage = image;
            skia_image_info.fImageTiling = VK_IMAGE_TILING_OPTIMAL;
            skia_image_info.fImageLayout = variant.layout;
            skia_image_info.fFormat = VK_FORMAT_R8G8B8A8_UNORM;
            skia_image_info.fImageUsageFlags = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT
                | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
            skia_image_info.fSampleCount = 1;
            skia_image_info.fLevelCount = 1;
            skia_image_info.fCurrentQueueFamily = state.graphics_family;
            skia_image_info.fSharingMode = VK_SHARING_MODE_EXCLUSIVE;
            if (variant.with_alloc) {
                skia_image_info.fAlloc.fMemory = memory;
                skia_image_info.fAlloc.fOffset = 0;
                skia_image_info.fAlloc.fSize = buffer_properties.allocationSize;
            }

            auto const default_format = context->defaultBackendFormat(kRGBA_8888_SkColorType, GrRenderable::kYes);
            warnln("SKIA-VULKAN: диагностика — формат RGBA8888 renderable={}, maxTextureSize={}",
                default_format.isValid() ? "да" : "НЕТ", context->maxTextureSize());
            if (variant.as_texture) {
                auto backend_texture = GrBackendTextures::MakeVk(WIDTH, HEIGHT, skia_image_info);
                warnln("SKIA-VULKAN: диагностика — GrBackendTexture isValid={}", backend_texture.isValid() ? "да" : "НЕТ");
                surface = SkSurfaces::WrapBackendTexture(context, backend_texture, kTopLeft_GrSurfaceOrigin, 1, kRGBA_8888_SkColorType, nullptr, nullptr);
            } else {
                auto render_target = GrBackendRenderTargets::MakeVk(WIDTH, HEIGHT, skia_image_info);
                warnln("SKIA-VULKAN: диагностика — RT isValid={}, dims={}x{}, samples={}, stencil={}",
                    render_target.isValid() ? "да" : "НЕТ", render_target.width(), render_target.height(),
                    render_target.sampleCnt(), render_target.stencilBits());
                auto vkFormat = VK_FORMAT_UNDEFINED;
                bool const as_vk = GrBackendFormats::AsVkFormat(render_target.getBackendFormat(), &vkFormat);
                warnln("SKIA-VULKAN: диагностика — RT backend format (Vk)={} as_vk={}", static_cast<int>(vkFormat), as_vk ? "да" : "НЕТ");
                surface = SkSurfaces::WrapBackendRenderTarget(context, render_target, kTopLeft_GrSurfaceOrigin, kRGBA_8888_SkColorType, nullptr, nullptr);
            }
            if (surface) {
                used_variant = variant.name;
                break;
            }
        }

        if (!surface) {
            warnln("SKIA-VULKAN: ни один вариант обёртки не подошёл");
            break;
        }
        warnln("SKIA-VULKAN: обёртка сработала — {}", used_variant);

        auto* canvas = surface->getCanvas();
        auto draw_started = MonotonicTime::now();
        canvas->clear(SK_ColorBLACK);
        SkPaint paint;
        paint.setColor(SkColorSetARGB(255, EXPECTED_RED, EXPECTED_GREEN, EXPECTED_BLUE));
        canvas->drawRect(SkRect::MakeXYWH(64, 64, 384, 384), paint);
        auto draw_finished = MonotonicTime::now();
        context->flushAndSubmit(surface.get(), GrSyncCpu::kYes);
        auto submit_finished = MonotonicTime::now();
        queue_wait_idle(state.queue);
        auto gpu_finished = MonotonicTime::now();
        warnln("SKIA-VULKAN: тайминги — draw={}мкс, flush+submit={}мкс, ожидание GPU={}мкс",
            static_cast<long long>((draw_finished - draw_started).to_microseconds()),
            static_cast<long long>((submit_finished - draw_finished).to_microseconds()),
            static_cast<long long>((gpu_finished - submit_finished).to_microseconds()));

        // Первый кадр дорогой (создание пайплайнов, компиляция шейдеров). Меряем установившийся
        // режим: 30 кадров подряд, считаем среднее по кадрам со второго.
        constexpr int frame_count = 30;
        long long total_microseconds = 0;
        long long best_microseconds = 1000000000;
        long long worst_microseconds = 0;
        for (int frame = 0; frame < frame_count; ++frame) {
            auto frame_started = MonotonicTime::now();
            auto* frame_canvas = surface->getCanvas();
            frame_canvas->clear(SK_ColorBLACK);
            SkPaint frame_paint;
            frame_paint.setColor(SkColorSetARGB(255, EXPECTED_RED, EXPECTED_GREEN, EXPECTED_BLUE));
            frame_canvas->drawRect(SkRect::MakeXYWH(64 + frame, 64, 384, 384), frame_paint);
            context->flushAndSubmit(surface.get(), GrSyncCpu::kYes);
            queue_wait_idle(state.queue);
            auto frame_finished = MonotonicTime::now();
            auto frame_microseconds = static_cast<long long>((frame_finished - frame_started).to_microseconds());
            if (frame > 0) {
                total_microseconds += frame_microseconds;
                if (frame_microseconds < best_microseconds)
                    best_microseconds = frame_microseconds;
                if (frame_microseconds > worst_microseconds)
                    worst_microseconds = frame_microseconds;
            }
        }
        warnln("SKIA-VULKAN: установившийся кадр из {} — среднее={}мкс, лучший={}мкс, худший={}мкс",
            frame_count - 1,
            static_cast<long long>(total_microseconds / (frame_count - 1)),
            best_microseconds,
            worst_microseconds);

        // AHB-PRESENT: дешёвая альтернатива Skia readPixels — забрать кадр через lock и скопировать.
        // Если это в разы дешевле 23 мс read_into_bitmap, значит промежуточная фаза 1 даст выигрыш сразу.
        {
            void* present_pixels = nullptr;
            auto lock_started = MonotonicTime::now();
            if (AHardwareBuffer_lock(buffer, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, nullptr, &present_pixels) == 0 && present_pixels) {
                auto lock_finished = MonotonicTime::now();
                auto frame_bytes = static_cast<size_t>(WIDTH) * static_cast<size_t>(HEIGHT) * 4;
                auto* destination = new uint8_t[frame_bytes];
                auto copy_started = MonotonicTime::now();
                __builtin_memcpy(destination, present_pixels, frame_bytes);
                // Контрольная сумма, иначе компилятор выбросит копирование как мёртвый код.
                uint8_t checksum = 0;
                for (size_t offset = 0; offset < frame_bytes; offset += 4096)
                    checksum ^= destination[offset];
                auto copy_finished = MonotonicTime::now();
                delete[] destination;
                (void)checksum;
                AHardwareBuffer_unlock(buffer, nullptr);
                warnln("AHB-PRESENT: lock={}мкс, memcpy={}мкс, всего={}мкс",
                    static_cast<long long>((lock_finished - lock_started).to_microseconds()),
                    static_cast<long long>((copy_finished - copy_started).to_microseconds()),
                    static_cast<long long>((copy_finished - lock_started).to_microseconds()));
            } else {
                warnln("AHB-PRESENT: lock не удался");
            }
        }

        void* pixels = nullptr;
        if (AHardwareBuffer_lock(buffer, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, nullptr, &pixels) != 0 || !pixels) {
            warnln("SKIA-VULKAN: AHardwareBuffer_lock не удался");
            break;
        }
        auto const* base = static_cast<uint8_t const*>(pixels);
        auto const* pixel = base + (256 * WIDTH + 256) * 4;
        auto red = pixel[0];
        auto green = pixel[1];
        auto blue = pixel[2];
        AHardwareBuffer_unlock(buffer, nullptr);
        int diff = abs(red - EXPECTED_RED) + abs(green - EXPECTED_GREEN) + abs(blue - EXPECTED_BLUE);
        warnln("SKIA-VULKAN: центр rgb({},{},{}), ожидали ({},{},{})", red, green, blue, EXPECTED_RED, EXPECTED_GREEN, EXPECTED_BLUE);
        success = diff < 24;
        warnln("SKIA-VULKAN: {}", success ? "успех, Skia рисует в AHardwareBuffer через GPU" : "цвет не совпал");
    } while (false);

    if (state.device && state.destroy_device)
        state.destroy_device(state.device, nullptr);
    if (state.instance && state.destroy_instance)
        state.destroy_instance(state.instance, nullptr);
    if (buffer)
        AHardwareBuffer_release(buffer);
    dlclose(library);
    return success;
}

}
