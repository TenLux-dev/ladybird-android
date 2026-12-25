# Limes 0.5.2 — menu zoom, Recently closed and WebGPU onuncapturederror

Patch release of 25 December 2026 for Limes 0.5.1. Three new things: **page zoom in the menu** — "ZOOM: N%", Zoom in, Zoom out, Reset zoom (100%), 10% steps, 50–300% bounds, per-tab; **Recently closed** — a list of closed tabs with reopen, clear and persistence across restarts; **WebGPU `GPUDevice.onuncapturederror`** — unhandled errors outside a scope now arrive as an event (`event.error.message`), and nested scopes work. The site gets an English audit landing at `/audit/?lang=en`. 0.5.1 (6-thread updater, markdown, Q4 JIT slice) is included.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

**How we measured.** Moto G60s (Mali-G76 MC4, 1080×2460, 120 Hz), JIT ON, production defaults. QA — on vc41 candidates (0.5.1+zoom / +recent / +A1); the final 0.5.2/vc42 is the same code plus the bump and the QA-052 smoke. The Tecno was not touched.

## What's new in 0.5.2

| What | Result |
|---|---|
| Zoom in the menu | **50–300%**, 10% steps, per-tab, disabled at the limits; 100→300, 300→50, reset→100; RU/EN |
| Recently closed | **DATA → after History**; reopen in a new tab, persistence, dedupe, Clear list, empty state; limit 25 |
| WebGPU `onuncapturederror` | demo **PASS 7/7**; `.error.message`, `addEventListener`, nested scopes, render+readback; no handler — no crash |
| Regressions | r32-dom **48/48**, r33-style **51/51**, all 13 pages; x500 **106.5 / 103.7 / 103.6**, FENCE clean; 0 crashes* |

\* Known pre-existing PW-138 — see Limitations; final QA-052 — 0 crashes.

## Zoom in the menu

In the main menu, between Navigation and Data, there is a **"ZOOM: N%"** section (RU "МАСШТАБ: N%"): Zoom in (+10%), Zoom out (−10%), Reset zoom (100%) (RU "Увеличить", "Уменьшить", "Сбросить масштаб (100%)"). At **50%** and **300%** the corresponding button is disabled (tap is a no-op); at 100% the reset button is disabled. Zoom applies to the active tab and really scales the page: `iw 432@100 → 392@110 → 288@150 → … → 864@50`, `dpr 2.5 → 3.75@150 → 1.25@50`; reset → 432/2.5.

**Per-tab:** tab1 150% → a new tab 100% → tab2 130% → switching to tab1 shows 150%, back to tab2 shows 130%. The section is present on the start page of a new tab (100%, Zoom in works). Rotation does not reset zoom (portrait 110% → landscape → portrait 110%). RU/EN verified by switching the language.

**WebGPU under zoom** (`webgpu-i5-test.html`): @100% — auto zero-copy; **@130%** — rect 1365×845, the canvas stays in place, HUD **120.6 fps**, layer stats 95–118, `readback=done`; **@150%** — stats 91–94 fps, rAF 120, readback done; reset→100 ~102 fps. 0 crashes.

**Fixed during QA:** a double `%` in "Reset zoom (100%%)" (r1); desync after reload/navigation (page 100%, menu 150%) → rev3 resets `currentZoom` on a new document/reload/navigation. Result: **zoom is per-tab/per-document**, reset to 100% on reload/navigation; per-host persistence is possible future work, not in 0.5.2.

**Caveat:** pinch→menu sync is **not automated on the device** (adb `input` is single-finger; multitouch without root is unavailable). Code review: pinch and the menu write the same `currentZoom` and call `setZoomLevel`, the menu reads `zoomPercent`; after rev3 a new document resets zoom to 1.0 for pinch too. We recommend a quick pinch smoke at acceptance.

## Recently closed

**Where.** Menu → **DATA** → **Recently closed** (RU "Недавно закрытые"), right after History (`ic_history`). Sheet "RECENTLY CLOSED": title + "domain · time" ("just now", "N min ago"; RU "только что", "N мин назад"), latest closed on top. Empty state: "No recently closed tabs yet…" (RU "Пока пусто. Закройте вкладку — она появится здесь."), without Clear list.

**What it does.** Tap → the page opens in a **new tab**, the sheet closes, the entry disappears. Closing via ×/menu, Close all tabs (including the active one) and the last tab (window.close → onClosed → closeTab → finish) all land in the list. The list survives force-stop/relaunch (`commit()` instead of `apply()`). **Dedupe by URL**: a URL closed twice is one row on top; reopen removes the entry, closing again brings it back. **Clear list** empties it; after reopening the sheet — the empty state. The **25**-entry limit is by code (no UI run with 25+ closures). Private tabs and the start page are not recorded; only http(s). RU/EN and dark/light themes verified.

**Fixed in rev2:** close-all lost the active tab (now it is also recorded); `apply()` → `commit()` so the last tab survives `finish()`.

**PW-138 — a pre-existing crash (not a regression).** In one long run (≈15 min of heavy tab work) there was 1 `SIGTRAP`: `ak_verification_failed` → `VERIFICATION FAILED: m_ref_count at AK/RefCounted.h:51`, stack `WebViewImplementationNative::evaluate_javascript` / `m_js_result_timer`. The PW-138 code (`b5edda25cd7`, 0.4.x) was not changed by the zoom/recent diff (recent — 4 Kotlin/strings files, zoom — Kotlin/strings/drawable). 4 reproduction attempts did not reproduce it; the crash buffer is empty after restart. Separate ticket; not fixed in 0.5.2.

## WebGPU: onuncapturederror

**What was added.** `GPUDevice.onuncapturederror` and `addEventListener('uncapturederror')`: validation/OOM/internal errors **outside** an error scope (or not handled by one) are delivered as a `GPUUncapturedErrorEvent` with `.error` (`.error.message`). Nested `pushErrorScope`/`popErrorScope` work: the error goes to the nearest matching scope. 7 files, +183/−13 (WebGPU Rust bindings, IDL, new `gpu_uncaptured_error_event.rs`); the key fix of the last iteration — `GetTheParent for GPUDevice` → `None` (like EventSource/ServiceWorkerContainer), otherwise the event loop died after the first error.

**Demo `webgpu-051-uncaptured.html`: PASS 7/7** (auto, no flags):
- **T1** scope + invalid op + pop → `GPUError`, uncaptured 0;
- **T2** invalid op outside a scope → `onuncapturederror`, `event.error.message` — validation;
- **T3** `addEventListener('uncapturederror')` — the listener fires, `.error.message` present;
- **T4/T5** nested scopes: validation×2 → inner GPUError, outer null; validation outside + internal inside → inner null, outer GPUError(validation); uncaptured 0;
- **T6** render + readback → `readback=MATCH`, uncaptured 0 (triangle in the zero-copy canvas, HUD 119.9 fps);
- **T7** no handler, invalid op outside a scope → no throw, 0 events, canvas alive.

**Honest caveats:** (1) one invalid operation may produce **2 events** — encoder-level and submit/queue-level (each delivered exactly once); (2) **stale delivery**: errors that occurred before the handler was set remain in the VM log and are delivered on the next drain (or go to the next `popErrorScope`); (3) `event.error` is a single `GPUError` without subclasses; the `new GPUUncapturedErrorEvent` constructor is not exposed; `preventDefault`/`cancelable` were not claimed or tested; (4) VM errors outside a scope are dispatched at the end of `submit()`/`popErrorScope()`, not immediately; (5) the demo tests **validation**; OOM/internal use the same mechanism and were not forced (T5 tests the internal filter on a validation error); (6) auto mode was tested without `webgpu-layer.flag`; the legacy flag layer was not re-run separately on rev4.

**Final QA-052 (0.5.2/vc42):** A1 **PASS 7/7** (auto, no flags; T2/T3 — 2 events per operation), i6 error scopes as baseline, i5/i4 OK, zoom 100→110→reset, recent reopen OK; **r32-dom 48/48, r33-style 51/51**, r19-array 133/133, r22-sort 63/63, r23-cssom 52/52, r27-remove 37/37, r29-regexp 59/59, r30-freeze 60/60, splice 55/55, TA 57/46/66/17, webgl-texbuf 17/17; all 13 pages; **x500 106.5 / 103.7 / 103.6** (all ≥103); `WEBGL-FENCE` clean in all 3; **0 FATAL/SIGSEGV/ANR**; izzy install/launch — OK.

## Limitations and known gaps

- **Zoom is per-tab/per-document:** reload/navigation reset it to 100% (and the menu follows); per-host persistence is not included. Pinch→menu is **code-reviewed, not tested by finger** (adb has no multitouch); we recommend a pinch smoke at acceptance. 10% step, 50–300% bounds.
- **Recently closed:** the 25-entry limit is by code (no UI run with 25+); dedupe by URL verified; the "List cleared" toast is by code (not in ui-dump); the title is the last known tab title.
- **PW-138 — pre-existing:** 1 `SIGTRAP` (`m_ref_count`, `evaluate_javascript`/`m_js_result_timer`) in a long recent run; not from the 0.5.2 diff; 4 repro attempts failed; separate ticket; not fixed in 0.5.2. All other runs — 0 crashes/FATAL/ANR.
- **WebGPU A1:** 2 events per invalid op; stale delivery before a handler; single `GPUError` class; constructor not exposed; `preventDefault`/`cancelable` not claimed; OOM/internal not forced; dispatch at the end of `submit()`/`popErrorScope()`; validation only; legacy flag not re-run. Other WebGPU 0.5.0 limitations are unchanged (see 0.5.0 notes).
- **x500:** final QA-052 — **106.5 / 103.7 / 103.6** (all ≥103); `WEBGL-FENCE` clean; 0 crashes.
- **Base:** 0.5.2 = 0.5.1 + zoom + recently closed + A1; no separate updater/markdown/Q4 changes in 0.5.2. Host Test262 JIT 0.5.2: **53,530 / 579 / 2 / 0**, per-file diff 0. No Chrome comparison; no parity claim.
- **Coverage:** Moto G60s (Mali-G76 MC4) only; the Tecno was not touched; PSS/long soak were not measured. Functional limitations of 0.4.5–0.5.1 remain (Ozon antibot, no Widevine/DRM, signed Mozilla XPI only, GMS for translation, PWA without push/background sync/WebAPK, TenVault read-only).
- **Unofficial build.** Limes 0.5.2 is an unofficial build based on the Ladybird engine (BSD-2-Clause); not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Upgrade notes

- **Standard APK:** `limes-0.5.2-arm64.apk` — 95,223,277 bytes (95.2 MB), versionName `0.5.2`, versionCode **42**, SHA-256 `80bc5ac46fb6326977db956c683e9188f8d5b38fb799cfa6ff03e3c1dd1af549`. Built-in 0.5.1 updater (6 threads, resume, mirrors, MB/s and ETA).
- **izzy build:** `limes-0.5.2-izzy-arm64.apk` — 95,222,785 bytes (95.2 MB), versionName `0.5.2-izzy`, versionCode **1038**, SHA-256 `afcd72f0eceb189abcff8cbb89173ffaa71d6498ce0fe02c537f08f0aee8f55a`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid. Signed with TenLux; **verified on the Moto (QA-052):** `install -r` over the standard build → vc1038/0.5.2-izzy, launch OK (tab restored); no feature run on izzy.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); package `tech.tenlux.ladybird` is unchanged, so 0.5.2 installs over 0.5.1 (and 0.5.0) with data kept.
- **Manifest:** `https://tenlux.tech/limes/latest.json` (`url` — site primary `https://tenlux.tech/limes/download/limes-0.5.2-arm64.apk`, `apk.mirrors` — GitHub asset, `izzy.mirrors`, `notes_url`/`changelog_url` on the site) and `https://tenlux.tech/ladybird/latest.json` point to 0.5.2 (vc42); the 0.5.1 updater follows `mirrors` when the primary is unavailable.
- **What is inside:** 0.5.2 is a JIT build with production defaults; no new settings or flags. Sources: branch `release/0.5.2`, commit `04679ec94913606c385b0f9546d62514167b61ab` (`755d137d55b` → zoom `d70618c1912` → recent `a916a4c38e5` → A1 `b2703575827` → bump; 17 files, +502/−15). Build: standard 409 s, izzy 81 s; `apksigner` OK for both; `aapt2`: 42/0.5.2, 1038/0.5.2-izzy; JIT ON; host Test262 JIT — 53,530 / 579 / 2 / 0, per-file diff 0.
- **Links:** site — [tenlux.tech/limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); release page — [tenlux.tech/limes/release-0.5.2](https://tenlux.tech/limes/release-0.5.2/); GitHub — [release v0.5.2](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.2); benchmarks — [Limes Bench](https://tenlux.tech/limes/lab/); changelog — [changelog.json](https://tenlux.tech/limes/changelog.json).
- **On the site:** English audit landing — [tenlux.tech/audit/?lang=en](https://tenlux.tech/audit/?lang=en) (RU — [/audit/](https://tenlux.tech/audit/)); live check 68/68 PASS.

## Checksums
- `limes-0.5.2-arm64.apk` — 95,223,277 bytes, versionCode 42, versionName 0.5.2, SHA-256 `80bc5ac46fb6326977db956c683e9188f8d5b38fb799cfa6ff03e3c1dd1af549`.
- `limes-0.5.2-izzy-arm64.apk` — 95,222,785 bytes, versionCode 1038, versionName 0.5.2-izzy, SHA-256 `afcd72f0eceb189abcff8cbb89173ffaa71d6498ce0fe02c537f08f0aee8f55a`.
