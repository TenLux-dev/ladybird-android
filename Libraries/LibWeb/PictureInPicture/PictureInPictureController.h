/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/Optional.h>
#include <AK/Variant.h>
#include <AK/Vector.h>
#include <LibGC/Cell.h>
#include <LibGC/CellAllocator.h>
#include <LibGfx/Size.h>
#include <LibWeb/Export.h>
#include <LibWeb/Forward.h>
#include <LibWeb/PictureInPicture/PictureInPictureWindow.h>

namespace Web::PictureInPicture {

// Runs the steps that the spec enqueues to a traversable navigable's picture-in-picture parallel queue, and tracks
// the window that the UI process shows for this page. The UI shows a single window, so a page has at most one open.
class WEB_API PictureInPictureController final : public GC::Cell {
    GC_CELL(PictureInPictureController, GC::Cell);
    GC_DECLARE_ALLOCATOR(PictureInPictureController);

public:
    bool has_picture_in_picture_support() const { return m_has_picture_in_picture_support; }
    void set_has_picture_in_picture_support(bool has_support) { m_has_picture_in_picture_support = has_support; }

    void enqueue_request(HTML::HTMLVideoElement&, WebIDL::Promise&);
    void enqueue_exit(DOM::Document&, GC::Ptr<WebIDL::Promise>);
    void enqueue_close_window(PictureInPictureWindow&);

    void did_open_window(Gfx::IntSize window_size);
    void window_did_resize(Gfx::IntSize);
    void video_size_did_change(HTML::HTMLVideoElement&, Gfx::IntSize);
    void window_did_close(bool pause_video);

    // Вариант A (Android): системный PiP открывает сама Activity, окна-страницы нет, но движок создаёт
    // JS-объект окна (document.pictureInPictureWindow) — регистрируем его как открытое (без player-DOM).
    void platform_window_did_open(GC::Ref<PictureInPictureWindow>, DOM::Document&);

    // Вариант A (Android): UI подтвердил отдельным IPC (picture_in_picture_enter_completed), что Activity
    // вошла в системный PiP после запроса движка (page_did_request_picture_in_picture). Здесь — вне
    // exec-контекста клика — создаём platform-окно, ставим элемент, platform_window_did_open, диспатчим
    // enterpictureinpicture и резолвим промис (всё в задаче от этого IPC).
    void platform_enter_completed();
    // Вариант A (Android): запоминаем video+промис и просим UI войти в системный PiP. Окно/событие/резолв —
    // только из platform_enter_completed. Промис добавляется в pending-список видео (disable-шаги могут его отклонить).
    void enqueue_platform_enter(HTML::HTMLVideoElement&, WebIDL::Promise&);
    bool has_pending_platform_enter() const { return m_pending_platform_enter.has_value(); }

    // Вариант A (Android): выход по запросу страницы (document.exitPictureInPicture). Движок НЕ исполняет
    // leave/сброс/резолв синхронно (это exec-контекст клика -> SIGABRT): запоминаем document+промис и просим
    // UI выйти из системного PiP. leave, сброс элемента/окна и резолв промиса приходят из platform_exit_completed (задача от IPC).
    void enqueue_platform_exit(DOM::Document&, GC::Ptr<WebIDL::Promise>);
    bool has_pending_platform_exit() const { return m_pending_platform_exit.has_value(); }
    // Вариант A (Android): UI отдельным IPC (picture_in_picture_exit_completed) подтвердил, что Activity вышла
    // из системного PiP (после запроса движка page_did_exit_picture_in_picture или системного закрытия).
    // Здесь — вне exec-контекста — диспатчим leavepictureinpicture (PictureInPictureEvent с окном),
    // сбрасываем элемент и document.pictureInPictureWindow в null, резолвим exit-промис, закрываем окно.
    void platform_exit_completed();

    bool is_waiting_for_window_to_open() const { return m_window_awaiting_open.has_value(); }
    bool has_open_window() const { return m_open_window != nullptr; }
    GC::Ptr<PictureInPictureWindow> open_window() const { return m_open_window; }

private:
    explicit PictureInPictureController(Page&);

    virtual void visit_edges(Cell::Visitor&) override;

    struct Request {
        GC::Ref<HTML::HTMLVideoElement> video;
        GC::Ref<WebIDL::Promise> promise;

        void visit_edges(GC::Cell::Visitor& visitor)
        {
            visitor.visit(video);
            visitor.visit(promise);
        }
    };

    struct Exit {
        GC::Ref<DOM::Document> document;
        GC::Ptr<WebIDL::Promise> promise;

        void visit_edges(GC::Cell::Visitor& visitor)
        {
            visitor.visit(document);
            visitor.visit(promise);
        }
    };

    struct CloseWindow {
        GC::Ref<PictureInPictureWindow> window;

        void visit_edges(GC::Cell::Visitor& visitor) { visitor.visit(window); }
    };

    struct UserInterfaceClosedWindow {
        GC::Ref<PictureInPictureWindow> window;

        void visit_edges(GC::Cell::Visitor& visitor) { visitor.visit(window); }
    };

    // Вариант A (Android): вход в системный PiP запрошен, но UI ещё не подтвердил (отдельный IPC).
    struct PlatformEnter {
        GC::Ref<HTML::HTMLVideoElement> video;
        GC::Ref<WebIDL::Promise> promise;

        void visit_edges(GC::Cell::Visitor& visitor)
        {
            visitor.visit(video);
            visitor.visit(promise);
        }
    };

    // Вариант A (Android): выход по запросу страницы запрошен, но UI ещё не подтвердил выход из системного PiP
    // (отдельный IPC picture_in_picture_exit_completed). document+промис ждут, пока UI развернёт Activity.
    struct PlatformExit {
        GC::Ref<DOM::Document> document;
        GC::Ptr<WebIDL::Promise> promise;

        void visit_edges(GC::Cell::Visitor& visitor)
        {
            visitor.visit(document);
            visitor.visit(promise);
        }
    };

    using Operation = Variant<Request, Exit, CloseWindow, UserInterfaceClosedWindow>;

    struct WindowAwaitingOpen {
        Request request;
        GC::Ref<HTML::LocalTraversableNavigable> traversable;

        void visit_edges(GC::Cell::Visitor&);
    };

    enum class WindowIsOpenInUserInterface : bool {
        No,
        Yes,
    };

    void enqueue(Operation);
    void process_pending_operations();

    void run_request_steps(Request const&);
    void run_exit_steps(DOM::Document&, GC::Ptr<WebIDL::Promise>, WindowIsOpenInUserInterface);
    void close_window(PictureInPictureWindow&, WindowIsOpenInUserInterface);

    GC::Ref<Page> m_page;
    bool m_has_picture_in_picture_support { false };

    Vector<Operation> m_pending_operations;
    Optional<WindowAwaitingOpen> m_window_awaiting_open;
    Optional<PlatformEnter> m_pending_platform_enter;
    Optional<PlatformExit> m_pending_platform_exit;

    GC::Ptr<PictureInPictureWindow> m_open_window;
};

void run_unloading_cleanup_steps(DOM::Document&);

}
