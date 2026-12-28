# TILED-SCRATCH-FIX — H1-эксперимент: переиспользование tile-scratch / GPU-wait / direct-replay. Итог: H1 ИСКЛЮЧЕНА

**Дата:** 28.12.2026, 05:00–05:06 VLAT · **Устройство:** Moto G60s (`renderer=Mali-G76 MC4`), нативная запись 1080×2460 · **Tecno не трогал.**
**База:** candidate-5 `cc9df74033e` (shift-opt opt-in, rv2off-гейт на месте, vc52). **H1-коммит:** `e1dd7fdef97` (ветка `feat/058-tiled-scratch-h1` в `/root/lb-cand4`; от candidate-5; меняется только `Services/Compositor/Rust/src/presenting/tiles.rs`). **APK:** `release-058/Limes-058-h1-tilescratch.apk`, 95 635 171 Б, sha256 `2090fd470f0c0d1c3a47e7a69f7c29fe82139c93690f19e76ab665af3996392c` (vc52 / 0.5.8-candidate, собран 05:00:56; скрипт `release-056/ux-5b3/p398-build-h1-tilescratch.sh`, лог `release-058/build-h1-tilescratch.log`; JIT ON).
**Патч:** `release-058/h1_tiles_patch.py`. Режимы через `files/tile-scratch.flag`: `unique` = свежий scratch на каждый батч (не кэшируется в `raster_scratch_surfaces`), `flush` = `raster.flush(scratch)` (синхронный GPU-wait) после копирования scratch→тайлы, `direct` = все тайлы рисуются прямо в свои поверхности (scratch не используется вовсе), нет файла/иное = старое поведение. Лог режима: `files/diag.log` строка `TILE-SCRATCH-MODE: mode=…` (при `gpu-diag.flag`); подтверждено в каждом прогоне (`mode=0/1/2/3`).
**Метод:** Moto, `https://en.wikipedia.org/`, `screenrecord --time-limit 10 --bit-rate 12M` (нативно 1080×2460), `sleep 0.8` → 6× `input swipe 540 1900 540 650 55` с паузой 0.3 с → `sleep 3`. Кадры: ffmpeg fps=6, scale=270. Флаги: `gpu-compositor-active.flag` + `gpu-diag.flag` (для строки режима; в cand5-default — без diag); `rv2-gate.txt` = `renderer_v2=on … mali_g57=false`, `STORE-SHIFT: disabled (opt-in only)` → shift/rv2off исключены by design. Анализ: `h1_analyze.py`.

## Результаты (все — нативная запись, Moto)

| режим | файл | TILE-SCRATCH-MODE | кадры |
|---|---|---|---|
| **cached** (контроль, старое поведение) | `h1-cached.mp4`, `h1-cached-logcat.txt`, `h1-cached-diag.txt`, `h1-cached-frames.png` | mode=0 (флага нет) | **ПОРЧА**: кадры 3–12 (дублированные строки/блоки, вертикальные полосы) |
| **unique** (свежий scratch на батч) | `h1-unique.mp4`, `h1-unique-*`, `h1-unique-frames.png` | mode=1 `raw="unique"` | **ПОРЧА**: кадры 3–12 — не отличается от контроля |
| **flush** (`raster.flush(scratch)` после копирования → GPU-wait) | `h1-flush.mp4`, `h1-flush-*`, `h1-flush-frames.png` | mode=2 `raw="flush"` | **ПОРЧА**: кадры 3–10 |
| **direct** (все тайлы прямо в свои поверхности, scratch не используется) | `h1-direct.mp4`, `h1-direct-*`, `h1-direct-frames.png` | mode=3 `raw="direct"` | **ПОРЧА**: кадры 3–10 |
| **candidate-5 default** (без diag/флагов; rv2on, shift OFF, wiki→tiled) — контроль на финальном кандидате | `h1-cand5-default.mp4`, `h1-cand5-default-logcat.txt`, `h1-cand5-default-sheet.png` | — (gpu-diag не ставился) | **ПОРЧА**: кадры 9–12 (dark_frac 0.20 на кадре 12) |

## Выводы

1. **H1 (переиспользование scratch-поверхностей тайлов / отсутствие GPU-wait перед переиспользованием / сам scratch-путь) — ИСКЛЮЧЕНА.** Ни «уникальный scratch на батч», ни `flush(scratch)` (GPU-wait), ни полный обход scratch (direct-растеризация каждого тайла в его собственную поверхность) порчу не убирают — картина та же, что в контроле.
2. **candidate-5 default тоже бьётся** (`h1-cand5-default`: shift OFF, rv2 on, wiki→tiled) — подтверждает вывод матрицы: shift-default-ON ни при чём; candidate-5 не фикс wiki-порчи.
3. Значит, причина — не в scratch-копировании, а **глубже в tiled-пути** (что остаётся общим для всех 4 режимов и base vc50):
   - **H2 — пул/переиспользование tile-поверхностей**: `TilePool` spare (`take_surface_of_spare_tile` tiles.rs:236), `spare_own_surface`, `create_tile_surface_on_backend_of`→`create_presentable_surface` (AHB). Все режимы H1 продолжали брать поверхности из пула; если поверхность тайла переиспользуется под новый контент, пока прошлый кадр/композит ещё читает её текстуру (или AHB-present идёт асинхронно) → блоки старого контента/полосы. **Тест:** не возвращать/не брать spare-поверхности во время скролла (или отключить window-server-presentable путь/AHB-тайлы).
   - **H3 — композит тайлов в стор / AHB**: `surface_draw_surface` (`CompositorState.cpp:2300`, `sk_image_snapshot`+`draw_tile_image_rect`), `copy_from_surface`, `draw_surface` тайлов→стор; в `copy_from_surface` есть `source.flush_gpu_work()`, в `surface_draw_surface` — нет; сюда же RASTER-AUTO scaled surface и AHB-store. **Тест:** добавить flush/синхронизацию в `surface_draw_surface`/перед композитом; отключить zero-copy AHB/RASTER-AUTO scaled.
   - **H4 — keying/record spans/scroll offsets**: `tile_keys.record_spans_of_tiles`, `replay_with_scroll_offsets(..., geometry.raster_scroll_offsets())`, `TileKey`/content hash; неверные spans/сдвиг на кадре скролла дают повторяющиеся строки. **Тест:** в `replay_tiles` передать `record_spans=None` (replay всего листа в каждый тайл) / отключить переиспользование tile-key кэша — если пропадёт, копать keying/offsets.
   - **H5 — `rects_painted_straight`/damage**: области, считающиеся уже нарисованными в сторе (`raster_layer`→`rects_painted_straight`→`composite_frame_from_layers`), могут не совпадать с реально нарисованным при смене стора/скролле.
4. Что именно чинить: следующий дешёвый тест — H2 (запретить reuse tile-поверхностей) и/или H4 (replay без record spans). Сборка по накатанному: H1-ветка `e1dd7fdef97` уже с переключателем режимов — можно добавить туда ещё флаг (например `tile-reuse.flag`) и пересобрать (~5,5 мин с полной пересборкой Rust-крейта на checkout; инкремент внутри той же ветки быстрее).

## Файлы
`Limes-058-h1-tilescratch.apk`; `h1_tiles_patch.py`; `p398-build-h1-tilescratch.sh`; `build-h1-tilescratch.log`; `h1_analyze.py`; `h1-cached.*`, `h1-unique.*`, `h1-flush.*`, `h1-direct.*`, `h1-cand5-default.*` (mp4/logcat/diag/frames/sheet); `RV2OFF-FASTSCROLL-MATRIX.md` (предыдущая матрица); ветка `feat/058-tiled-scratch-h1` @`e1dd7fdef97` в `/root/lb-cand4` (не мержена; `lb-msaa` возвращён на `feat/057-candidate` clean).

## Moto после теста (05:05:57)
candidate-5 vc52 (`Limes-058-candidate-5.apk`, lastUpdate 05:04:58), флаги — только `gpu-compositor-active.flag` (`gpu-diag`, `tile-scratch`, `gpu-gate-fake`, `renderer-v2-*` сняты, `diag.log` удалён); unlocked; stayon off; timeout 60000; accel 1/user 0; uimode yes; Settings.json исходный; открыт tenlux release. **Moto свободна.**
