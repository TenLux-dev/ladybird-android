#!/usr/bin/env python3
"""E2 fix2: publish the viewport scroll offset on EVERY prepared frame (prepare_frame), not only on replay calls —
the candidate's page paint goes through the quad-plan path (draw_quad_plan), which does not call replay_with_scroll_offsets
every frame; hence only 3 publishes were seen for ~200 frames and delta was 0 (or a >420px jump) -> no shift."""
from pathlib import Path
P = Path("/root/lb-scrollshift/Services/Compositor/Rust/src/presenting/mod.rs")
s = P.read_text(encoding="utf-8")

start = s.index("fn publish_scroll_shift_actual_offset(frame_inputs: &FrameInputs")
end = s.index("/// The viewport scroll offset of the frame being painted", start)
new_fn = '''fn publish_scroll_shift_actual_offset(frame_inputs: &FrameInputs) {
    let tree = &frame_inputs.visual_context_tree;
    let viewport_record = tree.compositor_scroll_table().nodes.iter().find(|record| record.is_viewport);
    let viewport_index = viewport_record.map(|record| record.scroll_node_index);
    // The offsets a replay uses are the raster space's (placement::raster_scroll_offsets zeroes the anchor of the
    // space, which for the viewport-anchored page space is the viewport scroller), so the scroll-shift presenter
    // takes the real scroll position from the frame's presented snapshot instead.
    let presented_offsets = frame_inputs.presented_scroll_state_snapshot.device_offsets();
    let presented_y = viewport_index.and_then(|index| presented_offsets.get(index.0 as usize)).map(|offset| offset.y);
    let offset_um = presented_y
        // The snapshot holds the content's translation, which is the negative of where a scroller is scrolled to.
        .map(|y| (-(y as f64) * 1000.0).round() as i64)
        .unwrap_or(SCROLL_SHIFT_NO_OFFSET);
    static PUBLISHED: AtomicU64 = AtomicU64::new(0);
    let published = PUBLISHED.fetch_add(1, Ordering::Relaxed) + 1;
    if published <= 10 || published % 30 == 0 {
        let mut nonzero: Vec<(usize, f32)> = Vec::new();
        for (index, offset) in presented_offsets.iter().enumerate() {
            if offset.y.abs() > 0.5 || offset.x.abs() > 0.5 {
                nonzero.push((index, offset.y));
                if nonzero.len() >= 4 {
                    break;
                }
            }
        }
        crate::diag_log(&format!(
            "SCROLL-SHIFT-RUST n={} viewport_idx={:?} y_snap={:?} off_um={} nodes={} snap_len={} nz={:?}",
            published,
            viewport_index.map(|index| index.0),
            presented_y,
            offset_um,
            tree.compositor_scroll_table().nodes.len(),
            presented_offsets.len(),
            nonzero
        ));
    }
    // (the sticky/offset stores follow)
    let sticky = tree.spatial_nodes.iter().any(|node| matches!(node.data, SpatialData::Sticky(_)));
    SCROLL_SHIFT_ACTUAL_STICKY.store(sticky, Ordering::Relaxed);
    SCROLL_SHIFT_ACTUAL_OFFSET_UM.store(offset_um, Ordering::Relaxed);
}

'''
s = s[:start] + new_fn + s[end:]

old = "    publish_scroll_shift_actual_offset(frame_inputs, scroll_offsets);\n"
assert s.count(old) == 1, s.count(old)
s = s.replace(old, "    publish_scroll_shift_actual_offset(frame_inputs);\n", 1)

old = """        let frame = FrameToPaint {
            display_list: &display_list,
            frame_inputs: &frame_inputs,
            updates_layer_overlay: self.presents_to_client,
        };
        let frame_was_presented_within_same_viewport_rect = self.presented_frame == Some(pending_frame.viewport_rect);
"""
new = """        let frame = FrameToPaint {
            display_list: &display_list,
            frame_inputs: &frame_inputs,
            updates_layer_overlay: self.presents_to_client,
        };
        // E2 scroll-shift: publish the viewport scroll offset of the frame being prepared — every frame, whether it is
        // painted straight, by a quad plan or by replay (the replay call sites publish too; same snapshot, same value).
        publish_scroll_shift_actual_offset(&frame_inputs);
        let frame_was_presented_within_same_viewport_rect = self.presented_frame == Some(pending_frame.viewport_rect);
"""
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

P.write_text(s, encoding="utf-8")
print("fix2 patched")
