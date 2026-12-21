#pragma once

#include <AK/Function.h>
#include <AK/HashMap.h>
#include <AK/NonnullOwnPtr.h>
#include <LibCore/GeolocationProvider.h>

namespace Ladybird {

// Android-провайдер геолокации: движок спрашивает координаты, а мы идём в
// LocationManager через Kotlin-мост LocationBridge.
class AndroidGeolocationProvider final : public Core::GeolocationProvider {
public:
    AK_ALLOC_WITH_KMALLOC;

    static NonnullOwnPtr<AndroidGeolocationProvider> create();
    virtual ~AndroidGeolocationProvider() override = default;

    virtual ErrorOr<RequestId, Core::GeolocationError> request_current_position(SuccessCallback on_success, ErrorCallback on_error) override;
    virtual void cancel_current_position_request(RequestId) override;
    virtual ErrorOr<WatchId, Core::GeolocationError> start_watching_position(SuccessCallback on_success, ErrorCallback on_error) override;
    virtual void stop_watching_position(WatchId) override;

    virtual Core::GeolocationAuthorization authorization() const override;

    // Вызываются из JNI, когда Kotlin отдаёт координаты или ошибку.
    static void did_receive_position(u64 id, bool is_watch, double latitude, double longitude, double accuracy);
    static void did_fail(u64 id, bool is_watch, int error_type, StringView message);
    // Разрешение системы изменилось: движок ждёт этот сигнал, чтобы отпустить отложенные запросы.
    static void did_change_authorization(int authorization);

private:
    AndroidGeolocationProvider() = default;

    static Optional<Core::GeolocationAuthorization> authorization_from_java();

    HashMap<RequestId, SuccessCallback> m_position_callbacks;
    HashMap<RequestId, ErrorCallback> m_position_error_callbacks;
    HashMap<WatchId, SuccessCallback> m_watch_callbacks;
    HashMap<WatchId, ErrorCallback> m_watch_error_callbacks;
    u64 m_next_id { 1 };

    static AndroidGeolocationProvider* s_instance;
};

bool android_geolocation_provider_is_available();
ErrorOr<NonnullOwnPtr<Core::GeolocationProvider>> create_android_geolocation_provider();

}
