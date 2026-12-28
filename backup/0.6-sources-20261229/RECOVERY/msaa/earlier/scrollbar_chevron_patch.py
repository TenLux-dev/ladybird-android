#!/usr/bin/env python3
"""Limes 1b chevron scrollbar: replace classic ▲/▼ triangles with tray-handle-style chevrons on a slim
rounded rail, and disable the (now decorative) arrow hit zones. Applied to /root/lb-scrollbar-1b."""
from pathlib import Path

SRC = Path("/root/lb-scrollbar-1b")
cpp_path = SRC / "Services/Compositor/SkiaPainter.cpp"
rs_path = SRC / "Services/Compositor/Rust/src/scrollbar_controller.rs"

cpp = cpp_path.read_text(encoding="utf-8")
anchor = """    auto& canvas = surface().canvas();

    SkPaint gutter_fill_paint;
"""
assert cpp.count(anchor) == 1, cpp.count(anchor)

classic = r'''    auto& canvas = surface().canvas();

    // Limes 1b (chevron): Classic scrollbar = slim rounded rail + rounded thumb + tray-handle-style chevrons
    // (same geometry as res/drawable/ic_tray_chevron.xml: M5,15 L12,8 L19,15 with round caps/joins) instead of
    // the full-width gutter slab with ▲/▼ triangles. Colors stay theme-derived: rail/thumb use the page's
    // scrollbar colors, chevrons use the thumb color at full strength (white on dark/AMOLED, black on light),
    // so dark, light and AMOLED pages keep their own contrast. The end zones are decorative only (clicks off).
    if (scrollbar.classic && !gutter_rect.isEmpty()) {
        bool const vertical = gutter_rect.width() <= gutter_rect.height();
        float const span = std::min(gutter_rect.width(), gutter_rect.height());
        float const rail_inset = std::max(3.0f, span * 0.15f);
        float const rail_thickness = std::max(4.0f, span - 2.0f * rail_inset); // 40 px gutter -> 28 px rail

        SkRect rail_rect = gutter_rect;
        if (vertical) {
            float const min_cx = gutter_rect.fLeft + rail_inset + rail_thickness * 0.5f;
            float const max_cx = gutter_rect.fRight - rail_inset - rail_thickness * 0.5f;
            float const rail_cx = thumb_rect.isEmpty() ? gutter_rect.centerX() : std::min(std::max(thumb_rect.centerX(), min_cx), max_cx);
            rail_rect.fLeft = rail_cx - rail_thickness * 0.5f;
            rail_rect.fRight = rail_cx + rail_thickness * 0.5f;
            float const end_inset = std::min(9.0f, gutter_rect.height() * 0.15f);
            rail_rect.fTop += end_inset;
            rail_rect.fBottom -= end_inset;
        } else {
            float const min_cy = gutter_rect.fTop + rail_inset + rail_thickness * 0.5f;
            float const max_cy = gutter_rect.fBottom - rail_inset - rail_thickness * 0.5f;
            float const rail_cy = thumb_rect.isEmpty() ? gutter_rect.centerY() : std::min(std::max(thumb_rect.centerY(), min_cy), max_cy);
            rail_rect.fTop = rail_cy - rail_thickness * 0.5f;
            rail_rect.fBottom = rail_cy + rail_thickness * 0.5f;
            float const end_inset = std::min(9.0f, gutter_rect.width() * 0.15f);
            rail_rect.fLeft += end_inset;
            rail_rect.fRight -= end_inset;
        }
        if (rail_rect.width() > 0 && rail_rect.height() > 0) {
            SkPaint rail_paint;
            rail_paint.setAntiAlias(true);
            rail_paint.setColor(to_skia_color(scrollbar.track_color));
            rail_paint.setAlphaf(rail_paint.getAlphaf() * opacity);
            if (rail_paint.getAlphaf() > 0) {
                float const rail_radius = std::min(rail_rect.width(), rail_rect.height()) * 0.5f;
                canvas.drawRRect(SkRRect::MakeRectXY(rail_rect, rail_radius, rail_radius), rail_paint);
            }
        }

        if (!thumb_rect.isEmpty()) {
            auto thumb_box = thumb_rect;
            thumb_box.intersect(rail_rect);
            if (thumb_box.isEmpty())
                thumb_box = thumb_rect;
            float const thumb_radius = std::min(thumb_box.width(), thumb_box.height()) * 0.5f;
            auto thumb_rrect = SkRRect::MakeRectXY(thumb_box, thumb_radius, thumb_radius);
            SkPaint thumb_fill_paint;
            thumb_fill_paint.setColor(to_skia_color(scrollbar.thumb_color));
            thumb_fill_paint.setAlphaf(thumb_fill_paint.getAlphaf() * opacity);
            thumb_fill_paint.setAntiAlias(!rect_is_pixel_aligned(thumb_box));
            canvas.drawRRect(thumb_rrect, thumb_fill_paint);
            SkPaint stroke_paint;
            stroke_paint.setStroke(true);
            stroke_paint.setStrokeWidth(1);
            stroke_paint.setAntiAlias(true);
            stroke_paint.setColor(to_skia_color(scrollbar.thumb_outline_color));
            stroke_paint.setAlphaf(stroke_paint.getAlphaf() * opacity);
            canvas.drawRRect(thumb_rrect, stroke_paint);
        }

        // Chevron ends: the tray handle path is 14x7 in a 24 viewport with a 2.7 stroke; scale to ~45% of the
        // rail width (18 px in a 40 px gutter) and keep the same stroke-to-width ratio, round caps and joins.
        float const chevron_w = std::min(std::max(span * 0.45f, 14.0f), 20.0f);
        float const chevron_h = chevron_w * 0.5f;
        SkPaint chevron_paint;
        chevron_paint.setAntiAlias(true);
        chevron_paint.setStyle(SkPaint::kStroke_Style);
        chevron_paint.setStrokeWidth(chevron_w * (2.7f / 14.0f));
        chevron_paint.setStrokeCap(SkPaint::kRound_Cap);
        chevron_paint.setStrokeJoin(SkPaint::kRound_Join);
        chevron_paint.setColor(to_skia_color(scrollbar.thumb_color));
        chevron_paint.setAlphaf(std::min(1.0f, 0.85f * opacity));

        auto draw_chevron = [&](SkPoint center, bool far) {
            float const dir = far ? 1.0f : -1.0f;
            SkPath path;
            if (vertical) {
                path.moveTo(center.x() - chevron_w * 0.5f, center.y() - dir * chevron_h * 0.5f);
                path.lineTo(center.x(), center.y() + dir * chevron_h * 0.5f);
                path.lineTo(center.x() + chevron_w * 0.5f, center.y() - dir * chevron_h * 0.5f);
            } else {
                path.moveTo(center.x() - dir * chevron_w * 0.5f, center.y() - chevron_h * 0.5f);
                path.lineTo(center.x() + dir * chevron_w * 0.5f, center.y());
                path.lineTo(center.x() - dir * chevron_w * 0.5f, center.y() + chevron_h * 0.5f);
            }
            canvas.drawPath(path, chevron_paint);
        };
        if (vertical) {
            float const zone = std::min(gutter_rect.height() / 3.0f, span * 0.9f);
            draw_chevron(SkPoint::Make(rail_rect.centerX(), gutter_rect.fTop + zone * 0.5f), false); // ⌃ up
            draw_chevron(SkPoint::Make(rail_rect.centerX(), gutter_rect.fBottom - zone * 0.5f), true); // ⌄ down
        } else {
            float const zone = std::min(gutter_rect.width() / 3.0f, span * 0.9f);
            draw_chevron(SkPoint::Make(gutter_rect.fLeft + zone * 0.5f, rail_rect.centerY()), false); // ‹ left
            draw_chevron(SkPoint::Make(gutter_rect.fRight - zone * 0.5f, rail_rect.centerY()), true); // › right
        }
        return;
    }

    SkPaint gutter_fill_paint;
'''
cpp = cpp.replace(anchor, classic, 1)

# Remove the old ▲/▼ triangle block (from its comment to the closing brace of its `if`).
start = cpp.index("    // Limes 1b: classic scrollbars draw small ▲/▼ step arrows at the track ends.")
end_marker = "\n}\n\n// The turn that sets a run laid out as horizontal text"
end = cpp.index(end_marker, start)
cpp = cpp[:start].rstrip() + "\n" + cpp[end:]
assert "▲" not in cpp.split("paint_scrollbar")[1][:8000]
cpp_path.write_text(cpp, encoding="utf-8")

rs = rs_path.read_text(encoding="utf-8")
old_hit = """pub fn scrollbar_arrow_hit(
    scrollbar: &AsyncScrollbar,
    position_in_scrollbar_space: FloatPoint,
    expanded: bool,
) -> i32 {
    let (Some(near), Some(far)) = scrollbar_arrow_rects_for(scrollbar, expanded) else {
"""
new_hit = """pub fn scrollbar_arrow_hit(
    scrollbar: &AsyncScrollbar,
    position_in_scrollbar_space: FloatPoint,
    expanded: bool,
) -> i32 {
    // Limes 1b (chevron): the classic scrollbar end chevrons are decorative only — the ▲/▼ step-arrow hit
    // zones are disabled, so a press at an end falls through to the normal track paging/drag behaviour.
    const ARROW_CLICKS_ENABLED: bool = false;
    if !ARROW_CLICKS_ENABLED {
        return 0;
    }
    let (Some(near), Some(far)) = scrollbar_arrow_rects_for(scrollbar, expanded) else {
"""
assert rs.count(old_hit) == 1, rs.count(old_hit)
rs = rs.replace(old_hit, new_hit, 1)
rs_path.write_text(rs, encoding="utf-8")
print("patched SkiaPainter.cpp + scrollbar_controller.rs")
