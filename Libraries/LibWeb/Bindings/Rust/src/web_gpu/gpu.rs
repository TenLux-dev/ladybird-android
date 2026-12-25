//! GPU, https://gpuweb.github.io/gpuweb/#gpu-interface

use core::ffi::c_void;

use libjs_rust::api::Trace;

use crate::bindings::WebIdlResult;
use crate::bindings::cpp_cell::{LentCppCell, cpp_class};
use crate::bindings::interface::{Wrappable, allocate, cell_into_abi};
use crate::bindings::world::{BrandedCallContext, StoredPromise};
use crate::web_gpu::gpu_adapter::GPUAdapter;

#[derive(Trace)]
pub(crate) struct GPU {}

impl Wrappable for GPU {}

impl GPU {
    // https://gpuweb.github.io/gpuweb/#dom-gpu-requestadapter
    // I1: resolves with a GPUAdapter object. No real wgpu adapter is queried yet (I2: WebGpuHost in :Compositor).
    pub(crate) fn request_adapter(
        &self,
        cx: &BrandedCallContext<'_>,
        promise: StoredPromise,
        _options: GPURequestAdapterOptions,
    ) -> WebIdlResult<()> {
        let adapter = GPUAdapter::create(cx.vm());
        promise.resolve(cx.vm(), adapter);
        Ok(())
    }
}

/// A new GPU object of the Window (the object of Navigator.gpu, which C++ Navigator holds).
#[unsafe(no_mangle)]
pub extern "C" fn web_rust_gpu_create(window: &LentCppCell<cpp_class::Window>) -> *mut c_void {
    let vm = window.vm();
    cell_into_abi(allocate(vm, |_| GPU {}))
}

/// The dictionary GPURequestAdapterOptions of WebGPU/GPU.idl.
#[derive(Clone)]
#[allow(dead_code)]
pub(crate) struct GPURequestAdapterOptions {
    pub(crate) force_fallback_adapter: bool,
    pub(crate) power_preference: Option<GPUPowerPreference>,
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpupowerpreference
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum GPUPowerPreference {
    LowPower,
    HighPerformance,
}
