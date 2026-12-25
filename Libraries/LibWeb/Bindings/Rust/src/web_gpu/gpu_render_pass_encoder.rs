//! GPURenderPassEncoder, https://gpuweb.github.io/gpuweb/#gpurenderpassencoder-interface (I3:
//! setPipeline/setBindGroup/setVertexBuffer/setIndexBuffer/draw/drawIndexed/end — each appends a
//! line to the command text for the canvas).

use std::rc::Rc;

use libjs_rust::api::Trace;

use crate::bindings::WebIdlResult;
use crate::bindings::interface::{Ref, Wrappable};
use crate::bindings::world::BrandedCallContext;
use crate::web_gpu::gpu_bind_group::GPUBindGroup;
use crate::web_gpu::gpu_buffer::GPUBuffer;
use crate::web_gpu::gpu_canvas_context::CanvasState;
use crate::web_gpu::gpu_render_pipeline::GPURenderPipeline;
use crate::web_gpu::push_command;

#[derive(Trace)]
pub(crate) struct GPURenderPassEncoder {
    #[gc(untraced)]
    state: Rc<CanvasState>,
}

impl Wrappable for GPURenderPassEncoder {}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpuindexformat
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUIndexFormat {
    Uint16,
    Uint32,
}

impl GPUIndexFormat {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::Uint16 => 0,
            Self::Uint32 => 1,
        }
    }
}

impl GPURenderPassEncoder {
    pub(crate) fn new(state: Rc<CanvasState>) -> Self {
        Self { state }
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpurenderpassencoder-setpipeline
    pub(crate) fn set_pipeline(
        &self,
        _: &BrandedCallContext<'_>,
        pipeline: Ref<GPURenderPipeline>,
    ) -> WebIdlResult<()> {
        push_command(&format!("pipe {}\n", pipeline.id()));
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpurenderpassencoder-setbindgroup
    // A9: passes the bind group index and the per-entry dynamic offsets to the VM, which calls
    // wgpu RenderPass::set_bind_group(index, group, offsets).
    pub(crate) fn set_bind_group(
        &self,
        _: &BrandedCallContext<'_>,
        index: u32,
        bind_group: Ref<GPUBindGroup>,
        dynamic_offsets: Vec<u32>,
    ) -> WebIdlResult<()> {
        let mut line = format!("bg {} {}", index, bind_group.id());
        for offset in dynamic_offsets.iter() {
            line.push_str(&format!(" {}", offset));
        }
        line.push('\n');
        push_command(&line);
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpurenderpassencoder-setvertexbuffer
    pub(crate) fn set_vertex_buffer(
        &self,
        _: &BrandedCallContext<'_>,
        slot: u32,
        buffer: Ref<GPUBuffer>,
    ) -> WebIdlResult<()> {
        push_command(&format!("vb {} {}\n", slot, buffer.id()));
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpurenderpassencoder-setindexbuffer
    pub(crate) fn set_index_buffer(
        &self,
        _: &BrandedCallContext<'_>,
        buffer: Ref<GPUBuffer>,
        index_format: GPUIndexFormat,
    ) -> WebIdlResult<()> {
        push_command(&format!("ib {} {}\n", buffer.id(), index_format.code()));
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpurenderpassencoder-draw
    pub(crate) fn draw(
        &self,
        _: &BrandedCallContext<'_>,
        vertex_count: u32,
        _instance_count: u32,
        _first_vertex: u32,
        _first_instance: u32,
    ) -> WebIdlResult<()> {
        push_command(&format!("draw {}\n", vertex_count));
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpurenderpassencoder-drawindexed (I3: instance/first/base ignored)
    pub(crate) fn draw_indexed(
        &self,
        _: &BrandedCallContext<'_>,
        index_count: u32,
        _instance_count: u32,
        _first_index: u32,
        _base_vertex: i32,
        _first_instance: u32,
    ) -> WebIdlResult<()> {
        push_command(&format!("drawindexed {}\n", index_count));
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpurenderpassencoder-end
    pub(crate) fn end(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<()> {
        let _ = &self.state;
        push_command("endpass\n");
        Ok(())
    }
}
