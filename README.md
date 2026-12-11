# Ladybird for Android

An Android port of the [Ladybird](https://ladybird.org) browser engine — the independent engine
with its own HTML/CSS (LibWeb) and JavaScript (LibJS) implementations, not Chromium and not WebKit.

This is an **alpha** made by [TenLux](https://tenlux.tech), a small studio in Khabarovsk. It is not
an official Ladybird project and we do not speak for the Ladybird developers.

[![Patch series](https://github.com/TenLux-dev/ladybird-android/actions/workflows/patch-series.yml/badge.svg)](https://github.com/TenLux-dev/ladybird-android/actions/workflows/patch-series.yml)
* Product page and APK: <https://tenlux.tech/ladybird/en/>
* License: BSD-2-Clause (same as Ladybird)

## CI

Every push runs the [patch series workflow](.github/workflows/patch-series.yml): it clones the
upstream Ladybird history, checks out the pinned commit the port is based on, and applies every
patch from `patches/` with `git am`. If the series stops applying, the badge turns red.

## What works

* Modern websites: GitHub, Wikipedia, Habr, Ozon, Avito, Kinopoisk, and most others we tried.
* Bookmarks, a private tab mode (no history, favicons or session), and ad/tracker blocking with EasyList.
* A diagnostics screen with the last crash reports, and stuck-tab recovery.
* Video H.264/H.265 through the platform's MediaCodec decoders; AAC/MP3 audio through AAudio.
* YouTube — video and audio — without Google Play Services.
* Fullscreen video (Back exits), tabs with session restore, find in page, drag selection, context
  menu, downloads, pinch zoom, color emoji.
* Dark Lucent UI, English and Russian localization with an in-app language switch.
* Desktop site mode: switches the page process user agent and viewport to get the full site.
* In-app updates from the project's own site (no store listing): a `latest.json` manifest plus a
  SHA-256-checked APK, installed through the system installer.

## Known limitations

* **No DRM.** Widevine needs a licensed CDM, so Netflix and subscription Kinopoisk do not play.
* **GPU acceleration is on, with a CPU fallback.** Skia rasterizes on the GPU (Vulkan) and frames
  are presented zero-copy through a swapchain; if Vulkan is unavailable the browser falls back to
  the CPU path. A `gpu-compositor-off.flag` file in the app's files directory forces the CPU path
  if a device misbehaves.
* **Large APK (~189 MB).** Every Android service statically links the engine. Shared libraries
  would shrink it a lot; that work is pending.
* No Play Store listing — the app updates itself from the project site.

## How it is built

The engine's process model is mapped onto Android bound services (each in its own process):
`WebContent`, `RequestServer`, `ImageDecoder`, `Compositor`, `MediaServer`, `AudioServer`. The UI
process binds a service and hands it a socket pair through a `Messenger`; the engine's
`spawn_and_connect_to_process` is hooked with an "in-process helper launcher" for Android.

The event loop is an `ALooper`-based implementation of LibCore's event loop; timers use a Java
`ScheduledExecutorService` and core timer events carry the receiver's generation number. Frames are
rasterized by Skia on the GPU and presented zero-copy through a Vulkan swapchain (the CPU path,
which copies the frame to the UI process and draws it with `Canvas.drawBitmap`, remains as a
fallback).
Media decoding uses MediaCodec wrappers (H.264/H.265/AAC) with FFmpeg kept as a fallback for the
codecs MediaCodec may not provide; audio output is an AAudio `PlaybackStream` backend.

More details: [`docs/architecture.md`](docs/architecture.md).

## Repository layout

* `patches/` — the port as a series of `git am`-able patches on top of a specific Ladybird commit
  (see `patches/README.md`); this is the canonical source form of the port.
* `docs/` — architecture notes, limitations, and how updates are published.
* `screenshots/` — screenshots used on the product page.
* `updates/latest.json` — the manifest the app uses to discover new versions.

The binary APK is published on the product page and on GitHub Releases, not in git:
<https://tenlux.tech/ladybird/> · <https://github.com/TenLux-dev/ladybird-site/releases>

## Building

Requirements: Linux (WSL works), JDK 21, Android SDK with NDK 29 (`29.0.13599879`),
`ccache`, `rustup` with the `aarch64-linux-android` target, and vcpkg (the Ladybird tree vendors it
under `Build/vcpkg-release`).

```bash
git clone https://github.com/LadybirdBrowser/ladybird.git
cd ladybird
git checkout 58932c0cbf          # base commit of the patch series
git am /path/to/ladybird-android/patches/*.patch

export ANDROID_HOME=$HOME/android-sdk
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/29.0.13599879
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export VCPKG_ROOT=$PWD/Build/vcpkg-release

cd UI/Android
./gradlew assembleRelease
```

The APK lands in `UI/Android/build/outputs/apk/release/Ladybird-release.apk`.

Signing is optional: set `LB_KEYSTORE`, `LB_KEYSTORE_PASSWORD`, `LB_KEY_ALIAS`, `LB_KEY_PASSWORD`
to sign a release with your own key; without them the build is signed with the debug key.

The Rust crates (LibTextCodec, LibURL, LibUnicode, LibRegex) need the Android target:

```bash
rustup target add aarch64-linux-android
```

Building with the address sanitizer is possible for diagnostics: prefix the Gradle command with
`LB_ASAN=1` (see `docs/architecture.md`; the sanitizer run is not production-ready yet).

## Reporting bugs

Open an issue with: the URL, device model and Android version, what you expected and what happened.
Screenshots are welcome. The port is young, so site-specific issues are the bulk of what is left.

## Credits

The engine is [Ladybird](https://github.com/LadybirdBrowser/ladybird) by the Ladybird developers and
contributors (BSD-2-Clause). The Android port adds the process/services integration, the ALooper
event loop, the media stack, the Android UI and the update mechanism.
