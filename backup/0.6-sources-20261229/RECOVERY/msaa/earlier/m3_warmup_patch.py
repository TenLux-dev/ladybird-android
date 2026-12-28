#!/usr/bin/env python3
"""M3 warmup (0.5.9 task-244): `oldpath-after-resize.flag` — force oldpath (skip quad plan) for the first N prepared
frames after a resize/reallocation (presenting/mod.rs). Flag content = N; empty/unparsable -> 5; "0"/absent -> OFF."""
from pathlib import Path

S = Path("/root/lb-sb/Services/Compositor/Rust/src/presenting/mod.rs")
s = S.read_text()


def rep(old, new, count=1):
    global s
    c = s.count(old)
    assert c == count, (c, old[:90])
    s = s.replace(old, new, count)


# 1) struct field
rep("    dirty_quad_reason: &'static str,\n",
    "    dirty_quad_reason: &'static str,\n"
    "    /// M3 warmup (`oldpath-after-resize.flag`, default OFF): how many of the next prepared frames still skip the\n"
    "    /// quad plan after a resize/reallocation (forced oldpath). 0 = disabled. See `oldpath_after_resize_frames()`.\n"
    "    oldpath_after_resize_left: u32,\n")

# 2) constructor init
rep('            dirty_quad_reason: "off",\n',
    '            dirty_quad_reason: "off",\n'
    '            oldpath_after_resize_left: 0,\n')

# 3) flag helper before the dirty-quad static counters
rep("static DIRTY_QUAD_COUNT: AtomicU8 = AtomicU8::new(0);\n",
    """/// M3 (0.5.9 warmup, A/B flag `oldpath-after-resize.flag`, default OFF): force oldpath (skip the quad plan) for the
/// first N prepared frames after a resize/reallocation, while the post-rotation layout/tile/plan warmup settles.
/// The flag file content is N (e.g. "5"); empty/unparsable -> 5; "0" or no file -> off. Read once per process.
fn oldpath_after_resize_frames() -> u32 {
    static FRAMES: std::sync::OnceLock<u32> = std::sync::OnceLock::new();
    *FRAMES.get_or_init(|| {
        for path in [
            "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/oldpath-after-resize.flag",
            "/sdcard/Download/oldpath-after-resize.flag",
            "/sdcard/oldpath-after-resize.flag",
        ] {
            if let Ok(text) = std::fs::read_to_string(path) {
                return text.trim().parse::<u32>().unwrap_or(5);
            }
        }
        0
    })
}

static DIRTY_QUAD_COUNT: AtomicU8 = AtomicU8::new(0);
""")

# 4) on reallocation (resize) arm the warmup counter
rep("""        if outcome != StoreResizeOutcome::Unchanged {
            self.painted_frame = None;
            if self.is_waiting_for_stack_preparation() {
                self.pending_present_frame_scheduled = false;
            }
            self.store_damage.forget_every_store();
        }
""",
    """        if outcome != StoreResizeOutcome::Unchanged {
            self.painted_frame = None;
            if self.is_waiting_for_stack_preparation() {
                self.pending_present_frame_scheduled = false;
            }
            self.store_damage.forget_every_store();
            // M3 warmup: the stores were resized (rotation / window resize) -> force oldpath for the first N prepared
            // frames (`oldpath-after-resize.flag`, default OFF). The quad plan is not built while this is counting down.
            let warmup_frames = oldpath_after_resize_frames();
            if warmup_frames > 0 {
                self.oldpath_after_resize_left = warmup_frames;
                if crate::diag_enabled() {
                    crate::diag_log(&format!("WARMUP-M3: resize -> oldpath на {} кадров (oldpath-after-resize.flag)", warmup_frames));
                }
            }
        }
""")

# 5) prepare_frame: decrement & force oldpath on both quad_plan assignments
rep("""        // числе отдаём кадр старому пути (tiled replay), который на таких страницах быстрее.
        self.quad_plan_for_frame = if libcompositing_rust::renderer_v2_enabled() {
""",
    """        // числе отдаём кадр старому пути (tiled replay), который на таких страницах быстрее.
        // M3 warmup: for the first N prepared frames after a resize/reallocation, skip the quad plan (forced oldpath).
        let force_oldpath_after_resize = self.oldpath_after_resize_left > 0;
        if force_oldpath_after_resize {
            self.oldpath_after_resize_left -= 1;
            if crate::diag_enabled() {
                crate::diag_log(&format!("WARMUP-M3: frame forced oldpath (left={})", self.oldpath_after_resize_left));
            }
        }
        self.quad_plan_for_frame = if libcompositing_rust::renderer_v2_enabled() && !force_oldpath_after_resize {
""")

rep("            self.quad_plan_for_frame = if libcompositing_rust::renderer_v2_enabled() {\n",
    "            self.quad_plan_for_frame = if libcompositing_rust::renderer_v2_enabled() && !force_oldpath_after_resize {\n")

assert s.count("force_oldpath_after_resize") == 4, s.count("force_oldpath_after_resize")
S.write_text(s)
print("M3 patch applied; force_oldpath mentions:", s.count("force_oldpath_after_resize"))
