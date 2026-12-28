#!/usr/bin/env python3
"""Diagnostics flags (one build):
  glyph-bbox-fill.flag : in play_command(DrawGlyphRun) draw translucent red fill for glyph_bounding_rect + black stroke
                         for rect instead of glyphs (where/how big glyph runs are drawn).
  glyph-log.flag       : append a line per DrawGlyphRun to files/glyph-log.txt (capped): rect, translation, matrix,
                         saveCount, local clip bounds, m_direct_alpha, surface size, opaque bg.
  no-clip.flag         : SkiaPainter::push_clip / push_clip_path / push_clip_path_bytes / push_device_space_plane_clip
                         become a plain canvas.save() with no clip (tests whether the clip stack/clipping is the problem).
"""
from pathlib import Path
p = Path("/root/lb-cand4/Services/Compositor/SkiaPainter.cpp")
s = p.read_text()

old = '''void SkiaPainter::play_command(DrawGlyphRun const& command)
{
    auto glyphs = inline_objects<DisplayListGlyph>(command.glyphs);
    if (glyphs.is_empty())
        return;

    // Experiment `glyph-as-paths.flag`'''
new = '''static bool skp_diag_flag(char const* name)
{
    char path[256];
    // small fixed set: compare names by their first distinguishing char to avoid string building helpers
    if (name[0] == 'g' && name[10] == 'b') {
        if (FILE* f = fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/glyph-bbox-fill.flag", "r")) { fclose(f); return true; }
        return false;
    }
    if (name[0] == 'g' && name[10] == 'l') {
        if (FILE* f = fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/glyph-log.flag", "r")) { fclose(f); return true; }
        return false;
    }
    if (FILE* f = fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/no-clip.flag", "r")) { fclose(f); return true; }
    return false;
}

void SkiaPainter::play_command(DrawGlyphRun const& command)
{
    auto glyphs = inline_objects<DisplayListGlyph>(command.glyphs);
    if (glyphs.is_empty())
        return;

    {
        static bool const glyph_bbox_fill = skp_diag_flag("glyph-bbox-fill");
        static bool const glyph_log = skp_diag_flag("glyph-log");
        if (glyph_bbox_fill) {
            auto& canvas = surface().canvas();
            SkPaint fill;
            fill.setAntiAlias(false);
            fill.setColor(SkColorSetARGB(0x66, 0xff, 0x30, 0x30));
            fill.setStyle(SkPaint::kFill_Style);
            canvas.drawRect(to_skia_rect(command.glyph_bounding_rect), fill);
            SkPaint edge;
            edge.setAntiAlias(false);
            edge.setColor(SkColorSetARGB(0xff, 0x10, 0x10, 0x10));
            edge.setStyle(SkPaint::kStroke_Style);
            edge.setStrokeWidth(1.0f);
            canvas.drawRect(to_skia_rect(command.rect), edge);
            return;
        }
        if (glyph_log) {
            static FILE* log_file = [] {
                return fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/glyph-log.txt", "w");
            }();
            static unsigned long long seq = 0;
            if (log_file && seq < 3000) {
                auto& canvas = surface().canvas();
                auto m = canvas.getTotalMatrix();
                auto clip = canvas.getLocalClipBounds();
                auto sz = surface().size();
                fprintf(log_file,
                    "G#%llu rect=%d,%d,%d,%d gbrect=%d,%d,%d,%d tr=%.1f,%.1f mat=%.3f,%.3f,%.3f,%.3f,%.1f,%.1f save=%d clip=%.0f,%.0f,%.0f,%.0f dirA=%.2f surf=%dx%d obg=%d\\n",
                    seq++, command.rect.x(), command.rect.y(), command.rect.width(), command.rect.height(),
                    command.glyph_bounding_rect.x(), command.glyph_bounding_rect.y(), command.glyph_bounding_rect.width(), command.glyph_bounding_rect.height(),
                    command.translation.x(), command.translation.y(),
                    m.getScaleX(), m.getSkewX(), m.getSkewY(), m.getScaleY(), m.getTranslateX(), m.getTranslateY(),
                    canvas.getSaveCount(), clip.left(), clip.top(), clip.right(), clip.bottom(),
                    m_direct_alpha, sz.width(), sz.height(), m_opaque_text_background.isEmpty() ? 0 : 1);
                fflush(log_file);
            }
        }
    }

    // Experiment `glyph-as-paths.flag`'''
assert s.count(old) == 1
s = s.replace(old, new, 1)

# no-clip: clip functions become plain save()
for sig in [
    "void SkiaPainter::push_clip(ReplayClip const& clip)\n{\n",
    "void SkiaPainter::push_clip_path(Gfx::PathData const& path, u64 path_identity, Gfx::WindingRule winding_rule)\n{\n",
    "void SkiaPainter::push_clip_path_bytes(ReadonlyBytes path_bytes, Gfx::WindingRule winding_rule, Compositing::ClipMode mode)\n{\n",
    "void SkiaPainter::push_device_space_plane_clip(ReadonlySpan<Gfx::FloatVector3> polygon_vertices)\n{\n",
]:
    assert s.count(sig) == 1, sig[:60]
    s = s.replace(sig, sig + "    if (skp_diag_flag(\"no-clip\")) {\n        surface().canvas().save();\n        return;\n    }\n", 1)

p.write_text(s)
print("diagnostics patch applied (glyph-bbox-fill, glyph-log, no-clip)")
