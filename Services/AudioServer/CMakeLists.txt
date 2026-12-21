include(audio)

set(SOURCES
    CaptureActivity.cpp
    CaptureDevices.cpp
    ControlConnection.cpp
    PlatformAudio.cpp
    PlaybackStreamMixer.cpp
    ServerConnection.cpp
    Tabs.cpp
)

set(AS_LIB_TYPE STATIC)
if (ANDROID)
    list(APPEND SOURCES
        ${LADYBIRD_SOURCE_DIR}/Services/AudioServer/SandboxAndroid.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/AudioServerService.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/LadybirdServiceBaseJNI.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/ALooperEventLoopImplementation.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/TimerExecutorService.cpp
    )
    set(AS_LIB_TYPE SHARED)
endif()

add_library(audioserverservice ${AS_LIB_TYPE} ${SOURCES})
add_executable(AudioServer main.cpp)

if (LINUX)
    target_sources(AudioServer PRIVATE SandboxLinux.cpp)
elseif (APPLE)
    target_sources(AudioServer PRIVATE SandboxMacOS.cpp)
endif()

add_dependencies(audioserverservice
    generate_AudioServerControlClientEndpoint.h
    generate_AudioServerControlEndpoint.h
)

target_include_directories(audioserverservice PRIVATE ${CMAKE_CURRENT_BINARY_DIR}/../..)
target_include_directories(audioserverservice PRIVATE ${LADYBIRD_SOURCE_DIR}/Services/)

target_link_libraries(AudioServer PRIVATE audioserverservice LibAudio LibCore LibMain LibSandbox)
target_link_libraries(audioserverservice PRIVATE LibAudio LibCore LibFileSystem LibIPC LibThreading)

if (ANDROID)
    # JNI-символы сервиса и Android-цикл событий (ALooper); LibWebView нужен для s_ladybird_resource_root.
    ladybird_generated_sources(audioserverservice)
    target_link_libraries(audioserverservice PUBLIC LibWebView LibMain android)
    target_link_options(audioserverservice PRIVATE "LINKER:--exclude-libs,ALL")
    # Android: сервис сам ставит W^X seccomp-фильтр (AudioServerService.cpp -> LibSandbox::install_wx_filter).
    target_link_libraries(audioserverservice PRIVATE LibSandbox)
endif()
target_link_libraries(AudioServer PRIVATE LibThreading)

# The platform backends: the only code in the tree that opens an audio device.
if (LADYBIRD_AUDIO_BACKEND STREQUAL "PULSE")
    target_sources(audioserverservice PRIVATE
        AudioDevicesPulseAudio.cpp
        PlaybackStreamPulseAudio.cpp
        PulseAudioWrappers.cpp
        RecordStreamPulseAudio.cpp
    )
    target_compile_definitions(audioserverservice PRIVATE AUDIOSERVER_PLAYBACK_BACKEND=1 AUDIOSERVER_CAPTURE_BACKEND=1 AUDIOSERVER_DEVICE_WATCH=1)
    target_link_libraries(audioserverservice PRIVATE PkgConfig::PULSEAUDIO)
elseif (LADYBIRD_AUDIO_BACKEND STREQUAL "AUDIO_UNIT")
    target_sources(audioserverservice PRIVATE
        AudioDevicesCoreAudio.cpp
        PlaybackStreamAudioUnit.cpp
        RecordStreamAudioUnit.cpp
    )
    target_compile_definitions(audioserverservice PRIVATE AUDIOSERVER_PLAYBACK_BACKEND=1 AUDIOSERVER_CAPTURE_BACKEND=1 AUDIOSERVER_DEVICE_WATCH=1)
    find_library(AUDIO_TOOLBOX AudioToolbox REQUIRED)
    find_library(CORE_AUDIO CoreAudio REQUIRED)
    find_library(CORE_FOUNDATION CoreFoundation REQUIRED)
    target_link_libraries(audioserverservice PRIVATE ${AUDIO_TOOLBOX} ${CORE_AUDIO} ${CORE_FOUNDATION})
elseif (LADYBIRD_AUDIO_BACKEND STREQUAL "WASAPI")
    target_sources(audioserverservice PRIVATE PlaybackStreamWasapi.cpp)
    target_compile_definitions(audioserverservice PRIVATE AUDIOSERVER_PLAYBACK_BACKEND=1)
    target_link_libraries(audioserverservice PRIVATE ole32 avrt winmm)
elseif (ANDROID)
    # Android: устройство открывает AAudio (NDK), захват и наблюдение за устройствами пока не реализованы —
    # PlatformAudio.cpp оставляет для них свои fallback'и.
    target_sources(audioserverservice PRIVATE PlaybackStreamAAudio.cpp AudioDevicesAndroid.cpp RecordStreamAAudio.cpp)
    target_compile_definitions(audioserverservice PRIVATE AUDIOSERVER_PLAYBACK_BACKEND=1 AUDIOSERVER_DEVICE_WATCH=1 AUDIOSERVER_CAPTURE_BACKEND=1)
    target_link_libraries(audioserverservice PRIVATE aaudio)
elseif (DEFINED LADYBIRD_AUDIO_BACKEND)
    message(FATAL_ERROR "Please update ${CMAKE_CURRENT_LIST_FILE} for audio backend ${LADYBIRD_AUDIO_BACKEND}")
endif()

if (WIN32)
    ladybird_windows_bin(AudioServer CONSOLE)
endif()

set_target_properties(AudioServer PROPERTIES OUTPUT_NAME ladybird-audio)
ladybird_sign_helper_process(AudioServer)
