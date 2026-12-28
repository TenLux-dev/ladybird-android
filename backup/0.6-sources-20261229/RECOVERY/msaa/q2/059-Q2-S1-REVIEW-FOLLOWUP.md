# 059-Q2-S1-REVIEW-FOLLOWUP — Q2 S1 после Gemini-ревью: hardening + стрессы + Test262 full → **GO (merge-кандидат Q2; НЕ в 0.5.10)**

**Дата:** 28.12.2026 23:55 – 29.12.2026 00:20 VLAT · **task-264** · Moto G60s (стрессы/гейты) + host Test262 (WSL `/root/lb-q4wave`, `Build/host-jit-q4w`) · Tecno не трогала.
**Ветка:** `feat/059-q2-frameless-hardening` от `feat/059-q2-frameless` @`a31cf434b276`; **коммит `75eb82d11c50ae77e86a388b6a8f4b74587ef8ea`** (не мержена; **НЕ в 0.5.10** — 0.5.10 идёт своей RC-веткой q4-jit).
**APK:** `Limes-059-q2-hard.apk` — **95 654 003 Б**, sha256 **`f80df9c8eb5802034678b3566ad8d1018c21d31b82adab9041d77d8391ed4afd`**, vc57 / `0.5.9-q2-frameless` (JIT ON). Сборка p428: `p428-build-q2-hard.sh`, `build-059-q2-hard.log`, 23:59:56–00:07:49 (473 с).

## 0. Итог / вердикт
- **Hardening сделан** (`abstract_operations.rs`, 1 файл, +~50/−30): `frame_end` + `debug_assert_eq!(top, frame_end)` в Drop; `frame_id.set(0)` в `run()`; **файловый I/O убран** — флаг читается из Android debug property `debug.q2.frameless` (`__system_property_get`, default OFF; host — env `Q2_FRAMELESS=1`), файловый лог удалён; `this_value = EMPTY` не менял; плюс тестовый хук `debug.q2.discard` (дискет JIT-кода компаратора посреди сортировки) для стресса (d).
- **Test262 full (54 111 тестов): 0 per-file diff** vs baseline — **JIT с frameless ON** (53 530/579/2/0, 57 с), **JIT + discard-стресс** (53 530/579/2/0 при `--timeout 30`, 48 с), **non-JIT с frameless ON** (53 530/579/2/0 при `--timeout 20`, 59 с). Якорь ROUND38 (53 530/579/2/0) совпал. Подмножества: Array/prototype/sort **56/56**, TypedArray/prototype/sort 35/36 (1 FAILED = baseline), arrow-function 348/348, functions 269/269 + 456/456, async-function 101/101, generators 294/294.
  - Единственный нюанс: при `--timeout 10` в двух первых прогонах (JIT+discard и non-JIT) 1 тест — `test/staging/sm/regress/regress-1507322-deep-weakmap.js` (глубокий WeakMap-регресс, **sort не использует**) — ушёл в TIMEOUT; одиночно с `--timeout 90` проходит и с `Q2_DISCARD=0`, и с `Q2_DISCARD=1`; в полных прогонах с `--timeout 30/20` — 0 таймаутов. Это артефакт нагрузки (параллельно шла Android-сборка) / замедления от стресса, не регрессия.
- **Device-стрессы (Moto, frameless ON):** 28 проверок × **5/5 прогонов — 28 pass / 0 fail** (126–178 мс); OFF-контроль 2/2 — 28/0; **discard-стресс 3/3 — 28/0** (220/127/154 мс), jitdiag подтверждает реальные дискрады (повторные компиляции 8/8/8/7, 3× `refuse reason=DiscardLimit`).
- **Гейты на Q2-hard APK (frameless ON):** r22-sort **63/0**; 13 стр **744/0**, crash 0; stress **25/25**; x500 **103.2 и 105.1** (mean 100.8/104.1 — на уровне базы 103.2–106.2); **FATAL/ANR/SIG 0**.
- **Вердикт: GO для merge как Q2-кандидат (не в 0.5.10).** Перед merge: **удалить тест-хук `debug.q2.discard`** и определиться с дефолтом: сейчас `debug.q2.frameless` default OFF → для релиза либо включить по умолчанию (или перевернуть property в «выкл»), либо убрать property и сделать always-on. `debug_assert_eq` — debug-only (в release/APK/Test262 не активен); LIFO подтверждён ревью + стрессами (nested/throw/catch).

## 1. Что изменено (diff `a31cf434b276..75eb82d11c50`, 1 файл: `Libraries/LibJS/Rust/src/runtime/abstract_operations.rs`)
Патчи: `q2_harden_patch.py`, `q2_flag_patch.py`, `q2_discard_hook_patch.py`.
1. **`frame_end` + LIFO assert.** В `FramelessComparator` добавлено поле `frame_end: *mut u8`; в `new()` после `stack.allocate(...)`: `let frame_end = stack.top.get();`. В `Drop for SortComparator` перед `deallocate`:
   ```rust
   debug_assert_eq!(vm.interpreter_stack().top.get(), frameless.frame_end,
       "frameless comparator frame must be the top of the interpreter stack (LIFO)");
   ```
2. **`context_ref.frame_id.set(0)`** в `FramelessComparator::run()` (рядом с `frame_initialized.set(false)`): переиспользуемый кадр выглядит свежим для stack trace/дебаггера (у свежего кадра `frame_id=0`, назначается лениво в `frame_id_of`).
3. **Файловый I/O убран.** `q2_frameless_enabled()`: было `std::fs::exists("…/files/q2-frameless.flag")` ×2 пути → стало чтение Android debug property `debug.q2.frameless` через `libc::__system_property_get` (буфер 96 Б, `1` = ON), один раз на процесс (`OnceLock`); на host (`#[cfg(not(target_os = "android"))]`) — env `Q2_FRAMELESS=1`. `q2_frameless_log_once()` (запись `q2-frameless-active.log`) **удалён**. `std::fs`/`std::io` в этом коде больше нет.
4. **Stress hook (d): `debug.q2.discard`** (host: `Q2_DISCARD=1`), читается один раз; в `run()` перед `push_execution_context_in_realm`: если `CALLS % 11 == 3` и `executable.jit_compile_state() == CompileState::Installed` → `self.executable.discard_jit_code(vm)`. Так JIT-код компаратора сбрасывается между вызовами одной сортировки (кадр в этот момент не выполняется → VM безопасно детачит код); следующий вызов идёт в интерпретаторе на ТОМ ЖЕ переиспользуемом кадре; позже executable может скомпилироваться заново. **Это тест-хук, не для релиза** — удалить перед merge (или держать только debug).
5. **Не трогал:** `this_value`/`Value::EMPTY` (как в свежем кадре), `prepare_for_ordinary_call`, фильтр `can_inline_call() && !function_environment_needed() && !uses_this()`, `DirectComparator`, merge-цикл.
6. `cargo check -p libjs_rust` — чисто (35 с; warning только предсуществующий ak/vcpkg).

## 2. Test262 full (host)
**Стенд:** `/root/lb-q4wave` @`75eb82d` (detached), сборка `Build/host-jit-q4w` (`ninja test262-runner`; пересобрано; в `liblagom-js.so.0.5.7` присутствуют `Q2_FRAMELESS`/`Q2_DISCARD`/`q2_frameless_enabled`/`q2_discard_stress_enabled`); раннер `/root/libjs-test262` (`.venv/bin/python main.py -j …/test262-runner -t /root/test262 -c 12 --timeout N --silent --summary --json --per-file …`); test262 HEAD `3bdf15a…`, 54 111 тестов. Baseline per-file: `host-test262-2026-12-24/test262-jit-per-file-fix.json` (JIT) и `test262-per-file-fix.json` (non-JIT); якорь ROUND38: 53 530 / 579 / 2 / 0.

| прогон | env | PASSED | FAILED | SKIPPED | TIMEOUT | PROCESS | per-file diff | время |
|---|---|---|---|---|---|---|---|---|
| **JIT, frameless ON** | `Q2_FRAMELESS=1`, timeout 10 | **53 530** | 579 | 2 | 0 | 0 | **0** | 57.3 с |
| **JIT, frameless ON + discard** | `Q2_FRAMELESS=1 Q2_DISCARD=1`, timeout 30 | **53 530** | 579 | 2 | 0 | 0 | **0** | 48 с |
| JIT + discard, timeout 10 (1-й) | — | 53 529 | 579 | 2 | **1** | 0 | 1 (timeout) | 61 с |
| **non-JIT, frameless ON** | `LIBJS_JIT=off Q2_FRAMELESS=1`, timeout 20 | **53 530** | 579 | 2 | 0 | 0 | **0** | 59 с |
| non-JIT, timeout 10 (1-й) | — | 53 529 | 579 | 2 | **1** | 0 | 1 (timeout) | 69 с |
(all: METADATA 0 / HARNESS 0 / RUNNER 0 / TODO 0; артефакты `q2h-test262-results-*.json`, `q2h-test262-perfile-*.json`)

- **Единственный TIMEOUT — `test/staging/sm/regress/regress-1507322-deep-weakmap.js`** (глубокий WeakMap, `sort` в файле не встречается). Одиночно: `-p test/staging/sm/regress/regress-1507322-deep-weakmap.js --timeout 90` → **1/1 PASSED** и при `Q2_DISCARD=0`, и при `Q2_DISCARD=1` (оба ✅). Полные прогоны с `--timeout 30` (discard) и `--timeout 20` (non-JIT) — **0 таймаутов**. При `--timeout 10` в момент параллельной Android-сборки — 1 таймаут. ⇒ артефакт нагрузки/стресса, не регрессия.
- **Подмножества (JIT, frameless ON):** `built-ins/Array/prototype/sort/` **56 PASSED / 0 FAILED**; `built-ins/TypedArray/prototype/sort/` 35 PASSED / 1 FAILED (= baseline); `language/expressions/arrow-function/` 348/348; `expressions/function` 269/269; `statements/function` 456/456; `expressions/async-function` 101/101; `expressions/generators` 294/294.
- **Дискрады реально шли (JIT+discard):** `jitdiag.log` (диаг-прогон на устройстве, аналог): 54× `JIT-DIAG compiled`, 4 компаратора перекомпилированы **8/8/8/7** раз, 3× `refuse reason=DiscardLimit` (после серии дискрадов ушли в интерпретатор) → путь discard→interpreter на том же кадре→recompile отработан на полном Test262 (0 diff) и на device-стрессах.

## 3. Device-стрессы (Moto, `Limes-059-q2-hard.apk` vc57; страница `media-test/q2-stress-sort.html`, 28 проверок; `q2_stress_run.ps1`; 8139-сервер; `debug.q2.frameless` property)
Проверки (28): **(a) GC** — `gc-comparator-800` (800 эл., аллокации в компараторе + ArrayBuffer 1 MiB каждые 64 вызова), `gc-comparator-objects-600`, `gc-valueOf-800` (alloc в valueOf), `gc-toString-400`, `gc-valueOf-throws`; **(b) вложенность/throw** — `nested-sort-throw-catch` (вложенный sort+throw+ещё sort), `nested-depth3-throw` (глубина 3; throw на depth 2 mid-sort и depth 0), `direct-throw-recover-20x` (throw из прямого компаратора ×20 → catch → sort); **(c) параметры** — `default-params-arrow` (`(x=1,y=2)=>x-y`), `default-params-exercised`, `rest-params`, `rest-params-args`, `destructuring-params`, `destructuring-arrow-params` (`([x],[y])=>x-y`), `destructuring-default-params` (`([x=0],[y=0])=>x-y`), `default-rest-mix`, `destructuring-with-inner-alloc`; **(d) прочие формы** — `closure-comparator`, `arguments-length`, `this-undefined-in-comparator` (strict, `this` должен быть undefined → не-direct путь), `bound-comparator`; **(e) стабильность/повторы** — `stable-500`, `1000x5-repeats`, `typedarray-float64-gc`, `typedarray-int32`, `toSorted`, `undefined-and-nan`, `sort-strings`.
| режим | прогоны | результат |
|---|---|---|
| **frameless ON** (`debug.q2.frameless=1`), discard OFF | 5 (q2h-on-2,3; q2h-onb-1..3) | **28/0 каждый** (126–178 мс) |
| **frameless OFF** (`debug.q2.frameless=0`) — контроль | 2 (q2h-off-1,2) | **28/0** (124, 117 мс) |
| **frameless ON + discard** (`debug.q2.discard=1`) | 3 (q2h-disc-1..3) | **28/0** (220, 127, 154 мс) |
| **диаг-прогон** (+`js-jit-diag.flag`) | 1 (q2h-diag-1) | **28/0**; jitdiag: 54 compiled, 8/8/8/7 повторных компиляций, 3× `refuse reason=DiscardLimit`; `q2h-diag` в логе
| FATAL/ANR/SIG | все | **0** |
(первый запуск q2h-on-1 — до правки тестов: 26/2 (баги теста: `this-using-method` ожидал this=o, а контракт — this=undefined; `nested-depth3` не срабатывал триггер) → тесты поправлены, дальше 28/0; в зачёт идут прогоны после правки.)

## 4. Гейты на Q2-hard APK (frameless ON, `debug.q2.frameless=1`)
| гейт | результат | evidence |
|---|---|---|
| r22-sort-test | **63 pass / 0 fail** | `q2-s0-reports.log` 00:10:34; `q2h-r22.png`; FATAL 0 |
| 13 стр (`picks_qa_msaa.py tests q2h-on`) | **744 pass / 0 fail, crash 0** (13 стр: 133,63,52,48,51,55,57,46,66,17,59,60,37) | `qa-q2/tests-q2h-on.json` + logcat'и |
| stress `qa055-q4v2-stress.html` | **25/25** | `qa-q2/stress-q2h-on.json` |
| x500 (`webgl3d.html?n=500`, 22 с, 2 набора) | **103.2** (mean 100.8, max 108.1) и **105.1** (mean 104.1, max 112.2) — на уровне базы (103.2–106.2; q2-hard меняет только sort-путь) | `q2fps-x500-q2h*-logcat.txt`, `*-pre.png`; FATAL 0 |
| FATAL/ANR | 0 | все `q2stress-*`, `q2fps-x500-q2h*`, `qa-q2/tests-q2h-on-*`, `stress-q2h-on-logcat.txt` |

## 5. Оставшиеся риски / оговорки
- `debug_assert_eq` LIFO — **только debug** (release: `debug-assertions` off, `panic=abort`): в APK/Test262 не выполняется. LIFO подтверждён кодом/ревью (`GEMINI-Q2-REVIEW-VERIFICATION.md`) и стрессами: вложенный sort + throw на глубине 1–3 + catch + повторный sort (28/28, 5 повторов ON + 3 discard), Test262 functions/arrow/generators — 0 diff.
- **Флаг:** `debug.q2.frameless` default OFF. Для merge: (а) сделать ON по умолчанию (или property «выкл»), либо (б) убрать property; `debug.q2.discard` — удалить. `frame_end`/`frame_id` — без изменений поведения.
- `frame_id=0` влияет только на наблюдаемость (stack trace/debugger ids), не на семантику (Test262 0 diff).
- Производительность: hardening не меняет горячий путь (убран только файловый `exists` на старте + `frame_id` запись в reset), A/B −8.6% медианы и simpleperf −4.7 п.п. CPU — из `059-Q2-S1-RESULT.md` (тот же механизм; перемер не делала).
- Tecno не тестировалась (на 0.5.10-egg vc58 Q2-APK vc57 не встанет; по решению lead — отдельно).
- На Moto после стрессов данные приложения сброшены (`pm clear` при восстановлении) — тестовый телефон; возвращена на 0.5.9 vc57 clean.

## 6. Артефакты и состояние
В `release-058`: `Limes-059-q2-hard.apk`; `059-Q2-S1-REVIEW-FOLLOWUP.md`; `q2_harden_patch.py`, `q2_flag_patch.py`, `q2_discard_hook_patch.py`; `q2_stress_run.ps1`; `q2stress-q2h-{on,onb,off,disc}-logcat.txt` + `-last.png`, `q2stress-diag-logcat.txt`, `q2stress-diag-jitdiag.log`; `q2h-r22.png`; `q2fps-x500-q2h*-logcat.txt`; `qa-q2/tests-q2h-on.json`, `qa-q2/stress-q2h-on.json`; `q2h-test262-results-{frameless,discard,discard30,nonjit,nonjit20}.json` + `q2h-test262-perfile-*.json`; `p428-build-q2-hard.sh`, `build-059-q2-hard.log`; страница стресса — `E:\Workspace\_work\media-test\q2-stress-sort.html`.
**Состояние:** ветка `feat/059-q2-frameless-hardening` @`75eb82d11c50` (от `a31cf434b276`, не мержена; в 0.5.10 не идёт); `/root/lb-q4wave` @`75eb82d` (detached, host-сборка `Build/host-jit-q4w`); **Moto** — 0.5.9 vc57 clean (pm clear, `gpu-compositor-active` only, unlocked, props `debug.q2.*` очищены, reverse 8139 снят; передана q4-jit под QA release 0.5.10); **Tecno** — `0.5.10-egg` vc58 (не трогала); **lb-msaa** — у q4-jit (сборки release 0.5.10).
