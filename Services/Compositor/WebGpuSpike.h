/*
 * WebGPU Q6 integration spike (Limes 0.4.9): wgpu 29 -> readback -> AHB -> D2 Skia -> swapchain.
 *
 * Opt-in via /storage/emulated/0/Android/data/tech.tenlux.ladybird/files/webgpu-spike.flag.
 * Without the flag the compositor present path is unchanged (the check is cached once per process).
 *
 * Hook: SwapchainSurface::flush_and_present() calls draw_webgpu_spike_overlay_if_enabled()
 * right before Skia flushes the swapchain image. The first call renders the wgpu triangle once,
 * copies the readback into an AHardwareBuffer (CPU copy), imports that AHB through the D2
 * HardwareBufferSurface path (same VkDevice / same GrDirectContext as the presented frame),
 * lets Skia draw a yellow frame into the same AHB, snapshots it into an SkImage and caches it.
 * Every following Limes frame just draws that cached SkImage over the page frame.
 */

#pragma once

#include <AK/Platform.h>

#ifdef AK_OS_ANDROID

#    include <AK/RefPtr.h>
#    include <LibGfx/Size.h>

class SkCanvas;

namespace Gfx {
class SkiaBackendContext;
}

namespace AndroidVulkan {

// True when the webgpu-spike.flag file exists in the Limes app external files dir.
bool webgpu_spike_enabled();

// No-op without the flag. With the flag: draws the cached wgpu-rendered AHB image (1080x1900,
// top margin 350 px so the Limes chrome stays visible) on the swapchain canvas of the current
// Limes frame. The backend must be the GrDirectContext the swapchain canvas belongs to.
void draw_webgpu_spike_overlay_if_enabled(SkCanvas&, RefPtr<Gfx::SkiaBackendContext> const&, Gfx::IntSize swapchain_size);

}

#endif
