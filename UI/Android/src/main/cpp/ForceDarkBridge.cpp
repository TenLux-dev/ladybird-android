/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <AK/HashMap.h>
#include <AK/String.h>
#include <AK/StringView.h>
#include <LibWebView/Application.h>
#include <LibWebView/Settings.h>
#include <jni.h>
#include <string.h>

// Limes (B9c): force-dark for sites that have no dark theme of their own.
//
// The engine already implements Chrome-style force-dark: LibWeb reports a dark preferred color
// scheme while force-dark is on (Page::preferred_color_scheme()), skips the filter for pages whose
// canvas is already dark or that declare a dark color-scheme, and LibCompositing/Rust applies a
// paint-time color filter that leaves photo-sized images untouched. Upstream drives it from
// Settings (content.enableForceDark + content.forceDarkPerHost), and ViewImplementation already
// sends those two values to every page at creation and whenever content settings change
// (ViewImplementation::send_force_dark / content_settings_changed).
//
// Android keeps its settings in the same Settings.json, but the desktop Settings UI is not
// available here, so this bridge mirrors a change into the live Settings object without a
// restart: set_content_settings() persists Settings.json and notifies every ViewImplementation,
// which re-sends the force-dark settings to its pages before the next paint. Per-host entries are
// the engine's own tri-state: host -> true/false overrides the global default, absence falls back
// to it. No CSS filter/injection is involved.

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_ForceDarkBridge_nativeApply(JNIEnv*, jclass, jboolean, jobjectArray, jbooleanArray);

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_ForceDarkBridge_nativeApply(JNIEnv* env, jclass, jboolean enabled, jobjectArray hosts, jbooleanArray values)
{
    if (!WebView::Application::is_initialized())
        return JNI_FALSE;

    auto& settings = WebView::Application::settings();
    auto content = settings.content_settings();
    content.enable_force_dark = enabled == JNI_TRUE;

    HashMap<String, bool> overrides;
    auto count = hosts ? env->GetArrayLength(hosts) : 0;
    if (count > 0 && values && env->GetArrayLength(values) == count) {
        auto* raw_values = env->GetBooleanArrayElements(values, nullptr);
        if (raw_values) {
            overrides.ensure_capacity(static_cast<size_t>(count));
            for (jsize index = 0; index < count; ++index) {
                auto host = static_cast<jstring>(env->GetObjectArrayElement(hosts, index));
                if (!host)
                    continue;
                if (auto const* utf = env->GetStringUTFChars(host, nullptr)) {
                    auto name = String::from_utf8(StringView { utf, strlen(utf) });
                    if (!name.is_error() && !name.value().is_empty())
                        overrides.set(name.release_value(), raw_values[index] == JNI_TRUE);
                    env->ReleaseStringUTFChars(host, utf);
                }
                env->DeleteLocalRef(host);
            }
            env->ReleaseBooleanArrayElements(values, raw_values, JNI_ABORT);
        }
    }

    content.force_dark_per_host = move(overrides);
    settings.set_content_settings(move(content));
    return JNI_TRUE;
}
