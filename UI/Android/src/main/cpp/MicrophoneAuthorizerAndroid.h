#pragma once

#include <AK/Function.h>
#include <AK/HashMap.h>
#include <LibWebView/MicrophoneAuthorizer.h>

namespace Ladybird {

// Системное разрешение Android на микрофон: движок спрашивает его до того,
// как сайт начнёт захват, и для этого зовёт наш authorizer.
class AndroidMicrophoneAuthorizer final : public WebView::MicrophoneAuthorizer {
public:
    AK_ALLOC_WITH_KMALLOC;

    AndroidMicrophoneAuthorizer();
    virtual ~AndroidMicrophoneAuthorizer() override = default;

    virtual WebView::MicrophoneAuthorization authorization() const override;
    virtual void request_authorization(Function<void(WebView::MicrophoneAuthorization)> on_complete) override;
    virtual void open_system_settings() override;

    // Из JNI: Kotlin ответил на запрос системного разрешения.
    static void did_receive_authorization(u64 request_id, int authorization);
    static u64 register_callback(Function<void(WebView::MicrophoneAuthorization)>&&);

private:
    static HashMap<u64, Function<void(WebView::MicrophoneAuthorization)>> s_callbacks;
    static u64 s_next_request_id;
};

}
