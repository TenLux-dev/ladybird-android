// WebGPU Q6 PoC: wgpu 29 (Vulkan) offscreen render + readback, callable from C++/JNI.
//
// wgpu_poc_render()      : builds device/pipeline/texture/readback buffer, renders frame 0.
// wgpu_poc_render_next() : renders another frame with the same objects (loop benchmark).
//
// The C++ side (libwebgpu_poc.so) writes the returned RGBA rows (stride = bytes_per_row,
// 256-byte aligned = 4352 for 1080 px) into an AHardwareBuffer and hands it to the D2/Skia
// Vulkan path.

use std::collections::HashMap;
use std::sync::Mutex;
use std::time::Instant;

const CLEAR_R: f64 = 0.04;
const CLEAR_G: f64 = 0.05;
const CLEAR_B: f64 = 0.10;

#[repr(C)]
pub struct WgpuPocResult {
    pub ok: i32,
    pub width: u32,
    pub height: u32,
    pub bytes_per_row: u32,
    pub adapter_name: [u8; 128],
    pub backend: u32,
    pub device_type: u32,
    pub adapter_us: i64,
    pub device_us: i64,
    pub pipeline_us: i64,
    pub submit_us: i64,
    pub readback_us: i64,
    pub copy_us: i64,
    pub total_us: i64,
    pub center_r: u8,
    pub center_g: u8,
    pub center_b: u8,
    pub center_a: u8,
    pub corner_r: u8,
    pub corner_g: u8,
    pub corner_b: u8,
    pub error: [u8; 192],
}

// Per-frame statistics for the steady-state loop (wgpu_poc_render_next).
#[repr(C)]
pub struct WgpuPocFrame {
    pub ok: i32,
    pub submit_us: i64,
    pub readback_us: i64,
    pub copy_us: i64,
    pub total_us: i64,
    pub center_r: u8,
    pub center_g: u8,
    pub center_b: u8,
    pub center_a: u8,
    pub error: [u8; 160],
}

impl WgpuPocResult {
    fn zeroed() -> Self {
        Self {
            ok: 0,
            width: 0,
            height: 0,
            bytes_per_row: 0,
            adapter_name: [0; 128],
            backend: 0,
            device_type: 0,
            adapter_us: 0,
            device_us: 0,
            pipeline_us: 0,
            submit_us: 0,
            readback_us: 0,
            copy_us: 0,
            total_us: 0,
            center_r: 0,
            center_g: 0,
            center_b: 0,
            center_a: 0,
            corner_r: 0,
            corner_g: 0,
            corner_b: 0,
            error: [0; 192],
        }
    }
    fn fail(mut self, msg: &str) -> Self {
        let bytes = msg.as_bytes();
        let n = bytes.len().min(self.error.len() - 1);
        self.error[..n].copy_from_slice(&bytes[..n]);
        self.error[n] = 0;
        self
    }
}

impl WgpuPocFrame {
    fn zeroed() -> Self {
        Self {
            ok: 0,
            submit_us: 0,
            readback_us: 0,
            copy_us: 0,
            total_us: 0,
            center_r: 0,
            center_g: 0,
            center_b: 0,
            center_a: 0,
            error: [0; 160],
        }
    }
    fn fail(mut self, msg: &str) -> Self {
        let bytes = msg.as_bytes();
        let n = bytes.len().min(self.error.len() - 1);
        self.error[..n].copy_from_slice(&bytes[..n]);
        self.error[n] = 0;
        self
    }
}

struct GpuState {
    instance: wgpu::Instance,
    adapter: wgpu::Adapter,
    device: wgpu::Device,
    queue: wgpu::Queue,
    pipeline: wgpu::RenderPipeline,
    texture: wgpu::Texture,
    view: wgpu::TextureView,
    readback: wgpu::Buffer,
    width: u32,
    height: u32,
    bpr: u32,
}

static STATE: Mutex<Option<GpuState>> = Mutex::new(None);

fn copy_str(dst: &mut [u8], s: &str) {
    let bytes = s.as_bytes();
    let n = bytes.len().min(dst.len() - 1);
    dst[..n].copy_from_slice(&bytes[..n]);
    dst[n] = 0;
}

fn align_up(v: u32, a: u32) -> u32 {
    (v + a - 1) / a * a
}

struct FrameOut {
    ok: bool,
    submit_us: i64,
    readback_us: i64,
    copy_us: i64,
    total_us: i64,
    center: [u8; 4],
    corner: [u8; 3],
    error: String,
}

fn draw_and_readback(state: &GpuState, out_ptr: *mut u8, out_len: usize) -> FrameOut {
    let t0 = Instant::now();
    let needed = state.bpr as usize * state.height as usize;
    let mut out = FrameOut {
        ok: false,
        submit_us: 0,
        readback_us: 0,
        copy_us: 0,
        total_us: 0,
        center: [0; 4],
        corner: [0; 3],
        error: String::new(),
    };
    if out_ptr.is_null() || out_len < needed {
        out.error = "output buffer too small / null".into();
        return out;
    }

    let mut encoder = state.device.create_command_encoder(&wgpu::CommandEncoderDescriptor { label: Some("tri-enc") });
    {
        let mut rp = encoder.begin_render_pass(&wgpu::RenderPassDescriptor {
            label: Some("tri-pass"),
            color_attachments: &[Some(wgpu::RenderPassColorAttachment {
                view: &state.view,
                depth_slice: None,
                resolve_target: None,
                ops: wgpu::Operations {
                    load: wgpu::LoadOp::Clear(wgpu::Color { r: CLEAR_R, g: CLEAR_G, b: CLEAR_B, a: 1.0 }),
                    store: wgpu::StoreOp::Store,
                },
            })],
            depth_stencil_attachment: None,
            timestamp_writes: None,
            occlusion_query_set: None,
            multiview_mask: None,
        });
        rp.set_pipeline(&state.pipeline);
        rp.draw(0..3, 0..1);
    }
    encoder.copy_texture_to_buffer(
        wgpu::TexelCopyTextureInfo {
            texture: &state.texture,
            mip_level: 0,
            origin: wgpu::Origin3d::ZERO,
            aspect: wgpu::TextureAspect::All,
        },
        wgpu::TexelCopyBufferInfo {
            buffer: &state.readback,
            layout: wgpu::TexelCopyBufferLayout {
                offset: 0,
                bytes_per_row: Some(state.bpr),
                rows_per_image: None,
            },
        },
        wgpu::Extent3d { width: state.width, height: state.height, depth_or_array_layers: 1 },
    );
    state.queue.submit(Some(encoder.finish()));
    let t_submit = Instant::now();

    state.readback.slice(..).map_async(wgpu::MapMode::Read, |_res| {});
    let _ = state.device.poll(wgpu::PollType::Wait { submission_index: None, timeout: None });
    let t_readback = Instant::now();

    let bytes = state.readback.slice(..).get_mapped_range();
    let px: &[u8] = &bytes;
    let center = state.height as usize / 2 * state.bpr as usize + state.width as usize / 2 * 4;
    out.center = [px[center], px[center + 1], px[center + 2], px[center + 3]];
    out.corner = [px[0], px[1], px[2]];

    // Copy to the caller's buffer with the aligned stride (rows of width*4 bytes, gap to bpr).
    unsafe {
        let dst = std::slice::from_raw_parts_mut(out_ptr, needed);
        dst.copy_from_slice(px);
    }
    drop(bytes);
    state.readback.unmap();
    let t_copy = Instant::now();

    out.ok = true;
    out.submit_us = (t_submit - t0).as_micros() as i64;
    out.readback_us = (t_readback - t_submit).as_micros() as i64;
    out.copy_us = (t_copy - t_readback).as_micros() as i64;
    out.total_us = (t_copy - t0).as_micros() as i64;
    out
}

#[no_mangle]
pub extern "C" fn wgpu_poc_render(
    width: u32,
    height: u32,
    out_ptr: *mut u8,
    out_len: usize,
) -> WgpuPocResult {
    let t_total = Instant::now();
    let mut res = WgpuPocResult::zeroed();
    res.width = width;
    res.height = height;

    if out_ptr.is_null() || width == 0 || height == 0 {
        return res.fail("wgpu_poc_render: bad arguments");
    }
    let bpr = align_up(width * 4, 256);
    res.bytes_per_row = bpr;
    let needed = bpr as usize * height as usize;
    if out_len < needed {
        return res.fail("wgpu_poc_render: output buffer too small");
    }

    let source = include_str!("tri.wgsl");

    let t0 = Instant::now();
    let instance = wgpu::Instance::new(wgpu::InstanceDescriptor {
        backends: wgpu::Backends::VULKAN,
        flags: wgpu::InstanceFlags::empty(),
        memory_budget_thresholds: wgpu::MemoryBudgetThresholds::default(),
        backend_options: wgpu::BackendOptions::default(),
        display: None,
    });

    let adapter = match pollster::block_on(instance.request_adapter(&wgpu::RequestAdapterOptions {
        power_preference: wgpu::PowerPreference::LowPower,
        compatible_surface: None,
        force_fallback_adapter: false,
    })) {
        Ok(a) => a,
        Err(e) => return res.fail(&format!("request_adapter failed: {e:?}")),
    };
    let t_adapter = Instant::now();
    res.adapter_us = (t_adapter - t0).as_micros() as i64;

    let info = adapter.get_info();
    copy_str(&mut res.adapter_name, &info.name);
    res.backend = info.backend as u32;
    res.device_type = info.device_type as u32;

    let desc = wgpu::DeviceDescriptor {
        label: Some("poc-device"),
        required_features: wgpu::Features::empty(),
        required_limits: adapter.limits(),
        memory_hints: wgpu::MemoryHints::Performance,
        trace: wgpu::Trace::Off,
        experimental_features: wgpu::ExperimentalFeatures::default(),
    };
    let (device, queue) = match pollster::block_on(adapter.request_device(&desc)) {
        Ok(d) => d,
        Err(e) => return res.fail(&format!("request_device failed: {e:?}")),
    };
    // I6: wgpu validation/OOM/internal errors are routed to the VM error log (errorscope_pop) instead
    // of panicking the layer thread.
    device.on_uncaptured_error(std::sync::Arc::new(|err: wgpu::Error| {
        webgpu_vm_record_wgpu_error(err);
    }));
    let t_device = Instant::now();
    res.device_us = (t_device - t_adapter).as_micros() as i64;

    let shader = device.create_shader_module(wgpu::ShaderModuleDescriptor {
        label: Some("tri.wgsl"),
        source: wgpu::ShaderSource::Wgsl(source.into()),
    });

    let pipeline = device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
        label: Some("tri-pipeline"),
        layout: None,
        vertex: wgpu::VertexState {
            module: &shader,
            entry_point: Some("vs_main"),
            compilation_options: Default::default(),
            buffers: &[],
        },
        fragment: Some(wgpu::FragmentState {
            module: &shader,
            entry_point: Some("fs_main"),
            compilation_options: Default::default(),
            targets: &[Some(wgpu::ColorTargetState {
                format: wgpu::TextureFormat::Rgba8Unorm,
                blend: None,
                write_mask: wgpu::ColorWrites::ALL,
            })],
        }),
        primitive: wgpu::PrimitiveState {
            topology: wgpu::PrimitiveTopology::TriangleList,
            ..Default::default()
        },
        depth_stencil: None,
        multisample: wgpu::MultisampleState::default(),
        multiview_mask: None,
        cache: None,
    });
    let t_pipeline = Instant::now();
    res.pipeline_us = (t_pipeline - t_device).as_micros() as i64;

    let texture = device.create_texture(&wgpu::TextureDescriptor {
        label: Some("tri-color"),
        size: wgpu::Extent3d { width, height, depth_or_array_layers: 1 },
        mip_level_count: 1,
        sample_count: 1,
        dimension: wgpu::TextureDimension::D2,
        format: wgpu::TextureFormat::Rgba8Unorm,
        usage: wgpu::TextureUsages::RENDER_ATTACHMENT | wgpu::TextureUsages::COPY_SRC,
        view_formats: &[],
    });
    let view = texture.create_view(&wgpu::TextureViewDescriptor::default());

    let readback = device.create_buffer(&wgpu::BufferDescriptor {
        label: Some("readback"),
        size: needed as u64,
        usage: wgpu::BufferUsages::COPY_DST | wgpu::BufferUsages::MAP_READ,
        mapped_at_creation: false,
    });

    let state = GpuState { instance, adapter, device, queue, pipeline, texture, view, readback, width, height, bpr };
    let frame = draw_and_readback(&state, out_ptr, out_len);
    if !frame.ok {
        return res.fail(&frame.error);
    }
    res.submit_us = frame.submit_us;
    res.readback_us = frame.readback_us;
    res.copy_us = frame.copy_us;
    res.center_r = frame.center[0];
    res.center_g = frame.center[1];
    res.center_b = frame.center[2];
    res.center_a = frame.center[3];
    res.corner_r = frame.corner[0];
    res.corner_g = frame.corner[1];
    res.corner_b = frame.corner[2];
    res.total_us = (Instant::now() - t_total).as_micros() as i64;

    let mut guard = STATE.lock().unwrap_or_else(|e| e.into_inner());
    *guard = Some(state);

    res.ok = 1;
    res
}

#[no_mangle]
pub extern "C" fn wgpu_poc_render_next(out_ptr: *mut u8, out_len: usize) -> WgpuPocFrame {
    let mut f = WgpuPocFrame::zeroed();
    let guard = STATE.lock().unwrap_or_else(|e| e.into_inner());
    let Some(state) = guard.as_ref() else {
        return f.fail("wgpu_poc_render_next: wgpu_poc_render was not called");
    };
    let frame = draw_and_readback(state, out_ptr, out_len);
    if !frame.ok {
        return f.fail(&frame.error);
    }
    f.ok = 1;
    f.submit_us = frame.submit_us;
    f.readback_us = frame.readback_us;
    f.copy_us = frame.copy_us;
    f.total_us = frame.total_us;
    f.center_r = frame.center[0];
    f.center_g = frame.center[1];
    f.center_b = frame.center[2];
    f.center_a = frame.center[3];
    f
}

#[no_mangle]
pub extern "C" fn wgpu_poc_release() {
    let mut guard = STATE.lock().unwrap_or_else(|e| e.into_inner());
    *guard = None;
}

// ---- zero-copy step 1 probe (Q6, 0.5+ path): what raw Vulkan handles does wgpu 29 expose? ----
//
// wgpu::Texture::as_hal::<Vulkan>() -> hal::vulkan::Texture::raw_handle() -> vk::Image
// wgpu::Queue::as_hal::<Vulkan>()   -> hal::vulkan::Queue::as_raw() -> vk::Queue
//                                   -> hal::vulkan::Queue::raw_device() -> &ash::Device -> vk::Device
// wgpu::Device/Adapter/Instance::as_hal::<Vulkan>() exist too, but hal::vulkan::{Device,Adapter,Instance}
// expose no public raw getters for VkPhysicalDevice / queue family index in 29.0.4.
#[repr(C)]
pub struct WgpuPocHalProbe {
    pub ok: i32,
    pub has_instance_hal: i32,
    pub has_adapter_hal: i32,
    pub has_device_hal: i32,
    pub has_queue_hal: i32,
    pub has_texture_hal: i32,
    pub vk_image: u64,
    pub vk_instance: u64,
    pub vk_physical_device: u64,
    pub vk_device: u64,
    pub vk_queue: u64,
    pub queue_family_index: i32,
    pub queue_index: i32,
    pub error: [u8; 192],
}

impl WgpuPocHalProbe {
    fn zeroed() -> Self {
        Self {
            ok: 0,
            has_instance_hal: 0,
            has_adapter_hal: 0,
            has_device_hal: 0,
            has_queue_hal: 0,
            has_texture_hal: 0,
            vk_image: 0,
            vk_instance: 0,
            vk_physical_device: 0,
            vk_device: 0,
            vk_queue: 0,
            queue_family_index: -1,
            queue_index: -1,
            error: [0; 192],
        }
    }
    fn fail(mut self, msg: &str) -> Self {
        let bytes = msg.as_bytes();
        let n = bytes.len().min(self.error.len() - 1);
        self.error[..n].copy_from_slice(&bytes[..n]);
        self.error[n] = 0;
        self
    }
}

#[no_mangle]
pub extern "C" fn wgpu_poc_hal_probe() -> WgpuPocHalProbe {
    use ash::vk::Handle as _;
    let mut p = WgpuPocHalProbe::zeroed();
    let guard = STATE.lock().unwrap_or_else(|e| e.into_inner());
    let Some(state) = guard.as_ref() else {
        return p.fail("wgpu_poc_hal_probe: state not initialized (call wgpu_poc_render first)");
    };
    unsafe {
        if let Some(instance) = state.instance.as_hal::<wgpu::hal::api::Vulkan>() {
            p.has_instance_hal = 1;
            // Instance::shared_instance() -> InstanceShared::raw_instance() -> ash::Instance::handle()
            p.vk_instance = instance.shared_instance().raw_instance().handle().as_raw();
        }
        if let Some(adapter) = state.adapter.as_hal::<wgpu::hal::api::Vulkan>() {
            p.has_adapter_hal = 1;
            p.vk_physical_device = adapter.raw_physical_device().as_raw();
        }
        if let Some(device) = state.device.as_hal::<wgpu::hal::api::Vulkan>() {
            p.has_device_hal = 1;
            p.vk_device = device.raw_device().handle().as_raw();
            p.vk_physical_device = device.raw_physical_device().as_raw();
            p.vk_queue = device.raw_queue().as_raw();
            p.queue_family_index = device.queue_family_index() as i32;
            p.queue_index = device.queue_index() as i32;
        }
        if let Some(queue) = state.queue.as_hal::<wgpu::hal::api::Vulkan>() {
            p.has_queue_hal = 1;
            if p.vk_queue == 0 {
                p.vk_queue = queue.as_raw().as_raw();
            }
            if p.vk_device == 0 {
                p.vk_device = queue.raw_device().handle().as_raw();
            }
        }
        if let Some(texture) = state.texture.as_hal::<wgpu::hal::api::Vulkan>() {
            p.has_texture_hal = 1;
            p.vk_image = texture.raw_handle().as_raw();
        }
    }
    p.ok = 1;
    p
}

// ---- zero-copy step 2/3 + A1: "one VkDevice" offscreen prototype with a rotating 3D cube ----
//
// wgpu renders a spinning, perspective-projected cube (vertex + index buffers, depth buffer,
// per-frame MVP uniform) into texture T. Texture T and an empty texture S are handed to the C++
// side as raw VkImage handles on wgpu's own VkInstance/VkPhysicalDevice/VkDevice/VkQueue.
// wgpu_poc_zc_resize() recreates T/S/depth at a new size (the Limes layer calls it with the
// SurfaceView swapchain extent, so portrait 1080x2328 and landscape 2328x1008 both get a
// correctly-proportioned cube). wgpu_poc_zc_render_t() renders the next animation frame.

struct ZcState {
    device: wgpu::Device,
    queue: wgpu::Queue,
    texture_t: wgpu::Texture,
    texture_s: wgpu::Texture,
    view_t: wgpu::TextureView,
    view_s: wgpu::TextureView,
    _depth_texture: wgpu::Texture,
    depth_view: wgpu::TextureView,
    pipeline: wgpu::RenderPipeline,
    uniform_buffer: wgpu::Buffer,
    bind_group: wgpu::BindGroup,
    vertex_buffer: wgpu::Buffer,
    index_buffer: wgpu::Buffer,
    index_count: u32,
    width: u32,
    height: u32,
    start_time: Instant,
    frame_index: u64,
    phase_deg: f32,
}

static ZC_STATE: Mutex<Option<ZcState>> = Mutex::new(None);

#[repr(C)]
pub struct WgpuPocZc {
    pub ok: i32,
    pub width: u32,
    pub height: u32,
    pub api_version: u32,
    pub vk_instance: u64,
    pub vk_physical_device: u64,
    pub vk_device: u64,
    pub vk_queue: u64,
    pub queue_family_index: u32,
    pub pad: u32,
    pub image_t: u64,
    pub image_s: u64,
    pub error: [u8; 192],
}

impl WgpuPocZc {
    fn zeroed() -> Self {
        Self {
            ok: 0,
            width: 0,
            height: 0,
            api_version: 0,
            vk_instance: 0,
            vk_physical_device: 0,
            vk_device: 0,
            vk_queue: 0,
            queue_family_index: 0,
            pad: 0,
            image_t: 0,
            image_s: 0,
            error: [0; 192],
        }
    }
    fn fail(mut self, msg: &str) -> Self {
        let bytes = msg.as_bytes();
        let n = bytes.len().min(self.error.len() - 1);
        self.error[..n].copy_from_slice(&bytes[..n]);
        self.error[n] = 0;
        self
    }
}

const CUBE_WGSL: &str = r#"
struct Uniforms {
    mvp: mat4x4<f32>,
};
@group(0) @binding(0) var<uniform> u: Uniforms;

struct VsOut {
    @builtin(position) position: vec4<f32>,
    @location(0) color: vec3<f32>,
};

@vertex
fn vs_main(@location(0) position: vec3<f32>, @location(1) color: vec3<f32>) -> VsOut {
    var out: VsOut;
    out.position = u.mvp * vec4<f32>(position, 1.0);
    out.color = color;
    return out;
}

@fragment
fn fs_main(in: VsOut) -> @location(0) vec4<f32> {
    return vec4<f32>(in.color, 1.0);
}
"#;

// Cube: 24 vertices (position vec3 + color vec3), 6 faces with distinct colors; 36 u16 indices.
#[rustfmt::skip]
const CUBE_VERTICES: [[f32; 6]; 24] = [
    // +Z
    [-1.0, -1.0,  1.0, 0.95, 0.25, 0.25], [ 1.0, -1.0,  1.0, 0.95, 0.25, 0.25], [ 1.0,  1.0,  1.0, 0.95, 0.25, 0.25], [-1.0,  1.0,  1.0, 0.95, 0.25, 0.25],
    // -Z
    [ 1.0, -1.0, -1.0, 0.25, 0.55, 0.95], [-1.0, -1.0, -1.0, 0.25, 0.55, 0.95], [-1.0,  1.0, -1.0, 0.25, 0.55, 0.95], [ 1.0,  1.0, -1.0, 0.25, 0.55, 0.95],
    // +X
    [ 1.0, -1.0,  1.0, 0.25, 0.85, 0.35], [ 1.0, -1.0, -1.0, 0.25, 0.85, 0.35], [ 1.0,  1.0, -1.0, 0.25, 0.85, 0.35], [ 1.0,  1.0,  1.0, 0.25, 0.85, 0.35],
    // -X
    [-1.0, -1.0, -1.0, 0.95, 0.75, 0.20], [-1.0, -1.0,  1.0, 0.95, 0.75, 0.20], [-1.0,  1.0,  1.0, 0.95, 0.75, 0.20], [-1.0,  1.0, -1.0, 0.95, 0.75, 0.20],
    // +Y
    [-1.0,  1.0,  1.0, 0.55, 0.35, 0.95], [ 1.0,  1.0,  1.0, 0.55, 0.35, 0.95], [ 1.0,  1.0, -1.0, 0.55, 0.35, 0.95], [-1.0,  1.0, -1.0, 0.55, 0.35, 0.95],
    // -Y
    [-1.0, -1.0, -1.0, 0.95, 0.40, 0.80], [ 1.0, -1.0, -1.0, 0.95, 0.40, 0.80], [ 1.0, -1.0,  1.0, 0.95, 0.40, 0.80], [-1.0, -1.0,  1.0, 0.95, 0.40, 0.80],
];

#[rustfmt::skip]
const CUBE_INDICES: [u16; 36] = [
    0, 1, 2, 0, 2, 3,
    4, 5, 6, 4, 6, 7,
    8, 9, 10, 8, 10, 11,
    12, 13, 14, 12, 14, 15,
    16, 17, 18, 16, 18, 19,
    20, 21, 22, 20, 22, 23,
];

fn mat4_mul(a: [f32; 16], b: [f32; 16]) -> [f32; 16] {
    let mut r = [0.0f32; 16];
    let mut c = 0;
    while c < 4 {
        let mut row = 0;
        while row < 4 {
            let mut s = 0.0f32;
            let mut k = 0;
            while k < 4 {
                s += a[k * 4 + row] * b[c * 4 + k];
                k += 1;
            }
            r[c * 4 + row] = s;
            row += 1;
        }
        c += 1;
    }
    r
}

fn perspective_matrix(fov_y_rad: f32, aspect: f32, znear: f32, zfar: f32) -> [f32; 16] {
    let f = 1.0 / (fov_y_rad * 0.5).tan();
    [
        f / aspect, 0.0, 0.0, 0.0,
        0.0, f, 0.0, 0.0,
        0.0, 0.0, zfar / (znear - zfar), -1.0,
        0.0, 0.0, (zfar * znear) / (znear - zfar), 0.0,
    ]
}

fn rotation_y(angle: f32) -> [f32; 16] {
    let (s, c) = angle.sin_cos();
    [c, 0.0, -s, 0.0, 0.0, 1.0, 0.0, 0.0, s, 0.0, c, 0.0, 0.0, 0.0, 0.0, 1.0]
}

fn rotation_x(angle: f32) -> [f32; 16] {
    let (s, c) = angle.sin_cos();
    [1.0, 0.0, 0.0, 0.0, 0.0, c, s, 0.0, 0.0, -s, c, 0.0, 0.0, 0.0, 0.0, 1.0]
}

fn translation(x: f32, y: f32, z: f32) -> [f32; 16] {
    [1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, x, y, z, 1.0]
}

fn zc_make_textures(device: &wgpu::Device, width: u32, height: u32) -> (wgpu::Texture, wgpu::Texture, wgpu::TextureView, wgpu::TextureView, wgpu::Texture, wgpu::TextureView) {
    let usage = wgpu::TextureUsages::RENDER_ATTACHMENT
        | wgpu::TextureUsages::TEXTURE_BINDING
        | wgpu::TextureUsages::COPY_SRC
        | wgpu::TextureUsages::COPY_DST;
    let make_color = |label: &'static str| {
        device.create_texture(&wgpu::TextureDescriptor {
            label: Some(label),
            size: wgpu::Extent3d { width, height, depth_or_array_layers: 1 },
            mip_level_count: 1,
            sample_count: 1,
            dimension: wgpu::TextureDimension::D2,
            format: wgpu::TextureFormat::Rgba8Unorm,
            usage,
            view_formats: &[],
        })
    };
    let texture_t = make_color("zc-cube-color");
    let texture_s = make_color("zc-skia-target");
    let view_t = texture_t.create_view(&wgpu::TextureViewDescriptor::default());
    let view_s = texture_s.create_view(&wgpu::TextureViewDescriptor::default());
    let depth_texture = device.create_texture(&wgpu::TextureDescriptor {
        label: Some("zc-cube-depth"),
        size: wgpu::Extent3d { width, height, depth_or_array_layers: 1 },
        mip_level_count: 1,
        sample_count: 1,
        dimension: wgpu::TextureDimension::D2,
        format: wgpu::TextureFormat::Depth32Float,
        usage: wgpu::TextureUsages::RENDER_ATTACHMENT,
        view_formats: &[],
    });
    let depth_view = depth_texture.create_view(&wgpu::TextureViewDescriptor::default());
    (texture_t, texture_s, view_t, view_s, depth_texture, depth_view)
}

fn zc_build_pipeline(device: &wgpu::Device) -> (wgpu::RenderPipeline, wgpu::BindGroupLayout) {
    let shader = device.create_shader_module(wgpu::ShaderModuleDescriptor {
        label: Some("zc-cube.wgsl"),
        source: wgpu::ShaderSource::Wgsl(CUBE_WGSL.into()),
    });
    let bind_group_layout = device.create_bind_group_layout(&wgpu::BindGroupLayoutDescriptor {
        label: Some("zc-cube-bgl"),
        entries: &[wgpu::BindGroupLayoutEntry {
            binding: 0,
            visibility: wgpu::ShaderStages::VERTEX,
            ty: wgpu::BindingType::Buffer {
                ty: wgpu::BufferBindingType::Uniform,
                has_dynamic_offset: false,
                min_binding_size: None,
            },
            count: None,
        }],
    });
    let pipeline_layout = device.create_pipeline_layout(&wgpu::PipelineLayoutDescriptor {
        label: Some("zc-cube-pl"),
        bind_group_layouts: &[Some(&bind_group_layout)],
        immediate_size: 0,
    });
    let pipeline = device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
        label: Some("zc-cube-pipeline"),
        layout: Some(&pipeline_layout),
        vertex: wgpu::VertexState {
            module: &shader,
            entry_point: Some("vs_main"),
            compilation_options: Default::default(),
            buffers: &[wgpu::VertexBufferLayout {
                array_stride: 24,
                step_mode: wgpu::VertexStepMode::Vertex,
                attributes: &[
                    wgpu::VertexAttribute { format: wgpu::VertexFormat::Float32x3, offset: 0, shader_location: 0 },
                    wgpu::VertexAttribute { format: wgpu::VertexFormat::Float32x3, offset: 12, shader_location: 1 },
                ],
            }],
        },
        fragment: Some(wgpu::FragmentState {
            module: &shader,
            entry_point: Some("fs_main"),
            compilation_options: Default::default(),
            targets: &[Some(wgpu::ColorTargetState {
                format: wgpu::TextureFormat::Rgba8Unorm,
                blend: None,
                write_mask: wgpu::ColorWrites::ALL,
            })],
        }),
        primitive: wgpu::PrimitiveState {
            topology: wgpu::PrimitiveTopology::TriangleList,
            ..Default::default()
        },
        depth_stencil: Some(wgpu::DepthStencilState {
            format: wgpu::TextureFormat::Depth32Float,
            depth_write_enabled: Some(true),
            depth_compare: Some(wgpu::CompareFunction::Less),
            stencil: wgpu::StencilState::default(),
            bias: wgpu::DepthBiasState::default(),
        }),
        multisample: wgpu::MultisampleState::default(),
        multiview_mask: None,
        cache: None,
    });
    (pipeline, bind_group_layout)
}

// Renders the next animation frame of the cube into T (color) with depth testing. Updates the
// MVP uniform from the time since the texture was created.
fn zc_render_frame(state: &mut ZcState) -> f32 {
    state.frame_index += 1;
    let t = state.start_time.elapsed().as_secs_f32();
    let yaw = t * 1.05;
    let pitch = 0.55 + t * 0.52;
    let roll = 0.18 * (t * 0.7).sin();
    let phase_deg = (yaw.to_degrees()) % 360.0;
    state.phase_deg = phase_deg;

    let aspect = state.width as f32 / state.height as f32;
    // Fit the cube to the smaller dimension so portrait (0.46) and landscape (2.3) both look right.
    let fit = 2.0f32 * aspect.min(1.0);
    let fov_y = 2.0 * (1.0 / fit).atan();
    let proj = perspective_matrix(fov_y, aspect, 0.1, 100.0);
    let view = translation(0.0, 0.0, -4.2);
    let model = mat4_mul(rotation_y(yaw), mat4_mul(rotation_x(pitch), rotation_z(roll)));
    let mvp = mat4_mul(proj, mat4_mul(view, model));
    let bytes: [u8; 64] = unsafe { std::mem::transmute(mvp) };
    state.queue.write_buffer(&state.uniform_buffer, 0, &bytes);

    let mut encoder = state.device.create_command_encoder(&wgpu::CommandEncoderDescriptor { label: Some("zc-cube-enc") });
    {
        let mut rp = encoder.begin_render_pass(&wgpu::RenderPassDescriptor {
            label: Some("zc-cube-pass"),
            color_attachments: &[Some(wgpu::RenderPassColorAttachment {
                view: &state.view_t,
                depth_slice: None,
                resolve_target: None,
                ops: wgpu::Operations {
                    load: wgpu::LoadOp::Clear(wgpu::Color { r: 0.03, g: 0.04, b: 0.09, a: 1.0 }),
                    store: wgpu::StoreOp::Store,
                },
            })],
            depth_stencil_attachment: Some(wgpu::RenderPassDepthStencilAttachment {
                view: &state.depth_view,
                depth_ops: Some(wgpu::Operations {
                    load: wgpu::LoadOp::Clear(1.0),
                    store: wgpu::StoreOp::Store,
                }),
                stencil_ops: None,
            }),
            timestamp_writes: None,
            occlusion_query_set: None,
            multiview_mask: None,
        });
        rp.set_pipeline(&state.pipeline);
        rp.set_bind_group(0, &state.bind_group, &[]);
        rp.set_vertex_buffer(0, state.vertex_buffer.slice(..));
        rp.set_index_buffer(state.index_buffer.slice(..), wgpu::IndexFormat::Uint16);
        rp.draw_indexed(0..state.index_count, 0, 0..1);
    }
    state.queue.submit(Some(encoder.finish()));
    let _ = state.device.poll(wgpu::PollType::Wait { submission_index: None, timeout: None });
    phase_deg
}

fn rotation_z(angle: f32) -> [f32; 16] {
    let (s, c) = angle.sin_cos();
    [c, s, 0.0, 0.0, -s, c, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0]
}

fn zc_create_state(state: &GpuState, width: u32, height: u32) -> ZcState {
    let (texture_t, texture_s, view_t, view_s, depth_texture, depth_view) = zc_make_textures(&state.device, width, height);
    let (pipeline, bind_group_layout) = zc_build_pipeline(&state.device);
    let uniform_buffer = state.device.create_buffer(&wgpu::BufferDescriptor {
        label: Some("zc-cube-mvp"),
        size: 64,
        usage: wgpu::BufferUsages::UNIFORM | wgpu::BufferUsages::COPY_DST,
        mapped_at_creation: false,
    });
    let bind_group = state.device.create_bind_group(&wgpu::BindGroupDescriptor {
        label: Some("zc-cube-bg"),
        layout: &bind_group_layout,
        entries: &[wgpu::BindGroupEntry { binding: 0, resource: uniform_buffer.as_entire_binding() }],
    });
    let vertex_buffer = state.device.create_buffer(&wgpu::BufferDescriptor {
        label: Some("zc-cube-vertices"),
        size: std::mem::size_of_val(&CUBE_VERTICES) as u64,
        usage: wgpu::BufferUsages::VERTEX | wgpu::BufferUsages::COPY_DST,
        mapped_at_creation: true,
    });
    {
        let mut view = vertex_buffer.slice(..).get_mapped_range_mut();
        let src: &[u8] = unsafe { std::slice::from_raw_parts(CUBE_VERTICES.as_ptr() as *const u8, std::mem::size_of_val(&CUBE_VERTICES)) };
        view.copy_from_slice(src);
    }
    vertex_buffer.unmap();
    let index_buffer = state.device.create_buffer(&wgpu::BufferDescriptor {
        label: Some("zc-cube-indices"),
        size: std::mem::size_of_val(&CUBE_INDICES) as u64,
        usage: wgpu::BufferUsages::INDEX | wgpu::BufferUsages::COPY_DST,
        mapped_at_creation: true,
    });
    {
        let mut view = index_buffer.slice(..).get_mapped_range_mut();
        let src: &[u8] = unsafe { std::slice::from_raw_parts(CUBE_INDICES.as_ptr() as *const u8, std::mem::size_of_val(&CUBE_INDICES)) };
        view.copy_from_slice(src);
    }
    index_buffer.unmap();
    ZcState {
        device: state.device.clone(),
        queue: state.queue.clone(),
        texture_t,
        texture_s,
        view_t,
        view_s,
        _depth_texture: depth_texture,
        depth_view,
        pipeline,
        uniform_buffer,
        bind_group,
        vertex_buffer,
        index_buffer,
        index_count: CUBE_INDICES.len() as u32,
        width,
        height,
        start_time: Instant::now(),
        frame_index: 0,
        phase_deg: 0.0,
    }
}

fn zc_fill_handles(state: &GpuState, zc_state: &ZcState, out: &mut WgpuPocZc) -> bool {
    use ash::vk::Handle as _;
    unsafe {
        let Some(hal_inst) = state.instance.as_hal::<wgpu::hal::api::Vulkan>() else {
            return false;
        };
        out.api_version = hal_inst.shared_instance().instance_api_version();
        out.vk_instance = hal_inst.shared_instance().raw_instance().handle().as_raw();
        let Some(hal_dev) = state.device.as_hal::<wgpu::hal::api::Vulkan>() else {
            return false;
        };
        out.vk_device = hal_dev.raw_device().handle().as_raw();
        out.vk_physical_device = hal_dev.raw_physical_device().as_raw();
        out.vk_queue = hal_dev.raw_queue().as_raw();
        out.queue_family_index = hal_dev.queue_family_index();
        let Some(hal_t) = zc_state.texture_t.as_hal::<wgpu::hal::api::Vulkan>() else {
            return false;
        };
        out.image_t = hal_t.raw_handle().as_raw();
        let Some(hal_s) = zc_state.texture_s.as_hal::<wgpu::hal::api::Vulkan>() else {
            return false;
        };
        out.image_s = hal_s.raw_handle().as_raw();
    }
    out.width = zc_state.width;
    out.height = zc_state.height;
    true
}

#[no_mangle]
pub extern "C" fn wgpu_poc_zc_setup(width: u32, height: u32) -> WgpuPocZc {
    let mut out = WgpuPocZc::zeroed();
    out.width = width;
    out.height = height;
    let guard = STATE.lock().unwrap_or_else(|e| e.into_inner());
    let Some(state) = guard.as_ref() else {
        return out.fail("wgpu_poc_zc_setup: state not initialized (call wgpu_poc_render first)");
    };
    let mut zc_state = zc_create_state(state, width, height);
    zc_render_frame(&mut zc_state);
    if !zc_fill_handles(state, &zc_state, &mut out) {
        return out.fail("wgpu_poc_zc_setup: failed to obtain raw Vk handles for the 3D target");
    }
    let mut zc = ZC_STATE.lock().unwrap_or_else(|e| e.into_inner());
    *zc = Some(zc_state);
    out.ok = 1;
    out
}

// Recreates the 3D render target (color + depth) at a new size and returns fresh raw handles.
#[no_mangle]
pub extern "C" fn wgpu_poc_zc_resize(width: u32, height: u32) -> WgpuPocZc {
    let mut out = WgpuPocZc::zeroed();
    out.width = width;
    out.height = height;
    if width == 0 || height == 0 {
        return out.fail("wgpu_poc_zc_resize: bad size");
    }
    let guard = STATE.lock().unwrap_or_else(|e| e.into_inner());
    let Some(state) = guard.as_ref() else {
        return out.fail("wgpu_poc_zc_resize: state not initialized");
    };
    let mut zc_guard = ZC_STATE.lock().unwrap_or_else(|e| e.into_inner());
    let Some(zc_state) = zc_guard.as_mut() else {
        return out.fail("wgpu_poc_zc_resize: zc state not initialized (call wgpu_poc_zc_setup first)");
    };
    if zc_state.width == width && zc_state.height == height {
        // Same size: nothing to recreate.
        if !zc_fill_handles(state, zc_state, &mut out) {
            return out.fail("wgpu_poc_zc_resize: handle fill failed");
        }
        out.ok = 1;
        return out;
    }
    let (texture_t, texture_s, view_t, view_s, depth_texture, depth_view) = zc_make_textures(&zc_state.device, width, height);
    zc_state.texture_t = texture_t;
    zc_state.texture_s = texture_s;
    zc_state.view_t = view_t;
    zc_state.view_s = view_s;
    zc_state._depth_texture = depth_texture;
    zc_state.depth_view = depth_view;
    zc_state.width = width;
    zc_state.height = height;
    zc_render_frame(zc_state);
    if !zc_fill_handles(state, zc_state, &mut out) {
        return out.fail("wgpu_poc_zc_resize: handle fill failed");
    }
    out.ok = 1;
    out
}

// Renders the next animation frame into T. Returns the wgpu "render + submit + poll(Wait)" time in
// microseconds, or -1 when the state is missing.
#[no_mangle]
pub extern "C" fn wgpu_poc_zc_render_t() -> i64 {
    let mut zc = ZC_STATE.lock().unwrap_or_else(|e| e.into_inner());
    let Some(state) = zc.as_mut() else { return -1 };
    let t0 = Instant::now();
    zc_render_frame(state);
    t0.elapsed().as_micros() as i64
}

#[no_mangle]
pub extern "C" fn wgpu_poc_zc_phase_deg() -> f32 {
    let zc = ZC_STATE.lock().unwrap_or_else(|e| e.into_inner());
    zc.as_ref().map(|s| s.phase_deg).unwrap_or(0.0)
}

#[no_mangle]
pub extern "C" fn wgpu_poc_zc_frame_index() -> u64 {
    let zc = ZC_STATE.lock().unwrap_or_else(|e| e.into_inner());
    zc.as_ref().map(|s| s.frame_index).unwrap_or(0)
}



// ---- I2/I3: WebGPU canvas command VM ----
//
// Text protocol from WebContent's WebGPU objects (one command per line):
//   canvas <w> <h>                          create/replace the per-canvas wgpu texture C
//   depthtexture <w> <h>                    create/replace the depth24plus texture
//   texture <id> <w> <h> <fmt> [sample_count]  create an rgba8unorm (0) / depth24plus (1) texture; A4-pool: sample_count 2|4 = MSAA
//   buffer <id> <size> <usage_bits>         create a GPUBuffer (usage bits = WebGPU GPUBufferUsage flags)
//   writebuffer <id> <offset> <hex bytes>   queue.writeBuffer
//   mapwrite <id> <offset> <hex bytes>      A2: write-mapped upload (wgpu MapMode::Write, no COPY_DST needed)
//   shader <id> <hex WGSL>                  create a ShaderModule
//   bgl <id> <binding>:<visibility>:<kind>:<dynamic> ...  create a BindGroupLayout (A9: dynamic offset flag)
//   pl <id> <bgl_id> ...                    create a PipelineLayout
//   mkbg <id> <layout_id> <binding>:<buffer_id>:<offset>:<size> ...  create a BindGroup
//   pipeline_begin <id> <shader_id> <vs> <fs> <depth_code> <compare_code> <depth_write> <layout_id>
//                  <topology> <cull_mode> <front_face> <sample_count>   (A4-pool: sample_count 1|2|4)
//   vbl <stride> <step_mode> <fmt>:<offset>:<loc> ...   add a vertex buffer layout to the pending pipeline
//   pipeline_end                            create the RenderPipeline
//   pass <r> <g> <b> <a> <use_depth> <color_load> <color_store> <depth_load> <depth_store> <depth_clear> [attach_tex]
//                                           begin a render pass on C (clear; optional depth24plus clear 1.0).
//                                           A4-pool: attach_tex > 0 = MSAA texture M (one per canvas, createTexture
//                                           sampleCount 2|4); the pass draws into M and resolves into that canvas's C
//                                           at pass end (resolve_target). depth24plus + MSAA: the per-canvas depth is
//                                           (re)created with the same sample count as M (see endpass).
//   pipe <pipeline_id> / bg <index> <bind_group_id> [dynamic_offset ...] / vb <slot> <buffer_id> / ib <buffer_id> <fmt> /
//   draw <vertex_count> / drawindexed <index_count>     operations inside the pass
//   endpass                                 end the pass, submit + poll
//
// A3 compute (offscreen buffers only: no canvas/attachments; the command buffer's state is None,
// so submit() routes these commands with canvas_id 0):
//   cpipeline <id> <shader_id> <entry> <layout_id>   create a ComputePipeline (layout_id 0 = auto)
//   cpass / cpipe <id> / cbg <index> <bind_group_id> [offset ...] / cdispatch <x> <y> <z> / cendpass
//                                           begin a compute pass, set pipeline/bind group, dispatch, submit
//   (storage buffers = ordinary "buffer <id> <size> <usage>" with usage bit 128 STORAGE; bind group
//    layouts use bgl kind 3 = storage, 4 = read-only-storage; readback = copybuffer + mapbuffer)
//   caps <seq>                              A3 prod: answer adapter/device caps in the readback mailbox
//                                           ("computeInvocations=...;storageBindingSize=...;...")
//
// Executed on the wgpu device in STATE. WebGpuLayer samples C with Skia after a raw barrier
// (COLOR_ATTACHMENT_OPTIMAL -> GENERAL), exactly like the cube target T.

struct GpuCanvas {
    texture: wgpu::Texture,
    view: wgpu::TextureView,
    width: u32,
    height: u32,
    depth: Option<GpuDepth>,
    dirty: bool,
}

struct GpuDepth {
    _texture: wgpu::Texture,
    view: wgpu::TextureView,
    width: u32,
    height: u32,
    // A4-pool: 1 for a plain depth texture, 2/4 for depth24plus + MSAA (must match the color attachment).
    sample_count: u32,
}

struct GpuTex2D {
    _texture: wgpu::Texture,
    view: wgpu::TextureView,
    width: u32,
    height: u32,
    // A4: 1 for ordinary textures, 4 for MSAA render attachments (createTexture sampleCount:4).
    sample_count: u32,
}

#[derive(Clone)]
enum PassOp {
    Pipe(u32),
    // A9: bind group index + dynamic offsets (wgpu RenderPass::set_bind_group(index, group, offsets)).
    Bg { index: u32, id: u32, offsets: Vec<u32> },
    Vb(u32, u32),
    Ib(u32, u32),
    Draw(u32),
    DrawIndexed(u32),
}

struct PendingPass {
    color: wgpu::Color,
    use_depth: bool,
    // A4: 0 = draw into canvas C (old path); >0 = id of a multisampled texture M resolved into C.
    attach_texture: u32,
    color_load: u32,   // 0 clear, 1 load
    color_store: u32,  // 0 store, 1 discard
    depth_load: u32,
    depth_store: u32,
    depth_clear: f32,
    ops: Vec<PassOp>,
}

// A3: one operation of a compute pass (no attachments: set pipeline, set bind group, dispatch).
#[derive(Clone)]
enum ComputeOp {
    Pipe(u32),
    Bg { index: u32, id: u32, offsets: Vec<u32> },
    Dispatch(u32, u32, u32),
}

struct PendingComputePass {
    ops: Vec<ComputeOp>,
}

struct VblSpec {
    stride: u32,
    step: wgpu::VertexStepMode,
    attrs: Vec<(wgpu::VertexFormat, u64, u32)>,
}

struct PendingPipeline {
    id: u32,
    shader_id: u32,
    vs: String,
    fs: String,
    depth: Option<(wgpu::TextureFormat, wgpu::CompareFunction, bool)>,
    layout_id: u32,
    vbls: Vec<VblSpec>,
    topology: u32,
    cull_mode: u32,
    front_face: u32,
    // A4: multisample.count (1 or 4).
    sample_count: u32,
    blend: Option<(wgpu::BlendOperation, wgpu::BlendFactor, wgpu::BlendFactor, wgpu::BlendOperation, wgpu::BlendFactor, wgpu::BlendFactor)>,
}

struct GpuGpuState {
    canvases: HashMap<u64, GpuCanvas>,
    pending_depth: HashMap<u64, GpuDepth>,
    textures: HashMap<u32, GpuTex2D>,
    samplers: HashMap<u32, wgpu::Sampler>,
    shaders: HashMap<u32, wgpu::ShaderModule>,
    shader_sources: HashMap<u32, String>,
    shader_diags: HashMap<u32, Vec<WgslDiag>>,
    pipelines: HashMap<u32, wgpu::RenderPipeline>,
    // A3: compute pipelines (cpipeline); separate map because wgpu has a separate pipeline type.
    compute_pipelines: HashMap<u32, wgpu::ComputePipeline>,
    buffers: HashMap<u32, wgpu::Buffer>,
    bgls: HashMap<u32, wgpu::BindGroupLayout>,
    pls: HashMap<u32, wgpu::PipelineLayout>,
    bgs: HashMap<u32, wgpu::BindGroup>,
    pending_pipeline: Option<PendingPipeline>,
    passes: u64,
    errors: u32,
}

static GPU: Mutex<Option<GpuGpuState>> = Mutex::new(None);
static READBACK_MAILBOX: Mutex<Option<(usize, usize)>> = Mutex::new(None);

/// I6: errors reported by wgpu (validation / out-of-memory / internal) outside of wgpu error scopes.
/// Captured by the uncaptured-error handler below so they never panic the layer thread; collected by
/// the "errorscope_pop" command and surfaced to JS pushErrorScope/popErrorScope.
#[derive(Clone)]
struct VmErrorEntry {
    filter: u32, // 0 validation, 1 out-of-memory, 2 internal
    text: String,
}
static ERROR_LOG: Mutex<Vec<VmErrorEntry>> = Mutex::new(Vec::new());

fn vm_note_error(filter: u32, text: String) {
    let clean = text.replace(['\t', '\n', '\r'], " ");
    ERROR_LOG.lock().unwrap_or_else(|e| e.into_inner()).push(VmErrorEntry { filter, text: clean });
    // keep the log bounded
    let mut log = ERROR_LOG.lock().unwrap_or_else(|e| e.into_inner());
    if log.len() > 256 {
        let excess = log.len() - 256;
        log.drain(0..excess);
    }
}

/// Registered on the wgpu device (lib.rs): wgpu calls this for every error that is not inside a wgpu
/// error scope (there are none in the VM), instead of panicking.
fn webgpu_vm_record_wgpu_error(err: wgpu::Error) {
    let (filter, text) = match &err {
        wgpu::Error::OutOfMemory { .. } => (1u32, "Out of memory".to_string()),
        wgpu::Error::Validation { description, .. } => (0u32, description.clone()),
        wgpu::Error::Internal { description, .. } => (2u32, description.clone()),
    };
    let text = if text.is_empty() { format!("{}", err) } else { text };
    vm_note_error(filter, text);
}

/// I4: the compositor's IPC handler registers the WebContent-created shared-memory mailbox here.
#[no_mangle]
pub extern "C" fn wgpu_poc_set_readback_mailbox(data: *mut u8, len: usize) {
    let mut slot = READBACK_MAILBOX.lock().unwrap_or_else(|e| e.into_inner());
    *slot = if data.is_null() || len < 16 {
        None
    } else {
        Some((data as usize, len))
    };
}

/// Reports a failed readback to the waiting WebContent thread (code at +8, seq | high bit at 0).
fn write_readback_error(seq: u64, code: u64) {
    use core::sync::atomic::{AtomicU64, Ordering};
    let slot = READBACK_MAILBOX.lock().unwrap_or_else(|e| e.into_inner());
    let Some(&(ptr, _total)) = slot.as_ref() else {
        return;
    };
    unsafe {
        core::ptr::write_volatile((ptr + 8) as *mut u64, code);
        (*(ptr as *const AtomicU64)).store(seq | (1u64 << 63), Ordering::Release);
    }
}

/// Writes readback bytes to the mailbox: data at +16, len at +8, seq at 0 (release).
fn write_readback_mailbox(seq: u64, data: &[u8]) {
    use core::sync::atomic::{AtomicU64, Ordering};
    let slot = READBACK_MAILBOX.lock().unwrap_or_else(|e| e.into_inner());
    let Some(&(ptr, total)) = slot.as_ref() else {
        return;
    };
    if data.len() > total - 16 {
        return;
    }
    unsafe {
        core::ptr::copy_nonoverlapping(data.as_ptr(), (ptr + 16) as *mut u8, data.len());
        core::ptr::write_volatile((ptr + 8) as *mut u64, data.len() as u64);
        (*(ptr as *const AtomicU64)).store(seq, Ordering::Release);
    }
}

struct WgslDiag {
    kind: u32,
    line: u32,
    col: u32,
    offset: u32,
    length: u32,
    message: String,
}

/// Validates WGSL with naga (the same front-end wgpu uses) and returns diagnostics with positions.
fn wgsl_diagnostics(src: &str) -> Vec<WgslDiag> {
    use wgpu::naga::front::wgsl;
    use wgpu::naga::valid::{Capabilities, ValidationFlags, Validator};
    let mut out = Vec::new();
    match wgsl::parse_str(src) {
        Err(err) => {
            let (line, col, offset, length) = match err.location(src) {
                Some(loc) => (loc.line_number, loc.line_position, loc.offset, loc.length),
                None => (1, 1, 0, 0),
            };
            out.push(WgslDiag {
                kind: 0,
                line,
                col,
                offset,
                length,
                message: err.message().to_string(),
            });
        }
        Ok(module) => {
            let mut validator = Validator::new(ValidationFlags::all(), Capabilities::all());
            if let Err(err) = validator.validate(&module) {
                let (line, col, offset, length) = match err.location(src) {
                    Some(loc) => (loc.line_number, loc.line_position, loc.offset, loc.length),
                    None => (1, 1, 0, 0),
                };
                let message = format!("{}", err.into_inner());
                out.push(WgslDiag {
                    kind: 0,
                    line,
                    col,
                    offset,
                    length,
                    message,
                });
            }
        }
    }
    out
}

fn encode_diags(diags: &[WgslDiag]) -> String {
    let mut out = String::new();
    for d in diags {
        let message = d.message.replace(['\t', '\n', '\r'], " ");
        out.push_str(&format!("{}\t{}\t{}\t{}\t{}\t{}\n", d.kind, d.line, d.col, d.offset, d.length, message));
    }
    out
}

fn hex_decode(s: &str) -> Option<Vec<u8>> {
    let b = s.as_bytes();
    if b.len() % 2 != 0 {
        return None;
    }
    let val = |c: u8| -> Option<u8> {
        match c {
            b'0'..=b'9' => Some(c - b'0'),
            b'a'..=b'f' => Some(c - b'a' + 10),
            b'A'..=b'F' => Some(c - b'A' + 10),
            _ => None,
        }
    };
    let mut out = Vec::with_capacity(b.len() / 2);
    let mut i = 0;
    while i < b.len() {
        out.push((val(b[i])? << 4) | val(b[i + 1])?);
        i += 2;
    }
    Some(out)
}

fn cmp_from_code(code: u32) -> wgpu::CompareFunction {
    match code {
        0 => wgpu::CompareFunction::Never,
        1 => wgpu::CompareFunction::Less,
        2 => wgpu::CompareFunction::Equal,
        3 => wgpu::CompareFunction::LessEqual,
        4 => wgpu::CompareFunction::Greater,
        5 => wgpu::CompareFunction::GreaterEqual,
        _ => wgpu::CompareFunction::Always,
    }
}

fn vertex_format_from_code(code: u32) -> Option<wgpu::VertexFormat> {
    match code {
        0 => Some(wgpu::VertexFormat::Float32x2),
        1 => Some(wgpu::VertexFormat::Float32x3),
        2 => Some(wgpu::VertexFormat::Float32x4),
        3 => Some(wgpu::VertexFormat::Uint32),
        4 => Some(wgpu::VertexFormat::Uint16),
        _ => None,
    }
}

fn topology_from_code(code: u32) -> wgpu::PrimitiveTopology {
    match code {
        1 => wgpu::PrimitiveTopology::TriangleStrip,
        2 => wgpu::PrimitiveTopology::PointList,
        3 => wgpu::PrimitiveTopology::LineList,
        4 => wgpu::PrimitiveTopology::LineStrip,
        _ => wgpu::PrimitiveTopology::TriangleList,
    }
}

fn cull_from_code(code: u32) -> Option<wgpu::Face> {
    match code {
        1 => Some(wgpu::Face::Front),
        2 => Some(wgpu::Face::Back),
        _ => None,
    }
}

fn front_face_from_code(code: u32) -> wgpu::FrontFace {
    if code == 1 { wgpu::FrontFace::Cw } else { wgpu::FrontFace::Ccw }
}

fn blend_factor_from_code(code: u32) -> wgpu::BlendFactor {
    match code {
        0 => wgpu::BlendFactor::Zero,
        1 => wgpu::BlendFactor::One,
        2 => wgpu::BlendFactor::Src,
        3 => wgpu::BlendFactor::OneMinusSrc,
        4 => wgpu::BlendFactor::SrcAlpha,
        5 => wgpu::BlendFactor::OneMinusSrcAlpha,
        6 => wgpu::BlendFactor::Dst,
        7 => wgpu::BlendFactor::OneMinusDst,
        8 => wgpu::BlendFactor::DstAlpha,
        9 => wgpu::BlendFactor::OneMinusDstAlpha,
        10 => wgpu::BlendFactor::SrcAlphaSaturated,
        _ => wgpu::BlendFactor::One,
    }
}

fn blend_op_from_code(code: u32) -> wgpu::BlendOperation {
    match code {
        1 => wgpu::BlendOperation::Subtract,
        2 => wgpu::BlendOperation::ReverseSubtract,
        3 => wgpu::BlendOperation::Min,
        4 => wgpu::BlendOperation::Max,
        _ => wgpu::BlendOperation::Add,
    }
}

fn build_pipeline(
    device: &wgpu::Device,
    gpu: &GpuGpuState,
    pending: &PendingPipeline,
    empty_layout: &wgpu::PipelineLayout,
) -> Option<wgpu::RenderPipeline> {
    let shader = gpu.shaders.get(&pending.shader_id)?;
    let mut attr_slices: Vec<Vec<wgpu::VertexAttribute>> = Vec::new();
    for spec in &pending.vbls {
        let mut attrs = Vec::new();
        for &(format, offset, shader_location) in &spec.attrs {
            attrs.push(wgpu::VertexAttribute {
                format,
                offset,
                shader_location,
            });
        }
        attr_slices.push(attrs);
    }
    let layouts: Vec<wgpu::VertexBufferLayout<'_>> = pending
        .vbls
        .iter()
        .zip(attr_slices.iter())
        .map(|(spec, attrs)| wgpu::VertexBufferLayout {
            array_stride: spec.stride as u64,
            step_mode: spec.step,
            attributes: attrs.as_slice(),
        })
        .collect();
    let layout_ref: Option<&wgpu::PipelineLayout> = if pending.layout_id == 0 {
        Some(empty_layout)
    } else {
        gpu.pls.get(&pending.layout_id)
    };
    let depth_stencil = pending.depth.map(|(format, compare, write)| wgpu::DepthStencilState {
        format,
        depth_write_enabled: Some(write),
        depth_compare: Some(compare),
        stencil: wgpu::StencilState::default(),
        bias: wgpu::DepthBiasState::default(),
    });
    let pipeline = device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
        label: Some("webgpu-js-pipeline"),
        layout: layout_ref,
        vertex: wgpu::VertexState {
            module: shader,
            entry_point: Some(pending.vs.as_str()),
            compilation_options: Default::default(),
            buffers: &layouts,
        },
        fragment: Some(wgpu::FragmentState {
            module: shader,
            entry_point: Some(pending.fs.as_str()),
            compilation_options: Default::default(),
            targets: &[Some(wgpu::ColorTargetState {
                format: wgpu::TextureFormat::Rgba8Unorm,
                blend: pending.blend.map(|(cop, csrc, cdst, aop, asrc, adst)| wgpu::BlendState {
                    color: wgpu::BlendComponent {
                        operation: cop,
                        src_factor: csrc,
                        dst_factor: cdst,
                    },
                    alpha: wgpu::BlendComponent {
                        operation: aop,
                        src_factor: asrc,
                        dst_factor: adst,
                    },
                }),
                write_mask: wgpu::ColorWrites::ALL,
            })],
        }),
        primitive: wgpu::PrimitiveState {
            topology: topology_from_code(pending.topology),
            cull_mode: cull_from_code(pending.cull_mode),
            front_face: front_face_from_code(pending.front_face),
            ..Default::default()
        },
        depth_stencil,
        // A4: MSAA — wgpu::MultisampleState::default() is count 1; use the pipeline's count (4 for MSAA).
        multisample: wgpu::MultisampleState { count: pending.sample_count.max(1), ..Default::default() },
        multiview_mask: None,
        cache: None,
    });
    Some(pipeline)
}

/// Executes the commands; returns the number of passes that were rendered, or a negative error.
#[no_mangle]
pub extern "C" fn wgpu_poc_gpu_execute(canvas_id: u64, data: *const u8, len: usize) -> i32 {
    if data.is_null() || len == 0 {
        return -1;
    }
    let bytes = unsafe { std::slice::from_raw_parts(data, len) };
    let Ok(text) = std::str::from_utf8(bytes) else {
        return -2;
    };
    let state_guard = STATE.lock().unwrap_or_else(|e| e.into_inner());
    let Some(state) = state_guard.as_ref() else {
        return -3;
    };
    let mut gpu_guard = GPU.lock().unwrap_or_else(|e| e.into_inner());
    let gpu = gpu_guard.get_or_insert_with(|| GpuGpuState {
        canvases: HashMap::new(),
        pending_depth: HashMap::new(),
        textures: HashMap::new(),
        samplers: HashMap::new(),
        shaders: HashMap::new(),
        shader_sources: HashMap::new(),
        shader_diags: HashMap::new(),
        pipelines: HashMap::new(),
        compute_pipelines: HashMap::new(),
        buffers: HashMap::new(),
        bgls: HashMap::new(),
        pls: HashMap::new(),
        bgs: HashMap::new(),
        pending_pipeline: None,
        passes: 0,
        errors: 0,
    });

    let mut passes = 0i32;
    let mut pending_pass: Option<PendingPass> = None;
    // A3: pending compute pass (cpass ... cendpass).
    let mut pending_compute: Option<PendingComputePass> = None;

    for line in text.lines() {
        let line = line.trim();
        if line.is_empty() {
            continue;
        }
        let mut parts = line.split_whitespace();
        match parts.next() {
            Some("canvas") => {
                let w: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let h: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if w == 0 || h == 0 || w > 8192 || h > 8192 {
                    gpu.errors += 1;
                    continue;
                }
                let need = match gpu.canvases.get(&canvas_id) {
                    Some(c) => c.width != w || c.height != h,
                    None => true,
                };
                if need {
                    let texture = state.device.create_texture(&wgpu::TextureDescriptor {
                        label: Some("webgpu-canvas-texture"),
                        size: wgpu::Extent3d {
                            width: w,
                            height: h,
                            depth_or_array_layers: 1,
                        },
                        mip_level_count: 1,
                        sample_count: 1,
                        dimension: wgpu::TextureDimension::D2,
                        format: wgpu::TextureFormat::Rgba8Unorm,
                        usage: wgpu::TextureUsages::RENDER_ATTACHMENT
                            | wgpu::TextureUsages::TEXTURE_BINDING
                            | wgpu::TextureUsages::COPY_SRC
                            | wgpu::TextureUsages::COPY_DST,
                        view_formats: &[],
                    });
                    let view = texture.create_view(&wgpu::TextureViewDescriptor::default());
                    // keep a depth texture only if its size matches the new canvas texture.
                    let old_depth = gpu.canvases.get_mut(&canvas_id).and_then(|c| c.depth.take());
                    let pending_depth = gpu.pending_depth.remove(&canvas_id);
                    let depth = old_depth
                        .filter(|d| d.width == w && d.height == h)
                        .or_else(|| pending_depth.filter(|d| d.width == w && d.height == h));
                    gpu.canvases.insert(
                        canvas_id,
                        GpuCanvas {
                            texture,
                            view,
                            width: w,
                            height: h,
                            depth,
                            dirty: false,
                        },
                    );
                }
            }
            Some("depthtexture") => {
                let w: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let h: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                // A4-pool: optional 3rd field = depth sampleCount (1, 2 or 4; default 1 = legacy depth).
                let samples_in: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                let samples = if samples_in == 2 || samples_in == 4 { samples_in } else { 1 };
                if w == 0 || h == 0 || w > 8192 || h > 8192 {
                    gpu.errors += 1;
                    continue;
                }
                let need = match gpu.canvases.get(&canvas_id).and_then(|c| c.depth.as_ref()) {
                    Some(d) => d.width != w || d.height != h || d.sample_count != samples,
                    None => true,
                };
                if need {
                    let texture = state.device.create_texture(&wgpu::TextureDescriptor {
                        label: Some("webgpu-depth-texture"),
                        size: wgpu::Extent3d {
                            width: w,
                            height: h,
                            depth_or_array_layers: 1,
                        },
                        mip_level_count: 1,
                        sample_count: samples,
                        dimension: wgpu::TextureDimension::D2,
                        format: wgpu::TextureFormat::Depth24Plus,
                        usage: wgpu::TextureUsages::RENDER_ATTACHMENT,
                        view_formats: &[],
                    });
                    let view = texture.create_view(&wgpu::TextureViewDescriptor::default());
                    let depth = GpuDepth {
                        _texture: texture,
                        view,
                        width: w,
                        height: h,
                        sample_count: samples,
                    };
                    if let Some(canvas) = gpu.canvases.get_mut(&canvas_id) {
                        canvas.depth = Some(depth);
                    } else {
                        // the depth texture is created before the first getCurrentTexture(): keep it for later.
                        gpu.pending_depth.insert(canvas_id, depth);
                    }
                }
            }
            Some("buffer") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let size: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let usage: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if id == 0 || size == 0 || size > 64 * 1024 * 1024 || gpu.buffers.len() >= 512 {
                    gpu.errors += 1;
                    vm_note_error(0, format!("createBuffer: invalid size {} (allowed 1..={} bytes, max {} buffers)", size, 64 * 1024 * 1024, 512));
                    continue;
                }
                let buffer = state.device.create_buffer(&wgpu::BufferDescriptor {
                    label: Some("webgpu-js-buffer"),
                    size,
                    usage: wgpu::BufferUsages::from_bits_truncate(usage),
                    mapped_at_creation: false,
                });
                gpu.buffers.insert(id, buffer);
            }
            Some("writebuffer") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let offset: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let hex = parts.next().unwrap_or("");
                let Some(bytes) = hex_decode(hex) else {
                    gpu.errors += 1;
                    continue;
                };
                let Some(buffer) = gpu.buffers.get(&id) else {
                    gpu.errors += 1;
                    vm_note_error(0, format!("writeBuffer: buffer {} does not exist (destroyed or never created)", id));
                    continue;
                };
                state.queue.write_buffer(buffer, offset, &bytes);
            }
            Some("shader") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if gpu.shaders.len() >= 256 {
                    gpu.errors += 1;
                    continue;
                }
                let hex = parts.next().unwrap_or("");
                let Some(src) = hex_decode(hex) else {
                    gpu.errors += 1;
                    continue;
                };
                let Ok(wgsl) = String::from_utf8(src) else {
                    gpu.errors += 1;
                    continue;
                };
                // I5: naga pre-validation — invalid WGSL never reaches wgpu (no panic / device loss);
                // the diagnostics are kept for shaderinfo / getCompilationInfo.
                let diags = wgsl_diagnostics(&wgsl);
                let has_errors = diags.iter().any(|d| d.kind == 0);
                gpu.shader_sources.insert(id, wgsl.clone());
                gpu.shader_diags.insert(id, diags);
                if has_errors {
                    gpu.errors += 1;
                    continue;
                }
                let module = state.device.create_shader_module(wgpu::ShaderModuleDescriptor {
                    label: Some("webgpu-js-shader"),
                    source: wgpu::ShaderSource::Wgsl(wgsl.into()),
                });
                gpu.shaders.insert(id, module);
            }
            Some("texture") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let w: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let h: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let format: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                // A4-pool: optional 5th field = sampleCount (default 1; supported 1, 2 or 4 — 2 = fallback).
                let sample_count: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                if sample_count != 1 && sample_count != 2 && sample_count != 4 {
                    gpu.errors += 1;
                    vm_note_error(0, format!("createTexture: sampleCount {} is not supported (allowed 1, 2 or 4)", sample_count));
                    continue;
                }
                if id == 0 || w == 0 || h == 0 || w > 4096 || h > 4096 || gpu.textures.len() >= 256 {
                    gpu.errors += 1;
                    vm_note_error(0, format!("createTexture: invalid size {}x{} (allowed 1..=4096, max 256 textures)", w, h));
                    continue;
                }
                let is_depth = format == 1;
                let fmt = if is_depth {
                    wgpu::TextureFormat::Depth24Plus
                } else {
                    wgpu::TextureFormat::Rgba8Unorm
                };
                // A4: multisampled textures are RENDER_ATTACHMENT only (wgpu validation: MSAA textures
                // cannot be sampled or copied); single-sampled textures keep the I4 usage set.
                let usage = if is_depth || sample_count > 1 {
                    wgpu::TextureUsages::RENDER_ATTACHMENT
                } else {
                    wgpu::TextureUsages::TEXTURE_BINDING
                        | wgpu::TextureUsages::COPY_DST
                        | wgpu::TextureUsages::COPY_SRC
                        | wgpu::TextureUsages::RENDER_ATTACHMENT
                };
                let texture = state.device.create_texture(&wgpu::TextureDescriptor {
                    label: Some("webgpu-js-texture"),
                    size: wgpu::Extent3d {
                        width: w,
                        height: h,
                        depth_or_array_layers: 1,
                    },
                    mip_level_count: 1,
                    sample_count,
                    dimension: wgpu::TextureDimension::D2,
                    format: fmt,
                    usage,
                    view_formats: &[],
                });
                let view = texture.create_view(&wgpu::TextureViewDescriptor::default());
                gpu.textures.insert(
                    id,
                    GpuTex2D {
                        _texture: texture,
                        view,
                        width: w,
                        height: h,
                        sample_count,
                    },
                );
            }
            Some("writetexture") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let w: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let h: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let hex = parts.next().unwrap_or("");
                let Some(data) = hex_decode(hex) else {
                    gpu.errors += 1;
                    continue;
                };
                let row = (w as usize) * 4;
                let aligned = (row + 255) & !255;
                if w == 0 || h == 0 || data.len() < row * (h as usize) || aligned * (h as usize) > 64 * 1024 * 1024 {
                    gpu.errors += 1;
                    continue;
                }
                let Some(tex) = gpu.textures.get(&id) else {
                    gpu.errors += 1;
                    continue;
                };
                let mut padded = vec![0u8; aligned * (h as usize)];
                for y in 0..(h as usize) {
                    padded[y * aligned..y * aligned + row].copy_from_slice(&data[y * row..(y + 1) * row]);
                }
                state.queue.write_texture(
                    wgpu::TexelCopyTextureInfo {
                        texture: &tex._texture,
                        mip_level: 0,
                        origin: wgpu::Origin3d::ZERO,
                        aspect: wgpu::TextureAspect::All,
                    },
                    &padded,
                    wgpu::TexelCopyBufferLayout {
                        offset: 0,
                        bytes_per_row: Some(aligned as u32),
                        rows_per_image: Some(h),
                    },
                    wgpu::Extent3d {
                        width: w,
                        height: h,
                        depth_or_array_layers: 1,
                    },
                );
            }
            Some("sampler") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let mag: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                let min: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                let au: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let av: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if id == 0 || gpu.samplers.len() >= 128 {
                    gpu.errors += 1;
                    continue;
                }
                let filter = |c: u32| {
                    if c == 0 {
                        wgpu::FilterMode::Nearest
                    } else {
                        wgpu::FilterMode::Linear
                    }
                };
                let address = |c: u32| match c {
                    1 => wgpu::AddressMode::Repeat,
                    2 => wgpu::AddressMode::MirrorRepeat,
                    _ => wgpu::AddressMode::ClampToEdge,
                };
                let sampler = state.device.create_sampler(&wgpu::SamplerDescriptor {
                    label: Some("webgpu-js-sampler"),
                    address_mode_u: address(au),
                    address_mode_v: address(av),
                    address_mode_w: wgpu::AddressMode::ClampToEdge,
                    mag_filter: filter(mag),
                    min_filter: filter(min),
                    mipmap_filter: wgpu::MipmapFilterMode::Nearest,
                    ..Default::default()
                });
                gpu.samplers.insert(id, sampler);
            }
            Some("copybuffer") => {
                let src: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let src_off: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let dst: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let dst_off: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let size: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let (Some(src_buf), Some(dst_buf)) = (gpu.buffers.get(&src), gpu.buffers.get(&dst)) else {
                    gpu.errors += 1;
                    continue;
                };
                if size == 0 {
                    continue;
                }
                let mut encoder = state.device.create_command_encoder(&wgpu::CommandEncoderDescriptor {
                    label: Some("webgpu-copy-enc"),
                });
                encoder.copy_buffer_to_buffer(src_buf, src_off, dst_buf, dst_off, size);
                state.queue.submit(Some(encoder.finish()));
            }
            Some("copytexture") => {
                let tex_id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let dst: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let dst_off: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let w: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let h: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let (Some(tex), Some(dst_buf)) = (gpu.textures.get(&tex_id), gpu.buffers.get(&dst)) else {
                    gpu.errors += 1;
                    continue;
                };
                if w == 0 || h == 0 || w > tex.width || h > tex.height {
                    gpu.errors += 1;
                    continue;
                }
                let row = (w as usize) * 4;
                let aligned = ((row + 255) & !255) as u32;
                let mut encoder = state.device.create_command_encoder(&wgpu::CommandEncoderDescriptor {
                    label: Some("webgpu-texcopy-enc"),
                });
                encoder.copy_texture_to_buffer(
                    wgpu::TexelCopyTextureInfo {
                        texture: &tex._texture,
                        mip_level: 0,
                        origin: wgpu::Origin3d::ZERO,
                        aspect: wgpu::TextureAspect::All,
                    },
                    wgpu::TexelCopyBufferInfo {
                        buffer: dst_buf,
                        layout: wgpu::TexelCopyBufferLayout {
                            offset: dst_off,
                            bytes_per_row: Some(aligned),
                            rows_per_image: Some(h),
                        },
                    },
                    wgpu::Extent3d {
                        width: w,
                        height: h,
                        depth_or_array_layers: 1,
                    },
                );
                state.queue.submit(Some(encoder.finish()));
            }
            Some("mapwrite") => {
                // A2: write bytes into a MAP_WRITE buffer through a real wgpu write mapping (slice
                // map_async(Write) -> get_mapped_range_mut -> copy -> unmap). Unlike queue.write_buffer,
                // this does not require COPY_DST on the user buffer (MAP_WRITE buffers only combine
                // with COPY_SRC per spec).
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let offset: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let hex = parts.next().unwrap_or("");
                let Some(src) = hex_decode(hex) else {
                    gpu.errors += 1;
                    continue;
                };
                let Some(buffer) = gpu.buffers.get(&id) else {
                    gpu.errors += 1;
                    continue;
                };
                let len = src.len() as u64;
                if len == 0 || offset.checked_add(len).is_none_or(|end| end > buffer.size()) {
                    gpu.errors += 1;
                    continue;
                }
                let slice = buffer.slice(offset..offset + len);
                let (tx, rx) = std::sync::mpsc::channel::<Result<(), wgpu::BufferAsyncError>>();
                slice.map_async(wgpu::MapMode::Write, move |result| {
                    let _ = tx.send(result);
                });
                let _ = state.device.poll(wgpu::PollType::Wait {
                    submission_index: None,
                    timeout: None,
                });
                match rx.recv_timeout(core::time::Duration::from_millis(1500)) {
                    Ok(Ok(())) => {
                        slice.get_mapped_range_mut().copy_from_slice(&src);
                        buffer.unmap();
                    }
                    _ => {
                        gpu.errors += 1;
                    }
                }
            }
            Some("mapbuffer") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let offset: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let size: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let seq: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let code = (|| -> u64 {
                    let Some(buffer) = gpu.buffers.get(&id) else {
                        return 1;
                    };
                    if size == 0 || offset.checked_add(size).is_none_or(|end| end > buffer.size()) {
                        return 2;
                    }
                    let slice = buffer.slice(offset..offset + size);
                    let (tx, rx) = std::sync::mpsc::channel::<Result<(), wgpu::BufferAsyncError>>();
                    slice.map_async(wgpu::MapMode::Read, move |result| {
                        let _ = tx.send(result);
                    });
                    let _ = state.device.poll(wgpu::PollType::Wait {
                        submission_index: None,
                        timeout: None,
                    });
                    match rx.recv_timeout(core::time::Duration::from_millis(1500)) {
                        Ok(Ok(())) => {}
                        Ok(Err(_)) => return 3,
                        Err(std::sync::mpsc::RecvTimeoutError::Timeout) => return 4,
                        Err(std::sync::mpsc::RecvTimeoutError::Disconnected) => return 5,
                    }
                    let data = slice.get_mapped_range().to_vec();
                    buffer.unmap();
                    write_readback_mailbox(seq, &data);
                    0
                })();
                if code != 0 {
                    write_readback_error(seq, code);
                    gpu.errors += 1;
                }
            }
            Some("errorscope_pop") => {
                // I6: collect wgpu errors (validation/OOM/internal) recorded since the last pop that match
                // the JS error scope's filter (0 validation, 1 out-of-memory, 2 internal; 3 = any).
                let filter: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(3);
                let seq: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let _ = state.device.poll(wgpu::PollType::Wait {
                    submission_index: None,
                    timeout: None,
                });
                let mut out = String::new();
                {
                    let mut log = ERROR_LOG.lock().unwrap_or_else(|e| e.into_inner());
                    let mut kept = Vec::new();
                    for entry in log.drain(..) {
                        if filter == 3 || entry.filter == filter {
                            out.push_str(&entry.text);
                            out.push('\n');
                        } else {
                            kept.push(entry);
                        }
                    }
                    *log = kept;
                }
                write_readback_mailbox(seq, out.as_bytes());
            }
            Some("devicedestroy") => {
                // I6: GPUDevice.destroy() — release the per-device wgpu resources (buffers, textures,
                // samplers, shaders, pipelines, layouts, bind groups) and pending errors. Canvas textures
                // stay alive because the zero-copy layer samples them until the next resize/stop.
                let seq: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                gpu.buffers.clear();
                gpu.textures.clear();
                gpu.samplers.clear();
                gpu.shaders.clear();
                gpu.pipelines.clear();
                gpu.compute_pipelines.clear();
                gpu.bgls.clear();
                gpu.pls.clear();
                gpu.bgs.clear();
                gpu.shader_sources.clear();
                gpu.shader_diags.clear();
                gpu.pending_pipeline = None;
                pending_pass = None;
                for canvas in gpu.canvases.values_mut() {
                    canvas.depth = None;
                }
                ERROR_LOG.lock().unwrap_or_else(|e| e.into_inner()).clear();
                write_readback_mailbox(seq, &[]);
            }
            Some("shaderinfo") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let seq: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let text = if let Some(diags) = gpu.shader_diags.get(&id) {
                    encode_diags(diags)
                } else if let Some(src) = gpu.shader_sources.get(&id) {
                    let diags = wgsl_diagnostics(src);
                    let text = encode_diags(&diags);
                    gpu.shader_diags.insert(id, diags);
                    text
                } else {
                    write_readback_error(seq, 23);
                    gpu.errors += 1;
                    continue;
                };
                write_readback_mailbox(seq, text.as_bytes());
            }
            Some("fence") => {
                let seq: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let _ = state.device.poll(wgpu::PollType::Wait {
                    submission_index: None,
                    timeout: None,
                });
                write_readback_mailbox(seq, &[]);
            }
            Some("destroybuffer") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                gpu.buffers.remove(&id);
            }
            Some("destroytexture") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                gpu.textures.remove(&id);
            }
            Some("bgl") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let mut entries = Vec::new();
                for token in parts {
                    let mut kv = token.split(':');
                    let binding: u32 = kv.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                    let vis_bits: u32 = kv.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                    let kind: u32 = kv.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                    // A9: 4th field: hasDynamicOffset (1/0); ignored for sampler/texture entries.
                    let dynamic: u32 = kv.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                    let mut visibility = wgpu::ShaderStages::empty();
                    if vis_bits & 1 != 0 {
                        visibility |= wgpu::ShaderStages::VERTEX;
                    }
                    if vis_bits & 2 != 0 {
                        visibility |= wgpu::ShaderStages::FRAGMENT;
                    }
                    // A3: GPUShaderStage.COMPUTE = 4 (compute bind group layouts).
                    if vis_bits & 4 != 0 {
                        visibility |= wgpu::ShaderStages::COMPUTE;
                    }
                    if visibility.is_empty() {
                        visibility = wgpu::ShaderStages::VERTEX;
                    }
                    let ty = match kind {
                        1 => wgpu::BindingType::Sampler(wgpu::SamplerBindingType::Filtering),
                        2 => wgpu::BindingType::Texture {
                            sample_type: wgpu::TextureSampleType::Float { filterable: true },
                            view_dimension: wgpu::TextureViewDimension::D2,
                            multisampled: false,
                        },
                        // A3: storage buffer bindings for compute (3 = storage read_write, 4 = read-only-storage).
                        3 => wgpu::BindingType::Buffer {
                            ty: wgpu::BufferBindingType::Storage { read_only: false },
                            has_dynamic_offset: dynamic != 0,
                            min_binding_size: None,
                        },
                        4 => wgpu::BindingType::Buffer {
                            ty: wgpu::BufferBindingType::Storage { read_only: true },
                            has_dynamic_offset: dynamic != 0,
                            min_binding_size: None,
                        },
                        _ => wgpu::BindingType::Buffer {
                            ty: wgpu::BufferBindingType::Uniform,
                            has_dynamic_offset: dynamic != 0,
                            min_binding_size: None,
                        },
                    };
                    entries.push(wgpu::BindGroupLayoutEntry {
                        binding,
                        visibility,
                        ty,
                        count: None,
                    });
                }
                if id == 0 || entries.is_empty() {
                    gpu.errors += 1;
                    continue;
                }
                let layout = state.device.create_bind_group_layout(&wgpu::BindGroupLayoutDescriptor {
                    label: Some("webgpu-js-bgl"),
                    entries: &entries,
                });
                gpu.bgls.insert(id, layout);
            }
            Some("pl") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let ids: Vec<u32> = parts.filter_map(|s| s.parse().ok()).collect();
                let refs: Vec<Option<&wgpu::BindGroupLayout>> = ids.iter().map(|i| gpu.bgls.get(i)).collect();
                if id == 0 || refs.iter().any(|r| r.is_none()) {
                    gpu.errors += 1;
                    continue;
                }
                let layout = state.device.create_pipeline_layout(&wgpu::PipelineLayoutDescriptor {
                    label: Some("webgpu-js-pipeline-layout"),
                    bind_group_layouts: &refs,
                    immediate_size: 0,
                });
                gpu.pls.insert(id, layout);
            }
            Some("mkbg") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let layout_id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let mut entries = Vec::new();
                for token in parts {
                    let cols: Vec<&str> = token.split(':').collect();
                    if cols.len() < 5 {
                        continue;
                    }
                    let binding: u32 = cols[0].parse().unwrap_or(0);
                    let kind: u32 = cols[1].parse().unwrap_or(0);
                    let object_id: u32 = cols[2].parse().unwrap_or(0);
                    let offset: u64 = cols[3].parse().unwrap_or(0);
                    let size: u64 = cols[4].parse().unwrap_or(0);
                    match kind {
                        1 => {
                            if let Some(sampler) = gpu.samplers.get(&object_id) {
                                entries.push(wgpu::BindGroupEntry {
                                    binding,
                                    resource: wgpu::BindingResource::Sampler(sampler),
                                });
                            }
                        }
                        2 => {
                            if let Some(tex) = gpu.textures.get(&object_id) {
                                entries.push(wgpu::BindGroupEntry {
                                    binding,
                                    resource: wgpu::BindingResource::TextureView(&tex.view),
                                });
                            }
                        }
                        _ => {
                            if let Some(buffer) = gpu.buffers.get(&object_id) {
                                entries.push(wgpu::BindGroupEntry {
                                    binding,
                                    resource: wgpu::BindingResource::Buffer(wgpu::BufferBinding {
                                        buffer,
                                        offset,
                                        size: core::num::NonZeroU64::new(size),
                                    }),
                                });
                            }
                        }
                    }
                }
                let Some(layout) = gpu.bgls.get(&layout_id) else {
                    gpu.errors += 1;
                    continue;
                };
                if id == 0 || entries.is_empty() {
                    gpu.errors += 1;
                    continue;
                }
                let bind_group = state.device.create_bind_group(&wgpu::BindGroupDescriptor {
                    label: Some("webgpu-js-bindgroup"),
                    layout,
                    entries: &entries,
                });
                gpu.bgs.insert(id, bind_group);
            }
            Some("caps") => {
                // A3 prod: factual adapter/device caps for the JS GPUAdapter.limits / caps print.
                // Reply = one "key=value;key=value;..." line written to the readback mailbox (seq from the query).
                let seq: u64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                // adapter.limits() = factual hardware caps; device.limits() = limits this device was created with.
                let lim = state.adapter.limits();
                let dlim = state.device.limits();
                let rgba = state.adapter.get_texture_format_features(wgpu::TextureFormat::Rgba8Unorm);
                let depth = state.adapter.get_texture_format_features(wgpu::TextureFormat::Depth24Plus);
                let join = |v: Vec<u32>| v.iter().map(|n| n.to_string()).collect::<Vec<_>>().join(",");
                let out = format!(
                    "computeInvocations={};computeWorkgroupSizeX={};computeWorkgroupsPerDimension={};storageBindingSize={};bufferSize={};textureDimension2D={};colorAttachments={};deviceComputeInvocations={};deviceComputeWorkgroupSizeX={};msaaRgba={};msaaDepth={}\n",
                    lim.max_compute_invocations_per_workgroup,
                    lim.max_compute_workgroup_size_x,
                    lim.max_compute_workgroups_per_dimension,
                    lim.max_storage_buffer_binding_size,
                    lim.max_buffer_size,
                    lim.max_texture_dimension_2d,
                    lim.max_color_attachments,
                    dlim.max_compute_invocations_per_workgroup,
                    dlim.max_compute_workgroup_size_x,
                    join(rgba.flags.supported_sample_counts()),
                    join(depth.flags.supported_sample_counts()),
                );
                write_readback_mailbox(seq, out.as_bytes());
            }
            Some("cpipeline") => {
                // A3: "cpipeline <id> <shader_id> <entry> <layout_id>" — create a compute pipeline.
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let shader_id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let entry = parts.next().unwrap_or("main").to_string();
                let layout_id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if id == 0 || !gpu.shaders.contains_key(&shader_id) {
                    gpu.errors += 1;
                    vm_note_error(0, format!("createComputePipeline: shader module {} does not exist (or invalid WGSL)", shader_id));
                    continue;
                }
                if layout_id != 0 && !gpu.pls.contains_key(&layout_id) {
                    gpu.errors += 1;
                    vm_note_error(0, format!("createComputePipeline: pipeline layout {} does not exist", layout_id));
                    continue;
                }
                let layout_ref: Option<&wgpu::PipelineLayout> = if layout_id == 0 { None } else { gpu.pls.get(&layout_id) };
                if let Some(shader) = gpu.shaders.get(&shader_id) {
                    let pipeline = state.device.create_compute_pipeline(&wgpu::ComputePipelineDescriptor {
                        label: Some("webgpu-js-compute-pipeline"),
                        layout: layout_ref,
                        module: shader,
                        entry_point: Some(entry.as_str()),
                        compilation_options: Default::default(),
                        cache: None,
                    });
                    gpu.compute_pipelines.insert(id, pipeline);
                }
            }
            Some("cpass") => {
                // A3: begin a compute pass; following cpipe/cbg/cdispatch lines are collected until cendpass.
                pending_compute = Some(PendingComputePass { ops: Vec::new() });
            }
            Some("cpipe") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if let Some(pass) = pending_compute.as_mut() {
                    pass.ops.push(ComputeOp::Pipe(id));
                }
            }
            Some("cbg") => {
                // A3: "cbg <index> <bind_group_id> [offset ...]" (same shape as the render "bg" line).
                let first: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let second: Option<u32> = parts.next().and_then(|s| s.parse::<u32>().ok());
                let (index, id) = match second {
                    Some(id) => (first, id),
                    None => (0, first),
                };
                let offsets: Vec<u32> = parts.filter_map(|s| s.parse::<u32>().ok()).collect();
                if let Some(pass) = pending_compute.as_mut() {
                    pass.ops.push(ComputeOp::Bg { index, id, offsets });
                }
            }
            Some("cdispatch") => {
                let x: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                let y: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                let z: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                if let Some(pass) = pending_compute.as_mut() {
                    pass.ops.push(ComputeOp::Dispatch(x.min(65535), y.min(65535), z.min(65535)));
                }
            }
            Some("cendpass") => {
                // A3: execute the compute pass: set pipeline / set bind group / dispatch_workgroups, then submit.
                if let Some(PendingComputePass { ops }) = pending_compute.take() {
                    let mut encoder = state.device.create_command_encoder(&wgpu::CommandEncoderDescriptor {
                        label: Some("webgpu-compute-enc"),
                    });
                    let mut errs: Vec<String> = Vec::new();
                    {
                        let mut cp = encoder.begin_compute_pass(&wgpu::ComputePassDescriptor {
                            label: Some("webgpu-compute-pass"),
                            timestamp_writes: None,
                        });
                        for op in &ops {
                            match op {
                                ComputeOp::Pipe(id) => {
                                    if let Some(pipeline) = gpu.compute_pipelines.get(id) {
                                        cp.set_pipeline(pipeline);
                                    } else {
                                        errs.push(format!("dispatchWorkgroups: compute pipeline {} does not exist", id));
                                    }
                                }
                                ComputeOp::Bg { index, id, offsets } => {
                                    if let Some(bind_group) = gpu.bgs.get(id) {
                                        cp.set_bind_group(*index, bind_group, offsets);
                                    } else {
                                        errs.push(format!("dispatchWorkgroups: bind group {} does not exist", id));
                                    }
                                }
                                ComputeOp::Dispatch(x, y, z) => {
                                    cp.dispatch_workgroups(*x, *y, *z);
                                }
                            }
                        }
                    }
                    state.queue.submit(Some(encoder.finish()));
                    for e in errs {
                        gpu.errors += 1;
                        vm_note_error(0, e);
                    }
                    gpu.passes += 1;
                    passes += 1;
                }
            }
            Some("pipeline_begin") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let shader_id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let vs = parts.next().unwrap_or("vs_main").to_string();
                let fs = parts.next().unwrap_or("fs_main").to_string();
                let depth_code: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let compare_code: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                let depth_write: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                let layout_id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let topology: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let cull_mode: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let front_face: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                // A4-pool: trailing multisample.count (default 1; appended after front_face so the old line still parses).
                let sample_count_in: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                let sample_count = if sample_count_in == 2 || sample_count_in == 4 { sample_count_in } else { 1 };
                if sample_count_in != 1 && sample_count_in != 2 && sample_count_in != 4 {
                    gpu.errors += 1;
                    vm_note_error(0, format!("createRenderPipeline: multisample.count {} is not supported (allowed 1, 2 or 4)", sample_count_in));
                }
                let depth = if depth_code == 0 {
                    None
                } else {
                    Some((
                        wgpu::TextureFormat::Depth24Plus,
                        cmp_from_code(compare_code),
                        depth_write != 0,
                    ))
                };
                gpu.pending_pipeline = Some(PendingPipeline {
                    id,
                    shader_id,
                    vs,
                    fs,
                    depth,
                    layout_id,
                    vbls: Vec::new(),
                    topology,
                    cull_mode,
                    front_face,
                    sample_count,
                    blend: None,
                });
            }
            Some("blend") => {
                // I6: GPUColorTargetState.blend -> color op/src/dst + alpha op/src/dst codes
                let cop: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let csrc: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                let cdst: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let aop: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let asrc: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1);
                let adst: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if let Some(pending) = gpu.pending_pipeline.as_mut() {
                    pending.blend = Some((
                        blend_op_from_code(cop),
                        blend_factor_from_code(csrc),
                        blend_factor_from_code(cdst),
                        blend_op_from_code(aop),
                        blend_factor_from_code(asrc),
                        blend_factor_from_code(adst),
                    ));
                } else {
                    gpu.errors += 1;
                    vm_note_error(0, "blend: no pending pipeline".to_string());
                }
            }
            Some("vbl") => {
                let stride: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let step: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let mut attrs = Vec::new();
                for token in parts {
                    let cols: Vec<&str> = token.split(':').collect();
                    if cols.len() < 3 {
                        continue;
                    }
                    let fmt: u32 = cols[0].parse().unwrap_or(99);
                    let offset: u64 = cols[1].parse().unwrap_or(0);
                    let loc: u32 = cols[2].parse().unwrap_or(0);
                    if let Some(format) = vertex_format_from_code(fmt) {
                        attrs.push((format, offset, loc));
                    }
                }
                if let Some(pending) = gpu.pending_pipeline.as_mut() {
                    pending.vbls.push(VblSpec {
                        stride,
                        step: if step == 1 {
                            wgpu::VertexStepMode::Instance
                        } else {
                            wgpu::VertexStepMode::Vertex
                        },
                        attrs,
                    });
                } else {
                    gpu.errors += 1;
                }
            }
            Some("pipeline_end") => {
                let Some(pending) = gpu.pending_pipeline.take() else {
                    gpu.errors += 1;
                    continue;
                };
                let empty_layout = state.device.create_pipeline_layout(&wgpu::PipelineLayoutDescriptor {
                    label: Some("webgpu-empty-layout"),
                    bind_group_layouts: &[],
                    immediate_size: 0,
                });
                match build_pipeline(&state.device, gpu, &pending, &empty_layout) {
                    Some(pipeline) => {
                        gpu.pipelines.insert(pending.id, pipeline);
                    }
                    None => {
                        gpu.errors += 1;
                        vm_note_error(0, format!("createRenderPipeline: pipeline {} is invalid (missing shader module, wrong entry point or incompatible layout)", pending.id));
                    }
                }
            }
            Some("pass") => {
                let r: f64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0.0);
                let g: f64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0.0);
                let b: f64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0.0);
                let a: f64 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1.0);
                let use_depth: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let color_load: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let color_store: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let depth_load: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let depth_store: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let depth_clear: f32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(1.0);
                // A4: optional trailing attachment texture id (0/absent = render into canvas C as before;
                // >0 = MSAA texture M from createTexture, resolved into C at pass end).
                let attach_texture: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                pending_pass = Some(PendingPass {
                    color: wgpu::Color {
                        r: r.clamp(0.0, 1.0),
                        g: g.clamp(0.0, 1.0),
                        b: b.clamp(0.0, 1.0),
                        a: a.clamp(0.0, 1.0),
                    },
                    use_depth: use_depth != 0,
                    attach_texture,
                    color_load,
                    color_store,
                    depth_load,
                    depth_store,
                    depth_clear,
                    ops: Vec::new(),
                });
            }
            Some("pipe") => {
                let id: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if let Some(pass) = pending_pass.as_mut() {
                    pass.ops.push(PassOp::Pipe(id));
                }
            }
            Some("bg") => {
                // A9: "bg <index> <bind_group_id> [offset ...]" (also accepts legacy "bg <id>": index 0,
                // no offsets).
                let first: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let second: Option<u32> = parts.next().and_then(|s| s.parse::<u32>().ok());
                let (index, id) = match second {
                    Some(id) => (first, id),
                    None => (0, first),
                };
                let offsets: Vec<u32> = parts.filter_map(|s| s.parse::<u32>().ok()).collect();
                if let Some(pass) = pending_pass.as_mut() {
                    pass.ops.push(PassOp::Bg { index, id, offsets });
                }
            }
            Some("vb") => {
                let slot: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let buffer: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if let Some(pass) = pending_pass.as_mut() {
                    pass.ops.push(PassOp::Vb(slot, buffer));
                }
            }
            Some("ib") => {
                let buffer: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                let fmt: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if let Some(pass) = pending_pass.as_mut() {
                    pass.ops.push(PassOp::Ib(buffer, fmt));
                }
            }
            Some("draw") => {
                let count: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if let Some(pass) = pending_pass.as_mut() {
                    pass.ops.push(PassOp::Draw(count.min(1_000_000)));
                }
            }
            Some("drawindexed") => {
                let count: u32 = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
                if let Some(pass) = pending_pass.as_mut() {
                    pass.ops.push(PassOp::DrawIndexed(count.min(1_000_000)));
                }
            }
            Some("endpass") => {
                if let Some(PendingPass { color, use_depth, attach_texture, color_load, color_store, depth_load, depth_store, depth_clear, ops }) = pending_pass.take() {
                    // A4-pool: MSAA — the pass draws into a multisampled texture M (createTexture sampleCount 2|4,
                    // one M per MSAA canvas) and resolves it into that canvas's own single-sampled texture C at
                    // pass end (resolve_target). wgpu has no standalone resolve command; the implicit pass-end
                    // resolve is the mechanism. The batch's canvas_id is the canvas of the resolveTarget's state
                    // (binding: begin_render_pass takes the state from resolve.state()), so several MSAA canvases
                    // (up to the A5 layer cap 32) resolve into their own C independently.
                    let msaa = if attach_texture != 0 {
                        match (gpu.textures.get(&attach_texture), gpu.canvases.get(&canvas_id)) {
                            (Some(t), Some(c)) if t.sample_count > 1 && t.width == c.width && t.height == c.height => Some(t),
                            _ => None,
                        }
                    } else {
                        None
                    };
                    if attach_texture != 0 && msaa.is_none() {
                        gpu.errors += 1;
                        vm_note_error(0, format!("beginRenderPass: attachment texture {} is not a multisampled texture matching the canvas size", attach_texture));
                        continue;
                    }
                    // A4-pool: depth24plus + MSAA — the per-canvas depth texture must have the same sample count
                    // as the color attachment (wgpu validation). A page may create it explicitly with
                    // createTexture({format:'depth24plus', sampleCount: 4}) → "depthtexture w h 4", or the legacy
                    // 1x "depthtexture w h"; either way the pass below uses a depth texture with depth_samples =
                    // the MSAA sample count (it is (re)created here when missing or mismatched).
                    let depth_samples: u32 = msaa.map(|t| t.sample_count).unwrap_or(1);
                    // I5: lazily create the per-canvas depth texture with the canvas's exact size (the
                    // device-level depthtexture command cannot be routed to a canvas when several
                    // canvases share one device).
                    if use_depth {
                        let dims = gpu.canvases.get(&canvas_id).map(|c| (c.width, c.height));
                        if let Some((cw, ch)) = dims {
                            if cw > 0 && ch > 0 {
                                let need = match gpu.canvases.get(&canvas_id).and_then(|c| c.depth.as_ref()) {
                                    Some(d) => d.width != cw || d.height != ch || d.sample_count != depth_samples,
                                    None => true,
                                };
                                if need {
                                    let texture = state.device.create_texture(&wgpu::TextureDescriptor {
                                        label: Some("webgpu-depth-texture-auto"),
                                        size: wgpu::Extent3d { width: cw, height: ch, depth_or_array_layers: 1 },
                                        mip_level_count: 1,
                                        sample_count: depth_samples,
                                        dimension: wgpu::TextureDimension::D2,
                                        format: wgpu::TextureFormat::Depth24Plus,
                                        usage: wgpu::TextureUsages::RENDER_ATTACHMENT,
                                        view_formats: &[],
                                    });
                                    let view = texture.create_view(&wgpu::TextureViewDescriptor::default());
                                    if let Some(canvas) = gpu.canvases.get_mut(&canvas_id) {
                                        canvas.depth = Some(GpuDepth { _texture: texture, view, width: cw, height: ch, sample_count: depth_samples });
                                    }
                                }
                            }
                        }
                    }
                    if gpu.canvases.get(&canvas_id).is_none() {
                        vm_note_error(0, format!("beginRenderPass: canvas {} has no texture yet", canvas_id));
                    }
                    if let Some(canvas) = gpu.canvases.get(&canvas_id) {
                        let mut encoder = state.device.create_command_encoder(&wgpu::CommandEncoderDescriptor {
                            label: Some("webgpu-pass-enc"),
                        });
                        {
                            let depth_view = if use_depth {
                                canvas.depth.as_ref().map(|d| &d.view)
                            } else {
                                None
                            };
                            let depth_attachment = depth_view.map(|view| wgpu::RenderPassDepthStencilAttachment {
                                view,
                                depth_ops: Some(wgpu::Operations {
                                    load: if depth_load != 0 { wgpu::LoadOp::Load } else { wgpu::LoadOp::Clear(depth_clear) },
                                    store: if depth_store != 0 { wgpu::StoreOp::Discard } else { wgpu::StoreOp::Store },
                                }),
                                stencil_ops: None,
                            });
                            // A4: with MSAA the attachment is M's view and resolve_target is the canvas C view
                            // (single-sampled, Rgba8Unorm, same size); without MSAA this is the old path C/None.
                            let (color_view, resolve_view) = match msaa {
                                Some(tex) => (&tex.view, Some(&canvas.view)),
                                None => (&canvas.view, None),
                            };
                            let mut rp = encoder.begin_render_pass(&wgpu::RenderPassDescriptor {
                                label: Some("webgpu-pass"),
                                color_attachments: &[Some(wgpu::RenderPassColorAttachment {
                                    view: color_view,
                                    depth_slice: None,
                                    resolve_target: resolve_view,
                                    ops: wgpu::Operations {
                                        load: if color_load != 0 { wgpu::LoadOp::Load } else { wgpu::LoadOp::Clear(color) },
                                        store: if color_store != 0 { wgpu::StoreOp::Discard } else { wgpu::StoreOp::Store },
                                    },
                                })],
                                depth_stencil_attachment: depth_attachment,
                                timestamp_writes: None,
                                occlusion_query_set: None,
                                multiview_mask: None,
                            });
                            let mut has_pipeline = false;
                            for op in &ops {
                                match op {
                                    PassOp::Pipe(id) => {
                                        if let Some(pipeline) = gpu.pipelines.get(id) {
                                            rp.set_pipeline(pipeline);
                                            has_pipeline = true;
                                        }
                                    }
                                    PassOp::Bg { index, id, offsets } => {
                                        if let Some(bind_group) = gpu.bgs.get(id) {
                                            rp.set_bind_group(*index, bind_group, offsets);
                                        }
                                    }
                                    PassOp::Vb(slot, buffer) => {
                                        if let Some(b) = gpu.buffers.get(buffer) {
                                            rp.set_vertex_buffer(*slot, b.slice(..));
                                        }
                                    }
                                    PassOp::Ib(buffer, fmt) => {
                                        if let Some(b) = gpu.buffers.get(buffer) {
                                            rp.set_index_buffer(
                                                b.slice(..),
                                                if *fmt == 0 {
                                                    wgpu::IndexFormat::Uint16
                                                } else {
                                                    wgpu::IndexFormat::Uint32
                                                },
                                            );
                                        }
                                    }
                                    PassOp::Draw(count) => {
                                        if has_pipeline {
                                            rp.draw(0..*count, 0..1);
                                        }
                                    }
                                    PassOp::DrawIndexed(count) => {
                                        if has_pipeline {
                                            rp.draw_indexed(0..*count, 0, 0..1);
                                        }
                                    }
                                }
                            }
                        }
                        state.queue.submit(Some(encoder.finish()));
                        // NB: no device.poll(Wait) here: the layer thread submits the raw barrier and Skia work
                        //     on the same VkQueue after this, so submission order (and the barrier) makes the
                        //     render visible; waiting for the GPU here cost ~2-3 ms per frame.
                        if let Some(canvas) = gpu.canvases.get_mut(&canvas_id) {
                            canvas.dirty = true;
                        }
                        gpu.passes += 1;
                        passes += 1;
                    }
                }
            }
            _ => {
                gpu.errors += 1;
            }
        }
    }
    passes
}

/// The raw VkImage of a per-canvas texture, or 0 if none was created yet.
#[no_mangle]
pub extern "C" fn wgpu_poc_gpu_canvas_image(canvas_id: u64) -> u64 {
    use ash::vk::Handle as _;
    let gpu = GPU.lock().unwrap_or_else(|e| e.into_inner());
    let Some(gpu) = gpu.as_ref() else {
        return 0;
    };
    let Some(canvas) = gpu.canvases.get(&canvas_id) else {
        return 0;
    };
    let Some(hal) = (unsafe { canvas.texture.as_hal::<wgpu::hal::api::Vulkan>() }) else {
        return 0;
    };
    unsafe { hal.raw_handle().as_raw() }
}

#[no_mangle]
pub extern "C" fn wgpu_poc_gpu_canvas_width(canvas_id: u64) -> u32 {
    let gpu = GPU.lock().unwrap_or_else(|e| e.into_inner());
    gpu.as_ref().and_then(|g| g.canvases.get(&canvas_id)).map(|c| c.width).unwrap_or(0)
}

#[no_mangle]
pub extern "C" fn wgpu_poc_gpu_canvas_height(canvas_id: u64) -> u32 {
    let gpu = GPU.lock().unwrap_or_else(|e| e.into_inner());
    gpu.as_ref().and_then(|g| g.canvases.get(&canvas_id)).map(|c| c.height).unwrap_or(0)
}

/// 1 if a pass rendered into that canvas since the last call.
#[no_mangle]
pub extern "C" fn wgpu_poc_gpu_take_dirty(canvas_id: u64) -> i32 {
    let mut gpu = GPU.lock().unwrap_or_else(|e| e.into_inner());
    if let Some(gpu) = gpu.as_mut() {
        if let Some(canvas) = gpu.canvases.get_mut(&canvas_id) {
            if canvas.dirty {
                canvas.dirty = false;
                return 1;
            }
        }
    }
    0
}

/// Fills `out` with the ids of all canvases that have a texture (ascending); returns how many were written.
#[no_mangle]
pub extern "C" fn wgpu_poc_gpu_canvas_ids(out: *mut u64, max: u32) -> u32 {
    let gpu = GPU.lock().unwrap_or_else(|e| e.into_inner());
    let Some(gpu) = gpu.as_ref() else {
        return 0;
    };
    let mut ids: Vec<u64> = gpu.canvases.keys().copied().collect();
    ids.sort_unstable();
    let n = ids.len().min(max as usize);
    if !out.is_null() {
        for (index, id) in ids.iter().take(n).enumerate() {
            unsafe {
                *out.add(index) = *id;
            }
        }
    }
    n as u32
}

#[no_mangle]
pub extern "C" fn wgpu_poc_gpu_stats(out_passes: *mut u64, out_errors: *mut u32) {
    let gpu = GPU.lock().unwrap_or_else(|e| e.into_inner());
    if let Some(gpu) = gpu.as_ref() {
        unsafe {
            if !out_passes.is_null() {
                *out_passes = gpu.passes;
            }
            if !out_errors.is_null() {
                *out_errors = gpu.errors;
            }
        }
    }
}
