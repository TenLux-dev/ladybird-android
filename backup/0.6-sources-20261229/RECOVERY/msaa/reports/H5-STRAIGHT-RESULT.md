# H5 / straight-all / batch-fix / no-content-cache — итог захода 05:40–06:05 VLAT

**Устройство:** Moto G60s (`Mali-G76 MC4`), нативно 1080×2460, wiki `/wiki/Main_Page`, 6 быстрых fling'ов, `screenrecord 10 c 12 Мбит/с`. **Tecno не трогал.** Moto в конце — candidate-5, чистая.
**Сборки:**
- `Limes-058-h5exp.apk` — 95 639 123 Б, sha256 `94b4d5a2d2dd7846b0341e50fe158edd09fa2268e02ee3f50d4046cb474490a7`, коммит **`4ec6885c5e6`** (`feat/058-tiled-scratch-h1`; `tiles.rs`, `layers.rs`, `SkiaPainter.cpp`). Флаги: `tile-full-damage.flag` (H5), `tile-straight-all.flag`/`tile-one-layer.flag` (без тайлов: весь лист straight в стор), `tile-no-lcd.flag`, `no-content-cache.flag` (SkiaPainter: `draw_cached_glyph_run`/`draw_cached_raster_run`/`draw_cached_rounded_rect`/`_batch`/`draw_cached_rect_fill` → `return false`).
- `Limes-058-batchfix.apk` — 95 639 667 Б, sha256 `f1ae3b2c70b320c6ddaa885660a09b532dc3ec85c8092765c217b7bd6b1d471b`, коммит **`69e402fcdc1`** (от `4ec6885c5e6`): `flush_batched_blits()` в начале `push_clip`/`push_clip_path`/`push_clip_path_bytes`/`push_transform`/`push_layer`/`pop`/`push_device_space_plane_clip`/`play_command_bytes`/`set_matrix`/`push_direct_alpha`; плюс A/B `no-batched-blits.flag` (никогда не копить). Патчи: `h5_patch.py`, `nocc_patch.py`, `batchfix_patch.py`.

## Результаты (Moto, валидные прогоны)

| # | флаги/режим | файлы | кадры |
|---|---|---|---|
| контроль h5exp | `no-content-cache.flag` ДО него не было; контроль = h6k-cached/ранее | — | **порча** (кадры 4–11) |
| **H5** | `tile-full-damage.flag` (`tile_full_damage=true`): `damage_rect=self.raster_rect()` + clear всего стора | `h5-fulldmg.mp4`, `h5-fulldmg-diag.txt`, `h5-fulldmg-frames.png` | **ПОРЧА**: кадры 4–9 (дубли/блоки/полосы) |
| **straight-all** | `tile-straight-all.flag` (`tile_straight_all=true`): тайлы не рисуются, `return vec![rect_of_raster_shown]` → compositor реплеит весь лист straight в стор | `h5-straight.mp4`, `h5-straight-diag.txt`, `h5-straight-frames.png` | **ПОРЧА**: кадры 4–11 |
| **batchfix** | `Limes-058-batchfix.apk`, все exp-флаги off (фикс активен) | `fix-default.mp4`, `fix-default-diag.txt`, `fix-default-frames.png` | **ПОРЧА**: кадры 5–10 — фикс flush на границах НЕ помог |
| batchfix A/B | `no-batched-blits.flag` (никогда не копить) | `fix-nobatch.mp4`, `fix-nobatch-logcat.txt` | записан; не разбирал детально (по указанию q4-jit) |
| **no-content-cache** (×2) | `no-content-cache.flag` | `h5-nocc.*`, `h5-nocc-frames.png`; `h5-nocc2.*`, `h5-nocc2-frames.png` | **не порча прежнего вида, но и не чистый фикс:** штрихи/битые глифы поверх текста отсутствуют (текст читаемый, кадры 4–11), НО появляются **неполные кадры** — большие белые области, пропущенные блоки/картинки (h5-nocc: кадры 12–15 — только левая колонка; h5-nocc2: кадры 8–15 — почти пустая страница с отдельными картинками) |
| `tile-no-lcd.flag` | — | — | **не успел** (время) |

## Выводы
1. **Порча НЕ в тайлах:** `tile-straight-all` (тайлы вообще не рисуются; весь лист реплеится straight в стор, как quad-plan fallback) **всё равно бьётся**. Значит корень — в старом display-list replay/SkiaPainter (или в композите стора), а не в tile-растеризации/пуле/scratch.
2. **H5 (damage/partial-композит) — исключён:** полный damage + clear не убирает.
3. **Batched cached-content blits (flush на границах) — не корень:** `batchfix` бьётся как контроль. (Подтверждает и код: в `Libraries/LibCompositing/Rust/src/display_list/replay.rs:1835` fast-path `draw_cached_rect_fill` для old-replay удалён — «the old-replay content-cache fast path ... is gone»; cached-content callbacks — только quad-plan, а wiki после первых 3 кадров quad_ok идёт tiled: во всех прогонах `quad_ok=3`, далее `paint-vector-image` → tiled.)
4. **`no-content-cache` — странный результат, требует осторожности:** в diag путь тот же (3 quad-plan кадра, далее tiled), но кадры стали другими: битые глифы-штрихи ушли, зато появились неполные кадры (белые области). Т.к. old-replay не вызывает cached-content callbacks, механизм неясен — возможно, флаг задел что-то ещё (или повлиял на quad-plan-кадры/первые кадры и их кэш). **Не считать фиксом** до отдельного A/B; но направление «что-то в SkiaPainter/старого replay» остаётся.
5. **Что осталось:** `tile-no-lcd` (не успел); `draw_cached_*`/no-content-cache перепроверить изолированно (например, отключать по одной функции; понять, почему `return false` даёт белые области — вероятно, для old-replay bool=false значит «не нарисовано»); смотреть обычный replay-путь `Painter::execute_run`→SkiaPainter (`play_command`/`draw_glyph_run`/`fill_rect`/`draw_path`...) при быстром скролле: подозрение на общий glyph/raster-кэш Skia (шрифты/атлас) или на порчу примитивов (clip/матрица/`start_canvas`) при многократных replay-вызовах в быстром темпе; `RasterSpaceGeometry`/scroll offsets; и почему `tile-straight-all` (реплей всего листа straight) бьётся так же, как тайлы.

## Состояние
Moto: candidate-5 vc52 (`Limes-058-candidate-5.apk`, 05:50:50), флаги только `gpu-compositor-active.flag`, unlocked, stayon off, timeout 60000, accel 1/user 0, uimode yes, Settings.json исходный, tenlux. `lb-msaa` — `feat/057-candidate` clean. Ветка `feat/058-tiled-scratch-h1` @`69e402fcdc1` (не мержена). Tecno не трогал.
