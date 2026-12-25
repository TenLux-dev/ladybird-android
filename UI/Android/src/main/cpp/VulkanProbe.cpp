/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include "VulkanProbe.h"

#include <AK/Format.h>
#include <dlfcn.h>
#include <vulkan/vulkan.h>

namespace AndroidVulkanProbe {

namespace {

template<typename Function>
Function load(VkInstance instance, PFN_vkGetInstanceProcAddr get_proc, char const* name)
{
    if (!get_proc)
        return nullptr;
    return reinterpret_cast<Function>(get_proc(instance, name));
}

bool has_extension(PFN_vkEnumerateDeviceExtensionProperties enumerate, VkPhysicalDevice device, char const* wanted)
{
    // Перечисление расширений устройства: маленький запрос, чтобы понять, что доступно.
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

void run_once()
{
    static bool already_ran = false;
    if (already_ran)
        return;
    already_ran = true;

    // Загружаем Vulkan-загрузчик динамически: на части устройств libvulkan.so.1 может отсутствовать,
    // и жёсткая зависимость ломала бы запуск ради одного диагностического опроса.
    void* library = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
    if (!library)
        library = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!library) {
        warnln("VULKAN: загрузчик не найден ({})", dlerror());
        return;
    }

    auto get_instance_proc_address = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(library, "vkGetInstanceProcAddr"));
    if (!get_instance_proc_address) {
        warnln("VULKAN: vkGetInstanceProcAddr не найден");
        return;
    }

    auto create_instance = load<PFN_vkCreateInstance>(nullptr, get_instance_proc_address, "vkCreateInstance");
    if (!create_instance) {
        warnln("VULKAN: vkCreateInstance не найден");
        return;
    }

    VkApplicationInfo application_info {};
    application_info.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    application_info.pApplicationName = "Ladybird";
    application_info.applicationVersion = VK_MAKE_VERSION(0, 1, 6);
    application_info.pEngineName = "Ladybird";
    application_info.engineVersion = VK_MAKE_VERSION(0, 1, 6);
    application_info.apiVersion = VK_API_VERSION_1_1;

    VkInstanceCreateInfo instance_info {};
    instance_info.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    instance_info.pApplicationInfo = &application_info;

    VkInstance instance = VK_NULL_HANDLE;
    auto result = create_instance(&instance_info, nullptr, &instance);
    if (result != VK_SUCCESS) {
        warnln("VULKAN: vkCreateInstance вернул {}", static_cast<int>(result));
        return;
    }

    auto enumerate_devices = load<PFN_vkEnumeratePhysicalDevices>(instance, get_instance_proc_address, "vkEnumeratePhysicalDevices");
    auto get_device_properties = load<PFN_vkGetPhysicalDeviceProperties>(instance, get_instance_proc_address, "vkGetPhysicalDeviceProperties");
    auto get_queue_families = load<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(instance, get_instance_proc_address, "vkGetPhysicalDeviceQueueFamilyProperties");
    auto enumerate_device_extensions = load<PFN_vkEnumerateDeviceExtensionProperties>(instance, get_instance_proc_address, "vkEnumerateDeviceExtensionProperties");
    auto destroy_instance = load<PFN_vkDestroyInstance>(instance, get_instance_proc_address, "vkDestroyInstance");

    if (!enumerate_devices || !get_device_properties || !get_queue_families || !enumerate_device_extensions) {
        warnln("VULKAN: не удалось получить указатели на функции перечисления");
        if (destroy_instance)
            destroy_instance(instance, nullptr);
        return;
    }

    // Дальше работаем только с загруженными указателями.
    uint32_t device_count = 0;
    result = enumerate_devices(instance, &device_count, nullptr);
    if (result != VK_SUCCESS || device_count == 0) {
        warnln("VULKAN: устройств не найдено (result={})", static_cast<int>(result));
        if (destroy_instance)
            destroy_instance(instance, nullptr);
        return;
    }

    auto* devices = static_cast<VkPhysicalDevice*>(__builtin_alloca(sizeof(VkPhysicalDevice) * device_count));
    result = enumerate_devices(instance, &device_count, devices);
    if (result != VK_SUCCESS) {
        warnln("VULKAN: не удалось получить устройства (result={})", static_cast<int>(result));
        if (destroy_instance)
            destroy_instance(instance, nullptr);
        return;
    }

    warnln("VULKAN: устройств {}", device_count);

    for (uint32_t index = 0; index < device_count; ++index) {
        VkPhysicalDeviceProperties properties {};
        get_device_properties(devices[index], &properties);

        uint32_t family_count = 0;
        get_queue_families(devices[index], &family_count, nullptr);
        auto* families = static_cast<VkQueueFamilyProperties*>(__builtin_alloca(sizeof(VkQueueFamilyProperties) * (family_count == 0 ? 1 : family_count)));
        get_queue_families(devices[index], &family_count, families);

        uint32_t graphics_families = 0;
        for (uint32_t family = 0; family < family_count; ++family) {
            if (families[family].queueFlags & VK_QUEUE_GRAPHICS_BIT)
                ++graphics_families;
        }

        warnln("VULKAN: [{}] {} type={} api={}.{}.{} queues={} graphics={}", index, properties.deviceName,
            static_cast<int>(properties.deviceType),
            VK_VERSION_MAJOR(properties.apiVersion), VK_VERSION_MINOR(properties.apiVersion), VK_VERSION_PATCH(properties.apiVersion),
            family_count, graphics_families);

        struct RequiredExtension {
            char const* name;
            bool needed;
        };
        RequiredExtension extensions[] = {
            { "VK_KHR_external_memory_fd", true },
            { "VK_KHR_external_memory", true },
            { "VK_ANDROID_external_memory_android_hardware_buffer", true },
            { "VK_KHR_dedicated_allocation", true },
            { "VK_KHR_get_memory_requirements2", true },
            { "VK_EXT_queue_family_foreign", false },
            { "VK_KHR_sampler_ycbcr_conversion", false },
            { "VK_KHR_maintenance1", false },
            { "VK_KHR_bind_memory2", false },
            { "VK_KHR_image_format_list", false },
        };
        for (auto const& extension : extensions) {
            bool present = has_extension(enumerate_device_extensions, devices[index], extension.name);
            warnln("VULKAN:   {} = {}{}", extension.name, present ? "да" : "нет", present ? "" : (extension.needed ? " (нужно для GPU-пути)" : ""));
        }
    }

    if (destroy_instance)
        destroy_instance(instance, nullptr);
    dlclose(library);
}

}
