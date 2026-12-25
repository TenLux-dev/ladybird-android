/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#![allow(clippy::unnecessary_wraps)]

use super::*;
use crate::decoders::alpha_video_decoders::alpha_video_decoders;
use ak::time::Duration;
use libaudio_rust::channel_map::ChannelMap;
use libmedia_rust::audio_block::AudioBlock;
use libmedia_rust::audio_decoder::AudioDecoder;
use libmedia_rust::codec_id::CodecID;
use libmedia_rust::coded_frame::CodedFrame;
use libmedia_rust::color::color_metadata::ColorMetadata;
use libmedia_rust::video_decoder::{DecodeCompletedCallback, DecodeIntent, StorageFreedCallback};
use libmedia_rust::video_decoder_registry::{
    DelegatedVideoDecoderSet, VideoDecoderRegistration, WrappingVideoDecoderSet, first_wrapped_decoder_position,
    wrapped_decoder_index,
};
use libmedia_rust::video_frame::VideoFrame;
use std::sync::MutexGuard;
use std::sync::atomic::{AtomicUsize, Ordering};

static INSTALLED_DECODERS_TEST_MUTEX: Mutex<()> = Mutex::new(());

// The installed decoders belong to the process, so the tests that install some run one at a time.
pub(crate) fn lock_installed_decoders_for_test() -> MutexGuard<'static, ()> {
    INSTALLED_DECODERS_TEST_MUTEX
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

struct TestVideoDecoder;

impl VideoDecoder for TestVideoDecoder {
    fn set_storage_freed_callback(&mut self, _: Option<StorageFreedCallback>) {}
    fn set_decode_completed_callback(&mut self, _: Option<DecodeCompletedCallback>) {}
    fn has_any_decode_in_progress(&self) -> bool {
        false
    }
    fn receive_coded_data(&mut self, _: &CodedFrame, _: DecodeIntent) -> DecoderErrorOr<()> {
        Ok(())
    }
    fn signal_end_of_stream(&mut self) {}
    fn take_next_output(&mut self, _: &ColorMetadata, _: Option<Duration>) -> DecoderErrorOr<Arc<VideoFrame>> {
        Err(DecoderError::with_description(
            DecoderErrorCategory::NeedsMoreInput,
            "No output",
        ))
    }
    fn flush(&mut self) {}
    fn name(&self) -> String {
        "Test decoder".to_string()
    }
}

struct TestAudioDecoder;

impl AudioDecoder for TestAudioDecoder {
    fn receive_coded_data(&mut self, _: &CodedFrame) -> DecoderErrorOr<()> {
        Ok(())
    }
    fn signal_end_of_stream(&mut self) {}
    fn write_next_block(&mut self, _: &mut AudioBlock) -> DecoderErrorOr<()> {
        Err(DecoderError::with_description(
            DecoderErrorCategory::NeedsMoreInput,
            "No output",
        ))
    }
    fn flush(&mut self) {}
    fn name(&self) -> String {
        "Test audio decoder".to_string()
    }
}

fn capable(_: &ParsedCodec) -> Option<DecoderCapabilities> {
    Some(DecoderCapabilities {
        smooth: true,
        power_efficient: false,
    })
}

fn incapable(_: &ParsedCodec) -> Option<DecoderCapabilities> {
    None
}

fn refuse_to_create(_: CodecID, _: &[u8]) -> DecoderErrorOr<Box<dyn VideoDecoder>> {
    Err(DecoderError::with_description(
        DecoderErrorCategory::NotImplemented,
        "This decoder is never created",
    ))
}

fn create_test_decoder(_: CodecID, _: &[u8]) -> DecoderErrorOr<Box<dyn VideoDecoder>> {
    Ok(Box::new(TestVideoDecoder))
}

fn create_test_audio_decoder(_: CodecID, _: &SampleSpecification, _: &[u8]) -> DecoderErrorOr<Box<dyn AudioDecoder>> {
    Ok(Box::new(TestAudioDecoder))
}

static TEST_VIDEO_DECODERS: [VideoDecoderRegistration; 1] = [VideoDecoderRegistration::Functions {
    capabilities: capable,
    create: create_test_decoder,
}];

static TEST_AUDIO_DECODERS: [AudioDecoderRegistration; 2] = [
    AudioDecoderRegistration::Functions {
        capabilities: incapable,
        create: create_test_audio_decoder,
    },
    AudioDecoderRegistration::Functions {
        capabilities: capable,
        create: create_test_audio_decoder,
    },
];

// Installs test decoders in place of FFmpeg's.
fn install_test_decoders() -> MutexGuard<'static, ()> {
    let guard = lock_installed_decoders_for_test();
    install_video_decoders(vec![VideoDecoderSet::Registrations(&TEST_VIDEO_DECODERS)]);
    install_audio_decoders(vec![&TEST_AUDIO_DECODERS]);
    guard
}

fn create_video_decoder_after(
    codec: &ParsedCodec,
    after: VideoDecoderSelection,
) -> DecoderErrorOr<CreatedVideoDecoder> {
    create_video_decoder(codec, &[], after, &VideoStreamTraits::default())
}

#[test]
fn an_unknown_codec_has_no_capabilities() {
    let _guard = install_test_decoders();
    assert!(decoder_capabilities(&ParsedCodec::new(CodecID::Unknown)).is_none());
}

#[test]
fn capabilities_come_from_the_decoders_of_the_codecs_track_type() {
    let _guard = install_test_decoders();
    install_audio_decoders(vec![&TEST_AUDIO_DECODERS[..1]]);
    assert!(decoder_capabilities(&ParsedCodec::new(CodecID::VP9)).is_some());
    assert!(decoder_capabilities(&ParsedCodec::new(CodecID::Vorbis)).is_none());
}

#[test]
fn decoder_creation() {
    let _guard = install_test_decoders();
    let audio_decoder = create_audio_decoder(
        &ParsedCodec::new(CodecID::S16LE),
        &SampleSpecification::new(8_000, ChannelMap::mono()),
        &[],
        AudioDecoderSelection::default(),
    );
    assert!(audio_decoder.is_ok());
    let video_decoder = create_video_decoder_after(&ParsedCodec::new(CodecID::VP9), VideoDecoderSelection::default());
    assert!(video_decoder.is_ok());
}

#[test]
fn creating_past_the_last_decoder_finds_nothing() {
    let _guard = install_test_decoders();
    let codec = ParsedCodec::new(CodecID::VP9);
    let mut created = create_video_decoder_after(&codec, VideoDecoderSelection::default());
    assert!(created.is_ok());
    // Every decoder below the last one that was created for the stream has been exhausted.
    while let Ok(decoder) = &created {
        created = create_video_decoder_after(&codec, decoder.selection);
    }
    assert_eq!(created.err().unwrap().category(), DecoderErrorCategory::NotImplemented);
}

#[test]
fn an_audio_codec_creates_no_video_decoder() {
    let _guard = install_test_decoders();
    let created = create_video_decoder_after(&ParsedCodec::new(CodecID::Vorbis), VideoDecoderSelection::default());
    assert!(created.is_err());
}

#[test]
fn creating_past_the_last_audio_decoder_finds_nothing() {
    let _guard = install_test_decoders();
    let codec = ParsedCodec::new(CodecID::S16LE);
    let sample_specification = SampleSpecification::new(8_000, ChannelMap::mono());
    let mut created = create_audio_decoder(&codec, &sample_specification, &[], AudioDecoderSelection::default());
    assert!(created.is_ok());
    assert!(created.as_ref().ok().unwrap().selection == AudioDecoderSelection::new(0, 1));
    while let Ok(decoder) = &created {
        created = create_audio_decoder(&codec, &sample_specification, &[], decoder.selection);
    }
    assert_eq!(created.err().unwrap().category(), DecoderErrorCategory::NotImplemented);
}

#[test]
fn a_video_codec_creates_no_audio_decoder() {
    let _guard = install_test_decoders();
    let created = create_audio_decoder(
        &ParsedCodec::new(CodecID::VP9),
        &SampleSpecification::new(48_000, ChannelMap::stereo()),
        &[],
        AudioDecoderSelection::default(),
    );
    assert!(created.is_err());
}

#[test]
fn creation_passes_over_decoders_that_cannot_decode_the_codec_and_continues_into_later_sets() {
    static FIRST_SET: [VideoDecoderRegistration; 3] = [
        VideoDecoderRegistration::Functions {
            capabilities: capable,
            create: refuse_to_create,
        },
        VideoDecoderRegistration::Functions {
            capabilities: incapable,
            create: create_test_decoder,
        },
        VideoDecoderRegistration::Functions {
            capabilities: capable,
            create: create_test_decoder,
        },
    ];
    static SECOND_SET: [VideoDecoderRegistration; 1] = [VideoDecoderRegistration::Functions {
        capabilities: capable,
        create: create_test_decoder,
    }];
    let _guard = lock_installed_decoders_for_test();
    install_video_decoders(vec![
        VideoDecoderSet::Registrations(&FIRST_SET),
        VideoDecoderSet::Registrations(&SECOND_SET),
    ]);

    let codec = ParsedCodec::new(CodecID::VP9);
    let first = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(first.selection, VideoDecoderSelection::new(0, 2));
    let second = create_video_decoder_after(&codec, first.selection).unwrap();
    assert_eq!(second.selection, VideoDecoderSelection::new(1, 0));
    let past_the_last = create_video_decoder_after(&codec, second.selection);
    assert!(past_the_last.is_err());
}

// Hands back the first decoder of the sets after it, as a wrapper that found nothing to add to it would.
fn create_wrapped_decoder(
    codec: &ParsedCodec,
    codec_initialization_data: &[u8],
    _: &VideoStreamTraits,
    first_decoder_index: u32,
    first_wrapped_set_index: i32,
) -> DecoderErrorOr<VideoDecoderInSet> {
    let position = first_wrapped_decoder_position(first_decoder_index, first_wrapped_set_index);
    let wrapped = create_video_decoder_starting_at(
        codec,
        codec_initialization_data,
        position.set_index,
        position.first_decoder_index,
        &VideoStreamTraits::default(),
    )?;
    Ok(VideoDecoderInSet {
        decoder: wrapped.decoder,
        index: wrapped_decoder_index(wrapped.selection),
    })
}

static FIRST_WRAPPED_SET: [VideoDecoderRegistration; 2] = [
    VideoDecoderRegistration::Functions {
        capabilities: capable,
        create: refuse_to_create,
    },
    VideoDecoderRegistration::Functions {
        capabilities: capable,
        create: create_test_decoder,
    },
];
static SECOND_WRAPPED_SET: [VideoDecoderRegistration; 1] = [VideoDecoderRegistration::Functions {
    capabilities: capable,
    create: create_test_decoder,
}];

#[test]
fn a_wrapping_set_goes_through_the_decoders_of_the_sets_after_it_before_they_are_tried_alone() {
    let _guard = lock_installed_decoders_for_test();
    install_video_decoders(vec![
        VideoDecoderSet::Wrapping(WrappingVideoDecoderSet {
            create: create_wrapped_decoder,
        }),
        VideoDecoderSet::Registrations(&FIRST_WRAPPED_SET),
        VideoDecoderSet::Registrations(&SECOND_WRAPPED_SET),
    ]);

    let codec = ParsedCodec::new(CodecID::VP9);
    // The wrapping set says nothing of what can be decoded.
    assert!(video_decoder_capabilities(&codec).is_some());

    let first = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(
        first.selection,
        VideoDecoderSelection::new(0, wrapped_decoder_index(VideoDecoderSelection::new(1, 1)))
    );
    let second = create_video_decoder_after(&codec, first.selection).unwrap();
    assert_eq!(
        second.selection,
        VideoDecoderSelection::new(0, wrapped_decoder_index(VideoDecoderSelection::new(2, 0)))
    );
    // Once the wrapping set has nothing left to wrap, the sets after it are gone through by themselves.
    let third = create_video_decoder_after(&codec, second.selection).unwrap();
    assert_eq!(third.selection, VideoDecoderSelection::new(1, 1));
}

#[test]
fn a_stream_with_alpha_coded_beside_its_pictures_is_given_a_pair_of_one_decoder() {
    let _guard = lock_installed_decoders_for_test();
    install_video_decoders(vec![
        VideoDecoderSet::Wrapping(alpha_video_decoders()),
        VideoDecoderSet::Registrations(&FIRST_WRAPPED_SET),
        VideoDecoderSet::Registrations(&SECOND_WRAPPED_SET),
    ]);

    let codec = ParsedCodec::new(CodecID::VP9);
    let with_alpha = VideoStreamTraits {
        has_alpha_coded_beside_pictures: true,
    };
    let first = create_video_decoder(&codec, &[], VideoDecoderSelection::default(), &with_alpha).unwrap();
    assert_eq!(first.decoder.name(), "Test decoder with alpha");
    assert_eq!(
        first.selection,
        VideoDecoderSelection::new(0, wrapped_decoder_index(VideoDecoderSelection::new(1, 1)))
    );
    let second = create_video_decoder(&codec, &[], first.selection, &with_alpha).unwrap();
    assert_eq!(
        second.selection,
        VideoDecoderSelection::new(0, wrapped_decoder_index(VideoDecoderSelection::new(2, 0)))
    );

    // A stream without such alpha is left to the decoders themselves.
    let without_alpha = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(without_alpha.decoder.name(), "Test decoder");
    assert_eq!(without_alpha.selection, VideoDecoderSelection::new(1, 1));
}

static COUNTED_VIDEO_CREATE_CALLS: AtomicUsize = AtomicUsize::new(0);

fn create_failing(_: CodecID, _: &[u8]) -> DecoderErrorOr<Box<dyn VideoDecoder>> {
    Err(DecoderError::with_description(
        DecoderErrorCategory::Memory,
        "Failed to create",
    ))
}
static COUNTED_AUDIO_CREATE_CALLS: AtomicUsize = AtomicUsize::new(0);

fn create_counted_video_decoder(_: CodecID, _: &[u8]) -> DecoderErrorOr<Box<dyn VideoDecoder>> {
    COUNTED_VIDEO_CREATE_CALLS.fetch_add(1, Ordering::SeqCst);
    Ok(Box::new(TestVideoDecoder))
}

fn create_failing_unknown(_: CodecID, _: &[u8]) -> DecoderErrorOr<Box<dyn VideoDecoder>> {
    Err(DecoderError::with_description(
        DecoderErrorCategory::Unknown,
        "Failed to create",
    ))
}

fn create_counted_audio_decoder(
    _: CodecID,
    _: &SampleSpecification,
    _: &[u8],
) -> DecoderErrorOr<Box<dyn AudioDecoder>> {
    COUNTED_AUDIO_CREATE_CALLS.fetch_add(1, Ordering::SeqCst);
    Ok(Box::new(TestAudioDecoder))
}

fn create_failing_audio_unknown(
    _: CodecID,
    _: &SampleSpecification,
    _: &[u8],
) -> DecoderErrorOr<Box<dyn AudioDecoder>> {
    Err(DecoderError::with_description(
        DecoderErrorCategory::Unknown,
        "Failed to create",
    ))
}

fn create_failing_audio_corrupted(
    _: CodecID,
    _: &SampleSpecification,
    _: &[u8],
) -> DecoderErrorOr<Box<dyn AudioDecoder>> {
    Err(DecoderError::with_description(
        DecoderErrorCategory::Corrupted,
        "Failed to create",
    ))
}

fn capable_power_efficient(_: &ParsedCodec) -> Option<DecoderCapabilities> {
    Some(DecoderCapabilities {
        smooth: false,
        power_efficient: true,
    })
}

#[test]
fn video_creation_passes_over_decoders_that_fail_to_be_created() {
    static SET_WITH_FAILURES: [VideoDecoderRegistration; 4] = [
        VideoDecoderRegistration::Functions {
            capabilities: capable,
            create: create_failing,
        },
        VideoDecoderRegistration::Functions {
            capabilities: capable,
            create: create_failing_unknown,
        },
        VideoDecoderRegistration::Functions {
            capabilities: capable,
            create: refuse_to_create,
        },
        VideoDecoderRegistration::Functions {
            capabilities: capable,
            create: create_test_decoder,
        },
    ];
    let _guard = lock_installed_decoders_for_test();
    install_video_decoders(vec![VideoDecoderSet::Registrations(&SET_WITH_FAILURES)]);
    let codec = ParsedCodec::new(CodecID::VP9);
    let created = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(created.selection, VideoDecoderSelection::new(0, 3));
    assert_eq!(created.decoder.name(), "Test decoder");
}

#[test]
fn video_creation_continues_in_later_sets_after_a_decoder_fails_to_be_created() {
    static FAILING_SET: [VideoDecoderRegistration; 2] = [
        VideoDecoderRegistration::Functions {
            capabilities: capable,
            create: create_failing,
        },
        VideoDecoderRegistration::Functions {
            capabilities: capable,
            create: create_failing_unknown,
        },
    ];
    static WORKING_SET: [VideoDecoderRegistration; 1] = [VideoDecoderRegistration::Functions {
        capabilities: capable,
        create: create_test_decoder,
    }];
    let _guard = lock_installed_decoders_for_test();
    install_video_decoders(vec![
        VideoDecoderSet::Registrations(&FAILING_SET),
        VideoDecoderSet::Registrations(&WORKING_SET),
    ]);
    let codec = ParsedCodec::new(CodecID::VP9);
    let created = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(created.selection, VideoDecoderSelection::new(1, 0));
}

#[test]
fn a_blacklisted_video_decoder_is_skipped_by_capabilities_creation_and_creation_at() {
    static SET: [VideoDecoderRegistration; 2] = [
        VideoDecoderRegistration::Functions {
            capabilities: capable,
            create: create_counted_video_decoder,
        },
        VideoDecoderRegistration::Functions {
            capabilities: capable,
            create: create_test_decoder,
        },
    ];
    let _guard = lock_installed_decoders_for_test();
    COUNTED_VIDEO_CREATE_CALLS.store(0, Ordering::SeqCst);
    install_video_decoders(vec![VideoDecoderSet::Registrations(&SET)]);
    let codec = ParsedCodec::new(CodecID::VP9);

    let first = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(first.selection, VideoDecoderSelection::new(0, 0));
    assert_eq!(COUNTED_VIDEO_CREATE_CALLS.load(Ordering::SeqCst), 1);

    blacklist_video_decoder_selection(first.selection);
    assert!(is_video_decoder_selection_blacklisted(VideoDecoderSelection::new(0, 0)));
    assert!(!is_video_decoder_selection_blacklisted(VideoDecoderSelection::default()));

    // A blacklisted decoder is passed over without even asking it to create one.
    let second = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(second.selection, VideoDecoderSelection::new(0, 1));
    assert_eq!(COUNTED_VIDEO_CREATE_CALLS.load(Ordering::SeqCst), 1);

    // Creating it by name is refused too.
    let at_blacklisted = create_video_decoder_at(&codec, &[], first.selection).err().unwrap();
    assert_eq!(at_blacklisted.category(), DecoderErrorCategory::NotImplemented);
    assert_eq!(COUNTED_VIDEO_CREATE_CALLS.load(Ordering::SeqCst), 1);

    // The codec still has capabilities through the decoder that is not blacklisted.
    assert!(video_decoder_capabilities(&codec).is_some());

    // Installing the decoders again (as a fresh process would) clears the blacklist.
    install_video_decoders(vec![VideoDecoderSet::Registrations(&SET)]);
    assert!(!is_video_decoder_selection_blacklisted(first.selection));
    let first_again = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(first_again.selection, VideoDecoderSelection::new(0, 0));
    assert_eq!(COUNTED_VIDEO_CREATE_CALLS.load(Ordering::SeqCst), 2);
}

#[test]
fn a_codec_with_only_blacklisted_video_decoders_has_no_capabilities() {
    let _guard = lock_installed_decoders_for_test();
    install_video_decoders(vec![VideoDecoderSet::Registrations(&TEST_VIDEO_DECODERS)]);
    let codec = ParsedCodec::new(CodecID::VP9);
    assert!(video_decoder_capabilities(&codec).is_some());

    blacklist_video_decoder_selection(VideoDecoderSelection::new(0, 0));
    assert!(video_decoder_capabilities(&codec).is_none());
    let created = create_video_decoder_after(&codec, VideoDecoderSelection::default());
    assert_eq!(created.err().unwrap().category(), DecoderErrorCategory::NotImplemented);
}

#[test]
fn audio_creation_passes_over_decoders_that_fail_to_be_created_or_cannot_decode_the_codec() {
    static AUDIO_SET: [AudioDecoderRegistration; 4] = [
        AudioDecoderRegistration::Functions {
            capabilities: capable,
            create: create_failing_audio_unknown,
        },
        AudioDecoderRegistration::Functions {
            capabilities: capable,
            create: create_failing_audio_corrupted,
        },
        AudioDecoderRegistration::Functions {
            capabilities: incapable,
            create: create_counted_audio_decoder,
        },
        AudioDecoderRegistration::Functions {
            capabilities: capable,
            create: create_counted_audio_decoder,
        },
    ];
    let _guard = lock_installed_decoders_for_test();
    COUNTED_AUDIO_CREATE_CALLS.store(0, Ordering::SeqCst);
    install_audio_decoders(vec![&AUDIO_SET]);
    let codec = ParsedCodec::new(CodecID::AAC);
    let sample_specification = SampleSpecification::new(8_000, ChannelMap::mono());

    let created = create_audio_decoder(&codec, &sample_specification, &[], AudioDecoderSelection::default()).unwrap();
    assert_eq!(created.selection, AudioDecoderSelection::new(0, 3));
    assert_eq!(COUNTED_AUDIO_CREATE_CALLS.load(Ordering::SeqCst), 1);
}

#[test]
fn a_blacklisted_audio_decoder_is_skipped_by_capabilities_and_creation() {
    static AUDIO_SET: [AudioDecoderRegistration; 2] = [
        AudioDecoderRegistration::Functions {
            capabilities: capable,
            create: create_counted_audio_decoder,
        },
        AudioDecoderRegistration::Functions {
            capabilities: capable_power_efficient,
            create: create_counted_audio_decoder,
        },
    ];
    static NEXT_AUDIO_SET: [AudioDecoderRegistration; 1] = [AudioDecoderRegistration::Functions {
        capabilities: capable,
        create: create_counted_audio_decoder,
    }];
    let _guard = lock_installed_decoders_for_test();
    COUNTED_AUDIO_CREATE_CALLS.store(0, Ordering::SeqCst);
    install_audio_decoders(vec![&AUDIO_SET, &NEXT_AUDIO_SET]);
    let codec = ParsedCodec::new(CodecID::AAC);
    let sample_specification = SampleSpecification::new(8_000, ChannelMap::mono());

    assert_eq!(
        audio_decoder_capabilities(&codec),
        Some(DecoderCapabilities {
            smooth: true,
            power_efficient: false
        })
    );
    let first = create_audio_decoder(&codec, &sample_specification, &[], AudioDecoderSelection::default()).unwrap();
    assert_eq!(first.selection, AudioDecoderSelection::new(0, 0));
    assert_eq!(COUNTED_AUDIO_CREATE_CALLS.load(Ordering::SeqCst), 1);

    blacklist_audio_decoder_selection(first.selection);
    assert!(is_audio_decoder_selection_blacklisted(AudioDecoderSelection::new(0, 0)));
    assert!(!is_audio_decoder_selection_blacklisted(AudioDecoderSelection::default()));
    // Capabilities now come from the next decoder that is not blacklisted.
    assert_eq!(
        audio_decoder_capabilities(&codec),
        Some(DecoderCapabilities {
            smooth: false,
            power_efficient: true
        })
    );
    let second = create_audio_decoder(&codec, &sample_specification, &[], AudioDecoderSelection::default()).unwrap();
    assert_eq!(second.selection, AudioDecoderSelection::new(0, 1));
    assert_eq!(COUNTED_AUDIO_CREATE_CALLS.load(Ordering::SeqCst), 2);
    // The same holds while continuing after a selection: blacklisted decoders are not created again.
    let third = create_audio_decoder(&codec, &sample_specification, &[], second.selection).unwrap();
    assert_eq!(third.selection, AudioDecoderSelection::new(1, 0));

    // Installing decoders again clears the blacklist.
    install_audio_decoders(vec![&AUDIO_SET]);
    assert!(!is_audio_decoder_selection_blacklisted(first.selection));
    let first_again =
        create_audio_decoder(&codec, &sample_specification, &[], AudioDecoderSelection::default()).unwrap();
    assert_eq!(first_again.selection, AudioDecoderSelection::new(0, 0));

    // Once every decoder for the codec is blacklisted, the codec has no capabilities and no decoder to create.
    blacklist_audio_decoder_selection(AudioDecoderSelection::new(0, 0));
    blacklist_audio_decoder_selection(AudioDecoderSelection::new(0, 1));
    assert!(audio_decoder_capabilities(&codec).is_none());
    let created = create_audio_decoder(&codec, &sample_specification, &[], AudioDecoderSelection::default());
    assert_eq!(created.err().unwrap().category(), DecoderErrorCategory::NotImplemented);
}

#[test]
fn blacklisting_a_wrapping_selection_skips_the_decoder_it_wraps() {
    let _guard = lock_installed_decoders_for_test();
    install_video_decoders(vec![
        VideoDecoderSet::Wrapping(WrappingVideoDecoderSet {
            create: create_wrapped_decoder,
        }),
        VideoDecoderSet::Registrations(&FIRST_WRAPPED_SET),
        VideoDecoderSet::Registrations(&SECOND_WRAPPED_SET),
    ]);
    let codec = ParsedCodec::new(CodecID::VP9);
    let first = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(
        first.selection,
        VideoDecoderSelection::new(0, wrapped_decoder_index(VideoDecoderSelection::new(1, 1)))
    );

    blacklist_video_decoder_selection(first.selection);
    // Both the wrapping set's selection and the selection it wraps name the broken decoder.
    assert!(is_video_decoder_selection_blacklisted(first.selection));
    assert!(is_video_decoder_selection_blacklisted(VideoDecoderSelection::new(1, 1)));

    let second = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(
        second.selection,
        VideoDecoderSelection::new(0, wrapped_decoder_index(VideoDecoderSelection::new(2, 0)))
    );
    // Once the wrapped decoder is passed over, the sets after it skip it too.
    let third = create_video_decoder_after(&codec, second.selection).unwrap();
    assert_eq!(third.selection, VideoDecoderSelection::new(2, 0));

    // A fresh installation clears the blacklist so the wrapped decoder is used again.
    install_video_decoders(vec![
        VideoDecoderSet::Wrapping(WrappingVideoDecoderSet {
            create: create_wrapped_decoder,
        }),
        VideoDecoderSet::Registrations(&FIRST_WRAPPED_SET),
        VideoDecoderSet::Registrations(&SECOND_WRAPPED_SET),
    ]);
    assert!(!is_video_decoder_selection_blacklisted(first.selection));
    let first_again = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(first_again.selection, first.selection);
}

fn delegated_test_capabilities(_: &ParsedCodec) -> Option<DecoderCapabilities> {
    Some(DecoderCapabilities {
        smooth: true,
        power_efficient: false,
    })
}

fn delegated_test_create(
    _: &ParsedCodec,
    _: &[u8],
    decoder_index: u32,
    search: DecoderSearch,
) -> DecoderErrorOr<VideoDecoderInSet> {
    let end_index = match search {
        DecoderSearch::OnlyAtIndex => decoder_index.saturating_add(1),
        DecoderSearch::FromIndexOnward => MAXIMUM_DECODER_COUNT_IN_SET.min(2),
    };
    if decoder_index >= end_index.min(2) {
        return Err(DecoderError::with_description(
            DecoderErrorCategory::NotImplemented,
            "No such delegated decoder",
        ));
    }
    Ok(VideoDecoderInSet {
        decoder: Box::new(TestVideoDecoder),
        index: decoder_index,
    })
}

#[test]
fn a_blacklisted_delegated_decoder_is_passed_over() {
    let _guard = lock_installed_decoders_for_test();
    install_video_decoders(vec![VideoDecoderSet::Delegated(DelegatedVideoDecoderSet {
        capabilities: delegated_test_capabilities,
        create: delegated_test_create,
    })]);
    let codec = ParsedCodec::new(CodecID::VP9);
    let first = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(first.selection, VideoDecoderSelection::new(0, 0));

    blacklist_video_decoder_selection(first.selection);
    let second = create_video_decoder_after(&codec, VideoDecoderSelection::default()).unwrap();
    assert_eq!(second.selection, VideoDecoderSelection::new(0, 1));
    let at_blacklisted = create_video_decoder_at(&codec, &[], first.selection).err().unwrap();
    assert_eq!(at_blacklisted.category(), DecoderErrorCategory::NotImplemented);

    blacklist_video_decoder_selection(second.selection);
    let exhausted = create_video_decoder_after(&codec, VideoDecoderSelection::default());
    assert_eq!(
        exhausted.err().unwrap().category(),
        DecoderErrorCategory::NotImplemented
    );
}
