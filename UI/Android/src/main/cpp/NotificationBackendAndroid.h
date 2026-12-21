#pragma once

#include <LibWebView/NotificationBackend.h>

namespace Ladybird {

// Показ уведомлений сайта через системную шторку Android.
class AndroidNotificationBackend final : public WebView::NotificationBackend {
public:
    AK_ALLOC_WITH_KMALLOC;

    AndroidNotificationBackend() = default;
    virtual ~AndroidNotificationBackend() override = default;

    virtual void show(WebView::PlatformNotification const&) override;
    virtual void close(u64 id) override;
    virtual bool os_authorization_is_undetermined() const override;

    // Вызываются из JNI, когда пользователь взаимодействует с уведомлением.
    static void dispatch_shown(u64 id);
    static void dispatch_failed(u64 id);
    static void dispatch_clicked(u64 id);
    static void dispatch_closed(u64 id, bool by_user);

    static AndroidNotificationBackend* instance();
    static void set_instance(AndroidNotificationBackend*);
};

}
