# Бриф для GigaChat 4: самый быстрый и надёжный способ передачи готового кадра на экран (Android 11+, Limes/Ladybird Android)

## Контекст
Limes — Android-порт Ladybird (C++/Rust/Skia). Композитор рисует кадр (Skia) и сейчас презентует его через **Vulkan swapchain → SurfaceView (BLAST) → SurfaceFlinger**. Нужно: предложить/оценить **альтернативные способы передачи уже нарисованного кадра (AHB/буфер) на экран**, быстрее и надёжнее текущего, с поддержкой **Android 11+ (API 30)**.

## Что имеем сейчас (факты замеров, 27–28.12.2026)
Устройства:
- **Moto G60s** — Android 12 (API 31), Mali-G76 MC4 (Vulkan vendor 0x5045), 120 Гц; наш тестовый.
- **Tecno KL7** — Android 14 (API 34), Mali-G57 MC2 (vendor 0x13B5), 60 Гц матрица (в скролле refresh 60→120→60), основной телефон владельца.
- Других устройств (Adreno/эмулятора) нет.

Текущий Vulkan-swapchain путь (основной, «shared»):
- **Tecno (G57), tenlux-страница, скролл, perf-stats p50:** `DVFS-DIAG tick(comp-main)` 25.95 мс; **`FRAME-COST(present) presentCall` 22.71 мс (p95 42.2)**; `FRAME-COST(compositor)` 24.0 мс; `flush(comp-main)`: total 24.07 мс, acquire 12 мкс, snapshot 23 мкс, drawImage 29 мкс, present+flush 24.0 мс. CPU-подготовка Skia 0.06–0.5 мс; UI 8.4 мс. `LBSwap fps` контента 24–29 (иногда 20–22).
- **Moto (G76, FIFO):** present 1.26 мс; tick 3.39 мс; content 77–115 fps (120-Гц кадры есть); бывает slow/jank-би-модальность (8.33 ↔ 33.3 мс), не зависит от флагов/фичи.
- Tecno refresh не виноват: `min_refresh_rate=120`/peak=120 → те же 16.77 мс.
- Present-режимы Vulkan на Tecno: **shared-continuous `1000111001`** (VK_PRESENT_MODE_SHARED_CONTINUOUS_REFRESH_KHR, images=1, SF period 16.667 → median 16.77/p95 16.81/jank 0.8%, но content ~25–29 fps, а LBSwap 20–29); **FIFO (images=10)** → SF 8.333 (120 Гц), но content падает до ~19 fps (median 33.6–41.9); **MAILBOX** ~19 fps; FIFO+no-wait, shared+no-wait — presentCall не меняется (28.8–31.4 мс) → не semaphore-wait; FIFO с 10/14/20 images — не лучше → не нехватка images; `raster-scale=0.5` — content 24.6–28.7 (не pixel-bound); **`ahb-no-cpu-read.flag`** — presentCall 30.9→25.9 мс, content **27.4–32.1 fps (+25–45%)**, но цвет/артефакты не проверены; `swapchain-present-off.flag` → layer not found (не копал). Idle: present 0.16 мс, content 79–83 fps.
- Вывод диагностики: **сам вызов `vkQueuePresentKHR` на Mali-G57 синхронно блокирует ~26–31 мс** (на Moto тот же путь 1.26 мс); submit 189 мкс, flushed→presentStart 0 → всё внутри present. Вне скролла всё быстро.

ASurface/AHB MVP (вчера, ветка `feat/asurface-1` @044ea870369, 7 фиксов GCH4):
- ASurfaceControl слой `Limes page` (parent SurfaceView BLAST); AHB buffer через `ASurfaceTransaction_setBuffer` (+setBufferTransparency/DataSpace/Geometry/Visibility/EnableBackPressure/setOnComplete/apply).
- Tecno: OFF=1:1 (16.77 мс, jank 0.8%); ON — слой создаётся, кадры идут (`SC-PRESENT: кадр отправлен в слой frames=1,2,3`), 0 крашей, scroll_probe 16.77/p95 16.81/jank 0.8%; **НО:** в слой уходило **23–27 fps** (`BufferQueueProducer [Limes page] queueBuffer: fps=23–27`), нет acquire-fence (`acquire-fence export не удался`, acquire_fd=-1; `VK_KHR_external_fence_fd` не включён), после PTR/rotation остаются stale-слои (`Limes page#523141/523151/523167`), 120 Гц не включался (activeMode 60), IME не проверен, ротация проверена лишь на стартовой. Отчёт `release-056`/`release-057/ASURFACE-TECNO-SMOKE.md`.

Что делает msaa-dev сейчас (ASurface v2, ветка `feat/asurface-vc53` @bb573f513b0, база vc53-i32-q1 @737ae94214e): rebase ASurface на vc53; acquire-fence via `VK_KHR_external_fence_fd`/sync_fd; backpressure/onComplete + своя очередь (≥60–120); lifecycle слоёв (PTR/rotation); только Mali-G57; цель 120 fps/8.3 мс.

## Ограничения/требования
- **Android 11+ (API 30)** — обязательно. Учесть: ASurfaceControl — API 29; `ASurfaceTransaction_setEnableBackPressure` — API 31 (на Android 11 недоступно → нужен graceful fallback); `SurfaceControl`/`SurfaceView`/`ImageReader`/`SurfaceTexture` — доступные API; Vulkan external memory/fence extensions — API 26+/29+; `AHardwareBuffer` — API 26.
- Только **Mali-G57 (Tecno)** нуждается в обходе; на Moto/Adreno должен оставаться рабочий путь (Vulkan FIFO) и/или автофолбэк; x500/120 fps на Moto не сломать.
- Нужны: минимум задержки/максимум fps, отсутствие утечек/утечек слоёв, корректные fences (acquire/release), корректная геометрия/поворот/PTR/IME, безопасный teardown, детект ошибок + fallback на swapchain.
- Не менять рендерер (renderer-v2/SkiaPainter) без нужды; вопрос именно о **presentation path** (как готовый кадр попадает на экран).

## Что просим у GigaChat 4
1) **Перечислить и сравнить все реалистичные пути презентации кадра на Android 11+** (Vulkan swapchain shared/FIFO/MAILBOX; ASurfaceControl+AHB; SurfaceControl.Transaction#setBuffer/SurfaceView BLAST; ImageReader/SurfaceTexture; EGL/GL SurfaceView; др. — если знаешь экзотику), с API-уровнями, плюсами/минусами на Mali-G57, требованиями к fence/ownership/backpressure, ограничениями Android 11.
2) **Поставить диагноз** нашему факту (vkQueuePresentKHR 26–31 мс на G57, Moto 1.26; no-wait/raster/FIFO не помогают; ahb-no-cpu-read +25–45%): что ещё может быть внутри present (BLAST queue, shared-present pacing, GPU wait, HWC, driver) и какой путь/комбинация реально снимут блокировку.
3) **Предложить архитектуру «ASurface/AHB v2»**: acquire/release fences, очередь/backpressure (что делать на API 30 без setEnableBackPressure), сколько буферов, когда release/`ASurfaceControl_release`, life-cycle при смене вкладок/PTR/rotation/IME, 120 Гц (как инициировать), fallback на Vulkan swapchain, метрики приёмки.
4) **Идеи «нового способа»**: если есть более быстрый/простой путь, чем ASurface/AHB (например, SurfaceControl.Transaction#setBuffer с AHB, BLASTBufferQueue, прямой Surface/ANativeWindow, иное), описать прототип и риски.
5) **План проверки/критерии**: что замерить (presentCall/tick/LBSwap fps/GPU-время), какие A/B на Tecno/Moto, когда откатывать.

**Формат ответа:** отчёт (`release-058/GCH4-FRAME-PRESENT-<provider>.md`) — краткий executive summary, таблица вариантов (API level, применимость Android 11/14, ожидаемый эффект, риски), рекомендуемая архитектура, 5–10 конкретных шагов, риски/что может пойти не так, что проверить в первую очередь. **Без изменения кода/репозитория/устройств; только анализ и предложения.** Если факта не знаешь — помечай как гипотезу, не выдумывай. Срок — один ответ, ~10–15 минут.
