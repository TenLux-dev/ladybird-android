//! GPUTexture, https://gpuweb.github.io/gpuweb/#gputexture-interface (I2: canvas texture from
//! getCurrentTexture(); I3: depth24plus from createTexture; I4: rgba8unorm sampled textures from
//! createTexture + queue.writeTexture; A4: 4x MSAA rgba8unorm render attachments).

use std::rc::Rc;

use ak::Utf16String;
use libjs_rust::api::{Trace, Vm};

use crate::bindings::interface::{Ref, Wrappable, allocate};
use crate::bindings::world::BrandedCallContext;
use crate::bindings::{Exception, WebIdlResult};
use crate::web_gpu::gpu_canvas_context::CanvasState;
use crate::web_gpu::gpu_texture_view::{GPUTextureView, GPUTextureViewDescriptor};
use crate::web_gpu::{next_object_id, push_command};

#[derive(Trace)]
pub(crate) struct GPUTexture {
    width: u32,
    height: u32,
    #[gc(untraced)]
    state: Option<Rc<CanvasState>>,
    #[gc(untraced)]
    depth: Option<(u32, u32)>,
    #[gc(untraced)]
    texture_id: Option<u32>,
    // A4: MSAA sample count (1 for the ordinary textures, 4 for a multisampled render attachment).
    sample_count: u32,
}

impl Wrappable for GPUTexture {}

impl GPUTexture {
    /// The canvas texture that WebGPU canvas commands render into (the compositor owns the wgpu texture).
    pub(crate) fn create_canvas(vm: &Vm, width: u32, height: u32, state: Rc<CanvasState>) -> Ref<Self> {
        allocate(vm, |_| GPUTexture {
            width,
            height,
            state: Some(state),
            depth: None,
            texture_id: None,
            sample_count: 1,
        })
    }

    /// A depth24plus texture (the compositor creates the per-canvas wgpu depth texture on "depthtexture").
    /// A4-pool: sample_count 2/4 = depth24plus + MSAA (the depth attachment must match the color attachment's
    /// sample count; the VM creates the per-canvas depth texture with it).
    pub(crate) fn create_depth(vm: &Vm, width: u32, height: u32, sample_count: u32) -> Ref<Self> {
        push_command(&format!("depthtexture {} {} {}\n", width, height, sample_count));
        allocate(vm, |_| GPUTexture {
            width,
            height,
            state: None,
            depth: Some((width, height)),
            texture_id: None,
            sample_count,
        })
    }

    /// An rgba8unorm texture that the VM creates from "texture <id> <w> <h> 0 <sampleCount>"
    /// (sampled / copied from; A4: sample_count 4 = MSAA render attachment M resolved into the canvas).
    pub(crate) fn create_rgba(vm: &Vm, width: u32, height: u32, sample_count: u32) -> Ref<Self> {
        let id = next_object_id();
        push_command(&format!("texture {} {} {} 0 {}\n", id, width, height, sample_count));
        allocate(vm, |_| GPUTexture {
            width,
            height,
            state: None,
            depth: None,
            texture_id: Some(id),
            sample_count,
        })
    }

    pub(crate) fn width(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u32> {
        Ok(self.width)
    }

    pub(crate) fn height(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u32> {
        Ok(self.height)
    }

    pub(crate) fn texture_id(&self) -> Option<u32> {
        self.texture_id
    }

    // https://gpuweb.github.io/gpuweb/#dom-gputexture-createview
    pub(crate) fn create_view(
        &self,
        cx: &BrandedCallContext<'_>,
        _descriptor: GPUTextureViewDescriptor,
    ) -> WebIdlResult<Ref<GPUTextureView>> {
        if let Some(texture_id) = self.texture_id {
            return Ok(allocate(cx.vm(), |_| GPUTextureView::create_texture(texture_id)));
        }
        if let Some((width, height)) = self.depth {
            return Ok(allocate(cx.vm(), |_| GPUTextureView::create_depth(width, height)));
        }
        let state = self.state.clone();
        Ok(allocate(cx.vm(), |_| GPUTextureView::create(state)))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gputexture-destroy (I5: releases the wgpu texture in the VM)
    pub(crate) fn destroy(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<()> {
        if let Some(texture_id) = self.texture_id {
            push_command(&format!("destroytexture {}\n", texture_id));
        }
        Ok(())
    }
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gputextureformat
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum GPUTextureFormat {
    Rgba8unorm,
    Bgra8unorm,
    Depth24plus,
}

/// The dictionary GPUTextureDescriptor of WebGPU/GPUTexture.idl (I4 subset: 2D, width/height).
#[derive(Clone)]
#[allow(dead_code)]
pub(crate) struct GPUTextureDescriptor {
    pub(crate) format: GPUTextureFormat,
    pub(crate) height: u32,
    pub(crate) label: Option<Utf16String>,
    // A4: sampleCount (1 or 4; IDL default 1)
    pub(crate) sample_count: u32,
    pub(crate) width: u32,
}

impl GPUTexture {
    /// device.createTexture(): depth24plus (I3) or rgba8unorm (I4). The canvas comes from getCurrentTexture().
    pub(crate) fn create_from_descriptor(vm: &Vm, descriptor: GPUTextureDescriptor) -> WebIdlResult<Ref<Self>> {
        if descriptor.width == 0 || descriptor.height == 0 {
            return Err(Exception::Dom(
                "InvalidStateError",
                Utf16String::from_ascii(b"createTexture: zero width or height"),
            ));
        }
        // A4-pool: MSAA sampleCount 1 (default), 2 or 4 (2 = fallback for adapters without 4x).
        if descriptor.sample_count != 1 && descriptor.sample_count != 2 && descriptor.sample_count != 4 {
            return Err(Exception::Dom(
                "NotSupportedError",
                Utf16String::from_ascii(b"createTexture: sampleCount must be 1, 2 or 4"),
            ));
        }
        match descriptor.format {
            // A4-pool: depth24plus + MSAA — depth texture with the same sample count as the color attachment
            // (the VM creates the per-canvas wgpu depth texture on "depthtexture w h n").
            GPUTextureFormat::Depth24plus => Ok(Self::create_depth(vm, descriptor.width, descriptor.height, descriptor.sample_count)),
            GPUTextureFormat::Rgba8unorm => Ok(Self::create_rgba(vm, descriptor.width, descriptor.height, descriptor.sample_count)),
            // bgra8unorm is not creatable (canvas C is always rgba8unorm) → bgra resolve is not applicable.
            GPUTextureFormat::Bgra8unorm => Err(Exception::Dom(
                "NotSupportedError",
                Utf16String::from_ascii(b"createTexture: only rgba8unorm and depth24plus formats are supported (bgra8unorm is not; bgra resolve is not applicable)"),
            )),
        }
    }
}
