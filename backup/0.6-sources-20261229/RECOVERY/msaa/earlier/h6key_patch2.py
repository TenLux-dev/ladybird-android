#!/usr/bin/env python3
"""Tile-keying / H6 experiments on top of b1546e64b44."""
import re
from pathlib import Path

root = Path("/root/lb-cand4")
tiles = root / "Services/Compositor/Rust/src/presenting/tiles.rs"
layers = root / "Services/Compositor/Rust/src/presenting/layers.rs"

s = tiles.read_text()

anchor = "fn raster_scratch_surface_of_size(\n"
assert s.count(anchor) == 1
helpers = '''fn exp_flag_exists2(name: &str) -> bool {
    let path = format!("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/{name}");
    std::fs::exists(&path).unwrap_or(false)
}

/// Keying experiment: redraw every shown tile every frame (flags `tile-redraw-all.flag` / `tile-reraster-all.flag`).
pub(super) fn tile_redraw_all_enabled() -> bool {
    static F: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *F.get_or_init(|| {
        let on = exp_flag_exists2("tile-redraw-all.flag") || exp_flag_exists2("tile-reraster-all.flag");
        crate::diag_log(&format!("TILE-EXP-FLAG: tile_redraw_all={}", on));
        on
    })
}

/// H6 experiment: never make presentable/AHB tile surfaces (flag `tile-no-window-server.flag`).
pub(super) fn tile_no_window_server_enabled() -> bool {
    static F: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *F.get_or_init(|| {
        let on = exp_flag_exists2("tile-no-window-server.flag");
        crate::diag_log(&format!("TILE-EXP-FLAG: tile_no_window_server={}", on));
        on
    })
}

'''
s = s.replace(anchor, helpers + anchor, 1)

old = "        let mut tiles_to_raster: Vec<TileToRaster> = Vec::new();\n        for (shown_tile_index, tile) in shown.iter().enumerate() {\n"
new = "        let redraw_all = tile_redraw_all_enabled();\n        let mut tiles_to_raster: Vec<TileToRaster> = Vec::new();\n        for (shown_tile_index, tile) in shown.iter().enumerate() {\n"
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = '''            if tile_pool.get(&tile.content_hash).is_some_and(|pooled| {
                pooled_tile_holds_needed_part_drawable_into_frame(pooled) && pooled.holds_current_pixels
            }) {
                continue;
            }
'''
new = '''            if !redraw_all
                && tile_pool.get(&tile.content_hash).is_some_and(|pooled| {
                    pooled_tile_holds_needed_part_drawable_into_frame(pooled) && pooled.holds_current_pixels
                })
            {
                continue;
            }
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = '''                Some(pooled)
                    if pooled.surface().is_some_and(|surface| !surface.is_busy())
                        && pooled_tile_holds_needed_part_drawable_into_frame(pooled) =>
'''
new = '''                Some(pooled)
                    if !redraw_all
                        && pooled.surface().is_some_and(|surface| !surface.is_busy())
                        && pooled_tile_holds_needed_part_drawable_into_frame(pooled) =>
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = "                    let no_reuse = h2_no_reuse_enabled();\n"
new = "                    let no_reuse = h2_no_reuse_enabled() || redraw_all;\n"
assert s.count(old) == 1
s = s.replace(old, new, 1)

pat = re.compile(r"( *)if let Some\(replaced_tile\) = replaced_tile \{\n( *)spare_surfaces\.keep_surface_of\(replaced_tile, env\.now\);\n( *)\}")
def repl(m):
    i1, i2, i3 = m.group(1), m.group(2), m.group(3)
    return (i1 + "if let Some(replaced_tile) = replaced_tile {\n" + i2 + "if !redraw_all {\n" + i2
            + "    spare_surfaces.keep_surface_of(replaced_tile, env.now);\n" + i2 + "}\n" + i3 + "}")
s, n = pat.subn(repl, s)
print("keep_surface_of(replaced_tile) occurrences:", n)
assert n == 2

tiles.write_text(s)

s = layers.read_text()
old = "                    window_server_shows_tiles: layer_update.layers.window_server_compositing.is_ok(),\n"
new = "                    window_server_shows_tiles: layer_update.layers.window_server_compositing.is_ok()\n                        && !super::tiles::tile_no_window_server_enabled(),\n"
assert s.count(old) == 1
s = s.replace(old, new, 1)
layers.write_text(s)
print("H6/keying patch applied (tiles.rs, layers.rs)")
