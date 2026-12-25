//! GPUCommandEncoder, https://gpuweb.github.io/gpuweb/#gpucommandencoder-interface (I4: render
//! pass on the canvas texture with optional depth24plus attachment; copyBufferToBuffer and
//! copyTextureToBuffer for readback).

use core::cell::RefCell;
use std::rc::Rc;

use ak::Utf16String;
use libjs_rust::api::{MarkedVec, Trace};

use crate::bindings::interface::{Ref, Wrappable, allocate};
use crate::bindings::world::BrandedCallContext;
use crate::bindings::{Exception, WebIdlResult};
use crate::web_gpu::gpu_buffer::GPUBuffer;
use crate::web_gpu::gpu_canvas_context::CanvasState;
use crate::web_gpu::gpu_command_buffer::GPUCommandBuffer;
use crate::web_gpu::gpu_compute_pass_encoder::GPUComputePassEncoder;
use crate::web_gpu::gpu_render_pass_encoder::GPURenderPassEncoder;
use crate::web_gpu::gpu_texture::GPUTexture;
use crate::web_gpu::gpu_texture_view::GPUTextureView;
use crate::web_gpu::push_command;

#[derive(Trace)]
pub(crate) struct GPUCommandEncoder {
    #[gc(untraced)]
    state: RefCell<Option<Rc<CanvasState>>>,
}

impl Wrappable for GPUCommandEncoder {}

impl GPUCommandEncoder {
    pub(crate) fn new() -> Self {
        Self {
            state: RefCell::new(None),
        }
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucommandencoder-beginrenderpass
    // I4: exactly one color attachment (a view of the canvas texture); optional depth24plus attachment.
    pub(crate) fn begin_render_pass(
        &self,
        cx: &BrandedCallContext<'_>,
        descriptor: GPURenderPassDescriptor<'_>,
    ) -> WebIdlResult<Ref<GPURenderPassEncoder>> {
        let attachments = &descriptor.color_attachments;
        let Some(attachment) = attachments.get(0) else {
            return Err(Exception::Dom(
                "NotSupportedError",
                Utf16String::from_ascii(b"beginRenderPass: colorAttachments is empty"),
            ));
        };
        // A4: two color-attachment shapes are supported:
        //  * view = a view of the canvas texture C, no resolveTarget — the old I4 single-sampled path;
        //  * view = a view of a multisampled rgba8unorm texture M (createTexture sampleCount:4) plus
        //    resolveTarget = a view of the canvas texture C — MSAA: draw into M, resolve into C at pass end.
        let (state, attach_texture) = if let Some(state) = attachment.view.state() {
            if attachment.resolve_target.is_some() {
                return Err(Exception::Dom(
                    "NotSupportedError",
                    Utf16String::from_ascii(b"beginRenderPass: resolveTarget requires a multisampled attachment view (createTexture sampleCount:4)"),
                ));
            }
            (state, 0u32)
        } else if let Some(texture_id) = attachment.view.texture_id() {
            let Some(resolve) = attachment.resolve_target.as_ref() else {
                return Err(Exception::Dom(
                    "NotSupportedError",
                    Utf16String::from_ascii(b"beginRenderPass: a non-canvas attachment view requires resolveTarget (canvas view) in the A4 MSAA probe"),
                ));
            };
            let Some(resolve_state) = resolve.state() else {
                return Err(Exception::Dom(
                    "NotSupportedError",
                    Utf16String::from_ascii(b"beginRenderPass: resolveTarget must be a view of the canvas texture"),
                ));
            };
            if attachment.view.depth().is_some() || resolve.depth().is_some() {
                return Err(Exception::Dom(
                    "NotSupportedError",
                    Utf16String::from_ascii(b"beginRenderPass: depth views are not supported as MSAA attachment or resolveTarget"),
                ));
            }
            (resolve_state, texture_id)
        } else {
            return Err(Exception::Dom(
                "NotSupportedError",
                Utf16String::from_ascii(b"beginRenderPass: unsupported attachment view (expected the canvas texture or an rgba8unorm texture with resolveTarget)"),
            ));
        };
        let use_depth = match descriptor.depth_stencil_attachment.as_ref() {
            Some(depth) => {
                if depth.view.depth().is_none() {
                    return Err(Exception::Dom(
                        "NotSupportedError",
                        Utf16String::from_ascii(b"beginRenderPass: depthStencilAttachment.view is not a depth texture view"),
                    ));
                }
                true
            }
            None => false,
        };
        // A4-pool: depth24plus + MSAA is allowed — the VM gives the per-canvas depth attachment the same
        // sample count as the MSAA color attachment M (it (re)creates the depth texture when needed).
        let color = attachment.clear_value;
        // I6: clearValue/loadOp/storeOp and depth load/store/clearValue are forwarded to the VM.
        let (depth_load, depth_store, depth_clear) = match descriptor.depth_stencil_attachment.as_ref() {
            Some(depth) => (depth.depth_load_op.code(), depth.depth_store_op.code(), depth.depth_clear_value),
            None => (0u32, 0u32, 1.0f64),
        };
        push_command(&format!(
            "pass {:.4} {:.4} {:.4} {:.4} {} {} {} {} {} {:.4} {}\n",
            color.r,
            color.g,
            color.b,
            color.a,
            if use_depth { 1 } else { 0 },
            attachment.load_op.code(),
            attachment.store_op.code(),
            depth_load,
            depth_store,
            depth_clear,
            // A4: 0 = render into the canvas C directly; >0 = id of the multisampled texture M resolved into C.
            attach_texture
        ));
        *self.state.borrow_mut() = Some(state.clone());
        Ok(allocate(cx.vm(), |_| GPURenderPassEncoder::new(state)))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucommandencoder-begincomputepass
    // A3: a compute pass has no attachments and does not touch a canvas: the VM collects
    // cpipe/cbg/cdispatch until cendpass and submits. The command buffer's state stays None, so
    // GPUQueue.submit() routes the commands over the page's compositor connection with canvas_id 0
    // (offscreen storage buffers; the zero-copy layer / HUD / swapchain do not participate).
    pub(crate) fn begin_compute_pass(
        &self,
        cx: &BrandedCallContext<'_>,
    ) -> WebIdlResult<Ref<GPUComputePassEncoder>> {
        push_command("cpass\n");
        Ok(allocate(cx.vm(), |_| GPUComputePassEncoder::create()))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucommandencoder-copybuffertobuffer
    pub(crate) fn copy_buffer_to_buffer(
        &self,
        _: &BrandedCallContext<'_>,
        source: Ref<GPUBuffer>,
        source_offset: u64,
        destination: Ref<GPUBuffer>,
        destination_offset: u64,
        size: u64,
    ) -> WebIdlResult<()> {
        push_command(&format!(
            "copybuffer {} {} {} {} {}\n",
            source.id(),
            source_offset,
            destination.id(),
            destination_offset,
            size
        ));
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucommandencoder-copytexturetobuffer
    // I4 subset: copies width x height texels from (0,0) of an rgba8unorm texture into the buffer;
    // the VM pads each row to 256 bytes (COPY_BYTES_PER_ROW_ALIGNMENT) like WebGPU requires.
    pub(crate) fn copy_texture_to_buffer(
        &self,
        _: &BrandedCallContext<'_>,
        source: Ref<GPUTexture>,
        destination: Ref<GPUBuffer>,
        destination_offset: u64,
        width: u32,
        height: u32,
    ) -> WebIdlResult<()> {
        let Some(texture_id) = source.texture_id() else {
            return Err(Exception::Dom(
                "NotSupportedError",
                Utf16String::from_ascii(b"copyTextureToBuffer: only rgba8unorm textures created by createTexture are supported in I4"),
            ));
        };
        push_command(&format!(
            "copytexture {} {} {} {} {}\n",
            texture_id,
            destination.id(),
            destination_offset,
            width,
            height
        ));
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucommandencoder-finish
    pub(crate) fn finish(&self, cx: &BrandedCallContext<'_>) -> WebIdlResult<Ref<GPUCommandBuffer>> {
        let state = self.state.borrow().clone();
        Ok(allocate(cx.vm(), |_| GPUCommandBuffer::create(state)))
    }
}

/// The dictionary GPUCommandEncoderDescriptor of WebGPU/GPUCommandEncoder.idl.
#[derive(Clone)]
#[allow(dead_code)]
pub(crate) struct GPUCommandEncoderDescriptor {
    pub(crate) label: Option<Utf16String>,
}

/// The dictionary GPUColor of WebGPU/GPUCommandEncoder.idl.
#[derive(Clone, Copy, Trace)]
pub(crate) struct GPUColor {
    pub(crate) r: f64,
    pub(crate) g: f64,
    pub(crate) b: f64,
    pub(crate) a: f64,
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpuloadop
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPULoadOp {
    Load,
    Clear,
}

impl GPULoadOp {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::Load => 1,
            Self::Clear => 0,
        }
    }
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpustoreop
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUStoreOp {
    Store,
    Discard,
}

impl GPUStoreOp {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::Store => 0,
            Self::Discard => 1,
        }
    }
}

/// The dictionary GPURenderPassColorAttachment of WebGPU/GPUCommandEncoder.idl.
#[derive(Clone, Trace)]
pub(crate) struct GPURenderPassColorAttachment {
    pub(crate) view: Ref<GPUTextureView>,
    // A4: optional resolve target for a multisampled attachment (a view of the canvas texture).
    pub(crate) resolve_target: Option<Ref<GPUTextureView>>,
    #[gc(untraced)]
    pub(crate) clear_value: GPUColor,
    #[gc(untraced)]
    #[allow(dead_code)]
    pub(crate) load_op: GPULoadOp,
    #[gc(untraced)]
    #[allow(dead_code)]
    pub(crate) store_op: GPUStoreOp,
}

/// The dictionary GPURenderPassDepthStencilAttachment of WebGPU/GPUCommandEncoder.idl.
#[derive(Clone, Trace)]
pub(crate) struct GPURenderPassDepthStencilAttachment {
    pub(crate) view: Ref<GPUTextureView>,
    #[gc(untraced)]
    #[allow(dead_code)]
    pub(crate) depth_clear_value: f64,
    #[gc(untraced)]
    #[allow(dead_code)]
    pub(crate) depth_load_op: GPULoadOp,
    #[gc(untraced)]
    #[allow(dead_code)]
    pub(crate) depth_store_op: GPUStoreOp,
}

/// The dictionary GPURenderPassDescriptor of WebGPU/GPUCommandEncoder.idl.
pub(crate) struct GPURenderPassDescriptor<'vm> {
    pub(crate) color_attachments: MarkedVec<'vm, GPURenderPassColorAttachment>,
    pub(crate) depth_stencil_attachment: Option<GPURenderPassDepthStencilAttachment>,
}
