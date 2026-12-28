# DIAG-NOCLIP-BBOX-RESULT — `no-clip` на Tecno ЧИСТО (клипы = баг old-replay/G57), на Moto порча осталась (hybrid quad-plan — отдельный механизм); `glyph-bbox-fill`

**Дата:** 28.12.2026, 06:50–07:06 VLAT · Moto G60s (rv2 on, rv2off? — rv2 on / quad-plan hybrid + oldpath) и Tecno KL7 (Mali-G57, rv2=off по gate). wiki `/wiki/Main_Page`, 6 быстрых fling'ов, запись нативно.

## Сборка
`release-058/Limes-058-diag.apk` — 95 644 567 Б, sha256 `efbbf4e08dc1848df92e6c63c401a86a9800122860cc5987a37708fa509288b5`, коммит **`f21e4ba42b4`** (`feat/058-tiled-scratch-h1`, от `d3ea7ed0829`; только `SkiaPainter.cpp`; `diag_patch.py`; правки компиляции: `Gfx::IntRect::is_empty()`).
Флаги:
- **`glyph-bbox-fill.flag`** — в `play_command(DrawGlyphRun)` вместо глифов: полупрозрачный красный fill по `glyph_bounding_rect` + чёрная рамка по `rect` (`drawRect`), return.
- **`no-clip.flag`** — `SkiaPainter::push_clip` / `push_clip_path` / `push_clip_path_bytes` / `push_device_space_plane_clip` при флаге = просто `canvas.save()` **без клипа** (проверка гипотезы «клип-стек / inline-clips неверны»).
- **`glyph-log.flag`** — пишет `glyph-log.txt` (rect/gbrect/translation/matrix/saveCount/clip/m_direct_alpha/surface/opaque-bg) — не использован (время).

## Tecno KL7 (G57, rv2off → oldpath replay; база candidate-5)
- **`glyph-bbox-fill`**: `tecno2-glyph-bbox-fill.mp4` (mean 192→205..221, dark 0.04), `-frames.png`: красные bbox-бары стоят на местах строк текста, едут вместе со страницей (геометрия glyph-ранов в целом корректна). В footer-области (кадры 8–10: «Wikipedia languages» и т.п.) бары идут плотными/перекрывающимися полосами — возможно дубли/наложение квадов, детально не разбирал.
- **`no-clip`**: `tecno2-no-clip.mp4` (mean 207→233, dark 0.04), **`tecno2-no-clip-frames.png`**: **кадры 3–18 ЧИСТЫЕ** — текст читаемый, без полос/серых блоков/повторов (страница полностью отрисована). → **на Tecno отключение Skia-клипов в painter'е ЛЕЧИТ порчу** ⇒ клип-механизм (inline-clips / clip-стек; q4-jit §14: device-bounds vs local координаты под scroll-матрицей) — реальная причина для old-replay пути.
  ⚠️ Оговорка: первый Tecno-прогон (06:59) был испорчен багом PowerShell (`$f` перезаписал `$F` в foreach → флаги не поставились, gpu-compositor-active не было) — те прогоны (`tecno-glyph-bbox-fill.mp4`/`tecno-no-clip.mp4`, mean 207→233) невалидны; валидные — `tecno2-*` (флаги проверены: gpu-compositor-active + тест-флаг).

## Moto G60s (rv2 on → смесь hybrid quad-plan + oldpath)
- **`no-clip`**: `diag-no-clip.mp4` (mean 199; dark_frac 0.09–0.12 без spike), `diag-no-clip-frames.png`: **порча ОСТАЛАСЬ** (кадры 4–10 — полосы/блоки поверх текста, как контроль). → на Moto `no-clip` НЕ лечит: при rv2 on часть кадров идёт hybrid quad-plan путём, где клипы/матрица работают иначе (квады рисуются без push_clip; свой `set_matrix`/`mapped.matrix`/`base_matrix`, rejected-runs реплей и т.п.) — там остаётся **второй механизм** (геометрия/матрица hybrid).
- `glyph-bbox-fill`: `diag-glyph-bbox-fill.mp4` (mean 185→197, `diag-glyph-bbox-fill-frames.png`) — снят, детально не разбирал (время).

## Вывод / дальше
1. **Клипы подтверждены как причина old-replay-порчи** (Tecno/G57, rv2off: no-clip → чисто).
2. **На Moto (rv2 on) остаётся отдельный баг hybrid quad-plan** (no-clip не помогает) — нужно отдельно: проверить Moto `rv2off + no-clip` (должно быть чисто), затем в hybrid: `set_matrix`/`mapped.matrix`/`base_matrix`, клипы в hybrid (какие clip есть у квадов?), `draw_cached_glyph_run` temp-surface/blit под matrix, порядок rejected-runs/quads.
3. **Точный фикс клипов (q4-jit §14):** `inline-clip-local.flag` — трактовать `clip_rect_or_path_device_bounds` как local (в `ReplayCanvas::push_clip` не проецировать device-rect текущей матрицей; local = inverse(matrix)·device rect; path — clip_to по local bbox; painter получает local rect) или `no-inline-clip.flag` (пропустить inline-clips в replay_records) → проверить на Tecno (чисто?) и на Moto (чистятся ли oldpath-кадры).
4. `glyph-bbox-fill` в footer-кадрах Tecno — перекрывающиеся бары; при желании разобрать: дубли квадов/строк или просто плотные строки.

## Состояние устройств
- **Tecno**: candidate-5 vc52 (0.5.8-candidate, shift-default off), флаги — только `gpu-compositor-active.flag`, unlocked, на лаунчере (KEYCODE_HOME), stayon=7, timeout=1800000, accelerometer_rotation=1 — не трогал. **Tecno free.**
- **Moto**: candidate-5 vc52, только `gpu-compositor-active.flag`, stayon off, timeout 60000, accel 1/user 0, uimode yes, Settings.json исходный, tenlux (после рестора — заблокировалась по timeout 60с; разбудил/разблокировал в конце).
- `lb-msaa` — `feat/057-candidate` clean; ветка `feat/058-tiled-scratch-h1` @`f21e4ba42b4` (не мержена). Tecno-прогоны в `tecno2-*.mp4`, Moto — `diag-*.mp4`.
