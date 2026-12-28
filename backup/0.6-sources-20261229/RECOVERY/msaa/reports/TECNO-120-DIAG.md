# TECNO 120 Гц / плавность — Шаг 0 (диагностика, без кода) — первые результаты

**Исполнитель:** webgpu-msaa-dev · **Дата:** 2026-12-27 18:00–18:10 VLAT · **Устройство:** Tecno KL7 (`adb-130243749V004997-v7GoAG._adb-tls-connect._tcp`), vc53-i32-q1 std (vc49, 17:52:17), flags: только `gpu-compositor-active` на старте; Moto не трогал.
**Метод:** `perf/scroll_probe.py` (tenlux `https://tenlux.tech/limes/release-0.5.5/`, single swipe 540 1900→900 80ms, latency SF по слою SurfaceView BLAST), 3 прогона на конфиг; `present-mode.flag` (Services/Compositor/AndroidHardwareBufferSurface.cpp: FIFO|MAILBOX|IMMEDIATE); `perf-stats.flag` → `DVFS-DIAG`/`FRAME-COST` (DvfsTuning.h); `atrace -t 4 gfx view sched freq` снят (34 МБ, `/tmp/tr.atrace`, не разобран). Настройки на время теста: stayon=true, timeout 1800000; после — возвращены.

## 1. Present-режимы на Tecno (H1) — НЕ лекарство
| режим (лог SWAPCHAIN) | SF period / images | frames/окно | median | p95 | jank15 | fps (SF) |
|---|---|---|---|---|---|---|
| **shared-continuous** (auto; `presentMode=1000111001`, images=1) | 16.667 мс (60 Гц) | 125–126 / 2.1 с | **16.77** | 16.81 | 0.8% (max 33.5) | 59–70 |
| **FIFO** (`present-mode.flag=FIFO`, presentMode=2, images=10) | **8.333 мс (120 Гц)** | 62–64 / 3.3 с | **41.89 / 33.57 / 33.57** | 50.3 | 100% (max 788–814 мс) | **~19** |
| **MAILBOX** (`present-mode.flag=MAILBOX`, presentMode=1, images=12) | 8.333 мс (120 Гц) | 63–66 / 3.3 с | **33.57–33.58** | 50.3 | 100% (max 755–805 мс) | **~19** |
→ **На Tecno FIFO/MAILBOX (120-Гц swapchain) деградируют до ~19 fps (33–50 мс/кадр), shared даёт 60-Гц SF (16.77), но контент при этом ~25–29 fps (`LBSwap fps=22–29`), а не 120.** FF 162 на Tecno: rAF 8.4–8.5 (120). Т.е. «взять 120-Гц present-режим» недостаточно — кадр не готовится/не презентуется за 8.3 мс.

## 2. H2 (refresh-тайминг) — не причина
`min_refresh_rate=120`, `peak_refresh_rate=120` (дисплей остаётся 120 в idle), shared: **16.77 / p95 16.8 / jank 0 / max 16.86, fps 59.6** — идентично baseline. Переключение 60→120/удержание 120 ничего не меняет → дело не в тайминге refresh.

## 3. H3 (стоимость/синхронизация кадра) — ПОДТВЕРЖДАЕТСЯ: compositor tick ~26 мс, почти всё — `present`
`perf-stats.flag`, shared, во время скролла (лог `DVFS-DIAG`/`FRAME-COST`, мкс):
- **`DVFS-DIAG tick(comp-main, весь Rust compositor_core_vsync): n=120 p50=25951 p95=48399 max=78201`** → композиторный тик **~26 мс** (p95 48 мс).
- **`FRAME-COST(present): n=120 waitSem=on presentCall p50=22707 p95=42201`** → **present-вызов блокирует ~22.7 мс** (p95 42.2).
- `FRAME-COST(compositor): кадр p50=24002 p95=45792; flush p50=514 p95=9903; present p50=23488`.
- `DVFS-DIAG flush(comp-main): total p50=24069; acquire 12; snapshot 23; drawImage 29; present+flush p50=24008` → **CPU-работа (acquire/snapshot/drawImage) ~0.06 мс; всё время — present+flush (23.4 мс)**.
- `FRAME-COST(ui): p50=2 мкс`; `DRAW-STATS: кадров=120..360, p50=8.39–8.75 мс, p95=11–20 мс` → UI-поток инвалидирует на 120 Гц (8.4 мс), **не он узкое место**.
- После скролла: `tick p50=43 мкс` → аномалия только во время скролла.
- `LBSwap fps=22–29` (контент) против Moto ~110 (SF 8.34).
**Т.е. кадр стоит ~24–26 мс и почти целиком это `vkQueuePresentKHR` (waitSem=on) / present-путь; при FIFO/MAILBOX — 33–50 мс.** Что именно внутри present: ожидание GPU (semaphore) или пейсинг/очередь swapchain (shared images=1) — пока не разделено.

## 4. Быстрые рычаги (проверены, эффекта на content fps нет)
- **`no-wait-semaphore.flag`** (present без waitSemaphore): shared → scroll_probe rep1 16.77; **rep2 median 8.42 / p95 16.8** (526? frames 125; интересно — SF дал 120 в одном репе!), но **LBSwap fps 24.4–28.7** (как база) → контент не ускорился. DVFS-DIAG в этом прогоне не успел напечатать (нужно >120 тиков; скролл короткий) — перепроверить с паузой/3–4 репами.
- **`raster-scale.flag=0.5`** (`RASTER-SCALE: 1080x2328 -> 540x1164`): LBSwap fps **24.6–28.7** — как база; SF 16.77 (rep2 16.77) → **половина разрешения не ускорила content**. (DVFS не снят — тот же вопрос.)
→ Ни no-wait-semaphore, ни raster 0.5 не подняли content fps; значит, вероятно, дело не в GPU-raster и не в semaphore-ожидании как таковом, а в **swapchain/пейсинге present на G57** (shared images=1 / FIFO queue) либо в чём-то ещё в кадровом конвейере. Нужно DVFS-подтверждение.

## 5. Куда копаем дальше (следующие 30–45 мин)
1. **DVFS-DIAG при `no-wait-semaphore` и при `raster-scale=0.5`** (увеличить окно: после скролла 2–3 с idle или 3–4 репа, чтобы compositor набрал ≥120 тиков) — сравнить `presentCall p50` (22.7 мс база): если падает → блокировка была в semaphore/GPU (тогда GPU/рендер-путь); если остаётся ~22 мс → swapchain/пейсинг shared (images=1) → смотреть ASurface/AHB-путь или другой present.
2. **Сравнить Moto** `DVFS-DIAG`/`FRAME-COST` на том же tenlux (Moto FIFO: SF 8.34, content ~110 fps) → какой `presentCall p50` у Moto (ожидаемо ~1–3 мс) → разница покажет, что именно на G57 даёт +20 мс.
3. **atrace разобрать** (`/tmp/tr.atrace`, 34 МБ): длительности `queueBuffer`/`dequeueBuffer`/`present`/RenderThread/GPU completion на Tecno — кто блокирует present.
4. **Пути презентации:** проверить `ahb-no-cpu-read.flag`, `swapchain-present-off.flag`/CPU-upload, `no-set-framerate.flag`, `swapchain-images`; ASurface-слой (`feat/asurface-1` @044ea870369: acquire-fence `VK_KHR_external_fence_fd`/sync_fd, backpressure, lifecycle, rebase на vc53) — как альтернативный AHB-путь, **если** bottleneck — swapchain present (а не производство кадра: queueBuffer слоя был 23–27 fps, как и наш content 25–29).
5. **Тяжёлая синтетика (Шаг 2)** — после ответа по 120: rAF 16–40 vs FF 8.3 при tenlux 8.34; main-thread scroll vs raster; рычаг scroll-shift/композиторный скролл.

## 5a. Продолжение (18:40–18:52): Moto-сравнение DVFS + остальные A/B на Tecno
### Moto vs Tecno — `DVFS-DIAG`/`FRAME-COST` на tenlux (vc53-i32-q1 std, perf-stats.flag; Moto FIFO, Tecno shared)
| метрика p50 | **Moto** (Mali-G76, FIFO, 120 Гц) | **Tecno** (Mali-G57, shared, 60 Гц SF) | разница |
|---|---|---|---|
| `DVFS-DIAG tick(comp-main)` | **3.39 мс** (p95 37.6; max 90.3) | **25.95 мс** (p95 48.4; max 78.2) | **+22.6 мс** |
| `FRAME-COST(present): presentCall` (waitSem=on) | **1.26 мс** (p95 27.6) | **22.71 мс** (p95 42.2) | **+21.4 мс** |
| `FRAME-COST(compositor): кадр` | 2.01 мс (p95 28.1) | 24.0 мс (p95 45.8) | +22 мс |
| `flush(comp-main): total / acquire / snapshot / drawImage / present+flush` (мкс) | 2368 / 289 / 25 / 27 / 2018 | 24069 / 12 / 23 / 29 / 24008 | — (CPU-стадии одинаково малы; на Moto acquire чуть больше 0.29 мс) |
| scroll_probe SF median / p95 / jank | 8.36–8.35 / 41.7 / 28–35%* | 16.77 / 16.8 / 0–0.8% | — |
| `LBSwap fps=` (content) | 77.2 | 24–29 | ~×3 |
\* Moto в этом прогоне — «slow/jank»-репы (p95 41.7, jank 28–35%): известная би-модальность; median 8.35 при этом, 120-Гц кадры есть.
→ **Разница G57 vs G76 целиком в `vkQueuePresentKHR` (waitSem=on): +21.4 мс (22.7 vs 1.26 мс); CPU-подготовка (acquire/snapshot/drawImage/flush) на обоих ~0.06–0.5 мс.** Т.е. либо GPU-рендер на G57 завершается ~22 мс (present ждёт semaphore), либо present-очередь/пейсинг shared (images=1) на G57 блокирует.

### Tecno A/B (scroll_probe + `LBSwap fps=`; DVFS-DIAG в этих прогонах не печатался — см. ниже)
| конфиг | SF median/p95 | LBSwap fps (content) | вывод |
|---|---|---|---|
| shared (база) | 16.77/16.81, jank 0–0.8% | 24.4–28.7 | — |
| `no-wait-semaphore.flag` (present без waitSem) | 16.77; **rep2 median 8.42/p95 16.8** (1 раз) | **24.4–28.7** | content не ускорился → снятие semaphore-wait само по себе не помогает (блокировка остаётся в очереди/present-пути) |
| `raster-scale.flag=0.5` (540×1164) | 16.77 | **24.6–28.7** | не pixel-bound raster (или не только он) |
| `ahb-no-cpu-read.flag` | 16.77 | **30.8–31.5** | небольшой плюс (+10–25% content fps) |
| `swapchain-present-off.flag` (CPU-upload) | `layer not found` (нет SurfaceView BLAST слоя) | — | путь без swapchain ломает scroll_probe-детект; не копал |
| `present-mode.flag=FIFO/MAILBOX` | 8.333 period, 33.5–50 мс, 19 fps | — | см. §1 |
| `min_refresh_rate=120` | 16.77/16.8 | — | см. §2 |
**Проблема с DVFS-логом:** `DVFS-DIAG tick/flush` и `FRAME-COST(present)` напечатались только в первом прогоне с perf-stats (18:05); в T1/T2/T3 (после `am force-stop` + заново `touch perf-stats.flag`) — не печатаются, хотя `SWAPCHAIN-DIAG: waitgpu-trace=on` был и `DRAW-STATS/FRAME-COST(ui)` есть. Похоже `DvfsTuning::diag_enabled()`/Rust `diag_enabled()`/`perf_stats_flag_set()` кэшируются на процесс, а compositor-процесс не всегда пересоздаётся при `am force-stop` (или флаг виден только при первом старте после touch) — **надо починить/обойти (перезапускать compositor-процесс/приложение полностью перед каждым конфигом, напр. `am kill`/`pm clear`? нет — просто `am force-stop` + проверить pid compositor), чтобы снять `presentCall` под no-wait/raster/FIFO** — это следующий шаг (20–30 мин).
### Что это говорит о рычаге
- Present-путь на G57 блокирует ~22 мс (Moto 1.26 мс). `no-wait-semaphore` не ускорил content → не только semaphore-wait. `raster 0.5` не ускорил → не pixel-bound raster. Остаются: (а) **swapchain present pacing/очередь на G57** (shared images=1 → present ждёт освобождения единственного изображения/латча; при FIFO/MAILBOX — деградация до 19 fps), (б) GPU-рендер ~22 мс при **zero-copy AHB** пути (на G57 медленный импорт/тайлы?), (в) что-то в flush-цепочке, не масштабируемое raster-scale.
- **Куда копаем (следующие 20–30 мин):** починить DVFS-лог → `presentCall p50` под: shared / no-wait / raster 0.5 / FIFO; + разобрать atrace `/tmp/tr.atrace` (queueBuffer/dequeueBuffer/VkQueueSubmit/present/RenderThread); + `ahb-no-cpu-read` уже дал +10–25% (проверить с DVFS, не он ли главный). Если `presentCall` падает с no-wait → semaphore/GPU; если нет → очередь/pacing → **ASurface/AHB-слой** как основной путь к 120 (план: acquire-fence `VK_KHR_external_fence_fd`/sync_fd из submit, backpressure + собственная очередь (queueBuffer 23–27 fps → ≥60–120), lifecycle: destroy/recreate при PTR/rotation (stale-слои `Limes page#523141/523151/523167`), rebase `feat/asurface-1` @044ea870369 на vc53, x500/Moto-контроль — оценка 3–6 ч).
- **Оценка до 120/8.3 мс:** диагноз (DVFS+atrace) 20–30 мин; если причина — present/pacing → ASurface-трек 3–6 ч (или настройки swapchain, если найдётся рабочий режим); если GPU/AHB → оптимизация AHB/zero-copy пути (2–4 ч). Пока цель «120 Гц на Tecno» недостигнута; подтверждено, что она не в матрице/refresh и не в present-режиме как таковом.

## 5b. DVFS-сессия 18:55–19:30 (multi-swipe в одном процессе; diag-кэш обойдён) — РЫЧАГ НАЙДЕН: сам `vkQueuePresentKHR` на G57 блокирует ~26–31 мс
**Как обошли кэш diag-флагов:** `perf-stats.flag`/`diag_enabled()` кэшируются на процесс, а scroll_probe делает force-stop на каждый rep → compositor не набирал 120 презентаций. Сделали иначе: один процесс приложения, `am start` tenlux, 11 с, затем **3 свайпа с паузами 3 с** (без force-stop) → в одном процессе ≥120 тиков → `DVFS-DIAG`/`FRAME-COST` печатаются стабильно. (Также выяснилось: Tecno может авто-повернуться в landscape при `accelerometer_rotation=1` → свайпы мимо; на тест ставили `accelerometer_rotation=0, user_rotation=0`, вернули 1/0.)
**Результаты (Tecno, tenlux, во время скролла, p50):**
| конфиг | `presentCall` (мкс) | waitSem | tick(comp-main) | кадр | `LBSwap fps` (content) | SF median |
|---|---|---|---|---|---|---|
| shared (база) | **30945** (p95 47541) | on | 19997 | 32001 | 20.8–21.9 | 16.77 |
| shared + `no-wait-semaphore` | **31398** (p95 46289) | **off** | 20177 | 32023 | 21.0–23.3 | 16.77 |
| shared + `raster-scale=0.5` | **30499** | on | 25960 | 31494 | 20.9–23.3 | 16.77 |
| shared + `ahb-no-cpu-read` | **25905** (p95 34154) | on | 21210 | 26777 | **27.4–32.1** | 16.77 |
| FIFO (images=10) | **29870** (p95 42928) | on | 25151 | 30963 | 19.9–20.2 | 8.33→33.5 мс |
| FIFO + `no-wait-semaphore` | **28779** (p95 49671) | **off** | 26222 | 30461 | 18.7–20.5 | 8.33 |
| *вне скролла (idle, после)* | 164 | on | 38 | 860 | 79–83 | — |
- `FRAME-COST(present-wait)`: `submit p50=189 мкс`; `flushed→presentStart p50=0`; `presentCall p50=28781` (FIFO+no-wait) → **submit быстрый; всё время внутри `vkQueuePresentKHR`**.
- **`no-wait-semaphore` не меняет presentCall (31.4 vs 30.9; FIFO 28.8 vs 29.9) → это НЕ ожидание GPU-semaphore.** `FIFO` с 10 изображениями — тоже ~30 мс → не нехватка изображений. `raster 0.5` — не меняет (30.5). → **Сам вызов `vkQueuePresentKHR` на Mali-G57 (swapchain/драйвер/BLAST-очередь) синхронно блокирует ~26–31 мс**; на Moto тот же путь 1.26 мс. Вне скролла present 0.16 мс / content 79–83 fps → проблема только в режиме скролла/непрерывных кадров.
- `ahb-no-cpu-read` даёт **−16% presentCall (30.9→25.9 мс) и +25–45% content (21→27–32 fps)** — частичный плюс (другой usage/путь AHB), но потолок всё равно ~26 мс. Комбинации (ahb+no-wait, ahb+raster 0.5) не проверял — по таблице видно, что ни no-wait, ни raster сами по себе не меняют present; ahb действует через другой механизм. Проверить цвет/артефакты на ahb-no-cpu-read (скрин не снимал в этом прогоне — в след. раз).
- **atrace `/tmp/tr.atrace` (34 МБ, снят на shared 18:05) не разбирал** — DVFS уже локализует блокировку в `vkQueuePresentKHR`; atrace нужен только для подтверждения (queueBuffer/acquire-fence/RenderThread), можно отложить.

### РЫЧАГ и оценка
- **Рычаг: обойти Vulkan-swapchain present на Tecno.** Раз `vkQueuePresentKHR` сам блокирует ~30 мс (независимо от waitSem/режима/raster), нужно **не презентовать через vkQueuePresentKHR**: **ASurfaceControl-слой-компаньон** (`feat/asurface-1` @044ea870369, MVP уже создаёт слой «Limes page», кадры уходят, 0 крашей) — презентация через `ASurfaceTransaction_setBuffer` + `setAcquireFence` (нужен acquire-fence: `VK_KHR_external_fence_fd`/sync_fd из submit; сейчас `vkGetFenceFdKHR` нет → acquire_fd=−1), backpressure (`setEnableBackPressure`/onComplete), собственная очередь; **не** vkQueuePresentKHR/swapchain. План ASurface (после rebase на vc53): (1) acquire-fence (sync_fd/VK_KHR_external_fence_fd) — иначе SF ждёт/тир; (2) очередь/backpressure: сейчас `queueBuffer` слоя 23–27 fps → должно стать ≥60–120; (3) lifecycle: stale-слои (`Limes page#523141/523151/523167`) после PTR/rotation — destroy/recreate; (4) rebase `feat/asurface-1` @044ea870369 (от vc48) на vc53-i32-q1; (5) x500/Moto-контроль (ASurface default OFF для не-Mali-G57), IME/rotation/PTR; **оценка 3–6 ч** до измеримого 120/8.3 мс.
  - **Ожидание/риск:** после снятия present-блокировки кадр = tick−present ≈ 1–3 мс CPU (flush 0.5 мс, drawImage 0.03 мс) + GPU-рендер; GPU-время на G57 неизвестно — если ≤8 мс, получим 120; если ~10–16 мс — 60–100 fps; ASurface нужен ещё и для 120-Гц презентации (слой презентуется SF на 120 Гц). Проверить первым делом в ASurface-прототипе: `tick`/`present`/`LBSwap fps`.
  - Альтернатива/быстрый чек: `swapchain-present-off.flag` (путь без Vulkan swapchain) — scroll_probe не нашёл SurfaceView BLAST слой (`layer not found`); посмотреть, что он делает (SF list/скрин) — вдруг уже есть альтернативный путь презентации, 15–20 мин.
  - Если ASurface не даст (GPU G57 реально медленный): оптимизация AHB/zero-copy/readback (2–4 ч) + `ahb-no-cpu-read` (уже +25–45% content) как временный рычаг.

## 6. Вывод для владельца (кратко)
- 120 на Tecno **не упирается в матрицу/переключение refresh** (H2: min_refresh=120 → без изменений) и **не лечится present-режимом** (FIFO/MAILBOX → ~19 fps/33–50 мс; shared → 60-Гц SF, контент ~25–29 fps).
- **Главный подозреваемый — стоимость/синхронизация кадра:** compositor tick ~26 мс, из них `vkQueuePresentKHR` (waitSem) ~22.7 мс, CPU-подготовка ~0.1–0.5 мс, UI-поток 8.4 мс (120 Гц). Raster 0.5 и no-wait-sem быстрый тест content fps не подняли — нужно DVFS-подтверждение (пункт 1–2) и atrace (3).
- **Первым делом:** DVFS-DIAG при no-wait/raster + Moto-сравнение + atrace → отличить GPU-render от swapchain-пейсинга → выбрать рычаг (GPU/raster-путь, present/swapchain/AHB, либо ASurface как отдельный AHB-путь). Ожидаемая оценка: диагноз 30–45 мин, фикс — 2–4 ч (если present/pacing) или ASurface-трек (3–6 ч).
- **Состояние Tecno после теста:** vc53-i32-q1 std (17:52:17), HaGeZi+kill-switch (probe ok), флаг только `gpu-compositor-active`; тест-флаги (`perf-stats`, `no-wait-semaphore`, `raster-scale`, `present-mode`, `scroll-*`) удалены; `min_refresh_rate=60`, `peak_refresh_rate=120`, `stayon=false`, `screen_off_timeout=60000`, unlocked (deviceLocked=0), release-0.5.5 открыт. Moto не трогал (owner 0.5.5 vc45 ya.ru). `lb-msaa` — candidate clean. Артефакты: `step0-tecno-{shared,fifo,mailbox,minrr120,perfstats,nowaitsem,raster05}.json`, `/tmp/tr.atrace` (Tecno atrace 34 МБ).
