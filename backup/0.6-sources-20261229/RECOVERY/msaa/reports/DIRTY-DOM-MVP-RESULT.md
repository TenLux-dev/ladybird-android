# DIRTY-DOM-MVP-RESULT — MVP dirty для DOM/анимаций (B+P1+P2): что сделано, A/B на Moto, вердикт по B

**Дата:** 27.12.2026, 23:10–00:00 VLAT (ночная смена) · **Исполнитель:** q4-jit-dev · **Moto — тестовый APK, на 0.5.5 не откатывал; Tecno не трогал; lb-msaa возвращён clean.**
**Ветка:** `feat/dirty-dom` в `/root/lb-dirty-dom` (от `feat/vc53-scroll-shift` @`4a387364fb7` = `vc53-i32-q1` + E2-opt v3a; shift/band-флаги OFF → дефолт = vc53). Коммиты: **`2f151fc591d`** (B+P1+P2+E3 diag), **`bc8c84d8b93`** (DIRTY-DIFF diag). C++ syntax rc=0; `cargo check -p compositor_core --offline` OK.
**APK:** `release-058/Limes-057-vc53-dirtydom.apk` (sha256 `d9ef5c52cd119ed35296e158d72629179920a3c58fe7c096127bda03376ff99d`) — A/B OFF/ON; `Limes-057-vc53-dirtydom-diag.apk` (sha256 `24273ef0481b18520bd31753f23cb15123e814814dbea6f178c8d34b9e09f58b`) — +DIRTY-DIFF diag (установлен на Moto сейчас). Сборки — в lb-msaa (detached), по согласованию с msaa; `feat/057-candidate` @`6a17a57d1ab` clean.
**Флаг:** `dirty-quad.flag` — **default OFF**; OFF = поведение vc53 байт-в-байт (C++ хук не читает атомики, Rust не считает diff).

---

## TL;DR (честно)

- **Код B+P1+P2 написан, собран, прогнан на Moto A/B — но partial damage НЕ получился: `partial=0` на всех прогонах.** Причина не в P1/P2, а в **B**: `stale_rect` на quad-plan пути — не результат pool-проверки, а **жёстко `viewport_rect` из fast path'а** `layer_update_of_stack` (`layers.rs:1513–1555`): при `quad_plan_for_frame.is_some()` (и без layer-overlay/raster_to_frame) функция сразу возвращает `(layer_update, viewport_rect)` — **`shown_tiles_by_layer` пуст, tile keying не считается**. Мой B-код вставлен в stale-цикл full-пути (там, где shown-тайлы есть) — на quad-plan пути он просто **не исполняется** (DIRTY-DIFF-логов 0). Т.е. **B (tile-hash diff) мёртв by construction**: чтобы его включить, надо вернуть tile keying на quad-plan путь (стоимость keying — ровно то, что fast path убрал: `lu_us` ~12 µs на dom против ~105 µs на full-пути tenlux) и получить гранулярность 1024×512 (10 тайлов). **Не чинить.**
- **E3 baseline «full» объясняется этой же строкой:** `stale_rect = viewport_rect` → `FrameDamage = full` → `repaint` full (StoreDamage) → `painted=full` → 290/290 кадров DOM и 217/251 скролла.
- **Следующий шаг — A (quad-plan diff)**, а не B: сигнатуры `QuadEntry` (`content_key`, `rect`, `color`, `opacity`, `spatial`, `rounded`, `glyph_run`/`raster_payload` hash, `image frame_id` и т.д.) + per-frame transform (для анимаций), rejected-раны (fill-rounded-ring / paint-scrollbar → gutter∪damage / bbox / full), frame-state квады → full/bbox, `damage_grown_over_what_composited_effects_read`, fallback full при сомнении. Оценка **4–7 ч** + сборка + Moto/Tecno. P1/P2-обвязка (blit prev→store, clip, painted=damage, repaint=damage, StoreDamage не копить, atomics) **готова и ждёт первого partial** — в бою не проверена (partial не приходил).
- **A/B Moto (ON `dirty-quad.flag` vs OFF, тот же APK):** `e3-dom.html` — ON: E3-DAM 304, frame=full 304/304, partial=0, painted=1080×2285; OFF: 306/306, full 306/306, partial=0. `e3-dom-mut.html` (только #mut): DAM 5, stale/frame full на кадре мутации (t=3060, 3884). `e3-dom-anim.html` (только анимация): DAM 300, full 300/300. tenlux scroll: partial 0 (как и должно быть). **crash 0, FATAL/ANR 0** во всех прогонах. **Скрины ON vs OFF (dom): пиксель-дифф mean|d|=0.183, отличия только rows 50–82 (статус-бар/часы) → контент идентичен** (но это лишь подтверждает, что OFF-путь не сломан; partial-кадров не было).

---

## 1. Что реализовано (код)

**B (tile-hash diff — как задумано, но см. §3):**
- `presenting/mod.rs`: в `ContextPresenting` — `prev_tile_hashes: HashMap<(u32 /*layer*/, i32, i32), (u128 /*ContentHash*/, IntRect)>` + `dirty_quad_rect_for_paint: Option<IntRect>`; `dirty_quad_enabled()` (флаг `dirty-quad.flag`, OnceLock); атомики `DIRTY_QUAD_{ACTIVE,X,Y,W,H}` + `publish_dirty_quad_rect()` + extern `compositor_dirty_quad_{active,x,y,w,h}()`; сброс публикации в начале `prepare_frame`.
- `presenting/layers.rs`: `stale_rect_from_tile_diff(prev, layer_index, shown, replays_whole_list, cannot_tell)` — в цикле stale (full-path) при `dirty_quad_enabled() && quad_plan_for_frame.is_some()`: `stale |= part_of_cell_needed` тайлов, у которых `content_hash` изменился/новый/пропал vs прошлый кадр; карта чистится, когда кадр идёт не по quad-plan пути; `sorts_planes_by_depth`/whole-list → full (учтено).

**P2 (quad-plan уважает damage):**
- `draw_quad_plan`: `dirty_quad_rect = self.dirty_quad_rect_for_paint`; при partial: **не** `raster.clear`, **не** `first_quad_covers_store`; квады, не пересекающие damage, пропускаются (CPU); перед `raster.paint(... Page ...)` — `publish_dirty_quad_rect(Some(rect))` (C++ читает в `begin_painting`).
- `composite_frame_from_layers`: `dirty_rect_for_paint = self.dirty_quad_rect_for_paint.take()`; в `quad_plan_covered_store` ветке при partial возвращает **damage rect** как painted (иначе `raster_rect`).
- `prepare_frame`: при partial `repaint_rect = damage_rect` (вместо `store_damage.take(...)` — `StoreDamage`/6 сторов не раздувают rect, missed не копится); `damage_rect` для `painted != repaint` не трогается; full-кадры — как раньше.
- `frame_damage_for`: partial damage растёт через `damage_grown_over_what_composited_effects_read(overlay ∪ stale(=diff) ∪ anim)`.

**P1 (C++ `CompositorState.cpp`, флаг `dirty-quad.flag`, default OFF):**
- `StoreDirtyState { prev_surface (RefPtr), prev_w/h, prev_valid, clip_surface, clip_save_count, pending_snapshot_surface, partial/no_prev/same_surface counters }`; `kDirtyQuadFlag`; extern `compositor_dirty_quad_*`.
- `begin_painting` (Page, outermost, AHB): при partial — `prev_source = prev_surface->sk_image_snapshot<sk_sp<SkImage>>()` (Skia COW, без копии), `save` → `resetMatrix` → `drawImage(prev,0,0,kSrc,Nearest)` (полный блит) → `restore` → `clipRect(damage, kIntersect)`; запоминает `clip_surface`.
- `end_painting`: `restoreToCount(save)`; `prev_surface = *store` (RefPtr(T&) refs, НЕ `adopt_ref`); `prev_valid`; лог `DIRTY-QUAD: partial=N rect=WxH@x,y store=WxH src=0/1` (первые 3 и каждый 30-й) / `no prev → full`.
- C++ `flags`: enabled read once per process → `DIRTY-QUAD: enabled ...` в logcat.

**Diag (для A/B и разбора):** `E3-DAM` (как в e3e4: frame/full/rs_full/anim_none/overlay/stale/layer_only/lu_us), `E3-REPAINT` (+`partial=`, `dirty_flag=`), `DIRTY-DIFF:` (tiles/changed/whole_list/cannot_tell/cur/prev-хэши) — `bc8c84d8b93`.

**Чего НЕТ (осознанно, инкремент):** A (quad-plan diff) — не начат; gutter∪damage / rejected-ран bbox — нет; `src=1` same-store → сейчас корректный COW snapshot+блит (не full-fallback); `frame_changes_nothing`/`grow` не переделывались (grow уже применяется к partial); тесты unit — нет (только A/B на Moto); Tecno — не трогал (замер — следующее окно).

---

## 2. A/B на Moto

Устройство Moto G60s (`ZY22DZVLMC`), 0.5.7, оба прогона — свежий запуск, флаги: `perf-stats.flag` + `gpu-diag.flag` (+ `dirty-quad.flag` в ON). `adb reverse tcp:8123`; локальный `e3-dom.html` (мутация #mut на 2.5 с, анимация 5–7.5 с, вставка абзаца 8 с, фон 10.5 с; 16 с ожидания), затем tenlux + 2 флинга.

| прогон | страница | E3-DAM | frame full | stale full | partial (`E3-REPAINT partial=1`) | DIRTY-DIFF строк | DIRTY-QUAD (logcat) | crash |
|---|---|---:|---:|---:|---:|---:|---|---:|
| **ON** (`dirty-quad.flag`) | e3-dom.html | 304 | **304/304** | 304/304 | **0** | **0** | только `enabled` (0 partial) | 0 |
| OFF (без флага) | e3-dom.html | 306 | 306/306 | 306/306 | 0 | — | 0 | 0 |
| ON | e3-dom-mut.html (только #mut) | 5 | 5/5 (в т.ч. t=3060, 3884) | 5/5 | 0 | 0 | enabled | 0 |
| ON | e3-dom-anim.html (только анимация) | 300 | 300/300 | 300/300 | 0 | 0 | enabled | 0 |
| ON | tenlux scroll | 402 (прогон 1) / 289 (прогон 2, diag APK) | full/empty/partial как в baseline | — | 0 | 0 | enabled | 0 |
| OFF | tenlux scroll | 378 | — | — | 0 | — | 0 | 0 |

- `E3-REPAINT` ON dom: `repaint=painted=1080×2285`, `equal=1` на 302/304 (2 — первый пейнт в стор 1336×2541/1336×2542, `equal=0`); `partial=0` везде.
- **Пиксель-критерий:** `moto-dirty-dom.png` (ON) vs `moto-full-dom.png` (OFF): форма 1080×2460; `mean|d|=0.183`; пикселей >32 — 2807; **все отличия в строках 50–82** (статус-бар: часы 23:2x/иконки). Контент страницы (MUT-AFTER, INSERTED, фон) идентичен. (ON-прогон — full-путь, поэтому это контроль «OFF-путь не сломан»; partial-кадров для проверки корректен ли blit+clip не было.)
- tenlux ON vs OFF скрины сравнить по пикселям нельзя (разные позиции скролла из-за тайминга), но поведение/цифры идентичны baseline, crash 0.
- Moto после теста: `Limes-057-vc53-dirtydom-diag.apk` (0.5.7, sha 2427…), флаги чистые (**только `gpu-compositor-active.flag`**), unlocked, timeout 60000, stayon false; на 0.5.5 не откатывал. Tecno не трогал. HTTP-сервер (python) остановлен.

---

## 3. Почему partial=0 — корневая причина (исправляет LAYER-DAMAGE-ANALYSIS §2)

**Факт 1 (код):** `layer_update_of_stack` (`layers.rs:1513–1555`, база `4a387364fb7`):
```rust
if self.quad_plan_for_frame.is_some()
    && self.layer_overlay.overlay().is_none()
    && frame.frame_inputs.raster_to_frame.is_none()
{
    let stack = self.layers.live_stack.as_ref()…stack.clone();
    let layers = PaintedLayers { stack, compositing_of_layers: Vec::new(), …, shown_tiles_by_layer: Vec::new(), … };
    …
    return Ok(Some((layer_update, viewport_rect)));     // <-- stale_rect = ВЕСЬ viewport
}
```
→ на quad-plan пути: `stale_rect = viewport_rect` (full), `shown_tiles_by_layer` пуст, tile keying и `stale_rect_of_layer` не выполняются (fast path введён, чтобы не платить per-layer/tile-keying работу).
**Факт 2 (Moto):** при ON `DIRTY-DIFF` не вывелось ни разу (ни dom, ни tenlux) → `stale_rect_from_tile_diff` не вызывался → условие в stale-цикле ложно либо цикл не доходит: в quad-plan пути `compositing_of_layers` пуст → цикла нет вовсе. `E3-DAM` ON dom: frame=full, stale=full, layer_only=0 — как в baseline.
**Факт 3 (цена):** `lu_us` (время `layer_update_for`) на dom (quad-plan fast path) — avg **12 µs** (min 7, max 97); на tenlux full-пути — avg 105 µs (max 609). Т.е. возврат tile keying на quad-plan путь = вернуть ~0.1+ мс/кадр и per-layer работу, которую fast path сознательно убрал; выигрыш — гранулярность 1024×512 (10 тайлов, min ~20% экрана). Для DOM-мутации в 1–2 тайла это возможно, но **B = «использовать уже считаемые хэши» — неверно, хэшей нет**.
**Вывод (B0-гейт, как просил GigaChat):** B — **мёртв** в текущем виде/без пере-включения keying; **не чинить**. Правильный путь — **A (quad-plan diff)**: `plan.quads` уже есть каждый кадр (68 квадов на e3-dom; на tenlux ~сотни), поля `QuadEntry`: `content_key: u64`, `rect`, `color`, `opacity`, `spatial: SpatialNodeIndex`, `rounded: Option<CornerRadii>`, `glyph_run: Option<Vec<u8>>`, `image: Option<ImageQuad{frame_id, src_rect, dst_rect, scaling_mode, opacity, apply_force_dark}>`, `raster_payload: Option<Vec<u8>>`, `raster_origin`, `raster_command_type`, `run_index`; `rejected: Vec<RejectedRun{run_index, reason}>` (e3-dom: 2 — `fill-rounded-ring` 1, `paint-scrollbar` 1; tenlux: 18–22 scrollbar-ранов и т.п.).
**Важно для A (из ревью GigaChat, подтверждаю по коду):**
- **rejected-раны рисуются в том же Page paint session** → наш `clipRect(damage)` их обрежет: `paint-scrollbar` (гуттер!) и `fill-rounded-ring` (фоны `.box` у #mut/#anim — их ширина меняется при мутации текста!) вне damage пропадут → **gutter∪damage / bbox reach rejected-ранов** или full при их изменении — обязательно (п.4 ревью);
- **transform/анимация:** `rect` в draw space не меняется при `translateX/scale` — нужна матрица/`dst` кадра (в `draw_quad_plan` mapping `mapped.dst`/matrix считается из `world` + `quad_rect_in_frame`); проще для animated frames использовать уже имеющийся `damage_of_layers_moved_by_animated_transforms` (в e3-dom `anim_none=0` на 288/290 → rect есть; old∪new) вместо full; для DOM-мутации — diff сигнатур без matrix + сдвиги rect (insert → у многих rect меняется → full, честно);
- **frame-state:** `background-color` анимация (`pulse` в e3-dom!), caret/scrollbars/live content — пиксели меняются без смены `content_key`/rect → в сигнатуру frame-state hash или full/bbox;
- **grow `damage_grown_over_what_composited_effects_read`** — применять к partial (уже в `frame_damage_for`); если partial пересекает read-reach — grow (как сейчас);
- **`src=1` same-store** — сейчас COW snapshot+блит same surface (корректно, дороже); для MVP-A можно сделать явный full-fallback (не клипить/blit'ить), чтобы не ловить COW-края; `no_prev`/первый dirty-кадр: C++ prev invalid → рисует full (без clip), а Rust считает `painted=damage` — bookkeeping-расхождение (не пиксели); для A согласовать: не публиковать partial, пока нет валидного prev (Rust может считать «прогретые» кадры после 2 подряд quad-кадров);
- **6 сторов / missed:** в partial сделано (repaint=damage, `StoreDamage` не вызывается); full-кадры — как раньше (frame_damage=full → `take` даёт full, missed не мешает); clear-on-full — не трогал (первый пейнт в стор 1336×2541/2542 — `eq=0` 2 кадра, как в baseline);
- **пиксель-критерий prev/after** — для A: сравнивать скрин до/после события (не только лог), напр. `mut` до 2.5 с / после 3.5 с; ghost 1/16 логом не ловится;
- **`sorts_planes_by_depth` → full** — в A: `stack.one_layer_list_cannot_tell_which_records_show_in_tile()`/`replays_whole_list()` → full;
- **A/B метрики (GigaChat):** AB-1 B-only (1–2 тайла) — у нас получилось «10/10 (нет diff)» → B0 = fail; AB-2 B+P1 на Tecno #mut vs rv2off+band 7.1 — не делался (partial нет); AB-3 + маска — нет. На Tecno — в следующее окно только после A.
- **Где именно `rv2off` в приоритете:** E2 показал, что clip на quad-plan (band-clip) режет 36.5→7.9–10.3 мс, т.е. P1-клип на quad-plan работает; rv2off+band 7.1 — независимый путь; P1 не проверен (partial не было). A ставит quad-plan-diff как источник partial; если rv2off-гейт пройдёт — dirty можно переносить на rv2off-путь (тот же `clipRect`+blit; `damage_grown`/StoreDamage те же).

---

## 4. Что осталось (по приоритету)

1. **A (quad-plan diff) — следующий шаг, ~4–7 ч:** сигнатуры `QuadEntry` vs прошлый кадр (`prev_quad_sigs: Vec<QuadSig>` в `ContextPresenting`; `QuadSig` = run_index + content_key + rect + color + opacity.to_bits + spatial.0 + rounded(радиусы) + hash(glyph_run bytes) + hash(raster_payload)+origin+command_type + image{frame_id,src,dst,scale,opacity,force_dark}); `changed |= old_rect ∪ new_rect`; scroll (`off` изменился / все rect сдвинулись) → full; anim-кадры → `damage_of_layers_moved_by_animated_transforms` (old∪new), без matrix-diff в первой версии; rejected: сравнить `plan.rejected` (run_index/reason/их span hash) — изменился → full или bbox reach; gutter: `union(damage, overlay_damage_rect (gutter))`; frame-state: `bg-animation`/live → full или bbox квада; `damage_grown…`; fallback full при любом сомнении (длина/порядок/структура изменились, plan пересобран с другой run_count и т.п.); флаг тот же `dirty-quad.flag` (OFF default). P1/P2 — уже готовы, проверить первым же partial-кадром (Moto: `E3-REPAINT partial=1`, `painted=repaint`, `DIRTY-QUAD: partial=N rect=…`, скрин до/после).
2. **`src=1` → full-fallback; `no_prev` → согласовать partial только после валидного prev** (C++ счётчики `same_surface_count`, `no_prev_count` — уже логируются).
3. **Tecno (следующее окно):** `gpuWait`/кадр на #mut-кадре: A vs rv2off+band (7.1 мс) vs quad-plan full (36.5); скрины до/после; scroll не задет; `src=0`.
4. **Не в этом цикле:** C (layout dirty, 2–4 дня); 120/60 fps-обещания; unit-тесты (сейчас только A/B на Moto + `cargo check`).

---

## 5. Принято из ревью GigaChat (AI Studio + Cloud) — статус

| пункт ревью | статус |
|---|---|
| B0-гейт первым; B — только если E3 покажет full; иначе не чинить | **сделано по сути:** E3 full (304/304) → B проверен на Moto → partial 0, DIRTY-DIFF 0 → **B мёртв** (причина: fast path hard-codes stale=viewport; хэши не считаются). Не чиню. |
| P1 — поверх rv2off; «4–8 мс» — это rv2off+band, не quad-plan | Принято к сведению: по E2 clip на quad-plan режет 36.5→7.9–10.3 (работает), но rv2off+band 7.1 — независимый baseline; P1 реализован в общем C++ хуке (не привязан к quad-plan), для rv2off-пути применим так же; **не проверен** (partial не было). |
| P2 — три места: quad-plan не принимает damage; `prepare_frame` grow→full; StoreDamage 6 сторов; + grow-путь | Сделано: quad-plan принимает damage (skip/clear/painted=damage); `repaint_rect=damage` при partial (StoreDamage не копит missed); grow-путь — damage уже растёт через `grow(overlay ∪ stale ∪ anim)`; `frame_changes_nothing` не менял. Осталось: проверить на реальном partial. |
| scrollbar-gutter в клип (gutter∪damage) | **НЕ сделано** — важно: `paint-scrollbar` rejected-ран рисуется в том же Page paint session → будет обрезан; в A — `union(damage, gutter/overlay_damage_rect)` + rejected bbox. |
| `src=1` → явный full-fallback | Не сделано: сейчас COW snapshot + блит same store (корректно, дороже); `same_surface_count` логируется; в A — заменить на full-fallback. |
| пиксель-критерий prev/after (ghost 1/16 логом не ловится) | Для ON/OFF dom-скринов сделан (идентичны, rows 50–82 = статус-бар); для partial-кадаров — ещё предстоит (A). |
| `sorts_planes_by_depth`→full; frame-state не в hash (тест hash №1) | B: whole-list учитывался; A: `replays_whole_list`→full; frame-state (bg-animation/caret/scrollbar) — обязательный пункт сигнатуры/фолбэка. |
| 6 сторов: missed не копить | Сделано (partial: `repaint_rect=damage`, `take` не вызывается). |
| A/C не в этом цикле; 120 не обещать | A — следующий (4–7 ч); C — нет; 120 не обещаю. |

---

## 6. Артефакты

- `release-058/dirtydom/`: `apply_dirty.py` (B+P1+P2+E3 diag), `apply_diag_dirty.py`, `add_diffdiag.py`, `cargo-check.sh`, `syntax-check-cs.py`, `moto-dirty.ps1` (A/B: dom+tenlux, `-On`), `dom-one.ps1` (одиночная страница), `an.py`/`tl.py`/`pxdiff.py`; страницы `e3e4/e3-dom-mut.html`, `e3e4/e3-dom-anim.html` (+ `e3-dom.html`).
- Логи/скрины: `moto-{dirty,full}-dom-diag.txt` / `-logcat.txt` / `-crash.txt` / `-dom.png`, `moto-{dirty,full}-tenlux-*`; `moto-{mut-on,anim-on}-*`; `moto-domdiag-on-*`; `moto-diag2-*`; `e3e4/moto-e3-*-diag.txt` (baseline).
- Код: `/root/lb-dirty-dom` `feat/dirty-dom` @`bc8c84d8b93` (сборки — `2f151fc591d` и `bc8c84d8b93`); `Limes-057-vc53-dirtydom.apk` (sha `d9ef5c52…`), `Limes-057-vc53-dirtydom-diag.apk` (sha `24273ef0…`); `build-vc53-dirtydom*.log`.
- Связанные: `E3-E4-RESULT.md`, `DIRTY-MOTO-CHECKLIST.md`, `LAYER-DAMAGE-ANALYSIS.md` (**с поправкой в шапке**), `GCH4-DAMAGE-ANALYSIS-aistudio.md`, `GCH4-DAMAGE-ANALYSIS-cloud.md`; `SHIFT-OPT-RESULT.md`, `E2-BANDCLIP-RESULT.md`.
