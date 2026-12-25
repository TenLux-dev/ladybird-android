/*
 * Copyright (c) 2024, Aliaksandr Kalenik <kalenik.aliaksandr@gmail.com>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/NonnullOwnPtr.h>
#include <AK/NonnullRefPtr.h>
#include <AK/OwnPtr.h>
#include <AK/RefPtr.h>
#include <AK/StringView.h>
#include <AK/Vector.h>
#include <Compositor/PaintingSurface.h>
#include <Compositor/PresentableSurface.h>
#include <LibCompositing/WebGL/Types.h>
#include <LibGfx/Forward.h>
#include <LibGfx/Size.h>

class SkImage;

#if defined(AK_OS_MACOS) || (defined(AK_OS_LINUX) && !defined(AK_OS_ANDROID)) || defined(AK_OS_ANDROID) || defined(AK_OS_WINDOWS) || defined(USE_VULKAN_DMABUF_IMAGES)
#    define ENABLE_WEBGL
#endif

namespace Compositor {

class OpenGLContext {
public:
    AK_ALLOC_WITH_KMALLOC;

    using WebGLVersion = Compositing::WebGL::WebGLVersion;

    struct DrawingBufferOptions {
        bool depth;
        bool stencil;
        bool antialias;
        // Whether the colors in the drawing buffer are multiplied by their alpha (WebGLContextAttributes.premultipliedAlpha).
        bool premultiplied_alpha;
        // D2: preserveDrawingBuffer=true. На Android без GL_CHROMIUM_copy_texture shared-путь не умеет preserve -> CPU.
        bool preserve_drawing_buffer { false };
    };

    static OwnPtr<OpenGLContext> create(RefPtr<Gfx::SkiaBackendContext>, WebGLVersion, DrawingBufferOptions);
    // 0.2.5 kill-switch: a files/webgl-off.flag next to gpu-compositor-on/failed.flag or LADYBIRD_DISABLE_WEBGL
    // keeps create_webgl_context returning false (getContext("webgl") = null without a crash). Read once per process.
    static bool is_webgl_disabled();
    static void const* address_of_function(char const* name);

    void allocate_painting_surface_if_needed();

    struct Impl;
    OpenGLContext(RefPtr<Gfx::SkiaBackendContext>, Impl, WebGLVersion, DrawingBufferOptions);

    ~OpenGLContext();

    void make_current();

    // Makes everything drawn so far visible to readers of the drawing buffer's surface.
    void flush_drawing_buffer();
#    ifdef AK_OS_ANDROID
    // D2 fence v2: в fence-режиме flush_drawing_buffer делает только glFlush; перед Skia-readback (toDataURL/drawImage)
    // нужно дождаться завершения GL-работы (glFinish).
    void ensure_gpu_work_finished_for_readback();
    // Fence v2: SkiaPainter отмечает AHB-поверхность канваса, которую сэмплит в этом кадре; ожидание EGL-fence
    // выполняется один раз перед флашем композитного кадра (CompositorState::submit_frame), а не на present.
    static void note_webgl_surface_sampled(Gfx::PaintingSurface const*);
    // Fence v2: перед флашем кадра — либо GPU-wait через VkSemaphore (GrDirectContext::wait), либо CPU-wait
    // (eglClientWaitSyncKHR) как fallback. Семафоры, переданные в GPU-wait, освобождаются в
    // release_frame_gpu_waits(frame_token) после finishedProc флаша этого кадра.
    static void wait_for_sampled_gpu_fences(u64 frame_token);
    static void release_frame_gpu_waits(u64 frame_token);
#    endif
    // Hands the drawing buffer over for compositing and moves the page onto another one, so drawing the next frame
    // cannot change the frame being composited.
    void present_drawing_buffer(bool preserve_drawing_buffer);

    void set_size(Gfx::IntSize const&);

    RefPtr<Gfx::PaintingSurface> drawing_buffer_surface();
    RefPtr<Gfx::PaintingSurface> presented_surface();
    // Null where the window server cannot show the presented buffer as it is.
    RefPtr<PresentableSurface> presented_presentable_surface();

    u32 default_framebuffer() const;
    u32 default_renderbuffer() const;
    // The framebuffer that a multisampled default framebuffer is resolved into, or 0 without multisampling.
    u32 resolve_framebuffer() const;
    // Resolves a multisampled default framebuffer into the resolve framebuffer.
    void resolve_drawing_buffer();

    bool supports_pixel_buffer_objects() const;
    bool supports_pack_subimage_parameters() const;
    bool can_copy_images_into_textures();
    // The source size is the part of the image to copy, which can be smaller than the image.
    bool copy_image_into_bound_texture(SkImage const&, Gfx::IntSize source_size, Gfx::IntSize, u32 target, i32 level, i32 xoffset, i32 yoffset, bool flip_y, bool premultiply_alpha);

private:
    struct ColorBuffer;

    RefPtr<Gfx::SkiaBackendContext> m_skia_backend_context;
    Gfx::IntSize m_size;
    bool m_drawing_buffer_needs_allocation { true };
    NonnullOwnPtr<Impl> m_impl;
    WebGLVersion m_webgl_version;
    [[maybe_unused]] DrawingBufferOptions m_drawing_buffer_options;

    void free_surface_resources();
    void free_color_buffer(ColorBuffer&);
    void wait_for_copy_out_of_upload_color_buffer();
    bool allocate_color_buffer(ColorBuffer&);
    size_t next_color_buffer_index_after(size_t presented_index) const;
    bool allocate_shared_color_buffer(ColorBuffer&, Gfx::IntSize, Gfx::PaintingSurface::Origin);
    void attach_color_buffer_to_default_framebuffer(ColorBuffer const&);
    u32 color_framebuffer() const;
    int drawing_buffer_sample_count() const;
    void renderbuffer_storage(u32 internal_format, int samples);
    u32 color_buffer_texture_target() const;
    bool supports_copy_texture();
    bool is_webgl2_or_has_enabled_extension(StringView) const;
#if defined(AK_OS_MACOS)
    void allocate_iosurface_color_buffer(ColorBuffer&, Gfx::IntSize, Gfx::PaintingSurface::Origin);
#endif
#if defined(USE_VULKAN_DMABUF_IMAGES)
    bool allocate_vkimage_color_buffer(ColorBuffer&, Gfx::IntSize, Gfx::PaintingSurface::Origin);
#endif
#if defined(USE_DIRECTX)
    bool allocate_d3d_color_buffer(ColorBuffer&, Gfx::IntSize, Gfx::PaintingSurface::Origin);
#endif
#if defined(USE_VULKAN_DMABUF_IMAGES) || defined(USE_DIRECTX) || defined(AK_OS_ANDROID)
    void create_texture_from_egl_image(ColorBuffer&);
#endif
#ifdef AK_OS_ANDROID
    // D2: AHB -> EGLImage -> GL texture -> Skia painting surface (shared WebGL drawing buffer).
    bool allocate_android_hardware_buffer_color_buffer(ColorBuffer&, Gfx::IntSize, Gfx::PaintingSurface::Origin);
#endif
#ifdef ENABLE_WEBGL
    void allocate_cpu_painting_surface(ColorBuffer&);
    void copy_default_framebuffer_to_cpu_painting_surface();
#endif
};

}
