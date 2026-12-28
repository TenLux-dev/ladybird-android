#!/usr/bin/env python3
"""P-A test build (0.5.9): flush_hole_fix.flag — 3 missing flush_batched_blits() + P-B warns (semaphore-null, SUBOPTIMAL)
+ evict-miss diag counter (under the same flag). Branch from final 3d93b1bb434."""
from pathlib import Path

ROOT = Path("/root/lb-sb")
S = ROOT / "Services/Compositor/SkiaPainter.cpp"
A = ROOT / "Services/Compositor/AndroidHardwareBufferSurface.cpp"


def rep(path, old, new):
    s = path.read_text()
    assert s.count(old) == 1, (path.name, s.count(old), old[:80])
    path.write_text(s.replace(old, new, 1))
    print("patched", path.name, "::", old.strip().splitlines()[0][:70])


# --- SkiaPainter.cpp: stdio include + helper + 3 flushes + evict-miss counter ---
rep(S, "#include <AK/Time.h>\n#include <AK/Vector.h>\n", "#include <AK/Time.h>\n#include <AK/Vector.h>\n#include <stdio.h>\n")

rep(S,
    "void SkiaPainter::paint_scrollbar(PresentedScrollbar const& scrollbar)\n{\n    auto opacity = scrollbar.opacity;\n    AndroidVulkan::note_scrollbar_gutter(scrollbar.gutter_rect.x(), scrollbar.gutter_rect.width(), opacity);\n    if (opacity <= 0)\n        return;\n",
    """#ifdef AK_OS_ANDROID
// P-A (0.5.9 test, GCH4-059-MOTO120 §3.2): flush_hole_fix.flag включает три недостающие flush_batched_blits()
// в прямых точках SkiaPainter — paint_scrollbar, fill_rect_with_rounded_corners и draw_vector_image_from_raster→draw_raster.
// Там отложенные cached-content blits (очередь m_batched_blit_origins) оставались в очереди, а прямой draw шёл
// под другим клипом/матрицей; flush перед прямым рисованием закрывает эту дыру. Флаг — для A/B на одном APK.
static bool flush_hole_fix_enabled()
{
    static bool const enabled = [] {
        if (FILE* f = fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/flush-hole-fix.flag", "r")) {
            fclose(f);
            return true;
        }
        return false;
    }();
    return enabled;
}
#else
static bool flush_hole_fix_enabled() { return false; }
#endif

void SkiaPainter::paint_scrollbar(PresentedScrollbar const& scrollbar)
{
    auto opacity = scrollbar.opacity;
    AndroidVulkan::note_scrollbar_gutter(scrollbar.gutter_rect.x(), scrollbar.gutter_rect.width(), opacity);
    if (opacity <= 0)
        return;
    if (flush_hole_fix_enabled())
        flush_batched_blits();
""")

rep(S,
    "void SkiaPainter::fill_rect_with_rounded_corners(RustFFI::ResolvedFillRectWithRoundedCorners const& fill)\n{\n    auto& canvas = surface().canvas();\n",
    "void SkiaPainter::fill_rect_with_rounded_corners(RustFFI::ResolvedFillRectWithRoundedCorners const& fill)\n{\n    if (flush_hole_fix_enabled())\n        flush_batched_blits();\n    auto& canvas = surface().canvas();\n")

rep(S,
    "    auto draw_raster = [&](SkImage& image, Gfx::IntRect raster_rect) {\n        auto source_rect = visible_rect_in_raster_pixels.translated(-raster_rect.location());\n",
    "    auto draw_raster = [&](SkImage& image, Gfx::IntRect raster_rect) {\n        if (flush_hole_fix_enabled())\n            flush_batched_blits();\n        auto source_rect = visible_rect_in_raster_pixels.translated(-raster_rect.location());\n")

rep(S,
    "    auto image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);\n    if (!image)\n        return;\n",
    """    auto image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
    if (!image) {
        // P-A diag: evict-miss счётчик — сколько раз cached-content не найден в flush (origins потеряны).
        if (flush_hole_fix_enabled()) {
            static u64 s_missed_frames = 0;
            static u64 s_dropped_origins = 0;
            s_missed_frames += 1;
            s_dropped_origins += origins.size();
            if (s_missed_frames == 1 || s_missed_frames % 30 == 0)
                warnln("BATCHED-BLIT: cached-content miss — frames={} dropped_origins={} (eviction, origins потеряны)", s_missed_frames, s_dropped_origins);
        }
        return;
    }
""")

# --- AndroidHardwareBufferSurface.cpp: P-B warns ---
rep(A,
    "        if (swapchain->m_create_semaphore(swapchain->m_device, &semaphore_info, nullptr, &swapchain->m_render_semaphore) != VK_SUCCESS)\n            swapchain->m_render_semaphore = VK_NULL_HANDLE;\n",
    "        if (swapchain->m_create_semaphore(swapchain->m_device, &semaphore_info, nullptr, &swapchain->m_render_semaphore) != VK_SUCCESS) {\n            swapchain->m_render_semaphore = VK_NULL_HANDLE;\n            warnln(\"SWAPCHAIN: vkCreateSemaphore не удался — рендер-семафор null, present без ожидания GPU\");\n        }\n")

rep(A,
    "    bool const already_tried_this_size = width == s_rotation_retry_width && height == s_rotation_retry_height;\n    s_swapchain_suboptimal_seen = false;\n",
    "    bool const already_tried_this_size = width == s_rotation_retry_width && height == s_rotation_retry_height;\n    if (!size_mismatch && s_swapchain_suboptimal_seen)\n        warnln(\"SWAPCHAIN: SUBOPTIMAL_KHR от acquire/present при совпадающем окне {}x{} (extent {}x{}) — пересоздаём swapchain\", width, height, extent.width(), extent.height());\n    s_swapchain_suboptimal_seen = false;\n")

print("ALL APPLIED")
