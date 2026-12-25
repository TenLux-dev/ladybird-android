//! GPUTextureView, https://gpuweb.github.io/gpuweb/#gputextureview-interface (I2/I3: a view of a
//! canvas texture, or of the depth24plus texture; I4: also a view of an rgba8unorm texture).

use std::rc::Rc;

use ak::Utf16String;
use libjs_rust::api::Trace;

use crate::bindings::interface::Wrappable;
use crate::web_gpu::gpu_canvas_context::CanvasState;

#[derive(Trace)]
pub(crate) struct GPUTextureView {
    #[gc(untraced)]
    state: Option<Rc<CanvasState>>,
    #[gc(untraced)]
    depth: Option<(u32, u32)>,
    #[gc(untraced)]
    texture_id: Option<u32>,
}

impl Wrappable for GPUTextureView {}

impl GPUTextureView {
    pub(crate) fn create(state: Option<Rc<CanvasState>>) -> Self {
        Self {
            state,
            depth: None,
            texture_id: None,
        }
    }

    pub(crate) fn create_depth(width: u32, height: u32) -> Self {
        Self {
            state: None,
            depth: Some((width, height)),
            texture_id: None,
        }
    }

    pub(crate) fn create_texture(texture_id: u32) -> Self {
        Self {
            state: None,
            depth: None,
            texture_id: Some(texture_id),
        }
    }

    pub(crate) fn state(&self) -> Option<Rc<CanvasState>> {
        self.state.clone()
    }

    pub(crate) fn depth(&self) -> Option<(u32, u32)> {
        self.depth
    }

    pub(crate) fn texture_id(&self) -> Option<u32> {
        self.texture_id
    }
}

/// The dictionary GPUTextureViewDescriptor of WebGPU/GPUTextureView.idl.
#[derive(Clone)]
#[allow(dead_code)]
pub(crate) struct GPUTextureViewDescriptor {
    pub(crate) label: Option<Utf16String>,
}
