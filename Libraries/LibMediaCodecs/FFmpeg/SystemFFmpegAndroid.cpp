/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Android: намеренная заглушка API upstream 2026.51 (SystemFFmpeg::load/the/try_load), не реализация.
//
// Системный FFmpeg на Android не используется:
//  - PlatformFeatures::this_build.has_system_ffmpeg == false на Android (LibPlatformFeatures/Build.h: true только
//    для AK_OS_LINUX && !AK_OS_ANDROID); все SystemFFmpeg-фичи (Vulkan/VAAPI system FFmpeg, H265 alpha layers)
//    через Build::includes() выключены;
//  - Rust-крейт регистрирует system_ffmpeg_decoders только под cfg(target_os = "linux"); на Android
//    target_os = "android", поэтому в рабочем пути FFmpegLibrary::system() не вызывается. Реальное декодирование
//    идёт через бандл FFmpegFunctions::bundled() (Rust-бэкенд/MediaCodec), а не через dlopen системной libavcodec.
//
// Почему заглушка всё же нужна для линковки: в AK/Platform.h __linux__ определяет AK_OS_LINUX и на Android, а
// FFmpegDecoderShim.cpp под #ifdef AK_OS_LINUX компилируется всегда: его ladybird_media_ffmpeg_system_library()
// зовёт SystemFFmpeg::the() (должен вернуть nullptr — тогда Rust-декодеры видят «системной библиотеки нет»).
// SystemFFmpeg::load() под #if defined(AK_OS_LINUX) зовёт MediaServer/main.cpp (и SystemProbe под
// if constexpr (this_build.has_system_ffmpeg) — на Android false); no-op безопасен.
// try_load()/load_from_path() в рабочем Android-сценарии не вызываются: SystemProbe отключён constexpr-веткой,
// а Rust LoadedFFmpegLibrary/load_system_library — cfg(all(test, target_os = "linux")); они возвращают
// NotImplemented только в тестовом/отладочном пути, не в рантайме.
// FFmpeg/SystemFFmpeg.cpp (настоящий dlopen) в Android-сборку не входит: CMakeLists LibMediaCodecs добавляет его
// под LINUX, а для ANDROID добавляет FFmpeg/SystemFFmpegAndroid.cpp. Системной libavcodec на Android нет.


#include <AK/StringView.h>
#include <LibMediaCodecs/DecoderError.h>
#include <LibMediaCodecs/FFmpeg/FFmpegFunctions.h>
#include <LibMediaCodecs/FFmpeg/SystemFFmpeg.h>

namespace Media::FFmpeg {

void SystemFFmpeg::load()
{
}

SystemFFmpeg const* SystemFFmpeg::the()
{
    return nullptr;
}

DecoderErrorOr<NonnullOwnPtr<SystemFFmpeg>> SystemFFmpeg::try_load(ByteString const&)
{
    return DecoderError::with_description(DecoderErrorCategory::NotImplemented, "System FFmpeg is not available on Android"sv);
}

SystemFFmpeg::SystemFFmpeg(void* library_handle, NonnullOwnPtr<FFmpegFunctions> functions, unsigned major)
    : m_library_handle(library_handle)
    , m_functions(move(functions))
    , m_major(major)
{
}

SystemFFmpeg::~SystemFFmpeg() = default;

bool SystemFFmpeg::has_decoder(CodecID) const
{
    return false;
}

bool SystemFFmpeg::provides_decoder_missing_from_bundle() const
{
    return false;
}

}
