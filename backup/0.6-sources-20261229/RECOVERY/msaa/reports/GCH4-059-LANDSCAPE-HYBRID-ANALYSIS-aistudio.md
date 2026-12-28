# GCH4-059-LANDSCAPE-HYBRID-ANALYSIS-aistudio — landscape hybrid на Moto/Tecno: почему `quad_plan_for_frame=None` после поворота (rejected>24), что безопасно сделать, тесты, план 0.5.9

**Архитектор:** GigaChat 4 (AI Studio, `gch4-059-landscape-aistudio`). **Дата:** 28.12.2026. **База:** release-код 0.5.8 `3d93b1bb434` (финал) + копии `render-review-3/tile-planning/quad_plan.rs`, `tile-planning/tile_keys.rs`, `tile-planning/placement.rs`, `render-review-4/replay-rest/presenting_mod.rs` (presenting/mod.rs), `render-review-2/replay-path/SkiaPainter.*`, `render-review-3/present-layers/layers.rs`; отчёты `6B-T3-RESULT`, `LANDSCAPE-FIX-RESULT`, `6B-T3-TECNO-RESULT`, `W2B-6A-LANDSCAPE-PROPOSAL`, `GCH4-RENDER-REVIEW-6B-cloud`, `GCH4-059-ANDROID-TAILS-cloud`, `IMPROVEMENTS-058-q4`, `FINAL-RELEASE-058-RESULT`, `W2B-RESULT`, `059-QUICK-CHECKS-q4`, `DNS-AUTO-RETRY-058`. **Ничего не менял в коде/репо/устройствах.** Факты — со ссылкой на файл:строку копии/отчёта; гипотезы помечены `[гипотеза]`.

Метод-якорь: **[ФАКТ-КОД]** — прочитано дословно в этой копии (путь копии + строки); **[ФАКТ-ОТЧЁТ]** — из отчёта (имя:строки); **[ГИПОТЕЗА]** — интерпретация, проверять на Moto/Tecno 0-code логом, не подавать как факт; **[НЕ ЧИТАЛ]** — файл/кусок вне батча (не трогал).

---

## 0. Что уже установлено фактами (не гипотезы) — база для разбора

1. **Landscape fps 20→8 — не damage и не raster_scale в этом прогоне.** `QUADPLAN-EXIT … reason=no-plan scale=1.0 tr=0.0` (W2B-RESULT:22, 26) → гейт `raster_scale != 1.0 || raster_translation != 0.0` (layers.rs:2718–2722 копии) **НЕ** сработал. Причина: `quad_plan_for_frame = None` из-за `plan.rejected.len() > HYBRID_MAX_REJECTED_RUNS (=24)` в `presenting/mod.rs:1296` (и дубль :1360 для live-fallback). [ФАКТ-ОТЧЁТ W2B:26 + ФАКТ-КОД presenting_mod.rs:1291–1296/1355–1360]
2. **Порог 24 — осознанный, с измерением.** Комментарий в коде (presenting_mod.rs:1288–1290): «каждый rejected-ран реплеится ~240 мкс; на habr-ленте 70–90 таких ранов давали ~22 мс/кадр (8–11 fps)». Т.е. **поднимать порог вслепую = вернуть 8–11 fps на habr** — это уже измерено, не гипотеза. [ФАКТ-КОД]
3. **Портрет после поворота hybrid восстанавливается** (23→53→83 / 117→147→167, 6B-T3:26/35) — тот же `quad_plan_for` в портрете даёт `rejected ≤ 24`, в landscape — >24. Значит разница не в механике фильтра, а в **составе display list после поворота**: landscape layout даёт >24 rejected-ранов на кадр. [ФАКТ-ОТЧЁТ 6B-T3:22,26,31]
4. **`command_is_hard_reject` (quad_plan.rs:313–324)** — `DrawCanvas|Canvas2DDrawCanvas|DrawVideoFrame|Canvas2DDrawVideoFrame|DrawIsolatedGroup|PaintVectorImage|BackdropFilterRegion`. Эти ран-ы **не** попадают в `rejected` — они дают `Err` на уровне tree → `quad_plan_for` возвращает `None` целиком (не «>24»). [ФАКТ-КОД quad_plan.rs:313–324, 1694–1709]
5. **`DrawCompositedContext` — НЕ hard-reject**, а per-run reject (`command_reject_reason` → «draw-composited-context», quad_plan.rs:289/304–311). Комментарий прямо объясняет почему: whole-frame fallback для одного ad-iframe контекста давал ~14 fps; per-run replay — cached-surface blit. [ФАКТ-КОД]
6. **`raster_scale=0.75` на каждом флинге** (RASTER-AUTO) → гейт 2718 в этот момент тоже валит hybrid, но **в T3-прогоне landscape кадры шли `scale=1.0 tr=0.0`** → там доминирует именно rejected>24, не raster_scale. Два независимых гейта, не путать. [ФАКТ-ОТЧЁТ W2B:22/26 + 6B-T3:34]
7. **Патч `QUADPLAN-DROP` уже подготовлен** (коммит `f3d747eeeec`, ветка `feat/059-quadplan-drop`, НЕ собирался): diag-only helper `hybrid_plan_or_drop`, печатает `rejected=N max=24 accepted_quads=… reasons={…}` (BTreeMap по `RejectedRun.reason`), первые 3 дропа + каждый 30-й. В 0.5.8 строки нет. [ФАКТ-ОТЧЁТ 059-QUICK-CHECKS:88–94]
8. **0.5.8 уже опубликован** (FINAL-RELEASE-058-RESULT:1–18, `3d93b1bb434`, vc55/0.5.8). Landscape-hybrid в 0.5.8 **не вошёл** — остался known (GCH4-059:24/§1.3 п.10). 0.5.9 — копим.

---

## 1. Почему landscape даёт rejected>24 — что меняется в layout при повороте

### 1.1 Механизм дропа (точно, по коду)

`presenting/mod.rs:1291–1296` (и дубль :1355–1360 при подмене display list live-fallback'ом):

```rust
self.quad_plan_for_frame = if libcompositing_rust::renderer_v2_enabled() {
    libcompositing_rust::display_list::quad_plan::quad_plan_for(
        frame_inputs.visual_context_tree.as_ref(),
        display_list.storage(),
    )
    .filter(|plan| plan.rejected.len() <= HYBRID_MAX_REJECTED_RUNS)
} else {
    None
};
```

Два независимых пути в `None`:
- **(A)** `quad_plan_for` вернул `None` — tree-level reject (`build_quad_plan` → `Err(reason)`, quad_plan.rs:1694–1709; виден как `QUADPLAN: tiles=false reason=…` каждый 30-й кадр) — hard-reject ран-ы, clip-гейт на уровне дерева и т.п.;
- **(B)** план есть, но `rejected.len() > 24` — **per-run rejects** (не hard-reject) — именно это в landscape по W2B-RESULT:26 (`reason=no-plan` при `scale=1.0` — это (B), не (A); `quad_plan_reject_reason` для (B) вернул бы «rejected-runs», а не «ok»).

В diag 0.5.8 **причины (B) не видны вообще**: `QUADPLAN-HYBRID reasons={…}` (layers.rs:3053–3066) и `QUADPLAN-PLAN` (:2690–2700) печатаются только для **принятых** планов. Дропнутый план не печатается. → нужен `QUADPLAN-DROP` (патч уже есть, §0-7).

### 1.2 Что меняет layout при повороте (кандидаты, по убыванию вероятности)

Поворот = новый extent (2345×960 на Moto / 2328×1008 на Tecno), новый swapchain (FIFO/images=10 в landscape, LANDSCAPE-FIX-RESULT:8), **и новый display list**: CSS-раскладка пересчитывается под новую ширину/высоту — меняется число ранов, их rect'ы, clip-цепочки, effect-цепочки. Для `build_quad_plan` (quad_plan.rs:326+) важно не «поворот» как событие, а **какие ран-ы перестали быть quad-candidate**.

Кандидаты (по коду `build_quad_plan` + `classify_raster_run`, все строки — [ФАКТ-КОД]):

| # | Что в landscape меняется | Где в коде | Почему даёт rejected-ран | Сила |
|---|---|---|---|---|
| **L1** | **`run-clip-nested` / `run-clip-not-rect`** — после пересчёта раскладки под широкий extent появляются **вложенные/не-rect clip-узлы** (не root viewport clip) на ран-ах, которые в портрете были под root-clip | quad_plan.rs:362–380 (tree-уровень: `clip_node.parent.is_some()` → «run-clip-nested»; `!Rect` → «run-clip-not-rect»), счётчики `RASTER_PLAN_REJECT_RUN_CLIP_NESTED/NOT_RECT` (:891–892); слои: `layers.rs:1322` diag | Раньше tree-уровень **валил весь кадр** (комментарий :334–338 «habr: every frame was rejected here»), теперь — per-run reject. В landscape число таких ранов может перевалить 24. **Самый вероятный кандидат**: широкий layout → больше sidebars/floating-панелей → больше вложенных clip-узлов. | высокий |
| **L2** | **`effect-mask-or-dead` / `effect-blend` / `effect-filter` / `effect-backdrop`** — в landscape появляются effect-узлы с blend≠Normal / filter / backdrop / Mask / Dead, которых в портрете не было (или наоборот — исчезают Normal-цепочки) | quad_plan.rs:384–417 (effect-chain walk); diag `RASTER-CLASSIFY reasons` (:1322–1335) уже показывает `effect-mask-or-dead 6, fill-rounded-ring 9` на wiki baseline (IMPROVEMENTS-058-q4:35) | Каждый такой ран — +1 в `rejected`. `fill-rounded-ring 9` на wiki — **уже 9 из 24 бюджета** на ровном месте. | высокий |
| **L3** | **`fill-rounded-ring`** — скруглённые кольца (scrollbar/thumb/карточки) в landscape их больше (фиксированная ширина → больше rounded-rect'ов) | command_reject_reason:272 «fill-rounded-ring»; classify_raster_run не принимает FillRoundedRectRing как raster-candidate (:828–845 — только path/gradient/shadow/rect/ellipse/line) | per-run reject. На wiki их 9–22 (E2-BANDCLIP-RESULT:74/81 — `fill-rounded-ring 18–22` на прокрученной странице). → **в landscape 18–22 + ещё что-то = >24**. | высокий |
| **L4** | **`paint-scrollbar`** — скроллбар в landscape рисуется (или наоборот исчезает) | command_reject_reason:274 «paint-scrollbar»; E2: «paint-scrollbar 1» | 1 ран — не порог сам по себе, но в сумме | средний |
| **L5** | **`glyph-run-size` / `glyph-run-cap` / `glyph-run-key`** — текстовые блоки в landscape шире → больше/крупнее glyph-run'ов; cap `MAX_GLYPH_RUNS=128` / `MAX_GLYPH_PAYLOAD_BYTES=16 MiB` (quad_plan.rs:349–350) | :457–461 (size>2048), :466–470 (content_key==0), :740–748 (cap) | per-run reject; `glyph-run-size` уже виден в baseline (IMPROVEMENTS:35). Широкий текст → run >2048 px → reject | средний |
| **L6** | **`image-repeat` / `image-blend` / `image-backdrop` / `image-size`** — в landscape больше повторяющихся/паттерн-изображений (фоны, бигборды) | :580–584 (repeat.x|y → «image-repeat»), :522–531 (blend/backdrop), :535–538 (size) | per-run reject; повторяющиеся фоны — частый случай | средний |
| **L7** | **`content_key==0`** (fill-key / glyph-run-key / raster-key) — хэш коллизия/нулевой ключ | :466–470, :671–675, :714–716 | редко, но детерминированно; не landscape-специфично | низкий |
| **L8** | **`raster-size` / `raster-key` / `record-bounds` / `total-bytes`** — крупные path/gradient ран-ы (>2048 или >64 KiB payload) | :1437–1441 (MAX_RASTER_SIZE), :1527–1533 (MAX_RASTER_PAYLOAD_BYTES), classify :1399+ | per-run; в landscape крупные rect'ы чаще | низкий-средний |

**Не кандидаты (проверено кодом):**
- `DrawCompositedContext` — **не** hard-reject (§0-5), per-run. Если в landscape появляется ad-iframe/композитный контекст — это +1 rejected, **не** whole-frame None. Отличается от `DrawIsolatedGroup`/`PaintVectorImage`/`BackdropFilterRegion` — те hard-reject (quad_plan.rs:313–324) → `quad_plan_for` = None (путь A), не «>24».
- `raster_scale ≠ 1.0` — гейтен в layers.rs:2718–2722, но в T3-прогоне landscape кадры шли `scale=1.0 tr=0.0` (W2B:22) → не причина **в этом** прогоне. Второй независимый гейт.
- `sorts_planes_by_depth` — layers.rs:2676–2681, отдельный выход, не «>24».
- `window_server_shows_every_layer` / `compositor_layers.is_some` — layers.rs:2710–2715, отдельный выход.

### 1.3 3–5 конкретных причин/кандидатов с файлом:строкой (для 0-code дискриминации)

1. **`run-clip-nested` / `run-clip-not-rect`** — quad_plan.rs:364–367 / :366–367 (tree-уровень, per-run с :371–378), счётчики `RASTER_PLAN_REJECT_RUN_CLIP_NESTED` (:891), `RASTER_PLAN_REJECT_RUN_CLIP_NOT_RECT` (:892). **Проверка:** `QUADPLAN-DROP reasons` (патч f3d747eeeec) на landscape-прогоне — если в reasons есть `run-clip-nested`/`run-clip-not-rect` → L1 подтверждён.
2. **`fill-rounded-ring`** — command_reject_reason:272; уже 9–22 на wiki (E2:74/81). **Проверка:** тот же лог reasons.
3. **`effect-mask-or-dead` / `effect-blend` / `effect-filter` / `effect-backdrop`** — quad_plan.rs:388–401/405–411; baseline уже видел `effect-mask-or-dead 6` (IMPROVEMENTS:35). **Проверка:** reasons.
4. **`glyph-run-size` (>2048 px)** — quad_plan.rs:457–461; landscape-ширина → широкие текстовые блоки. **Проверка:** reasons + `QUADPLAN-PLAN raster_runs/raster_multi`.
5. **`image-repeat`** — quad_plan.rs:580–584 (repeat.x|y). **Проверка:** reasons.

**Что НЕ хватает для 100% вердикта (§5):** именно `QUADPLAN-DROP reasons` на landscape — в 0.5.8 его нет (059-QUICK-CHECKS:88–94). Всё остальное — код-факты.

---

## 2. Что можно безопасно сделать (ранжировано S/M/L)

Правило из q4:4 (IMPROVEMENTS-058-q4:4): одна оптимизация = один маленький коммит + A/B на одном устройстве/сценарии, 0 крашей; нет выигрыша/риск → «не брать». Для landscape-hybrid дискриминатор — **не «цифры fps», а «hybrid вернулся в landscape (QUADPLAN-AGG hybrid>0) + 0 крашей + портрет/wiki fast-scroll/x500 не деградировали»**.

### S (0-code / 1 строка / низкий риск, первым делом)

| # | Что | Где | Риск | Выигрыш (landscape) | Время | Дискриминатор |
|---|---|---|---|---|---|---|
| **S1** | **Включить `QUADPLAN-DROP` (патч `f3d747eeeec`) в следующую сборку** — diag-only, поведение не меняет | presenting/mod.rs +34/−6 | ноль (diag) | **не fps, а факт**: видно `rejected=N` и `reasons={…}` в landscape → закрывает §1.3 разом | 0 сборки (патч уже готов), 1 прогон Moto | `grep QUADPLAN-DROP files/diag.log` после поворота: `rejected>24` + какие reasons → L1–L5 подтверждены/опровергнуты |
| **S2** | **Лог `QUADPLAN-PLAN`/`QUADPLAN-HYBRID` для дропнутых планов тоже** (сейчас только для принятых — layers.rs:2690–2700/3053–3066 печатаются при `plan.is_some()` в draw-шаге, а дроп в prepare_frame не логируется) | layers.rs:2649+ / presenting/mod.rs:1291 | ноль (diag) | виден `accepted_quads` дропнутого плана — если `accepted_quads` большой (>100) при `rejected 25–30` → «план был хороший, дропнули зря» → S3 оправдан; если accepted маленький → план и так был плох, порог не виноват | 0 сборки (вместе с S1) | `QUADPLAN-DROP accepted_quads=…` |
| **S3** | **Адаптивный порог: `HYBRID_MAX_REJECTED_RUNS` = `max(24, accepted_quads/8)`** (или `rejected_ratio = rejected/(accepted+rejected)`, принимать при `ratio < 0.25`) — **только если S2 показал «accepted большой, rejected 25–35»** | presenting/mod.rs:417/1296/1360 | низкий (1 строка + условие) | возвращает hybrid в landscape **без** возврата 8–11 fps на habr: порог растёт только когда план реально покрывает кадр (accepted≫rejected). Комментарий :1288–1290 про 70–90 rejected = 8–11 fps **не нарушается**: там accepted был мал (план не покрывал), ratio высокий → остаётся oldpath | 1 коммит + A/B | QUADPLAN-AGG hybrid>0 в landscape + 0 крашей + wiki fast-scroll QUADPLAN-DRAW в шуме + x500 не деградировал |
| **S4** | **Не поднимать порог константой 24→30/40/60** — **не делать**. Это ровно «вернуть 8–11 fps на habr» (измерено, комментарий :1288–1290). Даже 30 на landscape с 70–90 rejected не поможет (их >30), а на habr сломает. | — | — | — | — | — |

### M (фикс причины, не порога — то, что реально лечит)

| # | Что | Где | Риск | Выигрыш | Время | Дискриминатор |
|---|---|---|---|---|---|---|
| **M1** | **Принять `fill-rounded-ring` как raster-candidate** (самый частый reject на wiki: 9–22). Кольцо — это rect+radii+widths+color, position-independent digest уже есть (raster_content_digest:1116–1128). Сейчас `command_is_raster_candidate` (:828–845) его не включает → каждый rounded-ring = +1 rejected | quad_plan.rs:828–845 (+ classify :1372+ digest уже умеет) | **средний**: cached-raster для кольца надо проверить на пиксель-эквивалент (скругления не должны «протекать» — тот же класс, что inline-clip N1). Не «1 строка» — нужен replay-путь для кольца | снимает 9–22 rejected на wiki → **в landscape почти наверняка <24** → hybrid возвращается без изменения порога | 1 коммит + A/B (пиксель-контроль статики + wiki fast-scroll) | `QUADPLAN-DROP reasons` без `fill-rounded-ring` + QUADPLAN-AGG hybrid>0 в landscape |
| **M2** | **`run-clip-nested` / `run-clip-not-rect` — не reject всего рана, а per-record clip** (как уже сделано для multi-record union-fallback: quad_plan.rs:1473–1523). Если вложенный clip — rect в run-пространстве, его можно применить как per-record clip (surface clips), не валя ран. **Только если S1 покажет `run-clip-nested` в reasons** | quad_plan.rs:362–380 → перенести в classify_raster_run | средний (тот же clip-safety класс, что N1/RASTER-CLASSIFY) | снимает L1 — главного кандидата landscape | 1 коммит + A/B | reasons без run-clip-nested + hybrid>0 |
| **M3** | **`paint-scrollbar` / `effect-mask-or-dead`** — смотреть по S1: если их 1–6, не трогать (не порог); если >10 — отдельный разбор | — | — | малый | — | — |

### L (архитектурное / не в 0.5.9)

- **L1 (не путать с run-clip-nested): «разрешить hybrid при raster_scale ≠ 1.0»** — НЕ делать в 0.5.9. План строит матрицы под identity-трансформ (quad_plan.rs:2716–2722 комментарий + 2734 `base_matrix = identity`); при scale 0.75 квады бы рисовались под неверной матрицей. Это отдельный заход с пересчётом матриц под scaled-растр — M/L, не «порог».
- **L2: не сбрасывать quad-plan при resize/новом extent** — plan cache key (quad_plan.rs:213–224) уже не зависит от viewport/DPR (B3.3 закрыт: IMPROVEMENTS-058-q4:110 — план от viewport не зависит). Т.е. «сброс при повороте» — **не** в plan-кэше; причина в **содержимом** display list (новый layout → новые ран-ы). Кэшировать «плохой» план бессмысленно. Не кандидат.
- **L3: вернуть full-res после поворота быстрее** — не про rejected>24 (это второй гейт raster_scale). Отдельный трек, не 0.5.9-приоритет.

### Ранжирование (порядок работы)

1. **S1+S2** (0 сборки, патч уже готов) → закрывает §1.3 фактами, **до любого M**.
2. **S3** (адаптивный порог) — **только если S2 показал accepted≫rejected**; иначе не трогать порог никогда.
3. **M1** (fill-rounded-ring → raster-candidate) — самый большой «снимает rejected» на wiki, но пиксель-риск → после S1.
4. **M2** (run-clip-nested → per-record) — только если S1 показал run-clip-nested в reasons.
5. **L1/L2** — не в 0.5.9.

**Чего не делать:** константа 24→30/40/60 (S4) — измеренно вернёт 8–11 fps на habr, не лечит landscape (там 70–90).

---

## 3. Тесты/гейты

### 3.1 0-code / логи (до любой сборки — на существующей 0.5.8 + gpu-diag.flag НЕ выйдет: строки `QUADPLAN-DROP` в 0.5.8 нет)

- **S1-сборка** (следующий кандидат, патч `f3d747eeeec` уже в `feat/059-quadplan-drop`): `gpu-diag.flag` → поворот `user_rotation 1` (Moto 2345×960 / Tecno 2328×1008) → 2 флинга → `files/diag.log` → `grep -E "QUADPLAN-DROP|QUADPLAN-AGG|QUADPLAN-PLAN|RASTER-CLASSIFY"`.
  - **Критерий:** `QUADPLAN-DROP: n=… rejected=N max=24 accepted_quads=A reasons={…}`. Если `N>24` и в reasons `fill-rounded-ring` ≥9 / `run-clip-nested` ≥5 / `effect-mask-or-dead` ≥6 → §1.3 закрыт фактами.
  - **Портрет-контроль:** тот же прогон в портрете — `QUADPLAN-DROP` не должен печататься (или `rejected≤24`) → подтверждает «landscape layout даёт >24, портрет — нет».
- **T3-каденция** (из GCH4-059 §5.1 п.3, не отменяется): `request_vsync is_some/refresh_rate` + `set_maximum_display_refresh_rate` + `has_tick` вокруг поворота — дискриминатор R1 (не landscape-hybrid, но нужен для §4 go/no-go: не спутать «прогрев» с «hybrid вернулся»).
- **T4 tile_keys** (GCH4-059 §5.1 п.4): `DIAG TILE-NEW/REUSE/KEY-DELTA` на флинге — не landscape-специфично, но гейт для N13 (stale tile) — не в этом треке.

### 3.2 1 тест-сборка (после S1)

- **Moto** (120 Гц, vc55): wiki fast-scroll 6 флингов + tenlux scroll + **поворот 0→1→0 ×2** (тот же сценарий T3). Логи: `QUADPLAN-AGG hybrid/oldpath`, `QUADPLAN-DROP rejected/reasons`, `QUADPLAN-DRAW draw_us`, `QUADPLAN-REPLAY us_avg`, `RASTER-AUTO scale`, `PFRAME avg/interval`, `VSYNC-SKIPS presents`, `FATAL=0`.
- **Tecno** (60 Гц экран, vc55): тот же сценарий — контроль, что landscape-hybrid не ломает Tecno (там hybrid и так почти не живёт: W2B:22 `hybrid=3 oldpath=1857`).
- **x500** (harness q4-qa): 0 крашей, scroll не деградировал (median ≤ baseline cand6 105.1).

### 3.3 Критерии go/no-go

**Go (для S3/M1 в 0.5.9):**
- `QUADPLAN-DROP` в landscape показывает `rejected 25–35` (не 70–90) **и** `accepted_quads > 100` → «план хороший, дропнули зря» → S3 оправдан.
- `reasons` доминирует `fill-rounded-ring` (≥9) → M1 оправдан.
- После S3/M1: `QUADPLAN-AGG hybrid>0` в landscape (портрет не хуже), wiki fast-scroll `QUADPLAN-DRAW draw_us` в шуме baseline (±10%), x500 median ≤ baseline, FATAL=0, **0 пиксельных отличий статики** (offset=0) для M1.
- Прогрев после поворота (PFRAME 24–32 мс → 3–5 мс за 1–3 с) не стал хуже.

**No-go (откат/не брать):**
- `rejected` в landscape 70–90 (как habr) → порог не трогать (S4 закрыт), причина — содержимое layout, не порог → M1/M2 по reasons.
- `accepted_quads < 30` при `rejected>24` → план и так не покрывал кадр → S3 не поможет, не брать.
- M1 даёт пиксельные отличия на статике (скругления протекают) → вариант C (хранить local bounds + spatial), не B; в 0.5.9 не входит.
- Любой краш/регрессия wiki fast-scroll/x500 → откат коммита (правило q4:4).

---

## 4. План для 0.5.9

**Входит ли landscape-hybrid в 0.5.9: да, но как S/M-задача с гейтом, НЕ как «поднять порог».** Не «known issue навсегда» — known **до S1-факта**; после S1 либо закрывается (S3/M1), либо остаётся known с конкретной причиной.

**Объём:** 0 сборки (S1+S2, патч уже готов) → 1 коммит S3 (адаптивный порог, только если S2 показал accepted≫rejected) → 1 коммит M1 (fill-rounded-ring → raster-candidate, только если reasons показал ≥9) → опц. M2 (run-clip-nested → per-record, только если reasons показал run-clip-nested). Каждый — отдельный коммит + A/B (правило q4:4).

**Последовательность (согласуется с GCH4-059 §5.2 фазой 1):**
1. Фаза 0-гейты: T1/T2/T3 (0 сборки) — **не про landscape**, но нужны для §3.3 (не спутать прогрев с hybrid).
2. **S1+S2** (включить `QUADPLAN-DROP` в следующую сборку — патч `f3d747eeeec` уже есть; сборка одна, вместе с landscape-прогоном).
3. Прочитать `QUADPLAN-DROP reasons` → вердикт по §3.3.
4. S3 (адаптивный порог) — только по вердикту go.
5. M1 (fill-rounded-ring) — только по вердикту go + пиксель-контроль.
6. M2 — только если run-clip-nested в reasons.
7. Фаза 3 (GCH4-059 §5.4): закрыть аудит — N10/N12/N13 не в этом треке.

**Не входит в 0.5.9:** L1 (raster_scale≠1.0 hybrid — матрицы под scaled-растр, M/L), L2 (не сбрасывать план при resize — не причина, кэш уже viewport-независим), константа 24→N (S4), Tecno-120 (отдельный known, GCH4-059 §4 п.5/8), Moto-bimodальность (отдельный known).

**Known-issue формулировка до S1:** «landscape fps 20→8 после поворота — quad-plan hybrid дропается по `rejected>24` (presenting/mod.rs:1296); причины rejected не логируются в 0.5.8; патч `QUADPLAN-DROP` готов (`f3d747eeeec`), ждёт сборки; порог 24 не поднимать (измерено 8–11 fps на habr при 70–90 rejected)».

---

## 5. Чего не хватает (строки/логи прочитать/снять)

1. **`QUADPLAN-DROP: rejected=N reasons={…}` в landscape** — в 0.5.8 строки нет (059-QUICK-CHECKS:88–94). **Главный пробел.** Патч `f3d747eeeec` готов, не собран. Без него §1.3 — кандидаты по коду, не факты по данным.
2. **`QUADPLAN-PLAN/QUADPLAN-HYBRID` для дропнутых планов** — сейчас печатаются только для принятых (layers.rs:2690–2700/3053–3066). S2 добавляет `accepted_quads` дропнутого плана — без него нельзя отличить «план хороший, дропнули зря» от «план и так плохой».
3. **`RASTER-CLASSIFY reasons` на landscape-прогоне** — счётчики `RASTER_PLAN_REJECT_RUN_CLIP_NESTED/NOT_RECT` (:891–892) + `RASTER-CLASSIFY` diag (:1322–1335) уже есть в коде, но в T3-логах landscape их не снимали (W2B:22 — только `QUADPLAN-EXIT`/`QUADPLAN-AGG`). Снять вместе с S1.
4. **`QUADPLAN-CACHE hits/misses/build_avg_us` на landscape** — в IMPROVEMENTS-058-q4:35 baseline только wiki/tenlux portrait. Если в landscape cache miss каждый кадр (новый extent → новый list → miss), то даже принятый план пересобирается — но это не «>24». Снять для полноты.
5. **`PFRAME avg/interval` + `VSYNC-SKIPS presents` в landscape после S3/M1** — дискриминатор «hybrid вернулся vs просто прогрев ушёл» (6B-T3:21–32). Без цифр fps до/после go/no-go не закрыть.
6. **Tecno landscape-прогон** — в W2B:22 Tecno был `QUADPLAN-EXIT=0` (rv2off) → на Tecno hybrid не живёт вовсе. Нужен один landscape-прогон на Tecno с rv2-on после S1, чтобы убедиться, что S3/M1 не ломают Tecno (там oldpath всегда).
7. **Строки `presenting/mod.rs:417` — проверить, что `HYBRID_MAX_REJECTED_RUNS` = 24 в финале 0.5.8 `3d93b1bb434`** (в копии render-review-4 :417 — 24; в 059-QUICK-CHECKS:83 — 24). Не перечитывал финал — [НЕ ЧИТАЛ], подтвердить перед S3 (1 grep).
8. **`world_transforms.rs` (N12) — не читал** [НЕ ЧИТАЛ]: если M2 (run-clip-nested → per-record) потребует пересчёта clip-матрицы под scroll, источник `draw_matrix` там — добить чтением до кодинга (GCH4-059 §5.4).
9. **`SkiaPainter.*` (render-review-2/replay-path)** — не перечитывал в этой копии [НЕ ЧИТАЛ]; для M1 (fill-rounded-ring → raster-candidate) нужен replay-путь кольца — читать перед M1, не до.

---

## Итог (6–10 строк)

Landscape fps 20→8 после поворота — **не** raster_scale (в T3-прогоне `scale=1.0 tr=0.0`) и **не** damage: `quad_plan_for_frame=None` из-за `rejected.len() > HYBRID_MAX_REJECTED_RUNS=24` (presenting/mod.rs:1296/1360). Порог 24 — осознанный (70–90 rejected = 8–11 fps на habr, комментарий :1288–1290) — **константу не поднимать**. В landscape layout после поворота даёт >24 per-run rejected; главные кандидаты по коду: `run-clip-nested/not-rect` (quad_plan.rs:364–380), `fill-rounded-ring` (уже 9–22 на wiki, E2:74/81), `effect-mask-or-dead/blend/filter/backdrop` (:388–411), `glyph-run-size>2048` (:457), `image-repeat` (:580). `DrawCompositedContext` — per-run, не hard-reject (:304–311); hard-reject (DrawIsolatedGroup/PaintVectorImage/BackdropFilterRegion) — whole-frame None, не «>24». Безопасный план: **S1** включить готовый diag-патч `QUADPLAN-DROP` (f3d747eeeec, 0 сборки) → **S2** лог accepted_quads дропнутого плана → **S3** адаптивный порог `max(24, accepted/8)` **только если** accepted≫rejected → **M1** fill-rounded-ring → raster-candidate (с пиксель-контролем) → **M2** run-clip-nested → per-record clip (только по reasons). Go/no-go: `QUADPLAN-AGG hybrid>0` в landscape + 0 крашей + wiki/x500 не деградировали + 0 пиксельных отличий статики. В 0.5.9 входит как S/M с гейтом (не «поднять порог»); L1 (raster_scale≠1.0 hybrid) и L2 (план при resize) — не в 0.5.9. Главный пробел — `QUADPLAN-DROP reasons` в landscape: в 0.5.8 строки нет, патч готов, не собран.