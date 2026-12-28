#!/usr/bin/env python3
"""Landscape fix: recreate the Vulkan swapchain when the ANativeWindow size no longer matches the swapchain extent
(SurfaceView rotation usually keeps the same ANativeWindow but changes its size), or after VK_SUBOPTIMAL_KHR from
acquire/present. Recreation happens on the frame thread through the existing pending-request path.
A/B: `rotate-recreate-off.flag` disables it."""
from pathlib import Path

p = Path("/root/lb-landscape/Services/Compositor/AndroidHardwareBufferSurface.cpp")
s = p.read_text()

# 1) SUBOPTIMAL tracking.
old = "ErrorOr<VkImage> Swapchain::acquire_next_image()\n{\n"
new = """// Set when acquire/present reports VK_SUBOPTIMAL_KHR (e.g. surface extent changed after rotation); the frame thread
// then recreates the swapchain on the next frame (see with_shared_swapchain_surface()).
static bool s_swapchain_suboptimal_seen { false };

ErrorOr<VkImage> Swapchain::acquire_next_image()
{
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """    if (result != VK_SUCCESS && result != VK_SUBOPTIMAL_KHR) {
        warnln("VK-ACQUIRE: vkAcquireNextImageKHR вернул {}", static_cast<int>(result));
        return Error::from_string_literal("SWAPCHAIN: acquire не удался");
    }
    return m_images[m_current_image_index];
"""
new = """    if (result == VK_SUBOPTIMAL_KHR)
        s_swapchain_suboptimal_seen = true;
    if (result != VK_SUCCESS && result != VK_SUBOPTIMAL_KHR) {
        warnln("VK-ACQUIRE: vkAcquireNextImageKHR вернул {}", static_cast<int>(result));
        return Error::from_string_literal("SWAPCHAIN: acquire не удался");
    }
    return m_images[m_current_image_index];
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """    if (result != VK_SUCCESS && result != VK_SUBOPTIMAL_KHR) {
        static Atomic<u64> s_present_fails{0};
"""
new = """    if (result == VK_SUBOPTIMAL_KHR)
        s_swapchain_suboptimal_seen = true;
    if (result != VK_SUCCESS && result != VK_SUBOPTIMAL_KHR) {
        static Atomic<u64> s_present_fails{0};
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

# 2) Recreate-for-rotation helper + call from with_shared_swapchain_surface.
old = """bool with_shared_swapchain_surface(Function<bool(SwapchainSurface&)> const& job)
{
    std::lock_guard lock { s_shared_swapchain_surface_mutex };
    // LB213: это кадровый поток. Здесь безопасно разрушить старые SkSurface/GrRenderTarget
    // и сразу создать новый swapchain на том же окне (после уничтожения старого соединения).
    apply_pending_swapchain_request_locked();
    if (!s_shared_swapchain_surface)
        return false;
    return job(*s_shared_swapchain_surface);
}
"""
new = """// Landscape: SurfaceView rotation usually keeps the same ANativeWindow but changes its size; the swapchain keeps the
// old extent and acquire/present then report VK_SUBOPTIMAL_KHR, so the compositor keeps drawing into the old-size
// surface and SurfaceFlinger never shows the frame. On the frame thread compare the current ANativeWindow size with
// the swapchain extent and recreate the swapchain on the same window when they differ (or once after SUBOPTIMAL).
static int s_rotation_retry_width { 0 };
static int s_rotation_retry_height { 0 };

static void recreate_swapchain_for_rotation_if_needed_locked()
{
    static bool const rotation_recreate_disabled = FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/rotate-recreate-off.flag"sv);
    if (rotation_recreate_disabled || !s_shared_swapchain_surface || !s_active_swapchain_window)
        return;
    int const width = ANativeWindow_getWidth(s_active_swapchain_window);
    int const height = ANativeWindow_getHeight(s_active_swapchain_window);
    if (width <= 0 || height <= 0)
        return;
    auto const extent = s_shared_swapchain_surface->size();
    bool const size_mismatch = width != extent.width() || height != extent.height();
    if (!size_mismatch && !s_swapchain_suboptimal_seen)
        return;
    bool const already_tried_this_size = width == s_rotation_retry_width && height == s_rotation_retry_height;
    s_swapchain_suboptimal_seen = false;
    if (already_tried_this_size) {
        // Recreating at this exact window size did not change the extent: do not spin.
        return;
    }
    s_rotation_retry_width = width;
    s_rotation_retry_height = height;
    warnln("SWAPCHAIN: rotate → пересоздаём swapchain (окно {}x{}, extent {}x{})", width, height, extent.width(), extent.height());
    // Reuse the pending-request path with the same window: keep a reference to it, because applying the request
    // releases the active window reference before installing the pending one as the new active window.
    ANativeWindow_acquire(s_active_swapchain_window);
    if (s_pending_swapchain_window)
        ANativeWindow_release(s_pending_swapchain_window);
    s_pending_swapchain_window = s_active_swapchain_window;
    s_has_pending_swapchain_request = true;
    apply_pending_swapchain_request_locked();
}

bool with_shared_swapchain_surface(Function<bool(SwapchainSurface&)> const& job)
{
    std::lock_guard lock { s_shared_swapchain_surface_mutex };
    // LB213: это кадровый поток. Здесь безопасно разрушить старые SkSurface/GrRenderTarget
    // и сразу создать новый swapchain на том же окне (после уничтожения старого соединения).
    apply_pending_swapchain_request_locked();
    recreate_swapchain_for_rotation_if_needed_locked();
    if (!s_shared_swapchain_surface)
        return false;
    return job(*s_shared_swapchain_surface);
}
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)
p.write_text(s)
print("landscape patch applied")
