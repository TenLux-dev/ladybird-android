/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#![allow(clippy::unnecessary_wraps)]

// Video producer fallback tests built on fake decoders: a decoder that fails once inside receive_coded_data or
// take_next_output has to be blacklisted, replaced by the next installed decoder and not lose a frame.

use super::*;
use crate::decoders::raw_yuv_video_decoder::VideoFramePool;
use crate::decoders::registry::is_video_decoder_selection_blacklisted;
use libmedia_rust::codec_id::track_type_from_codec_id;
use libmedia_rust::color::color_metadata::ColorMetadata;
use libmedia_rust::decoder_capabilities::DecoderCapabilities;
use libmedia_rust::decoder_selection::VideoDecoderSelection;
use libmedia_rust::subsampling::Subsampling;
use libmedia_rust::video_decoder::{DecodeCompletedCallback, DecodeIntent, StorageFreedCallback, VideoDecoder};
use libmedia_rust::video_decoder_registry::VideoDecoderRegistration;
use std::collections::VecDeque;
use std::sync::atomic::{AtomicU8, Ordering};

#[derive(Clone, Copy, PartialEq, Eq)]
enum InjectedFailure {
    None,
    OnReceive,
    OnTakeOutput,
}

const NO_FAILURE: u8 = 0;
const FAIL_ON_RECEIVE: u8 = 1;
const FAIL_ON_TAKE_OUTPUT: u8 = 2;

static INJECTED_VIDEO_FAILURE: AtomicU8 = AtomicU8::new(NO_FAILURE);
static FAIL_ONCE_VIDEO_DECODERS_CREATED: AtomicUsize = AtomicUsize::new(0);
static GOOD_VIDEO_DECODERS_CREATED: AtomicUsize = AtomicUsize::new(0);

// Makes one output frame for every coded frame it accepts. A fail-once instance rejects its first receive or its
// first output with a fatal decoder error, once.
struct ScriptedVideoDecoder {
    failure: InjectedFailure,
    pending_outputs: VecDeque<(Duration, Duration)>,
    reached_end_of_stream: bool,
    frame_pool: VideoFramePool,
    name: &'static str,
}

impl ScriptedVideoDecoder {
    fn new(failure: InjectedFailure, name: &'static str) -> Self {
        Self {
            failure,
            pending_outputs: VecDeque::new(),
            reached_end_of_stream: false,
            frame_pool: VideoFramePool::create().unwrap(),
            name,
        }
    }
}

impl VideoDecoder for ScriptedVideoDecoder {
    fn set_storage_freed_callback(&mut self, callback: Option<StorageFreedCallback>) {
        self.frame_pool.set_slot_freed_callback(callback);
    }

    fn set_decode_completed_callback(&mut self, _: Option<DecodeCompletedCallback>) {}

    fn has_any_decode_in_progress(&self) -> bool {
        false
    }

    fn receive_coded_data(&mut self, coded_frame: &CodedFrame, _: DecodeIntent) -> DecoderErrorOr<()> {
        if self.failure == InjectedFailure::OnReceive {
            self.failure = InjectedFailure::None;
            return Err(DecoderError::with_description(
                DecoderErrorCategory::Unknown,
                "Injected failure while receiving coded data",
            ));
        }
        self.pending_outputs
            .push_back((coded_frame.presentation_timestamp(), coded_frame.duration()));
        Ok(())
    }

    fn signal_end_of_stream(&mut self) {
        self.reached_end_of_stream = true;
    }

    fn take_next_output(
        &mut self,
        container_color_metadata: &ColorMetadata,
        _: Option<Duration>,
    ) -> DecoderErrorOr<Arc<VideoFrame>> {
        if self.failure == InjectedFailure::OnTakeOutput {
            self.failure = InjectedFailure::None;
            return Err(DecoderError::with_description(
                DecoderErrorCategory::Unknown,
                "Injected failure while taking output",
            ));
        }
        let Some((timestamp, duration)) = self.pending_outputs.pop_front() else {
            let category = if self.reached_end_of_stream {
                DecoderErrorCategory::EndOfStream
            } else {
                DecoderErrorCategory::NeedsMoreInput
            };
            return Err(DecoderError::with_description(category, "No output is pending"));
        };
        let frame_size = WithholdingVideoDecoder::FRAME_SIZE;
        let byte_count = (frame_size.width() * frame_size.height() * 3 / 2) as usize;
        let Some(acquired_buffer) = self.frame_pool.try_acquire(byte_count) else {
            self.pending_outputs.push_front((timestamp, duration));
            return Err(DecoderError::with_description(
                DecoderErrorCategory::TryAgain,
                "No video frame slot is free",
            ));
        };
        Ok(Arc::new(VideoFrame::new(
            timestamp,
            duration,
            frame_size,
            8,
            Subsampling::yuv420(),
            *container_color_metadata,
            acquired_buffer.storage,
            None,
        )))
    }

    fn flush(&mut self) {
        self.pending_outputs.clear();
        self.reached_end_of_stream = false;
    }

    fn name(&self) -> String {
        self.name.to_string()
    }
}

fn scripted_video_capable(codec: &ParsedCodec) -> Option<DecoderCapabilities> {
    (track_type_from_codec_id(codec.codec_id()) == TrackType::Video).then_some(DecoderCapabilities {
        smooth: true,
        power_efficient: false,
    })
}

fn create_fail_once_video_decoder(_: CodecID, _: &[u8]) -> DecoderErrorOr<Box<dyn VideoDecoder>> {
    FAIL_ONCE_VIDEO_DECODERS_CREATED.fetch_add(1, Ordering::SeqCst);
    let failure = match INJECTED_VIDEO_FAILURE.load(Ordering::SeqCst) {
        FAIL_ON_RECEIVE => InjectedFailure::OnReceive,
        FAIL_ON_TAKE_OUTPUT => InjectedFailure::OnTakeOutput,
        _ => InjectedFailure::None,
    };
    Ok(Box::new(ScriptedVideoDecoder::new(
        failure,
        "fail-once test video decoder",
    )))
}

fn create_good_video_decoder(_: CodecID, _: &[u8]) -> DecoderErrorOr<Box<dyn VideoDecoder>> {
    GOOD_VIDEO_DECODERS_CREATED.fetch_add(1, Ordering::SeqCst);
    Ok(Box::new(ScriptedVideoDecoder::new(
        InjectedFailure::None,
        "good test video decoder",
    )))
}

static FAIL_ONCE_VIDEO_DECODERS: [VideoDecoderRegistration; 1] = [VideoDecoderRegistration::Functions {
    capabilities: scripted_video_capable,
    create: create_fail_once_video_decoder,
}];

static GOOD_VIDEO_DECODERS: [VideoDecoderRegistration; 1] = [VideoDecoderRegistration::Functions {
    capabilities: scripted_video_capable,
    create: create_good_video_decoder,
}];

// The two sets stand for the real Android installation: the MediaCodec set first and the FFmpeg set after it.
fn install_fail_once_video_decoders(failure: u8) -> MutexGuard<'static, ()> {
    let installed_decoders = lock_installed_decoders_for_test();
    FAIL_ONCE_VIDEO_DECODERS_CREATED.store(0, Ordering::SeqCst);
    GOOD_VIDEO_DECODERS_CREATED.store(0, Ordering::SeqCst);
    INJECTED_VIDEO_FAILURE.store(failure, Ordering::SeqCst);
    install_video_decoders(vec![
        VideoDecoderSet::Registrations(&FAIL_ONCE_VIDEO_DECODERS),
        VideoDecoderSet::Registrations(&GOOD_VIDEO_DECODERS),
    ]);
    installed_decoders
}

fn take_frame_until_end_within_time_limit(
    producer: &DecodedVideoProducer,
    event_loop: &ManuallyPumpedEventLoop,
    time_limit: Duration,
) -> Option<Arc<VideoFrame>> {
    let deadline = MonotonicTime::now() + time_limit;
    loop {
        let output = producer.peek();
        if output.status == PipelineStatus::HaveData {
            producer.consume();
            return output.frame;
        }
        if output.status == PipelineStatus::EndOfStream || output.status == PipelineStatus::Error {
            return None;
        }
        if MonotonicTime::now() >= deadline {
            return None;
        }
        event_loop.pump();
    }
}

fn start_scripted_video_producer(event_loop: &Arc<ManuallyPumpedEventLoop>, path: &str) -> Arc<DecodedVideoProducer> {
    let DemuxerAndTrack { demuxer, track } = demuxer_and_video_track_for(path);
    let producer = try_create_producer(event_loop, demuxer, &track);
    producer.set_error_handler(Some(fail_on_decoding_error()));
    producer.start();
    producer
}

fn expect_frames_at_sample_timestamps(
    producer: &DecodedVideoProducer,
    event_loop: &ManuallyPumpedEventLoop,
    path: &str,
    frame_count: usize,
    context: &str,
) {
    let sample_timestamps = presentation_timestamps_of_first_samples(path, frame_count);
    assert_eq!(sample_timestamps.len(), frame_count);
    let time_limit = Duration::from_seconds(5);
    for (index, &expected_timestamp) in sample_timestamps.iter().enumerate() {
        let frame = take_frame_until_end_within_time_limit(producer, event_loop, time_limit)
            .unwrap_or_else(|| panic!("{context}: timed out waiting for frame {index}"));
        assert_eq!(
            frame.timestamp(),
            expected_timestamp,
            "{context}: frame {index} is not the frame at the stream's timestamp"
        );
    }
}

#[test]
fn a_video_decoder_failing_to_receive_is_blacklisted_and_the_next_decoder_repeats_the_frame() {
    let _installed_decoders = install_fail_once_video_decoders(FAIL_ON_RECEIVE);
    let path = "./vp9_in_webm.webm";
    let event_loop = ManuallyPumpedEventLoop::create();
    let producer = start_scripted_video_producer(&event_loop, path);

    expect_frames_at_sample_timestamps(&producer, &event_loop, path, 6, "receive failure");

    assert_eq!(FAIL_ONCE_VIDEO_DECODERS_CREATED.load(Ordering::SeqCst), 1);
    assert!(GOOD_VIDEO_DECODERS_CREATED.load(Ordering::SeqCst) >= 1);
    assert!(is_video_decoder_selection_blacklisted(VideoDecoderSelection::new(0, 0)));
    assert!(!is_video_decoder_selection_blacklisted(VideoDecoderSelection::new(
        1, 0
    )));

    let debug_info = producer.debug_info();
    assert_eq!(debug_info.decoding.fallbacks.len(), 1);
    assert_eq!(
        debug_info.decoding.fallbacks[0].decoder_name,
        "fail-once test video decoder"
    );
    assert_eq!(
        debug_info.decoding.fallbacks[0].error.category(),
        DecoderErrorCategory::Unknown
    );
    assert_eq!(
        debug_info.decoding.decoder_name.as_deref(),
        Some("good test video decoder")
    );

    // A second stream in the same process goes straight to the next decoder: the blacklisted one is never created
    // again.
    drop(producer);
    let second_event_loop = ManuallyPumpedEventLoop::create();
    let second_producer = start_scripted_video_producer(&second_event_loop, path);
    let sample_timestamps = presentation_timestamps_of_first_samples(path, 1);
    let first_frame =
        take_frame_until_end_within_time_limit(&second_producer, &second_event_loop, Duration::from_seconds(5))
            .expect("The second stream produced no frame");
    assert_eq!(first_frame.timestamp(), sample_timestamps[0]);
    assert_eq!(FAIL_ONCE_VIDEO_DECODERS_CREATED.load(Ordering::SeqCst), 1);
    assert!(GOOD_VIDEO_DECODERS_CREATED.load(Ordering::SeqCst) >= 2);
    assert!(second_producer.debug_info().decoding.fallbacks.is_empty());
    drop(second_producer);

    // Installing the decoders again, as a fresh process would, clears the blacklist.
    install_video_decoders(vec![
        VideoDecoderSet::Registrations(&FAIL_ONCE_VIDEO_DECODERS),
        VideoDecoderSet::Registrations(&GOOD_VIDEO_DECODERS),
    ]);
    assert!(!is_video_decoder_selection_blacklisted(VideoDecoderSelection::new(
        0, 0
    )));
}

#[test]
fn a_video_decoder_failing_to_produce_output_is_blacklisted_and_the_replacement_resubmits_from_a_keyframe() {
    let _installed_decoders = install_fail_once_video_decoders(FAIL_ON_TAKE_OUTPUT);
    let path = "./vp9_in_webm.webm";
    let event_loop = ManuallyPumpedEventLoop::create();
    let producer = start_scripted_video_producer(&event_loop, path);

    expect_frames_at_sample_timestamps(&producer, &event_loop, path, 6, "output failure");

    assert_eq!(FAIL_ONCE_VIDEO_DECODERS_CREATED.load(Ordering::SeqCst), 1);
    assert!(GOOD_VIDEO_DECODERS_CREATED.load(Ordering::SeqCst) >= 1);
    assert!(is_video_decoder_selection_blacklisted(VideoDecoderSelection::new(0, 0)));
    assert!(!is_video_decoder_selection_blacklisted(VideoDecoderSelection::new(
        1, 0
    )));

    let debug_info = producer.debug_info();
    assert_eq!(debug_info.decoding.fallbacks.len(), 1);
    assert_eq!(
        debug_info.decoding.fallbacks[0].decoder_name,
        "fail-once test video decoder"
    );
    assert_eq!(
        debug_info.decoding.fallbacks[0].error.category(),
        DecoderErrorCategory::Unknown
    );
    assert_eq!(
        debug_info.decoding.decoder_name.as_deref(),
        Some("good test video decoder")
    );
    drop(producer);
}
