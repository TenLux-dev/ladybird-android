# 059-TECNO-CADENCE-S0 — Tecno 120: реальная present-сетка 60 vs 120 (0-code: dumpsys SF/display, atrace, PFRAME/VSYNC-SKIPS) — task-268

**Дата:** 29.12.2026 00:18–00:40 VLAT. **Устройство:** Tecno KL7 (G57), **0.5.10 release vc58** (FF default ON, W4 ON, raster 1.0 default), настройки не трогались; `tran_refresh_mode=120` default (проверено; forced 60 → возвращено 120/peak=120.0/min=60). **0 кода.** Сырые данные: `release-058/dirtydom/cadence/` (display/sf dumps, poll, atrace `.trace` ×2, diag, logcat, scroll_probe json); скрипты `cand058/cadence_s0.py`, `cadence_atrace.py`, `cadence_clean.py`.

## 1. `dumpsys display` / `dumpsys SurfaceFlinger` — idle / флинг / после (default tran=120)

| состояние | activeModeId | SF mode | renderFrameRate | SF `VSYNC period` |
|---|---|---|---|---|
| idle (после запуска, 12 с) | **1** (120) | id=0, refreshRate **120.00001** | 120.00001 | 16 666 667 (idle-строка SF не успела/не обновлена) |
| **во время флинга** (9 polls за 4.5 с) | **1** (120) — все 9 | id=0, refreshRate **120.00001** | 120.00001 | **8 333 333 (8.33 мс)** — 8 из 9 polls (последний, после флинга — 16 666 667) |
| после флинга (2 с) | **3** (60) | id=2, refreshRate **60.0** | 60.000004 | 16 666 667 |

⇒ **в дефолтном режиме во время быстрого флинга дисплей/SF реально переключаются на 120 Гц: active mode 1, refreshRate 120.00001, VSYNC period 8.333 мс.** В покое и после — mode 3/60 Гц (16.667 мс). `mDisplayModeSpecs`: baseModeId=1, physical (60.0), render (60.0–120.0); supported modes: id1=120, id2=90, id3=60.
**forced 60** (`tran_refresh_mode 60`: peak=60.0, min=60; logcat REFRESH — только 60.0): idle → activeModeId=3, SF id=2, refreshRate 60.0, rFR 60.000004; after — то же; **во флинге остаётся 60 Гц** (refresh 60×4 в логе, PFRAME median 17 205 мкс). Возвращено: tran=120/peak=120.0/min=60.

## 2. Present-таймлайн (0.5.10, default 120)

- **`dumpsys SurfaceFlinger --latency <layer>`** на этой вендор-сборке отдаёт только период (`16666667`), без per-frame timestamps (idle/fling/after — 0 строк кадров) → сетку оценивали по display/SF mode + VSYNC period + PFRAME/VSYNC-SKIPS + atrace.
- **Чистый флинг (4× swipe 540 1900→700 160, пауза 0.75 с; gpu-diag без atrace, `clean120-diag.txt`):** **PFRAME `last_interval_us` median = 8 216 мкс** (n=20, min 3 517, max 16 867 → в основном каждый тик 8.33 мс, изредка 16.7); **VSYNC-SKIPS (n=120 тиков): presents = 102** (`no_display=17`); PFRAME-PHASES: mid≈submit 1.35–3.58 мс, total 1.76–4.1 мс; logcat REFRESH-RATE: 60×7 / 120×6 (churn во время переключений). ⇒ **во флинге на 0.5.10 present реально идёт ~каждый vsync 8.33 мс (~102 fps), кадр успевает (total ≤4.1 мс < 8.33).**
- **atrace (gfx view sched, 7 с, флинг внутри):** `atr120.trace`: VSYNC-sf **664**, VSYNC-app **620** событий за 7 с (≈95–88/с в среднем: 120 Гц во время флинга + 60 Гц после), PFRAME median 9 058 мкс (min 7 410, max 18 852). `atr60.trace` (forced 60): VSYNC-sf 416, VSYNC-app 365 за 7 с, **PFRAME median 17 205 мкс** (min 16 258, max 18 052). ⇒ та же картина: default → 120 Гц во флинге, forced 60 → 60 Гц.
- **scroll_probe (одиночный быстрый свайп)** на 0.5.10: tenlux median **16.77 мс** (p95 16.78, p99 16.89, max 33.54, jank15 0.8%, fps 67.15); wiki median **12.6 мс** (p95 16.78, p99 16.82, jank 0.8%, fps 72.65) — **смесь 16.67 и 8.33**: probe стартует из idle-60-режима; дисплей переключается на 120 не мгновенно (mode-switch занимает часть окна ~1.1–1.8 с) → первые кадры 16.67, дальше 8.33 (median wiki 12.6); для 4-флинговой серии (устойчивый флинг) PFRAME уже 8.2–9.1 мс.

## 3. Вердикт по H1–H5 (правило: grid 60 оба → H1+H5; frame_interval 8333 при rate 120 → лимитер после tick; feed 60 → H2/H4)

| гипотеза | вердикт | факт |
|---|---|---|
| **H1** present-grid 60 оба режима | **ОПРОВЕРГНУТ для 0.5.10-флинга** | в default во флинге SF/display 120 Гц (activeMode 1, rFR 120, VSYNC 8.333 мс) и present 8.2–9.1 мс (102/120 presents); forced 60 → 60 Гц (17.2 мс). 60-Гц сетка — только idle/после и forced 60. |
| **H2** frame_interval 16667 при rate 120 (лимитер после tick) | **не подтверждён на 0.5.10** | PFRAME median 8 216 мкс (clean) / 9 058 (atrace), presents 102/120; кадр total 1.8–4.1 мс. Ранние 15.7–16.5 мс (0.5.9/phase0, scroll_probe) — следствие старта из idle-60/короткого W2b-флинга, а не постоянного лимитера. |
| **H3** два такта tick 8.33 vs present 16.67 | **не подтверждён на 0.5.10-флинге**; частично в single-swipe probe | во флинге present каждый тик (8.33); scroll_probe одиночного свайпа — смесь: переключение 60→120 в начале флинга (median 16.77 tenlux / 12.6 wiki). |
| **H4** rate-feed 60 при label 120 | **не подтверждён** | во флинге VSYNC-app 620/7 с (≈120 во флинге), PFRAME 8.2–9.1 мс. |
| **H5** счётчики (presentCall 0.16 мс, кадр 0.71–0.745, tick 2.0–2.04) | **не лимитер** | кадр успевает: PFRAME-PHASES total 1.76–4.1 мс << 8.33; лимитер — не present/GPU/tick. |

**Итог S0:** на 0.5.10 (FF default ON + raster 1.0) **во время устойчивого флинга Tecno реально идёт 120-Гц сетка: display/SF active mode 120, VSYNC 8.333 мс, present ~8.2–9.1 мс (102/120 presents, ~102 fps)**. «60 fps каденция» из прежних замеров (0.5.9/phase0: PFRAME 15.7–16.4, scroll_probe 16.77, LBSwap 59.6) — **не постоянный лимитер**: это (а) idle/после флинга — дисплей в 60-Гц режиме (id3), (б) **холодный старт/короткий свайп**: переключение 60→120 занимает время (mode switch), и single-swipe scroll_probe ловит смесь 16.67→8.33 (median 16.77/12.6), (в) в 0.5.9 флинг затухал быстро (W2b) и режим возвращался к 60. **120-трек в смысле «лимитера после tick/present» закрывается фактом: на 0.5.10 его нет во флинге.** Остающийся «хвост» — **политика refresh вендора: idle 60 → 120 только на время скролла + задержка переключения на старте одиночного флика** (первые кадры 16.7); это не «потеря каденции», а поведение панели/вендор-политики; если владелец хочет 120 с первого кадра одиночного свайпа — это отдельный вопрос (держать 120 в покое/при касании; настройки tran_refresh_mode/peak не помогают — peak 120 уже, idle всё равно 60). Оговорка: atrace-прогон мог слегка бустить частоты, но чистый прогон без atrace дал то же (PFRAME 8 216 мкс, presents 102/120).

## 4. Устройства
Tecno — возвращён **0.5.10 release vc58 clean**: flags только `gpu-compositor-active`, unlocked, tenlux release page, tran=120/peak=120.0/min=60, stayon=7/timeout=1800000, crash=0; diag/perf/ff/raster-флаги сняты; данные не трогали. Moto — не трогал (у q4-qa независимый QA 0.5.10); контроль Moto — ранее снятые числа (scroll_probe 8.34/8.35, fps 112–114, SF period 8.33) с оговоркой.
