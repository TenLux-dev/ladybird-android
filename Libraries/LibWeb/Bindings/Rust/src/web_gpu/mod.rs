//! WebGPU (https://gpuweb.github.io/gpuweb/) — I1..I4: navigator.gpu -> requestAdapter ->
//! requestDevice -> buffers/textures/samplers/shader/pipeline/bind groups/command encoder ->
//! render pass / copies -> draw/drawIndexed -> finish -> queue.submit; readback via
//! mapAsync (shared-memory mailbox round trip to the compositor VM).
//!
//! The command text goes to the compositor's WebGpuHost (Services/Compositor/WebGpuLayer.cpp)
//! which executes it on the wgpu device and renders into a per-canvas texture that the zero-copy
//! layer samples with Skia.

use std::sync::Mutex;
use std::sync::atomic::{AtomicU32, AtomicU64, AtomicUsize, Ordering};
use std::time::{Duration, Instant};

pub(crate) mod gpu;
pub(crate) mod gpu_adapter;
pub(crate) mod gpu_adapter_info;
pub(crate) mod gpu_bind_group;
pub(crate) mod gpu_bind_group_layout;
pub(crate) mod gpu_buffer;
pub(crate) mod gpu_canvas_context;
pub(crate) mod gpu_command_buffer;
pub(crate) mod gpu_command_encoder;
pub(crate) mod gpu_compute_pass_encoder;
pub(crate) mod gpu_compute_pipeline;
pub(crate) mod gpu_device;
pub(crate) mod gpu_error;
pub(crate) mod gpu_pipeline_layout;
pub(crate) mod gpu_queue;
pub(crate) mod gpu_render_pass_encoder;
pub(crate) mod gpu_render_pipeline;
pub(crate) mod gpu_sampler;
pub(crate) mod gpu_shader_module;
pub(crate) mod gpu_supported_limits;
pub(crate) mod gpu_texture;
pub(crate) mod gpu_texture_view;
pub(crate) mod gpu_uncaptured_error_event;

/// Command text for the compositor's WebGPU VM, filled by createBuffer/createTexture/createSampler/
/// createShaderModule/writeBuffer/writeTexture/createRenderPipeline/getCurrentTexture/beginRenderPass/
/// set*/draw*/copy*/end and sent by GPUQueue.submit().
static PENDING_COMMANDS: Mutex<String> = Mutex::new(String::new());
static NEXT_OBJECT_ID: AtomicU32 = AtomicU32::new(1);
static NEXT_CANVAS_ID: AtomicU64 = AtomicU64::new(1);

pub(crate) fn next_object_id() -> u32 {
    NEXT_OBJECT_ID.fetch_add(1, Ordering::Relaxed)
}

pub(crate) fn next_canvas_id() -> u64 {
    NEXT_CANVAS_ID.fetch_add(1, Ordering::Relaxed)
}

pub(crate) fn push_command(text: &str) {
    PENDING_COMMANDS
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .push_str(text);
}

pub(crate) fn take_commands() -> String {
    let mut pending = PENDING_COMMANDS.lock().unwrap_or_else(|e| e.into_inner());
    core::mem::take(&mut *pending)
}

pub(crate) fn utf16_to_utf8(string: &ak::Utf16String) -> String {
    String::from_utf16_lossy(&string.to_utf16())
}

pub(crate) fn hex_encode(bytes: &[u8]) -> String {
    use core::fmt::Write as _;
    let mut out = String::with_capacity(bytes.len() * 2);
    for byte in bytes {
        let _ = write!(out, "{:02x}", byte);
    }
    out
}

/// Sends command text for a canvas to the compositor over the page's CompositorConnection.
pub(crate) fn send_webgpu_commands(
    connection: crate::compositor_connection::CompositorConnection,
    canvas_id: u64,
    commands: &[u8],
) {
    use libcompositing_rust::ipc_types::compositor_web_content_server::messages::WebgpuCommands;
    let Some(buffer) = crate::compositor_connection::SharedBuffer::create(commands.len()) else {
        return;
    };
    // SAFETY: The shared buffer has room for the commands, and nothing else writes it yet.
    unsafe { core::ptr::copy_nonoverlapping(commands.as_ptr(), buffer.as_ptr(), commands.len()) };
    let message = WebgpuCommands {
        canvas_id,
        commands: buffer.for_message(),
    };
    let _ = connection.post(message);
}

// ---- I4: readback mailbox ----
//
// mapAsync() needs bytes from the compositor's wgpu device. A shared-memory mailbox (1 MiB + a
// 16-byte header: u64 seq, u64 len) is registered once with the compositor via the
// webgpu_readback_mailbox IPC message. The layer thread's VM executes "mapbuffer <id> <offset>
// <size> <seq>", writes the mapped bytes into the mailbox, then stores seq with release ordering;
// mapAsync spins on seq (acquire) until it matches, copies the bytes and resolves the promise.

// NB: CompositorConnection wraps a NonNull<c_void> (not Send), so the last connection lives in a
// thread-local: getCurrentTexture/submit and mapAsync all run on the page's main thread.
thread_local! {
    static LAST_CONNECTION: core::cell::RefCell<Option<(crate::compositor_connection::CompositorConnection, u64)>> =
        const { core::cell::RefCell::new(None) };
}
static MAILBOX_PTR: AtomicUsize = AtomicUsize::new(0);
static MAILBOX_SIZE: AtomicUsize = AtomicUsize::new(0);
static MAILBOX_INIT: Mutex<()> = Mutex::new(());
static NEXT_READBACK_SEQ: AtomicU64 = AtomicU64::new(1);

pub(crate) fn remember_connection(
    connection: crate::compositor_connection::CompositorConnection,
    canvas_id: u64,
) {
    LAST_CONNECTION.with(|slot| {
        *slot.borrow_mut() = Some((connection, canvas_id));
    });
}

pub(crate) fn last_connection() -> Option<crate::compositor_connection::CompositorConnection> {
    LAST_CONNECTION.with(|slot| slot.borrow().as_ref().map(|(connection, _)| *connection))
}

const MAILBOX_DATA_SIZE: usize = 256 * 1024;
const MAILBOX_ERROR_FLAG: u64 = 1 << 63;

/// One WGSL diagnostic reported by naga in the compositor VM.
#[derive(Clone)]
pub(crate) struct WGSLMessage {
    pub(crate) kind: u32, // 0 = error, 1 = warning, 2 = info
    pub(crate) line: u64,
    pub(crate) col: u64,
    pub(crate) offset: u64,
    pub(crate) length: u64,
    pub(crate) message: String,
}

fn ensure_mailbox() -> Result<(usize, usize), &'static str> {
    let ptr = MAILBOX_PTR.load(Ordering::Acquire);
    if ptr != 0 {
        return Ok((ptr, MAILBOX_SIZE.load(Ordering::Acquire)));
    }
    let _guard = MAILBOX_INIT.lock().unwrap_or_else(|e| e.into_inner());
    let ptr = MAILBOX_PTR.load(Ordering::Acquire);
    if ptr != 0 {
        return Ok((ptr, MAILBOX_SIZE.load(Ordering::Acquire)));
    }
    let connection = last_connection().ok_or("no compositor connection")?;
    const SIZE: usize = 16 + MAILBOX_DATA_SIZE;
    let buffer = crate::compositor_connection::SharedBuffer::create(SIZE).ok_or("shared buffer allocation failed")?;
    let ptr = buffer.as_ptr() as usize;
    // SAFETY: the shared buffer is at least 16 bytes; zero the header (seq, len).
    unsafe { core::ptr::write_bytes(ptr as *mut u8, 0, 16) };
    use libcompositing_rust::ipc_types::compositor_web_content_server::messages::WebgpuReadbackMailbox;
    let message = WebgpuReadbackMailbox {
        buffer: buffer.for_message(),
    };
    if !connection.post(message) {
        return Err("posting the mailbox message failed");
    }
    // The compositor keeps its own mapping, so the buffer must stay alive for the process lifetime.
    std::mem::forget(buffer);
    MAILBOX_PTR.store(ptr, Ordering::Release);
    MAILBOX_SIZE.store(SIZE, Ordering::Release);
    Ok((ptr, SIZE))
}

/// Sends one command with a fresh sequence number and waits for the VM's mailbox answer.
pub(crate) fn mailbox_roundtrip(build: impl FnOnce(u64) -> String) -> Result<Vec<u8>, &'static str> {
    mailbox_roundtrip_timeout(build, 2500)
}

/// Like mailbox_roundtrip, but with an explicit timeout (short for validation/fence queries so a page
/// never blocks its main thread for long while the layer is still starting).
fn mailbox_roundtrip_timeout(build: impl FnOnce(u64) -> String, timeout_ms: u64) -> Result<Vec<u8>, &'static str> {
    let (ptr, total) = ensure_mailbox()?;
    let connection = last_connection().ok_or("no compositor connection")?;
    let seq = NEXT_READBACK_SEQ.fetch_add(1, Ordering::Relaxed);
    let text = build(seq);
    // Flush queued creation commands first (e.g. the "shader" command a shaderinfo query is about),
    // so the VM executes them before the query.
    let pending = take_commands();
    if !pending.is_empty() {
        send_webgpu_commands(connection, 0, pending.as_bytes());
    }
    send_webgpu_commands(connection, 0, text.as_bytes());
    let deadline = Instant::now() + Duration::from_millis(timeout_ms);
    loop {
        // SAFETY: the mailbox pointer is valid for the process lifetime; seq is at offset 0, len at 8.
        let seen = unsafe { (*(ptr as *const AtomicU64)).load(Ordering::Acquire) };
        if seen == seq {
            let len = unsafe { *((ptr + 8) as *const u64) } as usize;
            if len > total - 16 {
                return Err("mailbox length is out of range");
            }
            let data = unsafe { core::slice::from_raw_parts((ptr + 16) as *const u8, len) }.to_vec();
            return Ok(data);
        }
        if seen == seq | MAILBOX_ERROR_FLAG {
            let code = unsafe { *((ptr + 8) as *const u64) };
            return Err(match code {
                1 => "VM: buffer not found",
                2 => "VM: range is outside the buffer",
                3 => "VM: wgpu map callback returned an error",
                4 => "VM: timed out waiting for the wgpu map callback",
                5 => "VM: map callback channel closed",
                _ => "VM: unknown error",
            });
        }
        if Instant::now() >= deadline {
            return Err("timed out waiting for the compositor VM");
        }
        std::thread::sleep(Duration::from_micros(150));
    }
}

/// Requests the bytes of a GPUBuffer range from the compositor VM (synchronous round trip).
/// A3 prod: factual adapter/device caps from the compositor VM ("caps <seq>" -> readback mailbox reply:
/// one line of "key=value;key=value;..."). Short timeout: if the layer is not up yet this fails and
/// the caller (GPUSupportedLimits) reports capsKnown=false / defaults and retries on a later access.
pub(crate) fn caps_query() -> Result<String, &'static str> {
    let data = mailbox_roundtrip_timeout(|seq| format!("caps {}\n", seq), 900)?;
    let Ok(text) = core::str::from_utf8(&data) else {
        return Err("caps: invalid response");
    };
    Ok(text.trim().to_string())
}

pub(crate) fn buffer_readback(buffer_id: u32, offset: u64, size: u64) -> Result<Vec<u8>, &'static str> {
    if size as usize > MAILBOX_DATA_SIZE {
        return Err("readback size is larger than the mailbox");
    }
    mailbox_roundtrip(|seq| format!("mapbuffer {} {} {} {}\n", buffer_id, offset, size, seq))
}

/// Asks the VM for the WGSL diagnostics of a shader source (naga parse + validation in :Compositor).
pub(crate) fn shader_check(shader_id: u32) -> Result<Vec<WGSLMessage>, &'static str> {
    // short timeout: if the layer is still starting, report no diagnostics instead of blocking the page.
    let data = mailbox_roundtrip_timeout(|seq| format!("shaderinfo {} {}\n", shader_id, seq), 450)?;
    let Ok(text) = core::str::from_utf8(&data) else {
        return Err("shaderinfo: invalid response");
    };
    let mut out = Vec::new();
    for line in text.lines() {
        let mut parts = line.splitn(6, '\t');
        let kind = parts.next().and_then(|s| s.parse::<u32>().ok()).unwrap_or(0);
        let line_no = parts.next().and_then(|s| s.parse::<u64>().ok()).unwrap_or(0);
        let col = parts.next().and_then(|s| s.parse::<u64>().ok()).unwrap_or(0);
        let offset = parts.next().and_then(|s| s.parse::<u64>().ok()).unwrap_or(0);
        let length = parts.next().and_then(|s| s.parse::<u64>().ok()).unwrap_or(0);
        let message = parts.next().unwrap_or("").to_string();
        out.push(WGSLMessage {
            kind,
            line: line_no,
            col,
            offset,
            length,
            message,
        });
    }
    Ok(out)
}

/// Waits until the VM's wgpu device has finished all submitted work (queue.onSubmittedWorkDone).
pub(crate) fn queue_fence() -> Result<(), &'static str> {
    mailbox_roundtrip_timeout(|seq| format!("fence {}\n", seq), 450).map(|_| ())
}

/// I6: pops the wgpu errors recorded in the compositor VM since the last pop that match the JS error
/// scope filter (0 validation, 1 out-of-memory, 2 internal). Short timeout: if the layer is not
/// running yet, report no errors instead of blocking the page.
pub(crate) fn errorscope_pop(filter: u32) -> Result<Vec<String>, &'static str> {
    let data = mailbox_roundtrip_timeout(|seq| format!("errorscope_pop {} {}\n", filter, seq), 900)?;
    let Ok(text) = core::str::from_utf8(&data) else {
        return Err("errorscope_pop: invalid response");
    };
    Ok(text.lines().filter(|line| !line.is_empty()).map(|line| line.to_string()).collect())
}

/// I6: GPUDevice.destroy() — releases the VM's per-device wgpu resources (buffers, textures,
/// pipelines, bind groups, shaders, samplers, layouts).
pub(crate) fn device_destroy() -> Result<(), &'static str> {
    mailbox_roundtrip_timeout(|seq| format!("devicedestroy {}\n", seq), 1200).map(|_| ())
}
