/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/NonnullOwnPtr.h>
#include <AK/NonnullRefPtr.h>
#include <AK/Optional.h>
#include <AK/String.h>
#include <AK/Types.h>
#include <AK/Vector.h>
#include <AK/WeakPtr.h>
#include <AK/kmalloc.h>
#include <LibGfx/Size.h>
#include <LibWebCommon/Page/PageId.h>
#include <LibWebView/Forward.h>
#include <LibWebView/PictureInPictureWindow.h>

namespace WebView {

// Owns the Picture-in-Picture windows the browser shows, each with the page whose video it shows, and the document of
// that video. A page that opens a window takes it from any other page that had one. A window shows a page of its own,
// which the requesting page created in its process.
class WEBVIEW_API PictureInPictureManager {
public:
    AK_ALLOC_WITH_KMALLOC;

    static PictureInPictureManager& the();

    // Returns the window's handle, or an empty string when no window could be opened.
    String open_window(WebContentPage& requesting_page, CanonicalNavigable& requesting_navigable, CanonicalTraversable&, Gfx::IntSize video_size);
    // Вариант A (Android): системный PiP открывает Activity; отдельного окна-страницы нет, но движок
    // создал JS-окно и ждёт маршрутизации выхода. Регистрируем заглушку-окно за страницей, чтобы
    // close_all_windows / close_window реально передавали window_did_close в движок.
    void register_platform_window(WebContentPage&, NonnullOwnPtr<PictureInPictureWindow>);
    void close_window(WebContentPage&);
    void close_window_and_its_page(WebContentPage&);
    void video_size_did_change(WebContentPage&, Gfx::IntSize);

    // Android: система сообщила (onPictureInPictureModeChanged(true)), что Activity вошла в системный PiP после
    // запроса движка (page_did_request_picture_in_picture). Сообщаем движку отдельным IPC
    // (picture_in_picture_enter_completed) — он создаёт JS-окно, диспатчит enterpictureinpicture и резолвит промис.
    void platform_enter_completed();

    // Android: система сообщила (onPictureInPictureModeChanged(false)), что Activity вышла из системного PiP
    // (после запроса движка page_did_exit_picture_in_picture или системного закрытия X/свайп/Back). Сообщаем
    // движку отдельным IPC (picture_in_picture_exit_completed) — вне exec-контекста клика он диспатчит
    // leavepictureinpicture, сбросит pictureInPictureElement/document.pictureInPictureWindow и резолвит
    // exit-промис — и убираем платформенную заглушку окна на стороне UI.
    void platform_exit_completed();

    // Системный PiP закрылся (пользователь нажал «Закрыть», Activity вышла из PiP): сообщаем движку,
    // что окна больше нет (fire leavepictureinpicture, сброс элемента).
    void close_all_windows();

    // Windows need the application to be destroyed, and this manager outlives it, so the application ends them first.
    void destroy_all_windows();

    bool document_has_open_window(CanonicalNavigable const&) const;
    void active_documents_did_change();

private:
    struct Window {
        NonnullRefPtr<WebContentPage> page;
        WeakPtr<CanonicalNavigable> navigable;
        WeakPtr<CanonicalDocument> document;
        NonnullOwnPtr<PictureInPictureWindow> window;

        bool document_is_active() const;
        // Вариант A (Android): заглушка системного PiP-окна.
        bool platform_owned { false };
    };

    Optional<size_t> index_of_window_for(WebContentPage const&) const;
    Optional<size_t> index_of(PictureInPictureWindow const&) const;
    void retire_window(size_t index);
    void window_did_close(PictureInPictureWindow&, PictureInPictureWindow::VideoKeepsPlaying);
    void window_page_did_close(PictureInPictureWindow&);

    Vector<Window> m_windows;
    Vector<NonnullOwnPtr<PictureInPictureWindow>> m_retired_windows;
    Vector<NonnullOwnPtr<PictureInPictureWindow>> m_closed_windows;

    // Android: страница, у которой открыт системный PiP (запомнена на время жизни PiP-сессии,
    // чтобы подтверждение выхода дошло до движка и после того, как заглушка окна убрана из m_windows).
    RefPtr<WebContentPage> m_active_platform_page;
};

}
