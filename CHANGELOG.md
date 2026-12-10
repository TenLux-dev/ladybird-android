# Changelog

All notable changes to the Android port. The engine itself lives upstream.

## Unreleased

- **File uploads work.** A page's `<input type=file>` now opens the system picker; the chosen file reaches the
  engine as a file descriptor, so it is never copied through the UI process. Returning from the picker, or from
  any other app, no longer leaves the page black until the first touch.
- **JavaScript dialogs and `<select>`.** `alert`, `confirm` and `prompt` show as app sheets and answer the page;
  a `<select>` opens a list with the current option marked instead of doing nothing.
- **Form fields pick their values.** `<input type=date|time|datetime-local>` opens the system date and time
  dialogs, `<input type=color>` opens a palette, and a page title now reaches the tab list.

- **A light theme, chosen in the app.** Settings gained an Appearance row: follow the system, always light or
  always dark. The choice applies to every screen and to the system bars, so the app no longer has to be dark.
- **Pages load from disk the second time.** RequestServer keeps an HTTP disk cache in the app's files directory,
  as upstream's does on the desktop. Reloading a page serves most requests from it: about 24 of 27 requests on a
  Wikipedia article came from the cache, and a load of habr.com put 10 MB there.
- **No certificate error at startup.** A preconnect checked certificates against the system store, which Android
  does not have, so the first two connections of every run failed and were retried. Preconnects now use the same
  CA file as ordinary fetches.
- **Eleven fixes from upstream.** A click no longer fires on an element removed during pointer capture; LibJS
  closes array-pattern and `yield*` iterators properly, keeps computed-property reads writing to their destination
  and picks `this` the same way for every call kind; history runs its unload check on a page without a traversable.
  First content on a Wikipedia article fell from 5.4-5.5 s to 5.0 s.
- **The media process gives its memory back.** It held freed pages in the allocator, up to 349 MB on a page with a
  large autoplaying video. It now returns them right away: 172 MB on the same page, and 37 MB when nothing decodes.
- **Menus and other sheets scroll.** A list taller than the screen (history, with a large system font) used to be
  clipped, leaving its last items unreachable.

## 0.1.9 — 2026-12-11

- Glitches that only the eye could see are gone. The swapchain presented a frame without waiting for the
  drawing queue: present now waits on a Vulkan semaphore that the drawing queue signals, and the image is
  moved to the present layout before it is shown. Screenshots never caught the artefact because they read a
  finished frame; the tear lived in the moment of presentation.
- A video whose decoder fails no longer keeps hundreds of megabytes. The pipeline used to stop in its error
  state with the hardware decoder and the frames it queued still alive; it now releases them, and a later
  seek recreates the decoder. On a failed HEVC video the media process dropped from 301 MB to 262 MB, and the
  codec buffers from 146 MB to 19 MB.
- The compositor's Skia resource cache is capped at 96 MB on Android instead of 256 MB: while loading a heavy
  site the cache filled its whole limit, and the peak of the compositor process fell from 449 MB to 299 MB.
- The bottom bar no longer slides in and out by itself. Whether to hide it is decided by the distance the
  finger travelled, not by the sign of a single event, and its state is a flag rather than a guess from the
  animation in flight.
- The raster tile cache grew a tested bookkeeping core and was hardened where it could misbehave: saturated
  coordinate arithmetic, non-finite scales, and invalidation that no longer drops tiles of another scrolling
  box. The cache itself stays parked: painting it measured more expensive than replaying the display list.
- Memory diagnostics for the compositor, the media process and WebContent report under the perf-stats flag.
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
