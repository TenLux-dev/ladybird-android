#!/usr/bin/env python3
"""Guard: only shift when the previous page paint was of the same compositor context (tabs/context switches -> full paint)."""
from pathlib import Path
P = Path("/root/lb-scrollshift/Services/Compositor/CompositorState.cpp")
s = P.read_text(encoding="utf-8")

old = """    RefPtr<Gfx::PaintingSurface> prev_surface;
    int prev_w { 0 };
    int prev_h { 0 };
    bool prev_valid { false };
"""
new = """    RefPtr<Gfx::PaintingSurface> prev_surface;
    int prev_w { 0 };
    int prev_h { 0 };
    bool prev_valid { false };
    u64 prev_context_value { 0 };
    bool prev_has_context { false };
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """            bool const same_surface = shift_state.prev_surface.ptr() == &surface;
            sk_sp<SkImage> prev_source;
"""
new = """            bool const same_surface = shift_state.prev_surface.ptr() == &surface;
            bool const same_context = shift_state.prev_has_context && shift_state.prev_context_value == context_id.value();
            sk_sp<SkImage> prev_source;
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """            bool const ok = prev_source && prev_source->width() == store_size.width() && prev_source->height() == store_size.height()
                && rust_off != INT64_MIN && shift_state.last_painted_um != -9223372036854775807LL && !sticky;
"""
new = """            bool const ok = prev_source && prev_source->width() == store_size.width() && prev_source->height() == store_size.height()
                && same_context && rust_off != INT64_MIN && shift_state.last_painted_um != -9223372036854775807LL && !sticky;
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """                shift_state.prev_w = store_size.width();
                shift_state.prev_h = store_size.height();
                shift_state.prev_valid = true;
"""
new = """                shift_state.prev_w = store_size.width();
                shift_state.prev_h = store_size.height();
                shift_state.prev_valid = true;
                shift_state.prev_context_value = m_painting_context_ids.last().value();
                shift_state.prev_has_context = true;
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

P.write_text(s, encoding="utf-8")
print("context guard applied")
