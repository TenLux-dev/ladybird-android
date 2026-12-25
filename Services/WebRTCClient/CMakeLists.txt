if (ANDROID)
    list(APPEND SOURCES ${LADYBIRD_SOURCE_DIR}/Services/WebRTCClient/SandboxAndroid.cpp)
endif()

import_rust_crate(MANIFEST_PATH Cargo.toml CRATE_NAME webrtcclient_service FEATURES allocator
    ENVIRONMENT "PYTHON=${Python3_EXECUTABLE}")
add_dependencies(webrtcclient_service-build LibWebRTCClient)

add_executable(WebRTCClient main.cpp)

if (ANDROID)
    # Android: песочница процесса no-op (см. SandboxAndroid.cpp). // Android:
    target_sources(WebRTCClient PRIVATE ${LADYBIRD_SOURCE_DIR}/Services/WebRTCClient/SandboxAndroid.cpp)
endif()

if (LINUX)
    target_sources(WebRTCClient PRIVATE SandboxLinux.cpp)
elseif (APPLE)
    target_sources(WebRTCClient PRIVATE SandboxMacOS.cpp)
endif()

target_include_directories(WebRTCClient PRIVATE ${LADYBIRD_SOURCE_DIR}/Services/)
target_link_libraries(WebRTCClient PRIVATE LibCore LibMain LibSandbox webrtcclient_service)

if (WIN32)
    target_link_libraries(WebRTCClient PRIVATE LibIPC bcrypt advapi32 iphlpapi dbghelp)
    ladybird_windows_bin(WebRTCClient CONSOLE)
endif()

set_target_properties(WebRTCClient PROPERTIES OUTPUT_NAME ladybird-webrtc)
ladybird_sign_helper_process(WebRTCClient)
