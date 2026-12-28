# Limes 0.5.10 — update: smoother scrolling (W4 + FF fling + raster 1.0) and an easter egg; plus the 0.5.9 security fixes

**Limes 0.5.10 is an update (29 December 2026).** A small but pleasant release: the scrollbar no longer runs ahead of the content (W4 — the Tecno “wobble”), fling physics reworked in the spirit of Firefox/Vedalia (time-based decay + momentum carried by a repeated flick), full resolution while scrolling (raster 1.0), and a little easter egg on the first launch after the update. The 0.5.9 security fixes (#19920 extension Referer, #20378 HSTS trailing dot) are in place. No other perf/UI changes beyond 0.5.9.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

**How we measured.** Moto G60s (Mali-G76 MC4, 1080×2460, 120 Hz) and Tecno KL7 (Mali-G57 MC2, Android 14, 60 Hz), JIT ON, production defaults. **0.5.10 = 0.5.9 + W4 (default ON) + FF fling (default ON) + easter egg + raster 1.0 (default)**; 0.5.9 = 0.5.8.1 + #19920 + #20378. Sources: `RELEASE-0510-BUILD.md` (final APKs, release-APK QA gate), `RELEASE-0510-RC.md`, `059-FF-FLING.md`, `059-W4-SCROLLBAR-FIX.md`, `059-PLACEHOLDER-EGG.md`. **QA:** independent QA q4-qa (Moto, `QA-0510-FINAL.md`) — **OK/GO**; the release-APK QA gate is in `RELEASE-0510-BUILD.md` (Moto, q4-jit self-QA) plus the RC runs; 13 pages **744 pass / 0 fail**, 0 FATAL/ANR.

## What's new in 0.5.10

| What | Result |
|---|---|
| **W4 — the scrollbar waits for the content (Tecno)** | during a fast fling the scrollbar updated before the content at the new offset was drawn, so the bottom seemed to lag (wobble). Now scrollbar-only damage at the right edge expands to the full raster → the scrollbar and the content always show the same position; the scroll invariant is 0/0; W4 ON by default. |
| **FF fling — like Firefox/Vedalia** | time-based decay `exp(-k·dt)`, k=1.25/s (the same on 60 and 120 Hz); a repeated flick carries the remaining momentum (carry 0.68). Moto: single **1664→3514 px (+111%)**, repeat **2983→12897 px (×3.7)**; Tecno: single **1333→2757–2820 (+107%)**, repeat **2529→10288 (×4.1)**. **Medium is ~22% shorter** (Moto 731→571, Tecno 573→448) — deliberate, into the Firefox/Vedalia corridor (586–587 / 433–504). Off: `ff-fling-off.flag`. |
| **Raster 1.0 while scrolling** | previously a frame was drawn at 0.75 during scrolling and “grew back” after stopping; now it stays at 1.0 in motion — text and edges stay sharp. S0: 0.75 vs 1.0 shows no speed difference (Moto 8.34/8.33, Tecno 16.77/16.75); pixel RC vs 0.5.9: mean_abs 0.207, changed 0.13%. 0.75 can be restored with `raster-scale.flag=0.75` (or `raster-scale-off.flag` — 1.0). |
| **Easter egg on the first launch after the update** | “Help, I am trapped…” / «Помогите, я запер…» — a start-page scene: typewriter → hold → backspace → normal hint; shown **once per version** (`last_seen_version_code`), cancelled by focus/input/onPause; static under reduce motion. If the data is already from vc58 (e.g. the Tecno) it is not shown. |
| **Security (from 0.5.9)** | the extension URL (its unique id) is no longer leaked to sites as Referer (#19920); HSTS now also applies to trailing-dot names — `example.com.` (#20378). No CVE claimed; no perf/UI changes from 0.5.9. |

## Verification (Moto, release APK; `RELEASE-0510-BUILD.md`, `dirtydom/rc0510/`)

- **Install:** std `install -r` over 0.5.9 (vc57) → **vc58 / 0.5.10**, cold launch OK.
- **Easter egg:** first launch after the upgrade — UI dump: «Помогите, я запер…» (both hint fields), logcat `PLACEHOLDER-EGG: сценка показана (versionCode=58)`; second launch — normal hint → **exactly once**.
- **13 pages:** **744 pass / 0 fail, crash 0** (13/13).
- **x500 ×3:** **104.2 / 104.3 / 104.2 → median 104.2** (≥104); FENCE clean: timeouts/fallbacks/failures 0, bad 0. (RC: 106.1/104.2/105.2 → 105.2; FF-ON retest 105.3/104.2/103.6 → 104.2.)
- **scroll_probe:** tenlux — median **8.34 ms**, p95 15.89, p99 16.8, jank15 7.2%, fps **112.0**; wiki — median **8.36**, but **in that run remote wiki hit a load stall** (p95 58.71, max 495.9, jank15 27.7%); on the RC wiki was 8.34 / p95 16.69 / jank 7.2% / fps 112.0. Not a 0.5.10 regression (remote wiki is unstable; the RC run was even).
- **W4 invariant with FF ON** (Tecno, gpu-diag ×2): scrollbar-column-with-new-off = **0 / 0** ✓; **FF ON** — single/repeat A/B on the RC code (above); pixel/ghost RC vs 0.5.9: mean_abs 0.207, changed 0.13% — identical.
- **IZZY:** `install` → **vc1050 / 0.5.10-izzy** → launch tenlux → OK, crash 0.
- **0 FATAL/ANR:** crash buffer 0, picks crash 0, x500 bad=0. Tecno: 0.5.10 release (vc58, data kept, `lastSeen=58` → easter egg not shown), flags only `gpu-compositor-active`, unlocked; Moto returned to 0.5.9 vc57 clean (QA stand).

## Limitations (honestly)

- **120 Hz on the Moto G60s is still a known issue:** fast scrolling at 120 Hz can produce stripes/broken glyphs (a timing race; workaround — 60 Hz). 0.5.10 does not fix it.
- **Landscape on the Tecno:** rotation works (auto-FIFO + recreate from 0.5.8), but landscape fps is lower (20→8 after rotation) — not optimised; portrait 110–114 fps (ref 120).
- **The Tecno “wobble” is fixed (W4):** it was the scrollbar lagging behind; now scrollbar = content. We do not claim any other “wobble” fixes in 0.5.10.
- **Fling:** single and series got longer (single +111%, repeat ×3.7 on Moto; +107% / ×4.1 on Tecno), while **medium is ~22% shorter** — deliberate, into the Firefox/Vedalia corridor. If you want medium longer, there are knobs (`scroll-quad-exp.flag`, `scroll-quad-off.flag`).
- **x500 is noisy** (104.2 median, n=3; no ≥104 guarantee); **Q1 42.2 ms** (the ≤35–40 target is not met) and **p4 75.3–74.8 ms** are from 0.5.8 and unchanged in 0.5.10; 13 pages 744/0.
- **Not Chrome:** Ozon antibot; no Widevine/DRM; signed Mozilla XPI only (no Chrome Web Store/CRX); PWA without push/background sync; translation — ML Kit ru↔en, Google Play Services required; no comparison with Chrome was made.
- **WebGPU is simplified** (MSAA 4×, depth24plus, compute; not the full spec; tested on the Moto G60s). Flags `ff-fling-off.flag`, `raster-scale.flag=0.75`, `scroll-quad-*.flag`, `gpu-diag.flag` are test/override only.
- **Independent QA q4-qa (Moto, `QA-0510-FINAL.md`) — OK/GO:** 13 pages 744 pass / 0 fail, x500 median 104.0 (104.6/101.1/104.0; FENCE clean), tenlux 9/9 good (8.33–8.35, p95 8.68–16.71, jank 4.0–10.5%), wiki fast-scroll ru 3/3 + en 2/3 (+1 fling miss; p95 8.53–16.58, no load stalls), easter egg 1× (after pm clear; not shown on a restored tab — by design), izzy vc1050 install/launch ✓, FATAL/ANR 0; q4-jit self-QA (release APK) confirmed (104.2; 744/0; tenlux 8.34/15.89).

## Builds and installation

- **Standard APK:** `limes-0.5.10-arm64.apk` — **95 676 951 bytes**, versionName `0.5.10`, versionCode **58**, SHA-256 `c3d7862a6506ce0ec3c232db326cdc9bd8cabafd3a09dc76fab104706bd2201c`; JIT ON, TenLux; built-in updater 0.5.1.
- **izzy build:** `limes-0.5.10-izzy-arm64.apk` — **95 676 439 bytes**, versionName `0.5.10-izzy`, versionCode **1050**, SHA-256 `7062dc996fc677031af3cfcf2738601f6f1dd179d7c786b78f3ff13cda9cf20f`; the same code, `IZZY_BUILD=true`, **no built-in updater** (updates via F-Droid), TenLux.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), TenLux signature (`340eca92…`), `tech.tenlux.ladybird` package: **installs over 0.5.9** (vc57 / izzy 1049), 0.5.8.1, 0.5.8, 0.5.7, the 0.5.6 pre-release and older 0.5.x with data kept (`Settings.json`, DNS settings, zoom map). izzy is a separate build (vc1050), installed from its own APK.
- Commit: `ddf598ef20b609ba68921469088dc959ebbed798` (branch `feat/059-0.5.10-rc`); logs: `build-0510-release.log` (224 s), `build-0510-izzy.log` (327 s). Composition: 0.5.9 + W4 + FF fling + easter egg + raster 1.0; nothing else.
- **Links:** site — [tenlux.tech/limes](https://tenlux.tech/limes/); release page — RU: https://tenlux.tech/limes/release-0.5.10/, EN: https://tenlux.tech/limes/release-0.5.10/en/; GitHub — https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.10; changelog — [changelog.json](https://tenlux.tech/limes/changelog.json); benchmarks — [Limes Bench](https://tenlux.tech/limes/lab/).

## Checksums
- `limes-0.5.10-arm64.apk` — 95,676,951 bytes, versionCode 58, versionName 0.5.10, SHA-256 `c3d7862a6506ce0ec3c232db326cdc9bd8cabafd3a09dc76fab104706bd2201c`.
- `limes-0.5.10-izzy-arm64.apk` — 95,676,439 bytes, versionCode 1050, versionName 0.5.10-izzy, SHA-256 `7062dc996fc677031af3cfcf2738601f6f1dd179d7c786b78f3ff13cda9cf20f`.
