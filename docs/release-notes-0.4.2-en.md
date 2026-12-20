# Limes 0.4.2 — WebExtensions on Android

Release of 21 December 2026. A feature release on top of Limes 0.4.1: **WebExtensions arrive on Android** — signed Mozilla XPI add-ons can be installed from a file and run in the browser; real uBlock Origin 1.77.4 is verified. The WebContent pool is doubled to 16 slots, extension prompts raised from pages are routed correctly, and pending XPI files are cleaned up. All 0.4.1 fixes are included.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official release.

## What's new in 0.4.2

### WebExtensions on Android
- **Installing signed Mozilla add-ons.** Settings → Extensions → **Install from file** opens the system SAF file picker and accepts a signed Mozilla `.xpi`. The install dialog shows the add-on's name and version, the requested permissions and its signature; confirming installs the extension.
- **Manage extensions.** The Extensions screen lists installed add-ons and lets you **enable / disable / remove** them and **restart the browser**. Extension state is kept in the profile.
- **A real add-on works: uBlock Origin 1.77.4.** It installs from the signed Mozilla XPI, its filter lists load, and it blocks requests (script, image, subdocument) through `webRequest` / EasyList rules — verified on the device.
- **Room for extensions: the WebContent pool grows from 8 to 16 slots.** Background extension pages no longer take a slot away from the tab you are looking at. Busy slots are not reused, and pending XPI files left over from an interrupted install are cleaned up.
- **Extension prompts from pages are routed to the Extensions screen.** Prompts raised by a page (for example permission prompts) go to `ExtensionsActivity` instead of being lost or auto-accepted.
- Under the hood: an extension ownership predicate in LibWebView, the JNI `ExtensionsBridge`, the native `ExtensionsActivity` side, SAF install flow and prompt plumbing.

### All 0.4.1 fixes included
- **Russian TLS:** Russian Trusted Root CA and Russian Trusted Sub CA 2024 in `Base/res/certs/cacert.pem` (Sber, T-Bank, Alfa-Bank, VTB, RZD, Gosuslugi, Rosreestr, NSPK and more).
- **Rendering:** first-quad guard (no stale-frame mosaic or noisy bands on Google AI Mode), Skia swapchain surfaces created/destroyed only on the frame thread and presentation swapchain replacement on the frame thread (no Skia SIGTRAP under IME resize, no “image shrinks / disappears after focus”), batched rounded blits flushed before rejected quad-plan runs (visible VK modal).
- **Input:** OTP digits with Yandex Keyboard and Gboard — digits inserted as typed input, cumulative digit preedit and Backspace one digit at a time, committed prefix kept when letters and digits alternate.
- **Stability and media:** stale ALooper notifier callbacks after unregister are ignored (no crash after VK login/redirect); audio output-error fallback in MediaServer; sticky/z-order reorder in the actual tree planning with restored planning tests.
- **Content blocker:** Yandex Market exception for the `adSystem` scriptlet — market.yandex.ru loads completely.

## Known limitations
- **Only signed Mozilla XPI add-ons are accepted.** `allow_unsigned=false`; there is no developer toggle for unsigned extensions in the UI. Add-ons from the Chrome Web Store and CRX packages are not supported.
- **Extension permission prompt/review was not verified live.** The prompt/review flow has not been exercised end-to-end on a device.
- **Ozon antibot placeholder is still a known limitation.** TLS, network and rendering are fine; the Ozon challenge script loads and executes, but Ozon still answers with an incident placeholder page (“Looks like there is no connection… Refresh page”). This is a separate anti-bot/fingerprint task.
- **Orphan WebContent1 after a long SAF DocumentsUI session (~200 MB).** This is a separate LBSwap onResume bug and is not fixed in 0.4.2.
- **RuStore:** the 0.1.2 submission is still in moderation; 0.4.2 is distributed via GitHub and tenlux.tech.
- **Unchanged from 0.4.1 / 0.4.0:** Widevine/DRM is not supported; MediaCodec covers H.264/H.265/VP9 video and AAC audio (everything else goes through the FFmpeg fallback); scriptlet coverage is ~98.65%; Reader mode is heuristic and persisted for non-private tabs only; sandbox violation counting is off by default; six backing stores cost +29.7 MB Graphics / +27.7 MB total PSS versus the four-store build; ICU is trimmed to root/en/ru; the ImageDecoder service still does not start on the device (its seccomp filter is compile-checked only); password manager limits, no download speed limit, failed downloads restart from scratch, pull-to-refresh uses a scroll-delta estimate, and `Temporal.Duration.round()` throws `RangeError` near a time-zone transition that skips a whole day.

## Upgrade notes
- **Standard APK:** `limes-0.4.2-arm64.apk` — 82,722,619 bytes (78.9 MiB), versionName `0.4.2`, versionCode **32**, SHA-256 `578937d867abf79bf71b9f06d67687b78eee18523adabd730092299bfff577ca`. Built-in updater.
- **izzy build:** `limes-0.4.2-izzy-arm64.apk` — 82,722,167 bytes (78.9 MiB), versionName `0.4.2-izzy`, versionCode **1028**, SHA-256 `1342bdb1a852d16be725b80624e1c0cdcf0bffc425d4a905964457f8bece9a70`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); package `tech.tenlux.ladybird` is unchanged, so 0.4.2 installs over 0.4.1 with data kept.
- **Updater manifest:** `https://tenlux.tech/limes/latest.json` (canonical) and `https://tenlux.tech/ladybird/latest.json` (kept working for installed builds) now point to 0.4.2 (versionCode 32).
- **Unofficial build:** Limes 0.4.2 is an unofficial build based on the Ladybird engine (BSD-2-Clause). Not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Checksums
- `limes-0.4.2-arm64.apk` — 82,722,619 bytes, versionCode 32, versionName 0.4.2, SHA-256 `578937d867abf79bf71b9f06d67687b78eee18523adabd730092299bfff577ca`.
- `limes-0.4.2-izzy-arm64.apk` — 82,722,167 bytes, versionCode 1028, versionName 0.4.2-izzy, SHA-256 `1342bdb1a852d16be725b80624e1c0cdcf0bffc425d4a905964457f8bece9a70`.
