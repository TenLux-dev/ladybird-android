/*
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include "ALooperEventLoopImplementation.h"
#include "LadybirdServiceBase.h"
#include <LibCore/EventLoop.h>
#include <AK/Atomic.h>
#include <AK/Format.h>
#include <LibCore/ResourceImplementationFile.h>
#include <LibSandbox/SandboxStats.h>
#include <LibWebView/Utilities.h>
#include <cstdio>
#include <jni.h>

JavaVM* global_vm;

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdServiceBase_nativeThreadLoop(JNIEnv*, jobject /* thiz */, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdServiceBase_nativeThreadLoop(JNIEnv*, jobject /* thiz */, jint ipc_socket)
{
    auto ret = service_main(ipc_socket);
    if (ret.is_error()) {
        warnln("Runtime Error: {}", ret.release_error());
    } else {
        outln("Thread exited with code {}", ret.release_value());
    }
}

// 188: путь к каталогу общей статистики песочницы (внутренний filesDir) — из Kotlin до старта движка и seccomp.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdServiceBase_nativeSetSandboxStatsDir(JNIEnv*, jobject /* thiz */, jstring);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdServiceBase_nativeSetSandboxStatsDir(JNIEnv* env, jobject /* thiz */, jstring directory)
{
    if (!directory)
        return;
    auto const* raw = env->GetStringUTFChars(directory, nullptr);
    if (!raw)
        return;
    Sandbox::Stats::set_directory(StringView { raw, __builtin_strlen(raw) });
    env->ReleaseStringUTFChars(directory, raw);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdServiceBase_initNativeCode(JNIEnv*, jobject /* thiz */, jstring, jstring, jobject);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_LadybirdServiceBase_initNativeCode(JNIEnv* env, jobject /* thiz */, jstring resource_dir, jstring tag_name, jobject timer_service)
{
    static Atomic<bool> s_initialized_flag { false };
    if (s_initialized_flag.exchange(true) == true) {
        // Skip initializing if someone else already started the process at some point in the past
        return;
    }

    env->GetJavaVM(&global_vm);

    // В сервисах нет Qt/Java-планировщика: без ALooperEventLoopManager таймеры Core::Timer не срабатывают,
    // из-за чего не прокручиваются задачи HTML-цикла событий (навигация «висит» после population).
    // Менеджер цикла в сервисах НЕ ставим (он ломает прокрутку: цикл перестаёт обрабатывать
    // notifier'ы). Вместо этого включаем «самопрокрутку»: короткий таймаут в ALooper-pump.
    (void)timer_service;
    Ladybird::set_service_pump_mode(true);

    char const* raw_resource_dir = env->GetStringUTFChars(resource_dir, nullptr);
    // FIXME: Don't set s_ladybird_resource_root on every service in order not to link with LibWebView.
    WebView::s_ladybird_resource_root = raw_resource_dir;
    env->ReleaseStringUTFChars(resource_dir, raw_resource_dir);
    // FIXME: Use a custom Android version that uses AssetManager to load files.
    Core::ResourceImplementation::install(make<Core::ResourceImplementationFile>(MUST(String::formatted("{}/res", WebView::s_ladybird_resource_root))));

    char const* raw_tag_name = env->GetStringUTFChars(tag_name, nullptr);
    AK::set_log_tag_name(raw_tag_name);
    env->ReleaseStringUTFChars(tag_name, raw_tag_name);

    // Android не показывает нам stderr дочерних процессов, а паники Rust пишутся туда.
    // Перенаправляем в файл рядом с ресурсами, чтобы потом прочитать через adb.
    auto log_path = ByteString::formatted("{}/service-stderr.log", WebView::s_ladybird_resource_root);
    if (auto* file = freopen(log_path.characters(), "a", stderr))
        (void)file;
    (void)freopen(log_path.characters(), "a", stdout);
}
