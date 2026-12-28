# H6KEY-RESULT — keying (`tile-redraw-all`) и H6 (`tile-no-window-server`): исключены; H6-флаг оказался no-op (window_server_compositing и так off)

**Дата:** 28.12.2026, 05:19–05:39 VLAT · **Moto G60s** (`Mali-G76 MC4`), нативно 1080×2460, wiki `/wiki/Main_Page`, 6 быстрых fling'ов, `screenrecord --time-limit 10 --bit-rate 12M`. **Tecno не трогал.**
**Сборка:** `release-058/Limes-058-h6key.apk`, 95 636 435 Б, sha256 `395aa73e31b02acd1a388b39caa5352d69a17470029dc63e567e431bd11695bf`, vc52/0.5.8-candidate (05:25:46, p400 `release-056/ux-5b3/p400-build-h6key.sh`, лог `build-h6key.log`). **Коммит `88a13c6a77e`** (`feat/058-tiled-scratch-h1` /root/lb-cand4; от `b1546e64b44`; `tiles.rs`, `layers.rs`). Патч `h6key_patch2.py`.
**Флаги:** `tile-redraw-all.flag` (или `tile-reraster-all.flag`) — keying: каждый показанный тайл растеризуется каждый кадр, игнорируются `pooled.holds_current_pixels`, реюз `tile_pool` по content_hash, spare/held-поверхности; заменённые поверхности не кладутся в spare. `tile-no-window-server.flag` — H6: `window_server_shows_tiles=false`.
**Примечание:** Wikipedia была временно недоступна (05:26–05:35: host curl `000`/timeout, Moto пустая/«СТРАНИЦА НЕ ОТВЕЧАЕТ», `LadybirdManifest: pending`); Wayback отдал «Too many requests»; habr не загрузился, lenta/example грузятся quad-plan'ом (`QUADPLAN: tiles=false reason=ok`, TILE-* нет) — не репро. После возврата wiki (05:35:33, host 301/200) прогоны сделаны на живой wiki; два запуска подвисали на загрузке — отбракованы по check-скриншоту (mean≈28); валидные — ниже.

## Результаты (валидные, Moto нативно)

| # | флаги | лог | файлы | кадры |
|---|---|---|---|---|
| cached-контроль | нет (только gpu-diag) | `TILE-EXP-FLAG: tile_redraw_all=false` | `h6k-cached.mp4`, `h6k-cached-diag.txt`, `h6k-cached-logcat.txt`, `h6k-cached-frames.png` | **ПОРЧА**: кадры 5–10 (дубли строк/блоки, полосы) |
| **keying** | `tile-redraw-all.flag` | `tile_redraw_all=true` | `h6k-redraw.mp4`, `h6k-redraw-diag.txt`, `h6k-redraw-logcat.txt`, `h6k-redraw-frames.png` | **ПОРЧА**: кадры 4–11 — не отличается от контроля |
| **H6** | `tile-no-window-server.flag` | ⚠️ `TILE-EXP-FLAG: tile_no_window_server` **отсутствует** — helper не вызван (short-circuit `window_server_compositing.is_ok()` = false) | `h6k-nows.mp4`, `h6k-nows-diag.txt`, `h6k-nows-logcat.txt`, `h6k-nows-frames.png` | **ПОРЧА**: кадры 3–9 |

## Выводы

1. **Keying / актуальность тайлов — исключено:** принудительная перерисовка ВСЕХ показанных тайлов каждый кадр (без pixel-reuse `holds_current_pixels`, без реюза `tile_pool` по content hash, без spare/held-поверхностей) **порчу не убирает**. Старые пиксели/held/border-переиспользование не причина (по крайней мере, не единственная).
2. **H6 — presentable/AHB-тайлы:** флаг `tile-no-window-server.flag` **не изменил поведение** — `window_server_shows_tiles` уже `false` в базовом прогоне (иначе helper бы залогировался: `window_server_compositing.is_ok()` false → short-circuit). Т.е. на Moto тайлы и так создаются не-presentable (`create_surface_on_backend_of`), H6 в этой части не при чём / не проверяем этим флагом. (Остаётся AHB-стор/swapchain-present, но это уже не «presentable tile surfaces».)
3. **Что осталось (следующие дешёвые тесты):**
   - **H5 — `rects_painted_straight`/damage:** области, которые считаются «уже нарисованными прямо в сторе» (`raster_layer` → `rects_painted_straight` → `composite_frame_from_layers`), при скролле/смене стора могут не совпадать с реально нарисованным → в кадр попадает старый стор/дырки. Тест: флаг, запрещающий straight-области (всегда `copy_into` из тайлов + `clear`), или форс полного damage/полного композита.
   - **Tile keying по `tile_keys`/coords (не то же, что redraw-all):** даже при перерисовке всех тайлов содержимое тайла выбирается по `tile_keys`/`content_hash`/record spans; H4 (`nospans`) не помог, но связка «redraw-all + nospans» и корректность `tile_keys.tile(coord)` (какой контент назначен coord'у при scroll offsets) не проверялись; сброс `tile_keys`-кэша на каждый кадр — кандидат.
   - **clip/`draws_reaching_into`/`with_tile_border`-геометрия**, **общий glyph/raster-кэш** (`raster_cache`/Skia atlas), **`RasterSpaceGeometry`/`raster_scroll_offsets`** (кэш геометрии по scroll offsets — `DIAG TILE-KEY-DELTA`/`TILE-REUSE`), `state.transformed(...)`/матрицы при композите тайлов.
   - По симптому «блоки по границам тайл-столбцов» — похоже на порчу содержимого тайлов/их отрисовки (replay в тайл), а не на keying: стоит смотреть `replay_with_scroll_offsets`/SkiaPainter (glyph-кэш, clip) при быстром скролле и `SkiaPainter::start_canvas`.

## Moto после теста (05:38:51)
`Limes-058-h6key.apk` (vc52, lastUpdate 05:26:19), флаги — только `gpu-compositor-active.flag` (`gpu-diag`, `tile-*`, `gpu-gate-fake` сняты, `diag.log` удалён); unlocked; stayon off; timeout 60000; accel 1/user 0; uimode yes; Settings.json исходный; открыт tenlux release. `lb-msaa` — `feat/057-candidate` clean. Ветка `feat/058-tiled-scratch-h1` @`88a13c6a77e` (не мержена).

## Файлы
`Limes-058-h6key.apk`, `h6key_patch2.py`, `p400-build-h6key.sh`, `build-h6key.log`, `h6k-cached.*`, `h6k-redraw.*`, `h6k-nows.*`, `h1_analyze.py`, `H6KEY-STATUS.md` (хроника блокера), `TILED-H234-RESULT.md`, `TILED-SCRATCH-FIX.md`, `RV2OFF-FASTSCROLL-MATRIX.md`.
