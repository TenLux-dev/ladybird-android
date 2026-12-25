/*
 * WebGPU Q6 A0 (Limes 0.5): zero-copy WebGPU layer.
 *
 * Opt-in via /storage/emulated/0/Android/data/tech.tenlux.ladybird/files/webgpu-layer.flag.
 * The UI creates a dedicated SurfaceView (webViewContainer, above the D2 present surface) and
 * sends its Surface to CompositorService -> nativeSetWebGpuSurface -> start_webgpu_layer().
 *
 * Worker thread (this file): wgpu 29 (Rust staticlib) renders a triangle into its own VkImage on
 * wgpu's VkInstance/VkPhysicalDevice/VkDevice/VkQueue obtained through as_hal; Skia Ganesh is
 * created on that same wgpu VkDevice (MakeVulkan + the compositor's VMA allocator); a
 * VkSurfaceKHR is created on wgpu's raw VkInstance from the SurfaceView's ANativeWindow and a
 * VkSwapchainKHR on wgpu's raw VkDevice/VkQueue; every frame Skia draws the wgpu triangle image
 * (+ a yellow frame) into the swapchain image and vkQueuePresentKHR presents it. No AHB, no CPU
 * readback/copy, no second VkDevice in the hot path.
 *
 * The D2 compositor (AndroidVulkan::Device, its own swapchain on presentSurfaceView), WebGL/AHB
 * and the CPU-copy overlay (WebGpuSpike.cpp, webgpu-spike.flag) are not touched.
 */

#pragma once

#include <AK/Platform.h>

#include <cstddef>
#include <cstdint>

#ifdef AK_OS_ANDROID

struct ANativeWindow;

namespace AndroidVulkan {

// True when the webgpu-layer.flag file exists in the Limes app external files dir.
bool webgpu_layer_enabled();

// Starts the zero-copy layer worker for this Surface. Takes ownership of one ANativeWindow
// reference (released when the layer stops). A previously running worker is stopped first
// (resize: UI re-sends the Surface). Returns false (and releases the reference) when the flag
// is absent or the window is null.
bool start_webgpu_layer(ANativeWindow* window);

// Asks the worker to stop and joins it (destroys the swapchain/surface, keeps the wgpu device and
// the Skia context alive for the next start).
void stop_webgpu_layer();

bool webgpu_layer_running();

// I5: layout of the WebGPU canvases inside the layer surface (4 ints per canvas: x, y, w, h; surface px).
void webgpu_layer_set_layout(int32_t const* rects, size_t count);

}

#endif
