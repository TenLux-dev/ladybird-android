#include "NotificationBackendAndroid.h"
#include "JNIHelpers.h"

#include <AK/Format.h>
#include <AK/String.h>
#include <jni.h>

namespace Ladybird {

static jobject s_notification_bridge_instance = nullptr;
static jclass s_notification_bridge_class = nullptr;
static AndroidNotificationBackend* s_backend_instance = nullptr;

static jclass notification_bridge_class()
{
    // Класс кешируем как global ref: локальная ссылка живёт до конца JNI-вызова,
    // а метод ищется позже — с висячей ссылкой ART падает в GetMethodID.
    if (!s_notification_bridge_instance)
        return nullptr;
    return s_notification_bridge_class;
}

AndroidNotificationBackend* AndroidNotificationBackend::instance()
{
    return s_backend_instance;
}

void AndroidNotificationBackend::set_instance(AndroidNotificationBackend* backend)
{
    s_backend_instance = backend;
}

void AndroidNotificationBackend::show(WebView::PlatformNotification const& notification)
{
    JavaEnvironment env(global_vm);
    auto* cls = notification_bridge_class();
    if (!cls) {
        if (on_failed)
            on_failed(notification.id);
        return;
    }
    auto* method = env.get()->GetMethodID(cls, "show", "(JLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z");
    if (!method) {
        env.get()->ExceptionClear();
        if (on_failed)
            on_failed(notification.id);
        return;
    }

    auto title = env.jstring_from_ak_string(notification.data.title.to_utf8());
    auto body = env.jstring_from_ak_string(notification.data.body.to_utf8());
    auto attribution = env.jstring_from_ak_string(notification.attribution);
    auto shown = env.get()->CallBooleanMethod(s_notification_bridge_instance, method,
        static_cast<jlong>(notification.id), title, body, attribution);
    env.get()->DeleteLocalRef(title);
    env.get()->DeleteLocalRef(body);
    env.get()->DeleteLocalRef(attribution);
    if (!shown) {
        if (on_failed)
            on_failed(notification.id);
        return;
    }
    // Kotlin сразу сообщает показ через nativeShown; здесь добиваем для случая,
    // когда платформа не присылает колбэк.
    if (on_shown)
        on_shown(notification.id);
}

void AndroidNotificationBackend::close(u64 id)
{
    JavaEnvironment env(global_vm);
    auto* cls = notification_bridge_class();
    if (!cls)
        return;
    auto* method = env.get()->GetMethodID(cls, "close", "(J)V");
    if (!method) {
        env.get()->ExceptionClear();
        return;
    }
    env.get()->CallVoidMethod(s_notification_bridge_instance, method, static_cast<jlong>(id));
    if (env.get()->ExceptionCheck())
        env.get()->ExceptionClear();
    if (on_closed)
        on_closed(id, ByUser::No);
}

bool AndroidNotificationBackend::os_authorization_is_undetermined() const
{
    JavaEnvironment env(global_vm);
    auto* cls = notification_bridge_class();
    if (!cls)
        return false;
    auto* method = env.get()->GetMethodID(cls, "osAuthorizationUndetermined", "()Z");
    if (!method) {
        env.get()->ExceptionClear();
        return false;
    }
    auto result = env.get()->CallBooleanMethod(s_notification_bridge_instance, method);
    if (env.get()->ExceptionCheck()) {
        env.get()->ExceptionClear();
        return false;
    }
    return result == JNI_TRUE;
}

void AndroidNotificationBackend::dispatch_shown(u64 id)
{
    if (s_backend_instance && s_backend_instance->on_shown)
        s_backend_instance->on_shown(id);
}

void AndroidNotificationBackend::dispatch_failed(u64 id)
{
    if (s_backend_instance && s_backend_instance->on_failed)
        s_backend_instance->on_failed(id);
}

void AndroidNotificationBackend::dispatch_clicked(u64 id)
{
    if (s_backend_instance && s_backend_instance->on_clicked)
        s_backend_instance->on_clicked(id);
}

void AndroidNotificationBackend::dispatch_closed(u64 id, bool by_user)
{
    if (s_backend_instance && s_backend_instance->on_closed)
        s_backend_instance->on_closed(id, by_user ? WebView::NotificationBackend::ByUser::Yes : WebView::NotificationBackend::ByUser::No);
}

}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_NotificationBridge_nativeRegister(JNIEnv* env, jobject thiz);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_NotificationBridge_nativeShown(JNIEnv*, jobject, jlong);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_NotificationBridge_nativeFailed(JNIEnv*, jobject, jlong);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_NotificationBridge_nativeClicked(JNIEnv*, jobject, jlong);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_NotificationBridge_nativeClosed(JNIEnv*, jobject, jlong, jboolean);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_NotificationBridge_nativeRegister(JNIEnv* env, jobject thiz)
{
    if (Ladybird::s_notification_bridge_instance)
        return;
    Ladybird::s_notification_bridge_instance = env->NewGlobalRef(thiz);
    auto* cls = env->GetObjectClass(thiz);
    Ladybird::s_notification_bridge_class = reinterpret_cast<jclass>(env->NewGlobalRef(cls));
    env->DeleteLocalRef(cls);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_NotificationBridge_nativeShown(JNIEnv*, jobject, jlong id)
{
    Ladybird::AndroidNotificationBackend::dispatch_shown(static_cast<u64>(id));
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_NotificationBridge_nativeFailed(JNIEnv*, jobject, jlong id)
{
    Ladybird::AndroidNotificationBackend::dispatch_failed(static_cast<u64>(id));
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_NotificationBridge_nativeClicked(JNIEnv*, jobject, jlong id)
{
    Ladybird::AndroidNotificationBackend::dispatch_clicked(static_cast<u64>(id));
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_NotificationBridge_nativeClosed(JNIEnv*, jobject, jlong id, jboolean by_user)
{
    Ladybird::AndroidNotificationBackend::dispatch_closed(static_cast<u64>(id), by_user == JNI_TRUE);
}
