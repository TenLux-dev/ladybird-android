#!/usr/bin/env python3
"""glyph-as-paths.flag: draw DrawGlyphRun as paths (SkFont::getPath -> SkPath -> drawPath) instead of drawTextBlob,
bypassing the Skia GPU glyph atlas."""
from pathlib import Path
p = Path("/root/lb-cand4/Services/Compositor/SkiaPainter.cpp")
s = p.read_text()

if "#include <Compositor/FontSkia.h>" not in s:
    anchor = '#include "AndroidHardwareBufferSurface.h"\n'
    assert s.count(anchor) == 1
    s = s.replace(anchor, anchor + '#include <Compositor/FontSkia.h>\n', 1)
if "#include <core/SkFont.h>" not in s:
    anchor = "#include <core/SkCanvas.h>\n"
    assert s.count(anchor) == 1
    s = s.replace(anchor, anchor + "#include <core/SkFont.h>\n", 1)

old = '''void SkiaPainter::play_command(DrawGlyphRun const& command)
{
    auto glyphs = inline_objects<DisplayListGlyph>(command.glyphs);
    if (glyphs.is_empty())
        return;

    auto& canvas = surface().canvas();
'''
new = '''void SkiaPainter::play_command(DrawGlyphRun const& command)
{
    auto glyphs = inline_objects<DisplayListGlyph>(command.glyphs);
    if (glyphs.is_empty())
        return;

    // Experiment `glyph-as-paths.flag`: draw the run as vector paths (SkFont::getPath -> SkPath -> drawPath) instead
    // of drawTextBlob, bypassing Skia's GPU glyph atlas entirely.
    static bool const glyph_as_paths = [] {
        if (FILE* f = fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/glyph-as-paths.flag", "r")) {
            fclose(f);
            return true;
        }
        return false;
    }();
    if (glyph_as_paths) {
        auto maybe_sk_font = skia_font(font(command.font_id), command.scale, false);
        if (!maybe_sk_font.has_value())
            return;
        auto& sk_font = *maybe_sk_font;
        SkPaint path_paint;
        path_paint.setAntiAlias(true);
        path_paint.setColor(to_skia_color(command.color));
        if (command.stroke_width > 0) {
            path_paint.setStyle(SkPaint::kStroke_Style);
            path_paint.setStrokeWidth(command.stroke_width);
            path_paint.setStrokeMiter(4);
        }
        auto font_ascent = font(command.font_id).pixel_metrics().ascent;
        SkPath path;
        for (auto const& glyph : glyphs) {
            SkPath glyph_path;
            if (!sk_font.getPath(glyph.glyph_id, &glyph_path))
                continue;
            glyph_path.offset(glyph.position.x() * command.scale, (glyph.position.y() + font_ascent) * command.scale);
            path.addPath(glyph_path);
        }
        auto& canvas = surface().canvas();
        canvas.save();
        if (command.orientation != Gfx::GlyphRunOrientation::Horizontal)
            canvas.concat(vertical_glyph_run_rotation(command.rect, command.orientation));
        canvas.translate(command.translation.x(), command.translation.y());
        canvas.drawPath(path, path_paint);
        canvas.restore();
        return;
    }

    auto& canvas = surface().canvas();
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)
p.write_text(s)
print("glyph-as-paths.flag patch applied")
