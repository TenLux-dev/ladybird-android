# 6B-T3-RESULT — T3-прогон на Moto (gpu-diag с запуска, поворот 0→1→0 ×2): refresh на Moto постоянный 120 (R1 не про Moto); после поворота — тяжёлый переходный период 1–3 с (PFRAME 24–32 мс, интервалы 30–50 мс, raster 0.7–2.6 мс, mid 15–26 мс) и в landscape hybrid-quad-plan перестаёт работать (все кадры oldpath)

**Дата:** 28.12.2026, 09:07–09:10 VLAT · Moto G60s, candidate9 vc55 (`Limes-058-scrollbar-minimal.apk`), флаги `gpu-compositor-active.flag` + `gpu-diag.flag` (0-code, без сборки; diag.log + logcat). Логи: `t3-log0-start.txt` … `t3-log4-port.txt`, `t3-diag0.txt` … `t3-diag4.txt`. Moto возвращена clean (candidate9, только gpu-compositor-active, stayon off/timeout 60000, accel=1/user=0, tenlux, unlocked).

## Сценарий
- **S0** запуск (logcat -c → am start wiki → 14 с, портрет 1080×2285, 120 Гц).
- **S1** `user_rotation 1` → 6 с → 2 флинга (landscape 2345×960) → 2 с → dump.
- **S2** `user_rotation 0` → 6 с → 2 флинга (портрет) → 2 с → dump.
- **S3** `user_rotation 1` → 6 с → 2 флинга → 2 с → dump.
- **S4** `user_rotation 0` → 6 с → 2 флинга → 2 с → dump.
(diag.log без таймстампов → дельты по числу строк: diag0 2448, diag1 5426, diag2 6901, diag3 8394, diag4 10314.)

## S0 — старт (портрет)
- `VSYNC: Choreographer scheduler started` → **`VSYNC: request_vsync refresh_rate=120.00000762939453 Hz`** (09:07:37.844) — один раз; далее за весь прогон `request_vsync` НЕ менялся (refresh rate не менялся).
- `LBSwap REFRESH-RATE: mode=120.00001 legacy=120.00001 wm=120.00001 -> 120.00001` (×3 при старте) — **на Moto и в портрете, и в landscape всегда 120** (никакого 60↔120 churn, в отличие от Tecno).
- `PFRAME`: avg 4034 / 4650 / 3822 мкс, `last_interval_us` 7214 / 8015 / 8166 (≈8.3 мс → 120 Гц); `PERF`: raster_us 30–169, composite 176–266, total 414–487; `PFRAME-PHASES`: mid 4.1–4.7 мс, submit 4.1 мс. `VSYNC-SKIPS: n=120 no_display=115 presents=5` (страница грузится/тиков мало).

## S1 — landscape #1
- `SWAPCHAIN: готов, 2345x960` → `rotate → пересоздаём (2345x960)` → `готов 2345x960`; `REFRESH-RATE` по-прежнему 120.
- **Первый период после поворота:** `PFRAME: avg_us=31979 last_interval_us=12618`; `PFRAME-PHASES: mid_us=19588 submit_us=19583 total_us=20697`; `PERF: raster_us=1096` → **тяжёлый первый кадр/серия** (~20–32 мс).
- Далее: avg 7290 (interval 8303), 3811/8377, 3792/15459, 5581/7865, 3578/8450, 3633/8571… — интервалы в основном **7.7–8.6 мс (≈120 Гц)**; `VSYNC-SKIPS`: presents 94/120 → 53/120 → 8/120 (idle).
- **`QUADPLAN-AGG`: hybrid=2 (замер) — в landscape hybrid НЕ растёт** (oldpath 28→58→88→…→328), `accepted_quads/rejected_runs` заморожены → **все кадры в landscape идут oldpath (tiled/replay)**, quad-plan hybrid не используется. (В портрете до поворота hybrid=17.)

## S2 — portrait #1 (возврат)
- После возврата: `PFRAME: avg_us=10809 last_interval_us=439` → 1364/7697 → 3973/8790 → **5222/50425 → 31339/45527 → 32032/30350** (интервалы 30–50 мс ≈ 20–30 fps); `PERF: raster_us 995 → 2121 → 2630`; `PFRAME-PHASES: mid_us=26533 submit=26522`; `VSYNC-SKIPS` presents 66/120.
- **hybrid восстанавливается постепенно:** `QUADPLAN-AGG hybrid 23 → 53 → 83` (accepted 7730 → 18762 → 29772) — пока hybrid растёт, кадры тяжёлые (raster 2+ мс, mid 26 мс); затем нормализуется (avg 3–4 мс, интервал 8.3 мс). ⇒ после поворота обратно в портрет **~1–3 с «прогрева»** (пере-построение quad-plan/тайлов), в это время fps ~20–30.

## S3 — landscape #2 (из «прогретого» портрета)
- Первый период: `PFRAME: avg_us=28509 last_interval_us=46382`, `PERF raster_us=2271`, `PFRAME-PHASES: mid_us=24709 submit=24702 total=27424`, `VSYNC-SKIPS presents=83/120`.
- Далее: 17958/8144 → 10064/8113 → 3801/869 → 4024/8024 → 5277/8388 → 3437/8896; `PFRAME-PHASES` mid 6396→4068→…; `VSYNC-SKIPS presents=118/120` (устойчиво).
- **`QUADPLAN-AGG`: hybrid=99 заморожен; oldpath 441→591 (все кадры oldpath)** — то же, что S1: в landscape quad-plan hybrid не работает.
- Стабильный landscape (после прогрева): PFRAME avg ~3.4–5.3 мс, интервал ~8.0–8.9 мс (тик 120 Гц), presents 118/120.

## S4 — portrait #2
- `PFRAME: avg_us=27371 last_interval_us=32467`; `PERF raster_us=723 → 1989 → 1863`; `PFRAME-PHASES: mid_us=15092 → 23571`; `VSYNC-SKIPS: presents=77/120, no_pending=4, block_rendering=3, block_no_store=3, empty=1`; hybrid 117→147→167; затем 3915/8603 → 4058/7906 → 3850/8468 → 3993/7455 (норма).

## Выводы
1. **R1 (60↔120 refresh) на Moto не воспроизводится:** `REFRESH-RATE` = 120 всегда (в т.ч. landscape), `request_vsync` — один раз 120 на старте; `display_id` None→0 (дефолтный дисплей, не баг). R1 остаётся **Tecno-специфичным** кандидатом (`LBSwap REFRESH-RATE` 60↔120 churn в `cyc-final-logcat.txt`; для проверки каденции — такой же diag-прогон на Tecno по разрешению владельца).
2. **Landscape на Moto:** после поворота в landscape **quad-plan hybrid перестаёт использоваться** — все кадры `oldpath` (tiled/plain replay). Это объясняет «landscape fps 20→8»: (а) первый период после поворота — mid/raster 15–26 мс / 1–2.6 мс, PFRAME 24–32 мс, интервалы 30–50 мс (≈20 fps); (б) под флингом в landscape oldpath-путь дороже (ранее LBSwap fps 20→8). Стабильный (после прогрева) landscape ~3.4–5.3 мс/8 мс — ок; но каждый вход в landscape снова даёт «прогрев» (hybrid не включается, пере-тайлинг).
3. **Портрет после возврата:** ~1–3 с тяжёлый прогрев (raster 0.7–2.6 мс, mid 15–26 мс, интервалы 30–50 мс) пока hybrid восстанавливается (23→53→83 / 117→147→167); затем норма.
4. **Рекомендации/направления:**
   - Выяснить, почему в landscape `draw_quad_plan` не даёт hybrid (вероятно, план отклоняется/не перестраивается под новый extent 2345×960 / новый display list после resize; проверить `QUADPLAN-HYBRID`/reject reason в diag в момент landscape — в наших дельтах `QUADPLAN-HYBRID n=` строк не было → plan_n=0 → план не строился/ранлий выход; смотреть `quad_plan_for_frame`/`renderer_v2` в landscape, высоту 960/ширину 2345, maybe `quad_plan_reject_reason` (в diag `QUADPLAN: tiles=false reason=ok` — сэмпл; нужно чаще / на первых кадрах после поворота)).
   - Ускорить/сгладить пост-поворотный прогрев: raster 1–2.6 мс и mid 15–26 мс — это тайлинг/построение плана + первая отрисовка; вариант — не сбрасывать quad-plan/tiles при повороте (или прогревать заранее), либо принимать hybrid в landscape.
   - R1: на Tecno — проверить diag-прогоном (refresh 60↔120 churn); если каденция/`request_vsync` разъезжается с реальным режимом — фикс в `readSystemDisplayRefreshRate`/`displayChangeListener` (напр. debounce/перечитывать режим после стабилизации, не принимать переходный 60/120; или брать `display.mode.refreshRate` только после `onDisplayChanged` settle).
5. **W2/W3** логами не проверялись (нужен лог dpr/точности touch и estimate vs step) — T6 для Precise — 0-code, если есть diag сырых wheel-событий; отдельно.

## Файлы
`t3-log0-start.txt`, `t3-log1-land.txt`, `t3-log2-port.txt`, `t3-log3-land.txt`, `t3-log4-port.txt`, `t3-diag0..4.txt`; анализ — в этом отчёте + `6B-T1-T3-FINDINGS.md`.
