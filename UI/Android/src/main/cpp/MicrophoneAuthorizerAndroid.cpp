#include "MicrophoneAuthorizerAndroid.h"
#include "JNIHelpers.h"

#include <AK/Format.h>
#include <jni.h>

namespace Ladybird {

HashMap<u64, Function<void(WebView::MicrophoneAuthorization)>> AndroidMicrophoneAuthorizer::s_callbacks;
u64 AndroidMicrophoneAuthorizer::s_next_request_id { 1 };

static jobject s_microphone_bridge_instance = nullptr;
static jclass s_microphone_bridge_class = nullptr;

static jclass microphone_bridge_class()
{
    return s_microphone_bridge_class;
}

AndroidMicrophoneAuthorizer::AndroidMicrophoneAuthorizer() = default;

WebView::MicrophoneAuthorization AndroidMicrophoneAuthorizer::authorization() const
{
    JavaEnvironment env(global_vm);
    auto* cls = microphone_bridge_class();
    if (!cls || !s_microphone_bridge_instance)
        return WebView::MicrophoneAuthorization::NotDetermined;
    auto* method = env.get()->GetMethodID(cls, "authorization", "()I");
    if (!method) {
        env.get()->ExceptionClear();
        return WebView::MicrophoneAuthorization::NotDetermined;
    }
    auto value = env.get()->CallIntMethod(s_microphone_bridge_instance, method);
    if (env.get()->ExceptionCheck()) {
        env.get()->ExceptionClear();
        return WebView::MicrophoneAuthorization::NotDetermined;
    }
    switch (value) {
    case 1:
        return WebView::MicrophoneAuthorization::Authorized;
    case 2:
        return WebView::MicrophoneAuthorization::Denied;
    default:
        return WebView::MicrophoneAuthorization::NotDetermined;
    }
}

u64 AndroidMicrophoneAuthorizer::register_callback(Function<void(WebView::MicrophoneAuthorization)>&& callback)
{
    auto id = s_next_request_id++;
    s_callbacks.set(id, move(callback));
    return id;
}

void AndroidMicrophoneAuthorizer::request_authorization(Function<void(WebView::MicrophoneAuthorization)> on_complete)
{
    auto id = register_callback(move(on_complete));

    JavaEnvironment env(global_vm);
    auto* cls = microphone_bridge_class();
    if (!cls || !s_microphone_bridge_instance) {
        did_receive_authorization(id, 0);
        return;
    }
    auto* method = env.get()->GetMethodID(cls, "requestAuthorization", "(J)V");
    if (!method) {
        env.get()->ExceptionClear();
        did_receive_authorization(id, 0);
        return;
    }
    env.get()->CallVoidMethod(s_microphone_bridge_instance, method, static_cast<jlong>(id));
    if (env.get()->ExceptionCheck()) {
        env.get()->ExceptionClear();
        did_receive_authorization(id, 0);
    }
}

void AndroidMicrophoneAuthorizer::open_system_settings()
{
    JavaEnvironment env(global_vm);
    auto* cls = microphone_bridge_class();
    if (!cls || !s_microphone_bridge_instance)
        return;
    auto* method = env.get()->GetMethodID(cls, "openAppSettings", "()V");
    if (!method) {
        env.get()->ExceptionClear();
        return;
    }
    env.get()->CallVoidMethod(s_microphone_bridge_instance, method);
    if (env.get()->ExceptionCheck())
        env.get()->ExceptionClear();
}

void AndroidMicrophoneAuthorizer::did_receive_authorization(u64 request_id, int authorization)
{
    auto callback = s_callbacks.take(request_id);
    if (!callback.has_value())
        return;
    auto value = callback.release_value();
    auto result = WebView::MicrophoneAuthorization::NotDetermined;
    if (authorization == 1)
        result = WebView::MicrophoneAuthorization::Authorized;
    else if (authorization == 2)
        result = WebView::MicrophoneAuthorization::Denied;
    else if (authorization == 3)
        result = WebView::MicrophoneAuthorization::NotDetermined;
    value(result);
}

}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MicrophoneBridge_nativeRegister(JNIEnv*, jobject);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MicrophoneBridge_nativeAuthorization(JNIEnv*, jobject, jlong, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MicrophoneBridge_nativeRegister(JNIEnv* env, jobject thiz)
{
    using namespace Ladybird;
    if (s_microphone_bridge_instance)
        return;
    s_microphone_bridge_instance = env->NewGlobalRef(thiz);
    auto* cls = env->GetObjectClass(thiz);
    s_microphone_bridge_class = reinterpret_cast<jclass>(env->NewGlobalRef(cls));
    env->DeleteLocalRef(cls);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MicrophoneBridge_nativeAuthorization(JNIEnv*, jobject, jlong request_id, jint authorization)
{
    Ladybird::AndroidMicrophoneAuthorizer::did_receive_authorization(static_cast<u64>(request_id), authorization);
}
