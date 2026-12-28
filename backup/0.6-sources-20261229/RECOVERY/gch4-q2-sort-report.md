# Q2-SORT-RESULT — task-215 (Q2-SORT A-DEEP, gch4-q2-sort)

**Дата:** 27.12.2026, ~09:15 VLAT · **Исполнитель:** gch4-q2-sort (GigaChat 4 Cloud) · **Ветка:** `/root/lb-q2` `feat/q2-sort` (rebase 27.12 ~08:55 на vc48 `6a17a57d1ab`, без конфликтов; 3 коммита поверх), head **`635e2532ab4`**
**Дедлайн:** 15:00 VLAT. Android-сборку/замер на Moto НЕ гонял (это делает DeepSeek-интегратор после меня); host-проверка `cargo check -p libjs_rust` — прошла чисто. Ничего не пушил, чужие worktree не трогал.

## 1. Что изменено (2 коммита, не push)

### Коммит `3e94d1cf13f` — убрать dyn-dispatch из цепочки компаратора (монофорфизация)
- `Libraries/LibJS/Rust/src/runtime/array.rs::sort_indexed_properties` — параметр `sort_compare: &dyn Fn(...)` → generic `F: Fn(Value, Value) -> ThrowCompletionOr<f64>`.
- `Libraries/LibJS/Rust/src/runtime/array_prototype.rs::array_merge_sort`, `binary_insertion_sort_range`, `merge_runs` — то же (`&dyn Fn` → `<F: Fn(...)>`; помощники принимают `&F`).
- `Libraries/LibJS/Rust/src/runtime/typed_array_prototype.rs::sort_typed_array` — замыкание сортировки теперь конкретное (вторая ветка для comparefn=None с `compare_typed_array_elements(None)` осталась отдельным замыканием).

Зачем: 41.6M сравнений sort1 платили vtable-call через `&dyn Fn`, плюс тело компаратора не инлайнилось в merge-loop (Option<`/undefined-ветки были за непрямым вызовом). После монофорфизации замыкание инлайнится в merge/binary-insertion/range-scan: `SortComparator::compare`, чтение `Option<DirectComparator>` и три undefined-проверки становятся loop-invariant/hoistable. Чистый рефактор: семантика, стабильность (merge: «later element first, earlier kept unless it compares below»), holes-пути не тронуты.

### Коммит `222179ba8cf` — один прямой callee-frame на весь sort + fast path компаратора %TypedArray%
- `Libraries/LibJS/Rust/src/runtime/abstract_operations.rs`:
  - `SortComparator::new` — для direct-компаратора (plain JS-функция без env/this, с inline-call executable) **один раз** выделяет callee-frame на interpreter stack (размер из precomputed `frame_info_for_executable`, function/realm/lexical-env пишутся один раз); `Drop` освобождает mark в конце сортировки; если allocate не удался — direct=None, generic fallback (bound/native/proxy/нуждающиеся в env/this — как и раньше через `call_function_object`).
  - `call_direct` — per-call остаётся только: 2 записи аргументов + `passed_argument_count`, `push_execution_context_in_realm`, `run_executable` (JIT-entry или interpreter loop, executable и frame-layout те же, что у round-28 direct-пути), pop, `map_err(Throw::new)`. ToNumber + NaN→+0 вынесены в хвосты `compare`/`compare_typed`.
  - `compare_typed` — для `%TypedArray%.sort` с JS-компаратором: items уже Number/BigInt (debug_assert), три unreachable undefined-проверки пропущены, а generic-путь (comparefn=None / non-Ecmascript comparator) идёт старым путём `compare_typed_array_elements` → `call_function_object`.
- `Libraries/LibJS/Rust/src/runtime/typed_array_prototype.rs` — `sort_typed_array`: ветка comparefn Some строит `SortComparator` и зовёт `array_merge_sort(vm, |x, y| comparator.compare_typed(x, y), ...)`; ветка None — прежний `compare_typed_array_elements(vm, x, y, None)` (без вызова JS вообще).

Зачем: round-28 уже дал «прямое» исполнение (precomputed executable+frame size, без per-call downcast/`frame_info_for_call`/generic call path), но продолжал платить `with_callee_context` на каждый вызов: bump-allocate+free frame и копирование аргументов (неизменные function/realm/env переписывались каждый раз). Теперь frame один на сортировку. Прямой вход в JIT-код скомпилированного компаратора уже есть и остаётся: `run_executable` → `enter_jit_code_at` для compiled executable (тот же executable, что round-28); вызов — «known callee» per-sort (SortComparator = кэш call-site одной сортировки).

## 0. Q2-блокер (Test262 6 PROCESS_ERROR) — найден q4-jit-dev, зафиксирован автором (27.12 ~09:10 VLAT)

**Диагноз (q4-jit-dev, подтверждён по коду):** переиспользуемый `DirectComparatorFrame` не сбрасывал per-run клетки
между вызовами компаратора. Свежий фрейм пути (`with_callee_context`/`prepare_for_ordinary_call`) получает
точное состояние через `ExecutionContext::initialize_at` при allocate; reuse это пропускал → у скомпилированного
компаратора второй вызов входил в `enter_jit_code` (entry_exit.rs:71-74, assert `program_counter == 0`) со stale pc
прошлого прогона → abort/PROCESS_ERROR; интерпретаторный компаратор стартовал с устаревшего pc.
Падали: sort/comparefn-resizable-buffer, TypedArray sort-tonumber, intl Collator/localeCompare, staging
TypedArray sort_modifications.

**Фикс (коммит `635e2532ab4`, 1 файл +17):** `call_direct` перед КАЖДЫМ вызовом заново вызывает
`ExecutionContext::initialize_at` тем же набором аргументов, что `allocate_below` для нового фрейма
(program_counter 0, frame_initialized/runs_jit_code false, caller/yield/this/new_target/argument-клетки,
preserved-слоты очищены от stale GC), затем (как `prepare_for_ordinary_call` каждый вызов) заново ставит
function / lexical_environment (для функций без own env) / new_target UNDEFINED. Аргументы/passed count
заполняются каждый вызов (код не менялся). Падение на bound/native/proxy/env/this компараторах и при
неудавшемся allocate — прежний generic path, по-прежнему.

**Паритет с pre-reuse путём (проверено по коду, не на устройстве):**
- let/блоки: свежий pc=0 → Enter-prologue инициализирует локальные заново (argument-слоты не трогаются
  initialize_at и заполняются passed/missing-fill как with_callee_context — бит-идентично allocate-путям);
- try/throw: `run_executable`→Err, `pop_execution_context` выполняется до выхода (как и в исходном пути),
  frame живёт, следующий вызов снова initialize_at → свежий pc; exception-слот/push не держат состояние
  между вызовами (совпадает с allocate-путём: свежая рамка тоже не знала про прошлый бросок);
- reentrant sort (компаратор зовёт sort): вложенный `SortComparator` выделяет свой фрейм ВЫШЕ нашего на bump-стеке
  и освобождает его (Drop) до нашего Drop — LIFO не нарушается, mark не пересекается; наш push/pop per call
  не вложен в чужой push (вложенный puck — своя пара);
- typed arrays: `compare_typed` идёт тем же `call_direct` (pc-reset), ветка comparefn=None компаратор не зовёт;
- JIT-entry условия `enter_jit_code` (pc==0, running context) удовлетворяются каждым вызовом.

**host-проверки (27.12 ~09:10, после фикса):** `cargo check -p libjs_rust` — чисто (1 варнинг предсуществующий ak/vcpkg);
`cargo test -p libjs_rust` — **81 passed, 0 failed**, doctest 1 ignored (unit-тесты crate; sort-JS-путь покрывается
Test262/`Tests/LibJS/Runtime/builtins/Array` — прогон интегратора).

**Верификация фикса (q4-jit-dev, host `/root/lb-q4wave`, build `Build/host-jit-q4w`, JIT ON, 27.12 ~09:00 VLAT, после `635e2532ab4` взят as-is):**
- Test262 full: **53 530 / 579 / 2 / 0 / 0 PROCESS_ERROR, per-file diff 0** vs baseline Round38 (до фикса — 6 PROCESS_ERROR на `entry_exit.rs:74`, ровно диагноз; все 6 точечно PASS после фикса).
- r22-sort-test **63/63**; стресс компараторов q4-jit-dev (let/блоки/try/calls/ToNumber/reentrant/throw/typed arrays/closure): **482/482 pass**.
- r35/r41 не изменились (24/23, mff 3×Call:1 cold fallback), r17 p4 42 мс.
- Host sort A/B interleaved (base vs Q2, load ~14 шумно): sort1 1388 → 1292.5 (**−6.9%**), sort2 389.5 → 342.5 (−12.1%), obj.sort −5.8%; ранние непарные −13…−20% — шум/нагрузка. Ожидание device от 3.321: ~−7% → ~3.1 с; **≤2.8 не гарантировано** — вердикт по device-замеру.
- Дальше (интегратор): APK `Limes-057-vc48-q2sort.apk` в тёплом lb-msaa после vc49 msaa-dev; Moto-замер через q4-qa; отчёт `Q2-SORT-INTEGRATION.md`.

status координации: q4-jit-dev взял мой фикс как есть (свой не дублировал — его был подмножеством: pc/executable/lexical/variable/private env + reserved regs; `initialize_at`+function/env/new_target полнее). Сообщение доставлено, дубля правок в дереве нет.**
- sort1 (r22-classic3, N=3500 ITER=3, Moto, 3.321 с median, разброс 3.28–3.84, первые 2 прогона прогрев): ~41.6M сравнений × (vtable + allocate/deallocate frame + переписывание констант + non-inlined `compare` → inlined + direct frame reuse). Round-28 оценивался в «−2…−2.5 с» (не подтвердилось целиком: 0.4.9 → 0.5.7-кандидат дал −0.2–0.4 с). Остаток цели: 3.321 → ≤2.8 (−~0.5 с, −15–18%). Реалистичное ожидание от двух коммитов: часть остатка (единицы–десятки ns × 41.6M = 0.2–0.6 с); точный вердикт — только замер интегратора на Moto. sort2/reverse уже в цели и не должны регрессировать (пути те же: NONE-ветка typed-array не трогается, Array default-sort path не трогается).
- Chrome 42 нс — это их JIT-entered comparator; наш direct-путь уже заходит в JIT-код через тот же executable, осталась рамка (интерпретатор-frame вокруг JIT-функции) — это и есть граница «осталось» (п.4).

## 2. Почему должно помочь (ожидаемый эффект)

## 3. Риски / что НЕ проверено (честно)
- **Не мерил**: нет Android-сборки/`r22-classic3`/Moto в этом окне (по заданию это делает DeepSeek-интегратор). Host `cargo check -p libjs_rust` — 0 ошибок, 0 варнингов в моём коде (остался только предсуществующий `ak` vcpkg-варнинг).
- **Не гонял Test262/r35/r41**: без устройства/сборки не запускал; r22-sort-test 63/63, Array.prototype.sort.js, toSorted.js — прогнать на стенде. Полнота, которую я защищал кодом: стабильность (merge не трогал), comparator-исключения (frame Drop на любом выходе; push/pop как в исходном пути, Err не держит frame), holes (SkipHoles/ReadThroughHoles не трогал), packed reverse fast path не трогал, proxy/getters — generic path (direct=None) идёт через тот же `call_function_object`, GC-корни: frame-слоты между вызовами содержат валидные Value (аргументы/старые регистры) — те же инварианты, что у fresh-frame пути (allocate не обнуляет beyond RESERVED), realm/push_execution_context_in_realm — per-call идентично round-28.
- **Uni-test аромат**: `run_executable` на reused-frame — утверждение `registers_and_locals... <= context...count` держится (frame выделен с теми же counts, что просил бы round-28 вызов с 2 аргументами); `arguments().len()` = argument_count ≥ 2 (как в with_callee_context для 2 переданных); отсутствуют `missing`-слоты заполняются UNDEFINED (идентично оригиналу). Reentrant comparator (sort внутри comparator) — своё frame-выделение у вложенного экземпляра, LIFO-free через Drop; bump-stack mark не пересекается (вложенный освобождается раньше внешнего).
- **Small-risk items**: `call_direct` большие `#[inline]`-хвосты должны остаться инлайн-безопасными (тривиальные заимствования); measured only после билда.
- Инвалидация: frame освобождённый в Drop — при panic внутри `compare` до возврата Err (unwind через `?` в merge) Drop срабатывает корректно (контекст уже poped в call_direct до выхода).

## 4. Что осталось (не влезло/должно мериться отдельно), с планом
1. **Frameless JIT-вход компаратора (afa5-класс)**: сейчас скомпилированный компаратор всё равно исполняется с interpreter-frame вокруг (push/pop + arg writes per call). Полный A-deep = войти в JIT-код без frame (a la `afa5a4de` «callback of an inlined builtin as known callee», только на runtime-call site: frameless direct entry для compiled comparator). Это JIT-ABI-работа (entry-контракт codegen + run_executable path, инвалидация discard-JIT для pre-entered frame), день-два, риск регрессий JIT → только после того как integrator подтвердит, что остаток реально в comparator-call (perf record: PC в `run_executable`/`js_interpreter` vs `compare`/merge-loop), и после host Test262 JIT 0-diff. В этот таймбокс не брал — делал то, что даёт выигрыш в интерпретаторе/без смены ABI.
2. **Глобальный call-site кэш между сортировками — сознательно НЕ делать** (как и в плане Q2): компаратор может мутировать receiver/меняться между sort-вызовами; per-sort `SortComparator` — это и есть «кэш call-site» для одной сортировки. Специализация на *другие* компараторы не нужна.
3. **Адаптивность/minrun уже в базе** (MIN_RUN=32 + binary insertion, natural runs, packed reverse) — sort1 на random выигрывает мало (не число сравнений); ничего не добавлял.
4. **Спек: не измерено — что вообще осталось в 0.5 с**: если profiler покажет, что comparator уже JIT-tiered и frame-entry стал малым остатком, выигрыш может быть меньше ожидаемого; тогда остаток — где-то ещё в sort-пути (writeback/Get-путь для non-packed), это отдельный заход.

## 5. Как собрать / замерить
- Host-проверка (WSL, worktree `/root/lb-q2`, ветка `feat/q2-sort`):
  `cd /root/lb-q2 && export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/.cargo/bin && cargo check -p libjs_rust` (≈16 с после первого билда; чистый результат на 08:42 VLAT).
- Полная Android-сборка/замер — DeepSeek-интегратор (не я): методика из `Q1-Q2-REMEASURE-057.md`: `media-test/r22-classic3.html` (mtime 24 Dec 09:15), N=3500 ITER=3, автотюн, Moto G60s, JIT ON, `am force-stop` + cold VIEW, 5 прогонов, медиана (первые 2 прогрева — отбросить как прогрев, смотреть прогоны 3–5: у кандидата они были 3.28–3.32). sort1 цель ≤2.8 с; sort2 (после reverse) — не регрессировать ниже 0.93-0.97; reverse ~10-12 мс. Сравнивать против `222179ba8cf`-сборки (head), baseline 0.5.7 vc47 в логах q1q2.
- Test262: host `ninja -C Build/host-jit-05 test262-runner` + полный прогон (якорь ROUND38/42: 0 diff / 54 111).
- Прогнать r22-sort-test 63/63 + Array.prototype.sort.js + toSorted.js (стабильность, sparse/holey, getters на индексах, comparator-исключения, proxy в .sort(), мутация length внутри компаратора).

## 6. SHAs
- base vc48 (после rebase): `6a17a57d1ab` 0.5.7 vc48 (blocker fix) — предок HEAD, rebase без конфликтов
- исходная база до rebase (не тронута): `868eccae8d1`
- `635e2532ab4` LibJS: reset the reused sort comparator frame before every call (round 30, Q2; Test262 blocker fix) — head `feat/q2-sort`
- `69bc6a615e3` …Monomorphize…; `75308b2a4ca` …keeps one direct callee frame… (round 29)
- worktree `/root/lb-q2` чист (`git status --porcelain` пусто), ветка `feat/q2-sort`, `git push` НЕ выполнялся. `git rebase 6a17a57d1ab` (27.12 ~08:55) — 2→3 коммита поверх vc48, 0 конфликтов.
- **Блокер-фикс:** 3-й коммит `635e2532ab4` (per-call `initialize_at` reuse-фрейма компаратора; паритет с fresh-frame путём; q4-jit-dev уведомлён, ревью приглашено; Test262 0-diff/Moto — интегратор). Координация: дубля правок нет — в общем дереве только мои 3 коммита; не пушил.
- Host-тесты LibJS: `cargo test -p libjs_rust` (WSL host, 27.12 ~08:58 VLAT, после rebase на vc48): **81 passed; 0 failed; 0 ignored** (lib unit tests: layout/utf16/jit_compile_pool/source_text/… + doctest 1 ignored) — `tail -30 /tmp/q2-cargo-test.log`, EXIT=0. Это unit-тесты crate (sort покрыт JS-уровневыми Test262/`Tests/LibJS/Runtime/builtins/Array` — их гоняет интегратор на host/device).

## 7. Артефакты правок (Windows-side)
- `E:\Workspace\_tmp\q2\patch_all.py`, `patch_bcd.py`, `fix1..fix4.py` — черновики патчей (не нужны для сборки, только история правок).