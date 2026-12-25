/*
 * Copyright (c) 2026-present, TenLux.
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! Host adapter tests for `MediaCodecVideoDecoder`.
//!
//! Every path the adapter owns is driven against a scripted `VideoCore`, so configure, queue, drain, frame-pool
//! copy, flush, EOS, container/in-band reconfiguration and error mapping are covered by `cargo test` on a desktop
//! without an NDK or a device. The real crate is exercised where the host permits it: validation and error paths
//! of `try_create`, and the crate's own pure-helper coverage lives in `core_compat_tests.rs`.

use super::*;
use crate::mediacodec::fault_injection::host_tests::arm;
use crate::mediacodec::{MIME_AAC, MIME_AVC, MIME_HEVC, MIME_VP9, audio_mime_for_codec, into_decoder_error};
use libmedia_rust::codecs::vp9;
use libmedia_rust::decoder_error::is_decoder_error_blacklistable;
use libmedia_rust::frame_flags::FrameFlags;
use std::sync::Mutex;
use std::sync::atomic::{AtomicUsize, Ordering};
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

#[rustfmt::skip]
const H264_BASELINE_AVCC: [u8; 42] = [
    0x01, 0x42, 0xc0, 0x28, 0xff, 0xe1, 0x00, 0x1a, 0x67, 0x42, 0xc0, 0x28, 0xd9, 0x00, 0x78, 0x02, 0x27, 0xe5,
    0xc0, 0x44, 0x00, 0x00, 0x03, 0x00, 0x04, 0x00, 0x00, 0x03, 0x00, 0xc8, 0x3c, 0x60, 0xc9, 0x20, 0x01, 0x00,
    0x05, 0x68, 0xcb, 0x83, 0xcb, 0x20,
];

#[rustfmt::skip]
const H265_MAIN_RECORD: [u8; 111] = [
    0x01, 0x01, 0x60, 0x00, 0x00, 0x00, 0x90, 0x00, 0x00, 0x00, 0x00, 0x00, 0x78, 0xf0, 0x00, 0xfc, 0xfd, 0xf8,
    0xf8, 0x00, 0x00, 0x0f, 0x03, 0xa0, 0x00, 0x01, 0x00, 0x18, 0x40, 0x01, 0x0c, 0x01, 0xff, 0xff, 0x01, 0x60,
    0x00, 0x00, 0x03, 0x00, 0x90, 0x00, 0x00, 0x03, 0x00, 0x00, 0x03, 0x00, 0x78, 0x95, 0x94, 0x09, 0xa1, 0x00,
    0x01, 0x00, 0x2b, 0x42, 0x01, 0x01, 0x01, 0x60, 0x00, 0x00, 0x03, 0x00, 0x90, 0x00, 0x00, 0x03, 0x00, 0x00,
    0x03, 0x00, 0x78, 0xa0, 0x03, 0xc0, 0x80, 0x11, 0x07, 0xcb, 0x96, 0x56, 0x54, 0xa4, 0xc2, 0xf0, 0x16, 0x80,
    0x80, 0x00, 0x00, 0x03, 0x00, 0x80, 0x00, 0x00, 0x0c, 0x84, 0xa2, 0x00, 0x01, 0x00, 0x06, 0x44, 0x01, 0xc0,
    0x73, 0xc1, 0x89,
];

// ---------------------------------------------------------------------------------------------------------------------
// Scripted core
// ---------------------------------------------------------------------------------------------------------------------

#[derive(Clone, Debug, PartialEq, Eq)]
struct FakeFrame {
    data: Vec<u8>,
    width: u32,
    height: u32,
    pts_us: i64,
}

impl FakeFrame {
    // A packed I420 frame in `frame_plane_layout` order (64-byte aligned planes) with a deterministic pattern.
    fn new(width: u32, height: u32, pts_us: i64, seed: u8) -> Self {
        let layout = frame_plane_layout(Size::new(width, height).to_type(), 8, Subsampling::yuv420(), false)
            .expect("test frame size has a layout");
        let mut data = vec![0u8; layout.total_byte_count];
        for (index, byte) in data.iter_mut().enumerate() {
            *byte = (index as u8).wrapping_mul(7).wrapping_add(seed);
        }
        Self {
            data,
            width,
            height,
            pts_us,
        }
    }
}

impl VideoCoreFrame for FakeFrame {
    fn data(&self) -> &[u8] {
        &self.data
    }
    fn width(&self) -> u32 {
        self.width
    }
    fn height(&self) -> u32 {
        self.height
    }
    fn pts_us(&self) -> i64 {
        self.pts_us
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
enum CoreCall {
    Reconfigure(Vec<u8>),
    Queue { data: Vec<u8>, pts_us: i64, keyframe: bool },
    Drain,
    SignalEndOfStream,
    Flush,
}

#[derive(Default)]
struct FakeState {
    // What the adapter asked the core constructor for: the mapped core codec and the tracker configuration.
    created_with: Option<(VideoCodec, Vec<u8>)>,
    calls: Vec<CoreCall>,
    // Each `drain()` consumes one batch (or returns nothing when the queue is empty).
    output_batches: VecDeque<Vec<FakeFrame>>,
    reconfigure_results: VecDeque<tenlux_mediacodec::Result<bool>>,
    queue_results: VecDeque<tenlux_mediacodec::Result<QueueOutcome>>,
    drain_errors: VecDeque<CoreError>,
    flush_error: Option<CoreError>,
    drained: bool,
}

type SharedState = Arc<Mutex<FakeState>>;

#[derive(Clone)]
struct FakeVideoCore {
    state: SharedState,
}

fn lock(state: &SharedState) -> std::sync::MutexGuard<'_, FakeState> {
    state.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

impl VideoCore for FakeVideoCore {
    type Frame = FakeFrame;

    fn reconfigure(&mut self, initialization_data: &[u8]) -> tenlux_mediacodec::Result<bool> {
        let mut state = lock(&self.state);
        state.calls.push(CoreCall::Reconfigure(initialization_data.to_vec()));
        state.reconfigure_results.pop_front().unwrap_or(Ok(true))
    }

    fn queue_frame_with_outcome(
        &mut self,
        data: &[u8],
        pts_us: i64,
        keyframe: bool,
    ) -> tenlux_mediacodec::Result<QueueOutcome> {
        let mut state = lock(&self.state);
        state.calls.push(CoreCall::Queue {
            data: data.to_vec(),
            pts_us,
            keyframe,
        });
        state.queue_results.pop_front().unwrap_or(Ok(QueueOutcome::Queued))
    }

    fn drain(&mut self) -> tenlux_mediacodec::Result<Vec<Self::Frame>> {
        let mut state = lock(&self.state);
        state.calls.push(CoreCall::Drain);
        if let Some(error) = state.drain_errors.pop_front() {
            return Err(error);
        }
        Ok(state.output_batches.pop_front().unwrap_or_default())
    }

    fn signal_end_of_stream(&mut self) {
        lock(&self.state).calls.push(CoreCall::SignalEndOfStream);
    }

    fn flush(&mut self) -> tenlux_mediacodec::Result<()> {
        let mut state = lock(&self.state);
        state.calls.push(CoreCall::Flush);
        match state.flush_error.take() {
            Some(error) => Err(error),
            None => Ok(()),
        }
    }

    fn is_drained(&self) -> bool {
        lock(&self.state).drained
    }
}

// Builds an adapter through the production configure path with a scripted core in place of the crate's decoder.
fn adapter_for(codec_id: CodecID, init: &[u8]) -> (MediaCodecVideoDecoder<FakeVideoCore>, SharedState) {
    let state: SharedState = Arc::new(Mutex::new(FakeState::default()));
    let captured = state.clone();
    let adapter = MediaCodecVideoDecoder::<FakeVideoCore>::try_create_decoder_with(
        codec_id,
        init,
        move |codec, tracker_configuration| {
            lock(&captured).created_with = Some((codec, tracker_configuration.to_vec()));
            Ok(FakeVideoCore { state: captured })
        },
    )
    .expect("the scripted core is configured for a supported codec");
    (adapter, state)
}

fn coded(codec_id: CodecID, pts_ms: i64, duration_ms: i64, keyframe: bool, data: &[u8]) -> CodedFrame {
    CodedFrame::new(
        codec_id,
        Duration::from_milliseconds(pts_ms),
        Duration::from_milliseconds(pts_ms),
        Duration::from_milliseconds(duration_ms),
        if keyframe {
            FrameFlags::Keyframe
        } else {
            FrameFlags::None
        },
        data.into(),
        None,
    )
}

fn with_configuration(mut frame: CodedFrame, configuration: &[u8]) -> CodedFrame {
    frame.set_new_codec_configuration(configuration.into());
    frame
}

fn queue_calls(state: &SharedState) -> Vec<(Vec<u8>, i64, bool)> {
    lock(state)
        .calls
        .iter()
        .filter_map(|call| match call {
            CoreCall::Queue { data, pts_us, keyframe } => Some((data.clone(), *pts_us, *keyframe)),
            _ => None,
        })
        .collect()
}

fn frame_bytes(frame: &VideoFrame) -> Vec<u8> {
    let buffer = frame.pixel_buffer().expect("frames made in Rust hold a pixel buffer");
    let mapping = buffer.map_read_only().expect("the pool slot is mapped");
    let mut bytes = vec![0u8; mapping.len()];
    mapping.copy_to(0, &mut bytes).expect("the mapping is readable");
    bytes
}

fn take(decoder: &mut MediaCodecVideoDecoder<FakeVideoCore>) -> DecoderErrorOr<Arc<VideoFrame>> {
    decoder.take_next_output(&ColorMetadata::default(), None)
}

// ---------------------------------------------------------------------------------------------------------------------
// Mapping and capability gating
// ---------------------------------------------------------------------------------------------------------------------

#[test]
fn every_core_error_category_maps_to_the_same_engine_category_and_keeps_its_description() {
    use tenlux_mediacodec::ErrorCategory as CoreCategory;
    let table = [
        (CoreCategory::Unknown, DecoderErrorCategory::Unknown, true),
        (
            CoreCategory::NeedsMoreInput,
            DecoderErrorCategory::NeedsMoreInput,
            false,
        ),
        (CoreCategory::TryAgain, DecoderErrorCategory::TryAgain, false),
        (CoreCategory::EndOfStream, DecoderErrorCategory::EndOfStream, false),
        (CoreCategory::Memory, DecoderErrorCategory::Memory, true),
        (CoreCategory::Corrupted, DecoderErrorCategory::Corrupted, true),
        (CoreCategory::Invalid, DecoderErrorCategory::Invalid, true),
        (CoreCategory::NotImplemented, DecoderErrorCategory::NotImplemented, true),
        (
            CoreCategory::NeedsResubmission,
            DecoderErrorCategory::NeedsResubmission,
            false,
        ),
    ];
    for (core_category, expected_engine_category, blacklistable) in table {
        let mapped = into_decoder_error(CoreError::with_description(core_category, "original core detail"));
        assert_eq!(mapped.category(), expected_engine_category, "{core_category:?}");
        let description = mapped.description();
        assert!(description.contains("original core detail"), "{description}");
        assert!(description.contains(core_category.as_str()), "{description}");
        // The registry blacklists on exactly these categories: decode failures reach FFmpeg, control flow does not.
        assert_eq!(
            is_decoder_error_blacklistable(mapped.category()),
            blacklistable,
            "{core_category:?}"
        );
    }
}

#[test]
fn the_mime_map_keeps_phase_a_at_h264_h265_vp9_and_aac() {
    assert_eq!(MIME_AVC, "video/avc");
    assert_eq!(MIME_HEVC, "video/hevc");
    assert_eq!(MIME_VP9, "video/x-vnd.on2.vp9");
    assert_eq!(MIME_AAC, "audio/mp4a-latm");
    assert_eq!(video_mime_for_codec(CodecID::H264), Some(MIME_AVC));
    assert_eq!(video_mime_for_codec(CodecID::H265), Some(MIME_HEVC));
    assert_eq!(video_mime_for_codec(CodecID::VP9), Some(MIME_VP9));
    for codec_id in [
        CodecID::VP8,
        CodecID::AV1,
        CodecID::Theora,
        CodecID::AAC,
        CodecID::MP3,
        CodecID::Opus,
        CodecID::Vorbis,
        CodecID::FLAC,
        CodecID::RawYUV,
        CodecID::Unknown,
    ] {
        assert_eq!(video_mime_for_codec(codec_id), None, "{codec_id:?}");
    }
    assert_eq!(audio_mime_for_codec(CodecID::AAC), Some(MIME_AAC));
    for codec_id in [
        CodecID::Opus,
        CodecID::Vorbis,
        CodecID::FLAC,
        CodecID::MP3,
        CodecID::H264,
        CodecID::H265,
        CodecID::VP9,
        CodecID::RawYUV,
        CodecID::Unknown,
    ] {
        assert_eq!(audio_mime_for_codec(codec_id), None, "{codec_id:?}");
    }
}

#[test]
fn only_the_three_phase_a_video_codecs_have_a_core_codec() {
    assert_eq!(core_codec(CodecID::H264), Some(VideoCodec::H264));
    assert_eq!(core_codec(CodecID::H265), Some(VideoCodec::H265));
    assert_eq!(core_codec(CodecID::VP9), Some(VideoCodec::Vp9));
    for codec_id in [
        CodecID::VP8,
        CodecID::AV1,
        CodecID::Theora,
        CodecID::AAC,
        CodecID::Opus,
        CodecID::Unknown,
    ] {
        assert_eq!(core_codec(codec_id), None, "{codec_id:?}");
    }
}

fn h264_profile(profile_idc: u8, constraint_set_flags: u8) -> ParsedCodec {
    ParsedCodec::from_h264(h264::Parameters {
        profile_idc,
        constraint_set_flags,
        level_idc: 51,
    })
}

fn h265_profile(profile_idc: u8, profile_compatibility_flags: u32) -> ParsedCodec {
    ParsedCodec::from_h265(h265::Parameters {
        constraint_indicator_flags: [0; 6],
        profile_compatibility_flags,
        profile_space: 0,
        profile_idc,
        level_idc: 120,
        tier_flag: false,
    })
}

fn vp9_format(bit_depth: u8, subsampling: Subsampling) -> ParsedCodec {
    let mut parameters = vp9::Parameters {
        profile: 0,
        level: None,
        bit_depth,
        color_parameters: vp9::ColorParameters::default(),
    };
    parameters.color_parameters.subsampling = subsampling;
    ParsedCodec::from_vp9(parameters)
}

#[test]
fn the_three_supported_video_codecs_are_offered_only_when_their_decoder_is_available() {
    let codecs = [
        (ParsedCodec::new(CodecID::H264), "video/avc"),
        (ParsedCodec::new(CodecID::H265), "video/hevc"),
        (ParsedCodec::new(CodecID::VP9), "video/x-vnd.on2.vp9"),
    ];
    for (codec, expected_mime) in &codecs {
        let probed = std::cell::RefCell::new(Vec::<String>::new());
        let available = MediaCodecVideoDecoder::capabilities_with_probe(codec, |mime| {
            probed.borrow_mut().push(mime.to_owned());
            true
        });
        assert_eq!(
            available,
            Some(DecoderCapabilities {
                smooth: true,
                power_efficient: true
            }),
            "{expected_mime}"
        );
        assert_eq!(*probed.borrow(), vec![(*expected_mime).to_owned()]);

        let unavailable = MediaCodecVideoDecoder::capabilities_with_probe(codec, |_| false);
        assert_eq!(unavailable, None, "{expected_mime}");
    }
}

#[test]
fn video_codecs_that_stay_on_ffmpeg_are_refused_without_even_probing() {
    for codec in [
        ParsedCodec::new(CodecID::VP8),
        ParsedCodec::new(CodecID::AV1),
        ParsedCodec::new(CodecID::Theora),
        ParsedCodec::new(CodecID::RawYUV),
        ParsedCodec::new(CodecID::AAC),
    ] {
        let video = MediaCodecVideoDecoder::capabilities_with_probe(&codec, |_| panic!("must not probe for {codec:?}"));
        assert_eq!(video, None, "{codec:?}");
    }
}

#[test]
fn video_capabilities_refuse_profiles_the_core_does_not_claim() {
    let offered = |codec: &ParsedCodec| MediaCodecVideoDecoder::capabilities_with_probe(codec, |_| true).is_some();

    // H.264: 8-bit 4:2:0 Baseline, Main, Extended and High (also when the constraint flags say Baseline/Main).
    assert!(offered(&h264_profile(66, 0)), "Baseline");
    assert!(offered(&h264_profile(77, 0)), "Main");
    assert!(offered(&h264_profile(88, 0)), "Extended");
    assert!(offered(&h264_profile(100, 0)), "High");
    assert!(
        offered(&h264_profile(100, 0x80)),
        "High with constraint_set0 (Baseline conformance)"
    );
    assert!(!offered(&h264_profile(110, 0)), "High 10");
    assert!(!offered(&h264_profile(122, 0)), "High 4:2:2");
    assert!(!offered(&h264_profile(244, 0)), "High 4:4:4");

    // H.265: Main only.
    assert!(offered(&h265_profile(1, 0)), "Main");
    assert!(offered(&h265_profile(3, 0)), "Main Still Picture");
    assert!(!offered(&h265_profile(2, 0)), "Main 10");
    assert!(!offered(&h265_profile(4, 0)), "range extensions");

    // VP9: profile 0 at 8-bit 4:2:0 only.
    assert!(offered(&vp9_format(8, Subsampling::yuv420())), "VP9 8-bit 4:2:0");
    assert!(!offered(&vp9_format(10, Subsampling::yuv420())), "VP9 10-bit");
    assert!(!offered(&vp9_format(8, Subsampling::yuv422())), "VP9 4:2:2");
    assert!(!offered(&vp9_format(8, Subsampling::yuv444())), "VP9 4:4:4");

    // A codec without container parameters is still offered (the bitstream may specify them later).
    assert!(offered(&ParsedCodec::new(CodecID::H264)));
    assert!(offered(&ParsedCodec::new(CodecID::H265)));
    assert!(offered(&ParsedCodec::new(CodecID::VP9)));
}

// ---------------------------------------------------------------------------------------------------------------------
// Configure and queue
// ---------------------------------------------------------------------------------------------------------------------

#[test]
fn codecs_outside_the_map_fail_to_configure_before_a_core_is_created() {
    for codec_id in [
        CodecID::VP8,
        CodecID::AV1,
        CodecID::Theora,
        CodecID::AAC,
        CodecID::Opus,
        CodecID::Unknown,
    ] {
        let error = MediaCodecVideoDecoder::<FakeVideoCore>::try_create_decoder_with(codec_id, &[], |_, _| {
            panic!("no core may be created for {codec_id:?}")
        })
        .expect_error("an unsupported codec is refused");
        assert_eq!(error.category(), DecoderErrorCategory::NotImplemented, "{codec_id:?}");
        assert!(
            error.description().contains("does not support codec"),
            "{}",
            error.description()
        );
    }
}

#[test]
fn the_real_core_is_only_created_for_supported_codecs_and_its_error_is_mapped() {
    // Codecs outside the Phase A map are refused by the adapter itself, before the crate is called.
    for codec_id in [CodecID::VP8, CodecID::AV1, CodecID::Opus, CodecID::FLAC, CodecID::MP3] {
        let error = MediaCodecVideoDecoder::try_create(codec_id, &[]).expect_error("unsupported codec");
        assert_eq!(error.category(), DecoderErrorCategory::NotImplemented, "{codec_id:?}");
    }
    // A malformed H.264 configuration is rejected by the crate's parser and mapped to Corrupted.
    let error = MediaCodecVideoDecoder::try_create(CodecID::H264, &[0x11, 0x22, 0x33]).expect_error("bad record");
    assert_eq!(error.category(), DecoderErrorCategory::Corrupted);
    // A valid H.264/H.265 record passes the parser and reaches the NDK boundary, which on the host reports the
    // crate's NotImplemented; the adapter maps it verbatim so the registry treats it as blacklistable.
    for (codec_id, record) in [
        (CodecID::H264, &H264_BASELINE_AVCC[..]),
        (CodecID::H265, &H265_MAIN_RECORD[..]),
    ] {
        let error = MediaCodecVideoDecoder::try_create(codec_id, record).expect_error("no NDK on the host");
        assert_eq!(error.category(), DecoderErrorCategory::NotImplemented, "{codec_id:?}");
        assert!(error.description().contains("MediaCodec"), "{}", error.description());
    }
    // VP9/VP8-style lazy codecs construct without NDK work; the failure surfaces at configure-from-keyframe time.
    let mut decoder = MediaCodecVideoDecoder::try_create(CodecID::VP9, &[]).expect("VP9 is configured lazily");
    assert_eq!(decoder.name(), MEDIA_CODEC_DECODER_NAME);
    assert!(!decoder.has_any_decode_in_progress());
    // The 16-byte VP9 keyframe header from the compatibility tests: 854x480 profile 0.
    let keyframe = coded(
        CodecID::VP9,
        0,
        33,
        true,
        &[
            0x82, 0x49, 0x83, 0x42, 0x00, 0x35, 0x50, 0x1d, 0xf6, 0x12, 0x38, 0x24, 0x1c, 0x18, 0xb8, 0x10,
        ],
    );
    let error = decoder
        .receive_coded_data(&keyframe, DecodeIntent::Output)
        .expect_error("the host has no NDK");
    assert_eq!(error.category(), DecoderErrorCategory::NotImplemented);
    assert!(is_decoder_error_blacklistable(error.category()));
    let error = decoder
        .take_next_output(&ColorMetadata::default(), None)
        .expect_error("nothing was decoded");
    assert_eq!(error.category(), DecoderErrorCategory::NeedsMoreInput);
}

#[test]
fn each_video_codec_is_mapped_to_its_core_codec_with_the_expected_tracker_configuration() {
    let (h264, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    assert_eq!(
        lock(&state).created_with,
        Some((VideoCodec::H264, H264_BASELINE_AVCC.to_vec()))
    );
    assert_eq!(h264.name(), MEDIA_CODEC_DECODER_NAME);
    assert_eq!(h264.codec_id, CodecID::H264);
    assert!(!h264.has_any_decode_in_progress());

    let (h265, state) = adapter_for(CodecID::H265, &H265_MAIN_RECORD);
    assert_eq!(
        lock(&state).created_with,
        Some((VideoCodec::H265, H265_MAIN_RECORD.to_vec()))
    );
    assert_eq!(h265.name(), MEDIA_CODEC_DECODER_NAME);
    assert_eq!(h265.codec_id, CodecID::H265);

    // VP9 is configured lazily from the first keyframe, so the core and the tracker start without a configuration.
    let (vp9, state) = adapter_for(CodecID::VP9, &[0xde, 0xad, 0xbe, 0xef]);
    assert_eq!(lock(&state).created_with, Some((VideoCodec::Vp9, Vec::new())));
    assert_eq!(vp9.name(), MEDIA_CODEC_DECODER_NAME);
    assert_eq!(vp9.codec_id, CodecID::VP9);

    // Registering callbacks is accepted; decoding is synchronous, so the completion callback is never needed.
    let mut decoder = h264;
    let freed = Arc::new(AtomicUsize::new(0));
    let counter = freed.clone();
    decoder.set_storage_freed_callback(Some(Box::new(move || {
        counter.fetch_add(1, Ordering::SeqCst);
    })));
    decoder.set_decode_completed_callback(None);
    assert_eq!(freed.load(Ordering::SeqCst), 0);
}

#[test]
fn queueing_frames_forwards_payload_microsecond_pts_and_keyframe_flags_to_the_core() {
    for (codec_id, init, expected_core) in [
        (CodecID::H264, &H264_BASELINE_AVCC[..], VideoCodec::H264),
        (CodecID::H265, &H265_MAIN_RECORD[..], VideoCodec::H265),
        (CodecID::VP9, &[][..], VideoCodec::Vp9),
    ] {
        let (mut decoder, state) = adapter_for(codec_id, init);
        assert_eq!(
            lock(&state).created_with.as_ref().map(|(codec, _)| *codec),
            Some(expected_core)
        );

        let key = coded(codec_id, 1_000_000, 40, true, &[0x10, 0x20, 0x30]);
        let delta = coded(codec_id, 1_040_000, 40, false, &[0x40, 0x50]);
        decoder.receive_coded_data(&key, DecodeIntent::Output).unwrap();
        decoder.receive_coded_data(&delta, DecodeIntent::Output).unwrap();

        assert_eq!(
            queue_calls(&state),
            vec![
                (vec![0x10, 0x20, 0x30], 1_000_000_000, true),
                (vec![0x40, 0x50], 1_040_000_000, false),
            ],
            "{codec_id:?}"
        );
        assert_eq!(decoder.submitted_frames.len(), 2);
        assert!(decoder.pending_frames.is_empty());
        // The core's drain is not called by receive_coded_data; the adapter only queues.
        assert!(!lock(&state).calls.contains(&CoreCall::Drain));
    }
}

#[test]
fn a_frame_of_another_codec_is_refused_without_reaching_the_core() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    let foreign = coded(CodecID::H265, 0, 33, true, &[0x01]);
    let error = decoder
        .receive_coded_data(&foreign, DecodeIntent::Output)
        .expect_error("wrong codec");
    assert_eq!(error.category(), DecoderErrorCategory::Invalid);
    assert!(
        error.description().contains("does not match"),
        "{}",
        error.description()
    );
    assert!(lock(&state).calls.is_empty());
    assert!(decoder.submitted_frames.is_empty());
    assert!(!is_decoder_error_blacklistable(DecoderErrorCategory::NeedsMoreInput));
}

#[test]
fn a_queue_failure_from_the_core_is_mapped_and_no_submission_is_recorded() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    lock(&state)
        .queue_results
        .push_back(Err(CoreError::invalid("input buffer rejected")));
    let frame = coded(CodecID::H264, 0, 33, true, &[0x01, 0x02]);
    let error = decoder
        .receive_coded_data(&frame, DecodeIntent::Output)
        .expect_error("queue failed");
    assert_eq!(error.category(), DecoderErrorCategory::Invalid);
    assert!(
        error.description().contains("input buffer rejected"),
        "{}",
        error.description()
    );
    assert!(
        is_decoder_error_blacklistable(error.category()),
        "queue errors must reach FFmpeg"
    );
    assert!(decoder.submitted_frames.is_empty());
    // The failed frame's data was offered to the core; a later frame succeeds and is recorded once.
    assert_eq!(queue_calls(&state).len(), 1);
    decoder.receive_coded_data(&frame, DecodeIntent::Output).unwrap();
    assert_eq!(decoder.submitted_frames.len(), 1);
}

// ---------------------------------------------------------------------------------------------------------------------
// Drain, frame pool and timing
// ---------------------------------------------------------------------------------------------------------------------

#[test]
fn drained_core_frames_are_copied_into_pool_slots_as_packed_i420_with_the_submitted_timing() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    let payload = [0x11, 0x22, 0x33, 0x44];
    decoder
        .receive_coded_data(&coded(CodecID::H264, 1000, 40, true, &payload), DecodeIntent::Output)
        .unwrap();
    let fake = FakeFrame::new(64, 64, 1_000_000, 5);
    lock(&state).output_batches.push_back(vec![fake.clone()]);

    let frame = take(&mut decoder).expect("the core produced a frame");
    assert_eq!(frame.timestamp(), Duration::from_milliseconds(1000));
    assert_eq!(frame.duration(), Duration::from_milliseconds(40));
    assert_eq!(frame.size(), Size::new(64, 64));
    assert_eq!(frame.bit_depth(), 8);
    assert_eq!(frame.subsampling(), Subsampling::yuv420());
    assert_eq!(frame.alpha_type(), None);
    assert!(frame.attached_alpha().is_none());
    // Frames made in this process carry sender id 0 and the pool's plane layout.
    assert_eq!(frame.storage().sender_id(), 0);
    let layout = frame_plane_layout(Size::new(64, 64), 8, Subsampling::yuv420(), false).unwrap();
    assert_eq!(frame.plane_layout_in_buffer().unwrap(), layout);
    // Exactly the core's packed I420 bytes landed in the slot, at the expected plane offsets.
    let bytes = frame_bytes(&frame);
    assert_eq!(bytes.len(), layout.total_byte_count);
    assert_eq!(bytes, fake.data);
    assert_eq!(&bytes[..layout.y_size], &fake.data[..layout.y_size]);
    assert_eq!(
        &bytes[layout.u_offset..layout.u_offset + layout.u_size],
        &fake.data[layout.u_offset..layout.u_offset + layout.u_size]
    );
    assert_eq!(
        &bytes[layout.v_offset..layout.v_offset + layout.v_size],
        &fake.data[layout.v_offset..layout.v_offset + layout.v_size]
    );
    // 64x64: 4096 luma + 1024 U + 1024 V.
    assert_eq!((layout.y_size, layout.u_size, layout.v_size), (4096, 1024, 1024));
    assert_eq!(bytes[0], 5);
    assert_eq!(
        bytes[layout.u_offset],
        (layout.u_offset as u8).wrapping_mul(7).wrapping_add(5)
    );
    assert_eq!(
        bytes[layout.v_offset],
        (layout.v_offset as u8).wrapping_mul(7).wrapping_add(5)
    );
    assert!(decoder.pending_frames.is_empty());
    assert!(decoder.submitted_frames.is_empty());
}

#[test]
fn drained_frames_without_a_submission_fall_back_to_default_metadata() {
    let (mut decoder, state) = adapter_for(CodecID::H265, &H265_MAIN_RECORD);
    let fake = FakeFrame::new(64, 64, 2_500_000, 9);
    lock(&state).output_batches.push_back(vec![fake]);
    let frame = take(&mut decoder).expect("an unmatched output frame is still delivered");
    assert_eq!(frame.timestamp(), Duration::from_milliseconds(2500));
    assert_eq!(frame.duration(), Duration::zero());
    assert_eq!(frame.size(), Size::new(64, 64));
}

#[test]
fn take_next_output_reports_needs_more_input_until_the_core_is_drained() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    let error = take(&mut decoder).expect_error("nothing decoded yet");
    assert_eq!(error.category(), DecoderErrorCategory::NeedsMoreInput);
    assert!(!is_decoder_error_blacklistable(error.category()));

    lock(&state).drained = true;
    let error = take(&mut decoder).expect_error("drained");
    assert_eq!(error.category(), DecoderErrorCategory::EndOfStream);
    assert!(!is_decoder_error_blacklistable(error.category()));

    decoder.signal_end_of_stream();
    assert_eq!(lock(&state).calls.last(), Some(&CoreCall::SignalEndOfStream));
}

#[test]
fn something_becomes_ready_independently_of_the_input_so_a_drain_can_produce_a_frame() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    // The first take emits nothing (codec is still buffering); a later take finds the frame without new input.
    decoder
        .receive_coded_data(&coded(CodecID::H264, 0, 33, true, &[0x01]), DecodeIntent::Output)
        .unwrap();
    assert_eq!(
        take(&mut decoder).err().unwrap().category(),
        DecoderErrorCategory::NeedsMoreInput
    );
    let fake = FakeFrame::new(64, 64, 0, 1);
    lock(&state).output_batches.push_back(vec![fake.clone()]);
    let frame = take(&mut decoder).expect("the delayed frame is delivered");
    assert_eq!(frame.timestamp(), Duration::zero());
    assert_eq!(frame_bytes(&frame), fake.data);
    // Once the pool slot was handed out, the pending frame is no longer the adapter's.
    assert!(decoder.pending_frames.is_empty());
}

#[test]
fn a_corrupted_output_from_the_core_is_mapped_unchanged_and_the_pending_queue_survives() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    lock(&state)
        .drain_errors
        .push_back(CoreError::corrupted("output buffer offset is negative"));
    let error = take(&mut decoder).expect_error("drain failed");
    assert_eq!(error.category(), DecoderErrorCategory::Corrupted);
    assert!(
        error.description().contains("output buffer offset is negative"),
        "{}",
        error.description()
    );
    assert!(
        is_decoder_error_blacklistable(error.category()),
        "drain errors must reach FFmpeg"
    );

    // The core recovered: the next take succeeds and the dropped error left no stale state behind.
    let fake = FakeFrame::new(64, 64, 7, 2);
    lock(&state).output_batches.push_back(vec![fake.clone()]);
    assert_eq!(frame_bytes(&take(&mut decoder).unwrap()), fake.data);
}

#[test]
fn reference_only_frames_are_decoded_but_never_reach_the_output() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    decoder
        .receive_coded_data(&coded(CodecID::H264, 100, 40, true, &[0x01]), DecodeIntent::Reference)
        .unwrap();
    decoder
        .receive_coded_data(&coded(CodecID::H264, 140, 40, true, &[0x02]), DecodeIntent::Output)
        .unwrap();
    lock(&state).output_batches.push_back(vec![
        FakeFrame::new(64, 64, 100_000, 1),
        FakeFrame::new(64, 64, 140_000, 2),
    ]);
    let frame = take(&mut decoder).expect("only the output frame is delivered");
    assert_eq!(frame.timestamp(), Duration::from_milliseconds(140));
    assert_eq!(frame.duration(), Duration::from_milliseconds(40));
    assert_eq!(frame_bytes(&frame)[0], 2);
    assert!(decoder.pending_frames.is_empty());
    assert!(decoder.submitted_frames.is_empty());
    assert_eq!(
        take(&mut decoder).err().unwrap().category(),
        DecoderErrorCategory::NeedsMoreInput
    );
}

#[test]
fn an_output_pts_that_does_not_match_a_submission_pairs_with_the_oldest_submitted_frame() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    decoder
        .receive_coded_data(&coded(CodecID::H264, 1000, 33, true, &[0x01]), DecodeIntent::Output)
        .unwrap();
    decoder
        .receive_coded_data(&coded(CodecID::H264, 1033, 33, false, &[0x02]), DecodeIntent::Output)
        .unwrap();
    // The codec restamped the first output; it still belongs to the oldest access unit.
    lock(&state)
        .output_batches
        .push_back(vec![FakeFrame::new(64, 64, 999_000, 1)]);
    let first = take(&mut decoder).expect("first frame");
    assert_eq!(first.timestamp(), Duration::from_milliseconds(1000));
    assert_eq!(first.duration(), Duration::from_milliseconds(33));
    assert_eq!(decoder.submitted_frames.len(), 1);
    assert_eq!(decoder.submitted_frames[0].timestamp, Duration::from_milliseconds(1033));
    // The second output matches its own submission exactly.
    lock(&state)
        .output_batches
        .push_back(vec![FakeFrame::new(64, 64, 1_033_000, 2)]);
    let second = take(&mut decoder).expect("second frame");
    assert_eq!(second.timestamp(), Duration::from_milliseconds(1033));
    assert!(decoder.submitted_frames.is_empty());
}

#[test]
fn the_frame_pool_bounds_outstanding_frames_and_resumes_after_a_slot_is_freed() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    let mut batch = Vec::new();
    for index in 0..9u8 {
        decoder
            .receive_coded_data(
                &coded(CodecID::H264, i64::from(index) * 40, 40, index == 0, &[index]),
                DecodeIntent::Output,
            )
            .unwrap();
        batch.push(FakeFrame::new(64, 64, i64::from(index) * 40_000, index));
    }
    lock(&state).output_batches.push_back(batch);

    let mut held = Vec::new();
    for index in 0..8u8 {
        let frame = take(&mut decoder).unwrap_or_else(|error| panic!("frame {index}: {error:?}"));
        assert_eq!(frame.timestamp(), Duration::from_milliseconds(i64::from(index) * 40));
        held.push(frame);
    }
    // All eight pool slots are held by the frames above; the ninth decoded frame waits in the adapter.
    let error = take(&mut decoder).expect_error("no slot is free");
    assert_eq!(error.category(), DecoderErrorCategory::TryAgain);
    assert!(!is_decoder_error_blacklistable(error.category()));
    assert_eq!(decoder.pending_frames.len(), 1);

    // Freeing one slot lets the waiting frame through, unchanged.
    let released = held.remove(0);
    drop(released);
    let last = take(&mut decoder).expect("a freed slot is reused");
    assert_eq!(last.timestamp(), Duration::from_milliseconds(8 * 40));
    assert_eq!(frame_bytes(&last)[0], 8);
    assert!(decoder.pending_frames.is_empty());
    drop(held);
}

#[test]
fn dropping_a_frame_returns_its_pool_slot_and_runs_the_storage_freed_callback() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    let freed = Arc::new(AtomicUsize::new(0));
    let counter = freed.clone();
    decoder.set_storage_freed_callback(Some(Box::new(move || {
        counter.fetch_add(1, Ordering::SeqCst);
    })));
    decoder
        .receive_coded_data(&coded(CodecID::H264, 0, 40, true, &[0x01]), DecodeIntent::Output)
        .unwrap();
    lock(&state)
        .output_batches
        .push_back(vec![FakeFrame::new(64, 64, 0, 3)]);
    let frame = take(&mut decoder).unwrap();
    assert_eq!(freed.load(Ordering::SeqCst), 0, "the frame still holds its slot");
    let clone = frame.clone();
    drop(frame);
    assert_eq!(freed.load(Ordering::SeqCst), 0, "another handle still holds the slot");
    drop(clone);
    assert_eq!(freed.load(Ordering::SeqCst), 1, "the last handle returns the slot");
    assert!(decoder.name().contains("MediaCodec"));
}

// ---------------------------------------------------------------------------------------------------------------------
// Reconfiguration
// ---------------------------------------------------------------------------------------------------------------------

#[test]
fn a_changed_container_configuration_reconfigures_the_core_and_resets_adapter_state() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    let new_record = [0x01, 0x64, 0x00, 0x28, 0xff];
    // Queue two frames, drain them both and hand out only the first so one pending frame remains queued.
    decoder
        .receive_coded_data(&coded(CodecID::H264, 0, 40, true, &[0x01]), DecodeIntent::Output)
        .unwrap();
    decoder
        .receive_coded_data(&coded(CodecID::H264, 40, 40, false, &[0x02]), DecodeIntent::Output)
        .unwrap();
    lock(&state)
        .output_batches
        .push_back(vec![FakeFrame::new(64, 64, 0, 1), FakeFrame::new(64, 64, 40_000, 2)]);
    let first = take(&mut decoder).unwrap();
    assert_eq!(first.timestamp(), Duration::zero());
    // Draining matched both submissions to their outputs: one frame is pending in the adapter, the other is out,
    // and no submission is left over.
    assert_eq!(decoder.pending_frames.len(), 1);
    assert!(decoder.submitted_frames.is_empty());

    // A frame carrying a new configuration record: the fake core reports that the codec was rebuilt.
    let resized = with_configuration(coded(CodecID::H264, 80, 40, true, &[0x03]), &new_record);
    decoder.receive_coded_data(&resized, DecodeIntent::Output).unwrap();
    assert!(
        lock(&state).calls.contains(&CoreCall::Reconfigure(new_record.to_vec())),
        "the container record must reach the core's reconfigure"
    );
    // The old stream's pending frame and old submissions are gone; only the new frame's submission remains.
    assert!(decoder.pending_frames.is_empty());
    assert_eq!(decoder.submitted_frames.len(), 1);
    assert_eq!(decoder.submitted_frames[0].timestamp, Duration::from_milliseconds(80));
    // 80 ms presentation timestamp reaches the core in microseconds.
    assert_eq!(queue_calls(&state).last().map(|(_, pts, _)| *pts), Some(80_000));
    // Drain returns nothing more for the old stream: no stale frame is delivered.
    assert_eq!(
        take(&mut decoder).err().unwrap().category(),
        DecoderErrorCategory::NeedsMoreInput
    );
}

#[test]
fn an_unchanged_container_configuration_keeps_the_core_and_the_adapter_state() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    let new_record = [0x01, 0x64, 0x00, 0x28, 0xff];
    lock(&state).reconfigure_results.push_back(Ok(false));
    decoder
        .receive_coded_data(&coded(CodecID::H264, 0, 40, true, &[0x01]), DecodeIntent::Output)
        .unwrap();
    decoder
        .receive_coded_data(
            &with_configuration(coded(CodecID::H264, 40, 40, false, &[0x02]), &new_record),
            DecodeIntent::Output,
        )
        .unwrap();
    assert!(lock(&state).calls.contains(&CoreCall::Reconfigure(new_record.to_vec())));
    // Nothing was reset: both submissions are still waiting for output.
    assert_eq!(decoder.submitted_frames.len(), 2);
}

#[test]
fn an_empty_configuration_or_a_vp9_container_record_is_not_reconfigured() {
    // Empty configuration: not treated as a new configuration for any codec.
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    decoder
        .receive_coded_data(
            &with_configuration(coded(CodecID::H264, 0, 40, true, &[0x01]), &[]),
            DecodeIntent::Output,
        )
        .unwrap();
    assert!(
        !lock(&state)
            .calls
            .iter()
            .any(|call| matches!(call, CoreCall::Reconfigure(_)))
    );

    // VP9 has no container configuration record: the core configures lazily from keyframes, so a record carried
    // by a frame is ignored (the old in-tree decoder did the same).
    let (mut decoder, state) = adapter_for(CodecID::VP9, &[]);
    decoder
        .receive_coded_data(
            &with_configuration(coded(CodecID::VP9, 0, 40, true, &[0x82, 0x49]), &[0xaa, 0xbb]),
            DecodeIntent::Output,
        )
        .unwrap();
    assert!(
        !lock(&state)
            .calls
            .iter()
            .any(|call| matches!(call, CoreCall::Reconfigure(_)))
    );
    assert_eq!(queue_calls(&state).len(), 1);
    assert_eq!(decoder.submitted_frames.len(), 1);
}

#[test]
fn an_in_band_reconfiguration_outcome_resets_the_tracker_and_queued_adapter_state() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    decoder
        .receive_coded_data(&coded(CodecID::H264, 0, 40, true, &[0x01]), DecodeIntent::Output)
        .unwrap();
    decoder
        .receive_coded_data(&coded(CodecID::H264, 40, 40, false, &[0x02]), DecodeIntent::Output)
        .unwrap();
    lock(&state)
        .output_batches
        .push_back(vec![FakeFrame::new(64, 64, 0, 1), FakeFrame::new(64, 64, 40_000, 2)]);
    assert_eq!(take(&mut decoder).unwrap().timestamp(), Duration::zero());
    assert_eq!(decoder.pending_frames.len(), 1);
    assert!(decoder.submitted_frames.is_empty());

    // The core saw complete in-band parameter sets in this access unit and rebuilt its codec.
    lock(&state).queue_results.push_back(Ok(QueueOutcome::Reconfigured));
    decoder
        .receive_coded_data(&coded(CodecID::H264, 80, 40, true, &[0x03]), DecodeIntent::Output)
        .unwrap();
    // The old pending frame was dropped instead of being paired with the new stream, and only the new submission
    // remains (the old one was forgotten with the tracker reset).
    assert!(decoder.pending_frames.is_empty());
    assert_eq!(decoder.submitted_frames.len(), 1);
    assert_eq!(decoder.submitted_frames[0].timestamp, Duration::from_milliseconds(80));
    assert_eq!(
        take(&mut decoder).err().unwrap().category(),
        DecoderErrorCategory::NeedsMoreInput
    );

    // The next in-band frame is delivered with the new stream's timing.
    let fake = FakeFrame::new(64, 64, 120_000, 4);
    lock(&state).output_batches.push_back(vec![fake.clone()]);
    decoder
        .receive_coded_data(&coded(CodecID::H264, 120, 40, false, &[0x04]), DecodeIntent::Output)
        .unwrap();
    let frame = take(&mut decoder).expect("the new stream's frame");
    assert_eq!(frame.timestamp(), Duration::from_milliseconds(120));
    assert_eq!(frame_bytes(&frame), fake.data);
}

// ---------------------------------------------------------------------------------------------------------------------
// Flush and fault hooks
// ---------------------------------------------------------------------------------------------------------------------

#[test]
fn flush_calls_the_core_and_forgets_adapter_state_even_when_the_core_reports_an_error() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    decoder
        .receive_coded_data(&coded(CodecID::H264, 0, 40, true, &[0x01]), DecodeIntent::Output)
        .unwrap();
    decoder
        .receive_coded_data(&coded(CodecID::H264, 40, 40, false, &[0x02]), DecodeIntent::Output)
        .unwrap();
    lock(&state)
        .output_batches
        .push_back(vec![FakeFrame::new(64, 64, 0, 1), FakeFrame::new(64, 64, 40_000, 2)]);
    assert!(take(&mut decoder).is_ok());
    assert_eq!(decoder.pending_frames.len(), 1);
    assert!(decoder.submitted_frames.is_empty());

    // A failing core flush is logged, not propagated (the engine trait returns no status); state is still reset.
    lock(&state).flush_error = Some(CoreError::with_description(
        ErrorCategory::Unknown,
        "flush status -10000",
    ));
    decoder.flush();
    assert!(lock(&state).calls.contains(&CoreCall::Flush));
    assert!(decoder.pending_frames.is_empty());
    assert!(decoder.submitted_frames.is_empty());
    // After a flush the decoder is usable again: the next frame queues and decodes normally.
    let fake = FakeFrame::new(64, 64, 500_000, 7);
    lock(&state).output_batches.push_back(vec![fake.clone()]);
    decoder
        .receive_coded_data(&coded(CodecID::H264, 500, 40, true, &[0x03]), DecodeIntent::Output)
        .unwrap();
    let frame = take(&mut decoder).expect("frames after a seek decode again");
    assert_eq!(frame.timestamp(), Duration::from_milliseconds(500));
    assert_eq!(frame_bytes(&frame), fake.data);
}

#[test]
fn the_video_receive_fault_hook_fires_once_with_unknown_for_h264_only() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    let frame = coded(CodecID::H264, 0, 40, true, &[0x01]);
    {
        let _armed = arm(FaultInjectionPoint::VideoReceiveCodedData);
        let error = decoder
            .receive_coded_data(&frame, DecodeIntent::Output)
            .expect_error("injected fault");
        assert_eq!(error.category(), DecoderErrorCategory::Unknown);
        assert!(
            error
                .description()
                .contains("Injected MediaCodec video receive failure"),
            "{}",
            error.description()
        );
        assert!(
            is_decoder_error_blacklistable(error.category()),
            "the producer falls back to FFmpeg on this"
        );
        assert!(
            lock(&state).calls.is_empty(),
            "the fault fires before the core is called"
        );
        // One shot per arming: the next frame reaches the core.
        decoder.receive_coded_data(&frame, DecodeIntent::Output).unwrap();
    }
    assert_eq!(queue_calls(&state).len(), 1);

    // The hook is codec-matched: arming it for an H.265 decoder does not fail H.265 frames.
    let (mut hevc, state) = adapter_for(CodecID::H265, &H265_MAIN_RECORD);
    let _armed = arm(FaultInjectionPoint::VideoReceiveCodedData);
    hevc.receive_coded_data(&coded(CodecID::H265, 0, 40, true, &[0x01]), DecodeIntent::Output)
        .unwrap();
    assert_eq!(queue_calls(&state).len(), 1);
}

#[test]
fn the_video_output_fault_hook_fires_once_with_unknown_for_h264_only() {
    let (mut decoder, state) = adapter_for(CodecID::H264, &H264_BASELINE_AVCC);
    decoder
        .receive_coded_data(&coded(CodecID::H264, 0, 40, true, &[0x01]), DecodeIntent::Output)
        .unwrap();
    let fake = FakeFrame::new(64, 64, 0, 11);
    lock(&state).output_batches.push_back(vec![fake.clone()]);
    {
        let _armed = arm(FaultInjectionPoint::VideoTakeNextOutput);
        let error = take(&mut decoder).expect_error("injected output fault");
        assert_eq!(error.category(), DecoderErrorCategory::Unknown);
        assert!(
            error.description().contains("Injected MediaCodec video output failure"),
            "{}",
            error.description()
        );
        assert!(is_decoder_error_blacklistable(error.category()));
        // Nothing was decoded or lost: the core was not drained, the submission and the batch are still there.
        assert!(decoder.submitted_frames.len() == 1);
        let frame = take(&mut decoder).expect("the retry reaches the core");
        assert_eq!(frame_bytes(&frame), fake.data);
    }

    let (mut hevc, state) = adapter_for(CodecID::H265, &H265_MAIN_RECORD);
    hevc.receive_coded_data(&coded(CodecID::H265, 0, 40, true, &[0x01]), DecodeIntent::Output)
        .unwrap();
    lock(&state)
        .output_batches
        .push_back(vec![FakeFrame::new(64, 64, 0, 12)]);
    let _armed = arm(FaultInjectionPoint::VideoTakeNextOutput);
    assert!(take(&mut hevc).is_ok(), "H.265 is not a fault-injection target");
}
