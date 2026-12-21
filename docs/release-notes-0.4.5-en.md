# Limes 0.4.5 — extensions update themselves, tabs get groups, sites install as apps

Release of 21 December 2026. A big update on top of Limes 0.4.4. Extensions get an action button in the bottom bar with a working uBlock Origin popup, update checks and installs through AMO, and Russian prompts; Share now sends title and URL; there is tab search, tab groups and pinned tabs, a dark theme for websites, site install as an app with an offline fallback; on-device page translation (ML Kit, ru ⇄ en) and a single “Languages” screen; TenVault passwords with confirmation. Everything from 0.4.4, 0.4.3, 0.4.2, 0.4.1 and 0.4.0 is included.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official release.

## What's changed in 0.4.5

### Extensions: bottom-bar button, popup and updates via AMO
- **Extension action button in the bottom bar** appears when an enabled and loaded extension has a `browser_action`/`action` with a popup. The popup opens as an overlay above the page and closes with Back or a tap on the scrim; the page underneath stays alive. The uBlock Origin 1.77.4 popup paints in the default GPU mode (verified on the Moto in the B1 branch).
- **Updates via AMO API v5.** The Extensions screen checks addons.mozilla.org by itself on open (throttled) and via the “Check for updates” button. When a newer version is found: “Update available for X…” → “Update” downloads a **Mozilla-signed XPI** and hands it to the standard install/update prompt. Verified live: uBlock Origin **1.77.2 → 1.77.4**.
- **`can_review` / review statuses:** an extension that the engine asks to re-approve shows “Not loaded” with the reason and a “Check” button → re-approval prompt.
- **Extension prompts in Russian.** Install, update, permission and notice strings from the engine are localized (exact RU strings; unknown strings fall back to English). The optional-permissions prompt works and is remembered: the same permission is not asked twice.
- **Small fixes:** the vague extension catalog error toast is fixed; extension descriptions follow the UI language rather than the system language.
- **What the popup does not do yet:** fixed card size (no auto-size), no visual badge or custom icon, `onClicked`-only extensions are not dispatched, `page_action` is not included, content refreshes on resume/tab switch/button tap, square corners. **CRX and Chrome Web Store are still not supported** — signed Mozilla XPI only.

### Share, copy address and clearer notifications
- Share now sends **title + URL**, not a bare link — chats get a readable line.
- New menu item **“Copy page address”**: one tap, no Share dialog.
- On an empty/start page Share and copy no longer send junk — a clear toast is shown instead.
- **Failed download:** a failure notice plus the progress card is removed (it could previously hang until the 10-minute timeout); toast “Couldn't download “…”. Retry in Downloads”.
- **Page load failure:** a short toast “Couldn't load the page: host” for the active tab; the engine error page stays underneath.
- Fixed the download notice timeout leak (a dangling timer after the card was dismissed / the activity was destroyed).

### Tabs: search, groups and pinned tabs
- **Tab search**: a substring of the title **or** URL, case-insensitive. Private tabs never appear in search. Lazy/restored tabs are searched **without loading them** — no memory is spent on tabs you did not open.
- **Groups and pinned tabs**: sections “Pinned → groups → Others” in exactly that order. Create, rename and delete a group, move a tab between groups, pin tabs. All of it **persists across launches** (SessionStore). Private tabs are never grouped — always in “Others”, never written to the session.
- Group creation and persistence across restart were verified on the Moto; group rename/delete, empty names and long lists were covered on the branch and by unit tests (15 group tests, 9 search tests).

### Dark theme for websites
- A global toggle in Settings (off by default — nobody's eyes get broken by an update) plus a per-site “Same as settings / Always dark / Always light”.
- The theme is applied by the engine before paint, **without a restart**: flip it and see it immediately. Photos are not inverted, pages with their own dark theme are left alone.
- Verified on the branch (Tecno, Android 14); the 0.4.5 smoke on the Moto covered the global toggle, the toasts and state persistence. There is no automatic site-theme probing; the per-site key is the exact host (IDN domains — punycode).

### PWA: sites as apps, offline fallback
- **“Install app”** for sites with a valid manifest; for sites without a manifest — an honest “Add to home screen” (a shortcut, not an app).
- **Standalone window without an address bar**: theme, background and icons from the manifest (including maskable), minimal-ui is supported, scope is enforced — external links open in Limes, not inside the PWA; a splash on launch. Install, shortcut and launch were verified on the Moto in the B6 branch; the release-build smoke covered the install sheet.
- **Offline.** Service workers already worked in 0.4.4 — new in 0.4.5 are the installed-PWA shell and the offline fallback. An installed PWA with a service worker opens offline from cache (verified on the branch: server killed, cold relaunch from the home-screen icon). For sites without a SW and for regular tabs on a network error there is a “No connection to the site” page with “Retry” and “Open in Limes”.
- The install-sheet hint is honest and site-dependent: “Offline works: the site uses a service worker” or “Offline — if the site uses a service worker”.
- Certificate errors are not masked: a bad chain still shows the engine page, and “Retry” does not pretend to help. Push, background sync and WebAPK are **not supported**.

### Page translation: on-device ML Kit, ru ⇄ en, “Languages” screen
- **On-device translation of selected text** (ML Kit, ru ↔ en): long-press → “Translate selection”, plus a menu item. An overlay with the translation, direction switch and copy; the page text and layout are untouched. Long-press selects a word (engine behaviour); the menu item uses the current selection.
- **Settings → “Languages”** — one screen instead of two (“Language” and “Page translation”): interface language (System / English / Русский) and the language packs “Russian → English” and “English → Russian” with live statuses.
- The **“Download the missing one”** button (one pack missing) and **“Download both (Wi‑Fi)”** (both missing): packs download one at a time, over Wi‑Fi only, and the chain stops on the first error.
- Once downloaded, translation works **without network**: verified in airplane mode (Wi‑Fi and mobile data off) — “weather” → “погода”.
- **GMS is required** (Google Play services): ML Kit ships without a bundled model and there is no cloud fallback. On the Moto smoke the “Languages” screen was verified; actual translation and offline were verified on the B7 branch. The “both packs missing” scenario and the “Download both” button are compiled and code-reviewed but were not exercised on a device: after deleting the pack, GMS on the Moto kept reporting the EN pack as downloaded.

### Passwords from TenVault (B8b)
- **Settings → “Password source for websites”**: “Local storage” (default) or **TenVault** — “Fill after confirmation in TenVault, access for 60 s; saving from forms is still local only”. The bridge is **off by default**.
- Requires **TenVault 0.1.15+** installed (it carries the bridge and the pinned TenVault certificate). Limes only accepts TenVault signed with its release key; third-party apps are denied.
- Flow: focus a password field → the “Password” pill → TenVault confirmation screen “Limes is requesting passwords from TenVault” with the site address, matching logins (passwords hidden) and “Deny” / “Allow for 60 s”. Only entries matching the site origin are shown: foreign domains, lookalike addresses and Android-app entries are filtered out.
- “Allow for 60 s” → the “Fill password” sheet lists only matching logins → tap → login and password are filled, toast “Login and password filled in. Sign in when you're ready.”, no auto-submit. “Deny” → nothing is filled and no sheet opens. The lease is revoked after the fill.
- Verified on the Moto E2E with TenVault 0.1.15 (a side-by-side `…b8bpin` build signed with the same release key and the same bridge code; the owner's installed TenVault 0.1.14 was not touched): allow → 60 s → fill, deny → no fill, third-party probe denied 5/5, no secrets in logcat, FATAL/ANR — 0.
- **Read-only from TenVault.** Saving new passwords from forms still goes to the Limes local vault. Locked vault, expired lease and revoke on backgrounding were covered in the B8b branch and by unit tests (28 `TenVaultBackendTest` tests).

### Bookmarks: file import and export
- **Settings → “Bookmarks”** (and the “Import and export…” item in the bookmarks sheet): a list with delete, “Import” and “Export” through the system file picker (SAF).
- Formats: **JSON v1** (native, lossless) and **Netscape HTML** (understands bookmarks from other browsers). On import — “merge” or “replace” with confirmation; the report shows how many were added, updated and skipped (invalid URL, duplicate, etc.).
- Passwords are unchanged: local password export/import (encrypted JSON by default, plain JSON/CSV only after a warning) already existed in Limes.

### Under the hood: MediaCodec core on tenlux-mediacodec 0.5.0-alpha.3
- The Rust MediaCodec core is replaced with the crates.io crate **tenlux-mediacodec 0.5.0-alpha.3** behind thin adapters. MediaServer, the registry/blacklist/producers and the FFmpeg fallback stay in place; the codec set is the same — H.264, H.265, VP9, AAC, no new formats.
- Host tests: 80 adapter tests + 211 MediaServer tests (including the 0.4.1 audio fallback), clippy/rustfmt clean. H.264+AAC playback works on the Moto (smoke).
- **H.265 caveat:** full-stream parity on the Moto was not demonstrated — the vendor decoder emitted only the last frame through both the old and the new core; we do not claim “the whole stream works”. The extra I420 copy costs about **+0.43 ms/frame at 720p** (branch measurement; 4K not measured).
- Service Worker helper slots extended to WebContent8..15; IME guards added for the extension popup and page restore.

### Everything from earlier versions is included
- **0.4.4:** no orphan WebContent1 after a long SAF session; the User-Agent carries the Limes product token (now `Limes/0.4.5`) and keeps Chrome/159.0.0.0 Mobile.
- **0.4.3:** AMO catalog card, developer toggle “Allow unsigned extensions (for developers)” (off by default), icons and descriptions from `manifest.json`.
- **0.4.2:** WebExtensions on Android — SAF install of signed Mozilla XPI, uBlock Origin, 16 WebContent slots, prompt routing, pending XPI cleanup.
- **0.4.1:** Russian TLS certificates (Russian Trusted Root CA / Sub CA 2024) — **already in 0.4.1, not new**; rendering, OTP input, audio and other fixes.
- **0.4.0:** the Limes base on the Ladybird engine (2026.51) and everything that went into it.

## Known limitations
- **The Ozon antibot placeholder remains a known limitation.** TLS, network and rendering are fine; the challenge script loads and executes, but Ozon answers with an incident placeholder. A separate anti-bot/fingerprint task.
- **Widevine/DRM is not supported.** Netflix and the paid tier of Kinopoisk will not play.
- **Extensions:** signed Mozilla XPI only; unsigned ones only with the developer toggle enabled (off by default). **CRX and Chrome Web Store are not supported.** Popup capabilities are limited (see above). The live `can_review`/review flow was verified on the branch; the `update_pending` status is not observable in the Android UI.
- **Translation:** requires **GMS** (Google Play services); no translation on devices without GMS, no cloud fallback. Packs download over Wi‑Fi only (that is how ML Kit works). The “both packs missing” scenario was not verified on a device. ML Kit adds ~9.2 MB and one `.so` (`libtranslate_jni.so`).
- **RuStore:** 0.4.5 is not published on RuStore — 0.4.4 is separately in moderation there; 0.4.5 is distributed via GitHub and tenlux.tech.
- **PWA:** push, background sync and WebAPK are not supported; the shell offline fallback covers main-frame network errors only; the standalone window, scope and offline were verified on the branch (Moto), while the release-build smoke covered the install sheet.
- **TenVault (B8b):** TenVault 0.1.15+ required; bridge off by default; read-only fill, saving from forms stays local. E2E used a side-by-side TenVault 0.1.15 build signed with the release key; the `cert_pin` denial and the legacy path are unit-tested only.
- **MediaCodec (C2):** full H.265 stream parity not demonstrated; +0.43 ms/frame at 720p.
- **Size:** the APK grew to about **92 MB** (87.7 MiB) — mostly because of ML Kit.

## Upgrade notes
- **Standard APK:** `limes-0.4.5-arm64.apk` — 91,995,845 bytes (87.7 MiB), versionName `0.4.5`, versionCode **35**, SHA-256 `36162d3536c623ddefafcd45f19b3e750c32c85e11e09ba35b33d57dddd174ad`. Built-in updater.
- **izzy build:** `limes-0.4.5-izzy-arm64.apk` — 91,995,381 bytes (87.7 MiB), versionName `0.4.5-izzy`, versionCode **1031**, SHA-256 `ca656441d051f1651895a1895df6ca8402a767a332753a491dd50e785cf637e1`; `IZZY_BUILD=true`, no built-in updater, updates via F-Droid.
- Both builds are arm64, Android 11+ (minSdk 30, targetSdk 35), signed with the same TenLux certificate (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); package `tech.tenlux.ladybird` is unchanged, so 0.4.5 installs over 0.4.4 with data kept. Verified on the Moto: standard installs over official 0.4.4 (vc35, same key) and the izzy build launches.
- **Updater manifest:** `https://tenlux.tech/limes/latest.json` (canonical) and `https://tenlux.tech/ladybird/latest.json` (legacy URL, kept working) now point to 0.4.5 (versionCode 35).
- The APK ships 45 `.so` (the previous 44 + `libtranslate_jni.so`); `assets/ladybird-assets.zip` is present in both builds; the APK grew from 78.9 to 87.7 MiB.
- **Unofficial build:** Limes 0.4.5 is an unofficial build based on the Ladybird engine (BSD-2-Clause). Not affiliated with the Ladybird Browser Initiative; not an official Ladybird release.

## Checksums
- `limes-0.4.5-arm64.apk` — 91,995,845 bytes, versionCode 35, versionName 0.4.5, SHA-256 `36162d3536c623ddefafcd45f19b3e750c32c85e11e09ba35b33d57dddd174ad`.
- `limes-0.4.5-izzy-arm64.apk` — 91,995,381 bytes, versionCode 1031, versionName 0.4.5-izzy, SHA-256 `ca656441d051f1651895a1895df6ca8402a767a332753a491dd50e785cf637e1`.
