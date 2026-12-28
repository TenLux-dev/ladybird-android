#!/usr/bin/env python3
"""E2-opt v3: sub-pixel (shift_px == 0) frames no longer fall back to a full paint — blit the previous store
unchanged, carry the fraction in the residual and clip the painter to nothing. Fallback log gets the individual
conditions (pv/sz/ctx/ps) so `ok=0` fallbacks can be diagnosed. Applies to /root/lb-scrollshift."""
from pathlib import Path
P = Path("/root/lb-scrollshift/Services/Compositor/CompositorState.cpp")
s = P.read_text(encoding="utf-8")

# 1) enabled log text
old = '''                warnln("STORE-SHIFT: enabled (store-level band shift; maxDelta={}px; gap<150ms; same direction; offset=rust)", shift_state.max_delta_px);
'''
new = '''                warnln("STORE-SHIFT: enabled (v2: snapshot previous store, no history copy; maxDelta={}px; reverse ok; fallback=sticky/delta0/oversize/resize)", shift_state.max_delta_px);
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)

# 2) ok computation with individual flags
old = '''            bool const same_surface = shift_state.prev_surface.ptr() == &surface;
            bool const same_context = shift_state.prev_has_context && shift_state.prev_context_value == context_id.value();
            sk_sp<SkImage> prev_source;
            if (shift_state.prev_surface && shift_state.prev_valid && shift_state.prev_w == store_size.width()
                && shift_state.prev_h == store_size.height()) {
                prev_source = shift_state.prev_surface->sk_image_snapshot<sk_sp<SkImage>>();
            }
            bool const ok = prev_source && prev_source->width() == store_size.width() && prev_source->height() == store_size.height()
                && same_context && rust_off != INT64_MIN && shift_state.last_painted_um != -9223372036854775807LL && !sticky;
'''
new = '''            bool const same_surface = shift_state.prev_surface.ptr() == &surface;
            bool const same_context = shift_state.prev_has_context && shift_state.prev_context_value == context_id.value();
            bool const has_prev = shift_state.prev_surface && shift_state.prev_valid;
            bool const size_ok = has_prev && shift_state.prev_w == store_size.width() && shift_state.prev_h == store_size.height();
            sk_sp<SkImage> prev_source;
            if (has_prev && size_ok)
                prev_source = shift_state.prev_surface->sk_image_snapshot<sk_sp<SkImage>>();
            bool const source_ok = prev_source && prev_source->width() == store_size.width() && prev_source->height() == store_size.height();
            bool const ok = source_ok && same_context && rust_off != INT64_MIN && shift_state.last_painted_um != -9223372036854775807LL && !sticky;
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)

# 3) zero-shift fast path
old = '''                long long const total = delta + shift_state.residual_um;
                int const shift_px = static_cast<int>(llround(static_cast<double>(total) / 1000.0));
                if (shift_px != 0) {
'''
new = '''                long long const total = delta + shift_state.residual_um;
                int const shift_px = static_cast<int>(llround(static_cast<double>(total) / 1000.0));
                if (shift_px == 0) {
                    // Sub-pixel scroll: the content moved by less than half a pixel. Keep the previous content as it
                    // is (blit the previous store unchanged), carry the fraction in residual, and clip the painter to
                    // nothing instead of paying for a full repaint. The next shift includes the carried fraction.
                    auto& shift_canvas = surface.canvas();
                    shift_state.clip_save_count = shift_canvas.getSaveCount();
                    shift_canvas.save();
                    shift_canvas.save();
                    shift_canvas.resetMatrix();
                    SkPaint shift_paint;
                    shift_paint.setBlendMode(SkBlendMode::kSrc);
                    shift_canvas.drawImage(prev_source, 0.0f, 0.0f, SkSamplingOptions(SkFilterMode::kNearest), &shift_paint);
                    shift_canvas.restore();
                    shift_canvas.clipRect(SkRect::MakeEmpty(), SkClipOp::kIntersect, false);
                    shift_state.clip_surface = &surface;
                    shift_state.shifted_count++;
                    shift_state.last_delta_um = delta;
                    shift_state.residual_um = total;
                    if (shift_state.shifted_count <= 3 || shift_state.shifted_count % 30 == 0)
                        warnln("STORE-SHIFT: shifted={} shiftPx=0 delta={}мкс band=0% rust=1 src={} zero=1", shift_state.shifted_count, delta, same_surface ? 1 : 0);
                    shifted = true;
                } else {
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)

# 4) fallback log with the individual conditions
old = '''                    warnln("STORE-SHIFT: fallback={} delta={}мкс ok={} small={} sticky={} rust={} off={} last={} src={}", shift_state.fallback_count, delta,
                        ok ? 1 : 0, small_enough ? 1 : 0, sticky ? 1 : 0, rust_off != INT64_MIN ? 1 : 0, rust_off, shift_state.last_painted_um,
                        same_surface ? 1 : 0);
'''
new = '''                    warnln("STORE-SHIFT: fallback={} delta={}мкс ok={} small={} sticky={} rust={} pv={} sz={} ctx={} ps={} off={} last={} src={}", shift_state.fallback_count, delta,
                        ok ? 1 : 0, small_enough ? 1 : 0, sticky ? 1 : 0, rust_off != INT64_MIN ? 1 : 0, has_prev ? 1 : 0, size_ok ? 1 : 0, same_context ? 1 : 0,
                        source_ok ? 1 : 0, rust_off, shift_state.last_painted_um, same_surface ? 1 : 0);
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)

P.write_text(s, encoding="utf-8")
print("v3 applied")
