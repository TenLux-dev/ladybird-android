/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Android-сервис Compositor: получает сокет управляющего соединения (как апстримный main.cpp),
// но без аргументов командной строки и без sandbox. GPU-бэкенд не поднимаем — рисуем в CPU.

#include "LadybirdServiceBase.h"
#include "DvfsTuning.h"
#include <dlfcn.h>
#include <AK/Time.h>
#include <jni.h>
#include <Compositor/ConnectionFromClient.h>
#include <Compositor/Sandbox.h>
#include <LibCore/EventLoop.h>
#include <Compositor/SkiaBackendContext.h>
#include <Compositor/AndroidHardwareBufferSurface.h>
#include <Compositor/SkiaVulkanTest.h>
#include <Compositor/WebGpuLayer.h>
#include <android/hardware_buffer_jni.h>
#include <android/native_window_jni.h>
#include <android/native_window.h>
#include <core/SkCanvas.h>
#include <core/SkSurface.h>
#include <gpu/ganesh/GrDirectContext.h>
#include <gpu/ganesh/GrTypes.h>
#include <core/SkPaint.h>
#include <core/SkRect.h>
#include <LibIPC/SingleServer.h>
#include <LibCore/File.h>
#include <LibFileSystem/FileSystem.h>
#include <LibSandbox/SandboxStats.h>

ErrorOr<int> service_main(int ipc_socket)
{
    DvfsTuning::apply_thread_role("comp-main");
    // Android: полноценная seccomp/Landlock-песочница Compositor пока не подключена. Как минимум запрещаем
    // W+X-маппинги: GPU-драйвер или рисующий процесс, попросивший такую память, получит EACCES, а не
    // неограниченный RWX. Аварийный выключатель для отладки на устройстве — files/sandbox-compositor-wx-off.flag.
    if (!FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/sandbox-compositor-wx-off.flag"sv)) {
        // 188: те же dev-флаги, что у helper'ов: sandbox-debug.flag — лог отказов, sandbox-count.flag — их подсчёт.
        if (FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/sandbox-debug.flag"sv))
            setenv("LADYBIRD_SANDBOX_DEBUG", "1", 1);
        if (FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/sandbox-count.flag"sv))
            setenv("LADYBIRD_SANDBOX_COUNT", "1", 1);
        if (auto result = Compositor::apply_sandbox(""sv, ""sv, ""sv); result.is_error())
            warnln("SANDBOX-WX: apply_sandbox failed: {}", result.error());
        else
            warnln("SANDBOX-WX: writable+executable memory refused");
    } else {
        // 188: фактическое состояние слота — фильтр выключен флагом.
        Sandbox::Stats::record_disabled(Sandbox::Stats::Profile::WxFilter);
    }

    auto& event_loop = Core::EventLoop::initialize_for_current_thread();

    // Прототип GPU-рендера (этап 2): запускается только по флаг-файлу, ошибки не фатальны.
    AndroidVulkan::run_skia_vulkan_test();

    // Этап 3: GPU-бэкенд для настоящего композитора (по флаг-файлу, иначе CPU).
    auto gpu_backend = AndroidVulkan::create_backend_context();

    // Маркер для UI: GPU-композитор реально работает. Без него zero-copy презентация
    // не имеет смысла — кадры идут через CPU-битмап, и UI должен рисовать его сам.
    {
        auto const marker_path = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/gpu-compositor-active.flag"sv;
        if (gpu_backend) {
            (void)Core::File::open(marker_path, Core::File::OpenMode::Write);
        } else {
            (void)FileSystem::remove(marker_path, FileSystem::RecursionMode::Disallowed);
        }
    }

    auto socket = TRY(Core::LocalSocket::adopt_fd(ipc_socket));
    auto transport = TRY(IPC::Transport::from_socket(move(socket)));
    auto client = IPC::new_client_connection<Compositor::ConnectionFromClient>(
        move(transport),
        move(gpu_backend),
        false);

    return event_loop.exec();
}

// Kotlin-класс CompositorService в конструкторе зовёт nativeInit(); реализация нужна,
// иначе dlopen проходит, а сервис падает с UnsatisfiedLinkError.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeInit(JNIEnv*, jobject);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeInit(JNIEnv*, jobject)
{
    // Всё нужное делает LadybirdServiceBase::initNativeCode по сообщению MSG_SET_RESOURCE_ROOT.
}



// LB213: ANativeWindow, запрошенный UI. Сам swapchain принадлежит кадровому потоку (см. AndroidVulkan).
static ANativeWindow* s_present_window = nullptr;

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeSetPresentSurface(JNIEnv* env, jobject, jobject surface, jfloat frame_rate);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeClearPresentSurface(JNIEnv*, jobject);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeShutdown(JNIEnv*, jobject);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeClearPresentSurface(JNIEnv*, jobject)
{
    // Surface пропал (например, SurfaceView уничтожен): презентовать больше некуда.
    if (s_present_window) {
        ANativeWindow_release(s_present_window);
        s_present_window = nullptr;
    }
    AndroidVulkan::request_swapchain_surface(nullptr);
    warnln("SWAPCHAIN: запрос остановить презентацию поставлен в очередь кадрового потока");
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeShutdown(JNIEnv*, jobject)
{
    AndroidVulkan::shutdown_shared_swapchain_surface();
    if (s_present_window) {
        ANativeWindow_release(s_present_window);
        s_present_window = nullptr;
    }
    AndroidVulkan::shutdown_vulkan_device();
    warnln("SWAPCHAIN: композитор завершил работу, Vulkan-устройство уничтожено");
}

static float s_native_frame_rate = 0.0f;

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeSetPresentSurface(JNIEnv* env, jobject, jobject surface, jfloat frame_rate)
{
    s_native_frame_rate = static_cast<float>(frame_rate);

    if (s_present_window) {
        ANativeWindow_release(s_present_window);
        s_present_window = nullptr;
    }
    if (!surface) {
        AndroidVulkan::request_swapchain_surface(nullptr);
        warnln("SWAPCHAIN: Surface сброшен");
        return JNI_FALSE;
    }
    s_present_window = ANativeWindow_fromSurface(env, surface);
    if (!s_present_window) {
        warnln("SWAPCHAIN: ANativeWindow_fromSurface вернул null");
        return JNI_FALSE;
    }
    if (!AndroidVulkan::shared_device()) {
        warnln("SWAPCHAIN: общего Vulkan-устройства нет");
        ANativeWindow_release(s_present_window);
        s_present_window = nullptr;
        return JNI_FALSE;
    }

    // Эксперимент «120 Гц первым патчем»: просим SurfaceFlinger держать окно презентации на
    // частоте дисплея (Moto G60s — 120 Гц). Переключатели компиляции:
    //   H120_NATIVE_FRAME_RATE_HZ  — 0 → не запрашивать частоту (fallback 120);
    //   H120_NATIVE_FRAME_RATE_MODE — ANATIVEWINDOW_FRAME_RATE_COMPATIBILITY_FIXED_SOURCE (жёстко) или _COMPATIBILITY.
    // Значение из UI (передаётся JNI-параметром, см. CompositorService.kt) приоритетнее define.
#if !defined(H120_NATIVE_FRAME_RATE_HZ)
#    define H120_NATIVE_FRAME_RATE_HZ 120
#endif
#if !defined(H120_NATIVE_FRAME_RATE_MODE)
#    define H120_NATIVE_FRAME_RATE_MODE ANATIVEWINDOW_FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
#endif
#if H120_NATIVE_FRAME_RATE_HZ > 0
    {
        float const rate = DvfsTuning::frame_rate_override() > 0.0f
            ? DvfsTuning::frame_rate_override()
            : (s_native_frame_rate > 0.0f ? s_native_frame_rate : static_cast<float>(H120_NATIVE_FRAME_RATE_HZ));
        warnln("DVFS-FRAMERATE: запрошено {} Гц (флаг={}, ui={})", (double)rate, (double)DvfsTuning::frame_rate_override(), (double)s_native_frame_rate);
        // ANativeWindow_setFrameRate появился в API 31; minSdk ниже, поэтому зовём через dlsym (на API<31 просто пропускаем).
        using SetFrameRateFn = void (*)(ANativeWindow*, float, int8_t);
        auto set_frame_rate = reinterpret_cast<SetFrameRateFn>(dlsym(dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL), "ANativeWindow_setFrameRate"));
        if (set_frame_rate) {
            set_frame_rate(s_present_window, rate, H120_NATIVE_FRAME_RATE_MODE);
            warnln("SWAPCHAIN: запрошена частота окна {} Гц (mode {})", (double)rate, static_cast<int>(H120_NATIVE_FRAME_RATE_MODE));
        } else {
            warnln("SWAPCHAIN: ANativeWindow_setFrameRate недоступен на этой версии Android");
        }
    }
#endif
    // LB213: не создаём/не уничтожаем swapchain и SkSurface здесь, на JNI-потоке.
    // Кадровый поток сам уничтожит старый swapchain (освободив native_window_api_connect)
    // и создаст новый на этом же ANativeWindow в with_shared_swapchain_surface().
    ANativeWindow_acquire(s_present_window);
    AndroidVulkan::request_swapchain_surface(s_present_window);
    warnln("SWAPCHAIN: композитор готов презентовать в Surface из UI (замена в очереди кадрового потока)");
    return JNI_TRUE;
}


// WebGPU Q6 A0: zero-copy WebGPU-слой. UI создаёт отдельный SurfaceView (webgpu-layer.flag) и
// присылает его Surface; здесь запускаем поток-презентер WebGpuLayer (wgpu 29 -> Skia на
// wgpu-VkDevice -> VkSwapchainKHR на wgpu-VkDevice -> vkQueuePresentKHR; без AHB/CPU-копий).
extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeSetWebGpuSurface(JNIEnv* env, jobject, jobject surface);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeClearWebGpuSurface(JNIEnv*, jobject);

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeSetWebGpuSurface(JNIEnv* env, jobject, jobject surface)
{
    if (!surface) {
        warnln("WGPU_ZC_LAYER: surface не передан");
        return JNI_FALSE;
    }
    ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
    if (!window) {
        warnln("WGPU_ZC_LAYER: ANativeWindow_fromSurface вернул null");
        return JNI_FALSE;
    }
    // start_webgpu_layer забирает владение одной ссылкой ANativeWindow (release при остановке).
    bool const ok = AndroidVulkan::start_webgpu_layer(window);
    warnln("WGPU_ZC_LAYER: zero-copy слой запущен, ok={}", ok);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeClearWebGpuSurface(JNIEnv*, jobject)
{
    AndroidVulkan::stop_webgpu_layer();
    warnln("WGPU_ZC_LAYER: zero-copy слой остановлен");
}

// I5: per-canvas layout of the union layer surface (4 ints per canvas: x, y, w, h in surface pixels).
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeSetWebGpuLayout(JNIEnv* env, jobject, jintArray rects);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativeSetWebGpuLayout(JNIEnv* env, jobject, jintArray rects)
{
    if (!rects) {
        AndroidVulkan::webgpu_layer_set_layout(nullptr, 0);
        return;
    }
    jsize const len = env->GetArrayLength(rects);
    if (len <= 0 || (len % 4) != 0) {
        AndroidVulkan::webgpu_layer_set_layout(nullptr, 0);
        return;
    }
    jint* elems = env->GetIntArrayElements(rects, nullptr);
    if (elems) {
        AndroidVulkan::webgpu_layer_set_layout(reinterpret_cast<int32_t const*>(elems), static_cast<size_t>(len) / 4);
        env->ReleaseIntArrayElements(rects, elems, JNI_ABORT);
    }
}

// Zero-copy: рисуем в HardwareBuffer, который создал UI-процесс (fd переносится через Binder).
extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativePaintIntoHardwareBuffer(JNIEnv* env, jobject, jobject hardware_buffer);

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_CompositorService_nativePaintIntoHardwareBuffer(JNIEnv* env, jobject, jobject hardware_buffer)
{
    if (!hardware_buffer) {
        warnln("AHB-SHARE: буфер не передан");
        return JNI_FALSE;
    }
    auto* buffer = AHardwareBuffer_fromHardwareBuffer(env, hardware_buffer);
    if (!buffer) {
        warnln("AHB-SHARE: AHardwareBuffer_fromHardwareBuffer вернул null");
        return JNI_FALSE;
    }
    auto* device = AndroidVulkan::shared_device();
    if (!device) {
        warnln("AHB-SHARE: нет Vulkan-устройства");
        return JNI_FALSE;
    }
    auto backend = device->create_skia_backend();
    if (!backend) {
        warnln("AHB-SHARE: нет Skia-бэкенда");
        return JNI_FALSE;
    }
    AHardwareBuffer_Desc description {};
    AHardwareBuffer_describe(buffer, &description);
    auto surface = AndroidVulkan::HardwareBufferSurface::create_with_external_buffer(*device, backend, Gfx::IntSize { static_cast<int>(description.width), static_cast<int>(description.height) }, buffer);
    if (surface.is_error()) {
        warnln("AHB-SHARE: не удалось обернуть буфер");
        return JNI_FALSE;
    }
    auto& canvas = surface.value()->canvas();
    canvas.clear(SK_ColorBLACK);
    SkPaint paint;
    paint.setColor(SkColorSetARGB(255, 200, 100, 50));
    canvas.drawRect(SkRect::MakeXYWH(16, 16, 224, 224), paint);
    surface.value()->flush_and_wait();
    warnln("AHB-SHARE: нарисовано в буфер UI-процесса");
    return JNI_TRUE;
}
