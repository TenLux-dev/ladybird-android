/*
 * WebGPU Q6 integration spike (Limes 0.4.9): wgpu 29 -> readback -> AHB -> D2 Skia -> swapchain.
 *
 * Runs on the compositor's frame thread inside SwapchainSurface::flush_and_present(), right
 * before the composed Limes frame is flushed and vkQueuePresentKHR'd. Everything is lazy and
 * gated by webgpu-spike.flag:
 *
 *   1. wgpu 29 (Rust staticlib proven in webgpu/poc-049) renders an offscreen 1080x1900 triangle
 *      (WGSL -> SPIR-V, Vulkan) and reads the RGBA rows back (stride 4352).
 *   2. The rows are copied into an AHardwareBuffer with AHardwareBuffer_lockAndGetInfo (stride
 *      aware; the AHB is allocated here, not passed over Binder — the old AHB-share demo's
 *      HardwareBuffer-in-Intent transfer fails on Android 14 with fcntl(F_DUPFD_CLOEXEC)).
 *   3. The AHB is imported on the compositor's shared VkDevice through the D2
 *      HardwareBufferSurface::create_with_external_buffer() (external VkImage + SkSurface on the
 *      same GrDirectContext as the swapchain canvas). Skia draws a yellow frame/bar into the AHB.
 *   4. makeImageSnapshot() gives an SkImage that references that VkImage; the next frames draw it
 *      with drawImageRect over the page frame before flush/present.
 */

#include "WebGpuSpike.h"

#include <Compositor/AndroidHardwareBufferSurface.h>
#include <Compositor/SkiaBackendContext.h>

#include <AK/Format.h>
#include <AK/OwnPtr.h>

#include <core/SkCanvas.h>
#include <core/SkColor.h>
#include <core/SkImage.h>
#include <core/SkPaint.h>
#include <core/SkRect.h>
#include <core/SkSamplingOptions.h>
#include <core/SkSurface.h>

#include <android/hardware_buffer.h>
#include <android/log.h>
#include <time.h>
#include <unistd.h>

#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <vector>

#include "wgpu_poc.h"

#define WGPU_LIMES_TAG "WGPU_LIMES"
#define WGPU_LIMES_LOGI(...) __android_log_print(ANDROID_LOG_INFO, WGPU_LIMES_TAG, __VA_ARGS__)
#define WGPU_LIMES_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, WGPU_LIMES_TAG, __VA_ARGS__)

namespace AndroidVulkan {

namespace {

char const* const s_flag_path = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/webgpu-spike.flag";

// Overlay image: 1080x1900 drawn at the top margin 350 on the 1080x2328 swapchain, so the Limes
// search/URL bar above and the bottom toolbar below stay visible (it is the Limes window).
constexpr uint32_t kOverlayWidth = 1080;
constexpr uint32_t kOverlayHeight = 1900;
constexpr float kOverlayTop = 350.0f;

int64_t now_us()
{
    timespec ts {};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1000000LL + static_cast<int64_t>(ts.tv_nsec) / 1000;
}

long read_pss_kb()
{
    FILE* file = fopen("/proc/self/smaps_rollup", "r");
    if (!file)
        file = fopen("/proc/self/status", "r");
    if (!file)
        return -1;
    char line[512];
    long value = -1;
    while (fgets(line, sizeof(line), file)) {
        if (strncmp(line, "Pss:", 4) == 0 || strncmp(line, "VmRSS:", 6) == 0) {
            value = atol(strchr(line, ':') + 1);
            break;
        }
    }
    fclose(file);
    return value;
}

enum class Phase {
    Uninitialized,
    Disabled,
    Ready,
    Failed,
};

struct OverlayState {
    Phase phase { Phase::Uninitialized };
    GrDirectContext* context { nullptr };
    sk_sp<SkImage> image;
    OwnPtr<HardwareBufferSurface> surface;
    AHardwareBuffer* ahb { nullptr };
    uint64_t frames_drawn { 0 };
};

OverlayState& overlay_state()
{
    // Intentionally leaked: the SkImage/VkImage/AHB must not be torn down during static
    // destruction after the compositor's Vulkan device is gone (Mali teardown crashes).
    static OverlayState* state = new OverlayState();
    return *state;
}

void reset_overlay(OverlayState& state)
{
    state.image = nullptr;
    state.surface = nullptr;
    state.context = nullptr;
    if (state.ahb) {
        AHardwareBuffer_release(state.ahb);
        state.ahb = nullptr;
    }
    state.phase = Phase::Uninitialized;
}

// One-time: wgpu render -> readback -> AHB -> D2 HardwareBufferSurface (Skia) -> SkImage snapshot.
bool initialize_overlay(OverlayState& state, Gfx::SkiaBackendContext& backend)
{
    int64_t const t_start = now_us();
    long const pss_before = read_pss_kb();

    // ---- 1. wgpu 29: WGSL triangle -> offscreen VkImage -> copy_texture_to_buffer -> map ----
    size_t const bytes_per_row = (static_cast<size_t>(kOverlayWidth) * 4 + 255) / 256 * 256;
    std::vector<uint8_t> pixels(bytes_per_row * kOverlayHeight);
    int64_t const t_wgpu0 = now_us();
    WgpuPocResult const result = wgpu_poc_render(kOverlayWidth, kOverlayHeight, pixels.data(), pixels.size());
    int64_t const t_wgpu1 = now_us();
    WGPU_LIMES_LOGI("WGPU: ok=%d adapter=\"%s\" backend=%u device_type=%u size=%ux%u bytes_per_row=%u | adapter=%lldus device=%lldus pipeline=%lldus submit=%lldus readback=%lldus copy=%lldus total=%lldus (wall %lldus)",
        result.ok, reinterpret_cast<char const*>(result.adapter_name), result.backend, result.device_type, result.width, result.height, result.bytes_per_row,
        static_cast<long long>(result.adapter_us), static_cast<long long>(result.device_us), static_cast<long long>(result.pipeline_us),
        static_cast<long long>(result.submit_us), static_cast<long long>(result.readback_us), static_cast<long long>(result.copy_us),
        static_cast<long long>(result.total_us), static_cast<long long>(t_wgpu1 - t_wgpu0));
    WGPU_LIMES_LOGI("WGPU: readback probes center=(%u,%u,%u,%u) corner=(%u,%u,%u) error=\"%s\"",
        result.center_r, result.center_g, result.center_b, result.center_a, result.corner_r, result.corner_g, result.corner_b,
        reinterpret_cast<char const*>(result.error));
    if (!result.ok) {
        WGPU_LIMES_LOGE("wgpu_poc_render failed: %s", reinterpret_cast<char const*>(result.error));
        return false;
    }

    // ---- 2. AHardwareBuffer_allocate + lockAndGetInfo(stride) + row copy (CPU seam) ----
    int64_t const t_ahb0 = now_us();
    AHardwareBuffer_Desc desc {};
    desc.width = kOverlayWidth;
    desc.height = kOverlayHeight;
    desc.layers = 1;
    desc.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    desc.usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT
        | AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN | AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN;
    AHardwareBuffer* ahb = nullptr;
    int rc = AHardwareBuffer_allocate(&desc, &ahb);
    if (rc != 0 || !ahb) {
        WGPU_LIMES_LOGE("AHB: AHardwareBuffer_allocate failed: %d", rc);
        return false;
    }
    AHardwareBuffer_Desc got {};
    AHardwareBuffer_describe(ahb, &got);
    void* locked = nullptr;
    int32_t bytes_per_pixel = 0;
    int32_t bytes_per_stride = 0;
    int64_t const t_lock0 = now_us();
    rc = AHardwareBuffer_lockAndGetInfo(ahb, AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN, -1, nullptr, &locked, &bytes_per_pixel, &bytes_per_stride);
    int64_t const t_lock1 = now_us();
    if (rc != 0 || !locked) {
        WGPU_LIMES_LOGE("AHB: AHardwareBuffer_lockAndGetInfo(CPU_WRITE_OFTEN) failed: %d", rc);
        AHardwareBuffer_release(ahb);
        return false;
    }
    for (uint32_t y = 0; y < kOverlayHeight; ++y)
        memcpy(static_cast<uint8_t*>(locked) + static_cast<size_t>(y) * static_cast<size_t>(bytes_per_stride),
            pixels.data() + static_cast<size_t>(y) * bytes_per_row, static_cast<size_t>(kOverlayWidth) * 4);
    AHardwareBuffer_unlock(ahb, nullptr);
    int64_t const t_ahb1 = now_us();
    WGPU_LIMES_LOGI("AHB: allocated %ux%u format=R8G8B8A8_UNORM usage=0x%llx; lock: bytesPerPixel=%d bytesPerStride=%d (describe stride=%u px, wgpu bpr=%zu); lock=%lldus copy=%lldus",
        got.width, got.height, static_cast<unsigned long long>(desc.usage), bytes_per_pixel, bytes_per_stride, got.stride, bytes_per_row,
        static_cast<long long>(t_lock1 - t_lock0), static_cast<long long>(t_ahb1 - t_lock1));

    // Probe AHB back through CPU_READ_OFTEN: must match the wgpu readback probes.
    {
        void* probe_ptr = nullptr;
        int32_t probe_bpp = 0;
        int32_t probe_stride = 0;
        if (AHardwareBuffer_lockAndGetInfo(ahb, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, nullptr, &probe_ptr, &probe_bpp, &probe_stride) == 0 && probe_ptr) {
            auto const* base = static_cast<uint8_t const*>(probe_ptr);
            auto const* center = base + static_cast<size_t>(kOverlayHeight / 2) * static_cast<size_t>(probe_stride) + static_cast<size_t>(kOverlayWidth / 2) * 4;
            WGPU_LIMES_LOGI("AHB probes: corner=(%u,%u,%u) center=(%u,%u,%u,%u)", base[0], base[1], base[2], center[0], center[1], center[2], center[3]);
            AHardwareBuffer_unlock(ahb, nullptr);
        }
    }

    // ---- 3. D2 path: AHB -> VkImage (external memory) -> SkSurface on the swapchain's context ----
    int64_t const t_d2_0 = now_us();
    auto* device = shared_device();
    if (!device) {
        WGPU_LIMES_LOGE("D2: shared Vulkan device is not available");
        AHardwareBuffer_release(ahb);
        return false;
    }
    auto surface_or_error = HardwareBufferSurface::create_with_external_buffer(*device, backend,
        Gfx::IntSize { static_cast<int>(kOverlayWidth), static_cast<int>(kOverlayHeight) }, ahb);
    if (surface_or_error.is_error()) {
        WGPU_LIMES_LOGE("D2: HardwareBufferSurface::create_with_external_buffer failed (AHB import / Skia wrap)");
        AHardwareBuffer_release(ahb);
        return false;
    }
    OwnPtr<HardwareBufferSurface> surface = move(surface_or_error.value());
    int64_t const t_d2_1 = now_us();

    // Skia (compositor's Ganesh context, shared VkDevice) draws on top of the wgpu pixels in the
    // same AHB: a yellow frame + a bar in the bottom-left. Proof that D2/Skia really owns the
    // AHB after the CPU copy (and not just the HardwareBitmap path).
    auto& canvas = surface->canvas();
    SkPaint paint;
    paint.setColor(SkColorSetARGB(255, 255, 214, 10));
    paint.setStyle(SkPaint::kStroke_Style);
    paint.setStrokeWidth(8.0f);
    canvas.drawRect(SkRect::MakeXYWH(16.0f, 16.0f, static_cast<float>(kOverlayWidth) - 32.0f, static_cast<float>(kOverlayHeight) - 32.0f), paint);
    paint.setStyle(SkPaint::kFill_Style);
    canvas.drawRect(SkRect::MakeXYWH(32.0f, static_cast<float>(kOverlayHeight) - 88.0f, 420.0f, 24.0f), paint);
    int64_t const t_draw = now_us();
    surface->flush_and_wait();
    int64_t const t_flush = now_us();

    auto image = surface->sk_surface_ptr()->makeImageSnapshot();
    if (!image) {
        WGPU_LIMES_LOGE("D2: makeImageSnapshot() of the AHB SkSurface returned null");
        AHardwareBuffer_release(ahb);
        return false;
    }
    int64_t const t_snap = now_us();

    state.context = backend.sk_context();
    state.image = image;
    state.surface = move(surface);
    state.ahb = ahb;
    state.phase = Phase::Ready;
    state.frames_drawn = 0;

    long const pss_after = read_pss_kb();
    WGPU_LIMES_LOGI("D2: AHB imported via HardwareBufferSurface::create_with_external_buffer + Skia overlay drawn (yellow frame); image snapshot %dx%d",
        image->width(), image->height());
    WGPU_LIMES_LOGI("TIMING: wgpu=%lldus ahb_alloc+write=%lldus d2_import+wrap=%lldus skia_overlay_draw=%lldus flush+wait=%lldus snapshot=%lldus | start->ready=%lldus | PSS before=%ld kB after=%ld kB (+%ld kB)",
        static_cast<long long>(t_wgpu1 - t_wgpu0), static_cast<long long>(t_ahb1 - t_ahb0), static_cast<long long>(t_d2_1 - t_d2_0),
        static_cast<long long>(t_draw - t_d2_1), static_cast<long long>(t_flush - t_draw), static_cast<long long>(t_snap - t_flush),
        static_cast<long long>(t_snap - t_start), pss_before, pss_after, pss_after - pss_before);
    WGPU_LIMES_LOGI("=== result: WEBGPU FRAME READY IN LIMES COMPOSITOR (wgpu 29 -> readback -> AHB -> D2 HardwareBufferSurface/Skia -> swapchain overlay)");
    return true;
}

}

bool webgpu_spike_enabled()
{
    return access(s_flag_path, F_OK) == 0;
}

void draw_webgpu_spike_overlay_if_enabled(SkCanvas& canvas, RefPtr<Gfx::SkiaBackendContext> const& backend, Gfx::IntSize swapchain_size)
{
    auto& state = overlay_state();
    if (state.phase == Phase::Disabled || state.phase == Phase::Failed)
        return;
    if (!backend)
        return;

    // A new swapchain (resize/rotation) creates a new Skia backend: the cached SkImage belongs to
    // the old GrDirectContext, so rebuild the overlay on the new one.
    if (state.phase == Phase::Ready && state.context != backend->sk_context()) {
        WGPU_LIMES_LOGI("overlay: Skia backend changed (swapchain recreated), re-initializing");
        reset_overlay(state);
    }

    if (state.phase == Phase::Uninitialized) {
        if (!webgpu_spike_enabled()) {
            state.phase = Phase::Disabled;
            return;
        }
        if (!initialize_overlay(state, *backend)) {
            state.phase = Phase::Failed;
            WGPU_LIMES_LOGE("overlay init failed; Limes keeps rendering normally without the WebGPU overlay");
            return;
        }
    }

    if (state.phase != Phase::Ready || !state.image)
        return;

    auto const swapchain_width = static_cast<float>(swapchain_size.width());
    auto const swapchain_height = static_cast<float>(swapchain_size.height());
    if (swapchain_width <= 0.0f || swapchain_height <= 0.0f)
        return;

    float dst_width = std::min(swapchain_width, static_cast<float>(kOverlayWidth));
    float dst_height = dst_width * static_cast<float>(kOverlayHeight) / static_cast<float>(kOverlayWidth);
    float top = kOverlayTop;
    if (top + dst_height > swapchain_height) {
        top = std::max(0.0f, (swapchain_height - dst_height) * 0.5f);
        if (top + dst_height > swapchain_height)
            dst_height = swapchain_height - top;
    }
    SkRect dst = SkRect::MakeXYWH((swapchain_width - dst_width) * 0.5f, top, dst_width, dst_height);
    SkRect src = SkRect::MakeIWH(state.image->width(), state.image->height());
    SkPaint paint;
    paint.setBlendMode(SkBlendMode::kSrc);
    canvas.drawImageRect(state.image.get(), src, dst, SkSamplingOptions(SkFilterMode::kLinear, SkMipmapMode::kNone), &paint, SkCanvas::kStrict_SrcRectConstraint);

    state.frames_drawn += 1;
    if (state.frames_drawn == 1)
        WGPU_LIMES_LOGI("overlay: first Limes frame carries the wgpu AHB image (dst=%.0fx%.0f at y=%.0f on %dx%d swapchain)",
            dst.width(), dst.height(), dst.top(), swapchain_size.width(), swapchain_size.height());
    else if (state.frames_drawn == 120)
        WGPU_LIMES_LOGI("overlay: 120 Limes frames drawn with the wgpu AHB image (wgpu ran once; per-frame cost = 1 Skia drawImageRect)");
}

}
