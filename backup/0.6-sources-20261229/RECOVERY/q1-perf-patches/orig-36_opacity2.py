#!/usr/bin/env python3
"""Add the opacity fast path to the no-box resolved-value function (the path getComputedStyle takes when the
property needs no layout)."""
from pathlib import Path

p = Path("/root/lb-q1/Libraries/LibWeb/Rust/src/css/resolved_value.rs")
s = p.read_text(encoding="utf-8")
old = (
    "        property_id::MAX_HEIGHT | property_id::MAX_WIDTH => resolve_unresolvable_anchor_functions(property, computed()),\n"
    "        _ => computed(),\n"
    "    };\n"
    "    StyleValueArc::into_raw(resolved)\n"
    "}\n"
)
new = (
    "        property_id::MAX_HEIGHT | property_id::MAX_WIDTH => resolve_unresolvable_anchor_functions(property, computed()),\n"
    "        // OPTIMIZATION: opacity's resolved value is its computed value, a plain number. Read it from the\n"
    "        //               group directly instead of asking C++ for the computed style value and resolving it\n"
    "        //               back through the callback (the Q1 read path: getComputedStyle().opacity).\n"
    "        property_id::OPACITY => number(f64::from(effects.opacity)).into_arc(),\n"
    "        _ => computed(),\n"
    "    };\n"
    "    StyleValueArc::into_raw(resolved)\n"
    "}\n"
)
assert s.count(old) == 1, s.count(old)
p.write_text(s.replace(old, new, 1), encoding="utf-8", newline="")
print("opacity fast path added to rust_resolved_value_of_style")
