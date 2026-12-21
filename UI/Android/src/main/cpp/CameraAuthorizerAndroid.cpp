#include "CameraAuthorizerAndroid.h"
#include "JNIHelpers.h"

#include <AK/Format.h>
#include <jni.h>

namespace Ladybird {

HashMap<u64, Function<void(WebView::CameraAuthorization)>> AndroidCameraAuthorizer::s_callbacks;
u64 AndroidCameraAuthorizer::s_next_request_id { 1 };

static jobject s_camera_bridge_instance = nullptr;
static jclass s_camera_bridge_class = nullptr;

static jclass camera_bridge_class()
{
    return s_camera_bridge_class;
}

AndroidCameraAuthorizer::AndroidCameraAuthorizer() = default;

WebView::CameraAuthorization AndroidCameraAuthorizer::authorization() const
{
    JavaEnvironment env(global_vm);
    auto* cls = camera_bridge_class();
    if (!cls || !s_camera_bridge_instance)
        return WebView::CameraAuthorization::NotDetermined;
    auto* method = env.get()->GetMethodID(cls, "authorization", "()I");
    if (!method) {
        env.get()->ExceptionClear();
        return WebView::CameraAuthorization::NotDetermined;
    }
    auto value = env.get()->CallIntMethod(s_camera_bridge_instance, method);
    if (env.get()->ExceptionCheck()) {
        env.get()->ExceptionClear();
        return WebView::CameraAuthorization::NotDetermined;
    }
    switch (value) {
    case 1:
        return WebView::CameraAuthorization::Authorized;
    case 2:
        return WebView::CameraAuthorization::Denied;
    default:
        return WebView::CameraAuthorization::NotDetermined;
    }
}

u64 AndroidCameraAuthorizer::register_callback(Function<void(WebView::CameraAuthorization)>&& callback)
{
    auto id = s_next_request_id++;
    s_callbacks.set(id, move(callback));
    return id;
}

void AndroidCameraAuthorizer::request_authorization(Function<void(WebView::CameraAuthorization)> on_complete)
{
    auto id = register_callback(move(on_complete));

    JavaEnvironment env(global_vm);
    auto* cls = camera_bridge_class();
    if (!cls || !s_camera_bridge_instance) {
        did_receive_authorization(id, 0);
        return;
    }
    auto* method = env.get()->GetMethodID(cls, "requestAuthorization", "(J)V");
    if (!method) {
        env.get()->ExceptionClear();
        did_receive_authorization(id, 0);
        return;
    }
    env.get()->CallVoidMethod(s_camera_bridge_instance, method, static_cast<jlong>(id));
    if (env.get()->ExceptionCheck()) {
        env.get()->ExceptionClear();
        did_receive_authorization(id, 0);
    }
}

void AndroidCameraAuthorizer::open_system_settings()
{
    JavaEnvironment env(global_vm);
    auto* cls = camera_bridge_class();
    if (!cls || !s_camera_bridge_instance)
        return;
    auto* method = env.get()->GetMethodID(cls, "openAppSettings", "()V");
    if (!method) {
        env.get()->ExceptionClear();
        return;
    }
    env.get()->CallVoidMethod(s_camera_bridge_instance, method);
    if (env.get()->ExceptionCheck())
        env.get()->ExceptionClear();
}

void AndroidCameraAuthorizer::did_receive_authorization(u64 request_id, int authorization)
{
    auto callback = s_callbacks.take(request_id);
    if (!callback.has_value())
        return;
    auto value = callback.release_value();
    auto result = WebView::CameraAuthorization::NotDetermined;
    if (authorization == 1)
        result = WebView::CameraAuthorization::Authorized;
    else if (authorization == 2)
        result = WebView::CameraAuthorization::Denied;
    value(result);
}

}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CameraBridge_nativeRegister(JNIEnv*, jobject);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CameraBridge_nativeAuthorization(JNIEnv*, jobject, jlong, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CameraBridge_nativeRegister(JNIEnv* env, jobject thiz)
{
    using namespace Ladybird;
    if (s_camera_bridge_instance)
        return;
    s_camera_bridge_instance = env->NewGlobalRef(thiz);
    auto* cls = env->GetObjectClass(thiz);
    s_camera_bridge_class = reinterpret_cast<jclass>(env->NewGlobalRef(cls));
    env->DeleteLocalRef(cls);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CameraBridge_nativeAuthorization(JNIEnv*, jobject, jlong request_id, jint authorization)
{
    Ladybird::AndroidCameraAuthorizer::did_receive_authorization(static_cast<u64>(request_id), authorization);
}
