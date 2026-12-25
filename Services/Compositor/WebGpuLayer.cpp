/*
 * WebGPU Q6 A0 (Limes 0.5): zero-copy WebGPU layer — wgpu 29 -> Skia on wgpu VkDevice ->
 * VkSwapchainKHR on wgpu VkDevice -> vkQueuePresentKHR. See WebGpuLayer.h for the overview.
 *
 * The zero-copy code is the proven PoC step 2+3 (webgpu/poc-049, commits a8848d5d500 and
 * dee12cb60c6) ported into the compositor process: same Rust staticlib (wgpu_poc_render +
 * wgpu_poc_zc_setup + wgpu_poc_zc_render_t), same raw-handle route (as_hal), same
 * MakeVulkan/VMA recipe, same WSI calls. Differences from the PoC: worker thread + stop flag,
 * swapchain geometry follows the Limes content SurfaceView, persistent wgpu/Skia state across
 * surface re-creations, WGPU_ZC_LAYER logging with per-window fps stats.
 */

#define VK_USE_PLATFORM_ANDROID_KHR 1

#include "WebGpuLayer.h"

#include <Compositor/SkiaVulkanMemoryAllocator.h>
#include <LibGfx/VulkanContext.h>

#include <core/SkCanvas.h>
#include <core/SkColor.h>
#include <core/SkColorSpace.h>
#include <core/SkFont.h>
#include <core/SkFontMgr.h>
#include <core/SkImage.h>
#include <core/SkPaint.h>
#include <core/SkRect.h>
#include <core/SkSamplingOptions.h>
#include <core/SkSurface.h>
#include <core/SkTypeface.h>
#include <ports/SkFontMgr_empty.h>
#include <gpu/ganesh/GrBackendSurface.h>
#include <gpu/ganesh/GrDirectContext.h>
#include <gpu/ganesh/SkImageGanesh.h>
#include <gpu/ganesh/SkSurfaceGanesh.h>
#include <gpu/ganesh/vk/GrVkBackendSurface.h>
#include <gpu/ganesh/vk/GrVkDirectContext.h>
#include <gpu/ganesh/vk/GrVkTypes.h>
#include <gpu/vk/VulkanBackendContext.h>
#include <gpu/vk/VulkanExtensions.h>

#include <android/log.h>
#include <android/native_window.h>
#include <time.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <thread>
#include <unordered_map>
#include <vector>

#include "wgpu_poc.h"

#define ZC_LAYER_TAG "WGPU_ZC_LAYER"
#define ZC_LOGI(...) __android_log_print(ANDROID_LOG_INFO, ZC_LAYER_TAG, __VA_ARGS__)
#define ZC_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, ZC_LAYER_TAG, __VA_ARGS__)

namespace AndroidVulkan {

namespace {

// Filled by the compositor Rust IPC handler (core/messages.rs: webgpu_commands); called from Rust.
extern "C" void web_webgpu_commands(uint64_t canvas_id, uint8_t const* data, size_t len);
extern "C" void web_webgpu_readback_mailbox(uint8_t* data, size_t len);

char const* const s_flag_path = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/webgpu-layer.flag";

// wgpu triangle texture size (sampled by Skia); the swapchain extent comes from the SurfaceView.
constexpr uint32_t kTriWidth = 1080;
constexpr uint32_t kTriHeight = 2400;

// How often the layer prints fps stats (frames per window).
constexpr int kStatsWindowFrames = 120;

int64_t now_us()
{
    timespec ts {};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1000000LL + static_cast<int64_t>(ts.tv_nsec) / 1000;
}

bool flag_present()
{
    return access(s_flag_path, F_OK) == 0;
}

// I2: WebGPU canvas command queue, filled by the compositor's Rust IPC handler (web_webgpu_commands)
// and drained + executed by the layer worker thread each frame.
std::mutex s_pending_mutex;
// I5: per-canvas command batches (each WebGPU canvas sends its own command text).
struct PendingBatch {
    uint64_t canvas_id { 0 };
    std::vector<uint8_t> data;
};
std::vector<PendingBatch> s_pending_batches;
uint64_t s_pending_canvas_id { 0 };
bool s_any_commands_received { false };

// I5: layout of the WebGPU canvases inside the (union) layer surface, in surface pixels; set by the UI.
struct LayerRect {
    int32_t x, y, w, h;
};
std::mutex s_layout_mutex;
std::vector<LayerRect> s_layout;

// Process-lifetime state: wgpu device, Skia Ganesh context on it, wgpu triangle texture T and its
// SkImage wrapper. Deliberately never torn down (Mali: don't destroy resources while in use; the
// compositor process exit cleans everything up). Reused across surface re-creations.
struct PersistentState {
    bool initialized { false };
    uint32_t api_version { 0 };
    VkInstance instance { VK_NULL_HANDLE };
    VkPhysicalDevice physical_device { VK_NULL_HANDLE };
    VkDevice device { VK_NULL_HANDLE };
    VkQueue queue { VK_NULL_HANDLE };
    uint32_t family { 0 };
    VkImage image_t { VK_NULL_HANDLE };
    uint32_t tri_width { kTriWidth };
    uint32_t tri_height { kTriHeight };
    sk_sp<GrDirectContext> gr;
    sk_sp<SkImage> tri_image;
};

PersistentState s_persistent;

std::mutex s_control_mutex;
std::thread s_worker;
std::atomic<bool> s_stop_requested { false };
std::atomic<bool> s_running { false };

// Raw barrier on the wgpu queue (same recipe as the PoC: T COLOR_ATTACHMENT_OPTIMAL -> GENERAL).
bool image_barrier(VkDevice device, VkQueue queue, VkCommandPool pool, VkImage image,
    VkImageLayout old_layout, VkImageLayout new_layout,
    VkPipelineStageFlags src_stage, VkAccessFlags src_access,
    VkPipelineStageFlags dst_stage, VkAccessFlags dst_access)
{
    VkCommandBuffer command_buffer = VK_NULL_HANDLE;
    VkCommandBufferAllocateInfo allocate_info {};
    allocate_info.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
    allocate_info.commandPool = pool;
    allocate_info.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    allocate_info.commandBufferCount = 1;
    if (vkAllocateCommandBuffers(device, &allocate_info, &command_buffer) != VK_SUCCESS)
        return false;
    VkCommandBufferBeginInfo begin_info {};
    begin_info.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    begin_info.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vkBeginCommandBuffer(command_buffer, &begin_info);
    VkImageMemoryBarrier barrier {};
    barrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    barrier.oldLayout = old_layout;
    barrier.newLayout = new_layout;
    barrier.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.image = image;
    barrier.subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
    barrier.srcAccessMask = src_access;
    barrier.dstAccessMask = dst_access;
    vkCmdPipelineBarrier(command_buffer, src_stage, dst_stage, 0, 0, nullptr, 0, nullptr, 1, &barrier);
    vkEndCommandBuffer(command_buffer);
    VkSubmitInfo submit_info {};
    submit_info.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    submit_info.commandBufferCount = 1;
    submit_info.pCommandBuffers = &command_buffer;
    VkResult result = vkQueueSubmit(queue, 1, &submit_info, VK_NULL_HANDLE);
    if (result == VK_SUCCESS)
        result = vkQueueWaitIdle(queue);
    vkFreeCommandBuffers(device, pool, 1, &command_buffer);
    return result == VK_SUCCESS;
}

bool initialize_persistent()
{
    if (s_persistent.initialized)
        return true;
    int64_t const t0 = now_us();

    // 1. wgpu 29 init (instance/adapter/device/pipeline + one readback frame to build the state).
    size_t const bytes_per_row = (static_cast<size_t>(kTriWidth) * 4 + 255) / 256 * 256;
    std::vector<uint8_t> pixels(bytes_per_row * kTriHeight);
    WgpuPocResult const result = wgpu_poc_render(kTriWidth, kTriHeight, pixels.data(), pixels.size());
    if (!result.ok) {
        ZC_LOGE("wgpu_poc_render failed: %s", reinterpret_cast<char const*>(result.error));
        return false;
    }
    int64_t const t_wgpu = now_us();

    // 2. wgpu triangle texture T + empty texture S + raw handles of wgpu's VkInstance/PhysicalDevice/Device/Queue.
    WgpuPocZc const zc = wgpu_poc_zc_setup(kTriWidth, kTriHeight);
    if (!zc.ok) {
        ZC_LOGE("wgpu_poc_zc_setup failed: %s", reinterpret_cast<char const*>(zc.error));
        return false;
    }
    s_persistent.api_version = zc.api_version;
    s_persistent.instance = reinterpret_cast<VkInstance>(static_cast<uintptr_t>(zc.vk_instance));
    s_persistent.physical_device = reinterpret_cast<VkPhysicalDevice>(static_cast<uintptr_t>(zc.vk_physical_device));
    s_persistent.device = reinterpret_cast<VkDevice>(static_cast<uintptr_t>(zc.vk_device));
    s_persistent.queue = reinterpret_cast<VkQueue>(static_cast<uintptr_t>(zc.vk_queue));
    s_persistent.family = zc.queue_family_index;
    s_persistent.image_t = reinterpret_cast<VkImage>(static_cast<uintptr_t>(zc.image_t));
    ZC_LOGI("wgpu ready: adapter=\"%s\" backend=%u device_type=%u, api=0x%x, family=%u, T=0x%llx; wgpu init+readback=%lldus, zc_setup=%lldus",
        reinterpret_cast<char const*>(result.adapter_name), result.backend, result.device_type, zc.api_version, zc.queue_family_index,
        static_cast<unsigned long long>(zc.image_t), static_cast<long long>(t_wgpu - t0), static_cast<long long>(now_us() - t_wgpu));

    // 3. Skia Ganesh on wgpu's own VkInstance/VkPhysicalDevice/VkDevice/VkQueue (MakeVulkan + compositor VMA allocator).
    int64_t const tg0 = now_us();
    static skgpu::VulkanExtensions s_extensions;
    static VkPhysicalDeviceSamplerYcbcrConversionFeatures s_ycbcr {};
    static VkPhysicalDeviceFeatures2 s_features {};
    static char const* const device_extensions[] = { "VK_KHR_swapchain" };
    skgpu::VulkanBackendContext backend_context;
    backend_context.fInstance = s_persistent.instance;
    backend_context.fPhysicalDevice = s_persistent.physical_device;
    backend_context.fDevice = s_persistent.device;
    backend_context.fQueue = s_persistent.queue;
    backend_context.fGraphicsQueueIndex = s_persistent.family;
    backend_context.fMaxAPIVersion = VK_API_VERSION_1_1;
    backend_context.fGetProc = [](char const* name, VkInstance instance, VkDevice device) -> PFN_vkVoidFunction {
        if (device != VK_NULL_HANDLE)
            return vkGetDeviceProcAddr(device, name);
        return vkGetInstanceProcAddr(instance, name);
    };
    s_extensions.init(backend_context.fGetProc, s_persistent.instance, s_persistent.physical_device, 0, nullptr, 1, device_extensions);
    backend_context.fVkExtensions = &s_extensions;
    s_ycbcr.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SAMPLER_YCBCR_CONVERSION_FEATURES;
    s_ycbcr.samplerYcbcrConversion = VK_FALSE;
    s_features.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
    s_features.pNext = &s_ycbcr;
    backend_context.fDeviceFeatures2 = &s_features;

    Gfx::VulkanContext vulkan_context {};
    vulkan_context.api_version = VK_API_VERSION_1_1;
    vulkan_context.instance = s_persistent.instance;
    vulkan_context.physical_device = s_persistent.physical_device;
    vulkan_context.logical_device = s_persistent.device;
    vulkan_context.graphics_queue = s_persistent.queue;
    vulkan_context.graphics_queue_family = s_persistent.family;
    vulkan_context.can_sample_through_ycbcr_conversion = false;
    backend_context.fMemoryAllocator = Gfx::create_skia_vulkan_memory_allocator(vulkan_context);
    if (!backend_context.fMemoryAllocator) {
        ZC_LOGE("VMA allocator for Skia on the wgpu device failed");
        return false;
    }
    s_persistent.gr = GrDirectContexts::MakeVulkan(backend_context);
    if (!s_persistent.gr) {
        ZC_LOGE("GrDirectContexts::MakeVulkan on the wgpu VkDevice returned null");
        return false;
    }
    int64_t const tg1 = now_us();

    // 4. Wrap wgpu triangle texture T as an SkImage (sampled, layout GENERAL after our raw barrier).
    GrVkImageInfo t_info {};
    t_info.fImage = s_persistent.image_t;
    t_info.fImageTiling = VK_IMAGE_TILING_OPTIMAL;
    t_info.fImageLayout = VK_IMAGE_LAYOUT_GENERAL;
    t_info.fFormat = VK_FORMAT_R8G8B8A8_UNORM;
    t_info.fImageUsageFlags = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    t_info.fSampleCount = 1;
    t_info.fLevelCount = 1;
    t_info.fCurrentQueueFamily = s_persistent.family;
    t_info.fSharingMode = VK_SHARING_MODE_EXCLUSIVE;
    auto tri_texture = GrBackendTextures::MakeVk(static_cast<int>(kTriWidth), static_cast<int>(kTriHeight), t_info);
    s_persistent.tri_image = SkImages::BorrowTextureFrom(s_persistent.gr.get(), tri_texture, kTopLeft_GrSurfaceOrigin, kRGBA_8888_SkColorType, kOpaque_SkAlphaType, nullptr);
    if (!s_persistent.tri_image) {
        ZC_LOGE("Skia BorrowTextureFrom(wgpu triangle VkImage) returned null");
        return false;
    }
    s_persistent.initialized = true;
    ZC_LOGI("Skia Ganesh on wgpu VkDevice ready (maxTextureSize=%d), MakeVulkan=%lldus; total persistent init=%lldus",
        s_persistent.gr->maxTextureSize(), static_cast<long long>(tg1 - tg0), static_cast<long long>(now_us() - t0));
    return true;
}

// ---- HUD: text drawn by Skia over the cube inside the same zero-copy swapchain frame ----
// Font: system DroidSans/Roboto loaded with SkFontMgr_New_Custom_Empty (the compositor has no default
// font manager wired; D2 loads its fonts from Gfx::Typeface data). ASCII + middle-dot strings.
struct HudFonts {
    sk_sp<SkTypeface> regular;
    sk_sp<SkTypeface> bold;
    bool attempted { false };
};

HudFonts& hud_fonts()
{
    static HudFonts fonts;
    if (!fonts.attempted) {
        fonts.attempted = true;
        static sk_sp<SkFontMgr> manager = SkFontMgr_New_Custom_Empty();
        if (manager) {
            for (char const* path : { "/system/fonts/DroidSans.ttf", "/system/fonts/Roboto-Regular.ttf", "/system/fonts/NotoSans-Regular.ttf" }) {
                fonts.regular = manager->makeFromFile(path, 0);
                if (fonts.regular)
                    break;
            }
            for (char const* path : { "/system/fonts/DroidSans-Bold.ttf", "/system/fonts/Roboto-Bold.ttf", "/system/fonts/DroidSans.ttf" }) {
                fonts.bold = manager->makeFromFile(path, 0);
                if (fonts.bold)
                    break;
            }
            if (!fonts.bold)
                fonts.bold = fonts.regular;
        }
        if (fonts.regular)
            ZC_LOGI("HUD: system font loaded (regular=%d bold=%d)", fonts.regular ? 1 : 0, fonts.bold ? 1 : 0);
        else
            ZC_LOGE("HUD: system font not found (DroidSans/Roboto) — text HUD disabled");
    }
    return fonts;
}

void zc_draw_hud(SkCanvas& canvas, uint32_t width, uint32_t height, double ema_ms, int frame_count, double phase_deg)
{
    auto& fonts = hud_fonts();
    if (!fonts.regular)
        return;
    float const scale = std::max(0.55f, std::min(1.0f, static_cast<float>(width) / 1080.0f));
    SkPaint panel_paint;
    panel_paint.setColor(SkColorSetARGB(175, 8, 10, 20));
    panel_paint.setStyle(SkPaint::kFill_Style);
    panel_paint.setAntiAlias(true);
    SkPaint text_paint;
    text_paint.setColor(SkColorSetARGB(245, 245, 245, 245));
    text_paint.setAntiAlias(true);
    SkPaint accent_paint;
    accent_paint.setColor(SkColorSetARGB(255, 255, 214, 10));
    accent_paint.setAntiAlias(true);
    SkFont title_font(fonts.bold ? fonts.bold : fonts.regular, 34.0f * scale);
    title_font.setEdging(SkFont::Edging::kAntiAlias);
    SkFont info_font(fonts.regular, 28.0f * scale);
    info_font.setEdging(SkFont::Edging::kAntiAlias);

    double const fps = ema_ms > 0.0 ? 1000.0 / ema_ms : 0.0;
    char line1[96];
    char line2[160];
    char line3[160];
    snprintf(line1, sizeof(line1), "wgpu 29 \xC2\xB7 zero-copy \xC2\xB7 Limes");
    if (phase_deg < 0.0)
        snprintf(line2, sizeof(line2), "fps %.1f   frame %d   JS WebGPU canvas", fps, frame_count);
    else
        snprintf(line2, sizeof(line2), "fps %.1f   frame %d   phase %.0f deg", fps, frame_count, phase_deg);
    snprintf(line3, sizeof(line3), "%ux%u \xC2\xB7 Skia on wgpu VkDevice -> swapchain", width, height);

    float const w1 = title_font.measureText(line1, strlen(line1), SkTextEncoding::kUTF8);
    float const w2 = info_font.measureText(line2, strlen(line2), SkTextEncoding::kUTF8);
    float const w3 = info_font.measureText(line3, strlen(line3), SkTextEncoding::kUTF8);
    float const pad = 22.0f * scale;
    float const line_height = 42.0f * scale;
    float const x = 20.0f * scale;
    float const y = 20.0f * scale;
    float panel_w = std::max(w1, std::max(w2, w3)) + pad * 2.0f;
    float const max_w = static_cast<float>(width) - x * 2.0f;
    if (panel_w > max_w)
        panel_w = max_w;
    float panel_h = pad * 2.0f + line_height * 3.0f;
    float const max_h = static_cast<float>(height) - y * 2.0f;
    if (panel_h > max_h)
        panel_h = max_h;
    canvas.drawRoundRect(SkRect::MakeXYWH(x, y, panel_w, panel_h), 16.0f * scale, 16.0f * scale, panel_paint);
    float const text_x = x + pad;
    canvas.drawString(line1, text_x, y + pad + title_font.getSize() * 0.86f, title_font, text_paint);
    canvas.drawString(line2, text_x, y + pad + line_height + info_font.getSize() * 0.86f, info_font, accent_paint);
    canvas.drawString(line3, text_x, y + pad + line_height * 2.0f + info_font.getSize() * 0.86f, info_font, text_paint);
}

// Runs one surface's lifetime: VkSurface/VkSwapchain on wgpu's instance/device, Skia draws the wgpu
// triangle into each acquired swapchain image, vkQueuePresentKHR presents. Loops until stop requested.
bool run_layer_for_surface(ANativeWindow* window)
{
    if (!initialize_persistent())
        return false;

    VkInstance const inst = s_persistent.instance;
    VkPhysicalDevice const phys = s_persistent.physical_device;
    VkDevice const dev = s_persistent.device;
    VkQueue const queue = s_persistent.queue;
    uint32_t const family = s_persistent.family;
    VkImage image_t = s_persistent.image_t;

    auto get_inst_proc = [&](char const* name) -> PFN_vkVoidFunction { return vkGetInstanceProcAddr(inst, name); };
    auto create_android_surface = reinterpret_cast<PFN_vkCreateAndroidSurfaceKHR>(get_inst_proc("vkCreateAndroidSurfaceKHR"));
    auto get_caps = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR>(get_inst_proc("vkGetPhysicalDeviceSurfaceCapabilitiesKHR"));
    auto get_formats = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceFormatsKHR>(get_inst_proc("vkGetPhysicalDeviceSurfaceFormatsKHR"));
    auto get_surface_support = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceSupportKHR>(get_inst_proc("vkGetPhysicalDeviceSurfaceSupportKHR"));
    auto destroy_surface = reinterpret_cast<PFN_vkDestroySurfaceKHR>(get_inst_proc("vkDestroySurfaceKHR"));
    auto create_swapchain = reinterpret_cast<PFN_vkCreateSwapchainKHR>(vkGetDeviceProcAddr(dev, "vkCreateSwapchainKHR"));
    auto get_swapchain_images = reinterpret_cast<PFN_vkGetSwapchainImagesKHR>(vkGetDeviceProcAddr(dev, "vkGetSwapchainImagesKHR"));
    auto acquire_next = reinterpret_cast<PFN_vkAcquireNextImageKHR>(vkGetDeviceProcAddr(dev, "vkAcquireNextImageKHR"));
    auto queue_present = reinterpret_cast<PFN_vkQueuePresentKHR>(vkGetDeviceProcAddr(dev, "vkQueuePresentKHR"));
    auto destroy_swapchain = reinterpret_cast<PFN_vkDestroySwapchainKHR>(vkGetDeviceProcAddr(dev, "vkDestroySwapchainKHR"));
    if (!create_android_surface || !get_caps || !get_formats || !create_swapchain || !get_swapchain_images || !acquire_next || !queue_present || !destroy_swapchain || !destroy_surface) {
        ZC_LOGE("missing WSI procs: android_surface=%d caps=%d formats=%d create_swapchain=%d acquire=%d present=%d destroy_swapchain=%d",
            create_android_surface ? 1 : 0, get_caps ? 1 : 0, get_formats ? 1 : 0, create_swapchain ? 1 : 0, acquire_next ? 1 : 0,
            queue_present ? 1 : 0, destroy_swapchain ? 1 : 0);
        return false;
    }

    int64_t const t_run = now_us();
    VkAndroidSurfaceCreateInfoKHR surface_info {};
    surface_info.sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;
    surface_info.window = window;
    VkSurfaceKHR vk_surface = VK_NULL_HANDLE;
    VkResult vr = create_android_surface(inst, &surface_info, nullptr, &vk_surface);
    if (vr != VK_SUCCESS) {
        ZC_LOGE("vkCreateAndroidSurfaceKHR on wgpu VkInstance failed: %d", static_cast<int>(vr));
        return false;
    }
    VkBool32 present_supported = VK_FALSE;
    if (get_surface_support)
        get_surface_support(phys, family, vk_surface, &present_supported);

    VkSurfaceCapabilitiesKHR caps {};
    get_caps(phys, vk_surface, &caps);
    uint32_t format_count = 0;
    get_formats(phys, vk_surface, &format_count, nullptr);
    std::vector<VkSurfaceFormatKHR> formats(format_count);
    if (format_count)
        get_formats(phys, vk_surface, &format_count, formats.data());
    VkSurfaceFormatKHR chosen { VK_FORMAT_R8G8B8A8_UNORM, VK_COLOR_SPACE_SRGB_NONLINEAR_KHR };
    bool found = false;
    for (auto const& f : formats) {
        if (f.format == VK_FORMAT_R8G8B8A8_UNORM) {
            chosen = f;
            found = true;
            break;
        }
    }
    if (!found) {
        for (auto const& f : formats) {
            if (f.format == VK_FORMAT_B8G8R8A8_UNORM) {
                chosen = f;
                found = true;
                break;
            }
        }
    }
    if (!found && !formats.empty())
        chosen = formats[0];
    VkExtent2D extent = caps.currentExtent;
    if (extent.width == UINT32_MAX) {
        extent.width = caps.minImageExtent.width;
        extent.height = caps.minImageExtent.height;
    }
    uint32_t image_count = caps.minImageCount;
    if (caps.maxImageCount > 0 && image_count > caps.maxImageCount)
        image_count = caps.maxImageCount;

    VkSwapchainCreateInfoKHR swapchain_info {};
    swapchain_info.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;
    swapchain_info.surface = vk_surface;
    swapchain_info.minImageCount = image_count;
    swapchain_info.imageFormat = chosen.format;
    swapchain_info.imageColorSpace = chosen.colorSpace;
    swapchain_info.imageExtent = extent;
    swapchain_info.imageArrayLayers = 1;
    swapchain_info.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    swapchain_info.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE;
    swapchain_info.preTransform = (caps.supportedTransforms & VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR) ? VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR : caps.currentTransform;
    swapchain_info.compositeAlpha = (caps.supportedCompositeAlpha & VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR) ? VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR : VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;
    swapchain_info.presentMode = VK_PRESENT_MODE_FIFO_KHR;
    swapchain_info.clipped = VK_TRUE;
    VkSwapchainKHR swapchain = VK_NULL_HANDLE;
    vr = create_swapchain(dev, &swapchain_info, nullptr, &swapchain);
    if (vr != VK_SUCCESS) {
        ZC_LOGE("vkCreateSwapchainKHR on wgpu VkDevice failed: %d", static_cast<int>(vr));
        destroy_surface(inst, vk_surface, nullptr);
        return false;
    }
    uint32_t actual_count = 0;
    get_swapchain_images(dev, swapchain, &actual_count, nullptr);
    std::vector<VkImage> swap_images(actual_count);
    if (actual_count)
        get_swapchain_images(dev, swapchain, &actual_count, swap_images.data());
    ZC_LOGI("surface+swapchain on wgpu VkDevice: %ux%u images=%u format=%d FIFO preTransform=%d presentSupported=%d; surface+swapchain=%lldus",
        extent.width, extent.height, actual_count, static_cast<int>(chosen.format), static_cast<int>(swapchain_info.preTransform),
        present_supported ? 1 : 0, static_cast<long long>(now_us() - t_run));

    // A1 3D: the wgpu cube render target follows the swapchain extent (portrait 1080x2328, landscape
    // 2328x1008, inline canvas rect...), so perspective/aspect stay correct and the Skia blit is 1:1.
    {
        int64_t const t_resize0 = now_us();
        s_persistent.tri_image = nullptr; // drop the SkImage wrapping the old T before zc_resize replaces it
        WgpuPocZc const resized = wgpu_poc_zc_resize(extent.width, extent.height);
        if (!resized.ok) {
            ZC_LOGE("wgpu_poc_zc_resize(%ux%u) failed: %s", extent.width, extent.height, reinterpret_cast<char const*>(resized.error));
            destroy_swapchain(dev, swapchain, nullptr);
            destroy_surface(inst, vk_surface, nullptr);
            return false;
        }
        image_t = reinterpret_cast<VkImage>(static_cast<uintptr_t>(resized.image_t));
        s_persistent.image_t = image_t;
        s_persistent.tri_width = extent.width;
        s_persistent.tri_height = extent.height;
        GrVkImageInfo r_info {};
        r_info.fImage = image_t;
        r_info.fImageTiling = VK_IMAGE_TILING_OPTIMAL;
        r_info.fImageLayout = VK_IMAGE_LAYOUT_GENERAL;
        r_info.fFormat = VK_FORMAT_R8G8B8A8_UNORM;
        r_info.fImageUsageFlags = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        r_info.fSampleCount = 1;
        r_info.fLevelCount = 1;
        r_info.fCurrentQueueFamily = family;
        r_info.fSharingMode = VK_SHARING_MODE_EXCLUSIVE;
        auto r_texture = GrBackendTextures::MakeVk(static_cast<int>(extent.width), static_cast<int>(extent.height), r_info);
        s_persistent.tri_image = SkImages::BorrowTextureFrom(s_persistent.gr.get(), r_texture, kTopLeft_GrSurfaceOrigin, kRGBA_8888_SkColorType, kOpaque_SkAlphaType, nullptr);
        if (!s_persistent.tri_image) {
            ZC_LOGE("Skia BorrowTextureFrom(resized wgpu cube VkImage) returned null");
            destroy_swapchain(dev, swapchain, nullptr);
            destroy_surface(inst, vk_surface, nullptr);
            return false;
        }
        ZC_LOGI("3D target: %ux%u (cube MVP aspect follows the layer size), zc_resize+rewrap=%lldus", extent.width, extent.height, static_cast<long long>(now_us() - t_resize0));
    }

    VkCommandPool pool = VK_NULL_HANDLE;
    VkCommandPoolCreateInfo pool_info {};
    pool_info.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
    pool_info.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    pool_info.queueFamilyIndex = family;
    if (vkCreateCommandPool(dev, &pool_info, nullptr, &pool) != VK_SUCCESS) {
        ZC_LOGE("vkCreateCommandPool on wgpu VkDevice failed");
        destroy_swapchain(dev, swapchain, nullptr);
        destroy_surface(inst, vk_surface, nullptr);
        return false;
    }

    SkPaint src_paint;
    src_paint.setBlendMode(SkBlendMode::kSrc);
    SkPaint yellow_stroke;
    yellow_stroke.setColor(SkColorSetARGB(255, 255, 214, 10));
    yellow_stroke.setStyle(SkPaint::kStroke_Style);
    yellow_stroke.setStrokeWidth(8.0f);
    SkPaint yellow_fill = yellow_stroke;
    yellow_fill.setStyle(SkPaint::kFill_Style);
    SkSamplingOptions const sampling(SkFilterMode::kLinear, SkMipmapMode::kNone);
    uint32_t const tri_w = s_persistent.tri_width;
    uint32_t const tri_h = s_persistent.tri_height;
    SkRect const src_rect = SkRect::MakeWH(static_cast<float>(tri_w), static_cast<float>(tri_h));
    SkRect const full_rect = SkRect::MakeWH(static_cast<float>(extent.width), static_cast<float>(extent.height));

    std::vector<sk_sp<SkSurface>> swap_surfaces(swap_images.size());

    std::vector<double> frame_ms;
    double sum_wgpu = 0, sum_barrier = 0, sum_acquire = 0, sum_draw = 0, sum_flush = 0, sum_idle = 0, sum_present = 0;
    int window_frames = 0;
    int total_frames = 0;
    double window_min = 1e9, window_max = 0;
    double hud_ema_ms = 0.0;
    int64_t const loop_start = now_us();
    int64_t window_start = loop_start;
    bool first_frame_logged = false;
    bool failed = false;
    int64_t const t_first_frame_start = loop_start;

    // I2: per-canvas WebGPU texture state: a JS WebGPU canvas switches the layer from the cube to it.
    // I5: per-canvas texture wrappers (one layer surface can show several WebGPU canvases).
    struct CanvasDrawState {
        uint64_t image { 0 };
        uint32_t width { 0 };
        uint32_t height { 0 };
        bool in_general { false };
        sk_sp<SkImage> sk_image;
    };
    std::unordered_map<uint64_t, CanvasDrawState> canvas_states;
    bool s_logged_first_canvas_exec = false;
    bool s_logged_canvas_mode = false;

    while (!s_stop_requested.load()) {
        int64_t const f0 = now_us();
        // I2: drain WebGPU JS command text queued by the compositor's IPC handler and run it on the wgpu
        // device here, on the layer thread (so wgpu/queue use stays single-threaded).
        {
            std::vector<PendingBatch> pending;
            {
                std::lock_guard<std::mutex> lock(s_pending_mutex);
                if (!s_pending_batches.empty())
                    pending.swap(s_pending_batches);
            }
            for (auto& batch : pending) {
                if (batch.data.empty())
                    continue;
                int32_t const executed = wgpu_poc_gpu_execute(batch.canvas_id, batch.data.data(), batch.data.size());
                if (executed < 0)
                    ZC_LOGE("I2: wgpu_poc_gpu_execute failed (%d) for %zu command bytes (canvas %llu)", executed, batch.data.size(), static_cast<unsigned long long>(batch.canvas_id));
                else if (!s_logged_first_canvas_exec) {
                    s_logged_first_canvas_exec = true;
                    ZC_LOGI("I2: JS WebGPU commands executed: %zu bytes, %d pass(es) rendered into the canvas texture", batch.data.size(), executed);
                }
            }
        }
        // A5: raised from 8 to 32 canvases per page. The VM keeps every canvas (HashMap, unlimited),
        // the UI sends the layout for every canvas, and the draw loop below uses all entries of this
        // array; only this fixed-size buffer capped the layer at 8 before A5.
        constexpr uint32_t MAX_LAYER_CANVASES = 32;
        uint64_t canvas_ids[MAX_LAYER_CANVASES] = {};
        uint32_t const canvas_count = wgpu_poc_gpu_canvas_ids(canvas_ids, MAX_LAYER_CANVASES);
        std::vector<LayerRect> layout;
        {
            std::lock_guard<std::mutex> lock(s_layout_mutex);
            layout = s_layout;
        }
        bool canvas_mode = canvas_count > 0;
        bool barrier_ok = true;
        if (canvas_mode) {
            for (uint32_t ci = 0; ci < canvas_count; ++ci) {
                uint64_t const cid = canvas_ids[ci];
                uint64_t const image = wgpu_poc_gpu_canvas_image(cid);
                uint32_t const cw = wgpu_poc_gpu_canvas_width(cid);
                uint32_t const ch = wgpu_poc_gpu_canvas_height(cid);
                int32_t const dirty = wgpu_poc_gpu_take_dirty(cid);
                if (image == 0 || cw == 0 || ch == 0)
                    continue;
                auto& st = canvas_states[cid];
                if (st.image != image) {
                    st.image = image;
                    st.width = cw;
                    st.height = ch;
                    st.in_general = false;
                    GrVkImageInfo c_info {};
                    c_info.fImage = reinterpret_cast<VkImage>(static_cast<uintptr_t>(image));
                    c_info.fImageTiling = VK_IMAGE_TILING_OPTIMAL;
                    c_info.fImageLayout = VK_IMAGE_LAYOUT_GENERAL;
                    c_info.fFormat = VK_FORMAT_R8G8B8A8_UNORM;
                    c_info.fImageUsageFlags = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
                    c_info.fSampleCount = 1;
                    c_info.fLevelCount = 1;
                    c_info.fCurrentQueueFamily = family;
                    c_info.fSharingMode = VK_SHARING_MODE_EXCLUSIVE;
                    auto c_texture = GrBackendTextures::MakeVk(static_cast<int>(cw), static_cast<int>(ch), c_info);
                    st.sk_image = SkImages::BorrowTextureFrom(s_persistent.gr.get(), c_texture, kTopLeft_GrSurfaceOrigin, kRGBA_8888_SkColorType, kOpaque_SkAlphaType, nullptr);
                    if (!st.sk_image) {
                        ZC_LOGE("I2: Skia BorrowTextureFrom(canvas VkImage 0x%llx) returned null", static_cast<unsigned long long>(image));
                        failed = true;
                        break;
                    }
                }
                if (dirty != 0 || !st.in_general) {
                    barrier_ok = image_barrier(dev, queue, pool, reinterpret_cast<VkImage>(static_cast<uintptr_t>(image)), VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL,
                        VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
                        VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_ACCESS_SHADER_READ_BIT);
                    if (barrier_ok)
                        st.in_general = true;
                }
                if (!barrier_ok) {
                    ZC_LOGE("barrier failed at frame %d (canvas %llu)", total_frames, static_cast<unsigned long long>(cid));
                    failed = true;
                    break;
                }
            }
            if (failed)
                break;
            if (!s_logged_canvas_mode) {
                s_logged_canvas_mode = true;
                auto const& first = canvas_states[canvas_ids[0]];
                ZC_LOGI("I2: canvas mode: %u JS WebGPU canvas texture(s) (%ux%u first, VkImage 0x%llx) -> Skia -> swapchain %ux%u",
                    canvas_count, first.width, first.height, static_cast<unsigned long long>(first.image), extent.width, extent.height);
            }
        } else {
            int64_t const cube_us = wgpu_poc_zc_render_t();
            if (cube_us < 0) {
                ZC_LOGE("wgpu_poc_zc_render_t failed at frame %d", total_frames);
                failed = true;
                break;
            }
            barrier_ok = image_barrier(dev, queue, pool, image_t, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL,
                VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
                VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_ACCESS_SHADER_READ_BIT);
        }
        if (!barrier_ok) {
            ZC_LOGE("barrier failed at frame %d (%s)", total_frames, canvas_mode ? "canvas" : "T");
            failed = true;
            break;
        }
        int64_t const f1 = now_us();
        int64_t const f2 = f1;
        uint32_t image_index = 0;
        vr = acquire_next(dev, swapchain, UINT64_MAX, VK_NULL_HANDLE, VK_NULL_HANDLE, &image_index);
        if (vr == VK_ERROR_OUT_OF_DATE_KHR) {
            ZC_LOGI("swapchain out of date at frame %d (surface resized?); stopping layer run, waiting for new Surface", total_frames);
            break;
        }
        if (vr != VK_SUCCESS && vr != VK_SUBOPTIMAL_KHR) {
            ZC_LOGE("vkAcquireNextImageKHR failed at frame %d: %d", total_frames, static_cast<int>(vr));
            failed = true;
            break;
        }
        int64_t const f3 = now_us();
        if (image_index >= swap_surfaces.size()) {
            ZC_LOGE("swapchain image index %u out of range (%zu)", image_index, swap_surfaces.size());
            failed = true;
            break;
        }
        auto& sk_surface = swap_surfaces[image_index];
        if (!sk_surface) {
            GrVkImageInfo image_info {};
            image_info.fImage = swap_images[image_index];
            image_info.fImageTiling = VK_IMAGE_TILING_OPTIMAL;
            image_info.fImageLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            image_info.fFormat = chosen.format;
            image_info.fImageUsageFlags = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
            image_info.fSampleCount = 1;
            image_info.fLevelCount = 1;
            image_info.fCurrentQueueFamily = VK_QUEUE_FAMILY_IGNORED;
            image_info.fSharingMode = VK_SHARING_MODE_EXCLUSIVE;
            auto render_target = GrBackendRenderTargets::MakeVk(static_cast<int>(extent.width), static_cast<int>(extent.height), image_info);
            SkColorType const color_type = chosen.format == VK_FORMAT_B8G8R8A8_UNORM ? kBGRA_8888_SkColorType : kRGBA_8888_SkColorType;
            sk_surface = SkSurfaces::WrapBackendRenderTarget(s_persistent.gr.get(), render_target, kTopLeft_GrSurfaceOrigin, color_type, nullptr, nullptr);
            if (!sk_surface) {
                ZC_LOGE("WrapBackendRenderTarget(swapchain image %u) failed", image_index);
                failed = true;
                break;
            }
        }
        auto* canvas = sk_surface->getCanvas();
        canvas->clear(SK_ColorBLACK);
        if (canvas_mode) {
            for (uint32_t ci = 0; ci < canvas_count; ++ci) {
                auto it = canvas_states.find(canvas_ids[ci]);
                if (it == canvas_states.end() || !it->second.sk_image)
                    continue;
                auto const& st = it->second;
                SkRect dst = full_rect;
                if (ci < layout.size()) {
                    LayerRect const& r = layout[ci];
                    float x0 = std::max(0.0f, static_cast<float>(r.x));
                    float y0 = std::max(0.0f, static_cast<float>(r.y));
                    float x1 = std::min(static_cast<float>(extent.width), static_cast<float>(r.x + r.w));
                    float y1 = std::min(static_cast<float>(extent.height), static_cast<float>(r.y + r.h));
                    if (x1 <= x0 || y1 <= y0)
                        continue;
                    dst = SkRect::MakeLTRB(x0, y0, x1, y1);
                }
                SkRect const c_src = SkRect::MakeWH(static_cast<float>(st.width), static_cast<float>(st.height));
                canvas->drawImageRect(st.sk_image.get(), c_src, dst, sampling, &src_paint, SkCanvas::kStrict_SrcRectConstraint);
            }
        } else {
            canvas->drawImageRect(s_persistent.tri_image.get(), src_rect, full_rect, sampling, &src_paint, SkCanvas::kStrict_SrcRectConstraint);
        }
        canvas->drawRect(SkRect::MakeXYWH(16.0f, 16.0f, static_cast<float>(extent.width) - 32.0f, static_cast<float>(extent.height) - 32.0f), yellow_stroke);
        if (!canvas_mode)
            canvas->drawRect(SkRect::MakeXYWH(32.0f, static_cast<float>(extent.height) - 88.0f, 420.0f, 24.0f), yellow_fill);
        // HUD drawn by Skia into the same swapchain image: cube phase, or "JS WebGPU canvas" in canvas mode.
        zc_draw_hud(*canvas, extent.width, extent.height, hud_ema_ms, total_frames + 1, canvas_mode ? -1.0 : static_cast<double>(wgpu_poc_zc_phase_deg()));
        int64_t const f4 = now_us();
        GrFlushInfo flush_info;
        s_persistent.gr->flush(sk_surface.get(), SkSurfaces::BackendSurfaceAccess::kPresent, flush_info);
        s_persistent.gr->submit();
        int64_t const f5 = now_us();
        vkQueueWaitIdle(queue);
        int64_t const f6 = now_us();
        VkPresentInfoKHR present_info {};
        present_info.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
        present_info.swapchainCount = 1;
        present_info.pSwapchains = &swapchain;
        present_info.pImageIndices = &image_index;
        vr = queue_present(queue, &present_info);
        if (vr == VK_ERROR_OUT_OF_DATE_KHR) {
            ZC_LOGI("vkQueuePresentKHR out of date at frame %d; stopping layer run", total_frames);
            break;
        }
        if (vr != VK_SUCCESS && vr != VK_SUBOPTIMAL_KHR) {
            ZC_LOGE("vkQueuePresentKHR failed at frame %d: %d", total_frames, static_cast<int>(vr));
            failed = true;
            break;
        }
        int64_t const f7 = now_us();

        double const frame = (f7 - f0) / 1000.0;
        frame_ms.push_back(frame);
        hud_ema_ms = hud_ema_ms <= 0.0 ? frame : hud_ema_ms * 0.9 + frame * 0.1;
        window_min = std::min(window_min, frame);
        window_max = std::max(window_max, frame);
        sum_wgpu += (f1 - f0) / 1000.0;
        sum_barrier += (f2 - f1) / 1000.0;
        sum_acquire += (f3 - f2) / 1000.0;
        sum_draw += (f4 - f3) / 1000.0;
        sum_flush += (f5 - f4) / 1000.0;
        sum_idle += (f6 - f5) / 1000.0;
        sum_present += (f7 - f6) / 1000.0;
        window_frames += 1;
        total_frames += 1;

        if (!first_frame_logged) {
            first_frame_logged = true;
            ZC_LOGI("first frame presented: %ux%u swapchain image %u, image_t=0x%llx, start->first_present=%lldus",
                extent.width, extent.height, image_index, static_cast<unsigned long long>(reinterpret_cast<uintptr_t>(image_t)), static_cast<long long>(f7 - t_first_frame_start));
        }
        if (window_frames >= kStatsWindowFrames) {
            int64_t const window_end = now_us();
            ZC_LOGI("stats: frames=%d wall=%.0fms => avg=%.2f ms/frame (%.1f fps) min=%.2f max=%.2f | breakdown avg ms: wgpu=%.2f barrier=%.2f acquire=%.2f draw=%.2f flush(kPresent)=%.2f idle=%.2f present=%.2f | cube phase=%.1fdeg zc_frame=%llu",
                window_frames, (window_end - window_start) / 1000.0, window_frames == 0 ? 0.0 : (window_end - window_start) / 1000.0 / window_frames,
                1000.0 * window_frames / static_cast<double>((window_end - window_start) / 1000.0), window_min, window_max,
                sum_wgpu / window_frames, sum_barrier / window_frames, sum_acquire / window_frames, sum_draw / window_frames,
                sum_flush / window_frames, sum_idle / window_frames, sum_present / window_frames,
                canvas_mode ? -1.0 : static_cast<double>(wgpu_poc_zc_phase_deg()), static_cast<unsigned long long>(wgpu_poc_zc_frame_index()));
            window_frames = 0;
            window_min = 1e9;
            window_max = 0;
            sum_wgpu = sum_barrier = sum_acquire = sum_draw = sum_flush = sum_idle = sum_present = 0;
            window_start = window_end;
        }
    }
    int64_t const loop_end = now_us();

    double total_avg = 0;
    double p50 = 0, p95 = 0;
    if (total_frames > 0) {
        std::vector<double> sorted = frame_ms;
        std::sort(sorted.begin(), sorted.end());
        double sum = 0;
        for (double v : frame_ms)
            sum += v;
        total_avg = sum / total_frames;
        p50 = sorted[total_frames / 2];
        p95 = sorted[std::min(total_frames - 1, static_cast<int>(total_frames * 0.95))];
    }
    ZC_LOGI("run end: frames=%d wall=%.0fms avg=%.2f ms/frame (%.1f fps) p50=%.2f p95=%.2f%s",
        total_frames, (loop_end - loop_start) / 1000.0, total_avg, total_avg > 0 ? 1000.0 / total_avg : 0.0, p50, p95,
        failed ? " [stopped after error]" : (s_stop_requested.load() ? " [stop requested]" : " [swapchain out of date]"));

    // Tear down per-surface resources in a safe order: Skia wrappers -> swapchain -> surface -> pool.
    swap_surfaces.clear();
    vkQueueWaitIdle(queue);
    vkDestroyCommandPool(dev, pool, nullptr);
    destroy_swapchain(dev, swapchain, nullptr);
    destroy_surface(inst, vk_surface, nullptr);
    return !failed && total_frames > 0;
}

void worker_main(ANativeWindow* window)
{
    s_running.store(true);
    int64_t const t0 = now_us();
    // I5: auto mode — the UI starts the layer when a WebGPU canvas appears; only an explicit opt-out
    // flag (or legacy flag) decides here.
    bool const auto_allowed = access("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/webgpu-layer-off.flag", F_OK) != 0;
    if (flag_present() || auto_allowed) {
        bool const ok = run_layer_for_surface(window);
        ZC_LOGI("WGPU_ZC_LAYER result: %s (zero-copy layer on wgpu VkDevice; no AHB, no CPU copies; total=%lldus)",
            ok ? "PRESENTED" : "NO FRAMES", static_cast<long long>(now_us() - t0));
    } else {
        ZC_LOGI("webgpu-layer.flag disappeared before start; layer not started");
    }
    ANativeWindow_release(window);
    s_running.store(false);
}

} // namespace

bool webgpu_layer_enabled()
{
    return flag_present();
}

bool webgpu_layer_running()
{
    return s_running.load();
}

bool start_webgpu_layer(ANativeWindow* window)
{
    if (!window)
        return false;
    // I5: auto mode — the UI starts the layer when a real WebGPU canvas is found and no legacy flag is
    // present. An explicit webgpu-layer-off.flag opts out (debug/override).
    static char const* const s_off_flag_path = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/webgpu-layer-off.flag";
    if (!flag_present() && access(s_off_flag_path, F_OK) == 0) {
        ZC_LOGE("start_webgpu_layer: webgpu-layer-off.flag is present; refusing to start");
        ANativeWindow_release(window);
        return false;
    }
    std::lock_guard<std::mutex> lock(s_control_mutex);
    if (s_worker.joinable()) {
        s_stop_requested.store(true);
        s_worker.join();
    }
    s_stop_requested.store(false);
    s_worker = std::thread(worker_main, window);
    ZC_LOGI("start_webgpu_layer: worker thread started");
    return true;
}

void stop_webgpu_layer()
{
    std::lock_guard<std::mutex> lock(s_control_mutex);
    s_stop_requested.store(true);
    if (s_worker.joinable()) {
        s_worker.join();
        ZC_LOGI("stop_webgpu_layer: worker joined");
    }
}

}

// ---- I2: WebGPU canvas command queue (WebContent -> compositor) ----
// The compositor's Rust IPC handler (core/messages.rs: webgpu_commands) calls this. The bytes are
// queued here and drained/executed by the layer worker thread each frame (wgpu_poc_gpu_execute), so
// all wgpu and raw-queue use stays on that one thread.
namespace AndroidVulkan {
// I5: the UI sends the per-canvas layout (surface pixels relative to the union rect) via JNI.
void webgpu_layer_set_layout(int32_t const* rects, size_t count)
{
    std::lock_guard<std::mutex> lock(s_layout_mutex);
    s_layout.clear();
    for (size_t i = 0; i + 3 < count * 4; i += 4)
        s_layout.push_back(LayerRect { rects[i], rects[i + 1], rects[i + 2], rects[i + 3] });
}

// I4: the compositor Rust IPC handler (core/messages.rs: webgpu_readback_mailbox) hands the
// VM's readback mailbox (shared memory) here.
extern "C" void web_webgpu_readback_mailbox(uint8_t* data, size_t len)
{
    ZC_LOGI("I4: readback mailbox registered: ptr=%p len=%zu", data, len);
    wgpu_poc_set_readback_mailbox(data, len);
}

extern "C" void web_webgpu_commands(uint64_t canvas_id, uint8_t const* data, size_t len)
{
    if (!data || len == 0)
        return;
    std::lock_guard<std::mutex> lock(s_pending_mutex);
    if (!s_any_commands_received) {
        s_any_commands_received = true;
        ZC_LOGI("I2: first WebGPU command buffer arrived from WebContent: canvas_id=%llu, %zu bytes", static_cast<unsigned long long>(canvas_id), len);
    }
    s_pending_canvas_id = canvas_id;
    if (!s_pending_batches.empty() && s_pending_batches.back().canvas_id == canvas_id)
        s_pending_batches.back().data.insert(s_pending_batches.back().data.end(), data, data + len);
    else
        s_pending_batches.push_back(PendingBatch { canvas_id, std::vector<uint8_t>(data, data + len) });
}
}
