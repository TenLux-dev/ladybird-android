# TILED-H234-RESULT — H2 / H3 / H4 / H7: все исключены; tiled/replay порча остаётся

**Дата:** 28.12.2026, 05:08–05:22 VLAT · **Moto G60s** (`Mali-G76 MC4`), нативная запись 1080×2460, wiki root, 6 быстрых fling'ов (0.3 с пауза), `screenrecord --time-limit 10 --bit-rate 12M`. **Tecno не трогал.**
**Сборка:** `release-058/Limes-058-h234.apk`, 95 636 679 Б, sha256 `bbec3982258534abd6a975dd281b295f69ae8d9f185be9c6883293e4ff50985a`, vc52/0.5.8-candidate (05:14:37; p399, лог `build-h234.log`). **Коммит:** `b1546e64b44` (`feat/058-tiled-scratch-h1`, `/root/lb-cand4`, от H1 `e1dd7fdef97` / candidate-5 `cc9df74033e`; меняются `tiles.rs`, `layers.rs`, `CompositorState.cpp`). Патч: `h234_patch.py`. `lb-msaa` возвращён на `feat/057-candidate` clean.
**Флаги эксперимента (все — flag-only, `diag.log` строка `TILE-EXP-FLAG: …`):**
- `tile-no-reuse.flag` — **H2**: не брать spare/held tile-поверхности, каждый тайл получает свежую поверхность (`create_tile_surface_on_backend_of`);
- `tile-nospans.flag` — **H4**: `record_spans=None` — replay всего листа в каждый тайл (record spans/keying не влияют на выбор записей);
- `tile-flush-comp.flag` — **H3a**: `env.raster.flush(surface)` — синхронный flush/GPU-wait стора сразу после композита тайлов в стор (`composite_frame_from_layers`);
- `tile-draw-flush.flag` — **H3b**: синхронный `mutable_surface(target).flush_and_submit()` (kYes) после каждого `surface_draw_surface` (C++ `CompositorState.cpp:2300`), т.е. GPU-wait после каждого tile-блита.
- **H7** отдельным flag-only тестом на candidate-5: `raster-scale-off.flag` → `RASTER-AUTO: setting smoothScroll=on -> scale=0`, полный res (никаких `RASTER-SCALE`/`frame -> scaled`).

## Результаты (Moto, нативно)

| # | флаги/режим | файлы | подтверждение | кадры |
|---|---|---|---|---|
| control | без exp-флагов (cached) | `h234-cached.*`, `h234-cached-frames`→`h234-cached-sheet.png` | `h2_no_reuse=false h4_nospans=false h3_flush_composite=false` | **ПОРЧА**: spike dark_frac 0.20/0.22 на кадрах 11–12 |
| **H2** | `tile-no-reuse.flag` | `h234-h2.*` | `h2_no_reuse=true` | **ПОРЧА**: кадры 4–10 (дубли строк/блоки, полосы) |
| **H4** | `tile-nospans.flag` | `h234-h4.*` | `h4_nospans=true` | **ПОРЧА**: кадры 4–11 |
| **H3a** | `tile-flush-comp.flag` | `h234-h3a.*` | `h3_flush_composite=true` | **ПОРЧА**: кадры 4–10 |
| **H3b** | `tile-draw-flush.flag` | `h234-h3b.*` | (C++ static flag) | **ПОРЧА**: spike 0.19 на кадре 12; дубли/блоки кадры 9–12 |
| **H7** | candidate-5 + `raster-scale-off.flag` | `rsoff-c5.*` | `RASTER-AUTO … scale=0`, без scaled-кадров | **ПОРЧА**: кадры 5–15 (spike 0.15 на 12) |

(листы: `h234-cached-sheet.png`, `h234-h2-frames.png`, `h234-h4-frames.png`, `h234-h3a-frames.png`, `h234-h3b-sheet.png`, `rsoff-c5-sheet.png`; анализ `h1_analyze.py`: fps=6, scale=270, dark_frac/mean + авто-лист.)

## Исключено (итого по H1–H4, H7)
- **H1**: scratch-путь/переиспользование scratch-поверхностей/отсутствие GPU-wait перед scratch-reuse (unique/flush/direct — не помогло).
- **H7**: RASTER-AUTO scaled-store 0.75 / матрица `start_canvas` (при full-res всё равно бьётся).
- **H2**: reuse spare/held tile-поверхностей (запрет не помог). ⚠️ Оговорка: H2-флаг отключал только spare/held-пул; **presentable/AHB-поверхности** (`create_presentable_surface`, `window_server_shows_tiles`) и переиспользование пула по `content_hash` (`tile_pool.get_mut` — та же поверхность для того же content hash) оставались → **H6 (AHB present/acquire sync) не исключён**, к нему примыкает эта часть H2.
- **H4**: `record_spans`/выбор записей на тайл (replay всего листа не помог). ⚠️ **сам tile-keying/content-hash/`held_part_of_cell` не отключался** — какие тайлы считаются актуальными и что именно «held», не проверено.
- **H3**: синхронизация tile→store: ни flush стора после композита (H3a), ни sync-flush после каждого `surface_draw_surface` (H3b) не помогли.

## Что осталось (следующие дешёвые тесты)
1. **Tile keying / актуальность тайлов (продолжение H4)**: флаг «перерисовывать все показанные тайлы каждый кадр» (в `raster_layer` не делать `continue` для `pooled.holds_current_pixels`; не переиспользовать `tile_pool`-записи по `content_hash`) — если чисто → баг в keying/`held_part_of_cell`/`with_tile_border` (неверные/старые пиксели в тайле при скролле; это же объясняет «повторяющиеся строки»). Дёшево: 1 условие + флаг, пересборка ~5,5 мин.
2. **H6 — AHB present/acquire sync**: presentable-поверхности тайлов (`create_presentable_surface`, `is_busy`, shared-continuous images=1): запретить `window_server_shows_tiles` / presentable тайлы (все тайлы — compositor-стор), либо принудительный wait/acquire перед переиспользованием.
3. **H5 — `rects_painted_straight`/damage**: области, считающиеся уже нарисованными в сторе, не совпадают с реально нарисованным при смене стора/скролле.
4. Смежное: `with_tile_border`/частичная растеризация тайлов (`held_part_of_cell`), `draws_reaching_into`/clip геометрия тайлов, общий glyph/raster-кэш (`raster_cache`) при реплее в тайлы, `RasterSpaceGeometry` кэш по scroll offsets.

## Состояние Moto (05:18:22)
candidate-5 vc52 (`Limes-058-candidate-5.apk`, lastUpdate 05:17:51), флаги — только `gpu-compositor-active.flag` (`gpu-diag`, `tile-*`, `raster-scale-off`, `gpu-gate-fake` сняты, `diag.log` удалён); unlocked; stayon off; timeout 60000; accel 1/user 0; uimode yes; Settings.json исходный; открыт tenlux release. `lb-msaa` — `feat/057-candidate` clean. Ветка `feat/058-tiled-scratch-h1` @`b1546e64b44` (не мержена).
