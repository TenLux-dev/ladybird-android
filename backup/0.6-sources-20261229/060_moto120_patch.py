#!/usr/bin/env python3
"""Moto 120 test build: P-A (flush_batched_blits before direct draws, behind moto120-test.flag) + diagnostics
(batched blits queued/flushed/dropped; acquire wait / image reuse distance; semaphore-create fail warn)."""
from pathlib import Path

SP = Path("/root/lb-sb/Services/Compositor/SkiaPainter.cpp")
AH = Path("/root/lb-sb/Services/Compositor/AndroidHardwareBufferSurface.cpp")

s = SP.read_text()


def rep(old, new):
    global s
    assert s.count(old) == 1, (s.count(old), old[:80])
    s = s.replace(old, new, 1)


# --- helper + counters after the first include block (before first SkiaPainter:: usage). ---
anchor = "SkiaPainter::SkiaPainter(Gfx::PaintingSurface& surface"
idx = s.index(anchor)
helper = '''// 0.6 Moto120 test build: `moto120-test.flag` включает P-A — недостающие flush_batched_blits() перед прямыми
// draw-командами (fill_path / stroke_path / draw_composited_context): отложенные cached-блиты не должны
// рисоваться поверх/после них. `gpu-diag.flag` — счётчики batched blits (queued / flushed / dropped).
static bool moto120_test_enabled()
{
    static int state = -1;
    if (state < 0)
        state = FileSystem::exists(ByteString("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/moto120-test.flag")) ? 1 : 0;
    return state == 1;
}

static bool moto120_diag_enabled()
{
    static int state = -1;
    if (state < 0)
        state = FileSystem::exists(ByteString("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/gpu-diag.flag")) ? 1 : 0;
    return state == 1;
}

static long long s_m120_blit_queued { 0 };
static long long s_m120_blit_flushed { 0 };
static long long s_m120_blit_dropped { 0 };
static long long s_m120_flush_calls { 0 };

'''
s = s[:idx] + helper + s[idx:]

# --- destructor: log counters every 60 paintings. ---
rep("""    flush_batched_blits();
    surface().canvas().restoreToCount(m_save_count_of_canvas_before_painting);
}
""",
    """    flush_batched_blits();
    if (moto120_diag_enabled()) {
        static int s_m120_paintings = 0;
        if ((++s_m120_paintings % 60) == 0) {
            warnln("MOTO120-BLITS: paintings={} queued={} flushed={} dropped={} flush_calls={}", s_m120_paintings,
                s_m120_blit_queued, s_m120_blit_flushed, s_m120_blit_dropped, s_m120_flush_calls);
        }
    }
    surface().canvas().restoreToCount(m_save_count_of_canvas_before_painting);
}
""")

# --- queue_or_draw_cached_blit: count queued. ---
rep("""        m_batched_blit_origins.append(Gfx::FloatPoint { rect.x() + tx, rect.y() + ty });
        return;
""",
    """        m_batched_blit_origins.append(Gfx::FloatPoint { rect.x() + tx, rect.y() + ty });
        s_m120_blit_queued++;
        return;
""")

# --- flush_batched_blits: counters + dropped (image null / evicted). ---
rep("""    auto origins = move(m_batched_blit_origins);
    m_batched_blit_origins.clear();
    auto key = m_batched_blit_key;
    auto size = m_batched_blit_size;
    auto image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
    if (!image)
        return;
""",
    """    auto origins = move(m_batched_blit_origins);
    m_batched_blit_origins.clear();
    auto key = m_batched_blit_key;
    auto size = m_batched_blit_size;
    s_m120_flush_calls++;
    s_m120_blit_flushed += static_cast<long long>(origins.size());
    auto image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
    if (!image) {
        s_m120_blit_dropped += static_cast<long long>(origins.size());
        return;
    }
""")

# --- P-A: flush before direct draw commands (behind moto120-test.flag). ---
rep("""void SkiaPainter::fill_path(FillPath const& command, sk_sp<SkImage> pattern_tile_raster)
{
    auto path = path_from_data(command.path_data);
""",
    """void SkiaPainter::fill_path(FillPath const& command, sk_sp<SkImage> pattern_tile_raster)
{
    if (moto120_test_enabled())
        flush_batched_blits();
    auto path = path_from_data(command.path_data);
""")

rep("""void SkiaPainter::stroke_path(StrokePath const& command, sk_sp<SkImage> pattern_tile_raster)
{
    auto path = path_from_data(command.path_data);
""",
    """void SkiaPainter::stroke_path(StrokePath const& command, sk_sp<SkImage> pattern_tile_raster)
{
    if (moto120_test_enabled())
        flush_batched_blits();
    auto path = path_from_data(command.path_data);
""")

rep("""void SkiaPainter::draw_composited_context(RustFFI::CompositedContextDraw const& command)
{
    auto image = static_cast<Gfx::PaintingSurface*>(command.surface)->sk_image_snapshot<sk_sp<SkImage>>();
""",
    """void SkiaPainter::draw_composited_context(RustFFI::CompositedContextDraw const& command)
{
    if (moto120_test_enabled())
        flush_batched_blits();
    auto image = static_cast<Gfx::PaintingSurface*>(command.surface)->sk_image_snapshot<sk_sp<SkImage>>();
""")

SP.write_text(s)
print("SkiaPainter.cpp patched: P-A (3 flushes) + blit counters")

# =============================== AndroidHardwareBufferSurface.cpp ===============================
a = AH.read_text()


def repa(old, new):
    global a
    assert a.count(old) == 1, (a.count(old), old[:80])
    a = a.replace(old, new, 1)


# semaphore-create fail warn
repa("""        if (swapchain->m_create_semaphore(swapchain->m_device, &semaphore_info, nullptr, &swapchain->m_render_semaphore) != VK_SUCCESS)
            swapchain->m_render_semaphore = VK_NULL_HANDLE;
""",
     """        if (swapchain->m_create_semaphore(swapchain->m_device, &semaphore_info, nullptr, &swapchain->m_render_semaphore) != VK_SUCCESS) {
            swapchain->m_render_semaphore = VK_NULL_HANDLE;
            warnln("SWAPCHAIN-DIAG: vkCreateSemaphore НЕ УДАЛСЯ — present пойдёт без waitSemaphore");
        }
""")

# acquire timing + reuse distance/gap diagnostics
repa("""    if (!m_acquire_next_image || m_images.is_empty())
        return Error::from_string_literal("SWAPCHAIN: нет изображений");
    auto result = m_acquire_next_image(m_device, m_swapchain, UINT64_MAX, VK_NULL_HANDLE, VK_NULL_HANDLE, &m_current_image_index);
""",
     """    if (!m_acquire_next_image || m_images.is_empty())
        return Error::from_string_literal("SWAPCHAIN: нет изображений");
    auto const m120_aq_t0 = MonotonicTime::now();
    auto result = m_acquire_next_image(m_device, m_swapchain, UINT64_MAX, VK_NULL_HANDLE, VK_NULL_HANDLE, &m_current_image_index);
    auto const m120_aq_t1 = MonotonicTime::now();
    {
        // 0.6 Moto120 test build diagnostics: сколько ждёт acquire (нет свободного image), как часто и с каким
        // интервалом переиспользуется один и тот же image (reuse distance = сколько acquire прошло с прошлого раза).
        static Vector<long long> s_m120_aq_wait;
        static Vector<int> s_m120_reuse_dist;
        static Vector<long long> s_m120_reuse_gap;
        static long long s_m120_seq { 0 };
        static long long s_m120_last_seq[64] {};
        static long long s_m120_last_acq_us[64] {};
        if (result == VK_SUCCESS || result == VK_SUBOPTIMAL_KHR) {
            auto const now_us = m120_aq_t1.nanoseconds() / 1000;
            s_m120_aq_wait.append((m120_aq_t1 - m120_aq_t0).to_microseconds());
            ++s_m120_seq;
            auto const idx = static_cast<unsigned>(m_current_image_index);
            if (idx < 64) {
                if (s_m120_last_seq[idx] != 0) {
                    s_m120_reuse_dist.append(static_cast<int>(s_m120_seq - s_m120_last_seq[idx]));
                    s_m120_reuse_gap.append(now_us - s_m120_last_acq_us[idx]);
                }
                s_m120_last_seq[idx] = s_m120_seq;
                s_m120_last_acq_us[idx] = now_us;
            }
            if (s_m120_aq_wait.size() >= 120) {
                auto w = s_m120_aq_wait;
                quick_sort(w);
                auto d = s_m120_reuse_dist;
                auto g = s_m120_reuse_gap;
                long long dmin = -1;
                for (auto v : d) dmin = (dmin < 0 || v < dmin) ? v : dmin;
                long long gmin = -1;
                for (auto v : g) gmin = (gmin < 0 || v < gmin) ? v : gmin;
                if (!d.is_empty())
                    quick_sort(d);
                if (!g.is_empty())
                    quick_sort(g);
                warnln("SWAPCHAIN-DIAG(acquire): n={} wait p50={} p95={} max={}мкс; images={} reuseDist p50={} min={} reuseGap p50={} min={}мкс",
                    s_m120_aq_wait.size(), w[w.size() / 2], w[(w.size() * 95) / 100], w[w.size() - 1], m_images.size(),
                    d.is_empty() ? -1 : d[d.size() / 2], static_cast<int>(dmin),
                    g.is_empty() ? -1 : g[g.size() / 2], gmin);
                s_m120_aq_wait.clear();
                s_m120_reuse_dist.clear();
                s_m120_reuse_gap.clear();
            }
        }
    }
""")

AH.write_text(a)
print("AndroidHardwareBufferSurface.cpp patched: acquire/reuse diag + semaphore warn")
