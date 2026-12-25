/*
 * Ladybird Android: единый авторизатор захвата (микрофон+камера).
 * // Android: старые per-device классы сохранены без изменений; здесь — прокси.
 */

#include "AndroidCaptureAuthorizer.h"

namespace Ladybird {

AndroidCaptureAuthorizer::AndroidCaptureAuthorizer() = default;

WebView::CaptureAuthorization AndroidCaptureAuthorizer::authorization(WebView::CaptureDevice device) const
{
    switch (device) {
    case WebView::CaptureDevice::Microphone:
        return static_cast<WebView::CaptureAuthorization>(static_cast<u8>(m_microphone.authorization()));
    case WebView::CaptureDevice::Camera:
        return static_cast<WebView::CaptureAuthorization>(static_cast<u8>(m_camera.authorization()));
    }
    VERIFY_NOT_REACHED();
}

void AndroidCaptureAuthorizer::request_authorization(WebView::CaptureDevice device, Function<void(WebView::CaptureAuthorization)> on_complete)
{
    switch (device) {
    case WebView::CaptureDevice::Microphone:
        m_microphone.request_authorization([on_complete = move(on_complete)](WebView::MicrophoneAuthorization value) mutable {
            on_complete(static_cast<WebView::CaptureAuthorization>(static_cast<u8>(value)));
        });
        return;
    case WebView::CaptureDevice::Camera:
        m_camera.request_authorization([on_complete = move(on_complete)](WebView::CameraAuthorization value) mutable {
            on_complete(static_cast<WebView::CaptureAuthorization>(static_cast<u8>(value)));
        });
        return;
    }
    VERIFY_NOT_REACHED();
}

void AndroidCaptureAuthorizer::open_system_settings(WebView::CaptureDevice device)
{
    switch (device) {
    case WebView::CaptureDevice::Microphone:
        m_microphone.open_system_settings();
        return;
    case WebView::CaptureDevice::Camera:
        m_camera.open_system_settings();
        return;
    }
    VERIFY_NOT_REACHED();
}

}
