# DIRTY-RASTER-PLAN — грязный рендер на растре для Limes (dirty/clip/tiles на уровне raster/стора)

**Дата:** 27.12.2026, 20:05–20:40 VLAT · **Автор:** q4-jit-dev · **Статус:** только план (кода/устройств не трогал). Опирается на: `SCROLL-SHIFT-MVP.md` (мой аудит), `ASURFACE-120-RESULT.md` §6–§8b, `TECNO-120-DIAG.md`, `120HZ-SMOOTHNESS-PLAN.md`, `GCH4-GPU-TILES-{aistudio,cloud}.md`, `GCH4-FRAME-PRESENT-{aistudio,cloud}.md`, `5B3-{PARTIAL,RASTER,OPT,LOAD,WARM,DVFS}.md`, `0.57-SCROLL-RECON.md`, код кандидата `feat/vc53-i32-q1`/`feat/vc53-scroll-shift` и веток `feat/asurface-vc53` (v3e/v3f/v3g).

---

## 0. Executive summary

1. **Диагноз (замер, не гипотеза):** на Tecno KL7 (Mali-G57 MC2) кадр tenlux стоит **35–40 мс gpuSync**, из них **~30 мс — Skia-растр page-стора 1336×2585 (full-frame)**; пайплайн/AHB/слой/light-страница — **4.6–5.1 мс**. `presentCall` 26–31 мс на базе — это **ожидание GPU тяжёлого кадра**, а не свойство swapchain: при уменьшенном растре (v3e/v3f) `presentCall` падает до **148–155 мкс p50**, кадр 24–32 → **0.6–2.6 мс p50**, `LBSwap fps` 21–29 → **47–90**; v3g (масштаб только root-стора) скорости не дал → **бутылочное горло — именно растр page-стора**, а не root-композитинг/презентация.
2. **Значит, dirty raster должен резать сам растр page-стора: clip полосы / тайлы / dirty-регионы + overlay-lane для fixed/sticky/WebGL/video.** Клип scroll-shift'а на блите AHB→swapchain (прототип 5b-3) растр не сокращает — это подтверждено аудитом (`SCROLL-SHIFT-MVP.md` §2.3): painter рисует страницу в AHB-стор до `flush`, клип живёт на swapchain/scaled-канвасе.
3. **Рекомендуемая последовательность:** (0) довести raster-scale **AHB-стора** (v3f: page/root 0.5–0.67 → 60–90 fps по цифрам, но битая вёрстка на Tecno — блокирующий предусловие, чинит msaa-dev); (1) **MVP-1: store-level band-shift для скролла** — pre-paint хук: сдвиг содержимого page-стора на фактическую delta (из Rust, мой хук `1ac102d07c4`) + клип полосы на канвасе стора → SkiaPainter рисует только полосу; ожидание 30 → **3–6 мс** (полоса 4–17% + 2 полных блита истории/сдвига); (2) **MVP-2: tile-cache grid** 512×256/256×256 (пул AHB ~24–32 слота, LRU по расстоянию до viewport, generation per tab, ключ включает scale) — повторный скролл/возврат не растеризует; (3) **dirty из Rust** (в presenting уже есть `FrameDamage`/`StoreDamage`/`repaint_rect`/`layer_update_for` — проверить, что при скролле damage не «весь viewport»; иначе dirty только для DOM/анимаций); (4) **overlay-lane** (fixed/sticky/анимации/WebGL/video/canvas — второй проход в экранных координатах, не сдвигается); (5) прогрев/идл-префетч, pipeline cache, тюнинг scale (0.5/0.67/0.75); (6) приёмка/стабильность.
   **Отдельная экспериментальная ветка (владелец хочет попробовать): гибрид «CPU рисует текст / GPU композитит»** — CPU-воркеры растрируют текстовые тайлы (Skia CPU, glyph cache), GPU — картинки/фон/блендинг/масштабирование, композит GPU/Skia; не вместо band/tiles, а поверх tile-кэша. Честный мини-эксперимент **E-hybrid** (30–60 мин): CPU-растр текстового тайла 512×256/256×256 vs GPU-растр того же тайла + upload/латентность/параллелизм. Старый «CPU-fallback» (полный кадр, raster-off, black screen) не показателен; тезис GigaChat Cloud «CPU-тайлы+GPU-композит — нет (2.6 Мп ≫30 мс)» — про **полный кадр**, а не про тайлы/текст. Детали — §3A.
4. **Презентацию не трогаем:** swapchain shared-continuous на лёгком кадре держит 60–90 fps (v3f). **ASurface-слой НЕ обязателен** (в отличие от вывода GCH4-FRAME-PRESENT/aistudio/cloud): single-AHB слой нестабилен (mali-cmar SIGABRT/SIGSEGV на обоих устройствах), fence-export на G57 не работает; ASurface — отдельный опциональный трек на потом (если понадобится 120+ / убрать остаточный present-p95).
5. **Оценки (один разработчик класса 5b-3, инкрементальные билды):** MVP-1 band-shift — **0.5–1 день** (после фикса v3f-раскладки); tile pool + сборка — **2–3 дня**; dirty-протокол — **1–2 дня**; overlay-lane — **1–2 дня**; прогрев/полировка/приёмка — **1–1.5 дня**. Итого **~6–9 рабочих дней** до «60 fps на tenlux + Moto-контроль без регрессий», из них **первые 2–4 часа** — решающие эксперименты (E1–E5, §9), которые могут отменить/сократить половину. **Гибрид «CPU-текст / GPU-композит»** (владелец хочет попробовать) — отдельная экспериментальная ветка: **E-hybrid 0.5–1 ч** решает, идти ли в **+4–7 дней** (§3A); не вместо band/tiles, а поверх tile-кэша.
6. **Первый эксперимент (15–30 мин после v3g):** в `CompositorState::begin_painting` временно клипнуть page-стор на полосу (например, нижние 10%) при сохранении всего остального кода → замерить gpuSync/кадр. Если 30 → ~3–5 мс — area-bound/clip работает, MVP-1 жизнеспособен; если нет — draw/shader-bound → другой дизайн (band mode/меньше draw, scale 0.5). Второй — залогировать `FrameDamage.rect_in_raster_device_pixels`/`repaint_rect` на скролл-кадре (решает судьбу dirty-фазы).

---

## 1. Факты-основание (только замеры; источник в скобках)

### 1.1. Где 30 мс (Tecno KL7, Mali-G57 MC2, 60→120→60 в скролле, vc53-i32-q1)

| Метрика (tenlux, скролл, p50) | Значение | Источник |
|---|---|---|
| `gpuSync(kYes)` полного кадра (ASurface v2f, слой) | **34 998–40 158 мкс** | ASURFACE §7 |
| `light.html` (16 блоков) | **4 631–5 130 мкс** → пайплайн/AHB/слой ≈5 мс | ASURFACE §7 |
| `gpuSync` + `ahb-no-cpu-read` | 33 548→28 283 (−8…−16%); цвет ок (mean 31.7) | ASURFACE §7 |
| `gpuSync` + `raster-scale=0.5` (только swapchain-blit) | 35 018–38 904 — **не влияет**: AHB-стор полный | ASURFACE §7 |
| `gpuSync` + пин 120 (`frame-rate.flag=120`) | 35 409–40 824 — не помогает | ASURFACE §7 |
| `presentCall` база (swapchain shared, waitSem on) | **30 945 мкс** (p95 47 541); FIFO/MAILBOX хуже (33–50 мс/кадр, ~19 fps) | TECNO-120 §3/§1 |
| `no-wait-semaphore` / FIFO images=10 / raster-blit 0.5 | presentCall 30–31 мс — **не двигают** | TECNO-120 §4 |
| **v3e/v3f: raster-scale AHB-стора** (page 668×1293, root 540×1164 при 0.5) | `presentCall p50` **155–2035 мкс** (p95 6–13 мс), кадр **0.6–2.6 мс p50**, `LBSwap fps` **47–90** | ASURFACE §8a |
| v3g: масштаб только root/presented-стора, page 1:1 | `presentCall` 33 184 мкс, `LBSwap` 22–27 — **как база** → bottleneck = page-стор | ASURFACE §8b |
| Moto G76 (FIFO), tenlux | 8.32–8.36 мс median, x500 ~104; presentCall ~1.0–1.3 мс; не GPU-bound | 120HZ-PLAN §0, TECNO §1 |

**Вывод:**

- **~30 мс = Skia-растр page-стора 1336×2585 full-frame.** Всё остальное (пайплайн, AHB, компоновка, present на swapchain) — единицы мс, и на лёгком кадре презентация дёшева.
- **«presentCall 26–31 мс» — не свойство swapchain**, а backpressure тяжёлого GPU-кадра: как только растр уменьшен (v3e/v3f), presentCall → 0.15–2 мс. Это опровергает тезис GCH4-FRAME-PRESENT «нужен ASurface/AHB-слой, иначе 60 не будет».
- **raster-scale, доведённый до AHB-стора, уже даёт цифры 60–90 fps** (0.5 стабильнее: p95 6–7 мс; 0.67 — p95 13–17 мс на границе). Но **картинка на Tecno битая** (обрезка ~25% справа, поверх текста мелкий блок) → v3c–v3g — это незакрытый баг координат page→root для scaled-стора (несколько путей композитинга: `surface_draw_surface`, `SkiaPainter::draw_surface`, `draw_composited_context`, `publish_stores`/`ImageForRust`/`draw_image`). **Это блокирующий предусловие для любого dirty-raster MVP** — пока scaled-стор не рисует корректно, непонятно, что именно клипим/тайлим.
- **scroll-shift прототип** (5b-3): клип полосы на блите store→scaled/swapchain; растр страницы в стор — полный. На Moto 0 эффекта (не GPU-bound), на Tecno не проверялся, но по коду эффект ограничен стоимостью блита, не 30 мс растра.
- **Moto (G76) — контроль регрессий, не цель:** x500 ≥104, scroll 8.3, Q1/p4 не хуже. На Moto тяжёлые кадры тоже бывают (first-exposure), но steady не GPU-bound; scroll-shift/тайлы там обязаны быть OFF или не хуже (правило vc48: shared/фичи — только Mali-G57).

### 1.2. Что уже есть в кандидате (код `737ae94214e` / `feat/vc53-scroll-shift` @`1ac102d07c4`)

| Что | Где | Значение для плана |
|---|---|---|
| **Scroll offset из Rust** (мой коммит) | `Services/Compositor/Rust/src/presenting/mod.rs`: `publish_scroll_shift_actual_offset` в `replay_with_scroll_offsets` → `compositor_scroll_shift_actual_offset_um()`/`_actual_sticky()`; C++ `AndroidHardwareBufferSurface.cpp:1610+` | Фактическая delta скролла (viewport-скроллер из `CompositorScrollTable`, device px) — основа MVP-1; sticky-флаг — консервативный fallback. Уже компилируется (cargo check + NDK syntax-check), на устройстве не проверялось. |
| **Pre-paint клип уже возможен** | `TargetState`/`PaintingSurface::clipped(rect)`/`with_target_state` (`surfaces/painting_surface.rs:68,104,109`); `CompositorState::begin_painting` (`CompositorState.cpp:1189`) → `SkiaPainter` (`SkiaPainter.cpp:107`, `start_canvas` :127–136: `resetMatrix(); clipIRect(clip_bounds)`); `raster_state.clipped(damaged_rect)` уже используется в `layers.rs:2883` | Клип полосы/тайла на канвасе стора — механизм существует; нужно только выставить его до пейнта (см. §2.1). |
| **Rasterize-в-тайл/регион уже есть в SkiaPainter** | `SkiaPainter::canvas_at_start_of_raster(raster_size, scale, translation)` (:138), `paint_raster(*tile_surface, …, tile_content)` (:799, :1955); Rust `TileRaster`, `paint_command_with_tile` (`raster_host.rs`) | Не изобретать: тайловый растр (clip+translate в отдельную поверхность) уже написан для upstream-слоёв. Можно переиспользовать для page-тайлов. |
| **Tile-инфраструктура upstream** | `Services/Compositor/Rust/src/presenting/tiles.rs` (1489 строк: пул тайлов, content hash, spare surfaces), `tile_keying.rs`, `Libraries/LibCompositing/Rust/src/display_list/tiles.rs` (`TILE_WIDTH=1024`, `TILE_HEIGHT=512`, border 1), `display_list/tile_keys.rs` (`ContentHash`, `TileCoverage`) | Идеи/инварианты (content-hash, покрытие, пул «spare» поверхностей) брать; но код завязан на `WindowServer` (реализации только `core_animation` macOS и `direct_composition` Windows; на Android `WindowServer` нет → `window_server_shows_layers=false`, путь straight). **Просто «включить тайлы» нельзя** — для Android нужен свой путь (C++/presenting), можно переиспользуя `paint_raster`/`TileCoverage`. |
| **Damage/dirty в presenting уже считается** | `presenting/damage.rs`: `FrameDamage { rect_in_raster_device_pixels, layers }` (:106), `StoreDamage::take(bitmap_id, frame_damage, store_rect)` (:58), `frame_damage_for` (:160–235) — `repaints_everything` / `layer_update.damage_grown_over_what_composited_effects_read(overlay_damage ∪ stale_rect)`; в `presenting/mod.rs:1383–1408` `store_damage.take(...)` → `repaint_rect` → `composite_frame_from_layers(..., repaint_rect, …)` | **Ключевая неизвестность:** какой `rect_in_raster_device_pixels`/`repaint_rect` приходит на scroll-кадре (full viewport или полосы)? Если full — dirty-сигнал от Rust для скролла ничего не даёт (нужен shift/тайлы); если частичный — использовать. **Замерить/залогировать первым (E3).** |
| **Overlay-пасс уже отдельный** | `PaintingResources::{Page, Overlays}`, `paint_overlays` (`layers.rs`), `ScreenOverlay`s/`overlay_painter_resources`; `SkiaPainter::paint_scrollbar` (:232) + хук `note_scrollbar_gutter` | База для overlay-lane: скроллбар/каретка уже отдельно; fixed/sticky/анимации/WebGL/video — пока в page-списке. |
| **AHB-стор** | `BackingStoreFactory.cpp:34–57` → `Gfx::PaintingSurface::create_with_android_hardware_buffer` (`PaintingSurface.cpp:311`), zero-copy VkImage, без CPU_READ; лог `AHB-STORE … 1336×2542/2585`; v3f: scaled AHB page 668×1293 | Формат/путь готовы; MVP-1 работает с этим же стором. |
| **Swapchain-путь** | `AndroidHardwareBufferSurface.cpp`: `SwapchainSurface::begin_frame` (:1502), scaled surface (`m_scaled_surface`, 0.75 по умолчанию; `RASTER-AUTO`), `flush_and_present` (:1755+), history (:1864–1905), blit scaled→swapchain | Презентация = shared-continuous (Mali-G57) / FIFO (Moto); в MVP не меняется. |
| **Флаг-паттерн** | `scroll-shift.flag` (default OFF, `diag_flag_exists`), `raster-scale.flag`, `perf-stats.flag`, `waitgpu-trace.flag`; образец нулевых накладных без флага | Новые флаги: `tiles.flag`/`dirty-raster.flag` default OFF; OFF = 1:1 база. |

---

## 2. Целевая архитектура dirty raster

### 2.1. Три независимых механизма (их сейчас склеивает «полный кадр каждый тик»)

1. **Растеризация** — что и куда рисует SkiaPainter (сейчас: page-стор целиком 1336×2585 в AHB на каждый кадр).
2. **Композиция** — сборка кадра из готового (сейчас: `flush()` блитит весь стор в scaled/swapchain-канвас; затем scaled→swapchain).
3. **Презентация** — swapchain shared-continuous (Mali-G57) / FIFO (Moto). **Не трогаем**: на лёгком кадре 148–155 мкс p50, 60–90 fps достижимы. ASurface-слой — отдельный опциональный трек (нестабилен на single-AHB; fence-export на G57 отсутствует; API31 backpressure на A11 недоступен).

Dirty raster меняет (1) и (2); (3) остаётся swapchain. Цель: **в типичном scroll-кадре растеризовать 4–17% площади (полоса) или 1–2 тайла, а не 100%.**

### 2.2. Варианты

| Вариант | Суть | Плюсы | Минусы | Вердикт |
|---|---|---|---|---|
| **A. Store-level band-shift (MVP-1)** | На scroll-кадре: сдвинуть содержимое page-стора на фактическую delta; clip полосы **на канвасе стора** до пейнта; SkiaPainter рисует только полосу; flush блитит стор как обычно | Минимум нового кода; использует готовые стор/историю/offset; 1 полоса = 1–2 draw; ожидание 30→3–6 мс | Работает только для чистого скролла (new content в полосе); fixed/sticky/анимации — fallback; 2 полных блита истории/сдвига (~стоимость измерить); угол субпикселя/шва | **Делать первым** |
| **B. Tile-cache grid (MVP-2)** | Страница хранится сеткой тайлов (512×256 или 256×256 device px) AHB-пул; скролл = сборка видимых тайлов (drawImageRect ×~20–30) + растр только отсутствующих/dirty; LRU по расстоянию, generation, content-hash | Переиспользование при возврате/зуме; dirty-гранулярность; нет «полосы во всю ширину» для точечных изменений; основа для 120 | Больше кода (пул/map/сборка/evict); цена draw-вызова на G57 неизвестна; 30 draw/кадр — риск; сложнее с z-order/анимациями | **После A** (или сразу вместо A, если A не даст) |
| **C. Гибрид (рекомендация)** | A для «чистого» scroll-кадра (самый частый и самый дорогой случай); B для dirty/DOM/reuse/зум; overlay-lane для fixed/sticky/анимаций/WebGL/video; общий пул/сборка | Покрывает все случаи; A быстро даёт 60 fps на tenlux-скролле; B дожимает | Два пути = больше тестов | **Целевая** |
| **D. Async raster на CPU-воркерах + GPU composite (полный кадр)** | Растр тайлов/кадра на пуле CPU-потоков (Skia CPU), upload в GPU, композит GPU | Знакомо по Chrome/FF | На G57 CPU-растр **полного кадра** 2.6 Мп ≫30 мс; UI уже 8.4 мс инвалидации; CPU-подготовка кадра 0.06–0.5 мс — пайплайн GPU-bound; CPU-тайлы *добавляют* upload/память. GPU-растр Skia (Ganesh) уже асинхронен в очередь GPU | **Не основной путь для полного кадра.** CPU — fallback растеризатора при отказе AHB/GPU; «async» = idle-прогрев тайлов + pipeline cache (GPU-очередь) |
| **D′. Гибрид: CPU-растр текстовых тайлов + GPU-растр картинок/фона + GPU-композит** (владелец хочет попробовать) | Тайл/слой выбирает растеризатор: текстовые тайлы — CPU-воркеры (Skia CPU glyph cache → bitmap/AHB → upload/текстура), картинки/фон/градиенты/эффекты — GPU-растр (как сейчас), сборка — GPU/Skia | Skia CPU силён в тексте (glyph cache, быстрые пути), GPU — в картинках/блендинге/масштабировании; CPU-воркеры работают параллельно с GPU-растром → потенциально latency-hiding и меньше GPU-нагрузки на текстовых страницах; **параллелизм CPU+GPU** — главный аргумент, а не «CPU быстрее GPU» | Требует tile-инфраструктуры (пул, ключи, сборка) + классификатор тайлов + upload (AHB CPU_WRITE / staging→VkImage / Skia texture upload) + sync/латентность; CPU-растр может быть медленнее GPU на пиксель; нагрев/батарея; сложность тестов | **Экспериментальная ветка — не вместо, а поверх tile-кэша.** Сначала E-hybrid (замер 30–60 мин), потом решать. Детально — §3A |
| E. Damage-only без shift | Каждый скролл-кадр — ре-растр viewport/damage | Проще | Если damage при скролле = весь viewport (проверить! E3) — 0 выигрыша; даже с полосами — полный растр полосы без кэша | **Только как часть C** |

### 2.3. Как встроить в renderer-v2 / SkiaPainter / Compositor / WebContent / scroll table

**Поток данных (MVP-1, вариант A):**

```
Rust presenting (compositor_core_vsync, один поток)
  frame_inputs: presented_scroll_state_snapshot, viewport_rect, overlays
  ├─ publish actual offset + sticky (уже есть: 1ac102d07c4)            [до env.raster.paint]
  ├─ env.raster.paint(context, target=page store, Page, …) ──► C++ begin_painting(store, target_state, resources)
  │       ├─ [MVP-1] если scroll-shift enabled & delta валидна:
  │       │     shift store: history → store (drawImage 0,−shiftPx, kSrc)
  │       │     clip store canvas: band = [H−s, H] (вниз) / [0, s] (вверх) (+2px) ∪ gutter скроллбара
  │       │     (save/restore: клип снять после пейнта — урок 5b-3 ghost!)
  │       ├─ SkiaPainter(store, canvas_at_start_of(target_state), …) рисует — реально только полосу
  │       └─ end_painting(): restore клипа; при необходимости — обновить историю (или в flush)
  ├─ env.raster.flush(store) → PaintingSurface::flush(): (теперь блит стора в scaled/swapchain — полный, без shift-логики)
  └─ flush_and_present(): scaled→swapchain (как сейчас); present
```

*Ключевое:* решение о сдвиге принимается **до** пейнта (в `begin_painting`), а не в `begin_frame` (после пейнта, как в прототипе). Offset к этому моменту уже опубликован моим хуком (вызов в начале `replay_with_scroll_offsets`). `target_state`/`clipped()` и `SkiaPainter::start_canvas` уже умеют clip; `paint_raster`/`canvas_at_start_of_raster` — для тайлов.

**MVP-2 (тайлы):** тот же pre-paint слой, но вместо «история+полоса» — на кадр собирается список видимых `TileKey` (из `scroll offset`, `viewport`, `scale`), отсутствующие/dirty тайлы растеризуются через `SkiaPainter::paint_raster` в AHB-слоты (clip+translation = rect тайла), готовые — `drawImageRect` в выходной канвас (scaled/root AHB или swapchain) в порядке z; затем overlays.

---

## 3. MVP-1: store-level band-shift (детальный дизайн)

### 3.1. Что делаем

1. **Состояние** (в `SwapchainSurface`/новом `StoreScrollShift` в `AndroidHardwareBufferSurface.cpp/.h` или `CompositorState`): `m_store_history` (SkSurfaces::RenderTarget размера page-стора в его physical px), `m_store_history_valid`, `m_store_history_w/h/scale`; `m_last_painted_offset_um` (device px, уже есть в прототипе), `m_residual_um`, `m_last_shift_um`, `m_last_shift_time`.
2. **`CompositorState::begin_painting`** (только `resources==PaintingResources::Page`, только AHB-стор страницы; не overlays/слои/небольшие поверхности):
   - `off = compositor_scroll_shift_actual_offset_um()` (device px; `i64::MIN` = нет), `sticky = …actual_sticky()`.
   - `delta = off − m_last_painted_offset_um`; условия shift: history valid (тот же w/h/scale), `off`/`last` валидны, `!sticky`, `delta != 0`, `|delta| ≤ maxDelta` (420/тюнинг), gap <150 мс, то же направление. Иначе — full frame (и `m_last_painted_offset_um = off`).
   - `shift_px = llround((delta + residual)/1000 · surface_scale)` (в physical px стора; при v3f scale=0.5/0.67 — учесть `surface_paint_scale` — **не путать logical/device**, урок v3c–v3f).
   - **Сдвиг стора:** `c = store.canvas()`; `auto hist = m_store_history->makeImageSnapshot(); c.save(); c.resetMatrix(); c.drawImage(hist, 0, −shift_px, kSrc, nearest); c.restore();` (или самоснапшот стора — см. §3.3).
   - **Клип:** `c.save()` (запомнить save-count); `c.clipIRect(band ∪ gutter)` в physical px стора (band = `[Hs−s, Hs]` вниз / `[0, s]` вверх, +2 px запас; gutter — из `s_sb_x_um`/`s_sb_opacity_milli`, как в прототипе).
   - `SkiaPainter` создаётся после этого → `start_canvas` делает `resetMatrix(); clipIRect(full)` — **пересечение с нашим клипом сохраняется** (важно: `clip_bounds` в `TargetState` должен быть в тех же px; если v3f передаёт логические — clip в его координатах, см. риск).
   - В `end_painting`/`flush`: `restore` клипа (save-count) — **обязательно**, иначе ghost (5b-3 §2 — уже ловили persist-клип).
3. **История:** после того как кадр отрисован (в `PaintingSurface::flush` перед/после блита, либо в конце `begin_painting`-цепочки) — `store snapshot → m_store_history` (drawImageRect 1:1 kSrc + flush). При full-frame — история тоже обновляется (это будущий «прошлый кадр»). При смене размера/масштаба/стора — `m_store_history_valid=false` → следующий кадр full, затем история пересоздаётся.
4. **Прототипный swapchain-clip/history отключаем** для MVP-1 (новый путь заменяет `begin_frame`-логику; старый код — под отдельным legacy-флагом или удалить). `scroll-shift.flag` (или новый `dirty-raster.flag`) — default OFF; OFF = байт-в-байт база.

### 3.2. Почему это должно снять 30 мс

- Растр страницы: SkiaPainter рисует только полосу (4–17% площади, 1–2 draw) → при area-bound модели (v3e/v3f: 0.5 → 4× быстрее; light 5 мс) ожидание **~1–5 мс** вместо 30.
- Добавляются: 2 полных блита стора (history→store сдвиг + store→history копия; на G57 3.4 Мп @0.5 = 0.85 Мп → доли мс–2 мс; на full-res 3.4 Мп → измерить) + band-блит в scaled/swapchain (уже есть в flush) + present (0.15–2 мс).
- Суммарно ожидание кадра: **~4–8 мс** при 0.5 → tick < 16.7, `LBSwap` ≥60 (60–90). На full-res (1.0) полоса 4–17% = 10–40% растра → ~6–12 мс; без scale 0.5/0.67 60 fps под вопросом (замер).

### 3.3. Открытые вопросы MVP-1 (решаются быстрыми экспериментами §9)

- **Стоимость 2 полных блитов** (история→стор, стор→история) vs экономия растра: если дорого — (а) самоснапшот стора `store.makeImageSnapshot()` → `drawImage` в тот же стор (COW-риск/цена — замерить), (б) history = scaled copy (0.5), (в) не копировать историю каждый кадр, а держать 2 стора и менять роли.
- **Clip persistence/ghost:** save/restore; `SkiaPainter::start_canvas` делает `resetMatrix+clipIRect` — проверить, что он не сбрасывает наш clip (clipIRect = intersect) и что после `restore` полный кадр чист.
- **Координаты:** band/clip в physical px стора; при scaled сторе (v3f) `TargetState`/`canvas_at_start` может быть в logical×scale — синхронизировать с `surface_paint_scale` (это же место, где сейчас баг v3f).
- **Скроллбар:** гуттер берётся из `s_sb_*` (значения прошлого кадра — как в прототипе); проверить, что при скрытии/появлении скроллбара нет смаза (fallback при смене opacity?).
- **sticky/fixed/анимации:** sticky → Rust-флаг → fallback (уже в `1ac102d07c4`); fixed — пока gap (не включать на страницах с fixed); анимации — gap; WebGL/video/canvas — на страницах с ними fallback full (или overlay-lane, §5).

---

## 3A. Гибридный вариант: CPU рисует текст, GPU композитит (экспериментальная ветка, владелец хочет попробовать)

**Рамка (честно):** это **не замена** store-level band-clip (MVP-1) и tile-cache (MVP-2), а **дополнение поверх tile-кэша**. Старый «CPU-fallback» (raster-off, полный кадр, black screen) не показателен — он был кривой/полнокадровый. Тезис GigaChat Cloud «CPU-тайлы + GPU-композит — нет (2.6 Мп ≫30 мс)» относится к **полному кадру** (CPU-растр всего viewport), а не к **тайлу/тексту**: тайл 512×256 — это 131k px (3.8% кадра), 256×256 — 65k px (1.9%). **Гипотеза:** Skia CPU силён в тексте (glyph cache, быстрые пути, аналитическое AA), GPU — в картинках/фоне/блендинге/масштабировании; если текстовый тайл на CPU-ядре (плюс upload) стоит меньше, чем GPU-растр того же тайла, — CPU-воркеры могут растрировать текстовые тайлы **параллельно** с GPU-растром картинок, скрывая латентность и разгружая GPU. Это надо **мерить**, а не верить.

### 3A.1. Арифметика-ориентир (для дизайна E-hybrid)

- Сейчас GPU-растр полного page-стора = **~30 мс** (1336×2585 ≈ 3.45 Мп) → **≈8.7 нс/px** (линейная модель «area-bound» подтверждена v3e/v3f: 0.5 scale → 4× меньше пикселей → кадр ~1–2.6 мс).
- В той же модели: тайл 512×256 ≈ **1.1 мс** GPU; 256×256 ≈ **0.57 мс** GPU. Т.е. «текстовый тайл на CPU» должен укладываться примерно в **≤1 мс на воркер** (включая upload ≤0.2–0.3 мс), чтобы выигрывать у GPU; если CPU-тайл ≥ GPU-тайла — выигрыш только в **параллелизме** (CPU-воркеры делают текст, пока GPU занят картинками/фоном) и в разгрузке GPU (меньше пикселей через GPU-растр → меньше gpuSync).
- Косвенно в пользу CPU-текста: на G57 полный GPU-кадр 30 мс при 8.7 нс/px — это дороже, чем типичный GPU-растр «простого» пикселя; текстовые страницы (tenlux/статьи) — кандидат на CPU-текст. Но **прямых замеров CPU-растра текстовых тайлов на Tecno нет** — их и даёт E-hybrid.
- **Сначала E-hybrid (30–60 мин), потом решать**, вкладываться ли в гибрид (3–5 дней) — см. §3A.4.

### 3A.2. Архитектура гибрида

**Классификация тайлов (кто какой растеризатор):**
- `RasterKind::{TextOnly, ImageLike, Mixed, Volatile}` на тайл (или слой): 
  - **TextOnly → CPU:** в тайле только текстовые раны (glyph runs), простые прямоугольники/бордеры/фоны-цветом; нет изображений/градиентов/фильтров/сложных путей/масок.
  - **ImageLike → GPU:** `draw_image`/`draw_image_rect`/`draw_image_quad`, `draw_surface`/composited contexts, градиенты, фильтры/тени/бленды, сложные пути/клипы, видео/WebGL/canvas.
  - **Mixed → GPU** (MVP) или CPU, если текстовая площадь >~60–70% (порог тюнинговать); в будущем — под-тайлы/двухпроходно (фон GPU, текст CPU поверх — но это уже +overdraw и sync; не в MVP).
  - **Volatile → overlay-lane/GPU-каждый-кадр** (fixed/sticky/анимации/WebGL/video/canvas) — как в §5, в CPU-кэш не кладём.
- **Откуда классификация:** display list summary / `TileKeying` (`tile_keying.rs`, `TileCoverage`, `ContentHash`) уже знает команды/ран-ы на тайл; признак «есть текст / есть image/surface/effect» можно взять из summary (`display_list.storage().summary()` — `canvas_ids`, `video_sink_handles` уже есть; нужны счётчики text-runs/images на тайл — небольшая добавка в `TileCoverage`/`KeyedTile` или проход по командам, пересекающим тайл). Для первого эксперимента: классификация эвристикой по странице/слою (tenlux = текстовая) или по числу text-runs/images в тайле.

**Кто растеризует:**
- **CPU-воркеры:** пул N = 2–4 потоков (производительные ядра; `nproc`/`/proc/cpuinfo` на Tecno — уточнить; не UI-поток, приоритет normal/background). Каждый воркер:
  - своя CPU-поверхность `SkSurface` RGBA8 premul (512×256; 256×256 — по E4/E-hybrid), `SkiaPainter`-реплей тайла с `TargetState` = clip(tile) + translation(−tile origin) (тот же `replay_display_list`/`SkiaPainter`, что сейчас для GPU-тайлов, но target = CPU-bitmap);
  - общий read-only DisplayList (Arc/снапшот), `FontMgr`/glyph cache (Skia strike cache потокобезопасен; LCD-текст: `allows_lcd_text` — сравнить качество CPU vs GPU скриншотом; на CPU текст обычно grayscale/LCD-AA — проверить совпадение);
  - выход: `SkBitmap`/пиксели + atomic ready/флаг (или `std::promise`), время растра в лог.
- **GPU-тайлы:** как сейчас/в MVP-2 — `SkiaPainter::paint_raster` в AHB-слот (или band-shift).
- **⚠ Главный архитектурный барьер:** текущий реплей — **однопоточный Rust**: `replay_display_list`/`replay_with_scroll_offsets` вызывают `env.raster.paint` → C++ `CompositorState::begin_painting` (общие `m_painting_context_ids`, `m_painting_resources_stack`, `SkiaPainter` leak до `end_painting`), `Rc`/`RefCell` в presenting. **Нельзя просто позвать реплей из воркер-потока.** Варианты (по возрастанию объёма):
  1. **E-hybrid (замер):** CPU-растр тайла синхронно в том же потоке композитора (или отдельным CPU-`PaintingSurface` через тот же `env.raster.paint` — target=CPU bitmap; замерить wall-time `end_painting`/пиксели; без параллелизма) → даёт цену CPU-тайла и upload. Затем — CPU full-frame (переключить стор на CPU-битмап через `create_with_size`/`wrap_bitmap`) для порядка величины и проверки, что старый «raster-off» не показателен.
  2. **Worker-safe raster host (для настоящего гибрида):** новый FFI-вход `compositor_core_raster_tile_cpu(...)`/`RasterHost` для воркеров: реплей в чистом CPU-контексте (свой `SkiaPainter`/writer, без `CompositorState::m_painting_*`; только immutable inputs: DisplayList snapshot, FrameInputs-снапшот, target rect, scale) → `SkBitmap`. Оценка: +2–3 дня (FFI + потокобезопасность `Rc`→`Arc`/снапшоты, отдельный `PainterResources`, тесты). В `tile_keying.rs` уже есть фоновый `StackPreparationTask` (Arc/Mutex) — паттерн есть, но это keying, не реплей.
  3. **Альтернатива:** CPU-растр тайлов в **отдельном процессе/сервисе** (как FontServer?) — не для MVP.

**Форматы, пул, upload:**
- Тайлы: RGBA8 premul (sRGB как AHB-путь). GPU-тайлы — AHB без CPU_READ (как сейчас). CPU-тайлы:
  - **(a) Skia lazy upload (проще всего для MVP):** CPU `SkBitmap` → `SkImages::RasterFromBitmap`/`SkImage::MakeFromBitmap` → `drawImage` в GPU-канвас сборки; затем закэшировать как текстуру (`SkImage::makeTextureImage(context)`/`TextureFromImage`, `GrDirectContext` context) — иначе upload каждый кадр (дорого). Замерить: первый upload vs кэш.
  - **(b) staging → VkImage:** `VkBuffer` (HOST_VISIBLE|COHERENT) → `vkCmdCopyBufferToImage` в tile-VkImage в очереди композитора (+barrier); 512 KB на 512×256 (256 KB на 256×256); упорядочено очередью → **не нужен cross-client fence**. Рекомендуемый путь для реального гибрида (если (a) не кэшируется/Skia тормозит).
  - **(c) AHB с CPU_WRITE:** `AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN`, `lock/write/unlock`, импорт как текстура. Плюс: без копии. Риски: CPU-запись в AHB может быть медленной/uncached, lock-контеншн, а главное — **синхронизация с GPU-чтением** (на G57 нет надёжного fence-export): нельзя писать в слот, пока GPU его читает → отдельные слоты/ожидание очереди. Для MVP гибрида — не первый выбор; замерить в E-hybrid как вариант.
- **Пул/кэш:** тот же `TileCache` (MVP-2): слоты 24–32, ключ `{tile_x,tile_y,scale_q15,generation}` + `kind`; CPU-тайлы и GPU-тайлы могут жить в одном пуле (разные классы слотов) или в двух пулах (CPU staging/AHB_CPU_WRITE + GPU AHB); `content_hash` — переиспользование; LRU по расстоянию; generation per tab. Память: tiles 6–8 МБ + staging N×(0.5–1) МБ + (если AHB_CPU_WRITE) слоты ~0.5 МБ ×N; history/сторы как в §3/§4.
- **Async/латентность:** воркеры растрируют тайлы **заранее** (видимая полоса/следующая +1..+2, dirty) и **не блокируют** горячий путь: сборка берёт готовые CPU-тайлы; не готов — предыдущий тайл/фон/полный кадр-fallback. Цель: тайл готов к следующему кадру (≤16.7 мс; 2–4 воркера × 1–3 тайла/кадр). Приоритет: видимая полоса → +1..+2 → dirty; отмена/понижение приоритета при реверсе/новом скролле (эпоха/поколение запроса).
- **Sync:** CPU-воркер: готовность через atomic/condvar; upload — только после готовности (и только в потоке композитора/очереди); GPU-порядок — очередь композитора; AHB_CPU_WRITE — отдельные слоты + «GPU освободил слот» (по завершению очереди/onComplete), не в горячем пути.

**Интеграция (файлы):** `presenting/tile_keying.rs`/`TileCoverage` (+`RasterKind` из summary), новый `TileRasterPool` (C++/Rust, рядом с `presenting/tiles.rs` или отдельный `tile_raster.rs`), FFI `raster_host.rs`/`ffi.rs` (worker-safe CPU replay), `CompositorState` (upload/copy в очередь), `SkiaPainter` (CPU-путь реплея — тот же `SkiaPainter` на CPU `Gfx::PaintingSurface::wrap_bitmap`/`create_with_size`), `AndroidHardwareBufferSurface`/`BackingStoreFactory` (слоты/upload). UI/WebContent — без изменений (классификация на стороне presenting, где DisplayList summary).

### 3A.3. Этапы и оценка гибрида (после/параллельно MVP-2)

| Этап | Что | Оценка | Go | No-go |
|---|---|---|---|---|
| **E-hybrid** | §3A.4: CPU-растр текстового тайла (синхронно) + upload + сравнение с GPU-тайлом; CPU full-frame для порядка величины | 0.5–1 ч (+мини-патч) | CPU text tile + upload ≤ ~0.7× GPU tile (или заметно дешевле по gpuSync), картинка/текст не хуже | CPU-тайл ≥ GPU-тайла и upload дорог → гибрид не нужен, остаёмся на GPU-тайлах/band |
| **H1: классификатор + CPU-путь реплея** | `RasterKind` из summary/TileCoverage; CPU-растр тайла через `wrap_bitmap`/CPU-surface (в том же потоке для начала); `tiles-cpu-text.flag` (default OFF, A/B) | 1–2 дня | На tenlux текстовые тайлы реально рисуются CPU; качество/цвет совпадают (pixel-diff) | Если реплей в CPU-таргет ломает LCD-текст/цвет → сравнить/отключить LCD или отказаться |
| **H2: worker-safe raster host + пул воркеров** | FFI/потокобезопасный реплей (снапшоты Arc, свой painter/writer), N=2–4 воркера, очередь тайлов, отмена по эпохе; upload (a)/(b) | 2–3 дня | 2–4 CPU-тайла готовы за кадр; латентность скрыта; gpuSync не растёт; 0 гонок/крашей | Если плумбинг >3 дней без выигрыша → ограничиться CPU-растром полосы в том же потоке (без воркеров) |
| **H3: интеграция в tile-кэш/сборку + приёмка** | CPU-тайлы в общем `TileCache`, prefetch +1..+2, A/B GPU-only vs hybrid, замеры/скриншоты/нагрев | 1–2 дня | GPU-only → hybrid на tenlux: gpuSync −20–40% и/или fps +10–20% при том же качестве; Moto не хуже; 0 крашей | Не даёт измеримого выигрыша → оставить код за флагом/убрать, идти GPU-тайлами |

**Итого гибрид:** E-hybrid 0.5–1 ч (решает), затем **~4–7 дней** до приёмки; можно вести параллельно с MVP-2 после MVP-1 (нужен tile-кэш). Если E-hybrid покажет, что CPU-тайл дороже GPU-тайла — не тратить дни (оставить как задокументированный отрицательный результат).

### 3A.4. E-hybrid — минимальный go/no-go (что и чем мерить первым)

**Цель:** получить 4 числа на Tecno (и Moto-контроль): **(1)** CPU-растр текстового тайла 512×256 и 256×256 (мс, p50/p95, один поток; затем 2/4 потока), **(2)** GPU-растр того же тайла (мс; или оценка из E4/area — лучше прямо), **(3)** upload/латентность (CPU→GPU: `makeTextureImage`/drawImage/staging copy/AHB CPU_WRITE — мс на тайл), **(4)** картинка/текст: pixel-diff CPU vs GPU тайла + скрин tenlux (шрифты/AA/цвет), и **gpuSync/кадр** в сборе (CPU-тайлы + GPU-картинки) vs GPU-only.

**Чем (минимум кода, debug-режим):**
- **CPU-растр тайла:** в `replay_with_scroll_offsets`/отдельной ветке `presenting`: при `tiles-bench.flag` растрировать выбранный прямоугольник (например, тайл с текстом tenlux) в CPU-поверхность (`Gfx::PaintingSurface::create_with_size`/bitmap store) тем же `SkiaPainter`/`replay_display_list` с `TargetState` clip(tile)+translation; замерить `end_painting`/wall (`MonotonicTime`), вернуть время в лог `CPU-TILE: …`. (Тот же путь — `env.raster.paint(target=CPU store)`; без воркеров.)
- **CPU full-frame (для порядка):** `tiles-bench.flag=full` — target = CPU bitmap весь viewport; время; сравнить с «30 мс GPU» и убедиться, что старый raster-off не показателен.
- **GPU-тайл:** тем же `paint_raster`/`TargetState clipped(tile)` в AHB-слот (или взять из E4: полный кадр vs 1 тайл); замерить.
- **Upload:** CPU `SkBitmap` → `SkImage` → `makeTextureImage(context)`/`drawImage` в GPU-канвас: замерить первый upload и повторный (кэш); staging→VkImage — если (a) медленно; AHB CPU_WRITE — опционально.
- **Параллелизм:** 2/4 CPU-потока в отдельном микробенче (можно вне реплея — просто Skia CPU-растр заготовленного Picture/тайлов; для реального реплея — H2); оценить суммарную пропускную способность (тайлов/с) и нагрев (температура/частота — `dumpsys thermalservice`/`/sys/class/thermal`).
- **Качество:** CPU-текст vs GPU-текст: pixel-diff тайла (AA/LCD/субпиксель), цвет (sRGB), полупрозрачность; скрин tenlux с гибридом vs GPU-only.

**Критерии (go для гибрида):**
- CPU-растр текстового тайла (512×256, 1 поток) ≤ **~1 мс** p50 (или ≤0.7× GPU-тайла) и upload ≤ **0.3 мс**; при 2–4 потоках — ≥2–3 тайла за 16.7 мс;
- CPU vs GPU картинка: pixel-diff мал (как 0.093 held/after; текст без «жирности»/цветной каймы; LCD/grayscale — допустимо, если не хуже);
- В сборе: gpuSync/кадр падает заметно (цель ≤8–10 мс), или fps +10–20% при том же качестве; нагрев/частота не хуже базы; memory +≤2–4 МБ;
- No-go: CPU-тайл ≥1.5–2 мс или upload ≥0.5–1 мс/тайл; либо текст заметно хуже; либо выигрыш <5% — тогда GPU-тайлы/band, гибрид отложить.

### 3A.5. Риски гибрида

1. **Thread-safety реплея** (Rc/RefCell, общий `CompositorState::m_painting_*`, `FfiRasterPainter`) — главный барьер; worker-safe FFI/снапшоты ≈2–3 дня; без этого «гибрид» = синхронный CPU-растр в потоке композитора (может не успеть/не дать выигрыша).
2. **CPU-растр может быть медленнее GPU на пиксель** (особенно фон/градиенты/большие шрифты) → классификация должна быть консервативной (только текстовые тайлы); мерить per-tile.
3. **Upload/латентность:** Skia lazy upload каждый кадр (без кэша texture) убьёт выигрыш; `makeTextureImage`/staging — замерить; AHB CPU_WRITE — риск медленной записи/контеншна и sync с GPU-чтением (нет fence на G57) → staging→VkImage в очереди безопаснее.
4. **Качество текста:** LCD-AA/субпиксельное сглаживание на CPU vs GPU, гамма/цвет, полупрозрачность; сравнивать скриншотами/pixel-diff; при расхождении — grayscale/настройки `allows_lcd_text`.
5. **Нагрев/батарея/частота:** CPU-воркеры на big-ядрах при длительном скролле → троттлинг; 10-мин тест + температура; ограничить N=2; приоритет ниже UI.
6. **Память:** staging/AHB_CPU_WRITE слоты + CPU-битмапы; бюджет ≤ +2–4 МБ; освобождать после upload.
7. **Сложность/сроки:** гибрид добавляет классификатор, пул воркеров, upload, кэш текстур — риск расползания; делать только за флагом (`tiles-cpu-text.flag` OFF), после E-hybrid и MVP-2; при отрицательном результате — зафиксировать и закрыть.
8. **Moto:** CPU-растр там может быть не хуже/лучше, но Moto не цель; гибрид не должен ломать x500/8.3 (WebGL — volatile/GPU); флаг OFF на Moto.

---

## 4. MVP-2: tile-cache grid (после/вместо A)

- **Сетка:** 512×256 device px (3 колонки × ~10 рядов ≈ 30 видимых тайлов при 1080×2436) vs 256×256 (≈ 75 тайлов, лучше dirty-гранулярность) vs band-режим (полоса во всю ширину: 10 draw, dirty = вся ширина). Решение — замером (E4): цена 1 полного vs N маленьких drawImageRect на G57. Upstream-константы: `TILE_WIDTH=1024, TILE_HEIGHT=512` (другой масштаб; можно взять 512×256/1024×256 — тест).
- **Пул:** ~24–32 слота AHB 512×256 RGBA8 (≈6–8 МБ) + frame store (root/swapchain). Формат RGBA8, usage GPU_SAMPLED|GPU_COLOR_OUTPUT, **без CPU_READ** (замер −16%/+25–45%; цвет ок). AHB-аллокации — лениво/idle, не в горячем пути (один поток композитора).
- **Ключ:** `{tile_x, tile_y, scale_q15, generation}` (+ content hash — идея upstream `ContentHash`/`TileCoverage`: переиспользовать тайл, если хэш содержимого совпал). `generation++` на навигацию/смену страницы/зум/scale (per-tab, не глобальный).
- **Eviction:** по расстоянию до viewport (дальше — раньше), при равенстве LRU; `used ≤ N`; нехватка → evict + при >1 отсутствующей полосе — full-frame fallback (никогда не показывать неинициализированный AHB).
- **Растр тайла:** `SkiaPainter::paint_raster(*tile_surface, canvas_at_start_of_raster(tile_size, scale, −tile_origin), …)` (готовый механизм upstream) либо `with_target_state(clipped(tile_rect) + translation)` — клип+трансляция. Приоритет: видимая полоса → +1/+2 экрана idle → LRU-fill.
- **Сборка:** видимые тайлы `drawImageRect` в scaled/root AHB-канвас (или swapchain) в z-порядке; субпиксельный остаток `m_residual_um` (как 5b-3) + `kLinear` на граничных тайлах + запас 1–2 px против швов; overdraw не растёт (каждый тайл — 1 раз).
- **Прогрев:** idle-проход растрирует следующую полосу(+1..+2) в свободные слоты; персистентный Vulkan pipeline cache (проверить, что Ganesh позволяет; `pipeline-cache.flag` уже есть в 5b-3 warm). Первый скролл после 30 с простоя: 25–50 → ~5 мс (5B3-LOAD §A).
- **Когда тайлы, а не band:** dirty-обновления (DOM/стили/анимации), повторный скролл/возврат к ранее виденному, изменение viewport; чистый scroll — можно band (A) как самый дешёвый.
- **Memory pressure:** `onTrimMemory`/AHB fail → пул=0, generation++, full-frame fallback.

---

## 5. Overlay-lane (fixed/sticky/анимации/WebGL/video/canvas)

- Fixed/sticky/трансформированные анимацией/WebGL/video/canvas **не сдвигаются** вместе с контентом — их нельзя класть в сдвигаемую историю/тайлы. Решение: **второй проход поверх сборки в экранных координатах** (как `paint_overlays`/`PaintingResources::Overlays` уже отдельно для скроллбара/каретки): page-тайлы/band → overlay-проход (fixed/sticky/анимации/вложенные контексты/видео) → present.
- MVP-0: **консервативный fallback** — если в кадре есть sticky (`actual_sticky`, уже есть) / fixed / активные анимации / WebGL / video → full-frame. Для tenlux (fixed/sticky=0, без WebGL/video в скролле) — путь ON; x500 (WebGL) — fallback/без изменений.
- MVP-2+: детект из Rust (`visual_context`: `SpatialData::Sticky`, `RasterSpaceAnchorKind::Viewport`/viewport-anchored planes — `space_is_a_viewport_anchored_plane` (`layers.rs:692`), активные `visual_animations`, `canvas_ids`/`video_sink_handles` из `display_list.summary()`), маска volatile-слоёв; overlay-контент растеризуется каждый кадр в экранных координатах (или в отдельные слоты) — «никогда не сдвигается».
- Риск: полный overlay-проход поверх = второй full-frame растр, если volatile-контента много → тогда fallback full frame (как сейчас). Дёшево, только если overlay локальны (шапка/скроллбар).

---

## 6. Dirty tracking из Rust

- **Уже есть:** `FrameDamage` (`rect_in_raster_device_pixels`), `StoreDamage::take(→repaint_rect)`, `frame_damage_for` → `layer_update_for` (`layer_update.damage_grown_over_what_composited_effects_read(overlay_damage ∪ stale_rect)`), `repaints_everything` (при смене viewport/clear/lcd/анимациях/`raster_to_frame`), `TileKeying`/`TileKeyingAttempt` (`tile_keying.rs`), `DIAG TILE-*` логи. `composite_frame_from_layers` уже принимает `repaint_rect` и клипует `raster_state.clipped(...)` — **частичный ре-растр в upstream-пути уже есть**.
- **Что проверить (E3):** на scroll-кадре `FrameDamage.rect_in_raster_device_pixels`/`repaint_rect` — full viewport или полосы? На DOM-изменении — какой rect? На анимации? Логи: `PERF: frames=30 damage_us=… raster_us=… composite_us=…` уже есть (diag), плюс добавить в лог размеры rect'ов.
- **Если scroll damage = full viewport** (ожидаемо: контент «переехал»): dirty от Rust полезен только для non-scroll (DOM/стили/анимации) — тогда scroll-выигрыш даёт только shift/тайлы (A/B), а dirty-фаза нужна для «грязных» обновлений и для `tiles_dirtied ≤2`.
- **Если scroll damage частичный/полосы:** можно сразу использовать `damage_rect` как dirty-полосу (проще band-shift!) — проверить в E3 в первую очередь.
- **Протокол (если нужен):** не через Intent UI, а напрямую Rust→C++ (как мой offset-хук): в `presenting` перед пейнтом публиковать `(damage_rect, delta, scale, volatile_mask)` в атомики/структуру, C++ читает в `begin_painting`; либо `env.raster.paint` уже несёт `target_state.clip_bounds` — для dirty-области можно просто выставлять `clipped(damage_rect)` (upstream так и делает для straight-слоёв). UI/JNI не трогаем (UI-канал `raster_scroll_pos` остаётся только fallback'ом).
- **Ограничение:** per-rect damage list из layout — в кандидате `FrameDamage` один прямоугольник (union) + layer damage; для «dirty из Rust» на первом этапе достаточно одного rect'а (union) → dirty-тайлы = пересечение с сеткой.

---

## 7. Что именно менять (файлы/классы/потоки/форматы/память/синхронизация/API30+)

| Компонент | Файлы/классы (кандидат) | Что меняем | Оценка |
|---|---|---|---|
| **Rust presenting** | `Services/Compositor/Rust/src/presenting/{mod.rs,damage.rs,layers.rs,tiles.rs,tile_keying.rs}`; `frame_inputs.rs`; `surfaces/painting_surface.rs`; `raster_host.rs`; `ffi.rs`; `Libraries/LibCompositing/Rust/src/display_list/{tiles.rs,tile_keys.rs,replay}`; `visual_context/*` | offset+sticky (готово); pre-paint публикация damage/delta/volatile (расширить мой хук); клип полосы/тайла через `TargetState`/`with_target_state(clipped)`; переиспользовать `paint_raster`/`TileCoverage`/`ContentHash`; (позже) per-tile dirty set | 1–2 дня |
| **C++ compositor** | `Services/Compositor/CompositorState.cpp` (`begin_painting` :1189, `end_painting`, `canvas_at_start_of` :1179, `begin_staged_rasterization` :1425), `CompositorState.h`; `AndroidHardwareBufferSurface.cpp/.h` (store history/shift/clip, `begin_frame` :1502, `flush_and_present` :1755, scaled blit); `PaintingSurface.cpp/.h` (`create_with_android_hardware_buffer` :311, `flush` :560, `canvas()`, `surface_paint_scale`); `SkiaPainter.cpp/.h` (`start_canvas` :127, `draw_surface` :412, `draw_composited_context` :396, `paint_scrollbar` :232, `paint_raster` :799/1955); `BackingStoreFactory.cpp` | MVP-1: store shift+clip в `begin_painting`/`end_painting` + история; MVP-2: tile pool/compositor (можно в `AndroidHardwareBufferSurface` рядом с scaled-канвасом или новый `TileCompositor`); починить scaled-пути v3f (page→root) — блокер | MVP-1 0.5–1 день; tiles +2–3 дня |
| **JNI/UI** | `UI/Android/.../CompositorService.kt/.cpp`, `LadybirdActivity.kt` | **не трогаем** для MVP (offset теперь из Rust; `raster_scroll_pos`/`raster_scroll` — legacy fallback/для прототипа); новые флаги через `files/` (`dirty-raster.flag`, `tiles.flag`), scale — `raster-scale.flag` (уже); опционально `tile_state` Intent — не нужен, Rust→C++ напрямую | 0–2 ч |
| **WebContent/LibWeb** | `Libraries/LibWeb/Rust/src/painting/*`, `render_state/*`, `visual_context/*` | По возможности не трогать: damage/scroll уже в `FrameInputs`; для overlay-маски — использовать существующие `visual_animations`, `canvas_ids`/`video_sink_handles`, `SpatialData::Sticky`, `AnchorScrollShift`/RasterSpace-анкеры; при необходимости — маленький флаг «есть fixed в viewport» | 0–0.5 дня |
| **Форматы/память** | — | Page/root AHB: RGBA8/R8G8B8A8_UNORM, sRGB как сейчас, **без CPU_READ**; history = размер page-стора (full 1336×2585 ≈ 13.8 МБ; 0.5 — 668×1293 ≈ 3.5 МБ); tile pool 24–32×512×256 ≈ 6–8 МБ; frame store/swapchain как сейчас; бюджет ≤ ~30 МБ на слой; `onTrimMemory` → сброс | — |
| **Потоки/синхронизация** | — | Композитор — **один поток** (`compositor_core_vsync`), без блокирующих аллокаций/dequeue/waitIdle в горячем пути; Skia Ganesh submit асинхронен; `flushAndSubmit(kYes)` только там, где уже (ASurface); на swapchain — как сейчас (present с waitSemaphore); AHB-fence к SF не нужен (стор не уходит в слой); for MVP не вводить CPU-воркеры | — |
| **API 30+** | — | AHB API26, ASurfaceControl API29 (не используем в MVP), `setEnableBackPressure` API31 — не нужен; `vkGetFenceFdKHR` на G57 отсутствует — не завязываться; `ANativeWindow_setFrameRate` API30 — опционально (пин 120) | — |

---

## 8. Этапы, оценки, go/no-go

| Этап | Что | Оценка | Go | No-go / поворот |
|---|---|---|---|---|
| **E0. Предусловие: v3f layout fix** | Довести raster-scale AHB-стора (0.5/0.67) до корректной вёрстки на Tecno: найти все пути page→root композитинга scaled-стора (v3g debug-логи: `surface_draw_surface`, `SkiaPainter::draw_surface`, `draw_composited_context`, `publish_stores`/`ImageForRust`/`draw_image`); проверить скриншоты 0.5/0.67 на Tecno, 0 крашей; Moto-контроль | уже в работе (msaa) | Скрин tenlux корректен на 0.5 (и 0.67), `LBSwap` 60–90, 0 крашей | Если scaled-стор не удаётся сделать корректным за разумное время → dirty raster только на full-res (выигрыш меньше; сначала band-shift 15–25%?) |
| **E1. Эксперименты (0.5–1 ч)** | E2 clip-полосы на сторе (замер area-bound/clip), E3 damage-rect на скролле, E4 цена N drawImageRect, E5 цена history-блитов/самоснапшота | 0.5–1 ч | — | — |
| **MVP-1: store band-shift** | §3: offset из Rust (готово), pre-paint shift+clip, история, restore, логи `STORE-SHIFT: shifted/fallback/band=% rust=… sticky=…`; флаг default OFF | 0.5–1 день | tenlux 0.5 (или 0.67): кадр p50 ≤8 мс, tick <16.7, LBSwap ≥60; held==after mean_abs ≤0.1; clamp/флинг/реверс/пауза/sticky — 0 артефактов; Moto x500 ≥104, 8.3; 0 крашей; OFF=база | Если растр полосы >8–10 мс (draw/shader-bound) → band-mode/scale 0.5 обяз.; если 2 блита дороги → self-snapshot/2-стора; если клип не уменьшает gpuSync → не area-bound: kопать draw-call/шейдер (E4) |
| **MVP-2: tile pool** | §4: 24–32 AHB 512×256, ключ+generation, eviction по расстоянию, сборка drawImageRect, растр через `paint_raster`; логи `tiles_used/evicted/dirtied`; флаг `tiles.flag` (A/B band↔grid) | 2–3 дня | hit-rate ≥60% тёплый скролл; растр ≤2 тайла/кадр; сборка ≤3–4 мс (band) / ≤6 мс (grid); gpuSync ≤8–10 мс; швов нет; память ±0 за 10 мин | Если сборка grid >6–8 мс (draw-bound) → band-mode как основной, grid только для dirty |
| **Dirty из Rust** | §6: проверить/использовать `FrameDamage`/`repaint_rect`; dirty-тайлы; DOM-изменение → ≤2 тайла | 1–2 дня | DOM/стиль-изменение: `tiles_dirtied ≤2`; анимация локальна → 1–2 тайла; иначе full-frame | Если damage = full viewport всегда → dirty только для «не-scroll» не даёт; ограничиться scroll+reuse |
| **Overlay-lane** | §5: fixed/sticky/анимации/WebGL/video/canvas; маска из Rust; второй проход; до этого — fallback full-frame | 1–2 дня | Страница с fixed/sticky: overlay не сдвигается (скрин до/после), 0 артефактов; x500 (WebGL) не хуже | Если overlay-проход дорог → fallback full-frame для таких страниц (tenlux-скролл не страдает) |
| **E-hybrid (эксперимент, опц., владелец хочет попробовать)** | §3A.4: CPU-растр текстового тайла 512×256/256×256 vs GPU-растр того же тайла + upload + качество + параллелизм (2–4 потока), на Tecno/Moto | 0.5–1 ч (+мини-патч) | CPU-тайл ≤~1 мс и upload ≤0.3 мс, картинка/текст не хуже, в сборе gpuSync/fps заметно лучше → идём в H1–H3 | CPU-тайл дороже GPU-тайла/upload дорог → гибрид отложить (отрицательный результат, зафиксировать) |
| **H1–H3: гибрид CPU-текст / GPU-композит (опц., после MVP-2)** | §3A: классификатор `RasterKind` (текст→CPU, картинки/фон→GPU, volatile→overlay), worker-safe CPU-реплей + пул N=2–4 воркеров, upload (Skia texture/кэш, staging→VkImage), сборка/кэш/async, `tiles-cpu-text.flag` OFF | 4–7 дней (E-hybrid решает, идти ли) | hybrid vs GPU-only на tenlux: gpuSync −20–40% и/или fps +10–20% при том же качестве/тексте; Moto не хуже; память +≤2–4 МБ; нагрев не хуже | нет измеримого выигрыша / текст хуже / воркеры не окупаются → оставить GPU-тайлы/band, гибрид закрыть |
| **Прогрев/polish** | idle-префетч +1..+2 экрана, pipeline cache (если Ganesh), тюнинг 0.5/0.67/0.75, settle full-res | 1–1.5 дня | первый скролл после 30 с простоя: 25–50 → ~5 мс; fps не деградирует 10 мин | — |
| **Приёмка/регрессии** | §10; OFF=1:1; revert Tecno; Moto-контроль | 0.5–1 день | все критерии §10 | любой no-go по стабильности/качеству → флаг OFF |

**Итого:** MVP-1 — **0.5–1 день** после E0; полный dirty-raster (band + tiles + dirty + overlay + прогрев + приёмка) — **~6–9 рабочих дней**; **гибрид CPU-текст/GPU-композит — +4–7 дней, если E-hybrid даст go** (0.5–1 ч на замер решает). Первые **2–4 часа** (E1 + E-hybrid) дают факты, которые могут отменить/сузить половину.

---

## 9. Что проверить первым (эксперименты, до большого кода)

| # | Эксперимент | Как | Что решает | Время |
|---|---|---|---|---|
| **E1** | v3f layout fix / приёмка scaled-стора | v3e/v3f на Tecno: скрин tenlux (сейчас битый), найти пути композитинга page→root (v3g debug-логи); чинить, пока скрин не станет корректным на 0.5 и 0.67 | Без корректного scaled-стора dirty raster бессмыслен; заодно цифры 60–90 fps | уже идёт |
| **E2** | **Clip-полоса на сторе** (главный) | debug-патч: в `begin_painting` для Page-стора до пейнта `canvas.clipIRect(нижние 10%)` (полный пейнт, без shift) → gpuSync/кадр на Tecno vs база 30 мс | **Area-bound/clip:** 30 → ~3–5 мс ⇒ MVP-1 (band-shift) жизнеспособен. Не изменилось ⇒ draw/shader-bound (тогда E4/band/scale) | 15–30 мин |
| **E3** | **Damage при скролле** | Залогировать `FrameDamage.rect_in_raster_device_pixels`, `repaint_rect`, `layer_update` на scroll-кадре, DOM-изменении, анимации (diag `PERF:…` уже есть) | Есть ли уже частичный dirty от Rust для скролла; нужна ли dirty-фаза и какая | 15 мин (лог) |
| **E4** | **Цена draw-вызовов** | На G57: собрать кадр из (а) 1 полного `drawImage`, (б) 30 маленьких `drawImageRect` той же площади, (в) 10 полос; замерить frame/gpuSync | Band vs grid; бюджет сборки; нужен ли `vkCmdBlitImage` | 20–30 мин |
| **E5** | **История: 2 блита vs self-snapshot** | Замерить full-store draw (3.4/0.85 Мп) на G57; попробовать `store.makeImageSnapshot()` → `drawImage` в тот же стор (COW?) | Как делать shift дёшево; MVP-1 дизайн истории | 20–30 мин |
| **E6** | Moto-контроль | x500 ≥104, scroll 8.3, Q1/p4 не хуже; OFF=1:1 | Регрессии | 20 мин |

**Правило решения:** E2 даёт 30→≤5 мс и E0 (корректный scaled-стор) → MVP-1 в тот же день; E2 не даёт → сначала E4/scale 0.5/band mode, не тратить дни на tile-пул; E3 показывает частичный damage → dirty-полоса вместо/вместе с band.

---

## 10. Критерии приёмки

**Tecno KL7 (tenlux, тёплый скролл, 0.5 scale, `dirty-raster`+`raster-scale` ON):**
- `tick(comp-main)` p50 **< 16.7 мс**, p95 ≤ 24 мс (цель 120 — p50 ≤ 8.3 после прогрева, не обещать);
- `presentCall` p50 **< 2 мс** (на swapchain после v3f уже 0.15–2 мс; рост = протечка/тяжёлый кадр);
- `LBSwap fps` **≥ 60 sustained** (цель 70–90 при 0.5; 47–83 при 0.67);
- gpuSync/кадр p50 **≤ 8–10 мс** (сейчас 35–40);
- `STORE-SHIFT/tiles` логи: shifted ≥ 60–70% scroll-кадров, band 4–17%, `rust=1`, `sticky=0`, fallback только на триггерах;
- **Качество:** held vs after mean_abs **≤ 0.1** (эталон 0.093); 0 призраков/швов/обрезки; fixed/sticky-страница: overlay не сдвигается; поворот/смена вкладки/пауза — корректно; x500 (WebGL) без изменений;
- **Стабильность:** 0 крашей/ANR за 10 мин скролла; meminfo ±0/без роста; `dumpsys` — слой/буферы в норме; нагрев не хуже базы;
- **Moto G76 (контроль):** x500 **≥104**, scroll **8.3**, Q1 ≤42.5, p4 ≤80 (или как база), ON не хуже OFF ≥3 репа; OFF-путь (без флагов) = база 1:1.
- **API 30:** используется только AHB (26) / Skia GPU / swapchain; ASurface/backpressure/fence — не в MVP.

---

## 11. Риски (по убыванию) и что делать

1. **v3f layout bug (scaled page→root) не закрыт** — блокирует всё; root cause в нескольких путях композитинга с логическими/физическими координатами (v3c–v3g показали). Митигация: E0, debug-логи, пиксель-тест на Tecno; до фикса dirty raster не начинать (кроме E2-замера).
2. **Store shift correctness:** persist-клип (ghost — уже ловили в 5b-3), координаты scaled-стора, save/restore; 2 блита истории могут съесть выигрыш (E5). Митигация: save/restore-гигиена, held==after пиксель-тест, E5.
3. **Fixed/sticky/анимации/WebGL/video** в сдвигаемой области — артефакты. Митигация: sticky-флаг (есть), fixed/animations/WebGL — fallback full-frame до overlay-lane; тесты.
4. **Dirty granularity:** scroll damage может быть full viewport (E3) — тогда dirty-фаза не для скролла; не строить на ней MVP-1.
5. **Draw-cost на G57:** 20–30 drawImageRect/кадр могут быть дороги (E4); fallback band-mode (10 draw) / `vkCmdBlitImage`.
6. **Upstream tiles не активны на Android** (WindowServer только macOS/Windows) — нельзя «включить флагом»; писать свой путь (можно переиспользуя `paint_raster`/`TileCoverage`/`ContentHash`).
7. **Память/нагрев:** history (до ~14 МБ full / 3.5 МБ 0.5) + tile pool (6–8 МБ) + сторы; AHB-бюджет; 10-мин тест meminfo; `onTrimMemory`.
8. **Синхронизация/один поток композитора:** никаких блокирующих аллокаций/dequeue/waitIdle в горячем пути; Ganesh submit асинхронен; fence на G57 нет (не завязываться); ASurface single-AHB нестабилен — не тащить в MVP.
9. **Moto-регрессия:** фичи только для Mali-G57 (или OFF на Moto); x500 ≥104, 8.3; Q1/p4.
10. **Объём/срок:** tiles — самый большой кусок; не начинать с полного tile-пула, пока E1/E2 не подтвердят area-bound/clip; MVP-1 даёт быстрый 60-fps результат.
11. **Первый кадр/холодный скролл (first-exposure 25–50 мс)** — scale/полоса не лечат; нужен прогрев/pipeline cache (5B3-LOAD §A) — отдельно, не блокер steady.
12. **Гибрид CPU-текст/GPU-композит (владелец хочет попробовать, §3A):** главный риск — **thread-safety реплея** (`Rc`/`RefCell`, общий `CompositorState::m_painting_*`, `FfiRasterPainter`): воркеры требуют worker-safe FFI/снапшоты (~2–3 дня) либо синхронного CPU-растра в потоке композитора; плюс цена CPU-тайла/upload (Skia lazy upload без кэша текстур убьёт выигрыш), качество LCD-текста (AA/субпиксель/цвет), нагрев big-ядер, память staging/AHB_CPU_WRITE; sync с GPU-чтением без fence на G57. **Сначала E-hybrid (0.5–1 ч), потом код**; при отрицательном результате — зафиксировать и закрыть.

---

## 12. Что берём / отбрасываем из GigaChat-отчётов

| Тезис GigaChat | Вердикт | Почему (замер) |
|---|---|---|
| Диагноз: 30 мс — Skia-растр page-стора, пайплайн ~5 мс; тайлы/клип — правильный рычаг | **Берём** | ASURFACE §7: gpuSync 35–40 vs light 4.6–5.1; v3e/v3f подтверждают |
| «`vkQueuePresentKHR` 26–31 мс — потолок swapchain; нужен ASurface/AHB-слой, иначе 60 не будет» (FRAME-PRESENT §0–§1, TILES §6.1) | **Отбрасываем** | v3e/v3f: при лёгком (scaled) кадре `presentCall` **148–155 мкс p50**, `LBSwap` 47–90; 26–31 мс — GPU-backpressure тяжёлого кадра, не свойство swapchain. ASurface single-AHB нестабилен (mali-cmar на обоих), fence-export на G57 отсутствует; в MVP не нужен |
| «Тайлы не трогают презентацию; трек презентации обязателен параллельно» | **Корректируем** | Презентация на swapchain уже дешёвая; приоритет — растр. ASurface — опциональный трек позже (для 120+/p95) |
| «raster-scale 0.5 не применяется к AHB-стору; gpuSync 35–38.9 не меняется» (TILES §0/§6.1) | **Устарело** | v3e/v3f: применяется (page/root AHB 0.5/0.67) → кадр 0.6–2.6 мс; остался баг раскладки; v3g (root-only) — тупик (22–27 fps) |
| «Единственный путь — ASurfaceControl+AHB v2 (fence+очередь+backpressure+lifecycle)» (FRAME-PRESENT §1/§7) | **Отбрасываем как обязательный** | См. выше; на A11 backpressure API31 недоступен, fence нет; swapchain shared на лёгком кадре держит 60–90 |
| «Тайлы — не новый механизм презентации, а способ сделать кадр дешёвым; страница один раз в тайлы, скролл = композиция» | **Берём** | Совпадает с нашим выводом |
| Tile 512×256 / 256×256, пул 24–32 AHB, ключ (x,y,scale,generation), LRU по расстоянию, content-hash, generation per-tab, no CPU_READ | **Берём** | Разумно; upstream `tiles.rs`/`ContentHash`/`TileCoverage` — идеи; TILE 1024×512 — другой размер (тест) |
| «Dirty-протокол через UI Intent (`raster_tile_state`), offset из Rust» | **Упрощаем** | Offset из Rust уже напрямую (мой хук); dirty — напрямую Rust→C++ (атомики/pre-paint), UI-Intent не нужен; в presenting уже есть `FrameDamage`/`StoreDamage` — использовать |
| «Async raster на CPU-воркерах + GPU composite» как альтернатива/основной путь | **Отбрасываем как основной для полного кадра; гибрид CPU-текст/GPU-композит — экспериментальная ветка (E-hybrid, §3A)** | GPU-bound для полного кадра (CPU-подготовка 0.06–0.5 мс; UI 8.4 мс; CPU-растр 2.6 Мп ≫30 мс); но это про **полный кадр**, а не про тайл/текст (512×256 = 131k px) — гипотеза «CPU-текст + GPU-картинки параллельно» не проверена; E-hybrid даст числа (30–60 мин) |
| «30 drawImageRect на G57 — главный риск; band vs grid решить замером» | **Берём** | E4; при draw-bound — band-mode/`vkCmdBlitImage` |
| «Overlay-lane для fixed/sticky/анимаций/WebGL/video/canvas» | **Берём** | Сначала fallback full-frame (дёшево/безопасно), потом overlay-lane |
| Прогрев + pipeline cache, first-exposure 25–50 мс не лечится площадью | **Берём** | 5B3-LOAD §A; idle-префетч + persistent pipeline cache |
| «Полный WebRender-подход/переписать движок» | **Отбрасываем** | Инкрементально в существующем presenting/SkiaPainter/Compositor; Skia остаётся растеризатором |
| Fence/backpressure/API30-гейты | **Не в MVP** | Актуально только для ASurface-трека (не сейчас); API30: AHB(26)+Skia+swapchain достаточно |
| «Tiles нужно делать на C++/Android, upstream WindowServer-тайлы не активны» | **Наш вывод (дополнение)** | `presenting/tiles.rs` завязан на WindowServer (core_animation/direct_composition); на Android `window_server_shows_layers=false` → свой путь; переиспользовать `paint_raster`/`TileCoverage`/`ContentHash` |

---

## 13. Что не входит / открытые вопросы

- Пиксельная приёмка scaled-стора на Tecno (E0) — в работе у msaa; до неё цифры v3e/v3f — «есть скорость, нет картинки».
- Реальный вклад scroll-shift vs 0 (на Tecno не мерили; по аудиту — только блит).
- `FrameDamage` на скролле (E3) — от него зависит, нужна ли dirty-фаза для скролла или только для DOM.
- Цена draw-вызовов и блитов на G57 (E4/E5).
- 120 Гц: после dirty-raster + 0.5 + band + прогрев возможно steady ~90–120 на tenlux; first-exposure джанк останется без прогрева; обещать 120 — только после замеров.
- WebGL/video/canvas-оверлеи — overlay-lane или fallback; x500 (WebGL 500 инстансов) — отдельный контроль, не ломать.
- A11 (API30) физически нет — гейт в коде (AHB 26), gap зафиксировать.
- ASurface-трек (fence/очередь/lifecycle) — отдельно, не блокер MVP.
- **Гибрид CPU-текст/GPU-композит:** не проверен; **E-hybrid (§3A.4)** — 0.5–1 ч — даёт 4 числа (CPU-тайл, GPU-тайл, upload, качество/нагрев); главный барьер — worker-safe реплей. Старый CPU-fallback (raster-off) не показателен (полный кадр/black screen), а «CPU-тайлы нет» у GigaChat Cloud — про полный кадр 2.6 Мп.

---

## 14. Артефакты и источники

- `release-058/SCROLL-SHIFT-MVP.md` (аудит прототипа: клип на блите, не на растре; offset из Rust — `1ac102d07c4`), `release-058/scrollshift/`; **гибрид CPU-текст/GPU-композит — §3A этого отчёта, E-hybrid §3A.4**.
- `release-058/ASURFACE-120-RESULT.md` §6–§8b (gpuSync 35–40; light 4.6–5.1; v3e/v3f 60–90 fps; v3g root-only — нет скорости), `TECNO-120-DIAG.md` (§1–§4: present-режимы, tick 26 мс, present 22.7 мс), `120HZ-SMOOTHNESS-PLAN.md` (§0–§3).
- `release-058/GCH4-GPU-TILES-aistudio.md`, `GCH4-GPU-TILES-cloud.md` (§2 архитектура, §4 этапы, §6 арифметика, §7 метрики, §10 гейты), `GCH4-FRAME-PRESENT-{aistudio,cloud}.md`, `GCH4-GPU-TILES-BRIEF.md`.
- `release-056/5B3-PARTIAL.md` (§2 held/after 0.093; §3 Moto 0; §4 ограничения), `5B3-RASTER.md` (0.75 default, settle), `5B3-OPT.md` (overdraw≈1, raster-scale 0.75), `5B3-LOAD.md` (first-exposure, idle-прогрев), `0.57-SCROLL-RECON.md`.
- Код (кандидат `737ae94214e` / `1ac102d07c4`): `Services/Compositor/Rust/src/presenting/{mod.rs,damage.rs,layers.rs,tiles.rs,tile_keying.rs}`, `Libraries/LibCompositing/Rust/src/display_list/{tiles.rs,tile_keys.rs,replay}`, `Libraries/LibCompositing/Rust/src/visual_context/*`, `Services/Compositor/{CompositorState.cpp,SkiaPainter.cpp,PaintingSurface.cpp,AndroidHardwareBufferSurface.cpp,BackingStoreFactory.cpp}`, `UI/Android/.../{LadybirdActivity.kt,CompositorService.kt,CompositorService.cpp}`; ветка `feat/asurface-vc53` (v3c–v3g, `lb-msaa`).
- Moto-контроль: `QA-057-GO.md`, `QA-057-RECHECK.md` (x500 ≥104, scroll 8.3, Q1 42.2, p4 75).
