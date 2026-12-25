/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! The scroll and input logic of the Compositor's contexts, and the routing of input between them.

// Temporary GPU-glitch diagnostics (task gpu-diag): gated on a flag file so release builds stay quiet.
// Same directory convention as gpu-compositor-off.flag.
static DIAG_FLAG_PATHS: &[&str] = &[
    "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/gpu-diag.flag",
    "/sdcard/Download/gpu-diag.flag",
    "/sdcard/gpu-diag.flag",
];

pub fn diag_enabled() -> bool {
    static ENABLED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
    static CHECKED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
    if !CHECKED.swap(true, std::sync::atomic::Ordering::Acquire) {
        let on = DIAG_FLAG_PATHS.iter().any(|p| std::fs::exists(p).unwrap_or(false));
        ENABLED.store(on, std::sync::atomic::Ordering::Release);
    }
    ENABLED.load(std::sync::atomic::Ordering::Acquire)
}

/// Append a diagnostics line to /sdcard/Download/gpu-diag.log (same dir the harness plants the flag in).
/// Compositor-process stderr does not reach logcat on this port, so the file is the record.
fn diag_log_path() -> &'static str {
    "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/diag.log"
}

pub fn diag_log(line: &str) {
    if !diag_enabled() {
        return;
    }
    static LOG_FILE: std::sync::Mutex<Option<std::fs::File>> = std::sync::Mutex::new(None);
    {
        let mut guard = LOG_FILE.lock().unwrap();
        if guard.is_none() {
            *guard = std::fs::OpenOptions::new()
                .append(true)
                .create(true)
                .open(diag_log_path())
                .ok();
        }
        if let Some(file) = guard.as_mut() {
            use std::io::Write;
            let _ = writeln!(file, "{}", line);
        }
    }
}

#[cfg(feature = "allocator")]
extern crate ladybird_allocator;

#[path = "../../../../Libraries/RustDemangle.rs"]
mod rust_demangle;

#[path = "../../../../Libraries/RustPanic.rs"]
mod rust_panic;

pub mod async_scroll_update_outbox;
pub mod backing_stores;
pub mod canvas_2d_contexts;
pub mod canvas_activity;
pub mod client_work_queues;
pub mod context_scene;
pub mod context_state;
pub mod core;
pub mod cpp_object;
pub mod display_list_chunk_stores;
pub mod display_list_coverage_watch;
pub mod elastic_overscroll_controller;
pub mod ffi;
pub mod frame_inputs;
pub mod host;
pub mod input_event;
pub mod keyboard_scroll_controller;
mod layer_plan;
pub mod overlays;
pub mod prepared_web_content;
pub mod presenting;
pub mod raster_host;
pub mod remote_layers;
pub mod scroll_fling_controller;
pub mod scroll_snap_controller;
pub mod scrollbar_controller;
pub mod scrollers_in_use;
pub mod surfaces;
pub mod video_frame_ffi;
pub mod video_presentation;
pub mod webgl;
pub mod wheel_gesture_routing;
pub mod window_server;

#[cfg(test)]
mod test_stubs;
