//! GPUCommandBuffer, https://gpuweb.github.io/gpuweb/#gpucommandbuffer-interface (I2: what
//! finish() returns; its state names the canvas whose command text submit() flushes).

use std::rc::Rc;

use libjs_rust::api::Trace;

use crate::bindings::interface::Wrappable;
use crate::web_gpu::gpu_canvas_context::CanvasState;

#[derive(Trace)]
pub(crate) struct GPUCommandBuffer {
    #[gc(untraced)]
    state: Option<Rc<CanvasState>>,
}

impl Wrappable for GPUCommandBuffer {}

impl GPUCommandBuffer {
    pub(crate) fn create(state: Option<Rc<CanvasState>>) -> Self {
        Self { state }
    }

    pub(crate) fn state(&self) -> Option<Rc<CanvasState>> {
        self.state.clone()
    }
}
