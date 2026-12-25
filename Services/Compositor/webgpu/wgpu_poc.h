// C ABI between the Rust wgpu 29 staticlib and the C++/JNI Android side.
// Must match #[repr(C)] WgpuPocResult in poc/rust/src/lib.rs.
#pragma once

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct WgpuPocResult {
    int32_t ok;
    uint32_t width;
    uint32_t height;
    uint32_t bytes_per_row;
    uint8_t adapter_name[128];
    uint32_t backend;
    uint32_t device_type;
    int64_t adapter_us;
    int64_t device_us;
    int64_t pipeline_us;
    int64_t submit_us;
    int64_t readback_us;
    int64_t copy_us;
    int64_t total_us;
    uint8_t center_r;
    uint8_t center_g;
    uint8_t center_b;
    uint8_t center_a;
    uint8_t corner_r;
    uint8_t corner_g;
    uint8_t corner_b;
    uint8_t error[192];
} WgpuPocResult;

WgpuPocResult wgpu_poc_render(uint32_t width, uint32_t height, uint8_t* out_ptr, size_t out_len);

// Steady-state loop: render another frame with the cached wgpu objects from wgpu_poc_render.
typedef struct WgpuPocFrame {
    int32_t ok;
    int64_t submit_us;
    int64_t readback_us;
    int64_t copy_us;
    int64_t total_us;
    uint8_t center_r;
    uint8_t center_g;
    uint8_t center_b;
    uint8_t center_a;
    uint8_t error[160];
} WgpuPocFrame;

WgpuPocFrame wgpu_poc_render_next(uint8_t* out_ptr, size_t out_len);
void wgpu_poc_release(void);

// Zero-copy step 1: raw Vulkan handles behind wgpu 29 via as_hal (after wgpu_poc_render).
typedef struct WgpuPocHalProbe {
    int32_t ok;
    int32_t has_instance_hal;
    int32_t has_adapter_hal;
    int32_t has_device_hal;
    int32_t has_queue_hal;
    int32_t has_texture_hal;
    uint64_t vk_image;
    uint64_t vk_instance;
    uint64_t vk_physical_device;
    uint64_t vk_device;
    uint64_t vk_queue;
    int32_t queue_family_index;
    int32_t queue_index;
    uint8_t error[192];
} WgpuPocHalProbe;

WgpuPocHalProbe wgpu_poc_hal_probe(void);

// Zero-copy step 2 ("one VkDevice"): wgpu renders the triangle into texture T, returns raw
// handles of wgpu's VkInstance/VkPhysicalDevice/VkDevice/VkQueue + T (to sample) and S (Skia
// render target). Call after wgpu_poc_render().
typedef struct WgpuPocZc {
    int32_t ok;
    uint32_t width;
    uint32_t height;
    uint32_t api_version;
    uint64_t vk_instance;
    uint64_t vk_physical_device;
    uint64_t vk_device;
    uint64_t vk_queue;
    uint32_t queue_family_index;
    uint32_t pad;
    uint64_t image_t;
    uint64_t image_s;
    uint8_t error[192];
} WgpuPocZc;

WgpuPocZc wgpu_poc_zc_setup(uint32_t width, uint32_t height);
// A1 3D: recreate the cube render target (color+depth) at a new size; returns fresh raw handles.
WgpuPocZc wgpu_poc_zc_resize(uint32_t width, uint32_t height);
int64_t wgpu_poc_zc_render_t(void);
float wgpu_poc_zc_phase_deg(void);
uint64_t wgpu_poc_zc_frame_index(void);


/* I2: WebGPU canvas command VM (Rust gpu_vm section of the wgpu_poc staticlib). */
int32_t wgpu_poc_gpu_execute(uint64_t canvas_id, uint8_t const* data, size_t len);
/* I4: shared-memory mailbox (16-byte header + data) the VM writes mapAsync readbacks into. */
void wgpu_poc_set_readback_mailbox(uint8_t* data, size_t len);
uint64_t wgpu_poc_gpu_canvas_image(uint64_t canvas_id);
uint32_t wgpu_poc_gpu_canvas_width(uint64_t canvas_id);
uint32_t wgpu_poc_gpu_canvas_height(uint64_t canvas_id);
int32_t wgpu_poc_gpu_take_dirty(uint64_t canvas_id);
uint32_t wgpu_poc_gpu_canvas_ids(uint64_t* out, uint32_t max);
void wgpu_poc_gpu_stats(uint64_t* out_passes, uint32_t* out_errors);

#ifdef __cplusplus
}
#endif
