#!/usr/bin/env python3
"""H1 experiment patch for tiled/replay corruption: selectable tile-scratch mode via flag file.
Modes (`files/tile-scratch.flag`): unique | flush | direct ; absent/other = cached scratch (old behaviour).
"""
from pathlib import Path

p = Path("/root/lb-cand4/Services/Compositor/Rust/src/presenting/tiles.rs")
s = p.read_text()

# 1. helper: mode reader (OnceLock), placed before raster_scratch_surface_of_size
anchor = "fn raster_scratch_surface_of_size(\n"
assert s.count(anchor) == 1
helper = '''// H1 experiment (tiled/replay fast-scroll corruption): how tiles that need the scratch path are rastered.
// Flag file `files/tile-scratch.flag`: "unique" = a fresh scratch surface for every batch; "flush" = wait for the GPU
// to finish reading the scratch before it may be reused; "direct" = replay every tile straight into its own surface
// (no scratch at all). Absent/other = cached scratch, the old behaviour.
fn tile_scratch_mode() -> u8 {
    static MODE: std::sync::OnceLock<u8> = std::sync::OnceLock::new();
    *MODE.get_or_init(|| {
        let path = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/tile-scratch.flag";
        let raw = std::fs::read_to_string(path).unwrap_or_default();
        let mode = match raw.trim() {
            "unique" => 1u8,
            "flush" => 2,
            "direct" => 3,
            _ => 0,
        };
        crate::diag_log(&format!("TILE-SCRATCH-MODE: mode={} raw={:?}", mode, raw.trim()));
        mode
    })
}

'''
s = s.replace(anchor, helper + anchor, 1)

# 2. condition: force direct path in mode 3
old_cond = "            let was_rastered = if largest_raster_margin_if_every_one_is_known == Some(0) && batch_tiles.len() == 1 {\n"
new_cond = "            let force_direct = tile_scratch_mode() == 3;\n            let was_rastered = if (largest_raster_margin_if_every_one_is_known == Some(0) && batch_tiles.len() == 1) || force_direct {\n"
assert s.count(old_cond) == 1
s = s.replace(old_cond, new_cond, 1)

# 3. single-tile direct branch: in force_direct mode with several tiles, replay each tile straight into its own surface
old_body = '''                let TileRasterTarget {
                    surface,
                    rect_in_layer_space,
                    rect_surface_holds,
                } = pooled_surface_and_rect_to_raster(&self.pool, batch_tiles[0]);
                let state = surface
                    .target_state()
                    .translated(-rect_surface_holds.x as f32, -rect_surface_holds.y as f32)
                    .clipped(rect_in_layer_space);
                surface.with_target_state(state, || {
                    raster.clear(&surface, clear_color);
                    replay_tiles(&surface, &batch_tiles, headroom);
                });
                true
            } else {
'''
new_body = '''                if force_direct && batch_tiles.len() > 1 {
                    for tile in &batch_tiles {
                        let TileRasterTarget {
                            surface,
                            rect_in_layer_space,
                            rect_surface_holds,
                        } = pooled_surface_and_rect_to_raster(&self.pool, tile);
                        let state = surface
                            .target_state()
                            .translated(-rect_surface_holds.x as f32, -rect_surface_holds.y as f32)
                            .clipped(rect_in_layer_space);
                        surface.with_target_state(state, || {
                            raster.clear(&surface, clear_color);
                            replay_tiles(&surface, std::slice::from_ref(tile), headroom);
                        });
                    }
                } else {
                    let TileRasterTarget {
                        surface,
                        rect_in_layer_space,
                        rect_surface_holds,
                    } = pooled_surface_and_rect_to_raster(&self.pool, batch_tiles[0]);
                    let state = surface
                        .target_state()
                        .translated(-rect_surface_holds.x as f32, -rect_surface_holds.y as f32)
                        .clipped(rect_in_layer_space);
                    surface.with_target_state(state, || {
                        raster.clear(&surface, clear_color);
                        replay_tiles(&surface, &batch_tiles, headroom);
                    });
                }
                true
            } else {
'''
assert s.count(old_body) == 1
s = s.replace(old_body, new_body, 1)

# 4. scratch path: mode 1 unique scratch, mode 2 flush
old_scratch = '''                let scratch = raster_scratch_surface_of_size(
                    &mut self.raster_scratch_surfaces[pixel_range as usize],
                    env,
                    size_of(scratch_rect_in_space),
                    like,
                    pixel_range,
                );
                if let Some(scratch) = &scratch {
                    replay_into_scratch_and_copy_into_tiles(
                        raster,
                        scratch,
                        &target_tiles,
                        scratch_rect_in_space,
                        clear_color,
                        &|target| {
                            replay_tiles(target, &tiles_replayed, headroom);
                        },
                    );
                }
                scratch.is_some()
'''
new_scratch = '''                let scratch_mode = tile_scratch_mode();
                let scratch = if scratch_mode == 1 {
                    // H1 unique-scratch: a fresh surface for every batch (nothing is reused across batches/frames).
                    let mut fresh: Option<Rc<PaintingSurface>> = None;
                    raster_scratch_surface_of_size(
                        &mut fresh,
                        env,
                        size_of(scratch_rect_in_space),
                        like,
                        pixel_range,
                    )
                } else {
                    raster_scratch_surface_of_size(
                        &mut self.raster_scratch_surfaces[pixel_range as usize],
                        env,
                        size_of(scratch_rect_in_space),
                        like,
                        pixel_range,
                    )
                };
                if let Some(scratch) = &scratch {
                    replay_into_scratch_and_copy_into_tiles(
                        raster,
                        scratch,
                        &target_tiles,
                        scratch_rect_in_space,
                        clear_color,
                        &|target| {
                            replay_tiles(target, &tiles_replayed, headroom);
                        },
                    );
                    if scratch_mode == 2 {
                        // H1 flush: wait for the GPU to finish reading the scratch before it may be reused.
                        raster.flush(scratch);
                    }
                }
                scratch.is_some()
'''
assert s.count(old_scratch) == 1
s = s.replace(old_scratch, new_scratch, 1)

p.write_text(s)
print("H1 patch applied: helper + force_direct + unique/flush scratch")
