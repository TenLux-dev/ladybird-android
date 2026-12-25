#pragma once

#include <AK/Function.h>
#include <LibWebView/MediaSessionCoordinator.h>

namespace Ladybird {

// Медиа-сессия Android: сейчас играет страница — показываем уведомление в шторке
// с обложкой/названием и кнопками play/pause/next/prev, а нажатия возвращаем в движок.
class AndroidMediaSessionBackend final : public WebView::MediaSessionPlatformBackend {
public:
    AK_ALLOC_WITH_KMALLOC;

    AndroidMediaSessionBackend();
    virtual ~AndroidMediaSessionBackend() override = default;

    virtual void update(Optional<WebView::NowPlayingState> const&) override;

    // Из JNI: пользователь нажал кнопку в уведомлении/на наушниках.
    static void dispatch_action(int action);
};

}
