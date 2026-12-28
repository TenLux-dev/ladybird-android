#!/usr/bin/env python3
"""0.5.9 diag-only additions on top of QUADPLAN-DROP (feat/059-quadplan-drop):
  (A) DISPLAYLIST-ERR / DISPLAYLIST-RECV in diag.log: every display-list reception drop/Err path in core/messages.rs,
      plus a throttled success line with cumulative counters (stderr of the compositor does not reach logcat).
  (B) TILE-REUSE-EPOCH / WORLD-REUSE in presenting/layers.rs: structural_epoch stored in CachedRasterSpaceGeometry,
      DIAG TILE-REUSE gets epoch=ok|mismatch + reason=copy|noanim, TILE-REUSE-EPOCH line on mismatch, WORLD-REUSE
      summary every 60 geometry events (reuse_copy / reuse_noanim / new / epoch_mismatch).
Behaviour is unchanged; all lines go through diag_log (only when gpu-diag.flag exists).
"""
from pathlib import Path

ROOT = Path("/root/lb-b2")

# ---------------------------------------------------------------- (A) messages.rs
M = ROOT / "Services/Compositor/Rust/src/core/messages.rs"
s = M.read_text(encoding="utf-8")

anchor = """const DISPLAY_LIST_WITH_UNUSABLE_SCROLLING_STATE: &str =
    "WebContent published a display list with scrolling state the compositor cannot use";
"""
assert s.count(anchor) == 1
helpers = anchor + """
// 0.5.9 diag (gpu-diag.flag -> files/diag.log): display-list reception errors and the received-list count. The
// compositor process's stderr does not reach logcat on this port (lib.rs), so without these lines a rejected or
// dropped display list leaves no trace in the field. The counters live only for the diag lines; behaviour is
// unchanged.
static DISPLAY_LIST_DIAG_OK: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
static DISPLAY_LIST_DIAG_ERR: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

fn diag_display_list_error(kind: &str, detail: &str) {
    if !crate::diag_enabled() {
        return;
    }
    use std::sync::atomic::Ordering;
    let n = DISPLAY_LIST_DIAG_ERR.fetch_add(1, Ordering::Relaxed) + 1;
    crate::diag_log(&format!(
        "DISPLAYLIST-ERR: n={} ok={} kind={} detail={}",
        n,
        DISPLAY_LIST_DIAG_OK.load(Ordering::Relaxed),
        kind,
        detail
    ));
}

fn diag_display_list_received(bytes: usize, chunks: usize, sent: usize) {
    if !crate::diag_enabled() {
        return;
    }
    use std::sync::atomic::Ordering;
    let n = DISPLAY_LIST_DIAG_OK.fetch_add(1, Ordering::Relaxed) + 1;
    if n <= 3 || n % 60 == 0 {
        crate::diag_log(&format!(
            "DISPLAYLIST-RECV: n={} ok={} err={} bytes={} chunks={} sent={}",
            n,
            n,
            DISPLAY_LIST_DIAG_ERR.load(Ordering::Relaxed),
            bytes,
            chunks,
            sent
        ));
    }
}
"""
s = s.replace(anchor, helpers, 1)

# --- commit_staged_rasterization
old = """            Err(RasterizationFailure::Receive(error)) => {
                let _ = writeln!(
                    std::io::stderr(),
                    "Compositor: Rejecting display list to rasterize from WebContent: {error}",
                );
"""
new = """            Err(RasterizationFailure::Receive(error)) => {
                diag_display_list_error("raster-receive", error);
                let _ = writeln!(
                    std::io::stderr(),
                    "Compositor: Rejecting display list to rasterize from WebContent: {error}",
                );
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """            Err(RasterizationFailure::Misbehavior(reason)) => {
                raster.discard_staged_rasterization(client, token);
                return Err(Misbehavior(reason));
            }
            Err(RasterizationFailure::Skip(reason)) => return not_rasterized(reason),
"""
new = """            Err(RasterizationFailure::Misbehavior(reason)) => {
                diag_display_list_error("raster-misbehavior", reason);
                raster.discard_staged_rasterization(client, token);
                return Err(Misbehavior(reason));
            }
            Err(RasterizationFailure::Skip(reason)) => {
                diag_display_list_error("raster-skip", reason);
                return not_rasterized(reason);
            }
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """            replay_display_list(&tree, &storage, root_group_color, &frame, selection, start, painter);
        });
        Ok(success)
    }
}
"""
new = """            replay_display_list(&tree, &storage, root_group_color, &frame, selection, start, painter);
        });
        diag_display_list_received(storage.byte_size(), 0, 0);
        Ok(success)
    }
}
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

# --- commit_display_list_update
old = """        Err(DisplayListReceptionFailure::Buffer(error)) => {
            let _ = writeln!(
                std::io::stderr(),
                "Compositor: Rejecting display list from WebContent: {error}",
            );
"""
new = """        Err(DisplayListReceptionFailure::Buffer(error)) => {
            diag_display_list_error("buffer", error);
            let _ = writeln!(
                std::io::stderr(),
                "Compositor: Rejecting display list from WebContent: {error}",
            );
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = "        Err(DisplayListReceptionFailure::Chunks(error)) => return Err(Misbehavior(error)),\n"
new = """        Err(DisplayListReceptionFailure::Chunks(error)) => {
            diag_display_list_error("chunks", error);
            return Err(Misbehavior(error));
        }
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """        Err(DisplayListReceptionFailure::Storage(error)) => {
            let _ = writeln!(
"""
new = """        Err(DisplayListReceptionFailure::Storage(error)) => {
            diag_display_list_error("storage", error);
            let _ = writeln!(
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """        Err(ListConsistency::Epoch { list, tree }) => {
            let _ = writeln!(
"""
new = """        Err(ListConsistency::Epoch { list, tree }) => {
            diag_display_list_error("epoch", &format!("list={} tree={}", list, tree));
            let _ = writeln!(
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """        Err(ListConsistency::RecordedContexts) => {
            let _ = writeln!(
"""
new = """        Err(ListConsistency::RecordedContexts) => {
            diag_display_list_error("contexts", "recorded context incompatible with the visual context tree");
            let _ = writeln!(
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """    if !receiver.context_holds_fonts(context_id, &list.storage.summary().font_ids) {
        let _ = writeln!(
"""
new = """    if !receiver.context_holds_fonts(context_id, &list.storage.summary().font_ids) {
        diag_display_list_error("fonts", "display list draws fonts its context does not hold");
        let _ = writeln!(
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """    if !receiver.take_registered_image_frames(context_id, &resources.image_frame_ids) {
        let _ = writeln!(
"""
new = """    if !receiver.take_registered_image_frames(context_id, &resources.image_frame_ids) {
        diag_display_list_error("frames", "display list draws image frames that are not registered");
        let _ = writeln!(
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """    let Some(install) = resources.install else {
        let _ = writeln!(
"""
new = """    let Some(install) = resources.install else {
        diag_display_list_error("window", "window no recording could have placed");
        let _ = writeln!(
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """    if !receiver.install_display_list_update(context_id, install) {
        return Err(Misbehavior(DISPLAY_LIST_WITH_UNUSABLE_SCROLLING_STATE));
    }
"""
new = """    if !receiver.install_display_list_update(context_id, install) {
        diag_display_list_error("install", DISPLAY_LIST_WITH_UNUSABLE_SCROLLING_STATE);
        return Err(Misbehavior(DISPLAY_LIST_WITH_UNUSABLE_SCROLLING_STATE));
    }
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """            timing.started_at.elapsed().as_micros(),
        );
    }
    Ok(())
}

impl MessagesFromWebContent<'_> {
"""
new = """            timing.started_at.elapsed().as_micros(),
        );
    }
    diag_display_list_received(list.storage.byte_size(), list.chunk_count, list.sent_chunk_count);
    Ok(())
}

impl MessagesFromWebContent<'_> {
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

M.write_text(s, encoding="utf-8")
print("messages.rs diag patched")

# ---------------------------------------------------------------- (B) layers.rs
L = ROOT / "Services/Compositor/Rust/src/presenting/layers.rs"
s = L.read_text(encoding="utf-8")

old = """#[derive(Clone)]
struct CachedRasterSpaceGeometry {
    tree_copy_number: u64,
    tree_copy_without_animation_samples: u64,
    geometry: Rc<RasterSpaceGeometry<'static>>,
}
"""
new = """#[derive(Clone)]
struct CachedRasterSpaceGeometry {
    tree_copy_number: u64,
    tree_copy_without_animation_samples: u64,
    // 0.5.9 diag: the tree's structural epoch the cached geometry was built under. Reuse is decided by copy numbers
    // and scroll offsets, not by the epoch; this field only lets the diag lines say whether reuse crossed epochs.
    structural_epoch: u64,
    geometry: Rc<RasterSpaceGeometry<'static>>,
}

// 0.5.9 diag (gpu-diag.flag -> files/diag.log): world/geometry reuse counters. Counted only while diag is on.
fn diag_world_geometry_event(reason: &str, epoch_matches: bool, space: u32, anchor: u32, n_offsets: usize) {
    use std::sync::atomic::{AtomicU64, Ordering};
    static REUSE_COPY: AtomicU64 = AtomicU64::new(0);
    static REUSE_NOANIM: AtomicU64 = AtomicU64::new(0);
    static NEW_COUNT: AtomicU64 = AtomicU64::new(0);
    static EPOCH_MISMATCH: AtomicU64 = AtomicU64::new(0);
    match reason {
        "copy" => {
            REUSE_COPY.fetch_add(1, Ordering::Relaxed);
        }
        "noanim" => {
            REUSE_NOANIM.fetch_add(1, Ordering::Relaxed);
        }
        _ => {
            NEW_COUNT.fetch_add(1, Ordering::Relaxed);
        }
    }
    if !epoch_matches {
        EPOCH_MISMATCH.fetch_add(1, Ordering::Relaxed);
        crate::diag_log(&format!(
            "TILE-REUSE-EPOCH: space={} anchor={} reason={} epoch=mismatch offsets={}",
            space, anchor, reason, n_offsets
        ));
    }
    let reuse_copy = REUSE_COPY.load(Ordering::Relaxed);
    let reuse_noanim = REUSE_NOANIM.load(Ordering::Relaxed);
    let new_count = NEW_COUNT.load(Ordering::Relaxed);
    let total = reuse_copy + reuse_noanim + new_count;
    if total % 60 == 0 {
        crate::diag_log(&format!(
            "WORLD-REUSE: total={} reuse_copy={} reuse_noanim={} new={} epoch_mismatch={} last_reason={} last_epoch={}",
            total,
            reuse_copy,
            reuse_noanim,
            new_count,
            EPOCH_MISMATCH.load(Ordering::Relaxed),
            reason,
            if epoch_matches { "ok" } else { "mismatch" }
        ));
    }
}
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """                cached.geometry.world.read_tree(tree);
                if crate::diag_enabled() {
                    let mut _rz_y = 0.0f32; for _o in cached.geometry.raster_scroll_offsets().iter() { if _o.y.abs() > 0.5 { _rz_y = _o.y; break; } } crate::diag_log(&format!("DIAG TILE-REUSE space={} anchor={} nos={} nzy={}", raster_space_index.0, stack.spaces[raster_space_index.0].anchor.0, cached.geometry.raster_scroll_offsets().len(), _rz_y));
                }
                geometries.push(cached.geometry.clone());
                continue;
"""
new = """                cached.geometry.world.read_tree(tree);
                if crate::diag_enabled() {
                    let copy_same = cached.tree_copy_number == tree.copy.number();
                    let reuse_reason = if copy_same { "copy" } else { "noanim" };
                    let epoch_matches = cached.structural_epoch == tree.structural_epoch;
                    let mut _rz_y = 0.0f32; for _o in cached.geometry.raster_scroll_offsets().iter() { if _o.y.abs() > 0.5 { _rz_y = _o.y; break; } } crate::diag_log(&format!("DIAG TILE-REUSE space={} anchor={} nos={} nzy={} epoch={} reason={}", raster_space_index.0, stack.spaces[raster_space_index.0].anchor.0, cached.geometry.raster_scroll_offsets().len(), _rz_y, if epoch_matches { "ok" } else { "mismatch" }, reuse_reason));
                    diag_world_geometry_event(reuse_reason, epoch_matches, raster_space_index.0, stack.spaces[raster_space_index.0].anchor.0, cached.geometry.raster_scroll_offsets().len());
                }
                geometries.push(cached.geometry.clone());
                continue;
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """            if crate::diag_enabled() {
                let mut _nz_y = 0.0f32; for _o in raster_scroll_offsets.iter() { if _o.y.abs() > 0.5 { _nz_y = _o.y; break; } } crate::diag_log(&format!("DIAG TILE-NEW space={} anchor={} nos={} nzy={}", raster_space_index.0, stack.spaces[raster_space_index.0].anchor.0, raster_scroll_offsets.len(), _nz_y));
            }
"""
new = """            if crate::diag_enabled() {
                let mut _nz_y = 0.0f32; for _o in raster_scroll_offsets.iter() { if _o.y.abs() > 0.5 { _nz_y = _o.y; break; } } crate::diag_log(&format!("DIAG TILE-NEW space={} anchor={} nos={} nzy={} epoch=ok reason=new", raster_space_index.0, stack.spaces[raster_space_index.0].anchor.0, raster_scroll_offsets.len(), _nz_y));
                diag_world_geometry_event("new", true, raster_space_index.0, stack.spaces[raster_space_index.0].anchor.0, raster_scroll_offsets.len());
            }
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """            *cached_geometry = Some(CachedRasterSpaceGeometry {
                tree_copy_number: tree.copy.number(),
                tree_copy_without_animation_samples: tree.copy_without_animation_samples(),
                geometry: geometry.clone(),
            });
"""
new = """            *cached_geometry = Some(CachedRasterSpaceGeometry {
                tree_copy_number: tree.copy.number(),
                tree_copy_without_animation_samples: tree.copy_without_animation_samples(),
                structural_epoch: tree.structural_epoch,
                geometry: geometry.clone(),
            });
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

L.write_text(s, encoding="utf-8")
print("layers.rs diag patched")
