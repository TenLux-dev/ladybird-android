//! GPUAdapter, https://gpuweb.github.io/gpuweb/#gpuadapter-interface

use libjs_rust::api::{Trace, Vm};

use crate::bindings::WebIdlResult;
use ak::Utf16String;
use crate::bindings::interface::{Ref, Wrappable, allocate};
use crate::bindings::world::{BrandedCallContext, StoredPromise};
use crate::web_gpu::gpu_adapter_info::GPUAdapterInfo;
use crate::web_gpu::gpu_device::GPUDevice;
use crate::web_gpu::gpu_supported_limits::GPUSupportedLimits;

#[derive(Trace)]
pub(crate) struct GPUAdapter {
    info: Ref<GPUAdapterInfo>,
    // A3 prod: factual adapter/device limits (lazily fetched from the compositor VM via the mailbox).
    limits: Ref<GPUSupportedLimits>,
}

impl Wrappable for GPUAdapter {}

impl GPUAdapter {
    pub(crate) fn create(vm: &Vm) -> Ref<Self> {
        let info = allocate(vm, |_| GPUAdapterInfo {});
        let limits = allocate(vm, |_| GPUSupportedLimits::create());
        allocate(vm, |_| GPUAdapter { info, limits })
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpuadapter-info
    pub(crate) fn info(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Ref<GPUAdapterInfo>> {
        Ok(self.info)
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpuadapter-limits
    // A3 prod: GPUSupportedLimits with factual caps (see gpu_supported_limits.rs).
    pub(crate) fn limits(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Ref<GPUSupportedLimits>> {
        Ok(self.limits)
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpuadapter-isfallbackadapter
    pub(crate) fn is_fallback_adapter(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<bool> {
        Ok(false)
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpuadapter-requestdevice
    // I1: resolves with a GPUDevice (with its GPUQueue) object; validation/limits are not implemented yet.
    pub(crate) fn request_device(
        &self,
        cx: &BrandedCallContext<'_>,
        promise: StoredPromise,
        _descriptor: GPUDeviceDescriptor,
    ) -> WebIdlResult<()> {
        let device = GPUDevice::create(cx.vm());
        promise.resolve(cx.vm(), device);
        Ok(())
    }
}

/// The dictionary GPUDeviceDescriptor of WebGPU/GPUAdapter.idl.
#[derive(Clone)]
#[allow(dead_code)]
pub(crate) struct GPUDeviceDescriptor {
    pub(crate) label: Option<Utf16String>,
}
