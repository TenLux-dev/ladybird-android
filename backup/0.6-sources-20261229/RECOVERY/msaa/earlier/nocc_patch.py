#!/usr/bin/env python3
"""no-content-cache.flag: disable cached-content callbacks in SkiaPainter (glyph runs / raster runs / rounded rects / rect fills)."""
from pathlib import Path
p = Path("/root/lb-cand4/Services/Compositor/SkiaPainter.cpp")
s = p.read_text()
anchor = "bool SkiaPainter::draw_cached_rect_fill(u64 key, Gfx::IntSize size, Gfx::IntRect rect, u32 color)\n"
assert s.count(anchor) == 1
helper = '''namespace {
// Experiment flag `no-content-cache.flag`: never serve or store cached content images (glyph/raster runs, rounded rects,
// rect fills) — every run is rasterized directly instead.
bool no_content_cache_flag()
{
    static bool const on = [] {
        if (FILE* f = fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/no-content-cache.flag", "r")) {
            fclose(f);
            return true;
        }
        return false;
    }();
    return on;
}
}

'''
s = s.replace(anchor, helper + anchor, 1)

for fn in [
    "bool SkiaPainter::draw_cached_rect_fill(u64 key, Gfx::IntSize size, Gfx::IntRect rect, u32 color)\n{\n",
    "bool SkiaPainter::draw_cached_rounded_rect(u64 key, RustFFI::ResolvedFillRectWithRoundedCorners const& fill)\n{\n",
    "bool SkiaPainter::draw_cached_rounded_rect_batch(ReadonlySpan<RustFFI::CachedRoundedRectBatchItem> items)\n{\n",
    "bool SkiaPainter::draw_cached_glyph_run(u64 key, u8 const* payload_bytes, size_t payload_len)\n{\n",
    "bool SkiaPainter::draw_cached_raster_run(u64 key, Gfx::IntSize size, u8 command_type, u8 const* record_bytes, size_t record_len, Gfx::IntPoint origin, Gfx::IntRect rect, float opacity)\n{\n",
]:
    assert s.count(fn) == 1, fn[:60]
    s = s.replace(fn, fn + "    if (no_content_cache_flag())\n        return false;\n", 1)

p.write_text(s)
print("no-content-cache flag added to 5 cached-content functions")
