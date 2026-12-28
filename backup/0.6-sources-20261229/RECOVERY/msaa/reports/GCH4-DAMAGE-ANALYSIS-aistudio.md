# GCH4-DAMAGE-ANALYSIS-aistudio — анализ плана layer-damage / dirty-DOM (Limes, release-058)

**Дата:** 27.12.2026, ~23:15 VLAT · **Автор:** GigaChat 4 (AI Studio), приглашённый архитектор · **Роль:** ревью плана `LAYER-DAMAGE-ANALYSIS.md` (одобрен владельцем), без изменений кода/репо/устройств.
**Источники (прочитаны):** `LAYER-DAMAGE-ANALYSIS.md` (главный), `E3-E4-RESULT.md`, `DIRTY-MOTO-CHECKLIST.md`, `DIRTY-RASTER-PLAN.md` (§3A, §4–§14), `SHIFT-OPT-RESULT.md` (v2/v3a), `H1-HYBRID-RESULT.md`, `E2-BANDCLIP-RESULT.md`.
**Статус:** только анализ. Никаких правок кода, сборок, устройств.

---

## 0. Executive summary (одной строкой + 6 пунктов)

План **структурно верен и стоит своих 7–11 ч** (B+P1+P2), но его главный риск не в diff-логике, а в **полноте сигнатур/хэшей и в store-стратегии при 6 сторах**; самый недооценённый пункт — **P2 (painted=damage) без блита не даёт выигрыша, если клип не режет растр страницы** (это доказано E2: 36.5→8–10 мс только когда клип реально на канвасе page-стора до пейнта). Самое переоценённое — «dirty для DOM раньше скролла»: DOM-кадры в E3 **тоже full** (290/290), и B/A дадут выигрыш **только вместе с P1+P2**, не раньше. rv2off (9.6–10.5 мс, 48–69 fps) — **уже существующий, более дешёвый путь к 60 fps**, чем MVP dirty; грязный растр нужен для 120/тяжёлых страниц, а не как первый шаг к 60.

1. **B — правильный первый шаг** (хэши уже считаются, 10–27 сравнений, 2–4 ч). Но: B без P1+P2 не даёт ни миллисекунды — B лишь делает `stale` частичным, а `painted`/`repaint` в quad-plan пути всё равно full (E3: `painted=1080×2285 ×290`).
2. **A — точнее, но дороже и рискованнее** (4–7 ч): аудит полноты сигнатур — это не «+3–4 ч к B», а отдельный исследовательский кусок, который может закончиться no-go (frame-state квады: caret/scrollbar/live/background-color меняют пиксели без смены content_key — B это покрывает `with_frame_state_of_records`, A — явно, и это легко недосмотреть).
3. **C — 2–4 дня, не сейчас.** Согласен. C не нужен ни для 60 (rv2off/band), ни для MVP dirty.
4. **P1 (blit prev store → clip(damage) → painter → restore) — единственный кусок, который даёт миллисекунды сам по себе.** E2 доказал: клип на канвасе стора режет gpuWait 36.5→8–10 мс. P1 — это E2-механика, обобщённая с «полоса» на «damage_rect». **Это MVP, а не B.**
5. **P2 — не «2–4 ч», а место, где план, скорее всего, сломается:** `composite_frame_from_layers` при `quad_plan_covered_store` возвращает `self.raster_rect()` (full) и **не получает damage_rect** (LAYER-DAMAGE §2). Пока это не тронуто, любой partial damage от B/A дорастает до full в `prepare_frame` (`painted_rect != repaint_rect` → `damage_rect = viewport` + `add_damage_to_other_stores`). Плюс 6 сторов: даже честный partial `frame_damage` при ротации union'ится в full (E3: 64/265 repaint=FULL store).
6. **Главный упущенный факт:** E2 уже показал, что **дефолтный quad-plan ~3.5× дороже старого replay** (36.5 vs 10 мс), и rv2off один даёт 48–69 fps без единого изменения damage. План ставит цель «DOM/анимация 36.5→4–8 мс на G57» — но **4–8 мс — это стоимость band-clip'а на rv2off-пути (7.1 мс), а не quad-plan пути**. На quad-plan пути даже идеальный partial damage упрётся в стоимость самого quad-plan'а (QUADPLAN-DRAW draw_us 6–112 мс). Порядок: сначала rv2off-гейт (уже готов), потом dirty-растр поверх дешёвого пути.

**Рекомендация одной строкой (детали в §6):** не начинать с B — сначала 30-минутный E3-лог (`FrameDamage.rect` на scroll/DOM/animation, уже есть diag), затем P1 (обобщённый E2-клип на damage_rect, 2–3 ч) поверх **rv2off-пути на G57-гейте**, B — только как источник dirty для non-scroll (DOM/анимации), A — не делать до замера B; C — не делать вообще в этом цикле.

---

## 1. Критика LAYER-DAMAGE-ANALYSIS (что верно / переоценено / упущено)

### 1.1. Верно (подтверждено источниками)

- **Корень full = `stale_rect_of_layer` по пулу при пустом пуле.** Механизм в §2 LAYER-DAMAGE корректен и совпадает с E3: `pool`/`held_by_layer` не пополняются в quad-plan пути (`raster_tiles_of_layers` выходит на `draw_quad_plan`, `:2645–2657`), все 10 shown-тайлов (1024×512, 2×5) → `tile_is_unchanged=false` → union = full. E3: `stale=1080×2285 ×290` на DOM — ровно это.
- **«Dirty из Rust сейчас бесполезен»** — подтверждено E3 (290/290 full, `layer_only=0`). Это факт, не гипотеза.
- **«Dirty для скролла не нужен»** — верно и важно: при скролле меняются позиции/трансформации всех записей → per-tile hash меняется у всех → dirty=full; скролл закрыт shift-opt v3a (9–11 мс ожидаемо) / band-clip (7.9–10.3) / rv2off (9.6–10.5). **Не тратить время на dirty-скролл.**
- **P1-рецепт переиспользует E2-opt v3a** (snapshot prev store, `src=0`, save/restore клип) — это проверенный механизм (Moto: `src=0` 31/31, 0 крашей; Tecno: fix2 `shifted≥150`, скрины чистые). База надёжная.
- **6 сторов как множитель** — верно: E3 `repaint=FULL store ×64` на первом пейнте в стор, и union missed damage при ротации. Это второй независимый источник full (первый — stale), и P2 его не закрывает один.
- **Frame-state квады (caret/scrollbar/live/bg-color) меняют пиксели без content_key** — верно, и B покрывает через `with_frame_state_of_records`, A — явно. Это самый честный риск A.

### 1.2. Переоценено (главные расхождения)

1. **«B — 2–4 ч, A — +3–4 ч».** B — да (хэши уже считаются, 10–27 сравнений). A — **не +3–4 ч к B, а отдельный трек с открытым аудитом полноты сигнатур**: `content_key` семантический и не зависит от scroll → rect/matrix обязателен; image(frame_id,src,dst)/rounded/raster_payload(size,origin,opacity)/color/opacity/transform — каждое поле — отдельный класс неполноты. Реалистично A = 4–7 ч **при удачном аудите** и 1–2 дня при неудачном. В плане это подано как «+3–4 ч» — занижено.
2. **«MVP B+P1+P2 ~7–11 ч, DOM/анимация 36.5→4–8 мс».** 7–11 ч — правдоподобно для кода. **4–8 мс — нет:** это цифра band-clip'а на **rv2off** (7.1 мс) и band-clip'а на v2 (7.9–10.3). На quad-plan пути (дефолт, v2 ON) E2 намерил QUADPLAN-DRAW `draw_us 6–112 мс` — даже с partial damage сам quad-plan дороже 8 мс. **Цель «4–8 мс» достижима только на rv2off-пути или после удешевления quad-plan'а (слияние квадов / content-cache блиты), которого в плане нет.** План молча предполагает, что частичный damage ⇒ частичная стоимость кадра; E2 говорит: на G57 стоимость ∝ площади **только когда клип реально режет растр страницы** (band-clip), а quad-plan путь сам по себе 3.5× дороже replay.
3. **«P2 — 2–4 ч».** Занижено. P2 — это не «painted=damage», а: (а) `composite_frame_from_layers` при `quad_plan_covered_store` игнорирует damage_rect (`:2787`, возвращает `raster_rect()` full) — нужно провести damage через quad-plan, который сейчас его не принимает; (б) `prepare_frame`: `painted_rect != repaint_rect` → `damage_rect = viewport` + `add_damage_to_other_stores` — это **второй** источник full, независимый от stale; (в) StoreDamage при 6 сторах: частичный frame_damage в новом сторе union'ится с missed → full. Три места, не одно. Реалистично P2 = 3–5 ч + тесты на швы/ghost (а это самый дорогой класс багов, см. §5).
4. **«C — 2–4 дня»** — согласен, не трогать. Но план не говорит главного: **C не нужен для 60 fps** (rv2off уже даёт 48–69) и **не нужен для MVP dirty** (B/A дают dirty из presenting, не из layout). C — это «правильный» путь, который стоит делать только если B/A упрётся в гранулярность 1024×512 (~20% экрана min) и это будет измеримым потолком. Не раньше.
5. **«Оценка B: 2–4 ч (Rust ~80–150 LOC + тесты)».** LOC-оценка честная. Но не учтено: `sorts_planes_by_depth` → `replays_every_record_into_every_tile` → `content_hash_of_whole_list()` — **одно изменение меняет все тайлы → full даже с пулом** (LAYER-DAMAGE §2 «Крайний случай»). На tenlux это не срабатывает (не этот случай), но **на DOM-страницах с overlap/stacking это может сработать и убить B молча**. Нужен ранний замер: `QUADPLAN: tiles=false reason=ok` + `sorts_planes_by_depth` на e3-dom.html — если true, B не даст partial на DOM, и это надо узнать в первый час, а не в конце 4-го.

### 1.3. Упущено (не в плане, а важно)

1. **rv2off как предусловие, а не альтернатива.** План упоминает rv2off в §7 («не требуется dirty для скролла — shift/band/rv2off»), но не делает из этого вывод: **дефолтный quad-plan путь в 3.5× дороже replay, и никакой dirty это не лечит**. Правильный порядок: rv2off-гейт на G57 (уже проверен: Tecno 48–69 fps, Moto x500 101.8 — чуть ниже цели 104, только гейт, не глобально) → P1-клип damage_rect поверх дешёвого пути → B как dirty-источник для non-scroll. План ставит B первым — это перевёрнуто.
2. **E3-лог damage-rect'а как первый шаг (0.5 ч, не 2–4 ч).** В DIRTY-RASTER-PLAN §9 это E3 («15 мин (лог)»), в LAYER-DAMAGE его нет как отдельного шага — а это **единственный способ узнать, даёт ли `FrameDamage.rect_in_raster_device_pixels` уже сейчас частичный rect на DOM/анимации** (в E3 залогирован `frame=full`, но не залогирован сам rect по кадрам мутации vs анимации vs фон — 290 full, но не видно, **где именно** full: на мутации 2.5 с, на анимации 5–7.5 с, на вставке 8 с, на фоне 10.5 с — все 4 события дали full, и это факт против B на скролле, но **не против B на non-scroll**: на фоне 10.5 с full ожидаем, на мутации 2.5 с — если rect всё равно full, B не поможет и на DOM). План этого не различает. **Надо: залогировать rect по 4 событиям отдельно** — это решает судьбу B за 30 минут, до кода.
3. **`damage_grown_over_what_composited_effects_read` — третий источник full, не упомянут в P2.** В E3 `stale=40×2285` на части tenlux-кадров, но `frame` всё равно full — «damage дорастает» (E3 §1.1). Это отдельный grow-путь в `frame_damage_for` (`:166–260`), который P2 не перечисляет. Если grow всегда до full при любом непустом stale — P2 надо начинать отсюда, а не с `painted_rect`.
4. **Scrollbar-gutter в P1.** План говорит «scrollbar-fade (40×2285) — можно обработать тем же хуком». В E2-known-issues: «гуттер скроллбара в клип не добавлен в store-варианте (скроллбар может пропадать при shift-кадрах)». Это не «можно», это **известный визуальный баг store-варианта, который в P1 надо закрыть явно** (gutter ∪ band в клип), иначе dirty-MVP получит регрессию скроллбара на первом же прогоне Moto.
5. **`src=1` (same-store) не встретился в v3a (0/1000+), но на Tecno/в 6-стор ротации может встретиться.** План §6.6 упоминает, но не делает вывод: **если `src=1` случится в P1-блите — это COW-копия 3.4 Мп, т.е. полный кадр по цене**, и dirty-MVP должен детектить same-store и падать в full-frame явно (как v3a делает для `sz=0`), а не молча блитить COW.
6. **Нет критерия «partial damage НЕ сработал → full-frame fallback» в терминах пикселей.** В E2 приёмка: `held==after mean_abs ≤0.1` (эталон 0.093). Для dirty-MVP нужен такой же пиксель-критерий: **prev-клип vs после-клип diff ≤ порога на 10-мин прогоне**, иначе ghost не поймать (zero-path артефакт в v3a пойман только скрином 1/16 — логом не ловился). План меряет `damage %` и `painted==damage`, но не пиксель-д iff prev/after — а это единственный способ поймать stale-band ghost, который лог не показывает.
7. **120 fps вообще не в scope MVP, и это правильно — но план не говорит почему.** 120 требует first-exposure 25–50 мс (не лечится площадью), прогрева/pipeline cache и rv2off+band (7.1 мс = ~140 fps потолок на бумаге, но tick p95 8.4–9.1 мс = ~110). Не обещать 120 до замеров (DIRTY-RASTER-PLAN §13 — там это есть, в LAYER-DAMAGE нет).

### 1.4. Что не сказано, но должно быть в отчёте владельцу

- **«4–8 мс на G57» — это не «B даст», это «P1 на rv2off-пути даст».** B без P1 = 0 мс выигрыша (stale станет частичным, painted останется full). P1 без rv2off = клип режет растр, но quad-plan всё равно 6–112 мс draw. **Миллисекунды даёт только связка rv2off + P1 (+ band для скролла). B даёт гранулярность для DOM/анимаций, не скорость.**
- Сроки в плане **суммируют код, но не эксперименты**: E0 (v3f layout fix, уже у msaa), E2 (clip-полоса, 15–30 мин), E3 (damage-лог, 15 мин), E4 (цена draw на G57, 20–30 мин), E5 (история-блиты, 20–30 мин) — **в LAYER-DAMAGE их нет вообще**. Первые 2–4 часа фактов могут отменить половину кода (DIRTY-RASTER-PLAN §8 — там это есть). План MVP без E-шагов = план без страховки.

---

## 2. Как быстрее всего получить partial damage для DOM/анимаций (B vs A vs гибрид)

### 2.1. Сравнение

| Критерий | B (tile-hash diff) | A (quad-plan bbox diff) | Гибрид B+A (stale по hash, damage по bbox) |
|---|---|---|---|
| Источник dirty | `content_hash` shown-тайлов vs прошлый кадр (HashMap в ContextPresenting) | diff `plan.quads` vs сигнатуры прошлого кадра (content_key+rect/matrix+kind+frame-state) | B для «какие тайлы», A для «какой rect внутри тайла» |
| Гранулярность | 1024×512 → min ~20% экрана; 512×256 (MVP-2) → ~9% | bbox изменённого абзаца (единицы %) | bbox внутри тайла |
| Стоимость | 10–27 сравнений, хэши уже считаются (дешево) | ~300 квадов, десятки µs CPU (QUADPLAN-REPLAY us_avg 31–52) | B + A только на изменившихся тайлах |
| Главный риск | `sorts_planes_by_depth` → full даже с пулом; frame-state квады (B покрывает `with_frame_state_of_records` — **надо проверить, что hash реально включает frame-state, а не только content**) | неполнота сигнатур: content_key не зависит от scroll → rect/matrix обязателен; caret/scrollbar/live/bg-color меняют пиксели без content_key → frame-state hash или always-dirty; rejected-раны (fill-rounded-ring 18–22 + scrollbar) | риски обоих, но A применяется редко |
| Когда не сработает | overlap/stacking → `content_hash_of_whole_list()` → все тайлы меняются разом (нужно мерить на e3-dom в первый час) | если frame-state квады не помечены — ghost (пиксели изменились, damage пуст) | то же, реже |
| Срок (реалистично) | 2–4 ч код + 1 ч замер B-на-DOM | 4–7 ч при удачном аудите, 1–2 дня при неудачном | B + 1–2 ч поверх |
| Даёт миллисекунды? | **Нет** (только dirty-сигнал) | **Нет** (только dirty-сигнал точнее) | **Нет** — миллисекунды даёт P1 |

**Вывод:** быстрее всего — **B в минимальном виде (только `stale` по hash-diff, без пула) + P1 (клип damage_rect на канвасе стора) поверх rv2off-пути**. A не делать до замера B: если B на e3-dom даёт `stale=1–2 тайла` на мутации 2.5 с и анимации 5–7.5 с — A не нужен вовсе (гранулярность 20% экрана для DOM-мутации достаточна, bbox не окупает аудит сигнатур). A нужен только если (а) B даёт full из-за `sorts_planes_by_depth`, или (б) замер покажет, что 20% экрана — измеримый потолок на G57 (а это не факт: 20% от 36.5 мс = 7.3 мс — уже в цели 4–8).

### 2.2. Риски B поимённо (и как ловить)

1. **content_hash не включает frame-state** — caret/scrollbar/live/bg-color анимация меняют пиксели при том же hash → `tile_is_unchanged=true` → **ghost (не дорисовано)**. Ловить: в `stale_rect_of_layer` при `held==hash` всё равно union'ить тайл, если `with_frame_state_of_records` изменился (B это заявляет — **проверить, что hash-функция реально смешивает frame-state, а не только content_key**; в tile_keys.rs:1871/1989–2045 `content_hash_of_placed_range_near_area` + `with_frame_state_of_records` — надо **юнит-тест: два кадра, тот же content, caret сдвинулся → hash разный**). Это не «проверить в конце», это **первый тест B**.
2. **Коллизии hash** — ContentHash 64-битный, 10–27 тайлов/кадр, ~1000 кадров/прогон → вероятность коллизии на кадр ~10^-9, не риск. Риск — **неполнота hash по составу** (не коллизия): hash не учитывает transform/opacity/scroll-offset записи. Ловить: юнит-тест на transform-only изменение (анимация translate/scale) → hash тайла должен измениться. E3: `anim_none=0` на 288/290 — анимационный путь активен, **но full из-за пустого пула, не из-за hash** — значит, hash-анимацию никто не проверял. Это дыра.
3. **`sorts_planes_by_depth` → `content_hash_of_whole_list()`** — одно изменение меняет все тайлы → full. Ловить: `QUADPLAN: tiles=false reason=ok` + флаг `sorts_planes_by_depth` в diag на e3-dom. Если true на DOM-странице — B мёртв для DOM, сразу A/гибрид или C. **Узнать в первый час.**
4. **6 сторов / StoreDamage** — даже честный partial frame_damage в новом сторе union'ится с missed → full (E3: 64/265 FULL store). B этого не трогает. Ловить: P2-часть (см. §3), не B.
5. **Damage coordinate spaces** — `rect_in_raster_device_pixels` vs physical px стора vs logical×scale (v3f-баг: TargetState может быть в логических координатах, клип в физических — уроки v3c–v3f). Ловить: клип damage_rect в тех же physical px стора, что и band в E2 (+2 px запас), юнит-тест на scale 0.5/0.67/1.0.
6. **Partial repaint + stale** — `painted_rect != repaint_rect` в `prepare_frame` → `damage_rect = viewport` + `add_damage_to_other_stores`. Это **второй** источник full, независимый от B. Ловить: P2 должен выставлять `painted_rect = damage_rect` при partial клипе и **не звать** `add_damage_to_other_stores` в dirty-режиме (или сбрасывать missed на full-кадрах).
7. **Fallback full** — при смене структуры плана / rejected / frame-state / sort-by-depth / scale-контекста → full. Правильно. Но: **fallback должен быть явным и логируемым** (как v3a `fallback=120 delta=−404`), иначе dirty-MVP «молча» рисует full и выигрыш исчезает незаметно. Ловить: счётчик `dirty_fallback_reason` в diag (по классу причины), порог: >5% кадров в fallback на tenlux-скролле → no-go.

### 2.3. Гибрид B+A — когда

Только если (а) B даёт full из-за `sorts_planes_by_depth` на DOM, или (б) замер G57 покажет, что 20% экрана (1 тайл 1024×512) — это >8 мс и bbox реально режет. Не делать «на всякий случай»: аудит сигнатур A — самый дорогой кусок (4–7 ч) с самой низкой вероятностью окупиться, потому что **миллисекунды всё равно даёт P1, а не точность dirty**.

### 2.4. Чего не делать

- **Не делать C (layout dirty) в этом цикле.** 2–4 дня, не нужен для 60 (rv2off), не нужен для MVP dirty (B/A дают dirty из presenting).
- **Не делать H1/гибрид CPU-текст в этом цикле.** H1 закрыт как negative для 30 мс (97% hits в content-cache, 1.22 мс/тайл на Moto — не быстрее GPU на мелких ранах). E-hybrid (0.5–1 ч) — только если владелец хочет, не блокер.
- **Не делать tile-pool MVP-2 до появления частичного damage.** E3: «tile pool без dirty не даёт выигрыша» (вывод DIRTY-MOTO-CHECKLIST #5). Скелетон `/root/lb-mvp2` @`5e0080ff892` уже есть — оставить, не интегрировать.

---

## 3. Ревью плана MVP B+P1+P2 (точки изменений, порядок, go/no-go, что мерить)

### 3.1. Точки изменений (по файлам, с приоритетом)

| # | Файл/место | Что | Почему здесь | Риск |
|---|---|---|---|---|
| **0** | `presenting/damage.rs:166–260` `frame_damage_for` | **Сначала замер (E3-лог), потом код**: залогировать `rect_in_raster_device_pixels` по 4 событиям e3-dom (мутация 2.5 с / анимация 5–7.5 с / вставка 8 с / фон 10.5 с) + tenlux-скролл | Решает судьбу B: если rect уже частичный на мутации — B не нужен, P1 хватает; если full на всех 4 — B нужен, но только для non-scroll | 0.5 ч, без кода |
| **1** | `presenting/tiles.rs:372–416` `stale_rect_of_layer` | B: сравнение `content_hash` shown-тайлов с **прошлым кадром** (HashMap в ContextPresenting), не с пулом; `stale = union(part_of_cell_needed)` изменившихся/новых/пропавших ∪ старые места held | Хэши уже считаются; 10–27 сравнений | frame-state в hash (тест №1), `sorts_planes_by_depth` (замер в 0) |
| **2** | `CompositorState.cpp:1189` `begin_painting` (Page, самый внешний пейнт, AHB-стор) | P1: **клип damage_rect на канвасе стора до SkiaPainter** (как E2 band-clip, обобщённый с «полоса» на «damage_rect»): `save(); resetMatrix(); drawImage(prev_source,0,−shiftPx,kSrc,nearest)` только если scroll-shift; `clipRect(damage ∪ gutter)`; painter; `restoreToCount` в `end_painting` | E2 доказал: клип на канвасе стора режет gpuWait 36.5→8–10 мс. Это **единственный кусок, дающий миллисекунды** | клип в physical px стора (v3f-урок), save/restore (ghost 5b-3), `src=1` same-store → явный full-fallback |
| **3** | `presenting/mod.rs:1388–1408` `prepare_frame` + `composite_frame_from_layers` (`layers.rs:2787`) | P2: при partial клипе `painted_rect = damage_rect` (не `raster_rect()`), `first_quad_covers_store=false`, **не звать** `add_damage_to_other_stores` в dirty-режиме; `damage_grown_over_what_composited_effects_read` — к partial (grow не должен дорастать до full при непустом, но ограниченном stale) | Второй источник full (E3: `painted=1080×2285 ×290` при `stale=40×2285` на части кадров — «damage дорастает») | grow-путь не в P2-списке плана — добавить явно |
| **4** | `StoreDamage::take` (`damage.rs:55–90`) | dirty-режим: `missed[bitmap]` не копить на partial-кадрах; full-кадры сбрасывают missed; новый стор → `repaint_rect = store_rect` **только при full-кадре** | 6 сторов: частичный frame_damage при ротации union'ится в full (E3: 64/265 FULL store) | на 6 сторах partial держится только пока все пропущенные damage — тот же rect; иначе full |
| **5** | `draw_quad_plan` (`layers.rs:2645–2657`) | провести damage_rect через quad-plan (сейчас `quad_plan_covered_store` → `return self.raster_rect()`, damage не принимается) | Пока quad-plan не принимает damage, P2 #3 не сработает на v2-пути | **на rv2off-пути этого нет** (старый replay принимает repaint_rect, `layers.rs:2883` `raster_state.clipped(damaged_rect)` уже есть) — ещё одна причина делать P1 поверх rv2off |
| **6** | diag-флаги | `dirty-tiles.flag`/`dirty-quad.flag` OFF default (как `scroll-shift.flag`), счётчик `dirty_fallback_reason` по классам, `damage_rect`/`painted_rect`/`repaint_rect` в лог по кадрам | Без лога fallback молча съест выигрыш (zero-path урок: артефакт пойман скрином 1/16, не логом) | — |

### 3.2. Порядок (исправленный)

1. **E3-лог (0.5 ч, без кода)** — rect по 4 событиям + `sorts_planes_by_depth` на e3-dom. Решает: B нужен? A нужен? (см. §2)
2. **rv2off-гейт на G57 (0.5 ч, флаг уже есть)** — Tecno: 48–69 fps уже измерено (E2); Moto: x500 101.8 (−2.9%, чуть ниже цели 104 — только гейт, не глобально). **Это базовый путь для P1**, не «альтернатива».
3. **P1 (2–3 ч)** — обобщённый E2-клип на damage_rect (без shift для DOM: `delta=0` → клип damage без сдвига, блит prev только при scroll-shift). Скролл — band (E2), не dirty.
4. **B (2–4 ч)** — только если E3-лог показал full rect на DOM-мутации/анимации. Не раньше.
5. **P2 (3–5 ч)** — только после того как P1 даёт partial `painted` на Moto (иначе P2 чинит то, что не сломано).
6. **A — не в этом цикле** (до замера B/§2.2).

### 3.3. Критерии go/no-go (поэтапно)

**E3-лог (до кода):**
- go: rect на мутации 2.5 с **или** анимации 5–7.5 с **частичный** (не 1080×2285) → B не нужен, P1 достаточно; rect full на всех 4 → B нужен.
- no-go для B: `sorts_planes_by_depth=true` на e3-dom → B не даст partial, сразу A/гибрид или C (не делать в этом цикле).

**P1 (Moto, 1 ч после кода):**
- go: `painted_rect == damage_rect` (не 1080×2285) на DOM-мутации; `damage %` 1–10% вместо 100%; 0 крашей; скрины до/после `mean_abs ≤0.1` (эталон 0.093) на 10-мин прогоне — **пиксель-критерий, не только лог**.
- no-go: `painted` всё равно full (значит quad-plan путь не провёл damage — #5, переходить на rv2off-путь для P1); ghost на скрине (stale-band — как zero-path v3a, ловить скрином 1/16, не логом).

**B (Moto, после P1):**
- go: на e3-dom мутации `stale` = 1–2 тайла (не 10), `frame` частичный; на анимации — тайлы с анимируемыми записями; на скролле — **full** (это ожидаемо, не no-go).
- no-go: `stale` full на мутации при `sorts_planes_by_depth=false` → hash не включает frame-state/transform (тест №1 провален) — чинить hash, не A.

**P2 (Moto/Tecno, после P1+B):**
- go: `repaint_rect` не растёт до full при 6 сторах на 10-мин прогоне (лог `missed` не копится); `painted==damage` стабильно; Tecno gpuWait p50 ≤8–10 мс на rv2off+P1 (не 36.5).
- no-go: `missed` union всё равно full → StoreDamage не чинится в рамках 3–5 ч → dirty-MVP остаётся «partial stale, full repaint» — **не выпускать**, это хуже базы (частичный растр + полный блит = 2 работы).

### 3.4. Что мерить на Moto / Tecno (конкретно)

**Moto (контроль регрессий, не цель — G76 не GPU-bound, x500 ≥104, scroll 8.3):**
- `E3-DAM frame` на e3-dom: по 4 событиям отдельно (мутация/анимация/вставка/фон) — rect размер, не только full/partial.
- `E3-REPAINT`: `repaint`/`painted`/`store` — `painted==damage` после P1; `missed` не копится после P2.
- `FRAME-COST(compositor)` p50/p95 — flat OFF/ON (Moto не показательна для скорости, только для регрессий).
- Скрины: midfling/after/drag/rev (как v3a), **пиксель-дiff prev/after `mean_abs ≤0.1`** — единственный способ поймать stale-band ghost.
- x500 ≥104, scroll_probe medians 8.33–8.46 (как rv2off), 0 крашей/ANR, 10-мин meminfo ±0.

**Tecno (G57, скорость — только следующее окно владельца):**
- `FRAME-COST(gpu-sync) gpuWait p50/p95`, `FRAME-COST(compositor)`, `DVFS-DIAG tick p95`, `LBSwap fps` (3 свайпа, как E2).
- **rv2off + P1-клип damage_rect** (не quad-plan): цель gpuWait ≤8–10 мс, LBSwap ≥60 (rv2off уже 48–69; band-clip 56–72).
- `QUADPLAN-DRAW draw_us` / `QUADPLAN-SPLIT glyph_us` / `QUADPLAN-REPLAY runs/us_avg` — **до и после P1**: если draw_us остаётся 6–112 мс при partial damage — quad-plan путь не режется клипом (проверить, что клип на канвасе стора, не на swapchain — урок 5b-3/SCROLL-SHIFT-MVP §2.3).
- `STORE-SHIFT: shifted/fallback band=% rust=` (как v3a) + новый `dirty_fallback_reason` — порог fallback >5% на tenlux → no-go.
- Скрины: tenlux после остановки + midfling (как v3a-zero freq: 8 флингов, 16 midfling-скринов — артефакт 1/16 ловится только так).
- E4 на G57: 1 full vs 30 tiles vs 10 bands той же площади (на Moto: tiles10 944 µs vs full1 1496 — area-bound; на G57 подтвердить, что 30 drawImageRect не дороже 1 full при той же площади).

### 3.5. Какие A/B дадут максимум (приоритет)

| A/B | Ожидание | Ценность |
|---|---|---|
| **1. rv2off + P1-клип damage_rect (DOM/анимация)** | gpuWait 36.5 → ~8–10 мс (E2: клип режет растр; replay путь 10 мс) | **максимум** — единственный путь к 60 fps без B/A |
| **2. rv2off + band-clip (скролл)** | 7.1 мс / 57–90 fps (уже измерено E2) | уже есть, не делать заново |
| **3. B (hash-diff) на rv2off+P1** | `stale` 1–2 тайла на DOM-мутации | даёт dirty для non-scroll, **не миллисекунды** |
| **4. A (bbox)** | гранулярность единицы % | только если 20% экрана (1 тайл) — измеримый потолок на G57 (не факт) |
| **5. P2 (StoreDamage)** | `repaint` не растёт до full | **обязателен до выпуска** (иначе partial stale + full repaint = 2 работы), но не даёт сам по себе скорости |
| **6. rv2off глобально vs G57-гейт** | Moto x500 101.8 (−2.9%) | **только гейт** (как present-mode vc48), не глобально — уже решено в E2 |

---

## 4. Что после MVP (tiles/dirty для скролла, overlay-lane, гранулярность, 120fps)

### 4.1. Tiles/dirty для скролла — не нужен. Подтверждаю.

При скролле меняются позиции/трансформации **всех** записей → per-tile hash меняется у **всех** тайлов → dirty=full по построению (LAYER-DAMAGE §3D, E3: 217/251 full). Скролл закрыт:
- **band-clip E2** (7.9–10.3 мс, 56–72 fps) — клип полосы на канвасе стора, проверен;
- **rv2off** (9.6–10.5 мс, 48–69 fps) — replay путь дешевле quad-plan'а, проверен;
- **rv2off+band** (7.1 мс, 57–90 fps) — лучшая цифра, проверена;
- **shift-opt v3a-nozero** (ожидаемо 9–11 мс, Tecno-замер не состоялся) — механизм валиден, но **не конкурент rv2off** (полный копир истории + полный блит в fix2 давали 12.9 мс; v3a убрал копир — ожидание 9–11, на грани).

**Dirty для скролла не даёт ничего** — не строить на нём MVP-1 (DIRTY-RASTER-PLAN §6: «если scroll damage = full viewport — dirty-фаза не для скролла»). После MVP: скролл = band/rv2off, dirty = только non-scroll (DOM/стили/анимации).

### 4.2. Overlay-lane (fixed/sticky/анимации/WebGL/video)

- **MVP-0: консервативный fallback** — если в кадре sticky (`actual_sticky` уже есть) / fixed / активные анимации / WebGL / video → full-frame. Для tenlux (fixed/sticky=0, без WebGL/video в скролле) путь ON; x500 (WebGL 500 инстансов) — fallback/без изменений (не ломать).
- **MVP-2+: детект из Rust** — `visual_context`: `SpatialData::Sticky`, `RasterSpaceAnchorKind::Viewport`/`space_is_a_viewport_anchored_plane` (`layers.rs:692`), активные `visual_animations`, `canvas_ids`/`video_sink_handles` из `display_list.summary()`; overlay-контент — второй проход в экранных координатах (как `paint_overlays`/`PaintingResources::Overlays` уже для скроллбара/каретки).
- **Риск:** полный overlay-проход поверх = второй full-frame растр, если volatile-контента много → тогда fallback full-frame (как сейчас). Дёшево только если overlay локальны (шапка/скроллбар).
- **Порядок:** не делать до MVP-1. После — только если на странице с fixed/sticky P1-клип даёт артефакты (fallback уже есть, это не блокер).

### 4.3. Слойная гранулярность (512×256 vs 1024×512)

- **1024×512 (upstream `TILE_WIDTH/HEIGHT`)** — min ~20% экрана (1 тайл из 10 на 1080×2285). Для DOM-мутации это **достаточно** (20% от 36.5 мс ≈ 7.3 мс — в цели 4–8). Не менять до замера.
- **512×256 (MVP-2, DIRTY-RASTER-PLAN §4)** — min ~9% (3×10 ≈ 30 видимых тайлов при 1080×2436). Цена: 30 drawImageRect/кадр — **E4 на G57 не мерился** (Moto: tiles30 1556 µs ≈ full1 1496 при той же площади — area-bound, но 30 draw-вызовов на G57 могут быть draw-bound). **Сначала E4 (20–30 мин), потом выбор размера.** Не менять `TILE_*` в коде до E4 — влияет на tile-path/rv2off.
- **256×256** — ~75 тайлов, dirty-гранулярность лучше, но сборка дороже; только если 512×256 не даёт ≤8 мс на G57.
- **Правило:** размер тайла решает замер (E4: 1 full vs 30 tiles vs 10 bands той же площади на G57), не план. В плане это есть (DIRTY-RASTER-PLAN §4/§9 E4), в LAYER-DAMAGE — нет.

### 4.4. 120 fps

- **Не обещать.** 120 требует: rv2off+band (7.1 мс = ~140 fps потолок на бумаге, но tick p95 8.4–9.1 мс = ~110), first-exposure 25–50 мс (не лечится площадью — нужен прогрев/pipeline cache, 5B3-LOAD §A), 0.5 scale (v3f layout fix — блокер, у msaa).
- После MVP: steady ~90–120 на tenlux **возможно** (DIRTY-RASTER-PLAN §13), но «120» — только после замеров Tecno, не в этом цикле.
- **120 не требует dirty** — dirty для non-scroll, 120 для скролла = band/rv2off/scale. Не путать.

---

## 5. Подводные камни частичного damage (что ломает чаще всего, как ловить)

| # | Камень | Как ломает | Как ловить (конкретно) |
|---|---|---|---|
| 1 | **Ghost/stale (недорисованный prev-клип)** | `clipRect` не снят после пейнта (save/restore забыт — 5b-3 ghost уже ловили), или блит prev-контента в стор с неверным offset → повторяющиеся полосы (zero-path v3a: `moto-freq-up2-a.png` 1/16, mean 18.8/std 36.3) | **пиксель-дiff prev/after `mean_abs ≤0.1`** на 10-мин прогоне (эталон 0.093); freq-прогон 8 флингов × 16 midfling-скринов (артефакт 1/16 логом не ловится); `restoreToCount` в `end_painting` сразу после `adopt_own(painter)` — как v3a fix |
| 2 | **Seams (швы на границах тайлов/полос)** | субпиксельный остаток `m_residual_um` не перенесён; клип damage на 1 px уже границы блита; `kLinear` на граничных тайлах не применён (+1–2 px запас, как E2 band +2 px) | скрин на 10-мин прогоне с зумом на границах damage; юнит-тест: damage_rect на 1 px уже/шире тайла → шов/нет; E2: `+2 px запас` — перенести в P1 |
| 3 | **Scrollbar-gutter** | гуттер не в клипе store-варианта → скроллбар пропадает при shift-кадрах (E2-known-issue); 40×2285@1040,0 — единственный partial в E3, и тот overlay | gutter ∪ damage в клип P1 (из `s_sb_x_um`/`s_sb_opacity_milli`, как прототип); скрин: drag/rev — скроллбар на месте (v3a: 0 крашей, скроллбар присутствует — проверить на P1) |
| 4 | **Animations (transform/цвет/opacity)** | transform: `damage_of_layers_moved_by_animated_transforms` (old∪new bbox) — если None → full (E3: `anim_none=0` 288/290 — путь активен, не причина full, но **None → full** в коде есть); цвет/opacity: frame-state квады меняют пиксели без content_key → B: hash должен включать frame-state, A: always-dirty | юнит-тест: два кадра, тот же content, caret сдвинулся / bg-color анимация → hash разный (B) / damage не пуст (A); E3: залогировать `anim_none` + rect по кадрам анимации 5–7.5 с отдельно |
| 5 | **WebGL/video/canvas** | volatile-контент в сдвигаемой истории/тайлах → артефакты (не сдвигается с контентом) | MVP-0 fallback: `canvas_ids`/`video_sink_handles` из `display_list.summary()` → full-frame (не в P1); x500 (WebGL 500 инстансов) — контроль, не ломать; overlay-lane — после MVP |
| 6 | **Memory (6 сторов + history + tile pool)** | StoreDamage union при ротации → partial раздувается в full (E3: 64/265 FULL store); history 13.8 МБ full / 3.5 МБ 0.5 + pool 6–8 МБ → бюджет ≤30 МБ/слой, но **на 6 сторах partial держится только пока все пропущенные damage — тот же rect** | P2: `missed` не копить в dirty-режиме, full-кадры сбрасывают; 10-мин meminfo ±0 (E2-критерий); `onTrimMemory` → сброс пула/generation++ |
| 7 | **Damage coordinate spaces** | `rect_in_raster_device_pixels` vs physical px стора vs logical×scale (v3f-баг: TargetState в логических, клип в физических — битая вёрстка на Tecno 0.5) | клип damage в physical px стора (как E2 band +2 px), юнит-тест scale 0.5/0.67/1.0; E0 (v3f layout fix) — блокер для scaled-стора, не для full-res P1 |
| 8 | **Partial repaint + stale (grow)** | `painted_rect != repaint_rect` в `prepare_frame` → `damage_rect = viewport` + `add_damage_to_other_stores` (E3: `painted=1080×2285 ×290` при `stale=40×2285` на части — «damage дорастает») | P2 #3/#4: `painted=damage` при partial, `add_damage_to_other_stores` не звать в dirty-режиме; grow не должен дорастать до full при ограниченном stale |
| 9 | **`src=1` same-store COW** | блит prev в тот же стор → COW-копия 3.4 Мп (полный кадр по цене), не dirty | v3a: 0/1000+ same-store — но на Tecno/6-стор ротации может встретиться; **детектить same-store → явный full-fallback** (как `sz=0` в v3a), не молча блитить |
| 10 | **First frame / навигация / resize / context switch** | нет prev / размер изменился / `context_id` сменился → full (правильно), но **fallback должен быть логируемым** | `dirty_fallback_reason` счётчик по классам (init/sz/context/delta=0/sticky/rejected/frame-state); порог >5% на tenlux → no-go; `sz=0`-транзиент в E3-логах уже видели (fallback, не краш) |
| 11 | **`sorts_planes_by_depth` → full даже с пулом** | `one_layer_list_cannot_tell_which_records_show_in_tile` → `replays_every_record_into_every_tile` → `content_hash_of_whole_list()` → любое изменение меняет все тайлы | замер в E3-логе на e3-dom (первый час); если true — B мёртв для DOM, не делать |
| 12 | **Quad-plan сам по себе 3.5× дороже replay** | даже идеальный partial damage упрётся в QUADPLAN-DRAW draw_us 6–112 мс (E2) | **P1 поверх rv2off-пути**, не quad-plan; на quad-plan пути — сначала удешевление (слияние квадов / content-cache блиты), не dirty |

**Общее правило ловли:** лог ловит full/partial и fallback-причины, **но не ловит ghost** (zero-path v3a: 1/16 скрин, лог чистый). Поэтому приёмка dirty-MVP = пиксель-дiff prev/after (mean_abs ≤0.1) + freq-скрины (8×16) + 10-мин meminfo, не только `E3-DAM` счётчики.

---

## 6. Рекомендация одной строкой + приоритеты

**Рекомендация:** не начинать с B — сначала 30-минутный E3-лог damage-rect'а по 4 событиям e3-dom (решает, нужен ли B вообще), затем P1 (обобщённый E2-клип damage_rect на канвасе page-стора, 2–3 ч) **поверх rv2off-пути на G57-гейте** (48–69 fps уже есть, 7.1 мс с band), B — только как dirty-источник для non-scroll если E3 покажет full rect, A — не делать до замера B, C — не делать в этом цикле; скролл = band/rv2off (dirty для скролла не нужен), 120 — не обещать до Tecno-замеров.

### Приоритеты на 1 день (сегодня, до следующего окна Tecno)
1. **E3-лог (0.5 ч, без кода):** `FrameDamage.rect_in_raster_device_pixels` + `repaint_rect` + `stale` + `painted` по 4 событиям e3-dom отдельно (мутация 2.5 с / анимация 5–7.5 с / вставка 8 с / фон 10.5 с) + `sorts_planes_by_depth` на e3-dom. **Решает: B нужен? A нужен? rv2off+P1 достаточно?**
2. **rv2off-гейт на G57 (0.5 ч, флаг уже есть):** зафиксировать как базовый путь для P1 (Tecno 48–69 fps уже измерено; Moto x500 101.8 — только гейт, не глобально).
3. **P1-клип damage_rect (2–3 ч):** обобщить E2 band-clip с «полоса» на «damage_rect» (без shift для DOM: `delta=0` → клип damage, блит prev только при scroll-shift); gutter ∪ damage; save/restore; `src=1` → явный full-fallback; `dirty_fallback_reason` счётчик. Флаг `dirty-quad.flag` OFF default.
4. **Тест №1 B (в первый час, до кода B):** юнит-тест hash: два кадра, тот же content, caret сдвинулся / bg-color анимация / transform-only → hash тайла **должен** измениться. Если нет — B не трогать (frame-state не в hash).

### Приоритеты на 3 дня (после E3-лога, до Tecno-окна)
5. **B (2–4 ч, только если E3 показал full rect на DOM):** `stale_rect_of_layer` по hash-diff vs прошлый кадр (HashMap в ContextPresenting), не пул; `stale = union(part_of_cell_needed)` изменившихся/новых/пропавших ∪ старые места held; флаг `dirty-tiles.flag` OFF. **Не интегрировать tile-pool MVP-2** (скелетон `/root/lb-mvp2` @`5e0080ff892` — оставить).
6. **P2 (3–5 ч, только после P1-partial на Moto):** `painted_rect = damage_rect` при partial клипе (#5: провести damage через quad-plan **или** rv2off-путь — `raster_state.clipped(damaged_rect)` уже есть `layers.rs:2883`); `add_damage_to_other_stores` не звать в dirty-режиме; `missed` не копить на partial, full-кадры сбрасывают; grow не дорастает до full при ограниченном stale.
7. **Приёмка на Moto (1 ч):** `painted==damage`; пиксель-дiff prev/after mean_abs ≤0.1 на 10-мин; freq-скрины 8×16 midfling (ghost 1/16); `dirty_fallback_reason` <5%; x500 ≥104, scroll 8.3, 0 крашей/ANR, meminfo ±0.

### Приоритеты на 5–7 дней (Tecno-окно владельца, только после Moto-приёмки)
8. **Tecno-замер rv2off+P1 (главное):** gpuWait p50 ≤8–10 мс, LBSwap ≥60 (3 свайпа, как E2); `QUADPLAN-DRAW draw_us` до/после — если 6–112 мс остаётся, P1 на quad-plan не режет → rv2off-путь для P1 обязателен.
9. **E4 на G57 (20–30 мин):** 1 full vs 30 tiles (512×256) vs 10 bands той же площади → решает размер тайла (1024×512 vs 512×256 vs 256×256). Не менять `TILE_*` до E4.
10. **E5 (20–30 мин):** 2 блита истории vs self-snapshot vs 2-стора ping-pong → как делать shift дёшево (v3a убрал копир, блит остался — 9–11 мс на грани).
11. **Overlay-lane MVP-0 (1–2 дня, только если P1 даёт артефакты на fixed/sticky):** fallback full-frame при sticky/fixed/анимация/WebGL/video (детект из Rust `visual_context`/`display_list.summary()`); x500 — контроль.
12. **Не делать в этом цикле:** C (layout dirty, 2–4 дня — не нужен для 60), A (bbox — до замера B), H1/гибрид CPU-текст (закрыт negative; E-hybrid 0.5–1 ч — только если владелец хочет, не блокер), tile-pool MVP-2 интеграция (до появления частичного damage), 120 fps-обещания (до Tecno-замеров + v3f fix + прогрев), ASurface-трек (не в MVP).

### Что НЕ делать (явно)
- Не мерить скорость на Moto (G76 не GPU-bound — x500/scroll только контроль регрессий).
- Не включать `shift-zero.flag` (сломан, воспроизведён 1/16 — v3a default OFF).
- Не включать dirty-флаги глобально (только G57-гейт, как present-mode vc48 / rv2off).
- Не трогать WebContent/layout/paint для MVP (C — не в этом цикле).
- Не обещать 4–8 мс на quad-plan пути — это цифра rv2off+band (7.1 мс), не dirty.

---

## 7. Гипотезы (помечены)

- **H1 (сильная, проверить в E3-логе за 0.5 ч):** на e3-dom мутации 2.5 с `FrameDamage.rect` уже частичный (не 1080×2285) — тогда B не нужен, P1 достаточно. *Против:* E3 залогировал 290/290 full, но не по событиям — фон 10.5 с full ожидаем, мутация 2.5 с не отделена. **Факт против B на скролле, не факт против B на non-scroll.**
- **H2 (сильная):** `sorts_planes_by_depth=false` на e3-dom (на tenlux не этот случай) — если true, B мёртв для DOM. *Проверка:* первый час.
- **H3 (средняя):** content_hash не включает frame-state (caret/bg-color анимация) → ghost на B без теста №1. *Проверка:* юнит-тест в первый час.
- **H4 (средняя):** P1-клип на quad-plan пути не режет QUADPLAN-DRAW draw_us (6–112 мс остаётся) — потому что `quad_plan_covered_store` возвращает `raster_rect()` full до клипа. *Проверка:* Tecno-замер P1 на rv2off-пути vs quad-plan пути (A/B #1).
- **H5 (средняя):** `damage_grown_over_what_composited_effects_read` дорастает до full при любом непустом stale (E3: `stale=40×2285`, `frame=full`) — третий источник full, не в P2-списке плана. *Проверка:* P2 #3, grow к partial.
- **H6 (слабая):** 6 сторов — partial держится только пока все пропущенные damage — тот же rect; на 10-мин прогоне с разным damage это сломается. *Проверка:* P2 #4 + 10-мин meminfo/log `missed`.
- **H7 (слабая):** `src=1` same-store на Tecno/6-стор ротации встретится (0/1000+ на Moto) → COW-копия 3.4 Мп незаметно съест выигрыш. *Проверка:* детект same-store → явный full-fallback в P1.
- **H8 (слабая, к 120):** steady ~90–120 на tenlux после rv2off+band+0.5+прогрев возможно (tick p95 8.4–9.1 мс ≈ ~110 потолок), first-exposure 25–50 мс останется без прогрева. *Не обещать до замеров.*

---

## 8. Артефакты

- Отчёт: `release-058/GCH4-DAMAGE-ANALYSIS-aistudio.md` (этот файл).
- Источники: `release-058/LAYER-DAMAGE-ANALYSIS.md`, `E3-E4-RESULT.md`, `DIRTY-MOTO-CHECKLIST.md`, `DIRTY-RASTER-PLAN.md` (§3A, §4–§14), `SHIFT-OPT-RESULT.md`, `H1-HYBRID-RESULT.md`, `E2-BANDCLIP-RESULT.md`.
- Код-точки (для следующего шага, не трогались): `presenting/damage.rs:166–260` (E3-лог), `presenting/tiles.rs:372–416` (B), `CompositorState.cpp:1189`/`end_painting` (P1 клип), `presenting/mod.rs:1388–1408` + `layers.rs:2787` (P2), `damage.rs:55–90` (StoreDamage), `layers.rs:2645–2657` (quad-plan damage), `layers.rs:2883` (rv2off `raster_state.clipped(damaged_rect)` — уже есть).
- Не сделано (по задаче): никаких изменений кода/репо/устройств; Tecno-замер — только следующее окно владельца; Moto-приёмка — после кода, не в этом отчёте.