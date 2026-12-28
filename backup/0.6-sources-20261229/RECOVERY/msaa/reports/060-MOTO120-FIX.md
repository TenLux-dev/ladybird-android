# 060-MOTO120-FIX — Moto G60s 120 Гц: 0-code гейт, тест-сборка (P-A + диагностика), фикс-прогоны

**Дата:** 29.12.2026 03:00–04:10 VLAT · параллельная задача (lead; без task-id — доска переполнена) · **Moto G60s** (Mali-G76 MC4, 1080×2460, 120 Гц) · **0.5.10 vc58** база (`ddf598ef20b6`) · Tecno не трогала.
**Ветка:** `feat/060-moto120` от `ddf598ef20b6` (0.5.10), **коммит `4fc03633f5da`** (не мержена; в 0.5.10 не идёт).
**Тест-APK:** `Limes-060-moto120.apk` — **95 680 431 Б**, sha256 **`fd042d24b73ed79e399fe7c97dde9291eba97f2b947ecdefa6c7dcc2cddebe19`**, `0.5.10-m120` vc58 (JIT ON). Сборка p430 (`p430-build-moto120.sh`, `build-060-moto120.log`, 03:15:02–03:17:05 = 123 с).
**Стенд:** локальная wiki-copy (`release-058/wiki-copy`, сервер `m120_wiki_server.js` на 127.0.0.1:8137 + `adb reverse tcp:8137`), URL `http://127.0.0.1:8137/en.wikipedia.org/wiki/The_X-Files.html`; гарнесс `qa-055/m120r.py` (6 флингов `540 1900→700 160`, пауза 0.75 с; screenrecord 10 с 12 Мбит/с; pre-скрин; pull mp4/diag/logcat); разбор `m120_frames.py` (ffmpeg fps=6 → `-all.png`/`-sus.png` + статистика; визуальная оценка по montage). Патч: `060_moto120_patch.py`.

## 0. TL;DR
- **0-code (0.5.10, 6 флингов × ~5 конфигов):** порча воспроизводится (baseline, кадры 4–19). **Не лечат:** `swapchain-images.flag=8` (echo: requested=8 actual=8 — было 5), `gpu-sync.flag` (ожидание GPU перед present: gpuWait p50 5.7–5.9 мс), `no-wait-semaphore.flag`, `adaptive-cadence.flag=3` (пропуск каждого 2-го vsync: skipped=120) / `=8` (порог 8 мс не срабатывает: frame cost ~3.7 мс). ⇒ **гипотеза «swapchain/AHB гонка (acquire без releaseFence, мало images, present до GPU)» ослаблена: при ожидании GPU до present и 8 images порча остаётся** → вероятнее **SkiaPainter/растеризация** (отложенные cached-блиты: P-A) или иная ошибка реплея, зависящая от времени кадра.
- **Тест-сборка `Limes-060-moto120.apk` (`0.5.10-m120`):** за флагом **`moto120-test.flag`** — **P-A**: `flush_batched_blits()` перед `fill_path`, `stroke_path`, `draw_composited_context` (3 места: отложенные cached-блиты могли рисоваться после прямых draw-команд → неверный z-order/блоки); **диагностика**: `MOTO120-BLITS: paintings=… queued=… flushed=… dropped=… flush_calls=…` (при `gpu-diag.flag`, каждые 60 paintings), `SWAPCHAIN-DIAG(acquire): n=… wait p50/p95/max; images=… reuseDist p50/min reuseGap p50/min` (каждые 120 acquire), warn при `vkCreateSemaphore != VK_SUCCESS`; `req`-лог.
- **Результаты фикс-прогонов / диагноз:** **фикс НЕ найден; порча остаётся при всех проверенных конфигах.** Но тест-сборка дала ключевые измерения: **`MOTO120-BLITS: paintings≈2820 queued=0 flushed=0 dropped=0 flush_calls=0`** → **батчевые cached-блиты (P-A, Gemini M-A1) на этой странице вообще не используются** (P-A = no-op; порча не в них); **`SWAPCHAIN-DIAG(acquire): wait p50 0.4–1.9 мс (p95 0.7–3.6, max ≤12 мс); images=5; reuseDist p50=5 min=5; reuseGap p50≈41.7 мс min≈36–40 мс`** → один и тот же image переиспользуется ровно через 5 acquire / ~41 мс (≈5 кадров 120 Гц), что **в 7 раз больше времени GPU (~5.7 мс)** → **гонки переиспользования AHB/swapchain нет** (подтверждено и 8 images, и gpu-sync, и no-wait, и acquire-wait ≪ кадра). **Вердикт: 120 Гц на Moto G60s остаётся known issue → рабочее решение 60 Гц.** Следующий шаг (если продолжать): инструментировать **tile / envelope-damage / EN-REPAINT** путь (`TILE-NEW` 1818 / `TILE-REUSE` 5900 / `EN-DAM` 2300 / `EN-REPAINT` 1475 за 10 с) или флагом «полный репейнт тайла / без partial damage» проверить, не в нём ли порча (1 тест-сборка ~1–1.5 ч).

## 1. 0-code гейт (0.5.10 release vc58, Moto)
| конфиг (флаги) | эхо / метрики | порча (montage) |
|---|---|---|
| **baseline** (`gpu-compositor-active`, `gpu-diag`) | `SWAPCHAIN: caps min=2 max=64 requested=2 actual=5 mode=2`; corrupt с кадра ~4 | **ПОРЧА** (`m120-sp-base-sus.png`): чёрные/серые блоки, полосы, битые глифы, пропуски строк |
| `swapchain-images.flag=8` | `SWAPCHAIN: caps … requested=8 actual=8 … imagesFlag=1 value=8`; `SWAPCHAIN: готов … images=8` | **ПОРЧА** (`m120-sp-img8-sus.png`) → не «мало images» |
| `gpu-sync.flag` | `SWAPCHAIN-DIAG: gpu-sync=on (GrSyncCpu::kYes)`; `FRAME-COST(gpu-sync): gpuWait p50=5.73–5.87 мс, p95=8.8–10.0 мс` | **ПОРЧА** (`m120-sp-gpusync-sus.png`) → не «present до завершения GPU» |
| `no-wait-semaphore.flag` | `SWAPCHAIN-DIAG: no-wait-semaphore=on` | **ПОРЧА** (`m120-sp-nowait-sus.png`) |
| `adaptive-cadence.flag=3` | `ADAPTIVE-CADENCE: skipped=120 (lastFrame=3689мкс threshold=3000мкс)` → каждый 2-й vsync пропущен | **ПОРЧА** (`m120-sp-adc3-sus.png`; в mp4 ближе к концу попали кадры Settings — вероятно, кто-то открыл настройки на Moto в этот момент; кадры скролла 13–42 с порчей) |
| `adaptive-cadence.flag=8` | skip=0 (lastFrame ~3.7 мс < 8 мс порога) | порча как baseline |
- FATAL/ANR = 0 во всех прогонах; screenrecord-плёнки `dirty-moto-regress/moto120/m120-sp-*.mp4`, логкаты `-logcat.txt`.
- **Интерпретация (гипотеза):** sync/images/cadence не при чём → искать в Skia-растре: (1) отложенные `m_batched_blit_origins` (drawAtlas) и прямые draw-команды без flush (P-A); (2) `flush_batched_blits` при `!image` (evicted) молча теряет origins (M-A2: `dropped`-счётчик в тест-сборке); (3) glyph/atlas и прочее. Тест-сборка даёт P-A под флагом + счётчики.

## 2. Тест-сборка (diff `ddf598ef20b6..4fc03633f5da`, 2 файла, +93/−2)
### `SkiaPainter.cpp` (+44)
- `moto120_test_enabled()` (флаг `moto120-test.flag`) → **P-A**: в начале `fill_path`, `stroke_path`, `draw_composited_context` — `flush_batched_blits()` (если флаг ON). (Раньше эти прямые draw-команды могли выполниться, пока в очереди висят cached-блиты; flush в `queue_or_draw_cached_blit` случается только при смене key/size, нетрансляционной матрице или в спец. функциях.)
- `moto120_diag_enabled()` (`gpu-diag.flag`) → счётчики `s_m120_blit_queued / _flushed / _dropped / _flush_calls`; лог `MOTO120-BLITS: …` каждые 60 paintings (в `~SkiaPainter`).
  - `queued` — сколько origins поставлено в очередь; `flushed` — сколько отрисовано; **`dropped`** — origins, потерянные в `flush_batched_blits` из-за `!image` (eviction/отсутствие кэша); `flush_calls` — число сбросов.
### `AndroidHardwareBufferSurface.cpp` (+51)
- `Swapchain::acquire_next_image()`: замер времени `vkAcquireNextImageKHR` (сколько ждём свободный image); **reuse distance** (сколько acquire прошло с прошлого использования этого image) и **reuseGap** (мкс с прошлого acquire того же image); каждые 120 acquire — `SWAPCHAIN-DIAG(acquire): n=… wait p50/p95/max … images=… reuseDist p50/min … reuseGap p50/min`.
- `vkCreateSemaphore` fail → `warnln("SWAPCHAIN-DIAG: vkCreateSemaphore НЕ УДАЛСЯ …")` (P-B).
- Сборка: первый заход упал на `MonotonicTime::to_microseconds()` → исправлено на `nanoseconds()/1000` (`4fc03633f5da`), пересборка 123 с.

## 3. Фикс-прогоны (Moto, `Limes-060-moto120.apk`, `0.5.10-m120` vc58; pm clear; local wiki-copy; 6 флингов)
| прогон (флаги) | диагностика (logcat) | порча (montage) |
|---|---|---|
| **sp2-base** (gpu-compositor-active + gpu-diag; без moto120-test) | `SWAPCHAIN-DIAG(acquire)` каждые 120: **wait p50 406–1893 мкс, p95 680–3657 (max 0.9–11.7 мс)**; **images=5; reuseDist p50=5, min=5; reuseGap p50 41.6–41.7 мс, min 36.2–40.7 мс**; `MOTO120-BLITS: paintings=2820 queued=0 flushed=0 dropped=0 flush_calls=0` | **ПОРЧА** (`m120-sp2-base-sus.png`) — как у 0.5.10 |
| **sp2-fix1** (+ `moto120-test.flag` → P-A 3 flush-точки) | `MOTO120-BLITS: paintings=2820… queued=0 flushed=0 dropped=0 flush_calls=0` → **P-A-путь не задействован** (блитов в очереди нет) → поведение идентично baseline | **ПОРЧА** (P-A = no-op) |
| **sp2-dq** (+ `dirty-quad.flag` — partial damage quad-путь) | — | **ПОРЧА** (`m120-sp2-dq-sus.png`) |
| **sp2-vs** (+ `vsync-choreographer-off.flag` — альтернативный vsync-планировщик) | — | **ПОРЧА** (`m120-sp2-vs-sus.png`; в конце записи — home screen: посторонняя активность на Moto) |
- FATAL/ANR = 0 во всех прогонах.
- **Измерения (главное):**
  - **AHB/swapchain-гонки нет:** acquire ждёт в среднем 0.4–1.9 мс (свободный image почти всегда есть), 8 images не помогают; один и тот же image переиспользуется через **5 acquire / ~41 мс** (min 36 мс) — это ~5 кадров по 8.3 мс и в ~7 раз больше времени GPU (~5.7 мс по gpu-sync). Т.е. «SF ещё читает/не отпустил image» не подтверждается; `gpu-sync` (ожидание GPU до present) и `no-wait-semaphore` тоже не лечат.
  - **Батчевые cached-блиты не используются:** `queued=0` за ~2820 paintings → гипотеза P-A (Gemini M-A1) к этой странице не применима; «dropped» origins тоже 0 (M-A2 eviction в этом пути не участвует).
  - **Не лечит и троттлинг/планировщик:** `adaptive-cadence=3` (skipped=120), `vsync-choreographer-off`.
  - **Где искать дальше:** `diag.log` baseline показывает активный **tile / envelope-damage / repaint** путь: `TILE-NEW` 1818, `TILE-REUSE` 5900, `EN-DAM` 2300, `EN-REPAINT` 1475, `QUADPLAN-EXIT reason=no-plan` 166, `SCROLL-KEPT` ~929, `PFRAME` 107 (за ~10 с). Порча (серые/чёрные блоки, «сдвинутые» фрагменты строк, пропуски) согласуется с ошибкой partial-damage/repaint тайла при 120 Гц (вдвое больше кадров/repaint'ов при том же времени), а не с синхронизацией буферов. **Следующая тест-сборка:** счётчики/дампы `EN-DAM`/`EN-REPAINT` (какие rect'ы, partial vs full, совпадает ли `frame_damage` с реально изменившимся) и/или флаг «полный репейнт тайла / без partial damage» (проверить, исчезнет ли порча; цена — скорость).

## 4. Вывод и рекомендации
- **Фикс не найден за отведённое окно (1 тест-сборка + 0-code). 120 Гц на Moto G60s — known issue; рабочее решение — 60 Гц** (на 60 Гц порчи нет: MOTO120-MATRIX-059/FOLLOWUP; TECNO-60HZ-AB).
- **Что дало расследование (новые факты, сужают поиск):**
  1. **Не swapchain/AHB-гонка:** acquire-wait мал (p50 0.4–1.9 мс), reuseDist строго 5, reuseGap ~41 мс ≫ gpuWait ~5.7 мс; 8 images, gpu-sync до present, no-wait — без эффекта.
  2. **Не batched cached-блиты:** `queued=0` (2820 paintings) → P-A-патч (3 flush-точки) — no-op; тест-сборка с ним ведёт себя как baseline.
  3. **Не каденция/vsync-планировщик:** adaptive-cadence (skip=120), vsync-choreographer-off — без эффекта; `dirty-quad.flag` — без эффекта.
  4. **Основной подозреваемый теперь — tile / EN-DAM / EN-REPAINT (partial damage + repaint тайлов) / glyph-raster**, зависящий от времени кадра (120 Гц = вдвое больше repaint-циклов; на текстовой странице тоже). Ранее исключённые на старых сборках tile-флаги (`tile-full-damage`/`tile-straight-all`/`no-content-cache`) в 0.5.10-коде отсутствуют — проверить их эффект на 0.5.10 нельзя; нужна новая тест-сборка.
- **Рекомендация:** в 0.6 оставить known issue + обход 60 Гц (в Release Notes); если продолжать — следующая тест-сборка: (а) флаг «полный репейнт тайла / отключить envelope partial damage» (дискриминатор: если порча исчезнет — причина в partial-damage/repaint; цена — скорость, замер x500/13 стр); (б) дампы EN-DAM/EN-REPAINT (rect'ы, partial/full, расхождение `frame_damage` с изменившимся) + счётчики TILE-NEW/REUSE; (в) при желании — `sticky`/`scroll-shift` (сейчас default off) как контроль. Оценка: 1–1.5 ч на сборку + 20–30 мин прогонов.
- **Что можно взять в код из этой работы:** P-A-флаш-точки (3 места) — безвредны, но на этой странице не срабатывают (queued=0); диагностические логи `SWAPCHAIN-DIAG(acquire)`/`MOTO120-BLITS` — полезны для будущих замеров (можно оставить под `gpu-diag.flag`). Ветку `feat/060-moto120` **не мержить** как «фикс» (фикса нет) — только как тест-инструмент/заготовку.

## 5. Оговорки
- Визуальная оценка — по montage `m120_frames.py` (`-sus.png`, 24 кадра вокруг аномальных) + при необходимости полные кадры; «0 артефактов» = отсутствие блоков/полос/битых глифов в просмотренных кадрах.
- `adaptive-cadence.flag=3` пропускает vsync-тики, но рендер/презент кадров может идти своим путём (см. `skipped=120`) — трактовать как «грубый троттлинг не помог», не как доказательство «60 Гц чисто» (60 Гц чисто по MOTO120-MATRIX-059/FOLLOWUP).
- Wiki-copy локальная (сервер 8137 на PC, `m120_wiki_server.js`); на момент прогонов в `m120-sp-adc3.mp4` попали кадры Settings (посторонняя активность на устройстве).
- `Limes-060-moto120.apk` — тест-сборка от 0.5.10 (не bundle): в 0.5.10 не мержить.

## 6. Артефакты и состояние
`release-058`: `Limes-060-moto120.apk`, `060-MOTO120-FIX.md`, `060_moto120_patch.py`, `p430-build-moto120.sh`, `build-060-moto120.log`, `m120_wiki_server.js`, `dirty-moto-regress/moto120/m120-sp-*` (mp4, pre.png, logcat, diag) и `m120-sp2-{base,fix1,dq,vs}` (mp4/logcat), `m120-sp-*-all.png`/`-sus.png`, `m120-sp2-*-sus.png`; скрипты `qa-055/m120r.py`, `m120_frames.py`.
**Состояние:** ветка `feat/060-moto120` @`4fc03633f5da` (от `ddf598ef20b6`; не мержена, в 0.5.10 не идёт); lb-msaa — `4fc03633f5da` (после сборки; можно вернуть на feat/057-candidate); **Moto**: установлен `Limes-060-moto120.apk` (`0.5.10-m120`, vc58; по коду = 0.5.10 + P-A/диагностика), data после `pm clear`, флаги — только `gpu-compositor-active.flag`, unlocked, настройки 120/120/60, font_scale 1.0, accel 1, user_rotation 0; reverse 8137 снят, сервер 8137 остановлен; передан q4-qa на bundle-регрессию.
