set(SOURCES
    AnimatedImage.cpp
    BackingStoreFactory.cpp
    BitmapExport.cpp
    Canvas2DCommandPlayer.cpp
    CanvasHost.cpp
    ColorSpaceSkia.cpp
    CompositorState.cpp
    ContextRasterTargets.cpp
    DisplayListRasterCache.cpp
    DrawnResources.cpp
    FontSkia.cpp
    GainMapSkia.cpp
    ConnectionFromClient.cpp
    ConnectionFromPresentation.cpp
    ConnectionFromWebContent.cpp
    OpenGLContext.cpp
    PaintingSurface.cpp
    PresentableSurface.cpp
    RenderClockConnection.cpp
    SkiaBackendContext.cpp
    SkiaPainter.cpp
    SkiaUtils.cpp
    VideoFrameHolds.cpp
    VideoFrameSkia.cpp
    VideoFrameView.cpp
    VideoPresentationClient.cpp
    VSyncScheduler.cpp
)

set(GENERATED_SOURCES
    CompositorControlClientEndpoint.h
    CompositorControlServerEndpoint.h
    CompositorPresentationClientEndpoint.h
    CompositorPresentationServerEndpoint.h
    CompositorWebContentClientEndpoint.h
    CompositorWebContentServerEndpoint.h
    RenderClockClientEndpoint.h
    RenderClockServerEndpoint.h
)

import_rust_crate(MANIFEST_PATH Rust/Cargo.toml CRATE_NAME compositor_core FEATURES allocator FFI_HEADER CompositorCoreRustFFI.h)
target_link_libraries(compositor_core INTERFACE LibCore LibGfx LibMediaCodecs)
# The copy of libgfx_rust in the archive calls HarfBuzz, which it leaves to its users to link.
target_link_libraries(compositor_core INTERFACE $<LINK_ONLY:harfbuzz>)
test_rust_crate(MANIFEST_PATH Rust/Cargo.toml CRATE_NAME compositor_core)

set(COMPOSITOR_LIB_TYPE STATIC)
if (ANDROID)
    list(APPEND SOURCES
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/CompositorService.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/LadybirdServiceBaseJNI.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/ALooperEventLoopImplementation.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/TimerExecutorService.cpp
        ChoreographerVSyncScheduler.cpp
    )
    set(COMPOSITOR_LIB_TYPE SHARED)
endif()

add_library(compositorservice ${COMPOSITOR_LIB_TYPE} ${SOURCES} ${GENERATED_SOURCES})
if (ENABLE_JS_JIT)
    # PRODUCT JIT defaults (round 13): WebGL shared AHB + fence ON by default; kill switches webgl-shared-off.flag / webgl-fence-off.flag.
    target_compile_definitions(compositorservice PRIVATE LADYBIRD_PROD_DEFAULTS=1)
endif()
ladybird_generated_sources(compositorservice)

add_executable(Compositor main.cpp)

if (LINUX)
    target_sources(Compositor PRIVATE SandboxLinux.cpp)
elseif (APPLE)
    target_sources(Compositor PRIVATE SandboxMacOS.cpp)
elseif (ANDROID)
    # Android: те же песочные заглушки нужны и статической/динамической lib compositorservice
    target_sources(compositorservice PRIVATE SandboxAndroid.cpp)
    target_sources(Compositor PRIVATE SandboxAndroid.cpp)
endif()

target_include_directories(compositorservice PRIVATE ${CMAKE_CURRENT_BINARY_DIR}/../..)
target_include_directories(compositorservice PRIVATE ${LADYBIRD_SOURCE_DIR}/Services/)

target_link_libraries(Compositor PRIVATE compositorservice LibCore LibGfx LibMain LibPlatformFeatures LibSandbox)
# ANGLE must precede Skia so macOS GLES symbols bind to ANGLE rather than the
# OpenGL framework pulled in by Skia.
if (ANDROID)
    # Include-пути ANGLE и каталог сгенерированных заголовков: GLFunctions.h включает
    # GLES2/gl2ext_angle.h, а CompositorCoreHost.h — CompositorCoreRustFFI.h.
    foreach(angle_target IN ITEMS unofficial::angle::libEGL unofficial::angle::libGLESv2)
        if (TARGET ${angle_target})
            target_include_directories(compositorservice PRIVATE $<TARGET_PROPERTY:${angle_target},INTERFACE_INCLUDE_DIRECTORIES>)
        endif()
    endforeach()
    add_dependencies(compositorservice compositor_core)

    # Vsync-планировщик на AChoreographer крутит собственный ALooper-поток (LibThreading::Thread).
    target_link_libraries(compositorservice PRIVATE LibThreading)

    # W^X seccomp-фильтр рисующего процесса: SandboxAndroid.cpp зовёт Sandbox::install_wx_filter().
    target_link_libraries(compositorservice PRIVATE LibSandbox)

    # GPU-путь на Vulkan: Skia Ganesh поверх собственного VkDevice и общий с ним аллокатор.
    # Флаг-файл внутри прототипа не даёт тратить GPU-время на обычном старте.
    target_sources(compositorservice PRIVATE SkiaVulkanTest.cpp SkiaVulkanMemoryAllocator.cpp
        AndroidHardwareBufferSurface.cpp WebGpuSpike.cpp WebGpuLayer.cpp)
    target_compile_definitions(compositorservice PRIVATE USE_VULKAN=1)
    target_include_directories(compositorservice PRIVATE "${VCPKG_INSTALLED_DIR}/${VCPKG_TARGET_TRIPLET}/include")
    target_link_libraries(compositorservice PRIVATE vulkan)

    # WebGPU: Rust wgpu 29 staticlib (libwgpu_poc.a), source in webgpu/poc-src/ (see its README);
    # C ABI in webgpu/wgpu_poc.h. Built and committed as a prebuilt; the Android build links it
    # as-is. The Q6 spike path (WebGpuSpike.cpp, webgpu-spike.flag) is dormant.
    target_include_directories(compositorservice PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/webgpu")
    target_link_libraries(compositorservice PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/webgpu/libwgpu_poc.a")

    # 0.2.5: ANGLE статически линкуется в compositorservice, и его egl*/gl* символы по имени совпадают с системными
    # libEGL/libGLESv2 (их тянет Skia). Экспортированные, они подменяли системные во всём процессе, и драйвер звал
    # ANGLE вместо себя (kleops9 e36cf6729). Прячем символы ANGLE-архивов.
    target_link_options(compositorservice PRIVATE LINKER:--exclude-libs,libEGL_angle.a:libGLESv2_angle.a)
    target_link_options(compositorservice PRIVATE "LINKER:--exclude-libs,ALL")
endif()

target_link_libraries(compositorservice PRIVATE LibCore LibFileSystem LibGfx LibImageDecoderClient LibIPC LibMediaCodecs LibCompositing compositor_core ${ANGLE_TARGETS} skia)

if ((LINUX OR BSD OR ANDROID) AND NOT BUILD_SHARED_LIBS)
    target_link_options(compositorservice INTERFACE LINKER:--allow-multiple-definition)
endif()

if (HAS_FONTCONFIG)
    target_link_libraries(compositorservice PRIVATE Fontconfig::Fontconfig)
    target_link_libraries(Compositor PRIVATE Fontconfig::Fontconfig)
endif()

if (HAS_DIRECTX)
    target_sources(compositorservice PRIVATE Direct3DCompletionFence.cpp)
endif()

if (HAS_VULKAN)
    target_sources(compositorservice PRIVATE SkiaVulkanMemoryAllocator.cpp)
    target_link_libraries(compositorservice PRIVATE Vulkan::Vulkan GPUOpen::VulkanMemoryAllocator)
endif()

if (USE_VULKAN_DMABUF_IMAGES)
    target_sources(compositorservice PRIVATE VideoFrameSkiaVulkan.cpp)
endif()

if (HAS_DIRECTX)
    target_sources(compositorservice PRIVATE VideoFrameSkiaDirect3D.cpp)
endif()

if (APPLE)
    target_sources(compositorservice PRIVATE MainDispatchQueue.mm VideoFrameSkia.mm)
    target_link_libraries(compositorservice PUBLIC "-framework AVFoundation" "-framework CoreGraphics" "-framework CoreMedia" "-framework CoreVideo" "-framework IOSurface" "-framework QuartzCore")
endif()

if (WIN32)
    target_link_libraries(compositorservice PRIVATE LibThreading dxgi)
    ladybird_windows_bin(Compositor CONSOLE)
endif()

set_target_properties(Compositor PROPERTIES OUTPUT_NAME ladybird-gpu)
ladybird_sign_helper_process(Compositor)

# Файл ALooperEventLoopImplementation.cpp использует thread_local со статическим объектом;
# в сервисных таргетах это ловится -Werror=exit-time-destructors.
set_source_files_properties(
    ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/ALooperEventLoopImplementation.cpp
    ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/TimerExecutorService.cpp
    PROPERTIES COMPILE_OPTIONS "-Wno-exit-time-destructors"
)
