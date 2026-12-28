# IMPROVEMENTS-058-PLAN — что копим к 0.5.8 (1–2 дня, не гоним)

**Статус на 28.12.2026 08:50 VLAT:** 0.5.7 опубликован (live/GH/mirror/docs/IndexNow/VK post 64). 0.5.8 — пауза: копим улучшения 1–2 дня, потом собираем и выпускаем. 0.5.8-кандидат сейчас: std `b18bb475…` 95 635 171 Б vc55/0.5.8 commit `1c33ffd58a7` (0.5.7 + landscape auto-FIFO/recreate); izzy 0.5.8 (vc1046) — черновик. WIP notes/VK — `release-058/wip-058/`.

## A. Уже сделано (в 0.5.7 и/или 0.5.8-кандидате)
- inline-clip-local: клипы в replay → local через inverse(scroll-матрицы) — вылечена порча wiki на G57 (Tecno). 0.5.7.
- landscape: auto-FIFO в landscape (vendor shared-continuous images=1 после поворота показывает только первый кадр) + recreate swapchain при mismatch/SUBOPTIMAL. 0.5.8-кандидат; подтверждено владельцем на Tecno (vc55), портрет 110–114 fps (120Гц ref), landscape 20→8 fps (не оптимизировали).
- rv2off G57-гейт, groove-скроллбар (Classic), shift/dirty opt-in, multi-rect, Q1/p4/int32, DNS и т.д. — в 0.5.7.

## B. В работе / следующие улучшения
### B1. Скроллбар «Минимал» (msaa)
- Classic оставляем как сейчас; добавить третий стиль «Минимал»: канавка 2px + блик 1px ВНУТРИ thumb по центру, без длинной линии; палитра от фона сайта; CSS scrollbar-color уважать; строка/настройка RU/EN; сохраняется; проверить Moto/Tecno пиксельно; Classic не сломан.

### B2. Безопасные оптимизации из ревью (q4-jit; по одной, A/B)
1. planning: кэш `quad_plan_content_hash`/`list_content_hash` (сейчас хеш всех байт чанка каждый кадр).
2. `classify_raster_run`: убрать `to_vec` per record.
3. `effect_content_hash` кэш (полный фильтр per effect per frame).
4. `raster_content_digest` (копия point_bytes → Vec).
5. Skia: порог atlas (1 origin → прямой draw), zero-alloc flush + кэш translate, потолок очереди 256, skip-save при clip==device.
6. compositor: clear scaled surface, force_dark кэш, thumb по live offset, AHB usage без CPU_READ_OFTEN.
Метрики: gpuWait/LBSwap/wiki fast-scroll/tenlux scroll/x500, 0 крашей; A/B до/после.

### B3. Android-надёжность (q4-jit/msaa; после B2 или параллельно по коду)
- `Mutex`/атомики для `DisplayListRasterCache` (3 потока без синхронизации).
- ключи кэша с `rect`/`origin`/`raster_scale` (glyph/raster/rect/image); `text_blob` key.
- `CACHED_PLAN` с ключом viewport/DPR; `device_pixel_ratio` из окна (сейчас 1.0 при старте).
- `clear` в old-replay; `flush_batched_blits` в `push_direct_alpha`; eviction-fallback; `quiesce` с Skia-flush; stride `copy_into_bitmap`; warn на semaphore-null; AHB headroom/usage flags.
- 2B/3B: straight damage-clip=raster_rect, surface-pool/tile-picture cache — после A/B.

### B4. Отдельные баги/исследования
- **«Воблинг»** на Tecno: низ страницы слегка отстаёт при быстром скролле (minor; владелец: «сильно приятнее»). Гипотезы: порядок обновления полос/repaint, band-shift, 60Гц.
- **Moto 120Гц-гонка**: на 60Гц чисто даже без фикса; 120Гц — порча (rv2on/rv2off, gpu-sync не лечит). Обход 60Гц; искать root cause.
- **Landscape fps**: 20→8 fps после поворота (FIFO в landscape; не оптимизировали).
- 120Гц на G76 (Tecno 60Hz).

### B5. Аудит рендера — добить остатки (GigaChat)
- `visual_context/world_transforms.rs` (никто не читал; stale world — кандидаты 5B), остаток `presenting/mod.rs`, транспорт `from_bytes`/shared-memory, `window_server_placement.rs`, `scrollbar_controller` drag 653–1008, `scroll_fling_controller`/`input_event`, `raster_host` полностью, `ContextState::new` (dpr).
- 5A: 5A отчёт; 5B: `GCH4-RENDER-REVIEW-5B-cloud.md`.

## C. Решения/долги
- 0.5.8 = 0.5.7 + landscape + «Минимал» + то, что успеем и проверим (оптимизации/Android-надёжность); staging/notes — WIP, финализировать после состава.
- 0.5.7 известные ограничения: 120Гц Moto, landscape (в 0.5.8 исправлен), «воблинг», izzy/ std.
- Журнал/факты — state.md, отчёты release-058; ownership: msaa — «Минимал»/вобблинг/landscape-fps; q4-jit — оптимизации/Android-надёжность/сборки; q4-qa — QA; GigaChat — аудит остатков.

### B2-q4 status (08:50) — см. `IMPROVEMENTS-058-q4.md`
- Ветка `feat/058-b2-optim` @ `/root/lb-b2` от release-кода `1c33ffd58a7`.
- Разбор кода: (1) `quad_plan_content_hash`/`list_content_hash` **уже кэшированы** (`DisplayListStorage::quad_plan_content_hash` OnceLock, storage.rs:307; введено `07202f728c0`); (3) `effect_content_hash` **уже кэширован** в `TileKeyingOfList` (`effect_content_hashes_by_scope` RefCell, tile_keys.rs:1082/1367); (2) `to_vec` в `classify_raster_run` (quad_plan.rs:1448) и (4) `point_bytes.to_vec()` в `hash_translated_path_bytes` (quad_plan.rs:1352) — подтверждены, но на пути **build плана** (cache miss), не каждый кадр. Следующий шаг: baseline `gpu-diag` → `QUADPLAN-CACHE` hits/misses/build_nanos + gpuWait/LBSwap (wiki fast-scroll, tenlux scroll, x500) → приоритизация; затем Skia/compositor (5)–(8) и B3.
