set(SOURCES
    ConnectionFromClient.cpp
    DevToolsDebugger.cpp
    DevToolsIndexedDB.cpp
    PageClient.cpp
    PageHost.cpp
    TestConnection.cpp
    WebContentCompositorHost.cpp
    WebDriverBiDi.cpp
    WebDriverConnection.cpp
    WebUIConnection.cpp
    Worker/ConnectionFromClient.cpp
    Worker/DedicatedWorkerThreadLink.cpp
    Worker/PageHost.cpp
    Worker/ServiceWorkerFetchConnection.cpp
    Worker/ServiceWorkerResponseBodySource.cpp
    Worker/ServiceWorkerHost.cpp
    Worker/WebWorkerCompositorHost.cpp
    Worker/WorkerHost.cpp
    Worker/WorkerThread.cpp
)

if (ANDROID)
    add_library(webcontentservice SHARED
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/WebContentService.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/WebContentServiceJNI.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/LadybirdServiceBaseJNI.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/ALooperEventLoopImplementation.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/TimerExecutorService.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/JNIHelpers.cpp
        ${LADYBIRD_SOURCE_DIR}/Services/RendererSandboxAndroid.cpp
        ${SOURCES}
    )
    target_link_libraries(webcontentservice PRIVATE android LibWebView)
    # 0.3: seccomp-фильтр renderer-а для Android (RendererSandboxAndroid.cpp + LibSandbox/Seccomp.cpp).
    target_link_libraries(webcontentservice PRIVATE LibSandbox)
    # Android: картинки декодируются в самом процессе страницы (см. WebContentService.cpp),
    # поэтому сервису нужны декодеры LibGfx. Это отклонение от апстрима живёт только здесь.
    # Android: диагностика в WebContentService.cpp сама зовёт mi_process_info() из mimalloc;
    # в shared-сборке статическая копия mimalloc внутри LibCore больше не видна снаружи.
    target_link_libraries(webcontentservice PRIVATE LibImageDecoders mimalloc)
    target_link_options(webcontentservice PRIVATE "LINKER:--exclude-libs,ALL")
else()
    add_library(webcontentservice STATIC ${SOURCES})
    set_target_properties(webcontentservice PROPERTIES AUTOMOC OFF AUTORCC OFF AUTOUIC OFF)

endif()

target_include_directories(webcontentservice PUBLIC $<BUILD_INTERFACE:${CMAKE_CURRENT_BINARY_DIR}/../..>)
target_include_directories(webcontentservice PUBLIC $<BUILD_INTERFACE:${LADYBIRD_SOURCE_DIR}>)
target_include_directories(webcontentservice PUBLIC $<BUILD_INTERFACE:${LADYBIRD_SOURCE_DIR}/Services/>)

target_link_libraries(webcontentservice PUBLIC LibCompositing LibCore LibCrypto LibDevTools LibFileSystem LibGfx LibHTTP LibIPC LibJS LibMain LibAudio LibCamera LibMediaCodecs LibWeb LibRequests LibImageDecoderClient LibGC LibThreading LibUnicode LibURL)
target_link_libraries(webcontentservice PRIVATE OpenSSL::Crypto OpenSSL::SSL)
if (ENABLE_JS_JIT)
    # PRODUCT JIT defaults (round 13): product JIT build has the recommended GC/alloc/WebGL set ON by default.
    target_compile_definitions(webcontentservice PRIVATE LADYBIRD_PROD_DEFAULTS=1)
endif()
target_compile_options(webcontentservice PRIVATE $<$<COMPILE_LANG_AND_ID:CXX,Clang,AppleClang>:-Wexit-time-destructors>)

add_executable(WebContent main.cpp)

if (LINUX)
    target_sources(WebContent PRIVATE ../RendererSandboxLinux.cpp)
elseif (APPLE)
    target_sources(WebContent PRIVATE ../RendererSandboxMacOS.cpp)
elseif (WIN32)
    target_sources(WebContent PRIVATE ../RendererSandboxWindows.cpp)
elseif (ANDROID)
    # Android: песочница renderer-а no-op (см. RendererSandboxAndroid.cpp). // Android:
    target_sources(WebContent PRIVATE ../RendererSandboxAndroid.cpp)
endif()

target_link_libraries(WebContent PRIVATE webcontentservice LibSandbox LibURL)
target_compile_options(WebContent PRIVATE $<$<COMPILE_LANG_AND_ID:CXX,Clang,AppleClang>:-Wexit-time-destructors>)

if(WIN32)
    ladybird_windows_bin(WebContent CONSOLE)
endif()


target_sources(webcontentservice PUBLIC FILE_SET server TYPE HEADERS
    BASE_DIRS ${LADYBIRD_SOURCE_DIR}/Services
    FILES ConnectionFromClient.h
          DevToolsDebugger.h
          DevToolsIndexedDB.h
          Forward.h
          PageHost.h
          WebContentCompositorHost.h
          WebDriverConnection.h
)

set_target_properties(WebContent PROPERTIES OUTPUT_NAME ladybird-render)
ladybird_sign_helper_process(WebContent ALLOW_JIT)

if (ANDROID AND TARGET webcontentservice)
    set_target_properties(webcontentservice PROPERTIES CXX_VISIBILITY_PRESET default VISIBILITY_INLINES_HIDDEN OFF)
endif()

# Файл ALooperEventLoopImplementation.cpp использует thread_local со статическим объектом;
# в сервисных таргетах это ловится -Werror=exit-time-destructors.
set_source_files_properties(
    ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/ALooperEventLoopImplementation.cpp
    ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/TimerExecutorService.cpp
    PROPERTIES COMPILE_OPTIONS "-Wno-exit-time-destructors"
)
