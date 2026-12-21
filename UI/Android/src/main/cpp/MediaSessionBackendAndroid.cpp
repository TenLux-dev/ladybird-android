#include "MediaSessionBackendAndroid.h"
#include "JNIHelpers.h"

#include <AK/Format.h>
#include <AK/StringView.h>
#include <LibWebCommon/Bindings/MediaSession.h>
#include <jni.h>

namespace Ladybird {

static jobject s_media_session_bridge = nullptr;
static jclass s_media_session_bridge_class = nullptr;
static AndroidMediaSessionBackend* s_backend = nullptr;

static jclass media_session_class()
{
    return s_media_session_bridge_class;
}

AndroidMediaSessionBackend::AndroidMediaSessionBackend()
{
    s_backend = this;
}

void AndroidMediaSessionBackend::update(Optional<WebView::NowPlayingState> const& state)
{
    auto* cls = media_session_class();
    if (!cls || !s_media_session_bridge)
        return;

    JavaEnvironment env(global_vm);
    auto* method = env.get()->GetMethodID(cls, "update", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ZZ)V");
    if (!method) {
        env.get()->ExceptionClear();
        return;
    }

    if (!state.has_value()) {
        auto* empty = env.jstring_from_ak_string(MUST(String::from_utf8(""sv)));
        env.get()->CallVoidMethod(s_media_session_bridge, method, empty, empty, empty, JNI_FALSE, JNI_FALSE);
        env.get()->DeleteLocalRef(empty);
        return;
    }

    auto playing = state->playback_state == Web::Bindings::MediaSessionPlaybackState::Playing;
    auto title = env.jstring_from_ak_string(state->title);
    auto artist = env.jstring_from_ak_string(state->artist);
    auto album = env.jstring_from_ak_string(state->album);
    env.get()->CallVoidMethod(s_media_session_bridge, method, title, artist, album,
        playing ? JNI_TRUE : JNI_FALSE, JNI_TRUE);
    env.get()->DeleteLocalRef(title);
    env.get()->DeleteLocalRef(artist);
    env.get()->DeleteLocalRef(album);
    if (env.get()->ExceptionCheck())
        env.get()->ExceptionClear();
}

void AndroidMediaSessionBackend::dispatch_action(int action)
{
    if (!s_backend || !s_backend->on_action)
        return;
    // Порядок значений MediaSessionAction совпадает с порядком в IDL:
    // play, pause, seekbackward, seekforward, previoustrack, nexttrack, skipad, stop, seekto, ...
    auto session_action = static_cast<Web::Bindings::MediaSessionAction>(action);
    s_backend->on_action(session_action, {}, {}, {});
}

}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MediaSessionBridge_nativeRegister(JNIEnv*, jobject);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MediaSessionBridge_nativeMediaAction(JNIEnv*, jobject, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MediaSessionBridge_nativeRegister(JNIEnv* env, jobject thiz)
{
    if (Ladybird::s_media_session_bridge)
        return;
    Ladybird::s_media_session_bridge = env->NewGlobalRef(thiz);
    auto* cls = env->GetObjectClass(thiz);
    Ladybird::s_media_session_bridge_class = reinterpret_cast<jclass>(env->NewGlobalRef(cls));
    env->DeleteLocalRef(cls);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_MediaSessionBridge_nativeMediaAction(JNIEnv*, jobject, jint action)
{
    Ladybird::AndroidMediaSessionBackend::dispatch_action(static_cast<int>(action));
}
