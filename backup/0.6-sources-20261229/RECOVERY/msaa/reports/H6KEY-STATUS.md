# H6KEY-STATUS — keying / H6: сборка готова, тесты заблокированы недоступностью Wikipedia (сеть) · 05:26–05:31 VLAT

## Сборка (готова)
- **`release-058/Limes-058-h6key.apk`**, 95 636 435 Б, sha256 `395aa73e31b02acd1a388b39caa5352d69a17470029dc63e567e431bd11695bf`, vc52/0.5.8-candidate (05:25:46; p400 `release-056/ux-5b3/p400-build-h6key.sh`, лог `build-h6key.log`).
- **Коммит `88a13c6a77e`** (`feat/058-tiled-scratch-h1` в `/root/lb-cand4`, от `b1546e64b44`; `Services/Compositor/Rust/src/presenting/tiles.rs`, `layers.rs`). Патч `h6key_patch2.py`. `lb-msaa` возвращён на `feat/057-candidate` clean.
- Флаги (все — flag-only; лог `TILE-EXP-FLAG: …` в `files/diag.log` при `gpu-diag.flag`):
  - **`tile-redraw-all.flag`** (или `tile-reraster-all.flag`) — keying/актуальность: каждый показанный тайл растеризуется каждый кадр: игнорируется `pooled.holds_current_pixels` (не `continue`), игнорируется реюз `tile_pool` по content_hash (всегда `_ =>` ветка, новая поверхность), не берутся spare/held-поверхности, заменённые поверхности не кладутся в spare (чтобы пул не рос);
  - **`tile-no-window-server.flag`** — H6: `window_server_shows_tiles=false` → тайлы не создаются как presentable/AHB (`create_surface_on_backend_of`), всё через compositor-стор.

## Блокер: Wikipedia перестала открываться (сеть) — тесты НЕ выполнены
- Хост (WSL): `curl https://en.wikipedia.org/` → `000` timeout 8–10 с; `ru.wikipedia.org` → `000` (05:29–05:31). Т.е. проблема не в сборке.
- Moto: `example.com` грузится нормально (`moto-ex-s.png`, mean 34.9; h6key build рисует) → сборка рабочая; `en.wikipedia.org` (и `en.m.wikipedia.org/wiki/Wikipedia`) — пустая страница / «СТРАНИЦА НЕ ОТВЕЧАЕТ» (`moto-now2-s.png`, `moto-now3-s.png`, `moto-wiki-check2-s.png`, mean 28, URL в тулбаре без заголовка, `LadybirdManifest: pending`).
- Запись `h6k-cached.mp4` (106 КБ, mean 26) — **невалидна** (экран пустой/загрузка), не считать контролем. `h6k-cached-diag.txt` (10.9 КБ) — от первого запуска до подвисания; `TILE-EXP-FLAG` в нём нет (tiled-ветка не дошла/не залогировалась до зависания).
- Ранее (05:15–05:17, H234 build) wiki грузилась нормально → похоже на временную недоступность/троттлинг Wikipedia.

## Что делать, когда Wikipedia вернётся
1. `adb install -r -d -t release-058/Limes-058-h6key.apk` уже стоит на Moto (vc52, 05:26:19).
2. На Moto: `touch files/gpu-compositor-active.flag files/gpu-diag.flag` (+ нужный exp-флаг), `am force-stop`, `am start -a VIEW -d 'https://en.wikipedia.org/' -n tech.tenlux.ladybird/.LadybirdActivity`, sleep 10, `screenrecord --time-limit 10 --bit-rate 12M` + 6×`input swipe 540 1900 540 650 55` (пауза 0.3), pull, `python3 release-058/h1_analyze.py <mp4> <prefix>` → лист кадров; контроль — без exp-флагов.
3. Прогоны: **cached-контроль** → **`tile-redraw-all.flag`** → **`tile-no-window-server.flag`** (H6). Если redraw-all чист → баг в pixel-reuse/keying; если H6 чист → presentable/AHB-тайлы; если оба бьются → H5/`rects_painted_straight`/clip/glyph-кэш.

## Состояние Moto на 05:31
`Limes-058-h6key.apk` (vc52, lastUpdate 05:26:19), флаги — только `gpu-compositor-active.flag` (`gpu-diag`, `tile-*`, `gpu-gate-fake` сняты, `diag.log` удалён); `stayon off`, `timeout 60000`, `accel 1/user 0`, `uimode night yes`, Settings.json исходный; экран заблокирован после затухания (deviceLocked=1) — разблокируется паттерном 1-2-3-5-8. `lb-msaa` — `feat/057-candidate` clean. Tecno не трогал.
