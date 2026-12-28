# E-HYBRID UPLOAD — что быстрее: staging→VkImage vs TextureFromImage vs drawImage(raster) vs AHB_CPU_WRITE

**Исполнитель:** webgpu-msaa-dev · **Дата:** 2026-12-27 20:10–20:40 VLAT · **Основание:** `H1-HYBRID-PLAN.md` §4 / lead GO: «upload-стенд: (a) TextureFromImage, (b) drawImage(raster), (c) staging→VkImage, (d) AHB_CPU_WRITE; цель ≤0.3–0.5 мс/тайл».
**Стенд:** ветка `feat/hybrid-bench` @`51c2a61a765`; APK `release-057/Limes-057-hybrid-upload.apk` sha `2de0b561b9a7de65fcdad16bc4714ecee665ff71318a25eeba781efade78546a` (95 613 807 Б); флаг `hybrid-bench-upload.flag` → бенч один раз в `:Compositor` при первом `begin_painting`; логи `UPLOAD-BENCH:`.
**Метод:** тайл-текст 512×256 и 256×256 (8 строк tenlux, Roboto 19px AA, фон #111), n=40 (после прогрева), p50/p95, мкс:
- (a) `SkImages::TextureFromImage(ctx, fresh_snapshot, kNo, kYes)` — свежий снимок каждый раз (как новый тайл);
- (b) `drawImage(raster image)` в GPU-канвас + `flushAndSubmit(kYes)` (неявный upload);
- (c) **staging→VkImage:** персистентный `VkBuffer` (HOST_VISIBLE|COHERENT, замаплен) → `vkCmdCopyBufferToImage` в `VkImage` R8G8B8A8_UNORM (TRANSFER_DST|SAMPLED, OPTIMAL) → barrier UNDEFINED→TRANSFER_DST→SHADER_READ → `vkQueueSubmit` в очередь композитора → `vkWaitForFences`; замер: `cmd+submit`, `wait fence`, total. **memcpy в staging в цикле не выполнялся (no-op)** — оценить +~50–100 мкс по AHB-записи (memset 512 КБ = 49 мкс);
- (d) **AHB_CPU_WRITE:** `AHardwareBuffer_allocate` (CPU_WRITE_OFTEN|GPU_SAMPLED_IMAGE) → lock/memset/unlock (n=40) + разово allocate и import (`HardwareBufferSurface::create_with_external_buffer` → VkImage/Skia).

## MOTO (Mali-G76) — p50, мкс (n=40)
| метод | 512×256 | 256×256 |
|---|---|---|
| (a) `TextureFromImage` (fresh snapshot) | 627 (p95 2050, mean 642) | 68 (p95 1607; шумно) |
| (b) `drawImage(raster)`+flush kYes | 464 (p95 1098) | 361 (p95 951) |
| **(c) staging→VkImage total** | **197** (p95 283, mean 227) | **162** (p95 555, mean 199) |
| — cmd+submit | 71 (p95 98) | 69 (p95 94) |
| — wait fence | 113 (p95 188) | 78 (p95 474) |
| (d) AHB_CPU_WRITE lock+запись+unlock | 88 (p95 110; запись 49) | 52 (p95 75; запись 25) |
| (d) allocate / import (разово) | 708 / 1440 | 318 / 1477 |

**Tecno (Mali-G57):** прогон **не состоялся** — Tecno всё окно была занята E2 (q4-jit-dev), затем устройство забрал владелец; lead вернул Tecno в owner-state (vc53 std/HaGeZi/флаги чистые), **Tecno больше не трогал**. Стенд снят только на Moto (G76) — для G57 цифры ожидаемо того же порядка (staging→VkImage — Vulkan-операции: copy+barrier+submit+fence; сравнить с E-hybrid G57: TextureFromImage 1.2/0.45 мс vs Moto 0.63/…; AHB-путь на G57 накладнее). Подтвердить на G57 при следующем окне (1–2 мин, тот же APK/флаг).

## Выводы (Moto/G76; G57 — ожидаемо того же порядка, подтвердить)
1. **staging→VkImage — самый быстрый upload:** 0.20 мс (512×256) / 0.16 мс (256×256) p50 (+memcpy ~0.05–0.1 мс → ~0.25–0.30 мс на 512×256, ~0.19–0.25 на 256) → **укладывается в цель ≤0.3–0.5 мс**. Из него: `cmd+submit` ~0.07 мс, `wait fence` ~0.08–0.11 мс.
2. `TextureFromImage` на свежий снимок — 0.63 мс (512) / шумно 0.07 (256); `drawImage(raster)+flush kYes` — 0.46/0.36 мс; оба медленнее staging (и включают Skia-путь/свой flush).
3. **AHB_CPU_WRITE:** CPU-запись дешёвая (0.09/0.05 мс), но allocate+import разово ~2.1/1.8 мс → выгодно только при **переиспользовании слотов** (пул AHB: alloc/import один раз на слот, потом lock/запись ~0.09 мс/тайл — потенциально ещё дешевле staging), НО требует решения синхронизации GPU-чтения (fence на G57 нет; в стенде sample не проверялся) → кандидат для H2/H3-пула, не для «каждый новый тайл».
4. **Рекомендация H1/H2:** upload через **staging→VkImage** (персистентный staging-буфер + пул VkImage/SkImage-обёрток: `SkImages::BorrowTextureFrom`/`MakeFromTexture`; barrier+submit в очереди композитора; `wait fence` — в стенде; в реальном композиторе можно без wait, порядок очереди + учёт завершения слота). `TextureFromImage`/`drawImage(raster)` — как fallback/для простого H1-прототипа (0.45–0.9 мс по E-hybrid).
5. **Оговорки стенда:** (i) memcpy в staging не включён (оценка +50–100 мкс); (ii) staging-замер — Vulkan-only (без обёртки в SkImage и без draw+flush; по E-hybrid `drawImage(texture)+flush kYes` ~0.4–0.9 мс, первый вызов 10–16 мс — прогрев шейдера); (iii) Moto-цифры — G76; для G57 (Tecno) ждём прогон; (iv) `TextureFromImage` 256×256 на Moto дал 68 мкс (p95 1607) — сильный разброс/кэш, трактовать осторожно.


---
**Правило (lead, 21:50, от владельца):** Moto — тестовый телефон, на 0.5.5 между тестами **НЕ откатываем**: держим актуальный тестовый APK (vc53/последняя ветка) постоянно; owner-state 0.5.5 vc45 возвращать только на Tecno. После теста Moto: последний рабочий тестовый APK + флаги чистые. (На момент записи: Moto — `Limes-057-vc53-shiftopt.apk` vc49/0.5.7, 21:51:12, флаг только gpu-compositor-active.)
