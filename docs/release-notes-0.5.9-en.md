# Limes 0.5.9 — security update (28 December 2026)

**Limes 0.5.9 is a security patch: two cherry-picks from upstream Ladybird (#19920, #20378) and nothing else.** Performance and UI are unchanged, and the 0.5.8.1 composition is untouched: 0.5.8.1 + two security fixes + a version bump. The 0.5.8.1 numbers (wiki/tenlux/x500, FATAL 0) don't need re-measuring — nothing changed there.

> **Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative.** This is not an official Ladybird release.

## What was fixed

- **Extensions no longer "introduce themselves" to sites by their own address (#19920, "LibFetch: Never use the URL of an extension as a referrer").** When an extension page or worker makes a request or navigation, its URL is no longer sent to sites as the Referer, and `document.referrer` no longer receives it. Before, every site that an extension requested something from, linked to or opened got the extension's address with a unique per-profile ID — a site could recognise the user by it and reject requests with an unknown Referer. Local schemes (blob:, data:) were never a referrer; now the extension scheme joins them. An extension can still set the Referer itself through `webRequest`. The change is `Libraries/LibFetch/ReferrerPolicy/AbstractOperations.cpp` (+6 lines) and upstream tests `LibWeb/Extensions/referrer/*`.
- **HSTS now applies to names with a trailing dot (#20378, "LibHTTP+LibWeb+LibWebView: Apply HSTS to names with a trailing dot").** `example.com.` and `example.com` are the same name (the dot only marks a fully-qualified name), but the HSTS policy (the Strict-Transport-Security header and the HSTS preload list) treated them differently: after an HTTPS-only site asked for HTTPS, it still got a plain-HTTP request if a URL wrote its name with a trailing dot — `http://example.com./` bypassed the HSTS upgrade and the connection was unencrypted. Now the trailing dot is dropped before lookup and storage, and saved policies stored under a dotted name are migrated to the canonical one. Cookies are not affected. The change is `ParsedHSTSPolicy`, `ResourceLoader`, `HSTSStore`, `FetchController` + tests.

**Security update; no performance changes.** No CVE claimed: the upstream PRs carry none.

## Installation

- Installs **over 0.5.8.1 / 0.5.8** (0.5.x keeps data: `Settings.json`, DNS settings, per-site zoom). Same base as before: Android 11+ (minSdk 30, targetSdk 35), arm64-v8a, JIT ON, signed by TenLux, package `tech.tenlux.ladybird`; two builds as in 0.5.8.1 — standard (built-in updater 0.5.1) and izzy (no updater, updates via F-Droid).
- **Standard APK:** `limes-0.5.9-arm64.apk` — 95,651,027 bytes (95.7 MB), versionName `0.5.9`, versionCode **57**, built-in updater, SHA-256 `1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20`. **izzy:** `limes-0.5.9-izzy-arm64.apk` — 95,650,523 bytes (95.7 MB), versionName `0.5.9-izzy`, versionCode **1049**, no built-in updater (updates via F-Droid), SHA-256 `453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33`.

## Useful links

- Site: [tenlux.tech/limes](https://tenlux.tech/limes/)
- Release: RU https://tenlux.tech/limes/release-0.5.9/ · EN https://tenlux.tech/limes/release-0.5.9/en/
- GitHub: https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.9 (same scheme as v0.5.8.1)
- Changelog: [changelog.json](https://tenlux.tech/limes/changelog.json)
- 0.5.8.1 stays available; the 0.5.8/0.5.8.1 composition (landscape fix, "Minimal" scrollbar, DNS auto-retry, address-bar auto-hide, W2b, B3.1/3.4a/3.5, hybrid-off) is in the 0.5.8.1 notes — not repeated here.

## Limitations (same as 0.5.8.1)

- **120 Hz on the Moto — known issue:** fast scrolling may show stripes/broken glyphs (a timing race; clean on 60 Hz; workaround — 60 Hz). **Light "wobbling" on the Tecno** (minor, no numbers) — not fixed. **Landscape fps is lower** after rotation (not optimised). 0.5.9 changes none of this and re-measures none of it.
- Honestly: no perf/wobbling/120 promises and no measurements in 0.5.9 — the patch is security-only; the 0.5.8.1 smoke (tenlux ~60 fps, wiki ~50–103, x500 ~102–103, FATAL/ANR=0) remains the numbers reference. QA 0.5.9 (q4-qa, Moto/Tecno): 13 pages 744 pass / 0 fail (Moto and Tecno), x500 105.0 fps on the Moto / 59.6 fps on the Tecno, tenlux scroll 9/9 good (8.33–8.35 ms, p95 16.7), wiki fast-scroll 6/6 (8.33–8.34, p95 8.47–8.55), izzy install/launch ✓, FATAL/ANR 0.
- Fast-scroll artefacts on G57 may still happen (report them); `rejected == 0` hybrid pages were not checked separately (behaviour as in 0.5.8.1); DNS auto-retry T3/T4 on the port not re-checked (expected as 0.5.8.1).

## Checksums

| File | Size | SHA-256 |
|---|---:|---|
| `limes-0.5.9-arm64.apk` | 95,651,027 bytes | `1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20` |
| `limes-0.5.9-izzy-arm64.apk` | 95,650,523 bytes | `453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33` |

TenLux signature (`340eca92…`), package `tech.tenlux.ladybird`; installs over 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 and 0.5.6 with data kept. Unofficial build based on the Ladybird engine, not affiliated with the Ladybird Browser Initiative.
