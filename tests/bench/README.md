# Benchmark: browsers on two phones

Test page: `fps.html` in this folder.
- `?mode=divs&n=600` — 600 elements moved by CSS transforms;
- `?mode=canvas&n=1500` — 1500 circles drawn on a canvas.

The HUD counts `requestAnimationFrame` and prints FPS every second; the screenshot is taken 14 s after
launching the page and the value is read from the HUD (OCR). Serve the page over HTTP, e.g.
`python3 -m http.server 8091` with `adb reverse tcp:8091 tcp:8091`, and open
`http://127.0.0.1:8091/fps.html?mode=divs&n=600` in each browser.

Devices: Moto G60s (Android 12, 6 GB, 1080x2460, 60 Hz) and TECNO KL7 (Android 14, 8 GB, 1080x2436,
60 Hz). Measured 2026-12-15; Ladybird 0.2.2, other browsers at the versions listed below.

| Browser | transform, Moto | canvas, Moto | transform, TECNO | canvas, TECNO | Battery, mA (TECNO) |
|---|---|---|---|---|---|
| Ladybird 0.2.2 | 15.5 | 23.0 | 21.0 | 26.0 | 804.5 |
| Chrome | 60.0 | 60.0 | 59.6 | 58.6 | 830.9 |
| Firefox 162 | 56.1 | 60.0 | 58.6 | 59.8 | 705.0 |
| Firefox Focus 162 | 56.5 | 19.7 | 57.6 | 46.9 | 736.6 |
| Brave 1.101 | 42.6 | 60.0 | 48.7 | 59.6 | 807.5 |
| DuckDuckGo 5.307 | 39.4 | 59.1 | 57.6 | 59.6 | 837.7 |
| Microsoft Edge 159 | 44.6 | 60.0 | 59.6 | 59.6 | 871.0 |
| Samsung Internet 31 | 45.3 | 59.0 | 59.6 | 59.6 | 777.4 |
| Opera 104 | 41.3 | 60.0 | 59.6 | 59.6 | 851.9 |
| Opera Mini 99 | 58.5 | 60.0 | 48.7 | 59.6 | 737.4 |
| Yandex Browser 26.12 | 42.3 | 59.0 | 58.6 | 59.6 | 843.0 |
| Tor Browser 16.0 | — | — | — | — | — |

Battery: average `current_now` over 3 min on the animated page (`fps.html?mode=divs&n=600`) on the
TECNO, unplugged, brightness 120/255, Wi-Fi on, screen on; home-screen idle at the same brightness:
310.1 mA. It is a stress page, not video playback.

Caveats: one run per browser; the HUD is `requestAnimationFrame`, so background services, a first run
and dialogs can add noise — treat the numbers as indicative (±). **Correction:** an earlier revision of
the README claimed ~38–40 FPS for the 600 transform elements — that was a mistake; the old screenshots
and the new measurements show 15–21 FPS for Ladybird, while the canvas figure (~22) is confirmed.
Tor Browser was not measured (it does not open the local page over a VIEW intent; it needs Tor),
Opera Mini is cloud/data-saving, and memory was not compared because the browsers have different
process models (and `dumpsys meminfo <pkg>` only reports the main process).
