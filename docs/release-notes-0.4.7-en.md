# Limes 0.4.7 — Array 8× faster, GC for heavy pages, and a swipe that no longer opens links

Release of 24 December 2026. This is a focused release about three things that annoyed us most: slow arrays on heavy pages, a garbage collector that ran too often on large pages, and a swipe that sometimes opened a link instead of scrolling. In our local Array test on the Tecno (GPUScore-compatible), time dropped from 70.3 to 8.16 s — about 8.6× faster; on the Moto, from 50–82 to 10.79 s. The GC got an adaptive ceiling: on pages with 68–105 MB of live data it no longer wakes up every 16 MB. A slow swipe and a fast flick no longer click links, and a single tap still works. Everything from 0.4.6 (full-resolution WebGL, JIT, nursery-lite, lazy `.buffer`) and 0.4.5 is still here.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

**How we measured.** Moto G60s (1080×2460, 120 Hz) and Tecno (Android 14; x500 reference is about 106 fps). The local Array test is `r17-search` / a GPUScore-compatible scenario (the same phases 4–5, N=3500) plus a local copy of the GPUScore Array test. The full GPUScore site was not run in this round, so **the 0.4.7 Overall was not re-measured** — only Array-test time and local checks. Swipes were driven with `adb shell input` on a page with 80 links and on Google search results. Numbers depend on the device and heat; this is not a promise for every site.

## What's changed in 0.4.7

### At a glance

| What | 0.4.6 | 0.4.7 |
|---|---|---|
| Local Array test, Tecno | 70.3 s | **8.16 s** (×8.6) |
| Local Array test, Moto | 50–82 s | **10.79 s** |
| `p4` (array search), Moto | 430 ms | **122 ms** (Tecno 111 ms) |
| `p5` (`unshift`/splice/shift), Moto | 141 ms | **7.7 ms** (Tecno 7.0 ms) |
| GC during Google scrolling, ~20 s, Moto | 12 collections / 971 ms | **7 / 572 ms** |
| x500, Moto / Tecno | 104–105 | **103.4 / 105.0** and **110.3 / 107.2** |
| 5-minute x500 soak, median | ~105 | **102.8**, GC 4.1% |
| Slow 4000 ms swipe over links | `click=1` | **`click=0`**, scroll grows |
| WAM `probe-timeout` on GPUScore | 1–2 | **0** |

### Array: splice, includes/lastIndexOf and unshift

**What it was.** Phase 1 of the Array Test (Sieve of Eratosthenes) calls `candidates.splice(k, 1)` about 74,000 times on an array of roughly 85,000 elements. Our packed `splice` fast path moved the tail **element by element** — about **1.8 billion moves per iteration**, taking 19.7 s. Two more operations took the slow generic route: `includes` and `lastIndexOf` (generic `get`/`has_property` per element), and `unshift` (a generic `has_property` + `get` + `set` loop).

**What we did:**

- **`splice` → bulk move.** The tail shift is now a single `core::ptr::copy` (overlapping ranges) with the tail cleared to `Value::EMPTY`. Phase 1: **19.7 → 1.3–1.7 s** (cold start 3.0 s) — 10–15× faster. The whole microbench: **20.6 → 2.0–2.3 s** (≈9×). For reference, Chrome 159 on the same Array test takes 2.6–2.9 s, so we are still slower — just no longer 20× slower.
- **`includes` and `lastIndexOf` get packed fast paths.** `includes` uses SameValueZero over a slice; `lastIndexOf` uses IsStrictlyEqual scanning from the end; the conditions match the already-fast `indexOf`. Holey, sparse and overridden arrays keep the old path — semantics are unchanged.
- **`unshift` gets one `ptr::copy` to the right** plus copying the arguments in; frozen/preventExtensions/non-writable length still take the generic path and throw TypeError.

**Numbers (`r17-search`, N=3500, ms; “before” is 0.4.6 on the Moto):**

| Operation | 0.4.6, Moto | 0.4.7, Moto | 0.4.7, Tecno | Chrome 159, reference |
|---|---|---|---|---|
| `includes` ×3500 | 162.6 | **24.9** | **23.0** | — |
| `lastIndexOf` ×3500 | 189.7 | **15.6** | **14.4** | — |
| `find` + `findIndex` ×1000 | 62.1 | 64.1 | 57.9 | — |
| **p4 total** | **430.4** | **122.2** | **111.4** | 47 |
| `unshift` ×500 | 126.5 | **0.6** | **0.6** | — |
| `splice(s,1)` from the end ×350 | 8.2 | **0.4** | **0.4** | — |
| `shift` ×500 | 0.7 | 0.6 | 0.5 | — |
| `splice(mid,0,x)` ×200 | 5.7 | 5.8 | 5.3 | — |
| **p5 total** | **141.4** | **7.7** | **7.0** | 3 |

`find`/`findIndex` (58–64 ms) are untouched in 0.4.7 — they are a JS implementation and need a native fast path or a JIT inline; left for next time. `splice(mid,0,…)` (5.3–5.8 ms) is also left as is.

**Local GPUScore-compatible Array test:** Tecno — **70.3 → 8.16 s** (×8.6), page start 1.0 s; Moto — **50–82 → 10.79 s** (×4.6–7.6), page start 19.9 → 2.47 s in r16 and 3.16 s in r17. Before the splice fix, the Array page start on the Moto took 19.9 s. In 0.4.6 the Moto Array test took 50–82 s depending on heat.

**Semantics:** the new `r17-array` — **67/67** on Moto and Tecno: `includes`/`lastIndexOf` (SameValueZero/NaN/−0/fromIndex/holes/sparse/array-like), `unshift` (many args, 12 args, holey/sparse, frozen/preventExtensions/non-writable length → TypeError, subclass, extra property, 3000+100). `splice` — **55/55**; `ta-semantics` 57/57, `ta-nursery-sem` 46/46, `ta-lazybuf-sem` 66/66, `webgl-texbuf` 17/17.

Separately: the `TypeError: … appendChild on null "_timingsEl"` in GPUScore is a **bug of the page itself**, not ours. Chrome on the Moto shows exactly the same exception with the same stack (`_addTiming` → `startPhase`): in the top-level document `createDashboard()` returns early, while the real test runs in an iframe. We fixed nothing there — and it does not affect the result.

### GC for heavy pages: a ceiling no lower than 2× live data

**What it was.** In 0.4.6 the threshold was hard-fixed at 16/16 MB. That is right for x500 with ~187 KB live, but heavy pages have 20–105 MB live — so the GC fired every 16 MB, several times a second. On a Google page (Moto) over ~20 s of scrolling: 12 collections and 971 ms; on a heavy generic run on the Tecno: 462 collections and 74 s over 15.7 minutes, pauses up to 307 ms. Invisible on x500, very visible on heavy pages.

**What we did.** In `LibGC/Heap.cpp` the ceiling became `max(fixed_max, 2 × live_cell_bytes)`: the fixed maximum no longer pushes the budget below two live heaps (the same minimum growth factor the GC itself considers reasonable). For a small heap (x500, ~0.2 MB live) `2×live` is far below 16 MB — behaviour is unchanged. On heavy pages the threshold grows with live data.

**Numbers:**

- **Moto, GPUScore, 130 s:** threshold **204 MB**; **99 collections / 3.79 s** — **2.9% of the time** with **1752 MB** allocated; the last collection took 220 ms.
- **Google scroll, ~20 s, Moto:** GC **12 / 971 ms → 7 / 572 ms**; threshold 16 → 40–43 MB. A single collection still takes ~100–160 ms (~21 MB of live data), so FPS in the short test did not change (39.8 → 39.1 — noise), but there are 1.5–2× fewer collections.
- **x500 is not broken:** Moto **103.4** (90.3–109.3) and **105.0** (102.2–107.9); Tecno **110.3** (94.5–119.2) and **107.2** (85.4–117.2). That is within the normal 0.4.6 spread (104–105 on the Moto; Tecno reference ~106).
- **5-minute x500 soak, Moto:** median **102.8**, mean 101.9, p5 94.9, min 2.0 (a short pause), max 111.2, n=296; GC 2379 collections, 12.45 s / 300 s = **4.1%**, threshold 16 MB, live 187 KB, last collection 5.3 ms; 0 lazybuf materialisations; 0 crashes.

**The price.** On heavy pages PSS can be higher by roughly **100–150 MB**, because collections are rarer. On the 8 GB Tecno that is fine; on devices with less memory it is worth watching. A single GC pause on a heavy page is still ~100–160 ms — the threshold changes the frequency, not the length of one pause.

### Swipe and tap: why links opened and what we fixed

**What it was (P0).** A slow swipe could open a link instead of scrolling; on release 0.4.6 it reproduced like this: `input swipe 540 1700 540 900 4000` on a page with 80 links → `click=1, link=13, scrollY=1312`. The causes were in touch handling:

- slop was measured **between adjacent MOVE events** (8 px), not from the touch-down point: a slow swipe moves in steps smaller than 8 px, so slop was never reached and UP was treated as a tap → `touchend` → LibWeb synthesised a `click`;
- after slop, `touchcancel` was sent only on the **next** MOVE (the engine's verdict arrives asynchronously); if there was only one MOVE or UP arrived earlier, it was `touchend` and a click again;
- a tap during inertia (within 1.2 s after scrolling) could send a synthetic tap onto a link that had already moved under the finger;
- pinch did not cancel the contact when it ended.

**What we did:**

- slop is measured from `ACTION_DOWN` (`downX/downY`), not between MOVE events;
- if the finger went beyond slop, UP is a **swipe**, not a tap: we send `touchcancel` (never `touchend`) and flush the accumulated wheel/fling; for a short fast swipe where the verdict has not arrived yet, the flush is sent directly;
- a fast flick that on the Tecno arrives as **DOWN + UP with no MOVE at all** is also a swipe: on ACTION_UP we check whether the finger is still within slop of the down point (follow-up `8fcbd16d8be`);
- a tap during active inertia does not click (it stops the fling);
- pinch UP → `touchcancel`; a single tap on a link works as before.

**Regression matrix (r17, Moto and Tecno):**

| Gesture | 0.4.6 | 0.4.7 |
|---|---|---|
| Slow 4000 ms swipe (800 px) | `click=1` (link=13) | **`click=0`**, scroll grows |
| Slow 1500 ms swipe | borderline | **`click=0`**, scroll grows |
| Normal 300 ms swipe | `click=0` | **`click=0`**, scroll grows |
| 60 ms flick with no MOVE (Tecno quirk) | clicked before the follow-up | **`click=0`**, scroll 0 → 433 |
| 120 ms flick + tap during inertia | could click | **`click=0`**, scroll grows |
| Single tap on a link | `click=1` | **`click=1`** ✓ |

**Google results.** Tecno: a series of slow and normal swipes, flick + tap during inertia — **no navigation at all**; then a tap on a result opened `club.dns-shop.ru` (confirmed by the manifest probe). Moto: swipes did not leave the page, a tap on the result area worked (an EtchDroid app card from the results opened; the URL was not checked). FATAL/ANR — 0.

**Pinch was not tested on a device:** `adb input` cannot do two fingers. The code now sends `touchcancel` when pinch ends, but it needs a manual two-finger check on the Moto/Tecno. The branch for pages that handle `touchmove` themselves (maps, sliders) is unchanged.

### WAM probe: no retries when the main thread is busy

**What it was.** On a heavy page the manifest probe queues behind a busy main thread, answers late and times out at 8 s; after “none” the engine repeated it twice (at 1.2 and 2.8 s), producing `probe-timeout` and extra probes in the logs while barely affecting page start. The probe is `querySelectorAll` + a manifest fetch — milliseconds of work; the problem was the busy thread.

**What we did.** If a “none” answer arrives later than **800 ms** after the probe started (the main thread was busy), no further probes are scheduled. On fast pages (answers in single-digit milliseconds) both retries are kept. The auto-probe after a URL change moved from 900 to 1500 ms, giving a heavy page a chance to reach `on_load_finish`, which starts the probe on a free thread. The `ok`/`none`/`error` logic and the PWA manifest are unchanged.

**Numbers:**

- GPUScore, Moto: `probe-timeout` — **0** (was 1–2 on array); **9 probes over 130 s** versus **18 over 150 s** in r16. `array` — `none` after 3.1 s, no retry; `built-in` — `none` after 3.8 s, no retry; fast `bitwise`/`webgl` keep their retries.
- GPUScore, Tecno: `probe-timeout` — **0**, 8 probes in total; `array` — `none` after 1.0 s, `built-in` after 3.2 s, both without retries; `bitwise`/`webgl` keep retries.
- Smoke: `tenlux.tech/limes` — `none` with retries `0/1/2` (as before); `en.wikipedia.org` — `ok`, manifest “Wikipedia”. PWA/manifest are not broken.

### What else we tested

| Check | Result |
|---|---|
| `r17-array` | **67/67** (Moto and Tecno) |
| `splice-test` | **55/55** |
| `ta-semantics` / `ta-nursery-sem` / `ta-lazybuf-sem` / `webgl-texbuf` | **57/57**, **46/46**, **66/66**, **17/17** |
| Swipe matrix + Google | Moto and Tecno: swipes do not click, a single tap clicks (see above) |
| x500 | Moto 103.4 / 105.0; Tecno 110.3 / 107.2 |
| 5-minute x500 soak (Moto) | median 102.8; GC 4.1%; 0 materialisations; 0 crashes |
| Crashes/ANR/WebContent deaths | **0** in all runs (GPUScore, swipes, Google, soak, TA) |

### What is not in 0.4.7

- **Bitwise and Built-in are not accelerated.** Bitwise — 7.8–11.6 s (Chrome reference 0.87 s): `OPS[i](…)` are indirect calls; the JIT goes through a generic call helper with no inline cache. Built-in — 38–59 s (reference 17.8 s): the inline IIFE contains `try/catch`, the JIT refuses the whole function and it runs in the interpreter. That is 0.4.8+ work: call IC/inlining and `catch` support (landing pads, unwind) — weeks, not a tweak.
- **`find`/`findIndex`** — 58–64 ms, untouched (needs a native fast path or a JIT inline).
- **No WebGPU yet.** The GPUScore WebGPU test is Skipped; there are no WebGPU changes in 0.4.7.
- **The full GPUScore 0.4.7 Overall was not re-measured** — there was no time for a complete run; we have Array-test time and local checks.

## Known limitations

- **“×8” is the local Array test on the Tecno.** 70.3 → 8.16 s (×8.6), GPUScore-compatible scenario; on the Moto — 50–82 → 10.79 s. The full 0.4.7 Overall was not captured, and on other sites the gain depends on how much `splice`/`includes`/`lastIndexOf`/`unshift` they use. We are still slower than the Chrome 159 reference on p4 (122 vs 47 ms), p5 (7.7 vs 3 ms), the Array test (10.8 vs 2.6–2.9 s), bitwise (7.8–11.6 vs 0.87 s) and built-in (38–59 vs 17.8 s).
- **Bitwise/built-in are not in 0.4.7.** JIT call IC/inlining and `try/catch` are 0.4.8+; `find`/`findIndex` (58–64 ms) and `splice(mid,0,…)` (5.3–5.8 ms) are left for later too.
- **`_timingsEl` is a GPUScore page bug, not the engine.** The same exception reproduces in Chrome 159 on the Moto with the same stack; the real test runs in an iframe.
- **GC:** on heavy pages PSS can be higher by ~100–150 MB; a single collection still takes ~100–160 ms; FPS in the short 20-second Google scroll test did not change within noise. A long generic run (Vue/React) on the Tecno with the adaptive threshold was not measured separately — the ~180–210 MB threshold remains an expectation; the 10-minute soak was not repeated this round, we have a 5-minute one.
- **Swipe/pinch:** pinch was not tested on a device (`adb input` cannot do two fingers) — only the `touchcancel` on pinch end in code; a manual check is needed. A tap on Google on the Moto opened an EtchDroid app card (URL not checked; on the Tecno the navigation was confirmed). The branch for pages with their own `touchmove` (maps, sliders) is unchanged. Swipe tests are automated `adb input`, not human gestures.
- **WAM:** a heuristic; retries on fast pages are kept, manifest/PWA behaviour is unchanged. Smoke covered `tenlux.tech/limes` and `en.wikipedia.org`; the full PWA install flow was not re-tested this round.
- **Test262/host tests were not run** (as in 0.4.6: no host build); on-device semantics is 67 + 55 + 57 + 46 + 66 + 17, which does not replace Test262.
- **No WebGPU** (Skipped); **Overall 0.4.7 was not re-measured**; no 10-minute soak (5-minute only).
- **Functional limitations of 0.4.5/0.4.6 remain:** Ozon antibot placeholder, no Widevine/DRM, extensions are signed Mozilla XPI only, translation requires GMS, PWA without push/background sync/WebAPK, TenVault is read-only after confirmation. Full-resolution WebGL, JIT, GC tuning, nursery-lite and lazy `.buffer` from 0.4.6 are preserved — no x500/soak regressions found.
- **Unofficial build.** Limes 0.4.7 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative and not an official Ladybird release.

## Upgrade notes

- **Standard APK:** `limes-0.4.7-arm64.apk` — 93,014,585 bytes (88.7 MiB), versionName `0.4.7`, versionCode **37**, SHA-256 `c0617ebdf6e4a1606b553276cf440e4db5676de2e9db129c5436892a0b98aeea`. Built-in updater.
- **izzy build:** `limes-0.4.7-izzy-arm64.apk` — 93,014,125 bytes (88.7 MiB), versionName `0.4.7-izzy`, versionCode **1033**, SHA-256 `889b2b666eeacc47f3d8248a63f99c6aa1132f948c444f0e2ad8527a60f050b6`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); package `tech.tenlux.ladybird` is unchanged, so 0.4.7 installs over 0.4.6 with data kept.
- **Updater manifest:** `https://tenlux.tech/limes/latest.json` (canonical) and `https://tenlux.tech/ladybird/latest.json` (legacy URL, kept working) point to 0.4.7 (versionCode 37).
- **What is inside:** 0.4.7 release builds are JIT builds with the 0.4.6 production defaults; there are no new user settings or flags: the swipe fix and the WAM heuristic are always on. Sources: branch `release/0.4.7`, commit `83a5f8ecfa8e01b040567675bd5217b6275c07f1`.
- **Unofficial build:** Limes 0.4.7 is an unofficial build based on the Ladybird engine (BSD-2-Clause). Not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Checksums
- `limes-0.4.7-arm64.apk` — 93,014,585 bytes, versionCode 37, versionName 0.4.7, SHA-256 `c0617ebdf6e4a1606b553276cf440e4db5676de2e9db129c5436892a0b98aeea`.
- `limes-0.4.7-izzy-arm64.apk` — 93,014,125 bytes, versionCode 1033, versionName 0.4.7-izzy, SHA-256 `889b2b666eeacc47f3d8248a63f99c6aa1132f948c444f0e2ad8527a60f050b6`.
