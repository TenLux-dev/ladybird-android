#!/usr/bin/env python3
"""E2-minimal (band-clip bench) on feat/vc53-scroll-shift: with band-clip-bench.flag present, clip the page-store
paint to the bottom band so Skia rasterizes only the band. Default OFF. Measurement-only (no shift/history)."""
from pathlib import Path

CPP = Path("/root/lb-scrollshift/Services/Compositor/CompositorState.cpp")
H = Path("/root/lb-scrollshift/Services/Compositor/CompositorState.h")

s = CPP.read_text(encoding="utf-8")
h = H.read_text(encoding="utf-8")

# includes
old = "#include <core/SkCanvas.h>\n#include <core/SkImage.h>\n"
new = "#include <core/SkCanvas.h>\n#include <core/SkImage.h>\n#include <core/SkRect.h>\n#include <stdio.h>\n"
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

# begin_painting: install band clip before SkiaPainter is made
old = """    auto painter = make<SkiaPainter>(surface, canvas_at_start_of(target_state), painter_resources, PainterOptions { .allows_lcd_text = allows_lcd_text, .gain_map_headroom = gain_map_headroom });
    auto raster_painter = painter->raster_painter();
"""
new = """#ifdef AK_OS_ANDROID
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
    auto raster_painter = painter->raster_painter();
"""
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

# end_painting: restore the clip after the painter is gone
old = """    (void)adopt_own(*static_cast<SkiaPainter*>(painter));
    if (!m_painting_context_ids.is_empty())
        m_painting_context_ids.take_last();
"""
new = """    (void)adopt_own(*static_cast<SkiaPainter*>(painter));
#ifdef AK_OS_ANDROID
    if (m_band_clip_surface) {
        m_band_clip_surface->canvas().restoreToCount(m_band_clip_save_count);
        m_band_clip_surface = nullptr;
    }
#endif
    if (!m_painting_context_ids.is_empty())
        m_painting_context_ids.take_last();
"""
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

CPP.write_text(s, encoding="utf-8")

old = "    HashMap<Web::CompositorContextId, NonnullOwnPtr<PresentedContext>> m_presented_contexts;\n"
new = """#ifdef AK_OS_ANDROID
    // E2-minimal band-clip bench (band-clip-bench.flag, default OFF): clip the page-store paint to the bottom band.
    bool m_band_clip_flag_read { false };
    int m_band_clip_band_px { 0 };
    Gfx::PaintingSurface* m_band_clip_surface { nullptr };
    int m_band_clip_save_count { 0 };
#endif

    HashMap<Web::CompositorContextId, NonnullOwnPtr<PresentedContext>> m_presented_contexts;
"""
assert h.count(old) == 1, h.count(old)
h = h.replace(old, new, 1)
H.write_text(h, encoding="utf-8")
print("E2 bench patched")
