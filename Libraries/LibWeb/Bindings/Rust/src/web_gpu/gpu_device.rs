//! GPUDevice, https://gpuweb.github.io/gpuweb/#gpudevice-interface (I5: shader/pipeline/encoder; A3 prod: createBindGroup kind→usage gate,
//! buffers, textures, samplers, bind groups/pipeline layouts, error scopes with real WGSL
//! diagnostics recorded from the compositor VM, device.lost).

use core::cell::RefCell;
use core::ffi::c_void;
use core::ptr::NonNull;

use ak::Utf16String;
use libjs_rust::api::{Gc, Must, Object, PrimitiveString, PropertyKey, Realm, Trace, Value, Vm};

use crate::bindings::event_target::{CppEventTarget, GetTheParent, event_handler_attribute};
use crate::bindings::interface::{Ref, Wrappable, allocate, with_temporary_execution_context_and_callbacks};
use crate::bindings::promise::{TaskSource, queue_a_task};
use crate::bindings::world::{BrandedCallContext, Promise, StoredPromise};
use crate::bindings::{Exception, WebIdlResult};
use crate::web_gpu::gpu_bind_group::{GPUBindGroup, GPUBindGroupDescriptor};
use crate::web_gpu::gpu_bind_group_layout::{GPUBindGroupLayout, GPUBindGroupLayoutDescriptor};
use crate::web_gpu::gpu_buffer::{GPUBuffer, GPUBufferDescriptor};
use crate::web_gpu::gpu_command_encoder::{GPUCommandEncoder, GPUCommandEncoderDescriptor};
use crate::web_gpu::gpu_compute_pipeline::{GPUComputePipeline, GPUComputePipelineDescriptor};
use crate::web_gpu::gpu_error::{GPUError, GPUErrorFilter};
use crate::web_gpu::gpu_uncaptured_error_event::GPUUncapturedErrorEvent;
use crate::web_gpu::gpu_pipeline_layout::{GPUPipelineLayout, GPUPipelineLayoutDescriptor};
use crate::web_gpu::gpu_queue::GPUQueue;
use crate::web_gpu::gpu_render_pipeline::{GPURenderPipeline, GPURenderPipelineDescriptor};
use crate::web_gpu::gpu_sampler::{GPUSampler, GPUSamplerDescriptor};
use crate::web_gpu::gpu_shader_module::{GPUShaderModule, GPUShaderModuleDescriptor};
use crate::web_gpu::gpu_texture::{GPUTexture, GPUTextureDescriptor};
use crate::web_gpu::{hex_encode, next_object_id, push_command, shader_check, utf16_to_utf8};

/// One entry of the error scope stack: the filter (0 validation / 1 out-of-memory / 2 internal) and
/// the validation errors recorded while it was on top.
struct ErrorScope {
    filter: u32,
    errors: Vec<String>,
}

#[derive(Trace)]
pub(crate) struct GPUDevice {
    queue: Ref<GPUQueue>,
    // A1: GPUDevice is an EventTarget; it owns the event target that onuncapturederror and
    // addEventListener("uncapturederror") use.
    event_target: CppEventTarget,
    #[gc(untraced)]
    error_scopes: RefCell<Vec<ErrorScope>>,
    #[gc(untraced)]
    pending_shader_checks: RefCell<Vec<u32>>,
    // I6: device.lost promise (created on first access) + destroyed flag.
    #[gc(untraced)]
    lost_promise: RefCell<Option<StoredPromise>>,
    #[gc(untraced)]
    destroyed: core::cell::Cell<bool>,
}

impl Wrappable for GPUDevice {
    fn cpp_parent(&self) -> Option<NonNull<c_void>> {
        self.event_target.as_cpp_parent()
    }
}

impl GetTheParent for GPUDevice {
    // NB: A device is an EventTarget that owns its event target; it has no parent. Returning its
    // own target here made the event path loop on itself and hung dispatch (rev1-rev3).
    fn get_the_parent(&self) -> Option<CppEventTarget> {
        None
    }
}

impl GPUDevice {
    pub(crate) fn create(vm: &Vm) -> Ref<Self> {
        let queue = allocate(vm, |_| GPUQueue::new());
        let device = allocate(vm, |_| GPUDevice {
            queue,
            event_target: CppEventTarget::new(),
            error_scopes: RefCell::new(Vec::new()),
            pending_shader_checks: RefCell::new(Vec::new()),
            lost_promise: RefCell::new(None),
            destroyed: core::cell::Cell::new(false),
        });
        device.event_target.set_owner(device);
        device.queue.attach_device(vm, device);
        device
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-queue
    pub(crate) fn queue(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Ref<GPUQueue>> {
        Ok(self.queue)
    }

    pub(crate) fn label(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Utf16String> {
        Ok(Utf16String::default())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-lost
    // I6: a promise created on first access; resolves with GPUDeviceLostInfo {reason: "destroyed",
    // message} when GPUDevice.destroy() is called; stays pending otherwise.
    pub(crate) fn lost<'w>(&self, cx: &mut BrandedCallContext<'w>) -> WebIdlResult<Promise<'w>> {
        let promise = {
            let mut slot = self.lost_promise.borrow_mut();
            if slot.is_none() {
                *slot = Some(StoredPromise::create(cx.vm(), cx.realm()));
            }
            (*slot).unwrap()
        };
        Ok(promise.load(cx))
    }

    /// A1: whether the page can observe uncaptured errors — an `onuncapturederror` event handler
    /// or an `addEventListener("uncapturederror", ...)` listener is installed.
    fn wants_uncaptured_errors(&self, vm: &Vm) -> bool {
        self.event_target.has_event_listener("uncapturederror")
            || !event_handler_attribute(vm, self, "uncapturederror").is_null()
    }

    /// A1: queue a task that fires `uncapturederror` at the device with a GPUError carrying
    /// `message`. The event is delivered from a task (as the WebGPU spec's device timeline does),
    /// never synchronously inside the WebGPU call that noticed the error: calling into script from
    /// within queue.submit()/popErrorScope() deadlocked the page in the first A1 attempt.
    fn queue_uncaptured_error(&self, vm: &Vm, realm: Gc<Realm>, message: &str) {
        let event_target = self.event_target.clone();
        let message = Utf16String::from_utf8(message);
        queue_a_task(
            vm,
            TaskSource::DOMManipulation,
            (event_target, realm, message),
            |vm, (event_target, realm, message)| {
                // NB: A task runs with no execution context of its own; event handlers need one
                // (same as WebGL's context lost/restored tasks, see web_gl/context_loss.rs).
                with_temporary_execution_context_and_callbacks(realm, || {
                    let error = allocate(vm, |_| GPUError::create(message));
                    let event = GPUUncapturedErrorEvent::create(vm, realm, error);
                    event_target.dispatch_event(event.event());
                });
            },
        );
    }

    /// Records a validation error in the innermost matching error scope (if any). With no
    /// matching scope, the WebGPU "uncaptured error" path (A1) fires `uncapturederror` at the
    /// device when the page has a handler for it.
    fn record_validation_error(&self, cx: &BrandedCallContext<'_>, message: String) {
        let mut scopes = self.error_scopes.borrow_mut();
        if let Some(scope) = scopes.iter_mut().rev().find(|scope| scope.filter == 0 || scope.filter == 2) {
            scope.errors.push(message);
            return;
        }
        drop(scopes);
        if self.wants_uncaptured_errors(cx.vm()) {
            self.queue_uncaptured_error(cx.vm(), cx.realm(), &message);
        }
    }

    /// A1: drain wgpu errors recorded by the compositor VM for filters that no active error scope
    /// captures, and fire `uncapturederror` for each (called after GPUQueue.submit(), when the VM
    /// has run the queued commands, and after popErrorScope()). Skipped entirely when the page
    /// has no `uncapturederror` handler, so other pages pay no extra mailbox round trips.
    pub(crate) fn drain_uncaptured_errors(&self, vm: &Vm, realm: Gc<Realm>) {
        if !self.wants_uncaptured_errors(vm) {
            return;
        }
        for filter in [0u32, 1, 2] {
            let captured = {
                let scopes = self.error_scopes.borrow();
                // Same matching rule as record_validation_error(): validation is captured by a
                // validation or internal scope; out-of-memory by an out-of-memory scope; internal
                // by an internal scope.
                scopes.iter().rev().any(|scope| scope.filter == filter || (filter == 0 && scope.filter == 2))
            };
            if captured {
                continue;
            }
            let Ok(messages) = crate::web_gpu::errorscope_pop(filter) else {
                continue;
            };
            for message in messages {
                if !self.wants_uncaptured_errors(vm) {
                    return;
                }
                self.queue_uncaptured_error(vm, realm, &message);
            }
        }
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-createshadermodule
    // I5: the WGSL is also validated synchronously (naga in the compositor VM); diagnostics are kept
    // on the GPUShaderModule for getCompilationInfo(), and a validation error is recorded in the
    // current error scope.
    pub(crate) fn create_shader_module(
        &self,
        cx: &BrandedCallContext<'_>,
        descriptor: GPUShaderModuleDescriptor,
    ) -> WebIdlResult<Ref<GPUShaderModule>> {
        let id = next_object_id();
        let code = utf16_to_utf8(&descriptor.code);
        push_command(&format!("shader {} {}\n", id, hex_encode(code.as_bytes())));
        // I5: validation is lazy — the VM validates the WGSL when it executes "shader" (skipping invalid
        // modules) and answers "shaderinfo" queries; getCompilationInfo()/popErrorScope() fetch the
        // diagnostics through the mailbox, so createShaderModule() never blocks the page.
        self.pending_shader_checks.borrow_mut().push(id);
        Ok(allocate(cx.vm(), |_| GPUShaderModule::create(id, Vec::new())))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-createrenderpipeline
    // I5: a missing shader module or fragment state records a validation error (and throws for a
    // missing fragment, like the previous stages).
    pub(crate) fn create_render_pipeline(
        &self,
        cx: &BrandedCallContext<'_>,
        descriptor: GPURenderPipelineDescriptor,
    ) -> WebIdlResult<Ref<GPURenderPipeline>> {
        let shader_id = descriptor.vertex.module.id();
        let vs_entry = utf16_to_utf8(&descriptor.vertex.entry_point);
        let Some(fragment) = descriptor.fragment.as_ref() else {
            self.record_validation_error(cx, "createRenderPipeline: a fragment state is required".to_string());
            return Err(Exception::Dom(
                "NotSupportedError",
                Utf16String::from_ascii(b"createRenderPipeline: a fragment state is required in I5"),
            ));
        };
        let fs_entry = utf16_to_utf8(&fragment.entry_point);
        let (depth_code, compare_code, depth_write) = match descriptor.depth_stencil.as_ref() {
            Some(depth) => (
                1u32,
                depth.depth_compare.code(),
                if depth.depth_write_enabled { 1u32 } else { 0u32 },
            ),
            None => (0u32, 0u32, 0u32),
        };
        let layout_id = descriptor.layout.as_ref().map(|layout| layout.id()).unwrap_or(0);
        let topology = descriptor.primitive.topology.code();
        let cull_mode = descriptor.primitive.cull_mode.code();
        let front_face = descriptor.primitive.front_face.code();
        // A4-pool: multisample.count → VM "pipeline_begin ... <sample_count>" (1 = MSAA off, 2/4 = MSAA).
        let sample_count = match descriptor.multisample.count {
            1 | 2 | 4 => descriptor.multisample.count,
            other => {
                self.record_validation_error(
                    cx,
                    format!("createRenderPipeline: multisample.count {} is not supported (allowed 1, 2 or 4)", other),
                );
                1
            }
        };
        let id = next_object_id();
        push_command(&format!(
            "pipeline_begin {} {} {} {} {} {} {} {} {} {} {} {}\n",
            id,
            shader_id,
            vs_entry,
            fs_entry,
            depth_code,
            compare_code,
            depth_write,
            layout_id,
            topology,
            cull_mode,
            front_face,
            sample_count
        ));
        for vbl in descriptor.vertex.buffers.iter() {
            let mut line = format!("vbl {} {} ", vbl.array_stride, vbl.step_mode.code());
            for (i, attribute) in vbl.attributes.iter().enumerate() {
                if i > 0 {
                    line.push(' ');
                }
                line.push_str(&format!(
                    "{}:{}:{}",
                    attribute.format.code(),
                    attribute.offset,
                    attribute.shader_location
                ));
            }
            line.push('\n');
            push_command(&line);
        }
        // I6: GPUColorTargetState.blend -> "blend <color op/src/dst> <alpha op/src/dst>" (VM codes).
        if let Some(target) = fragment.targets.first() {
            if let Some(blend) = target.blend.as_ref() {
                push_command(&format!(
                    "blend {} {} {} {} {} {}\n",
                    blend.color.operation.code(),
                    blend.color.src_factor.code(),
                    blend.color.dst_factor.code(),
                    blend.alpha.operation.code(),
                    blend.alpha.src_factor.code(),
                    blend.alpha.dst_factor.code()
                ));
            }
        }
        push_command("pipeline_end\n");
        Ok(allocate(cx.vm(), |_| GPURenderPipeline::create(id)))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-createcomputepipeline
    // A3 probe: a compute pipeline = GPUProgrammableStage (module + entryPoint) + pipeline layout
    // (storage-buffer bind groups); the VM creates a wgpu ComputePipeline on "cpipeline".
    pub(crate) fn create_compute_pipeline(
        &self,
        cx: &BrandedCallContext<'_>,
        descriptor: GPUComputePipelineDescriptor,
    ) -> WebIdlResult<Ref<GPUComputePipeline>> {
        let shader_id = descriptor.compute.module.id();
        let entry_point = utf16_to_utf8(&descriptor.compute.entry_point);
        let layout_id = descriptor.layout.id();
        let id = next_object_id();
        push_command(&format!("cpipeline {} {} {} {}\n", id, shader_id, entry_point, layout_id));
        Ok(allocate(cx.vm(), |_| GPUComputePipeline::create(id)))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-createcommandencoder
    pub(crate) fn create_command_encoder(
        &self,
        cx: &BrandedCallContext<'_>,
        _descriptor: GPUCommandEncoderDescriptor,
    ) -> WebIdlResult<Ref<GPUCommandEncoder>> {
        Ok(allocate(cx.vm(), |_| GPUCommandEncoder::new()))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-createbuffer
    pub(crate) fn create_buffer(
        &self,
        cx: &BrandedCallContext<'_>,
        descriptor: GPUBufferDescriptor,
    ) -> WebIdlResult<Ref<GPUBuffer>> {
        if descriptor.size == 0 {
            return Err(Exception::Dom(
                "InvalidStateError",
                Utf16String::from_ascii(b"createBuffer: zero size"),
            ));
        }
        let id = next_object_id();
        push_command(&format!("buffer {} {} {}\n", id, descriptor.size, descriptor.usage));
        let size = descriptor.size;
        let usage = descriptor.usage;
        let mapped_at_creation = descriptor.mapped_at_creation;
        Ok(allocate(cx.vm(), |_| GPUBuffer::create(id, size, usage, mapped_at_creation)))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-createtexture (depth24plus and rgba8unorm)
    pub(crate) fn create_texture(
        &self,
        cx: &BrandedCallContext<'_>,
        descriptor: GPUTextureDescriptor,
    ) -> WebIdlResult<Ref<GPUTexture>> {
        GPUTexture::create_from_descriptor(cx.vm(), descriptor)
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-createsampler
    pub(crate) fn create_sampler(
        &self,
        cx: &BrandedCallContext<'_>,
        descriptor: GPUSamplerDescriptor,
    ) -> WebIdlResult<Ref<GPUSampler>> {
        let id = next_object_id();
        push_command(&format!(
            "sampler {} {} {} {} {}\n",
            id,
            descriptor.mag_filter.code(),
            descriptor.min_filter.code(),
            descriptor.address_mode_u.code(),
            descriptor.address_mode_v.code()
        ));
        Ok(allocate(cx.vm(), |_| GPUSampler::create(id)))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-createbindgrouplayout
    pub(crate) fn create_bind_group_layout(
        &self,
        cx: &BrandedCallContext<'_>,
        descriptor: GPUBindGroupLayoutDescriptor,
    ) -> WebIdlResult<Ref<GPUBindGroupLayout>> {
        if descriptor.entries.is_empty() {
            return Err(Exception::Dom(
                "NotSupportedError",
                Utf16String::from_ascii(b"createBindGroupLayout: empty entries"),
            ));
        }
        let id = next_object_id();
        let mut line = format!("bgl {}", id);
        // A3 prod: keep (binding, kind) in the object for the createBindGroup kind→usage gate.
        let mut kinds: Vec<(u32, u32)> = Vec::new();
        for entry in descriptor.entries.iter() {
            let kind = if entry.texture.is_some() {
                2u32
            } else if entry.sampler.is_some() {
                1u32
            } else if let Some(buffer) = entry.buffer.as_ref() {
                // A3: storage buffer bindings (3 = "storage" read_write, 4 = "read-only-storage");
                // anything else (default "uniform") stays kind 0.
                match utf16_to_utf8(&buffer.r#type).as_str() {
                    "storage" => 3u32,
                    "read-only-storage" => 4u32,
                    _ => 0u32,
                }
            } else {
                0u32
            };
            // A9: 4th field = hasDynamicOffset (1/0) for buffer bindings.
            let dynamic = entry.buffer.as_ref().map(|b| b.has_dynamic_offset).unwrap_or(false) as u32;
            kinds.push((entry.binding, kind));
            line.push_str(&format!(" {}:{}:{}:{}", entry.binding, entry.visibility, kind, dynamic));
        }
        line.push('\n');
        push_command(&line);
        Ok(allocate(cx.vm(), |_| GPUBindGroupLayout::create(id, kinds)))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-createpipelinelayout
    pub(crate) fn create_pipeline_layout(
        &self,
        cx: &BrandedCallContext<'_>,
        descriptor: GPUPipelineLayoutDescriptor<'_>,
    ) -> WebIdlResult<Ref<GPUPipelineLayout>> {
        let id = next_object_id();
        let mut line = format!("pl {}", id);
        for layout in descriptor.bind_group_layouts.values().iter() {
            line.push_str(&format!(" {}", layout.id()));
        }
        line.push('\n');
        push_command(&line);
        Ok(allocate(cx.vm(), |_| GPUPipelineLayout::create(id)))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-createbindgroup
    pub(crate) fn create_bind_group(
        &self,
        cx: &BrandedCallContext<'_>,
        descriptor: GPUBindGroupDescriptor<'_>,
    ) -> WebIdlResult<Ref<GPUBindGroup>> {
        let layout_id = descriptor.layout.id();
        let id = next_object_id();
        let mut line = format!("mkbg {} {}", id, layout_id);
        // A3 prod: kind→usage gate. A storage buffer binding (BGL kind 3 = "storage" read_write or
        // kind 4 = "read-only-storage") requires GPUBufferUsage.STORAGE (128) on the GPUBuffer; if it
        // is missing this is a validation error recorded in the current error scope (NOT a VM/
        // uncaptured error) and the bind group is not created (an invalid placeholder, id 0, is
        // returned — WebGPU also returns an invalid object for validation errors).
        let mut bad_usage = false;
        for entry in descriptor.entries.values().iter() {
            if let Some(buffer) = entry.buffer {
                if let Some(kind) = descriptor.layout.kind_of(entry.binding) {
                    if kind == 3 || kind == 4 {
                        if (buffer.usage_bits() & 128) == 0 {
                            self.record_validation_error(
                                cx,
                                format!(
                                    "createBindGroup: binding {} is a {} storage buffer binding, but the GPUBuffer usage 0x{:x} does not include GPUBufferUsage.STORAGE (128)",
                                    entry.binding,
                                    if kind == 4 { "read-only-storage" } else { "storage" },
                                    buffer.usage_bits()
                                ),
                            );
                            bad_usage = true;
                        }
                    }
                }
                line.push_str(&format!(
                    " {}:0:{}:{}:{}",
                    entry.binding,
                    buffer.id(),
                    entry.offset,
                    entry.size.unwrap_or(0)
                ));
            } else if let Some(sampler) = entry.sampler {
                line.push_str(&format!(" {}:1:{}:0:0", entry.binding, sampler.id()));
            } else if let Some(view) = entry.texture_view {
                line.push_str(&format!(
                    " {}:2:{}:0:0",
                    entry.binding,
                    view.texture_id().unwrap_or(0)
                ));
            } else {
                return Err(Exception::Dom(
                    "NotSupportedError",
                    Utf16String::from_ascii(b"createBindGroup: entry has no buffer, textureView or sampler"),
                ));
            }
        }
        if bad_usage {
            // Not sent to the VM: the validation error is already in the error scope / uncaptured path.
            return Ok(allocate(cx.vm(), |_| GPUBindGroup::create(0)));
        }
        line.push('\n');
        push_command(&line);
        Ok(allocate(cx.vm(), |_| GPUBindGroup::create(id)))
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-pusherrorscope
    pub(crate) fn push_error_scope(
        &self,
        _: &BrandedCallContext<'_>,
        filter: GPUErrorFilter,
    ) -> WebIdlResult<()> {
        self.error_scopes.borrow_mut().push(ErrorScope {
            filter: filter.code(),
            errors: Vec::new(),
        });
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-poperrorscope
    // I5: resolves with a GPUError carrying the recorded validation errors, or null when none.
    pub(crate) fn pop_error_scope(
        &self,
        cx: &BrandedCallContext<'_>,
        promise: StoredPromise,
    ) -> WebIdlResult<()> {
        let scope = self.error_scopes.borrow_mut().pop();
        let filter = scope.as_ref().map(|scope| scope.filter).unwrap_or(0);
        let mut errors = scope.map(|scope| scope.errors).unwrap_or_default();
        // I5: fetch the WGSL diagnostics of the shaders created since the last pop and record them in
        // this scope (validation = 0, internal = 2).
        let pending: Vec<u32> = core::mem::take(&mut *self.pending_shader_checks.borrow_mut());
        if filter == 0 || filter == 2 {
            for id in pending {
                if let Ok(messages) = shader_check(id) {
                    for message in messages {
                        if message.kind == 0 {
                            errors.push(format!(
                                "WGSL compilation failed: {} (line {}, col {})",
                                message.message, message.line, message.col
                            ));
                        }
                    }
                }
            }
        }
        // I6: wgpu validation / out-of-memory / internal errors recorded by the VM since the last pop.
        if let Ok(messages) = crate::web_gpu::errorscope_pop(filter) {
            errors.extend(messages);
        }
        if errors.is_empty() {
            promise.resolve(cx.vm(), crate::bindings::world::Value::NULL);
        } else {
            let message = errors.join("; ");
            let error = allocate(cx.vm(), |_| GPUError::create(Utf16String::from_utf8(&message)));
            promise.resolve(cx.vm(), error);
        }
        // A1: VM errors of filters that no remaining scope captures go to onuncapturederror.
        self.drain_uncaptured_errors(cx.vm(), cx.realm());
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpudevice-destroy
    // I6: releases the per-device resources in the compositor VM (buffers, textures, samplers, shaders,
    // pipelines, layouts, bind groups) and resolves device.lost with {reason: "destroyed", message}.
    // Canvas textures stay alive because the zero-copy layer samples them until resize/stop.
    pub(crate) fn destroy(&self, cx: &BrandedCallContext<'_>) -> WebIdlResult<()> {
        if self.destroyed.get() {
            return Ok(());
        }
        self.destroyed.set(true);
        let _ = crate::web_gpu::device_destroy();
        let promise = *self.lost_promise.borrow();
        if let Some(promise) = promise {
            let vm = cx.vm();
            let realm = cx.realm();
            let info = Object::create(vm, realm, Some(realm.intrinsics().object_prototype(vm)));
            info.create_data_property(
                vm,
                &PropertyKey::from_utf8("reason"),
                Value::from_string(PrimitiveString::create(vm, Utf16String::from_utf8("destroyed"))),
                None,
                None,
            )
            .must();
            info.create_data_property(
                vm,
                &PropertyKey::from_utf8("message"),
                Value::from_string(PrimitiveString::create(vm, Utf16String::from_utf8("GPUDevice.destroy() was called"))),
                None,
                None,
            )
            .must();
            promise.resolve(vm, Value::from_object(info));
        }
        Ok(())
    }

}
