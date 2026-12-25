//! GPUAdapterInfo, https://gpuweb.github.io/gpuweb/#gpuadapterinfo-interface

use ak::Utf16String;
use libjs_rust::api::Trace;

use crate::bindings::WebIdlResult;
use crate::bindings::interface::Wrappable;
use crate::bindings::world::BrandedCallContext;

#[derive(Trace)]
pub(crate) struct GPUAdapterInfo {}

impl Wrappable for GPUAdapterInfo {}

impl GPUAdapterInfo {
    pub(crate) fn vendor(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Utf16String> {
        Ok(Utf16String::from_ascii(b"Limes"))
    }

    pub(crate) fn architecture(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Utf16String> {
        Ok(Utf16String::from_ascii(b"arm64"))
    }

    pub(crate) fn device(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Utf16String> {
        Ok(Utf16String::from_ascii(b"wgpu 29 zero-copy layer (I1 skeleton)"))
    }

    pub(crate) fn description(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Utf16String> {
        Ok(Utf16String::from_ascii(b"WebGPU I1 skeleton: navigator.gpu scaffold"))
    }
}
