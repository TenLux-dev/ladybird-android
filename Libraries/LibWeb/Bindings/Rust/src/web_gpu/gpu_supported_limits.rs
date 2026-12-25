//! GPUSupportedLimits, https://gpuweb.github.io/gpuweb/#gpusupportedlimits-interface (A3 prod subset).
//!
//! Values are the factual wgpu adapter/device limits of the compositor VM, queried lazily through the
//! existing readback mailbox ("caps <seq>" -> "key=value;..." reply, see VM "caps" command). While the
//! layer/VM is not up yet the WebGPU defaults are returned and capsKnown is false; a failed query is
//! not cached, so a later attribute access retries. capsKnown / msaaSampleCounts are non-standard.

use core::cell::RefCell;

use ak::Utf16String;
use libjs_rust::api::Trace;

use crate::bindings::WebIdlResult;
use crate::bindings::interface::Wrappable;
use crate::bindings::world::BrandedCallContext;

#[derive(Clone)]
struct Caps {
    known: bool,
    compute_invocations: u32,
    compute_workgroup_size_x: u32,
    device_compute_invocations: u32,
    device_compute_workgroup_size_x: u32,
    compute_workgroups_per_dimension: u32,
    storage_binding_size: u64,
    buffer_size: u64,
    texture_dimension_2d: u32,
    color_attachments: u32,
    msaa_rgba: String,
    msaa_depth: String,
}

impl Caps {
    fn defaults() -> Self {
        Self {
            known: false,
            compute_invocations: 256,
            compute_workgroup_size_x: 256,
            device_compute_invocations: 256,
            device_compute_workgroup_size_x: 256,
            compute_workgroups_per_dimension: 65535,
            storage_binding_size: 128 * 1024 * 1024,
            buffer_size: 256 * 1024 * 1024,
            texture_dimension_2d: 8192,
            color_attachments: 8,
            msaa_rgba: "1,4".to_string(),
            msaa_depth: "1,4".to_string(),
        }
    }

    fn parse(text: &str) -> Self {
        let mut caps = Self::defaults();
        let mut seen = 0usize;
        for pair in text.trim().split(';') {
            let Some((key, value)) = pair.split_once('=') else { continue };
            match key {
                "computeInvocations" => {
                    if let Ok(n) = value.parse() {
                        caps.compute_invocations = n;
                        seen += 1;
                    }
                }
                "computeWorkgroupSizeX" => {
                    if let Ok(n) = value.parse() {
                        caps.compute_workgroup_size_x = n;
                    }
                }
                "deviceComputeInvocations" => {
                    if let Ok(n) = value.parse() {
                        caps.device_compute_invocations = n;
                    }
                }
                "deviceComputeWorkgroupSizeX" => {
                    if let Ok(n) = value.parse() {
                        caps.device_compute_workgroup_size_x = n;
                    }
                }
                "computeWorkgroupsPerDimension" => {
                    if let Ok(n) = value.parse() {
                        caps.compute_workgroups_per_dimension = n;
                    }
                }
                "storageBindingSize" => {
                    if let Ok(n) = value.parse() {
                        caps.storage_binding_size = n;
                    }
                }
                "bufferSize" => {
                    if let Ok(n) = value.parse() {
                        caps.buffer_size = n;
                    }
                }
                "textureDimension2D" => {
                    if let Ok(n) = value.parse() {
                        caps.texture_dimension_2d = n;
                    }
                }
                "colorAttachments" => {
                    if let Ok(n) = value.parse() {
                        caps.color_attachments = n;
                    }
                }
                "msaaRgba" => caps.msaa_rgba = value.to_string(),
                "msaaDepth" => caps.msaa_depth = value.to_string(),
                _ => {}
            }
        }
        caps.known = seen > 0;
        caps
    }
}

#[derive(Trace)]
pub(crate) struct GPUSupportedLimits {
    #[gc(untraced)]
    cache: RefCell<Option<Caps>>,
}

impl Wrappable for GPUSupportedLimits {}

impl GPUSupportedLimits {
    pub(crate) fn create() -> Self {
        Self { cache: RefCell::new(None) }
    }

    fn caps(&self) -> Caps {
        if let Some(caps) = self.cache.borrow().as_ref() {
            return caps.clone();
        }
        match crate::web_gpu::caps_query() {
            Ok(text) => {
                let caps = Caps::parse(&text);
                if caps.known {
                    *self.cache.borrow_mut() = Some(caps.clone());
                }
                caps
            }
            Err(_) => Caps::defaults(),
        }
    }

    // non-standard: true once the caps came from the compositor VM (the layer/VM is up)
    pub(crate) fn caps_known(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<bool> {
        Ok(self.caps().known)
    }

    pub(crate) fn max_compute_invocations_per_workgroup(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u32> {
        Ok(self.caps().compute_invocations)
    }

    pub(crate) fn max_compute_workgroup_size_x(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u32> {
        Ok(self.caps().compute_workgroup_size_x)
    }

    // non-standard: compute limits this device was created with
    pub(crate) fn device_max_compute_invocations_per_workgroup(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u32> {
        Ok(self.caps().device_compute_invocations)
    }

    pub(crate) fn device_max_compute_workgroup_size_x(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u32> {
        Ok(self.caps().device_compute_workgroup_size_x)
    }

    pub(crate) fn max_compute_workgroups_per_dimension(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u32> {
        Ok(self.caps().compute_workgroups_per_dimension)
    }

    pub(crate) fn max_storage_buffer_binding_size(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u64> {
        Ok(self.caps().storage_binding_size)
    }

    pub(crate) fn max_buffer_size(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u64> {
        Ok(self.caps().buffer_size)
    }

    pub(crate) fn max_texture_dimension2d(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u32> {
        Ok(self.caps().texture_dimension_2d)
    }

    pub(crate) fn max_color_attachments(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u32> {
        Ok(self.caps().color_attachments)
    }

    // non-standard: MSAA sample counts supported by the adapter for rgba8unorm / depth24plus
    pub(crate) fn msaa_sample_counts(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Utf16String> {
        let caps = self.caps();
        let text = format!("rgba8unorm:[{}];depth24plus:[{}]", caps.msaa_rgba, caps.msaa_depth);
        Ok(Utf16String::from_utf8(&text))
    }
}
