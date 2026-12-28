# RECOVERY — q4-porter: мои правки 0.5.x (Q4 JIT wave / портер)

**Дата:** 2026-12-29 ~04:20–04:50 VLAT. **Источник:** мой контекст сессии + файлы на `E:` (WSL `/root` не трогал, ничего не запускал/не собирал; только чтение E: и копирование).
**Коротко:** в 0.5.4 у меня per-site zoom (вошёл в 0.5.4), в 0.5.5 — только аудит full-source (кода нет), в **0.5.6 — Q4 V2 caller-slot** (главный code-вклад; полный diff сохранён рядом), в 0.5.7–0.5.10 — моего кода нет (Q4-хребет/волны и фиксы делал q4-jit-dev, в т.ч. фикс регресса от моего closures-gate).

---

## 1. Что сохранил рядом (в этой папке)

| файл | что |
|---|---|
| `q4-porter-q4v2-callerslot.patch` | **ПОЛНЫЙ diff Q4 V2**: 5 файлов, +306/−5, 23 077 Б; `git diff e8747fb868d..c9f3a5bf6eb -- Libraries` (host-ветка). Готов к `git apply` на базу **`e8747fb868d` (release/0.5.5)**. |
| `q4-porter-Q4-V2-CALLERSLOT-055.md` | полный отчёт по Q4 V2 (механизм, GCh-ревью §12, Android §13, независимый QA §14) |
| `q4-porter-PERSITE-ZOOM.md` | отчёт per-site zoom (0.5.4; task-117) |
| `q4-porter-ACCUM-054.md` | отчёт combined staging 0.5.4 (merge zoom + compute-prod; task-123) |
| `q4-porter-FULLSRC-REVIEW-PORTER.md` | аудит full-source staging (task-133, read-only; кода не менял) |
| `q4-porter-scripts/z18-apply.py` | **скрипт применения per-site zoom** (содержит полный новый `SiteZoomStore.kt` и все правки WebView/WebViewImplementation/JNI; 24 КБ) |
| `q4-porter-scripts/z19-build.sh`, `a03-build.sh` | скрипты сборки тех этапов |
| `q4-porter-scripts/r30-android-build.sh` | как я собирал Q4 V2 APK (ветка `feat/q4v2-056`, cherry-pick, JIT ON, `:assembleStandardRelease`) |
| `q4-porter-scripts/{build-host.sh,host-rebuild.sh,run-test262.sh,verify.sh,gate_test.py,run_r.py}` | host-сборка/прогоны Q4 V2 (Test262, r35/r41 IR/exit/timing, closures-gate тест) |
| `q4-porter-scripts/device/*` | device-harness (копия QA `v2.py` с D=q4v2/device + `basic_sites.py` и пр.) |
| `q4-porter-zoom-src/{WebView.kt,WebViewImplementation.kt,LadybirdActivity.kt}` | копии исходников из `q4-team/persitezoom/src/` (WebView.kt — с zoom-кодом; остальные — как сохранялись; эталон правок — `z18-apply.py`) |

**Чего на E: нет (было только в /root):** git-репозитория и веток/коммитов (объекты), worktree, build-каталогов (`Build/host-jit-q4p`, `.cxx`, host `bin/js`/`test262-runner`), `/root/lb-msaa` и `/root/lb-porter-host`; исходников движка целиком. APK Q4 V2 на E: есть: `q4-team/q4v2/Limes-055-q4v2.apk` (95 329 191 Б, sha256 `f827902c1872285ff20289d6059cc11d92f7c09b564992e1c12f05384871ed3f`).

---

## 2. Хронология моих правок 0.5.x

### 0.5.4 — per-site zoom (task-117 → task-123 → release 0.5.4)
- Ветка `feat/persite-zoom-054` @ **`605e2553fb4`** (от `release/0.5.3` `8f91b776488`), 1 коммит, **4 файла, +225/−17**:
  - `UI/Android/src/main/java/tech/tenlux/ladybird/SiteZoomStore.kt` — **новый** (99 строк): SharedPreferences `"site_zoom"` / JSON `hosts`, `get/put/remove/clear/all`, clamp 50–300, 100% = default → запись удаляется.
  - `UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt` — `currentHostKey`, `siteZoomStore`, `pinchZoomChanged`, `applyPageZoom(zoom, remember=true)`, `resetPageZoom()`, `onPageLoadStartedForZoom(url)`, `onMainFrameLoadFinished/Failed` → применение сохранённого %, pinch-end сохранение; меню +/−/сброс.
  - `UI/Android/src/main/java/tech/tenlux/ladybird/WebViewImplementation.kt` — `zoomLevel()`; проброс URL в `onPageLoadStartedForZoom`; вызовы finish/failed.
  - `UI/Android/src/main/cpp/WebViewImplementationNativeJNI.cpp` — JNI-геттер `nativeGetZoomLevel` → `ViewImplementation::zoom_level()`.
- Затем `feat/accum-054` @ **`6413a05482c`** (merge `feat/persite-zoom-054` поверх compute-prod-054 @28529813e61; 17 файлов +786/−48: A4-pool/depth `b6235603846` + zoom `605e2553fb4` + A3 prod `28529813e61` + merge) — staging 0.5.4-candidate; **release/0.5.4** @ `5ddb4ed9225c6d9094e6ab6532672bb6a2119a34` = accum-054 + bump (не мой bump). Мой вклад в 0.5.4 = только zoom-4 файла. QA: task-120/QA-054 GO.
- Восстановление: в базе 0.5.4+ zoom уже в дереве; если база 0.5.3 — `q4-porter-scripts/z18-apply.py` (затем `z19-build.sh`). Отчёт `q4-porter-PERSITE-ZOOM.md`.

### 0.5.5 — кода от меня нет
- 0.5.5 (`e8747fb868d`) = DNS-пресеты, скроллбар, DoH, bump (webgpu-msaa-dev и др.). Я в это время делал read-only аудит full-source staging (`FULLSRC-REVIEW-PORTER.md`) и готовил Q4 V2. Никаких моих изменений в `release/0.5.5` нет.

### 0.5.6 — Q4 V2 caller-slot (главный code-вклад; task-144, Android-этап)
**Что это:** standalone-компиляция JS-builtin'а (`CompileTarget::Builtin`, map/find/filter и т.п.) строит вызов своего callback'а из **caller-slot** — call-site feedback'а вызывающего, который передал builtin'у callback. Раньше standalone брал своё общее (полиморфное) feedback → generic `CallSlowPath` (`Call:1`) либо (при моно на момент compile) inline первого callback'а с 10×`BadCallTarget` exit → discard → recompile. После: 1 компиляция на builtin, hot-path — инлайн callback'а (`Call:0`), любой другой callback — cold `CallSlowPath` в том же коде, **0 exits/0 discards** (host), 0 шторма.

**Коммиты (один и тот же код в двух ветках):**

| sha | где | что |
|---|---|---|
| **`d34694a98a8`** | host `/root/lb-porter-host`, ветка `feat/q4v2-callerslot-055` (parent `e8747fb868d`) | Q4 V2 caller-slot; 5 файлов +274/−5 |
| **`c9f3a5bf6eb`** | та же ветка (tip; parent `d34694a98a8`) | GCh review fix: explicit closures gate (+42/−10) |
| `3ccdc06d34e` | Android `/root/lb-msaa`, ветка `feat/q4v2-056` (от `e8747fb868d`) | cherry-pick `d34694a98a8` (тот же diff) |
| `b869bef5e445836ef4a210afff7bd73678102ec3` | `feat/q4v2-056` tip | cherry-pick `c9f3a5bf6eb`; **из него собран APK** `Limes-055-q4v2.apk` (95 329 191 Б, sha256 `f827902c…71ed3f`, vc45/0.5.5) |
| `b15fb8485651fb50ebb6ca857bebd4162a6bc73f` | `feat/056-integration` | merge Q4 V2 (`b869bef5e44`) в integration (parents `48e6c6db381` + `b869bef5e44`) — по `release-056/INTEGRATION-056.md` |
| release/0.5.6 @ `7618ef7653a` | `release/0.5.6` | 0.5.5 + merge A3H `48e6c6db381` + merge Q4 V2 `b15fb848565` + DNS-UX + bump; QA-056: r35 24/r41 23, mff 3, стресс 25/25 → **Q4 V2 вошёл в 0.5.6** |
| `03fb9a1fdc0` | 0.5.7-эра, **q4-jit-dev, не я** | фикс регресса 0.5.5→0.5.6 (find/findIndex +13 мс из-за моего closures-gate): fall-through к собственному feedback для closures/без caller-slot (identity-dispatch только для named). `Q4-P4-REGRESSION.md`/`Q4-MIN-WAVE-RESULT.md` |
| `dbd459db68c`, `6cb769d120e` | q4-jit-dev, не я | includes-скан как indexOf; int32 fast path (0.5.8-кандидат) |

> **ВАЖНО для восстановления:** если база = 0.5.6+ или 0.5.10 (`ddf598ef20b6`) — **мой Q4 V2 уже в дереве; patch применять НЕ надо**. Причём в 0.5.7+ closures-gate из `c9f3a5bf6eb` уже заменён фиксом q4-jit-dev `03fb9a1fdc0` (fall-through к собственному feedback для closures). Патч нужен только если восстанавливаем дерево **0.5.5 (`e8747fb868d`)** и хотим Q4 V2: `git apply q4-porter-q4v2-callerslot.patch` (даст эквивалент `3ccdc…`+`b869…`/`d346…`+`c9f3…` — два коммита в одном diff).

**Изменённые файлы (полный diff — в `q4-porter-q4v2-callerslot.patch`):**
1. `Libraries/LibJS/Rust/src/runtime/native_javascript_backed_function.rs` (+38 в итоге): поля GC-объекта `caller_feedback_executable: Cell<Option<Gc<Executable>>>`, `caller_feedback_slot: Cell<u16>`, `caller_feedback_closures: Cell<bool>` (strong Gc — по GCh-ревью так и оставить: weak ломает liveness цепочки guard-константы); init в `create`; методы `set_caller_feedback(executable, slot, closures)`, `clear_caller_feedback()`, `caller_feedback() -> Option<(Gc<Executable>, u16)>`, `caller_feedback_is_closures() -> bool`.
2. `Libraries/LibJS/Rust/src/interpreter/slow_paths/feedback.rs` (+49): новая `pub fn record_caller_slot_for_callback(vm, frame, pc, builtin)` — проверяет `target == builtin`, `forwarded_target().is_some()`, `forwarding == Callback`; при `FORWARDED_POLYMORPHIC` → `clear_caller_feedback()`; иначе `closures = flags & FORWARDED_CLOSURES`, `set_caller_feedback(executable, call_feedback_slot, closures)`.
3. `Libraries/LibJS/Rust/src/interpreter/slow_paths/calls.rs` (+2): в `record_callback()` после `record_forwarded_call(...)` → `feedback::record_caller_slot_for_callback(vm, frame, pc, builtin);`.
4. `Libraries/LibJS/Rust/src/jit/snapshot.rs` (+74): helper `builtin_callback_call_slot(executable)` — сканирует байткод, ищет `Call` с `u32::from(call.callee.0) == arguments_base` (`registers_and_locals_count + constants.len()`); в `SnapshotBuilder` поля `caller_feedback: Option<(Gc<Executable>, u16, bool)>`, `builtin_callback_slot: Option<u16>`; в `capture_snapshot` для `CompileTarget::Builtin` берёт `caller_feedback()`/`caller_feedback_is_closures()` у running builtin'а; в `executable_snapshot` при сборке строки call-feedback для callback-call slot'а: `row.forwarded = self.forwarded_call(caller_call, entry)` (target = callback вызывающего, `inline_executable` = его инлайн-кандидат, добавляется в entries) + `row.flags |= FORWARDED_CLOSURES` если closures.
5. `Libraries/LibJS/JIT/Rust/src/builder/inlining.rs` (+148): (а) `callback_call_feedback`: гейт `executable.builtin` (не только `is_inlined_builtin()` — у root builtin'а `function == None`); для inlined — как раньше `function.inline.callback`, для standalone — `self.snapshot[...feedback.call].get(slot).and_then(forwarded_callback)`; (б) в `try_inline_call` ветка `if self.function.executable.builtin`: `function.inline.is_some()` → `checked_call` как раньше; standalone: `if closures { return Ok(None); }` (явный closures gate), иначе `try_inline_standalone_callback(instruction, index, target)` — **новый fn**: `BranchTaggedEquals(callee, boxed_object(target))` → fast: `inline_call` callback'а (без callee-check) / `try_direct_call_of_function` / slow; cold: `try_build_slow_path_call`; `join_blocks` + phi + `write(dst)`.

**Проверки (подробно — в отчёте):** host Test262 JIT full **53 530/579/2/0, per-file diff 0**; host r35: blocks 27→24, builtin-компиляций 2→1, BadCallTarget exits 30→0, discards 3→0, median 98.8→84.6 мс; r41: 26→23, 30/3→0/0, 180.0→162.9 мс; device (Moto, QA-054 baseline): r35 compiled 27→24 (mff 6→3), r41 26→23, mff 3 строки (`find 87/61 csp2`, `map 108/102 csp3`, `filter 118/117 csp3`), в каждой `CallSlowPath.Call:1` (холодный fallback), 0 крашей; 13 страниц все pass; независимый QA q4-qa (task-151): **GO с оговорками**, стресс PASS 25/25, A/B baseline→candidate −5…−19 %. Тайминги/`exits` на устройстве — оговорки (jitdiag не печатает exits; host-only 30→0).

### 0.5.7–0.5.10 — моих правок нет
- В `release-057`/`release-058` документах `q4-porter` не упоминается (проверено grep по E:). Q4-хребет (`afa5`/`de671e7551b`, `834c1a8a2a1`, `92db3f5e81e`, `e249f17158e`), Q4 min-wave (`feat/q4-min-wave` @ `868eccae8d1`), p4-фиксы (`03fb9a1fdc0`, `dbd459db68c`, `6cb769d120e`), 0.5.8/0.5.9/0.5.10 JIT-волны и пр. — **q4-jit-dev и др.**; в 0.5.9/0.5.10 — Q2/Q1/startpage/radio (webgpu-msaa-dev, lead и др.). Не приписывать мне.

---

## 3. Если /root не вернётся: как восстановить мой вклад

1. **Достать базу движка** (0.5.10 `ddf598ef20b6` по `INCIDENT-ROOT-LOSS-2026-12-29.md`, либо 0.5.6 `7618ef7653a`, либо 0.5.5 `e8747fb868d` + коммиты). В 0.5.6+ всё моё уже внутри — **ничего применять не нужно**.
2. **Только если база 0.5.5** (`e8747fb868d`): `cd repo && git apply .../q4-porter-q4v2-callerslot.patch` → проверить `git diff --stat` = 5 файлов, +306/−5; собрать host (`q4-porter-scripts/build-host.sh` — требует `/root/lb-hosttest/Build/vcpkg-release`, `libjs-test262`, `test262`; сверить пути) и APK (`q4-porter-scripts/r30-android-build.sh` — пути `/root/lb-msaa`, `/root/android-sdk`, `/root/lb/vcpkg_android`, signing `/mnt/e/Workspace/_private/ladybird-signing.txt`; НЕ запускать при живом WSL-хосте вслепую — перечитать переменные).
3. **0.5.4 zoom**: на 0.5.4+ уже в дереве; на 0.5.3 — `q4-porter-scripts/z18-apply.py` (в нём и `SiteZoomStore.kt`, и правки; сверить пути `UI/Android/...` в начале скрипта) + `z19-build.sh`.
4. **APK-артефакты на E:** `q4-team/q4v2/Limes-055-q4v2.apk` (Q4 V2-кандидат, 0.5.5); `release-055/limes-0.5.5-arm64.apk` (owner-state 0.5.5); `release-054/*`, `q4-team/accum-054/Ladybird-053-accum-054.apk`, `q4-team/persitezoom/Ladybird-053-persitezoom.apk` — historic; `release-056/…` APK 0.5.6 (уже с Q4 V2 — см. release-056 каталог), `release-058/…` 0.5.10.
5. **Host-бинарники/логи**: на E: только текстовые артефакты/скрипты (`q4-team/q4v2/{final,baseline,run,test262,device}` — IR/логи/JSON); бинарники `bin/js`, `bin/test262-runner` были только в /root (пересобрать).

## 4. Ссылки на отчёты (E:)
- `q4-team/Q4-V2-CALLERSLOT-055.md` (полный, §1 механизм, §3–4 цифры/ограничения, §9 план Android, §10 0.5.6-нужды, §11 multi-slot оценка, §12 GCh, §13 Android, §14 QA)
- `q4-team/q4v2/QA-Q4V2.md` (независимый QA), `gch-055/GCH-Q4-REVIEW.md`, `gch-055/GCH-055B-REVIEW.md`
- `release-056/INTEGRATION-056.md`, `release-056/QA-056.md`, `release-057/Q4-MIN-WAVE-RESULT.md`, `release-057/Q4-P4-REGRESSION.md`
- `q4-team/PERSITE-ZOOM.md`, `q4-team/ACCUM-054.md`, `release-054/BUILD-054.md`, `release-054/QA-054.md`
- `full-source-2026-12-26/FULLSRC-REVIEW-PORTER.md`
- `_work/media-test/r35-find-diag.html`, `r41-mapinline-probe.html` — страницы для r35/r41 (не мои; использовал)
