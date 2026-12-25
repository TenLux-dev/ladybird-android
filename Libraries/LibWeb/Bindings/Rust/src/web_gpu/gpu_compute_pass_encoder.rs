//! GPUComputePassEncoder, https://gpuweb.github.io/gpuweb/#gpucomputepassencoder-interface (A3:
//! setPipeline/setBindGroup/dispatchWorkgroups/end — each appends a line to the command text; the
//! VM executes the whole compute pass and submits on "cendpass").

use libjs_rust::api::Trace;

use crate::bindings::WebIdlResult;
use crate::bindings::interface::{Ref, Wrappable};
use crate::bindings::world::BrandedCallContext;
use crate::web_gpu::gpu_bind_group::GPUBindGroup;
use crate::web_gpu::gpu_compute_pipeline::GPUComputePipeline;
use crate::web_gpu::push_command;

#[derive(Trace)]
pub(crate) struct GPUComputePassEncoder {
    // No per-pass state is needed in the binding: the VM collects cpipe/cbg/cdispatch until cendpass.
    #[allow(dead_code)]
    marker: u32,
}

impl Wrappable for GPUComputePassEncoder {}

impl GPUComputePassEncoder {
    pub(crate) fn create() -> Self {
        Self { marker: 0 }
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucomputepassencoder-setpipeline
    pub(crate) fn set_pipeline(
        &self,
        _: &BrandedCallContext<'_>,
        pipeline: Ref<GPUComputePipeline>,
    ) -> WebIdlResult<()> {
        push_command(&format!("cpipe {}\n", pipeline.id()));
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucomputepassencoder-setbindgroup
    pub(crate) fn set_bind_group(
        &self,
        _: &BrandedCallContext<'_>,
        index: u32,
        bind_group: Ref<GPUBindGroup>,
        dynamic_offsets: Vec<u32>,
    ) -> WebIdlResult<()> {
        let mut line = format!("cbg {} {}", index, bind_group.id());
        for offset in dynamic_offsets.iter() {
            line.push_str(&format!(" {}", offset));
        }
        line.push('\n');
        push_command(&line);
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucomputepassencoder-dispatchworkgroups
    pub(crate) fn dispatch_workgroups(
        &self,
        _: &BrandedCallContext<'_>,
        workgroup_count_x: u32,
        workgroup_count_y: u32,
        workgroup_count_z: u32,
    ) -> WebIdlResult<()> {
        push_command(&format!(
            "cdispatch {} {} {}\n",
            workgroup_count_x.min(65535),
            workgroup_count_y.min(65535),
            workgroup_count_z.min(65535)
        ));
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpucomputepassencoder-end
    pub(crate) fn end(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<()> {
        push_command("cendpass\n");
        Ok(())
    }
}
