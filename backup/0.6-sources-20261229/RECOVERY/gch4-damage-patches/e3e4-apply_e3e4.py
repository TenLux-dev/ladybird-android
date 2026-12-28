#!/usr/bin/env python3
"""E3 (damage logging) + E4 (draw-call bench) instrumentation for the no-Tecno experiments.
Applies to /root/lb-e3e4 (branch feat/e3e4 from feat/vc53-scroll-shift @4a387364fb7)."""
from pathlib import Path

ROOT = Path("/root/lb-e3e4/Services/Compositor")
D = ROOT / "Rust/src/presenting/damage.rs"
M = ROOT / "Rust/src/presenting/mod.rs"
C = ROOT / "CompositorState.cpp"

# ---------------- E3: damage.rs -> E3-DAM lines ----------------
s = D.read_text(encoding="utf-8")
old = """use libcompositing_rust::scrolling::DisplayList;
use libgfx_rust::{IntRect, IntSize};
use std::rc::Rc;
"""
new = """use libcompositing_rust::scrolling::DisplayList;
use libgfx_rust::{IntRect, IntSize};
use std::rc::Rc;

/// E3: milliseconds since this process first asked (for correlating diag lines with the test timeline).
pub(crate) fn e3_t_ms() -> u128 {
    static START: std::sync::OnceLock<std::time::Instant> = std::sync::OnceLock::new();
    START.get_or_init(std::time::Instant::now).elapsed().as_millis()
}
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)

old = """        Some(FrameDamage {
            rect_in_raster_device_pixels: if repaints_everything {
                raster_rect
            } else {
                layer_update.damage_grown_over_what_composited_effects_read(overlay_damage_rect.united(stale_rect))
            },
            layers: layer_update,
        })
"""
new = """        let frame_damage_rect = if repaints_everything {
            raster_rect
        } else {
            layer_update.damage_grown_over_what_composited_effects_read(overlay_damage_rect.united(stale_rect))
        };
        // E3: what damage this frame actually carries (full viewport or a partial rect), plus the ingredients.
        {
            use std::sync::atomic::{AtomicU64, Ordering};
            static EN: AtomicU64 = AtomicU64::new(0);
            let n = EN.fetch_add(1, Ordering::Relaxed) + 1;
            let off = super::compositor_scroll_shift_actual_offset_um();
            let layer_only = layer_update.damage_grown_over_what_composited_effects_read(IntRect::default());
            crate::diag_log(&format!(
                "E3-DAM: n={} t_ms={} off={} vp={:?} raster={:?} frame={:?} full={} rs_full={} anim_none={} overlay_rep={} r2f={} overlay={:?} stale={:?} layer_only={:?} lu_us={}",
                n,
                e3_t_ms(),
                off,
                viewport_size,
                raster_rect,
                frame_damage_rect,
                u8::from(repaints_everything),
                u8::from(repaints_store_in_full),
                u8::from(damage_of_layers_moved_by_animated_transforms.is_none()),
                u8::from(self.layer_overlay.repaints_everything()),
                u8::from(frame.frame_inputs.raster_to_frame.is_some()),
                overlay_damage_rect,
                stale_rect,
                layer_only,
                diag_lu_us
            ));
        }
        Some(FrameDamage {
            rect_in_raster_device_pixels: frame_damage_rect,
            layers: layer_update,
        })
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)
D.write_text(s, encoding="utf-8")

# ---------------- E3: mod.rs -> E3-REPAINT lines ----------------
s = M.read_text(encoding="utf-8")
old = """            // The other stores miss all of what this one now holds.
            if painted_rect != repaint_rect {
                damage_rect = rect_of_size(size_of(pending_frame.viewport_rect));
                self.store_damage.add_damage_to_other_stores(bitmap_id, painted_rect);
            }
            Some((bitmap_id, store, damage_rect))
"""
new = """            // The other stores miss all of what this one now holds.
            if painted_rect != repaint_rect {
                damage_rect = rect_of_size(size_of(pending_frame.viewport_rect));
                self.store_damage.add_damage_to_other_stores(bitmap_id, painted_rect);
            }
            // E3: what StoreDamage::take / repaint_rect actually asked the store paint to repaint.
            {
                use std::sync::atomic::{AtomicU64, Ordering};
                static RN: AtomicU64 = AtomicU64::new(0);
                let rn = RN.fetch_add(1, Ordering::Relaxed) + 1;
                crate::diag_log(&format!(
                    "E3-REPAINT: n={} t_ms={} off={} bitmap={} store={}x{} frame_damage={:?} repaint={:?} painted={:?} equal={} ws_all={} changed_nothing={}",
                    rn,
                    super::damage::e3_t_ms(),
                    compositor_scroll_shift_actual_offset_um(),
                    bitmap_id,
                    store.size().width,
                    store.size().height,
                    frame_damage.rect_in_raster_device_pixels,
                    repaint_rect,
                    painted_rect,
                    u8::from(painted_rect == repaint_rect),
                    u8::from(window_server_shows_every_layer),
                    u8::from(frame_changes_nothing_it_holds(&frame_damage))
                ));
            }
            Some((bitmap_id, store, damage_rect))
"""
assert s.count(old) == 1
s = s.replace(old, new, 1)
M.write_text(s, encoding="utf-8")

# ---------------- E4: C++ draw-call bench ----------------
s = C.read_text(encoding="utf-8")
anchor = """char const* const kBandClipBenchFlag = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/band-clip-bench.flag";
"""
assert s.count(anchor) == 1
e4 = '''char const* const kE4BenchFlag = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/e4-bench.flag";

// E4: price of draw calls on this GPU: 1 full drawImage vs 10 bands vs 10/30 tiles 512x256, all SrcOver,
// nearest, into a GPU surface of the store size, each iteration ending with flushAndSubmit(kYes) so the number
// includes the GPU. Runs once per process on the first page paint when e4-bench.flag exists; works on its own
// surfaces, the store is not touched. Results: warnln("E4-BENCH: ...") -> logcat.
void run_e4_bench_if_needed(Gfx::PaintingSurface& store, RefPtr<Gfx::SkiaBackendContext> const& backend)
{
    static bool checked = false;
    static bool enabled = false;
    if (!checked) {
        checked = true;
        if (FILE* f = fopen(kE4BenchFlag, "r")) {
            enabled = true;
            fclose(f);
        }
    }
    static bool ran = false;
    if (!enabled || ran || !backend)
        return;
    ran = true;
    auto* gr = backend->sk_context();
    if (!gr) {
        warnln("E4-BENCH: no GrDirectContext");
        return;
    }
    int const W = store.size().width();
    int const H = store.size().height();
    auto make_gpu = [&](int w, int h) -> sk_sp<SkSurface> {
        SkImageInfo info = SkImageInfo::Make(w, h, kRGBA_8888_SkColorType, kPremul_SkAlphaType);
        return SkSurfaces::RenderTarget(gr, skgpu::Budgeted::kYes, info, 1, kTopLeft_GrSurfaceOrigin, nullptr);
    };
    auto target = make_gpu(W, H);
    auto tile_surf = make_gpu(512, 256);
    auto full_surf = make_gpu(W, H);
    if (!target || !tile_surf || !full_surf) {
        warnln("E4-BENCH: surface alloc failed (store {}x{})", W, H);
        return;
    }
    auto fill = [](SkCanvas& c, int w, int h, SkColor base) {
        c.clear(base);
        SkPaint p;
        p.setAntiAlias(true);
        for (int i = 0; i < 40; ++i) {
            p.setColor(SkColorSetARGB(255, (i * 37) & 255, (i * 71) & 255, (i * 113) & 255));
            c.drawRect(SkRect::MakeXYWH((i * 53) % w, (i * 29) % h, 40, 24), p);
        }
        p.setColor(SK_ColorWHITE);
        for (int i = 0; i < 60; ++i)
            c.drawRect(SkRect::MakeXYWH((i * 91) % w, (i * 47) % h, 26, 12), p);
    };
    fill(*tile_surf->getCanvas(), 512, 256, 0xFF202830);
    fill(*full_surf->getCanvas(), W, H, 0xFF202830);
    gr->flushAndSubmit(tile_surf.get(), GrSyncCpu::kYes);
    gr->flushAndSubmit(full_surf.get(), GrSyncCpu::kYes);
    auto tile_image = tile_surf->makeImageSnapshot();
    auto full_image = full_surf->makeImageSnapshot();
    if (!tile_image || !full_image) {
        warnln("E4-BENCH: snapshot failed");
        return;
    }
    auto canvas = target->getCanvas();
    SkPaint paint;
    paint.setBlendMode(SkBlendMode::kSrcOver);
    SkSamplingOptions sampling(SkFilterMode::kNearest);
    auto clear_target = [&] {
        SkPaint p;
        p.setBlendMode(SkBlendMode::kSrc);
        p.setColor(SK_ColorBLACK);
        canvas->drawPaint(p);
    };
    enum class Pattern { Full1, Bands10, Tiles10, Tiles30 };
    auto draw_pattern = [&](Pattern pattern, int which) {
        clear_target();
        if (pattern == Pattern::Full1) {
            canvas->drawImageRect(full_image.get(), SkRect::MakeWH(W, H), SkRect::MakeWH(W, H), sampling, &paint, SkCanvas::kStrict_SrcRectConstraint);
        } else if (pattern == Pattern::Bands10) {
            int const band_h = (H + 9) / 10;
            for (int i = 0; i < 10; ++i) {
                int const y = i * band_h;
                if (y >= H)
                    break;
                int const h = band_h < H - y ? band_h : H - y;
                SkRect const r = SkRect::MakeXYWH(0, y, W, h);
                canvas->drawImageRect(full_image.get(), r, r, sampling, &paint, SkCanvas::kStrict_SrcRectConstraint);
            }
        } else {
            int const max_tiles = pattern == Pattern::Tiles10 ? 10 : 30;
            int const cols = (W + 511) / 512;
            int idx = 0;
            for (int r = 0; r < 10 && idx < max_tiles; ++r) {
                for (int c = 0; c < cols && idx < max_tiles; ++c) {
                    int const x = c * 512;
                    int const y = r * 256;
                    int const tw = 512 < W - x ? 512 : W - x;
                    int const th = 256 < H - y ? 256 : H - y;
                    if (tw > 0 && th > 0) {
                        // Shift the source origin per placement so repeated draws sample different texels.
                        int const sx = ((which * 7 + idx) * 16) % (512 - tw + 1);
                        SkRect const src = SkRect::MakeXYWH(sx, 0, tw, th);
                        SkRect const dst = SkRect::MakeXYWH(x, y, tw, th);
                        canvas->drawImageRect(tile_image.get(), src, dst, sampling, &paint, SkCanvas::kStrict_SrcRectConstraint);
                    }
                    idx++;
                }
            }
        }
    };
    auto measure = [&](char const* name, Pattern pattern) {
        constexpr int WARM = 3;
        constexpr int N = 20;
        Vector<long long> issue;
        Vector<long long> total;
        for (int i = 0; i < WARM + N; ++i) {
            auto t0 = MonotonicTime::now();
            draw_pattern(pattern, i);
            auto t1 = MonotonicTime::now();
            gr->flushAndSubmit(target.get(), GrSyncCpu::kYes);
            auto t2 = MonotonicTime::now();
            if (i >= WARM) {
                issue.append((t1 - t0).to_microseconds());
                total.append((t2 - t0).to_microseconds());
            }
        }
        auto p50 = [](Vector<long long> v) {
            quick_sort(v);
            return v[v.size() / 2];
        };
        auto p95 = [](Vector<long long> v) {
            quick_sort(v);
            return v[(v.size() * 95) / 100];
        };
        warnln("E4-BENCH: {} issue_p50={}us issue_p95={}us total_p50={}us total_p95={}us (n={})", name, p50(issue), p95(issue), p50(total), p95(total), N);
    };
    warnln("E4-BENCH: start store={}x{} tile=512x256 nearest SrcOver flushAndSubmit(kYes)/iter", W, H);
    measure("full1", Pattern::Full1);
    measure("bands10", Pattern::Bands10);
    measure("tiles10", Pattern::Tiles10);
    measure("tiles30", Pattern::Tiles30);
    measure("full1_again", Pattern::Full1);
    warnln("E4-BENCH: done");
}
'''
s = s.replace(anchor, anchor + e4, 1)

# call it at the start of the Android begin_painting block (before band-clip/shift work)
call_anchor = """#ifdef AK_OS_ANDROID
    // E2-minimal band-clip bench (band-clip-bench.flag) and scroll-shift MVP (scroll-shift.flag): both clip the
"""
assert s.count(call_anchor) == 1
call = """#ifdef AK_OS_ANDROID
    if (m_painting_context_ids.size() == 1 && m_painting_resources_stack.last() == RustFFI::PaintingResources::Page
        && surface.android_hardware_buffer_surface()) {
        run_e4_bench_if_needed(surface, m_skia_backend_context);
    }
    // E2-minimal band-clip bench (band-clip-bench.flag) and scroll-shift MVP (scroll-shift.flag): both clip the
"""
s = s.replace(call_anchor, call, 1)
C.write_text(s, encoding="utf-8")
print("E3+E4 patch applied")
