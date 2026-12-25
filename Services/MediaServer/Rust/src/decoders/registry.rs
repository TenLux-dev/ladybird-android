/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

use libaudio_rust::sample_specification::SampleSpecification;
use libmedia_rust::audio_decoder_registry::{AudioDecoderRegistration, CreatedAudioDecoder};
use libmedia_rust::codec_id::track_type_from_codec_id;
use libmedia_rust::codec_parameters::ParsedCodec;
use libmedia_rust::decoder_capabilities::{CodecQuery, DecoderCapabilities};
use libmedia_rust::decoder_error::{DecoderError, DecoderErrorCategory, DecoderErrorOr};
use libmedia_rust::decoder_selection::{
    AudioDecoderSelection, MAXIMUM_DECODER_COUNT_IN_SET, MAXIMUM_DECODER_SET_COUNT, VideoDecoderSelection,
};
use libmedia_rust::track_type::TrackType;
use libmedia_rust::video_decoder::VideoDecoder;
use libmedia_rust::video_decoder_registry::{
    CreatedVideoDecoder, DecoderSearch, VideoDecoderInSet, VideoDecoderRegistration, VideoDecoderSet, VideoStreamTraits,
};
use std::collections::HashSet;
use std::sync::{Arc, LazyLock, Mutex};

static INSTALLED_VIDEO_DECODER_SETS: Mutex<Option<Arc<Vec<VideoDecoderSet>>>> = Mutex::new(None);

// Decoder selections that failed to decode in this process, so that later attempts at the same codec go straight to
// the next decoder. The sets are guarded by their own short-lived lock and are never held while calling into a
// registration or a producer. Installing the decoder sets clears the blacklist (there is one installation per
// process; tests install their own sets).
static VIDEO_DECODER_BLACKLIST: LazyLock<Mutex<HashSet<VideoDecoderSelection>>> =
    LazyLock::new(|| Mutex::new(HashSet::new()));
static AUDIO_DECODER_BLACKLIST: LazyLock<Mutex<HashSet<AudioDecoderSelection>>> =
    LazyLock::new(|| Mutex::new(HashSet::new()));

fn installed_video_decoder_sets() -> Arc<Vec<VideoDecoderSet>> {
    INSTALLED_VIDEO_DECODER_SETS
        .lock()
        .unwrap()
        .get_or_insert_default()
        .clone()
}

// A wrapping set's decoder index holds the whole selection it wraps: the set in the bits above those of the decoder.
fn wrapped_selection_for_decoder_index(decoder_index: u32) -> VideoDecoderSelection {
    VideoDecoderSelection::new(
        (decoder_index / MAXIMUM_DECODER_COUNT_IN_SET) as i32,
        decoder_index % MAXIMUM_DECODER_COUNT_IN_SET,
    )
}

// Makes later selections of this decoder skip it, for the rest of the process. A decoder of a wrapping set is named
// by the selection it wraps, so both stand for the same broken decoder and both are blacklisted.
pub fn blacklist_video_decoder_selection(selection: VideoDecoderSelection) {
    if !selection.has_value() {
        return;
    }
    let sets = installed_video_decoder_sets();
    let mut selections = vec![selection];
    if matches!(
        sets.get(selection.set_index() as usize),
        Some(VideoDecoderSet::Wrapping(_))
    ) {
        selections.push(wrapped_selection_for_decoder_index(selection.decoder_index()));
    }
    let mut blacklist = VIDEO_DECODER_BLACKLIST
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner());
    for selection in selections {
        if blacklist.insert(selection) {
            ak::warnln!(
                "MediaRegistry: blacklisted video decoder set={} idx={} after decode error",
                selection.set_index(),
                selection.decoder_index()
            );
        }
    }
}

pub fn is_video_decoder_selection_blacklisted(selection: VideoDecoderSelection) -> bool {
    if !selection.has_value() {
        return false;
    }
    VIDEO_DECODER_BLACKLIST
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .contains(&selection)
}

// Each process installs the sets of video decoders it uses, in priority order, before it decodes anything.
pub fn install_video_decoders(sets: Vec<VideoDecoderSet>) {
    assert!(sets.len() <= MAXIMUM_DECODER_SET_COUNT as usize);
    for set in &sets {
        if let VideoDecoderSet::Registrations(registrations) = set {
            assert!(registrations.len() <= MAXIMUM_DECODER_COUNT_IN_SET as usize);
        }
    }
    *INSTALLED_VIDEO_DECODER_SETS.lock().unwrap() = Some(Arc::new(sets));
    VIDEO_DECODER_BLACKLIST
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .clear();
}

fn video_decoder_set_capabilities_skipping(
    registrations: &[VideoDecoderRegistration],
    codec: &CodecQuery<'_>,
    set_index: i32,
) -> Option<DecoderCapabilities> {
    for (decoder_index, registration) in registrations.iter().enumerate() {
        let selection = VideoDecoderSelection::new(set_index, decoder_index as u32);
        if is_video_decoder_selection_blacklisted(selection) {
            continue;
        }
        if let Some(capabilities) = registration.capabilities(codec) {
            return Some(capabilities);
        }
    }
    None
}

pub fn video_decoder_capabilities(codec: &ParsedCodec) -> Option<DecoderCapabilities> {
    let codec_query = CodecQuery::new(codec);
    installed_video_decoder_sets()
        .iter()
        .enumerate()
        .find_map(|(set_index, set)| match set {
            VideoDecoderSet::Registrations(registrations) => {
                video_decoder_set_capabilities_skipping(registrations, &codec_query, set_index as i32)
            }
            VideoDecoderSet::Delegated(delegated) => (delegated.capabilities)(codec),
            VideoDecoderSet::Wrapping(_) => None,
        })
}

// Creates the highest-priority decoder that can decode the codec, or if a selection is given, the first after it.
pub fn create_video_decoder(
    codec: &ParsedCodec,
    codec_initialization_data: &[u8],
    after: VideoDecoderSelection,
    traits: &VideoStreamTraits,
) -> DecoderErrorOr<CreatedVideoDecoder> {
    if !after.has_value() {
        return create_video_decoder_starting_at(codec, codec_initialization_data, 0, 0, traits);
    }
    let Some(first_decoder_index) = after.decoder_index().checked_add(1) else {
        return create_video_decoder_starting_at(
            codec,
            codec_initialization_data,
            after.set_index().wrapping_add(1),
            0,
            traits,
        );
    };
    create_video_decoder_starting_at(
        codec,
        codec_initialization_data,
        after.set_index(),
        first_decoder_index,
        traits,
    )
}

// Creates the decoder at (set_index, decoder_index) among the registrations of the set, skipping blacklisted decoders
// and those that cannot decode the codec. Any failure to create a decoder moves on to the next one, as the C++
// registry does, since a decoder that cannot even be created is of no use to this stream.
fn create_video_decoder_in_set_skipping(
    set_index: i32,
    registrations: &[VideoDecoderRegistration],
    codec: &CodecQuery<'_>,
    codec_initialization_data: &[u8],
    first_decoder_index: u32,
    search: DecoderSearch,
) -> DecoderErrorOr<VideoDecoderInSet> {
    let mut end_index = registrations.len();
    if search == DecoderSearch::OnlyAtIndex {
        end_index = end_index.min((first_decoder_index as usize).saturating_add(1));
    }
    let mut decoder_index = first_decoder_index;
    while (decoder_index as usize) < end_index {
        let selection = VideoDecoderSelection::new(set_index, decoder_index);
        if is_video_decoder_selection_blacklisted(selection) {
            decoder_index = decoder_index.wrapping_add(1);
            continue;
        }
        let registration = &registrations[decoder_index as usize];
        if registration.capabilities(codec).is_none() {
            decoder_index = decoder_index.wrapping_add(1);
            continue;
        }
        match registration.create(codec.codec().codec_id(), codec_initialization_data) {
            Ok(decoder) => {
                ak::warnln!(
                    "MediaRegistry: created video decoder set={} entry index {} for codec {}",
                    set_index,
                    decoder_index,
                    codec.codec().codec_id()
                );
                return Ok(VideoDecoderInSet {
                    decoder,
                    index: decoder_index,
                });
            }
            Err(error) => {
                ak::warnln!(
                    "MediaRegistry: create video decoder set={} entry index {} failed: {}",
                    set_index,
                    decoder_index,
                    error
                );
                decoder_index = decoder_index.wrapping_add(1);
            }
        }
    }
    Err(DecoderError::format(
        DecoderErrorCategory::NotImplemented,
        format_args!(
            "No further decoder in the set can decode codec {}",
            codec.codec().codec_id()
        ),
    ))
}

// Creates the first decoder that can decode the codec, from the given index of the given set onward, skipping
// blacklisted decoders.
pub fn create_video_decoder_starting_at(
    codec: &ParsedCodec,
    codec_initialization_data: &[u8],
    mut set_index: i32,
    mut first_decoder_index: u32,
    traits: &VideoStreamTraits,
) -> DecoderErrorOr<CreatedVideoDecoder> {
    if track_type_from_codec_id(codec.codec_id()) != TrackType::Video {
        return Err(DecoderError::format(
            DecoderErrorCategory::NotImplemented,
            format_args!("{} is not a video codec", codec.codec_id()),
        ));
    }

    let sets = installed_video_decoder_sets();
    let codec_query = CodecQuery::new(codec);
    assert!(set_index >= 0);
    while set_index < sets.len() as i32 {
        match &sets[set_index as usize] {
            VideoDecoderSet::Registrations(registrations) => {
                if let Ok(decoder) = create_video_decoder_in_set_skipping(
                    set_index,
                    registrations,
                    &codec_query,
                    codec_initialization_data,
                    first_decoder_index,
                    DecoderSearch::FromIndexOnward,
                ) {
                    assert!(decoder.index < MAXIMUM_DECODER_COUNT_IN_SET);
                    return Ok(CreatedVideoDecoder {
                        decoder: decoder.decoder,
                        selection: VideoDecoderSelection::new(set_index, decoder.index),
                    });
                }
            }
            VideoDecoderSet::Delegated(delegated) => loop {
                let decoder = match (delegated.create)(
                    codec,
                    codec_initialization_data,
                    first_decoder_index,
                    DecoderSearch::FromIndexOnward,
                ) {
                    Ok(decoder) => decoder,
                    Err(error) if error.category() == DecoderErrorCategory::NotImplemented => break,
                    Err(error) => return Err(error),
                };
                assert!(decoder.index < MAXIMUM_DECODER_COUNT_IN_SET);
                let selection = VideoDecoderSelection::new(set_index, decoder.index);
                if !is_video_decoder_selection_blacklisted(selection) {
                    return Ok(CreatedVideoDecoder {
                        decoder: decoder.decoder,
                        selection,
                    });
                }
                // The delegated process picked a decoder this one has blacklisted; ask it for the next one.
                let Some(next_decoder_index) = decoder.index.checked_add(1) else {
                    break;
                };
                first_decoder_index = next_decoder_index;
            },
            VideoDecoderSet::Wrapping(wrapping) => loop {
                let decoder = match (wrapping.create)(
                    codec,
                    codec_initialization_data,
                    traits,
                    first_decoder_index,
                    set_index.wrapping_add(1),
                ) {
                    Ok(decoder) => decoder,
                    Err(error) if error.category() == DecoderErrorCategory::NotImplemented => break,
                    Err(error) => return Err(error),
                };
                // A wrapping set's index holds a whole selection.
                let selection = VideoDecoderSelection::new(set_index, decoder.index);
                let wrapped_selection = wrapped_selection_for_decoder_index(decoder.index);
                if !is_video_decoder_selection_blacklisted(selection)
                    && !is_video_decoder_selection_blacklisted(wrapped_selection)
                {
                    return Ok(CreatedVideoDecoder {
                        decoder: decoder.decoder,
                        selection,
                    });
                }
                let Some(next_decoder_index) = decoder.index.checked_add(1) else {
                    break;
                };
                first_decoder_index = next_decoder_index;
            },
        }
        set_index = set_index.wrapping_add(1);
        first_decoder_index = 0;
    }
    Err(DecoderError::format(
        DecoderErrorCategory::NotImplemented,
        format_args!("Could not find a video decoder for codec {}", codec.codec_id()),
    ))
}

// Creates the decoder that a selection names, which must not be a decoder of a wrapping set.
pub fn create_video_decoder_at(
    codec: &ParsedCodec,
    codec_initialization_data: &[u8],
    selection: VideoDecoderSelection,
) -> DecoderErrorOr<Box<dyn VideoDecoder>> {
    let sets = installed_video_decoder_sets();
    assert!(selection.has_value());
    assert!(selection.set_index() < sets.len() as i32);
    if is_video_decoder_selection_blacklisted(selection) {
        return Err(DecoderError::format(
            DecoderErrorCategory::NotImplemented,
            format_args!(
                "Video decoder set={} idx={} is blacklisted after an error",
                selection.set_index(),
                selection.decoder_index()
            ),
        ));
    }
    let decoder: VideoDecoderInSet = match &sets[selection.set_index() as usize] {
        VideoDecoderSet::Registrations(registrations) => create_video_decoder_in_set_skipping(
            selection.set_index(),
            registrations,
            &CodecQuery::new(codec),
            codec_initialization_data,
            selection.decoder_index(),
            DecoderSearch::OnlyAtIndex,
        ),
        VideoDecoderSet::Delegated(delegated) => (delegated.create)(
            codec,
            codec_initialization_data,
            selection.decoder_index(),
            DecoderSearch::OnlyAtIndex,
        ),
        VideoDecoderSet::Wrapping(_) => unreachable!(),
    }?;
    assert!(decoder.index == selection.decoder_index());
    let created_selection = VideoDecoderSelection::new(selection.set_index(), decoder.index);
    if is_video_decoder_selection_blacklisted(created_selection) {
        return Err(DecoderError::format(
            DecoderErrorCategory::NotImplemented,
            format_args!(
                "Video decoder set={} idx={} is blacklisted after an error",
                created_selection.set_index(),
                created_selection.decoder_index()
            ),
        ));
    }
    Ok(decoder.decoder)
}

static INSTALLED_AUDIO_DECODER_SETS: Mutex<Option<Arc<Vec<&'static [AudioDecoderRegistration]>>>> = Mutex::new(None);

fn installed_audio_decoder_sets() -> Arc<Vec<&'static [AudioDecoderRegistration]>> {
    INSTALLED_AUDIO_DECODER_SETS
        .lock()
        .unwrap()
        .get_or_insert_default()
        .clone()
}

pub fn blacklist_audio_decoder_selection(selection: AudioDecoderSelection) {
    if !selection.has_value() {
        return;
    }
    let mut blacklist = AUDIO_DECODER_BLACKLIST
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner());
    if blacklist.insert(selection) {
        ak::warnln!(
            "MediaRegistry: blacklisted audio decoder set={} idx={} after decode error",
            selection.set_index(),
            selection.decoder_index()
        );
    }
}

pub fn is_audio_decoder_selection_blacklisted(selection: AudioDecoderSelection) -> bool {
    if !selection.has_value() {
        return false;
    }
    AUDIO_DECODER_BLACKLIST
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .contains(&selection)
}

// Each process installs the sets of audio decoders it hosts, in priority order, before it decodes anything.
pub fn install_audio_decoders(sets: Vec<&'static [AudioDecoderRegistration]>) {
    assert!(sets.len() <= MAXIMUM_DECODER_SET_COUNT as usize);
    for set in &sets {
        assert!(set.len() <= MAXIMUM_DECODER_COUNT_IN_SET as usize);
    }
    *INSTALLED_AUDIO_DECODER_SETS.lock().unwrap() = Some(Arc::new(sets));
    AUDIO_DECODER_BLACKLIST
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .clear();
}

pub fn audio_decoder_capabilities(codec: &ParsedCodec) -> Option<DecoderCapabilities> {
    let codec_query = CodecQuery::new(codec);
    installed_audio_decoder_sets()
        .iter()
        .enumerate()
        .find_map(|(set_index, set)| {
            set.iter().enumerate().find_map(|(decoder_index, registration)| {
                let selection = AudioDecoderSelection::new(set_index as i32, decoder_index as u32);
                if is_audio_decoder_selection_blacklisted(selection) {
                    return None;
                }
                registration.capabilities(&codec_query)
            })
        })
}

// Creates the highest-priority decoder that can decode the codec, or if a selection is given, the first after it.
pub fn create_audio_decoder(
    codec: &ParsedCodec,
    sample_specification: &SampleSpecification,
    codec_initialization_data: &[u8],
    after: AudioDecoderSelection,
) -> DecoderErrorOr<CreatedAudioDecoder> {
    if track_type_from_codec_id(codec.codec_id()) != TrackType::Audio {
        return Err(DecoderError::format(
            DecoderErrorCategory::NotImplemented,
            format_args!("{} is not an audio codec", codec.codec_id()),
        ));
    }

    let sets = installed_audio_decoder_sets();
    let codec_query = CodecQuery::new(codec);
    let mut set_index: i32 = 0;
    let mut first_decoder_index: u32 = 0;
    if after.has_value() {
        set_index = after.set_index();
        match after.decoder_index().checked_add(1) {
            Some(next_decoder_index) => first_decoder_index = next_decoder_index,
            None => {
                set_index = set_index.wrapping_add(1);
                first_decoder_index = 0;
            }
        }
    }

    while set_index < sets.len() as i32 {
        let set = sets[set_index as usize];
        let mut decoder_index = first_decoder_index;
        while (decoder_index as usize) < set.len() {
            let selection = AudioDecoderSelection::new(set_index, decoder_index);
            if is_audio_decoder_selection_blacklisted(selection) {
                decoder_index = decoder_index.wrapping_add(1);
                continue;
            }
            let registration = &set[decoder_index as usize];
            if registration.capabilities(&codec_query).is_none() {
                decoder_index = decoder_index.wrapping_add(1);
                continue;
            }
            match registration.create(codec.codec_id(), sample_specification, codec_initialization_data) {
                Ok(decoder) => {
                    ak::warnln!(
                        "MediaRegistry: created audio decoder set={} idx={} for codec {}",
                        set_index,
                        decoder_index,
                        codec.codec_id()
                    );
                    return Ok(CreatedAudioDecoder { decoder, selection });
                }
                Err(error) => {
                    ak::warnln!(
                        "MediaRegistry: create audio decoder set={} idx={} failed: {}",
                        set_index,
                        decoder_index,
                        error
                    );
                    decoder_index = decoder_index.wrapping_add(1);
                }
            }
        }
        set_index = set_index.wrapping_add(1);
        first_decoder_index = 0;
    }
    Err(DecoderError::format(
        DecoderErrorCategory::NotImplemented,
        format_args!("Could not find an audio decoder for codec {}", codec.codec_id()),
    ))
}

// Asks the installed decoders for the codec's track type.
pub fn decoder_capabilities(codec: &ParsedCodec) -> Option<DecoderCapabilities> {
    match track_type_from_codec_id(codec.codec_id()) {
        TrackType::Audio => audio_decoder_capabilities(codec),
        TrackType::Video => video_decoder_capabilities(codec),
        TrackType::Subtitles | TrackType::Unknown => None,
    }
}

#[cfg(test)]
pub(crate) mod tests;
