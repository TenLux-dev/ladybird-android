#!/usr/bin/env python3
"""glyph-direct.flag: draw_cached_glyph_run never uses the cached glyph-run image: it rasterizes the run into its
temporary surface and blits that image directly (no cached_content_image lookup, no add_cached_content)."""
from pathlib import Path
p = Path("/root/lb-cand4/Services/Compositor/SkiaPainter.cpp")
s = p.read_text()

# 1) flag + skip lookup
old = '''    auto cached_image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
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
'''
new = '''    static bool const glyph_direct = [] {
        if (FILE* f = fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/glyph-direct.flag", "r")) {
            fclose(f);
            return true;
        }
        return false;
    }();
    if (!glyph_direct) {
        auto cached_image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
        if (cached_image)
            return draw_cached_content_image(*cached_image, cached_rect, 1.0f);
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
    if (glyph_direct) {
        // glyph-direct experiment: no cached glyph-run image at all: blit the freshly rasterized run straight away.
        return draw_cached_content_image(*image, cached_rect, 1.0f);
    }
    raster_cache().add_cached_content(key, size, m_resources.skia_backend_context, image);
    auto blit_image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
    if (!blit_image)
        blit_image = image;
    return draw_cached_content_image(*blit_image, cached_rect, 1.0f);
'''
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)
p.write_text(s)
print("glyph-direct.flag patch applied")
