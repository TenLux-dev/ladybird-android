/*
 * Copyright (c) 2026-present, TenLux.
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! Host adapter tests for `MediaCodecAudioDecoder`.
//!
//! The adapter is driven against a scripted `AudioCore`, so configure, queue, drain/PCM mapping, flush, EOS,
//! AudioSpecificConfig reconfiguration, the fault hooks and the fallback bookkeeping are covered by `cargo test`
//! on a desktop without an NDK or a device. The real `AacDecoder` is exercised where the host permits it: the
//! argument validation and construction-error mapping of `try_create`.

use super::*;
use crate::mediacodec::fault_injection::host_tests::arm;
use libmedia_rust::decoder_error::is_decoder_error_blacklistable;
use libmedia_rust::frame_flags::FrameFlags;
use std::sync::{Arc, Mutex};
use tenlux_mediacodec::{ErrorCategory, MediaCodecError as CoreError};
// `Result::expect_err` needs `T: Debug`, which the decoder and frame types do not implement; this only needs the error.
trait ExpectDecoderError<T> {
    fn expect_error(self, context: &str) -> DecoderError;
}

impl<T> ExpectDecoderError<T> for DecoderErrorOr<T> {
    fn expect_error(self, context: &str) -> DecoderError {
        match self {
            Ok(_) => panic!("{context}"),
            Err(error) => error,
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Scripted core
// ---------------------------------------------------------------------------------------------------------------------

#[derive(Clone, Debug, PartialEq)]
struct FakePcmBlock {
    sample_rate: u32,
    timestamp_us: i64,
    channels: Vec<Vec<f32>>,
}

impl FakePcmBlock {
    fn stereo(sample_rate: u32, timestamp_us: i64, frame_count: usize) -> Self {
        let left: Vec<f32> = (0..frame_count).map(|frame| 0.5 - frame as f32 * 0.01).collect();
        let right: Vec<f32> = (0..frame_count).map(|frame| -0.25 + frame as f32 * 0.02).collect();
        Self {
            sample_rate,
            timestamp_us,
            channels: vec![left, right],
        }
    }

    fn mono(sample_rate: u32, timestamp_us: i64, frame_count: usize) -> Self {
        Self {
            sample_rate,
            timestamp_us,
            channels: vec![(0..frame_count).map(|frame| frame as f32 * 0.001).collect()],
        }
    }

    fn with_channels(sample_rate: u32, timestamp_us: i64, channels: Vec<Vec<f32>>) -> Self {
        Self {
            sample_rate,
            timestamp_us,
            channels,
        }
    }
}

impl AudioCoreBlock for FakePcmBlock {
    fn sample_rate(&self) -> u32 {
        self.sample_rate
    }
    fn channel_count(&self) -> usize {
        self.channels.len()
    }
    fn frame_count(&self) -> usize {
        self.channels.first().map_or(0, Vec::len)
    }
    fn timestamp_us(&self) -> i64 {
        self.timestamp_us
    }
    fn channel(&self, index: usize) -> Option<&[f32]> {
        self.channels.get(index).map(Vec::as_slice)
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
enum AudioCall {
    Reconfigure(Vec<u8>),
    Queue { data: Vec<u8>, pts_us: i64 },
    Drain,
    SignalEndOfStream,
    Flush,
}

#[derive(Default)]
struct FakeAudioState {
    created_with: Option<(u32, u8, Vec<u8>)>,
    calls: Vec<AudioCall>,
    output_batches: VecDeque<Vec<FakePcmBlock>>,
    reconfigure_results: VecDeque<tenlux_mediacodec::Result<()>>,
    queue_results: VecDeque<tenlux_mediacodec::Result<()>>,
    drain_errors: VecDeque<CoreError>,
    flush_error: Option<CoreError>,
    drained: bool,
}

type SharedAudioState = Arc<Mutex<FakeAudioState>>;

#[derive(Clone)]
struct FakeAudioCore {
    state: SharedAudioState,
}

fn alock(state: &SharedAudioState) -> std::sync::MutexGuard<'_, FakeAudioState> {
    state.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

impl AudioCore for FakeAudioCore {
    type Block = FakePcmBlock;

    fn reconfigure(&mut self, audio_specific_config: &[u8]) -> tenlux_mediacodec::Result<()> {
        let mut state = alock(&self.state);
        state.calls.push(AudioCall::Reconfigure(audio_specific_config.to_vec()));
        state.reconfigure_results.pop_front().unwrap_or(Ok(()))
    }

    fn queue(&mut self, data: &[u8], pts_us: i64) -> tenlux_mediacodec::Result<()> {
        let mut state = alock(&self.state);
        state.calls.push(AudioCall::Queue {
            data: data.to_vec(),
            pts_us,
        });
        state.queue_results.pop_front().unwrap_or(Ok(()))
    }

    fn drain(&mut self) -> tenlux_mediacodec::Result<Vec<Self::Block>> {
        let mut state = alock(&self.state);
        state.calls.push(AudioCall::Drain);
        if let Some(error) = state.drain_errors.pop_front() {
            return Err(error);
        }
        Ok(state.output_batches.pop_front().unwrap_or_default())
    }

    fn signal_end_of_stream(&mut self) {
        alock(&self.state).calls.push(AudioCall::SignalEndOfStream);
    }

    fn flush(&mut self) -> tenlux_mediacodec::Result<()> {
        let mut state = alock(&self.state);
        state.calls.push(AudioCall::Flush);
        match state.flush_error.take() {
            Some(error) => Err(error),
            None => Ok(()),
        }
    }

    fn is_drained(&self) -> bool {
        alock(&self.state).drained
    }
}

fn stereo(rate: u32) -> SampleSpecification {
    SampleSpecification::new(rate, ChannelMap::stereo())
}

fn surround_5_1(rate: u32) -> SampleSpecification {
    SampleSpecification::new(rate, ChannelMap::surround_5_1())
}

fn surround_7_1(rate: u32) -> SampleSpecification {
    SampleSpecification::new(rate, ChannelMap::surround_7_1())
}

// LC AAC at 48 kHz stereo: 0x11 0x90 is an AudioSpecificConfig with audioObjectType 2, rate index 3, 2 channels.
const AAC_LC_48K_STEREO: [u8; 2] = [0x11, 0x90];

// Builds an adapter through the production configure path with a scripted core in place of the crate's decoder.
fn audio_adapter_for(
    sample_specification: &SampleSpecification,
    asc: &[u8],
) -> (MediaCodecAudioDecoder<FakeAudioCore>, SharedAudioState) {
    let state: SharedAudioState = Arc::new(Mutex::new(FakeAudioState::default()));
    let captured = state.clone();
    let adapter = MediaCodecAudioDecoder::<FakeAudioCore>::try_create_decoder_with(
        CodecID::AAC,
        sample_specification,
        asc,
        move |sample_rate, channel_count, audio_specific_config| {
            alock(&captured).created_with = Some((sample_rate, channel_count, audio_specific_config.to_vec()));
            Ok(FakeAudioCore { state: captured })
        },
    )
    .expect("the scripted core is configured for AAC");
    (adapter, state)
}

fn aac_frame(pts_ms: i64, data: &[u8]) -> CodedFrame {
    CodedFrame::new(
        CodecID::AAC,
        Duration::from_milliseconds(pts_ms),
        Duration::from_milliseconds(pts_ms),
        Duration::from_milliseconds(21),
        FrameFlags::Keyframe,
        data.into(),
        None,
    )
}

fn with_asc(mut frame: CodedFrame, asc: &[u8]) -> CodedFrame {
    frame.set_new_codec_configuration(asc.into());
    frame
}

fn audio_queue_calls(state: &SharedAudioState) -> Vec<(Vec<u8>, i64)> {
    alock(state)
        .calls
        .iter()
        .filter_map(|call| match call {
            AudioCall::Queue { data, pts_us } => Some((data.clone(), *pts_us)),
            _ => None,
        })
        .collect()
}

fn write(decoder: &mut MediaCodecAudioDecoder<FakeAudioCore>) -> DecoderErrorOr<AudioBlock> {
    let mut block = AudioBlock::default();
    decoder.write_next_block(&mut block)?;
    Ok(block)
}

// ---------------------------------------------------------------------------------------------------------------------
// Mapping and capability gating
// ---------------------------------------------------------------------------------------------------------------------

#[test]
fn audio_capabilities_accept_aac_lc_sbr_and_ps_and_refuse_other_object_types_or_codecs() {
    let aac_format = |object_type_indication: u8, audio_object_type: Option<u32>| {
        ParsedCodec::from_aac(aac::Parameters {
            object_type_indication,
            audio_object_type,
        })
    };
    let offered = |codec: &ParsedCodec| MediaCodecAudioDecoder::capabilities_with_probe(codec, |_| true).is_some();

    // AAC-LC, HE-AAC (SBR) and HE-AACv2 (PS) are the object types the platform decoder is claimed for.
    for object_type in [
        aac::LOW_COMPLEXITY_AUDIO_OBJECT_TYPE,
        aac::SPECTRAL_BAND_REPLICATION_AUDIO_OBJECT_TYPE,
        aac::PARAMETRIC_STEREO_AUDIO_OBJECT_TYPE,
    ] {
        let codec = aac_format(aac::MPEG4_AUDIO_OBJECT_TYPE_INDICATION, Some(object_type));
        let mut probed = Vec::new();
        let available = MediaCodecAudioDecoder::capabilities_with_probe(&codec, |mime| {
            probed.push(mime.to_owned());
            true
        });
        assert_eq!(
            available,
            Some(DecoderCapabilities {
                smooth: true,
                power_efficient: true
            }),
            "object type {object_type}"
        );
        assert_eq!(probed, vec!["audio/mp4a-latm".to_owned()]);
        assert_eq!(MediaCodecAudioDecoder::capabilities_with_probe(&codec, |_| false), None);
    }
    for object_type in [
        aac::MAIN_AUDIO_OBJECT_TYPE,
        aac::SCALABLE_SAMPLING_RATE_AUDIO_OBJECT_TYPE,
        aac::LONG_TERM_PREDICTION_AUDIO_OBJECT_TYPE,
        aac::LOW_DELAY_AUDIO_OBJECT_TYPE,
        aac::ENHANCED_LOW_DELAY_AUDIO_OBJECT_TYPE,
    ] {
        assert!(
            !offered(&aac_format(aac::MPEG4_AUDIO_OBJECT_TYPE_INDICATION, Some(object_type))),
            "object type {object_type} must stay on FFmpeg"
        );
    }
    // Another object-type indication is left to the decoder, and a parameterless AAC description is claimed.
    assert!(offered(&aac_format(0, Some(aac::MAIN_AUDIO_OBJECT_TYPE))));
    assert!(offered(&ParsedCodec::new(CodecID::AAC)));

    // Every non-AAC codec stays on FFmpeg and is refused without probing the platform.
    for codec in [
        ParsedCodec::new(CodecID::Opus),
        ParsedCodec::new(CodecID::MP3),
        ParsedCodec::new(CodecID::FLAC),
        ParsedCodec::new(CodecID::Vorbis),
        ParsedCodec::new(CodecID::H264),
        ParsedCodec::new(CodecID::H265),
        ParsedCodec::new(CodecID::VP9),
        ParsedCodec::new(CodecID::RawYUV),
    ] {
        let audio = MediaCodecAudioDecoder::capabilities_with_probe(&codec, |_| {
            panic!("must not probe the platform for {codec:?}")
        });
        assert_eq!(audio, None, "{codec:?}");
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Configure
// ---------------------------------------------------------------------------------------------------------------------

#[test]
fn the_real_aac_core_is_only_created_for_aac_and_its_construction_error_is_mapped() {
    let spec = stereo(48_000);
    // Non-AAC codecs are refused by the adapter before the crate is called.
    for codec_id in [
        CodecID::Opus,
        CodecID::MP3,
        CodecID::FLAC,
        CodecID::Vorbis,
        CodecID::H264,
        CodecID::RawYUV,
    ] {
        let error =
            MediaCodecAudioDecoder::try_create(codec_id, &spec, &AAC_LC_48K_STEREO).expect_error("non-AAC audio codec");
        assert_eq!(error.category(), DecoderErrorCategory::NotImplemented, "{codec_id:?}");
    }
    // Empty / oversized AudioSpecificConfig and an invalid container sample specification are refused up front.
    let error = MediaCodecAudioDecoder::try_create(CodecID::AAC, &spec, &[]).expect_error("empty ASC");
    assert_eq!(error.category(), DecoderErrorCategory::NotImplemented);
    let oversized = vec![0u8; MAX_CODEC_CONFIGURATION_SIZE + 1];
    let error = MediaCodecAudioDecoder::try_create(CodecID::AAC, &spec, &oversized).expect_error("oversized ASC");
    assert_eq!(error.category(), DecoderErrorCategory::Invalid);
    let invalid_spec = SampleSpecification::new(0, ChannelMap::stereo());
    let error = MediaCodecAudioDecoder::try_create(CodecID::AAC, &invalid_spec, &AAC_LC_48K_STEREO)
        .expect_error("invalid spec");
    assert_eq!(error.category(), DecoderErrorCategory::Invalid);
    // A valid request reaches the crate's eager AacDecoder::new, which on the host reports NotImplemented; the
    // adapter maps that verbatim, so the registry treats it as blacklistable and falls back to FFmpeg.
    let error =
        MediaCodecAudioDecoder::try_create(CodecID::AAC, &spec, &AAC_LC_48K_STEREO).expect_error("no NDK on the host");
    assert_eq!(error.category(), DecoderErrorCategory::NotImplemented);
    assert!(error.description().contains("MediaCodec"), "{}", error.description());
    assert!(is_decoder_error_blacklistable(error.category()));
}

#[test]
fn configuring_the_adapter_validates_inputs_before_creating_a_core() {
    let mut created = false;
    let spec = stereo(48_000);
    let mut probe = |codec_id: CodecID, sample_specification: SampleSpecification, asc: &[u8]| {
        MediaCodecAudioDecoder::<FakeAudioCore>::try_create_decoder_with(
            codec_id,
            &sample_specification,
            asc,
            |_, _, _| -> tenlux_mediacodec::Result<FakeAudioCore> {
                created = true;
                unreachable!("no core may be created for an invalid request")
            },
        )
        .expect_error("the request is refused")
    };
    // Not AAC.
    let error = probe(CodecID::Opus, spec, &AAC_LC_48K_STEREO);
    assert_eq!(error.category(), DecoderErrorCategory::NotImplemented);
    assert!(
        error.description().contains("no audio decoder for codec"),
        "{}",
        error.description()
    );
    // No AudioSpecificConfig: MediaCodec cannot start without one, and this is a permanent (fallback-worthy) class.
    let error = probe(CodecID::AAC, spec, &[]);
    assert_eq!(error.category(), DecoderErrorCategory::NotImplemented);
    assert!(
        error.description().contains("without an AudioSpecificConfig"),
        "{}",
        error.description()
    );
    // Too large.
    let oversized = vec![0u8; MAX_CODEC_CONFIGURATION_SIZE + 1];
    let error = probe(CodecID::AAC, spec, &oversized);
    assert_eq!(error.category(), DecoderErrorCategory::Invalid);
    assert!(error.description().contains("too large"), "{}", error.description());
    // Invalid sample specification.
    let error = probe(
        CodecID::AAC,
        SampleSpecification::new(0, ChannelMap::stereo()),
        &AAC_LC_48K_STEREO,
    );
    assert_eq!(error.category(), DecoderErrorCategory::Invalid);
    let error = probe(
        CodecID::AAC,
        SampleSpecification::new(48_000, ChannelMap::invalid()),
        &AAC_LC_48K_STEREO,
    );
    assert_eq!(error.category(), DecoderErrorCategory::Invalid);
    assert!(!created, "none of the invalid requests may reach the core constructor");
    assert!(is_decoder_error_blacklistable(DecoderErrorCategory::Invalid));
}

#[test]
fn a_valid_request_passes_sample_rate_channels_and_asc_to_the_core_and_keeps_them() {
    let spec = surround_5_1(48_000);
    let asc = [0x11u8, 0x90, 0x56, 0xe5, 0x00];
    let state = Arc::new(Mutex::new(FakeAudioState::default()));
    let captured = state.clone();
    let decoder = MediaCodecAudioDecoder::<FakeAudioCore>::try_create_decoder_with(
        CodecID::AAC,
        &spec,
        &asc,
        move |sample_rate, channel_count, audio_specific_config| {
            alock(&captured).created_with = Some((sample_rate, channel_count, audio_specific_config.to_vec()));
            Ok(FakeAudioCore { state: captured })
        },
    )
    .expect("valid AAC configuration");
    assert_eq!(alock(&state).created_with, Some((48_000, 6, asc.to_vec())));
    assert_eq!(decoder.name(), MEDIA_CODEC_DECODER_NAME);
    assert!(decoder.name().contains("MediaCodec"));
    assert_eq!(decoder.codec_id, CodecID::AAC);
    assert_eq!(decoder.codec_specific_data, asc.to_vec());
    assert_eq!(
        *decoder.container_sample_specification.channel_map(),
        ChannelMap::surround_5_1()
    );
    assert!(decoder.pending_blocks.is_empty());

    // A core that refuses construction is mapped without losing its category or message.
    let error = MediaCodecAudioDecoder::<FakeAudioCore>::try_create_decoder_with(
        CodecID::AAC,
        &spec,
        &asc,
        |_, _, _| -> tenlux_mediacodec::Result<FakeAudioCore> {
            Err(CoreError::not_implemented("no AAC decoder on this platform"))
        },
    )
    .expect_error("core construction failed");
    assert_eq!(error.category(), DecoderErrorCategory::NotImplemented);
    assert!(
        error.description().contains("no AAC decoder on this platform"),
        "{}",
        error.description()
    );
}

// ---------------------------------------------------------------------------------------------------------------------
// Queue, drain and PCM mapping
// ---------------------------------------------------------------------------------------------------------------------

#[test]
fn queueing_aac_frames_forwards_payload_and_decoded_start_timestamp() {
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    decoder
        .receive_coded_data(&aac_frame(1000, &[0x21, 0x10, 0x04]))
        .unwrap();
    // Leading discard moves the decoded start before the presentation timestamp, as the old adapter did.
    let mut trimmed = aac_frame(2000, &[0x21, 0x10, 0x05]);
    trimmed.set_leading_discard(Duration::from_milliseconds(50));
    decoder.receive_coded_data(&trimmed).unwrap();
    assert_eq!(
        audio_queue_calls(&state),
        vec![(vec![0x21, 0x10, 0x04], 1_000_000), (vec![0x21, 0x10, 0x05], 1_950_000)]
    );
    assert!(decoder.pending_blocks.is_empty());
}

#[test]
fn a_frame_of_another_codec_is_refused_without_reaching_the_core() {
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    let foreign = CodedFrame::new(
        CodecID::Opus,
        Duration::zero(),
        Duration::zero(),
        Duration::zero(),
        FrameFlags::Keyframe,
        vec![0x01].into(),
        None,
    );
    let error = decoder.receive_coded_data(&foreign).expect_error("wrong codec");
    assert_eq!(error.category(), DecoderErrorCategory::Invalid);
    assert!(
        error.description().contains("does not match"),
        "{}",
        error.description()
    );
    assert!(alock(&state).calls.is_empty());
}

#[test]
fn a_queue_failure_from_the_core_is_mapped_unchanged() {
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    alock(&state)
        .queue_results
        .push_back(Err(CoreError::corrupted("AAC payload rejected")));
    let error = decoder
        .receive_coded_data(&aac_frame(0, &[0x01, 0x02]))
        .expect_error("queue failed");
    assert_eq!(error.category(), DecoderErrorCategory::Corrupted);
    assert!(
        error.description().contains("AAC payload rejected"),
        "{}",
        error.description()
    );
    assert!(is_decoder_error_blacklistable(error.category()));
}

#[test]
fn drained_pcm_blocks_become_planar_audio_blocks_with_the_core_spec_and_timestamp() {
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    let pcm = FakePcmBlock::stereo(48_000, 100_000, 480);
    alock(&state).output_batches.push_back(vec![pcm.clone()]);
    let block = write(&mut decoder).expect("a block is ready");

    assert_eq!(*block.sample_specification(), stereo(48_000));
    assert_eq!(block.sample_rate(), 48_000);
    assert_eq!(block.channel_count(), 2);
    assert_eq!(block.frame_count(), 480);
    assert_eq!(block.media_time_start(), Duration::from_microseconds(100_000));
    assert_eq!(block.media_time_duration(), Duration::from_milliseconds(10));
    // The core's planar f32 channels were copied sample-for-sample, each into its own channel plane.
    assert_eq!(block.channel_data(0), pcm.channels[0].as_slice());
    assert_eq!(block.channel_data(1), pcm.channels[1].as_slice());
    assert_eq!(block.sample(0, 0), 0.5);
    assert_eq!(block.sample(1, 0), -0.25);
    assert!(decoder.pending_blocks.is_empty());
}

#[test]
fn blocks_drained_together_are_handed_out_one_per_write_next_block() {
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    let a = FakePcmBlock::stereo(48_000, 0, 1024);
    let b = FakePcmBlock::mono(44_100, 21_333, 100);
    let c = FakePcmBlock::stereo(48_000, 42_667, 1024);
    alock(&state)
        .output_batches
        .push_back(vec![a.clone(), b.clone(), c.clone()]);

    let first = write(&mut decoder).unwrap();
    assert_eq!(first.frame_count(), 1024);
    assert_eq!(first.media_time_start(), Duration::zero());
    assert_eq!(first.channel_data(0), a.channels[0].as_slice());
    assert_eq!(decoder.pending_blocks.len(), 2);
    let drains_after_first = alock(&state)
        .calls
        .iter()
        .filter(|call| **call == AudioCall::Drain)
        .count();
    assert_eq!(drains_after_first, 1);

    // The two remaining blocks are already in the adapter: they are handed out without draining the core again.
    let second = write(&mut decoder).unwrap();
    assert_eq!(
        *second.sample_specification(),
        SampleSpecification::new(44_100, ChannelMap::mono())
    );
    assert_eq!(second.frame_count(), 100);
    assert_eq!(second.media_time_start(), Duration::from_microseconds(21_333));
    assert_eq!(second.channel_data(0), b.channels[0].as_slice());
    let third = write(&mut decoder).unwrap();
    assert_eq!(third.frame_count(), 1024);
    assert_eq!(third.channel_data(1), c.channels[1].as_slice());
    assert!(decoder.pending_blocks.is_empty());
    assert_eq!(
        alock(&state)
            .calls
            .iter()
            .filter(|call| **call == AudioCall::Drain)
            .count(),
        1
    );

    // With nothing left and the core not drained, the adapter asks for more input (and drains once more).
    let error = write(&mut decoder).expect_error("nothing left");
    assert_eq!(error.category(), DecoderErrorCategory::NeedsMoreInput);
    assert!(!is_decoder_error_blacklistable(error.category()));
    assert_eq!(
        alock(&state)
            .calls
            .iter()
            .filter(|call| **call == AudioCall::Drain)
            .count(),
        2
    );
}

#[test]
fn write_next_block_reports_end_of_stream_once_the_core_is_drained() {
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    decoder.receive_coded_data(&aac_frame(0, &[0x01])).unwrap();
    decoder.signal_end_of_stream();
    assert_eq!(alock(&state).calls.last(), Some(&AudioCall::SignalEndOfStream));

    // The codec still hands out its last buffered block before reporting the end of the stream.
    let last = FakePcmBlock::stereo(48_000, 0, 1024);
    alock(&state).output_batches.push_back(vec![last.clone()]);
    alock(&state).drained = true;
    let block = write(&mut decoder).expect("the last block is delivered");
    assert_eq!(block.channel_data(0), last.channels[0].as_slice());

    let error = write(&mut decoder).expect_error("drained");
    assert_eq!(error.category(), DecoderErrorCategory::EndOfStream);
    assert!(!is_decoder_error_blacklistable(error.category()));
}

#[test]
fn container_and_decoder_channel_layouts_are_reconciled_by_channel_count() {
    let expect_map = |container: SampleSpecification, pcm: FakePcmBlock, expected: ChannelMap| {
        let (mut decoder, state) = audio_adapter_for(&container, &AAC_LC_48K_STEREO);
        alock(&state).output_batches.push_back(vec![pcm]);
        let block = write(&mut decoder).expect("block written");
        assert_eq!(*block.sample_specification().channel_map(), expected);
        assert_eq!(block.channel_count(), expected.channel_count());
    };

    // The container's map is used whenever its channel count agrees with the decoder's output.
    expect_map(
        stereo(48_000),
        FakePcmBlock::stereo(48_000, 0, 16),
        ChannelMap::stereo(),
    );
    let six = FakePcmBlock::with_channels(48_000, 0, vec![vec![0.1; 16]; 6]);
    expect_map(surround_5_1(48_000), six, ChannelMap::surround_5_1());
    let eight = FakePcmBlock::with_channels(48_000, 0, vec![vec![0.1; 16]; 8]);
    expect_map(surround_7_1(48_000), eight, ChannelMap::surround_7_1());
    // When the decoder's channel count differs (parametric stereo and the like), a standard layout for that count
    // is chosen instead of the container's.
    expect_map(stereo(48_000), FakePcmBlock::mono(48_000, 0, 16), ChannelMap::mono());
    expect_map(
        surround_5_1(48_000),
        FakePcmBlock::stereo(48_000, 0, 16),
        ChannelMap::stereo(),
    );
    expect_map(
        stereo(48_000),
        FakePcmBlock::with_channels(48_000, 0, vec![vec![0.1; 16]; 6]),
        ChannelMap::surround_5_1(),
    );
    expect_map(
        stereo(48_000),
        FakePcmBlock::with_channels(48_000, 0, vec![vec![0.1; 16]; 8]),
        ChannelMap::surround_7_1(),
    );
}

#[test]
fn unsupported_channel_counts_and_oversized_or_malformed_blocks_are_refused_and_kept() {
    let check = |pcm: FakePcmBlock, expected: DecoderErrorCategory, needle: &str| {
        let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
        alock(&state).output_batches.push_back(vec![pcm]);
        let error = write(&mut decoder).expect_error("block refused");
        assert_eq!(error.category(), expected, "{}", error.description());
        assert!(error.description().contains(needle), "{}", error.description());
        // The refused block stays at the head of the queue: it is not silently dropped.
        assert_eq!(decoder.pending_blocks.len(), 1);
    };
    check(
        FakePcmBlock::with_channels(48_000, 0, vec![]),
        DecoderErrorCategory::NotImplemented,
        "unsupported channel count",
    );
    check(
        FakePcmBlock::with_channels(48_000, 0, vec![vec![0.1; 8]; 3]),
        DecoderErrorCategory::NotImplemented,
        "unsupported channel layout",
    );
    // More channels than the engine's channel map can hold is refused as a channel count; a count the map has
    // room for but no standard layout is refused as a channel layout.
    check(
        FakePcmBlock::with_channels(48_000, 0, vec![vec![0.1; 8]; ChannelMap::capacity() + 1]),
        DecoderErrorCategory::NotImplemented,
        "unsupported channel count",
    );
    check(
        FakePcmBlock::with_channels(48_000, 0, vec![vec![0.1; 8]; 9]),
        DecoderErrorCategory::NotImplemented,
        "unsupported channel layout",
    );
    check(
        FakePcmBlock::mono(0, 0, 8),
        DecoderErrorCategory::NotImplemented,
        "invalid channel layout",
    );
    check(
        FakePcmBlock::mono(48_000, 0, AudioBlock::max_frame_count(1) + 1),
        DecoderErrorCategory::Invalid,
        "larger than the destination",
    );
    check(
        FakePcmBlock::with_channels(48_000, 0, vec![vec![0.1; 8], vec![0.2; 7]]),
        DecoderErrorCategory::Invalid,
        "does not match its sample count",
    );
}

#[test]
fn a_drain_failure_from_the_core_is_mapped_and_leaves_queued_blocks_untouched() {
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    alock(&state).drain_errors.push_back(CoreError::with_description(
        ErrorCategory::Unknown,
        "dequeueOutputBuffer status -10000",
    ));
    let error = write(&mut decoder).expect_error("drain failed");
    assert_eq!(error.category(), DecoderErrorCategory::Unknown);
    assert!(
        error.description().contains("dequeueOutputBuffer status -10000"),
        "{}",
        error.description()
    );
    assert!(
        is_decoder_error_blacklistable(error.category()),
        "the producer must blacklist MediaCodec and use FFmpeg"
    );

    // The next attempt reaches the core again and delivers the block the failure prevented.
    let pcm = FakePcmBlock::stereo(48_000, 0, 256);
    alock(&state).output_batches.push_back(vec![pcm.clone()]);
    let block = write(&mut decoder).expect("recovered");
    assert_eq!(block.channel_data(0), pcm.channels[0].as_slice());
    assert!(decoder.pending_blocks.is_empty());
}

#[test]
fn output_errors_from_the_core_are_blacklistable_while_stream_control_flow_is_not() {
    // The categories that make the producer blacklist the MediaCodec audio decoder and resubmit to the next one
    // (FFmpeg) — the 0.4.1 output-error fallback path — versus the categories that are part of normal draining.
    for (category, expected_engine_category, must_fall_back) in [
        (ErrorCategory::Unknown, DecoderErrorCategory::Unknown, true),
        (ErrorCategory::Memory, DecoderErrorCategory::Memory, true),
        (ErrorCategory::Corrupted, DecoderErrorCategory::Corrupted, true),
        (ErrorCategory::Invalid, DecoderErrorCategory::Invalid, true),
        (
            ErrorCategory::NotImplemented,
            DecoderErrorCategory::NotImplemented,
            true,
        ),
        (
            ErrorCategory::NeedsMoreInput,
            DecoderErrorCategory::NeedsMoreInput,
            false,
        ),
        (ErrorCategory::TryAgain, DecoderErrorCategory::TryAgain, false),
        (ErrorCategory::EndOfStream, DecoderErrorCategory::EndOfStream, false),
        (
            ErrorCategory::NeedsResubmission,
            DecoderErrorCategory::NeedsResubmission,
            false,
        ),
    ] {
        let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
        alock(&state)
            .drain_errors
            .push_back(CoreError::with_description(category, "simulated output failure"));
        let error = write(&mut decoder).expect_error("the core failed");
        assert_eq!(error.category(), expected_engine_category, "category {category:?}");
        assert_eq!(
            is_decoder_error_blacklistable(error.category()),
            must_fall_back,
            "category {category:?} fallback decision"
        );
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Reconfiguration, flush, EOS and the fault hooks
// ---------------------------------------------------------------------------------------------------------------------

#[test]
fn a_changed_audio_specific_config_reconfigures_the_core_and_clears_queued_blocks() {
    let new_asc = [0x11u8, 0x88]; // LC, 44.1 kHz, stereo
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    decoder.receive_coded_data(&aac_frame(0, &[0x01])).unwrap();
    let a = FakePcmBlock::stereo(48_000, 0, 1024);
    let b = FakePcmBlock::stereo(48_000, 21_333, 1024);
    alock(&state).output_batches.push_back(vec![a, b]);
    assert!(write(&mut decoder).is_ok());
    assert_eq!(decoder.pending_blocks.len(), 1);

    // The new frame carries a different AudioSpecificConfig: the core rebuilds, old queued PCM is dropped.
    decoder
        .receive_coded_data(&with_asc(aac_frame(100, &[0x02]), &new_asc))
        .unwrap();
    assert_eq!(
        alock(&state)
            .calls
            .iter()
            .filter(|call| **call == AudioCall::Reconfigure(new_asc.to_vec()))
            .count(),
        1
    );
    assert!(decoder.pending_blocks.is_empty());
    assert_eq!(decoder.codec_specific_data, new_asc.to_vec());
    assert_eq!(audio_queue_calls(&state).last().map(|(_, pts)| *pts), Some(100_000));
    assert_eq!(
        write(&mut decoder).err().unwrap().category(),
        DecoderErrorCategory::NeedsMoreInput
    );

    // Repeating the same configuration, or sending an empty one, does not rebuild the codec again.
    decoder
        .receive_coded_data(&with_asc(aac_frame(200, &[0x03]), &new_asc))
        .unwrap();
    decoder
        .receive_coded_data(&with_asc(aac_frame(300, &[0x04]), &[]))
        .unwrap();
    assert_eq!(
        alock(&state)
            .calls
            .iter()
            .filter(|call| matches!(call, AudioCall::Reconfigure(_)))
            .count(),
        1
    );
    assert_eq!(audio_queue_calls(&state).len(), 4);

    // A core error during reconfigure is mapped and keeps the old configuration.
    alock(&state)
        .reconfigure_results
        .push_back(Err(CoreError::invalid("bad AudioSpecificConfig")));
    let error = decoder
        .receive_coded_data(&with_asc(aac_frame(400, &[0x05]), &[0xaa, 0xbb]))
        .expect_error("reconfigure failed");
    assert_eq!(error.category(), DecoderErrorCategory::Invalid);
    assert!(
        error.description().contains("bad AudioSpecificConfig"),
        "{}",
        error.description()
    );
    assert_eq!(decoder.codec_specific_data, new_asc.to_vec());
    assert_eq!(
        audio_queue_calls(&state).len(),
        4,
        "the frame was not queued after the failed reconfigure"
    );
}

#[test]
fn flush_calls_the_core_and_drops_queued_blocks_even_when_the_core_reports_an_error() {
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    decoder.receive_coded_data(&aac_frame(0, &[0x01])).unwrap();
    alock(&state).output_batches.push_back(vec![
        FakePcmBlock::stereo(48_000, 0, 1024),
        FakePcmBlock::stereo(48_000, 21_333, 1024),
    ]);
    assert!(write(&mut decoder).is_ok());
    assert_eq!(decoder.pending_blocks.len(), 1);

    // The trait returns no status: a failing core flush is logged and the adapter's queued blocks still belong to
    // the flushed stream and are dropped.
    alock(&state).flush_error = Some(CoreError::with_description(
        ErrorCategory::Unknown,
        "flush status -10000",
    ));
    decoder.flush();
    assert!(alock(&state).calls.contains(&AudioCall::Flush));
    assert!(decoder.pending_blocks.is_empty());
    assert_eq!(
        write(&mut decoder).err().unwrap().category(),
        DecoderErrorCategory::NeedsMoreInput
    );

    // After a seek the decoder works again: a new frame is queued and its PCM is handed out.
    let pcm = FakePcmBlock::stereo(48_000, 500_000, 256);
    alock(&state).output_batches.push_back(vec![pcm.clone()]);
    decoder.receive_coded_data(&aac_frame(500, &[0x02])).unwrap();
    let block = write(&mut decoder).expect("frames after a seek decode again");
    assert_eq!(block.media_time_start(), Duration::from_microseconds(500_000));
    assert_eq!(block.channel_data(0), pcm.channels[0].as_slice());
    // The configuration survived the flush: it is not re-sent as a new configuration on the next frame.
    assert!(
        !alock(&state)
            .calls
            .iter()
            .any(|call| matches!(call, AudioCall::Reconfigure(_)))
    );
}

#[test]
fn the_audio_receive_fault_hook_fires_once_with_unknown_before_the_core_is_called() {
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    let frame = aac_frame(0, &[0x21, 0x10]);
    {
        let _armed = arm(FaultInjectionPoint::AudioReceiveCodedData);
        let error = decoder.receive_coded_data(&frame).expect_error("injected fault");
        assert_eq!(error.category(), DecoderErrorCategory::Unknown);
        assert!(
            error
                .description()
                .contains("Injected MediaCodec audio receive failure"),
            "{}",
            error.description()
        );
        assert!(
            is_decoder_error_blacklistable(error.category()),
            "the producer falls back to FFmpeg on this"
        );
        assert!(
            alock(&state).calls.is_empty(),
            "the fault fires before the core is called"
        );
        // One shot per arming: the next frame reaches the core.
        decoder.receive_coded_data(&frame).unwrap();
    }
    assert_eq!(audio_queue_calls(&state).len(), 1);

    // Arming a video point leaves the audio receive path alone.
    let _video = arm(FaultInjectionPoint::VideoReceiveCodedData);
    decoder.receive_coded_data(&frame).unwrap();
    assert_eq!(audio_queue_calls(&state).len(), 2);
}

#[test]
fn the_audio_write_next_block_fault_hook_fires_once_up_front_and_preserves_queued_blocks() {
    // Regression for the 0.4.1 audio output-error fallback: the fault must surface from write_next_block as a
    // blacklistable Unknown *before* any core work, and a retry on the same decoder must still deliver the PCM
    // that was waiting (what the producer relies on when it blacklists MediaCodec and resubmits to FFmpeg).
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    decoder.receive_coded_data(&aac_frame(0, &[0x01])).unwrap();
    let waiting = FakePcmBlock::stereo(48_000, 0, 1024);
    let next = FakePcmBlock::stereo(48_000, 21_333, 1024);
    alock(&state)
        .output_batches
        .push_back(vec![waiting.clone(), next.clone()]);

    let mut block = AudioBlock::default();
    {
        let _armed = arm(FaultInjectionPoint::AudioWriteNextBlock);
        let error = decoder
            .write_next_block(&mut block)
            .expect_error("injected output fault");
        assert_eq!(error.category(), DecoderErrorCategory::Unknown);
        assert!(
            error.description().contains("Injected MediaCodec audio output failure"),
            "{}",
            error.description()
        );
        assert!(is_decoder_error_blacklistable(error.category()));
        // The hook is in front of the core: no drain happened, the core's batch was not consumed, and the
        // destination block was not touched.
        assert!(
            !alock(&state).calls.contains(&AudioCall::Drain),
            "the fault fires before the core is drained"
        );
        assert!(decoder.pending_blocks.is_empty());
        assert_eq!(block.frame_count(), 0);
        // One shot per arming: the very next call drains the core and gets the waiting block.
        let delivered = write(&mut decoder).expect("the retry delivers the waiting block");
        assert_eq!(delivered.channel_data(0), waiting.channels[0].as_slice());
        assert_eq!(delivered.media_time_start(), Duration::zero());
    }
    // The queued second block is still handed out afterwards; nothing was lost or duplicated.
    let second = write(&mut decoder).expect("second block");
    assert_eq!(second.channel_data(1), next.channels[1].as_slice());
    assert_eq!(second.media_time_start(), Duration::from_microseconds(21_333));
    assert!(decoder.pending_blocks.is_empty());

    // Out of range: a video hook point does not fail the audio write path.
    let _video = arm(FaultInjectionPoint::VideoTakeNextOutput);
    let following = FakePcmBlock::stereo(48_000, 42_667, 32);
    alock(&state).output_batches.push_back(vec![following.clone()]);
    let delivered = write(&mut decoder).expect("a video fault point must not affect audio");
    assert_eq!(delivered.channel_data(0), following.channels[0].as_slice());
}

#[test]
fn a_fault_after_blocks_were_already_drained_falls_back_without_losing_the_queued_pcm() {
    // The mid-stream case from the 0.4.1 fallback tests: one block was handed out, the next is already queued in
    // the adapter, then the output hook fires. The queued block must stay for a retry rather than being cleared.
    let (mut decoder, state) = audio_adapter_for(&stereo(48_000), &AAC_LC_48K_STEREO);
    let first = FakePcmBlock::stereo(48_000, 0, 1024);
    let second = FakePcmBlock::stereo(48_000, 21_333, 1024);
    alock(&state)
        .output_batches
        .push_back(vec![first.clone(), second.clone()]);
    let delivered = write(&mut decoder).expect("first block");
    assert_eq!(delivered.channel_data(0), first.channels[0].as_slice());
    assert_eq!(decoder.pending_blocks.len(), 1);

    {
        let _armed = arm(FaultInjectionPoint::AudioWriteNextBlock);
        let mut block = AudioBlock::default();
        let error = decoder
            .write_next_block(&mut block)
            .expect_error("injected output fault");
        assert_eq!(error.category(), DecoderErrorCategory::Unknown);
        assert!(is_decoder_error_blacklistable(error.category()));
        assert_eq!(block.frame_count(), 0);
        assert_eq!(
            decoder.pending_blocks.len(),
            1,
            "the queued block must survive the failed write"
        );
    }
    let retry = write(&mut decoder).expect("retry delivers the queued block");
    assert_eq!(retry.channel_data(0), second.channels[0].as_slice());
    assert_eq!(retry.media_time_start(), Duration::from_microseconds(21_333));
    assert!(decoder.pending_blocks.is_empty());
}
