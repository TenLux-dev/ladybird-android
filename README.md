# Ladybird for Android

An Android port of the [Ladybird](https://ladybird.org) browser engine — the independent engine
with its own HTML/CSS (LibWeb) and JavaScript (LibJS) implementations, not Chromium and not WebKit.

This is an **alpha** made by [TenLux](https://tenlux.tech), a small studio in Khabarovsk. It is not
an official Ladybird project and we do not speak for the Ladybird developers.

[![Patch series](https://github.com/TenLux-dev/ladybird-android/actions/workflows/patch-series.yml/badge.svg)](https://github.com/TenLux-dev/ladybird-android/actions/workflows/patch-series.yml)
* Latest release: **0.3.1** (18 December 2026) — [release v0.3.1](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.3.1).
  Standard APK: 235,400,082 bytes; the izzy/F-Droid flavour (`0.3.1-izzy`) is versionCode 1023 (235,387,794 bytes).
* Product page and APK: <https://tenlux.tech/ladybird/> (English: <https://tenlux.tech/ladybird/en/>)
* Release notes: English in [CHANGELOG.md](CHANGELOG.md); Russian notes are separate files: [0.2.11](docs/release-notes-0.2.11-ru.md), [0.2.10](docs/release-notes-0.2.10-ru.md), [0.2.9](docs/release-notes-0.2.9-ru.md), [0.2.8](docs/release-notes-0.2.8-ru.md), [0.2.7](docs/release-notes-0.2.7-ru.md), [0.2.6](docs/release-notes-0.2.6-ru.md), [0.2.5](docs/release-notes-0.2.5-ru.md), [0.2.4](docs/release-notes-0.2.4-ru.md) (GitHub prerelease), [0.2.3](docs/release-notes-0.2.3-ru.md), [0.2.2](docs/release-notes-0.2.2-ru.md)
* License: BSD-2-Clause (same as Ladybird)

## CI

Every push runs the [patch series workflow](.github/workflows/patch-series.yml): it clones the
upstream Ladybird history, checks out the pinned commit the port is based on, and applies every
patch from `patches/` with `git am`. If the series stops applying, the badge turns red.

## What works

* Modern websites: GitHub, Wikipedia, Habr, Ozon, Avito, Kinopoisk, and most others we tried.
* Bookmarks, a private tab mode (no history, favicons or session), and ad/tracker blocking with EasyList.
* Secure DNS with DNS-over-TLS to Cloudflare, Google, Quad9 or a custom `host:port` server; the kill-switch is
  on by default, falling back to the system DNS is optional, and a failed load under the kill-switch shows a
  "Secure DNS is unavailable" screen. DNS-over-HTTPS presets for Cloudflare, Google and Quad9 are in the
  0.3.2 candidate (see [What's new in 0.3.x](#whats-new-in-03x)).
* Site permissions (Settings → Site permissions, Russian UI «Права сайтов»): a searchable list of sites with
  saved decisions; camera, geolocation, microphone and notifications are set per site to Ask, Allow or Block.
* A diagnostics screen with the last crash reports, and stuck-tab recovery.
* Video H.264/H.265/VP9 on the platform's hardware MediaCodec decoders (hardware-first, FFmpeg
  fallback); AAC/MP3 audio through AAudio, with 16-bit PCM from MediaTek decoders read correctly.
* YouTube — video and audio — without Google Play Services.
* Picture-in-Picture for video pages: the PiP window shows only the video (letterboxed, page layout
  frozen so playback does not pause), with play/pause in the PiP window and the notification shade.
* Themes: AMOLED (true black), Sailor Dark and Sailor Paper, plus a global accent colour (presets,
  coral, a custom RGB colour or a HEX code; the picker has colour swatches and moves above the keyboard);
  the UI reloads with the new colours when the theme changes. In Sailor themes the start page has a serif
  "Ladybird" wordmark.
* Fullscreen video (Back exits), tabs, find in page, drag selection, context menu, pinch zoom, color emoji.
* Sessions and tab discarding: URLs, titles, the active tab and tab order are saved atomically (private tabs
  are never written) and restored lazily; inactive tabs are discarded on memory pressure or after a timeout
  (Off / 30 min / 2 h / 24 h) and reload from their URL when revisited.
* Downloads with 1 / 2 / 4 / Auto download threads and progress, speed and connection count; active downloads
  can be paused, continued, cancelled or dismissed, and paused downloads survive a restart.
* A Home button on the bottom bar next to Reload, and pull-to-refresh at the top of the page (the 0.3.2
  candidate fixes a pull-up-after-scrolling-down misfire).
* Dark Lucent UI, English and Russian localization with an in-app language switch.
* A changelog window: the app reads `changelog.json` from the release before installing and shows a
  one-time "what's new" window after an update.
* GPU compositor fixes: sticky headers stay above fixed/viewport-anchored banners, and animated ad
  iframes/canvas creatives no longer jump over the header or stick while scrolling.
* Desktop site mode: switches the page process user agent and viewport to get the full site.
* In-app updates from the project's own site (no store listing): a `latest.json` manifest plus a
  SHA-256-checked APK, installed through the system installer.

## What's new in 0.3.x

**0.3.1** (18 December 2026, [release v0.3.1](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.3.1)):

* **Secure DNS — DNS-over-TLS.** Settings → Privacy → Secure DNS offers Cloudflare (1.1.1.1), Google (dns.google),
  Quad9 (9.9.9.9) and a custom `host:port` server (port 853 by default). The kill-switch is on by default: if the
  secure server is unreachable, the engine does not fall back to the system DNS. An optional "Fallback to system
  DNS if server is unreachable" toggle covers captive portals and networks that block the secure DNS port. When the
  kill-switch is active and the main frame fails to load, a **"Secure DNS is unavailable"** screen shows the server
  address and offers Retry, Allow system DNS and Secure DNS settings instead of a blank page.
* **Site permissions.** Settings → Site permissions: a searchable list of sites with saved decisions and four
  permissions per site — camera, geolocation, microphone, notifications — each Ask / Allow / Block. Choosing Allow
  asks for the Android runtime permission first. Revoking one permission no longer resets the other permissions of
  that site, and Reset all clears every decision.
* **Sessions and tab discarding.** An atomic session store saves URLs, titles, the active tab and tab order;
  private tabs are never written. Restore is lazy: the active tab loads first, the rest on demand. Inactive tabs
  are discarded on memory pressure or after a timeout (Off / 30 min / 2 h / 24 h), least recently used first; the
  active tab, audio playback, dialogs and permission prompts are protected. Returning to a discarded tab reloads it
  from its URL without the "Page crashed" sheet.
* **Downloads.** Settings → Downloads → Download threads: 1 / 2 / 4 / Auto (Auto = 4), applied without a restart.
  The Downloads screen shows progress, speed, connection count and status, with Pause, Continue, Cancel and
  Dismiss; paused downloads are restored after a restart.
* **Home button.** A Home button on the bottom bar, next to Reload, returns the current tab to the start page.

**Not released yet — 0.3.2 candidate.** These changes are in the development tree for the next build and are **not**
in the 0.3.1 APK:

* **Secure DNS — DNS-over-HTTPS.** The Secure DNS sheet adds Cloudflare DoH (`cloudflare-dns.com`), Google DoH
  (`dns.google`) and Quad9 DoH (`dns.quad9.net`) on port 443 at `/dns-query`, alongside the DoT presets; the custom
  server entry stays DoT. The kill-switch, the optional system-DNS fallback and the "Secure DNS is unavailable"
  screen apply to DoH as well.
* **Renderer v2 by default.** The fast rendering path is on by default, including on a clean install. Create
  `renderer-v2-off.flag` in the app's `files` directory and fully restart the app to opt out. The 0.3.1 build
  shipped with the fast path off by default (it had to be enabled with `renderer-v2.flag`), so a clean 0.3.1
  install takes the old path.
* **Pull-to-refresh fix.** Pulling up right after scrolling down could start a refresh instead of scrolling the
  page; the scroll estimate now has the correct sign, and a pull only engages at the very top.
* **Password manager (in progress).** A local vault encrypted with AES-256-GCM, the key held in the Android
  Keystore and gated by biometrics (or the device credential); biometric unlock; save and fill prompts; a built-in
  generator (18 characters, no look-alike characters, with Another / Copy / Done). Still work in progress: the full
  manager screen, encrypted export and the remaining QA are ahead. It is not in 0.3.1 and not in the released APK.

## Known limitations

* **No DRM.** Widevine needs a licensed CDM, so Netflix and subscription Kinopoisk do not play.
* **GPU acceleration is on, with a CPU fallback.** Skia rasterizes on the GPU (Vulkan) and frames
  are presented zero-copy through a swapchain; if Vulkan is unavailable the browser falls back to
  the CPU path. A `gpu-compositor-off.flag` file in the app's files directory forces the CPU path
  if a device misbehaves.
* **Large APK (235,400,082 bytes / ~224.5 MiB for 0.3.1).** Every Android service statically links the
  engine. Shared libraries would shrink it a lot; that work is pending.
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
Media decoding goes straight to `MediaCodec` through the NDK (`AMediaCodec`), with FFmpeg kept as a
fallback for the codecs the device may not decode at all and for streams a hardware decoder refuses;
audio output is an AAudio `PlaybackStream` backend. See [our own MediaCodec client](#our-own-mediacodec-client).

### Our own MediaCodec client

We drive the platform decoder ourselves instead of going through FFmpeg's `mediacodec` wrapper. That
costs more work, and it is what lets the port deal with vendor decoder bugs directly:

* **Codec-specific data in the right place.** Some decoders (`c2.mtk.avc.decoder` on MediaTek, for
  one) accept the SPS/PPS in the format and then stall: they expect those buffers in the input queue
  before the first frame. We resend the codec-specific data as `CODEC_CONFIG` buffers right after
  `start()`, and again after a flush.
* **Access units split into NAL units.** The same decoder rejects an access unit that carries
  several NAL units in one buffer; the input queue stops accepting buffers and playback dies after a
  second. We hand each NAL unit over as its own input buffer, with `KEY_FRAME` on the first one.
* **A failed decoder is not fatal.** A decoder that errors or stops accepting input is blacklisted
  for the rest of the process, and the stream is recreated on the next decoder set - even in the
  middle of playback. Hardware decoders are preferred by default; a `ffmpeg-first.flag` file in the
  app's files directory restores the software-first order.
* **VP9 without a configuration record.** VP9 in WebM says nothing about the picture size up front,
  and MediaCodec will not configure without one. The codec is created on the first coded frame instead:
  its header gives the size (superframes included), and the frame goes in as one buffer. Profiles the
  pixel copy cannot handle, and mid-stream size changes, go to FFmpeg rather than decode wrongly.
* **Room to grow.** Talking to the decoder directly keeps the door open for surface output and
  zero-copy presentation later, and for hardware AV1 (its sequence header carries the picture size the
  decoder has to be configured with).

The result on a MediaTek device: H.264 that used to fall back to software now decodes on
`c2.mtk.avc.decoder`, YouTube VP9 decodes on `c2.mtk.vp9.decoder`, with FFmpeg still there as the
safety net.

More details: [`docs/architecture.md`](docs/architecture.md).


## Performance

Reference numbers from Motorola G60s (Android 12, 6 GB RAM, 1080x2460) on release 0.2.2, GPU path on, screen 60 Hz.
Cold start on each page, 20 s to load, then six swipes over two minutes; five pages: Wikipedia (Android), BBC,
GitHub, The Verge, CNN. CPU is the sum of utime+stime of every process of the app, read from /proc. Memory is
`dumpsys meminfo <package>` (TOTAL PSS) after loading Wikipedia.

| Metric | Ladybird 0.2.2 | Chrome on the same device |
|---|---|---|
| CPU, five pages | 495.6 s | 552.8 s |
| PSS, Wikipedia | 150.6 MB | 232.9 MB |
| RSS, Wikipedia | 253.3 MB | 375.2 MB |

Re-measured on 0.3.0 (18.12.2026): Moto G60s at **120 Hz**, same five pages except BBC (unavailable from this network) replaced with the Habr feed (habr.com/ru/articles/). Memory after loading Wikipedia: **PSS 153.4–155.3 MB, RSS 277.4–278.0 MB** (0.2.2: 150.6 / 253.3 MB). CPU for 0.3.0 was not re-measured (test automation issue) — the 0.2.2 CPU figure above is the last reliable one.

### 0.3.0 — renderer v2, 120 Hz

Frames per second on the synthetic test page, TECNO KL7 (1080x2436), CSS-transform animation,
measured on the compositor surface (LBSwap frame counter; Chrome and Firefox via SurfaceFlinger present timestamps).
"600" and "1200" are the number of independently animated CSS-transform elements.

| Scenario | Refresh rate | Firefox | Ladybird 0.3.0 | Chrome |
|---|---|---|---|---|
| 600 CSS-transform elements | 120 Hz | 119.2 | 105–121 | 59.6 |
| 1200 CSS-transform elements | 120 Hz | 94.9 | 60 | 31.2 |
| 1200 CSS-transform elements | 90 Hz | 88.7 | 84–87 | 30.8 |
| 1200 CSS-transform elements | 60 Hz | 59.6 | 60.0 | 30.7 |

For comparison, Ladybird 0.2.2 on the same kind of page at 60 Hz with 600 elements: 15.5 FPS (Moto) / 21.0 FPS (TECNO).
0.3.0 at 120 Hz with 600 elements: 116–118 FPS (Moto G60s) / 118–121 FPS (TECNO). The old 0.2.2 engine could not run the
doubled 1200-element page at all. FPS figures for CSS-transform pages are capped by the display refresh rate.

The wide sample of 11 browsers (FPS on both phones, battery drain on the TECNO, method and caveats) is in
[`tests/bench/`](tests/bench/README.md).

Note on the renderer v2 figures: the 0.3.0 measurements above were taken with the renderer v2 fast path
enabled through `renderer-v2.flag`. The published 0.3.1 build has it off by default, so a clean 0.3.1 install
takes the old path; the 0.3.2 candidate turns it on by default (opt out with `renderer-v2-off.flag`).

## Repository layout

* `tests/` — device smoke test, the GPU glitch regression kit (`tests/glitch-regress/`) and the browser benchmark page (`tests/bench/`).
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
git checkout d43b0f6e43          # base commit of the patch series (upstream tag 2026.50.2)
git am /path/to/ladybird-android/patches/*.patch

export ANDROID_HOME=$HOME/android-sdk
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/29.0.13599879
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export VCPKG_ROOT=$PWD/Build/vcpkg-release

cd UI/Android
./gradlew assembleRelease
```

The APK lands in `UI/Android/build/outputs/apk/release/` (build `:assembleStandardRelease` for the
standard flavor or `:assembleIzzyRelease` for the F-Droid flavor; the standard APK is
`Ladybird-standard-release.apk`).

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
