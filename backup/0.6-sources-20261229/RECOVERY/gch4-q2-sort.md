# RECOVERY: gch4-q2-sort — Q2 sort A-deep прототип/патчи (0.5.7 vc48)

**Автор:** субагент `gch4-q2-sort` (GigaChat 4 Cloud), делегат lead'а, task-215/Q2-SORT A-DEEP.
**Окно:** 27.12.2026 ~08:20–09:15 VLAT. **Worktree (НЕ читай после инцидента):** `/root/lb-q2` (WSL), ветка `feat/q2-sort`.
**Задача:** Q2 `sort1` 3.321 c → ≤2.8 (r22-classic3 N=3500 ITER=3, Moto). Baseline-прототип round-28 (в базе до моих правок): `SortComparator` direct-путь уже был (executable+frame size предвычислены, per-call `with_callee_context`), minrun/natural-run уже были.

## 1. Что сохранилось и где (E: side, единственный источник после потери /root)

- Отчёт: `E:\Workspace\_work\release-032\release-057\Q2-SORT-RESULT.md` (обновлён до финального состояния: rebase vc48, блокер-фикс, верификация q4-jit-dev).
- **Полные тексты правок (old→new блоки, дословно применимые к базе) — рядом в этой папке:**
  - `patch_all.py` — коммит 1 (часть A: abstract_operations.rs `SortComparator::new` + `DirectComparatorFrame` struct + compare/call_direct/compare_typed/Drop-заготовка + импорт ExecutionContext/Realm). Применять первым; содержит известный дефект «нет поля direct_frame в struct» — чинится `fix1.py`…`fix5.py` по порядку (см. §4).
  - `patch_bcd.py` — коммит 1 (часть B/C/D): `array.rs::sort_indexed_properties`, `array_prototype.rs::array_merge_sort`/`binary_insertion_sort_range`/`merge_runs` → generic `<F: Fn(Value,Value)->ThrowCompletionOr<f64>>` (убрать `&dyn Fn`); `typed_array_prototype.rs` импорт `SortComparator` + ветка comparefn Some fast path.
  - `fix1.py`…`fix5.py` — коммит 2+3 доработки abstract_operations.rs:
    - fix1: поле `direct_frame: Option<DirectComparatorFrame>` в `SortComparator` + правильный import `crate::layout::execution_context::ExecutionContext` (интерпретатор-модуль приватный!);
    - fix2: `call_direct` вынесен из `impl SortComparator` на уровень модуля (иначе E0425 «not found in this scope» при unqualified вызове);
    - fix3: убран дублирующий `let vm = unsafe { &*self.vm }` в `compare` и trailing `?` в else-ветке `call_direct` (возврат `ThrowCompletionOr<Value>` напрямую);
    - fix4: удалено неиспользуемое поле `function: Gc<Object>` из `DirectComparator` (и литерал);
    - fix5: **блокер-фикс (коммит 3):** per-call `ExecutionContext::initialize_at(frame.context.as_ptr(), registers_and_locals_count, slot_count, argument_count)` в `call_direct` перед записью аргументов + повторная установка `function`/`lexical_environment` (функции без own env)/`new_target=UNDEFINED` — точный паритет fresh-frame пути, очистка stale pc (assert `program_counter == 0` в jit/entry_exit.rs:74) и stale GC-слотов.
  - `commit2.txt`, `commit3.txt` — тексты коммит-сообщений (дословно).
- Рядом уже лежат recovery-соседей: `q1-perf.md`, `q4-jit.md` (q4-jit-dev), dirs `q1-perf-patches/q4-jit-patches/q4-porter-*` — не трогал, это их артефакты.

## 2. Итоговые коммиты (что применять / что искать в дереве)

Поверх base `868eccae8d1` (0.5.7 vc47) → rebase на vc48 `6a17a57d1ab` (27.12 ~08:55, 0 конфликтов; vc48 не трогал LibJS Rust runtime-файлы).
1. `3e94d1cf13f` (до rebase) / `69bc6a615e3` (после) — «Monomorphize the sort comparator chain (no dyn Fn dispatch in Array/%TypedArray% sort)» (round 29, Q2). Файлы: array.rs, array_prototype.rs, typed_array_prototype.rs (замыкания/синонимы вызова), без изменения поведения.
2. `222179ba8cf` / `75308b2a4ca` — «sort comparator keeps one direct callee frame for the whole sort; %TypedArray% comparator fast path» (round 29, Q2). Файл: abstract_operations.rs (SortComparator/DirectComparatorFrame/call_direct/compare_typed/Drop), typed_array_prototype.rs (ветка comparefn Some через comparator.compare_typed; None-ветка нетронута).
3. `635e2532ab4` (head `feat/q2-sort`, поверх 2 на vc48) — «reset the reused sort comparator frame before every call» (round 30, Q2; Test262 blocker fix). Файл: abstract_operations.rs (+17).

Push НЕ выполнялся. Чужие worktree не трогал, Android-сборку не гонял (это интегратор), `cargo check -p libjs_rust` чисто (после фикса), `cargo test -p libjs_rust` 81 passed / 0 failed (host unit; сорт-путь покрыт Test262 — прогон интегратора).

## 3. Известный фикс-блокер (уже в коммите 3, зафиксирован q4-jit-dev на host)

- Симптом: Test262 6 PROCESS_ERROR, `enter_jit_code` assert `program_counter == 0` (jit/entry_exit.rs:71-74) на 2-м вызове скомпилированного компаратора; stale pc/frame_initialized/runs_jit_code/caller/yield/this/new_target + preserved-слоты между вызовами reuse-фрейма.
- Фикс = per-call `initialize_at` (bit-exact fresh-frame состояние) + function/lexical_env/new_target заново (как `prepare_for_ordinary_call` каждый вызов). Generic fallback (bound/native/proxy/env/this, allocate-fail) не трогался.
- Верификация q4-jit-dev (`/root/lb-q4wave`, `Build/host-jit-q4w`, JIT ON, фикс взят as-is, его вариант был подмножеством): Test262 full **53530/579/2/0/0 PROCESS_ERROR, per-file diff 0**; r22-sort-test 63/63; стресс компараторов 482/482 (let/блоки/try/calls/ToNumber/reentrant/throw/typed arrays/closure); r35/r41 без изменений; host sort A/B interleaved sort1 1388→1292.5 (−6.9%), sort2 −12.1%. Device-ожидание от 3.321 ≈ −7% → ~3.1 с; ≤2.8 не гарантировано до Moto-замера (интегратор: APK в тёплом lb-msaa после vc49, отчёт `Q2-SORT-INTEGRATION.md`).

## 4. Как восстановить правки руками (если /root потерян и git недоступен)

От базы `868eccae8d1` (или поверх vc48 `6a17a57d1ab` — те же 4 файла, конфликтов у vc48 нет):
1. `patch_all.py` (часть A, abstract_operations.rs) → `patch_bcd.py` (B/C/D: array.rs + array_prototype.rs + typed_array_prototype.rs) → это коммит 1. **Важно:** patch_all.py в одиночку НЕ компилируется (нет поля direct_frame) — сразу чинить `fix1..fix5` по очереди (каждый — assert-единая замена; порядок фикс5 внутри call_direct).
2. Коммит 2 = patch_all+fix1..fix4 (abstract_operations final) + patch_bcd D-часть.
3. Коммит 3 = fix5 (per-call initialize_at) поверх.
4. Полный старый/новый текст каждого блока — в самих .py (дословные `rep(old,new)`); дифф против git — `git diff 868eccae8d1 635e2532ab4 -- Libraries/LibJS/Rust/src/runtime/abstract_operations.rs Libraries/LibJS/Rust/src/runtime/array.rs Libraries/LibJS/Rust/src/runtime/array_prototype.rs Libraries/LibJS/Rust/src/runtime/typed_array_prototype.rs` (если /root вернулся).

## 5. Что НЕ делал (честно, чтобы не искать в другом месте)

- Других правок 0.5.6–0.5.10 у этого субагента НЕТ — единственное окно/задача была Q2 sort A-deep (3 коммита выше). Не трогал: Q1 getComputedStyle, Q4 callbacks/JIT-волну (это jit-research/q4-porter/q4-jit-dev), present/DNS/прочий 0.5.7 vc47-код (в базе `868eccae8d1` они уже были, не мои).
- Frameless direct JIT-вход компаратора (afa5-класс, вход в JIT-код без interpreter-frame) — НЕ сделан: day-scale JIT-ABI-работа, сознательно не брал; в отчёте пункт 4 «осталось», размораживать только если device-профиль покажет остаток в comparator-frame-entry (не writeback).
- Глобальный call-site кэш между сортировками — сознательно НЕ делать (сайд-эффекты компаратора); per-sort `SortComparator` уже есть и есть кэш call-site одной сортировки.
- Замеры на устройстве, полная сборка Android, Test262 54k прогон — интегратор (q4-jit-dev/msaa-dev/q4-qa).

## 6. Логи/артефакты с точными путями (ниже — источник, если E:_tmp переживёт чистку)

- `E:\Workspace\_tmp\q2\probe*.py` — снятие точных сигнатур (frame_info_for_call/with_callee_context/initialize_at/signatures); не нужны для восстановления, только археология.
- `E:\Workspace\_tmp\q2\commit2.txt`, `commit3.txt` — тексты коммитов.
- Логи cargo: `/tmp/q2-cargo-check*.log`, `/tmp/q2-cargo-test.log` (WSL /tmp — тоже жертва инцидента, не полагаться).