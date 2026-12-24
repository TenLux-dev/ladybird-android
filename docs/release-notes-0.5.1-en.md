# Limes 0.5.1 — faster updater, readable What's new and Q4 JIT callbacks

Patch release of 25 December 2026 for Limes 0.5.0. Three things: the **built-in updater** now downloads with six HTTP Range streams, resume, mirrors and progress in MB/s, ETA and MB; **“What's new” and the update description** render `**bold**`, `` `code` `` and `*italic*`; the **Q4 JIT slice** speeds up callbacks of built-in functions — `map(String)` **69.9 → 13.8 ms (−80%, ~5×)**, `filter(Boolean)` **74.0 → 15.6 ms (−79%)**, `map(Number)` **82.2 → 25.8 ms (−69%)**. On a local 2 MiB/s-per-connection stand six threads gave **11.51 MB/s vs 2.06** for a single stream (×5.6); on the real Moto→tenlux channel — **22.45 s / 4.24 MB/s vs 23.36 s** for 0.5.0 (0–2×, network-dependent). WebGPU and the 0.4.9 performance package from 0.5.0 are included.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

**How we measured.** Moto G60s (Mali-G76 MC4, 1080×2460, 120 Hz), JIT ON, production defaults. Updater — real Moto→tenlux channel (0.5.1 testurl build; baseline — 0.5.0) and local throttled stands at 2 MiB/s per connection (Range and non-Range); resume — on a debug build. Q4 — same-session A/B on the Moto; Test262 — full tc39/test262 on the host LibJS build with JIT; V3-QA — independent verification of the candidate. The Tecno was not touched; EN locale and the izzy updater were not tested separately.

## What's changed in 0.5.1

### At a glance

| What | 0.5.0 | 0.5.1 |
|---|---:|---:|
| Updater, local 2 MiB/s-per-connection stand | 2.06 MB/s (single) | **11.51 MB/s (6 threads, ×5.6)** |
| Updater, real Moto→tenlux | 23.36 s (~4.07 MB/s) | **22.45 s / 4.24 MB/s** (also 16.01 / 5.94 and 11.94 / 7.97) |
| Progress | % only | **% · MB/s · ~N s left · downloaded / total MB (10⁶)** |
| “What's new” / update description | plain lines | **bold, mono, italic, bold+code** |
| Q4: `map(String)` / `filter(Boolean)` / `map(Number)` | 69.9 / 74.0 / 82.2 ms | **13.8 / 15.6 / 25.8 ms (−80% / −79% / −69%)** |
| x500, Moto | 103.8 (median) | **104.6 / 104.3 / 104.5** |
| Built-in Objects ×6 | 24.4–28.2 s | **24,370–27,527 ms, median 25,345, all ≤28 s** |
| Test262 JIT | 53,530 / 579 / 2 / 0 | **53,530 / 579 / 2 / 0, per-file diff 0** |

### Updater: six threads, resume, mirrors, MB/s and ETA

**How it downloads.** `probe`: `HEAD` (Accept-Ranges/Content-Length); if that gives nothing — `GET Range: bytes=0-0` (`206` + `Content-Range: bytes 0-0/total`); otherwise a single stream. With Range and size ≥4 MB — `THREADS=6`: chunks `total/n` go to `ladybird-download.tmp.part<i>`, `Range: bytes=start+have-end`. **Resume:** `have = partFile.length()`, continue from `base+have`; `partinfo` (`total|mod|sha`) resets parts when the manifest changes. Up to **3 retries** per chunk with backoff, `Content-Range` and length checks; on error — `shutdownNow`, parts are cleaned, **fallback to a single stream**; then merge, length check and SHA-256.

**Mirrors.** `candidateUrls = [update.url] + update.mirrors` (dedupe). For each candidate: download → verify **SHA-256**; error/mismatch — clean up and try the **next URL**; all failed — error. SHA mismatch → toast “Обновление повреждено” (update corrupted), the file is deleted, the installer does not open. `mirrors` are read from `latest.json` (top-level, `apk`, `izzy`); an old manifest without mirrors works. In 0.5.1 `url` is the site primary (`https://tenlux.tech/limes/download/…`), `apk.mirrors` is the GitHub asset.

**Progress.** Speed — a 0.5 s window (in parallel, from a shared `AtomicLong`), ETA = `ceil(remain/speed)`; line: `42% · 2.42 MB/s · ~18 s left · 38.2 / 95.2 MB`. **MB = 10⁶** (not MiB); speed below 10 MB/s — two decimals, above — one; updates every 0.5 s, the final one — 100% and “verifying”. Average speed goes to logcat only; on resume it is total/attempt time and is inflated (log, not UI).

**Measurements (MB = 10⁶):**

| Scenario | Result |
|---|---|
| A. Real primary (tenlux, 95,182,993 B), 6 threads | **22.45 s → 4.24 MB/s**, SHA ok |
| B. primary 404 → `mirrors[0]` (tenlux) | **16.01 s → 5.94 MB/s**, SHA ok |
| A′. Real primary, another run | 11.94 s → 7.97 MB/s |
| G. Old 0.5.0, single stream, same tenlux | **23.36 s** (~4.07 MB/s) — baseline |
| E. Local Range, 2 MiB/s per connection, 6 threads | **8.27 s → 11.51 MB/s** |
| F. Local no Range, 2 MiB/s, single stream | **46.27 s → 2.06 MB/s** |
| H. Resume: kill after 3.4 s, 6 parts = 41,418,752 B | restart → **finished in 4.80 s**, SHA ok |
| C. Bad SHA in the manifest | ~11.9 s → `SHA-256 mismatch` → toast “update corrupted”, file deleted, no installer |

**Honestly:** ×5.6 is the local stand where each socket is capped at 2 MiB/s. On the real Moto→tenlux channel the total is ~4–8 MB/s and six threads give **0–2×** (22.45 / 16.01 / 11.94 s vs 23.36 s single) — it depends on the network and server. Resume was tested on a **debug** build (release is not debuggable); the release logic is the same, but it is worth a real post-release check. Full installation was not confirmed: we verified “up to the installer” — download → SHA → `install()`/system permission screen. Reverse mirror order was not tested; EN locale was not tested; the izzy build disables the updater (`IZZY_BUILD`).

### Markdown in “What's new” and the update description

`LucentDialogs.kt` (+100/−1): the shared `changelogSheet()` (update sheet, “What's new” from `assets/changelog.json`, check from settings) renders lines via `changelogMarkdown`/`changelogBullet`: `**bold**` → bold, `` `code` `` → monospace, `*italic*` → italic, `**bold `code`**` → bold+mono, `*a **b** c*` → italic with bold inside; lines without markup are as before (plain TextView, “•  ” prefix and wrapping untouched). Inside `` `code` `` markup is literal; unclosed markers and a lone `*` (“2 * 3”) stay text; `****` produces no span; `***` and bold-in-bold are not supported.

Verified on the testurl build (vc42): screenshot `round44/shots/md1-update-sheet.png` — bold heading, mono code, bold+mono, italic+bold, a plain line with “•  ”; ui_dump confirms no `**` or `` ` `` in the text; **0 crashes**; the parser also passed a mirrored Python test (10 cases). The live sheet on the release 0.5.1 APK was not shown: production `latest.json` was 0.5.0/vc40 < vc41; after 0.5.1 is published it becomes current. EN locale was not tested; a separate “What's new” run from `assets/changelog.json` was not done — it is the same `changelogSheet()`.

### Q4 / JIT callbacks: a minimal slice

0.5.1 includes a **minimal Q4 slice** (not the whole wave): 9 commits + the pilot floor on top of the 0.5.1 base, **47 files, +4502/−491** (Q4 delta; 51 files, +4541/−548 with the floor), only `Libraries/LibJS/**` and `Tests/LibJS/**` (+ `JIT/ARCHITECTURE.md`). The merge of `perf/jitcb3-050` into `feat/0.5.1-q4` had no conflicts. Pilot Intrinsics (Map/TypedArray) + `c30 → b71 → 469 → afa5`; **afa5** calls the callback of an inlined builtin like a known callee.

**Same-session A/B on the Moto (0.5.1 base → Q4 candidate, release, JIT):**

| Call | 0.5.1 | Q4 | Δ |
|---|---:|---:|---:|
| `map(String)` | 69.9 ms | **13.8 ms** | **−80% (~5×)** |
| `filter(Boolean)` | 74.0 ms | **15.6 ms** | **−79%** |
| `map(Number)` | 82.2 ms | **25.8 ms** | **−69%** |

**Honestly:** the win is for `String`/`Boolean`/`Number` callbacks of built-in `map`/`filter`; **user-defined callbacks are unchanged**. **`r35/r41 CallSlowPath.Call 1→0` is NOT achieved:** afa5 fixes the callback of an inlined builtin, not the cold wrapper; r35/r41 on Q4 are the same as baseline (map len=108 nodes=124 … Call:1 stays). `r31-cb-bench` is the 0.5.0 line (find 12, findIndex 13, map 27, filter 27, forEach 21–22, some 14–15, every 15, reduce 14, early 1, closure 33, map.closure 47, thisArg 34, bound 53–54, native 0 ms). Built-in Objects are unchanged: 6 runs **24,370 / 25,127 / 25,177 / 25,513 / 25,747 / 27,527 ms**, median **25,345**, all ≤28 s (0.5.1 baseline — 24.85–25.50 s, median 25.31). Slice limits: dynamic fast path only for `FunctionPrototypeCall`; `known_apply_arguments` omitted; known gaps — 5 IR CHECK, collection-lookup-hoisting (LICM), `GetPrototypeOf`, typed-memory-builtins (no `jit.helperDeclineCount`). No Chrome comparison; no parity claim.

**Test262 and tests.** Host Test262 JIT (0.5.1+Q4): 54,111 → **53,530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT**, PROCESS/METADATA/HARNESS/RUNNER — 0; per-file diff **0** against baseline 0.4.8-JIT and ROUND38-JIT; non-PASSED set == baseline. V3-QA on the Moto (candidate `feat/0.5.1-q4 @ 755d137d55b`): `r32-dom` **48/48**, `r33-style` **51/51**, `r19-array` **133/133**, `r22-sort` **63/63**, `r23-cssom` **52/52**, `r27-remove` **37/37**, `r29-regexp` **59/59**, `r30-freeze` **60/60**, `splice-test` **55/55**, TA **57/46/66/17**, `webgl-texbuf` **17/17**; **x500 104.6 / 104.3 / 104.5** (all ≥103; `WEBGL-FENCE`: timeouts=0, fallbacks=0, cpu_waits=0); **0 FATAL/SIGSEGV/ANR**.

### What else we tested

| Check | Result |
|---|---|
| Test262 JIT (0.5.1+Q4) | **53,530 / 579 / 2 / 0**, 0 timeout/crash, per-file diff 0 |
| V3-QA device (candidate 0.5.1+Q4) | r32-dom 48/48, r33-style 51/51, r19-array 133/133, r22-sort 63/63, r23-cssom 52/52, r27-remove 37/37, r29-regexp 59/59, r30-freeze 60/60, splice 55/55, TA 57/46/66/17, webgl-texbuf 17/17 |
| x500 ×3 / Built-in ×6 | **104.6 / 104.3 / 104.5**; Built-in 24,370–27,527 ms, median **25,345**, all ≤28 s; `WEBGL-FENCE` clean (timeouts=0, fallbacks=0) |
| izzy APK on the Moto | `install -r` over the standard build (vc1037): WebGPU auto — cube, readback `MATCH=true`, rAF 119–120 fps; x500 **105.0**; 0 crashes |
| Updater / markdown | A/B/C/E/F/G/H — OK; testurl screenshot + ui_dump, 0 crashes; EN locale and release sheet not tested |
| Crashes | **0** FATAL EXCEPTION / Fatal signal / SIGSEGV / ANR |

## Known limitations

- **Patch release:** 0.5.1 = 0.5.0 (WebGPU zero-copy, 0.4.9 performance, up052) + the 6-thread updater with resume/mirrors/speed/ETA + markdown in “What's new” + the Q4 JIT slice; there are no new features beyond that. The 0.5.0 regressions were re-run in V3-QA and are green (see above).
- **Updater speed depends on the channel.** ×5.6 (11.51 vs 2.06 MB/s) is the local throttled stand at 2 MiB/s per connection. On the real Moto→tenlux: 22.45 / 16.01 / 11.94 s (4.24 / 5.94 / 7.97 MB/s) vs 23.36 s for 0.5.0 → **0–2×**, unstable; the channel gives ~4–8 MB/s. We do not claim “6× faster” on a real channel.
- **Resume/install:** resume was tested on a debug build (release not debuggable): 41,418,752 B already present → finished in 4.80 s, SHA ok; the release logic is the same but was not tested separately. Full installation was not confirmed — verified up to the system installer screen. The `average` in logcat on resume is inflated.
- **Mirrors:** the primary→mirror fallback was tested (404 → mirrors[0], 16.01 s / 5.94 MB/s); reverse order was not. The izzy build disables the updater (`IZZY_BUILD`). EN locale was not tested (the device is ru).
- **Markdown:** tested on the testurl build (screenshot + ui_dump, 0 crashes); the live sheet on the release APK was not shown because production `latest.json` was 0.5.0/vc40 < vc41; EN locale was not tested; `***`/bold-in-bold and unclosed markers stay literal.
- **Q4:** A/B `map(String)` 69.9→13.8 (−80%, ~5×), `filter(Boolean)` 74.0→15.6 (−79%), `map(Number)` 82.2→25.8 (−69%); user-defined callbacks unchanged. **`Call:1→0`/r35/r41 are NOT achieved**; r31/Built-in are the 0.5.0 line. This is a minimal slice (9 commits + pilot floor, 47 files, +4502/−491), not the whole wave; dynamic fast path only for `FunctionPrototypeCall`; `known_apply_arguments` omitted; gaps: 5 IR CHECK, LICM, `GetPrototypeOf`, typed-memory-builtins.
- **Test262:** host JIT 0.5.1+Q4 — 53,530 / 579 / 2 / 0, 0 timeout/crash, per-file diff 0; non-PASSED == baseline. ECMAScript only; WebGPU/updater/markdown/LibWebView/Android are not covered; host x86_64, not Android; the 579 FAILED are known unsupported features.
- **Coverage:** Moto G60s (Mali-G76 MC4); the Tecno was not touched; izzy APK — verified on the Moto (`install -r` over the standard build): WebGPU I5 auto — cube, readback `MATCH=true`, rAF 119–120 fps, x500 **105.0**, 0 crashes; a fresh install/F-Droid update was not tested; PSS/long soak were not measured; x500 — 3 runs; 0 crashes/FATAL/ANR. Functional limitations of 0.4.5–0.5.0 remain (Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, PWA without push/background sync/WebAPK, TenVault read-only); WebGPU limitations of 0.5.0 are unchanged.
- **Unofficial build.** Limes 0.5.1 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Upgrade notes

- **Standard APK:** `limes-0.5.1-arm64.apk` — 95,188,321 bytes (95.2 MB), versionName `0.5.1`, versionCode **41**, SHA-256 `f0642d8c051f6a767e96eeaaa97ad0c1bb03ebcebcf72184517c70e2a9d3bf85`. Built-in updater (6 threads, resume, mirrors, MB/s and ETA).
- **izzy build:** `limes-0.5.1-izzy-arm64.apk` — 95,187,829 bytes (95.2 MB), versionName `0.5.1-izzy`, versionCode **1037**, SHA-256 `b32a431e00ab24a92aded74583957d87959687b9ee66194a13be6f8515875e3d`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid. **Verified on the Moto** (`install -r` over the standard build): WebGPU auto — cube, readback `MATCH=true`, rAF 119–120 fps, x500 **105.0**, 0 crashes; a fresh install and an F-Droid update were not tested.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); package `tech.tenlux.ladybird` is unchanged, so 0.5.1 installs over 0.5.0 with data kept.
- **Manifest:** `https://tenlux.tech/limes/latest.json` (`url` — site primary `https://tenlux.tech/limes/download/limes-0.5.1-arm64.apk`, `apk.mirrors` — GitHub asset, `izzy.mirrors`, `notes_url`/`changelog_url` on the site) and `https://tenlux.tech/ladybird/latest.json` point to 0.5.1 (vc41); the 0.5.1 updater follows `mirrors` when the primary is unavailable.
- **What is inside:** 0.5.1 is a JIT build with production defaults; no new settings or flags. Sources: branch `feat/0.5.1-q4`, commit `755d137d55b9725e1035638fd2b923deddfe3a16` (merge `perf/jitcb3-050` → `fix/changelog-markdown-051`, 0 conflicts; base — `release/0.5.0` @ `810c09cadd9` + 4 updater/markdown/bump commits). Build: standard 365 s, izzy 56 s; `apksigner` OK for both; `aapt2`: 41/0.5.1, 1037/0.5.1-izzy.
- **Links:** site — [tenlux.tech/limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page — [tenlux.tech/limes/release-0.5.1](https://tenlux.tech/limes/release-0.5.1/); GitHub — [release v0.5.1](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.1); benchmarks — [Limes Bench](https://tenlux.tech/limes/lab/); changelog — [changelog.json](https://tenlux.tech/limes/changelog.json).
- **Thanks** to everyone who tested the night updater builds and sent reports: 0.5.1 is the result of many runs on a real device and honest “stand vs channel” measurements.

## Checksums
- `limes-0.5.1-arm64.apk` — 95,188,321 bytes, versionCode 41, versionName 0.5.1, SHA-256 `f0642d8c051f6a767e96eeaaa97ad0c1bb03ebcebcf72184517c70e2a9d3bf85`.
- `limes-0.5.1-izzy-arm64.apk` — 95,187,829 bytes, versionCode 1037, versionName 0.5.1-izzy, SHA-256 `b32a431e00ab24a92aded74583957d87959687b9ee66194a13be6f8515875e3d`.
