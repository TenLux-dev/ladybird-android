# CANDIDATE-058-INTEGRATION — 0.5.8-candidate: b7 + rv2off G57-гейт (+ shift-opt/E2-opt, dirty opt-in), Moto-смоук, план Tecno-окна

**Дата:** 28.12.2026 02:25–03:10 VLAT · **Исполнитель:** q4-jit-dev · **Ветка:** `feat/058-candidate` в `/root/lb-cand058` от `feat/dirty-dom-b7` @`64fe5653d33` · **Финальный коммит:** `c4d80a1cb00` · **b7 (`feat/dirty-dom-b7`) и `tecno-dirty.ps1` не тронуты.**
**APK:** **`Limes-058-candidate-3.apk`** — 95 627 255 Б, sha256 **`dc2c83fc916a9303c6d4385abe9a4fa2927a56bd6da673fd6d13a1473e9069f2`**, versionName `0.5.8-candidate`, versionCode 50 (`build-cand058-3.log`). Промежуточные (не для окна): candidate-1 `792fced7…` (dirty default ON), candidate-2 `f254e244…` (dirty ON + rv2-gate.txt/fake hook).
**Moto сейчас:** candidate-3 (0.5.7→0.5.8-candidate vc50), флаги чистые (только `gpu-compositor-active.flag`), unlocked, timeout 60000, stayon false; на 0.5.5 не откатывал.

## 1. Что вошло

| блок | что | откуда / коммит |
|---|---|---|
| **dirty-dom b7** | A+B3+B4fix(FIFO)+B5(live-content)+multi-rect (2 rect: 10.03% vs 58.3% на 2 кадрах) | `feat/dirty-dom-b7` @`64fe5653d33` (родитель ветки) |
| **shift-opt v3a-nozero + E2-opt** | **уже в ancestry** (merge-base b7 и `feat/vc53-scroll-shift` = `4a387364fb7`; `git merge-base --is-ancestor 6a17a57d1ab 4a387364fb7` = YES): E2 scroll-shift v2 (snapshot prev store, band shift, reverse, fallback), E2-opt v3 (sub-pixel → zero-shift fast path), **v3a: zero-shift под `shift-zero.flag` (A/B), default = v2 full repaint для sub-pixel**; флаги **opt-in** (`scroll-shift.flag`, `shift-zero.flag` — отсутствуют) | `feat/vc53-scroll-shift` @`4a387364fb7` в базе b7 |
| **G57-гейт для rv2off** | новый: UI-процесс пишет GL renderer в `gpu-renderer.txt`; Rust `renderer_v2_enabled()`: **Mali-G57 → renderer v2 OFF (old replay)**; Mali-G76 (Moto)/Adreno/unknown → ON; override: `renderer-v2-on.flag` или `renderer-v2.flag`=1/on/true/yes → ON даже на G57 (A/B), `renderer-v2-off.flag` → всегда OFF | `63f41f565e8`, `32b71cbbb41` |
| **dirty-quad default** | **opt-in, default OFF** (как b7): `dirty-quad.flag` присутствует → ON. Решение GigaChat Cloud: выгода ~1 кадр/прогон, 0.5.8 = rv2off G57-гейт. (candidate-1/2 было default ON — проверено на Moto, затем откачено `c4d80a1cb00`) | `c4d80a1cb00` |
| **версия** | `0.5.8-candidate`, versionCode **50** (owner-APK vc53 восстанавливается `install -r -d` — downgrade разрешён; проверено на Moto установкой поверх b7 vc49) | `63f41f565e8` |

**Новые файлы/места:**
- `UI/Android/.../GpuGate.kt` — EGL14 pbuffer + `GLES20.glGetString(GL_RENDERER)` в UI-процессе (один раз за процесс, вызывается из `ThemeHelper.wrap(base)` = `attachBaseContext` любой Activity → **до** старта WebContent/Compositor); пишет `files/gpu-renderer.txt` (trim + `\n`), logcat `GPU-GATE: renderer="Mali-G76 MC4" -> gpu-renderer.txt (mali_g57=false)`; ошибки/пусто → файл не пишется (гейт не срабатывает → rv2 ON, как раньше). Тест-хук: `gpu-gate-fake.txt` (если есть — его содержимое берётся вместо пробы; для симуляции G57 на Moto; в обычной работе файла нет).
- `Libraries/LibCompositing/Rust/src/lib.rs` — `renderer_v2_explicit_override()`, `gpu_renderer_is_mali_g57()` (читает `gpu-renderer.txt` из `RENDERER_V2_FLAG_DIRS`), новый `renderer_v2_enabled()`; пишет наблюдаемое состояние `files/rv2-gate.txt`: `renderer_v2=on|off explicit_off=.. explicit_on=.. mali_g57=..` (eprintln в logcat не попадает — файл для проверки на устройстве); один раз за процесс (AtomicBool).
- `Services/Compositor/CompositorState.cpp` — dirty-quad блок возвращён к b7 (flag present → ON); dirty default OFF.
- `Services/Compositor/Rust/src/presenting/mod.rs` — `dirty_quad_enabled()` = b7 (exists `dirty-quad.flag`).
- `UI/Android/build.gradle.kts` — versionCode 50 / versionName "0.5.8-candidate".
- `ThemeHelper.kt` — вызов `GpuGate.writeRenderer(base)` в `wrap()`.

**Флаги 0.5.8-candidate (итог):**

| флаг | по умолчанию | эффект |
|---|---|---|
| (нет флагов) | — | **rv2 ON** на Mali-G76/Adreno/unknown; **rv2 OFF** на Mali-G57 (гейт по `gpu-renderer.txt`); dirty-quad OFF; shift OFF |
| `renderer-v2-off.flag` | — | rv2 OFF на любом GPU (старый replay) |
| `renderer-v2-on.flag` / `renderer-v2.flag`=1/on/true/yes | — | rv2 ON даже на Mali-G57 (override гейта; `renderer-v2.flag` пустой = НЕ override) |
| `dirty-quad.flag` | OFF | dirty-quad A (partial quad-plan) ON (нужен rv2 ON) |
| `scroll-shift.flag` (пусто/`800`) | OFF | E2 scroll-shift opt-in (maxDelta default 420 / 800) |
| `shift-zero.flag` | OFF | zero-shift fast path для sub-pixel (v3a-nozero: по умолчанию v2 full repaint) |
| `band-clip-bench.flag` | OFF | диагностическая полоса 10% — **не включать** в реальные замеры |
| `gpu-gate-fake.txt` | нет | тест-хук (симуляция renderer'а); `rv2-gate.txt` — наблюдаемый вывод гейта (не флаг) |

## 2. Moto-смоук (Moto G60s, Mali-G76 MC4; candidate-3 + candidate-2 для fake-G57; dirty/smoke: `cand058/cand-smoke.ps1`, логи `dirtydom/moto-c58-*`, `moto-c3-*`, `moto-c2-*`)

| сценарий | флаги | результат |
|---|---|---|
| **default** (`e3-dom.html`, 9 с) | — | `gpu-renderer.txt`=`Mali-G76 MC4`; `rv2-gate.txt`=`renderer_v2=on explicit_off=false explicit_on=false mali_g57=false`; DAM 301/REP 301, **partial 0**, reasons `off=301`; DIRTY-QUAD enabled не логируется → **rv2 ON, dirty OFF, гейт не сработал (G76)** ✓ |
| **dirtyon** (`e3-dom.html`, 16 с) | `dirty-quad.flag` | DAM 300, REP 298, **partial 294**, reasons diff 296/first 1/unchanged 1; `rv2-gate` on/mali_g57=false; DIRTY-QUAD enabled → **dirty opt-in работает как b7** (b7-dom: partial 295/299) ✓ |
| **shifton** (tenlux release, медленный драг 1500 мс) | `scroll-shift.flag` | DAM 205/REP 205, partial 0, reasons off=205; **STORE-SHIFT: enabled (v2 … maxDelta=420px …)**, `shifted=1 shiftPx=10 delta=9724мкс band=0% rust=1 src=0`, `shifted=2 shiftPx=7 …`, всего 15 строк STORE-SHIFT (shifted+fallback), crash 0 → **shift opt-in работает**; ⚠️ `shift-zero.flag` отсутствует → zero-shift не используется (v3a-nozero; sub-pixel кадры → fallback/v2 full repaint) ✓ |
| **fakeg57** (симуляция G57; cand2) | `gpu-gate-fake.txt`=`Mali-G57 MC2` | `GPU-GATE: renderer="Mali-G57 MC2" … (mali_g57=true, fake)`; `gpu-renderer.txt`=`Mali-G57 MC2`; `rv2-gate.txt`=**`renderer_v2=off explicit_off=false explicit_on=false mali_g57=true`**; e3-dom: DAM 156/REP 152, **partial 0**, reasons **`not-quadplan=152`** (quad plan не строится), crash 0 → **гейт rv2off работает** ✓ |
| **fakeg57 + dirty** | + `dirty-quad.flag` (cand2 default ON) | `rv2-gate` off/mali_g57=true; reasons `not-quadplan=155`, partial 0 → на G57 rv2off отключает quad-plan целиком (dirty-флаг не помогает) ✓ |
| **g57over** | fake G57 + `renderer-v2-on.flag` + `dirty-quad.flag` | `rv2-gate`=**`renderer_v2=on explicit_off=false explicit_on=true mali_g57=true`**; DAM 286/REP 283, **partial 280**, diff 281 → **override rv2on работает** (так мерить dirty A на G57) ✓ |
| **rv2off (explicit)** (cand1) | `renderer-v2-off.flag` | reasons `not-quadplan=153`, partial 0, crash 0 → явный opt-out работает ✓ |
| **fakeg57flag1** | fake G57 + `renderer-v2.flag`=1 + dirty | (тот же override через значение флага; проверено логикой `explicit_on`; см. `moto-c2-*`/`moto-c3-*`) |
| x500 / scroll (без флагов) | — | см. §3 (q4-qa) |

**Вывод Moto:** candidate-3 на Moto = b7-поведение по умолчанию (rv2 ON как раньше, dirty opt-in, shift opt-in; multi-rect в силе) + новый G57-гейт, который на Mali-G76 не срабатывает; на симулированном `Mali-G57` гейт выключает rv2 (old replay, `not-quadplan`, partial 0), override `renderer-v2-on.flag` возвращает rv2 ON (partial как b7). **0 крашей** во всех сценариях.

## 3. Регрессия q4-qa на candidate-3 (x500 + scroll_probe, дефолт без флагов)

**q4-qa, `dirty-moto-regress/candidate/QA-058-CAND3.md` (candidate-3, дефолт — без флагов; dirty/shift не включались; vc50/0.5.8-candidate ✓):**
- **x500 ×3:** 106.7 / 103.7 / 103.2 → **median 103.7**; fence чист (timeouts 0, fallbacks 0), 0 крашей → **≈ b7-base 103.8** (ref: base vc53 104.8, b7 dirty 103.2, b5 dirty 105.2, rv2off 101.8); медиана чуть ниже 104 (на 0.3) в ночном bimodal-состоянии (run1 106.7) — как b7-base.
- **scroll_probe tenlux ×5 (15 reps):** 7 good / 8 slow; good medians **8.35–8.38** (мед. 8.37), p95 41.6–50.0, jank15 21.4–37.3; slow 33.32–33.42. Контроль **b7-base в том же окне** (×3 = 9 reps): 6 good / 3 slow, good medians 8.34–8.38, p95 33.4–53.7 → **cand3 ≈ b7-base** (slow 8/15 vs 3/9 при таких n — в шуме; Fisher p≈0.4; slow — би-модальность Moto). **Признаков регрессии нет; дефолт = b7-base.** 0 FATAL/ANR.
- После: candidate-3 оставлен, флаги чистые, unlocked ya.ru, stayon off/timeout 60000, 0 крашей; `gpu-renderer.txt`=`Mali-G76 MC4`; 8123/8097 сняты.

**Доп. проверка гейта на Moto (cand3, fake):** `gpu-gate-fake.txt`=`Mali-G57 MC2` + `renderer-v2.flag`=1 + `dirty-quad.flag` → `rv2-gate.txt`=`renderer_v2=on explicit_off=false explicit_on=true mali_g57=true`; e3-dom: DAM 300/REP 296, **partial 293**, diff 294 → **override через `renderer-v2.flag`=1 тоже работает** (`moto-c3-fakeg57flag1-*`).

## 4. Tecno-окно (~4:00): скрипты и приоритеты

**`release-058\tecno-dirty\tecno-dirty.ps1` = v2-скрипт окна (обновлён 02:52)** — план ниже на **candidate-3** (полный v2: rv2off real full + quad-plan статус + shift-opt + dirty A; `-Profile full|short|min`; `-DryRun` проверен: `test APK …Limes-058-candidate-3.apk (sha256=dc2c83fc…)`, 14 прогонов full; `-ParseOnly` проверен). Тот же скрипт лежит как `tecno-candidate.ps1` (копия). Summary `tecno-dirty\tecno-cand-summary.txt`, логи `tecno-<tag>-{diag,logcat,crash}.txt|png`.
**`release-058\tecno-dirty\tecno-dirty-b7.ps1`** — прежний b7 A-скрипт (без изменений; `-DryRun`: `install …Limes-057-vc53-dirtydom-b7.apk (sha256=83304cae…)`, e3-dom-mut ON/OFF ×3/3; restore owner-state) — запасной/для «чистого» A-замера на b7 (rv2 ON по умолчанию).

План `full` (порядок = приоритет lead: сначала rv2off real full, потом shift, потом dirty):

| # | tag | страница / действие | флаги | что показывает |
|---|---|---|---|---|
| 1–3 | `rv2off-release`, `rv2off-main`, `rv2off-wiki` | tenlux release / tenlux.tech / wiki «Россия»; загрузка 14 с + медленный драг 1500 мс + 3 с | perf-stats+gpu-sync+gpu-diag; **default → гейт rv2off на G57** | **rv2off real full**: `rv2-gate.txt` (`renderer_v2=off mali_g57=true`), `gpu-renderer.txt` (должен быть `Mali-G57 …`), `gpuWait` (`FRAME-COST(gpu-sync): … gpuWait p50/p95`), `LBSwap fps`, DAM/REP; `QUADPLAN: 0 lines` (quad plan не строится при rv2off) |
| 4–6 | `qp-release`, `qp-main`, `qp-wiki` | те же страницы/драг | + `renderer-v2-on.flag` + `dirty-quad.flag` | **quad-plan статус на G57 при rv2 ON**: `QUADPLAN-PLAN: quads=… rejected_runs=… raster_runs=…`, E3 reasons (`not-quadplan`/partial) — как на Moto main/wiki (были not-quadplan), или иначе |
| 7–8 | `shift-release-1/2` | tenlux release, драг 1500 мс | perf-stats+gpu-sync+gpu-diag+**`scroll-shift.flag=800`** (гейт: rv2off; band-clip-bench НЕ включается; dirty off) | **shift-opt real full**: `STORE-SHIFT: shifted=… shiftPx=… band=%` vs `fallback=…`, `gpuWait`, `LBSwap`, DAM/REP, partial (=0), `src`/`rust` |
| 9–11 | `dirty-on1..3` | e3-dom-mut 8 с | + `renderer-v2-on.flag` + `dirty-quad.flag` | **dirty A на G57**: partial=1 (`1035×265@40,665`), `DIRTY-QUAD: partial=… rect=…`, `gpuWait`; (= b7 ON-режим, rv2 принудительно ON) |
| 12–14 | `dirty-off1..3` | e3-dom-mut 8 с | + `renderer-v2-on.flag` (dirty OFF) | OFF-эталон для A (full, `gpuWait`) |

`-Profile short`: `rv2off-release`, `rv2off-main`, `qp-release`, `qp-main`, `shift-release-1`, `dirty-on1..2`, `dirty-off1..2` (9 прогонов). `-Profile min`: `rv2off-release`, `rv2off-main`, `shift-release-1`.

**Рекомендация:** если окно 5–6 мин — **`tecno-candidate.ps1 -Profile full`** (14 прогонов; candidate = b7 + rv2off-гейт + shift-opt: покрывает (2) rv2off real full release+main+wiki, (3) shift-opt real full, (1) dirty A ON/OFF ×3 — но A на G57 идёт с `renderer-v2-on.flag`, что эквивалентно b7-пути); если 3 мин — `-Profile short`; если совсем коротко — `-Profile min` (только rv2off real full + shift). `tecno-dirty.ps1` (b7) — как запасной/для «чистого» A-замера (rv2 ON без override). Оба скрипта делают **RESTORE owner-state** в `finally`: owner APK `release-057\Limes-057-vc53-i32-q1.apk` (`install -r -d -t` — downgrade vc50→vc53 ok), снять все тестовые флаги (вкл. `renderer-v2-on/off.flag`, `renderer-v2.flag`, `dirty-quad.flag`, `scroll-shift.flag`, `shift-zero.flag`, `band-clip-bench.flag`, `gpu-gate-fake.txt`), **удалить `gpu-renderer.txt`, `rv2-gate.txt`** (owner-state их не имел), rotation 1/0, stayon false, timeout 60000, DNS не трогаем (сверка before/after), запуск tenlux, проверка `DNS-NOTIFY probe ok=true`, `presentMode=1000111001`, unlocked, flags=только gpu-compositor-active, fatal 0 → `OWNER-STATE OK`.
⚠️ **Риск/что проверить на Tecno первым делом:** `gpu-renderer.txt` должен содержать `Mali-G57 …` (EGL `GL_RENDERER`; на Moto — `Mali-G76 MC4`). Если строка на Tecno окажется другой (напр. `Mali-G57 MC2` — ок; если без "Mali-G57" или пусто) → гейт не сработает (rv2 ON) — видно по `rv2-gate.txt` (`mali_g57=false`) и `QUADPLAN-PLAN`; тогда rv2off включается флагом `renderer-v2-off.flag` (2-й прогон). `texno-dirty.ps1` (b7) от этого не зависит.

## 5. Что мерить на Tecno (ожидания/критерии)

- **rv2off real full** (release/main/wiki, default candidate): `rv2-gate.txt`=`renderer_v2=off … mali_g57=true`; `QUADPLAN` 0 строк; E3-REPAIR reason=`off`/full (dirty off); `gpuWait` p50/p95 и `LBSwap fps` (медиана по стабильным окнам); сравнить с ref: rv2off на Moto 9.6–10.5 мс; на Tecno ожидание — rv2off real (не band 7.1!). band-clip-bench 10% (7.1 мс) — только диагностика, не полноценный full scroll.
- **shift-opt** (`scroll-shift.flag=800`, rv2off): должны пойти `STORE-SHIFT: shifted=… shiftPx=… band=%`; `fallback` — только sticky/oversize/sub-pixel (zero-fast OFF — v3a-nozero); `gpuWait/LBSwap`; ожидание 9–11 мс (на Tecno НЕ замерялось); partial=0; `src=1`/no-prev=0.
- **quad-plan статус на G57**: `QUADPLAN-PLAN` (quads/rejected/raster_runs) и E3 reasons для release/main/wiki с rv2 ON: `not-quadplan` (как Moto) → dirty-quad на этих страницах не применим; если quad-plan/partial — отметить.
- **dirty A** (ON/OFF ×3, rv2 ON): partial=1 `1035×265@40,665`, `gpuWait` ON vs OFF; как на b7-замере.

## 6. Артефакты

- Ветка/worktree: `/root/lb-cand058` `feat/058-candidate` @`c4d80a1cb00` (коммиты `63f41f565e8` → `32b71cbbb41` → `c4d80a1cb00`); `feat/dirty-dom-b7` @`64fe5653d33` не тронут; `lb-msaa` clean (`feat/057-candidate`).
- APK: `release-058/Limes-058-candidate-3.apk` (sha `dc2c83fc…`; 1=`792fced7…`, 2=`f254e244…`); логи сборки `build-cand058-{1,2,3}.log`.
- Патчи: `release-058/cand058/{apply_c.py, apply_c2.py, apply_c3.py, cand-smoke.ps1, cargo-check.sh, syntax.py}`.
- Moto-логи: `dirtydom/moto-c58-*` (cand1: dirtyoff/shifton/fakeg57*/rv2off — до fake-хука), `moto-c2-*` (cand2: default/fakeg57/g57over/fakeg57dirty), `moto-c3-*` (cand3: default/dirtyon/shifton/fakeg57flag1).
- Tecno: `release-058/tecno-dirty/tecno-dirty.ps1` (= `tecno-candidate.ps1`, v2-план на candidate-3) + `tecno-dirty-b7.ps1` (b7 A-скрипт, без изменений).
- Регрессия q4-qa: `release-058/dirty-moto-regress/candidate/` (+ отчёт QA).

## 7. Осталось / замечания

- Tecno-прогон — окно ~4:00; после него: если rv2off real full + shift-opt подтвердятся — 0.5.8-candidate можно двигать в релиз; dirty-quad остаётся opt-in.
- `gpu-gate-fake.txt` — тестовый хук в GpuGate (без файла не влияет; можно убрать перед релизом или оставить для диагностики).
- `rv2-gate.txt`/`gpu-renderer.txt` — диагностические файлы в files/ (не флаги; owner-state их не имел — скрипт удаляет при restore).
- Kotlin EGL-проба: на Moto даёт `Mali-G76 MC4`; на Tecno не проверялась (окно). Если EGL-проба упадёт/вернёт пусто → гейт не сработает (rv2 ON) — не ломает поведение (как 0.5.7), но rv2off на G57 тогда только флагом.
- `renderer-v2.flag` пустой на G57 — НЕ override (гейт остаётся off); для override — `1`/`on`/`true`/`yes` или `renderer-v2-on.flag`.

## 8. Tecno-окно 03:40–03:56 VLAT — ВЫПОЛНЕНО (14/14 прогонов; candidate-3; `tecno-window-full-run.log`, `tecno-dirty/tecno-<tag>-*`, `tecno-dirty/tecno-cand-summary.txt`)

**Старт 03:41:02, install candidate-3 03:41:22, прогоны 03:41:32–03:45:48; restore-фикс 03:54–03:55.** Все 14 прогонов отработали, **0 FATAL/ANR / 0 крашей** (crash=0 во всех). `gpu-renderer.txt` = **`Mali-G57 MC2`** (EGL GL_RENDERER на реальном Tecno) → `rv2-gate.txt` = **`renderer_v2=off explicit_off=false explicit_on=false mali_g57=true`** → **G57-гейт rv2off сработал на реальном Tecno** ✓.

### 8.1 rv2off real full scroll (дефолт candidate-3: гейт → rv2off; флаги perf-stats+gpu-sync+gpu-diag)
| страница | DAM/REP | partial | reasons | gpuWait p50 / p95 (мкс) | LBSwap fps | QUADPLAN |
|---|---|---|---|---|---|---|
| **release-0.5.5** | 159/156 | 0 | off=156 | **9560 / 11695** (1 строка FRAME-COST) | n=3: 18.8 / **58.1** / 58.1 (steady 55.7–58.1; raw incl старт 0.7/0.3) | 0 строк |
| **main (tenlux.tech/)** | 617/615 | 0 | off=615 | 12067/26853, 17090/26831, 16783/25784, 15641/19859, 15004/18262 → **p50 12.1–17.1 мс**, p95 18–27 мс | n=13: min 20.6 **med 42.9** max 61.6 | 0 строк |
| **wiki («Россия»)** | 660/650 | 0 | off=650 | 7238/20502, 6275/7558, 6320/7691, 7425/9743, 9512/10142 → **p50 6.3–9.5 мс**, p95 7.6–20.5 мс | n=11: min 6.8 **med 59.6** max 76.8 | 0 строк |

→ **rv2off real full на G57:** release **9.56 мс / 58.1 fps**, main **12–17 мс / 42.9**, wiki **6.3–9.5 мс / 59.6** (все — old replay, quad plan не строится; `off` = dirty off). Это НЕ band-clip-bench 10% (7.1 мс) — полноценный full-scroll рендер.

### 8.2 quad-plan статус на G57 (rv2 принудительно ON: `renderer-v2-on.flag` + `dirty-quad.flag`; rv2-gate `on explicit_on=true mali_g57=true`)
| страница | DAM/REP | partial | reasons | QUADPLAN-PLAN / QUADPLAN |
|---|---|---|---|---|
| **release-0.5.5** | 82/81 | **1** (`t=2880`: `304×120@60,36`; msaa: changed_quads=1) | scroll=75, first=3, diff=2, unchanged=1 | план ЕСТЬ: `quads=123 rejected_runs=11 raster_runs=84`; `reason=ok` ×3; скролл → full (scroll) |
| **main** | 695/694 | 0 | **not-quadplan=692**, first=1, unchanged=1 | план `n=1: quads=1 rejected=0 raster=1`; `reason=ok` ×24 → **not-quadplan** (как Moto: страница = 1 квад + 1 raster) |
| **wiki** | 711/696 | 0 | **not-quadplan=694**, diff=1, first=1 | план `quads=5 rejected=8 raster=6`; `QUADPLAN: reason=paint-vector-image` ×23 → **not-quadplan** (как Moto) |

→ На G57 (как и на Moto): main/wiki — `not-quadplan` (dirty там не применим); release — quad-plan есть, но при скролле `scroll→full`, partial только на загрузке. dirty A на G57 возможен (override rv2on).

### 8.3 shift-opt real full scroll (дефолт-гейт rv2off + `scroll-shift.flag=800`; band-clip-bench НЕ включался; dirty off)
| прогон | DAM/REP | partial | reasons | gpuWait p50/p95 (мкс) | LBSwap fps | STORE-SHIFT |
|---|---|---|---|---|---|---|
| shift-release-1 | 161/157 | 0 | off=157 | **8996 / 9396** | 17.9 / **59.1** / 59.1 | 7 shifted + 6 fallback строк |
| shift-release-2 | 164/157 | 0 | off=157 | **8935 / 9847** | 17.7 / **59.1** / 59.1 | 7 shifted + 6 fallback строк |

Детали shift-release-1: `STORE-SHIFT: enabled (v2 … maxDelta=800px; reverse ok; fallback=sticky/delta0/oversize/resize)`; fallback=1..3 — старт (prev/rust ещё не готовы); **shifted=1 shiftPx=13 delta=12667мкс band=1% rust=1 src=0; shifted=2 shiftPx=11 delta=11001 band=0%; shifted=3 shiftPx=23 delta=23409 band=1%; shifted=30 shiftPx=11; shifted=60 shiftPx=11; shifted=90 shiftPx=8; shifted=120 shiftPx=2** (всего 120 shifted-кадров); fallback=4 delta=734мкс ok=1 small=1 (sub-pixel → v2 full repaint, `shift-zero.flag` OFF = v3a-nozero), fallback=5 delta=332мкс; `src=0` везде. → **shift-opt на G57 работает в конфигурации rv2off+shift**: gpuWait **8.94–9.00 мс** vs rv2off 9.56 мс (−4…−6%), LBSwap 59.1 ≈ 58.1 (в пределах шума, 2 прогона); band 0–1% (shiftPx 2–23 px из 2285). Замечание: `first: System.Object[]` в печати summary — косметика (Format-Metrics), сами строки STORE-SHIFT в summary/логах полные.

### 8.4 dirty A на G57 (rv2on override: `renderer-v2-on.flag`; e3-dom-mut 8 с)
- **ON ×3** (`+dirty-quad.flag`): DAM 5, REP 4, **partial=1**: `#mut: t=3996 / 3969 / 3985 → 977×408@49,798 painted=977×408`; reasons diff=2/first=1/unchanged=1; `QUADPLAN-PLAN quads=78 rejected=2 raster=79`; rv2-gate `on explicit_on=true mali_g57=true`.
- **OFF ×3** (`без dirty`): DAM 5, REP 5, **partial=0**, reasons off=5.
- ⚠️ **gpuWait/LBSwap для dirty ON/OFF на Tecno не снялись**: e3-dom-mut 8 с = ~5 кадров → `FRAME-COST(gpu-sync)` (печатается при n=120) не выводится; сравнить время ON vs OFF по gpuWait нельзя (только факт partial: 977×408 vs full 0; LBSwap-строк в 8-с прогоне тоже нет). Для будущего: e3-dom 16 с (≈300 кадров) или повторять mutation-цикл.
- Замечание: damage #mut на `e3-dom-mut.html` = `977×408@49,798` (не 1035×265 — это для `e3-dom.html` 16 с; страницы разные по вёрстке).

### 8.5 RESTORE owner-state — инцидент и фикс (03:46–03:55)
- Штатный restore (03:46:11) упал на установке owner APK: **`INSTALL_FAILED_VERSION_DOWNGRADE: Update version code 49 is older than current 50`**. Причина: owner `Limes-057-vc53-i32-q1.apk` = versionCode **49**, candidate-3 = **50**; на Android 14 `adb install -d` разрешает downgrade **только debuggable**-пакетам (`pm help`: `-d: allow version code downgrade (debuggable packages only)`); в скрипте `-d` был, но не помог. Uninstall не делали (сохранили данные владельца).
- **Фикс:** owner-код `vc53-i32-q1` (`737ae94214e`) пересобран с **versionCode 50** (код 1:1, versionName `0.5.7`; ветка `owner-057-vc50` @`426eb39f522`, worktree `/root/lb-owner-vc50`) → **`Limes-057-vc53-i32-q1-vc50.apk`** (95 598 855 Б, sha256 `4439890f91885516510f9c49abd735ef5037a128f8f5ca75313591a561fe5454`, `build-owner-vc50.log`) → `install -r -t` (vc50=vc50) **Success** в 03:54:44, данные сохранены.
- **Итог restore (проверено 03:55):** versionCode=50, **versionName=0.5.7** (owner-код), lastUpdate=03:54:44; **флаги: только `gpu-compositor-active.flag`**; **`gpu-renderer.txt`/`rv2-gate.txt`/`gpu-gate-fake.txt` удалены** (owner-код их не создаёт; в logcat GPU-GATE/RV2-GATE строк нет); DNS mode=off/spec=one.one.one.one — before=after (не менялся); **DNS-NOTIFY probe root.hagezi.org ok=true**; **presentMode=1000111001**; FATAL/ANR=0; crash пуст; deviceLocked=0; focus LadybirdActivity (tenlux release-0.5.5); accel=1/user_rot=0; **timeout=1800000 / stayon=7 — оставлены как выставил владелец (просил держать Tecno активным; НЕ возвращали 60000/0)**; `crash-stage.txt`=`… idle` — маркер приложения (CrashReport/StartupGuard), не флаг, оставлен.
- ⚠️ **На будущее:** owner-state на Tecno теперь = owner-код с **versionCode 50** (`Limes-057-vc53-i32-q1-vc50.apk`), поэтому в `tecno-dirty.ps1`/`tecno-candidate.ps1`/`tecno-dirty-b7.ps1` `OwnerApk` обновлён на vc50-APK (DryRun проверен). 0.5.8-релиз делать с versionCode **≥51** (иначе поверх owner-vc50 не встанет). Иначе — uninstall (потеря данных) или debug-подпись.
- `crash-stage.txt`/`lazybuf.log` — собственные файлы приложения (не наши флаги).

### 8.6 Выводы окна
- **G57-гейт rv2off подтверждён на реальном Tecno** (`Mali-G57 MC2` → `renderer_v2=off`), работает автоматически, без флагов; override `renderer-v2-on.flag` возвращает rv2on (проверено — dirty A и quad-plan статус под ним).
- **rv2off real full:** release 9.56 мс / 58.1 fps; main 12–17 мс / 42.9; wiki 6.3–9.5 мс / 59.6.
- **shift-opt (rv2off + `scroll-shift.flag=800`):** release 8.94–9.00 мс / 59.1 fps — не хуже rv2off (−4…−6% gpuWait), shifted=120, shiftPx 1–23, fallback только старт/sub-pixel (v3a-nozero), src=0. → shift-opt можно оставлять opt-in (или кандидатом в дефолт на G57 после повторного A/B — пока opt-in).
- **quad-plan на G57:** release — quad-plan есть, но scroll→full; main/wiki — `not-quadplan` (как Moto) → dirty-quad на реальных страницах почти не применяется; **dirty A на G57 работает только с rv2on override** (partial 977×408@49,798), при дефолтном rv2off его нет. Согласуется с решением: **0.5.8 = rv2off G57-гейт (default), shift-opt opt-in, dirty-quad opt-in**.
- **0 крашей/FATAL во всех 14 прогонах.** Owner-state восстановлен (owner-код vc50), Tecno активен (stayon 7/timeout 1800000), unlocked; DNS не менялся.
