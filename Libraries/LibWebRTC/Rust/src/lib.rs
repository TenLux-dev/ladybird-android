/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! LibWebRTC: a thin Ladybird-shaped façade around the `webrtc` crate.

pub mod ipc;
pub mod peer;
pub mod service;
pub mod signal;
pub mod video;
pub mod video_sender;

pub(crate) use ipc::ipc_types;
pub use webrtc;
