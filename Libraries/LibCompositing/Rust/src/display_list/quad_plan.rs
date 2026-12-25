//! MVP-1b QUAD PLAN fast path (renderer v2, on by default; explicit `renderer-v2-off.flag` opts out).
//!
//! For pages whose display list is simple enough -- every run is exactly one
//! constant-color `FillRect` under an effect chain that folds to a direct alpha
//! (opacity product, Normal blend, no clip/filter/backdrop/mask) and a 2D-affine
//! spatial node -- the per-run / per-tile replay orchestration is the measured
//! cost (see renderer-v2-mvp1b-065 journal). This module builds a plan of quads
//! once per (display-list identity, tree structural epoch) so the per-frame draw
//! can blit them straight into the store through the 064 content cache.

use crate::display_list::commands::{
    DisplayListCommandType, DisplayListDataSpan, DrawEllipse, DrawGlyphRun, DrawLine, DrawRect, DrawRepeatedDecodedImageFrame,
    DrawScaledDecodedImageFrame, EffectNodeIndex, FillPath, FillRect, FillRectWithRoundedCorners, FillRoundedRectRing,
    PaintConicGradient, PaintInnerBoxShadow, PaintLinearGradient, PaintOuterBoxShadow, PaintPathBoxShadow,
    PaintRadialGradient, PaintTextShadow, SpatialNodeIndex, StrokePath,
    ImageFrameResourceId, OptionalFloatRect, command_bounding_rect_computed_from_payload,
};
use libgfx_rust::{enclosing_int_rect, CompositingAndBlendingOperator, CornerRadii, FloatRect, IntPoint, IntRect, IntSize, ScalingMode};
use std::hash::Hasher;
use std::sync::Arc;
use crate::display_list::builder::{for_each_command, inline_clips_of, read_command, HEADER_SIZE};
use crate::display_list::commands::ClipMode;
use crate::display_list::tape::{DisplayListCommandHeader, InlineClipKind};
use crate::display_list::storage::{DisplayListStorage, ListSpan};
use crate::fast_hash::fast_hasher;
use crate::visual_context::VisualContextTree;

/// One constant-color rect the per-frame draw blits into the store.
#[derive(Clone, Debug)]
pub struct QuadEntry {
    /// Semantic content key the 064 cache tiers on (command type + color + size + blend).
    pub content_key: u64,
    pub size: IntSize,
    /// The rect in draw space (the run's `FillRect.rect`, the replay draws it at).
    pub rect: IntRect,
    /// Fill color ARGB of the run (alpha includes the color's own alpha; opacity folds in at draw).
    pub color: u32,
    pub spatial: SpatialNodeIndex,
    /// Product of the opacities of the effect chain above the run (1.0 when none).
    /// The per-frame draw folds this into the color alpha, as `push_direct_alpha` does; for glyph runs the
    /// product is already folded into the cached payload's text color alpha and the field is 1.0 then.
    pub opacity: f32,
    pub blend: CompositingAndBlendingOperator,
    /// Corner radii when the fill is a `FillRectWithRoundedCorners`; None for a plain `FillRect`.
    pub rounded: Option<CornerRadii>,
    /// The raw payload bytes of a `DrawGlyphRun` command (glyph array inline) cached as a raster; None for fills.
    pub glyph_run: Option<Vec<u8>>,
    /// An image command drawn as a direct blit of the cached image frame, keyed by its frame id (no content
    /// cache raster: the image lives in the image frame cache). None for solid fills and glyph runs.
    pub image: Option<ImageQuad>,
    /// The records of a statically-drawable run (paths, gradients, box shadows, stroke shapes) rasterized as one
    /// content raster keyed by `content_key` (command type + position-independent content digest + size, so
    /// scrolling does not churn the key). The painter replays the raw record bytes into an origin-sized offscreen
    /// surface translated by `raster_origin`, caches the raster, and blits it at `rect` under the run matrix and
    /// clip. None for the other quad kinds.
    pub raster_payload: Option<Vec<u8>>,
    /// The top-left of the run's records' bounding rect in run space, which the painter subtracts from the
    /// record's geometry when it rasterizes `raster_payload` (the quad's `rect` carries the position).
    pub raster_origin: IntPoint,
    /// The command type of the single record in `raster_payload` (the raster path accepts single-command runs).
    pub raster_command_type: DisplayListCommandType,
    /// The run this quad was accepted from, so the per-frame draw can interleave quad draws with replays of
    /// rejected runs in original run (z) order.
    pub run_index: usize,
}

/// An image command the plan draws as one direct blit of a cached image frame instead of replaying it.
#[derive(Clone, Debug)]
pub struct ImageQuad {
    /// The id the image frame is registered under (`image_for_image_frame` resolves it in the painter).
    pub frame_id: ImageFrameResourceId,
    /// The source rect in image pixels; `None` draws the whole image.
    pub src_rect: OptionalFloatRect,
    /// The destination rect in the run's local coordinates (the run's spatial matrix maps it to the frame).
    pub dst_rect: FloatRect,
    pub scaling_mode: ScalingMode,
    /// The product of the opacities of the effect chain above the run, folded into the draw paint alpha.
    pub opacity: f32,
    /// Whether the image is drawn through the force-dark color filter (the painter checks the frame's own
    /// should_force_dark as well, as the old path does).
    pub apply_force_dark: bool,
}

/// A run the plan could not draw as a quad, with the reason it was rejected. The per-frame draw replays such a run
/// through the plain replay driver (the old path), in run order, inside the same store paint session as the quads.
#[derive(Clone, Debug, Default)]
pub struct RejectedRun {
    pub run_index: usize,
    pub reason: &'static str,
}

/// The runs of a frame the quad path draws itself (`quads`) and the runs it leaves to a plain replay in the same
/// paint session (`rejected`). `revision` bumps when the builder rejects the list at a tree level, so a later frame
/// replans instead of reusing the rejected plan.
#[derive(Clone, Debug, Default)]
pub struct QuadPlan {
    pub quads: Vec<QuadEntry>,
    /// The runs the plan did not accept as quads, in run order. The per-frame draw replays these through the plain
    /// replay driver in run order, in the same store paint session as the quads, so z order is preserved.
    pub rejected: Vec<RejectedRun>,
    /// How many runs the raster path looked at, how many held more than one drawing record, and how many of those
    /// multi-record runs it accepted as one cached raster quad (diag; see QUADPLAN-RASTER in layers.rs).
    pub raster_runs: usize,
    pub raster_multi_runs: usize,
    pub raster_multi_accepted: usize,
    /// How many runs the display list the plan was built from has. The draw loop walks runs 0..run_count so that
    /// accepted quads and replayed runs keep the list's paint order.
    pub run_count: usize,
    /// Run-to-quad mapping, in compressed sparse row form: the quads of run `r` are
    /// `run_quad_indices[run_quad_starts[r] as usize..run_quad_starts[r + 1] as usize]` (indices into `quads`, in
    /// the order the builder accepted them, i.e. paint order). Stored in the plan so a cached plan's draw does not
    /// allocate and fill a `Vec<Vec<usize>>` of ~run_count heap vectors every frame.
    pub run_quad_starts: Vec<u32>,
    pub run_quad_indices: Vec<u32>,
    /// Indices of quads that are opaque, unrounded, non-glyph/non-raster plain fills larger than 256x256 pixels.
    /// Only these can make an earlier quad invisible by covering it; the per-frame draw checks the coverage
    /// against their transformed rects (transforms are sampled per frame, so the rects themselves are not cached).
    pub opaque_big_fill_candidates: Vec<usize>,
    /// Bumped whenever the builder rejects a list at a tree level, so a later frame replans instead of reusing
    /// the rejected plan.
    pub revision: u64,
}

/// The inputs `build_quad_plan` reads: the tree state the builder walks (clip nodes' `clips_everything` and
/// data kind, effect chains' blend mode, filter/backdrop presence, opacity, mask emptiness) plus `tree.copy
/// .number()` / `structural_epoch` which change when the tree is replaced or restructured, and the display
/// list record bytes (chunk ids in paint order then every record's bytes, so a changed rect or color changes
/// the hash even when the chunk id does not). Anything the builder does not read is left out on purpose: a
/// key that is too strict only misses (rebuilds); one that is too loose would reuse a stale plan, so when in
/// doubt the key errs to the side of missing.
#[derive(PartialEq, Eq)]
struct PlanCacheKey {
    tree_copy_number: u64,
    tree_structural_epoch: u64,
    tree_plan_state_hash: u64,
    list_content_hash: u64,
}

/// Hash the tree state `build_quad_plan` actually reads: the clip nodes' `clips_everything`/data kind and the
/// effect nodes' chain data (blend mode, filter/backdrop presence, opacity, mask emptiness), with the node
/// counts and chain parent links so a restructured tree (same copy number) misses too.
fn tree_plan_state_hash(tree: &VisualContextTree) -> u64 {
    let mut hasher = fast_hasher();
    hasher.write_u64(tree.structural_epoch);
    // The copy without the compositor's animation samples: sampling gives the tree a fresh copy number every
    // frame, but the builder reads none of the sampled values that are not also covered by the effect-node hashing
    // below (transforms live in spatial nodes and are applied at draw time; a sampled effect opacity/filter/
    // backdrop/mask state that the builder would read is hashed here from the sampled tree's own effect nodes).
    // Using `copy.number()` made the cache miss on every frame of a transform animation (cssanim?n=600: the plan
    // was rebuilt 60 times a second).
    hasher.write_u64(tree.copy_without_animation_samples());
    hasher.write_u64(tree.clip_nodes.len() as u64);
    for clip_node in &tree.clip_nodes {
        hasher.write_u8(clip_node.clips_everything as u8);
        hasher.write_u8(match clip_node.data {
            crate::visual_context::ClipNodeData::Rect(_) => 1,
            crate::visual_context::ClipNodeData::Path(_) => 2,
            crate::visual_context::ClipNodeData::Dead => 3,
        });
    }
    hasher.write_u64(tree.effect_nodes.len() as u64);
    for effect_node in &tree.effect_nodes {
        hasher.write_u64(effect_node.parent.0 as u64);
        match &effect_node.data {
            crate::visual_context::EffectNodeData::Effects(effects) => {
                hasher.write_u8(1);
                hasher.write_u8(effects.blend_mode as u8);
                hasher.write_u8(effects.filter.is_some() as u8);
                hasher.write_u8(effects.backdrop_filter.is_some() as u8);
                hasher.write_u64(effects.opacity.to_bits() as u64);
            }
            crate::visual_context::EffectNodeData::Mask(mask) => {
                hasher.write_u8(2);
                hasher.write_u8(mask.rect.is_empty() as u8);
            }
            crate::visual_context::EffectNodeData::BackgroundColorAnimation => hasher.write_u8(3),
            crate::visual_context::EffectNodeData::Dead => hasher.write_u8(4),
        }
    }
    hasher.finish()
}

/// Hash everything `build_quad_plan` reads from the list: the chunks in paint order (id and every record's
/// bytes, so a changed rect or color changes the hash even when the chunk id does not) and the run count.
/// The display list is immutable once built, so the storage caches this hash (`quad_plan_content_hash`): a
/// cached plan's per-frame lookup must not rehash every record of a 600-run list.
pub(crate) fn list_content_hash(display_list: &DisplayListStorage) -> u64 {
    let mut hasher = fast_hasher();
    hasher.write_u64(display_list.chunks().len() as u64);
    for chunk in display_list.chunks() {
        hasher.write_u64(chunk.id.0[0]);
        hasher.write_u64(chunk.id.0[1]);
        let records = chunk.records();
        hasher.write_u64(records.len() as u64);
        hasher.write(records);
        for run in chunk.runs() {
            hasher.write_u32(run.offset);
            hasher.write_u32(run.size);
            hasher.write_u64(run.context.spatial.0 as u64);
            hasher.write_u64(run.context.effect.0 as u64);
            hasher.write_u64(run.context.clip.0 as u64);
            hasher.write_i32(run.ink_bounds.x);
            hasher.write_i32(run.ink_bounds.y);
            hasher.write_i32(run.ink_bounds.width);
            hasher.write_i32(run.ink_bounds.height);
            hasher.write_u8(run.has_compositor_metadata as u8);
        }
    }
    hasher.write_u64(display_list.runs().count() as u64);
    hasher.finish()
}

fn plan_cache_key(tree: &VisualContextTree, display_list: &DisplayListStorage) -> PlanCacheKey {
    PlanCacheKey {
        // See `tree_plan_state_hash`: the number of the copy without the animation samples changes only when the
        // main thread publishes a tree or the compositor writes to it other than by sampling animations. A plan
        // holds no sampled value, so it is reused for every sample of the same tree (the per-frame draw applies
        // the sampled transforms itself).
        tree_copy_number: tree.copy_without_animation_samples(),
        tree_structural_epoch: tree.structural_epoch,
        tree_plan_state_hash: tree_plan_state_hash(tree),
        list_content_hash: display_list.quad_plan_content_hash(),
    }
}

static CACHED_PLAN: std::sync::Mutex<Option<(PlanCacheKey, Arc<QuadPlan>)>> = std::sync::Mutex::new(None);

// Diag counters for the plan cache (read by QUADPLAN-CACHE in the compositor's draw step when gpu-diag is on).
// `build_nanos` is the total time spent in `build_quad_plan` on cache misses; hits are expected to dominate on a
// list whose only per-frame changes are compositor-driven animation samples.
static PLAN_CACHE_HITS: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
static PLAN_CACHE_MISSES: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
static PLAN_BUILD_NANOS: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

/// `(hits, misses, total_build_nanos)`: how often `quad_plan_for` reused the cached plan and what rebuilding cost.
pub fn quad_plan_cache_stats() -> (u64, u64, u64) {
    use std::sync::atomic::Ordering;
    (
        PLAN_CACHE_HITS.load(Ordering::Relaxed),
        PLAN_CACHE_MISSES.load(Ordering::Relaxed),
        PLAN_BUILD_NANOS.load(Ordering::Relaxed),
    )
}

/// Clears the plan cache counters (diag).
pub fn reset_quad_plan_cache_stats() {
    use std::sync::atomic::Ordering;
    PLAN_CACHE_HITS.store(0, Ordering::Relaxed);
    PLAN_CACHE_MISSES.store(0, Ordering::Relaxed);
    PLAN_BUILD_NANOS.store(0, Ordering::Relaxed);
}

fn command_reject_reason(command_type: DisplayListCommandType) -> &'static str {
    match command_type {
        DisplayListCommandType::DrawScaledDecodedImageFrame => "draw-scaled-image",
        DisplayListCommandType::DrawRepeatedDecodedImageFrame => "draw-repeated-image",
        DisplayListCommandType::DrawRepeatedTile => "draw-repeated-tile",
        DisplayListCommandType::DrawTiledDecodedImageFrame => "draw-tiled-image",
        DisplayListCommandType::FillPath => "fill-path",
        DisplayListCommandType::StrokePath => "stroke-path",
        DisplayListCommandType::PaintLinearGradient => "linear-gradient",
        DisplayListCommandType::PaintRadialGradient => "radial-gradient",
        DisplayListCommandType::PaintConicGradient => "conic-gradient",
        DisplayListCommandType::PaintOuterBoxShadow => "outer-box-shadow",
        DisplayListCommandType::PaintInnerBoxShadow => "inner-box-shadow",
        DisplayListCommandType::PaintPathBoxShadow => "path-box-shadow",
        DisplayListCommandType::PaintTextShadow => "text-shadow",
        DisplayListCommandType::DrawRect => "draw-rect",
        DisplayListCommandType::DrawEllipse => "draw-ellipse",
        DisplayListCommandType::DrawLine => "draw-line",
        DisplayListCommandType::DrawGlyphRun => "draw-glyph-run",
        DisplayListCommandType::FillRoundedRectRing => "fill-rounded-ring",
        DisplayListCommandType::DeclareMaskContent => "declare-mask",
        DisplayListCommandType::PaintScrollBar => "paint-scrollbar",
        DisplayListCommandType::Canvas2DFillPath => "canvas2d-fill-path",
        DisplayListCommandType::Canvas2DStrokePath => "canvas2d-stroke-path",
        DisplayListCommandType::Canvas2DDrawGlyphRuns => "canvas2d-glyph-runs",
        DisplayListCommandType::Canvas2DClearRect => "canvas2d-clear",
        DisplayListCommandType::Canvas2DDrawImageFrame => "canvas2d-draw-image",
        DisplayListCommandType::Canvas2DSetTransform => "canvas2d-set-transform",
        DisplayListCommandType::Canvas2DSave => "canvas2d-save",
        DisplayListCommandType::Canvas2DRestore => "canvas2d-restore",
        DisplayListCommandType::Canvas2DClipPath => "canvas2d-clip-path",
        DisplayListCommandType::Canvas2DReset => "canvas2d-reset",
        DisplayListCommandType::Canvas2DClearCanvas => "canvas2d-clear-canvas",
        DisplayListCommandType::Canvas2DPutImageFrame => "canvas2d-put-image",
        DisplayListCommandType::DrawCanvas | DisplayListCommandType::Canvas2DDrawCanvas => "draw-canvas",
        DisplayListCommandType::DrawVideoFrame | DisplayListCommandType::Canvas2DDrawVideoFrame => "draw-video-frame",
        DisplayListCommandType::DrawCompositedContext => "draw-composited-context",
        DisplayListCommandType::DrawIsolatedGroup => "draw-isolated-group",
        DisplayListCommandType::PaintVectorImage => "paint-vector-image",
        DisplayListCommandType::BackdropFilterRegion => "backdrop-filter",
        DisplayListCommandType::FillRect => "fill-rect",
        DisplayListCommandType::FillRectWithRoundedCorners => "fill-rounded",
        DisplayListCommandType::PaintCaret => "paint-caret",
        _ => "other-command",
    }
}

/// Command types that the hybrid plan cannot replay inside the store paint session (live content, isolated
/// groups, backdrop filters, vector images, canvas draws): a run carrying one keeps the whole frame on the old
/// tiled replay path, as before.
///
/// DrawCompositedContext is NOT here: the run carrying it is a per-run reject (command_reject_reason, "draw-composited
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

fn build_quad_plan(tree: &VisualContextTree, display_list: &DisplayListStorage) -> Result<QuadPlan, &'static str> {
    // Clips: only the root viewport clip is allowed anywhere; any nested/path clip rejects the plan.
    for clip in tree.clip_nodes.iter() {
        // A clip that intersects to nothing hides its whole subtree; its runs are skipped in the run loop below.
        // Do not reject the whole frame for it: real pages carry such clips (habr: every frame was rejected here).
        if clip.data.clips_everything() {
            continue;
        }
        // Nested and non-rect clips are no longer a whole-frame reject: the run loop below rejects exactly the runs
        // that draw under such a clip (run-clip-nested / run-clip-not-rect) and replays them through the old path,
        // which sets up the clip context. Runs whose clip is none or the single root Rect clip stay quads.
        // (Real pages ? habr ? carry nested clips on every frame; the tree-level reject kept hybrid from ever
        // applying there.)
    }
    let mut quads = Vec::new();
    let mut rejected = Vec::new();
    let mut raster_runs = 0usize;
    let mut raster_multi_runs = 0usize;
    let mut raster_multi_accepted = 0usize;
    // Glyph runs are cached as rasters keyed by the whole payload: cap the number cached per frame and the total
    // payload, rejecting (replaying) the run that would exceed them instead of aborting the whole plan.
    let mut _accepted_glyph_runs: usize = 0;
    let mut accepted_glyph_payload_bytes: usize = 0;
    const MAX_GLYPH_RUNS: usize = 128;
    const MAX_GLYPH_PAYLOAD_BYTES: usize = 16 * 1024 * 1024;
    for (run_index, run) in display_list.runs().enumerate() {
        let context = run.context;
        // Runs under a clip that clips everything are hidden: neither quads nor a replay for them (old path culls them).
        if !context.clip.is_none() && tree.clip_nodes[context.clip.0 as usize].data.clips_everything() {
            continue;
        }
        let mut run_accepted = true;
        let mut run_reason: &'static str = "non-fill-command";
        let mut hard_reject: Option<&'static str> = None;
        let mut run_glyph_count: usize = 0;
        let mut run_glyph_payload: usize = 0;
        if !context.clip.is_none() {
            let clip_node = &tree.clip_nodes[context.clip.0 as usize];
            if !clip_node.parent.is_none() {
                run_reason = "run-clip-nested";
            } else if !matches!(clip_node.data, crate::visual_context::ClipNodeData::Rect(_)) {
                run_reason = "run-clip-not-rect";
            } else {
                run_reason = "";
            }
            if !run_reason.is_empty() {
                if run_reason == "run-clip-nested" {
                    RASTER_PLAN_REJECT_RUN_CLIP_NESTED.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                } else if run_reason == "run-clip-not-rect" {
                    RASTER_PLAN_REJECT_RUN_CLIP_NOT_RECT.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                }
                rejected.push(RejectedRun { run_index, reason: run_reason });
                continue;
            }
        }
        // Effect chain: Normal blend, no filter/backdrop/mask; opacity is folded into each fill's alpha at draw.
        let mut opacity: f32 = 1.0;
        let mut effect_ok = true;
        for effect in tree.effect_chain_from(context.effect) {
            let node = &tree.effect_nodes[effect.0 as usize];
            match &node.data {
                crate::visual_context::EffectNodeData::Effects(effects) => {
                    if effects.blend_mode != CompositingAndBlendingOperator::Normal {
                        run_reason = "effect-blend";
                        effect_ok = false;
                        break;
                    }
                    if effects.filter.is_some() {
                        run_reason = "effect-filter";
                        effect_ok = false;
                        break;
                    }
                    if effects.backdrop_filter.is_some() {
                        run_reason = "effect-backdrop";
                        effect_ok = false;
                        break;
                    }
                    opacity *= effects.opacity;
                }
                crate::visual_context::EffectNodeData::Mask(_)
                | crate::visual_context::EffectNodeData::BackgroundColorAnimation
                | crate::visual_context::EffectNodeData::Dead => {
                    run_reason = "effect-mask-or-dead";
                    effect_ok = false;
                    break;
                }
            }
        }
        if !effect_ok {
            rejected.push(RejectedRun { run_index, reason: run_reason });
            continue;
        }
        let span = display_list.span_of_run(run_index);
        let raster_candidate = classify_raster_run(display_list, span, opacity);
        raster_runs += 1;
        if raster_candidate.as_ref().is_some_and(|c| c.multi) {
            raster_multi_runs += 1;
        }
        let mut valid = true;
        for (chunk_index, begin, end) in display_list.parts_of_span(span) {
            let chunk = display_list.chunk(chunk_index);
            for_each_command(&chunk.records()[begin as usize..end as usize], |header, _, payload| {
                if !valid {
                    return;
                }
                if header.command_type == DisplayListCommandType::DrawGlyphRun {
                    // Small text runs (the HUD, short labels) are cached as a raster keyed by the whole payload, so a
                    // run that only changes once a second costs one raster and one blit per frame. Runs over the cap
                    // are replayed instead of aborting the whole plan.
                    let command = read_command::<DrawGlyphRun>(payload);
                    run_glyph_count += 1;
                    run_glyph_payload += payload.len();
                    // Fold the run opacity into the glyph-run color alpha BEFORE the key: the cached raster bakes the
                    // text color (incl. alpha), so the same run under another opacity must be a different content key.
                    // The draw loop then sees opacity 1.0 and passes the folded payload through to the cache.
                    let (glyph_payload, glyph_opacity) = if opacity < 1.0 && !payload.is_empty() {
                        let mut bytes = payload.to_vec();
                        // DrawGlyphRun.color is a Color(u32 ARGB) at field offset 60 in the repr(C) record.
                        const GLYPH_RUN_COLOR_OFFSET: usize = 60;
                        if bytes.len() >= GLYPH_RUN_COLOR_OFFSET + 4 {
                            let color = u32::from_ne_bytes(bytes[GLYPH_RUN_COLOR_OFFSET..GLYPH_RUN_COLOR_OFFSET + 4].try_into().unwrap());
                            let a = (((color >> 24) & 0xff) as f32 * opacity).round() as u32;
                            let folded = ((a & 0xff) << 24) | (color & 0x00ffffff);
                            bytes[GLYPH_RUN_COLOR_OFFSET..GLYPH_RUN_COLOR_OFFSET + 4].copy_from_slice(&folded.to_ne_bytes());
                        }
                        (bytes, 1.0)
                    } else {
                        (payload.to_vec(), opacity)
                    };
                    let rect = command.rect;
                    let size = IntSize { width: rect.width, height: rect.height };
                    if size.is_empty() || rect.is_empty() || size.width > 2048 || size.height > 2048 {
                        run_reason = "glyph-run-size";
                        valid = false;
                        return;
                    }
                    let mut hasher = fast_hasher();
                    hasher.write_u8(DisplayListCommandType::DrawGlyphRun as u8);
                    hasher.write(&glyph_payload);
                    let content_key = hasher.finish();
                    if content_key == 0 {
                        run_reason = "glyph-run-key";
                        valid = false;
                        return;
                    }
                    quads.push(QuadEntry {
                        content_key,
                        size,
                        rect,
                        color: command.color.0,
                        spatial: context.spatial,
                        opacity: glyph_opacity,
                        blend: CompositingAndBlendingOperator::Normal,
                        rounded: None,
                        glyph_run: Some(glyph_payload),
                        image: None,
                        raster_payload: None,
                        raster_origin: IntPoint { x: 0, y: 0 },
                        raster_command_type: DisplayListCommandType::DrawGlyphRun,
                        run_index,
                    });
                    return;
                }
                let (rect, color, rounded, blend) = match header.command_type {
                    DisplayListCommandType::FillRect => {
                        let command = read_command::<FillRect>(payload);
                        if command.background_color_animation_effect != EffectNodeIndex::NONE {
                            run_reason = "fill-anim-effect";
                            valid = false;
                            return;
                        }
                        if command.compositing_and_blending_operator != CompositingAndBlendingOperator::Normal {
                            run_reason = "fill-blend";
                            valid = false;
                            return;
                        }
                        (command.rect, command.color.0, None, command.compositing_and_blending_operator)
                    }
                    DisplayListCommandType::FillRectWithRoundedCorners => {
                        let command = read_command::<FillRectWithRoundedCorners>(payload);
                        if command.background_color_animation_effect != EffectNodeIndex::NONE {
                            run_reason = "fill-anim-effect";
                            valid = false;
                            return;
                        }
                        // Rounded fills are always painted SrcOver with the direct alpha folded in by the old path.
                        (command.rect, command.color.0, Some(command.corner_radii), CompositingAndBlendingOperator::Normal)
                    }
                    DisplayListCommandType::CompositorWheelHitTestTarget
                    | DisplayListCommandType::CompositorWheelHitTestTargetWithCornerRadii
                    | DisplayListCommandType::CompositorMainThreadWheelEventRegion
                    | DisplayListCommandType::CompositorBlockingWheelEventRegion
                    | DisplayListCommandType::CompositorNestedContextWheelRegion
                    | DisplayListCommandType::CompositorScrollbar => return,
                    DisplayListCommandType::DrawScaledDecodedImageFrame => {
                        let command = read_command::<DrawScaledDecodedImageFrame>(payload);
                        if command.compositing_and_blending_operator != CompositingAndBlendingOperator::Normal {
                            run_reason = "image-blend";
                            valid = false;
                            return;
                        }
                        if command.isolated_backdrop_color.has_value {
                            run_reason = "image-backdrop";
                            valid = false;
                            return;
                        }
                        let dst_rect = command.dst_rect;
                        let size = IntSize { width: dst_rect.width as i32, height: dst_rect.height as i32 };
                        let rect = enclosing_int_rect(dst_rect);
                        if size.is_empty() || rect.is_empty() {
                            run_reason = "image-size";
                            valid = false;
                            return;
                        }
                        quads.push(QuadEntry {
                            content_key: 0,
                            size,
                            rect,
                            color: 0,
                            spatial: context.spatial,
                            opacity,
                            blend: CompositingAndBlendingOperator::Normal,
                            rounded: None,
                            glyph_run: None,
                            image: Some(ImageQuad {
                                frame_id: command.frame_id,
                                src_rect: command.src_rect,
                                dst_rect,
                                scaling_mode: command.scaling_mode,
                                opacity,
                                apply_force_dark: command.apply_force_dark,
                            }),
                            raster_payload: None,
                            raster_origin: IntPoint { x: 0, y: 0 },
                            raster_command_type: DisplayListCommandType::DrawScaledDecodedImageFrame,
                            run_index,
                        });
                        return;
                    }
                    DisplayListCommandType::DrawRepeatedDecodedImageFrame => {
                        let command = read_command::<DrawRepeatedDecodedImageFrame>(payload);
                        if command.compositing_and_blending_operator != CompositingAndBlendingOperator::Normal {
                            run_reason = "image-blend";
                            valid = false;
                            return;
                        }
                        if command.isolated_backdrop_color.has_value {
                            run_reason = "image-backdrop";
                            valid = false;
                            return;
                        }
                        // A repeated/tiled image paints a pattern shader (or a recorded tile picture for
                        // DrawRepeatedTile / DrawTiledDecodedImageFrame); only a single non-repeated image is
                        // a plain rect blit the quad path draws directly.
                        if command.repeat.x || command.repeat.y {
                            run_reason = "image-repeat";
                            valid = false;
                            return;
                        }
                        let dst_rect = command.dst_rect.to_float();
                        let size = IntSize { width: dst_rect.width as i32, height: dst_rect.height as i32 };
                        let rect = enclosing_int_rect(dst_rect);
                        if size.is_empty() || rect.is_empty() {
                            run_reason = "image-size";
                            valid = false;
                            return;
                        }
                        quads.push(QuadEntry {
                            content_key: 0,
                            size,
                            rect,
                            color: 0,
                            spatial: context.spatial,
                            opacity,
                            blend: CompositingAndBlendingOperator::Normal,
                            rounded: None,
                            glyph_run: None,
                            image: Some(ImageQuad {
                                frame_id: command.frame_id,
                                src_rect: OptionalFloatRect::none(),
                                dst_rect,
                                scaling_mode: command.scaling_mode,
                                opacity,
                                apply_force_dark: command.apply_force_dark,
                            }),
                            raster_payload: None,
                            raster_origin: IntPoint { x: 0, y: 0 },
                            raster_command_type: DisplayListCommandType::DrawRepeatedDecodedImageFrame,
                            run_index,
                        });
                        return;
                    }
                    command_type => {
                        if command_is_hard_reject(command_type) {
                            hard_reject = Some(command_reject_reason(command_type));
                            run_reason = command_reject_reason(command_type);
                            valid = false;
                            return;
                        }
                        if raster_candidate.is_some() && command_is_raster_candidate(command_type) {
                            // The run's record is rasterized as part of the run's cached raster quad below (after
                            // the parts loop) instead of rejecting the run.
                            return;
                        }
                        run_reason = command_reject_reason(command_type);
                        valid = false;
                        return;
                    }
                };
                let size = IntSize {
                    width: rect.width,
                    height: rect.height,
                };
                if size.is_empty() || rect.is_empty() {
                    run_reason = "fill-size";
                    valid = false;
                    return;
                }
                // Fold the run's opacity into the fill's alpha BEFORE the key: the cached raster bakes the color
                // (incl. alpha), so the same color under another opacity must be a different content key. The draw
                // loop then sees opacity 1.0 and passes this folded color through.
                let color = if opacity < 1.0 {
                    let a = (((color >> 24) & 0xff) as f32 * opacity).round() as u32;
                    ((a & 0xff) << 24) | (color & 0x00ffffff)
                } else {
                    color
                };
                let mut hasher = fast_hasher();
                if let Some(corner_radii) = rounded {
                    hasher.write_u8(DisplayListCommandType::FillRectWithRoundedCorners as u8);
                    hasher.write_u32(color);
                    hasher.write_i32(rect.width);
                    hasher.write_i32(rect.height);
                    for corner in [corner_radii.top_left, corner_radii.top_right, corner_radii.bottom_right, corner_radii.bottom_left] {
                        hasher.write_i32(corner.horizontal_radius);
                        hasher.write_i32(corner.vertical_radius);
                    }
                } else {
                    hasher.write_u8(DisplayListCommandType::FillRect as u8);
                    hasher.write_u32(color);
                    hasher.write_i32(rect.width);
                    hasher.write_i32(rect.height);
                    hasher.write_u8(blend as u8);
                }
                let content_key = hasher.finish();
                if content_key == 0 {
                    run_reason = "fill-key";
                    valid = false;
                    return;
                }
                quads.push(QuadEntry {
                    content_key,
                    size,
                    rect,
                    color,
                    spatial: context.spatial,
                    opacity: 1.0,
                    blend,
                    rounded,
                    glyph_run: None,
                    image: None,
                    raster_payload: None,
                    raster_origin: IntPoint { x: 0, y: 0 },
                    raster_command_type: DisplayListCommandType::FillRect,
                    run_index,
                });
            });
            if let Some(reason) = hard_reject {
                return Err(reason);
            }
            if !valid {
                rejected.push(RejectedRun { run_index, reason: run_reason });
                break;
            }
        }
        if valid {
            if let Some(candidate) = raster_candidate {
                if candidate.size.is_empty() {
                    rejected.push(RejectedRun { run_index, reason: "raster-size" });
                } else {
                    let mut hasher = fast_hasher();
                    hasher.write_u8(candidate.command_type as u8);
                    hasher.write_u8(candidate.multi as u8);
                    hasher.write_i32(candidate.size.width);
                    hasher.write_i32(candidate.size.height);
                    hasher.write_usize(candidate.record_bytes.len());
                    hasher.write_u64(candidate.content_digest);
                    let content_key = hasher.finish();
                    if content_key == 0 {
                        rejected.push(RejectedRun { run_index, reason: "raster-key" });
                    } else {
                        if candidate.multi {
                            raster_multi_accepted += 1;
                        }
                        quads.push(QuadEntry {
                            content_key,
                            size: candidate.size,
                            rect: IntRect { x: candidate.origin.x, y: candidate.origin.y, width: candidate.size.width, height: candidate.size.height },
                            color: 0,
                            spatial: context.spatial,
                            opacity: candidate.opacity,
                            blend: CompositingAndBlendingOperator::Normal,
                            rounded: None,
                            glyph_run: None,
                            image: None,
                            raster_payload: Some(candidate.record_bytes),
                            raster_origin: candidate.origin,
                            raster_command_type: candidate.command_type,
                            run_index,
                        });
                    }
                }
            } else {
                // Glyph run caps: a run over the cap is replayed instead of aborting the whole plan.
                if run_glyph_count > MAX_GLYPH_RUNS
                    || accepted_glyph_payload_bytes.saturating_add(run_glyph_payload) > MAX_GLYPH_PAYLOAD_BYTES
                {
                    rejected.push(RejectedRun { run_index, reason: "glyph-run-cap" });
                    run_accepted = false;
                } else {
                    _accepted_glyph_runs += run_glyph_count;
                    accepted_glyph_payload_bytes += run_glyph_payload;
                }
            }
        }
        if !run_accepted {
            // The run's records were queued as quads above; drop them so it is replayed instead.
            quads.retain(|quad| quad.run_index != run_index);
        } else {
            // The run was already pushed to `rejected` inside the parts loop when a command rejected it.
        }
    }
    // Cache the per-plan work the draw loop would otherwise redo every frame: the run-to-quad mapping and the
    // opaque-big-fill candidates. Both are pure functions of the display list and the accepted quads, which is what
    // the plan cache key covers; transforms (which change per animation sample) are applied by the draw itself.
    let run_count = display_list.runs().count();
    let mut run_quad_starts = vec![0u32; run_count + 1];
    for quad in &quads {
        if quad.run_index < run_count {
            run_quad_starts[quad.run_index + 1] += 1;
        }
    }
    for run_index in 0..run_count {
        run_quad_starts[run_index + 1] += run_quad_starts[run_index];
    }
    let mut run_quad_indices = vec![0u32; quads.len()];
    {
        // Fill each run's range in quad order, exactly as the old per-frame `quad_indices_by_run[run].push(index)`.
        let mut next_slot = run_quad_starts[..run_count].to_vec();
        for (index, quad) in quads.iter().enumerate() {
            if quad.run_index < run_count {
                let slot = next_slot[quad.run_index] as usize;
                run_quad_indices[slot] = index as u32;
                next_slot[quad.run_index] += 1;
            }
        }
    }
    let opaque_big_fill_candidates: Vec<usize> = quads
        .iter()
        .enumerate()
        .filter(|(_, quad)| {
            quad.glyph_run.is_none()
                && quad.raster_payload.is_none()
                && quad.rounded.is_none()
                && ((quad.color >> 24) & 0xff) == 0xff
                && (quad.rect.width as i64 * quad.rect.height as i64) > 65_536
        })
        .map(|(index, _)| index)
        .collect();
    Ok(QuadPlan {
        quads,
        rejected,
        raster_runs,
        raster_multi_runs,
        raster_multi_accepted,
        run_count,
        run_quad_starts,
        run_quad_indices,
        opaque_big_fill_candidates,
        revision: 0,
    })
}

/// A run the builder is willing to rasterize as one cached content raster, with the data the painter needs:
/// the command type, the raw record bytes (absolute coordinates preserved; the painter replays them into an
/// origin-translated surface), the origin the record's geometry is translated by, and the origin-rastered size.
struct RasterCandidate {
    command_type: DisplayListCommandType,
    record_bytes: Vec<u8>,
    origin: IntPoint,
    size: IntSize,
    multi: bool,
    content_digest: u64,
    /// Effect-chain opacity product above the run (1.0 when none), clamped to 0..1 in classify_raster_run. The
    /// blit applies it as alpha; the cached raster stays full opacity so the content key is opacity-independent.
    opacity: f32,
}

/// Command kinds the raster quad path can cache as a single origin-rasterized run. These replay in place on the
/// old path and carry no live content, filters or clip dependence of their own; the run-level guards (the effect
/// chain, nested/path clips, single command, size and payload caps) decide which runs are safe to rasterize in
/// isolation.
fn command_is_raster_candidate(command_type: DisplayListCommandType) -> bool {
    matches!(
        command_type,
        DisplayListCommandType::FillPath
            | DisplayListCommandType::StrokePath
            | DisplayListCommandType::PaintLinearGradient
            | DisplayListCommandType::PaintRadialGradient
            | DisplayListCommandType::PaintConicGradient
            | DisplayListCommandType::FillRoundedRectRing
            | DisplayListCommandType::PaintOuterBoxShadow
            | DisplayListCommandType::PaintInnerBoxShadow
            | DisplayListCommandType::PaintPathBoxShadow
            | DisplayListCommandType::PaintTextShadow
            | DisplayListCommandType::DrawRect
            | DisplayListCommandType::DrawEllipse
            | DisplayListCommandType::DrawLine
    )
}

const MAX_RASTER_SIZE: i32 = 2048;
const MAX_RASTER_PAYLOAD_BYTES: usize = 64 * 1024;

/// Kill switch for the whole raster-quad path (094): false restores the pre-093b behaviour
/// (every raster-candidate run is rejected by classify_raster_run and replayed on the old path).
const RASTER_QUAD_ENABLED: bool = true;

/// Diag counters: why raster-candidate runs were not accepted by `classify_raster_run`.
/// Printed by the compositor (gated by gpu-diag) as RASTER-CLASSIFY every 30 frames.
pub const RASTER_CLASSIFY_REJECT_KINDS: usize = 13;
pub static RASTER_CLASSIFY_REJECTS: [std::sync::atomic::AtomicU64; RASTER_CLASSIFY_REJECT_KINDS] =
    [const { std::sync::atomic::AtomicU64::new(0) }; RASTER_CLASSIFY_REJECT_KINDS];
pub static RASTER_CLASSIFY_ACCEPTED: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
pub static RASTER_CLASSIFY_ACCEPTED_CLIPPED: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
/// How many multi-record raster runs were accepted at all (any multi-record run `classify_raster_run` returns).
/// This is the counter the RASTER-CLASSIFY `accepted_clip_multi` diag field prints: after the clip-raw fix most
/// shared-clip multi runs are accepted here with equal per-record raw clips (distinct_clips.len() == 1), so they no
/// longer fall into the differing-clip branch and need their own counter to show up as accepted multi runs.
pub static RASTER_CLASSIFY_ACCEPTED_MULTI: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
/// How many multi-record runs were accepted with differing per-record composed clip rects (effective clip = the
/// intersection of the rects). Any overlap is accepted, not only nested containment: every record's own clip
/// contains the intersection, the origin-sized raster surface clips each record's content to it, and the blit never
/// draws outside it. Content a record paints inside its own clip but outside the intersection is dropped (the
/// surface clips it); the ring-buffer samples flag such runs so a device run can confirm they are benign.
pub static RASTER_CLASSIFY_ACCEPTED_NESTED_CLIP: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
/// How many multi-record runs with differing per-record clips were accepted via the union fallback: the per-record
/// clip rects have an empty intersection (or at least one record carries no clip), so no single shared clip covers
/// the run. The surface is the union of the records' bounds and each record's own inline clip still confines that
/// record's replay inside the shared surface, so no record can paint into another record's clip region.
pub static RASTER_CLASSIFY_ACCEPTED_CLIP_MULTI_UNION: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

/// How many multi-record runs were rejected because the per-record composed clip rects do not overlap (empty
/// intersection): no shared surface clip can keep every record's content inside its own clip. Kept for history:
/// the empty-intersection case now takes the union fallback above, so this stays 0 unless the fallback is disabled.
pub static RASTER_CLASSIFY_REJECT_CLIP_MULTI_EMPTY: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

/// Per-reason reject counts for MULTI-RECORD raster runs only (same kind indices as `RASTER_CLASSIFY_REJECTS`).
/// `classify_raster_run` only knows a run is multi-record after its second record is seen; a first-record abort of
/// a run that never reaches two records is counted in `RASTER_CLASSIFY_REJECTS` only.
pub static RASTER_CLASSIFY_REJECTS_MULTI: [std::sync::atomic::AtomicU64; RASTER_CLASSIFY_REJECT_KINDS] =
    [const { std::sync::atomic::AtomicU64::new(0) }; RASTER_CLASSIFY_REJECT_KINDS];

/// How many raster-candidate runs were rejected at the tree level for a nested clip node (`run-clip-nested`) or a
/// non-rect clip node (`run-clip-not-rect`) before `classify_raster_run` ever ran.
pub static RASTER_PLAN_REJECT_RUN_CLIP_NESTED: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
pub static RASTER_PLAN_REJECT_RUN_CLIP_NOT_RECT: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);

/// Ring buffer of the last differing-clip multi runs: each entry is
/// "clipmulti[reason] note: types=... rects=... clips=..." with the composed per-record clip rects (the inline clip
/// narrowed to that record's command bounding rect) - the reason the per-record clips differ in the first place.
static RASTER_CLASSIFY_CLIP_MULTI_SAMPLES: std::sync::Mutex<std::collections::VecDeque<String>> =
    std::sync::Mutex::new(std::collections::VecDeque::new());

/// Ring buffer of the last rejected multi-record runs: each entry is
/// "clipmulti-rej[kind] note: types=... rects=... clips=..." with the same per-record clip rects.
static RASTER_CLASSIFY_CLIP_MULTI_REJECT_SAMPLES: std::sync::Mutex<std::collections::VecDeque<String>> =
    std::sync::Mutex::new(std::collections::VecDeque::new());

const RASTER_CLASSIFY_CLIP_MULTI_SAMPLE_LIMIT: usize = 24;
const RASTER_CLASSIFY_CLIP_MULTI_SAMPLE_TRUNCATE: usize = 380;

fn raster_classify_clip_multi_line(reason: &str, note: &str, pending: &[(DisplayListCommandType, IntRect, Option<FloatRect>)]) -> String {
    let types: String = pending.iter().map(|p| format!("{:?}/", p.0)).collect();
    let rects: String = pending.iter().map(|p| format!("[{},{},{},{}]", p.1.x, p.1.y, p.1.width, p.1.height)).collect();
    let clips: String = pending.iter().map(|p| match p.2 { Some(c) => format!("({},{},{},{})", c.x, c.y, c.width, c.height), None => String::from("-") }).collect();
    let mut line = format!("clipmulti[{}] {}: types={} rects={} clips={}", reason, note, types, rects, clips);
    if line.len() > RASTER_CLASSIFY_CLIP_MULTI_SAMPLE_TRUNCATE {
        line.truncate(RASTER_CLASSIFY_CLIP_MULTI_SAMPLE_TRUNCATE);
        line.push_str("...");
    }
    line
}

fn raster_classify_push_clip_multi_sample(reason: &str, pending: &[(DisplayListCommandType, IntRect, Option<FloatRect>)]) {
    let line = raster_classify_clip_multi_line(reason, "sample", pending);
    let mut samples = match RASTER_CLASSIFY_CLIP_MULTI_SAMPLES.lock() {
        Ok(samples) => samples,
        Err(_) => return,
    };
    samples.push_back(line);
    while samples.len() > RASTER_CLASSIFY_CLIP_MULTI_SAMPLE_LIMIT {
        samples.pop_front();
    }
}

fn raster_classify_push_clip_multi_reject_sample(kind: usize, pending: &[(DisplayListCommandType, IntRect, Option<FloatRect>)]) {
    let line = raster_classify_clip_multi_line(&format!("rej{}", kind), "reject", pending);
    let mut samples = match RASTER_CLASSIFY_CLIP_MULTI_REJECT_SAMPLES.lock() {
        Ok(samples) => samples,
        Err(_) => return,
    };
    samples.push_back(line);
    while samples.len() > RASTER_CLASSIFY_CLIP_MULTI_SAMPLE_LIMIT {
        samples.pop_front();
    }
}

fn raster_classify_multi_reject(kind: usize) {
    RASTER_CLASSIFY_REJECTS_MULTI[kind].fetch_add(1, std::sync::atomic::Ordering::Relaxed);
}

/// Drain-peek of the last differing-clip multi-run samples (appended to the RASTER-CLASSIFY diag line).
pub fn raster_classify_clip_multi_diag() -> String {
    match RASTER_CLASSIFY_CLIP_MULTI_SAMPLES.lock() {
        Ok(samples) => if samples.is_empty() { String::new() } else { samples.iter().cloned().collect::<Vec<_>>().join(" | ") },
        Err(_) => String::from("clipmulti-samples-poisoned"),
    }
}

/// Drain-peek of the last multi-record-run reject samples (appended to the RASTER-CLASSIFY diag line).
pub fn raster_classify_clip_multi_reject_diag() -> String {
    match RASTER_CLASSIFY_CLIP_MULTI_REJECT_SAMPLES.lock() {
        Ok(samples) => if samples.is_empty() { String::new() } else { samples.iter().cloned().collect::<Vec<_>>().join(" | ") },
        Err(_) => String::from("clipmulti-rej-samples-poisoned"),
    }
}

/// How many differing-clip multi runs were rejected for an empty clip intersection (RASTER-CLASSIFY diag line).
pub fn raster_classify_reject_clip_multi_empty() -> u64 {
    RASTER_CLASSIFY_REJECT_CLIP_MULTI_EMPTY.load(std::sync::atomic::Ordering::Relaxed)
}

/// How many differing-clip multi runs were accepted via the union fallback (RASTER-CLASSIFY diag line).
pub fn raster_classify_accept_clip_multi_union() -> u64 {
    RASTER_CLASSIFY_ACCEPTED_CLIP_MULTI_UNION.load(std::sync::atomic::Ordering::Relaxed)
}

pub fn raster_classify_rejects_multi() -> [u64; RASTER_CLASSIFY_REJECT_KINDS] {
    use std::sync::atomic::Ordering;
    let mut counts = [0u64; RASTER_CLASSIFY_REJECT_KINDS];
    for (i, slot) in RASTER_CLASSIFY_REJECTS_MULTI.iter().enumerate() {
        counts[i] = slot.load(Ordering::Relaxed);
    }
    counts
}

pub fn raster_classify_reject_run_clip_nested() -> u64 {
    RASTER_PLAN_REJECT_RUN_CLIP_NESTED.load(std::sync::atomic::Ordering::Relaxed)
}

pub fn raster_classify_reject_run_clip_not_rect() -> u64 {
    RASTER_PLAN_REJECT_RUN_CLIP_NOT_RECT.load(std::sync::atomic::Ordering::Relaxed)
}

/// Snapshot of (reject counts, accepted, accepted with an inline rect clip, accepted multi-record runs,
/// accepted multi-record runs with differing per-record clips accepted via a non-empty clip intersection,
/// accepted multi-record runs accepted via the union fallback, multi-run reject counts).
/// Reasons: 0 opacity, 1 not-candidate-type, 2 inline-clip (aggregate), 3 inline-transform, 4 bbox-none,
/// 5 rect-empty-or-too-big, 6 record-bounds, 7 total-bytes/size/digest, 8 clip-rounded-or-other-kind, 9 clip-path,
/// 10 retired (was clip-own-space; upstream removed cross-space inline clips), 11 clip-difference-mode,
/// 12 clip-multi-differing (the union fallback now accepts the empty-intersection case; overlapping-not-nested
/// no longer rejects).
pub fn raster_classify_snapshot() -> ([u64; RASTER_CLASSIFY_REJECT_KINDS], u64, u64, u64, u64, u64, [u64; RASTER_CLASSIFY_REJECT_KINDS]) {
    use std::sync::atomic::Ordering;
    let mut counts = [0u64; RASTER_CLASSIFY_REJECT_KINDS];
    for (i, slot) in RASTER_CLASSIFY_REJECTS.iter().enumerate() {
        counts[i] = slot.load(Ordering::Relaxed);
    }
    let mut multi_counts = [0u64; RASTER_CLASSIFY_REJECT_KINDS];
    for (i, slot) in RASTER_CLASSIFY_REJECTS_MULTI.iter().enumerate() {
        multi_counts[i] = slot.load(Ordering::Relaxed);
    }
    (counts, RASTER_CLASSIFY_ACCEPTED.load(Ordering::Relaxed), RASTER_CLASSIFY_ACCEPTED_CLIPPED.load(Ordering::Relaxed),
        RASTER_CLASSIFY_ACCEPTED_MULTI.load(Ordering::Relaxed), RASTER_CLASSIFY_ACCEPTED_NESTED_CLIP.load(Ordering::Relaxed),
        RASTER_CLASSIFY_ACCEPTED_CLIP_MULTI_UNION.load(Ordering::Relaxed), multi_counts)
}
fn raster_classify_reject(kind: usize) {
    RASTER_CLASSIFY_REJECTS[kind].fetch_add(1, std::sync::atomic::Ordering::Relaxed);
}

/// Feeds the bits of an f32 to the hasher (Hasher has no write_f32).
fn hash_f32(hasher: &mut impl Hasher, value: f32) {
    hasher.write_u32(value.to_bits());
}

/// A position-independent content digest of a raster candidate's record bytes: the command's colors, stops,
/// radii, widths, path verbs, translated points... everything that changes the pixels except the position the
/// record draws at (the run matrix carries the translation, so scrolling must not churn the key). 0 when the
/// record is not one the raster path accepts or the bytes do not decode.
fn raster_content_digest(command_type: DisplayListCommandType, payload: &[u8], origin: IntPoint) -> u64 {
    let mut hasher = fast_hasher();
    hasher.write_u8(command_type as u8);
    hasher.write_usize(payload.len());
    if !command_is_raster_candidate(command_type) {
        return 0;
    }
    let ok = match command_type {
        DisplayListCommandType::FillPath => {
            let command = read_command::<FillPath>(payload);
            hasher.write_u8(command.paint_kind as u8);
            hasher.write_u32(command.color.0);
            hasher.write_u8(command.paint_style.paint_style_type as u8);
            hasher.write_u8(command.winding_rule as u8);
            hasher.write_u8(command.should_anti_alias as u8);
            hash_f32(&mut hasher, command.opacity);
            hasher.write_i32(command.path_bounding_rect.width.ceil() as i32);
            hasher.write_i32(command.path_bounding_rect.height.ceil() as i32);
            hash_translated_path_bytes(&mut hasher, command.path_data, payload, origin);
            true
        }
        DisplayListCommandType::StrokePath => {
            let command = read_command::<StrokePath>(payload);
            hasher.write_u8(command.paint_kind as u8);
            hasher.write_u32(command.color.0);
            hasher.write_u8(command.paint_style.paint_style_type as u8);
            hasher.write_u8(command.cap_style as u8);
            hasher.write_u8(command.join_style as u8);
            hash_f32(&mut hasher, command.miter_limit);
            hash_f32(&mut hasher, command.dash_offset);
            hash_f32(&mut hasher, command.thickness);
            hasher.write_u8(command.should_anti_alias as u8);
            hash_f32(&mut hasher, command.opacity);
            hasher.write_i32(command.path_bounding_rect.width.ceil() as i32);
            hasher.write_i32(command.path_bounding_rect.height.ceil() as i32);
            hash_translated_path_bytes(&mut hasher, command.path_data, payload, origin);
            hash_span_bytes(&mut hasher, command.dash_array, payload);
            true
        }
        DisplayListCommandType::PaintLinearGradient => {
            let command = read_command::<PaintLinearGradient>(payload);
            hasher.write_i32(command.gradient_rect.width);
            hasher.write_i32(command.gradient_rect.height);
            hash_f32(&mut hasher, command.gradient_angle);
            hash_f32(&mut hasher, command.first_stop_position);
            hash_f32(&mut hasher, command.repeat_length);
            hasher.write_u8(command.interpolation_method.interpolation_type as u8);
            hasher.write_u8(command.interpolation_method.rectangular_color_space as u8);
            hasher.write_u8(command.interpolation_method.polar_color_space as u8);
            hasher.write_u8(command.interpolation_method.hue_interpolation_method as u8);
            hasher.write_u8(command.compositing_and_blending_operator as u8);
            hash_span_bytes(&mut hasher, command.color_stops.colors, payload);
            hash_span_bytes(&mut hasher, command.color_stops.positions, payload);
            true
        }
        DisplayListCommandType::PaintRadialGradient => {
            let command = read_command::<PaintRadialGradient>(payload);
            hasher.write_i32(command.rect.width);
            hasher.write_i32(command.rect.height);
            hasher.write_i32(command.center.x - origin.x);
            hasher.write_i32(command.center.y - origin.y);
            hasher.write_i32(command.size.width);
            hasher.write_i32(command.size.height);
            hasher.write_u8(command.interpolation_method.interpolation_type as u8);
            hasher.write_u8(command.interpolation_method.rectangular_color_space as u8);
            hasher.write_u8(command.interpolation_method.polar_color_space as u8);
            hasher.write_u8(command.interpolation_method.hue_interpolation_method as u8);
            hasher.write_u8(command.compositing_and_blending_operator as u8);
            hash_span_bytes(&mut hasher, command.color_stops.colors, payload);
            hash_span_bytes(&mut hasher, command.color_stops.positions, payload);
            true
        }
        DisplayListCommandType::PaintConicGradient => {
            let command = read_command::<PaintConicGradient>(payload);
            hasher.write_i32(command.rect.width);
            hasher.write_i32(command.rect.height);
            hash_f32(&mut hasher, command.start_angle);
            hash_f32(&mut hasher, command.first_stop_position);
            hash_f32(&mut hasher, command.repeat_length);
            hasher.write_u8(command.interpolation_method.interpolation_type as u8);
            hasher.write_u8(command.interpolation_method.rectangular_color_space as u8);
            hasher.write_u8(command.interpolation_method.polar_color_space as u8);
            hasher.write_u8(command.interpolation_method.hue_interpolation_method as u8);
            hasher.write_u8(command.compositing_and_blending_operator as u8);
            hasher.write_i32(command.position.x - origin.x);
            hasher.write_i32(command.position.y - origin.y);
            hash_span_bytes(&mut hasher, command.color_stops.colors, payload);
            hash_span_bytes(&mut hasher, command.color_stops.positions, payload);
            true
        }
        DisplayListCommandType::FillRoundedRectRing => {
            let command = read_command::<FillRoundedRectRing>(payload);
            write_translated_int_rect(&mut hasher, command.rect, origin);
            for corner in [command.corner_radii.top_left, command.corner_radii.top_right, command.corner_radii.bottom_right, command.corner_radii.bottom_left] {
                hasher.write_i32(corner.horizontal_radius);
                hasher.write_i32(corner.vertical_radius);
            }
            hasher.write_i32(command.top_width);
            hasher.write_i32(command.right_width);
            hasher.write_i32(command.bottom_width);
            hasher.write_i32(command.left_width);
            hasher.write_u32(command.color.0);
            true
        }
        DisplayListCommandType::PaintInnerBoxShadow => {
            let command = read_command::<PaintInnerBoxShadow>(payload);
            hasher.write_u32(command.color.0);
            hasher.write_i32(command.blur_radius);
            write_translated_int_rect(&mut hasher, command.device_content_rect, origin);
            write_translated_corner_radii(&mut hasher, command.content_corner_radii);
            write_translated_int_rect(&mut hasher, command.outer_shadow_rect, origin);
            write_translated_corner_radii(&mut hasher, command.inner_shadow_corner_radii);
            true
        }
        DisplayListCommandType::PaintOuterBoxShadow => {
            let command = read_command::<PaintOuterBoxShadow>(payload);
            hasher.write_u32(command.color.0);
            hasher.write_i32(command.blur_radius);
            write_translated_int_rect(&mut hasher, command.device_content_rect, origin);
            write_translated_corner_radii(&mut hasher, command.content_corner_radii);
            write_translated_int_rect(&mut hasher, command.shadow_rect, origin);
            write_translated_corner_radii(&mut hasher, command.shadow_corner_radii);
            true
        }
        DisplayListCommandType::PaintPathBoxShadow => {
            let command = read_command::<PaintPathBoxShadow>(payload);
            hasher.write_u32(command.color.0);
            hasher.write_i32(command.blur_radius);
            hash_f32(&mut hasher, command.spread_distance);
            hash_f32(&mut hasher, command.offset.x - origin.x as f32);
            hash_f32(&mut hasher, command.offset.y - origin.y as f32);
            hasher.write_i32(command.shape_path_bounding_rect.width.ceil() as i32);
            hasher.write_i32(command.shape_path_bounding_rect.height.ceil() as i32);
            hasher.write_i32(command.shape_path_bounding_rect.x.ceil() as i32 - origin.x);
            hasher.write_i32(command.shape_path_bounding_rect.y.ceil() as i32 - origin.y);
            hash_translated_path_bytes(&mut hasher, command.shape_path_data, payload, origin);
            hash_translated_path_bytes(&mut hasher, command.spread_shadow_shape_path_data, payload, origin);
            hasher.write_u8(command.inner as u8);
            true
        }
        DisplayListCommandType::PaintTextShadow => {
            let command = read_command::<PaintTextShadow>(payload);
            hasher.write_u64(command.font_id.0);
            hash_span_bytes(&mut hasher, command.glyphs, payload);
            hash_span_bytes(&mut hasher, command.layers, payload);
            write_translated_int_rect(&mut hasher, command.shadows_bounding_rect, origin);
            write_translated_int_rect(&mut hasher, command.rect, origin);
            hash_f32(&mut hasher, command.translation.x - origin.x as f32);
            hash_f32(&mut hasher, command.translation.y - origin.y as f32);
            hash_f32(&mut hasher, command.scale);
            hasher.write_u8(command.orientation as u8);
            hasher.write_u8(command.font_smoothing);
            true
        }
        DisplayListCommandType::DrawRect => {
            let command = read_command::<DrawRect>(payload);
            write_translated_int_rect(&mut hasher, command.rect, origin);
            hasher.write_u32(command.color.0);
            hasher.write_u8(command.rough as u8);
            true
        }
        DisplayListCommandType::DrawEllipse => {
            let command = read_command::<DrawEllipse>(payload);
            write_translated_int_rect(&mut hasher, command.rect, origin);
            hasher.write_u32(command.color.0);
            hasher.write_i32(command.thickness);
            true
        }
        DisplayListCommandType::DrawLine => {
            let command = read_command::<DrawLine>(payload);
            hasher.write_i32(command.from.x - origin.x);
            hasher.write_i32(command.from.y - origin.y);
            hasher.write_i32(command.to.x - origin.x);
            hasher.write_i32(command.to.y - origin.y);
            hasher.write_u32(command.color.0);
            hasher.write_i32(command.thickness);
            hasher.write_u8(command.style as u8);
            hasher.write_u32(command.alternate_color.0);
            true
        }
        _ => false,
    };
    if !ok {
        return 0;
    }
    hasher.finish()
}

fn write_translated_int_rect(hasher: &mut impl Hasher, rect: IntRect, origin: IntPoint) {
    hasher.write_i32(rect.x - origin.x);
    hasher.write_i32(rect.y - origin.y);
    hasher.write_i32(rect.width);
    hasher.write_i32(rect.height);
}

fn write_translated_corner_radii(hasher: &mut impl Hasher, corner_radii: CornerRadii) {
    for corner in [corner_radii.top_left, corner_radii.top_right, corner_radii.bottom_right, corner_radii.bottom_left] {
        hasher.write_i32(corner.horizontal_radius);
        hasher.write_i32(corner.vertical_radius);
    }
}

/// The inline clips of a record classified for the raster path.
enum InlineClipRecord {
    /// The record carries no inline clips.
    None,
    /// Every inline clip is a plain rect clip (InlineClipKind::Rect, ClipMode::Intersect): the confining rect
    /// the record's bounds are already narrowed to (the clips intersected).
    Rect(FloatRect),
    /// A clip outside the plain-rect subset: Rejected(reason) with the reject kind (8 rounded/other non-path
    /// kind, 9 path, 11 difference mode). Reason 10 (own space) is retired: upstream removed cross-space inline
    /// clips, so every inline clip is recorded in the space of the command it applies to.
    Rejected(usize),
}

/// Whether a record's inline clips are all plain rect clips. The clips' bounds are intersected into the
/// record's bounding rect by command_bounding_rect_computed_from_payload, so the cached raster surface clips
/// the record to the clip rect exactly. Rounded-rect, path and difference clips still reject: the raster
/// surface cannot clip rounded corners or a path interior, and a difference clip subtracts rather than
/// intersects. There is no own-space case: upstream (commit 34aa319a6a4, "Remove cross-space inline clips")
/// builds clip nodes for those layers and follows them in the run's clip chain instead.
fn simple_inline_clip_rect(header: &DisplayListCommandHeader, payload: &[u8]) -> InlineClipRecord {
    if header.inline_clip_count == 0 {
        return InlineClipRecord::None;
    }
    let mut rect: Option<FloatRect> = None;
    for clip in inline_clips_of(header, payload) {
        if clip.kind != InlineClipKind::Rect {
            return InlineClipRecord::Rejected(if matches!(clip.kind, InlineClipKind::Path) { 9 } else { 8 });
        }
        if clip.mode != ClipMode::Intersect {
            return InlineClipRecord::Rejected(11);
        }
        let clip_rect = clip.clip_rect_or_path_device_bounds;
        rect = Some(match rect {
            Some(r) => {
                let x = r.x.max(clip_rect.x);
                let y = r.y.max(clip_rect.y);
                let x2 = (r.x + r.width).min(clip_rect.x + clip_rect.width);
                let y2 = (r.y + r.height).min(clip_rect.y + clip_rect.height);
                FloatRect { x, y, width: (x2 - x).max(0.0), height: (y2 - y).max(0.0) }
            }
            None => clip_rect,
        });
    }
    InlineClipRecord::Rect(rect.unwrap_or_default())
}

/// Whether `outer` contains `inner` (edges inclusive). A record carrying no inline clip is unbounded and is
/// treated as containing every rect at the call site (only `Some` clips reach this helper).
#[allow(dead_code)]
fn rect_contains_float(outer: FloatRect, inner: FloatRect) -> bool {
    outer.x <= inner.x
        && outer.y <= inner.y
        && outer.x + outer.width >= inner.x + inner.width
        && outer.y + outer.height >= inner.y + inner.height
}

/// The intersection of two confining clip rects (run space). Width/height are clamped to >= 0.
fn intersect_float_rect(a: FloatRect, b: FloatRect) -> FloatRect {
    let x = a.x.max(b.x);
    let y = a.y.max(b.y);
    let x2 = (a.x + a.width).min(b.x + b.width);
    let y2 = (a.y + a.height).min(b.y + b.height);
    FloatRect { x, y, width: (x2 - x).max(0.0), height: (y2 - y).max(0.0) }
}

fn hash_span_bytes(hasher: &mut impl Hasher, span: DisplayListDataSpan, payload: &[u8]) {
    if span.size == 0 {
        hasher.write_u8(0);
        return;
    }
    let start = span.offset as usize;
    let end = start + span.size as usize;
    if end <= payload.len() {
        hasher.write(&payload[start..end]);
    } else {
        hasher.write_u8(0xff);
    }
}

/// A plain rect inline clip (InlineClipKind::Rect, ClipMode::Intersect) is fine: the
/// clip's bounds are already intersected into the record's computed bounding rect (command_bounding_rect_computed_from_payload),
/// so the origin-sized raster surface clips the record's content to the clip rect exactly. Rounded, path and
/// difference clips still reject: rounded/path corners leak inside the clip bounds, and a difference clip subtracts
/// rather than intersects. Every inline clip is in the command's own space now (upstream removed cross-space inline
/// clips and follows the layers' clip nodes in the run's clip chain). A run of
/// several records is accepted when the composed per-record clip rects have a non-empty intersection (the usual case
/// is identical rects: a group's clip is recorded on every command in it). The shared origin-sized raster surface
/// clips every record to the intersection, so no record leaks into another record's clip region.
/// Walks the serialized path bytes (`path_data` within `payload`) and feeds the verbs and the points translated
/// by `origin` to the hasher, so two identical paths at different positions hash alike. Unknown encodings fall
/// back to hashing the raw bytes (correct, but position-dependent for that record).
fn hash_translated_path_bytes(hasher: &mut impl Hasher, path_data: DisplayListDataSpan, payload: &[u8], origin: IntPoint) {
    const PATH_HEADER_SIZE: usize = 16;
    if path_data.size == 0 {
        hasher.write_u8(0);
        return;
    }
    let start = path_data.offset as usize;
    let end = start + path_data.size as usize;
    if end > payload.len() || start > payload.len() {
        hasher.write_u8(0xff);
        return;
    }
    let bytes = &payload[start..end];
    if bytes.len() < PATH_HEADER_SIZE || bytes[0] != 1 || bytes[2] != 0 || bytes[3] != 0 {
        hasher.write(bytes);
        return;
    }
    let u32_count = |off: usize| u32::from_le_bytes(bytes[off..off + 4].try_into().unwrap()) as usize;
    let verb_count = u32_count(4);
    let point_count = u32_count(8);
    let conic_weight_count = u32_count(12);
    let verbs_end = PATH_HEADER_SIZE + verb_count.div_ceil(4) * 4;
    let points_start = verbs_end;
    let points_end = points_start + point_count * 8;
    let weights_start = points_end;
    let weights_end = weights_start + conic_weight_count * 4;
    if bytes.len() < weights_end {
        hasher.write(bytes);
        return;
    }
    hasher.write(&bytes[PATH_HEADER_SIZE..PATH_HEADER_SIZE + verb_count]);
    let dx = origin.x as f32;
    let dy = origin.y as f32;
    let mut point_bytes = bytes[points_start..points_end].to_vec();
    for pair in point_bytes.chunks_mut(8) {
        let mut x = f32::from_le_bytes(pair[..4].try_into().unwrap());
        let mut y = f32::from_le_bytes(pair[4..].try_into().unwrap());
        x -= dx;
        y -= dy;
        pair[..4].copy_from_slice(&x.to_le_bytes());
        pair[4..].copy_from_slice(&y.to_le_bytes());
    }
    hasher.write(&point_bytes);
    hasher.write(&bytes[weights_start..weights_end]);
}

/// Whether a run's drawing records are all raster candidates with safe inline state - inline clips are accepted
/// only for the plain-rect subset the cached raster already clips to (any other clip, and any inline transform,
/// still reject; counters 2/8-12 say why), small enough for the content cache, and opacity already 1 (v1 keeps
/// effect-chain opacity on the old path). A run may carry several records
/// (a gradient run holds its Paint command and the FillPath that fills the shape with the gradient; a rounded ring
/// or inner box shadow run holds its ring/shadow record); the whole run is rasterized as one cached raster quad,
/// replaying every record into the origin-sized surface.
fn classify_raster_run(
    display_list: &DisplayListStorage,
    span: ListSpan,
    opacity: f32,
) -> Option<RasterCandidate> {
    let opacity = if opacity < 0.0 { 0.0 } else if opacity > 1.0 { 1.0 } else { opacity };
    if opacity.is_nan() || opacity <= 0.004 {
        raster_classify_reject(0);
        return None;
    }
    if !RASTER_QUAD_ENABLED {
        return None;
    }
    struct PendingRecord {
        command_type: DisplayListCommandType,
        record_bytes: Vec<u8>,
        rect: IntRect,
        /// The confining inline clip rect (run space) folded into `rect` when every inline clip of the record is a
        /// plain rect clip in the command's own space; `None` when the record carries no inline clips.
        clip: Option<FloatRect>,
    }
    // Compositor metadata records (hit-test targets, scrollbars) draw nothing; dropping them from the raster
    // payload cannot change the pixels, and they are not raster kinds the painter cache accepts.
    fn record_is_run_metadata(command_type: DisplayListCommandType) -> bool {
        command_type.is_compositor_metadata()
    }

    let mut pending: Vec<PendingRecord> = Vec::new();
    let mut aborted_kind: Option<usize> = None;
    let mut records_seen: usize = 0;
    let mut pending_clips: Vec<(DisplayListCommandType, IntRect, Option<FloatRect>)> = Vec::new();
    for (chunk_index, begin, end) in display_list.parts_of_span(span) {
        let chunk = display_list.chunk(chunk_index);
        let records = &chunk.records()[begin as usize..end as usize];
        for_each_command(records, |header, offset, payload| {
            if record_is_run_metadata(header.command_type) {
                return;
            }
            records_seen += 1;
            if !command_is_raster_candidate(header.command_type) {
                raster_classify_reject(1);
                aborted_kind = Some(1);
                return;
            }
            let clip = match simple_inline_clip_rect(header, payload) {
                InlineClipRecord::None => None,
                InlineClipRecord::Rect(rect) => Some(rect),
                InlineClipRecord::Rejected(reason) => {
                    // Keep the aggregate inline-clip reject counter (2) and say why in its own counter.
                    raster_classify_reject(2);
                    raster_classify_reject(reason);
                    aborted_kind = Some(reason);
                    return;
                }
            };
            if header.has_inline_transform {
                raster_classify_reject(3);
                aborted_kind = Some(3);
                return;
            }
            let Some(rect) = command_bounding_rect_computed_from_payload(header.command_type, payload) else {
                raster_classify_reject(4);
                aborted_kind = Some(4);
                return;
            };
            if rect.is_empty() || rect.width > MAX_RASTER_SIZE || rect.height > MAX_RASTER_SIZE {
                raster_classify_reject(5);
                aborted_kind = Some(5);
                return;
            }
            let record_end = offset + HEADER_SIZE + payload.len();
            if record_end > records.len() {
                raster_classify_reject(6);
                aborted_kind = Some(6);
                return;
            }
            let record_bytes = records[offset..record_end].to_vec();
            pending.push(PendingRecord { command_type: header.command_type, record_bytes, rect, clip });
            pending_clips.push((header.command_type, rect, clip));
        });
        if aborted_kind.is_some() {
            break;
        }
    }
    if let Some(kind) = aborted_kind {
        if records_seen >= 2 {
            raster_classify_multi_reject(kind);
            raster_classify_push_clip_multi_reject_sample(kind, &pending_clips);
        }
        return None;
    }
    if pending.is_empty() {
        return None;
    }
    // Several records share one origin-sized raster surface. Their clips may only differ in ways the per-record
    // bounds already fold in: identical confining rects (the usual case: a group's clip is recorded on every
    // command in it). Differing clip rects are still safe while they are nested: the effective clip is the
    // intersection (contained in every record's own clip), and the origin-sized raster surface clipped to that
    // intersection draws each record only where its own clip allows it - the shared surface clips the outer
    // records' content to the intersection, and the blit at the intersection never draws outside it. Non-nested
    // clips still reject: a record could paint into another record's clip region inside the shared surface.
    let mut distinct_clips: Vec<Option<FloatRect>> = Vec::new();
    for p in &pending {
        if !distinct_clips.contains(&p.clip) {
            distinct_clips.push(p.clip);
        }
    }
    let mut effective_clip: Option<FloatRect> = None;
    if distinct_clips.len() > 1 {
        // The per-record composed clip rects (the inline clip narrowed to that record's command bounding rect) may
        // differ across records of a run; they need not be identical or nested. The safe shared clip is their
        // intersection, which every record's own clip contains: the origin-sized raster surface clips each record's
        // content to the intersection and the blit never draws outside it, so no record can paint into another
        // record's clip region on the shared surface. Differing clips only reject when the intersection is empty
        // (no shared clip keeps every record's content inside its own clip). As in 104, content a record paints
        // inside its own clip but outside the intersection is dropped (the surface clips it): accepted on purpose
        // for the common case where the records paint the same shape under one group clip - the diag samples below
        // log such runs so a device run can confirm the drops are empty or benign.
        // The union fallback accepts what the intersection cannot cover: an empty intersection (or a record that
        // carries no clip at all) no longer rejects. The surface/blit rect falls back to the union of the records'
        // bounds (effective clip None), and each record's own inline clip is part of the record's bytes - the
        // painter pushes it while replaying that record into the shared origin-sized surface (DisplayListPlayerSkia
        // replays every record's bytes, header incl. inline clip count, into the surface) - so every record stays
        // confined to its own clip region even without a shared clip. The blit of the whole union draws everywhere
        // a record may paint; nothing outside a record's own clip can leak into another record's clip region.
        let push_sample = |reason: &str| {
            let pending_clips: Vec<(DisplayListCommandType, IntRect, Option<FloatRect>)> =
                pending.iter().map(|p| (p.command_type, p.rect, p.clip)).collect();
            raster_classify_push_clip_multi_sample(reason, &pending_clips);
        };
        let has_unbounded = distinct_clips.iter().any(|c| c.is_none());
        let clips: Vec<FloatRect> = distinct_clips.into_iter().flatten().collect();
        let mut inter: Option<FloatRect> = None;
        if !has_unbounded {
            let mut cur = clips[0];
            for r in &clips[1..] {
                cur = intersect_float_rect(cur, *r);
            }
            if cur.width > 0.0 && cur.height > 0.0 {
                inter = Some(cur);
            }
        }
        if let Some(inter_clip) = inter {
            effective_clip = Some(inter_clip);
            RASTER_CLASSIFY_ACCEPTED_NESTED_CLIP.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
            push_sample("accepted");
        } else {
            // Empty intersection (or a clip-less record among differing clips): fall back to the union of the
            // records' bounds as the surface/blit rect. The records' own inline clips confine each record's replay.
            RASTER_CLASSIFY_ACCEPTED_CLIP_MULTI_UNION.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
            push_sample(if has_unbounded { "union-unbounded" } else { "union-empty" });
        }
    }
    let run_carries_inline_clip = pending.iter().any(|p| p.clip.is_some());
    let total_record_bytes: usize = pending.iter().map(|p| p.record_bytes.len()).sum();
    if total_record_bytes > MAX_RASTER_PAYLOAD_BYTES {
        if records_seen >= 2 {
            raster_classify_multi_reject(7);
            raster_classify_push_clip_multi_reject_sample(7, &pending_clips);
        }
        raster_classify_reject(7);
        return None;
    }
    let mut min_x = i32::MAX;
    let mut min_y = i32::MAX;
    let mut max_x = i32::MIN;
    let mut max_y = i32::MIN;
    for p in &pending {
        min_x = min_x.min(p.rect.x);
        min_y = min_y.min(p.rect.y);
        max_x = max_x.max(p.rect.x + p.rect.width);
        max_y = max_y.max(p.rect.y + p.rect.height);
    }
    let width = max_x - min_x;
    let height = max_y - min_y;
    // When the records' clips were nested but differed, the raster surface and blit rect cover the intersection
    // (the effective clip) instead of the union of the records' bounds: the shared surface clips each record's
    // content to the intersection, so no record paints into another record's clip region on the surface.
    let (origin, size) = if let Some(clip) = effective_clip {
        let x = clip.x.floor() as i32;
        let y = clip.y.floor() as i32;
        let x2 = (clip.x + clip.width).floor() as i32;
        let y2 = (clip.y + clip.height).floor() as i32;
        (IntPoint { x, y }, IntSize { width: (x2 - x).max(0), height: (y2 - y).max(0) })
    } else {
        (IntPoint { x: min_x, y: min_y }, IntSize { width, height })
    };
    if size.width <= 0 || size.height <= 0 || size.width > MAX_RASTER_SIZE || size.height > MAX_RASTER_SIZE {
        if records_seen >= 2 {
            raster_classify_multi_reject(7);
            raster_classify_push_clip_multi_reject_sample(7, &pending_clips);
        }
        raster_classify_reject(7);
        return None;
    }
    let multi = pending.len() > 1;
    let mut hasher = fast_hasher();
    hasher.write_u8(multi as u8);
    hasher.write_usize(total_record_bytes);
    hasher.write_i32(width);
    hasher.write_i32(height);
    for p in &pending {
        hasher.write_u8(p.command_type as u8);
        hasher.write_u64(raster_content_digest(p.command_type, &p.record_bytes[HEADER_SIZE..], origin));
    }
    let content_digest = hasher.finish();
    if content_digest == 0 {
        if records_seen >= 2 {
            raster_classify_multi_reject(7);
            raster_classify_push_clip_multi_reject_sample(7, &pending_clips);
        }
        raster_classify_reject(7);
        return None;
    }
    RASTER_CLASSIFY_ACCEPTED.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
    if multi {
        RASTER_CLASSIFY_ACCEPTED_MULTI.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
    }
    if run_carries_inline_clip {
        RASTER_CLASSIFY_ACCEPTED_CLIPPED.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
    }
    Some(RasterCandidate {
        command_type: pending[0].command_type,
        record_bytes: pending.into_iter().flat_map(|p| p.record_bytes).collect(),
        origin,
        size,
        multi,
        content_digest,
        opacity,
    })
}
pub fn single_rect_fill_content_key(display_list: &DisplayListStorage, run_index: usize) -> u64 {
    let span = display_list.span_of_run(run_index);
    let mut key: Option<u64> = None;
    for (chunk_index, begin, end) in display_list.parts_of_span(span) {
        let chunk = display_list.chunk(chunk_index);
        for_each_command(&chunk.records()[begin as usize..end as usize], |header, _, payload| {
            let command_key = match header.command_type {
                DisplayListCommandType::FillRect => {
                    let command = read_command::<FillRect>(payload);
                    if command.background_color_animation_effect != EffectNodeIndex::NONE {
                        None
                    } else {
                        let mut hasher = fast_hasher();
                        hasher.write_u8(DisplayListCommandType::FillRect as u8);
                        hasher.write_u32(command.color.0);
                        hasher.write_i32(command.rect.width);
                        hasher.write_i32(command.rect.height);
                        hasher.write_u8(command.compositing_and_blending_operator as u8);
                        Some(hasher.finish())
                    }
                }
                _ => None,
            };
            if key.is_some() || command_key.is_none() {
                key = None;
            } else {
                key = command_key;
            }
        });
    }
    key.unwrap_or(0)
}

/// Whether the page is simple enough for the quad path: one layer covering the store
/// (`tiles_replay_the_whole_list`) and the builder accepts the list. Rejected runs do not make the plan
/// inapplicable: the per-frame draw replays them in run order in the same store paint session.
pub fn quad_plan_applicable(
    tree: &VisualContextTree,
    display_list: &DisplayListStorage,
    tiles_replay_the_whole_list: bool,
) -> bool {
    if !tiles_replay_the_whole_list {
        return false;
    }
    // The hybrid draw only carries the frame when at least one run was accepted (an all-rejected plan replays every
    // run, which is the old path with no win); those frames keep the full layer stack and the tiled replay fallback.
    match quad_plan_for(tree, display_list) {
        Some(plan) => !plan.quads.is_empty() || plan.rejected.is_empty(),
        None => false,
    }
}

pub fn quad_plan_reject_reason(tree: &VisualContextTree, display_list: &DisplayListStorage) -> &'static str {
    // Answer from the cached plan (this is called by the compositor's QUADPLAN diag line every 30th frame; going
    // through `build_quad_plan` directly here rebuilt a 600-run plan just to print its reason). Only a list the
    // builder rejects at tree level is built again to recover the reason.
    if let Some(plan) = quad_plan_for(tree, display_list) {
        if !plan.quads.is_empty() {
            return "ok";
        }
        if !plan.rejected.is_empty() {
            return "rejected-runs";
        }
        return "empty";
    }
    match build_quad_plan(tree, display_list) {
        Ok(plan) if !plan.quads.is_empty() => "ok",
        Ok(plan) if !plan.rejected.is_empty() => "rejected-runs",
        Ok(_) => "empty",
        Err(reason) => reason,
    }
}

pub fn quad_plan_for(tree: &VisualContextTree, display_list: &DisplayListStorage) -> Option<Arc<QuadPlan>> {
    // Cache the plan by the inputs `build_quad_plan` reads: the tree state (clip/effect data; the tree's copy
    // number and structural epoch change when the tree is replaced or restructured) and the display list record
    // bytes (so a changed rect or color misses even when the chunk ids do not). The plan is shared behind an Arc
    // so a hit does not clone the quads Vec every frame. A hit returns the cached plan without rebuilding; a key
    // that is too strict only misses (rebuilds), never reuses stale, so when in doubt the key errs to missing.
    let key = plan_cache_key(tree, display_list);
    use std::sync::atomic::Ordering;
    {
        let cached = CACHED_PLAN.lock().unwrap();
        if let Some((cached_key, plan)) = cached.as_ref() {
            if *cached_key == key {
                PLAN_CACHE_HITS.fetch_add(1, Ordering::Relaxed);
                return Some(Arc::clone(plan));
            }
        }
    }
    let build_start = std::time::Instant::now();
    match build_quad_plan(tree, display_list) {
        Ok(plan) => {
            PLAN_BUILD_NANOS.fetch_add(build_start.elapsed().as_nanos() as u64, Ordering::Relaxed);
            PLAN_CACHE_MISSES.fetch_add(1, Ordering::Relaxed);
            let plan = Arc::new(plan);
            *CACHED_PLAN.lock().unwrap() = Some((key, Arc::clone(&plan)));
            Some(plan)
        }
        Err(_) => {
            // A list the builder rejects at tree level is not cached (as before); count the attempt so the diag
            // line shows a list that is re-examined every frame instead of a cache hit.
            PLAN_BUILD_NANOS.fetch_add(build_start.elapsed().as_nanos() as u64, Ordering::Relaxed);
            PLAN_CACHE_MISSES.fetch_add(1, Ordering::Relaxed);
            None
        }
    }
}
