# Limes 0.5.0 — WebGPU в Limes: zero-copy 3D на 106–123 fps, перф 0.4.9 и up052

Релиз от 25 декабря 2026. Главное — **WebGPU в Limes**: веб-страницы могут вызвать `navigator.gpu`, получить адаптер и устройство, скомпилировать WGSL, построить render pipeline и нарисовать текстурированный 3D-куб с vertex/index/uniform-буферами, depth24plus и `drawIndexed` в обычный `<canvas>`, прочитать результат через `mapAsync` и рисовать сразу в два канваса. Всё включается **автоматически, без флагов**, и выводится через zero-copy слой — **106–123 fps** в 120-кадровых окнах на merged-кандидате и **до 120 fps** на финальной signed-сборке без записи экрана (Moto G60s, дисплей 120 Гц). В 0.5.0 также вошли весь перф-пакет 0.4.9 (style-bench 717–815 → 402–490 мс, `getComputedStyle` 126,7 → ~47 мс, `Object.freeze`/`seal` 1668 → 100 мс, `sort2` −54%, `re.create` −70%) и пять точечных исправлений из upstream 2026.52: сессионные cookies, адресные cookie-изменения, JIT shape-declare, DOMTokenList в Rust и переиспользование соединений.

> **Неофициальная сборка на движке Ladybird. Не связана с Ladybird Browser Initiative.** Это не официальный релиз Ladybird. WebGPU в Limes — собственная реализация поверх wgpu, а не Chromium и не официальный WebGPU-стек Ladybird.

**Как мерили.** Moto G60s (Mali-G76 MC4, 1080×2460, 120 Гц), JIT ON, продуктовые дефолты. WebGPU — на нашей тестовой странице с текстурированным кубом: 120-кадровые окна, zero-copy слой; отдельно — 40-секундный прогон, resize, два канваса, error scopes и readback. На финальной signed 0.5.0: i5-test без записи — 86,5 → 111,5 → 119,1 → 118,9 → 118,4 → 120,0 fps (итог 110,9 за 752 кадра); первый прогон куба с записью экрана — 52,9–79,3 fps (запись + прогрев); два канваса без записи — 95,5–105,6 fps. Поэтому «106–123» — диапазон 120-кадровых окон на merged, а не гарантия на каждом прогоне. Перф 0.4.9 — на signed 0.4.9 (vc 39; 4 прогона style-bench, 3 — dom-bench); merged-кандидат 0.5 — те же тесты и x500 A/B. Test262 — полный tc39/test262 на host-билде LibJS (JIT и non-JIT). Tecno в этом раунде не трогали; izzy-APK — по статусу финальной сборки (см. «Обновление»). Сравнения с Chrome в этом раунде не проводилось — о паритете с Chrome не заявляем.

## Что изменилось в 0.5.0

### Коротко

| Что | Было (0.4.9) | Стало (0.5.0) |
|---|---:|---:|
| WebGPU в браузере | нет | **есть: `navigator.gpu`, WGSL, 3D, readback, 2 канваса** |
| Zero-copy 3D, Moto | — | **106–123 fps** (merged, 120-кадровые окна); на signed без записи — до **120 fps**; 40 с — **118,6 fps** |
| WebGPU: авто-включение | — | **без флагов**, для `<canvas>` с `getContext('webgpu')` |
| x500, A/B merged / 0.4.9 | 98,5 (медиана) | **103,8** (медиана merged; разброс ±5–8 fps) |
| style-bench (0.4.9) | 717–815 мс | **402–490 мс** (медиана 447; −35…−44%) |
| dom-bench (0.4.9) | 313–330 мс | **260–273 мс** (медиана 273) |
| `getComputedStyle` (0.4.9) | 126,7 мс | **~46–49 мс** |
| `Object.freeze`+`seal` (0.4.9) | 1668 мс | **100 мс** (−94%) |
| `sort2` / `re.create` (0.4.9) | 2273 / 112–128 мс | **971–1071 / 32–38 мс** |
| Test262 (объединённый 0.5) | 53 530 / 579 / 2 / 0 | **53 530 / 579 / 2 / 0**, новых 0, JIT = non-JIT |

### WebGPU в Limes: что работает

**Точка входа и устройство.** `navigator.gpu` — объект; `requestAdapter()` возвращает `GPUAdapter` (промис), `adapter.requestDevice()` — `GPUDevice`; `device.queue` — `GPUQueue`, причём `device.queue === queue`. `device.lost` — Promise, который резолвится при `device.destroy()` объектом `{reason: "destroyed", message: "GPUDevice.destroy() was called"}` (повторный `await` даёт тот же результат); `destroy()` идемпотентен и реально освобождает ресурсы VM (после него запись в старый буфер ловится error scope'ом, а `:Compositor` PSS падает с 363 307 до 211 243 кБ). `device.limits`/`device.features`, `GPUDeviceLostInfo` как интерфейс и реальная потеря устройства (`reason: "unknown"`) — в 0.5.x.

**Канвас.** `canvas.getContext("webgpu")` возвращает `GPUCanvasContext`; повторный вызов — тот же объект. `configure({device, format: "rgba8unorm"})`, `getCurrentTexture()`, `unconfigure()` (после него `getCurrentTexture()` кидает `InvalidStateError: GPUCanvasContext is not configured`), повторный `configure()`. `getContext` дважды, `configure` дважды и resize проверены: при resize (750×750 → 1050×650) текстура канваса и depth пересоздаются, кадр продолжает идти (113,9 fps после resize). Формат цели — только `rgba8unorm`.

**Шейдеры и пайплайны.** WGSL: `createShaderModule`, `getCompilationInfo()` — настоящие диагностики naga (не заглушка); невалидный WGSL не роняет воркер, а приходит в error scope / `GPUError`. `createRenderPipeline` (и `createRenderPipelineAsync` не проверялся — используйте `createRenderPipeline`): `vertex`/`fragment`, `buffers`, `targets`, `primitive` — `topology` (`triangle-list`, `triangle-strip`, `point-list`; `line-list`/`line-strip` нет), `cullMode` (`back` работает — треугольник с обратной намоткой не рисуется), `frontFace` (`ccw`/`cw`), `blend` (color/alpha: `add`/`subtract`/`reverse-subtract`/`min`/`max`; факторы `zero`/`one`/`src`/`one-minus-src`/`src-alpha`/`one-minus-src-alpha`/`dst`/`one-minus-dst`/`dst-alpha`/`one-minus-dst-alpha`/`src-alpha-saturated`), `depthStencil` с `depth24plus`, `depthWriteEnabled`, `depthCompare`. Один color attachment; без MSAA/resolve.

**Буферы, bind groups, отрисовка.** `GPUBuffer` — vertex, index, uniform; `createBuffer({size, usage, mappedAtCreation})`; `getMappedRange()` (полный диапазон; повторный вызов — тот же `ArrayBuffer`), запись, `unmap()`, затем буфер используется в отрисовке; `writeBuffer(buffer, bufferOffset, data, dataOffset?, size?)` — `dataOffset`/`size` в элементах TypedArray, проверены с Float32Array и DataView; `createBindGroup` с uniform-буфером, текстурой и сэмплером; `createCommandEncoder`, `beginRenderPass` с `loadOp` (`clear`/`load`), `clearValue`, `storeOp` (`store`/`discard`), depth load/store/clearValue; `setPipeline`, `setBindGroup`, `setVertexBuffer`, `setIndexBuffer`, `draw`, `drawIndexed`; `queue.submit`, `onSubmittedWorkDone`. Проверено визуально: текстурированный куб (Mali-G76 MC4), плоский куб, треугольник, `triangle-strip` + alpha-blend, `cullMode:'back'`, второй пасс с `loadOp:'load'` сохраняет первый, `storeOp:'discard'` принимается.

**Readback.** `copyBufferToBuffer` → `mapAsync(READ)` → `getMappedRange` (копия ArrayBuffer; запись в неё в буфер не уходит) → `unmap`; `copyTextureToBuffer` (сигнатура I4: `(texture, buffer, offset, width, height)`) → `mapAsync` → чтение пикселей. Фактические проверки на Moto: uniform readback — `maxDiff=1.91e-7`, `MATCH=true`; texture readback — `px(0,0)=[255,60,200,255]`, `px(5,5)=[255,214,10,255]`, `px(10,6)=[20,30,60,255]`, `MATCH=true`; `mappedAtCreation`-буфер (48 Б, 6 вершин) прочитан обратно — `MATCH=true`; `writeBuffer` с `dataOffset/size` — `MATCH=true`. `mapAsync(WRITE)` не поддерживается; `mappedAtCreation` загружает обратно только полный диапазон.

**Авто-включение без флагов.** Обычный `<canvas>` без `data-webgpu`: как только страница вызывает `getContext("webgpu")`, канвас помечается `data-limes-webgpu="1"`; UI в авто-режиме (опрос каждые 150 мс, старт через 700 мс) лениво поднимает inline-слой при первом WebGPU-канвасе, шлёт union-rect всех канвасов и обновляет его при resize/скролле. На устройстве для теста не было ни одного `webgpu-layer*.flag`. `webgpu-layer-off.flag` — явный opt-out (слой не стартует); `webgpu-layer.flag` + `webgpu-layer-inline.flag` — прежний debug/override, `webgpu-spike.flag` — CPU-copy fallback и A1-оверлей (см. ниже). На обычной странице без WebGPU в логе только строка «авто-режим…» — слой не создаётся.

**Zero-copy.** Текстура WebGPU-канваса сэмплится напрямую Skia на том же wgpu-VkDevice и выводится в swapchain (VkSurfaceKHR/VkSwapchainKHR на устройстве wgpu): без AHB и без CPU-копии в основном пути. 120-кадровые окна на merged-кандидате (textured cube, inline, 750×750): **109,9 / 123,0 / 120,0 / 112,1 / 110,2 / 106,1 fps**; после resize — **113,9 fps**. В 40-секундном прогоне I6 — 4750 кадров, avg **8,43 мс**, p95 **11,07 мс**, **118,6 fps**, штатная остановка при уходе со страницы. Для сравнения: full-content A1-слой на том же кубе — 115,8 / 90,3 fps; два канваса — 91,4–119,6 fps (I5), 90,8 fps в первом окне I6; RC-прогоны I5 — 103,3–119,0 fps. Дисплей Moto — 120 Гц, поэтому «120 fps» — это его потолок, а не обещание на всех устройствах. На финальной signed 0.5.0 (смоук): i5-test без записи экрана — 86,5 → 111,5 → 119,1 → 118,9 → 118,4 → 120,0 fps, итог 110,9 fps за 752 кадра; два канваса без записи — 95,5–105,6 fps; первый прогон куба с записью экрана — 52,9–79,3 fps, два канваса с записью — 62,4–91,9 fps (запись и первый запуск заметно снижают fps).

**Два канваса и один слой.** Два обычных канваса на странице (750×750 и 600×750 px) получают две свои текстуры и рисуются в одном общем inline-слое на union-rect **1350×750**: `canvas mode: 2 JS WebGPU canvas texture(s)`, `auto layout: canvas'ов=2 rects=0,0,750,750,750,0,600,750`. Каждый канвас — со своим depth и своими командами (canvas_id в command buffer); слева куб с жёлто-тёмно-синей текстурой и маджентовой рамкой, справа — зелёно-оранжевой и циановой; HUD `fps 112.1 frame 1156 JS WebGPU canvas 1350x750`. До **8** канвасов в авто-режиме; перекрывающиеся рисуются по возрастанию `canvas_id`, раскладка сопоставляется по порядку DOM/создания; если канвасы не соприкасаются, промежуток чёрный.

**Ошибки и диагностика.** `pushErrorScope("validation" | "out-of-memory" | "internal")` / `popErrorScope()` ловят и WGSL-ошибки, и реальные wgpu-ошибки (validation/OOM/internal) — не только «заглушки». Проверено 7 сценариев на Moto: запись в уничтоженный буфер (`writeBuffer: buffer 3 does not exist (destroyed or never created)`), `writeBuffer` за границы, несовпадение bind group, `copyBufferToBuffer` за границы, `draw` за пределами вершинного буфера, слишком большая текстура (`createTexture: invalid size 10000x10 (allowed 1..=4096, max 256 textures)`), чистый scope → `null`. Тексты ошибок — сырые описания wgpu; после всех ошибок девайс продолжает рендерить (118,6 fps за 40 с). `createBuffer(0)` кидает `InvalidStateError: createBuffer: zero size`. Ошибки **вне** scope не дают `onuncapturederror`/`console.error`: они остаются в VM-логе и выдаются следующему `popErrorScope` (или теряются, если scope не пушился); scope'ы не являются вложенными стеками (ошибка не того фильтра остаётся в логе); OOM-ветка реализована классификацией, но реальный OOM не провоцировался.

### Честные ограничения WebGPU в 0.5.0

- **Один общий inline-слой (union) на все WebGPU-канвасы, до 8 канвасов**, только в авто-режиме. Если канвасы не соприкасаются — промежуток чёрный; перекрывающиеся рисуются по возрастанию `canvas_id` (не по z-index); раскладка сопоставляется канвасам по порядку DOM/создания. Отдельных слоёв на канвас нет.
- **Один color attachment.** Нет MSAA/`resolveTarget`, timestamps, occlusion query; формат цели фиксирован `rgba8unorm`; `alphaMode` не проверялся (в I4 игнорировался); нет `stripIndexFormat`, `alphaToCoverage`, depth-bias/stencil; `GPUVertexFormat` не расширялся.
- **Нет storage-текстур/bindings, compute, render bundles, render-to-texture, query sets, лимитов/фич адаптера** (`device.limits`, `device.features`, `maxTextureDimension2D` не реализованы); нет `line-list`/`line-strip`. Текстуры — до 4096, не более 256 в VM.
- **`mapAsync(WRITE)` не поддерживается**; после `mapAsync(READ)` ArrayBuffer — копия (запись в неё не уходит в буфер); `mappedAtCreation` загружает обратно только полный диапазон (частичный `getMappedRange` не сохраняется).
- **`copyTextureToBuffer` — старая I4-сигнатура** `(texture, buffer, offset, width, height)`, не спековая `{texture, mipLevel}`/`copySize`; **`copyBufferToTexture` отсутствует**. `copyBufferToBuffer` — как в I4.
- **`device.lost` резолвится только на `destroy()`**; реальная потеря устройства (GPU reset/`reason:"unknown"`) не детектится; `GPUDeviceLostInfo` — plain-объект, не отдельный интерфейс. `device.destroy()` не убивает канвас-текстуры и zero-copy слой; teardown VM при уходе со страницы не делается — только явный `destroy()`.
- **Ошибки вне error scope не идут в `onuncapturederror`/console.error**; остаются в VM-логе до следующего `popErrorScope` или теряются. Scope'ы не вложенные стеки; текст ошибок — сырой wgpu, не WebGPU-формат; OOM не провоцировался.
- **Синхронные mailbox-запросы** (`getCompilationInfo`, проверка WGSL в `popErrorScope`, `onSubmittedWorkDone`) требуют уже работающего слоя: если вызвать их до того, как UI поднял слой (например, сразу при загрузке страницы), они могут не успеть/не ответить.
- **A1-слой и legacy-флаги остаются:** `webgpu-spike.flag` — CPU-copy fallback (AHB-путь) и A1 full-content оверлей; `webgpu-layer.flag`/`webgpu-layer-inline.flag` — debug-override; `webgpu-layer-off.flag` — opt-out. Авто-режим — основной путь; CPU-copy fallback проверен (`WGPU_LIMES: ok=1 adapter="Mali-G76 MC4" … readback probes center=(109,131,146,255) corner=(10,13,26) error=""`), но это не zero-copy и fps у него не тот.
- **Проверено только на Moto G60s (Mali-G76 MC4)**; Tecno и другие устройства/GPU не тестировались. 120 fps — потолок дисплея Moto; разброс 106–123 fps; на двух канвасах — 90,8–119,6 fps.
- **Покрытие — наши тестовые страницы и сценарии (I1–I6), а не официальный WebGPU CTS/полная спецификация.** Сравнения с Chrome не было; о паритете с Chrome и полной поддержке WebGPU не заявляем.
- **CPU-copy fallback и A1** — отдельные legacy-пути; zero-copy-слой не является «полным WebGPU-стеком» и не заменяет D1/WebGL-рендер.

### Перф-пакет 0.4.9 и регрессии на 0.5

В 0.5.0 целиком вошёл выпуск 0.4.9 — только скорость и фиксы, без новых функций. Напомним главное (подробности — в заметках 0.4.9):

| Что | 0.4.8 | 0.4.9 / в 0.5.0 |
|---|---:|---:|
| style-bench total, Moto | 717–815 мс | **401,8–490,1 мс** (медиана 447; −35…−44%) |
| getComputedStyle | 126,7 мс | **~46–49 мс** (signed-фаза 46,8–55,6; лучший 46,9) |
| dom-bench total | 313–330 мс | **260–273 мс** (медиана 273; третий прогон 307) |
| `Object.freeze`+`seal` | 1668 мс | **100 мс** |
| `sort2` / `reverse` | 2273 / 415 мс | **971–1071 / 11 мс** |
| `sort1` | 4096 мс | **3521–3878 мс** (цель ≤2,8 с не взята) |
| `re.create` | 112–128 мс | **32–38 мс** |
| Built-in Objects | 30,8–33,0 с | **24,4–28,2 с** |
| Test262 | 53 530 / 579 / 2 / 0 | **53 530 / 579 / 2 / 0** |

**Регрессии на merged-кандидате 0.5 (`feat/0.5-merge-049 @ b9116dbc0a5`):** x500 — **104,1 / 100,3 / 105,2** (медиана 104,1); в контрольном A/B против signed 0.4.9 — merged **103,8** (mean 104,3) против 98,5 (mean 99,7), разброс ±5–8 fps перекрывает разницу; `WEBGL-FENCE` во всех 6 прогонах: `timeouts=0 fallbacks=0`, `gpu_waits=3360/3480`, `cpu_waits=0`. style-bench на merged: первый прогон после install — 755 мс (явный outlier: cssText 110,7, getComputedStyle 92,0), далее **467,0 / 424,8 / 450,0 / 448,7 / 457,6 / 445,1**, медиана валидных ~449,7 — в верхней половине исторической полосы 0.4.9 (402–490); чистого регресс-сигнала нет. dom-bench: **259,7 / 265,9**. Тесты merged: r33-style 51/51, r32-dom 48/48, r23-cssom 52/52, r30-freeze 60/60, r29-regexp 59/59, r22-sort 63/63, r27-remove 37/37, r19-array 133/133, splice 55/55, TA 57/46/66/17. **0 FATAL/SIGSEGV/ANR.**

**Test262 — GO для объединённого кандидата 0.5 (`b9116dbc0a5`):** полный tc39/test262 (54 111) на host-билде LibJS: **53 530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT**, process/metadata/harness/runner — 0; с JIT — **53 530 / 579 / 2 / 0**, идентично; **0 новых падений/таймаутов/крешей** против baseline 0.4.8, **0 пофайловых расхождений** против upstream `libjs-data` и ROUND33, **0** между JIT и non-JIT; 579 FAILED — тот же список штатных неподдержанных фич. Q1b/Q5a/Q5b, WebGPU IDL, RequestServer/LibWebView/Android — вне Test262 и в host-сборке не компилируются; их вердикт — браузерные/устройственные прогоны.

### up052: пять точечных исправлений из upstream 2026.52

В 0.5.0 вошли пять cherry-pick'ов (28 файлов, +771/−96), не полный merge 2026.52:

- **Сессионные cookies** (`9aeebc8d934`, #18666): при старте новой сессии session cookies сбрасываются — новая сессия не наследует старые session-cookie.
- **Адресные cookie-изменения** (`4a7db4703ff`, #19493): изменения cookie отправляются только документам, которые действительно могут их использовать.
- **JIT shape-declare** (`7f3b7a6053c`): первый realm-watch helper'а объявляет изменения shape для `REGEXP.test` и `array.splice` — меньше лишних инвалидаций JIT-кэшей; Test262 подтверждает отсутствие регрессий.
- **DOMTokenList → Rust** (`66d761ff0d4`): хуки `DOMTokenList` переведены на Rust-биндинги (хвост classList-работы Q5a).
- **Переиспользование HTTP-соединений** (`e49857d050f`, #18792/#19299): RequestServer делит соединения в пределах top-level site.

Взяты и их upstream-тесты (TestCookieJar, cookie-change-events, same-host-iframe-connections, `shared_connections.rs`), но отдельные host-тесты из этих коммитов **не запускались**: TestCookieJar/LibWebText security/RequestServer на устройстве не идут; Test262 merged покрывает JS-часть (включая JIT shape-declare), но не cookies/сеть. Не вошли: CSP-prefetch #19485 (в нашем дереве нет Rust-файла CSP), blob-origin #19496 (нет Hub-архитектуры), typed-array shape-declare `3765f5cd328` (нет нужного intrinsic), animation/idle callbacks → Rust (8 конфликтных файлов); Generational GC/idle collection — не трогали. Это точечный набор, а не полный перенос 2026.52.

### Что ещё проверяли

| Проверка | Результат |
|---|---|
| WebGPU I1 (API) | `typeof navigator.gpu = object`, `requestAdapter()` → `GPUAdapter`, `requestDevice()` → `GPUDevice`, `device.queue === queue` — ок |
| WebGPU I2 / I3 / I4 (регрессии) | треугольник, плоский куб, текстурированный куб с текстурой/depth/readback — ок; readback `MATCH=true` |
| WebGPU I5 (авто, 2 канваса, ошибки) | авто без флагов: 103,3–119,0 fps; 2 канваса: 90,8–119,6 fps; naga-диагностики/ошибки — ок |
| WebGPU I6 | `device.lost`/`destroy`, error scopes (7 сценариев), `mappedAtCreation`, `writeBuffer` offsets, blend/cull/topology/loadOp/storeOp — ок; 0 крашей; 118,6 fps за 40 с |
| WebGPU: CPU-copy fallback / A1 / обычная Limes | работают; normal — без слоя; 0 ошибок |
| `r33-style` / `r32-dom` / `r23-cssom` / `r30-freeze` / `r29-regexp` / `r22-sort` / `r27-remove` | **51/51, 48/48, 52/52, 60/60, 59/59, 63/63, 37/37** (merged 0.5) |
| `r19-array` / `splice` / TA | **133/133, 55/55, 57/46/66/17** (merged 0.5) |
| Test262 (JIT и non-JIT) | **53 530 / 579 / 2 / 0**, новых 0, 0 пофайловых расхождений |
| x500 + `WEBGL-FENCE` | merged: 104,1 / 100,3 / 105,2; A/B: 103,8 против 98,5 у 0.4.9; timeouts=0, fallbacks=0; 0 крашей |
| Память | I6: app PSS 141 523 → 148 072 кБ за 12→36 с; `:Compositor` после `device.destroy()` 211 243 кБ против 363 307 кБ до destroy (2 канваса, I5); 4750 кадров за 40,1 с |

### Чего в 0.5.0 нет

- **Полного WebGPU-стека нет** — см. «Честные ограничения WebGPU»: один union-слой до 8 канвасов, один color attachment, без MSAA/resolve, compute, storage-текстур/bindings, render bundles, query sets; `rgba8unorm`; `device.lost` только на destroy; нет `onuncapturederror`; `mapAsync(WRITE)` и спековые copy-сигнатуры не поддерживаются; нет WebGPU CTS.
- **Q4 callbacks / `find` / `findIndex` / `map` / `filter` не вошли** — запаркованы (runtime-специализация оказалась в 2–3 раза медленнее JS-builtin'ов; нужна волна builtin-intrinsics). `sort1 ≤2,8 с`, `getComputedStyle ≤35–40` и re-блок ≤1,5–1,8 с из целей 0.4.9 остаются не взятыми; F1-fast numeric не включался.
- **Не полный upstream 2026.52:** только 5 cherry-pick'ов (cookies/security, JIT shape-declare, DOMTokenList→Rust, connection reuse); CSP-prefetch, blob-origin, typed-array shape-declare, animation/idle→Rust, Generational GC — не вошли. Host-тесты из up052-коммитов отдельно не запускались.
- **Новых функций интерфейса, кроме WebGPU, нет:** меню, вкладки, настройки, Limes Bench — как в 0.4.9. WebGPU-настройки/переключателя в UI нет: авто-режим по умолчанию, `webgpu-layer-off.flag` — только файл-флаг для отключения.
- **Сравнения с Chrome нет**; о паритете с Chrome и полной поддержке WebGPU не заявляем.

## Ограничения

- **WebGPU-цифры — только Moto G60s (Mali-G76 MC4), 120 Гц.** Zero-copy 106–123 fps (120-кадровые окна, merged), 40 с — 118,6 fps (avg 8,43 мс, p95 11,07); 2 канваса — 90,8–119,6 fps; resize — 113,9 fps. На финальном signed 0.5.0: без записи — до 120 fps (i5-test, после прогрева 118–120; два канваса 95,5–105,6), с записью экрана — 52,9–79,3 fps (куб, первый прогон) и 62,4–91,9 fps (два канваса). Запись экрана и первый запуск снижают fps; 120 fps — потолок дисплея Moto. На других GPU/устройствах не проверялось. Покрытие — наши страницы I1–I6, не WebGPU CTS.
- **WebGPU-ограничения:** один union-слой до 8 канвасов, только авто-режим; промежутки между несоприкасающимися канвасами чёрные; перекрытия — по `canvas_id`; один color attachment; нет MSAA/resolve, compute, storage, render bundles, query sets, timestamps; формат только `rgba8unorm`; `mapAsync(WRITE)` и частичный `mappedAtCreation` не поддерживаются; `copyTextureToBuffer` — I4-сигнатура, `copyBufferToTexture` нет; `device.lost` только на `destroy()` (реальная потеря устройства не детектится, `GPUDeviceLostInfo` — plain-объект); ошибки вне scope не идут в `onuncapturederror`; scopes не вложенные стеки; OOM не провоцировался; синхронные mailbox-запросы требуют уже поднятого слоя; `device.destroy()` не убивает канвас-текстуры/слой; teardown VM при уходе со страницы не делается.
- **A1-слой и legacy-флаги остаются:** `webgpu-spike.flag` — CPU-copy fallback/A1-оверлей (не zero-copy), `webgpu-layer.flag`/`webgpu-layer-inline.flag` — debug-override, `webgpu-layer-off.flag` — opt-out. Авто-режим — основной путь.
- **Регрессии 0.5 — по merged-кандидату `b9116dbc0a5`:** x500 A/B 103,8 против 98,5 у 0.4.9 (разброс ±5–8 fps); style-bench merged — первый прогон 755 мс (outlier после install), далее 424,8–467,0, медиана ~450; dom 259,7 / 265,9; тесты зелёные, 0 крашей. Это не финальный коммит 0.5.0, а кандидат, на котором гонялись WebGPU/регрессии; финальная сборка — тот же код + bump и I6 (см. «Обновление» и отчёт сборки).
- **Test262:** GO — для кандидата `b9116dbc0a5` (54 111: 53 530 / 579 / 2 / 0; JIT = non-JIT; новых 0; расхождений 0). Test262 — только ECMAScript; WebGPU, Q1b/Q5a/Q5b, LibWebView/RequestServer/Android им не покрываются; host x86_64, не Android; 579 FAILED — штатные неподдержанные фичи, не регрессии. Host-тесты из up052 (TestCookieJar, security, shared_connections) не запускались.
- **Перф-пакет 0.4.9:** style-bench 401,8–490,1 (медиана 447) при базе 717–815; на одном билде разброс 402–490; `dom-bench` 260–273 в двух прогонах из трёх, третий 307 (медиана 273); `getComputedStyle` ~46–49 (signed-фаза 46,8–55,6; лучший 46,9; цель ≤35–40 не взята); `sort1` 3521–3878 (цель ≤2,8 с не взята); `re.create` −70%, но `exec`/`replace` в шуме и re-блок ≤1,5–1,8 с не взят. Сравнения с Chrome в этом раунде не было; о паритете с Chrome не заявляем.
- **Только Moto.** Tecno в этом раунде не трогали. **izzy-APK — по статусу сборки:** см. «Обновление»; если на устройстве не запускался — только `apksigner`/`aapt2`. PSS измерялся в I4/I6 (app PSS 141–148 МБ; `:Compositor` 211 МБ после destroy против 363 МБ до); длительного соака больше 40 с не было; утечки отдельно не исследовались.
- **Q4 callbacks/find/findIndex/map/filter** — запаркованы; A1-native find (0.4.9) и F1-fast numeric не вошли. Функциональные ограничения 0.4.5–0.4.9 остаются: Ozon antibot, нет Widevine/DRM, только подписанные Mozilla XPI, перевод требует GMS, PWA без push/background sync/WebAPK, TenVault read-only. Всё из 0.4.9 (включая Test262-фикс), 0.4.8, 0.4.7, 0.4.6 и 0.4.5 сохранено.
- **Неофициальная сборка.** Limes 0.5.0 — неофициальная сборка на движке Ladybird (BSD-2-Clause); не связана с Ladybird Browser Initiative; не официальный релиз Ladybird.

## Обновление

- **Standard APK:** `limes-0.5.0-arm64.apk` — 95 182 993 Б (90,8 МиБ), versionName `0.5.0`, versionCode **40**, SHA-256 `9ecfabe808e659312b6b2c77cefeacb55bfdfd658d03fe109c5fbbca12fe1222`. Встроенный апдейтер.
- **izzy-сборка:** `limes-0.5.0-izzy-arm64.apk` — 95 182 521 Б (90,8 МиБ), versionName `0.5.0-izzy`, versionCode **1036**, SHA-256 `c40964e6ccec85a59147c2c3e671345c978def00d07576148556c48c565f3305`; `IZZY_BUILD=true`, без встроенного апдейтера, обновления через F-Droid. **На устройстве izzy-APK не запускался** — только `apksigner verify` и `aapt2 dump badging`.
- Обе сборки — arm64, Android 11+ (minSdk 30, targetSdk 35), подписаны тем же сертификатом TenLux (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); пакет `tech.tenlux.ladybird` не меняется, поэтому 0.5.0 ставится поверх 0.4.9 (и 0.4.8) с сохранением данных.
- **Манифест обновлений:** `https://tenlux.tech/limes/latest.json` (канонический) и `https://tenlux.tech/ladybird/latest.json` (старый URL, продолжает работать) указывают на 0.5.0 (versionCode 40).
- **Что внутри:** релизные сборки 0.5.0 — JIT-сборка с продуктовыми дефолтами; новых пользовательских настроек и флагов нет: WebGPU-авто-режим и все оптимизации включены по умолчанию. Исходники: ветка `release/0.5.0`, коммит `810c09cadd98368f915e495584f5eb77b3be3465`. Сборка: standard `BUILD SUCCESSFUL` 6m 42s (402 с), izzy 1m 09s (70 с); JIT ON в обоих CMakeCache; 21 коммит от `release/0.4.9`, 99 файлов, +5935/−106; родитель — `feat/0.5-merge-049 @ 626e8053f60` (WebGPU I5+I6 поверх merge `b9116dbc0a5`).
- **Ссылки:** сайт — [tenlux.tech/limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); страница релиза — [tenlux.tech/limes/release-0.5.0](https://tenlux.tech/limes/release-0.5.0/); GitHub — [release v0.5.0](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.0); публичные бенч-страницы — [Limes Bench](https://tenlux.tech/limes/lab/); changelog — [changelog.json](https://tenlux.tech/limes/changelog.json).
- **Спасибо** всем, кто тестировал ночные сборки, гонял WebGPU-страницы и присылал отчёты: 0.5.0 — результат многих прогонов на реальном устройстве. WebGPU в Limes продолжает развиваться; ограничения выше — честная карта того, что уже работает, а что — в 0.5.x.
- **Неофициальная сборка:** Limes 0.5.0 — неофициальная сборка на движке Ladybird (BSD-2-Clause); не связана с Ladybird Browser Initiative.

## Контрольные суммы
- `limes-0.5.0-arm64.apk` — 95 182 993 Б, versionCode 40, versionName 0.5.0, SHA-256 `9ecfabe808e659312b6b2c77cefeacb55bfdfd658d03fe109c5fbbca12fe1222`.
- `limes-0.5.0-izzy-arm64.apk` — 95 182 521 Б, versionCode 1036, versionName 0.5.0-izzy, SHA-256 `c40964e6ccec85a59147c2c3e671345c978def00d07576148556c48c565f3305`.
