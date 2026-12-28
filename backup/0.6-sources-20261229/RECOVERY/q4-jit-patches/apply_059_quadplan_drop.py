#!/usr/bin/env python3
"""0.5.9-preparation patch: QUADPLAN-DROP diagnostic for landscape hybrid.

When the quad plan is rejected wholesale because `plan.rejected.len() > HYBRID_MAX_REJECTED_RUNS`, the frame falls
back to the old path and today nothing says why (the per-frame QUADPLAN-HYBRID / reasons lines only print for plans
that are actually drawn). Add a diag-only (gpu-diag.flag) line at both filter sites:

    QUADPLAN-DROP: n=<dropped count> rejected=<count> max=24 accepted_quads=<quads> reasons={"fill-rounded-ring": 9, ...}

Logged for the first 3 drops and then every 30th (to keep diag.log bounded). No behaviour change: plans with
rejected.len() <= HYBRID_MAX_REJECTED_RUNS are returned exactly as before, others still become None.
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

/// B0/0.5.9 diag: the quad plan is dropped to the old path when it has too many rejected runs. The per-frame
/// QUADPLAN-HYBRID/QUADPLAN-PLAN reasons are only logged for plans that are drawn, so without this a landscape frame
/// (or any page) where the hybrid is rejected wholesale has no explanation in diag.log. Logs the breakdown for the
/// first 3 drops and then every 30th drop; behaviour is unchanged (the same plans are kept/dropped as before).
fn hybrid_plan_or_drop(plan: Option<Arc<libcompositing_rust::display_list::quad_plan::QuadPlan>>) -> Option<Arc<libcompositing_rust::display_list::quad_plan::QuadPlan>> {
    let plan = plan?;
    if plan.rejected.len() <= HYBRID_MAX_REJECTED_RUNS {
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
                HYBRID_MAX_REJECTED_RUNS,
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
print("QUADPLAN-DROP patch applied (presenting/mod.rs)")
