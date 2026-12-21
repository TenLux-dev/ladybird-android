/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/Function.h>
#include <AK/OwnPtr.h>
#include <AK/Platform.h>
#include <AK/Time.h>

#if defined(AK_OS_ANDROID)

namespace Compositor {

class VSyncScheduler;

// Creates a scheduler that ticks on the display's real vsync using AChoreographer on a dedicated ALooper
// thread. Returns nullptr and leaves `tick_callback` untouched when the Choreographer path is disabled by
// a development flag or when AChoreographer is unavailable, so the caller can fall back to
// TimerVSyncScheduler. On success, `tick_callback` is moved into the scheduler.
//
// Switches (development / A-B testing):
//   /storage/emulated/0/Android/data/tech.tenlux.ladybird/files/vsync-choreographer-off.flag
//       forces timer scheduling (TimerVSyncScheduler);
//   LADYBIRD_VSYNC=timer|0|off does the same through the environment;
//   vsync-trace.flag in the same directory or LADYBIRD_VSYNC_TRACE=1 logs each callback's frame-time delta
//   as "VSYNC-TICK: delta_ns=... frame_time_ns=... tick=...".
OwnPtr<VSyncScheduler> try_create_choreographer_vsync_scheduler(Function<void(MonotonicTime)>& tick_callback);

}

#endif
