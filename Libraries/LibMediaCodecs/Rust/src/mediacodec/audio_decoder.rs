/*
 * Copyright (c) 2026-present, TenLux.
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! Ladybird adapter over the standalone `tenlux-mediacodec` AAC decoder core.
//!
//! The crate owns the NDK codec, AudioSpecificConfig parsing, float-to-16-bit fallback, PCM buffering/timeline
//! and mid-stream codec rebuild. This adapter only maps engine types: `SampleSpecification`/`ChannelMap`,
//! `AudioBlock`, `CodedFrame`, capability checks and the debug fault-injection hooks.
//!
//! `AudioCore`/`AudioCoreBlock` name the slice of the core this adapter drives. Production uses the crate's
//! `AacDecoder`/`PcmBlock` directly (the default type parameters); the host adapter tests substitute a scripted
//! core to exercise the configure/queue/drain/flush/EOS/reconfigure and fallback bookkeeping without a device.

use crate::mediacodec::fault_injection::{FaultInjectionPoint, consume_fault};
use crate::mediacodec::{MIME_AAC, audio_mime_for_codec};
use ak::time::Duration;
use libaudio_rust::channel_map::ChannelMap;
use libaudio_rust::sample_specification::SampleSpecification;
use libmedia_rust::audio_block::AudioBlock;
use libmedia_rust::audio_decoder::AudioDecoder;
use libmedia_rust::codec_id::CodecID;
use libmedia_rust::codec_parameters::ParsedCodec;
use libmedia_rust::codecs::aac;
use libmedia_rust::coded_frame::CodedFrame;
use libmedia_rust::decoder_capabilities::DecoderCapabilities;
use libmedia_rust::decoder_error::{DecoderError, DecoderErrorCategory, DecoderErrorOr};
use libmedia_rust::limits::MAX_CODEC_CONFIGURATION_SIZE;
use std::collections::VecDeque;
use tenlux_mediacodec::{AacDecoder, PcmBlock, decoder_is_available};

pub const MEDIA_CODEC_DECODER_NAME: &str = tenlux_mediacodec::audio_decoder::MEDIA_CODEC_DECODER_NAME;

/// The part of the standalone audio decoder core that the adapter drives. Implemented by the crate's
/// `AacDecoder`; the host adapter tests implement it with a scripted decoder.
pub trait AudioCore: Send {
    type Block: AudioCoreBlock + Send;

    /// Applies a new AudioSpecificConfig. The core rebuilds its codec and discards queued PCM/timestamps.
    fn reconfigure(&mut self, audio_specific_config: &[u8]) -> tenlux_mediacodec::Result<()>;
    /// Queues one coded AAC access unit with its presentation time.
    fn queue(&mut self, data: &[u8], pts_us: i64) -> tenlux_mediacodec::Result<()>;
    /// Drains every decoded PCM block that is ready, in output order.
    fn drain(&mut self) -> tenlux_mediacodec::Result<Vec<Self::Block>>;
    fn signal_end_of_stream(&mut self);
    fn flush(&mut self) -> tenlux_mediacodec::Result<()>;
    fn is_drained(&self) -> bool;
}

/// One decoded PCM block owned by the core: planar float samples for a single sample rate and channel count.
pub trait AudioCoreBlock {
    fn sample_rate(&self) -> u32;
    fn channel_count(&self) -> usize;
    fn frame_count(&self) -> usize;
    fn timestamp_us(&self) -> i64;
    fn channel(&self, index: usize) -> Option<&[f32]>;
}

impl AudioCore for AacDecoder {
    type Block = PcmBlock;

    fn reconfigure(&mut self, audio_specific_config: &[u8]) -> tenlux_mediacodec::Result<()> {
        AacDecoder::reconfigure(self, audio_specific_config)
    }

    fn queue(&mut self, data: &[u8], pts_us: i64) -> tenlux_mediacodec::Result<()> {
        AacDecoder::queue(self, data, pts_us)
    }

    fn drain(&mut self) -> tenlux_mediacodec::Result<Vec<Self::Block>> {
        AacDecoder::drain(self)
    }

    fn signal_end_of_stream(&mut self) {
        AacDecoder::signal_end_of_stream(self);
    }

    fn flush(&mut self) -> tenlux_mediacodec::Result<()> {
        AacDecoder::flush(self)
    }

    fn is_drained(&self) -> bool {
        AacDecoder::is_drained(self)
    }
}

impl AudioCoreBlock for PcmBlock {
    fn sample_rate(&self) -> u32 {
        PcmBlock::sample_rate(self)
    }

    fn channel_count(&self) -> usize {
        PcmBlock::channel_count(self)
    }

    fn frame_count(&self) -> usize {
        PcmBlock::frame_count(self)
    }

    fn timestamp_us(&self) -> i64 {
        PcmBlock::timestamp_us(self)
    }

    fn channel(&self, index: usize) -> Option<&[f32]> {
        PcmBlock::channel(self, index)
    }
}

/// The AAC decoder hosted locally in MediaServer on Android.
pub struct MediaCodecAudioDecoder<C: AudioCore = AacDecoder> {
    decoder: C,
    codec_id: CodecID,
    name: String,
    container_sample_specification: SampleSpecification,
    codec_specific_data: Vec<u8>,
    pending_blocks: VecDeque<C::Block>,
}

fn invalid(description: &'static str) -> DecoderError {
    DecoderError::with_description(DecoderErrorCategory::Invalid, description)
}

fn channel_map_for_channel_count(channel_count: u8, container_channel_map: &ChannelMap) -> Option<ChannelMap> {
    // The container knows where its channels go when its own channel count agrees. The decoder's channel count can
    // differ from the container's for parametric stereo.
    if container_channel_map.channel_count() == channel_count {
        return Some(*container_channel_map);
    }
    match channel_count {
        1 => Some(ChannelMap::mono()),
        2 => Some(ChannelMap::stereo()),
        6 => Some(ChannelMap::surround_5_1()),
        8 => Some(ChannelMap::surround_7_1()),
        _ => None,
    }
}

fn write_pcm_block<B: AudioCoreBlock>(
    pcm: &B,
    container_sample_specification: &SampleSpecification,
    block: &mut AudioBlock,
) -> DecoderErrorOr<()> {
    let channel_count = pcm.channel_count();
    let Ok(channel_count_u8) = u8::try_from(channel_count) else {
        return Err(DecoderError::with_description(
            DecoderErrorCategory::NotImplemented,
            "MediaCodec decoder produced an unsupported channel count",
        ));
    };
    if channel_count_u8 == 0 || usize::from(channel_count_u8) > ChannelMap::capacity() {
        return Err(DecoderError::with_description(
            DecoderErrorCategory::NotImplemented,
            format!("MediaCodec decoder produced samples with an unsupported channel count of {channel_count}"),
        ));
    }
    let Some(channel_map) =
        channel_map_for_channel_count(channel_count_u8, container_sample_specification.channel_map())
    else {
        return Err(DecoderError::with_description(
            DecoderErrorCategory::NotImplemented,
            format!(
                "MediaCodec decoder produced samples with an unsupported channel layout of {channel_count} channels"
            ),
        ));
    };
    let specification = SampleSpecification::new(pcm.sample_rate(), channel_map);
    if !specification.is_valid() {
        return Err(DecoderError::with_description(
            DecoderErrorCategory::NotImplemented,
            format!(
                "MediaCodec decoder produced samples at {} Hz with an invalid channel layout",
                pcm.sample_rate()
            ),
        ));
    }
    let frame_count = pcm.frame_count();
    if frame_count > AudioBlock::max_frame_count(channel_count) {
        return Err(DecoderError::with_description(
            DecoderErrorCategory::Invalid,
            "MediaCodec decoder produced an audio block larger than the destination",
        ));
    }
    block.initialize_at_media_time(
        specification,
        Duration::from_microseconds(pcm.timestamp_us()),
        frame_count,
    );
    for channel in 0..channel_count {
        let Some(samples) = pcm.channel(channel) else {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::Invalid,
                "MediaCodec decoder block is missing a channel it reported",
            ));
        };
        let destination = block.channel_data_mut(channel);
        if destination.len() != samples.len() {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::Invalid,
                "MediaCodec decoder block layout does not match its sample count",
            ));
        }
        destination.copy_from_slice(samples);
    }
    Ok(())
}

impl MediaCodecAudioDecoder<AacDecoder> {
    pub fn capabilities(codec: &ParsedCodec) -> Option<DecoderCapabilities> {
        Self::capabilities_with_probe(codec, decoder_is_available)
    }

    /// The same decision as `capabilities`, with the platform availability probe supplied by the caller so the
    /// host tests can exercise the codec, object-type and availability gating without an NDK.
    pub fn capabilities_with_probe(
        codec: &ParsedCodec,
        mut is_available: impl FnMut(&str) -> bool,
    ) -> Option<DecoderCapabilities> {
        // Only AAC has a MediaCodec audio decoder in Phase A.
        let mime = audio_mime_for_codec(codec.codec_id())?;
        if mime != MIME_AAC {
            return None;
        }
        // Only the AAC object types the platform decoder handles are claimed; the rest stay on FFmpeg.
        if let Some(parameters) = codec.aac_parameters()
            && parameters.object_type_indication == aac::MPEG4_AUDIO_OBJECT_TYPE_INDICATION
            && let Some(audio_object_type) = parameters.audio_object_type
            && !matches!(
                audio_object_type,
                aac::LOW_COMPLEXITY_AUDIO_OBJECT_TYPE
                    | aac::SPECTRAL_BAND_REPLICATION_AUDIO_OBJECT_TYPE
                    | aac::PARAMETRIC_STEREO_AUDIO_OBJECT_TYPE
            )
        {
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

    fn try_create_decoder(
        codec_id: CodecID,
        sample_specification: &SampleSpecification,
        codec_initialization_data: &[u8],
    ) -> DecoderErrorOr<Self> {
        Self::try_create_decoder_with(
            codec_id,
            sample_specification,
            codec_initialization_data,
            |sample_rate, channel_count, audio_specific_config| {
                AacDecoder::new(sample_rate, channel_count, audio_specific_config)
            },
        )
    }

    pub fn try_create(
        codec_id: CodecID,
        sample_specification: &SampleSpecification,
        codec_initialization_data: &[u8],
    ) -> DecoderErrorOr<Box<dyn AudioDecoder>> {
        Ok(Box::new(Self::try_create_decoder(
            codec_id,
            sample_specification,
            codec_initialization_data,
        )?))
    }
}

impl<C: AudioCore> MediaCodecAudioDecoder<C> {
    /// Configures a decoder around `create_core`. `try_create_decoder` passes the crate's real `AacDecoder`; the
    /// host tests pass a scripted core through this same path, so the codec/AudioSpecificConfig/sample-spec gates
    /// and the adapter's bookkeeping are covered without a device.
    fn try_create_decoder_with(
        codec_id: CodecID,
        sample_specification: &SampleSpecification,
        codec_initialization_data: &[u8],
        create_core: impl FnOnce(u32, u8, &[u8]) -> tenlux_mediacodec::Result<C>,
    ) -> DecoderErrorOr<Self> {
        if codec_id != CodecID::AAC {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::NotImplemented,
                format!("MediaCodec has no audio decoder for codec {codec_id:?}"),
            ));
        }
        if audio_mime_for_codec(codec_id).is_none() {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::NotImplemented,
                "MediaCodec has no AAC decoder",
            ));
        }
        // MediaCodec is given the stream's AudioSpecificConfig and cannot start without one.
        if codec_initialization_data.is_empty() {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::NotImplemented,
                "MediaCodec cannot decode AAC without an AudioSpecificConfig",
            ));
        }
        if codec_initialization_data.len() > MAX_CODEC_CONFIGURATION_SIZE {
            return Err(invalid("Codec configuration is too large for MediaCodec"));
        }
        if !sample_specification.is_valid() {
            return Err(invalid(
                "AAC needs a valid sample specification to be decoded by MediaCodec",
            ));
        }
        let mut codec_specific_data = Vec::new();
        codec_specific_data
            .try_reserve_exact(codec_initialization_data.len())
            .map_err(|_| {
                DecoderError::with_description(
                    DecoderErrorCategory::Memory,
                    "Failed to allocate the AAC AudioSpecificConfig",
                )
            })?;
        codec_specific_data.extend_from_slice(codec_initialization_data);

        let decoder = create_core(
            sample_specification.sample_rate(),
            sample_specification.channel_count(),
            codec_initialization_data,
        )
        .map_err(crate::mediacodec::into_decoder_error)?;
        Ok(Self {
            decoder,
            codec_id,
            name: MEDIA_CODEC_DECODER_NAME.to_owned(),
            container_sample_specification: *sample_specification,
            codec_specific_data,
            pending_blocks: VecDeque::new(),
        })
    }
}

impl<C: AudioCore> AudioDecoder for MediaCodecAudioDecoder<C> {
    fn receive_coded_data(&mut self, coded_frame: &CodedFrame) -> DecoderErrorOr<()> {
        if consume_fault(FaultInjectionPoint::AudioReceiveCodedData, self.codec_id) {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::Unknown,
                "Injected MediaCodec audio receive failure (debug fault injection)",
            ));
        }
        if coded_frame.codec_id() != self.codec_id {
            return Err(invalid("Coded frame codec does not match the MediaCodec decoder"));
        }

        if let Some(configuration) = coded_frame.new_codec_configuration()
            && !configuration.is_empty()
            && configuration != self.codec_specific_data.as_slice()
        {
            // The core rebuilds the codec for the new AudioSpecificConfig and discards queued PCM/timestamps.
            self.decoder
                .reconfigure(configuration)
                .map_err(crate::mediacodec::into_decoder_error)?;
            self.codec_specific_data = configuration.to_vec();
            self.pending_blocks.clear();
        }

        self.decoder
            .queue(
                coded_frame.data(),
                coded_frame.decoded_start_timestamp().to_microseconds(),
            )
            .map_err(crate::mediacodec::into_decoder_error)?;
        Ok(())
    }

    fn signal_end_of_stream(&mut self) {
        self.decoder.signal_end_of_stream();
    }

    fn write_next_block(&mut self, block: &mut AudioBlock) -> DecoderErrorOr<()> {
        // The debug hook in front of the core's drain is what the producer's output-error fallback is tested
        // with on a device: the failure surfaces exactly where a real output error would, and is blacklistable.
        if consume_fault(FaultInjectionPoint::AudioWriteNextBlock, self.codec_id) {
            return Err(DecoderError::with_description(
                DecoderErrorCategory::Unknown,
                "Injected MediaCodec audio output failure (debug fault injection)",
            ));
        }
        loop {
            if let Some(pcm) = self.pending_blocks.front() {
                write_pcm_block(pcm, &self.container_sample_specification, block)?;
                self.pending_blocks.pop_front();
                return Ok(());
            }
            let blocks = self.decoder.drain().map_err(crate::mediacodec::into_decoder_error)?;
            self.pending_blocks.extend(blocks);
            if !self.pending_blocks.is_empty() {
                continue;
            }
            if self.decoder.is_drained() {
                return Err(DecoderError::with_description(
                    DecoderErrorCategory::EndOfStream,
                    "MediaCodec decoder has been drained",
                ));
            }
            return Err(DecoderError::with_description(
                DecoderErrorCategory::NeedsMoreInput,
                "MediaCodec decoder has no samples to hand out",
            ));
        }
    }

    fn flush(&mut self) {
        // The trait cannot return a status; the core's flush returns one and we log failure instead of silently
        // dropping it. Adapter-side queued blocks belong to the flushed stream and are cleared either way.
        if let Err(error) = self.decoder.flush() {
            ak::warnln!("MediaCodecAudioDecoder: flush failed: {error}");
        }
        self.pending_blocks.clear();
    }

    fn name(&self) -> String {
        self.name.clone()
    }
}

#[cfg(test)]
#[path = "audio_adapter_tests.rs"]
mod tests;
