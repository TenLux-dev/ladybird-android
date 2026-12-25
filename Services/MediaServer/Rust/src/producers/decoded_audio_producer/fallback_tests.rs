/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#![allow(clippy::unnecessary_wraps)]

// Decoder fallback tests that run without the C++ libraries: a fake decoder fails once inside coded data, the next
// installed decoder takes over, and later streams in the same process pass the failed decoder over.

use super::*;
use crate::audio::audio_converter::AudioConverter;
use crate::decoders::registry::tests::lock_installed_decoders_for_test;
use crate::decoders::registry::{install_audio_decoders, is_audio_decoder_selection_blacklisted};
use crate::tests::ManuallyPumpedEventLoop;
use crate::tests::streams::load_test_file;
use ak::error::ErrorOr;
use libaudio_rust::channel_map::ChannelMap;
use libaudio_rust::sample_specification::SampleSpecification;
use libmedia_rust::audio_decoder_registry::AudioDecoderRegistration;
use libmedia_rust::codec_id::{CodecID, track_type_from_codec_id};
use libmedia_rust::decoder_capabilities::DecoderCapabilities;
use libmedia_rust::demuxer_registry::create_demuxer;
use libmedia_rust::media_stream::MediaStream;
use libmedia_rust::pipeline_status::PipelineStatus;
use libmedia_rust::track_type::TrackType;
use std::collections::VecDeque;
use std::sync::atomic::{AtomicUsize, Ordering};

const TEST_BLOCK_FRAME_COUNT: usize = 1024;
const TEST_SAMPLE_SPECIFICATION: SampleSpecification = SampleSpecification::new(48_000, ChannelMap::stereo());

// Hands blocks straight back, with no conversion: enough for the fake decoders, whose blocks already have the
// track's sample specification.
#[derive(Default)]
struct PassThroughAudioConverter {
    blocks: VecDeque<AudioBlock>,
    reached_end_of_stream: bool,
}

impl AudioConverter for PassThroughAudioConverter {
    fn set_output_sample_specification(&mut self, _: SampleSpecification) -> ErrorOr<()> {
        Ok(())
    }

    fn push_block(&mut self, block: &AudioBlock) -> ErrorOr<()> {
        self.blocks.push_back(block.clone());
        Ok(())
    }

    fn retrieve_block(&mut self, into: &mut AudioBlock) -> DecoderErrorOr<()> {
        if let Some(block) = self.blocks.pop_front() {
            into.copy_from(&block);
            return Ok(());
        }
        if self.reached_end_of_stream {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::EndOfStream,
                "Every pushed block was retrieved",
            ));
        }
        Err(DecoderError::with_description(
            DecoderErrorCategory::NeedsMoreInput,
            "No block was pushed yet",
        ))
    }

    fn signal_end_of_stream(&mut self) {
        self.reached_end_of_stream = true;
    }

    fn flush(&mut self) {
        self.blocks.clear();
        self.reached_end_of_stream = false;
    }
}

// Makes one block of silence for every coded frame it accepts. A fail-once instance rejects the first coded frame
// it receives with a fatal decoder error, without accepting it.
struct TestAudioDecoder {
    sample_specification: SampleSpecification,
    fail_once_on_receive: bool,
    // Once the decoder has written this many blocks, its next write fails with a fatal decoder error.
    fail_on_write: Option<usize>,
    written_blocks: usize,
    pending_coded_frames: VecDeque<Duration>,
    reached_end_of_stream: bool,
    name: &'static str,
}

impl TestAudioDecoder {
    fn new(fail_once_on_receive: bool, fail_on_write: Option<usize>, name: &'static str) -> Self {
        Self {
            sample_specification: TEST_SAMPLE_SPECIFICATION,
            fail_once_on_receive,
            fail_on_write,
            written_blocks: 0,
            pending_coded_frames: VecDeque::new(),
            reached_end_of_stream: false,
            name,
        }
    }
}

impl AudioDecoder for TestAudioDecoder {
    fn receive_coded_data(&mut self, coded_frame: &CodedFrame) -> DecoderErrorOr<()> {
        if self.fail_once_on_receive {
            self.fail_once_on_receive = false;
            return Err(DecoderError::with_description(
                DecoderErrorCategory::Unknown,
                "Injected failure while receiving coded data",
            ));
        }
        self.pending_coded_frames
            .push_back(coded_frame.presentation_timestamp());
        Ok(())
    }

    fn signal_end_of_stream(&mut self) {
        self.reached_end_of_stream = true;
    }

    fn write_next_block(&mut self, block: &mut AudioBlock) -> DecoderErrorOr<()> {
        if self.fail_on_write == Some(self.written_blocks) {
            self.fail_on_write = None;
            return Err(DecoderError::with_description(
                DecoderErrorCategory::Unknown,
                "Injected failure while writing decoded audio",
            ));
        }
        let Some(timestamp) = self.pending_coded_frames.pop_front() else {
            let category = if self.reached_end_of_stream {
                DecoderErrorCategory::EndOfStream
            } else {
                DecoderErrorCategory::NeedsMoreInput
            };
            return Err(DecoderError::with_description(category, "No decoded block is pending"));
        };
        let frame_count = TEST_BLOCK_FRAME_COUNT.min(AudioBlock::max_frame_count(usize::from(
            self.sample_specification.channel_count(),
        )));
        block.initialize_at_media_time(self.sample_specification, timestamp, frame_count);
        for channel in 0..usize::from(block.channel_count()) {
            block.set_sample(channel, 0, 0.25);
        }
        self.written_blocks = self.written_blocks.wrapping_add(1);
        Ok(())
    }

    fn flush(&mut self) {
        self.pending_coded_frames.clear();
        self.reached_end_of_stream = false;
    }

    fn name(&self) -> String {
        self.name.to_string()
    }
}

static FAIL_ONCE_AUDIO_DECODERS_CREATED: AtomicUsize = AtomicUsize::new(0);
static GOOD_AUDIO_DECODERS_CREATED: AtomicUsize = AtomicUsize::new(0);

fn audio_capable(codec: &ParsedCodec) -> Option<DecoderCapabilities> {
    (track_type_from_codec_id(codec.codec_id()) == TrackType::Audio).then_some(DecoderCapabilities {
        smooth: true,
        power_efficient: false,
    })
}

fn create_fail_once_audio_decoder(
    _: CodecID,
    _: &SampleSpecification,
    _: &[u8],
) -> DecoderErrorOr<Box<dyn AudioDecoder>> {
    FAIL_ONCE_AUDIO_DECODERS_CREATED.fetch_add(1, Ordering::SeqCst);
    Ok(Box::new(TestAudioDecoder::new(
        true,
        None,
        "fail-once test audio decoder",
    )))
}

fn create_good_audio_decoder(_: CodecID, _: &SampleSpecification, _: &[u8]) -> DecoderErrorOr<Box<dyn AudioDecoder>> {
    GOOD_AUDIO_DECODERS_CREATED.fetch_add(1, Ordering::SeqCst);
    Ok(Box::new(TestAudioDecoder::new(false, None, "good test audio decoder")))
}

static FAIL_ONCE_AUDIO_DECODERS: [AudioDecoderRegistration; 1] = [AudioDecoderRegistration::Functions {
    capabilities: audio_capable,
    create: create_fail_once_audio_decoder,
}];

static GOOD_AUDIO_DECODERS: [AudioDecoderRegistration; 1] = [AudioDecoderRegistration::Functions {
    capabilities: audio_capable,
    create: create_good_audio_decoder,
}];

fn create_started_test_audio_producer(
    event_loop: &Arc<ManuallyPumpedEventLoop>,
    path: &str,
) -> (Arc<DecodedAudioProducer>, Arc<dyn Demuxer>) {
    let stream: Arc<dyn MediaStream> = load_test_file(path);
    let demuxer = create_demuxer(&stream).unwrap();
    let tracks = demuxer.get_tracks_for_type(TrackType::Audio).unwrap();
    assert!(!tracks.is_empty());
    let producer = DecodedAudioProducer::try_create_with_converter(
        event_loop.handle(),
        &demuxer,
        &tracks[0],
        Box::new(PassThroughAudioConverter::default()),
        DEFAULT_AUTO_SUSPEND_IDLE_TIMEOUT,
    )
    .unwrap();
    producer.set_error_handler(Some(Box::new(|error| {
        panic!("An error occurred while decoding: {}", error.description());
    })));
    producer
        .set_output_sample_specification(TEST_SAMPLE_SPECIFICATION)
        .unwrap();
    producer.start();
    (producer, demuxer)
}

fn take_block_within_time_limit(
    producer: &DecodedAudioProducer,
    event_loop: &ManuallyPumpedEventLoop,
    time_limit: Duration,
) -> Option<AudioBlock> {
    let deadline = MonotonicTime::now() + time_limit;
    loop {
        let mut block = None;
        let mut status = PipelineStatus::Pending;
        producer.peek(&mut |output| {
            status = output.status;
            if let Some(peeked_block) = output.block {
                block = Some(peeked_block.clone());
            }
        });
        if let Some(block) = block {
            producer.consume();
            return Some(block);
        }
        if status == PipelineStatus::EndOfStream || MonotonicTime::now() >= deadline {
            return None;
        }
        event_loop.pump();
    }
}

#[test]
fn a_failing_audio_decoder_is_blacklisted_and_the_next_decoder_retries_the_frame() {
    let _installed_decoders = lock_installed_decoders_for_test();
    FAIL_ONCE_AUDIO_DECODERS_CREATED.store(0, Ordering::SeqCst);
    GOOD_AUDIO_DECODERS_CREATED.store(0, Ordering::SeqCst);
    install_audio_decoders(vec![&FAIL_ONCE_AUDIO_DECODERS, &GOOD_AUDIO_DECODERS]);

    let event_loop = ManuallyPumpedEventLoop::create();
    let (producer, demuxer) = create_started_test_audio_producer(&event_loop, "./aac_lc_in_matroska.mka");
    let time_limit = Duration::from_seconds(5);
    let reference_stream: Arc<dyn MediaStream> = load_test_file("./aac_lc_in_matroska.mka");
    let reference_demuxer = create_demuxer(&reference_stream).unwrap();
    let reference_track = reference_demuxer
        .get_tracks_for_type(TrackType::Audio)
        .unwrap()
        .remove(0);
    let mut reference_reader = reference_demuxer.create_context_for_track(&reference_track).unwrap();
    let first_coded_timestamp = reference_reader
        .get_next_sample_for_track()
        .unwrap()
        .presentation_timestamp();
    drop(reference_reader);
    drop(reference_demuxer);
    drop(demuxer);

    // The failing decoder rejects the first frame; the next decoder has to accept that same frame and produce audio.
    let first_block = take_block_within_time_limit(&producer, &event_loop, time_limit)
        .expect("No audio block arrived after the receive failure");
    assert!(!first_block.is_empty());
    assert_eq!(first_block.media_time_start(), first_coded_timestamp);

    assert!(is_audio_decoder_selection_blacklisted(AudioDecoderSelection::new(0, 0)));
    assert!(!is_audio_decoder_selection_blacklisted(AudioDecoderSelection::new(
        1, 0
    )));
    assert_eq!(FAIL_ONCE_AUDIO_DECODERS_CREATED.load(Ordering::SeqCst), 1);
    assert_eq!(GOOD_AUDIO_DECODERS_CREATED.load(Ordering::SeqCst), 1);

    let debug_info = producer.debug_info();
    assert_eq!(debug_info.decoding.fallbacks.len(), 1);
    assert_eq!(
        debug_info.decoding.fallbacks[0].decoder_name,
        "fail-once test audio decoder"
    );
    assert_eq!(
        debug_info.decoding.fallbacks[0].error.category(),
        DecoderErrorCategory::Unknown
    );
    assert_eq!(
        debug_info.decoding.decoder_name.as_deref(),
        Some("good test audio decoder")
    );

    // Audio keeps flowing through the replacement decoder without any further errors.
    for block_number in 0..3 {
        assert!(
            take_block_within_time_limit(&producer, &event_loop, time_limit).is_some(),
            "No audio block {block_number} arrived from the replacement decoder"
        );
    }
    assert_eq!(FAIL_ONCE_AUDIO_DECODERS_CREATED.load(Ordering::SeqCst), 1);

    // A second stream in the same process never creates the blacklisted decoder again: it goes straight to the next
    // one, which is the FFmpeg slot of the real Android installation.
    drop(producer);
    let second_event_loop = ManuallyPumpedEventLoop::create();
    let (second_producer, _second_demuxer) =
        create_started_test_audio_producer(&second_event_loop, "./aac_lc_in_matroska.mka");
    let second_first_block = take_block_within_time_limit(&second_producer, &second_event_loop, time_limit)
        .expect("The second stream produced no audio block");
    assert!(!second_first_block.is_empty());
    assert_eq!(FAIL_ONCE_AUDIO_DECODERS_CREATED.load(Ordering::SeqCst), 1);
    assert_eq!(GOOD_AUDIO_DECODERS_CREATED.load(Ordering::SeqCst), 2);
    assert!(second_producer.debug_info().decoding.fallbacks.is_empty());
    drop(second_producer);

    // Installing the decoders again, as a fresh process would, clears the blacklist.
    install_audio_decoders(vec![&FAIL_ONCE_AUDIO_DECODERS, &GOOD_AUDIO_DECODERS]);
    assert!(!is_audio_decoder_selection_blacklisted(AudioDecoderSelection::new(
        0, 0
    )));
}

static FAIL_ONCE_AUDIO_OUTPUT_DECODERS_CREATED: AtomicUsize = AtomicUsize::new(0);
static AUDIO_OUTPUT_FAILURE_AFTER_BLOCKS: AtomicUsize = AtomicUsize::new(0);

fn create_fail_once_audio_output_decoder(
    _: CodecID,
    _: &SampleSpecification,
    _: &[u8],
) -> DecoderErrorOr<Box<dyn AudioDecoder>> {
    FAIL_ONCE_AUDIO_OUTPUT_DECODERS_CREATED.fetch_add(1, Ordering::SeqCst);
    let fail_on_write = Some(AUDIO_OUTPUT_FAILURE_AFTER_BLOCKS.load(Ordering::SeqCst));
    Ok(Box::new(TestAudioDecoder::new(
        false,
        fail_on_write,
        "fail-once output test audio decoder",
    )))
}

static FAIL_ONCE_AUDIO_OUTPUT_DECODERS: [AudioDecoderRegistration; 1] = [AudioDecoderRegistration::Functions {
    capabilities: audio_capable,
    create: create_fail_once_audio_output_decoder,
}];

fn coded_timestamps_of_audio_stream(path: &str, count: usize) -> Vec<Duration> {
    let stream: Arc<dyn MediaStream> = load_test_file(path);
    let demuxer = create_demuxer(&stream).unwrap();
    let track = demuxer.get_tracks_for_type(TrackType::Audio).unwrap().remove(0);
    let mut reader = demuxer.create_context_for_track(&track).unwrap();
    (0..count)
        .map(|_| reader.get_next_sample_for_track().unwrap().presentation_timestamp())
        .collect()
}

// The frame index of a block is rounded to a whole sample, so a block that is clamped to start at the previous
// block's end can be off by a nanosecond from that end.
fn assert_blocks_continue(previous_end: Duration, next_start: Duration, context: &str, index: usize) {
    let difference = if next_start >= previous_end {
        next_start - previous_end
    } else {
        previous_end - next_start
    };
    assert!(
        difference <= Duration::from_nanoseconds(2),
        "{context}: audio block {index} does not continue where the previous block ended: {difference:?}"
    );
}

fn expect_blocks_at_coded_timestamps(
    producer: &DecodedAudioProducer,
    event_loop: &ManuallyPumpedEventLoop,
    coded_timestamps: &[Duration],
    context: &str,
) {
    let time_limit = Duration::from_seconds(5);
    let mut last_block_end = Duration::zero();
    for (index, &expected_timestamp) in coded_timestamps.iter().enumerate() {
        let block = take_block_within_time_limit(producer, event_loop, time_limit)
            .unwrap_or_else(|| panic!("{context}: timed out waiting for audio block {index}"));
        assert!(!block.is_empty());
        if index == 0 {
            assert_eq!(
                block.media_time_start(),
                expected_timestamp,
                "{context}: the first audio block is not at the stream's first timestamp"
            );
        } else {
            assert_blocks_continue(last_block_end, block.media_time_start(), context, index);
        }
        last_block_end = block.media_time_end();
    }
}

#[test]
fn a_failing_audio_output_is_blacklisted_and_the_next_decoder_resubmits_from_the_start() {
    let _installed_decoders = lock_installed_decoders_for_test();
    FAIL_ONCE_AUDIO_OUTPUT_DECODERS_CREATED.store(0, Ordering::SeqCst);
    GOOD_AUDIO_DECODERS_CREATED.store(0, Ordering::SeqCst);
    AUDIO_OUTPUT_FAILURE_AFTER_BLOCKS.store(0, Ordering::SeqCst);
    install_audio_decoders(vec![&FAIL_ONCE_AUDIO_OUTPUT_DECODERS, &GOOD_AUDIO_DECODERS]);

    let event_loop = ManuallyPumpedEventLoop::create();
    let path = "./aac_lc_in_matroska.mka";
    let coded_timestamps = coded_timestamps_of_audio_stream(path, 5);
    let (producer, _demuxer) = create_started_test_audio_producer(&event_loop, path);

    // The first decoder accepts a coded frame but fails on its first write_next_block. Nothing was handed downstream
    // yet, so the replacement is resubmitted from media time 0: the first block that covers 0 (-1 ms in this stream,
    // after the negative-timestamp priming frames) and every block after it have to come from the replacement,
    // instead of the frame that was accepted being lost.
    let expected_timestamps_after_resubmit = &coded_timestamps[2..];
    expect_blocks_at_coded_timestamps(
        &producer,
        &event_loop,
        expected_timestamps_after_resubmit,
        "first-write failure",
    );

    assert!(is_audio_decoder_selection_blacklisted(AudioDecoderSelection::new(0, 0)));
    assert!(!is_audio_decoder_selection_blacklisted(AudioDecoderSelection::new(
        1, 0
    )));
    assert_eq!(FAIL_ONCE_AUDIO_OUTPUT_DECODERS_CREATED.load(Ordering::SeqCst), 1);
    assert!(GOOD_AUDIO_DECODERS_CREATED.load(Ordering::SeqCst) >= 1);

    let debug_info = producer.debug_info();
    assert_eq!(debug_info.decoding.fallbacks.len(), 1);
    assert_eq!(
        debug_info.decoding.fallbacks[0].decoder_name,
        "fail-once output test audio decoder"
    );
    assert_eq!(
        debug_info.decoding.fallbacks[0].error.category(),
        DecoderErrorCategory::Unknown
    );
    assert_eq!(
        debug_info.decoding.decoder_name.as_deref(),
        Some("good test audio decoder")
    );
    drop(producer);

    // A second stream in the same process goes straight to the next decoder: the blacklisted one is never created
    // again.
    let second_event_loop = ManuallyPumpedEventLoop::create();
    let (second_producer, _second_demuxer) = create_started_test_audio_producer(&second_event_loop, path);
    let second_first_block =
        take_block_within_time_limit(&second_producer, &second_event_loop, Duration::from_seconds(5))
            .expect("The second stream produced no audio block");
    assert_eq!(second_first_block.media_time_start(), coded_timestamps[0]);
    assert_eq!(FAIL_ONCE_AUDIO_OUTPUT_DECODERS_CREATED.load(Ordering::SeqCst), 1);
    assert_eq!(GOOD_AUDIO_DECODERS_CREATED.load(Ordering::SeqCst), 2);
    assert!(second_producer.debug_info().decoding.fallbacks.is_empty());
    drop(second_producer);

    // Installing the decoders again, as a fresh process would, clears the blacklist.
    install_audio_decoders(vec![&FAIL_ONCE_AUDIO_OUTPUT_DECODERS, &GOOD_AUDIO_DECODERS]);
    assert!(!is_audio_decoder_selection_blacklisted(AudioDecoderSelection::new(
        0, 0
    )));
}

#[test]
fn a_mid_stream_audio_output_failure_resubmits_without_losing_or_repeating_audio() {
    let _installed_decoders = lock_installed_decoders_for_test();
    FAIL_ONCE_AUDIO_OUTPUT_DECODERS_CREATED.store(0, Ordering::SeqCst);
    GOOD_AUDIO_DECODERS_CREATED.store(0, Ordering::SeqCst);
    // Two blocks are written by the failed decoder; its third write fails after the stream has been playing.
    AUDIO_OUTPUT_FAILURE_AFTER_BLOCKS.store(2, Ordering::SeqCst);
    install_audio_decoders(vec![&FAIL_ONCE_AUDIO_OUTPUT_DECODERS, &GOOD_AUDIO_DECODERS]);

    let event_loop = ManuallyPumpedEventLoop::create();
    let path = "./aac_lc_in_matroska.mka";
    let coded_timestamps = coded_timestamps_of_audio_stream(path, 6);
    let (producer, _demuxer) = create_started_test_audio_producer(&event_loop, path);

    let time_limit = Duration::from_seconds(5);
    let mut blocks = Vec::new();
    for index in 0..coded_timestamps.len() {
        blocks.push(
            take_block_within_time_limit(&producer, &event_loop, time_limit)
                .unwrap_or_else(|| panic!("mid-stream failure: timed out waiting for audio block {index}")),
        );
    }
    // Blocks written before the failure: the first block starts at the stream's first timestamp, and the second is
    // clamped to continue exactly where the first ended.
    assert_eq!(blocks[0].media_time_start(), coded_timestamps[0]);
    assert_blocks_continue(
        blocks[0].media_time_end(),
        blocks[1].media_time_start(),
        "mid-stream failure",
        1,
    );
    // The failing write was for the third coded frame (-1 ms in this stream). The replacement has to produce that
    // frame's audio — not skip it — and the following blocks continue from it (the 0.333 ms between the previous
    // block's end and this container timestamp is just millisecond rounding of 1024 samples at 48 kHz).
    assert_eq!(blocks[2].media_time_start(), coded_timestamps[2]);
    assert!(
        blocks[2].media_time_start() >= blocks[1].media_time_end()
            && blocks[2].media_time_start() <= blocks[1].media_time_end() + Duration::from_milliseconds(1)
    );
    for index in 3..blocks.len() {
        assert_blocks_continue(
            blocks[index - 1].media_time_end(),
            blocks[index].media_time_start(),
            "mid-stream failure",
            index,
        );
    }

    assert!(is_audio_decoder_selection_blacklisted(AudioDecoderSelection::new(0, 0)));
    assert_eq!(FAIL_ONCE_AUDIO_OUTPUT_DECODERS_CREATED.load(Ordering::SeqCst), 1);
    assert!(GOOD_AUDIO_DECODERS_CREATED.load(Ordering::SeqCst) >= 1);

    let debug_info = producer.debug_info();
    assert_eq!(debug_info.decoding.fallbacks.len(), 1);
    assert_eq!(
        debug_info.decoding.fallbacks[0].decoder_name,
        "fail-once output test audio decoder"
    );
    assert_eq!(
        debug_info.decoding.fallbacks[0].error.category(),
        DecoderErrorCategory::Unknown
    );
    assert_eq!(
        debug_info.decoding.decoder_name.as_deref(),
        Some("good test audio decoder")
    );
    drop(producer);
}
