/*
 * Copyright (c) 2026-present, TenLux.
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! Regression coverage of the engine-agnostic core through Ladybird's re-export surface.
//!
//! The 20 original pure tests used to live beside the old inline implementations of audio_pcm/video_config/
//! video_pixels. The implementation moved to `tenlux-mediacodec`; these tests keep the browser crate's coverage and
//! compatibility surface verified in addition to the crate's own host tests.

use crate::mediacodec::audio_pcm::{AudioSampleSpec, AudioTimeline, PcmBuffer, PcmEncoding};
use crate::mediacodec::video_config::{
    AnnexBNalUnits, Size, VideoCodec, frame_nal_units, nal_unit_is_parameter_set, parse_h264_configuration,
    parse_h265_configuration, vp9_configuration_from_keyframe,
};
use crate::mediacodec::video_pixels::{I420PlaneLayout, OutputColorFormat, OutputLayout, copy_output_to_i420};
use tenlux_mediacodec::ErrorCategory;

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

#[rustfmt::skip]
const H265_MAIN10_RECORD: [u8; 113] = [
    0x01, 0x02, 0x20, 0x00, 0x00, 0x00, 0x90, 0x00, 0x00, 0x00, 0x00, 0x00, 0x78, 0xf0, 0x00, 0xfc, 0xfd, 0xfa,
    0xfa, 0x00, 0x00, 0x0f, 0x03, 0xa0, 0x00, 0x01, 0x00, 0x18, 0x40, 0x01, 0x0c, 0x01, 0xff, 0xff, 0x02, 0x20,
    0x00, 0x00, 0x03, 0x00, 0x90, 0x00, 0x00, 0x03, 0x00, 0x00, 0x03, 0x00, 0x78, 0x95, 0x94, 0x09, 0xa1, 0x00,
    0x01, 0x00, 0x2d, 0x42, 0x01, 0x01, 0x02, 0x20, 0x00, 0x00, 0x03, 0x00, 0x90, 0x00, 0x00, 0x03, 0x00, 0x00,
    0x03, 0x00, 0x78, 0xa0, 0x03, 0xc0, 0x80, 0x11, 0x07, 0xca, 0xd9, 0x65, 0x65, 0x4a, 0x4c, 0x2f, 0x01, 0x68,
    0x08, 0x00, 0x00, 0x03, 0x00, 0x08, 0x00, 0x00, 0x03, 0x00, 0xc8, 0x40, 0xa2, 0x00, 0x01, 0x00, 0x06, 0x44,
    0x01, 0xc0, 0x73, 0xc1, 0x89,
];

fn stereo(sample_rate: u32) -> AudioSampleSpec {
    AudioSampleSpec::new(sample_rate, 2).unwrap()
}

#[test]
fn pcm_encodings_have_android_values_and_sample_sizes() {
    assert_eq!(PcmEncoding::from_raw(2), Some(PcmEncoding::Int16));
    assert_eq!(PcmEncoding::from_raw(4), Some(PcmEncoding::Float32));
    assert_eq!(PcmEncoding::from_raw(1), None);
    assert_eq!(PcmEncoding::Int16.sample_size(), 2);
    assert_eq!(PcmEncoding::Float32.sample_size(), 4);
    assert_eq!(stereo(48_000).max_frame_count(), 2048);
}

#[test]
fn int16_interleaved_samples_become_planar_f32_with_timestamps() {
    let mut timeline = AudioTimeline::default();
    timeline.push_coded_frame_timestamp(100_000);
    timeline.process_output(100_000).unwrap();
    let mut pcm = PcmBuffer::new();
    pcm.set_output_format(stereo(48_000), PcmEncoding::Int16);
    let mut bytes = Vec::new();
    for value in [0i16, 16384, i16::MIN, 0] {
        bytes.extend_from_slice(&value.to_ne_bytes());
    }
    pcm.append(&bytes).unwrap();
    assert!(pcm.has_unwritten_frames());
    let block = pcm.write_into_block(&mut timeline).unwrap();
    assert_eq!(block.frame_count(), 2);
    assert_eq!(block.sample_rate(), 48_000);
    assert_eq!(block.channel_count(), 2);
    assert_eq!(block.timestamp_us(), 100_000);
    assert_eq!(block.channel(0), Some(&[0.0, -1.0][..]));
    assert_eq!(block.channel(1), Some(&[0.5, 0.0][..]));
    assert!(!pcm.has_unwritten_frames());
}

#[test]
fn float_samples_split_inside_a_frame_are_kept_until_complete() {
    let mut timeline = AudioTimeline::default();
    timeline.push_coded_frame_timestamp(20_000);
    timeline.process_output(-1).unwrap();
    let mut pcm = PcmBuffer::new();
    pcm.set_output_format(stereo(44_100), PcmEncoding::Float32);
    let mut bytes = Vec::new();
    for value in [0.25f32, -0.5] {
        bytes.extend_from_slice(&value.to_ne_bytes());
    }
    pcm.append(&bytes[..6]).unwrap();
    assert!(!pcm.has_unwritten_frames());
    let error = pcm.write_into_block(&mut timeline).unwrap_err();
    assert_eq!(error.category(), ErrorCategory::NeedsMoreInput);
    pcm.append(&bytes[6..]).unwrap();
    let block = pcm.write_into_block(&mut timeline).unwrap();
    assert_eq!(block.frame_count(), 1);
    assert_eq!(block.channel(0), Some(&[0.25][..]));
    assert_eq!(block.channel(1), Some(&[-0.5][..]));
}

#[test]
fn block_count_is_limited_and_the_timeline_advances_by_the_written_frames() {
    let mut timeline = AudioTimeline::default();
    timeline.push_coded_frame_timestamp(500_000);
    timeline.process_output(500_000).unwrap();
    let mut pcm = PcmBuffer::new();
    pcm.set_output_format(stereo(48_000), PcmEncoding::Int16);
    let total_frames = 3000usize;
    pcm.append(&vec![0u8; total_frames * 4]).unwrap();
    let first = pcm.write_into_block(&mut timeline).unwrap();
    let max = stereo(48_000).max_frame_count();
    assert_eq!(first.frame_count(), max);
    assert_eq!(first.timestamp_us(), 500_000);
    let second = pcm.write_into_block(&mut timeline).unwrap();
    assert_eq!(second.frame_count(), total_frames - max);
    assert_eq!(second.timestamp_us(), 500_000 + (max as i64 * 1_000_000 / 48_000));
    assert!(!pcm.has_unwritten_frames());
}

#[test]
fn timeline_consumes_coded_frames_reached_by_the_output_timestamp() {
    let mut timeline = AudioTimeline::default();
    timeline.push_coded_frame_timestamp(100_000);
    timeline.push_coded_frame_timestamp(200_000);
    timeline.process_output(150_000).unwrap();
    assert_eq!(timeline.next_block_timestamp_and_advance(10, 1000).unwrap(), 100_000);
    timeline.process_output(-1).unwrap();
    assert_eq!(timeline.next_block_timestamp_and_advance(10, 1000).unwrap(), 110_000);
    timeline.process_output(250_000).unwrap();
    assert_eq!(timeline.next_block_timestamp_and_advance(0, 1000).unwrap(), 200_000);
    timeline.clear();
    let error = timeline.next_block_timestamp_and_advance(1, 1000).unwrap_err();
    assert_eq!(error.category(), ErrorCategory::Corrupted);
}

#[test]
fn flush_keeps_the_format_but_drops_the_buffered_samples() {
    let mut pcm = PcmBuffer::new();
    pcm.set_output_format(stereo(48_000), PcmEncoding::Int16);
    pcm.append(&[1, 2, 3, 4]).unwrap();
    assert!(pcm.has_unwritten_frames());
    pcm.clear_samples();
    assert!(!pcm.has_unwritten_frames());
    assert_eq!(pcm.output_format(), Some(stereo(48_000)));
    pcm.reset();
    assert_eq!(pcm.output_format(), None);
}

#[test]
fn many_small_blocks_do_not_accumulate_consumed_bytes() {
    let mut timeline = AudioTimeline::default();
    timeline.push_coded_frame_timestamp(0);
    timeline.process_output(-1).unwrap();
    let mut pcm = PcmBuffer::new();
    pcm.set_output_format(stereo(48_000), PcmEncoding::Int16);
    for block in 0..3000i32 {
        let left = (block % 30000) as i16;
        let bytes = [left.to_ne_bytes(), (-(block % 20000) as i16).to_ne_bytes()].concat();
        pcm.append(&bytes).unwrap();
        let out = pcm.write_into_block(&mut timeline).unwrap();
        assert_eq!(out.channel(0).unwrap()[0], left as f32 / 32768.0);
        assert!(pcm.buffered_byte_count() < 8);
    }
    assert_eq!(pcm.buffered_byte_count(), 0);
}

#[test]
fn h264_configuration_record_becomes_annex_b_csd() {
    let config = parse_h264_configuration(&H264_BASELINE_AVCC).expect("baseline record");
    assert_eq!(config.codec, VideoCodec::H264);
    assert_eq!(config.csd.len(), 2);
    assert_eq!(config.csd[0][4] & 0x1F, 7);
    assert_eq!(config.csd[1][4] & 0x1F, 8);
    assert_eq!(config.nal_unit_length_size, 4);
    assert_eq!(config.coded_size, Size::new(1920, 1088));
    assert_eq!(config.display_size, Size::new(1920, 1080));
}

#[test]
fn h264_annex_b_configuration_is_also_accepted() {
    let record = crate::mediacodec::video_config::h264_parameter_sets(&H264_BASELINE_AVCC).expect("sets");
    let mut annex_b = Vec::new();
    for set in record.sequence.iter().chain(record.picture.iter()) {
        annex_b.extend_from_slice(&[0, 0, 0, 1]);
        annex_b.extend_from_slice(set);
    }
    let from_record = parse_h264_configuration(&H264_BASELINE_AVCC).unwrap();
    let from_annex_b = parse_h264_configuration(&annex_b).unwrap();
    assert_eq!(from_record.coded_size, from_annex_b.coded_size);
    assert_eq!(from_record.display_size, from_annex_b.display_size);
    assert_eq!(from_record.csd, from_annex_b.csd);
}

#[test]
fn h264_configuration_without_a_record_or_start_codes_is_rejected() {
    let error = parse_h264_configuration(&[0x11, 0x22, 0x33]).unwrap_err();
    assert_eq!(error.category(), ErrorCategory::Corrupted);
}

#[test]
fn h265_configuration_record_becomes_one_annex_b_csd() {
    let config = parse_h265_configuration(&H265_MAIN_RECORD).expect("main record");
    assert_eq!(config.codec, VideoCodec::H265);
    assert_eq!(config.csd.len(), 1);
    let types: Vec<u8> = AnnexBNalUnits::new(&config.csd[0])
        .map(|nal| (nal[0] >> 1) & 0x3F)
        .collect();
    assert!(types.contains(&32), "VPS missing: {types:?}");
    assert!(types.contains(&33), "SPS missing: {types:?}");
    assert!(types.contains(&34), "PPS missing: {types:?}");
    assert!(config.display_size.width() > 0 && config.display_size.height() > 0);
    assert_eq!(config.nal_unit_length_size, 4);
}

#[test]
fn h265_main_10_configuration_is_not_claimed() {
    let error = parse_h265_configuration(&H265_MAIN10_RECORD).unwrap_err();
    assert_eq!(error.category(), ErrorCategory::NotImplemented);
}

#[test]
fn vp9_configuration_comes_from_the_first_keyframe() {
    let keyframe: [u8; 16] = [
        0x82, 0x49, 0x83, 0x42, 0x00, 0x35, 0x50, 0x1d, 0xf6, 0x12, 0x38, 0x24, 0x1c, 0x18, 0xb8, 0x10,
    ];
    let config = vp9_configuration_from_keyframe(&keyframe).expect("vp9 keyframe");
    assert_eq!(config.codec, VideoCodec::Vp9);
    assert_eq!(config.coded_size, Size::new(854, 480));
    assert_eq!(config.display_size, Size::new(854, 480));
    assert!(config.csd.is_empty());
    assert_eq!(config.nal_unit_length_size, 0);
    let error = vp9_configuration_from_keyframe(&[0x49, 0x83, 0x42]).unwrap_err();
    assert_eq!(error.category(), ErrorCategory::NeedsResubmission);
}

#[test]
fn frame_nal_units_splits_length_prefixed_and_annex_b_frames() {
    let length_prefixed = [0, 0, 0, 2, 0x65, 0x88, 0, 0, 0, 1, 0x06];
    let units = frame_nal_units(VideoCodec::H264, &length_prefixed, 4).expect("units");
    assert_eq!(units, vec![&[0x65, 0x88][..], &[0x06][..]]);
    let annex_b = [0, 0, 0, 1, 0x67, 0x42, 0, 0, 1, 0x68, 0x83];
    let units = frame_nal_units(VideoCodec::H264, &annex_b, 4).expect("annex-b units");
    assert_eq!(units, vec![&[0x67, 0x42][..], &[0x68, 0x83][..]]);
    let error = frame_nal_units(VideoCodec::H265, &[0, 0, 0, 5, 0x65], 4).unwrap_err();
    assert_eq!(error.category(), ErrorCategory::Corrupted);
}

#[test]
fn parameter_set_detection_knows_h264_and_h265_types() {
    assert!(nal_unit_is_parameter_set(VideoCodec::H264, &[0x67]));
    assert!(nal_unit_is_parameter_set(VideoCodec::H264, &[0x68]));
    assert!(!nal_unit_is_parameter_set(VideoCodec::H264, &[0x65]));
    assert!(nal_unit_is_parameter_set(VideoCodec::H265, &[32 << 1, 1]));
    assert!(nal_unit_is_parameter_set(VideoCodec::H265, &[34 << 1, 1]));
    assert!(!nal_unit_is_parameter_set(VideoCodec::H265, &[19 << 1, 1]));
}

fn planar_layout(width: u32, height: u32) -> (I420PlaneLayout, usize) {
    let layout = I420PlaneLayout::new(width, height).unwrap();
    let capacity = layout.total_byte_count;
    (layout, capacity)
}

fn copy(source: &[u8], output: &OutputLayout, layout: &I420PlaneLayout, capacity: usize) -> Vec<u8> {
    let mut destination = vec![0u8; capacity];
    copy_output_to_i420(source, output, layout, capacity, |offset, row| {
        destination[offset..offset + row.len()].copy_from_slice(row);
    })
    .unwrap();
    destination
}

#[test]
fn planar_output_with_crop_and_row_padding_is_converted() {
    let stride = 8usize;
    let mut source: Vec<u8> = (0..64).collect();
    let u_base = 64;
    let chroma_plane = 16;
    source.resize(64 + chroma_plane * 2, 0);
    for index in 0..chroma_plane {
        source[u_base + index] = 100u8.wrapping_add(index as u8);
        source[u_base + chroma_plane + index] = 200u8.wrapping_add(index as u8);
    }
    let output =
        OutputLayout::from_format_values(8, 8, Some(8), Some(8), Some(2), Some(2), Some(5), Some(5), 19).unwrap();
    assert_eq!((output.width, output.height), (4, 4));
    let (layout, capacity) = planar_layout(4, 4);
    let destination = copy(&source, &output, &layout, capacity);
    for row in 0..4usize {
        for column in 0..4usize {
            assert_eq!(destination[row * 4 + column], ((row + 2) * stride + column + 2) as u8);
        }
    }
    for row in 0..2usize {
        for column in 0..2usize {
            assert_eq!(
                destination[layout.u_offset + row * 2 + column],
                100u8.wrapping_add(((row + 1) * 4 + column + 1) as u8)
            );
        }
    }
}

#[test]
fn semi_planar_nv12_output_with_crop_is_deinterleaved() {
    let stride = 8usize;
    let slice_height = 4usize;
    let mut source = vec![0u8; stride * slice_height + stride * 2];
    for (index, byte) in source.iter_mut().enumerate().take(stride * slice_height) {
        *byte = index as u8;
    }
    let uv_base = stride * slice_height;
    for row in 0..2usize {
        for column in 0..stride {
            source[uv_base + row * stride + column] = if column % 2 == 0 { 40 } else { 80 } + row as u8;
        }
    }
    let output = OutputLayout::from_format_values(
        6,
        4,
        Some(stride as u32),
        Some(slice_height as u32),
        Some(2),
        Some(0),
        Some(5),
        Some(3),
        21,
    )
    .unwrap();
    let (layout, capacity) = planar_layout(4, 4);
    let destination = copy(&source, &output, &layout, capacity);
    for row in 0..2usize {
        for column in 0..2usize {
            assert_eq!(destination[layout.u_offset + row * 2 + column], 40 + row as u8);
            assert_eq!(destination[layout.v_offset + row * 2 + column], 80 + row as u8);
        }
    }
}

#[test]
fn odd_visible_dimensions_round_the_chroma_planes_up() {
    let stride = 4usize;
    let slice_height = 4usize;
    let mut source = vec![0u8; stride * slice_height + stride * 2];
    for (index, byte) in source.iter_mut().enumerate() {
        *byte = index as u8;
    }
    let output =
        OutputLayout::from_format_values(4, 4, Some(4), Some(4), Some(0), Some(0), Some(2), Some(2), 21).unwrap();
    assert_eq!((output.width, output.height), (3, 3));
    let (layout, capacity) = planar_layout(3, 3);
    assert_eq!(layout.u_size, 4);
    let destination = copy(&source, &output, &layout, capacity);
    for row in 0..2usize {
        for column in 0..2usize {
            let uv = stride * slice_height + row * stride + column * 2;
            assert_eq!(destination[layout.u_offset + row * 2 + column], source[uv]);
            assert_eq!(destination[layout.v_offset + row * 2 + column], source[uv + 1]);
        }
    }
}

#[test]
fn vendor_color_formats_are_mapped_to_semi_planar_and_unknown_ones_refused() {
    for raw in [
        21,
        0x7F42_0888,
        0x7FA3_0C00,
        0x7FA3_0C04,
        0x7F00_0100,
        0x7F00_0001,
        0x7F00_0002,
    ] {
        let format = OutputColorFormat::from_raw(raw);
        assert!(format.is_supported());
        assert!(format.is_semi_planar(), "format {raw:#x}");
        assert_eq!(format.raw(), raw);
    }
    assert!(OutputColorFormat::from_raw(19).is_planar());
    let unknown = OutputColorFormat::from_raw(0x7F00_0003);
    assert!(!unknown.is_supported());
    let error =
        OutputLayout::from_format_values(4, 4, Some(4), Some(4), None, None, None, None, 0x7F00_0003).unwrap_err();
    assert_eq!(error.category(), ErrorCategory::NotImplemented);
}

#[test]
fn truncated_source_and_small_destination_are_refused() {
    let output = OutputLayout::from_format_values(4, 4, Some(4), Some(4), None, None, None, None, 21).unwrap();
    let (layout, capacity) = planar_layout(4, 4);
    let mut destination = vec![0u8; capacity];
    let error = copy_output_to_i420(&[0u8; 10], &output, &layout, capacity, |_, _| {}).unwrap_err();
    assert_eq!(error.category(), ErrorCategory::Corrupted);
    let source = vec![0u8; capacity];
    let error = copy_output_to_i420(&source, &output, &layout, capacity.saturating_sub(1), |_, _| {}).unwrap_err();
    assert_eq!(error.category(), ErrorCategory::Corrupted);
    let error =
        OutputLayout::from_format_values(4, 4, Some(4), Some(4), Some(3), Some(0), Some(1), Some(3), 21).unwrap_err();
    assert_eq!(error.category(), ErrorCategory::Corrupted);
    assert!(
        copy_output_to_i420(&source, &output, &layout, capacity, |offset, row| {
            destination[offset..offset + row.len()].copy_from_slice(row);
        })
        .is_ok()
    );
}
