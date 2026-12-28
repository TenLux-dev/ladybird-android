#!/usr/bin/env python3
"""A/B: `glyph-replay.flag` — reject DrawGlyphRun runs in quad_plan (per-run reject -> rejected_runs -> plain replay).
Also extends the layers.rs cache-miss fallback-replay to glyph_run quads (so a false from draw_cached_glyph_run
replays the run instead of dropping it)."""
from pathlib import Path

qp = Path("/root/lb-cand4/Libraries/LibCompositing/Rust/src/display_list/quad_plan.rs")
layers = Path("/root/lb-cand4/Services/Compositor/Rust/src/presenting/layers.rs")

s = qp.read_text()
anchor = "/// One constant-color rect the per-frame draw blits into the store.\n"
assert s.count(anchor) == 1
helper = '''fn glyph_replay_flag() -> bool {
    static F: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *F.get_or_init(|| std::fs::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/glyph-replay.flag").unwrap_or(false))
}

'''
s = s.replace(anchor, helper + anchor, 1)

old = '''                if header.command_type == DisplayListCommandType::DrawGlyphRun {
                    // Small text runs (the HUD, short labels) are cached as a raster keyed by the whole payload, so a
'''
new = '''                if header.command_type == DisplayListCommandType::DrawGlyphRun {
                    // Experiment `glyph-replay.flag`: reject the run so the plain replay driver draws it (in run
                    // order, in this same paint session, with the current scroll offsets) instead of a cached quad.
                    if glyph_replay_flag() {
                        run_reason = "glyph-run-replay";
                        valid = false;
                        return;
                    }
                    // Small text runs (the HUD, short labels) are cached as a raster keyed by the whole payload, so a
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)
qp.write_text(s)

s = layers.read_text()
old = "                        if !drawn && (quads[index].image.is_some() || quads[index].raster_payload.is_some()) && !run_replayed {\n"
new = "                        if !drawn\n                            && (quads[index].image.is_some() || quads[index].raster_payload.is_some() || quads[index].glyph_run.is_some())\n                            && !run_replayed\n                        {\n"
assert s.count(old) == 1
s = s.replace(old, new, 1)
layers.write_text(s)
print("glyph-replay patch applied (quad_plan reject + fallback for glyph_run)")
