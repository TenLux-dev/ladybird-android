# The debug macros of the service turn on the features of the crate that compile its debug output in.
set(REQUESTSERVER_SERVICE_FEATURES allocator)
if (CURL_DEBUG)
    list(APPEND REQUESTSERVER_SERVICE_FEATURES curl-debug)
endif()
if (REQUESTSERVER_DEBUG)
    list(APPEND REQUESTSERVER_SERVICE_FEATURES requestserver-debug)
endif()
if (REQUESTSERVER_WIRE_DEBUG)
    list(APPEND REQUESTSERVER_SERVICE_FEATURES wire-debug)
endif()

import_rust_crate(MANIFEST_PATH Rust/Cargo.toml CRATE_NAME requestserver_service
    FEATURES ${REQUESTSERVER_SERVICE_FEATURES}
    ENVIRONMENT "PYTHON=${Python3_EXECUTABLE}")
# The crate calls into the C++ that the URL parser of liburl_rust leans on.
target_link_libraries(requestserver_service INTERFACE LibURL LibUnicode LibRegex CURL::libcurl)
if (CMAKE_VERSION VERSION_GREATER_EQUAL 4.3.1)
    target_link_libraries(requestserver_service INTERFACE SQLite3::SQLite3)
else()
    target_link_libraries(requestserver_service INTERFACE SQLite::SQLite3)
endif()

set(GENERATED_SOURCES
    RequestClientEndpoint.h
    RequestServerControlClientEndpoint.h
    RequestServerControlEndpoint.h
    RequestServerEndpoint.h
)

set(RS_LIB_TYPE STATIC)
if (ANDROID)
    list(APPEND SOURCES
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/RequestServerService.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/LadybirdServiceBaseJNI.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/ALooperEventLoopImplementation.cpp
        ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/TimerExecutorService.cpp
    )
    set(RS_LIB_TYPE SHARED)
    # Android: сильные определения песочных заглушек и сертификата (AK тега ставит AK_OS_LINUX
    # и на Android -> header объявляет не-inline; SandboxLinux.cpp в shared-цель не попадает).
    list(APPEND SOURCES
        ${LADYBIRD_SOURCE_DIR}/Services/RequestServer/SandboxAndroid.cpp
        ${LADYBIRD_SOURCE_DIR}/Services/RequestServer/CertificateBundleAndroid.cpp
    )
endif()

if (ANDROID)
    # Android: сервис живёт внутри APK как отдельная .so (см. RequestServerService.kt).
    add_library(requestserverservice SHARED ${SOURCES})
    ladybird_generated_sources(requestserverservice)
    target_include_directories(requestserverservice PRIVATE ${LADYBIRD_SOURCE_DIR}/Services/)
    target_link_libraries(requestserverservice PUBLIC
        LibCore LibDNS LibFileSystem LibHTTP LibIPC LibRequests LibSandbox LibWebSocket LibURL LibTextCodec
        LibWebView requestserver_service android CURL::libcurl
        OpenSSL::Crypto OpenSSL::SSL)
    target_link_options(requestserverservice PRIVATE "LINKER:--exclude-libs,ALL")
endif()

test_rust_crate(MANIFEST_PATH Rust/Cargo.toml CRATE_NAME requestserver_service
    ENVIRONMENT "PYTHON=${Python3_EXECUTABLE}")
# The unit tests run the whole service, and so link what the executable does.
add_dependencies(requestserver_service-test AK LibUnicode LibURL)

add_executable(RequestServer main.cpp)
if (LINUX)
    target_sources(RequestServer PRIVATE CertificateBundleLinux.cpp SandboxLinux.cpp)
elseif (APPLE)
    target_sources(RequestServer PRIVATE SandboxMacOS.cpp)
elseif (ANDROID)
    # Android: песочные заглушки и сертификат-заглушка (см. журнал loop3). // Android:
    target_sources(RequestServer PRIVATE
        ${LADYBIRD_SOURCE_DIR}/Services/RequestServer/SandboxAndroid.cpp
        ${LADYBIRD_SOURCE_DIR}/Services/RequestServer/CertificateBundleAndroid.cpp
    )
endif()
target_include_directories(RequestServer PRIVATE ${LADYBIRD_SOURCE_DIR}/Services/)

target_link_libraries(RequestServer PRIVATE LibCore LibMain LibSandbox requestserver_service CURL::libcurl OpenSSL::Crypto OpenSSL::SSL mimalloc)

if (WIN32)
    ladybird_windows_bin(RequestServer CONSOLE)
    # The crate takes the transport that the UI process hands over from LibIPC.
    target_link_libraries(RequestServer PRIVATE LibIPC)
endif()

if (${CMAKE_SYSTEM_NAME} MATCHES "SunOS")
    # Solaris has socket and networking related functions in two extra libraries
    target_link_libraries(RequestServer PRIVATE nsl socket)
endif()
if (HAIKU)
    # Haiku has networking related functions in the network library
    target_link_libraries(RequestServer PRIVATE network)
endif()

set_target_properties(RequestServer PROPERTIES OUTPUT_NAME ladybird-net)
ladybird_sign_helper_process(RequestServer)

# Файл ALooperEventLoopImplementation.cpp использует thread_local со статическим объектом;
# в сервисных таргетах это ловится -Werror=exit-time-destructors.
set_source_files_properties(
    ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/ALooperEventLoopImplementation.cpp
    ${LADYBIRD_SOURCE_DIR}/UI/Android/src/main/cpp/TimerExecutorService.cpp
    PROPERTIES COMPILE_OPTIONS "-Wno-exit-time-destructors"
)
