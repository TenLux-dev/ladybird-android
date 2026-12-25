/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! Debug-build fault injection for the MediaCodec decoders, used to exercise the producer's decoder fallback and
//! blacklist on a device.
//!
//! A debug build reads the first recognized line of a flag file in the app's external files directory, next to
//! `ffmpeg-first.flag`:
//!
//!     /storage/emulated/0/Android/data/tech.tenlux.ladybird/files/mediacodec-fault-injection.flag
//!
//! The line selects the failure point: `video-receive`, `video-output`, `audio-receive` or `audio-output`. The selected
//! point fails
//! once per process with `DecoderErrorCategory::Unknown`, for H.264 video or AAC audio. Release builds and builds
//! for other platforms compile the injection out and never fail.

use libmedia_rust::codec_id::CodecID;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum FaultInjectionPoint {
    VideoReceiveCodedData,
    VideoTakeNextOutput,
    AudioReceiveCodedData,
    AudioWriteNextBlock,
}

#[cfg(all(target_os = "android", debug_assertions))]
impl FaultInjectionPoint {
    fn index(self) -> usize {
        match self {
            Self::VideoReceiveCodedData => 0,
            Self::VideoTakeNextOutput => 1,
            Self::AudioReceiveCodedData => 2,
            Self::AudioWriteNextBlock => 3,
        }
    }
}

// The first recognized line of the flag file, ignoring blank and unknown lines.
pub fn parse_fault_injection_point(contents: &str) -> Option<FaultInjectionPoint> {
    for line in contents.lines() {
        match line.trim() {
            "video-receive" => return Some(FaultInjectionPoint::VideoReceiveCodedData),
            "video-output" => return Some(FaultInjectionPoint::VideoTakeNextOutput),
            "audio-receive" => return Some(FaultInjectionPoint::AudioReceiveCodedData),
            "audio-output" => return Some(FaultInjectionPoint::AudioWriteNextBlock),
            _ => {}
        }
    }
    None
}

#[cfg(all(target_os = "android", debug_assertions))]
mod enabled {
    use super::*;
    use std::sync::OnceLock;
    use std::sync::atomic::{AtomicBool, Ordering};

    // The same directory as ffmpeg-first.flag: the app's external files directory, readable by MediaServer.
    const FAULT_INJECTION_FLAG_PATH: &str =
        "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/mediacodec-fault-injection.flag";

    fn configured_point() -> Option<FaultInjectionPoint> {
        static CONFIGURED_POINT: OnceLock<Option<FaultInjectionPoint>> = OnceLock::new();
        *CONFIGURED_POINT.get_or_init(|| {
            let contents = std::fs::read_to_string(FAULT_INJECTION_FLAG_PATH).ok()?;
            parse_fault_injection_point(&contents)
        })
    }

    pub fn consume_fault(point: FaultInjectionPoint, codec_id: CodecID) -> bool {
        static FIRED: [AtomicBool; 4] = [
            AtomicBool::new(false),
            AtomicBool::new(false),
            AtomicBool::new(false),
            AtomicBool::new(false),
        ];
        if configured_point() != Some(point) {
            return false;
        }
        // The documented scenarios inject into H.264 video and AAC audio only.
        let codec_matches = match point {
            FaultInjectionPoint::VideoReceiveCodedData | FaultInjectionPoint::VideoTakeNextOutput => {
                codec_id == CodecID::H264
            }
            FaultInjectionPoint::AudioReceiveCodedData | FaultInjectionPoint::AudioWriteNextBlock => {
                codec_id == CodecID::AAC
            }
        };
        if !codec_matches || FIRED[point.index()].swap(true, Ordering::SeqCst) {
            return false;
        }
        ak::warnln!(
            "MediaCodec fault injection: failing {point:?} once for codec {} (debug build)",
            codec_id
        );
        true
    }
}

#[cfg(not(all(target_os = "android", debug_assertions)))]
mod enabled {
    use super::*;

    pub fn consume_fault(_: FaultInjectionPoint, _: CodecID) -> bool {
        false
    }
}

pub fn consume_fault(point: FaultInjectionPoint, codec_id: CodecID) -> bool {
    // Host tests arm the same rules per thread, so the adapter's fault hooks (VideoReceiveCodedData,
    // VideoTakeNextOutput, AudioReceiveCodedData, AudioWriteNextBlock) are covered by `cargo test` without a
    // device. This has no effect on Android and is compiled out of every non-test build.
    #[cfg(all(test, not(target_os = "android")))]
    if host_tests::consume_armed_fault(point, codec_id) {
        return true;
    }
    enabled::consume_fault(point, codec_id)
}

/// Host-test-only arming for [`consume_fault`]. It applies the same one-shot, codec-matched rules as the debug
/// build does on Android, but for the current thread only, so parallel tests cannot see each other's arming.
#[cfg(all(test, not(target_os = "android")))]
pub(crate) mod host_tests {
    use super::*;
    use std::cell::Cell;

    thread_local! {
        static ARMED: Cell<Option<FaultInjectionPoint>> = const { Cell::new(None) };
        static FIRED: Cell<bool> = const { Cell::new(false) };
    }

    /// Arms `point` for the current thread until the returned guard is dropped. Only the documented codecs match:
    /// H.264 for the video points and AAC for the audio points.
    pub(crate) fn arm(point: FaultInjectionPoint) -> DisarmOnDrop {
        ARMED.with(|armed| armed.set(Some(point)));
        FIRED.with(|fired| fired.set(false));
        DisarmOnDrop
    }

    pub(crate) struct DisarmOnDrop;

    impl Drop for DisarmOnDrop {
        fn drop(&mut self) {
            ARMED.with(|armed| armed.set(None));
            FIRED.with(|fired| fired.set(false));
        }
    }

    pub(crate) fn consume_armed_fault(point: FaultInjectionPoint, codec_id: CodecID) -> bool {
        let Some(armed) = ARMED.with(Cell::get) else {
            return false;
        };
        if armed != point {
            return false;
        }
        let codec_matches = match point {
            FaultInjectionPoint::VideoReceiveCodedData | FaultInjectionPoint::VideoTakeNextOutput => {
                codec_id == CodecID::H264
            }
            FaultInjectionPoint::AudioReceiveCodedData | FaultInjectionPoint::AudioWriteNextBlock => {
                codec_id == CodecID::AAC
            }
        };
        if !codec_matches || FIRED.with(|fired| fired.replace(true)) {
            return false;
        }
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_first_recognized_line_of_the_flag_file_selects_the_failure_point() {
        assert_eq!(parse_fault_injection_point(""), None);
        assert_eq!(parse_fault_injection_point("unknown\n\n  \n"), None);
        assert_eq!(
            parse_fault_injection_point("video-receive"),
            Some(FaultInjectionPoint::VideoReceiveCodedData)
        );
        assert_eq!(
            parse_fault_injection_point(" ignored\n video-output \n"),
            Some(FaultInjectionPoint::VideoTakeNextOutput)
        );
        assert_eq!(
            parse_fault_injection_point("audio-receive\nvideo-receive\n"),
            Some(FaultInjectionPoint::AudioReceiveCodedData)
        );
        assert_eq!(
            parse_fault_injection_point("audio-output"),
            Some(FaultInjectionPoint::AudioWriteNextBlock)
        );
    }

    #[test]
    fn no_fault_is_injected_on_the_host_or_without_debug_assertions() {
        assert!(!consume_fault(
            FaultInjectionPoint::VideoReceiveCodedData,
            CodecID::H264
        ));
        assert!(!consume_fault(FaultInjectionPoint::VideoTakeNextOutput, CodecID::H264));
        assert!(!consume_fault(FaultInjectionPoint::AudioReceiveCodedData, CodecID::AAC));
        assert!(!consume_fault(FaultInjectionPoint::AudioWriteNextBlock, CodecID::AAC));
    }

    // The host arming mirrors the debug-build rules; the adapter tests in video_adapter_tests.rs and
    // audio_adapter_tests.rs use it to exercise the real hooks at each injection point.
    #[test]
    fn an_armed_host_fault_fires_once_only_at_its_point_and_only_for_its_codec() {
        use super::host_tests::arm;
        let _guard = arm(FaultInjectionPoint::AudioWriteNextBlock);
        assert!(!consume_fault(FaultInjectionPoint::AudioWriteNextBlock, CodecID::H265));
        assert!(!consume_fault(FaultInjectionPoint::AudioReceiveCodedData, CodecID::AAC));
        assert!(consume_fault(FaultInjectionPoint::AudioWriteNextBlock, CodecID::AAC));
        assert!(!consume_fault(FaultInjectionPoint::AudioWriteNextBlock, CodecID::AAC));

        let _video_guard = arm(FaultInjectionPoint::VideoTakeNextOutput);
        assert!(!consume_fault(FaultInjectionPoint::VideoTakeNextOutput, CodecID::H265));
        assert!(consume_fault(FaultInjectionPoint::VideoTakeNextOutput, CodecID::H264));
        assert!(!consume_fault(FaultInjectionPoint::VideoTakeNextOutput, CodecID::H264));
    }

    #[test]
    fn disarming_a_host_fault_makes_it_inert_again() {
        {
            let _guard = super::host_tests::arm(FaultInjectionPoint::VideoReceiveCodedData);
            assert!(consume_fault(FaultInjectionPoint::VideoReceiveCodedData, CodecID::H264));
        }
        assert!(!consume_fault(
            FaultInjectionPoint::VideoReceiveCodedData,
            CodecID::H264
        ));
    }
}
