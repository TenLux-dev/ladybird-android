#!/usr/bin/env python3
"""E2 + scroll-shift MVP on feat/vc53-scroll-shift:
 - band-clip-bench.flag  : E2-minimal — clip the page-store paint to a fixed bottom band (measurement only).
 - scroll-shift.flag     : MVP-1 — store-level band shift: actual delta from the Rust hook, shift the store content
                           from a page-store history copy, clip band (+2px margin) on the store canvas, fallback
                           full-frame on any doubt. Both default OFF. State is file-static (no header churn)."""
from pathlib import Path

CPP = Path("/root/lb-scrollshift/Services/Compositor/CompositorState.cpp")
H = Path("/root/lb-scrollshift/Services/Compositor/CompositorState.h")

s = CPP.read_text(encoding="utf-8")
h = H.read_text(encoding="utf-8")

# --- 0) revert the header additions from the bench commit (state is static in the cpp now).
old_h = """#ifdef AK_OS_ANDROID
    // E2-minimal band-clip bench (band-clip-bench.flag, default OFF): clip the page-store paint to the bottom band.
    bool m_band_clip_flag_read { false };
    int m_band_clip_band_px { 0 };
    Gfx::PaintingSurface* m_band_clip_surface { nullptr };
    int m_band_clip_save_count { 0 };
#endif

"""
assert h.count(old_h) == 1, h.count(old_h)
h = h.replace(old_h, "", 1)
H.write_text(h, encoding="utf-8")

# --- 1) includes
old = "#include <core/SkCanvas.h>\n#include <core/SkImage.h>\n#include <core/SkRect.h>\n#include <stdio.h>\n"
new = ("#include <core/SkCanvas.h>\n#include <core/SkImage.h>\n#include <core/SkImageInfo.h>\n#include <core/SkPaint.h>\n#include <core/SkRect.h>\n"
       "#include <core/SkSamplingOptions.h>\n#include <core/SkSurface.h>\n#include <gpu/ganesh/SkSurfaceGanesh.h>\n"
       "#include <stdint.h>\n#include <stdio.h>\n")
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

# --- 2) state + helpers before begin_painting
anchor = "Compositing::RustFFI::FfiRasterPainter CompositorState::begin_painting(Web::CompositorContextId context_id, Gfx::PaintingSurface& surface, RustFFI::TargetState const& target_state, RustFFI::PaintingResources resources, bool allows_lcd_text, float gain_map_headroom)\n{"
assert s.count(anchor) == 1
state_block = """#ifdef AK_OS_ANDROID
// E2 / scroll-shift MVP (Android, default OFF). See release-058/E2-BANDCLIP-RESULT.md and DIRTY-RASTER-PLAN.md §3.
// The page store is painted by SkiaPainter into the AHB store; the GPU cost (~30 ms on G57) is that raster. Clipping
// the store canvas before the painter draws makes Skia rasterize only the band. The scroll-shift path also shifts the
// previous frame's content into the store first (from a copy of the previous store) so the band is the only new part.
extern "C" int64_t compositor_scroll_shift_actual_offset_um();
extern "C" uint8_t compositor_scroll_shift_actual_sticky();

namespace {

struct StoreBandClipState {
    bool flag_read { false };
    int band_px { 0 };
    Gfx::PaintingSurface* clip_surface { nullptr };
    int clip_save_count { 0 };
};
StoreBandClipState& store_band_clip()
{
    static StoreBandClipState state;
    return state;
}

struct StoreShiftState {
    bool flag_read { false };
    bool enabled { false };
    int max_delta_px { 420 };
    sk_sp<SkSurface> history;
    int history_w { 0 };
    int history_h { 0 };
    bool history_valid { false };
    long long last_painted_um { -9223372036854775807LL };
    long long residual_um { 0 };
    long long last_delta_um { 0 };
    MonotonicTime last_time {};
    bool has_time { false };
    Gfx::PaintingSurface* clip_surface { nullptr };
    int clip_save_count { 0 };
    Gfx::PaintingSurface* pending_history_surface { nullptr };
    int shifted_count { 0 };
    int fallback_count { 0 };
};
StoreShiftState& store_shift()
{
    static StoreShiftState state;
    return state;
}

char const* const kBandClipBenchFlag = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/band-clip-bench.flag";
char const* const kScrollShiftFlag = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/scroll-shift.flag";

}
#endif

"""
s = s.replace(anchor, state_block + anchor, 1)

# --- 3) replace the bench block in begin_painting with bench+shift block
old_begin = """#ifdef AK_OS_ANDROID
    // E2-minimal (band-clip-bench.flag): clip the page-store paint to the bottom band so that Skia rasterizes only
    // that band. Measurement-only: no history/shift, rest of the store keeps whatever it held before. Default OFF.
    if (resources == RustFFI::PaintingResources::Page && !m_band_clip_flag_read) {
        m_band_clip_flag_read = true;
        if (FILE* band_file = fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/band-clip-bench.flag", "r")) {
            auto const store_size = surface.size();
            int band = store_size.height() / 10;
            int value = 0;
            if (fscanf(band_file, "%d", &value) == 1 && value >= 32 && value <= store_size.height())
                band = value;
            fclose(band_file);
            m_band_clip_band_px = band;
            warnln("BAND-CLIP: enabled bandPx={} of store={}x{} ({}%)", band, store_size.width(), store_size.height(), (band * 100) / store_size.height());
        }
    }
    if (m_band_clip_band_px > 0 && resources == RustFFI::PaintingResources::Page && m_painting_context_ids.size() == 1
        && !m_band_clip_surface && surface.android_hardware_buffer_surface()) {
        auto const store_size = surface.size();
        auto& band_canvas = surface.canvas();
        m_band_clip_save_count = band_canvas.getSaveCount();
        band_canvas.save();
        band_canvas.clipIRect(SkIRect::MakeXYWH(0, store_size.height() - m_band_clip_band_px, store_size.width(), m_band_clip_band_px));
        m_band_clip_surface = &surface;
    }
#endif
    auto painter = make<SkiaPainter>(surface, canvas_at_start_of(target_state), painter_resources, PainterOptions { .allows_lcd_text = allows_lcd_text, .gain_map_headroom = gain_map_headroom });
"""
new_begin = """#ifdef AK_OS_ANDROID
    // E2-minimal band-clip bench (band-clip-bench.flag) and scroll-shift MVP (scroll-shift.flag): both clip the
    // page-store paint to a band before SkiaPainter draws, so that Skia rasterizes only that band. Default OFF.
    if (resources == RustFFI::PaintingResources::Page && m_painting_context_ids.size() == 1
        && surface.android_hardware_buffer_surface()) {
        auto& band_state = store_band_clip();
        auto& shift_state = store_shift();
        auto const store_size = surface.size();
        if (!band_state.flag_read) {
            band_state.flag_read = true;
            if (FILE* band_file = fopen(kBandClipBenchFlag, "r")) {
                int band = store_size.height() / 10;
                int value = 0;
                if (fscanf(band_file, "%d", &value) == 1 && value >= 32 && value <= store_size.height())
                    band = value;
                fclose(band_file);
                band_state.band_px = band;
                warnln("BAND-CLIP: enabled bandPx={} of store={}x{} ({}%)", band, store_size.width(), store_size.height(), (band * 100) / store_size.height());
            }
        }
        if (!shift_state.flag_read) {
            shift_state.flag_read = true;
            if (FILE* shift_file = fopen(kScrollShiftFlag, "r")) {
                int value = 0;
                if (fscanf(shift_file, "%d", &value) == 1 && value >= 64 && value <= 2000)
                    shift_state.max_delta_px = value;
                fclose(shift_file);
                shift_state.enabled = true;
                warnln("STORE-SHIFT: enabled (store-level band shift; maxDelta={}px; gap<150ms; same direction; offset=rust)", shift_state.max_delta_px);
            }
        }
        if (band_state.band_px > 0 && !band_state.clip_surface) {
            auto& band_canvas = surface.canvas();
            band_state.clip_save_count = band_canvas.getSaveCount();
            band_canvas.save();
            band_canvas.clipIRect(SkIRect::MakeXYWH(0, store_size.height() - band_state.band_px, store_size.width(), band_state.band_px));
            band_state.clip_surface = &surface;
        } else if (shift_state.enabled && !band_state.clip_surface && !shift_state.clip_surface) {
            shift_state.pending_history_surface = &surface;
            long long const rust_off = compositor_scroll_shift_actual_offset_um();
            bool const sticky = compositor_scroll_shift_actual_sticky() != 0;
            auto const now = MonotonicTime::now();
            bool const ok = shift_state.history_valid && shift_state.history && shift_state.history_w == store_size.width()
                && shift_state.history_h == store_size.height() && rust_off != INT64_MIN
                && shift_state.last_painted_um != -9223372036854775807LL && !sticky;
            long long const delta = ok ? rust_off - shift_state.last_painted_um : 0;
            bool const gap_ok = shift_state.has_time && (now - shift_state.last_time).to_microseconds() < 150000;
            bool const dir_ok = shift_state.last_delta_um == 0 || (delta > 0) == (shift_state.last_delta_um > 0);
            long long const max_delta_um = static_cast<long long>(shift_state.max_delta_px) * 1000LL;
            bool shifted = false;
            if (ok && delta != 0 && gap_ok && dir_ok && delta <= max_delta_um && delta >= -max_delta_um) {
                long long const total = delta + shift_state.residual_um;
                int const shift_px = static_cast<int>(llround(static_cast<double>(total) / 1000.0));
                if (shift_px != 0) {
                    auto& shift_canvas = surface.canvas();
                    shift_state.clip_save_count = shift_canvas.getSaveCount();
                    shift_canvas.save();
                    auto history_image = shift_state.history->makeImageSnapshot();
                    float const H = static_cast<float>(store_size.height());
                    float const W = static_cast<float>(store_size.width());
                    shift_canvas.save();
                    shift_canvas.resetMatrix();
                    SkPaint shift_paint;
                    shift_paint.setBlendMode(SkBlendMode::kSrc);
                    shift_canvas.drawImage(history_image, 0.0f, -static_cast<float>(shift_px), SkSamplingOptions(SkFilterMode::kNearest), &shift_paint);
                    shift_canvas.restore();
                    float const abs_shift = static_cast<float>(shift_px > 0 ? shift_px : -shift_px);
                    float top = shift_px > 0 ? (H - abs_shift - 2.0f) : 0.0f;
                    float hgt = abs_shift + 4.0f;
                    if (top < 0.0f) {
                        hgt += top;
                        top = 0.0f;
                    }
                    if (top + hgt > H)
                        hgt = H - top;
                    shift_canvas.clipRect(SkRect::MakeXYWH(0.0f, top, W, hgt), SkClipOp::kIntersect, false);
                    shift_state.clip_surface = &surface;
                    shift_state.shifted_count++;
                    shift_state.last_delta_um = delta;
                    shift_state.residual_um = total - static_cast<long long>(shift_px) * 1000LL;
                    if (shift_state.shifted_count <= 3 || shift_state.shifted_count % 30 == 0)
                        warnln("STORE-SHIFT: shifted={} shiftPx={} delta={}мкс band={}% rust=1", shift_state.shifted_count, shift_px, delta,
                            static_cast<int>(llround(100.0 * abs_shift / H)));
                    shifted = true;
                }
            }
            if (!shifted) {
                shift_state.fallback_count++;
                shift_state.last_delta_um = 0;
                shift_state.residual_um = 0;
                if (shift_state.fallback_count <= 5 || shift_state.fallback_count % 30 == 0)
                    warnln("STORE-SHIFT: fallback={} delta={}мкс ok={} gap={} dir={} sticky={} rust={}", shift_state.fallback_count, delta,
                        ok ? 1 : 0, gap_ok ? 1 : 0, dir_ok ? 1 : 0, sticky ? 1 : 0, rust_off != INT64_MIN ? 1 : 0);
            }
            if (rust_off != INT64_MIN)
                shift_state.last_painted_um = rust_off;
            shift_state.last_time = now;
            shift_state.has_time = true;
        }
    }
#endif
    auto painter = make<SkiaPainter>(surface, canvas_at_start_of(target_state), painter_resources, PainterOptions { .allows_lcd_text = allows_lcd_text, .gain_map_headroom = gain_map_headroom });
"""
assert s.count(old_begin) == 1, s.count(old_begin)
s = s.replace(old_begin, new_begin, 1)

# --- 4) end_painting: restore clip + update the store history
old_end = """    (void)adopt_own(*static_cast<SkiaPainter*>(painter));
#ifdef AK_OS_ANDROID
    if (m_band_clip_surface) {
        m_band_clip_surface->canvas().restoreToCount(m_band_clip_save_count);
        m_band_clip_surface = nullptr;
    }
#endif
    if (!m_painting_context_ids.is_empty())
        m_painting_context_ids.take_last();
"""
new_end = """    (void)adopt_own(*static_cast<SkiaPainter*>(painter));
#ifdef AK_OS_ANDROID
    {
        auto& band_state = store_band_clip();
        if (band_state.clip_surface) {
            band_state.clip_surface->canvas().restoreToCount(band_state.clip_save_count);
            band_state.clip_surface = nullptr;
        }
        auto& shift_state = store_shift();
        if (shift_state.clip_surface) {
            shift_state.clip_surface->canvas().restoreToCount(shift_state.clip_save_count);
            shift_state.clip_surface = nullptr;
        }
        // Copy the page store into the history for the next scroll-shift frame (after the painter and the clip are gone).
        if (shift_state.pending_history_surface) {
            auto* store = shift_state.pending_history_surface;
            shift_state.pending_history_surface = nullptr;
            auto const store_size = store->size();
            auto* sk_context = m_skia_backend_context ? m_skia_backend_context->sk_context() : nullptr;
            if (shift_state.enabled && sk_context) {
                if (!shift_state.history || shift_state.history_w != store_size.width() || shift_state.history_h != store_size.height()) {
                    shift_state.history = nullptr;
                    SkImageInfo history_info = SkImageInfo::Make(store_size.width(), store_size.height(), kRGBA_8888_SkColorType, kPremul_SkAlphaType);
                    shift_state.history = SkSurfaces::RenderTarget(sk_context, skgpu::Budgeted::kYes, history_info, 1, kTopLeft_GrSurfaceOrigin, nullptr);
                    shift_state.history_w = store_size.width();
                    shift_state.history_h = store_size.height();
                    shift_state.history_valid = false;
                }
                if (shift_state.history) {
                    auto snapshot = store->sk_image_snapshot<sk_sp<SkImage>>();
                    if (snapshot) {
                        auto* history_canvas = shift_state.history->getCanvas();
                        history_canvas->save();
                        history_canvas->resetMatrix();
                        SkPaint copy_paint;
                        copy_paint.setBlendMode(SkBlendMode::kSrc);
                        history_canvas->drawImageRect(snapshot, SkRect::MakeWH(static_cast<float>(store_size.width()), static_cast<float>(store_size.height())), SkSamplingOptions(SkFilterMode::kNearest), &copy_paint);
                        history_canvas->restore();
                        sk_context->flush(shift_state.history.get());
                        shift_state.history_valid = true;
                    }
                }
            }
        }
    }
#endif
    if (!m_painting_context_ids.is_empty())
        m_painting_context_ids.take_last();
"""
assert s.count(old_end) == 1, s.count(old_end)
s = s.replace(old_end, new_end, 1)

CPP.write_text(s, encoding="utf-8")
print("E2 bench+shift patched")
