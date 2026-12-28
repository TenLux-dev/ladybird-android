#!/usr/bin/env python3
"""0.5.9 phase 0 diag build (from 0.5.8.1 code 5ba3b4cf6d1): T1 W1-TICK (proxy via presented snapshot y vs live
scroll_offsets), T3 R1-CAD, T2 W2-DELTA, T4 TILE-KEY-HASH, Q1 log-only probe (arrivals/install timers + large-batch
counter + attr/inline-style counters), plus <profileable android:shell="true"/> for Q2 S0. Diag only, no behaviour."""
from pathlib import Path

ROOT = Path("/root/lb-b2")

def patch(path, pairs):
    p = ROOT / path
    s = p.read_text(encoding="utf-8")
    for old, new in pairs:
        assert s.count(old) == 1, (path, old[:60], s.count(old))
        s = s.replace(old, new, 1)
    p.write_text(s, encoding="utf-8")
    print("patched", path)

# ---------------------------------------------------------------- manifest: profileable
patch("UI/Android/src/main/AndroidManifest.xml", [(
"""        android:theme="@style/Theme_Ladybird"
        tools:targetApi="33">
""",
"""        android:theme="@style/Theme_Ladybird"
        tools:targetApi="33">
        <profileable android:shell="true" />
""")])

# ---------------------------------------------------------------- core/mod.rs: T3 R1-CAD + T1 W1-TICK + statics
patch("Services/Compositor/Rust/src/core/mod.rs", [
(
"""    pub(super) fn display_tick_inner(
""",
"""    pub(super) fn display_tick_inner(
""",
),
])

# We edit core/mod.rs in separate steps (easier to anchor).
p = ROOT / "Services/Compositor/Rust/src/core/mod.rs"
s = p.read_text(encoding="utf-8")

# statics after the first `use std::sync::atomic` line? Put near top after imports: anchor on "pub(super) struct Core"
anchor = "pub struct CompositorCore"
assert s.count(anchor) == 1
s = s.replace(anchor, """/// 0.5.9 phase 0 diag: PFRAME last_interval (set by core/presenting.rs PfTimer) and the last fling tick time.
pub(super) static PFRAME_LAST_INTERVAL_US: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
pub(super) static FLING_UNTIL_US: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

""" + anchor, 1)

# R1-CAD helper method + W1-TICK helper: insert before `fn apply_context_update_result`
anchor = "    pub(super) fn apply_context_update_result("
assert s.count(anchor) == 1
helpers = """    /// 0.5.9 phase 0 diag T3 (R1-CAD): cadence state when a vsync is requested. Diag only.
    pub(super) fn diag_r1_cad(&self, display_id: Option<u64>, refresh_rate: f64, now: MonotonicTime) {
        if !crate::diag_enabled() {
            return;
        }
        use std::sync::atomic::{AtomicU64, Ordering};
        static N: AtomicU64 = AtomicU64::new(0);
        static LAST_REFRESH_BITS: AtomicU64 = AtomicU64::new(0);
        let n = N.fetch_add(1, Ordering::Relaxed) + 1;
        let bits = refresh_rate.to_bits();
        let prev = LAST_REFRESH_BITS.swap(bits, Ordering::Relaxed);
        let changed = prev != 0 && prev != bits;
        let now_us = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_micros() as u64).unwrap_or(0);
        let fling = now_us < FLING_UNTIL_US.load(Ordering::Relaxed);
        let state = if changed { "display_change" } else if fling { "fling" } else { "idle" };
        if !changed && n > 120 && n % 30 != 0 {
            return;
        }
        let has_tick = self.raster.most_recent_tick_time(display_id, now, refresh_rate).is_some();
        crate::diag_log(&format!(
            "R1-CAD: n={} t_us={} state={} display_id={} request_vsync_rate={} vsync_is_some={} has_tick={} last_interval_us={} reported_refresh={}",
            n,
            now_us,
            state,
            display_id.map(|id| id as i64).unwrap_or(-1),
            refresh_rate,
            if has_tick { 1 } else { 0 },
            if has_tick { 1 } else { 0 },
            PFRAME_LAST_INTERVAL_US.load(Ordering::Relaxed),
            refresh_rate
        ));
    }

    /// 0.5.9 phase 0 diag T1 (W1-TICK): presented-snapshot viewport offset vs live compositor scroll offsets.
    /// Units: snapshot is device px * 1000 (presenting::LAST_SNAP_VIEWPORT_Y_UM); live is css px * 1000 (max |y|
    /// over live scroll_offsets()). Diag only.
    pub(super) fn diag_w1_tick(&self, context: &RefCell<ContextState>, now: MonotonicTime) {
        if !crate::diag_enabled() {
            return;
        }
        use std::sync::atomic::{AtomicU64, Ordering};
        static N: AtomicU64 = AtomicU64::new(0);
        static FLING_STEP: AtomicU64 = AtomicU64::new(0);
        static LAST_DELTA: AtomicU64 = AtomicU64::new(0);
        let n = N.fetch_add(1, Ordering::Relaxed) + 1;
        let now_us = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_micros() as u64).unwrap_or(0);
        let fling = now_us < FLING_UNTIL_US.load(Ordering::Relaxed);
        if !fling && n > 120 && n % 30 != 0 {
            return;
        }
        if fling {
            FLING_STEP.fetch_add(1, Ordering::Relaxed);
        }
        let live_y: f32 = context.borrow().scroll_offsets().iter().map(|o| o.offset.y).fold(0.0f32, |a, b| if b.abs() > a.abs() { b } else { a });
        let snap_y_um = crate::presenting::LAST_SNAP_VIEWPORT_Y_UM.load(Ordering::Relaxed);
        let step = FLING_STEP.load(Ordering::Relaxed);
        let delta_step_y = LAST_DELTA.swap(0, Ordering::Relaxed);
        crate::diag_log(&format!(
            "W1-TICK: tick={} t_us={} state={} fling_step={} vsync_n={} last_interval_us={} snap_viewport_y_um={} live_viewport_y_css_um={} delta_step_y_um={} publish_after_present=1 has_tick=1",
            n,
            now_us,
            if fling { "fling" } else { "idle" },
            step,
            n,
            PFRAME_LAST_INTERVAL_US.load(Ordering::Relaxed),
            snap_y_um,
            (live_y as f64 * 1000.0).round() as i64,
            delta_step_y,
        ));
    }

""" + anchor
s = s.replace(anchor, helpers, 1)

# hook R1-CAD at request_vsync in request_rendering_opportunity-ish path (line ~716)
old = """        let (display_id, refresh_rate) = self.display_of(context_id);
        self.raster.request_vsync(display_id, refresh_rate);
    }

    // A frame the page laid out at the viewport rect.
"""
assert s.count(old) == 1
s = s.replace(old, """        let (display_id, refresh_rate) = self.display_of(context_id);
        self.diag_r1_cad(display_id, refresh_rate, MonotonicTime::now());
        self.raster.request_vsync(display_id, refresh_rate);
    }

    // A frame the page laid out at the viewport rect.
""", 1)

# hook W1-TICK at the end of display_tick_inner (before DisplayTickResult)
old = """            if context.borrow_mut().compositor_layers_overlay_needs_frame(frame_time) {
                present_with_this_tick(None);
            }
        }
        DisplayTickResult {
"""
assert s.count(old) == 1
s = s.replace(old, """            if context.borrow_mut().compositor_layers_overlay_needs_frame(frame_time) {
                present_with_this_tick(None);
            }
            self.diag_w1_tick(context, now);
        }
        DisplayTickResult {
""", 1)
p.write_text(s, encoding="utf-8")
print("patched core/mod.rs")

# ---------------------------------------------------------------- core/presenting.rs: R1-CAD in finish_entry + PFRAME static
patch("Services/Compositor/Rust/src/core/presenting.rs", [
(
"""            for context_id in display_tick_requests {
                if self.presenting_of(context_id).is_some() && self.context_is_effectively_visible_inner(context_id) {
                    self.request_vsync_for(context_id);
                }
            }
""",
"""            for context_id in display_tick_requests {
                if self.presenting_of(context_id).is_some() && self.context_is_effectively_visible_inner(context_id) {
                    let (display_id, refresh_rate) = self.display_of(context_id);
                    self.diag_r1_cad(display_id, refresh_rate, now);
                    self.request_vsync_for(context_id);
                }
            }
"""),
(
"""                if prev != 0 && now_ns > prev { INTERVAL.store(now_ns - prev, Ordering::Relaxed); }
""",
"""                if prev != 0 && now_ns > prev {
                    INTERVAL.store(now_ns - prev, Ordering::Relaxed);
                    super::PFRAME_LAST_INTERVAL_US.store(now_ns - prev, Ordering::Relaxed);
                }
"""),
])

# ---------------------------------------------------------------- presenting/mod.rs: snapshot y static for T1
patch("Services/Compositor/Rust/src/presenting/mod.rs", [
(
"""static SCROLL_SHIFT_ACTUAL_OFFSET_UM: AtomicI64 = AtomicI64::new(SCROLL_SHIFT_NO_OFFSET);
static SCROLL_SHIFT_ACTUAL_STICKY: AtomicBool = AtomicBool::new(false);
""",
"""static SCROLL_SHIFT_ACTUAL_OFFSET_UM: AtomicI64 = AtomicI64::new(SCROLL_SHIFT_NO_OFFSET);
static SCROLL_SHIFT_ACTUAL_STICKY: AtomicBool = AtomicBool::new(false);
/// 0.5.9 phase 0 diag T1: the presented-snapshot viewport offset of the last frame (device px * 1000); i64::MIN = none.
pub(crate) static LAST_SNAP_VIEWPORT_Y_UM: AtomicI64 = AtomicI64::new(i64::MIN);
"""),
(
"""    let offset_um = presented_y
        // The snapshot holds the content's translation, which is the negative of where a scroller is scrolled to.
        .map(|y| (-(y as f64) * 1000.0).round() as i64)
        .unwrap_or(SCROLL_SHIFT_NO_OFFSET);
""",
"""    let offset_um = presented_y
        // The snapshot holds the content's translation, which is the negative of where a scroller is scrolled to.
        .map(|y| (-(y as f64) * 1000.0).round() as i64)
        .unwrap_or(SCROLL_SHIFT_NO_OFFSET);
    LAST_SNAP_VIEWPORT_Y_UM.store(presented_y.map(|y| (y as f64 * 1000.0).round() as i64).unwrap_or(i64::MIN), Ordering::Relaxed);
"""),
])

# ---------------------------------------------------------------- core/wheel.rs: T2 W2-DELTA (fling) + FLING_UNTIL
patch("Services/Compositor/Rust/src/core/wheel.rs", [
(
"""        // Send each fling step on the same route as a wheel event from the UI.
        let Some(mut event) = event else { return };
""",
"""        // Send each fling step on the same route as a wheel event from the UI.
        let Some(mut event) = event else { return };
        if crate::diag_enabled() {
            let now_us = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_micros() as u64).unwrap_or(0);
            super::FLING_UNTIL_US.store(now_us + 250_000, std::sync::atomic::Ordering::Relaxed);
        }
"""),
])

# T2 W2-DELTA inside context_state/wheel.rs scroll_for_wheel_step_in_this_context (raw/applied/dpr)
patch("Services/Compositor/Rust/src/context_state/wheel.rs", [
(
"""        let delta = step
            .delta_in_css_pixels
            .scaled(self.async_scroll_tree.device_pixels_per_css_pixel() as f32);
        let is_first_step_of_gesture = latched_scroll_node_index.is_none();
""",
"""        let delta = step
            .delta_in_css_pixels
            .scaled(self.async_scroll_tree.device_pixels_per_css_pixel() as f32);
        if crate::diag_enabled() {
            use std::sync::atomic::{AtomicU64, Ordering};
            static N: AtomicU64 = AtomicU64::new(0);
            let n = N.fetch_add(1, Ordering::Relaxed) + 1;
            if n <= 120 || n % 30 == 0 {
                let now_us = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_micros() as u64).unwrap_or(0);
                crate::diag_log(&format!(
                    "W2-DELTA: n={} t_us={} wheel_delta_y_css={:.3} precise={:?} applied_delta_y_px={:.3} dpr_tree={:.3} phase={:?}",
                    n,
                    now_us,
                    step.delta_in_css_pixels.y,
                    step.wheel_delta_precision,
                    delta.y,
                    self.async_scroll_tree.device_pixels_per_css_pixel(),
                    step.scroll_gesture_phase
                ));
            }
        }
        let is_first_step_of_gesture = latched_scroll_node_index.is_none();
"""),
])

# ---------------------------------------------------------------- presenting/layers.rs: T4 TILE-KEY-HASH
p = ROOT / "Services/Compositor/Rust/src/presenting/layers.rs"
s = p.read_text(encoding="utf-8")
old = """            geometries.push(geometry);
        }
        geometries
    }
}
"""
assert s.count(old) == 1
new = """            geometries.push(geometry);
        }
        // 0.5.9 phase 0 diag T4 (TILE-KEY-HASH): does the scroll offset enter the spatial content hash (via the world
        // draw matrix)? scroll_in_key = draw_matrix(anchor) with the frame's offsets differs from the zero-offset
        // matrix; key_delta = the with-offsets matrix changed since the previous logged tick; plan_reads = whether the
        // frame's layer plan read scroll offsets (the branch that made TILE-KEY-DELTA silent on flings).
        if crate::diag_enabled() {
            if let Some(geometry) = geometries.first() {
                use std::sync::atomic::{AtomicU64, Ordering};
                static N: AtomicU64 = AtomicU64::new(0);
                let n = N.fetch_add(1, Ordering::Relaxed) + 1;
                if n <= 120 || n % 30 == 0 {
                    let anchor = stack.spaces[0].anchor;
                    let with = geometry.world.draw_matrix(anchor);
                    let zeros = vec![FloatPoint { x: 0.0, y: 0.0 }; geometry.raster_scroll_offsets().len()];
                    let zero_world = WorldTransformsWorkedOutAsRead::new(
                        tree.clone(),
                        zeros,
                        Some(FloatMatrix4x4::identity()),
                        stack.spaces[0].raster_root(),
                        EntriesWorkedOutAsRead::default(),
                    );
                    let without = zero_world.draw_matrix(anchor);
                    let with_sig = format!("{:?}", with.elements);
                    let without_sig = format!("{:?}", without.elements);
                    let scroll_in_key = if with_sig != without_sig { 1 } else { 0 };
                    static LAST: std::sync::Mutex<Option<String>> = std::sync::Mutex::new(None);
                    let key_delta = {
                        let mut guard = LAST.lock().unwrap();
                        let changed = guard.as_deref().is_some_and(|prev| prev != with_sig);
                        *guard = Some(with_sig);
                        if changed { 1 } else { 0 }
                    };
                    let plan_reads = if self.layer_plan.is_some() { "some" } else { "none" };
                    let now_us = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_micros() as u64).unwrap_or(0);
                    crate::diag_log(&format!(
                        "TILE-KEY-HASH: tick={} t_us={} scroll_in_key={} key_delta={} plan_reads={} anchor={} offsets={}",
                        n,
                        now_us,
                        scroll_in_key,
                        key_delta,
                        plan_reads,
                        anchor.0,
                        geometry.raster_scroll_offsets().len()
                    ));
                }
            }
        }
        geometries
    }
}
"""
s = s.replace(old, new, 1)
p.write_text(s, encoding="utf-8")
print("patched layers.rs")

# ---------------------------------------------------------------- Q1 probe: arrivals.rs + flush.rs + attrs/bridge counters
p = ROOT / "Libraries/LibWeb/Rust/src/css/style/arrivals.rs"
s = p.read_text(encoding="utf-8")
anchor = "fn take_in_pending_style_arrivals(\n"
assert s.count(anchor) == 1
helper = """/// 0.5.9 phase 0 Q1 log-only probe: append a line to files/q1diag.log when gpu-diag.flag exists.
pub(super) fn q1_diag(line: &str) {
    static ON: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    let on = *ON.get_or_init(|| {
        std::path::Path::new("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/gpu-diag.flag").exists()
            || std::path::Path::new("/sdcard/Download/gpu-diag.flag").exists()
    });
    if !on {
        return;
    }
    use std::io::Write;
    if let Ok(mut file) = std::fs::OpenOptions::new()
        .append(true)
        .create(true)
        .open("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q1diag.log")
    {
        let _ = writeln!(file, "{}", line);
    }
}

pub(super) fn q1_now_us() -> u64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_micros() as u64).unwrap_or(0)
}

/// Q1-S3 probe: count attribute-change notifications (classList/setAttribute) seen during the run.
pub(crate) fn q1_note_attr_update() {
    use std::sync::atomic::{AtomicU64, Ordering};
    static N: AtomicU64 = AtomicU64::new(0);
    let n = N.fetch_add(1, Ordering::Relaxed) + 1;
    if n <= 20 || n % 200 == 0 {
        let now_us = q1_now_us();
        q1_diag(&format!("Q1-S3: kind=attr attr_updates={} t_us={}", n, now_us));
    }
}

""" + anchor
s = s.replace(anchor, helper, 1)

old = """    let arrivals = &host.engine_memo().arrivals;
    if arrivals.taking_in.get() {
        return;
    }
    // Nodes that waited and left the tree again are counted too, and nothing is left of them to take in.
    let arrivals_were_noted = arrivals.pending.get() > 0;
    arrivals.pending.set(0);
"""
assert s.count(old) == 1
new = """    let arrivals = &host.engine_memo().arrivals;
    if arrivals.taking_in.get() {
        return;
    }
    let q1_t0 = std::time::Instant::now();
    // Nodes that waited and left the tree again are counted too, and nothing is left of them to take in.
    let q1_pending_before = arrivals.pending.get();
    let mut q1_listed_len = 0usize;
    let mut q1_large_batch = false;
    let arrivals_were_noted = arrivals.pending.get() > 0;
    arrivals.pending.set(0);
"""
s = s.replace(old, new, 1)

old = """        let took_listed = match arrivals.take_listed() {
            Some(listed) if !arrivals.may_have_waiting_children.get() => {
                with_rooted_nodes(main_thread, |main_thread, listed_nodes| {
                    for node in listed.iter().filter_map(WeakNode::get) {
                        listed_nodes.push(node);
                    }
                    take_listed_arrival_roots(main_thread, document, listed_nodes, &mut roots, &mut decision)
                })
            }
            _ => false,
        };
"""
assert s.count(old) == 1
new = """        let took_listed = match arrivals.take_listed() {
            Some(listed) if !arrivals.may_have_waiting_children.get() => {
                q1_listed_len = listed.len();
                q1_large_batch = listed.len() >= MAX_LISTED_ARRIVALS;
                with_rooted_nodes(main_thread, |main_thread, listed_nodes| {
                    for node in listed.iter().filter_map(WeakNode::get) {
                        listed_nodes.push(node);
                    }
                    take_listed_arrival_roots(main_thread, document, listed_nodes, &mut roots, &mut decision)
                })
            }
            _ => false,
        };
"""
s = s.replace(old, new, 1)

old = """        if !roots.children_wait.is_empty() && document.document_core().style_engine_host().is_some() {
            super::arrival_walk::record_subtree_arrivals(
                main_thread,
                host,
                document,
                roots.nodes,
                &roots.children_wait,
                publishes,
                read,
            );
        }
    });
    arrivals.taking_in.set(false);
}
"""
assert s.count(old) == 1
new = """        if !roots.children_wait.is_empty() && document.document_core().style_engine_host().is_some() {
            let q1_sub_t0 = std::time::Instant::now();
            let q1_sub_nodes = roots.nodes.len();
            let q1_sub_wait = roots.children_wait.len();
            super::arrival_walk::record_subtree_arrivals(
                main_thread,
                host,
                document,
                roots.nodes,
                &roots.children_wait,
                publishes,
                read,
            );
            if q1_pending_before > 0 || q1_listed_len > 0 || q1_sub_nodes > 0 {
                q1_diag(&format!(
                    "Q1-S1W: subtree_us={} nodes={} children_wait={} pending={}",
                    q1_sub_t0.elapsed().as_micros(),
                    q1_sub_nodes,
                    q1_sub_wait,
                    q1_pending_before
                ));
            }
        }
    });
    arrivals.taking_in.set(false);
    if q1_pending_before > 0 || q1_listed_len > 0 || publishes {
        q1_diag(&format!(
            "Q1-S1: t_us={} arrivals_us={} pending={} listed={} max_listed={} large_batch={} took_listed={} publishes={}",
            q1_now_us(),
            q1_t0.elapsed().as_micros(),
            q1_pending_before,
            q1_listed_len,
            MAX_LISTED_ARRIVALS,
            if q1_large_batch { 1 } else { 0 },
            if took_listed { 1 } else { 0 },
            if publishes { 1 } else { 0 }
        ));
    }
}
"""
s = s.replace(old, new, 1)
p.write_text(s, encoding="utf-8")
print("patched arrivals.rs")

patch("Libraries/LibWeb/Rust/src/css/style/flush.rs", [(
"""        let rows = self.install_restyled(root);
""",
"""        let q1_install_t0 = std::time::Instant::now();
        let rows = self.install_restyled(root);
        super::arrivals::q1_diag(&format!(
            "Q1-S1I: t_us={} install_us={} rows={}",
            super::arrivals::q1_now_us(),
            q1_install_t0.elapsed().as_micros(),
            rows.len()
        ));
""")])

patch("Libraries/LibWeb/Rust/src/dom/attributes.rs", [(
"""    if steps & ATTRIBUTE_CHANGE_STEPS != 0 {
        if !value_changed {
            steps |= ATTRIBUTE_CHANGE_VALUE_IS_UNCHANGED;
        }
        hooks::attribute_changed(
""",
"""    if steps & ATTRIBUTE_CHANGE_STEPS != 0 {
        if !value_changed {
            steps |= ATTRIBUTE_CHANGE_VALUE_IS_UNCHANGED;
        }
        crate::css::style::arrivals::q1_note_attr_update();
        hooks::attribute_changed(
""")])

patch("Libraries/LibWeb/Rust/src/css/style/bridge.rs", [(
"""    let Some(node) = StyleNodeID::from_raw(node) else {
        return false;
    };
    let has_transitions = block.is_some_and(DeclarationBlock::declares_transitions);
""",
"""    let Some(node) = StyleNodeID::from_raw(node) else {
        return false;
    };
    super::arrivals::q1_note_attr_update();
    let has_transitions = block.is_some_and(DeclarationBlock::declares_transitions);
""")])

# versionName marker
patch("UI/Android/build.gradle.kts", [(
"""        versionCode = 56
        versionName = "0.5.8.1"
""",
"""        versionCode = 56
        versionName = "0.5.9-phase0-diag"
""")])
print("ALL PATCHED")
