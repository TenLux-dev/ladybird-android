set(CMAKE_AUTOMOC OFF)
set(CMAKE_AUTORCC OFF)
set(CMAKE_AUTOUIC OFF)

set(SOURCES
    ConnectionFromClient.cpp
    ControlConnection.cpp
)

if (ANDROID)
    add_library(imagedecoderservice SHARED
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/ImageDecoderService.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/LadybirdServiceBaseJNI.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/ALooperEventLoopImplementation.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/TimerExecutorService.cpp
        ${SOURCES}
    )
    # LibSandbox: ImageDecoderService.cpp ставит W^X seccomp-фильтр (LibSandbox::install_wx_filter).
    target_link_libraries(imagedecoderservice PRIVATE LibFileSystem LibWebView LibSandbox android)
    target_link_options(imagedecoderservice PRIVATE "LINKER:--exclude-libs,ALL")
else()
    add_library(imagedecoderservice STATIC ${SOURCES})
endif()

add_executable(ImageDecoder main.cpp)

if (LINUX)
    target_sources(ImageDecoder PRIVATE SandboxLinux.cpp)
elseif (APPLE)
    target_sources(ImageDecoder PRIVATE SandboxMacOS.cpp)
endif()
if (ANDROID)
    # Android: песочница процесса не применяется (no-op, см. SandboxAndroid.cpp). // Android:
    target_sources(ImageDecoder PRIVATE SandboxAndroid.cpp)
endif()


target_include_directories(imagedecoderservice PRIVATE ${CMAKE_CURRENT_BINARY_DIR}/../..)
target_include_directories(imagedecoderservice PRIVATE ${LADYBIRD_SOURCE_DIR}/Services/)

target_link_libraries(ImageDecoder PRIVATE imagedecoderservice LibCore LibMain LibSandbox LibThreading)
target_link_libraries(imagedecoderservice PRIVATE LibCore LibGfx LibImageDecoders LibIPC LibImageDecoderClient LibMain LibThreading)

if (WIN32)
    ladybird_windows_bin(ImageDecoder CONSOLE)
endif()

set_target_properties(ImageDecoder PROPERTIES OUTPUT_NAME ladybird-image)
ladybird_sign_helper_process(ImageDecoder)

if (ANDROID AND TARGET imagedecoderservice)
    set_target_properties(imagedecoderservice PROPERTIES CXX_VISIBILITY_PRESET default VISIBILITY_INLINES_HIDDEN OFF)
endif()

# Файл ALooperEventLoopImplementation.cpp использует thread_local со статическим объектом;
# в сервисных таргетах это ловится -Werror=exit-time-destructors.
set_source_files_properties(
    ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/ALooperEventLoopImplementation.cpp
    ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/TimerExecutorService.cpp
    PROPERTIES COMPILE_OPTIONS "-Wno-exit-time-destructors"
)
