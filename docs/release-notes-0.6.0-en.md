# Limes 0.6.0 — speed, “Ether” with PiP, playlist and widget, a new start page, “Velvet”/“Paper”, compact settings and UX

**Limes 0.6.0 (29 December 2026)** is a big update for Android. It brings speed work (JIT, Q4 V2 caller-slot, Q1 and Q2) and first-screen optimisation; “Ether” — internet radio through the engine, with PiP, a playlist, a home-screen widget and start-page cards; a new start page; the “Velvet” and “Paper” themes; compact settings with search; a refreshed UX — menu, tray, pull-to-refresh curtain, tabs and groups, DNS sheet, scrollbar and text selection; crash reports and a GPU-less safe mode.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

## Speed and engine

- **JIT is on.** The main contribution to smoothness and FPS: the JavaScript engine now runs with JIT. On the Moto G60s, enabling JIT together with Q4 V2 caller-slot sped up heavy JS scenarios: r35 — **393 → 155 ms**, r41 — **467 → 149 ms** (JIT ON + Q4 V2 versus the first build without JIT).
- **Q4 V2 caller-slot.** Standalone versions of built-in functions (map, find, filter etc.) take feedback from the caller: the hot callback is inlined, any other callback goes to a generic `CallSlowPath` in the same code — with no extra recompilations or exits. Built-ins are compiled once.
- **Q1 — less call overhead.** A port of the upstream departure/invalidation/sharing optimisation: in a synthetic measurement the call median dropped from 46.5 to **41.5 ms (−10.8%)**.
- **Q2 frameless + hardening and faster sorting.** Calls without the extra frame; for sorting — monomorphisation of the comparator chain and a fast path in `%TypedArray%.prototype.sort` (the mechanism benchmark showed sort **−8.6% median and −4.7 pp CPU**).
- **First-screen optimisation.** The JIT tier-up threshold went from 100 to 40; upstream 2026.53 optimisations were added (repeated conditions in the interpreter, single-character ASCII strings, part of the property cache, a hover-under-force-dark crash fix, numeric sort in TypedArray). On the Moto G60s, tenlux.tech, portrait 1080×2460, 120 Hz: janky **6 → 2**, r35 **158 → 101 ms (−36%)**, r41 **149 → 111 ms (−26%)**; x500 median **104.1–104.7 fps**.
- **About the numbers:** these are lab and synthetic measurements on the Moto G60s with JIT ON; real-site gains are more modest, and we do not promise “2× faster”. The first screen is heavier in landscape than in portrait.
- **Media and web platform:** video PiP, video playback and the engine's WebGL/WebGPU stack are preserved; “Ether” runs on the engine's `<audio>` and adds its own 16:9 audio PiP.

## “Ether” — radio through the engine

- **What it is.** A separate **“Ether”** launcher icon (internet radio): **10 stations — 5 MP3 and 5 AAC** (Radio Paradise Main Mix MP3/AAC, BBC World Service, Classic FM UK, Radio Record Main / Big Hits / Deep AAC, Europa Plus, Russkoye Radio MP3/AAC). The stream plays in a single engine `<audio>` element; no MediaPlayer and no background service.
- **Controls.** Tap a station to start playback; ⏮ ▶/⏸ ⏹ ⏭ and the “now playing” bottom bar; media buttons and the playback notification work. Audio continues in the background and with the screen off; you can switch the station from the notification, PiP, the widget or the playlist row.
- **PiP 16:9.** When “Ether” is sent to the background it opens in PiP with a mini-player (station and ⏮ ▶ ⏹ ⏭) and system play/pause/stop buttons; expanding returns to the full station list. Regular video PiP is unaffected.
- **Playlist.** The **“☰ Playlist”** button opens a sheet: **“+ Radio link”** (a name and stream URL; the name may be omitted — the host is used), **“+ Local tracks”** (system SAF picker, several `audio/*` files), sections **“Stations”** and **“Local tracks”**. Every item has **✕**: built-in stations are hidden, added URLs and local tracks are removed; **“↺ Restore default stations”** brings back the 10 built-in ones. The next/prev queue cycles through the current list; the playlist persists across launches.
- **Home-screen widget 2×1.** An “Ether” card with the current station, status and **⏮ · ▶/⏸ · ⏭** buttons; tapping the card opens “Ether”. If radio is already playing (including in PiP or the background), the widget buttons control it without opening the app; from a cold state ▶ starts the last station with autoplay (~4 s).
- **“Ether” on the start page.** Under “Add widget” there are **“Ether · 2×1”, “Ether · 2×2”, “Ether · 1×1”**: cover, station, an “on air” label, equaliser and play/pause; 2×2 adds ⏮ ⏭, 1×1 is the compact variant. The state is shared with the home widget, the buttons work in the background, and a tap opens the “Ether” tab.
- **Start-page and tab integration.** “Ether” opens correctly from a start-page card, reuses a live radio tab, and is restored after a restart without connection errors.

## The new start page

- **Three screens** (starts on the middle one, swipe, dots at the bottom) and a **2-column grid: 1×1 / 2×1 / 2×2**. Widgets: **search** (movable, cannot be deleted), **top sites**, **clock**, **note**. The “+” catalogue offers 6 variants of clock, note and top sites; “Ether” cards 2×1 / 2×2 / 1×1 are listed separately.
- **Editing:** drag only by the handle; a card menu offers ↑/↓, “Move to screen…”, “Delete”; “+” opens the catalogue, “Reset” asks for confirmation; **one-level undo** (“Widget removed · Undo”, 5 s); Back leaves editing.
- **Privacy:** in private mode top sites and the note are hidden (both in the UI and in the catalogue). The layout is stored locally and survives a restart.
- **Easter egg #1** in the search field: a short scene in the hint; it appears once per version and is cancelled by typing or losing focus.

## “Velvet” and “Paper” themes

- **“Velvet”** is a dark theme: wine, a deep background and gold accents. **“Paper (Neumorphism)”** is light: paper, soft shadows and volumetric cards. The theme picker now has **8 themes**; the choice persists.
- **Volume** (soft shadows, gradients, an inset search field) is on the start page; the menu, tray, settings and dialogs use the theme colours and stay flat. “Ether” gets the “Velvet”/“Paper” look when launched from its icon.
- **Sailor Dark is untouched.**

## Compact settings

- **8 accordion groups:** “Frequently used” (always open), “Appearance”, “Tabs and reading”, “Privacy and security”, “Data”, “Browser”, “About”, “Developer options”.
- **Settings search:** by title and subtitle, with RU/EN aliases, case-insensitive; with several words all must match; groups expand automatically, with “Nothing found” and a clear button.
- **“About” in two rows:** “Version” and **“About the engine”** (a separate dialog); “Ether” is added to the “Browser” group. The collapsed state of groups and selected sections persist across launches.

## Menu, tray, pull-to-refresh curtain and tabs

- **One-handed menu:** a bottom sheet with **4×5 = 20 tiles** and short labels (new tab, private, history, bookmarks, downloads; reload, find, share, bookmark, copy address; paste, home, reader, desktop, translate; reader mode, permissions, dark theme, tests, settings). A single **X** closes the menu; there is no “Close tab” tile — tabs are closed in the switcher or by long-press. The “Forward”/“Zoom” row appears when relevant.
- **Tray:** a bottom E-flared panel with a chevron handle, **4 configurable slots** (defaults: new tab, back, forward, bookmarks) and **Settings**, a “Tray buttons” palette for assigning actions, and drag by the handle.
- **Pull-to-refresh:** pull down at the top of a page — a top E-flared curtain slides out from under the status bar; past the threshold “Refreshing…” with a spinner appears and the page reloads.
- **Chrome-like tabs:** a full-screen switcher with previews, three segments (**Tabs · Groups · Incognito**), pinned tabs, coloured groups (create, colour, collapse, rename, ungroup, delete), search by title/address/group name, Recently closed and Close all with confirmation.
- **Sound on tabs:** a speaker badge on the tab card and in the group header shows that a tab is playing audio (including “Ether”).
- **Closing tabs:** “×” on the last tab, long-press → “Close tab”, and “Close all” open one start page instead of exiting the browser; the last private tab opens a private start page. Leaving Incognito returns to the normal start page. The bottom bar auto-hides after 6 s; a tap on the page brings it back.

## DNS, scrollbar, selection and passwords

- **DNS sheet:** “Off”, “Unfiltered” (Cloudflare, Google, Quad9 DoH), **“Block ads and trackers”** (AdGuard DNS and HaGeZi Root, with shields), **DoT (port 853)** — three servers, **“Custom server…”**. Search works by name and section; after choosing — “Restart now” or “Later”, and the choice persists.
- **When Secure DNS is unavailable:** a full-screen “Page did not open” screen with “Retry”, “Allow system DNS” and “Secure DNS settings”; for a temporary failure, a compact top curtain “Secure DNS is unavailable” with “Retry” and “Settings”, which disappears by itself once the server answers again. The curtain reminds that blocking DNS may break some sites.
- **Scrollbar:** a new groove style — a pill with a groove and a highlight, coloured to match the background. Auto-hide and the “Always show scrollbar” toggle remain in Appearance.
- **Text selection:** a high-contrast inverted highlight — light background with dark text on dark pages, the opposite on light ones; long-press opens the menu. Drag-selection is fixed (clip bounds are no longer transformed twice).
- **Passwords:** the **“Save” button no longer disappears under the keyboard** — the form is full-screen, the fields scroll, and “Cancel” and “Save” stay above the keyboard.
- **Sailor Dark:** changing the theme no longer causes a black-frame flash when the activity is recreated.

## Rendering, stability and security

- **Renderer v2 only where verified:** on the Moto G60s (Mali-G76) the new rendering path is on; on the Tecno (Mali-G57), Adreno and unknown GPUs the proven old replay is used. This guards against artefacts on unverified hardware.
- **Inline-clip:** the double application of the inverse matrix to clip bounds is gone — glyphs, clips and selection no longer drift with the tile/scroll matrix.
- **Rotation:** on the Tecno, Wikipedia no longer freezes after a rotation; pages repaint in the new orientation.
- **The scrollbar waits for content** and **smooth fling** — fewer premature repaints and less stutter during inertial scrolling.
- **Crash reports and safe mode:** after a crash a “Limes stopped last time” screen shows a report (page addresses hidden), with Share, Report on GitHub and Continue. After two crashes in a row the browser offers **“Start without GPU”** (CPU rendering) or “Normal start”; safe mode is left by enabling Hardware acceleration in settings.
- **Security:** the 0.5.9 fixes are kept — an extension URL no longer leaks as Referer, and HSTS applies to names with a trailing dot.

## Known limitations

- **120 Hz on the Moto G60s:** fast scrolling may corrupt frames; a reliable workaround is 60 Hz. On the Tecno, landscape works but fps is lower; the first screen is heavier in landscape than in portrait. 120 Hz also runs noticeably warmer than 60 Hz on both devices.
- **“Ether”:** a warm launch over an already open browser may show an empty screen — a cold launch works; the system PiP overlay has only play/pause/stop and is fixed at 16:9; on the Moto launcher the home widget takes 2×2 and has no Stop button; playlist removal has no confirmation; only MP3 was tested among local formats; on the Moto the bottom transport bar may be partly covered by the browser bar.
- **Start page and themes:** moving between screens is via “Move to screen…” (no cross-screen drag); undo is one level; there are no bookmarks, history or weather widgets. Volumetric shadows are on the start page only; the menu, tray and settings are flat; “Ether” gets the theme when launched from its icon; “Velvet” does not recolour web pages.
- **Passwords and settings:** the first password save on the Moto may fail if the system keystore is still locked until identity confirmation. Settings for scrollbar style/auto-hide and for tray slots in Settings are not added yet; the “Minimal” scrollbar style is not available in the UI.
- **Compatibility:** Ozon uses antibot; there is no Widevine/DRM; only signed Mozilla XPI are supported (no Chrome Web Store or CRX); PWA without push and background sync; translation is ML Kit ru↔en and requires Google Play Services; WebGPU is simplified. This is not Chrome and not a drop-in replacement.

## Builds and installation

| | standard | izzy |
|---|---|---|
| APK | `limes-0.6.0-arm64.apk` | `limes-0.6.0-izzy-arm64.apk` |
| Size | **95,876,996 B** | **95,876,748 B** |
| SHA-256 | `c6f7544a26a96ced1d712f069506d664526fef70931316633de45dc0ee2fa028` | `1f85ffaaf069e8f2e0c1d7a50c2be5adc12f815d1c94af95c9bab3f31174d0b6` |
| versionName / versionCode | **0.6.0 / 88** | **0.6.0-izzy / 1088** |

- **standard** — with the built-in updater; **izzy** — no updater, for IzzyOnDroid (the same 0.6.0 code).
- TenLux signature, package `tech.tenlux.ladybird`, Android 11+ (minSdk 30, targetSdk 35), arm64-v8a. `install -r` over 0.5.10 or 0.6.0-test with the same signature keeps data. Settings shows the version as `0.6.0 · vc88`.
- **Links:** site — [tenlux.tech/limes](https://tenlux.tech/limes/); release page — [tenlux.tech/limes/release-0.6.0/](https://tenlux.tech/limes/release-0.6.0/) (EN: [tenlux.tech/limes/en/release-0.6.0/](https://tenlux.tech/limes/en/release-0.6.0/)); GitHub release — [v0.6.0](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.6.0); changelog — [changelog.json](https://tenlux.tech/limes/changelog.json); benchmarks — [Limes Bench](https://tenlux.tech/limes/lab/).

## Checksums

- `limes-0.6.0-arm64.apk` (standard, vc88) — **95,876,996 B**, SHA-256 `c6f7544a26a96ced1d712f069506d664526fef70931316633de45dc0ee2fa028`.
- `limes-0.6.0-izzy-arm64.apk` (izzy, vc1088) — **95,876,748 B**, SHA-256 `1f85ffaaf069e8f2e0c1d7a50c2be5adc12f815d1c94af95c9bab3f31174d0b6`.
