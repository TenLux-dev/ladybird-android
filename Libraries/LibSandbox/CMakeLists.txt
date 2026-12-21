set(SOURCES
    ConnectBroker.cpp
    Sandbox.cpp
)

if (LINUX)
    list(APPEND SOURCES
        FileBroker.cpp
        GpuDriverPaths.cpp
        SandboxStats.cpp
        Seccomp.cpp
    )
elseif (WIN32)
    list(APPEND SOURCES
        LaunchWindows.cpp
        PathMarksWindows.cpp
        ReadablePathsWindows.cpp
        SandboxWindows.cpp
        TokenWindows.cpp
    )
endif()

ladybird_lib(LibSandbox sandbox)

if (ANDROID)
    # Android: заглушка file broker (см. SandboxAndroidStubs.cpp). // Android:
    # 0.3: seccomp-фильтр (Seccomp.cpp) компилируем и для Android.
    target_sources(LibSandbox PRIVATE SandboxAndroidStubs.cpp SandboxAndroidSeccompStubs.cpp SandboxStats.cpp Seccomp.cpp)
endif()

target_link_libraries(LibSandbox PRIVATE LibCore)

if (WIN32)
    # What a new process is passed is only reachable through what ntdll exports.
    target_link_libraries(LibSandbox PRIVATE ntdll.dll)
    ladybird_delay_load(LibSandbox user32.dll)
endif()
