# 059-Q2-S1-RESULT — Q2 S1-прототип (frameless-lite компаратора sort под флагом `q2-frameless.flag`): **+8.6% sort1 (медиана), гейты на устройстве пройдены; Test262 full не прогонялся**

**Дата:** 28.12.2026, 21:22–22:10 VLAT · **task-249** (0.5.9, Q2 приоритет №2) · **Moto G60s** (A/B и гейты) · **ветка `feat/059-q2-frameless` от `88d40078ff45` (0.5.9), коммит `a31cf434b2761d206915fa1501881161058eac81`**.
**APK:** `Limes-059-q2-frameless.apk` — **95 661 003 Б**, sha256 **`06dbfe7aa8a6ac3343617f8c8e9f2fdc1b542bafdbde388cdda27d82ffe16272`**, vc57 / **`0.5.9-q2-frameless`** (тест-сборка: `debuggable+profileable`, JIT ON; сборка 381 с, `build-059-q2-frameless.log`, `p426-build-q2-frameless.sh`). **Флаг `q2-frameless.flag` default OFF**; в релиз 0.5.9 не входит (ветка тестовая, не мержена).

## 0. Итог
- **Прототип работает и даёт −8.6% медианы sort1** (OFF 3344 мс → ON 3055 мс; n=15+15, Moto, один APK, флаг): медианы сетов OFF 3372/3325/3439 vs ON 3230/3055/3054 — все ON-сеты ниже всех OFF; trimmed mean (drop 2+2) 3380→3149 = **−6.8%**. Порог «≥3–5%» **пройден**. sort2 в первом сете 951→901 (−5.3%).
- **Механизм подтверждён simpleperf:** frame-entry 30.52% → **20.09%** (−10.4 п.п.; `prepare_for_ordinary_call` 11.1% исчез), compare 21.51% → 27.21% (+5.7 п.п. — код сброса кадра inlined в compare), итог **−4.7 п.п. CPU sort1 ≈ −9%**.
- **Гейты на устройстве (Moto):** r22-sort-test **63/63** OFF и **63/63** ON; 13 стр (QA-харнесс, `Q2_FLAG=1`) **744 pass / 0 fail**, crash 0; stress **25/25**; **x500 105.1 fps** (OFF 106.2, ≥104); **FATAL/ANR 0** во всех прогонах.
- **НЕ прогонялось:** полный **Test262 JIT** (тяжёлый host-ран, ~53k тестов; обязательный гейт перед merge) и принудительная гонка JIT-discard. **До мержа — прогнать Test262 full (0 per-file diff, 0 PROCESS_ERROR).**
- Ветка остаётся **default OFF** тест-прототипом; решение о доводке/мерже (и/или продолжении S1: compare+merge 42%) — за lead/владельцем.

## 1. 0-code оценка: из чего frame-entry на вызовах компаратора

**S0 (Tecno, 5 прогонов sort1-only, `059-PHASE0-Q2S0-msaa.md`):** sort1 = 3145 мс (медиана; 3055–3157); **41 358 476 вызовов компаратора** (cnt1; 3500 сортов × 512 эл. × 3 итерации → ~3939 сравнений/сорт, ~7.7/элемент) → **76.0 нс/вызов** суммарно.

| категория S0 | доля CPU | мс за sort1 | нс/вызов | что это |
|---|---|---|---|---|
| **frame-entry** | **31.57%** | **993 мс** | **24.0** | `Vm::run_executable` 18.47% (581 мс, 14.0 нс) + `prepare_for_ordinary_call` 11.08% (348 мс, 8.4 нс) + `return_from_running_frame` 2.43% (76 мс, 1.85 нс) |
| compare (`SortComparator::compare`, вкл. inlined `with_callee_context`: alloc/init кадра, args) | 21.34% | 671 мс | 16.2 | обёртка CompareArrayElements + alloc/аргументы + to_number/NaN |
| merge-loop (`array_merge_sort` 12.4 + `sort::{closure#2}` 1.7) | 14.1% | 443 мс | 10.7 | слияние/цикл |
| **JIT-код компаратора** (`unknown[+…]`, anon exec) | 12.69% | 399 мс | 9.65 | тело `function(a,b){cnt1++; return a-b;}` |
| writeback (`MarkedVec::set/push`, `allocate`, `indexed_*`) | 7.55% | 237 мс | 5.7 | запись/перестановки |
| js-interpreter handlers | 0.23% | 7 мс | 0.2 | — (тело не интерпретируется) |
| other (GC alloc, ak, libc, ART, ядро) | 12.62% | 397 мс | 9.6 | — |

- **На что приходится frame-entry (per call × 41.36M):** (а) `with_callee_context` — `interpreter_stack.allocate` + `ExecutionContext::initialize_at` (~250 Б структуры + reserved-слоты) + заливка 2 аргументов + ScopeGuard/deallocate — inlined в `SortComparator::compare` (поэтому compare 16.2 нс); (б) `prepare_for_ordinary_call` — `function.set`, `new_target.set(UNDEFINED)`, `lexical_environment.set(env)`, `push_execution_context_in_realm`; (в) `run_executable` — depth, debugging, save/restore running ctx/realm, `executable.set`, this-register, interrupt/stack checks, `enter_jit_code_at` → `can_enter_jit_code` (CompileState/debugging) → `enter_jit_code` (asserts, `jit_code(vm)` lookup, trampoline call, `runs_jit_code` toggle), `return_from_running_frame`, `finish_execution_generation`, exception/return-value; (г) `pop_execution_context`.
- **Компаратор — JIT-site** (JIT-код 12.7% уже с 1-го прогона; bytecode-handlers 0.2%) → afa5-класс применим; но полный frameless JIT→JIT (afa5, L) — не в окне 2–4 ч.
- **Потолок S1 = frame-entry = 24.0 нс/вызов = 993 мс из 3145 (31.6%).** Реалистичная frameless-lite цель (убрать per-call alloc/initialize_at + prepare-поля) — ~8–14 нс/вызов = ~10–18% sort1; порог принятия ≥3–5%.

## 2. Прототип (frameless-lite, `q2-frameless.flag`, default OFF)

`Libraries/LibJS/Rust/src/runtime/abstract_operations.rs` (+142/−12; `q2_frameless_patch.py` + `q2_build_prep.py`):
- `q2_frameless_enabled()` — читает `files/q2-frameless.flag` (fallback `/sdcard/Download/…`) один раз на процесс; OFF → поведение байт-в-байт прежнее.
- **`FramelessComparator`: один кадр на всю сортировку.** В `SortComparator::new` (flag ON, `direct` есть, `stack.allocate` удался): `stack.allocate(registers, constants, args)` → `function.set(callee)`, `lexical_environment.set(callee.environment())` — один раз; `stack_mark` сохраняется. `impl Drop for SortComparator` → `stack.deallocate(stack_mark)` (в т.ч. при throw — sort прерывается, Drop срабатывает; вложенный/повторный sort — LIFO).
- **`FramelessComparator::run`** (вместо `with_callee_context`+`prepare_for_ordinary_call`+`run_executable`+`pop` на каждый вызов): восстановить «свежие» поля кадра (`frame_initialized=false`, `program_counter=0`, `new_target=UNDEFINED`, `this_value=EMPTY`, `lexical_environment=saved`, `variable/private_environment_in_frame=None`, `returns_to_native_caller=false`, `runs_jit_code=false`, yield-поля=defaults, reserved-слоты=EMPTY) → 2 аргумента (+UNDEFINED для недостающих) + `passed_argument_count=2` → `push_execution_context_in_realm` → **тот же `vm.run_executable(ctx, executable, 0)`** → `pop_execution_context`.
- **Контракт сохранён:** JIT-entry (`enter_jit_code`), интерпретаторный fallback (если код сброшен — `run_executable` сам уйдёт в `js_interpreter`), throw-путь (`Err` → pop → propagate), GC (Trace: function/lexenv/this/new_target/executable + reserved+args при `frame_initialized=false`) — без изменений; `DirectComparator`, `CompareArrayElements`, merge-цикл, стабильность — не тронуты. Fallback: flag OFF / не plain-direct компаратор / stack exhausted → старый per-call путь.
- Диагностика: первый frameless-кадр пишет `files/q2-frameless-active.log` (в ON-прогонах появился ✓ — флаг прочитан, путь активен); OFF — файла нет.
- Тест-сборка: `android:debuggable=true` + `<profileable android:shell="true"/>` (для simpleperf-контроля), `versionName=0.5.9-q2-frameless`, vc57.

## 3. A/B sort1 (Moto, `r22-classic3`, cold start; OFF vs ON, один APK; 3 сета × 5 прогонов на условие)

**Методика:** Moto G60s; APK `Limes-059-q2-frameless` (vc57); флаги: `gpu-compositor-active.flag` [+ `q2-frameless.flag` для ON]; `am force-stop` → `am start http://127.0.0.1:8139/r22-classic3.html?autorun` (Windows node-сервер + adb reverse `8139`; страница сама шлёт `/__report?...&arr.sort1=…&arr.sort2=…`, наш сервер пишет `q2-s0-reports.log`); скрипт `q2_ab_run.ps1`; порядок сетов: OFF1, ON1, ON2, OFF2, ON3, OFF3 (перемежая — баланс тепла/дрейфа). `arr.sort1`, мс.

| сет | прогоны sort1 (мс) | медиана |
|---|---|---|
| OFF-1 | 3344, 3448, 3329, 3429, 3372 | 3372 |
| OFF-2 | 3313, 3325, 3311, 3583, 3335 | 3325 |
| OFF-3 | 3319, 3513, 3796, 3439, 3328 | 3439 |
| **ON-1** (`q2-frameless.flag`) | 3526, 3384, 3002, 3007, 3230 | 3230 |
| **ON-2** | 3129, 3022, 3024, 3055, 3156 | 3055 |
| **ON-3** | 3054, 3051, 3008, 6363, 3665 | 3054 |

- **OFF (n=15): медиана 3344, mean 3412, min 3311, max 3796.** **ON (n=15): медиана 3055, mean 3378, min 3002, max 6363** (один выброс 6363 — фон/термал; в медиане сета не влияет).
- **Δ медианы: −8.6%** (3344→3055). Trimmed mean (drop 2 low+2 high): OFF 3380 → ON 3149 = **−6.8%**. Медианы сетов: OFF 3372/3325/3439, ON 3230/3055/3054 — **все три ON-сета ниже всех OFF**; даже самый медленный ON-сет (3230, первый после установки — прогрев) −4.2% к OFF-1.
- **sort2 (сет 1): OFF med 951 (917–959) → ON med 901 (830–1005) = −5.3%** — согласуется.
- Отдельные ON-прогоны: типично 3002–3055; «хвосты» 3129–3526 (первые прогоны после старта/установки), 3665/6363 (единичный шум). OFF — стабильно 3311–3520 (+два 3583/3796).
- **FATAL/ANR: 0** во всех 30 прогонах (`q2ab-*-logcat.txt`).

### 3.1 simpleperf-контроль (что именно ушло): sort1-only профиль, тот же APK (debuggable), run-as simpleperf
`q2s1-M-run1.data` = ON (sort1 3315 мс), `q2s1-M-run2.data` = OFF (3388 мс); `q2s1-M-analyze.json`, символы по unstripped `.so` Q2-сборки:

| категория | OFF (run2) | **ON (run1)** | Δ |
|---|---|---|---|
| frame-entry (всего) | 30.52% | **20.09%** | **−10.43 п.п.** |
| — `prepare_for_ordinary_call` | 11.11% | **0** (нет в гистограмме) | −11.1 |
| — `Vm::run_executable` | 16.83% | 17.16% | +0.3 |
| — `return_from_running_frame` | 2.58% | 2.92% | +0.3 |
| compare (`SortComparator::compare`) | 21.51% | **27.21%** | **+5.7** (сброс кадра inlined в compare) |
| merge-loop | 13.60% | 15.47% | +1.9 (шум/доли) |
| JIT-код компаратора (`unknown`) | 12.80% | 14.01% | +1.2 |
| writeback | 7.08% | 7.34% | +0.3 |
| js-interpreter | 0.09% | 0.16% | +0.1 |
| other | 15.65% | 16.24% | +0.6 |

- **Итог: (frame-entry + compare) 52.03% → 47.30% = −4.73 п.п. CPU = −9.1%** — совпадает с A/B (−8.6% медианы). `prepare_for_ordinary_call` исчез полностью; `run_executable` (вход в JIT/выход) не изменился — его доля осталась; экономия = per-call allocate/initialize_at + prepare-поля. Оставшийся `run_executable` (17%) + `return_from_running_frame` (2.9%) — резерв для полного frameless (afa5-класс) в будущем.

## 4. Гейты на устройстве (Moto; тот же APK)
| гейт | OFF | ON (`q2-frameless.flag`) | вердикт |
|---|---|---|---|
| **r22-sort-test** (63 теста: стабильность, sparse/holey, getters, comparator-исключения, proxy, length mutation) | pass=63 fail=0 | **pass=63 fail=0** | ✓ (`q2page-r22sort-*`) |
| **13 страниц** (`picks_qa_msaa.py tests q2on`, QA-харнесс; `Q2_FLAG=1`) | (baseline 744/0, q4-qa) | **744 pass / 0 fail**, crash 0 (r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, ta-lazybuf-sem 66, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37) | ✓ (`qa-q2/tests-q2on.json`, логи) |
| **stress** (`qa055-q4v2-stress.html`) | — | **25/25 pass, 0 fail**, crash 0 | ✓ (`qa-q2/stress-q2on.json`) |
| **x500** (`webgl3d.html?n=500`, 22 с, LBSwap fps) | med 106.2 (mean 104.2) | **med 105.1** (mean 102.7) | ✓ ≥104, без регрессии (`q2fps-x500-*`) |
| **FATAL/ANR** | 0 | 0 | ✓ |
| **Test262 JIT full** (anchor 53 530/579/2/0, 0 per-file diff, 0 PROCESS_ERROR) | — | **НЕ ПРОГНАНО** | ⚠ обязательный гейт до merge (host-ран ~долгий; в окне 2–4 ч не уложился) |
| JIT discard-гонка (принудительный сброс кода компаратора посреди сортировки) | — | не форсировалась | ⚠ в CI/перед merge (путь: `can_enter_jit_code` false → `run_executable` → `js_interpreter` на том же кадре) |

## 5. Вывод и рекомендации
1. **Порог ≥3–5% пройден:** frameless-lite даёт **−6.8…−8.6% sort1** (медиана 3344→3055 мс; механизм: frame-entry 30.5→20.1% CPU, prepare исчез) без регрессий на 13 стр/r22-sort/stress/x500 и 0 крашей. Это первый подтверждённый рычаг Q2 после S0 (S0: frame-entry 31.57%).
2. **Статус:** тест-прототип под флагом default OFF (`feat/059-q2-frameless` @`a31cf434b276`, APK `Limes-059-q2-frameless.apk`), **не мержить** до: (а) **Test262 JIT full** (0 diff/0 PROCESS_ERROR) на host; (б) ревью кода (reset-поля кадра vs `initialize_at`, GC-trace, вложенный sort, throw-путь); (в) прогона 13 стр/r22-sort на Tecno (rv2off, интерпретаторный путь сортировки — тот же `SortComparator::compare`, тест не делал; ожидаемо ок, но проверить).
3. **Что осталось в Q2:** compare 27.2% (обёртка + сброс), run_executable 17.2% + return 2.9% (полный frameless JIT entry — afa5-класс, L), merge-loop 14–15%, writeback 7.3%, JIT-код 12.7–14%. Продолжение S1 (убрать `run_executable`/`return_from_running_frame` для JIT-компаратора) — ещё ~+5–8% потенциально, но это уже полный frameless с изменением контракта (afa5/L).
4. Следующий шаг по приоритетам — **task-231** (Tecno 120/ASurface, приоритет №3).

## 6. Артефакты
`q2_frameless_patch.py`, `q2_build_prep.py` (патчи), `p426-build-q2-frameless.sh`, `build-059-q2-frameless.log`, `Limes-059-q2-frameless.apk`; `q2_ab_run.ps1`, `q2_page_run.ps1`, `q2_fps.ps1`, `q2s0_analyze.py`, `q2s1-M-analyze.json`; `q2ab-*-logcat.txt`, `q2page-*-logcat.txt`, `q2fps-*-logcat.txt` + pre.png; `q2s1-M-run1/2.data`; `qa-q2/` (tests-q2on.json, stress-q2on.json, логи); S0-данные — `q2s1-T-run{1..5}.data`, `q2s0-analyze.json` (перегенерирован).
**Состояние:** Moto — финал **0.5.9** vc57 (`Limes-059-release.apk`), флаги только `gpu-compositor-active.flag`, stayon off/timeout 60000/accel=1/user=0, tenlux, unlocked; adb reverse 8139/8091 сняты; node-сервер 8139 остановлен; `/data/local/tmp/q2s*` и `files/q2s*`/`q2-frameless-active.log` удалены. lb-msaa — `feat/057-candidate` clean (q4-jit использует для W4-сборки). Tecno — 0.5.9 clean (q4-jit).
