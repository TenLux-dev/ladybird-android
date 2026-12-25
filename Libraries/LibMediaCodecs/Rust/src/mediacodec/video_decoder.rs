/*
 * Copyright (c) 2026-present, TenLux.
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! Ladybird adapter over the standalone `tenlux-mediacodec` video decoder core.
//!
//! The crate owns the NDK codec, configuration parsing, NAL splitting, layout conversion and synchronous buffer
//! lifetime. This adapter keeps only engine-specific behavior: capability checks over `ParsedCodec`, the engine
//! frame pool, bitstream metadata/color tracking, `DecodeIntent` (including reference-only frames) and fault
//! injection.
//!
//! `VideoCore`/`VideoCoreFrame` name the slice of the core this adapter drives. Production uses the crate's
//! `VideoDecoder` directly (the default type parameter); the host adapter tests substitute a scripted core to
//! exercise the mapping, frame-pool, flush/EOS/reconfigure and error paths without a device.

use crate::ffi::VideoFramePool;
use crate::mediacodec::fault_injection::{FaultInjectionPoint, consume_fault};
use crate::mediacodec::video_mime_for_codec;
use ak::time::Duration;
use libmedia_rust::codec_id::{CodecID, codec_id_to_string};
use libmedia_rust::codec_parameters::ParsedCodec;
use libmedia_rust::codecs::h264;
use libmedia_rust::codecs::h265;
use libmedia_rust::codecs::video_bitstream_metadata_tracker::VideoBitstreamMetadataTracker;
use libmedia_rust::coded_frame::CodedFrame;
use libmedia_rust::color::color_metadata::ColorMetadata;
use libmedia_rust::decoder_capabilities::DecoderCapabilities;
use libmedia_rust::decoder_error::{DecoderError, DecoderErrorCategory, DecoderErrorOr};
use libmedia_rust::gfx::Size;
use libmedia_rust::subsampling::Subsampling;
use libmedia_rust::video_decoder::{DecodeCompletedCallback, DecodeIntent, StorageFreedCallback, VideoDecoder};
use libmedia_rust::video_frame::VideoFrame;
use libmedia_rust::video_frame_metadata::frame_plane_layout;
use std::collections::VecDeque;
use std::sync::Arc;
use tenlux_mediacodec::{
    DecodedVideoFrame, QueueOutcome, VideoCodec, VideoDecoder as CoreVideoDecoder, decoder_is_available,
};

pub const MEDIA_CODEC_DECODER_NAME: &str = tenlux_mediacodec::video_decoder::MEDIA_CODEC_DECODER_NAME;

/// The part of the standalone video decoder core that the adapter drives. Implemented by the crate's
/// `VideoDecoder`; the host adapter tests implement it with a scripted decoder.
pub trait VideoCore: Send {
    type Frame: VideoCoreFrame + Send;

    /// Applies a new container configuration record. `Ok(true)` means the core rebuilt its codec and dropped its
    /// queued frames and timestamps.
    fn reconfigure(&mut self, initialization_data: &[u8]) -> tenlux_mediacodec::Result<bool>;
    /// Queues one access unit. `QueueOutcome::Reconfigured` means complete in-band parameter sets changed the
    /// configuration and the core rebuilt its codec.
    fn queue_frame_with_outcome(
        &mut self,
        data: &[u8],
        pts_us: i64,
        keyframe: bool,
    ) -> tenlux_mediacodec::Result<QueueOutcome>;
    /// Drains every decoded frame that is ready, in output order.
    fn drain(&mut self) -> tenlux_mediacodec::Result<Vec<Self::Frame>>;
    fn signal_end_of_stream(&mut self);
    fn flush(&mut self) -> tenlux_mediacodec::Result<()>;
    fn is_drained(&self) -> bool;
}

/// One decoded frame owned by the core: packed I420 in `frame_plane_layout` order plus its presentation time.
pub trait VideoCoreFrame {
    fn data(&self) -> &[u8];
    fn width(&self) -> u32;
    fn height(&self) -> u32;
    fn pts_us(&self) -> i64;
}

impl VideoCore for CoreVideoDecoder {
    type Frame = DecodedVideoFrame;

    fn reconfigure(&mut self, initialization_data: &[u8]) -> tenlux_mediacodec::Result<bool> {
        CoreVideoDecoder::reconfigure(self, initialization_data)
    }

    fn queue_frame_with_outcome(
        &mut self,
        data: &[u8],
        pts_us: i64,
        keyframe: bool,
    ) -> tenlux_mediacodec::Result<QueueOutcome> {
        CoreVideoDecoder::queue_frame_with_outcome(self, data, pts_us, keyframe)
    }

    fn drain(&mut self) -> tenlux_mediacodec::Result<Vec<Self::Frame>> {
        CoreVideoDecoder::drain(self)
    }

    fn signal_end_of_stream(&mut self) {
        CoreVideoDecoder::signal_end_of_stream(self);
    }

    fn flush(&mut self) -> tenlux_mediacodec::Result<()> {
        CoreVideoDecoder::flush(self)
    }

    fn is_drained(&self) -> bool {
        CoreVideoDecoder::is_drained(self)
    }
}

impl VideoCoreFrame for DecodedVideoFrame {
    fn data(&self) -> &[u8] {
        DecodedVideoFrame::data(self)
    }

    fn width(&self) -> u32 {
        DecodedVideoFrame::width(self)
    }

    fn height(&self) -> u32 {
        DecodedVideoFrame::height(self)
    }

    fn pts_us(&self) -> i64 {
        DecodedVideoFrame::pts_us(self)
    }
}

struct SubmittedFrame {
    timestamp: Duration,
    duration: Duration,
    intent: DecodeIntent,
    color_metadata: ColorMetadata,
}

struct PendingFrame<F> {
    // Owned by the core, packed I420 in the `frame_plane_layout` order of `size`.
    frame: F,
    size: Size<u32>,
    timestamp: Duration,
    duration: Duration,
    color_metadata: ColorMetadata,
}

/// The video decoder hosted locally in MediaServer on Android.
pub struct MediaCodecVideoDecoder<C: VideoCore = CoreVideoDecoder> {
    decoder: C,
    codec_id: CodecID,
    name: String,
    frame_pool: VideoFramePool,
    tracker: VideoBitstreamMetadataTracker,
    submitted_frames: VecDeque<SubmittedFrame>,
    pending_frames: VecDeque<PendingFrame<C::Frame>>,
}

fn core_codec(codec_id: CodecID) -> Option<VideoCodec> {
    match codec_id {
        CodecID::H264 => Some(VideoCodec::H264),
        CodecID::H265 => Some(VideoCodec::H265),
        CodecID::VP9 => Some(VideoCodec::Vp9),
        _ => None,
    }
}

impl MediaCodecVideoDecoder<CoreVideoDecoder> {
    pub fn capabilities(codec: &ParsedCodec) -> Option<DecoderCapabilities> {
        Self::capabilities_with_probe(codec, decoder_is_available)
    }

    /// The same decision as `capabilities`, with the platform availability probe supplied by the caller so the
    /// host tests can exercise the MIME, profile and availability gating without an NDK.
    pub fn capabilities_with_probe(
        codec: &ParsedCodec,
        mut is_available: impl FnMut(&str) -> bool,
    ) -> Option<DecoderCapabilities> {
        let mime = video_mime_for_codec(codec.codec_id())?;
        if !supports_8_bit_4_2_0(codec) {
            return None;
        }
        if !is_available(mime) {
            return None;
        }
        Some(DecoderCapabilities {
            smooth: true,
            power_efficient: true,
        })
    }

    fn try_create_decoder(codec_id: CodecID, codec_initialization_data: &[u8]) -> DecoderErrorOr<Self> {
        Self::try_create_decoder_with(codec_id, codec_initialization_data, |codec, tracker_configuration| {
            CoreVideoDecoder::new(codec, tracker_configuration)
        })
    }

    pub fn try_create(codec_id: CodecID, codec_initialization_data: &[u8]) -> DecoderErrorOr<Box<dyn VideoDecoder>> {
        Ok(Box::new(Self::try_create_decoder(codec_id, codec_initialization_data)?))
    }
}

impl<C: VideoCore> MediaCodecVideoDecoder<C> {
    /// Configures a decoder around `create_core`. `try_create_decoder` passes the crate's real `VideoDecoder`; the
    /// host tests pass a scripted core through this same path, so the codec mapping, the tracker configuration
    /// (VP9 starts without one) and the frame-pool creation are covered without a device.
    fn try_create_decoder_with(
        codec_id: CodecID,
        codec_initialization_data: &[u8],
        create_core: impl FnOnce(VideoCodec, &[u8]) -> tenlux_mediacodec::Result<C>,
    ) -> DecoderErrorOr<Self> {
        let Some(core_codec) = core_codec(codec_id) else {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::NotImplemented,
                format!(
                    "MediaCodec video decoder does not support codec {}",
                    codec_id_to_string(codec_id)
                ),
            ));
        };
        let frame_pool = VideoFramePool::create().map_err(|error| {
            DecoderError::with_description(
                DecoderErrorCategory::Memory,
                format!("Failed to create a video frame pool: {error}"),
            )
        })?;
        let tracker_configuration: &[u8] = if codec_id == CodecID::VP9 {
            &[]
        } else {
            codec_initialization_data
        };
        let decoder = create_core(core_codec, tracker_configuration).map_err(crate::mediacodec::into_decoder_error)?;
        let tracker = VideoBitstreamMetadataTracker::new(codec_id, tracker_configuration);
        Ok(Self {
            decoder,
            codec_id,
            name: MEDIA_CODEC_DECODER_NAME.to_owned(),
            frame_pool,
            tracker,
            submitted_frames: VecDeque::new(),
            pending_frames: VecDeque::new(),
        })
    }

    fn collect_core_outputs(&mut self) -> DecoderErrorOr<usize> {
        let frames = self.decoder.drain().map_err(crate::mediacodec::into_decoder_error)?;
        let count = frames.len();
        for frame in frames {
            let output_timestamp = Duration::from_microseconds(frame.pts_us());
            let submitted = take_submitted_frame(&mut self.submitted_frames, output_timestamp);
            let (timestamp, duration, intent, color_metadata) = match submitted {
                Some(frame) => (frame.timestamp, frame.duration, frame.intent, frame.color_metadata),
                None => (
                    output_timestamp,
                    Duration::zero(),
                    DecodeIntent::Output,
                    ColorMetadata::default(),
                ),
            };
            if intent == DecodeIntent::Reference {
                continue;
            }
            let size = Size::<u32>::new(frame.width(), frame.height());
            self.pending_frames.push_back(PendingFrame {
                frame,
                size,
                timestamp,
                duration,
                color_metadata,
            });
        }
        Ok(count)
    }

    fn reset_adapter_stream_state(&mut self) {
        self.submitted_frames.clear();
        self.pending_frames.clear();
    }
}

fn timestamp_to_microseconds(timestamp: Duration) -> i64 {
    timestamp.to_microseconds()
}

fn take_submitted_frame(submitted: &mut VecDeque<SubmittedFrame>, timestamp: Duration) -> Option<SubmittedFrame> {
    if let Some(index) = submitted.iter().position(|frame| frame.timestamp == timestamp) {
        let result = submitted.remove(index);
        for _ in 0..index {
            let _ = submitted.pop_front();
        }
        result
    } else {
        // If the codec changed the PTS, pair the output with the oldest access unit that has not produced a frame.
        submitted.pop_front()
    }
}

fn supports_8_bit_4_2_0(codec: &ParsedCodec) -> bool {
    match codec.codec_id() {
        CodecID::H264 => match codec.h264_parameters() {
            Some(parameters) => matches!(
                parameters.profile(),
                Some(h264::Profile::Baseline | h264::Profile::Main | h264::Profile::Extended | h264::Profile::High)
            ),
            None => true,
        },
        CodecID::H265 => match codec.h265_parameters() {
            Some(parameters) => parameters.profile() == Some(h265::Profile::Main),
            None => true,
        },
        CodecID::VP9 => match codec.vp9_parameters() {
            Some(parameters) => {
                parameters.bit_depth == 8 && parameters.color_parameters.subsampling == Subsampling::yuv420()
            }
            None => true,
        },
        _ => false,
    }
}

impl<C: VideoCore> VideoDecoder for MediaCodecVideoDecoder<C> {
    fn set_storage_freed_callback(&mut self, callback: Option<StorageFreedCallback>) {
        self.frame_pool.set_slot_freed_callback(callback);
    }

    fn set_decode_completed_callback(&mut self, _: Option<DecodeCompletedCallback>) {
        // Synchronous MediaCodec decodes complete by the time receive_coded_data or take_next_output returns.
    }

    fn has_any_decode_in_progress(&self) -> bool {
        false
    }

    fn receive_coded_data(&mut self, coded_frame: &CodedFrame, intent: DecodeIntent) -> DecoderErrorOr<()> {
        if consume_fault(FaultInjectionPoint::VideoReceiveCodedData, self.codec_id) {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::Unknown,
                "Injected MediaCodec video receive failure (debug fault injection)",
            ));
        }
        if coded_frame.codec_id() != self.codec_id {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::Invalid,
                "Coded frame codec does not match the MediaCodec decoder",
            ));
        }

        // A new H.264/H.265 configuration record carries new parameter sets (possibly a new resolution). The core
        // codec rebuilds and clears its state only when the decoding configuration actually changed; mirror that
        // reset in the adapter's metadata/pending frames.
        if self.codec_id != CodecID::VP9
            && let Some(new_configuration) = coded_frame.new_codec_configuration()
            && !new_configuration.is_empty()
            && self
                .decoder
                .reconfigure(new_configuration)
                .map_err(crate::mediacodec::into_decoder_error)?
        {
            self.tracker = VideoBitstreamMetadataTracker::new(self.codec_id, new_configuration);
            self.reset_adapter_stream_state();
        }

        let presentation_time_us = timestamp_to_microseconds(coded_frame.presentation_timestamp());
        let outcome = self
            .decoder
            .queue_frame_with_outcome(coded_frame.data(), presentation_time_us, coded_frame.is_keyframe())
            .map_err(crate::mediacodec::into_decoder_error)?;
        if outcome == QueueOutcome::Reconfigured {
            // An in-band SPS/PPS changed the configuration. The core has already rebuilt its codec and cleared its
            // timestamps/frames; forget the matching adapter metadata and start tracking the new stream.
            self.tracker = VideoBitstreamMetadataTracker::new(self.codec_id, &[]);
            self.reset_adapter_stream_state();
        }
        let color_metadata = *self.tracker.apply_coded_frame(coded_frame);
        self.submitted_frames.push_back(SubmittedFrame {
            timestamp: coded_frame.presentation_timestamp(),
            duration: coded_frame.duration(),
            intent,
            color_metadata,
        });
        Ok(())
    }

    fn signal_end_of_stream(&mut self) {
        self.decoder.signal_end_of_stream();
    }

    fn take_next_output(
        &mut self,
        container_color_metadata: &ColorMetadata,
        _target: Option<Duration>,
    ) -> DecoderErrorOr<Arc<VideoFrame>> {
        if consume_fault(FaultInjectionPoint::VideoTakeNextOutput, self.codec_id) {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::Unknown,
                "Injected MediaCodec video output failure (debug fault injection)",
            ));
        }
        loop {
            if let Some(pending) = self.pending_frames.front() {
                let size = pending.size;
                let plane_layout =
                    frame_plane_layout(size.to_type(), 8, Subsampling::yuv420(), false).map_err(|error| {
                        DecoderError::with_description(
                            DecoderErrorCategory::Invalid,
                            format!("Failed to compute video frame plane layout: {error}"),
                        )
                    })?;
                let Some(mut slot) = self.frame_pool.try_acquire(plane_layout.total_byte_count) else {
                    return Err(DecoderError::with_description(
                        DecoderErrorCategory::TryAgain,
                        "Every video frame slot is held elsewhere",
                    ));
                };
                if slot.size() < pending.frame.data().len() {
                    return Err(DecoderError::with_description(
                        DecoderErrorCategory::Memory,
                        "Video frame format does not fit its buffer",
                    ));
                }
                // The core's owned packed I420 is copied once into the pool slot the frame hands to the
                // compositor. This is the one extra full-frame copy compared with the old in-tree core, which
                // wrote straight into the slot; the adapter itself adds no further copies.
                slot.copy_from(0, pending.frame.data());
                let pending = self
                    .pending_frames
                    .pop_front()
                    .expect("the pending frame was borrowed above");
                let mut color_metadata = *container_color_metadata;
                color_metadata.adopt_specified_values(&pending.color_metadata);
                let frame = VideoFrame::new(
                    pending.timestamp,
                    pending.duration,
                    pending.size,
                    8,
                    Subsampling::yuv420(),
                    color_metadata,
                    slot.storage,
                    None,
                );
                return Ok(Arc::new(frame));
            }

            self.collect_core_outputs()?;
            if !self.pending_frames.is_empty() {
                continue;
            }
            if self.decoder.is_drained() {
                return Err(DecoderError::with_description(
                    DecoderErrorCategory::EndOfStream,
                    "MediaCodec video decoder reached end of stream",
                ));
            }
            return Err(DecoderError::with_description(
                DecoderErrorCategory::NeedsMoreInput,
                "MediaCodec video decoder has no output available, send more input",
            ));
        }
    }

    fn flush(&mut self) {
        // The trait cannot return a status. Call the core (which does propagate it) and log failures instead of
        // silently discarding them, then forget adapter-side state just as the original backend did.
        if let Err(error) = self.decoder.flush() {
            ak::warnln!("MediaCodecVideoDecoder: flush failed: {error}");
        }
        self.reset_adapter_stream_state();
        self.tracker.forget_stream();
    }

    fn name(&self) -> String {
        self.name.clone()
    }
}

impl<C: VideoCore> Drop for MediaCodecVideoDecoder<C> {
    fn drop(&mut self) {
        self.frame_pool.shed_storage();
    }
}

#[cfg(test)]
#[path = "video_adapter_tests.rs"]
mod tests;
