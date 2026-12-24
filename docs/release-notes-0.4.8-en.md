# Limes 0.4.8 — mid-array insertion 20× faster, style benchmark 44% faster, Test262 at parity

Release of 24 December 2026. Mid-array `splice` no longer moves the tail element by element, CSSOM/style got value parsing in Rust and an early-out for `cssText`, and the first host LibJS build passed the full Test262 with zero per-file differences from the reference. In the `splice_mid_insert200` microbenchmark (200 insertions into the middle) — 5.4–5.8 → **0.2–0.3 ms**, about 20× faster; all of p5 — 7.1–8.0 → **2.3 ms (Moto) / 1.9 ms (Tecno)**. The style benchmark on the Moto: **1361 → 758 ms (−44%)**, `cssText` 352.8 → 55.0 ms (−84%), dom-bench 373.5 → 329.3 ms (−12%). The side drawer now has a “Benchmarks & tests” item → Limes Bench. And honestly: the GPUScore cycle numbers are distorted by a harness bug, bitwise/built-in are not accelerated, and there is no WebGPU in 0.4.8. Everything from 0.4.7, 0.4.6 and 0.4.5 is here.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

**How we measured.** Moto G60s (1080×2460, 120 Hz) and Tecno. Array — `r17-search` (N=3500) and `splice_mid_insert200` (200 insertions), before/after on the same device. Style — `style-bench` (20k set operations per phase; baseline — 6 runs of 0.4.7, final — 4 runs), `dom-bench` — 3 runs; **Moto only**, Tecno was not touched. Test262 — full tc39/test262 (HEAD `3bdf15a6e251`) on a host LibJS build under x86_64 Linux, two runners: without JIT and with JIT. Chrome 159 is a reference on the same Moto where stated; the style Chrome number was taken on the Tecno and is not compared with the Moto directly.

## What's changed in 0.4.8

### At a glance

| What | 0.4.7 | 0.4.8 |
|---|---|---|
| `splice(mid,0,…)` 200 insertions, ms | 5.4–5.8 | **0.2–0.3** |
| `p5` total, ms | 7.1–8.0 | **2.3 (Moto) / 1.9 (Tecno)** |
| style-bench total, Moto | 1361 ms | **758 ms (−44%)** |
| `cssText`, Moto | 352.8 ms | **55.0 ms (−84%)** |
| dom-bench total / style, Moto | 373.5 / 124.5 ms | **329.3 / 90.4 ms (−12% / −27%)** |
| Test262: passed / failed / skipped / timeout | — | **53,530 / 579 / 2 / 0** of 54,111 |
| Per-file differences vs upstream `libjs-data` | — | **0 of 54,111** (JIT and non-JIT) |
| x500, Moto | 103–105 | **103.2 / 104.8** |

### Array: mid-array `splice` — a bulk move

**What it was.** In the packed `splice` fast path, the growth branch (`item_count > delete_count`, i.e. insertion that makes the array longer) shifted the tail **element by element** through `indexed_put`: 200 insertions into the middle took 5.4–5.8 ms.

**What we did.** Insertion now goes through the same `splice_packed_indexed_elements` as deletion: `items: Vec<Value>` is collected from the arguments, one `core::ptr::copy` shifts the tail to the right (overlap allowed), `copy_nonoverlapping` writes the inserted items, and the length is set once. The fast-path conditions are unchanged (simple packed, default prototype chain, `size == initial_length`, extensible, writable length, sizes ≤ `u32::MAX`); holey/sparse, frozen/preventExtensions, non-writable length and subclass take the old generic path. `object.rs` no longer gates `splice_packed_indexed_elements` on `#[cfg(feature = "jit")]`, so the method is available to the non-JIT build too.

**Numbers (`r17-search`, ms; “before” is 0.4.7/r17, r19 build):**

| Operation | before (r17) | 0.4.8, Moto | 0.4.8, Tecno |
|---|---:|---:|---:|
| `p5_splice_mid_insert200` | 5.4–5.8 | **0.2–0.3** | **0.2–0.3** |
| `iso_splice_mid200` | 6.0–6.5 | **0.2–0.3** | **0.2–0.3** |
| `p5_splice_from_end` | 0.4 | 0.3–0.4 | 0.3–0.4 |
| `p5_unshift500` / `shift500` | 0.7–0.8 / 0.6–0.7 | 0.7 / 0.6–0.7 | 0.6 / 0.5 |
| **p5 total** | **7.1–8.0** | **1.9–2.3** | **1.9** |

The p5 target (≤ 4 ms) is met. **p4 did not change:** 117.0 ms (Moto) / 112.0 ms (Tecno) — most of it is `find` + `findIndex` (58–62 ms), still a JS implementation compiled by the JIT. A native `find`/`findIndex` was tried and turned out **slower** than JIT-JS (70.3 vs 58.0 ms on the Tecno; 74.6 vs 62–64 on the Moto) and was rolled back. Speeding up `find` needs the call path/inlining (B2), not a native loop.

**Semantics:** `r19-array` — **133/133** (67 old + 66 new: `find`/`findIndex` and `splice-mid` — from basic/at0/negative to holey/sparse/frozen/preventExtensions/non-writable length/subclass, 3500 elements, 12 arguments, 50 insertions), `splice-test` — **55/55**, `ta-semantics` 57/57, `ta-nursery-sem` 46/46, `ta-lazybuf-sem` 66/66, `webgl-texbuf` 17/17 — on the final build (Moto); the r19 set also on the Tecno. 0 crashes.

### CSSOM and style: parsing values in Rust and a cssText early-out

**What it was.** `CSSStyleProperties` setters went through the C++ `web_css_style_map_parse` → `parse_css_value` round-trip across the FFI boundary on every property set.

**What we did — two steps:**

1. **Upstream `f2e11677c7` “Parse CSSOM property values directly in Rust”** (clean cherry-pick, 9 files, +86/−76). `set_declared_property` no longer calls the C++ `web_css_style_map_parse` → `parse_css_value` round-trip: Rust `CSSStyleDeclaration::parse_value()` gets `web_css_declaration_in_quirks_mode()` and calls `parse_declaration_value()` → `parse_standalone_property_value()` — the same parser as for attributes, without the FFI wrapper. Typed OM parse paths go through `parse_value_for_property`/`declaration.parse_value`; `web_css_style_map_parse` is gone. The upstream `style-property-owner-quirks` test (quirks-mode unitless width + relative url in `backgroundImage`) is reproduced in our set.
2. **Our own F2 — a `cssText` string early-out** (4 files, +45). `CSSStyleProperties` remembers the last text assigned through `cssText`; if the same text is assigned again and the declarations have not changed since, `set_css_text` returns `Ok(())` immediately without prepare/parse/replace/changed. The cache is reset on **any** other change: `declarations_changed()`, `set_declarations_from_text()`, `set_declarations_from()` (`setAttribute('style')`, adopt/copies); an invalid setter changes nothing, so the cache stays. The shortcut is a no-op only when the text matches the last `cssText` and the declarations were not touched another way.

**Why F2 was needed.** The upstream fix alone made the parse phases 9–27% faster, but `cssText` got worse: 352.8 → 415.0 ms (+18%), and the total was 1361 → 1293 ms (−5%, noise). The early-out turned that around: `cssText` 54–60 ms in all four final runs (was 325–455).

**Style-bench, Moto (ms, medians; 20k set operations per phase):**

| Phase | 0.4.7 | +f2e | **+f2e+F2 (0.4.8)** | Δ vs 0.4.7 |
|---|---:|---:|---:|---:|
| opacityVar | 141.8 | 120.4 | **94.9** | −33% |
| opacitySame | 101.6 | 74.1 | **64.4** | −37% |
| opacityDetached | 127.7 | 115.9 | **84.9** | −34% |
| opacityOneEl | 84.5 | 84.8 | **53.0** | −37% |
| colorVar | 118.9 | 96.2 | **72.8** | −39% |
| displayToggle | 93.2 | 74.6 | **57.5** | −38% |
| cssText | 352.8 | 415.0 | **55.0** | −84% |
| setProperty | 112.5 | 96.5 | **69.0** | −39% |
| getComputedStyle | 126.2 | 125.9 | **126.7** | 0% |
| classList | 86.0 | 77.0 | 69.0 | noise |
| setAttr | 13.9 | 18.4 | 12.8 | noise |
| **total** | **1361.1** | **1293.5** | **758.2** | **−44%** |

**dom-bench, Moto (3 runs):** total **373.5 → 329.3 ms (−12%)**, style phase **124.5 → 90.4 ms (−27%)**; the other phases (`create`, `innerHTML`, `getById`, `qsa`, `qs`, `classList`, `setAttr`, `events`) are in the noise.

**What is left.** `getComputedStyle` is untouched: **126.7 vs 11.5 ms for the Chrome reference** (10×, a different class of task). The main remaining gap is it plus per-set prepare/invalidation (`opacityVar` 94.9 vs 22.4 ms). That is 0.4.9. The style-bench spread is wide (baseline 1229–1481, final 735–894), so we also look at individual phases.

**CSSOM checks:** `r23-cssom-test` — **52/52** on 0.4.7 and on the final 0.4.8 build (26 new F2 checks: same-text no-op, reset after `style.opacity`/`setAttribute('style')`/`removeProperty`, `cssText=''`, invalid setter, changed text, detached→attach, `getComputedStyle`). x500: **103.2 / 104.8** (2 windows), 0 crashes; no FATAL/SIGSEGV/ANR.

### Test262: the first full run on a host LibJS build

**What we did.** In a separate worktree `host-tests/0.4.8` (branched from `release/0.4.7`) we brought up a **host LibJS build** under x86_64 Linux (clang 20.1.8, no GUI) and built `test262-runner`. We ran the **whole tc39/test262** (HEAD `3bdf15a6e251`): 54,406 `.js` files minus 295 fixtures = **54,111 tests**. A second runner with `ENABLE_JS_JIT=ON` was built and ran the same full set.

**Result after including the fix (0.4.8):**

| Run | Total | PASSED | FAILED | SKIPPED | TIMEOUT | Process / metadata / harness / runner |
|---|---:|---:|---:|---:|---:|---:|
| host, `ENABLE_JS_JIT=OFF` | 54,111 | **53,530** | **579** | **2** | **0** | 0 / 0 / 0 / 0 |
| host, `ENABLE_JS_JIT=ON` | 54,111 | **53,530** | **579** | **2** | **0** | 0 / 0 / 0 / 0 |
| upstream `libjs-data` (same test262) | 54,111 | 53,530 | 579 | 2 | 0 | 0 / 0 / 0 / 0 |

**Per-file comparison with the upstream `libjs-data` reference:** **0 differences out of 54,111** — on both the non-JIT and JIT runners.

**The only timeout and what was fixed.** Before the fix: 53,529 / 579 / 2 / **1** — `test/staging/sm/String/replace-math.js` hit `TIMEOUT_ERROR` (10 s, and >60 s even at `-t 60`), while upstream passed. The cause was an old difference between the branch and master: the test does `x.replace(/(.+)/g, rep)` on strings millions of characters long and expects ~68 billion characters; LibJS went into a huge allocation/copy before checking the size. 0.4.8 includes upstream fix **`2281b50a873` “LibJS: Check the size of expanded replacements before allocation”** — the test now passes in **0.0155 s**, and the result becomes 53,530 / 579 / 2 / 0. The JIT runner gives the same result.

**What the 579 FAILED are (before the fix — 580 with the timeout):**

| Count | Category |
|---:|---|
| 163 | source-phase imports / import attributes (`import.source(...)`, import bytes) — syntax/API not supported |
| 99 | `import defer` — syntax not supported |
| 87 | Promise keyed combinators (`Promise.allKeyed` / `allSettledKeyed`) not implemented |
| 65 | ArrayBuffer immutability (immutable buffers, `sliceToImmutable`, `transferToImmutable`) |
| 64 | ShadowRealm not implemented |
| 34 | stack overflow (TCO / proper tail calls) |
| 20 | decorators — syntax not supported |
| 8 | RegExp v/u-mode `buffer-boundaries` |
| 8 | AbstractModuleSource not implemented |
| 32 | other (small Test262Error/SyntaxError; before the fix this included the `replace-math` timeout) |

This is the normal profile of unsupported proposals/features (`test/language` — 323, `test/built-ins` — 250, the rest staging/intl402), not host-build crashes. **2 SKIPPED** — `Atomics.wait` tests with `CanBlockIsFalse` metadata (same as upstream).

**What it means.** There is now a reproducible conformance oracle: LibJS regressions can be caught on the full Test262, not only on our on-device sets. But Test262 checks JS semantics, not DOM/CSS/Android; it ran on **host x86_64**, not the Android build; `test262-parser-tests` and `test-js`/`test-wasm` were not run. The 579 failures are missing language features, not regressions, and were not fixed in 0.4.8.

### Side drawer: “Benchmarks & tests” → Limes Bench

The browser side drawer now has a **“Benchmarks & tests”** item (RU: **«Тесты и замеры»**) with the `ic_article` icon. It opens **`https://tenlux.tech/limes/lab/`** — the public Limes benchmark pages (WebGL, TypedArray, Array and more). Strings are RU and EN; the item is available from the menu on any page; the lab is an ordinary website, no special permissions.

### Honest about GPUScore: what is the harness bug and what is us

We captured Chrome 159 via CDP on the same Moto and the same `/run/` so as not to guess. **The `TypeError: Cannot read properties of null (reading 'appendChild')` in `_addTiming`/`benchmarkHelpers.js:173` is a GPUScore bug, not Limes.** The top-level `/run/tests/.../?bmQueueIndex=…` page is a wrapper (title, `BenchmarkHelpers`, but no `#bm-dashboard`, `window === window.top`); it throws the exception, while the real test loads in an **iframe** `content.html` (`window !== window.top`, dashboard present). Chrome throws the same exception with the same stack, and the iframe test still passes. Our `iframe`, `blob:`-iframe, `srcdoc`, `about:blank`+`document.write` and sandbox frames work. **There is nothing to fix.**

So **the GPUScore core-test numbers (Array/Bitwise) are distorted by the harness and are not usable for comparison**: the wrapper→iframe→navigation cycle is 9.39 / 7.39 / 43.0 s in Limes vs 4.1 / 3.86 / 18.3 s in Chrome — that is harness overhead and loading, not JS test time. Honest local references (same pages, one Moto):

| Local page | Limes 0.4.8 | Chrome 159 | Ratio |
|---|---:|---:|---:|
| Bitwise content in an iframe (3 iterations) | **375 ms** | 272 ms | 1.38× |
| Built-in (local copy, 3 iterations) | **32.29 s** | 16.47 s | 1.96× |

So the real gap is about **1.4× on Bitwise and 2× on Built-in**, not “8×” and not “3× faster”. We are still slower — and we do not promise otherwise.

**What we tried and did not ship.** For Built-in we tried a natural-run adaptive merge sort + a packed fast path for `Array.prototype.reverse`: `reverse` 412 → 10 ms, `sort2` 2227 → ~1476 ms, but the Built-in total 30.88 → 30.54 s — **1–4%, within baseline spread and below the 10–15% threshold** → rolled back, not in 0.4.8. B2 (call feedback → CallDirect) and B3 are not in either. The **WebGPU spike** (wgpu-native + naga, `WGPU_TRI_PASS` on the Tecno) is not in 0.4.8, only 0.4.9+ plans; there is no WebGPU in the browser (Skipped in GPUScore).

### What else we tested

| Check | Result |
|---|---|
| `r23-cssom-test` | **52/52** (0.4.7 and the final 0.4.8; 26 new F2 checks) |
| `r19-array` | **133/133** (67 old + 66 new) |
| `splice-test` | **55/55** |
| `ta-semantics` / `ta-nursery-sem` / `ta-lazybuf-sem` / `webgl-texbuf` | **57/57**, **46/46**, **66/66**, **17/17** |
| Test262 (host, JIT OFF and ON) | **53,530 / 579 / 2 / 0**, 0 differences from upstream out of 54,111 |
| x500, Moto | **103.2 / 104.8** (2 windows; baseline 103–105) |
| Crashes/ANR | **0** (no FATAL/SIGSEGV/ANR in logcat) |

### What is not in 0.4.8

- **Bitwise and Built-in are not accelerated** (locally 375 vs 272 ms and 32.29 vs 16.47 s; the GPUScore “3× Bitwise” is a harness artefact); the Built-in natural-run sort gave 1–4% and was rolled back.
- **`find`/`findIndex` are not accelerated** (native was slower than JIT-JS, rolled back; p4 117/112 ms); **`getComputedStyle`** — 126.7 vs 11.5 ms, that is 0.4.9.
- **No WebGPU** (wgpu-native+naga spike is research only, 0.4.9+); Test262 parser tests and `test-js`/`test-wasm` were not run (host x86_64, not Android); the Tecno was not in the CSSOM round; the 5-minute soak and the full 0.4.7 set were not repeated.

## Known limitations

- **“20×” is `splice_mid_insert200`:** 200 insertions into the middle, 5.4–5.8 → 0.2–0.3 ms on the Moto and Tecno; all of p5 — 7.1–8.0 → 2.3 (Moto) / 1.9 (Tecno) ms. The gain depends on the workload's share of mid-array insertions; p4 did not change.
- **Style/dom — Moto only.** style-bench total 1361 → 758 ms (−44%) are medians; the spread is wide (baseline 1229–1481, final 735–894), hence the per-phase numbers and 4/4 runs with `cssText` 54–60. The Chrome style reference (162 ms) was taken on the Tecno — not a one-to-one comparison. The Tecno was not measured with 0.4.8 in this round.
- **`getComputedStyle` is still slow:** 126.7 vs 11.5 ms for the Chrome reference; per-set prepare/invalidation — 94.9 vs 22.4 ms. That is 0.4.9.
- **GPUScore:** `_timingsEl` is a harness bug (Chrome throws the same in the top wrapper); iframe/blob work; the core-test numbers are distorted by the harness and are not usable for public claims. Local references — Bitwise 375 vs 272 ms (1.38×), Built-in 32.29 vs 16.47 s (1.96×): we are still slower; there is no “faster Built-in/Bitwise” in 0.4.8.
- **Not shipped:** Built-in optimization (natural-run sort + reverse, 1–4%, noise), B2/B3, native `find`/`findIndex` (rolled back), the WebGPU spike (0.4.9+).
- **Test262:** 53,530 / 579 / 2 / 0 and 0 differences from upstream — a host LibJS build (x86_64), not the Android runner; `test262-parser-tests`, `test-js`, `test-wasm` were not run. The 579 failures are unsupported features (source-phase imports, import defer, Promise keyed, ArrayBuffer immutability, ShadowRealm, TCO, decorators and more), not regressions; 2 skipped — `Atomics.wait` with `CanBlockIsFalse`, same as upstream.
- **Menu:** the “Benchmarks & tests” item opens `https://tenlux.tech/limes/lab/` — a separate website; offline, like any site, it will not open.
- **Coverage:** the final 0.4.8 build was tested on the Moto (CSSOM 52/52, r19-array 133/133, splice 55/55, TA 57/46/66/17, x500 103.2/104.8); the Tecno was not touched in r23; the 10-minute soak, swipe matrix and WAM smoke from 0.4.7 were not repeated; 0 crashes/FATAL/ANR.
- **Functional limitations of 0.4.5–0.4.7 remain:** Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, translation requires GMS, PWA without push/background sync/WebAPK, TenVault read-only. Everything from 0.4.7 (Array fast paths, GC for heavy pages, swipe fix, WAM heuristic), 0.4.6 (full-resolution WebGL, JIT, nursery-lite, lazy `.buffer`) and 0.4.5 is preserved.
- **Unofficial build.** Limes 0.4.8 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative and not an official Ladybird release.

## Upgrade notes

- **Standard APK:** `limes-0.4.8-arm64.apk` — 93,036,965 bytes (88.7 MiB), versionName `0.4.8`, versionCode **38**, SHA-256 `e05f441030e0279825a7d10cb9d8e1b00beb69f4d38e1dee6e8d615802ea1e39`. Built-in updater.
- **izzy build:** `limes-0.4.8-izzy-arm64.apk` — 93,036,493 bytes (88.7 MiB), versionName `0.4.8-izzy`, versionCode **1034**, SHA-256 `23c85d683afb3c1ac2a9b04e2fb34d0b2e0ec79c029a130dfa9e4b8f50912d1b`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); package `tech.tenlux.ladybird` is unchanged, so 0.4.8 installs over 0.4.7 with data kept.
- **Updater manifest:** `https://tenlux.tech/limes/latest.json` (canonical) and `https://tenlux.tech/ladybird/latest.json` (legacy URL, kept working) point to 0.4.8 (versionCode 38).
- **What is inside:** 0.4.8 release builds are JIT builds with the production defaults; there are no new user settings or flags: the “Benchmarks & tests” menu item and all optimisations are on by default. Sources: branch `release/0.4.8`, commit `e8da06cbebd573c3791ecb97cc4ddd8674e1e110`.
- **Unofficial build:** Limes 0.4.8 is an unofficial build based on the Ladybird engine (BSD-2-Clause). Not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Checksums
- `limes-0.4.8-arm64.apk` — 93,036,965 bytes, versionCode 38, versionName 0.4.8, SHA-256 `e05f441030e0279825a7d10cb9d8e1b00beb69f4d38e1dee6e8d615802ea1e39`.
- `limes-0.4.8-izzy-arm64.apk` — 93,036,493 bytes, versionCode 1034, versionName 0.4.8-izzy, SHA-256 `23c85d683afb3c1ac2a9b04e2fb34d0b2e0ec79c029a130dfa9e4b8f50912d1b`.
