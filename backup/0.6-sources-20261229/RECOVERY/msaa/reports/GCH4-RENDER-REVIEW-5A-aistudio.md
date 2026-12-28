# GCH4-RENDER-REVIEW-5A-aistudio — inline-clip кандидат, canvas_2d путь, остатки replay/layers/window_server_placement

**Батч 5A.** Прочитано: `render-review-5/glyph-canvas2d/{canvas_2d.rs,canvas_2d_recorder.rs,replay.rs,window_server_placement.rs}`, `render-review-4/scroll-data/builder.rs` (inline clips/transforms), `render-review-3/present-layers/layers.rs` (quad-plan draw), `GCH4-RENDER-REVIEW-4C-aistudio.md`. Ничего не менялось. Факты — со ссылками на строки; гипотезы помечены `[гипотеза]`.

---

## 1. Inline-clip кандидат (q4-jit §14): ПОДТВЕРЖДЁН по коду, но с важной оговоркой

### 1.1. Как формируются `clip_rect_or_path_device_bounds` (факт, прочитано)

- `scroll-data/builder.rs:20-28` — `PendingInlineClip` хранит `clip_rect_or_path_device_bounds: FloatRect`. Три конструктора: `intersecting_float_rect(rect)` (Rect/ RoundedRect), `intersecting_path(path)` — для пути берёт **`enclosing_int_rect(FloatRect::from_array(path.bounding_box())).to_float()`** (строка 70), т.е. bounds пути в **path-space**, не в device.
- Имя поля «device_bounds» — **историческое/неточное**: с 4C (строки 1307-1318 `quad_plan.rs`) «Every inline clip is in the command's own space now (upstream removed cross-space inline clips…)». Т.е. rect хранится в **пространстве команды/run'а**, а не в device-пространстве. `[факт]`
- `recorded_clip_rect` (builder.rs:81-89) возвращает **raw** confining rect (без сужения до command bounding rect) — именно это пишется в запись (`write_tail_entries`, строки 583-591: `clip.clip_rect_or_path_device_bounds` = `clip.recorded_clip_rect(...)`).
- При чтении: `replay.rs:1007-1024` — `inline_clips_of(header, payload)` → `DisplayListInlineClip` → `canvas.push_clip(&ReplayClip { rect: clip.clip_rect_or_path_device_bounds, ... })` (строка 1017-1022). Для Path — `push_clip_path_bytes(..., clip.clip_rect_or_path_device_bounds)` (строка 1010-1015).

### 1.2. Где именно device-bounds/local смешиваются (факт + гипотеза)

- `ReplayCanvas::push_clip` (replay.rs:279-285): `self.save(); if clip.mode == ClipMode::Intersect { self.clip_to(clip.rect) }; self.painter.push_clip(clip)`.
- `clip_to` (replay.rs:246-256): **проецирует `rect` текущей `self.level.matrix`** — `bounds_of_projected_rect_if_corners_in_front_of_eye(self.level.matrix, rect)`. Это и есть «повторная проекция» из q4-jit §14.
- `push_clip_path` (replay.rs:287-298): для пути берёт `path.bounding_box()` (уже в path-space) и тоже гонит через `clip_to` под текущей матрицей.
- `push_clip_path_bytes` (replay.rs:301-313): bounds из записи (path-space) → `clip_to(bounds)` под текущей матрицей.
- `hides` (replay.rs:220-234): тот же механизм — проецирует rect матрицей и сравнивает с `clip_bounds` (который сам есть результат `clip_to`).

**Ключевой вопрос: в каком пространстве `self.level.matrix` в момент `push_clip` для inline clip'а?**

- Матрица ставится **только на switch контекста**: `ensure_canvas_matrix_in_draw_space_of` (replay.rs:1366-1372) → `set_matrix(&self.world.to_root_matrix(draw_space), Some(draw_space))`. `draw_space_of` — из `WorldTransformsWorkedOutAsRead`, строится от `frame.scroll_offsets` (строки 2133-2138). `[факт]`
- Внутри одного run'а (без switch) — `push_transform` (replay.rs:362-367) кладёт `affine_to_matrix(transform)` **поверх** текущей матрицы. `[факт]`
- Inline clips пушатся **до** `play_record_resolving_frame_state` (replay.rs:1007-1028), т.е. до того, как run'а draw-space матрица могла бы быть установлена. `[факт]`

**[гипотеза, подтверждённая кодом]** При быстром скролле: (1) `to_root_matrix(draw_space)` для run'а уже несёт **новый** scroll offset (матрица от `frame.scroll_offsets`); (2) inline clip rect в записи — **старый** (записан при построении display list в прошлой позиции скролла — bounds не пересчитываются под новый offset, они «сырые» в пространстве команды); (3) `clip_to` проецирует старый rect **новой** матрицей → клип «уезжает» на дельту скролла. Это ровно: контент без inline-клипов цел, фрагменты точечно, oldpath и hybrid бьются одинаково (оба идут через `replay_records` → `push_clip`), offset=0 совпадает.

**Оговорка (важно):** имя поля «device_bounds» — **не** доказательство, что rect в device-пространстве. 4C уже выяснил: «upstream removed cross-space inline clips». Т.е. rect в **run-space**, а не device. Механизм порчи — не «device-bounds проецируются повторно», а **«run-space bounds проецируются матрицей, которая уже включает scroll offset, тогда как bounds записаны до скролла»**. Это тот же класс, но точнее: не device-vs-local, а **stale run-space bounds under a fresh scroll matrix**.

### 1.3. Какие ещё места страдают (файл/строка, факт)

1. **`clip_to` (replay.rs:246-256)** — центральный смеситель: любой `push_clip`/`push_clip_path`/`push_clip_path_bytes`/`push_device_space_plane_clip` (строка 341-360, там `level.matrix = identity()` — **не** страдает, т.к. матрица явно identity) гонит rect через `self.level.matrix`.
2. **`push_clip_path` (replay.rs:287-298)** — `path.bounding_box()` в path-space → `clip_to` под матрицей. Страдает так же.
3. **`push_clip_path_bytes` (replay.rs:301-313)** — bounds из записи (path-space) → `clip_to`. Страдает так же.
4. **`hides` (replay.rs:220-234)** — culling: проецирует `bounding_rect` (из `bounding_rect_computed_from_payload`, builder.rs:146-152 — тоже run-space, тоже **без** пересчёта под scroll) матрицей → ложно пропускает/отсекает. Это **отдельный** механизм от clip'а (culling не рисует, а пропускает запись целиком) — объясняет «пропуски» (белые листы), когда `hides` возвращает true для видимого.
5. **`inline_transform_of` (replay.rs:1025-1028, builder.rs:706-709)** — `push_transform` кладёт affine **поверх** текущей матрицы, **не** сбрасывая scroll. Если inline transform записан в run-space, а матрица уже от scroll — двойной сдвиг. `[гипотеза]` — 4C уже предполагал это для `DrawGlyphRun.translation`; здесь тот же класс для **любого** inline transform'а, не только glyph-run.
6. **`clip_bounds` (replay.rs:210-215, `visible_rect`)** — `clip_bounds` есть результат `clip_to`; если `clip_to` уже сдвинут, `visible_rect` и все последующие `hides`/`clip_to` на этом уровне — сдвинуты каскадно.

### 1.4. Корректный фикс (1–2–N строк) и побочные эффекты

**Вариант A (минимальный, 1 строка, самый безопасный):** в `clip_to` не проецировать rect, если он уже в том же пространстве, что и `level.matrix` — т.е. **сравнивать `self.level.draw_space()` с пространством, в котором записан rect**. Но rect не несёт метки пространства. Поэтому:

**Вариант B (2 строки, правильный):** в `replay_records` (replay.rs:1007-1024) **перед** `push_clip` для inline clip'а явно установить матрицу run'а: `self.ensure_canvas_matrix_in_draw_space_of(run.context.spatial)` (как в `execute_selected_records_of_run`, строка 1834). Это делает `clip_to`/`hides` проекцию **консистентной** с той матрицей, под которой run будет рисоваться. Побочный эффект: лишний `set_matrix` на каждый run с inline clips — не на каждый record (только при входе в run), приемлемо.

**Вариант C (N строк, точечный для clip'ов):** хранить в `DisplayListInlineClip` **не** `clip_rect_or_path_device_bounds`, а **local bounds + spatial node**, и в `push_clip` проецировать через `world.to_root_matrix(spatial)` **без** scroll offset'а (т.е. через `draw_space_of(spatial)` → `to_root_matrix` **без** `frame.scroll_offsets`). Это убирает саму причину — но требует изменения записи (`builder.rs:583-591`) и чтения (`replay.rs:1007-1024`), и **всех** `push_clip_path*`. Риск: clip'ы, которые **должны** двигаться со скроллом (например, clip вокруг скроллируемого контента) — станут неподвижными; нужен A/B-тест на флинг.

**Рекомендация:** сначала **B** (1 строка, консистентность), затем **C** только если B не убирает полосы. **Не** делать «не проецировать device-rect» вслепую — rect **не** device, он run-space; просто проецировать его надо **той же** матрицей, что и draw.

### 1.5. Тесты A/B (0-code / log-only, B0-гейт)

1. **Log `clip.clip_rect_or_path_device_bounds` vs `run.context.spatial` draw-space matrix** в `replay_records` (replay.rs:1007) на 6 флингов Wikipedia. Ожидание: rect.y **не** меняется, matrix.ty **меняется** на дельту скролла → clip уезжает.
2. **Log `canvas.hides(...)` для `bounding_rect`** (replay.rs:1003) на тех же флингах. Ожидание: `hides` возвращает true для записей, чей rect **видим** → белые листы.
3. **Включить вариант B** (set_matrix перед push_clip) — A/B: полосы/пропуски должны уйти **без** изменения glyph-cache/damage/tile keying. Если ушли — подтверждает, что clip/culling был единственным механизмом (не glyph-атлас).
4. **A/B на статике (без скролла)** — B не должен менять ни одного пикселя (матрица и так консистентна при offset=0); регрессия = лишний set_matrix сломал batch.
5. **Path clip'ы** (rounded rect, `push_clip_path_bytes`) — отдельный лог: bounds пути vs matrix; если путь «уезжает» сильнее rect — вариант C обязателен (path bounds в path-space, не run-space).

---

## 2. `canvas_2d.rs` / `canvas_2d_recorder.rs`: `Canvas2DDrawGlyphRuns` — НЕ источник порчи

### 2.1. Где рисуется (факт, прочитано)

- `canvas_2d.rs:270-287` — `TapeWriter::draw_glyph_runs` **только пишет запись** (`Canvas2DDrawGlyphRuns`) в tape. Никакого рисования.
- `canvas_2d_recorder.rs:167-184` — `Recorder::draw_glyph_runs` **только** резолвит font_id (`add_font`) и вызывает `record` (строка 183) → `transport.append_command` (строка 155). Никакого рисования, никакой матрицы, никакого clip'а.
- `canvas_2d.rs:388-394` — `for_each_canvas_2d_command` **только играет** tape по типу/payload. Никакого draw.
- `raster_host.rs:1244-1248` — `Canvas2DPainting::play_command` — **FFI-прокси**: `unsafe { (self.painter.play_command)(...) }`. Никакого разбора полей, никакой матрицы, никакого clip'а.
- `commands.rs:1733-1749` — `Canvas2DDrawGlyphRuns` struct: `runs`, `glyphs`, `translation`, `horizontal_scale`, `paint`, `compositing`. **Нет `rect`** (в отличие от `DrawGlyphRun`, у которого `rect` + `glyph_bounding_rect`, commands.rs:604-607). `display_list_command_drawing_no_known_rect!` — **bounding_rect = None** (commands.rs:1749).

### 2.2. Может ли быть источником порчи (факт + вывод)

- **Нет.** Canvas2D-путь **не имеет** ни матрицы, ни clip'а, ни culling'а в Rust-реплее: он пишет tape → FFI → SkiaPainter рисует **внутри уже установленного canvas-контекста** (матрица/clip — от `ReplayCanvas`/`SkiaPainter`, не от `Canvas2DDrawGlyphRuns`). `translation` в payload — **позиция глифов внутри tape**, не scroll offset; SkiaPainter применяет его **внутри** уже поставленной draw-space матрицы (4C §1.3) — это **не** двойной сдвиг, а **один** сдвиг внутри canvas'а.
- **Почему оба пути бьются одинаково** — canvas2D **не** идёт через `draw_cached_glyph_run` (quad-plan) и **не** идёт через `replay_records` inline-clip путь **отдельно**: canvas2D-записи — это **отдельный tape**, который SkiaPainter рисует **внутри** того же `ReplayCanvas` (тот же `push_clip`/`clip_to`/`hides`). Т.е. canvas2D **наследует** inline-clip/culling порчу от `ReplayCanvas`, а не приносит свою. `[гипотеза, подтверждённая структурой]`
- **Wikipedia en Main Page** — если использует canvas2D text (4C §4: «вероятно, основной»), то порча **не** из-за `Canvas2DDrawGlyphRuns` самого по себе, а из-за того, что **canvas2D tape рисуется под тем же `ReplayCanvas` с тем же inline-clip/culling механизмом**. Это **общий знаменатель**: не glyph-атлас, не tile keying, не damage-clip — а **`ReplayCanvas::push_clip`/`clip_to`/`hides`** (replay.rs:246-313, 220-234).

### 2.3. Что проверить (0-code)

- **Log**: на флинге Wikipedia — сколько записей `Canvas2DDrawGlyphRuns` проходит через `replay_records` (replay.rs:989) vs через `play_command` (replay.rs:984). Ожидание: **все** canvas2D-записи идут через `replay_records` → наследуют inline-clip порчу.
- **A/B**: выключить inline clips для canvas2D-записей **только** (фильтр по `header.command_type.is_canvas_2d()` в `replay_records:1007`) — если порча уходит **только** для canvas2D text, а display-list text остаётся — подтверждает общий знаменатель `ReplayCanvas`.

---

## 3. Остатки `replay.rs`/`layers.rs`/`window_server_placement.rs`: 3–5 кандидатов (файл/строка + минимальный тест)

### 3.1. `replay.rs` — culling по `ink_bounds` без scroll-пересчёта (факт)

- `replay.rs:1830` — `.hides(&self.world.draw_matrix(run.context.spatial), run.ink_bounds.to_float())`. `ink_bounds` — из `run.ink_bounds` (display list run table, builder.rs:647-658 — `ink_bounds` run'а, **не** пересчитывается под scroll). `draw_matrix` — от `frame.scroll_offsets` (2133-2138). `[гипотеза]` при флинге `ink_bounds` остаётся от прошлой позиции, `draw_matrix` — новая → `hides` ложно отсекает видимое (пропуски) или ложно показывает невидимое (повторяющиеся строки).
- **Тест (0-code):** логировать `run.ink_bounds` vs `draw_matrix` для run'ов с inline clips на флинге. Ожидание: `ink_bounds` не двигается, `draw_matrix` двигается.

### 3.2. `replay.rs` — `ensure_canvas_matrix_in_draw_space_of` не вызывается перед `play_command` для canvas2D (факт)

- `replay.rs:1834` — `ensure_canvas_matrix_in_draw_space_of(run.context.spatial)` вызывается **только** в `execute_selected_records_of_run` (для run'ов, которые **не** quad-plan). Для quad-plan run'ов — `classify_raster_run` (quad_plan.rs:1372-1531) **не** вызывает `ensure_canvas_matrix...`; матрица берётся из `mapped.matrix` (layers.rs:2912-2915) — **без** scroll offset'а (см. 3.3).
- **Тест:** логировать, вызывается ли `ensure_canvas_matrix_in_draw_space_of` для run'ов, чьи записи — `Canvas2DDrawGlyphRuns`. Ожидание: **нет** → canvas2D рисуется под матрицей прошлого switch'а.

### 3.3. `layers.rs` (quad-plan draw) — `mapped.matrix` без scroll offset'а (факт)

- `layers.rs:2912-2915` — `let matrix = if base_matrix_is_identity { mapped.matrix } else { base_matrix.multiplied(mapped.matrix) }`. `mapped.matrix` — из `quad_rect_in_frame` (layers.rs:790-793) → `world.draw_matrix(spatial)` — **без** scroll offset'а (draw_matrix — пространственная, не scroll). `[гипотеза]` для quad-plan run'ов (FillRect/image quads) — матрица **не** включает scroll → quads рисуются на старом месте. Но: **quad-plan не бьётся** (tenlux quad-plan чист) — значит, quad-plan run'ы **не** несут inline clips, и их матрица **не** пересчитывается — они статичны. Порча — только в **rejected** run'ах (oldpath) и **canvas2D** (оба идут через `replay_records` с inline clips).
- **Тест:** логировать `mapped.matrix` vs `world.draw_matrix(run.context.spatial)` для rejected run'ов. Ожидание: для rejected — `mapped.matrix` **не** включает scroll, а `replay_records` рисует под `draw_matrix` (которая включает) → рассинхрон.

### 3.4. `window_server_placement.rs` — `content_to_viewport` без glyph `translation` (факт)

- `window_server_placement.rs:723-728` — `content_to_viewport = world.draw_matrix(run.context.spatial).extract_2d_affine()`; `inline_transform_of(header, payload)` применяется к `content_bounds_in_record_space` (725-728). **`translation` из `DrawGlyphRun`/`Canvas2DDrawGlyphRuns` НЕ входит** — только inline transform. `[гипотеза]` window server placement для canvas/video (712-721) — **не** для глифов; глифы внутри canvas-контекста получают placement **без** glyph-translation → window server показывает слой с неверным clip → цветные прямоугольники на прогреве.
- **Тест:** логировать `content_to_viewport` для run'ов с `Canvas2DDrawGlyphRuns` на флинге. Ожидание: placement не двигается, глифы — двигаются.

### 3.5. `replay.rs` — `push_device_space_plane_clip` (341-360) — НЕ страдает (факт)

- Там `self.level.matrix = FloatMatrix4x4::identity()` (строка 343) — клип в device-space, **не** проецируется. Это **не** кандидат.

---

## 4. Android-допущения и оптимизации/ускорения (топ-5–8, S/M/L, риск)

| # | Что | Файл/строка | Размер | Риск |
|---|---|---|---|---|
| 1 | **Inline clip rect проецируется scroll-матрицей** — главный кандидат | `replay.rs:246-256, 1007-1024` | S (вариант B: `ensure_canvas_matrix_in_draw_space_of` перед push_clip) | Средний: лишний set_matrix на run с inline clips; batch не ломается (только при входе в run) |
| 2 | **Culling `hides` по stale `ink_bounds`** | `replay.rs:1830`, `builder.rs:647-658` | S (логировать ink_bounds vs draw_matrix) | Низкий: только отсечение, не отрисовка |
| 3 | **`push_clip_path`/`push_clip_path_bytes` bounds в path-space → clip_to под матрицей** | `replay.rs:287-313` | M (вариант C: хранить local bounds + spatial) | Высокий: path clip'ы — hot path; менять запись |
| 4 | **`inline_transform_of` применяется поверх scroll-матрицы** | `replay.rs:1025-1028, 362-367` | S (не пушить transform, если draw_space не менялся) | Средний: порядок transform'ов |
| 5 | **Canvas2D tape наследует ReplayCanvas clip/culling** | `canvas_2d.rs:388-394, raster_host.rs:1244-1248` | S (фильтр is_canvas_2d в replay_records:1007 — A/B) | Низкий: только диагностика |
| 6 | **`window_server_placement` без glyph translation** | `window_server_placement.rs:723-728` | S (включить translation в content_to_viewport) | Низкий: только placement |
| 7 | **Quad-plan `mapped.matrix` без scroll для rejected run'ов** | `layers.rs:2912-2915, 790-793` | M (для rejected — брать матрицу из `draw_matrix`, не `mapped.matrix`) | Средний: quad-plan draw — hot path |
| 8 | **`base_matrix_is_identity` debug_assert** | `layers.rs:2792-2793` | S (убрать assert, если base не identity при scroll) | Низкий: только debug |

---

## 5. Что ещё не покрыто (батч 6: не читал, перечисляю)

- **`tile_keys.rs` (render-review-3/tile-planning)** — 582, 1186, 1224, 1265: `world.draw_matrix(spatial)` в hasher для tile key. **Не читал** тело `write_matrix` — если туда входит scroll offset, tile key **меняется** при скролле (хорошо); если нет — stale tile. Cloud смотрит.
- **`force_dark`** — `window_server_placement.rs:600` (`flattened()`), `effect_geometry.rs:113` (`is_2d_affine`). **Не читал** применение force_dark к canvas2D — отдельный путь.
- **`animated_transform_spaces`** — `raster_spaces_for_placing.rs:107` (`translation_if_only_translates`), `placing.rs:163/358` (`draw_matrix`). **Не читал** — анимация vs scroll.
- **`effect_geometry`** — `effect_geometry.rs:83,113` (`draw_matrix` для backdrop). **Не читал** — backdrop filter при скролле.
- **`scrollbar_controller`** — 4C: `device_offset_for_index` (visual_context_mod.rs:277-279). **Не читал** — scrollbar при флинге.
- **`visual_context/serialize`** — **не читал вообще**.
- **`window_server/direct_composition`** — `window_server_placement.rs:269,600,723` (прочитано частично), **direct_composition — не читал**.
- **`gpu-frame/queries.rs:183`** — `world.draw_space_of(node) != node` (backface). **Не читал** — backface при скролле.
- **`quad_plan.rs:1372-1531`** — `classify_raster_run` (прочитано), **`simple_inline_clip_rect` (1247-1272) — прочитано**, но **`hash_translated_path_bytes` (1319-1363) — не читал** — position-independent hash для path clip'ов.
- **`scroll-data/canvas_2d.rs`** — **не читал** (только `commands.rs:1733-1749` struct). 4C: «не прочитан вообще».
- **`presenting_mod.rs`** — damage-clip / `raster_translation` / `publish_scroll_shift_actual_offset` — 4C §2, **не перечитывал**.
- **`gpu-frame/raster_host.rs:1244-1248`** — `Canvas2DPainting::play_command` (прочитано), **`begin_canvas_2d_painting` (991-1000) — не читал** — как открывается canvas2D контекст.

---

## Итог (5–8 строк)

**Inline-clip кандидат ПОДТВЕРЖДЁН по коду, но уточнён:** rect в `clip_rect_or_path_device_bounds` — **не device, а run-space** (builder.rs:70, 81-89; 4C §«upstream removed cross-space inline clips»). Порча — не «device-bounds проецируются повторно», а **stale run-space bounds проецируются свежей scroll-матрицей** в `clip_to` (replay.rs:246-256) и `hides` (replay.rs:220-234) — один и тот же механизм для oldpath и hybrid (оба через `replay_records:1007-1024`), и **canvas2D наследует его же** (tape → `SkiaPainter::play_command` под тем же `ReplayCanvas`), что и есть общий знаменатель Wikipedia. `Canvas2DDrawGlyphRuns` **сам по себе не источник** — у него нет ни матрицы, ни clip'а, ни culling'а (canvas_2d.rs:270-287, raster_host.rs:1244-1248). Фикс: **вариант B** (1 строка — `ensure_canvas_matrix_in_draw_space_of(run.context.spatial)` перед `push_clip` в `replay_records:1007`) — консистентность, не отмена проекции; вариант C (хранить local bounds + spatial) — только если B не убирает полосы. 5 дешёвых log-only тестов (§1.5). Ничего не менял.