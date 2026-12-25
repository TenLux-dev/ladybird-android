# Limes 0.4.3 — extensions polish: AMO, unsigned developer mode, icons

Release of 21 December 2026. A polish release on top of Limes 0.4.2: the Extensions screen links to the Mozilla add-ons catalog (addons.mozilla.org), a developer toggle allows unsigned extensions (off by default), and installed add-ons show real icons and descriptions from their XPI manifest. Everything from 0.4.2 and 0.4.1 is included.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official release.

## What's new in 0.4.3

### Extensions on Android: polish
- **Extension catalog: addons.mozilla.org.** The Extensions screen now has a card/link **“Extension catalog — addons.mozilla.org”** (`https://addons.mozilla.org/ru/firefox/extensions/`), a link **“uBlock Origin on addons.mozilla.org”**, and a hint: *choose an add-on → download the `.xpi` → come back → Install from file…*. A warning reminds that only signed Mozilla XPI add-ons are supported and Chrome Web Store / CRX is not. AMO opens in a new Limes tab via `EXTRA_OPEN_URL_NEW_TAB` (`onNewIntent` / `onCreate`).
- **Developer toggle: allow unsigned extensions.** New toggle **“Allow unsigned extensions (for developers)”** with an `AlertDialog` warning; JNI `isAllowUnsigned` / `setAllowUnsigned` → Settings `extensions.allow_unsigned` persisted and `registry.set_allow_unsigned`. **Off by default.** With the toggle enabled, an unsigned `lbpilot.xpi` installs, works and survives a restart; with it disabled, an unsigned XPI is rejected. Signed uBlock Origin 1.77.4 installs as before.
- **Icons and descriptions from `manifest.json`.** For installed XPI add-ons the Extensions screen reads the icon and description from `manifest.json` inside the ZIP: `__MSG_key__` strings are resolved via `_locales/messages.json`, raster icons are preferred over SVG, and the fallback is a letter in a circle. Broken ZIP/manifest files do not crash the UI. uBlock Origin shows its red shield and the description “Finally, an efficient blocker…”.
- **Regression checks:** the VK modal passes (~24 s), example.com is OK, the uBlock toggle on/off works, and FATAL/ANR/SIGTRAP/VERIFICATION counts are 0.

### Still here from 0.4.2
- **WebExtensions on Android:** Settings → Extensions → **Install from file** (SAF) installs a signed Mozilla `.xpi`; enable / disable / remove / restart; real **uBlock Origin 1.77.4** blocks script, image and subdocument requests through `webRequest` / EasyList; **16 WebContent slots** (was 8) so background extension pages do not take the visible tab's slot; extension prompts from pages are routed to `ExtensionsActivity`; pending XPI files are cleaned up.

### All 0.4.1 fixes included
- **Russian TLS:** Russian Trusted Root CA and Russian Trusted Sub CA 2024 in `Base/res/certs/cacert.pem`.
- **Rendering:** first-quad guard (no stale-frame mosaic or noisy bands on Google AI Mode); Skia swapchain surfaces created/destroyed only on the frame thread and presentation swapchain replacement on the frame thread (no Skia SIGTRAP under IME resize, no “image shrinks / disappears after focus”); batched rounded blits flushed before rejected quad-plan runs (visible VK modal).
- **Input:** OTP digits with Yandex Keyboard and Gboard — digits inserted as typed input, cumulative digit preedit and Backspace one digit at a time, committed prefix kept when letters and digits alternate.
- **Stability and media:** stale ALooper notifier callbacks after unregister are ignored (no crash after VK login/redirect); audio output-error fallback in MediaServer; sticky/z-order reorder in the actual tree planning with restored planning tests.
- **Content blocker:** Yandex Market exception for the `adSystem` scriptlet — market.yandex.ru loads completely.

## Known limitations
- **Only signed Mozilla XPI add-ons are accepted by default.** Unsigned extensions install only when the developer toggle “Allow unsigned extensions (for developers)” is enabled (off by default; it shows a warning dialog). Chrome Web Store and CRX packages are not supported. Signed uBlock Origin 1.77.4 installs as before.
- **Not verified instrumentally:** permission prompt live flow, `can_review` / review flow and pending cleanup.
- **Ozon antibot placeholder is still a known limitation.** TLS, network and rendering are fine; the Ozon challenge script loads and executes, but Ozon still answers with an incident placeholder page (“Looks like there is no connection… Refresh page”). This is a separate anti-bot/fingerprint task.
- **Orphan WebContent1 after a long SAF DocumentsUI session (~200 MB).** This is a separate LBSwap onResume bug and is not fixed in 0.4.3.
- **RuStore:** the 0.1.2 submission is still in moderation; 0.4.3 is distributed via GitHub and tenlux.tech.
- **Not in this release:** H.264/H.265/VP9/AAC codec work and the decoder prototype are not part of 0.4.3.
- **Unchanged from 0.4.2 / 0.4.1 / 0.4.0:** Widevine/DRM is not supported; MediaCodec covers H.264/H.265/VP9 video and AAC audio (everything else goes through the FFmpeg fallback); scriptlet coverage is ~98.65%; Reader mode is heuristic and persisted for non-private tabs only; sandbox violation counting is off by default; six backing stores cost +29.7 MB Graphics / +27.7 MB total PSS versus the four-store build; ICU is trimmed to root/en/ru; the ImageDecoder service still does not start on the device (its seccomp filter is compile-checked only); password manager limits, no download speed limit, failed downloads restart from scratch, pull-to-refresh uses a scroll-delta estimate, and `Temporal.Duration.round()` throws `RangeError` near a time-zone transition that skips a whole day.

## Upgrade notes
- **Standard APK:** `limes-0.4.3-arm64.apk` — 82,740,455 bytes (78.9 MiB), versionName `0.4.3`, versionCode **33**, SHA-256 `b830c1d32f431e4855e054717e8866d3c0dc2b983ec05b37d078f33ad28cd94f`. Built-in updater.
- **izzy build:** `limes-0.4.3-izzy-arm64.apk` — 82,740,003 bytes (78.9 MiB), versionName `0.4.3-izzy`, versionCode **1029**, SHA-256 `d437a757d3bd83698603f22b86a439e051adee34b4b14d3ea90d2675859fb970`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); package `tech.tenlux.ladybird` is unchanged, so 0.4.3 installs over 0.4.2 with data kept.
- **Updater manifest:** `https://tenlux.tech/limes/latest.json` (canonical) and `https://tenlux.tech/ladybird/latest.json` (kept working for installed builds) now point to 0.4.3 (versionCode 33).
- **Unofficial build:** Limes 0.4.3 is an unofficial build based on the Ladybird engine (BSD-2-Clause). Not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Checksums
- `limes-0.4.3-arm64.apk` — 82,740,455 bytes, versionCode 33, versionName 0.4.3, SHA-256 `b830c1d32f431e4855e054717e8866d3c0dc2b983ec05b37d078f33ad28cd94f`.
- `limes-0.4.3-izzy-arm64.apk` — 82,740,003 bytes, versionCode 1029, versionName 0.4.3-izzy, SHA-256 `d437a757d3bd83698603f22b86a439e051adee34b4b14d3ea90d2675859fb970`.
