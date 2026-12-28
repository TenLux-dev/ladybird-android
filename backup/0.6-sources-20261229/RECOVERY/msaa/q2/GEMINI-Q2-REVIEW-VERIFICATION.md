# Gemini Q2 review — проверка по коду (ответ lead)

**Дата:** 29.12.2026 ~00:05 VLAT. **Ветка:** `feat/059-q2-frameless` @ `a31cf434b276` (файлы по `git show a31cf434b276:...`). Проверены `prepare_for_ordinary_call`, `ExecutionContext::initialize_at`, `with_callee_context`, `can_inline_call`, `push_execution_context_in_realm`, `gather_roots`, `discard_jit_code`, `flush_executable`, `root.rs`.
**Вывод:** оба «blocking» в исходной формулировке **не подтверждаются кодом**; два «high» — один неверен (EMPTY), второй (discard) не подтверждается; **полезные реальные пункты**: debug-assert на LIFO/frame_end, сброс `frame_id`, убрать файловый I/O, GC/recursion/default-param/discard-стресс + Test262 full. Ниже — по пунктам.

## 1. GC/Trace (Gemini BLOCKING #1) — не подтверждается как описано
- `Vm::gather_roots` (`interpreter/vm.rs` ~1463–1512): обходит **только** `for_each_execution_context_top_to_bottom` (активный стек контекстов), `saved_execution_context_stacks`, `roots`, `jit`, кэши и т.п. **Он не сканирует весь `interpreter_stack` по `stack.top`.** Значит неактивный кадр (лежит в interpreter_stack, но не в execution_context_stack) со старыми слотами **не трассируется** — сценария «GC наткнётся на старые Value в неактивном кадре» нет.
- `Gc`-поля `SortComparator` (`comparefn`, `direct.*`) и `FramelessComparator` (`executable`, `lexical_environment`) лежат на нативном Rust-стеке. `gc/root.rs` (doc, строки 8–10): «Precise roots for values that live outside cells and **outside the stack**, where the collector would not find them» → значения на стеке коллектор находит (консервативный/стековый скан LibGC). Кроме того, это **не новое** для S1: `SortComparator` уже хранил `comparefn: Gc<FunctionObject>` и `DirectComparator` с `callee/executable/info`; S1 добавил лишь `executable: Gc<Executable>` и `lexical_environment`, достижимые через `comparefn` (`shared_data.executable`, `environment`). Пока `comparefn` жив (он аргумент `Array.prototype.sort` в активном кадре вызывающего кода), `executable`/env живы и трейсятся.
- Что остаётся: **прогнать GC-стресс** (аллокации/`valueOf` с аллокациями/вложенный `sort` внутри `compare`) и посмотреть, не всплывёт ли что-то на движущемся GC; при желании — обернуть `comparefn` в `Root`/`CellRoot` для паранойи, но это не доказанный блокер.

## 2. LIFO / deallocate (Gemini BLOCKING #2) — не подтверждается
- Вложенный `sort()` внутри компаратора: `SortComparator_2` создаётся и умирает внутри вызова `compare`; к моменту возврата в внешний `sort` он уже Drop'нут → `deallocate` идёт строго LIFO (0x1200→0x1100→0x1000). Это корректно.
- Генераторы/async: `can_inline_call` (`shared_function_instance_data.rs` 567–576) = `executable.is_some() && kind() == FunctionKind::Normal && !is_class_constructor()`. `FunctionKind` (`ast.rs` 163–168): Normal=0, Generator=1, Async=2, AsyncGenerator=3 → **generator/async отсекаются**. Плюс фильтр `SortComparator::new`: `can_inline_call() && !function_environment_needed() && !uses_this()`.
- Два `SortComparator` в одном скоупе — это гипотетический будущий код, не текущий паттерн (оба создаются локально в `compare`/sort-функциях).
- `deallocate` уже имеет `assert!(mark >= base && mark <= top)`. **Полезно** добавить `frame_end` после `stack.allocate` и `debug_assert_eq!(stack.top, frame_end)` в `Drop` — дешёвая страховка LIFO; не блокер.

## 3. Value::EMPTY → Value::UNDEFINED (Gemini HIGH) — неверно
- Свежий кадр `ExecutionContext::initialize_at` (`interpreter/execution_context.rs` 183–215) ставит `this_value: Cell::new(Value::EMPTY)` и **не** заполняет `this_value` иначе.
- Обычный путь `SortComparator::compare`: `with_callee_context` → `prepare_for_ordinary_call` (не вызывает `ordinary_call_bind_this`) → `run_executable`. У `prepare_for_ordinary_call` (`ecmascript_function_object.rs` 841–885) нет шага записи `this_value`; он только `function/new_target/lexical env/private env/push context`.
- Для `direct` отобраны `!uses_this()` (и `!function_environment_needed()`), т.е. `this` не используется; в свежем кадре он тоже `EMPTY`. **Замена на UNDEFINED изменила бы поведение относительно baseline**, а не исправила бы баг. Не меняем (или только если тест докажет разницу).

## 4. prepare_for_ordinary_call / константы / realm (Gemini Medium/High) — проверено
- `prepare_for_ordinary_call` **не копирует константы**; он ставит `function`, `new_target`, `lexical_environment` (при `function_environment_needed` — новый env; иначе `callee.environment()` — ровно наш `self.lexical_environment`), private env читается из функции, `new_target = UNDEFINED`, затем push контекста. `constant_count` уходит в `stack.allocate`; инициализацию регистров/констант/локалов делает enter (`frame_initialized=false`), как и в свежем кадре.
- `push_execution_context_in_realm` (`vm.rs` 1224–1245) сам сбрасывает `caller_frame=null`, `caller_return_pc=0`, `caller_dst_raw=0`, `caller_is_construct=false`, `caller_is_derived_construct=false` и берёт realm из `context_ref.realm()`; `realm()` при `function` set возвращает realm функции (`execution_context.rs` 39–47) — `function` мы ставим в `new()`.
- **Реальный мелкий пробел:** `frame_id` у свежего кадра = 0; у переиспользуемого остаётся от прошлого вызова (ленивое присвоение в `frame_id_of`). Стоит сбрасывать `context_ref.frame_id.set(0)` в `run()` — чтобы стек-трейс/дебаггер видели «свежий» кадр. Не блокер.
- `script_or_module_without_function`/`realm_without_function` не используются при `function.is_some()`.

## 5. discard JIT (Gemini HIGH) — не подтверждается
- `Executable::discard_jit_code` (`jit/code.rs` 1111–1127) снимает entry из JIT-таблицы (`table.set_entry(slot, None)`) и ставит `CompileState::Discarding`; **`Gc<Executable>` не подменяется**; при следующем `run_executable` `enter_jit_code_at` вернёт None → штатный интерпретатор. `detach_discarded_jit_code_if_unused` смотрит только live execution contexts; наш неактивный кадр не считается JIT-активным (runs_jit_code сбрасывается в run()).
- `flush_executable` (`shared_function_instance_data.rs` ~688–720) — только из sweep-колбэка для executable, который **уже мёртв** («which no one else holds»); пока `comparefn`/`executable` достижимы, его не вызовут. Сценария «Executable подменили новым Gc» не нашли.
- Остаётся тест: discard JIT посреди сортировки (инвалидация/`gc()`); плюс проверить, что `run_executable` с detached JIT корректно уходит в интерпретатор.

## 6. Что реально делаем до merge
1. `debug_assert_eq!(vm.interpreter_stack().top.get(), frameless.frame_end)` в `Drop` (сохранить `frame_end` после `allocate`); при желании `debug_assert` ключевых полей.
2. Сбросить `frame_id = 0` в `run()` (и, если нужно, `script_or_module_without_function`/`realm_without_function` — не используются при function).
3. **Убрать файловый I/O** `q2_frameless_enabled()`/`q2_frameless_log_once()` из релизной ветки (заменить на системный property/preference или убрать после A/B) — Gemini прав, это прототипный хак.
4. **Стресс-тесты** (на устройстве, флаг ON): (a) GC внутри компаратора и в `valueOf`; (b) вложенный `sort` + throw на глубине + catch + ещё sort; (c) default/rest/destructuring params (`(a=1,b=2)=>…`, `([a=1]=[],…)=>…`); (d) discard JIT посреди сортировки; (e) 3–5 повторов каждого. Плюс `r22-sort` 63/63, 13 стр 744/0, stress 25/25.
5. **Test262 full** (обязательный гейт) + подмножества `built-ins/Array/prototype/sort/*`, `built-ins/TypedArray/prototype/sort/*`, `language/expressions/arrow-function/*`, `functions/*` (default/rest, strict/sloppy this).
6. Решение о merge — после Test262 + стрессов; блокеров в коде не найдено, но два «высоких» требуют эмпирического подтверждения.

**Итог для ответа Gemini:** спасибо, ревью полезное; по коду оба blocking не подтверждаются (GC не сканирует неактивный кадр; LIFO при вложенном sort соблюдается, generator/async отсекаются `FunctionKind::Normal`); `Value::EMPTY` — как в свежем кадре, менять не надо; discard JIT не подменяет `Executable`; реально возьмём debug-assert/frame_end, `frame_id=0`, удаление файловых флагов, GC/discard/default-param стрессы и Test262 full.
