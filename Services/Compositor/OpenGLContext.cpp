/*
 * Copyright (c) 2024, Aliaksandr Kalenik <kalenik.aliaksandr@gmail.com>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Define GL_GLEXT_PROTOTYPES before OpenGLContext.h pulls in the GL headers without it.
#define GL_GLEXT_PROTOTYPES 1
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>
extern "C" {
#include <GLES2/gl2ext_angle.h>
}
#include <GLES3/gl3.h>

// Define EGL_EGLEXT_PROTOTYPES before eglext.h pulls in the ANGLE extension headers without it.
#define EGL_EGLEXT_PROTOTYPES 1
#include <EGL/egl.h>
#include <EGL/eglext.h>
extern "C" {
#include <EGL/eglext_angle.h>
}

#include <AK/HashMap.h>
#include <AK/OwnPtr.h>
#include <AK/String.h>
#include <Compositor/PaintingSurface.h>
#include <LibGfx/Bitmap.h>
#include <LibGfx/SharedImageBuffer.h>
#ifdef USE_VULKAN_DMABUF_IMAGES
#    include <LibGfx/VulkanImage.h>
#endif
#include <Compositor/OpenGLContext.h>
#include <LibFileSystem/FileSystem.h>
#include <stdlib.h>
#include <string.h>
#include <Compositor/SkiaBackendContext.h>
#include <Compositor/SkiaUtils.h>
#include <AK/Format.h>
#include <AK/QuickSort.h>
#include <AK/Time.h>
#include <AK/ByteString.h>

#include <core/SkCanvas.h>
#include <core/SkImage.h>

#ifdef AK_OS_ANDROID
#    include <Compositor/AndroidHardwareBufferSurface.h>
#    include <android/hardware_buffer.h>
#    include <core/SkBitmap.h>
#    include <core/SkPaint.h>
#    include <core/SkSurface.h>
#    include <gpu/ganesh/GrBackendSemaphore.h>
#    include <gpu/ganesh/GrDirectContext.h>
#    include <gpu/ganesh/vk/GrVkBackendSemaphore.h>
#endif

#ifdef USE_DIRECTX
#    include <LibCore/Handle.h>
#    include <LibGfx/D3DSharedTexture.h>
#    include <LibGfx/Direct3DContext.h>
#    include <d3d11_4.h>
#    include <d3d12.h>
#    include <wrl/client.h>
#endif

namespace Compositor {

using namespace Compositing::WebGL;

namespace {
bool webgl_perf_stats_enabled()
{
    static bool enabled = FileSystem::exists(ByteString("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/perf-stats.flag"));
    return enabled;
}

#ifdef AK_OS_ANDROID
bool webgl_ahb_painting_enabled()
{
    static bool enabled = FileSystem::exists(ByteString("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/webgl-ahb-painting.flag"));
    return enabled;
}

// D2: матрица флагов WebGL (файлы в .../Android/data/tech.tenlux.ladybird/files/):
//   (нет флагов)                              → CPU-путь (как раньше)
//   webgl-shared.flag                         → shared AHB surface + glFinish (MVP)
//   webgl-shared.flag + webgl-fence.flag      → shared AHB + fence: glFlush + EGL native fence → VkSemaphore,
//                                               GPU-wait в Skia (GrDirectContext::wait) перед флашем кадра (основной режим)
//   … + webgl-fence-cpu.flag                  → fence CPU-wait (eglClientWaitSyncKHR) — диагностика/fallback
//   webgl-shared.flag + webgl-fence-off.flag  → shared AHB + glFinish (kill switch fence)
//   webgl-shared-off.flag / gpu-compositor-failed.flag → CPU-путь
//   preserveDrawingBuffer=true                → CPU-путь (GL_CHROMIUM_copy_texture на Moto нет; preserve в shared не поддержать)
// webgl-fence.flag работает только вместе с webgl-shared.flag.
bool webgl_shared_surface_flag_enabled()
{
    static bool enabled = [] {
        auto const* files_dir = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files";
        if (FileSystem::exists(ByteString::formatted("{}/gpu-compositor-failed.flag", files_dir)))
            return false;
#ifdef LADYBIRD_PROD_DEFAULTS
        // PRODUCT JIT defaults (round 13): shared AHB surface ON by default; kill switch webgl-shared-off.flag.
        if (FileSystem::exists(ByteString::formatted("{}/webgl-shared-off.flag", files_dir)))
            return false;
        return true;
#else
        if (!FileSystem::exists(ByteString::formatted("{}/webgl-shared.flag", files_dir)))
            return false;
        if (FileSystem::exists(ByteString::formatted("{}/webgl-shared-off.flag", files_dir)))
            return false;
        return true;
#endif
    }();
    return enabled;
}

// D2 fence v2: fence (GPU-wait через VkSemaphore). В product JIT сборке ON по умолчанию вместе с shared AHB;
// webgl-fence-off.flag — kill switch: возвращает MVP-поведение (glFinish на present).
bool webgl_fence_flag_enabled()
{
    static bool enabled = [] {
        auto const* files_dir = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files";
        if (FileSystem::exists(ByteString::formatted("{}/webgl-fence-off.flag", files_dir)))
            return false;
#ifdef LADYBIRD_PROD_DEFAULTS
        // PRODUCT JIT defaults (round 13): fence ON by default (only together with webgl-shared).
        return true;
#else
        if (!FileSystem::exists(ByteString::formatted("{}/webgl-fence.flag", files_dir)))
            return false;
        return true;
#endif
    }();
    return enabled;
}

// webgl-fence-cpu.flag — диагностический режим: CPU-wait (eglClientWaitSyncKHR) вместо GPU-wait через VkSemaphore.
bool webgl_fence_cpu_wait_flag_enabled()
{
    static bool enabled = FileSystem::exists(ByteString("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/webgl-fence-cpu.flag"));
    return enabled;
}

struct WebglFenceStats {
    u64 created { 0 };
    u64 gpu_waits { 0 };
    u64 cpu_waits { 0 };
    u64 timeouts { 0 };
    u64 fallbacks { 0 };
    u64 create_failures { 0 };
    u64 dup_failures { 0 };
    u64 semaphore_import_failures { 0 };
    u64 gpu_wait_failures { 0 };
};

WebglFenceStats& webgl_fence_stats()
{
    static WebglFenceStats stats;
    return stats;
}

// 100 мс: заведомо больше кадра; при таймауте/ошибке CPU-wait — fallback glFinish с логом и счётчиком.
constexpr EGLTimeKHR webgl_fence_wait_timeout_ns = 100'000'000;

Vector<OpenGLContext*>& webgl_shared_context_registry()
{
    static Vector<OpenGLContext*> contexts;
    return contexts;
}

// Fence v2: fence, который нужно дождаться до флаша кадра, сэмплящего AHB-поверхность WebGL-канваса.
// semaphore != VK_NULL_HANDLE → GPU-wait через Skia; sync (EGL) остаётся для CPU-fallback и удаляется после.
struct FrameGpuWait {
    EGLSync sync { EGL_NO_SYNC };
    VkSemaphore semaphore { VK_NULL_HANDLE };
    EGLDisplay display { EGL_NO_DISPLAY };
    EGLContext context { EGL_NO_CONTEXT };
    GrDirectContext* sk_context { nullptr };
};

Vector<FrameGpuWait>& frame_gpu_waits()
{
    static Vector<FrameGpuWait> waits;
    return waits;
}

struct PendingSemaphoreRelease {
    u64 token { 0 };
    VkSemaphore semaphore { VK_NULL_HANDLE };
};

Vector<PendingSemaphoreRelease>& pending_semaphore_releases()
{
    static Vector<PendingSemaphoreRelease> pending;
    return pending;
}
#endif

void log_webgl_timing(char const* name, Vector<long long>& values)
{
    if (values.size() < 60 || !webgl_perf_stats_enabled())
        return;
    auto copy = values;
    quick_sort(copy);
    auto p50 = copy[copy.size() / 2];
    auto p95 = copy[(copy.size() * 95) / 100];
    warnln("FRAME-COST(webgl:{}): n={} p50={}мкс p95={}мкс", name, values.size(), p50, p95);
    values.clear();
}
}

#ifdef USE_DIRECTX
struct D3DDrawingBufferSync {
    struct SharedFence {
        Microsoft::WRL::ComPtr<ID3D11Fence> d3d11;
        Microsoft::WRL::ComPtr<ID3D12Fence> d3d12;

        bool initialize(ID3D11Device5& device11, ID3D12Device& device12)
        {
            if (FAILED(device12.CreateFence(0, D3D12_FENCE_FLAG_SHARED, IID_PPV_ARGS(&d3d12))))
                return false;
            HANDLE handle = nullptr;
            if (FAILED(device12.CreateSharedHandle(d3d12.Get(), nullptr, GENERIC_ALL, nullptr, &handle)))
                return false;
            auto shared_handle = Core::Handle::adopt(handle);
            return SUCCEEDED(device11.OpenSharedFence(shared_handle.native(), IID_PPV_ARGS(&d3d11)));
        }
    };

    static Optional<D3DDrawingBufferSync> create(EGLDisplay, ID3D12Device&);
    bool synchronize(ID3D12CommandQueue&);

    Microsoft::WRL::ComPtr<ID3D11DeviceContext4> angle_context;
    SharedFence drawing_finished;
    SharedFence compositing_finished;
    u64 value { 0 };
};
#endif

struct OpenGLContext::ColorBuffer {
    RefPtr<Gfx::PaintingSurface> painting_surface;
#ifdef AK_OS_MACOS
    OwnPtr<Gfx::SharedImageBuffer> shared_image_buffer;
#endif
#if defined(AK_OS_MACOS) || defined(USE_DIRECTX)
    RefPtr<PresentableSurface> presentable_surface;
#endif
    EGLSurface surface { EGL_NO_SURFACE };
#if defined(USE_VULKAN_DMABUF_IMAGES) || defined(USE_DIRECTX) || defined(AK_OS_ANDROID)
    EGLImage egl_image { EGL_NO_IMAGE };
#endif
#ifdef AK_OS_ANDROID
    // D2 fence v2: EGL fence, сигнализируемый когда GPU закончит писать этот AHB (создаётся на present, в fence-режиме).
    EGLSync gpu_fence { EGL_NO_SYNC };
    // Тот же fence, импортированный в VkSemaphore для GPU-wait в Skia (VK_KHR_external_semaphore_fd).
    VkSemaphore gpu_semaphore { VK_NULL_HANDLE };
#endif
    GLuint texture { 0 };

    bool is_allocated() const { return painting_surface; }
};

struct OpenGLContext::Impl {
    AK_ALLOC_WITH_KMALLOC;

    EGLDisplay display { EGL_NO_DISPLAY };
    EGLConfig config { EGL_NO_CONFIG_KHR };
    EGLContext context { EGL_NO_CONTEXT };

    GLuint framebuffer { 0 };
    GLuint depth_buffer { 0 };
    // With antialiasing, the default framebuffer draws into multisampled renderbuffers, and is resolved into this one,
    // which holds the color buffer, before the drawing buffer is read or presented.
    GLuint resolve_framebuffer { 0 };
    GLuint multisample_color_buffer { 0 };
    EGLint texture_target { 0 };
    bool uses_cpu_painting_surface { false };
#ifdef AK_OS_ANDROID
    // D2 fence v2: shared-путь без glFinish на present (glFlush + EGL fence, ожидание перед флашем кадра).
    bool gpu_fence_enabled { false };
    // true → GPU-wait через VkSemaphore (Skia GrDirectContext::wait); false → CPU eglClientWaitSyncKHR (fallback).
    bool gpu_fence_gpu_wait { false };
#endif
    // D1 optim: reusable CPU readback bitmap (avoid allocating a full-size bitmap every frame).
    RefPtr<Gfx::Bitmap> readback_bitmap {};
    Gfx::IntSize readback_bitmap_size {};
    Optional<bool> supports_copy_texture {};

    // A shared drawing buffer is composited straight from GPU memory, so presenting moves the default framebuffer
    // to another color buffer instead of letting the page draw over the frame being composited. Besides the
    // presented buffer and the one being drawn, a third holds the frame presented before, which a raster submitted
    // before the latest present may still be reading on the GPU. A fourth is allocated only while the window server
    // shows the buffers itself and still reads the other two. The CPU painting surface is a copy made when
    // presenting, so it only uses the first.
    static constexpr size_t usual_color_buffer_count = 3;
    Array<ColorBuffer, usual_color_buffer_count + 1> color_buffers {};
    // What Skia draws for an upload into one of the page's textures, at the size of the latest upload.
    ColorBuffer upload_color_buffer {};
    Gfx::IntSize upload_color_buffer_size {};
    EGLSync upload_copy_fence { EGL_NO_SYNC };
    size_t drawing_color_buffer_index { 0 };
    Optional<size_t> presented_color_buffer_index {};

#ifdef USE_DIRECTX
    Optional<D3DDrawingBufferSync> drawing_buffer_sync {};
#endif

#ifdef USE_VULKAN_DMABUF_IMAGES
    struct {
        PFNEGLQUERYDMABUFFORMATSEXTPROC query_dma_buf_formats { nullptr };
        PFNEGLQUERYDMABUFMODIFIERSEXTPROC query_dma_buf_modifiers { nullptr };
    } ext_procs;
#endif
};

OpenGLContext::OpenGLContext(RefPtr<Gfx::SkiaBackendContext> skia_backend_context, Impl impl, WebGLVersion webgl_version, DrawingBufferOptions drawing_buffer_options)
    : m_skia_backend_context(move(skia_backend_context))
    , m_impl(make<Impl>(move(impl)))
    , m_webgl_version(webgl_version)
    , m_drawing_buffer_options(drawing_buffer_options)
{
#ifdef AK_OS_ANDROID
    webgl_shared_context_registry().append(this);
#endif
#ifdef USE_DIRECTX
    if (!m_impl->uses_cpu_painting_surface)
        m_impl->drawing_buffer_sync = D3DDrawingBufferSync::create(m_impl->display, *m_skia_backend_context->direct3d_context().device());
#endif
}

OpenGLContext::~OpenGLContext()
{
#ifdef AK_OS_ANDROID
    webgl_shared_context_registry().remove_first_matching([this](OpenGLContext* context) { return context == this; });
#endif
#ifdef ENABLE_WEBGL
    free_surface_resources();
    eglMakeCurrent(m_impl->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(m_impl->display, m_impl->context);
#endif
}

void OpenGLContext::free_surface_resources()
{
    m_impl->readback_bitmap = nullptr;
    m_impl->readback_bitmap_size = {};
#ifdef ENABLE_WEBGL
    eglMakeCurrent(m_impl->display, EGL_NO_SURFACE, EGL_NO_SURFACE, m_impl->context);

    if (m_impl->framebuffer) {
        glDeleteFramebuffers(1, &m_impl->framebuffer);
        m_impl->framebuffer = 0;
    }

    if (m_impl->depth_buffer) {
        glDeleteRenderbuffers(1, &m_impl->depth_buffer);
        m_impl->depth_buffer = 0;
    }

    if (m_impl->resolve_framebuffer) {
        glDeleteFramebuffers(1, &m_impl->resolve_framebuffer);
        m_impl->resolve_framebuffer = 0;
    }

    if (m_impl->multisample_color_buffer) {
        glDeleteRenderbuffers(1, &m_impl->multisample_color_buffer);
        m_impl->multisample_color_buffer = 0;
    }

    for (auto& color_buffer : m_impl->color_buffers)
        free_color_buffer(color_buffer);
    wait_for_copy_out_of_upload_color_buffer();
    free_color_buffer(m_impl->upload_color_buffer);
    m_impl->upload_color_buffer_size = {};
    m_impl->drawing_color_buffer_index = 0;
    m_impl->presented_color_buffer_index.clear();
#endif
}

void OpenGLContext::free_color_buffer([[maybe_unused]] ColorBuffer& color_buffer)
{
#ifdef ENABLE_WEBGL
    if (color_buffer.texture) {
        glDeleteTextures(1, &color_buffer.texture);
        color_buffer.texture = 0;
    }

#    ifdef AK_OS_ANDROID
    if (color_buffer.gpu_fence != EGL_NO_SYNC) {
        eglDestroySyncKHR(m_impl->display, color_buffer.gpu_fence);
        color_buffer.gpu_fence = EGL_NO_SYNC;
    }
    if (color_buffer.gpu_semaphore != VK_NULL_HANDLE) {
        AndroidVulkan::destroy_native_fence_semaphore(color_buffer.gpu_semaphore);
        color_buffer.gpu_semaphore = VK_NULL_HANDLE;
    }
#    endif

#    if defined(USE_VULKAN_DMABUF_IMAGES) || defined(USE_DIRECTX) || defined(AK_OS_ANDROID)
    if (color_buffer.egl_image != EGL_NO_IMAGE) {
        eglDestroyImage(m_impl->display, color_buffer.egl_image);
        color_buffer.egl_image = EGL_NO_IMAGE;
    }
#    endif

    if (color_buffer.surface != EGL_NO_SURFACE) {
#    ifdef AK_OS_MACOS
        eglReleaseTexImage(m_impl->display, color_buffer.surface, EGL_BACK_BUFFER);
#    endif
        eglDestroySurface(m_impl->display, color_buffer.surface);
        color_buffer.surface = EGL_NO_SURFACE;
    }

    // NB: The compositor may still hold the painting surface of the presented buffer; it keeps the shared image alive.
    color_buffer.painting_surface = nullptr;
#    ifdef AK_OS_MACOS
    color_buffer.shared_image_buffer = nullptr;
#    endif
#    if defined(AK_OS_MACOS) || defined(USE_DIRECTX)
    color_buffer.presentable_surface = nullptr;
#    endif
#endif
}

#ifdef ENABLE_WEBGL
static EGLConfig get_egl_config(EGLDisplay display)
{
    EGLint const config_attribs[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
        EGL_RED_SIZE, 8,
        EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8,
        EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 24,
        EGL_STENCIL_SIZE, 8,
        EGL_NONE
    };

    EGLint number_of_configs;
    eglChooseConfig(display, config_attribs, NULL, 0, &number_of_configs);

    Vector<EGLConfig> configs;
    configs.resize(number_of_configs);
    eglChooseConfig(display, config_attribs, configs.data(), number_of_configs, &number_of_configs);
    return number_of_configs > 0 ? configs[0] : EGL_NO_CONFIG_KHR;
}

static bool extension_list_contains(GLenum list, StringView extension)
{
    auto const* extensions = reinterpret_cast<char const*>(glGetString(list));
    return extensions && StringView { extensions, strlen(extensions) }.split_view(' ').contains_slow(extension);
}

#    ifdef AK_OS_ANDROID
// D2 go/no-go smoke (23.12.2026): проверяет на драйвере Moto цепочку
// AHardwareBuffer -> EGLImage -> GL texture -> FBO -> glClear/glReadPixels -> Skia (Vulkan) в том же AHB.
// Запускается один раз за процесс и только под perf-stats.flag; рабочий WebGL-путь не меняет.
// Если GL-половина падает на каком-то шаге, Skia-половина всё равно проверяется на том же AHB.
static char const* smoke_gl_error_name(GLenum error)
{
    switch (error) {
    case GL_NO_ERROR:
        return "GL_NO_ERROR";
    case GL_INVALID_ENUM:
        return "GL_INVALID_ENUM";
    case GL_INVALID_VALUE:
        return "GL_INVALID_VALUE";
    case GL_INVALID_OPERATION:
        return "GL_INVALID_OPERATION";
    case GL_INVALID_FRAMEBUFFER_OPERATION:
        return "GL_INVALID_FRAMEBUFFER_OPERATION";
    case GL_OUT_OF_MEMORY:
        return "GL_OUT_OF_MEMORY";
    default:
        return "GL_OTHER_ERROR";
    }
}

static GLenum smoke_drain_gl_errors()
{
    GLenum first = GL_NO_ERROR;
    for (int i = 0; i < 16; ++i) {
        auto error = glGetError();
        if (error == GL_NO_ERROR)
            break;
        if (first == GL_NO_ERROR)
            first = error;
    }
    return first;
}

static bool smoke_rgba_is_green(u8 const* rgba)
{
    return rgba[0] <= 5 && rgba[1] >= 250 && rgba[2] <= 5 && rgba[3] >= 250;
}

static void run_android_webgl_shared_surface_smoke(EGLDisplay display, RefPtr<Gfx::SkiaBackendContext> const& skia_backend_context)
{
    static bool s_smoke_done = false;
    if (s_smoke_done || !webgl_perf_stats_enabled())
        return;
    s_smoke_done = true;

    constexpr int smoke_size = 64;
    auto step_ok = [](char const* step) { warnln("WEBGL-SHARED-SMOKE: step={}: ok", step); };
    char const* failed_step = nullptr;

    warnln("WEBGL-SHARED-SMOKE: begin ({}x{} AHardwareBuffer)", smoke_size, smoke_size);
    (void)smoke_drain_gl_errors();

    // --- 1. Проба расширений и символов (нужно для выбора пути D2) ---
    {
        auto const* egl_extensions = eglQueryString(display, EGL_EXTENSIONS);
        warnln("WEBGL-SHARED-SMOKE: egl_extensions={}", egl_extensions ? egl_extensions : "(null)");
        auto const* egl_vendor = eglQueryString(display, EGL_VENDOR);
        auto const* egl_version = eglQueryString(display, EGL_VERSION);
        warnln("WEBGL-SHARED-SMOKE: egl_vendor={} egl_version={}", egl_vendor ? egl_vendor : "(null)", egl_version ? egl_version : "(null)");
        auto has_egl_extension = [&](StringView name) {
            return egl_extensions && StringView { egl_extensions, strlen(egl_extensions) }.split_view(' ').contains_slow(name);
        };
        warnln("WEBGL-SHARED-SMOKE: egl_ext EGL_ANDROID_image_native_buffer={} EGL_KHR_fence_sync={} EGL_ANDROID_native_fence_sync={} EGL_KHR_image_base={}",
            has_egl_extension("EGL_ANDROID_image_native_buffer"sv) ? "yes" : "no",
            has_egl_extension("EGL_KHR_fence_sync"sv) ? "yes" : "no",
            has_egl_extension("EGL_ANDROID_native_fence_sync"sv) ? "yes" : "no",
            has_egl_extension("EGL_KHR_image_base"sv) ? "yes" : "no");

        auto const* gl_version = reinterpret_cast<char const*>(glGetString(GL_VERSION));
        auto const* gl_renderer = reinterpret_cast<char const*>(glGetString(GL_RENDERER));
        auto const* gl_vendor = reinterpret_cast<char const*>(glGetString(GL_VENDOR));
        warnln("WEBGL-SHARED-SMOKE: gl_version={} gl_renderer={} gl_vendor={}",
            gl_version ? gl_version : "(null)", gl_renderer ? gl_renderer : "(null)", gl_vendor ? gl_vendor : "(null)");

        auto const* requestable = reinterpret_cast<char const*>(glGetString(GL_REQUESTABLE_EXTENSIONS_ANGLE));
        warnln("WEBGL-SHARED-SMOKE: gl_requestable_extensions_angle={}", requestable ? requestable : "(null)");
        warnln("WEBGL-SHARED-SMOKE: gl_requestable GL_OES_EGL_image={} GL_NV_pixel_buffer_object={} GL_CHROMIUM_copy_texture={}",
            extension_list_contains(GL_REQUESTABLE_EXTENSIONS_ANGLE, "GL_OES_EGL_image"sv) ? "yes" : "no",
            extension_list_contains(GL_REQUESTABLE_EXTENSIONS_ANGLE, "GL_NV_pixel_buffer_object"sv) ? "yes" : "no",
            extension_list_contains(GL_REQUESTABLE_EXTENSIONS_ANGLE, "GL_CHROMIUM_copy_texture"sv) ? "yes" : "no");

        auto p_get_native_client_buffer = eglGetProcAddress("eglGetNativeClientBufferANDROID");
        auto p_create_image = eglGetProcAddress("eglCreateImage");
        auto p_create_image_khr = eglGetProcAddress("eglCreateImageKHR");
        auto p_destroy_image = eglGetProcAddress("eglDestroyImage");
        auto p_dup_native_fence = eglGetProcAddress("eglDupNativeFenceFDANDROID");
        auto p_create_sync = eglGetProcAddress("eglCreateSync");
        auto p_client_wait_sync = eglGetProcAddress("eglClientWaitSync");
        auto const* p_get_native_client_buffer_exported = reinterpret_cast<void const*>(&eglGetNativeClientBufferANDROID);
        auto const* p_create_image_exported = reinterpret_cast<void const*>(&eglCreateImage);
        warnln("WEBGL-SHARED-SMOKE: proc_via_eglGetProcAddress eglGetNativeClientBufferANDROID={} eglCreateImage={} eglCreateImageKHR={} eglDestroyImage={} eglDupNativeFenceFDANDROID={} eglCreateSync={} eglClientWaitSync={}",
            p_get_native_client_buffer ? "ok" : "null", p_create_image ? "ok" : "null", p_create_image_khr ? "ok" : "null",
            p_destroy_image ? "ok" : "null", p_dup_native_fence ? "ok" : "null", p_create_sync ? "ok" : "null",
            p_client_wait_sync ? "ok" : "null");
        warnln("WEBGL-SHARED-SMOKE: proc_exported_symbol eglGetNativeClientBufferANDROID={} eglCreateImage={}",
            p_get_native_client_buffer_exported ? "ok" : "null", p_create_image_exported ? "ok" : "null");
    }

    AHardwareBuffer_Desc description {};
    description.width = smoke_size;
    description.height = smoke_size;
    description.layers = 1;
    description.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    auto const gpu_only_usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;
    auto const full_usage = gpu_only_usage | AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN;
    description.usage = gpu_only_usage;
    auto const gpu_only_supported = AHardwareBuffer_isSupported(&description) != 0;
    description.usage = full_usage;
    auto const read_supported = AHardwareBuffer_isSupported(&description) != 0;
    warnln("WEBGL-SHARED-SMOKE: ahb_is_supported 64x64 R8G8B8A8_UNORM gpu_only={} with_cpu_read_often={}",
        gpu_only_supported ? "yes" : "no", read_supported ? "yes" : "no");

    AHardwareBuffer* ahb = nullptr;
    EGLImage image = EGL_NO_IMAGE;
    GLuint texture = 0;
    GLuint framebuffer = 0;
    GLint saved_viewport[4] { 0, 0, 0, 0 };
    glGetIntegerv(GL_VIEWPORT, saved_viewport);

    auto cleanup = [&] {
        if (framebuffer) {
            glDeleteFramebuffers(1, &framebuffer);
            framebuffer = 0;
        }
        if (texture) {
            glDeleteTextures(1, &texture);
            texture = 0;
        }
        if (image != EGL_NO_IMAGE) {
            eglDestroyImage(display, image);
            image = EGL_NO_IMAGE;
        }
        if (ahb) {
            AHardwareBuffer_release(ahb);
            ahb = nullptr;
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glBindTexture(GL_TEXTURE_2D, 0);
        glViewport(saved_viewport[0], saved_viewport[1], saved_viewport[2], saved_viewport[3]);
        (void)smoke_drain_gl_errors();
    };

    // --- 2. AHB ---
    auto const allocate_result = AHardwareBuffer_allocate(&description, &ahb);
    if (allocate_result != 0 || !ahb) {
        warnln("WEBGL-SHARED-SMOKE: step=ahb: fail (AHardwareBuffer_allocate rc={})", allocate_result);
        warnln("WEBGL-SHARED-SMOKE: verdict=NO-GO (failed_step=ahb)");
        cleanup();
        return;
    }
    {
        AHardwareBuffer_Desc actual {};
        AHardwareBuffer_describe(ahb, &actual);
        warnln("WEBGL-SHARED-SMOKE: step=ahb: ok ({}x{} format={} usage=0x{:x} stride={})", actual.width, actual.height, actual.format, actual.usage, actual.stride);
    }

    // --- 3. AHB -> EGLClientBuffer ---
    auto get_native_client_buffer = reinterpret_cast<PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC>(eglGetProcAddress("eglGetNativeClientBufferANDROID"));
    if (!get_native_client_buffer)
        get_native_client_buffer = &eglGetNativeClientBufferANDROID;
    auto const client_buffer = get_native_client_buffer ? get_native_client_buffer(ahb) : nullptr;
    if (!client_buffer) {
        warnln("WEBGL-SHARED-SMOKE: step=client_buffer: fail (eglGetNativeClientBufferANDROID returned null, egl_error=0x{:x})", eglGetError());
        failed_step = "client_buffer";
    } else {
        step_ok("client_buffer");
    }

    // --- 4. EGLClientBuffer -> EGLImage(EGL_NATIVE_BUFFER_ANDROID) ---
    if (!failed_step) {
        (void)eglGetError();
        image = eglCreateImage(display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, client_buffer, nullptr);
        if (image == EGL_NO_IMAGE) {
            auto const egl_error = eglGetError();
            warnln("WEBGL-SHARED-SMOKE: step=egl_image: fail (eglCreateImage returned EGL_NO_IMAGE, egl_error=0x{:x}) [display={} eglGetCurrentDisplay={}]",
                egl_error, static_cast<void*>(display), static_cast<void*>(eglGetCurrentDisplay()));
            failed_step = "egl_image";
        } else {
            step_ok("egl_image");
        }
    }

    // --- 5. EGLImage -> GL texture (нужен GL_OES_EGL_image) ---
    if (!failed_step) {
        auto const requestable = extension_list_contains(GL_REQUESTABLE_EXTENSIONS_ANGLE, "GL_OES_EGL_image"sv);
        if (requestable) {
            glRequestExtensionANGLE("GL_OES_EGL_image");
            auto const request_error = smoke_drain_gl_errors();
            warnln("WEBGL-SHARED-SMOKE: glRequestExtensionANGLE(GL_OES_EGL_image) done, gl_error=0x{:x} {}", request_error, smoke_gl_error_name(request_error));
        } else {
            warnln("WEBGL-SHARED-SMOKE: GL_OES_EGL_image not in requestable list; trying glEGLImageTargetTexture2DOES anyway");
        }
        glGenTextures(1, &texture);
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        (void)smoke_drain_gl_errors();
        glEGLImageTargetTexture2DOES(GL_TEXTURE_2D, image);
        auto const texture_error = glGetError();
        if (texture_error != GL_NO_ERROR) {
            warnln("WEBGL-SHARED-SMOKE: step=texture: fail (glEGLImageTargetTexture2DOES gl_error=0x{:x} {})", texture_error, smoke_gl_error_name(texture_error));
            failed_step = "texture";
        } else {
            step_ok("texture");
        }
    }

    // --- 6. FBO на этой текстуре ---
    if (!failed_step) {
        glGenFramebuffers(1, &framebuffer);
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
        auto const fbo_status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
        auto const fbo_error = smoke_drain_gl_errors();
        if (fbo_status != GL_FRAMEBUFFER_COMPLETE || fbo_error != GL_NO_ERROR) {
            warnln("WEBGL-SHARED-SMOKE: step=fbo: fail (status=0x{:x} gl_error=0x{:x} {})", fbo_status, fbo_error, smoke_gl_error_name(fbo_error));
            failed_step = "fbo";
        } else {
            glViewport(0, 0, smoke_size, smoke_size);
            step_ok("fbo");
        }
    }

    // --- 7. Рендер в AHB через GL и чтение обратно ---
    if (!failed_step) {
        glDisable(GL_SCISSOR_TEST);
        glDisable(GL_BLEND);
        glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
        glClearColor(0.0f, 1.0f, 0.0f, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT);
        glFinish();
        auto const clear_error = smoke_drain_gl_errors();
        u8 readback[smoke_size * smoke_size * 4] {};
        glReadPixels(0, 0, smoke_size, smoke_size, GL_RGBA, GL_UNSIGNED_BYTE, readback);
        auto const read_error = glGetError();
        int green_pixels = 0;
        for (int i = 0; i < smoke_size * smoke_size; ++i)
            green_pixels += smoke_rgba_is_green(&readback[i * 4]) ? 1 : 0;
        auto const* center = &readback[(smoke_size / 2 * smoke_size + smoke_size / 2) * 4];
        bool const clear_ok = clear_error == GL_NO_ERROR && read_error == GL_NO_ERROR && green_pixels == smoke_size * smoke_size;
        warnln("WEBGL-SHARED-SMOKE: step=clear_readback: {} (center rgba=({},{},{},{}) expected=(0,255,0,255); green_pixels={}/4096; clear_error=0x{:x} {}; read_error=0x{:x} {})",
            clear_ok ? "ok" : "fail", (int)center[0], (int)center[1], (int)center[2], (int)center[3], green_pixels,
            clear_error, smoke_gl_error_name(clear_error), read_error, smoke_gl_error_name(read_error));
        if (!clear_ok)
            failed_step = "clear_readback";
    }

    // --- 8. Тот же AHB -> Skia (Vulkan). Выполняется и при провале GL-половины: проверяем Skia-импорт/рендер/чтение. ---
    bool skia_import_ok = false;
    bool skia_draw_ok = false;
    bool const gl_green_written = failed_step == nullptr;
    {
        auto* device = AndroidVulkan::shared_device();
        if (!device) {
            warnln("WEBGL-SHARED-SMOKE: step=skia_import: fail (AndroidVulkan::shared_device() is null)");
        } else {
            auto backend = device->create_skia_backend();
            if (!backend) {
                warnln("WEBGL-SHARED-SMOKE: step=skia_import: fail (shared_device->create_skia_backend() returned null)");
            } else {
                warnln("WEBGL-SHARED-SMOKE: skia_backend shared_device={} same_as_webgl_backend={}",
                    backend ? "ok" : "null", backend == skia_backend_context ? "yes" : "no");
                auto skia_surface_or_error = AndroidVulkan::HardwareBufferSurface::create_with_external_buffer(*device, backend, Gfx::IntSize { smoke_size, smoke_size }, ahb);
                if (skia_surface_or_error.is_error()) {
                    warnln("WEBGL-SHARED-SMOKE: step=skia_import: fail (HardwareBufferSurface::create_with_external_buffer: {})", skia_surface_or_error.error());
                } else {
                    auto& wrapper = *skia_surface_or_error.value();

                    // 8a. Если GL успел записать зелёный — видит ли его Skia через snapshot -> readPixels.
                    if (gl_green_written) {
                        auto const snapshot = wrapper.sk_surface().makeImageSnapshot();
                        SkBitmap snapshot_bitmap;
                        auto const bitmap_ok = snapshot_bitmap.tryAllocPixels(SkImageInfo::Make(smoke_size, smoke_size, kRGBA_8888_SkColorType, kPremul_SkAlphaType));
                        auto const snapshot_read_ok = snapshot && bitmap_ok && snapshot->readPixels(backend->sk_context(), snapshot_bitmap.pixmap(), 0, 0);
                        if (!snapshot_read_ok) {
                            warnln("WEBGL-SHARED-SMOKE: step=skia_import: fail (snapshot readPixels: snapshot={} alloc={} read=fail)", snapshot ? "ok" : "null", bitmap_ok ? "ok" : "fail");
                        } else {
                            auto const color = snapshot_bitmap.getColor(smoke_size / 2, smoke_size / 2);
                            bool const green = SkColorGetR(color) <= 5 && SkColorGetG(color) >= 250 && SkColorGetB(color) <= 5 && SkColorGetA(color) >= 250;
                            skia_import_ok = green;
                            warnln("WEBGL-SHARED-SMOKE: step=skia_import: {} (snapshot of GL-written AHB rgba=({},{},{},{}) expected=(0,255,0,255))",
                                skia_import_ok ? "ok" : "fail", (int)SkColorGetR(color), (int)SkColorGetG(color), (int)SkColorGetB(color), (int)SkColorGetA(color));
                        }
                    } else {
                        // GL-половина не дошла до записи: проверяем только, что Skia обернула этот AHB.
                        skia_import_ok = true;
                        warnln("WEBGL-SHARED-SMOKE: step=skia_import: ok (HardwareBufferSurface wrapper created for the same AHB; GL-written pixels unavailable because failed_step={})", failed_step);
                    }

                    // 8b. Skia рисует в тот же AHB -> snapshot readPixels и CPU-lock (BGRA-битмап).
                    auto& canvas = wrapper.canvas();
                    canvas.clear(SkColorSetARGB(255, 255, 0, 0));
                    SkPaint paint;
                    paint.setColor(SkColorSetARGB(255, 0, 0, 255));
                    canvas.drawRect(SkRect::MakeXYWH(4, 4, 24, 24), paint);
                    wrapper.flush_and_wait();

                    auto snapshot = wrapper.sk_surface().makeImageSnapshot();
                    SkBitmap snapshot_bitmap;
                    auto const bitmap_ok = snapshot_bitmap.tryAllocPixels(SkImageInfo::Make(smoke_size, smoke_size, kRGBA_8888_SkColorType, kPremul_SkAlphaType));
                    auto const snapshot_read_ok = snapshot && bitmap_ok && snapshot->readPixels(backend->sk_context(), snapshot_bitmap.pixmap(), 0, 0);
                    bool snapshot_ok = false;
                    if (snapshot_read_ok) {
                        auto const blue = snapshot_bitmap.getColor(16, 16);
                        auto const red = snapshot_bitmap.getColor(48, 48);
                        snapshot_ok = SkColorGetB(blue) >= 250 && SkColorGetR(blue) <= 5 && SkColorGetG(blue) <= 5 && SkColorGetA(blue) >= 250
                            && SkColorGetR(red) >= 250 && SkColorGetG(red) <= 5 && SkColorGetB(red) <= 5 && SkColorGetA(red) >= 250;
                        warnln("WEBGL-SHARED-SMOKE: skia_snapshot_after_draw: {} (at(16,16) rgba=({},{},{},{}) expected blue (0,0,255,255); at(48,48) rgba=({},{},{},{}) expected red (255,0,0,255))",
                            snapshot_ok ? "ok" : "fail",
                            (int)SkColorGetR(blue), (int)SkColorGetG(blue), (int)SkColorGetB(blue), (int)SkColorGetA(blue),
                            (int)SkColorGetR(red), (int)SkColorGetG(red), (int)SkColorGetB(red), (int)SkColorGetA(red));
                    }
                    warnln("WEBGL-SHARED-SMOKE: skia_readpixels_after_draw: {}", snapshot_read_ok ? "ok" : "fail");

                    auto bitmap = MUST(Gfx::Bitmap::create(Gfx::BitmapFormat::BGRA8888, Gfx::AlphaType::Premultiplied, Gfx::IntSize { smoke_size, smoke_size }));
                    if (auto copy_result = wrapper.copy_into_bitmap_bgra(*bitmap); copy_result.is_error()) {
                        warnln("WEBGL-SHARED-SMOKE: step=skia_draw: fail (copy_into_bitmap_bgra: {})", copy_result.error());
                    } else {
                        auto const* blue_pixel = reinterpret_cast<u8 const*>(bitmap->scanline_u8(16)) + 16 * 4;
                        auto const* red_pixel = reinterpret_cast<u8 const*>(bitmap->scanline_u8(48)) + 48 * 4;
                        // BGRA-битмап: [B, G, R, A].
                        bool const blue_ok = blue_pixel[0] >= 250 && blue_pixel[1] <= 5 && blue_pixel[2] <= 5 && blue_pixel[3] >= 250;
                        bool const red_ok = red_pixel[0] <= 5 && red_pixel[1] <= 5 && red_pixel[2] >= 250 && red_pixel[3] >= 250;
                        skia_draw_ok = blue_ok && red_ok;
                        warnln("WEBGL-SHARED-SMOKE: step=skia_draw: {} (lock_bgra at(16,16)=({},{},{},{}) expected blue (255,0,0,255); at(48,48)=({},{},{},{}) expected red (0,0,255,255); skia_snapshot={})",
                            skia_draw_ok ? "ok" : "fail",
                            (int)blue_pixel[0], (int)blue_pixel[1], (int)blue_pixel[2], (int)blue_pixel[3],
                            (int)red_pixel[0], (int)red_pixel[1], (int)red_pixel[2], (int)red_pixel[3],
                            snapshot_ok ? "ok" : "fail");
                    }
                }
            }
        }
    }

    cleanup();
    if (!failed_step && skia_import_ok && skia_draw_ok) {
        warnln("WEBGL-SHARED-SMOKE: verdict=GO (ahb=ok client_buffer=ok egl_image=ok texture=ok fbo=ok clear_readback=ok skia_import=ok skia_draw=ok)");
    } else {
        warnln("WEBGL-SHARED-SMOKE: verdict=NO-GO (failed_step={} skia_import={} skia_draw={})",
            failed_step ? failed_step : "none", skia_import_ok ? "ok" : "fail", skia_draw_ok ? "ok" : "fail");
    }
}
#    endif
#endif

#ifdef USE_DIRECTX
static Microsoft::WRL::ComPtr<ID3D11Device1> get_d3d11_device(EGLDisplay display)
{
    EGLAttrib device = 0;
    if (!eglQueryDisplayAttribEXT(display, EGL_DEVICE_EXT, &device))
        return {};
    EGLAttrib d3d11_device = 0;
    if (!eglQueryDeviceAttribEXT(reinterpret_cast<EGLDeviceEXT>(device), EGL_D3D11_DEVICE_ANGLE, &d3d11_device))
        return {};
    Microsoft::WRL::ComPtr<ID3D11Device1> d3d11_device1;
    if (FAILED(reinterpret_cast<ID3D11Device*>(d3d11_device)->QueryInterface(IID_PPV_ARGS(&d3d11_device1))))
        return {};
    return d3d11_device1;
}

Optional<D3DDrawingBufferSync> D3DDrawingBufferSync::create(EGLDisplay display, ID3D12Device& skia_device)
{
    auto device = get_d3d11_device(display);
    Microsoft::WRL::ComPtr<ID3D11Device5> angle_device;
    if (!device || FAILED(device.As(&angle_device)))
        return {};

    Microsoft::WRL::ComPtr<ID3D11DeviceContext> context;
    angle_device->GetImmediateContext(&context);
    D3DDrawingBufferSync sync;
    if (FAILED(context.As(&sync.angle_context)))
        return {};
    if (!sync.drawing_finished.initialize(*angle_device.Get(), skia_device))
        return {};
    if (!sync.compositing_finished.initialize(*angle_device.Get(), skia_device))
        return {};
    return sync;
}

bool D3DDrawingBufferSync::synchronize(ID3D12CommandQueue& skia_queue)
{
    glFlush();
    ++value;
    if (FAILED(angle_context->Signal(drawing_finished.d3d11.Get(), value)))
        return false;
    angle_context->Flush();

    if (FAILED(skia_queue.Signal(compositing_finished.d3d12.Get(), value)))
        return false;
    if (FAILED(skia_queue.Wait(drawing_finished.d3d12.Get(), value)))
        return false;

    return SUCCEEDED(angle_context->Wait(compositing_finished.d3d11.Get(), value));
}
#endif

void const* OpenGLContext::address_of_function([[maybe_unused]] char const* name)
{
#ifdef ENABLE_WEBGL
    return reinterpret_cast<void const*>(eglGetProcAddress(name));
#else
    return nullptr;
#endif
}

bool OpenGLContext::is_webgl_disabled()
{
    static bool disabled = [] {
        if (getenv("LADYBIRD_DISABLE_WEBGL"))
            return true;
        return FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/webgl-off.flag"sv);
    }();
    return disabled;
}

OwnPtr<OpenGLContext> OpenGLContext::create(RefPtr<Gfx::SkiaBackendContext> skia_backend_context, WebGLVersion webgl_version, [[maybe_unused]] DrawingBufferOptions drawing_buffer_options)
{
#ifdef ENABLE_WEBGL
    if (is_webgl_disabled())
        return {};
#    ifdef AK_OS_ANDROID
    // D2: shared AHB surface — только по opt-in флагу webgl-shared.flag, при наличии Skia GPU-бэкенда и не для
    // preserveDrawingBuffer=true (GL_CHROMIUM_copy_texture на Moto нет, preserve в shared-пути не поддержать).
    // Во всех остальных случаях — прежний CPU-путь (как 2D canvas).
    bool use_cpu_painting_surface = true;
    bool const webgl_shared_requested = webgl_shared_surface_flag_enabled();
    if (webgl_shared_requested && skia_backend_context && !drawing_buffer_options.preserve_drawing_buffer)
        use_cpu_painting_surface = false;
#    else
    bool use_cpu_painting_surface = !skia_backend_context;

#        if !defined(AK_OS_MACOS) && !defined(USE_VULKAN_DMABUF_IMAGES) && !defined(USE_DIRECTX)
    if (!use_cpu_painting_surface)
        return {};
#        endif
#    endif

    Vector<EGLAttrib, 8> display_attributes {
        EGL_PLATFORM_ANGLE_TYPE_ANGLE,
#    if defined(AK_OS_MACOS)
        EGL_PLATFORM_ANGLE_TYPE_METAL_ANGLE,
#    elif defined(AK_OS_ANDROID)
        // 0.2.5: как в Android-порте kleops9 — ANGLE рисует через системный EGL (EGL device type),
        // drawing buffers читаются обратно (системный GLES не делится с Skia Vulkan).
        EGL_PLATFORM_ANGLE_TYPE_OPENGLES_ANGLE,
#    elif defined(USE_VULKAN_DMABUF_IMAGES) || (defined(AK_OS_LINUX) && !defined(AK_OS_ANDROID))
        EGL_PLATFORM_ANGLE_TYPE_OPENGL_ANGLE,
        EGL_PLATFORM_ANGLE_NATIVE_PLATFORM_TYPE_ANGLE,
        EGL_PLATFORM_SURFACELESS_MESA,
#    elif defined(AK_OS_WINDOWS)
        EGL_PLATFORM_ANGLE_TYPE_D3D11_ANGLE,
#    endif
    };
#    ifdef USE_DIRECTX
    // ANGLE can only open the textures that Skia composites if its device is on the same adapter as Skia's.
    if (!use_cpu_painting_surface) {
        auto adapter_luid = skia_backend_context->direct3d_context().adapter_luid();
        display_attributes.append(EGL_PLATFORM_ANGLE_D3D_LUID_HIGH_ANGLE);
        display_attributes.append(static_cast<i32>(adapter_luid >> 32));
        display_attributes.append(EGL_PLATFORM_ANGLE_D3D_LUID_LOW_ANGLE);
        display_attributes.append(static_cast<u32>(adapter_luid));
    }
#    endif
#    if defined(AK_OS_MACOS)
    // By default ANGLE's Metal backend writes an empty inline assembly statement into every loop body, so that the
    // Metal compiler does not delete loops that never end. In a shader compiled without fast math, which is any
    // shader that calls isnan() or isinf(), that statement can make the loops several times slower. With this
    // feature ANGLE marks only the loops it cannot prove to end. ANGLE keeps the pointer, hence the static array.
    static char const* angle_features_to_enable[] = { "ensureLoopForwardProgress", nullptr };
    display_attributes.append(EGL_FEATURE_OVERRIDES_ENABLED_ANGLE);
    display_attributes.append(reinterpret_cast<EGLAttrib>(angle_features_to_enable));
#    endif
    display_attributes.append(EGL_NONE);

    auto display = eglGetPlatformDisplay(EGL_PLATFORM_ANGLE_ANGLE, reinterpret_cast<void*>(EGL_DEFAULT_DISPLAY), display_attributes.data());
    if (display == EGL_NO_DISPLAY) {
        warnln("Failed to get EGL display (eglGetError=0x{:04x}, type=0x{:x}, device=0x{:x})", eglGetError(), static_cast<unsigned>(EGL_PLATFORM_ANGLE_TYPE_OPENGLES_ANGLE), static_cast<unsigned>(EGL_PLATFORM_ANGLE_DEVICE_TYPE_ANGLE));
        return {};
    }

    EGLint major, minor;
    if (!eglInitialize(display, &major, &minor)) {
        dbgln("Failed to initialize EGL");
        return {};
    }

    auto* config = get_egl_config(display);
    if (config == EGL_NO_CONFIG_KHR) {
        dbgln("Failed to find EGLConfig");
        return {};
    }

    EGLint texture_target;
#    if defined(AK_OS_MACOS)
    if (use_cpu_painting_surface) {
        texture_target = EGL_TEXTURE_2D;
    } else {
        eglGetConfigAttrib(display, config, EGL_BIND_TO_TEXTURE_TARGET_ANGLE, &texture_target);
        VERIFY(texture_target == EGL_TEXTURE_RECTANGLE_ANGLE || texture_target == EGL_TEXTURE_2D);
    }
#    else
    texture_target = EGL_TEXTURE_2D;
#    endif

    EGLint context_attributes[] = {
        EGL_CONTEXT_CLIENT_VERSION,
        webgl_version == WebGLVersion::WebGL1 ? 2 : 3,
        EGL_CONTEXT_WEBGL_COMPATIBILITY_ANGLE,
        EGL_TRUE,
        EGL_ROBUST_RESOURCE_INITIALIZATION_ANGLE,
        EGL_TRUE,
        EGL_CONTEXT_OPENGL_BACKWARDS_COMPATIBLE_ANGLE,
        EGL_FALSE,
        // WebGL has no client arrays. With them, ANGLE's GL backend shares a default vertex array between contexts.
        EGL_CONTEXT_CLIENT_ARRAYS_ENABLED_ANGLE,
        EGL_FALSE,
#    ifdef USE_VULKAN_DMABUF_IMAGES
        // we need GL_OES_EGL_image
        EGL_EXTENSIONS_ENABLED_ANGLE,
        EGL_TRUE,
#    endif
        EGL_NONE,
        EGL_NONE,
    };
    auto context = eglCreateContext(display, config, EGL_NO_CONTEXT, context_attributes);
    if (context == EGL_NO_CONTEXT) {
        dbgln("Failed to create EGL context");
        return {};
    }
#    if defined(AK_OS_ANDROID)
    // The system driver can hand ANGLE a context and still refuse to make it current, and nothing can be
    // drawn with it then (the emulator does that without OpenGL ES 3.2). The page then gets no WebGL.
    if (!eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, context)) {
        dbgln("Failed to make the EGL context current: {:#x}", eglGetError());
        eglDestroyContext(display, context);
        return {};
    }

    // D2: перед выбором shared-пути проверяем, что ANGLE-дисплей умеет native-buffer EGLImage и что
    // GL_OES_EGL_image можно запросить; при любой неудаче — CPU-fallback с логом.
    if (!use_cpu_painting_surface) {
        auto const* egl_extensions = eglQueryString(display, EGL_EXTENSIONS);
        bool const has_egl_native_buffer = egl_extensions && StringView { egl_extensions, strlen(egl_extensions) }.split_view(' ').contains_slow("EGL_ANDROID_image_native_buffer"sv);
        bool const has_gl_egl_image = extension_list_contains(GL_REQUESTABLE_EXTENSIONS_ANGLE, "GL_OES_EGL_image"sv);
        bool const has_shared_device = AndroidVulkan::shared_device() != nullptr;
        if (has_egl_native_buffer && has_gl_egl_image && has_shared_device) {
            (void)smoke_drain_gl_errors();
            glRequestExtensionANGLE("GL_OES_EGL_image");
            auto const request_error = glGetError();
            if (request_error == GL_NO_ERROR) {
                warnln("WEBGL-SHARED: GL_OES_EGL_image requested (gl_error=0x0)");
            } else {
                warnln("WEBGL-SHARED: glRequestExtensionANGLE(GL_OES_EGL_image) failed gl_error=0x{:x} -> CPU fallback", request_error);
                use_cpu_painting_surface = true;
            }
        } else {
            warnln("WEBGL-SHARED: shared path unavailable (EGL_ANDROID_image_native_buffer={} GL_OES_EGL_image_requestable={} shared_vulkan_device={}) -> CPU fallback",
                has_egl_native_buffer ? "yes" : "no", has_gl_egl_image ? "yes" : "no", has_shared_device ? "yes" : "no");
            use_cpu_painting_surface = true;
        }
    }
    if (webgl_shared_requested && drawing_buffer_options.preserve_drawing_buffer)
        warnln("WEBGL-SHARED: preserveDrawingBuffer=true -> CPU path (GL_CHROMIUM_copy_texture unavailable)");
    bool const use_gpu_fence = !use_cpu_painting_surface && webgl_fence_flag_enabled();
    bool const semaphore_supported = use_gpu_fence && AndroidVulkan::native_fence_semaphore_supported();
    bool const use_gpu_wait = semaphore_supported && !webgl_fence_cpu_wait_flag_enabled();
    if (webgl_shared_requested || webgl_perf_stats_enabled()) {
        warnln("WEBGL-SHARED: mode={} (flag={} skia_backend={} preserve={})",
            use_cpu_painting_surface ? "cpu" : "shared-ahb",
            webgl_shared_requested ? "on" : "off",
            skia_backend_context ? "yes" : "no",
            drawing_buffer_options.preserve_drawing_buffer ? "yes" : "no");
        if (!use_cpu_painting_surface)
            warnln("WEBGL-FENCE: {} (webgl-fence.flag={} webgl-fence-cpu.flag={} vk_semaphore_supported={})",
                use_gpu_fence ? (use_gpu_wait ? "on mode=gpu-wait: glFlush + EGL_SYNC_NATIVE_FENCE -> VkSemaphore, GPU wait in Skia before compositor frame flush"
                                               : "on mode=cpu-wait: glFlush + EGL_SYNC_NATIVE_FENCE, eglClientWaitSyncKHR before compositor frame flush")
                              : "off: glFinish on present (MVP)",
                webgl_fence_flag_enabled() ? "on" : "off", webgl_fence_cpu_wait_flag_enabled() ? "on" : "off", semaphore_supported ? "yes" : "no");
    }
#    endif

#    ifdef USE_VULKAN_DMABUF_IMAGES
    PFNEGLQUERYDMABUFFORMATSEXTPROC pfn_egl_query_dma_buf_formats_ext = nullptr;
    PFNEGLQUERYDMABUFMODIFIERSEXTPROC pfn_egl_query_dma_buf_modifiers_ext = nullptr;

    if (!use_cpu_painting_surface) {
        pfn_egl_query_dma_buf_formats_ext = reinterpret_cast<PFNEGLQUERYDMABUFFORMATSEXTPROC>(eglGetProcAddress("eglQueryDmaBufFormatsEXT"));
        if (!pfn_egl_query_dma_buf_formats_ext) {
            dbgln("eglQueryDmaBufFormatsEXT unavailable");
            return {};
        }

        pfn_egl_query_dma_buf_modifiers_ext = reinterpret_cast<PFNEGLQUERYDMABUFMODIFIERSEXTPROC>(eglGetProcAddress("eglQueryDmaBufModifiersEXT"));
        if (!pfn_egl_query_dma_buf_modifiers_ext) {
            dbgln("eglQueryDmaBufModifiersEXT unavailable");
            return {};
        }
    }
#    endif

#    ifdef USE_DIRECTX
    if (!use_cpu_painting_surface) {
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, context);
        // Drawing buffers are imported as EGL images, which a WebGL context leaves disabled.
        if (extension_list_contains(GL_REQUESTABLE_EXTENSIONS_ANGLE, "GL_OES_EGL_image"sv)) {
            glRequestExtensionANGLE("GL_OES_EGL_image");
        } else {
            dbgln("Compositor: ANGLE cannot import EGL images; falling back to a CPU painting surface");
            use_cpu_painting_surface = true;
        }
    }
#    endif

#    ifdef AK_OS_ANDROID
    run_android_webgl_shared_surface_smoke(display, skia_backend_context);
#    endif

    return make<OpenGLContext>(skia_backend_context, Impl {
                                                         .display = display,
                                                         .config = config,
                                                         .context = context,
                                                         .texture_target = texture_target,
                                                         .uses_cpu_painting_surface = use_cpu_painting_surface,
#    ifdef AK_OS_ANDROID
                                                         .gpu_fence_enabled = use_gpu_fence,
                                                         .gpu_fence_gpu_wait = use_gpu_wait,
#    endif
#    ifdef USE_VULKAN_DMABUF_IMAGES
                                                         .ext_procs = {
                                                             .query_dma_buf_formats = pfn_egl_query_dma_buf_formats_ext,
                                                             .query_dma_buf_modifiers = pfn_egl_query_dma_buf_modifiers_ext,
                                                         },
#    endif
                                                     },
        webgl_version, drawing_buffer_options);
#else
    (void)skia_backend_context;
    (void)webgl_version;
    return {};
#endif
}

#ifdef ENABLE_WEBGL
u32 OpenGLContext::color_buffer_texture_target() const
{
    // A CPU painting surface's texture is always a 2D one, even after a fallback from a rectangle-texture config.
    if (m_impl->uses_cpu_painting_surface)
        return GL_TEXTURE_2D;
    return m_impl->texture_target == EGL_TEXTURE_RECTANGLE_ANGLE ? GL_TEXTURE_RECTANGLE_ANGLE : GL_TEXTURE_2D;
}

// Color buffers are also allocated when the canvas is resized and while presenting, between the page's commands, so
// setting one up must leave the page's texture binding alone.
template<typename Callback>
static void with_texture_bound(GLenum target, GLuint texture, Callback callback)
{
    GLint original_texture = 0;
    glGetIntegerv(target == GL_TEXTURE_RECTANGLE_ANGLE ? GL_TEXTURE_BINDING_RECTANGLE_ANGLE : GL_TEXTURE_BINDING_2D, &original_texture);
    glBindTexture(target, texture);
    callback();
    glBindTexture(target, original_texture);
}
#endif

#ifdef AK_OS_MACOS
void OpenGLContext::allocate_iosurface_color_buffer(ColorBuffer& color_buffer, Gfx::IntSize size, Gfx::PaintingSurface::Origin origin)
{
    color_buffer.shared_image_buffer = make<Gfx::SharedImageBuffer>(Gfx::SharedImageBuffer::create(size));
    color_buffer.painting_surface = MUST(Gfx::PaintingSurface::create_from_shared_image_buffer(*color_buffer.shared_image_buffer, *m_skia_backend_context, origin));
    // NB: The window server shows the pixels of a surface as premultiplied ones.
    if (m_drawing_buffer_options.premultiplied_alpha)
        color_buffer.presentable_surface = PresentableSurface::create_over_iosurface(*color_buffer.painting_surface, origin, *color_buffer.shared_image_buffer);

    EGLint const surface_attributes[] = {
        EGL_WIDTH,
        size.width(),
        EGL_HEIGHT,
        size.height(),
        EGL_IOSURFACE_PLANE_ANGLE,
        0,
        EGL_TEXTURE_TARGET,
        m_impl->texture_target,
        EGL_TEXTURE_INTERNAL_FORMAT_ANGLE,
        GL_BGRA_EXT,
        EGL_TEXTURE_FORMAT,
        EGL_TEXTURE_RGBA,
        EGL_TEXTURE_TYPE_ANGLE,
        GL_UNSIGNED_BYTE,
        EGL_NONE,
        EGL_NONE,
    };
    color_buffer.surface = eglCreatePbufferFromClientBuffer(m_impl->display, EGL_IOSURFACE_ANGLE, color_buffer.shared_image_buffer->iosurface_handle().core_foundation_pointer(), m_impl->config, surface_attributes);

    eglMakeCurrent(m_impl->display, EGL_NO_SURFACE, EGL_NO_SURFACE, m_impl->context);

    glGenTextures(1, &color_buffer.texture);
    with_texture_bound(color_buffer_texture_target(), color_buffer.texture, [&] {
        auto result = eglBindTexImage(m_impl->display, color_buffer.surface, EGL_BACK_BUFFER);
        VERIFY(result == EGL_TRUE);
    });
}
#endif

#if defined(USE_VULKAN_DMABUF_IMAGES) || defined(USE_DIRECTX) || defined(AK_OS_ANDROID)
void OpenGLContext::create_texture_from_egl_image(ColorBuffer& color_buffer)
{
    eglMakeCurrent(m_impl->display, EGL_NO_SURFACE, EGL_NO_SURFACE, m_impl->context);

    glGenTextures(1, &color_buffer.texture);
    with_texture_bound(GL_TEXTURE_2D, color_buffer.texture, [&] {
        glEGLImageTargetTexture2DOES(GL_TEXTURE_2D, color_buffer.egl_image);
    });
}
#endif

#ifdef USE_DIRECTX
bool OpenGLContext::allocate_d3d_color_buffer(ColorBuffer& color_buffer, Gfx::IntSize size, Gfx::PaintingSurface::Origin origin)
{
    auto d3d11_device = get_d3d11_device(m_impl->display);
    if (!d3d11_device) {
        dbgln("Compositor: ANGLE's Direct3D 11 device is unavailable");
        return false;
    }

    auto texture = Gfx::D3DSharedTexture::create(m_skia_backend_context->direct3d_context(), size);
    if (texture.is_error()) {
        dbgln("Compositor: Failed to allocate a shared Direct3D texture for WebGL: {}", texture.error());
        return false;
    }

    // Skia composites the texture from its Direct3D 12 device, and ANGLE draws into it from its own Direct3D 11
    // device, which opens it through its shared handle. The EGL image keeps a reference to what ANGLE opened.
    Microsoft::WRL::ComPtr<ID3D11Texture2D> d3d11_texture;
    auto result = d3d11_device->OpenSharedResource1(texture.value()->shared_handle(), IID_PPV_ARGS(&d3d11_texture));
    if (FAILED(result)) {
        dbgln("Compositor: ANGLE failed to open a shared Direct3D texture: {}", Error::from_windows_error(result));
        return false;
    }

    color_buffer.egl_image = eglCreateImage(m_impl->display, EGL_NO_CONTEXT, EGL_D3D11_TEXTURE_ANGLE, static_cast<EGLClientBuffer>(d3d11_texture.Get()), nullptr);
    if (color_buffer.egl_image == EGL_NO_IMAGE) {
        dbgln("Compositor: eglCreateImage for a shared Direct3D texture failed: {:#x}", eglGetError());
        return false;
    }

    auto painting_surface = Gfx::PaintingSurface::create_from_d3d_texture(*m_skia_backend_context, texture.release_value(), origin);
    if (painting_surface.is_error()) {
        dbgln("Compositor: {}", painting_surface.error());
        free_color_buffer(color_buffer);
        return false;
    }
    color_buffer.painting_surface = painting_surface.release_value();
    color_buffer.presentable_surface = PresentableSurface::create_copied_into_swap_chain(*color_buffer.painting_surface, origin);

    create_texture_from_egl_image(color_buffer);
    return true;
}
#endif

#ifdef USE_VULKAN_DMABUF_IMAGES
bool OpenGLContext::allocate_vkimage_color_buffer(ColorBuffer& color_buffer, Gfx::IntSize size, Gfx::PaintingSurface::Origin origin)
{
    VERIFY(m_skia_backend_context);

    VkFormat vulkan_format = VK_FORMAT_B8G8R8A8_UNORM;
    uint32_t drm_format = Gfx::vk_format_to_drm_format(vulkan_format);

    // Ensure that our format is supported by the implementation.
    // FIXME: try other formats if not?
    EGLint num_formats = 0;
    m_impl->ext_procs.query_dma_buf_formats(m_impl->display, 0, nullptr, &num_formats);
    Vector<EGLint> egl_formats;
    egl_formats.resize(num_formats);
    m_impl->ext_procs.query_dma_buf_formats(m_impl->display, num_formats, egl_formats.data(), &num_formats);
    if (egl_formats.find(drm_format) == egl_formats.end()) {
        dbgln("Compositor: DMABUF format {:#x} is not supported by this driver; falling back to a CPU painting surface", drm_format);
        return false;
    }

    EGLint num_modifiers = 0;
    m_impl->ext_procs.query_dma_buf_modifiers(m_impl->display, drm_format, 0, nullptr, nullptr, &num_modifiers);
    Vector<uint64_t> egl_modifiers;
    egl_modifiers.resize(num_modifiers);
    Vector<EGLBoolean> external_only;
    external_only.resize(num_modifiers);
    m_impl->ext_procs.query_dma_buf_modifiers(m_impl->display, drm_format, num_modifiers, egl_modifiers.data(), external_only.data(), &num_modifiers);
    Vector<uint64_t> renderable_modifiers;
    for (int i = 0; i < num_modifiers; ++i) {
        if (!external_only[i]) {
            renderable_modifiers.append(egl_modifiers[i]);
        }
    }

    auto vulkan_image_or_error = Gfx::create_shared_vulkan_image(m_skia_backend_context->vulkan_context(), size.width(), size.height(), vulkan_format, renderable_modifiers);
    if (vulkan_image_or_error.is_error()) {
        dbgln("Compositor: create_shared_vulkan_image failed ({}); falling back to a CPU painting surface", vulkan_image_or_error.error());
        return false;
    }
    auto vulkan_image = vulkan_image_or_error.release_value();
    color_buffer.painting_surface = Gfx::PaintingSurface::create_from_vkimage(*m_skia_backend_context, vulkan_image, origin);

    EGLAttrib attribs[] = {
        EGL_WIDTH,
        size.width(),
        EGL_HEIGHT,
        size.height(),
        EGL_LINUX_DRM_FOURCC_EXT,
        drm_format,
        EGL_DMA_BUF_PLANE0_FD_EXT,
        vulkan_image->get_dma_buf_fd(), // EGL takes ownership of the fd
        EGL_DMA_BUF_PLANE0_OFFSET_EXT,
        0,
        EGL_DMA_BUF_PLANE0_PITCH_EXT,
        static_cast<uint32_t>(vulkan_image->info.row_pitch),
        EGL_DMA_BUF_PLANE0_MODIFIER_LO_EXT,
        static_cast<uint32_t>(vulkan_image->info.modifier & 0xffffffff),
        EGL_DMA_BUF_PLANE0_MODIFIER_HI_EXT,
        static_cast<uint32_t>(vulkan_image->info.modifier >> 32),
        EGL_NONE,
    };
    color_buffer.egl_image = eglCreateImage(m_impl->display, EGL_NO_CONTEXT, EGL_LINUX_DMA_BUF_EXT, nullptr, attribs);
    if (color_buffer.egl_image == EGL_NO_IMAGE) {
        dbgln("Compositor: eglCreateImage for the DMABUF failed; falling back to a CPU painting surface");
        free_color_buffer(color_buffer);
        return false;
    }

    create_texture_from_egl_image(color_buffer);
    return true;
}
#endif

#ifdef AK_OS_ANDROID
bool OpenGLContext::allocate_android_hardware_buffer_color_buffer(ColorBuffer& color_buffer, Gfx::IntSize size, Gfx::PaintingSurface::Origin origin)
{
    // D2: один AHB на color buffer. Skia оборачивает его как VkImage (BottomLeft origin), ANGLE рисует в него же
    // через EGLImage/GL texture; flush_drawing_buffer по-прежнему делает glFinish, затем Skia снимает snapshot.
    auto painting = Gfx::PaintingSurface::create_android_hardware_buffer_for_canvas(size, m_skia_backend_context, origin);
    if (painting.is_error()) {
        warnln("WEBGL-SHARED: AHB painting surface failed ({}), fallback CPU", painting.error());
        return false;
    }
    auto* ahb = painting.value()->android_hardware_buffer_surface();
    if (!ahb) {
        warnln("WEBGL-SHARED: AHB painting surface has no hardware buffer, fallback CPU");
        return false;
    }

    auto get_native_client_buffer = reinterpret_cast<PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC>(eglGetProcAddress("eglGetNativeClientBufferANDROID"));
    if (!get_native_client_buffer)
        get_native_client_buffer = &eglGetNativeClientBufferANDROID;
    auto client_buffer = get_native_client_buffer ? get_native_client_buffer(ahb->hardware_buffer()) : nullptr;
    if (!client_buffer) {
        warnln("WEBGL-SHARED: eglGetNativeClientBufferANDROID returned null (egl_error=0x{:x}), fallback CPU", eglGetError());
        return false;
    }

    (void)eglGetError();
    color_buffer.egl_image = eglCreateImage(m_impl->display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, client_buffer, nullptr);
    if (color_buffer.egl_image == EGL_NO_IMAGE) {
        warnln("WEBGL-SHARED: eglCreateImage(EGL_NATIVE_BUFFER_ANDROID) failed (egl_error=0x{:x}), fallback CPU", eglGetError());
        return false;
    }

    // painting_surface должен быть жив до create_texture_from_egl_image: он владеет AHB и VkImage.
    color_buffer.painting_surface = painting.release_value();

    (void)smoke_drain_gl_errors();
    create_texture_from_egl_image(color_buffer);
    auto const texture_error = glGetError();
    if (texture_error != GL_NO_ERROR || color_buffer.texture == 0) {
        warnln("WEBGL-SHARED: glEGLImageTargetTexture2DOES failed (gl_error=0x{:x}), fallback CPU", texture_error);
        return false;
    }
    warnln("WEBGL-SHARED: AHB color buffer allocated {}x{} (origin={}, present_on_flush=false)", size.width(), size.height(), origin == Gfx::PaintingSurface::Origin::BottomLeft ? "BottomLeft" : "TopLeft");
    return true;
}
#endif

#ifdef ENABLE_WEBGL
void OpenGLContext::allocate_cpu_painting_surface(ColorBuffer& color_buffer)
{
#ifdef AK_OS_ANDROID
    if (webgl_ahb_painting_enabled()) {
        auto ahb_surface = Gfx::PaintingSurface::create_with_android_hardware_buffer(m_size, m_skia_backend_context);
        if (ahb_surface.is_error()) {
            warnln("WEBGL-AHB-PAINTING: AHB store failed ({}), fallback CPU", ahb_surface.error());
        } else {
            color_buffer.painting_surface = ahb_surface.release_value();
            warnln("WEBGL-AHB-PAINTING: enabled {}x{}", m_size.width(), m_size.height());
        }
    }
#endif
    if (!color_buffer.painting_surface) {
        color_buffer.painting_surface = Gfx::PaintingSurface::create_with_size(
            m_size,
            Gfx::BitmapFormat::BGRA8888,
            Gfx::AlphaType::Premultiplied);
    }

    eglMakeCurrent(m_impl->display, EGL_NO_SURFACE, EGL_NO_SURFACE, m_impl->context);

    glGenTextures(1, &color_buffer.texture);
    with_texture_bound(GL_TEXTURE_2D, color_buffer.texture, [&] {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

        auto has_pixel_buffer_objects = supports_pixel_buffer_objects();
        GLint original_pixel_unpack_buffer = 0;
        if (has_pixel_buffer_objects) {
            glGetIntegerv(GL_PIXEL_UNPACK_BUFFER_BINDING, &original_pixel_unpack_buffer);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
        }
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, m_size.width(), m_size.height(), 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
        if (has_pixel_buffer_objects)
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, original_pixel_unpack_buffer);
    });
}

void OpenGLContext::copy_default_framebuffer_to_cpu_painting_surface()
{
    VERIFY(m_impl->uses_cpu_painting_surface);
    auto& painting_surface = m_impl->color_buffers[m_impl->drawing_color_buffer_index].painting_surface;
    VERIFY(painting_surface);

    // NB: Skia multiplies the colors of unpremultiplied pixels by their alpha as it writes them into the surface.
    auto alpha_type = m_drawing_buffer_options.premultiplied_alpha ? Gfx::AlphaType::Premultiplied : Gfx::AlphaType::Unpremultiplied;
    if (!m_impl->readback_bitmap || m_impl->readback_bitmap_size != m_size) {
        m_impl->readback_bitmap = MUST(Gfx::Bitmap::create(Gfx::BitmapFormat::RGBA8888, alpha_type, m_size));
        m_impl->readback_bitmap_size = m_size;
    }
    auto& bitmap = *m_impl->readback_bitmap;

    GLenum framebuffer_target = GL_FRAMEBUFFER;
    GLenum framebuffer_binding = GL_FRAMEBUFFER_BINDING;
    if (m_webgl_version == WebGLVersion::WebGL2) {
        framebuffer_target = GL_READ_FRAMEBUFFER;
        framebuffer_binding = GL_READ_FRAMEBUFFER_BINDING;
    }

    GLint original_framebuffer;
    glGetIntegerv(framebuffer_binding, &original_framebuffer);

    GLint original_read_buffer = GL_COLOR_ATTACHMENT0;
    if (m_webgl_version == WebGLVersion::WebGL2)
        glGetIntegerv(GL_READ_BUFFER, &original_read_buffer);

    glBindFramebuffer(framebuffer_target, color_framebuffer());
    if (m_webgl_version == WebGLVersion::WebGL2)
        glReadBuffer(GL_COLOR_ATTACHMENT0);

    GLint original_pack_alignment;
    glGetIntegerv(GL_PACK_ALIGNMENT, &original_pack_alignment);
    glPixelStorei(GL_PACK_ALIGNMENT, 4);

    auto has_pixel_buffer_objects = supports_pixel_buffer_objects();
    GLint original_pixel_pack_buffer = 0;
    if (has_pixel_buffer_objects) {
        glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING, &original_pixel_pack_buffer);
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    }

    auto has_pack_subimage_parameters = supports_pack_subimage_parameters();
    GLint original_pack_row_length = 0;
    GLint original_pack_skip_pixels = 0;
    GLint original_pack_skip_rows = 0;
    if (has_pack_subimage_parameters) {
        glGetIntegerv(GL_PACK_ROW_LENGTH, &original_pack_row_length);
        glGetIntegerv(GL_PACK_SKIP_PIXELS, &original_pack_skip_pixels);
        glGetIntegerv(GL_PACK_SKIP_ROWS, &original_pack_skip_rows);
        glPixelStorei(GL_PACK_ROW_LENGTH, 0);
        glPixelStorei(GL_PACK_SKIP_PIXELS, 0);
        glPixelStorei(GL_PACK_SKIP_ROWS, 0);
    }

    // ANGLE's Direct3D 11 backend waits for the GPU on every glReadPixels(), so the frame is read with one call. The
    // page's pack state decides where in the bitmap that call writes, so ANGLE is told the size of the bitmap and
    // refuses to write past it.
    VERIFY(bitmap.pitch() == static_cast<size_t>(m_size.width()) * sizeof(Gfx::RawPixel));
    auto webgl_readback_started = MonotonicTime::now();
    glReadPixelsRobustANGLE(0, 0, m_size.width(), m_size.height(), GL_RGBA, GL_UNSIGNED_BYTE, static_cast<GLsizei>(bitmap.size_in_bytes()), nullptr, nullptr, nullptr, bitmap.scanline_u8(0));
    if (webgl_perf_stats_enabled()) {
        static Vector<long long> s_readback_costs;
        s_readback_costs.append((MonotonicTime::now() - webgl_readback_started).to_microseconds());
        log_webgl_timing("readback", s_readback_costs);
    }

    // GL's rows go from the bottom of the image up, so flip them into the bitmap's top-down order.
    // D1 optim: row-wise memcpy with a scratch row instead of a per-pixel swap loop.
    auto webgl_flip_started = MonotonicTime::now();
    {
        auto row_bytes = static_cast<size_t>(m_size.width()) * sizeof(Gfx::RawPixel);
        Vector<Gfx::RawPixel> scratch_row;
        scratch_row.resize(m_size.width());
        for (int top = 0, bottom = m_size.height() - 1; top < bottom; ++top, --bottom) {
            auto* top_row = bitmap.scanline(top);
            auto* bottom_row = bitmap.scanline(bottom);
            memcpy(scratch_row.data(), top_row, row_bytes);
            memcpy(top_row, bottom_row, row_bytes);
            memcpy(bottom_row, scratch_row.data(), row_bytes);
        }
    }
    if (webgl_perf_stats_enabled()) {
        static Vector<long long> s_flip_costs;
        s_flip_costs.append((MonotonicTime::now() - webgl_flip_started).to_microseconds());
        log_webgl_timing("flip", s_flip_costs);
    }

    if (has_pack_subimage_parameters) {
        glPixelStorei(GL_PACK_ROW_LENGTH, original_pack_row_length);
        glPixelStorei(GL_PACK_SKIP_PIXELS, original_pack_skip_pixels);
        glPixelStorei(GL_PACK_SKIP_ROWS, original_pack_skip_rows);
    }
    if (has_pixel_buffer_objects)
        glBindBuffer(GL_PIXEL_PACK_BUFFER, original_pixel_pack_buffer);
    glPixelStorei(GL_PACK_ALIGNMENT, original_pack_alignment);

    glBindFramebuffer(framebuffer_target, original_framebuffer);
    if (m_webgl_version == WebGLVersion::WebGL2)
        glReadBuffer(original_read_buffer);

    auto webgl_write_started = MonotonicTime::now();
    painting_surface->write_from_bitmap(bitmap);
    if (webgl_perf_stats_enabled()) {
        static Vector<long long> s_write_costs;
        s_write_costs.append((MonotonicTime::now() - webgl_write_started).to_microseconds());
        log_webgl_timing("write", s_write_costs);
    }
}
#endif

void OpenGLContext::allocate_painting_surface_if_needed()
{
#ifdef ENABLE_WEBGL
    if (!m_drawing_buffer_needs_allocation)
        return;
    m_drawing_buffer_needs_allocation = false;

    // The page's framebuffer and renderbuffer bindings outlive the drawing buffer, and those of the old default ones
    // move to the new ones.
    eglMakeCurrent(m_impl->display, EGL_NO_SURFACE, EGL_NO_SURFACE, m_impl->context);
    auto webgl2 = m_webgl_version == WebGLVersion::WebGL2;
    GLint draw_framebuffer = 0;
    GLint read_framebuffer = 0;
    GLint renderbuffer = 0;
    glGetIntegerv(webgl2 ? GL_DRAW_FRAMEBUFFER_BINDING : GL_FRAMEBUFFER_BINDING, &draw_framebuffer);
    if (webgl2)
        glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &read_framebuffer);
    glGetIntegerv(GL_RENDERBUFFER_BINDING, &renderbuffer);
    auto old_framebuffer = m_impl->framebuffer;
    auto old_renderbuffer = m_impl->depth_buffer;

    free_surface_resources();

    VERIFY(!m_size.is_empty());

    auto try_multisampling = m_drawing_buffer_options.antialias;
    while (true) {
        auto& color_buffer = m_impl->color_buffers[m_impl->drawing_color_buffer_index];
        // A driver can offer to share a drawing buffer with Skia and still fail to allocate one (an unsupported format
        // or modifier, or a failed import), so the context falls back to a CPU painting surface.
        if (!m_impl->uses_cpu_painting_surface && !allocate_color_buffer(color_buffer)) {
            m_impl->uses_cpu_painting_surface = true;
            free_surface_resources();
        }
        if (m_impl->uses_cpu_painting_surface)
            allocate_cpu_painting_surface(color_buffer);
        VERIFY(color_buffer.is_allocated());
        VERIFY(eglGetCurrentContext() == m_impl->context);

        glViewport(0, 0, m_size.width(), m_size.height());

        auto samples = try_multisampling ? drawing_buffer_sample_count() : 0;
        glGenFramebuffers(1, &m_impl->framebuffer);
        glBindFramebuffer(GL_FRAMEBUFFER, m_impl->framebuffer);
        if (samples > 0) {
            glGenRenderbuffers(1, &m_impl->multisample_color_buffer);
            glBindRenderbuffer(GL_RENDERBUFFER, m_impl->multisample_color_buffer);
            renderbuffer_storage(GL_RGBA8, samples);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, m_impl->multisample_color_buffer);
        } else {
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, color_buffer_texture_target(), color_buffer.texture, 0);
        }

        if (m_drawing_buffer_options.depth || m_drawing_buffer_options.stencil) {
            glGenRenderbuffers(1, &m_impl->depth_buffer);
            glBindRenderbuffer(GL_RENDERBUFFER, m_impl->depth_buffer);

            if (m_drawing_buffer_options.depth && m_drawing_buffer_options.stencil) {
                renderbuffer_storage(GL_DEPTH24_STENCIL8, samples);
                glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, m_impl->depth_buffer);
            } else if (m_drawing_buffer_options.depth) {
                renderbuffer_storage(GL_DEPTH_COMPONENT24, samples);
                glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, m_impl->depth_buffer);
            } else {
                VERIFY(m_drawing_buffer_options.stencil);
                renderbuffer_storage(GL_STENCIL_INDEX8, samples);
                glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_STENCIL_ATTACHMENT, GL_RENDERBUFFER, m_impl->depth_buffer);
            }
        }

        auto is_complete = glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE;
        if (samples > 0) {
            glGenFramebuffers(1, &m_impl->resolve_framebuffer);
            glBindFramebuffer(GL_FRAMEBUFFER, m_impl->resolve_framebuffer);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, color_buffer_texture_target(), color_buffer.texture, 0);
            is_complete = is_complete && glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE;
            glBindFramebuffer(GL_FRAMEBUFFER, m_impl->framebuffer);
        }
        if (is_complete)
            break;

        free_surface_resources();
        if (samples > 0) {
            try_multisampling = false;
            continue;
        }
        // A driver can also allocate a shared drawing buffer that it can't render to, which leaves the framebuffer
        // incomplete, so the context falls back to a CPU painting surface then as well.
        VERIFY(!m_impl->uses_cpu_painting_surface);
        m_impl->uses_cpu_painting_surface = true;
    }

    auto framebuffer_after_allocation = [&](GLint framebuffer) {
        return static_cast<GLuint>(framebuffer) == old_framebuffer ? m_impl->framebuffer : static_cast<GLuint>(framebuffer);
    };
    if (webgl2) {
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, framebuffer_after_allocation(draw_framebuffer));
        glBindFramebuffer(GL_READ_FRAMEBUFFER, framebuffer_after_allocation(read_framebuffer));
    } else {
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer_after_allocation(draw_framebuffer));
    }
    glBindRenderbuffer(GL_RENDERBUFFER, static_cast<GLuint>(renderbuffer) == old_renderbuffer ? m_impl->depth_buffer : static_cast<GLuint>(renderbuffer));
#endif
}

void OpenGLContext::set_size(Gfx::IntSize const& size)
{
    if (m_size != size)
        m_drawing_buffer_needs_allocation = true;
    m_size = size;
}

void OpenGLContext::make_current()
{
#ifdef ENABLE_WEBGL
    allocate_painting_surface_if_needed();
    eglMakeCurrent(m_impl->display, EGL_NO_SURFACE, EGL_NO_SURFACE, m_impl->context);
#endif
}

void OpenGLContext::flush_drawing_buffer()
{
#ifdef ENABLE_WEBGL
    auto webgl_flush_started = MonotonicTime::now();
    make_current();
    auto webgl_resolve_started = MonotonicTime::now();
    resolve_drawing_buffer();
    if (webgl_perf_stats_enabled()) {
        static Vector<long long> s_resolve_costs;
        s_resolve_costs.append((MonotonicTime::now() - webgl_resolve_started).to_microseconds());
        log_webgl_timing("resolve", s_resolve_costs);
    }

    // "Before the drawing buffer is presented for compositing the implementation shall ensure that all rendering operations have been flushed to the drawing buffer."
    // With Metal, glFlush flushes the command buffer, but without waiting for it to be scheduled or completed.
    // eglWaitUntilWorkScheduledANGLE flushes the command buffer, and waits until it has been scheduled, hence the name.
    // eglWaitUntilWorkScheduledANGLE only has an effect on CGL and Metal backends, so we only use it on macOS.
#    if defined(AK_OS_MACOS)
    if (m_impl->uses_cpu_painting_surface)
        glFinish();
    else
        eglWaitUntilWorkScheduledANGLE(m_impl->display);
#    elif defined(USE_DIRECTX)
    if (!m_impl->uses_cpu_painting_surface && m_impl->drawing_buffer_sync.has_value()) {
        if (m_impl->drawing_buffer_sync->synchronize(*m_skia_backend_context->direct3d_context().queue()))
            return;
        glFinish();
        m_skia_backend_context->flush_and_submit(*drawing_buffer_surface());
        m_impl->drawing_buffer_sync.clear();
        return;
    }
    glFinish();
#    else
    // FIXME: CPU sync for now, but it would be better to export a fence and have Skia wait for it before reading from a
    //        shared surface
    auto webgl_finish_started = MonotonicTime::now();
#    ifdef AK_OS_ANDROID
    bool const fence_flush = !m_impl->uses_cpu_painting_surface && m_impl->gpu_fence_enabled;
#    else
    bool const fence_flush = false;
#    endif
    if (fence_flush) {
        // D2 fence v2: не ждём GPU здесь. Fence создаётся в present_drawing_buffer, ожидается в композиторе
        // (OpenGLContext::wait_for_sampled_gpu_fences) перед флашем кадра, который сэмплит AHB.
        glFlush();
        if (webgl_perf_stats_enabled()) {
            static Vector<long long> s_flush_costs;
            s_flush_costs.append((MonotonicTime::now() - webgl_finish_started).to_microseconds());
            log_webgl_timing("glFlush", s_flush_costs);
        }
    } else {
        glFinish();
        if (webgl_perf_stats_enabled()) {
            static Vector<long long> s_finish_costs;
            s_finish_costs.append((MonotonicTime::now() - webgl_finish_started).to_microseconds());
            log_webgl_timing("glFinish", s_finish_costs);
        }
    }
#    endif

    if (m_impl->uses_cpu_painting_surface)
        copy_default_framebuffer_to_cpu_painting_surface();
    if (webgl_perf_stats_enabled()) {
        static Vector<long long> s_flush_costs;
        s_flush_costs.append((MonotonicTime::now() - webgl_flush_started).to_microseconds());
        log_webgl_timing("flush-total", s_flush_costs);
    }
#endif
}

void OpenGLContext::present_drawing_buffer([[maybe_unused]] bool preserve_drawing_buffer)
{
#ifdef ENABLE_WEBGL
    flush_drawing_buffer();

    auto presented_index = m_impl->drawing_color_buffer_index;
    m_impl->presented_color_buffer_index = presented_index;
    if (m_impl->uses_cpu_painting_surface)
        return;

#    ifdef AK_OS_ANDROID
    if (m_impl->gpu_fence_enabled) {
        // Fence v2: GL-команды уже отправлены (glFlush в flush_drawing_buffer); создаём native fence, который
        // сигналнёт, когда GPU закончит писать этот AHB. В GPU-wait режиме дополнительно импортируем fence в
        // VkSemaphore (eglDupNativeFenceFDANDROID → VK_KHR_external_semaphore_fd), чтобы Skia/Vulkan ждал его на GPU
        // (GrDirectContext::wait) без блокировки CPU. EGL sync остаётся fallback'ом до момента ожидания.
        auto& presented_buffer = m_impl->color_buffers[presented_index];
        if (presented_buffer.gpu_fence != EGL_NO_SYNC) {
            eglDestroySyncKHR(m_impl->display, presented_buffer.gpu_fence);
            presented_buffer.gpu_fence = EGL_NO_SYNC;
        }
        if (presented_buffer.gpu_semaphore != VK_NULL_HANDLE) {
            AndroidVulkan::destroy_native_fence_semaphore(presented_buffer.gpu_semaphore);
            presented_buffer.gpu_semaphore = VK_NULL_HANDLE;
        }
        EGLint const sync_attribs[] = { EGL_SYNC_NATIVE_FENCE_FD_ANDROID, EGL_NO_NATIVE_FENCE_FD_ANDROID, EGL_NONE };
        (void)eglGetError();
        auto sync = eglCreateSyncKHR(m_impl->display, EGL_SYNC_NATIVE_FENCE_ANDROID, sync_attribs);
        if (sync == EGL_NO_SYNC) {
            auto const egl_error = eglGetError();
            auto& stats = webgl_fence_stats();
            stats.create_failures++;
            if (stats.create_failures <= 5)
                warnln("WEBGL-FENCE: eglCreateSyncKHR(EGL_SYNC_NATIVE_FENCE_ANDROID) failed (egl_error=0x{:x}) -> glFinish fallback (#{})", egl_error, stats.create_failures);
            // Fallback как в MVP: дожидаемся GPU сразу (контекст текущий).
            glFinish();
        } else {
            presented_buffer.gpu_fence = sync;
            webgl_fence_stats().created++;
            if (m_impl->gpu_fence_gpu_wait) {
                (void)eglGetError();
                auto const fence_fd = eglDupNativeFenceFDANDROID(m_impl->display, sync);
                if (fence_fd >= 0) {
                    auto semaphore = AndroidVulkan::import_native_fence_fd(fence_fd);
                    if (semaphore != VK_NULL_HANDLE) {
                        presented_buffer.gpu_semaphore = semaphore;
                    } else {
                        auto& stats = webgl_fence_stats();
                        stats.semaphore_import_failures++;
                        if (stats.semaphore_import_failures <= 5)
                            warnln("WEBGL-FENCE: import_native_fence_fd failed -> CPU EGL wait fallback for this frame (#{})", stats.semaphore_import_failures);
                    }
                } else {
                    auto& stats = webgl_fence_stats();
                    stats.dup_failures++;
                    if (stats.dup_failures <= 5)
                        warnln("WEBGL-FENCE: eglDupNativeFenceFDANDROID failed (egl_error=0x{:x}) -> CPU EGL wait fallback for this frame (#{})", eglGetError(), stats.dup_failures);
                }
            }
        }
    }
    {
        static bool s_shared_present_announced = false;
        if (!s_shared_present_announced) {
            s_shared_present_announced = true;
            warnln("WEBGL-SHARED: first shared present (AHB rotation active; sync={}; Skia draws AHB snapshot)",
                m_impl->gpu_fence_enabled ? (m_impl->gpu_fence_gpu_wait ? "EGL fence -> VkSemaphore GPU-wait in Skia" : "EGL fence -> CPU eglClientWaitSync") : "glFinish");
        }
    }
#    endif

    // The page drew into the shared image behind Skia's back, so drop any snapshot Skia cached of it.
    auto& presented_color_buffer = m_impl->color_buffers[presented_index];
    presented_color_buffer.painting_surface->notify_content_will_change();

    auto next_index = next_color_buffer_index_after(presented_index);
    auto& next_color_buffer = m_impl->color_buffers[next_index];
    // NB: Without a second color buffer the page keeps drawing into the presented one, which a frame composited
    //     while it draws can catch half drawn.
    if (preserve_drawing_buffer && !supports_copy_texture())
        return;
    if (!next_color_buffer.is_allocated() && !allocate_color_buffer(next_color_buffer))
        return;

    if (preserve_drawing_buffer) {
        glCopySubTextureCHROMIUM(presented_color_buffer.texture, 0, color_buffer_texture_target(), next_color_buffer.texture, 0,
            0, 0, 0, 0, m_size.width(), m_size.height(), GL_FALSE, GL_FALSE, GL_FALSE);
    }
    attach_color_buffer_to_default_framebuffer(next_color_buffer);
    m_impl->drawing_color_buffer_index = next_index;
#endif
}

#ifdef AK_OS_ANDROID
void OpenGLContext::ensure_gpu_work_finished_for_readback()
{
#    ifdef ENABLE_WEBGL
    if (m_impl->uses_cpu_painting_surface || !m_impl->gpu_fence_enabled)
        return; // flush_drawing_buffer уже сделал glFinish (CPU-путь или MVP-режим)
    eglMakeCurrent(m_impl->display, EGL_NO_SURFACE, EGL_NO_SURFACE, m_impl->context);
    glFinish();
#    endif
}

void OpenGLContext::note_webgl_surface_sampled(Gfx::PaintingSurface const* surface)
{
    if (!surface)
        return;
    for (auto* context : webgl_shared_context_registry()) {
        auto& impl = *context->m_impl;
        if (!impl.gpu_fence_enabled)
            continue;
        for (auto& color_buffer : impl.color_buffers) {
            if (color_buffer.painting_surface.ptr() != surface)
                continue;
            if (color_buffer.gpu_fence == EGL_NO_SYNC && color_buffer.gpu_semaphore == VK_NULL_HANDLE)
                return;
            FrameGpuWait wait;
            wait.sync = color_buffer.gpu_fence;
            wait.semaphore = color_buffer.gpu_semaphore;
            wait.display = impl.display;
            wait.context = impl.context;
            wait.sk_context = context->m_skia_backend_context ? context->m_skia_backend_context->sk_context() : nullptr;
            color_buffer.gpu_fence = EGL_NO_SYNC;
            color_buffer.gpu_semaphore = VK_NULL_HANDLE;
            frame_gpu_waits().append(wait);
            return;
        }
    }
}

void OpenGLContext::wait_for_sampled_gpu_fences(u64 frame_token)
{
    auto& waits = frame_gpu_waits();
    if (waits.is_empty())
        return;

    auto& stats = webgl_fence_stats();

    // Страховка: если release для старого токена не пришёл — уничтожаем такие семафоры (возраст > ~2.5 c).
    if (frame_token != 0) {
        auto& pending = pending_semaphore_releases();
        for (size_t i = pending.size(); i-- > 0;) {
            if (pending[i].token != 0 && pending[i].token + 300 < frame_token) {
                AndroidVulkan::destroy_native_fence_semaphore(pending[i].semaphore);
                pending.remove(i);
            }
        }
    }

    // GPU-wait: передаём VkSemaphore в Skia (GrDirectContext::wait) — GPU сам ждёт fence перед выполнением команд
    // следующего submit (флаша кадра). deleteSemaphoresAfterWait=false: семафоры уничтожаются в
    // release_frame_gpu_waits(token) после finishedProc флаша.
    Vector<GrBackendSemaphore> gr_semaphores;
    GrDirectContext* sk_context = nullptr;
    for (auto& wait : waits) {
        if (wait.semaphore != VK_NULL_HANDLE) {
            if (!sk_context)
                sk_context = wait.sk_context;
            gr_semaphores.append(GrBackendSemaphores::MakeVk(wait.semaphore));
        }
    }
    bool gpu_wait_ok = false;
    if (!gr_semaphores.is_empty() && sk_context)
        gpu_wait_ok = sk_context->wait(gr_semaphores.size(), gr_semaphores.data(), /* deleteSemaphoresAfterWait= */ false);

    for (auto& wait : waits) {
        auto const sync = wait.sync;
        auto const semaphore = wait.semaphore;
        if (semaphore != VK_NULL_HANDLE && gpu_wait_ok) {
            // GPU будет ждать семафор; EGL sync больше не нужен (fence держит импортированный семафор).
            if (sync != EGL_NO_SYNC && wait.display != EGL_NO_DISPLAY)
                eglDestroySyncKHR(wait.display, sync);
            pending_semaphore_releases().append(PendingSemaphoreRelease { frame_token, semaphore });
            stats.gpu_waits++;
        } else {
            // Fallback / CPU-wait режим: ждём EGL sync на CPU; при ошибке/таймауте — glFinish.
            if (semaphore != VK_NULL_HANDLE) {
                AndroidVulkan::destroy_native_fence_semaphore(semaphore);
                stats.gpu_wait_failures++;
                if (stats.gpu_wait_failures <= 5)
                    warnln("WEBGL-FENCE: GPU wait unavailable for this frame -> CPU EGL wait fallback (#{})", stats.gpu_wait_failures);
            }
            if (sync != EGL_NO_SYNC && wait.display != EGL_NO_DISPLAY) {
                auto const started = MonotonicTime::now();
                auto const result = eglClientWaitSyncKHR(wait.display, sync, 0, webgl_fence_wait_timeout_ns);
                auto const wait_us = (MonotonicTime::now() - started).to_microseconds();
                eglDestroySyncKHR(wait.display, sync);
                stats.cpu_waits++;
                if (result == EGL_CONDITION_SATISFIED || result == EGL_TRUE) {
                    if (webgl_perf_stats_enabled()) {
                        static Vector<long long> s_fence_wait_costs;
                        s_fence_wait_costs.append(wait_us);
                        log_webgl_timing("fence-wait", s_fence_wait_costs);
                    }
                } else {
                    auto const egl_error = eglGetError();
                    stats.fallbacks++;
                    if (result == EGL_TIMEOUT_EXPIRED)
                        stats.timeouts++;
                    if (stats.fallbacks <= 5)
                        warnln("WEBGL-FENCE: wait {} (result=0x{:x} egl_error=0x{:x}, {}мкс) -> glFinish fallback (#{})",
                            result == EGL_TIMEOUT_EXPIRED ? "timeout" : "failed", result, egl_error, wait_us, stats.fallbacks);
                    if (wait.context != EGL_NO_CONTEXT) {
                        eglMakeCurrent(wait.display, EGL_NO_SURFACE, EGL_NO_SURFACE, wait.context);
                        auto const fallback_started = MonotonicTime::now();
                        glFinish();
                        if (webgl_perf_stats_enabled()) {
                            static Vector<long long> s_fence_fallback_costs;
                            s_fence_fallback_costs.append((MonotonicTime::now() - fallback_started).to_microseconds());
                            log_webgl_timing("fence-fallback", s_fence_fallback_costs);
                        }
                    }
                }
            }
        }
    }
    waits.clear();
    auto const total_waits = stats.gpu_waits + stats.cpu_waits;
    if (total_waits > 0 && total_waits % 120 == 0)
        warnln("WEBGL-FENCE: stats created={} gpu_waits={} cpu_waits={} timeouts={} fallbacks={} create_failures={} dup_failures={} sem_import_failures={} gpu_wait_failures={}",
            stats.created, stats.gpu_waits, stats.cpu_waits, stats.timeouts, stats.fallbacks, stats.create_failures, stats.dup_failures, stats.semaphore_import_failures, stats.gpu_wait_failures);
}

void OpenGLContext::release_frame_gpu_waits(u64 frame_token)
{
    auto& pending = pending_semaphore_releases();
    for (size_t i = pending.size(); i-- > 0;) {
        if (pending[i].token == frame_token) {
            AndroidVulkan::destroy_native_fence_semaphore(pending[i].semaphore);
            pending.remove(i);
        }
    }
}
#endif

#ifdef ENABLE_WEBGL
// The buffer after the presented one, unless the window server still reads it or a frame on its way there holds it.
// Then the other usual buffer, and when that one is busy too, the spare.
size_t OpenGLContext::next_color_buffer_index_after(size_t presented_index) const
{
    auto& color_buffers = m_impl->color_buffers;
    auto is_busy = [&](size_t index) {
#    if defined(AK_OS_MACOS) || defined(USE_DIRECTX)
        auto const& presentable_surface = color_buffers[index].presentable_surface;
        return presentable_surface && presentable_surface->is_busy();
#    else
        (void)index;
        return false;
#    endif
    };
    auto spare_index = Impl::usual_color_buffer_count;
    auto buffer_count = color_buffers[spare_index].is_allocated() ? color_buffers.size() : Impl::usual_color_buffer_count;
    for (size_t step = 1; step < buffer_count; ++step) {
        auto index = (presented_index + step) % buffer_count;
        if (!is_busy(index))
            return index;
    }
    if (!color_buffers[spare_index].is_allocated())
        return spare_index;
    return (presented_index + 1) % buffer_count;
}

bool OpenGLContext::allocate_color_buffer(ColorBuffer& color_buffer)
{
    if (!allocate_shared_color_buffer(color_buffer, m_size, Gfx::PaintingSurface::Origin::BottomLeft))
        return false;
    if (!m_drawing_buffer_options.premultiplied_alpha)
        color_buffer.painting_surface->set_holds_unpremultiplied_pixels();
    return true;
}

bool OpenGLContext::allocate_shared_color_buffer([[maybe_unused]] ColorBuffer& color_buffer, [[maybe_unused]] Gfx::IntSize size, [[maybe_unused]] Gfx::PaintingSurface::Origin origin)
{
#    if defined(AK_OS_MACOS)
    allocate_iosurface_color_buffer(color_buffer, size, origin);
    return true;
#    elif defined(USE_VULKAN_DMABUF_IMAGES)
    return allocate_vkimage_color_buffer(color_buffer, size, origin);
#    elif defined(USE_DIRECTX)
    return allocate_d3d_color_buffer(color_buffer, size, origin);
#    elif defined(AK_OS_ANDROID)
    return allocate_android_hardware_buffer_color_buffer(color_buffer, size, origin);
#    else
    return false;
#    endif
}

void OpenGLContext::attach_color_buffer_to_default_framebuffer(ColorBuffer const& color_buffer)
{
    GLenum framebuffer_target = GL_FRAMEBUFFER;
    GLenum framebuffer_binding = GL_FRAMEBUFFER_BINDING;
    if (m_webgl_version == WebGLVersion::WebGL2) {
        framebuffer_target = GL_DRAW_FRAMEBUFFER;
        framebuffer_binding = GL_DRAW_FRAMEBUFFER_BINDING;
    }
    GLint original_framebuffer;
    glGetIntegerv(framebuffer_binding, &original_framebuffer);

    glBindFramebuffer(framebuffer_target, color_framebuffer());
    glFramebufferTexture2D(framebuffer_target, GL_COLOR_ATTACHMENT0, color_buffer_texture_target(), color_buffer.texture, 0);

    glBindFramebuffer(framebuffer_target, original_framebuffer);
}

bool OpenGLContext::supports_copy_texture()
{
    if (!m_impl->supports_copy_texture.has_value())
        m_impl->supports_copy_texture = extension_list_contains(GL_EXTENSIONS, "GL_CHROMIUM_copy_texture"sv);
    return *m_impl->supports_copy_texture;
}
#endif

// WebGL 2 runs on OpenGL ES 3, where this pixel store state is core. WebGL 1 runs on OpenGL ES 2, which only holds it
// while ANGLE has the extension for it enabled.
bool OpenGLContext::is_webgl2_or_has_enabled_extension([[maybe_unused]] StringView extension) const
{
#ifdef ENABLE_WEBGL
    return m_webgl_version == WebGLVersion::WebGL2 || extension_list_contains(GL_EXTENSIONS, extension);
#else
    return false;
#endif
}

bool OpenGLContext::supports_pixel_buffer_objects() const
{
    return is_webgl2_or_has_enabled_extension("GL_NV_pixel_buffer_object"sv);
}

bool OpenGLContext::supports_pack_subimage_parameters() const
{
    return is_webgl2_or_has_enabled_extension("GL_NV_pack_subimage"sv);
}

bool OpenGLContext::can_copy_images_into_textures()
{
#if defined(AK_OS_MACOS) || defined(USE_VULKAN_DMABUF_IMAGES)
    return m_skia_backend_context && !m_impl->uses_cpu_painting_surface && supports_copy_texture();
#else
    // FIXME: Windows shares color buffers too, but ANGLE's Direct3D 11 device may not have run a copy out of the upload
    //        buffer yet when Skia's Direct3D 12 device draws the next upload into it.
    return false;
#endif
}

#ifdef ENABLE_WEBGL
static Optional<GLenum> texture_binding_for_copy_destination(GLenum target)
{
    switch (target) {
    case GL_TEXTURE_2D:
        return GL_TEXTURE_BINDING_2D;
    case GL_TEXTURE_CUBE_MAP_POSITIVE_X:
    case GL_TEXTURE_CUBE_MAP_NEGATIVE_X:
    case GL_TEXTURE_CUBE_MAP_POSITIVE_Y:
    case GL_TEXTURE_CUBE_MAP_NEGATIVE_Y:
    case GL_TEXTURE_CUBE_MAP_POSITIVE_Z:
    case GL_TEXTURE_CUBE_MAP_NEGATIVE_Z:
        return GL_TEXTURE_BINDING_CUBE_MAP;
    default:
        return {};
    }
}
#endif

bool OpenGLContext::copy_image_into_bound_texture([[maybe_unused]] SkImage const& image, [[maybe_unused]] Gfx::IntSize source_size, [[maybe_unused]] Gfx::IntSize size, [[maybe_unused]] u32 target, [[maybe_unused]] i32 level, [[maybe_unused]] i32 xoffset, [[maybe_unused]] i32 yoffset, [[maybe_unused]] bool flip_y, [[maybe_unused]] bool premultiply_alpha)
{
#ifdef ENABLE_WEBGL
    auto destination_binding = texture_binding_for_copy_destination(target);
    if (!destination_binding.has_value() || size.is_empty() || !can_copy_images_into_textures())
        return false;

    // Skia waits for its own drawing to finish, but ANGLE runs the copy on its own queue, so the next upload must not
    // draw into the upload buffer until the copy out of it has run.
    wait_for_copy_out_of_upload_color_buffer();

    auto& upload_color_buffer = m_impl->upload_color_buffer;
    if (m_impl->upload_color_buffer_size != size) {
        free_color_buffer(upload_color_buffer);
        m_impl->upload_color_buffer_size = {};
        if (!allocate_shared_color_buffer(upload_color_buffer, size, Gfx::PaintingSurface::Origin::TopLeft))
            return false;
        m_impl->upload_color_buffer_size = size;
    }

    auto& canvas = upload_color_buffer.painting_surface->canvas();
    canvas.clear(SK_ColorTRANSPARENT);
    canvas.drawImageRect(&image, SkRect::MakeIWH(source_size.width(), source_size.height()), SkRect::MakeIWH(size.width(), size.height()), Gfx::to_skia_sampling_options(Gfx::ScalingMode::Bilinear), nullptr, SkCanvas::kStrict_SrcRectConstraint);
    m_skia_backend_context->flush_and_submit(*upload_color_buffer.painting_surface);

    eglMakeCurrent(m_impl->display, EGL_NO_SURFACE, EGL_NO_SURFACE, m_impl->context);
    GLint destination_texture = 0;
    glGetIntegerv(destination_binding.value(), &destination_texture);
    // The upload buffer holds premultiplied colors, as every Skia surface does.
    glCopySubTextureCHROMIUM(upload_color_buffer.texture, 0, target, destination_texture, level, xoffset, yoffset, 0, 0, size.width(), size.height(), flip_y, GL_FALSE, !premultiply_alpha);
    m_impl->upload_copy_fence = eglCreateSync(m_impl->display, EGL_SYNC_FENCE, nullptr);
    glFlush();
    return true;
#else
    return false;
#endif
}

void OpenGLContext::wait_for_copy_out_of_upload_color_buffer()
{
#ifdef ENABLE_WEBGL
    if (m_impl->upload_copy_fence == EGL_NO_SYNC)
        return;
    eglClientWaitSync(m_impl->display, m_impl->upload_copy_fence, 0, EGL_FOREVER);
    eglDestroySync(m_impl->display, m_impl->upload_copy_fence);
    m_impl->upload_copy_fence = EGL_NO_SYNC;
#endif
}

RefPtr<Gfx::PaintingSurface> OpenGLContext::drawing_buffer_surface()
{
    return m_impl->color_buffers[m_impl->drawing_color_buffer_index].painting_surface;
}

RefPtr<Gfx::PaintingSurface> OpenGLContext::presented_surface()
{
    if (!m_impl->presented_color_buffer_index.has_value())
        return nullptr;
    return m_impl->color_buffers[*m_impl->presented_color_buffer_index].painting_surface;
}

RefPtr<PresentableSurface> OpenGLContext::presented_presentable_surface()
{
#if defined(AK_OS_MACOS) || defined(USE_DIRECTX)
    if (!m_impl->presented_color_buffer_index.has_value() || m_impl->uses_cpu_painting_surface)
        return nullptr;
    // When presenting could not move the page onto another buffer, it goes on drawing into the presented one, which
    // the window server would then show half drawn.
    if (*m_impl->presented_color_buffer_index == m_impl->drawing_color_buffer_index)
        return nullptr;
    return m_impl->color_buffers[*m_impl->presented_color_buffer_index].presentable_surface;
#else
    return nullptr;
#endif
}

u32 OpenGLContext::default_renderbuffer() const
{
    return m_impl->depth_buffer;
}

u32 OpenGLContext::default_framebuffer() const
{
    return m_impl->framebuffer;
}

u32 OpenGLContext::resolve_framebuffer() const
{
    return m_impl->resolve_framebuffer;
}

u32 OpenGLContext::color_framebuffer() const
{
    return m_impl->resolve_framebuffer ? m_impl->resolve_framebuffer : m_impl->framebuffer;
}

void OpenGLContext::resolve_drawing_buffer()
{
#ifdef ENABLE_WEBGL
    if (!m_impl->resolve_framebuffer)
        return;

    GLint original_read_framebuffer;
    GLint original_draw_framebuffer;
    glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &original_read_framebuffer);
    glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING, &original_draw_framebuffer);
    // A blit is clipped to the scissor box, which belongs to the page.
    auto scissor_test_was_enabled = glIsEnabled(GL_SCISSOR_TEST);
    glDisable(GL_SCISSOR_TEST);

    glBindFramebuffer(GL_READ_FRAMEBUFFER, m_impl->framebuffer);
    GLint original_read_buffer;
    glGetIntegerv(GL_READ_BUFFER, &original_read_buffer);
    glReadBuffer(GL_COLOR_ATTACHMENT0);
    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, m_impl->resolve_framebuffer);
    glBlitFramebuffer(0, 0, m_size.width(), m_size.height(), 0, 0, m_size.width(), m_size.height(), GL_COLOR_BUFFER_BIT, GL_NEAREST);
    glReadBuffer(original_read_buffer);

    if (scissor_test_was_enabled)
        glEnable(GL_SCISSOR_TEST);
    glBindFramebuffer(GL_READ_FRAMEBUFFER, original_read_framebuffer);
    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, original_draw_framebuffer);
#endif
}

#ifdef ENABLE_WEBGL
int OpenGLContext::drawing_buffer_sample_count() const
{
    // FIXME: Multisample WebGL 1 drawing buffers too. On OpenGL ES 2, that takes ANGLE extensions which also let the
    //        page make framebuffer and renderbuffer calls that WebGL 1 rejects, so the bindings must reject them first.
    if (m_webgl_version != WebGLVersion::WebGL2)
        return 0;
    GLint max_samples = 0;
    glGetIntegerv(GL_MAX_SAMPLES, &max_samples);
    return min(4, max_samples);
}

void OpenGLContext::renderbuffer_storage(u32 internal_format, int samples)
{
    if (samples > 0)
        glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, internal_format, m_size.width(), m_size.height());
    else
        glRenderbufferStorage(GL_RENDERBUFFER, internal_format, m_size.width(), m_size.height());
}
#endif

}
