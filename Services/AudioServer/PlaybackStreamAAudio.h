/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/NonnullRefPtr.h>
#include <LibAudio/PlaybackStream.h>

namespace Audio {

// Plays the AudioServer's mix through AAudio, the current Android output API (available since API level 26). The
// stream runs on AAudio's own callback thread; a control thread owned by the stream performs the AAudio calls that
// change its state, so the AudioServer's event loop is never blocked by an audio device.
class PlaybackStreamAAudio final : public PlaybackStream {
public:
    static NonnullRefPtr<CreatePromise> create(OutputState initial_output_state, u32 target_latency_ms, AudioDataRequestCallback&&);

    virtual SampleSpecification sample_specification() const override;

    virtual StringView name() const override { return "AAudio"sv; }
    virtual void set_on_output_lost(Function<void()>) override;

    virtual NonnullRefPtr<Core::ThreadedPromise<void>> resume() override;
    virtual NonnullRefPtr<Core::ThreadedPromise<void>> drain_buffer_and_suspend() override;
    virtual NonnullRefPtr<Core::ThreadedPromise<void>> discard_buffer_and_suspend() override;

    virtual void notify_data_available() override;

    virtual NonnullRefPtr<Core::ThreadedPromise<void>> set_volume(double) override;

private:
    // The AAudio stream, the control thread that owns it, and the state shared with the AAudio callbacks. It is kept
    // alive by the control thread until the stream has been closed, because the callbacks reach it through a raw
    // pointer.
    class InternalState;

    explicit PlaybackStreamAAudio(NonnullRefPtr<InternalState>);
    ~PlaybackStreamAAudio();

    NonnullRefPtr<InternalState> m_state;
};

}
