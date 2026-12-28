# H1-ГИБРИД — план (1–2 стр.): классификатор TextOnly + CPU-растр текстовых тайлов + upload-стенд

**Основание:** E-hybrid GO (`EHYBRID-RESULT.md`): CPU-текст тайл 0.15–0.22 мс vs GPU-тайл 0.69–1.25 мс (5–6×), качество идентично (diff max 2/255); upload 0.45–0.9 мс — главная цена. `DIRTY-RASTER-PLAN.md` §3A.
**Статус:** план; код H1 не начат (по договорённости). Ветка-база: `feat/vc53-i32-q1`; эксперимент — отдельная ветка `feat/hybrid-h1` (флаг `tiles-cpu-text.flag`, default OFF; на Moto OFF).
**Цель H1 (1–2 дня):** доказать на tenlux, что перенос текстовых тайлов на CPU-растр (синхронно, тем же SkiaPainter-реплеем) снимает GPU-стоимость и не ломает картинку: gpuSync/кадр −≥15–20% или fps +10–20%, скрин без отличий, 0 крашей.

## 1. Какие тайлы — TextOnly (классификатор)
**Вход:** display list + геометрия тайла 512×256 (device px; для H1 можно 256×256 — решается замером E4, но классификация одинакова). Лучший источник — **quad plan** (`LibCompositing/…/display_list/quad_plan.rs`: `quads` c `glyph_run: Option<Vec<u8>>`, `rejected`): у quads уже есть тип (глиф-ран / прямоугольник / изображение / эффект) и bbox в raster space. Fallback, если quad-plan rejected: walk chunk-summary/records, пересекающих тайл (грубее).
**Правило (MVP):** для тайла считаем по пересекающим quads/командам:
- `text_area` — площадь glyph-run/glyph-quads;
- `image_area` — image/image-rect/image-quad, `draw_surface`, composited context, canvas, video;
- `effect_count` — градиенты, фильтры, тени, маски, blend-слои, скруглённые/сложные пути (как `effect`/layer push);
- `volatile` — слой/анимация/overlay (caret, scrollbar, fixed/sticky, live content, WebGL/canvas/video).
**Классификация:** `TextOnly` если `image_area == 0`, `effect_count == 0`, `!volatile`, `canvas/video/composited_context == нет`, `text_area ≥ ~10–15% tile_area` (порог тюнинговать: пустой фон/одноцветные тайлы — тоже CPU-безопасны, но их уже ловит `TileCoverage::OneColor`); `MixedText` — если `text_area ≥ 60–70%` и `image_area < ~10–15%` → тоже CPU (MVP: можно не включать); всё остальное (`ImageLike`, `Mixed`, `Volatile`) → **GPU как сейчас**.
**Консервативно:** сомнение/неизвестная команда → GPU. Скроллбары/caret/overlay (`LayerTiles::paint_own_surface`, `own_surface_by_layer`) не классифицируются и остаются GPU/own surface в H1.
**Валидация классификатора (до включения CPU):** лог `HYBRID-CLASS: tile(x,y) kind=text|mixed|image text_px=… img_px=… effects=…` на tenlux release + 2–3 страницах (статья/список/картинки); цель — ≥40–60% площади видимых тайлов TextOnly/MixedText на tenlux; глазами по карте (дамп PNG/ASCII) — нет «дыр» (текст не попал в GPU-тайл и наоборот).

## 2. CPU-растр тайла в H1 (синхронно, без воркеров/кэша)
**Точка входа:** `LayerTiles::raster_layer` (`Services/Compositor/Rust/src/presenting/tiles.rs` ~704): там создаются tile-поверхности (`create_tile_surface_on_backend_of`) и идёт реплей. Для TextOnly-тайла:
1. CPU-поверхность: `Gfx::PaintingSurface::create_with_size(w,h, BGRA8888, Premultiplied, nullptr)` → Skia `SkSurfaces::Raster` RGBA8 premul (без GPU).
2. Реплей — **тот же** `raster.paint(context_id, &cpu_surface, PaintingResources::Page, …)`/`SkiaPainter`, что сейчас для GPU-тайла, с `TargetState` = translate(−tile origin) + clip(tile) (как у `with_target_state`/`clipped` в `copy_into`/`raster_layer`); шрифтовые ресурсы/`allows_lcd_text` — как у GPU-тайла (E-hybrid: diff max 2/255 при AA; LCD не обязателен).
3. Выход: `SkImage` CPU (snapshot) → **upload в GPU-текстуру** (см. §4) → хранить как `Rc<SkImage>`/`sk_sp<SkImage>` (или `sk_sp<SkImage>`+`Rc`-обёртку) и в `TileDraw` добавить вариант `CpuTexture` (или переиспользовать `TileDraw::TileSurface` с кэшированной текстурой); сборка в root — `drawImageRect`/`draw_surface` как обычный тайл (никаких изменений в компоновке).
4. Флаг `tiles-cpu-text.flag` (default OFF): ON → классификатор + CPU-путь; OFF → всё как в vc53 (A/B 1-в-1). На Moto — OFF (гейт по `hw`/флагу, как ASurface).
**Объём H1:** классификатор ~150–250 строк Rust; ветка в `raster_layer`/`TilePixels`/`TileDraw` ~50–100; upload helper (C++ FFI `upload_cpu_tile_image` ~50–100); логи/флаг. Оценка **1–2 дня**.

## 3. Интеграция в tile-cache (H3; в H1 — минимум)
- Ключ тайла уже `{ContentHash, TileCoord}` (+raster settings hash) — **kind в ключ не добавлять**; хранить `kind` в `PooledTile`/`TilePixels`/`TileDraw` (при смене контента тайл перерастеризуется с новым kind).
- CPU-тайлы — свой пул/списки (аналог `SpareSurfaces`, но для CPU bitmap+texture), **не занимают AHB-слоты** (экономия AHB-пула и памяти: 512×256 RGBA=512 КБ CPU + текстура; лимит ~+2–4 МБ на 24–32 слота — уложиться, освобождать при evict).
- Кэширование текстуры: `TilePixels::Cpu { image: Rc<SkImage> (texture) }`; upload один раз на тайл; при `TileKeying` смене ContentHash — перерастеризация; prefetch +1..+2 ряда — H2/H3.
- В H1: без пула/воркеров/кэша сверх существующего `held_by_layer` — только синхронный CPU-растр + upload; если тайл держится — как GPU-тайл, не перерастеризуется без нужды.

## 4. Upload-стенд: что быстрее (замерить; 15–20 мин после слота)
**Варианты (тайл 512×256 и 256×256, n=40, p50/p95; отдельно upload-only и upload+draw+flush kYes; first/repeat; Tecno + Moto):**
- (a) `SkImages::TextureFromImage(ctx, cpu_img, kNo, kYes)` — E-hybrid: 1.2/0.45 мс (512), 0.16/0.69 (256);
- (b) `drawImage(raster image)` в GPU-канвас + flush kYes — E-hybrid: 1.9/0.87 (512), 0.86/0.73 (256);
- (c) **staging→VkImage (приоритет):** персистентный `VkBuffer` HOST_VISIBLE|COHERENT (2–4 слота × 512 КБ) → memcpy → `vkCmdCopyBufferToImage` в `VkImage` R8G8B8A8_UNORM (`TRANSFER_DST|SAMPLED`, tiled/optimal) → barrier UNDEFINED→TRANSFER_DST→SHADER_READ → submit в очередь композитора (без `waitIdle`; замер с flush+wait kYes) → обёртка `SkImages::BorrowTextureFrom`/`SkImage::MakeFromTexture` → draw. Замер: memcpy, submit, GPU completion, first/repeat;
- (d) **AHB_CPU_WRITE:** AHB `CPU_WRITE_OFTEN|GPU_SAMPLED` → lock/memcpy/unlock → импорт как VkImage → SkImage (как `HardwareBufferSurface::create`); замер lock/запись + первый sample; учесть отсутствие fence на G57 (в стенде — draw+flush kYes после).
**Стенд:** расширение `feat/hybrid-bench` (`hybrid-bench-upload.flag`, отдельный билд/APK; тот же каркас: тайл-текст 19px Roboto, raw dump/diff уже есть). Цель: **≤0.3–0.5 мс/тайл** на потоковом upload; если (c)/(d) не лучше (a)/(b) — оставить (a)+кэш и заложить upload в бюджет H2 (upload один раз на тайл).
**Нужен слот:** lb-msaa для сборки стенда (~2–5 мин; сейчас у q4-jit-dev — E2) + Moto (свободен; 2–3 мин) + Tecno (1–2 мин после освобождения q4). Могу сделать сразу, как дадут ок.

## 5. Как мерить H1 (A/B `tiles-cpu-text.flag` OFF/ON)
**GPU-метрики (perf-stats + DVFS):** `DVFS-DIAG tick(comp-main)` p50/p95, `FRAME-COST(present) presentCall`, `FRAME-COST(compositor) кадр/flush`, `gpu-sync gpuWait` (флаг q4, если в сборке), `LBSwap fps=`; `scroll_probe` SF median/p95/jank. Сценарий: tenlux release, 3 свайпа в одном процессе, 2–3 репа.
**CPU/классификатор:** лог на кадр: `HYBRID-CPU: tiles total=… text=… mixed=… gpu=… cpu_raster_us=… upload_us=… draw_us=…` (сумма/avg/p95 за окно 120 кадров); площадь TextOnly/GPU.
**Качество:** скрин tenlux ON vs OFF (и пиксель-дифф тайлов CPU vs GPU-эталон — E-hybrid: max 2/255); проверить текст/границы/перекрытия; скролл в середине/конце страницы.
**Успех H1:** TextOnly/MixedText ≥40–60% площади видимых тайлов на tenlux; CPU-часть (raster+upload) ≤~2–3 мс/кадр при 10–12 тайлах; **gpuSync/кадр −≥15–20% (цель ≤8–10 мс) или fps +10–20%**; скрин/пиксель-дифф ок; 0 крашей/ANR; нагрев/частота не хуже базы (грубо: `dumpsys thermalservice`/`/sys/class/thermal` до/после 10–15 с скролла). Иначе — no-go H1 и назад к GPU-тайлам/band (E2 q4).
**Риски:** реальный SkiaPainter-реплей дороже чистого draw (обвязка/кэши/локи +10–30% — мерить); CPU glyph cache с нуля/прогрев; классификатор ошибается → fallback GPU по сомнению + визуальная проверка; upload 0.45–0.9 мс на новых тайлах съедает выигрыш → кэш/ускорение; скролл-шифт/band-clip (E2) ортогонален — сначала цифры E2, потом комбинировать.

## 6. Порядок/оценки
1. **Upload-стенд** — 15–20 мин (после слота): (a)/(b)/(c)/(d) → решение по upload.
2. **H1** — 1–2 дня: классификатор + CPU-растр + upload (простейший) + флаг + A/B-замер; go/no-go по §5.
3. **H2** — 2–3 дня: worker-safe raster host (свои SkiaPainter/буферы, снапшоты Arc), пул 2 воркера (big-ядра/affinity; 4 не лучше 2 по E-hybrid), очередь + отмена по эпохе, prefetch +1..+2, «не готов — прошлый тайл/фон».
4. **H3** — 1–2 дня: CPU-тайлы в общем tile-кэше/пулах, бюджет памяти +2–4 МБ, приёмка/нагрев/10-мин стабильность.
Итого **4–7 дней** до приёмки (как §3A.3). 120 fps не обещаем: цель — снять GPU-стоимость текстовых тайлов и поднять fps/запас на 60+.


---
**Правило (lead, 21:50, от владельца):** Moto — тестовый телефон, на 0.5.5 между тестами **НЕ откатываем**: держим актуальный тестовый APK (vc53/последняя ветка) постоянно; owner-state 0.5.5 vc45 возвращать только на Tecno. После теста Moto: последний рабочий тестовый APK + флаги чистые. (На момент записи: Moto — `Limes-057-vc53-shiftopt.apk` vc49/0.5.7, 21:51:12, флаг только gpu-compositor-active.)
