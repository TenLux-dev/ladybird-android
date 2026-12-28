![Limes — Android browser on the Ladybird engine](docs/images/limes-social-1280x640.png)

# Limes (formerly Ladybird for Android)

**Limes** (TenLux Limes) is an independent browser from [TenLux](https://tenlux.tech), built on the
[Ladybird](https://ladybird.org) engine — the independent engine with its own HTML/CSS (LibWeb) and
JavaScript (LibJS) implementations, not Chromium and not WebKit. The product was called
**Ladybird for Android** up to 0.3.5; 0.4.0 introduces the new name and the globe-and-orbit icon.
The engine stays truthfully described as the Ladybird engine (BSD-2-Clause).

**Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.**
This is an **alpha** made by [TenLux](https://tenlux.tech), a small studio in Khabarovsk. It is not
an official Ladybird project and we do not speak for the Ladybird developers. See [NOTICE](NOTICE)
and the [brand book](docs/brandbook.en.md) ([Russian version](docs/brandbook.md)).

[![Patch series](https://github.com/TenLux-dev/ladybird-android/actions/workflows/patch-series.yml/badge.svg)](https://github.com/TenLux-dev/ladybird-android/actions/workflows/patch-series.yml)
* Latest release: **Limes 0.5.9** (28 December 2026) — [release v0.5.9](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.9) — **security patch**, standard + izzy (vc57 / izzy vc1049; 0.5.8.1 + #19920 Referer + #20378 HSTS trailing dot; perf/UI unchanged).
  Standard APK `limes-0.5.9-arm64.apk`: 95,651,027 bytes (95.7 MB), versionCode 57, versionName 0.5.9, SHA-256 `1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20`; izzy `limes-0.5.9-izzy-arm64.apk`: 95,650,523 bytes (95.7 MB), versionCode 1049, versionName 0.5.9-izzy, SHA-256 `453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33` (no built-in updater; F-Droid).
  Security 0.5.9: installs over 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 and 0.5.6 with data kept. #19920: an extension's URL is no longer sent as the Referer; #20378: HSTS now applies to trailing-dot names (example.com.). QA 0.5.9 (q4-qa, Moto/Tecno): 13 pages 744 pass / 0 fail (Moto and Tecno), x500 105.0 fps on the Moto / 59.6 fps on the Tecno, tenlux scroll 9/9 good (8.33–8.35 ms, p95 16.7), wiki fast-scroll 6/6 (8.33–8.34, p95 8.47–8.55), izzy install/launch ✓, FATAL/ANR 0.
* Product page and APK: <https://tenlux.tech/limes/> (English: <https://tenlux.tech/limes/en/>). The old
  <https://tenlux.tech/ladybird/> and <https://tenlux.tech/ladybird/en/> redirect (301) to the new pages;
  old release notes and downloads remain under `/ladybird/release-0.3.x/` and `/ladybird/download/`.
* Release notes: English in [CHANGELOG.md](CHANGELOG.md) and [release-notes-0.5.9.en.md](docs/release-notes-0.5.9.en.md);
  Russian notes are separate files: [0.5.9](docs/release-notes-0.5.9-ru.md), [0.5.8.1](docs/release-notes-0.5.8.1-ru.md), [0.5.8](docs/release-notes-0.5.8-ru.md), [0.5.7](docs/release-notes-0.5.7-ru.md), [0.5.6](docs/release-notes-0.5.6-ru.md), [0.5.5](docs/release-notes-0.5.5-ru.md), [0.5.4](docs/release-notes-0.5.4-ru.md), [0.5.3](docs/release-notes-0.5.3-ru.md), [0.5.2](docs/release-notes-0.5.2-ru.md), [0.5.1](docs/release-notes-0.5.1-ru.md), [0.5.0](docs/release-notes-0.5.0-ru.md), [0.4.9](docs/release-notes-0.4.9-ru.md), [0.4.8](docs/release-notes-0.4.8-ru.md), [0.4.7](docs/release-notes-0.4.7-ru.md), [0.4.6](docs/release-notes-0.4.6-ru.md), [0.4.5](docs/release-notes-0.4.5-ru.md), [0.4.4](docs/release-notes-0.4.4-ru.md), [0.4.3](docs/release-notes-0.4.3-ru.md), [0.4.2](docs/release-notes-0.4.2-ru.md), [0.4.1](docs/release-notes-0.4.1-ru.md), [0.4.0](docs/release-notes-0.4.0-ru.md), [0.3.5](docs/release-notes-0.3.5-ru.md), [0.3.4](docs/release-notes-0.3.4-ru.md), [0.3.3](docs/release-notes-0.3.3-ru.md), [0.3.2](docs/release-notes-0.3.2-ru.md), [0.3.1](docs/release-notes-0.3.1-ru.md), [0.3.0](docs/release-notes-0.3.0-ru.md), [0.2.11](docs/release-notes-0.2.11-ru.md), [0.2.10](docs/release-notes-0.2.10-ru.md), [0.2.9](docs/release-notes-0.2.9-ru.md), [0.2.8](docs/release-notes-0.2.8-ru.md), [0.2.7](docs/release-notes-0.2.7-ru.md), [0.2.6](docs/release-notes-0.2.6-ru.md), [0.2.5](docs/release-notes-0.2.5-ru.md), [0.2.4](docs/release-notes-0.2.4-ru.md), [0.2.3](docs/release-notes-0.2.3-ru.md), [0.2.2](docs/release-notes-0.2.2-ru.md)
* License: BSD-2-Clause for the engine and our patches to it; the Limes name, icon, UI and site are TenLux originals — see [NOTICE](NOTICE)

**Full source code:** the [`android` branch](https://github.com/TenLux-dev/ladybird-android/tree/android) is the complete Limes 0.5.4 source tree (Ladybird engine, Limes patches, Android UI) and is the repository's default branch. This `main` branch keeps the docs and the historical 0.4.5 patch series.

## What Limes can do

Limes is an independent Android browser from TenLux built on the Ladybird engine (LibWeb + LibJS) — no Chromium, WebView or WebKit. It is an unofficial build: not affiliated with the Ladybird Browser Initiative and not an official Ladybird release.

- Tabs, groups and private — A tab switcher with an active-tab preview, groups, pinned tabs and tab search; recently closed (up to 25) and private (Incognito) tabs — private tabs are never written to the session or history and never offer to save passwords.
- Bookmarks, history, downloads — Bookmarks with editing, reordering, live search and HTML/JSON import/export; History and Recently closed in the menu; downloads with pause, resume and cancel, 1/2/4/Auto threads and resume after a restart.
- Built-in ad and tracker blocking — EasyList, filter lists and scriptlets work without extensions; plus Secure DNS with blocking presets AdGuard DNS and HaGeZi Root (DoH, kill-switch on by default).
- Firefox extensions — Signed Mozilla .xpi add-ons — for example uBlock Origin from addons.mozilla.org: install from file, enable/disable, extension popup in the bottom bar, updates via AMO. Chrome Web Store and CRX are not supported.
- Translation and Reader — On-device translation of selected text (ML Kit, ru↔en; Google Play Services required). Reader powered by Mozilla Readability: clean text, A−/A+, auto/light/sepia/dark themes, Share; survives a restart.
- Scrollbar: System, Classic, Minimal — “Scrollbar style” is a three-state cycle: Classic draws the groove and highlight along the gutter; “Minimal” puts a 2 px groove and a 1 px highlight inside the 12 px pill thumb, centred, with no long track line; the palette comes from the site background, CSS scrollbar-color is respected.
- Landscape and smoothness — honestly about 120 Hz — Tecno landscape is fixed: auto-FIFO + swapchain recreate; fling decay by wall time (W2b); portrait 110–114 fps (ref 120), landscape fps is lower (20→8 after rotation, not optimised). On the Moto G60s, 120 Hz fast scrolling can produce stripes/broken glyphs (workaround: 60 Hz); the Tecno KL7 is 60 Hz.
- DNS auto-retry and auto-hiding bar — When DoH is down — up to 3 automatic reloads (1.5/4/8 s) before the stub; once the network is back, the page reloads by itself. The address bar slides away after 6 s of inactivity and returns on a page tap or an upward scroll; it is not hidden while typing or with the keyboard open.
- Ladybird engine and WebGPU — Our own engine (LibWeb + LibJS, JIT), no Chromium, WebView or WebKit. WebGPU on Android: MSAA 4×, depth24plus, compute — a simplified implementation, not the full spec (tested on the Moto G60s).
- RU/EN, themes and zoom — English and Russian UI (in-app switch), AMOLED / Sailor Dark / Sailor Paper themes with an accent colour, per-site zoom 50–300%, desktop-site mode and the optional TenVault password bridge.

Site: [tenlux.tech/limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)) · Download: [limes-0.5.8.1-arm64.apk](https://tenlux.tech/limes/download/limes-0.5.8.1-arm64.apk) · Release notes: [release-0.5.8.1](https://tenlux.tech/limes/release-0.5.8.1/) · Source: [TenLux-dev/ladybird-android](https://github.com/TenLux-dev/ladybird-android) · [GitHub release v0.5.8.1](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.8.1)

## Why Limes is different

- **A real engine, not a WebView shell.** Limes runs the Ladybird engine (LibWeb for HTML/CSS, LibJS for JavaScript) in its own Android services behind bound-service IPC. It is not Chromium, not Android WebView and not WebKit.
- **WebGPU on Android, measured on a phone.** 0.5.4: MSAA 4× on a per-canvas pool (9 MSAA canvases, PASS 14/14, pixel check 9/9; cap 32), depth24plus + MSAA 4× (PASS 4/4), compute in production (PASS 8/8; workgroup 256; sum 1,578,496). Tested on a Moto G60s (Mali-G76 MC4); see the scope caveats in [Known limitations](#known-limitations).
- **Everyday browser features.** Tabs (search, groups, pins), bookmarks (edit, reorder, live search), private tabs, extensions (signed Mozilla XPI; uBlock Origin from AMO), per-site zoom 50–300% (0.5.4), built-in ad/tracker blocking, optional TenVault password bridge, desktop-site mode, dark themes, English/Russian UI.
- **A dedicated test workbench.** Host Test262 on the JIT build: **53,530 passed / 579 failed / 2 skipped / 0 errors**, per-file diff 0 (0.5.4). Synthetic tests and GPUScore Web 4.0 live at [tenlux.tech/limes/lab](https://tenlux.tech/limes/lab/).

## Screenshots

| Start page | GitHub | Fullscreen video |
|---|---|---|
| ![Start page](screenshots/01-start.png) | ![GitHub](screenshots/02-github.png) | ![Fullscreen video](screenshots/03-fullscreen.png) |

## What the numbers say (short version)

| Test | Result | Notes |
|---|---|---|
| Test262, host JIT (0.5.4) | **53,530 / 579 / 2 / 0** (passed / failed / skipped / errors), per-file diff 0 | LibJS unchanged from 0.5.3 |
| WebGPU 0.5.4 (Moto G60s) | MSAA pool 14/14 + pixel check 9/9; depth 4/4; compute 8/8 | scope: 9 of 32 canvases; depth without stencil; offscreen compute, no storage textures |
| x500 (0.5.4, Moto G60s) | 95.2 / 87.4 / 103.2 fps hot; 105.8 / 101.1 / 104.1 cold | noisy / throttling; FENCE clean; not a guaranteed 100+ |

**Honest caveats:** Limes is alpha. 0.5.4 MSAA was verified on a Moto G60s only; MSAA was exercised on 9 of 32 canvases; depth is without stencil; compute has no storage textures / shared memory / indirect dispatch. See [Known limitations](#known-limitations) and the [0.5.4 release notes](https://tenlux.tech/limes/release-0.5.4/en/).


## Feedback

Нашли баг или есть идея? Откройте [Issue](https://github.com/TenLux-dev/ladybird-android/issues/new/choose) — шаблоны помогут собрать нужные детали — или начните [Discussion](https://github.com/TenLux-dev/ladybird-android/discussions): это лучший способ повлиять на разработку. Для срочного — [VK](https://vk.com/tenlux.tech) или [сайт](https://tenlux.tech/ladybird/).

Found a bug or have an idea? [Open an issue](https://github.com/TenLux-dev/ladybird-android/issues/new/choose) — the templates will guide you — or [start a discussion](https://github.com/TenLux-dev/ladybird-android/discussions): it is the best way to influence development. For anything urgent, use [VK](https://vk.com/tenlux.tech) or the [website](https://tenlux.tech/ladybird/).

## CI

Every push runs the [patch series workflow](.github/workflows/patch-series.yml): it clones the
upstream Ladybird history, checks out the pinned commit the port is based on, and applies every
patch from `patches/` with `git am`. If the series stops applying, the badge turns red.

## What works

* Modern websites: GitHub, Wikipedia, Habr, Ozon, Avito, Kinopoisk, and most others we tried.
* Bookmarks, a private tab mode (no history, favicons or session), and ad/tracker blocking with EasyList.
* Password manager: a local vault encrypted with AES-256-GCM, the key held in the Android Keystore and
  unlocked by biometrics or the device PIN/pattern/password; save/update prompts, a password pill that fills
  saved logins, "Never for this site" with a management list in the vault, a password generator, editing and
  deleting entries, encrypted JSON export/import (PBKDF2-HMAC-SHA256 + AES-256-GCM) plus plain JSON/CSV,
  and a TenVault backend contract stub. Private tabs never save or offer passwords.
* A feedback row in Settings → About: report a bug (GitHub issues), Discussions, VK and the website.
* Secure DNS with DNS-over-TLS to Cloudflare, Google, Quad9 or a custom `host:port` server, or DNS-over-HTTPS
  to Cloudflare, Google or Quad9; the kill-switch is on by default, falling back to the system DNS is optional,
  and a failed load under the kill-switch shows a "Secure DNS is unavailable" screen.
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
* A Home button on the bottom bar next to Reload, and pull-to-refresh at the top of the page (0.3.2 fixes a
  pull-up-after-scrolling-down misfire).
* Dark Lucent UI, English and Russian localization with an in-app language switch.
* A changelog window: the app reads `changelog.json` from the release before installing and shows a
  one-time "what's new" window after an update.
* GPU compositor fixes: sticky headers stay above fixed/viewport-anchored banners, and animated ad
  iframes/canvas creatives no longer jump over the header or stick while scrolling.
* Desktop site mode: switches the page process user agent and viewport to get the full site.
* In-app updates from the project's own site (no store listing): a `latest.json` manifest plus a
  SHA-256-checked APK, installed through the system installer.

## Release notes

**Limes 0.5.9** (28 December 2026, [release v0.5.9](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.9)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.9 — security update (28 December 2026): 0.5.8.1 plus two cherry-picks from upstream Ladybird — **#19920** “LibFetch: Never use the URL of an extension as a referrer” (an extension's URL is no longer sent to sites as the Referer, nor to `document.referrer`: before, every site an extension requested something from, linked to or opened got its address with a unique per-profile ID, which could be used to recognise the user and to reject requests with an unknown referer; local schemes like blob:/data: were already excluded, now the extension scheme is too; an extension can still set the Referer through webRequest) and **#20378** “LibHTTP+LibWeb+LibWebView: Apply HSTS to names with a trailing dot” (HSTS, including the preload list, now applies to `example.com.` as well: before, `http://example.com./` bypassed the HSTS upgrade and the connection went over plain HTTP; the trailing dot is dropped before lookup and storage, saved policies under a dotted name are migrated to the canonical one; cookies are not affected). Performance and UI are unchanged; no CVE is claimed (the upstream PRs carry none). **Two builds: standard (vc57 / 0.5.9) and izzy (vc1049 / 0.5.9-izzy, without the built-in updater, updates via F-Droid).** **The composition is 0.5.8.1** — landscape fix, “Минимал” scrollbar, W2b, DNS auto-retry, address-bar auto-hide (6 s), B3.1/B3.4a/B3.5, rv2off G57 gate, inline-clip-local, scroll-shift/dirty opt-in, upstream 2026.53, present-auto, DNS curtain, close-all, new-tab, Q1 42.2 ms, int32 p4 75.3/74.8 ms, the 0.5.6 pre-release UX package and the 0.5.5 base. **QA:** 0.5.9 (q4-qa): 13 pages 744 pass / 0 fail, crash 0 (Tecno, secpicks); the 0.5.8/cand15 and 0.5.8.1 smoke numbers remain valid. **Known issues:** Moto 120 Hz fast-scroll race (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met. **Not in 0.5.9:** the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; the BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A. Unofficial build based on the Ladybird engine; not affiliated with the Ladybird Browser Initiative.

* **0.5.9 — security update: two cherry-picks from upstream Ladybird and nothing else.** #19920 (`d90fa31f3c6c`) — an extension's URL is no longer used as a Referer (Referer header and `document.referrer`); before, sites could recognise the user by the extension's per-profile address and reject unknown referers; `webRequest` can still set the Referer. #20378 (`0a57ea0c1280`) — HSTS (including the preload list) now applies to names with a trailing dot (`example.com.`): before, `http://example.com./` bypassed the HSTS upgrade and went over plain HTTP; saved dotted policies are migrated, cookies are not affected. Performance and UI are unchanged; no CVE claimed; composition = 0.5.8.1 (`5ba3b4cf6d1`). Release commit `88d40078ff45` (`feat/059-security-picks`; test-versionName `f6bcc94c40f5`).
* **Builds.** Standard `limes-0.5.9-arm64.apk` — 95,651,027 bytes (95.7 MB), versionCode 57, versionName 0.5.9, SHA-256 `1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20`; izzy `limes-0.5.9-izzy-arm64.apk` — 95,650,523 bytes (95.7 MB), versionCode 1049, versionName 0.5.9-izzy, SHA-256 `453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33` (without the built-in updater, updates via F-Droid). Same TenLux release certificate; installs over 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 (vc53/1045) and 0.5.6 (vc46) with data kept.
* **QA and known issues.** QA 0.5.9 (q4-qa, Moto/Tecno): 13 pages 744 pass / 0 fail (Moto and Tecno), x500 105.0 fps on the Moto / 59.6 fps on the Tecno, tenlux scroll 9/9 good (8.33–8.35 ms, p95 16.7), wiki fast-scroll 6/6 (8.33–8.34, p95 8.47–8.55), izzy install/launch ✓, FATAL/ANR 0. No performance changes: the 0.5.8.1 smoke (tenlux ~58–60 fps, wiki en ~50–103 fps, x500 ~102–103 fps, FATAL/ANR 0) stays the reference. Known issues unchanged: Moto 120 Hz race on fast scroll (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower; tiled/replay pre-existing; the Q1 ≤35–40 target is not met. Not in 0.5.9: the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A.
* **Site.** Product page: [Limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release notes: [release-0.5.9](https://tenlux.tech/limes/release-0.5.9/); GitHub: [release v0.5.9](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.9); benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/); changelog: [changelog.json](https://tenlux.tech/limes/changelog.json).

**Limes 0.5.8.1** (28 December 2026, [release v0.5.8.1](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.8.1)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.8.1 — hotfix release (28 December 2026): 0.5.8 plus `HYBRID_MAX_REJECTED_RUNS 24 → 0` (`Services/Compositor/Rust/src/presenting/mod.rs`): hybrid (quad-plan) is used only for plans without rejected runs; rejected>0 → oldpath (tiled replay), as with threshold 0. **New in 0.5.8.1:** A/B (Moto): wiki en Main_Page 30.6 → 50.8 fps, tenlux 32.2 → 58.0 fps; x500 (~102 fps), habr, wiki ru “Россия” and Tecno 60 Hz unchanged; candidate2 smoke: tenlux 59.9 fps, local wiki copy 107.6 fps, FATAL 0. **Two builds: standard (vc56 / 0.5.8.1) and izzy (vc1048 / 0.5.8.1-izzy, without the built-in updater, updates via F-Droid).** **The 0.5.8 content stays:** landscape fix (auto-FIFO in landscape + swapchain recreate), “Минимал” scrollbar style, W2b fling decay, DNS auto-retry, address-bar auto-hide (6 s), B3.1/B3.4a/B3.5, rv2off G57 gate, inline-clip-local, scroll-shift/dirty opt-in, upstream 2026.53 (6 picks), present-auto, DNS curtain, close-all, new-tab, Q1 47.0 → 42.2 ms, int32 p4 75.3/74.8 ms, the 0.5.6 pre-release (UX package, WebGPU A3 hardening, Q4 V2, DNS-UX), the 0.5.5 base. **QA:** 0.5.8/cand15 — x500 median 105.1 (3/3 ≥104), scroll 6/9 good (8.34–8.38), 0 FATAL/ANR; final 0.5.8 smoke OK; 0.5.8.1 — A/B f0 vs f24 and candidate2 smoke (FATAL 0); final 0.5.8.1 smoke after the build. **Known issues:** Moto 120 Hz fast-scroll race (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met. **Not in 0.5.8.1:** the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; the BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A. Unofficial build based on the Ladybird engine; not affiliated with the Ladybird Browser Initiative.

* **Hotfix 0.5.8.1 — hybrid only for plans without rejected runs (`HYBRID_MAX_REJECTED_RUNS 24 → 0`).** In `Services/Compositor/Rust/src/presenting/mod.rs` the rejected-runs threshold is lowered from 24 to 0: if a frame has rejected runs, the frame goes oldpath (tiled replay); plans with rejected==0 behave as in 0.5.8. A/B (Moto): wiki en Main_Page **30.6 → 50.8 fps**, tenlux **32.2 → 58.0 fps**; x500 (~102 fps), habr, wiki ru “Россия” and Tecno 60 Hz unchanged (rv2off — hybrid is not used there). candidate2 smoke (Moto): tenlux 59.9 fps, local wiki copy 107.6 fps, FATAL 0. Commit `d65c3c76cbd`.
* **Builds.** Standard `limes-0.5.8.1-arm64.apk` — 95,648,527 bytes (95.6 MB), versionCode 56, versionName 0.5.8.1, SHA-256 `54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766`; izzy `limes-0.5.8.1-izzy-arm64.apk` — 95,648,023 bytes (95.6 MB), versionCode 1048, versionName 0.5.8.1-izzy, SHA-256 `9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927` (without the built-in updater, updates via F-Droid). Same TenLux release certificate; installs over 0.5.8 (vc55/1047), 0.5.7 (vc53/1045) and 0.5.6 (vc46) with data kept.
* **The 0.5.8 content is unchanged.** landscape fix (auto-FIFO in landscape + swapchain recreate), “Минимал” scrollbar style, W2b fling decay, DNS auto-retry, address-bar auto-hide (6 s), B3.1/B3.4a/B3.5, rv2off G57 gate, inline-clip-local, scroll-shift/dirty opt-in, upstream 2026.53 (6 picks), present-auto, DNS curtain, close-all, new-tab, Q1 getComputedStyle 47.0 → 42.2 ms, int32 fast path p4 75.3/74.8 ms, the 0.5.6 pre-release UX package, WebGPU A3 hardening, Q4 V2 caller-slot, honest DNS-UX and the 0.5.5 base.
* **QA and known issues.** 0.5.8/cand15 (Moto): x500 median 105.1 (3/3 ≥104), scroll tenlux 6/9 good (8.34–8.38; 2 slow + 1 mid — the Moto bimodal state), 0 FATAL/ANR; final 0.5.8 smoke OK (FATAL=0); Tecno: landscape vc55 and “Минимал” confirmed. 0.5.8.1: A/B f0 vs f24 numbers above; candidate2 smoke (tenlux 59.9 fps, local wiki copy 107.6 fps, FATAL 0); final 0.5.8.1 smoke after the build. Known issues: Moto 120 Hz race on fast scroll (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met. Not in 0.5.8.1: the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A.
* **Site.** Product page: [Limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page: [release-0.5.8.1](https://tenlux.tech/limes/release-0.5.8.1/); GitHub: [release v0.5.8.1](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.8.1) (stable); benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/); changelog: [changelog.json](https://tenlux.tech/limes/changelog.json); EN audit landing: [tenlux.tech/audit/?lang=en](https://tenlux.tech/audit/?lang=en).
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.8.1 patch series are not yet published here.

**Limes 0.5.8** (28 December 2026, [release v0.5.8](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.8)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.8 — stable release (28 December 2026): 0.5.7 plus the landscape fix, the third scrollbar style “Минимал”, W2b fling decay, DNS auto-retry, the 6 s address-bar auto-hide and B3 reliability (B3.1 Mutex, B3.4a flush, B3.5 AHB stride/clear). **Two builds: standard (vc55, built-in updater) and izzy (vc1047 / 0.5.8-izzy, without the built-in updater, updates via F-Droid).** **New in 0.5.8:** landscape fixed — in landscape presentMode = VK_PRESENT_MODE_FIFO_KHR (presentMode=2, images=10) instead of the vendor shared-continuous (1000111001, images=1); portrait stays vendor; plus a swapchain recreate on mismatch/SUBOPTIMAL; “Минимал” (12 px pill-thumb, 2 px groove + 1 px highlight inside the thumb, no long track line; the setting cycles System → Classic → Minimal → System; Classic untouched); W2b fling decay wall-time 120; DNS auto-retry (up to 3 reloads 1.5/4/8 s before the stub); address-bar auto-hide after 6 s idle; B3.1 recursive_mutex in DisplayListRasterCache, B3.4a flush_batched_blits, B3.5 AHB stride/clear scaled. **The 0.5.7 base stays:** rv2off G57 gate, inline-clip-local, scroll-shift/dirty opt-in, upstream 2026.53 (6 picks), present-auto, DNS curtain (≈150 dp; probe 60/5/1.5 s), close-all, new-tab, Q1 47.0 → 42.2 ms, int32 p4 75.3/74.8 ms, the 0.5.6 pre-release (UX package, WebGPU A3 hardening, Q4 V2, DNS-UX), the 0.5.5 base. **QA:** cand15 (Moto): x500 median 105.1 (3/3 ≥104; 104.8–105.1), fence clean; scroll tenlux 6/9 good (8.34–8.38; 2 slow + 1 mid — the Moto bimodal state), 0 FATAL/ANR; final smoke std/izzy OK (wiki 213→216.9, auto-hide→reveal, izzy tenlux 32.9, landscape OK), FATAL=0; Tecno: landscape vc55 confirmed by the owner, “Минимал” pixel-checked (cand9). **Known issues:** Moto 120 Hz fast-scroll race (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met. **Not in 0.5.8:** the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; B3.2/B3.3/B3.4b/6A. Unofficial build based on the Ladybird engine; not affiliated with the Ladybird Browser Initiative.

* **Landscape fixed (vc55, confirmed by the owner on the Tecno).** Cause: Mali-G57 presentMode auto = vendor SHARED_CONTINUOUS_REFRESH (`1000111001`, images=1) showed only the first frame after rotation. Fix: in landscape `VK_PRESENT_MODE_FIFO_KHR` (presentMode=2, images=10), portrait stays vendor; plus a swapchain recreate on window/extent mismatch and after `VK_SUBOPTIMAL_KHR` (`f1b1c92e358`, `525760ba416`). Rotation cycles stable; Moto is FIFO.
* **Scrollbar “Минимал” (third style).** 12 px pill-thumb with a 2 px groove and a 1 px highlight inside it, centred (inset 12 px from the thumb ends), no long track line; “Scrollbar style” cycles System → Classic → Minimal → System (live, no restart); Classic untouched; the palette follows the site background (dark `#7e8995/#46515c/#a6b1bd`, light `#c3ccd4/#8f9aa5/#e9edf1`); CSS `scrollbar-color` respected; the horizontal variant is symmetric. Pixel-checked on Moto+Tecno, 0 FATAL. Commit `49005c8fa69`.
* **W2b — fling decay wall-time 120.** Does not depend on the bouncing `displayRefreshRate` (60↔120 on the Tecno): at 120 Hz as before, at 60 Hz the fling is longer; `QUADPLAN-EXIT`/`RT-DIAG` diagnostics only under `gpu-diag.flag` (`3f1bde8c9e6`).
* **DNS auto-retry + address-bar auto-hide (6 s).** On `SECURE_DNS_DOWN` — up to 3 auto-reloads (1.5/4/8 s) before the stub; the curtain is deferred; probe-ok on the stub → auto-reload; `CONNECT_FAILED` also probes; reset on page-loaded/pause/“Retry”. The address bar slides away after 6 s idle and returns on a page tap or scroll-up; it never hides on focus in URL/IME/tray/menu/popup/start page/loading/fullscreen (`35bbe306fc3`, `ce5a57e07b6`).
* **B3 reliability.** B3.1 — `recursive_mutex` in `DisplayListRasterCache` (21 methods); B3.4a — `flush_batched_blits()` in `SkiaPainter::push_direct_alpha`; B3.5 — AHB stride via `AHardwareBuffer_lockAndGetInfo` in `copy_into_bitmap` (+fallback) and `c->clear(SK_ColorBLACK)` before scale for the reused scaled surface (`50c3e0c69fa`, `88d9d7131c0`, `d7fc18e42b5`).
* **The 0.5.7 base is unchanged.** rv2off G57 gate, inline-clip-local (Tecno wiki fast-scroll clean, frames 3–18), groove scrollbar (Classic), scroll-shift/dirty-quad opt-in, upstream 2026.53 (6 picks; Test262 JIT 53,530 / 579 / 2 / 0), present-auto, DNS curtain, close-all, new-tab, Q1 getComputedStyle 47.0 → 42.2 ms (−10%, the ≤35–40 target is not met), int32 fast path p4 75.3/74.8 ms; the 0.5.6 pre-release UX package, WebGPU A3 hardening, Q4 V2 caller-slot, honest DNS-UX and the 0.5.5 base.
* **QA and known issues.** cand15 (Moto, vc55): x500 median 105.1 (3/3 ≥104; 104.8–105.1), fence clean; scroll tenlux 6/9 good (8.34–8.38; 2 slow + 1 mid — the Moto bimodal state, no regression seen), 0 FATAL/ANR (`QA-058-CAND15.md`). Final smoke: std — wiki load 213 → 2 flings 216.9, auto-hide idle → reveal on page tap; izzy — launch OK (vc1047 / 0.5.8-izzy), tenlux 32.9; landscape OK; FATAL=0 (`FINAL-RELEASE-058-RESULT.md`). Tecno: landscape vc55 confirmed by the owner, “Минимал” pixel-checked (cand9, 0 FATAL). Known issues: Moto 120 Hz race on fast scroll (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower (not optimised); tiled/replay pre-existing. Not in 0.5.8: Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; B3.2/B3.3/B3.4b/6A.
* **Site.** Product page: [Limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page: [release-0.5.8](https://tenlux.tech/limes/release-0.5.8/); GitHub: [release v0.5.8](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.8) (stable); benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/); changelog: [changelog.json](https://tenlux.tech/limes/changelog.json); EN audit landing: [tenlux.tech/audit/?lang=en](https://tenlux.tech/audit/?lang=en).
* APK: `limes-0.5.8-arm64.apk` — 95,648,307 bytes (95.6 MB), versionCode 55, versionName 0.5.8, SHA-256 `5afe4496890ca7701e7b6350a62ee82ba83b67b9080939a761464810564f918f`; izzy `limes-0.5.8-izzy-arm64.apk` — 95,647,807 bytes (95.6 MB), versionCode 1047, versionName 0.5.8-izzy, SHA-256 `175d00bd397ee6eabe95f858bd17e753269989ecc122604be3fde8812b8631aa` (without the built-in updater, updates via F-Droid); **0.5.8 ships standard + izzy.** Same TenLux release certificate; installs over 0.5.7 (vc53/1045) and 0.5.6 (vc46) with data kept. `latest.json` points to 0.5.8 (vc 55, izzy 1047); `url` is site-primary, `mirrors`/`apk.mirrors` are the GitHub v0.5.8 asset; `changelog` is 10 markdown items RU/EN.
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.8 patch series are not yet published here.

**Limes 0.5.7** (28 December 2026, [release v0.5.7](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.7)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.7 — stable release (28 December 2026), the first stable release after 0.5.6; the early 0.5.7 draft content is fully included, plus the 0.5.8/candidate-6 work. **Two builds: standard (vc53, built-in updater) and izzy (vc1045 / 0.5.7-izzy, without the built-in updater, updates via F-Droid).** **New in this release:** the rv2off G57 gate (Mali-G57 → old replay; Moto/Adreno → rv2 ON), the inline-clip fix (Tecno wiki fast-scroll: frames 3–18 clean, 0 FATAL), a groove scrollbar (Classic, no chevrons), scroll-shift E2 and dirty-quad/multi-rect as opt-in only. **Also inside:** the 0.5.7 draft content — upstream 2026.53 (6 picks), present-auto, the DNS curtain with an adaptive probe, “Close all tabs” with confirmation, “New tab” at card height, Q1 getComputedStyle (47.0 → 42.2 ms) and the int32 fast path (p4 75.3 / 74.8 ms) — plus the 0.5.6 pre-release UX package, WebGPU A3 hardening, Q4 V2 caller-slot, honest DNS-UX and the 0.5.5 base. **QA candidate-6:** Moto — x500 median 105.0 (4/5 ≥104; 103.3–106.2), scroll 9/9 good (8.34–8.42), fence clean, 0 FATAL/ANR (QA-058-CAND6.md); Tecno — wiki fast-scroll clean (frames 3–18, 0 FATAL; CANDIDATE-6-VERIFY.md); a known 120 Hz issue on fast scroll (60 Hz is clean); 0 crashes (CANDIDATE-6.md). Q1 42.2 / p4 75.3–74.8 come from the early vc53-i32-q1 candidate. **Known issues:** Moto 120 Hz fast-scroll issue (workaround — 60 Hz); Tecno landscape frozen/black frame until back to portrait (the fix is planned for the next release); the tiled/replay path issue is pre-existing; a slight “wobbling” on the Tecno (minor). **Not in 0.5.7:** the Moto 120 Hz fix, the Tecno landscape fix, Q2 sort, extras, 03fb, dbd, ASurface, DNS-auto-retry. Unofficial build based on the Ladybird engine; not affiliated with the Ladybird Browser Initiative.

* **rv2off G57 gate.** The UI process writes the GL renderer to `gpu-renderer.txt`; Rust `renderer_v2_enabled()`: Mali-G57 (Tecno) → renderer v2 OFF (old replay); Mali-G76 (Moto), Adreno, unknown → ON. Overrides: `renderer-v2-on.flag` / `renderer-v2-off.flag`; `rv2-gate.txt` is the observable state. Error/empty → rv2 ON, as before. Tecno window: rv2off real full 9.56 ms / 58.1 fps (release), main 12–17 ms, wiki 6.3–9.5 ms; 0 crashes.
* **inline-clip fix (wiki fast-scroll clean on the Tecno).** In `replay_records` the inline-clip bounds (device pixels) are mapped into the current canvas matrix: `local = inverse(canvas.matrix().extract_2d_affine()).map_rect(device_bounds)`; for Path — local bbox, the painter clips by path bytes. Clips stay active. Tecno KL7: `tecno-cand6.mp4` frames 3–18 clean (text with no stripes/blocks/repeats; mean 209→233, dark 0.04), 0 FATAL. A permanent fix, no flag; no experimental `tile-*`/`glyph-*`/`nocc-*` in candidate-6.
* **groove scrollbar (Classic).** Classic style with a groove, no chevrons; System/Classic + always-show; `scrollbarStyle`/`alwaysShowScrollbars` in `Settings.json`. Custom scrollbar 1b with arrows is not taken (touch arrows were not confirmed).
* **scroll-shift E2 — opt-in.** E2 scroll-shift v2 (snapshot prev store, band shift, reverse, fallback) + E2-opt v3 (sub-pixel → zero-shift fast path); `scroll-shift.flag` (maxDelta 420/800) and `shift-zero.flag` — by flag only; shift OFF by default on every GPU (candidate-5). Tecno window, shift-opt: 8.94–9.00 ms / 59.1 fps.
* **dirty-dom b7 + multi-rect — opt-in.** `dirty-quad.flag` → partial quad-plan (dirty A), default OFF. Multi-rect: 2 rect — 10.03% vs 58.3% over 2 frames. On G57 the quad plan is rarely applicable (`not-quadplan`/old replay); dirty A on G57 only with `renderer-v2-on.flag`. Moto smoke: dirty on — partial 294–295, default — partial 0, rv2 ON; 0 crashes.
* **0.5.7 draft content inside.** upstream 2026.53 — 6 picks (i64 control words, resolve repeated conditions, 1-char ASCII strings, property cache test-once (partial), force-dark hover crash-fix, typed-array sort without a comparator; Test262 JIT 53,530 / 579 / 2 / 0, per-file diff 0; 13 pages fail 0); present-auto (shared-continuous only on Mali-G57; Moto/Adreno → FIFO); the DNS curtain with an adaptive probe (60 s / 5 s / 1.5 s); “Close all tabs” with confirmation; “New tab” at card height; Q1 getComputedStyle 47.0 → 42.2 ms (−10%, the ≤35–40 target is not met); int32 fast path (p4 75.3 / 74.8 ms; median 75.4; 2/5 — 85–86).
* **0.5.6 pre-release UX package and the 0.5.5 base inside.** One-handed menu (bottom panel, 4×5 = 20 tiles, a single X), Chrome-like tabs (switcher, previews, 3 segments, groups, search, pinned, Incognito, Recently closed), smooth scrolling (raster 0.75 → full-res; toggle ON by default), the top E-flared PTR curtain, animations with reduce motion, the tray (4 slots + Settings), crash report and GPU-less safe mode; WebGPU A3 hardening (write-only rgba8unorm 2D, indirect dispatch, shared memory, 11 negatives; PASS 22/22 ×2, probe 15/15), Q4 V2 caller-slot (Call:0 hot), DNS-UX (DOMAIN_BLOCKED / RESOLVE_BLOCKED / SECURE_DNS_DOWN / AMBIGUOUS); 0.5.5 — Secure DNS AdGuard/HaGeZi, auto-hide scrollbar, DoH IPv4-first, A4-pool/depth, per-site zoom.
* **QA and known issues.** QA-058-CAND6.md (Moto): x500 median 105.0 (4/5 ≥104; 103.3–106.2), scroll_probe 9/9 good (8.34–8.42), fence clean, 0 FATAL/ANR; CANDIDATE-6-VERIFY.md (Tecno): wiki fast-scroll clean (frames 3–18, 0 FATAL); a known 120 Hz issue on fast scroll (60 Hz is clean; workaround `settings put system peak_refresh_rate 60` / `min_refresh_rate 60`, then restore 120/120); 0 crashes. Tecno landscape — a frozen/black frame until back to portrait (separate follow-up; the fix is planned for the next release); tiled/replay pre-existing; a slight “wobbling” on the Tecno (minor). Not in 0.5.7: izzy (std-only), the 120 Hz fix, the landscape fix, Q2 sort, extras, 03fb, dbd, ASurface, DNS-auto-retry.
* **Site.** Product page: [Limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page: [release-0.5.7](https://tenlux.tech/limes/release-0.5.7/); GitHub: [release v0.5.7](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.7) (stable); benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/); changelog: [changelog.json](https://tenlux.tech/limes/changelog.json); EN audit landing: [tenlux.tech/audit/?lang=en](https://tenlux.tech/audit/?lang=en).
* APK: `limes-0.5.7-arm64.apk` — 95,635,039 bytes (95.6 MB), versionCode 53, versionName 0.5.7, SHA-256 `a1f251c4c43ae67ba3b98577d2a3c5ef6e5da445e3289a32d58311b5b7168c27`; izzy `limes-0.5.7-izzy-arm64.apk` — 95,634,543 bytes (95.6 MB), versionCode 1045, versionName 0.5.7-izzy, SHA-256 `c74d569fe3e603ad6e72ae38aae8531955b4e28c32af8d0aee3906894242c9bd` (without the built-in updater, updates via F-Droid); **0.5.7 ships standard + izzy.** Same TenLux release certificate; installs over 0.5.6 (vc46) and the 0.5.7 drafts with data kept. `latest.json` points to 0.5.7 (vc 53); `url` is site-primary, `mirrors`/`apk.mirrors` are the GitHub v0.5.7 asset; `changelog` is 12 markdown items RU/EN.
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.7 patch series are not yet published here.

**Limes 0.5.6** (27 December 2026, [release v0.5.6](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.6)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.6 UX pre-release — built on 0.5.5, 27 December 2026. **This is a pre-release for testing, not a stable release:** it carries the whole UX package (the same code as the 0.5.7-ux candidate, vc54), and **0.5.7 stable is planned after the owner's tests**; no 0.5.7 release exists yet. **UX package:** one-handed menu (compact bottom panel, 5-column tile grid, single X, tabs closed in the switcher); Chrome-like tabs (full-screen switcher with cards/previews, three segments Tabs · Groups · Incognito, coloured groups, search, pinned, Recently closed, Close all); smooth scrolling (raster 0.75 during scroll → full-res settle; Settings → Appearance toggle “Smooth scrolling”, on by default); top E-flared pull-to-refresh curtain; animations (Settings, History, new tab, tab switching, switcher; system reduce motion respected); tray (bottom E-flared panel, 4 configurable slots + Settings, action palette, drag; dark/light/AMOLED); crash reports & safe mode (post-crash screen with redacted report, Share / Report on GitHub; after two crashes in a row — offer CPU rendering; exit via the Hardware acceleration toggle). **From 0.5.6:** WebGPU A3 hardening (write-only rgba8unorm 2D storage textures, indirect dispatch, workgroup shared memory, 11 validation negatives; PASS 22/22 ×2, probe 15/15, regression 8/8 · 14/14 · 4/4), Q4 V2 caller-slot (hot Call:0, cold generic CallSlowPath; Test262 53,530 / 579 / 2 / 0, diff 0; r35 −12.6%, r41 −7.1% host; device r35 24 / r41 23 compiled; stress 25/25; 13 pages), DNS-UX (“Site did not open” / “Domain blocked or does not exist” instead of “Secure DNS unavailable”; a real DoH failure keeps the 3-button stub; a11y icon follows the heading). Base 0.5.5 (Secure DNS AdGuard/HaGeZi, auto-hide scrollbar, DoH IPv4-first, A4-pool/depth, per-site zoom) is inside. **QA:** the UX candidate (vc54) — GO (QA-0.5.7-UX-FINAL; 0 unplanned crashes/ANR); old RC 0.5.6 — QA-056 GO; same UX code. A separate QA of the final pre-release APK vc46/izzy1042 is covered by 0.5.6-PRE-REBUILD.md/QA notes as available. Moto G60s only; the Tecno was not tested for these UX features. 0 crashes on the Moto runs; honest caveats are in the limitations and notes.

* **One-handed menu.** A compact bottom panel with a 5-column tile grid and short labels — no long list; the whole menu sits in the lower part of the screen, within thumb reach. A single X in the header closes the menu; tabs are closed in the tab switcher. Caveats: the lower two rows are comfortable, the upper two are borderline; “one hand” is the first menu item.
* **Chrome-like tabs.** Full-screen tab switcher with cards and previews, three segments (Tabs · Groups · Incognito), coloured groups with collapse/rename/move/delete, search over tabs, pinned tabs, Recently closed, Close all. Caveats: preview is shown for the active tab only; “Close all” has no confirmation; orphan meta; a VIEW intent resets the session; the style is intentionally closer to Chrome (branding and assets are original).
* **Smooth scrolling.** While scrolling the viewport is rendered at 0.75 scale; after the scroll settles the frame is drawn at crisp full resolution. Settings → Appearance → “Smooth scrolling” toggle, on by default. Caveats: the 0.75 mid-scroll frame is a little softer; first-exposure 25–50 ms remains on the Moto; the “Scale” pinch was not tested; the Tecno was not tested; experimental flags are OFF.
* **Top E-flared pull-to-refresh curtain.** Hidden by default; follows the finger from under the status bar; past the threshold shows “Refreshing…” with a spinner and reloads; dark/light/AMOLED, no shadow; respects reduce motion. Caveats: the gesture starts under the status bar; the Tecno was not tested; the yabs-like edge cases are not claimed.
* **Animations.** Settings, History, new tab, tab switching, the tab switcher; system reduce motion turns animations off. Caveats: durations/curves are not a benchmark; low-end devices were not tested.
* **Tray.** Bottom E-flared panel with a chevron handle, 4 configurable slots + Settings, action palette, drag by the handle; dark/light/AMOLED. Caveats: slot actions are limited to the palette; the Tecno was not tested.
* **Crash reports and safe mode.** After a crash: a report screen with addresses redacted, Share and Report on GitHub; after two crashes in a row — an offer to start without the GPU (CPU rendering); exit via the “Hardware acceleration” toggle. Caveats: ANR/ExitInfo without a crashlog is not covered; real issue submission through GitHub was not exercised; the AMOLED screenshot of the report screen was not captured; safe mode is entered only after two crashes in a row.
* **From 0.5.6: A3 hardening, Q4 V2 caller-slot, DNS-UX.** WebGPU A3 hardening — write-only rgba8unorm 2D storage textures, dispatchWorkgroupsIndirect (counts from a GPU buffer), var<workgroup> shared memory (reduction 1,667,584), 11 negative validation cases (PASS 22/22 ×2, probe 15/15; regression 8/8 · 14/14 · 4/4; 0 crashes); Q4 V2 caller-slot — hot callback inlined (Call:0), cold generic CallSlowPath (Test262 53,530 / 579 / 2 / 0, diff 0; r35 98.8→86.4 ms, r41 180.0→167.3 ms host; device r35 24 / r41 23 compiled; stress 25/25; 13 pages); DNS-UX — “Site did not open” / “Domain blocked or does not exist” instead of “Secure DNS unavailable”, a real DoH failure keeps the 3-button stub; the a11y icon follows the heading. The old RC 0.5.6 passed QA-056 GO; the UX candidate (vc54) passed QA-0.5.7-UX-FINAL GO; the pre-release APK is built from the UX branch with versionName 0.5.6/vc46, izzy vc1042, TenLux signature, JIT ON.
* **Base 0.5.5 (and 0.5.4/0.5.3/0.5.2/0.5.1) inside.** Secure DNS presets AdGuard DNS and HaGeZi Root (DoH, ad/tracker blocking; shield icons; searchable sheet with sections; choice persists); DoH cold start IPv4-first, connect 5 s / request 9 s; scrollbar auto-hide ~1 s on Android + “Always show scrollbar” toggle; A4-pool 12/16/32 (17/17 · 21/21 · 37/37; pixel 12/12 · 16/16 · 32/32); depth24plus+MSAA on 4 canvases 7/7 (pixel 16/16); zoom edges; QA-055b RC smoke vc45 + izzy passed; bookmarks; WebGPU A9/A2/A5/A4/A3; per-site zoom; JIT threshold 100. x500 from 0.5.4 is noisy (hot 95.2/87.4/103.2; cold 105.8/101.1/104.1; FENCE clean), not a guarantee of ≥103.
* **Site.** Product page: [Limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page: [release-0.5.6](https://tenlux.tech/limes/release-0.5.6/); GitHub: [release v0.5.6](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.6) (pre-release); benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/); changelog: [changelog.json](https://tenlux.tech/limes/changelog.json); EN audit landing: [tenlux.tech/audit/?lang=en](https://tenlux.tech/audit/?lang=en); EN guide: [Limes on the Ladybird engine](https://tenlux.tech/en/blog/limes-android-browser-ladybird-engine.html).
* APK: `limes-0.5.6-arm64.apk` — 95,582,547 bytes (95.6 MB), versionCode 46, versionName 0.5.6 (UX pre-release), SHA-256 `f55f0b082bb73a05929b0b72881986a92671e01c0bb6c1004ecc06b159210e04`; izzy `limes-0.5.6-izzy-arm64.apk` — 95,582,047 bytes (95.6 MB), versionCode 1042, versionName 0.5.6-izzy, SHA-256 `8f95526478059eff7bfce50d6acde8998a90f11fc59d60d7c8fb42b1f13fcc18`; same TenLux release certificate; installs over 0.5.5 with data kept (Settings.json, DNS settings, zoom map). `latest.json` points to 0.5.6 (vc 46); `url` is site-primary, `mirrors`/`apk.mirrors`/`izzy.mirrors` are the GitHub v0.5.6 assets; `changelog` is 20 markdown items RU/EN.
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.6 patch series are not yet published here.

**Limes 0.5.5** (26 December 2026, [release v0.5.5](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.5)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.5 — built on 0.5.4. **Secure DNS:** two new DoH presets with ad and tracker blocking — **AdGuard DNS** (dns.adguard-dns.com) and **HaGeZi Root** (root.hagezi.org) — with shield icons and a rebuilt sheet (search; sections “No filtering”, “Ad and tracker blocking”, “DNS-over-TLS (port 853)”, “Custom server”; “Off” and a warning); **DoH cold start:** IPv4-first for dual-stack DoH hosts (IPv6-only safe), connect 3→5 s, request 3→9 s, LibDNS cargo test 193 passed, HaGeZi cold starts Wi-Fi 3/3 and LTE (Tecno) 3/3; **Scrollbar:** auto-hide ~1 s after the last scroll/drag/hover activity on Android; Settings → Appearance → “Always show scrollbar” applies immediately and persists (old default migrated once); **QA follow-up:** A4-pool MSAA 4× on 12/16/32 canvases — PASS 17/17 · 21/21 · 37/37, pixel check 12/12 · 16/16 · 32/32; depth24plus+MSAA on 4 canvases — PASS 7/7, pixel check 16/16; per-site zoom edges (per-tab, error page/new tab → 100%, persist, EN/light); 0 crashes. **QA-055b:** RC smoke of standard vc45 (over doh vc44: settings kept, ya.ru loaded, scrollbar OFF/ON/OFF live, 0 crashes) and izzy vc1041 (ya.ru OK, settings kept, 0 crashes) passed; full QA-055 ran on the DoH candidate c2c4703c… (vc44) — GO with caveats. Test262 not re-run for 0.5.5 — LibJS unchanged; the 0.5.4 result stands: 53,530 / 579 / 2 / 0, per-file diff 0. Moto G60s only (Tecno — DNS LTE checks only). Base 0.5.4 (bookmarks, WebGPU A9/A2/A5/A4/A3, per-site zoom, JIT threshold 100) is inside. Release date 26 December 2026.

* **Secure DNS: AdGuard DNS and HaGeZi Root.** Two DoH presets with ad and tracker blocking: `dns.adguard-dns.com` and `root.hagezi.org`; shield icons (AdGuard — check-shield, HaGeZi — H-shield); the sheet is rebuilt with search and sections “No filtering” (Cloudflare/Google/Quad9 DoH), “Ad and tracker blocking”, “DNS-over-TLS (port 853)”, “Custom server”; “Off” on top and a warning about possible breakage; choice persists and applies after a restart. Check on the Moto: `top-fwz1.mail.ru` → 0.0.0.0 under AdGuard and HaGeZi, `ya.ru` opens, with “Off” `top-fwz1.mail.ru` opens. Caveats: AdGuard Family/Unfiltered are not included (hosts did not answer directly from our network), no new DoT for them; a domain blocked by a preset under kill-switch shows the “Secure DNS unavailable … :443” stub instead of “domain blocked” (LOW/MEDIUM UX; “Allow system DNS” does not bypass the block; fix planned 0.5.6); blocking presets may break some sites/apps; HaGeZi is EU-based and may be slower.
* **DoH cold start: IPv4-first and timeouts.** The DoH host address is picked IPv4-first when both families exist (IPv6-only is not broken); connect 3→5 s, request 3→9 s for all DoH transfers (not an “acceleration”); protocol/URI/certificates unchanged; `cargo test` LibDNS — **193 passed, 0 failed**; HaGeZi cold starts: Wi-Fi **3/3** (doh build), LTE (Tecno) **3/3**; the full host `cargo test requestserver_service` was not run (host-only libhttp error outside the diff); Android `cargo check` ok.
* **Scrollbar: auto-hide + “Always show scrollbar”.** On Android the overlay bar appears on scroll/drag/hover and fades ~1 s after the last activity; layout does not jump; nested scroller and iframe get their own overlay; hidden bar takes no input. Settings → Appearance → “Always show scrollbar” switches “Auto-hide after 1 s” ↔ “Always visible”, applies immediately without a restart, persists; old default migrated once (true→false). Caveats: custom scrollbars with arrows (1b) are at the end of the backlog, not in 0.5.5; auto-hide is the Android default, desktop unchanged; nested scroller/iframe were developer smoke only; the 50/300 zoom edges were not re-run on 0.5.5 (zoom code unchanged).
* **QA follow-up (A4-pool 12/16/32 + zoom edges).** A4-pool MSAA 4×: 12 canvases — **17/17**, 16 — **21/21**, 32 — **37/37**; pixel check **12/12 · 16/16 · 32/32** (9 — 14/14 as in 0.5.4); depth24plus+MSAA on 4 canvases — **7/7**, pixel check **16/16** (single depth 4/4, AA 1687); per-site zoom: per-tab (different sites and one site), error page → 100%, new-tab → 100%, persist, EN/light; 0 crashes. Limits: A4-pool 12/16/32 of cap 32; >32 is not in the layer; depth24plus without stencil; `?samples=2` unsupported (1|4); bgra rejected; MSAA pool/depth — Moto only, demo/pool scope, not general WebGPU.
* **QA-055 / QA-055b and Test262.** Full QA-055 ran on the DoH candidate `c2c4703c…` (vc44, `release/0.5.5` @ `0c5eb2958c2d`) — **GO with caveats**: DNS presets/sheet, DoH cold start, scrollbar, A4-pool 12/16/32/depth, zoom edges — green; **0 crashes/FATAL/SIGSEGV/ANR**. QA-055b RC smoke: standard vc45 `01dd2c6c…` installed over doh vc44 — vc45/0.5.5, Settings kept (HaGeZi + kill-switch, scrollbar OFF, theme, zoom map), `ya.ru` loaded, scrollbar OFF/ON/OFF live, 0 crashes; izzy vc1041 `a4d6f664…` — vc1041/0.5.5-izzy, settings kept, `ya.ru` OK, 0 crashes; Moto returned to standard vc45. Test262 not re-run (LibJS unchanged; 0.5.4: **53,530 / 579 / 2 / 0**, per-file diff 0).
* **Base 0.5.4 (and 0.5.3/0.5.2/0.5.1) inside.** Bookmarks (actions menu, edit title/URL, order, live search); WebGPU dynamic offsets (A9, 0/256), mapAsync(WRITE) (A2, emulated in Rust), up to 32 canvases (A5), MSAA probe (A4, opt-in per call), compute in production (A3: adapter.limits → GPUSupportedLimits, workgroup 256, kind→usage gate, PASS 8/8 offscreen), onuncapturederror (A1: 2 events, stale, single GPUError); per-site zoom (applies on main-frame finish; port/scheme ignored; “Clear history” does not reset zoom); JIT threshold 100 (`Call:1→0` partial, 3×Call:0 + 3×Call:1; x500 noisy — 0.5.4 hot 95.2/87.4/103.2, cold 105.8/101.1/104.1; FENCE clean; not a guarantee ≥103); 6-thread updater with resume/mirrors/ETA (×5.6 throttled stand only, real 0–2×); markdown in What's new; Q4 JIT slice. PW-138 pre-existing (1 SIGTRAP, 4 repro attempts none; 0 crashes in 0.5.2–0.5.4). Moto G60s only; the Tecno was not touched except DNS LTE checks; PSS/long soak not measured; no Chrome comparison.
* **Site.** Product page: [Limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page: [release-0.5.5](https://tenlux.tech/limes/release-0.5.5/); GitHub: [release v0.5.5](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.5); benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/); changelog: [changelog.json](https://tenlux.tech/limes/changelog.json); EN audit landing: [tenlux.tech/audit/?lang=en](https://tenlux.tech/audit/?lang=en); EN guide: [Limes on the Ladybird engine](https://tenlux.tech/en/blog/limes-android-browser-ladybird-engine.html).
* APK: `limes-0.5.5-arm64.apk` — 95,330,055 bytes (95.3 MB), versionCode 45, versionName 0.5.5, SHA-256 `01dd2c6c8ad77f480b9ae759b3c0ac3aecfea71c7d58f31e9e09b93c95e12c5e`; izzy `limes-0.5.5-izzy-arm64.apk` — 95,329,559 bytes (95.3 MB), versionCode 1041, versionName 0.5.5-izzy, SHA-256 `a4d6f664d86161e04c335261693823b06639e1cdafc66aaffd0796e086207b00`; same TenLux certificate; installs over 0.5.4 (and 0.5.3) with data kept (including Settings.json, DNS settings and the per-site zoom map). `latest.json` points to 0.5.5 (vc 45); `url` is site-primary, `mirrors`/`apk.mirrors`/`izzy.mirrors` are the GitHub v0.5.5 assets; `changelog` is 12 markdown items RU/EN.
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.5 patch series are not yet published here.

**Limes 0.5.4** (26 December 2026, [release v0.5.4](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.4)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.4 — built on 0.5.3. Three areas: **WebGPU MSAA 4× on multiple canvases** (a per-canvas multisampled pool; 9 MSAA canvases 3×3 — PASS 14/14, pixel check 9/9) and **depth24plus with MSAA 4×** (PASS 4/4, AA 1687); **compute in production** — GPUAdapter.limits → GPUSupportedLimits (Mali: compute 384, WG 384, storage 256 MiB, msaa [1,4,8]), workgroup 256, kind→usage gate — in-tree webgpu-compute-fill-sum.html PASS 8/8 (sum 1,578,496, uncaptured 0); **per-site zoom** — the scale is remembered per host (50–300%, 10% steps; host lowercase without port/scheme, subdomains separate; 100% = no record), applied on reload/navigation/back-forward/new tab/after restart; Reset removes the site record. QA (accum-054): all probes green (A4-pool 14/14, depth 4/4, A3 prod 8/8, A4 1×/4×, A5 11/11, A9 4/4, A2 6/6, A1 7/7), bookmarks/search, zoom scenarios, r35/r41 186/187 · 121/125, 13 pages green, 0 crashes; x500 ×3 — 95.2 / 87.4 / 103.2 (1/3 ≥103; FENCE clean in all three, bad=0, crash=0; battery 29.9 °C; device noise/throttling, not a 0.5.4 regression — within noise / not worse than baseline); host Test262 JIT 53,530 / 579 / 2 / 0, per-file diff 0. Moto G60s only; the Tecno was not touched. Base 0.5.3 (bookmarks, dynamic offsets, mapAsync(WRITE), 32 canvases, MSAA/compute probes, threshold 100) and 0.5.2/0.5.1 are included. Release date 26 December 2026.

* **WebGPU A4-pool — MSAA 4× on multiple canvases.** Every canvas gets its own multisampled `M_i` (`rgba8unorm`, `sampleCount: 4`), its pipeline with `multisample.count = 4` and `resolveTarget` into `C_i` (canvas view); allocation only when `sampleCount > 1`. Demo `webgpu-052-msaa-pool.html`: **9 MSAA canvases 3×3 — PASS 14/14**, pixel check **9/9**; layer cap 32 (from A5), 9 of 32 tested. **A4-depth:** `depth24plus` with the same sample count as color — **PASS 4/4**, pixel check PASS (AA 1687, near over far); `depth24plus` without stencil. Caveats: `?samples=2` is not supported by the device (wgpu: 1 or 4); `bgra8unorm` texture → `NotSupportedError` (C is always `rgba8unorm`).
* **WebGPU A3 — compute in production.** `GPUAdapter.limits` → `GPUSupportedLimits` (caps via VM mailbox; Mali: compute 384, WG 384, storage 256 MiB, msaa [1,4,8]); compute fill+sum with **workgroup 256**; in-tree `Tests/LibWeb/WebGPU/webgpu-compute-fill-sum.html` — **PASS 8/8** (sum 1,578,496, uncaptured 0); kind→usage gate (a storage buffer without `STORAGE` usage (128) → validation error in the error scope; buffer/texture). Limits: no storage textures, shared memory or indirect dispatch; an offscreen configuration; not general compute. A3 on accum was measured at zoom 70%; on 0.5.4 the A4-pool/depth/A3 demos were captured at zoom 100% (PASS 8/8). izzy vc1040: install/launch, A4-pool 14/14, A3 prod 8/8, 0 crashes (full feature run on standard).
* **Per-site zoom.** SharedPreferences map **host → %** (50–300, 10% steps; key — host lowercase without port/scheme, subdomains separate; 100% = no record). The saved % is applied on **reload/navigation/back-forward/new tab/after restart**; the menu shows the current %; “Reset zoom (100%)” = 100% + remove the site record; per-tab independence (other open tabs do not change until their own load); error page — 100%; `about:`/`srcdoc` are not saved; private — shared map. Caveats: edges 50/300, per-tab, error/about, EN/light were not exhaustively re-checked in QA-054; port/scheme ignored; “Clear history” does not reset zoom.
* **QA / Test262.** A4-pool **14/14** + pixel check **9/9**; depth **4/4** + pixel check PASS; A3 prod **8/8**; A4 1×/4×; A5 **11/11**; A9 **4/4**; A2 **6/6**; A1 **7/7**; i4/i6/i5-two; bookmarks/search; zoom scenarios; r35/r41 **186/187 · 121/125**; 13 pages green (r32 48/48, r33 51/51, r19 133/133, r22 63/63, r23 52/52, r27 37/37, r29 59/59, r30 60/60, splice 55/55, TA 57/57·46/46·66/66, webgl-texbuf 17/17); **0 crashes/FATAL/SIGSEGV/ANR**. Host Test262 JIT 53,530 / 579 / 2 / 0, per-file diff 0. **x500 ×3: 95.2 / 87.4 / 103.2** (1/3 ≥103; battery 29.9 °C); `WEBGL-FENCE` clean in all three, bad=0, crash=0; dips move across the night's runs and got more frequent towards the end of the 2-hour series; 0.5.4 = accum-054 + bump (diff bump only), WebGL/JS stack unchanged → device throttling/frequency noise, **not a 0.5.4 regression**; within noise / not worse than baseline, not an absolute ≥103; re-measure on a cold device in the morning.
* **Base 0.5.3 (and 0.5.2/0.5.1) inside.** Bookmarks (actions menu, edit title/URL, order, live search; HTML import legacy by ADD_DATE, search state not saved, changing URL changes the key); WebGPU dynamic offsets (A9, 0/256), mapAsync(WRITE) (A2, emulated in Rust), up to 32 canvases (A5, 9 tested), MSAA probe (A4, opt-in per call), compute probe (A3, offscreen), onuncapturederror (A1: 2 events, stale, single GPUError); JIT threshold 100 (`Call:1→0` partial, 3×Call:0 + 3×Call:1); 6-thread updater with resume/mirrors/ETA (×5.6 throttled stand only, real 0–2×); markdown in What's new; Q4 JIT slice. PW-138 pre-existing (1 SIGTRAP, 4 repro attempts none; 0 crashes in 0.5.2–0.5.4). Moto G60s only; the Tecno was not touched; PSS/long soak not measured. No Chrome comparison.
* **Site.** Product page: [Limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page: [release-0.5.4](https://tenlux.tech/limes/release-0.5.4/); GitHub: [release v0.5.4](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.4); benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/); changelog: [changelog.json](https://tenlux.tech/limes/changelog.json); EN audit landing: [tenlux.tech/audit/?lang=en](https://tenlux.tech/audit/?lang=en); EN guide: [Limes on the Ladybird engine](https://tenlux.tech/en/blog/limes-android-browser-ladybird-engine.html).
* APK: `limes-0.5.4-arm64.apk` — 95,297,165 bytes (95.3 MB), versionCode 44, versionName 0.5.4, SHA-256 `3a1d58f7e6d149cd15ac88aabcc086a0bb2d4d4d0d24a9cc2f30e80b76a35806`; izzy `limes-0.5.4-izzy-arm64.apk` — 95,296,669 bytes (95.3 MB), versionCode 1040, versionName 0.5.4-izzy, SHA-256 `d6c3243dd2fa8c17c2e82cf3cbed985cf4b27b8d74212b6ab13f23089c8c0c7c`; same TenLux certificate; installs over 0.5.3 (and 0.5.2) with data kept; 45 native `.so`; `assets/ladybird-assets.zip` in both. `latest.json` points to 0.5.4 (vc 44); `url` is site-primary, `mirrors`/`apk.mirrors`/`izzy.mirrors` are the GitHub v0.5.4 assets; `changelog` is 12 markdown items RU/EN.
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.4 patch series are not yet published here.

**Limes 0.5.3** (25 December 2026, [release v0.5.3](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.3)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.3 — built on 0.5.2. Bookmarks get an actions menu (⋮ / long-press), title and URL editing with validation, move up/down with a persisted order, and a live search by title and URL (case-insensitive, ё = е, multi-word AND, “Found: M of N”). WebGPU gets dynamic offsets (A9), mapAsync(WRITE) (A2), up to 32 canvases in the layer (A5), MSAA 4× with resolve (A4) and a compute/storage probe (A3). The JIT warm-up threshold is lowered from 400 to 100: r35/r41 are 40–41% faster (186/188 and 127/125 ms vs 314/211), Call:1→0 is reached only partially (3×Call:0 + 3×Call:1). Test262 JIT 53,530 / 579 / 2 / 0, per-file diff 0. QA (unified/final on Moto): all probes green (A1 7/7, A9 4/4, A2 6/6, A5 11/11, A4 5/5 + 6/6, A3 7/7), 13 pages green, x500 104.6 / 103.0, FENCE clean, 0 crashes. Moto G60s only; the Tecno was not touched. izzy vc1039 was checked on the Moto (QA-053): install/launch, compute 7/7, A5 11/11; the full feature run was on the standard build. Base 0.5.2 (zoom, Recently closed, onuncapturederror) and 0.5.1 (6-thread updater, markdown, Q4 JIT slice) are included.

* **Bookmarks: actions menu, editing, order.** On a bookmark card — a ⋮ button; long-press opens the same sheet: Open, Edit, Move up/down, Delete (confirm), Cancel; disabled at the edges. Editing title and URL with validation: `https://` normalisation, `javascript:`/`file:`/`data:`/`mailto:`/`ftp:` rejected, duplicate URL → error, empty title → URL, ≤8192 URL / ≤1024 title, an error keeps the values. Order: optional `order` 0..n−1, Move up/down in the full list, a new bookmark goes on top, persists across force-stop; legacy records without `order` go after ordered ones by `addedAt` desc; JSON export→import round-trip, HTML import is legacy by ADD_DATE (file order is not kept).
* **Bookmark search.** A “Search bookmarks” field: live filter over title and URL, case-insensitive (RU/EN), ё = е, trim, multi-word AND. Counter: “Total: N” → “Found: M of N” with a query; × clears; “Nothing found” for an empty result; empty states differ (no bookmarks vs no matches). On 7 bookmarks: `example` → 5 of 7, `EXAMPLE` → 5 of 7, `почта` → 1 of 7, `zzzz` → 0. The filter does not affect export/import (always the full list) and search state is not saved between launches. RU/EN, dark/light/AMOLED.
* **WebGPU A9 — dynamic offsets.** `GPUBufferBindingLayout.hasDynamicOffset`, `setBindGroup(index, group, dynamicOffsets)` (the bind group index is now really passed), `GPUBindGroupLayout.hasDynamicOffset`, `GPUBindGroupEntry.offset/size` as a base. wgpu validates the offset count, alignment multiple (256 on the device) and bounds. Demo 4/4: offsets 0 and 256; 16 is invalid. Only 0/256 and one dynamic uniform were run.
* **WebGPU A2 — mapAsync(WRITE).** `mapAsync(WRITE)` marks the buffer mapped, `getMappedRange()` returns a writable ArrayBuffer, `unmap()` sends the bytes to the VM buffer (wgpu write mapping → copy → unmap); COPY_DST is not needed; the data is visible to a draw and to a later mapAsync(READ). Demo 6/6, uncaptured 0, readback MATCH. Honest: WRITE mapping is emulated on the Rust side (ArrayBuffer in the script + upload on unmap); before `unmap()` the VM buffer does not change; MAP_WRITE only with COPY_SRC.
* **WebGPU A5 — up to 32 canvases.** The only limit was in the layer: `canvas_ids[8]` → `MAX_LAYER_CANVASES = 32`. Demo 9 canvases (3×3) — PASS 11/11: all 9 submitted a frame, the layer got 9 rects (union 800×680), uncaptured 0. Regressions: i5-two 120.9 fps, i4, A1, A9, A2, 13 pages, x500 104.0 / 104.2, FENCE clean. Caveat: cap 32; 9 tested (12/16 fit, not run separately); >32 is not composited; non-DOM order/hidden canvases may desync.
* **WebGPU A4 — MSAA 4× + resolve (probe).** `GPUTextureDescriptor.sampleCount` (1|4), `GPUMultisampleState`, `GPURenderPassColorAttachment.resolveTarget`: the pass renders into a multisampled texture M (rgba8unorm, sampleCount 4), then resolves to C (canvas view); zero-copy path unchanged. 1× — PASS 5/5; 4× — PASS 6/6 (M 900×900 sampleCount 4), HUD 120.4 fps; 972 intermediate coverage pixels at 4× vs 0 at 1×. Caveats: opt-in per call (no flag; default sampleCount 1), probe on 1 canvas; depth-MSAA is not supported (`depth24plus + MSAA → NotSupportedError`), bgra-resolve and MSAA on >1 canvas are outside the probe.
* **WebGPU A3 — compute/storage probe.** GPUComputePipeline, GPUComputePassEncoder, createComputePipeline, beginComputePass, dispatchWorkgroups, setBindGroup (incl. dynamic offsets), storage bind group. WGSL `@compute @workgroup_size(128)`, fill `data[i] = i*3+7` and an atomic sum → mapAsync(READ). PASS 7/7: N=1024, workgroups 8, sum = 1,578,496 == expectedSum, fill_mismatches = 0, repeat_ok = true, uncaptured = 0. Caveats: an offscreen probe (one configuration, 128×8, N=1024); no storage textures, shared memory or indirect dispatch; not general compute.
* **JIT warm-up threshold 100.** `LIBJS_JIT` compiles after 100 calls instead of 400: r35 — 27 JIT blocks (was 13), 21 URL functions (was 8); r41 — 26 (was 17), 20 (was 12). r35 186/188 ms, r41 127/125 vs 314/211 → −40…−41%. Call:1→0 is reached only partially (3 new Call:0 + 3 old Call:1); the cold B1 wrapper remains; A/B not worse; on x500 not worse than baseline with isolated dips at the low threshold; `example.com` — 0 compiled; memory does not grow. The 0.5.1 Q4 slice is inside; the full Q4 wave is not.
* **QA / Test262.** Host Test262 JIT 53,530 / 579 / 2 / 0, per-file diff 0 vs baseline-0.4.8 and ROUND38, 0 timeout/crash. Moto (unified/final): A1 7/7, A9 4/4, A2 6/6, A5 11/11 (9 canvases), A4 5/5 · 6/6, A3 7/7; 13 pages green (r32 48/48, r33 51/51, r19 133/133, r22 63/63, r23 52/52, r27 37/37, r29 59/59, r30 60/60, splice 55/55, TA 57/57·46/46·66/66, webgl-texbuf 17/17); x500 104.6 / 103.0; FENCE timeouts=0, fallbacks=0, cpu_waits=0, bad=0; 0 FATAL/SIGSEGV/ANR. Moto G60s only (Mali-G76 MC4); the Tecno was not touched; PSS/long soak not measured.
* **Base 0.5.2 / 0.5.1 inside.** Zoom in the menu 50–300% per-tab (resets on reload/navigation), Recently closed tabs (limit 25 by code, dedup, persists), WebGPU onuncapturederror with nested error scopes (2 events, stale delivery, single GPUError class; PW-138 pre-existing, 1 SIGTRAP, 4 repro attempts none, a separate ticket); 6-thread updater with resume/mirrors/ETA (×5.6 on a throttled stand only, real channel 0–2×), markdown in What's new, Q4 JIT slice (map(String) −80% etc.). No Chrome comparison.
* **Site.** Product page: [Limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page: [release-0.5.3](https://tenlux.tech/limes/release-0.5.3/); GitHub: [release v0.5.3](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.3); benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/); changelog: [changelog.json](https://tenlux.tech/limes/changelog.json); EN audit landing: [tenlux.tech/audit/?lang=en](https://tenlux.tech/audit/?lang=en); EN guide: [Limes on the Ladybird engine](https://tenlux.tech/en/blog/limes-android-browser-ladybird-engine.html).
* APK: `limes-0.5.3-arm64.apk` — 95,287,417 bytes (95.3 MB), versionCode 43, versionName 0.5.3, SHA-256 `27f3a4d578ae7d888a26bf82f9f07c8b4fb02cf3f87537cb95660830751b92ac`; izzy `limes-0.5.3-izzy-arm64.apk` — 95,286,929 bytes (95.3 MB), versionCode 1039, versionName 0.5.3-izzy, SHA-256 `c1f6c36ce419f23d42a4f82487a164292410fa12f20da15dd02578a99d059a94`; same TenLux certificate; installs over 0.5.2 (and 0.5.1) with data kept; 45 native `.so`; `assets/ladybird-assets.zip` in both. `latest.json` points to 0.5.3 (vc 43); `url` is site-primary, `mirrors`/`apk.mirrors`/`izzy.mirrors` are the GitHub v0.5.3 assets; `changelog` is 12 markdown items RU/EN.
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.3 patch series are not yet published here.

**Limes 0.5.2** (25 December 2026, [release v0.5.2](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.2)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.2 — a patch release for Limes 0.5.1. Three additions: **page zoom in the side menu** (“ZOOM: N%”, Zoom in, Zoom out, Reset zoom; 10% steps, 50–300%, per-tab; zoom resets to 100% on reload/navigation), **Recently closed tabs** (DATA → after History: title/domain/time, reopen in a new tab, survives a restart, dedup by URL, up to 25 entries, Clear list), and WebGPU **`GPUDevice.onuncapturederror`** with nested error scopes (demo PASS 7/7; 2 events per invalid operation, stale delivery, a single `GPUError` class — caveats listed). The English audit landing is live: `https://tenlux.tech/audit/?lang=en` (68/68 PASS). QA P13 (QA-052) on the final 0.5.2/vc42: A1 PASS 7/7, zoom/recent ok, x500 106.5 / 103.7 / 103.6 (all ≥103, FENCE clean), 0 crashes; izzy: install -r over standard → vc1038/0.5.2-izzy, launch ok (no feature run on izzy); features were checked earlier on vc41 candidates. Moto G60s only; the Tecno was not touched. One pre-existing PW-138 crash was seen once in an earlier long recent run (not a 0.5.2 regression; not fixed). Base 0.5.1's 6-thread updater, changelog markdown and Q4 JIT slice are included.

* **Zoom in the menu (50–300%).** The side menu between Navigation and Data has a “ZOOM: N%” section (RU “МАСШТАБ: N%”): Zoom in (+10%), Zoom out (−10%), Reset zoom (100%); 10% steps, limits 50–300%, disabled at the limits and reset disabled at 100%. It is per-tab: tab1 150% → new tab 100% → tab2 130% → back 150/130%; rotation does not reset zoom; RU/EN checked. Zoom really changes the page: `iw 432@100 → 392@110 → 288@150 → … → 864@50`, `dpr 2.5 → 3.75@150 → 1.25@50`; reset → 432/2.5. **Zoom is per-tab/per-document and resets to 100% on reload/navigation** (rev3; the menu stays in sync). Persisting across sites is not in 0.5.2. Pinch→menu is code-reviewed (shared `currentZoom`/`setZoomLevel`), not finger-tested (adb has no multitouch).
* **Zoom + WebGPU (`webgpu-i5-test.html`):** @100% — auto zero-copy, inline rect 750×750→1050×650; @130% — rect 1365×845, the canvas does not drift, HUD 120.6 fps, layer stats 95–118, readback done; @150% — stats 91–94 fps, rAF 120; reset→100 ~102 fps; rev3 @100 116–119, @110 120 fps; 0 crashes.
* **Recently closed tabs.** Menu → DATA → “Recently closed” right after History: a sheet with title + “domain · time” (just now / N min ago), the last closed on top; tap opens the page in a new tab and removes the entry; empty state without “Clear list”; “Clear list” clears; RU/EN, dark/light. Recorded: closing via the cross/menu, Close all (including the active tab, rev2), and the last tab; only http(s), not private/start pages. The list survives restart (`commit()` instead of `apply()`), dedups by URL, keeps up to **25** entries (by code; a 25+ UI run was not done), the title is the last known one. Fixed in rev2: close-all lost the active tab; `apply()` → `commit()` so the last tab survives finish.
* **PW-138 — pre-existing crash, not a 0.5.2 regression.** In one long recent run (≈15 min of intensive tab work) — 1 `SIGTRAP`: `ak_verification_failed` → `m_ref_count at AK/RefCounted.h:51`, stack `WebViewImplementationNative::evaluate_javascript` / `m_js_result_timer`. The PW-138 code (`b5edda25cd7`, 0.4.x) is not changed in the zoom/recent diff; published 0.5.1 has the same native binary. 4 repro attempts — none; after restart the crash buffer is empty; no other crashes. Not fixed — a separate ticket; other runs: 0 crashes/FATAL/ANR.
* **WebGPU `GPUDevice.onuncapturederror` (A1).** `GPUDevice.onuncapturederror` + `addEventListener('uncapturederror')`: validation/OOM/internal errors outside an error scope arrive as a `GPUUncapturedErrorEvent` with `.error.message`; nested `pushErrorScope`/`popErrorScope` deliver to the nearest matching scope. 7 files, +183/−13 (Rust WebGPU bindings, IDL, new `gpu_uncaptured_error_event.rs`); the key last-iteration fix — `GetTheParent for GPUDevice` → `None` (otherwise the event loop died after the first error). The event is delivered by a task after `submit()`/`popErrorScope()`. Demo `webgpu-051-uncaptured.html` **PASS 7/7** (T1 scope→GPUError; T2 onuncapturederror; T3 listener; T4 nested validation; T5 validation outside+internal inside; T6 render+readback MATCH, HUD 119.9 fps; T7 no handler — no throw).
* **A1 honest caveats.** One invalid operation may produce **2 events** (encoder- and submit/queue-level); **stale delivery** — errors before a handler is installed stay in the VM log and arrive at the next drain; `event.error` is a single `GPUError` without subclasses; the `new GPUUncapturedErrorEvent` constructor is not exposed; `preventDefault`/`cancelable` were not claimed and not tested; OOM/internal were not forced (validation only); dispatch at the end of `submit()`/`popErrorScope()`; auto mode without `webgpu-layer.flag`, the legacy layer was not run separately; `device.lost`/`destroy` as in 0.5.0.
* **Regressions and final QA-052 (0.5.2/vc42, Moto, JIT ON):** A1 demo **PASS 7/7**; i6/i5 baseline; zoom 100→110→reset; recent reopen; r32-dom **48/48**, r33-style **51/51**, r19-array 133/133, r22-sort 63/63, r23-cssom 52/52, r27-remove 37/37, r29-regexp 59/59, r30-freeze 60/60, splice 55/55, TA 57/57 · 46/46 · 66/66, webgl-texbuf 17/17; all 13 pages; **x500 106.5 / 103.7 / 103.6** (all ≥103); `WEBGL-FENCE` clean; **0 crashes/FATAL/SIGSEGV/ANR** in the final QA-052. **izzy:** `install -r` over standard → vc1038/0.5.2-izzy, launch ok (tab restored); no feature run on izzy. Earlier A1 rev4 QA gave x500 104.1/103.0/100.7 (third 2.3 below 103 — noise/heat); the final 0.5.2 QA rerun is 106.5/103.7/103.6.
* **Base 0.5.1 inside.** 6-thread HTTP Range updater with resume, mirrors from `latest.json`, MB/s + ETA (MB = 10⁶), markdown in “What's new” and the update sheet, Q4 JIT callbacks: `map(String)` 69.9 → 13.8 ms (−80%), `filter(Boolean)` −79%, `map(Number)` −69%, `cMapString` −80% for inlined built-in callbacks (user-defined unchanged; `Call:1→0` not claimed); Test262 JIT 53,530 / 579 / 2 / 0. 0.5.2 itself = 0.5.1 + zoom + recently closed + A1; no separate updater/markdown/Q4 changes.
* **Site:** the English audit landing is live — [tenlux.tech/audit/?lang=en](https://tenlux.tech/audit/?lang=en) (RU — [/audit/](https://tenlux.tech/audit/)); live check 68/68 PASS. Product page: [Limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page: [release-0.5.2](https://tenlux.tech/limes/release-0.5.2/); GitHub: [release v0.5.2](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.2); benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/); changelog: [changelog.json](https://tenlux.tech/limes/changelog.json).
* APK: `limes-0.5.2-arm64.apk` — 95,223,277 bytes (95.2 MB), versionCode 42, versionName 0.5.2, SHA-256 `80bc5ac46fb6326977db956c683e9188f8d5b38fb799cfa6ff03e3c1dd1af549`; izzy `limes-0.5.2-izzy-arm64.apk` — 95,222,785 bytes (95.2 MB), versionCode 1038, versionName 0.5.2-izzy, SHA-256 `afcd72f0eceb189abcff8cbb89173ffaa71d6498ce0fe02c537f08f0aee8f55a`; same TenLux certificate; installs over 0.5.1 (and 0.5.0) with data kept; 45 native `.so`; `assets/ladybird-assets.zip` in both. `latest.json` points to 0.5.2 (vc 42); `url` is site-primary, `mirrors`/`apk.mirrors`/`izzy.mirrors` are the GitHub v0.5.2 assets; `changelog` is 12 markdown items RU/EN.
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.2 patch series are not yet published here.

**Limes 0.5.1** (25 December 2026, [release v0.5.1](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.1)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.1 — a patch release for Limes 0.5.0: a faster built-in updater (6-thread HTTP Range download with resume, mirrors from `latest.json`, speed in MB/s and ETA), markdown in “What's new” and the update sheet (`**bold**`, `*italic*`, `` `code` ``), and the Q4 JIT callback slice: `map(String)` 69.9 → 13.8 ms (−80%, ~5×), `filter(Boolean)` −79%, `map(Number)` −69% for inlined built-in callbacks (user-defined callbacks are unchanged; `Call:1→0` is not claimed). Updater: 11.51 MB/s vs 2.06 MB/s on a throttled 2 MB/s-per-connection stand (×5.6), 22.45 s vs 23.36 s on the real Moto→tenlux channel (0–2× — the real-channel gain depends on the network). Test262 JIT 53,530 / 579 / 2 / 0, 0 per-file diffs; x500 104.6 / 104.3 / 104.5; Built-in median 25.3 s. WebGPU zero-copy and the 0.4.9 performance work from 0.5.0 are included. Moto only; izzy was not run on a device; the Tecno was not touched.

* **Updater: 6 threads, resume, mirrors.** The built-in updater downloads with six parallel HTTP Range streams (`THREADS=6`, `PARALLEL_MIN_BYTES=4 MB`, chunks `total/n`, `.part<i>` files, `Range: bytes=start+have-end`), probes `HEAD` / `GET Range: bytes=0-0`, falls back to a single stream when Range is unavailable or parallel fails, and tries mirrors from `latest.json` (`mirrors` / `apk.mirrors` / `izzy.mirrors`) with SHA-256 per candidate — on error/SHA mismatch it moves to the next URL; all failing is an error. An old manifest without mirrors is compatible.
* **Updater measurements (Moto, ROUND43).** Real tenlux, 6 threads: **22.45 s → 4.24 MB/s**; 16.01 s → 5.94 MB/s (mirror fallback after a 404 primary); 11.94 s → 7.97 MB/s; SHA ok. The 0.5.0 baseline (single stream, same tenlux) — 23.36 s (~4.07 MB/s), showing `%` only: **0–2× on the real channel**. Local throttled stand, 2 MB/s per connection: single stream **46.27 s (2.06 MB/s)** → 6 streams **8.27 s (11.51 MB/s)**, **×5.6** (the streams are truly parallel); no-Range fallback — 46.27 s, single stream. Resume was checked on a debug build (release is not debuggable): after kill it resumed 4.80 s, SHA ok. The `average` log on resume is inflated (log only).
* **Progress: MB/s, ETA and MB (10⁶).** `(downloaded, total, bytesPerSec, etaSec)`; speed — a 0.5 s window (in parallel — from the shared total), ETA = ceil(remain/speed); UI: `31% · 12.0 MB/s · ~6 s left · 29.6 / 95.2 MB` (RU: `31% · 12,0 МБ/с · осталось ~6 с · 29,6 / 95,2 МБ`); sizes and speed in MB (10⁶) and MB/s, no “MiB”; speed <10 MB/s — 2 decimals, ≥10 — 1 decimal; sizes `%.1f MB`. The single stream emits the same progress events (~0.5 s).
* **Markdown in “What's new” and the update sheet.** `changelogBullet` / `changelogMarkdown` / `appendChangelogInline`: `` `code` `` → `TypefaceSpan(MONOSPACE)` (no markup inside code); `**bold**` → `StyleSpan(BOLD)` (code inside is parsed recursively: `**bold `code`**` → bold + mono); `*italic*` → `StyleSpan(ITALIC)` (a nested `**` is not confused with the closing `*`: `*a **b** c*` → italic with bold inside). Unclosed markers (`**bold`, `` `code ``) and a lone `*` (`2 * 3`) stay plain text; empty `****` is not spanned; `***` and nested bold-in-bold are not supported. One shared `changelogSheet` serves the update sheet and “What's new”. The `changelog` in `latest.json` is markdown — **12 items** RU/EN. Verified: code in dex + ROUND44; the live sheet on the Q4 APK without an update/asset was not tested.
* **Q4 / JIT callbacks — −68…−80% on built-in callbacks.** The Q4 backbone `perf/jitcb3-050 @ de671e7551b` was merged into `fix/changelog-markdown-051 @ f13d3d44e20` → `feat/0.5.1-q4 @ 755d137d55b` (0 conflicts; 51 files, +4541/−548). A dynamic fast path for built-in callbacks: the call goes through a specialised path instead of the general slow path; user functions behave as before. Same-session A/B (release 0.5.1 vs 0.5.1+Q4, R=20,000 × 16 elements): `map(String)` 69.9 → **13.8 ms** (−80%, ~5×), `filter(Boolean)` 74.0 → **15.6 ms** (−79%), `map(Number)` 82.2 → **25.8 ms** (−69%), `cMapString` 60.5 → **11.8 ms** (−80%). User-defined callbacks (double/inline/large) are unchanged. **We do not claim** `Call:1→0` / `r35`/`r41` improvements — timings are the same.
* **Tests — Test262 JIT GO, zero new failures.** Host Test262 JIT (0.5.1+Q4): 54,111 → **53,530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT** (40.51 s), **0 per-file diffs** vs baseline-0.4.8-JIT and ROUND38-JIT; Map/TA/Array slices — 0 diff. On the Moto (Q4 APK, vc41): r32-dom **48/48** (Q5a in the base), r33-style 51/51, r19-array 133/133, r22-sort 63/63, r23-cssom 52/52, r27-remove 37/37, r29-regexp 59/59, r30-freeze 60/60, splice 55/55, TA 57/57 · 46/46 · 66/66, webgl-texbuf 17/17; x500 **104.6 / 104.3 / 104.5** (all ≥103); WEBGL-FENCE: 0 timeouts/fallbacks; 0 FATAL/SIGSEGV/ANR. The Q4 APK is the same 0.5.1 accumulator (updater + markdown) + Q4; `install -r` over 0.5.1-md — Success; the dex has `parallel download`, `falling back to a single stream`, `probe: total=`, `changelogMarkdown`/`changelogBullet`/`appendChangelogInline`.
* **Honest limits (0.5.1).** Q4 is for inlined built-in callbacks only; user-defined callbacks are unchanged; `r35`/`r41`/`Call:1→0` are not improved; upstream 2026.52 is not fully merged (only the 5 cherry-picks from 0.5.0 + the Q4 backbone). Updater: the real-channel gain is 0–2× (depends on the network/server); ×5.6 was measured on a local throttled stand; no Range — single stream; the `average` log on resume is inflated; mirrors are a SHA-256 fallback. Markdown: inline only (`***`, nested bold-in-bold, tables/headings/links not supported in the sheet); the live sheet on the Q4 APK without an update/asset was not tested. **Moto only** — the Tecno was not touched; the izzy APK was also checked on the Moto (ROUND45: WebGPU auto cube, readback MATCH=true, rAF 119–120 fps, x500 105.0, 0 crashes; standalone install/F-Droid not tested) (file/SHA and apksigner/aapt2 only); PSS/long soak were not measured in this round; the native 0.5.1 code (without Q4) equals 0.5.0 — the 0.5.0 regressions and WebGPU I1–I6 were not re-run. **WebGPU and 0.4.9 performance are as in 0.5.0:** WebGPU is a simplified layer, not the full spec (one union layer up to 8 canvases, one `rgba8unorm` color attachment, no MSAA/compute/storage/render bundles/query sets; `device.lost` only on `destroy()`; errors outside a scope do not go to `onuncapturederror`; 106–123 fps is the 3D cube on the Moto G60s, 120-frame windows of the merged candidate); `sort1 ≤ 2.8 s`, `getComputedStyle ≤ 35–40 ms`, `re` block ≤ 1.5–1.8 s were not reached; no Chrome comparison.
* **Included from 0.5.0 and earlier:** WebGPU zero-copy (textured 3D cube, readback, two canvases, auto mode, error scopes, `device.lost`/`destroy()`), the 0.4.9 performance package (style/CSSOM memo + getComputedStyle invalidation, freeze/seal one-shape, adaptive Array.sort + reverse, RegExp cache, classList/DOM), 5 upstream 2026.52 cherry-picks (session cookies, scoped cookie changes, JIT shape-declare, DOMTokenList in Rust, shared HTTP connections), and all 0.4.8–0.4.5 features as before.
* APK: `limes-0.5.1-arm64.apk` — 95,188,321 bytes (95.2 MB), versionCode 41, versionName 0.5.1, SHA-256 `f0642d8c051f6a767e96eeaaa97ad0c1bb03ebcebcf72184517c70e2a9d3bf85`; izzy `limes-0.5.1-izzy-arm64.apk` — 95,187,829 bytes (95.2 MB), versionCode 1037, versionName 0.5.1-izzy, SHA-256 `b32a431e00ab24a92aded74583957d87959687b9ee66194a13be6f8515875e3d`; same TenLux certificate; installs over 0.5.0 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
* Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.1 (versionCode 41); `url` is site-primary `https://tenlux.tech/limes/download/limes-0.5.1-arm64.apk`, `mirrors`/`apk.mirrors`/`izzy.mirrors` are the GitHub v0.5.1 assets; `changelog` in the manifest is 12 markdown items RU/EN.
* Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6, 0.4.7, 0.4.8, 0.4.9, 0.5.0 and 0.5.1 patch series are not yet published here.

**Limes 0.5.0** (25 December 2026, [release v0.5.0](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.0)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.0 — the release where WebGPU comes to Limes: a real `navigator.gpu` / `canvas.getContext("webgpu")` renders a textured 3D canvas through a GPU texture straight into the compositor layer (zero-copy) — **106–123 fps** on a Moto G60s (120 Hz display; 40 s run: 118.6 fps avg 8.43 ms), ~103–119 fps with two canvases, readback MATCH, and **no flags**: the inline layer enables itself. Real WGSL diagnostics, error scopes, `device.lost` and `device.destroy()`; textures, samplers, depth24plus, `drawIndexed`, resize. On top: the full 0.4.9 speed package (style-bench 717–815 → 402–490 ms, getComputedStyle 126.7 → ~47 ms, freeze+seal 1668 → 100 ms, sort2 2273 → 971–1071 ms, re.create 112–128 → 32–38 ms) and 5 upstream 2026.52 cherry-picks (session cookies, scoped cookie changes, JIT shape-declare, DOMTokenList in Rust, shared HTTP connections). WebGPU here is a simplified layer, not the full spec; Moto only; Test262 — GO on candidate `b9116dbc0a5`: 53,530 / 579 / 2 / 0. Everything from 0.4.9, 0.4.8, 0.4.7 and 0.4.6 is included.

* **WebGPU zero-copy (the headline).** `navigator.gpu` → adapter → device → queue; `canvas.getContext("webgpu")` → `GPUCanvasContext`; WGSL and render pipelines draw a textured 3D cube (depth24plus, `drawIndexed`) into the canvas GPU texture, and the compositor presents it through the layer (Skia `drawImageRect` → swapchain) — no CPU copy of the frame. On the Moto G60s (Mali-G76 MC4, signed 0.5.0, JIT): **106–123 fps** (120-frame windows), 40 s run — **118.6 fps** (avg 8.43 ms, p95 11.07); resize — 113.9 fps; rAF 120.0. The inline layer enables itself on a plain `<canvas>` after `getContext("webgpu")` — **no flags, no `data-webgpu`**; it follows scroll/resize and stops when you leave the page. `webgpu-layer-off.flag` is the opt-out; `webgpu-layer.flag` / `-inline.flag` remain debug overrides; `webgpu-spike.flag` is the CPU-copy A1 fallback.
* **What WebGPU can do in 0.5.0.** Render pipelines (topology triangle-list/triangle-strip/point-list, `cullMode`/`frontFace`, alpha blend), vertex/index/uniform buffers, bind groups (uniform / texture / sampler), `depth24plus`, `draw`/`drawIndexed`, `loadOp`/`clearValue`/`storeOp`, `mappedAtCreation`, `writeBuffer` with dataOffset/size, `writeTexture`, `GPUSampler` (nearest/linear, clamp/repeat), texture `rgba8unorm`, canvas resize, `unconfigure`/reconfigure. **Readback:** `mapAsync(GPUMapMode.READ)` + `getMappedRange()` + `unmap()`, `copyBufferToBuffer` and `copyTextureToBuffer` — uniform MATCH (maxDiff 1.91e-7), texture pixels MATCH (255,60,200 / 255,214,10 / 20,30,60); rAF keeps 120 fps.
* **Two canvases and the auto layer.** Per-canvas wgpu textures, depth and pipelines; **one union layer** over the canvases (up to 8 canvas ids in the VM): two canvases 750×750 + 600×750 → union 1350×750, **90.8–119.6 fps**; layout is sent to the compositor over JNI (`webgpu_layout`). The UI polls for marked canvases every 150 ms, lazily creates the SurfaceView over their union rect, hides/stops it when no canvas is in the viewport and restarts it on return. Ordinary pages create no layer.
* **Errors, diagnostics and lifecycle.** Real naga WGSL diagnostics in `getCompilationInfo()` and error scopes (invalid WGSL does not kill the worker); `pushErrorScope`/`popErrorScope` capture real wgpu validation/OOM/internal errors — **7 scenarios** (`writeBuffer` to a destroyed buffer / out of range, bind group mismatch, copy out of range, draw out of range, texture too large, zero-size buffer → `InvalidStateError`) return `GPUError` with the wgpu text, and the device keeps rendering (118.6 fps for 40 s). `device.lost` is a Promise resolved on `device.destroy()` with `{reason:"destroyed", message:"GPUDevice.destroy() was called"}`; `destroy()` really frees VM resources (`:Compositor` PSS 363,307 → 211,243 kB).
* **0.4.9 performance package — all inside 0.5.0.** Style/CSSOM repeated set: style-bench **717–815 → 402–490 ms** (−35…−44%; signed 0.4.9 runs 490.1 / 422.2 / 472.2 / 401.8, median 447; on the merged candidate valid median ~449.7, first run after install 755 is an outlier). `getComputedStyle` 126.7 → **~46–49 ms** (−63%; remove 6000: 701.5 → 35.1 ms). `Object.freeze`/`seal` 1668 → **100 ms** (−94%; freezeOnly 836 → 58, sealOnly 832 → 42). `sort2` 2273 → **971–1071 ms** (−54%), `reverse` 415 → **11 ms**, `sort1` 4096 → 3521–3878 ms. `re.create` 112–128 → **32–38 ms** (−70%; compiled-regex cache). DOM-bench 313–330 → **260–273 ms**; Built-in Objects 30.8–33.0 → **24.4–28.2 s**.
* **upstream 2026.52 — 5 cherry-picks (`perf/up052-049 @ 83882f245b0`).** Session cookies are dropped when a new session starts (#18666); cookie changes are sent only to documents that may use them (#19493); JIT shape-declare for `REGEXP.test` and `array.splice`; `DOMTokenList` hooks point at the Rust bindings (classList tail); RequestServer reuses HTTP connections within each top-level site (#18792/#19299) with a new `shared_connections.rs` test. x500 A/B: merged **103.8** (106.2 / 103.8 / 103.0) vs signed 0.4.9 **98.5** (103.2 / 95.3 / 98.5) — within the ±5–8 fps spread; WEBGL-FENCE 0 timeouts/fallbacks, 0 crashes.
* **Tests — Test262 GO, zero new failures.** Full tc39/test262 (54,111) on candidate `feat/0.5-merge-049 @ b9116dbc0a5`: **53,530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT**, identical non-JIT and JIT, **0 per-file diffs** vs 0.4.8 baseline, upstream `libjs-data`, ROUND33 and JIT vs non-JIT; the 579 FAILED are the same unsupported features, not regressions. On the Moto: r33-style 51/51, r32-dom 48/48, r23-cssom 52/52, r30-freeze 60/60, r29-regexp 59/59, r22-sort 63/63, r27-remove 37/37, r19-array 133/133, splice 55/55, TA 57/46/66/17; x500 (merged) 104.1 / 100.3 / 105.2; 0 FATAL/SIGSEGV/ANR; WebGPU regressions I1–I6 passed.
* **Known limitations (0.5.0).** WebGPU is simplified, **not the full spec**: one union layer up to 8 canvases (auto mode only; gaps between non-adjacent canvases are black, overlaps by `canvas_id`); one color attachment, format `rgba8unorm` only; no MSAA/resolve, compute, storage textures/bindings, render bundles, query sets, timestamps; no `mapAsync(WRITE)` / partial `mappedAtCreation`; `copyTextureToBuffer` is the I4 signature and there is no `copyBufferToTexture`; `device.lost` only on `destroy()` (no real device-loss detection; `GPUDeviceLostInfo` is a plain object); errors outside a scope do not go to `onuncapturederror`; scopes are not nested stacks; OOM was not provoked; synchronous mailbox requests need the layer already up; `destroy()` does not kill canvas textures/the layer; VM teardown on leaving the page is not done. **Moto G60s only** (120 Hz display; 120 fps is the display ceiling); the Tecno was not touched; izzy is assembled/signed — see Release notes for device status; PSS only in I4/I6 (app PSS 141–148 MB; `:Compositor` 211 MB after destroy vs 363 MB before); no soak longer than 40 s; leaks not investigated. A1/legacy flags remain (`webgpu-spike.flag` CPU-copy fallback, `webgpu-layer.flag`/`-inline.flag` debug override, `webgpu-layer-off.flag` opt-out). Q4 callbacks/`find`/`findIndex`/`map`/`filter` parked; upstream 2026.52 not fully merged; 0.4.9 targets `sort1 ≤ 2.8 s`, `getComputedStyle ≤ 35–40 ms`, `re` block ≤ 1.5–1.8 s were not reached; no Chrome comparison in this round, no parity claim. 0.4.5–0.4.9 functional limitations remain: Ozon antibot placeholder, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, PWA without push/background sync/WebAPK, TenVault read-only.
* **Included from 0.4.9 and earlier:** style/CSSOM memo + getComputedStyle invalidation, freeze/seal one-shape, adaptive Array.sort + reverse, RegExp cache, classList/DOM improvements; WebGL AHardwareBuffer + GPU fence, JavaScript JIT, GC/alloc tuning, nursery-lite, lazy `.buffer`; 0.4.7–0.4.5 features (adaptive GC ceiling, bulk splice, swipe/tap fix, WAM probe, extensions popup/AMO updates, Russian prompts, tabs, dark theme, PWA shell, ML Kit translator, TenVault bridge, bookmarks, MediaCodec crate) and older releases.
* APK: `limes-0.5.0-arm64.apk` — 95,182,993 bytes (90.8 MiB), versionCode 40, versionName 0.5.0, SHA-256 `9ecfabe808e659312b6b2c77cefeacb55bfdfd658d03fe109c5fbbca12fe1222`; izzy `limes-0.5.0-izzy-arm64.apk` — 95,182,521 bytes (90.8 MiB), versionCode 1036, versionName 0.5.0-izzy, SHA-256 `c40964e6ccec85a59147c2c3e671345c978def00d07576148556c48c565f3305`; same TenLux certificate; installs over 0.4.9 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
* Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.0 (versionCode 40).
* Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6, 0.4.7, 0.4.8, 0.4.9 and 0.5.0 patch series are not yet published here.

**Limes 0.4.9** (24 December 2026, [release v0.4.9](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.9)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.9 — a performance-and-fixes release on top of Limes 0.4.8: **no new features**, only faster existing paths and fixes; the WebGPU layer moved to the next release. On the Moto G60s (signed 0.4.9, JIT): style-bench 717–815 → 402–490 ms (−35…−44%), getComputedStyle 126.7 → ~46–49 ms (−63%; remove 6000: 701.5 → 35.1 ms), Object.freeze/seal 1668 → 100 ms (−94%), Array.sort sort2 2273 → 971–1071 ms and reverse 415 → 11 ms, new RegExp(re) 112–128 → 32–38 ms (−70%), DOM-bench 313–330 → 260–273 ms; x500 102–105 fps; 0 crashes. Everything from 0.4.8, 0.4.7, 0.4.6 and 0.4.5 is included.

* **Style/CSSOM: a repeated set of the same value is not parsed again.** CSSOM remembers the last set (a memo in `DeclarationBlock`); setting the same value again does not parse it or write the attribute. style-bench total on the Moto (signed 0.4.9): 490.1 / 422.2 / 472.2 / 401.8 ms, **median 447**, best 401.8; baseline 0.4.8 — 717–815 ms → **−35…−44%**. The spread on one build is 402–490 ms (device state); quote ranges, not one number.
* **getComputedStyle and invalidation after `remove`: the quadratic dependency is gone.** Walking a run of departed siblings once (`1753ecbce78`, Q1b) makes style update after `remove 3000` 98.2 → **17.9 ms** and after `remove 6000` 701.5 → **35.1 ms**; `getComputedStyle` in style-bench: 126.7 → **~46–49 ms** (signed phase 46.8–55.6, best 46.9; ~26–27 ms style update + ~17 ms reads). The ≤ 35–40 ms target was not reached.
* **Array: `sort` and `reverse`.** An adaptive natural-run sort with minrun plus a specialised comparator call path (`5272864a367`, Q2): `sort2` 2273 → **971–1071 ms** (−54%, ≤ 1.6 s target met), `reverse` 415 → **11 ms** (packed fast path), `sort1` 4096 → **3521–3878 ms**; the `sort1 ≤ 2.8 s` target was not reached (comparator 100 → 85–91 ns). `r22-sort` 63/63.
* **RegExp: a compiled-regex cache.** `new RegExp(pattern, flags)` with an already seen pattern reuses a compiled regex (`03b6ab44595`, Q3a): `re.create` 112–128 → **32–38 ms** (−70%); `lastIndex` slots are read/written directly, replacement matches are allocated at the first match and replacement-function arguments are built in place. `exec`/`replace` are within noise; the regexp block 2.60–2.94 → 2.43–2.50 s (the ≤ 1.5–1.8 s target was not reached). `r29-regexp` 59/59.
* **Object.freeze/seal: one shape instead of a chain of transitions.** The sealed/frozen shape is built in one step (`986f4bbde6f`, Q3b): freezeOnly 836 → **58 ms**, sealOnly 832 → **42 ms**, freeze+seal in classic3 1668 → **100 ms** (−94%); `obj.fields` 977 → 733 ms, `obj.json` 837 → 654 ms. `r30-freeze` 60/60.
* **classList, events and DOM: no-write for classList and fewer listener allocations.** `classList.add/remove` for tokens already present/absent and multi-token calls skip writing the attribute when nothing changed (`df72247a448`, Q5a; −40–50% on repeated adds); event listeners store Web IDL callbacks directly (upstream `2441b9c739`). **DOM-bench** 313–330 → **260–273 ms** (−14…−20%; 2 of 3 runs 260–273, third 307; median 273; ≤ 280 target met by median); **Built-in Objects** 30.8–33.0 → **24.4–28.2 s** (wide spread, no Chrome parity claim). `r32-dom` 48/48, `r33-style` 51/51.
* **Test262 — GO on the candidate.** The full tc39/test262 (54,111 tests) on a host LibJS build (x86_64): **53,530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT** without JIT and with JIT, identical; 0 new failures; process/metadata/harness/runner 0. GO is for the candidate `perf/dom2-049 @ df72247a448` (Q1b+Q2+Q3a+Q3b+Q5a), not the final commit; Q5b (CSSOM memo) and Q5a (events/classList) are LibWeb and are not covered by Test262 — they are checked on the device (`r33-style` 51/51, `r32-dom` 48/48, `r23-cssom` 52/52). 579 FAILED are the usual unsupported features, not regressions; host x86_64, not Android.
* **Checks on the signed 0.4.9 build (Moto):** `r33-style` 51/51, `r32-dom` 48/48, `r23-cssom` 52/52, `r30-freeze` 60/60, `r29-regexp` 59/59, `r22-sort` 63/63, `r27-remove` 37/37; x500 **102.2 / 105.1** fps; `WEBGL-FENCE`: created=3495, gpu_waits=3240, cpu_waits=0, timeouts=0, fallbacks=0; 0 crashes, no FATAL/SIGSEGV/ANR. On the RC build (`rc/0.4.9`): `r19-array` 133/133, `splice` 55/55, TA 57/46/66/17.
* **Known limitations (0.4.9):** style-bench fluctuates 402–490 ms on one build (phases fluctuate too); `getComputedStyle` ~46–49 ms (target ≤ 35–40 not reached); `sort1` 3521–3878 ms (target ≤ 2.8 s not reached); `sort2` 971–1071 ms and `reverse` 11 ms; Built-in Objects 24.4–28.2 s vs 30.8–33.0 (wide, no parity claim with Chrome — no Chrome comparison was made in this round); `re.create` 32–38 ms, `exec`/`replace` within noise, regexp block 2.43–2.50 s (target ≤ 1.5–1.8 s not reached); DOM-bench 260–273 ms (third run 307). **Moto only** — the Tecno was not touched; the izzy APK is assembled/signed (`apksigner`, `aapt2`) but was not run on a device. PSS was not measured; no long soak this round; x500 is two windows (102.2 / 105.1, lo 91.2–100.3). **Not in 0.4.9:** the WebGPU layer (moved to the next release), Q4 callbacks/`find`/`findIndex`/`map`/`filter` (parked), A1/IDL (moved), F1-fast numeric. There are **no new features**. 0.4.5–0.4.8 limitations still apply: Ozon antibot placeholder, no Widevine/DRM, signed Mozilla XPI only, GMS required for translation, PWA without push/background sync/WebAPK, TenVault read-only after confirmation.
* **Included from 0.4.8 and earlier:** full-resolution WebGL (AHardwareBuffer + GPU fence), JavaScript JIT, GC tuning, nursery-lite, lazy `.buffer`; adaptive GC ceiling, bulk `splice` + packed `includes`/`lastIndexOf`/`unshift`, swipe/tap fix, WAM probe; and all 0.4.5 features (extensions popup/AMO updates, Russian prompts, tabs, dark theme, PWA shell, ML Kit translator, TenVault bridge, bookmarks, MediaCodec crate) and older releases.
* APK: `limes-0.4.9-arm64.apk` — 93,054,821 bytes (88.7 MiB), versionCode 39, versionName 0.4.9, SHA-256 `fb484b4cc4aa8d1e5a00633eab17ed414eef59618c1570bf62b78ce0612357f9`; izzy `limes-0.4.9-izzy-arm64.apk` — 93,054,357 bytes (88.7 MiB), versionCode 1035, versionName 0.4.9-izzy, SHA-256 `ed5e915986ba4ff4165da60dede0c1f65b1d42d3a43d151a2ccb2866ed7806a8`; same TenLux certificate; installs over 0.4.8 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
* Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.9 (versionCode 39).
* Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6, 0.4.7, 0.4.8 and 0.4.9 patch series are not yet published here.

**Limes 0.4.8** (24 December 2026, [release v0.4.8](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.8)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.8 — a focused release on top of Limes 0.4.7: mid-array `splice` now moves the tail in bulk (200 insertions 5.4–5.8 → 0.2–0.3 ms, ×~20; the whole p5 7.1–8.0 → 2.3 ms on the Moto / 1.9 ms on the Tecno), CSSOM/style value parsing moved to Rust with a `cssText` early-out (style-bench on the Moto 1361 → 758 ms, −44%; `cssText` 352.8 → 55.0 ms, −84%), and the first host LibJS build ran the full Test262 (54,111 tests: 53,530 passed / 579 failed / 2 skipped / 0 timeout, 0 per-file differences from upstream). The side drawer now has “Benchmarks & tests” → https://tenlux.tech/limes/lab/. Everything from 0.4.7, 0.4.6 and 0.4.5 is included.

* **Array: mid-array `splice` in bulk.** The packed growth branch (`item_count > delete_count`) no longer shifts the tail element by element through `indexed_put`: `items: Vec<Value>` are collected, one `core::ptr::copy` moves the tail right, `copy_nonoverlapping` writes the inserted items and the size is set once. `splice_mid_insert200`: 5.4–5.8 → **0.2–0.3 ms** on the Moto and the Tecno; `iso_splice_mid200` 6.0–6.5 → 0.2–0.3 ms; the whole p5 7.1–8.0 → **2.3 ms (Moto) / 1.9 ms (Tecno)** (goal ≤ 4 ms met). Conditions are unchanged (simple packed, default prototypes, `size == initial_length`, extensible, writable length, ≤ u32::MAX); holey/sparse, frozen/preventExtensions, non-writable length and subclasses take the generic path. `r19-array` 133/133, `splice-test` 55/55.
* **p4 did not change.** 117.0 ms (Moto) / 112.0 ms (Tecno); most of it is `find` + `findIndex` (58–62 ms), still JS compiled by the JIT. A native `find`/`findIndex` was tried and was **slower** than JIT-JS (70.3 vs 58.0 ms on the Tecno; 74.6 vs 62–64 ms on the Moto) and was reverted; that needs the call path/inlining (B2), not a native loop.
* **CSSOM and style: parsing values in Rust + `cssText` early-out.** Upstream `f2e11677c7` (“Parse CSSOM property values directly in Rust”, 9 files, +86/−76) removes the C++ `web_css_style_map_parse` → `parse_css_value` FFI round-trip from `CSSStyleProperties` setters. Our F2 (`cssText` string early-out, 4 files, +45) remembers the last `cssText` and returns early when the same text is assigned and declarations have not changed since; the cache is reset on any other change (`declarations_changed()`, `setAttribute('style')`, adopt/copies, `removeProperty`, etc.) and invalid setters leave it intact. `r23-cssom-test` 52/52 on 0.4.7 and on the final 0.4.8 build (26 new F2 checks).
* **Style-bench (Moto, medians, 20k set operations per phase):** total **1361.1 → 758.2 ms (−44%)**; `cssText` 352.8 → **55.0 ms (−84%)** (54–60 ms in all 4 final runs; the upstream fix alone had made it 415.0 ms); `setProperty` 112.5 → 69.0; `colorVar` 118.9 → 72.8; `displayToggle` 93.2 → 57.5; `opacityVar` 141.8 → 94.9. `getComputedStyle` is untouched: 126.7 ms vs the 11.5 ms Chrome reference (0.4.9). dom-bench: total 373.5 → 329.3 ms (−12%), style phase 124.5 → 90.4 ms (−27%). Spread is wide (baseline 1229–1481, final 735–894); **Moto only** — the Tecno was not measured in this round; the Chrome style reference (162 ms) was taken on the Tecno and is not a one-to-one comparison.
* **Test262: the first full run on a host LibJS build.** A host LibJS build (x86_64 Linux, clang 20.1.8, separate worktree `host-tests/0.4.8` off `release/0.4.7`) and `test262-runner` were built for the first time; the full tc39/test262 (HEAD `3bdf15a6e251`, 54,111 tests after excluding 295 fixtures) was run with both `ENABLE_JS_JIT=OFF` and `ON`: **53,530 passed / 579 failed / 2 skipped / 0 timeout** on both, **0 per-file differences** from upstream `libjs-data`. The one timeout before the fix (`test/staging/sm/String/replace-math.js`) was fixed by upstream `2281b50a873` (“Check the size of expanded replacements before allocation”) — it now passes in 0.0155 s. The 579 failures are unsupported features (163 source-phase imports/import attributes, 99 `import defer`, 87 Promise keyed combinators, 65 ArrayBuffer immutability, 64 ShadowRealm, 34 stack overflow/TCO, 20 decorators, 8 RegExp v/u-mode buffer-boundaries, 8 AbstractModuleSource, 32 misc), not regressions; 2 skipped are `Atomics.wait` tests with `CanBlockIsFalse` (same as upstream). Host x86_64, not an Android runner; `test262-parser-tests`, `test-js`, `test-wasm` were not run.
* **Side drawer: “Benchmarks & tests” → Limes Bench.** A new item “Тесты и замеры” (EN: “Benchmarks & tests”) with the `ic_article` icon opens **https://tenlux.tech/limes/lab/** — the public Limes benchmark pages (WebGL, TypedArray, Array and more). RU and EN strings; available from the menu on any page; lab is a normal site with no special permissions.
* **Honest about GPUScore: a harness bug, not ours.** The `TypeError: Cannot read properties of null (reading 'appendChild')` in `_addTiming`/`benchmarkHelpers.js:173` reproduces in **Chrome 159** on the same Moto with the same stack: the top-level wrapper (`/run/tests/.../?bmQueueIndex=…`) has no `#bm-dashboard`, while the real test runs in an iframe (`content.html`, where the dashboard exists) and passes. Our iframes/blob/srcdoc/about:blank/sandboxed frames work. **No engine fix was made or needed.** Because the wrapper→iframe→navigation cycle (Limes 9.39 / 7.39 / 43.0 s vs Chrome 4.1 / 3.86 / 18.3 s) measures wrapper/load time, GPUScore core-test (Array/Bitwise) numbers are skewed by the harness and are not used for public claims. Local same-page references on one Moto: **Bitwise 375 vs 272 ms (1.38×)**, **Built-in 32.29 vs 16.47 s (1.96×)** — we are still slower.
* **What was tried and not shipped.** For Built-in, a natural-run adaptive merge sort + packed `Array.prototype.reverse` fast path: `reverse` 412 → 10 ms, `sort2` 2227 → ~1476 ms, but the Built-in total only moved 30.88 → 30.54 s (1–4%, within baseline spread, below the 10–15% bar) → reverted. B2 (call feedback → CallDirect) and B3 are not in. The WebGPU spike (wgpu-native + naga, `WGPU_TRI_PASS` on the Tecno) is research only, 0.4.9+; there is still no WebGPU in the browser (the GPUScore WebGPU test is Skipped). `find`/`findIndex` native was reverted; `getComputedStyle` (126.7 vs 11.5 ms) is left for 0.4.9.
* **Checks.** `r23-cssom-test` 52/52; `r19-array` 133/133; `splice-test` 55/55; `ta-semantics` 57/57, `ta-nursery-sem` 46/46, `ta-lazybuf-sem` 66/66, `webgl-texbuf` 17/17; x500 on the Moto 103.2 / 104.8 fps; Test262 on the host build (JIT OFF and ON) 53,530 / 579 / 2 / 0; 0 crashes/FATAL/SIGSEGV/ANR; FATAL/SIGSEGV/ANR absent from logcat. The Tecno was not part of the CSSOM round; the 10-minute soak, the swipe matrix and the WAM smoke of 0.4.7 were not repeated.
* **Known limitations (0.4.8):** “×20” is `splice_mid_insert200` (200 mid-array insertions, 5.4–5.8 → 0.2–0.3 ms); the whole p5 is 2.3/1.9 ms; p4 is unchanged at 117/112 ms. Style/dom is Moto-only with a wide spread; `getComputedStyle` 126.7 vs 11.5 ms; per-set prepare/invalidation 94.9 vs 22.4 ms. The GPUScore `_timingsEl` TypeError is a page bug (reproduces in Chrome 159); core-test cycle numbers are skewed and not used; local references show Bitwise 1.38× and Built-in 1.96× slower than Chrome, so there is no “faster Built-in/Bitwise” in 0.4.8. Bitwise/Built-in, `find`/`findIndex` and `getComputedStyle` are not accelerated; WebGPU is not in 0.4.8; Test262 is a host x86_64 build (579 failures are unsupported features, 2 skipped; parser/`test-js`/`test-wasm` not run); no 10-minute soak (not repeated). 0.4.5–0.4.7 limitations still apply: Ozon antibot placeholder, no Widevine/DRM, signed Mozilla XPI only, GMS required for translation, PWA without push/background sync/WebAPK, TenVault read-only after confirmation.
* **Included from 0.4.7 and earlier:** swipe/tap fix, WAM probe heuristic, adaptive GC ceiling, bulk `splice` + packed `includes`/`lastIndexOf`/`unshift`; full-resolution WebGL via AHardwareBuffer + GPU fence, JavaScript JIT on Android, GC/alloc tuning, nursery-lite, lazy `.buffer` + direct read; 0.4.5 features (extensions popup/AMO updates, Russian prompts, tabs, dark theme, PWA shell, ML Kit translator, TenVault bridge, bookmarks, MediaCodec crate) and 0.4.4–0.4.0 as before.
* APK: `limes-0.4.8-arm64.apk` — 93,036,965 bytes (88.7 MiB), versionCode 38, versionName 0.4.8, SHA-256 `e05f441030e0279825a7d10cb9d8e1b00beb69f4d38e1dee6e8d615802ea1e39`; izzy `limes-0.4.8-izzy-arm64.apk` — 93,036,493 bytes (88.7 MiB), versionCode 1034, versionName 0.4.8-izzy, SHA-256 `23c85d683afb3c1ac2a9b04e2fb34d0b2e0ec79c029a130dfa9e4b8f50912d1b`; same TenLux certificate; installs over 0.4.7 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
* Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.8 (versionCode 38).
* Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more); the side drawer in 0.4.8 has a “Benchmarks & tests” item that opens the same page.
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6, 0.4.7 and 0.4.8 patch series are not yet published here.

**Limes 0.4.7** (24 December 2026, [release v0.4.7](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.7)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.7 — a focused performance-and-fix release on top of Limes 0.4.6: faster Array operations (bulk `splice`, packed `includes`/`lastIndexOf`/`unshift`), a GC with an adaptive ceiling for heavy pages, a touch fix so swipes no longer open links, and a WAM probe heuristic. Everything from 0.4.6 and 0.4.5 is included.

* **Array: bulk `splice`, faster search and `unshift`.** The packed `splice` fast path now moves the tail with one `core::ptr::copy` instead of element-by-element writes (~1.8 billion moves per iteration before). `includes` and `lastIndexOf` got packed fast paths (SameValueZero / IsStrictlyEqual) and `unshift` gets one `ptr::copy` to the right. Local GPUScore-compatible Array test: Tecno 70.3 → 8.16 s (×8.6), Moto 50–82 → 10.79 s; Array page start 19.9 → 2.47 s (r16) / 3.16 s (r17, Moto), 1.0 s (Tecno).
* **p4/p5 numbers (`r17-search`, N=3500, ms).** `includes` 162.6 → 24.9 (Moto) / 23.0 (Tecno); `lastIndexOf` 189.7 → 15.6 / 14.4; p4 430.4 → 122.2 / 111.4 (Chrome 159 reference 47). `unshift` 126.5 → 0.6; `splice-end` 8.2 → 0.4; p5 141.4 → 7.7 / 7.0 (reference 3). `find`/`findIndex` (58–64 ms) and `splice(mid,0,…)` (5.3–5.8 ms) are not changed.
* **`_timingsEl` is a page bug.** The `TypeError: … appendChild on null "_timingsEl"` in GPUScore reproduces in Chrome 159 on the Moto with the same stack; the real test runs in an iframe. Nothing was changed in the engine.
* **GC for heavy pages: a ceiling no lower than 2× live data.** In `LibGC/Heap.cpp` the ceiling is now `max(fixed_max, 2 × live_cell_bytes)` instead of hard 16 MB, so pages with 68–105 MB live no longer collect every 16 MB. For a small heap (x500) behaviour is unchanged. Moto GPUScore, 130 s: threshold 204 MB, 99 collections / 3.79 s (2.9% of the time) with 1752 MB allocated. Google scroll: 12 collections / 971 ms → 7 / 572 ms. Cost: PSS on heavy pages can be higher by ~100–150 MB; one pause is still ~100–160 ms.
* **x500 is not broken.** Moto 103.4 / 105.0 fps; Tecno 110.3 / 107.2. 5-minute x500 soak on the Moto: median 102.8, mean 101.9, p5 94.9, min 2.0 (a short pause), max 111.2; GC 4.1%, 0 lazybuf materialisations, 0 crashes. The 10-minute soak was not repeated.
* **Swipes no longer open links (P0).** Slop is measured from `ACTION_DOWN`; UP beyond slop is a `touchcancel` (with a wheel/fling flush), never a `touchend`; a 60 ms flick with no MOVE (the Tecno quirk) is a swipe too; a tap during inertia does not click; pinch UP → `touchcancel`; a single tap still works. Regression matrix: slow 4000/1500, normal 300, flick 60/120 + tap → click=0, scroll grows; single tap → click=1. Google: swipes do not navigate; a tap opens a result. Pinch was not tested on a device (`adb input` cannot do two fingers); a manual check is needed.
* **WAM probe heuristic.** A “none” answer arriving more than 800 ms after the probe started (busy main thread) no longer schedules retries; fast pages keep both retries; the auto-probe after a URL change moved 900 → 1500 ms. GPUScore: `probe-timeout` 0, 9 probes over 130 s versus 18 over 150 s; `tenlux.tech/limes` none with retries, `en.wikipedia.org` ok (manifest “Wikipedia”).
* **Checks.** `r17-array` 67/67 (Moto and Tecno), `splice-test` 55/55, `ta-semantics` 57/57, `ta-nursery-sem` 46/46, `ta-lazybuf-sem` 66/66, `webgl-texbuf` 17/17; swipe matrix and Google on both devices; 0 crashes/FATAL/ANR/WebContent deaths; x500 and the 5-minute soak without regressions.
* **Known limitations (0.4.7):** “×8” is the local Array test on the Tecno; the full 0.4.7 GPUScore Overall was not re-measured and the full site was not run; we are still slower than the Chrome 159 reference on p4/p5/Array, bitwise (7.8–11.6 vs 0.87 s) and built-in (38–59 vs 17.8 s). Bitwise/built-in are not in 0.4.7: JIT call IC/inlining and `try/catch` are 0.4.8+; `find`/`findIndex` 58–64 ms. Pinch not device-tested; PSS +~100–150 MB on heavy pages is an estimate; a long Tecno generic (Vue/React) run with adaptive GC was not measured separately; 10-minute soak not run (5-minute only); no WebGPU (Skipped); Test262/host tests not run. 0.4.5/0.4.6 limitations still apply (Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, PWA without push/background sync/WebAPK, TenVault read-only).
* **Included from 0.4.6 and earlier:** full-resolution WebGL via AHardwareBuffer + GPU fence, JavaScript JIT on Android, GC/alloc tuning, nursery-lite, lazy `.buffer` + direct read; 0.4.5 features (extensions popup/AMO updates, Russian prompts, tabs, dark theme, PWA shell, ML Kit translator, TenVault bridge, bookmarks, MediaCodec crate) and 0.4.4–0.4.0 as before.
* APK: `limes-0.4.7-arm64.apk` — 93,014,585 bytes (88.7 MiB), versionCode 37, versionName 0.4.7, SHA-256 `c0617ebdf6e4a1606b553276cf440e4db5676de2e9db129c5436892a0b98aeea`; izzy `limes-0.4.7-izzy-arm64.apk` — 93,014,125 bytes (88.7 MiB), versionCode 1033, versionName 0.4.7-izzy, SHA-256 `889b2b666eeacc47f3d8248a63f99c6aa1132f948c444f0e2ad8527a60f050b6`; same TenLux certificate; installs over 0.4.6 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
* Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.7 (versionCode 37).
* Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6 and 0.4.7 patch series are not yet published here.

**Limes 0.4.6** (24 December 2026, [release v0.4.6](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.6)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.6 — a performance release on top of Limes 0.4.5: full-resolution WebGL up to 104–105 fps on the Moto G60s (AHardwareBuffer + GPU fence, no CPU copy), a JavaScript JIT on Android, a shorter GC, a bump arena for small ArrayBuffers and a lazy `.buffer` with direct read. Everything is on by default and can be rolled back with kill-switch files. Everything from 0.4.5 and earlier is included.

* **Full-resolution WebGL: up to 104–105 fps on the Moto G60s.** Synthetic `webgl3d?n=500` (1080×2460, DPR 2.5) went from 28.3–28.7 fps on the CPU path to 104–105 fps — about 3.7× faster than our CPU path; 10-minute soak median 104.9 (mean 104.2, min 78.4 with two short dips, max 112.5). x150 — 120.0 fps (rAF ceiling); 120 Hz `cssanim` — 119.0. No DPR cap: the canvas keeps its full resolution (1080×2285 at DPR 2.5). These are synthetic benchmark numbers from one device; see the limitations.
* **AHardwareBuffer + GPU fence, no CPU copy.** ANGLE renders GLES straight into an AHardwareBuffer; the same buffer is imported through EGLImage/VkImage into Skia. Three AHBs rotate per context; `glFlush` → EGL native fence → `VkSemaphore` → `GrDirectContext::wait`, with no `glFinish` on the present path. `flush` 10.8 → 0.2 ms (3.25 ms in the MVP with `glFinish`); raster copy 3.4 ms → ≈15–25 µs. CPU-wait fallback and full `glFinish`/CPU rollback; `preserveDrawingBuffer=true` takes the CPU path; readback does `glFinish`. Verified: orientation, alpha pm1/pm0, readPixels/toDataURL, resize drill (60 allocations, 7 sizes, 0 fallbacks).
* **JavaScript JIT on Android.** `ENABLE_JS_JIT=ON`: the ARM64 Rust JIT runs under the stock `RendererSandboxAndroid` (RX allowed, W+X forbidden) with no sandbox disabled. `webgl3d?n=500`: 47.3/47.6 → 69.2/68.7 fps (+45%); `lab mulonly` 7.89 → 2.00 ms, `jsmath-noalloc` 10.38 → 2.30 ms. `js-jit-off.flag` returns 47.8.
* **GC: 1.6–2.6 ms pauses instead of 10–14.** `ArrayBuffer::finalize` no longer frees the backing store in stop-the-world — freeing moved to the cell destructor during incremental sweep; the finalisation phase 8.3–11.6 → 0.34–0.71 ms. GC share of wall time: 12.1% (JIT soak before tuning) → 4.3–4.5%.
* **GC/alloc tuning.** A fixed 16/16 MB threshold (the adaptive one crept to 25–46 MB with 26–49 ms pauses), a 2 ms sweep slice, up to 96 warm small slabs, an inline cached view (`alloc16` 1475 → 1289 ns) and a 16 KiB external-memory batch.
* **nursery-lite: a bump arena for small ArrayBuffers.** For `new Float32Array(len)` and `new Float32Array([...])`, data up to 1 KiB is bump-allocated from 1 MiB chunks (up to 16) inside the primitive-storage cage; dead buffers are not freed one by one. x500 window medians 74.6 → 88.6 (mean 73.9 → 88.1); 5-minute soak median 86.4; GC time −48%; PSS 140.5 MB; `ta-nursery-sem` 46/46.
* **Lazy `.buffer` + direct read: one GC cell instead of two.** `new Float32Array(...)` creates no ArrayBuffer cell and no GcWeak until `.buffer` is requested; the TypedArray owns the storage, and `.buffer` materialises an ArrayBuffer in the TA's realm and moves the storage without copying. WebGL reads bytes directly from the lazy TA: **0 materialisations** in x500 and the 5-minute soak. x500 windows 103.3/105.1; 5-minute soak mean 104.5, median 105.0; `ta-lazybuf-sem` 66/66, `webgl-texbuf` 17/17.
* **Everything on by default; kill-switches.** The release JIT build enables the whole set with no flags. Kill-switches are files in `/sdcard/Android/data/tech.tenlux.ladybird/files/` (read once per process; x500 median): default 104–105 → `js-lazybuf-off.flag` 90.0 → `js-nursery-off.flag` 86.9 → `js-jit-off.flag` 47.8 → `webgl-fence-off.flag` 53.8 → `webgl-shared-off.flag` 34.8. The non-JIT build keeps the old behaviour (x500 28.3 without flags; 50.3 with explicit JS flags); there is no UI toggle yet.
* **Checks.** `ta-semantics` 57/57, `ta-nursery-sem` 46/46, `ta-lazybuf-sem` 66/66, `webgl-texbuf` 17/17, `webgl-contextloss` multi-canvas 11/11; WebGL correctness (anim, alpha, preserve, resize); 10-minute soak: 0 errors/crashes, 0 materialisations, PSS 149.8 MB, `gpu_waits=63480`, `cpu=0`, GC 4.3%. Real sites: tenlux.tech, en.wikipedia.org, threejs.org render; vk.com 4/5 (one transient “PAGE CRASHED”); youtube.com has a slow first load (also with the JIT off, not a regression); manual input/scrolling was not tested.
* **Known limitations (0.4.6):** the numbers are from the synthetic `webgl3d`/`webgl3d-lab` benchmark on one Moto G60s and depend on device/heat — not a promise for every site; the 10-minute soak has two short dips (min 78.4 fps); Test262 and host tests were not run (no host build / vcpkg / test262 checkout); WebGL context loss is untested (`WEBGL_lose_context` is not implemented); no UI toggle; PSS +9–11 MB (149.8 vs 140.5 MB baseline; TypedArray cell +56 B); one documented `unsafe` block deriving `Vm` from the realm cell; vk.com 1 transient failure in 5; YouTube slow first load; the crash reporter cannot write in the sandbox. 0.4.5 limitations still apply (Ozon antibot placeholder, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, PWA without push/background sync/WebAPK, TenVault read-only after confirmation).
* **Included from 0.4.5 and earlier:** extension popup and AMO updates (uBlock Origin 1.77.2 → 1.77.4), Russian prompts, Share/Copy address, tab search/groups/pins, dark theme for sites, PWA install with offline fallback, on-device ML Kit translation ru ⇄ en with “Languages”, TenVault 0.1.15+ password bridge, bookmark import/export, MediaCodec core on `tenlux-mediacodec` 0.5.0-alpha.3; 0.4.4–0.4.0 as before.
* APK: `limes-0.4.6-arm64.apk` — 93,018,513 bytes (88.7 MiB), versionCode 36, versionName 0.4.6, SHA-256 `43b789f5105992a5b1d7ba3bb47aa598d6f038a812b4cc5b63c9c099dc3bc0c9`; izzy `limes-0.4.6-izzy-arm64.apk` — 93,018,061 bytes (88.7 MiB), versionCode 1032, versionName 0.4.6-izzy, SHA-256 `06c7c2529a96c627fc7a55ac2483f75c8b9b8332844d16d2df046687085b919b`; same TenLux certificate; installs over 0.4.5 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both; the APK grew from 87.7 to 88.7 MiB.
* Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.6 (versionCode 36).
* Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6 patch series is not yet published here.

**Limes 0.4.5** (21 December 2026, [release v0.4.5](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.5)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.5 — a feature release on top of Limes 0.4.4: extension action popup and AMO updates, Russian extension prompts, Share/Copy address, tab search/groups/pins, dark theme for sites, PWA install with offline fallback, on-device ML Kit translation (ru ⇄ en) with a single “Languages” screen, the TenVault 0.1.15+ password bridge, and bookmark import/export.

* **Extensions: bottom-bar action button and popup.** An enabled, loaded extension with `browser_action`/`action` gets a button in the bottom bar; the popup opens as an overlay above the page and closes with Back or the scrim. The uBlock Origin 1.77.4 popup paints in the default GPU mode (Moto, B1 branch). Limits: fixed card size, no badge/custom icon, `onClicked`-only extensions and `page_action` are not included.
* **Extension updates via AMO API v5.** The Extensions screen checks addons.mozilla.org on open (throttled) and on “Check for updates”; “Update available for X…” → “Update” downloads a Mozilla-signed XPI and hands it to the standard install/update prompt. Verified live: uBlock Origin 1.77.2 → 1.77.4. `can_review`/review rows show “Not loaded” with “Check”; the optional-permissions prompt works and is remembered.
* **Russian extension prompts.** Engine install/update/permission/notice strings are localized to Russian with English fallback; the vague catalog error toast is fixed; extension descriptions follow the UI language.
* **Share, copy address, clearer errors.** Share sends title + URL; new “Copy page address” drawer item; failed downloads show a notice and remove the progress card; page-load failure shows a short toast; the download notice timeout leak is fixed.
* **Tabs: search, groups, pinned.** Case-insensitive substring of title or URL; private tabs excluded; lazy/restored tabs matched without loading. Sections “Pinned → groups → Others”; create/rename/delete groups, move tabs between groups, pin; persisted across launches in SessionStore. Private tabs stay in “Others” and are never persisted.
* **Dark theme for websites.** Global toggle (off by default) plus a per-site “Same as settings / Always dark / Always light”; applied by the engine before paint without a restart; photos are not inverted; pages with their own dark theme are untouched. Verified on the branch (Tecno); the Moto smoke covered the toggle, toasts and persistence.
* **PWA: install as an app and offline fallback.** “Install app” for sites with a valid manifest, otherwise an honest “Add to home screen” shortcut. Standalone window without an address bar, manifest theme/icons/scope/splash. Service workers already worked in 0.4.4; new in 0.4.5 are the installed-PWA shell and the offline fallback (SW app opens offline from cache; other sites and regular tabs get “No connection to the site” with Retry/Open in Limes). Certificate errors are not masked. Push, background sync and WebAPK are not supported. Install sheet, standalone and offline were verified on the branch (Moto); the release-build smoke covered the install sheet.
* **On-device translation (ML Kit ru ⇄ en) and “Languages”.** Long-press → “Translate selection” or the drawer item opens an overlay with translation, direction switch and copy; the page DOM is untouched. Settings → “Languages” combines interface language (System / English / Русский) with the “Russian → English” and “English → Russian” packs, live statuses, “Download the missing one” and “Download both (Wi‑Fi)” (one pack at a time, Wi‑Fi only, stops on first error). Offline after download verified in airplane mode (“weather” → “погода”). GMS required; no cloud fallback; the “both packs missing” prompt is compiled/code-reviewed but was not exercised on a device (GMS kept reporting the EN pack as downloaded after delete).
* **TenVault bridge (B8b).** Settings → “Password source for websites” → TenVault (default: local storage; the bridge is off by default). Requires TenVault 0.1.15+; only the TenVault release-key signer is accepted. Confirmation in TenVault shows the site and matching logins (passwords hidden); “Allow for 60 s” → “Fill password” sheet → login/password filled, no auto-submit; “Deny” fills nothing. Origin-filtered; lease revoked after fill; read-only fill, saving from forms stays local. Moto E2E used a side-by-side TenVault 0.1.15 build signed with the same release key (the owner's installed 0.1.14 was untouched): allow/deny, third-party probe denied 5/5, no secret leaks, FATAL/ANR 0. Locked vault, expired lease and revoke-on-background were covered on the branch and by 28 unit tests.
* **Bookmarks: file import/export.** Settings → “Bookmarks” (and “Import and export…” in the bookmarks sheet): list with delete, SAF export/import, JSON v1 and Netscape HTML, merge/replace with confirmation and a skip report. Password export/import already existed in Limes.
* **Under the hood: MediaCodec core on `tenlux-mediacodec` 0.5.0-alpha.3.** The Rust MediaCodec core is replaced by the crates.io crate behind thin adapters; MediaServer, registry/blacklist/producers and the FFmpeg fallback stay; codecs unchanged (H.264, H.265, VP9, AAC). Host tests: 80 adapter + 211 MediaServer. H.265 caveat: full-stream parity was not demonstrated on the Moto (vendor decoder emitted only the last frame through both old and new cores); the extra I420 copy costs ≈ +0.43 ms/frame at 720p (4K not measured). Service Worker helper slots extended to WebContent8..15; IME guards for the popup and page restore.
* **Included from earlier releases:** 0.4.4 (no orphan WebContent1 after a long SAF session; UA product token now `Limes/0.4.5`, Chrome/159.0.0.0 Mobile kept), 0.4.3 (AMO catalog card, unsigned-extension developer toggle off by default, icons/descriptions from manifest), 0.4.2 (WebExtensions on Android, SAF XPI install, uBlock Origin, 16 slots, prompt routing, pending cleanup), 0.4.1 (Russian TLS — Russian Trusted Root CA / Sub CA 2024 — **already in 0.4.1, not new**; rendering, OTP, audio fixes), 0.4.0.
* **Known limitations:** Ozon antibot placeholder (separate task); RuStore — 0.4.4 is separately in moderation there and 0.4.5 is not published on RuStore (GitHub + tenlux.tech only); extensions limited to signed Mozilla XPI by default (unsigned only with the developer toggle, off by default; Chrome Web Store/CRX unsupported; popup limits above; `update_pending` not observable in the Android UI); translation requires GMS and the “both packs missing” prompt is not device-exercised; PWA push/background sync/WebAPK unsupported; TenVault needs 0.1.15+ and is read-only; MediaCodec H.265 parity caveat and +0.43 ms/frame at 720p; Widevine/DRM unsupported; the APK is about 92 MB (87.7 MiB, +~9.2 MB mostly ML Kit).
* APK: `limes-0.4.5-arm64.apk` — 91,995,845 bytes (87.7 MiB), versionCode 35, versionName 0.4.5, SHA-256 `36162d3536c623ddefafcd45f19b3e750c32c85e11e09ba35b33d57dddd174ad`; izzy `limes-0.4.5-izzy-arm64.apk` — 91,995,381 bytes (87.7 MiB), versionCode 1031, versionName 0.4.5-izzy, SHA-256 `ca656441d051f1651895a1895df6ca8402a767a332753a491dd50e785cf637e1`; same TenLux certificate; installs over 0.4.4 with data kept; 45 `.so` (44 + `libtranslate_jni.so`).
* Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.5 (versionCode 35).
* Public patch series: **46 patches** on upstream release/2026.51 base `6ba5e96cb7` — 0001–0034 unchanged (through 0.4.4), 0035–0046 add 0.4.5 step by step; `git am --keep-cr` reproduces the 0.4.5 production tree `b1a56b96a1ea0ffdbc6451d9cb43b1803968ad86`. New 0.4.5 tests are not part of the public series: the 8 test-only paths of the 0.4.5 branch are absent, so the result is the production tree, not the full branch tree `32240767768c0dbfca3d4054cd7f56d7aea03190` (tests already published in 0001–0034 are kept). Details: [patches/README.md](patches/README.md).
* Clean source snapshot: the [`source` branch](https://github.com/TenLux-dev/ladybird-android/tree/source) holds the full clean Limes 0.4.5 source tree (production, without tests or experiments); the same snapshot is attached to the release as [`limes-0.4.5-source.tar.gz`](https://github.com/TenLux-dev/ladybird-site/releases/download/v0.4.5/limes-0.4.5-source.tar.gz).

**Limes 0.4.4** (21 December 2026, [release v0.4.4](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.4)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

A browser-polish release on top of Limes 0.4.3: no orphan WebContent1 after a long SAF session, User-Agent `Limes/0.4.4`.

* **No more orphan WebContent1 after a long SAF session.** Root cause: a stale `boundName` plus a resume rebind that spawned a helper without an IPC transport. Inactive bindings are now released, and only `Process::spawn` creates helpers; the real-death recovery path is unchanged. After a long SAF DocumentsUI session no extra WebContent1 helper is left behind — the ~200 MB orphan listed in the 0.4.3 known limitations is fixed. Verified on the Moto G60s: no extra WebContent1 after a long SAF flow; VK, Google AI Mode and example.com pass.
* **User-Agent: `Limes/0.4.4`, Chrome/159 Mobile kept.** `ENGINE_NAME` is now `Limes` and the build version is aligned to 0.4.4 (`CMakeLists.txt` project VERSION 0.4.4 → `BROWSER_VERSION`), so the UA carries the product token `Limes/0.4.4` matching the release. The compatibility token `Chrome/159.0.0.0 Mobile` (with Safari) is kept intact; Google AI Mode and other sites relying on it keep working.
* **Included from 0.4.3 (extensions polish):** addons.mozilla.org catalog card and uBlock Origin link on the Extensions screen (AMO opens in a new Limes tab via `EXTRA_OPEN_URL_NEW_TAB`), install hint and warning; developer toggle “Allow unsigned extensions (for developers)” with an `AlertDialog` (off by default; `extensions.allow_unsigned`, `registry.set_allow_unsigned`); icons and descriptions from installed XPI `manifest.json` (`__MSG_key__` via `_locales/messages.json`, raster icons over SVG, fallback a letter in a circle); uBlock Origin shows its red shield and “Finally, an efficient blocker…”.
* **Included from 0.4.2 (WebExtensions on Android):** Settings → Extensions → Install from file (SAF) installs a signed Mozilla `.xpi`; enable / disable / remove / restart; real uBlock Origin 1.77.4 blocks script, image and subdocument requests through `webRequest` / EasyList; 16 WebContent slots; prompt routing; pending XPI cleanup.
* **Included from 0.4.1:** Russian TLS (Root CA + Sub CA 2024), first-quad guard, Skia surfaces/swapchain on the frame thread, batched rounded blits flush, OTP with Yandex Keyboard/Gboard, ALooper notifier guard, audio output-error fallback, planning reorder/tests, Yandex Market `adSystem` exception.
* **Known limitations:** Ozon antibot placeholder (separate anti-bot/fingerprint task); RuStore 0.1.2 still in moderation; extensions only signed Mozilla XPI by default (unsigned only with the developer toggle, off by default; Chrome Web Store/CRX unsupported; permission prompt live flow, can_review/review and pending cleanup not verified instrumentally); Widevine/DRM is not supported.
* APK: `limes-0.4.4-arm64.apk`, 82,744,143 bytes (78.9 MiB), versionCode 34, versionName 0.4.4, SHA-256 `c38da765f4301455d9e25f56cb180fbdfbca08b920181c034b40731052ec210f`; izzy `limes-0.4.4-izzy-arm64.apk`, 82,743,695 bytes (78.9 MiB), versionCode 1030, versionName 0.4.4-izzy, SHA-256 `2e6058f1b1521dca7fdfd758811cc940fe8006fdf7415d48cbec2594d8701805`.

**Limes 0.4.3** (21 December 2026, [release v0.4.3](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.3)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

An extensions-polish release on top of Limes 0.4.2: AMO catalog links, unsigned developer toggle, icons and descriptions.

* **Extension catalog: addons.mozilla.org.** The Extensions screen now has a card/link “Extension catalog — addons.mozilla.org” (`https://addons.mozilla.org/ru/firefox/extensions/`), a “uBlock Origin on addons.mozilla.org” link, the hint “choose → download .xpi → come back → Install from file…” and the warning that only signed Mozilla XPI add-ons are supported and Chrome Web Store / CRX is not. AMO opens in a new Limes tab via `EXTRA_OPEN_URL_NEW_TAB` (`onNewIntent` / `onCreate`).
* **Developer toggle: allow unsigned extensions.** “Allow unsigned extensions (for developers)” with an `AlertDialog` warning; JNI `isAllowUnsigned` / `setAllowUnsigned` → Settings `extensions.allow_unsigned` persisted + `registry.set_allow_unsigned`. **Off by default:** with it enabled an unsigned `lbpilot.xpi` installs, works and survives a restart; with it disabled an unsigned XPI is rejected. Signed uBlock Origin 1.77.4 installs as before.
* **Icons and descriptions from `manifest.json`.** For installed XPI add-ons the icon and description are read from `manifest.json` inside the ZIP: `__MSG_key__` resolved via `_locales/messages.json`, raster icons preferred over SVG, fallback a letter in a circle; broken ZIP/manifest do not crash the UI. uBlock Origin shows its red shield and “Finally, an efficient blocker…”.
* **Regression checks:** VK modal PASS (~24 s), example.com OK, uBlock toggle on/off works, FATAL/ANR/SIGTRAP/VERIFICATION counts 0.
* **Still here from 0.4.2:** WebExtensions on Android — signed Mozilla XPI install via SAF (Settings → Extensions → Install from file), enable/disable/remove/restart, real uBlock Origin 1.77.4, 16 WebContent slots, prompt routing, pending XPI cleanup; and all 0.4.1 fixes (Russian TLS, rendering, OTP, ALooper, audio fallback, planning, Yandex Market).
* **Known limitations:** only signed Mozilla XPI by default (unsigned only with the developer toggle, off by default); Chrome Web Store/CRX unsupported; permission prompt live flow, `can_review`/review and pending cleanup not verified instrumentally; Ozon antibot placeholder remains a known limitation; orphan WebContent1 after a long SAF DocumentsUI session (~200 MB, separate LBSwap onResume bug, not fixed); RuStore 0.1.2 still in moderation The rest is unchanged from 0.4.2.
* APK: `limes-0.4.3-arm64.apk`, 82,740,455 bytes (78.9 MiB), versionCode 33, versionName 0.4.3, SHA-256 `b830c1d32f431e4855e054717e8866d3c0dc2b983ec05b37d078f33ad28cd94f`; izzy `limes-0.4.3-izzy-arm64.apk`, 82,740,003 bytes (78.9 MiB), versionCode 1029, versionName 0.4.3-izzy, SHA-256 `d437a757d3bd83698603f22b86a439e051adee34b4b14d3ea90d2675859fb970`.

**Limes 0.4.2** (21 December 2026, [release v0.4.2](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.2)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

A feature release on top of Limes 0.4.1: **WebExtensions arrive on Android**.

* **WebExtensions on Android.** Settings → Extensions → **Install from file** (SAF) accepts a signed Mozilla `.xpi`; the install dialog shows name/version, permissions and signature; installed add-ons can be enabled, disabled, removed and the browser restarted from the Extensions screen. A real add-on is verified: **uBlock Origin 1.77.4** installs from the signed Mozilla XPI, loads its filter lists and blocks requests (script, image, subdocument) through `webRequest` / EasyList.
* **16 WebContent slots (was 8).** Background extension pages no longer take a slot away from the visible tab; busy slots are not reused, and pending XPI files from interrupted installs are cleaned up.
* **Prompt routing.** Extension prompts raised from pages (e.g. permission prompts) go to `ExtensionsActivity` instead of being lost or auto-accepted.
* **Under the hood:** extension ownership predicate in LibWebView, JNI `ExtensionsBridge`, `ExtensionsActivity`, SAF install flow and prompt plumbing.
* **All 0.4.1 fixes included:** Russian TLS (Root CA + Sub CA 2024), first-quad guard, Skia surfaces/swapchain on the frame thread, batched rounded blits flush (VK modal), OTP with Yandex Keyboard/Gboard, ALooper notifier guard, audio output-error fallback, planning reorder/tests, Yandex Market `adSystem` exception.
* **Known limitations:** only signed Mozilla XPI (`allow_unsigned=false`, no unsigned-extension dev toggle in UI); Chrome Web Store/CRX unsupported; extension permission prompt/review not verified live; Ozon antibot placeholder remains (separate task); orphan WebContent1 after a long SAF DocumentsUI session (~200 MB, separate LBSwap onResume bug, not fixed); RuStore 0.1.2 still in moderation. The rest is unchanged from 0.4.1.
* APK: `limes-0.4.2-arm64.apk`, 82,722,619 bytes (78.9 MiB), versionCode 32, versionName 0.4.2, SHA-256 `578937d867abf79bf71b9f06d67687b78eee18523adabd730092299bfff577ca`; izzy `limes-0.4.2-izzy-arm64.apk`, 82,722,167 bytes (78.9 MiB), versionCode 1028, versionName 0.4.2-izzy, SHA-256 `1342bdb1a852d16be725b80624e1c0cdcf0bffc425d4a905964457f8bece9a70`.

**Limes 0.4.1** (20 December 2026, [release v0.4.1](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.1)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

A compact bugfix release on top of Limes 0.4.0: Russian TLS roots, the rendering glitches, keyboard OTP input, the VK login crash and audio output-error fallback.

* **Russian TLS: Trusted Root CA + Sub CA 2024.** `Base/res/certs/cacert.pem` now includes the Russian Trusted Root CA and the Russian Trusted Sub CA 2024 — fixes certificate errors on Sber, T-Bank, Alfa-Bank, VTB, RZD, Gosuslugi, Rosreestr, NSPK and other Russian sites (21 of 128 checked hostnames).
* **Rendering.** First-quad guard instead of always clearing the quad-plan store (fixes the mosaic of stale frames and noisy bands on Google AI Mode); Skia swapchain surfaces created/destroyed only on the frame thread and presentation swapchain replacement on the frame thread (fixes Skia SIGTRAP under IME resize and “image shrinks / disappears after focus”); flushed batched rounded blits before rejected runs (fixes the invisible VK modal).
* **OTP input with Yandex Keyboard and Gboard.** Digits are inserted as typed key input, cumulative digit preedit and its cancellation on Backspace are handled one digit at a time, committed prefix kept when letters/digits alternate — fixes VK ID OTP (no lost/duplicated digits).
* **Stale ALooper notifier guard** — no crash after VK login/redirect. **Audio output-error fallback** — MediaServer falls back to the next audio decoder after output errors; debug fault injection covers `write_next_block`. The 0.4.0 limitation that this fallback was not added is lifted.
* **Planning.** Sticky/z-order reorder ported into the actual tree planning; five planning tests plus a runtime planning test restored.
* **Known limitations:** unchanged from 0.4.0 except where fixed above — Widevine/DRM unsupported, MediaCodec covers H.264/H.265/VP9 + AAC (rest via FFmpeg), extensions not wired, scriptlet coverage ~98.65%, Reader heuristic, sandbox counters off by default; the rare 0.4.0 visual glitch is fixed in 0.4.1.
* APK: `limes-0.4.1-arm64.apk`, 82,682,567 bytes (78.9 MiB), versionCode 31, versionName 0.4.1, SHA-256 `c70d486fc54400ca75413737d0e1e962f0358c37837852b84091864194711f65`; izzy `limes-0.4.1-izzy-arm64.apk`, 81,161,119 bytes (77.4 MiB), versionCode 1027, versionName 0.4.1-izzy, SHA-256 `2190ab2e9d56287048d94e5090b1618f4c925f65eb72e7111c060da994201e35`.
* No performance changes in 0.4.1: the 0.4.0 figures remain the reference.

**Limes 0.4.0** (20 December 2026, [release v0.4.0](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.0)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

* **New name: Limes (TenLux Limes).** "Ladybird for Android" is retired as a product name; the engine is still
  truthfully described as based on the Ladybird engine (BSD-2-Clause). New globe-and-orbit icon: dark-green
  squircle, cream continents in a cream ring, lime orbit (far arc behind the globe, near arc in front). The
  package id `tech.tenlux.ladybird` and the signing key are unchanged — 0.4.0 installs over 0.3.5 with data kept.
* **New engine: release/2026.51.** Upstream Ladybird moved from the 7 December snapshot to **release/2026.51**
  (tip `6ba5e96cb7`, 18 December 2026, ~2572 upstream commits). The Android integration and renderer-v2 were
  ported to the new compositor architecture; the build is green and the Moto G60s regression is clean.
  Not brought: Widevine/DRM, extensions/plugins.
* **MediaCodec on Rust.** The hardware media stack — video H.264/H.265/VP9 (synchronous ByteBuffer, CSD,
  VP9-lazy, MediaTek NAL fragmentation, flush/recreate, I420/semi-planar copy into VideoFramePool, timings,
  colour tracker, Drop) and audio AAC LC/SBR/PS (ASC/csd-0, float PCM with 16-bit fallback, EOS/drain,
  rebuild on ASC change, PCM→planar f32 AudioBlock) — is rewritten from C++ to Rust. MediaServer gains a
  15 s grace, multiple controllers and rebind. On the Moto: H.264 plays through `c2.mtk.avc.decoder`, AAC
  through `c2.android.aac.decoder`, MP3 via FFmpeg — no crashes.
* **Decoder blacklist and fallback.** `LibMedia` classifies decoder errors; MediaServer blacklists a failing
  video/audio decoder for the process lifetime and recreates a replacement (next decoder or FFmpeg) outside
  the lock, keeping the last coded frame and codec configuration. Verified by fault injection on the Moto
  (`video-receive`, `video-output`, `audio-receive`): after the error MediaCodec is released and playback
  continues through FFmpeg, no crashes or ANR.
* **120 Hz survives the engine jump.** renderer-v2 (quad-plan, 6 backing stores, direct-alpha) ported to the
  new compositor; `cssanim.html?n=600` on the Moto G60s presents **118.9–119.9 fps** (LBSwap 117.9–120.3,
  rAF ~98). Compositor fix: `SkiaPainter::draw_cached_raster_run` passes only the command payload to
  `play_command_bytes`, without the 8-byte record header (otherwise cached raster records hit
  `VERIFICATION FAILED` and ANR); MediaServer keeps strong references to its controllers again.
* **Side drawer is now the default.** The bottom sheet is replaced by a right-side drawer: Tabs / Navigation /
  Data / Site / Settings, all 17 actions, Forward, themes, ru/en. A tab's history after Reader mode shows the
  article's original URL instead of `about:srcdoc`.
* **From 0.3.5, in the box:** fixed ad blocker (`ruAdListLocal` AdGuard Russian + EasyPrivacy + AdGuard
  Annoyances/Cookie Notices next to EasyList); first-party TenLux BSD-2-Clause scriptlet library for
  `##+js(...)` (22 scriptlets, 13 aliases, 5199/5270 rules = 98.65%); Reader mode on Mozilla Readability
  0.6.0 that survives restarts with font/theme settings; "Sandbox in view" with opt-in violation counters;
  the official disclaimer row in About (RU/EN); parametrized JS timeout and `loadHtml` JNI.
* **Known issue in 0.4.0: a rare visual glitch.** During fast scrolling or a fling on some pages (seen on
  about.instagram.com and Google AI Mode) parts of the previous frame or noisy background bands can remain
  on screen; usually they disappear on the next touch or scroll. Please send steps, URL, device model and a
  screenshot to the GitHub issues.
* APK: `limes-0.4.0-arm64.apk`, 82,760,534 bytes (78.9 MiB), versionCode 30, versionName 0.4.0,
  SHA-256 `23080b7b85fc6d6b77b218d07bb181f9ddb16ed2dd0829a2b3a9810670f2cde6`; izzy `limes-0.4.0-izzy-arm64.apk` 81,156,203 bytes (77.4 MiB), versionCode 1026 / versionName 0.4.0-izzy, SHA-256 `dca452c4a34cbb143116827701d2ca0812e2cc0cfa04ddc289f21603452bbf81`.
* Public patch series: **9 reassembled patches** against upstream **release/2026.51** base `6ba5e96cb7`
  (replaces the 244-patch series that was against 2026.50.2); `git am` reproduces the 0.4.0 tree at
  `ee185f5ba5b` (tree `a5e42a7eaa…`). See `patches/README.md`.

**0.3.5** (20 December 2026, [release v0.3.5](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.3.5)):

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

* **Fixed ad blocking and more filter lists.** The RU list id collision is fixed: the Russian list now
  lives under `ruAdListLocal` ("RU AdList (AdGuard Russian)", filters.adtidy.org), because `ruadlist.txt`
  from adblockplus.org is unreachable from Russia. **EasyPrivacy**, **AdGuard Russian**, **AdGuard
  Annoyances** and **AdGuard Cookie Notices** are enabled next to EasyList; existing content-blocking
  settings are migrated on startup (if blocking was on, the built-in list set is rewritten and the new
  lists are downloaded; if off, nothing is enabled). Settings now read "On (EasyList + EasyPrivacy +
  AdGuard)" and "EasyList + EasyPrivacy + RU + AdGuard, …".
* **Our own `##+js(...)` scriptlet library.** A first-party TenLux scriptlet library, written for this
  port with no third-party scriptlet code, licensed **BSD-2-Clause**
  (`Libraries/LibFetch/ContentBlocker/Rust/resources/own/`): **22 scriptlets and 13 aliases**
  (`abort-current-script`, `abort-on-property-read/write`, `abort-on-stack-trace`,
  `addEventListener-defuser`, `adjust-setInterval/setTimeout`, `json-prune`, `no-setInterval-if`,
  `no-setTimeout-if`, `no-window-open-if`, `no-xhr-if`, `prevent-fetch`, `remove-attr`, `remove-class`,
  `remove-cookie`, `set-attr`, `set-constant`, `set-cookie`, `set-cookie-reload`,
  `set-local-storage-item`, `set-session-storage-item`), a shared `tl-runtime.fn` runtime and per-call
  `try/catch`. **Coverage: 5199 of 5270 rules (98.65%)** in the enabled lists; the remaining 71 rules are
  skipped. `own-resources.json` is passed to adblock-rust through `Engine::use_resources`; the engine
  returns the scriptlets for a document and `ContentBlocker.cpp` hands them to `Document`, which injects
  them into the page's main world before page scripts run.
* **Reader mode.** A "Reader mode" item in the main menu for `http(s)` pages (not on the start page):
  extraction with **Mozilla Readability 0.6.0** (Apache-2.0, in `res/raw` with its notice) in the main
  world on a cloned document, tag/attribute whitelist, absolute URLs, lazy-image recovery, JSON with a
  `rid`, 12 s evaluate timeout. The clean HTML is shown via `loadHtml` (`about:srcdoc`) in the same tab:
  Back returns to the original page, reload stays in the reader, the URL bar and session keep the source
  URL. The reader bar offers exit, **A− / A+**, a theme cycle (**auto / light / sepia / dark**) and
  **share**; font size and theme persist in `BrowserPrefs`, and **Settings → Reader mode** has the same
  text-size (15–26 px) and theme controls. Reader tabs are not discarded by the tab LRU and work in
  private tabs.
* **Reader mode survives a restart.** `SessionStore` gained an optional reader block (sanitized article
  HTML + metadata + original URL) for non-private tabs, backward compatible with version 1, with
  per-tab/total size caps and invalid/mismatched blocks dropped. After a cold start the reader is
  restored for the active tab and lazily for the other tabs via `loadHtml`, rebuilt with the current
  font/theme preferences, and cleared on normal navigation, tab discard or a move to the start page; Back
  from a restored reader returns to the original URL. For `habr.com`, header metadata (`.stats`,
  `.tm-article-labels`, …) is stripped from the clone before Readability runs.
* **Sandbox in view.** Developer options → **"Sandbox: processes and seccomp"** shows live app processes
  via `ActivityManager` (role/slot, real PID, PSS, uptime), seccomp/W^X status from the installed flags,
  WebContent tab/site information from the engine `ProcessSnapshot` via the `SandboxBridge` JNI (private
  tabs masked), and a SIGKILL demo for WebContent with confirmation (the "Page crashed" sheet is shown;
  restart restores tabs from the session).
* **Sandbox violation counters (off by default).** `LibSandbox/SandboxStats` maps `sandbox-stats.bin` in
  the app's internal files directory `MAP_SHARED` in every sandboxed process before seccomp is installed:
  **24 slots** (PID, slot label, profile, real install state, atomic `total/fatal/wx/deny` counters) and a
  **32-entry seqlock ring** per slot; atomics and plain stores only — async-signal-safe, survives
  `_exit(159)`. Fatal `SIGSYS` traps are recorded unconditionally; ERRNO refusals (W^X `EACCES`, deny-list
  `EPERM`) are counted only with `files/sandbox-count.flag` (off by default; toggle in developer options):
  `counted_refusal_trap` increments the counter and returns the same errno, default stays
  `SECCOMP_RET_ERRNO`. The flag is honoured by WebContent, the Compositor and all helper services; the
  Compositor also honours `sandbox-debug.flag`. The Sandbox screen shows a Violations block: totals
  (total / fatal / W^X / deny-list), per-process breakdown with the real filter state and the last 15
  ring records (time, role/slot, PID, syscall name and number, kind). Counters start from zero per
  browser session (`SandboxBridge.nativeInitStats(filesDir)` before `initNativeCode`); dead slots are kept
  for the session so a fatal exit stays visible and are recycled only when all slots are busy. One-shot
  `sandbox-selftest.flag` / `sandbox-selftest-fatal.flag` let QA inject a W^X `mprotect` refusal, a
  `socket(AF_INET)` deny and a fatal `ptrace` violation.
* **JS bridge: parametrized timeout and `loadHtml` JNI.** The native guard timer of the PW-138
  `evaluateJavascript` bridge was hard-coded to 1800 ms; the Kotlin timeout is now passed through JNI and
  the guard is armed for **timeout + 300 ms** (defaults for `PasswordBridge` and the HUD are unchanged).
  `nativeLoadHtml` backs `WebView::ViewImplementation::load_html`: an `about:srcdoc` document in the
  current tab with a history entry, so Back returns to the original page.
* **Unofficial-build disclaimer.** Settings → About gained a static, non-clickable row right below the
  Engine row: **"Unofficial build"** — **"Unofficial build based on the Ladybird engine. Not affiliated
  with the Ladybird Browser Initiative."** (RU: «Неофициальная сборка» — «Неофициальная сборка на движке
  Ladybird. Не связана с Ladybird Browser Initiative.»). The same wording is in the README, on the site
  pages and in the notes; `NOTICE` carries the attribution: "Portions © 2026 TenLux. Ladybird engine
  © 2018-present the Ladybird developers, BSD-2-Clause." The license remains BSD-2-Clause.

**0.3.4** (19 December 2026, [release v0.3.4](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.3.4)):

* **120 fps presented on the Moto G60s.** The Android compositor now keeps **6 backing stores** instead of 4;
  on `cssanim.html?n=600` it presents a steady **119.6–120.0 fps** with big cores at 774–820 MHz and thermal
  status 0. In the lead's run the steady 10-second windows were **119.9 / 119.7 / 119.4 / 119.4 fps**; in the
  45-second diagnostic run 47 of 48 windows presented 120 frames with **zero skipped vsyncs** (the exception is
  the startup window). 5 stores were tested and **not shipped** (mean 116.4 fps, one window with 12 skipped
  frames in a row). The compositor no longer holds the next frame back while the previous store is still
  `Rendering`; cached rounded-rect blits are batched into one `drawAtlas`; split-affinity is on by default
  (big cores autodetected from `cpu_capacity`, `wc-main` → fastest big core, `comp-main`/`comp-vsync` → the
  other; `dvfs-affinity-off.flag` disables, an explicit `dvfs-affinity.flag` still wins).
* **A 3× smaller APK: 79.7 MB instead of 236 MB.** Signed standard APK **79,688,989 bytes (76.0 MiB)** versus
  236,025,537 bytes (225.1 MiB) in 0.3.3 (−66.2%); izzy 79,688,537 bytes. All Lagom libraries are now shared
  libraries on Android (first AK and LibUnicode, then all of them), unused leaf libraries
  `liblagom-diff/gamepad/test` are dropped (45 `.so` remain), LibWeb Rust symbols are hidden, and ICU data is
  trimmed at build time to root/en/ru (+ en_US/en_GB/en_001/ru_RU; `libicudata.a` 27.69 → 5.67 MB). LTO was
  tried and reverted — no worthwhile gain.
* **Async image decoding.** `LocalImageCodecPlugin::decode_image()` copies the encoded bytes into an owned
  `Vector<u8>` and decodes on the shared `ThreadPool` (4 workers); the `Core::Promise` is resolved from a
  deferred callback on the WebContent event loop. `decode_first_frame_synchronously()` and the 32 MiB
  animation limit are unchanged. Main-thread time: local `imgdecode.html` 540.9 → 19.97 ms (−96.3%),
  Kinopoisk home 119.5 → 6.91 ms (−94.2%), Kinopoisk search 36.1 → 2.44 ms (−93.2%), 36 sequential decodes
  1951.3 → 36.9 ms (−98.1%).
* **Audio/video survive cross-origin swaps (B1/B2).** AudioServer keeps a registry of live
  `ControlConnection`s and exits only with the last one; AudioServer and MediaServer wait 15 s before exiting
  when the last controller goes away, and a new controller cancels the timer. On the Moto G60s, cold start +
  8 cycles habr ↔ av (16 swaps): MediaServer pid 15311 and AudioServer pid 15219 never changed, A/V playing,
  no "did not connect within 8 seconds", no crashes.
* **Clean exit (B4).** When the Rust server loop returns, the `RequestServer` process terminates immediately
  (`Core::Process::terminate_immediately`). Verified on the Moto: RequestServer dies at the moment the
  launcher is reached; AudioServer/MediaServer leave after their 15 s grace, no `tech.tenlux.ladybird`
  process remains after ~20 s.
* **Background/return lifecycle fixes (B3, B3b).** A helper WebContent exiting no longer sets
  `pendingBackgroundServiceDeath`/`restartBrowser`/the crash sheet — a hidden tab is marked
  `needsReloadAfterProcessDeath` and silently reloaded when selected. A fresh CONNECTING bind is no longer
  mistaken for a lost connection in `reensureBindings` (`awaitingConnection`, `isAnyBound`,
  `cancelConnectTimeout` from `dropConnectionsFor`, the extra `startService` removed). Verified on the Moto:
  habr → Settings → Home for 48 s → return; the Activity was recreated, UI pid 20466 and all helper
  processes stayed the same, the article was intact, `restartBrowser` 0.
* **Developer instrumentation (off by default).** `wc-framecost.flag` (WC-FRAMECOST — phases of the WebContent
  main rendering update), `image-decode-stats.flag` (IMGDECODE with worker tid and submit/main timings),
  `perf-stats.flag` + `gpu-diag.flag` (DVFS-DIAG, VSYNC-SKIPS, `hover-lane-off.flag`); DvfsTuning knobs stay
  dev-only behind flag files in the app's external files directory.
* **Memory price, honestly.** The 4 → 6 backing-store step costs **+29.7 MB Graphics (+19.4 MB EGL mtrack)
  and +27.7 MB TOTAL PSS** in the Compositor process (173.5 → 201.2 MB PSS); one store is
  1080×2285×4 = 9.87 MB. 0.3.3 shipped 2 stores, so 0.3.4 uses more graphics memory. No leak over 60 s.
  rAF callbacks run at ~112–114/s while 120 frames/s are presented.

**0.3.3** (19 December 2026, [release v0.3.3](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.3.3)):

* **Password manager M4.** Tapping a vault card opens **Login details** (origin, login, the password masked
  with Show / Hide, created and updated dates, Edit and Delete); **Edit** changes the login and password
  behind the same mask, **Delete** asks for confirmation. A new **Never offer for sites** section lists the
  origins saved with "Never for this site" and can remove them without clearing app data.
* **Encrypted password export and import.** Export as **Encrypted JSON**: PBKDF2-HMAC-SHA256 (210,000
  iterations) → AES-256-GCM, envelope `ladybird-passwords` v1; the passphrase is entered twice and never
  stored. Plain JSON v1 and CSV remain behind a separate warning. Import accepts the encrypted JSON (a wrong
  passphrase shows an inline error and leaves the vault untouched) as well as plain JSON/CSV; decryption
  runs in the background. `TenVaultBackend` is a contract stub (`BackendNotImplemented`).
* **Password dialogs and idle lock.** All password dialogs are opaque rounded Lucent cards with a dimmed
  background and scrolling instead of transparent AlertDialogs; the password mask is fixed in every field
  (including the old-password field). The idle lock counts 60 s from the last touch or input, taps extend
  it, dialogs/sheets/SAF/BiometricPrompt hold the session, `onStop` locks only on a real leave, and the
  pill and sheets no longer flicker.
* **`font-width` `@font-face` fixed.** The 0.3.2 crash on `@font-face { font-width: 75% 125% }` is gone:
  `FontWidthRange` + `compute_width_descriptor()` clamp the `wdth` axis into the face's [75, 125] range in
  both font resolution paths, and an auto weight no longer skips the clamp.
* **Working W^X and a seccomp deny-list.** The Compositor W^X filter shipped in 0.3.2 was inert (the
  syscall number was never loaded) — fixed. It now also refuses about 50 dangerous syscalls (`ptrace`,
  `bpf`, `perf_event_open`, `io_uring_*`, `mount`, `unshare`, `keyctl`, …) with `EPERM`. The same filter
  is installed in RequestServer, MediaServer, AudioServer, ImageDecoder and CameraServer; each service has
  its own `sandbox-<service>-wx-off.flag` emergency switch.
* **MediaServer re-bind and crash reporting.** MediaServer handles a second bind in the same process (the
  socket joins the existing EventLoop; `die()` exits only without controllers); the helper pid map is keyed
  by bind token, which removes the false "WebContent process crashed!" report; the crash sheet is shown
  only when the process that died was still displaying the current page.
* **JNI rebind fix.** `nativeRebindHelper` is now `public external`; returning from the background or
  Settings re-binds the helper services instead of running `restartBrowser` with `CLEAR_TASK` and losing
  the back stack and URL.
* **Feedback.** Settings → About → **Feedback** opens a sheet with **Report a bug** (GitHub issue template
  chooser), **Discussions**, **VK** and **Website**.
* **No new frame-rate gains.** `framecost3` (listener-generation cache and replaceable-animation candidate
  set) showed no measurable improvement: WebContent main thread 46.7% vs 44.7% on `cssanim.html?n=600`.
  The 0.3.2 figures remain the reference.

**0.3.2** (19 December 2026, [release v0.3.2](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.3.2)):

* **Secure DNS — DNS-over-HTTPS.** The Secure DNS sheet now offers eight choices: Off, Cloudflare DoH
  (`cloudflare-dns.com`), Google DoH (`dns.google`), Quad9 DoH (`dns.quad9.net`), the three DoT presets and a
  custom DoT `host:port` server. DoH is RFC 8484: a POST with `application/dns-message` over HTTPS via libcurl
  on port 443 at `/dns-query`. The kill-switch, the optional system-DNS fallback and the "Secure DNS is
  unavailable" screen with Retry / Allow system DNS / Secure DNS settings apply to DoH as well.
* **Password manager (M1–M3).** Settings → Passwords opens a local vault for logins and passwords. Entries
  are encrypted with AES-256-GCM; the key is generated and kept in the Android Keystore and unlocked through
  the system BiometricPrompt — fingerprint when strong biometrics are available, otherwise the device
  PIN/pattern/password. The vault (`FLAG_SECURE` screen, atomic writes with a `vault.bak` generation, excluded
  from Android cloud backup and device transfer) lists, searches, adds, deletes, locks, exports and imports entries.
  In HTTPS pages, after login or registration the sheet offers **Save password?** (or **Update password?** for
  a known login), with **Not now** and **Never for this site**. The password pill on a focused password field
  lists saved logins for the exact origin and fills login and password without submitting the form; private
  tabs never show the pill, never offer to save and store nothing. Export is plain-text JSON v1 or CSV
  (RFC 4180) after an explicit warning; import accepts JSON/CSV and reports added / updated / skipped. M1–M3
  are in this release; M4 is still ahead.
* **Password generator.** On registration and new-password forms the pill reads **Generate password**. It
  makes an 18-character password with at least one uppercase letter, lowercase letter, digit and symbol,
  excluding look-alikes `0 O o 1 l I`, and fills the new-password and confirmation fields (the current-password
  field is left alone). The monospace sheet offers **Another** / **Copy** / **Done**; Another replaces it in
  the fields, and Copy marks the clip as sensitive on Android 13+. The generated password is then saved
  through the normal save/update prompt.
* **Renderer v2 by default.** The fast rendering path (QuadPlan cache, content cache, one-layer/damage path)
  is on by default, including on a clean install with no flag files. To opt out, create `renderer-v2-off.flag`
  in the app's `files/` directory (or set a legacy `renderer-v2.flag` to `0`/`off`/`false`) and fully restart
  the browser. The 0.3.1 build shipped with the fast path off by default; deleting `renderer-v2.flag` no longer
  turns it off.
* **Real vsync.** The Android compositor now takes its ticks from `AChoreographer`
  (`AChoreographer_postFrameCallback64`, resolved via `dlopen`) on a dedicated `ALooper` thread through a new
  `ChoreographerVSyncScheduler` instead of the fixed timer; the vsync thread parks while idle. If Choreographer
  is unavailable, the first probe does not arrive or a developer switch is set, it falls back to the previous
  `TimerVSyncScheduler`. On the Moto G60s at 120 Hz the log shows `VSYNC: Choreographer scheduler started`,
  `request_vsync refresh_rate=120` and `VSYNC-TICK delta_ns≈8.32 ms`. `vsync-choreographer-off.flag` (or
  `LADYBIRD_VSYNC=timer`) forces the timer; `vsync-trace.flag` (or `LADYBIRD_VSYNC_TRACE=1`) logs per-tick
  deltas. Real vsync delivers ticks at the display rate; it is not a frame-rate fix by itself.
* **Cheaper animation frames (framecost3).** Main-thread work is skipped for infinite compositor-driven
  animations whose per-frame tick was already skipped and for stably paused animations — the timeline update,
  per-frame `procedures.update()` and CSS animation event bookkeeping. The skip flag is reset by play, pause,
  seek, cancel, reverse and updateTiming and when observation or listeners are set up, so animation events,
  `getComputedStyle()` sampling, pause/play/seek and finite animations keep working. The per-frame pump also
  caches the "does this target hear CSS animation events" decision by listener generation and skips the
  replaced-animation scan when there are no candidates. The QuadPlan cache now hits on animating pages: the
  key uses the copy without animation samples, the run→quad CSR and opaque big-fill candidates are built once
  per plan, and scratch buffers are reused. Measured on the Moto G60s at 120 Hz with `cssanim.html?n=600`:
  WebContent main-thread CPU 56.6% → 44.7%, FRAME-COST p50 2.4 → 1.4–1.6 ms, present p50 ~2.1 → 1.1–1.3 ms.
* **GPU compositor toggle.** GPU compositing (Skia Ganesh on Vulkan with zero-copy AHB presentation) remains
  on by default. Settings → View → **Hardware acceleration (GPU compositor)** shows **On** / **Off**; switching
  restarts the browser. Off creates `gpu-compositor-off.flag` and uses the CPU bitmap path; switching back on
  removes the off/on/failed flags and retries the GPU (`gpu-compositor-active.flag` is a status marker, not a
  switch). Measured on the Moto G60s, GPU vs CPU fallback: `cssanim.html?n=600` 61–62 vs ~29 presented fps
  (about 2.1×); `ugly-mixed.html` 120 vs ~79–80 fps. On the CPU path the test HUD shows `presented: n/a`
  (there is no swapchain statistics there).
* **Compositor W^X policy.** The Android `:Compositor` process now installs a W^X-only seccomp filter at
  startup: `mmap`, `mmap2`, `mprotect` and `pkey_mprotect` with both `PROT_WRITE` and `PROT_EXEC` fail with
  `EACCES`; SysV shared memory (`shmget`/`shmat`/`shmdt`/`shmctl`) and `personality(READ_IMPLIES_EXEC)` are
  refused. The normal `mprotect(W) → mprotect(RX)` transition used by wasm stays allowed. The WebContent
  sandbox no longer allows pkey-based W+X mappings and refuses W+X the same way. Expected logcat line:
  `SANDBOX-WX: writable+executable memory refused`; emergency off switch:
  `files/sandbox-compositor-wx-off.flag`. This is a minimal filter for the Compositor, not a full Android
  sandbox.
* **Download fixes.** The false "A download is already in progress" sheet is gone: the stale download counter
  was removed and the check now uses the engine's actual download state (InProgress / Paused). The install
  prompt for an already downloaded file now reads **"The file has already been downloaded. Install the app?"**
  with **Install** / **Not now**; "Not now", dismissing the sheet and Back only close the prompt and no longer
  delete the downloaded file. The Downloads screen refreshes immediately after a download is removed,
  cancelled or reaches a terminal state, and engine events are written to logcat under the `LBDownload` tag.
* **Pull-to-refresh fix.** Pulling up right after scrolling down could start a refresh instead of scrolling
  the page; the scroll estimate used the finger delta with the wrong sign and now uses the wheel delta, and a
  pull only engages at the top and on a downward gesture; pulling to the top within one gesture re-arms the
  refresh. The top-of-page position is still an estimate based on scroll deltas, not a scroll offset read from
  the engine.
* **Icons and incognito.** 46 new vector icons replace the letter-avatar placeholders in menus, sheets and
  settings (bookmark, paste, find-in-page, desktop, DNS, palette, theme, key, shield, battery, etc.); the
  selected item uses a check icon instead of a dot, background-work statuses use check/cancel/help icons
  instead of text glyphs, DNS entries carry Cloudflare / Google / Quad9 marks, and tabs or frequent sites
  without a favicon show a globe. The incognito icon is a hand-drawn fedora, glasses and trench-coat
  silhouette, used for the private-tab row in the tab switcher, the tabs button and the "New private tab" menu
  item; the password pill and sheets use vector icons instead of the key emoji.
* **Test HUD: presented FPS.** On test pages `cssanim.html` and `ugly-mixed.html` the HUD now shows a second
  line, `presented: <fps>`, next to `rAF: <fps>`. Values come from the compositor's real swapchain presents
  over the control IPC once per second; the HUD shows `n/a` on the CPU path or when no statistics have
  arrived, and falls back to `n/a` if updates stop for 3 s.
* **Memory and stability.** Decoded image frames that are not rendered get a 16 MiB discardable budget
  instead of 128 MiB: on a 24-image feed, RSS after hiding the feed dropped from 394 MB to 227 MB and all 24
  images loaded again after re-showing. `Temporal.Duration.round()` no longer crashes near time zone
  transitions (it rounds correctly or throws `RangeError` when a time zone skips a whole day); async
  generators are resumable after a stack overflow; malformed CSS selectors in group rules (`@media`,
  `@supports`, `@layer`, `@container`, nested rules) are discarded instead of corrupting the following rules.
  A failed Compositor launch is retried after one second instead of crashing, and the crash-loop counter
  resets after 60 s of stable uptime. (The retry and the crash-loop counter change were not verified on a
  device.)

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

## Known limitations

* **0.5.9 security patch (28 December 2026) — vc57 (std) + izzy vc1049; 0.5.8.1 + 2 cherry-picks (#19920 Referer, #20378 HSTS trailing dot); perf/UI unchanged.** APK: `limes-0.5.9-arm64.apk` — 95,651,027 B, SHA-256 `1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20`; izzy `limes-0.5.9-izzy-arm64.apk` — 95,650,523 B, SHA-256 `453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33`; TenLux signature, JIT ON. **Caveats:** QA 0.5.9 (q4-qa, Moto/Tecno): 13 pages 744 pass / 0 fail (Moto and Tecno), x500 105.0 fps on the Moto / 59.6 fps on the Tecno, tenlux scroll 9/9 good (8.33–8.35 ms, p95 16.7), wiki fast-scroll 6/6 (8.33–8.34, p95 8.47–8.55), izzy install/launch ✓, FATAL/ANR 0. 0.5.8.1 smoke remains the perf reference (tenlux ~60 fps, wiki en ~50–103, x500 ~102–103, FATAL/ANR 0). Known issues unchanged: Moto 120 Hz race on fast scroll (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower (not optimised); tiled/replay pre-existing; Q1 ≤35–40 target not met; p4 2/5 — 85–86. 0.5.6 UX caveats remain; A3H — write-only rgba8unorm 2D only; Q4 V2 — one static cold CallSlowPath.Call remains; DNS-UX — heuristic. **Not in 0.5.9:** the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A. Moto G60s + Tecno KL7; no Chrome comparison; unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.
## How it is built

The engine's process model is mapped onto Android bound services (each in its own process):
`WebContent`, `RequestServer`, `ImageDecoder`, `Compositor`, `MediaServer`, `AudioServer`. The UI
process binds a service and hands it a socket pair through a `Messenger`; the engine's
`spawn_and_connect_to_process` is hooked with an "in-process helper launcher" for Android.

The event loop is an `ALooper`-based implementation of LibCore's event loop; timers use a Java
`ScheduledExecutorService` and core timer events carry the receiver's generation number. Frames are
rasterized by Skia on the GPU and presented zero-copy through a Vulkan swapchain (the CPU path,
which copies the frame to the UI process and draws it with `Canvas.drawBitmap`, remains as a
fallback). Frame ticks come from `AChoreographer` on a dedicated `ALooper` thread (with the timer
scheduler as a fallback); the `:Compositor`, RequestServer, MediaServer, AudioServer, ImageDecoder and
CameraServer install W^X + deny-list seccomp filters at startup.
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
enabled through `renderer-v2.flag`. The published 0.3.1 build had it off by default, so a clean 0.3.1 install
took the old path; 0.3.2 turns it on by default (opt out with `renderer-v2-off.flag`).

### 0.3.2 — cheaper animation frames, real vsync

Measured on the Moto G60s (120 Hz, `cssanim.html?n=600`, renderer v2 on):

| Metric | Before | 0.3.2 |
|---|---|---|
| WebContent main-thread CPU | 56.6% | 44.7% |
| FRAME-COST p50 | 2.4 ms | 1.4–1.6 ms |
| present p50 | ~2.1 ms | 1.1–1.3 ms |

The gain comes from skipping the main-thread timeline, `procedures.update()` and CSS animation event passes
for skipped compositor-driven and paused animations, plus the QuadPlan cache no longer missing on every
animation sample (cached run-CSR/big-fill candidates, reused scratch buffers, nanosecond split timers). Real
vsync delivers ticks at the display rate (120 Hz on the Moto), but it is not a frame-rate fix by itself.

GPU compositor vs CPU fallback on the Moto G60s: `cssanim.html?n=600` 61–62 vs ~29 presented fps (about 2.1×);
`ugly-mixed.html` 120 vs ~79–80 fps. On the CPU path the test HUD shows `presented: n/a`.

120 fps on the Moto G60s is not stable without touch input: with the screen untouched the first ~26 s show
97–112 fps, then the big cores drop to 835 MHz and presented fps returns to 60–61; touch input triggers
MediaTek touch boost (2050 MHz) and the same page goes back to 114–120 fps.

0.3.3 adds no new frame-rate gains: the extra frame-pump work (`framecost3`) measured 46.7% WebContent main
thread vs 44.7% without it, so the 0.3.2 figures above remain the reference.

0.3.4 reaches a steady 120 fps presented on the Moto G60s in `cssanim.html?n=600`: the Android compositor
keeps 6 backing stores (47 of 48 diagnostic windows presented 120 frames with zero skipped vsyncs; the
lead's run measured 119.9 / 119.7 / 119.4 / 119.4 at big cores 774–820 MHz, thermal status 0). rAF
callbacks run at ~112–114/s. The 4 → 6 store step costs +29.7 MB Graphics and +27.7 MB PSS in the
Compositor (173.5 → 201.2 MB PSS); 5 stores were tested and not shipped. See
[CHANGELOG.md](CHANGELOG.md) and [docs/release-notes-0.3.4-ru.md](docs/release-notes-0.3.4-ru.md).

0.3.5 adds no frame-rate changes: the 0.3.4 performance figures remain the reference. The release is
about ad blocking with our own scriptlets, Reader mode, Sandbox in view and the JS bridge.

0.4.0 (Limes): the engine moved to release/2026.51 and renderer-v2 was ported to the new compositor;
`cssanim.html?n=600` on the Moto G60s presents 118.9–119.9 fps (LBSwap 117.9–120.3, rAF ~98).
The 0.3.4 figures remain the historical reference; see [CHANGELOG.md](CHANGELOG.md).

0.4.1 is a bugfix release: no performance changes versus 0.4.0.
0.4.2 is a feature release (WebExtensions on Android); no performance changes versus 0.4.1.
0.4.3 is an extensions-polish release (AMO catalog links, unsigned developer toggle, icons/descriptions); no performance changes versus 0.4.2.
0.4.4 is a browser-polish release (helper reconcile, UA Limes/0.4.4); no performance changes versus 0.4.3.
0.4.5 is a feature release (extensions popup/AMO updates, tabs, force-dark, PWA shell, ML Kit translator, TenVault bridge); the MediaCodec core swap costs about +0.43 ms/frame at 720p (I420 copy, branch measurement), other performance is unchanged versus 0.4.4.
0.4.6 is a performance release: full-resolution WebGL via AHardwareBuffer + GPU fence, JavaScript JIT on Android, GC/alloc tuning, a bump arena for small ArrayBuffers and a lazy `.buffer` with direct read. `webgl3d?n=500` on the Moto G60s: 28.3–28.7 fps on the CPU path → 104–105 fps; 10-minute soak median 104.9 (min 78.4, two short dips); x150 120.0 fps; 120 Hz `cssanim` 119.0 fps. Synthetic benchmark on one device; see the 0.4.6 notes and limitations.
0.4.7 is a performance-and-fix release: bulk `Array.prototype.splice`, packed `includes`/`lastIndexOf`/`unshift`, an adaptive GC ceiling for heavy pages, a swipe/tap fix and a WAM probe heuristic. On the Moto G60s: x500 103.4/105.0 fps, 5-minute soak median 102.8 (GC 4.1%); Tecno x500 110.3/107.2; local Array test on the Tecno 70.3 → 8.16 s. The full 0.4.7 GPUScore Overall was not re-measured; see the 0.4.7 notes and limitations.
0.4.8 is a focused release: bulk mid-array `splice`, CSSOM/style value parsing in Rust with a `cssText` early-out, the first full Test262 run on a host LibJS build, and a “Benchmarks & tests” drawer item that opens Limes Bench. On the Moto G60s: `splice_mid_insert200` 5.4–5.8 → 0.2–0.3 ms, style-bench 1361 → 758 ms (−44%), x500 103.2/104.8 fps; Test262 53,530 passed / 579 failed / 2 skipped / 0 timeout, 0 per-file differences from upstream. Bitwise/Built-in are not accelerated, WebGPU is not in 0.4.8, and the GPUScore core-test cycle numbers are skewed by a harness bug; see the 0.4.8 notes and limitations.
0.4.9 is a performance-and-fixes release: no new features, WebGPU moved to the next release. On the Moto G60s (signed 0.4.9): style-bench 717–815 → 402–490 ms (−35…−44%), getComputedStyle 126.7 → ~46–49 ms, Object.freeze/seal 1668 → 100 ms, sort2 2273 → 971–1071 ms, reverse 415 → 11 ms, re.create 112–128 → 32–38 ms, DOM-bench 313–330 → 260–273 ms, x500 102.2/105.1 fps; Test262 GO on the candidate (53,530 / 579 / 2 / 0). The Tecno was not touched; sort1 ≤ 2.8 s and getComputedStyle ≤ 35–40 ms were not reached; see the 0.4.9 notes and limitations.
0.5.0 is the WebGPU release: a zero-copy 3D cube at 106–123 fps on the Moto G60s (120 Hz display), textures, readback MATCH, two canvases, auto-enabled without flags, error scopes and device.lost/destroy(); plus the 0.4.9 speed package and 5 upstream 2026.52 cherry-picks. WebGPU here is a simplified layer, not the full spec; Moto only; Test262 GO on candidate b9116dbc0a5 (53,530 / 579 / 2 / 0); the Tecno was not touched. See the 0.5.0 notes and limitations.
0.5.1 is a patch release: a 6-thread Range updater with resume, mirrors, MB/s and ETA; markdown in What's new; Q4 JIT callbacks — map(String) 69.9 → 13.8 ms (−80%), filter(Boolean) −79%, map(Number) −69% for built-in callbacks (user-defined unchanged). Test262 JIT 53,530 / 579 / 2 / 0; x500 104.6 / 104.3 / 104.5; WebGPU and 0.4.9 performance from 0.5.0 inside. Moto only; izzy checked on the Moto (ROUND45); see the 0.5.1 notes and limitations.
0.5.2 is a patch release: page zoom in the menu (50–300%, 10% steps, per-tab, resets on reload/navigation), Recently closed tabs (reopen, dedup, up to 25 entries, survives restart), and WebGPU GPUDevice.onuncapturederror with nested error scopes (demo PASS 7/7; 2 events per invalid operation, stale delivery, single GPUError class). EN /audit/?lang=en is live (68/68 PASS). Base 0.5.1 (6-thread updater, markdown, Q4 JIT) is inside. One pre-existing PW-138 crash was seen once in a long run (not a 0.5.2 regression, not fixed); Moto only, the Tecno was not touched. See the 0.5.2 notes and limitations.
0.5.3 adds bookmarks with edit, reorder and live search; WebGPU dynamic offsets (A9), mapAsync(WRITE) (A2), up to 32 canvases (A5), MSAA 4× (A4) and a compute/storage probe (A3); the JIT warm-up threshold is lowered from 400 to 100 — r35/r41 40–41% faster, Call:1→0 partial. Test262 JIT 53,530 / 579 / 2 / 0, per-file diff 0; QA: all probes green, 13 pages green, x500 104.6 / 103.0, FENCE clean, 0 crashes. Base 0.5.2 (zoom, Recently closed, onuncapturederror) and 0.5.1 (6-thread updater, markdown, Q4 JIT) are inside. Moto only, the Tecno was not touched; izzy vc1039 was checked on the Moto (QA-053): install/launch, compute 7/7, A5 11/11; full feature run on the standard build. See the 0.5.3 notes and limitations.
0.5.4: MSAA 4× on multiple canvases (per-canvas pool; 9 MSAA canvases 3×3 — PASS 14/14, pixel check 9/9) and depth24plus with MSAA 4× (PASS 4/4); compute in production — GPUAdapter.limits → GPUSupportedLimits, workgroup 256, kind→usage gate — webgpu-compute-fill-sum.html PASS 8/8 (sum 1,578,496, uncaptured 0); per-site zoom — the scale is remembered per host (50–300%, 10% steps) across reload/navigation/new tabs/restarts, Reset removes the site record. Base 0.5.3 (bookmarks, dynamic offsets, mapAsync(WRITE), 32 canvases, MSAA/compute probes, threshold 100) and 0.5.2/0.5.1 are inside. QA: A4-pool 14/14, depth 4/4, A3 prod 8/8, 13 pages green, 0 crashes; x500 ×3 — 95.2 / 87.4 / 103.2 (1/3 ≥103; FENCE clean, bad=0, crash=0; device noise/throttling, not a 0.5.4 regression — within noise / not worse than baseline); r35/r41 186/187 · 121/125; host Test262 53,530 / 579 / 2 / 0, per-file diff 0. Moto only, the Tecno was not touched; samples=2 unsupported (1|4), bgra8unorm texture → NotSupportedError; A4-pool/depth/A3 on 0.5.4 at zoom 100%; izzy vc1040: install/launch, A4-pool 14/14, A3 prod 8/8, 0 crashes (full run on standard); zoom edges/per-tab/error/about, EN/light not exhaustively re-checked. See the 0.5.4 notes and limitations.
0.5.5: Secure DNS presets AdGuard DNS and HaGeZi Root (DoH, ad/tracker blocking), searchable sheet with sections and shield icons; DoH cold start IPv4-first + connect 5 s / request 9 s; scrollbar auto-hide ~1 s on Android + “Always show scrollbar” toggle; QA follow-up: A4-pool 12/16/32 (17/17, 21/21, 37/37; pixel 12/12 · 16/16 · 32/32), depth24plus+MSAA on 4 canvases 7/7 (pixel 16/16), zoom edges; QA-055b RC smoke of standard vc45 and izzy vc1041 passed (settings kept, ya.ru loaded, scrollbar OFF/ON/OFF live, 0 crashes); full QA-055 on the doh candidate c2c4703c… (vc44) — GO with caveats. Base 0.5.4 (bookmarks, WebGPU A9/A2/A5/A4/A3, per-site zoom, JIT threshold 100) and 0.5.3/0.5.2/0.5.1 are inside. Test262 not re-run (LibJS unchanged; 0.5.4: 53,530 / 579 / 2 / 0, diff 0). Known issue: DNS-blocked domain under kill-switch shows the “Secure DNS unavailable” stub (planned 0.5.6); AdGuard Family/Unfiltered not included; x500 noisy, not a guarantee of ≥103; Moto G60s only (Tecno — DNS LTE checks only). See the 0.5.5 notes and limitations.
0.5.6 UX pre-release (27 December 2026; not a stable release; 0.5.7 stable after the owner's tests): UX package — one-handed menu (bottom 5-column tile grid, single X), Chrome-like tabs (switcher/cards/previews, 3 segments, groups, search, pinned, Incognito, Recently closed), smooth scrolling (raster 0.75 → full-res; toggle on by default), top E-flared PTR curtain, animations (reduce motion respected), tray (4 slots + Settings, palette, drag), crash reports & safe mode; plus 0.5.6: A3 hardening (PASS 22/22 ×2, probe 15/15), Q4 V2 caller-slot (Test262 53,530/579/2/0 diff 0; r35 98.8→86.4 ms, r41 180.0→167.3 ms host), DNS-UX (“Site did not open”/“Domain blocked” instead of “Secure DNS unavailable”); base 0.5.5 (Secure DNS AdGuard/HaGeZi, auto-hide scrollbar, DoH IPv4-first, A4-pool/depth, per-site zoom) inside. QA: UX candidate vc54 — GO (QA-0.5.7-UX-FINAL), old RC 0.5.6 — QA-056 GO; same UX code. Caveats: Tecno not tested for UX, first-exposure 25–50 ms remains, raster 0.75 softer, pinch “Scale” not tested, crash-report ANR/ExitInfo/GitHub submit not exercised, AMOLED report screenshot not captured, Close all without confirm, preview active only, orphan meta, VIEW intent resets session, menu upper rows borderline, experimental flags OFF; x500 noisy, not a guarantee ≥103; Moto G60s only. See the notes and limitations.
0.5.7 stable (28 December 2026, vc53, standard + izzy vc1045): rv2off G57 gate; inline-clip fix (Tecno wiki fast-scroll clean); groove scrollbar; scroll-shift/dirty-quad opt-in; plus the 0.5.7 draft content — upstream 2026.53, present-auto, DNS curtain, close-all, new-tab, Q1 47.0 → 42.2 ms, int32 p4 75.3/74.8 ms — and the 0.5.6 pre-release UX package, A3 hardening, Q4 V2, honest DNS-UX and the 0.5.5 base. QA candidate-6 (QA-058-CAND6.md): Moto — x500 median 105.0 (4/5 ≥104), scroll 9/9 good (8.34–8.42), 0 FATAL/ANR; Tecno wiki fast-scroll clean (frames 3–18, 0 FATAL); known 120 Hz issue / 60 Hz clean; 0 crashes. Known issues: Moto 120 Hz fast-scroll, Tecno landscape frozen frame (separate follow-up), tiled/replay pre-existing. Not in 0.5.7: izzy, the 120 Hz fix, the landscape fix, Q2 sort, extras, 03fb, dbd, ASurface, DNS-auto-retry.
0.5.8 stable (28 December 2026, vc55, standard + izzy vc1047): landscape fix (auto-FIFO in landscape + swapchain recreate); “Минимал” scrollbar style (12 px pill-thumb, groove + highlight inside, no track line); W2b fling decay wall-time 120; DNS auto-retry (up to 3 reloads 1.5/4/8 s); address-bar auto-hide (6 s); B3.1 Mutex, B3.4a flush, B3.5 AHB stride/clear; plus the 0.5.7 base — rv2off G57 gate, inline-clip-local, groove scrollbar, scroll-shift/dirty opt-in, upstream 2026.53, present-auto, DNS curtain, close-all, new-tab, Q1 42.2 ms, int32 p4 75.3/74.8, 0.5.6 pre-release UX, A3H, Q4V2, DNS-UX, 0.5.5 base. QA: cand15 (Moto) — x500 median 105.1 (3/3 ≥104), scroll 6/9 good (8.34–8.38; 2 slow + 1 mid — Moto bimodal), 0 FATAL/ANR; final smoke std/izzy OK (wiki 213→216.9, auto-hide→reveal, izzy tenlux 32.9, landscape OK), FATAL=0; Tecno — landscape vc55 confirmed, “Минимал” pixel-checked (cand9). Known issues: Moto 120 Hz race (60 Hz workaround; 120 Hz on G76), “wobbling” on the Tecno (minor), landscape fps lower, tiled/replay pre-existing. Not in 0.5.8: Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, full JIT wave; B3.2/B3.3/B3.4b/6A.
0.5.8.1 hotfix (28 December 2026, vc56, standard + izzy vc1048): HYBRID_MAX_REJECTED_RUNS 24 → 0 — hybrid (quad-plan) only for plans without rejected runs; rejected>0 → oldpath. A/B (Moto): wiki en Main_Page 30.6 → 50.8 fps, tenlux 32.2 → 58.0 fps; x500 (~102 fps), habr, wiki ru “Россия” and Tecno 60 Hz unchanged; candidate2 smoke: tenlux 59.9 fps, local wiki copy 107.6 fps, FATAL 0. The 0.5.8 content stays: landscape fix, “Минимал”, W2b, DNS auto-retry, address-bar auto-hide (6 s), B3.1/B3.4a/B3.5, rv2off G57 gate, inline-clip-local, scroll-shift/dirty opt-in, upstream 2026.53, present-auto, DNS curtain, close-all, new-tab, Q1 42.2 ms, int32 p4 75.3/74.8, 0.5.6 pre-release, A3H, Q4V2, DNS-UX, 0.5.5 base. QA 0.5.8: cand15 — x500 105.1, scroll 6/9 good, 0 FATAL/ANR; final 0.5.8 smoke OK. Known issues: Moto 120 Hz race (60 Hz workaround; 120 Hz on G76), Tecno “wobbling” minor, landscape fps lower, tiled/replay pre-existing. Not in 0.5.8.1: Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, full JIT wave; BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A.
0.5.9 security patch (28 December 2026, vc57, standard + izzy vc1049): two cherry-picks from upstream Ladybird — #19920 (an extension's URL is no longer used as the Referer) and #20378 (HSTS applies to names with a trailing dot); performance/UI unchanged, composition = 0.5.8.1. QA 0.5.9 (q4-qa, Moto/Tecno): 13 pages 744 pass / 0 fail (Moto and Tecno), x500 105.0 fps on the Moto / 59.6 fps on the Tecno, tenlux scroll 9/9 good (8.33–8.35 ms, p95 16.7), wiki fast-scroll 6/6 (8.33–8.34, p95 8.47–8.55), izzy install/launch ✓, FATAL/ANR 0.

## Repository layout

* `tests/` — device smoke test, the GPU glitch regression kit (`tests/glitch-regress/`) and the browser benchmark page (`tests/bench/`).
* `patches/` — the port as a series of `git am`-able patches on top of a specific Ladybird commit
  (see `patches/README.md`); this is the canonical source form of the port.
* `source` branch — full clean Limes 0.4.5 source snapshot (production, without tests or experiments),
  also attached to the release as `limes-0.4.5-source.tar.gz`; the `patches/` series remains the
  canonical patch form.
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
git checkout 6ba5e96cb7fb          # base commit of the patch series (upstream release/2026.51)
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

Open an [issue](https://github.com/TenLux-dev/ladybird-android/issues/new/choose) with: the URL, device model and Android version, what you expected and what happened.
Screenshots are welcome. The port is young, so site-specific issues are the bulk of what is left.

## Credits

The engine is [Ladybird](https://github.com/LadybirdBrowser/ladybird) by the Ladybird developers and
contributors (BSD-2-Clause). The Android port adds the process/services integration, the ALooper
event loop, the media stack, the Android UI and the update mechanism.

Limes (formerly Ladybird for Android) is an unofficial build based on the Ladybird engine. Not affiliated
with the Ladybird Browser Initiative; not an official Ladybird release. The Limes name, the
globe-and-orbit icon, the Android shell, the UI, the skins and the site are TenLux originals
(© 2026 TenLux). See [NOTICE](NOTICE): Portions © 2026 TenLux. Ladybird engine © 2018-present the
Ladybird developers, BSD-2-Clause.

## Support the project

Limes is free and open source. If it is useful to you, you can support its development via Lava: [Support the project (English)](https://tenlux.tech/support/en/) · [Поддержать проект (русский)](https://tenlux.tech/support/).
