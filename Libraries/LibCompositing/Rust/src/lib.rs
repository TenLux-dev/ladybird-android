/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#[cfg(feature = "allocator")]
extern crate ladybird_allocator;

#[path = "../../../RustDemangle.rs"]
mod rust_demangle;

#[path = "../../../RustPanic.rs"]
mod rust_panic;

pub mod animation_timing;
pub mod css_pixels;
/// Directories searched for the renderer v2 flags, in the same places the opt-in `renderer-v2.flag` was.
const RENDERER_V2_FLAG_DIRS: [&str; 3] = [
    "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files",
    "/sdcard/Download",
    "/sdcard",
];

/// The explicit opt-out from the renderer v2 fast path. `renderer-v2-off.flag` in any of the flag
/// directories turns the fast path off. The legacy `renderer-v2.flag` is still accepted and means on,
/// unless its content is an explicit off value (`0`, `off` or `false`).
fn renderer_v2_is_explicitly_off(dir: &str) -> bool {
    if std::fs::exists(format!("{dir}/renderer-v2-off.flag")).unwrap_or(false) {
        return true;
    }
    match std::fs::read_to_string(format!("{dir}/renderer-v2.flag")) {
        Ok(contents) => {
            let value = contents.trim();
            value == "0" || value.eq_ignore_ascii_case("off") || value.eq_ignore_ascii_case("false")
        }
        Err(_) => false,
    }
}

/// The MVP-1 content-cache + quad-blit fast path of renderer v2. On by default, so a clean install
/// (and the state after `pm clear`, with no flag files at all) gets it without anyone creating a
/// flag. An explicit `renderer-v2-off.flag` (or a legacy `renderer-v2.flag` holding `0`/`off`/
/// `false`) disables it; the old opt-in `renderer-v2.flag` still works and means on. Every part of
/// the path is gated on this and falls through to the old replay when off (and when the run is not
/// exactly one rect fill).
/// rv2off G57-gate (0.5.8 replay on 0.6 rebuild): UI/compositor writes the Vulkan renderer name into
/// `gpu-renderer.txt`; on Mali-G57 (Tecno) the renderer v2 fast path stays OFF (frozen/black landscape on G57),
/// on Moto Mali-G76 / Adreno / unknown it stays ON. Overrides: `renderer-v2-off.flag` → OFF (priority over gate),
/// `renderer-v2-on.flag` (or legacy `renderer-v2.flag` without an explicit off value) → ON even on G57.
fn gpu_renderer_name() -> String {
    for dir in RENDERER_V2_FLAG_DIRS {
        if let Ok(name) = std::fs::read_to_string(format!("{dir}/gpu-renderer.txt")) {
            let name = name.trim().to_string();
            if !name.is_empty() {
                return name;
            }
        }
    }
    String::new()
}

pub fn renderer_v2_enabled() -> bool {
    static ENABLED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
    static CHECKED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
    if !CHECKED.swap(true, std::sync::atomic::Ordering::Acquire) {
        let explicitly_off = RENDERER_V2_FLAG_DIRS
            .iter()
            .any(|dir| renderer_v2_is_explicitly_off(dir));
        let forced_on = RENDERER_V2_FLAG_DIRS
            .iter()
            .any(|dir| std::fs::exists(format!("{dir}/renderer-v2-on.flag")).unwrap_or(false))
            || (RENDERER_V2_FLAG_DIRS
                .iter()
                .any(|dir| std::fs::exists(format!("{dir}/renderer-v2.flag")).unwrap_or(false))
                && !explicitly_off);
        let gpu = gpu_renderer_name();
        // Strict whitelist (rebuild 0.6): renderer v2 is enabled by default only on
        // GPUs verified on this rebuild (Mali-G76 / Moto G60s). Every other GPU,
        // including Adreno and unknown ones, uses the universal old replay path.
        // renderer-v2-on.flag overrides this for testing; renderer-v2-off.flag wins.
        let verified_v2 = gpu.contains("G76");
        let on = if explicitly_off {
            false
        } else if forced_on {
            true
        } else {
            verified_v2
        };
        let _ = std::fs::write(
            "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/rv2-gate.txt",
            format!("renderer_v2={} gpu={}\n", if on { "ON" } else { "OFF" }, gpu),
        );
        ENABLED.store(on, std::sync::atomic::Ordering::Release);
    }
    ENABLED.load(std::sync::atomic::Ordering::Acquire)
}

pub mod display_list;
#[cfg(feature = "math-stubs")]
mod ladybird_math_stubs;

pub mod easing;
pub mod fast_hash;
pub mod ffi;
pub mod filter_bytes;
pub mod force_dark;
pub mod host;
pub mod ipc_types;
pub mod node_slot_id;
pub mod overlays;
pub mod scrolling;
#[cfg(test)]
mod test_stubs;
pub mod visual_animation;
pub mod visual_context;
pub mod webgl;

// The model of the WebGL functions, which the build scripts of the crates that generate from it include, and whose tests
// run with those of this crate.
#[cfg(test)]
#[allow(
    dead_code,
    reason = "the tests do not run the generators, which the model is for as well"
)]
#[path = "../generate/webgl_wire_model.rs"]
mod webgl_wire_model;
#[cfg(test)]
#[path = "../generate/webgl_wire_model_tests.rs"]
mod webgl_wire_model_tests;
