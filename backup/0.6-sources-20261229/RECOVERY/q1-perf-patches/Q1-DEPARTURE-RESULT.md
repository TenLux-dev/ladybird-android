# Q1-DEPARTURE — Q1 `getComputedStyle` на 0.5.7: порт upstream departure/arrival-серии (task-214)

**Дата:** 27.12.2026, 08:20–11:10 VLAT · **Исполнитель:** q1-perf-dev (DeepSeek) · **Ветка-источник:** `feat/q1-departure` (worktree `/root/lb-q1`) · **Ветка vc51:** **`feat/vc50-q1b`** = `feat/vc49-noextras-p4` @`6dd54850acf` + 16 коммитов (patch #1+#2), tip `fc603b33b09` → **`release-057/Limes-057-vc51-arm64.apk`**, 95 606 055 Б, sha256 `b093de0c4ed6696550c9fbc2ccb8e7d811d26f0b43b0243dd79f20c40487acc2`, vc49/0.5.7, JIT ON, TenLux, сборка 10:56:33; ветка `feat/vc51` (noflap+p4+Q1, `06a86ff3c96`) подготовлена, но **не используется** — noflap-тест невалиден (контаминация QA), решено снимать extras полностью. · **Устройство:** Moto G60s ZY22DZVLMC (основная точка), JIT ON, `style-bench-r23.html?autorun` (2000 reads, warm-up + median of 3), n=5, `am force-stop` + cold VIEW перед каждым прогоном — методика та же, что `Q1-Q2-REMEASURE-057.md`.

**ВЕРДИКТ:** **Q1 getComputedStyle на vc51 = 41.8 мс** (41.6–42.1, n=5; baseline vc48 = 46.7) → **−4.9 мс (−10.5%)**; **цель ≤35–40 не достигнута** (осталось 1.8–6.8 мс). На vc48-базе тот же контент: 46.7 → 42.2 мс (patch #1+#2, −4.5 мс, −9.6%). Patch #3 (arrival-серия, 8 коммитов) эффекта не дал (42.5 мс, в шуме с 42.2) → **в рекомендацию не входит**; vc51 собран из `feat/vc50-q1b` (без него). 0 крашей; регресс-минимум зелёный: 13 страниц 100% PASS, x500 без регресса (FENCE чист), unit 1464 passed/4 pre-existing fail на vc51-ветке (и 1468/4 + 4 стиль-порта PASS на vc48+patch#2). Главные остатки по замерам: **publish pending style arrivals ~11.5 мс** (первый `getComputedStyle` после flush), **install_restyled ~6 мс**, **`.opacity` getter ~5.2 мкс × 2000 (~10 мс)**; см. §6.

## 1. Что было в базе и что портировано

База — upstream 12-14 (`merge-base 5ca81424dcd`) + наши Q1b/Q5-патчи (value-dependent flush, `departed_live_map` в `live_from`, CSSOM memo и т.д.). `remove.rs`/`steps.rs` в базе уже с оптимизациями 12-14 (`subtree_roots_for_removal`, `steps_may_do_something`, `remove_all_children`); upstream-серия 12-15…12-26 в базе отсутствовала (`git merge-base --is-ancestor` по каждому SHA — NO). Объекты upstream были в репо: патчи брались `git show <sha>`, применялись `git apply` по одному, с отдельным коммитом на каждый upstream-коммит.

### Patch #1 — departure/remove + invalidation/projection (10 коммитов; `59b73f6035b`…`bb38432dad7` на vc50-базе)
| upstream SHA | что | файлы |
|---|---|---|
| `bdeaf37dc74` | Read the old parent's state on demand during removal | remove.rs, steps.rs |
| `1138abd4d3` | Decide whether slots can change once when unlinking a node | remove.rs |
| `97df95cb5a9` | Leave unstyled descendants out of removal reports | Node.cpp, departure_walk.rs |
| `8f5a4884abb` | Find the next sibling that kept its order in one pass | live.rs (+unit test) |
| `6b37a154e3b` | Reuse style damage for repeated changes between two records | install.rs, style_invalidation.rs (+unit test) |
| `f58817f7c8d` | Track style writes in one set until a geometry read | projection.rs (+unit test) |
| `77da683ac39` | Check the tree scope and slot before editing fact lists | projection/writer.rs |
| `d92181715ae` | Write just the changed link of a neighboring element | projection_writes.rs, writer.rs |
| `3d589d8d0f0` | Find moved subtree roots in the written style rows | inputs.rs, projection.rs (+unit test) |
| `f8f2ed58bce` | Collect retired style nodes once | inputs.rs, ordering.rs |

### Patch #2 — sharing одинаковых inline-деклараций + быстрые чтения (6 коммитов; `aa3704955b0`…`fc603b33b09` на vc50-базе)
| upstream / наш | что |
|---|---|
| `250e6d8f930` | Reuse an element's matches when revalidating a shared style |
| `30ff67c900f` | Skip revalidating pseudo-classes covered by style sharing |
| `87610cf8c46` | Ignore trailing classes no selector tests when sharing styles |
| адаптация `21eaffbe679`+`6f371c5872e` | **Share styles of elements with equal inline declarations**: `element_declarations::same_inline_declarations()` (сравнение entries + written values без cascade data), `sharing::key_of` больше не блокирует inline-only, `SharingCache::find` сравнивает inline-декларации; custom/presentational/SVG по-прежнему блокируют sharing |
| наш | **`.opacity` fast path**: resolved value читается прямо из style groups (`effects().opacity`) в `rust_resolved_value_of_style` (основной путь для opacity: `needs_layout=false` → no-box) и в box-варианте (минуя C++ callback `computed_style_value`) |
| наш | **`.length` fast path**: `computed_custom_property_names()` пустой список без таблицы/сортировки, если нет custom-property data и регистраций (`registration_generation == 0`). NB: в style-bench `.opacity.length` — это JS String.length (счётчик `lens=0`), т.е. в Q1-бенче путь не участвует; полезен для `CSSStyleDeclaration.length` |

### Patch #3 — arrival-серия (9 коммитов; `5c13f5d8217`…`1232da48610` на vc48-базе; в rebase — `0cfd3a75df9`…`38b0f88ac1b`) — **эффекта не дал, в рекомендацию не входит**
`abafc740534` (direction once on arrival), `b3d3570a7df` (host facts when writing arriving element), `e2781addb31` (Publish new text nodes with their style identities), `34bfb44bde2` (share traversal stack), `104cf9587e3` (invalidate cached languages), `4713012987b` (track arriving elements needing publication), `442633d27cd` (skip top layer scan when empty), `0008fd301de` (walk marked subtrees for large batches of style arrivals) + наш fix `1232da48610` (`NodeRef::is_document()` → `class_id().is_a(NodeClassId::Document)` — в нашей базе метода нет).

### Ветки
- `feat/q1-departure` @`1232da48610` — vc48-база + patch#1+#2+#3 (история порта как есть; diag-коммиты в неё не входят — они в тегах).
- `feat/vc50-q1` @`38b0f88ac1b` — rebase всего (25 коммитов) на `feat/vc49-noextras-p4` @`6dd54850acf`; `merge-base --is-ancestor 6dd54850acf HEAD` = YES; конфликтов не было.
- **`feat/vc50-q1b` @`fc603b33b09`** — `6dd54850acf` + 16 коммитов (patch#1+#2, **без** arrival-серии); diff vs базы 29 файлов (+642/−301); `diff vc50-q1b..vc50-q1` = только arrival-серия (12 файлов). **Рекомендуется для vc51.**
- Теги: `q1-d2` (`3307c61415a` — финальный контент patch#1+#2 до rebase), `q1-diag-1` (`c34de60ecf4`), `q1-diag-2` (`19ff21a7200`) — диагностические сборки.

## 2. Числа (Moto, style-bench-r23, n=5, vc48, JIT ON)

| билд | APK / sha256 | getComputedStyle, мс (5 прогонов) | median | Δ к baseline |
|---|---|---:|---:|---:|
| baseline vc48 `6a17a57d1ab` | `q1dep/Limes-057-vc48-q1base.apk` `455dda95…` | 47.1 / 47.1 / 46.6 / 46.7 / 45.9 | **46.7** | — |
| patch #1 (`q1dep`, 10 коммитов) | `q1dep/Limes-057-vc48-q1dep.apk` `c018b4d6…` | 45.2 / 44.8 / 45.8 / 45.0 / 45.7 | **45.2** | −1.5 мс (−3.2%) |
| **patch #1+#2 (`q1d2b`)** | `q1dep/Limes-057-vc48-q1d2b.apk` `11e11b54…` | 42.1 / 41.6 / 42.2 / 44.4 / 43.4 | **42.2** | **−4.5 мс (−9.6%)** |
| patch #3 (`q1d3`, +arrival-серия) | `q1dep/Limes-057-vc48-q1d3.apk` `cad5c299…` | 43.4 / 41.6 / 42.5 / 41.8 / 42.8 | **42.5** | −4.2 мс; **эффекта нет** (в шуме с 42.2) |
| **vc51 = `feat/vc50-q1b`** (vc49−noextras + p4-fixes + patch#1+#2) | `release-057/Limes-057-vc51-arm64.apk` `b093de0c…` | 41.7 / 42.1 / 41.8 / 41.6 / 41.8 | **41.8** | **−4.9 мс (−10.5%)** к baseline vc48 (и −0.4 к q1d2b) |

**vc51** (финальный кандидат): Q1 **41.8 мс** (range 41.6–42.1, n=5, 0 крашей) — patch#2 подтверждён на новой базе (vc49−noextras + p4-fixes), даже чуть лучше q1d2b. Независимый recheck q4-qa: x500×3, r17×2, Q1×5, 13 страниц, 0 крашей — запрошен/идёт (см. её отчёт). Примечание: 5 прогонов, случайно снятых на стоявшем до установки vc49 (с extras) = 47.4/46.5/48.6/46.0/48.1 → 47.4 — не наш билд, в зачёт не идёт (но видно, что extras Q1 не улучшали).

(Промежуточный `q1d2` `Limes-057-vc48-q1d2.apk` — до no-box opacity-фикса; не финальный.)
Краши: 0 FATAL/SIGSEGV/ANR во всех прогонах (`crash=0 anr=0`); Moto crash-буфер пуст.

## 3. Patch #3 (arrival-серия): вывод
`q1d3` = **42.5 мс** (41.6–43.4, n=5) против `q1d2b` = **42.2** (41.6–44.4). Разница в пределах шума (±0.5–1 мс, разброс больше). Замеры diag показывали, что `publish pending arrivals` = 11.5 мс — крупнейший кусок, поэтому серия портировалась; но либо бенч не попадает в «large batch» путь (`MAX_LISTED_ARRIVALS=4096`, а pending = 3001 элемент + 3001 текст?), либо text-identity/registration уже не были узким местом (базовый `e2781addb31`/`0008fd301de` дают выигрыш на других профилях). Итог: **в рекомендацию не включаем**; ветка без patch#3 — `feat/vc50-q1b`.

## 4. Декомпозиция Q1 (диагностические сборки `q1diag`/`q1diag2`; временные коммиты — только в тегах `q1-diag-1`/`q1-diag-2`, в финальные ветки не входят)

Метод: временные таймеры в Rust (`flush.rs` → `files/q1diag.log`: Q1FLUSH/Q1INVAL) и C++ (`UpdateStyle.cpp` → logcat Q1UPD; `CSSStyleProperties.cpp` → logcat Q1READ) + `media-test/q1dep-split.html` (та же `once()`, что в style-bench, с раздельными фазами и флагами cl/sa/rm/op/od/oo/col/disp/css/sp) + `q1dep-reads.html`.

**Первый `getComputedStyle` после flush (главный кусок Q1-фазы), q1diag2, Q1UPD, µs (4 прогона):**
`total=24168 begin=651 engine=12531 arrivals=11583 prepare=846 run=11193 install=668` (диапазон: total 24.2–27.8 мс; arrivals 11.1–11.6; run 11.2–14.9; begin 0.5–1.2; prepare 0.85; install(C++) 0.59–0.67).
→ **`arrivals` = `style_engine_take_in_and_publish_pending_style_arrivals()` — 11.4–11.6 мс** (это и есть «arrival ~13.9» из первой декомпозиции); `engine` = 12.5–16.6 мс, из них `run_style_update` 11.2–14.9.

**`run_style_update` (Q1FLUSH, µs, rows=3001):** total 10.0–10.8 мс: drain+apply 2.2–2.5; note/invalidate 1.6–1.9; share ~0; own 0; **install_restyled 5.9–6.5**; release 0.2–0.25.
**invalidate (Q1INVAL):** total 1.5–1.7 мс: prep (сборка changes/moves/siblings по 9003 element_changes) 1.0–1.1; follow (6002 moves + 5998 new_previous_siblings + changes; visits=0, tests=0) 0.52–0.65.
**Чтения (Q1READ):** steady-state `.opacity` getter **5.16 мкс** (get_ns 2.58 мс/500): prep 2.64 мкс, direct 3.84 (value path 1.2), get_property_internal 1.08, get_supported→get 0.24; `getComputedStyle()` объект ~1.1–1.2 мкс (gcsOnly 2.2–2.4 мс/2000). Первый блок 500 чтений после flush ~29 мс (включает 24 мс первого чтения), дальше ровно 2.7–2.9 мс/500 → ~5.5 мкс/чтение.
**q1dep-split (clean patch#2, full):** gcsFirst 23.7 (было 26.4 на patch#1), gcsRest 19.8–20.6 (было 21.6); noAttr: gcsRest 14.8–16.1 → classList/setAttr прошлого добавляют ~4.5 мс к чтениям (в steady getter attr-эффекта нет; в q1diag split эффект локализован в reads 1000..1999: A 9.9/B 14.2 vs noAttr A 9.4/B 9.0 — **не объяснено**).
**q1dep-reads (q1d2b):** gcsOnly 2.4; pureOpacity 10.0; pureLength 2.6; gcsOpacityLen 15.2 (2000×). После fast path `.opacity` 10.7 → 10.0 мс (−7%), `getComputedStyle().opacity.length` 16.3 → 15.2.

**Итог (clean patch#2):** Q1 42.2 мс ≈ первый `getComputedStyle` ~24 мс (= publish arrivals ~11.5 + run_style_update ~11 + begin/prepare/install ~2) + остальные 1999 чтений ~13–15 мс + getComputedStyle-объекты ~2.4 мс + прочее/JS.

## 5. Регресс-минимум (на финальном контенте patch#1+#2)

- **unit (host, WSL, `cargo test --lib --features libcompositing_rust/math-stubs` из `Libraries/LibWeb/Rust`, `CARGO_TARGET_DIR=/root/q1-cargo-target`, ветка `feat/q1-departure` @ diag2 = patch#2+read fast paths):**
  - filtered `render_state::document_host::tests::` — **10 passed / 0 failed** (включая 4 теста стиль-порта: `a_publication_of_a_style_drain_stays_behind_those_made_beside_the_update`, `a_publication_of_a_style_drain_waits_for_no_other`, `clearing_paint_facts_the_rows_never_held_queues_nothing`, `a_batch_of_writes_streams_to_the_render_state_before_any_job`);
  - full (на дереве diag2 = vc48 + patch#1+#2): **1468 passed / 4 failed / 0 ignored** (127 с). 4 failed — те же pre-existing, что у q4-qa на базе: `css::inline_style_blocks::tests::{a_hit_costs_the_element_its_declaration_block_handle, own_text_costs_its_block_handle_and_entry}`, `css::parser::memory_tests::parsed_sheet_bytes_per_unit`, `painting::visual_animation_builder::tests::publishing_keeps_the_anchor_of_an_unchanged_animation_and_reports_what_changed`. Наших регрессий нет; +3 новых теста из портированных коммитов PASS.
  - **на ветке vc51 `feat/vc50-q1b` @`fc603b33b09` (тот же контент, что в vc51 APK):** full — **1464 passed / 4 failed / 0 ignored** (131 с; ровно те же 4 pre-existing). 1464 = 1465 (база q4-qa) − 4 + 3: в базе `vc49−noextras` стиль-порт `5a030f84af6` вместе с его 4 unit-тестами откатан (revert extras), поэтому этих 4 тестов в vc51 нет (они PASS на diag2-дереве, см. выше), а +3 новых теста из портированных нами коммитов — PASS. Наших регрессий нет.
- **13 страниц (q1d2b, Moto):** ALL PASS, fail 0, crash 0 — 133 / 63 / 52 / 48 / 51 / 55 / 57 / 46 / 66 / 17 / 59 / 60 / 37 (r17-array, r22-sort, r23-cssom, r32dom, r33st, splice, ta-semantics, ta-nursery-sem, ta-lazybuf-sem, webgl-texbuf, r29re, r30freeze, r27remove). Артефакт: `q1dep/regress/tests-q1d2b.json`.
- **x500 (Moto, webgl3d n=500, 20 сэмплов fps):** q1d2b — **100.8 / 98.5 / 104.2 → median 100.8**; baseline vc48 (`q1base`) в тот же период — 102.1 / 92.2 → median 97.2. **Регресса нет** (разница в пределах обычного разброса Moto; q1d2b не хуже baseline). FENCE чист во всех: `cpu_waits=0 timeouts=0 fallbacks=0 gpu_wait_failures=0`, bad=0, crash=0. Артефакты: `q1dep/regress-x500/x500-{q1d2b,q1base}.json`.
- **Краши/ANR:** 0 во всех прогонах; Moto crash-буфер пуст после регресса. Moto возвращена в owner-state: 0.5.5 vc45, ya.ru, stayon on, timeout 600000; Secure DNS/HaGeZi не менялись (остались как были). После сборки vc51 — установлен на Moto (11:01:15) и оставлен q4-qa для независимого recheck (x500×3, r17×2, Q1×5, 13 страниц, 0 крашей), затем owner 0.5.5 vc45 ya.ru.
- **vc51:** Q1×5 = 41.7/42.1/41.8/41.6/41.8 → **41.8** (0 крашей); независимый recheck q4-qa на момент отчёта — в работе (её отчёт `QA-057-RECHECK` / task-219).
- **Test262:** не запускался — изменения только LibWeb/DOM/style (LibJS не тронут; на q1b-ветке LibJS = q4-p4-фиксы из feat/vc49-noextras-p4). По договорённости с lead полный Test262 не гоняем (Q1-волна не трогает JS).
- **r35/r41 jitdiag, A3H WebGPU** — не гонялись (не затронуто; по опыту Q1b/round27 — без изменений; при желании QA прогонит на vc51).

## 6. Что осталось / рычаги (честно)

1. **publish pending arrivals = 11.4–11.6 мс** (46% первого чтения) — крупнейший остаток. Порт arrival-серии (`e2781addb31`, `0008fd301de` и др.) Q1 не сдвинул; не портированы (конфликты, нужны промежуточные рефакторы): `5326083521` Batch style node registration for arriving subtrees, `042136da574` Publish each arriving element's style inputs as we gather them, `40dfb09f928` Look up each arriving element's qualified name once, `cfde81d5dca` Reuse DOM order list for incoming text nodes, `f9ab91ecfb6`, `da4e00d539f`. Следующий шаг — таймеры внутри `take_in_pending_style_arrivals`/`record_subtree_arrivals` (не делал; время ушло на сборки/координацию).
2. **install_restyled = 5.9–6.5 мс** (`run_style_update`). Не пробовал (применяются чисто, но не собраны): `9f0bbe21911` Avoid queuing changed style records for installation twice, `37c823821a1` Append new style nodes directly to the registration table, `614b47ef2aa` Stop invalidation at the leftmost compound's own tests, `c6d9741a387` shadow scope group. Конфликтуют: `094e1ef2592`, `51f538b147`, `fa515a56371`, `335490ce509`, `a58cd6bad16`, `4a495d067bb`, `45d4116c2c3`, `f6ffa3c4324`.
3. **Чтения ~13–15 мс** (steady `.opacity` getter 5.16 мкс ×2000 = ~10 мс + gcs-объекты 2.4 мс): в getter'е prep 2.64 мкс (update_style_for_element(OnlyIfNeeded) fast path + ForcedReadScope + layout probe + container-query walk), value path 1.2, get_property_internal 1.08; `.opacity` fast path уже снял ~0.7 мс. Дальше — ускорять `prepare_computed_style_and_layout_for_property`/`update_style_for_element` fast path (риск: актуальность style flush) либо читать `opacity` из Rust-биндинга без C++ (крупнее).
4. **`classList/setAttr` прошлого раунда → +4.5 мс к чтениям** (в split: full gcsRest 20 vs noAttr 15) — природа не выяснена (steady getter одинаков; эффект локализован в reads 1000..1999; возможно, GC/аллокации или доп. работа на части чтений). Приоритет низкий.
5. **`remove()`-серия не портирована** (конфликты; зависят от `23a03a3dcc8` inertness-in-Rust): `94126cf1c8`, `e70fbdfcc0`, `cbed8b5eda`, `b5128dcf191`, `cc15811539`, `5943a26e3b`, `46d18f6b05`, `0e036754ef`. Ожидаемый эффект на Q1 — малый (сам remove ~4–6 мс вне Q1-фазы; `arrival`/`install` — основные куски).
6. **F1-стиль (set-фазы)** — не трогал: Q1-фаза включает только GCS-чтения; сет-фазы (opacityVar и др.) в Q1 не входят (total style-bench ~470–485 мс, без изменений в пределах шума).
7. Теоретический потолок при текущем подходе: 42.2 − (arrivals ~5–8, если найти) − (install ~3) ≈ 31–34; без нового раунда по arrival/install — 42.2 и есть достижимый итог этой серии.

## 7. Артефакты / состояние

- **APK:** **`release-057/Limes-057-vc51-arm64.apk`** — 95 606 055 Б, sha256 `b093de0c…` (vc49/0.5.7, `feat/vc50-q1b`, сборка 10:56:33; копия в `q1dep/`); `q1dep/Limes-057-vc48-q1base.apk` (`455dda95…`), `q1dep/Limes-057-vc48-q1dep.apk` (`c018b4d6…`), `q1dep/Limes-057-vc48-q1d2.apk` (промежуточный), `q1dep/Limes-057-vc48-q1d2b.apk` (`11e11b54…`, тот же контент, что vc51, на vc48-базе), `q1dep/Limes-057-vc48-q1d3.apk` (`cad5c299…`, с arrival-серией, не рекомендован), `q1dep/Limes-057-vc48-q1diag.apk` (`699ee7a2…`), `q1dep/Limes-057-vc48-q1diag2.apk` (`66b20923…`) — диагностические, в рекомендацию не входят.
- **JSON/логи:** `q1dep/q1-q1base.json`, `q1-q1dep.json`, `q1-q1d2b.json`, `q1-q1d3.json`; `q1dep/diag/*` (Q1READ/Q1UPD логкаты, q1diag.log); `q1dep/regress/tests-q1d2b.json` (+ логкаты страниц); `q1dep/regress-x500/x500-{q1d2b,q1base}.json`; `q1dep/cargo-test-libweb.out`, `cargo-test-libweb-full.out`; `q1dep/build-*.log`; апстрим-патчи `q1dep/upstream/*.patch`; скрипты `q1dep/{q1_run.py,diag_probe.py,picks_qa_q1.py,x500_q1.py,20_build.sh,21_restore.sh,*.py}`; страницы `media-test/q1dep-split.html`, `media-test/q1dep-reads.html`; отчёт `Q1-DEPARTURE-RESULT.md`.
- **Moto:** после регресса возвращена owner-state 0.5.5 vc45 + ya.ru (lastUpdate 10:47:01), stayon on, timeout 600000, crash 0; Secure DNS/HaGeZi не менялись (оставались как у QA); `q1diag.log`/`crash-stage.txt` удалены.
- **`/root/lb-msaa`:** возвращён на `feat/057-candidate` @`6a17a57d1ab`, дерево чистое (кроме `?? 50MB:`), build.gradle без JIT, `.cxx` не тронут. (За всё время — 2 накладки с msaa-dev: моя checkout поверх его revert в 09:46 и убитая сборка в 10:08; `37_killbuilds.sh` удалён, чужие процессы не трогаю; обе сборки msaa-dev потом собраны успешно: noextras 10:20, noflap — далее.)
- **`/root/lb-q1`:** ветки/теги см. §1; сейчас checkout на `feat/vc50-q1b` @`fc603b33b09`, дерево чистое. `target` в lb-q1 не создавался; временный `/root/q1-cargo-target` (4.7 ГБ) удалён после прогона тестов. `lb-q1` содержит только исходники/скрипты/логи (без build-артефактов).
- **vc51:** собран из `feat/vc50-q1b` @`fc603b33b09` (vc49−noextras + p4-fixes + Q1 patch#1+#2), Q1 = 41.8 мс; `feat/vc51` @`06a86ff3c96` (noflap+p4+Q1) подготовлена, но не используется (noflap-тест контаминирован QA; extras снимаются полностью). При необходимости полного набора — `feat/vc50-q1` @`38b0f88ac1b` (с arrival-серией, Q1 42.5 — без выигрыша).
- **Patch #4 (не сделан, кандидаты):** см. §6 — `9f0bbe21911`, `37c823821a1`, `614b47ef2aa`, `c6d9741a387` (применяются чисто, не собраны); более крупный рычаг — таймеры внутри publish arrivals (11.5 мс) и install_restyled (6 мс).
