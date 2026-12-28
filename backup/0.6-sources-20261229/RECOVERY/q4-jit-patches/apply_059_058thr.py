#!/usr/bin/env python3
"""0.5.8-final + diag + threshold override ONLY (no gate changes): for the 0.5.8-vs-threshold-0 A/B.
Branch feat/059-hybrid-ab from a813f388c6d (= 0.5.8 final code + diag lines).
Adds hybrid-max-rejected.flag override (0 = oldpath only / 24 = default / 64 = hybrid almost always) and the
QUADPLAN-DROP diag line; the gate logic stays exactly 0.5.8's (rejected count includes paint-scrollbar, no
BackgroundColorAnimation accept, PaintVectorImage still hard-reject).
"""
from pathlib import Path

ROOT = Path("/root/lb-b2")
P = ROOT / "Services/Compositor/Rust/src/presenting/mod.rs"
s = P.read_text(encoding="utf-8")

old = """/// Максимум rejected-ранов в кадре, при котором ещё используем hybrid (иначе old path).
const HYBRID_MAX_REJECTED_RUNS: usize = 24;
"""
new = """/// Максимум rejected-ранов в кадре, при котором ещё используем hybrid (иначе old path).
const HYBRID_MAX_REJECTED_RUNS: usize = 24;

/// A/B (0.5.9): `files/hybrid-max-rejected.flag` (или /sdcard/Download) — целое; читается один раз, только при
/// gpu-diag.flag. 0 = oldpath only, 24 = default, 64 = hybrid почти всегда. Это код 0.5.8 + override (без гейтов).
fn hybrid_max_rejected_runs() -> usize {
    static OVERRIDE: std::sync::OnceLock<Option<usize>> = std::sync::OnceLock::new();
    let override_value = *OVERRIDE.get_or_init(|| {
        if !crate::diag_enabled() {
            return None;
        }
        for path in [
            "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/hybrid-max-rejected.flag",
            "/sdcard/Download/hybrid-max-rejected.flag",
        ] {
            if let Ok(text) = std::fs::read_to_string(path) {
                if let Ok(value) = text.trim().parse::<usize>() {
                    return Some(value);
                }
            }
        }
        None
    });
    match override_value {
        Some(value) => value,
        None => HYBRID_MAX_REJECTED_RUNS,
    }
}

fn hybrid_plan_or_drop(plan: Option<Arc<libcompositing_rust::display_list::quad_plan::QuadPlan>>) -> Option<Arc<libcompositing_rust::display_list::quad_plan::QuadPlan>> {
    let plan = plan?;
    let max = hybrid_max_rejected_runs();
    if plan.rejected.len() <= max {
        return Some(plan);
    }
    if crate::diag_enabled() {
        static DROPPED: AtomicU64 = AtomicU64::new(0);
        let dropped = DROPPED.fetch_add(1, Ordering::Relaxed) + 1;
        if dropped <= 3 || dropped % 30 == 0 {
            let mut by_reason: std::collections::BTreeMap<&'static str, u64> = std::collections::BTreeMap::new();
            for rejected in &plan.rejected {
                *by_reason.entry(rejected.reason).or_insert(0) += 1;
            }
            crate::diag_log(&format!(
                "QUADPLAN-DROP: n={} rejected={} max={} accepted_quads={} reasons={:?}",
                dropped,
                plan.rejected.len(),
                max,
                plan.quads.len(),
                by_reason
            ));
        }
    }
    None
}
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old1 = """        self.quad_plan_for_frame = if libcompositing_rust::renderer_v2_enabled() {
            libcompositing_rust::display_list::quad_plan::quad_plan_for(
                frame_inputs.visual_context_tree.as_ref(),
                display_list.storage(),
            )
            .filter(|plan| plan.rejected.len() <= HYBRID_MAX_REJECTED_RUNS)
        } else {
            None
        };
        let plan_is_pending = matches!(frame_inputs.layer_plan, LayerPlanForFrame::Pending);
"""
new1 = """        self.quad_plan_for_frame = if libcompositing_rust::renderer_v2_enabled() {
            hybrid_plan_or_drop(libcompositing_rust::display_list::quad_plan::quad_plan_for(
                frame_inputs.visual_context_tree.as_ref(),
                display_list.storage(),
            ))
        } else {
            None
        };
        let plan_is_pending = matches!(frame_inputs.layer_plan, LayerPlanForFrame::Pending);
"""
assert s.count(old1) == 1
s = s.replace(old1, new1, 1)

old2 = """            self.quad_plan_for_frame = if libcompositing_rust::renderer_v2_enabled() {
                libcompositing_rust::display_list::quad_plan::quad_plan_for(
                    frame_inputs.visual_context_tree.as_ref(),
                    display_list.storage(),
                )
                .filter(|plan| plan.rejected.len() <= HYBRID_MAX_REJECTED_RUNS)
            } else {
                None
            };
"""
new2 = """            self.quad_plan_for_frame = if libcompositing_rust::renderer_v2_enabled() {
                hybrid_plan_or_drop(libcompositing_rust::display_list::quad_plan::quad_plan_for(
                    frame_inputs.visual_context_tree.as_ref(),
                    display_list.storage(),
                ))
            } else {
                None
            };
"""
assert s.count(old2) == 1
s = s.replace(old2, new2, 1)
P.write_text(s, encoding="utf-8")

G = ROOT / "UI/Android/build.gradle.kts"
g = G.read_text(encoding="utf-8")
old = '        versionCode = 55\n        versionName = "0.5.8"\n'
new = '        versionCode = 55\n        versionName = "0.5.8-ab"\n'
assert g.count(old) == 1
G.write_text(g.replace(old, new, 1), encoding="utf-8")
print("override-only patch applied; versionName 0.5.8-ab")
