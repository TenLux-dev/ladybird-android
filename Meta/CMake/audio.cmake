include_guard()

# Android: собственного аудиобэкенда в Ladybird пока нет.
if (ANDROID)
    set(LADYBIRD_AUDIO_BACKEND "")
    return()
endif()

# Audio backend -- how we output audio to the speakers.
if (APPLE AND NOT IOS)
    set(LADYBIRD_AUDIO_BACKEND "AUDIO_UNIT")
    return()
elseif (NOT WIN32)
    pkg_check_modules(PULSEAUDIO IMPORTED_TARGET libpulse)

    if (PULSEAUDIO_FOUND)
        set(LADYBIRD_AUDIO_BACKEND "PULSE")
        return()
    endif()
else()
    set(LADYBIRD_AUDIO_BACKEND "WASAPI")
    return()
endif()

message(WARNING "No audio backend available")
