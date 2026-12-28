# GCH4-RENDER-REVIEW-4C-aistudio — остатки replay/layers/presenting + путь глифов (Android-порт Ladybird)

**Батч 4C.** Прочитано: `replay.rs` (4151), `layers.rs` (1680), `tiles.rs` (348), `window_server_placement.rs` (800), `presenting_mod.rs` (2240). Ничего не менялось. Факты — со ссылками на строки; гипотезы помечены `[гипотеза]`.

---

## 1. Glyph-run путь: где DrawGlyphRun обрабатывается и почему оба пути бьются

### 1.1. Где живёт DrawGlyphRun (факт, прочитано)

- Сама команда — `scroll-data/commands.rs:599-630`: `DrawGlyphRun { stroke_width, font_id, glyphs: DisplayListDataSpan, rect: IntRect, glyph_bounding_rect: IntRect, translation: FloatPoint, scale: f32, color, orientation, font_smoothing }`. `bounding_rect()` возвращает `glyph_bounding_rect` (строка 627-629) — **не** `rect`. Это ключевое: culling/`hides`/tile-keying видят `glyph_bounding_rect`, а не `rect`.
- В `replay.rs` `DrawGlyphRun` **не** разбирается в `play_record_resolving_frame_state` (строки 761-986): матч по `DisplayListCommandType` идёт только для FillRect/FillRectWithRoundedCorners/PaintCaret/PaintScrollBar/DrawCompositedContext/DrawIsolatedGroup/DrawRepeatedTile/FillPath/StrokePath/PaintVectorImage; всё остальное падает в `_ => canvas.painter.play_command(header.command_type, payload)` (строка 984). Значит `DrawGlyphRun` уходит в `play_command` — сырой payload, без разбора полей в Rust-реплее.
- Единственный явный упоминатель — `ReplayPainter::draw_cached_glyph_run(key: u64, payload: &[u8])` (`replay.rs:103-105`), дефолтная реализация — `false` (строка 2643). Реальные вызовы — в `layers.rs` (render-review-2: `painter.draw_cached_glyph_run(quads[index].content_key, payload)`, строка 2964) и в quad-plan (`quad_plan.rs:431-484`, ключ = command type + position-independent digest + size, «so scrolling does not churn the key»).

### 1.2. Как применяются scroll offsets / translation / rect / clip (факт + гипотеза)

- **Scroll offsets** входят в реплей единственным путём: `replay_with_scroll_offsets` (`presenting_mod.rs:1975-2015`) берёт `frame_inputs.presented_scroll_state_snapshot.device_offsets()` и кладёт их в `ReplayFrame.scroll_offsets` (строка 1996). Дальше `device_offset_for_index` (`replay.rs:34`) — только в `PaintScrollBar` (строки 820-827) и в `DrawCompositedContext` (через `resolve`, строки 857-861). **В `play_command` для `DrawGlyphRun` scroll offsets не применяются вообще** — payload уходит как есть.
- **translation/rect** — поля `DrawGlyphRun` (commands.rs:604-607). В oldpath их читает только SkiaPainter (`text_blob(font, font_id, scale, glyphs, smoothing, uses_lcd_text)` → `draw_glyph_run(canvas, *blob, command.rect, command.translation, ...)` — из контекста 4A/GLYPH-REPLAY-RESULT). В Rust-реплее `rect` не участвует в culling: `run.ink_bounds` (строка 1822) — это `glyph_bounding_rect`, а `rect` — позиция блита. `[гипотеза]` если `glyph_bounding_rect` при скролле не двигается (записан в layer space), а `rect` двигается — culling отсекает по старому `glyph_bounding_rect`, а блит рисуется по новому `rect` → вертикальные полосы/растянутые строки ровно там, где скролл увёл `rect` за пределы кэша.
- **Clip** — `inline_clips_of` (строки 1007-1024) пушится **до** `play_record_resolving_frame_state`, т.е. до `play_command(DrawGlyphRun)`. Clip в device-пространстве (`clip_rect_or_path_device_bounds`) — не пересчитывается под scroll offset run'а. `[гипотеза]` при быстром скролле clip остаётся от прошлой позиции → белые листы (clip отсекает новое), цветные прямоугольники (clip не отсекает старое).

### 1.3. start_canvas / set_matrix / push_transform / pop (факт)

- `ensure_canvas_matrix_in_draw_space_of` (`replay.rs:1366-1372`): `set_matrix(&self.world.to_root_matrix(draw_space), Some(draw_space))`. `draw_space_of` — из `WorldTransformsWorkedOutAsRead`, строится от `frame.scroll_offsets` (строка 2134-2138). **Матрица ставится только на switch контекста** (строки 1688/1720/1766/1834). Внутри одного run'а — `push_transform` (строка 362-367) кладёт `affine_to_matrix` поверх, `pop` — `restore` (строка 335-338). `[гипотеза]` если `DrawGlyphRun` несёт `translation` в payload, а SkiaPainter применяет его **поверх** уже поставленной draw-space матрицы — при скролле translation применяется дважды: один раз в `to_root_matrix` (scroll offset), второй раз в `command.translation` внутри payload. Это ровно «растянутые/повторяющиеся строки»: глиф рисуется на старом месте (из кэша) и на новом (translation).
- `start_canvas` — `CanvasAtStart` (строка 179-194): `matrix: start.matrix`, `clip_bounds: Some(start.clip_bounds.to_float())`. `hides` (строка 220-234) — проецирует rect матрицей и сравнивает с clip, inflated на 2.0. `[гипотеза]` при флиге `start.matrix` — от прошлого кадра (presenter сдвинул surface, а реплей ещё не переключил контекст) → `hides` ложно пропускает, а `set_matrix` не вызван, потому что `draw_space` не изменился (тот же run).

### 1.4. text_blob / glyph атлас (факт)

- `text_blob` — только в SkiaPainter (не в Rust-реплее). В Rust — `draw_cached_glyph_run(key, payload)` (replay.rs:105): ключ = command type + position-independent digest + size (quad_plan.rs:108-110). **Позиция (rect/translation) в ключ не входит** — «scrolling does not churn the key». `[гипотеза]` это и есть общий знаменатель: кэш отдаёт старый растр по новому ключу (содержимое совпадает, позиция — нет), и oldpath, и hybrid берут из одного кэша → оба бьются одинаково. tenlux quad-plan чист — потому что quad-plan не берёт `draw_cached_glyph_run` (quads рисуются как `FillRect`/`draw_image_quad`, а глифы — только когда quad-plan rejected → oldpath).

### 1.5. 3–5 конкретных механизмов-кандидатов (файл/строка) + минимальный тест

1. **`scroll-data/commands.rs:604-607` + `replay.rs:984`** — `DrawGlyphRun.rect`/`translation` не читаются в Rust-реплее, уходят в `play_command` как сырой payload. Тест: логировать `rect`/`translation` в `play_command` для `DrawGlyphRun` на 6 флингов — если `rect.y` меняется, а `glyph_bounding_rect` нет → кандидат подтверждён.
2. **`replay.rs:1822`** — culling по `run.ink_bounds` (= `glyph_bounding_rect`), не по `rect`. Тест: форсировать `ink_bounds` = `rect` на одном run'е — полосы/растяжение должны исчезнуть.
3. **`replay.rs:1366-1372` + `replay.rs:362-367`** — `set_matrix` на switch контекста, `push_transform` поверх; `translation` в payload применяется SkiaPainter после матрицы. Тест: выключить `push_transform` для `DrawGlyphRun` (пусть SkiaPainter берёт translation из payload без матрицы поверх) — повторяющиеся строки должны уйти.
4. **`quad_plan.rs:108-110` + `replay.rs:105`** — ключ кэша без позиции. Тест: включить в ключ `rect.y` (или `translation.y`) — порча должна стать «чистый текст + белые пропуски» (nocc-glyph), т.е. кэш перестанет отдавать старое.
5. **`replay.rs:1007-1024`** — inline clips пушатся до `play_command`, в device-пространстве, без пересчёта под scroll offset. Тест: на флинге логировать `clip.clip_rect_or_path_device_bounds` vs `command.rect` — если clip отстаёт на дельту скролла → белые листы.

---

## 2. `presenting_mod.rs` (650–1880): damage-clip, present scheduling, связь со скроллом/глифами

### 2.1. damage-clip / `rect_in_raster_device_pixels` (факт)

- `frame_damage.rect_in_raster_device_pixels` — центральное: строки 1380, 1400, 1433, 1473. `frame_changes_nothing_it_holds` (1378-1382): если `rect_in_raster_device_pixels.is_empty()` **и** `frame_was_presented_within_same_viewport_rect` → кадр не красится вообще. `[гипотеза]` при быстром скролле `rect_in_raster_device_pixels` пустеет (damage не пересчитался под новый offset), а `presented_frame` совпадает → кадр пропускается → белый лист.
- `dirty_quad_partial` (1399-1412): MVP dirty-quad — partial damage только когда `quad_plan_for_frame.is_some()`. При rejected-ранах (hybrid) quad-plan есть, но глифы идут oldpath'ом — dirty-quad считает только quad-часть, damage для oldpath-глифов не попадает в `rect` → `painted_rect != repaint_rect` (1457) → `store_damage.add_damage_to_other_stores` (1459) — **другие сторы не получают damage** → следующий кадр с другим bitmap рисует без damage → порча.
- `raster_rect_of` (1221-1237): `rect.x * raster_scale.width + raster_translation.x` — `raster_translation` из `update_composited_raster_transform` (834-929). Строки 911-924: **если `raster_scale`/`raster_region` не изменились, а `raster_translation` изменился — `painted_frame = None` НЕ ставится**, только `raster_translation` обновляется. `[гипотеза]` при флинге меняется только фаза (sub-pixel translation) → поверхность не перерисовывается, а глифы блитятся с новой translation поверх старой → растянутые/повторяющиеся строки.

### 2.2. present scheduling / hand-off (факт)

- `queue_present_frame` (954-956) → `frame_generation += 1`. `is_present_blocked` (1179-1183): `frame_without_store_in_flight || !has_available_store || is_waiting_for_stack_preparation`. `prepare_frame` (1258-1582): при `is_present_blocked` — `queue_present_frame` и return None (1266-1273). `[гипотеза]` на 6 флингов `frame_without_store_in_flight` не сбрасывается (did_deliver_frame_without_store — 819-821) → кадры встают в очередь, а когда пробиваются — рисуют старый `painted_frame` (1088-1108 `live_frame_for` сравнивает `viewport_size`/`raster_size`/tree/scroll_offsets — если scroll_offsets совпали с прошлым кадром, отдаётся старый list).
- `publish_scroll_shift_actual_offset` (1909-1949): публикует **viewport** offset (device_offsets, отрицание знака). Строка 1916: `presented_offsets` — из `presented_scroll_state_snapshot`, не из `frame_inputs`. `[гипотеза]` при флинге snapshot отстаёт от реального scroll на 1-2 кадра → Android presenter сдвигает предыдущий frame на неверную дельту → вертикальные полосы ровно на дельту.

### 2.3. sync / frame_generation / reuse_world_transforms / scroll_offsets_differ_from_last_frame

- `frame_generation` (949-951) — меняется только в `queue_present_frame`. `reuse_world_transforms` — в прочитанном диапазоне не найден (вероятно, в `gpu-frame/queries.rs` или вне 650-1880). `scroll_offsets_differ_from_last_frame` — не найден в `presenting_mod.rs`; есть `plan.inputs.reads_same_offsets(scroll_offsets)` (1107-1109) — единственное место, где scroll offsets сравниваются с планом. `[гипотеза]` если `reads_same_offsets` возвращает true при изменении только `translation` (не offset) — план переиспользуется, а глифы уже уехали.

---

## 3. `window_server_placement.rs` / `display_list/tiles.rs`: что не прочитано, ключи/placement с rect/scroll/scale, Android-риски

### 3.1. window_server_placement.rs (прочитано 628-747 из 800)

- `window_server_placement_of_effect` (628-700): clip-пересечение в viewport — `clips_in_viewport.add(world, node.spatial, data.rect, ...)` (658), потом `reduce` → `intersected` (674). **Scroll offsets не входят** — `world` построен от `frame.scroll_offsets` снаружи. `[гипотеза]` если effect-placement считается с одним offset, а replay — с другим (snapshot vs live), window server показывает слой с неверным clip → цветные прямоугольники на прогреве (clip не успели применить).
- `window_server_placement` (704-747): `content_to_viewport = world.draw_matrix(run.context.spatial).extract_2d_affine()` (723), потом `inline_transform_of(header, payload)` применяется к `content_bounds_in_record_space` (725-728). **`translation` из `DrawGlyphRun` не входит** — только inline transform. Android-риск: window server placement для canvas/video (712-721) — не для глифов, но глифы внутри canvas-контекста получат placement без glyph-translation.
- Не прочитано: строки 1-627 (типы/`WhyWindowServerCannotShowMedia`, `backdrop_holds_what_is_drawn_outside_every_layer`, `color_filter_matrix`), 748-800 (конец `window_server_placement`).

### 3.2. tiles.rs (прочитано 1-240 из 348)

- `TileCoord::of_pixel` (31-36) — `div_euclid(TILE_WIDTH=1024, TILE_HEIGHT=512)`. `cell_rect` (38-45) — от origin пространства. `touched_by(rect)` (96-109) — **`rect.right()-1`/`bottom()-1`**, т.е. inclusive. `[гипотеза]` при скролле `rect` (glyph_bounding_rect) не меняется, а `translation` двигает глиф на 1-2px — `touched_by` даёт те же tiles → tile keying не пересчитывается → старый tile. Это **третий независимый путь** порчи (после кэша glyph-run и damage-clip).
- `for_each_entry_within` (210-233): `CELLS_PER_ROW_LOOKUP = 12` — порог между row-lookup и full-walk. Не связано с порчей, но при флинге `range` меняется каждый кадр → `looks_up_rows_of_range` (185-187) флипает путь → нестабильный порядок обхода → разные tiles при том же rect.
- Не прочитано: 241-348 (тесты).

---

## 4. Android-допущения и оптимизации/ускорения (топ-5–8, S/M/L, риск)

| # | Что | Файл/строка | Размер | Риск |
|---|---|---|---|---|
| 1 | **Ключ glyph-кэша без позиции** — «scrolling does not churn the key» | `quad_plan.rs:108-110`, `replay.rs:105` | M (включить rect.y/translation.y в ключ) | Высокий: сломает hit-rate на статике, но уберёт порчу. Сначала log-only. |
| 2 | **`raster_translation` меняется без invalidation `painted_frame`** — поверхность не перерисовывается при смене фазы | `presenting_mod.rs:911-924` | S (ставить `painted_frame = None` при `raster_translation !=`) | Средний: перерисовка на каждый sub-pixel скролл — fps. Только когда `allows_lcd_text` (1836-1846). |
| 3 | **Culling по `glyph_bounding_rect`, не по `rect`** — глифы за пределами bounding_rect не отсекаются | `replay.rs:1822`, `commands.rs:627-629` | S (culling по union) | Низкий: только отсечение, не отрисовка. |
| 4 | **Inline clips в device-пространстве без пересчёта под scroll offset** | `replay.rs:1007-1024` | M (пересчитывать clip через `to_root_matrix` run'а) | Средний: clip — hot path. |
| 5 | **`publish_scroll_shift_actual_offset` берёт snapshot, не live offset** — Android presenter сдвигает на дельту прошлого кадра | `presenting_mod.rs:1909-1949` | S (публиковать live `device_offsets` из `frame_inputs`, не `presented_scroll_state_snapshot`) | Низкий: только presenter. |
| 6 | **dirty-quad partial damage не покрывает oldpath-глифы** — `store_damage.add_damage_to_other_stores` не растёт | `presenting_mod.rs:1399-1412, 1457-1459` | M (union damage от обоих путей) | Средний: store_damage — общий. |
| 7 | **`tiles.rs:touched_by` inclusive + `div_euclid`** — tile key не меняется при 1-2px скролле | `tiles.rs:31-36, 96-109` | S (сдвигать `of_pixel` на `translation`) | Низкий: только keying. |
| 8 | **`ensure_canvas_matrix_in_draw_space_of` не вызывается внутри run'а для `DrawGlyphRun`** — matrix от прошлого switch | `replay.rs:1366-1372, 1834` | S (вызывать перед `play_command` для DrawGlyphRun) | Средний: лишний set_matrix на каждый глиф. |

---

## 5. Что дальше: 3–5 дешёвых тестов + оставшиеся непрочитанные файлы (батч 5)

### Тесты (0-code / log-only, B0-гейт)

1. **Log `DrawGlyphRun.rect` vs `glyph_bounding_rect` vs scroll offset** в `play_command` (replay.rs:984) на 6 флингов Wikipedia. Ожидание: `rect.y` двигается, `glyph_bounding_rect` — нет → механизм 1.
2. **Log `raster_translation` vs `painted_frame.is_some()`** в `update_composited_raster_transform` (presenting_mod.rs:911-924) на флинге. Ожидание: translation меняется, `painted_frame` не None → механизм 2.
3. **Log `frame_damage.rect_in_raster_device_pixels.is_empty()` + `frame_was_presented_within_same_viewport_rect`** в `prepare_frame` (1378-1382). Ожидание: пусто + true → кадр пропущен → белый лист.
4. **Log `clip.clip_rect_or_path_device_bounds` vs `command.rect`** для inline clips перед `play_command(DrawGlyphRun)` (replay.rs:1007-1024). Ожидание: clip отстаёт на дельту скролла.
5. **Log `TileCoord::of_pixel` для glyph_bounding_rect при +1px/+2px translation** (tiles.rs:31-36). Ожидание: тот же tile → key не пересчитывается.

### Оставшиеся непрочитанные файлы (батч 5)

- `window_server_placement.rs:1-627` (типы, backdrop, color_matrix) — вероятно, не связано с глифами, но 748-800 (конец `window_server_placement`) — **обязательно**.
- `tiles.rs:241-348` (тесты) — не критично.
- `gpu-frame/queries.rs:183` — `draw_space_of` в контексте backface; проверить, не тот ли это `draw_space_of`, что в `replay.rs:1367`.
- `quad_plan.rs:431-484` — как строится `raster_command_type: DrawGlyphRun` и что попадает в `content_key` (4A говорит «payload immutable, rect меняется» — проверить, входит ли `rect` в `record_bytes`).
- `scroll-data/canvas_2d.rs:270-279, 519, 741` — `Canvas2DDrawGlyphRuns` (отдельный путь от `DrawGlyphRun`) — **не прочитан вообще**, вероятно, основной для Wikipedia (en Main Page — canvas 2D text).

---

## Итог (5–8 строк)

Общий знаменатель: **позиция глиф-run'а (`rect`/`translation`) не входит ни в один из трёх ключей, по которым решается «рисовать заново или взять старое»** — glyph-cache key (`quad_plan.rs:108-110`), tile key (`tiles.rs:31-36`), damage-clip (`presenting_mod.rs:1378-1382`). При быстром скролле `rect`/`translation` меняются, а ключи — нет → oldpath и hybrid берут один и тот же старый растр/кэш → оба бьются одинаково. tenlux quad-plan чист, потому что не идёт через `draw_cached_glyph_run` (глифы — только rejected → oldpath). 5 конкретных механизмов-кандидатов (commands.rs:604-607 + replay.rs:984; replay.rs:1822; replay.rs:1366-1372 + 362-367; quad_plan.rs:108-110 + replay.rs:105; replay.rs:1007-1024) + 5 дешёвых log-only тестов. Ничего не менял.