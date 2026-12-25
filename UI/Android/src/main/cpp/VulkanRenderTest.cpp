/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Этап 1 прототипа Vulkan-пути: offscreen-рендер в AHardwareBuffer без окна и VkSurface.
// Проверяет три вещи, которые нужны для GPU-композитора: импорт AHardwareBuffer как
// внешней памяти Vulkan, синхронизацию через fence и читаемость результата на CPU.

#include "VulkanRenderTest.h"

#include <AK/ByteString.h>
#include <AK/Format.h>
#include <AK/Time.h>
#include <AK/LexicalPath.h>
#include <AK/String.h>
#include <LibFileSystem/FileSystem.h>
#define VK_USE_PLATFORM_ANDROID_KHR 1
#include <android/hardware_buffer.h>
#include <dlfcn.h>
#include <stdlib.h>
#include <vulkan/vulkan.h>

namespace AndroidVulkan {

namespace {

constexpr uint32_t WIDTH = 1080;
constexpr uint32_t HEIGHT = 2285;
constexpr float CLEAR_COLOR[4] = { 0.25f, 0.50f, 0.75f, 1.0f };

// Минимальный набор Vulkan-функций, которые могут быть не объявлены в NDK-заголовках
// (часть android-специфичных вызовов живёт в расширениях, грузим через vkGetDeviceProcAddr).
struct VulkanApi {
    PFN_vkCreateInstance create_instance { nullptr };
    PFN_vkEnumeratePhysicalDevices enumerate_devices { nullptr };
    PFN_vkGetPhysicalDeviceProperties get_device_properties { nullptr };
    PFN_vkGetPhysicalDeviceQueueFamilyProperties get_queue_families { nullptr };
    PFN_vkEnumerateDeviceExtensionProperties enumerate_device_extensions { nullptr };
    PFN_vkCreateDevice create_device { nullptr };
    PFN_vkGetDeviceProcAddr get_device_proc { nullptr };
    PFN_vkGetInstanceProcAddr get_instance_proc { nullptr };
    PFN_vkDestroyInstance destroy_instance { nullptr };
};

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

}

bool run_hardware_buffer_render_test(StringView user_dir)
{
    // Флаг-файл: тест запускается только когда мы сами его создали (через adb run-as),
    // чтобы не тратить GPU-время при каждом старте браузера.
    auto flag_path = ByteString::formatted("{}/vulkan-render-test.flag", user_dir);
    if (!FileSystem::exists(flag_path))
        return false;
    (void)FileSystem::remove(flag_path, FileSystem::RecursionMode::Disallowed);

    void* library = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
    if (!library)
        library = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!library) {
        warnln("VULKAN-TEST: загрузчик Vulkan не найден");
        return false;
    }

    VulkanApi api {};
    api.get_instance_proc = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(library, "vkGetInstanceProcAddr"));
    if (!api.get_instance_proc) {
        warnln("VULKAN-TEST: нет vkGetInstanceProcAddr");
        return false;
    }
    api.create_instance = load_instance<PFN_vkCreateInstance>(nullptr, api.get_instance_proc, "vkCreateInstance");

    VkApplicationInfo application_info {};
    application_info.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    application_info.pApplicationName = "Ladybird";
    application_info.apiVersion = VK_API_VERSION_1_1;

    VkInstanceCreateInfo instance_info {};
    instance_info.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    instance_info.pApplicationInfo = &application_info;

    VkInstance instance = VK_NULL_HANDLE;
    if (api.create_instance(&instance_info, nullptr, &instance) != VK_SUCCESS) {
        warnln("VULKAN-TEST: vkCreateInstance не удался");
        return false;
    }

    api.enumerate_devices = load_instance<PFN_vkEnumeratePhysicalDevices>(instance, api.get_instance_proc, "vkEnumeratePhysicalDevices");
    api.get_device_properties = load_instance<PFN_vkGetPhysicalDeviceProperties>(instance, api.get_instance_proc, "vkGetPhysicalDeviceProperties");
    api.get_queue_families = load_instance<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(instance, api.get_instance_proc, "vkGetPhysicalDeviceQueueFamilyProperties");
    api.enumerate_device_extensions = load_instance<PFN_vkEnumerateDeviceExtensionProperties>(instance, api.get_instance_proc, "vkEnumerateDeviceExtensionProperties");
    api.create_device = load_instance<PFN_vkCreateDevice>(instance, api.get_instance_proc, "vkCreateDevice");
    api.destroy_instance = load_instance<PFN_vkDestroyInstance>(instance, api.get_instance_proc, "vkDestroyInstance");
    api.get_device_proc = load_instance<PFN_vkGetDeviceProcAddr>(instance, api.get_instance_proc, "vkGetDeviceProcAddr");

    uint32_t device_count = 0;
    if (!api.enumerate_devices || api.enumerate_devices(instance, &device_count, nullptr) != VK_SUCCESS || device_count == 0) {
        warnln("VULKAN-TEST: устройств нет");
        if (api.destroy_instance)
            api.destroy_instance(instance, nullptr);
        return false;
    }
    auto* devices = static_cast<VkPhysicalDevice*>(__builtin_alloca(sizeof(VkPhysicalDevice) * device_count));
    api.enumerate_devices(instance, &device_count, devices);

    VkPhysicalDevice physical_device = devices[0];
    uint32_t family_count = 0;
    api.get_queue_families(physical_device, &family_count, nullptr);
    auto* families = static_cast<VkQueueFamilyProperties*>(__builtin_alloca(sizeof(VkQueueFamilyProperties) * (family_count ? family_count : 1)));
    api.get_queue_families(physical_device, &family_count, families);

    uint32_t graphics_family = UINT32_MAX;
    for (uint32_t index = 0; index < family_count; ++index) {
        if (families[index].queueFlags & VK_QUEUE_GRAPHICS_BIT) {
            graphics_family = index;
            break;
        }
    }
    if (graphics_family == UINT32_MAX) {
        warnln("VULKAN-TEST: нет графической очереди");
        if (api.destroy_instance)
            api.destroy_instance(instance, nullptr);
        return false;
    }

    // Расширения устройства, без которых AHardwareBuffer не завести.
    struct RequiredExtension {
        char const* name;
        bool required;
    };
    RequiredExtension extensions[] = {
        { "VK_KHR_external_memory", true },
        { "VK_ANDROID_external_memory_android_hardware_buffer", true },
        { "VK_KHR_dedicated_allocation", true },
        { "VK_KHR_get_memory_requirements2", true },
        { "VK_KHR_bind_memory2", true },
        { "VK_EXT_queue_family_foreign", false },
    };
    char const* enabled_extensions[8] {};
    uint32_t enabled_extension_count = 0;
    bool has_queue_family_foreign = false;
    for (auto const& extension : extensions) {
        bool present = extension_present(api.enumerate_device_extensions, physical_device, extension.name);
        if (!present && extension.required) {
            warnln("VULKAN-TEST: нет обязательного расширения {}", extension.name);
            if (api.destroy_instance)
                api.destroy_instance(instance, nullptr);
            return false;
        }
        if (present) {
            enabled_extensions[enabled_extension_count++] = extension.name;
            if (__builtin_strcmp(extension.name, "VK_EXT_queue_family_foreign") == 0)
                has_queue_family_foreign = true;
        }
    }

    float priority = 1.0f;
    VkDeviceQueueCreateInfo queue_info {};
    queue_info.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
    queue_info.queueFamilyIndex = graphics_family;
    queue_info.queueCount = 1;
    queue_info.pQueuePriorities = &priority;

    VkDeviceCreateInfo device_info {};
    device_info.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
    device_info.queueCreateInfoCount = 1;
    device_info.pQueueCreateInfos = &queue_info;
    device_info.enabledExtensionCount = enabled_extension_count;
    device_info.ppEnabledExtensionNames = enabled_extensions;

    VkDevice device = VK_NULL_HANDLE;
    if (api.create_device(physical_device, &device_info, nullptr, &device) != VK_SUCCESS) {
        warnln("VULKAN-TEST: vkCreateDevice не удался");
        if (api.destroy_instance)
            api.destroy_instance(instance, nullptr);
        return false;
    }

    auto get_ahb_properties = load_device<PFN_vkGetAndroidHardwareBufferPropertiesANDROID>(device, api.get_device_proc, "vkGetAndroidHardwareBufferPropertiesANDROID");
    auto create_image = load_device<PFN_vkCreateImage>(device, api.get_device_proc, "vkCreateImage");
    auto destroy_image = load_device<PFN_vkDestroyImage>(device, api.get_device_proc, "vkDestroyImage");
    auto get_image_memory_requirements = load_device<PFN_vkGetImageMemoryRequirements>(device, api.get_device_proc, "vkGetImageMemoryRequirements");
    auto allocate_memory = load_device<PFN_vkAllocateMemory>(device, api.get_device_proc, "vkAllocateMemory");
    auto free_memory = load_device<PFN_vkFreeMemory>(device, api.get_device_proc, "vkFreeMemory");
    auto bind_image_memory = load_device<PFN_vkBindImageMemory>(device, api.get_device_proc, "vkBindImageMemory");
    auto create_image_view = load_device<PFN_vkCreateImageView>(device, api.get_device_proc, "vkCreateImageView");
    auto destroy_image_view = load_device<PFN_vkDestroyImageView>(device, api.get_device_proc, "vkDestroyImageView");
    auto create_render_pass = load_device<PFN_vkCreateRenderPass>(device, api.get_device_proc, "vkCreateRenderPass");
    auto destroy_render_pass = load_device<PFN_vkDestroyRenderPass>(device, api.get_device_proc, "vkDestroyRenderPass");
    auto create_framebuffer = load_device<PFN_vkCreateFramebuffer>(device, api.get_device_proc, "vkCreateFramebuffer");
    auto destroy_framebuffer = load_device<PFN_vkDestroyFramebuffer>(device, api.get_device_proc, "vkDestroyFramebuffer");
    auto create_command_pool = load_device<PFN_vkCreateCommandPool>(device, api.get_device_proc, "vkCreateCommandPool");
    auto destroy_command_pool = load_device<PFN_vkDestroyCommandPool>(device, api.get_device_proc, "vkDestroyCommandPool");
    auto allocate_command_buffers = load_device<PFN_vkAllocateCommandBuffers>(device, api.get_device_proc, "vkAllocateCommandBuffers");
    auto begin_command_buffer = load_device<PFN_vkBeginCommandBuffer>(device, api.get_device_proc, "vkBeginCommandBuffer");
    auto end_command_buffer = load_device<PFN_vkEndCommandBuffer>(device, api.get_device_proc, "vkEndCommandBuffer");
    auto cmd_pipeline_barrier = load_device<PFN_vkCmdPipelineBarrier>(device, api.get_device_proc, "vkCmdPipelineBarrier");
    auto cmd_begin_render_pass = load_device<PFN_vkCmdBeginRenderPass>(device, api.get_device_proc, "vkCmdBeginRenderPass");
    auto cmd_end_render_pass = load_device<PFN_vkCmdEndRenderPass>(device, api.get_device_proc, "vkCmdEndRenderPass");
    auto get_device_queue = load_device<PFN_vkGetDeviceQueue>(device, api.get_device_proc, "vkGetDeviceQueue");
    auto queue_submit = load_device<PFN_vkQueueSubmit>(device, api.get_device_proc, "vkQueueSubmit");
    auto queue_wait_idle = load_device<PFN_vkQueueWaitIdle>(device, api.get_device_proc, "vkQueueWaitIdle");
    auto create_fence = load_device<PFN_vkCreateFence>(device, api.get_device_proc, "vkCreateFence");
    auto destroy_fence = load_device<PFN_vkDestroyFence>(device, api.get_device_proc, "vkDestroyFence");
    auto wait_for_fences = load_device<PFN_vkWaitForFences>(device, api.get_device_proc, "vkWaitForFences");
    auto destroy_device = load_device<PFN_vkDestroyDevice>(device, api.get_device_proc, "vkDestroyDevice");

    bool success = false;
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageView image_view = VK_NULL_HANDLE;
    VkRenderPass render_pass = VK_NULL_HANDLE;
    VkFramebuffer framebuffer = VK_NULL_HANDLE;
    VkCommandPool command_pool = VK_NULL_HANDLE;
    VkCommandBuffer command_buffer = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    AHardwareBuffer* buffer = nullptr;

    do {
        if (!get_ahb_properties || !create_image || !allocate_memory || !bind_image_memory || !create_render_pass || !queue_submit) {
            warnln("VULKAN-TEST: не удалось получить указатели функций устройства");
            break;
        }

        AHardwareBuffer_Desc description {};
        description.width = WIDTH;
        description.height = HEIGHT;
        description.layers = 1;
        description.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
        description.usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT | AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN;

        if (AHardwareBuffer_isSupported(&description) == 0) {
            warnln("VULKAN-TEST: AHardwareBuffer с такими параметрами не поддерживается");
            break;
        }
        if (AHardwareBuffer_allocate(&description, &buffer) != 0 || !buffer) {
            warnln("VULKAN-TEST: AHardwareBuffer_allocate не удался");
            break;
        }

        VkExternalFormatANDROID external_format {};
        external_format.sType = VK_STRUCTURE_TYPE_EXTERNAL_FORMAT_ANDROID;
        external_format.externalFormat = 0;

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
        image_info.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
        image_info.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        image_info.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;

        if (create_image(device, &image_info, nullptr, &image) != VK_SUCCESS) {
            warnln("VULKAN-TEST: vkCreateImage для AHardwareBuffer не удался");
            break;
        }

        VkAndroidHardwareBufferPropertiesANDROID buffer_properties {};
        buffer_properties.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID;
        if (get_ahb_properties(device, buffer, &buffer_properties) != VK_SUCCESS) {
            warnln("VULKAN-TEST: vkGetAndroidHardwareBufferPropertiesANDROID не удался");
            break;
        }

        VkImageMemoryRequirementsInfo2 requirements_info {};
        requirements_info.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_REQUIREMENTS_INFO_2;
        requirements_info.image = image;
        VkMemoryRequirements2 requirements {};
        requirements.sType = VK_STRUCTURE_TYPE_MEMORY_REQUIREMENTS_2;
        auto get_requirements2 = load_device<PFN_vkGetImageMemoryRequirements2>(device, api.get_device_proc, "vkGetImageMemoryRequirements2");
        if (get_requirements2)
            get_requirements2(device, &requirements_info, &requirements);
        else
            get_image_memory_requirements(device, image, &requirements.memoryRequirements);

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
        // Заголовки Vulkan в этой сборке называют последнее поле memoryTypeIndex, хотя по
        // спецификации туда передаётся маска memoryTypeBits. Пишем по смещению через зеркальную структуру.
        struct MemoryAllocateInfoCompat {
            VkStructureType sType;
            void const* pNext;
            VkDeviceSize allocationSize;
            uint32_t memoryTypeBits;
        };
        static_assert(sizeof(MemoryAllocateInfoCompat) == sizeof(VkMemoryAllocateInfo));
        reinterpret_cast<MemoryAllocateInfoCompat*>(&allocate_info)->memoryTypeBits = buffer_properties.memoryTypeBits;

        if (allocate_memory(device, &allocate_info, nullptr, &memory) != VK_SUCCESS) {
            warnln("VULKAN-TEST: vkAllocateMemory для AHardwareBuffer не удался");
            break;
        }
        if (bind_image_memory(device, image, memory, 0) != VK_SUCCESS) {
            warnln("VULKAN-TEST: vkBindImageMemory не удался");
            break;
        }

        VkImageViewCreateInfo view_info {};
        view_info.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
        view_info.image = image;
        view_info.viewType = VK_IMAGE_VIEW_TYPE_2D;
        view_info.format = VK_FORMAT_R8G8B8A8_UNORM;
        view_info.subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
        if (!create_image_view || create_image_view(device, &view_info, nullptr, &image_view) != VK_SUCCESS) {
            warnln("VULKAN-TEST: vkCreateImageView не удался");
            break;
        }

        VkAttachmentDescription attachment {};
        attachment.format = VK_FORMAT_R8G8B8A8_UNORM;
        attachment.samples = VK_SAMPLE_COUNT_1_BIT;
        attachment.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
        attachment.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        attachment.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        attachment.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        attachment.initialLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        attachment.finalLayout = VK_IMAGE_LAYOUT_GENERAL;

        VkAttachmentReference color_reference {};
        color_reference.attachment = 0;
        color_reference.layout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;

        VkSubpassDescription subpass {};
        subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        subpass.colorAttachmentCount = 1;
        subpass.pColorAttachments = &color_reference;

        VkRenderPassCreateInfo render_pass_info {};
        render_pass_info.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
        render_pass_info.attachmentCount = 1;
        render_pass_info.pAttachments = &attachment;
        render_pass_info.subpassCount = 1;
        render_pass_info.pSubpasses = &subpass;
        if (create_render_pass(device, &render_pass_info, nullptr, &render_pass) != VK_SUCCESS) {
            warnln("VULKAN-TEST: vkCreateRenderPass не удался");
            break;
        }

        VkFramebufferCreateInfo framebuffer_info {};
        framebuffer_info.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
        framebuffer_info.renderPass = render_pass;
        framebuffer_info.attachmentCount = 1;
        framebuffer_info.pAttachments = &image_view;
        framebuffer_info.width = WIDTH;
        framebuffer_info.height = HEIGHT;
        framebuffer_info.layers = 1;
        if (!create_framebuffer || create_framebuffer(device, &framebuffer_info, nullptr, &framebuffer) != VK_SUCCESS) {
            warnln("VULKAN-TEST: vkCreateFramebuffer не удался");
            break;
        }

        VkCommandPoolCreateInfo pool_info {};
        pool_info.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        pool_info.queueFamilyIndex = graphics_family;
        if (create_command_pool(device, &pool_info, nullptr, &command_pool) != VK_SUCCESS) {
            warnln("VULKAN-TEST: vkCreateCommandPool не удался");
            break;
        }

        VkCommandBufferAllocateInfo command_info {};
        command_info.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        command_info.commandPool = command_pool;
        command_info.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        command_info.commandBufferCount = 1;
        if (allocate_command_buffers(device, &command_info, &command_buffer) != VK_SUCCESS) {
            warnln("VULKAN-TEST: не удалось выделить командный буфер");
            break;
        }

        VkCommandBufferBeginInfo begin_info {};
        begin_info.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
        begin_command_buffer(command_buffer, &begin_info);

        // Первый переход: владение AHardwareBuffer переходит от "чужой" очереди к нашей.
        auto foreign_family = has_queue_family_foreign ? VK_QUEUE_FAMILY_FOREIGN_EXT : VK_QUEUE_FAMILY_EXTERNAL;
        VkImageMemoryBarrier acquire_barrier {};
        acquire_barrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
        acquire_barrier.srcAccessMask = 0;
        acquire_barrier.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        acquire_barrier.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        acquire_barrier.newLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        acquire_barrier.srcQueueFamilyIndex = foreign_family;
        acquire_barrier.dstQueueFamilyIndex = graphics_family;
        acquire_barrier.image = image;
        acquire_barrier.subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
        cmd_pipeline_barrier(command_buffer, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, 0, 0, nullptr, 0, nullptr, 1, &acquire_barrier);

        VkClearValue clear_value {};
        __builtin_memcpy(clear_value.color.float32, CLEAR_COLOR, sizeof(CLEAR_COLOR));

        VkRenderPassBeginInfo render_begin {};

        render_begin.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
        render_begin.renderPass = render_pass;
        render_begin.framebuffer = framebuffer;
        render_begin.renderArea = { { 0, 0 }, { WIDTH, HEIGHT } };
        render_begin.clearValueCount = 1;
        render_begin.pClearValues = &clear_value;
        cmd_begin_render_pass(command_buffer, &render_begin, VK_SUBPASS_CONTENTS_INLINE);
        cmd_end_render_pass(command_buffer);

        // Отпускаем буфер обратно: дальше его читает Android.
        VkImageMemoryBarrier release_barrier {};
        release_barrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
        release_barrier.srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        release_barrier.dstAccessMask = 0;
        release_barrier.oldLayout = VK_IMAGE_LAYOUT_GENERAL;
        release_barrier.newLayout = VK_IMAGE_LAYOUT_GENERAL;
        release_barrier.srcQueueFamilyIndex = graphics_family;
        release_barrier.dstQueueFamilyIndex = foreign_family;
        release_barrier.image = image;
        release_barrier.subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
        cmd_pipeline_barrier(command_buffer, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, 0, 0, nullptr, 0, nullptr, 1, &release_barrier);

        if (end_command_buffer(command_buffer) != VK_SUCCESS) {
            warnln("VULKAN-TEST: не удалось завершить командный буфер");
            break;
        }

        VkFenceCreateInfo fence_info {};
        fence_info.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        if (!create_fence || create_fence(device, &fence_info, nullptr, &fence) != VK_SUCCESS) {
            warnln("VULKAN-TEST: не удалось создать fence");
            break;
        }

        VkQueue queue = VK_NULL_HANDLE;
        get_device_queue(device, graphics_family, 0, &queue);

        VkSubmitInfo submit_info {};
        submit_info.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
        submit_info.commandBufferCount = 1;
        submit_info.pCommandBuffers = &command_buffer;
        auto gpu_started = MonotonicTime::now();
        if (queue_submit(queue, 1, &submit_info, fence) != VK_SUCCESS) {
            warnln("VULKAN-TEST: vkQueueSubmit не удался");
            break;
        }
        if (wait_for_fences(device, 1, &fence, VK_TRUE, 1000000000ULL) != VK_SUCCESS) {
            warnln("VULKAN-TEST: fence не дождались за секунду");
            break;
        }
        auto gpu_finished = MonotonicTime::now();

        // Читаем пиксель на CPU: если пришёл наш цвет — конвейер работает.
        void* pixels = nullptr;
        if (AHardwareBuffer_lock(buffer, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, nullptr, &pixels) != 0 || !pixels) {
            warnln("VULKAN-TEST: AHardwareBuffer_lock не удался");
            break;
        }
        auto locked = MonotonicTime::now();
        auto* bytes = static_cast<uint8_t*>(pixels);
        auto red = bytes[0];
        auto green = bytes[1];
        auto blue = bytes[2];

        // Полное копирование кадра — ровно то, что сейчас делает UI-поток (3.67 мс по прошлым замерам).
        auto frame_bytes = static_cast<size_t>(WIDTH) * static_cast<size_t>(HEIGHT) * 4;
        auto copy_started = MonotonicTime::now();
        auto* destination = static_cast<uint8_t*>(malloc(frame_bytes));
        if (destination) {
            __builtin_memcpy(destination, bytes, frame_bytes);
            free(destination);
        }
        auto copy_finished = MonotonicTime::now();
        AHardwareBuffer_unlock(buffer, nullptr);
        auto gpu_microseconds = (gpu_finished - gpu_started).to_microseconds();
        auto lock_microseconds = (locked - gpu_finished).to_microseconds();
        auto copy_microseconds = (copy_finished - copy_started).to_microseconds();
        warnln("VULKAN-TEST: кадр {}x{} — gpu={}мкс, lock={}мкс, copy={}мкс", WIDTH, HEIGHT,
            static_cast<long long>(gpu_microseconds), static_cast<long long>(lock_microseconds), static_cast<long long>(copy_microseconds));
        warnln("VULKAN-TEST: прочитан пиксель rgba({},{},{}) — ожидали примерно (64,128,191)", red, green, blue);
        success = red > 40 && red < 90 && green > 100 && green < 155 && blue > 160 && blue < 220;
        warnln("VULKAN-TEST: {}", success ? "успех, AHardwareBuffer + Vulkan + readback работают" : "пиксель не совпал");
    } while (false);

    if (device) {
        if (fence && destroy_fence)
            destroy_fence(device, fence, nullptr);
        if (command_pool && destroy_command_pool)
            destroy_command_pool(device, command_pool, nullptr);
        if (framebuffer && destroy_framebuffer)
            destroy_framebuffer(device, framebuffer, nullptr);
        if (render_pass && destroy_render_pass)
            destroy_render_pass(device, render_pass, nullptr);
        if (image_view && destroy_image_view)
            destroy_image_view(device, image_view, nullptr);
        if (memory && free_memory)
            free_memory(device, memory, nullptr);
        if (image && destroy_image)
            destroy_image(device, image, nullptr);
        if (queue_wait_idle) {
            VkQueue queue = VK_NULL_HANDLE;
            get_device_queue(device, graphics_family, 0, &queue);
            queue_wait_idle(queue);
        }
        if (destroy_device)
            destroy_device(device, nullptr);
    }
    if (buffer)
        AHardwareBuffer_release(buffer);
    if (api.destroy_instance)
        api.destroy_instance(instance, nullptr);
    dlclose(library);
    return success;
}

}
