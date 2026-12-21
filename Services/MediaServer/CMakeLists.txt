import_rust_crate(MANIFEST_PATH Rust/Cargo.toml CRATE_NAME mediaserver_service FEATURES allocator)
# The crate calls into the C++ decoders, event loop and transports through their C interfaces.
target_link_libraries(mediaserver_service INTERFACE LibCore LibIPC LibMediaCodecs)
if (APPLE)
    # The AudioToolbox decoder calls the framework directly.
    target_link_libraries(mediaserver_service INTERFACE "-framework AudioToolbox")
endif()
test_rust_crate(MANIFEST_PATH Rust/Cargo.toml CRATE_NAME mediaserver_service
    ENVIRONMENT "LADYBIRD_BUILD_DIRECTORY=${CMAKE_BINARY_DIR}" "LADYBIRD_LIBRARY_DIRECTORY=$<TARGET_LINKER_FILE_DIR:LibMediaCodecs>"
        "LADYBIRD_LINKS_AK=1")
# The unit tests call into the C++ decoders, and so link what the executable does.
add_dependencies(mediaserver_service-test LibCore LibIPC LibMediaCodecs)
if (TARGET LibAudioTestSupport)
    add_dependencies(mediaserver_service-test LibAudioTestSupport)
endif()


if (ANDROID)
    # Android: сервис живёт внутри APK как отдельная .so (см. MediaServerService.kt). JNI-обвязка и Android-цикл
    # событий — наши; сам сервис теперь Rust-крейт mediaserver_service, его и линкуем (как в RequestServer).
    # MediaServerService.cpp вызывает Rust-entry android_media_server_initialize/attach_controller (grace 15s).
    add_library(mediaserverservice SHARED
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/MediaServerService.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/LadybirdServiceBaseJNI.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/ALooperEventLoopImplementation.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/TimerExecutorService.cpp
    )
    ladybird_generated_sources(mediaserverservice)
    target_include_directories(mediaserverservice PRIVATE ${CMAKE_CURRENT_BINARY_DIR}/../..)
    target_include_directories(mediaserverservice PRIVATE ${LADYBIRD_SOURCE_DIR}/Services/)
    # LibWebView нужен для s_ladybird_resource_root, android — для ALooper_*.
    # mediandk: NDK MediaCodec (AMediaCodec_*/AMediaFormat_*) живёт в Rust-крейте libmediadecoders_rust; статическая
    # библиотека не пробрасывает native-зависимость, поэтому линкуем её в конечную SHARED-библиотеку явно.
    target_link_libraries(mediaserverservice PUBLIC mediaserver_service LibAudio LibCore LibFileSystem LibGfx LibIPC LibMediaCodecs LibPlatformFeatures LibThreading LibWebView LibMain android mediandk)
    target_link_options(mediaserverservice PRIVATE "LINKER:--exclude-libs,ALL")
    # Android: сервис сам ставит W^X seccomp-фильтр (MediaServerService.cpp -> LibSandbox::install_wx_filter).
    target_link_libraries(mediaserverservice PRIVATE LibSandbox)
endif()
add_executable(MediaServer main.cpp)

if (LINUX)
    target_sources(MediaServer PRIVATE SandboxLinux.cpp)
elseif (APPLE)
    target_sources(MediaServer PRIVATE SandboxMacOS.cpp)
elseif (ANDROID)
    # Android: песочница процесса не применяется (no-op, см. SandboxAndroid.cpp). // Android:
    target_sources(MediaServer PRIVATE SandboxAndroid.cpp)
endif()

target_include_directories(MediaServer PRIVATE ${LADYBIRD_SOURCE_DIR}/Services/)

target_link_libraries(MediaServer PRIVATE mediaserver_service LibCore LibMain LibMediaCodecs LibPlatformFeatures LibSandbox)
if (ANDROID)
    # Android collects every executable in the build; this one pulls the Rust MediaCodec skeleton through
    # mediaserver_service, so its AMediaCodec_* references need the NDK media library as well.
    target_link_libraries(MediaServer PRIVATE mediandk)
endif()

if (WIN32)
    ladybird_windows_bin(MediaServer CONSOLE)
endif()

set_target_properties(MediaServer PROPERTIES OUTPUT_NAME ladybird-media)
ladybird_sign_helper_process(MediaServer)
