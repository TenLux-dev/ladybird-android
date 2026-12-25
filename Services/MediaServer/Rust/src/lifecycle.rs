/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! MediaServer lifecycle across controller and renderer connections.
//!
//! Upstream expects a single controller and exits as soon as that controller goes away, or the last renderer does.
//! On Android the service can be bound again while the old controller is still going away: the new controller must
//! take over the running process instead of starting a second media server. `LifecyclePolicy` selects between the
//! upstream `Immediate` behaviour and the Android `Grace` behaviour, where the process stays alive for a while with
//! no controller.

use crate::connection_from_client::ProcessHooks;
use crate::connection_from_controller::ConnectionFromController;
use ak::time::Duration;
use libcore_rust::event_loop_handle::{EventLoopHandle, Timer};
use std::cell::RefCell;
use std::rc::Rc;

#[derive(Clone, Copy)]
pub enum LifecyclePolicy {
    /// Upstream behaviour: controller removal ends the process immediately, and so does the last renderer leaving.
    Immediate,
    /// Stay alive for the given grace period after the last controller goes away, so that a new controller can
    /// take over. Any number of controllers may be connected at once; the process exits only when none is left
    /// and the grace period has expired.
    Grace(Duration),
}

struct LifecycleState {
    // In registration order. The registry owns the controllers: upstream kept its single controller in a
    // thread-local, and with several controllers the registry is that owner. A controller removes its entry in
    // controller_died() before its last strong reference goes away.
    controllers: Vec<Rc<ConnectionFromController>>,
    exit_timer: Option<Timer>,
}

impl LifecycleState {
    fn has_live_controllers(&self) -> bool {
        !self.controllers.is_empty()
    }

    fn cancel_exit_timer(&mut self) {
        if let Some(timer) = self.exit_timer.take() {
            timer.stop();
            ak::dbgln!("MediaServer: new controller; exit timer cancelled");
        }
    }
}

thread_local! {
    static LIFECYCLE: RefCell<LifecycleState> = const {
        RefCell::new(LifecycleState { controllers: Vec::new(), exit_timer: None })
    };
}

/// The most recently registered controller that is still alive. Audio/VideoDecoderServer transport requests are
/// sent to it.
pub(crate) fn find_controller() -> Option<Rc<ConnectionFromController>> {
    LIFECYCLE.with_borrow(|state| state.controllers.last().cloned())
}

/// Registers a newly connected controller. In Grace mode this also cancels a pending exit timer.
pub(crate) fn register_controller(controller: &Rc<ConnectionFromController>) {
    LIFECYCLE.with_borrow_mut(|state| {
        state.controllers.push(Rc::clone(controller));
        state.cancel_exit_timer();
    });
}

fn arm_exit_timer_once(event_loop: EventLoopHandle, hooks: ProcessHooks, grace_period: Duration) {
    LIFECYCLE.with_borrow_mut(|state| {
        // A pending timer is never restarted: a new controller cancels it, and repeated renderer or controller
        // disconnects must not push the original deadline further away.
        if state.exit_timer.is_some() {
            return;
        }
        let terminate_immediately = hooks.terminate_immediately;
        let timer = Timer::create_single_shot(event_loop, grace_period, move || {
            ak::dbgln!("MediaServer: grace expired; exiting");
            terminate_immediately(0);
        });
        timer.start();
        state.exit_timer = Some(timer);
        ak::dbgln!(
            "MediaServer: no controller left; will exit in {} ms",
            grace_period.to_milliseconds()
        );
    });
}

fn cancel_exit_timer() {
    LIFECYCLE.with_borrow_mut(LifecycleState::cancel_exit_timer);
}

/// Called after a controller has been removed from the registry and its pending transport requests have been failed.
pub(crate) fn controller_died(
    controller: &ConnectionFromController,
    event_loop: &EventLoopHandle,
    hooks: ProcessHooks,
) {
    let controllers_remain = LIFECYCLE.with_borrow_mut(|state| {
        let pointer = std::ptr::from_ref(controller);
        state.controllers.retain(|registered| !std::ptr::eq(Rc::as_ptr(registered), pointer));
        state.has_live_controllers()
    });

    match hooks.lifecycle {
        LifecyclePolicy::Immediate => (hooks.terminate_immediately)(0),
        LifecyclePolicy::Grace(grace_period) => {
            if controllers_remain {
                cancel_exit_timer();
            } else {
                arm_exit_timer_once(event_loop.clone(), hooks, grace_period);
            }
        }
    }
}

/// Called after a renderer has been removed. In Grace mode renderers do not decide the process's fate: it lives as
/// long as a controller is registered, and after the last controller goes away the same single-shot timer runs out.
/// A repeated call while that timer is pending does nothing.
pub(crate) fn schedule_exit_if_no_controllers(event_loop: &EventLoopHandle, hooks: ProcessHooks) {
    let LifecyclePolicy::Grace(grace_period) = hooks.lifecycle else {
        return;
    };
    let has_controllers = LIFECYCLE.with_borrow(|state| state.has_live_controllers());
    if has_controllers {
        return;
    }
    arm_exit_timer_once(event_loop.clone(), hooks, grace_period);
}

#[cfg(test)]
pub(crate) fn exit_timer_is_armed() -> bool {
    LIFECYCLE.with_borrow(|state| state.exit_timer.is_some())
}

#[cfg(test)]
pub(crate) fn reset_for_tests() {
    LIFECYCLE.with_borrow_mut(|state| {
        state.controllers.clear();
        if let Some(timer) = state.exit_timer.take() {
            timer.stop();
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::connection_from_client::{ConnectionFromClient, find_connection};
    use crate::sinks::audio_output_factory::AudioOutputFactory;
    use ak::error::ErrorOr;
    use libaudio_rust::output_session::OutputSession;
    use libcore_rust::test_support::ManuallyPumpedEventLoop;
    use libipc_rust::transport::Transport;
    use std::cell::Cell;
    use std::sync::{Arc, Mutex};
    use std::time::{Duration as StdDuration, Instant};

    thread_local! {
        static TERMINATION_STATUS: Cell<Option<i32>> = const { Cell::new(None) };
    }

    // A unit test runs on a thread of the test process, so it records the termination instead of ending the process.
    fn terminate_immediately(status: i32) {
        TERMINATION_STATUS.with(|termination_status| termination_status.set(Some(status)));
    }

    fn termination_status() -> Option<i32> {
        TERMINATION_STATUS.with(Cell::get)
    }

    fn take_termination_status() -> Option<i32> {
        TERMINATION_STATUS.with(Cell::take)
    }

    fn create_audio_output_factory(_: &Arc<OutputSession>) -> Arc<AudioOutputFactory> {
        AudioOutputFactory::create_null()
    }

    fn test_hooks(lifecycle: LifecyclePolicy) -> ProcessHooks {
        ProcessHooks {
            terminate_immediately,
            create_audio_output_factory,
            lifecycle,
        }
    }

    fn grace(milliseconds: i64) -> LifecyclePolicy {
        LifecyclePolicy::Grace(Duration::from_milliseconds(milliseconds))
    }

    // The server's event loop and its connections, which are let go of before the loop.
    struct TestServer {
        event_loop: Arc<ManuallyPumpedEventLoop>,
        // Keeps the other ends of the connections open so that they do not disconnect behind the test's back.
        peer_handles: RefCell<Vec<Box<dyn std::any::Any>>>,
    }

    impl TestServer {
        fn create() -> Self {
            assert!(take_termination_status().is_none());
            Self {
                event_loop: ManuallyPumpedEventLoop::create(),
                peer_handles: RefCell::new(Vec::new()),
            }
        }

        fn handle(&self) -> EventLoopHandle {
            self.event_loop.handle()
        }

        fn keep_peer_handle(&self, handle: impl std::any::Any + 'static) {
            self.peer_handles.borrow_mut().push(Box::new(handle));
        }

        fn connect_controller(&self, policy: LifecyclePolicy) -> Rc<ConnectionFromController> {
            let (transport, peer_handle) = Transport::create_paired().unwrap();
            self.keep_peer_handle(peer_handle);
            ConnectionFromController::create(transport, self.handle(), test_hooks(policy))
        }

        fn connect_renderer(&self, policy: LifecyclePolicy) -> Rc<ConnectionFromClient> {
            let (transport, peer_handle) = Transport::create_paired().unwrap();
            self.keep_peer_handle(peer_handle);
            ConnectionFromClient::create(transport, self.handle(), test_hooks(policy))
        }

        fn pump(&self) -> usize {
            self.event_loop.pump()
        }

        fn pump_waiting_for_tasks(&self, timeout: Duration) -> usize {
            self.event_loop.pump_waiting_for_tasks(timeout)
        }

        fn pump_until(&self, condition: impl FnMut() -> bool, timeout: Duration) -> bool {
            self.event_loop.pump_until(condition, timeout)
        }
    }

    impl Drop for TestServer {
        fn drop(&mut self) {
            crate::connection_from_client::clear_connections_for_tests();
            reset_for_tests();
            self.event_loop.pump();
            take_termination_status();
        }
    }

    #[test]
    fn immediate_policy_keeps_upstream_exit_behaviour() {
        let server = TestServer::create();
        let controller = server.connect_controller(LifecyclePolicy::Immediate);
        let renderer = server.connect_renderer(LifecyclePolicy::Immediate);
        let renderer_id = renderer.client_id();

        // Upstream exits when the last renderer goes away, even though the controller is still connected.
        renderer.die();
        assert!(find_connection(renderer_id).is_none());
        assert_eq!(take_termination_status(), Some(0));

        controller.die();
        assert!(find_controller().is_none());
        assert_eq!(take_termination_status(), Some(0));
    }

    #[test]
    fn grace_keeps_the_server_for_the_remaining_controller() {
        let server = TestServer::create();
        let policy = grace(50);
        let first = server.connect_controller(policy);
        let second = server.connect_controller(policy);
        assert!(Rc::ptr_eq(&find_controller().unwrap(), &second));

        first.die();
        assert!(find_controller().is_some());
        assert_eq!(take_termination_status(), None);
        server.pump_waiting_for_tasks(Duration::from_milliseconds(100));
        assert_eq!(take_termination_status(), None);

        second.die();
        assert!(find_controller().is_none());
        assert_eq!(take_termination_status(), None);
        server.pump_waiting_for_tasks(Duration::from_milliseconds(20));
        assert_eq!(take_termination_status(), None);
        assert!(server.pump_until(|| termination_status().is_some(), Duration::from_seconds(5)));
        assert_eq!(take_termination_status(), Some(0));
    }

    #[test]
    fn find_controller_returns_the_most_recent_live_controller() {
        let server = TestServer::create();
        let policy = grace(50);
        let first = server.connect_controller(policy);
        let second = server.connect_controller(policy);
        assert!(Rc::ptr_eq(&find_controller().unwrap(), &second));

        second.die();
        assert!(Rc::ptr_eq(&find_controller().unwrap(), &first));
        assert_eq!(take_termination_status(), None);

        first.die();
        assert!(find_controller().is_none());
    }

    #[test]
    fn new_controller_during_grace_cancels_the_exit_timer() {
        let server = TestServer::create();
        let first = server.connect_controller(grace(50));
        first.die();
        assert!(exit_timer_is_armed());

        let second = server.connect_controller(grace(50));
        assert!(!exit_timer_is_armed());
        assert!(Rc::ptr_eq(&find_controller().unwrap(), &second));

        // The cancelled timer must not fire after its original deadline.
        server.pump_waiting_for_tasks(Duration::from_milliseconds(100));
        assert_eq!(take_termination_status(), None);

        // A later disconnect still arms a fresh timer.
        second.die();
        assert!(exit_timer_is_armed());
        assert!(server.pump_until(|| termination_status().is_some(), Duration::from_seconds(5)));
        assert_eq!(take_termination_status(), Some(0));
    }

    #[test]
    fn a_zero_grace_period_exits_on_the_next_pump() {
        let server = TestServer::create();
        let controller = server.connect_controller(grace(0));
        controller.die();
        assert!(exit_timer_is_armed());
        assert_eq!(take_termination_status(), None);

        server.pump();
        assert_eq!(take_termination_status(), Some(0));
    }

    #[test]
    fn a_duplicate_controller_disconnect_does_not_extend_grace() {
        let server = TestServer::create();
        let controller = server.connect_controller(grace(400));
        let first_disconnect = Instant::now();
        controller.die();
        assert!(exit_timer_is_armed());

        std::thread::sleep(StdDuration::from_millis(150));
        assert_eq!(take_termination_status(), None);

        // A second die() for the same controller finds the pending timer and must leave it alone.
        controller.die();
        let second_disconnect = Instant::now();
        assert!(server.pump_until(|| termination_status().is_some(), Duration::from_seconds(5)));
        let elapsed = second_disconnect.elapsed();
        assert_eq!(take_termination_status(), Some(0));
        assert!(first_disconnect.elapsed() >= StdDuration::from_millis(350));
        assert!(
            elapsed < StdDuration::from_millis(350),
            "the duplicate die() extended the grace period: {elapsed:?}"
        );
    }

    #[test]
    fn a_renderer_disconnect_does_not_extend_the_controller_grace_timer() {
        let server = TestServer::create();
        let policy = grace(400);
        let controller = server.connect_controller(policy);
        let renderer = server.connect_renderer(policy);
        controller.die();
        assert!(exit_timer_is_armed());

        std::thread::sleep(StdDuration::from_millis(150));
        assert_eq!(take_termination_status(), None);

        // The last controller is already gone, but its timer was armed at the original deadline. A renderer
        // disconnecting during grace must not restart it.
        renderer.die();
        let renderer_disconnect = Instant::now();
        assert!(exit_timer_is_armed());
        assert!(server.pump_until(|| termination_status().is_some(), Duration::from_seconds(5)));
        let elapsed = renderer_disconnect.elapsed();
        assert_eq!(take_termination_status(), Some(0));
        assert!(
            elapsed < StdDuration::from_millis(350),
            "the renderer disconnect extended the grace period: {elapsed:?}"
        );
    }

    #[test]
    fn a_renderer_disconnect_while_a_controller_is_alive_does_not_terminate_in_grace() {
        let server = TestServer::create();
        let policy = grace(50);
        let controller = server.connect_controller(policy);
        let renderer = server.connect_renderer(policy);
        let renderer_id = renderer.client_id();

        renderer.die();
        assert!(find_connection(renderer_id).is_none());
        assert!(!exit_timer_is_armed());
        assert_eq!(take_termination_status(), None);
        server.pump_waiting_for_tasks(Duration::from_milliseconds(100));
        assert_eq!(take_termination_status(), None);

        // Another renderer disconnecting and the last renderer going away are equally harmless while a
        // controller is alive.
        let second_renderer = server.connect_renderer(policy);
        second_renderer.die();
        server.pump_waiting_for_tasks(Duration::from_milliseconds(100));
        assert_eq!(take_termination_status(), None);
        assert!(Rc::ptr_eq(&find_controller().unwrap(), &controller));
    }

    #[test]
    fn a_controller_disconnect_with_a_renderer_alive_terminates_after_grace() {
        let server = TestServer::create();
        let policy = grace(50);
        let controller = server.connect_controller(policy);
        let renderer = server.connect_renderer(policy);
        let renderer_id = renderer.client_id();

        controller.die();
        assert!(find_connection(renderer_id).is_some());
        assert!(exit_timer_is_armed());
        assert_eq!(take_termination_status(), None);
        server.pump_waiting_for_tasks(Duration::from_milliseconds(20));
        assert_eq!(take_termination_status(), None);
        assert!(server.pump_until(|| termination_status().is_some(), Duration::from_seconds(5)));
        assert_eq!(take_termination_status(), Some(0));
    }

    #[test]
    fn pending_transport_requests_fail_when_the_controller_dies_in_grace() {
        let server = TestServer::create();
        let controller = server.connect_controller(grace(50));
        let answers: Arc<Mutex<Vec<String>>> = Arc::default();

        let audio_answers = answers.clone();
        controller.request_audio_server_transport(Box::new(move |transport: ErrorOr<Transport>| {
            audio_answers.lock().unwrap().push(match transport {
                Ok(_) => "answered".to_owned(),
                Err(error) => error.to_string(),
            });
        }));
        let video_answers = answers.clone();
        controller.request_video_decoder_server_transport(Box::new(move |transport: ErrorOr<Transport>| {
            video_answers.lock().unwrap().push(match transport {
                Ok(_) => "answered".to_owned(),
                Err(error) => error.to_string(),
            });
        }));
        assert!(answers.lock().unwrap().is_empty());

        controller.die();

        let answers = answers.lock().unwrap();
        assert_eq!(answers.len(), 2);
        for answer in answers.iter() {
            assert_eq!(answer, "The Browser's connection is gone");
        }
        drop(answers);
        assert!(exit_timer_is_armed());
        assert_eq!(take_termination_status(), None);
    }
}
