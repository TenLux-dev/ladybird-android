# Limes (Ladybird for Android) 0.4.0 — new name, new engine, MediaCodec on Rust

Release of 20 December 2026. A big one: the browser gets its own name — **Limes** — with a new globe-and-orbit icon; the engine jumps from the 7 December upstream to **release/2026.51** (18 December 2026, ~2572 upstream commits) with our Android integration and renderer-v2 ported over; and the hardware media stack is rewritten from C++ to Rust — MediaCodec video (H.264/H.265/VP9) and audio (AAC) decoders, plus MediaServer grace/rebind. The APK stays light (~80 MB), the 120 Hz renderer-v2 survives the compositor rework, and the side menu (drawer) from 0.3.x is now the default navigation. The package id and the signing key do not change — 0.4.0 installs as an update over 0.3.5 and keeps your data.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

## Highlights

### New name: Limes
The browser is no longer "Ladybird for Android". The product name is now **Limes** (TenLux Limes) — from the Latin *limes*: a boundary, a frontier, the line you hold. The idea: a browser with its own borders — ads and trackers are cut at the edge (our own ad blocker and our own scriptlet library), the renderer runs sandboxed, and there is no Google ballast. The accent colour — lime — is the one bright note on dark green.
The name and logo are ours, not Ladybird's. The required wording stays everywhere: **"Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative."** The app, the site, the README and these notes carry it.

### New icon
A dark-green squircle carrying a globe: cream continents inside a cream ring, with a lime orbit wrapping the sphere — the far arc passes *behind* the globe, the near arc passes *in front* with a soft shadow. Full-colour for the app icon, RuStore card and GitHub avatar; simplified (globe + ring, no orbit) for favicons; ring + orbit only for the notification shade; monochrome white on dark, black on light. The brand book (`limes-brandbook-ded.md`) has the full rules; the short version: don't recolour, don't stretch, don't add shadows, don't use the continents without the ring or the orbit without the globe.

### New engine: release/2026.51
Upstream Ladybird moved from the 7 December snapshot (1a773c8ec6a9) to **release/2026.51** (tip 6ba5e96cb7, 18 December 2026) — roughly **2572 upstream commits**. Our Android integration and the renderer-v2 path were ported to the new compositor architecture; the build is green and the basic regression pass on the Moto G60s is clean.

### MediaCodec on Rust
The hardware media stack — video (H.264/H.265/VP9: synchronous ByteBuffer, CSD, VP9 lazy, MediaTek NAL fragmentation, flush/recreate, I420/semi-planar copy into VideoFramePool, timings, color tracker, Drop) and audio (AAC LC/SBR/PS: ASC/csd-0, float PCM request with fallback to 16-bit, reading the actual output format, input/output, EOS/drain, rebuild on ASC change, PCM→planar f32 AudioBlock) — is rewritten from C++ to Rust. MediaServer gains a 15 s grace window, multiple controllers and rebind. Verified on the Moto: an av page plays through `MediaCodecVideoDecoder` (`c2.mtk.avc.decoder`), an AAC file plays through our `MediaCodec (Android)` audio decoder (`c2.android.aac.decoder`), MP3 falls back to FFmpeg — no crashes.

### 120 Hz survives the engine jump
After the engine update, `cssanim.html?n=600` on the Moto G60s presents **118.9–119.9 fps** (LBSwap 117.9–120.3, rAF ~98) — our renderer-v2 (quad-plan, 6 backing stores, direct-alpha) was ported to the new compositor architecture. Presented frame rate stays around 120 fps.

### Side menu (drawer) is now the default
The bottom sheet is gone: navigation lives in a **right-side drawer** — groups Tabs / Navigation / Data / Site / Settings, all 17 actions, "Forward", themes, ru/en. Fix: a tab's history now shows the article's original URL after Reader mode, not `about:srcdoc`.

### Ad blocker, Reader mode, Sandbox in view (carried from 0.3.5, restated)
0.4.0 ships the 0.3.5 content work as part of the big release: the fixed Russian list (`ruAdListLocal`, the AdGuard Russian filter, since `ruadlist.txt` from adblockplus.org is not reachable from Russia), EasyPrivacy + AdGuard Russian/Annoyances/Cookie Notices next to EasyList, and the **first-party TenLux scriptlet library** (BSD-2-Clause, © 2026 TenLux) — 22 scriptlets, 13 aliases, ~98.65% coverage of `##+js(...)` rules in our lists — injected into the page's main world before page scripts run. **Reader mode** (Mozilla Readability, survives restarts, font/theme settings) and **"Sandbox in view"** (live processes, seccomp/W^X status, opt-in violation counters) are in the box.

## New engine

- Upstream base: 7 December 2026 (1a773c8ec6a9) → **release/2026.51**, tip 6ba5e96cb7, 18 December 2026 — ~2572 upstream commits.
- The Android integration (JNI glue, the app shell, the media stack) and the renderer-v2 path were carried forward; the build is green and the basic device regression (Moto G60s) passed.
- The ICU data stays trimmed to root/en/ru (+ en_US/en_GB/en_001/ru_RU); other locales fall back to root/English.
- What the engine jump does **not** bring: Widevine/DRM is still not supported (Netflix, the paid tier of Kinopoisk will not play), and extensions/plugins (uBO and the like) are still not wired up. Not promised, not hidden.

## MediaCodec on Rust

- **Video** — H.264/H.265/VP9: synchronous ByteBuffer with CSD, VP9 lazy, MediaTek NAL fragmentation, flush/recreate, I420/semi-planar copy into VideoFramePool, timings, color tracker, Drop.
- **Audio** — AAC LC/SBR/PS: ASC/csd-0, float PCM request with fallback to 16-bit, reading the *actual* output format, input/output, EOS/drain, rebuild on ASC change, PCM→planar f32 AudioBlock.
- **MediaServer** — 15 s grace, several controllers, rebind.
- **On the device:** av page → `MediaCodecVideoDecoder` (`c2.mtk.avc.decoder`); AAC file → our `MediaCodec (Android)` audio decoder (`c2.android.aac.decoder`); MP3 → FFmpeg fallback. No crashes.
- **Blacklist and generic fallback on Rust** — a decoder that fails is blacklisted for the lifetime of the process; the video and audio producers survive a decoder error and recreate a replacement (next decoder or FFmpeg) outside the lock while holding the last coded frame and codec configuration. Verified by fault injection on the Moto (test points `video-receive`, `video-output`, `audio-receive`): after the injected error the MediaCodec instance is released and playback continues through FFmpeg (1920×1080 video, AAC audio keeps playing), with no crashes or ANR.

## New name & icon

- Product name: **Limes** (TenLux Limes). "Ladybird for Android" is retired as a product name; the engine is still truthfully described as **based on the Ladybird engine** (BSD-2-Clause).
- Icon: dark-green squircle, cream continents in a cream ring, lime orbit (far arc behind the globe, near arc in front with a soft shadow). Colour, favicon, notification and monochrome variants per the brand book.
- The disclaimer wording is fixed and identical everywhere (About, README, site, store card, release notes): "Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative." In the app the "Unofficial build" row sits below the Engine row, in both languages.
- Package id `tech.tenlux.ladybird` and the signing key are **unchanged** — 0.4.0 installs over 0.3.5 with data kept. The label, icon, NTP/About, APK file name, site, GitHub and socials change; the id, key and providers do not (see Upgrade notes).
- Name collisions, for the record: an Italian magazine "Limes" ships a Google Play app (`it.android.limes`), and "Lime browser" exists (`com.lemon.lime`) — so the store signature is always "TenLux Limes" / "Limes Browser — based on the Ladybird engine", never bare "Lime" or a green lime-ball icon. Our lime is the orbit, not a fruit.

## Changed

- **Name and branding** — Limes everywhere: app label, icon, About/NTP, site, GitHub avatar and Releases, RuStore card, socials. Old URLs redirect; the old name is kept in "formerly known as" for two or three releases, not forever.
- **Engine** — release/2026.51 (see above).
- **Media stack** — MediaCodec video/audio on Rust, MediaServer grace/rebind (see above).
- **Navigation** — the right-side drawer replaces the bottom sheet: groups Tabs / Navigation / Data / Site / Settings, all 17 actions, "Forward", themes, ru/en.
- **History fix** — after Reader mode, a tab's history shows the article's original URL, not `about:srcdoc`.
- **120 Hz** — renderer-v2 (quad-plan, 6 backing stores, direct-alpha) ported to the new compositor; 118.9–119.9 fps presented (LBSwap 117.9–120.3) on the Moto G60s (`cssanim.html?n=600`), rAF ~98.
- **From 0.3.5, restated for completeness:** ad blocker with the fixed RU list and the first-party scriptlet library (22 scriptlets, 13 aliases, ~98.65% coverage); Reader mode with restart survival and font/theme settings; "Sandbox in view" with opt-in violation counters; the About disclaimer row in both languages; the JS-bridge timeout is parametric and `loadHtml` is exposed to Kotlin.

## Fixes

- Engine rebased onto release/2026.51 (~2572 upstream commits) with the Android integration and renderer-v2 ported; build green, basic Moto regression clean.
- **Media on 2026.51:** the MediaServer lifecycle registry holds strong references to controllers again (like upstream's thread-local `CONTROLLER`) — without it the controller connection was closed immediately and video/audio never started.
- **Compositor on 2026.51:** `SkiaPainter::draw_cached_raster_run` passes only the command payload to `play_command_bytes`, without the 8-byte record header — otherwise drawing cached raster records (for example on Habr) hit `VERIFICATION FAILED` and then ANR.
- Hardware media path rewritten to Rust (MediaCodec video H.264/H.265/VP9, audio AAC; MediaServer grace 15 s / multiple controllers / rebind); MP3 via FFmpeg fallback; no crashes on the device.
- 120 Hz renderer-v2 carried over to the new compositor architecture (presented 118.9–119.9 fps, LBSwap 117.9–120.3 on the Moto G60s).
- Drawer navigation: bottom sheet replaced, all 17 actions present, "Forward", themes, ru/en.
- Tab history after Reader mode shows the original article URL, not `about:srcdoc`.
- Carried from 0.3.5: RU adblock list id fix (`ruAdListLocal`) and list migration on startup; scriptlet injection into the main world; Reader restart survival and session caps; sandbox stats screen and opt-in counters; parametric JS-bridge timeout + `loadHtml` JNI; the unofficial-build disclaimer row in both languages.

## Known limitations

- **Widevine/DRM is not supported.** Netflix and the paid tier of Kinopoisk will not play. Not promised.
- **MediaCodec covers H.264/H.265/VP9 video and AAC audio.** Everything else (MP3, AV1, …) goes through the FFmpeg fallback. The blacklist/fallback is implemented and verified on injected errors; an audio output-error fallback (`write_next_block`) was not added.
- **Extensions and plugins (uBO and the like) are not wired up.** Not promised.
- **Scriptlet coverage is ~98.65%, not 100%** (carried from 0.3.5): 5199 of 5270 `##+js(...)` rules in the enabled lists resolve; the rest are skipped.
- **Reader mode is heuristic** — `http(s)` pages only, not the start page; session persistence for non-private tabs only, with per-tab/total caps; Habr header cleanup is `habr.com`-only.
- **Sandbox violation counting is off by default** — only fatal SIGSYS traps are recorded unconditionally; the seccomp filters remain a minimal W^X + deny-list mitigation, not a full allow-list sandbox.
- **Unchanged from 0.3.x:** six backing stores cost +29.7 MB Graphics / +27.7 MB total PSS in the Compositor process versus the four-store build; 120 fps presented is measured on the Moto G60s with `cssanim.html?n=600`; ICU trimmed to root/en/ru; the ImageDecoder service still does not start on the device (its seccomp filter is compile-checked only); password manager limits, no download speed limit, failed downloads restart from scratch, pull-to-refresh uses a scroll-delta estimate, and `Temporal.Duration.round()` throws `RangeError` near a time-zone transition that skips a whole day.
- **A rare visual glitch (known issue).** During fast scrolling or a fling on some pages (seen on about.instagram.com and in Google AI Mode), parts of the previous frame or noisy background bands can remain on screen; usually they disappear after the next touch or scroll (on the Tecno they sometimes stay until the next scroll). If you catch this glitch and it repeats — please send the steps to reproduce, the page URL, your device model and a screenshot to the GitHub issues: https://github.com/TenLux-dev/ladybird-android/issues (or the VK community messages).
- **This is not an official Ladybird release.** The name, the logo and the build are TenLux's; the engine is Ladybird's (BSD-2-Clause). The disclaimer says so everywhere.

## Verification (Moto G60s, 0.4.0 release candidate)

- Cold start via `am start -W` (Habr URL) — about 1.4 s; Habr loads, drawer and Reader work: `LadybirdReader: extracted ms=149 … length=6753`; the tab history shows `https://habr.com/ru/companies/haulmont/articles/1011468/`, without `about:srcdoc`.
- 120 Hz (`cssanim.html?n=600`): presented 118.9–119.9 fps, LBSwap 117.9–120.3, rAF ~98.
- Scriptlets — PASS (`scriptlet (inline)=true`, `typeof=boolean`, `css=none`, `(load)=true`, `(timer)=true`); the original `adguardCookies.txt` was restored (SHA-256 `c71543c2…`).
- "Sandbox in view" — 7 protections on, processes and violations screen works (0 violations).
- About: Limes label, tagline, disclaimer and engine row in place; Limes is found in the launcher with the new icon.
- Media: H.264 video 1920×1080 plays through `c2.mtk.avc.decoder`, AAC through `c2.android.aac.decoder`; fault injection `video-receive`, `video-output`, `audio-receive` — PASS (after the error MediaCodec is released, playback continues through FFmpeg, no crashes).
- Final-run log: 2411 lines — 0 FATAL / 0 SIGSEGV / 0 SIGABRT / 0 ANR / 0 VERIFICATION FAILED.
- APK: `limes-0.4.0-arm64.apk`, versionCode 30, versionName 0.4.0; size and SHA-256 in Checksums.

## Upgrade notes

- **Package id and key: unchanged.** `tech.tenlux.ladybird`, the same TenLux release certificate as 0.3.5 — 0.4.0 installs as an update over 0.3.5 with bookmarks, history, sessions and settings kept. Nothing in the data path is migrated by this release except what 0.3.5 already migrated (adblock list set) — the id change is deliberately *not* happening.
- **APK:** `limes-0.4.0-arm64.apk`, versionCode 30, versionName 0.4.0, size 82 760 534 bytes, SHA-256 `23080b7b85fc6d6b77b218d07bb181f9ddb16ed2dd0829a2b3a9810670f2cde6`. Built-in updater; the manifest `https://tenlux.tech/ladybird/latest.json` (kept working for installs in the wild) and the new canonical `https://tenlux.tech/limes/latest.json` point to 0.4.0.
- **The label and icon change; the id does not.** In the launcher you will see "Limes" with the new globe-and-orbit icon — the app underneath is the same one, same package, same key, data intact.
- **Old name, for a while.** The README, these notes and the site say "formerly Ladybird for Android (0.3.x)" so people searching the old name still find us; in the app the name is already Limes.
- **Unofficial build:** TenLux Limes 0.4.0 is an unofficial build based on the Ladybird engine (BSD-2-Clause). Not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Checksums

- `limes-0.4.0-arm64.apk` — 82 760 534 bytes, versionCode 30, versionName 0.4.0, SHA-256 `23080b7b85fc6d6b77b218d07bb181f9ddb16ed2dd0829a2b3a9810670f2cde6`.
- izzy build: **`limes-0.4.0-izzy-arm64.apk`** — 81,156,203 bytes (77.4 MiB), versionName 0.4.0-izzy, versionCode 1026, SHA-256 `dca452c4a34cbb143116827701d2ca0812e2cc0cfa04ddc289f21603452bbf81`; separate build without the built-in updater (`IZZY_BUILD=true`), updates via F-Droid; same TenLux certificate, native libraries identical to the standard build. Built from the 0.4.0 release tree (native build reused from the standard 0.4.0 RC; only the izzy flavour configuration differs, izzy versionCode 1026).

## Credits / Disclaimers

- **Engine:** Ladybird (Ladybird Browser Initiative), BSD-2-Clause — "Copyright (c) 2018-present, the Ladybird developers". Our 240+ patches to the engine are BSD-2-Clause too and cannot be relicensed; the upstream copyright notice and the license text stay in the build and the repo.
- **Our work:** the Android shell, the UI, the skins, the site, the name and the Limes logo are TenLux originals — © 2026 TenLux, under the product's own terms, not under the engine's BSD. `NOTICE`: "Portions © 2026 TenLux. Ladybird engine © 2018-present the Ladybird developers, BSD-2-Clause."
- **Third-party notices:** bundled components keep their own licenses in `NOTICE`/the EULA — FFmpeg under LGPL 2.1+ (object files for relinking available on request), Mozilla Readability 0.6.0 (Apache-2.0) in `res/raw` with its notice, the adblock-rust engine and filter lists from their providers (EasyList/EasyPrivacy from easylist.to; Russian/Annoyances/Cookie lists from filters.adtidy.org). The scriptlet library is ours, BSD-2-Clause, no third-party scriptlet code.
- **Trademarks:** "Ladybird" and the Ladybird logo are trademarks of the Ladybird Browser Initiative; used here only to identify the engine this browser is based on. "Limes" and the globe-and-orbit icon are TenLux marks. Not an official Ladybird release; not affiliated with the Ladybird Browser Initiative.
- **Studio:** TenLux. Site: tenlux.tech — the product page is **https://tenlux.tech/limes/** (formerly /ladybird/). Sources: GitHub `TenLux-dev/ladybird-android` (BSD-2-Clause + NOTICE "Portions © 2026 TenLux").