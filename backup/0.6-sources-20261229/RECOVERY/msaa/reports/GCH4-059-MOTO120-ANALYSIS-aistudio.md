# GCH4-059-MOTO120-ANALYSIS-aistudio — Moto 120 Гц-гонка: порча рендера wiki при быстром скролле (Mali-G76, 120 Гц), при 60 Гц чисто

**Архитектор:** GigaChat 4 (AI Studio), `gch4-059-moto120-aistudio` · **Дата:** 28.12.2026 · **Канал:** GUI (по AGENTS.md — текстом, без VK).
**Статус:** только анализ, 0 изменений кода/репо/устройств. **База:** release-0.5.8 `1c33ffd58a7` + `feat/058-final-integration` @`3d93b1bb434`; отчёты в `release-058/` (MOTO-60HZ, 6B-T3/T3-TECNO, W2B-6A, 6B-T1-T3, 4B/5A/5B/6A/6B render-review, GCH4-059-ANDROID-TAILS, W2B-6A, IMPROVEMENTS-058, FINAL-RELEASE-058, CANDIDATE15, LANDSCAPE-FIX, ASURFACE-120, TECNO-120-DIAG, DIRTY-RASTER-PLAN, GCH4-NEXTSTEPS, GCH4-PAGES, GLYPH-*/NOBLOB-*, RV2OFF-FASTSCROLL, DIAG-NOCLIP-BBOX, INLINE-CLIP-LOCAL, NIGHT-MOTO-SHIFT, 120HZ-SMOOTHNESS-PLAN, GCH4-FRAME-PRESENT/GPU-TILES/DAMAGE/2B/SKIAPAINTRE). Код — WSL `/root/lb-sb` (не трогал).
**Метод:** факты — со ссылкой на отчёт/строки копии; гипотезы помечены **[гипотеза]**. «Битые глифы» и «полосы/повторяющиеся строки» разнесены — это **два разных механизма** (§1.5).

---

## 0. Executive summary (8 строк для lead)

1. **Moto 120 Гц ≠ один баг.** После исключённых тестов (ниже) остаются **два независимых механизма с разными симптомами и разными дискриминаторами**: (M-A) **SkiaPainter batched-blits: отложенные cached-blit origins рисуются под чужим клипом/матрицей** — даёт «тёмные полосы/блоки поверх текста, цветные прямоугольники» (и в oldpath, и в hybrid — общий знаменатель `text_blob`/`draw_glyph_run`, NOBLOB/GLYPH-DIRECT: порча осталась при свежем blob и без LCD); (M-B) **damage-clip при straight/tiled-композите + scaled-surface без clear** — даёт «растянутые/повторяющиеся строки, белые блоки/листы, пропуски» (2B:1b, 6A:1e; H7 raster-scale-off НЕ убрал → scaled не единственный, но в паре с damage-clip — да).
2. **Почему 60 Гц чисто, 120 Гц бьётся — не «частота виновата», а окно 8.3 мс против 16.6 мс.** Ни один из механизмов не «120-Гц баг»: оба живут и на 60 Гц, но на 60 Гц кадр успевает завершиться (flush в деструкторе painter'а до present, damage-окно шире, eviction-churn меньше за счёт вдвое меньшего числа кадров). На 120 Гц: (а) burst глиф-атласа/загрузок при 6 флингах не успевает до present без fence (4B:1761 «a frame composited while it draws can catch half drawn» — дословно наш класс); (б) `submit()` по умолчанию **kNo** + render_semaphore **молча null при !VK_SUCCESS** (2B:1812–1845) → present показывает недорисованный swapchain-image — «неполные кадры/белые листы» ровно в момент быстрого скролла; (в) `request_vsync`/каденция на Moto стабильна 120 (6B-T3) → R1-каденция НЕ активна — это не «гон 60↔120», а **тайминг-окно present-vs-raster, которое 120 Гц просто не прощает**.
3. **Что уже исключено (не повторять):** tiles/scratch/spans/full-damage/straight-all/shift/present-sync(FIFO,gpu-sync)/rounded-cache/raster-run-cache/cached-glyph-image (glyph-direct)/glyph-quad-reject→oldpath (oldpath тоже бьётся)/text_blob-cache (no-textblob)/LCD-text (no-lcd)/inline-clips (только Tecno G57)/`painted_frame` translation-only (RT-DIAG=0)/force_dark/quad-plan matrix/W3-snap/W4-drag/landscape-hybrid/`from_bytes`-транспорт (не прочитан, но не экранный путь)/quiesce-skia (нельзя, Mali-краш)/B3.2 LCD-key (откатан)/B2-opt#1 (измерено 0). Полный список с основаниями — §4.
4. **Решающие тесты (0 сборки, ~30–40 мин на Moto):** матрица 2×2 на 6 флингов wiki: (T1) `tile-full-damage.flag` + `tile-straight-all.flag` — уходят белые блоки/полосы → M-B (damage-clip) жив; (T2) `gpu-sync.flag` (submit kYes) — уходят «неполные кадры»/тёмные блоки → M-A-present (semaphore/submit); (T3) `no-batched-blits.flag` — уходит порча **при выключенной очереди** (вводная: «порча осталась» — но это было ДО straight-all связки; переснять в связке T1) → если ушла, M-A-очередь (тайминг flush-точек), если осталась — M-A-дыры (три прямые точки без flush: `fill_rect_with_rounded_corners` 1624, `paint_scrollbar` 235, `draw_vector_image_from_raster→draw_raster` 2046 — 2B:§1.2) + eviction-потеря (1220–1221). Плюс (T4) лог semaphore-null при старте (строка 820) — если есть, present без синхронизации на каждом кадре. Плюс (T5) `raster-scale-off.flag` в связке T1 — если уходит остаток scaled (вводная: H7 «осталось» — но в связке с full-damage не снимался).
5. **Минимальный фикс (S, риск низкий, 1–2 ч после A/B):** P-A — три `flush_batched_blits()` в пропущенных точках SkiaPainter (2B:3.1 diff'ы готовы) + warn на `vkCreateSemaphore` null (2B:819–821) + SUBOPTIMAL не молчать (2B:1139, recreate один раз). Это закрывает M-A-дыры и даёт диагностику M-A-present. **Не кодировать до T1–T3** — матрица дешёвая и может отменить фикс (если T2 уходит — только semaphore; если T1 уходит — только damage-clip, и тогда фикс = `damage_rect = raster_rect` для straight-ветки (2B: row 8, L, корректность) + clear scaled surface при повторном использовании (2B:O1)).
6. **M-B (полосы/повтор строк)** — это **не glyph-путь**: текст при `no-content-cache` чистый, а белые блоки остаются (NOBLOB: «текст читаемый, белые пропуски»). Значит M-B = композиционный слой (damage-clip/ scaled-store / present-timing), M-A = glyph-слой (битые штрихи). Два механизма, два дискриминатора, не «один баг».
7. **0.5.9:** входить **только как known-issue с 0-code дискриминаторами в фазе 0 (T1–T5, ~1 день, 0 сборки) + S-фикс P-A (1–2 ч) после матрицы**. НЕ обещать «починить 120 на Moto в 0.5.9»: честный статус — 60 Гц чисто (обход уже есть: `peak/min_refresh_rate 60` — проверено, чисто даже без inline-clip-фикса, MOTO-60HZ:8–10), 120 Гц — открытый механизм с двумя дискриминаторами. Go/no-go — по матрице (§5).
8. **Что не делать:** не чинить «120 Гц» тайлингом/dirty/quad-plan (это perf-треки, не порча), не трогать present-режимы на Moto (FIFO уже дефолт, shared только G57), не собирать glyph-quad-nomatrix (60 Гц чист — геометрия верна), не повторять B3.2/quiesce/`from_bytes`-код до чтения транспорта, не делать H2/H3/tile-pool/ASurface до go Шага 0 (GCH4-NEXTSTEPS §1.2).

---

## 1. Механизм-гипотезы Moto 120 Гц (ранжировано, 5 механизмов + 2 разделителя симптомов)

### 1.0. Разделитель симптомов (важно, из данных, не гипотеза)

| Симптом | Где живёт (слой) | Дискриминатор | Механизм-кандидат |
|---|---|---|---|
| **«Битые глифы / тёмные полосы/блоки поверх текста»** | SkiaPainter glyph-path: `text_blob`→`draw_glyph_run` → GrAtlas/`drawTextBlob` (общий oldpath+hybrid; NOBLOB: свежий blob — та же порча; GLYPH-DIRECT: свежий temp-surface+drawImageRect — та же порча) | `no-batched-blits.flag` (очередь выключена) → если ушло: M-A-batching; `gpu-sync.flag` → если ушло: M-A-present; `glyph-bbox-fill` визуализирует место (DIAG: бары едут со страницей — геометрия ок, порча в отрисовке) | **M-A** (§1.1–1.3) |
| **«Полосы/повторяющиеся строки/белые блоки/пропуски/белые листы»** | композиционный слой: damage-clip straight (2B:3334–3342), scaled-surface без clear (2B:1558–1562/1575), present-timing (2B:1812–1845), readback-stride (2B:705 vs 770 — только screencap, не экран) | `tile-full-damage.flag` (белые блоки ушли → damage-clip), `raster-scale-off.flag` (ушло → scaled), лог semaphore-null (неполные кадры ушли → present) | **M-B** (§1.4) |
| «Цветные прямоугольники на прогреве» | temp-surface/атлас upload без fence (4B:1.2-6, 6A:N4 window_server placement без glyph translation — только placement, низкий) | filter-off A/B app-light/app-dark (5B:T5) — уже снят, закрыт | вторичный, не Moto-120 |

**Ключевой факт (MOTO-60HZ:8–10):** на Moto при 60 Гц чисто **даже без inline-clip-фикса**, при 120 Гц порча **с фиксом и без, rv2on/rv2off**. Значит переключение 60↔120 не меняет код-путь — меняет только **время на кадр** (16.6→8.3 мс) и **число кадров/eviction-churn**. Ни один механизм не «включается» на 120 Гц — они **перестают маскироваться** на 120 Гц. Это рамка для всех гипотез ниже.

### 1.1. M-A1 — SkiaPainter batched-blits: flush-точки недостаточны (главный для «битых глифов»)

- **Механизм [гипотеза, но код даёт канал, 2B:§1.1–1.4]:** `queue_or_draw_cached_blit` копит `m_batched_blit_origins` (только при translate-only matrix, 1195); flush — в `fill_rect` (454), `draw_cached_*` (1408/1585), после эксперимента `69e402fcdc1` — на всех push/pop/set_matrix/play_command_bytes/direct_alpha. **Три прямые draw-точки без flush остались (факт по коду, не гипотеза):** `fill_rect_with_rounded_corners` (1624–1635), `paint_scrollbar` (235–364), `draw_vector_image_from_raster→draw_raster` (2046–2057 — путь прогрева SVG → «цветные прямоугольники на прогреве»). Плюс второй канал [гипотеза 2B:1.3.4]: `draw_cached_raster_run` replay-loop → `draw_cached_rect_fill`/`draw_cached_rounded_rect` cache-hit → `queue_or_draw_cached_blit` пишет **в родительскую очередь** под temp-surface-координатами; flush в конце кадра рисует их под матрицей родителя → ровно «растянутые/повторяющиеся строки».
- **Почему 60 Гц чисто:** при 16.6 мс кадр успевает: деструктор painter'а (123 `flush_batched_blits` + `restoreToCount`) флашит очередь до present; damage-окно шире — clip/матрица не успевают смениться между «поставил в очередь» и «нарисовал». При 8.3 мс на 120 Гц: burst 54–60 glyph-квадов/кадр (QUADPLAN-DRAW rects=54–60, GLYPH-DIRECT:10) → очередь растёт, flush на смене key/size (1198) при чередовании key даёт до 600 flush'ей по 1 origin (2B:2.1), а прямые draw-точки без flush откладывают origins → следующий кадр рисует их под чужим клипом.
- **Почему 120 Гц именно «битые глифы»:** glyph-path — единственный, где результат растеризуется в temp-surface (`draw_cached_glyph_run` 1475: `m_surface` подменяется на temp, 1500–1503) и блитится `draw_cached_content_image` (1511) — прямой draw, **не очередь** (2B:1.2.1) — но сам replay `play_command_bytes(DrawGlyphRun)` внутри temp-surface **flush'ит на входе (194)** — пустая операция, origins уже пусты. Т.е. glyph-temp-surface — отдельный canvas, а родительская очередь живёт под родителем: при 60 Гц окно успевает закрыться, при 120 — нет.
- **Дискриминатор (0 сборки):** T3 `no-batched-blits.flag` — очередь выключена, каждый blit сразу `draw_cached_content_image` (1190). Вводная: «no-batched-blits — порча осталась» **но это было до straight-all связки и до T1**; переснять в связке T1+T3. Если ушла → M-A-batching (тайминг точек). Второй дискриминатор: T2 `gpu-sync.flag` — если уходят «неполные кадры» → M-A-present (§1.3), не очередь.
- **Тест-сборка (1, минимальная, только если T1–T3 не разделили):** P-A — три `flush_batched_blits()` (2B:3.1 diff'ы готовы) + A/B на Moto wiki fast-scroll с флагом OFF (порча должна уйти без флага). 0 крашей, quad-plan fps не упал (flush при пустой очереди — ранний return 1213–1214, безопасно), tenlux x500/scroll pixel-diff.

### 1.2. M-A2 — Eviction-потеря origins без fallback («белые листы» при churn)

- **Механизм [факт по коду, 2B:1.2.1/3.2]:** `flush_batched_blits` (1211–1238): `if (!image) return;` (1220–1221) — origins выбрасываются **без fallback-рисунка**, если `cached_content_image` вернул nullptr (eviction 250 мс / 64 MiB cap, DisplayListRasterCache:375). При 6 флингах Wikipedia (тысячи уникальных глифов/кадр) eviction-churn максимален → «белые листы» ровно на быстром скролле.
- **Почему 120 Гц:** вдвое больше кадров → вдвое больше eviction-churn при том же 250 мс окне. На 60 Гц churn не достигает порога потери кадра.
- **Дискриминатор (0 сборки):** лог `cached_content_image` miss-count при fast-scroll (2B:3.2) — если misses коррелируют с белыми листами → M-A2. `no-content-cache.flag` OFF + miss-лог.
- **Фикс (условный, НЕ кодировать до A/B):** re-raster on-demand в flush (2B:3.2 diff) — только если A/B подтвердит eviction-потерю; риск бесконечного re-raster churn. Правильнее — не терять: `add_cached_content` rebuild один раз на key/size.

### 1.3. M-A3 — Present-синхронизация: submit kNo + render_semaphore молча null (недорисованный кадр в момент present)

- **Механизм [факт по коду, 2B:1812–1845/816–821/1114–1116]:** `flush_and_present`: flush(kPresent) → `submit()` **kNo по умолчанию** (kYes только `gpu-sync.flag`) → render_semaphore сигналится в этом submit → present ждёт его **только если семафор не VK_NULL_HANDLE**; `vkCreateSemaphore` без warn при !VK_SUCCESS → **тихий null → «показываем без синхронизации»** (1842–1845). Единственный fence — WebGL D2 shared-AHB (4B:88–91/1653/1696–1745), обычные текстовые кадры — **без fence вообще**.
- **Почему 120 Гц:** 8.3 мс окно — GPU не догнал burst (6 флингов, глиф-атлас upload) → present показывает swapchain-image, чья запись (flush kPresent) **не гарантирует завершения стора/глифов** (4B:1761–1768 «catch half drawn» — дословно). На 60 Гц 16.6 мс хватает — кадр готов к present.
- **Дискриминатор (0 сборки):** T2 `gpu-sync.flag` (submit kYes) — если «неполные кадры»/тёмные блоки уходят → M-A3 в игре. T5: строка 820 «семафор не создался» в logcat при старте — если есть, present без синхронизации на каждом кадре (не только при скролле).
- **Почему не «один баг»:** M-A3 даёт «неполные кадры/белые области случайного вида», M-A1 — «битые штрихи/тёмные полосы поверх текста». Оба видны одновременно на 120 Гц — вводная «полосы + битые глифы + белые листы» = смесь M-A1 + M-A3 + M-B.

### 1.4. M-B1 — Damage-clip при straight/tiled-композите (главный для «полос/повторяющихся строк/белых блоков»)

- **Механизм [факт по коду, 2B:3284/3334–3342, 3274–3279]:** при straight-all реплей «всего списка» идёт **под клипом `damage_rect_in_raster`**, который при скролле **не полный** (full только под `tile_full_damage_enabled`, H5; при скролле damage частичный — 4B:994 C1 выключен, 6B-T3 «после поворота full damage, при скролле частичный»). Вне damage остаются пиксели прошлого кадра/прозрачность → «растянутые/повторяющиеся строки, белые блоки между кадрами».
- **Почему quad-plan чист (структурный факт, не везение):** quad-plan применяет damage как **skip-quads** (2889), а реплей rejected runs — **полный span** (2851), не clip всего стора; плюс `quad_plan_store_fully_covered` → «The whole store is now valid» → return raster_rect ДО клипа (3269) — damage-clip для straight-регионов не достигается (2B:3250–3269). oldpath/hybrid — достигается.
- **Почему 120 Гц:** на 120 Гц damage-окно уже (8.3 мс), число кадров вдвое → «прошлый кадр вне damage» виден чаще; на 60 Гц — успевает перекрыться следующим полным кадром.
- **Дискриминатор (0 сборки):** T1 `tile-full-damage.flag` (+ straight-all) — если белые блоки/полосы уходят → M-B1 подтверждён. Вводная: «tile-full-damage — порча осталась» — **но вводная не уточняет, был ли straight-all в связке; 2B:T1-D ставил ровно эту связку как решающую** — переснять.
- **Фикс (L, корректность, не perf):** `damage_rect_in_raster = raster_rect` для straight-ветки (2B: row 8 / 2B:O8) — «рисовать всё при straight» уже полный реплей, clip только подрезает; плюс clear scaled surface при повторном использовании (2B:O1, S). Согласуется с 6A:1e (scaled без clear) — H7 «raster-scale-off не убрал» → scaled не единственный, но в паре с damage-clip даёт ровно «белые блоки при скролле» (2B:1e).

### 1.5. M-B2 — Scaled-surface без clear + present-timing (вторичный, «белые листы» при 0.75)

- **Механизм [факт 2B:1558–1562/1575]:** `m_scaled_surface` при повторном использовании — `restoreToCount(1); resetMatrix(); scale(wanted)` **без clear** (clear только при создании 1575). При скролле raster-auto 0.75 активен (`s_raster_scroll_until_us` +180 мс от `set_raster_scroll_active` — onPageScrolledBy) → «порча именно при быстром скролле = флинг = scaled-кадры» (2B:1.5). Апскейл: `snapshot` + `drawImageRect(snapshot, full, kLinear)` kSrc (1798–1807) — snapshot **всей** scaled surface; если replay не покрывает весь scaled-viewport (damage-clip из M-B1) → остаток = прошлый кадр/прозрачность → после kSrc-апскейла: белые блоки/пропуски.
- **Почему H7 не убил:** вводная «raster-scale-off — порча осталась» — значит scaled не единственный путь (M-B1 damage-clip работает и при full-res). Но scaled **усиливает** M-B1 на 120 Гц (больше кадров в scaled-режиме за флинг).
- **Дискриминатор:** T5 `raster-scale-off.flag` в связке T1 — если остаток уходит → M-B2 в паре. T1 сам по себе разделяет M-B1.
- **Фикс (S, корректность+perf):** `c->clear(SK_ColorBLACK)` после resetMatrix при повторном использовании scaled surface (2B:O1) — уже в 0.5.8 как B3.5 (FINAL-RELEASE-058:28 «clear scaled surface» — **проверить, что именно в 0.5.8**: `83c2f49bfcd` clear перед scale для переиспользуемой scaled-поверхности — это и есть O1; если в 0.5.8 уже есть → M-B2 закрыт релизом, и «порча осталась на 0.5.8» = M-B1 damage-clip жив, а scaled уже не при чём). **Это важное уточнение: FINAL-RELEASE-058 подтверждает B3.5 в 0.5.8 — значит M-B2 (scaled без clear) уже зафикшен, и «порча осталась на 0.5.8» — дискриминатор в пользу M-B1/M-A, не M-B2.** Вводная «raster-scale-off — порча осталась» согласуется: scaled-путь уже чинили, остаток — damage-clip.

### 1.6. Исключённые/низкие (не Moto-120)

- **M-C1 — Tile-pool/scratch reuse (H1/H2, 2B:§1.5/RV2OFF:25):** straight-all исключает тайловый keying/запись (2B:§1.5 «straight НЕ убирает только…»); тайловый путь — только oldpath-кадры (~2/3), а порча осталась и на hybrid (1/3) → не общий знаменатель. Усилитель К1 (3B:1092–1116), не самостоятельный. Низкий.
- **M-C2 — `from_bytes` отклоняет весь кадр (N10, 5B:кандидат 4):** единственный «белый лист целиком на 1 кадр» при рвущемся IPC-фрейме в shared memory без fence. Не экранный путь (screencap читает собранный кадр; физический экран бьётся — значит не readback). Транспорт не прочитан никем (5B:5.2-6, 6A §5-6) — §6 п.1, не 120-механизм.
- **M-C3 — `reuse_world_transforms_from` без эпохи (N11, 6A:1):** «тихо применили прошлогодний offset» — даёт ровный сдвиг (stale offset), не «битые штрихи/полосы». S-фикс 0.5.9 (валидация, образец keyboard:92–94) — но не Moto-120-порча. Низкий для этого бага.
- **M-C4 — R1-каденция 60↔120 (6B-T3:1/4, W2B-6A §4):** на Moto refresh **постоянно 120** (`request_vsync` один раз на старте, 120; REFRESH-RATE 120 всегда) → R1 не активен на Moto. Жив только на Tecno (60↔120 churn). Не Moto-120.
- **M-C5 — W2b decay (Tecno-only, 6B-W2-W3:14–19):** Moto refresh const 120 → decay корректен. Не Moto.
- **M-C6 — флинг-математика (6B:2.2-3):** time-based, каденция-независима — «60 чисто/120 порча» не в decay. Закрыт.
- **M-C7 — `painted_frame` translation-only (6A):** закрыт RT-DIAG=0 (wiki/tenlux/Moto/Tecno — composited child contexts нет). Не Moto.
- **M-C8 — inline-clips (N1, 5A §1):** на Moto `no-clip` НЕ лечит (DIAG-NOCLIP:17–18) → Moto-механизм не клипы (Tecno — да, отдельный баг, фикс `inline-clip-local` в 0.5.8). Закрыт для Moto.
- **M-C9 — present-режимы/swapchain (2B:§2, LANDSCAPE-FIX):** Moto уже FIFO (2B:927), images=5 — не G57 shared-continuous (это Tecno, 2a/2b). Поворот на Moto пересоздаёт swapchain (новый ANativeWindow приходит — LANDSCAPE-FIX:27). Не Moto-120-скролл.
- **M-C10 — quiesce/skia-flush/double-buffer:** нельзя (Mali-краш, 2B:3.4-3, B3.5-rest). Не трогать.

---

## 2. Решающие тесты (0-code/флаги/логи, без большой сборки) — порядок на 0.5.8 сейчас

Все — Moto G60s, wiki `/wiki/Main_Page`, 6 быстрых флингов, нативная запись 1080×2460, screencap каждого варианта (методика RV2OFF-FASTSCROLL:4, GLYPH-REPLAY:4). Флаги существуют (2B:887–903/1111/1195–1196/1829; tiles.rs:1111/1167–1187). **Сначала матрица 2×2 (T1–T3) — 4 прогона × 6 флингов, ~30–40 мин — она разделяет M-A/M-B без единой строки кода.**

| # | Тест | Флаги/лог | Если ушло → | Если осталось → |
|---|---|---|---|---|
| **T1** | damage-clip дискриминатор | `tile-straight-all.flag` + `tile-full-damage.flag` (+ `gpu-compositor-active`) | **M-B1 подтверждён** (белые блоки/полосы ушли) — фикс = damage=raster_rect для straight (2B:O8) + B3.5-clear уже в 0.5.8 | M-B1 не главный → T2 |
| **T2** | present-синхронизация | `gpu-sync.flag` (submit kYes) | **M-A3** (неполные кадры ушли) — фикс = warn semaphore-null + SUBOPTIMAL-recreate + (M) submit kYes по умолчанию при gpu-compositor-active | M-A3 не главный |
| **T3** | очередь batched-blits | `no-batched-blits.flag` (в связке T1) | **M-A1-batching** (тайминг точек) — фикс P-A (3 flush-точки, 2B:3.1) | M-A1 не очередь → M-A1-дыры (три прямые точки) или M-A2 eviction |
| **T4** | semaphore-null | logcat при старте: строка 820 «семафор не создался» | present без синхронизации на каждом кадре → M-A3 диагностика | M-A3 только при скролл-burst |
| **T5** | scaled-остаток | `raster-scale-off.flag` в связке T1 | M-B2 в паре (scaled усиливает damage-clip); B3.5 в 0.5.8 — проверить, что именно clear при повторном использовании | scaled не при чём (ожидаемо: B3.5 в 0.5.8) |
| **T6** | eviction-потеря | `no-content-cache.flag` OFF + лог `cached_content_image` miss-count при fast-scroll (2B:3.2) | misses коррелируют с белыми листами → M-A2 (условный фикс 3.2, только после A/B) | M-A2 закрыт |
| **T7** | 60-Гц контроль (уже есть) | `peak_refresh_rate 60; min_refresh_rate 60` (вернуть 120/120 после) | чисто (MOTO-60HZ:8–10 — факт) → рамка «время на кадр», не код-путь | — |
| **T8** | каденция (уже есть, 6B-T3) | `gpu-diag.flag` + logcat с запуска: `VSYNC: request_vsync`, `VSYNC-SKIPS`, `PFRAME`/`PFRAME-PHASES` вокруг флингов | refresh 120 стабилен, `last_interval_us` 8.0–8.9 мс, presents 77–94/120 → R1 не активен; если `has_tick=false`/таймерный фолбэк — R1 жив (маловероятно на Moto) | R1 закрыт для Moto |

**Минимальные тест-сборки (1–3, только если матрица не разделила):**
1. **P-A (S, 1–2 ч):** три `flush_batched_blits()` (2B:3.1 diff'ы) + A/B Moto wiki fast-scroll флаг OFF (порча ушла без флага), quad-plan fps ≥118, tenlux x500/scroll pixel-diff, 0 крашей. Закрывает M-A1-дыры.
2. **P-B (S, 0.5 ч, только если T4 показал null):** warn на `vkCreateSemaphore` !VK_SUCCESS (2B:819–821) + SUBOPTIMAL не молчать + один recreate-retry (2B:1139/2.3). Диагностика M-A3, не фикс порчи сам по себе.
3. **P-C (условный, только если T6 подтвердил):** eviction-fallback в flush (2B:3.2) — НЕ кодировать без T6 (риск re-raster churn).

**Что НЕ собирать:** glyph-quad-nomatrix (60 Гц чист — геометрия верна, MOTO-60HZ:15), B3.2 LCD-key (откатан), B2-opt#1 (измерено 0), tile-pool/H2/H3 (не порча, perf-треки), ASurface (только после GPU-кадра ≤8–16 мс, GCH4-NEXTSTEPS §1.2 — сейчас 35–40 мс на G57, на Moto не применимо).

---

## 3. Минимальный фикс/обход + оценка (что реально может дать чистоту на 120 Гц)

### 3.1. Обход (уже проверен, 0 кода): 60 Гц
- `settings put system peak_refresh_rate 60; min_refresh_rate 60` → **чисто даже без inline-clip-фикса** (MOTO-60HZ:8–10). Это не фикс, а подтверждённый обход для владельца на время расследования. Вернуть 120/120 после теста.
- Не «лечит» — рамка: на 60 Гц окно 16.6 мс успевает закрыть M-A/M-B; на 120 Гц — нет.

### 3.2. S-фикс (после матрицы T1–T3, 1–2 ч, риск низкий)
- **P-A:** три `flush_batched_blits()` в пропущенных точках (2B:3.1: `fill_rect_with_rounded_corners` 1624, `paint_scrollbar` 235, `draw_vector_image_from_raster→draw_raster` 2046) — закрывает M-A1-дыры (реальные дыры по коду, не гипотеза).
- **P-B (диагностика):** warn semaphore-null (2B:819–821) + SUBOPTIMAL-retry (2B:1139) — даёт M-A3 дискриминатор на каждом кадре, не только при скролле.
- **Проверить, что B3.5 (clear scaled) реально в 0.5.8** (FINAL-RELEASE-058:28 `83c2f49bfcd`) — если да, M-B2 закрыт релизом; если нет — O1 (clear при повторном использовании) — S, риск ноль.

### 3.3. M-фикс (только по подтверждённому гейту, 1–2 дня)
- **M-B1 (если T1 ушёл):** `damage_rect_in_raster = raster_rect` для straight-ветки (2B:O8, L, корректность — «рисовать всё при straight уже полный реплей, clip только подрезает») + `tile-full-damage` по умолчанию при скролле (гейт `tile_full_damage_enabled` — флаг существует). Плюс проброс damage из Rust (DIRTY §3.2: «dirty из Rust сейчас бесполезен» — при скролле `scroll_offsets_changed` → full by design; не чинить скролл-dirty).
- **M-A3 (если T2 ушёл):** submit kYes по умолчанию при `gpu-compositor-active` (флаг уже есть, 2B:1829–1840) — не «всегда kYes» (perf на G57), а гейтом. Плюс fence для обычного кадра: перенести D2-механику (4B:1696–1745/1817–1896) на swapchain-путь — M, риск низкий, только после T2.

### 3.4. L (не в 0.5.9, отдельные треки)
- Eviction-fallback (3.2) — только T6.
- Surface-pool для `raster_of_tile` + стабилизация raster_scale (2B:2.3/P-D) — только после A/B churn (B0-гейт).
- Tile-picture cache tier (2B:2.5) — perf, не порча.
- ASurface-трек — только когда GPU-кадр ≤8–16 мс (сейчас 35–40 на G57; на Moto не применимо — FIFO ок).

### 3.5. Что НЕ делать (явно)
- Не чинить «120 Гц» тайлингом/dirty/quad-plan (perf-треки, не порча; dirty OFF в 0.5.8 — PAGES §1.2).
- Не трогать present-режимы на Moto (FIFO уже дефолт; shared только G57 — LANDSCAPE-FIX/120HZ-PLAN).
- Не повторять B3.2/quiesce/`from_bytes`-код до чтения транспорта (§6).
- Не делать H2/H3/tile-pool/ASurface до go Шага 0 (GCH4-NEXTSTEPS §1.2).
- Не обещать 120 fps на Moto в 0.5.9 — честный статус «known issue с 0-code дискриминаторами + S-фикс после матрицы».

---

## 4. Что уже исключено (с основаниями — не повторять) и чего не хватает

### 4.1. Исключено (проверено, не гипотеза)
1. **Tiles/scratch/spans/full-damage/straight-all** (RV2OFF:25–29, 2B:§1.5) — straight исключает тайловый keying; порча осталась на straight-all → не тайлы.
2. **Shift/band-clip** (SHIFT-OPT, E2) — не лечит Moto (5b-3: 0 на Moto; на Tecno не проверен), perf-рычаг, не порча.
3. **present-sync (FIFO, gpu-sync/80, no-wait-semaphore)** — вводная «порча осталась» (MOTO-60HZ:1); на Moto FIFO дефолт — не G57 shared (2a/2b — Tecno-only).
4. **raster-scale-off (0.75 off, full-res)** — вводная «порча осталась» → scaled не единственный путь (M-B1 жив); B3.5 clear scaled уже в 0.5.8 (FINAL:28) → M-B2 закрыт релизом (проверить).
5. **no-clip / inline-clip-local** — Tecno лечит, Moto нет (DIAG-NOCLIP:17–18, INLINE-CLIP-LOCAL:15–21) → клипы не Moto-механизм.
6. **glyph-quad-nomatrix / glyph-direct / glyph-replay / no-textblob / no-lcd** (GLYPH-*/NOBLOB-*) — свежий blob, без LCD, без кэша, reject→oldpath — порча осталась на обоих путях → **не кэш/не LCD/не геометрия quad**; общий знаменатель — SkiaPainter glyph-path (M-A) + композиционный слой (M-B).
7. **`painted_frame` translation-only (6A)** — RT-DIAG=0 на wiki/tenlux/Moto/Tecno → закрыт.
8. **force_dark / window_server placement (N4)** — структурно нет геометрии; «цветные rects» закрыты app-light/app-dark дискриминатором.
9. **W3 snap / W4 drag/Home-End** — wiki/tenlux не используют scroll-snap; drag — не симптом флинга.
10. **R1-каденция 60↔120** — на Moto refresh постоянно 120 (6B-T3:1/4) → не активен (Tecno-only).
11. **W2b decay / W2a ×3** — time-based флинг (6B:2.2-3); ×3 не в пути скролла (6B-W2-W3:13–16) → закрыты.
12. **landscape-hybrid rejected>24 / raster_scale 0.75 гейты** — отдельная задача (не порча, fps), W2B-6A §3.
13. **B3.2 LCD-key** — откатан (регрессия без выигрыша, q4:96–105).
14. **B2-opt#1 (single-origin/zero-alloc/cap-256)** — измерено 0 (IMPROVEMENTS:48–59).
15. **quiesce Skia-flush** — нельзя (Mali-краш, 2B:3.4-3).
16. **Tecno 120 (vkQueuePresentKHR 26–31 мс)** — **другой механизм** (GCH4-059: «на Moto — порча, не блокировка»; TECNO-120 §5b: сам вызов блокирует на G57; на Moto presentCall 1.26 мс — 6B:42). Не путать.

### 4.2. Чего не хватает (файлы/строки/логи — §6 чтения, не пересказ)
1. **`tiles.rs` 1–1080** — tile key: входит ли `raster_scale`/scroll-offset в ключ (stale-serving «тот же ключ при другом содержимом» = «повторяющаяся строка из прошлого кадра» — 2B:5.1-1); `record_spans` write path; `held_part_of_cell` 1287–1307. **Не прочитан никем** (2B:5.1).
2. **`presenting/mod.rs` 650–1880** — `damage_for_present_frame`/`queue_present_frame`/present scheduling: где кадровый цикл решает «показать»; `presents_next_frame_in_full` (359 — когда выставляется; если при скролле не выставляется, damage остаётся частичным → M-B1 работает даже при «full repaint» флаге). **Не прочитан** (2B:5.2).
3. **`layers.rs` 2565–2810/3020–3410** — подтвердить M-B1: `damage_rect` при straight = НЕ raster_rect (3274–3279 gated на `tile_full_damage`, не на straight); `replay_into`/`replay_display_list` per-command flush (194) — кто дёргает между тайлами. **Частично прочитан** (2B:5.3).
4. **`SkiaPainter.cpp`/`.h` + `DisplayListRasterCache`** — P-A точки (2B:3.1), eviction 250 мс/64 MiB (375), key u64 без size (1.3.5 — коллизия при скролле). **Прочитан целиком (2B), но `raster_perf_stats_enabled` syscall — не читал.**
5. **Кадровый цикл (ConnectionFromPresentation/Rust FFI)** — где вызываются `begin_frame`/`flush_and_present`/`submit_frame` относительно `end_painting`: если `flush_and_present` вызывается ДО `end_painting` вложенного paint — блиты в очереди НЕ в surface к моменту present → «пропущенные блоки» (2B:5.7 — вариант 1h, дёшево проверить в T1-B: `gpu-sync` не поможет, поможет `no-batched-blits`).
6. **EGL-обвязка D2 fd-источник** (`import_native_fence_fd` — кто даёт fd, приходит ли ПОСЛЕ `submit_frame` → fence no-op → «случайные цветные блоки» при переиспользовании стора, 2B:3.3-3). **Не читан.**
7. **`visual_context/world_transforms.rs` целиком (N12)** — источник `draw_matrix`/`map_rect_to_root` для 5B:кандидатов 2/3; `presented_scroll_state_snapshot.device_offsets()` (6A:1106/1916/1971/2036) vs `frame.scroll_offsets` (2133–2138). **Не прочитан никем (батч 7 так и не был).**
8. **Транспорт `from_bytes` в проде (N10)** — кто кодирует/декодирует shared memory на Android, где граница кадра; Err-счётчик (0 сборки). **Не прочитан.**
9. **Логи, которых не хватает:** (а) T1–T3 матрица (§2) — 0 сборки, ~30–40 мин; (б) `QUADPLAN-AGG`/`PFRAME`/`VSYNC-SKIPS` вокруг флингов (уже есть формат 6B-T3); (в) `FRAME-COST(present-wait)` p95 на Moto 120 (сравнить с Tecno 22.7 мс — на Moto ожидается ~1–3 мс, если не present-потолок); (г) `DVFS-DIAG` Moto vs Tecno (TECNO-120:42 — Moto tick 3.39 мс, presentCall 1.26 мс — база для сравнения); (д) `gpu-sync.flag` A/B на Moto 120 (вводная «не лечит» — но без T1-связки; переснять).

---

## 5. План на 0.5.9: входить / known issue / обход — оценка, go/no-go

### 5.1. Фаза 0 — B0-гейты (0 сборки, ~1 день, один человек, lb-msaa не нужен)
1. **T1–T5 матрица** (§2) на Moto 0.5.8 — 4 прогона × 6 флингов + 2 лога, ~30–40 мин. Разделяет M-A/M-B без кода.
2. **T6 eviction-лог** (если T1–T3 не разделили) — 10 мин.
3. **T7/T8** — 60-Гц контроль (уже снят) + каденция (уже снят, 6B-T3) — подтвердить рамку.
4. **Проверить, что B3.5 clear-scaled реально в 0.5.8** (FINAL:28 — да, `83c2f49bfcd`) → M-B2 закрыт релизом; если нет — O1 (S).
5. **Чтение-прогон (батч 7, так и не был):** `tiles.rs` 1–1080 (tile key — M-B1 stale-serving), `presenting/mod.rs` 650–1880 (present scheduling — M-B1 damage при скролле), `layers.rs` 2565–2810 (straight damage-clip), кадровый цикл (5.7), EGL D2 fd (3.3-3), `world_transforms.rs` (N12 — не 120, но гейт для 5B:кандидатов), `from_bytes` транспорт (N10 — Err-счётчик 0 сборки). ~4–6 ч чтения.

**Выход фазы 0:** `GCH4-059-MOTO120-B0-GATES.md` — T1–T6 с вердиктом «M-A/M-B подтверждён/закрыт», чтение-прогон с якорями. Без него M-код не начинать.

### 5.2. Фаза 1 — S-коды (после гейтов, ~1–2 дня, коммиты по одному + A/B)
1. **P-A** — три flush-точки (2B:3.1) + A/B Moto wiki fast-scroll флаг OFF, quad-plan ≥118 fps, tenlux x500 pixel-diff, 0 крашей. Закрывает M-A1-дыры.
2. **P-B** — warn semaphore-null + SUBOPTIMAL-retry (2B:819–821/1139) — диагностика M-A3 на каждом кадре.
3. **M-B1 (если T1 ушёл)** — damage=raster_rect для straight-ветки (2B:O8) + `tile-full-damage` по умолчанию при скролле (флаг существует) — L, корректность.
4. **#3 эпоха scroll-table/reuse_world_transforms** (не зависит от гейтов, S, образец keyboard:92–94) — не Moto-120, но correctness-гейт 0.5.9 (GCH4-059 §2 row 3).

### 5.3. Фаза 2 — M-коды (только по подтверждённым гейтам, ~1 день)
5. **M-A3 (если T2 ушёл):** submit kYes гейтом `gpu-compositor-active` (флаг есть) — не «всегда» (perf G57). Fence для обычного кадра (D2-механика на swapchain-путь) — M, только после T2.
6. **N13 tile_keys (если T4-лог показал scroll не в ключе)** — M, hot path, отдельный коммит + A/B.

### 5.4. Go/no-go критерии (для владельца)
- **GO (в 0.5.9):** фаза 0 разделила M-A/M-B (T1–T3 дали «ушло» хотя бы на одном рычаге) → фаза 1 S-фикс (P-A + P-B) + M-B1/M-A3 по гейту. Ожидание: «120 Гц чисто на wiki fast-scroll» (6 флингов, screencap dark_frac <0.05, 0 крашей, quad-plan fps ≥118, tenlux x500 не хуже). Оценка: **2–3 дня** (фаза 0 1 день + фаза 1 1–2 дня + фаза 2 1 день только по гейту).
- **NO-GO (known issue в 0.5.9):** матрица не разделила (T1–T3 все «осталось») → не кодировать вслепую; оставить known issue с подтверждённым обходом **60 Гц (проверено чисто, MOTO-60HZ:8–10)** + открыть трек «Moto 120: неразделённый M-A/M-B» с фазой 0 как обязательным предусловием. Честно: «120 на Moto не обещаем в 0.5.9; 60 Гц чисто — обход есть; 120 — после матрицы».
- **Не входить в 0.5.9:** tile-pool/H2/H3/ASurface/dirty-default-ON/present-режимы на Moto/B3.2/quiesce/`from_bytes`-код до чтения транспорта (§3.5).

### 5.5. Оценка времени (один разработчик класса q4-jit, инкрементальные билды)
- Фаза 0 (0 сборки): **~1 день** (матрица 30–40 мин + чтение-прогон 4–6 ч + отчёт).
- Фаза 1 (S-коды): **1–2 дня** (P-A 1–2 ч + A/B; P-B 0.5 ч; M-B1 L 0.5–1 день только по гейту; #3 эпоха S 0.5–1 день).
- Фаза 2 (M-коды): **~1 день** только по подтверждённым гейтам (M-A3 submit-гейт/fence; N13 tile_keys).
- Итого до go/no-go: **2–3 дня**; до «120 чисто» (если GO): **3–4 дня** с приёмкой (Moto wiki/tenlux/x500/landscape pixel-diff/память 5 мин/0 крашей).
- Риск-фактор: если T1–T3 не разделили — стоп-код, known issue, 0 дней на код (фаза 0 уже потрачена, это и есть цена решения).

---

## 6. Сводка для владельца (6–10 строк)

- **Moto 120 — два бага, не один:** «битые глифы» = SkiaPainter batched-blits (M-A: три прямые draw-точки без flush + eviction-потеря + present без fence при submit kNo); «полосы/повтор строк/белые блоки» = damage-clip при straight-композите (M-B1, scaled без clear уже закрыт B3.5 в 0.5.8). 60 Гц чисто — не «частота виновата», а окно 8.3 мс не прощает то, что 16.6 мс маскирует.
- **Уже исключено (не повторять):** тайлы/scratch/spans/full-damage/straight-all, shift/band, present-режимы (Moto FIFO), raster-scale-off, no-clip/inline-clip (Tecno-only), glyph-* (кэш/LCD/геометрия — общий знаменатель SkiaPainter glyph-path), `painted_frame` (RT-DIAG=0), force_dark, W2/W3/W4, R1-каденция (Moto 120 стабилен), Tecno-120 (другой механизм — vkQueuePresentKHR 26–31 мс на G57, на Moto 1.26 мс).
- **Решающие тесты (0 сборки, ~30–40 мин):** T1 `tile-full-damage`+`tile-straight-all` (M-B1), T2 `gpu-sync` (M-A3), T3 `no-batched-blits` в связке T1 (M-A1), T4 semaphore-null лог (M-A3), T5 `raster-scale-off` в связке (M-B2 остаток), T6 eviction miss-лог (M-A2). Матрица разделяет M-A/M-B без кода.
- **Минимальный фикс (S, 1–2 ч, только после матрицы):** P-A — три `flush_batched_blits()` (2B:3.1 diff'ы готовы) + warn semaphore-null + SUBOPTIMAL-retry. M-B1 (если T1 ушёл) — damage=raster_rect для straight-ветки (L, корректность). M-A3 (если T2 ушёл) — submit kYes гейтом `gpu-compositor-active`, fence для обычного кадра — M, только по гейту.
- **0.5.9:** входить как known issue + фаза 0 (0 сборки, ~1 день) + S-фикс по гейту (1–2 дня). **Не обещать 120 в 0.5.9** — честный статус: 60 Гц чисто (обход проверен), 120 — после матрицы T1–T3. GO: матрица разделила → 2–3 дня до «120 чисто wiki fast-scroll». NO-GO: матрица не разделила → стоп-код, known issue с обходом 60 Гц, трек «Moto 120» с фазой 0 как предусловием.
- **Что не делать:** не чинить 120 тайлингом/dirty/quad-plan (perf-треки, не порча; dirty OFF в 0.5.8), не трогать present-режимы на Moto, не повторять B3.2/quiesce/`from_bytes`-код до чтения транспорта, не делать H2/H3/tile-pool/ASurface до go Шага 0.
- **Чего не хватает (чтение, не код):** `tiles.rs` 1–1080 (tile key — M-B1 stale-serving), `presenting/mod.rs` 650–1880 (present scheduling/damage при скролле), `layers.rs` 2565–2810 (straight damage-clip), кадровый цикл (flush_and_present vs end_painting порядок — вариант 1h), EGL D2 fd-источник, `world_transforms.rs` (N12), `from_bytes` транспорт (N10, Err-счётчик 0 сборки). ~4–6 ч чтения — фаза 0.
- **Дискриминатор симптомов (держать в голове):** «текст чистый + белые блоки» (NOBLOB) → M-B (композит), не M-A; «битые глифы/тёмные полосы поверх текста» (GLYPH-DIRECT, свежий blob) → M-A (SkiaPainter glyph-path), не M-B. Вводная «полосы + битые глифы + белые листы» = смесь M-A + M-B — поэтому один рычаг не убирает всё, матрица 2×2 обязательна.
- **Оценка:** фаза 0 — 1 день (0 сборки); фаза 1 — 1–2 дня (S); фаза 2 — 1 день (M, только по гейту). Итого 2–4 дня до go/no-go, 3–4 дня до «120 чисто» при GO. При NO-GO — 0 дней на код, known issue + обход 60 Гц.
- **Единственный уже проверенный обход для владельца прямо сейчас:** `peak/min_refresh_rate 60` на Moto — чисто даже без inline-clip-фикса (MOTO-60HZ:8–10). Не фикс, но снимает симптом на время расследования. Вернуть 120/120 после теста.

---

*Ничего не изменено в коде/репо/устройствах. Единственный артефакт — этот файл (`release-058/GCH4-059-MOTO120-ANALYSIS-aistudio.md`).*