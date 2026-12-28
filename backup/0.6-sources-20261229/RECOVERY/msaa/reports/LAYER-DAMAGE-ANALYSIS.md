# LAYER-DAMAGE-ANALYSIS — почему damage всегда full и что нужно для частичного damage

> **⚠️ ПОПРАВКА (27.12, 23:35, по итогам dirty-dom MVP — см. `DIRTY-DOM-MVP-RESULT.md`):** механизм в §2 ниже описан
> неверно. На дефолтном quad-plan пути до `stale_rect_of_layer`/tile-пула дело **не доходит**: в
> `layer_update_of_stack` (`presenting/layers.rs:1513–1555`) есть **fast path renderer-v2** — при
> `quad_plan_for_frame.is_some() && layer_overlay.overlay().is_none() && raster_to_frame.is_none()` функция сразу
> возвращает `Ok(Some((layer_update, viewport_rect)))`, т.е. **`stale_rect = viewport_rect` жёстко**, а
> `shown_tiles_by_layer` пуст, compositing пуст и tile keying/`stale_rect_of_layer` не выполняются вообще (это и
> экономит: `lu_us` на e3-dom ~12 µs против ~105 µs на full-пути tenlux). Поэтому: (а) «pool пуст → все тайлы stale» —
> не причина; (б) tile-hash diff (B) на quad-plan пути не из чего считать — хэшей тайлов там нет (DIRTY-DIFF-логи = 0,
> partial = 0 в Moto-прогоне); (в) реальный путь к partial — **diff `quad_plan` (A)**, а не B. Остальной разбор
> (карта кода, `StoreDamage`/6 сторов, `painted=full`, варианты A/B/C, оценки) в силе; §2 в части «почему full»
> читать с этой поправкой.

**Дата:** 27.12.2026, 23:20–23:50 · q4-jit-dev · Код: `/root/lb-e3e4` (`feat/e3e4` @`35495527231` = `feat/vc53-scroll-shift` @`4a387364fb7` + E3/E4-инструментация; поведение/дефолты не менялись). Данные: `E3-E4-RESULT.md` (Moto, `moto-e3-*-diag.txt`; подтверждено msaa-dev). Tecno не трогал.

## 0. Короткий ответ

1. **Корень full:** `stale_rect` считается в `stale_rect_of_layer` **по tile-пулу**: тайл «не изменился», только если его `content_hash` совпал с `held_by_layer` **и** в `pool` лежат актуальные пиксели. Дефолт (renderer-v2 ON) рисует страницу **quad-plan'ом напрямую** (`draw_quad_plan`) и **не растеризует тайлы** → `pool`/`held_by_layer` пусты → **каждый shown-тайл «stale»** → union = весь viewport 1080×2285 каждый кадр (скролл, DOM, анимация). `layer_only=0`; `repaints_everything`/`rs_full` — только первые кадры. E3: tenlux 282/282 full (+ пустые/18 partial), DOM-страница **290/290 full**.
2. **Partial есть только у scrollbar-fade:** `40×2285@1040,0` (3% vp) — кадры, где страница не held by frame, а меняется overlay-полоса; для tick-пути это единственный partial.
3. **Dirty для скролла не нужен:** при скролле меняются позиции/трансформации всех записей → per-tile hash меняется у всех → dirty=full; скролл закрыт shift-opt v3a-nozero / band-clip (E2 7.9–10.3 мс) / rv2off (9.6–10.5 мс).
4. **Dirty для DOM/анимаций получить можно раньше скролла**, но нужны две части: **(i) источник partial damage** — hash-diff per tile из уже считаемых `content_hash` (B) или diff `quad_plan` по `content_key`+rect (A), (C) layout-dirty — дни; **(ii) частичная отрисовка + store-стратегия** — сейчас `draw_quad_plan` игнорирует `damage_rect`, возвращает full `painted`, а 6 сторов ротацией раздувают `repaint_rect` до full.
5. **Оценка:** MVP dirty для DOM/анимаций (B + блит prev-store + клип paint) — **~7–11 ч (1–1.5 дня)**, DOM/анимация-кадр 36.5 → **~4–8 мс** на G57 (оценка, замер — следующее окно Tecno); A (точнее по bbox) +3–4 ч; C — 2–4 дня.

## 1. Как формируется damage (карта кода)

- **WebContent→Compositor:** display list + `FrameInputs` (scroll snapshot, scrollbars, overlays, painted_at, raster_to_frame) + LayerPlan. **Списка dirty-rect'ов из layout/paint нет** — `FrameDamage` считается в presenting сравнением с прошлым кадром.
- **`FrameDamage`** (`presenting/damage.rs:106`): `{rect_in_raster_device_pixels, layers}`. **`frame_damage_for`** (`damage.rs:166–260`): `repaints_store_in_full` (viewport/clear/lcd); `layer_update_for → (LayerUpdate, stale_rect)`; `overlay_damage_rect` (overlays diff — на tenlux/DOM 0×0); `damage_of_layers_moved_by_animated_transforms` (Some(rect) при анимированных transform; None → full; E3 DOM `anim_none=0` 288/290 — путь активен, не причина); итог: `repaints_everything ? raster_rect : layer_update.damage_grown_over_what_composited_effects_read(overlay ∪ stale)`.
- **`stale`** = `composited_effects.stale_rect` (изменившиеся composited-эффекты, `layers.rs:1100–1170`) ∪ media-replay изменения (`layers.rs:1820–1845`) ∪ `layers.tiles.stale_rect_of_layer(shown_tiles_by_layer[layer], …)` по held-слоям (`layers.rs:1863`).
- **`stale_rect_of_layer`** (`presenting/tiles.rs:372–416`):
  `tile_is_unchanged = held_tiles[coord] == tile.content_hash && pool.get(hash).holds_current_pixels_over_ignoring_backend(tile.part_of_cell_needed)`; иначе `stale |= part_of_cell_needed` (+ `held_tile.held_part_of_cell`, held-тайлы в не показанных ячейках).
- **`StoreDamage`** (`damage.rs:55–90`): `take(bitmap_id, frame_damage, store_rect)` (`:64`): новый стор → `repaint_rect = store_rect` (full); иначе `repaint_rect = missed[bitmap] ∪ frame_damage`, `missed[всех] |= frame_damage`. На Android **6 сторов** (`backing_stores.rs:259–269` — release presented store идёт round-trip через browser process). `add_damage_to_other_stores` — при `painted_rect != repaint_rect`.
- **`prepare_frame`** (`presenting/mod.rs:1388–1408`): `damage_rect = frame_damage.rect…`; `repaint_rect = store_damage.take(bitmap, damage_rect, store_rect)`; `painted_rect = composite_frame_from_layers(..., repaint_rect, ...)`; `if painted_rect != repaint_rect { damage_rect = viewport; add_damage_to_other_stores(...) }`.
- **E3:** tenlux (282 E3-DAM/265 E3-REPAINT): frame full 230 / empty 34 / partial 18 (`40×2285@1040,0`); `stale`: 0×0 136, 40×2285 79, 1080×2285 66; `layer_only` 0×0 все 282; `repaint`: FULL store 64, ==frame 181, 1080×2285 20; store 1336×2542 ×206, 1080×2285 ×56, 1336×2541 ×3; `painted` 1080×2285 247 / 40×2285 15 / 1336×2542 3; `equal` 260. DOM (290/290): frame/stale/repaint = full, `layer_only`=0, `full=1` 4, `anim_none=0` 288.

## 2. Почему stale = full (механизм)

- `layer_update_for` (`layers.rs:1376`): `use_held_plan = self.quad_plan_for_frame.is_none() && !plan_shows_too_many_tiles;` → при валидном quad-plan `use_held_plan=false` → стек = **один Painted-слой на весь viewport** (`one_layer_stack_of_frame` → `LayerStack::one_layer_replaying_whole_list(… PlanShowsTooManyTiles)`, `layers.rs:624–656`).
- Tile keying **всё равно считается**: `shown_tiles_by_layer[base]` = тайлы сетки **1024×512** (`LibCompositing/.../tiles.rs:11–12`): 1080×2285 → 2 кол. × 5 ряд. = 10 тайлов; `content_hash` — `key_shown_tiles`/`key_tile` (`tile_keys.rs:1871`, `:1989–2045`) = `content_hash_of_placed_range_near_area` (только записи «около» тайла) + frame state (`with_frame_state_of_records`: live content/scrollbar/time/bg-animation, `:1550–1600`).
- `raster_tiles_of_layers` (`layers.rs:2620`): `if renderer_v2_enabled() { … if let Some(rects) = self.draw_quad_plan(env, frame, layer_update) { return rects; } }` (`:2645–2657`) — **выход до растеризации тайлов**; `pool`/`held_by_layer` для страницы не пополняются (diag Tecno: `QUADPLAN: tiles=false reason=ok` — `sorts_planes_by_depth=false`, keying per-tile).
- → в `stale_rect_of_layer` каждый из 10 shown-тайлов: `held` пуст, `pool.get` None → `tile_is_unchanged=false` → `stale = union(cells)` = **full viewport**. `damage_grown…(full)` = full → FrameDamage full; `layer_only=0` (собственный layer damage пуст, всё даёт stale).
- **`composite_frame_from_layers`** (`layers.rs:2787`): `if quad_plan_covered_store { …; return self.raster_rect(); }` → quad-plan всегда возвращает painted=full и **не получает damage_rect**.
- **Partial 40×2285** на fade: `compositing.is_held_by_frame()` false → `continue` (`layers.rs:1858–1864`) → stale только overlay/media (gutter). Т.е. механизм partial есть, но в quad-plan пути вход пустой.
- **Крайний случай:** `sorts_planes_by_depth` → `one_layer_list_cannot_tell_which_records_show_in_tile()` (`display_list/layers.rs:1040`) → `replays_every_record_into_every_tile` → `content_hash = content_hash_of_whole_list()` (`tile_keys.rs:2028`) → любое изменение меняет все тайлы → full даже с пулом (на tenlux не этот случай).
- **Множитель:** 6 сторов: даже частичный frame_damage (gutter) при ротации даёт union; partial держится, пока все пропущенные damage — тот же gutter.

## 3. Варианты partial damage

### B (рекомендую первой): tile-hash diff без пула
В `layer_update_of_stack`/`frame_damage_for` для straight-слоя сравнить `content_hash` shown-тайлов с хэшами **прошлого кадра** (`HashMap<(LayerIdentity,TileCoord), ContentHash>` в `ContextPresenting`), а не с пулом: `stale = union(part_of_cell_needed)` изменившихся/новых/пропавших тайлов ∪ старые места held-тайлов. Для tile-пути (rv2off) — старая логика. Плюсы: хэши уже корректны (scroll/transform/frame-state/animation/media), дёшево (10–27 сравнений); scroll → все изменились → full; DOM → 1–2 тайла; animation → тайлы с анимируемыми записями. Минусы: гранулярность 1024×512 = min ~20% экрана (512×256 MVP-2 → ~9%); надо не сломать tile-path; `sorts_planes_by_depth` → full. **Оценка: 2–4 ч** (Rust ~80–150 LOC + тесты; флаг `dirty-tiles.flag` OFF).

### A (точнее): quad-plan diff
В `frame_damage_for` (до `take()` плана) сравнить `plan.quads` с сигнатурами прошлого кадра: `(content_key, color, opacity, rect/matrix, kind: glyph_run/image(frame_id,src,dst)/rounded/raster_payload(size,origin,opacity))`; изменившиеся/новые/исчезнувшие → `union(old_rect,new_rect)`; `rejected` (rounded-ring 18–22 + scrollbar; replay runs=60, ~23–52 µs CPU) — при изменении их span → full (или bbox reach). Scroll: rect/matrix меняются у всех → full. DOM: bbox изменённого абзаца/блока (единицы %); анимация transform: old∪new bbox. Риски: **аудит полноты сигнатур**; `content_key` семантический и не зависит от scroll → rect/matrix обязателен; frame-state-зависимые квады (caret/scrollbar/live/background-color) — пиксели меняются без смены content_key → включать frame-state hash или всегда dirty; rejected-раны; diff ~300 квадов ≈ десятки µs. **Оценка: 4–7 ч.**

### C: per-layer/rect dirty из WebContent/layout
Собирать invalidated-rect'ы при записи display list (layout/paint), передавать в `FrameInputs`/IPC; presenting берёт union вместо эвристики stale. Точно, но большое изменение (инвалидация+IPC+семантический diff перезаписанных записей) — **2–4 дня**, не сейчас.

### D: порядок
Скролл — shift/band (dirty не нужен и не выиграет: все хэши меняются). DOM/анимации — B/A + частичная отрисовка. **Да, dirty для DOM/анимаций можно получить раньше скролла.**

## 4. Частичная отрисовка и store-стратегия (обязательно)

Сейчас: `draw_quad_plan` не получает `damage_rect`, рисует все ~250–300 квадов; `quad_plan_covered_store` → painted=full, no clip; 6 сторов → в новом сторе вне damage чужие пиксели (StoreDamage union = full).

**Минимальный рецепт (переиспользует E2-opt v3a, `src=0`):**
1. C++ `CompositorState::begin_painting/end_painting` — хук под флагом `dirty-quad.flag`: Rust публикует `dirty_rect` (атомики, как offset-хук); C++: `prev_source = snapshot(prev_surface)` (Skia COW, без копии; проверено: `src=0` во всех 1000+ сдвигах) → `drawImage(prev_source,0,0,kSrc,nearest)` (полный блит 3.4 Мп ≈ 1–2.5 мс на G57 / 1.5 мс Moto по E4) → `canvas.clipRect(damage)` → painter (все квады, GPU только damage) → restore; `prev_surface = *store` (`RefPtr(T&)` — не `adopt_ref`, см. фикс `3d6691fc3a7`). Флаг OFF default.
2. `composite_frame_from_layers`/`draw_quad_plan`: при partial клипе `painted_rect = damage_rect` (не `self.raster_rect()`), `first_quad_covers_store=false`; `repaint_rect = damage`; `StoreDamage` в dirty-режиме не копить (или full-кадры сбрасывают); `damage_grown_over_what_composited_effects_read` — к partial.
3. Scrollbar-fade (40×2285) — можно обработать тем же хуком (blit+clip gutter) — убрать full-кадры; проверить ветку без quad_plan.
4. Альтернатива блиту — in-place в тот же стор: presentation держит presented-стор, 6 сторов → риск; блит проверен.
5. Ожидание (G57): partial-кадр ≈ блит 1–2.5 + paint damage 2–4 (5–10% площади) → **~4–8 мс** vs 36.5 full; CPU-issue всех квадов при клипе ~2 мс (QUADPLAN-DRAW p50 1.1–4.5 мс) — можно позже пропускать непересекающие квады.

## 5. Точки изменений и оценка

| шаг | файлы | что | оценка |
|---|---|---|---|
| B1 | `damage.rs::frame_damage_for`, `layers.rs` (`layer_update_of_stack`/`LayerUpdate`), `ContextPresenting` | хранение прошлых per-tile hash; stale по diff вместо pool-проверки при quad-plan; флаг OFF | 2–4 ч |
| A1 | `damage.rs`, `layers.rs::draw_quad_plan`, `ContextPresenting` | сигнатуры квадов, diff, rejected/frame-state | 4–7 ч |
| P1 | `mod.rs`, `CompositorState.cpp` | публикация dirty-rect; snapshot prev store → blit → clip → painter; restore | 2–3 ч |
| P2 | `composite_frame_from_layers`, `draw_quad_plan`, `prepare_frame` | painted=damage; repaint=damage; не раздувать StoreDamage; grow over effects | 2–4 ч |
| тесты | Moto `e3-dom.html` + tenlux; G57 — след. окно | damage % (ожидаем 1–10% вместо 100%), painted==damage, ghost/0 крашей, scroll не задет | 1–2 ч |
| C | WebContent/layout/paint+IPC | per-rect dirty из layout | 2–4 дня |

**Итого MVP (B1+P1+P2+тесты): ~7–11 ч (1–1.5 дня); с A1: ~10–14 ч.** Основной риск — полнота сигнатур/хэшей и store-стратегия, не diff; флаг OFF до проверки на G57.

## 6. Риски

1. **A:** неполнота сигнатур (content_key не зависит от scroll; разные поля для image/rounded/raster/rect; цвет/opacity/transform).
2. **Frame-state:** caret/scrollbar/live/background-color animation меняют пиксели без content_key — B покрывает (`with_frame_state_of_records`), A — явно.
3. **Rejected-раны:** реплеятся мимо квадов — изменение их span → full (или bbox reach); на tenlux статичны/скроллбар live.
4. **6 сторов/StoreDamage:** без блит-стратегии partial раздуется до full.
5. **Анимации:** transform — `damage_of_layers_moved_by_animated_transforms` (old∪new) + tile hashes; цвет/opacity — frame state/сигнатура.
6. **Гранулярность:** B 1024×512 → min ~20% экрана; 512×256 (MVP-2) → ~9%; менять `TILE_*` осторожно (влияет на tile-path/rv2off).
7. **Scroll не трогать:** dirty-хук только при `off` не изменился (иначе full блит + full quad-plan хуже базы).
8. **Первый кадр/навигация/ресайз:** нет prev/размер изменился → full; `prev_surface` держать RefPtr; `src=1` (тот же стор) → COW-копия (корректно, дороже).
9. **rv2off/tile-path:** pool-логика не должна измениться.
10. **Full-fallback:** план структурно изменился/rejected/frame-state/sort-by-depth/смена scale-контекста → full.

## 7. Проверка

- **Moto (после кода):** `e3-dom.html` — после B1: `E3-DAM frame` на DOM-мутации/анимации partial (1–2 тайла 1024×512), на scroll — full; `painted==damage`; ghost/0 крашей. A1 — bbox абзаца (меньше).
- **Tecno (следующее окно):** `gpuWait`/кадр на DOM/animation до/после (36.5 → ~4–8 мс); scroll не задет; скрины до/после; 0 ghost; `src=0`.
- **Не требуется:** dirty для скролла — shift-opt v3a-nozero / band-clip / rv2off.

## 8. Артефакты
`release-058/LAYER-DAMAGE-ANALYSIS.md`; код-база `/root/lb-e3e4` @`35495527231` (`presenting/{damage.rs,layers.rs,mod.rs,tiles.rs,tile_keying.rs}`, `LibCompositing/.../{tile_keys.rs,tiles.rs,layers.rs,quad_plan.rs}`, `CompositorState.cpp`); `E3-E4-RESULT.md`, `DIRTY-MOTO-CHECKLIST.md`, `DIRTY-RASTER-PLAN.md` §6, `SHIFT-OPT-RESULT.md`, `E2-BANDCLIP-RESULT.md`, `H1-HYBRID-RESULT.md`; MVP-2 skeleton `/root/lb-mvp2` @`5e0080ff892`.
