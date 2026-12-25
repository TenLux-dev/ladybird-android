/*
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include "WebViewImplementationNative.h"
#include "JNIHelpers.h"
#include <jni.h>
#include <LibWebView/Application.h>

using namespace Ladybird;

jclass WebViewImplementationNative::global_class_reference;
jmethodID WebViewImplementationNative::invalidate_layout_method;
jmethodID WebViewImplementationNative::on_load_start_method;
jmethodID WebViewImplementationNative::on_load_failed_method;
jmethodID WebViewImplementationNative::on_load_finished_method;
jmethodID WebViewImplementationNative::on_ime_state_method;
jmethodID WebViewImplementationNative::on_js_result_method;
jmethodID WebViewImplementationNative::on_password_event_method;
jmethodID WebViewImplementationNative::on_loading_state_method;
jmethodID WebViewImplementationNative::on_navigation_state_method;
jmethodID WebViewImplementationNative::on_favicon_method;
jmethodID WebViewImplementationNative::on_network_progress_method;
jmethodID WebViewImplementationNative::on_new_web_view_method;
jmethodID WebViewImplementationNative::on_close_method;
jmethodID WebViewImplementationNative::on_selected_text_method;
jmethodID WebViewImplementationNative::on_find_in_page_method;
jmethodID WebViewImplementationNative::on_context_menu_method;
jmethodID WebViewImplementationNative::on_fullscreen_changed_method;
jmethodID WebViewImplementationNative::on_screen_orientation_lock_method;
jmethodID WebViewImplementationNative::on_file_picker_requested_method;
jmethodID WebViewImplementationNative::on_alert_dialog_method;
jmethodID WebViewImplementationNative::on_confirm_dialog_method;
jmethodID WebViewImplementationNative::on_prompt_dialog_method;
jmethodID WebViewImplementationNative::on_set_prompt_text_method;
jmethodID WebViewImplementationNative::on_accept_dialog_method;
jmethodID WebViewImplementationNative::on_dismiss_dialog_method;
jmethodID WebViewImplementationNative::on_select_dropdown_method;
jmethodID WebViewImplementationNative::on_title_change_method;
jmethodID WebViewImplementationNative::on_request_date_picker_method;
jmethodID WebViewImplementationNative::on_request_color_picker_method;
jmethodID WebViewImplementationNative::on_screen_wake_lock_changed_method;
jmethodID WebViewImplementationNative::on_permission_prompt_method;
jmethodID WebViewImplementationNative::on_cancel_permission_prompt_method;
jmethodID WebViewImplementationNative::get_clipboard_text_method;
jmethodID WebViewImplementationNative::set_clipboard_text_method;
jmethodID WebViewImplementationNative::on_touch_move_handled_method;
jmethodID WebViewImplementationNative::on_process_died_method;
jmethodID WebViewImplementationNative::on_web_app_manifest_method;

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativeClassInit(JNIEnv*, jobject /* thiz */);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativeClassInit(JNIEnv* env, jobject /* thiz */)
{
    auto local_class = env->FindClass("tech/tenlux/ladybird/WebViewImplementation");
    if (!local_class)
        TODO();
    WebViewImplementationNative::global_class_reference = reinterpret_cast<jclass>(env->NewGlobalRef(local_class));
    env->DeleteLocalRef(local_class);

    auto method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "invalidateLayout", "()V");
    if (!method)
        TODO();
    WebViewImplementationNative::invalidate_layout_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onLoadStart", "(Ljava/lang/String;Z)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_load_start_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onMainFrameLoadFailed", "(Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_load_failed_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onMainFrameLoadFinished", "(Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_load_finished_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onImeStateChanged", "(ZZIILjava/lang/String;Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_ime_state_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onJsResult", "(ILjava/lang/String;Z)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_js_result_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onPasswordEvent", "(Ljava/lang/String;Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_password_event_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onLoadingStateChanged", "(Z)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_loading_state_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onNavigationStateChanged", "(ZZ)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_navigation_state_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onFaviconChanged", "([B)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_favicon_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onNetworkProgress", "(II)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_network_progress_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onNewWebViewRequested", "(ZJ)Ljava/lang/String;");
    if (!method)
        TODO();
    WebViewImplementationNative::on_new_web_view_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onClosed", "()V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_close_method = method;

    // B6a (PWA): состояние Web App Manifest документа (JSON-строка).
    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onWebAppManifestChanged", "(Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_web_app_manifest_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onSelectedText", "(Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_selected_text_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onFindInPage", "(II)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_find_in_page_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onTouchMoveHandled", "(Z)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_touch_move_handled_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onProcessDied", "()V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_process_died_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onFullscreenChanged", "(Z)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_fullscreen_changed_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onScreenOrientationLock", "(I)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_screen_orientation_lock_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onContextMenu", "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_context_menu_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onFilePickerRequested", "(Ljava/lang/String;Z)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_file_picker_requested_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onAlertDialog", "(Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_alert_dialog_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onConfirmDialog", "(Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_confirm_dialog_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onPromptDialog", "(Ljava/lang/String;Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_prompt_dialog_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onSetPromptText", "(Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_set_prompt_text_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onAcceptDialog", "()V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_accept_dialog_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onDismissDialog", "()V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_dismiss_dialog_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onSelectDropdown", "(JLjava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_select_dropdown_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onTitleChanged", "(Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_title_change_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onRequestDatePicker", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_request_date_picker_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onRequestColorPicker", "(I)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_request_color_picker_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onScreenWakeLockChanged", "(Z)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_screen_wake_lock_changed_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onPermissionPrompt", "(ILjava/lang/String;Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_permission_prompt_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "onCancelPermissionPrompt", "()V");
    if (!method)
        TODO();
    WebViewImplementationNative::on_cancel_permission_prompt_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "getClipboardText", "()Ljava/lang/String;");
    if (!method)
        TODO();
    WebViewImplementationNative::get_clipboard_text_method = method;

    method = env->GetMethodID(WebViewImplementationNative::global_class_reference, "setClipboardText", "(Ljava/lang/String;)V");
    if (!method)
        TODO();
    WebViewImplementationNative::set_clipboard_text_method = method;
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeFilePickerClosed(JNIEnv*, jobject, jlong, jobjectArray, jintArray);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeAlertClosed(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeConfirmClosed(JNIEnv*, jobject, jlong, jboolean);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativePromptClosed(JNIEnv*, jobject, jlong, jstring);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSelectDropdownClosed(JNIEnv*, jobject, jlong, jlong, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativePasteFromClipboard(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativePermissionPromptOutcome(JNIEnv*, jobject, jlong, jint, jint);

extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSitePermissionsJson(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeRevokeSitePermission(JNIEnv*, jobject, jlong, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeResetSitePermissions(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativeAllSitePermissionsJson(JNIEnv*, jobject);

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativeSetSitePermission(JNIEnv*, jobject, jstring, jstring, jint);

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativeResetAllSitePermissions(JNIEnv*, jobject);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeDatePickerClosed(JNIEnv*, jobject, jlong, jstring);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeColorPickerUpdate(JNIEnv*, jobject, jlong, jint, jboolean, jboolean);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeEvaluateJavascript(JNIEnv*, jobject, jlong, jstring, jint, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeLoadHtml(JNIEnv*, jobject, jlong, jstring);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetPasswordNonce(JNIEnv*, jobject, jlong, jstring);

extern "C" JNIEXPORT jlong JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeObjectInit(JNIEnv*, jobject);

extern "C" JNIEXPORT jlong JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeObjectInitForPopup(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT jlong JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeObjectInit(JNIEnv* env, jobject thiz)
{
    auto ref = env->NewGlobalRef(thiz);
    // Пустая тема: Android-вью использует системные цвета по умолчанию.
    auto view = WebViewImplementationNative::create(ref, {}, { 1, 1 }).leak_ptr();
    return reinterpret_cast<jlong>(view);
}

extern "C" JNIEXPORT jlong JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeObjectInitForPopup(JNIEnv* env, jobject thiz, jlong traversable)
{
    auto ref = env->NewGlobalRef(thiz);
    auto* canonical_traversable = reinterpret_cast<WebView::CanonicalTraversable*>(traversable);
    if (!canonical_traversable) {
        env->DeleteGlobalRef(ref);
        return 0;
    }
    auto view = WebViewImplementationNative::create_for_popup(ref, {}, { 1, 1 }, *canonical_traversable).leak_ptr();
    return reinterpret_cast<jlong>(view);
}

// B1 (lb248): the engine's id of the view, which the extension action APIs call the tab id.
extern "C" JNIEXPORT jlong JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeViewId(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT jlong JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeViewId(JNIEnv*, jobject /* thiz */, jlong instance)
{
    if (instance == 0)
        return 0;
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    return static_cast<jlong>(impl->view_id());
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeObjectDispose(JNIEnv*, jobject /* thiz */, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeObjectDispose(JNIEnv* env, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    // Сначала разрушаем view (снимая колбэки), и только потом удаляем global ref: иначе
    // колбэк из деструктора получит уже удалённую JNI-ссылку и процесс упадёт.
    auto java_instance = impl->java_instance();
    delete impl;
    env->DeleteGlobalRef(java_instance);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeDrawIntoBitmap(JNIEnv*, jobject /* thiz */, jlong, jobject);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeDrawIntoBitmap(JNIEnv* env, jobject /* thiz */, jlong instance, jobject bitmap)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);

    AndroidBitmapInfo bitmap_info = {};
    void* pixels = nullptr;
    AndroidBitmap_getInfo(env, bitmap, &bitmap_info);
    AndroidBitmap_lockPixels(env, bitmap, &pixels);
    if (pixels)
        impl->paint_into_bitmap(pixels, bitmap_info);

    AndroidBitmap_unlockPixels(env, bitmap);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetFrameTarget(JNIEnv*, jobject /* thiz */, jlong, jobject);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetFrameTarget(JNIEnv* env, jobject /* thiz */, jlong instance, jobject bitmap)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->set_frame_target(env, bitmap);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetExternalPresentationActive(JNIEnv*, jobject /* thiz */, jlong, jboolean);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetExternalPresentationActive(JNIEnv*, jobject /* thiz */, jlong instance, jboolean active)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->set_external_presentation_active(active == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetScreenRect(JNIEnv*, jobject /* thiz */, jlong, jint, jint, jint, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetScreenRect(JNIEnv*, jobject /* thiz */, jlong instance, jint width, jint height, jint available_width, jint available_height)
{
    auto* impl = reinterpret_cast<Ladybird::WebViewImplementationNative*>(instance);
    impl->set_screen_rect(width, height, available_width, available_height);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetViewportGeometry(JNIEnv*, jobject /* thiz */, jlong, jint, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetViewportGeometry(JNIEnv*, jobject /* thiz */, jlong instance, jint w, jint h)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->set_viewport_geometry(w, h);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeLoadURL(JNIEnv*, jobject /* thiz */, jlong, jstring);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeLoadURL(JNIEnv* env, jobject /* thiz */, jlong instance, jstring url)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    char const* raw_url = env->GetStringUTFChars(url, nullptr);
    // Копируем строку: ReleaseStringUTFChars освобождает буфер JVM, дальше смотреть в него нельзя.
    auto raw_url_string = ByteString { raw_url, strlen(raw_url) };
    warnln("Android load(): входная строка '{}'", raw_url_string);
    auto ak_url = URL::create_with_url_or_path(raw_url_string);
    env->ReleaseStringUTFChars(url, raw_url);
    if (!ak_url.has_value()) {
        warnln("Android load(): не удалось разобрать URL из '{}'", raw_url_string);
        return;
    }
    warnln("Android load(): итоговый URL '{}'", ak_url.value().serialize());
    impl->load_from_browser_ui(ak_url.release_value());
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetDevicePixelRatio(JNIEnv*, jobject /* thiz */, jlong instance, jfloat);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetDevicePixelRatio(JNIEnv*, jobject /* thiz */, jlong instance, jfloat ratio)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->set_device_pixel_ratio(ratio);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetDisplayRefreshRate(JNIEnv*, jobject /* thiz */, jlong instance, jfloat refresh_rate);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetDisplayRefreshRate(JNIEnv*, jobject /* thiz */, jlong instance, jfloat refresh_rate)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->set_display_refresh_rate(static_cast<double>(refresh_rate));
}

static Utf16String utf16_from_jstring(JNIEnv* env, jstring value)
{
    if (value == nullptr)
        return {};
    auto const* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr)
        return {};
    auto result = Utf16String::from_utf8(StringView { chars, strlen(chars) });
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeCommitText(JNIEnv*, jobject /* thiz */, jlong, jstring, jint, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeCommitText(JNIEnv* env, jobject /* thiz */, jlong instance, jstring text, jint replacement_start, jint replacement_length)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    auto value = utf16_from_jstring(env, text);
/* warnln("ANDROID ime: commit_text len={} replace_start={} replace_len={}", value.length_in_code_units(), replacement_start, replacement_length); */
    impl->commit_text_from_input_method(value, replacement_start, replacement_length);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetMarkedText(JNIEnv*, jobject /* thiz */, jlong, jstring);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetMarkedText(JNIEnv* env, jobject /* thiz */, jlong instance, jstring text)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    auto value = utf16_from_jstring(env, text);
/* warnln("ANDROID ime: set_marked len={}", value.length_in_code_units()); */
    impl->set_marked_text_from_input_method(value);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeKeyEvent(JNIEnv*, jobject /* thiz */, jlong, jint, jint, jint, jboolean);

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeKeyEvent(JNIEnv*, jobject /* thiz */, jlong instance, jint key_code, jint code_point, jint modifier_state, jboolean pressed)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->key_event(key_code, static_cast<u32>(code_point), static_cast<u32>(modifier_state), pressed == JNI_TRUE);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeDeleteBackward(JNIEnv*, jobject /* thiz */, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeDeleteBackward(JNIEnv*, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->send_backspace();
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeUnmarkText(JNIEnv*, jobject /* thiz */, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeUnmarkText(JNIEnv*, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->unmark_text_from_input_method();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeIsImeEnabled(JNIEnv*, jobject /* thiz */, jlong);

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeIsImeEnabled(JNIEnv*, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    return impl->input_method_state().is_enabled ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetSystemVisibility(JNIEnv*, jobject /* thiz */, jlong, jboolean);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetSystemVisibility(JNIEnv*, jobject /* thiz */, jlong instance, jboolean visible)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->set_system_visibility_state(visible == JNI_TRUE ? Web::HTML::VisibilityState::Visible : Web::HTML::VisibilityState::Hidden);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeStopLoading(JNIEnv*, jobject /* thiz */, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeStopLoading(JNIEnv*, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->stop_loading();
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeReload(JNIEnv*, jobject /* thiz */, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeReload(JNIEnv*, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->reload();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeCanGoBack(JNIEnv*, jobject /* thiz */, jlong);

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeCanGoBack(JNIEnv*, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    return impl->can_navigate_back() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeHistoryJson(JNIEnv*, jobject /* thiz */, jlong);

extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeHistoryJson(JNIEnv* env, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);

    // Собираем список шагов истории текущей вкладки: сначала назад (от ближайшего), потом вперёд.
    StringBuilder builder;
    builder.append('[');
    bool first = true;
    auto append_item = [&](i32 step, URL::URL const& url) {
        if (!first)
            builder.append(',');
        first = false;
        builder.appendff("{{\"step\":{0},\"url\":\"{1}\"}}", step, url.serialize());
    };

    auto back_items = impl->session_history_traversal_items(-1);
    for (size_t index = 0; index < back_items.size(); ++index)
        append_item(back_items[index].step, back_items[index].url);

    auto forward_items = impl->session_history_traversal_items(1);
    for (size_t index = 0; index < forward_items.size(); ++index)
        append_item(forward_items[index].step, forward_items[index].url);

    builder.append(']');
    auto json = builder.to_string_without_validation();
    return env->NewStringUTF(json.bytes_as_string_view().characters_without_null_termination());
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeTraverseToStep(JNIEnv*, jobject /* thiz */, jlong, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeTraverseToStep(JNIEnv*, jobject /* thiz */, jlong instance, jint step)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->traverse_the_history_to_step(step);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeCanGoForward(JNIEnv*, jobject /* thiz */, jlong);

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeCanGoForward(JNIEnv*, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    return impl->can_navigate_forward() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeGoForward(JNIEnv*, jobject /* thiz */, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeGoForward(JNIEnv*, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->traverse_the_history_by_delta(1);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeGoBack(JNIEnv*, jobject /* thiz */, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeGoBack(JNIEnv*, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->traverse_the_history_by_delta(-1);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeWheelEvent(JNIEnv*, jobject /* thiz */, jlong, jfloat, jfloat, jfloat, jfloat, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeTouchEvent(JNIEnv*, jobject /* thiz */, jlong, jint, jfloat, jfloat, jfloat, jfloat);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeWheelEvent(JNIEnv*, jobject /* thiz */, jlong instance, jfloat x, jfloat y, jfloat delta_x, jfloat delta_y, jint gesture_phase)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->wheel_event(x, y, delta_x, delta_y, 0, static_cast<int>(gesture_phase));
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeTouchEvent(JNIEnv*, jobject /* thiz */, jlong instance, jint type, jfloat x, jfloat y, jfloat raw_x, jfloat raw_y)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->touch_event(static_cast<int>(type), x, y, raw_x, raw_y);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeMouseEvent(JNIEnv*, jobject /* thiz */, jlong, jint, jfloat, jfloat, jfloat, jfloat, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeMouseEvent(JNIEnv*, jobject /* thiz */, jlong instance, jint event_type, jfloat x, jfloat y, jfloat raw_x, jfloat raw_y, jint click_count)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);

    // These integers are defined in Android's MotionEvent.
    // See https://developer.android.com/reference/android/view/MotionEvent#constants_1
    bool pressed = event_type == 0;
    // ACTION_MOVE с зажатой кнопкой — это перетаскивание (выделение текста).
    if (event_type == 2) {
        impl->mouse_move(Web::UIEvents::MouseButton::Primary, x, y, raw_x, raw_y);
        return;
    }

    impl->mouse_event(Web::UIEvents::MouseButton::Primary, pressed, x, y, raw_x, raw_y, click_count);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetDesktopMode(JNIEnv*, jobject, jlong, jboolean);

// PW-138: evaluateJavascript(script, requestId, timeoutMs) — скрипт исполняется в main world
// верхнего документа; результат (строку) движок вернёт колбэком onJsResult(requestId, value,
// isError). timeoutMs — таймаут Kotlin; нативный guard = timeoutMs + 300 мс (reader mode шлёт
// 10–15 с, парольный мост/HUD — прежние 1500/400 мс).
// Скрипт передаём через UTF-16 → UTF-8, чтобы не терять не-BMP символы (эмодзи в паролях).
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeEvaluateJavascript(JNIEnv* env, jobject /* thiz */, jlong instance, jstring script, jint request_id, jint timeout_ms)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    if (!impl || !script || request_id <= 0)
        return;
    auto value = utf16_from_jstring(env, script);
    impl->evaluate_javascript(value.to_utf8(), static_cast<i32>(request_id), static_cast<i32>(timeout_ms));
}

// Reader mode: загрузить HTML из Kotlin как about:srcdoc (ViewImplementation::load_html).
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeLoadHtml(JNIEnv* env, jobject /* thiz */, jlong instance, jstring html)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    if (!impl || !html)
        return;
    auto value = utf16_from_jstring(env, html);
    impl->load_html(value.to_utf8());
}

// PW-138: nonce служебного prompt-транспорта. Пустая строка / null выключает перехват.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetPasswordNonce(JNIEnv* env, jobject /* thiz */, jlong instance, jstring nonce)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    if (!impl)
        return;
    if (!nonce) {
        impl->set_password_nonce({});
        return;
    }
    auto value = utf16_from_jstring(env, nonce).to_utf8();
    // Nonce генерирует Kotlin (hex); слишком длинную строку не принимаем.
    if (value.byte_count() > 128) {
        impl->set_password_nonce({});
        return;
    }
    impl->set_password_nonce(value);
}

// B6a (PWA): запросить Web App Manifest текущего документа. force=true — переопросить заново.
// Результат приходит в Kotlin onWebAppManifestChanged(json); последний JSON доступен геттером.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeRequestWebAppManifest(JNIEnv*, jobject, jlong, jboolean);
extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeWebAppManifestJson(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeRequestWebAppManifest(JNIEnv*, jobject /* thiz */, jlong instance, jboolean force)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    if (!impl)
        return;
    impl->request_web_app_manifest(force == JNI_TRUE);
}

// B6a (PWA): последний известный JSON состояния манифеста (nullptr — опроса ещё не было).
extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeWebAppManifestJson(JNIEnv*, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    if (!impl)
        return nullptr;
    auto const& json = impl->web_app_manifest_json();
    if (json.is_empty())
        return nullptr;
    JavaEnvironment java_env(global_vm);
    return java_env.jstring_from_ak_string(json);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetDesktopMode(JNIEnv*, jobject /* thiz */, jlong instance, jboolean desktop)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    if (!impl)
        return;
    impl->set_desktop_mode(desktop == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeExitFullscreen(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetSystemFocus(JNIEnv*, jobject, jlong, jboolean);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeExitFullscreen(JNIEnv*, jobject /* thiz */, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->exit_fullscreen();
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetSystemFocus(JNIEnv*, jobject /* thiz */, jlong instance, jboolean focused)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    if (!impl)
        return;
    impl->set_system_focus(focused == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetPreferredColorScheme(JNIEnv*, jobject, jlong, jint);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetPreferredColorScheme(JNIEnv*, jobject /* thiz */, jlong instance, jint scheme)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    if (!impl)
        return;
    impl->set_preferred_color_scheme(static_cast<int>(scheme));
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeContextMenuEvent(JNIEnv*, jobject, jlong, jfloat, jfloat);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeContextMenuEvent(JNIEnv*, jobject, jlong instance, jfloat x, jfloat y)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->context_menu_event(static_cast<float>(x), static_cast<float>(y));
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSelectAll(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeCopySelectedText(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeFindInPage(JNIEnv*, jobject, jlong, jstring);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeFindInPageNext(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeFindInPagePrevious(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeFindInPageEnd(JNIEnv*, jobject, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSelectAll(JNIEnv*, jobject, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->select_all();
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeCopySelectedText(JNIEnv*, jobject, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->copy_selected_text();
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeFindInPage(JNIEnv* env, jobject, jlong instance, jstring query)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    auto value = utf16_from_jstring(env, query);
    impl->find_in_page(value.to_utf8());
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeFindInPageNext(JNIEnv*, jobject, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->find_in_page_next_match();
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeFindInPagePrevious(JNIEnv*, jobject, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->find_in_page_previous_match();
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeFindInPageEnd(JNIEnv*, jobject, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->find_in_page_end();
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetZoomLevel(JNIEnv*, jobject, jlong, jdouble);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSetZoomLevel(JNIEnv*, jobject, jlong instance, jdouble level)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    impl->set_zoom_level(static_cast<double>(level));
}

// W2 (per-site zoom): фактический масштаб движка (доля единицы) — для синхронизации процента в меню.
extern "C" JNIEXPORT jdouble JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeGetZoomLevel(JNIEnv*, jobject, jlong instance);

extern "C" JNIEXPORT jdouble JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeGetZoomLevel(JNIEnv*, jobject, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    return static_cast<jdouble>(impl->zoom_level());
}

// Kotlin вернул выбранные файлы: имена и готовые файловые дескрипторы.
// Дескриптор едет в WebContent через IPC как IPC::File — страница читает файл сама,
// без копирования содержимого через UI-процесс.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeFilePickerClosed(JNIEnv* env, jobject, jlong instance, jobjectArray names, jintArray fds)
{
    auto& web_view = *reinterpret_cast<WebViewImplementationNative*>(instance);

    Vector<Web::HTML::SelectedFile> selected_files;
    auto count = env->GetArrayLength(fds);
    auto fd_values = env->GetIntArrayElements(fds, nullptr);
    for (jsize index = 0; index < count; ++index) {
        auto name_string = static_cast<jstring>(env->GetObjectArrayElement(names, index));
        if (!name_string)
            continue;
        auto name_chars = env->GetStringUTFChars(name_string, nullptr);
        auto name = Utf16String::from_utf8(StringView { name_chars, strlen(name_chars) });
        env->ReleaseStringUTFChars(name_string, name_chars);
        env->DeleteLocalRef(name_string);

        selected_files.append(Web::HTML::SelectedFile(move(name), IPC::File::adopt_fd(fd_values[index])));
    }
    env->ReleaseIntArrayElements(fds, fd_values, JNI_ABORT);

    web_view.file_picker_closed(move(selected_files));
}

// JS-диалоги: Kotlin вернул ответ, страница может продолжать выполнение.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeAlertClosed(JNIEnv*, jobject, jlong instance)
{
    reinterpret_cast<WebViewImplementationNative*>(instance)->alert_closed();
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeConfirmClosed(JNIEnv*, jobject, jlong instance, jboolean accepted)
{
    reinterpret_cast<WebViewImplementationNative*>(instance)->confirm_closed(accepted == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativePromptClosed(JNIEnv* env, jobject, jlong instance, jstring text)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    if (!text) {
        impl->prompt_closed({});
        return;
    }
    auto chars = env->GetStringUTFChars(text, nullptr);
    Optional<Utf16String> response = Utf16String::from_utf8(StringView { chars, strlen(chars) });
    env->ReleaseStringUTFChars(text, chars);
    impl->prompt_closed(response);
}

// id < 0 — список закрыт без выбора.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSelectDropdownClosed(JNIEnv*, jobject, jlong instance, jlong request_id, jint item_id)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    Optional<u32> selected;
    if (item_id >= 0)
        selected = static_cast<u32>(item_id);
    impl->select_dropdown_closed(static_cast<u64>(request_id), selected);
}

// Поля форм: выбор даты/времени вернулся из системного диалога (null — отмена).
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeDatePickerClosed(JNIEnv* env, jobject, jlong instance, jstring value)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    if (!value) {
        impl->date_picker_closed({});
        return;
    }
    auto chars = env->GetStringUTFChars(value, nullptr);
    Optional<Utf16String> picked = Utf16String::from_utf8(StringView { chars, strlen(chars) });
    env->ReleaseStringUTFChars(value, chars);
    impl->date_picker_closed(picked);
}

// Выбор цвета: closed=true — пользователь завершил выбор, иначе это предпросмотр.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeColorPickerUpdate(JNIEnv*, jobject, jlong instance, jint argb, jboolean has_color, jboolean closed)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    auto state = closed == JNI_TRUE ? Web::HTML::ColorPickerUpdateState::Closed : Web::HTML::ColorPickerUpdateState::Update;
    // Цвет приходит как ARGB int: старший бит занят альфой, поэтому «нет цвета» — отдельный флаг.
    if (has_color != JNI_TRUE) {
        impl->color_picker_update({}, state);
        return;
    }
    auto color = Gfx::Color(u8((argb >> 16) & 0xff), u8((argb >> 8) & 0xff), u8(argb & 0xff), u8((argb >> 24) & 0xff));
    impl->color_picker_update(color, state);
}

// Команда «Вставить» из контекстного меню: движок сам решит, куда применить текст.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativePasteFromClipboard(JNIEnv*, jobject, jlong instance)
{
    reinterpret_cast<WebViewImplementationNative*>(instance)->paste_from_clipboard(Web::Clipboard::PasteMode::PlainTextOnly);
}

// Ответ пользователя на запрос разрешения: 0 AllowAlways, 1 AllowOnce, 2 Block, 3 Dismissed, 4 Ignored, 5 Cancelled.
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativePermissionPromptOutcome(JNIEnv*, jobject, jlong instance, jint prompt_id, jint outcome)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    auto callback = impl->take_permission_prompt_callback(prompt_id);
    if (!callback.has_value())
        return;
    auto value = Web::Permissions::PromptOutcome::Dismissed;
    switch (outcome) {
    case 0: value = Web::Permissions::PromptOutcome::AllowAlways; break;
    case 1: value = Web::Permissions::PromptOutcome::AllowOnce; break;
    case 2: value = Web::Permissions::PromptOutcome::Block; break;
    case 3: value = Web::Permissions::PromptOutcome::Dismissed; break;
    case 4: value = Web::Permissions::PromptOutcome::Ignored; break;
    case 5: value = Web::Permissions::PromptOutcome::Cancelled; break;
    default: break;
    }
    callback.value()(value);
}

// Список сохранённых разрешений сайтов (JSON) для экрана управления.
extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeSitePermissionsJson(JNIEnv* env, jobject, jlong instance)
{
    auto* impl = reinterpret_cast<WebViewImplementationNative*>(instance);
    auto json = impl->site_permissions_json();
    return env->NewStringUTF(json.bytes_as_string_view().characters_without_null_termination());
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeRevokeSitePermission(JNIEnv*, jobject, jlong instance, jint entry_index)
{
    reinterpret_cast<WebViewImplementationNative*>(instance)->revoke_site_permission(entry_index);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_nativeResetSitePermissions(JNIEnv*, jobject, jlong instance)
{
    reinterpret_cast<WebViewImplementationNative*>(instance)->reset_site_permissions();
}

// Права сайтов из настроек: список всей обычной сессии и изменение одного решения.
extern "C" JNIEXPORT jstring JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativeAllSitePermissionsJson(JNIEnv* env, jobject)
{
    auto json = WebViewImplementationNative::all_site_permissions_json();
    return env->NewStringUTF(json.bytes_as_string_view().characters_without_null_termination());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativeSetSitePermission(JNIEnv* env, jobject, jstring origin, jstring name, jint decision)
{
    if (!origin || !name)
        return JNI_FALSE;
    auto origin_chars = env->GetStringUTFChars(origin, nullptr);
    auto name_chars = env->GetStringUTFChars(name, nullptr);
    if (!origin_chars || !name_chars) {
        if (origin_chars)
            env->ReleaseStringUTFChars(origin, origin_chars);
        if (name_chars)
            env->ReleaseStringUTFChars(name, name_chars);
        return JNI_FALSE;
    }
    auto ok = WebViewImplementationNative::set_site_permission_for_origin(
        StringView { origin_chars, strlen(origin_chars) },
        StringView { name_chars, strlen(name_chars) },
        decision);
    env->ReleaseStringUTFChars(origin, origin_chars);
    env->ReleaseStringUTFChars(name, name_chars);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativeResetAllSitePermissions(JNIEnv*, jobject)
{
    return WebViewImplementationNative::reset_all_site_permissions_global() ? JNI_TRUE : JNI_FALSE;
}

// HUD-148: presented fps (окно LBSwap из процесса композитора, приходит в UI по IPC).
// -1.0 — данных ещё не было; 0.0 — кадров не было дольше ~1.5 с; иначе fps последнего окна.
// Значение читает Kotlin-тикер WebView раз в секунду и отдаёт странице в window.__lbPresented.
extern "C" JNIEXPORT jdouble JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativePresentedFps(JNIEnv*, jobject);

extern "C" JNIEXPORT jlong JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativePresentedCount(JNIEnv*, jobject);

extern "C" JNIEXPORT jdouble JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativePresentedFps(JNIEnv*, jobject)
{
    if (!WebView::Application::is_initialized())
        return -1.0;
    return WebView::Application::the().presented_fps();
}

extern "C" JNIEXPORT jlong JNICALL
Java_tech_tenlux_ladybird_WebViewImplementation_00024Companion_nativePresentedCount(JNIEnv*, jobject)
{
    if (!WebView::Application::is_initialized())
        return 0;
    return static_cast<jlong>(WebView::Application::the().presented_count());
}
