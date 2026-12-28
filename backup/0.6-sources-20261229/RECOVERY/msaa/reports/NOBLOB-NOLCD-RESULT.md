# NOBLOB-NOLCD-RESULT — `glyph-no-textblob` и `glyph-no-lcd`: НЕ чистят; text_blob-кэш и LCD-текст исключены

**Дата:** 28.12.2026, 06:26–06:37 VLAT · Moto G60s, нативно 1080×2460, wiki `/wiki/Main_Page`, 6 быстрых fling'ов. Tecno не трогал.

## Сборки
- **`Limes-058-noblob.apk`** — 95 642 055 Б, sha256 `6144fd54ba0d334ec7b3cad735285a5ffab500269dc7757d219511a96ea974eb`, коммит **`bcb1394bc2a`** (`feat/058-tiled-scratch-h1`, от `473c1982d73`; `DisplayListRasterCache.cpp`): флаг **`glyph-no-textblob.flag`** — `DisplayListRasterCache::text_blob` при флаге сразу `return make_text_blob(font, scale, glyphs, font_smoothing, uses_lcd_text)` (ни lookup, ни add; SkTextBlob строится заново каждый run).
- **`Limes-058-glyph-nolcd.apk`** — 95 642 147 Б, sha256 `f57c6001b83fb0c3af584caabd8ad1b0f824cb2e14ab3c2148db9d785d8bf03e`, коммит **`bf2f80f48dd`** (`SkiaPainter.cpp`): флаг **`glyph-no-lcd.flag`** — в `play_command(DrawGlyphRun)` `uses_lcd_text = false` (только grayscale AA).

## Результаты (Moto, нативно)
| флаг | AGG | кадры |
|---|---|---|
| `glyph-no-textblob` | `frames=60 hybrid=23 oldpath=37 accepted_quads=8038 rejected_runs=432` (обычная смесь) | **ПОРЧА** (кадры 4–10; spike dark_frac 0.19 на кадре 12; `noblob.mp4`, `noblob-diag.txt`, `noblob-frames.png`) |
| `glyph-no-lcd` | `frames=60 hybrid=18 oldpath=42 accepted_quads=5868 rejected_runs=331` | **ПОРЧА** (кадры 4–10; `nolcd.mp4`, `nolcd-diag.txt`, `nolcd-frames.png`) |

→ **Кэш `text_blob` — исключён** (свежий SkTextBlob каждый run — та же порча). **LCD/subpixel-текст — исключён** (grayscale AA — та же порча).

## Про scroll offsets в glyph-ранах (проверка по коду, как просил q4-jit)
- В old-replay scroll offsets применяются **через canvas-матрицу**, а не правкой каждой команды: в `replay.rs` тест `runs_on_a_culled_back_face_are_skipped_and_scroll_offsets_enter_the_palette` → `PainterEvent::SetMatrix(base.multiplied(translation_matrix(0.0, -31.0, 0.0)))`; `scroll_offsets` в `ReplayContext` используются точечно (скроллбар: 820–826) и в `without_scroll_offsets*`. Т.е. glyph-раны (как и остальные команды) получают скролл матрицей → в oldpath координаты не «stale».
- В hybrid `draw_quad_plan` перед каждым квадом `painter.set_matrix(&matrix)` (`matrix = base_matrix.multiplied(mapped.matrix)`), т.е. та же живая матрица → глиф-квад тоже получает скролл матрицей. `command.rect`/`translation` в payload — в не-скролл-координатах (frozen), что согласуется с матрицей.
- Т.е. гипотеза «replay не сдвигает DrawGlyphRun» по коду не подтверждается (сдвиг идёт матрицей для всех команд). Остаётся общий для обоих путей **Skia GPU glyph-рендер (атлас/`drawTextBlob`/`draw_glyph_run`)** или состояние canvas (clip/matrix/m_save_count/`m_direct_alpha`/`m_opaque_text_background`) в момент отрисовки глифов при быстром скролле.

## Что уже исключено (сводно)
tiles (straight-all), damage (full-damage), scratch (unique/flush/direct), spare/held, record spans, store-flush (H3a), per-draw flush (H3b), scaled-store (H7), presentable/AHB tiles (H6), shift, batching/queue (flush fix, never-queue), present-sync (FIFO, gpu-sync), rounded-cache, raster-run-cache, cached glyph-run *image* (glyph-direct), cached glyph-run *quad* (reject→oldpath: oldpath тоже бьётся), **text_blob cache**, **LCD text**.
Общий знаменатель оставшегося: **SkiaPainter glyph path**: `draw_glyph_run` → `canvas.drawTextBlob` → Skia glyph atlas (GrAtlasManager) / Skia deferred ops; либо canvas state при массовом glyph-реплее.

## Следующие шаги (предложения)
1. **Glyph atlas / Skia GPU text**: проверить, рисуя текст **путями** (SkFont::getPath / SkTextBlob → path → drawPath) или отключив glyph-атлас (напр. `SkGraphics::SetFontCacheLimit`/`SkStrikeSpec`? проще: raster-путь текста) — если чисто → порча в атласе (upload/eviction/flush при быстром скролле).
2. **Логировать** на битом кадре `rect`/`translation`/`glyph_bounding_rect`/matrix в `draw_glyph_run` (например, при overflow/вне вьюпорта) + сравнить corrupt vs clean кадры; или нарисовать глиф-ран как bounding-box fill для визуализации места.
3. Проверить `m_save_count_of_canvas_before_painting`/`m_direct_alpha`/`m_opaque_text_background` при hybrid (между квадами set_matrix, но save_count не меняется?) и `text_blob`-ключ (уже неактуально — кэш обойдён).
4. `reject-glyph` почему план невалиден (caps/hard_reject) — отдельно, если понадобится.

## Состояние
Moto: candidate-5 vc52, только `gpu-compositor-active.flag`, unlocked, stayon off, timeout 60000, accel 1/user 0, uimode yes, Settings.json исходный, tenlux. `lb-msaa` — `feat/057-candidate` clean. Ветка `feat/058-tiled-scratch-h1` @`bf2f80f48dd` (не мержена). Tecno не трогал.
