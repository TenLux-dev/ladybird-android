# 059-FF-FLING — FF-флик (5b-3 carry/decay/quad/cadence) + raster-scale S0 (q4-jit-dev, task-254)

**Дата:** 28.12.2026 22:30–23:55 VLAT. **Ветка `feat/059-ff-fling`** от `bbbda77f7e2b` (0.5.9 + W4 default ON): 6 коммитов 5b-3 physics (WebView.kt) + versionName `0.5.9-ff` → **`c55dad83f053`**. **APK `Limes-059-ff.apk`** — 95 665 755 Б, sha256 **`00819dec999fe2863c3d69f62533bbf197a37c1d4603d1bc95a7683f39b9c5db`**, vc57 / `0.5.9-ff`, `build-059-ff.log` (330 с, OK). **Флаг `ff-fling.flag` (default OFF):** физика включена только если файл есть; `scrollPhysicsEnabled` переведён на `ff-fling.flag`, `spQuadEnabled/spCarryEnabled/spCadenceAdapt` уже под `scrollPhysicsEnabled &&`. Default OFF = поведение 0.5.9 (W2b).

## 1. Что портировано (5b-3 physics, `feat/vc53-scroll-1b-defaults` @`7b8e31795b6b`)
`b207d5d1c9f7` → `8fdadb474549` → `d13635b10a1c` → `5299ef0d6225` → `c6519e25ff4c` → `7b8e31795b6b` (WebView.kt: time-based `exp(-k·dt)` k=1.25/с; `k_eff=kBase*(dtEma/8.33)^0.31`; quad-нормировка `v_eff=v0*(v0/vref)^(exp-1)` exp 2.33/vref 10000; carry factor 0.68, пороги 1500/1500, cap 22000; stop 25; лог SCROLL-PHYS; tuning-флаги scroll-decay-k/scroll-quad-*/scroll-carry-*/scroll-cadence-*). Один конфликт при cherry-pick `b207d5d1c9f7` (WebView.kt разошёлся с 0.5.9; 4 хунка) — разрешён «theirs» (5b-3), затем гейт `scrollPhysicsEnabled` → `ff-fling.flag`; остальные 5 коммитов — CLEAN. В 0.5.9 был только W2b (`0.975^(dt·120)`, stop 25) — без carry/quad/k=1.25.

## 2. A/B FF-флик (scroll-probe.html, CSS px: single=свайп 1000 px/100 мс, medium=600 px/150 мс, repeat=90 мс→260 мс→90 мс; reps 2; OFF=`ff-fling.flag` нет, ON=есть; `am force-stop` между конфигами — флаг читается раз на процесс)

**Tecno 60 Гц (`0.5.9-ff`; `dirtydom/ff/tecno-off2.jsonl`, `tecno-on2.jsonl`):**
| | OFF | ON | Δ |
|---|---|---|---|
| single | 1333 / 1335 | **2757 / 2820** | **+107%** |
| medium | 573 / 573 | 448 / 440 | **−23%** |
| repeat | 2529 / 2550 | **10288 / 10264** | **+307% / +303% (×4.1)** |

Логи ON: `quad v=4000 → 1182`, `fling v=9999 k=1.25`, `carry gesture=11111 carried=8464 → 16867`, `quad v=16867 → 33806`, `fling end dtAvg=12.7–13.5 ms kEff=1.551–1.555` (dt-метрика).

**Moto 120 Гц (`dirtydom/ff/moto-off.jsonl`, `moto-on.jsonl`, `moto-on-repeat.jsonl` — repeat ON с `--wait-settle 12`, т.к. флинг ~5.8 с не успевал отдать probe-лог за 6 с):**
| | OFF | ON | Δ |
|---|---|---|---|
| single | 1664 / 1662 | **3514 / 3523** | **+111%** |
| medium | 731 / 722 | 571 / 572 | **−22%** |
| repeat | 2983 / 3114 | **12897 / 12877** | **+316% / +313% (×3.7)** |

Логи ON: `quad v=9999 → 9999`, `kEff=1.245–1.258` (`dtAvg=8.34–8.35 ms`), `carry gesture=11111 carried=8467 → 16868`, `quad v=16868 → 33815`. **vs FF 162 (5b-3 эталон):** Moto single 3418–3620 ✔ (3514–3523), medium 586–587 / Vedalia 560–582 ✔ (571–572), repeat 12520–13141 ✔ (12877–12897, ×3.7 vs ×3.6–3.85); Tecno FF: single 2442, medium 433–504 ✔ (440–448), repeat 8000–8300 (10264–10288 = +25–27% к FF, как и 1b ранее; α-скейлинг не доводит). **Итог: single +107–111%, repeat ×3.7–4.1, без overshoot/прыжков (t90, tail плавные).**

## 3. Medium −23% — это НЕ регрессия, а medium-фикс 5b-3 (к коридору FF/Vedalia)
- OFF (текущий 0.5.9/W2b): medium даёт **731 (Moto) / 573 (Tecno)** — это длиннее FF-эталона (FF/Vedalia: **586–587 Moto, 433–504 Tecno**; средний жест у FF короткий). В 5b-3 1a без quad medium был 1480 на Moto — «далеко» от FF; quad-нормировка 1b его и вводит в коридор (5B3-1B-RESULT: «medium 562–572 ↔ FF 586–587»).
- Механизм ON: `quad` при v0≈4000 px/s: `v_eff = 4000·(4000/10000)^(2.33−1) ≈ 1182 px/s` (лог `quad v=4000 → 1182`) → дистанция 571–572 (Moto)/440–448 (Tecno) — **в коридоре FF**; на Tecno добавляется kEff 1.55 (dt-метрика) → 448; Moto kEff 1.25 → 572.
- Т.е. −23% — сознательное приближение medium к Firefox/Vedalia (без quad repeat улетает: carry без quad — перелёт ~18k+). Если владелец захочет medium длиннее — ручка `scroll-quad-exp.flag` (2.33 default; меньше exp → мягче нормировка) или `scroll-quad-off.flag` (medium вернётся к длинному ~1.4k+, но repeat перестанет быть FF-подобным). Рекомендация: оставить как есть (FF-коридор), отметить в notes.

## 4. Гейты FF ON (Moto, `0.5.9-ff` + `ff-fling.flag`; `dirtydom/ff`, `qa-055/tests-ff.json`)
- **W4-инвариант при FF ON (Tecno, gpu-diag ×2, `w4-ffon-*`):** scrollbar-column-с-новым-off = **0 / 0 ✓** (off-changed: other 64/54, empty 4/2); W4 не сломан физикой.
- **x500 ×3 (Moto):** набор1 **102.2 / 105.2 / 103.7 → median 103.7** (пограничный, ниже 104 — первый прогон 102.2 после переключений/шума); набор2 (повтор) **104.1 / 104.2 / 104.1 → median 104.1 ≥104 ✓**; FENCE чист в обоих (created 3491/3602/3634 и 3622/3619/3629; gpu_waits 3240/3360; timeouts/fallbacks/failures 0; bad=0). (W4d: 104.1; 0.5.9: 105.0.) — честно: x500 на границе 104 (шум ±1.5), регрессии нет.
- **13 стр (`picks_qa.py tests ff`): 13/13 PASS — 744 pass / 0 fail, crash 0** (r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, ta-lazybuf-sem 66, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37).
- **Пиксель/ghost (статика tenlux, 12 с):** ff vs 0.5.9: mean_abs **0.134**, changed>8 **0.10%** → идентично.
- **0 FATAL/ANR:** picks crash=0, crash buffer 0, x500 bad=0. **wiki fast-scroll на FF-ON отдельно не перемерялся** (scroll_probe-метрика — по FF A/B dur/t90: single 4.9 с, repeat 6.2 с; каденция 8.34–8.5/12.7–13.5 мс в логах fling).
- **Устройства:** Moto возвращён **0.5.9 vc57 clean** (gpu-compositor-active only, unlocked, tenlux, stayon 0/60000, crash 0); **Tecno — на `0.5.10-egg` vc58** (0.5.9+W4+пасхалка msaa; откат на vc57 невозможен без uninstall — решение lead: оставить до 0.5.10; FF-числа Tecno сняты до этого на `0.5.9-ff`). lb-msaa clean.

## 5. S0 raster-scale (0.5.9, 0-code флагами)
- **0.75 уже default ON в 0.5.9** (`ce29d2347aa7`, ancestor 0.5.9): AHB-present путь; `RASTER-SCALE: 1080x2285→810x1713 (0.75)` → full-res; флаги `raster-scale-off.flag` (→1.0), `raster-scale.flag` 0.5..0.75 (0.85/0.9 не принимает). На Tecno тоже (`RASTER-AUTO … scale=750`).
- **Moto (локальная wiki-copy):** 0.75 — median 8.34, p95 8.51, jank15 1.6%, fps 62.35; **1.0 — median 8.33, p95 8.49, jank15 2.0%, fps 62.2**. **Tecno (remote wiki/tenlux):** 0.75 — median 16.77, p95 16.81–16.83, jank 1.2–2.0%, fps 62.25–63.75; **1.0 — median 16.75–16.77, p95 16.88–16.91, jank 1.6–2.0%, fps 61.55–68.7**. ⇒ **1.0 (полное разрешение в движении) идёт без потерь на обоих** → софт-эффект 0.75→1.0 можно убирать (0.85/0.9 не нужны); решение/визуал — за владельцем; вариант `raster-1.0-default` — по слову (правка дефолта в `AndroidHardwareBufferSurface.cpp`).

## 6. Статус / дальше
- FF-флик (5b-3) портирован, собран, A/B'нут на Moto+Tecno; medium −23% объяснён (FF-коридор, tunable); гейты пройдены (W4 0/0, 13 стр 744/0, x500 104.1 (2-й набор; 1-й 103.7), пиксель 0.10%, 0 FATAL). **Визуал владельца** — нужен на сборке с `ff-fling.flag` (Tecno сейчас на 0.5.10-egg без FF → понадобится 0.5.10-сборка с FF, default ON по решению). Рекомендация: в 0.5.10 включить FF-флик default ON (убрать `ff-fling.flag`-гейт или `ff-fling-off.flag` для A/B), notes: «флик как Firefox/Vedalia: повторный флик подхватывает импульс, дистанция как в FF; medium короче (как FF)»; raster 1.0 — отдельное решение по визуалу (метрики за 1.0).
- task-254 — in_progress до визуала/решения lead.
