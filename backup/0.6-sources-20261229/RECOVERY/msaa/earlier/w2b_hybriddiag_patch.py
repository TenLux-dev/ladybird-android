#!/usr/bin/env python3
"""Test build (from 49005c8fa69):
 (a) W2b: Kotlin fling decay uses a wall-time constant 120 instead of the possibly-stale displayRefreshRate.
 (b) Hybrid diag: log why draw_quad_plan exits early (QUADPLAN-EXIT: reason, raster scale/translation).
 (c) 6A 0-code check channel: log update_composited_raster_transform calls (RT-DIAG: scale/translation/painted_frame).
"""
from pathlib import Path

ROOT = Path("/root/lb-sb")


def patch(rel, pairs):
    p = ROOT / rel
    s = p.read_text()
    for old, new in pairs:
        assert s.count(old) == 1, f"{rel}: {s.count(old)} for {old[:70]!r}"
        s = s.replace(old, new, 1)
    p.write_text(s)
    print("patched", rel)


# (a) W2b
patch("UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt", [(
    "                // Затухание инерции: 0.975 за кадр реальной частоты дисплея (120 Гц на Moto G60s\n"
    "                // в 120 Гц режиме; fallback 60 Гц, пока значение не прочитано из DisplayManager).\n"
    "                val decay = Math.pow(0.975, dtSeconds * displayRefreshRate.toDouble()).toFloat()\n",
    "                // Затухание инерции: 0.975 за кадр 120 Гц — wall-time константа, не зависящая от\n"
    "                // displayRefreshRate (он на Tecno скачет 60↔120: при 60/120-расхождении флинг был\n"
    "                // короче/длиннее). На 120 Гц — как раньше (0.975/кадр); на 60 Гц — 0.975²/кадр.\n"
    "                val decay = Math.pow(0.975, dtSeconds * 120.0).toFloat()\n",
)])

# (b) hybrid exit diag in presenting/layers.rs
p = ROOT / "Services/Compositor/Rust/src/presenting/layers.rs"
s = p.read_text()
anchor = "    fn raster_tiles_of_layers(\n"
assert s.count(anchor) == 1
helper = '''fn diag_quad_plan_exit(reason: &str, scale: FloatSize, translation: FloatPoint) {
    if !crate::diag_enabled() {
        return;
    }
    use std::sync::atomic::{AtomicU64, Ordering};
    static N: AtomicU64 = AtomicU64::new(0);
    let n = N.fetch_add(1, Ordering::Relaxed);
    if n < 120 || n % 30 == 0 {
        crate::diag_log(&format!(
            "QUADPLAN-EXIT: n={} reason={} scale={:?} tr={:?}",
            n, reason, scale, translation
        ));
    }
}

'''
s = s.replace(anchor, helper + anchor, 1)

pairs = [
    ("""        if !libcompositing_rust::renderer_v2_enabled() {
            return None;
        }
        let Some(plan) = self.quad_plan_for_frame.take() else {
            return None;
        };
""",
     """        if !libcompositing_rust::renderer_v2_enabled() {
            diag_quad_plan_exit("renderer-off", self.raster_scale, self.raster_translation);
            return None;
        }
        let Some(plan) = self.quad_plan_for_frame.take() else {
            diag_quad_plan_exit("no-plan", self.raster_scale, self.raster_translation);
            return None;
        };
"""),
    ("""        if plan.quads.is_empty() {
            if crate::diag_enabled() {
""",
     """        if plan.quads.is_empty() {
            diag_quad_plan_exit("empty-plan", self.raster_scale, self.raster_translation);
            if crate::diag_enabled() {
"""),
    ("""        if frame.frame_inputs.visual_context_tree.as_ref().sorts_planes_by_depth() {
            if crate::diag_enabled() && !plan.rejected.is_empty() {
""",
     """        if frame.frame_inputs.visual_context_tree.as_ref().sorts_planes_by_depth() {
            diag_quad_plan_exit("sort-by-depth", self.raster_scale, self.raster_translation);
            if crate::diag_enabled() && !plan.rejected.is_empty() {
"""),
    ("""        if layer_update.shown_by_window_server() {
            return None;
        }
        if frame.frame_inputs.overlays.compositor_layers.as_ref().is_some() {
            return None;
        }
""",
     """        if layer_update.shown_by_window_server() {
            diag_quad_plan_exit("window-server", self.raster_scale, self.raster_translation);
            return None;
        }
        if frame.frame_inputs.overlays.compositor_layers.as_ref().is_some() {
            diag_quad_plan_exit("overlays", self.raster_scale, self.raster_translation);
            return None;
        }
"""),
    ("""        if self.raster_scale != (FloatSize { width: 1.0, height: 1.0 })
            || self.raster_translation != (FloatPoint { x: 0.0, y: 0.0 })
        {
            return None;
        }
""",
     """        if self.raster_scale != (FloatSize { width: 1.0, height: 1.0 })
            || self.raster_translation != (FloatPoint { x: 0.0, y: 0.0 })
        {
            diag_quad_plan_exit("raster-transform", self.raster_scale, self.raster_translation);
            return None;
        }
"""),
]
for old, new in pairs:
    assert s.count(old) == 1, (s.count(old), old[:80])
    s = s.replace(old, new, 1)
p.write_text(s)
print("patched layers.rs")

# (c) RT-DIAG in update_composited_raster_transform
p = ROOT / "Services/Compositor/Rust/src/presenting/mod.rs"
s = p.read_text()
old = """        if self.raster_scale == scale && self.raster_region == region {
            // The raster surface covers the viewport (region None) or the region at raster_scale; a change of only
"""
new = """        if crate::diag_enabled() {
            use std::sync::atomic::{AtomicU64, Ordering};
            static RT: AtomicU64 = AtomicU64::new(0);
            let n = RT.fetch_add(1, Ordering::Relaxed);
            if n < 20 || n % 30 == 0 {
                crate::diag_log(&format!(
                    "RT-DIAG: n={} scale={:?} tr={:?} region={:?} painted={} old_scale={:?} old_tr={:?}",
                    n,
                    scale,
                    translation,
                    region,
                    self.painted_frame.is_some(),
                    self.raster_scale,
                    self.raster_translation
                ));
            }
        }
        if self.raster_scale == scale && self.raster_region == region {
            // The raster surface covers the viewport (region None) or the region at raster_scale; a change of only
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)
p.write_text(s)
print("patched presenting/mod.rs (RT-DIAG)")
print("ALL APPLIED")
