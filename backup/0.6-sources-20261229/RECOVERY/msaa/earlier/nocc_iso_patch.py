#!/usr/bin/env python3
"""Isolate no-content-cache.flag by function: separate flags
  nocc-rect.flag    -> draw_cached_rect_fill returns false
  nocc-rounded.flag -> draw_cached_rounded_rect + draw_cached_rounded_rect_batch return false
  nocc-glyph.flag   -> draw_cached_glyph_run returns false
  nocc-raster.flag  -> draw_cached_raster_run returns false
  no-content-cache.flag -> all of them (as before)
Also adds `force-content-cache.flag`? no.
"""
from pathlib import Path
p = Path("/root/lb-cand4/Services/Compositor/SkiaPainter.cpp")
s = p.read_text()

anchor = "bool no_content_cache_flag()\n{\n"
assert s.count(anchor) == 1
helper = '''bool nocc_flag(char const* name)
{
    char path[256];
    snprintf(path, sizeof(path), "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/%s", name);
    if (FILE* f = fopen(path, "r")) {
        fclose(f);
        return true;
    }
    return false;
}

'''
s = s.replace(anchor, helper + anchor, 1)
# need <cstdio> snprintf: FILE/fopen already used; snprintf likely available via existing includes; fallback use string concat:
if "#include <cstdio>" not in s and "#include <stdio.h>" not in s:
    print("NOTE: no cstdio include found; snprintf may still come via transitive includes")

old = "    if (no_content_cache_flag())\n        return false;\n"
targets = [
    ("bool SkiaPainter::draw_cached_rect_fill(", "nocc-rect.flag", "nocc_rect"),
    ("bool SkiaPainter::draw_cached_rounded_rect(", "nocc-rounded.flag", "nocc_rounded"),
    ("bool SkiaPainter::draw_cached_rounded_rect_batch(", "nocc-rounded.flag", "nocc_rounded_batch"),
    ("bool SkiaPainter::draw_cached_glyph_run(", "nocc-glyph.flag", "nocc_glyph"),
    ("bool SkiaPainter::draw_cached_raster_run(", "nocc-raster.flag", "nocc_raster"),
]
for fn, flag, ident in targets:
    i = s.index(fn)
    j = s.index(old, i)
    assert j - i < 500, (fn, j - i)
    rep = ('    static bool const %s = nocc_flag("%s");\n'
           '    if (no_content_cache_flag() || %s)\n        return false;\n' % (ident, flag, ident))
    s = s[:j] + rep + s[j + len(old):]

p.write_text(s)
print("isolation flags applied: nocc-rect / nocc-rounded / nocc-glyph / nocc-raster (+ no-content-cache = all)")
