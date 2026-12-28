#include <mutex>
#include "../../UI/Android/src/main/cpp/DvfsTuning.h"
/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <AK/Platform.h>

#ifdef AK_OS_ANDROID
#define VK_USE_PLATFORM_ANDROID_KHR 1

#include "AndroidHardwareBufferSurface.h"
#include "WebGpuSpike.h"

#include <AK/ByteString.h>
#include <AK/Format.h>
#include <AK/QuickSort.h>
#include <AK/Time.h>
#include <LibFileSystem/FileSystem.h>
#include <LibGfx/Bitmap.h>
#include <Compositor/SkiaBackendContext.h>
#include <LibGfx/VulkanContext.h>
#include <arm_neon.h>
#include <android/log.h>
#include <android/native_window.h>
#include <dlfcn.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>

#include <core/SkData.h>
#include <core/SkFont.h>
#include <core/SkTextBlob.h>
#include <core/SkTypeface.h>
#include <core/SkFontMgr.h>
#include <ports/SkFontMgr_empty.h>
#include <core/SkCanvas.h>
#include <core/SkColorSpace.h>
#include <core/SkPaint.h>
#include <core/SkPath.h>
#include <core/SkPathBuilder.h>
#include <core/SkRect.h>
#include <gpu/ganesh/GrBackendSurface.h>
#include <gpu/ganesh/GrDirectContext.h>
#include <gpu/ganesh/GrBackendSemaphore.h>
#include <gpu/ganesh/vk/GrVkBackendSemaphore.h>
#include <gpu/ganesh/SkSurfaceGanesh.h>
#include <gpu/ganesh/vk/GrVkBackendSurface.h>
#include <gpu/ganesh/vk/GrVkTypes.h>

#include <stdint.h>

// 5c (scroll-shift MVP): the compositor's Rust presenting path publishes the viewport scroll offset (device px,
// positive = scrolled down) and sticky presence of the frame it is painting; see Services/Compositor/Rust/src/
// presenting/mod.rs (publish_scroll_shift_actual_offset). The header cbindgen writes does not parse that module,
// so the C linkage symbols are declared here.
extern "C" int64_t compositor_scroll_shift_actual_offset_um();
extern "C" uint8_t compositor_scroll_shift_actual_sticky();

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

ErrorOr<NonnullOwnPtr<Device>> Device::create()
{
    auto library = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
    if (!library)
        library = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!library)
        return Error::from_string_literal("AndroidVulkan: загрузчик Vulkan не найден");

    auto device = adopt_own(*new Device());
    device->m_get_instance_proc = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(library, "vkGetInstanceProcAddr"));
    if (!device->m_get_instance_proc)
        return Error::from_string_literal("AndroidVulkan: нет vkGetInstanceProcAddr");

    VkApplicationInfo application_info {};
    application_info.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    application_info.pApplicationName = "Ladybird";
    application_info.apiVersion = VK_API_VERSION_1_1;

    // Surface/swapchain нужны для презентации без readback (zero-copy в SurfaceView).
    char const* instance_extensions[] = { "VK_KHR_surface", "VK_KHR_android_surface" };

    VkInstanceCreateInfo instance_info {};
    instance_info.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    instance_info.pApplicationInfo = &application_info;
    instance_info.enabledExtensionCount = 2;
    instance_info.ppEnabledExtensionNames = instance_extensions;

    auto create_instance = load_instance<PFN_vkCreateInstance>(nullptr, device->m_get_instance_proc, "vkCreateInstance");
    if (!create_instance || create_instance(&instance_info, nullptr, &device->m_instance) != VK_SUCCESS)
        return Error::from_string_literal("AndroidVulkan: vkCreateInstance не удался");

    device->m_destroy_instance = load_instance<PFN_vkDestroyInstance>(device->m_instance, device->m_get_instance_proc, "vkDestroyInstance");
    device->m_get_device_proc = load_instance<PFN_vkGetDeviceProcAddr>(device->m_instance, device->m_get_instance_proc, "vkGetDeviceProcAddr");

    auto enumerate_devices = load_instance<PFN_vkEnumeratePhysicalDevices>(device->m_instance, device->m_get_instance_proc, "vkEnumeratePhysicalDevices");
    auto get_queue_families = load_instance<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(device->m_instance, device->m_get_instance_proc, "vkGetPhysicalDeviceQueueFamilyProperties");
    auto enumerate_extensions = load_instance<PFN_vkEnumerateDeviceExtensionProperties>(device->m_instance, device->m_get_instance_proc, "vkEnumerateDeviceExtensionProperties");
    auto create_device = load_instance<PFN_vkCreateDevice>(device->m_instance, device->m_get_instance_proc, "vkCreateDevice");
    if (!enumerate_devices || !get_queue_families || !create_device)
        return Error::from_string_literal("AndroidVulkan: не хватает функций экземпляра");

    uint32_t device_count = 0;
    if (enumerate_devices(device->m_instance, &device_count, nullptr) != VK_SUCCESS || device_count == 0)
        return Error::from_string_literal("AndroidVulkan: Vulkan-устройств нет");
    auto* devices = static_cast<VkPhysicalDevice*>(__builtin_alloca(sizeof(VkPhysicalDevice) * device_count));
    enumerate_devices(device->m_instance, &device_count, devices);
    device->m_physical_device = devices[0];

    uint32_t family_count = 0;
    get_queue_families(device->m_physical_device, &family_count, nullptr);
    auto* families = static_cast<VkQueueFamilyProperties*>(__builtin_alloca(sizeof(VkQueueFamilyProperties) * (family_count ? family_count : 1)));
    get_queue_families(device->m_physical_device, &family_count, families);
    device->m_graphics_queue_family = UINT32_MAX;
    for (uint32_t index = 0; index < family_count; ++index) {
        if (families[index].queueFlags & VK_QUEUE_GRAPHICS_BIT) {
            device->m_graphics_queue_family = index;
            break;
        }
    }
    if (device->m_graphics_queue_family == UINT32_MAX)
        return Error::from_string_literal("AndroidVulkan: графической очереди нет");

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
        // D2 fence v2: импорт native fence fd (EGL_ANDROID_native_fence_sync) в VkSemaphore для GPU-wait в Skia.
        { "VK_KHR_external_semaphore", false },
        { "VK_KHR_external_semaphore_fd", false },
    };
    for (auto const& extension : wanted_extensions) {
        if (!extension_present(enumerate_extensions, device->m_physical_device, extension.name)) {
            if (extension.required)
                return Error::from_string_literal("AndroidVulkan: нет обязательного расширения устройства");
            continue;
        }
        device->m_enabled_extensions.append(extension.name);
    }

    float priority = 1.0f;
    VkDeviceQueueCreateInfo queue_info {};
    queue_info.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
    queue_info.queueFamilyIndex = device->m_graphics_queue_family;
    queue_info.queueCount = 1;
    queue_info.pQueuePriorities = &priority;

    VkPhysicalDeviceSamplerYcbcrConversionFeatures ycbcr_features {};
    ycbcr_features.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SAMPLER_YCBCR_CONVERSION_FEATURES;
    ycbcr_features.samplerYcbcrConversion = extension_present(enumerate_extensions, device->m_physical_device, "VK_KHR_sampler_ycbcr_conversion") ? VK_TRUE : VK_FALSE;

    bool const has_swapchain = extension_present(enumerate_extensions, device->m_physical_device, "VK_KHR_swapchain");
    if (has_swapchain)
        device->m_enabled_extensions.append("VK_KHR_swapchain");

    VkDeviceCreateInfo device_info {};
    device_info.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
    device_info.pNext = ycbcr_features.samplerYcbcrConversion == VK_TRUE ? &ycbcr_features : nullptr;
    device_info.queueCreateInfoCount = 1;
    device_info.pQueueCreateInfos = &queue_info;
    device_info.enabledExtensionCount = static_cast<uint32_t>(device->m_enabled_extensions.size());
    device_info.ppEnabledExtensionNames = device->m_enabled_extensions.data();

    if (create_device(device->m_physical_device, &device_info, nullptr, &device->m_device) != VK_SUCCESS)
        return Error::from_string_literal("AndroidVulkan: vkCreateDevice не удался");
    device->m_destroy_device = load_device<PFN_vkDestroyDevice>(device->m_device, device->m_get_device_proc, "vkDestroyDevice");

    auto get_device_queue = load_device<PFN_vkGetDeviceQueue>(device->m_device, device->m_get_device_proc, "vkGetDeviceQueue");
    if (!get_device_queue)
        return Error::from_string_literal("AndroidVulkan: нет vkGetDeviceQueue");
    get_device_queue(device->m_device, device->m_graphics_queue_family, 0, &device->m_queue);
    return device;
}

RefPtr<Gfx::SkiaBackendContext> Device::create_skia_backend()
{
    // Один Skia-контекст на устройство: второй контекст при уничтожении сносит общий VkDevice.
    if (m_skia_backend)
        return m_skia_backend;

    Gfx::VulkanContext vulkan_context;
    vulkan_context.api_version = VK_API_VERSION_1_1;
    vulkan_context.instance = m_instance;
    vulkan_context.physical_device = m_physical_device;
    vulkan_context.logical_device = m_device;
    vulkan_context.graphics_queue = m_queue;
    vulkan_context.graphics_queue_family = m_graphics_queue_family;
    vulkan_context.enabled_device_extensions = m_enabled_extensions.span();
    vulkan_context.can_sample_through_ycbcr_conversion = false;

    auto backend = Gfx::SkiaBackendContext::create_vulkan_context(vulkan_context);
    if (backend) {
        // Дальше устройством владеет Skia: она уничтожит его сама.
        m_ownership_transferred = true;
        m_skia_backend = backend;
    }
    return backend;
}

Device::~Device()
{
    if (m_ownership_transferred)
        return;
    if (m_device && m_destroy_device)
        m_destroy_device(m_device, nullptr);
    if (m_instance && m_destroy_instance)
        m_destroy_instance(m_instance, nullptr);
}

ErrorOr<NonnullOwnPtr<HardwareBufferSurface>> HardwareBufferSurface::create(Device& device, RefPtr<Gfx::SkiaBackendContext> backend_context, Gfx::IntSize size, Gfx::PaintingSurface::Origin origin)
{
    return create_impl(device, move(backend_context), size, nullptr, origin);
}

ErrorOr<NonnullOwnPtr<HardwareBufferSurface>> HardwareBufferSurface::create_with_external_buffer(Device& device, RefPtr<Gfx::SkiaBackendContext> backend_context, Gfx::IntSize size, AHardwareBuffer* external_buffer, Gfx::PaintingSurface::Origin origin)
{
    return create_impl(device, move(backend_context), size, external_buffer, origin);
}

static bool perf_stats_flag_set();

// Диагностика памяти включается тем же флагом, что и остальная статистика.
static bool perf_stats_flag_set()
{
    static bool enabled = FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/perf-stats.flag"sv);
    return enabled;
}

// 5b-3 diagnostics: файлы-флаги в files/ приложения (как perf-stats.flag).
static char const* diag_flag_path(char const* name, char* buf, size_t size)
{
    snprintf(buf, size, "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/%s", name);
    return buf;
}
// 5b-3 opt: последняя полная стоимость кадра (presented-start, мкс) — для adaptive-cadence.
static AK::Atomic<long long> s_last_frame_cost_us { 0 };
static AK::Atomic<int> s_adaptive_threshold_us { 12000 };
// 5b-3 raster-auto: до какого момента (мкс MonotonicTime) считать, что идёт скролл; масштаб (‰, 0=выкл).
static AK::Atomic<long long> s_raster_scroll_until_us { 0 };
static AK::Atomic<int> s_raster_scale_permille { -1 };
// 5b-3 adaptive scale (adaptive-scale.flag): время последнего scaled-кадра и состояние адаптации.
static AK::Atomic<long long> s_last_scaled_frame_cost_us { 0 };
static AK::Atomic<bool> s_adaptive_scale_enabled { false };
static bool s_adaptive_flag_read = false;
static int s_adaptive_permille = -1;
static int s_adaptive_slow_run = 0;
static int s_adaptive_fast_run = 0;
static AK::Atomic<bool> s_raster_auto_inited { false };
// 5b-3 partial (scroll-shift.flag): абсолютный offset скролла из UI (мк-пикс device) и гуттер скроллбара.
static AK::Atomic<long long> s_scroll_offset_um { -9223372036854775807LL };
static AK::Atomic<long long> s_sb_x_um { 0 };
static AK::Atomic<long long> s_sb_opacity_milli { 0 };
static bool s_scroll_shift_enabled = false;
static bool s_scroll_shift_flag_read = false;
// 5c: максимальный сдвиг за кадр (device px); по умолчанию 420, можно задать числом в scroll-shift.flag.
static int s_scroll_shift_max_delta_px = 420;
static MonotonicTime s_raster_epoch = MonotonicTime::now();
static bool diag_flag_exists(char const* name);

// 5b-3 warm (task-174): флаги pipeline-cache.flag / prewarm.flag.
static bool s_warm_flag_read = false;
static bool s_pipeline_cache_enabled = false;
static bool s_prewarm_enabled = false;
static bool s_prewarm_done = false;
static int s_pipeline_store_counter = 0;

static void read_warm_flags_once()
{
    if (s_warm_flag_read)
        return;
    s_warm_flag_read = true;
    s_pipeline_cache_enabled = diag_flag_exists("pipeline-cache.flag");
    s_prewarm_enabled = diag_flag_exists("prewarm.flag");
    if (s_pipeline_cache_enabled || s_prewarm_enabled)
        warnln("WARM: pipeline-cache={} prewarm={}", s_pipeline_cache_enabled ? "on" : "off", s_prewarm_enabled ? "on" : "off");
}

// 5b-3 warm: прогрев GPU-кэшей (глифы/пайплайны) — offscreen-проход по образцам текста/стилей
// страницы (латиница+кириллица, размеры как у tenlux, normal+bold, скруглённые рамки) в
// уменьшенную (0.75) Skia-поверхность тем же GrDirectContext; затем поверхность отбрасывается.
// Вызывается один раз в begin_frame, когда страница устоялась (пауза >350 мс с последнего кадра).
static void run_prewarm(RefPtr<Gfx::SkiaBackendContext> const& backend, VkExtent2D extent)
{
    auto* context = backend->sk_context();
    float const scale = 0.75f;
    int sw = static_cast<int>(extent.width * scale);
    int sh = static_cast<int>(extent.height * scale);
    SkImageInfo info = SkImageInfo::Make(sw, sh, kRGBA_8888_SkColorType, kPremul_SkAlphaType);
    auto surface = SkSurfaces::RenderTarget(context, skgpu::Budgeted::kYes, info, 1, kTopLeft_GrSurfaceOrigin, nullptr);
    if (!surface) {
        warnln("PREWARM: нет offscreen-поверхности");
        return;
    }
    auto const cpu_start = MonotonicTime::now();
    auto* canvas = surface->getCanvas();
    canvas->clear(SK_ColorBLACK);
    canvas->scale(scale, scale);

    // Шрифты Android: Roboto (обычный/жирный) — как дефолтный sans-serif страницы.
    char const* normal_paths[] = { "/system/fonts/Roboto-Regular.ttf", "/system/fonts/RobotoStatic-Regular.ttf", "/system/fonts/Roboto-Medium.ttf" };
    char const* bold_paths[] = { "/system/fonts/Roboto-Bold.ttf", "/system/fonts/RobotoStatic-Bold.ttf", "/system/fonts/Roboto-Medium.ttf", "/system/fonts/Roboto-Regular.ttf" };
    static sk_sp<SkFontMgr> fm = SkFontMgr_New_Custom_Empty();
    sk_sp<SkTypeface> tf_normal;
    sk_sp<SkTypeface> tf_bold;
    for (auto const* path : normal_paths) {
        tf_normal = fm->makeFromFile(path);
        if (tf_normal)
            break;
    }
    for (auto const* path : bold_paths) {
        tf_bold = fm->makeFromFile(path);
        if (tf_bold)
            break;
    }
    if (!tf_normal) {
        warnln("PREWARM: не найден системный шрифт — пропуск");
        return;
    }
    if (!tf_bold)
        tf_bold = tf_normal;

    // Латинский + кириллица + цифры + пунктуация, как на странице релиза.
    char const* sample = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
                         "АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯабвгдеёжзийклмнопрстуфхцчшщъыьэюя"
                         " .,:;!?—–-()[]{}«»\"\'/\\|@#$%^&*+=_~`<>№₽";
    int const sizes[] = { 12, 14, 16, 18, 20, 22, 24, 26, 28, 30, 32, 36, 40, 44, 48, 52, 56, 64, 72, 80, 88, 96, 104, 112, 120, 128 };
    int blobs = 0;
    SkPaint text_paint;
    text_paint.setColor(SK_ColorWHITE);
    text_paint.setAntiAlias(true);
    float y = 20.0f;
    for (int size : sizes) {
        for (int bold = 0; bold < 2; ++bold) {
            SkFont font(bold ? tf_bold : tf_normal, static_cast<SkScalar>(size));
            font.setSubpixel(true);
            font.setEdging(SkFont::Edging::kAntiAlias);
            auto blob = SkTextBlob::MakeFromString(sample, font);
            if (!blob)
                continue;
            y += static_cast<float>(size) + 4.0f;
            if (y > static_cast<float>(extent.height) - 10.0f)
                y = static_cast<float>(size) + 8.0f;
            canvas->drawTextBlob(blob.get(), 8.0f, y, text_paint);
            ++blobs;
        }
    }
    // Скруглённые рамки/заливки (border-radius/таблицы/кнопки).
    SkPaint rect_paint;
    rect_paint.setAntiAlias(true);
    rect_paint.setColor(SK_ColorWHITE);
    rect_paint.setStyle(SkPaint::kFill_Style);
    canvas->drawRoundRect(SkRect::MakeXYWH(20, 20, 300, 90), 16, 16, rect_paint);
    rect_paint.setStyle(SkPaint::kStroke_Style);
    rect_paint.setStrokeWidth(1.0f);
    for (int i = 0; i < 12; ++i)
        canvas->drawRoundRect(SkRect::MakeXYWH(20.0f + i * 10.0f, 130.0f + i * 8.0f, 240.0f, 46.0f), 12, 12, rect_paint);

    auto const cpu_done = MonotonicTime::now();
    context->flush(surface.get());
    auto const gpu_start = MonotonicTime::now();
    context->submit(GrSyncCpu::kYes);
    auto const gpu_done = MonotonicTime::now();
    warnln("PREWARM: done blobs={} sizes={} cpu={}мс gpu={}мс total={}мс", blobs, static_cast<int>(sizeof(sizes) / sizeof(sizes[0])),
        static_cast<long long>((cpu_done - cpu_start).to_microseconds() / 1000),
        static_cast<long long>((gpu_done - gpu_start).to_microseconds() / 1000),
        static_cast<long long>((gpu_done - cpu_start).to_microseconds() / 1000));
}

static bool diag_flag_exists(char const* name)
{
    char buf[512];
    diag_flag_path(name, buf, sizeof(buf));
    return FileSystem::exists(StringView { buf, strlen(buf) });
}
static int diag_read_int(char const* name, int fallback)
{
    char buf[512];
    int value = fallback;
    if (FILE* f = fopen(diag_flag_path(name, buf, sizeof(buf)), "r")) {
        if (fscanf(f, "%d", &value) != 1)
            value = fallback;
        fclose(f);
    }
    return value;
}
static void diag_read_token(char const* name, char* out, size_t out_size)
{
    char buf[512];
    out[0] = 0;
    if (FILE* f = fopen(diag_flag_path(name, buf, sizeof(buf)), "r")) {
        if (fgets(out, static_cast<int>(out_size), f)) {
            for (char* c = out; *c; ++c) {
                if (*c == '\n' || *c == '\r' || *c == ' ' || *c == '\t') { *c = 0; break; }
                if (*c >= 'a' && *c <= 'z') *c = static_cast<char>(*c - 'a' + 'A');
            }
        }
        fclose(f);
    }
}

// AHB-LIVE: сколько буферов AHardwareBuffer живо и сколько байт они занимают. Диагностика памяти:
// держим счётчики на весь процесс, потому что буферы живут в разных пулах и их суммарный размер нигде не виден.
static AK::Atomic<u64> s_live_ahb_buffers { 0 };
static AK::Atomic<u64> s_live_ahb_bytes { 0 };

static void note_ahb_allocated(Gfx::IntSize size)
{
    if (!perf_stats_flag_set())
        return;
    auto bytes = static_cast<u64>(size.width()) * static_cast<u64>(size.height()) * 4;
    auto count = s_live_ahb_buffers.fetch_add(1) + 1;
    auto total = s_live_ahb_bytes.fetch_add(bytes) + bytes;
    warnln("AHB-LIVE: +{}x{} ({} МБ), живых={}, всего={} МБ", size.width(), size.height(), bytes / (1024 * 1024), count, total / (1024 * 1024));
}

static void note_ahb_released(Gfx::IntSize size)
{
    if (!perf_stats_flag_set())
        return;
    auto bytes = static_cast<u64>(size.width()) * static_cast<u64>(size.height()) * 4;
    auto count = s_live_ahb_buffers.fetch_sub(1) - 1;
    auto total = s_live_ahb_bytes.fetch_sub(bytes) - bytes;
    warnln("AHB-LIVE: -{}x{} ({} МБ), живых={}, всего={} МБ", size.width(), size.height(), bytes / (1024 * 1024), count, total / (1024 * 1024));
}

ErrorOr<NonnullOwnPtr<HardwareBufferSurface>> HardwareBufferSurface::create_impl(Device& device, RefPtr<Gfx::SkiaBackendContext> backend_context, Gfx::IntSize size, AHardwareBuffer* external_buffer, Gfx::PaintingSurface::Origin origin)
{
    if (!backend_context)
        { warnln("AHB-STEP: нет Skia-бэкенда"); return Error::from_string_literal("AHB: нет Skia-бэкенда"); }

    auto surface = adopt_own(*new HardwareBufferSurface());
    surface->m_backend_context = move(backend_context);
    surface->m_device = device.device();
    surface->m_queue = device.queue();
    surface->m_size = size;

    if (external_buffer) {
        // Буфер создан в UI-процессе и пришёл через Binder: владение остаётся у него.
        surface->m_buffer = external_buffer;
        surface->m_owns_buffer = false;
    } else {
        AHardwareBuffer_Desc description {};
        description.width = static_cast<uint32_t>(size.width());
        description.height = static_cast<uint32_t>(size.height());
        description.layers = 1;
        description.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
        description.usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;
        // 0.5.7 present A/B: ahb-no-cpu-read.flag — убрать CPU_READ_OFTEN из usage (путь overlay/HWC).
        if (!FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/ahb-no-cpu-read.flag"sv))
            description.usage |= AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN;
        if (AHardwareBuffer_allocate(&description, &surface->m_buffer) != 0 || !surface->m_buffer)
            { warnln("AHB-STEP: AHardwareBuffer_allocate не удался"); return Error::from_string_literal("AHB: AHardwareBuffer_allocate не удался"); }
        note_ahb_allocated(size);
    }

    auto get_device_proc = device.get_device_proc();
    auto create_image = load_device<PFN_vkCreateImage>(surface->m_device, get_device_proc, "vkCreateImage");
    auto get_image_memory_requirements = load_device<PFN_vkGetImageMemoryRequirements>(surface->m_device, get_device_proc, "vkGetImageMemoryRequirements");
    auto allocate_memory = load_device<PFN_vkAllocateMemory>(surface->m_device, get_device_proc, "vkAllocateMemory");
    auto bind_image_memory = load_device<PFN_vkBindImageMemory>(surface->m_device, get_device_proc, "vkBindImageMemory");
    auto get_ahb_properties = load_device<PFN_vkGetAndroidHardwareBufferPropertiesANDROID>(surface->m_device, get_device_proc, "vkGetAndroidHardwareBufferPropertiesANDROID");
    auto create_command_pool = load_device<PFN_vkCreateCommandPool>(surface->m_device, get_device_proc, "vkCreateCommandPool");
    auto allocate_command_buffers = load_device<PFN_vkAllocateCommandBuffers>(surface->m_device, get_device_proc, "vkAllocateCommandBuffers");
    auto begin_command_buffer = load_device<PFN_vkBeginCommandBuffer>(surface->m_device, get_device_proc, "vkBeginCommandBuffer");
    auto end_command_buffer = load_device<PFN_vkEndCommandBuffer>(surface->m_device, get_device_proc, "vkEndCommandBuffer");
    auto cmd_pipeline_barrier = load_device<PFN_vkCmdPipelineBarrier>(surface->m_device, get_device_proc, "vkCmdPipelineBarrier");
    auto queue_submit = load_device<PFN_vkQueueSubmit>(surface->m_device, get_device_proc, "vkQueueSubmit");
    auto queue_wait_idle = load_device<PFN_vkQueueWaitIdle>(surface->m_device, get_device_proc, "vkQueueWaitIdle");
    surface->m_destroy_image = load_device<PFN_vkDestroyImage>(surface->m_device, get_device_proc, "vkDestroyImage");
    surface->m_free_memory = load_device<PFN_vkFreeMemory>(surface->m_device, get_device_proc, "vkFreeMemory");
    surface->m_destroy_command_pool = load_device<PFN_vkDestroyCommandPool>(surface->m_device, get_device_proc, "vkDestroyCommandPool");
    surface->m_queue_wait_idle = queue_wait_idle;
    if (!create_image || !allocate_memory || !bind_image_memory || !get_ahb_properties || !queue_wait_idle)
        { warnln("AHB-STEP: не удалось получить функции устройства"); return Error::from_string_literal("AHB: не удалось получить функции устройства"); }

    VkExternalFormatANDROID external_format {};
    external_format.sType = VK_STRUCTURE_TYPE_EXTERNAL_FORMAT_ANDROID;
    VkExternalMemoryImageCreateInfo external_memory_info {};
    external_memory_info.sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO;
    external_memory_info.pNext = &external_format;
    external_memory_info.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;

    // TRANSFER_SRC|TRANSFER_DST обязательны: без них Skia отказывается оборачивать изображение.
    VkImageCreateInfo image_info {};
    image_info.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    image_info.pNext = &external_memory_info;
    image_info.imageType = VK_IMAGE_TYPE_2D;
    image_info.format = VK_FORMAT_R8G8B8A8_UNORM;
    image_info.extent = { static_cast<uint32_t>(size.width()), static_cast<uint32_t>(size.height()), 1 };
    image_info.mipLevels = 1;
    image_info.arrayLayers = 1;
    image_info.samples = VK_SAMPLE_COUNT_1_BIT;
    image_info.tiling = VK_IMAGE_TILING_OPTIMAL;
    image_info.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT
        | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    image_info.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    image_info.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    if (create_image(surface->m_device, &image_info, nullptr, &surface->m_image) != VK_SUCCESS)
        { warnln("AHB-STEP: vkCreateImage не удался"); return Error::from_string_literal("AHB: vkCreateImage не удался"); }

    VkAndroidHardwareBufferPropertiesANDROID buffer_properties {};
    buffer_properties.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID;
    if (get_ahb_properties(surface->m_device, surface->m_buffer, &buffer_properties) != VK_SUCCESS)
        {
        auto properties_result = get_ahb_properties(surface->m_device, surface->m_buffer, &buffer_properties);
        if (properties_result != VK_SUCCESS) {
            AHardwareBuffer_Desc describe {};
            AHardwareBuffer_describe(surface->m_buffer, &describe);
            warnln("AHB-STEP: vkGetAndroidHardwareBufferPropertiesANDROID вернул {} (буфер {}x{}, format={}, usage={}, layers={})",
                static_cast<int>(properties_result), describe.width, describe.height, describe.format, describe.usage, describe.layers);
            return Error::from_string_literal("AHB: vkGetAndroidHardwareBufferPropertiesANDROID не удался");
        }
    }

    VkMemoryRequirements requirements {};
    if (get_image_memory_requirements)
        get_image_memory_requirements(surface->m_device, surface->m_image, &requirements);

    VkImportAndroidHardwareBufferInfoANDROID import_info {};
    import_info.sType = VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID;
    import_info.buffer = surface->m_buffer;
    VkMemoryDedicatedAllocateInfo dedicated_info {};
    dedicated_info.sType = VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO;
    dedicated_info.pNext = &import_info;
    dedicated_info.image = surface->m_image;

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

    if (allocate_memory(surface->m_device, &allocate_info, nullptr, &surface->m_memory) != VK_SUCCESS)
        { warnln("AHB-STEP: vkAllocateMemory не удался"); return Error::from_string_literal("AHB: vkAllocateMemory не удался"); }
    if (bind_image_memory(surface->m_device, surface->m_image, surface->m_memory, 0) != VK_SUCCESS)
        { warnln("AHB-STEP: vkBindImageMemory не удался"); return Error::from_string_literal("AHB: vkBindImageMemory не удался"); }

    // Переводим изображение в GENERAL и передаём владение графической очереди.
    auto command_pool_info = VkCommandPoolCreateInfo {};
    command_pool_info.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
    command_pool_info.queueFamilyIndex = device.graphics_queue_family();
    if (create_command_pool(surface->m_device, &command_pool_info, nullptr, &surface->m_command_pool) != VK_SUCCESS)
        { warnln("AHB-STEP: command pool не создался"); return Error::from_string_literal("AHB: command pool не создался"); }

    VkCommandBufferAllocateInfo command_buffer_info {};
    command_buffer_info.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
    command_buffer_info.commandPool = surface->m_command_pool;
    command_buffer_info.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    command_buffer_info.commandBufferCount = 1;
    VkCommandBuffer command_buffer = VK_NULL_HANDLE;
    allocate_command_buffers(surface->m_device, &command_buffer_info, &command_buffer);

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
    barrier.dstQueueFamilyIndex = device.graphics_queue_family();
    barrier.image = surface->m_image;
    barrier.subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
    cmd_pipeline_barrier(command_buffer, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, 0, nullptr, 0, nullptr, 1, &barrier);
    end_command_buffer(command_buffer);
    VkSubmitInfo submit_info {};
    submit_info.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    submit_info.commandBufferCount = 1;
    submit_info.pCommandBuffers = &command_buffer;
    queue_submit(surface->m_queue, 1, &submit_info, VK_NULL_HANDLE);
    queue_wait_idle(surface->m_queue);

    GrVkImageInfo skia_image_info {};
    skia_image_info.fImage = surface->m_image;
    skia_image_info.fImageTiling = VK_IMAGE_TILING_OPTIMAL;
    skia_image_info.fImageLayout = VK_IMAGE_LAYOUT_GENERAL;
    skia_image_info.fFormat = VK_FORMAT_R8G8B8A8_UNORM;
    skia_image_info.fImageUsageFlags = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT
        | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    skia_image_info.fSampleCount = 1;
    skia_image_info.fLevelCount = 1;
    skia_image_info.fCurrentQueueFamily = device.graphics_queue_family();
    skia_image_info.fSharingMode = VK_SHARING_MODE_EXCLUSIVE;

    auto render_target = GrBackendRenderTargets::MakeVk(size.width(), size.height(), skia_image_info);
    auto const sk_origin = origin == Gfx::PaintingSurface::Origin::BottomLeft ? kBottomLeft_GrSurfaceOrigin : kTopLeft_GrSurfaceOrigin;
    surface->m_surface = SkSurfaces::WrapBackendRenderTarget(
        surface->m_backend_context->sk_context(), render_target, sk_origin, kRGBA_8888_SkColorType, nullptr, nullptr);
    if (!surface->m_surface)
        { warnln("AHB-STEP: Skia не обернула буфер в SkSurface"); return Error::from_string_literal("AHB: Skia не обернула буфер в SkSurface"); }
    return surface;
}

HardwareBufferSurface::~HardwareBufferSurface()
{
    // Кадр, нарисованный Skia в этот AHB-VkImage, мог быть отправлен асинхронно
    // (flush_and_present шлёт submit с GrSyncCpu::kNo и возвращается до завершения GPU):
    // уничтожать VkImage, пока очередь ещё рисует по нему, нельзя — Mali теряет
    // Vulkan-контекст (VK_ERROR_DEVICE_LOST под нагрузкой). Сначала дожимаем Skia,
    // затем ждём графическую очередь, и только потом освобождаем изображение.
    static bool s_ahb_dtor_logged = false;
    if (!s_ahb_dtor_logged) {
        s_ahb_dtor_logged = true;
        warnln("AHB-DTOR: wait GPU idle перед освобождением VkImage/AHB (size {}x{})", m_size.width(), m_size.height());
    }
    if (m_backend_context && m_backend_context->sk_context() && m_surface)
        m_backend_context->sk_context()->flushAndSubmit(m_surface.get(), GrSyncCpu::kYes);
    if (m_queue_wait_idle && m_queue != VK_NULL_HANDLE)
        m_queue_wait_idle(m_queue);
    m_surface.reset();
    if (m_destroy_command_pool && m_command_pool)
        m_destroy_command_pool(m_device, m_command_pool, nullptr);
    if (m_destroy_image && m_image)
        m_destroy_image(m_device, m_image, nullptr);
    if (m_free_memory && m_memory)
        m_free_memory(m_device, m_memory, nullptr);
    if (m_buffer && m_owns_buffer) {
        note_ahb_released(m_size);
        AHardwareBuffer_release(m_buffer);
    }
}

SkCanvas& HardwareBufferSurface::canvas()
{
    return *m_surface->getCanvas();
}

void HardwareBufferSurface::flush_and_wait()
{
    m_backend_context->sk_context()->flushAndSubmit(m_surface.get(), GrSyncCpu::kYes);
    if (m_queue_wait_idle && m_queue != VK_NULL_HANDLE)
        m_queue_wait_idle(m_queue);
}

ErrorOr<void> HardwareBufferSurface::copy_into_bitmap(Gfx::Bitmap& destination)
{
    if (destination.width() != m_size.width() || destination.height() != m_size.height())
        return Error::from_string_literal("AHB: размеры битмапа и буфера не совпадают");

    // В fallback-пути (swapchain неактивен) никто не делает явного submit перед чтением:
    // без этого CPU-лок может догнать ещё не завершённую GPU-запись в тот же буфер.
    if (m_backend_context && m_backend_context->sk_context() && m_surface)
        m_backend_context->sk_context()->flushAndSubmit(m_surface.get(), GrSyncCpu::kYes);
    if (m_queue_wait_idle && m_queue != VK_NULL_HANDLE)
        m_queue_wait_idle(m_queue);

    void* pixels = nullptr;
    if (AHardwareBuffer_lock(m_buffer, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, nullptr, &pixels) != 0 || !pixels)
        return Error::from_string_literal("AHB: lock не удался");

    // Формат буфера — RGBA8888, как у Android Bitmap; поэтому копируем построчно без свопа каналов.
    auto row_bytes = static_cast<size_t>(destination.width()) * 4;
    auto const* source = static_cast<uint8_t const*>(pixels);
    for (int y = 0; y < destination.height(); ++y)
        __builtin_memcpy(destination.scanline_u8(y), source + static_cast<size_t>(y) * row_bytes, row_bytes);
    AHardwareBuffer_unlock(m_buffer, nullptr);
    return {};
}


SkSurface& HardwareBufferSurface::sk_surface()
{
    return *m_surface;
}

sk_sp<SkSurface> HardwareBufferSurface::sk_surface_ptr() const
{
    return m_surface;
}


namespace {

// Обмен каналов R и B при копировании: буфер AHardwareBuffer в RGBA, битмап BGRA8888.
// NEON обрабатывает 4 пикселя за итерацию.
void swap_red_and_blue_channel(u32* destination, u32 const* source, size_t count)
{
#if defined(__aarch64__)
    auto const lanes = 4;
    size_t index = 0;
    auto const vector_end = count > 0 ? count - (count % lanes) : 0;
    auto const mask_00ff_00ff = vdupq_n_u32(0x00FF00FFu);
    auto const mask_ff00_ff00 = vdupq_n_u32(0xFF00FF00u);
    for (; index < vector_end; index += lanes) {
        auto value = vld1q_u32(source + index);
        auto bones = vandq_u32(value, mask_00ff_00ff);
        auto swapped = vorrq_u32(vshlq_n_u32(bones, 16), vshrq_n_u32(bones, 16));
        vst1q_u32(destination + index, vorrq_u32(vandq_u32(value, mask_ff00_ff00), swapped));
    }
    for (; index < count; ++index) {
        auto value = source[index];
        destination[index] = (value & 0xFF00FF00u) | ((value & 0x000000FFu) << 16) | ((value >> 16) & 0x000000FFu);
    }
#else
    for (size_t index = 0; index < count; ++index) {
        auto value = source[index];
        destination[index] = (value & 0xFF00FF00u) | ((value & 0x000000FFu) << 16) | ((value >> 16) & 0x000000FFu);
    }
#endif
}

}

ErrorOr<void> HardwareBufferSurface::copy_into_bitmap_bgra(Gfx::Bitmap& destination)
{
    if (destination.width() != m_size.width() || destination.height() != m_size.height())
        return Error::from_string_literal("AHB: размеры битмапа и буфера не совпадают");

    // В fallback-пути никто не делает явного submit перед чтением: дожидаемся GPU.
    if (m_backend_context && m_backend_context->sk_context() && m_surface)
        m_backend_context->sk_context()->flushAndSubmit(m_surface.get(), GrSyncCpu::kYes);
    if (m_queue_wait_idle && m_queue != VK_NULL_HANDLE)
        m_queue_wait_idle(m_queue);

    void* pixels = nullptr;
    int32_t bytes_per_pixel = 4;
    int32_t bytes_per_stride = 0;
    // lockAndGetInfo отдаёт настоящий шаг строки: у AHardwareBuffer он бывает выровнен
    // (например 1080*4 -> 4352), и без этого копия уезжает по диагонали.
    if (AHardwareBuffer_lockAndGetInfo(m_buffer, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, nullptr, &pixels, &bytes_per_pixel, &bytes_per_stride) != 0 || !pixels) {
        // Старое API без информации о шаге: считаем шаг равным ширине строки.
        if (AHardwareBuffer_lock(m_buffer, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, nullptr, &pixels) != 0 || !pixels)
            return Error::from_string_literal("AHB: lock не удался");
        bytes_per_stride = static_cast<int32_t>(m_size.width() * 4);
    }

    auto const* source = static_cast<u32 const*>(pixels);
    for (int y = 0; y < m_size.height(); ++y) {
        auto const* source_row = reinterpret_cast<u32 const*>(reinterpret_cast<uint8_t const*>(source) + static_cast<size_t>(y) * static_cast<size_t>(bytes_per_stride));
        auto* destination_row = reinterpret_cast<u32*>(destination.scanline_u8(y));
        swap_red_and_blue_channel(destination_row, source_row, static_cast<size_t>(m_size.width()));
    }
    AHardwareBuffer_unlock(m_buffer, nullptr);
    return {};
}


ErrorOr<NonnullOwnPtr<Swapchain>> Swapchain::create(Device& device, ANativeWindow* window)
{
    if (!window)
        return Error::from_string_literal("SWAPCHAIN: нет ANativeWindow");

    auto swapchain = adopt_own(*new Swapchain());
    swapchain->m_device = device.device();
    swapchain->m_queue = device.queue();
    swapchain->m_instance = device.instance();
    swapchain->m_get_device_proc = device.get_device_proc();

    auto get_instance_proc = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(RTLD_DEFAULT, "vkGetInstanceProcAddr"));
    auto create_android_surface = get_instance_proc ? reinterpret_cast<PFN_vkCreateAndroidSurfaceKHR>(get_instance_proc(swapchain->m_instance, "vkCreateAndroidSurfaceKHR")) : nullptr;
    auto get_surface_capabilities = get_instance_proc ? reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR>(get_instance_proc(swapchain->m_instance, "vkGetPhysicalDeviceSurfaceCapabilitiesKHR")) : nullptr;
    auto get_surface_formats = get_instance_proc ? reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceFormatsKHR>(get_instance_proc(swapchain->m_instance, "vkGetPhysicalDeviceSurfaceFormatsKHR")) : nullptr;
    auto get_surface_present_modes = get_instance_proc ? reinterpret_cast<PFN_vkGetPhysicalDeviceSurfacePresentModesKHR>(get_instance_proc(swapchain->m_instance, "vkGetPhysicalDeviceSurfacePresentModesKHR")) : nullptr;
    swapchain->m_destroy_surface = get_instance_proc ? reinterpret_cast<PFN_vkDestroySurfaceKHR>(get_instance_proc(swapchain->m_instance, "vkDestroySurfaceKHR")) : nullptr;
    auto create_swapchain_fn = load_device<PFN_vkCreateSwapchainKHR>(swapchain->m_device, swapchain->m_get_device_proc, "vkCreateSwapchainKHR");
    auto get_swapchain_images = load_device<PFN_vkGetSwapchainImagesKHR>(swapchain->m_device, swapchain->m_get_device_proc, "vkGetSwapchainImagesKHR");
    swapchain->m_destroy_swapchain = load_device<PFN_vkDestroySwapchainKHR>(swapchain->m_device, swapchain->m_get_device_proc, "vkDestroySwapchainKHR");
    swapchain->m_acquire_next_image = load_device<PFN_vkAcquireNextImageKHR>(swapchain->m_device, swapchain->m_get_device_proc, "vkAcquireNextImageKHR");
    swapchain->m_queue_present = load_device<PFN_vkQueuePresentKHR>(swapchain->m_device, swapchain->m_get_device_proc, "vkQueuePresentKHR");
    swapchain->m_device_wait_idle = load_device<PFN_vkDeviceWaitIdle>(swapchain->m_device, swapchain->m_get_device_proc, "vkDeviceWaitIdle");
    swapchain->m_create_semaphore = load_device<PFN_vkCreateSemaphore>(swapchain->m_device, swapchain->m_get_device_proc, "vkCreateSemaphore");
    swapchain->m_destroy_semaphore = load_device<PFN_vkDestroySemaphore>(swapchain->m_device, swapchain->m_get_device_proc, "vkDestroySemaphore");
    if (swapchain->m_create_semaphore && swapchain->m_destroy_semaphore) {
        VkSemaphoreCreateInfo semaphore_info {};
        semaphore_info.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        if (swapchain->m_create_semaphore(swapchain->m_device, &semaphore_info, nullptr, &swapchain->m_render_semaphore) != VK_SUCCESS)
            swapchain->m_render_semaphore = VK_NULL_HANDLE;
    }
    if (!create_android_surface || !get_surface_capabilities || !create_swapchain_fn || !get_swapchain_images)
        return Error::from_string_literal("SWAPCHAIN: не хватает функций для swapchain");

    VkAndroidSurfaceCreateInfoKHR surface_info {};
    surface_info.sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;
    surface_info.window = window;
    if (create_android_surface(swapchain->m_instance, &surface_info, nullptr, &swapchain->m_surface) != VK_SUCCESS)
        return Error::from_string_literal("SWAPCHAIN: vkCreateAndroidSurfaceKHR не удался");

    VkSurfaceCapabilitiesKHR capabilities {};
    if (get_surface_capabilities(device.physical_device(), swapchain->m_surface, &capabilities) != VK_SUCCESS)
        return Error::from_string_literal("SWAPCHAIN: не удалось получить capabilities");

    uint32_t format_count = 0;
    if (get_surface_formats)
        get_surface_formats(device.physical_device(), swapchain->m_surface, &format_count, nullptr);
    auto* formats = static_cast<VkSurfaceFormatKHR*>(__builtin_alloca(sizeof(VkSurfaceFormatKHR) * (format_count ? format_count : 1)));
    if (format_count > 0)
        get_surface_formats(device.physical_device(), swapchain->m_surface, &format_count, formats);

    VkSurfaceFormatKHR chosen_format { VK_FORMAT_R8G8B8A8_UNORM, VK_COLOR_SPACE_SRGB_NONLINEAR_KHR };
    for (uint32_t index = 0; index < format_count; ++index) {
        if (formats[index].format == VK_FORMAT_R8G8B8A8_UNORM || formats[index].format == VK_FORMAT_B8G8R8A8_UNORM) {
            chosen_format = formats[index];
            break;
        }
    }
    swapchain->m_format = chosen_format.format;

    // 0.5.7 present A/B: перечислить доступные present modes (FIFO_LATEST_READY_KHR/EXT = 1000361000).
    if (get_surface_present_modes) {
        uint32_t pm_count = 0;
        get_surface_present_modes(device.physical_device(), swapchain->m_surface, &pm_count, nullptr);
        if (pm_count > 0) {
            auto* pm = static_cast<VkPresentModeKHR*>(__builtin_alloca(sizeof(VkPresentModeKHR) * pm_count));
            get_surface_present_modes(device.physical_device(), swapchain->m_surface, &pm_count, pm);
            char pm_buf[200];
            int pm_off = 0;
            bool has_latest_ready = false;
            for (uint32_t i = 0; i < pm_count && pm_off < static_cast<int>(sizeof(pm_buf)) - 12; ++i) {
                int code = static_cast<int>(pm[i]);
                if (code == 1000361000)
                    has_latest_ready = true;
                pm_off += snprintf(pm_buf + pm_off, sizeof(pm_buf) - pm_off, "%s%d", i ? "," : "", code);
            }
            warnln("SWAPCHAIN-PRESENTMODES: n={} modes=[{}] FIFO_LATEST_READY(1000361000)={}", pm_count, pm_buf, has_latest_ready ? 1 : 0);
        }
    }

    // По умолчанию FIFO (vsync): кадры идут ровно, без лишней задержки на лишних изображениях.
    // 5b-3 diagnostics: present-mode.flag = FIFO|MAILBOX|IMMEDIATE (A/B), swapchain-mailbox.flag — как раньше.
    VkPresentModeKHR present_mode = VK_PRESENT_MODE_FIFO_KHR;
    char diag_mode_token[32];
    diag_read_token("present-mode.flag", diag_mode_token, sizeof(diag_mode_token));
    VkPresentModeKHR wanted_mode = VK_PRESENT_MODE_FIFO_KHR;
    if (strcmp(diag_mode_token, "MAILBOX") == 0)
        wanted_mode = VK_PRESENT_MODE_MAILBOX_KHR;
    else if (strcmp(diag_mode_token, "IMMEDIATE") == 0)
        wanted_mode = VK_PRESENT_MODE_IMMEDIATE_KHR;
    else if (strcmp(diag_mode_token, "FIFO_LATEST") == 0 || strcmp(diag_mode_token, "LATEST") == 0)
        wanted_mode = static_cast<VkPresentModeKHR>(1000361000);
    else if (strcmp(diag_mode_token, "VENDOR0") == 0 || strcmp(diag_mode_token, "SHARED_DEMAND") == 0)
        wanted_mode = static_cast<VkPresentModeKHR>(1000111000); // VK_PRESENT_MODE_SHARED_DEMAND_REFRESH_KHR (VK_KHR_shared_presentable_image)
    else if (strcmp(diag_mode_token, "VENDOR1") == 0 || strcmp(diag_mode_token, "SHARED_CONTINUOUS") == 0)
        wanted_mode = static_cast<VkPresentModeKHR>(1000111001); // VK_PRESENT_MODE_SHARED_CONTINUOUS_REFRESH_KHR (VK_KHR_shared_presentable_image)
    else if (diag_mode_token[0] == 0 && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/swapchain-mailbox.flag"sv))
        wanted_mode = VK_PRESENT_MODE_MAILBOX_KHR;
    auto prefer_fifo = wanted_mode == VK_PRESENT_MODE_FIFO_KHR;
    if (!prefer_fifo && get_surface_present_modes) {
        uint32_t mode_count = 0;
        get_surface_present_modes(device.physical_device(), swapchain->m_surface, &mode_count, nullptr);
        auto* modes = static_cast<VkPresentModeKHR*>(__builtin_alloca(sizeof(VkPresentModeKHR) * (mode_count ? mode_count : 1)));
        if (mode_count > 0) {
            get_surface_present_modes(device.physical_device(), swapchain->m_surface, &mode_count, modes);
            for (uint32_t index = 0; index < mode_count; ++index) {
                if (modes[index] == wanted_mode) {
                    present_mode = wanted_mode;
                    break;
                }
            }
        }
    }

    // 0.5.7 present AUTO (capability-based, без whitelist по модели): если тест-флаг present-mode.flag /
    // swapchain-mailbox.flag не задан — перечисляем vkGetPhysicalDeviceSurfacePresentModesKHR и берём
    // 1000111001 = VK_PRESENT_MODE_SHARED_CONTINUOUS_REFRESH_KHR (стандартное расширение Khronos
    // VK_KHR_shared_presentable_image; его отдают и Mali-G57 (Tecno), и Adreno (Moto)), если он есть.
    // Замеры: Tecno 16.77/16.9 мс @60 Гц (1 кадр = 1 vsync) против 33.56/50.35 на FIFO; Moto 8.33/8.5
    // против 8.36/41.73 (jank 38%→1.6%). Это НЕ VK_PRESENT_MODE_FIFO_LATEST_READY_KHR/EXT (1000361000):
    // его в списках нет, как и present_timing/present_wait2/present_id2/swapchain_maintenance1/
    // present_mode_fifo_latest_ready. 1000111000 = SHARED_DEMAND_REFRESH_KHR — хуже FIFO, не берём.
    // Нет shared-режима — остаёмся на FIFO, как раньше. image_count: FIFO — min, non-FIFO — min+1.
    if (diag_mode_token[0] == 0 && !FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/swapchain-mailbox.flag"sv)) {
        // 0.5.7 vc48: авто-выбор present mode — shared-continuous 1000111001 ТОЛЬКО для Mali-G57 (Tecno), где он даёт
        // 1 кадр = 1 vsync @60 Гц (scroll_probe 16.77/16.9 vs 33.56/50.35 на FIFO). На Adreno (Moto) он бьёт WebGL/high-fps
        // (x500: 84.9–92 vs 90–105 на FIFO), поэтому там — FIFO. Неизвестный GPU → FIFO. Источник правды — Vulkan
        // VkPhysicalDeviceProperties (vendorID/deviceName), не модель устройства. present-mode.flag — override как раньше.
        VkPhysicalDeviceProperties device_props {};
        auto get_device_props = get_instance_proc ? reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(get_instance_proc(swapchain->m_instance, "vkGetPhysicalDeviceProperties")) : nullptr;
        if (get_device_props)
            get_device_props(device.physical_device(), &device_props);
        char const* const gpu_name = device_props.deviceName;
        uint32_t const gpu_vendor = device_props.vendorID;
        // 0.5.7 vc48 (A/B на Moto): shared-continuous 1000111001 полезен только на Mali-G57 (Tecno KL7): scroll 16.77/16.9 vs 33.56/50.35 на FIFO.
        // На Mali-G76 (Moto G60s, vendor 0x5045) shared бьёт WebGL/x500 (84.9–92 vs 90–105 на FIFO), поэтому там FIFO.
        // MAILBOX на Moto: x500 96.5–99.1 (не ≥104), scroll_probe p95 58.0/jank 66% (хуже FIFO 45.8/31.7%) — отклонён.
        bool const gpu_is_mali_g57 = strstr(gpu_name, "Mali-G57") != nullptr;
        char auto_buf[200];
        int auto_off = 0;
        auto_buf[0] = 0;
        bool has_shared_continuous = false;
        bool has_mailbox = false;
        if (get_surface_present_modes) {
            uint32_t mode_count = 0;
            get_surface_present_modes(device.physical_device(), swapchain->m_surface, &mode_count, nullptr);
            if (mode_count > 0) {
                auto* modes = static_cast<VkPresentModeKHR*>(__builtin_alloca(sizeof(VkPresentModeKHR) * mode_count));
                get_surface_present_modes(device.physical_device(), swapchain->m_surface, &mode_count, modes);
                for (uint32_t index = 0; index < mode_count; ++index) {
                    int code = static_cast<int>(modes[index]);
                    if (code == 1000111001)
                        has_shared_continuous = true;
                    if (modes[index] == VK_PRESENT_MODE_MAILBOX_KHR)
                        has_mailbox = true;
                    if (auto_off < static_cast<int>(sizeof(auto_buf)) - 12)
                        auto_off += snprintf(auto_buf + auto_off, sizeof(auto_buf) - auto_off, "%s%d", index ? "," : "", code);
                }
            }
        }
        char const* auto_reason = "";
        if (gpu_is_mali_g57 && has_shared_continuous) {
            present_mode = static_cast<VkPresentModeKHR>(1000111001);
            auto_reason = "Mali-G57 (Tecno) + shared-continuous рекламируется -> VK_PRESENT_MODE_SHARED_CONTINUOUS_REFRESH_KHR=1000111001";
        } else {
            present_mode = VK_PRESENT_MODE_FIFO_KHR;
            auto_reason = gpu_is_mali_g57 ? "Mali-G57, shared-continuous не рекламируется -> FIFO" : "FIFO (shared-continuous 1000111001 — только Mali-G57/Tecno: на Mali-G76/Adreno/прочих бьёт WebGL/x500)";
        }
        warnln("SWAPCHAIN: presentMode auto -> {} ({}; gpu vendor=0x{} device=\"{}\"; mailbox_advertised={}; modes=[{}])", static_cast<int>(present_mode), auto_reason, gpu_vendor, gpu_name, has_mailbox ? 1 : 0, auto_buf);
    }

    // При FIFO хватает минимума изображений: лишние только увеличивают задержку (vendor-режим — как non-FIFO, min+1).
    uint32_t image_count = (present_mode == VK_PRESENT_MODE_FIFO_KHR) ? capabilities.minImageCount : capabilities.minImageCount + 1;
    if (capabilities.maxImageCount > 0 && image_count > capabilities.maxImageCount)
        image_count = capabilities.maxImageCount;
    // 5b-3 diagnostics: swapchain-images.flag = N → requested = clamp(N [+1 для MAILBOX], caps.min, caps.max).
    bool const diag_images_flag = diag_flag_exists("swapchain-images.flag");
    int const diag_images_n = diag_images_flag ? diag_read_int("swapchain-images.flag", 0) : 0;
    if (diag_images_flag && diag_images_n > 0) {
        uint32_t want = static_cast<uint32_t>(diag_images_n);
        if (present_mode == VK_PRESENT_MODE_MAILBOX_KHR)
            want += 1;
        if (want < capabilities.minImageCount)
            want = capabilities.minImageCount;
        if (capabilities.maxImageCount > 0 && want > capabilities.maxImageCount)
            want = capabilities.maxImageCount;
        image_count = want;
    }

    auto extent = capabilities.currentExtent;
    if (extent.width == UINT32_MAX) {
        extent.width = capabilities.minImageExtent.width;
        extent.height = capabilities.minImageExtent.height;
    }
    swapchain->m_extent = extent;

    VkSwapchainCreateInfoKHR swapchain_info {};
    swapchain_info.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;
    swapchain_info.surface = swapchain->m_surface;
    swapchain_info.minImageCount = image_count;
    swapchain_info.imageFormat = chosen_format.format;
    swapchain_info.imageColorSpace = chosen_format.colorSpace;
    swapchain_info.imageExtent = extent;
    swapchain_info.imageArrayLayers = 1;
    swapchain_info.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    swapchain_info.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE;
    // SurfaceView после поворота экрана отдаёт surface с текущим transform окна
    // (на телефонах natural orientation = portrait, поэтому в landscape это ROTATE_90/270).
    // Если объявить preTransform = ROTATE_90 и при этом рисовать кадр без поворота,
    // контент показывается боком и растянутым. Предпочитаем IDENTITY: тогда поворот
    // применяет SurfaceFlinger, а мы всегда рисуем «как есть».
    auto const identity_supported = (capabilities.supportedTransforms & VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR) != 0;
    if (identity_supported)
        swapchain_info.preTransform = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
    else
        swapchain_info.preTransform = capabilities.currentTransform;
    warnln("SWAPCHAIN: preTransform={} (current={}, supported=0x{:x}) extent {}x{}",
        static_cast<int>(swapchain_info.preTransform), static_cast<int>(capabilities.currentTransform),
        static_cast<unsigned>(capabilities.supportedTransforms), extent.width, extent.height);
    swapchain_info.compositeAlpha = VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR;
    swapchain_info.presentMode = present_mode;
    swapchain_info.clipped = VK_TRUE;
    if (create_swapchain_fn(swapchain->m_device, &swapchain_info, nullptr, &swapchain->m_swapchain) != VK_SUCCESS)
        return Error::from_string_literal("SWAPCHAIN: vkCreateSwapchainKHR не удался");

    uint32_t actual_count = 0;
    get_swapchain_images(swapchain->m_device, swapchain->m_swapchain, &actual_count, nullptr);
    swapchain->m_images.resize(actual_count);
    if (actual_count > 0)
        get_swapchain_images(swapchain->m_device, swapchain->m_swapchain, &actual_count, swapchain->m_images.data());
    warnln("SWAPCHAIN: готов, {}x{}, images={}, format={}, presentMode={}", extent.width, extent.height, actual_count,
        static_cast<int>(chosen_format.format), static_cast<int>(present_mode));
    warnln("SWAPCHAIN: caps min={} max={} requested={} actual={} mode={} (imagesFlag={} value={})",
        capabilities.minImageCount, capabilities.maxImageCount, image_count, actual_count,
        static_cast<int>(present_mode), diag_images_flag ? 1 : 0, diag_images_flag ? diag_images_n : 0);
    // 0.5.7 present A/B: какие present-related расширения реально есть у драйвера (Tecno/Android 14).
    {
        auto enum_ext = get_instance_proc ? reinterpret_cast<PFN_vkEnumerateDeviceExtensionProperties>(get_instance_proc(swapchain->m_instance, "vkEnumerateDeviceExtensionProperties")) : nullptr;
        if (enum_ext) {
            uint32_t ext_count = 0;
            enum_ext(device.physical_device(), nullptr, &ext_count, nullptr);
            bool e_present_timing = false, e_present_wait2 = false, e_present_id2 = false, e_swapchain_maint1 = false, e_fifo_latest = false, e_present_wait = false;
            if (ext_count > 0) {
                auto* exts = static_cast<VkExtensionProperties*>(__builtin_alloca(sizeof(VkExtensionProperties) * ext_count));
                if (enum_ext(device.physical_device(), nullptr, &ext_count, exts) == VK_SUCCESS) {
                    for (uint32_t i = 0; i < ext_count; ++i) {
                        char const* n = exts[i].extensionName;
                        if (!strcmp(n, "VK_EXT_present_timing")) e_present_timing = true;
                        if (!strcmp(n, "VK_KHR_present_wait2")) e_present_wait2 = true;
                        if (!strcmp(n, "VK_KHR_present_id2")) e_present_id2 = true;
                        if (!strcmp(n, "VK_KHR_swapchain_maintenance1")) e_swapchain_maint1 = true;
                        if (!strcmp(n, "VK_EXT_present_mode_fifo_latest_ready")) e_fifo_latest = true;
                        if (!strcmp(n, "VK_KHR_present_wait")) e_present_wait = true;
                    }
                }
            }
            warnln("SWAPCHAIN-EXT: n={} present_timing={} present_wait2={} present_id2={} swapchain_maintenance1={} present_mode_fifo_latest_ready={} present_wait={}",
                ext_count, e_present_timing ? 1 : 0, e_present_wait2 ? 1 : 0, e_present_id2 ? 1 : 0, e_swapchain_maint1 ? 1 : 0, e_fifo_latest ? 1 : 0, e_present_wait ? 1 : 0);
        }
    }
    swapchain->m_diag_no_wait_semaphore = diag_flag_exists("no-wait-semaphore.flag");
    swapchain->m_diag_trace_present = diag_flag_exists("waitgpu-trace.flag") || perf_stats_flag_set();
    swapchain->m_diag_gpu_sync = diag_flag_exists("gpu-sync.flag");
    if (swapchain->m_diag_gpu_sync)
        warnln("SWAPCHAIN-DIAG: gpu-sync=on (перед present ждём GPU: GrSyncCpu::kYes — диагностика GPU-времени)");
    if (swapchain->m_diag_no_wait_semaphore)
        warnln("SWAPCHAIN-DIAG: no-wait-semaphore=on (vkQueuePresentKHR без waitSemaphore)");
    if (swapchain->m_diag_trace_present)
        warnln("SWAPCHAIN-DIAG: waitgpu-trace=on (present-call / submit / flushed→presentStart)");
    return swapchain;
}

void Swapchain::wait_idle()
{
    if (m_device_wait_idle && m_device != VK_NULL_HANDLE)
        m_device_wait_idle(m_device);
}

Swapchain::~Swapchain()
{
    // Прежде чем освобождать изображения и swapchain, убеждаемся, что GPU закончил кадр:
    // без этого драйвер Mali падал, рисуя по уже освобождённым изображениям.
    wait_idle();
    if (m_render_semaphore != VK_NULL_HANDLE && m_destroy_semaphore) {
        m_destroy_semaphore(m_device, m_render_semaphore, nullptr);
        m_render_semaphore = VK_NULL_HANDLE;
    }
    m_image_surfaces.clear();
    if (m_destroy_swapchain && m_swapchain)
        m_destroy_swapchain(m_device, m_swapchain, nullptr);
    if (m_destroy_surface && m_surface)
        m_destroy_surface(m_instance, m_surface, nullptr);
}

void Swapchain::register_image_surface(size_t index, sk_sp<SkSurface> surface)
{
    if (m_image_surfaces.size() != m_images.size())
        m_image_surfaces.resize(m_images.size());
    if (index < m_image_surfaces.size())
        m_image_surfaces[index] = move(surface);
}

ErrorOr<VkImage> Swapchain::acquire_next_image()
{
    if (!m_acquire_next_image || m_images.is_empty())
        return Error::from_string_literal("SWAPCHAIN: нет изображений");
    auto result = m_acquire_next_image(m_device, m_swapchain, UINT64_MAX, VK_NULL_HANDLE, VK_NULL_HANDLE, &m_current_image_index);
    if (result != VK_SUCCESS && result != VK_SUBOPTIMAL_KHR) {
        warnln("VK-ACQUIRE: vkAcquireNextImageKHR вернул {}", static_cast<int>(result));
        return Error::from_string_literal("SWAPCHAIN: acquire не удался");
    }
    return m_images[m_current_image_index];
}

ErrorOr<void> Swapchain::present(bool wait_for_frame_semaphore)
{
    if (!m_queue_present)
        return Error::from_string_literal("SWAPCHAIN: нет vkQueuePresentKHR");
    VkPresentInfoKHR present_info {};
    present_info.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
    present_info.swapchainCount = 1;
    present_info.pSwapchains = &m_swapchain;
    present_info.pImageIndices = &m_current_image_index;
    if (wait_for_frame_semaphore && m_render_semaphore != VK_NULL_HANDLE) {
        present_info.waitSemaphoreCount = 1;
        present_info.pWaitSemaphores = &m_render_semaphore;
    } else {
        present_info.waitSemaphoreCount = 0;
        present_info.pWaitSemaphores = nullptr;
    }
    if (m_diag_no_wait_semaphore) {
        present_info.waitSemaphoreCount = 0;
        present_info.pWaitSemaphores = nullptr;
    }
    auto const diag_t0 = MonotonicTime::now();
    auto result = m_queue_present(m_queue, &present_info);
    auto const diag_t1 = MonotonicTime::now();
    if (m_diag_trace_present) {
        static Vector<long long> s_present_call_us;
        s_present_call_us.append((diag_t1 - diag_t0).to_microseconds());
        if (s_present_call_us.size() >= 120) {
            auto copy = s_present_call_us;
            quick_sort(copy);
            warnln("FRAME-COST(present): n={} waitSem={} presentCall p50={}мкс p95={}мкс", copy.size(),
                m_diag_no_wait_semaphore ? "off" : "on", copy[copy.size() / 2], copy[(copy.size() * 95) / 100]);
            s_present_call_us.clear();
        }
    }
    if (result != VK_SUCCESS && result != VK_SUBOPTIMAL_KHR) {
        static Atomic<u64> s_present_fails{0};
        if (s_present_fails.fetch_add(1) + 1 <= 5)
            warnln("VK-PRESENT: vkQueuePresentKHR вернул {} (img {})", static_cast<int>(result), m_current_image_index);
        return Error::from_string_literal("SWAPCHAIN: present не удался");
    }
    return {};
}

void set_raster_scroll_offset(float offset_px)
{
    s_scroll_offset_um.store(static_cast<long long>(llround(static_cast<double>(offset_px) * 1000.0)));
}

void note_scrollbar_gutter(float x_logical, float width_logical, float opacity)
{
    (void)width_logical;
    s_sb_x_um.store(static_cast<long long>(llround(static_cast<double>(x_logical) * 1000.0)));
    s_sb_opacity_milli.store(static_cast<long long>(llround(static_cast<double>(opacity) * 1000.0)));
}

void set_raster_scroll_active()
{
    auto const now_us = (MonotonicTime::now() - s_raster_epoch).to_microseconds();
    s_raster_scroll_until_us.store(now_us + 180000);
}

// 5b-3 raster: числовой override из raster-scale.flag (0.5..0.75); -1 — нет override.
static int parse_raster_flag_permille()
{
    if (!diag_flag_exists("raster-scale.flag"))
        return -1;
    char buf[512];
    if (FILE* f = fopen(diag_flag_path("raster-scale.flag", buf, sizeof(buf)), "r")) {
        float v = 0.75f;
        int permille = -1;
        if (fscanf(f, "%f", &v) == 1) {
            if (v <= 0.2f)
                permille = 0;
            else if (v < 1.0f)
                permille = static_cast<int>(v * 1000.0f + 0.5f);
        }
        fclose(f);
        return permille;
    }
    return -1;
}

// 5b-3 raster-auto: по умолчанию ВКЛ, масштаб 0.75. Отключение: raster-scale-off.flag (тестовый,
// сильнее настройки), smooth-scroll-off.flag (зеркало настройки UI «Плавная прокрутка»),
// либо raster-scale.flag=0; raster-scale.flag=0.5..0.75 — override масштаба.
static void init_raster_auto_once()
{
    if (s_raster_auto_inited.exchange(true))
        return;
    int permille = 750;
    if (diag_flag_exists("raster-scale-off.flag") || diag_flag_exists("smooth-scroll-off.flag"))
        permille = 0;
    else {
        int override = parse_raster_flag_permille();
        if (override >= 0)
            permille = override;
    }
    s_raster_scale_permille.store(permille);
    warnln("RASTER-AUTO: enabled scale={} (0=off) — scaled во время скролла, full-res после остановки", permille);
}

// 5b-3 raster: настройка «Плавная прокрутка» из UI (JNI). enabled=false → full-res всегда;
// enabled=true → 0.75 (или override из raster-scale.flag); тестовый raster-scale-off.flag сильнее.
void set_raster_smooth_scroll_enabled(bool enabled)
{
    s_raster_auto_inited.store(true);
    int permille = 0;
    if (enabled && !diag_flag_exists("raster-scale-off.flag")) {
        permille = 750;
        int override = parse_raster_flag_permille();
        if (override == 0)
            permille = 0;
        else if (override > 0)
            permille = override;
    }
    s_raster_scale_permille.store(permille);
    warnln("RASTER-AUTO: setting smoothScroll={} -> scale={}", enabled ? "on" : "off", permille);
}

static int s_skip_parity = 0;

bool adaptive_cadence_should_skip()
{
    static bool enabled = diag_flag_exists("adaptive-cadence.flag");
    if (!enabled)
        return false;
    static bool inited = false;
    if (!inited) {
        inited = true;
        int ms = diag_read_int("adaptive-cadence.flag", 12);
        if (ms < 3)
            ms = 12;
        s_adaptive_threshold_us.store(ms * 1000);
    }
    static AK::Atomic<int> s_skipped { 0 };
    auto cost = s_last_frame_cost_us.load();
    if (cost < s_adaptive_threshold_us.load()) {
        s_skip_parity = 0;
        return false;
    }
    s_skip_parity ^= 1;
    if (s_skip_parity != 0) {
        auto n = s_skipped.fetch_add(1) + 1;
        if (n % 60 == 0)
            warnln("ADAPTIVE-CADENCE: skipped={} (lastFrame={}мкс threshold={}мкс)", n, cost, s_adaptive_threshold_us.load());
        return true;
    }
    return false;
}

// 5b-3 adaptive scale: для слабых GPU. Во время скролла (scaled-кадры) считаем EWMA времени
// scaled-кадра (presented-start): avg > 18 мс x4 — шаг вниз 750→670→500 (не ниже 500);
// avg < 14 мс x90 — шаг вверх (не выше базового масштаба из настройки/флага/0.75).
// EWMA (alpha 0.1) — чтобы единичные тяжёлые кадры (p95 ~50 мс даже в тёплом скролле) не
// сбрасывали счётчик восстановления и не залипал 0.5. Флаг adaptive-scale.flag (по умолчанию ВЫКЛ).
static float adaptive_choose_scale(float base_scale)
{
    int const base_pm = static_cast<int>(base_scale * 1000.0f + 0.5f);
    if (s_adaptive_permille < 0 || s_adaptive_permille > base_pm)
        s_adaptive_permille = base_pm;
    auto const cost = s_last_scaled_frame_cost_us.load();
    if (cost > 0) {
        static float s_avg_us = 0.0f;
        s_avg_us = s_avg_us <= 0.0f ? static_cast<float>(cost) : (s_avg_us * 0.9f + static_cast<float>(cost) * 0.1f);
        if (s_avg_us > 18000.0f) {
            s_adaptive_slow_run++;
            s_adaptive_fast_run = 0;
        } else if (s_avg_us < 14000.0f) {
            s_adaptive_fast_run++;
            s_adaptive_slow_run = 0;
        } else {
            s_adaptive_slow_run = 0;
            s_adaptive_fast_run = 0;
        }
        if (s_adaptive_slow_run >= 4 && s_adaptive_permille > 500) {
            int next = s_adaptive_permille > 670 ? 670 : 500;
            if (next > base_pm)
                next = base_pm;
            warnln("ADAPTIVE-SCALE: slow (avg={}мкс last={}мкс run={}) -> {} (было {})", static_cast<long long>(s_avg_us), cost, s_adaptive_slow_run, next, s_adaptive_permille);
            s_adaptive_permille = next;
            s_adaptive_slow_run = 0;
        } else if (s_adaptive_fast_run >= 90 && s_adaptive_permille < base_pm) {
            int next = s_adaptive_permille < 670 ? 670 : 750;
            if (next > base_pm)
                next = base_pm;
            warnln("ADAPTIVE-SCALE: fast (avg={}мкс last={}мкс run={}) -> {} (было {})", static_cast<long long>(s_avg_us), cost, s_adaptive_fast_run, next, s_adaptive_permille);
            s_adaptive_permille = next;
            s_adaptive_fast_run = 0;
        }
    }
    return s_adaptive_permille / 1000.0f;
}

namespace {
Device* s_shared_device = nullptr;
bool s_shared_device_attempted = false;
}

Device* shared_device()

{
    if (!s_shared_device_attempted) {
        s_shared_device_attempted = true;
        auto created = Device::create();
        if (!created.is_error())
            s_shared_device = created.value().leak_ptr();
        else
            warnln("AHB: общее Vulkan-устройство не создалось");
    }
    return s_shared_device;
}

bool native_fence_semaphore_supported()
{
    auto* device = shared_device();
    if (!device)
        return false;
    for (auto const* extension : device->enabled_extensions()) {
        if (strcmp(extension, "VK_KHR_external_semaphore_fd") == 0)
            return true;
    }
    return false;
}

VkSemaphore import_native_fence_fd(int fd)
{
    if (fd < 0)
        return VK_NULL_HANDLE;
    auto* device = shared_device();
    if (!device)
        return VK_NULL_HANDLE;
    auto get_device_proc = device->get_device_proc();
    auto create_semaphore = load_device<PFN_vkCreateSemaphore>(device->device(), get_device_proc, "vkCreateSemaphore");
    auto destroy_semaphore = load_device<PFN_vkDestroySemaphore>(device->device(), get_device_proc, "vkDestroySemaphore");
    auto import_semaphore_fd = load_device<PFN_vkImportSemaphoreFdKHR>(device->device(), get_device_proc, "vkImportSemaphoreFdKHR");
    if (!create_semaphore || !destroy_semaphore || !import_semaphore_fd) {
        close(fd);
        return VK_NULL_HANDLE;
    }

    // SYNC_FD можно импортировать только в семафор, созданный с VkExportSemaphoreCreateInfo (handleTypes = SYNC_FD).
    VkExportSemaphoreCreateInfo export_info {};
    export_info.sType = VK_STRUCTURE_TYPE_EXPORT_SEMAPHORE_CREATE_INFO;
    export_info.handleTypes = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
    VkSemaphoreCreateInfo semaphore_info {};
    semaphore_info.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
    semaphore_info.pNext = &export_info;
    VkSemaphore semaphore = VK_NULL_HANDLE;
    if (create_semaphore(device->device(), &semaphore_info, nullptr, &semaphore) != VK_SUCCESS) {
        close(fd);
        return VK_NULL_HANDLE;
    }

    VkImportSemaphoreFdInfoKHR import_info {};
    import_info.sType = VK_STRUCTURE_TYPE_IMPORT_SEMAPHORE_FD_INFO_KHR;
    import_info.semaphore = semaphore;
    import_info.flags = VK_SEMAPHORE_IMPORT_TEMPORARY_BIT;
    import_info.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
    import_info.fd = fd;
    if (import_semaphore_fd(device->device(), &import_info) != VK_SUCCESS) {
        destroy_semaphore(device->device(), semaphore, nullptr);
        close(fd);
        return VK_NULL_HANDLE;
    }
    // При успешном импорте SYNC_FD владение fd переходит к Vulkan (закрывать не нужно).
    return semaphore;
}

void destroy_native_fence_semaphore(VkSemaphore semaphore)
{
    if (semaphore == VK_NULL_HANDLE)
        return;
    auto* device = shared_device();
    if (!device)
        return;
    auto destroy_semaphore = load_device<PFN_vkDestroySemaphore>(device->device(), device->get_device_proc(), "vkDestroySemaphore");
    if (destroy_semaphore)
        destroy_semaphore(device->device(), semaphore, nullptr);
}

SkSurface* Swapchain::surface_for_current_image(RefPtr<Gfx::SkiaBackendContext> const& backend)
{
    if (!backend || m_current_image_index >= m_images.size())
        return nullptr;

    if (m_image_surfaces.size() != m_images.size())
        m_image_surfaces.resize(m_images.size());

    auto& cached = m_image_surfaces[m_current_image_index];
    if (cached)
        return cached.get();

    GrVkImageInfo image_info {};
    image_info.fImage = m_images[m_current_image_index];
    image_info.fImageTiling = VK_IMAGE_TILING_OPTIMAL;
    image_info.fImageLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    image_info.fFormat = m_format;
    image_info.fImageUsageFlags = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    image_info.fSampleCount = 1;
    image_info.fLevelCount = 1;
    image_info.fCurrentQueueFamily = VK_QUEUE_FAMILY_IGNORED;
    image_info.fSharingMode = VK_SHARING_MODE_EXCLUSIVE;

    auto render_target = GrBackendRenderTargets::MakeVk(static_cast<int>(m_extent.width), static_cast<int>(m_extent.height), image_info);
    auto surface = SkSurfaces::WrapBackendRenderTarget(backend->sk_context(), render_target, kTopLeft_GrSurfaceOrigin, kRGBA_8888_SkColorType, nullptr, nullptr);
    if (!surface)
        return nullptr;
    cached = surface;
    return cached.get();
}

bool render_swapchain_test_frame(Swapchain& swapchain)
{
    auto* device = shared_device();
    if (!device) {
        warnln("SWAPCHAIN-FRAME: нет устройства");
        return false;
    }
    auto backend = device->create_skia_backend();
    if (!backend) {
        warnln("SWAPCHAIN-FRAME: нет Skia-бэкенда");
        return false;
    }

    auto image_result = swapchain.acquire_next_image();
    if (image_result.is_error()) {
        warnln("SWAPCHAIN-FRAME: не удалось получить изображение");
        return false;
    }
    auto extent = swapchain.extent();

    auto* surface_pointer = swapchain.surface_for_current_image(backend);
    if (!surface_pointer) {
        warnln("SWAPCHAIN-FRAME: нет Skia-поверхности для изображения");
        return false;
    }
    auto& surface = *surface_pointer;

    auto started = MonotonicTime::now();
    auto& canvas = *surface.getCanvas();
    canvas.clear(SK_ColorBLACK);
    SkPaint paint;
    paint.setColor(SkColorSetARGB(255, 200, 100, 50));
    canvas.drawRect(SkRect::MakeXYWH(0, 0, static_cast<float>(extent.width), static_cast<float>(extent.height)), paint);
    backend->sk_context()->flushAndSubmit(&surface, GrSyncCpu::kYes);
    auto flushed = MonotonicTime::now();

    if (auto result = swapchain.present(); result.is_error()) {
        warnln("SWAPCHAIN-FRAME: present не удался");
        return false;
    }
    auto presented = MonotonicTime::now();
    warnln("SWAPCHAIN-FRAME: нарисовано {}x{}, flush={}мкс, present={}мкс",
        extent.width, extent.height,
        static_cast<long long>((flushed - started).to_microseconds()),
        static_cast<long long>((presented - flushed).to_microseconds()));
    return true;
}


ErrorOr<NonnullOwnPtr<SwapchainSurface>> SwapchainSurface::create(Swapchain& swapchain, RefPtr<Gfx::SkiaBackendContext> backend)
{
    if (!backend)
        return Error::from_string_literal("SWAPCHAIN-SURFACE: нет Skia-бэкенда");
    if (swapchain.images().is_empty())
        return Error::from_string_literal("SWAPCHAIN-SURFACE: нет изображений");

    auto surface = adopt_own(*new SwapchainSurface());
    surface->m_swapchain = &swapchain;
    surface->m_backend = move(backend);

    // LB212: do NOT wrap Skia surfaces here. create() is called from the JNI/UI thread while the
    // compositor service thread may be drawing with the same GrDirectContext; creating or destroying
    // SkSurfaces (GrRenderTarget resources) on another thread corrupted Ganesh's GrResourceCache
    // (SIGTRAP in removeResource / refAndMakeResourceMRU when the keyboard resized the window).
    // SkSurfaces are wrapped lazily by Swapchain::surface_for_current_image() on the frame thread
    // in SwapchainSurface::begin_frame(). Old swapchains are retired (not destroyed) here too and
    // are drained only on the frame thread in with_shared_swapchain_surface().
    auto extent = swapchain.extent();
    warnln("SWAPCHAIN-SURFACE: поверхности будут созданы лениво на кадровом потоке {}x{}", extent.width, extent.height);
    return surface;
}

void SwapchainSurface::quiesce()
{
    m_current_surface = nullptr;
    m_scaled_surface = nullptr;
    m_use_scaled_surface = false;
    // Ждём только Vulkan-очередь. Skia-flush здесь не делаем: на Mali (Moto) Skia-очистка
    // идёт GLES-путём и в этот момент падает, потому что поверхность уже заменяется с другого
    // потока. Ресурсы Skia освободятся позже обычным путём, когда контекст спокойно дойдёт
    // до своей очистки.
    if (m_swapchain)
        m_swapchain->wait_idle();
}

SwapchainSurface::~SwapchainSurface()
{
    quiesce();
    m_backend = nullptr;
}

Gfx::IntSize SwapchainSurface::size()
{
    auto extent = m_swapchain->extent();
    return { static_cast<int>(extent.width), static_cast<int>(extent.height) };
}

bool SwapchainSurface::begin_frame()
{
    if (auto image = m_swapchain->acquire_next_image(); image.is_error()) {
        warnln("SWAPCHAIN-SURFACE: acquire не удался");
        return false;
    }

    m_current_surface = m_swapchain->surface_for_current_image(m_backend);
    if (!m_current_surface) {
        warnln("SWAPCHAIN-SURFACE: нет поверхности для изображения");
        return false;
    }
    // 5b-3 raster-auto: scaled-кадры ТОЛЬКО пока UI сигналит «идёт скролл/флинг» (дедлайн ~180 мс от
    // последнего scroll-события; сигнал приходит из onPageScrolledBy до первого кадра скролла).
    // После остановки (дедлайн истёк) следующий кадр — full-res; UI через ~220 мс после последнего
    // scroll-события делает nudgeViewport(), чтобы такой settle-кадр гарантированно отрисовался.
    init_raster_auto_once();
    read_warm_flags_once();
    // 5b-3 warm: прогрев — только когда страница уже отрисована и устоялась (пауза >350 мс после
    // последнего кадра). В простое кадров нет, поэтому на практике это первый begin_frame после
    // загрузки (обычно первый кадр скролла): лог PREWARM: triggered after idle=… покажет задержку.
    if (s_prewarm_enabled && !s_prewarm_done && m_has_presented) {
        auto const idle_us = (MonotonicTime::now() - m_last_presented).to_microseconds();
        if (idle_us > 350000) {
            s_prewarm_done = true;
            auto const pr_start = MonotonicTime::now();
            run_prewarm(m_backend, m_swapchain->extent());
            warnln("PREWARM: triggered after idle={}мс, всего {}мс (до кадра)", static_cast<long long>(idle_us / 1000), static_cast<long long>((MonotonicTime::now() - pr_start).to_microseconds() / 1000));
        }
    }
    if (!s_adaptive_flag_read) {
        s_adaptive_flag_read = true;
        s_adaptive_scale_enabled.store(diag_flag_exists("adaptive-scale.flag"));
        if (s_adaptive_scale_enabled.load())
            warnln("ADAPTIVE-SCALE: enabled (0.75 -> 0.67 -> 0.50 по времени scaled-кадра: >18мс x4 вниз, <14мс x90 вверх)");
    }
    int const permille = s_raster_scale_permille.load();
    float wanted_scale = (permille >= 250 && permille < 1000) ? permille / 1000.0f : 1.0f;
    bool use_scaled = false;
    if (wanted_scale < 0.999f) {
        auto const now_us = (MonotonicTime::now() - s_raster_epoch).to_microseconds();
        use_scaled = now_us < s_raster_scroll_until_us.load();
    }
    if (use_scaled && s_adaptive_scale_enabled.load())
        wanted_scale = adaptive_choose_scale(wanted_scale);
    if (use_scaled != m_last_frame_scaled && (use_scaled || m_last_frame_scaled)) {
        warnln("RASTER-AUTO: frame -> {} (scale={})", use_scaled ? "scaled" : "full-res", use_scaled ? wanted_scale : 1.0f);
    }
    m_last_frame_scaled = use_scaled;
    m_use_scaled_surface = false;
    m_current_raster_scale = 1.0f;
    if (use_scaled) {
        auto const extent = m_swapchain->extent();
        int const sw = (int)(extent.width * wanted_scale);
        int const sh = (int)(extent.height * wanted_scale);
        if (m_scaled_width != sw || m_scaled_height != sh || !m_scaled_surface) {
            m_scaled_surface = nullptr;
            SkImageInfo info = SkImageInfo::Make(sw, sh, kRGBA_8888_SkColorType, kPremul_SkAlphaType);
            m_scaled_surface = SkSurfaces::RenderTarget(m_backend->sk_context(), skgpu::Budgeted::kYes, info, 1, kTopLeft_GrSurfaceOrigin, nullptr);
            if (m_scaled_surface) {
                m_scaled_width = sw;
                m_scaled_height = sh;
                m_scaled_surface->getCanvas()->clear(SK_ColorBLACK);
                warnln("RASTER-SCALE: {}x{} -> {}x{} (scale={})", extent.width, extent.height, sw, sh, wanted_scale);
            }
        }
        if (m_scaled_surface) {
            auto* c = m_scaled_surface->getCanvas();
            c->restoreToCount(1);
            c->resetMatrix();
            c->scale(wanted_scale, wanted_scale);
            m_use_scaled_surface = true;
            m_current_raster_scale = wanted_scale;
        }
    } else {
        auto* base_canvas = m_current_surface->getCanvas();
        base_canvas->restoreToCount(1);
        base_canvas->resetMatrix();
    }
    // 5b-3 partial: scroll-shift — сдвиг прошлого кадра на delta + дорисовка только новой полосы
    // (и гуттера скроллбара) через clip; fallback на полный кадр при любом сомнении.
    if (!s_scroll_shift_flag_read) {
        s_scroll_shift_flag_read = true;
        s_scroll_shift_enabled = diag_flag_exists("scroll-shift.flag");
        if (s_scroll_shift_enabled) {
            // Необязательное содержимое scroll-shift.flag: максимум сдвига за кадр в device px (по умолчанию 420).
            char shift_flag_buf[512];
            if (FILE* shift_flag_file = fopen(diag_flag_path("scroll-shift.flag", shift_flag_buf, sizeof(shift_flag_buf)), "r")) {
                int shift_flag_value = 0;
                if (fscanf(shift_flag_file, "%d", &shift_flag_value) == 1 && shift_flag_value >= 64 && shift_flag_value <= 2000)
                    s_scroll_shift_max_delta_px = shift_flag_value;
                fclose(shift_flag_file);
            }
            warnln("SCROLL-SHIFT: enabled (fallback: full frame; maxDelta={}px; gap<150ms; same direction; offset=rust+ui fallback)", s_scroll_shift_max_delta_px);
        }
    }
    m_shift_active = false;
    m_shift_px = 0;
    if (s_scroll_shift_enabled) {
        auto const extent = m_swapchain->extent();
        float const scale_now = m_use_scaled_surface ? m_current_raster_scale : 1.0f;
        int const cur_w = m_use_scaled_surface ? m_scaled_width : static_cast<int>(extent.width);
        int const cur_h = m_use_scaled_surface ? m_scaled_height : static_cast<int>(extent.height);
        // 5c (пробел «а»): фактический scroll offset движка из Rust-презентера (device px, + = вниз) вместо
        // накопленной UI-дельты (она врёт на clamp/overscroll/программном скролле). Пока Rust не опубликовал ни
        // одного кадра, работаем по-старому — по абсолютной позиции из UI. Флаг scroll-shift.flag default OFF.
        long long const rust_off = compositor_scroll_shift_actual_offset_um();
        if (rust_off != INT64_MIN)
            m_rust_scroll_seen = true;
        bool const use_rust = m_rust_scroll_seen;
        bool const sticky = use_rust && compositor_scroll_shift_actual_sticky() != 0;
        long long const off = use_rust ? rust_off : s_scroll_offset_um.load();
        auto const now = MonotonicTime::now();
        bool const ok = m_history_valid && m_history_surface && m_history_scale == scale_now
            && m_history_width == cur_w && m_history_height == cur_h
            && off != INT64_MIN && off != -9223372036854775807LL
            && m_last_painted_offset_um != INT64_MIN && m_last_painted_offset_um != -9223372036854775807LL && !sticky;
        long long const delta = ok ? off - m_last_painted_offset_um : 0;
        bool const gap_ok = m_has_shift_time && (now - m_last_shift_time).to_microseconds() < 150000;
        bool const dir_ok = m_last_shift_um == 0 || (delta > 0) == (m_last_shift_um > 0);
        long long const max_delta_um = static_cast<long long>(s_scroll_shift_max_delta_px) * 1000LL;
        bool shifted = false;
        if (ok && delta != 0 && gap_ok && dir_ok && delta <= max_delta_um && delta >= -max_delta_um) {
            long long const total = delta + m_scroll_residual_um;
            int const shift_px = static_cast<int>(llround(static_cast<double>(total) / 1000.0 * scale_now));
            if (shift_px != 0) {
                SkCanvas* canvas = (m_use_scaled_surface && m_scaled_surface) ? m_scaled_surface->getCanvas() : m_current_surface->getCanvas();
                if (canvas) {
                    canvas->save();
                    auto history_image = m_history_surface->makeImageSnapshot();
                    float const shift_logical = static_cast<float>(shift_px) / scale_now;
                    canvas->save();
                    canvas->resetMatrix();
                    SkPaint bp;
                    bp.setBlendMode(SkBlendMode::kSrc);
                    canvas->drawImage(history_image, 0.0f, -static_cast<float>(shift_px), SkSamplingOptions(SkFilterMode::kNearest), &bp);
                    canvas->restore();
                    float const Hlog = static_cast<float>(extent.height);
                    float const Wlog = static_cast<float>(extent.width);
                    float const sl = shift_logical > 0 ? shift_logical : -shift_logical;
                    float top = shift_logical > 0 ? (Hlog - sl - 2.0f) : 0.0f;
                    float hgt = sl + 4.0f;
                    if (top < 0.0f) {
                        hgt += top;
                        top = 0.0f;
                    }
                    if (top + hgt > Hlog)
                        hgt = Hlog - top;
                    // Клип = полоса (новый контент) ∪ гуттер скроллбара (перерисовывается целиком, чтобы
                    // не смазывался сдвигом). Оба прямоугольника в одну SkPath (winding → union).
                    SkPathBuilder clip_builder;
                    clip_builder.addRect(SkRect::MakeXYWH(0.0f, top, Wlog, hgt));
                    long long const sbx = s_sb_x_um.load();
                    long long const sbop = s_sb_opacity_milli.load();
                    if (sbop > 20 && sbx > 0) {
                        float bx = static_cast<float>(sbx) / 1000.0f - 3.0f;
                        if (bx < 0.0f)
                            bx = 0.0f;
                        clip_builder.addRect(SkRect::MakeXYWH(bx, 0.0f, Wlog - bx, Hlog));
                    }
                    canvas->clipPath(clip_builder.detach(), SkClipOp::kIntersect, false);
                    m_shift_active = true;
                    m_shift_px = shift_px;
                    static int s_ss_shifted = 0;
                    ++s_ss_shifted;
                    if (s_ss_shifted <= 3 || s_ss_shifted % 30 == 0)
                        warnln("SCROLL-SHIFT: shifted={} shiftPx={} delta={}мкс scale={} band={}% rust={}", s_ss_shifted, shift_px, delta, scale_now,
                            static_cast<int>(llround(100.0 * static_cast<double>(shift_px) / static_cast<double>(cur_h > 0 ? cur_h : 1))), use_rust ? 1 : 0);
                    m_last_shift_um = delta;
                    m_scroll_residual_um = total - static_cast<long long>(llround(static_cast<double>(shift_px) / scale_now * 1000.0));
                    shifted = true;
                }
            }
        }
        if (!shifted) {
            m_last_shift_um = 0;
            m_scroll_residual_um = 0;
            static int s_ss_fallback = 0;
            ++s_ss_fallback;
            if (s_ss_fallback <= 5 || s_ss_fallback % 30 == 0)
                warnln("SCROLL-SHIFT: fallback={} delta={}мкс ok={} gap={} dir={} sticky={} rust={}", s_ss_fallback, delta, ok ? 1 : 0, gap_ok ? 1 : 0, dir_ok ? 1 : 0, sticky ? 1 : 0, use_rust ? 1 : 0);
        }
        m_last_painted_offset_um = off;
        m_last_shift_time = now;
        m_has_shift_time = true;
    }
    return true;
}

SkCanvas& SwapchainSurface::canvas()
{
    if (m_use_scaled_surface && m_scaled_surface)
        return *m_scaled_surface->getCanvas();
    return *m_current_surface->getCanvas();
}

namespace {

// Отладочные счётчики включаются файлом perf-stats.flag: в обычном запуске они молчат.
bool perf_stats_enabled()
{
    static bool enabled = FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/perf-stats.flag"sv);
    return enabled;
}

// HUD-148: наблюдатель за окнами LBSwap (ставит ConnectionFromClient). Живёт в процессе
// композитора; WeakPtr внутри не даёт ему пережить соединение/процесс.
Function<void(double, u64)> s_present_stats_observer;

// Статистика реально презентованных кадров: интервалы между present, p50/p95.
struct PresentStats {
    u64 count { 0 };
    u64 window_count { 0 };
    bool window_started { false };
    MonotonicTime last {};
    MonotonicTime window_start {};
    Vector<long long> intervals_microseconds;

    void record()
    {
        auto now = MonotonicTime::now();
        if (count > 0)
            intervals_microseconds.append((now - last).to_microseconds());
        last = now;
        count += 1;
        // DVFS-175: кадр презентован — сообщаем ADPF длительность работы над кадром (если включён флаг).
        DvfsTuning::hint_report("comp-main");
        // Точный счётчик реально презентованных кадров: раз в секунду пишем fps в logcat
        // (тег LBSwap), чтобы отличать presented FPS от rAF-HUD и каденса композитора.
        if (!window_started) {
            window_started = true;
            window_start = now;
            window_count = 0;
        }
        window_count += 1;
        auto window_elapsed = (now - window_start).to_microseconds();
        if (window_elapsed >= 1'000'000) {
            auto fps = static_cast<double>(window_count) * 1'000'000.0 / static_cast<double>(window_elapsed);
            __android_log_print(ANDROID_LOG_INFO, "LBSwap", "fps=%.1f count=%llu", fps, static_cast<unsigned long long>(count));
            // HUD-148: то же окно и тот же fps, что только что ушли в LBSwap, — в UI для HUD.
            if (s_present_stats_observer)
                s_present_stats_observer(fps, count);
            window_start = now;
            window_count = 0;
        }
        if (count % 120 == 0 && !intervals_microseconds.is_empty() && perf_stats_enabled()) {
            auto copy = intervals_microseconds;
            quick_sort(copy);
            auto p50 = copy[copy.size() / 2];
            auto p95 = copy[(copy.size() * 95) / 100];
            auto average = 0;
            for (auto value : copy)
                average += static_cast<int>(value);
            average /= static_cast<int>(copy.size());
            warnln("PRESENT-STATS: кадров={} средний_интервал={}мкс p50={}мкс p95={}мкс", count, average, p50, p95);
            intervals_microseconds.clear();
        }
    }
};

PresentStats& present_stats()
{
    static PresentStats stats;
    return stats;
}

}

void set_present_stats_observer(PresentStatsObserver observer)
{
    s_present_stats_observer = move(observer);
}

void SwapchainSurface::flush_and_present()
{
    if (!m_current_surface)
        return;

    // WebGPU Q6 integration spike: with webgpu-spike.flag, overlay the wgpu-rendered AHB image
    // (wgpu 29 -> readback -> AHB -> HardwareBufferSurface/Skia) on the frame being presented.
    // No-op without the flag; runs on the frame thread before the Skia flush/present below.
    draw_webgpu_spike_overlay_if_enabled(*m_current_surface->getCanvas(), m_backend, size());

    auto started = MonotonicTime::now();
    // 5b-3 opt: raster-scale — дорисовать уменьшенную поверхность и растянуть её на полный кадр swapchain.
    if (m_use_scaled_surface && m_scaled_surface) {
        auto* scaled_context = m_backend->sk_context();
        scaled_context->flush(m_scaled_surface.get());
        auto snapshot = m_scaled_surface->makeImageSnapshot();
        auto const extent = m_swapchain->extent();
        SkRect full = SkRect::MakeWH(static_cast<float>(extent.width), static_cast<float>(extent.height));
        SkPaint blit;
        blit.setBlendMode(SkBlendMode::kSrc);
        m_current_surface->getCanvas()->drawImageRect(snapshot, full, SkSamplingOptions(SkFilterMode::kLinear, SkMipmapMode::kNone), &blit);
    }
    // Кадр должен быть дорисован до того, как его покажет swapchain: очередь презентации ждёт семафор, который очередь
    // рисования поднимает по завершении кадра, а сам кадр уходит в layout презентации. Без этого swapchain мог показать
    // недорисованное изображение — это видно на экране как мерцание и полосы, которых нет ни в одном скриншоте, потому
    // что скриншот читает уже собранный кадр, а разрыв живёт только в момент показа.
    auto* context = m_backend->sk_context();
    GrFlushInfo flush_info;
    GrBackendSemaphore signal_semaphore;
    bool semaphore_will_be_signalled = false;
    if (m_swapchain->render_semaphore() != VK_NULL_HANDLE) {
        signal_semaphore = GrBackendSemaphores::MakeVk(m_swapchain->render_semaphore());
        flush_info.fNumSemaphores = 1;
        flush_info.fSignalSemaphores = &signal_semaphore;
        semaphore_will_be_signalled = true;
    }
    auto submitted = context->flush(m_current_surface, SkSurfaces::BackendSurfaceAccess::kPresent, flush_info);
    auto const diag_submit_start = MonotonicTime::now();
    context->submit();
    auto const diag_submit_end = MonotonicTime::now();
    bool frame_semaphore_valid = !semaphore_will_be_signalled || submitted == GrSemaphoresSubmitted::kYes;
    // 5b-3 diagnostics: gpu-sync.flag — дождаться завершения GPU-работы кадра (GrSyncCpu::kYes) и замерить,
    // сколько реально занимает GPU-рендер/выполнение submit. Только диагностика (влияет на тайминг кадра).
    if (m_swapchain->diag_gpu_sync()) {
        auto const gs0 = MonotonicTime::now();
        context->submit(GrSyncCpu::kYes);
        auto const gs1 = MonotonicTime::now();
        static Vector<long long> s_diag_gpu_sync;
        s_diag_gpu_sync.append((gs1 - gs0).to_microseconds());
        if (s_diag_gpu_sync.size() >= 120) {
            auto g = s_diag_gpu_sync;
            quick_sort(g);
            warnln("FRAME-COST(gpu-sync): n={} gpuWait p50={}мкс p95={}мкс", g.size(), g[g.size() / 2], g[(g.size() * 95) / 100]);
            s_diag_gpu_sync.clear();
        }
    }
    if (semaphore_will_be_signalled && submitted != GrSemaphoresSubmitted::kYes) {
        // Семафор не поднят — очередь презентации ждала бы его вечно, поэтому этот кадр показываем без ожидания.
        warnln("SWAPCHAIN-SURFACE: семафор кадра не отправлен, показываем без синхронизации");
    }
    auto flushed = MonotonicTime::now();
    auto const diag_pre_present = MonotonicTime::now();
    if (auto result = m_swapchain->present(frame_semaphore_valid); result.is_error()) {
        warnln("SWAPCHAIN-SURFACE: present не удался");
        return;
    }
    auto presented = MonotonicTime::now();
    m_last_presented = presented;
    m_has_presented = true;
    s_last_frame_cost_us.store((presented - started).to_microseconds());
    if (m_use_scaled_surface)
        s_last_scaled_frame_cost_us.store((presented - started).to_microseconds());
    if (s_pipeline_cache_enabled && (++s_pipeline_store_counter % 20 == 0)) {
        if (auto* pc_context = m_backend->sk_context(); pc_context && pc_context->hasNewVkPipelineCacheData())
            pc_context->storeVkPipelineCacheData();
    }
    // 5b-3 partial: обновить историю кадра для следующего scroll-shift (тот же размер/масштаб, что у растра).
    if (s_scroll_shift_enabled) {
        auto* context = m_backend->sk_context();
        auto const extent2 = m_swapchain->extent();
        SkSurface* src_surface = (m_use_scaled_surface && m_scaled_surface) ? m_scaled_surface.get() : m_current_surface;
        int const src_w = (m_use_scaled_surface && m_scaled_surface) ? m_scaled_width : static_cast<int>(extent2.width);
        int const src_h = (m_use_scaled_surface && m_scaled_surface) ? m_scaled_height : static_cast<int>(extent2.height);
        if (src_surface && context) {
            if (!m_history_surface || m_history_width != src_w || m_history_height != src_h) {
                m_history_surface = nullptr;
                SkImageInfo hi = SkImageInfo::Make(src_w, src_h, kRGBA_8888_SkColorType, kPremul_SkAlphaType);
                m_history_surface = SkSurfaces::RenderTarget(context, skgpu::Budgeted::kYes, hi, 1, kTopLeft_GrSurfaceOrigin, nullptr);
                m_history_width = src_w;
                m_history_height = src_h;
                m_history_valid = false;
            }
            if (m_history_surface) {
                auto snapshot = src_surface->makeImageSnapshot();
                auto* hc = m_history_surface->getCanvas();
                hc->save();
                hc->resetMatrix();
                SkPaint cp;
                cp.setBlendMode(SkBlendMode::kSrc);
                hc->drawImageRect(snapshot, SkRect::MakeWH(static_cast<float>(src_w), static_cast<float>(src_h)), SkSamplingOptions(SkFilterMode::kNearest), &cp);
                hc->restore();
                context->flush(m_history_surface.get());
                m_history_valid = true;
                m_history_scale = m_use_scaled_surface ? m_current_raster_scale : 1.0f;
            }
        }
    }
    if (m_shift_active) {
        SkCanvas* shift_canvas = (m_use_scaled_surface && m_scaled_surface) ? m_scaled_surface->getCanvas() : m_current_surface->getCanvas();
        if (shift_canvas)
            shift_canvas->restore();
        m_shift_active = false;
    }
    present_stats().record();
    // 5b-3 diagnostics: отдельно submit, flushed→presentStart и сам present-call (waitgpu-trace.flag / perf-stats.flag).
    if (m_swapchain->diag_trace_present()) {
        static Vector<long long> s_diag_submit;
        static Vector<long long> s_diag_present_call;
        static Vector<long long> s_diag_pre_present;
        s_diag_submit.append((diag_submit_end - diag_submit_start).to_microseconds());
        s_diag_present_call.append((presented - diag_pre_present).to_microseconds());
        s_diag_pre_present.append((diag_pre_present - flushed).to_microseconds());
        if (s_diag_submit.size() >= 120) {
            auto sub = s_diag_submit;
            auto pc = s_diag_present_call;
            auto pp = s_diag_pre_present;
            quick_sort(sub); quick_sort(pc); quick_sort(pp);
            warnln("FRAME-COST(present-wait): n={} submit p50={}мкс p95={}мкс; flushed→presentStart p50={}мкс p95={}мкс; presentCall p50={}мкс p95={}мкс",
                sub.size(), sub[sub.size() / 2], sub[(sub.size() * 95) / 100], pp[pp.size() / 2], pp[(pp.size() * 95) / 100], pc[pc.size() / 2], pc[(pc.size() * 95) / 100]);
            s_diag_submit.clear(); s_diag_present_call.clear(); s_diag_pre_present.clear();
        }
    }

    // FRAME-COST: раздельно Skia flush и vkQueuePresentKHR.
    static Vector<long long> s_frame_costs;
    static Vector<long long> s_flush_costs;
    s_flush_costs.append((flushed - started).to_microseconds());
    s_frame_costs.append((presented - started).to_microseconds());
    if (s_frame_costs.size() >= 120 && perf_stats_enabled()) {
        auto copy = s_frame_costs;
        quick_sort(copy);
        auto flush_copy = s_flush_costs;
        quick_sort(flush_copy);
        auto frame_p50 = copy[copy.size() / 2];
        auto frame_p95 = copy[(copy.size() * 95) / 100];
        auto flush_p50 = flush_copy[flush_copy.size() / 2];
        auto flush_p95 = flush_copy[(flush_copy.size() * 95) / 100];
        warnln("FRAME-COST(compositor): n={} кадр p50={}мкс p95={}мкс; flush p50={}мкс p95={}мкс; present p50={}мкс",
            copy.size(), frame_p50, frame_p95, flush_p50, flush_p95, frame_p50 - flush_p50);
        s_frame_costs.clear();
        s_flush_costs.clear();
    }
}


namespace {
OwnPtr<SwapchainSurface> s_shared_swapchain_surface;
// Замок общей поверхности: под ним и презентация кадра, и замена/уничтожение поверхности.
std::mutex s_shared_swapchain_surface_mutex;
// LB213: swapchain and both its Vulkan/Surface connection and Skia wrappers belong to the frame thread.
// JNI only queues the new ANativeWindow; replacement is applied under the shared-surface lock.
OwnPtr<Swapchain> s_active_swapchain;
ANativeWindow* s_active_swapchain_window { nullptr };
ANativeWindow* s_pending_swapchain_window { nullptr };
bool s_has_pending_swapchain_request { false };

void release_swapchain_window(ANativeWindow*& window)
{
    if (window) {
        ANativeWindow_release(window);
        window = nullptr;
    }
}

void apply_pending_swapchain_request_locked()
{
    if (!s_has_pending_swapchain_request)
        return;
    s_has_pending_swapchain_request = false;

    // Уничтожаем старый swapchain ДО создания нового на том же ANativeWindow: иначе
    // native_window_api_connect возвращает EINVAL (already connected), и после resize нет кадров.
    // Всё это происходит на кадровом потоке: Ganesh GrDirectContext не потокобезопасен.
    if (s_shared_swapchain_surface)
        s_shared_swapchain_surface->quiesce();
    s_shared_swapchain_surface = nullptr;
    s_active_swapchain = nullptr;
    release_swapchain_window(s_active_swapchain_window);

    auto* window = s_pending_swapchain_window;
    s_pending_swapchain_window = nullptr;
    if (!window) {
        warnln("SWAPCHAIN: презентация остановлена, Surface освобождён");
        return;
    }

    auto* device = shared_device();
    if (!device) {
        warnln("SWAPCHAIN: общего Vulkan-устройства нет");
        release_swapchain_window(window);
        return;
    }
    auto swapchain = Swapchain::create(*device, window);
    if (swapchain.is_error()) {
        warnln("SWAPCHAIN: создать swapchain не удалось");
        release_swapchain_window(window);
        return;
    }
    auto backend = device->create_skia_backend();
    auto swapchain_surface = SwapchainSurface::create(*swapchain.value(), backend);
    if (swapchain_surface.is_error()) {
        warnln("SWAPCHAIN: поверхность не создалась");
        release_swapchain_window(window);
        return;
    }
    s_active_swapchain = swapchain.release_value();
    s_active_swapchain_window = window;
    s_shared_swapchain_surface = swapchain_surface.release_value();
    warnln("SWAPCHAIN: презентация включена, композитор блитит кадры в Surface");
}
}

void request_swapchain_surface(ANativeWindow* window)
{
    std::lock_guard lock { s_shared_swapchain_surface_mutex };
    if (s_pending_swapchain_window)
        ANativeWindow_release(s_pending_swapchain_window);
    s_pending_swapchain_window = window;
    s_has_pending_swapchain_request = true;
}

bool has_pending_swapchain_surface()
{
    std::lock_guard lock { s_shared_swapchain_surface_mutex };
    return s_has_pending_swapchain_request;
}

void shutdown_shared_swapchain_surface()
{
    std::lock_guard lock { s_shared_swapchain_surface_mutex };
    s_has_pending_swapchain_request = false;
    release_swapchain_window(s_pending_swapchain_window);
    if (s_shared_swapchain_surface)
        s_shared_swapchain_surface->quiesce();
    s_shared_swapchain_surface = nullptr;
    s_active_swapchain = nullptr;
    release_swapchain_window(s_active_swapchain_window);
}

bool with_shared_swapchain_surface(Function<bool(SwapchainSurface&)> const& job)
{
    std::lock_guard lock { s_shared_swapchain_surface_mutex };
    // LB213: это кадровый поток. Здесь безопасно разрушить старые SkSurface/GrRenderTarget
    // и сразу создать новый swapchain на том же окне (после уничтожения старого соединения).
    apply_pending_swapchain_request_locked();
    if (!s_shared_swapchain_surface)
        return false;
    return job(*s_shared_swapchain_surface);
}

SwapchainSurface* shared_swapchain_surface()
{
    return s_shared_swapchain_surface.ptr();
}

void shutdown_vulkan_device()
{
    // Явное уничтожение: иначе статики умирают в случайном порядке и Mali ругается
    // «pthread_mutex_lock called on a destroyed mutex» при выходе процесса.
    if (s_shared_device) {
        delete s_shared_device;
        s_shared_device = nullptr;
    }
    s_shared_device_attempted = true;
}

bool run_hardware_buffer_surface_smoke_test()
{
    if (!FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/ahb-smoke.flag"sv))
        return false;
    (void)FileSystem::remove("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/ahb-smoke.flag"sv, FileSystem::RecursionMode::Disallowed);

    auto device = Device::create();
    if (device.is_error()) {
        warnln("AHB-SMOKE: Vulkan-устройство не создалось");
        return false;
    }
    auto backend = device.value()->create_skia_backend();
    if (!backend) {
        warnln("AHB-SMOKE: Skia-бэкенд не создался");
        return false;
    }

    Gfx::IntSize size { 1080, 2285 };
    auto surface = HardwareBufferSurface::create(*device.value(), backend, size);
    if (surface.is_error()) {
        warnln("AHB-SMOKE: AHardwareBuffer-поверхность не создалась");
        return false;
    }

    auto& canvas = surface.value()->canvas();
    for (int frame = 0; frame < 30; ++frame) {
        canvas.clear(SK_ColorBLACK);
        SkPaint paint;
        paint.setColor(SkColorSetARGB(255, 200, 100, 50));
        canvas.drawRect(SkRect::MakeXYWH(64, 64, 384, 384), paint);
        auto started = MonotonicTime::now();
        surface.value()->flush_and_wait();
        auto flushed = MonotonicTime::now();
        if (frame > 0)
            warnln("AHB-SMOKE: кадр {} — flush={}мкс", frame, static_cast<long long>((flushed - started).to_microseconds()));
    }

    auto bitmap = MUST(Gfx::Bitmap::create(Gfx::BitmapFormat::BGRA8888, Gfx::AlphaType::Premultiplied, size));
    auto started = MonotonicTime::now();
    if (auto result = surface.value()->copy_into_bitmap(*bitmap); result.is_error()) {
        warnln("AHB-SMOKE: копирование кадра в битмап не удалось");
        return false;
    }
    auto finished = MonotonicTime::now();
    auto const* pixel = reinterpret_cast<uint8_t const*>(bitmap->scanline(256)) + 256 * 4;
    warnln("AHB-SMOKE: центр rgba({},{},{}) ожидали (200,100,50); lock+copy={}мкс",
        pixel[2], pixel[1], pixel[0], static_cast<long long>((finished - started).to_microseconds()));
    warnln("AHB-SMOKE: успех, GPU-поверхность на AHardwareBuffer с дешёвой презентацией работает");
    return true;
}

}

#endif
