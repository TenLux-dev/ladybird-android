# Limes 0.4.6 — full-resolution WebGL up to 105 fps and a JavaScript JIT on Android

Release of 24 December 2026. This is a performance release: the feature set is the same as in 0.4.5, but the WebGL path and the JavaScript runtime have been rewritten. A WebGL frame now travels from the GPU to Skia through an AHardwareBuffer and a GPU fence — no CPU copy, no row flip and no DPR cap. On the Moto G60s the synthetic `webgl3d?n=500` went from 28.3–28.7 to 104–105 fps, and `x150` reached 120 fps (the rAF ceiling on a 120 Hz screen). JavaScript on Android gets a JIT, the garbage collector was reworked, and there is a bump arena for small ArrayBuffers plus a lazy `.buffer` with direct read. Everything is on by default and everything can be rolled back with kill-switch files. Everything from 0.4.5, 0.4.4, 0.4.3, 0.4.2, 0.4.1 and 0.4.0 is included.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

**How we measured.** Moto G60s (1080×2460, DPR 2.5, 120 Hz), the test benchmark `webgl3d` / `webgl3d-lab` (`?n=500` and `?n=150`), A/B on one APK, 16 s warm-up, 20 s windows (unless stated otherwise), full resolution. Figures are window medians unless marked “mean” or “soak”.

## What's changed in 0.4.6

### At a glance

| Measurement on the Moto G60s | Before (CPU path) | In 0.4.6 |
|---|---|---|
| `webgl3d?n=500`, 20 s window | 28.3–28.7 fps | **104–105 fps** |
| `webgl3d?n=500`, 10-minute soak | — | median **104.9** (mean 104.2, min 78.4) |
| `webgl3d?n=150`, 20 s window | 37.7 / 36.4 fps | **120.0** (115.0–120.2), rAF ceiling |
| 120 Hz `cssanim` | — | **119.0** (118.0–119.2) |
| GC stop-the-world pause | 10–14 ms | **1.6–2.6 ms** |
| GC share of wall time | 12.1% (JIT soak before tuning) | **4.3–4.5%** |

### The x500 ladder: how 28 fps became 105

Each step is a separate A/B stage, not a sum of pretty numbers from unrelated runs. The final point is the prod candidate installed with no flags at all.

| Stage | `webgl3d?n=500`, fps |
|---|---|
| CPU path, as in 0.4.5 | 28.3–28.7 |
| Shared AHardwareBuffer + GPU fence (D2) | 36–39 |
| + JS TypedArray optimisations | 44–47 |
| + JavaScript JIT | 69 |
| + GC/alloc tuning | 75.3 (mean) |
| + nursery-lite | 86.4 (5-minute soak median) |
| + lazy `.buffer` and direct read | **103.3 / 105.1** (windows); 5-minute soak: mean 104.5, median 105.0 |
| Prod candidate, no flags | **104–105**; 10-minute soak median 104.9 |

In total: about **3.7× faster** than our own CPU path on this synthetic WebGL benchmark. Not “10×” and not “everywhere” — exactly what the table says.

### Full-resolution WebGL: AHardwareBuffer, GPU fence, no CPU copy

**What it was.** In 0.4.5 WebGL rendered into an offscreen buffer, then `glReadPixels` pulled the pixels to the CPU, the rows were flipped, the frame was uploaded back to Skia and copied once more during rasterisation. On x500 that gave 28.3–28.7 fps and a `flush` of 10.8 ms, of which `glFinish` took 3–4 ms and the raster copy 1.6 + 1.8 ms.

**What it is now.** ANGLE renders GLES straight into an **AHardwareBuffer** (AHB). The same buffer is imported through an `EGLImage` into Skia's Vulkan backend as a `VkImage` and sampled by the compositor without a single CPU copy: no `glReadPixels`, no flip, no upload, no raster copy. Three AHBs rotate per WebGL context.

**A fence instead of `glFinish`.** Instead of waiting on the CPU: `glFlush` → EGL native fence (`EGL_SYNC_NATIVE_FENCE_ANDROID`) → `eglDupNativeFenceFDANDROID` → import into a `VkSemaphore` (`VK_KHR_external_semaphore_fd`) → `GrDirectContext::wait(...)` before the compositor frame is flushed. The GPU waits for the GPU; the CPU does not wait at all. `flush` dropped from 10.8 ms to 3.25 ms in the MVP with `glFinish` and to **0.2 ms** with the fence; the AHB raster copy went from 3.4 ms to **≈15–25 µs**.

**Numbers (A/B on one APK):**

| Series | CPU path | Shared AHB + fence |
|---|---|---|
| x150 | 37.7 / 36.4 | **102.5 / 101.3** (at the fence stage; 120.0 in the final build) |
| x500 | 28.6–28.7 | **36.9–39.3** (at the fence stage; then JS/JIT/GC) |
| 120 Hz `cssanim` | 118.5 | 118.9 / 118.2 (no regression; 119.0 in the final build) |

**Verified and covered by fallbacks:**
- Quadrant orientation and colours, `readPixels`, `toDataURL`, frame freshness, `premultipliedAlpha` true/false (both give (255,127,127) on white), `preserveDrawingBuffer=true`, resize drill: 60 allocations, 7 sizes, 0 fallbacks, `gpu_waits=2400`, `cpu_waits=0`. `preserveDrawingBuffer=true` deliberately takes the CPU path; readback in fence mode does `glFinish` so it never reads an unfinished AHB.
- If AHB/EGLImage are unavailable, `VK_KHR_external_semaphore_fd` is missing or `GrDirectContext::wait` returns false, there is a CPU-wait fallback (`eglClientWaitSyncKHR`) and a full `glFinish`/CPU rollback. Emergency counters were zero in all runs.
- No DPR cap was needed: the canvas stays at full resolution (1080×2285 at DPR 2.5), and `canvas.width`/`drawingBufferWidth` are what the site asked for.

### A JavaScript JIT on Android

The LibJS JIT backend (Rust, ARM64) now builds and runs on Android: `ENABLE_JS_JIT=ON` in the JIT configuration. The sandbox did not need patching — the existing `RendererSandboxAndroid` policy already allows RX mappings and forbids only W+X; the JIT maps `PROT_READ|PROT_EXEC` and toggles `mprotect` RW↔RX. No `SANDBOX`/`SIGSYS`/`FATAL` in the logs, and `sandbox-webcontent-off.flag` was not used.

| Measurement (JIT OFF → ON, one APK) | Before | After |
|---|---|---|
| `webgl3d?n=500` | 47.3 / 47.6 | **69.2 / 68.7** (+21.5 fps, +45%) |
| `lab mulonly`, JS mean | 7.89 ms | **2.00 ms** (×3.9) |
| `lab jsmath-noalloc`, JS mean | 10.38 ms | **2.30 ms** (×4.5) |

`js-jit-off.flag` brings back the same 47.8 fps in the prod build — so the gain really comes from the JIT and not from neighbouring changes. The JIT kicks in after warm-up (threshold 400, warmup 8, asynchronous compilation); 16 s of warm-up was enough in our runs, and time-to-tier-up was not measured separately.

### GC and allocations: 1.6–2.6 ms instead of 10–14

Profiling showed that 83–90% of the stop-the-world pause was `finalize_unmarked_cells`: `ArrayBuffer::finalize` was freeing the backing store right inside the pause (about 82,000 cells per collection, 100–130 ns each). What we did:

- **Finalisation moved into sweep.** `ArrayBuffer::finalize` no longer touches storage: freeing moved to the cell destructor during incremental sweep. Pause **10–14 → 1.6–2.6 ms**; the finalisation phase itself 8.3–11.6 → 0.34–0.71 ms.
- **A fixed 16/16 MB threshold.** With the JIT the adaptive threshold crept up to 25–46 MB and pauses to 26–49 ms. Hard 16 MB (min and max) gives flat pauses and a steady minimum; there are more collections, but each is short.
- **A 2 ms sweep slice** instead of 5 — incremental batches no longer eat a frame.
- **Up to 96 warm small slabs** per size class: empty slabs are not decommitted and their free list is not rebuilt every cycle.
- **Inline cached view.** The first TypedArray weak view lives inside the ArrayBuffer, with no `Vec` malloc per buffer: `new Float32Array(16)` 1475 → 1289 ns.
- **A 16 KiB external-memory batch** (`alloc-batch16`) — hits `will_allocate` less often and lowers total GC time.

GC share of wall time: **12.1%** in the JIT soak before these changes → **4.5%** in the 5-minute lazy-stage soak → **4.3%** in the final 10-minute prod soak (25.84 s out of 600 s, 4910 collections, 8.2/s). Full per-collection cost in the final soak (`last`, pause + sweep) — mean 5.1 ms, max 6.5 ms.

### nursery-lite: a bump arena for small ArrayBuffers

`new Float32Array(len)` and `new Float32Array([...])` create thousands of small ArrayBuffers per second in the hot loop. For them (data up to 1 KiB) there is now a **bump arena inside the primitive-storage cage**: 1 MiB chunks (up to 16), allocation is just a pointer bump. When every buffer in a chunk is dead, the chunk is reused as a whole; per dead buffer there is no table write, no mutex, no C++ `free`, no `GcWeak`. GC cells, marking, roots, weak refs and the JIT/interpreter are unchanged — only the backing store owner changed.

- x500: medians **74.6 → 88.6** across windows (mean 73.9 → 88.1); 5-minute soak median **86.4** (mean 85.4, min 66.9, max 95.9).
- GC time: 1385 → 714 ms per 20 s window (**−48%**); average `pause+sweep` 14.3 → 5.7 ms.
- PSS in the 5-minute soak: **140.5 MB**, even lower than before the arena (150.5 MB).
- Microbench: `alloc16` 1015 → 716 ns, `literal16` 1148 → 755 ns, `mixed` 1565 → 742 ns.
- New `ta-nursery-sem` — **46/46**: arena wrap, survivor stress 3×120k allocations, resizable grow/shrink/regrow, transfer, structuredClone, DataView/subarray/slice/sort, large and zero-length buffers.

### Lazy `.buffer` and direct read: one GC cell instead of two

Previously every `new Float32Array(16)` meant two GC cells (TypedArray + ArrayBuffer), a weak reference and a cached-views entry, even if nobody ever asked for `.buffer`. Now the TypedArray **owns the storage itself** until `.buffer` is requested:

- `.buffer` materialises an ArrayBuffer **in that TypedArray's realm**, moves the storage without copying and only then registers the cached view; `ta.buffer === ta.buffer` still holds. Cross-realm (iframe) is covered; `FinalizationRegistry`/WeakRef do not crash.
- **WebGL reads bytes directly** from the lazy TypedArray: `bufferData`/`bufferSubData`/`texImage2D`/`texSubImage2D`/`uniform*` go through `BytesSource::Lazy` and never create a `.buffer`. In x500 for 16 s warm-up + 20 s window and over a 5-minute soak there were **0 materialisations**; `lazybuf.log` was never created.
- Stage two removed the raw `*const Vm`: Vm is derived from the traced realm cell. Formally this is one documented `unsafe` block; cross-realm and all on-device tests cover it.
- Deliberately materialising: write paths (`readPixels`/`getBufferSubData` **into** a lazy TA), DataView, Atomics, `structuredClone`, WebAudio/TextEncoder and other `.buffer` consumers; `from/of/slice/map`, subclass and `new Float32Array(buffer)` take the ordinary path.

**Numbers:** x500 — windows **103.3** (99.8–110.2) and **105.1** (102.1–110.1); 5-minute soak mean **104.5**, median **105.0**, min 91.3, max 112.9. GC in the soak 4.5%, 0 materialisations, 0 errors. Tests: `ta-lazybuf-sem` **66/66**, `webgl-texbuf` **17/17**.

### Everything on by default — and everything can be rolled back

In the 0.4.6 JIT release build the whole set runs with **no flags at all**: JIT, TypedArray fast paths, GC/alloc tuning (16/16 MB, 2 ms sweep slice, warm slabs, 16 KiB batch), nursery-lite, lazy `.buffer` + direct read, shared AHB and GPU fence. Flag-free logs confirm it: `WEBGL-SHARED: mode=shared-ahb`, `WEBGL-FENCE: on mode=gpu-wait`, `threshold=16`.

Kill-switches are plain files in the app directory `/sdcard/Android/data/tech.tenlux.ladybird/files/`. Create a file (e.g. `adb shell touch …/js-jit-off.flag`) and restart Limes: flags are read once per process. Below is x500, 20 s window median; each switch was tested **on its own** in the prod build, with everything else left on.

| Kill-switch | What it turns off | x500, fps |
|---|---|---|
| — (default) | everything on | **104–105** |
| `js-lazybuf-off.flag` | lazy `.buffer` + direct read | 90.0 (87.3–93.3) |
| `js-nursery-off.flag` | the bump arena | 86.9 (80.7–91.0) |
| `js-jit-off.flag` | JIT (interpreter) | 47.8 (46.9–49.7) |
| `webgl-fence-off.flag` | GPU wait; shared AHB + `glFinish` remains | 53.8 (48.8–57.9) |
| `webgl-shared-off.flag` | shared AHB; full CPU path | 34.8 (33.0–36.0) |

**The non-JIT build** (`ENABLE_JS_JIT=OFF`, no prod defaults) is not broken and behaves as before: x500 with no flags — 28.3 (27.6–29.0); with the JS flag set turned on explicitly — 50.3 (48.6–50.6), no crashes, `ta-lazybuf-sem` 66/66. The 0.4.6 release builds are JIT builds.

### How we tested it

| Check | Result |
|---|---|
| `ta-semantics` | **57/57** (JIT ON and OFF) |
| `ta-nursery-sem` | **46/46** |
| `ta-lazybuf-sem` | **66/66** (cross-realm, FinalizationRegistry, all kinds, stress 2×60k + 20k) |
| `webgl-texbuf` | **17/17** (tex*/buffer*/uniform*, stress 40×, 0 mismatches) |
| `webgl-contextloss` (multi-canvas) | **11/11**: 3 independent WebGL contexts, exact pixels, resize 160×120, a 4th 96×96 canvas |
| WebGL correctness | anim, alpha pm1/pm0, preserve→CPU, resize: 60 allocations, 7 sizes, 0 fallbacks, `gpu_waits=2400`, `cpu_waits=0` |
| 10-minute soak x500 (prod, no flags) | median **104.9**, mean 104.2, min 78.4, max 112.5, n=597; GC 4.3%; PSS **149.8 MB**; **0 materialisations**; 0 errors/crashes; `gpu_waits=63480`, `cpu=0`, `timeouts=0`, `fallbacks=0`; crash buffer empty |

Per-minute medians of the 10-minute soak: 105.1 / 105.2 / 105.1 / 104.8 / 104.2 / 104.7 / 105.1 / 104.0 / 104.2 / 104.9. It contains two short dips — 82.0 fps in minute 3 and 78.4 fps in minute 8; in total 3 seconds below 90 fps and 2 seconds below 85 out of 600. We do not call it “a steady 105 all the time”.

**Real websites (prod, no flags; load + screenshot + OCR, no manual input):** `tenlux.tech` (home, `/limes/` with a redirect from the old `/ladybird/`, `/tenlux/`, `/support/`), `en.wikipedia.org`, `threejs.org` (WebGL scene) render; PSS 143.8–157.5 MB. `vk.com` — 4 of 5 loads fine; once a transient “PAGE CRASHED” appeared, the next 4 loads were fine and it did not reproduce. `youtube.com` — slow first load: 2 runs showed a dark empty screen for 20–30 s; with 40 s and on repeats m.youtube.com rendered. It also reproduced with `js-jit-off` and with other off flags, so it does not look like a regression — but an unstable first YouTube load is a fact.

## Known limitations

- **One test benchmark on one device.** `webgl3d`/`webgl3d-lab` on the Moto G60s, 16 s warm-up, 20 s windows. The scene is synthetic; numbers depend on the device, heat and background load, and will differ on other phones, in games and on heavy SPAs. We do not promise 60 fps on every site and do not compare ourselves with other browsers.
- **x500 in the 10-minute soak is not a perfectly flat 105.** Two short dips (82.0 and 78.4 fps, 3 s below 90 out of 600). Median 104.9, mean 104.2, max 112.5.
- **Test262 and host tests were not run.** A host `test-js` build needs a vcpkg checkout and a test262 checkout that are not present in this environment (blocker recorded in the report). Instead we ran extended on-device tests (57 + 46 + 66 + 17 + 11, stress and a 10-minute soak); they are strong but do not replace Test262. Next step: a host build/CI, Test262 (typedarray, ArrayBuffer, DataView, structuredClone, WeakRef, FinalizationRegistry, resizable) and a WebGL WPT subset.
- **WebGL context loss is not tested.** `WEBGL_lose_context` is not implemented (`getExtension` → null) and the Compositor cannot be killed via `adb` (EPERM). Three contexts, resize and a 4th canvas were tested; loss/restore needs a separate dev hook.
- **No UI toggle yet:** only kill-switch files in `files/` and a restart. That is the next step.
- **Memory.** PSS in the 10-minute soak is 149.8 MB against 140.5 MB for the r9 baseline: **+9.3 MB** (the 5-minute lazy-stage soak was 151.9 MB, +11.4 MB). The causes are a TypedArray cell +56 B (storage + realm) and the arena; blocks 338 → 404. It can be squeezed later, as a separate task.
- **VK/YouTube and input.** `vk.com` — 1 transient failure out of 5; YouTube — slow first load (also with the JIT off). Manual input and scrolling were not tested — load, screenshot and OCR only. The crash reporter cannot write in the sandbox (`fchmod: Permission denied`), so an empty crash buffer is weak evidence.
- **JIT.** Only in the JIT build (`ENABLE_JS_JIT=ON`); the non-JIT build turns everything off by default and behaves as before. Time-to-tier-up was not measured separately. One documented `unsafe` block deriving `Vm` from the realm cell remains; cross-realm and the tests cover it, but formally this is not “safe Rust”.
- **WebGL path.** `preserveDrawingBuffer=true` takes the CPU path; readback in fence mode uses `glFinish`; WebGL2 specifics, rotation and real context loss were not tested. Without the external semaphore there is CPU-wait or `glFinish` (slower, but correct).
- **0.4.5 limitations still apply:** the Ozon antibot placeholder, no Widevine/DRM, extensions are signed Mozilla XPI only (no CRX/Chrome Web Store), translation requires GMS, PWA has no push/background sync/WebAPK, TenVault is read-only after confirmation. Details are in the 0.4.5 notes.
- **Unofficial build.** Limes 0.4.6 is an unofficial build based on the Ladybird engine (BSD-2-Clause); it is not affiliated with the Ladybird Browser Initiative and is not an official Ladybird release.

## Upgrade notes

- **Standard APK:** `limes-0.4.6-arm64.apk` — 93,018,513 bytes (88.7 MiB), versionName `0.4.6`, versionCode **36**, SHA-256 `43b789f5105992a5b1d7ba3bb47aa598d6f038a812b4cc5b63c9c099dc3bc0c9`. Built-in updater.
- **izzy build:** `limes-0.4.6-izzy-arm64.apk` — 93,018,061 bytes (88.7 MiB), versionName `0.4.6-izzy`, versionCode **1032**, SHA-256 `06c7c2529a96c627fc7a55ac2483f75c8b9b8332844d16d2df046687085b919b`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); the package `tech.tenlux.ladybird` is unchanged, so 0.4.6 installs over 0.4.5 with data kept.
- **Updater manifest:** `https://tenlux.tech/limes/latest.json` (canonical) and `https://tenlux.tech/ladybird/latest.json` (legacy URL, kept working) point to 0.4.6 (versionCode 36).
- **What is inside:** the 0.4.6 release builds are JIT builds with the production defaults; the whole set is on with no flags. Kill-switches live in `/sdcard/Android/data/tech.tenlux.ladybird/files/` and are read once per process.
- **Unofficial build:** Limes 0.4.6 is an unofficial build based on the Ladybird engine (BSD-2-Clause). Not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Checksums
- `limes-0.4.6-arm64.apk` — 93,018,513 bytes, versionCode 36, versionName 0.4.6, SHA-256 `43b789f5105992a5b1d7ba3bb47aa598d6f038a812b4cc5b63c9c099dc3bc0c9`.
- `limes-0.4.6-izzy-arm64.apk` — 93,018,061 bytes, versionCode 1032, versionName 0.4.6-izzy, SHA-256 `06c7c2529a96c627fc7a55ac2483f75c8b9b8332844d16d2df046687085b919b`.
