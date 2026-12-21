#pragma once

#include <AK/Function.h>
#include <AK/HashMap.h>
#include <LibWebView/CameraAuthorizer.h>

namespace Ladybird {

class AndroidCameraAuthorizer final : public WebView::CameraAuthorizer {
public:
    AndroidCameraAuthorizer();
    virtual ~AndroidCameraAuthorizer() override = default;

    virtual WebView::CameraAuthorization authorization() const override;
    virtual void request_authorization(Function<void(WebView::CameraAuthorization)> on_complete) override;
    virtual void open_system_settings() override;

    static u64 register_callback(Function<void(WebView::CameraAuthorization)>&& callback);
    static void did_receive_authorization(u64 request_id, int authorization);

private:
    static HashMap<u64, Function<void(WebView::CameraAuthorization)>> s_callbacks;
    static u64 s_next_request_id;
};

}
