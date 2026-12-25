//! GPUBindGroup, https://gpuweb.github.io/gpuweb/#gpubbindgroup-interface (I4: entries can be a
//! uniform buffer, a texture view or a sampler — exactly one of buffer/textureView/sampler is set).

use libjs_rust::api::{MarkedVec, Trace};

use crate::bindings::interface::{Ref, Wrappable};
use crate::web_gpu::gpu_bind_group_layout::GPUBindGroupLayout;
use crate::web_gpu::gpu_buffer::GPUBuffer;
use crate::web_gpu::gpu_sampler::GPUSampler;
use crate::web_gpu::gpu_texture_view::GPUTextureView;

#[derive(Trace)]
pub(crate) struct GPUBindGroup {
    id: u32,
}

impl Wrappable for GPUBindGroup {}

impl GPUBindGroup {
    pub(crate) fn create(id: u32) -> Self {
        Self { id }
    }

    pub(crate) fn id(&self) -> u32 {
        self.id
    }
}

/// The dictionary GPUBindGroupEntry of WebGPU/GPUBindGroup.idl (I4 subset).
#[derive(Clone, Trace)]
pub(crate) struct GPUBindGroupEntry {
    pub(crate) binding: u32,
    #[gc(untraced)]
    pub(crate) offset: u64,
    #[gc(untraced)]
    pub(crate) size: Option<u64>,
    pub(crate) buffer: Option<Ref<GPUBuffer>>,
    pub(crate) texture_view: Option<Ref<GPUTextureView>>,
    pub(crate) sampler: Option<Ref<GPUSampler>>,
}

/// The dictionary GPUBindGroupDescriptor of WebGPU/GPUBindGroup.idl.
pub(crate) struct GPUBindGroupDescriptor<'vm> {
    pub(crate) entries: MarkedVec<'vm, GPUBindGroupEntry>,
    pub(crate) layout: Ref<GPUBindGroupLayout>,
}
