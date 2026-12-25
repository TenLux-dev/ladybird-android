/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <AK/Assertions.h>
#include <AK/Atomic.h>
#include <AK/BitCast.h>
#include <AK/ConditionVariable.h>
#include <AK/Error.h>
#include <AK/Format.h>
#include <AK/Math.h>
#include <AK/Mutex.h>
#include <AK/NonnullRefPtr.h>
#include <AK/NumericLimits.h>
#include <AK/Queue.h>
#include <AK/ScopeGuard.h>
#include <AK/StdLibExtras.h>
#include <AK/Time.h>
#include <AudioServer/PlatformAudio.h>
#include <AudioServer/PlaybackStreamAAudio.h>
#include <LibAudio/ChannelMap.h>
#include <LibAudio/PlaybackStream.h>
#include <LibAudio/SampleSpecification.h>
#include <LibCore/EventLoop.h>
#include <LibCore/ThreadedPromise.h>
#include <LibThreading/Thread.h>

#include <aaudio/AAudio.h>
#include <string.h>

namespace Audio {

// 48 kHz is the rate at which Android's audio framework mixes on essentially every device. Asking for it keeps the
// stream out of a sample rate conversion, and the mixer converts the clients' rings to whatever
// sample_specification() reports. A 16-bit output would let AAudio convert for us, but float32 both matches the
// format the mixer produces and avoids clipping before the framework applies the device volume.
static constexpr u32 OUTPUT_SAMPLE_RATE = 48'000;
static constexpr u32 OUTPUT_CHANNEL_COUNT = 2;

// The control thread wakes up on its own periodically so that it notices an output that was lost without a task
// having to be queued first. AAudio's error callback cannot use the task queue's lock, since the callback may run
// underneath AAudio's own locks.
static constexpr u32 CONTROL_POLL_INTERVAL_MS = 100;

// A stream never takes longer than its own buffer to drain; this only guards against a stream that stops reporting
// played frames altogether.
static constexpr u32 DRAIN_TIMEOUT_MS = 250;

static StringView aaudio_result_to_string(aaudio_result_t result)
{
    auto const* text = AAudio_convertResultToText(result);
    return { text, strlen(text) };
}

// The AAudio API has no per-stream volume, so the master volume is applied to the samples in the data callback. The
// device and system media volumes are applied by AudioFlinger on top of it.
static constexpr u32 UNITY_VOLUME_BITS = bit_cast<u32>(1.0f);

class PlaybackStreamAAudio::InternalState : public AtomicRefCounted<PlaybackStreamAAudio::InternalState> {
public:
    InternalState(OutputState initial_output_state, u32 target_latency_ms, AudioDataRequestCallback&& data_request_callback, Core::EventLoop& event_loop)
        : m_initial_output_state(initial_output_state)
        , m_target_latency_ms(target_latency_ms)
        , m_data_request_callback(move(data_request_callback))
        , m_event_loop(event_loop)
    {
    }

    ~InternalState() = default;

    // The creating thread only, which is also the thread that destroys the stream. The deferred output-lost report
    // runs there too, so no synchronization is needed.
    void set_owner(PlaybackStreamAAudio* owner) { m_owner = owner; }

    // Android: апстрим переименовал on_output_lost в callback set_on_output_lost (LibAudio/PlaybackStream.h).
    void set_on_output_lost(Function<void()> on_output_lost) { m_on_output_lost = move(on_output_lost); }

    SampleSpecification sample_specification() const
    {
        return { m_sample_rate.load(), ChannelMap::stereo() };
    }

    // Control thread. Opens the stream and starts it if the AudioServer asked for immediate playback.
    ErrorOr<void> open_stream()
    {
        auto result = try_open_stream(static_cast<int32_t>(OUTPUT_SAMPLE_RATE));
        if (result.is_error()) {
            // Devices that cannot take 48 kHz usually still get it converted by the framework, but the open may fail
            // outright on some of them. The device's own rate keeps the output working in that case.
            warnln("AAudio: Could not open the output stream at {} Hz, trying the device's default rate", OUTPUT_SAMPLE_RATE);
            result = try_open_stream(AAUDIO_UNSPECIFIED);
        }
        TRY(result);

        m_sample_rate.store(static_cast<u32>(AAudioStream_getSampleRate(m_stream)));

        // AAudio picks the smallest buffer the device supports for the performance mode it settled on. If the device
        // hands out a buffer that is longer than the latency the AudioServer and its clients pace themselves to, call
        // it back down so that buffers are not reported as starting later than the mixer expects. Never grow it past
        // twice the burst size, since that would only add latency.
        if (m_target_latency_ms > 0) {
            auto sample_rate = m_sample_rate.load();
            auto latency_frames = static_cast<int32_t>(min<u64>(static_cast<u64>(sample_rate) * m_target_latency_ms / 1'000, NumericLimits<int32_t>::max()));
            auto burst_frames = AAudioStream_getFramesPerBurst(m_stream);
            auto buffer_size_in_frames = AAudioStream_getBufferSizeInFrames(m_stream);
            if (latency_frames > 2 * burst_frames && latency_frames < buffer_size_in_frames) {
                auto buffer_size = AAudioStream_setBufferSizeInFrames(m_stream, latency_frames);
                if (buffer_size < 0)
                    warnln("AAudio: Failed to set the output buffer size ({}): {}", buffer_size, aaudio_result_to_string(buffer_size));
            }
        }

        m_request_state.store(RequestState::Suspended);
        if (m_initial_output_state == OutputState::Playing) {
            // NOTE: Starting without writing first can underflow the first buffer. AAudio converts that into silence,
            //       and the callback provides data from the first call on, which is what the other backends do too.
            m_request_state.store(RequestState::Playing);
            auto start_result = AAudioStream_requestStart(m_stream);
            if (start_result != AAUDIO_OK) {
                warnln("AAudio: Failed to start the output stream ({}): {}", start_result, aaudio_result_to_string(start_result));
                close_stream();
                return Error::from_string_literal("Failed to start the AAudio output stream");
            }
        }

        return {};
    }

    // Control thread. Runs queued tasks until the stream is let go of. The queue is only touched here and by the
    // streams' control methods, which post to it.
    void thread_loop()
    {
        while (true) {
            Function<void()> task;
            bool output_was_lost = false;
            {
                MutexLocker locker { m_mutex };
                while (m_tasks.is_empty() && !m_exit.load() && !(m_lost.load() && !m_lost_handled))
                    m_wake_condition.wait_for(AK::Duration::from_milliseconds(CONTROL_POLL_INTERVAL_MS));

                if (m_exit.load())
                    break;

                if (m_lost.load() && !m_lost_handled) {
                    m_lost_handled = true;
                    output_was_lost = true;
                }

                if (!m_tasks.is_empty())
                    task = m_tasks.dequeue();
            }

            if (output_was_lost)
                handle_output_lost();
            if (task)
                task();
        }
    }

    // Control thread. Releases the stream it owns; the AudioServer cannot do this itself because AAudio requires
    // close to come from a thread other than the callback thread, and the close may wait for it.
    void close_stream()
    {
        if (m_stream == nullptr)
            return;

        auto state = AAudioStream_getState(m_stream);
        if (state == AAUDIO_STREAM_STATE_STARTED || state == AAUDIO_STREAM_STATE_STARTING || state == AAUDIO_STREAM_STATE_PAUSING) {
            AAudioStream_requestStop(m_stream);
            auto deadline = MonotonicTime::now() + AK::Duration::from_milliseconds(200);
            while (state != AAUDIO_STREAM_STATE_STOPPED && state != AAUDIO_STREAM_STATE_CLOSED && state != AAUDIO_STREAM_STATE_DISCONNECTED && MonotonicTime::now() < deadline)
                state = wait_for_state_change(state, AK::Duration::from_milliseconds(20));
        }

        auto result = AAudioStream_close(m_stream);
        if (result != AAUDIO_OK)
            warnln("AAudio: Failed to close the output stream ({}): {}", result, aaudio_result_to_string(result));
        m_stream = nullptr;
    }

    void enqueue(Function<void()>&& task)
    {
        MutexLocker locker { m_mutex };
        m_tasks.enqueue(move(task));
        m_wake_condition.signal();
    }

    bool is_running() const
    {
        return !m_exit.load();
    }

    // Any thread. Wakes the data callback up if it stopped asking for samples after an underrun.
    void notify_data_available()
    {
        m_data_notified.store(true);
    }

    // Any thread. The volume is a gain applied by the data callback, so it can change without involving AAudio.
    void set_volume(float volume)
    {
        m_volume_bits.store(bit_cast<u32>(clamp(volume, 0.0f, 1.0f)));
    }

    void exit()
    {
        MutexLocker locker { m_mutex };
        m_exit.store(true);
        m_wake_condition.signal();
    }

private:
    // Control thread. Opens an output stream that produces float32 stereo samples at the requested rate, or at the
    // rate the device prefers when `requested_sample_rate` is AAUDIO_UNSPECIFIED.
    ErrorOr<void> try_open_stream(int32_t requested_sample_rate)
    {
        AAudioStreamBuilder* builder = nullptr;
        auto result = AAudio_createStreamBuilder(&builder);
        if (result != AAUDIO_OK) {
            warnln("AAudio: Failed to create a stream builder ({}): {}", result, aaudio_result_to_string(result));
            return Error::from_string_literal("Failed to create an AAudio stream builder");
        }
        ScopeGuard delete_builder = [&] { AAudioStreamBuilder_delete(builder); };

        AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
        AAudioStreamBuilder_setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);
        AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
        AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_FLOAT);
        AAudioStreamBuilder_setChannelCount(builder, static_cast<int32_t>(OUTPUT_CHANNEL_COUNT));
        AAudioStreamBuilder_setSampleRate(builder, requested_sample_rate);
        AAudioStreamBuilder_setDataCallback(builder, data_callback, this);
        AAudioStreamBuilder_setErrorCallback(builder, error_callback, this);

        result = AAudioStreamBuilder_openStream(builder, &m_stream);
        if (result != AAUDIO_OK) {
            m_stream = nullptr;
            warnln("AAudio: Failed to open the output stream ({}): {}", result, aaudio_result_to_string(result));
            return Error::from_string_literal("Failed to open the AAudio output stream");
        }

        // The format and channel count were requested exactly, so AAudio either honors them or fails the open.
        // Checking them anyway keeps the sample specification from lying about what the callback receives.
        auto sample_rate = AAudioStream_getSampleRate(m_stream);
        auto channel_count = AAudioStream_getChannelCount(m_stream);
        auto format = AAudioStream_getFormat(m_stream);
        if (sample_rate <= 0 || channel_count != static_cast<int32_t>(OUTPUT_CHANNEL_COUNT) || format != AAUDIO_FORMAT_PCM_FLOAT) {
            warnln("AAudio: Opened an unexpected output format: {} Hz, {} channels, format {}", sample_rate, channel_count, format);
            close_stream();
            return Error::from_string_literal("AAudio opened an unexpected output format");
        }

        return {};
    }

    enum class RequestState : u8 {
        // The stream is not playing, so the data callback either does not run or fills silence while AAudio pauses it.
        Suspended,
        // The mixer is asked for samples.
        Playing,
        // Playback is being suspended, but what was already written has to play out first. New samples are not wanted.
        Draining,
        // The mixer returned no samples; keep the stream running with silence until it is notified again.
        Underrun,
        // The device is gone; nothing may touch the stream any more.
        Lost,
    };

    // A buffer is reported as starting when its first frame is played. AAudio reports the frame that is playing now
    // and when it was played, and the callback always fills the frames right after everything submitted so far.
    MonotonicTime buffer_starts_playing_at(AAudioStream* stream) const
    {
        auto now = MonotonicTime::now();

        i64 frame_position = 0;
        i64 time_nanoseconds = 0;
        if (AAudioStream_getTimestamp(stream, CLOCK_MONOTONIC, &frame_position, &time_nanoseconds) != AAUDIO_OK)
            return now;

        auto frames_ahead = m_frames_submitted.load() - frame_position;
        if (frames_ahead < 0)
            return now;

        auto nanoseconds_ahead = time_nanoseconds - now.nanoseconds() + frames_ahead * 1'000'000'000 / static_cast<i64>(m_sample_rate.load());
        if (nanoseconds_ahead <= 0)
            return now;
        return now + AK::Duration::from_nanoseconds(nanoseconds_ahead);
    }

    static aaudio_data_callback_result_t data_callback(AAudioStream* stream, void* user_data, void* audio_data, int32_t num_frames)
    {
        return static_cast<InternalState*>(user_data)->on_data_requested(stream, static_cast<float*>(audio_data), num_frames);
    }

    // AAudio's data callback, which runs on a high priority thread owned by AAudio. Only atomics are touched here
    // besides the mixer's own callback.
    aaudio_data_callback_result_t on_data_requested(AAudioStream* stream, float* audio_data, int32_t num_frames)
    {
        m_callback_in_progress.store(true);
        ScopeGuard mark_callback_done = [this] { m_callback_in_progress.store(false); };

        if (num_frames <= 0)
            return AAUDIO_CALLBACK_RESULT_CONTINUE;

        auto frames = static_cast<size_t>(num_frames);
        auto destination = Span<float> { audio_data, frames * OUTPUT_CHANNEL_COUNT };

        auto request_state = m_request_state.load();
        if (request_state == RequestState::Underrun && m_data_notified.exchange(false)) {
            auto expected = RequestState::Underrun;
            if (m_request_state.compare_exchange_strong(expected, RequestState::Playing))
                request_state = RequestState::Playing;
        }

        auto frames_submitted = m_frames_submitted.load();
        auto volume = bit_cast<float>(m_volume_bits.load());

        if (m_lost.load() || request_state != RequestState::Playing) {
            destination.fill(0);
            m_frames_submitted.store(frames_submitted + static_cast<i64>(frames));
            return AAUDIO_CALLBACK_RESULT_CONTINUE;
        }

        auto written = m_data_request_callback(destination, buffer_starts_playing_at(stream));
        auto written_sample_count = min(written.size(), destination.size());

        // The callback may return a span that does not alias the buffer it was handed, so the samples are copied
        // instead of assumed to be in place. This is also where the master volume is applied.
        for (size_t i = 0; i < written_sample_count; ++i)
            destination[i] = written[i] * volume;
        destination.slice(written_sample_count).fill(0);

        auto written_frame_count = written_sample_count / OUTPUT_CHANNEL_COUNT;
        if (written_frame_count > 0)
            m_frames_of_real_data_end.store(frames_submitted + static_cast<i64>(written_frame_count));
        m_frames_submitted.store(frames_submitted + static_cast<i64>(frames));

        if (written_frame_count == 0 && request_state == RequestState::Playing) {
            auto expected = RequestState::Playing;
            (void)m_request_state.compare_exchange_strong(expected, RequestState::Underrun);
        }

        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }

    static void error_callback(AAudioStream*, void* user_data, aaudio_result_t error)
    {
        static_cast<InternalState*>(user_data)->on_stream_error(error);
    }

    // AAudio's error callback. It may not stop, close or wait for the stream, and it may run underneath AAudio's own
    // locks, so only atomics are used here; the control thread notices the loss on its next wakeup.
    void on_stream_error(aaudio_result_t error)
    {
        if (m_lost.exchange(true))
            return;
        m_request_state.store(RequestState::Lost);
        warnln("AAudio: Output stream error ({}): {}", error, aaudio_result_to_string(error));
    }

    void handle_output_lost()
    {
        close_stream();

        // Android-порт: потеря устройства (отключили гарнитуру, сменился выход) не должна убивать звук до
        // перезапуска микшера. Переоткрываем поток прозрачно для AudioServer — клиенты продолжают писать.
        m_lost.store(false);
        m_request_state.store(RequestState::Suspended);
        auto reopen_result = open_stream();
        if (reopen_result.is_error()) {
            m_lost.store(true);
            warnln("AAudio: не удалось переоткрыть выход после потери устройства: {}", reopen_result.error());
        } else {
            m_lost_handled = false;
            m_output_loss_reported = false;
            warnln("AAudio: выход переоткрыт после потери устройства");
            return;
        }

        if (m_output_loss_reported)
            return;
        m_output_loss_reported = true;

        m_event_loop.deferred_invoke([self = NonnullRefPtr(*this)] {
            // The owner is cleared on the creating thread when the stream is let go of, so no callback can outlive it.
            if (auto* owner = self->m_owner; owner != nullptr) {
                if (self->m_on_output_lost)
                    self->m_on_output_lost();
            }
        });
    }

    ErrorOr<void> check_usable() const
    {
        if (m_exit.load())
            return Error::from_string_literal("AAudio playback stream is shutting down");
        if (m_lost.load())
            return Error::from_string_literal("AAudio output device was disconnected");
        if (m_stream == nullptr)
            return Error::from_string_literal("AAudio output stream is not open");
        return {};
    }

    // Control thread. Waits until the stream leaves `current_state` or the timeout passes, and returns the state it
    // settled in. With no state change pending this doubles as a sleep.
    aaudio_stream_state_t wait_for_state_change(aaudio_stream_state_t current_state, AK::Duration timeout)
    {
        aaudio_stream_state_t next_state = current_state;
        auto result = AAudioStream_waitForStateChange(m_stream, current_state, &next_state, max<i64>(timeout.to_nanoseconds(), 0));
        if (result == AAUDIO_OK)
            return next_state;
        if (result == AAUDIO_ERROR_TIMEOUT)
            return current_state;
        return AAudioStream_getState(m_stream);
    }

public:
    // Control thread. Starts or resumes playback.
    ErrorOr<void> start()
    {
        TRY(check_usable());

        auto state = AAudioStream_getState(m_stream);
        m_data_notified.store(false);

        if (state == AAUDIO_STREAM_STATE_STARTED || state == AAUDIO_STREAM_STATE_STARTING) {
            m_request_state.store(RequestState::Playing);
            return {};
        }
        if (state == AAUDIO_STREAM_STATE_DISCONNECTED || state == AAUDIO_STREAM_STATE_CLOSED)
            return Error::from_string_literal("AAudio output stream is not usable");

        // A pause that timed out may still be in flight; starting in the middle of it would be rejected.
        if (state == AAUDIO_STREAM_STATE_PAUSING) {
            state = wait_for_state_change(state, AK::Duration::from_milliseconds(100));
            if (state == AAUDIO_STREAM_STATE_PAUSING)
                return Error::from_string_literal("AAudio output stream is still pausing");
        }

        // Mark the request as playing before AAudio can call the data callback, so it does not fill a buffer with
        // silence while the stream starts.
        m_request_state.store(RequestState::Playing);
        auto result = AAudioStream_requestStart(m_stream);
        if (result != AAUDIO_OK) {
            // The cached state may have been behind the device, which would make the request a no-op instead of a
            // failure.
            state = AAudioStream_getState(m_stream);
            if (state == AAUDIO_STREAM_STATE_STARTED || state == AAUDIO_STREAM_STATE_STARTING)
                return {};
            m_request_state.store(RequestState::Suspended);
            warnln("AAudio: Failed to start the output stream ({}): {}", result, aaudio_result_to_string(result));
            return Error::from_string_literal("Failed to start the AAudio output stream");
        }
        return {};
    }

private:
    ErrorOr<void> pause()
    {
        auto state = AAudioStream_getState(m_stream);
        if (state == AAUDIO_STREAM_STATE_OPEN || state == AAUDIO_STREAM_STATE_PAUSED || state == AAUDIO_STREAM_STATE_FLUSHED || state == AAUDIO_STREAM_STATE_STOPPED)
            return {};

        if (state != AAUDIO_STREAM_STATE_PAUSING) {
            auto result = AAudioStream_requestPause(m_stream);
            if (result != AAUDIO_OK) {
                state = AAudioStream_getState(m_stream);
                if (state == AAUDIO_STREAM_STATE_PAUSED || state == AAUDIO_STREAM_STATE_FLUSHED || state == AAUDIO_STREAM_STATE_STOPPED)
                    return {};
                warnln("AAudio: Failed to pause the output stream ({}): {}", result, aaudio_result_to_string(result));
                return Error::from_string_literal("Failed to pause the AAudio output stream");
            }
        }

        auto deadline = MonotonicTime::now() + AK::Duration::from_milliseconds(500);
        while (true) {
            state = wait_for_state_change(state, AK::Duration::from_milliseconds(50));
            if (state == AAUDIO_STREAM_STATE_PAUSED || state == AAUDIO_STREAM_STATE_FLUSHED || state == AAUDIO_STREAM_STATE_STOPPED || state == AAUDIO_STREAM_STATE_CLOSED)
                return {};
            if (m_lost.load())
                return Error::from_string_literal("AAudio output device was disconnected");
            if (MonotonicTime::now() >= deadline) {
                warnln("AAudio: Timed out waiting for the output stream to pause");
                return {};
            }
        }
    }

    // Control thread. Waits until a data callback that was already running has finished. Silence written by callbacks
    // that start after the drain request does not move the end of the real data, so two quiet observations are enough.
    void wait_for_in_flight_data_callback()
    {
        auto previous_frames = m_frames_of_real_data_end.load();
        bool was_idle = false;
        for (int attempt = 0; attempt < 50; ++attempt) {
            auto idle = !m_callback_in_progress.load();
            auto current_frames = m_frames_of_real_data_end.load();
            if (idle && was_idle && current_frames == previous_frames)
                return;
            was_idle = idle;
            previous_frames = current_frames;
            wait_for_state_change(AAudioStream_getState(m_stream), AK::Duration::from_milliseconds(2));
        }
    }

    // Control thread. Waits until every frame that was requested from the mixer has been played by the device.
    ErrorOr<void> wait_for_frames_to_play(i64 target_frames)
    {
        auto frames_left = max<i64>(target_frames - AAudioStream_getFramesRead(m_stream), 0);
        auto deadline = MonotonicTime::now() + AK::Duration::from_time_units(frames_left, 1, m_sample_rate.load()) + AK::Duration::from_milliseconds(DRAIN_TIMEOUT_MS);
        while (AAudioStream_getFramesRead(m_stream) < target_frames) {
            TRY(check_usable());
            if (MonotonicTime::now() >= deadline) {
                warnln("AAudio: Timed out waiting for the output stream to drain");
                return {};
            }
            wait_for_state_change(AAudioStream_getState(m_stream), AK::Duration::from_milliseconds(2));
        }
        return {};
    }

    void wait_for_flush()
    {
        // The request is asynchronous, so the state it was made from (usually PAUSED) is only the starting point.
        auto state = AAudioStream_getState(m_stream);
        auto deadline = MonotonicTime::now() + AK::Duration::from_milliseconds(DRAIN_TIMEOUT_MS);
        while (state != AAUDIO_STREAM_STATE_FLUSHED && state != AAUDIO_STREAM_STATE_OPEN
            && state != AAUDIO_STREAM_STATE_STOPPED && state != AAUDIO_STREAM_STATE_CLOSED) {
            if (m_lost.load() || MonotonicTime::now() >= deadline)
                return;
            state = wait_for_state_change(state, AK::Duration::from_milliseconds(10));
        }
    }

public:
    // Control thread. Lets what was already written play out, then pauses the stream.
    ErrorOr<void> drain_and_pause()
    {
        TRY(check_usable());

        auto state = AAudioStream_getState(m_stream);
        if (state != AAUDIO_STREAM_STATE_STARTED && state != AAUDIO_STREAM_STATE_STARTING) {
            // Nothing is playing, so there is nothing left to drain.
            m_request_state.store(RequestState::Suspended);
            return {};
        }

        m_request_state.store(RequestState::Draining);
        wait_for_in_flight_data_callback();
        TRY(wait_for_frames_to_play(m_frames_of_real_data_end.load()));
        TRY(pause());

        m_request_state.store(RequestState::Suspended);
        return {};
    }

    // Control thread. Drops what was already written and pauses the stream.
    ErrorOr<void> discard_and_pause()
    {
        TRY(check_usable());

        m_request_state.store(RequestState::Suspended);
        TRY(pause());

        auto state = AAudioStream_getState(m_stream);
        if (state != AAUDIO_STREAM_STATE_OPEN && state != AAUDIO_STREAM_STATE_PAUSED && state != AAUDIO_STREAM_STATE_STOPPED && state != AAUDIO_STREAM_STATE_FLUSHED)
            return {};

        auto result = AAudioStream_requestFlush(m_stream);
        if (result != AAUDIO_OK) {
            state = AAudioStream_getState(m_stream);
            if (state != AAUDIO_STREAM_STATE_FLUSHED && state != AAUDIO_STREAM_STATE_PAUSED) {
                warnln("AAudio: Failed to flush the output stream ({}): {}", result, aaudio_result_to_string(result));
                return Error::from_string_literal("Failed to flush the AAudio output stream");
            }
            return {};
        }

        // Flushing is asynchronous; waiting for it keeps a following start from racing the flush.
        wait_for_flush();
        return {};
    }

private:
    OutputState const m_initial_output_state;
    u32 const m_target_latency_ms { 0 };
    PlaybackStreamAAudio::AudioDataRequestCallback m_data_request_callback;
    Core::EventLoop& m_event_loop;

    // Written and read on the control thread only.
    AAudioStream* m_stream { nullptr };
    bool m_lost_handled { false };
    bool m_output_loss_reported { false };

    // The creating thread sets this in its constructor and clears it in the destructor.
    PlaybackStreamAAudio* m_owner { nullptr };
    // Android: апстрим переименовал on_output_lost в callback set_on_output_lost (LibAudio/PlaybackStream.h).
    Function<void()> m_on_output_lost;

    // Shared with the AAudio callbacks.
    Atomic<bool> m_exit { false };
    Atomic<bool> m_lost { false };
    Atomic<bool> m_data_notified { false };
    Atomic<bool> m_callback_in_progress { false };
    Atomic<RequestState> m_request_state { RequestState::Suspended };
    Atomic<u32> m_sample_rate { OUTPUT_SAMPLE_RATE };
    Atomic<u32> m_volume_bits { UNITY_VOLUME_BITS };
    Atomic<i64> m_frames_submitted { 0 };
    Atomic<i64> m_frames_of_real_data_end { 0 };

    // The control thread's task queue. The lock is never taken by AAudio's callbacks.
    Mutex m_mutex;
    ConditionVariable m_wake_condition { m_mutex };
    Queue<Function<void()>> m_tasks;
};

NonnullRefPtr<PlaybackStream::CreatePromise> create_platform_playback_stream(OutputState initial_output_state, u32 target_latency_ms, PlaybackStream::AudioDataRequestCallback data_request_callback)
{
    return PlaybackStreamAAudio::create(initial_output_state, target_latency_ms, move(data_request_callback));
}

NonnullRefPtr<PlaybackStream::CreatePromise> PlaybackStreamAAudio::create(OutputState initial_output_state, u32 target_latency_ms, AudioDataRequestCallback&& data_request_callback)
{
    VERIFY(data_request_callback);

    auto promise = CreatePromise::construct();
    auto& event_loop = Core::EventLoop::current();

    auto state_or_error = adopt_nonnull_ref_or_enomem(new (nothrow) InternalState(initial_output_state, target_latency_ms, move(data_request_callback), event_loop));
    if (state_or_error.is_error()) {
        promise->reject(state_or_error.release_error());
        return promise;
    }
    auto state = state_or_error.release_value();
    auto playback_stream = MUST(adopt_nonnull_ref_or_enomem(new (nothrow) PlaybackStreamAAudio(state)));
    state->set_owner(playback_stream.ptr());

    // Opening a device can take tens of milliseconds, so it happens on the control thread. The promise is resolved on
    // the event loop that created the stream, like the other backends do.
    auto thread = MUST(Threading::Thread::try_create("AAudio Control"sv, [state, promise, playback_stream = NonnullRefPtr<PlaybackStream>(playback_stream), &event_loop]() mutable -> intptr_t {
        auto result = state->open_stream();
        if (result.is_error()) {
            auto error = result.release_error();
            event_loop.deferred_invoke([promise = move(promise), error = move(error)]() mutable {
                promise->reject(move(error));
            });
            return 1;
        }

        event_loop.deferred_invoke([promise = move(promise), playback_stream = move(playback_stream)]() mutable {
            promise->resolve(move(playback_stream));
        });

        state->thread_loop();
        state->close_stream();
        return 0;
    }));
    thread->start();
    thread->detach();

    return promise;
}

PlaybackStreamAAudio::PlaybackStreamAAudio(NonnullRefPtr<InternalState> state)
    : m_state(move(state))
{
}

void PlaybackStreamAAudio::set_on_output_lost(Function<void()> on_output_lost)
{
    m_state->set_on_output_lost(move(on_output_lost));
}

PlaybackStreamAAudio::~PlaybackStreamAAudio()
{
    m_state->set_owner(nullptr);
    // The control thread owns the stream and closes it, so this only asks it to stop once it has finished with any task
    // it is running. The state stays alive until that thread has closed the stream.
    m_state->exit();
}

SampleSpecification PlaybackStreamAAudio::sample_specification() const
{
    return m_state->sample_specification();
}

NonnullRefPtr<Core::ThreadedPromise<void>> PlaybackStreamAAudio::resume()
{
    auto promise = Core::ThreadedPromise<void>::create();
    if (!m_state->is_running()) {
        promise->reject(Error::from_string_literal("AAudio playback stream is shutting down"));
        return promise;
    }

    m_state->enqueue([state = m_state, promise] {
        if (auto result = state->start(); result.is_error())
            promise->reject(result.release_error());
        else
            promise->resolve();
    });
    return promise;
}

NonnullRefPtr<Core::ThreadedPromise<void>> PlaybackStreamAAudio::drain_buffer_and_suspend()
{
    auto promise = Core::ThreadedPromise<void>::create();
    if (!m_state->is_running()) {
        promise->reject(Error::from_string_literal("AAudio playback stream is shutting down"));
        return promise;
    }

    m_state->enqueue([state = m_state, promise] {
        if (auto result = state->drain_and_pause(); result.is_error())
            promise->reject(result.release_error());
        else
            promise->resolve();
    });
    return promise;
}

NonnullRefPtr<Core::ThreadedPromise<void>> PlaybackStreamAAudio::discard_buffer_and_suspend()
{
    auto promise = Core::ThreadedPromise<void>::create();
    if (!m_state->is_running()) {
        promise->reject(Error::from_string_literal("AAudio playback stream is shutting down"));
        return promise;
    }

    m_state->enqueue([state = m_state, promise] {
        if (auto result = state->discard_and_pause(); result.is_error())
            promise->reject(result.release_error());
        else
            promise->resolve();
    });
    return promise;
}

void PlaybackStreamAAudio::notify_data_available()
{
    m_state->notify_data_available();
}

NonnullRefPtr<Core::ThreadedPromise<void>> PlaybackStreamAAudio::set_volume(double volume)
{
    auto promise = Core::ThreadedPromise<void>::create();
    m_state->set_volume(static_cast<float>(clamp(volume, 0.0, 1.0)));
    promise->resolve();
    return promise;
}

}
