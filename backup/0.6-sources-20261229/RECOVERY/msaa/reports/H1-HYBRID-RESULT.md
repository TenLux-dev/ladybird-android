# H1-HYBRID-RESULT — H1-minimal (CPU-текст) в дефолтном quad-plan пути: что вышло и почему это не рычаг для 30 мс

**Дата:** 27.12.2026, 20:50–21:05 VLAT (ночная смена) · **Исполнитель:** q4-jit-dev · **Ветка:** `feat/hybrid-h1` в `/root/lb-hybrid-h1` (от `feat/vc53-i32-q1` @`737ae94214e`) · **Коммит:** `486e24e419a` · **APK:** `release-058/Limes-057-h1-cputext.apk` (95 600 879 Б, sha256 `d5e830c679e9e056daad1789f23b14a0ae46cc0adf324800f1e7ab43691b2e9e`, vc53/0.5.7, JIT ON) · **Флаг:** `tiles-cpu-text.flag` (default OFF; на Moto OFF).
**Устройство:** только **Moto G60s** (смоук/корректность/счётчики); **Tecno не трогал** (у владельца). Moto возвращена owner 0.5.5 vc45 ya.ru (21:00:01, флаг только `gpu-compositor-active`, unlocked, timeout 60000). **Новое правило владельца (с 21:50): Moto — тестовый телефон, на 0.5.5 между тестами не откатываем; держим актуальный тестовый APK, флаги чистые — см. `MOTO-TEST-RULE.md`.**

---

## 0. TL;DR (честный вывод)

- **Сделано (H1-minimal, дефолтный путь):** `SkiaPainter::draw_cached_glyph_run` под `tiles-cpu-text.flag`: на промахе content-cache glyph-run quad растрируется на **CPU** `PaintingSurface` (тот же `play_command_bytes(DrawGlyphRun)`, тот же clear+translate) → snapshot → **`SkImages::TextureFromImage`** → GPU-текстура в content-cache; при любой ошибке CPU/upload — fallthrough на старый GPU-путь. Счётчики: `HYBRID-CPU: glyph_run calls/hits/misses/cpu_ok/cpu_fail/upload_fail/cpu_raster_us_avg/upload_us_avg/avg_px/bytes` (logcat, раз в 60 вызовов) + `HYBRID-CPU: glyph_run miss …` + `HYBRID-CPU: quads text/gpu/rejected` (diag.log). 0 крашей; OFF/ON картинка **идентична** (diff только часы статус-бара).
- **Главный результат — отрицательный для 30 мс:** в дефолтном quad-plan пути текст уже **content-cached**: на Moto за прогон (загрузка+драг+2 флинга) **`glyph_run calls=4080, hits=3958, misses=122` → 97.0% hits** (ON: 4320/4440 hits = 97.3%, 120 миссов, все обработаны CPU-путём, 0 fallback'ов). Т.е. **97% текстовых квадов — это блиты уже готовых текстур**, а не растеризация. `QUADPLAN-SPLIT glyph_us` на Tecno в steady-state = **20–27 µs/кадр** (хиты), 13.9 мс — только первый кадр скролла (n=1).
- **Значит:** 36.5 мс/кадр на G57 (Tecno, base) — это **pixel-bound GPU-блиты/филы/replay** (E2 band-clip 36.5→7.9–10.3 мс это доказал: клип площади режет стоимость почти линейно), а **не растеризация текста**. CPU-текст в quad-plan content-cache может снять только **miss-кадры** (3% вызовов; первый кадр 69 миссов, на скролле ~3–23 новых glyph-run/кадр), причём для мелких glyph-run images (avg **29k px**) CPU-растр **0.77 мс** + upload **0.45 мс** ≈ **1.22 мс/шт на Moto** — на мелких ранах это вряд ли быстрее GPU-растра (E-hybrid выигрыш 5–6× был для тайлов 512×256 = 131k px).
- **Рекомендация:** H1-minimal в дефолтном quad-plan пути — **no-go как рычаг 60 fps** (оставить как есть/не включать; флаг OFF). Главные рычаги по-прежнему: **rv2off (G57-гейт: 9.6–10.5 мс / 48–69 fps), band-clip E2 (7.9–10.3 / 56–72), rv2off+band-clip (7.1 / 57–90)**, dirty/tiles/scale. **H1 в tile-пути** (`LayerTiles::raster_layer`, тайлы 512×256, классификатор по quad-plan) имеет смысл только для **rv2off/fallback** пути (там тайлы реально растеризуются каждый кадр; E-hybrid 0.15–0.22 мс CPU vs 0.69–1.25 мс GPU) — **не реализован**, план/оценка в §5.
- **Важное уточнение по архитектуре (почему не `LayerTiles::raster_layer`):** при `renderer-v2` ON (дефолт) страница рисуется `draw_quad_plan`: accepted-квады (в т.ч. glyph-run) → `SkiaPainter::draw_cached_*` (content-cache), rejected-раны (`fill-rounded-ring` 18–22 + `paint-scrollbar` 1) → replay. `LayerTiles::raster_layer` (tile-путь) исполняется **только** если quad-plan вернул None/пусто (`renderer-v2-off.flag` или fallback-страницы). Поэтому H1-minimal по согласованию с lead сделан в **дефолтном** пути (content-cache glyph-run), а не в tile-пути.

---

## 1. Что сделано (код, 486e24e419a)

`Services/Compositor/SkiaPainter.cpp` (+~85 строк), `Services/Compositor/Rust/src/presenting/layers.rs` (+10, только diag):

1. `hybrid_cpu_text_enabled()` — `FileSystem::exists(".../files/tiles-cpu-text.flag")` (static, читается один раз на процесс; как `perf-stats.flag`).
2. `HybridCpuGlyphRunStats` (calls/hits/misses/cpu_ok/cpu_fail/upload_fail/cpu_raster_ns/upload_ns/bytes/size_px) + `log_hybrid_cpu_glyph_stats_if_due()` (раз в 60 вызовов → `warnln("HYBRID-CPU: glyph_run …")`).
3. `draw_cached_glyph_run(key, payload, len)`:
   - hit → `stats.hits++`, как раньше (`draw_cached_content_image`).
   - miss → `stats.misses++`; если флаг ON и есть `m_resources.skia_backend_context`:
     - `Gfx::PaintingSurface::try_create_with_size(size, BGRA8888, Premultiplied)` **без backend** → CPU `SkSurfaces::WrapPixels` (Bitmap BGRA premul, как E-hybrid);
     - `clear(TRANSPARENT)`, `translate(-cached_rect.x(), -cached_rect.y())`, `m_surface = cpu_surface`, `play_command_bytes(DisplayListCommandType::DrawGlyphRun, payload)` — **тот же** replay, что в GPU-ветке (ничего не менял: те же rect/padding/size-проверки `<=2048`);
     - `cpu_image = cpu_surface->sk_surface().makeImageSnapshot()` (raster SkImage);
     - `SkImages::TextureFromImage(gr_context = backend->sk_context(), cpu_image, skgpu::Mipmapped::kNo, skgpu::Budgeted::kYes)` → `add_cached_content(key, size, backend, texture_image)` → `cached_content_image(...)` → `draw_cached_content_image(*blit, cached_rect, 1.0f)` (как hit);
     - ошибка CPU-поверхности/снимка/upload → `stats.cpu_fail/upload_fail++` → **fallthrough на исходный GPU-путь** (код GPU-ветки не тронут).
   - key/size/формат те же, что у GPU-ветки (`key, size` из payload/`cached_rect`), поэтому кэш один и тот же (не двоится); CPU-снимок освобождается после upload, в кэше остаётся GPU-текстура (бюджет content-cache прежний 64 MiB).
   - AA: CPU-поверхность создаётся с дефолтным `TextAntialiasing::Grayscale` (LCD не тащим — E-hybrid: CPU-AA == GPU, diff max 2/255). Цвет: BGRA8888 premul, sRGB — как GPU-ветка/AHB.
4. Rust `draw_quad_plan`: при `diag_enabled()` и `plan_n<6 || plan_n%60==0` пишет в diag.log `HYBRID-CPU: quads text=… gpu=… rejected=… total=…` (`glyph_run.is_some()` = text; остальные accepted = gpu; `plan.rejected.len()` = rejected).

Проверки: NDK clang `-fsyntax-only` для `SkiaPainter.cpp` → rc=0; `cargo check -p compositor_core --offline` → Finished 10 с. Сборка в `lb-msaa` (detached `486e24e419a`, JIT flag) → BUILD=OK 270 с; `lb-msaa` возвращён `feat/057-candidate` @6a17a57d1ab clean. Патч: `release-058/h1/h1-minimal.patch` (148 строк).

---

## 2. Методика Moto-смоука (OFF → ON, fresh launch)

`release-058/h1/moto-h1.ps1 -Tag off` (OFF: только `perf-stats.flag`+`gpu-diag.flag`) → `-Tag on -On -NoInstall` (плюс `tiles-cpu-text.flag`). Каждый прогон:
- Moto G60s (G76, Android 12), `am force-stop` → `am start VIEW https://tenlux.tech/limes/release-0.5.5/` → 13 с загрузки;
- **slow drag**: `input swipe 540 1800 540 1100 900` → 2.5 с → скрин `moto-<tag>-drag.png`;
- **2 флинга**: `input swipe 540 1900 540 900 80` ×2 (паузы 2.2/3 с) → скрин `moto-<tag>.png`;
- logcat (`moto-<tag>-logcat.txt`), `diag.log` (`moto-<tag>-diag.txt`), crash-буфер (`moto-<tag>-crash.txt` — 0 байт).
- Moto была заблокирована (`deviceLocked=1`), разблокирована паттерном 1-2-3-5-8 (motionevent, подсказка msaa); первый OFF-прогон при локскрине отброшен.
- Флаг читается один раз на процесс → между OFF/ON `force-stop`; `gpu-diag.flag` до запуска.

---

## 3. Результаты (Moto, tenlux release-0.5.5)

### 3.1. Счётчики `HYBRID-CPU: glyph_run` (logcat)

| | OFF (флага нет) | ON (`tiles-cpu-text.flag`) |
|---|---:|---:|
| calls (последнее окно 60) | 4080 | 4440 |
| hits | 3958 (**97.0%**) | 4320 (**97.3%**) |
| misses | 122 | 120 |
| cpu_ok / cpu_fail / upload_fail | 0 / 0 / 0 | **120 / 0 / 0** |
| cpu_raster_us_avg | — | **769 µs** (окна 777–791 → 769) |
| upload_us_avg | — | **454 µs** (окна 518–526 → 454) |
| avg_px | — | **28 789 px** (~29k px; напр. 875×52, 627×50, 104×50) |
| bytes (сумма CPU-снимков) | — | 13 819 004 (13.8 МБ за прогон) |

Прогрессия миссов ON (по окнам 60 вызовов): 69 (загрузка) → 69 → 69 → 69 → 69 → 69 → 69 → 72 → 75 → 82 → 89 → 112 → 118 → 120 → 120. OFF: 69 → … → 72 → 75 → 87 → 91 → 114 → 120 → 122. Т.е. **69 миссов на первом текстовом кадре**, дальше на скролле **+3…+23 новых glyph-run на кадр** (всего ~51–53 за драг+флинги). Miss-сэмплы (ON): `n=80 875×52 cpu_raster=1092µs upload=202µs`; `n=100 104×50 → 420/122µs`; `n=120 627×50 → 835/278µs`.
≈ `calls 4440 / text-quads 214 ≈ 21` отрисованный кадр за прогон (страница перерисовывается не каждый тик; ~20 кадров на ~25 с) → пропуски распределены по кадрам скролла (3–23/кадр), не «один холодный кадр».

### 3.2. `HYBRID-CPU: quads` (diag.log, OFF и ON совпадают)

`text=214 gpu=42–43 rejected=20 total=256–257` → **83.6% accepted-квадов — glyph-run** (текст), 16% — gpu (rect fill/rounded/…), 20 rejected-ранов (`fill-rounded-ring` 18–22 + `paint-scrollbar` 1). Т.е. по числу квадов текст доминирует — но 97% из них уже hits.

### 3.3. Скриншоты OFF vs ON (`h1/moto-{off,on}{,-drag}.png`, 1080×2460)

- Размеры: drag 569 326 vs 569 492 Б; final 518 785 vs 518 722 Б.
- **Pixel-diff (мой)**: `mean_abs_diff = 0.05/255`; **весь diff (порог >8) — прямоугольник x=93…331, y=50…82 = часы/иконки статус-бара** (1643 px из 2 656 800 = 0.06%); **строки y>100 (контент) — 0 отличий**. Т.е. текст/вёрстка/цвета идентичны: **R/B не перепутаны, сдвига/обрезки/ореолов нет**; CPU-AA == GPU-AA на этом контенте.
- **Независимая проверка msaa-dev (по тем же файлам):** счётчики/`quads`/0 крашей подтверждены; его пиксель-дифф: `moto-off.png` vs `moto-on.png` — 1919 различающихся px, bbox только статус-бар (x92..331, y50..82), **контент (y>100): 0 отличий**; `drag` — 7270 px, но **diff>16 только статус-бар (1531 px)**, в контенте остальные 5740 px (0.2% площади) с diff **≤15/255** (mean_abs 0.0007) — суб-пороговая AA-разница; сдвига/обрезки/R-B swap нет; ON-drag скрин просмотрен — вёрстка/текст/цвета корректны, идентично OFF.
- 0 крашей/ANR в обоих прогонах (crash-файлы 0 байт; FATAL/ANR 0 в логах — подтверждено msaa).

### 3.4. Moto-перф (не показателен для G57; для полноты)

`FRAME-COST(compositor)` p50: load-окно ~17.4 ms (OFF) / 18.5 ms (ON); далее ~2.0 ms (OFF 2.007 / ON 2.044) и ~1.9 ms; `flush p50` ~0.8–0.9 ms; `present p50` 1.1–1.7 ms; `DVFS-DIAG tick` p50 23.5–24.6 ms (load) → 3.5–3.6 ms → 40 µs. OFF/ON в пределах шума — на Moto (G76) узкое место не GPU-растр (ср. E2: на Moto rv2off/база ~одинаковы). **Скорость на Moto не показательна — см. §0/§4.**

---

## 4. Интерпретация: почему H1-minimal в дефолтном пути не даёт 60 fps

1. **Текст в quad-plan уже кэширован.** 97% glyph-run квадов — хиты content-cache (`draw_cached_content_image` = один `drawImageRect` на ран); CPU-растр на miss'ах не трогает 97% вызовов. На Tecno `QUADPLAN-SPLIT glyph_us` 20–27 µs/кадр в steady-state (хиты), 13.9 мс — только первый кадр скролла.
2. **30 мс на G57 — pixel-bound GPU-работа, не растеризация текста.** E2 band-clip (клип 10% площади стора) снизил gpuWait 36.5 → 7.9–10.3 мс (≈4×) → стоимость ∝ площади отрисовки: 30–50 блитов cached-контента (rect fills/glyph-runs/rounded) + 18–22 rejected-рана replay + big fill — всё GPU-блендинг по полной площади стора. CPU-текст этих блитов не убирает.
3. **Миссы — 3% вызовов; и на мелких ранах CPU может быть не быстрее.** avg glyph-run image = 29k px (875×52 и т.п.); CPU-растр 0.77 мс + upload 0.45 мс = **1.22 мс/шт** на Moto. E-hybrid-выигрыш (0.15–0.22 CPU vs 0.69–1.25 мс GPU) измерен на тайлах **512×256 = 131k px**; для 29k-px ранов фиксированные costs (создание поверхности, прогрев глиф-кэша, upload) съедают выигрыш — на Moto CPU-путь, скорее всего, не быстрее GPU. Замерить GPU-растр мелких glyph-run ранов отдельно (аналог E-hybrid для 29k px) — не делал.
4. **Где CPU-текст реально может выиграть:** (а) **tile-путь** (rv2off/fallback): тайлы 512×256 растеризуются заново при скролле — там E-hybrid и показал 5–6×; (б) большие текстовые раны/страницы, где content-cache чаще промахивается (напр. длинная статья/таблица с уникальными ранами при быстром флинге — но здесь 97% hits и так); (в) крупные raster-раны (`raster_payload`/rounded) — не трогал (H1 = только glyph-run).

---

## 5. Что осталось: H1 в tile-пути (для rv2off/fallback) — план

Не реализовано (сознательно: в дефолте путь не исполняется; см. §0). Если решим делать:
1. **Классификатор TextOnly по quad-plan** (правки GigaChat AI Studio): для каждого тайла `(coord, held_part_of_cell)` в layer-space собрать пересекающие accepted-квады: `text_area` (glyph_run bbox∩tile), `image_area` (image/raster/rounded/…), `effect_count`/`rejected` (по `plan.rejected` с причиной), `volatile` → GPU. **TextOnly** = `image_area < ~10–15% tile_area` (верхний предел!) и `text_area ≥ ~10–15%` и нет rejected/volatile/image; сомнение → GPU. (Нужна проекция квадов raster-space→layer-space тайла: `world`/`quad_rect_in_frame`; или грубый fallback по chunk-summary.)
2. **CPU-растр в `LayerTiles::raster_layer`**: для TextOnly-тайла — CPU `PaintingSurface::create_with_size(size, BGRA8888, Premul, nullptr)` + тот же `replay_tiles(&cpu_surface, &batch_tiles, headroom)` с `target_state().translated(-rect_surface_holds...).clipped(rect_in_layer_space)`; snapshot → `TextureFromImage` → GPU-текстура.
3. **Хранение/отрисовка без `CpuTexture`-варианта TileDraw** (GigaChat): `TilePixels::Cpu { image: Rc<SkImage> (текстура после upload) }` (или переиспользовать `TilePixels::Surface` с обёрткой), kind — в `PooledTile`, **не в ключе**; `draws_of_tiles`/`rects_of_draws`/`coverage`/evict — по аналогии с `Surface`; H1 — без пула/воркеров (только `held_by_layer`), `held`/`spare` не трогать; при `onTrimMemory` — отпускать.
4. **Флаг** — тот же `tiles-cpu-text.flag`; тест только с `renderer-v2-off.flag` (tile-путь) — сравнить OFF/ON; Moto смоук, Tecno — если дадут окно.
5. **Логи** `HYBRID-CPU: tiles total=… text=… mixed=… gpu=… cpu_raster_us=… upload_us=…` (сумма/avg/p95 за окно).
6. Оценка: 3–5 ч кода + отладка классификатора/тайлов; риск — классификатор и z-order/held-логика. Ценность: только rv2off/fallback (там baseline 10 мс; CPU-текст может дать −2–4 мс → rv2off+band-clip уже 7.1 мс / 57–90 fps — H1 поверх этого даст немного).

**Альтернатива для дефолтного quad-plan (если хочется копать 30 мс):** профилировать GPU-вклад категорий (cached rect fills / glyph blits / rounded / rejected replay / big fill) — напр. A/B-эксперименты с отключением категории или perfetto; затем: (а) слияние/уменьшение числа блитов; (б) кэшировать rejected-раны (rounded-ring) как content-картинки; (в) band-clip/E2 (уже 8–10 мс), rv2off (9.6–10.5), rv2off+band (7.1). Это дешевле, чем гибрид в дефолтном пути.

---

## 6. Артефакты

- Ветка `/root/lb-hybrid-h1` `feat/hybrid-h1` @`486e24e419a` (от `feat/vc53-i32-q1` @`737ae94214e`), не push. `release-058/h1/h1-minimal.patch` (148 строк), `apply_h1.py`, `syntax-check-cs.py`, `cargo-check.sh`.
- APK: `release-058/Limes-057-h1-cputext.apk` (95 600 879 Б, sha256 `d5e830c6…`); лог `release-058/build-h1-cputext.log`. `lb-msaa` возвращён `feat/057-candidate` clean.
- Moto-смоук: `release-058/h1/moto-{off,on}{,-drag}.png`, `moto-{off,on}-logcat.txt`, `moto-{off,on}-diag.txt`, `moto-{off,on}-crash.txt`; скрипт `moto-h1.ps1`.
- Связанные: `E2-BANDCLIP-RESULT.md`, `H1-HYBRID-PLAN.md`, `EHYBRID-RESULT.md`, `EHYBRID-UPLOAD-RESULT.md`, `GCH4-NEXTSTEPS-aistudio.md` (§3 ревью H1), `DIRTY-RASTER-PLAN.md` §3A.
