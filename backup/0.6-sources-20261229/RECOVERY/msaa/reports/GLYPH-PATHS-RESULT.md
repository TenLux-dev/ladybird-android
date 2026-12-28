# GLYPH-PATHS-RESULT — `glyph-as-paths.flag`: текст путями (без Skia glyph-атласа) — порча ОСТАЁТСЯ → атлас/drawTextBlob исключены

**Дата:** 28.12.2026, 06:38–06:50 VLAT · Moto G60s, нативно 1080×2460, wiki `/wiki/Main_Page`, 6 быстрых fling'ов. Tecno не трогал.

## Сборка
- **`release-058/Limes-058-glyph-paths.apk`** — 95 643 783 Б, sha256 `488fa676771afd6282b7d34b3f19381afe5775c698aacb851a7bfa8a45421429`, коммит **`d3ea7ed0829`** (`feat/058-tiled-scratch-h1`, от `bf2f80f48dd`; `SkiaPainter.cpp`; патч `glyph_paths_patch.py`).
- Первая попытка (`dcb4db07afb`) не собралась: в этом Skia `SkFont::getPath(SkGlyphID)` возвращает `std::optional<SkPath>` (1 аргумент), у `SkPath` нет `offset`/`addPath` → починил: `SkPathBuilder::addPath(*glyph_path, dx, dy)`; вторая сборка OK (инкремент 87 с).
- Флаг **`glyph-as-paths.flag`**: в `play_command(DrawGlyphRun)` при флаге — `skia_font(font(command.font_id), command.scale, false)` → для каждого глифа `sk_font.getPath(glyph_id)` → `SkPathBuilder::addPath(path, position.x*scale, (position.y+ascent)*scale)` → `canvas.translate(translation)` (+ `vertical_glyph_run_rotation` для вертикальных) → `canvas.drawPath(path, paint)` (anti-alias, color, stroke если `stroke_width>0`). `drawTextBlob`/`text_blob`/glyph-атлас **не используются вовсе**.

## Результат
`glyph-paths.mp4` (+ `-diag.txt`, `-logcat.txt`, `glyph-paths-frames.png`): `QUADPLAN-AGG: frames=60 hybrid=20 oldpath=40 accepted_quads=6875 rejected_runs=371` (обычная смесь). **Кадры 4–10: ПОРЧА осталась** — те же тёмные полосы/блоки поверх текста (визуально как контроль; dark_frac без больших spike, но артефакты на месте).

→ **Skia GPU glyph-атлас (GrAtlasManager) / `drawTextBlob` — НЕ причина.** Текст, нарисованный полностью в обход атласа (векторными путями), бьётся так же.

## Где мы теперь (сводно исключено)
- НЕ: tiles (straight-all), damage/full-damage, scratch reuse/flush/direct, spare-pool, record spans, store flush (H3a), per-draw flush (H3b), scaled store (H7), presentable/AHB tiles (H6), shift, batching/queue (flush на границах, never-queue), present-sync (FIFO, gpu-sync), rounded/raster-run кэши, cached glyph-run *image* (glyph-direct), cached glyph-run *quad* (reject→oldpath), text_blob-кэш, LCD-текст, **glyph-атлас/drawTextBlob (paths)**.
- Остаётся: **не сам рендер текста**, а **геометрия/матрица/клип/порядок** отрисовки в hybrid quad-plan и old-replay при быстром скролле: «повторы строк/вертикальные столбцы» = контент рисуется не в том месте/не с тем offset или клипом (часть draws получает старую/чужую матрицу/клип; либо что-то перекрывает текст). Кандидаты: (1) clip в SkiaPainter (save/restore count, damage clip, клипы rejected-runs); (2) `set_matrix`/`m_surface` swap (`draw_cached_glyph_run` temp-surface) и `m_save_count_of_canvas_before_painting`; (3) scroll-offset/`base_matrix`/`mapped.matrix` для части квадов в hybrid; (4) replay span/damage для rejected runs в hybrid.
- **Следующий дешёвый шаг:** логировать на битом кадре для `draw_glyph_run`: `rect`/`translation`/`glyph_bounding_rect`/`canvas.getTotalMatrix()`/`canvas.getSaveCount()`/clip bounds (или рисовать bbox-fill вместо глифов) → сравнить битый и чистый кадры; A/B: `canvas.save()/restore()` вокруг glyph/каждого квада, `painter.set_matrix(identity)` перед `draw_cached_content_image` (сейчас `drawImageRect` идёт под текущей matrix вызывающего — hmm), сброс clip.

## Состояние
Moto: candidate-5 vc52, только `gpu-compositor-active.flag`, unlocked, stayon off, timeout 60000, accel 1/user 0, uimode yes, Settings.json исходный, tenlux. `lb-msaa` — `feat/057-candidate` clean. Ветка `feat/058-tiled-scratch-h1` @`d3ea7ed0829` (не мержена). Tecno не трогал.
