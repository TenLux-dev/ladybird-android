# Limes 0.6.1 — new Ladybird 2026.54-dev engine, zero-copy GPU presentation and a batch of fixes

**Limes 0.6.1 (1 January 2027)** moves the Android port to the fresh upstream master **Ladybird 2026.54-dev**. Everything from 0.6.0 is still here — Ether radio with playlist and widget, the new start page, Velvet/Paper themes, compact settings, tabs and groups, bookmarks, history, downloads, find-in-page, translate and Reader, WebGL 2.0 — plus zero-copy GPU presentation, faster lab scenes and a batch of fixes from a day of heavy QA.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

**How we measured.** Moto G60s (Android 12, Mali-G76, 120 Hz) and Tecno KL7 (Android 14, MT6789, 60 Hz), JIT ON. A broad sweep on the Moto (189 lines) + a regression checklist on the Tecno; reports — `THIN-2B-RESULT`, `WAVE5-FINAL-THIN-ACCEPTANCE`, `THIN-PRERELEASE-QA`, `THIN-KNOWN-BUGS-REGRESSION`, `ROTATION-BLANK`, `TEXT-SELECTION-HIGHLIGHT`, `RADIO-BOTTOM-BAR`, `GPU-FALLBACK-FIX`, `ZC106-EDIT-AUTOPLAY`, `STARTUP-CRASH-HISTORY`. QA and regression ran on builds zc9zj…zc9zj-12; the final `zc9zj-13` (HEAD `233669a67`, C7 PASS) is the same code + the 0.6.1/vc89 (izzy vc1089) version bump, with no separate full run on it.

## Engine and graphics

- **New base: upstream master 2026.54-dev** (`d9c95e6553`). The Android port is re-based on the fresh upstream: video, audio, camera, microphone, WebGL 2.0 and default-deny seccomp are all back and verified on Moto and Tecno. This is not a cosmetic bump: the port now rides the current master, so further fixes can be brought over from it.
- **GPU zero-copy presentation on by default (standard flavour):** compositor frames go to the screen through a Vulkan swapchain and AHardwareBuffer **without an extra copy**; on GPU-context loss it falls back to CPU automatically (`gpu-compositor-off.flag` forces CPU). **izzy stays CPU-by-default**, as before. In everyday use this means less work per frame: smoother scrolling and animations.
- **GPU painting** with damage-limited readback; faster in animations and scrolling; the CPU path stays as fallback.
- **Lab numbers (Moto G60s, JIT ON):** 1500 animated circles — **117–118 fps**; cssText — **38–39 ms**; Q1 total — **355** vs 447 in 0.6.0 (lower is better); CPROF — **118.5**; 600 elements — 24.8, elements — 15.3–15.6 (unchanged). Synthetic tests; real-site gains are more modest — we won't promise “2× faster”.

## Video, audio, camera

- **H.264 on Tecno (MT6789/KL7) — FFmpeg by default:** stable frame order (**0 backward** at 720p30, 1080p30 and 1080p60), tails intact; HEVC on MTK — FFmpeg too. **Hardware H.264 is opt-in** via `video-h264-hw.flag` (vendored `tenlux-mediacodec` with fixed PTS ordering). Moto stays on MediaCodec H.264.
- **PiP:** video PiP (wide/tall, enter/exit, controls, expand) and Ether audio PiP; tall-PiP on Tecno uses the explicit `pip-active.flag`; silent `video-test` does not enter PiP — by design.
- **Audio:** AAudio 48 kHz stereo; MP3/AAC in Ether and on pages; video audio and AAC streams verified on both devices.
- **Camera:** real Camera2 (not synthetic): 6 cameras listed, camera picker in the system resolution, orientation-aware rotation, 640×480@30 preview; microphone — AAudio record 48 kHz mono.
- **Security:** seccomp default-deny in WebContent (0 `SANDBOX VIOLATION` in tested flows); #19920 (extension URL Referer) and #20378 (HSTS trailing dot) retained.

## Ether radio

- **Track in the home/start widget (ICY)** + **live equalizer** (90 ms animation, freezes on pause/off-screen). In 0.6.0 the widget only showed station/status — now you can see what is playing.
- **Single radio owner:** a second tab/page does not play over the first — a new `select/play` takes ownership and the old page stops (≤1 s).
- **Widget autoplay ~1.5 s** (was 3–5 s): a synthetic tap in the header instead of a 3.2 s wait; measured 1.54 s from ▶ to sound.
- **Playlist:** radio URLs, local tracks (SAF), remove any station, “Restore default stations”, persisted playlist — as in 0.6.0.
- **The bottom bar no longer covers the player:** the mini-player (⏮ ▶/‖ ⏹ ⏭) and the Playlist sheet (including “Restore default stations” and the “+ Radio link” form) now end **above the address bar**; when the bar auto-hides they use the full screen again (`--limes-bottom`). Verified on Moto and Tecno: buttons and the form sit above the bar, after hiding the bar the inset → 0.
- **History:** Menu → History opens the history screen (tab session history, or global visits with “Clear history” when the tab has none).
- Ether PiP 16:9, 2×1 home widget, 2×1/2×2/1×1 start-page card — as in 0.6.0.

## Fixes

- **Text selection:** long-press opens the menu (“Copy selection” / “Translate selection”), and the **blue highlight is now visible** — while holding, after closing the menu and with “Select all”. Root cause found: the engine was created with an empty theme (alpha 0 selection colours); visible defaults are substituted. **No drag handles yet** — upstream mobile handles were not ported to thin (a separate post-release task).
- **Rotation without a black screen:** pages present their first frame in **0.25–0.6 s** (was 3–5 s) and the start page is no longer blank; works in GPU mode for both. Verified: Tecno — 0.25 s, Moto — 0.60 s; rotating the start page and a page keeps GPU active, no `failed` flag.
- **GPU fallback:** removed a false GPU-context loss caused by `GONE` on the present SurfaceView (it wrote `gpu-compositor-failed.flag` and disabled GPU until restart); the SurfaceView stays alive under the start page, and a fresh start has GPU active from the first frame.
- **Home button & singleTask:** `launchMode=singleTask` (no more 4× LadybirdActivity); Home always returns to the start page (it could silently do nothing); works after radio/PiP/background.
- **“Half address bar”:** a spurious `fullscreen=false` from pages no longer recalculates insets — the bar is not clipped.
- **Start page:** edit mode no longer gets stuck after “Edit → Add widget → Ether 2×1 → Done”; catalog → Back leaves the normal start page.
- **Misc:** tapping the page after auto-hide reveals the full bar; find-in-page closes cleanly; History — see above; video-PiP expand works.

## QA: what was checked and what was not

- **Broad Moto sweep (189 lines, q4-qa):** PASS — start page/catalogue/widgets, “Ether”/player/ICY/equalizer/PiP, tabs/switcher/closing/private/counter, bookmarks, downloads, find, compact settings + version, themes (“Velvet”) + persistence, WebGL 2.0, camera prompt, `video-test`, tab session after force-stop (3 tabs restored), video-PiP only with sound (muted does not enter — by design), selection. **0 user FATAL/ANR** in the tested flows (the only artefact is a `SecurityException` in WebContent during a forced `pm clear` — not a user crash).
- **Regression checklist on Tecno (lead) + targeted runs:** selection highlight (long-press, after Back, “Select all”), widget autoplay 1.54 s, edit-stuck, page/start-page rotation, GPU fallback, History, video-PiP with sound, player buttons and Playlist above the address bar, the “half address bar” does not reproduce. **0 FATAL** in those runs.
- **QA/regression ran on builds zc9zj…zc9zj-12; the final `zc9zj-13` (vc89, HEAD `233669a67`, C7 PASS) is the same code + the version bump, with no separate full run.**
- **Not covered** (honest list): back/forward/reload/`_blank`, Share, Translate, site permissions, Desktop site, Reader, Dark theme for sites, Tests, YouTube, file download, camera preview/mic, PiP wide/tall/rotate, rotation in fullscreen/video/IME, listening to audio by ear, airplane mode, theme matrix; light “Paper”/“Velvet” on the new screens was not screenshotted separately; pasting “Copy selection” into the URL bar was not confirmed instrumentally.

## Honest leftovers

- **No selection drag handles:** 0.6.1 has only the visible highlight and the menu (long-press / “Select all”). Upstream mobile handles were not ported to thin; start/end handles and drag selection are planned for the next update (a separate task, not a 0.6.1 blocker).
- **Rare startup crash in `SettingsObserver`/`RequestServer`:** seen once after a long test run (SIGSEGV during WebView init when the helper did not respond in time); **0/8** repeated force-stop→start did not reproduce it; “Continue” recovers. A separate ticket, not a blocker.
- **Find-in-page:** closing sometimes shows a **~2 s black frame** before repaint.
- **Ether:** Back from the radio page opened via the start-page card goes to the previous page rather than the start page (1st Back — no visible change, 2nd — previous page); the radio page opened via the card has no bottom bar/URL (full screen; via ▶ it has the bar); the station list has no logos (logos are in the widget/mini-player); a hidden WebView context menu may appear after a swipe on the start page — P3, in progress.
- **Video:** **1080p30/60 frame order is not confirmed by probe** (64×36 fingerprint aliases; HW opt-in only); the **HW EOS tail is non-deterministic** (HW is not the default); A/V sync was not instrumented. The Tecno default is FFmpeg H.264 (0 backward at 720p30/1080p30/1080p60) — the verified path; HW is experimental opt-in.
- **QA:** broad but not complete — see the uncovered list above; there was no full run on the final `zc9zj-13`.
- **Misc:** `ladybird-assets.zip` is not committed (in the working tree); `uiautomator dump` after edit transitions can be stale (not an app bug — check screenshots); the old `/reviews` pages on the site have no captcha (not the app).

## Builds & install

| | standard | izzy |
|---|---|---|
| APK | `limes-0.6.1-arm64.apk` | `limes-0.6.1-izzy-arm64.apk` |
| Size | **101 872 300 B** | **101 872 064 B** |
| SHA-256 | `8bda9e2e55d7d1687237e586569b63ce7984ad6338a423a5def172cbc9a02ec9` | `ef7231b5e719c9bd1d9d4c4ed3602429dd0c835b58763e01d9c754e1ebb777dc` |
| versionName / versionCode | **0.6.1 / 89** | **0.6.1 / 1089** |

- **standard** — with the built-in updater; **izzy** — no updater, for IzzyOnDroid (CPU mode by default). Final build — `zc9zj-13` (HEAD `233669a67`, C7 PASS); functional code — `zc9zj-12` (`a318bb40c`) + the 0.6.1/vc89 (izzy vc1089) version/number bump. Source APKs: `migration/Limes-thin-vc89-gpuhard-061.apk` (std) and `migration/Limes-thin-izzy-vc1089-gpuhard-061.apk` (izzy); release assets — `limes-0.6.1-arm64.apk` / `limes-0.6.1-izzy-arm64.apk`.
- TenLux signature, package `tech.tenlux.ladybird`, Android 11+ (minSdk 30, targetSdk 35), arm64-v8a. `install -r` over 0.6.0/0.6.1-rc with the same signature keeps data. Settings shows the version as `0.6.1 (2026.54-dev) · vc89`.
- **Links:** site — [tenlux.tech/limes](https://tenlux.tech/limes/); release page — [tenlux.tech/limes/release-0.6.1/](https://tenlux.tech/limes/release-0.6.1/) (EN: [tenlux.tech/limes/en/release-0.6.1/](https://tenlux.tech/limes/en/release-0.6.1/)); GitHub release — [v0.6.1](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.6.1) (placeholder: the release is not created yet); changelog — [changelog.json](https://tenlux.tech/limes/changelog.json); benchmarks — [Limes Bench](https://tenlux.tech/limes/lab/). UTM for VK — `limes_061`.

## Checksums

- `limes-0.6.1-arm64.apk` (standard, vc89) — **101 872 300 B**, SHA-256 `8bda9e2e55d7d1687237e586569b63ce7984ad6338a423a5def172cbc9a02ec9`.
- `limes-0.6.1-izzy-arm64.apk` (izzy, vc1089) — **101 872 064 B**, SHA-256 `ef7231b5e719c9bd1d9d4c4ed3602429dd0c835b58763e01d9c754e1ebb777dc`.
- Verified: `Get-FileHash` + `sha256sum`, `aapt2 dump badging` (`versionCode 89/1089`, `versionName 0.6.1` / `0.6.1-izzy`, minSdk 30, targetSdk 35, arm64-v8a), TenLux signature (`340eca92…f917`).
