# rv2off / tiled-replay · битые кадры при быстром скролле — матрица A/B на Moto (28.12.2026, 04:49–04:52 VLAT)

**Задача:** владелец увидел на Tecno candidate-4 битые кадры en.wikipedia при быстром скролле (вертикальные полосы/растянутые глифы/пропуски/«белые листы»); rv2off default на G57. Подозревали rv2off-гейт, shift-opt default (G57), RASTER-AUTO scaled-store.
**Метод:** Moto G60s (`renderer=Mali-G76 MC4`), candidate-4 vc51 / base vc50, en.wikipedia.org (root → Main_Page), `screenrecord` **нативно 1080×2460, 12 Мбит/с, ~9–10 с**, 6–8 быстрых `input swipe 540 1900 540 650 55` с паузой 0.3 с, затем 3 с покоя. Кадры: ffmpeg fps=6, scale=270. Логи: `mx-*-logcat.txt` рядом с `mx-*.mp4`; листы кадров `mx-*-sheet.png`.

## Результаты (все — Moto, нативная запись)

| # | APK | флаги | logcat | кадры |
|---|---|---|---|---|
| A | candidate-4 vc51 (0.5.8-candidate) | `scroll-shift.flag` (+gpu-compositor-active) → **shift ON**, rv2on | `STORE-SHIFT: enabled (maxDelta=420px; source=flag; mali_g57=0)`; `RASTER-SCALE 1080x2285 -> 810x1713 (scale=0.75)` во время скролла | **ПОРЧА** в кадрах 4–13 (`mx-a.mp4`, `mx-a-sheet.png`): дубли строк/блоки «Did you know…», рваные полосы; после остановки скролла — чисто |
| B | candidate-4 vc51 | `gpu-gate-fake.txt`=`Mali-G57 MC2` → **rv2off + shift default ON** (как Tecno) | `GPU-GATE renderer="Mali-G57 MC2" (fake)`; `STORE-SHIFT: enabled (maxDelta=800px; source=g57-default; mali_g57=1)` | **ПОРЧА** в кадрах 4–11 (`mx-b.mp4`, `mx-b-sheet.png`) — воспроизводит Tecno |
| D | candidate-4 vc51 | **`renderer-v2-off.flag` ONLY** → rv2off, **shift OFF** | `STORE-SHIFT: disabled (source=none; mali_g57=0; ...)`; `rv2-gate.txt: renderer_v2=off explicit_off=true mali_g57=false` | **ПОРЧА** в кадрах 5–15 (`mx-d.mp4`, `mx-d-sheet.png`) — при нативной записи! |
| C | **base vc50** `Limes-057-vc53-i32-q1-vc50.apk` (0.5.7, **без shift-кода**, rv2 on, wiki → tiled/replay) | только `gpu-compositor-active.flag` | нет строк `STORE-SHIFT`/`GPU-GATE`/`rv2-gate` (base); есть `AHB-STORE zero-copy`, `RASTER-AUTO`; versionCode=50/0.5.7 | **ПОРЧА** в кадрах 4–15 (`mx-c.mp4`, `mx-c-sheet.png`) — та же картина |

## Выводы

1. **Порча — pre-existing баг tiled/replay-пути (old replay): воспроизводится на базе 0.5.7 vc50** (без shift-кода и без rv2off-гейта; wiki идёт через tiled replay, т.к. quad-plan её не покрывает — `not-quadplan`). Это не регрессия 0.5.8.
2. **rv2off-гейт не виноват:** candidate-4 + rv2off-only (shift выкл) тоже бьётся (D); quad-plan-страницы (rv2on, где plan покрывает) — чисто.
3. **STORE-SHIFT не первопричина:** (D) и base vc50 (C) бьются без shift. Shift, вероятно, добавляет/усиливает артефакты (свой band-blit + snapshot prev store), но чинить только его (candidate-5 = shift default OFF) недостаточно — wiki будет биться и без shift (D/C).
4. Мой более ранний «чистый» Moto-прогон candidate-4 + rv2off-only (`rv2off-c4.mp4` 10 флингов, `rv2off-c4c.mp4` 18 флингов) — **артефакт записи 540×960** (низкая нагрузка/другой тайминг): при нативной записи 1080×2460 порча стабильна. Не считать его доказательством чистоты rv2off.
5. На Tecno в обоих репро (rv2off и rv2on) был shift ON (source=g57-default) — но, по (C)/(D), это совпадение, а не причина.

## Куда копать в tiled/replay (гипотезы по коду candidate-4 / 0.5.7)

- **H1 scratch-reuse:** `tiles.rs:927–1000` (`raster_layer`): общий кэш `raster_scratch_surfaces[2]`; `replay_into_scratch_and_copy_into_tiles` (tiles.rs:1054): `raster.clear(scratch)` → replay → `raster.draw_surface(target, scratch, …)`; C++ `CompositorState.cpp:2300 surface_draw_surface`: `source->sk_image_snapshot()` (`PaintingSurface::sk_image_snapshot` = `impl().surface->makeImageSnapshot()` — на GPU это view на текстуру scratch) + `Gfx::draw_tile_image_rect`; если scratch перезаписывается следующим батчем/кадром до завершения GPU-чтения → тайлы читают новый scratch → рваные блоки/полосы. **Тест:** уникальный scratch на батч (не кэшировать `raster_scratch_surfaces`), либо `raster.flush_surface(scratch)` перед clear/после replay; либо все батчи direct-путём.
- **H2 tile-pool reuse:** `TilePool` spare (`take_surface_of_spare_tile` tiles.rs:236, `spare_own_surface`, `create_tile_surface_on_backend_of` 1098 → `create_presentable_surface`/AHB): поверхность тайла отдаётся под новый контент, пока прошлый кадр ещё читает её текстуру. **Тест:** не возвращать/не переиспользовать tile-поверхности во время скролла.
- **H3 store/composite:** `composite_frame_from_layers` блиты tile→store через `draw_surface` (снапшот) и `copy_from_surface` (там есть `source.flush_gpu_work()`; в `surface_draw_surface` — нет); AHB-store (`zero-copy AHB store`) + swapchain (RASTER-AUTO scaled surface) — возможен race с GPU-чтением; тест: отключить AHB-store / scaled-режим (raster-scale off).
- **H4 record spans / scroll offsets:** `tile_keys.record_spans_of_tiles` + `raster_scroll_offsets` — если offset/span от прошлого кадра, глифы рисуются со сдвигом; но паттерн (рваные блоки, повторы, «белые» куски) больше похож на порчу буфера, чем на ровный сдвиг.
- Почему quad-plan чист: он рисует стор напрямую (без тайлов/scratch), а wiki `not-quadplan` → tiled. Отдельный вопрос — почему quad-plan отвергает wiki (reason в `QUADPLAN: tiles=… reason=…` при diag), но это не отменяет баг tiled-пути.

## Файлы
`mx-a.mp4`, `mx-a-logcat.txt`, `mx-a-sheet.png`; `mx-b.*`; `mx-c.*`; `mx-d.*`; `rv2off-c4.mp4`, `rv2off-c4-logcat.txt`, `rv2off-c4-sheet.png`; `rv2off-c4c.mp4`, `rv2off-c4c-logcat.txt`, `rv2off-c4c-sheet.png` (540×960 — чисто, артефакт нагрузки); `rv2off-c4b.*` (540×960, 10 флингов). Скрипт-анализ: `groove_analyze2.py`-стиль (extract fps=6, scale=270, stats dark_frac/mean, sheet).
