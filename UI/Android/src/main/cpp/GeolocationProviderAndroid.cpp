#include "GeolocationProviderAndroid.h"
#include "JNIHelpers.h"

#include <AK/Format.h>
#include <AK/String.h>
#include <jni.h>

namespace Ladybird {

AndroidGeolocationProvider* AndroidGeolocationProvider::s_instance = nullptr;
jobject s_location_bridge_instance = nullptr;


static jobject location_bridge_instance()
{
    return s_location_bridge_instance;
}

static jclass location_bridge_class(JNIEnv* env)
{
    if (!s_location_bridge_instance)
        return nullptr;
    return env->GetObjectClass(s_location_bridge_instance);
}

static void call_static_void(char const* method, char const* signature, u64 id)
{
    JavaEnvironment env(global_vm);
    auto* instance = location_bridge_instance();
    if (!instance)
        return;
    auto* cls = location_bridge_class(env.get());
    if (!cls)
        return;
    auto* method_id = env.get()->GetMethodID(cls, method, signature);
    env.get()->DeleteLocalRef(cls);
    if (!method_id) {
        env.get()->ExceptionClear();
        warnln("GEO: нет метода LocationBridge::{}", method);
        return;
    }
    env.get()->CallVoidMethod(instance, method_id, static_cast<jlong>(id));
    if (env.get()->ExceptionCheck())
        env.get()->ExceptionClear();
}

Optional<Core::GeolocationAuthorization> AndroidGeolocationProvider::authorization_from_java()
{
    JavaEnvironment env(global_vm);
    auto* instance = location_bridge_instance();
    if (!instance)
        return {};
    auto* cls = location_bridge_class(env.get());
    if (!cls)
        return {};
    auto* signature = env.get()->GetMethodID(cls, "authorization", "()I");
    env.get()->DeleteLocalRef(cls);
    if (!signature) {
        env.get()->ExceptionClear();
        return {};
    }
    auto value = env.get()->CallIntMethod(instance, signature);
    if (env.get()->ExceptionCheck()) {
        env.get()->ExceptionClear();
        return {};
    }
    switch (value) {
    case 0:
        return Core::GeolocationAuthorization::NotDetermined;
    case 1:
        return Core::GeolocationAuthorization::Authorized;
    case 2:
        return Core::GeolocationAuthorization::Denied;
    default:
        return Core::GeolocationAuthorization::Unknown;
    }
}

Core::GeolocationAuthorization AndroidGeolocationProvider::authorization() const
{
    return authorization_from_java().value_or(Core::GeolocationAuthorization::Unknown);
}

NonnullOwnPtr<AndroidGeolocationProvider> AndroidGeolocationProvider::create()
{
    auto provider = adopt_own(*new AndroidGeolocationProvider());
    s_instance = provider.ptr();
    return provider;
}

ErrorOr<Core::GeolocationProvider::RequestId, Core::GeolocationError> AndroidGeolocationProvider::request_current_position(SuccessCallback on_success, ErrorCallback on_error)
{
    auto id = m_next_id++;
    m_position_callbacks.set(id, move(on_success));
    m_position_error_callbacks.set(id, move(on_error));
    call_static_void("requestCurrentPosition", "(J)V", id);
    return id;
}

void AndroidGeolocationProvider::cancel_current_position_request(RequestId id)
{
    call_static_void("cancelCurrentPosition", "(J)V", id);
    m_position_callbacks.remove(id);
    m_position_error_callbacks.remove(id);
}

ErrorOr<Core::GeolocationProvider::WatchId, Core::GeolocationError> AndroidGeolocationProvider::start_watching_position(SuccessCallback on_success, ErrorCallback on_error)
{
    auto id = m_next_id++;
    m_watch_callbacks.set(id, move(on_success));
    m_watch_error_callbacks.set(id, move(on_error));
    call_static_void("startWatching", "(J)V", id);
    return id;
}

void AndroidGeolocationProvider::stop_watching_position(WatchId id)
{
    call_static_void("stopWatching", "(J)V", id);
    m_watch_callbacks.remove(id);
    m_watch_error_callbacks.remove(id);
}

void AndroidGeolocationProvider::did_receive_position(u64 id, bool is_watch, double latitude, double longitude, double accuracy)
{
    if (!s_instance)
        return;
    Core::GeolocationCoordinates coordinates;
    coordinates.latitude = latitude;
    coordinates.longitude = longitude;
    coordinates.accuracy = accuracy;

    auto callback = is_watch ? s_instance->m_watch_callbacks.take(id) : s_instance->m_position_callbacks.take(id);
    if (!callback.has_value())
        return;
    auto value = callback.release_value();
    // Однократный запрос забирает и колбэк ошибки; watch оставляет его до остановки.
    if (!is_watch)
        s_instance->m_position_error_callbacks.remove(id);
    value(coordinates);
}

void AndroidGeolocationProvider::did_fail(u64 id, bool is_watch, int error_type, StringView message)
{
    if (!s_instance)
        return;
    Core::GeolocationError error;
    switch (error_type) {
    case 0:
        error.type = Core::GeolocationError::Type::PermissionDenied;
        break;
    case 2:
        error.type = Core::GeolocationError::Type::Timeout;
        break;
    default:
        error.type = Core::GeolocationError::Type::PositionUnavailable;
        break;
    }
    error.message = MUST(String::from_utf8(message));

    auto callback = is_watch ? s_instance->m_watch_error_callbacks.take(id) : s_instance->m_position_error_callbacks.take(id);
    if (!callback.has_value())
        return;
    auto value = callback.release_value();
    if (!is_watch) {
        s_instance->m_position_callbacks.remove(id);
    } else {
        s_instance->m_watch_error_callbacks.set(id, move(value));
    }
    value(error);
}

void AndroidGeolocationProvider::did_change_authorization(int authorization)
{
    (void)authorization;
    if (!s_instance)
        return;
    if (s_instance->on_authorization_change)
        s_instance->on_authorization_change();
}

bool android_geolocation_provider_is_available()
{
    JavaEnvironment env(global_vm);
    auto* instance = location_bridge_instance();
    if (!instance)
        return false;
    auto* cls = location_bridge_class(env.get());
    if (!cls)
        return false;
    auto* method = env.get()->GetMethodID(cls, "isAvailable", "()Z");
    env.get()->DeleteLocalRef(cls);
    if (!method) {
        env.get()->ExceptionClear();
        return false;
    }
    auto result = env.get()->CallBooleanMethod(instance, method);
    if (env.get()->ExceptionCheck()) {
        env.get()->ExceptionClear();
        return false;
    }
    return result == JNI_TRUE;
}

ErrorOr<NonnullOwnPtr<Core::GeolocationProvider>> create_android_geolocation_provider()
{
    return AndroidGeolocationProvider::create();
}

}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LocationBridge_nativeRegister(JNIEnv*, jobject);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LocationBridge_nativeLocationResult(JNIEnv*, jobject, jlong, jboolean, jdouble, jdouble, jdouble);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LocationBridge_nativeLocationError(JNIEnv*, jobject, jlong, jboolean, jint, jstring);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LocationBridge_nativeAuthorizationChanged(JNIEnv*, jobject, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LocationBridge_nativeLocationResult(JNIEnv*, jobject, jlong id, jboolean is_watch, jdouble latitude, jdouble longitude, jdouble accuracy)
{
    Ladybird::AndroidGeolocationProvider::did_receive_position(static_cast<u64>(id), is_watch == JNI_TRUE, latitude, longitude, accuracy);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LocationBridge_nativeLocationError(JNIEnv* env, jobject, jlong id, jboolean is_watch, jint error_type, jstring message)
{
    auto* chars = message ? env->GetStringUTFChars(message, nullptr) : nullptr;
    StringView text { chars ? chars : "location error", chars ? strlen(chars) : 13 };
    Ladybird::AndroidGeolocationProvider::did_fail(static_cast<u64>(id), is_watch == JNI_TRUE, error_type, text);
    if (chars)
        env->ReleaseStringUTFChars(message, chars);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LocationBridge_nativeAuthorizationChanged(JNIEnv*, jobject, jint authorization)
{
    Ladybird::AndroidGeolocationProvider::did_change_authorization(authorization);
}

// Kotlin сообщает свой класс, чтобы нативная сторона кешировала корректный jclass.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LocationBridge_nativeRegister(JNIEnv* env, jobject thiz)
{
    if (Ladybird::s_location_bridge_instance)
        return;
    Ladybird::s_location_bridge_instance = env->NewGlobalRef(thiz);
}
