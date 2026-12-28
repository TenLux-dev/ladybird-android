# E-HYBRID — CPU-текст тайл vs GPU-тайл на G57 (Tecno) и Moto (G76) — GO

**Исполнитель:** webgpu-msaa-dev · **Дата:** 2026-12-27 20:00–20:20 VLAT · **Основание:** `DIRTY-RASTER-PLAN.md` §3A.4 (E-hybrid: минимальный go/no-go для гибрида «CPU рисует текст / GPU композитит»).
**Ветка:** `feat/hybrid-bench` @`6207bbfb712` (от `feat/vc53-i32-q1`, отдельная; в `lb-msaa` не осталась — репо возвращено в `feat/057-candidate` clean). **APK:** `release-057/Limes-057-hybrid-bench.apk` sha `6a93eac397d324b24cc23f65b6cea9d635820924ffd67679702874f17d0662cf` (95 607 683 Б; лог `build-hybrid-bench.log`). Флаг `hybrid-bench.flag` (в `files/`): бенч один раз выполняется в `CompositorState::begin_painting` (первая отрисовка) в процессе `:Compositor`, логи `HYBRID-BENCH:` в logcat; raw RGBA дампы → `files/hybrid-bench-*.rgba`.

## Что мерилось (микробенч, тот же Skia/шрифты)
- Контент: текстовый тайл — 8–10 строк RU/EN текста tenlux (Roboto 19px, subpixel, AA; `kSubpixelAntiAlias` для LCD-варианта) + тонкие разделители; фон #111, текст #eee. Тайлы **512×256** и **256×256**, RGBA8888 premul.
- **CPU**: `SkSurfaces::Raster(info)` (Skia CPU), `drawTextBlob`, 5 прогревов (glyph cache), n=60, 1 поток; отдельно LCD-AA (n=40).
- **GPU**: `SkSurfaces::RenderTarget(GrDirectContext, …)` (Skia Ganesh→Vulkan, тот же контекст, что у композитора), `drawTextBlob`, затем `flushAndSubmit(GrSyncCpu::kYes)` — замер `draw+flush+wait` (n=30) и отдельно `flush+wait`.
- **Upload**: raster-снимок (SkImage) → `SkImages::TextureFromImage(ctx, img, kNo, kYes)` — first/second; плюс `drawImage(raster image)` в GPU-канвас + flush kYes — first/second (неявный upload); плюс drawImage уже готовой текстуры.
- **Потоки**: 2 и 4 `std::thread`, у каждого своя CPU-поверхность, 3 прогрева, 25 тайлов; wall/throughput/avg/max.
- **Качество**: CPU-AA / CPU-LCD / GPU рендеры → raw RGBA dump → pixel-diff (и PNG для глаз: `ehybrid-{tecno,moto}-cpu-vs-gpu.png`).

## Результаты — TECNO (Mali-G57), мкс (если не указано)
| метрика | 512×256 | 256×256 |
|---|---|---|
| **CPU текст AA** p50 / p95 / mean | **217 / 579 / 269** | **149 / 283 / 163** |
| CPU текст LCD-AA p50 / p95 / mean | 212 / 442 / 233 | 148 / 330 / 162 |
| **GPU тайл** draw+flush+wait kYes p50 / p95 / mean | **1252 / 7633 / 2423** | **691 / 1054 / 862** |
| GPU только flush+wait p50 | 1017 | 515 |
| upload `TextureFromImage` first / second | 1218 / 454 | 159 / 687 |
| `drawImage(raster)`+flush kYes first / second | 1940 / 868 | 857 / 729 |
| `drawImage(texture)`+flush kYes | 15945 (выброс первого вызова; далее ~0.4–0.9 мс) | 607 |
| CPU ×2 потока: wall / tiles/s / avg / max | 15427 мкс / **3241/s** / 499 / 5690 | 10583 / **4725/s** / 323 / 5015 |
| CPU ×4 потока: wall / tiles/s / avg / max | 35610 / **2808/s** / 816 / 9318 | 20013 / **4997/s** / 471 / 13673 |
| diff CPU-AA vs GPU | mean_abs **0.06** канала, max 2, >16: 0% | так же |
| diff CPU-LCD vs GPU | mean_abs 0.06, max 2 | так же |

## Результаты — MOTO (Mali-G76), контроль
| метрика | 512×256 | 256×256 |
|---|---|---|
| CPU AA p50 / p95 / mean | 249 / 394 / 264 | 166 / 215 / 174 |
| CPU LCD p50 / p95 | 241 / 312 | 166 / 213 |
| GPU draw+flush+wait p50 / p95 / mean | 621 / 1475 / 705 (flush+wait 429) | 642 / 1753 / 875 (438) |
| upload first / second | 908 / 414 | 147 / 476 |
| drawImage(raster) first / second | 1002 / 418 | 541 / 432 |
| CPU ×2 / ×4 потока, tiles/s | 3351 / 3357 | 4802 / 4726 |
| diff CPU-AA vs GPU | mean_abs 0.06, max 2 | так же |

## Выводы
1. **CPU-текст тайл быстрее GPU-тайла в 5–6× на G57:** 512×256: 0.22 мс (CPU) vs 1.25 мс (GPU); 256×256: 0.15 мс vs 0.69 мс. Абсолют: **≤0.22 мс p50 на тайл** — сильно ниже цели «≤1 мс».
2. **Качество идентично:** CPU-AA == GPU == CPU-LCD (pixel-diff mean 0.06 канала, max 2/255, >16 — 0%). Текст без «жирности»/каймы; скрин `ehybrid-tecno-cpu-vs-gpu.png` (верх CPU, низ GPU) — на глаз неотличимо. LCD-режим на CPU не даёт иной картинки (тот же результат) — можно использовать обычный AA.
3. **Upload — главная цена:** `TextureFromImage` 0.45–0.69 мс (повтор) / 1.2 мс (первый) на 512×256; `drawImage(raster)` ~0.87/0.73 мс повтор, 1.9/0.86 первый. Т.е. **разовый upload ≈ 0.5–0.9 мс** — выходит за цель «≤0.3 мс» (и сопоставим с GPU-тайлом 1.25 мс). Вывод: upload нужно делать **один раз на тайл** (кэш) и/или ускорять (staging→VkImage / AHB_CPU_WRITE / пул), иначе выигрыш тает. Для **переиспользуемых** тайлов (кэш): raster 0.22 + upload 0.5–0.9 один раз, далее — только draw текстуры (~0.4–0.9 мс вкл. flush, выброс первого вызова 10–16 мс — прогрев шейдера/драйвера).
4. **Потоки:** на Tecno масштабирование отрицательное: 2 потока 3241 тайлов/с, 4 — 2808/с против «идеальных» ~4600/s одного (p50 0.217 мс) — big.LITTLE/частоты/контеншн glyph cache; суммарно всё равно **2.8–5.0 тыс. тайлов/с** (wall 0.3–0.36 мс/тайл при 2–4 потоках) → **10–14 текстовых тайлов за 16.7-мс кадр** реально; для H2 нужны affinity к big-ядрам и, возможно, отключаемый/потокобезопасный glyph-путь. На Moto 2 потока ~3.35k/s, 4 — 3.36k/s (тоже без масштабирования — вероятно общий Skia glyph cache lock).
5. **GPU-тайл 1.25 мс (512×256)** хорошо согласуется с оценкой полного кадра 30 мс (~30 тайлов × 1.25 ≈ 37 мс): если 30–50% площади текстовые тайлы → перенос их на CPU снимает 10–15 мс с GPU; оставшиеся (картинки/фон/сложное) GPU-тайлы ~0.7–1.3 мс каждый.

## Go / No-go (по §3A.4)
- CPU-растр текстового тайла ≤~1 мс p50: **✔ 0.15–0.22 мс** (в 5–6× лучше GPU-тайла).
- upload ≤0.3 мс: **✘ 0.45–0.9 мс повтор / 1.2 мс первый** — пограничный; амортизируется кэшем тайлов (реюз) и/или ускорением upload (staging→VkImage/AHB_CPU_WRITE); на «каждый кадр новый тайл» выигрыш меньше (CPU+upload 0.7–1.1 мс ≈ GPU 1.25 мс — на грани).
- 2–4 потока ≥2–3 тайла/16.7 мс: **✔ 2.8–5.0 тыс. тайлов/с** (но без суперлинейности; нужна affinity/2 воркера).
- Качество: **✔ идентично** (max diff 2/255).
- **Вердикт: GO для гибрида** — H1 (классификатор + CPU-растр текстовых тайлов через тот же SkiaPainter, `tiles-cpu-text.flag` OFF) имеет смысл; H2 (worker-safe реплей + пул) — оправдан; H3 (кэш/сборка). Критичные задачи до приёмки: (a) ускоренный upload ≤0.3–0.5 мс (staging→VkImage в очереди композитора; опционально AHB_CPU_WRITE; замер в контексте реального композитора), (b) аффинити воркеров к big-ядрам / 2 потока, (c) замер реального CPU-тайла через SkiaPainter-реплей (наш микробенч — чистый Skia draw, без обвязки replay/tile bookkeeping — заложить +10–30%).
- Ориентир по срокам: H1–H3 **4–7 дней** (план §3A.3) — с учётом E-hybrid go.
- 120 fps не обещаем (как и договорились); цель — снять GPU-стоимость текстовой части и поднять fps/запас на 60+.

## Состояние/артефакты
- Tecno: восстановлена 20:04:29 — vc53-i32-q1 std, HaGeZi probe ok, флаг только `gpu-compositor-active`, timeout 60000/stayon 0, accel 1/user 0, unlocked. Moto: восстановлен — 0.5.5 vc45 ya.ru (owner), флаг только gpu-compositor-active, timeout 600000, unlocked. `lb-msaa` → `feat/057-candidate` clean (q4-jit-dev использует под сборку E2).
- Артефакты в `release-058/`: `ehybrid-tecno-cpu-vs-gpu.png`, `ehybrid-moto-cpu-vs-gpu.png`, `ehybrid-{tecno,moto}-{cpu-aa,cpu-lcd,gpu}-512.png`, `ehybrid-*-256.png`, raw `*hybrid-bench-*.rgba` (Tecno & Moto), `ehybrid_convert.py`; лог сборки `build-hybrid-bench.log`. Патч бенча — `hybrid_bench_patch.py`; ветка `feat/hybrid-bench` @`6207bbfb712`.
- Оговорки: `drawImage(texture)` первый вызов дал выброс 10–16 мс (прогрев пайплайна/шейдера — в реальном использовании один раз на процесс); GPU-замер — «один тайл + flush kYes» (без оверлея реального пайплайна); CPU-замер — чистый Skia draw (без replay/tile bookkeeping).


---
**Правило (lead, 21:50, от владельца):** Moto — тестовый телефон, на 0.5.5 между тестами **НЕ откатываем**: держим актуальный тестовый APK (vc53/последняя ветка) постоянно; owner-state 0.5.5 vc45 возвращать только на Tecno. После теста Moto: последний рабочий тестовый APK + флаги чистые. (На момент записи: Moto — `Limes-057-vc53-shiftopt.apk` vc49/0.5.7, 21:51:12, флаг только gpu-compositor-active.)
