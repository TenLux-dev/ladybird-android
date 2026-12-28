#!/usr/bin/env python3
"""H3/H4/H2 experiment flags on top of H1 branch (candidate-5 + tile-scratch modes):
  tile-flush-comp.flag  (H3a) flush/GPU-wait store after tiles composited into it (layers.rs composite_frame_from_layers)
  tile-draw-flush.flag  (H3b) sync flush after each surface_draw_surface (C++ CompositorState.cpp)
  tile-nospans.flag     (H4)  replay the whole list into every tile (record_spans=None)
  tile-no-reuse.flag    (H2)  never take spare/held tile surfaces: create a fresh surface per tile
"""
from pathlib import Path

root = Path("/root/lb-cand4")
tiles = root / "Services/Compositor/Rust/src/presenting/tiles.rs"
layers = root / "Services/Compositor/Rust/src/presenting/layers.rs"
cpp = root / "Services/Compositor/CompositorState.cpp"

# ---------- tiles.rs: flag helpers ----------
s = tiles.read_text()
anchor = "fn raster_scratch_surface_of_size(\n"
assert s.count(anchor) == 1
helpers = '''fn exp_flag_exists(name: &str) -> bool {
    let path = format!("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/{name}");
    std::fs::exists(&path).unwrap_or(false)
}

/// H3a: flush/GPU-wait the store after tiles were composited into it (flag `tile-flush-comp.flag`).
pub(super) fn h3_flush_composite_enabled() -> bool {
    static F: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *F.get_or_init(|| {
        let on = exp_flag_exists("tile-flush-comp.flag");
        crate::diag_log(&format!("TILE-EXP-FLAG: h3_flush_composite={}", on));
        on
    })
}

/// H4: replay the whole list into every tile, ignoring the tile-key record spans (flag `tile-nospans.flag`).
pub(super) fn h4_nospans_enabled() -> bool {
    static F: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *F.get_or_init(|| {
        let on = exp_flag_exists("tile-nospans.flag");
        crate::diag_log(&format!("TILE-EXP-FLAG: h4_nospans={}", on));
        on
    })
}

/// H2: never take spare/held tile surfaces, create a fresh surface per tile (flag `tile-no-reuse.flag`).
pub(super) fn h2_no_reuse_enabled() -> bool {
    static F: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *F.get_or_init(|| {
        let on = exp_flag_exists("tile-no-reuse.flag");
        crate::diag_log(&format!("TILE-EXP-FLAG: h2_no_reuse={}", on));
        on
    })
}

'''
s = s.replace(anchor, helpers + anchor, 1)

# H2: surface acquisition chain
old = '''                    let surface = surface_held_by_this_layer_alone
                        .or_else(|| spare_surfaces.take(SIZE_OF_TILE_SURFACE, surface_can_be_drawn_and_shown))
                        .or_else(|| {
                            if !window_server_shows_tiles {
                                return None;
                            }
'''
new = '''                    let no_reuse = h2_no_reuse_enabled();
                    let surface = (if no_reuse { None } else { surface_held_by_this_layer_alone })
                        .or_else(|| {
                            if no_reuse {
                                return None;
                            }
                            spare_surfaces.take(SIZE_OF_TILE_SURFACE, surface_can_be_drawn_and_shown)
                        })
                        .or_else(|| {
                            if no_reuse || !window_server_shows_tiles {
                                return None;
                            }
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)
tiles.write_text(s)

# ---------- layers.rs: H4 + H3a ----------
s = layers.read_text()
old = '''                    let tile_keys = &tile_keys().tile_keys;
                    let record_spans = tile_keys.record_spans_of_tiles(
                        tiles_replayed
                            .iter()
                            .map(|tile| tile_keys.tile(tile.coord).expect("a shown tile is keyed")),
                    );
                    replay(target, record_spans.as_deref(), gain_map_headroom);
'''
new = '''                    let tile_keys = &tile_keys().tile_keys;
                    let record_spans = tile_keys.record_spans_of_tiles(
                        tiles_replayed
                            .iter()
                            .map(|tile| tile_keys.tile(tile.coord).expect("a shown tile is keyed")),
                    );
                    // H4 experiment: replay the whole list into every tile (record spans ignored).
                    let nospans = super::tiles::h4_nospans_enabled();
                    replay(target, if nospans { None } else { record_spans.as_deref() }, gain_map_headroom);
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = '''        if !window_server_shows_layers {
            self.layers.window_server.did_paint_compositor_overlays_into_store();
        }
        damage_rect
    }
'''
new = '''        if !window_server_shows_layers {
            self.layers.window_server.did_paint_compositor_overlays_into_store();
        }
        // H3 experiment: flush/GPU-wait the store after the tiles were composited into it.
        if super::tiles::h3_flush_composite_enabled() {
            env.raster.flush(surface);
        }
        damage_rect
    }
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)
layers.write_text(s)

# ---------- C++: H3b flush after each draw_surface ----------
s = cpp.read_text()
old = '''            // Only tiles are drawn filtered.
            Gfx::draw_tile_image_rect(canvas, *image, Gfx::to_skia_rect(source_rect), Gfx::to_skia_rect(target_rect), sampling == RustFFI::SurfaceSampling::Linear, paint);
            return true; },'''
new = '''            // Only tiles are drawn filtered.
            Gfx::draw_tile_image_rect(canvas, *image, Gfx::to_skia_rect(source_rect), Gfx::to_skia_rect(target_rect), sampling == RustFFI::SurfaceSampling::Linear, paint);
            {
                // H3b experiment (flag `tile-draw-flush.flag`): sync flush after every surface draw (GPU-wait).
                static bool const tile_draw_flush = [] {
                    if (FILE* f = fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/tile-draw-flush.flag", "r")) {
                        fclose(f);
                        return true;
                    }
                    return false;
                }();
                if (tile_draw_flush)
                    mutable_surface(target).flush_and_submit();
            }
            return true; },'''
assert s.count(old) == 1
s = s.replace(old, new, 1)
cpp.write_text(s)
print("H2/H3/H4 patch applied (tiles.rs, layers.rs, CompositorState.cpp)")
