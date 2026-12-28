/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

use crate::display_list::commands::{ClipMode, DisplayListCommandType, ReplayClip, ReplayLayer};
use crate::display_list::replay::{PaintRaster, ReplayPainter};
use libgfx_rust::path::Path;
use libgfx_rust::path::ffi::PathGeometryData;
use libgfx_rust::{
    AffineTransform, Color, CompositingAndBlendingOperator, CornerRadii, FloatMatrix4x4, FloatRect, FloatVector3,
    IntPoint, IntRect, IntSize, ScalingMode, WindingRule,
};
use std::ffi::c_void;

/// A rect fill whose color the replay resolved for the frame.
#[derive(Clone, Copy, Debug, PartialEq)]
#[repr(C)]
pub struct ResolvedFillRect {
    pub rect: IntRect,
    pub color: Color,
    pub compositing_and_blending_operator: CompositingAndBlendingOperator,
}

/// A rounded rect fill whose color the replay resolved for the frame.
#[derive(Clone, Copy, Debug, PartialEq)]
#[repr(C)]
pub struct ResolvedFillRectWithRoundedCorners {
    pub rect: IntRect,
    pub color: Color,
    pub corner_radii: CornerRadii,
}

/// One cached rounded-rect blit the quad plan draws in a batch. The quad's node matrix has already been checked
/// to be a translation alone and is passed as its offsets, so the painter needs neither a `set_matrix` call nor a
/// matrix read per blit.
#[derive(Clone, Copy, Debug, PartialEq)]
#[repr(C)]
pub struct CachedRoundedRectBatchItem {
    pub key: u64,
    pub rect: IntRect,
    pub color: Color,
    pub corner_radii: CornerRadii,
    pub translate_x: f32,
    pub translate_y: f32,
}

/// A scrollbar as it is painted, somewhere between its thin and its expanded geometry.
#[derive(Clone, Copy, Debug, PartialEq)]
#[repr(C)]
pub struct PresentedScrollbar {
    pub gutter_rect: FloatRect,
    pub thumb_rect: FloatRect,
    pub thumb_color: Color,
    pub thumb_outline_color: Color,
    pub track_color: Color,
    pub opacity: f32,
}

impl Default for PresentedScrollbar {
    fn default() -> Self {
        Self {
            gutter_rect: Default::default(),
            thumb_rect: Default::default(),
            thumb_color: Default::default(),
            thumb_outline_color: Default::default(),
            track_color: Default::default(),
            opacity: 1.0,
        }
    }
}

/// The frame of another context drawn from the surface that holds it: the part of the surface the frame is in, and
/// where it goes, with its origin already snapped where it lands on whole pixels.
#[derive(Clone, Copy, Debug, PartialEq)]
#[repr(C)]
pub struct CompositedContextDraw {
    pub surface: *mut c_void,
    pub src_rect: FloatRect,
    pub dst_rect: FloatRect,
    pub scaling_mode: ScalingMode,
}

/// Pixels of a surface of the compositor, such as a tile of a layer, drawn without resampling where the two rects have
/// one size and the painter's matrix only translates by whole pixels: those of `source_rect`, over `target_rect`.
/// Drawn `filtered`, they are sampled bilinearly, as a tile of a layer that the frame composites through a transform
/// is, never past `source_rect` and without antialiasing its edges, so that tiles meet without seams.
#[derive(Clone, Copy, Debug, PartialEq)]
#[repr(C)]
pub struct SurfaceDraw {
    pub surface: *mut c_void,
    pub source_rect: IntRect,
    pub target_rect: IntRect,
    pub filtered: bool,
}

/// A raster of tile records that a command repeats, or that a pattern paints with. A cacheable raster stays the same
/// for as long as its key does.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(C)]
pub struct TileRaster {
    pub key: u64,
    pub size: IntSize,
    /// How many raster pixels the tile has for each pixel of `size`: a power of two, at which the raster has a pixel
    /// for each pixel of the canvas that shows it.
    pub raster_scale: i32,
    pub cacheable: bool,
}

/// Where the records of an SVG image are painted, and the size they were recorded at. The records stay the same for as
/// long as the id does.
#[derive(Clone, Copy, Debug, PartialEq)]
#[repr(C)]
pub struct VectorImagePlacement {
    pub vector_image_id: u64,
    pub rect: FloatRect,
    pub recorded_size: IntSize,
    /// How many raster pixels a raster of the records has for each pixel of `recorded_size`: a power of two, at which
    /// the raster has a pixel for each pixel of the canvas that shows it.
    pub raster_scale: i32,
    /// Whether the image is drawn with its lightness inverted, as force dark draws a raster image it classifies so. A
    /// raster the painter keeps of the records stays as authored.
    pub apply_force_dark: bool,
}

/// The matrix of the canvas of a target and the bounds of its clip, in pixels of the target, where a paint begins.
#[derive(Clone, Copy, Debug, PartialEq)]
#[repr(C)]
pub struct CanvasAtStart {
    pub matrix: FloatMatrix4x4,
    pub clip_bounds: IntRect,
}

/// The raster primitives the replay drives a C++ painter through. The painter knows nothing of the visual context
/// tree, of scroll offsets or of the frame: every value it gets is resolved for what it draws. It answers nothing but
/// whether it drew a vector image from a raster.
#[derive(Clone, Copy)]
#[repr(C)]
pub struct FfiRasterPainter {
    pub context: *mut c_void,
    /// The canvas of the target as the paint begins, which the replay starts from.
    pub start: CanvasAtStart,
    pub set_matrix: unsafe extern "C" fn(*mut c_void, *const FloatMatrix4x4),
    pub push_clip: unsafe extern "C" fn(*mut c_void, *const ReplayClip),
    /// Takes the contours of the path, the identity of the path, and the fill rule.
    pub push_clip_path: unsafe extern "C" fn(*mut c_void, *const PathGeometryData, u64, WindingRule),
    pub push_layer: unsafe extern "C" fn(*mut c_void, *const ReplayLayer),
    /// Folds the opacity of a single opacity-only layer into the draw paints of `fill_rect` /
    /// `fill_rect_with_rounded_corners` instead of an offscreen `saveLayer`. One value per canvas save level.
    pub push_direct_alpha: unsafe extern "C" fn(*mut c_void, f32),
    pub pop: unsafe extern "C" fn(*mut c_void),
    pub push_device_space_plane_clip: unsafe extern "C" fn(*mut c_void, *const FloatVector3, usize),
    pub push_transform: unsafe extern "C" fn(*mut c_void, *const AffineTransform),
    pub push_clip_path_bytes: unsafe extern "C" fn(*mut c_void, *const u8, usize, WindingRule, ClipMode),
    // Arguments: the command type, and the payload that starts with the command struct, with its size.
    pub play_command: unsafe extern "C" fn(*mut c_void, DisplayListCommandType, *const u8, usize),
    pub fill_rect: unsafe extern "C" fn(*mut c_void, *const ResolvedFillRect),
    pub fill_rect_with_rounded_corners: unsafe extern "C" fn(*mut c_void, *const ResolvedFillRectWithRoundedCorners),
    pub paint_scrollbar: unsafe extern "C" fn(*mut c_void, *const PresentedScrollbar),
    pub draw_composited_context: unsafe extern "C" fn(*mut c_void, *const CompositedContextDraw),
    /// Plays a command that draws with a raster of a tile. Arguments: the command type, the payload with its size, the
    /// tile, and what paints the tile with the context that it takes. A painter that holds no raster of the tile makes
    /// one, and calls that with a painter of the raster, which it made for the call.
    pub play_command_with_tile: unsafe extern "C" fn(
        *mut c_void,
        DisplayListCommandType,
        *const u8,
        usize,
        *const TileRaster,
        unsafe extern "C" fn(*mut c_void, *mut FfiRasterPainter),
        *mut c_void,
    ),
    /// Draws a vector image from a raster of its records. Arguments: the placement, whether a raster may be made of
    /// records that the painter holds none of, and what paints the records with the context that it takes. A painter
    /// that makes the raster calls that with a painter of the raster, which it made for the call. Answers whether
    /// nothing is left to draw of the image; otherwise the replay paints the records in place.
    pub draw_vector_image_from_raster: unsafe extern "C" fn(
        *mut c_void,
        *const VectorImagePlacement,
        bool,
        unsafe extern "C" fn(*mut c_void, *mut FfiRasterPainter),
        *mut c_void,
    ) -> bool,
    pub draw_surface: unsafe extern "C" fn(*mut c_void, *const SurfaceDraw),
    /// Blits the cached content raster `key`, rasterized at origin at `size`, drawn at `rect` under the current
    /// canvas matrix and clip. `color` is the resolved fill color (u32 ARGB as libgfx Color) the miss path bakes
    /// into the surface so cache pixels equal the old fill_rect path. Returns whether the run was drawn/recorded.
    pub draw_cached_rect_fill: unsafe extern "C" fn(*mut c_void, u64, IntSize, IntRect, u32) -> bool,
    /// Blits the cached rounded-fill raster `key` (rasterized at origin, radii in the key) at `fill.rect`.
    pub draw_cached_rounded_rect: unsafe extern "C" fn(*mut c_void, u64, *const ResolvedFillRectWithRoundedCorners) -> bool,
    /// Blits the cached raster of a `DrawGlyphRun` keyed by its raw payload bytes.
    pub draw_cached_glyph_run: unsafe extern "C" fn(*mut c_void, u64, *const u8, usize) -> bool,
    /// Draws the image frame registered under `frame_id` (resolved through the painter's image frame cache)
    /// from `src_rect` (the whole image when `has_src` is false) into `dst_rect`, under the canvas matrix and
    /// clip the replay set for the run. `opacity` folds the run's effect-chain opacity into the paint alpha,
    /// `scaling_mode` is the `Gfx::ScalingMode` value, `apply_force_dark` runs the image through the force-dark
    /// color filter when the frame is classified so. Returns false when the frame is not in the cache, so the
    /// caller can replay the run instead.
    pub draw_image_quad: unsafe extern "C" fn(*mut c_void, u64, bool, FloatRect, FloatRect, f32, i32, bool) -> bool,
    /// Rasterizes the run's raw `record_bytes` (a single display-list record's header + payload, with absolute
    /// coordinates) into a cached content raster keyed by `key` and sized `size`, replaying them under a
    /// translation by `origin` so the geometry lands inside the origin-sized surface, then blits the raster at
    /// `rect` under the run matrix and clip. `command_type` is the record's command type byte; `opacity` is the
    /// run's effect-chain opacity product (clamped 0..1) applied as blit alpha (the cached raster stays full
    /// opacity). Returns false when the record cannot be cached (a cache miss after re-raster, an unreadable
    /// record, or an empty draw), so the caller can replay the run instead.
    pub draw_cached_raster_run: unsafe extern "C" fn(*mut c_void, u64, IntSize, u8, *const u8, usize, IntPoint, IntRect, f32) -> bool,
    /// Draws cached rounded-rect fills in order, each placed by the translation-only node matrix whose offsets the
    /// item carries. Cached keys go into the painter's batched atlas path (one `drawAtlas` for a run of them, with a
    /// one-entry memo so repeated keys skip the cache lookup); a key that is not cached yet is rasterized through
    /// the single-quad path under the same translation. Answers false if any item could not be drawn.
    pub draw_cached_rounded_rect_batch: unsafe extern "C" fn(*mut c_void, *const CachedRoundedRectBatchItem, usize) -> bool,
    /// Draws any cached blits queued by the plan helpers. Must be called before handing the same painter to replay:
    /// replay's clip/text/rounded-fill callbacks draw in place and would otherwise let the queued plan blits land on
    /// top of them later (when the batch is finally flushed).
    pub flush_batched_blits: unsafe extern "C" fn(*mut c_void),
}

impl FfiRasterPainter {
    /// Draws `items` as cached rounded-rect blits placed by translation-only matrices, in order.
    pub fn draw_cached_rounded_rects_batch(&mut self, items: &[CachedRoundedRectBatchItem]) -> bool {
        // SAFETY: The C++ painter reads the items synchronously.
        unsafe { (self.draw_cached_rounded_rect_batch)(self.context, items.as_ptr(), items.len()) }
    }

    /// Flushes cached blits queued in the painter, restoring paint order before a replay draws directly.
    pub fn flush_batched_blits(&mut self) {
        // SAFETY: The C++ painter is alive for the duration of the plan paint; flushing touches only its canvas.
        unsafe { (self.flush_batched_blits)(self.context) }
    }
}

/// What a C++ painter calls to have a raster painted, with the painter that it made for the raster.
///
/// # Safety
/// `paint_raster` points to the `PaintRaster` that the C++ painter was handed this function with, and `painter` to a
/// painter. Both live through the call, and nothing else uses them during it.
unsafe extern "C" fn paint_raster_through_its_painter(paint_raster: *mut c_void, painter: *mut FfiRasterPainter) {
    // SAFETY: See above.
    let (paint_raster, painter) = unsafe {
        (
            &mut *paint_raster.cast::<PaintRaster<'_, FfiRasterPainter>>(),
            &mut *painter,
        )
    };
    let start = painter.start;
    paint_raster(painter, start);
}

impl ReplayPainter for FfiRasterPainter {
    fn set_matrix(&mut self, matrix: &FloatMatrix4x4) {
        // SAFETY: The C++ painter reads the matrix synchronously.
        unsafe { (self.set_matrix)(self.context, matrix) };
    }

    fn push_clip(&mut self, clip: &ReplayClip) {
        // SAFETY: The C++ painter reads the clip synchronously.
        unsafe { (self.push_clip)(self.context, clip) };
    }

    fn push_clip_path(&mut self, path: &Path, winding_rule: WindingRule) {
        let data = path.geometry_data();
        // SAFETY: The C++ painter reads the contours synchronously; the tree keeps the path alive.
        unsafe { (self.push_clip_path)(self.context, &raw const data, path.identity(), winding_rule) };
    }

    fn push_layer(&mut self, layer: &ReplayLayer) {
        // SAFETY: The C++ painter reads the layer and its filter bytes synchronously; the tree keeps them alive.
        unsafe { (self.push_layer)(self.context, layer) };
    }

    fn push_direct_alpha(&mut self, alpha: f32) {
        // SAFETY: The C++ painter reads the alpha synchronously.
        unsafe { (self.push_direct_alpha)(self.context, alpha) };
    }

    fn pop(&mut self) {
        // SAFETY: The C++ painter pops synchronously.
        unsafe { (self.pop)(self.context) };
    }

    fn push_device_space_plane_clip(&mut self, vertices: &[FloatVector3]) {
        // SAFETY: The C++ painter reads the vertices synchronously.
        unsafe { (self.push_device_space_plane_clip)(self.context, vertices.as_ptr(), vertices.len()) };
    }

    fn push_transform(&mut self, transform: &AffineTransform) {
        // SAFETY: The C++ painter reads the transform synchronously.
        unsafe { (self.push_transform)(self.context, transform) };
    }

    fn push_clip_path_bytes(&mut self, path_bytes: &[u8], winding_rule: WindingRule, mode: ClipMode) {
        // SAFETY: The C++ painter reads the serialized path synchronously.
        unsafe { (self.push_clip_path_bytes)(self.context, path_bytes.as_ptr(), path_bytes.len(), winding_rule, mode) };
    }

    fn play_command(&mut self, command_type: DisplayListCommandType, payload: &[u8]) {
        // SAFETY: The C++ painter reads the payload synchronously.
        unsafe { (self.play_command)(self.context, command_type, payload.as_ptr(), payload.len()) };
    }

    fn fill_rect(&mut self, fill: &ResolvedFillRect) {
        // SAFETY: The C++ painter reads the fill synchronously.
        unsafe { (self.fill_rect)(self.context, fill) };
    }

    fn fill_rect_with_rounded_corners(&mut self, fill: &ResolvedFillRectWithRoundedCorners) {
        // SAFETY: The C++ painter reads the fill synchronously.
        unsafe { (self.fill_rect_with_rounded_corners)(self.context, fill) };
    }

    fn paint_scrollbar(&mut self, scrollbar: &PresentedScrollbar) {
        // SAFETY: The C++ painter reads the scrollbar synchronously.
        unsafe { (self.paint_scrollbar)(self.context, scrollbar) };
    }

    fn draw_composited_context(&mut self, draw: &CompositedContextDraw) {
        // SAFETY: The C++ painter reads the draw synchronously.
        unsafe { (self.draw_composited_context)(self.context, draw) };
    }

    fn play_command_with_tile(
        &mut self,
        command_type: DisplayListCommandType,
        payload: &[u8],
        tile: &TileRaster,
        mut paint_tile: PaintRaster<'_, Self>,
    ) {
        // SAFETY: The C++ painter reads the payload and the tile, and has the tile painted, before it returns.
        unsafe {
            (self.play_command_with_tile)(
                self.context,
                command_type,
                payload.as_ptr(),
                payload.len(),
                tile,
                paint_raster_through_its_painter,
                (&raw mut paint_tile).cast(),
            );
        };
    }

    fn draw_vector_image_from_raster(
        &mut self,
        placement: &VectorImagePlacement,
        may_make_raster: bool,
        mut paint_image: PaintRaster<'_, Self>,
    ) -> bool {
        // SAFETY: The C++ painter reads the placement, and has the image painted, before it returns.
        unsafe {
            (self.draw_vector_image_from_raster)(
                self.context,
                placement,
                may_make_raster,
                paint_raster_through_its_painter,
                (&raw mut paint_image).cast(),
            )
        }
    }

    fn draw_surface(&mut self, draw: &SurfaceDraw) {
        // SAFETY: The caller keeps the surface alive, and the C++ painter draws it synchronously.
        unsafe { (self.draw_surface)(self.context, draw) };
    }

    fn draw_cached_rect_fill(&mut self, key: u64, size: IntSize, rect: IntRect, color: u32) -> bool {
        // SAFETY: The C++ painter answers synchronously.
        unsafe { (self.draw_cached_rect_fill)(self.context, key, size, rect, color) }
    }

    fn draw_cached_rounded_rect(&mut self, key: u64, _size: IntSize, rect: IntRect, color: u32, corner_radii: CornerRadii) -> bool {
        let fill = ResolvedFillRectWithRoundedCorners {
            rect,
            color: Color(color),
            corner_radii,
        };
        // SAFETY: The C++ painter answers synchronously and reads the fill synchronously.
        unsafe { (self.draw_cached_rounded_rect)(self.context, key, &fill) }
    }

    fn draw_cached_glyph_run(&mut self, key: u64, payload: &[u8]) -> bool {
        // SAFETY: The C++ painter reads the payload synchronously.
        unsafe { (self.draw_cached_glyph_run)(self.context, key, payload.as_ptr(), payload.len()) }
    }

    fn draw_image_quad(
        &mut self,
        frame_id: u64,
        has_src: bool,
        src_rect: FloatRect,
        dst_rect: FloatRect,
        opacity: f32,
        scaling_mode: libgfx_rust::ScalingMode,
        apply_force_dark: bool,
    ) -> bool {
        // SAFETY: The C++ painter reads the rects and resolves the image frame synchronously.
        unsafe { (self.draw_image_quad)(self.context, frame_id, has_src, src_rect, dst_rect, opacity, scaling_mode as i32, apply_force_dark) }
    }

    fn draw_cached_raster_run(
        &mut self,
        key: u64,
        size: IntSize,
        command_type: u8,
        record_bytes: &[u8],
        origin: IntPoint,
        rect: IntRect,
        opacity: f32,
    ) -> bool {
        // SAFETY: The C++ painter reads the record bytes and rasterizes synchronously.
        unsafe {
            (self.draw_cached_raster_run)(
                self.context,
                key,
                size,
                command_type,
                record_bytes.as_ptr(),
                record_bytes.len(),
                origin,
                rect,
                opacity,
            )
        }
    }
}
