add_library(ladybird SHARED
    src/main/cpp/AndroidPictureInPictureWindow.cpp
    src/main/cpp/LadybirdActivity.cpp
    src/main/cpp/WebViewImplementationNative.cpp
    src/main/cpp/GeolocationProviderAndroid.cpp
    src/main/cpp/NotificationBackendAndroid.cpp
    src/main/cpp/CrashLog.cpp
    src/main/cpp/CameraAuthorizerAndroid.cpp
    src/main/cpp/MicrophoneAuthorizerAndroid.cpp
    src/main/cpp/MediaSessionBackendAndroid.cpp
    src/main/cpp/AndroidCaptureAuthorizer.cpp
    src/main/cpp/WebViewImplementationNativeJNI.cpp
    src/main/cpp/ForceDarkBridge.cpp
    src/main/cpp/ALooperEventLoopImplementation.cpp
    src/main/cpp/TimerExecutorService.cpp
    src/main/cpp/JNIHelpers.cpp
    src/main/cpp/AndroidHelperServices.cpp
    src/main/cpp/VulkanProbe.cpp
    src/main/cpp/VulkanRenderTest.cpp
        src/main/cpp/VulkanSwapchainTest.cpp
)
target_link_libraries(ladybird PRIVATE LibFileSystem jnigraphics android LibWebView LibIPC LibCore )
if (ANDROID AND BUILD_SHARED_LIBS)
    target_link_options(ladybird PRIVATE "LINKER:--exclude-libs,ALL")
endif()

include(../cmake/AndroidExtras.cmake)
create_ladybird_bundle(ladybird)
