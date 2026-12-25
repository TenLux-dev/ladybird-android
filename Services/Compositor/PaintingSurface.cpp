/*
 * Copyright (c) 2024-2025, Aliaksandr Kalenik <kalenik.aliaksandr@gmail.com>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <Compositor/CompositorCoreRustFFI.h>
#include "../../UI/Android/src/main/cpp/DvfsTuning.h"
#include <Compositor/FontSkia.h>
#include <Compositor/PaintingSurface.h>
#include <Compositor/SkiaBackendContext.h>
#include <Compositor/SkiaUtils.h>

#ifdef AK_OS_ANDROID
#    include <Compositor/AndroidHardwareBufferSurface.h>
#endif
#include <LibGfx/Bitmap.h>
#include <LibGfx/SharedImageBuffer.h>

#include <core/SkCanvas.h>
#include <core/SkColorSpace.h>
#include <core/SkImage.h>
#include <core/SkPaint.h>
#include <core/SkRect.h>
#include <core/SkSurface.h>
#include <core/SkSurfaceProps.h>
#include <effects/SkRuntimeEffect.h>
#include <gpu/ganesh/GrBackendSurface.h>
#include <gpu/ganesh/GrDirectContext.h>
#include <gpu/ganesh/SkSurfaceGanesh.h>

#ifdef AK_OS_ANDROID
#    include <AK/OwnPtr.h>
#endif

#ifdef AK_OS_MACOS
#    include <gpu/ganesh/mtl/GrMtlBackendSurface.h>
#elif defined(USE_VULKAN_DMABUF_IMAGES)
#    include <LibGfx/VulkanImage.h>
#    include <gpu/ganesh/vk/GrVkBackendSurface.h>
#    include <gpu/ganesh/vk/GrVkTypes.h>
#elif defined(USE_DIRECTX)
#    include <AK/Windows.h>
#    include <LibGfx/D3DSharedTexture.h>
#    include <gpu/ganesh/d3d/GrD3DBackendSurface.h>
#    include <gpu/ganesh/d3d/GrD3DTypes.h>
#endif

namespace Gfx {

// PiP variant A: written by CompositorState::end_painting() (same process, composer main thread),
// read by PaintingSurface::flush() to draw the last video-only frame letterboxed into the swapchain.
extern sk_sp<SkImage> g_video_only_frame_image;
extern IntSize g_video_only_frame_visible_size;
extern bool g_video_only_frame_valid;



struct PaintingSurface::Impl {
    AK_ALLOC_WITH_KMALLOC;

    RefPtr<SkiaBackendContext> context;
    sk_sp<SkSurface> surface;
    RefPtr<Bitmap> bitmap;
    bool wraps_shared_image { false };
    Function<void(PaintingSurface&)> on_flush {};
    PixelRange pixel_range { PixelRange::Standard };
#ifdef AK_OS_ANDROID
    // When set, this surface is backed by an Android hardware buffer: Skia renders straight
    // into the AHB-imported VkImage, and flush() presents that same image into the swapchain
    // (zero copy, no CPU upload). Falls back to the bitmap readback path otherwise.
    OwnPtr<AndroidVulkan::HardwareBufferSurface> ahb_surface;
    bool ahb_store { false };
    // D2: AHB-поверхность WebGL-канваса не должна презентоваться в swapchain при случайном flush().
    bool present_on_flush { true };
#endif
    // 2026.50.2: WebGL premultipliedAlpha=false drawing buffers hand out premultiplied snapshots.
    bool holds_unpremultiplied_pixels { false };
    // The snapshot of the unpremultiplied pixels with its colors multiplied by their alpha, and the ID of the snapshot
    // that it was made from.
    sk_sp<SkImage> premultiplied_snapshot {};
    u32 premultiplied_snapshot_source_id { 0 };
};

static sk_sp<SkImage> image_with_colors_multiplied_by_alpha(SkImage& image, SkiaBackendContext* context)
{
    static constexpr auto effect_source = R"(
        half4 main(half4 color) {
            return half4(color.rgb * color.a, color.a);
        }
    )";
    static auto effect = SkRuntimeEffect::MakeForColorFilter(SkString(effect_source)).effect;

    auto image_info = image.imageInfo().makeAlphaType(kPremul_SkAlphaType);
    auto surface = context
        ? SkSurfaces::RenderTarget(context->sk_context(), skgpu::Budgeted::kYes, image_info)
        : SkSurfaces::Raster(image_info);
    if (!surface)
        return nullptr;

    SkPaint paint;
    paint.setBlendMode(SkBlendMode::kSrc);
    paint.setColorFilter(effect->makeColorFilter(nullptr));
    surface->getCanvas()->drawImage(&image, 0, 0, SkSamplingOptions {}, &paint);
    return surface->makeImageSnapshot();
}

void PaintingSurface::destroy_impl(void* impl)
{
    auto* surface_impl = static_cast<PaintingSurface::Impl*>(impl);
    // NB: The surface may draw into the pixels of the bitmap, so it goes first.
    surface_impl->surface = nullptr;
    delete surface_impl;
}

NonnullRefPtr<PaintingSurface> PaintingSurface::adopt_impl(IntSize size, NonnullOwnPtr<Impl> impl)
{
    auto const* gpu_backend_context = impl->context.ptr();
    auto pixel_range = static_cast<Compositor::RustFFI::PixelRange>(impl->pixel_range);
    return adopt_ref(const_cast<PaintingSurface&>(*Compositor::RustFFI::compositor_painting_surface_create(size, gpu_backend_context, pixel_range, impl.leak_ptr(), destroy_impl)));
}

PaintingSurface::Impl& PaintingSurface::impl() const
{
    return *static_cast<Impl*>(Compositor::RustFFI::compositor_painting_surface_skia_surface(this));
}

#if defined(AK_OS_MACOS) || defined(USE_VULKAN_DMABUF_IMAGES) || defined(USE_DIRECTX)
static GrSurfaceOrigin origin_to_sk_origin(PaintingSurface::Origin origin)
{
    switch (origin) {
    case PaintingSurface::Origin::BottomLeft:
        return kBottomLeft_GrSurfaceOrigin;
    default:
        VERIFY_NOT_REACHED();
    case PaintingSurface::Origin::TopLeft:
        return kTopLeft_GrSurfaceOrigin;
    }
}
#endif

#ifdef USE_VULKAN_DMABUF_IMAGES
static SkColorType vk_format_to_sk_color_type(VkFormat format)
{
    switch (format) {
    case VK_FORMAT_B8G8R8A8_UNORM:
        return kBGRA_8888_SkColorType;
    // add more as needed
    default:
        VERIFY_NOT_REACHED();
        return kUnknown_SkColorType;
    }
}

static void release_vulkan_image(void* context)
{
    VulkanImage* image = static_cast<VulkanImage*>(context);
    image->unref();
}

NonnullRefPtr<PaintingSurface> PaintingSurface::create_from_vkimage(NonnullRefPtr<SkiaBackendContext> context, NonnullRefPtr<VulkanImage> vulkan_image, Origin origin, TextAntialiasing text_antialiasing)
{
    IntSize size(vulkan_image->info.extent.width, vulkan_image->info.extent.height);
    GrVkImageInfo info = {
        .fImage = vulkan_image->image,
        .fAlloc = {}, // we're managing the memory ourselves
        .fImageTiling = vulkan_image->info.tiling,
        .fImageLayout = vulkan_image->info.layout,
        .fFormat = vulkan_image->info.format,
        .fImageUsageFlags = vulkan_image->info.usage,
        .fSampleCount = 1,
        .fLevelCount = 1,
        .fCurrentQueueFamily = VK_QUEUE_FAMILY_IGNORED,
        .fProtected = skgpu::Protected::kNo,
        .fYcbcrConversionInfo = {},
        .fSharingMode = vulkan_image->info.sharing_mode,
    };
    GrBackendRenderTarget rt = GrBackendRenderTargets::MakeVk(size.width(), size.height(), info);
    // Note, we're implicitly giving Skia a reference to vulkan_image. It will eventually be released by the callback function.
    vulkan_image->ref();
    auto properties = Compositor::skia_text_surface_properties(SkSurfaceProps::kDefault_Flag, text_antialiasing == TextAntialiasing::LCD);
    sk_sp<SkSurface> surface = SkSurfaces::WrapBackendRenderTarget(context->sk_context(), rt, origin_to_sk_origin(origin), vk_format_to_sk_color_type(vulkan_image->info.format),
        SkColorSpace::MakeSRGB(), &properties, release_vulkan_image, vulkan_image.ptr());
    return adopt_impl(size, make<Impl>(context, surface, nullptr, true));
}
#endif

#ifdef USE_DIRECTX
static void release_d3d_texture(void* context)
{
    auto* texture = static_cast<D3DSharedTexture*>(context);
    texture->unref();
}

ErrorOr<NonnullRefPtr<PaintingSurface>> PaintingSurface::create_from_d3d_texture(NonnullRefPtr<SkiaBackendContext> context, NonnullRefPtr<D3DSharedTexture> texture, Origin origin)
{
    auto size = texture->size();
    GrD3DTextureResourceInfo info(nullptr, nullptr, D3D12_RESOURCE_STATE_COMMON, DXGI_FORMAT_R8G8B8A8_UNORM,
        /* sampleCount */ 1, /* levelCount */ 1, /* sampleQualityLevel */ 0);
    // NOTE: The positional resource argument of GrD3DTextureResourceInfo would adopt our reference, so attach it with retain() instead.
    info.fResource.retain(texture->resource());
    auto render_target = GrBackendRenderTargets::MakeD3D(size.width(), size.height(), info);
    // Note, we're implicitly giving Skia a reference to the texture. It will eventually be released by the callback function,
    // which is guaranteed to be invoked even if wrapping fails.
    texture->ref();
    sk_sp<SkSurface> surface = SkSurfaces::WrapBackendRenderTarget(context->sk_context(), render_target, origin_to_sk_origin(origin),
        kRGBA_8888_SkColorType, SkColorSpace::MakeSRGB(), nullptr, release_d3d_texture, texture.ptr());
    if (!surface)
        return Error::from_string_literal("Failed to wrap shared Direct3D texture in a Skia surface");
    return adopt_impl(size, make<Impl>(context, surface, nullptr, true));
}

ErrorOr<NonnullRefPtr<PaintingSurface>> PaintingSurface::create_from_d3d_texture_also_drawn_from(NonnullRefPtr<SkiaBackendContext> context, NonnullRefPtr<D3DSharedTexture> texture, Origin origin)
{
    auto size = texture->size();
    GrD3DTextureResourceInfo info(nullptr, nullptr, D3D12_RESOURCE_STATE_COMMON, DXGI_FORMAT_R8G8B8A8_UNORM,
        /* sampleCount */ 1, /* levelCount */ 1, /* sampleQualityLevel */ 0);
    // NOTE: The positional resource argument of GrD3DTextureResourceInfo would adopt our reference, so attach it with retain() instead.
    info.fResource.retain(texture->resource());
    auto backend_texture = GrBackendTextures::MakeD3D(size.width(), size.height(), info);
    // Note, we're implicitly giving Skia a reference to the texture. It will eventually be released by the callback function,
    // which is guaranteed to be invoked even if wrapping fails.
    texture->ref();
    sk_sp<SkSurface> surface = SkSurfaces::WrapBackendTexture(context->sk_context(), backend_texture, origin_to_sk_origin(origin),
        /* sampleCnt */ 1, kRGBA_8888_SkColorType, SkColorSpace::MakeSRGB(), nullptr, release_d3d_texture, texture.ptr());
    if (!surface)
        return Error::from_string_literal("Failed to wrap shared Direct3D texture in a Skia surface");
    return adopt_impl(size, make<Impl>(context, surface, nullptr, true));
}

ErrorOr<NonnullRefPtr<PaintingSurface>> PaintingSurface::create_over_swap_chain_buffer(NonnullRefPtr<SkiaBackendContext> context, void* buffer, IntSize size)
{
    GrD3DTextureResourceInfo info(nullptr, nullptr, D3D12_RESOURCE_STATE_PRESENT, DXGI_FORMAT_R8G8B8A8_UNORM,
        /* sampleCount */ 1, /* levelCount */ 1, /* sampleQualityLevel */ 0);
    // NOTE: The positional resource argument of GrD3DTextureResourceInfo would adopt our reference, so attach it with retain() instead.
    info.fResource.retain(static_cast<ID3D12Resource*>(buffer));
    auto render_target = GrBackendRenderTargets::MakeD3D(size.width(), size.height(), info);
    sk_sp<SkSurface> surface = SkSurfaces::WrapBackendRenderTarget(context->sk_context(), render_target, kTopLeft_GrSurfaceOrigin,
        kRGBA_8888_SkColorType, SkColorSpace::MakeSRGB(), nullptr);
    if (!surface)
        return Error::from_string_literal("Failed to wrap a buffer of a swap chain in a Skia surface");
    return adopt_impl(size, make<Impl>(context, surface, nullptr, false));
}

void PaintingSurface::flush_for_presentation()
{
    auto& context = *impl().context->sk_context();
    context.flush(impl().surface.get(), SkSurfaces::BackendSurfaceAccess::kPresent, GrFlushInfo {});
    context.submit(GrSyncCpu::kNo);
}
#endif

// The Skia color space of pixels in the color space, where sRGB is explicit.
static sk_sp<SkColorSpace> skia_color_space_of_pixels(ColorSpace const& color_space)
{
    if (auto skia_color_space = to_skia_color_space(color_space))
        return skia_color_space;
    return SkColorSpace::MakeSRGB();
}

NonnullRefPtr<PaintingSurface> PaintingSurface::create_with_size(IntSize size, BitmapFormat color_type, AlphaType alpha_type, RefPtr<SkiaBackendContext> context, ColorSpace const& color_space, TextAntialiasing text_antialiasing)
{
    return MUST(try_create_with_size(size, color_type, alpha_type, move(context), color_space, text_antialiasing));
}

ErrorOr<NonnullRefPtr<PaintingSurface>> PaintingSurface::try_create_with_size(IntSize size, BitmapFormat color_type, AlphaType alpha_type, RefPtr<SkiaBackendContext> context, ColorSpace const& color_space, TextAntialiasing text_antialiasing, PixelRange pixel_range)
{
    auto sk_color_type = pixel_range == PixelRange::Extended ? kRGBA_F16_SkColorType : to_skia_color_type(color_type);
    auto sk_alpha_type = to_skia_alpha_type(color_type, alpha_type);
    auto image_info = SkImageInfo::Make(size.width(), size.height(), sk_color_type, sk_alpha_type, skia_color_space_of_pixels(color_space));

    if (context) {
        // NB: Dynamic MSAA lets Skia render complex antialiased paths on the GPU instead of
        //     rasterizing coverage masks on the CPU and uploading them as textures.
        auto properties = Compositor::skia_text_surface_properties(SkSurfaceProps::kDynamicMSAA_Flag, text_antialiasing == TextAntialiasing::LCD);
        auto surface = SkSurfaces::RenderTarget(context->sk_context(), skgpu::Budgeted::kNo, image_info, 0, &properties);
        if (surface) {
            auto impl = make<Impl>(context, surface, nullptr);
            impl->pixel_range = pixel_range;
            return adopt_impl(size, move(impl));
        }
    }

    if (pixel_range == PixelRange::Extended)
        return Error::from_string_literal("An extended-range painting surface requires GPU storage");
    if (context) {
        dbgln("Unable to create GPU surface for size {}x{}, falling back to CPU", size.width(), size.height());
        context = nullptr;
    }

    auto bitmap = TRY(Bitmap::create(color_type, alpha_type, size));
    auto properties = Compositor::skia_text_surface_properties(SkSurfaceProps::kDefault_Flag, text_antialiasing == TextAntialiasing::LCD);
    auto surface = SkSurfaces::WrapPixels(image_info, bitmap->begin(), bitmap->pitch(), &properties);
    if (!surface)
        return Error::from_string_literal("Unable to create a surface for the bitmap");
    return adopt_impl(size, make<Impl>(context, surface, bitmap));
}

NonnullRefPtr<PaintingSurface> PaintingSurface::wrap_bitmap(Bitmap& bitmap, TextAntialiasing text_antialiasing)
{
    auto color_type = to_skia_color_type(bitmap.format());
    auto alpha_type = to_skia_alpha_type(bitmap.format(), bitmap.alpha_type());
    auto size = bitmap.size();
    auto image_info = SkImageInfo::Make(bitmap.width(), bitmap.height(), color_type, alpha_type, SkColorSpace::MakeSRGB());
    auto properties = Compositor::skia_text_surface_properties(SkSurfaceProps::kDefault_Flag, text_antialiasing == TextAntialiasing::LCD);
    auto surface = SkSurfaces::WrapPixels(image_info, bitmap.begin(), bitmap.pitch(), &properties);
    return adopt_impl(size, make<Impl>(RefPtr<SkiaBackendContext> {}, surface, bitmap));
}

#ifdef AK_OS_ANDROID
ErrorOr<NonnullRefPtr<PaintingSurface>> PaintingSurface::create_with_android_hardware_buffer(IntSize size, RefPtr<SkiaBackendContext> backend_context)
{
    auto* device = AndroidVulkan::shared_device();
    if (!device) {
        dbgln("AHB-STORE: нет общего Vulkan-устройства");
        return Error::from_string_literal("AHB-STORE: нет общего Vulkan-устройства");
    }
    if (!backend_context) {
        dbgln("AHB-STORE: нет Skia GPU-контекста, остаёмся на CPU-upload пути");
        return Error::from_string_literal("AHB-STORE: нет Skia GPU-контекста");
    }
    auto ahb = AndroidVulkan::HardwareBufferSurface::create(*device, backend_context, size);
    if (ahb.is_error()) {
        dbgln("AHB-STORE: AHB-поверхность не создалась ({}), остаёмся на CPU-upload пути", ahb.error());
        return ahb.release_error();
    }
    auto ahb_surface = ahb.release_value();
    auto impl = make<Impl>(backend_context, ahb_surface->sk_surface_ptr(), nullptr);
    impl->ahb_surface = move(ahb_surface);
    impl->ahb_store = true;
    dbgln("AHB-STORE: создан zero-copy AHB-стор {}x{} (импорт AHB в VkImage выполнен)", size.width(), size.height());
    return adopt_impl(size, move(impl));
}

ErrorOr<NonnullRefPtr<PaintingSurface>> PaintingSurface::create_android_hardware_buffer_for_canvas(IntSize size, RefPtr<SkiaBackendContext> backend_context, Origin origin)
{
    auto* device = AndroidVulkan::shared_device();
    if (!device) {
        warnln("WEBGL-SHARED: нет общего Vulkan-устройства для AHB-канваса");
        return Error::from_string_literal("WEBGL-SHARED: нет общего Vulkan-устройства");
    }
    if (!backend_context) {
        warnln("WEBGL-SHARED: нет Skia GPU-контекста для AHB-канваса");
        return Error::from_string_literal("WEBGL-SHARED: нет Skia GPU-контекста");
    }
    auto ahb = AndroidVulkan::HardwareBufferSurface::create(*device, backend_context, size, origin);
    if (ahb.is_error()) {
        warnln("WEBGL-SHARED: AHB-поверхность канваса не создалась ({})", ahb.error());
        return ahb.release_error();
    }
    auto ahb_surface = ahb.release_value();
    auto impl = make<Impl>(backend_context, ahb_surface->sk_surface_ptr(), nullptr);
    impl->ahb_surface = move(ahb_surface);
    impl->ahb_store = true;
    impl->present_on_flush = false;
    return adopt_impl(size, move(impl));
}

AndroidVulkan::HardwareBufferSurface* PaintingSurface::android_hardware_buffer_surface() const
{
#ifdef AK_OS_ANDROID
    if (impl().ahb_store)
        return &*impl().ahb_surface;
#endif
    return nullptr;
}
#endif

#ifdef AK_OS_MACOS
ErrorOr<NonnullRefPtr<PaintingSurface>> PaintingSurface::create_from_shared_image_buffer(SharedImageBuffer& shared_image_buffer, NonnullRefPtr<SkiaBackendContext> context, Origin origin)
{
    auto const& iosurface_handle = shared_image_buffer.iosurface_handle();
    bool extended_range = shared_image_buffer.pixel_range() == PixelRange::Extended;
    auto texture_format = extended_range ? MetalTextureFormat::RGBA16Float : MetalTextureFormat::BGRA8;
    auto metal_texture = context->metal_context().create_texture_from_iosurface(iosurface_handle, texture_format, 0);
    if (!metal_texture)
        return Error::from_string_literal("Unable to create a Metal texture from an IOSurface");
    IntSize const size { metal_texture->width(), metal_texture->height() };
    auto color_type = extended_range ? kRGBA_F16_SkColorType : kBGRA_8888_SkColorType;
    GrMtlTextureInfo mtl_info;
    mtl_info.fTexture = sk_ret_cfp(metal_texture->texture());
    auto backend_render_target = GrBackendRenderTargets::MakeMtl(metal_texture->width(), metal_texture->height(), mtl_info);
    auto surface = SkSurfaces::WrapBackendRenderTarget(context->sk_context(), backend_render_target, origin_to_sk_origin(origin), color_type, SkColorSpace::MakeSRGB(), nullptr);
    if (!surface)
        return Error::from_string_literal("Unable to use an IOSurface as a Skia render target");
    auto impl = make<Impl>(context, surface, nullptr, true);
    impl->pixel_range = shared_image_buffer.pixel_range();
    return adopt_impl(size, move(impl));
}
#endif

PixelRange PaintingSurface::pixel_range() const
{
    return impl().pixel_range;
}

void PaintingSurface::read_into_bitmap(Bitmap& bitmap, IntPoint source_position, ColorSpace const& color_space) const
{
    auto color_type = to_skia_color_type(bitmap.format());
    auto alpha_type = to_skia_alpha_type(bitmap.format(), bitmap.alpha_type());
    auto image_info = SkImageInfo::Make(bitmap.width(), bitmap.height(), color_type, alpha_type, skia_color_space_of_pixels(color_space));
    SkPixmap const pixmap(image_info, bitmap.begin(), bitmap.pitch());

    if (impl().holds_unpremultiplied_pixels) {
        // NB: The surface hands out its pixels as they are when asked for premultiplied ones in its own color space.
        //     Told that they are unpremultiplied, Skia converts them to what the bitmap asks for.
        if (bitmap.width() <= 0 || bitmap.height() <= 0)
            return;
        auto surface_pixels_info = impl().surface->imageInfo().makeWH(bitmap.width(), bitmap.height());
        auto surface_pixels = ByteBuffer::create_uninitialized(surface_pixels_info.computeMinByteSize());
        if (surface_pixels.is_error())
            return;
        SkPixmap const surface_pixmap(surface_pixels_info, surface_pixels.value().data(), surface_pixels_info.minRowBytes());
        if (!impl().surface->readPixels(surface_pixmap, source_position.x(), source_position.y()))
            return;
        SkPixmap const unpremultiplied_pixmap(surface_pixels_info.makeAlphaType(kUnpremul_SkAlphaType), surface_pixels.value().data(), surface_pixels_info.minRowBytes());
        unpremultiplied_pixmap.readPixels(pixmap);
        return;
    }

    auto surface_color_space = impl().surface->imageInfo().refColorSpace();
    if (SkColorSpace::Equals(surface_color_space.get(), image_info.colorSpace())) {
        impl().surface->readPixels(pixmap, source_position.x(), source_position.y());
        return;
    }

    // NB: Drawing clamps each premultiplied component to [0, 1], but not to the alpha, so a translucent color that a
    //     draw converted from a wider gamut can have more color than its alpha allows. The pixels are unpremultiplied
    //     in the color space of the surface first, and clamped to its gamut, which holds the color that they show, so
    //     that the conversion to the other color space starts from that. They are unpremultiplied to floats, which
    //     loses no precision before the conversion, a strip of rows at a time, so that a large readback needs no
    //     large buffer of floats.
    if (bitmap.width() <= 0 || bitmap.height() <= 0)
        return;
    static constexpr int max_strip_pixel_count = 1024 * 1024;
    auto strip_height = clamp(max_strip_pixel_count / bitmap.width(), 1, bitmap.height());
    auto strip_info = SkImageInfo::Make(bitmap.width(), strip_height, kRGBA_F32_SkColorType, kUnpremul_SkAlphaType, surface_color_space);
    auto strip_pixels = ByteBuffer::create_uninitialized(strip_info.computeMinByteSize());
    if (strip_pixels.is_error())
        return;
    for (int y = 0; y < bitmap.height(); y += strip_height) {
        auto rows = min(strip_height, bitmap.height() - y);
        SkPixmap const unpremultiplied_pixmap(strip_info.makeWH(bitmap.width(), rows), strip_pixels.value().data(), strip_info.minRowBytes());
        if (!impl().surface->readPixels(unpremultiplied_pixmap, source_position.x(), source_position.y() + y))
            return;
        auto components = Span<float> { reinterpret_cast<float*>(strip_pixels.value().data()), unpremultiplied_pixmap.computeByteSize() / sizeof(float) };
        for (auto& component : components)
            component = clamp(component, 0.0f, 1.0f);
        SkPixmap destination_rows;
        if (!pixmap.extractSubset(&destination_rows, SkIRect::MakeXYWH(0, y, bitmap.width(), rows)))
            return;
        unpremultiplied_pixmap.readPixels(destination_rows);
    }
}

void PaintingSurface::write_from_bitmap(Bitmap const& bitmap, IntPoint destination_position, ColorSpace const& color_space)
{
    auto color_type = to_skia_color_type(bitmap.format());
    auto alpha_type = to_skia_alpha_type(bitmap.format(), bitmap.alpha_type());
    auto image_info = SkImageInfo::Make(bitmap.width(), bitmap.height(), color_type, alpha_type, skia_color_space_of_pixels(color_space));
    SkPixmap const pixmap(image_info, bitmap.begin(), bitmap.pitch());
    impl().surface->writePixels(pixmap, destination_position.x(), destination_position.y());
}

template<>
sk_sp<SkImage> PaintingSurface::sk_image_snapshot() const;

void PaintingSurface::copy_from_surface(PaintingSurface& source)
{
    source.flush_gpu_work();

    // OPTIMIZATION: Pixels in memory are written straight into this surface, which for a surface on the GPU is one
    //               upload. A snapshot of them would copy them first, and the GPU would upload the copy into a texture
    //               of its own before drawing it here.
    SkPixmap source_pixels;
    if (source.size() == size() && source.impl().surface->peekPixels(&source_pixels)) {
        impl().surface->writePixels(source_pixels, 0, 0);
        return;
    }

    auto image = source.sk_image_snapshot<sk_sp<SkImage>>();
    if (!image)
        return;

    SkPaint paint;
    paint.setBlendMode(SkBlendMode::kSrc);
    canvas().drawImageRect(
        image.get(),
        SkRect::MakeIWH(image->width(), image->height()),
        SkRect::MakeIWH(size().width(), size().height()),
        SkSamplingOptions {},
        &paint,
        SkCanvas::kStrict_SrcRectConstraint);
}

IntSize PaintingSurface::size() const
{
    IntSize size;
    Compositor::RustFFI::compositor_painting_surface_size(this, &size);
    return size;
}

IntRect PaintingSurface::rect() const
{
    return { {}, size() };
}

SkCanvas& PaintingSurface::canvas() const
{
    return *impl().surface->getCanvas();
}

SkSurface& PaintingSurface::sk_surface() const
{
    return *impl().surface;
}

void PaintingSurface::notify_content_will_change()
{
    impl().surface->notifyContentWillChange(SkSurface::kDiscard_ContentChangeMode);
}

template<>
sk_sp<SkImage> PaintingSurface::sk_image_snapshot() const
{
    auto snapshot = impl().surface->makeImageSnapshot();
    if (!impl().holds_unpremultiplied_pixels || !snapshot)
        return snapshot;

    // OPTIMIZATION: Skia hands out the same snapshot until the content of the surface changes, so the premultiplied
    //               image made from it stays good for as long.
    auto& surface_impl = impl();
    if (!surface_impl.premultiplied_snapshot || surface_impl.premultiplied_snapshot_source_id != snapshot->uniqueID()) {
        surface_impl.premultiplied_snapshot = image_with_colors_multiplied_by_alpha(*snapshot, surface_impl.context);
        surface_impl.premultiplied_snapshot_source_id = snapshot->uniqueID();
    }
    return surface_impl.premultiplied_snapshot;
}

void PaintingSurface::set_holds_unpremultiplied_pixels()
{
    impl().holds_unpremultiplied_pixels = true;
}

RefPtr<SkiaBackendContext> PaintingSurface::skia_backend_context() const
{
    return impl().context;
}

bool PaintingSurface::wraps_shared_image() const
{
    return impl().wraps_shared_image;
}

void PaintingSurface::set_on_flush(Function<void(PaintingSurface&)> on_flush)
{
    impl().on_flush = move(on_flush);
}

void PaintingSurface::flush()
{
#ifdef AK_OS_ANDROID
    // D2: AHB-поверхность WebGL-канваса читается Skia-снимком и никогда не презентуется в swapchain.
    if (impl().ahb_store && !impl().present_on_flush)
        return;
    bool const is_ahb_store = impl().ahb_store;
    if (is_ahb_store || AndroidVulkan::shared_swapchain_surface() || AndroidVulkan::has_pending_swapchain_surface() || impl().on_flush) {
        if (AndroidVulkan::with_shared_swapchain_surface([this, is_ahb_store](AndroidVulkan::SwapchainSurface& shared) {
                auto const diag_t0 = DvfsTuning::diag_enabled() ? MonotonicTime::now() : MonotonicTime {};
                if (!shared.begin_frame())
                    return false;
                auto const diag_t1 = DvfsTuning::diag_enabled() ? MonotonicTime::now() : MonotonicTime {};
                long long diag_snapshot_microseconds = 0;
                long long diag_draw_microseconds = 0;
                MonotonicTime diag_draw_done { diag_t1 };
                if (g_video_only_frame_valid && g_video_only_frame_image) {
                    // PiP variant A: the PiP window shows only the video. The store holds the page at the
                    // frozen full-screen size, and its snapshot would crop to the top-left corner of the
                    // 480x270 window. Draw the last video-only frame letterboxed into the swapchain canvas
                    // on black instead. The frame is set by CompositorState::end_painting() and cleared on
                    // PiP exit (same process, composer main thread).
                    auto& canvas = shared.canvas();
                    canvas.clear(SK_ColorBLACK);
                    int swapchain_width = shared.size().width();
                    int swapchain_height = shared.size().height();
                    int image_width = g_video_only_frame_image->width();
                    int image_height = g_video_only_frame_image->height();
                    if (swapchain_width > 0 && swapchain_height > 0 && image_width > 0 && image_height > 0) {
                        float scale = min(static_cast<float>(swapchain_width) / static_cast<float>(image_width), static_cast<float>(swapchain_height) / static_cast<float>(image_height));
                        int draw_width = static_cast<int>(roundf(static_cast<float>(image_width) * scale));
                        int draw_height = static_cast<int>(roundf(static_cast<float>(image_height) * scale));
                        SkRect dst_rect = SkRect::MakeXYWH(static_cast<float>(swapchain_width - draw_width) / 2.f, static_cast<float>(swapchain_height - draw_height) / 2.f, static_cast<float>(draw_width), static_cast<float>(draw_height));
                        SkRect src_rect = SkRect::MakeIWH(image_width, image_height);
                        SkPaint paint;
                        paint.setAntiAlias(true);
                        canvas.drawImageRect(g_video_only_frame_image.get(), src_rect, dst_rect, SkSamplingOptions(), &paint, SkCanvas::kStrict_SrcRectConstraint);
                    }
                } else {
                    // Zero-copy path: when the store is AHB-backed the image already lives in the
                    // AHB-imported VkImage that Skia rendered into. makeImageSnapshot references that
                    // same VkImage (no CPU readback, no upload) and we draw it straight into the
                    // swapchain canvas. AHB-import happened at store creation (see AHB-STORE).
                    auto image = impl().surface->makeImageSnapshot();
                    if (!image)
                        return false;
                    auto const diag_t2 = DvfsTuning::diag_enabled() ? MonotonicTime::now() : MonotonicTime {};
                    shared.canvas().drawImage(image, 0, 0);
                    auto const diag_t3 = DvfsTuning::diag_enabled() ? MonotonicTime::now() : MonotonicTime {};
                    if (DvfsTuning::diag_enabled()) {
                        diag_snapshot_microseconds = (diag_t2 - diag_t1).to_microseconds();
                        diag_draw_microseconds = (diag_t3 - diag_t2).to_microseconds();
                        diag_draw_done = diag_t3;
                    }
                }
                shared.flush_and_present();
                if (DvfsTuning::diag_enabled()) {
                    auto const diag_t4 = MonotonicTime::now();
                    DvfsTuning::diag_flush((diag_t4 - diag_t0).to_microseconds(), (diag_t1 - diag_t0).to_microseconds(), diag_snapshot_microseconds, diag_draw_microseconds, (diag_t4 - diag_draw_done).to_microseconds());
                }
                static bool s_zero_copy_announced = false;
                if (is_ahb_store && !s_zero_copy_announced) {
                    s_zero_copy_announced = true;
                    warnln("zero-copy AHB active: кадр идёт из AHB-импортированного VkImage в swapchain без CPU-upload");
                }
                return true;
            }))
            return;
    }
#endif
    if (impl().on_flush)
        impl().on_flush(*this);
}
void PaintingSurface::flush_gpu_work()
{
    if (auto context = skia_backend_context())
        context->flush_and_submit(*this);
}

void PaintingSurface::flush_and_submit()
{
    if (auto context = skia_backend_context())
        context->flush_and_submit(*this);
    flush();
}

void PaintingSurface::flush_and_submit_async(Function<void()>&& did_finish)
{
    if (auto context = skia_backend_context())
        context->flush_and_submit_async(*this, move(did_finish));
    else
        did_finish();
    flush();
}

void PaintingSurface::ref() const
{
    Compositor::RustFFI::compositor_painting_surface_retain(this);
}

void PaintingSurface::unref() const
{
    Compositor::RustFFI::compositor_painting_surface_release(this);
}

}
