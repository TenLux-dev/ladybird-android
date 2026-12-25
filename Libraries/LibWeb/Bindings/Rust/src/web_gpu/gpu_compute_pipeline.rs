//! GPUComputePipeline, https://gpuweb.github.io/gpuweb/#gpucomputepipeline-interface (A3 probe:
//! compute pipelines that dispatch WGSL @compute entry points over storage buffers; no canvas).

use ak::Utf16String;
use libjs_rust::api::Trace;

use crate::bindings::interface::{Ref, Wrappable};
use crate::web_gpu::gpu_pipeline_layout::GPUPipelineLayout;
use crate::web_gpu::gpu_shader_module::GPUShaderModule;

#[derive(Trace)]
pub(crate) struct GPUComputePipeline {
    id: u32,
}

impl Wrappable for GPUComputePipeline {}

impl GPUComputePipeline {
    pub(crate) fn create(id: u32) -> Self {
        Self { id }
    }

    pub(crate) fn id(&self) -> u32 {
        self.id
    }
}

/// The dictionary GPUProgrammableStage of WebGPU/GPUComputePipeline.idl (A3 probe subset).
#[allow(dead_code)]
pub(crate) struct GPUProgrammableStage {
    pub(crate) entry_point: Utf16String,
    pub(crate) module: Ref<GPUShaderModule>,
}

/// The dictionary GPUComputePipelineDescriptor of WebGPU/GPUComputePipeline.idl (A3 probe subset).
#[allow(dead_code)]
pub(crate) struct GPUComputePipelineDescriptor {
    pub(crate) compute: GPUProgrammableStage,
    pub(crate) layout: Ref<GPUPipelineLayout>,
}
