/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <LibCore/EventLoop.h>
#include <LibWebView/Application.h>
#include <LibWebView/CanonicalDocument.h>
#include <LibWebView/CanonicalNavigable.h>
#include <LibWebView/CanonicalSessionHistoryEntry.h>
#include <LibWebView/PictureInPictureManager.h>
#include <LibWebView/PictureInPictureWindow.h>
#include <LibWebView/WebContentClient.h>
#include <LibWebView/WebContentPage.h>

namespace WebView {

PictureInPictureManager& PictureInPictureManager::the()
{
    static auto& manager = *new PictureInPictureManager;
    return manager;
}

String PictureInPictureManager::open_window(WebContentPage& requesting_page, CanonicalNavigable& requesting_navigable, CanonicalTraversable& traversable, Gfx::IntSize video_size)
{
    // A page that already has a window replaces it itself, so only other pages are told that they lost theirs.
    if (auto index = index_of_window_for(requesting_page); index.has_value())
        retire_window(*index);

    // Test mode loads unrelated pages side by side, so there they do not take the window from one another.
    if (Application::web_content_options().is_test_mode == IsTestMode::No) {
        while (!m_windows.is_empty()) {
            auto page = m_windows.last().page;
            retire_window(m_windows.size() - 1);
            if (page->is_open())
                page->async_picture_in_picture_window_did_close(false);
        }
    }

    auto window = Application::the().create_picture_in_picture_window(requesting_page, traversable, video_size);
    if (!window)
        return {};
    window->act_for_document(requesting_navigable.active_document());

    window->on_resize = [this, window = window.ptr()](Gfx::IntSize size) {
        if (auto index = index_of(*window); index.has_value() && m_windows[*index].page->is_open())
            m_windows[*index].page->async_picture_in_picture_window_did_resize(size);
    };
    window->on_close = [this, window = window.ptr()](auto video_keeps_playing) {
        window_did_close(*window, video_keeps_playing);
    };
    window->on_page_close = [this, window = window.ptr()] {
        window_page_did_close(*window);
    };

    auto& opened_window = *window;
    m_windows.append({ requesting_page, requesting_navigable, requesting_navigable.active_document(), window.release_nonnull() });
    requesting_page.async_did_open_picture_in_picture_window(opened_window.size());
    return opened_window.handle();
}

// Вариант A (Android): системный PiP открывает Activity, отдельного окна-страницы нет; движок создал
// JS-окно. Регистрируем заглушку за страницей, чтобы close_all_windows/close_window доходили до движка
// (async_picture_in_picture_window_did_close). Запись одна на страницу; повторный request заменяет заглушку.
void PictureInPictureManager::register_platform_window(WebContentPage& page, NonnullOwnPtr<PictureInPictureWindow> window)
{
    if (auto index = index_of_window_for(page); index.has_value()) {
        m_windows[*index].window = move(window);
        m_windows[*index].platform_owned = true;
        return;
    }
    m_windows.append({ page, {}, {}, move(window), true });
    m_active_platform_page = page;
}

// Вариант A (Android): onPictureInPictureModeChanged(false) — Activity вышла из системного PiP (после запроса
// движка page_did_exit_picture_in_picture или системного закрытия X/свайп/Back). Сообщаем движку отдельным IPC
// (picture_in_picture_exit_completed) — вне exec-контекста клика он диспатчит leavepictureinpicture, сбросит
// pictureInPictureElement/document.pictureInPictureWindow и резолвит exit-промис. Здесь же убираем платформенную
// заглушку окна на стороне UI. close_all_windows() выше не звать: он шлёт window_did_close и в /open_window
// движка и в UI-заглушке спутает двухфазный выход (двойной leave/сброс).
void PictureInPictureManager::platform_exit_completed()
{
    static bool completing = false;
    if (completing)
        return;
    completing = true;
    // Страница могла быть уже убрана из m_windows (did_exit_picture_in_picture -> close_window ретайрит
    // заглушку до того, как система дошлёт onPictureInPictureModeChanged(false)), поэтому шлём IPC по
    // сохранённой на время PiP-сессии странице.
    auto page = m_active_platform_page;
    m_active_platform_page = nullptr;
    for (size_t index = m_windows.size(); index-- > 0;) {
        if (m_windows[index].platform_owned) {
            retire_window(index);
        }
    }
    // Защита: страница могла закрыться до того, как система дошла до onPictureInPictureModeChanged(false).
    if (page && page->is_open())
        page->async_picture_in_picture_exit_completed();
    completing = false;
}

void PictureInPictureManager::platform_enter_completed()
{
    // Android: onPictureInPictureModeChanged(true) — Activity действительно вошла в системный PiP после запроса
    // движка. Сообщаем движку отдельным IPC (вне exec-контекста клика): он создаёт platform-окно, ставит элемент,
    // диспатчит enterpictureinpicture и резолвит промис. Платформенную заглушку регистрирует did_request_picture_in_picture.
    for (auto const& entry : m_windows) {
        if (entry.platform_owned && entry.page->is_open()) {
            entry.page->async_picture_in_picture_enter_completed();
            return;
        }
    }
}

void PictureInPictureManager::close_window(WebContentPage& page)
{
    if (auto index = index_of_window_for(page); index.has_value())
        retire_window(*index);
}

// A page that is closed before its process unloads it never runs the unloading steps that close its window's page, so
// that page is closed here, or it would keep the process running.
void PictureInPictureManager::close_window_and_its_page(WebContentPage& page)
{
    auto index = index_of_window_for(page);
    if (!index.has_value())
        return;
    m_windows[*index].window->close_page();
    retire_window(*index);
}

void PictureInPictureManager::close_all_windows()
{
    m_active_platform_page = nullptr;
    // The system closed PiP (user tapped X or Activity.exitPictureInPictureMode): tell the engine each open
    // window is gone (window_did_close -> fire leavepictureinpicture and clear the picture-in-picture element).
    // Windows live in m_windows one per page, so close them one by one (window_did_close removes it from the list).
    while (!m_windows.is_empty()) {
        auto& window = m_windows.last().window;
        window_did_close(*window, PictureInPictureWindow::VideoKeepsPlaying::No);
        if (m_windows.is_empty() || m_windows.last().window.ptr() == window.ptr())
            break;
    }
}

void PictureInPictureManager::video_size_did_change(WebContentPage& page, Gfx::IntSize video_size)
{
    if (auto index = index_of_window_for(page); index.has_value())
        m_windows[*index].window->set_video_size(video_size);
}

// A document with a window open may replace it without user activation, until the window closes.
bool PictureInPictureManager::document_has_open_window(CanonicalNavigable const& navigable) const
{
    return any_of(m_windows, [&](auto const& window) {
        return window.navigable.ptr() == &navigable && window.document_is_active();
    });
}

// A window closes once the document it was opened for is no longer active, as that document's unloading steps close it.
void PictureInPictureManager::active_documents_did_change()
{
    for (size_t index = m_windows.size(); index-- > 0;) {
        if (m_windows[index].document_is_active())
            continue;
        auto page = m_windows[index].page;
        retire_window(index);
        if (page->is_open())
            page->async_picture_in_picture_window_did_close(false);
    }
}

bool PictureInPictureManager::Window::document_is_active() const
{
    if (!navigable || !document)
        return false;
    auto const& entry = navigable->active_session_history_entry();
    return entry && entry->document_state->document == document.ptr();
}

Optional<size_t> PictureInPictureManager::index_of_window_for(WebContentPage const& page) const
{
    return m_windows.find_first_index_if([&](auto const& window) { return window.page.ptr() == &page; });
}

Optional<size_t> PictureInPictureManager::index_of(PictureInPictureWindow const& window) const
{
    return m_windows.find_first_index_if([&](auto const& entry) { return entry.window.ptr() == &window; });
}

// The page that a window shows outlives the window's place as another page's window, so a retired window stays hidden
// until the page that it shows has closed. Its process decides when that is, so the window leaves the tab now.
void PictureInPictureManager::retire_window(size_t index)
{
    auto window = m_windows.take(index).window;
    window->hide();
    window->leave_owners_tab();
    m_retired_windows.append(move(window));
}

// The window is gone as soon as the user closes it, and its page only learns of that after, so a page that is busy or
// misbehaves cannot keep it open, or replace it as the window it has open.
void PictureInPictureManager::window_did_close(PictureInPictureWindow& window, PictureInPictureWindow::VideoKeepsPlaying video_keeps_playing)
{
    auto index = index_of(window);
    if (!index.has_value())
        return;
    auto page = m_windows[*index].page;
    retire_window(*index);

    if (page->is_open())
        page->async_picture_in_picture_window_did_close(video_keeps_playing == PictureInPictureWindow::VideoKeepsPlaying::No);
}

void PictureInPictureManager::window_page_did_close(PictureInPictureWindow& window)
{
    if (auto index = index_of(window); index.has_value()) {
        m_closed_windows.append(m_windows.take(*index).window);
    } else if (auto index = m_retired_windows.find_first_index_if([&](auto const& retired_window) { return retired_window.ptr() == &window; }); index.has_value()) {
        m_closed_windows.append(m_retired_windows.take(*index));
    }

    // The window's page closes from within a callback of its view, so the window is destroyed once that returns. The
    // event loop may never get to this, so the window stays here for destroy_all_windows() to find.
    Core::deferred_invoke([this] {
        auto closed_windows = exchange(m_closed_windows, {});
    });
}

void PictureInPictureManager::destroy_all_windows()
{
    // Destroying a window's view closes its page, which comes back here, so the windows leave their lists first.
    auto windows = exchange(m_windows, {});
    auto retired_windows = exchange(m_retired_windows, {});
    auto closed_windows = exchange(m_closed_windows, {});
}

}
