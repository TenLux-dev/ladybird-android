#!/usr/bin/env python3
"""Limes 1b final scrollbar («C · Минимал, без шевронов, углубление вместо акцента»):
classic style = only a 12 px pill thumb over a 2 px groove + 1 px soft highlight (inset 12 top/bottom),
palette chosen by SITE background luminance (dark site #7e8995/#46515c/#a6b1bd, light site
#c3ccd4/#8f9aa5/#e9edf1); explicit CSS scrollbar-color is respected. No rail, no chevrons.
Applied to /root/lb-scrollbar-1b on branch feat/scrollbar-1b-groove."""
from pathlib import Path

SRC = Path("/root/lb-scrollbar-1b")
cpp_path = SRC / "Services/Compositor/SkiaPainter.cpp"
cpp = cpp_path.read_text(encoding="utf-8")

start_marker = "    // Limes 1b (chevron): Classic scrollbar = slim rounded rail + rounded thumb + tray-handle-style chevrons"
end_marker = "\n    SkPaint gutter_fill_paint;\n"
i = cpp.index(start_marker)
j = cpp.index(end_marker, i)

new_block = r'''    // Limes 1b final («C · Минимал»): Classic scrollbar = only a 12 px rounded pill thumb over a 2 px groove
    // with a 1 px soft highlight down the middle (groove inset 12 px from the top and bottom). No rail, no
    // chevrons. Palette follows the SITE background, not the app theme: in the auto case LibWeb passes a
    // white thumb (alpha 128, track alpha 25, outline alpha 64) for dark backdrops and a black thumb for
    // light ones — chosen from the backdrop luminance under the scrollbar area; an explicit CSS
    // scrollbar-color keeps its own thumb/track colors (highlight = the existing lightened outline).
    // Arrow hit zones are already disabled; track paging stays untouched.
    if (scrollbar.classic && !gutter_rect.isEmpty()) {
        bool const vertical = gutter_rect.width() <= gutter_rect.height();
        auto thumb_src = to_skia_color(scrollbar.thumb_color);
        auto track_src = to_skia_color(scrollbar.track_color);
        auto outline_src = to_skia_color(scrollbar.thumb_outline_color);
        bool const auto_colors = SkColorGetA(thumb_src) == 128 && SkColorGetA(track_src) == 25 && SkColorGetA(outline_src) == 64;
        SkColor thumb_color = thumb_src;
        SkColor groove_color = track_src;
        SkColor highlight_color = outline_src;
        if (auto_colors) {
            bool const dark_site = SkColorGetR(thumb_src) + SkColorGetG(thumb_src) + SkColorGetB(thumb_src) > 384;
            if (dark_site) {
                thumb_color = SkColorSetRGB(0x7e, 0x89, 0x95);
                groove_color = SkColorSetRGB(0x46, 0x51, 0x5c);
                highlight_color = SkColorSetRGB(0xa6, 0xb1, 0xbd);
            } else {
                thumb_color = SkColorSetRGB(0xc3, 0xcc, 0xd4);
                groove_color = SkColorSetRGB(0x8f, 0x9a, 0xa5);
                highlight_color = SkColorSetRGB(0xe9, 0xed, 0xf1);
            }
        } else {
            if (SkColorGetA(groove_color) == 0)
                groove_color = SkColorSetA(thumb_color, 96);
            if (SkColorGetA(highlight_color) == 0)
                highlight_color = SkColorSetA(thumb_color, 160);
        }
        float const fade = std::min(1.0f, std::max(0.0f, opacity));
        auto faded = [&](SkColor color) {
            return SkColorSetA(color, static_cast<U8CPU>(std::lround(SkColorGetA(color) * fade)));
        };
        thumb_color = faded(thumb_color);
        groove_color = faded(groove_color);
        highlight_color = faded(highlight_color);

        float const cx = vertical ? gutter_rect.centerX() : gutter_rect.centerY();
        float const groove_start = vertical ? gutter_rect.fTop + 12.0f : gutter_rect.fLeft + 12.0f;
        float const groove_end = vertical ? gutter_rect.fBottom - 12.0f : gutter_rect.fRight - 12.0f;
        if (groove_end > groove_start) {
            SkPaint groove_paint;
            groove_paint.setAntiAlias(true);
            groove_paint.setStyle(SkPaint::kStroke_Style);
            groove_paint.setStrokeWidth(2.0f);
            groove_paint.setStrokeCap(SkPaint::kRound_Cap);
            groove_paint.setColor(groove_color);
            SkPaint highlight_paint;
            highlight_paint.setAntiAlias(true);
            highlight_paint.setStyle(SkPaint::kStroke_Style);
            highlight_paint.setStrokeWidth(1.0f);
            highlight_paint.setStrokeCap(SkPaint::kRound_Cap);
            highlight_paint.setColor(highlight_color);
            if (vertical) {
                canvas.drawLine(cx, groove_start, cx, groove_end, groove_paint);
                canvas.drawLine(cx + 1.5f, groove_start, cx + 1.5f, groove_end, highlight_paint);
            } else {
                canvas.drawLine(groove_start, cx, groove_end, cx, groove_paint);
                canvas.drawLine(groove_start, cx + 1.5f, groove_end, cx + 1.5f, highlight_paint);
            }
        }

        if (!thumb_rect.isEmpty()) {
            float const gutter_span = vertical ? gutter_rect.width() : gutter_rect.height();
            float const pill_thickness = std::min(12.0f, std::max(4.0f, gutter_span - 2.0f));
            auto pill = thumb_rect;
            if (vertical) {
                pill.fLeft = cx - pill_thickness * 0.5f;
                pill.fRight = cx + pill_thickness * 0.5f;
            } else {
                pill.fTop = cx - pill_thickness * 0.5f;
                pill.fBottom = cx + pill_thickness * 0.5f;
            }
            float const pill_radius = std::min(pill.width(), pill.height()) * 0.5f;
            SkPaint thumb_paint;
            thumb_paint.setAntiAlias(true);
            thumb_paint.setColor(thumb_color);
            canvas.drawRRect(SkRRect::MakeRectXY(pill, pill_radius, pill_radius), thumb_paint);
        }
        return;
    }
'''
cpp = cpp[:i] + new_block + cpp[j:]
cpp_path.write_text(cpp, encoding="utf-8")
print("groove classic scrollbar applied; removed chars:", j - i, "new chars:", len(new_block))
# sanity: no chevron/rail refs in paint_scrollbar region
fn = cpp[cpp.index("void SkiaPainter::paint_scrollbar"): cpp.index("// The turn that sets a run laid out as horizontal text")]
for bad in ["SkPathBuilder", "chevron", "rail_"]:
    assert bad not in fn, bad
print("sanity ok")
