# Limes 0.4.4 — browser polish: no orphan WebContent1, User-Agent Limes/0.4.4

Release of 21 December 2026. A compact browser-polish release on top of Limes 0.4.3: the orphan WebContent1 helper left behind after a long SAF DocumentsUI session (~200 MB) is fixed, and the browser now reports the product token `Limes/0.4.4` while keeping the `Chrome/159.0.0.0 Mobile` compatibility token. Everything from 0.4.3, 0.4.2 and 0.4.1 is included.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official release.

## What's changed in 0.4.4

### No more orphan WebContent1 after a long SAF session
- **Root cause:** a stale `boundName` plus a resume rebind that spawned a helper without an IPC transport. Inactive bindings are now released, and only `Process::spawn` creates helpers; the real-death recovery path is unchanged.
- **Result:** after a long SAF DocumentsUI session (for example picking an `.xpi` in the system file picker) no extra WebContent1 helper is left behind — the ~200 MB orphan listed in the 0.4.3 known limitations is fixed.
- **Verified on the Moto G60s:** after a long SAF flow no extra WebContent1 process; VK, Google AI Mode and example.com pass.

### User-Agent: `Limes/0.4.4`, Chrome/159 Mobile kept
- The User-Agent product token is now **`Limes/0.4.4`**: `ENGINE_NAME` is `Limes` and the build version is aligned to 0.4.4 (`CMakeLists.txt` project VERSION 0.4.4 → `BROWSER_VERSION`), so the version in the UA matches the release.
- The compatibility token **`Chrome/159.0.0.0 Mobile`** (with the Safari token) is kept intact; Google AI Mode and other sites that rely on it keep working.

### All 0.4.3 / 0.4.2 / 0.4.1 features and fixes included
- **Extensions polish (0.4.3):** addons.mozilla.org catalog card and uBlock Origin link on the Extensions screen (AMO opens in a new Limes tab), install hint and warning; developer toggle “Allow unsigned extensions (for developers)” with an `AlertDialog` (off by default; `extensions.allow_unsigned`, `registry.set_allow_unsigned`); icons and descriptions read from installed XPI `manifest.json` (`__MSG_key__` via `_locales/messages.json`, raster icons over SVG, fallback a letter in a circle); uBlock Origin shows its red shield and “Finally, an efficient blocker…”.
- **WebExtensions on Android (0.4.2):** Settings → Extensions → **Install from file** (SAF) installs a signed Mozilla `.xpi`; enable / disable / remove / restart; real **uBlock Origin 1.77.4** blocks script, image and subdocument requests through `webRequest` / EasyList; **16 WebContent slots** (was 8); extension prompts from pages are routed to `ExtensionsActivity`; pending XPI files are cleaned up.
- **0.4.1 fixes:** Russian TLS (Russian Trusted Root CA + Sub CA 2024); rendering fixes (first-quad guard, Skia surfaces and swapchain only on the frame thread, batched rounded blits flush — visible VK modal); OTP input with Yandex Keyboard and Gboard; stale ALooper notifier guard; audio output-error fallback; planning reorder/tests; Yandex Market `adSystem` scriptlet exception.

## Known limitations
- **Ozon antibot placeholder is still a known limitation.** TLS, network and rendering are fine; the Ozon challenge script loads and executes, but Ozon still answers with an incident placeholder page (“Looks like there is no connection… Refresh page”). This is a separate anti-bot/fingerprint task.
- **RuStore:** the 0.1.2 submission is still in moderation; 0.4.4 is distributed via GitHub and tenlux.tech.
- **Extensions are limited to signed Mozilla XPI by default.** Unsigned extensions install only when the developer toggle “Allow unsigned extensions (for developers)” is enabled (off by default; it shows a warning dialog). Chrome Web Store and CRX packages are not supported. Permission prompt live flow, `can_review` / review flow and pending cleanup were not verified instrumentally.
- **Widevine/DRM is not supported.** Netflix and the paid tier of Kinopoisk will not play.
- **Not in this release:** H.264/H.265/VP9/AAC codec work and the decoder prototype are not part of 0.4.4.
- **Unchanged from 0.4.3 / 0.4.2 / 0.4.1 / 0.4.0:** MediaCodec covers H.264/H.265/VP9 video and AAC audio (everything else goes through the FFmpeg fallback); scriptlet coverage is ~98.65%; Reader mode is heuristic and persisted for non-private tabs only; sandbox violation counting is off by default; six backing stores cost +29.7 MB Graphics / +27.7 MB total PSS versus the four-store build; ICU is trimmed to root/en/ru; the ImageDecoder service still does not start on the device (its seccomp filter is compile-checked only); password manager limits, no download speed limit, failed downloads restart from scratch, pull-to-refresh uses a scroll-delta estimate, and `Temporal.Duration.round()` throws `RangeError` near a time-zone transition that skips a whole day.

## Upgrade notes
- **Standard APK:** `limes-0.4.4-arm64.apk` — 82,744,143 bytes (78.9 MiB), versionName `0.4.4`, versionCode **34**, SHA-256 `c38da765f4301455d9e25f56cb180fbdfbca08b920181c034b40731052ec210f`. Built-in updater.
- **izzy build:** `limes-0.4.4-izzy-arm64.apk` — 81,222,703 bytes (77.5 MiB), versionName `0.4.4-izzy`, versionCode **1030**, SHA-256 `404b2bbd4a9adf3a99411a3c79ba512f9bd13098e845076ad14b25e99e9dbec1`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); package `tech.tenlux.ladybird` is unchanged, so 0.4.4 installs over 0.4.3 with data kept.
- **Updater manifest:** `https://tenlux.tech/limes/latest.json` (canonical) and `https://tenlux.tech/ladybird/latest.json` (kept working for installed builds) now point to 0.4.4 (versionCode 34).
- **Unofficial build:** Limes 0.4.4 is an unofficial build based on the Ladybird engine (BSD-2-Clause). Not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Checksums
- `limes-0.4.4-arm64.apk` — 82,744,143 bytes, versionCode 34, versionName 0.4.4, SHA-256 `c38da765f4301455d9e25f56cb180fbdfbca08b920181c034b40731052ec210f`.
- `limes-0.4.4-izzy-arm64.apk` — 81,222,703 bytes, versionCode 1030, versionName 0.4.4-izzy, SHA-256 `404b2bbd4a9adf3a99411a3c79ba512f9bd13098e845076ad14b25e99e9dbec1`.
