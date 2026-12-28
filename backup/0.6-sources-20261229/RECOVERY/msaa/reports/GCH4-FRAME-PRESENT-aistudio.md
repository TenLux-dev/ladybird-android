# GCH4-FRAME-PRESENT — самый быстрый/надёжный presentation path для Android 11+ (Mali-G57, Tecno KL7)

**Автор:** GigaChat 4 (AI Studio), приглашённый архитектор · **Дата:** 2026-12-27 ~19:00 VLAT · **Канал:** GUI (по AGENTS.md — отвечаю текстом, без VK).
**Статус:** только анализ, без изменений кода/репозитория/устройств. Факты — из брифа и отчётов `TECNO-120-DIAG.md`, `ASURFACE-TECNO-SMOKE.md`, `120HZ-SMOOTHNESS-PLAN.md`; где не знаю — помечено **гипотеза**.

---

## 0. Executive summary (3 строки)

- **Диагноз:** на Mali-G57 блокирует не GPU-рендер и не semaphore-wait, а **сам `vkQueuePresentKHR` (26–31 мс, p95 до 47.5)** — независимо от present-режима, числа изображений, waitSem и raster-scale. На Moto тот же вызов 1.26 мс. `ahb-no-cpu-read` — единственный рычаг, давший −16% presentCall и +25–45% content (27–32 fps), но потолок ~26 мс остаётся. **Это драйвер/BLAST-очередь/HWC-путь G57, а не наш рендер.**
- **Рекомендация:** не лечить swapchain-режимами (FIFO/MAILBOX на Tecno → 19 fps). Строить **ASurface/AHB v2 как основной путь презентации на G57** (слой-компаньон + `ASurfaceTransaction_setBuffer` + acquire-fence из submit + собственная очередь/backpressure), с **graceful fallback на Vulkan swapchain** для не-G57 (Moto/Adreno) и для API 30 (без `setEnableBackPressure`). Ожидание: снять 26–31 мс блокировку → кадр = tick−present ≈ 1–3 мс CPU + GPU; если GPU G57 ≤8 мс — 120 Гц достижим.
- **«Новый способ» быстрее/проще:** на Android 11+ **нет** пути дешевле, чем AHB→слой через ASurfaceControl (это и есть то, что уже в MVP). `SurfaceControl.Transaction#setBuffer` (API 31) и `BLASTBufferQueue` — не быстрее, а API-31-only/сложнее; прямой `ANativeWindow/Surface` — медленнее (через SurfaceFlinger legacy, без explicit fence). **Экзотика (SurfaceTexture/ImageReader/EGL)** — не для 120 Гц. Единственный реальный «новый» кандидат — **`ASurfaceTransaction_setBuffer` + sync-fd acquire-fence + setEnableBackPressure на API 31+**, и он уже в работе у msaa-dev.

---

## 1. Таблица вариантов презентации (Android 11+)

| # | Путь | API level | Android 11 (API 30) | Android 14 (API 34) | Ожидаемый эффект на Mali-G57 (Tecno) | Риски / что ломает |
|---|---|---|---|---|---|---|
| 1 | **Vulkan swapchain: shared-continuous** (`VK_PRESENT_MODE_SHARED_CONTINUOUS_REFRESH_KHR`, images=1) — текущий | 26+ (ext), практически 29+ | ✔ работает (60 Гц SF, content 25–29) | ✔ | **не снимает** 26–31 мс presentCall; SF 16.77, content ~21–29 fps. На Moto 120 Гц ок (8.34). | На Tecno потолок ~26 мс в самом вызове. x500 на Moto −15–20% — не включать для G76. |
| 2 | Vulkan swapchain: **FIFO** (images=10) | 26+ | ✔ | ✔ | **деградация**: 19 fps, 33–50 мс/кадр, jank 100%. Не лекарство. | Не использовать на G57. Moto — ок (8.3). |
| 3 | Vulkan swapchain: **MAILBOX** (images=12) | 26+ | ✔ | ✔ | ~19 fps, 33–50 мс. Не лекарство. | То же. |
| 4 | **ASurfaceControl + AHB** (`ASurfaceTransaction_setBuffer`, слой-компаньон parent SurfaceView BLAST) — MVP `feat/asurface-1` | **29+** (ASurfaceControl), AHB 26+ | ⚠️ API 30: слой работает, **но `setEnableBackPressure` недоступен** (API 31) → нужен свой backpressure-слой (см. §3) | ✔ | **главный кандидат**: снимает vkQueuePresentKHR-блокировку (кадр в слой через setBuffer, не через swapchain present). MVP: слой создаётся, кадры идут, 0 крашей; но acquire-fence нет (−1), queueBuffer слоя 23–27 fps, stale-слои. | acquire-fence обязателен (иначе SF ждёт/тир); backpressure на API 30 — свой; lifecycle слоёв (PTR/rotation/IME/teardown); 120-Гц инициация. |
| 5 | **SurfaceControl.Transaction#setBuffer** (AHB) — Java/NDK, API 31 | **31** | ❌ недоступно | ✔ | Не быстрее пути #4 (тот же SF-путь), но **c API 31 можно `setEnableBackPressure`** — полезен как **дополнение** к #4 на API 31+, не замена. | API 31+ only; не решает G57-блокировку сам по себе; требует SurfaceControl-держатель (тот же слой). |
| 6 | **BLASTBufferQueue** (SurfaceView/BLAST) | 28+ (BLAST), практически 29+ | ✔ (через SurfaceView BLAST — уже наш parent) | ✔ | Не отдельный путь презентации кадра, а **механизм очереди** под слоем. Сам по себе не снимает 26–31 мс (это и есть текущий parent). | Менять BLAST-параметры (buffer count, maxAcquire) — гипотеза, не проверено; риск сломать 1:1 на Moto. |
| 7 | Прямой **ANativeWindow/Surface** (`ANativeWindow_lock`/`queueBuffer`) | 26+ | ✔ | ✔ | **Медленнее** (legacy SurfaceFlinger path, implicit fences, ~2 копирования на G57 — гипотеза). Не для 120 Гц. | Теряет explicit fence/backpressure; риск регрессии на обоих. |
| 8 | **SurfaceTexture/ImageReader** (AHB→Surface) | 26+ / 28+ | ✔ | ✔ | Не путь на экран (SurfaceTexture — к GL-стриму, ImageReader — readback). **Только как fallback-источник AHB**, не презентация. | Лишняя копия/readback → 120 Гц нереалистично. |
| 9 | **EGL/GL SurfaceView** | 26+ | ✔ | ✔ | Не наш стек (Skia/Vulkan); eglSwapBuffers на G57 — тот же SF-путь, ~16–33 мс (гипотеза). Не кандидат. | Двойной рендер-путь, QA на двух устройствах. |

**Вывод по таблице:** единственный путь, который **снимает саму блокировку** (а не подбирает режим внутри неё) — **#4 ASurfaceControl+AHB**, доведённый до v2 (fence + очередь + backpressure + lifecycle). #5 — полезное дополнение на API 31+ (backpressure), не замена. Всё остальное — либо тот же SF-путь, либо медленнее, либо API-31-only.

---

## 2. Диагноз: что внутри `vkQueuePresentKHR` даёт 26–31 мс на G57

Факты (из `TECNO-120-DIAG.md` §5b):
- `submit p50=189 мкс`, `flushed→presentStart p50=0` → **всё время внутри `vkQueuePresentKHR`**.
- `no-wait-semaphore` **не меняет** presentCall (31.4 vs 30.9) → **не semaphore-wait**.
- FIFO с 10 изображениями — те же ~30 мс → **не нехватка изображений**.
- `raster-scale=0.5` — не меняет (30.5) → **не pixel-bound raster**.
- `ahb-no-cpu-read` — **−16% presentCall (30.9→25.9) и +25–45% content (21→27–32)** → действует через **другой механизм** (usage/путь AHB, не swapchain-пейсинг).
- Вне скролла: present 0.16 мс, content 79–83 fps → **проблема только в непрерывном кадровом режиме**.

Что это может быть (по убыванию вероятности, **гипотезы** — не факты):

1. **BLAST/BufferQueue pacing на стороне SF для shared-continuous на G57.** `vkQueuePresentKHR` в shared-continuous с images=1 фактически **ждёт освобождения единственного изображения/латча от SF** — на G57 драйвер ждёт ~26 мс (один vsync-период 16.7 + внутренний stall), на G76 — 1.26 мс. Совпадает с: (а) не лечится no-wait/raster/images, (б) `ahb-no-cpu-read` меняет **usage буфера** → другой латч/путь в SF → −16%. **Проверка:** atrace `queueBuffer/dequeueBuffer` на Tecno — если dequeue блокирует ~26 мс, это оно.
2. **HWC/драйвер Mali-G57: синхронный импорт AHB в презент-путь.** G57 (в отличие от G76) делает **CPU-side импорт/валидацию AHB** при present (не при acquire) → 26–31 мс только под скроллом (вне — буфер уже «тёплый»). `ahb-no-cpu-read` убирает CPU-read → −16%. **Проверка:** `ahb-no-cpu-read` + atrace `VkQueueSubmit`/`present` — если presentCall падает до ~16 мс (vsync), это оно.
3. **Двойная презентация (слой + swapchain) в MVP.** `try_present_surface_control_frame` при занятом `held_buffer` возвращает false → кадр уходит **и swapchain-путём тоже** → `vkQueuePresentKHR` всё ещё вызывается и блокирует. Совпадает с queueBuffer слоя 23–27 fps (часть кадров — в слой, часть — в swapchain). **Проверка:** счётчик «кадр в слой vs swapchain» (в MVP уже есть `frames=1,2,3` — расширить на «кадр НЕ в слой»). Если да — **сначала отключить swapchain-present в ASurface-режиме** (это и есть `swapchain-present-off.flag`, который дал `layer not found` — надо чинить детект, не путь).
4. **DVFS/частотный переход G57 под скроллом.** `tick(comp-main)` 26 мс коррелирует с present; вне скролла 43 мкс. **Гипотеза** — не проверено, но `ahb-no-cpu-read` меняет оба (tick 21.2→25.9 мс — не падает), так что DVFS — следствие, не причина.

**Что реально снимет блокировку (комбинация, по приоритету):**
- **A. Убрать `vkQueuePresentKHR` из горячего пути** — ASurface v2: слой-компаньон + `setBuffer` + acquire-fence; **не звать vkQueuePresentKHR, когда слой активен** (иначе #3). Это снимает 26–31 мс **независимо от причины 1–3**.
- **B. На API 31+** — `ASurfaceTransaction_setEnableBackPressure(true)` + `setOnComplete` → SF сам тормозит producer ровно на vsync (без нашей очереди в user-space). **На API 30 — своя очередь (см. §3).**
- **C. `ahb-no-cpu-read` как временный рычаг** (уже +25–45% content) — **но только после проверки цвета/артефактов** (в отчёте не проверено). Не потолок, а мост.
- **D. Не делать:** FIFO/MAILBOX на Tecno (19 fps), raster-scale как лекарство (не меняет present), no-wait-semaphore (не меняет).

---

## 3. Архитектура ASurface/AHB v2

### 3.1 Fences (acquire/release)
- **Acquire:** из **submit** (не из отдельной `vkGetFenceFdKHR` — её нет в MVP): включить `VK_KHR_external_fence_fd` (или `VK_KHR_external_fence_sync_fd` на API 27+) → `vkGetFenceFdKHR(.., SYNC_FD)` **после** `vkQueueSubmit` → `ASurfaceTransaction_setBuffer(txn, layer, ahb, acquire_fence_fd)`. **Обязательно**: если fd = −1 (как сейчас) — SF ждёт/тир; **не отправлять кадр в слой без fence** (fallback на swapchain).
- **Release:** `ASurfaceTransaction_setOnComplete(txn, context, callback)` (3-арг. NDK — уже починено в MVP) → **возвращает release-fence** → импортировать в Vulkan (`VK_EXTERNAL_FENCE_FD`) или `sync_wait` **до** переиспользования AHB. **Без release-fence — утечка/гонка** (MVP: held_buffer без release).
- **Правило:** один AHB в полёте = один acquire-fence + один release-fence. **Никогда не читать AHB CPU** (`ahb-no-cpu-read` — включить по умолчанию в v2).

### 3.2 Очередь / backpressure
- **API 31+:** `ASurfaceTransaction_setEnableBackPressure(transaction, layer, true)` — **единственный правильный backpressure** (SF сам блокирует dequeue на vsync). Плюс `setOnComplete` для release.
- **API 30 (Android 11, обязательно):** `setEnableBackPressure` **недоступен** → своя очередь:
  - **Ring из 3–4 AHB** (не 2 — см. §3.3), producer (compositor) **не dequeue**, пока `onComplete` не вернул release-fence для самого старого буфера.
  - **Семафор/`sync_wait` на release-fence** в compositor-потоке (не в UI) — блокировка ≤16.7 мс на 60 Гц, ≤8.3 на 120.
  - **Fallback при переполнении:** если все 3–4 заняты — **пропустить кадр** (не блокировать tick) и **не звать vkQueuePresentKHR** (иначе возвращаем 26 мс). Метрика: `dropped_frames` — приёмка ≤1% на 120 Гц.
- **Не** использовать `BufferQueueProducer` default (MVP: 23–27 fps — это и есть отсутствие backpressure).

### 3.3 Число буферов
- **3 AHB** — старт (2 — риск блокировки при onComplete-латентности; 4 — лишняя память на G57).
- **+1** если `setEnableBackPressure` недоступен (API 30) → 4.
- **Не** 10+ (как FIFO images=10 — не помогло, только память).

### 3.4 Lifecycle (PTR / rotation / IME / teardown)
- **PTR (pull-to-refresh):** на PTR — **`ASurfaceTransaction_setVisibility(layer, false)` + `setBuffer(nullptr)`** (не destroy) → после PTR — `setVisibility(true)` + новый `setBuffer`. **Не пересоздавать слой** (MVP: stale `Limes page#523141/523151/523167` — пересоздание = утечка). **Обязательно:** `ASurfaceControl_release` старого слоя **только** после onComplete последнего кадра.
- **Rotation:** `surfaceChanged` → **не destroy**, а `setGeometry(txn, layer, src, dst, transform)` (5-арг. C ABI — уже починено) + `setBuffer` с новым AHB. **Проверять на контентной странице** (MVP: ротация на стартовой — не валидно).
- **IME:** клавиатура — **не трогать слой** (IME — отдельный слой SF, наш parent SurfaceView BLAST). **Проверить:** тап по адресной строке (низ страницы) — `mInputShown=true`, слой `Limes page` не должен пересоздаваться. **Если** IME перекрывает — `setVisibility(false)` на время IME (не destroy).
- **Teardown (вкладка/приложение):** `setBuffer(nullptr)` + `setVisibility(false)` + **дождаться onComplete** → `ASurfaceControl_release` (не `_destroy` — починено в MVP: `ASurfaceControl_release` NDK-имя). **0 слоёв в `dumpsys SurfaceFlinger --list` после teardown** — приёмка.
- **Stale-слои (баг MVP):** добавить **`sc_layer_id` в state** + при пересоздании — **`ASurfaceControl_release` старого по id** (не «оставить»). Метрика: `dumpsys SurfaceFlinger --list | grep Limes` — ровно 0 или 1 (текущий).

### 3.5 120 Гц (как инициировать на Tecno)
- **Не** через swapchain-режим (FIFO на Tecno → 19 fps). **Через слой**: `ASurfaceTransaction_setBuffer` **не задаёт частоту** — частота = `mActiveRenderFrameRate` родителя (SurfaceView BLAST). **Инициировать:** `setDisplayRefreshRate(120)` **до** скролла (уже есть `applySystemDisplayRefreshRate`), **плюс** `min_refresh_rate=120`/`peak_refresh_rate=120` (уже проверено — не ломает). **Ключевое:** слой должен **получать кадры ≥120/с** — это и есть очередь/backpressure (§3.2). Без неё queueBuffer 23–27 fps → 120 Гц не включится (MVP: activeMode 60).
- **Проверка:** `dumpsys display` → `activeMode=120.00` **во время скролла** + `BufferQueueProducer [Limes page] fps ≥110`.

### 3.6 Fallback на Vulkan swapchain
- **Триггеры (любой → fallback, не краш):**
  - `ASurfaceTransaction_setBuffer` вернул error / onComplete с `fence=-1` 3 раза подряд.
  - `queueBuffer` слоя < 40 fps 2 секунды (API 30 без backpressure).
  - `VK_KHR_external_fence_fd` нет на устройстве (Moto/Adreno) — **не включать ASurface вообще** (default OFF для не-G57 — уже в плане).
  - PTR/rotation/IME — **не fallback**, а lifecycle (§3.4).
- **Fallback:** `vkQueuePresentKHR` (shared-continuous на G57 — 60 Гц, не FIFO), **не** MAILBOX. **Авто-возврат** в ASurface при восстановлении условий (метрика `fallback_count`).
- **Moto/Adreno:** ASurface **OFF** (Vulkan FIFO — 8.3 мс, x500 не ломать).

### 3.7 Метрики приёмки (что мерить)
- `presentCall` (DVFS-DIAG) — **цель ≤8.3 мс на 120 Гц / ≤16.7 на 60** (сейчас 26–31).
- `tick(comp-main)` — ≤8.3/16.7 (сейчас 26).
- `BufferQueueProducer [Limes page] fps` — **≥110** (сейчас 23–27).
- `scroll_probe` Tecno — median ≤8.5, p95 ≤15, jank ≤20% (сейчас 16.77/16.8/0.8%).
- `LBSwap fps` (content) — ≥100 (сейчас 21–29).
- `dumpsys SurfaceFlinger --list | grep Limes` — 0 или 1 (не 3+).
- `fallback_count` — 0 в steady-state.
- **x500 на Moto ≥104** (не ломать) + Moto scroll_probe 8.3.

---

## 4. «Новый способ» — есть ли быстрее/проще, чем ASurface/AHB?

**Короткий ответ: нет.** На Android 11+ для **готового кадра (AHB) → экран** дешевле ASurfaceControl-пути ничего нет. Разбор:

| Кандидат | Быстрее? | Проще? | Почему нет |
|---|---|---|---|
| `SurfaceControl.Transaction#setBuffer` (AHB) | ❌ тот же SF-путь | ❌ сложнее (Java/NDK bridge, API 31) | Не снимает G57-блокировку сам; **полезен только как API-31 backpressure** поверх #4. |
| `BLASTBufferQueue` (параметры) | ❌ не путь презентации | ⚠️ частично | Это **наш parent** (SurfaceView BLAST) — уже в стеке. Менять buffer count/maxAcquire — гипотеза, не рычаг. |
| Прямой `ANativeWindow/Surface` | ❌ медленнее (legacy SF, implicit fences) | ❌ | Теряет explicit fence/backpressure; ~2 копии на G57 (гипотеза). |
| `SurfaceTexture`/`ImageReader` | ❌ не на экран (readback/GL-stream) | ❌ | 120 Гц нереалистично. |
| EGL/GL SurfaceView | ❌ не наш стек | ❌ | Двойной рендер-путь, QA на 2 устройствах. |
| **`AHWB + setBuffer + sync-fd + backpressure (API 31)`** | ✅ **да, это и есть v2** | ✅ | Уже в работе у msaa-dev — **не новый, а доведённый MVP**. |

**Единственный «новый» элемент, которого нет в MVP и который реально снимает 26–31 мс:** **не звать `vkQueuePresentKHR`, когда слой активен** (пункт #3 диагноза). В MVP `try_present…` при `held_buffer` занятом → false → кадр идёт swapchain-путём **тоже** → блокировка остаётся. **Это — первый прототип-шаг (§5, шаг 1).**

---

## 5. План проверки (5–10 шагов, без кода/устройств — только что мерить)

1. **DVFS-DIAG под `swapchain-present-off` + ASurface ON** (починить детект слоя, не путь): если `presentCall` падает с 26–31 → ≤8.3 — **подтверждён диагноз #3 (двойная презентация)**. Это самый дешёвый тест (1 сборка, 1 прогон на Tecno).
2. **atrace `queueBuffer/dequeueBuffer` на Tecno (shared, скролл)** — кто держит 26 мс: dequeue (→ #1 BLAST-pacing) vs present (→ #2 драйвер). 34 МБ уже снят (`/tmp/tr.atrace`) — **разобрать, не снимать новый**.
3. **`ahb-no-cpu-read` + проверка цвета/артефактов** (скрин `asurface-tecno-on3.png` уже есть — сравнить с OFF). Если чисто — **включить по умолчанию в v2** (мост +25–45%).
4. **ASurface v2 прототип (fence + очередь + lifecycle) на Tecno, 120-Гц скролл:** `presentCall`/`tick`/`queueBuffer fps`/`activeMode`. Цель — §3.7.
5. **API 30 (Android 11) — если устройства нет, пометить «не проверено»:** своя очередь (4 AHB) + `setEnableBackPressure` отсутствует → `fallback_count` на API 30. **Гипотеза — не выдумывать факт.**
6. **Moto-контроль:** ASurface OFF → Vulkan FIFO → scroll_probe 8.3, x500 ≥104. **Не сломать.**
7. **Lifecycle-смоук:** PTR → rotation (на контентной странице) → IME (тап по адресной строке) → teardown → `dumpsys SurfaceFlinger --list | grep Limes` = 0/1, 0 крашей.
8. **Авто-fallback:** отключить `VK_KHR_external_fence_fd` эмуляцией (нет proc) → ASurface не включается → swapchain shared, 0 крашей.
9. **Критерии отката (когда НЕ выпускать v2 в 0.5.7):**
   - `presentCall` > 16.7 мс на Tecno после шага 4 (не снял блокировку).
   - `queueBuffer fps` < 60 на API 30 (своя очередь не работает).
   - **любой** краш в шаге 7 (lifecycle).
   - x500 на Moto < 104 (шаг 6).
   - **Откат = флаг OFF (уже 1:1, проверено)** — не удаляя код.
10. **Что проверить в первую очередь (15 мин, без сборки):** разобрать `/tmp/tr.atrace` (шаг 2) + сравнить `asurface-tecno-on3.png` vs OFF (шаг 3). Это **бесплатно** и сразу скажет, причина #1, #2 или #3.

---

## 6. Риски / что может пойти не так

- **G57 GPU реально медленный (не present).** Если после снятия блокировки `tick` остаётся ~26 мс (GPU-рендер >8 мс) — 120 Гц не будет, потолок 60–100 fps. **Признак:** `presentCall` ≤8.3, но `tick` 26. Тогда — оптимизация AHB/zero-copy (2–4 ч), не presentation path. **Не путать с present-блокировкой.**
- **API 30 без `setEnableBackPressure`** — своя очередь может сама блокировать (4 AHB + sync_wait). **Риск:** 120 Гц на Android 11 не достижим → fallback на 60 Гц (не краш). **Пометить гипотезой до проверки.**
- **Stale-слои (MVP-баг)** — если не починить lifecycle, утечка = OOM/`layer not found` на 2-й вкладке. **Приёмка: 0/1 слой после teardown.**
- **Двойная презентация** — если шаг 1 не отключит vkQueuePresentKHR полностью, 26 мс останется «в фоне» и метрики соврут. **Метрика: `presentCall` в ASurface-режиме должен быть 0 (не вызывается), не «меньше».**
- **`ahb-no-cpu-read` артефакты** — не проверены цветом. Если есть — рычаг не годится как мост, только v2.
- **Moto-регрессия** — shared на G76 даёт x500 −15–20%. ASurface OFF для не-G57 — **обязательный default**, не «потом».
- **IME/rotation на контентной странице** — не проверено в MVP (ротация на стартовой, IME не открылся). **Не выпускать без шага 7.**
- **`swapchain-present-off` детект** — сейчас `layer not found` (ломает scroll_probe). Чинить детект, не путь.
- **Устройств только 2 (G76 + G57)** — «проверено на Adreno» невозможно. Фиксируем как ограничение, не выдумываем.

---

## 7. Рекомендация (одной строкой)

**Строить ASurface/AHB v2 (fence + 3–4 AHB + своя очередь на API 30 / `setEnableBackPressure` на 31+ + lifecycle + не звать vkQueuePresentKHR в ASurface-режиме) как основной путь на Mali-G57, с флагом OFF по умолчанию для не-G57 и graceful fallback на Vulkan shared-continuous; первый шаг — разобрать `/tmp/tr.atrace` + `ahb-no-cpu-read` цвет (бесплатно, 15 мин), затем прототип «не звать vkQueuePresentKHR» (шаг 1) — это самый дешёвый тест диагноза #3.**

---
*Факты — из брифа `GCH4-FRAME-PRESENT-BRIEF.md`, `TECNO-120-DIAG.md` (§5b), `ASURFACE-TECNO-SMOKE.md` (§3/§5), `120HZ-SMOOTHNESS-PLAN.md` (§0–1). Всё, что не из этих файлов — помечено «гипотеза». Изменений кода/репозитория/устройств не делал.*