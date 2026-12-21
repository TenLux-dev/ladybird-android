/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <AK/Assertions.h>
#include <AK/Atomic.h>
#include <AK/AtomicRefCounted.h>
#include <AK/ConditionVariable.h>
#include <AK/Format.h>
#include <AK/Function.h>
#include <AK/Mutex.h>
#include <AK/NonnullRefPtr.h>
#include <AK/Optional.h>
#include <AK/OwnPtr.h>
#include <AK/Platform.h>
#include <AK/RefPtr.h>
#include <AK/Time.h>
#include <Compositor/ChoreographerVSyncScheduler.h>
#include <Compositor/VSyncScheduler.h>
#include <LibCore/EventLoop.h>
#include <LibFileSystem/FileSystem.h>
#include <LibThreading/Thread.h>
#include <android/choreographer.h>
#include <android/looper.h>
#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>
#include "../../UI/Android/src/main/cpp/DvfsTuning.h"

#if !defined(AK_OS_ANDROID)
#    error "ChoreographerVSyncScheduler.cpp is only meant to be built for Android"
#endif

namespace Compositor {

// How long the vsync thread keeps a Choreographer callback posted after the last request/tick before it goes
// idle. While idle no callback is posted and the thread sleeps on a condition variable, so an inactive page
// costs neither vsync wakeups nor a polling loop. The next request posts a callback again and is served at the
// following display vsync.
static constexpr i64 choreographer_idle_stop_delay_nanoseconds = 350'000'000;

static constexpr auto vsync_choreographer_off_flag_path = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/vsync-choreographer-off.flag"sv;
static constexpr auto vsync_trace_flag_path = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/vsync-trace.flag"sv;

static i64 frame_interval_nanoseconds(double refresh_rate)
{
    if (!(refresh_rate > 0.0) || refresh_rate > 1'000'000.0)
        return 16'666'667;
    return static_cast<i64>((1'000'000'000.0 / refresh_rate) + 0.5);
}

static bool environment_requests_timer_vsync()
{
    char const* value = getenv("LADYBIRD_VSYNC");
    if (!value)
        return false;
    return strcmp(value, "timer") == 0 || strcmp(value, "0") == 0 || strcmp(value, "off") == 0;
}

static bool environment_enables_vsync_trace()
{
    char const* value = getenv("LADYBIRD_VSYNC_TRACE");
    if (!value || value[0] == '\0')
        return false;
    return strcmp(value, "0") != 0;
}

using AChoreographerGetInstanceFunction = AChoreographer* (*)();
using AChoreographerPostFrameCallback64Function = void (*)(AChoreographer*, AChoreographer_frameCallback64, void*);

// Shared between the event-loop thread (which asks for ticks and reads the latest vsync time) and the vsync
// thread (which pumps its ALooper and owns the Choreographer callback). Everything that outlives the thread is
// reference counted so a deferred tick or an in-flight callback never touches a destroyed scheduler.
class ChoreographerVSyncState final : public AtomicRefCounted<ChoreographerVSyncState> {
public:
    AK_ALLOC_WITH_KMALLOC;

    static RefPtr<ChoreographerVSyncState> create(NonnullRefPtr<Core::WeakEventLoopReference> event_loop)
    {
        return adopt_ref(*new ChoreographerVSyncState(move(event_loop)));
    }

    // Starts the thread. The thread is not ready until wait_for_startup() succeeds.
    ErrorOr<void> start_thread()
    {
        m_thread = Threading::Thread::construct("VSyncChoreo"sv, [state = NonnullRefPtr { *this }] {
            return state->run();
        });
        if (auto result = m_thread->try_start(); result.is_error()) {
            // Break the state <-> thread action reference cycle; the thread was never started and its action
            // (which holds a reference to us) is released together with the Thread object.
            m_thread = nullptr;
            return result;
        }
        return {};
    }

    bool wait_for_startup()
    {
        MutexLocker locker(m_mutex);
        while (!m_startup_complete)
            m_condition.wait();
        return m_started_ok;
    }

    // run() posts one probe callback right after initialize(); wait for it to arrive so that an AChoreographer
    // instance which never delivers vsync (e.g. the compositor process is not granted app vsync) falls back to
    // the timer scheduler instead of leaving the compositor without ticks.
    bool wait_for_first_vsync(AK::Duration timeout)
    {
        MutexLocker locker(m_mutex);
        auto deadline = MonotonicTime::now() + timeout;
        while (!m_first_vsync_received) {
            auto remaining = deadline - MonotonicTime::now();
            if (remaining.is_negative() || remaining.is_zero())
                return false;
            m_condition.wait_for(remaining);
        }
        return true;
    }

    void set_tick_callback(Function<void(MonotonicTime)>&& tick_callback)
    {
        MutexLocker locker(m_mutex);
        m_tick_callback = move(tick_callback);
    }

    void set_trace_enabled(bool enabled) { m_trace_enabled = enabled; }

    // Called from the event-loop thread. Coalesces repeated requests into one tick, like the timer scheduler's
    // one-shot timer does, and wakes the vsync thread if it went idle.
    void request_tick(double refresh_rate)
    {
        if (m_invalidated.load(AK::memory_order_acquire))
            return;

        m_last_activity_nanoseconds.store(MonotonicTime::now().nanoseconds(), AK::memory_order_release);

        MutexLocker locker(m_mutex);
        if (m_invalidated.load(AK::memory_order_acquire) || m_stopping.load(AK::memory_order_acquire))
            return;

        if (refresh_rate != m_last_requested_refresh_rate) {
            m_last_requested_refresh_rate = refresh_rate;
            dbgln("VSYNC: request_vsync refresh_rate={} Hz", refresh_rate);
        }

        m_tick_requested.store(true, AK::memory_order_release);
        if (m_parked) {
            m_parked = false;
            m_condition.broadcast();
        }
    }

    // Called from the event-loop thread.
    Optional<MonotonicTime> most_recent_tick_time(MonotonicTime now, double refresh_rate) const
    {
        if (m_invalidated.load(AK::memory_order_acquire))
            return {};

        auto tick_time_nanoseconds = m_most_recent_tick_time_nanoseconds.load(AK::memory_order_acquire);
        if (tick_time_nanoseconds == 0 || tick_time_nanoseconds > now.nanoseconds())
            return {};

        auto age_nanoseconds = now.nanoseconds() - tick_time_nanoseconds;
        if (age_nanoseconds >= frame_interval_nanoseconds(refresh_rate))
            return {};
        return now - AK::Duration::from_nanoseconds(age_nanoseconds);
    }

    // Stops the vsync thread and waits for it to exit. After this returns no Choreographer callback can run and
    // no deferred tick can reach the tick callback. Safe to call more than once, and from the tick callback
    // itself (the scheduler is destroyed by the event loop, not by the vsync thread; the self-thread case is
    // handled defensively by detaching instead of joining).
    void stop_and_join()
    {
        m_invalidated.store(true, AK::memory_order_release);

        {
            MutexLocker locker(m_mutex);
            m_stopping.store(true, AK::memory_order_release);
            m_condition.broadcast();
            // Wake ALooper_pollOnce(). This is done while holding m_mutex: the vsync thread marks
            // m_thread_exited under the same mutex before it can return from run(), so the looper is still alive
            // for the wake-up and cannot be destroyed underneath us.
            if (m_looper && !m_thread_exited)
                ALooper_wake(m_looper);
        }

        auto thread = move(m_thread);
        if (thread) {
            auto state = thread->state();
            if (thread->needs_to_be_joined() && thread->tid() != AK::ThreadID::current()) {
                (void)thread->join();
            } else if (state == Threading::ThreadState::Running && thread->tid() == AK::ThreadID::current()) {
                // The scheduler was destroyed from its own vsync thread. Joining ourselves would deadlock; the
                // thread action keeps this state alive until the thread returns, so detach and let it exit.
                thread->detach();
            }
        }

        // The vsync thread has exited: its Choreographer callback can no longer run. Deferred ticks that are
        // still queued on the event loop hold a reference to this state and check m_invalidated before calling
        // the tick callback, so clearing it here is safe.
        m_tick_callback = {};
        m_choreographer = nullptr;
        m_post_frame_callback = nullptr;
        if (m_library) {
            dlclose(m_library);
            m_library = nullptr;
        }
    }

    bool trace_enabled() const { return m_trace_enabled; }

    // The vsync thread entry point.
    intptr_t run();

    // Runs on the vsync thread inside ALooper_pollOnce(), invoked by AChoreographer for the display vsync.
    void did_receive_vsync(i64 frame_time_nanoseconds);

private:
    explicit ChoreographerVSyncState(NonnullRefPtr<Core::WeakEventLoopReference> event_loop)
        : m_event_loop(move(event_loop))
    {
    }

    // Runs on the vsync thread: prepares its ALooper and resolves AChoreographer through libandroid.so.
    // Called before any callback is posted.
    bool initialize()
    {
        auto* looper = ALooper_prepare(0);
        if (!looper) {
            dbgln("VSYNC: ALooper_prepare failed on vsync thread");
            return false;
        }

        // Resolve through dlsym instead of linking -landroid, so a missing symbol cannot stop the library from
        // loading; a missing symbol simply sends us to the timer fallback.
        auto* library = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
        if (!library) {
            dbgln("VSYNC: dlopen(libandroid.so) failed: {}", dlerror());
            return false;
        }

        auto get_instance = reinterpret_cast<AChoreographerGetInstanceFunction>(dlsym(library, "AChoreographer_getInstance"));
        auto post_frame_callback = reinterpret_cast<AChoreographerPostFrameCallback64Function>(dlsym(library, "AChoreographer_postFrameCallback64"));
        if (!get_instance || !post_frame_callback) {
            dbgln("VSYNC: AChoreographer symbols not found in libandroid.so; using timer fallback");
            dlclose(library);
            return false;
        }

        auto* choreographer = get_instance();
        if (!choreographer) {
            dbgln("VSYNC: AChoreographer_getInstance returned null; using timer fallback");
            dlclose(library);
            return false;
        }

        m_library = library;
        m_choreographer = choreographer;
        m_post_frame_callback = post_frame_callback;
        m_looper = looper;
        return true;
    }

    void post_frame_callback()
    {
        VERIFY(m_choreographer);
        VERIFY(m_post_frame_callback);
        m_callback_pending = true;
        m_post_frame_callback(m_choreographer, &choreographer_frame_callback, this);
    }

    void mark_thread_exited()
    {
        MutexLocker locker(m_mutex);
        m_thread_exited = true;
    }

    NonnullRefPtr<Core::WeakEventLoopReference> m_event_loop;
    RefPtr<Threading::Thread> m_thread;
    Function<void(MonotonicTime)> m_tick_callback;

    // Thread-owned once the thread has started.
    void* m_library { nullptr };
    AChoreographer* m_choreographer { nullptr };
    AChoreographerPostFrameCallback64Function m_post_frame_callback { nullptr };
    bool m_callback_pending { false };
    i64 m_previous_trace_vsync_nanoseconds { 0 };
    bool m_trace_enabled { false };

    // Protected by m_mutex.
    ALooper* m_looper { nullptr };
    bool m_startup_complete { false };
    bool m_started_ok { false };
    bool m_parked { false };
    bool m_thread_exited { false };
    bool m_first_vsync_received { false };
    double m_last_requested_refresh_rate { 0.0 };

    Mutex m_mutex;
    ConditionVariable m_condition { m_mutex };

    // Cross-thread state.
    Atomic<bool> m_stopping { false };
    Atomic<bool> m_invalidated { false };
    Atomic<bool> m_tick_requested { false };
    Atomic<i64> m_last_activity_nanoseconds { 0 };
    Atomic<i64> m_most_recent_tick_time_nanoseconds { 0 };

    static void choreographer_frame_callback(i64 frame_time_nanoseconds, void* data)
    {
        static_cast<ChoreographerVSyncState*>(data)->did_receive_vsync(frame_time_nanoseconds);
    }
};

void ChoreographerVSyncState::did_receive_vsync(i64 frame_time_nanoseconds)
{
    // Runs on the vsync thread; AChoreographer only invokes callbacks from this thread's ALooper.
    m_callback_pending = false;

    {
        // One probe callback is posted before startup is announced; see wait_for_first_vsync().
        MutexLocker locker(m_mutex);
        if (!m_first_vsync_received) {
            m_first_vsync_received = true;
            m_condition.broadcast();
        }
    }

    if (frame_time_nanoseconds > 0)
        m_most_recent_tick_time_nanoseconds.store(frame_time_nanoseconds, AK::memory_order_release);

    auto now_nanoseconds = MonotonicTime::now().nanoseconds();
    auto tick_was_requested = m_tick_requested.exchange(false, AK::memory_order_acq_rel);

    if (m_trace_enabled) {
        auto previous = m_previous_trace_vsync_nanoseconds;
        m_previous_trace_vsync_nanoseconds = frame_time_nanoseconds;
        dbgln("VSYNC-TICK: delta_ns={} frame_time_ns={} tick={}",
            previous > 0 ? frame_time_nanoseconds - previous : 0,
            frame_time_nanoseconds,
            tick_was_requested ? 1 : 0);
    }

    if (m_invalidated.load(AK::memory_order_acquire) || m_stopping.load(AK::memory_order_acquire))
        return;

    if (tick_was_requested) {
        m_last_activity_nanoseconds.store(now_nanoseconds, AK::memory_order_release);

        // frameTimeNanos is in the CLOCK_MONOTONIC time base, the same one MonotonicTime uses.
        auto frame_time = frame_time_nanoseconds > 0
            ? MonotonicTime {} + AK::Duration::from_nanoseconds(frame_time_nanoseconds)
            : MonotonicTime::now();

        // Deliver on the compositor's event loop. The lambda holds a reference to this state; an in-flight
        // lambda that runs after the scheduler was destroyed sees m_invalidated and does nothing.
        m_event_loop->deferred_invoke([state = NonnullRefPtr { *this }, frame_time] {
            if (state->m_invalidated.load(AK::memory_order_acquire) || !state->m_tick_callback)
                return;
            state->m_tick_callback(frame_time);
        });
    }

    if (m_invalidated.load(AK::memory_order_acquire) || m_stopping.load(AK::memory_order_acquire))
        return;

    // Keep exactly one frame callback posted while frames are wanted, and for a short grace period after the
    // last request/tick so that the next request is served at the very next vsync. Once the grace period
    // expires, do not repost: run() then parks the thread on m_condition until request_tick() wakes it.
    auto last_activity_nanoseconds = m_last_activity_nanoseconds.load(AK::memory_order_acquire);
    if (m_tick_requested.load(AK::memory_order_acquire) || now_nanoseconds - last_activity_nanoseconds < choreographer_idle_stop_delay_nanoseconds)
        post_frame_callback();
}

intptr_t ChoreographerVSyncState::run()
{
    DvfsTuning::apply_thread_role("comp-vsync");
    auto initialized = initialize();

    // Post one probe callback before announcing startup. try_create() waits for it (with a timeout), which
    // proves that this process actually receives display vsyncs; if it does not, the caller falls back to the
    // timer scheduler instead of ending up with a compositor that never ticks.
    if (initialized)
        post_frame_callback();

    {
        MutexLocker locker(m_mutex);
        m_started_ok = initialized;
        m_startup_complete = true;
        m_condition.broadcast();
    }

    if (!initialized) {
        mark_thread_exited();
        return 0;
    }

    for (;;) {
        if (m_stopping.load(AK::memory_order_acquire))
            break;

        if (!m_callback_pending) {
            MutexLocker locker(m_mutex);
            if (m_stopping.load(AK::memory_order_acquire))
                break;

            if (!m_tick_requested.load(AK::memory_order_acquire)) {
                // No callback is posted and nobody wants a frame: stop touching the Choreographer and sleep
                // until request_tick() sets m_tick_requested and wakes us. m_parked is checked by request_tick()
                // under the same mutex, so a request arriving right now cannot be lost.
                m_parked = true;
                while (!m_stopping.load(AK::memory_order_acquire) && !m_tick_requested.load(AK::memory_order_acquire))
                    m_condition.wait();
                m_parked = false;
                if (m_stopping.load(AK::memory_order_acquire))
                    break;
            }

            // Posting while holding m_mutex serializes this with request_tick(): a request either sees
            // m_parked and wakes us, or sets m_tick_requested before we check it here.
            post_frame_callback();
        }

        auto result = ALooper_pollOnce(-1, nullptr, nullptr, nullptr);
        if (m_stopping.load(AK::memory_order_acquire))
            break;
        if (result == ALOOPER_POLL_ERROR) {
            dbgln("VSYNC: ALooper_pollOnce failed on the vsync thread; stopping Choreographer ticks");
            m_invalidated.store(true, AK::memory_order_release);
            m_stopping.store(true, AK::memory_order_release);
            break;
        }
    }

    mark_thread_exited();
    return 0;
}

class ChoreographerVSyncScheduler final : public VSyncScheduler {
public:
    AK_ALLOC_WITH_KMALLOC;

    explicit ChoreographerVSyncScheduler(NonnullRefPtr<ChoreographerVSyncState> state)
        : m_state(move(state))
    {
    }

    virtual ~ChoreographerVSyncScheduler() override
    {
        m_state->stop_and_join();
    }

    virtual void schedule(double refresh_rate) override
    {
        if (!(refresh_rate > 0.0) || refresh_rate > 1'000'000.0)
            return;
        m_state->request_tick(refresh_rate);
    }

    virtual Optional<MonotonicTime> most_recent_tick_time(MonotonicTime now, double refresh_rate) override
    {
        if (!(refresh_rate > 0.0) || refresh_rate > 1'000'000.0)
            return {};
        return m_state->most_recent_tick_time(now, refresh_rate);
    }

private:
    NonnullRefPtr<ChoreographerVSyncState> m_state;
};

OwnPtr<VSyncScheduler> try_create_choreographer_vsync_scheduler(Function<void(MonotonicTime)>& tick_callback)
{
    if (FileSystem::exists(vsync_choreographer_off_flag_path) || environment_requests_timer_vsync()) {
        dbgln("VSYNC: Choreographer scheduler is disabled by flag/env; using timer scheduler");
        return nullptr;
    }

    auto state = ChoreographerVSyncState::create(Core::EventLoop::current_weak());
    state->set_trace_enabled(FileSystem::exists(vsync_trace_flag_path) || environment_enables_vsync_trace());

    if (auto start_result = state->start_thread(); start_result.is_error()) {
        dbgln("VSYNC: could not start the Choreographer vsync thread ({}); using timer fallback", start_result.error());
        return nullptr;
    }

    if (!state->wait_for_startup()) {
        // The vsync thread failed to prepare its looper/Choreographer; stop it cleanly before falling back.
        state->stop_and_join();
        return nullptr;
    }

    // Make sure this process really receives vsyncs before committing to the Choreographer path. The probe
    // callback is posted by run() before startup was announced; normally it arrives within one refresh.
    if (!state->wait_for_first_vsync(AK::Duration::from_milliseconds(250))) {
        dbgln("VSYNC: AChoreographer did not deliver a vsync within 250 ms; using timer fallback");
        state->stop_and_join();
        return nullptr;
    }

    state->set_tick_callback(move(tick_callback));
    if (state->trace_enabled())
        dbgln("VSYNC: Choreographer scheduler started (trace enabled)");
    else
        dbgln("VSYNC: Choreographer scheduler started");

    return adopt_own(*new ChoreographerVSyncScheduler(state.release_nonnull()));
}

}
