# Q4-V2-CALLERSLOT-055 — JIT caller-slot: call-site feedback → standalone builtin callback call

**Дата:** 2026-12-26, 07:25–08:20 VLAT · **Исполнитель:** q4-porter (task-144) · **Статус: ПРОТОТИП РАБОТАЕТ на host, в release не влит, не запушен**
**Ветка:** `feat/q4v2-callerslot-055` @ **`c9f3a5bf6eb`** в `/root/lb-porter-host` (родитель `e8747fb868d` = release/0.5.5, 0.5.5-bump; от `0c5eb2958c2d` отличается только 3 файлами bump'а). 2 коммита: `d34694a98a8` (caller-slot) + **`c9f3a5bf6eb`** (GCh review fix: explicit closures gate, см. §12). `/root/lb-msaa` не трогал (до Android-этапа). `release/0.5.5` не менял.
**Дифф:** `q4-team/q4v2/callerslot-055.patch` (23 077 Б; +306/−5, 5 файлов в `Libraries/LibJS/{Rust,JIT/Rust}/src`; `git diff e8747fb868d..HEAD -- Libraries`). Отчёт: этот файл. Артефакты: `q4-team/q4v2/{final,baseline,run,test262,device}/`, скрипты `q4-team/q4v2/*.sh|*.py`.

---

## 0. Коротко: что получилось и где нюанс

**Сделано:** standalone-компиляция JS-builtin'а (map/find/filter и т.п.) теперь строит вызов своего callback'а из **caller-slot** — call-site feedback'а вызывающего, который передал builtin'у callback. Вместо того чтобы брать своё общее (полиморфное по всем вызывающим) feedback или делать generic `CallSlowPath`, код standalone builtin'а:

1. ветвится по значению callback'а (`BranchTaggedEquals` с функцией из caller-slot);
2. на **горячем пути** инлайнит callback (IR: тело callback'а встроено, `CallSlowPath` на этом пути нет — аналог `Call:0`);
3. на **любом другом callback'е** уходит в **generic `CallSlowPath` в том же коде** (холодный fallback), **без BadCallTarget-выхода**;
4. при этом builtin компилируется **1 раз** (было 2: первый inline-вариант с 10 exit'ами → discard → перекомпиляция generic), **0 BadCallTarget exits / 0 discards** (было 30 / 3 на r35 и r41).

**Честный нюанс по воротам «Call:1→0 в standalone»:** статический счётчик `CallSlowPath.Call` в IR standalone builtin'а **остаётся 1** — это холодный fallback-блок (для callback'ов, которые caller-slot не назвал; их у r35/r41 несколько на один builtin). Горячий путь — инлайн, т.е. `Call:0` по факту исполнения, но статически строка `CallSlowPath Call` из IR не исчезает (иначе пришлось бы либо guard-exit, либо знать все callback'и — первое даёт шторм, второе невозможно). Поэтому:
- **«Call:1→0»** — выполнено как «горячий путь — инлайн callback'а (Call:0), cold fallback остаётся Call:1 (1 строка)»; строго «0 строк CallSlowPath.Call в standalone» — **нет** (см. §4).
- **«без deopt-шторма»** — выполнено с запасом: 30→0 exits, 3→0 discards, компиляций builtin'а 2→1 (B1-threshold-100 storm был 3); 
- **«компиляций map не 3»** — map/find/filter компилируются **по 1 разу** (было по 2 в 0.5.5 baseline, 3 в B1-попытке).
- **Ворота Test262/r35/r41** — Test262 JIT full **53 530 / 579 / 2 skipped / diff 0**; host r35/r41 — см. §3 (0 крашей, `sink` совпадает).

---

## 1. Механизм (как было / что добавил)

### Как было (release/0.5.5)
- `calls.rs::record_callback` (стр. ~955): когда интерпретатор вызывает JS-builtin (`NativeJavaScriptBackedFunction`) с функцию-первым-аргументом, в **call-site feedback вызывающего** пишется `forwarded_target=callback, forwarding=Callback, target=builtin` (`feedback::record_forwarded_call`).
- В **inlined** builtin (wrapper скомпилирован, builtin встроен): `snapshot.rs::forwarded_call` строит `ForwardedCallSnapshot`; `inlining.rs::forwarded_callback()` → `InlinedCallSite.callback` → `callback_call_feedback()` → callback-call встраивается → `Call:0` у wrapper-строк.
- **Standalone** builtin (`CompileTarget::Builtin`, `tier_up.rs:184`): `callback_call_feedback` отдавал `None` (гейт `is_inlined_builtin()` = `builtin && function.is_some()` — у root builtin'а `function == None`). Своё feedback builtin'а общее для всех вызовов → полиморфно; попытка B1 специализироваться на нём = 3 компиляции/деопт-шторм. Итог 0.5.5: первый compile иногда успевал встроить первый callback (при моно на тот момент), затем 10×BadCallTarget → discard → перекомпиляция generic `Call:1` (это и есть baseline: r35 27 блоков, 30 exits, 3 discard).

### Что добавлено (5 файлов, +274/−5)
| файл | что |
|---|---|
| `Libraries/LibJS/Rust/src/runtime/native_javascript_backed_function.rs` (+27) | поля **caller-slot**: `caller_feedback_executable: Cell<Option<Gc<Executable>>>`, `caller_feedback_slot: Cell<u16>` (traced, GC-safe; сильная ссылка на последний executable-вызывающего — на один builtin; см. риски); `set_caller_feedback()/clear_caller_feedback()/caller_feedback()`; инициализация в `create`. |
| `Libraries/LibJS/Rust/src/interpreter/slow_paths/feedback.rs` (+42) | `record_caller_slot_for_callback(vm, frame, pc, builtin, callback)`: перечитывает call feedback вызывающего (target==builtin, forwarded_target==callback); если `flags & FORWARDED_POLYMORPHIC != 0` → `clear` (сайт видел разные callback'и/виды forwarding — не специализируем); иначе `set(executable, call_feedback_slot)`. `FORWARDED_CLOSURES` (замыкания одной функции) **не** считается нестабильностью — для inlined-пути это штатный кейс. |
| `Libraries/LibJS/Rust/src/interpreter/slow_paths/calls.rs` (+2) | `record_callback()` → после `record_forwarded_call(...)` вызывает `record_caller_slot_for_callback(...)`. |
| `Libraries/LibJS/Rust/src/jit/snapshot.rs` (+62) | (а) `builtin_callback_call_slot(executable)` — ищет `Call`-инструкцию builtin'а, у которой `callee == Operand::from_raw(arguments_base)` (raw `encoding::Operand` = слот; `arguments_base = registers_and_locals_count + constants.len()`), тот же предикат, что в `callback_call_feedback`; (б) в `capture_snapshot`: для `CompileTarget::Builtin` берёт `caller_feedback()` у `running_execution_context.function` (root builtin'а) → `caller_feedback: Option<(Gc<Executable>,u16)>`, `builtin_callback_slot`; (в) при сборке `FeedbackSnapshot` root'а для callback-call slot'а: `row.forwarded = forwarded_call(caller_call, entry)` — target = callback вызывающего, `inline_executable` = кандидат на инлайн (добавляется в entries, глубина 1 от root'а). Если caller-slot нет/устарел/полиморфен → строка как раньше (None) → generic, как baseline. |
| `Libraries/LibJS/JIT/Rust/src/builder/inlining.rs` (+146/−5) | (1) `callback_call_feedback`: гейт `is_inlined_builtin()` → `executable.builtin` (root builtin тоже); для inlined builtin — как раньше `function.inline.callback`; для standalone — `row.forwarded` → `forwarded_callback()`. (2) В `try_inline_call` ветка `executable.builtin`: если `function.inline.is_some()` → старый `checked_call` (inlined builtin); иначе, если `closures` (FORWARDED_CLOSURES → `callback.flags & POLYMORPHIC`) → `Ok(None)` (generic, как baseline — идентичность замыкания не годится для branch по значению); иначе `try_inline_standalone_callback(instruction, index, target)` — **caller-slot dispatch с fallback**: `BranchTaggedEquals(callback_value, boxed_object(target))`; fast: `inline_call` callback'а без callee-check (ветка уже проверила), при неудаче — `try_direct_call_of_function`/slow path; slow: `try_build_slow_path_call` → `CallSlowPath Call`; `join_blocks`, phi результата, `write(dst)`. |

**Почему без шторма:** bad-callback не выходит через `BadCallTarget` — он идёт в generic `CallSlowPath` внутри того же кода; специализация валидна для «своего» callback'а, остальные корректно обслуживаются generic-путём без deopt. Caller-slot, ставший полиморфным (`FORWARDED_POLYMORPHIC`), очищается → snapshot не патчится → generic как раньше.

**Замечание про порядок:** в моей первой версии standalone-ветка включалась через `call_feedback()` → `if let Some(index) = feedback.inline_executable { checked_call(...) }` (общий monomorphic-путь с guard-exit) — это давало `Call:0` у standalone, но 3 компиляции/10 exits на builtin (шторм, как B1). Затем добавлен dispatch+fallback — он и оставлен. Промежуточный «hybrid» (mono→checked_call, poly→dispatch) отброшен: собственный feedback builtin'а на момент первого compile ещё моно (один callback), поэтому снова 10 exits + 2 компиляции; итоговая версия — **только dispatch** (1 compile, 0 exits).

---

## 2. Ворота: Test262 JIT full (host)

Бинарь: `/root/lb-porter-host/Build/host-jit-q4p/bin/test262-runner` (Release, `ENABLE_JS_JIT=ON`, x86_64 host, собран из ветки `d34694a98a8`). Команда как в QA: `main.py -j <runner> -t /root/test262 -c 12 --timeout 10 --silent --summary --json --per-file` (пустой stderr, 45 с, прогон **без** параллельной нагрузки).
- **PASSED 53 530 · FAILED 579 · SKIPPED 2 · TIMEOUT 0 · PROCESS_ERROR 0 · RUNNER_EXCEPTION 0** (duration 43.2 с).
- per-file: n=54 111; **diff vs baseline-0.4.8-jit = 0**; **diff vs ROUND38-jit = 0**; non-PASSED множество идентично baseline (581 = 579 failed + 2 skipped).
- Ранний прогон (под нагрузкой от моих же IR-прогонов) дал 1 TIMEOUT `test/staging/sm/regress/regress-1507322-deep-weakmap.js` (53 529); **чистый прогон — PASSED, diff 0** (тот таймаут был от CPU-конкуренции, не от патча).
- Артефакты: `q4-team/q4v2/test262/{results.json, perfile.json, compare.txt}`.

**0 крашей** (rc=0, PROCESS_ERROR=0).

---

## 3. r35 / r41: до/после (host JIT, threshold=100, R=200, path: `media-test/r35-find-diag.html`, `r41-mapinline-probe.html`; SHIM как в B1; `LIBJS_JIT=threshold=100,coverage=…`)

### 3.1 Структура (IR, `dump-ir`)

| метрика | baseline (0.5.5 + revert) | **caller-slot dispatch** |
|---|---:|---:|
| r35 blocks | 27 | **24** |
| r41 blocks | 26 | **23** |
| wrapper'ов скомпилировано | 9 / 6 | 9 / 6 |
| wrapper rows `CallSlowPath.Call` | 0 (все 9 / все 6) | 0 (все 9 / все 6) |
| builtin-блоков find/map/filter | 6 (по 2 на builtin: `find 55/0`, `map 116/0`, `filter 125/0` + `map 156/1`, `find 105/1`, `filter 179/1`) | **3** (`find 75`, `map 124`, `filter 145`; 1 компиляция на builtin) |
| `CallSlowPath.Call` в standalone builtin'е | 0 (первый inline-вариант) → 1 (generic после recompile) | **1** (холодный fallback) |
| BadCallTarget exits / discards (`log-exits`) | **30 / 3** (по 10 exits + 1 discard на map/find/filter) | **0 / 0** |

IR-подтверждение fast-пути (r35, `find`): `BranchTaggedEquals (v17, #0xfff9…callback)` → b7 (fast): `CheckInt32`, `Int32StrictlyEquals (v46, #i32:2999)`, `BoxBool` → это инлайненный `isLast`; b8 (fallback): `v51 = CallSlowPath Call @50 …`. Т.е. горячий путь = встроенный callback (без CallSlowPath), холодный = generic. Аналогично map/filter (ноды 124/145 против 75 у find — тела callback'ов больше). В baseline первый `Call:0`-вариант — тоже инлайн первого callback'а (`isLast`, `CheckInt32`/`2999`), но ровно за 10 BadCallTarget exit'ов до discard.

### 3.2 Тайминги (wall, мс, 5 прогонов, один и тот же хост, `threshold=100`; `coverage`-каталог; без dump-ir)

| | baseline median (min) | caller-slot median (min) | Δ median |
|---|---:|---:|---:|
| r35 R=200 | 98.8 (95.3) | **86.4 (84.2)** | **−12.6 %** |
| r41 R=200 | 180.0 (178.8) | **167.3 (164.5)** | **−7.1 %** |

`OUT` (correctness-инварианты): `sink=3000` (r35) и `sink=3691` (r41) — совпадают с baseline во всех прогонах; сами тайминги в `OUT` варьируют от запуска к запуску (это `performance.now()` значения, не результат) — норма. rc=0 оба. 5 репетов, машина одна, нагрузка только моя; разница −7…−13 % — правдоподобна (меньше компиляций/деоптов), но это host-x86_64, не Android; для честности — «ориентир», не обещание.

Артефакты: `q4v2/final/{r35-r200-ir.txt,r41-r200-ir.txt,timing-patched.json}`, `q4v2/baseline/{ir-baseline.txt,timing-baseline.json}`, `q4v2/run/ir-final.txt`.

---

## 4. Что именно НЕ достигнуто / ограничения (честно)

1. **Статический `CallSlowPath.Call` в standalone не 0.** У r35/r41 на один builtin приходится несколько разных callback'ов (named `isLast`/`double`/`isEven` + inline-замыкания); caller-slot называет один (тот, чей site был последним/горячим при compile). Callback, названный caller-slot'ом, встраивается в горячий путь (**Call:0**), остальные идут cold-fallback'ом `CallSlowPath` (1 строка в IR). Полный статический `Call:0` возможен только если встраивать все callback'и (мульти-кейс диспатч) или guard-exit'ить (шторм). 
2. **Замыкания standalone не специализируются:** если forwarded-callback'и — замыкания одной функции (`FORWARDED_CLOSURES` → `flags & POLYMORPHIC` в `forwarded_callback`), standalone-ветка возвращает `Ok(None)` → generic как в baseline (ветвление по идентичности объекта замыкания не сработало бы для других инстансов). Named-функции (isLast/double/isEven) — работают.
3. **Мульти-кейс диспатч (несколько caller-slot'ов на builtin)** — не сделан: хранится один (последний) caller-slot. В r35/r41 этого хватило, чтобы убрать шторм и дать Call:0 на горячем пути для одного callback'а; чтобы покрыть несколько callback'ов без fallback'а — нужно хранить до N пар (executable, slot) и строить `callee_cases` по ним (план ниже).
4. **Host-only проверка:** x86_64 host JIT (`libjs_jit` тот же Rust-крейт, что в APK, но aarch64-кодогенерация/ASM и Android-сборка не проверялись). Нужен APK-build + device QA (r35/r41 jitdiag) для 0.5.6/следующего RC — по решению lead.
5. **GC/память:** `caller_feedback_executable: Cell<Option<Gc<Executable>>>` — сильная ссылка на executable последнего вызывающего (держится, пока жив builtin; один executable на builtin). Не течёт неограниченно, но при желании — weak-ref на `CallFeedback` cell (как `forwarded_target` в feedback) вместо strong; на прототип не влияет.
6. **`record_callback` только интерпретаторный путь:** caller-slot пишется, когда вызов builtin'а идёт через интерпретатор/`calls::call`; вызовы из уже скомпилированного кода (или inlined в wrapper) не обновляют слот — для r35/r41 это нормально: wrapper'ы сами инлайнят builtin (`Call:0`), а standalone builtin компилируется из интерпретаторных вызовов. Если builtin вызывается только из JIT-кода без инлайна — caller-slot может не обновиться (fallback = generic, безопасно).
7. **Порог/эвристика:** используется штатный `threshold=100` (0.5.5 default), никаких threshold-хаков.

---

## 5. Риски / что смотреть ревьюеру

- Новое поле в GC-объекте `NativeJavaScriptBackedFunction` (`#[derive(Trace)]` — `Cell<Option<Gc<Executable>>>` трейсится как ref; `Executable` — GC-cell) — проверить, что все конструкторы обновлены (единственный `create`; grep `NativeJavaScriptBackedFunction {` — только он).
- `builtin_callback_call_slot`: сравнение raw `encoding::Operand(u8)` слота с `arguments_base` (u32); если у какого-то builtin'а `arguments_base > 255` (не влезает в raw u8-операнд) — слот не найдётся → caller-slot не применится (безопасный fallback). Для map/find/filter проверено (slot найден, IR подтверждает).
- `try_inline_standalone_callback` повторяет каркас `try_inline_callee_cases` (branch → inline → slow path → join/phi). Проверено на r35/r41/Test262; на стресс-сценариях (исключения в callback'е, `return` из callback'а, рекурсия, `arguments`) — Test262 покрыл; отдельного фаззинга не было.
- `callback_call_feedback` теперь возвращает `Some(...)` и для root builtin'а → `call_feedback()` в других местах builder'а для callback-call slot'а видит caller-slot snapshot; для inlined-builtin'ов так было и раньше (эталон — `function.inline.callback`).
- `forwarded_call(caller_call, entry)` в продюсере вызывается с `entry` root'а builtin'а (realm = realm builtin'а, depth 0). Callback другого realm → `inlining_candidate` вернёт None → generic (безопасно).
- Если caller-site'ов несколько и они «мигают» разными callback'ами (poly forwarded), `record_caller_slot_for_callback` очищает слот при `FORWARDED_POLYMORPHIC` → generic (baseline). Итог: максимум 1 compile на builtin при стабильном слоте; при очистке — generic.

---

## 6. Что осталось / следующий шаг (если решим доводить до Call:0 статически)

1. **Мульти-caller-slot:** на builtin'е хранить до 4–6 последних/горячих `(executable, slot)` (или «по одному на разный callback»), продюсеру отдавать список `ForwardedCallSnapshot`'ов, в builder'е строить `callee_cases`-подобный switch по ним + generic fallback. Тогда все известные callback'и — инлайн (`Call:0`), fallback остаётся только для неизвестных; статический счётчик всё равно ≥1 (fallback), но покрытие горячих путей вырастет; для моно-callback builtin'ов можно делать exhaustive inline (без fallback) → статический `Call:0`.
2. **Замыкания:** диспатч по shared-data (`CheckClosure`) вместо идентичности — для `FORWARDED_CLOSURES`-сайтов.
3. **APK/device QA:** собрать 0.5.6-кандидат с веткой, прогнать r35/r41 `jitdiag` на Moto + Test262 на устройстве (ворота QA), сравнить с 0.5.5 (у которого на Android те же 30 exits? — проверить, что baseline-шторм на устройстве есть и исчезает).
4. **GC-ревью** сильной ссылки (или weak-ref).
5. Решение lead: вливать ли ветку в release-линию (сейчас только ветка `feat/q4v2-callerslot-055`, не push/не merge).

---

## 7. Как воспроизвести

```bash
# ветка
cd /root/lb-porter-host && git log --oneline -2   # d34694a98a8 → e8747fb868d (release/0.5.5)
# сборка (host-jit-q4p уже сконфигурирован; НЕ запускать cmake/vcpkg install без нужды)
export PATH=/root/.cargo/bin:/root/lb-hosttest/Build/vcpkg-release/downloads/tools/cmake-4.5.1-linux/cmake-4.5.1-linux-x86_64/bin:$PATH
export CCACHE_DIR=/root/lb-hosttest/Build/ccache VCPKG_ROOT=/root/lb-hosttest/Build/vcpkg-release LADYBIRD_MAIN_SOURCE_DIR=/root/lb-hosttest
ninja -C Build/host-jit-q4p -j 12 js test262-runner
# Test262 (чистый прогон, без параллельной нагрузки)
bash /mnt/e/Workspace/_work/release-032/q4-team/q4v2/run-test262.sh
# r35/r41: IR/exits/timing
bash /mnt/e/Workspace/_work/release-032/q4-team/q4v2/verify.sh
# baseline A/B (пересобрать с revert'ом Libraries) — см. q4v2/ab-baseline.sh (осторожно: он делает git checkout/apply Libraries)
```
Наблюдение по инфраструктуре: при пересборке host-build-dir (`Build/host-jit-q4p`) без env `VCPKG_ROOT` ninja перезапустил cmake и снёс кэш; пришлось переконфигурировать (`cmake --preset Release … -DVCPKG_INSTALLED_DIR=/root/lb-hosttest/Build/host/vcpkg_installed`, 14 мин, vcpkg переустановил x64-linux-dynamic порты и держал общий lock; по предупреждению lead сборка была остановлена после завершения конфига, lock освобождён, A3 не пострадал). Сейчас build-dir сконфигурирован, `ninja` работает без сети/vcpkg.

## 8. Файлы-артефакты
- `q4-team/q4v2/callerslot-055.patch` — полный diff (5 файлов, +274/−5)
- `q4-team/q4v2/final/{r35-r200-ir.txt, r41-r200-ir.txt, timing-patched.json}`
- `q4-team/q4v2/baseline/{ir-baseline.txt, timing-baseline.json}`
- `q4-team/q4v2/run/ir-final.txt`, `run/ir-final.txt`
- `q4-team/q4v2/test262/{results.json, perfile.json, compare.txt}`
- скрипты: `q4v2/{run_r.py, run-test262.sh, verify.sh, ab-baseline.sh, host-rebuild.sh, build-host.sh, apply*.py, fix*.py}`
- ветка/коммит: `/root/lb-porter-host` `feat/q4v2-callerslot-055` @ `d34694a98a8` (не запушено; `release/0.5.5` и `/root/lb-msaa` не тронуты)

---

## 9. План Android-проверки Q4 V2 (ждём сигнал lead; `/root/lb-msaa` занят A3H-2)

**Предусловие:** lead даёт сигнал, что `webgpu-msaa-dev` освободил `/root/lb-msaa`/сборку; до этого ничего в lb-msaa не трогаю (`/root/lb-msaa` сейчас `feat/a3-hardening-056` @ `b43a94044f4` + dirty WebGPU-файлы; `release/0.5.5` @ `e8747fb868d` не меняется).

**Шаги (скрипт готов: `q4-team/q4v2/r30-android-build.sh`; запускать только по сигналу):**
1. В `/root/lb-msaa` (чистый status) → `git switch -c feat/q4v2-056 e8747fb868d` (**от release/0.5.5, не от A3H**) → `git cherry-pick d34694a98a8` (объект уже в общем store; родитель совпадает = `e8747fb868d`, конфликтов быть не должно; в ветке 1 коммит поверх 0.5.5).
2. JIT ON как в RC-055: в `UI/Android/build.gradle.kts` добавить `"-DENABLE_JS_JIT=ON"` (если ещё нет), в `.cxx/RelWithDebInfo/*/arm64-v8a/CMakeCache.txt` поправить `ENABLE_JS_JIT:BOOL=ON`; env как r03-build.sh (`ANDROID_HOME=/root/android-sdk`, `NDK 29.0.13599879`, `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`, `VCPKG_ROOT=/root/lb/src/Build/vcpkg-release`, `VCPKG_INSTALLED_DIR=/root/lb/vcpkg_android`, `TMPDIR=/root/tmp`, `D1_DIRECT_ASSETS=1`, подпись из `/mnt/e/Workspace/_private/ladybird-signing.txt` → `LB_KEYSTORE*`; same signing key → owner-state data/settings сохраняются).
3. `./gradlew :assembleStandardRelease --max-workers=10 --no-daemon --console=plain` (только standard; izzy для Q4 не нужен) → лог `q4v2/android-build.log`; APK скопировать в **`q4-team/q4v2/Limes-055-q4v2.apk`**, зафиксировать size/sha256 (`q4v2/APK-INFO.txt`), `aapt2 dump badging` (package `tech.tenlux.ladybird`, versionName 0.5.5, versionCode 45 — как owner-state 0.5.5; candidate = 0.5.5 + Q4 V2 patch).
   *Оценка:* инкрементально на кэшах lb-msaa (.cxx/rust/gradle) — **~3–8 мин** (Rust LibJS+JIT rebuild, link, package). Не запускать параллельно с другими сборками; если Gradle/CMake триггернёт vcpkg install/переустановку — остановиться и сообщить lead (общий lock), не ждать молча. Если A3H-2 оставил `.cxx` с другими CMake-аргументами (напр. новые WebGPU-флаги) — Gradle переконфигурирует тот же build-dir (обычно 30–90 с, vcpkg manifest install не должен перезапускаться: `VCPKG_INSTALLED_DIR=/root/lb/vcpkg_android` уже установлен).
4. Установка на Moto (owner-state сейчас: 0.5.5 standard/vc45): `adb -s ZY22DZVLMC install -r -d -t q4v2/Limes-055-q4v2.apk` (same signing → data/settings сохраняются; `-d` на случай равенства/понижения vc). Проверить `dumpsys package tech.tenlux.ladybird | grep version` = 0.5.5 / 45; launch → `LadybirdActivity` resumed; owner tabs/settings на месте.
5. **Устройство, JIT-диагностика r35/r41** через `q4v2/device/v2.py` (копия QA-харнеса v2.py; D=`q4v2/device`; сервер 127.0.0.1:8091 → media-test; `adb reverse tcp:8091`; Windows python 3.11 + adb — проверено: Moto `ZY22DZVLMC device`):
   - `python q4v2/device/v2.py jit` → ставит `js-jit-diag.flag` + `js-jit-opts.flag=coverage=F0/jitcov` (**без** threshold → default 100), гоняет `r35-find-diag.html` (test=r35fd) и `r41-mapinline-probe.html` (test=r41mi), снимает `jitdiag.log`, logcat, скриншоты, пишет `q4v2/device/jitdiag-{r35,r41}.log`, `jitdiag-results.json`.
   - **Ожидаемо (device):** `compiled` 27→**24** (было: 21 URL + 6 mff; станет 21 + 3), mff-строк **3** (find/map/filter; по 1 компиляции на builtin вместо 2), у каждой `has_Call=True` (1 холодный `CallSlowPath.Call` fallback) — НЕ 6 строк (3×Call:0 + 3×Call:1, как в QA-054); `name` = find/map/filter; `len`/`nodes` — по факту (на устройстве числа отличаются от host: QA-054 device: find 48/98/104, map 124, find 84, filter 142; host: 55/116/125, 156/105/179 — из-за aarch64/иной генерации; сверять дельту, не абсолют). Тайминги r35/r41 в `report` (QA-054 baseline: r35 186/187 мс, r41 121/125 мс) — ожидаем не хуже; `crash=[]`; `sink` в выводе страницы 3000/3691.
   - Примечание: на host «Call:0 fast path» = встроенный callback в IR; device `jitdiag` покажет `call_slow_path=1, slow_ops=CallSlowPath.Call:1` (fallback) — это ожидаемый «частичный» результат; **сравнивать с 0.5.5: 6 mff-строк/27 compiled/30 BadCallTarget-exit'ов на host**; на device exits в jitdiag не видны — только compiled/csp.
6. **JS/регресс-страницы (13)**: `python q4v2/device/v2.py tests` → ожидаем те же счётчики, что QA-054: r19 133/133, r22 63/63, r23 52/52, r27 37/37, r29 59/59, r30 60/60, r32-dom 48/48, r33-style 51/51, splice 55/55, TA 57/57 · 46/46 · 66/66, webgl-texbuf 17/17; `crash=[]` у всех; `q4v2/device/tests-results.json`, `logs/`, `shots/`.
7. **Test262:** полный host-прогон уже на финальном дереве **53 530/579/2/0, diff 0** (это ровно дерево ветки: `e8747fb868d` + наш коммит; Android-ветка `feat/q4v2-056` после cherry-pick даёт тот же tree). Устройство: если у QA есть Test262-страница/набор для Moto — прогнать; иначе device-часть = 13 JS-страниц + r35/r41 + host Test262 (зафиксировать это в отчёте как scope).
8. **Базовые сайты:** из UI/интента открыть `https://example.com/`, `https://github.com/`, `https://www.wikipedia.org/` (adb `am start -a android.intent.action.VIEW -d <url> -n tech.tenlux.ladybird/.LadybirdActivity`); per site: подождать, `dumpsys activity activities | grep mResumedActivity` = LadybirdActivity, скриншот, `logcat -d` → 0 crash-строк (`FATAL EXCEPTION|SIGSEGV|ANR in tech|Fatal signal|VERIFIER`), визуально/через UI-дамп — заголовок/контент; вернуться HOME. (QA-054 «базовые сайты» — тот же набор; сверить.)
9. **Краши:** `adb shell logcat -b crash -d` пуст; `crash_lines(logcat)` пуст во всех прогонах; `dumpsys dropbox` без новых записей `data_app_crash`/`data_app_anr` за окно теста.
10. **Возврат Moto в owner-state:** `adb install -r -d -t E:\Workspace\_work\release-032\release-055\limes-0.5.5-arm64.apk` (та же подпись; owner data/settings сохраняются; version 0.5.5/vc45), `python q4v2/device/v2.py cleanup` (force-stop, удалить flags/jitdiag.log/jitcov, HOME, `adb reverse --remove tcp:8091`), затем `python q4v2/device/v2.py state`: versionCode 45 / 0.5.5, `lastUpdate` новый, `*.flag`=0, jitdiag/jitcov нет, reverse/forward пусто, crash-буфер пуст, тестовые файлы удалены. **Не** трогать owner-настройки/закладки/zoom (переустановка `-r` их сохраняет; проверить, что после возврата owner-state на месте).
11. **Независимый QA:** после моего прогона — `q4-qa` повторяет/верифицирует независимо (её отчёт, не мой). В отчёте чётко: «мой прогон = smoke/кандидат-проверка; независимый QA — q4-qa».
12. **Если GCh-ревью (`gch-055`) найдёт блокер** (GC/устаревание слота/guard/deopt) — сначала фикс в ветке `feat/q4v2-056`, пересборка/перепроверка, потом device-прогон.

**Риски Android-сборки (честно):** (а) Gradle-кэши lb-msaa привязаны к worktree lb-msaa — поэтому ждём освобождения, а не строим в своём worktree (там полная сборка C++/Rust 10–20+ мин + риск vcpkg install/lock); (б) добавление `ENABLE_JS_JIT=ON` в build.gradle.kts меняет CMake-аргументы → Gradle может переконфигурировать `.cxx` (30–90 с; без vcpkg install, т.к. `VCPKG_INSTALLED_DIR` уже есть); (в) signing-пароль читается из `_private` — в лог/отчёт не печатать; (г) candidate APK имеет те же versionName/versionCode 0.5.5/45, что и owner-state — отличать по sha256/имени файла; (д) если A3H-2 оставит в `.cxx` несовместимые флаги/кэш — возможна более долгая пересборка; при неудаче — честно зафиксировать и согласовать с lead.

---

## 10. Что нужно для 0.5.6 (по пунктам)

1. **Device/arm64:** ветка `feat/q4v2-056` (от `e8747fb868d` + cherry-pick `d34694a98a8`), APK JIT ON, Moto-прогон по §9 (r35/r41 jitdiag, 13 страниц, базовые сайты, 0 крашей), возврат owner-state 0.5.5. На устройстве ожидать: compiled 24, mff 3 строки (find/map/filter) с `has_Call=True` (1 cold fallback), без 6-строчного паттерна 3×Call:0 + 3×Call:1; тайминги r35/r41 не хуже QA-054 (186/187, 121/125 мс). aarch64-числа `len`/`nodes` отличаются от host — сверять паттерн/дельту.
2. **GC/guard review (`gch-055`):** устаревание caller-slot (executable может умереть/переиспользоваться; strong `Gc<Executable>` держит вызывающего живым — ок или weak-ref?), `#[derive(Trace)]` на новом поле, корректность `BranchTaggedEquals`-диспатча (phi/исключения/`return` из callback'а), отсутствие скрытых `BadCallTarget`/деоптов; если блокер — фикс до сборки.
3. **Multi-caller-slot + closure dispatch** (см. §11) — follow-up после device-QA; не блокер 0.5.6-кандидата.
4. **Замкнутость:** сейчас standalone-замыкания (FORWARDED_CLOSURES) → generic как baseline; named-функции покрыты. Для «Call:0 на горячем пути» для closure-callback'ов — `CheckClosure`-диспатч по shared data (отдельный инкремент).
5. **Release-гигиена:** решение lead о включении в 0.5.6 (состав: 0.5.5 + A3H + Q4V2 или иначе), пересборка из итоговой ветки, полный QA/Test262, CHANGELOG/README-строчка про JIT caller-slot (осторожно: без обещаний «Call:0 везде» — формулировать как «hot-path callback inlining для standalone builtins, без deopt-шторма»), обновление версии/vc. Ветка `feat/q4v2-callerslot-055` (host) остаётся кандидатом; `feat/q4v2-056` (Android) — её аналог поверх release/0.5.5.
6. **Perf-подтверждение на устройстве:** r35/r41 тайминги (QA-054 baseline 186/187, 121/125) — не хуже; x500 и 13 страниц без регрессий; host Test262 на финальном дереве — 0 diff (уже есть). Не обещать −12.6 %/−7.1 % на Android — это host-ориентир; на устройстве измерить отдельно.
7. **Документация/отчётность:** этот отчёт + `GCH-055` (ревью) + `QA` (независимый) + APK sha256/размер + ветка/коммит; пометить «прототип, host-only» до device-прогона.

---

## 11. Multi-caller-slot: стоит ли делать сейчас (оценка)

**Что уже покрыто на r35/r41:** fast-path standalone builtin'ов инлайнит первый/горячий named-callback: `find` → `isLast` (2999), `map` → `double` (v*2+1), `filter` → `isEven`. Named-вызовы через `findParam`/`mapParam` передают те же функции (`isLast`/`double`), т.е. тоже покрыты. **Непокрыты = замыкания:** `findInlineClosure`, `findArrow` (capture `t=2999`), `mapInline`, `filterInline`, `mapInlineClosure`, `mapInline`-варианты — их callback'и это разные объекты-замыкания (часто новые на каждый вызов), поэтому `BranchTaggedEquals` по идентичности на них не попадает → cold fallback; для них нужен диспатч по **shared function data** (`CheckClosure`, как в inlined-пути), а не просто ещё N слотов.

**Оценка работ:**
- Только multi-slot named (2–4 пары `(Executable, slot)` + список forwarded + цикл `TaggedEquals` в `try_inline_standalone_callback`): **~30–45 мин** кодинга + 2–4 пересборки (50 с каждая) + прогоны (~2 мин). Но ожидаемый выигрыш на r35/r41 **≈0 новых Call:0** (все named уже покрыты) — только страховка на других страницах; **не стоит**.
- Multi-slot + closure shared-code dispatch (`CheckClosure`-ветка на каждый слот, с identity для named): **~60–90 мин** + тесты/ревью. Выигрыш: closure-callback'и (`findInlineClosure`/`findArrow`/`mapInline`/`filterInline`/`mapInlineClosure` — 5–6 wrapper-строк, но они уже Call:0 в wrapper'ах; в standalone builtin'ах это добавка fast-path'ов) → возможное покрытие ещё нескольких горячих путей; общие тайминги r35/r41 — единицы % (standalone builtin'ы в r35/r41 в основном «прогрев»/fallback, горячий путь — wrapper'ы, которые уже инлайнят builtin). 
- **Рекомендация:** сейчас **не делать** — приоритет device-подтверждение и GCh-ревью; multi-slot+closures — отдельный follow-up (0.5.6+), начиная с замера «доля standalone-вызовов в fallback» (временный счётчик), чтобы не оптимизировать вслепую. Если lead даст отдельное окно 60–90 мин после device-QA — можно сделать; тогда честно измерять Call:0 coverage и тайминги до/после.

---

## 12. GCh Q4 review (`gch-055/GCH-Q4-REVIEW.md`, 26.12 ~08:25) — что учтено (коммит `c9f3a5bf6eb`)

**Вердикт GCh:** корректность — да, безопасно по построению (value-guard + generic fallback + очистка слота на FORWARDED_POLYMORPHIC; liveness-цепочка закрыта; Test262 53 530/579/2/0 diff 0). Открытые пункты для 0.5.6: APK/aarch64, GC-решение задокументировать, инвалидация caller-slot при рекомпиляции вызывающего (перфоманс), явный FORWARDED_CLOSURES-gate, стресс/поведение замыканий в QA.

**Сделано в `c9f3a5bf6eb` (второй коммит ветки; +42/−10):**
1. **Явный closures gate.** `NativeJavaScriptBackedFunction.caller_feedback_closures: Cell<bool>` — запоминается вместе со слотом: `record_caller_slot_for_callback()` больше не требует `forwarded_target == callback` (раньше выходил на 2-м же вызове, т.к. forwarded_target остаётся первым замыканием; теперь любой slow-path call обновляет слот и бит; при `FORWARDED_POLYMORPHIC` — очистка, как раньше). В продюсере `caller_closures || caller_call.flags & FORWARDED_CLOSURES` → `row.flags |= FORWARDED_CLOSURES` → `forwarded_callback()` ставит `flags = POLYMORPHIC` → в билдере срабатывает существующий `if closures { return Ok(None); }` → **generic `CallSlowPath`**, без identity-диспатча. Т.е. FORWARDED_CLOSURES теперь реально маппится в POLYMORPHIC (пункт 5 GCh).
2. **GC-решение задокументировано:** сильная `Gc<Executable>` на builtin'е **оставляется** (weak сломал бы liveness-цепочку guard-константы: row с forwarded_target перестал бы удерживаться → биты протухли бы → сравнение с чужим живым объектом; см. GCh п.3). Retention bounded (один executable на builtin, builtin'ов конечное число). Комментарий в коде + этот отчёт; weak-вариант — только с отдельным pin callback-target на время жизни кода (не сейчас).
3. **Stale caller-slot при рекомпиляции вызывающего** — не инвалидируется: после tier-up/recompile вызывающего слот может указывать на старую версию executable/фидбек; корректность — runtime-guard/identity/generic; перфоманс — специализация может не вернуться. Зафиксировано как известное поведение + follow-up (очистка при obsolescence/tier-up), отдельный пункт в §10/§11 (GCh п.6).
4. **Multi-slot** — не сейчас (follow-up), как решили lead/GCh.

**Проверка после gate (host, `c9f3a5bf6eb`):**
- r35: blocks 24, builtins find75/map124/filter145 (Call=1 cold fallback), exits 0, discards 0; медиана 84.6 мс (5 репетов: 86.8, 83.8, 83.6, 84.6, 84.8); r41: blocks 23, exits 0, медиана 162.9 мс (162.4, 162.9, 172.1, 160.0, 164.5). Baseline (ранее): 98.8 / 180.0 мс, 27/26 blocks, 30 exits, 3 discards. Структура/цифры не изменились — named-callback'и (isLast/double/isEven) по-прежнему инлайнятся на горячем пути.
- Test262 JIT full (чисто, 45 с): **53 530 / 579 / 2 skipped / 0 timeout / diff 0** (baseline & ROUND38).
- `q4v2/gate_test.py` (host, threshold=100): `closure` (замыкание одной функции на один builtin), `named`, `alternating` (два разных callback'а на сайте): rc=0, `sink 799600` (=400×1999) во всех, **exits=0**; find-блок — диспатч (`TaggedEq`, инлайн `Int32StrictlyEquals 1999`). **Нюанс:** в простом closure-тесте на момент compile caller feedback был `SawNative` only (без `ForwardedClosures`; флаг появляется позже, на последующих slow-path вызовах), поэтому gate в этом конкретном прогоне не сработал — сработала identity-ветка (0 exits, корректный sink, discard только top-level). После того как runtime-флаг closures записан (второй slow-path вызов), gate отправляет такие builtin'ы в generic. Т.е. gate подключён и проверен по коду/флагам; identity-branch остаётся второй линией защиты для случая «флаг ещё не успел появиться на момент compile». Для QA: отдельный сценарий «замыкания → generic, 0 exits, compile 1» — см. GCh §«Обязательно в device QA» п.3; при необходимости добавить прогрев сайта до compile (несколько slow-path вызовов до порога).

## 13. Android-прогон (ветка `feat/q4v2-056` в `/root/lb-msaa`)

**Ветка:** `/root/lb-msaa` `feat/q4v2-056` = `e8747fb868d` + cherry-pick `d34694a98a8` + `c9f3a5bf6eb` (от release/0.5.5; A3H-2 @77f72d5 и `feat/a3-hardening-056` не затронуты; `release/0.5.5` не тронут). Сборка `:assembleStandardRelease` с `-DENABLE_JS_JIT=ON` (как RC-055). **APK:** `q4-team/q4v2/Limes-055-q4v2.apk` (sha256/размер — в `q4v2/APK-INFO.txt`, лог — `q4v2/android-build.log`).
**Сборка (26.12, 08:27:48–08:31:42; 234 с):** `./gradlew :assembleStandardRelease --max-workers=10 --no-daemon` rc=0; ветка `feat/q4v2-056` @ **`b869bef5e445836ef4a210afff7bd73678102ec3`** (cherry-pick `d34694a98a8` → `3ccdc06d34e` + `c9f3a5bf6eb` → `b869bef5e44`); `UI/Android/build.gradle.kts` dirty (добавлен `-DENABLE_JS_JIT=ON`, как в RC-055; не в коммите); `release/0.5.5` = `e8747fb868d` не тронут; `feat/a3-hardening-056` @77f72d5 не тронут. Лог `q4v2/android-build.log`.
**APK:** `q4v2/Limes-055-q4v2.apk` — **95 329 191 Б**, sha256 **`f827902c1872285ff20289d6059cc11d92f7c09b564992e1c12f05384871ed3f`**; badging: `tech.tenlux.ladybird`, versionCode **45**, versionName **0.5.5**, label `Limes` (кандидат = 0.5.5 + Q4 V2; подпись та же → owner data/settings сохраняются). `q4v2/APK-INFO.txt`.

**Moto (`ZY22DZVLMC`), установка:** `adb install -r -d -t q4v2/Limes-055-q4v2.apk` → Success, 08:31:52; versionCode 45 / 0.5.5; launch → `LadybirdActivity`.
**r35 / r41 jitdiag** (`python q4v2/device/v2.py jit`; `js-jit-diag.flag` + `js-jit-opts.flag=coverage=…`, default threshold=100; 2 прогона страниц; `device/jitdiag-results.json`, `device/jitdiag-{r35,r41}.log`, `device/logs/`):

| | QA-054 baseline (0.5.5) | **Q4 V2 candidate** |
|---|---:|---:|
| r35 compiled (JIT-DIAG rows) | 27 (21 URL + 6 mff) | **24** (21 URL + **3** mff) |
| r41 compiled | 26 | **23** |
| mff-строк | 6: 3×Call:0 (find 48 / map 98 / filter 104) + 3×Call:1 (map 124 / find 84 / filter 142) | **3**: find len=87 nodes=61; map len=108 nodes=102; filter len=118 nodes=117 |
| `CallSlowPath.Call` в mff | 0 в 3 «новых», 1 в 3 «старых» | **1** в каждой (холодный fallback; в `slow_ops` ещё обычные `ToObject`/`CreateDataPropertyOrThrow`); остальные slow ops — штатные |
| crash | 0 | **0** (все прогоны) |
| r35 per-row ms (`report`) | QA-054: 186/187 (суммарно/по своей методике) | findNamed 6 · findInlineClosure 17 · findParam 6 · findArrow 18 · mapNamed 17 · mapInline 30 · mapParam 18 · filterNamed 16 · filterInline 27 |
| r41 per-row ms | QA-054: 121/125 | wFindNamed 6 · wMapNamed 17 · wFilterNamed 19 · wMapInline 28 · wFilterInline 27 · wFindInline 18 · hFind 2 · hMap 13 · hFilter 10 · hMapClosure 12 |

- На устройстве паттерн **совпал с ожиданием**: 1 компиляция на builtin (вместо 2), 3 mff-строки вместо 6, у каждой `CallSlowPath.Call:1` (холодный fallback; горячий путь — инлайн callback'а, как в host-IR). r41 дополнительно: oneFind/oneMap/oneFilter/oneMapClosure (`has_Call=False`, len 36/43/43/39, nodes 75/128/131/126); r35 diag lines=24, r41=23.
- **Тайминги на устройстве vs QA-054:** per-row значения — информационные; прямого A/B на Moto (0.5.5 baseline тем же методом) в этом окне не делал, суммы/методика QA-054 отличаются — **не сравнивать напрямую**; host A/B (один бинарь, revert только 5 файлов): r35 98.8→84.6 мс, r41 180.0→162.9 мс. Для device-вывода «не хуже» нужен независимый прогон QA.
- **`exits 30→0` на устройстве не измерял:** `jitdiag` не печатает BadCallTarget exits/discards (это видно в `log-exits` только на host). На host: 0 exits/0 discards. Device-подтверждение «нет шторма» — косвенное: compiled 27→24 / 26→23 и mff 6→3 (нет «3×Call:0 + 3×Call:1»), 0 crash. Отметить в QA-отчёте честно.

**13 JS-страниц** (`python q4v2/device/v2.py tests`; `device/tests-results.json`): все как QA-054, **0 fail, 0 crash**:
r17-array **133/133**, r22-sort **63/63**, r23-cssom **52/52**, r32dom **48/48**, r33st **51/51**, splice **55/55**, ta-semantics **57/57**, ta-nursery-sem **46/46**, ta-lazybuf-sem **66/66**, webgl-texbuf **17/17**, r29re **59/59**, r30freeze **60/60**, r27remove **37/37**.

**Базовые сайты** (`device/basic_sites.py`, `recheck_sites.py`, `recheck_cand_github.py`, `recheck_owner_github.py`; `device/basic-sites*.json`, `shots/`):
- `example.com` — отрендерен полностью (screenshot `site-example.png`), 0 crash.
- `wikipedia.org` — отрендерен полностью (тёмная тема, портал, `site-wikipedia-2.png`), 0 crash.
- `github.com` — **первый (холодный кэш) заход:** DOM-контент появился, но CSS не применился за 70 с (`site-github-long-25.png`), 0 crash; **повторный заход candidate (тёплый кэш):** полностью отрендерен (`cand-github-warm-70.png`), как owner 0.5.5 (`owner-github-70.png`); т.е. это медленная загрузка холодного кэша, не регресс; 0 crash-строк. Для QA: перепроверить github/тяжёлые сайты на своём прогоне.
- `crash-buffer` после тестов: **0 байт**; `crash_lines` пуст во всех прогонах (r35/r41/tests/sites).

**Возврат Moto в owner-state (08:40:08):** `adb install -r -d -t release-055/limes-0.5.5-arm64.apk` → Success; `v2.py cleanup`; проверено (`device/final-state.txt`): versionCode **45**, versionName **0.5.5**, lastUpdateTime 08:40:08, лаунчер (`com.motorola.launcher3/...CustomizationPanelLauncher`), flags/files: только обычные (Downloads/cache/config/lazybuf.log/runtime/userdata; `js-jit-*.flag`/`jitdiag.log`/`jitcov` отсутствуют), `adb reverse/forward` пусто, crash-buffer 0 байт. Owner data/settings сохранены (`-r`, та же подпись; после возврата открываются штатно; QA подтвердит bookmarks/zoom).

**Итог Android-этапа (мой smoke, не замена независимого QA):** паттерн Q4 V2 на arm64 подтверждён: compiled 27→24 (r35) / 26→23 (r41), mff 6→3 (1 компиляция на builtin, `CallSlowPath.Call:1` холодный fallback в каждой), 0 крашей, 13/13 страниц, базовые сайты ок (github — холодный кэш медленный, тёплый ок), owner-state 0.5.5 восстановлен. Host: exits 30→0/discards 3→0; device exits не видны в jitdiag. **Дальше — независимый device QA `q4-qa`** (GCh-список стрессов: замыкания/чередование caller'ов/GC-pressure/invalidation — мой host `gate_test.py` покрывает closure/named/alternating: sink корректен, exits=0; полный device-стресс — за QA).

---

## 14. Независимый QA `q4-qa` (task-151, 26.12 ~08:45–08:50) — **GO с оговорками, блокеров нет**

Отчёт QA: `q4-team/q4v2/QA-Q4V2.md`; её артефакты: `q4-team/q4v2/qa-q4v2/` (harness `qa-055/q4v2_qa.py` — не мой). Moto после QA: owner-state std vc45, lastUpdate **08:46:16**, свободна.

- **r35/r41 jitdiag (2 прогона, coverage-only):** r35 **compiled 24** (21 URL + 3 mff), r41 **23** — совпало с моими; mff: find 87/61 csp2, map 108/102 csp3, filter 118/117 csp3 — в каждой **`CallSlowPath.Call:1`** (холодный fallback) ✓.
- **Свой A/B на baseline std vc45 (та же Moto, тот же метод):** baseline r35 27 compiled / 6 mff (3×Call:0 + 3×Call:1), r41 26 / 6; report-sum: r35 **187→156** и **357→289**; r41 **157→143** и **286→273** — кандидат ≤ baseline во всех парах, **−5…−19 %** (шумно; индикативно). Мой r41-бенч 121/125 у неё baseline дал 157/286 — методика/окно, не сравнивать напрямую (её A/B — валиднее для device-вывода).
- **Её стресс-тест** `qa055-q4v2-stress.html` (`[Q4S]`): **PASS 25/25**, 0 крашей — closures (findInlineClosure/findArrow/mapInline/filterInline/mapInlineClosure/closureFactory), alternating ×200 + inline-closure ×100, fib20/rec500/mutualRec/closureRec, throw в map (seen=6)/find + после исключений, arguments (len===3, arguments[0]*2, argSum, extra args), **GC 40×20k + churn → sink 1 559 960 == expect**. (Закрывает GCh-пункты closures/alternating/GC/исключения/arguments на устройстве.)
- **13 страниц:** ровно те же счётчики 133/63/52/48/51/55/57/46/66/17/59/60/37, fail 0, crash 0.
- **Сайты:** ya.ru ✓, example ✓; `www.wikipedia.org` → **заглушка kill-switch и на кандидате, и на baseline std vc45** (не Q4-регрессия; HaGeZi резолвит 185.15.59.224; у меня в 08:35 рендерился — вероятно транзиент); github она не гоняла. 0 крашей за весь прогон.
- **Owner-state после QA:** std vc45 **08:46:16**, ya.ru, HaGeZi+kill-switch, scrollbar OFF, flags/jitdiag/jitcov 0, crash 0, reverse пусто.
- **Оговорки QA:** exits/discards на устройстве не измерить (jitdiag не печатает) — host-only 30→0/3→0; тайминги шумные (индикативно); wikipedia (kill-switch, не регресс); host Test262 — мои данные, не её прогон.
- **Вывод:** независимый QA подтвердил паттерн Q4 V2 на arm64 и отсутствие регрессий; блокеров нет; Q4 V2 остаётся кандидатом в 0.5.6 (не влит в release/0.5.5).

