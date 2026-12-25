/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

use crate::connection_from_client::ProcessHooks;
use crate::connection_from_controller::ConnectionFromController;
use crate::decoder_registrations::install_media_server_decoders;
use crate::lifecycle::{LifecyclePolicy, find_controller};
use crate::remote_video_decoder::RemoteVideoDecoder;
use crate::rust_panic::abort_on_panic;
use crate::sinks::audio_output_factory::AudioOutputFactory;
use ak::error::Error;
use libaudio_rust::client_connection::ClientConnection;
use libaudio_rust::output_session::OutputSession;
use libcore_rust::core_event_loop::CoreEventLoop;
use libipc_rust::startup_transport::take_over_startup_transport;
use libipc_rust::transport::{Transport, TransportCallback};
use std::sync::Arc;

fn terminate_immediately(status: i32) {
    libcore_rust::process::terminate_immediately(status)
}

fn create_audio_output_factory(audio_output_session: &Arc<OutputSession>) -> Arc<AudioOutputFactory> {
    AudioOutputFactory::create_for_session(audio_output_session.clone())
}

fn initialize_with_transport(transport: Transport, lifecycle: LifecyclePolicy) {
    let event_loop = CoreEventLoop::current();

    install_media_server_decoders();

    ConnectionFromController::create(
        transport,
        event_loop.clone(),
        ProcessHooks {
            terminate_immediately,
            create_audio_output_factory,
            lifecycle,
        },
    );

    // Every playback stream opens through the AudioServer; this process never reaches a device itself.
    ClientConnection::set_transport_factory(
        &event_loop,
        Some(Box::new(|callback: TransportCallback| {
            let Some(controller) = find_controller() else {
                callback(Err(Error::from_string_literal("The Browser's connection is gone")));
                return;
            };
            controller.request_audio_server_transport(callback);
        })),
    );
    RemoteVideoDecoder::set_server_broker(
        event_loop,
        Some(Box::new(move |callback: TransportCallback| {
            let Some(controller) = find_controller() else {
                callback(Err(Error::from_string_literal("The Browser's connection is gone")));
                return;
            };
            controller.request_video_decoder_server_transport(callback);
        })),
        Some(Box::new(move || {
            if let Some(controller) = find_controller() {
                controller.report_unresponsive_video_decoder_server();
            }
        })),
    );
}

fn initialize(mach_server_name: &str) -> Result<(), String> {
    let transport = take_over_startup_transport(mach_server_name)?;
    // The UI process starts MediaServer for one controller and expects it to exit as soon as that controller goes
    // away. Only Android rebinds the service and uses the grace policy below.
    initialize_with_transport(transport, LifecyclePolicy::Immediate);
    Ok(())
}

// Serves the UI process's controller connection, and the renderer connections it brokers, on the Core::EventLoop of
// the calling thread, which the caller runs once this returns 0.
#[unsafe(no_mangle)]
pub extern "C" fn media_server_initialize(mach_server_name: ak::Span<'_, u8>) -> i32 {
    abort_on_panic(|| {
        let mach_server_name = String::from_utf8_lossy(mach_server_name.as_slice());
        match initialize(&mach_server_name) {
            Ok(()) => 0,
            Err(error) => {
                ak::warnln!("MediaServer: {error}");
                1
            }
        }
    })
}

// Android does not inherit the IPC socket through the environment: the Java service creates it and passes its
// descriptor to the native service_main() entry point. The first call starts the process, and every subsequent call
// after a rebind attaches another controller to the event loop that the first call created.
#[cfg(target_os = "android")]
const ANDROID_GRACE_PERIOD: ak::time::Duration = ak::time::Duration::from_seconds(15);

#[cfg(target_os = "android")]
static ANDROID_EVENT_LOOP: std::sync::OnceLock<
    std::sync::Mutex<Option<libcore_rust::event_loop_handle::EventLoopHandle>>,
> = std::sync::OnceLock::new();

#[cfg(target_os = "android")]
fn android_event_loop_slot() -> &'static std::sync::Mutex<Option<libcore_rust::event_loop_handle::EventLoopHandle>> {
    ANDROID_EVENT_LOOP.get_or_init(|| std::sync::Mutex::new(None))
}

#[cfg(target_os = "android")]
fn android_take_transport(fd: i32) -> Result<Transport, String> {
    use std::os::fd::{AsRawFd, FromRawFd, OwnedFd};

    if fd < 0 {
        return Err(format!("invalid IPC socket descriptor {fd}"));
    }
    // SAFETY: The Android service hands ownership of this connected socket descriptor to MediaServer, and nothing
    // else in this process owns it.
    let socket = unsafe { OwnedFd::from_raw_fd(fd) };
    // SAFETY: F_SETFD only changes the descriptor flags of an open descriptor.
    if unsafe { libc::fcntl(socket.as_raw_fd(), libc::F_SETFD, libc::FD_CLOEXEC) } < 0 {
        return Err(format!(
            "could not keep the IPC socket from children: {}",
            std::io::Error::last_os_error()
        ));
    }
    // The transport takes ownership of the descriptor and closes it if creating it fails.
    Transport::new(socket).map_err(|error| format!("could not start the transport: {error}"))
}

#[cfg(target_os = "android")]
fn android_close_fd(fd: i32) {
    use std::os::fd::{FromRawFd, OwnedFd};

    if fd < 0 {
        return;
    }
    // SAFETY: Called only on failure paths before the descriptor has been handed over to a transport.
    drop(unsafe { OwnedFd::from_raw_fd(fd) });
}

// Takes the IPC socket of the first service_main() call and serves it on the calling thread's Core::EventLoop, which
// the caller runs once this returns 0. The Android service may be bound again while an old controller is still
// disconnecting, so the process stays alive for a grace period when the last controller goes away.
#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
pub extern "C" fn android_media_server_initialize(fd: i32) -> i32 {
    abort_on_panic(|| {
        let result = (|| -> Result<(), String> {
            if android_event_loop_slot().lock().unwrap().is_some() {
                android_close_fd(fd);
                return Err("MediaServer is already initialized".to_owned());
            }
            let transport = android_take_transport(fd)?;
            let event_loop = CoreEventLoop::current();
            initialize_with_transport(transport, LifecyclePolicy::Grace(ANDROID_GRACE_PERIOD));
            *android_event_loop_slot().lock().unwrap() = Some(event_loop);
            Ok(())
        })();
        match result {
            Ok(()) => 0,
            Err(error) => {
                ak::warnln!("MediaServer: {error}");
                1
            }
        }
    })
}

// Attaches a controller from a new bind to the event loop of the already running MediaServer. Returns 0 when the
// controller has been scheduled on the loop; the descriptor is closed on every failure path.
#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
pub extern "C" fn android_media_server_attach_controller(fd: i32) -> i32 {
    abort_on_panic(|| {
        let result = (|| -> Result<(), String> {
            let Some(event_loop) = android_event_loop_slot().lock().unwrap().clone() else {
                android_close_fd(fd);
                return Err("MediaServer has not been initialized yet".to_owned());
            };
            let transport = android_take_transport(fd)?;
            let controller_event_loop = event_loop.clone();
            event_loop.deferred_invoke(move || {
                ConnectionFromController::create(
                    transport,
                    controller_event_loop,
                    ProcessHooks {
                        terminate_immediately,
                        create_audio_output_factory,
                        lifecycle: LifecyclePolicy::Grace(ANDROID_GRACE_PERIOD),
                    },
                );
            });
            Ok(())
        })();
        match result {
            Ok(()) => 0,
            Err(error) => {
                ak::warnln!("MediaServer: {error}");
                1
            }
        }
    })
}
