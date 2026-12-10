# Changelog

All notable changes to the Android port. The engine itself lives upstream.

## 0.1.8 — 2026-12-10

- Scrolling now runs through the Compositor: wheel steps are sent with gesture phases, so the Compositor
  scrolls the page asynchronously and synthesises the momentum itself when the gesture ends. A finger drag
  moves the page 1:1, and the fling after release is the engine's own, not an emulation in the UI layer.
- Maps and other pages that claim the gesture themselves now receive the whole touch stream. Panning an
  OpenStreetMap map no longer zooms it or scrolls the page underneath.
- A swipe that starts on a link no longer opens it: the touch contact is cancelled as soon as the gesture
  becomes a scroll.
- Back now follows the page history on Android 13 and newer. Predictable-back reporting is enabled in the
  manifest, and the activity used the deprecated callback, so the system closed the browser instead.
- Pages no longer stay blank after a fling on heavy sites: once momentum ends the visible area is repainted.
- Slow drags keep their fractional wheel deltas instead of losing sub-pixel scroll distance.
- If the GPU compositor is switched off with the flag file, the browser now falls back to CPU compositing
  properly instead of showing a black window.
## 0.1.7 — 2026-12-10

- The page is now composited on the GPU by default. Vulkan and Skia draw each frame straight into the
  window's swapchain, so frames reach the screen without a round trip through CPU memory. Scrolling and
  page loads hold more frames per second and leave the CPU free for the rest of the system, and idle CPU
  stays at zero. Devices without Vulkan keep the previous CPU compositor automatically.
- If the GPU path misbehaves on a particular device, it can be switched off without reinstalling: create
  an empty file named `gpu-compositor-off.flag` (and/or `swapchain-present-off.flag`) in the app's files
  directory and restart the browser.
- Ladybird can now be picked as the default browser: it registers for the browser role and for system
  web search, so links from other apps and the system search open here.
- A crash is reported once. The system keeps the history of past process deaths, and every app start
  used to log those records again; now only new crashes reach the log and the diagnostics screen.

## 0.1.6 — 2026-12-09

- Battery and heat: the app no longer keeps the CPU busy while idle. Every frame the engine delivered
  called requestLayout(), which ran a full measure/layout pass; that pass asked the engine to resize
  its viewport, which produced a new frame - an endless "frame -> layout -> frame" loop. Frames now
  only invalidate the view, so idle CPU on the start page drops from 90-100% to 0% for both the
  WebContent and Compositor processes.
## 0.1.5 — 2026-12-09

- Fixed a WebContent crash when a second tab was opened: every connection of the Android WebContent
  service process now shares one storage mirror, so a write a page makes over any connection is
  accepted instead of being treated as a bad claim and killing the process. Triggered by sites that
  use localStorage (Yandex Metrica analytics on tenlux.tech was the reproduction).

## 0.1.4 — 2026-12-09

- The update download now shows a progress window with a percentage and a verification step instead
  of staying silent for the 190 MB transfer. A failed download is reported and can be retried at once.
- A failed update check no longer arms the six-hour cooldown, so a flaky network does not hide new
  versions until the next day.
- Incomplete downloads are detected by the byte count before the hash check runs.

## 0.1.3 — 2026-12-09

- New Downloads screen: the files the browser saved, with open, share and delete. The screen scans
  both the engine's `Downloads` directory and the platform `Download` one.
- Ad blocking is manageable: the settings sheet shows the filter list status (EasyList plus the
  Russian list) and offers a manual "Refresh filter lists" action.
- CI: every push applies the full patch series to the pinned upstream commit.
- A device smoke test script (`tests/smoke_device.py`) checks navigation, the menu, the downloads
  screen and the absence of fatal signals on a connected device.

## 0.1.2 — 2026-12-08

- Fixed ad and tracker blocking: the app was writing the engine settings and filter lists one
  directory above the Ladybird profile, so the blocker stayed disabled. EasyList and a Russian
  list (AdGuard Russian) are now applied — lenta.ru goes from ~31 ad requests to zero.
- The stuck-tab watchdog waits 30 s instead of 20 s and dismisses itself when the page finally loads.

## 0.1.1 — 2026-12-08

- English and Russian interface with an in-app language switch (System / English / Русский).
- Bookmarks: add, list, navigate, delete with a long press.
- Private tabs: no history, favicons or session state are kept.
- Ad and tracker blocking: engine content blocker with EasyList, toggle under Privacy.
- Diagnostics screen: last crash reports, build and device info, share/copy.
- "Default browser" row in settings (Android 10+ role request).
- Stuck-tab watchdog: a tab that stops responding offers a reload instead of freezing the app.
- Service lifecycle: a dead service process is unbound and reported, with a browser restart option.
- Frame path: single-pass copy into the target bitmap with a NEON pixel swizzle. Janky frames
  dropped from 7.3% to about 2%, the 90th percentile from 17 ms to 9–11 ms.

## 0.1.0 — 2026-12-08

- First alpha: bound-service process model, ALooper event loop, CPU painting, MediaCodec/AAudio
  media stack, tabs with session restore, find in page, downloads, emoji, desktop-site mode,
  in-app updates without a store listing.
