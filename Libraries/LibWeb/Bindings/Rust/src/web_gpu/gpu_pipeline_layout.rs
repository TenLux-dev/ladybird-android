//! GPUPipelineLayout, https://gpuweb.github.io/gpuweb/#gpupipelinelayout-interface (I3 subset).

use libjs_rust::api::{MarkedVec, Trace};

use crate::bindings::interface::{Ref, Wrappable};
use crate::web_gpu::gpu_bind_group_layout::GPUBindGroupLayout;

#[derive(Trace)]
pub(crate) struct GPUPipelineLayout {
    id: u32,
}

impl Wrappable for GPUPipelineLayout {}

impl GPUPipelineLayout {
    pub(crate) fn create(id: u32) -> Self {
        Self { id }
    }

    pub(crate) fn id(&self) -> u32 {
        self.id
    }
}

/// The dictionary GPUPipelineLayoutDescriptor of WebGPU/GPUPipelineLayout.idl.
pub(crate) struct GPUPipelineLayoutDescriptor<'vm> {
    pub(crate) bind_group_layouts: MarkedVec<'vm, Ref<GPUBindGroupLayout>>,
}
