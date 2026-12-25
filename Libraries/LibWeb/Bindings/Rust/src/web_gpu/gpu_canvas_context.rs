//! GPUCanvasContext, https://gpuweb.github.io/gpuweb/#canvas-context
//!
//! I2: configure() marks the canvas configured; getCurrentTexture() reads the canvas width/height
//! attributes, queues the "canvas W H" command (the compositor's WebGpuHost creates/recreates the
//! per-canvas wgpu texture) and returns a GPUTexture whose createView() feeds a render pass that
//! draws into that texture. The frame is presented by the WebGpuLayer (Skia on the wgpu device).

use core::cell::Cell;
use core::ffi::c_void;
use core::ptr::NonNull;
use std::rc::Rc;

use ak::Utf16String;
use libjs_rust::api::Trace;

use crate::bindings::interface::{Ref, Wrappable};
use crate::bindings::world::BrandedCallContext;
use crate::bindings::{Exception, WebIdlResult};
use crate::compositor_connection::CompositorConnection;
use crate::web_gpu::gpu_device::GPUDevice;
use crate::web_gpu::gpu_texture::{GPUTexture, GPUTextureFormat};

unsafe extern "C" {
    /// Libraries/LibWeb/HTML/HTMLCanvasElement.cpp: the width/height content attributes of the canvas element.
    fn web_webgpu_canvas_size(canvas: *mut c_void, out_width: *mut i32, out_height: *mut i32);
}

/// What the WebGPU objects of one canvas share: the compositor connection that carries its command
/// text, the canvas id the compositor's WebGpuHost keys its texture by, and the canvas element.
pub(crate) struct CanvasState {
    pub(crate) connection: Option<CompositorConnection>,
    pub(crate) canvas_id: u64,
    pub(crate) canvas_cell: NonNull<c_void>,
}

impl CanvasState {
    /// The width and height content attributes of the canvas element (the WebGPU texture size).
    pub(crate) fn size(&self) -> (u32, u32) {
        let (mut width, mut height) = (0i32, 0i32);
        // SAFETY: The canvas element is alive as long as its context (and this state) is.
        unsafe { web_webgpu_canvas_size(self.canvas_cell.as_ptr(), &raw mut width, &raw mut height) };
        (width.max(0) as u32, height.max(0) as u32)
    }
}

#[derive(Trace)]
pub(crate) struct GPUCanvasContext {
    #[gc(untraced)]
    state: Rc<CanvasState>,
    #[gc(untraced)]
    configured: Cell<bool>,
}

impl Wrappable for GPUCanvasContext {}

impl GPUCanvasContext {
    pub(crate) fn new(connection: Option<CompositorConnection>, canvas_id: u64, canvas_cell: NonNull<c_void>) -> Self {
        Self {
            state: Rc::new(CanvasState {
                connection,
                canvas_id,
                canvas_cell,
            }),
            configured: Cell::new(false),
        }
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucanvascontext-configure
    pub(crate) fn configure(
        &self,
        _: &BrandedCallContext<'_>,
        _configuration: GPUCanvasConfiguration,
    ) -> WebIdlResult<()> {
        self.configured.set(true);
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucanvascontext-unconfigure
    pub(crate) fn unconfigure(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<()> {
        self.configured.set(false);
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucanvascontext-getcurrenttexture
    pub(crate) fn get_current_texture(&self, cx: &BrandedCallContext<'_>) -> WebIdlResult<Ref<GPUTexture>> {
        if !self.configured.get() {
            return Err(Exception::Dom(
                "InvalidStateError",
                Utf16String::from_ascii(b"GPUCanvasContext is not configured"),
            ));
        }
        let (width, height) = self.state.size();
        if width == 0 || height == 0 {
            return Err(Exception::Dom(
                "InvalidStateError",
                Utf16String::from_ascii(b"The canvas has a zero width or height"),
            ));
        }
        if let Some(connection) = self.state.connection {
            crate::web_gpu::remember_connection(connection, self.state.canvas_id);
        }
        // The compositor's WebGpuHost creates (or resizes) the per-canvas wgpu texture on this command.
        crate::web_gpu::push_command(&format!("canvas {} {}\n", width, height));
        Ok(GPUTexture::create_canvas(cx.vm(), width, height, self.state.clone()))
    }
}

/// The dictionary GPUCanvasConfiguration of WebGPU/GPUCanvasContext.idl (I2: device/format/alphaMode
/// are accepted; device is optional because configure() defaults to {}).
#[allow(dead_code)]
pub(crate) struct GPUCanvasConfiguration {
    pub(crate) alpha_mode: GPUCanvasAlphaMode,
    pub(crate) device: Option<Ref<GPUDevice>>,
    pub(crate) format: GPUTextureFormat,
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpucanvasalphamode
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUCanvasAlphaMode {
    Opaque,
    Premultiplied,
}
