/*
 * Ladybird Android: единый авторизатор захвата (микрофон+камера) поверх старых
 * per-device классов (тег знает только WebView::CaptureAuthorizer).
 */

#pragma once

#include <AK/Function.h>
#include <AK/HashMap.h>
#include <AK/kmalloc.h>
#include <LibWebView/CaptureAuthorizer.h>
#include "CameraAuthorizerAndroid.h"
#include "MicrophoneAuthorizerAndroid.h"

namespace Ladybird {

// Передаёт запросы движка в старые Android-классы по устройству.
class AndroidCaptureAuthorizer final : public WebView::CaptureAuthorizer {
public:
    AK_ALLOC_WITH_KMALLOC;

    AndroidCaptureAuthorizer();
    virtual ~AndroidCaptureAuthorizer() override = default;

    virtual WebView::CaptureAuthorization authorization(WebView::CaptureDevice device) const override;
    virtual void request_authorization(WebView::CaptureDevice device, Function<void(WebView::CaptureAuthorization)> on_complete) override;
    virtual void open_system_settings(WebView::CaptureDevice device) override;

private:
    AndroidMicrophoneAuthorizer m_microphone;
    AndroidCameraAuthorizer m_camera;
};

}
