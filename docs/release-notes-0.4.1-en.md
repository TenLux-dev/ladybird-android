# Limes 0.4.1 — fixes

Release of 20 December 2026. A compact bugfix release on top of Limes 0.4.0: Russian TLS roots, the rendering glitches, keyboard input for one-time codes, the VK login crash and audio output-error fallback.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official release.

## Fixed in 0.4.1

### Russian TLS: Trusted Root CA + Sub CA 2024
- `Base/res/certs/cacert.pem` now includes the **Russian Trusted Root CA** and the **Russian Trusted Sub CA 2024**. This fixes certificate errors on Sber, T-Bank, Alfa-Bank, VTB, RZD, Gosuslugi, Rosreestr, NSPK and other Russian sites (21 of 128 checked hostnames now validate).

### Rendering: no more mosaic or noisy bands
- **First quad guard.** The compositor no longer culls the first quad that covers the store (instead of always clearing the quad-plan store). This fixes the mosaic of stale frames and noisy background bands on Google AI Mode and similar pages.
- **Skia surfaces only on the frame thread.** Skia swapchain surfaces are created and destroyed only on the frame thread, and the presentation swapchain is retired and replaced on the frame thread. This fixes the Skia `SIGTRAP` when resizing under the IME and the “image shrinks / disappears after focus” glitch.
- **Flush batched rounded blits before rejected runs.** Queued rounded-rect blits are flushed before replaying rejected quad-plan runs; this fixes the invisible VK modal (“Sign in without password or code”).

### Keyboard input: OTP digits
- Digits from Yandex Keyboard and Gboard are no longer lost or duplicated in one-time-code fields: plain digit commits are inserted as typed key input, the cumulative digit preedit from Yandex Keyboard is handled, preedit cancellation on Backspace removes one digit at a time, and the committed digit prefix is kept when Yandex composes letters. Fixes VK ID OTP entry (digits not lost, one Backspace per digit, no duplicates when alternating letters and digits).

### Stability and media
- **Stale ALooper notifier guard.** A stale notifier callback after unregister is ignored; the browser no longer crashes after VK login/redirect.
- **Audio output-error fallback.** MediaServer now falls back to the next audio decoder after output errors, and debug fault injection covers `write_next_block`. The 0.4.0 limitation that the audio output-error fallback was not added is lifted; MP3, AV1 and the rest still go through the FFmpeg fallback.
- **Planning tests.** The sticky/z-order reorder is ported into the actual tree planning, with the planning tests restored (five planning tests plus a runtime planning test); `SystemFFmpegAndroid` is documented as an intentional API stub with no behavioural change.

### Content blocker: Yandex Market
- Fixed the content-blocker exception for the `adSystem` scriptlet on market.yandex.ru: the page now loads completely.

## Known limitations
- **Widevine/DRM is not supported.** Netflix and the paid tier of Kinopoisk will not play. Not promised.
- **MediaCodec covers H.264/H.265/VP9 video and AAC audio.** Everything else (MP3, AV1, …) goes through the FFmpeg fallback.
- **Extensions and plugins (uBO and the like) are not wired up.** Not promised.
- **Scriptlet coverage is ~98.65%, not 100%** (carried from 0.3.5); Reader mode is heuristic and persisted for non-private tabs only; sandbox violation counting is off by default — unchanged from 0.4.0.
- **Ozon: anti-bot placeholder.** TLS, network and rendering are fine; the Ozon challenge script loads and executes, but Ozon still answers with an incident placeholder page ("Looks like there is no connection… Refresh page"). This is a separate anti-bot/fingerprint task.
- **Unchanged from 0.4.0:** six backing stores cost +29.7 MB Graphics / +27.7 MB total PSS in the Compositor process versus the four-store build; 120 fps presented is measured on the Moto G60s with `cssanim.html?n=600`; ICU trimmed to root/en/ru; the ImageDecoder service still does not start on the device (its seccomp filter is compile-checked only); password manager limits, no download speed limit, failed downloads restart from scratch, pull-to-refresh uses a scroll-delta estimate, and `Temporal.Duration.round()` throws `RangeError` near a time-zone transition that skips a whole day.

## Upgrade notes
- **Standard APK:** `limes-0.4.1-arm64.apk` — 82,682,567 bytes (78.9 MiB), versionName `0.4.1`, versionCode **31**, SHA-256 `c70d486fc54400ca75413737d0e1e962f0358c37837852b84091864194711f65`. Built-in updater.
- **izzy build:** `limes-0.4.1-izzy-arm64.apk` — 81,161,119 bytes (77.4 MiB), versionName `0.4.1-izzy`, versionCode **1027**, SHA-256 `2190ab2e9d56287048d94e5090b1618f4c925f65eb72e7111c060da994201e35`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); package `tech.tenlux.ladybird` is unchanged, so 0.4.1 installs over 0.4.0 with data kept.
- **Updater manifest:** `https://tenlux.tech/limes/latest.json` (canonical) and `https://tenlux.tech/ladybird/latest.json` (kept working for installed builds) now point to 0.4.1 (versionCode 31).
- **Unofficial build:** Limes 0.4.1 is an unofficial build based on the Ladybird engine (BSD-2-Clause). Not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Checksums
- `limes-0.4.1-arm64.apk` — 82,682,567 bytes, versionCode 31, versionName 0.4.1, SHA-256 `c70d486fc54400ca75413737d0e1e962f0358c37837852b84091864194711f65`.
- `limes-0.4.1-izzy-arm64.apk` — 81,161,119 bytes, versionCode 1027, versionName 0.4.1-izzy, SHA-256 `2190ab2e9d56287048d94e5090b1618f4c925f65eb72e7111c060da994201e35`.
