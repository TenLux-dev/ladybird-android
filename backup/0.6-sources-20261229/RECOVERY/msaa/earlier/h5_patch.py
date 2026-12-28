#!/usr/bin/env python3
"""H5 + straight/one-layer + no-LCD experiments on top of 88a13c6a77e."""
from pathlib import Path

root = Path("/root/lb-cand4")
tiles = root / "Services/Compositor/Rust/src/presenting/tiles.rs"
layers = root / "Services/Compositor/Rust/src/presenting/layers.rs"

s = tiles.read_text()
anchor = "fn raster_scratch_surface_of_size(\n"
assert s.count(anchor) == 1
helpers = '''fn exp_flag_exists3(name: &str) -> bool {
    let path = format!("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/{name}");
    std::fs::exists(&path).unwrap_or(false)
}

/// H5 experiment: full damage — composite the whole raster every frame and clear it before compositing
/// (flag `tile-full-damage.flag`).
pub(super) fn tile_full_damage_enabled() -> bool {
    static F: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *F.get_or_init(|| {
        let on = exp_flag_exists3("tile-full-damage.flag");
        crate::diag_log(&format!("TILE-EXP-FLAG: tile_full_damage={}", on));
        on
    })
}

/// Straight/one-layer experiment: no tiles — replay the whole list straight into the store every frame
/// (flag `tile-straight-all.flag` / `tile-one-layer.flag`).
pub(super) fn tile_straight_all_enabled() -> bool {
    static F: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *F.get_or_init(|| {
        let on = exp_flag_exists3("tile-straight-all.flag") || exp_flag_exists3("tile-one-layer.flag");
        crate::diag_log(&format!("TILE-EXP-FLAG: tile_straight_all={}", on));
        on
    })
}

/// Text-cache experiment: disallow LCD text in tiled replay (flag `tile-no-lcd.flag`).
pub(super) fn tile_no_lcd_enabled() -> bool {
    static F: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *F.get_or_init(|| {
        let on = exp_flag_exists3("tile-no-lcd.flag");
        crate::diag_log(&format!("TILE-EXP-FLAG: tile_no_lcd={}", on));
        on
    })
}

'''
s = s.replace(anchor, helpers + anchor, 1)
tiles.write_text(s)

s = layers.read_text()

# 1) straight-all: return whole raster-shown rect as painted straight before the layer loop
old = "        let effect_geometry_by_raster_space: Vec<EffectGeometrySharedAmongReplays> =\n            stack.spaces.iter().map(|_| Default::default()).collect();\n        let mut rects_painted_straight = Vec::new();\n\n        for compositing in &layer_update.layers.compositing_of_layers {\n"
assert s.count(old) == 1, s.count(old)
new = "        let effect_geometry_by_raster_space: Vec<EffectGeometrySharedAmongReplays> =\n            stack.spaces.iter().map(|_| Default::default()).collect();\n        let mut rects_painted_straight = Vec::new();\n        if super::tiles::tile_straight_all_enabled() {\n            // Straight/one-layer experiment: no tiles at all; the compositor replays the whole list into the store.\n            return vec![rect_of_raster_shown];\n        }\n\n        for compositing in &layer_update.layers.compositing_of_layers {\n"
s = s.replace(old, new, 1)

# 2) no-LCD in tiled layers
old = "            let allows_lcd_text = layer_allows_lcd_text(stack, layer_index, layer_update.frame_allows_lcd_text);\n"
assert s.count(old) == 1, s.count(old)
new = "            let allows_lcd_text = layer_allows_lcd_text(stack, layer_index, layer_update.frame_allows_lcd_text)\n                && !super::tiles::tile_no_lcd_enabled();\n"
s = s.replace(old, new, 1)

# 3) H5: full damage in composite_frame_from_layers
old = "        if frame.frame_inputs.raster_to_frame.is_none() {\n            damage_rect = layer_update.damage_grown_over_what_composited_effects_read(damage_rect);\n        }\n        let raster_to_frame = frame.frame_inputs.raster_to_frame;\n"
assert s.count(old) == 1, s.count(old)
new = "        // H5 experiment: full damage — repaint the whole raster every composited frame.\n        if super::tiles::tile_full_damage_enabled() {\n            damage_rect = self.raster_rect();\n        }\n        if frame.frame_inputs.raster_to_frame.is_none() {\n            damage_rect = layer_update.damage_grown_over_what_composited_effects_read(damage_rect);\n        }\n        let raster_to_frame = frame.frame_inputs.raster_to_frame;\n"
s = s.replace(old, new, 1)

old = "        if raster_to_frame.is_some() || self.raster_rect() != rect_of_size(self.viewport_size) {\n            surface.with_target_state(state, || raster.clear(surface, frame.surface_clear_color()));\n        }\n"
assert s.count(old) == 1, s.count(old)
new = "        if super::tiles::tile_full_damage_enabled()\n            || raster_to_frame.is_some()\n            || self.raster_rect() != rect_of_size(self.viewport_size)\n        {\n            surface.with_target_state(state, || raster.clear(surface, frame.surface_clear_color()));\n        }\n"
s = s.replace(old, new, 1)

layers.write_text(s)
print("H5/straight/no-lcd patch applied")
