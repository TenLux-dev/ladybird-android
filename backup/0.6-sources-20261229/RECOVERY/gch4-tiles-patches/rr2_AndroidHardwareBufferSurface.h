/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Переиспользуемая обёртка над AHardwareBuffer для GPU-пути Android-порта:
// аллокация буфера, импорт в Vulkan, Skia-поверхность и дешёвая презентация
// через AHardwareBuffer_lock + копирование (Skia readPixels на Mali стоит 22-26 мс
// на кадр против ~4 мс у lock+memcpy).

#pragma once

#include <AK/Platform.h>

#include <AK/Error.h>
#include <AK/Noncopyable.h>
#include <AK/NonnullOwnPtr.h>
#include <AK/OwnPtr.h>
#include <AK/RefPtr.h>
#include <AK/Vector.h>
#include <LibGfx/Size.h>
#include <Compositor/PaintingSurface.h>
#include <Compositor/SkiaBackendContext.h>

#ifdef AK_OS_ANDROID

#    define VK_USE_PLATFORM_ANDROID_KHR 1
#    include <android/hardware_buffer.h>
#    include <core/SkRefCnt.h>
#    include <vulkan/vulkan.h>

class SkCanvas;
class SkSurface;
struct ANativeWindow;

namespace AndroidVulkan {

// Одно Vulkan-устройство с очередью. Владеет VkInstance/VkDevice, пока не отдаст
// их Skia-бэкенду (тогда уничтожать их будет она).
class Device {
public:
    AK_ALLOC_WITH_KMALLOC;

    AK_MAKE_NONCOPYABLE(Device);
    AK_MAKE_NONMOVABLE(Device);

public:
    static ErrorOr<NonnullOwnPtr<Device>> create();
    ~Device();

    VkInstance instance() const { return m_instance; }
    VkPhysicalDevice physical_device() const { return m_physical_device; }
    VkDevice device() const { return m_device; }
    VkQueue queue() const { return m_queue; }
    uint32_t graphics_queue_family() const { return m_graphics_queue_family; }
    Vector<char const*> const& enabled_extensions() const { return m_enabled_extensions; }
    PFN_vkGetDeviceProcAddr get_device_proc() const { return m_get_device_proc; }

    RefPtr<Gfx::SkiaBackendContext> create_skia_backend();

private:
    Device() = default;

    VkInstance m_instance { VK_NULL_HANDLE };
    VkPhysicalDevice m_physical_device { VK_NULL_HANDLE };
    VkDevice m_device { VK_NULL_HANDLE };
    VkQueue m_queue { VK_NULL_HANDLE };
    uint32_t m_graphics_queue_family { 0 };
    Vector<char const*> m_enabled_extensions;
    PFN_vkGetInstanceProcAddr m_get_instance_proc { nullptr };
    PFN_vkGetDeviceProcAddr m_get_device_proc { nullptr };
    PFN_vkDestroyInstance m_destroy_instance { nullptr };
    PFN_vkDestroyDevice m_destroy_device { nullptr };
    bool m_ownership_transferred { false };
    RefPtr<Gfx::SkiaBackendContext> m_skia_backend;
};

// AHardwareBuffer + импортированный VkImage + Skia-поверхность поверх него.
class HardwareBufferSurface {
public:
    AK_ALLOC_WITH_KMALLOC;

    AK_MAKE_NONCOPYABLE(HardwareBufferSurface);
    AK_MAKE_NONMOVABLE(HardwareBufferSurface);

public:
    // origin: TopLeft для main-frame AHB-стора (Skia сама рисует и презентует), BottomLeft для WebGL-канваса
    // (в AHB рисует ANGLE/GL, у которого origin снизу-слева).
    static ErrorOr<NonnullOwnPtr<HardwareBufferSurface>> create(Device&, RefPtr<Gfx::SkiaBackendContext>, Gfx::IntSize, Gfx::PaintingSurface::Origin = Gfx::PaintingSurface::Origin::TopLeft);
    // Обёртка буфера, созданного в другом процессе (UI): владение остаётся у вызывающего.
    static ErrorOr<NonnullOwnPtr<HardwareBufferSurface>> create_with_external_buffer(Device&, RefPtr<Gfx::SkiaBackendContext>, Gfx::IntSize, AHardwareBuffer*, Gfx::PaintingSurface::Origin = Gfx::PaintingSurface::Origin::TopLeft);
    ~HardwareBufferSurface();

    SkCanvas& canvas();
    Gfx::IntSize size() const { return m_size; }
    AHardwareBuffer* hardware_buffer() const { return m_buffer; }

    // Отправляет накопленные Skia-операции на GPU и дожидается исполнения.
    void flush_and_wait();

    // Дешёвая презентация: lock буфера и построчная копия в Bitmap (RGBA -> BGRA-битмап).
    ErrorOr<void> copy_into_bitmap(Gfx::Bitmap& destination);
    // То же, но с обменом каналов R/B (буфер RGBA, битмап BGRA8888).
    ErrorOr<void> copy_into_bitmap_bgra(Gfx::Bitmap& destination);

    // Skia-поверхность этого буфера (владелец — модуль, не переносится).
    SkSurface& sk_surface();
    sk_sp<SkSurface> sk_surface_ptr() const;

private:
    HardwareBufferSurface() = default;

    static ErrorOr<NonnullOwnPtr<HardwareBufferSurface>> create_impl(Device&, RefPtr<Gfx::SkiaBackendContext>, Gfx::IntSize, AHardwareBuffer* external_buffer, Gfx::PaintingSurface::Origin);

    RefPtr<Gfx::SkiaBackendContext> m_backend_context;
    sk_sp<SkSurface> m_surface;
    AHardwareBuffer* m_buffer { nullptr };
    VkImage m_image { VK_NULL_HANDLE };
    VkDeviceMemory m_memory { VK_NULL_HANDLE };
    VkCommandPool m_command_pool { VK_NULL_HANDLE };
    VkDevice m_device { VK_NULL_HANDLE };
    VkQueue m_queue { VK_NULL_HANDLE };
    PFN_vkDestroyImage m_destroy_image { nullptr };
    PFN_vkFreeMemory m_free_memory { nullptr };
    PFN_vkDestroyCommandPool m_destroy_command_pool { nullptr };
    PFN_vkQueueWaitIdle m_queue_wait_idle { nullptr };
    Gfx::IntSize m_size;
    bool m_owns_buffer { true };
};

// D2 fence v2: импорт native fence fd (из eglDupNativeFenceFDANDROID) в VkSemaphore на общем Vulkan-устройстве
// (VK_KHR_external_semaphore_fd + VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT). При неудаче возвращает
// VK_NULL_HANDLE (fd закрывается внутри); при успехе fd переходит во владение Vulkan.
VkSemaphore import_native_fence_fd(int fd);
void destroy_native_fence_semaphore(VkSemaphore semaphore);
bool native_fence_semaphore_supported();

// Общее Vulkan-устройство для GPU-пути (создаётся лениво, nullptr при неудаче).
Device* shared_device();
// Уничтожает общее Vulkan-устройство (вызывать при завершении процесса-сервиса).
void shutdown_vulkan_device();

// Презентация кадров прямо в Surface (VkSurfaceKHR + swapchain), без readback в CPU.
class Swapchain {
    AK_MAKE_NONCOPYABLE(Swapchain);
    AK_MAKE_NONMOVABLE(Swapchain);
    AK_ALLOC_WITH_KMALLOC;

public:
    static ErrorOr<NonnullOwnPtr<Swapchain>> create(Device&, ANativeWindow*);
    ~Swapchain();

    VkFormat format() const { return m_format; }
    VkExtent2D extent() const { return m_extent; }
    Vector<VkImage> const& images() const { return m_images; }

    // Забирает следующее изображение и презентует его в Surface.
    ErrorOr<VkImage> acquire_next_image();
    ErrorOr<void> present(bool wait_for_frame_semaphore = true);
    // 5b-3 diagnostics: waitgpu-trace.flag / perf-stats.flag — логировать длительность present.
    bool diag_trace_present() const { return m_diag_trace_present; }
    bool diag_gpu_sync() const { return m_diag_gpu_sync; }

    // Семафор, который очередь рисования поднимает, когда кадр дописан: очередь презентации ждёт его, поэтому
    // swapchain не может показать недорисованное изображение.
    VkSemaphore render_semaphore() const { return m_render_semaphore; }

    // Ждёт, пока GPU закончит все команды: нужно перед разрушением изображений, иначе
    // Mali ещё рисует по ним, а мы уже освобождаем (SIGSEGV в драйвере).
    void wait_idle();

    // Skia-поверхность текущего изображения: создаётся один раз на изображение и живёт
    // до уничтожения swapchain (иначе разрушение обёртки между кадрами роняет Skia).
    SkSurface* surface_for_current_image(RefPtr<Gfx::SkiaBackendContext> const&);
    // Зарегистрировать Skia-поверхность для изображения (создаётся один раз и живёт долго).
    void register_image_surface(size_t index, sk_sp<SkSurface> surface);

    // 5b-3 diagnostics (читаются из файлов-флагов при создании swapchain).
    bool m_diag_no_wait_semaphore { false };
    bool m_diag_trace_present { false };
    bool m_diag_gpu_sync { false };

private:
    Swapchain() = default;

    VkDevice m_device { VK_NULL_HANDLE };
    VkSurfaceKHR m_surface { VK_NULL_HANDLE };
    VkSwapchainKHR m_swapchain { VK_NULL_HANDLE };
    VkFormat m_format { VK_FORMAT_UNDEFINED };
    VkExtent2D m_extent {};
    Vector<VkImage> m_images;
    uint32_t m_current_image_index { 0 };
    Vector<sk_sp<SkSurface>> m_image_surfaces;
    PFN_vkDestroySurfaceKHR m_destroy_surface { nullptr };
    PFN_vkDestroySwapchainKHR m_destroy_swapchain { nullptr };
    PFN_vkAcquireNextImageKHR m_acquire_next_image { nullptr };
    PFN_vkQueuePresentKHR m_queue_present { nullptr };
    VkQueue m_queue { VK_NULL_HANDLE };
    PFN_vkGetDeviceProcAddr m_get_device_proc { nullptr };
    PFN_vkDeviceWaitIdle m_device_wait_idle { nullptr };
    PFN_vkCreateSemaphore m_create_semaphore { nullptr };
    PFN_vkDestroySemaphore m_destroy_semaphore { nullptr };
    VkSemaphore m_render_semaphore { VK_NULL_HANDLE };
    VkInstance m_instance { VK_NULL_HANDLE };
};

// Рисует тестовый кадр прямо в swapchain-изображение и презентует в Surface.
// Проверяет путь zero-copy презентации внутри процесса композитора.
bool render_swapchain_test_frame(Swapchain&);

// Поверхность, которая рисует прямо в swapchain-изображение и презентует его.
// Все Skia-обёртки создаются заранее и живут до уничтожения поверхности: разрушение обёрток
// на ходу роняло Skia (SIGSEGV / pure virtual function called).
class SwapchainSurface {
    AK_MAKE_NONCOPYABLE(SwapchainSurface);
    AK_MAKE_NONMOVABLE(SwapchainSurface);
    AK_ALLOC_WITH_KMALLOC;

public:
    static ErrorOr<NonnullOwnPtr<SwapchainSurface>> create(Swapchain&, RefPtr<Gfx::SkiaBackendContext>);
    ~SwapchainSurface();

    // Останавливает GPU и дожимает Skia, пока контекст и swapchain живы. Зовётся перед
    // уничтожением поверхности и перед заменой общей поверхности.
    void quiesce();

    Gfx::IntSize size();
    // Забирает следующее изображение swapchain; вызывать перед canvas().
    bool begin_frame();
    SkCanvas& canvas();
    void flush_and_present();

private:
    SwapchainSurface() = default;

    Swapchain* m_swapchain { nullptr };
    RefPtr<Gfx::SkiaBackendContext> m_backend;
    SkSurface* m_current_surface { nullptr };
    // 5b-3 opt: raster-scale — уменьшенная Skia-поверхность для кадров во время скролла
    // (raster-scale.flag=0.5|0.67|0.75), апскейл на полный кадр при презентации.
    sk_sp<SkSurface> m_scaled_surface;
    int m_scaled_width { 0 };
    int m_scaled_height { 0 };
    bool m_use_scaled_surface { false };
    float m_current_raster_scale { 1.0f };
    bool m_has_presented { false };
    bool m_last_frame_scaled { false };
    // 5b-3 partial: scroll-shift (флаг scroll-shift.flag) — история кадра, прошлый сдвиг, остаток округления.
    sk_sp<SkSurface> m_history_surface;
    int m_history_width { 0 };
    int m_history_height { 0 };
    bool m_history_valid { false };
    float m_history_scale { 1.0f };
    long long m_last_painted_offset_um { -9223372036854775807LL };
    long long m_last_shift_um { 0 };
    long long m_scroll_residual_um { 0 };
    bool m_has_shift_time { false };
    MonotonicTime m_last_shift_time {};
    bool m_shift_active { false };
    int m_shift_px { 0 };
    // 5c: Rust-презентер уже публиковал фактический viewport offset (переходим с UI-дельты на него).
    bool m_rust_scroll_seen { false };
    MonotonicTime m_last_presented {};
};

// 5b-3 opt: adaptive cadence (adaptive-cadence.flag[=N ms]) — при тяжёлом кадре (>N мс, дефолт 12)
// пропускать каждый 2-й vsync (держать ~60 Гц, не копить очередь). Возвращает true = пропустить тик.
bool adaptive_cadence_should_skip();

// 5b-3 raster-auto: UI (:Compositor через JNI) сообщает «идёт скролл/флинг» — дедлайн активности
// ~180 мс; пока активен — raster-scale (0.75 по умолчанию), после — full-res (settle-кадр).
void set_raster_scroll_active();

// 5b-3 raster: настройка «Плавная прокрутка» (UI, дефолт ON; выкл → full-res). JNI из :Compositor.
void set_raster_smooth_scroll_enabled(bool enabled);

// 5b-3 partial: абсолютная позиция скролла (device px, из UI) для scroll-shift; и гуттер скроллбара.
void set_raster_scroll_offset(float offset_px);
void note_scrollbar_gutter(float x_logical, float width_logical, float opacity);

// LB213: замена поверхности презентации. JNI только ставит запрос в очередь; старый
// swapchain уничтожается, а новый создаётся на кадровом потоке в with_shared_swapchain_surface().
// request забирает одну ссылку ANativeWindow (вызывающий должен сделать ANativeWindow_acquire).
void request_swapchain_surface(ANativeWindow* window);
bool has_pending_swapchain_surface();
SwapchainSurface* shared_swapchain_surface();

// Только для onDestroy сервиса: кадровый поток уже остановлен/останавливается процессом.
void shutdown_shared_swapchain_surface();

// Выполняет `job` с общей поверхностью под тем же замком, под которым её заменяют:
// кадр не может презентоваться в поверхность, которую в этот момент уничтожают.
bool with_shared_swapchain_surface(Function<bool(SwapchainSurface&)> const& job);

// HUD-148: наблюдатель за секундными окнами PresentStats (тег LBSwap). Композитор зовёт его
// на своём главном потоке в момент записи окна в лог — с тем же fps, что уходит в logcat,
// и накопленным count. UI получает эти значения по IPC и отдаёт странице в HUD.
using PresentStatsObserver = Function<void(double fps, u64 count)>;
void set_present_stats_observer(PresentStatsObserver);

// Смоук-тест модуля: рисует 30 кадров, забирает кадр через lock+memcpy, логирует тайминги.
bool run_hardware_buffer_surface_smoke_test();

}

#endif
