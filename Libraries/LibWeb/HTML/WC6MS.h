/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/Types.h>

// WC6MS: WebContent ~6ms/frame frame-pump instrumentation (wc-pump-101).
// Plain counters for the C++ update/commit/recorded/request path. The only reporting (warnln, once per second,
// first ~300 updates / ~5s window) lives in EventLoop::update_the_rendering(); these counters are gated by that
// static window -- no file marker, no env, no -D flag. Main thread is the only writer, so no atomics are needed.
namespace Web::HTML::WC6MS {

// update_the_rendering runs (EventLoop.cpp).
inline u64 updates_run = 0;
// animations_document_animations_frame_pump asked for a frame (Document.cpp, the "pump_req" site).
inline u64 pump_requests = 0;
// LocalNavigable::commit_frame entered.
inline u64 commit_frames = 0;
// commit_frame took the recorded (display-list re-record) branch.
inline u64 recorded_frames = 0;
// PageClient::request_frame entered (the platform client frame request).
inline u64 req_frames = 0;

void report_if_due();
inline void note_update() { ++updates_run; }
inline void note_pump_request() { ++pump_requests; }
inline void note_commit_frame() { ++commit_frames; }
inline void note_recorded_frame() { ++recorded_frames; }
inline void note_req_frame() { ++req_frames; }

}
