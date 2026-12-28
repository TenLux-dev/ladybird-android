#!/usr/bin/env python3
"""E2-opt (scroll-shift v2): no history surface, no copy, no flush, no full-history blit from a copied buffer.
The previous frame's pixels come from an SkImage snapshot of the previous page store (Skia COW: no pixel copy as
long as that store is not drawn into again before the snapshot is released). Reverse scrolls shift with a negative
shiftPx (band at the top) instead of falling back to a full paint; the gap/direction fallbacks are removed, so only
missing history / sticky / delta==0 / oversize / resize remain fallbacks. Band clip on the store canvas is unchanged.
Applies to /root/lb-scrollshift (feat/vc53-scroll-shift)."""
from pathlib import Path

P = Path("/root/lb-scrollshift/Services/Compositor/CompositorState.cpp")
s = P.read_text(encoding="utf-8")

# 1) state struct
old = """    sk_sp<SkSurface> history;
    int history_w { 0 };
    int history_h { 0 };
    bool history_valid { false };
"""
new = """    // E2-opt: the previous page store itself, kept alive by a reference, and its size. The previous frame's pixels
    // are taken as an SkImage snapshot of that surface at the start of the next page paint (Skia's GPU snapshot
    // shares the texture; it only copies if the surface is drawn into before the snapshot is released, which is the
    // same-store case). No history surface, no store->history copy, no flush.
    RefPtr<Gfx::PaintingSurface> prev_surface;
    int prev_w { 0 };
    int prev_h { 0 };
    bool prev_valid { false };
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)
s = s.replace("pending_history_surface", "pending_image_surface")
assert s.count("pending_image_surface") == 5

# 2) begin_painting shift branch
start_marker = "        } else if (shift_state.enabled && !band_state.clip_surface && !shift_state.clip_surface) {\n"
start = s.index(start_marker)
end_marker = "    }\n#endif\n    auto painter = make<SkiaPainter>(surface, canvas_at_start_of(target_state)"
end = s.index(end_marker, start)
new_branch = '''        } else if (shift_state.enabled && !band_state.clip_surface && !shift_state.clip_surface) {
            // E2-opt: shift the previous frame's pixels into this store from an SkImage snapshot of the previous
            // store instead of from a copied history surface. Android keeps six backing stores, so the store painted
            // next is normally another one: the snapshot shares the previous store's texture, nothing is copied.
            // If the same store is painted again (prev_surface == &surface), the snapshot is of this surface before
            // drawing and Skia copies it on the first draw (the old, slower path; logged as src=1).
            // Only the band the painter is about to draw is left out of the shift blit.
            shift_state.pending_image_surface = &surface;
            long long const rust_off = compositor_scroll_shift_actual_offset_um();
            bool const sticky = compositor_scroll_shift_actual_sticky() != 0;
            auto const now = MonotonicTime::now();
            bool const same_surface = shift_state.prev_surface.ptr() == &surface;
            sk_sp<SkImage> prev_source;
            if (shift_state.prev_surface && shift_state.prev_valid && shift_state.prev_w == store_size.width()
                && shift_state.prev_h == store_size.height()) {
                prev_source = shift_state.prev_surface->sk_image_snapshot<sk_sp<SkImage>>();
            }
            bool const ok = prev_source && prev_source->width() == store_size.width() && prev_source->height() == store_size.height()
                && rust_off != INT64_MIN && shift_state.last_painted_um != -9223372036854775807LL && !sticky;
            long long const delta = ok ? rust_off - shift_state.last_painted_um : 0;
            long long const max_delta_um = static_cast<long long>(shift_state.max_delta_px) * 1000LL;
            bool const small_enough = delta <= max_delta_um && delta >= -max_delta_um;
            bool shifted = false;
            // delta == 0 (stationary frame: scrollbar fade, caret, clamped scroll, page change), sticky content,
            // missing/mismatched history and jumps over maxDelta are full paints. A direction change is not:
            // a negative delta shifts the other way (band at the top).
            if (ok && delta != 0 && small_enough) {
                long long const total = delta + shift_state.residual_um;
                int const shift_px = static_cast<int>(llround(static_cast<double>(total) / 1000.0));
                if (shift_px != 0) {
                    auto& shift_canvas = surface.canvas();
                    shift_state.clip_save_count = shift_canvas.getSaveCount();
                    shift_canvas.save();
                    float const H = static_cast<float>(store_size.height());
                    float const W = static_cast<float>(store_size.width());
                    float const abs_shift = static_cast<float>(shift_px > 0 ? shift_px : -shift_px);
                    // Rows that receive shifted content: [0, H-shift) for a down-scroll, [|shift|, H) for a reverse.
                    shift_canvas.save();
                    shift_canvas.resetMatrix();
                    if (shift_px > 0)
                        shift_canvas.clipRect(SkRect::MakeXYWH(0.0f, 0.0f, W, H - abs_shift), SkClipOp::kIntersect, false);
                    else
                        shift_canvas.clipRect(SkRect::MakeXYWH(0.0f, abs_shift, W, H - abs_shift), SkClipOp::kIntersect, false);
                    SkPaint shift_paint;
                    shift_paint.setBlendMode(SkBlendMode::kSrc);
                    shift_canvas.drawImage(prev_source, 0.0f, -static_cast<float>(shift_px), SkSamplingOptions(SkFilterMode::kNearest), &shift_paint);
                    shift_canvas.restore();
                    // The band the painter draws over: the bottom |shift| rows for a down-scroll, the top |shift|
                    // rows for a reverse. A couple of pixels of overlap hide the seam.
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
                        warnln("STORE-SHIFT: shifted={} shiftPx={} delta={}мкс band={}% rust=1 src={}", shift_state.shifted_count, shift_px, delta,
                            static_cast<int>(llround(100.0 * abs_shift / H)), same_surface ? 1 : 0);
                    shifted = true;
                }
            }
            if (!shifted) {
                shift_state.fallback_count++;
                shift_state.last_delta_um = 0;
                shift_state.residual_um = 0;
                if (shift_state.fallback_count <= 5 || shift_state.fallback_count % 30 == 0)
                    warnln("STORE-SHIFT: fallback={} delta={}мкс ok={} small={} sticky={} rust={} off={} last={} src={}", shift_state.fallback_count, delta,
                        ok ? 1 : 0, small_enough ? 1 : 0, sticky ? 1 : 0, rust_off != INT64_MIN ? 1 : 0, rust_off, shift_state.last_painted_um,
                        same_surface ? 1 : 0);
            }
            if (rust_off != INT64_MIN)
                shift_state.last_painted_um = rust_off;
            shift_state.last_time = now;
            shift_state.has_time = true;
        }
'''
s = s[:start] + new_branch + s[end:]

# 3) end_painting: replace history copy with remembering the painted store
old_start_marker = "        // Copy the page store into the history for the next scroll-shift frame (after the painter and the clip are gone).\n"
a = s.index(old_start_marker)
old_end_marker = "    }\n#endif\n    if (!m_painting_context_ids.is_empty())\n"
b = s.index(old_end_marker, a)
new_end = '''        // E2-opt: remember the store this frame was painted into (with a reference, so a resize that drops the old
        // stores cannot leave a dangling pointer). The next page paint snapshots it as its shift source: no copy,
        // no history surface, no flush here. Skia's snapshot of a GPU surface shares its texture; the store is not
        // drawn into again before the next frame's snapshot is released unless it is the very same store (then src=1).
        if (shift_state.pending_image_surface) {
            auto* store = shift_state.pending_image_surface;
            shift_state.pending_image_surface = nullptr;
            if (shift_state.enabled) {
                auto const store_size = store->size();
                shift_state.prev_surface = adopt_ref(*store);
                shift_state.prev_w = store_size.width();
                shift_state.prev_h = store_size.height();
                shift_state.prev_valid = true;
            }
        }
'''
s = s[:a] + new_end + s[b:]

P.write_text(s, encoding="utf-8")
print("shift-opt patch applied")
