#!/usr/bin/env python3
"""0.5.9 steps 0+1+2 on top of a813f388c6d (feat/059-quadplan-drop):
  (0) diag-only override: files/hybrid-max-rejected.flag (integer; 0 = oldpath only, 24 = default, 64 = hybrid almost
      always). Read once, only when gpu-diag is on.
  (1) effect chain: BackgroundColorAnimation is a no-op in replay -> accept the run as a normal quad; split reasons
      effect-mask / effect-dead for Mask / Dead (still rejected).
      paint-scrollbar: still replayed (drawn via ReplayFrame scrollbars), but not counted against the hybrid threshold.
  (2) PaintVectorImage: moved out of command_is_hard_reject -> per-run reject ("paint-vector-image"), replayed in run
      order like DrawCompositedContext.
"""
from pathlib import Path

ROOT = Path("/root/lb-b2")

# ---------------------------------------------------------------- presenting/mod.rs (0 + scrollbar count)
P = ROOT / "Services/Compositor/Rust/src/presenting/mod.rs"
s = P.read_text(encoding="utf-8")

old = """/// B0/0.5.9 diag: the quad plan is dropped to the old path when it has too many rejected runs. The per-frame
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
new = """/// 0.5.9 diag-only A/B: `files/hybrid-max-rejected.flag` (or /sdcard/Download) overrides the hybrid rejected-run
/// threshold. Text: one integer. 0 = old path only, 24 = default, 64/999 = hybrid almost always. Read once; only when
/// gpu-diag is on (the flag is an experiment knob, not a product setting).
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

/// B0/0.5.9 diag: the quad plan is dropped to the old path when it has too many rejected runs. The per-frame
/// QUADPLAN-HYBRID/QUADPLAN-PLAN reasons are only logged for plans that are drawn, so without this a landscape frame
/// (or any page) where the hybrid is rejected wholesale has no explanation in diag.log. Logs the breakdown for the
/// first 3 drops and then every 30th drop.
/// 0.5.9: a `paint-scrollbar` run is still replayed (the quad draw passes frame scrollbars to the replayed run) but is
/// not counted against the threshold — it is a single cheap run, not a reason to drop the whole hybrid plan.
fn hybrid_plan_or_drop(plan: Option<Arc<libcompositing_rust::display_list::quad_plan::QuadPlan>>) -> Option<Arc<libcompositing_rust::display_list::quad_plan::QuadPlan>> {
    let plan = plan?;
    let max = hybrid_max_rejected_runs();
    let counted = plan.rejected.iter().filter(|rejected| rejected.reason != "paint-scrollbar").count();
    if counted <= max {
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
                "QUADPLAN-DROP: n={} rejected={} counted={} max={} accepted_quads={} reasons={:?}",
                dropped,
                plan.rejected.len(),
                counted,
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
P.write_text(s, encoding="utf-8")
print("presenting/mod.rs: override + scrollbar count patched")

# ---------------------------------------------------------------- quad_plan.rs (1 + 2)
Q = ROOT / "Libraries/LibCompositing/Rust/src/display_list/quad_plan.rs"
s = Q.read_text(encoding="utf-8")

old = """                crate::visual_context::EffectNodeData::Mask(_)
                | crate::visual_context::EffectNodeData::BackgroundColorAnimation
                | crate::visual_context::EffectNodeData::Dead => {
                    run_reason = "effect-mask-or-dead";
                    effect_ok = false;
                    break;
                }
"""
new = """                // 0.5.9: BackgroundColorAnimation is a no-op in replay (replay.rs: EffectNodeData::
                // BackgroundColorAnimation => {}); the colour is already resolved into the commands, so a run under it
                // is an ordinary quad. Mask needs a real mask pass and Dead must never be recorded under (replay:
                // unreachable!): both stay rejected, with separate reasons so diag tells them apart.
                crate::visual_context::EffectNodeData::BackgroundColorAnimation => {}
                crate::visual_context::EffectNodeData::Mask(_) => {
                    run_reason = "effect-mask";
                    effect_ok = false;
                    break;
                }
                crate::visual_context::EffectNodeData::Dead => {
                    run_reason = "effect-dead";
                    effect_ok = false;
                    break;
                }
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """/// DrawCompositedContext is NOT here: the run carrying it is a per-run reject (command_reject_reason, "draw-composited
/// -context") replayed in run order inside the store paint session. The replay resolves the nested context through
/// env.nested_contexts (the same resource the whole-frame fallback uses), and when the context raster is cached
/// (update_composited_raster_transform keeps the cached surface on a pure translation / phase change, see presenting
/// /mod.rs) the replay is a cheap cached-surface blit, not a re-raster. Dropping the whole frame to the old tiled
/// path for one ad-iframe context run is what made fast scroll ~14 fps (every frame carries the context run after
/// scroll); keeping the frame hybrid lets the rest of the page blit from the content cache. DrawIsolatedGroup stays
/// here: its replay is real group raster work (begin_isolated_group + content + mask), not a cached-surface blit,
/// and migrating it needs its own replay-cost check first.
fn command_is_hard_reject(command_type: DisplayListCommandType) -> bool {
    matches!(
        command_type,
        DisplayListCommandType::DrawCanvas
            | DisplayListCommandType::Canvas2DDrawCanvas
            | DisplayListCommandType::DrawVideoFrame
            | DisplayListCommandType::Canvas2DDrawVideoFrame
            | DisplayListCommandType::DrawIsolatedGroup
            | DisplayListCommandType::PaintVectorImage
            | DisplayListCommandType::BackdropFilterRegion
    )
}
"""
new = """/// DrawCompositedContext is NOT here: the run carrying it is a per-run reject (command_reject_reason, "draw-composited
/// -context") replayed in run order inside the store paint session. The replay resolves the nested context through
/// env.nested_contexts (the same resource the whole-frame fallback uses), and when the context raster is cached
/// (update_composited_raster_transform keeps the cached surface on a pure translation / phase change, see presenting
/// /mod.rs) the replay is a cheap cached-surface blit, not a re-raster. Dropping the whole frame to the old tiled
/// path for one ad-iframe context run is what made fast scroll ~14 fps (every frame carries the context run after
/// scroll); keeping the frame hybrid lets the rest of the page blit from the content cache. DrawIsolatedGroup stays
/// here: its replay is real group raster work (begin_isolated_group + content + mask), not a cached-surface blit,
/// and migrating it needs its own replay-cost check first.
/// 0.5.9: PaintVectorImage is NOT here either — it is a per-run reject ("paint-vector-image") replayed in run order
/// through the same replay driver as the other rejected runs (replay.rs builds the VectorImagePlacement and calls
/// painter.draw_vector_image_from_raster with the vector records replayed inside the painter's own raster). A single
/// vector image run (e.g. an SVG logo in the landscape layout of wiki) used to reject the whole plan and send the
/// frame to the old tiled path.
fn command_is_hard_reject(command_type: DisplayListCommandType) -> bool {
    matches!(
        command_type,
        DisplayListCommandType::DrawCanvas
            | DisplayListCommandType::Canvas2DDrawCanvas
            | DisplayListCommandType::DrawVideoFrame
            | DisplayListCommandType::Canvas2DDrawVideoFrame
            | DisplayListCommandType::DrawIsolatedGroup
            | DisplayListCommandType::BackdropFilterRegion
    )
}
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)
Q.write_text(s, encoding="utf-8")
print("quad_plan.rs: bg-anim accept + effect split + PaintVectorImage per-run patched")

# ---------------------------------------------------------------- test build versionName
G = ROOT / "UI/Android/build.gradle.kts"
g = G.read_text(encoding="utf-8")
old = '        versionCode = 55\n        versionName = "0.5.8"\n'
new = '        versionCode = 55\n        versionName = "0.5.9-candidate1"\n'
assert g.count(old) == 1, g.count(old)
G.write_text(g.replace(old, new, 1), encoding="utf-8")
print("versionName 0.5.9-candidate1 (vc55)")
