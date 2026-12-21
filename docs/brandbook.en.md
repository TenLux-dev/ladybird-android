Русская версия: [brandbook.md](brandbook.md)

# Limes Brand Book

TenLux browser · an unofficial build on the Ladybird engine · version 0.3.5 → the big 2026.51 update

For: design, development, the RuStore listing, the website, social media, support.
Lively writing, but structured. Do not change the colours — they are final and taken from the SVG.

---

## 1. The name story and positioning

**Limes** comes from the Latin *limes*: a boundary, a border, a frontier. The Roman limes was a fortified frontier of the empire: not a wall, but a *controlled edge*. That is the product: a browser with its own borders. Not “everything is blocked” — rather, *our line runs here*.

Three meanings we keep in mind (don't dump all three into one line):

- **A border against junk.** Ads and trackers are cut off at the gate — our own ad blocker plus our own scriptlet library (22 of them, BSD-2-Clause). Not “we're cleaner than Chrome”, but “we have a border, and it's ours”.
- **A border for code.** A sandbox around processes, seccomp/W^X, counters in plain sight (“Sandbox in view”). Not a promise of security, but a visible line that code does not cross.
- **The lime accent.** A play on *lime* — acid green, alive, not corporate. Lime is not lime colour for its own sake: it is the single bright note on dark green. One flash, not a garland.

**Not** the story: “Limes is about security”. Everyone talks about security. Limes is about the *border*: where it runs, who draws it, what it cuts off. Security is a consequence.

### Tagline / one-line pitch — 2–3 options

1. **“Our own border. A clean web.”** — short, two beats, “our own” is the brand's keyword. Best for the RuStore listing and the site header.
2. **“A browser that has a line.”** — ironic, with a hint of defiance; good for social media and the “About the browser” page. Not “a secure browser” (everyone says that), but “one that has a line” — that sticks.
3. **“Cuts the excess. Keeps the web.”** — functional, for those who want to get it in 5 seconds: ad blocker, scriptlets, 80 MB, 120 Hz. For the store description and the “Features” page.

You can keep all three: No. 1 outward (listing, website, signature), No. 2 in the app (About, the NTP empty tab), No. 3 in the long RuStore description. Don't mix them in one line.

### The one line NOT to use
“Limes is a secure browser on the Ladybird engine.” The word “secure” belongs to nobody; “on the Ladybird engine” is fine, but name first, engine second: **“TenLux Limes. An unofficial build based on the Ladybird engine.”** The order matters: brand → provenance → disclaimer. Not the other way round.

---

## 2. The mark

### What the elements mean (for the “About the mark” copy, not for advertising)

- **The dark-green squircle** — the background, the “field”. Not a logo background for beauty's sake: it is the depth the mark lives in. A squircle, not a circle and not a square — softer than a circle, tighter than a square.
- **The globe with cream continents inside a cream ring** — the web, the world, the very reason the browser exists. The cream ring is the equator/horizon: a border, but *our own*, not a fence. The continents are not detailed — a silhouette, not a map: we don't draw the world, we draw *what is inside the border*.
- **The lime orbit** — the only living colour. The far arc goes **behind** the globe (what was cut off: trackers, junk, foreign code — it is out there, beyond the border). The near arc passes **in front** — what we kept is visible, in the light. The soft shadow under the near arc is not decoration: it is the “volume of the border”; the arc doesn't lie on the globe, it *wraps around* it.
- **What is not in the mark:** a bird, a leaf, an “L” stroke, a globe with a grid of meridians (that is already someone else's mark), a globe with a “belt” (reads as someone else's baggage). The mark holds exactly three things: cream globe, cream ring, lime orbit. That's it.

### Rules

**Clear space.** At minimum, the height of the capital “L” from the wordmark, on all sides. Nothing inside the clear space: no text, no icons, no edge of a screenshot. In practice: on the app icon, the clear space equals the padding from the squircle edge to the globe (it is already built into the vector); on the website, don't push the mark against the edge of a block and don't place it on the same line as text without a gap.

**Minimum size.** The 512 vector is the master; do not shrink the mark (globe + ring + orbit) below **24 px** in any raster medium. Below 24 px, the orbit and its shadow merge into a “green blob” — that is why simplified variants exist (favicon, notification icon, monochrome). Rule: if the medium is ≤24 px, use the simplified version rather than the full-colour mark (see §4).

**On a dark background** (our native one: #13281A → #091109). The full-colour mark as is. Monochrome is **white** (`limes-icon-mono-white.svg`), not black.

**On a light background** (paper, a light website page, a light screenshot). The full-colour mark is allowed, but only if the background is not “above” #F0FFE3 in brightness: the cream ring disappears on a cream background. Rule: on a background lighter than #E3F0DC, use the **black** monochrome (`limes-icon-mono-black.svg`), not the colour one. If the background is in the range #0F2A22…#E3F0DC, colour is fine.

**Acceptable backgrounds.** The dark-green squircle (native), pure black, pure white, any background from the §3 palette. Not acceptable: backgrounds with a photo or a gradient not from the palette behind the mark (the orbit gets lost), a “rainbow” background, a lime-coloured background (#B9FF3B) — the mark dies on lime; lime is an arc, not a wall.

### What not to do (mark anti-patterns — also a pre-publication checklist)

- Stretching/squashing out of proportion. Scale only, always from the centre.
- Changing colours. Not “a bit greener”, not “brighter lime”, not “warmer cream”. The colours are final (§3).
- Adding shadows beyond the described one: the only shadow is under the near arc of the orbit. No shadows from the globe, the ring or the squircle, no “glow” around.
- Using the continents without the ring. Continents without the cream ring are a “globe without a border” — no longer the mark, just a blank.
- Using the orbit without the globe (the arc alone is a “tick”, reads as someone else's letter).
- Taking the mark out of the squircle (a round/square crop is only for the favicon and the notification monochrome, see §4; in colour, squircle only).
- Placing text on the mark, inside the clear space, or “inside” the globe.
- Inverting (white globe on a lime background, a “negative”) — not provided for, don't do it.
- Animating (a spinning globe, a “running” orbit) — not in this brand book; if ever, in a separate document, not here.

---

## 3. Palette and typography

Colours — **do not change**. Taken from the SVG, final. Any “let's make the background darker” goes through the owner, not the designer, not this document.

| Role | Hex | Where to use |
|---|---|---|
| Background top | `#13281A` | site header, top of the icon gradient, dark surfaces, NTP background |
| Background bottom | `#091109` | bottom of the icon gradient, deep background (“Sandbox” cards, footer) |
| Globe (radial) | `#2F7757` → `#0F2A22` | the globe itself: lighter towards the centre, darker towards the edge. Not a flat fill |
| Cream | `#F0FFE3` | continents, ring, text on dark (headings), “live” surfaces |
| Lime | `#B9FF3B` | the orbit, the only accent note: links, the key CTA, “120 Hz”, “80 MB” — one accent per screen, no more |
| Muted text | `#8FA78B` | secondary text on dark (disclaimers, dates, “unofficial build” — in exactly this colour, not cream) |
| Blueprint rings | lime at 4–10% opacity | auxiliary rings on the NTP/graphs/“Sandbox in view” — as a backdrop only, never as a mark element |

Three rules of use:
1. **One lime per screen.** If the orbit of the mark is already on the screen, no other lime element. If there is no mark, at most one accent (link/number/CTA).
2. **Cream is for text and outlines, not for filling large areas.** A cream fill is a “bright hole” in a dark interface. Cream is the ring and the continents, not a plate under a button.
3. **Muted #8FA78B is for everything that is not the main thing.** The “unofficial build” disclaimer is in this colour only — never cream, never lime. A disclaimer highlighted in lime is advertising the disclaimer; that's not allowed.

### Typography

- **Interface (Android, site system):** a system sans — Segoe UI on the Windows side, Inter where we pick it up, Roboto on Android. Not a “brand typeface” — we don't have one, and that's fine: **do not invent a typeface in this document**. Rule: one sans for the whole product, no serifs, no monospace in the UI (mono only in “Sandbox in view” for counters — that's not typography, it's a terminal).
- **Site/social headings:** Inter Bold / weights 600–700, slightly negative tracking (−0.02em), caps only for short labels (“120 HZ”, “80 MB”) — not for phrases.
- **Accent numerals** (120, 80, 22): weight 700, lime — one per screen (see above), everything around them in cream/muted.
- **Disclaimer** (“unofficial build…”): muted #8FA78B, weight 400, one step smaller than the body size. Don't shrink it into illegibility — 12–13 px minimum on the website; in the app, the system secondary-text size.

### Brand voice (how it sounds, not how it looks)

- **Friendly, bold, technical, a little ironic.** “We have a border, and it's ours” — boldness without aggression. The irony is aimed at the competitors' pomp (“the most secure browser in the world” — we don't say that; we say “we have a line”).
- **No bureaucratese.** Not “provides protection against tracking”, but “cuts trackers at the border”. Not “high performance”, but “120 Hz on a Moto G60s — we checked”.
- **In the product's first person, not the company's.** “We cut off” — the browser speaks, not “TenLux provides”.
- **An honest caveat — always.** Wherever we talk about the engine: “on the Ladybird engine (BSD-2-Clause), an unofficial TenLux build”. Not “our engine”, not “Ladybird by TenLux”. It is both a legal obligation (§5) and our voice: we don't appropriate what isn't ours.

---

## 4. Mark variants: which one goes where

| Medium | File | What it is | Rule |
|---|---|---|---|
| App icon (Android, RuStore, website) | `limes-icon.svg` (512 vector), `limes-icon-512.png` | the full-colour mark as a whole: squircle + globe + ring + orbit with shadow | the master source; any raster crop comes only from it. Do not reassemble from parts |
| RuStore icon (512) | `rustore-icon-512.png` | the same mark, 512 raster | for the store listing; if the listing asks for “no rounding”, submit the squircle as is, do not crop it to a circle |
| GitHub avatar (460) | `github-avatar-460.png` | the mark cropped to a 460 square | the squircle inside the square, not an “inscribed circle”; 8 px margins from the square edge to the squircle |
| Favicon | `favicon-16/32/48/64/128/256.png`, `favicon.ico` | the **simplified mark**: globe + ring, **no orbit** (at 16–32 px the orbit clumps together) | do not “thin out” the orbit — remove it entirely. At 48+ the orbit is allowed, but not required; the rule: a favicon reads as a “globe in a ring”, not a “green blob” |
| White monochrome | `limes-icon-mono-white.svg`, `mono-preview.png` | globe + ring + orbit, in solid white | dark backgrounds (our native one, black), dark screenshots, inversions in video/presentations. Not on light |
| Black monochrome | `limes-icon-mono-black.svg` | the same, in black | light backgrounds (paper, a light page, a light screenshot). Not on dark |
| Notification icon (shade) | `drawable-*/ic_stat_limes.png` (24/36/48/72/96), `ic_stat_limes.svg` | **ring + orbit only**, no globe, simplified geometry | the 24 px shade is no place for a globe. Rule: in the status bar it reads as a “ring with an arc”, not the “whole mark”. This is a deliberate simplification, not a “broken mark” |
| Notification large icon (colour, 256) | `ic_limes_notify_large_256.png` | the full-colour mark as a whole (with the orbit and shadow) | for an expanded notification/channel. Rule: here the orbit is present (256 px allows it); don't confuse it with the shade — simplified in the shade, full in the large icon |

Two rules that get broken most often:
- **Do not use `limes-icon.svg` as the notification icon** (the full mark at 24 px = mush). In the shade, use only `ic_stat_limes`.
- **Don't make a favicon from the full mark at 16 px.** The favicon is simplified (globe + ring). At 256 px the full one is allowed, but for consistency with 16–48 the simplified one is the default.

Preview sheets for checking: `preview-sheet.png` (all colour variants on one sheet), `notification-variants-preview.png` (shade + large side by side), `mono-preview.png` (white/black mono). Before any publication, open the previews instead of reassembling by hand.

---

## 5. Required credits and legal notes

### The disclaimer already in the app (do not change the text, do not “improve” it)

> «Неофициальная сборка» — «Неофициальная сборка на движке Ladybird. Не связана с Ladybird Browser Initiative.» (Russian original, quoted verbatim — fixed wording, do not edit)
> EN: “Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.”

Where it lives: in the app (already there), in the RuStore listing (the first lines of the description), on the website (footer + download page), in GitHub Releases (the header of every release). In the UI it is muted #8FA78B (§3) — not lime, not cream.

### Required credits (order: brand → provenance → disclaimer)

1. **The product name is always “TenLux Limes” or “Limes Browser — on the Ladybird engine”.** Never just “Lime”, never just “Limes” without the owner's credit in stores (see the collisions below).
2. **Provenance** — “on the Ladybird engine”, “based on the Ladybird engine”, “an unofficial TenLux build”. Allowed. This is explicitly permitted by the trademark policy: *“You may truthfully describe them as based on Ladybird”* — and it is also required: third-party builds must clearly state who made them and that this is not an official release.
3. **The non-official disclaimer** — the text above, verbatim.

### What the trademark policy requires (and what we therefore do)

- Do not use the Ladybird name/logo as our own → we have our own name Limes and our own mark (§2). In the UI, on the site, in social media — never “Ladybird” as the product name.
- Do not hint at official status → “unofficial build” always sits next to any mention of the engine; in the RuStore listing, not “Ladybird for Android”, but “Limes. On the Ladybird engine”.
- Selling merchandise with their name/logo requires written permission. We have no merchandise; if it ever appears, that is a separate letter to them, not a brand book item.

### BSD-2-Clause (the engine and our patches to it)

- The Ladybird engine is BSD 2-Clause, © 2018-present the Ladybird developers. Our patches to the engine are derivative works of BSD code: **they cannot be relicensed**, and the copyright notice and licence text are retained in the build (APK: `LICENSE`/`NOTICE` inside; repository: `LICENSE` in place).
- Portions © 2026 TenLux — for our original parts (the shell, UI, skins, website, the Limes name and logo). These fall under our EULA/terms of service (a separate document, not this brand book; here we fix the boundary: the engine is BSD, ours is ours).
- Third-party components (FFmpeg under LGPL 2.1+, and others) — the third-party notices section of the EULA: the full licence text, the version, and how to obtain the sources and object files for relinking. This brand book doesn't cover that, but it **does not let a designer/developer “simplify” the licence in About** — About shows the disclaimer (§5), not the licence text; the licence texts live in `NOTICE`/the EULA, not in the UI.

### Name collisions (verified, not invented)

- The Italian magazine **Limes** has an app on Google Play (`it.android.limes`). So on **Google Play** it is always “TenLux Limes” with the subtitle “Limes Browser — on the Ladybird engine”, never “Limes” alone; the owner's credit in the listing is mandatory.
- **Lime browser** (`com.lemon.lime`) — so never use “Lime” as a short name, never “Lime Browser”, never a green lime-fruit circle in the icon (that is their territory, not ours; in our mark, lime is an orbit, not a fruit).
- On **RuStore** we found no obvious Limes browser — but keep the “TenLux Limes” credit there too: consistency, and protection in case one appears.
- Do not copy other people's logos (the magazine Limes has its own mark; Lime browser has its own). Our mark is a globe with an orbit (§2) — not an “L”, not a leaf, not a planet with a ring “like everyone else's”.

---

## 6. Differences from competitors and key messages

### The table (for the RuStore listing, the “Why Limes” site page, the press kit)

| | **Limes** (TenLux) | **Vedalia** (kleops9) | **Chrome / Firefox / Opera / Brave** | **Ladybird** (official) |
|---|---|---|---|---|
| What it is | an unofficial Android browser on the Ladybird engine, with its own name and mark | an Android port of Ladybird, renamed (it avoids a name starting with V — to prevent confusion) | heavy browsers on Chromium/Gecko | the official desktop browser, Ladybird engine |
| Engine | independent (not Chromium/Gecko) | Ladybird (port) | Chromium / Gecko | Ladybird (its own) |
| Where it lives | Android, ~80 MB APK, 120 Hz (measured ~120 fps on a Moto G60s) | Android | everywhere, heavy | desktop |
| Ads/trackers | our own ad blocker + our own scriptlet library (BSD-2, 22 scriptlets) | — (we make no claims for it; do not invent) | partially (depends on the browser); Chrome's business model is advertising | — (desktop, early stage) |
| Sandbox | seccomp/W^X, counters “in view” | — | yes (each has its own, invisible) | an engine, not a product |
| Reader mode | yes | — | yes (some of them) | — |
| Private tabs / side menu | yes / drawer | — | yes / varies | — |
| Name | its own (Limes, globe + orbit) | Vedalia (its own, but a confusion risk around “V”) | other people's brands | official, their name |
| Made by | TenLux, Khabarovsk; an unofficial build, the disclaimer is mandatory | kleops9 | Google / Mozilla / Opera / Brave | Ladybird Browser Initiative |

Table rule: about Vedalia and Ladybird we write only what we know (a port, renamed, the official desktop browser). **Do not invent** their features (“they have no ad blocker” — we don't know, so we don't write it). A dash in the table means “we make no claim”, not “they don't have it”.

### Key messages (3–5) — for the RuStore listing, the website, the update shade

1. **“Our own border.”** — ads/trackers are cut off (our own ad blocker + our own scriptlets), a sandbox with visible counters. One keyword: *border*.
2. **“An independent engine — not Chromium, not Gecko.”** — Ladybird (BSD-2), an unofficial TenLux build. Not “our engine” — “on the Ladybird engine”, with the disclaimer.
3. **“Light and fast on real hardware.”** — an ~80 MB APK, ~120 Hz on a Moto G60s (we checked). One number per screen, in lime (§3).
4. **“No Google junk.”** — not “no Google” (a lie; the engine is not about that), but “no junk that a Chromium build drags along”: no built-in giant telemetry, no third-party account at the core. The wording is precise: *junk*, not *Google*.
5. **“Not an official release.”** — we don't hide it, we say it: an unofficial build on the Ladybird engine, made by TenLux. It is both an obligation (trademark policy) and a differentiator: we don't pretend to be who we aren't. Vedalia writes “It's still the Ladybird browser for Android” — we **never** write that: we have our own name, and that is stronger.

Message order: 1 → 2 → 3 → 5 → 4. Number five (non-official status) comes before number four: first who we are, then what's inside.

---

## 7. What to avoid (anti-patterns)

**Name and credit:**
- “Lime” / “Lime Browser” / “Limes” without “TenLux” in stores (a collision with `com.lemon.lime` and `it.android.limes`).
- “Ladybird for Android” / “Ladybird by TenLux” / “our Ladybird” — a trademark policy violation, whether direct or by implication.
- “It's still the Ladybird browser for Android” (Vedalia's formula, not ours) — don't use it, don't use a variation “inspired by” it.
- Starting the description with the engine (“a browser on the Ladybird engine…”) — start with the name: “TenLux Limes. On the Ladybird engine.”

**Mark and colour:**
- Stretching, changing colours, adding shadows beyond the described one (§2), continents without the ring, an orbit without the globe, taking the mark out of the squircle, text in the clear space, a lime background.
- An “L stroke”, an “L loop”, a “crossed-out earth”, a simple ring-shaped limes mark — rejected early variants; don't “bring them back in small doses” in small media (the favicon and the shade use a simplified globe + ring there — that is not a “ring mark”, it is a cut-down version under the §4 rule).
- Lime as a large-area fill, two lime accents on one screen, a disclaimer in lime or cream (muted #8FA78B only).

**Voice and copy:**
- Bureaucratese (“provides”, “high performance”, “tracking protection at the level of”).
- “The most secure browser in the world” / “full protection” — we don't promise that; ours is a *border*, not a *guarantee*.
- “No Google” (a barefaced lie), “our engine”, “official”, “from the Ladybird Browser Initiative”.
- About competitors: don't invent their downsides (a dash in the §6 table means “we make no claim”). Not “Vedalia is the same Ladybird” (we don't know, so we don't write it). The only thing we say about Vedalia: a name starting with V, so people don't mix them up — and that's all.
- A serious tone without irony — “we have a line” with a straight face turns into “we provide a boundary”. The irony is aimed at pomp, not at the user.

**Procedural (for development/support, not for the designer):**
- Don't change colours “because it looks nicer on AMOLED” — the palette is final (§3); changes go through the owner only.
- Don't “improve” the disclaimer wording during localisation — the RU/EN texts are fixed (§5); translation is all-or-nothing, preserving «неофициальная сборка» / “not affiliated”.
- Don't put the full mark at 24 px (the shade uses the simplified one, §4), don't make a favicon with an orbit at 16 px.
- Don't publish previews “by eye” — open `preview-sheet.png` / `notification-variants-preview.png` / `mono-preview.png` before a release.

---

## Summary

- The name **Limes** is Latin for “boundary/border/frontier”: a browser with its own borders (ad blocker + scriptlets cut off junk, a sandbox with visible counters, no Google junk) + a lime accent. Not a “secure browser” — one “that has a line”.
- The mark: dark-green squircle → cream globe with continents inside a cream ring → lime orbit (the far arc behind the globe, the near arc in front with a soft shadow). Clear space = the height of the “L”, a 24 px minimum for the full mark, simplified variants below that. Do not change the colours.
- Palette: #13281A→#091109 background, #2F7757→#0F2A22 globe, #F0FFE3 cream, #B9FF3B lime (one accent per screen), #8FA78B muted text and disclaimer, blueprint rings at 4–10% — backdrop only. Typography is a system sans (Segoe UI/Inter/Roboto), with no invented typeface.
- Media: full colour — app icon/RuStore/GitHub/large icon (256); simplified (globe + ring, no orbit) — favicon 16–48; white mono — on dark, black mono — on light; the shade — ring + orbit only (`ic_stat_limes`), not the full mark.
- Legally: the engine and our patches are BSD-2-Clause (© 2018-present Ladybird developers; Portions © 2026 TenLux), they cannot be relicensed, the notice is retained; the Limes name/mark is our brand; the disclaimer “unofficial build based on the Ladybird engine…” is fixed in RU/EN, and in the UI it is in the muted colour. The credit is always “TenLux Limes” / “Limes Browser — on the Ladybird engine” because of the collisions (the Italian magazine Limes on Play, Lime browser `com.lemon.lime`).
- Differences: an independent engine (not Chromium/Gecko), ~80 MB, ~120 Hz on a Moto G60s, our own ad blocker + 22 scriptlets, “Sandbox in view”, Reader mode, drawer, private tabs. Key messages: “Our own border” → “independent engine” → “light and fast” → “not an official release” → “no Google junk”. Do not invent anything about Vedalia or Ladybird.
- Avoid: “Lime” on its own, “Ladybird for Android”, Vedalia's formula, stretching/shadows/lime fills, two limes on one screen, bureaucratese, “the most secure”, a blunt “no Google”, and other people's downsides in the table.

File: `E:\Workspace\_work\release-032\limes-brandbook-ded.md`. Nothing was changed in the code or repositories.
