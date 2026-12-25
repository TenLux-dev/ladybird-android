# GPU glitch regression kit

Compositor regressions seen on a MediaTek device (TECNO KL7, 1080x2436) that
screenshots taken after scrolling missed: they show up for a frame or two while
scrolling or while an animated ad repaints. This kit reproduces them locally and
checks captures with simple heuristics.

Keep it in the release checklist: before shipping a build, run the still repro
and, when possible, the rutube runs on a device where the glitch was seen.

## What is covered

* `pages/anim-iframe.html` + `ad-frame.html` — an animated ad iframe in a feed
  under a sticky header. Before the 0.2.2 flush fix it flickered at ~half of
  the still frames: the ad creative was drawn at (0,0) over the page.
* `pages/anim-iframe.html` variants: `anim-iframe-opacity.html` (opacity
  animation in the iframe — also glitched), `anim-iframe-wc.html` (static
  `will-change: transform` — clean), `anim-iframe-bg.html` (background colour
  animation — clean), `iframe-static.html` (static iframe — clean).
* `pages/anim-iframe-top.html` — the same animated iframe as the first block
  under the header (a closer layout to an ad slot at the top of a feed).
* `pages/canvas-test.html` — an animated canvas creative (redraws every frame
  and calls `toDataURL`), the shape of the rutube PREMIER ad that exposed the
  canvas-flush bug.
* `pages/anim-ad.html` — a CSS transform animation in the main page, no iframe
  (control: clean).
* `pages/glitch.html` — sticky header + big in-flow ad card + cards (the old
  sticky/fixed ghost repro; clean since the z-order fix).

## Capturing

`device/caprun.sh`, `device/capstill.sh`, `device/capslow.sh` are on-device
shell scripts (copy to `/data/local/tmp/` and run with `sh`); they write raw
screencaps and top-band extracts (full screen y 100..1099) into `/sdcard/capdir`,
then pull the directory as a tar.

```bash
cd pages && python3 -m http.server 8091 &
adb -s "$DEVICE" reverse tcp:8091 tcp:8091
adb -s "$DEVICE" push device/capstill.sh /data/local/tmp/
adb -s "$DEVICE" shell am start -a android.intent.action.VIEW \
  -d http://127.0.0.1:8091/anim-iframe.html tech.tenlux.ladybird
sleep 5
adb -s "$DEVICE" shell sh /data/local/tmp/capstill.sh
adb -s "$DEVICE" exec-out "cd /sdcard/capdir && tar cf - ." > still1.tar
python3 device/check_still.py still1.tar      # expect: GLITCH=[], TOTAL 0
```

* `capstill.sh` — 12 frames without scrolling (~5 fps).
* `caprun.sh` — 7 frames before + 7 after each of two fast swipes (scroll).
* `capslow.sh` — 20 frames around two slow 900 ms drags (scroll frames).
* `check_still.py` / `check_scroll.py` — flag frames whose bright band is too
  large (ad covering the screen) or whose top strip is bright (ad over the
  header); a clean run ends with `TOTAL GLITCH FRAMES: 0`.

## rutube

The PREMIER branding block ("Уже в подписке RUTUBE × PREMIER" with the
"Каменская" ad) is served only sometimes and lazy-loads: open `https://rutube.ru/`,
wait ~25 s, take a screenshot and run `python3 device/is_premier.py shot.png`
until it reports `PREMIER= True` (the block is either at the top over the header
— glitched — or below the tabs — clean). Then run `capslow.sh` twice and check
with `check_scroll.py`: before the 0.2.2 fixes the block stayed pinned at the
top over the header while scrolling; the header must stay visible and the block
must scroll away (20/20 frames clean on the 0.2.2 build, `8cddf762a5`).

Also useful on rutube: 6-8 fast scroll runs (`caprun.sh`) checked with
`check_scroll.py` — 0 glitch frames after 0.2.2.
