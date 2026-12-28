# Limes 0.5.8.1 — hotfix: hybrid only for plans with no rejected runs

**Limes 0.5.8.1 is a hotfix for 0.5.8 (28 December 2026).** One line in the compositor: `HYBRID_MAX_REJECTED_RUNS: usize = 24 → 0` — hybrid (quad-plan) is used only for plans **with no rejected runs**; if a frame has rejected runs (`rejected > 0`), the frame goes oldpath (tiled replay). In 0.5.8 the default enabled hybrid on 6–17% of scroll frames and lost ~40–45% fps on them. The 0.5.8 composition is unchanged; no other code changes.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

**How we measured.** Moto G60s (Mali-G76 MC4, 1080×2460, 120 Hz) and Tecno KL7 (Mali-G57 MC2, Android 14, 60 Hz), JIT ON, production defaults. **A/B 0.5.8 final (threshold 24) vs threshold 0** — `059-AB-058-VS-0-q4.md` (Moto, LBSwap fps; `Limes-059-058thr.apk` = 0.5.8 final + diag), **Tecno 60 Hz** — `TECNO-60HZ-AB-059.md`, **fix-code smoke** — `CANDIDATE2-SMOKE-059.md` (`Limes-059-hybridoff.apk`, vc55 / 0.5.9-candidate2, commit `d65c3c76cbd`). **There is no separate full QA verdict for 0.5.8.1**; x500/scroll/Q1/p4/13 pages were not re-measured on 0.5.8.1 — expected as in 0.5.8 (x500 is unaffected: hybrid is not used there).

## What was fixed

- **1 line:** `Services/Compositor/Rust/src/presenting/mod.rs`: `const HYBRID_MAX_REJECTED_RUNS: usize = 24;` → **`= 0;`** (+ comment). Commit `d65c3c76cbd` (branch `feat/059-hybrid-off`, from 0.5.8 final `3d93b1bb434`; no diag/override/gates); release commit — `5ba3b4cf6d1c7cac9555e1b7c9f35e54d91a0863`.
- **Meaning:** hybrid (quad-plan) only for plans with no rejected runs; plans with `rejected > 0` → oldpath (tiled replay), as rv2off. Behaviour for `rejected == 0` plans — as in 0.5.8 (unchanged; separate pages with `rejected == 0` were not checked).
- **Why:** a hybrid frame costs raster.paint 1.2–16 ms (drawing ~50–350 quads + replaying rejected runs) vs oldpath 0.30–0.40 ms (tiles in cache). In 0.5.8 hybrid was enabled on 6–17% of scroll frames, but that cost ~40–45% fps.

| Scenario (Moto 120 Hz) | 0.5.8 (threshold 24) | 0.5.8.1 (threshold 0) | What |
|---|---:|---:|---|
| wiki en Main_Page | 30.6 fps | **50.8 fps** (A/B, n=6); final smoke — oldpath, **~50–103 fps** (n=2–6: 48.7 / 103.4) | hybrid 30/180 (17%) → 1/330 (2/570) |
| tenlux.tech | 32.2 fps | **58.0 fps** (A/B, n=6); final smoke 57.8–60.4 (n=1–15) | hybrid 17/300 (6%) → 2/360 (3/1080) |
| x500 | 101.3 fps | 102.2 fps (A/B); final smoke 102.3–103.2 (n=20–21) | **unchanged**: plan None (`reason=draw-canvas`), hybrid not used |
| habr | oldpath (hybrid 1%) | oldpath (unchanged) | forced hybrid 16 ms/frame, 6.6 fps — not used |
| wiki ru “Россия” | oldpath | oldpath (unchanged) | rejected 52–53 ≫ 24 → oldpath even in 0.5.8; QA 6/6 good 8.33 ms |
| Tecno (60 Hz) | wiki 57.7 / tenlux 52.5 | wiki 56.2 / tenlux 51.6 | **no difference**: `rv2-gate` = off (`mali_g57=true`), hybrid not used |

- **Fix-code smoke (Moto, candidate2, `d65c3c76cbd`):** tenlux **med 59.9 fps** (oldpath; hybrid 3/990), local wiki copy **107.6 fps** (oldpath; hybrid 2/450), **FATAL 0**; remote wiki was down at 17:28–17:30 → not re-measured on candidate2; on 0.5.8-ab with threshold 0 remote wiki gave 50.8 fps (the same code + the 24→0 line).
- **Final 0.5.8.1 smoke (Moto; q4-jit + msaa):** std vc56/`0.5.8.1` — `install -r` over 0.5.8: wiki en Main_Page — oldpath, **~50–103 fps** (n=2–6: med 48.7 from q4-jit, 103.4 from msaa; content/window; 30.6 on 0.5.8 due to hybrid 30/180), tenlux **57.8–60.4** (n=1–15; 32.2 on 0.5.8), x500 **102.3–103.2** (n=20–21; as 0.5.8), ru “Россия” 78.2 (n=3, oldpath); **FATAL=0, ANR=0**, crash buffer empty. izzy vc1048/`0.5.8.1-izzy`: `install -r` → tenlux launch OK (mean 28.5), **FATAL/ANR=0**; then std restored.
- **The effect is on rv2-on devices (Moto: wiki en, tenlux).** On the Tecno (`rv2off`), x500, habr and ru “Россия” — unchanged.
- **Honestly:** `rejected == 0` pages were not checked separately (hybrid there is as in 0.5.8); remote-wiki fps on candidate2 was not captured (Wikipedia was down; the equivalent is 50.8 fps on the same code with threshold 0; final smoke wiki en — ~50–103 fps, n=2–6, depends on content/window); the Tecno measurement is indirect (0-vs-24 no difference, hybrid is disabled by the gate).

## Builds and installation

- **Standard APK:** `limes-0.5.8.1-arm64.apk` — 95,648,527 bytes, versionName `0.5.8.1`, versionCode **56**, SHA-256 `54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766`; JIT ON, TenLux; built-in updater 0.5.1 (as in 0.5.8).
- **izzy build:** `limes-0.5.8.1-izzy-arm64.apk` — 95,648,023 bytes, versionName `0.5.8.1-izzy`, versionCode **1048**, SHA-256 `9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927`; the same code, `IZZY_BUILD=true`, **no built-in updater** (updates via F-Droid), signed by TenLux; a separate build; smoke — Moto: `install -r` → vc1048 / `0.5.8.1-izzy`, tenlux launch OK (mean 28.5), **FATAL/ANR=0**; std smoke — see “Final 0.5.8.1 smoke” (wiki en oldpath ~50–103 fps, tenlux 57.8–60.4, x500 102.3–103.2, FATAL/ANR=0).
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), TenLux signature (`340eca92…`), `tech.tenlux.ladybird` package: installs **over 0.5.8** (vc55 / izzy 1047), 0.5.7 (vc53 / 1045), the 0.5.6 pre-release (vc46 / 1042), 0.5.5 and older 0.5.x with data kept (`Settings.json`, DNS settings, per-site zoom map). izzy is a separate build (versionCode 1048).
- **Composition — the same as 0.5.8:** the 0.5.7 base (UX package, A3H, Q4 V2, DNS-UX, upstream 2026.53, present-auto, DNS curtain, Q1 42.2, p4 75.3/74.8, rv2off + inline-clip) + landscape fix (auto-FIFO in landscape + swapchain recreate), scrollbar “Minimal” (cycle System → Classic → Minimal; Classic untouched), DNS auto-retry (1.5/4/8 s), address bar auto-hide after 6 s, W2b (fling decay by wall time 120), B3.1/B3.4a/B3.5. No new settings; `dirty-quad`/`scroll-shift`/`renderer-v2-*`/`rotate-recreate-off`/`gpu-diag` flags are test/override only.
- **Links:** site — [tenlux.tech/limes](https://tenlux.tech/limes/); release page — RU: https://tenlux.tech/limes/release-0.5.8.1/, EN: https://tenlux.tech/limes/release-0.5.8.1/en/; GitHub — https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.8.1; changelog — [changelog.json](https://tenlux.tech/limes/changelog.json). 0.5.8 stays available; 0.5.9 is next.

## Limitations (same as 0.5.8)

- **120 Hz on the Moto — known issue:** fast scrolling may produce stripes/broken glyphs (a timing race; clean on 60 Hz; workaround — 60 Hz). **Light “wobbling” on the Tecno** (minor, no numbers) — not fixed. **Landscape fps is lower** — 20→8 after rotation (60 Hz screen; hybrid on `rejected > 0` is now not enabled; not optimised); portrait did not regress (110–114 fps, ref 120).
- **QA 0.5.8:** cand15 x500 median **105.1** (3/3 ≥104; fence clean), scroll **6/9 good** (8.34–8.38; 2 slow + 1 mid — the Moto bimodal state); 0 FATAL/ANR. 0.5.7/cand6: x500 105.0, scroll 9/9 good. 0.5.8 final: Moto smoke (wiki/tenlux/landscape/auto-hide; FATAL 0); final std/izzy installed and checked; the Tecno is on the final 0.5.8 (vc55). Q1/p4/13 pages were not re-measured on 0.5.8/0.5.8.1 (as in 0.5.7: Q1 42.2, p4 75.3/74.8, 13 PASS).
- **0.5.8.1:** no full QA; candidate2 smoke (tenlux 59.9 fps, local wiki 107.6, FATAL 0); x500/habr/ru-wiki/Tecno — unchanged per the A/B; known issues — the same.
- The rest — as in 0.5.8: artefacts during fast scrolling on G57 are possible (please report); `rejected == 0` pages were not checked; DNS auto-retry T3/T4 were not re-checked on the port; the auto-hiding bar — some cases not re-checked; B3.2 reverted, B3.3 no code, B3.4b postponed; ASurfaceControl/1b chevrons/DNS-retry tails/Android improvements — not in 0.5.8.1. Details — in the 0.5.8 notes.

## Checksums
- `limes-0.5.8.1-arm64.apk` — 95,648,527 bytes, versionCode 56, versionName 0.5.8.1, SHA-256 `54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766`.
- `limes-0.5.8.1-izzy-arm64.apk` — 95,648,023 bytes, versionCode 1048, versionName 0.5.8.1-izzy, SHA-256 `9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927`.
