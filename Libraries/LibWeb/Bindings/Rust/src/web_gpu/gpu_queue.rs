//! GPUQueue, https://gpuweb.github.io/gpuweb/#gpuqueue-interface (I4: writeBuffer, writeTexture,
//! submit, onSubmittedWorkDone).

use ak::Utf16String;
use libjs_rust::api::{GcRefCell, MarkedVec, Trace, Vm};

use crate::bindings::world::{BrandedCallContext, StoredPromise};
use crate::bindings::conversions::BufferSource;
use crate::bindings::interface::{Ref, Wrappable};
use crate::bindings::{Exception, WebIdlResult};
use crate::web_gpu::gpu_buffer::GPUBuffer;
use crate::web_gpu::gpu_canvas_context::CanvasState;
use crate::web_gpu::gpu_command_buffer::GPUCommandBuffer;
use crate::web_gpu::gpu_device::GPUDevice;
use crate::web_gpu::gpu_texture::GPUTexture;
use crate::web_gpu::{hex_encode, push_command, remember_connection, take_commands};

#[derive(Trace)]
pub(crate) struct GPUQueue {
    // A1: the device this queue belongs to; GPUDevice::create() attaches it so submit() can fire
    // uncapturederror for VM errors that no error scope captured.
    device: GcRefCell<Option<Ref<GPUDevice>>>,
}

impl Wrappable for GPUQueue {}

impl GPUQueue {
    pub(crate) fn new() -> Self {
        Self { device: GcRefCell::new(None) }
    }

    pub(crate) fn attach_device(&self, vm: &Vm, device: Ref<GPUDevice>) {
        *self.device.borrow_mut(vm) = Some(device);
    }

    pub(crate) fn label(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Utf16String> {
        Ok(Utf16String::default())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpuqueue-writebuffer
    // The bytes are queued as "writebuffer <id> <offset> <hex>"; the compositor's VM writes them
    // into the wgpu buffer when the queue is flushed.
    pub(crate) fn write_buffer(
        &self,
        _: &BrandedCallContext<'_>,
        buffer: Ref<GPUBuffer>,
        buffer_offset: u64,
        data: BufferSource,
        data_offset: u64,
        size: Option<u64>,
    ) -> WebIdlResult<()> {
        // I6: spec signature — dataOffset and size are in elements of the BufferSource view
        // (for Float32Array dataOffset=1 means 4 bytes; DataView/ArrayBuffer have element size 1).
        let element_size = data.extent().element_size.max(1);
        let hex = unsafe {
            data.with_bytes(|bytes| {
                let elements = bytes.len() / element_size;
                let start_elem = data_offset as usize;
                if start_elem > elements {
                    return None;
                }
                let count = match size {
                    Some(size) => (size as usize).min(elements - start_elem),
                    None => elements - start_elem,
                };
                let start = start_elem * element_size;
                let end = start + count * element_size;
                if end <= start {
                    return Some(String::new());
                }
                Some(hex_encode(&bytes[start..end]))
            })
        };
        let Some(hex) = hex else {
            return Err(Exception::Dom(
                "OperationError",
                Utf16String::from_ascii(b"writeBuffer: dataOffset is out of range"),
            ));
        };
        if hex.is_empty() {
            return Ok(());
        }
        push_command(&format!(
            "writebuffer {} {} {}\n",
            buffer.id(),
            buffer_offset,
            hex
        ));
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpuqueue-writetexture
    // I4 subset: tightly packed RGBA8 rows (width * height * 4 bytes) for an rgba8unorm texture.
    pub(crate) fn write_texture(
        &self,
        _: &BrandedCallContext<'_>,
        texture: Ref<GPUTexture>,
        width: u32,
        height: u32,
        data: BufferSource,
    ) -> WebIdlResult<()> {
        let Some(texture_id) = texture.texture_id() else {
            return Err(Exception::Dom(
                "NotSupportedError",
                Utf16String::from_ascii(b"writeTexture: only rgba8unorm textures created by createTexture support writeTexture"),
            ));
        };
        let needed = (width as usize).saturating_mul(height as usize).saturating_mul(4);
        if needed == 0 || needed > 16 * 1024 * 1024 {
            return Err(Exception::Dom(
                "OperationError",
                Utf16String::from_ascii(b"writeTexture: invalid width or height"),
            ));
        }
        // SAFETY: Taking the bytes neither runs script nor allocates a cell.
        let hex = unsafe {
            data.with_bytes(|bytes| {
                if bytes.len() < needed {
                    None
                } else {
                    Some(hex_encode(&bytes[..needed]))
                }
            })
        };
        let Some(hex) = hex else {
            return Err(Exception::Dom(
                "OperationError",
                Utf16String::from_ascii(b"writeTexture: data is smaller than width * height * 4 bytes"),
            ));
        };
        push_command(&format!(
            "writetexture {} {} {} {}\n",
            texture_id, width, height, hex
        ));
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpuqueue-submit
    // Flushes the queued command text (buffers/shader/pipeline/bind groups/pass/ops/endpass) to the
    // compositor's WebGpuHost over the page's compositor connection.
    pub(crate) fn submit(
        &self,
        cx: &BrandedCallContext<'_>,
        command_buffers: MarkedVec<'_, Ref<GPUCommandBuffer>>,
    ) -> WebIdlResult<()> {
        let mut state: Option<std::rc::Rc<CanvasState>> = None;
        for command_buffer in command_buffers.values().iter() {
            if state.is_none() {
                state = command_buffer.state();
            }
        }
        let commands = take_commands();
        if commands.is_empty() {
            return Ok(());
        }
        if let Some(state) = state {
            if let Some(connection) = state.connection {
                remember_connection(connection, state.canvas_id);
                crate::web_gpu::send_webgpu_commands(connection, state.canvas_id, commands.as_bytes());
            }
        } else if let Some(connection) = crate::web_gpu::last_connection() {
            // A submit whose command buffer never began a render pass (e.g. copyBufferToBuffer /
            // copyTextureToBuffer for readback) still has to reach the compositor VM.
            crate::web_gpu::send_webgpu_commands(connection, 0, commands.as_bytes());
        }
        // A1: the VM runs the queued commands in order before answering a mailbox query, so any
        // wgpu validation/OOM/internal error that no active error scope captures is drained here
        // and fired as uncapturederror (only when the page has a handler for it).
        let device = *self.device.borrow();
        if let Some(device) = device {
            device.drain_uncaptured_errors(cx.vm(), cx.realm());
        }
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpuqueue-onsubmittedworkdone
    // I5: a real fence — the VM polls its device until all submitted work is done before the
    // promise resolves (falls back to resolving immediately when no compositor connection exists yet).
    pub(crate) fn on_submitted_work_done(
        &self,
        cx: &BrandedCallContext<'_>,
        promise: StoredPromise,
    ) -> WebIdlResult<()> {
        let _ = crate::web_gpu::queue_fence();
        promise.resolve(cx.vm(), crate::bindings::world::Value::UNDEFINED);
        Ok(())
    }
}
