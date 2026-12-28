#!/usr/bin/env python3
"""0.5.8-final + diag (a813f388c6d) + threshold override ONLY (no gate changes)."""
from pathlib import Path

ROOT = Path("/root/lb-b2")
P = ROOT / "Services/Compositor/Rust/src/presenting/mod.rs"
s = P.read_text(encoding="utf-8")

old = """fn hybrid_plan_or_drop(plan: Option<Arc<libcompositing_rust::display_list::quad_plan::QuadPlan>>) -> Option<Arc<libcompositing_rust::display_list::quad_plan::QuadPlan>> {
    let plan = plan?;
    if plan.rejected.len() <= HYBRID_MAX_REJECTED_RUNS {
        return Some(plan);
    }
"""
new = """/// A/B (0.5.9): `files/hybrid-max-rejected.flag` (или /sdcard/Download) — целое; читается один раз, только при
/// gpu-diag.flag. 0 = oldpath only, 24 = default, 64 = hybrid почти всегда. Код 0.5.8 + override (без гейтов).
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
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """                dropped,
                plan.rejected.len(),
                HYBRID_MAX_REJECTED_RUNS,
                plan.quads.len(),
                by_reason
"""
new = """                dropped,
                plan.rejected.len(),
                max,
                plan.quads.len(),
                by_reason
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)
P.write_text(s, encoding="utf-8")

G = ROOT / "UI/Android/build.gradle.kts"
g = G.read_text(encoding="utf-8")
old = '        versionCode = 55\n        versionName = "0.5.8"\n'
new = '        versionCode = 55\n        versionName = "0.5.8-ab"\n'
assert g.count(old) == 1
G.write_text(g.replace(old, new, 1), encoding="utf-8")
print("override-only patch (on a813 base) applied; versionName 0.5.8-ab")
