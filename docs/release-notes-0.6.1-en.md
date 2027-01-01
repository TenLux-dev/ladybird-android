# Limes 0.6.1 — new Ladybird 2026.54-dev engine, zero-copy GPU presentation and a batch of fixes

**Limes 0.6.1 (1 January 2027)** moves the Android port to upstream master **Ladybird 2026.54-dev**. Everything from 0.6.0 stays — Ether radio with playlist and widget, the new start page, Velvet/Paper themes, compact settings, tabs and groups, bookmarks, history, downloads, find-in-page, translate and Reader, WebGL 2.0 — plus speed work and a batch of fixes.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

## Engine and graphics

- **New base: upstream master 2026.54-dev.** The Android port is re-based on the fresh upstream: video, audio, camera, microphone, WebGL 2.0 and default-deny seccomp in WebContent are all in place.
- **GPU zero-copy presentation on by default (standard flavour):** compositor frames go to the screen through a Vulkan swapchain and AHardwareBuffer without an extra copy; on GPU-context loss the browser falls back to CPU automatically (`gpu-compositor-off.flag` forces CPU). **izzy stays CPU-by-default**, as before. In everyday use this means less work per frame: smoother scrolling and animations.
- **GPU painting** with damage-limited readback; the CPU path stays as fallback.
- **Lab numbers (Moto G60s, JIT ON):** 1500 animated circles — **117–118 fps**; cssText — **38–39 ms**; Q1 total — **355** vs 447 in 0.6.0 (lower is better); CPROF — **118.5**; 600 elements — 24.8, elements — 15.3–15.6 (unchanged). Synthetic tests; real-site gains are more modest — we won't promise “2× faster”.

## Video, audio, camera

- **H.264 on Tecno (MT6789/KL7) — FFmpeg by default:** stable frame order (0 backward at 720p30, 1080p30 and 1080p60), tails intact; HEVC on MTK — FFmpeg too. **Hardware H.264 is opt-in** via `video-h264-hw.flag`; Moto stays on MediaCodec H.264.
- **PiP:** video PiP (wide/tall, enter/exit, controls, expand) and Ether audio PiP; tall-PiP on Tecno uses the explicit `pip-active.flag`; silent `video-test` does not enter PiP — by design.
- **Audio:** AAudio 48 kHz stereo; MP3/AAC in Ether and on pages; video audio and AAC streams verified on both devices.
- **Camera:** real Camera2 (not synthetic): 6 cameras listed, camera picker in the system resolution, orientation-aware rotation, 640×480@30 preview; microphone — AAudio record 48 kHz mono.
- **Security:** seccomp default-deny in WebContent.

## Ether radio

- **Track in the home/start widget (ICY)** + **live equalizer** (90 ms animation, freezes on pause/off-screen). In 0.6.0 the widget only showed station/status — now you can see what is playing.
- **Single radio owner:** a second tab/page does not play over the first — a new `select/play` takes ownership and the old page stops (≤1 s).
- **Widget autoplay ~1.5 s** (was 3–5 s): a synthetic tap in the header instead of a 3.2 s wait; measured 1.54 s from ▶ to sound.
- **Playlist:** radio URLs, local tracks (SAF), remove any station, “Restore default stations”, persisted playlist — as in 0.6.0.
- **The bottom bar no longer covers the player:** the mini-player (⏮ ▶/‖ ⏹ ⏭) and the Playlist sheet (including “Restore default stations” and the “+ Radio link” form) now end **above the address bar**; when the bar auto-hides they use the full screen again. Verified on Moto and Tecno.
- **History:** Menu → History opens the history screen (tab session history, or global visits with “Clear history” when the tab has none).
- Ether PiP 16:9, 2×1 home widget, 2×1/2×2/1×1 start-page card — as in 0.6.0.

## Fixes

- **Text selection:** long-press opens the menu (“Copy selection” / “Translate selection”), and the **blue highlight is now visible** — while holding, after closing the menu and with “Select all”. Root cause found: the engine was created with an empty theme (alpha 0 selection colours); visible defaults are substituted. **No drag handles yet** — see Known limitations.
- **Rotation without a black screen:** pages present their first frame in **0.25–0.6 s** (was 3–5 s) and the start page is no longer blank; works in GPU mode for both. Verified: Tecno — 0.25 s, Moto — 0.60 s; rotating the start page and a page keeps GPU active, no `failed` flag.
- **GPU fallback:** removed a false GPU-context loss caused by `GONE` on the present SurfaceView (it wrote `gpu-compositor-failed.flag` and disabled GPU until restart); the SurfaceView stays alive under the start page, and a fresh start has GPU active from the first frame.
- **Home button & singleTask:** `launchMode=singleTask` (no more 4× LadybirdActivity); Home always returns to the start page (it could silently do nothing); works after radio/PiP/background.
- **“Half address bar”:** a spurious `fullscreen=false` from pages no longer recalculates insets — the bar is not clipped.
- **Start page:** edit mode no longer gets stuck after “Edit → Add widget → Ether 2×1 → Done”; catalog → Back leaves the normal start page.
- **Misc:** tapping the page after auto-hide reveals the full bar; find-in-page closes cleanly; History — see above; video-PiP expand works.

## Known limitations

- **No drag handles for text selection yet:** 0.6.1 has the visible highlight and the menu (long-press / “Select all”). Draggable start/end handles are not part of this release.
- **Rare startup crash:** seen once after a very long session; repeated restarts did not reproduce it; “Continue” recovers.
- **Find-in-page:** closing sometimes shows a **~2 s black frame** before repaint.
- **Ether:** Back from the radio page opened via the start-page card goes to the previous page rather than the start page; a radio page opened via the card has no bottom bar/URL; the station list has no logos (logos are in the widget/mini-player).
- **Video:** hardware H.264 is experimental opt-in; on Tecno the default FFmpeg H.264 path is the recommended one; A/V sync is not instrumented.
- **Themes:** light “Paper”/“Velvet” variants on the newest screens were not reviewed separately.

## Builds & install

| | standard | izzy |
|---|---|---|
| APK | `limes-0.6.1-arm64.apk` | `limes-0.6.1-izzy-arm64.apk` |
| Size | **101 872 300 B** | **101 872 064 B** |
| SHA-256 | `8bda9e2e55d7d1687237e586569b63ce7984ad6338a423a5def172cbc9a02ec9` | `ef7231b5e719c9bd1d9d4c4ed3602429dd0c835b58763e01d9c754e1ebb777dc` |
| versionName / versionCode | **0.6.1 / 89** | **0.6.1 / 1089** |

- **standard** — with the built-in updater; **izzy** — no updater, for IzzyOnDroid (CPU mode by default).
- TenLux signature, package `tech.tenlux.ladybird`, Android 11+ (minSdk 30, targetSdk 35), arm64-v8a. `install -r` over 0.6.0/0.6.1-rc with the same signature keeps data. Settings shows the version as `0.6.1 (2026.54-dev) · vc89`.
- **Links:** site — [tenlux.tech/limes](https://tenlux.tech/limes/); release page — [tenlux.tech/limes/release-0.6.1/](https://tenlux.tech/limes/release-0.6.1/) (EN: [tenlux.tech/limes/en/release-0.6.1/](https://tenlux.tech/limes/en/release-0.6.1/)); GitHub release — [v0.6.1](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.6.1); changelog — [changelog.json](https://tenlux.tech/limes/changelog.json).

## Checksums

- `limes-0.6.1-arm64.apk` (standard, vc89) — **101 872 300 B**, SHA-256 `8bda9e2e55d7d1687237e586569b63ce7984ad6338a423a5def172cbc9a02ec9`.
- `limes-0.6.1-izzy-arm64.apk` (izzy, vc1089) — **101 872 064 B**, SHA-256 `ef7231b5e719c9bd1d9d4c4ed3602429dd0c835b58763e01d9c754e1ebb777dc`.
