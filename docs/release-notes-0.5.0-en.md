# Limes 0.5.0 — WebGPU in Limes: zero-copy 3D at 106–123 fps, plus the 0.4.9 speedups and up052

Release of 25 December 2026. The headline is **WebGPU in Limes**: web pages can call `navigator.gpu`, get an adapter and a device, compile WGSL, build a render pipeline and draw a textured 3D cube with vertex/index/uniform buffers, depth24plus and `drawIndexed` into an ordinary `<canvas>`, read results back with `mapAsync` and render into two canvases at once. It is enabled **automatically, without flags**, and presented through a zero-copy layer at **106–123 fps** in 120-frame windows on the merged candidate and **up to 120 fps** on the final signed build without screen recording (Moto G60s, 120 Hz display). 0.5.0 also includes the whole 0.4.9 performance package (style-bench 717–815 → 402–490 ms, `getComputedStyle` 126.7 → ~47 ms, `Object.freeze`/`seal` 1668 → 100 ms, `sort2` −54%, `re.create` −70%) and five targeted fixes from upstream 2026.52: session cookies, scoped cookie changes, JIT shape-declare, DOMTokenList in Rust and HTTP connection reuse.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release. WebGPU in Limes is our own implementation on top of wgpu — not Chromium and not an official Ladybird WebGPU stack.

**How we measured.** Moto G60s (Mali-G76 MC4, 1080×2460, 120 Hz), JIT ON, production defaults. WebGPU — on our textured-cube test page: 120-frame windows on the zero-copy layer; separately a 40-second run, resize, two canvases, error scopes and readback. On the final signed 0.5.0: i5-test without recording — 86.5 → 111.5 → 119.1 → 118.9 → 118.4 → 120.0 fps (run end 110.9 over 752 frames); first cube run with screen recording — 52.9–79.3 fps (recording + warm-up); two canvases without recording — 95.5–105.6 fps. So “106–123” is the 120-frame-window range on the merged build, not a guarantee for every run. 0.4.9 performance — on signed 0.4.9 (vc 39; 4 style-bench runs, 3 dom-bench runs); the merged 0.5 candidate — the same tests and an x500 A/B. Test262 — full tc39/test262 on the host LibJS build (JIT and non-JIT). The Tecno was not touched in this round; the izzy APK is covered under Upgrade notes. No Chrome comparison was made in this round — we make no parity claim with Chrome.

## What's changed in 0.5.0

### At a glance

| What | 0.4.9 | 0.5.0 |
|---|---:|---:|
| WebGPU in the browser | no | **yes: `navigator.gpu`, WGSL, 3D, readback, 2 canvases** |
| Zero-copy 3D, Moto | — | **106–123 fps** (merged, 120-frame windows); signed without recording — up to **120 fps**; 40 s — **118.6 fps** |
| WebGPU auto-enable | — | **no flags**, for `<canvas>` with `getContext('webgpu')` |
| x500, merged / 0.4.9 A/B | 98.5 (median) | **103.8** (merged median; ±5–8 fps spread) |
| style-bench (0.4.9) | 717–815 ms | **402–490 ms** (median 447; −35…−44%) |
| dom-bench (0.4.9) | 313–330 ms | **260–273 ms** (median 273) |
| `getComputedStyle` (0.4.9) | 126.7 ms | **~46–49 ms** |
| `Object.freeze`+`seal` (0.4.9) | 1668 ms | **100 ms** (−94%) |
| `sort2` / `re.create` (0.4.9) | 2273 / 112–128 ms | **971–1071 / 32–38 ms** |
| Test262 (merged 0.5) | 53,530 / 579 / 2 / 0 | **53,530 / 579 / 2 / 0**, 0 new, JIT = non-JIT |

### WebGPU in Limes: what works

**Entry point and device.** `navigator.gpu` is an object; `requestAdapter()` returns a `GPUAdapter` (a promise), `adapter.requestDevice()` — a `GPUDevice`; `device.queue` is a `GPUQueue`, and `device.queue === queue`. `device.lost` is a Promise that resolves on `device.destroy()` with `{reason: "destroyed", message: "GPUDevice.destroy() was called"}` (a repeated `await` returns the same result); `destroy()` is idempotent and really frees VM resources (writing to an old buffer afterwards is caught by an error scope, and `:Compositor` PSS drops from 363,307 to 211,243 kB). `device.limits`/`device.features`, `GPUDeviceLostInfo` as an interface and real device loss (`reason: "unknown"`) are 0.5.x work.

**Canvas.** `canvas.getContext("webgpu")` returns a `GPUCanvasContext`; a repeated call returns the same object. `configure({device, format: "rgba8unorm"})`, `getCurrentTexture()`, `unconfigure()` (after which `getCurrentTexture()` throws `InvalidStateError: GPUCanvasContext is not configured`), a repeated `configure()`. `getContext` twice, `configure` twice and resize are verified: on resize (750×750 → 1050×650) the canvas texture and depth are recreated and frames keep coming (113.9 fps after resize). The target format is `rgba8unorm` only.

**Shaders and pipelines.** WGSL: `createShaderModule`, `getCompilationInfo()` — real naga diagnostics, not stubs; invalid WGSL does not kill the worker and surfaces in the error scope / `GPUError`. `createRenderPipeline` (`createRenderPipelineAsync` was not tested — use `createRenderPipeline`): `vertex`/`fragment`, `buffers`, `targets`, `primitive` — `topology` (`triangle-list`, `triangle-strip`, `point-list`; no `line-list`/`line-strip`), `cullMode` (`back` works — a back-facing triangle is not drawn), `frontFace` (`ccw`/`cw`), `blend` (color/alpha: `add`/`subtract`/`reverse-subtract`/`min`/`max`; factors `zero`/`one`/`src`/`one-minus-src`/`src-alpha`/`one-minus-src-alpha`/`dst`/`one-minus-dst`/`dst-alpha`/`one-minus-dst-alpha`/`src-alpha-saturated`), `depthStencil` with `depth24plus`, `depthWriteEnabled`, `depthCompare`. One color attachment; no MSAA/resolve.

**Buffers, bind groups, drawing.** `GPUBuffer` — vertex, index, uniform; `createBuffer({size, usage, mappedAtCreation})`; `getMappedRange()` (full range; a second call returns the same `ArrayBuffer`), write, `unmap()`, then the buffer is used for drawing; `writeBuffer(buffer, bufferOffset, data, dataOffset?, size?)` — `dataOffset`/`size` are in TypedArray elements, verified with Float32Array and DataView; `createBindGroup` with a uniform buffer, a texture and a sampler; `createCommandEncoder`, `beginRenderPass` with `loadOp` (`clear`/`load`), `clearValue`, `storeOp` (`store`/`discard`), depth load/store/clearValue; `setPipeline`, `setBindGroup`, `setVertexBuffer`, `setIndexBuffer`, `draw`, `drawIndexed`; `queue.submit`, `onSubmittedWorkDone`. Visually verified: textured cube (Mali-G76 MC4), flat cube, triangle, `triangle-strip` + alpha blend, `cullMode:'back'`, a second pass with `loadOp:'load'` keeps the first, `storeOp:'discard'` is accepted.

**Readback.** `copyBufferToBuffer` → `mapAsync(READ)` → `getMappedRange` (a copy of the ArrayBuffer; writes to it do not reach the buffer) → `unmap`; `copyTextureToBuffer` (the I4 signature: `(texture, buffer, offset, width, height)`) → `mapAsync` → read pixels. Actual checks on the Moto: uniform readback — `maxDiff=1.91e-7`, `MATCH=true`; texture readback — `px(0,0)=[255,60,200,255]`, `px(5,5)=[255,214,10,255]`, `px(10,6)=[20,30,60,255]`, `MATCH=true`; a `mappedAtCreation` buffer (48 B, 6 vertices) read back — `MATCH=true`; `writeBuffer` with `dataOffset/size` — `MATCH=true`. `mapAsync(WRITE)` is not supported; `mappedAtCreation` uploads the full range only.

**Automatic enable, no flags.** An ordinary `<canvas>` without `data-webgpu`: as soon as the page calls `getContext("webgpu")`, the canvas is marked `data-limes-webgpu="1"`; in auto mode the UI (polling every 150 ms, starting after 700 ms) lazily brings up an inline layer on the first WebGPU canvas, sends the union rect of all canvases and updates it on resize/scroll. On the device there was not a single `webgpu-layer*.flag` during the test. `webgpu-layer-off.flag` is an explicit opt-out (the layer does not start); `webgpu-layer.flag` + `webgpu-layer-inline.flag` are the old debug/override; `webgpu-spike.flag` is the CPU-copy fallback and A1 overlay (see below). On a normal page without WebGPU the only line in the log is “auto mode…” — no layer is created.

**Zero-copy.** The WebGPU canvas texture is sampled directly by Skia on the same wgpu-VkDevice and presented to the swapchain (VkSurfaceKHR/VkSwapchainKHR on the wgpu device): no AHB and no CPU copy on the main path. 120-frame windows on the merged candidate (textured cube, inline, 750×750): **109.9 / 123.0 / 120.0 / 112.1 / 110.2 / 106.1 fps**; after resize — **113.9 fps**. In the I6 40-second run — 4750 frames, avg **8.43 ms**, p95 **11.07 ms**, **118.6 fps**, clean stop on leaving the page. For comparison: the full-content A1 layer on the same cube — 115.8 / 90.3 fps; two canvases — 91.4–119.6 fps (I5), 90.8 fps in the first I6 window; I5 RC runs — 103.3–119.0 fps. The Moto display is 120 Hz, so “120 fps” is its ceiling, not a promise for every device. On the final signed 0.5.0 smoke: i5-test without screen recording — 86.5 → 111.5 → 119.1 → 118.9 → 118.4 → 120.0 fps, run end 110.9 fps over 752 frames; two canvases without recording — 95.5–105.6 fps; the first cube run with screen recording — 52.9–79.3 fps, two canvases with recording — 62.4–91.9 fps (recording and the first run noticeably lower the fps).

**Two canvases, one layer.** Two ordinary canvases on one page (750×750 and 600×750 px) get two textures and draw into one shared inline layer on the union rect **1350×750**: `canvas mode: 2 JS WebGPU canvas texture(s)`, `auto layout: canvas'ов=2 rects=0,0,750,750,750,0,600,750`. Each canvas has its own depth and its own commands (canvas_id in the command buffer); on the left — a cube with a yellow/dark-blue texture and a magenta frame, on the right — green/orange with a cyan frame; HUD `fps 112.1 frame 1156 JS WebGPU canvas 1350x750`. Up to **8** canvases in auto mode; overlapping ones are drawn in ascending `canvas_id`, the layout is matched in DOM/creation order; gaps between non-adjacent canvases are black.

**Errors and diagnostics.** `pushErrorScope("validation" | "out-of-memory" | "internal")` / `popErrorScope()` catch both WGSL errors and real wgpu errors (validation/OOM/internal) — not stubs. Seven scenarios verified on the Moto: writing to a destroyed buffer (`writeBuffer: buffer 3 does not exist (destroyed or never created)`), `writeBuffer` out of range, bind group mismatch, `copyBufferToBuffer` out of range, `draw` beyond the vertex buffer, a texture that is too large (`createTexture: invalid size 10000x10 (allowed 1..=4096, max 256 textures)`), a clean scope → `null`. Error texts are raw wgpu descriptions; after all these errors the device keeps rendering (118.6 fps over 40 s). `createBuffer(0)` throws `InvalidStateError: createBuffer: zero size`. Errors **outside** a scope do not reach `onuncapturederror`/`console.error`: they stay in the VM log and are returned by the next `popErrorScope` (or lost if no scope was pushed); scopes are not nested stacks (an error with the wrong filter stays in the log); the OOM branch is implemented by classification, but a real OOM was not provoked.

### Honest WebGPU limitations in 0.5.0

- **One shared inline layer (union) for all WebGPU canvases, up to 8 canvases**, auto mode only. If canvases do not touch, the gap is black; overlapping ones are drawn in ascending `canvas_id` (not by z-index); the layout is matched to canvases in DOM/creation order. There are no per-canvas layers.
- **One color attachment.** No MSAA/`resolveTarget`, timestamps, occlusion query; the target format is fixed to `rgba8unorm`; `alphaMode` was not tested (ignored in I4); no `stripIndexFormat`, `alphaToCoverage`, depth-bias/stencil; `GPUVertexFormat` was not extended.
- **No storage textures/bindings, compute, render bundles, render-to-texture, query sets, or adapter limits/features** (`device.limits`, `device.features`, `maxTextureDimension2D` are not implemented); no `line-list`/`line-strip`. Textures up to 4096, at most 256 in the VM.
- **`mapAsync(WRITE)` is not supported**; after `mapAsync(READ)` the ArrayBuffer is a copy (writes to it do not reach the buffer); `mappedAtCreation` uploads the full range only (a partial `getMappedRange` is not saved back).
- **`copyTextureToBuffer` uses the old I4 signature** `(texture, buffer, offset, width, height)`, not the spec `{texture, mipLevel}`/`copySize`; **`copyBufferToTexture` is absent**. `copyBufferToBuffer` is as in I4.
- **`device.lost` resolves only on `destroy()`**; real device loss (GPU reset/`reason:"unknown"`) is not detected; `GPUDeviceLostInfo` is a plain object, not an interface. `device.destroy()` does not kill the canvas textures or the zero-copy layer; VM teardown on leaving the page is not done — only an explicit `destroy()`.
- **Errors outside an error scope do not reach `onuncapturederror`/`console.error`**; they stay in the VM log until the next `popErrorScope` or are lost. Scopes are not nested stacks; error texts are raw wgpu, not the WebGPU format; OOM was not provoked.
- **Synchronous mailbox requests** (`getCompilationInfo`, WGSL checks in `popErrorScope`, `onSubmittedWorkDone`) require an already running layer: if called before the UI has brought the layer up (e.g. immediately at page load), they may not get an answer in time.
- **The A1 layer and legacy flags remain:** `webgpu-spike.flag` — CPU-copy fallback (AHB path) and the A1 full-content overlay; `webgpu-layer.flag`/`webgpu-layer-inline.flag` — debug override; `webgpu-layer-off.flag` — opt-out. Auto mode is the main path; the CPU-copy fallback works (`WGPU_LIMES: ok=1 adapter="Mali-G76 MC4" … readback probes center=(109,131,146,255) corner=(10,13,26) error=""`), but it is not zero-copy and its fps is not the same.
- **Verified on the Moto G60s (Mali-G76 MC4) only**; the Tecno and other devices/GPUs were not tested. 120 fps is the Moto display ceiling; the spread is 106–123 fps; two canvases — 90.8–119.6 fps.
- **Coverage is our test pages and scenarios (I1–I6), not the official WebGPU CTS or the full specification.** No Chrome comparison was made; we make no parity claim with Chrome and do not claim complete WebGPU coverage.
- **The CPU-copy fallback and A1 are separate legacy paths**; the zero-copy layer is not a “complete WebGPU stack” and does not replace D1/WebGL rendering.

### The 0.4.9 performance package and 0.5 regressions

0.5.0 includes the whole 0.4.9 release — speed and fixes only, no new features. The highlights (details in the 0.4.9 notes):

| What | 0.4.8 | 0.4.9 / in 0.5.0 |
|---|---:|---:|
| style-bench total, Moto | 717–815 ms | **401.8–490.1 ms** (median 447; −35…−44%) |
| getComputedStyle | 126.7 ms | **~46–49 ms** (signed phase 46.8–55.6; best 46.9) |
| dom-bench total | 313–330 ms | **260–273 ms** (median 273; third run 307) |
| `Object.freeze`+`seal` | 1668 ms | **100 ms** |
| `sort2` / `reverse` | 2273 / 415 ms | **971–1071 / 11 ms** |
| `sort1` | 4096 ms | **3521–3878 ms** (≤2.8 s target not met) |
| `re.create` | 112–128 ms | **32–38 ms** |
| Built-in Objects | 30.8–33.0 s | **24.4–28.2 s** |
| Test262 | 53,530 / 579 / 2 / 0 | **53,530 / 579 / 2 / 0** |

**Regressions on the merged 0.5 candidate (`feat/0.5-merge-049 @ b9116dbc0a5`):** x500 — **104.1 / 100.3 / 105.2** (median 104.1); in a controlled A/B vs signed 0.4.9 — merged **103.8** (mean 104.3) vs 98.5 (mean 99.7), the ±5–8 fps spread covers the difference; `WEBGL-FENCE` in all 6 runs: `timeouts=0 fallbacks=0`, `gpu_waits=3360/3480`, `cpu_waits=0`. style-bench on merged: the first run after install — 755 ms (a clear outlier: cssText 110.7, getComputedStyle 92.0), then **467.0 / 424.8 / 450.0 / 448.7 / 457.6 / 445.1**, median of valid runs ~449.7 — the upper half of the historical 0.4.9 band (402–490); no clean regression signal. dom-bench: **259.7 / 265.9**. Merged tests: r33-style 51/51, r32-dom 48/48, r23-cssom 52/52, r30-freeze 60/60, r29-regexp 59/59, r22-sort 63/63, r27-remove 37/37, r19-array 133/133, splice 55/55, TA 57/46/66/17. **0 FATAL/SIGSEGV/ANR.**

**Test262 — GO for the merged 0.5 candidate (`b9116dbc0a5`):** full tc39/test262 (54,111) on the host LibJS build: **53,530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT**, process/metadata/harness/runner — 0; with JIT — **53,530 / 579 / 2 / 0**, identical; **0 new failures/timeouts/crashes** vs the 0.4.8 baseline, **0 per-file differences** vs upstream `libjs-data` and ROUND33, **0** between JIT and non-JIT; the 579 FAILED are the same list of known unsupported features. Q1b/Q5a/Q5b, WebGPU IDL, RequestServer/LibWebView/Android are outside Test262 and not compiled in the host build; they are covered by browser/device runs.

### up052: five targeted upstream fixes

0.5.0 includes five cherry-picks (28 files, +771/−96), not a full 2026.52 merge:

- **Session cookies** (`9aeebc8d934`, #18666): session cookies are dropped when a new session starts — a new session does not inherit old session cookies.
- **Scoped cookie changes** (`4a7db4703ff`, #19493): cookie changes are sent only to documents that may actually use them.
- **JIT shape-declare** (`7f3b7a6053c`): the first realm watch of a helper declares shape changes for `REGEXP.test` and `array.splice` — fewer unnecessary JIT cache invalidations; Test262 confirms no regressions.
- **DOMTokenList in Rust** (`66d761ff0d4`): the `DOMTokenList` hooks now point at the Rust bindings (the tail of the classList Q5a work).
- **HTTP connection reuse** (`e49857d050f`, #18792/#19299): RequestServer shares connections under each top-level site.

Their upstream tests came along too (TestCookieJar, cookie-change-events, same-host-iframe-connections, `shared_connections.rs`), but the dedicated host tests from these commits **were not run**: TestCookieJar/LibWebText security/RequestServer do not run on the device; merged Test262 covers the JS part (including JIT shape-declare), not cookies/network. Not included: CSP-prefetch #19485 (no Rust CSP file in our tree), blob-origin #19496 (no Hub architecture), typed-array shape-declare `3765f5cd328` (the required intrinsic is absent), animation/idle callbacks → Rust (8 conflicting files); Generational GC/idle collection untouched. This is a targeted set, not a full 2026.52 port.

### What else we tested

| Check | Result |
|---|---|
| WebGPU I1 (API) | `typeof navigator.gpu = object`, `requestAdapter()` → `GPUAdapter`, `requestDevice()` → `GPUDevice`, `device.queue === queue` — OK |
| WebGPU I2 / I3 / I4 (regressions) | triangle, flat cube, textured cube with texture/depth/readback — OK; readback `MATCH=true` |
| WebGPU I5 (auto, 2 canvases, errors) | auto without flags: 103.3–119.0 fps; 2 canvases: 90.8–119.6 fps; naga diagnostics/errors — OK |
| WebGPU I6 | `device.lost`/`destroy`, error scopes (7 scenarios), `mappedAtCreation`, `writeBuffer` offsets, blend/cull/topology/loadOp/storeOp — OK; 0 crashes; 118.6 fps over 40 s |
| WebGPU CPU-copy fallback / A1 / normal Limes | work; normal page — no layer; 0 errors |
| `r33-style` / `r32-dom` / `r23-cssom` / `r30-freeze` / `r29-regexp` / `r22-sort` / `r27-remove` | **51/51, 48/48, 52/52, 60/60, 59/59, 63/63, 37/37** (merged 0.5) |
| `r19-array` / `splice` / TA | **133/133, 55/55, 57/46/66/17** (merged 0.5) |
| Test262 (JIT and non-JIT) | **53,530 / 579 / 2 / 0**, 0 new, 0 per-file differences |
| x500 + `WEBGL-FENCE` | merged: 104.1 / 100.3 / 105.2; A/B: 103.8 vs 98.5 for 0.4.9; timeouts=0, fallbacks=0; 0 crashes |
| Memory | I6: app PSS 141,523 → 148,072 kB over 12→36 s; `:Compositor` after `device.destroy()` 211,243 kB vs 363,307 kB before destroy (2 canvases, I5); 4750 frames in 40.1 s |

### What is not in 0.5.0

- **No complete WebGPU stack** — see “Honest WebGPU limitations”: one union layer up to 8 canvases, one color attachment, no MSAA/resolve, compute, storage textures/bindings, render bundles, query sets; `rgba8unorm`; `device.lost` only on destroy; no `onuncapturederror`; `mapAsync(WRITE)` and spec copy signatures unsupported; no WebGPU CTS.
- **Q4 callbacks / `find` / `findIndex` / `map` / `filter` are not in** — parked (runtime specialisation was 2–3× slower than the JS builtins; the builtin-intrinsics wave is needed). `sort1 ≤2.8 s`, `getComputedStyle ≤35–40` and the regexp block ≤1.5–1.8 s from the 0.4.9 targets remain unmet; F1-fast numeric was not enabled.
- **Not a full upstream 2026.52 merge:** only 5 cherry-picks (cookies/security, JIT shape-declare, DOMTokenList→Rust, connection reuse); CSP-prefetch, blob-origin, typed-array shape-declare, animation/idle→Rust and Generational GC are not included. The dedicated up052 host tests were not run.
- **No new UI features besides WebGPU:** menu, tabs, settings and Limes Bench are as in 0.4.9. There is no WebGPU UI setting/toggle: auto mode is on by default; `webgpu-layer-off.flag` is a file flag for opting out.
- **No Chrome comparison**; we make no parity claim with Chrome and do not claim complete WebGPU coverage.

## Known limitations

- **WebGPU numbers are Moto G60s (Mali-G76 MC4), 120 Hz only.** Zero-copy 106–123 fps (120-frame windows, merged), 40 s — 118.6 fps (avg 8.43 ms, p95 11.07); two canvases — 90.8–119.6 fps; resize — 113.9 fps. On final signed 0.5.0: without recording — up to 120 fps (i5-test, 118–120 after warm-up; two canvases 95.5–105.6), with screen recording — 52.9–79.3 fps (cube, first run) and 62.4–91.9 fps (two canvases). Recording and the first run lower the fps; 120 fps is the Moto display ceiling. Other GPUs/devices were not tested. Coverage is our I1–I6 pages, not WebGPU CTS.
- **WebGPU limits:** one union layer up to 8 canvases, auto mode only; black gaps between non-adjacent canvases; overlaps by `canvas_id`; one color attachment; no MSAA/resolve, compute, storage, render bundles, query sets, timestamps; format `rgba8unorm` only; `mapAsync(WRITE)` and partial `mappedAtCreation` unsupported; `copyTextureToBuffer` is the I4 signature, no `copyBufferToTexture`; `device.lost` only on `destroy()` (real device loss not detected, `GPUDeviceLostInfo` a plain object); errors outside a scope do not reach `onuncapturederror`; scopes are not nested stacks; OOM not provoked; synchronous mailbox requests require a running layer; `device.destroy()` does not kill the canvas textures/layer; VM teardown on leaving the page is not done.
- **The A1 layer and legacy flags remain:** `webgpu-spike.flag` — CPU-copy fallback/A1 overlay (not zero-copy), `webgpu-layer.flag`/`webgpu-layer-inline.flag` — debug override, `webgpu-layer-off.flag` — opt-out. Auto mode is the main path.
- **0.5 regressions are from the merged candidate `b9116dbc0a5`:** x500 A/B 103.8 vs 98.5 for 0.4.9 (±5–8 fps spread); style-bench merged — first run 755 ms (outlier after install), then 424.8–467.0, median ~450; dom 259.7 / 265.9; tests green, 0 crashes. That is the candidate on which WebGPU/regressions ran, not the final 0.5.0 commit; the final build is that code plus the bump and I6 (see Upgrade notes and the build report).
- **Test262:** GO for candidate `b9116dbc0a5` (54,111: 53,530 / 579 / 2 / 0; JIT = non-JIT; 0 new; 0 differences). Test262 is ECMAScript only; WebGPU, Q1b/Q5a/Q5b, LibWebView/RequestServer/Android are not covered; host x86_64, not Android; the 579 FAILED are known unsupported features, not regressions. Host tests from up052 (TestCookieJar, security, shared_connections) were not run.
- **0.4.9 performance package:** style-bench 401.8–490.1 (median 447) against a 717–815 baseline; one build varies 402–490; `dom-bench` 260–273 in two of three runs, third 307 (median 273); `getComputedStyle` ~46–49 (signed phase 46.8–55.6; best 46.9; ≤35–40 target not met); `sort1` 3521–3878 (≤2.8 s target not met); `re.create` −70%, but `exec`/`replace` are noise and the regexp block ≤1.5–1.8 s target is not met. No Chrome comparison was made in this round; no parity claim.
- **Moto only.** The Tecno was not touched in this round. **izzy APK — per the build status:** see Upgrade notes; if it was not launched on a device, only `apksigner`/`aapt2` checked it. PSS was measured in I4/I6 (app PSS 141–148 MB; `:Compositor` 211 MB after destroy vs 363 MB before); no soak longer than 40 s; leaks were not separately investigated.
- **Q4 callbacks/find/findIndex/map/filter** are parked; 0.4.9 native find and F1-fast numeric are not in. Functional limitations of 0.4.5–0.4.9 remain: Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, translation requires GMS, PWA without push/background sync/WebAPK, TenVault read-only. Everything from 0.4.9 (including the Test262 fix), 0.4.8, 0.4.7, 0.4.6 and 0.4.5 is preserved.
- **Unofficial build.** Limes 0.5.0 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative and not an official Ladybird release.

## Upgrade notes

- **Standard APK:** `limes-0.5.0-arm64.apk` — 95,182,993 bytes (90.8 MiB), versionName `0.5.0`, versionCode **40**, SHA-256 `9ecfabe808e659312b6b2c77cefeacb55bfdfd658d03fe109c5fbbca12fe1222`. Built-in updater.
- **izzy build:** `limes-0.5.0-izzy-arm64.apk` — 95,182,521 bytes (90.8 MiB), versionName `0.5.0-izzy`, versionCode **1036**, SHA-256 `c40964e6ccec85a59147c2c3e671345c978def00d07576148556c48c565f3305`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid. **The izzy APK was not launched on a device** — only `apksigner verify` and `aapt2 dump badging`.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); package `tech.tenlux.ladybird` is unchanged, so 0.5.0 installs over 0.4.9 (and 0.4.8) with data kept.
- **Updater manifest:** `https://tenlux.tech/limes/latest.json` (canonical) and `https://tenlux.tech/ladybird/latest.json` (legacy URL, kept working) point to 0.5.0 (versionCode 40).
- **What is inside:** 0.5.0 release builds are JIT builds with production defaults; there are no new user settings or flags: WebGPU auto mode and all optimisations are on by default. Sources: branch `release/0.5.0`, commit `810c09cadd98368f915e495584f5eb77b3be3465`. Build: standard `BUILD SUCCESSFUL` 6m 42s (402 s), izzy 1m 09s (70 s); JIT ON in both CMake caches; 21 commits from `release/0.4.9`, 99 files, +5935/−106; parent — `feat/0.5-merge-049 @ 626e8053f60` (WebGPU I5+I6 on top of merge `b9116dbc0a5`).
- **Links:** site — [tenlux.tech/limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page — [tenlux.tech/limes/release-0.5.0](https://tenlux.tech/limes/release-0.5.0/); GitHub — [release v0.5.0](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.0); public benchmarks — [Limes Bench](https://tenlux.tech/limes/lab/); changelog — [changelog.json](https://tenlux.tech/limes/changelog.json).
- **Thanks** to everyone who tested the night builds, ran the WebGPU pages and sent reports: 0.5.0 is the result of many runs on a real device. WebGPU in Limes keeps evolving; the limitations above are an honest map of what already works and what is 0.5.x work.
- **Unofficial build:** Limes 0.5.0 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative.

## Checksums
- `limes-0.5.0-arm64.apk` — 95,182,993 bytes, versionCode 40, versionName 0.5.0, SHA-256 `9ecfabe808e659312b6b2c77cefeacb55bfdfd658d03fe109c5fbbca12fe1222`.
- `limes-0.5.0-izzy-arm64.apk` — 95,182,521 bytes, versionCode 1036, versionName 0.5.0-izzy, SHA-256 `c40964e6ccec85a59147c2c3e671345c978def00d07576148556c48c565f3305`.
