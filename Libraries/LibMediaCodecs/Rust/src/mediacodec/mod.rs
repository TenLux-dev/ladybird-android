/*
 * Copyright (c) 2026-present, TenLux.
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! Android MediaCodec decoders, built on NDK's synchronous ByteBuffer API.
//!
//! The engine-agnostic core lives in the standalone `tenlux-mediacodec` crate: FFI, H.264/H.265/VP9 configuration
//! parsing, pixel conversion, PCM conversion and the synchronous high-level decoders. The modules here are thin
//! Ladybird adapters that keep the existing `VideoDecoder`/`AudioDecoder` traits, frame pool, metadata tracker and
//! engine error types. `audio_pcm`, `video_config`, `video_pixels` and `ffi` are re-exports of the crate so there
//! is only one implementation of the core in the source tree.
//!
//! The adapters are compiled for Android and, so the host adapter tests can drive them against a scripted core,
//! under `cfg(test)`. A non-test host build never compiles them, exactly as before.

#[cfg(any(target_os = "android", test))]
pub mod audio_decoder;
#[cfg(test)]
mod core_compat_tests;
pub mod fault_injection;
pub use tenlux_mediacodec::audio_pcm;
pub use tenlux_mediacodec::ffi;
pub use tenlux_mediacodec::video_config;
#[cfg(any(target_os = "android", test))]
pub mod video_decoder;
#[cfg(target_os = "android")]
pub use tenlux_mediacodec::ffi::decoder_is_available;
pub use tenlux_mediacodec::video_pixels;

use libmedia_rust::codec_id::CodecID;
use libmedia_rust::decoder_error::{DecoderError, DecoderErrorCategory};

fn engine_category(category: tenlux_mediacodec::ErrorCategory) -> DecoderErrorCategory {
    use tenlux_mediacodec::ErrorCategory;
    match category {
        ErrorCategory::Unknown => DecoderErrorCategory::Unknown,
        ErrorCategory::NeedsMoreInput => DecoderErrorCategory::NeedsMoreInput,
        ErrorCategory::TryAgain => DecoderErrorCategory::TryAgain,
        ErrorCategory::EndOfStream => DecoderErrorCategory::EndOfStream,
        ErrorCategory::Memory => DecoderErrorCategory::Memory,
        ErrorCategory::Corrupted => DecoderErrorCategory::Corrupted,
        ErrorCategory::Invalid => DecoderErrorCategory::Invalid,
        ErrorCategory::NotImplemented => DecoderErrorCategory::NotImplemented,
        ErrorCategory::NeedsResubmission => DecoderErrorCategory::NeedsResubmission,
    }
}

/// Converts a standalone-core error into the engine's error type at the adapter boundary. The category is kept
/// one-to-one, so the registry's blacklist/fallback classification sees the same class of failure as before.
pub fn into_decoder_error(error: tenlux_mediacodec::MediaCodecError) -> DecoderError {
    DecoderError::with_description(engine_category(error.category()), error.to_string())
}

// The MIME strings are the standalone core's constants, so the adapter's capability probes and the core's own
// `decoder_is_available` calls always name the same decoder.
pub const MIME_AVC: &str = tenlux_mediacodec::MIME_AVC;
pub const MIME_HEVC: &str = tenlux_mediacodec::MIME_HEVC;
pub const MIME_VP9: &str = tenlux_mediacodec::MIME_VP9;
pub const MIME_AAC: &str = tenlux_mediacodec::MIME_AAC;

/// Phase A keeps the codec surface at the four codecs the engine routed to MediaCodec before the core swap:
/// H.264, H.265, VP9 and AAC. Every other `CodecID` stays on FFmpeg; adding formats is a separate change.
pub fn video_mime_for_codec(codec_id: CodecID) -> Option<&'static str> {
    match codec_id {
        CodecID::H264 => Some(MIME_AVC),
        CodecID::H265 => Some(MIME_HEVC),
        CodecID::VP9 => Some(MIME_VP9),
        _ => None,
    }
}

pub fn audio_mime_for_codec(codec_id: CodecID) -> Option<&'static str> {
    match codec_id {
        CodecID::AAC => Some(MIME_AAC),
        _ => None,
    }
}
