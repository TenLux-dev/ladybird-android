# GLYPH-REPLAY-RESULT — reject DrawGlyphRun в quad_plan: НЕ чистит; коррекция: wiki-кадры — СМЕСЬ hybrid (16–26/60) и oldpath (34–44/60); бьются ОБА пути; общий знаменатель — SkiaPainter glyph-рендер (`text_blob`/`draw_glyph_run`)

**Дата:** 28.12.2026, 06:16–06:26 VLAT · Moto G60s, нативно 1080×2460, wiki `/wiki/Main_Page`, 6 быстрых fling'ов. Tecno не трогал.

## Сборка
`release-058/Limes-058-glyph-replay.apk` — 95 641 587 Б, sha256 `7e6ab05891dbb94cdfc90e9b55db8779cee602dc1ee848fb57f979a0748ea11c`, коммит **`473c1982d73`** (`feat/058-tiled-scratch-h1`, от `7f3b747796a`; `Libraries/LibCompositing/Rust/src/display_list/quad_plan.rs`, `Services/Compositor/Rust/src/presenting/layers.rs`; патч `glyph_replay_patch.py`).
`glyph-replay.flag`: в `quad_plan.rs` при `DrawGlyphRun` — `run_reason="glyph-run-replay"; valid=false; run_accepted=false; return;` → run в rejected_runs → plain replay. Плюс fallback-replay в layers.rs расширен на `glyph_run`-квады.

## Результат
`glyph-replay.mp4` (+ `-diag.txt`, `-logcat.txt`, `glyph-replay-frames.png`): **кадры 5–10: ПОРЧА осталась** (те же полосы/блоки; spike dark_frac 0.24/0.20 на кадрах 10–11).
Флаг **активен**, и вызвал неожиданный эффект — `diag.log`:
- `glyph-replay`: `QUADPLAN-AGG: frames=90 hybrid=2 oldpath=88 accepted_quads=2 rejected_runs=0` → после reject глиф-ранов **план для скролл-кадров становится невалиден** и ВСЕ скролл-кадры уходят в **oldpath** (tiled/plain replay).
- Обычные прогоны (сравнение AGG): `h6k-cached` 16/44, `h5-nocc` 18/42, `h5-nocc2` 26/34, `iso-nocc-glyph` 22/38, `glyph-direct` 16/44, `h5-straight` 19/71, `h5-fulldmg` 22/38 → **смесь: ~16–26 кадров hybrid (quad-plan), ~34–44 oldpath**.

## Коррекция предыдущих выводов (важно)
1. Раньше я написал «wiki-кадры — quad-plan hybrid, tile-* мимо» — **неверно**. На самом деле кадры **смешанные**: ~1/3 hybrid + ~2/3 oldpath. `QUADPLAN-HYBRID: n=2 accepted_quads=367 rejected_runs=21` пишется для *попыток* hybrid (в т.ч. тех, что потом падают в oldpath); `QUADPLAN-AGG` — итог (hybrid/oldpath).
2. Поэтому: **`glyph-replay` (все скролл-кадры → oldpath) всё равно бьётся** → **oldpath (tiled/plain replay) сам по себе бьётся**. А `nocc-glyph`/`glyph-direct`/`no-content-cache` эффекты относятся к hybrid-кадрам (~1/3), где cached-content glyph-квады; в oldpath cached-content не участвует (`replay.rs:1835`).
3. `tile-*` эксперименты (scratch/spare/spans/full-damage/straight-all) были не «мимо»: oldpath-кадры они затрагивали, но не вылечили (и hybrid-кадры оставались). Итог тот же: **ни one, ни другой путь по отдельности не вылечен**.
4. Общий знаменатель обоих путей = **отрисовка глифов в SkiaPainter**: oldpath: `play_command(DrawGlyphRun)` → `raster_cache().text_blob(font, font_id, scale, glyphs, font_smoothing, uses_lcd_text)` → `draw_glyph_run(canvas, *blob, command.rect, command.translation, ...)`; hybrid: `draw_cached_glyph_run` (temp-surface + тот же `play_command(DrawGlyphRun)`/`text_blob`/`draw_glyph_run`). При этом в oldpath **нет** cached-content и нет батчинга → значит порча в **`text_blob`-кэше / glyph-атласе / `draw_glyph_run`** (или в том, как replay подставляет scroll offsets в glyph-ран: `command.translation`/`rect` — в hybrid-payload они, возможно, «заморожены» на момент сборки плана).

## Что дальше (следующий дешёвый тест)
1. **`text_blob` кэш / glyph-атлас** (общий для обоих путей): флаг «не брать `raster_cache().text_blob(...)` — строить SkTextBlob заново / рисовать `canvas.drawGlyphs` напрямую» → если oldpath+hybrid чисто → причина в text_blob/атласе (проверить ключ: font_id/scale/glyphs-span/uses_lcd_text; возможна гонка/eviction/переиспользование атласа при быстром скролле).
2. **`draw_glyph_run`**: как применяются `rect`/`translation`/`orientation`/`scale` (LCD/`m_opaque_text_background`).
3. Сравнить, что подаётся в glyph-ран в oldpath (replay с scroll offsets) vs hybrid payload (frozen) — если oldpath-реплей корректно подставляет offsets, а hybrid — нет, то для hybrid нужен reject (но oldpath всё равно бьётся → есть ещё и общий glyph-баг).
4. `glyph-replay` как фикс не годится (не чистит, план падает в oldpath целиком — возможно, rejected_runs превысил cap; отдельно проверить, почему plan invalid: `hard_reject`/caps).

## Состояние
Moto: candidate-5 vc52, только `gpu-compositor-active.flag`, unlocked, stayon off, timeout 60000, accel 1/user 0, uimode yes, Settings.json исходный, tenlux. `lb-msaa` — `feat/057-candidate` clean. Ветка `feat/058-tiled-scratch-h1` @`473c1982d73` (не мержена). Tecno не трогал.
