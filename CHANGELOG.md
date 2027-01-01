# Changelog

All notable changes to the Android port. The engine itself lives upstream.

## Unreleased

## 0.6.1 — 2027-01-01

Russian notes: [docs/release-notes-0.6.1-ru.md](docs/release-notes-0.6.1-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.6.1 — the new-engine release (1 January 2027, standard vc89 + izzy vc1089): the Android port moves to upstream master Ladybird 2026.54-dev (`d9c95e6553`); everything from 0.6.0 is still here (Ether radio with playlist and widget, the start page, Velvet/Paper, compact settings, tabs/groups, bookmarks, history, downloads, find-in-page, translate and Reader, WebGL 2.0). **Graphics:** zero-copy GPU presentation by default on standard (Vulkan swapchain + AHardwareBuffer, automatic CPU fallback, `gpu-compositor-off.flag` forces CPU; izzy stays CPU), GPU painting with damage-limited readback; lab numbers on the Moto (synthetic): 1500 animated circles 117–118 fps, cssText 38–39 ms, Q1 total 355 vs 447 in 0.6.0, CPROF 118.5. **Video/audio/camera:** H.264 on the Tecno (MT6789/KL7) via FFmpeg by default (0 backward at 720p30/1080p30/1080p60; hardware H.264 is opt-in via `video-h264-hw.flag`; the Moto stays on MediaCodec), video PiP wide/tall + Ether audio PiP, AAudio 48 kHz stereo, real Camera2 (6 cameras, picker, 640×480@30) and microphone, seccomp default-deny (0 `SANDBOX VIOLATION` in tested flows), security #19920/#20378 retained. **Ether:** ICY track and live equalizer in the widget/start page, single radio owner (≤1 s), autoplay ~1.5 s (was 3–5 s), the mini-player and Playlist above the address bar, Menu → History. **Fixes:** visible blue selection highlight (no drag handles yet), rotation without a black screen (0.25–0.6 s), Home/singleTask, “half address bar”, edit-mode stuck, false GPU fallback, find-in-page close, video-PiP expand. **Two builds:** standard vc89 (`limes-0.6.1-arm64.apk`, built-in updater) + izzy vc1089 (`limes-0.6.1-izzy-arm64.apk`, `0.6.1-izzy`, no built-in updater, for IzzyOnDroid; CPU by default; the same code). **QA:** QA 0.6.1: broad Moto sweep (189 lines, q4-qa) + Tecno regression checklist; 0 user FATAL/ANR in the covered scenarios; QA/regression ran on builds zc9zj…zc9zj-12, the final `zc9zj-13` (vc89, HEAD 233669a67, C7 PASS) is the same code + the version bump, with no separate full run; no full QA on the 0.6.0/0.5.10 scale; no separate izzy QA run. **Known issues:** no selection drag handles (upstream mobile handles not ported to thin); rare `SettingsObserver`/`RequestServer` startup crash (0/8 repeated force-stop→start, ticket filed, not a blocker); find-in-page close may show a ~2 s black frame; Back from the radio page opened via the start-page card goes to the previous page; 1080p30/60 frame order not confirmed by probe, HW EOS tail non-deterministic (HW opt-in), A/V sync not measured; not covered: back/forward/reload/_blank, Share, Translate, site permissions, Desktop site, Reader, Dark theme for sites, Tests, YouTube, file download, camera preview/mic, PiP wide/tall/rotate, rotation in fullscreen/video/IME, sound “by ear”, airplane mode, theme matrix. **Not in 0.6.1:** selection drag handles, HLS/seek, next/prev in the system PiP overlay, a stop button in the home widget. Devices: Moto G60s (120 Hz), Tecno KL7 (60 Hz); no Chrome comparison; unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.

- **0.6.1 — new Ladybird 2026.54-dev engine: zero-copy GPU presentation on by default (Vulkan swapchain + AHB), GPU painting; video, audio, camera, microphone, WebGL 2.0 and default-deny seccomp are back; Ether radio — track and live equalizer in the widget/start page, single radio owner, autoplay ~1.5 s, playlist and player controls above the address bar; visible selection highlight; rotation without a black screen (0.25–0.6 s); Home/singleTask, half-bar, edit-mode, History, GPU-fallback.** Lab tests on Moto: 1500 circles 117–118 fps, cssText 38–39 ms, Q1 total 355 (was 447). Honest notes: no selection drag handles yet (upstream mobile handles not ported); rare SettingsObserver startup crash (0/8, ticket filed); find-in-page close may show a ~2 s black frame; Back from the radio page opened via the start-page card goes to the previous page; 1080p frame order not measured; part of the QA scenarios were not checked. standard vc**89** (`limes-0.6.1-arm64.apk`, 101,872,300 bytes, SHA-256 `8bda9e2e55d7d1687237e586569b63ce7984ad6338a423a5def172cbc9a02ec9`, built-in updater) + izzy vc**1089** (`limes-0.6.1-izzy-arm64.apk`, 101,872,064 bytes, SHA-256 `ef7231b5e719c9bd1d9d4c4ed3602429dd0c835b58763e01d9c754e1ebb777dc`, `0.6.1-izzy`, no built-in updater — F-Droid/IzzyOnDroid).

- Known limitations: QA 0.6.1: broad Moto sweep (189 lines, q4-qa) + Tecno regression checklist; 0 user FATAL/ANR in the covered scenarios; QA/regression ran on builds zc9zj…zc9zj-12, the final `zc9zj-13` (vc89, HEAD 233669a67, C7 PASS) is the same code + the version bump, with no separate full run; no full QA on the 0.6.0/0.5.10 scale; no separate izzy QA run. Known issues: no selection drag handles; rare SettingsObserver/RequestServer startup crash (0/8); find-in-page ~2 s black frame; Back from the radio card; 1080p30/60 order not confirmed, HW EOS tail non-deterministic (HW opt-in), A/V sync not measured; part of QA not covered. Not in 0.6.1: selection drag handles, HLS/seek, next/prev in the system PiP overlay, a stop button in the home widget.
- APK: `limes-0.6.1-arm64.apk` — 101,872,300 bytes (101.9 MB), versionCode 89, versionName 0.6.1, SHA-256 `8bda9e2e55d7d1687237e586569b63ce7984ad6338a423a5def172cbc9a02ec9`, built-in updater; **izzy** `limes-0.6.1-izzy-arm64.apk` — 101,872,064 bytes (101.9 MB), versionCode 1089, versionName `0.6.1-izzy`, SHA-256 `ef7231b5e719c9bd1d9d4c4ed3602429dd0c835b58763e01d9c754e1ebb777dc`, no built-in updater (updates via F-Droid/IzzyOnDroid), the same code as standard; same TenLux certificate; `install -r` over 0.6.0/0.6.1-rc keeps data.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.6.1 (versionCode 89, izzyVersionCode 1089); the manifest carries the `izzy` object (url, mirrors, size, sha256) for 0.6.1-izzy.
- Engine base: upstream master Ladybird `2026.54-dev` @ `d9c95e6553`; build `zc9zj-13` (HEAD `233669a67`, C7 PASS) = functional code `zc9zj-12` @ `a318bb40c` + version bump 0.6.1/vc89 (izzy vc1089); internal tag `rebuild-0.6.1-vc89`; signed with the TenLux release key; JIT ON.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.6.1 patch series are not yet published here.

## 0.6.0 — 2026-12-29

Russian notes: [docs/release-notes-0.6.0-ru.md](docs/release-notes-0.6.0-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.6.0 — the rebuilt release (29 December 2026, standard vc88 + izzy vc1088): after `/root` was lost the engine and app side were rebuilt from the 0.5.4 base, and along with the 0.6 features almost the whole 0.5.5–0.5.10 UX package came back. **Speed:** JIT ON (off in the first rebuild vc60), Q4 V2 caller-slot (r35 393→155 ms, r41 467→149 ms), Q1 departure/invalidation/sharing (−10.8% on a separate build), Q2 frameless + hardening (default ON), Q2 sort A-deep; first-screen optimisation (vc75–vc78): JIT tier-up 100→40, A2/A3/A4 (partially)/B1/C1, A1 reverted — on final vc88 (Moto, portrait 1080×2460, 120 Hz, 30 Dec): janky 6→2 (2/2/2/2/2), r35 158→101 ms, r41 149→111 ms, x500 median 104.1–104.7 fps (2 runs × n=20; 0.5.10 104.0–104.2; vc78 107.2). Battery/thermals on vc88 (30 Dec): 120 Hz ran hotter on both; Moto 120 −151.92 mAh vs −101.28 at 60; Tecno 120 −100 vs −50; Moto repeat confirmed, Tecno repeat invalid (stuck window). **Rendering:** the rv2off gate (renderer v2 ON only on the verified Mali-G76; G57/Adreno/unknown → old replay), inline-clip, landscape recreate, W4, FF fling 5b-3 (default ON), 0.5.9 security (#19920 Referer, #20378 HSTS trailing dot). **“Ether”:** radio through the engine — 10 stations (5 MP3 + 5 AAC), no MediaPlayer/FGS; PiP 16:9 with play/pause/stop (Tecno, vc76); playlist (URL stations, SAF tracks, remove any item, Restore default stations; vc87); 2×1 home-screen widget (2×2 on the Moto launcher, no Stop); start-page card 2×1/2×2/1×1 (2×1 and Velvet verified; 2×2/1×1 and Paper/Sailor not); radio integration fixes (vc88). **Velvet/Neumorphism skin:** “Velvet” (Бархат) and “Paper” (Бумага), an 8-theme picker. **Compact settings:** 8 groups, RU/EN search, About the engine, flag rollback. **Tabs:** sound indicator, closing the last tab → start page. **Passwords:** “Save” above the keyboard (vc85). **New MVP-1 start page** (3 screens, 1×1/2×1/2×2 grid, search/top sites/clock/note, edit, undo) + easter egg #1. **UX package 0.5.5–0.5.10:** 4×5 menu (20 tiles), 5b-1 tray, PTR, Chrome-like tabs, DNS sheet, scrollbar, inverted selection. **Crash report + safe mode (vc74, unchanged):** CrashReportActivity, StartupGuard, “Start without GPU”. **Two builds: standard vc88 (built-in updater) + izzy vc1088 (`0.6.0-izzy`, no built-in updater, updates via F-Droid/IzzyOnDroid; the same code).** **QA:** QA 0.6.0 (vc88, Moto): 13 tests 744 pass / 0 fail, crash 0; x500 was re-measured on final vc88 on 30 Dec: median 104.1–104.7 fps (2 runs × n=20; 0.5.10 104.0–104.2; vc78 107.2), FENCE clean; no full start-page QA on vc88; izzy vc1088 is the same code as standard vc88 with no built-in updater (updates via F-Droid/IzzyOnDroid); no separate izzy QA run. **Known issues:** 120 Hz on the Moto (60 Hz workaround); landscape fps lower; “Ether”: a clean 5-min lockscreen and call/duck/126-resume are not taken on vc88, warm-edge, no separate PiP run on the Moto, no HLS/seek, no stop in the home widget; Q2 sort A-deep without a separate device measurement; Q1 −10.8% on a separate build; Test262 full not re-run; 2×2/1×1 and Paper/Sailor for the Ether card not re-verified. The Tecno wobble is fixed (W4). **Not in 0.6.0:** opt-in tiles/dirty/scroll-shift/H1/shiftopt (0.5.8), int32 fast path, a separate raster flag (0.5.4 is always full-res ≈ raster 1.0), landscape FIFO, “Минимал”/groove scrollbar (flag only), the Moto 120 Hz fix, tray slot settings, HLS/seek, next/prev in the system PiP overlay, a stop button in the home widget. Devices: Moto G60s (120 Hz), Tecno KL7 (60 Hz); no Chrome comparison; unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.

- **0.6.0 — the rebuilt release (29 Dec 2026): speed (JIT ON, Q1/Q2/Q4 V2, first-screen optimisation), “Ether” (PiP, playlist, widget, start page), “Velvet”/“Paper”, compact settings, UX package, DNS and safe mode; standard vc88 + izzy vc1088.** The engine and app side were rebuilt from the 0.5.4 base after `/root` was lost (REBUILD-060.md). **Speed:** JIT ON (off in vc60), Q4 V2 caller-slot (r35 393→155 ms, r41 467→149 ms), Q1 (−10.8% on a separate build), Q2 frameless + hardening (default ON), Q2 sort A-deep; first-screen optimisation (vc75–vc78) — JIT tier-up 100→40 and A2/A3/A4 (partially)/B1/C1, A1 reverted: on final vc88 (Moto, portrait 1080×2460, 120 Hz, 30 Dec): janky 6→2 (2/2/2/2/2), r35 158→101 ms, r41 149→111 ms, x500 median 104.1–104.7 fps (2 runs × n=20; 0.5.10 104.0–104.2; vc78 107.2). Battery/thermals on vc88 (30 Dec): 120 Hz ran hotter on both; Moto 120 −151.92 mAh vs −101.28 at 60; Tecno 120 −100 vs −50; Moto repeat confirmed, Tecno repeat invalid (stuck window). **Rendering:** the rv2off gate (renderer v2 ON only on the Mali-G76; G57/Adreno/unknown → old replay), inline-clip, landscape recreate, W4, FF fling 5b-3 (default ON), 0.5.9 security (#19920 Referer, #20378 HSTS trailing dot). **“Ether”:** radio through the engine — 10 stations (5 MP3 + 5 AAC), no MediaPlayer/FGS; PiP 16:9 with play/pause/stop (Tecno, vc76); playlist — URL stations, SAF tracks, removing any item, “Restore default stations”, persisted (vc87); 2×1 home widget (2×2 on the Moto launcher, no Stop); start-page card 2×1/2×2/1×1; radio integration fixes. **MVP-1 start page:** 3 screens, 1×1/2×1/2×2 grid, search/top sites/clock/note, edit; easter egg #1. **Velvet skin:** “Velvet” and “Paper”, 8-theme picker. **Compact settings:** 8 groups, RU/EN search, “About the engine”, rollback via a flag. **Tabs:** sound indicator, closing the last tab → start page. **Passwords:** “Save” above the keyboard. **UX package:** 4×5 menu, 5b-1 tray, PTR, Chrome-like tabs, DNS sheet, scrollbar, inverted selection. **Crash report/safe mode (vc74):** CrashReportActivity, StartupGuard, “Start without GPU”. **QA 0.6.0 (vc88, Moto):** 13 tests 744 pass / 0 fail, crash 0; x500 was re-measured on final vc88 on 30 Dec: median 104.1–104.7 fps (2 runs × n=20; vc78 107.2); no full start-page QA on vc88; 2×2/1×1 and “Paper”/Sailor were not re-verified. **Not included:** tiles/dirty/scroll-shift/H1/shiftopt (0.5.8), int32, a raster flag (always full-res), landscape FIFO, “Минимал”/groove (flag only), the Moto 120 Hz fix, tray slot settings. standard vc**88** (`limes-0.6.0-arm64.apk`, 95,876,996 bytes, SHA-256 `c6f7544a26a96ced1d712f069506d664526fef70931316633de45dc0ee2fa028`, built-in updater) + izzy vc**1088** (`limes-0.6.0-izzy-arm64.apk`, 95,876,748 bytes, SHA-256 `1f85ffaaf069e8f2e0c1d7a50c2be5adc12f815d1c94af95c9bab3f31174d0b6`, `0.6.0-izzy`, no built-in updater — updates via F-Droid/IzzyOnDroid; the same code); `install -r` over 0.5.10 (vc58) / 0.6.0-test (vc58) — data kept.

- Known limitations: QA 0.6.0 (vc88, Moto): 13 tests 744 pass / 0 fail, crash 0; x500 was re-measured on final vc88 on 30 Dec: median 104.1–104.7 fps (2 runs × n=20; 0.5.10 104.0–104.2; vc78 107.2), FENCE clean; no full start-page QA on vc88; izzy vc1088 is the same code as standard vc88 with no built-in updater (updates via F-Droid/IzzyOnDroid); no separate izzy QA run. Known issues: 120 Hz race on the Moto (60 Hz workaround; 120 Hz on G76); landscape fps lower; “Ether”: clean 5-min lockscreen and call/duck/126-resume not taken on vc88, warm-edge, no separate PiP run on the Moto, no HLS/seek, no stop in the home widget; playlist has no delete confirmation, only mp3 was played of the local formats; 2×2/1×1 and Paper/Sailor for the Ether card not re-verified; Q2 sort A-deep — no separate device measurement; Q1 −10.8% — separate build; Test262 full not re-run. The Tecno wobble is fixed (W4). Not in 0.6.0: opt-in tiles/dirty/scroll-shift/H1/shiftopt (0.5.8), int32 fast path, a separate raster flag (0.5.4 is always full-res ≈ raster 1.0), landscape FIFO, “Минимал”/groove scrollbar (flag only), the Moto 120 Hz fix, tray slot settings, HLS/seek, next/prev in the system PiP overlay, a stop button in the home widget.
- APK: `limes-0.6.0-arm64.apk` — 95,876,996 bytes (95.9 MB), versionCode 88, versionName 0.6.0, SHA-256 `c6f7544a26a96ced1d712f069506d664526fef70931316633de45dc0ee2fa028`; built-in updater; **izzy** `limes-0.6.0-izzy-arm64.apk` — 95,876,748 bytes (95.9 MB), versionCode 1088, versionName `0.6.0-izzy`, SHA-256 `1f85ffaaf069e8f2e0c1d7a50c2be5adc12f815d1c94af95c9bab3f31174d0b6`, no built-in updater (updates via F-Droid/IzzyOnDroid), the same code as standard; same TenLux certificate; `install -r` over 0.5.10 (vc58), 0.6.0-test (vc58) and intermediate 0.6.0 vc60–vc87 — data kept (on vc88 verified on the Tecno over vc85); other 0.5.x/0.6.x versions were not tested.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.6.0 (versionCode 88, izzyVersionCode 1088); the manifest is stable and carries the `izzy` object (url, mirrors, size, sha256) for 0.6.0-izzy.
- Built from `rebuild/final4` @ `691e484628f` (vc88) = merge of `rebuild/playlist` (vc87) and `rebuild/puskach-widget` (vc86) on top of vc85 `rebuild/passfix`; internal tag `rebuild-0.6.0-vc88`: 0.5.4 base + restored 0.6 patches (Q1, Q2 frameless+sort, Q4 V2 caller-slot, JIT ON, W4, FF fling 5b-3, security #19920/#20378, “Ether”, start page + egg, UX package, crash report/safe mode) + vc75–vc88 (first-screen optimisation, Ether PiP/playlist/widget/start-page card, Velvet/Paper, compact settings, tabs sound, Save fix, radio integration); signed with the TenLux release key; JIT ON.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.6.0 patch series are not yet published here.

## 0.5.10 — 2026-12-29

Russian notes: [docs/release-notes-0.5.10-ru.md](docs/release-notes-0.5.10-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.10 — update (29 December 2026): 0.5.9 plus smoother scrolling and a couple of nice touches. **W4 scrollbar-wait-content** (default ON): scrollbar-only damage at the right edge expands to the full raster — the scrollbar no longer runs ahead of the content, so the Tecno wobble is fixed (the invariant W4 with FF ON is scrollbar-column 0/0). **FF fling 5b-3** (default ON; off: `ff-fling-off.flag`): time-based decay `exp(−k·dt)` (k=1.25/s), a repeat flick carries the remaining momentum (carry 0.68): A/B Moto single 1664/1662→3514/3523 (+111%), repeat 2983/3114→12897/12877 (+315%, ×3.7); Tecno single +107%, repeat ×4.1; medium flicks are shorter (~−22%) — intentional, inside the Firefox/Vedalia corridor; no overshoot. **Raster 1.0 in motion** (default; `raster-scale.flag=0.75` restores 0.75; S0: 0.75 vs 1.0 makes no difference — Moto 8.34/8.33, Tecno 16.77/16.75; RC vs 0.5.9 pixels: mean_abs 0.207, changed 0.13%). **First-launch easter egg**: “Help, I am trapped…” / «Помогите, я запер…» — a tiny scene on the start page, shown once per version (`last_seen_version_code`); stops on focus/input/onPause; reduced-motion static. **In the base — 0.5.9:** security fixes #19920 (an extension's URL is no longer sent as the Referer) and #20378 (HSTS applies to trailing-dot names like `example.com.`). **0.5.8.1:** hybrid 24→0, landscape fix, “Минимал”, W2b, DNS auto-retry, address-bar auto-hide, B3. **0.5.8 and earlier:** rv2off G57 gate, inline-clip, upstream 2026.53, present-auto, DNS curtain, close-all, new-tab, Q1 42.2 ms, int32, 0.5.6/0.5.7 UX package. **Two builds: standard (vc58 / 0.5.10) and izzy (vc1050 / 0.5.10-izzy, without the built-in updater, updates via F-Droid).** **QA:** QA 0.5.10: independent q4-qa (Moto, QA-0510-FINAL.md, OK/GO): 13 pages 744 pass / 0 fail, x500 median 104.0 (104.6/101.1/104.0; FENCE clean), tenlux 9/9 good (8.33–8.35 ms, p95 8.68–16.71, jank 4.0–10.5%), wiki fast-scroll ru 3/3 + en 2/3 (+1 fling miss), p95 8.53–16.58, no load stalls; easter egg 1× ✓, izzy vc1050 install/launch ✓, FATAL/ANR 0. Self-QA q4-jit (release APK): 13 pages 744/0, x500 104.2, tenlux 8.34 / p95 15.89 / fps 112, wiki 8.36 (p95 58.71 — load stall), FATAL/ANR 0. Independent QA of q4-qa (Moto, QA-0510-FINAL.md) — OK/GO; the Tecno wobble is fixed (W4). **Known issues:** Moto 120 Hz fast-scroll race (60 Hz workaround; 120 Hz on G76); landscape fps lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met. The Tecno wobble (the scrollbar running ahead of the content) is fixed in 0.5.10 (W4). **Not in 0.5.10:** the Moto 120 Hz fix, Q2 sort, themes, extras, 03fb, dbd, ASurface, the full JIT wave; BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A. Devices: Moto G60s (120 Hz), Tecno KL7 (60 Hz); no Chrome comparison; unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.

- **0.5.10 — update: smoother scrolling (W4 + FF fling + raster 1.0) and an easter egg; security from 0.5.9.** **W4 scrollbar-wait-content** (default ON): scrollbar-only damage at the right edge expands to the full raster — the scrollbar no longer runs ahead of the content (the Tecno wobble is fixed). **FF fling 5b-3** (default ON; off: `ff-fling-off.flag`): time-based decay exp(−k·dt), k=1.25/s; a repeat flick carries the remaining momentum (carry 0.68): A/B Moto single 1664/1662→3514/3523 (+111%), repeat 2983/3114→12897/12877 (+315%, ×3.7); Tecno single +107%, repeat ×4.1; medium flicks are shorter (~−22%) — intentional, inside the Firefox/Vedalia corridor; no overshoot. **Raster 1.0 in motion** (default; `raster-scale.flag=0.75` restores 0.75). **Easter egg** “Help, I am trapped…” — once per version (`last_seen_version_code`). **Security (from 0.5.9):** #19920 Referer, #20378 HSTS trailing dot. **QA 0.5.10:** independent q4-qa (Moto, QA-0510-FINAL.md, OK/GO): 13 pages 744 pass / 0 fail, x500 median 104.0 (104.6/101.1/104.0; FENCE clean), tenlux 9/9 good (8.33–8.35 ms, p95 8.68–16.71, jank 4.0–10.5%), wiki fast-scroll ru 3/3 + en 2/3 (+1 fling miss), p95 8.53–16.58, no load stalls; easter egg 1× ✓, izzy vc1050 install/launch ✓, FATAL/ANR 0. self-QA q4-jit (release APK): 13 pages 744/0, x500 104.2, tenlux 8.34 / p95 15.89 / fps 112, wiki 8.36 (p95 58.71 — load stall), FATAL/ANR 0. 120 Hz on the Moto and landscape fps are unchanged. standard vc**58** (`limes-0.5.10-arm64.apk`) + izzy vc**1050** (`limes-0.5.10-izzy-arm64.apk`, no updater); installs over 0.5.9 (vc57/1049), 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 and 0.5.6.

- Known limitations: QA 0.5.10: independent q4-qa (Moto, QA-0510-FINAL.md, OK/GO): 13 pages 744 pass / 0 fail, x500 median 104.0 (104.6/101.1/104.0; FENCE clean), tenlux 9/9 good (8.33–8.35 ms, p95 8.68–16.71, jank 4.0–10.5%), wiki fast-scroll ru 3/3 + en 2/3 (+1 fling miss), p95 8.53–16.58, no load stalls; easter egg 1× ✓, izzy vc1050 install/launch ✓, FATAL/ANR 0. Self-QA q4-jit (release APK): 13 pages 744/0, x500 104.2, tenlux 8.34 / p95 15.89 / fps 112, wiki 8.36 (p95 58.71 — load stall), FATAL/ANR 0. Known issues: Moto 120 Hz race on fast scroll (60 Hz workaround; 120 Hz on G76); landscape fps lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met; p4 2/5 — 85–86. 0.5.6 UX caveats remain; A3H — write-only rgba8unorm 2D only; Q4 V2 — one static cold CallSlowPath.Call remains; DNS-UX — heuristic. The Tecno wobble (the scrollbar running ahead of the content) is fixed in 0.5.10 (W4). Not in 0.5.10: the Moto 120 Hz fix, Q2 sort, themes, extras, 03fb, dbd, ASurface, the full JIT wave; BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A.
- APK: `limes-0.5.10-arm64.apk` — 95,676,951 bytes (95.7 MB), versionCode 58, versionName 0.5.10, SHA-256 `c3d7862a6506ce0ec3c232db326cdc9bd8cabafd3a09dc76fab104706bd2201c`; izzy `limes-0.5.10-izzy-arm64.apk` — 95,676,439 bytes (95.7 MB), versionCode 1050, versionName 0.5.10-izzy, SHA-256 `7062dc996fc677031af3cfcf2738601f6f1dd179d7c786b78f3ff13cda9cf20f` (no built-in updater, updates via F-Droid); standard + izzy; same TenLux certificate; installs over 0.5.9 (vc57/1049), 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 (vc53/1045) and 0.5.6 (vc46) with data kept.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.10 (versionCode 58, izzyVersionCode 1050); the manifest is stable (no prerelease/plannedStable fields).
- Built from `feat/059-0.5.10-rc` @ `ddf598ef20b6`: 0.5.9 `88d40078ff45` + W4 scrollbar-wait-content (default ON) + FF fling 5b-3 (default ON) + raster 1.0 default + easter egg + release bump (vc58/0.5.10, izzy vc1050/0.5.10-izzy); signed with the TenLux release key; JIT ON.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.10 patch series are not yet published here.

## 0.5.9 — 2026-12-28

Russian notes: [docs/release-notes-0.5.9-ru.md](docs/release-notes-0.5.9-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.9 — security update (28 December 2026): 0.5.8.1 plus two cherry-picks from upstream Ladybird — **#19920** “LibFetch: Never use the URL of an extension as a referrer” (an extension's URL is no longer sent to sites as the Referer, nor to `document.referrer`: before, every site an extension requested something from, linked to or opened got its address with a unique per-profile ID, which could be used to recognise the user and to reject requests with an unknown referer; local schemes like blob:/data: were already excluded, now the extension scheme is too; an extension can still set the Referer through webRequest) and **#20378** “LibHTTP+LibWeb+LibWebView: Apply HSTS to names with a trailing dot” (HSTS, including the preload list, now applies to `example.com.` as well: before, `http://example.com./` bypassed the HSTS upgrade and the connection went over plain HTTP; the trailing dot is dropped before lookup and storage, saved policies under a dotted name are migrated to the canonical one; cookies are not affected). Performance and UI are unchanged; no CVE is claimed (the upstream PRs carry none). **Two builds: standard (vc57 / 0.5.9) and izzy (vc1049 / 0.5.9-izzy, without the built-in updater, updates via F-Droid).** **The composition is 0.5.8.1** — landscape fix, “Минимал” scrollbar, W2b, DNS auto-retry, address-bar auto-hide (6 s), B3.1/B3.4a/B3.5, rv2off G57 gate, inline-clip-local, scroll-shift/dirty opt-in, upstream 2026.53, present-auto, DNS curtain, close-all, new-tab, Q1 42.2 ms, int32 p4 75.3/74.8 ms, the 0.5.6 pre-release UX package and the 0.5.5 base. **QA:** 0.5.9 (q4-qa): 13 pages 744 pass / 0 fail, crash 0 (Tecno, secpicks); the 0.5.8/cand15 and 0.5.8.1 smoke numbers remain valid. **Known issues:** Moto 120 Hz fast-scroll race (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met. **Not in 0.5.9:** the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; the BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A. Unofficial build based on the Ladybird engine; not affiliated with the Ladybird Browser Initiative.

- **0.5.9 — security update: 2 cherry-picks from upstream Ladybird (#19920, #20378); performance/UI unchanged.** #19920 "LibFetch: Never use the URL of an extension as a referrer" — an extension's URL is no longer sent to sites as the Referer (nor to document.referrer): before, a site got the extension's address with a unique per-profile ID that could tell the user apart and reject requests with an unknown Referer; local schemes (blob:, data:) were never a referrer, now the extension scheme joins them; an extension can still set the Referer through webRequest. #20378 "LibHTTP+LibWeb+LibWebView: Apply HSTS to names with a trailing dot" — HSTS (Strict-Transport-Security and the preload list) now applies to names with a trailing dot (example.com.): before, http://example.com./ bypassed the HSTS upgrade and went over plain HTTP; now the dot is dropped before lookup/storage and saved policies are migrated to the canonical name; cookies are not affected. No CVE claimed (the upstream PRs carry none). **Scope = 0.5.8.1**; standard vc**57** (`limes-0.5.9-arm64.apk`) + izzy vc**1049** (`limes-0.5.9-izzy-arm64.apk`, no updater); installs over 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 and 0.5.6. QA 0.5.9 (q4-qa, Moto/Tecno): 13 pages 744 pass / 0 fail (Moto and Tecno), x500 105.0 fps on the Moto / 59.6 fps on the Tecno, tenlux scroll 9/9 good (8.33–8.35 ms, p95 16.7), wiki fast-scroll 6/6 (8.33–8.34, p95 8.47–8.55), izzy install/launch ✓, FATAL/ANR 0; the 0.5.8.1 smoke stays valid.

- Known limitations: QA 0.5.9 (q4-qa, Moto/Tecno): 13 pages 744 pass / 0 fail (Moto and Tecno), x500 105.0 fps on the Moto / 59.6 fps on the Tecno, tenlux scroll 9/9 good (8.33–8.35 ms, p95 16.7), wiki fast-scroll 6/6 (8.33–8.34, p95 8.47–8.55), izzy install/launch ✓, FATAL/ANR 0. No performance changes in 0.5.9: the 0.5.8.1 smoke (tenlux ~58–60 fps, wiki en ~50–103 fps, x500 ~102–103 fps, FATAL/ANR 0) stays the reference. Known issues unchanged: Moto 120 Hz race on fast scroll (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower; tiled/replay pre-existing; the Q1 ≤35–40 target is not met; p4 2/5 — 85–86. 0.5.6 UX caveats remain; A3H — write-only rgba8unorm 2D only; Q4 V2 — one static cold CallSlowPath.Call remains; DNS-UX — heuristic. Not in 0.5.9: the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A.
- APK: `limes-0.5.9-arm64.apk` — 95,651,027 bytes (95.7 MB), versionCode 57, versionName 0.5.9, SHA-256 `1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20`; izzy `limes-0.5.9-izzy-arm64.apk` — 95,650,523 bytes (95.7 MB), versionCode 1049, versionName 0.5.9-izzy, SHA-256 `453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33` (no built-in updater, updates via F-Droid); standard + izzy; same TenLux certificate; installs over 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 (vc53/1045) and 0.5.6 (vc46) with data kept.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.9 (versionCode 57, izzyVersionCode 1049); the manifest is stable (no prerelease/plannedStable fields).
- Built from `feat/059-security-picks` @ `88d40078ff45`: 0.5.8.1 `5ba3b4cf6d1` + #19920 `d90fa31f3c6c` + #20378 `0a57ea0c1280` + test-versionName `f6bcc94c40f5` + release bump `88d40078ff45` (vc57/0.5.9, izzy vc1049/0.5.9-izzy); signed with the TenLux release key; JIT ON.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.9 patch series are not yet published here.

## 0.5.8.1 — 2026-12-28

Русская версия: [docs/release-notes-0.5.8.1-ru.md](docs/release-notes-0.5.8.1-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.8.1 — hotfix release (28 December 2026): 0.5.8 plus `HYBRID_MAX_REJECTED_RUNS 24 → 0` (`Services/Compositor/Rust/src/presenting/mod.rs`): hybrid (quad-plan) is used only for plans without rejected runs; rejected>0 → oldpath (tiled replay), as with threshold 0. **New in 0.5.8.1:** A/B (Moto): wiki en Main_Page 30.6 → 50.8 fps, tenlux 32.2 → 58.0 fps; x500 (~102 fps), habr, wiki ru “Россия” and Tecno 60 Hz unchanged; candidate2 smoke: tenlux 59.9 fps, local wiki copy 107.6 fps, FATAL 0. **Two builds: standard (vc56 / 0.5.8.1) and izzy (vc1048 / 0.5.8.1-izzy, without the built-in updater, updates via F-Droid).** **The 0.5.8 content stays:** landscape fix (auto-FIFO in landscape + swapchain recreate), “Минимал” scrollbar style, W2b fling decay, DNS auto-retry, address-bar auto-hide (6 s), B3.1/B3.4a/B3.5, rv2off G57 gate, inline-clip-local, scroll-shift/dirty opt-in, upstream 2026.53 (6 picks), present-auto, DNS curtain, close-all, new-tab, Q1 47.0 → 42.2 ms, int32 p4 75.3/74.8 ms, the 0.5.6 pre-release (UX package, WebGPU A3 hardening, Q4 V2, DNS-UX), the 0.5.5 base. **QA:** 0.5.8/cand15 — x500 median 105.1 (3/3 ≥104), scroll 6/9 good (8.34–8.38), 0 FATAL/ANR; final 0.5.8 smoke OK; 0.5.8.1 — A/B f0 vs f24 and candidate2 smoke (FATAL 0); final 0.5.8.1 smoke after the build. **Known issues:** Moto 120 Hz fast-scroll race (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met. **Not in 0.5.8.1:** the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; the BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A. Unofficial build based on the Ladybird engine; not affiliated with the Ladybird Browser Initiative.

- **0.5.8.1 — hotfix: hybrid (quad-plan) only for plans without rejected runs (`HYBRID_MAX_REJECTED_RUNS 24 → 0`).** In `Services/Compositor/Rust/src/presenting/mod.rs` the rejected-runs threshold is lowered from 24 to 0: if a frame has rejected runs — the frame goes oldpath (tiled replay), as with threshold 0; plans with rejected==0 behave as in 0.5.8. **Effect (Moto, A/B f0 vs f24):** wiki en Main_Page **30.6 → 50.8 fps**, tenlux **32.2 → 58.0 fps**; x500 (~102 fps), habr, wiki ru “Россия” — unchanged; Tecno 60 Hz — no difference (rv2off, hybrid not used; wiki 56.2 vs 57.7, tenlux 51.6 vs 52.5, FATAL 0). candidate2 smoke (Moto): tenlux 59.9 fps, local wiki copy 107.6 fps, FATAL 0. **Scope = 0.5.8** (landscape fix, “Минимал”, W2b, DNS auto-retry, address-bar auto-hide 6 s, B3.1/B3.4a/B3.5, rv2off, inline-clip-local, scroll-shift/dirty opt-in, upstream 2026.53, present-auto, DNS curtain, close-all, new-tab, Q1, int32). standard vc**56** (`limes-0.5.8.1-arm64.apk`) + izzy vc**1048** (`limes-0.5.8.1-izzy-arm64.apk`, no updater); installs over 0.5.8 (vc55/1047), 0.5.7 and 0.5.6.

- Known limitations: 0.5.8/cand15 (Moto): x500 median 105.1 (3/3 ≥104), scroll tenlux 6/9 good (8.34–8.38; 2 slow + 1 mid — the Moto bimodal state), 0 FATAL/ANR; final 0.5.8 smoke OK (FATAL=0); Tecno: landscape vc55 and “Минимал” confirmed. 0.5.8.1: A/B f0 vs f24 (wiki en 30.6 → 50.8 fps, tenlux 32.2 → 58.0 fps; x500/habr/ru-wiki/Tecno unchanged); candidate2 smoke: tenlux 59.9 fps, local wiki copy 107.6 fps, FATAL 0; final 0.5.8.1 smoke after the build. Known issues: Moto 120 Hz race on fast scroll (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met; p4 2/5 — 85–86. 0.5.6 UX caveats remain; A3H — write-only rgba8unorm 2D only; Q4 V2 — one static cold CallSlowPath.Call remains; DNS-UX — heuristic. Not in 0.5.8.1: the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A. Moto G60s + Tecno KL7; no Chrome comparison; unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.
- APK: `limes-0.5.8.1-arm64.apk` — 95,648,527 bytes (95.6 MB), versionCode 56, versionName 0.5.8.1, SHA-256 `54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766`; izzy `limes-0.5.8.1-izzy-arm64.apk` — 95,648,023 bytes (95.6 MB), versionCode 1048, versionName 0.5.8.1-izzy, SHA-256 `9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927` (no built-in updater, updates via F-Droid); **standard + izzy**; same TenLux certificate; installs over 0.5.8 (vc55/1047), 0.5.7 (vc53/1045) and 0.5.6 (vc46) with data kept.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.8.1 (versionCode 56, izzyVersionCode 1048); the manifest is stable (no prerelease/plannedStable fields).
- Built from `release/0.5.8.1` @ `5ba3b4cf6d1c7cac9555e1b7c9f35e54d91a0863` (FINAL_COMMIT 5ba3b4cf6d1c7cac9555e1b7c9f35e54d91a0863; = 0.5.8 FINAL `3d93b1bb434` + `d65c3c76cbd` (feat/059-hybrid-off: HYBRID_MAX_REJECTED_RUNS 24→0) + version bump vc56/0.5.8.1); signed with the TenLux release key; JIT ON.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.8.1 patch series are not yet published here.

## 0.5.8 — 2026-12-28

Русская версия: [docs/release-notes-0.5.8-ru.md](docs/release-notes-0.5.8-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.8 — stable release (28 December 2026): 0.5.7 plus the landscape fix, the third scrollbar style “Минимал”, W2b fling decay, DNS auto-retry, the 6 s address-bar auto-hide and B3 reliability (B3.1 Mutex, B3.4a flush, B3.5 AHB stride/clear). **Two builds: standard (vc55, built-in updater) and izzy (vc1047 / 0.5.8-izzy, without the built-in updater, updates via F-Droid).** **New in 0.5.8:** landscape fixed — in landscape presentMode = VK_PRESENT_MODE_FIFO_KHR (presentMode=2, images=10) instead of the vendor shared-continuous (1000111001, images=1); portrait stays vendor; plus a swapchain recreate on mismatch/SUBOPTIMAL; “Минимал” (12 px pill-thumb, 2 px groove + 1 px highlight inside the thumb, no long track line; the setting cycles System → Classic → Minimal → System; Classic untouched); W2b fling decay wall-time 120; DNS auto-retry (up to 3 reloads 1.5/4/8 s before the stub); address-bar auto-hide after 6 s idle; B3.1 recursive_mutex in DisplayListRasterCache, B3.4a flush_batched_blits, B3.5 AHB stride/clear scaled. **The 0.5.7 base stays:** rv2off G57 gate, inline-clip-local, scroll-shift/dirty opt-in, upstream 2026.53 (6 picks), present-auto, DNS curtain (≈150 dp; probe 60/5/1.5 s), close-all, new-tab, Q1 47.0 → 42.2 ms, int32 p4 75.3/74.8 ms, the 0.5.6 pre-release (UX package, WebGPU A3 hardening, Q4 V2, DNS-UX), the 0.5.5 base. **QA:** cand15 (Moto): x500 median 105.1 (3/3 ≥104; 104.8–105.1), fence clean; scroll tenlux 6/9 good (8.34–8.38; 2 slow + 1 mid — the Moto bimodal state), 0 FATAL/ANR; final smoke std/izzy OK (wiki 213→216.9, auto-hide→reveal, izzy tenlux 32.9, landscape OK), FATAL=0; Tecno: landscape vc55 confirmed by the owner, “Минимал” pixel-checked (cand9). **Known issues:** Moto 120 Hz fast-scroll race (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met. **Not in 0.5.8:** the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; B3.2/B3.3/B3.4b/6A. Unofficial build based on the Ladybird engine; not affiliated with the Ladybird Browser Initiative.

- **0.5.8 — stable release: 0.5.7 + landscape, “Минимал”, W2b, DNS auto-retry, address-bar auto-hide (6 s) and B3 reliability.** Two builds: **standard** (`limes-0.5.8-arm64.apk`, versionCode **55**, `0.5.8`, built-in updater) and **izzy** (`limes-0.5.8-izzy-arm64.apk`, versionCode **1047**, `0.5.8-izzy`, no built-in updater, updates via F-Droid); the same code, TenLux.
- **Landscape fixed: auto-FIFO in landscape + swapchain recreate.** Cause: on the Tecno/Mali-G57 presentMode auto = vendor SHARED_CONTINUOUS_REFRESH (`1000111001`, images=1) — after rotation (2328×1008) the screen showed only the first frame. Fix: in landscape `presentMode = VK_PRESENT_MODE_FIFO_KHR` (presentMode=2, images=10), portrait as before (vendor `1000111001`, images=1); plus a swapchain recreate on window/extent mismatch and after `VK_SUBOPTIMAL_KHR`. Confirmed by the owner on the Tecno (vc55, no flags); rotation cycles are stable; the Moto is FIFO.
- **A third scrollbar style “Минимал” (Minimal).** The 12 px pill-thumb carries a 2 px groove and a 1 px highlight inside it, centred (inset 12 px from the thumb ends); there is no long track line across the gutter; the “Scrollbar style” setting cycles System → Classic → Minimal → System (live, no restart); Classic untouched; the palette follows the site background (dark/light), CSS `scrollbar-color` is respected; the horizontal variant is symmetric. Pixel-checked on the Moto and the Tecno; 0 FATAL.
- **W2b: fling decay — wall-time constant 120.** It does not depend on the bouncing `displayRefreshRate` (60↔120 on the Tecno): at 120 Hz as before, at 60 Hz the fling is longer. `QUADPLAN-EXIT`/`RT-DIAG` diagnostics — only under `gpu-diag.flag`.
- **DNS auto-retry + address-bar auto-hide (6 s).** On `SECURE_DNS_DOWN` — up to 3 auto-reloads (1.5/4/8 s) before the stub; the curtain is deferred; probe-ok on the stub → auto-reload; `CONNECT_FAILED` also probes; reset on page-loaded/pause/“Retry”. Address bar: 6 s idle → slides away; returns on a page tap or scroll-up; never hides on focus in URL/IME/tray/menu/popup/start page/loading/fullscreen.
- **B3 reliability.** B3.1 — `recursive_mutex` in `DisplayListRasterCache` (21 methods); B3.4a — `flush_batched_blits()` in `SkiaPainter::push_direct_alpha`; B3.5 — AHB stride via `AHardwareBuffer_lockAndGetInfo` in `copy_into_bitmap` (+fallback) and `c->clear(SK_ColorBLACK)` before scale for the reused scaled surface. Not in: B3.2 (reverted), B3.3, B3.4b, 6A.
- **The 0.5.7 base — unchanged:** rv2off G57 gate, inline-clip-local, scroll-shift/dirty opt-in, upstream 2026.53 (6 picks), present-auto, DNS curtain (≈150 dp; probe 60/5/1.5 s), close-all, new-tab, Q1 47.0 → 42.2 ms, int32 p4 75.3/74.8 ms, the 0.5.6 pre-release (UX package, WebGPU A3 hardening, Q4 V2, DNS-UX), the 0.5.5 base.
- **QA 0.5.8.** cand15 (Moto, vc55): x500 median **105.1** (3/3 ≥104; 104.8–105.1), fence clean; scroll tenlux **6/9 good** (8.34–8.38; 2 slow + 1 mid — the Moto bimodal state), 0 FATAL/ANR (`QA-058-CAND15.md`). Final smoke: std — wiki load 213 → 2 flings 216.9, auto-hide idle → reveal on page tap; izzy — launch OK, tenlux 32.9; landscape OK; **FATAL=0**. Tecno: landscape vc55 confirmed by the owner; “Минимал” pixel-checked (cand9, 0 FATAL).
- **Known issues 0.5.8.** Moto G60s — a race/corruption on fast scroll at 120 Hz (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps is lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met; p4 2/5 — 85–86. Not included: the 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; B3.2/B3.3/B3.4b/6A.
- **Upgrade.** Both builds install over 0.5.7 (vc53/1045) and 0.5.6 (vc46) with data kept; the same TenLux certificate (`340eca92…`) and package `tech.tenlux.ladybird`; arm64, Android 11+ (minSdk 30, targetSdk 35); JIT ON. standard — {APK_SIZE} bytes `{APK_SHA}`; izzy — {IZZY_SIZE} bytes `{IZZY_SHA}`. Unofficial build based on the Ladybird engine; not affiliated with the Ladybird Browser Initiative.

- Known limitations: QA — cand15 (Moto): x500 median 105.1 (3/3 ≥104; 104.8–105.1), fence clean; scroll tenlux 6/9 good (8.34–8.38; 2 slow + 1 mid — the Moto bimodal state), 0 FATAL/ANR; final smoke std/izzy OK (wiki 213→216.9, auto-hide→reveal, izzy tenlux 32.9, landscape OK), FATAL=0; Tecno — landscape vc55 confirmed by the owner, “Минимал” pixel-checked (cand9, 0 FATAL). Known issues: Moto 120 Hz race on fast scroll (60 Hz workaround; 120 Hz on G76); a slight “wobbling” on the Tecno (minor); landscape fps lower (not optimised); tiled/replay pre-existing; the Q1 ≤35–40 target is not met; p4 2/5 — 85–86. 0.5.6 UX caveats remain (previews only for the active tab; orphan group meta; a VIEW intent resets the session; crash-report ApplicationExitInfo without a crashlog / a real GitHub issue send / an AMOLED report screen not tested; safe mode on the Tecno not reproduced); A3H — write-only rgba8unorm 2D only; Q4 V2 — one static cold CallSlowPath.Call remains; DNS-UX — heuristic. Not in 0.5.8: the Moto 120 Hz fix, Q2 sort, extras, 03fb, dbd, ASurface, the full JIT wave; B3.2/B3.3/B3.4b/6A. Moto G60s + Tecno KL7; no Chrome comparison; unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.
- APK: `limes-0.5.8-arm64.apk` — 95,648,307 bytes (95.6 MB), versionCode 55, versionName 0.5.8, SHA-256 `5afe4496890ca7701e7b6350a62ee82ba83b67b9080939a761464810564f918f`; izzy `limes-0.5.8-izzy-arm64.apk` — 95,647,807 bytes (95.6 MB), versionCode 1047, versionName 0.5.8-izzy, SHA-256 `175d00bd397ee6eabe95f858bd17e753269989ecc122604be3fde8812b8631aa` (no built-in updater, updates via F-Droid); **standard + izzy**; same TenLux certificate; installs over 0.5.7 (vc53/1045) and 0.5.6 (vc46) with data kept.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.8 (versionCode 55, izzyVersionCode 1047); the manifest is stable (no prerelease/plannedStable fields).
- Built from `feat/058-final-integration` @ `3d93b1bb434814db66085440b8b3e9e7ec4d1b47` (FINAL_COMMIT 3d93b1bb434814db66085440b8b3e9e7ec4d1b47; candidate16 `c645e0cf104` = same code; base 0.5.7 release `6b348ef91a9` + landscape `f1b1c92e358`/`525760ba416`; «Минимал» `49005c8fa69`; W2b `3f1bde8c9e6`; DNS auto-retry `35bbe306fc3`; autohide `ce5a57e07b6`; B3.1 `50c3e0c69fa`; B3.4a `88d9d7131c0`; B3.5 `d7fc18e42b5`); signed with the TenLux release key; JIT ON.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.8 patch series are not yet published here.

## 0.5.7 — 2026-12-28

Русская версия: [docs/release-notes-0.5.7-ru.md](docs/release-notes-0.5.7-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.7 — stable release (28 December 2026), the first stable release after 0.5.6; the early 0.5.7 draft content is fully included, plus the 0.5.8/candidate-6 work. **Two builds: standard (vc53, built-in updater) and izzy (vc1045 / 0.5.7-izzy, without the built-in updater, updates via F-Droid).** **New in this release:** the rv2off G57 gate (Mali-G57 → old replay; Moto/Adreno → rv2 ON), the inline-clip fix (Tecno wiki fast-scroll: frames 3–18 clean, 0 FATAL), a groove scrollbar (Classic, no chevrons), scroll-shift E2 and dirty-quad/multi-rect as opt-in only. **Also inside:** the 0.5.7 draft content — upstream 2026.53 (6 picks), present-auto, the DNS curtain with an adaptive probe, “Close all tabs” with confirmation, “New tab” at card height, Q1 getComputedStyle (47.0 → 42.2 ms) and the int32 fast path (p4 75.3 / 74.8 ms) — plus the 0.5.6 pre-release UX package, WebGPU A3 hardening, Q4 V2 caller-slot, honest DNS-UX and the 0.5.5 base. **QA candidate-6:** Moto — x500 median 105.0 (4/5 ≥104; 103.3–106.2), scroll 9/9 good (8.34–8.42), fence clean, 0 FATAL/ANR (QA-058-CAND6.md); Tecno — wiki fast-scroll clean (frames 3–18, 0 FATAL; CANDIDATE-6-VERIFY.md); a known 120 Hz issue on fast scroll (60 Hz is clean); 0 crashes (CANDIDATE-6.md). Q1 42.2 / p4 75.3–74.8 come from the early vc53-i32-q1 candidate. **Known issues:** Moto 120 Hz fast-scroll issue (workaround — 60 Hz); Tecno landscape frozen/black frame until back to portrait (the fix is planned for the next release); the tiled/replay path issue is pre-existing; a slight “wobbling” on the Tecno (minor). **Not in 0.5.7:** the Moto 120 Hz fix, the Tecno landscape fix, Q2 sort, extras, 03fb, dbd, ASurface, DNS-auto-retry. Unofficial build based on the Ladybird engine; not affiliated with the Ladybird Browser Initiative.

- **0.5.7 — the first stable release after 0.5.6.** It includes the early 0.5.7 draft content (upstream 2026.53, present-auto, DNS curtain, close-all, new-tab, Q1, int32/p4) and new work: the rv2off G57 gate, the groove scrollbar, the inline-clip fix, scroll-shift/dirty opt-in. Two builds: **standard** (`limes-0.5.7-arm64.apk`, versionCode **53**, built-in updater) and **izzy** (`limes-0.5.7-izzy-arm64.apk`, versionCode **1045**, `0.5.7-izzy`, no built-in updater, updates via F-Droid); same code, TenLux.
- **rv2off G57 gate.** The UI process writes the GL renderer to `gpu-renderer.txt`; Rust `renderer_v2_enabled()`: **Mali-G57 (Tecno) → renderer v2 OFF (old replay)**; Mali-G76 (Moto), Adreno, unknown → **ON**. Overrides: `renderer-v2-on.flag` / `renderer-v2-off.flag`; `rv2-gate.txt` — observable state. Error/empty → rv2 ON, as before. Tecno window: rv2off real full **9.56 ms / 58.1 fps** (release), main 12–17 ms, wiki 6.3–9.5 ms; 0 crashes.
- **inline-clip fix (candidate-6): wiki fast-scroll clean on the Tecno.** In `replay_records` the inline-clip bounds (device pixels) are mapped into the current canvas matrix: `local = inverse(canvas.matrix().extract_2d_affine()).map_rect(device_bounds)`; for Path — local bbox, the painter clips by path bytes. Clips stay active (the fix does not disable clips). Tecno KL7: `tecno-cand6.mp4` frames 3–18 **CLEAN** (text with no stripes/blocks/repeats; mean 209→233, dark 0.04), **0 FATAL**. A permanent fix, no flag; no experimental `tile-*`/`glyph-*`/`nocc-*` in candidate-6.
- **groove scrollbar (Classic).** Classic style with a groove, **no chevrons**; System/Classic + always-show; `scrollbarStyle`/`alwaysShowScrollbars` in `Settings.json`. Custom scrollbar 1b with arrows is not taken (touch arrows were not confirmed).
- **scroll-shift E2 — opt-in.** E2 scroll-shift v2 (snapshot prev store, band shift, reverse, fallback) + E2-opt v3 (sub-pixel → zero-shift fast path); `scroll-shift.flag` (maxDelta 420/800) and `shift-zero.flag` — by flag only; **shift OFF by default on every GPU** (candidate-5). Tecno window, shift-opt: 8.94–9.00 ms / 59.1 fps.
- **dirty-dom b7 + multi-rect — opt-in.** `dirty-quad.flag` → partial quad-plan (dirty A), default OFF. Multi-rect: 2 rect — 10.03% vs 58.3% over 2 frames. On G57 the quad plan is rarely applicable (`not-quadplan`/old replay); dirty A on G57 only with `renderer-v2-on.flag`. Moto smoke: dirty on — partial 294–295, default — partial 0, rv2 ON; 0 crashes.
- **0.5.7 draft: upstream 2026.53 — 6 picks.** i64 control words; resolve repeated conditions; 1-char ASCII strings; property cache test-once (partial); force-dark hover crash-fix; typed-array sort without a comparator. Test262 JIT **53,530 / 579 / 2 / 0**, per-file diff **0**; 13 pages — fail 0; r35/r41 24/23; A3H 22/22; 0 crashes.
- **0.5.7 draft: present-auto and x500.** shared-continuous `1000111001` only on Mali-G57 (Tecno): scroll_probe **16.77–16.93 ms** (≈60 fps); Moto (Mali-G76 MC4), Adreno and others → **FIFO**; MAILBOX rejected. x500 on the Moto: median **105.0** (4/5 ≥104; 103.3–106.2), scroll_probe 9/9 good (8.34–8.42), 0 FATAL/ANR (`QA-058-CAND6.md`); the 120 Hz issue is known (see below).
- **0.5.7 draft: the DNS curtain and the adaptive probe.** A compact top E-flared “Secure DNS unavailable” curtain (≈150 dp; Moto bottom ≈428–461 px of 2460, Tecno ≈409 px of 2436), Retry / Settings buttons (44 dp). Probe: **60 s** when healthy (first after 5 s), **5 s** when streak>0/curtain shown, an out-of-band probe **1.5 s** after a network callback, background thread priority. 0 false positives, 0 crashes.
- **0.5.7 draft: close-all, new-tab, Q1, int32.** “Close all tabs” with confirmation (RU/EN plurals; Cancel keeps the tabs, confirm leaves the start tab; Incognito counts private tabs); “New tab” at card height (Moto 403/403 → tile 404); Q1 getComputedStyle **47.0 → 42.2 ms** (−10%, median 42.2; the ≤35–40 target is **not met**); int32 fast path: p4 **75.3 / 74.8 ms** (median 75.4 on vc53-i32; 2/5 — 85–86; the ≤80 target in a typical run ✓; Test262 diff 0).
- **Inside: the 0.5.6 pre-release and the 0.5.5 base.** UX package: one-handed menu (bottom panel, **4×5 = 20 tiles**, a single X), Chrome-like tabs (switcher, previews, 3 segments, groups, search, pinned, Incognito, Recently closed), smooth scrolling (raster 0.75 → full-res; toggle ON by default), the top E-flared PTR curtain, animations with reduce motion, the tray (4 slots + Settings), crash report and GPU-less safe mode. WebGPU A3 hardening (write-only rgba8unorm 2D, indirect dispatch, shared memory, 11 negatives), Q4 V2 caller-slot (Call:0 hot), DNS-UX (`DOMAIN_BLOCKED`/`RESOLVE_BLOCKED`/`SECURE_DNS_DOWN`/`AMBIGUOUS`). 0.5.5: Secure DNS AdGuard/HaGeZi, auto-hide scrollbar, DoH IPv4-first, A4-pool/depth, per-site zoom.
- **Upgrade, QA and known limitations.** Standard APK `limes-0.5.7-arm64.apk` — {APK_SIZE} bytes, versionCode **53**, versionName `0.5.7`, SHA-256 `{APK_SHA}`; **izzy** `limes-0.5.7-izzy-arm64.apk` — {IZZY_SIZE} bytes, versionCode **1045**, versionName `0.5.7-izzy`, SHA-256 `{IZZY_SHA}` (no built-in updater, updates via F-Droid); TenLux `340eca92…`; arm64, Android 11+ (minSdk 30, targetSdk 35); JIT ON. Both builds install over 0.5.6 (vc46) and the 0.5.7 drafts (vc49/50/51/52/53) with data kept. **QA candidate-6:** Tecno — wiki fast-scroll clean (frames 3–18, 0 FATAL; `CANDIDATE-6-VERIFY.md`); Moto — x500 median **105.0** (4/5 ≥104), scroll 9/9 good (8.34–8.42), 0 FATAL/ANR (`QA-058-CAND6.md`), a known **120 Hz issue** on fast scroll, **60 Hz is clean**; 0 crashes (`CANDIDATE-6.md`). **Known issues:** Moto 120 Hz race (workaround — 60 Hz); Tecno landscape — a frozen/black frame until back to portrait (separate follow-up); tiled/replay — pre-existing. **Not included:** the 120 Hz fix, the landscape fix, Q2 sort, extras, 03fb, dbd, ASurface, DNS-auto-retry. Unofficial build based on the Ladybird engine; not affiliated with the Ladybird Browser Initiative.

- Known limitations: QA-058-CAND6.md (Moto): x500 median 105.0 (4/5 ≥104), scroll 9/9 good (8.34–8.42), 0 FATAL/ANR; Tecno — wiki fast-scroll clean (frames 3–18, 0 FATAL); a known 120 Hz issue on fast scroll (60 Hz clean; workaround `settings put system peak_refresh_rate 60` / `min_refresh_rate 60`, then restore 120/120); Q1 42.2 / p4 75.3–74.8 from vc53-i32-q1; Tecno landscape frozen/black frame until back to portrait (separate follow-up; fix planned for the next release); tiled/replay pre-existing; slight “wobbling” on the Tecno (minor); 0.5.6 UX caveats remain (previews only for the active tab; orphan group meta; a VIEW intent resets the session; first-exposure 25–50 ms on the Moto remains; crash-report ApplicationExitInfo without a crashlog / real GitHub issue send / AMOLED report screen not tested; safe mode on the Tecno not reproduced); A3H — write-only rgba8unorm 2D only; Q4 V2 — one static cold CallSlowPath.Call remains; DNS-UX — heuristic. Not in 0.5.7: izzy (std-only), the Moto 120 Hz fix, the Tecno landscape fix, Q2 sort, extras, 03fb, dbd, ASurface, DNS-auto-retry. Moto G60s + Tecno KL7; no Chrome comparison; unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.
- APK: `limes-0.5.7-arm64.apk` — 95,635,039 bytes (95.6 MB), versionCode 53, versionName 0.5.7, SHA-256 `a1f251c4c43ae67ba3b98577d2a3c5ef6e5da445e3289a32d58311b5b7168c27`; izzy `limes-0.5.7-izzy-arm64.apk` — 95,634,543 bytes (95.6 MB), versionCode 1045, versionName 0.5.7-izzy, SHA-256 `c74d569fe3e603ad6e72ae38aae8531955b4e28c32af8d0aee3906894242c9bd` (no built-in updater, updates via F-Droid); **standard + izzy**; same TenLux certificate; both install over 0.5.6 (vc46) and the 0.5.7 drafts with data kept.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.7 (versionCode 53); the manifest is stable (no prerelease/plannedStable fields) and carries izzy (versionCode 1045).
- Built from `feat/058-candidate-6` @ `6b348ef91a9` (release-APK commit with versionName 0.5.7 / vc53; code = candidate-6 015624cbd6c + versionName; = candidate-5 cc9df74033e + inline-clip-local; the early 0.5.7 draft code 737ae94214e is included); signed with the TenLux release key; JIT ON.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.7 patch series are not yet published here.

## 0.5.6 — 2026-12-27

Русская версия: [docs/release-notes-0.5.6-ru.md](docs/release-notes-0.5.6-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.6 UX pre-release — built on 0.5.5, 27 December 2026. **This is a pre-release for testing, not a stable release:** it carries the whole UX package (the same code as the 0.5.7-ux candidate, vc54), and **0.5.7 stable is planned after the owner's tests**; no 0.5.7 release exists yet. **UX package:** one-handed menu (compact bottom panel, 5-column tile grid, single X, tabs closed in the switcher); Chrome-like tabs (full-screen switcher with cards/previews, three segments Tabs · Groups · Incognito, coloured groups, search, pinned, Recently closed, Close all); smooth scrolling (raster 0.75 during scroll → full-res settle; Settings → Appearance toggle “Smooth scrolling”, on by default); top E-flared pull-to-refresh curtain; animations (Settings, History, new tab, tab switching, switcher; system reduce motion respected); tray (bottom E-flared panel, 4 configurable slots + Settings, action palette, drag; dark/light/AMOLED); crash reports & safe mode (post-crash screen with redacted report, Share / Report on GitHub; after two crashes in a row — offer CPU rendering; exit via the Hardware acceleration toggle). **From 0.5.6:** WebGPU A3 hardening (write-only rgba8unorm 2D storage textures, indirect dispatch, workgroup shared memory, 11 validation negatives; PASS 22/22 ×2, probe 15/15, regression 8/8 · 14/14 · 4/4), Q4 V2 caller-slot (hot Call:0, cold generic CallSlowPath; Test262 53,530 / 579 / 2 / 0, diff 0; r35 −12.6%, r41 −7.1% host; device r35 24 / r41 23 compiled; stress 25/25; 13 pages), DNS-UX (“Site did not open” / “Domain blocked or does not exist” instead of “Secure DNS unavailable”; a real DoH failure keeps the 3-button stub; a11y icon follows the heading). Base 0.5.5 (Secure DNS AdGuard/HaGeZi, auto-hide scrollbar, DoH IPv4-first, A4-pool/depth, per-site zoom) is inside. **QA:** the UX candidate (vc54) — GO (QA-0.5.7-UX-FINAL; 0 unplanned crashes/ANR); old RC 0.5.6 — QA-056 GO; same UX code. A separate QA of the final pre-release APK vc46/izzy1042 is covered by 0.5.6-PRE-REBUILD.md/QA notes as available. Moto G60s only; the Tecno was not tested for these UX features. 0 crashes on the Moto runs; honest caveats are in the limitations and notes.

- **WebGPU A3 hardening: storage textures (write-only rgba8unorm 2D).** WGSL — `texture_storage_2d<rgba8unorm, write>` + `textureStore`; JS — `GPUStorageTextureBindingLayout` (`access: 'write-only'`, `format: 'rgba8unorm'`, `viewDimension: '2d'`), `GPUTextureDescriptor.usage` now takes raw bits (`usage: 0` = legacy). Readback — `copyTextureToBuffer` → `mapAsync`: a 64×32 texture (2048 texels) — `mismatches 0`, repeat 0; the independent QA probe 128×8 + 64×16 (4096 texels) — 0. Caveat: write-only rgba8unorm 2D only — no read-only/read-write, `r32*`, `textureLoad`, array/cube/mip.
- **A3 hardening: indirect dispatch.** `dispatchWorkgroupsIndirect(buffer, offset)` — counts (x,y,z) from a GPU buffer at the offset. On the page: N=2048, `args@0=[4,1,1]` → filled **1024**, `args@4=[8,1,1]` → **2048** (mismatches 0, after negatives 0). Independent probe: N=3072, `args@0=[3,1,1]` → **768**, `args@12=[12,1,1]` → **3072** (old counts @0 not used — offset respected), 0 mismatches. Caveat: counts for GPU-generated args (CPU shadow unknown) are not validated.
- **A3 hardening: workgroup shared memory.** `var<workgroup>` + `workgroupBarrier`; reduction — `out=[1667584,0,0,0] == expected 1667584`, repeat 1667584; 4 groups, WG 256, shared 1024 B, 9 barriers. Caveat: shared is a demo, without negatives.
- **A3 hardening: validation in the error scope.** 11 negative flags: a texture without `STORAGE_BINDING` (8) → `usage 0x6 does not include GPUTextureUsage.STORAGE_BINDING (8)`; `access: 'read-write'` → `only write-only, rgba8unorm, 2d`; `format: 'r32float'` → not supported; a buffer without `INDIRECT` (256) → `usage 0xc does not include GPUBufferUsage.INDIRECT (256)`; `indirectOffset 2` → `not a multiple of 4`; offset 16 with size 24 → `exceeds the GPUBuffer size 24`; invalid layout id 0; visibility not COMPUTE (4); entry↔layout mismatch; counts `[70000]`/`[0xFFFFFFFF]` → `exceed maxComputeWorkgroupsPerDimension (65535)` — from the CPU shadow of the INDIRECT buffer. All in the error scope via `record_validation_error`, `uncaptured 0`; after negatives valid readback/dispatch work again.
- **A3 hardening: QA.** The `webgpu-compute-hardening-056.html` page (17→**22** checks): **PASS 22/22 ×2** (run + cold reload), FAIL 0, `uncaptured 0`, **0 crashes**; independent Q3H probe **15/15**; regression: A3 prod **8/8**, MSAA pool **14/14**, depth single **4/4**. 12 files, +615/−26, `libwgpu_poc.a` 51,549,000 → 51,549,416 B. Caveat: no host unit tests of the VM; readback/pixel checks at 100% layer scale.
- **JIT Q4 V2 caller-slot: the hot callback is inlined.** Standalone compilation of a JS builtin builds its callback call from the **caller-slot** (the caller's call-site feedback): branch on the callback value (`BranchTaggedEquals`), on the hot path the callback body is inlined (**Call:0**, no `CallSlowPath`), on any other callback — generic `CallSlowPath` in the same code, with no BadCallTarget exit; the builtin compiles **once** (was 2). Closures — explicit closures gate → generic; a polymorphic caller-site clears the slot; strong `Gc<Executable>` is kept (weak is not safe). A stale slot at tier-up is a known performance limitation (follow-up); multi-slot/shared-code — follow-up.
- **Q4 V2: host gates.** Test262 JIT **53,530 / 579 / 2 skipped / 0 timeout**, per-file diff **0**. r35: blocks **27→24**, builtin compilations **2→1**, BadCallTarget exits **30→0**, discards **3→0**, median **98.8→86.4 ms (−12.6%)**. r41: **26→23**, exits/discards **30/3→0/0**, median **180.0→167.3 ms (−7.1%)**. Honestly: one static cold `CallSlowPath.Call` remains in the standalone (hot — Call:0, cold fallback — Call:1); exits/discards are host-only, not measured on device.
- **Q4 V2: device and stress.** On the Moto: r35 compiled **24** (21 URL + 3 mff) vs 27, r41 **23** (20 URL + 3 mff) vs 26; A/B report-sum **−5…−19%** — noisy/indicative, not a benchmark; stress **25/25** (closures, alternating callbacks, recursion, throw in map/find, proxy etc.); 13 pages — the same counters (133/63/52/48/51/55/57/46/66/17/59/60/37); **0 crashes**. r35/r41 timings are informative and noisy; no full JIT wave p4≤80 in 0.5.6.
- **DNS-UX: four modes instead of one stub.** In the kill-switch branch `LadybirdActivity` reads the engine error page (`DnsFailureSupport.classifyErrorPage`): **`DOMAIN_BLOCKED`** — “Site did not open” (the DNS server answered, but the site could not be reached; usually blocked by the selected DNS AdGuard/HaGeZi or the site server is unavailable; not a Secure DNS failure), **`RESOLVE_BLOCKED`** — “Domain blocked or nonexistent” (the server is reachable but could not resolve the domain), **`SECURE_DNS_DOWN`** — the old “Secure DNS unavailable” with 3 buttons (a real DoH failure), **`AMBIGUOUS`** — neutral “Page did not open”. TLS/certificate → normal error page + toast. Buttons: Retry / Allow system DNS / Secure DNS settings; EN strings.
- **DNS-UX: verification.** **T1** HaGeZi + `top-fwz1.mail.ru` → “Site did not open” (`DOMAIN_BLOCKED`, `root.hagezi.org:443`), Retry → the same screen (the block is not bypassed), Secure DNS settings → the Settings screen; **T2** AdGuard → `DOMAIN_BLOCKED`; **T3** `nonexistent-domain-abc123.invalid` → `RESOLVE_BLOCKED`; **T4** `ya.ru` loads; **T6** direct `yabs.yandex.ru` → `RESOLVE_BLOCKED`; **T5** broken custom DoT `nonexistent.invalid:853` → the old `SECURE_DNS_DOWN`, Retry → it again, Allow system DNS → `dnsFallbackToSystem:true` + restart → `example.com` loaded. EN locale checked (“Site did not open” / “Domain blocked or nonexistent”). Regression: A3H **22/22**, r35 **24** / r41 **23**, stress **25/25**, **0 crashes**; 13 pages were not re-run on the DNS-UX APK.
- **DNS-UX: limitations (honestly).** Classification is heuristic by the text of `.network-message` in the error page — a wording/localisation change → `AMBIGUOUS` (neutral, no false claim). `DOMAIN_BLOCKED` does not distinguish a 0.0.0.0 block from “site server unavailable”; “Secure DNS is working” relies on the DNS answer being received (a rare stale-cache case). `RESOLVE_BLOCKED` relies on an HTTPS/TLS probe (2.5 s; non-standard servers give a false negative → the old “Secure DNS unavailable”). UDP/plain custom DNS → `AMBIGUOUS`; NXDOMAIN (Quad9), the `AMBIGUOUS` branch, TLS/cert and a yabs redirect were not reproduced on device. **LOW a11y (fixed in 0.5.6; QA-056 recheck PASS):** the warning icon's `contentDescription` on the new stubs follows the heading (TalkBack) — `content-desc` = “Site did not open” / “Domain blocked or nonexistent”, the old “Secure DNS unavailable” node is gone from the hierarchy. “Secure DNS settings” opens the general Settings screen at the top — not a blocker.
- **0.5.5 base included; not in 0.5.6.** Secure DNS (AdGuard DNS, HaGeZi Root, search/sections/shields), auto-hide scrollbar + toggle, DoH IPv4-first/timeouts, QA A4-pool 12/16/32 and zoom edges; 0.5.4/0.5.3/0.5.2/0.5.1 — as in the 0.5.5 notes. JS engine: 0.5.5 + Q4 V2; Test262 53,530/579/2/0 diff 0. **Not in 0.5.6:** AdGuard Family/Unfiltered; 50/300 zoom edges not re-run; full-source 0.5.5/0.5.6 not updated (unless it changes by release); 4PDA header, GSC; UX tails/upstream/Q1/Q2/full JIT wave p4≤80 — later. **UX package:** the 0.5.6 pre-release includes the UX package — 8 items below. **Status:** 0.5.6 pre-release / vc46 / izzy 1042 (27 Dec 2026); QA-056 of the old RC (vc46 std + izzy vc1042) — **GO** (q4-qa): A3H 22/22 ×2, Q3H 15/15, r35 24 / r41 23 ×2 (mff 3, CallSlowPath:1), stress 25/25, 13 pages same (fail 0), DNS-UX T1/T2/T3/T5 + EN, content-desc per mode (old node gone), izzy — launch/ya.ru, 0 crashes; TenLux signature, install over 0.5.5 OK. Caveats: the full 0.5.5 edge set was not re-run on vc46 (0.5.5 code unchanged; checked on vc44/vc45); izzy — launch/ya.ru/0 crashes; AMBIGUOUS/TLS and button taps were not re-run separately on vc46. A3H/Q4/DNS-UX QA — GO. **0.5.7 stable** — after the owner's tests; no 0.5.7 release has been created. Unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.
- **UX pre-release: one-handed menu.** “One hand” comes first: a compact bottom sheet, full width, height by content, 22dp top corners; a **4×5 = 20 tile** grid with short labels (New tab, Private, History, Bookmarks, Downloads; Reload, Find, Share, Bookmark, Copy; Paste, Home, Reader, Desktop, Translate; Install, Permissions, Dark theme, Tests, Settings). A **single X** in the header closes the menu; there are no “Close tab” tiles/rows — tabs are closed in the switcher/long-press. The conditional “Forward”/“Zoom” row depends on the page/zoom. Checked: all 20 tiles in RU and EN, exactly one X, no close-tab, 4 rows×5, no scroll; landscape, reduce motion, History sheet. Honestly: **the bottom 2 rows are comfortable, the top 2 are a stretch**; “Zoom” at zoom≠100% (pinch) was not tested; “Reader”/“Dark theme”/“Desktop” are conditional; list scrolling with overflow/large font was not tested.
- **UX pre-release: Chrome-like tabs.** Full-screen switcher: cards with title/URL and previews, three segments (**Tabs · Groups · Incognito**), tab search, pinned tabs, colored groups (create → 8 colors → collapse/rename/move/ungroup/delete), Recently closed, Close all, New tab, Incognito. Checked: switcher from the bar and after scrolling, 3 segments, card/preview, creating group QA9 → color → collapse → rename QA10 → delete (with confirm), Incognito (× closes), Close all → one start page, Recently closed. Honestly: **previews only for the active tab** before visiting/after restart — placeholders; **orphan group meta**; **Close all without confirmation**; **a VIEW intent resets the session** (old behaviour, not a regression); move/pinned/search/“Change color”/“Ungroup”/z-order were closed on QA-5C/candidate vc47 and not re-run on vc54.
- **UX pre-release: smooth scrolling.** While scrolling the frame is rendered at **0.75**, then settles to a crisp full-resolution frame (scale=1): `RASTER-AUTO: frame -> scaled (scale=0.75)` → `frame -> full-res (scale=1)`. Toggle **Settings → Appearance → “Smooth scrolling”**, **ON** by default; ON/OFF applies live without a restart (`scale=750` ↔ `scale=0`), OFF and ON persist across restarts; a tap after scrolling works. Warm frame on the Moto (developer smoke): frame p50 2.18 ms, present p50 1.41 ms, flush 0.77 ms, interval p50 8.79 ms (~114 fps); present p50 1.1–1.2 / p95 1.5–1.6. Honestly: **first-exposure heavy frames of 25–50 ms on the Moto remain** (raster does not cure them); **0.75 mid-scroll is slightly softer**, settled is crisp; experimental flags (adaptive-scale, pipeline-cache, prewarm, scroll-shift, dvfs-hint, raster-scale*) are **OFF**; **the Tecno was not tested**, no 120 Hz promise on the Tecno; perf is a developer smoke, not a benchmark.
- **UX pre-release: top E-flared pull-to-refresh curtain (PTR).** Hidden by default; slides out from under the status bar with the finger; a small pull (below threshold) leaves without a reload; past the threshold — “**Refreshing…**” with a spinner → reload → the curtain leaves; does not trigger away from the top; dark/light/AMOLED themes, EN, landscape, reduce motion; geometry symmetry 99.4%, horizontal top edge. Honestly: long-press/pinch/PiP after the curtain, a manual accent and multi-tab were not tested separately; **the Tecno was not tested**.
- **UX pre-release: animations.** Settings 190/180 ms, History 200/160, new tab 170 (overlay), tab switching 150, switcher 200/180, menu 240/180; with system **reduce motion** — no animations (menu open in 0.25 s; switcher `close (immediate)`); Reader mode does not disappear after a theme/EN change (QA: not a regression). Honestly: “Zoom” at zoom≠100% was not tested; frame-by-frame animations (video of intermediate frames) were not captured; **the Tecno was not tested**.
- **UX pre-release: tray (5b-1).** Bottom E-flared panel with a chevron handle, **4 configurable slots + Settings**, an action palette (“Tray buttons / Tap an action, then a slot…”: New tab, New incognito tab, Back, Forward, Reload…), drag by the handle; dark/light/AMOLED themes; the tray handle is hidden in the menu; after Settings the tray opens again. QA: opens/palette/collapses/after Settings; drag and slot reconfiguration — in 5B1/QA-5B1; on vc54 — a quick recheck.
- **UX pre-release: crash reports and safe mode (5a).** Post-crash screen “Limes stopped last time”: full report (model/versions/ABI/GPU mode/stage; URLs → `<address hidden>`), Share → chooser, Report on GitHub → Chrome login + return_to with prefill, Continue; the report does not pop up again. After **two crashes in a row** — offer “LIMES DID NOT START TWICE IN A ROW” [Start without GPU][Normal start]: Start without GPU → `gpu-compositor-off.flag` + CPU rendering; exit via the Hardware acceleration toggle. Honestly: the **ApplicationExitInfo path without a crashlog** (ANR/:Compositor/crash before install) is implemented but was not reproduced with test flags; **a real GitHub issue was not sent**; **an AMOLED screenshot of the report screen was not captured**; deep scenarios (Share/GitHub/Diagnostics/crash-loop/GPU toggle) were checked on vc50 (QA-5A), on vc54 — a quick recheck; **the Tecno was not tested**.
- **0.5.6 pre-release and the 0.5.7 plan.** 0.5.6 is a **pre-release** (not a stable release), published 27 Dec 2026: vc46 / izzy 1042, versionName 0.5.6, UA 0.5.6, TenLux, JIT ON; the code is `feat/0.5.7-ux-final` @ `8822f49412b` (= the 0.5.7-ux vc54 candidate), **31 commits, 44 files, +5592/−477** on top of RC 0.5.6. QA of the UX candidate vc54 — **GO** (`QA-0.5.7-UX-FINAL`: 0 unplanned crashes/ANR, cross-scenario and rotation OK); QA of the old RC 0.5.6 — GO (QA-056); the same code. **0.5.7 stable** is planned after the owner's tests; no 0.5.7 release has been created. **Pre-release build smoke (Moto):** standard installed over 0.5.5 → vc46/0.5.6, launch/tenlux/bottom-sheet menu/switcher/tray/PTR/5a — OK; izzy vc1042 — launch OK; **0 crashes/ANR** (`0.5.6-PRE-REBUILD.md`). Unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.

- Known limitations: **pre-release for testing, not a stable release; 0.5.7 stable is planned after the owner's tests.** UX: Tecno not tested (raster/5d/5c/5a); first-exposure 25–50 ms remains on the Moto; raster 0.75 mid-scroll is a little softer; pinch “Scale” not tested; crash-report ANR/ExitInfo without crashlog and real GitHub issue submission not exercised; AMOLED report screenshot not captured; “Close all” without confirm; preview active tab only; orphan meta; VIEW intent resets the session; menu lower rows comfortable / upper rows borderline; experimental flags OFF. 0.5.6: A3H — write-only rgba8unorm 2D only, GPU-generated indirect counts outside the shadow not validated, shared demo-only; Q4 V2 — one static cold CallSlowPath.Call remains, exits/discards host-only, stale-slot on tier-up follow-up; DNS-UX — heuristic by error-page text (AMBIGUOUS on wording change), DOMAIN_BLOCKED does not distinguish 0.0.0.0-block from “site server unavailable”, NXDOMAIN/AMBIGUOUS/TLS not reproduced on device. QA: UX candidate vc54 GO (QA-0.5.7-UX-FINAL), old RC 0.5.6 QA-056 GO, same UX code; full 0.5.5 edge set not re-run on vc46 (code unchanged); izzy — launch/ya.ru only. Base 0.5.5 limits remain (AdGuard Family/Unfiltered not included, 50/300 zoom edges not re-run, A4-pool 12/16/32 of cap 32, depth24plus without stencil, Call:1→0 partial, PW-138 pre-existing); x500 noisy (not a ≥103 guarantee); Moto only; PSS/soak not measured; no Chrome comparison; unofficial build on the Ladybird engine; no 0.5.7 release created.
- APK: `limes-0.5.6-arm64.apk` — 95,582,547 bytes (95.6 MB), versionCode 46, versionName 0.5.6, SHA-256 `f55f0b082bb73a05929b0b72881986a92671e01c0bb6c1004ecc06b159210e04`; izzy `limes-0.5.6-izzy-arm64.apk` — 95,582,047 bytes (95.6 MB), versionCode 1042, versionName 0.5.6-izzy, SHA-256 `8f95526478059eff7bfce50d6acde8998a90f11fc59d60d7c8fb42b1f13fcc18`; same TenLux certificate; installs over 0.5.5 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.6 (versionCode 46).
- Built from `release/0.5.6-pre` @ `df99146b5e189bc40d14b67d9883b0587fdc449d` (on top of 0.5.5; the same UX code as the 0.5.7-ux candidate vc54; branch `release/0.5.6-pre`; no 0.5.7 release created); signed with the TenLux release key; JIT ON; pre-release 0.5.6/vc46 (izzy 1042); build/timings — in 0.5.6-PRE-REBUILD.md and release-056/build log.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.6 patch series are not yet published here.

## 0.5.5 — 2026-12-26

Русская версия: [docs/release-notes-0.5.5-ru.md](docs/release-notes-0.5.5-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.5 — built on 0.5.4. **Secure DNS:** two new DoH presets with ad and tracker blocking — **AdGuard DNS** (dns.adguard-dns.com) and **HaGeZi Root** (root.hagezi.org) — with shield icons and a rebuilt sheet (search; sections “No filtering”, “Ad and tracker blocking”, “DNS-over-TLS (port 853)”, “Custom server”; “Off” and a warning); **DoH cold start:** IPv4-first for dual-stack DoH hosts (IPv6-only safe), connect 3→5 s, request 3→9 s, LibDNS cargo test 193 passed, HaGeZi cold starts Wi-Fi 3/3 and LTE (Tecno) 3/3; **Scrollbar:** auto-hide ~1 s after the last scroll/drag/hover activity on Android; Settings → Appearance → “Always show scrollbar” applies immediately and persists (old default migrated once); **QA follow-up:** A4-pool MSAA 4× on 12/16/32 canvases — PASS 17/17 · 21/21 · 37/37, pixel check 12/12 · 16/16 · 32/32; depth24plus+MSAA on 4 canvases — PASS 7/7, pixel check 16/16; per-site zoom edges (per-tab, error page/new tab → 100%, persist, EN/light); 0 crashes. **QA-055b:** RC smoke of standard vc45 (over doh vc44: settings kept, ya.ru loaded, scrollbar OFF/ON/OFF live, 0 crashes) and izzy vc1041 (ya.ru OK, settings kept, 0 crashes) passed; full QA-055 ran on the DoH candidate c2c4703c… (vc44) — GO with caveats. Test262 not re-run for 0.5.5 — LibJS unchanged; the 0.5.4 result stands: 53,530 / 579 / 2 / 0, per-file diff 0. Moto G60s only (Tecno — DNS LTE checks only). Base 0.5.4 (bookmarks, WebGPU A9/A2/A5/A4/A3, per-site zoom, JIT threshold 100) is inside. Release date 26 December 2026.

- **Secure DNS: new AdGuard DNS and HaGeZi Root (DoH) presets.** Secure DNS gains two presets that block ads and trackers: **AdGuard DNS** (`dns.adguard-dns.com`, DoH) and **HaGeZi Root** (`root.hagezi.org`, DoH); shield icons: AdGuard — a shield with a check, HaGeZi — a shield with H. Old presets, DoT and “Custom server” are preserved.
- **Secure DNS: a menu with search and sections.** The sheet is rebuilt on `LucentDialogs.searchSheet`: “Off”, search by name/address/section, sections **“Unfiltered”** (Cloudflare/Google/Quad9 DoH), **“Block ads and trackers”** (AdGuard DNS, HaGeZi Root), **“DNS-over-TLS (port 853)”**, **“Custom server”**; at the bottom a warning that blocking DNS may break some sites/apps (choose “Unfiltered” or “Off”; HaGeZi is in the EU and may be slower). The choice is saved through the existing `setCustomDoh`/`setCustomDns` → “Restart now”; the subtitle shows the preset name; it survives a restart.
- **DNS check.** On the Moto: AdGuard and HaGeZi can be selected and persist; **`top-fwz1.mail.ru` → 0.0.0.0** under both; regular **`ya.ru` opens**; with Secure DNS off `top-fwz1.mail.ru` opens. Honestly: **AdGuard Family/Unfiltered are not included** (their hosts did not answer directly from our network; no new DoT for them); `example.com` on LTE hung even with system DNS — not a blocking indicator and not part of this check.
- **DoH cold start: IPv4-first and timeouts.** LibDNS (`resolver/mod.rs`) and `RequestServer/Rust/src/dns.rs` got `prefer_ipv4_addresses` — a stable sort, IPv4 first only when both families exist (IPv6-only/IPv4-only unchanged). Applied in `server_address_resolved`/`finish_system_resolution` and the answer callback/local resolver. HTTPS-DoH timeouts: **connect 3→5 s**, **request 3→9 s**; protocol/URI/certificates untouched. The first HaGeZi cold start on Wi-Fi with dead IPv6 no longer goes to IPv6 and no longer falls into “Secure DNS unavailable”.
- **DoH verification.** `cargo test --lib` in `Libraries/LibDNS/Rust` — **193 passed, 0 failed** (including 2 new tests: IPv4-first with both families and IPv6-only unchanged); `cargo check -p requestserver_service --target aarch64-linux-android` — 0 errors; APK built. HaGeZi Root (DoH) cold starts on Wi-Fi after the fix — **3/3** without “Secure DNS unavailable”, `ya.ru` loaded; the **LTE** run is in QA-055. Caveat: timeouts apply to all DoH transfers; IPv6-only networks behave as before.
- **Scrollbar: auto-hide by default on Android.** `always_show_scrollbars` now defaults to `false` on Android (desktop unchanged): the overlay bar appears on scroll/drag/hover and fades ~**1 s** after the last activity; layout does not shift — the bar sits in the right margin over the content (17 px, x=1058..1074). A hidden bar takes no input; a nested scroller and an iframe get their own overlay. A long fling keeps the bar while content moves.
- **Scrollbar: “Always show scrollbar” toggle.** Settings → **Appearance** → “Always show scrollbar”: “Auto-hide after 1 s” ↔ “Always visible”; applies **instantly**, no restart (JNI → `Settings::set_appearance` → `appearance_changed` → compositor), saved in `Settings.json` (`appearance.alwaysShowScrollbars`), survives force-stop. The old persisted default `true` is migrated to `false` once on first launch; DNS keys and other settings are preserved. Checked: OFF — bar visible at +1.0/+2.0 s, 0 by +3.8 s; ON — stays, including after a restart; OFF — auto-hide returns; drag/nested/iframe (nested/iframe per the developer smoke, not independently re-run by QA); 0 crashes.
- **QA follow-up: A4-pool MSAA 4× on 12/16/32 canvases.** In 0.5.4 the pool was tested on 9 canvases; in 0.5.5 — **12: PASS 17/17**, **16: PASS 21/21**, **32: PASS 37/37** (9 — regression 14/14), pixcheck **12/12 · 16/16 · 32/32**; each with its own `M` (`sampleCount: 4`) and its own resolve; `bgraRejected`, `uncaptured 0`. **depth24plus+MSAA** on **4 canvases** — **PASS 7/7** (near over far), pixcheck **16/16**; single depth 4/4, AA 1687. Caveat: 9…32 of the cap 32; depth24plus without stencil; `?samples=2` unsupported (1|4); bgra rejected; MSAA pool/depth — Moto G60s only, demo/pool scope.
- **QA follow-up: per-site zoom edges.** Checked: **per-tab** — two tabs keep different zoom (A 110%, B 120%), the menu shows the tab's own %, after reload each takes the saved zoom for its host; **per-tab on the same site** — an open tab is not changed live (stays 110%), after reload — 130%, a new tab of the same site — 130%; **error page → 100%**, back to A → 130%; **new-tab → 100%**, navigating to A → 130%; **persist** after force-stop/launch (A 130%, B 120%); **EN** (“Zoom in / Zoom out / Reset zoom (100%)”); **light theme** (zoom menu, 140%); the 50/300 edges were not re-run on 0.5.5 (zoom code unchanged; on 0.5.4 — 50/300, disabled, persist, reset); **0 crashes** in QA-055.
- **Known limitations and known issue.** A domain blocked by a DNS preset with kill-switch on shows the stub **“Secure DNS unavailable … :443”** instead of “domain blocked”; “Allow system DNS” switches to system DNS and shows a normal error page, but does not bypass the block (DoH returned 0.0.0.0); LOW/MEDIUM UX, fix in 0.5.6. AdGuard Family/Unfiltered are not included (their hosts did not answer directly from our network; no DoT for them). Custom scrollbars with arrows (1b) are at the end of the backlog, not in 0.5.5. `example.com` on LTE hung even with system DNS — not an indicator, not part of the DNS preset check.
- **0.5.4 base included.** WebGPU A4-pool+depth (9 canvases 14/14 + pixcheck 9/9; depth 4/4, AA 1687), A3 compute prod (in-tree page, `adapter.limits` → GPUSupportedLimits, WG 256, sum 1,578,496, kind→usage gate, 8/8), per-site zoom, 0.5.3 (bookmarks, A9/A2/A5/A4/A3, JIT threshold 100; `Call:1→0` partial), 0.5.2/0.5.1. LibJS did not change; the 0.5.4 Test262 result (53,530/579/2/0, diff 0) still stands, no separate 0.5.5 run is claimed. No separate changes to those parts in 0.5.5.
- **Limitations and status.** x500 in 0.5.4 is noisy (hot 95.2/87.4/103.2; cold 105.8/101.1/104.1; FENCE clean), not a guarantee of ≥103; PW-138 is pre-existing (1 SIGTRAP, 4 repro attempts failed, separate ticket; 0 crashes in 0.5.2–0.5.4). Moto G60s only (LTE DNS — separately, see QA-055); no Chrome comparison; functional limitations of 0.4.5–0.5.4 remain (Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, PWA without push/background sync/WebAPK, TenVault read-only). Unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative. **RC smoke vc45/izzy passed (QA-055b):** standard vc45 installed over doh vc44 — settings (HaGeZi+kill-switch, scrollbar OFF) kept, `ya.ru` loaded, scrollbar OFF/ON/OFF live, 0 crashes; izzy vc1041 — `ya.ru` OK, 0 crashes. The full QA-055 ran on the doh build vc44.

- Known limitations: Secure DNS — AdGuard Family/Unfiltered not included, a domain blocked by a preset under kill-switch shows the “Secure DNS unavailable … :443” stub instead of “domain blocked” (LOW/MEDIUM UX; planned 0.5.6), blocking presets may break some sites/apps; DoH — IPv4-first only for dual-stack hosts, timeouts are not an acceleration; scrollbar — auto-hide is the Android default, custom scrollbars with arrows (1b) on the backlog, nested scroller/iframe developer smoke only; QA follow-up — A4-pool 12/16/32 of cap 32, depth24plus without stencil, `?samples=2` unsupported (1|4), bgra rejected, the 50/300 zoom edges were not re-run on 0.5.5; full QA-055 on the doh candidate vc44 (GO with caveats), QA-055b RC smoke vc45 std + izzy passed; Test262 not re-run (LibJS unchanged; 0.5.4: 53,530/579/2/0, diff 0); x500 noisy (not a guarantee ≥103); base 0.5.4 limits remain (bookmarks, A9 0/256, A2 WRITE emulated in Rust, A5 cap 32, A4 opt-in, A3 offscreen probe, JIT threshold 100 — Call:1→0 partial, updater ×5.6 throttled stand only, PW-138 pre-existing); Moto only (Tecno — DNS LTE checks only), PSS/soak not measured; no Chrome comparison; unofficial build on the Ladybird engine.
- APK: `limes-0.5.5-arm64.apk` — 95,330,055 bytes (95.3 MB), versionCode 45, versionName 0.5.5, SHA-256 `01dd2c6c8ad77f480b9ae759b3c0ac3aecfea71c7d58f31e9e09b93c95e12c5e`; izzy `limes-0.5.5-izzy-arm64.apk` — 95,329,559 bytes (95.3 MB), versionCode 1041, versionName 0.5.5-izzy, SHA-256 `a4d6f664d86161e04c335261693823b06639e1cdafc66aaffd0796e086207b00`; same TenLux certificate; installs over 0.5.4 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.5 (versionCode 45).
- Built from `release/0.5.5` @ `e8747fb868d44909e8fe894e2ee8653c6f3d600a` (on top of 0.5.4); signed standard and izzy builds; QA-055b RC smoke vc45 std + izzy passed (timings — in BUILD-055.md).
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.5 patch series are not yet published here.

## 0.5.4 — 2026-12-26

Русская версия: [docs/release-notes-0.5.4-ru.md](docs/release-notes-0.5.4-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.4 — built on 0.5.3. Three areas: **WebGPU MSAA 4× on multiple canvases** (a per-canvas multisampled pool; 9 MSAA canvases 3×3 — PASS 14/14, pixel check 9/9) and **depth24plus with MSAA 4×** (PASS 4/4, AA 1687); **compute in production** — GPUAdapter.limits → GPUSupportedLimits (Mali: compute 384, WG 384, storage 256 MiB, msaa [1,4,8]), workgroup 256, kind→usage gate — in-tree webgpu-compute-fill-sum.html PASS 8/8 (sum 1,578,496, uncaptured 0); **per-site zoom** — the scale is remembered per host (50–300%, 10% steps; host lowercase without port/scheme, subdomains separate; 100% = no record), applied on reload/navigation/back-forward/new tab/after restart; Reset removes the site record. QA (accum-054): all probes green (A4-pool 14/14, depth 4/4, A3 prod 8/8, A4 1×/4×, A5 11/11, A9 4/4, A2 6/6, A1 7/7), bookmarks/search, zoom scenarios, r35/r41 186/187 · 121/125, 13 pages green, 0 crashes; x500 ×3 — 95.2 / 87.4 / 103.2 (1/3 ≥103; FENCE clean in all three, bad=0, crash=0; battery 29.9 °C; device noise/throttling, not a 0.5.4 regression — within noise / not worse than baseline); host Test262 JIT 53,530 / 579 / 2 / 0, per-file diff 0. Moto G60s only; the Tecno was not touched. Base 0.5.3 (bookmarks, dynamic offsets, mapAsync(WRITE), 32 canvases, MSAA/compute probes, threshold 100) and 0.5.2/0.5.1 are included. Release date 26 December 2026.

- **WebGPU A4-pool: MSAA 4× on multiple canvases.** Each canvas has its own `M_i` (`rgba8unorm`, `sampleCount: 4`), its own pipeline with `multisample.count = 4` and a `resolveTarget` into its own `C_i`; the layer (cap 32) is unchanged, M_i never enters the layer. The 9-canvas 3×3 demo: **PASS 14/14** (`canvases: 9, samples: 4, msaaTextures: 9`, all 9 frames, `bgraRejected: true`, `uncaptured: 0`), pixcheck **9/9** tiles. Caveat: **9 of 32** canvases tested; 12/16/32 fit the limit but were not run; >32 misses the layer again.
- **WebGPU A4-depth: depth24plus + MSAA 4×.** `createTexture({format:'depth24plus', sampleCount: 4})` is now accepted; depth gets the same sample count, and the pipeline renders into M and depth. Demo: **PASS 4/4** (`depthFormat: depth24plus`, `depthCompare: less`, `near(z=0.25)` → `far(z=0.75)`, 20 frames, `uncaptured: 0`); pixcheck PASS — centre **green near (51,217,102)** over far (242,64,51), **AA 1687**. Honestly: depth **without stencil**; `?samples=2` is **unsupported** (wgpu: rgba8unorm only 1 or 4); `bgra8unorm` texture → `NotSupportedError` (C is always rgba8unorm, bgra resolve not applicable); MSAA/depth — pool/depth demo scope, not general.
- **WebGPU A3 compute in production.** `Tests/LibWeb/WebGPU/webgpu-compute-fill-sum.html` is added to the tree — compute is built and tested with the product. **PASS 8/8**: WG **256** (4×256), N=1024, `sum 1,578,496 == expectedSum`, `fill_mismatches 0`, `data[0..4]=[7,10,13,16,…]`, `data[1023]=3076`, `repeat MATCH`, error scope null, `uncaptured 0`. Honestly: **storage textures, workgroup shared memory and indirect dispatch are outside**; compute is in the scope of this page/demo (fill + atomic sum → `mapAsync(READ)`); 11 files +542/−5.
- **`adapter.limits` → `GPUSupportedLimits`.** Values come from the VM via a mailbox (`caps <seq>`, 900 ms timeout; defaults and `capsKnown=false` before the answer, a successful answer is cached). Mali on the Moto: **384** invocations/WG, **384** workgroupSizeX, **268,435,456** storage (256 MiB), **2,147,483,647** buffer, **16,383** texture, **8** colorAttachments, **MSAA [1,4,8]**; device limits 384/384. Caveat: these are actual device caps, not a full emulation of every WebGPU limit.
- **kind→usage gate.** A `storage`/`read-only-storage` binding without `GPUBufferUsage.STORAGE` (128) makes `createBindGroup` record a **validation error in the current error scope** (not uncaptured); the bind group is not sent to the VM. The negative case **PASS**: kind 3 — two errors (bindings 0 and 2), kind 4 — its own; `uncaptured 0`, overall **PASS 8/8**. Caveat: the gate covers storage/read-only-storage **buffer** bindings; storage textures are outside.
- **Per-site zoom: model.** `SiteZoomStore` (SharedPreferences `site_zoom`): a **host → %** map; the key is the host in lowercase, **no port/scheme**, subdomains separate (`www.example.com` ≠ `example.com`); 50–300%, **100% = no record**; “Reset zoom (100%)” = 100% + delete the site's record; menu ± and pinch save the % for the host.
- **Per-site zoom: behaviour.** Applied on main-frame load finish: A 120 → reload **120**; B **100**; another path on A → 120; port 8092 → 120 (port ignored); BACK A **120**; new tab A **120**/B **100**; restart A **120**/B **100**; +1 → **110**, reload **110**; reset → **100** + record deleted; error page **100**; about:blank/about:srcdoc/data are not saved; private tabs share the map; zoom is not site-live (other tabs change on their own load). On upgrade saved percentages carry over (**70%** on the test host — by design; WebGPU layers scale with the page, demos PASS).
- **Per-site zoom: QA caveats.** Not finished on the device: **50/300 edges** (disabled + persist), **per-tab independence**, **error page/about** and **EN/light** (uiautomator risk; the main scenario is green; by code edges are clamped and disabled, per-tab has its own `currentZoom`). Port/scheme are ignored; 127.0.0.1:8091 and :8092 are one host. “Clear history” does **not** reset zoom; there is no separate “Clear data” UI (Android clear-app-data removes the map). Briefly 100% during load; a load error → 100%.
- **0.5.3 base included.** Bookmarks (⋮/long-press, edit title/URL, order, search; “Found: M of N”), WebGPU A9 dynamic offsets, A2 `mapAsync(WRITE)`, A5 up to 32 canvases, A4 MSAA 4× on 1 canvas, A3 compute probe (7/7), JIT threshold 100 (in 0.5.4: r35 **186/187 ms**, r41 **121/125**; −40…−41%, `Call:1→0` partial); 0.5.2 (menu zoom, Recently closed, `onuncapturederror`) and 0.5.1 (updater, markdown, Q4) are included. No separate changes to those parts in 0.5.4.
- **QA and Test262.** QA-054 (final 0.5.4/vc44): A4-pool **14/14** + pixcheck **9/9**; depth **4/4** + pixcheck PASS; A3 prod **8/8**; A4 1× **5/5**, 4× **6/6**; A5 **11/11**, A9 **4/4**, A2 **6/6**, A1 **7/7**; threshold r35 **186/187**, r41 **121/125**; i4/i6/i5-two, bookmarks/search (example 5/7, ×→7); **13 pages** green; **0 crashes**; izzy vc1040: install/launch, A4-pool 14/14, A3 prod 8/8, 0 crashes. Host Test262 JIT: **53,530 / 579 / 2 / 0**, per-file diff **0** vs baseline-0.4.8 and ROUND38 (LibJS unchanged).
- **x500 is device noise/throttling, not a 0.5.4 regression.** Final QA-054: **95.2 / 87.4 / 103.2** (1/3 ≥103; battery 29.9 °C), **FENCE clean in all three**, bad=0, crash=0. During the night: accum-054 82.1 / 104.1 / 102.6; compute-prod 104.2 / 98.8 / 79.3; msaa-pool 101.0 / 103.2 / 103.6; 0.5.3 — 104.6 / 103.0. Dips move between runs and become more frequent towards the end of a 2-hour series of WebGPU demos/tests; diff 0.5.4 vs accum-054 is the bump only (same code, run3 103.2) → device throttling/frequency noise, not a 0.5.4 regression. Re-measure x500 on a cold device in the morning. We do not promise ≥103 in every run — only “within noise / not worse than baseline, FENCE clean”. PW-138 is pre-existing (1 SIGTRAP, 4 repro attempts failed, separate ticket; 0 crashes in 0.5.2–0.5.4).
- **Limitations.** A4-pool 9 of 32; depth24plus without stencil; `?samples=2` unsupported, bgra rejected; A3 — storage textures/shared memory/indirect outside; `adapter.limits` — caps via a VM mailbox (900 ms), not a full emulation; per-site zoom — 50/300 edges, per-tab, error/about, EN/light not finished in QA; port/scheme ignored; “Clear history” does not reset zoom; no separate “Clear data” UI. Moto G60s only; the Tecno was not touched; PSS/long soak were not measured; no Chrome comparison. Functional limitations of 0.4.5–0.5.3 remain (Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, PWA without push/background sync/WebAPK, TenVault read-only); WebGPU limitations of 0.5.0 are unchanged. Unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.

- Known limitations: MSAA 4× — 9 of 32 canvases, depth24plus without stencil, `?samples=2` unsupported (1|4), bgra8unorm texture → NotSupportedError; compute — no storage textures, shared memory or indirect, offscreen configuration, not general compute; adapter.limits — caps via VM mailbox; per-site zoom — edges 50/300, per-tab, error/about and EN/light not exhaustively re-checked, port/scheme ignored, “Clear history” does not reset zoom; x500 ×3 — 95.2 / 87.4 / 103.2 (1/3 ≥103; FENCE clean in all three, bad=0, crash=0; battery 29.9 °C; device noise/throttling, not a 0.5.4 regression — within noise / not worse than baseline); A4-pool/depth/A3 on 0.5.4 at zoom 100%; izzy vc1040: install/launch, A4-pool 14/14, A3 prod 8/8, 0 crashes (full feature run on standard); base 0.5.3 limits remain (bookmarks: HTML import order, search state not saved, URL change changes key; A9 0/256; A2 WRITE emulated in Rust; A5 cap 32 / 9 tested; A4 opt-in per call; A3 offscreen probe; JIT threshold 100 — Call:1→0 partial (3×Call:0 + 3×Call:1); Recently closed limit 25 by code; onuncapturederror 2 events/stale/single GPUError; PW-138 pre-existing; updater ×5.6 throttled stand only / real 0–2×; Q4 Call:1→0 not claimed); Moto only, Tecno not touched; PSS/soak not measured; no Chrome comparison; unofficial build on the Ladybird engine.
- APK: `limes-0.5.4-arm64.apk` — 95,297,165 bytes (95.3 MB), versionCode 44, versionName 0.5.4, SHA-256 `3a1d58f7e6d149cd15ac88aabcc086a0bb2d4d4d0d24a9cc2f30e80b76a35806`; izzy `limes-0.5.4-izzy-arm64.apk` — 95,296,669 bytes (95.3 MB), versionCode 1040, versionName 0.5.4-izzy, SHA-256 `d6c3243dd2fa8c17c2e82cf3cbed985cf4b27b8d74212b6ab13f23089c8c0c7c`; same TenLux certificate; installs over 0.5.3 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.4 (versionCode 44).
- Built from `release/0.5.4` @ `5ddb4ed9225c6d9094e6ab6532672bb6a2119a34` (on top of 0.5.3); signed standard and izzy builds (timings — in BUILD-054.md).
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.4 patch series are not yet published here.

## 0.5.3 — 2026-12-25

Русская версия: [docs/release-notes-0.5.3-ru.md](docs/release-notes-0.5.3-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.3 — built on 0.5.2. Bookmarks get an actions menu (⋮ / long-press), title and URL editing with validation, move up/down with a persisted order, and a live search by title and URL (case-insensitive, ё = е, multi-word AND, “Found: M of N”). WebGPU gets dynamic offsets (A9), mapAsync(WRITE) (A2), up to 32 canvases in the layer (A5), MSAA 4× with resolve (A4) and a compute/storage probe (A3). The JIT warm-up threshold is lowered from 400 to 100: r35/r41 are 40–41% faster (186/188 and 127/125 ms vs 314/211), Call:1→0 is reached only partially (3×Call:0 + 3×Call:1). Test262 JIT 53,530 / 579 / 2 / 0, per-file diff 0. QA (unified/final on Moto): all probes green (A1 7/7, A9 4/4, A2 6/6, A5 11/11, A4 5/5 + 6/6, A3 7/7), 13 pages green, x500 104.6 / 103.0, FENCE clean, 0 crashes. Moto G60s only; the Tecno was not touched. izzy vc1039 was checked on the Moto (QA-053): install/launch, compute 7/7, A5 11/11; the full feature run was on the standard build. Base 0.5.2 (zoom, Recently closed, onuncapturederror) and 0.5.1 (6-thread updater, markdown, Q4 JIT slice) are included.

- **Bookmarks: action menu and editing.** Each card has a **⋮** button; long-press opens the same sheet: Open, Edit, Move up/down, Delete, Cancel; disabled at the list edges. Edit: title and URL; no scheme → `https://`; `javascript:`/`file:`/`data:`/`mailto:`/`ftp:` are rejected (“Enter a valid address…”); duplicate URL → “A bookmark with this address already exists”; empty title → URL; on error the values stay, `addedAt`/`order` are preserved.
- **Bookmarks: order and import.** `order: Long?` 0..n−1; Move up/down swaps with the neighbour in the full list; a new bookmark goes on top; the order survives force-stop; legacy entries without `order` follow ordered ones by `addedAt desc`. JSON export writes `order` and the array in visible order; JSON import takes the **file order** (numeric `order` is re-indexed); merge — existing entries, then new ones in file order. HTML export — current order (ADD_DATE); HTML import has no order → legacy by ADD_DATE desc.
- **Bookmarks: live search.** The “Search bookmarks” field filters by **title and URL**, case-insensitively, **ё = е**; several words = **AND**; counter **“Found: M of N”**; **×** clears the query and hides the keyboard; empty → “Nothing found”. On 7 bookmarks: `example` → 5/7, `EXAMPLE` → 5/7, `почта` → 1/7, `zzzz` → 0/7. The same ⋮/edit/delete work on the filtered list; move and duplicate URL are computed against the full list; export/import always use all bookmarks; RU/EN, dark/light/AMOLED.
- **WebGPU A9: dynamic offsets.** `GPUBufferBindingLayout.hasDynamicOffset`, `setBindGroup(index, group, dynamicOffsets)` — the bind group index is now really passed (it used to be always 0); wgpu validates the count, the `minUniformBufferOffsetAlignment` multiple (**256**) and bounds. Demo **4/4**: offsets **0 and 256**; `16` is invalid. Caveat: only 0/256 tested, one dynamic uniform per entry; other combinations not exercised.
- **WebGPU A2: `mapAsync(WRITE)`.** `mapAsync(GPUMapMode.WRITE)` + writable `getMappedRange()` → write → `unmap()` sends the bytes to the VM buffer (a real wgpu write mapping; `COPY_DST` is not required); the data is visible to a draw and to `mapAsync(READ)` — readback MATCH. Demo **6/6**, uncaptured 0. Honestly: WRITE mapping is **emulated on the Rust side** (ArrayBuffer + upload on `unmap`); the VM buffer is unchanged before `unmap`; `MAP_WRITE` only with `COPY_SRC`; demo scope.
- **WebGPU A5: up to 32 canvases.** The only limit was in the layer: `WebGpuLayer.cpp` kept `canvas_ids[8]` and asked the VM for `max=8`; now `MAX_LAYER_CANVASES = 32`. The 9-canvas 3×3 demo is **PASS 11/11** (all 9 submitted a frame, 9 rects, union 800×680, uncaptured 0); i5-two 120.9 fps; x500 104.0/104.2, FENCE clean. Caveats: the cap is exactly 32; 12/16 fit but 9 were tested; >32 is not composited; ascending ids vs DOM-order layout can desync for non-DOM order/hidden canvases.
- **WebGPU A4: MSAA 4× + resolve (probe).** Added `GPUTextureDescriptor.sampleCount` (1|4), `GPUMultisampleState` and `GPURenderPassColorAttachment.resolveTarget`; the pass renders into a multisampled M and resolves with `resolve_target = C`; the zero-copy path is unchanged. Demo: **1× PASS 5/5**, **4× PASS 6/6**, `msaaCreated=true`, uncaptured 0; HUD 120.4 fps; pixdiff: **972** intermediate coverage pixels at 4× versus **0** at 1×; centre/background identical. Honestly: **opt-in per call** (no flag), a **1-canvas** probe; depth MSAA (`depth24plus + MSAA → NotSupportedError`) and bgra resolve are outside the probe; sampleCount 1|4; MSAA >1 canvas not tested.
- **WebGPU A3: compute probe.** `GPUComputePipeline`, `GPUComputePassEncoder`, `createComputePipeline`, `beginComputePass`, `dispatchWorkgroups`, storage buffer + atomic sum → `mapAsync(READ)` → JS. **PASS 7/7**: N=1024, workgroup 128, workgroups 8, **sum 1,578,496 == expectedSum**, `data[1023]=3076`, `fill_mismatches 0`, `repeat_ok true`, `scope_err false`, `uncaptured 0`, anchorFrames 52–54; 12 files +192/−2. Honestly: an **offscreen probe** (storage buffer + atomic sum + mapAsync READ, one configuration 128×8, N=1024); no storage textures, shared memory or indirect dispatch; the 480×300 anchor canvas only drives the layer/pump; not general compute.
- **JIT: warm-up threshold 100.** Default `LIBJS_JIT threshold` 400→**100** (global, one line in `jit_options.rs`). r35 **314→186/188 ms**, r41 **211→127/125** (final QA-053; unified 188/188 and 124/125) → **−40…−41%**; 27/26 JIT blocks, +14/+9; **3 new inlined `Call:0`** (find 48 / map 98 / filter 104), but **3 old standalone `Call:1` remain** (map 124 / find 84 / filter 142) — **`Call:1→0` is partial**, cold-wrapper B1 remains. A/B `q4-array-callbacks` not worse; `example.com` — 0 compiled; memory flat. x500: final QA-053 104.6/103.0, unified 104.0/103.9, combined 106.2/104.2/104.0; B1 runs had single dips 92.3/99.0 (thermal noise, FENCE clean) — not worse than baseline, but the threshold is global — watch it.
- **QA and Test262.** Unified/final QA: **A1 7/7, A9 4/4, A2 6/6, A5 11/11, A4 1× 5/5 and 4× 6/6, A3 7/7, threshold r35 186/188, r41 127/125**; 13 pages (r32-dom 48/48, r33-style 51/51, r19 133/133, r22 63/63, r23 52/52, r27 37/37, r29 59/59, r30 60/60, splice 55/55, TA 57/57·46/46·66/66, webgl-texbuf 17/17); **x500 104.6/103.0** (final QA-053), `WEBGL-FENCE` clean (timeouts=0, fallbacks=0, cpu_waits=0); **0 FATAL/SIGSEGV/ANR**; izzy vc1039: install/launch, compute 7/7, A5 11/11, 0 crashes. Host Test262 JIT: **53,530 / 579 / 2 / 0**, per-file diff **0** vs baseline-0.4.8 and ROUND38; 0 timeout/crash.
- **0.5.2 and 0.5.1 base included.** 0.5.2: 50–300% menu zoom, Recently closed tabs, WebGPU `onuncapturederror`; 0.5.1: 6-thread updater with resume/mirrors/MB/s and ETA, markdown in What's new, Q4 JIT slice (`map(String)` −80% etc.; no `Call:1→0` claim). No separate changes to those parts in 0.5.3. On the site — EN `/audit/?lang=en`; no Chrome comparison; no parity claim.
- **Limitations.** Bookmarks: JSON import = file order; HTML import is legacy by ADD_DATE desc; changing URL changes the key (favicon/cache not migrated); disabled rows look enabled in the UI dump (alpha 0.4 + guard; cosmetic); search is not persisted; rotation on unified/search not tested. WebGPU: A9 — only 0/256; A2 — WRITE emulated in Rust; A5 — cap 32 (9 tested; >32 not in layer); A4 — 1 canvas, opt-in per call, depth/bgra outside probe; A3 — offscreen probe without storage textures/shared memory/indirect. JIT: threshold 100 is global, `Call:1→0` partial (3×Call:0 + 3×Call:1), cold-wrapper B1 remains; x500 not worse than baseline, though single dips were seen. PW-138 is pre-existing (1 SIGTRAP, 4 repro attempts failed, separate ticket; final 0.5.2 QA — 0 crashes). Moto G60s only; the Tecno was not touched; PSS/long soak were not measured. Functional limitations of 0.4.5–0.5.2 remain (Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, PWA without push/background sync/WebAPK, TenVault read-only); WebGPU limitations of 0.5.0 are unchanged. Unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.

- Known limitations: bookmarks — JSON import takes file order, HTML import is legacy ADD_DATE desc, search state is not saved, changing URL changes the key, disabled edge items read enabled=true in a UI dump; A9 — offsets 0/256 only; A2 — WRITE mapping emulated in Rust; A5 — cap 32, 9 canvases tested, non-DOM order may desync; A4 — 1-canvas probe, opt-in per call, no depth-MSAA; A3 — offscreen probe only; JIT threshold 100 global — Call:1→0 partial (3×Call:0 + 3×Call:1), cold B1 wrapper remains, isolated x500 dips; QA: A1 7/7, A9 4/4, A2 6/6, A5 11/11, A4 5/5 + 6/6, A3 7/7, 13 pages green, x500 104.6 / 103.0, FENCE clean, 0 crashes; base 0.5.2/0.5.1 limits remain (zoom resets on reload/navigation, Recently closed limit 25 by code, onuncapturederror 2 events/stale/single GPUError, PW-138 pre-existing, updater ×5.6 throttled stand only / real 0–2×, Q4 Call:1→0 not claimed); Moto only, Tecno not touched; PSS/soak not measured; izzy vc1039 checked on the Moto (QA-053): install/launch, compute 7/7, A5 11/11, full feature run on the standard build; no Chrome comparison.
- APK: `limes-0.5.3-arm64.apk` — 95,287,417 bytes (95.3 MB), versionCode 43, versionName 0.5.3, SHA-256 `27f3a4d578ae7d888a26bf82f9f07c8b4fb02cf3f87537cb95660830751b92ac`; izzy `limes-0.5.3-izzy-arm64.apk` — 95,286,929 bytes (95.3 MB), versionCode 1039, versionName 0.5.3-izzy, SHA-256 `c1f6c36ce419f23d42a4f82487a164292410fa12f20da15dd02578a99d059a94`; same TenLux certificate; installs over 0.5.2 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.3 (versionCode 43).
- Built from `release/0.5.3` @ `8f91b7764886569e06d5c51a8776cb65f12b46aa` (on top of 0.5.2); signed standard and izzy builds (timings — in BUILD-053.md).
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.3 patch series are not yet published here.

## 0.5.2 — 2026-12-25

Русская версия: [docs/release-notes-0.5.2-ru.md](docs/release-notes-0.5.2-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.2 — a patch release for Limes 0.5.1. Three additions: **page zoom in the side menu** (“ZOOM: N%”, Zoom in, Zoom out, Reset zoom; 10% steps, 50–300%, per-tab; zoom resets to 100% on reload/navigation), **Recently closed tabs** (DATA → after History: title/domain/time, reopen in a new tab, survives a restart, dedup by URL, up to 25 entries, Clear list), and WebGPU **`GPUDevice.onuncapturederror`** with nested error scopes (demo PASS 7/7; 2 events per invalid operation, stale delivery, a single `GPUError` class — caveats listed). The English audit landing is live: `https://tenlux.tech/audit/?lang=en` (68/68 PASS). QA P13 (QA-052) on the final 0.5.2/vc42: A1 PASS 7/7, zoom/recent ok, x500 106.5 / 103.7 / 103.6 (all ≥103, FENCE clean), 0 crashes; izzy: install -r over standard → vc1038/0.5.2-izzy, launch ok (no feature run on izzy); features were checked earlier on vc41 candidates. Moto G60s only; the Tecno was not touched. One pre-existing PW-138 crash was seen once in an earlier long recent run (not a 0.5.2 regression; not fixed). Base 0.5.1's 6-thread updater, changelog markdown and Q4 JIT slice are included.

- **Zoom in the menu: 50–300%, 10% steps.** A **“ZOOM: N%”** section between Navigation and Data: Zoom in, Zoom out, Reset zoom (100%) (RU: МАСШТАБ, Увеличить, Уменьшить, Сбросить масштаб). Buttons disabled at 50% and 300%; 100→300, 300→50, reset→100. Zoom really scales the page: `iw 432@100 → 392@110 → 288@150 → 864@50`; per-tab, rotation keeps zoom, RU/EN.
- **Zoom is per-tab/per-document.** Reload/navigation reset it to 100% (rev3: the menu follows; `currentZoom` resets on a new document). Fixed: a double `%` in “Reset zoom (100%%)” and the desync “page 100% — menu 150%” after reload/navigation. Per-host persistence is possible future work, not in 0.5.2.
- **WebGPU under zoom.** `webgpu-i5-test.html`: @100% auto zero-copy; **@130%** — rect 1365×845, the canvas stays in place, HUD **120.6 fps**, layer stats 95–118, `readback=done`; **@150%** — stats 91–94 fps, rAF 120, readback done; reset→100 ~102 fps. Pinch→menu sync is **code-reviewed, not tested by finger** (adb has no multitouch); we recommend a pinch smoke at acceptance.
- **Recently closed.** Menu → **DATA** → Recently closed, right after History (`ic_history`; RU «Недавно закрытые»). Title + domain + time (“just now”, “N min ago”), latest on top; tap → new tab, the entry disappears; survives force-stop; dedupe by URL; Clear list; empty state; limit **25** by code (no UI run with 25+). RU/EN, dark/light.
- **Close-all and the last tab.** rev2: close-all no longer loses the active page (it is also `recordRecentlyClosed`); `apply()` → `commit()` so the last-tab entry survives `finish()`. Verified: close-all — all three tabs in the list; the last one via `window.close` — on top after relaunch; force-stop — the list is intact.
- **PW-138 — a pre-existing crash, not a regression.** In one long recent run (≈15 min of heavy tab work) there was 1 `SIGTRAP`: `VERIFICATION FAILED: m_ref_count at AK/RefCounted.h:51`, stack `evaluate_javascript`/`m_js_result_timer`. The PW-138 code (`b5edda25cd7`, 0.4.x) was not changed by the zoom/recent diff; 4 repro attempts failed; the crash buffer is empty after restart; no other crashes. Separate ticket; not fixed in 0.5.2.
- **WebGPU `GPUDevice.onuncapturederror`.** Errors outside an error scope arrive as a `GPUUncapturedErrorEvent` with `.error` (`.error.message`); `addEventListener('uncapturederror')` works; nested `pushErrorScope`/`popErrorScope` send the error to the nearest matching scope. Demo **PASS 7/7**: T1 scope→GPUError/0 uncaptured; T2 onuncapturederror; T3 listener; T4/T5 nested; T6 render+readback `MATCH`, HUD 119.9 fps; T7 no handler — no throw, canvas alive. Key fix: `GetTheParent for GPUDevice` → `None`.
- **Honest A1 caveats.** One invalid operation may produce **2 events** (encoder + submit/queue); **stale delivery** of errors that occurred before the handler was set (they stay in the VM log until the next drain/`popErrorScope`); `event.error` is a single `GPUError` without subclasses; the event constructor is not exposed; `preventDefault`/`cancelable` were not claimed; OOM/internal were not forced; dispatch happens at the end of `submit()`/`popErrorScope()`, not immediately; validation only; the legacy flag layer was not re-run.
- **Final QA-052 (0.5.2/vc42).** A1 **PASS 7/7** (auto, no flags; T2/T3 — 2 events per operation), i6 error scopes as baseline, i5/i4 OK, zoom 100→110→reset, recent reopen OK; **r32-dom 48/48**, **r33-style 51/51**; r19-array 133/133, r22-sort 63/63, r23-cssom 52/52, r27-remove 37/37, r29-regexp 59/59, r30-freeze 60/60, splice 55/55, TA 57/46/66/17, webgl-texbuf 17/17; all 13 pages; **x500 106.5 / 103.7 / 103.6** (all ≥103), `WEBGL-FENCE` clean in all 3; **0 FATAL/SIGSEGV/ANR**; izzy `install -r`/launch — OK. Host Test262 JIT 0.5.2: **53,530 / 579 / 2 / 0**, per-file diff 0.
- **Base 0.5.1 included.** The 6-thread updater with resume/mirrors/MB/s and ETA, markdown in What's new/update description and the Q4 JIT slice (`map(String)` −80%, `filter(Boolean)` −79%, `map(Number)` −69%; no `Call:1→0` claim) are as in 0.5.1; no separate changes to those parts in 0.5.2.
- **On the site: EN /audit.** `https://tenlux.tech/audit/?lang=en` — the English audit landing (RU — `/audit/`); live check **68/68 PASS**. No Chrome comparison; no parity claim.
- **Limitations.** Moto G60s (Mali-G76 MC4) only; the Tecno was not touched; PSS/long soak were not measured. Zoom is per-tab/per-document (reload/navigation → 100%), pinch→menu not device-tested; the 25-entry Recently closed limit is by code; PW-138 is pre-existing; x500 run3 100.7 is noise. Functional limitations of 0.4.5–0.5.1 remain (Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, PWA without push/background sync/WebAPK, TenVault read-only); WebGPU limitations of 0.5.0 are unchanged. Unofficial build based on the Ladybird engine (BSD-2-Clause), not affiliated with the Ladybird Browser Initiative.

- Known limitations: zoom is per-tab/per-document (reload/navigation resets it; per-host persistence not in 0.5.2; pinch→menu code-reviewed only); Recently closed — limit 25 by code, dedup by URL, http(s) only; PW-138 — pre-existing SIGTRAP seen once in a long recent run (`m_ref_count`, evaluate_javascript/m_js_result_timer), not from the 0.5.2 diff, 4 repro attempts failed, not fixed; WebGPU A1 — 2 events per invalid operation, stale delivery, single GPUError class, constructor not exposed, OOM/internal not forced, validation only; final QA-052: A1 7/7, x500 106.5 / 103.7 / 103.6 (all ≥103), FENCE clean, 0 crashes; izzy install/launch ok (no feature run on izzy); earlier A1 rev4 gave x500 104.1/103.0/100.7; Moto only, Tecno not touched; PSS/soak not measured; base 0.5.2 = 0.5.1 + zoom + recently closed + A1; 0.5.1 limits remain (updater real-channel 0–2×, ×5.6 only on throttled stand; Q4 built-in callbacks only, Call:1→0 not claimed; markdown inline only); no Chrome comparison.
- APK: `limes-0.5.2-arm64.apk` — 95,223,277 bytes (95.2 MB), versionCode 42, versionName 0.5.2, SHA-256 `80bc5ac46fb6326977db956c683e9188f8d5b38fb799cfa6ff03e3c1dd1af549`; izzy `limes-0.5.2-izzy-arm64.apk` — 95,222,785 bytes (95.2 MB), versionCode 1038, versionName 0.5.2-izzy, SHA-256 `afcd72f0eceb189abcff8cbb89173ffaa71d6498ce0fe02c537f08f0aee8f55a`; same TenLux certificate; installs over 0.5.1 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.2 (versionCode 42).
- Built from `release/0.5.2` @ `04679ec94913606c385b0f9546d62514167b61ab` (on top of 0.5.1); signed standard and izzy builds (timings — in BUILD-052.md).
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.2 patch series are not yet published here.

## 0.5.1 — 2026-12-25

Русская версия: [docs/release-notes-0.5.1-ru.md](docs/release-notes-0.5.1-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.1 — a patch release for Limes 0.5.0: a faster built-in updater (6-thread HTTP Range download with resume, mirrors from `latest.json`, speed in MB/s and ETA), markdown in “What's new” and the update sheet (`**bold**`, `*italic*`, `` `code` ``), and the Q4 JIT callback slice: `map(String)` 69.9 → 13.8 ms (−80%, ~5×), `filter(Boolean)` −79%, `map(Number)` −69% for inlined built-in callbacks (user-defined callbacks are unchanged; `Call:1→0` is not claimed). Updater: 11.51 MB/s vs 2.06 MB/s on a throttled 2 MB/s-per-connection stand (×5.6), 22.45 s vs 23.36 s on the real Moto→tenlux channel (0–2× — the real-channel gain depends on the network). Test262 JIT 53,530 / 579 / 2 / 0, 0 per-file diffs; x500 104.6 / 104.3 / 104.5; Built-in median 25.3 s. WebGPU zero-copy and the 0.4.9 performance work from 0.5.0 are included. Moto only; izzy was not run on a device; the Tecno was not touched.

- **Updater: six Range threads.** Local stand at 2 MiB/s per connection: **11.51 MB/s vs 2.06** for a single stream (×5.6). Real Moto→tenlux: **22.45 s / 4.24 MB/s** vs 23.36 s for 0.5.0 (also 16.01 / 5.94 and 11.94 / 7.97). Honestly: on a real channel the gain is **0–2×** — network- and server-dependent.
- **Resume.** Probe `HEAD` → `GET Range: bytes=0-0`; `.partN` chunks, up to 3 retries per chunk, `Content-Range` and length checks, single-stream fallback. Resume from part size: **41,418,752 B already present → finished in 4.80 s, SHA ok**. Tested on a debug build (release is not debuggable).
- **Mirrors and SHA.** `mirrors` from `latest.json` (top-level, `apk`, `izzy`); primary 404 → `mirrors[0]`: **16.01 s / 5.94 MB/s**, SHA ok. Bad SHA → toast “update corrupted”, file deleted, installer never opened. In 0.5.1 `url` is the site primary, `apk.mirrors` is the GitHub asset.
- **Progress: MB/s, ETA, MB (10⁶).** Line: `42% · 2.42 MB/s · ~18 s left · 38.2 / 95.2 MB`; speed — a 0.5 s window, updates every 0.5 s; MB = 10⁶, not MiB. Average speed goes to logcat; on resume it is inflated (total/attempt time) — a log value, not the UI.
- **Markdown in What's new and the update description.** `**bold**` → bold, `` `code` `` → mono, `*italic*` → italic, `**bold `code`**` → bold+mono; plain lines as before. Verified on the testurl build (screenshot + ui_dump, **0 crashes**). The live sheet on the release APK was not shown: production `latest.json` was 0.5.0/vc40 < vc41; after 0.5.1 ships it becomes current.
- **Q4: `map(String)` −80%.** Same-session A/B on the Moto: `map(String)` **69.9 → 13.8 ms (−80%, ~5×)**, `filter(Boolean)` **74.0 → 15.6 ms (−79%)**, `map(Number)` **82.2 → 25.8 ms (−69%)**. This is a win for `String`/`Boolean`/`Number` callbacks of built-in `map`/`filter`; user-defined callbacks are unchanged.
- **Q4: a minimal slice, not the whole wave.** 9 commits + the pilot floor on top of the 0.5.1 base, **47 files, +4502/−491** (Q4 delta; 51 files, +4541/−548 with the floor), only `Libraries/LibJS/**` and `Tests/LibJS/**`; merge `perf/jitcb3-050` → `feat/0.5.1-q4` with no conflicts. Dynamic fast path only for `FunctionPrototypeCall`; `known_apply_arguments` omitted; gaps: 5 IR CHECK, LICM, `GetPrototypeOf`, typed-memory-builtins.
- **Honestly: `r35/r41 CallSlowPath.Call 1→0` is NOT achieved.** afa5 fixes the callback of an inlined builtin, not the cold wrapper; r35/r41 on Q4 are the same as baseline (map len=108 nodes=124 … Call:1 stays). `r31-cb-bench` is the 0.5.0 line (±1 ms). Built-in Objects: 6 runs **24,370–27,527 ms**, median **25,345**, all ≤28 s — the 0.5.1 baseline. No Chrome parity claim.
- **Test262 JIT (0.5.1+Q4).** Full tc39/test262: 54,111 → **53,530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT**, PROCESS/METADATA/HARNESS/RUNNER — 0; per-file diff **0** against baseline 0.4.8-JIT and ROUND38-JIT; non-PASSED set == baseline. The 579 FAILED are known unsupported features.
- **V3-QA on the Moto (candidate 0.5.1+Q4).** `r32-dom` **48/48**, `r33-style` **51/51**, `r19-array` **133/133**, `r22-sort` **63/63**, `r23-cssom` **52/52**, `r27-remove` **37/37**, `r29-regexp` **59/59**, `r30-freeze` **60/60**, `splice-test` **55/55**, TA **57/46/66/17**, `webgl-texbuf` **17/17**; x500 **104.6 / 104.3 / 104.5**; `WEBGL-FENCE`: timeouts=0, fallbacks=0, cpu_waits=0; **0 FATAL/SIGSEGV/ANR**.
- **Limitations.** Patch release: 0.5.1 = 0.5.0 (WebGPU zero-copy, 0.4.9 performance, up052) + updater + markdown + Q4 slice. ×5.6 is the local stand only; on a real channel 0–2×. Resume — debug; full installation not confirmed (up to the system installer); EN locale, izzy updater and reverse mirror order were not tested. Markdown: the live sheet on the release build was not shown (prod was 0.5.0/vc40); EN locale was not tested. Q4: `Call:1→0`/r35/r41 not achieved, r31/Built-in — the 0.5.0 line. Moto G60s only; the Tecno was not touched; PSS/long soak were not measured. Functional limitations of 0.4.5–0.5.0 remain; WebGPU limitations of 0.5.0 are unchanged.
- **Unofficial build.** Limes 0.5.1 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

- Known limitations: Q4 is for inlined built-in callbacks only — map(String) −80%, filter(Boolean) −79%, map(Number) −69% (user-defined callbacks unchanged; Call:1→0 / r35/r41 not claimed; upstream 2026.52 not fully merged); updater on the real Moto→tenlux channel 0–2× (22.45 / 16.01 / 11.94 s vs 23.36 s for 0.5.0), ×5.6 only on a local throttled 2 MiB/s-per-connection stand; resume checked on a debug build; average log on resume inflated; markdown inline only (***/nested bold/tables not supported), live sheet on the Q4 APK without an update/asset not tested; Moto only, Tecno not touched, izzy checked on the Moto (ROUND45); PSS/long soak not measured; the 0.5.0 regressions and WebGPU I1–I6 not re-run; Test262 JIT 53,530 / 579 / 2 / 0 (host x86_64, 0 per-file diffs); x500 104.6 / 104.3 / 104.5; WebGPU and 0.4.9 performance as in 0.5.0 (simplified WebGPU layer; sort1 ≤ 2.8 s, getComputedStyle ≤ 35–40 ms and the re block ≤ 1.5–1.8 s not reached; no Chrome comparison); 0.4.5–0.5.0 functional limitations remain.
- APK: `limes-0.5.1-arm64.apk` — 95,188,321 bytes (95.2 MB), versionCode 41, versionName 0.5.1, SHA-256 `f0642d8c051f6a767e96eeaaa97ad0c1bb03ebcebcf72184517c70e2a9d3bf85`; izzy `limes-0.5.1-izzy-arm64.apk` — 95,187,829 bytes (95.2 MB), versionCode 1037, versionName 0.5.1-izzy, SHA-256 `b32a431e00ab24a92aded74583957d87959687b9ee66194a13be6f8515875e3d`; same TenLux certificate; installs over 0.5.0 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.1 (versionCode 41).
- Built from `feat/0.5.1-q4` @ `755d137d55b9725e1035638fd2b923deddfe3a16` (on top of 0.5.0); signed standard and izzy builds (timings — in the release-051 build report).
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6–0.5.1 patch series are not yet published here.

## 0.5.0 — 2026-12-25

Русская версия: [docs/release-notes-0.5.0-ru.md](docs/release-notes-0.5.0-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.5.0 — the release where WebGPU comes to Limes: a real `navigator.gpu` / `canvas.getContext("webgpu")` renders a textured 3D canvas through a GPU texture straight into the compositor layer (zero-copy) — **106–123 fps** on a Moto G60s (120 Hz display; 40 s run: 118.6 fps avg 8.43 ms), ~103–119 fps with two canvases, readback MATCH, and **no flags**: the inline layer enables itself. Real WGSL diagnostics, error scopes, `device.lost` and `device.destroy()`; textures, samplers, depth24plus, `drawIndexed`, resize. On top: the full 0.4.9 speed package (style-bench 717–815 → 402–490 ms, getComputedStyle 126.7 → ~47 ms, freeze+seal 1668 → 100 ms, sort2 2273 → 971–1071 ms, re.create 112–128 → 32–38 ms) and 5 upstream 2026.52 cherry-picks (session cookies, scoped cookie changes, JIT shape-declare, DOMTokenList in Rust, shared HTTP connections). WebGPU here is a simplified layer, not the full spec; Moto only; Test262 — GO on candidate `b9116dbc0a5`: 53,530 / 579 / 2 / 0. Everything from 0.4.9, 0.4.8, 0.4.7 and 0.4.6 is included.

- **WebGPU in Limes 0.5.0.** `navigator.gpu` → adapter → device → queue; `<canvas>.getContext("webgpu")` → GPUCanvasContext; WGSL; render pipelines; zero-copy **106–123 fps** on a Moto G60s (120-frame windows), 40 s — **118.6 fps** (avg 8.43 ms, p95 11.07). Enabled automatically, no flags.
- **WebGPU: graphics.** Vertex/index/uniform buffers, bind groups (uniform/texture/sampler), `depth24plus`, `draw`/`drawIndexed`, topology triangle-list/triangle-strip/point-list, `cullMode`/`frontFace`, blend, `loadOp`/`clearValue`/`storeOp`, `mappedAtCreation`, `writeBuffer` with dataOffset/size, `onSubmittedWorkDone`.
- **WebGPU: readback, resize, two canvases.** `mapAsync`/`copyBufferToBuffer`/`copyTextureToBuffer` (I4 signature); readback `MATCH=true` (uniform maxDiff=1.91e-7; texture px; mappedAtCreation); resize 750×750 → 1050×650 — 113.9 fps; two canvases 750×750 + 600×750 → one 1350×750 union layer, 90.8–119.6 fps, up to 8 canvases.
- **Auto-enable, no flags.** A canvas with `getContext("webgpu")` is marked `data-limes-webgpu="1"`; auto mode (150 ms poll, starts after 700 ms) lazily brings the layer up; `webgpu-layer-off.flag` — opt-out; `webgpu-layer.flag`/`-inline.flag` — debug override; `webgpu-spike.flag` — CPU-copy fallback/A1; a normal page has no layer.
- **Errors and diagnostics.** Naga WGSL diagnostics, `getCompilationInfo()`; `pushErrorScope`/`popErrorScope` catch 7 wgpu error scenarios (validation/OOM/internal) and return `GPUError`; `createBuffer(0)` → `InvalidStateError`; after errors the device keeps rendering. Outside a scope — no `onuncapturederror` (stays in the VM log until the next pop); scopes are not nested stacks; OOM not provoked.
- **`device.lost` and `destroy()`.** `lost` resolves on `destroy()` with `{reason:"destroyed", message:"GPUDevice.destroy() was called"}`; `destroy()` is idempotent and frees VM resources (`:Compositor` PSS 363,307 → 211,243 kB; writing to an old buffer is caught by an error scope). Real device loss is not detected; `GPUDeviceLostInfo` is a plain object; `destroy()` does not kill the canvas textures/layer; VM teardown on leaving the page is not done.
- **WebGPU limitations.** One union layer up to 8 canvases (auto mode only), one color attachment; no MSAA/resolve, compute, storage textures/bindings, render bundles, query sets, timestamps; `rgba8unorm` only; no `line-list`/`line-strip`; no `mapAsync(WRITE)`; `mappedAtCreation` full range only; `copyTextureToBuffer` is the old I4 signature, no `copyBufferToTexture`; textures ≤4096/256; no limits/features; coverage is I1–I6, not CTS; Moto only (Mali-G76 MC4), 120 fps is the display ceiling.
- **0.4.9 perf: style and getComputedStyle.** style-bench 717–815 → **401.8–490.1 ms** (median 447; −35…−44%; one build 402–490); getComputedStyle 126.7 → **~46–49 ms** (signed phase 46.8–55.6; best 46.9; ~26–27 update + ~17 reads); remove 3000/6000: 98.2/701.5 → **17.9/35.1 ms**; ≤35–40 target not met.
- **0.4.9 perf: sort and reverse.** `sort2` 2273 → **971–1071 ms** (−53…−57%), `reverse` 415 → **11 ms**, `sort1` 4096 → **3521–3878 ms** (−5…−15%; ≤2.8 s target not met; 41.6M comparisons); cost per comparison 100 → 85–91 ns; Built-in 30.8–33.0 → **24.4–28.2 s**.
- **0.4.9 perf: RegExp and freeze/seal.** `re.create` 112–128 → **32–38 ms** (−70%); `exec`/`replace` in noise; regexp block 2.60–2.94 → 2.43–2.50 s (≤1.5–1.8 s target not met); freezeOnly 836 → 58, sealOnly 832 → 42, **freeze+seal 1668 → 100 ms**; `obj.fields` 977 → 733, `obj.json` 837 → 654.
- **classList, events, DOM.** classList no-write: a no-op `add` of an existing token — −40…−50%, multi-token calls — −10…−27%; events — the callback lives in the listener (upstream); dom-bench 313–330 → **260–273 ms** (median 273; third run 307).
- **0.5 regressions (merged candidate).** x500: 104.1 / 100.3 / 105.2; A/B: **103.8 vs 98.5** for signed 0.4.9 (±5–8 fps spread); `WEBGL-FENCE`: timeouts=0, fallbacks=0; merged style — first run 755 (outlier after install), then 424.8–467.0, median ~450; dom 259.7 / 265.9; tests r33-style 51/51, r32-dom 48/48, r23-cssom 52/52, r30-freeze 60/60, r29-regexp 59/59, r22-sort 63/63, r27-remove 37/37, r19-array 133/133, splice 55/55, TA 57/46/66/17; 0 crashes.
- **Test262 — GO.** Merged 0.5 (`b9116dbc0a5`), full tc39/test262 (54,111): **53,530 / 579 / 2 / 0**, JIT = non-JIT, 0 new failures/timeouts/crashes, 0 per-file differences vs baseline/upstream/ROUND33; the 579 are the same unsupported-feature list. Q1b/Q5a/Q5b, WebGPU, RequestServer/LibWebView/Android are outside Test262.
- **up052 — five targeted fixes.** Session cookies are dropped on a new session (#18666); cookie changes go only to documents that may use them (#19493); JIT shape-declare for `REGEXP.test`/`array.splice`; `DOMTokenList` → Rust bindings; RequestServer shares HTTP connections under each top-level site (#18792/#19299). 28 files, +771/−96; not a full 2026.52 merge; dedicated host tests from these commits were not run.
- **What is not in.** Q4 callbacks/`find`/`findIndex`/`map`/`filter` are parked; CSP-prefetch, blob-origin, typed-array shape-declare, animation/idle→Rust, Generational GC and F1-fast numeric are not included; `sort1 ≤2.8 s`, `getComputedStyle ≤35–40` and the regexp block ≤1.5–1.8 s targets were not reached. No Chrome comparison — no parity claim. No new UI features besides WebGPU.
- **A1 and legacy flags.** The A1 full-content layer and CPU-copy fallback remain: `webgpu-spike.flag` — A1 overlay/AHB fallback (not zero-copy), `webgpu-layer.flag`/`-inline.flag` — debug override, `webgpu-layer-off.flag` — opt-out; auto mode is the main path for ordinary `<canvas>` elements.
- **Limitations.** Moto G60s (Mali-G76 MC4) only; the Tecno was not touched; izzy APK — per the build status (if not launched, only apksigner/aapt2). PSS: app 141,523 → 148,072 kB over 12→36 s; `:Compositor` 211,243 kB after destroy vs 363,307 kB before; 4750 frames in 40.1 s; no soak longer than 40 s, leaks not separately investigated. Functional limitations of 0.4.5–0.4.9 remain: Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, PWA without push/background sync/WebAPK, TenVault read-only.
- **Unofficial build.** Limes 0.5.0 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative; not an official Ladybird release. WebGPU in Limes is our own implementation on top of wgpu — not Chromium and not an official Ladybird WebGPU stack.

- Known limitations: WebGPU is a simplified layer, not the full spec (one union layer up to 8 canvases, one rgba8unorm color attachment, no MSAA/resolve/compute/storage/render bundles/query sets; no mapAsync(WRITE)/partial mappedAtCreation; copyTextureToBuffer is the I4 signature, no copyBufferToTexture; device.lost only on destroy(); errors outside a scope do not go to onuncapturederror; scopes are not nested stacks); Moto G60s only, the Tecno was not touched, izzy device status in the release notes; WebGPU fps only on the Moto (106–123 fps, 120 fps is the display ceiling); PSS only in I4/I6 (app 141–148 MB; :Compositor 211 MB after destroy vs 363 MB); no soak longer than 40 s. Test262 GO is for candidate b9116dbc0a5 (not the final commit): 53,530 / 579 / 2 / 0, identical JIT/non-JIT, 0 per-file diffs; host x86_64, not Android; WebGPU/LibWebView/RequestServer are outside it. Regressions on the merged candidate: x500 103.8 vs 98.5 (within spread); style-bench valid median ~450, dom 259.7/265.9. 0.4.9 targets sort1 ≤ 2.8 s, getComputedStyle ≤ 35–40 ms and re block ≤ 1.5–1.8 s not reached; no Chrome comparison. Q4 callbacks/find/findIndex/map/filter parked; upstream 2026.52 not fully merged; A1/legacy flags remain. 0.4.5–0.4.9 functional limitations remain: Ozon antibot placeholder, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, PWA without push/background sync/WebAPK, TenVault read-only after confirmation.
- APK: `limes-0.5.0-arm64.apk` — 95,182,993 bytes (90.8 MiB), versionCode 40, versionName 0.5.0, SHA-256 `9ecfabe808e659312b6b2c77cefeacb55bfdfd658d03fe109c5fbbca12fe1222`; izzy `limes-0.5.0-izzy-arm64.apk` — 95,182,521 bytes (90.8 MiB), versionCode 1036, versionName 0.5.0-izzy, SHA-256 `c40964e6ccec85a59147c2c3e671345c978def00d07576148556c48c565f3305`; same TenLux certificate; installs over 0.4.9 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.5.0 (versionCode 40).
- Built from `release/0.5.0` @ `810c09cadd98368f915e495584f5eb77b3be3465` (on top of 0.4.9); signed standard and izzy builds: standard `BUILD SUCCESSFUL` 6m 42s, izzy 1m 10s.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6, 0.4.7, 0.4.8, 0.4.9 and 0.5.0 patch series are not yet published here.

## 0.4.9 — 2026-12-24

Русская версия: [docs/release-notes-0.4.9-ru.md](docs/release-notes-0.4.9-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.9 — a performance-and-fixes release on top of Limes 0.4.8: **no new features**, only faster existing paths and fixes; the WebGPU layer moved to the next release. On the Moto G60s (signed 0.4.9, JIT): style-bench 717–815 → 402–490 ms (−35…−44%), getComputedStyle 126.7 → ~46–49 ms (−63%; remove 6000: 701.5 → 35.1 ms), Object.freeze/seal 1668 → 100 ms (−94%), Array.sort sort2 2273 → 971–1071 ms and reverse 415 → 11 ms, new RegExp(re) 112–128 → 32–38 ms (−70%), DOM-bench 313–330 → 260–273 ms; x500 102–105 fps; 0 crashes. Everything from 0.4.8, 0.4.7, 0.4.6 and 0.4.5 is included.

- **Style-bench: 717–815 → 401.8–490.1 ms (−35…−44%)** on the Moto (signed 0.4.9; 4 runs 490.1 / 422.2 / 472.2 / 401.8; median 447). A repeated CSSOM set of the same value is skipped before parsing and prepare/update: a memo of the last set in `DeclarationBlock` (property + text + `!important` + block revision).
- **getComputedStyle: 126.7 → ~46–49 ms.** The O(n²) invalidation after remove is gone: `live_from` no longer walks the departed chain for every removed node; a `departed_live_map` memo per transaction (1 file, +40). Signed phase 46.8–55.6, best 46.9; ≤35–40 target not met (~26–27 ms update + ~17 ms reads).
- **remove without the quadratic cost.** style update after remove 3000: 98.2 → 17.9 ms; 6000: 701.5 → 35.1 ms; min2 afterRemove 290.5 → 26.2 ms; first getComputedStyle 106.3 → 26–27.5 ms; `r27-remove` 37/37.
- **sort2: 2273 → 971–1071 ms (−53…−57%); reverse: 415 → 11 ms.** SortComparator (a direct comparator call with precomputed callee/executable/StackFrameInfo) + natural-run adaptive merge sort (MIN_RUN=32, binary insertion) + packed reverse; stability preserved; `r22-sort` 63/63.
- **sort1: 4096 → 3521–3878 ms (−5…−15%).** sort1 still does the same 41.6M comparisons; the cost per comparison is 100 → 85–91 ns; the ≤2.8 s target is not met; sort2 ≤1.6 s is met.
- **Built-in Objects: 30.8–33.0 → 24.4–28.2 s.** A wide range (device state); no Chrome comparison was made in this round, and we do not claim "caught up with Chrome".
- **RegExp: re.create 112–128 → 32–38 ms (−70%).** 4 upstream cherry-picks: a shared compiled-regex cache for `new RegExp(pattern, flags)`, direct `lastIndex` slots, replace matches at the first match, replacement-function arguments built in place; `r29-regexp` 59/59.
- **RegExp: exec/replace are within noise.** re.exec 889–1012 → 882–887 ms (−3…−10%), re.replace 1611–1800 → 1512–1589 ms (−4…−13%), regexp block 2.60–2.94 → 2.43–2.50 s; the ≤1.5–1.8 s target is not met — only the compile cache gave a clear win.
- **Object.freeze/seal: 1668 → 100 ms (−94%).** One shape + one descriptor-array copy instead of a configure-transition chain per property (`Shape::create_integrity_level_shape`): freezeOnly 836 → 58, sealOnly 832 → 42; `r30-freeze` 60/60.
- **obj.fields and obj.json got faster too:** 977 → 733 (−25%) and 837 → 654 (−22%) — fewer intermediate shape allocations and less GC pressure.
- **classList no-write:** a no-op `add` of an existing token is −40…−50% (8.2–10.6 → 5.2 µs/op), multi-token calls −10…−27%; `toggle` and normal add/remove are unchanged.
- **Events: the callback lives in the listener.** Upstream `2441b9c739` "Store Web IDL callbacks directly on event listeners": `IDLEventListener` is gone, fewer allocations per listener; −0…−10%, noise.
- **dom-bench: 313–330 → 260–273 ms** (two runs 260.3 / 273.0; third 307.0; median 273); the ≤280 target is met by the median; Q5a alone is not a ≥10–15% win, but there are no regressions.
- **Tests on signed 0.4.9:** r33-style 51/51, r32-dom 48/48, r23-cssom 52/52, r30-freeze 60/60, r29-regexp 59/59, r22-sort 63/63, r27-remove 37/37; on RC — r19-array 133/133, splice 55/55, TA 57/46/66/17; x500 102.2/105.1; `WEBGL-FENCE` with no timeouts/fallbacks; 0 FATAL/SIGSEGV/ANR.
- **Test262 — GO.** Full tc39/test262 (54,111) on the host LibJS build: 53,530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT; identical with JIT; 0 new failures/timeouts/crashes; 0 per-file differences vs baseline/upstream and between JIT/non-JIT; the 579 are the same set of unsupported features.
- **What is not in.** The WebGPU layer is moved (owner's decision; branches untouched); Q4 callbacks/`find`/`findIndex`/`map`/`filter` are parked (runtime specialisation was 2–3× slower than the JS builtins; the builtin-intrinsics wave is needed); A1/IDL are not in; F1-fast numeric was not enabled.
- **Limitations.** 0.4.9 is speed and fixes only, with no new features or interface changes. style-bench fluctuates 402–490 on one build; Moto only, the Tecno was not touched; the izzy APK was not launched on a device (apksigner/aapt2); PSS and a long soak were not measured; the Test262 GO is for candidate df72247a448, Q5b/Q5a (LibWeb) were tested on the device. Functional limitations of 0.4.5–0.4.8 remain.
- **Unofficial build.** Limes 0.4.9 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

- Known limitations: Moto only (signed 0.4.9, JIT); the Tecno was not touched and the izzy APK was not run on a device. style-bench fluctuates 402–490 ms on one build (signed runs 490.1 / 422.2 / 472.2 / 401.8, median 447; baseline 0.4.8 717–815) — quote ranges. getComputedStyle ~46–49 ms (target ≤ 35–40 not reached); sort1 3521–3878 ms (target ≤ 2.8 s not reached); sort2 971–1071 ms, reverse 11 ms; Built-in Objects 24.4–28.2 s vs 30.8–33.0 (wide spread, no Chrome comparison in this round, no parity claim); re.create 32–38 ms, exec/replace within noise, regexp block 2.43–2.50 s (target ≤ 1.5–1.8 s not reached); DOM-bench 260–273 ms (third run 307). Test262: GO on the candidate `perf/dom2-049 @ df72247a448` (not the final commit): 53,530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT out of 54,111, identical with and without JIT, 0 new failures; host x86_64 LibJS, not Android; the 579 failures are unsupported features, not regressions; Q5b/Q5a are LibWeb and are checked on the device (r33-style 51/51, r32-dom 48/48, r23-cssom 52/52). PSS was not measured; no long soak this round. Not in 0.4.9: the WebGPU layer (moved to the next release), Q4 callbacks/find/findIndex/map/filter (parked), A1/IDL (moved), F1-fast numeric; no new features. 0.4.5–0.4.8 limitations still apply: Ozon antibot placeholder, no Widevine/DRM, signed Mozilla XPI only, translation requires GMS, PWA without push/background sync/WebAPK, TenVault read-only after confirmation.
- APK: `limes-0.4.9-arm64.apk` — 93,054,821 bytes (88.7 MiB), versionCode 39, versionName 0.4.9, SHA-256 `fb484b4cc4aa8d1e5a00633eab17ed414eef59618c1570bf62b78ce0612357f9`; izzy `limes-0.4.9-izzy-arm64.apk` — 93,054,357 bytes (88.7 MiB), versionCode 1035, versionName 0.4.9-izzy, SHA-256 `ed5e915986ba4ff4165da60dede0c1f65b1d42d3a43d151a2ccb2866ed7806a8`; same TenLux certificate; installs over 0.4.8 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.9 (versionCode 39).
- Built from `release/0.4.9` @ `9b9dd6044eea979edf4cfedaf07c36fa6f2b30e4` (on top of 0.4.8); signed standard and izzy builds: standard `BUILD SUCCESSFUL` 6m 37s, izzy 1m 11s.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements (WebGL, TypedArray, Array and more).
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6, 0.4.7, 0.4.8 and 0.4.9 patch series are not yet published here.

## 0.4.8 — 2026-12-24

Русская версия: [docs/release-notes-0.4.8-ru.md](docs/release-notes-0.4.8-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.8 — a focused release on top of Limes 0.4.7: mid-array `splice` now moves the tail in bulk (200 insertions 5.4–5.8 → 0.2–0.3 ms, ×~20; the whole p5 7.1–8.0 → 2.3 ms on the Moto / 1.9 ms on the Tecno), CSSOM/style value parsing moved to Rust with a `cssText` early-out (style-bench on the Moto 1361 → 758 ms, −44%; `cssText` 352.8 → 55.0 ms, −84%), and the first host LibJS build ran the full Test262 (54,111 tests: 53,530 passed / 579 failed / 2 skipped / 0 timeout, 0 per-file differences from upstream). The side drawer now has “Benchmarks & tests” → https://tenlux.tech/limes/lab/. Everything from 0.4.7, 0.4.6 and 0.4.5 is included.

- **Array: mid-array `splice` — a bulk move.** The growth branch no longer shifts the tail element by element: `splice_packed_indexed_elements` does one `ptr::copy` of the tail and `copy_nonoverlapping` of the inserted items. `splice_mid_insert200`: 5.4–5.8 → **0.2–0.3 ms**; `p5` total: 7.1–8.0 → **2.3 (Moto) / 1.9 (Tecno) ms**; the p5 target (≤ 4 ms) is met.
- **Array semantics.** `r19-array` **133/133** (67 old + 66 new: `find`/`findIndex`, `splice-mid`), `splice` **55/55**, `ta-semantics` 57/57, `ta-nursery-sem` 46/46, `ta-lazybuf-sem` 66/66, `webgl-texbuf` 17/17; 0 crashes. A native `find`/`findIndex` was tried — slower than JIT-JS (70.3 vs 58.0 ms on the Tecno) — and rolled back; p4 stayed at 117/112 ms.
- **CSSOM: upstream `f2e11677c7`.** CSSOM property value parsing moved to Rust (`parse_declaration_value` → `parse_standalone_property_value`) instead of the C++ `web_css_style_map_parse` → `parse_css_value` round-trip; 9 files, +86/−76; the upstream `style-property-owner-quirks` test is reproduced in our set.
- **F2: `cssText` early-out.** If the same text is assigned through `cssText` and the declarations have not changed, `set_css_text` returns immediately without prepare/parse/replace; the cache is reset on any other change (`declarations_changed`, `set_declarations_from_text/from`, `setAttribute('style')`, adopt); 4 files, +45.
- **Style benchmark, Moto.** total **1361.1 → 758.2 ms (−44%)**; `cssText` **352.8 → 55.0 (−84%)**; opacityVar 141.8→94.9; opacitySame 101.6→64.4; colorVar 118.9→72.8; displayToggle 93.2→57.5; setProperty 112.5→69.0; opacityDetached 127.7→84.9; opacityOneEl 84.5→53.0.
- **dom-bench and getComputedStyle.** total **373.5 → 329.3 ms (−12%)**, style phase **124.5 → 90.4 (−27%)**; `getComputedStyle` is untouched — 126.7 vs 11.5 ms for the Chrome reference (that is 0.4.9). CSSOM tests **52/52** (26 new F2 checks); x500 103.2/104.8; 0 crashes/FATAL/ANR.
- **Test262: host LibJS build.** The first host `test262-runner` under x86_64 Linux — two runners, with and without JIT; the full tc39/test262 (HEAD `3bdf15a6e251`) was run, **54,111 tests**.
- **Test262 result.** **53,530 passed / 579 failed / 2 skipped / 0 timeout**; **0 per-file differences** from the upstream `libjs-data` reference — on both the JIT and non-JIT runner; 0 process/metadata/harness/runner errors.
- **Fix `2281b50a873`.** `test/staging/sm/String/replace-math.js`: was >60 s and a 10 s timeout → **0.0155 s**. Before the fix 53,529 / 579 / 2 / 1, after — 53,530 / 579 / 2 / 0. “Check the size of expanded replacements before allocation” is included in 0.4.8.
- **What the 579 FAILED are.** Unsupported features: source-phase imports 163, `import defer` 99, Promise keyed combinators 87, ArrayBuffer immutability 65, ShadowRealm 64, TCO 34, decorators 20, RegExp buffer-boundaries 8, AbstractModuleSource 8, other 32 (the `replace-math` timeout before the fix); 2 skipped — `Atomics.wait` with `CanBlockIsFalse`. Not regressions.
- **“Benchmarks & tests” menu.** The side drawer has a **“Benchmarks & tests”** item (RU: **«Тесты и замеры»**, `ic_article` icon) opening **`https://tenlux.tech/limes/lab/`** — the public Limes benchmark pages (WebGL, TypedArray, Array and more); RU/EN strings.
- **Honest about GPUScore.** The `_timingsEl` `TypeError` is a harness bug: Chrome 159 throws the same in the top wrapper; the real test runs in an iframe and works; our `iframe`/`blob:`/`srcdoc`/`document.write`/sandbox work. Nothing to fix; the core-test numbers are distorted by the harness and not usable for comparisons.
- **Local references.** Bitwise content in an iframe: **375 vs 272 ms (1.38×)**; Built-in: **32.29 vs 16.47 s (1.96×)**. We are still slower; “Bitwise 3× faster” is not our result. The GPUScore cycle 9.39 / 7.39 / 43.0 s vs Chrome 4.1 / 3.86 / 18.3 s is harness overhead and navigation, not JS test time.
- **What is not in.** Built-in: natural-run adaptive merge sort + packed `reverse` — `reverse` 412→10 ms, `sort2` 2227→~1476 ms, but total 30.88→30.54 s (1–4%, noise) → rolled back. B2/B3 are not in. The WebGPU spike (wgpu-native+naga, `WGPU_TRI_PASS` on the Tecno) is not in 0.4.8, only 0.4.9+; no WebGPU in the browser (Skipped).
- **Limitations.** “×20” is the `splice_mid_insert200` microbenchmark; style/dom — Moto only (the Chrome reference 162 ms is from the Tecno, not one-to-one); style-bench spread 1229–1481 / 735–894; the 5-minute soak and the full 0.4.7 set were not repeated; the Tecno was not in r23.
- **What Test262 does not mean.** It checks JS semantics, not DOM/CSS/Android; it ran on host x86_64, not Android; `test262-parser-tests`, `test-js`, `test-wasm` were not run; the 579 failures are unsupported features, not regressions.
- **0.4.7 / 0.4.6 / 0.4.5 are included.** Array fast paths, GC for heavy pages, swipe fix, WAM heuristic; full-resolution WebGL, JIT, nursery-lite, lazy `.buffer`; 0.4.5 functional limitations remain (Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, TenVault read-only).
- **Unofficial build.** Limes 0.4.8 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative and not an official Ladybird release.

- Known limitations: “×20” is `splice_mid_insert200` (200 mid-array insertions, 5.4–5.8 → 0.2–0.3 ms; p5 7.1–8.0 → 2.3/1.9 ms; p4 unchanged at 117/112 ms). Style/dom is Moto-only with a wide spread; `getComputedStyle` 126.7 vs 11.5 ms. The GPUScore `_timingsEl` TypeError is a harness page bug (reproduces in Chrome 159), so core-test cycle numbers are skewed and not used; local references show Bitwise 1.38× and Built-in 1.96× slower than Chrome 159 — there is no “faster Built-in/Bitwise” in 0.4.8. Bitwise/Built-in, `find`/`findIndex` and `getComputedStyle` are not accelerated; WebGPU is not in 0.4.8 (wgpu-native+naga spike is 0.4.9+ research only). Test262: 53,530 / 579 / 2 / 0 out of 54,111 on a host x86_64 LibJS build, 0 per-file differences from upstream; the 579 failures are unsupported features (source-phase imports, import defer, Promise keyed combinators, ArrayBuffer immutability, ShadowRealm, TCO, decorators, etc.), not regressions; parser tests/`test-js`/`test-wasm` were not run. No 10-minute soak (not repeated); the Tecno was not part of the CSSOM round; no crashes/FATAL/ANR. 0.4.5–0.4.7 limitations still apply: Ozon antibot placeholder, no Widevine/DRM, signed Mozilla XPI only, translation requires GMS, PWA without push/background sync/WebAPK, TenVault read-only after confirmation.
- APK: `limes-0.4.8-arm64.apk` — 93,036,965 bytes (88.7 MiB), versionCode 38, versionName 0.4.8, SHA-256 `e05f441030e0279825a7d10cb9d8e1b00beb69f4d38e1dee6e8d615802ea1e39`; izzy `limes-0.4.8-izzy-arm64.apk` — 93,036,493 bytes (88.7 MiB), versionCode 1034, versionName 0.4.8-izzy, SHA-256 `23c85d683afb3c1ac2a9b04e2fb34d0b2e0ec79c029a130dfa9e4b8f50912d1b`; same TenLux certificate; installs over 0.4.7 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.8 (versionCode 38).
- Built from `release/0.4.8` @ `e8da06cbebd573c3791ecb97cc4ddd8674e1e110` (on top of 0.4.7); signed standard and izzy builds: standard `BUILD SUCCESSFUL` 6m 33s, izzy 1m 15s.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements; the 0.4.8 side drawer has a “Benchmarks & tests” item that opens this page.
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6, 0.4.7 and 0.4.8 patch series are not yet published here.

## 0.4.7 — 2026-12-24

Русская версия: [docs/release-notes-0.4.7-ru.md](docs/release-notes-0.4.7-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.7 — a focused performance-and-fix release on top of Limes 0.4.6: faster Array operations (bulk `splice`, packed `includes`/`lastIndexOf`/`unshift`), a GC with an adaptive ceiling for heavy pages, a touch fix so swipes no longer open links, and a WAM probe heuristic. Everything from 0.4.6 and 0.4.5 is included.

- **Array: `splice` — bulk move.** The tail shift in the packed fast path is now one `core::ptr::copy` with the tail cleared; p1 Sieve: 19.7 → 1.3–1.7 s (10–15×), the whole microbench: 20.6 → 2.0–2.3 s. Before the fix: ~1.8 billion element-by-element moves per iteration.
- **Local Array test.** GPUScore-compatible scenario: Tecno 70.3 → 8.16 s (×8.6); Moto 50–82 → 10.79 s; Array page start 19.9 → 2.47 s (r16) and 3.16 s (r17, Moto), 1.0 s (Tecno). The full 0.4.7 Overall was not re-measured.
- **`includes` and `lastIndexOf`.** Packed fast paths (SameValueZero / IsStrictlyEqual): `includes` 162.6 → 24.9 ms (Moto) / 23.0 (Tecno), `lastIndexOf` 189.7 → 15.6 / 14.4; p4 430 → 122 / 111 ms (Chrome 159 reference — 47). `find`/`findIndex` 58–64 ms are untouched.
- **`unshift`.** One `ptr::copy` to the right plus copying the arguments in: 126.5 → 0.6 ms; p5 141 → 7.7 / 7.0 ms (Chrome reference — 3); `shift` 0.6; `splice-end` 0.4; `splice(mid,0,…)` 5.3–5.8 ms is left as is.
- **Array semantics.** New `r17-array` — 67/67 on Moto and Tecno (includes/lastIndexOf: SameValueZero/NaN/−0/fromIndex/holes/sparse; unshift: many args, holey/sparse, frozen/preventExtensions/non-writable length → TypeError, subclass, 3000+100); `splice` — 55/55; `ta-semantics` 57/57, `ta-nursery-sem` 46/46, `ta-lazybuf-sem` 66/66, `webgl-texbuf` 17/17.
- **`_timingsEl` is a page bug.** `TypeError: … appendChild on null "_timingsEl"` in GPUScore reproduces in Chrome 159 on the Moto with the same stack; the real test runs in an iframe. The engine fixed nothing there — and it does not affect the result.
- **GC for heavy pages.** In `LibGC/Heap.cpp` the ceiling is now `max(fixed_max, 2 × live_cell_bytes)`: on pages with 68–105 MB live the GC no longer fires every 16 MB; for a small heap (x500) behaviour is unchanged.
- **GC numbers.** Moto GPUScore, 130 s: threshold 204 MB, 99 collections / 3.79 s = 2.9% of the time with 1752 MB allocated. Google scroll: 12 collections / 971 ms → 7 / 572 ms (threshold 40–43 MB). The price: PSS on heavy pages can be higher by ~100–150 MB; one pause is still 100–160 ms.
- **x500 and the soak.** Moto 103.4 / 105.0; Tecno 110.3 / 107.2. 5-minute soak, Moto: median 102.8, mean 101.9, p5 94.9, min 2.0 (a short pause), max 111.2, n=296; GC 4.1% (2379 collections, 12.45 s / 300 s), 0 lazybuf materialisations, 0 crashes. The 10-minute soak was not run.
- **Swipe regression (P0) is fixed.** Slop is measured from `ACTION_DOWN`; UP beyond slop is a `touchcancel`, not a `touchend`; a short fast swipe flushes wheel/fling; a tap during inertia does not click; pinch UP → `touchcancel`; a single tap works.
- **The Tecno quirk.** A 60 ms flick arrives as DOWN + UP with no MOVE at all; follow-up `8fcbd16d8be` checks UP relative to slop from the down point. Slow 4000/1500, normal 300, flick 60/120 + tap: click=0, scroll grows; single tap: click=1.
- **Google.** Tecno: a series of swipes did not leave the page; a tap on a result opened `club.dns-shop.ru` (confirmed by the WAM probe). Moto: swipes did not leave the page; a tap opened an EtchDroid card (URL not checked). On 0.4.6 a slow 4000 ms swipe gave click=1 (link=13). FATAL/ANR — 0.
- **WAM heuristic.** If “none” arrives more than 800 ms after the probe started (busy main thread), no retries are scheduled; fast pages keep both retries; the auto-probe after a URL change moved 900 → 1500 ms; ok/none/error logic and the PWA manifest are unchanged.
- **WAM numbers.** GPUScore Moto: `probe-timeout` 0 (was 1–2), 9 probes over 130 s versus 18 over 150 s; Tecno: 0, 8 probes. `tenlux.tech/limes` — none with retries 0/1/2; `en.wikipedia.org` — ok, manifest “Wikipedia”.
- **Checks.** r17-array 67/67, splice 55/55, ta-semantics 57/57, ta-nursery-sem 46/46, ta-lazybuf-sem 66/66, webgl-texbuf 17/17 (Moto and Tecno); x500; 5-minute soak; swipe matrix on Moto and Tecno; 0 crashes/FATAL/ANR/WebContent deaths.
- **What is not in 0.4.7.** Bitwise (7.8–11.6 s) and Built-in (38–59 s) are not accelerated: JIT call IC/inlining and `try/catch` support are 0.4.8+; `find`/`findIndex` 58–64 ms; no WebGPU (Skipped); the 0.4.7 Overall was not re-measured; Test262 not run; pinch not tested on a device; no 10-minute soak.
- **0.4.6 and 0.4.5 are included.** Full-resolution WebGL, JIT, GC tuning, nursery-lite and lazy `.buffer` are preserved; the functional limitations of 0.4.5 remain (Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, translation requires GMS, TenVault read-only).
- **Unofficial build.** Limes 0.4.7 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative and not an official Ladybird release.

- Known limitations: “×8” is the local Array test on the Tecno (70.3 → 8.16 s; Moto 50–82 → 10.79 s); the full 0.4.7 GPUScore Overall was not re-measured and the full site was not run. We are still slower than the Chrome 159 reference on p4/p5/Array, bitwise (7.8–11.6 vs 0.87 s) and built-in (38–59 vs 17.8 s); bitwise/built-in are not in 0.4.7 (JIT call IC/inlining and `try/catch` are 0.4.8+); `find`/`findIndex` 58–64 ms; `_timingsEl` is a GPUScore page bug (reproduces in Chrome 159); pinch was not tested on a device; PSS may be higher by ~100–150 MB on heavy pages (estimate); a long Tecno generic run with adaptive GC was not measured separately; 10-minute soak not run (5-minute only); no WebGPU (Skipped); Test262/host tests not run. 0.4.5/0.4.6 limitations still apply: Ozon antibot placeholder, no Widevine/DRM, signed Mozilla XPI only, translation requires GMS, PWA without push/background sync/WebAPK, TenVault read-only after confirmation.
- APK: `limes-0.4.7-arm64.apk` — 93,014,585 bytes (88.7 MiB), versionCode 37, versionName 0.4.7, SHA-256 `c0617ebdf6e4a1606b553276cf440e4db5676de2e9db129c5436892a0b98aeea`; izzy `limes-0.4.7-izzy-arm64.apk` — 93,014,125 bytes (88.7 MiB), versionCode 1033, versionName 0.4.7-izzy, SHA-256 `889b2b666eeacc47f3d8248a63f99c6aa1132f948c444f0e2ad8527a60f050b6`; same TenLux certificate; installs over 0.4.6 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.7 (versionCode 37).
- Built from `release/0.4.7` @ `83a5f8ecfa8e01b040567675bd5217b6275c07f1` (on top of 0.4.6); signed standard and izzy builds: standard `BUILD SUCCESSFUL` 4m 55s, izzy 1m 09s.
- Public benchmarks: [Limes Bench](https://tenlux.tech/limes/lab/) — public tests and measurements.
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6 and 0.4.7 patch series are not yet published here.

## 0.4.6 — 2026-12-24

Русская версия: [docs/release-notes-0.4.6-ru.md](docs/release-notes-0.4.6-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.6 — a performance release on top of Limes 0.4.5: full-resolution WebGL up to 104–105 fps on the Moto G60s (AHardwareBuffer + GPU fence, no CPU copy), a JavaScript JIT on Android, a shorter GC, a bump arena for small ArrayBuffers and a lazy `.buffer` with direct read. Everything is on by default and can be rolled back with kill-switch files. Everything from 0.4.5 and earlier is included.

- **Full-resolution WebGL.** A frame now goes from the GPU to Skia through an AHardwareBuffer: ANGLE GLES → AHB → EGLImage/VkImage, with no `glReadPixels`, row flip, CPU upload or raster copy. No DPR cap: the canvas keeps its full resolution (1080×2285 at DPR 2.5).
- **A GPU fence instead of `glFinish`.** `glFlush` → EGL native fence → `VkSemaphore` → `GrDirectContext::wait`; the CPU does not wait for the GPU. Three rotating AHBs; CPU-wait fallback and `glFinish`/CPU rollback are in place. `flush`: 10.8 → 3.25 (MVP with `glFinish`) → 0.2 ms; raster copy: 3.4 ms → ≈15–25 µs.
- **WebGL numbers.** x150: 37.7/36.4 → 102.5/101.3 at the fence stage (120.0 in the final build); x500: 28.6–28.7 → 36.9–39.3 (then JS/JIT/GC); 120 Hz `cssanim` — 119.0 final, no regression. Orientation, alpha pm1/pm0, preserveDrawingBuffer→CPU, readPixels/toDataURL and the resize drill were verified.
- **A JavaScript JIT on Android.** `ENABLE_JS_JIT=ON`: the ARM64 Rust JIT runs under the stock `RendererSandboxAndroid` (RX allowed, W+X forbidden), with no sandbox disabled. x500: 47.3/47.6 → 69.2/68.7 fps; `lab mulonly` 7.89 → 2.00 ms, `jsmath-noalloc` 10.38 → 2.30 ms. `js-jit-off.flag` brings back 47.8.
- **A short GC pause.** `ArrayBuffer::finalize` no longer frees the backing store inside stop-the-world — freeing moved to the cell destructor during incremental sweep. Pause 10–14 → 1.6–2.6 ms; finalisation phase 8.3–11.6 → 0.34–0.71 ms.
- **GC tuning.** A fixed 16/16 MB threshold (the adaptive one crept to 25–46 MB with 26–49 ms pauses), a 2 ms sweep slice, up to 96 warm small slabs, an inline cached view (alloc16 1475 → 1289 ns) and a 16 KiB external-memory batch. GC share: 12.1% → 4.3–4.5%.
- **nursery-lite.** A bump arena for small ArrayBuffer data (up to 1 KiB) inside the primitive-storage cage: 1 MiB chunks (up to 16), dead buffers are not freed one by one. x500 medians 74.6 → 88.6; 5-minute soak 86.4; GC time −48%; PSS 140.5 MB; `ta-nursery-sem` 46/46.
- **Lazy `.buffer`.** `new Float32Array(len)` and `new Float32Array([...])` create no ArrayBuffer cell and no GcWeak until `.buffer` is requested; the TypedArray owns the storage. `.buffer` materialises an ArrayBuffer in the TA's realm and moves the storage without copying; identity, cross-realm and FinalizationRegistry work.
- **Direct read for WebGL.** `bufferData`/`bufferSubData`/`texImage2D`/`texSubImage2D`/`uniform*` read bytes straight from the lazy TypedArray. In x500 (16 s warm-up + 20 s window) and the 5-minute soak there were **0 materialisations**. `ta-lazybuf-sem` 66/66, `webgl-texbuf` 17/17.
- **The x500 record.** Windows 103.3/105.1; 5-minute soak: mean 104.5, median 105.0, min 91.3, max 112.9. Prod candidate with no flags: 104.1 and 105.2; 10-minute soak: median 104.9, mean 104.2, min 78.4 (two short dips), max 112.5. About 3.7× faster than our CPU path.
- **x150 and 120 Hz.** x150 — 120.0 (115.0–120.2), the rAF ceiling; 120 Hz `cssanim` — 119.0 (118.0–119.2).
- **Everything on by default.** The release JIT build enables the JIT, typed-array fast paths, GC/alloc tuning, nursery-lite, lazy `.buffer`, shared AHB and the GPU fence with no flags at all. The non-JIT build keeps the old behaviour (x500 28.3 without flags; 50.3 with explicit JS flags).
- **Kill-switches (x500, median).** `js-lazybuf-off.flag` → 90.0; `js-nursery-off.flag` → 86.9; `js-jit-off.flag` → 47.8; `webgl-fence-off.flag` → 53.8; `webgl-shared-off.flag` → 34.8; default 104–105. The files live in `/sdcard/Android/data/tech.tenlux.ladybird/files/` and are read once per process; there is no UI toggle yet.
- **10-minute soak.** Median 104.9, mean 104.2, max 112.5, n=597; GC 4.3% (25.84 s / 600 s), PSS 149.8 MB, 0 materialisations, 0 errors/crashes, `gpu_waits=63480`, `cpu=0`, `timeouts=0`, `fallbacks=0`. Two short dips: 82.0 and 78.4 fps.
- **Checks.** `ta-semantics` 57/57, `ta-nursery-sem` 46/46, `ta-lazybuf-sem` 66/66, `webgl-texbuf` 17/17, `webgl-contextloss` (multi-canvas) 11/11; WebGL correctness: anim, alpha, preserve, resize (60 allocations, 7 sizes, 0 fallbacks).
- **Real sites.** tenlux.tech (/, /limes/, /tenlux/, /support/), en.wikipedia.org, threejs.org — fine. vk.com — 4/5 (one transient “PAGE CRASHED”, did not reproduce). youtube.com — slow first load (dark screen 20–30 s; fine at 40 s and on repeats; also happens with `js-jit-off`, not a regression). Input/scrolling were not tested.
- **Honest caveats.** This is the `webgl3d`/`webgl3d-lab` test benchmark on one Moto G60s (1080×2460, DPR 2.5); numbers depend on the device and heat and are not a promise for every site. Test262/host tests were not run (no host build); the WebGL context-loss hook is not implemented; there is no UI toggle; PSS +9–11 MB (TA cell +56 B); the crash reporter cannot write in the sandbox.
- **0.4.5 and earlier are included.** The functional limitations of 0.4.5 still apply (Ozon antibot, no Widevine/DRM, extensions are signed Mozilla XPI only, translation requires GMS, TenVault is read-only). Unofficial build on the Ladybird engine; not affiliated with the Ladybird Browser Initiative.

- Known limitations: the 104–105 fps x500 / 120 fps x150 figures are from the synthetic `webgl3d`/`webgl3d-lab` benchmark on one Moto G60s and depend on device/heat (not a promise for every site); the 10-minute soak has two short dips (min 78.4 fps); Test262 and host tests were not run (no host build / vcpkg / test262 checkout); WebGL context loss is untested (`WEBGL_lose_context` is not implemented); no UI toggle — kill-switch files only; PSS +9–11 MB (TypedArray cell +56 B); one documented `unsafe` block deriving `Vm` from the realm cell; vk.com 1 transient failure in 5; YouTube slow first load (also with the JIT off); manual input/scrolling not tested; the crash reporter cannot write in the sandbox. 0.4.5 limitations still apply: Ozon antibot placeholder, no Widevine/DRM, signed Mozilla XPI only, translation requires GMS, PWA without push/background sync/WebAPK, TenVault read-only after confirmation.
- APK: `limes-0.4.6-arm64.apk` — 93,018,513 bytes (88.7 MiB), versionCode 36, versionName 0.4.6, SHA-256 `43b789f5105992a5b1d7ba3bb47aa598d6f038a812b4cc5b63c9c099dc3bc0c9`; izzy `limes-0.4.6-izzy-arm64.apk` — 93,018,061 bytes (88.7 MiB), versionCode 1032, versionName 0.4.6-izzy, SHA-256 `06c7c2529a96c627fc7a55ac2483f75c8b9b8332844d16d2df046687085b919b`; same TenLux certificate; installs over 0.4.5 with data kept; 45 native `.so`; `assets/ladybird-assets.zip` present in both; the APK grew from 87.7 to 88.7 MiB.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.6 (versionCode 36).
- Built from `release/0.4.6` @ `d455da6da54b40d19c7b26c9113debeb06dd7908` (base `8cfd22793b252c8e8362ed5ea5b73f653d4f1e42`, 0.4.5, `renderer-v2`); the signed standard/izzy RC smoke on the Moto G60s: x500 103.2 and 106.8 fps (two 20 s windows), x150 120.0, `ta-semantics` 57/57, 0 materialisations, 0 crashes; the full r13 validation (10-minute soak median 104.9, semantics/texbuf/multi-canvas, kill-switches) ran on the prod candidate with the same code.
- Public patch series: `patches/` in this repository still covers 0.4.5 (46 patches); the 0.4.6 patch series is not yet published here.

## 0.4.5 — 2026-12-21

Русская версия: [docs/release-notes-0.4.5-ru.md](release-notes-0.4.5-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.5 — a feature release on top of Limes 0.4.4: extension action popup and AMO updates, Russian extension prompts, Share/Copy address, tab search/groups/pins, dark theme for sites, PWA install with offline fallback, on-device ML Kit translation (ru ⇄ en) with a single “Languages” screen, the TenVault 0.1.15+ password bridge, and bookmark import/export.

- **Extension action button in the bottom bar** appears when an enabled and loaded extension has a `browser_action`/`action` with a popup. The popup opens as an overlay above the page and closes with Back or a tap on the scrim; the page underneath stays alive. The uBlock Origin 1.77.4 popup paints in the default GPU mode (verified on the Moto in the B1 branch).
- **Updates via AMO API v5.** The Extensions screen checks addons.mozilla.org by itself on open (throttled) and via the “Check for updates” button. When a newer version is found: “Update available for X…” → “Update” downloads a **Mozilla-signed XPI** and hands it to the standard install/update prompt. Verified live: uBlock Origin **1.77.2 → 1.77.4**.
- **`can_review` / review statuses:** an extension that the engine asks to re-approve shows “Not loaded” with the reason and a “Check” button → re-approval prompt.
- **Extension prompts in Russian.** Install, update, permission and notice strings from the engine are localized (exact RU strings; unknown strings fall back to English). The optional-permissions prompt works and is remembered: the same permission is not asked twice.
- **Small fixes:** the vague extension catalog error toast is fixed; extension descriptions follow the UI language rather than the system language.
- **What the popup does not do yet:** fixed card size (no auto-size), no visual badge or custom icon, `onClicked`-only extensions are not dispatched, `page_action` is not included, content refreshes on resume/tab switch/button tap, square corners. **CRX and Chrome Web Store are still not supported** — signed Mozilla XPI only.
- Share now sends **title + URL**, not a bare link — chats get a readable line.
- New menu item **“Copy page address”**: one tap, no Share dialog.
- On an empty/start page Share and copy no longer send junk — a clear toast is shown instead.
- **Failed download:** a failure notice plus the progress card is removed (it could previously hang until the 10-minute timeout); toast “Couldn't download “…”. Retry in Downloads”.
- **Page load failure:** a short toast “Couldn't load the page: host” for the active tab; the engine error page stays underneath.
- Fixed the download notice timeout leak (a dangling timer after the card was dismissed / the activity was destroyed).
- **Tab search**: a substring of the title **or** URL, case-insensitive. Private tabs never appear in search. Lazy/restored tabs are searched **without loading them** — no memory is spent on tabs you did not open.
- **Groups and pinned tabs**: sections “Pinned → groups → Others” in exactly that order. Create, rename and delete a group, move a tab between groups, pin tabs. All of it **persists across launches** (SessionStore). Private tabs are never grouped — always in “Others”, never written to the session.
- Group creation and persistence across restart were verified on the Moto; group rename/delete, empty names and long lists were covered on the branch and by unit tests (15 group tests, 9 search tests).
- A global toggle in Settings (off by default — nobody's eyes get broken by an update) plus a per-site “Same as settings / Always dark / Always light”.
- The theme is applied by the engine before paint, **without a restart**: flip it and see it immediately. Photos are not inverted, pages with their own dark theme are left alone.
- Verified on the branch (Tecno, Android 14); the 0.4.5 smoke on the Moto covered the global toggle, the toasts and state persistence. There is no automatic site-theme probing; the per-site key is the exact host (IDN domains — punycode).
- **“Install app”** for sites with a valid manifest; for sites without a manifest — an honest “Add to home screen” (a shortcut, not an app).
- **Standalone window without an address bar**: theme, background and icons from the manifest (including maskable), minimal-ui is supported, scope is enforced — external links open in Limes, not inside the PWA; a splash on launch. Install, shortcut and launch were verified on the Moto in the B6 branch; the release-build smoke covered the install sheet.
- **Offline.** Service workers already worked in 0.4.4 — new in 0.4.5 are the installed-PWA shell and the offline fallback. An installed PWA with a service worker opens offline from cache (verified on the branch: server killed, cold relaunch from the home-screen icon). For sites without a SW and for regular tabs on a network error there is a “No connection to the site” page with “Retry” and “Open in Limes”.
- The install-sheet hint is honest and site-dependent: “Offline works: the site uses a service worker” or “Offline — if the site uses a service worker”.
- Certificate errors are not masked: a bad chain still shows the engine page, and “Retry” does not pretend to help. Push, background sync and WebAPK are **not supported**.
- **On-device translation of selected text** (ML Kit, ru ↔ en): long-press → “Translate selection”, plus a menu item. An overlay with the translation, direction switch and copy; the page text and layout are untouched. Long-press selects a word (engine behaviour); the menu item uses the current selection.
- **Settings → “Languages”** — one screen instead of two (“Language” and “Page translation”): interface language (System / English / Русский) and the language packs “Russian → English” and “English → Russian” with live statuses.
- The **“Download the missing one”** button (one pack missing) and **“Download both (Wi‑Fi)”** (both missing): packs download one at a time, over Wi‑Fi only, and the chain stops on the first error.
- Once downloaded, translation works **without network**: verified in airplane mode (Wi‑Fi and mobile data off) — “weather” → “погода”.
- **GMS is required** (Google Play services): ML Kit ships without a bundled model and there is no cloud fallback. On the Moto smoke the “Languages” screen was verified; actual translation and offline were verified on the B7 branch. The “both packs missing” scenario and the “Download both” button are compiled and code-reviewed but were not exercised on a device: after deleting the pack, GMS on the Moto kept reporting the EN pack as downloaded.
- **Settings → “Password source for websites”**: “Local storage” (default) or **TenVault** — “Fill after confirmation in TenVault, access for 60 s; saving from forms is still local only”. The bridge is **off by default**.
- Requires **TenVault 0.1.15+** installed (it carries the bridge and the pinned TenVault certificate). Limes only accepts TenVault signed with its release key; third-party apps are denied.
- Flow: focus a password field → the “Password” pill → TenVault confirmation screen “Limes is requesting passwords from TenVault” with the site address, matching logins (passwords hidden) and “Deny” / “Allow for 60 s”. Only entries matching the site origin are shown: foreign domains, lookalike addresses and Android-app entries are filtered out.
- “Allow for 60 s” → the “Fill password” sheet lists only matching logins → tap → login and password are filled, toast “Login and password filled in. Sign in when you're ready.”, no auto-submit. “Deny” → nothing is filled and no sheet opens. The lease is revoked after the fill.
- Verified on the Moto E2E with TenVault 0.1.15 (a side-by-side `…b8bpin` build signed with the same release key and the same bridge code; the owner's installed TenVault 0.1.14 was not touched): allow → 60 s → fill, deny → no fill, third-party probe denied 5/5, no secrets in logcat, FATAL/ANR — 0.
- **Read-only from TenVault.** Saving new passwords from forms still goes to the Limes local vault. Locked vault, expired lease and revoke on backgrounding were covered in the B8b branch and by unit tests (28 `TenVaultBackendTest` tests).
- **Settings → “Bookmarks”** (and the “Import and export…” item in the bookmarks sheet): a list with delete, “Import” and “Export” through the system file picker (SAF).
- Formats: **JSON v1** (native, lossless) and **Netscape HTML** (understands bookmarks from other browsers). On import — “merge” or “replace” with confirmation; the report shows how many were added, updated and skipped (invalid URL, duplicate, etc.).
- Passwords are unchanged: local password export/import (encrypted JSON by default, plain JSON/CSV only after a warning) already existed in Limes.
- The Rust MediaCodec core is replaced with the crates.io crate **tenlux-mediacodec 0.5.0-alpha.3** behind thin adapters. MediaServer, the registry/blacklist/producers and the FFmpeg fallback stay in place; the codec set is the same — H.264, H.265, VP9, AAC, no new formats.
- Host tests: 80 adapter tests + 211 MediaServer tests (including the 0.4.1 audio fallback), clippy/rustfmt clean. H.264+AAC playback works on the Moto (smoke).
- **H.265 caveat:** full-stream parity on the Moto was not demonstrated — the vendor decoder emitted only the last frame through both the old and the new core; we do not claim “the whole stream works”. The extra I420 copy costs about **+0.43 ms/frame at 720p** (branch measurement; 4K not measured).
- Service Worker helper slots extended to WebContent8..15; IME guards added for the extension popup and page restore.
- **0.4.4:** no orphan WebContent1 after a long SAF session; the User-Agent carries the Limes product token (now `Limes/0.4.5`) and keeps Chrome/159.0.0.0 Mobile.
- **0.4.3:** AMO catalog card, developer toggle “Allow unsigned extensions (for developers)” (off by default), icons and descriptions from `manifest.json`.
- **0.4.2:** WebExtensions on Android — SAF install of signed Mozilla XPI, uBlock Origin, 16 WebContent slots, prompt routing, pending XPI cleanup.
- **0.4.1:** Russian TLS certificates (Russian Trusted Root CA / Sub CA 2024) — **already in 0.4.1, not new**; rendering, OTP input, audio and other fixes.
- **0.4.0:** the Limes base on the Ladybird engine (2026.51) and everything that went into it.

- Known limitations: Ozon antibot placeholder remains a known limitation (separate anti-bot/fingerprint task); RuStore — 0.4.4 is separately in moderation there and 0.4.5 is not published on RuStore; extensions only signed Mozilla XPI by default (unsigned only with the developer toggle, off by default; Chrome Web Store/CRX unsupported; popup limits: fixed card size, no badge, `onClicked`-only/`page_action` not covered; `update_pending` not observable in the UI); translation requires GMS and the “both packs missing” prompt was not exercised on a device; PWA push/background sync/WebAPK unsupported; TenVault bridge requires TenVault 0.1.15+, off by default, read-only, E2E with a side-by-side 0.1.15 build; MediaCodec H.265 full-stream parity not demonstrated and +0.43 ms/frame at 720p; Widevine/DRM unsupported; the APK is about 92 MB.
- APK: `limes-0.4.5-arm64.apk` — 91,995,845 bytes (87.7 MiB), versionCode 35, versionName 0.4.5, SHA-256 `36162d3536c623ddefafcd45f19b3e750c32c85e11e09ba35b33d57dddd174ad`; izzy `limes-0.4.5-izzy-arm64.apk` — 91,995,381 bytes (87.7 MiB), versionCode 1031, versionName 0.4.5-izzy, SHA-256 `ca656441d051f1651895a1895df6ca8402a767a332753a491dd50e785cf637e1`; same TenLux certificate; installs over 0.4.4 with data kept; 45 `.so` (44 + `libtranslate_jni.so`); `assets/ladybird-assets.zip` present in both.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.5 (versionCode 35).
- Built from main `renderer-v2` @ `8cfd22793b252c8e8362ed5ea5b73f653d4f1e42` (tree `32240767768c0dbfca3d4054cd7f56d7aea03190`); Moto G60s: 0.4.5 smoke 20/20 on the integration RC and B8b E2E PASS on the final artifacts (the final APKs differ from that RC only by the embedded commit SHA in `liblagom-webview.so`); 81 Kotlin unit tests, 80 + 211 Rust host tests.
- Public patch series: **46 patches** on upstream release/2026.51 base `6ba5e96cb7` — 0001–0034 unchanged (through 0.4.4), 0035–0046 add 0.4.5 step by step (i18n extension prompts, AMO auto-update, share/toasts, bookmarks import/export, tab search/groups/pins, force-dark, extension action popup, PWA/offline, tenlux-mediacodec 0.5.0-alpha.3, release bump, ML Kit translator + Languages, pinned TenVault bridge client); `git am --keep-cr` reproduces the 0.4.5 production tree `b1a56b96a1ea0ffdbc6451d9cb43b1803968ad86`. New 0.4.5 tests are not part of the public series (the 8 test-only paths are absent), so the result is the production tree, not the full branch tree `32240767768c0dbfca3d4054cd7f56d7aea03190`; tests already published in 0001–0034 are kept. Clean source snapshot: the `source` branch, also attached as `limes-0.4.5-source.tar.gz` to release v0.4.5.

## 0.4.4 — 2026-12-21

Русская версия: [docs/release-notes-0.4.4-ru.md](release-notes-0.4.4-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.4 — a browser-polish release on top of 0.4.3: no orphan WebContent1 after a long SAF session, User-Agent `Limes/0.4.4`.

- **No more orphan WebContent1 after a long SAF session.** Root cause: stale `boundName` + resume rebind spawning a helper without an IPC transport. Inactive bindings are released; only `Process::spawn` creates helpers; real-death recovery unchanged. Verified on Moto G60s: after a long SAF flow no extra WebContent1; VK/Google AI/example PASS.
- **User-Agent `Limes/0.4.4`, Chrome/159 Mobile kept.** `ENGINE_NAME` = `Limes`, `CMakeLists.txt` project VERSION 0.4.4 → `BROWSER_VERSION`; UA carries `Limes/0.4.4` and keeps `Chrome/159.0.0.0 Mobile` (with Safari) — Google AI Mode still works.
- All 0.4.3 extensions polish (AMO catalog card/links, unsigned developer toggle off by default, icons/descriptions from manifest), all 0.4.2 WebExtensions features (SAF install of signed Mozilla XPI, uBlock Origin 1.77.4, 16 WebContent slots, prompt routing, pending cleanup) and all 0.4.1 fixes are included.
- Verified before release on the Moto G60s: no orphan WebContent1 after a long SAF flow; User-Agent check (`qa-ua.html`) shows `Limes/0.4.4` and `Chrome/159.0.0.0 Mobile`; VK, Google AI Mode and example.com pass. Installable over 0.4.3 with data kept.
- Known limitations: Ozon antibot placeholder remains a known limitation (separate anti-bot/fingerprint task); RuStore 0.1.2 still in moderation; extensions only signed Mozilla XPI by default (unsigned only with the developer toggle, off by default; Chrome Web Store/CRX unsupported; permission prompt live flow, can_review/review and pending cleanup not verified instrumentally); Widevine/DRM is not supported.
- APK: `limes-0.4.4-arm64.apk` — 82,744,143 bytes (78.9 MiB), versionCode 34, versionName 0.4.4, SHA-256 `c38da765f4301455d9e25f56cb180fbdfbca08b920181c034b40731052ec210f`; izzy `limes-0.4.4-izzy-arm64.apk` — 82,743,695 bytes (78.9 MiB), versionCode 1030, versionName 0.4.4-izzy, SHA-256 `2e6058f1b1521dca7fdfd758811cc940fe8006fdf7415d48cbec2594d8701805`; same TenLux certificate; installs over 0.4.3 with data kept.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.4 (versionCode 34).
- Public patch series: **34 patches** on upstream release/2026.51 base `6ba5e96cb7` — 0001–0009 (0.4.0 reassembled), 0010–0026 (0.4.1 stepwise), 0027–0030 (0.4.2 WebExtensions), 0031–0032 (0.4.3 extensions polish), 0033–0034 (0.4.4 browser polish: UA Limes/version, safe resume helper reconcile, release bump); `git am --keep-cr` reproduces the 0.4.4 tree at `fbfd512877f` (tree `538b523ff4ba867fa8b48ae2ad7b658dd4d5bf5b`).

## 0.4.3 — 2026-12-21

Русская версия: [docs/release-notes-0.4.3-ru.md](release-notes-0.4.3-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.3 — an extensions-polish release on top of 0.4.2: AMO catalog links, unsigned-extension developer toggle, icons and descriptions from XPI manifests.

- **Extension catalog: addons.mozilla.org.** The Extensions screen now has a card/link **“Extension catalog — addons.mozilla.org”** (`https://addons.mozilla.org/ru/firefox/extensions/`), a link **“uBlock Origin on addons.mozilla.org”**, and a hint: *choose an add-on → download the `.xpi` → come back → Install from file…*. A warning reminds that only signed Mozilla XPI add-ons are supported and Chrome Web Store / CRX is not. AMO opens in a new Limes tab via `EXTRA_OPEN_URL_NEW_TAB` (`onNewIntent` / `onCreate`).
- **Developer toggle: allow unsigned extensions.** New toggle **“Allow unsigned extensions (for developers)”** with an `AlertDialog` warning; JNI `isAllowUnsigned` / `setAllowUnsigned` → Settings `extensions.allow_unsigned` persisted and `registry.set_allow_unsigned`. **Off by default.** With the toggle enabled, an unsigned `lbpilot.xpi` installs, works and survives a restart; with it disabled, an unsigned XPI is rejected. Signed uBlock Origin 1.77.4 installs as before.
- **Icons and descriptions from `manifest.json`.** For installed XPI add-ons the Extensions screen reads the icon and description from `manifest.json` inside the ZIP: `__MSG_key__` strings are resolved via `_locales/messages.json`, raster icons are preferred over SVG, and the fallback is a letter in a circle. Broken ZIP/manifest files do not crash the UI. uBlock Origin shows its red shield and the description “Finally, an efficient blocker…”.
- **Regression checks:** the VK modal passes (~24 s), example.com is OK, the uBlock toggle on/off works, and FATAL/ANR/SIGTRAP/VERIFICATION counts are 0.
- **WebExtensions on Android:** Settings → Extensions → **Install from file** (SAF) installs a signed Mozilla `.xpi`; enable / disable / remove / restart; real **uBlock Origin 1.77.4** blocks script, image and subdocument requests through `webRequest` / EasyList; **16 WebContent slots** (was 8) so background extension pages do not take the visible tab's slot; extension prompts from pages are routed to `ExtensionsActivity`; pending XPI files are cleaned up.
- **Russian TLS:** Russian Trusted Root CA and Russian Trusted Sub CA 2024 in `Base/res/certs/cacert.pem`.
- **Rendering:** first-quad guard (no stale-frame mosaic or noisy bands on Google AI Mode); Skia swapchain surfaces created/destroyed only on the frame thread and presentation swapchain replacement on the frame thread (no Skia SIGTRAP under IME resize, no “image shrinks / disappears after focus”); batched rounded blits flushed before rejected quad-plan runs (visible VK modal).
- **Input:** OTP digits with Yandex Keyboard and Gboard — digits inserted as typed input, cumulative digit preedit and Backspace one digit at a time, committed prefix kept when letters and digits alternate.
- **Stability and media:** stale ALooper notifier callbacks after unregister are ignored (no crash after VK login/redirect); audio output-error fallback in MediaServer; sticky/z-order reorder in the actual tree planning with restored planning tests.
- **Content blocker:** Yandex Market exception for the `adSystem` scriptlet — market.yandex.ru loads completely.
- Verified on the Moto G60s (clean profile): extension catalog card opens AMO in a new Limes tab; unsigned developer toggle off/on behaviour; unsigned `lbpilot.xpi` installs, works and persists across restart when enabled and is rejected when disabled; signed uBlock Origin 1.77.4 installs as before; uBlock icon (red shield) and description rendered from manifest; VK modal PASS (~24 s), example.com OK, uBlock toggle on/off, FATAL/ANR/SIGTRAP/VERIFICATION 0.
- Known limitations: only signed Mozilla XPI by default (unsigned only with the developer toggle, off by default, warning dialog); Chrome Web Store/CRX unsupported; permission prompt live flow, `can_review`/review, pending cleanup not verified instrumentally; Ozon antibot placeholder remains a known limitation (separate anti-bot/fingerprint task); orphan WebContent1 after a long SAF DocumentsUI session (~200 MB, separate LBSwap onResume bug, not fixed); RuStore 0.1.2 still in moderation
- APK: `limes-0.4.3-arm64.apk` — 82,740,455 bytes (78.9 MiB), versionCode 33, versionName 0.4.3, SHA-256 `b830c1d32f431e4855e054717e8866d3c0dc2b983ec05b37d078f33ad28cd94f`; izzy `limes-0.4.3-izzy-arm64.apk` — 82,740,003 bytes (78.9 MiB), versionCode 1029, versionName 0.4.3-izzy, SHA-256 `d437a757d3bd83698603f22b86a439e051adee34b4b14d3ea90d2675859fb970`; same TenLux certificate; installs over 0.4.2 with data kept.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.3 (versionCode 33).
- Public patch series: **32 patches** on upstream release/2026.51 base `6ba5e96cb7` — 0001–0009 (0.4.0 reassembled), 0010–0026 (0.4.1 stepwise), 0027–0030 (0.4.2 WebExtensions), 0031–0032 (0.4.3 extensions polish); `git am --keep-cr` reproduces the 0.4.3 tree at `3cade931fd9` (tree `d6a097c7a3ac77349fbb0aac303388adb87d3d4c`).

## 0.4.2 — 2026-12-21

Русская версия: [docs/release-notes-0.4.2-ru.md](release-notes-0.4.2-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.2 — a feature release on top of 0.4.1: WebExtensions arrive on Android.

- **Installing signed Mozilla add-ons.** Settings → Extensions → **Install from file** opens the system SAF file picker and accepts a signed Mozilla `.xpi`. The install dialog shows the add-on's name and version, the requested permissions and its signature; confirming installs the extension.
- **Manage extensions.** The Extensions screen lists installed add-ons and lets you **enable / disable / remove** them and **restart the browser**. Extension state is kept in the profile.
- **A real add-on works: uBlock Origin 1.77.4.** It installs from the signed Mozilla XPI, its filter lists load, and it blocks requests (script, image, subdocument) through `webRequest` / EasyList rules — verified on the device.
- **Room for extensions: the WebContent pool grows from 8 to 16 slots.** Background extension pages no longer take a slot away from the tab you are looking at. Busy slots are not reused, and pending XPI files left over from an interrupted install are cleaned up.
- **Extension prompts from pages are routed to the Extensions screen.** Prompts raised by a page (for example permission prompts) go to `ExtensionsActivity` instead of being lost or auto-accepted.
- Under the hood: an extension ownership predicate in LibWebView, the JNI `ExtensionsBridge`, the native `ExtensionsActivity` side, SAF install flow and prompt plumbing.
- **Russian TLS:** Russian Trusted Root CA and Russian Trusted Sub CA 2024 in `Base/res/certs/cacert.pem` (Sber, T-Bank, Alfa-Bank, VTB, RZD, Gosuslugi, Rosreestr, NSPK and more).
- **Rendering:** first-quad guard (no stale-frame mosaic or noisy bands on Google AI Mode), Skia swapchain surfaces created/destroyed only on the frame thread and presentation swapchain replacement on the frame thread (no Skia SIGTRAP under IME resize, no “image shrinks / disappears after focus”), batched rounded blits flushed before rejected quad-plan runs (visible VK modal).
- **Input:** OTP digits with Yandex Keyboard and Gboard — digits inserted as typed input, cumulative digit preedit and Backspace one digit at a time, committed prefix kept when letters and digits alternate.
- **Stability and media:** stale ALooper notifier callbacks after unregister are ignored (no crash after VK login/redirect); audio output-error fallback in MediaServer; sticky/z-order reorder in the actual tree planning with restored planning tests.
- **Content blocker:** Yandex Market exception for the `adSystem` scriptlet — market.yandex.ru loads completely.
- Verified before release (by the lead and testing subagents on the Moto G60s): signed Mozilla XPI install via Settings → Extensions → Install from file, enable/disable/remove/restart, real uBlock Origin 1.77.4 blocking script/image/subdocument via webRequest/EasyList; 16 WebContent slots; prompt routing; pending XPI cleanup; all 0.4.1 fixes.
- Known limitations: only signed Mozilla XPI add-ons (allow_unsigned=false, no dev toggle in UI); Chrome Web Store/CRX unsupported; extension permission prompt/review not verified live; Ozon antibot placeholder remains a known limitation (separate anti-bot/fingerprint task); orphan WebContent1 after a long SAF DocumentsUI session (~200 MB, separate LBSwap onResume bug, not fixed); RuStore 0.1.2 still in moderation;
- APK: `limes-0.4.2-arm64.apk` — 82,722,619 bytes (78.9 MiB), versionCode 32, versionName 0.4.2, SHA-256 `578937d867abf79bf71b9f06d67687b78eee18523adabd730092299bfff577ca`; izzy `limes-0.4.2-izzy-arm64.apk` — 82,722,167 bytes (78.9 MiB), versionCode 1028, versionName 0.4.2-izzy, SHA-256 `1342bdb1a852d16be725b80624e1c0cdcf0bffc425d4a905964457f8bece9a70`; same TenLux certificate; installs over 0.4.1 with data kept.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.2 (versionCode 32).
- Public patch series: **30 patches** on upstream release/2026.51 base `6ba5e96cb7` — 0001–0009 (0.4.0 reassembled), 0010–0026 (0.4.1 stepwise), 0027–0030 (0.4.2 WebExtensions: pilot, Phase 1, 16 slots + pending cleanup + bump, prompt routing); `git am --keep-cr` reproduces the 0.4.2 tree at `ab7375afc6d` (tree `f1a8a110dd82e506e24447da803b9e13353b3d89`).

## 0.4.1 — 2026-12-20

Русская версия: [docs/release-notes-0.4.1-ru.md](release-notes-0.4.1-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.1 — a compact bugfix release on top of 0.4.0: Russian TLS roots, the rendering glitches, keyboard OTP input, the VK login crash and audio output-error fallback.

- `Base/res/certs/cacert.pem` now includes the **Russian Trusted Root CA** and the **Russian Trusted Sub CA 2024**. This fixes certificate errors on Sber, T-Bank, Alfa-Bank, VTB, RZD, Gosuslugi, Rosreestr, NSPK and other Russian sites (21 of 128 checked hostnames now validate).
- **First quad guard.** The compositor no longer culls the first quad that covers the store (instead of always clearing the quad-plan store). This fixes the mosaic of stale frames and noisy background bands on Google AI Mode and similar pages.
- **Skia surfaces only on the frame thread.** Skia swapchain surfaces are created and destroyed only on the frame thread, and the presentation swapchain is retired and replaced on the frame thread. This fixes the Skia `SIGTRAP` when resizing under the IME and the “image shrinks / disappears after focus” glitch.
- **Flush batched rounded blits before rejected runs.** Queued rounded-rect blits are flushed before replaying rejected quad-plan runs; this fixes the invisible VK modal (“Sign in without password or code”).
- Digits from Yandex Keyboard and Gboard are no longer lost or duplicated in one-time-code fields: plain digit commits are inserted as typed key input, the cumulative digit preedit from Yandex Keyboard is handled, preedit cancellation on Backspace removes one digit at a time, and the committed digit prefix is kept when Yandex composes letters. Fixes VK ID OTP entry (digits not lost, one Backspace per digit, no duplicates when alternating letters and digits).
- **Stale ALooper notifier guard.** A stale notifier callback after unregister is ignored; the browser no longer crashes after VK login/redirect.
- **Audio output-error fallback.** MediaServer now falls back to the next audio decoder after output errors, and debug fault injection covers `write_next_block`. The 0.4.0 limitation that the audio output-error fallback was not added is lifted; MP3, AV1 and the rest still go through the FFmpeg fallback.
- **Planning tests.** The sticky/z-order reorder is ported into the actual tree planning, with the planning tests restored (five planning tests plus a runtime planning test); `SystemFFmpegAndroid` is documented as an intentional API stub with no behavioural change.
- Fixed the content-blocker exception for the `adSystem` scriptlet on market.yandex.ru: the page now loads completely.
- Verified before release: standard `limes-0.4.1-arm64.apk` — 82,682,567 bytes (78.9 MiB), versionCode 31, versionName 0.4.1, SHA-256 `c70d486fc54400ca75413737d0e1e962f0358c37837852b84091864194711f65`; izzy `limes-0.4.1-izzy-arm64.apk` — 81,161,119 bytes (77.4 MiB), versionCode 1027, versionName 0.4.1-izzy, SHA-256 `2190ab2e9d56287048d94e5090b1618f4c925f65eb72e7111c060da994201e35`; both arm64, Android 11+ (minSdk 30, targetSdk 35), same TenLux certificate as 0.4.0; installs over 0.4.0 with data kept.
- Known limitations: unchanged from 0.4.0 except where fixed above (Widevine/DRM unsupported; MediaCodec covers H.264/H.265/VP9 video and AAC audio, rest via FFmpeg; extensions not wired; scriptlet coverage ~98.65%; Reader heuristic; sandbox counters off by default; six backing stores memory cost; ICU trimmed to root/en/ru). The rare 0.4.0 visual glitch is fixed in 0.4.1.
- Updater manifests `https://tenlux.tech/limes/latest.json` and `https://tenlux.tech/ladybird/latest.json` point to 0.4.1 (versionCode 31).

## 0.4.0 (Limes) — 2026-12-20

Русская версия: [docs/release-notes-0.4.0-ru.md](release-notes-0.4.0-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Limes 0.4.0 — the product is now **Limes** (formerly Ladybird for Android), the engine moves to Ladybird **release/2026.51**, the hardware media stack is rewritten from C++ to Rust with decoder blacklist/fallback, and 120 Hz renderer-v2 survives the compositor rework.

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

- Verified on the Moto G60s release candidate: cold start ~1.4 s, Habr loads; drawer and Reader work; tab history shows the article's original URL (not `about:srcdoc`); 120 Hz presented 118.9–119.9 fps (LBSwap 117.9–120.3, rAF ~98); scriptlets PASS; Sandbox in view — 7 protections on, processes/violations screen works (0 violations); About: Limes label, tagline, disclaimer and engine row in place, Limes found in the launcher with the new icon; Media — H.264 1920×1080 via `c2.mtk.avc.decoder`, AAC via `c2.android.aac.decoder`, fault injection `video-receive`/`video-output`/`audio-receive` PASS (fallback to FFmpeg, no crashes); final log 2411 lines — 0 FATAL / 0 SIGSEGV / 0 SIGABRT / 0 ANR / 0 VERIFICATION FAILED. APK `limes-0.4.0-arm64.apk`, 82,760,534 bytes (78.9 MiB), versionCode 30, versionName 0.4.0, SHA-256 `23080b7b85fc6d6b77b218d07bb181f9ddb16ed2dd0829a2b3a9810670f2cde6`, TenLux certificate (same key as 0.3.5), 45 `.so`, arm64, Android 11+. The izzy flavour is `limes-0.4.0-izzy-arm64.apk` — 81,156,203 bytes (77.4 MiB), versionCode 1026, versionName 0.4.0-izzy, SHA-256 `dca452c4a34cbb143116827701d2ca0812e2cc0cfa04ddc289f21603452bbf81`; separate build without the built-in updater (IZZY_BUILD=true), updates via F-Droid.
- Known issue: a rare visual glitch during fast scrolling/fling on some pages (about.instagram.com, Google AI Mode) — parts of the previous frame or noisy bands stay until the next touch/scroll; report steps, URL, device model and a screenshot to the GitHub issues.
- Public patch series: **9 reassembled patches** against upstream **release/2026.51** base `6ba5e96cb7` (replaces the 244-patch series against 2026.50.2); `git am --keep-cr` reproduces the 0.4.0 tree at `ee185f5ba5b` (tree `a5e42a7eaa2fdb9940287cf333b54dd561635f51`).
- APK SHA-256: `23080b7b85fc6d6b77b218d07bb181f9ddb16ed2dd0829a2b3a9810670f2cde6`.
- izzy APK SHA-256: `dca452c4a34cbb143116827701d2ca0812e2cc0cfa04ddc289f21603452bbf81` (limes-0.4.0-izzy-arm64.apk, 81,156,203 bytes / 77.4 MiB, versionCode 1026, versionName 0.4.0-izzy).

## 0.3.5 — 2026-12-20

Русская версия: [docs/release-notes-0.3.5-ru.md](release-notes-0.3.5-ru.md).

*Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.*

Fixed ad blocking with our own scriptlets, Reader mode that survives restarts, Sandbox in view with opt-in violation counters.

- **Fixed ad blocking and more filter lists.** The RU list id collision is fixed: the list now lives under
  `ruAdListLocal` ("RU AdList (AdGuard Russian)", filters.adtidy.org/extension/ublock/filters/1.txt;
  `ruadlist.txt` from adblockplus.org is unreachable from Russia). **EasyPrivacy**, **AdGuard Russian**,
  **AdGuard Annoyances** and **AdGuard Cookie Notices** are enabled next to EasyList; existing
  content-blocking settings are migrated on startup (if blocking was on, the built-in list set is
  rewritten and the new lists are downloaded; if off, nothing is enabled). Settings strings updated:
  "On (EasyList + EasyPrivacy + AdGuard)" / "EasyList + EasyPrivacy + RU + AdGuard, …".
- **Our own `##+js(...)` scriptlet library.** A first-party TenLux scriptlet library, no third-party
  scriptlet code, **BSD-2-Clause** (`Libraries/LibFetch/ContentBlocker/Rust/resources/own/`): **22
  scriptlets and 13 aliases** (`abort-current-script`, `abort-on-property-read/write`,
  `abort-on-stack-trace`, `addEventListener-defuser`, `adjust-setInterval/setTimeout`, `json-prune`,
  `no-setInterval-if`, `no-setTimeout-if`, `no-window-open-if`, `no-xhr-if`, `prevent-fetch`,
  `remove-attr`, `remove-class`, `remove-cookie`, `set-attr`, `set-constant`, `set-cookie`,
  `set-cookie-reload`, `set-local-storage-item`, `set-session-storage-item`), a shared `tl-runtime.fn`
  runtime and per-call `try/catch`. **Coverage: 5199 of 5270 rules (98.65%)** in the enabled lists; the
  remaining 71 rules are skipped. `own-resources.json` is passed to adblock-rust through
  `Engine::use_resources`; `ContentBlocker.cpp` hands the returned scripts to `Document`, which injects
  them into the page's main world before page scripts run. Node.js behavioural tests and Rust tests
  cover the library.
- **Reader mode.** "Reader mode" item in the main menu for `http(s)` pages (not the start page, when no
  extraction is running): **Mozilla Readability 0.6.0** (Apache-2.0, in `res/raw` with its notice) in the
  main world on a cloned document, tag/attribute whitelist, absolute URLs, lazy-image recovery, JSON with
  `rid`, 12 s evaluate timeout. Clean HTML is shown via `loadHtml` (`about:srcdoc`) in the same tab: Back
  returns to the original page, reload stays in the reader, the URL bar and session keep the source URL.
  Reader bar: exit, **A− / A+**, theme cycle (**auto / light / sepia / dark**), share; font and theme are
  stored in `BrowserPrefs`; **Settings → Reader mode** has text size 15–26 px and theme. Reader tabs are
  not discarded by tab LRU; works in private tabs.
- **Reader mode survives a restart.** `SessionStore` gained an optional reader block (sanitized article
  HTML + metadata + original URL) for non-private tabs, backward compatible with version 1, per-tab/total
  size caps, invalid/mismatched blocks dropped. After a cold start the reader is restored for the active
  tab and lazily for the other tabs via `loadHtml`, rebuilt with the current font/theme preferences, and
  cleared on normal navigation, discard or the start page; Back from a restored reader returns to the
  original URL. For `habr.com`, header metadata (`.stats`, `.tm-article-labels`, …) is stripped from the
  clone before Readability runs.
- **Sandbox in view.** Developer options → "Sandbox: processes and seccomp": live app processes via
  `ActivityManager` (role/slot, real PID, PSS, uptime), seccomp/W^X status from flags, WebContent
  tab/site info from the engine `ProcessSnapshot` via the `SandboxBridge` JNI (private tabs masked) and a
  SIGKILL demo for WebContent with confirmation (the `Page crashed` sheet is shown; restart restores tabs
  from the session).
- **Sandbox violation counters (off by default).** `LibSandbox/SandboxStats` maps `sandbox-stats.bin` in
  the app's internal files directory `MAP_SHARED` in every sandboxed process before seccomp is installed:
  **24 slots** (PID, slot label, profile, real install state, atomic `total/fatal/wx/deny` counters) and a
  **32-entry seqlock ring** per slot; atomics and plain stores only — async-signal-safe, survives
  `_exit(159)`. Fatal `SIGSYS` traps are recorded unconditionally; ERRNO refusals (W^X `EACCES`, deny-list
  `EPERM`) are counted only with `files/sandbox-count.flag` (off by default, toggle in developer options):
  `counted_refusal_trap` increments the counter and returns the same errno; by default refusals stay
  `SECCOMP_RET_ERRNO`. The flag is honoured by WebContent, the Compositor and all helper services; the
  Compositor also honours `sandbox-debug.flag`. The Sandbox screen renders a Violations block: totals
  (total / fatal / W^X / deny-list), per-process breakdown with the real filter state and the last 15 ring
  records (time, role/slot, PID, syscall name and number, kind). `SandboxBridge.nativeInitStats(filesDir)`
  runs before `initNativeCode`; counters start from zero per browser session, dead slots stay for the
  session and are recycled only when all slots are busy. One-shot `sandbox-selftest.flag` /
  `sandbox-selftest-fatal.flag` inject a W^X `mprotect` refusal, a `socket(AF_INET)` deny and a fatal
  `ptrace` violation.
- **JS bridge: parametrized timeout and `loadHtml` JNI.** The native guard timer of the PW-138
  `evaluateJavascript` bridge was hard-coded to 1800 ms; the Kotlin timeout is now passed through JNI and
  the guard is armed for **timeout + 300 ms** (defaults for `PasswordBridge` and the HUD unchanged).
  `nativeLoadHtml` backs `WebView::ViewImplementation::load_html`: an `about:srcdoc` document in the
  current tab with a history entry, so Back returns to the original page.
- **Unofficial-build disclaimer.** Settings → About gained a static, non-clickable row right below the
  Engine row: **"Unofficial build"** — **"Unofficial build based on the Ladybird engine. Not affiliated
  with the Ladybird Browser Initiative."** (RU: «Неофициальная сборка» — «Неофициальная сборка на движке
  Ladybird. Не связана с Ladybird Browser Initiative.»). The same wording is in the README, on the site
  pages and in the notes; `NOTICE` carries: "Portions © 2026 TenLux. Ladybird engine © 2018-present the
  Ladybird developers, BSD-2-Clause." The license remains BSD-2-Clause.
- Verified: release build (standard, versionCode 29) installed on Moto G60s — `dumpsys package` versionName
  0.3.5, versionCode 29; first cold start to habr: LaunchState COLD, TotalTime 1421 ms, article loaded,
  all helper processes up, FATAL/SIGSEGV/VERIFIED FAILED/UnsatisfiedLinkError 0; About screen (OCR) shows
  "Версия 0.3.5" and the «Неофициальная сборка» row with the disclaimer; Reader mode opened a habr article
  in the clean reader view with the A−/A+ theme/share bar. Both APKs pass `apksigner verify` with the
  TenLux certificate SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`, 45 `.so`,
  arm64, Android 11+ (minSdk 30, targetSdk 35). The feature work (adblock/scriptlets, Reader mode incl.
  restart, Sandbox in view + counters, JS timeout/loadHtml) was verified on Moto by the lead and
  subagents before the release build.
- Known limits: scriptlet coverage 98.65% (5199/5270; 71 rules skipped); Reader mode is heuristic,
  http(s)-only, persistence for non-private tabs only (private tabs work but are not saved); Sandbox
  violation counting off by default, per-session, sandboxed processes only, screen in developer options;
  seccomp remains W^X + deny-list, not an allow-list sandbox; ad-block lists come from their providers
  (AdGuard Russian instead of the unreachable ruadlist.txt); unchanged from 0.3.4: six backing stores cost
  +29.7 MB Graphics / +27.7 MB PSS (4 → 6) in the Compositor, 120 fps measured on Moto G60s with
  `cssanim.html?n=600` (rAF ~112–114/s), ICU trimmed to root/en/ru (+ en_US/en_GB/en_001/ru_RU), the
  ImageDecoder service does not start on the device (filter compile-checked only), password manager limits,
  no download speed limit, Failed downloads restart, pull-to-refresh estimate,
  `Temporal.Duration.round()` RangeError near skipped-day transitions.
- Public patch series: **244 patches** on upstream 2026.50.2 (base `d43b0f6e43`); `git am --keep-cr`
  reproduces the renderer-v2 tree at `77b79dbb4c0` (tree `d415a8abd48ceb60cbbb904717ed0b77ffd61ef5`).
- APK SHA-256: `b0bf6ffa7382006071d164d1581b41bce9030044494ad8b2cf965107c9ae4442` (standard, 79,908,588 bytes / 76.2 MiB),
  `6471b02328a96f5de7ba973d79a5b2a87378434dc1f7e283ffe300f02c45ae14` (izzy, 79,908,136 bytes / 76.2 MiB).

## 0.3.4 — 2026-12-19

Русская версия: [docs/release-notes-0.3.4-ru.md](release-notes-0.3.4-ru.md).

120 fps presented on Moto G60s, a 3× smaller APK, async image decoding, steadier audio/video and lifecycle fixes.

- **120 fps presented on Moto G60s.** The Android compositor keeps **6 backing stores** instead of 4.
  `cssanim.html?n=600`: steady presented 119.6–120.0 fps at big cores 774–820 MHz, thermal status 0; the
  lead's run measured 119.9 / 119.7 / 119.4 / 119.4 fps in the steady windows; 47 of 48 diagnostic windows
  presented 120 frames with zero skipped vsyncs (only the startup window had `no_display=3`). 5 stores were
  tested and **not shipped** (mean 116.4 fps, one window with 12 consecutive skipped frames). The compositor
  no longer holds the next frame back while the previous frame's store is still in `Rendering` (skips 7–9 →
  1–2 of 120, steady ~110 → 118.0–118.5 at the 4-store stage); cached rounded-rect corners are blitted in one
  `drawAtlas` batch (600 sprites, raster ~1.5 → 1.2–1.37 ms); split-affinity is on by default (big cores
  autodetected from `cpu_capacity`: `wc-main` → fastest big core, `comp-main` + `comp-vsync` → the other;
  mean 103.1–104.2 versus 97.1 fps with affinity off at the 4-store stage; `dvfs-affinity-off.flag` disables,
  an explicit `dvfs-affinity.flag` wins). rAF callbacks run at ~112–114/s while 120 frames/s are presented.
- **Memory price.** The 4 → 6 store step costs **+29.7 MB Graphics (+19.4 MB EGL mtrack) and +27.7 MB TOTAL
  PSS** in the Compositor process (173.5 → 201.2 MB PSS, 173.5 → 201.2 MB; one store = 1080×2285×4 = 9.87 MB).
  0.3.3 shipped 2 stores, so 0.3.4 uses more graphics memory. No leak over a 60 s run (Graphics 150.06 →
  150.56 MB).
- **A 3× smaller APK: 79.7 MB instead of 236 MB.** Signed standard APK **79,688,989 bytes (76.0 MiB)** versus
  236,025,537 bytes (225.1 MiB) — −66.2%; izzy **79,688,537 bytes (76.0 MiB)**. All Lagom libraries are now
  shared libraries on Android (first AK and LibUnicode: 235.9 → 150.3 MB; then all: 48 `.so` files, signed
  build 91.18 MB), unused leaf libraries `liblagom-diff/gamepad/test` are dropped (45 `.so` remain), LibWeb
  Rust symbols are hidden (`liblagom-web.so`: 33,612 → 9,744 defined dynamic symbols, 68.88 → 61.08 MiB), and
  ICU data is trimmed at build time to root/en/ru (+ en_US/en_GB/en_001/ru_RU): `libicudata.a` 27.69 → 5.67 MB,
  `liblagom-unicode.so` 30.10 → 9.11 MiB. LTO was tried and reverted (no worthwhile gain).
- **Async image decoding.** `LocalImageCodecPlugin::decode_image()` no longer decodes on the WebContent main
  thread: it copies the encoded bytes into an owned `Vector<u8>` and runs `Gfx::ImageDecoder` on the shared
  `Threading::ThreadPool` (4 workers); the `Core::Promise` is resolved/rejected from a deferred callback on the
  WebContent event loop, and thread-pool completions are discarded when the agent shuts down.
  `decode_first_frame_synchronously()`, the 32 MiB animation limit, frame shrinking and error paths are
  unchanged. Main-thread time: local `imgdecode.html` (12 decodes) 540.9 → 19.97 ms (−96.3%, max block 105.2 →
  4.39 ms); Kinopoisk home main WebContent 119.5 → 6.91 ms (−94.2%, max 32.2 → 1.40 ms); Kinopoisk search
  36.1 → 2.44 ms (−93.2%); 36 awaited sequential decodes 1951.3 → 36.9 ms (−98.1%).
- **Audio/video survive cross-origin swaps (B1/B2).** AudioServer keeps a registry of live
  `ControlConnection`s and exits only when the last controller goes away; AudioServer and MediaServer wait
  **15 s** before exiting when the last controller disconnects, and a new controller cancels the timer;
  MediaServer handles a repeated bind in the same EventLoop. Verified on Moto G60s: cold start + 8 cycles
  habr ↔ av (16 swaps) — MediaServer pid 15311 and AudioServer pid 15219 unchanged in every cycle, A/V playing
  (`paused=0`, 1920×1080), "did not connect within 8 seconds" 0, crashes 0; exit timer cancelled 22 times
  (MediaServer 8, AudioServer 14), grace expired 0 during the cycles.
- **Clean exit (B4).** When the Rust request-server loop returns, the `RequestServer` process terminates
  immediately (`Core::Process::terminate_immediately`). On the Moto RequestServer died the moment the launcher
  was reached (`appDiedLocked` in the same second); AudioServer/MediaServer exit after their 15 s grace; no
  `tech.tenlux.ladybird` process remained after ~20 s. FATAL / UnsatisfiedLinkError 0.
- **Background/return lifecycle fixes (B3, B3b).** B3: `handleServiceDied()` for WebContent slots only logs
  instead of setting `pendingBackgroundServiceDeath`/`restartBrowser`/showing the crash sheet; a hidden tab
  whose process died is marked `needsReloadAfterProcessDeath` and silently reloaded when selected; a real
  crash of the active page is handled as before. B3b: a fresh CONNECTING bind is no longer treated as lost in
  `reensureBindings` — `LadybirdServiceConnection` tracks `awaitingConnection`, `isAnyBound` counts it,
  `cancelConnectTimeout` runs from `dropConnectionsFor`, and the extra `startService` before
  `nativeRebindHelper` is removed. Verified on the Moto: habr → Settings → Home for 48 s → return; the system
  recreated the Activity, UI pid 20466 and all helper processes stayed the same, the article was intact,
  "connection lost" 0, "did not connect within 8 seconds" 0, "WebContent process crashed" 0,
  `handlePageProcessDied` 0, `restartBrowser` 0; a short 3 s background also works.
- **Developer instrumentation (off by default).** `wc-framecost.flag` (WC-FRAMECOST: where WebContent main
  spends each rendering update), `image-decode-stats.flag` (IMGDECODE, mutex-protected, worker tid and
  main-thread submit/main timings), `perf-stats.flag` + `gpu-diag.flag` (DVFS-DIAG tick/flush and
  VSYNC-SKIPS / present_frame attribution, `hover-lane-off.flag`). DvfsTuning controls (explicit affinity,
  nice, ADPF hint, frame-rate override) stay dev-only; automatic split-affinity is on by default.
- Verified: 120 fps on the Moto G60s; async decode numbers above; B1/B2 cold + 8 cycles; B4 exit; B3b long
  background; Stage 3/ICU `Intl` ru/en OK with `de` → en fallback; final release build `standard` installed on
  the Moto — `dumpsys package`: versionName 0.3.4, versionCode 28; first cold start to habr: LaunchState COLD,
  TotalTime 1024 ms, article loaded, all helper processes up, FATAL/SIGSEGV/VERIFICATION FAILED/
  UnsatisfiedLinkError 0; both APKs pass `apksigner verify` with the TenLux certificate SHA-256
  `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`, 45 `.so`, arm64, Android 11+
  (minSdk 30, targetSdk 35). The lead's smoke of the same tree in a dev build: cold start 798 ms, habr OK,
  1080p video plays, 0 errors.
- Known limits: 6 backing stores cost +27.7 MB PSS / +29.7 MB Graphics (4 → 6) in the Compositor; 5 stores not
  shipped; 120 fps is measured on Moto G60s with `cssanim.html?n=600`, rAF ~112–114/s; ICU data is trimmed to
  root/en/ru (+ en_US/en_GB/en_001/ru_RU) and other locales fall back to root/English; LTO not enabled;
  automatic split-affinity needs ≥2 big cores with readable `cpu_capacity`; the ImageDecoder service still
  does not start on the device (its seccomp filter remains compile-checked only); unchanged from 0.3.3: password
  manager limits, download speed limit not implemented, Failed downloads restart, pull-to-refresh estimate,
  `Temporal.Duration.round()` RangeError near skipped-day transitions.
- Public patch series: **235 patches** on upstream 2026.50.2 (base `d43b0f6e43`); `git am --keep-cr`
  reproduces the renderer-v2 tree at `2193899d92` (tree `bb59d8456455008dc2f94d4fae726b378f5b80b1`).
- APK SHA-256: `ee12ed90fc9bb1126785267c113e7354f13f46c38a5d77df8e38a55d58743ee5` (standard),
  `1be6c7e716e08d6b8a4d914efe9af7cff9746af72b9624bf27d8a5af770221a7` (izzy).

## 0.3.3 — 2026-12-19

Русская версия: [docs/release-notes-0.3.3-ru.md](release-notes-0.3.3-ru.md).

Password manager M4, a working W^X filter, MediaServer/rebind stability and Feedback.

- **Password manager M4.** Tapping a vault card opens "Login details": origin, login, the password masked with
  Show / Hide, created and updated dates, Edit and Delete. Edit changes login and password behind the mask;
  Delete confirms first. The vault gained a "Never offer for sites" section with a Remove button for each
  saved origin.
- **Encrypted export and import.** Export as "Encrypted JSON": PBKDF2-HMAC-SHA256 (210,000 iterations) →
  AES-256-GCM, `ladybird-passwords` v1 envelope; the passphrase is entered twice and never stored. Plain
  JSON v1 and CSV remain behind a separate confirmation. Import reads encrypted JSON (a wrong passphrase
  shows an inline error and leaves the vault untouched) and plain JSON/CSV; decryption runs on a background
  thread. `TenVaultBackend` is a contract stub (`BackendNotImplemented`).
- **Password dialogs and idle lock.** All password dialogs are opaque rounded Lucent cards with a dimmed
  background and scrolling; the password mask is fixed in every field (including the old-password field).
  Idle lock is 60 s from the last touch or input, taps extend it, dialogs/sheets/SAF/BiometricPrompt hold
  the session, `onStop` locks only on a real leave; the pill and sheets no longer flicker.
- **`font-width` `@font-face` fixed.** The crash on `@font-face { font-width: 75% 125% }` is gone:
  `FontWidthRange` + `compute_width_descriptor()` clamp the `wdth` axis into the face's [75, 125] range in
  both font resolution paths; an auto weight no longer skips the clamp.
- **Working W^X and a seccomp deny-list.** The Compositor W^X filter shipped in 0.3.2 was inert (the syscall
  number was never loaded) — fixed. It now also refuses about 50 dangerous syscalls (`ptrace`, `bpf`,
  `perf_event_open`, `io_uring_*`, `mount`, `unshare`, `keyctl`, …) with `EPERM`. The same filter is
  installed in RequestServer, MediaServer, AudioServer, ImageDecoder and CameraServer; each service has its
  own `sandbox-<service>-wx-off.flag` emergency switch.
- **MediaServer re-bind and crash reporting.** MediaServer handles a second bind in the same process (the
  socket joins the existing EventLoop; `die()` exits only without controllers); the helper pid map is keyed
  by bind token and no longer produces the false "WebContent process crashed!" report; the crash sheet is
  shown only when the process that died was still displaying the current page.
- **JNI rebind fix.** `nativeRebindHelper` is now `public external`; returning from the background or
  Settings re-binds the helper services instead of running `restartBrowser` with `CLEAR_TASK` and losing
  the back stack and URL.
- **Feedback.** Settings → About → Feedback opens a sheet with Report a bug (GitHub issue template chooser),
  Discussions, VK and Website; new icons `ic_feedback`, `ic_bug`, `ic_forum`, `ic_vk`.
- Verified: passwords M4 on Tecno KL7 (details, Show/Hide, edit, delete, never-offer list, encrypted export/
  import, wrong passphrase inline error); seccomp on Moto G60s (filters applied in RequestServer, Compositor,
  WebContent ×2, AudioServer, MediaServer, CameraServer; audio, video, camera, images and a 90 s background
  run — no violations, no SIGSYS, no exit 159); MediaServer re-bind (habr ↔ av A/V OK, no false crash);
  JNI rebind after HOME.
- Known limits: on habr ↔ av the MediaServer (av → habr) and AudioServer still restart (audio/video
  unavailable 5–8 s); a `:RequestServer` process may remain after leaving; the ImageDecoder filter is not
  verified on a device (that service does not start there); the filters are a minimal mitigation, not a full
  allow-list sandbox; no frame-rate gains — `framecost3` measured 46.7% vs 44.7% WebContent main thread.
- Public patch series: 215 patches on upstream 2026.50.2 (base d43b0f6e43); `git am` reproduces the
  renderer-v2 tree at `ef4e41163b` (0.3.3 plus the post-release B1/B2 media fixes).
- APK SHA-256: 67fa1aef760180c6d116807383d5fcdb93ae967c6be20965b5c6915802c9216a

## 0.3.2 — 2026-12-19

Русская версия: [docs/release-notes-0.3.2-ru.md](release-notes-0.3.2-ru.md).

Password manager (M1–M3), DNS-over-HTTPS, renderer v2 on by default, real vsync, cheaper animation frames.

- **Password manager (M1–M3).** Settings → Passwords: a local AES-256-GCM vault, key in Android Keystore,
  unlocked through BiometricPrompt (fingerprint, or device PIN/pattern/password); FLAG_SECURE screen; atomic
  writes with `vault.bak`; excluded from Android backup/transfer. In HTTPS pages: "Save password?" /
  "Update password?" sheets with "Not now" and "Never for this site"; a password pill fills saved logins
  without submitting; private tabs never save or offer. 18-character generator (all four classes, no
  look-alikes) with Another / Copy / Done. Export as plain JSON v1 or CSV after a warning; import JSON/CSV
  reports added / updated / skipped.
- **DNS-over-HTTPS.** Secure DNS gained Cloudflare DoH (`cloudflare-dns.com`), Google DoH (`dns.google`) and
  Quad9 DoH (`dns.quad9.net`) next to the DoT presets and a custom DoT server; RFC 8484 POST to
  `https://…/dns-query`. Kill-switch, optional system-DNS fallback and the "Secure DNS is unavailable"
  screen apply to DoH too.
- **Renderer v2 by default.** The fast path (QuadPlan cache, content cache, one-layer/damage path) is on
  including fresh installs; opt out with `renderer-v2-off.flag`.
- **Real vsync and cheaper animation frames.** `ChoreographerVSyncScheduler` gets ticks from `AChoreographer`
  on a dedicated `ALooper` thread (timer fallback). Main-thread timeline, `procedures.update()` and CSS event
  passes are skipped for skipped compositor-driven and paused animations, with the skip flag reset on
  play/pause/seek/cancel/reverse/updateTiming. QuadPlan cache hits on animating pages
  (`copy_without_animation_samples`), cached run→quad CSR/big-fill candidates, reused scratch buffers,
  nanosecond timers. Moto G60s at 120 Hz, `cssanim.html?n=600`: WebContent main 56.6% → 44.7%, FRAME-COST
  p50 2.4 → 1.4–1.6 ms, present p50 ~2.1 → 1.1–1.3 ms.
- **GPU compositor toggle.** Settings → View → Hardware acceleration (GPU compositor) On/Off (restarts);
  `gpu-compositor-off.flag` forces the CPU path. Moto: `cssanim?n=600` 61–62 vs ~29 presented fps;
  `ugly-mixed` 120 vs ~79–80.
- **Compositor W^X policy.** `:Compositor` installs a W^X filter at startup; W+X mappings, SysV shared memory
  and `READ_IMPLIES_EXEC` are refused; WebContent drops pkey-based W+X. (`sandbox-compositor-wx-off.flag`.)
  The filter turned out to be inert; fixed in 0.3.3.
- **Downloads.** The false "A download is already in progress" sheet is gone; the install prompt no longer
  deletes the file on "Not now"; Downloads refresh immediately; engine events go to logcat as `LBDownload`.
- **Memory and stability.** Decoded image budget 16 MiB instead of 128 MiB (RSS 394 → 227 MB on a 24-image
  feed); `Temporal.Duration.round()` no longer crashes near zone transitions (16/16); async generators
  resumable after stack overflow (1500/1500); malformed CSS selectors in group rules are discarded (36/36);
  a failed Compositor launch is retried after one second; the crash-loop counter resets after 60 s of uptime.
- **Icons, PTR and test HUD.** 46 new vector icons, a hand-drawn incognito icon; pull-to-refresh only at the
  top and on a downward gesture; `presented: <fps>` next to `rAF: <fps>` on the test pages.
- APK SHA-256: e17a8f8030f75ec6787bda34de333a9c9b261478736092374c2a0eb2acfc5626

## 0.3.1 — 2026-12-18

Русская версия: [docs/release-notes-0.3.1-ru.md](release-notes-0.3.1-ru.md).

Site permissions, Secure DNS (DoT), tab discarding, downloads and a Home button.

- **Site permissions.** Settings → Site permissions: searchable list of sites with saved decisions; camera,
  geolocation, microphone and notifications per site Ask / Allow / Block; revoking one permission no longer
  resets the others; Reset all clears every decision.
- **Secure DNS (DNS-over-TLS).** Cloudflare 1.1.1.1, Google dns.google, Quad9 9.9.9.9 or a custom `host:port`
  (port 853 by default); kill-switch on by default; optional "Fallback to system DNS if server is unreachable";
  a "Secure DNS is unavailable" screen with Retry / Allow system DNS / Secure DNS settings.
- **Sessions and tab discarding.** Atomic session store (URLs, titles, active tab, tab order; private tabs
  never written); lazy restore; inactive tabs discarded on memory pressure or after a timeout
  (Off / 30 min / 2 h / 24 h), LRU first; the active tab, audio, dialogs and permission prompts are protected.
- **Downloads.** Download threads 1 / 2 / 4 / Auto, applied without a restart; the Downloads screen shows
  progress, speed, connections and status with Pause / Continue / Cancel / Dismiss; paused downloads survive
  a restart.
- **Home button.** A Home button next to Reload returns the current tab to the start page.
- APK SHA-256: 6576b562bf4ab8ff7999b72692d336dab0e7b358bcc84bec133cdbe224befcb4

## 0.3.0 — 2026-12-18

Русская версия: [docs/release-notes-0.3.0-ru.md](release-notes-0.3.0-ru.md).

120 Hz rendering, renderer v2, smoother scrolling and pull-to-refresh.

- **120 Hz rendering.** The compositor reads the display refresh rate from Android and requests up to 120 Hz
  for the browser window. Verified on Motorola G60s (116–118 fps on `cssanim` x600) and TECNO KL7
  (118–121 fps).
- **Renderer v2** — a hybrid quad plan: RasterQuad for solid fills, rounded rects and clipped gradients;
  glyphs and images keep the old path. A safe fallback sends frames with more than 24 unsupported runs
  through the old tiled path, so heavy real-world pages stay fast.
- **Smoother scrolling.** 1200 CSS-transform elements at 120 Hz: 60 fps; at 90 Hz: 84–87 fps; at 60 Hz:
  60.0 fps (TECNO KL7; Firefox 94.9 / 88.7 / 59.6; Chrome 31.2 / 30.8 / 30.7). Legacy 0.2.2 at 600 elements:
  15.5 / 21.0 fps.
- **Pull-to-refresh**, like Chrome: drag down at the top of the page, release past the threshold.
- **Background stability on TECNO/HiOS.** Fixed the false "Page crashed" sheet after returning from the
  background: silent recovery, foreground keep-alive service (dataSync), helper re-bind on resume, and a
  first-run background-work prompt with live statuses where the system API allows.
- **Seccomp for WebContent** is on by default again, with a GPU ioctl allow-list (type 0xaa + aarch64
  0xc0–0xc3) so the renderer no longer exits with code 159 after ~32 s
  (`files/sandbox-webcontent-off.flag` opts out).
- APK SHA-256: 34f1a5610ee104e037605b859f9d36b69a57cfd5f773f82f645c8f9ba9d179ce

## 0.2.11 — 2026-12-16

Русская версия: [docs/release-notes-0.2.11-ru.md](release-notes-0.2.11-ru.md).

Hype pack: Force dark websites, Global Privacy Control, autoplay control; includes the 2D speed work from 0.2.10.

- **Force dark websites.** Settings → "Force dark websites": the engine recolours light pages dark (images/video are not
  inverted). Verified on example.com: light by default, dark after enabling. Off by default.
- **Global Privacy Control (GPC).** Settings → "Global Privacy Control (GPC)": the site sees
  `navigator.globalPrivacyControl = true` and gets a `Sec-GPC` header. Off by default; verified on a local page.
- **Autoplay video and sound.** Settings → "Autoplay video and sound": audio is blocked by default (`block-audio`), can be
  allowed (`allow-audio-and-video`).
- All three write to the engine's `Settings.json` (`config/Ladybird/Settings.json`) and apply after restarting the browser
  (a hint is shown in Settings).
- **Includes the 2D speed work from 0.2.10:** CSS animations with opacity 57–60 FPS instead of 22–24, WebContent CPU −33%
  on transform/opacity-only changes; 2D canvas ~23 FPS and heavy 3D unchanged (GPU work is planned for 0.3).
- Verified on Moto G60s (signed 0.2.11): Force Dark off→on (example.com light → dark), GPC off→on
  (`navigator.globalPrivacyControl` false → true), autoplay policy write, CSS animations 59 FPS, rAF divs 20 FPS; no
  crashes. Known limits: Force Dark may look odd on colourful pages; GPC is a signal, not a guarantee; autoplay behaviour
  of specific video players was not tested separately.
- Public patch series: 114 patches on upstream 2026.50.2 (base d43b0f6e43); git am verified in CI.

## 0.2.10 — 2026-12-16

Русская версия: [docs/release-notes-0.2.10-ru.md](release-notes-0.2.10-ru.md).

Faster 2D animations; the engine stays on upstream 2026.50.2.

- **Opacity-only layers no longer open an offscreen saveLayer.** When a layer is a single rectangle or rounded-rectangle
  fill and only its opacity changes (the common CSS animation/transition case), the alpha is folded into the paint
  colour. 600 animated boxes on Moto G60s: 57–60 FPS instead of 22–24; a parent-opacity or no-opacity page stays at ~58–60.
- **Less WebContent main-thread work.** When only `transform`/`opacity` of existing elements change (rAF animations,
  `will-change`), the display-list recording is reused: WebContent CPU −33% (204%→137%), rAF animations 15→19–20 FPS.
- **Unchanged:** 2D canvas (~23 FPS), light 3D WebGL (~51 FPS at 150 cubes vs Chrome 59), video/audio, per-origin site
  isolation (0.2.7), default-on seccomp for WebContent (0.2.9).
- **Honest:** groundwork for 0.3. Compositor retained-raster is not in this release (did not compile reliably and showed no
  effect on the rAF case); GPU canvas, GPU WebGL zero-copy, composited layers and the full sandbox (isolatedProcess +
  Landlock) are still ahead.
- Under the hood: `DisplayListPlayerSkia::push_layer` skips saveLayer for a "simple" opacity layer — the Rust replay
  marks a single rectangle fill (`run_records_are_single_rect_fill`) and passes alpha through `push_direct_alpha`;
  `fill_rect`/`fill_rect_with_rounded_corners` multiply it into the colour and `pop()` restores it per canvas level.
  Complex cases (multiple commands, text, clip, blend, filter, backdrop, mask, background group, canvas/video) keep the
  old saveLayer path. Plus `RowPaintChange::VISUAL_CONTEXT_VALUES`: value-only transform/opacity changes do not wake the
  display-list recording.
- Verified on Moto G60s (signed 0.2.10): cssanim 600 — 57–60 FPS, cssop — 60, rAF divs — 19.7, canvas — 22.6; mixed
  transform+opacity+text page, opacity+text saveLayer fallback, cross-origin swap, Wikipedia, example.com; no crashes.
- Public patch series: 112 patches on upstream 2026.50.2 (base d43b0f6e43); git am verified in CI.

## 0.2.9 — 2026-12-16

Русская версия: [docs/release-notes-0.2.9-ru.md](release-notes-0.2.9-ru.md).

WebContent now runs under a seccomp filter by default.

- **Seccomp is on by default for WebContent.** The renderer process can no longer create network sockets, fork/exec,
  ptrace or mount; network goes through RequestServer and files are still read by path. Process isolation from 0.2.7
  stays; the filter is just always applied.
- **Turning it off.** Settings → tap "Version" 5 times → "WebContent sandbox (seccomp): off" writes
  `files/sandbox-webcontent-off.flag`; the next start runs without the filter. Default is on.
- **If a site needs a disallowed syscall** the renderer exits and the tab shows the PAGE CRASHED sheet; this is rare
  for normal pages — tested flows work.
- Verified on Moto G60s with the default filter on: `127.0.0.1 → localhost` process swap (`:WebContent1`), rutube.ru
  home page, gltest (WebGL 1.0/2.0), Wikipedia, example.com, fps page, popup tabs, first and second download (guard),
  20+ s stable — no SIGSYS, no crashes; the off flag disables the filter as expected.
- Under the hood: `WebContentService.cpp` applies `RendererSandboxAndroid` unless the off flag exists; the developer
  toggle writes the off flag; `sandbox-debug.flag` still enables refusal logging. Includes the 0.2.8 SIGSYS-after-download
  fix (on Android `tgkill`/`tkill`/`rt_sigprocmask` are allowed directly instead of being emulated with a trap).
- **Known limits.** Seccomp only, not a full sandbox: no Landlock, no `isolatedProcess`, processes still share the app
  UID and read files by path; a refused syscall kills the renderer (tab shows PAGE CRASHED); a shutdown ioctl from an old
  WebContent process during force-stop can be refused. Resource-as-fd + `isolatedProcess` + filesystem restriction and
  GPU WebGL are planned for 0.3.
- Under the hood: the public patch series is 109 patches on upstream 2026.50.2 (base d43b0f6e43); git am verified in CI.

## 0.2.8 — 2026-12-16

Русская версия: [docs/release-notes-0.2.8-ru.md](release-notes-0.2.8-ru.md).

Sandbox groundwork: a seccomp filter for the WebContent renderer, enabled from the developer options for now.

- **WebContent under seccomp (developer mode).** Settings → tap "Version" 5 times → "WebContent sandbox (seccomp): on".
  The renderer process can no longer create network sockets, fork/exec, ptrace or mount; network goes through
  RequestServer and files are still read by path. Off by default — the default behaviour is the same as 0.2.7.
- **Debug aid.** `files/sandbox-debug.flag` turns on refusal logging (`SANDBOX VIOLATION` in logcat) and traps
  refusals instead of returning an error. On a refused syscall the renderer exits and the tab shows PAGE CRASHED.
- Verified on Moto G60s with the filter on: `127.0.0.1 → localhost` process swap (`:WebContent1`), gltest
  (WebGL 1.0/2.0 via ANGLE/system EGL), Wikipedia, example.com, fps (divs/canvas), popup tabs, first and second
  download (including the "Download another file?" guard) — no SIGSYS, no crashes.
- Fixed a SIGSYS crash after downloads: on Android `tgkill`/`tkill`/`rt_sigprocmask` are allowed directly
  instead of being emulated with a trap, because some threads have SIGSYS blocked and a trap would kill the process.
- **Known limits.** This is seccomp only, not a full sandbox: no Landlock, no `isolatedProcess`, processes still
  share the app UID and read files by path. Resource-as-fd + `isolatedProcess` + seccomp by default are planned for
  0.3, together with GPU WebGL. A shutdown ioctl from an old WebContent process during force-stop can be refused.
- Under the hood: the public patch series is 107 patches on upstream 2026.50.2 (base d43b0f6e43); git am verified in CI.

## 0.2.7 — 2026-12-15

Русская версия: [docs/release-notes-0.2.7-ru.md](release-notes-0.2.7-ru.md).

Site isolation, first step: per-origin WebContent processes. Process isolation (separate OS processes,
same Android UID), not the full sandbox yet — isolatedProcess and seccomp are planned for 0.3.

- **Per-origin WebContent processes.** A tab whose document moves to another origin is moved by the
  engine's process swap into a separate OS process (`:WebContent`, `:WebContent1` … `:WebContent7`, a
  pool of 8 slots, first free slot is used); new tabs of another origin get their own process too.
  Verified on Moto G60s: `127.0.0.1 → localhost` opens in `:WebContent1`, Back returns to the original
  page; three tabs with three origins run in three WebContent processes; closing a tab ends its process
  and frees the slot; repeated swaps reuse slots and never leave extra processes; no crashes.
- **Process lifecycle.** When a WebContent helper exits (the engine closes the old one during a swap),
  the exit is reported to the engine (`ProcessManager::report_process_exit`), so the old client is
  removed cleanly and no "WEBCONTENT STOPPED UNEXPECTEDLY" sheet appears for an expected swap. A real
  WebContent crash goes through the engine's crash callback (`on_web_content_crashed`) to the crash sheet.
- **Service binding fix.** `bindService`/`unbindService`/`stopService` now all use the same application
  context, so Android no longer restarts old WebContent services after an expected exit (before this,
  two spare WebContent processes ~85 MB each could stay in memory).
- **Known limits.** Process isolation only — all processes share the app UID and have no seccomp filter
  yet (sandbox = 0.3); if more than 8 origins are live at once, further pages fall back to the old
  single-process behaviour; a real WebContent crash was not reproduced on the device (the crash path is
  wired but not exercised).
- Under the hood: the public patch series is 103 patches on upstream 2026.50.2 (base d43b0f6e43);
  git am verified in CI.

## 0.2.6 — 2026-12-15

Русская версия: [docs/release-notes-0.2.6-ru.md](release-notes-0.2.6-ru.md) (отдельный файл; здесь — английская основа).

Stability and privacy update.

- **Fixed a crash on downloads.** Downloading a file used to kill the browser (SIGTRAP while the download
  finished, reproducible on 0.2.3–0.2.5): the ALooper notifier callback now keeps a reference to the
  `Core::Notifier` for the duration of the dispatch, so its `on_activation` function is not destroyed from
  within itself. Files download normally, are published to system Downloads, and the Downloaded sheet offers
  Open/Share.
- **Download guards.** A page's second and later downloads show a "Download another file?" sheet (Cancel
  removes the file once it finishes); files that can install an app (`.apk/.apks/.xapk/.apkm/.obb`) show an
  "Install app" warning before opening, once per session, and Cancel removes the file. `downloadPathFor` is now
  called on the real download path (`default_path_for_downloaded_file` override); the guards are non-blocking
  because the engine calls it on the main thread.
- **Harder-to-break WebGL.** The compositor verifies `eglMakeCurrent` after creating the context and destroys a
  context it cannot make current; a CPU fallback loop handles an unallocatable drawing buffer; a kill switch
  (`files/webgl-off.flag` or `LADYBIRD_DISABLE_WEBGL=1`) disables WebGL without a crash. Verified on Moto G60s:
  WebGL 1.0/2.0, get.webgl.org and /webgl2, three.js, animated shaders (537 frames in 9 s), 2D-canvas texture
  upload, multi-canvas/resize stress (503 frames, 14 resizes).
- **Developer mode.** Tap Version 5 times in Settings → WebGL on/off, GPU compositor on/off, Reset GPU flags;
  changes apply after the browser restarts.
- **Private tabs.** `FLAG_SECURE` while a private tab is active: screenshots/recording are blocked and the
  recent-apps preview is hidden; cleared when leaving private mode.
- **Site permission prompts.** The Allow button ignores taps for the first 500 ms; Block works immediately.
- **Under the hood.** Public patch series: 98 patches on upstream 2026.50.2 (base `d43b0f6e43`), `git am`
  verified in CI.

## 0.2.5 — 2026-12-15

Русская версия: [docs/release-notes-0.2.5-ru.md](release-notes-0.2.5-ru.md) (отдельный файл; здесь — английская основа).

Feature and security update; includes everything prepared in the 0.2.4 GitHub-only prerelease.

- **WebGL is enabled.** Pages with WebGL and WebGL2 now render (3D graphics, maps, games). Verified on
  Moto G60s: WebGL 1.0/2.0 contexts, a transparent canvas with `premultipliedAlpha=false`, and
  get.webgl.org's spinning cube. It runs through ANGLE on the CPU for now (system EGL/GLES, readback), so it
  works but is slower than the GPU; GPU WebGL is planned for 0.3. If a context cannot be created, the page gets
  no WebGL instead of crashing.
- **Security.** `file://` URLs now have tuple origins (each file is its own origin, not one shared across the
  app's files), and the `browser_fallback_url` of an `intent://` link is no longer navigated silently — a
  confirmation with the host name is shown, Cancel stays on the page. From upstream 2026.50.2: string length
  limits (2^30), JIT typed-array lifetime checks, CSP restrictions for `blob:`/fetch, copies of shared buffers
  when decoding, safer password handling, several panic fixes.
- **Engine and navigation.** Upstream 2026.50.2 (22 commits on top of 2026.50.1): queued history traversals no
  longer consume a pending reload; the displayed document stays in sync with its history entry;
  `offsetTop`/`offsetLeft` update layout once; the upstream WebGL `premultipliedAlpha=false` fix is included.
- **Under the hood.** We tested three GPU-compositor stability hypotheses (synchronous submit in
  `flush_and_present`, swapchain image layout `PRESENT_SRC_KHR` after acquire, AHB store debounce): the first
  two lowered animation FPS on Moto (divs 17.7→9–11 and 17.7→14.0) with no crash observed to justify them, and
  AHB stores are allocated only on page load (8 per page, not per frame), so all three were dropped. The public
  patch series is 91 patches on upstream 2026.50.2 (base `d43b0f6e43`): 88 from 0.2.4 plus WebGL, security and
  the version bump; `git am` verified in CI.

## 0.2.4 — 2026-12-15 (GitHub prerelease)

Русская версия: [docs/release-notes-0.2.4-ru.md](release-notes-0.2.4-ru.md) (отдельный файл; здесь — английская основа).

Security and web-compatibility update; the port moved to upstream tag 2026.50.2 (22 upstream commits on top of 2026.50.1).

- **Upstream 2026.50.2 security fixes.** String length limits (2^30 code units) across LibJS/LibWeb/AK/LibIPC,
  JIT typed-array lifetime checks, CSP restrictions for `blob:` and fetch, copies of shared buffers when
  decoding internal page info and images, safer password handling (grapheme clusters, word selection), and
  several panic/abort fixes.
- **Navigation.** Queued history traversals no longer consume a pending reload; the displayed document stays in
  sync with its history entry; `offsetTop`/`offsetLeft` update layout once instead of several times.
- **Under the hood.** The upstream WebGL `premultipliedAlpha=false` fix is merged into the compositor. WebGL contexts
  themselves are still not enabled on Android (`getContext` returns null) — that is a separate next-release task.

## 0.2.3 — 2026-12-15

Русская версия: [docs/release-notes-0.2.3-ru.md](release-notes-0.2.3-ru.md) (отдельный файл; здесь — английская основа).

Theme polish on top of 0.2.2; same engine (upstream tag 2026.50.1).

- **HEX accent input.** The "Custom colour…" picker has a HEX field (#RRGGBB) next to the R/G/B sliders; typing
  a code updates the sliders and the preview live, and the picker moves above the keyboard while the field is
  focused. On focus the field is cleared, so typing replaces the old code.
- **Accent swatches.** Every row in the accent sheet shows a colour circle (Auto, Cyan, Blue, Violet, Green,
  Amber, Rose, Coral and the custom colour).
- **Sailor start page.** Sailor Dark and Sailor Paper show a serif "Ladybird" wordmark above the search field,
  with serif section titles.

Also alongside this release (not in the APK): the public patch series covers 0.2.3 (`patches/`), the GPU glitch
regression kit and the browser benchmark live in `tests/`.

## 0.2.2 — 2026-12-15

Русская версия: [docs/release-notes-0.2.2-ru.md](release-notes-0.2.2-ru.md) (отдельный файл; здесь — английская основа).

- **Hardware H.264 on MediaTek works.** The decoder rejects an access unit with several NAL units
  in one buffer and expects codec-specific data in the input queue before the first frame. We send
  the CSD as `CODEC_CONFIG` right after `start()` and split each frame into NAL units, with
  `KEY_FRAME` on the first one. Verified on a Moto: H.264 plays on `c2.mtk.avc.decoder` without
  blacklisting or fallback.
- **Hardware VP9 works.** VP9 in WebM has no codec-specific data with the picture size, so the codec
  is created lazily on the first frame with the size read from its header (superframes included).
  YouTube VP9 decodes on `c2.mtk.vp9.decoder`, with FFmpeg as the fallback.
- **Hardware decoders are preferred by default** (FFmpeg stays as the fallback; `ffmpeg-first.flag`
  restores the previous order).
- **AAC through the hardware decoder no longer hisses.** MediaTek ignores the float request and
  outputs 16-bit PCM without `pcm-encoding`; when the codec reports no encoding, PCM is now treated
  as 16-bit.
- **Picture-in-Picture shows only the video.** While the page layout is frozen for PiP, the active
  video frame is letterboxed into the PiP window on black; playback does not pause on resize or Home,
  and expanding returns the page and the bars. PiP API (`requestPictureInPicture`,
  `PictureInPictureWindow`, enter/leave events) and MediaSession play/pause in the shade.
- **Themes.** AMOLED (true black), Sailor Dark (warm black, coral, dots) and Sailor Paper (warm
  paper, coral, grain), plus a global accent colour: Auto, six presets, Coral and a custom RGB
  picker. The system theme follows the actual Android night mode; changing the theme reloads the UI
  and no longer shows a false "WebContent stopped unexpectedly" sheet.
- **GPU compositor: sticky headers above fixed banners.** The effective z-index is propagated from
  LibWeb to the compositor's raster spaces and used when ordering planes, so a viewport-anchored ad
  plane no longer paints above a sticky header with a higher z-index.
- **Animated ads no longer cover the header or stick while scrolling.** `PaintingSurface::flush()`
  on Android is the zero-copy presentation into the shared swapchain, and canvas commits/readbacks
  and a nested context's surface went through it. Canvas/readback/nested flushes now submit GPU work
  only (`flush_gpu_work()`); only the presented store is presented.
- **Changelog window.** The app reads `changelog.json` from the release before installing and shows a
  one-time "what's new" window after an update.

## 0.2.1 — 2026-12-14

- Hardware MediaCodec decoders that fail are blacklisted and the stream is recreated on FFmpeg, even
  mid-playback (hardware decoding is opt-in with `mediacodec-first.flag` in this release).
- Fullscreen: the navigation bar is hidden in landscape and content goes edge-to-edge; exiting
  restores the bars, orientation and panel.

## 0.2.0 — 2026-12-13

- Engine rebased onto upstream tag 2026.50.1 (new compositor, Rust RequestServer, permission model).
- YouTube mobile, media and sound; camera `getUserMedia` via Camera2 NDK; GPU zero-copy presentation
  on by default (`gpu-compositor-off.flag` forces the CPU path); smoother fling; emoji font fallback;
  fullscreen and orientation fixes.

## 0.1.10 — 2026-12-12

- **GPU acceleration is on by default.** Skia now rasterizes on the GPU (Vulkan) and the frame is
  presented zero-copy through a swapchain, instead of drawing on the CPU, copying the frame to the
  UI process and blitting it. On a YouTube feed the compositor's frame went from 105-155 ms per
  frame to 3.1 ms (p95 3.8 ms), and the frame interval from p50 50 ms / p95 554 ms to p50 26 ms /
  p95 42 ms — the stutter the owner described as "ten frames per second" is gone. The CPU path
  remains as a fallback, and `gpu-compositor-off.flag` forces it.
- **The GPU path no longer crashes on resize.** Rotating the screen (or entering fullscreen) while
  the compositor was drawing destroyed Skia surfaces that the GPU still read: the compositor fell
  in `libGLES_mali` or inside Skia's resource cache. Backing stores are now retired and destroyed
  only when no GPU work is in flight, and the shared presentation surface is replaced under a
  mutex. 9 cycles of rotating during an active YouTube scroll, plus video and fullscreen, ran
  without a crash.
- **A tap after scrolling opens what you touched.** The UI kept a "contact was cancelled" flag
  that was never reset on the next touch down, so after the first scroll gesture later gestures
  stopped telling the engine that the touch had ended. The engine kept the touch pointer from the
  scroll's start, and the next tap was judged against the element that had been under the finger
  then: on the test page a tap on row 11 opened row 8, and on YouTube a tap on one video opened a
  neighbouring one.
- **Media session notification.** Pages that play audio get a MediaStyle notification with the
  page's title and play/pause/seek actions; the engine only installs its media backend from
  `Application::execute()`, which the Android port does not call, so it is installed after
  `Application::create`.
- **Microphone capture works.** `getUserMedia({audio:true})` enumerates the platform audio devices
  and opens an AAudio input stream; before this the request hung and then failed with
  `NotReadableError`.
- **Downloads land in the shared folder.** Finished downloads are published to
  `Download/Ladybird` through MediaStore, so other apps and file managers see them.
- **Close all tabs** in the tab list, with the active tab kept and a start page shown.
- **Site notifications**, geolocation and microphone requests reuse one permission flow with the
  permission pill at the address bar and a per-site permissions screen; swiping from the screen
  edge goes back in history.
- **Fullscreen video and media keys.** The fullscreen button works, the viewport is recomputed
  after the browser bar hides, and the volume keys control media rather than the ringtone.
- **Crash reports.** An uncaught exception or fatal signal writes `crashlog.txt` and the next start
  offers to send it.
- **No more ANR on heavy pages.** The UI waited up to 30 s for the web content helper on the main
  thread; on Android it now waits 3 s.
- **File uploads work.** A page's `<input type=file>` now opens the system picker; the chosen file reaches the
  engine as a file descriptor, so it is never copied through the UI process. Returning from the picker, or from
  any other app, no longer leaves the page black until the first touch.
- **JavaScript dialogs and `<select>`.** `alert`, `confirm` and `prompt` show as app sheets and answer the page;
  a `<select>` opens a list with the current option marked instead of doing nothing.
- **Form fields pick their values.** `<input type=date|time|datetime-local>` opens the system date and time
  dialogs, `<input type=color>` opens a palette, and a page title now reaches the tab list.

- **A light theme, chosen in the app.** Settings gained an Appearance row: follow the system, always light or
  always dark. The choice applies to every screen and to the system bars, so the app no longer has to be dark.
- **Pages load from disk the second time.** RequestServer keeps an HTTP disk cache in the app's files directory,
  as upstream's does on the desktop. Reloading a page serves most requests from it: about 24 of 27 requests on a
  Wikipedia article came from the cache, and a load of habr.com put 10 MB there.
- **No certificate error at startup.** A preconnect checked certificates against the system store, which Android
  does not have, so the first two connections of every run failed and were retried. Preconnects now use the same
  CA file as ordinary fetches.
- **Eleven fixes from upstream.** A click no longer fires on an element removed during pointer capture; LibJS
  closes array-pattern and `yield*` iterators properly, keeps computed-property reads writing to their destination
  and picks `this` the same way for every call kind; history runs its unload check on a page without a traversable.
  First content on a Wikipedia article fell from 5.4-5.5 s to 5.0 s.
- **The media process gives its memory back.** It held freed pages in the allocator, up to 349 MB on a page with a
  large autoplaying video. It now returns them right away: 172 MB on the same page, and 37 MB when nothing decodes.
- **Menus and other sheets scroll.** A list taller than the screen (history, with a large system font) used to be
  clipped, leaving its last items unreachable.

## 0.1.9 — 2026-12-11

- Glitches that only the eye could see are gone. The swapchain presented a frame without waiting for the
  drawing queue: present now waits on a Vulkan semaphore that the drawing queue signals, and the image is
  moved to the present layout before it is shown. Screenshots never caught the artefact because they read a
  finished frame; the tear lived in the moment of presentation.
- A video whose decoder fails no longer keeps hundreds of megabytes. The pipeline used to stop in its error
  state with the hardware decoder and the frames it queued still alive; it now releases them, and a later
  seek recreates the decoder. On a failed HEVC video the media process dropped from 301 MB to 262 MB, and the
  codec buffers from 146 MB to 19 MB.
- The compositor's Skia resource cache is capped at 96 MB on Android instead of 256 MB: while loading a heavy
  site the cache filled its whole limit, and the peak of the compositor process fell from 449 MB to 299 MB.
- The bottom bar no longer slides in and out by itself. Whether to hide it is decided by the distance the
  finger travelled, not by the sign of a single event, and its state is a flag rather than a guess from the
  animation in flight.
- The raster tile cache grew a tested bookkeeping core and was hardened where it could misbehave: saturated
  coordinate arithmetic, non-finite scales, and invalidation that no longer drops tiles of another scrolling
  box. The cache itself stays parked: painting it measured more expensive than replaying the display list.
- Memory diagnostics for the compositor, the media process and WebContent report under the perf-stats flag.
## 0.1.8 — 2026-12-10

- Scrolling now runs through the Compositor: wheel steps are sent with gesture phases, so the Compositor
  scrolls the page asynchronously and synthesises the momentum itself when the gesture ends. A finger drag
  moves the page 1:1, and the fling after release is the engine's own, not an emulation in the UI layer.
- Maps and other pages that claim the gesture themselves now receive the whole touch stream. Panning an
  OpenStreetMap map no longer zooms it or scrolls the page underneath.
- A swipe that starts on a link no longer opens it: the touch contact is cancelled as soon as the gesture
  becomes a scroll.
- Back now follows the page history on Android 13 and newer. Predictable-back reporting is enabled in the
  manifest, and the activity used the deprecated callback, so the system closed the browser instead.
- Pages no longer stay blank after a fling on heavy sites: once momentum ends the visible area is repainted.
- Slow drags keep their fractional wheel deltas instead of losing sub-pixel scroll distance.
- If the GPU compositor is switched off with the flag file, the browser now falls back to CPU compositing
  properly instead of showing a black window.
## 0.1.7 — 2026-12-10

- The page is now composited on the GPU by default. Vulkan and Skia draw each frame straight into the
  window's swapchain, so frames reach the screen without a round trip through CPU memory. Scrolling and
  page loads hold more frames per second and leave the CPU free for the rest of the system, and idle CPU
  stays at zero. Devices without Vulkan keep the previous CPU compositor automatically.
- If the GPU path misbehaves on a particular device, it can be switched off without reinstalling: create
  an empty file named `gpu-compositor-off.flag` (and/or `swapchain-present-off.flag`) in the app's files
  directory and restart the browser.
- Ladybird can now be picked as the default browser: it registers for the browser role and for system
  web search, so links from other apps and the system search open here.
- A crash is reported once. The system keeps the history of past process deaths, and every app start
  used to log those records again; now only new crashes reach the log and the diagnostics screen.

## 0.1.6 — 2026-12-09

- Battery and heat: the app no longer keeps the CPU busy while idle. Every frame the engine delivered
  called requestLayout(), which ran a full measure/layout pass; that pass asked the engine to resize
  its viewport, which produced a new frame - an endless "frame -> layout -> frame" loop. Frames now
  only invalidate the view, so idle CPU on the start page drops from 90-100% to 0% for both the
  WebContent and Compositor processes.
## 0.1.5 — 2026-12-09

- Fixed a WebContent crash when a second tab was opened: every connection of the Android WebContent
  service process now shares one storage mirror, so a write a page makes over any connection is
  accepted instead of being treated as a bad claim and killing the process. Triggered by sites that
  use localStorage (Yandex Metrica analytics on tenlux.tech was the reproduction).

## 0.1.4 — 2026-12-09

- The update download now shows a progress window with a percentage and a verification step instead
  of staying silent for the 190 MB transfer. A failed download is reported and can be retried at once.
- A failed update check no longer arms the six-hour cooldown, so a flaky network does not hide new
  versions until the next day.
- Incomplete downloads are detected by the byte count before the hash check runs.

## 0.1.3 — 2026-12-09

- New Downloads screen: the files the browser saved, with open, share and delete. The screen scans
  both the engine's `Downloads` directory and the platform `Download` one.
- Ad blocking is manageable: the settings sheet shows the filter list status (EasyList plus the
  Russian list) and offers a manual "Refresh filter lists" action.
- CI: every push applies the full patch series to the pinned upstream commit.
- A device smoke test script (`tests/smoke_device.py`) checks navigation, the menu, the downloads
  screen and the absence of fatal signals on a connected device.

## 0.1.2 — 2026-12-08

- Fixed ad and tracker blocking: the app was writing the engine settings and filter lists one
  directory above the Ladybird profile, so the blocker stayed disabled. EasyList and a Russian
  list (AdGuard Russian) are now applied — lenta.ru goes from ~31 ad requests to zero.
- The stuck-tab watchdog waits 30 s instead of 20 s and dismisses itself when the page finally loads.

## 0.1.1 — 2026-12-08

- English and Russian interface with an in-app language switch (System / English / Русский).
- Bookmarks: add, list, navigate, delete with a long press.
- Private tabs: no history, favicons or session state are kept.
- Ad and tracker blocking: engine content blocker with EasyList, toggle under Privacy.
- Diagnostics screen: last crash reports, build and device info, share/copy.
- "Default browser" row in settings (Android 10+ role request).
- Stuck-tab watchdog: a tab that stops responding offers a reload instead of freezing the app.
- Service lifecycle: a dead service process is unbound and reported, with a browser restart option.
- Frame path: single-pass copy into the target bitmap with a NEON pixel swizzle. Janky frames
  dropped from 7.3% to about 2%, the 90th percentile from 17 ms to 9–11 ms.

## 0.1.0 — 2026-12-08

- First alpha: bound-service process model, ALooper event loop, CPU painting, MediaCodec/AAudio
  media stack, tabs with session restore, find in page, downloads, emoji, desktop-site mode,
  in-app updates without a store listing.
