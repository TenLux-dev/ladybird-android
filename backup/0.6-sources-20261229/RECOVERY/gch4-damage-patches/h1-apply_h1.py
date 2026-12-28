#!/usr/bin/env python3
"""H1-minimal: CPU raster of glyph-run content-cache quads (default quad-plan path), flag tiles-cpu-text.flag OFF.
Applies to /root/lb-hybrid-h1 (branch feat/hybrid-h1 from feat/vc53-i32-q1 @737ae94214e)."""
from pathlib import Path

P = Path("/root/lb-hybrid-h1/Services/Compositor/SkiaPainter.cpp")
R = Path("/root/lb-hybrid-h1/Services/Compositor/Rust/src/presenting/layers.rs")

s = P.read_text(encoding="utf-8")

# --- 1. flag helper + stats struct, right after raster_perf_stats_enabled() ---
anchor = '''static bool raster_perf_stats_enabled()
{
    static bool enabled = FileSystem::exists(ByteString("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/perf-stats.flag"));
    return enabled;
}
'''
assert s.count(anchor) == 1
addition = anchor + '''
// H1-minimal (tiles-cpu-text.flag): rasterize glyph-run content-cache quads on a CPU SkSurface, upload the raster
// snapshot once with SkImages::TextureFromImage and cache the GPU texture. Default OFF: the GPU raster path is used
// unchanged. Only the steady-state default path's text quads (quad-plan accepted glyph_run quads) are affected.
static bool hybrid_cpu_text_enabled()
{
    static bool enabled = FileSystem::exists(ByteString("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/tiles-cpu-text.flag"));
    return enabled;
}

struct HybridCpuGlyphRunStats {
    u64 calls { 0 };
    u64 hits { 0 };
    u64 misses { 0 };
    u64 cpu_ok { 0 };
    u64 cpu_fail { 0 };
    u64 upload_fail { 0 };
    u64 cpu_raster_ns { 0 };
    u64 upload_ns { 0 };
    u64 bytes { 0 };
    u64 size_px { 0 };
};
static HybridCpuGlyphRunStats s_hybrid_cpu_glyph_stats;

static void log_hybrid_cpu_glyph_stats_if_due()
{
    auto& stats = s_hybrid_cpu_glyph_stats;
    if (stats.calls == 0 || stats.calls % 60 != 0)
        return;
    auto cpu_ok = stats.cpu_ok ? stats.cpu_ok : 1;
    warnln("HYBRID-CPU: glyph_run calls={} hits={} misses={} cpu_ok={} cpu_fail={} upload_fail={} cpu_raster_us_avg={} upload_us_avg={} avg_px={} bytes={}",
        stats.calls, stats.hits, stats.misses, stats.cpu_ok, stats.cpu_fail, stats.upload_fail,
        stats.cpu_raster_ns / cpu_ok / 1000, stats.upload_ns / cpu_ok / 1000, stats.size_px / cpu_ok, stats.bytes);
}
'''
s = s.replace(anchor, addition, 1)

# --- 2. draw_cached_glyph_run: stats + CPU branch ---
old_head = '''    auto cached_image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
    if (cached_image)
        return draw_cached_content_image(*cached_image, cached_rect, 1.0f);

    auto surface_or_error = Gfx::PaintingSurface::try_create_with_size(size, Gfx::BitmapFormat::BGRA8888, Gfx::AlphaType::Premultiplied, m_resources.skia_backend_context);
    if (surface_or_error.is_error())
        return false;
    auto surface = surface_or_error.release_value();
    surface->canvas().clear(SK_ColorTRANSPARENT);
    surface->canvas().translate(-cached_rect.x(), -cached_rect.y());
    auto previous_surface = m_surface;
    m_surface = surface;
    play_command_bytes(DisplayListCommandType::DrawGlyphRun, ReadonlyBytes(payload_bytes, payload_len));
    m_surface = previous_surface;
    auto image = surface->sk_surface().makeImageSnapshot();
    if (!image)
        return false;
    raster_cache().add_cached_content(key, size, m_resources.skia_backend_context, image);
    auto blit_image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
    if (!blit_image)
        blit_image = image;
    return draw_cached_content_image(*blit_image, cached_rect, 1.0f);
}
'''
assert s.count(old_head) == 1
new_head = '''    auto& stats = s_hybrid_cpu_glyph_stats;
    stats.calls++;
    auto cached_image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
    if (cached_image) {
        stats.hits++;
        log_hybrid_cpu_glyph_stats_if_due();
        return draw_cached_content_image(*cached_image, cached_rect, 1.0f);
    }
    stats.misses++;

    if (hybrid_cpu_text_enabled() && m_resources.skia_backend_context) {
        // H1: the same DrawGlyphRun replay, on a CPU raster surface instead of a GPU one, then one texture upload.
        auto cpu_started = MonotonicTime::now();
        auto cpu_surface_or_error = Gfx::PaintingSurface::try_create_with_size(size, Gfx::BitmapFormat::BGRA8888, Gfx::AlphaType::Premultiplied);
        sk_sp<SkImage> cpu_image;
        if (!cpu_surface_or_error.is_error()) {
            auto cpu_surface = cpu_surface_or_error.release_value();
            cpu_surface->canvas().clear(SK_ColorTRANSPARENT);
            cpu_surface->canvas().translate(-cached_rect.x(), -cached_rect.y());
            auto previous_surface = m_surface;
            m_surface = cpu_surface;
            play_command_bytes(DisplayListCommandType::DrawGlyphRun, ReadonlyBytes(payload_bytes, payload_len));
            m_surface = previous_surface;
            cpu_image = cpu_surface->sk_surface().makeImageSnapshot();
        }
        auto cpu_raster_ns = (MonotonicTime::now() - cpu_started).to_nanoseconds();
        if (cpu_image) {
            auto upload_started = MonotonicTime::now();
            auto* gr_context = m_resources.skia_backend_context->sk_context();
            auto texture_image = gr_context ? SkImages::TextureFromImage(gr_context, cpu_image.get(), skgpu::Mipmapped::kNo, skgpu::Budgeted::kYes) : sk_sp<SkImage> {};
            auto upload_ns = (MonotonicTime::now() - upload_started).to_nanoseconds();
            if (texture_image) {
                raster_cache().add_cached_content(key, size, m_resources.skia_backend_context, texture_image);
                auto blit_image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
                if (!blit_image)
                    blit_image = texture_image;
                stats.cpu_ok++;
                stats.cpu_raster_ns += cpu_raster_ns;
                stats.upload_ns += upload_ns;
                stats.bytes += u64(size.width()) * u64(size.height()) * 4;
                stats.size_px += u64(size.width()) * u64(size.height());
                if (stats.misses <= 12 || stats.misses % 20 == 0) {
                    warnln("HYBRID-CPU: glyph_run miss n={} size={}x{} cpu_raster_us={} upload_us={}", stats.misses, size.width(), size.height(), cpu_raster_ns / 1000, upload_ns / 1000);
                }
                log_hybrid_cpu_glyph_stats_if_due();
                return draw_cached_content_image(*blit_image, cached_rect, 1.0f);
            }
            stats.upload_fail++;
        }
        stats.cpu_fail++;
        // CPU path did not produce a texture: fall through to the GPU raster path unchanged.
    }

    auto surface_or_error = Gfx::PaintingSurface::try_create_with_size(size, Gfx::BitmapFormat::BGRA8888, Gfx::AlphaType::Premultiplied, m_resources.skia_backend_context);
    if (surface_or_error.is_error())
        return false;
    auto surface = surface_or_error.release_value();
    surface->canvas().clear(SK_ColorTRANSPARENT);
    surface->canvas().translate(-cached_rect.x(), -cached_rect.y());
    auto previous_surface = m_surface;
    m_surface = surface;
    play_command_bytes(DisplayListCommandType::DrawGlyphRun, ReadonlyBytes(payload_bytes, payload_len));
    m_surface = previous_surface;
    auto image = surface->sk_surface().makeImageSnapshot();
    if (!image)
        return false;
    raster_cache().add_cached_content(key, size, m_resources.skia_backend_context, image);
    auto blit_image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
    if (!blit_image)
        blit_image = image;
    log_hybrid_cpu_glyph_stats_if_due();
    return draw_cached_content_image(*blit_image, cached_rect, 1.0f);
}
'''
s = s.replace(old_head, new_head, 1)
P.write_text(s, encoding="utf-8")

# --- 3. Rust diag: quads text/gpu counts per logged frame ---
r = R.read_text(encoding="utf-8")
old = '''        if crate::diag_enabled() && (plan_n < 3 || plan_n % 60 == 0) {
            // Timers are summed in nanoseconds: per-call `as_micros()` truncated every sub-microsecond quad draw
'''
new = '''        if crate::diag_enabled() && (plan_n < 6 || plan_n % 60 == 0) {
            let text_quads = quads.iter().filter(|quad| quad.glyph_run.is_some()).count();
            crate::diag_log(&format!(
                "HYBRID-CPU: quads text={} gpu={} rejected={} total={}",
                text_quads,
                quads.len() - text_quads,
                plan.rejected.len(),
                quads.len()
            ));
        }
        if crate::diag_enabled() && (plan_n < 3 || plan_n % 60 == 0) {
            // Timers are summed in nanoseconds: per-call `as_micros()` truncated every sub-microsecond quad draw
'''
assert r.count(old) == 1
r = r.replace(old, new, 1)
R.write_text(r, encoding="utf-8")
print("H1 patch applied")
