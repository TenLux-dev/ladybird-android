#!/usr/bin/env python3
"""Scroll-shift MVP (feat/vc53-scroll-shift): publish the actual viewport scroll offset + sticky presence from the
compositor Rust presenting path for the Android presenter (gap a + conservative part of gap c)."""
from pathlib import Path

P = Path("/root/lb-scrollshift/Services/Compositor/Rust/src/presenting/mod.rs")
s = P.read_text(encoding="utf-8")

# 1) imports
old = "use std::io::Write;\nuse std::rc::Rc;\nuse std::sync::Arc;\n"
new = "use std::io::Write;\nuse std::rc::Rc;\nuse std::sync::Arc;\nuse std::sync::atomic::{AtomicBool, AtomicI64, Ordering};\n"
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

old = "use libcompositing_rust::scrolling::DisplayList;\n"
new = "use libcompositing_rust::scrolling::DisplayList;\nuse libcompositing_rust::visual_context::SpatialData;\n"
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

# 2) publish helper + exported readers before replay_into
anchor = "pub(crate) fn replay_into(\n"
assert s.count(anchor) == 1
helper = '''// The Android scroll-shift presenter (Services/Compositor/AndroidHardwareBufferSurface.cpp) shifts the previous
// frame by the scroll the engine actually applied and repaints only the band below it. The offsets the UI
// accumulates from its own input deltas are a guess: the engine may clamp them at the ends of the page or
// take them for overscroll. The frame's presented scroll snapshot holds the real thing, so the viewport
// scroller's device offset is published here for the presenter to read.
static SCROLL_SHIFT_ACTUAL_OFFSET_UM: AtomicI64 = AtomicI64::new(SCROLL_SHIFT_NO_OFFSET);
static SCROLL_SHIFT_ACTUAL_STICKY: AtomicBool = AtomicBool::new(false);

/// No viewport scroll offset was published (a frame without a document scroller, or no frame painted yet).
const SCROLL_SHIFT_NO_OFFSET: i64 = i64::MIN;

/// Publishes what the scroll-shift presenter needs of a frame it is about to paint: the viewport's scroll
/// offset in device pixels (positive when the page is scrolled down, the sign the UI's scroll position uses),
/// and whether the frame has sticky content that a shifted history would place wrongly.
fn publish_scroll_shift_actual_offset(frame_inputs: &FrameInputs, scroll_offsets: &[FloatPoint]) {
    let tree = &frame_inputs.visual_context_tree;
    let offset_um = tree
        .compositor_scroll_table()
        .nodes
        .iter()
        .find(|record| record.is_viewport)
        .and_then(|record| scroll_offsets.get(record.scroll_node_index.0 as usize))
        // The snapshot holds the content's translation, which is the negative of where a scroller is scrolled to.
        .map(|offset| (-(offset.y as f64) * 1000.0).round() as i64)
        .unwrap_or(SCROLL_SHIFT_NO_OFFSET);
    // Sticky boxes are derived from the scroll offsets; the shifted history would move them with the content.
    // Any sticky node in the tree is enough to fall back to a full frame (the conservative choice for the MVP).
    let sticky = tree.spatial_nodes.iter().any(|node| matches!(node.data, SpatialData::Sticky(_)));
    SCROLL_SHIFT_ACTUAL_STICKY.store(sticky, Ordering::Relaxed);
    SCROLL_SHIFT_ACTUAL_OFFSET_UM.store(offset_um, Ordering::Relaxed);
}

/// The viewport scroll offset of the frame being painted, in device pixels (positive = scrolled down), or
/// `i64::MIN` when the frame has no viewport scroller. Read by the Android presenter's `begin_frame`, which runs
/// synchronously inside the paint this was published from.
#[unsafe(no_mangle)]
pub extern "C" fn compositor_scroll_shift_actual_offset_um() -> i64 {
    SCROLL_SHIFT_ACTUAL_OFFSET_UM.load(Ordering::Relaxed)
}

/// Whether the frame being painted has sticky content: the presenter only shifts frames without it.
#[unsafe(no_mangle)]
pub extern "C" fn compositor_scroll_shift_actual_sticky() -> u8 {
    u8::from(SCROLL_SHIFT_ACTUAL_STICKY.load(Ordering::Relaxed))
}

'''
s = s.replace(anchor, helper + anchor, 1)

# 3) publish at the start of replay_with_scroll_offsets (covers both replay_into and the layer replays)
old = """    let frame_inputs = frame.frame_inputs;
    let display_list = frame.display_list;
    assert_eq!(
        display_list.compatible_visual_context_tree_structural_epoch(),
        frame_inputs.visual_context_tree.structural_epoch
    );
    env.raster.paint(
        env.context_id,
        target,
        PaintingResources::Page,
        selection.allows_lcd_text,
        selection.gain_map_headroom,
        |painter| {
            let replay_frame = ReplayFrame {
                scroll_offsets,
"""
new = """    let frame_inputs = frame.frame_inputs;
    let display_list = frame.display_list;
    assert_eq!(
        display_list.compatible_visual_context_tree_structural_epoch(),
        frame_inputs.visual_context_tree.structural_epoch
    );
    publish_scroll_shift_actual_offset(frame_inputs, scroll_offsets);
    env.raster.paint(
        env.context_id,
        target,
        PaintingResources::Page,
        selection.allows_lcd_text,
        selection.gain_map_headroom,
        |painter| {
            let replay_frame = ReplayFrame {
                scroll_offsets,
"""
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

P.write_text(s, encoding="utf-8")
print("patched", P)
