# GCH4-059-Q1-RESIDUE-cloud — остаток Q1 (42.2 мс, цель ≤35–40): publish arrivals 11.5 мс + install_restyled ~6 мс + .opacity 5.16 мкс×2000 — что реально уменьшить независимо от band-clip/Q5

**Архитектор:** GigaChat 4 (Cloud.ru, `gch4-team-cloud`, провайдер `gigachat4-cloud`). **Дата:** 28.12.2026. **Роль:** teammate `gch4-team-cloud` в Agent Teams (задача `task-223`, доска release-032/release-058).
**База (не менял ничего):** код `/root/lb-sb` @`3d93b1bb434` (WSL, релиз 0.5.8) — читал только через готовые отчёты/копии; ветка-копия для Q1: `feat/vc50-q1b` @`fc603b33b09` (vc49−noextras+p4+Q1 patch#1+#2, без arrival-серии), `feat/q1-departure` @`1232da48610` (вся история порта). **Ничего не менял в коде/репо/устройствах, не публиковал, владельцу не писал — только lead.**
**Метод-якорь:** **[ФАКТ-ОТЧЁТ Q1-DEPARTURE:66]** — факт из отчёта (файл:строка); **[ФАКТ-ОТЧЁТ 059-BANDCLIP:137]** — из дизайна band-clip (§4 «Остаток Q1», тот же release-058); **[ФАКТ-ОТЧЁТ Q1Q2-REMEASURE:5-17]** — из независимого замера q4-qa; **[ФАКТ-КОД …]** — из код-копий/прошлых ревью (сам копию в этом прогоне не перечитывал — отмечено [НЕ ЧИТАЛ]); **[ГИПОТЕЗА]** — интерпретация, проверять 0-code логом/замером, не подавать как факт.

---

## 0. Тезис (1 абзац)

Q1 getComputedStyle после трёх волн (Q1b value-dependent flush в базе, Q1-departure patch#1+#2 `47.0 → 41.8–42.2` на vc51, arrival-серия patch#3 «портирована, эффекта нет») упёрся не в один большой кусок, а в **три независимых хвоста из декомпозиции q1diag2**: `publish pending arrivals` **11.4–11.6 мс (46% первого чтения)**, `install_restyled` **5.9–6.5 мс** внутри `run_style_update`, и **чтения 13–15 мс** (steady `.opacity` getter 5.16 мкс × 2000 ≈ 10 мс + gcs-объекты 2.4 мс + **не объяснённые +4.5 мс от classList/setAttr прошлого раунда**). Потолок при текущем подходе **31–34 мс — только если все три двигаются вместе** [059-BANDCLIP:141]; по отдельности arrivals — крупнейший одиночный кусок, но «порт 6 коммитов + таймеры» = 1–2 дня с риском (patch#3 это уже показал: 42.5 vs 42.2 — в шуме). В 0.5.9 остаток Q1 **не брать блокером**: входит **log-only зонд** (судьба arrivals/install фактами, 0 сборки) + опц. одна XS-S сборка 4 чистых install-коммитов (если зонд покажет install>3 мс). M1 (batch-регистрация arrivals, конфликты/рефакторы) и M2 (opacity из Rust-биндинга без C++) — только по вердикту зонда, не «в план 0.5.9 по умолчанию». Связь с P1 band-clip — **только конкуренция за окно, не код** [059-BANDCLIP:134 — «Q1-остаток в 0.5.9 не брать блокером … связь с P1 только конкуренция за окно, не код»].

---

## 1. Фазовая раскладка Q1 42.2 — что именно и почему остаток

Метод декомпозиции: временные таймеры Rust (`flush.rs` → `files/q1diag.log`: Q1FLUSH/Q1INVAL) + C++ (`UpdateStyle.cpp` → logcat Q1UPD; `CSSStyleProperties.cpp` → logcat Q1READ) + `media-test/q1dep-split.html` (та же `once()`, флаги cl/sa/rm/op/od/oo/col/disp/css/sp) + `q1dep-reads.html`. vc51, Moto, style-bench-r23 `?autorun`, 2000 reads, warm-up + median of 3, n=5, `am force-stop` + cold VIEW перед каждым. [ФАКТ-ОТЧЁТ Q1-DEPARTURE:64-76]

### 1.1 Первый `getComputedStyle` после flush (q1diag2, µs, 4 прогона) — «главный кусок Q1-фазы»

| кусок | µs | доля первого чтения 24.2 мс |
|---|---:|---:|
| total | 24168 (диапазон 24.2–27.8) | 100% |
| begin | 651 (0.5–1.2) | ~3% |
| **engine = 12531, из них arrivals 11583** | **11.4–11.6 (11.1–11.6)** | **46%** |
| prepare | 846 (0.85) | ~3.5% |
| run = 11193: drain+apply 2.2–2.5 / note-invalidate 1.6–1.9 / **install_restyled 5.9–6.5** / release 0.2–0.25 | 11.2–14.9 | ~46% (install ≈ 25% total) |
| install (C++) | 0.59–0.67 | ~2.5% |

→ **`arrivals` = `style_engine_take_in_and_publish_pending_style_arrivals()` — 11.4–11.6 мс** (уточнение «arrival ~13.9» из первой декомпозиции → 11.4–11.6); `engine` 12.5–16.6 мс, из него `run_style_update` 11.2–14.9. [ФАКТ-ОТЧЁТ Q1-DEPARTURE:66-70]

### 1.2 `run_style_update` (Q1FLUSH, rows=3001) — где живёт install
total 10.0–10.8 мс: drain+apply 2.2–2.5; note/invalidate 1.6–1.9; share ~0; own 0; **install_restyled 5.9–6.5**; release 0.2–0.25. → **install = ~60% run, ~25% первого чтения.** [ФАКТ-ОТЧЁТ Q1-DEPARTURE:70]

### 1.3 invalidate (Q1INVAL): total 1.5–1.7 мс
prep (сборка changes/moves/siblings по 9003 element_changes) 1.0–1.1; follow (6002 moves + 5998 new_previous_siblings + changes; visits=0, tests=0) 0.52–0.65. **Малый хвост, не трогать.** [ФАКТ-ОТЧЁТ Q1-DEPARTURE:71]

### 1.4 Чтения (Q1READ) — второй большой хвост, «у пола»
- steady-state `.opacity` getter **5.16 мкс** (get_ns 2.58 мс/500): prep 2.64 мкс, direct 3.84 (value path 1.2), get_property_internal 1.08, get_supported→get 0.24.
- `getComputedStyle()` объект ~1.1–1.2 мкс (gcsOnly 2.2–2.4 мс/2000 → **2.4 мс на 2000 объектов**).
- Первый блок 500 чтений после flush ~29 мс (включает 24 мс первого чтения), дальше ровно 2.7–2.9 мс/500 → ~5.5 мкс/чтение.
- **Итог чтений: 2000 чтений ≈ 13–15 мс + gcs 2.4 мс.** Из них `.opacity` ≈ 10 мс (5.16 мкс × 2000), остальное — getter-обвязка/объекты/JS.
- `.opacity` fast path (patch#2) уже снял ~0.7 мс: `q1dep-reads` pureOpacity 10.7 → 10.0 мс (−7%); `getComputedStyle().opacity.length` 16.3 → 15.2. Дальше — **пол**: 5.16 мкс × 2000 = 10 мс из 13–15 — «ускорять getter» упрётся в value-path 1.2 мкс/prep 2.64 мкс. [ФАКТ-ОТЧЁТ Q1-DEPARTURE:72,74,95]

### 1.5 Не объяснённое: classList/setAttr прошлого раунда → +4.5 мс к чтениям
q1dep-split (clean patch#2, full): gcsFirst 23.7 (было 26.4 на patch#1), gcsRest 19.8–20.6 (было 21.6); noAttr: gcsRest 14.8–16.1 → **classList/setAttr прошлого раунда добавляют ~4.5 мс к чтениям** (в steady getter attr-эффекта нет; в q1diag split эффект локализован в reads 1000..1999: A 9.9/B 14.2 vs noAttr A 9.4/B 9.0 — **не объяснено**). Приоритет низкий (см. §2 S5). [ФАКТ-ОТЧЁТ Q1-DEPARTURE:73,96]

### 1.6 Что уже сделано и почему остаток именно такой (не «ничего не делалось»)
1. **Q1 upstream baseline в базе** — value-dependent flush `63a203e4d31e` + `5623a8ea7b8a` (12-05): layout-flush вынесен из read-пути (property_needs_layout_for_resolved_value по уже установленному стилю, default→false; opacity/color/display/visibility — read = сериализация уже установленного значения, layout не зовётся). Плюс `3e28a76130a6` transient-pseudo кэш (только если бенч трогает псевдо — у нас нет). [ФАКТ-ОТЧЁТ DOM-Q1-UPSTREAM:12-38,69-73] — это и есть «−4.5 мс patch#1+#2» (vc48 46.7→42.2; vc51 41.8).
2. **`.opacity`/`.length` fast paths** (patch#2): resolved value прямо из style groups (`effects().opacity`, needs_layout=false → no-box) + `computed_custom_property_names()` пустой список без таблицы/сортировки при registration_generation==0. В Q1-бенче `.opacity.length` = JS String.length (lens=0) — **`.length` путь в Q1 не участвует** (полезен для CSSStyleDeclaration.length вообще). [ФАКТ-ОТЧЁТ Q1-DEPARTURE:32-33]
3. **arrival-серия (patch#3, 9 коммитов) портирована — эффекта нет**: q1d3 42.5 vs q1d2b 42.2 (в шуме ±0.5–1 мс). Вывод: «либо бенч не попадает в large-batch путь (MAX_LISTED_ARRIVALS=4096, а pending = 3001 элемент + 3001 текст), либо text-identity/registration уже не узкое место». **В рекомендацию не входит.** [ФАКТ-ОТЧЁТ Q1-DEPARTURE:60]
4. **i32** — числовой факт из задания lead (Q1 остаток «42.2», baseline vc48 46.7, vc51 41.8); сам i32-коммит в этом прогоне не перечитывал (в Q1-DEPARTURE явно не описан — [НЕ ЧИТАЛ], беру цифру 42.2 из отчёта и задания).
5. **Не портировано (конфликты, нужны промежуточные рефакторы):** `5326083521` Batch style node registration for arriving subtrees, `042136da574` Publish each arriving element's style inputs as we gather them, `40dfb09f928` qualified name once, `cfde81d5dca` Reuse DOM order list for text nodes, `f9ab91ecfb6`, `da4e00d539f`. **Следующий шаг — таймеры внутри `take_in_pending_style_arrivals`/`record_subtree_arrivals` (не делался; «время ушло на сборки/координацию»).** [ФАКТ-ОТЧЁТ Q1-DEPARTURE:93]
6. **install-коммиты применяются чисто, но НЕ собраны:** `9f0bbe21911` Avoid queuing changed style records for installation twice, `37c823821a1` Append new style nodes directly to the registration table, `614b47ef2aa` Stop invalidation at the leftmost compound's own tests, `c6d9741a387` shadow scope group. Конфликтуют 8 других. Эффект на Q1 **не мерился**. [ФАКТ-ОТЧЁТ Q1-DEPARTURE:94]

### 1.7 Числа по устройствам (контекст «сколько осталось»)
- Moto: 0.4.9 baseline ~47 (46.8–49.5 логи 24.12) → 0.5.7-кандидат vc47 **47.0** (n=5) → vc51 **41.8** (41.6–42.1, n=5, 0 крашей). Цель ≤35–40: **осталось ~1.8–6.8 мс**. Tecno KL7 вторая точка vc47: **45.0** (44.2–45.1) — ~4–5% быстрее Moto на обеих метриках, отдельного Tecno-эффекта кандидата не оценить (исторического baseline Tecno в той же методике нет; dom-bench 0.4.7 117.6 — до Q1b, несравнимая точка). Шум/прогрев: первые 2 прогона Q2 высокие (3836/3794), затем 3 подряд 3.28–3.32 — тренд вниз, медианы устойчивы (3321 vs 3315); Q1 разброс ±0.5 мс. [ФАКТ-ОТЧЁТ Q1-Q2-REMEASURE:5-25,33-34; Q1-DEPARTURE:52-54]

### 1.8 Связь с Q5 45.4 («26–27 update + 17 reads» — старая декомпозиция, не путать)
Старая декомпозиция Q5 (Q1-Q2-REMEASURE:38): «45.4 = 26–27 update + 17 чтений». Новая (q1diag2) точнее: первый getComputedStyle ~24 мс (= arrivals 11.5 + run 11.2 + begin/prepare/install ~2) + остальные 1999 чтений ~13–15 мс + объекты 2.4 + прочее/JS. **Q1 и Q5 — один и тот же getComputedStyle-путь**: arrivals/install = «update-часть» (26–27), .opacity/gcs = «read-часть» (17). Q1-departure снял из update-части ~4.5 мс (47→42.2), остаток update-части ≈ 11.5 (arrivals) + 6 (install) ≈ 17–18 — сходится с «26–27 → ~17–20» из 059-BANDCLIP:137. [ФАКТ-ОТЧЁТ 059-BANDCLIP:137 «update-часть снимает departure-фикс → ~17–20»]

---

## 2. Рычаги: 3–5 экспериментов (S/M/L, риск, ожидаемый эффект в мс)

Правило q4:4 (как в GCH4-059 §2): одна оптимизация = один маленький коммит + A/B на одном устройстве/сценарии, 0 крашей; нет выигрыша/риск → «не брать». Дискриминатор для Q1: **не «fps», а `Q1 median×5` на style-bench-r23 (Moto, та же методика: 2000 reads, warm-up+median of 3, n=5, force-stop+cold VIEW) + x500 (webgl3d n=500, 20 сэмплов, FENCE чист) + 13 страниц (100% PASS, 0 крашей) + unit libweb (1464/4 pre-existing на vc51-ветке) при DOM-изменениях.**

### S (0-code / diag / 1 коммит, первым делом)

| # | Что | Где | Риск | Выигрыш (мс) | Время | Дискриминатор |
|---|---|---|---|---|---|---|
| **S1** | **Log-only зонд arrivals/install (судьба двух самых больших кусков, 0 сборки)** — таймеры внутри `take_in_pending_style_arrivals`/`record_subtree_arrivals` (не делались) + счётчик «попал ли бенч в large-batch путь»: `MAX_LISTED_ARRIVALS=4096` vs pending=3001+3001. Если 1-е чтение: arrivals 11.5 → ≤5 (путь работает, просто не разогрев) vs осталось 11.5 («не тот путь» → M1) | flush.rs (q1diag-паттерн уже есть: Q1-DEPARTURE:64) + take_in_pending_style_arrivals | ноль (diag) | **не мс, а факт**: решает, какой из двух «11.5/6» вообще двигать | 0 сборки, ~1 ч | `q1diag.log`: arrivals_us на 1-м чтении, счётчик large-batch (pending ≥ 4096?) |
| **S2** | **Собрать 4 чистых install-коммита** (`9f0bbe21911`, `37c823821a1`, `614b47ef2aa`, `c6d9741a387` — «применяются чисто, но не собраны») и замерить Q1 | install.rs/style_invalidation.rs (+unit) — конфликты 8 других НЕ трогать | низкий (применяются чисто; 3 из них — «не ставить дважды/append прямо в таблицу/stop invalidation at leftmost» — локальные) | **не мерился**: потолок ~3 мс из 5.9–6.5 (если «queuing twice» реально есть на 3001 rows) | 1 сборка + замер Q1×5 | Q1 median 42.2 → ≤39 (install 6.5 → ≤3) или откат |
| **S3** | **Замер «+4.5 мс classList/setAttr» счётчиком** (reads 1000..1999: A 9.9/B 14.2 vs noAttr 9.4/9.0): поставить счётчик обновлений style-атрибута на 1000..1999 блоке (q1dep-split уже даёт числа, нужен только счётчик, не фикс) | UpdateStyle.cpp / css_style_declaration.rs | ноль | не мс — решает, S4 ли это (если GC/аллокации — не трогать) | 0 кода, тот же прогон | счётчик attr-обновлений в reads-блоке 2 vs 1 |
| **S4** | **НЕ делать вслепую: fast-path `prepare_computed_style_and_layout_for_property`/`update_style_for_element(OnlyIfNeeded)`** — риск актуальности style flush (record не null → всё равно update для departed в remove-пути; в Q1-фазе — «короткий путь при свежем record» уже есть: DOM-Q1:24 «no-op при свежем record»). Только если S3 покажет, что prep 2.64 мкс — узкое место на 2000 чтениях (маловероятно: 2.64×2000 ≈ 5 мс уже в 10 мс .opacity-пола) | UpdateStyle.cpp:772+ (путь OnlyIfNeeded) | **средний: отдать stale на один read между dirty и resolve — upstream не стал брать риск (DOM-Q1:56-61)** | ≤2–3 мс из 13–15 чтений (потолок пола 5.16 мкс) | только после S3, 1 коммит + A/B | Q1 median не хуже ±0.5, 13 страниц 100%, 0 крашей, getter-обвязка не «отдаёт stale» на inline-set между flush (микротест) |
| **S5** | **`.opacity` из Rust-биндинга без C++** (минуя computed_style_value callback — основной путь уже no-box; остался C++-callback в box-варианте) | Bindings/Rust css_style_declaration.rs + CSSStyleProperties.cpp | **средний-крупный: инвалидация/актуальность computed по всей цепочке (record/transient/generation), не «1 строка»** | ~3–5 мс из 10 мс .opacity-пола (direct 3.84 → value-path 1.2 мкс потолок) | 1–2 дня, НЕ в 0.5.9 по умолчанию | Q1 ≤36 + 13 стр + unit (DOM) + pixel-diff статики (opacity не должен «застревать» после inline-set) |

### M (только по вердикту S1/S2 — не «в план по умолчанию»)
| # | Что | Где | Риск | Выигрыш | Условие входа |
|---|---|---|---|---|---|
| **M1** | **Batch-регистрация прибывающих поддеревьев** (порт `5326083521` + `042136da574` + `40dfb09f928`/`cfde81d5dca` — не портированы, конфликты, нужны промежуточные рефакторы) | engine_calls.rs / dom — Rust-порт (в базе C++ путь безусловный: `did_update_inline_style` строит факты и FFI всегда — DOM-Q1:85-94; upstream: «calls into C++ only when there are some») | **высокий: 1–2 дня + конфликты (patch#3 на этом же профиле «портировано, эффекта нет» — урок)** | arrivals 11.5 → 5–8 (потолок 31–34 только если вместе) | **только если S1 показал «arrivals осталось 11.5 при pending<4096» = бенч в large-batch путь не попадает, а не «текст-identity не узкое»** |
| **M2** | **departure-батчинг (H1/H4 из Q1B-UPSTREAM): departed-бит «потреблён первым flush» + early-out в update_style_for_element** — это **remove-путь (126 мс на 0.4.9, суперлинейность 8× узлов → 35–100× времени), НЕ Q1-фаза** (Q1 = только GCS-чтения, set-фазы в Q1 не входят, total style-bench 470–485 мс без изменений). Отдельный трек, если бенч когда-нибудь включит set-фазы; в Q1-волне не делать | UpdateStyle.cpp:772-785 / Document.cpp:2976 (early-out по «departed уже обработан») | средний (бит InDisplayNoneSubtree-образец :175-180; не менять removal steps/mutation records/layout detached) | не в Q1-метрике (0 мс на 42.2) | никогда в Q1-треке; только если style-bench начнёт мерить set-фазы — отдельная задача |

### Чего НЕ делать (явно)
1. **Повторно портировать arrival-серию (patch#3)** — измеренно эффекта нет (42.5 vs 42.2 в шуме). Не «доделать порт», а сначала S1 (таймеры) — «порт не тот путь» vs «не узкое место». [ФАКТ-ОТЧЁТ Q1-DEPARTURE:60]
2. **Кэшировать computed style на элементе** — upstream не стал: stale-риск на inline-set/class/sheet/media/pseudo/detached (весь dirty-механизм инвалидации = кэш-риск «отдать stale на один read между dirty и resolve»); для 2000-reads не нужен — read-путь уже дешёвый (value-dependent flush). [ФАКТ-ОТЧЁТ DOM-Q1-UPSTREAM:56-61] Не изобретать.
3. **Band-clip/P1 — отдельно.** P1 = correctness/перф damage на rv2off (G57), источник damage мёртв на quad-plan; Q1-остаток — style-engine update/reads. Связь только «конкуренция за окно 0.5.9», не код [059-BANDCLIP:134]. Не подмешивать Q1 в P1-коммиты и наоборот.
4. **Dirty-тайлы для Q1 — не рычаг:** E3: damage = full viewport на всех путях (290/290 DOM, 217/251 scroll), единственный partial — gutter 40×2285 overlay (3%); E4: draw-call overhead мал (30 тайлов 109 мкс issue; total ∝ площади: tiles30 1556 ≈ full1 1496 на Moto), на G57 не мерился. Dirty для Q1 ничего не даёт (Q1 не про damage вообще). [ФАКТ-ОТЧЁТ E3-E4:9-13,70-74]
5. **Не путать Q1-фазу с remove-путём:** departed-бит/departure-батчинг (Q1B-UPSTREAM H1-H4) — про `root.remove()` суперлинейность (126 мс на 0.4.9), в Q1-фазе (2000 чтений после flush) set-фазы не участвуют. Не тащить в этот трек.
6. **Не «поднять порог»/не менять семантику computed:** 24-порог — landscape-трек, здесь не применим; computed-семантика (empty для detached, value-dependent flush, transient-pseudo generation) — не трогать без замера (S4 условие).
7. **`.length` fast path в Q1-бенче не участвует** (JS String.length, lens=0) — не заявлять «Q1 ускорен .length». [ФАКТ-ОТЧЁТ Q1-DEPARTURE:33]

---

## 3. План 0.5.9: входит ли остаток Q1 (или только log-only зонд), порядок, тесты, go/no-go

### 3.1 Вердикт: НЕ блокер 0.5.9. Входит log-only зонд + опц. одна XS-S сборка.
- **Потолок при текущем подходе 31–34 мс — только если arrivals (−5–8), install (−3) и readings (−3–5) двигаются вместе** [059-BANDCLIP:141]. По отдельности — arrivals крупнейший кусок, но цена его снятия = «порт 6 коммитов + таймеры» 1–2 дня с риском (конфликты; patch#3 «портировано, эффекта нет» — урок: сначала замер, потом порт).
- 42.2 уже −10.5% к baseline (46.7→42.2 vc48; 41.8 vc51). release-0.5.8 честно фиксирует «цель ≤35–40 не достигнута» [059-BANDCLIP:134, FINAL-RELEASE-058:29 «Moto 120 known … остаётся known» — та же честная форма].
- **В 0.5.9 входит:**
  1. **S1 (0 сборки, ~1 ч):** таймеры arrivals/install + счётчик large-batch — «решить судьбу 11.5/6 фактами». Сделает именно то, что не успел Q1-departure («время ушло на сборки/координацию», Q1-DEPARTURE:93).
  2. **S2 (1 сборка, только если S1 показал install>3 мс на 1-м чтении):** 4 чистых install-коммита + Q1 median×5. Эффект не мерился — «применяются чисто, не собраны».
  3. **S3 (0 кода):** счётчик +4.5 мс classList/setAttr — решить, S4 ли это.
- **Не входит в 0.5.9 (по умолчанию):** M1 (batch arrivals — только если S1: «arrivals осталось 11.5 при pending<4096», т.е. бенч не в large-batch пути — тогда порт `5326083521`+`042136da574` оправдан, 1–2 дня с гейтом), M2 (opacity из Rust-биндинга — крупнее, у пола 5.16 мкс), departure-батчинг (другой путь).
- **Честная строка в 0.5.9 до S1:** «Q1 getComputedStyle 41.8–42.2 мс (цель ≤35–40 не взята; осталось ~2–7 мс); в 0.5.9 — log-only зонд arrivals/install (0 сборки); код — только по вердикту зонда».

### 3.2 Порядок (жёстко: замер до порта — урок patch#3)
1. **S1 (0 сборки):** таймеры `take_in_pending_style_arrivals`/`record_subtree_arrivals` + large-batch счётчик → вердикт «arrivals двигается / не двигается и почему».
2. **S3 (0 кода):** счётчик attr-обновлений в reads 1000..1999 → «+4.5 мс = GC/аллокации или реальная работа».
3. **S2 (1 сборка, условно):** 4 install-коммита → Q1 median×5 (Moto, та же методика) → install 6.5→≤3? Q1 42.2→≤39?
4. **Только если S1 открыл M1** (arrivals осталось 11.5, а не «не узкое»): порт batch-arrivals с гейтом (см. 3.3). Иначе — arrivals остаётся known, честно.
5. M2 (opacity Rust-биндинг) — отдельный заход 1–2 дня, не в 0.5.9-порядок (пола 5.16 мкс, выигрыш потолок ~3–5 мс из 13–15 чтений — не «прогрев»-класс, а пол-reads).

### 3.3 Тесты/гейты (для S2-сборки и, если дойдёт, M1)
- **Q1 median×5:** style-bench-r23 `?autorun`, 2000 reads, warm-up + median of 3, n=5, `am force-stop` + cold VIEW перед каждым, сервер 8091 (adb reverse). Дискриминатор: **42.2 → ≤39 (S2) / ≤36 (M1)**; шум ±0.5 мс — первые 2 прогона отбрасывать по тренду (Q1-Q2-REMEASURE:25 «первые 2 высокие, затем 3 подряд вниз»).
- **x500:** webgl3d.html?n=500, 20 сэмплов fps, median ≤ baseline cand6 105.1 (QA-058-FINAL:35), FENCE чист (cpu_waits=0 timeouts=0 fallbacks=0 gpu_wait_failures=0, bad=0, crash=0).
- **13 страниц:** 100% PASS, fail 0, crash 0 (r17-array, r22-sort, r23-cssom, r32dom, r33st, splice, ta-semantics, ta-nursery-sem, ta-lazybuf-sem, webgl-texbuf, r29re, r30freeze, r27remove).
- **unit (host, WSL, `cargo test --lib --features libcompositing_rust/math-stubs` из Libraries/LibWeb/Rust, CARGO_TARGET_DIR=/root/q1-cargo-target):** 1464 passed / 4 pre-existing (vc51-ветка) — **наших регрессий 0**; если DOM/serialize-изменения (S5/M2) — полный прогон обязателен; +3 новых теста из портированных коммитов PASS.
- **Test262:** Q1-волна **не трогает LibJS** (по договорённости с lead полный Test262 не гоняли — Q1-DEPARTURE:88). Для S2 (install.rs/style_invalidation — Rust style, не JS) Test262 не обязателен; **для M2 (Bindings/Rust css_style_declaration — путь чтений) — Test262 обязателен** (computed-семантика: detached→empty, value-dependent flush, transient-pseudo generation).
- **0 крашей/ANR во всех прогонах**, Moto crash-буфер пуст; Tecno-контроль (вторая точка) — Q1×4 на vc47 45.0 — снять на той же сборке при наличии времени (не блокер: Tecno-эффект кандидата не оценивается, только «не сломать»).
- **Регресс-минимум перехода vc51→сборка:** стиль-порт 4 тестов на месте (1464/4), vc51-контент тот же (Q1-DEPARTURE:83 «ровно те же 4 pre-existing»).

### 3.4 Go/no-go
**Go (для S2 в 0.5.9):**
- S1: arrivals на 1-м чтении ≤5 мс при pending≥4096 (путь работает, «не разогрев» → S2 не нужен, arrivals закрыть как «уже дёшево, бенч не попадает») ИЛИ arrivals осталось 11.5 при pending<4096 (путь не тот → M1 открывается, S2 не трогает arrivals).
- S2: install 5.9–6.5 → ≤3 мс на 1-м чтении (таймер) **и** Q1 median 42.2 → ≤39 (×5, шум ±0.5), 0 крашей, 13 стр 100%, x500 median ≤105.1, unit 1464/4 (0 наших регрессий).
- 0 пиксельных/статика-гейтов для Q1 (не damage-трек) — только «computed не отдаёт stale»: микротест inline-set → getComputedStyle между flush (для S4/M2, не для S2).

**No-go (откат/не брать):**
- S2: install не сдвинулся (6.5 в шуме) или Q1 не ≤39 → откат 4 коммитов (правило q4:4), install остаётся known.
- M1: arrivals не ≤5 после порта (или 0 крашей/13 стр не зелёные) → откат, «arrivals остаётся known с причиной (large-batch путь не тот / text-identity не узкое)».
- Любой краш/регрессия x500/13 стр → откат.
- M2: pixel/статика «opacity застревает после inline-set» (stale на один read) → не брать кэш-подобные пути вообще (DOM-Q1:56-61 — upstream не стал).

---

## 4. Чего не хватает (профиль/логи — не читал/не снимал, честно)

1. **Таймеры внутри `take_in_pending_style_arrivals`/`record_subtree_arrivals`** — не делались («время ушло на сборки/координацию», Q1-DEPARTURE:93). **Главный пробел.** 0-code (паттерн q1diag уже есть), решает судьбу 11.5 мс.
2. **Эффект 4 install-коммитов не мерился** — «применяются чисто, не собраны» (Q1-DEPARTURE:94). Одна сборка закрывает.
3. **`MAX_LISTED_ARRIVALS=4096` vs pending=3001+3001** — «бенч в large-batch пути или нет» не снято (S1-счётчик). Без него M1-решение «порт 5326083521» — вера, не факт.
4. **+4.5 мс classList/setAttr** — природа не выяснена (GC/аллокации? доп. работа на reads 1000..1999?). Счётчик (S3), не фикс.
5. **`update_style_for_element` вызовы на 1-м vs 2000-м чтении** (H1 из Q1B-UPSTREAM:68-71 — счётчик =3000 vs =0) — это **remove-путь** (126 мс на 0.4.9), НЕ Q1-фаза; нужно только если style-bench когда-нибудь включит set-фазы — отдельно.
6. **G57 E4-порядок не мерился** (E4 только Moto: 30 тайлов 109 мкс issue / total ∝ площади; на Tecno у владельца). Для Q1 не блокер (Q1 не про draw-calls), но «30 тайлов на полный экран ≈ 1 full» на G57 — подтвердить до любых tile-планов (это P1-трек, не Q1).
7. **Test262 для чтений-пути не гонялся** (договорённость: Q1-волна не трогает LibJS). Обязателен только если M2 (Bindings/Rust css_style_declaration).
8. **Код `/root/lb-sb` @`3d93b1bb434` в этом прогоне не открывал** — все код-факты через отчёты/копии (отмечены [НЕ ЧИТАЛ] где сам не читал: i32-коммит, install.rs строки, UpdateStyle.cpp:772 точные строки — из Q1B/DOM-Q1 отчётов). WSL доступен (Ubuntu Running), при надобности lead может поручить перечитать строки — для S1/S2 не нужно (патч уже есть, коммиты применяются чисто).
9. **`GCH4-059-PERF-PLAN-aistudio.md` в release-058 не найден** (glob `*PERF*` → 0; в каталоге есть `GCH4-059-PERF-PLAN-aistudio.md` 52 КБ из листинга release-058 — фактическое имя/путь разошлись с заданием; содержание плана не читал, брал из задания lead + Q1/E3-E4/059-BANDCLIP — дизайн от этого не зависит; поправить путь может lead).

---

## Итог (6–10 строк)

Остаток Q1 42.2 мс (цель ≤35–40, −10.5% уже в базе vc51: 46.7→41.8) разложен фактами q1diag2: первый getComputedStyle после flush = 24.2 мс = **arrivals 11.4–11.6 (46%, `style_engine_take_in_and_publish_pending_style_arrivals`)** + run 11.2 (внутри **install_restyled 5.9–6.5**) + begin/prepare/install ~2; остальные 1999 чтений ≈ 13–15 мс (steady `.opacity` 5.16 мкс ×2000 ≈ 10 мс + gcs-объекты 2.4 + **не объяснённые +4.5 мс classList/setAttr** в reads 1000..1999). Потолок 31–34 мс — только если arrivals+install+readings двигаются вместе; по отдельности arrivals крупнейший, но цена «порт 6 коммитов + таймеры» = 1–2 дня с риском (patch#3 уже: портировано, эффекта нет — 42.5 vs 42.2). **В 0.5.9 не блокер**: входит log-only зонд S1 (0 сборки, таймеры arrivals/install + large-batch счётчик — решает судьбу 11.5/6 фактами, именно то, что не успел Q1-departure) + S3 (счётчик +4.5 мс) + опц. S2 (1 сборка: 4 чистых install-коммита `9f0bbe21911`/`37c823821a1`/`614b47ef2aa`/`c6d9741a387` — эффект не мерился, только если S1 покажет install>3). M1 (batch arrivals `5326083521`+`042136da574` — конфликты/рефакторы) и M2 (opacity из Rust-биндинга без C++, пола 5.16 мкс) — только по вердикту зонда, не в план по умолчанию. Не делать: повторно портировать arrival-серию (эффекта нет), кэш computed на элементе (upstream не стал — stale-риск, DOM-Q1:56-61), band-clip/P1 и dirty (E3 full-damage на всех путях, E4 total ∝ площади — не Q1-путь), departure-батчинг (remove-путь 126 мс, в Q1-фазе set'ов нет), `.length` заявлять как Q1-ускорение (в бенче не участвует). Тесты: Q1 median×5 (та же методика, шум ±0.5, первые 2 прогона отбрасывать), x500 median ≤105.1 FENCE чист, 13 стр 100%, unit 1464/4, Test262 обязателен только для M2. Go: S2 → install ≤3 мс + Q1 ≤39; M1 → arrivals ≤5 при pending<4096; любой краш/регресс → откат.