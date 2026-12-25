//! GPUBindGroupLayout, https://gpuweb.github.io/gpuweb/#gpubbindgrouplayout-interface (I4:
//! uniform buffer / filtering sampler / sampled texture entries; visibility = GPUShaderStage bits).

use ak::Utf16String;
use libjs_rust::api::Trace;

use crate::bindings::interface::Wrappable;

#[derive(Trace)]
pub(crate) struct GPUBindGroupLayout {
    id: u32,
    // A3 prod: (binding, kind) of the layout entries. kind: 0 uniform buffer, 1 sampler, 2 sampled
    // texture, 3 storage (read_write), 4 read-only-storage. createBindGroup uses it for the
    // kind→usage gate: storage bindings (3/4) require GPUBufferUsage.STORAGE (128) on the buffer.
    #[gc(untraced)]
    entries: Vec<(u32, u32)>,
}

impl Wrappable for GPUBindGroupLayout {}

impl GPUBindGroupLayout {
    pub(crate) fn create(id: u32, entries: Vec<(u32, u32)>) -> Self {
        Self { id, entries }
    }

    pub(crate) fn id(&self) -> u32 {
        self.id
    }

    /// The BGL entry kind for a binding, if the layout declares it.
    pub(crate) fn kind_of(&self, binding: u32) -> Option<u32> {
        self.entries.iter().find(|(b, _)| *b == binding).map(|(_, kind)| *kind)
    }
}

/// The dictionary GPUBufferBindingLayout of WebGPU/GPUBindGroupLayout.idl (I4 subset: uniform only; A9: hasDynamicOffset).
#[allow(dead_code)]
pub(crate) struct GPUBufferBindingLayout {
    pub(crate) r#type: Utf16String,
    pub(crate) has_dynamic_offset: bool,
}

/// The dictionary GPUSamplerBindingLayout of WebGPU/GPUBindGroupLayout.idl (I4 subset: filtering).
#[allow(dead_code)]
pub(crate) struct GPUSamplerBindingLayout {
    pub(crate) r#type: Utf16String,
}

/// The dictionary GPUTextureBindingLayout of WebGPU/GPUBindGroupLayout.idl (I4 subset: float).
#[allow(dead_code)]
pub(crate) struct GPUTextureBindingLayout {
    pub(crate) sample_type: Utf16String,
}

/// The dictionary GPUBindGroupLayoutEntry of WebGPU/GPUBindGroupLayout.idl.
#[allow(dead_code)]
pub(crate) struct GPUBindGroupLayoutEntry {
    pub(crate) binding: u32,
    pub(crate) buffer: Option<GPUBufferBindingLayout>,
    pub(crate) sampler: Option<GPUSamplerBindingLayout>,
    pub(crate) texture: Option<GPUTextureBindingLayout>,
    pub(crate) visibility: u32,
}

/// The dictionary GPUBindGroupLayoutDescriptor of WebGPU/GPUBindGroupLayout.idl.
#[allow(dead_code)]
pub(crate) struct GPUBindGroupLayoutDescriptor {
    pub(crate) entries: Vec<GPUBindGroupLayoutEntry>,
}
