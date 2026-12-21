/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#[cfg(not(target_os = "android"))]
use crate::decoders::alpha_video_decoders::alpha_video_decoders;
#[cfg(not(target_os = "android"))]
use crate::decoders::decoder_registrations;
#[cfg(target_os = "android")]
use crate::decoders::decoder_registrations::{ffmpeg_audio_decoders, media_codec_audio_decoders};
use crate::decoders::raw_yuv_video_decoder::RawYUVVideoDecoder;
use crate::decoders::registry::{install_audio_decoders, install_video_decoders};
use crate::remote_video_decoder::RemoteVideoDecoder;
use libmedia_rust::video_decoder_registry::{DelegatedVideoDecoderSet, VideoDecoderRegistration, VideoDecoderSet};
use libmediadecoders_rust::decoder_registrations::ffmpeg_video_decoders;
#[cfg(target_os = "android")]
use libmediadecoders_rust::decoder_registrations::media_codec_video_decoders;
#[cfg(not(target_os = "android"))]
use libmediadecoders_rust::decoder_registrations::platform_software_video_decoders;

// The decoders hosted by the VideoDecoderServer, reached through RemoteVideoDecoder.
pub fn remote_video_decoders() -> DelegatedVideoDecoderSet {
    DelegatedVideoDecoderSet {
        capabilities: RemoteVideoDecoder::capabilities,
        create: RemoteVideoDecoder::try_create,
    }
}

// Decoders of uncompressed video, which only copy it.
pub fn raw_video_decoders() -> &'static [VideoDecoderRegistration] {
    static DECODERS: [VideoDecoderRegistration; 1] = [VideoDecoderRegistration::Functions {
        capabilities: RawYUVVideoDecoder::capabilities,
        create: RawYUVVideoDecoder::create,
    }];
    &DECODERS
}

#[cfg(target_os = "android")]
fn android_ffmpeg_first_flag_exists() -> bool {
    // The flag is written by the app into its external files directory; it is read once when MediaServer starts.
    std::path::Path::new("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/ffmpeg-first.flag").exists()
}

// Installs the decoders that the MediaServer uses, in priority order.
pub fn install_media_server_decoders() {
    // Android hosts MediaCodec locally in MediaServer: there is no VideoDecoderServer to delegate remote decoders
    // to, and raw/alpha wrappers are not installed in the first version either. The flag selects MediaCodec-first
    // (default) or the FFmpeg-first rollback order.
    #[cfg(target_os = "android")]
    {
        let ffmpeg_first = android_ffmpeg_first_flag_exists();
        let video_sets = if ffmpeg_first {
            vec![
                VideoDecoderSet::Registrations(ffmpeg_video_decoders()),
                VideoDecoderSet::Registrations(media_codec_video_decoders()),
            ]
        } else {
            vec![
                VideoDecoderSet::Registrations(media_codec_video_decoders()),
                VideoDecoderSet::Registrations(ffmpeg_video_decoders()),
            ]
        };
        install_video_decoders(video_sets);
        let audio_sets = if ffmpeg_first {
            vec![ffmpeg_audio_decoders(), media_codec_audio_decoders()]
        } else {
            vec![media_codec_audio_decoders(), ffmpeg_audio_decoders()]
        };
        install_audio_decoders(audio_sets);
        let order = if ffmpeg_first {
            "ffmpeg-first"
        } else {
            "MediaCodec-first"
        };
        ak::warnln!("MediaServer: decoder order video={order} audio={order}");
    }

    #[cfg(not(target_os = "android"))]
    {
        install_video_decoders(vec![
            VideoDecoderSet::Registrations(raw_video_decoders()),
            VideoDecoderSet::Wrapping(alpha_video_decoders()),
            VideoDecoderSet::Delegated(remote_video_decoders()),
            VideoDecoderSet::Registrations(platform_software_video_decoders()),
            VideoDecoderSet::Registrations(ffmpeg_video_decoders()),
        ]);
        install_audio_decoders(vec![decoder_registrations::audio_decoders()]);
    }
}

#[cfg(all(test, cpp_media_libraries))]
mod tests;
