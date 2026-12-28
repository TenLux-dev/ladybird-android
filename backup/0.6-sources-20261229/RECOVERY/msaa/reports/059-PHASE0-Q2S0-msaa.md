# 059-PHASE0-Q2S0-msaa — 0.5.9 фаза 0 (msaa): Q2 S0 device-профиль sort1 (PC-гистограмма) + 0-code прогоны T1–T4 (diag2) на Tecno; Moto-контроль — q4-jit

**Дата:** 28.12.2026 18:38–19:45 VLAT · **Tecno KL7** (G57, 120 Гц adaptive 60↔120; на время тестов — diag-сборки, потом финал 0.5.8.1) · Moto (0.5.8.1) — контроль/QA у q4-jit/q4-qa.
**Артефакты:** `q2s1-T-run{1..5}.data`, `q2s0-T-run1.data` (полный r22-classic3), `q2s0-analyze.json`, `q2s0_analyze.py`, `q2s1_run.ps1`/`q2s0_run2.ps1`, `q2s0_server.js`, `q2wiki_server.js`, `r22-sort1only.html` (media-test), `t1t4-tecno-diag2-wikilocal-*`, `t1t4_run.ps1`, `t1t4-tecno-diag3-*` (T1, см. ниже).

## 0. Сборки/коммиты для фазы 0
| | APK | size / sha256 | коммит |
|---|---|---|---|
| diag (T1–T4, debuggable+profileable) | `Limes-059-phase0-diag.apk` | 95 667 351 / `fe470827…6f2c5` | `153ebfc560d` (ветка `feat/059-phase0-diag`, от `5ba3b4cf6d1` = 0.5.8.1) |
| diag2 (W1-хук в dispatch_scroll_fling_step) | `Limes-059-phase0-diag2.apk` | 95 667 311 / `a0662481f5841a9e340ba470c3b9bf089db29a81dfa1fdc474cf86c203e1e879` | `860335ba9c5` |
| **Q2 S0 APK** | diag (debuggable+profileable) | — | `153ebfc560d` (0.5.8.1 код + diag-only + manifest) |
**Почему debuggable:** `simpleperf record -p <WebContent>` из shell → `Permission denied` (SELinux enforcing, perf_event_paranoid=-1); `profileable` хватает только на `--app` = main/UI-процесс (WebContent в сэмплы не попадает); `-p` заработал только на `debuggable` через **`run-as tech.tenlux.ladybird simpleperf record -p <WebContent pid>`** (same-uid). Первая попытка собрать отдельный `Limes-059-profileable.apk`/`Limes-059-debuggable.apk` (мои ветки `feat/059-profileable` @`c3f7c57f786`, `feat/059-debuggable` @`89d635e2a50`; последняя упала на lint `HardcodedDebugMode` без `tools:ignore`) — не понадобились: q4-jit добавил debuggable в diag-сборку.

---

## 1. Q2 S0 — device perf record sort1 (Tecno, 5 прогонов; PC-гистограмма)

### 1.1 Методика
- **Стенд:** Tecno KL7 (G57 MC2), Android 14, 0.5.9-phase0-diag (vc56, `153ebfc560d`, debuggable+profileable, 0.5.8.1-код, diag-флаги выключены во время Q2 S0). JIT ON (сборка с JIT). Портрет. `adb reverse tcp:8139` → Windows node-сервер `q2s0_server.js` (media-test) + `r22-sort1only.html`.
- **Страница:** `r22-sort1only.html` — **профилировочный вариант `r22-classic3.html`: тот же `N=3500, ITER=3`, тот же компаратор `function(a,b){cnt1++; return a-b;}`, только цикл `arr.sort(...)` (alloc+sort1)** — чтобы PC-гистограмма не разбавлялась regex/obj-фазами. Контроль: `arr.sort1` в прогонах = 3055–3157 мс (медиана 3145), `cnt1=41 358 476` — совпадает с полным r22-classic3 (3134/3129/3220 мс, `cnt1=41 358 027–41 358 476`).
- **Прогон:** `am force-stop` → `am start ... r22-sort1only.html?autorun` (холодный старт) → ждём pid `:WebContent` (AndroidHardwareBuffer-процесс, где JS) → **`run-as tech.tenlux.ladybird simpleperf record -p <pid> -o files/q2s1-T-runN.data --duration 6`** (запись с рождения pid: загрузка+sort1) → `adb exec-out run-as ... cat` → host simpleperf report.
- **Сэмплы:** 5 прогонов: 14351 / 14809 / 14812 / 15181 / 14802 сэмплов, 0 lost; event cpu-cycles (~4000 Гц); comm `ladybird-servic` (main thread WebContent) 98.4%; `Jit thread pool` ~5% (компиляция). sort1-времена: 3055, 3157, 3145, 3147, 3137 мс.
- **Символизация:** unstripped `.so` из `.cxx/RelWithDebInfo/661t4f1l/arm64-v8a/lib/` (diag-сборка) → `--symfs /tmp/q2symfs`; host `simpleperf` (NDK 29) `report -i … --sort symbol --symfs /tmp/q2symfs`. Анонимный исполняемый код = `unknown[+…]` (JIT-код, база рандомизируется каждый прогон).
- **Классификация (`q2s0_analyze.py`):** frame-entry = `Vm::run_executable` + `prepare_for_ordinary_call` + `return_from_running_frame` (+ `call_function_object`/`push/pop_execution_context`/`enter_jit_code`/`call_direct` — в сэмплах ≈0); compare = `SortComparator::compare` (+compare_array_elements/compare_typed); merge-loop = `array_merge_sort` + `merge_sort*` + `ArrayPrototype::sort::{closure#2}`; writeback = `MarkedVec<Value>::set/push` + `value_storage::allocate` + `Object::indexed_packed_elements/indexed_put`; js-interpreter = `interpreter::vm::*`/`asm_handler_*`/`slow_paths`; JIT = `unknown[+…]`; other — остальное (libweb bindings, GC allocate, ak malloc, libc, ART, ядро).

### 1.2 PC-гистограмма (Tecno, sort1-only, % всех сэмплов)
| категория | run1 | run2 | run3 | run4 | run5 | **медиана** |
|---|---|---|---|---|---|---|
| **frame-entry** (`run_executable` 17.5–18.5 + `prepare_for_ordinary_call` 11.1–11.5 + `return_from_running_frame` 2.3–2.6) | 31.98 | 32.00 | 31.48 | 31.57 | 31.46 | **31.57** |
| **compare** (`SortComparator::compare`) | 21.34 | 20.44 | 21.63 | 20.40 | 20.74 | **20.74** |
| **merge-loop** (`array_merge_sort` 11.7–12.6 + `sort::{closure#2}` 1.5–1.7) | 14.10 | 14.00 | 14.02 | 13.12 | 13.82 | **14.00** |
| **writeback** (`MarkedVec::set` 4.5–5.0 + `push` ~0.9 + `allocate` ~0.6 + `indexed_*` 0.5+0.5) | 7.55 | 7.52 | 7.19 | 6.66 | 7.36 | **7.36** |
| **JIT-код компаратора** (`unknown[+…]`, anon exec) | 13.00 | 12.94 | 12.31 | 12.68 | 12.69 | **12.69** |
| js-interpreter handlers (`asm_handler_*`, `slow_paths`) | 0.23 | 0.23 | 0.21 | 0.33 | 0.21 | **0.23** |
| other (libweb/GC alloc/ak/libc/ART/kernel и пр.) | 12.62 | 13.75 | 14.37 | 16.82 | 14.71 | **14.37** |

**Топ-символы run1:** `SortComparator::compare` 21.34 · `Vm::run_executable` 18.47 · `array_merge_sort` 12.40 · `prepare_for_ordinary_call` 11.08 · `MarkedVec<Value>::set` 4.97 · `Vm::return_from_running_frame` 2.43 · `unknown[+7bc0c0904c]` 2.09 · `unknown[+7bc0c0a88c]` 1.94 · `ArrayPrototype::sort::{closure#2}` 1.70 · `unknown[+7bc0c0905c]` 1.68 · `__memcpy_aarch64_simd` 1.11 · `MarkedVec::push` 0.88 · `value_storage::allocate` 0.60.
**Полный r22-classic3 (контекст, 9с):** 32618 сэмплов, sort1=3220 мс; frame-entry 20.05% (run_executable 11.0 + prepare 6.79 + return ~2.3), compare 13.47, merge-loop 8.26, writeback 5.56, JIT/unknown 8.59, js-interp 3.35, other 39.6 (regex/obj и пр.) — доля frame-entry ниже, т.к. в записи все под-тесты.

### 1.3 JIT-tiered ли компаратор на 3–5 vs 1–2?
- **Нет разницы 1–2 vs 3–5:** доля JIT-кода (`unknown`, anon exec, main thread) = 13.00 / 12.94 / 12.31 / 12.68 / 12.69% — **константа с 1-го прогона** (каждый прогон — свежий процесс: force-stop + холодный старт, поэтому «прогрев» внутри каждого прогона; JIT-код компаратора присутствует уже в 1-м).
- **Компаратор исполняется в JIT-коде, не в интерпретаторе:** сэмплы в bytecode-interpreter handlers (`asm_handler_*`, `slow_paths`) = **0.2%**; тело компаратора (a-b, cnt1++) — это `unknown[+…]` (13%); при этом frame-entry (`run_executable`+`prepare_for_ordinary_call`+`return_from_running_frame` 32%) и `SortComparator::compare` (21%) — runtime-обвязка вокруг 41.6M вызовов. JIT-компилятор (`Jit thread pool`) активен (~5% сэмплов) — компилирует в начале прогона.
- **Вывод:** sort1-компаратор — **JIT-site** (afa5-класс / frameless JIT entry применим; S1-вариант «a»), но и runtime-side frame-entry (32%) остаётся рычагом (S1 «b»). afa5 — отдельный L-трек; в 0.5.9 не входит.

### 1.4 Гейт «frame-entry ≥40%»
- **Строго по всем сэмплам: frame-entry = 31.5–32.0% (медиана 31.57%) → <40%.** Если считать от «libjs-runtime» сэмплов (исключая JIT-код 12.7%, other 14.4%: GC alloc/ak/libc/ART/ядро/libweb): 32/(32+20.7+14.0+7.4+0.2)=**42.2–43.8% (медиана ~42.8%) → ≥40%.**
- **Трактовка:** гейт по сырой доле всех сэмплов **не взят (32% < 40%)** → «не заявлять» S1 как гарантированный выигрыш (верхняя оценка frame-entry = ~32% всего CPU sort1, в JS-runtime — ~43%, т.е. потолок S1 около трети). Non-frame части: compare 20.7 + merge-loop 14.0 + writeback 7.4 = 42.1%, JIT-код 12.7%, other 14.4%. S1 имеет смысл только как ограниченный трек (потолок ~треть sort1), не «взять ≤2.8»; **решение об открытии S1 — за lead** (по строгой формуле гейт не пройден).

---

## 2. T1–T4 0-code прогоны (Tecno, diag2 `860335ba9c5`; покой→6 флингов→покой; локальная wiki-copy)

**Условия:** Tecno KL7; APK `Limes-059-phase0-diag2.apk` (sha `a0662481…`, `860335ba9c5`); флаги `gpu-compositor-active.flag` + `gpu-diag.flag`; remote Wikipedia в 19:26 снова лежала (curl 000) → страница `http://127.0.0.1:8138/en.wikipedia.org/wiki/Main_Page.html` (локальная wiki-copy, wiki-copy; Windows node-сервер `q2wiki_server.js` + `adb reverse tcp:8138`); `am force-stop` → cold start → **14 с покой** → `screencap` (`pre mean 240.0` — загружено) → **6 быстрых флингов** (`input swipe 540 1900 540 700 160`, пауза 0.75 с) → **8 с покой** → `logcat -d` + `files/diag.log` (875 114 Б) + `files/q1diag.log` (6470 Б). `FATAL EXCEPTION` = 0. Файлы: `t1t4-tecno-diag2-wikilocal-*`.

| тест | строк в diag.log | факт (Tecno) | вывод |
|---|---|---|---|
| **T1 W1-TICK** | **118** | **все `state=idle`** (tick 1..118, fling_step=0) — fling-строк НЕТ | **T1 = NO DATA**: хук diag2 (`dispatch_scroll_fling_step`) не срабатывает на фактическом fling-пути; **это баг точки хука, а НЕ «W1=0»** (подтверждено q4-jit на Moto: W2-DELTA ongoing n=810, W1 fling нет). Нужен diag3 (`scroll_for_fling_step`). |
| **T3 R1-CAD** | **9** | все `state=idle`; `display_id=-1`; **`request_vsync_rate=120.0000076`, `reported_refresh=120.0000076`**; `has_tick=1`; `last_interval_us` = 16638, 16728, 16471, 17256, 16670, 16482 (n=4..9), n=2..3 переходные 806766/10423; n=1 `has_tick=0`, last_interval=131 | **fling-состояние не снято** (почему — см. ниже: `FLING_UNTIL_US` выставляется только в невыполняемом fling-пути). В idle: **reported=120 (не 60), has_tick=1, фактический интервал ≈16.5–17.3 мс (60 Гц!)** — reported 120 при реальном тике 60 Гц в покое; при флинге дисплей переключается 60→120→60 (`REFRESH-RATE` в logcat: 15 строк, mode=60.0 ↔ 120.00001). Гипотеза «reported=60/has_tick=false в момент флинга» **не подтверждена**: reported=120, has_tick=1 (но замер только в idle). |
| **T2 W2-DELTA** | **141** (Ongoing 139, Ended 2) | dpr_tree=**3.000** у всех; **applied_delta_y_px / (wheel_delta_y_css × dpr_tree) = 0.99979–1.00023** (напр. 95.0→285.0; 33.513→100.540; 305.315→915.946; 0.163→0.489); сумма css 1956.4 → applied 5869.1 px (×3.000) | **недокрута нет: applied = raw css × dpr_tree точно**; совпадает с Moto-контролем q4-jit (ratio 2.500 при dpr 2.5). T2: гипотеза «applied/dpr искажает» не подтверждена. |
| **T4 TILE-KEY-HASH** | **143** | **`scroll_in_key=0` все 143**, **`key_delta=0`**, `plan_reads=some`, **`anchor=0`** все, `offsets` 0–2 (у Moto — до 6) | **scroll-смещение НЕ входит в ключ** (anchor-space scroll; key не зависит от scroll offsets). Совпадает с Moto-контролем (scroll_in_key=0, key_delta=0, plan_reads=some, anchor=0). |

**Почему T1/T3-fling NO DATA (важно для diag3):** в diag2 `FLING_UNTIL_US.store(now_us + 250_000)` стоит **только в `core/wheel.rs:536`** — в том же fling-ветвлении, которое на фактическом пути не выполняется; `state` в W1-TICK/R1-CAD вычисляется как `now < FLING_UNTIL_US`. Т.е. перенос W1-лога в `scroll_for_fling_step` без установки `FLING_UNTIL_US` даст снова `state=idle` и для W1, и для R1 (сообщено q4-jit). R1-CAD вызывается из `core/mod.rs:721` и `core/presenting.rs:237`; W1-TICK — из `core/mod.rs:1103`.

### T1 на diag3 (Tecno) — ТОЖЕ NO DATA; причина структурная: Android-флинг идёт не через compositor fling controller, а через wheel/momentum-путь

**diag3:** `Limes-059-phase0-diag3.apk` — 95 666 171 Б, sha256 `fcf7be66ce9d9ed66e0264fe87fd8b2ce5f845f044d36d04c4b2926f4cdd77bb`, vc56 / `0.5.9-phase0-diag`, коммит **`00aab4efa62`** (W1-лог перенесён в `context_state/wheel.rs::scroll_for_fling_step`, `FLING_UNTIL_US.store` там же; сборка 337 с). Установлен на Tecno, прогон `t1t4-tecno-diag3-wikilocal-*` (те же условия: локальная wiki-copy, покой→6 флингов→покой; `pre mean 240.0`).

| тест (diag3, Tecno) | строк | факт |
|---|---|---|
| **W1-TICK** | **120** | **все `state=idle`** (fling-строк НЕТ) → `scroll_for_fling_step` на touch-флинге не вызывается |
| R1-CAD | 9 | все `state=idle`; **`request_vsync_rate=60`**, `has_tick=0` только n=1 (интервал 187 мкс), далее `has_tick=1`; `last_interval_us` 11488, 16768, 17345, 16320, 16759, 16683, 16899 → ~16.3–17.3 мс (60 Гц). В diag2-прогоне rate был 120.0 → в idle reported/requested rate на Tecno нестабилен (60 или 120), фактический tick = 60 Гц. |
| W2-DELTA | 141 | Ongoing 139, Ended 2; ratio applied/(css×dpr) = **0.99939–1.00038**, dpr_tree=3.000 → недокрута нет (повтор diag2) |
| TILE-KEY-HASH | 144 | scroll_in_key=0, key_delta=0, plan_reads=some, anchor=0, offsets 0–2 → scroll не в ключе (повтор diag2) |
| REFRESH-RATE / FATAL | 15 / **0** | 60↔120 при скролле; крашей нет |

**Почему fling-хуки не срабатывают (структурно):** на Android touch-свайп (`input swipe` → momentum в WebContent) доставляется как wheel/momentum-шаги (`ScrollGesturePhase::Ongoing/Ended`) через **wheel-путь** — `scroll_for_wheel_event` → … → `tracked_scroll_operation` (`context_state/wheel.rs:513`, там же W2-DELTA :520), а **не** через `scroll_fling_controller` (`take_scroll_fling_step`/`scroll_for_fling_step`) и не через `dispatch_scroll_fling_step`. Поэтому ни diag2-хук (`dispatch_scroll_fling_step`), ни diag3-хук (`scroll_for_fling_step`) на touch-флинге не выполняются → **T1 = NO DATA на Tecno и на Moto (q4-jit: 120 idle, W2-DELTA ongoing n=810); это дефект точки хука, не «W1=0»**.
**Что нужно для T1/T3-fling (предложение q4-jit → diag4):** ставить замер в wheel-путь — в `tracked_scroll_operation` (где уже пишется W2-DELTA) или в `scroll_for_wheel_event`: на каждом wheel-шаге писать `LAST_SNAP_VIEWPORT_Y_UM` vs live `scroll_offsets()` (W1-lag), и там же выставлять `FLING_UNTIL_US` (или судить о fling по `ScrollGesturePhase::Ongoing` / времени последнего шага), чтобы `R1-CAD` в момент скролла получал `state=fling`. Без этого T1/T3-fling не снять.

---

## 3. Независимая проверка T1/T3 (сводка)
- **T1 (W1-TICK):** **NO DATA на обоих устройствах в 3 итерациях хука** — Tecno diag2: 118 idle-строк, diag3: 120 idle-строк; Moto q4-jit diag/diag2: 120 idle, при W2-DELTA ongoing n=810 (флинг был). **Причина структурная:** Android touch-флинг идёт wheel/momentum-путём (`tracked_scroll_operation`, где W2-DELTA), а не через compositor fling controller (`scroll_for_fling_step`/`dispatch_scroll_fling_step`) → хуки не выполняются. **Нельзя трактовать как «W1=0»/«лагов нет»** — T1 не снят; нужен хук в wheel-путь (diag4).
- **T3 (R1-CAD):** fling-строк нет (та же причина — `FLING_UNTIL_US` не выставляется); только idle: Tecno — reported/request **60.0** (diag3) / **120.0** (diag2), has_tick=1 (кроме n=1), интервал **16.3–17.3 мс = 60 Гц** (при REFRESH-RATE 60↔120 во время скролла); Moto (q4-jit) — 38 idle-строк, rate 120.0, has_tick=1, интервал 7.45–8.2 мс (120 Гц). **R1 в момент флинга = не снято**; «reported=60/has_tick=false при флинге» данными не подтверждается (в idle reported 60–120, has_tick 0 только на 1-м тике). T3 = partially (idle only).
- **T2/T4 — валидны, сошлись Tecno↔Moto** (см. таблицу): applied = css×dpr_tree без недокрута; scroll не в tile key.

## 4. Итоги для lead (кратко)
1. **Q2 S0 снят** (Tecno, 5 прогонов, sort1-only, simpleperf run-as WebContent, 14.3–15.2k сэмплов/прогон, 41.36M сравнений, sort1 3055–3157 мс): **frame-entry 31.5–32.0% всех сэмплов (median 31.57)**; compare 20.7%; merge-loop 14.0%; writeback 7.4%; **JIT-код компаратора 12.3–13.0% (present с 1-го прогона — разницы 1–2 vs 3–5 нет)**; js-interpreter handlers 0.2%; other 14.4%. **Компаратор — JIT-site** (afa5-класс применим), не interpreter-only; body не в интерпретаторе.
2. **Гейт frame-entry ≥40%:** строго по всем сэмплам — **31.57% < 40% → не взят**; от libjs-runtime (без JIT-кода/other) — **~42.8% ≥ 40%** (пограничный). Вывод: S1 — ограниченный трек (потолок ~треть CPU sort1), не «взять ≤2.8»; открывать/нет — решение lead.
3. **T1 = NO DATA** (diag2+diag3; хук не в том пути; fling на Android — wheel/momentum-путь `tracked_scroll_operation`). **T3-fling = NO DATA** по той же причине (idle: reported 60–120, has_tick=1, 16.3–17.3 мс). **T2/T4 — подтверждены** (applied=css×dpr 0.9994–1.0004 при dpr 3.0; scroll_in_key=0/key_delta=0/anchor=0/plan_reads=some), совпало с Moto-контролем q4-jit.
4. Дальше: diag4 с W1/R1-хуком в wheel-путь (или отказаться от T1 как непроверяемого этой архитектурой); Q2: решение по S1.

## 5. Состояние устройств после работы
- **Tecno:** возвращён на **финал `Limes-0581-release.apk` vc56 / `0.5.8.1`** (`install -r`), флаги — только `gpu-compositor-active.flag` (diag/q1-флаги и логи удалены), `peak_refresh_rate=120.0`, `min_refresh_rate=60`, `tran_refresh_mode=120`, `stay_on_while_plugged_in=7`, `screen_off_timeout=1800000`, accel=1, user_rotation=0 — как было (не менял); unlocked; открыта wiki Main_Page (mean 217.2); `adb reverse` 8138/8139 сняты; node-серверы остановлены; `/data/local/tmp/q2s*` и `files/q2s*` удалены.
- **Moto:** 0.5.8.1 vc56 (0.5.8.1), только `gpu-compositor-active.flag`, unlocked, tenlux — clean (проверено read-only; в этом блоке Moto не занимал).
- **lb-msaa:** `feat/057-candidate` clean (`6a17a57d1ab`); ветки `feat/059-phase0-diag` (`153ebfc560d`→`860335ba9c5`→`00aab4efa62`), `feat/059-profileable` @`c3f7c57f786`, `feat/059-debuggable` @`89d635e2a50` (тест-сборки, не мержены).
- **Прочее:** `r22-sort1only.html` добавлен в `_work/media-test` (профилировочный вариант r22-classic3: только sort1-цикл); `wiki-copy` использована как fallback (remote Wikipedia периодически 000).
