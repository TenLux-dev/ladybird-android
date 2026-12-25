/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Проверка Vulkan-презентации через VkSurfaceKHR из ANativeWindow (Surface/SurfaceView).
// Цель: понять, можно ли отдавать кадры в Surface напрямую (zero-copy) на Mali-G76,
// прежде чем строить всю презентацию композитора на этом.

#define VK_USE_PLATFORM_ANDROID_KHR 1
#include "VulkanSwapchainTest.h"

#include <AK/Format.h>
#include <AK/Time.h>
#include <android/native_window.h>
#include <dlfcn.h>
#include <vulkan/vulkan.h>

namespace AndroidVulkan {

namespace {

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

bool extension_present(PFN_vkEnumerateInstanceExtensionProperties enumerate_instance, char const* wanted)
{
    uint32_t count = 0;
    if (!enumerate_instance || enumerate_instance(nullptr, &count, nullptr) != VK_SUCCESS || count == 0)
        return false;
    auto* properties = static_cast<VkExtensionProperties*>(__builtin_alloca(sizeof(VkExtensionProperties) * count));
    if (enumerate_instance(nullptr, &count, properties) != VK_SUCCESS)
        return false;
    for (uint32_t index = 0; index < count; ++index) {
        if (__builtin_strcmp(properties[index].extensionName, wanted) == 0)
            return true;
    }
    return false;
}

}

bool run_swapchain_test(ANativeWindow* window)
{
    if (!window) {
        warnln("SWAPCHAIN-TEST: нет ANativeWindow");
        return false;
    }

    auto library = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
    if (!library)
        library = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!library) {
        warnln("SWAPCHAIN-TEST: загрузчик Vulkan не найден");
        return false;
    }

    auto get_instance_proc = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(library, "vkGetInstanceProcAddr"));
    if (!get_instance_proc) {
        warnln("SWAPCHAIN-TEST: нет vkGetInstanceProcAddr");
        dlclose(library);
        return false;
    }

    auto enumerate_instance_extensions = load_instance<PFN_vkEnumerateInstanceExtensionProperties>(nullptr, get_instance_proc, "vkEnumerateInstanceExtensionProperties");
    if (!extension_present(enumerate_instance_extensions, "VK_KHR_surface") || !extension_present(enumerate_instance_extensions, "VK_KHR_android_surface")) {
        warnln("SWAPCHAIN-TEST: нет extension'ов VK_KHR_surface / VK_KHR_android_surface");
        dlclose(library);
        return false;
    }

    VkApplicationInfo application_info {};
    application_info.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    application_info.pApplicationName = "Ladybird";
    application_info.apiVersion = VK_API_VERSION_1_1;

    char const* instance_extensions[] = { "VK_KHR_surface", "VK_KHR_android_surface" };
    VkInstanceCreateInfo instance_info {};
    instance_info.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    instance_info.pApplicationInfo = &application_info;
    instance_info.enabledExtensionCount = 2;
    instance_info.ppEnabledExtensionNames = instance_extensions;

    auto create_instance = load_instance<PFN_vkCreateInstance>(nullptr, get_instance_proc, "vkCreateInstance");
    auto destroy_instance = load_instance<PFN_vkDestroyInstance>(nullptr, get_instance_proc, "vkDestroyInstance");
    VkInstance instance = VK_NULL_HANDLE;
    if (!create_instance || create_instance(&instance_info, nullptr, &instance) != VK_SUCCESS) {
        warnln("SWAPCHAIN-TEST: vkCreateInstance не удался");
        dlclose(library);
        return false;
    }

    auto get_device_proc = load_instance<PFN_vkGetDeviceProcAddr>(instance, get_instance_proc, "vkGetDeviceProcAddr");
    auto enumerate_devices = load_instance<PFN_vkEnumeratePhysicalDevices>(instance, get_instance_proc, "vkEnumeratePhysicalDevices");
    auto get_queue_families = load_instance<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(instance, get_instance_proc, "vkGetPhysicalDeviceQueueFamilyProperties");
    auto create_device = load_instance<PFN_vkCreateDevice>(instance, get_instance_proc, "vkCreateDevice");
    auto create_android_surface = load_instance<PFN_vkCreateAndroidSurfaceKHR>(instance, get_instance_proc, "vkCreateAndroidSurfaceKHR");
    auto destroy_surface = load_instance<PFN_vkDestroySurfaceKHR>(instance, get_instance_proc, "vkDestroySurfaceKHR");
    auto get_surface_support = load_instance<PFN_vkGetPhysicalDeviceSurfaceSupportKHR>(instance, get_instance_proc, "vkGetPhysicalDeviceSurfaceSupportKHR");
    auto get_surface_capabilities = load_instance<PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR>(instance, get_instance_proc, "vkGetPhysicalDeviceSurfaceCapabilitiesKHR");
    auto get_surface_formats = load_instance<PFN_vkGetPhysicalDeviceSurfaceFormatsKHR>(instance, get_instance_proc, "vkGetPhysicalDeviceSurfaceFormatsKHR");
    auto get_surface_present_modes = load_instance<PFN_vkGetPhysicalDeviceSurfacePresentModesKHR>(instance, get_instance_proc, "vkGetPhysicalDeviceSurfacePresentModesKHR");
    if (!enumerate_devices || !get_queue_families || !create_device || !create_android_surface || !get_surface_capabilities || !get_surface_formats) {
        warnln("SWAPCHAIN-TEST: не хватает функций экземпляра");
        if (destroy_instance)
            destroy_instance(instance, nullptr);
        dlclose(library);
        return false;
    }

    uint32_t device_count = 0;
    enumerate_devices(instance, &device_count, nullptr);
    if (device_count == 0) {
        warnln("SWAPCHAIN-TEST: устройств нет");
        if (destroy_instance)
            destroy_instance(instance, nullptr);
        dlclose(library);
        return false;
    }
    auto* devices = static_cast<VkPhysicalDevice*>(__builtin_alloca(sizeof(VkPhysicalDevice) * device_count));
    enumerate_devices(instance, &device_count, devices);
    auto physical_device = devices[0];

    uint32_t family_count = 0;
    get_queue_families(physical_device, &family_count, nullptr);
    auto* families = static_cast<VkQueueFamilyProperties*>(__builtin_alloca(sizeof(VkQueueFamilyProperties) * (family_count ? family_count : 1)));
    get_queue_families(physical_device, &family_count, families);
    uint32_t graphics_family = UINT32_MAX;
    for (uint32_t index = 0; index < family_count; ++index) {
        if (families[index].queueFlags & VK_QUEUE_GRAPHICS_BIT) {
            graphics_family = index;
            break;
        }
    }
    if (graphics_family == UINT32_MAX) {
        warnln("SWAPCHAIN-TEST: нет графической очереди");
        if (destroy_instance)
            destroy_instance(instance, nullptr);
        dlclose(library);
        return false;
    }

    VkAndroidSurfaceCreateInfoKHR surface_info {};
    surface_info.sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;
    surface_info.window = window;
    VkSurfaceKHR surface = VK_NULL_HANDLE;
    if (create_android_surface(instance, &surface_info, nullptr, &surface) != VK_SUCCESS) {
        warnln("SWAPCHAIN-TEST: vkCreateAndroidSurfaceKHR не удался");
        if (destroy_instance)
            destroy_instance(instance, nullptr);
        dlclose(library);
        return false;
    }

    VkBool32 supported = VK_FALSE;
    if (get_surface_support)
        get_surface_support(physical_device, graphics_family, surface, &supported);
    warnln("SWAPCHAIN-TEST: surface создан, поддержка графической очередью: {}", supported == VK_TRUE ? "да" : "нет");
    if (supported != VK_TRUE) {
        if (destroy_surface)
            destroy_surface(instance, surface, nullptr);
        if (destroy_instance)
            destroy_instance(instance, nullptr);
        dlclose(library);
        return false;
    }

    VkSurfaceCapabilitiesKHR capabilities {};
    get_surface_capabilities(physical_device, surface, &capabilities);
    warnln("SWAPCHAIN-TEST: capabilities: extent={}x{} (current {}), images {}..{}, formats {}",
        capabilities.minImageExtent.width, capabilities.minImageExtent.height,
        capabilities.currentExtent.width == UINT32_MAX ? -1 : static_cast<int>(capabilities.currentExtent.width),
        capabilities.minImageCount, capabilities.maxImageCount, 0);

    uint32_t format_count = 0;
    get_surface_formats(physical_device, surface, &format_count, nullptr);
    auto* formats = static_cast<VkSurfaceFormatKHR*>(__builtin_alloca(sizeof(VkSurfaceFormatKHR) * (format_count ? format_count : 1)));
    if (format_count > 0)
        get_surface_formats(physical_device, surface, &format_count, formats);

    VkSurfaceFormatKHR chosen_format {};
    chosen_format.format = VK_FORMAT_R8G8B8A8_UNORM;
    chosen_format.colorSpace = VK_COLOR_SPACE_SRGB_NONLINEAR_KHR;
    for (uint32_t index = 0; index < format_count; ++index) {
        if (formats[index].format == VK_FORMAT_R8G8B8A8_UNORM || formats[index].format == VK_FORMAT_B8G8R8A8_UNORM) {
            chosen_format = formats[index];
            break;
        }
    }
    warnln("SWAPCHAIN-TEST: выбран формат {} colorSpace={}", static_cast<int>(chosen_format.format), static_cast<int>(chosen_format.colorSpace));

    VkPresentModeKHR present_mode = VK_PRESENT_MODE_FIFO_KHR;
    if (get_surface_present_modes) {
        uint32_t mode_count = 0;
        get_surface_present_modes(physical_device, surface, &mode_count, nullptr);
        auto* modes = static_cast<VkPresentModeKHR*>(__builtin_alloca(sizeof(VkPresentModeKHR) * (mode_count ? mode_count : 1)));
        if (mode_count > 0) {
            get_surface_present_modes(physical_device, surface, &mode_count, modes);
            for (uint32_t index = 0; index < mode_count; ++index) {
                if (modes[index] == VK_PRESENT_MODE_MAILBOX_KHR) {
                    present_mode = VK_PRESENT_MODE_MAILBOX_KHR;
                    break;
                }
            }
        }
    }

    float priority = 1.0f;
    VkDeviceQueueCreateInfo queue_info {};
    queue_info.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
    queue_info.queueFamilyIndex = graphics_family;
    queue_info.queueCount = 1;
    queue_info.pQueuePriorities = &priority;
    char const* device_extensions[] = { "VK_KHR_swapchain" };
    VkDeviceCreateInfo device_info {};
    device_info.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
    device_info.queueCreateInfoCount = 1;
    device_info.pQueueCreateInfos = &queue_info;
    device_info.enabledExtensionCount = 1;
    device_info.ppEnabledExtensionNames = device_extensions;
    VkDevice device = VK_NULL_HANDLE;
    if (create_device(physical_device, &device_info, nullptr, &device) != VK_SUCCESS) {
        warnln("SWAPCHAIN-TEST: vkCreateDevice (swapchain) не удался");
        if (destroy_surface)
            destroy_surface(instance, surface, nullptr);
        if (destroy_instance)
            destroy_instance(instance, nullptr);
        dlclose(library);
        return false;
    }
    auto destroy_device = load_device<PFN_vkDestroyDevice>(device, get_device_proc, "vkDestroyDevice");

    auto get_swapchain_images = load_device<PFN_vkGetSwapchainImagesKHR>(device, get_device_proc, "vkGetSwapchainImagesKHR");
    auto create_swapchain = load_device<PFN_vkCreateSwapchainKHR>(device, get_device_proc, "vkCreateSwapchainKHR");
    auto destroy_swapchain = load_device<PFN_vkDestroySwapchainKHR>(device, get_device_proc, "vkDestroySwapchainKHR");
    auto acquire_next_image = load_device<PFN_vkAcquireNextImageKHR>(device, get_device_proc, "vkAcquireNextImageKHR");
    auto queue_present = load_device<PFN_vkQueuePresentKHR>(device, get_device_proc, "vkQueuePresentKHR");
    auto get_device_queue = load_device<PFN_vkGetDeviceQueue>(device, get_device_proc, "vkGetDeviceQueue");
    if (!create_swapchain || !acquire_next_image || !queue_present || !get_device_queue) {
        warnln("SWAPCHAIN-TEST: не хватает swapchain-функций");
        destroy_device(device, nullptr);
        if (destroy_surface)
            destroy_surface(instance, surface, nullptr);
        if (destroy_instance)
            destroy_instance(instance, nullptr);
        dlclose(library);
        return false;
    }

    VkQueue queue = VK_NULL_HANDLE;
    get_device_queue(device, graphics_family, 0, &queue);

    uint32_t image_count = capabilities.minImageCount + 1;
    if (capabilities.maxImageCount > 0 && image_count > capabilities.maxImageCount)
        image_count = capabilities.maxImageCount;

    auto extent = capabilities.currentExtent;
    if (extent.width == UINT32_MAX) {
        extent.width = capabilities.minImageExtent.width;
        extent.height = capabilities.minImageExtent.height;
    }

    VkSwapchainCreateInfoKHR swapchain_info {};
    swapchain_info.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;
    swapchain_info.surface = surface;
    swapchain_info.minImageCount = image_count;
    swapchain_info.imageFormat = chosen_format.format;
    swapchain_info.imageColorSpace = chosen_format.colorSpace;
    swapchain_info.imageExtent = extent;
    swapchain_info.imageArrayLayers = 1;
    swapchain_info.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    swapchain_info.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE;
    swapchain_info.preTransform = capabilities.currentTransform;
    swapchain_info.compositeAlpha = VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR;
    swapchain_info.presentMode = present_mode;
    swapchain_info.clipped = VK_TRUE;

    VkSwapchainKHR swapchain = VK_NULL_HANDLE;
    if (create_swapchain(device, &swapchain_info, nullptr, &swapchain) != VK_SUCCESS) {
        warnln("SWAPCHAIN-TEST: vkCreateSwapchainKHR не удался (extent {}x{})", extent.width, extent.height);
        destroy_device(device, nullptr);
        if (destroy_surface)
            destroy_surface(instance, surface, nullptr);
        if (destroy_instance)
            destroy_instance(instance, nullptr);
        dlclose(library);
        return false;
    }

    uint32_t actual_image_count = 0;
    get_swapchain_images(device, swapchain, &actual_image_count, nullptr);
    warnln("SWAPCHAIN-TEST: swapchain создан: {}x{}, images={}, presentMode={}", extent.width, extent.height, actual_image_count, static_cast<int>(present_mode));

    // Презентуем несколько кадров пустого swapchain, чтобы проверить сам путь present.
    auto started = MonotonicTime::now();
    uint32_t presented = 0;
    for (int frame = 0; frame < 10; ++frame) {
        uint32_t image_index = 0;
        auto acquire_result = acquire_next_image(device, swapchain, UINT64_MAX, VK_NULL_HANDLE, VK_NULL_HANDLE, &image_index);
        if (acquire_result != VK_SUCCESS && acquire_result != VK_SUBOPTIMAL_KHR) {
            warnln("SWAPCHAIN-TEST: acquire вернул {}", static_cast<int>(acquire_result));
            break;
        }
        VkPresentInfoKHR present_info {};
        present_info.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
        present_info.swapchainCount = 1;
        present_info.pSwapchains = &swapchain;
        present_info.pImageIndices = &image_index;
        auto present_result = queue_present(queue, &present_info);
        if (present_result != VK_SUCCESS && present_result != VK_SUBOPTIMAL_KHR) {
            warnln("SWAPCHAIN-TEST: present вернул {}", static_cast<int>(present_result));
            break;
        }
        presented += 1;
    }
    auto finished = MonotonicTime::now();
    warnln("SWAPCHAIN-TEST: презентовано {}/10 кадров за {} мкс", presented, static_cast<long long>((finished - started).to_microseconds()));

    if (destroy_swapchain)
        destroy_swapchain(device, swapchain, nullptr);
    destroy_device(device, nullptr);
    if (destroy_surface)
        destroy_surface(instance, surface, nullptr);
    if (destroy_instance)
        destroy_instance(instance, nullptr);
    dlclose(library);
    return presented > 0;
}

}
