# Limes 0.4.9 — speed and fixes only: style benchmark 35–44% faster, getComputedStyle 2.7× faster, sort2 twice as fast

Release of 24 December 2026. 0.4.9 is an optimisation release: **no new features and no interface changes**, only faster existing code and fixes. The WebGPU layer is moved to the next release. On the Moto (signed 0.4.9, JIT): style-bench **717–815 → 401.8–490.1 ms** (median 447; −35…−44%); dom-bench **313–330 → 260–273 ms** (median 273; one run 307); `getComputedStyle` **126.7 → ~46–49 ms**; `Object.freeze`+`seal` **1668 → 100 ms**; `sort2` **2273 → 971–1071 ms**; `re.create` **112–128 → 32–38 ms**; Built-in Objects **30.8–33.0 → 24.4–28.2 s**.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

**How we measured.** Moto G60s (1080×2460, 120 Hz), JIT ON, production defaults. The basis is the **signed** `limes-0.4.9-arm64.apk` smoke (0.4.9 / vc39), 21:09–21:13: `style-bench` — 4 runs (490.1 / 422.2 / 472.2 / 401.8 ms, median 447), `dom-bench` — 3 runs (273.0 / 260.3 / 307.0, median 273), `x500` — 2 windows. Phase numbers and microbenchmarks come from rounds 27–33 on the debug RC `rc/0.4.9` (same code base) and on 0.4.8; ranges are given because the device "breathes" (state, heat, background). The Tecno was not touched in this round; the izzy APK was built, signed and checked with `apksigner`/`aapt2`, but was not launched on a device.

## What's changed in 0.4.9

### At a glance

| What | 0.4.8 | 0.4.9 |
|---|---:|---:|
| style-bench total, Moto | 717–815 ms | **401.8–490.1 ms** (median 447; −35…−44%) |
| getComputedStyle | 126.7 ms | **~46–49 ms** (signed phase 46.8–55.6; best 46.9) |
| dom-bench total, Moto | 313–330 ms | **260–273 ms** (median 273; third run 307) |
| `Object.freeze`+`seal` | 1668 ms | **100 ms** (−94%) |
| `sort2` (after `reverse`) | 2273 ms | **971–1071 ms** (−53…−57%) |
| `reverse` | 415 ms | **11 ms** |
| `sort1` | 4096 ms | **3521–3878 ms** (≤2.8 s target not met) |
| `re.create` | 112–128 ms | **32–38 ms** (−70%) |
| Built-in Objects total | 30.8–33.0 s | **24.4–28.2 s** |
| x500, Moto | 102.5–104.2 | **102–105** (signed: 102.2 / 105.1) |

### Styles: repeated CSSOM sets are no longer parsed again

**What it was.** Every `style.opacity`, `style.color`, `style.display`, `setProperty`, etc. parsed the value and went through prepare/update again, even when that block already held exactly the same value.

**What we did.** `DeclarationBlock` got a **memo of the last CSSOM set** (`be5fbea6fd4`): `set_supported_property` compares the incoming property text with the last set text of this block **before parsing and before prepare/update**. If the property, the text, the `!important` flag and the **block revision** all match, the set is skipped. The revision changes on any other declaration change, so there are no stale hits; on a mismatch the old path runs. The `cssText` early-out (F2) from 0.4.8 is still there.

**Result (signed 0.4.9, Moto, 4 runs):** style-bench total **490.1 / 422.2 / 472.2 / 401.8 ms**, median **447**; the 0.4.8 baseline in the same period **717–815 ms** → **−35…−44%**. Every one of the 4 runs is below the baseline. The same build varies by 402–490 ms — that is device state, not different builds.

**style-bench phases on signed 0.4.9 (ms, min–max over 4 runs):**

| Phase | 0.4.9 |
|---|---:|
| opacityVar | 48.9–55.8 |
| opacitySame | 22.1–27.6 |
| opacityDetached | 38.0–44.4 |
| colorVar | 20.9–29.1 |
| displayToggle | 19.5–27.7 |
| setProperty | 25.4–30.8 |
| cssText | 51.9–67.9 |
| getComputedStyle | 46.8–55.6 |
| classList | 42.7–57.2 |
| setAttr | 11.2–14.5 |

`opacityOneEl` (different values every time, so the memo never hits) — 57–99 ms: untouched, noise. In the 0.4.8 CSSOM round the total was 1361 ms, but by 0.4.9 the baseline had moved to 717–815; that is the honest comparison here.

### getComputedStyle and invalidation after remove: the quadratic dependency is gone

**The cause.** After removing a large group of nodes, style invalidation walked the `departed_next_map` chain again for every removed node: `live_from(node)` followed the chain to the first live sibling, giving O(N²) for N removed nodes. At remove 6000 that cost 700+ ms.

**The fix** (`1753ecbce78`, 1 file, +40): a `departed_live_map` memo in `invalidate_in` — for every departed node the first live node of its departed chain is computed once per transaction (one pass filling the whole path); `live_from` answers from the map for known nodes. Styles and the tree are unchanged — only the complexity.

**Numbers (Moto, 0.4.8 → 0.4.9):**

| What | 0.4.8 | 0.4.9 |
|---|---:|---:|
| style update after remove 3000 | 98.2 ms | **17.9 ms** |
| style update after remove 6000 | 701.5 ms | **35.1 ms** |
| min2 afterRemove | 290.5 ms | **26.2 ms** |
| first getComputedStyle (pre1) | 106.3 ms | **26–27.5 ms** |
| getComputedStyle (style-bench phase) | 126.7 ms | **~46–49 ms** |

`getComputedStyle` is now ~26–27 ms for the style update after remove plus ~17 ms for the reads themselves; the ≤35–40 ms target was **not met**, leaving ~46–49 ms (signed smoke phase 46.8–55.6, best 46.9). That is still 2.7× faster than 126.7 in 0.4.8. `r27-remove-test` — **37/37** (identical JSON before/after).

### Array: `sort` and `reverse` — adaptive sort and a specialised comparator

**What we did (`5272864a367`, 3 files, +196/−37):**
- **SortComparator** — a specialised repeated comparator call: per sort, function/callee/executable/StackFrameInfo are computed once, then the comparator is called directly via `with_callee_context → prepare` instead of the generic `call_function_object`; wired into `Array.prototype.sort` and `toSorted`.
- **Natural-run adaptive merge sort** with `MIN_RUN=32` and binary insertion: an ascending run stays as is, a strictly descending one is reversed stably, a short run is extended to 32 by stable binary insertion, then pairwise merges. Stability is preserved.
- **Packed `reverse`** — a fast path through `Object::reverse_packed_indexed_elements`.

**Numbers (Moto, JIT; 0.4.8 → 0.4.9, A/B in one period):**

| Metric | 0.4.8 | 0.4.9 | Δ |
|---|---:|---:|---:|
| `sort1` (3500 sorts ×512) | 4096 ms | **3521–3878 ms** | −5…−15% |
| `sort2` (nearly sorted, after reverse) | 2273 ms | **971–1071 ms** | −53…−57% |
| `reverse` | 415 ms | **11 ms** | −97% |
| comparisons in `sort2` | 23.9M | **11.6M** | −51% |
| cost per comparison | 100 ns | **85–91 ns** | −9…−15% |

The `sort2 ≤ 1.6 s` target is met with margin; the `sort1 ≤ 2.8 s` target is **not met** (3.5–3.9 s): the comparator got faster, but `sort1` still does the same 41.6M comparisons; 2.8 s needs the next level of call path/inlining.

**Built-in Objects total:** 30.8–33.0 → **24.4–28.2 s** (best run 24.4 s after Q3b; then 28.2 s — device noise; the 0.4.8 range is 30.8–33.0). This is not parity with Chrome: no Chrome comparison was made in this round, and the spread is wide.

### RegExp: `new RegExp` with the same pattern reuses a compiled regex

**What we did (4 upstream cherry-picks, Q3a):** `03b6ab44595` — share compiled regexes between `RegExp` constructor calls; `ae1e2ba7d07` — read/write `lastIndex` slots directly during execution; `34b3d8290ab` — allocate replace matches at the first match; `b3ba6240b70` — build replacement-function arguments in place.

**Numbers (Moto, JIT; 0.4.8 → 0.4.9):**

| Metric | 0.4.8 | 0.4.9 | Δ |
|---|---:|---:|---:|
| `re.create` (`new RegExp(pattern, flags)` ×3500) | 112–128 ms | **32–38 ms** | −70% (68–73%) |
| `re.exec` (exec loop) | 889–1012 ms | 882–887 ms | −3…−10%, noise |
| `re.replace` (string/function replacers) | 1611–1800 ms | 1512–1589 ms | −4…−13%, noise |
| regexp block total | 2.60–2.94 s | **2.43–2.50 s** | −5…−12% |

The "regexp block ≤1.5–1.8 s" target is **not met**: only the compile cache gave a clear win (`re.create` −70%, ~80–90 ms out of ~30 s of Built-in); `exec`/`replace` are still dominated by the engine. `r29-regexp-test` — **59/59** (cache/sharing, independent `lastIndex`, literal vs constructor, `new RegExp(rx)`, flags, replace functions).

### Object.freeze/seal: one shape instead of a transition chain

**The cause.** For every unique shape `Object.freeze`/`seal` built a chain of N `create_configure_transition` steps (up to ~50 intermediate shapes per object; ~175 thousand shape objects for 3500 freezes) — allocations, GC and time.

**The fix (`986f4bbde6f`, 2 files, +37/−14):** `Shape::create_integrity_level_shape(vm, level, properties)` builds the final shape in one step: one `new_from_previous_shape`, one descriptor-array copy, attribute updates (configurable=false; for frozen also writable=false) and the non-extensible transition.

**Numbers (Moto, JIT; 0.4.8 → 0.4.9):**

| Metric | 0.4.8 | 0.4.9 | Δ |
|---|---:|---:|---:|
| `freezeOnly` | 836 ms | **58 ms** | −93% |
| `sealOnly` | 832 ms | **42 ms** | −95% |
| **freeze + seal in the test** | **1668 ms** | **100 ms** | **−94%** |
| `obj.fields` | 977 ms | **733 ms** | −25% |
| `obj.json` | 837 ms | **654 ms** | −22% |

`obj.fields` and `obj.json` got faster too: fewer intermediate shape allocations and less GC pressure. `r30-freeze-test` — **60/60** (unique shapes, repeated freeze/seal, frozen descriptors, arrays, nesting).

### classList, events and DOM: classList no-write and fewer allocations per listener

- **classList no-write** (`df72247a448`): `run_update_steps` does not write the `class` attribute when the serialized token set equals the saved string it is synced with (update steps, step 2). A no-op `add` of an existing token is **−40…−50%** faster (8.2–10.6 → 5.2 µs/op), multi-token calls −10…−27%; `toggle('hot')` and normal `add/remove` are unchanged.
- **Events** — upstream `2441b9c739` "Store Web IDL callbacks directly on event listeners" (cherry-pick `7342d40042c`): the separate `IDLEventListener` C++ cell is gone, the callback lives in the listener; fewer allocations for 1000 listeners. `events` timings — −0…−10%, noise; kept as a simpler store plus an upstream test.
- **dom-bench total:** 313–330 → **260–273 ms** (two runs 260.3 / 273.0; third 307.0; median 273). The ≤280 ms target is met by the median; the third run is higher — the device "breathed". Q5a alone is not a ≥10–15% win; the changes stay because there are no regressions and the classList no-op path and listener store are cleaner.

### What else we tested

| Check | Result |
|---|---|
| `r33-style` | **51/51** (signed 0.4.9) |
| `r32-dom` | **48/48** |
| `r23-cssom` | **52/52** |
| `r30-freeze` | **60/60** |
| `r29-regexp` | **59/59** |
| `r22-sort` | **63/63** |
| `r27-remove` | **37/37** |
| `r19-array` / `splice` / TA | **133/133**, **55/55**, **57/46/66/17** (on RC `rc/0.4.9` before the signed smoke) |
| x500, Moto | **102.2 / 105.1** (lo 91.2–100.3); `WEBGL-FENCE: created=3495 gpu_waits=3240 cpu_waits=0 timeouts=0 fallbacks=0` |
| Crashes | **0** FATAL/SIGSEGV/ANR |

**Test262 — GO.** The candidate `perf/dom2-049 @ df72247a448` (Q1b + Q2 + Q3a + Q3b + Q5a) ran the full tc39/test262 (54,111 tests) on the host LibJS build: **53,530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT**, process/metadata/harness/runner — 0; with JIT — **53,530 / 579 / 2 / 0**, identical; **0 new failures/timeouts/crashes** vs baseline `host-tests/0.4.8` and upstream; **0 per-file differences** vs baseline, upstream and between JIT/non-JIT. The 579 FAILED set is the same list as baseline/upstream (known unsupported features: source-phase imports, `import defer`, Promise keyed, immutable ArrayBuffer, ShadowRealm, TCO, decorators, RegExp buffer-boundaries, AbstractModuleSource).

Test262 is an ECMAScript-only suite: **Q5b (CSSOM memo)** and Q5a (events/classList) are LibWeb, which the host build does not compile. They were tested on the device (`r33-style` 51/51, `r32-dom` 48/48, `r23-cssom` 52/52); the GO is for candidate `df72247a448`, and the final `release/0.4.9` is that code plus the bump and Q5b.

### What is not in 0.4.9

- **No new features or interface changes** — speed and fixes only. Menu, tabs, settings and Limes Bench are as in 0.4.8.
- **The WebGPU layer is not included** — moved (owner's decision); `rc/0.4.9-webgpu` and `feat/webgpu-*` were not touched or built in this round. There is still no WebGPU in the browser.
- **Q4 callbacks / `find` / `findIndex` / `map` / `filter` are not in** — parked. Runtime callback specialisation (like SortComparator) turned out **2–3× slower** than the JS builtins on the JIT device (find 35 vs 12–17 ms, map 78 vs 27–33, filter 101 vs 27–33 for 600k calls) and was rolled back. The `b2529a4f` port has started, but it needs the builtin-intrinsics wave to continue; `perf/jitcb-049` holds only `b2529a4f`.
- **A1 (native `find`/`findIndex`) and IDL changes are not in** — moved.
- **`sort1 ≤ 2.8 s` not met** (3.5–3.9 s); **`getComputedStyle ≤ 35–40` not met** (~46–49); **regexp block ≤ 1.5–1.8 s not met** (2.43–2.50 s). F1-fast numeric was not enabled — the CSSOM memo covered its role.
- **No Chrome comparison**; we do not claim parity with Chrome.

## Known limitations

- **style-bench fluctuates.** Signed 0.4.9: 490.1 / 422.2 / 472.2 / 401.8 ms (median 447), 0.4.8 baseline in the same period 717–815 ms → −35…−44%. On one build the spread is 402–490; phases fluctuate too. Look at ranges and the median, not a single number. **dom-bench:** 260–273 ms in two runs out of three, the third 307; median 273; baseline 313–330; the ≤280 target is met by the median.
- **`getComputedStyle`:** ~46–49 ms (signed phase 46.8–55.6, best 46.9) vs 126.7 in 0.4.8; the ≤35–40 target is not met. It is ~26–27 ms of style update plus ~17 ms of reads.
- **`sort1`:** 3521–3878 ms vs 4096 (−5…−15%); the ≤2.8 s target is not met. `sort2` 971–1071 ms (≤1.6 s target met), `reverse` 11 ms.
- **Built-in Objects:** 24.4–28.2 s vs 30.8–33.0 — a wide range due to device state; we do not claim parity with Chrome, and no Chrome comparison was made in this round.
- **RegExp:** `re.create` 112–128 → 32–38 ms (−70%); `exec`/`replace` are within noise; regexp block 2.60–2.94 → 2.43–2.50 s. The ≤1.5–1.8 s target is not met.
- **Test262:** the GO is for candidate `df72247a448` (Q1b+Q2+Q3a+Q3b+Q5a), not the final commit; Q5b/Q5a are not covered by Test262 (LibWeb) — they were verified on the device (`r33-style` 51/51, `r32-dom` 48/48, `r23-cssom` 52/52). Test262 is ECMAScript-only, host x86_64, not Android; the 579 FAILED are known unsupported features, not regressions.
- **Moto only.** The Tecno was not touched in this round. **The izzy APK was not launched on a device** — only `apksigner verify` and `aapt2 dump badging`; the signed standard build was installed and run on the Moto.
- **PSS was not measured**, no long soak (5/10 minutes) was run in this round; `x500` — two windows (102.2 / 105.1, lo 91.2–100.3), `WEBGL-FENCE` with no timeouts/fallbacks.
- **`r19-array` 133/133, `splice` 55/55, TA 57/46/66/17** ran on the RC build `rc/0.4.9` before the signed smoke; on signed 0.4.9 — `r33-style`, `r32-dom`, `r23-cssom`, `r30-freeze`, `r29-regexp`, `r22-sort`, `r27-remove`.
- **Not included:** the WebGPU layer (moved), Q4 callbacks/`find`/`findIndex`/`map`/`filter` (parked), A1/IDL (moved), F1-fast numeric; the `sort1`, `getComputedStyle ≤ 35–40` and regexp-block ≤ 1.5–1.8 s targets were not reached.
- **Functional limitations of 0.4.5–0.4.8 remain:** Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, translation requires GMS, PWA without push/background sync/WebAPK, TenVault read-only. Everything from 0.4.8 (including the Test262 fix), 0.4.7, 0.4.6 and 0.4.5 is preserved.
- **Unofficial build.** Limes 0.4.9 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative and not an official Ladybird release.

## Upgrade notes

- **Standard APK:** `limes-0.4.9-arm64.apk` — 93,054,821 bytes (88.7 MiB), versionName `0.4.9`, versionCode **39**, SHA-256 `fb484b4cc4aa8d1e5a00633eab17ed414eef59618c1570bf62b78ce0612357f9`. Built-in updater.
- **izzy build:** `limes-0.4.9-izzy-arm64.apk` — 93,054,357 bytes (88.7 MiB), versionName `0.4.9-izzy`, versionCode **1035**, SHA-256 `ed5e915986ba4ff4165da60dede0c1f65b1d42d3a43d151a2ccb2866ed7806a8`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid. **The izzy APK was not launched on a device** — only `apksigner`/`aapt2`.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); package `tech.tenlux.ladybird` is unchanged, so 0.4.9 installs over 0.4.8 with data kept.
- **Updater manifest:** `https://tenlux.tech/limes/latest.json` (canonical) and `https://tenlux.tech/ladybird/latest.json` (legacy URL, kept working) point to 0.4.9 (versionCode 39).
- **What is inside:** 0.4.9 is a JIT build with production defaults; there are no new user settings or flags: all optimisations are on by default. Sources: branch `release/0.4.9`, commit `9b9dd6044eea979edf4cfedaf07c36fa6f2b30e4` (12 commits from `release/0.4.8`, 40 files, +623/−314). Build: standard `BUILD SUCCESSFUL` 397 s, izzy 71 s.
- **Links:** site — [tenlux.tech/limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page — [tenlux.tech/limes/release-0.4.9](https://tenlux.tech/limes/release-0.4.9/); GitHub — [release v0.4.9](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.9); public benchmarks — [Limes Bench](https://tenlux.tech/limes/lab/); changelog — [changelog.json](https://tenlux.tech/limes/changelog.json).
- **Thanks** to everyone who tested builds and sent reports: this release is the result of many runs on a real device. WebGPU will return in a separate release when it is ready.
- **Unofficial build:** Limes 0.4.9 is an unofficial build based on the Ladybird engine (BSD-2-Clause). Not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Checksums
- `limes-0.4.9-arm64.apk` — 93,054,821 bytes, versionCode 39, versionName 0.4.9, SHA-256 `fb484b4cc4aa8d1e5a00633eab17ed414eef59618c1570bf62b78ce0612357f9`.
- `limes-0.4.9-izzy-arm64.apk` — 93,054,357 bytes, versionCode 1035, versionName 0.4.9-izzy, SHA-256 `ed5e915986ba4ff4165da60dede0c1f65b1d42d3a43d151a2ccb2866ed7806a8`.
