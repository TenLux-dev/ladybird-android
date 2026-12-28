# 120 Гц / плавность — короткий план (после заморозки 5b-3)

**Исполнитель:** webgpu-msaa-dev · **Дата:** 2026-12-27 ~18:05 VLAT · **Приоритет владельца:** не флик-дистанция, а **реальная плавность/120 Гц** (Tecno) и **стоимость кадра тяжёлых страниц**. 5b-3 заморожен на достигнутом (см. §5).

## 0. Что установлено фактами (не гипотезы)
- **Moto G60s (Mali-G76, 120 Гц, FIFO):** tenlux-страница, scroll_probe: **15/15 good, median 8.32–8.36, p95 8.54–16.77, jank 3.2–12%, fps ~109–115** (1b; 1a так же) → наш пайплайн на Moto умеет 120 Гц.
- **Tecno KL7 (Mali-G57, 60→120 во время скролла, shared-continuous `1000111001`):** tenlux, scroll_probe (vc53/1a): **median 16.77–16.93, p95 16.8–16.9, jank 0.8–3.2%, fps ~60** — SF композитит 60 Гц. При этом в логах `REFRESH-RATE: 60 → 120.00001 → 60` во время скролла (DisplayListener → applySystemDisplayRefreshRate), **FF 162 на Tecno rAF 8.4–8.5 (120 Гц)**; наш rAF в странице на Tecno **17–30 мс**, `LBSwap fps=` во время скролла **23–26** (vc53). Т.е. **дисплей 120, но наше приложение отдаёт ~25–60 кадров/с** — потолок где-то в производстве/презентации кадра, не в матрице.
- **ASurfaceControl MVP** (task-217, `feat/asurface-1` @`044ea870369`, от vc48): слой «Limes page» создаётся, кадры уходят (`frames=1,2,3`, BufferQueue queueBuffer), 0 крашей после 7 фиксов; **но**: `acquire-fence export не удался` (нет `vkGetFenceFdKHR` → acquire_fd=−1), `BufferQueueProducer [Limes page] queueBuffer fps=23–27`, activeMode остался 60, scroll_probe 16.77; stale-слои после PTR/rotation (`Limes page#523141/523151/523167`), IME/поворот не проверены, ветка от vc48 (не перебазирована на vc53).
- **Тяжёлая синтетика** (`scroll-probe.html`, 120 блоков × 300 px = 36 000 px, JS scroll+rAF): наш **rAF dtAvg 16–40 мс (22–33 fps)**, SF median 25–50; на **tenlux** тот же APK — 8.34 (120 fps). FF на синтетике **8.3–8.5** (120 Гц), Vedalia 9–11, 0.5.6 (recon) 15.6–20.3. **Не k-физика**: off-flag/старая формула — так же; raster-off (33 fps) хуже raster-on (22–25) → не только raster-scale.
- Пробованные present-режимы: FIFO — Moto ок (8.3), shared-continuous — Moto 8.33–8.45/0% jank, но **x500 104→~85–92** (поэтому vc48: shared только Mali-G57); MAILBOX — хуже (p95 58/jank 66, x500 97–99). **На Tecno FIFO/MAILBOX в текущем candidate не мерили** (present auto = shared для Mali-G57).
- Refresh-переключение на Tecno: `LBSwap REFRESH-RATE` 120 приходит во время скролла; фактический наш fling-цикл на Tecno идёт ~75–80 Гц (dtAvg 12.5–13.3 мс), на Moto 8.34–8.38 (120).

## 1. Что реально может блокировать 120/плавность на Tecno — гипотезы и как отличить (Шаг 0, ~20–30 мин)
| # | гипотеза | быстрый тест (без кода) | если подтвердится |
|---|---|---|---|
| H1 | **present-путь**: shared-continuous на Mali-G57 фактически упирается в 60 | Tecno: `present-mode.flag=FIFO` (и `MAILBOX`) → scroll_probe tenlux; сравнить median/p95/fps; на Moto FIFO уже 8.3 | подобрать рабочий режим для Tecno (FIFO/MAILBOX/`swapchain-images.flag`/`no-wait-semaphore.flag`); x500-контроль обязателен |
| H2 | **refresh/max-fps тайминг движка**: в idle displayRefreshRate=60 → `maximum_frames_per_second`=60; свитч на 120 приходит, но движок/рендер уже в 60-Гц ритме (или обновление не доходит до WebContent вовремя) | логи `REFRESH-RATE`/`setDisplayRefreshRate` во время скролла; временно `settings put system min_refresh_rate 120`+`peak_refresh_rate 120` (revert!) → rAF/scroll_probe; `atrace gfx view sched freq` | чинить своевременное применение 120 (напр. при активном жесте/скролле форсировать 120 для рендера; проверить `maximum_frames_per_second`/DisplayListener→apply) |
| H3 | **стоимость кадра на G57** (raster/GPU): кадр tenlux >8.3 мс → пропуск vsync → 16.7 | `perf-stats.flag`/`waitgpu-trace` (present p50/p95), `atrace gfx view sched freq` во время 2 свайпов: кто держит кадр — WebContent main thread (JS/layout/paint) vs raster/GPU; `raster-scale.flag=0.5`/`adaptive-scale.flag` для проверки чувствительности | снижать стоимость кадра: adaptive raster 0.5–0.67 (флаги уже есть), кеш/предзагрев, tiles; цель ≤8 мс на G57 |
| H4 | **ASurface-слой** как обход swapchain/backpressure | только после H1–H3: перебазировать `feat/asurface-1` на vc53, починить acquire-fence + backpressure + lifecycle, замерить activeMode/scroll_probe/queueBuffer fps | если H1/H2 не дают 120 — ASurface как «последняя миля» (слой сам не создаст 120 fps, если приложение их не производит: queueBuffer 23–27) |

**Шаг 0 — один диагностический прогон на Tecno (+ Moto-контроль):** tenlux-страница, 2 свайпа: `scroll_probe` (SF cadence) + logcat (`REFRESH-RATE`, `presentMode`, `LBSwap fps=`) + `atrace -t 4 gfx view sched freq` + `perf-stats/waitgpu-trace`; затем 1–2 A/B: `present-mode.flag=FIFO` (H1), `min_refresh_rate 120` (H2, с revert), `raster-scale.flag=0.5`/`adaptive-scale.flag` (H3). Это даст ответ: (а) потолок present; (б) кто ест кадр (main thread vs GPU); (в) доходит ли 120 до рендера.

**Что делаем первым:** Шаг 0 (диагностика, без изменений кода) → по результату: если H1/H2 — быстрый фикс настроек/тайминга (1–2 ч); если H3 — оптимизация кадра на G57 (raster/GPU, 2–4 ч); ASurface-трек (fence/backpressure/lifecycle/rebase, 3–6 ч) — только если H1–H3 не закрывают 120. **Первый конкретный тест — `present-mode.flag=FIFO` на Tecno: он сразу отделяет «present-путь» от «производства кадра».**

## 2. Тяжёлые страницы: почему scroll-probe.html 22–33 fps при FF 8.3 (Шаг 2, после ответа по 120)
- Факт: на **tenlux** наш кадр на Moto — 8.34 (120 Гц), на **синтетике** — rAF 16–40 (22–33 fps) и SF 25–50; FF держит 8.3 на обеих. Значит, дело в **стоимости кадра для контента такого типа** (длинная страница, JS scroll/rAF-листенер, частые scroll-события), а не в overall-перформансе.
- Гипотезы: (а) **main-thread scroll**: каждый scroll-шаг идёт через UI/WebContent (layout/paint/JS) — на синтетике JS-листенер + rAF-loop на каждый скролл → кадр растёт; FF скроллит compositor-driven (GPU-трансляция слоя, main thread не в цикле) → 8.3; (б) raster/paint: длинная страница → перерисовка большой области (raster auto 0.75 не спасает, raster-off хуже); (в) инвалидация/кеш тайлов, `pipeline-cache`/prewarm (флаги есть, OFF).
- Как проверить (1–1.5 ч): на Moto: `atrace gfx view sched freq` / perf-stats на scroll-probe.html vs tenlux: длительность кадра main thread (WebContent) vs raster/GPU; счетчики paint/raster (tools/… или в логах); сравнить с FF (rAF 8.3 → её main thread свободен). Посмотреть `5B3-PARTIAL` scroll-shift prototype (флаг `scroll-shift.flag`, OFF) — сдвиг слоя без полного ре-растра; `5B3-RASTER/OPT` — что уже мерили.
- Рычаги по результату: если main-thread/JS — scroll-shift/композиторный скролл (этап 2 из 5b-3, тот же `vedalia-fling.patch`-подход); если raster — adaptive 0.5/0.67, tile size, cache, prewarm; если инвалидация — точечно.
- Цель: rAF ≤10–12 мс на синтетике (сейчас 16–40), tenlux не хуже 8.34.

## 3. Порядок работ (предложение)
1. **Шаг 0 (сейчас):** диагностика Tecno (H1/H2/H3) — 20–30 мин, отчёт `release-058/TECNO-120-DIAG.md`.
2. **Шаг 1:** фикс по выявленной причине (present/refresh/raster) → цель: Tecno tenlux scroll_probe **median 8.3–8.5, p95 ≤12–15, jank ≤15–20%, fps ~110–120** (как FF 8.4), x500-контроль (≥104) и Moto-контроль (8.3) не хуже.
3. **Шаг 2:** тяжёлая синтетика (main-thread vs raster) → 1–2 рычага; цель rAF ≤10–12 мс / SF ≤12–15.
4. ASurface-трек — по результату Шага 0–1 (если present/refresh не дают 120), с обязательным acquire-fence (`VK_KHR_external_fence_fd`/sync_fd), backpressure (`queueBuffer fps` 23–27 → ≥60–120), lifecycle (PTR/rotation), rebase на vc53, QA.
**Что первым:** Шаг 0, первый тест — `present-mode.flag=FIFO` на Tecno + atrace/perf; это дешёво и сразу говорит, где потолок.

## 4. Риски/ограничения
- Tecno — телефон владельца: тесты короткими окнами, обязательный revert настроек (min_refresh_rate/peak_refresh_rate, present-mode.flag, raster-scale.*), телефон не оставлять залоченным (timeout 60 с; паттерн 1-2-3-5-8, центры x=222/540/858, y=1341/1659/1977 — если залочится; лучше попросить владельца/разбудить).
- shared-continuous на Moto → x500 −15–20% (не включать для Mali-G76); FIFO/MAILBOX для Tecno — проверить x500.
- Устройств только Moto (Mali-G76) + Tecno (Mali-G57); Adreno/других нет — «проверка на других» невозможна, фиксируем.
- 5b-3 заморожен: новых калибровок/сборок 5b-3 не делаю.

## 5. 5b-3 — состояние на заморозке (сохранено)
- Ветка `feat/vc53-scroll-1b` @`c6519e25ff4` (APK `release-057/Limes-057-vc53-scroll-1b.apk`, sha `525fa592…`): **Moto single 3499–3510 / medium 562–572 / repeat 12847–12871** (FF 3418–3620 / 586–587 / 12520–13141 → ±4%), cadence 15/15 good, QA 1b пройден; **Tecno**: single 2757–2820 (+13–15% FF 2442), medium 466–456 ✔, repeat 10225–10404 (+25–27% FF 8000); present-метрика не доведена (заморожено).
- Ветка `feat/vc53-scroll-1b-defaults` @`7b8e31795b6`: defaults ON (quad/carry exp 2.33, carry 0.68) + код present-метрики (`scroll-cadence-src.flag=present`, `fpsRef/alpha`), **APK собран на заморозке:** `release-057/Limes-057-vc53-scroll-1b-defaults.apk` — 95 614 043 Б, sha `3d5754e4383df7c486ba08328d98ed922a2fa1af6724803ff6ecbb70e70337ce` (**не калибровался/не тестировался** — present-метрика не проверялась; для QA не предлагается, пока не решим вернуться).
- Отчёты: `5B3-SCROLL-PLAN.md`, `5B3-SCROLL-RESULT.md`, `5B3-SCROLL-1B-PLAN.md`, `5B3-SCROLL-1B-RESULT.md`, `QA-5B3-SCROLL-QA.md` (q4-qa). Устройства: Moto owner 0.5.5 vc45 ya.ru; Tecno vc53-i32-q1 std; lb-msaa candidate clean.
