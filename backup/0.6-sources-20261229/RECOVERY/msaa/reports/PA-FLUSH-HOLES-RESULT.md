# PA-FLUSH-HOLES-RESULT — P-A тест-сборка (0.5.9): `flush_hole_fix.flag` (3 недостающие `flush_batched_blits()`) + P-B warns + evict-miss diag; A/B на Moto 120 Гц: флаг ON порчу НЕ убирает; P-B warn'ы не срабатывали

**Дата:** 28.12.2026, 16:48–17:10 VLAT · Moto G60s (1080×2460, 120 Гц) · Tecno не трогал.
**Ветка:** `feat/059-pa-flush-holes` от финала `3d93b1bb434`; **коммит `f493aacf2c5`** (2 файла: `Services/Compositor/SkiaPainter.cpp` +39/−1, `Services/Compositor/AndroidHardwareBufferSurface.cpp` +6/−1).
**APK:** `Limes-059-pa-flush.apk` — 95 648 915 Б, sha256 `80f9899f3fe6afaa004baba81ec76963d9db25ef4dbeaf66b0456dd07f0a3584`, vc55 / **`0.5.9-pa-test`** (p422 `p422-build-pa-flush.sh`, `build-pa-flush.log`, 392 с).

## Что в коммите (P-A + P-B + diag)
1. **`flush_hole_fix.flag`** (файл в `files/`; читается статически в `SkiaPainter.cpp`, один APK для A/B) — три недостающие `flush_batched_blits()` перед прямым рисованием:
   - `SkiaPainter::paint_scrollbar` (после `if (opacity <= 0) return;`);
   - `SkiaPainter::fill_rect_with_rounded_corners` (в начале);
   - `SkiaPainter::draw_vector_image_from_raster` → лямбда `draw_raster` (в начале; оба вызова — cached и fresh).
   Смысл: отложенные cached-content blits (очередь `m_batched_blit_origins`) сбрасываются ДО прямого draw под другим клипом/матрицей (M-A1 «дыры»). Без флага поведение = финал 0.5.8.
2. **P-B warn'ы (безусловно):**
   - `AndroidHardwareBufferSurface.cpp`: `vkCreateSemaphore != VK_SUCCESS` → `warnln("SWAPCHAIN: vkCreateSemaphore не удался — рендер-семафор null, present без ожидания GPU")` (раньше молча `VK_NULL_HANDLE`);
   - `recreate_swapchain_for_rotation_if_needed_locked`: `warnln("SWAPCHAIN: SUBOPTIMAL_KHR от acquire/present при совпадающем окне WxH (extent …) — пересоздаём swapchain")` (существующий retry остаётся; теперь видно, когда recreate именно по SUBOPTIMAL).
3. **diag evict-miss счётчик (под `flush_hole_fix.flag`):** в `flush_batched_blits` при `!image` → `warnln("BATCHED-BLIT: cached-content miss — frames=… dropped_origins=… (eviction, origins потеряны)")` (1-й и каждый 30-й miss-кадр).

## A/B на Moto (wiki Main_Page remote, 1080×2460, 6 быстрых флингов, screenrecord 10 с/12 Мбит; h1_analyze)
Прогоны 17:03–17:07; `pre mean` 213 оба (страница загружена).

| Прогон | Флаги | suspicious (dark_frac) | Лист | Вердикт |
|---|---|---|---|---|
| **P-A OFF** (контроль) | gpu-compositor-active + gpu-diag | **[6, 7, 27, 28, 29]** (0.20 при baseline 0.100) | `m120-paoff-sheet.png` | **ПОРЧА** (тёмные блоки/полосы/дубли строк) |
| **P-A ON** | + `flush-hole-fix.flag` | **[11, 12, 25–30]** (0.24 при baseline 0.097) | `m120-paon-sheet.png` | **ПОРЧА осталась** (кадры 11–15, 16–20/25–30 — те же тёмные блоки/полосы/битые строки) |

- **Вывод:** три недостающие flush-точки **не убирают порчу на Moto 120 Гц** → гипотеза «M-A1-дыры (три прямые точки) — причина» **не подтверждена**; порча остаётся при выключенной очереди (T3), при flush в дырах (P-A ON), при gpu-sync (T2), full-damage+straight-all (T1), raster-scale-off (T5), no-content-cache (T6-прокси).
- **P-B warn'ы не сработали ни в одном прогоне:** `vkCreateSemaphore не удался` — 0; `SUBOPTIMAL_KHR … совпадающем окне` — 0; существующий `семафор кадра не отправлен` — 0 → **семафор создаётся, present идёт с валидным семафором, SUBOPTIMAL-путь не активен**; M-A3 «semaphore-null» как причина — не подтверждён (согласуется с T2).
- **evict-miss счётчик (`BATCHED-BLIT: cached-content miss`) — 0 вхождений** в ON-прогоне → в этом прогоне `flush_batched_blits` не терял origins из-за eviction (по крайней мере при 10-секундном окне с 6 флингами; ранее h5-nocc давал белые пропуски — т.е. M-A2 не главный, либо проявляется иначе).
- **Краши:** `FATAL EXCEPTION` = 0 в обоих прогонах; видимых регрессий от флага (лишние flush'и) нет.

## Итог для 0.5.9
- P-A (S-фикс «3 дыры flush») **не лечит** Moto 120 Гц; P-B дал диагностику (semaphore-null и SUBOPTIMAL не срабатывают).
- Совокупно с матрицей T1–T5/T6 (MOTO120-MATRIX-059) и GLYPH-REPLAY: **ни один из проверенных рычагов (damage-clip, present sync, batched-blits очередь, 3 flush-дыры, scaled, no-content-cache) не убирает порчу**; общий знаменатель — **SkiaPainter glyph-путь** (рендер/атлас/temp-surface), а не компоузинг по отдельности.
- **Честный статус:** Moto 120 Гц быстрый скролл — **known issue**; рабочий обход — 60 Гц (`peak/min_refresh_rate 60`, проверено ранее); «починка 120 Гц» в 0.5.9 не обещается.
- Дальше (если продолжаем): смотреть глубже glyph-путь (text_blob/атлас/temp-surface/fence для обычного кадра), а не компоновочные флаги; либо оставить known issue.

## Артефакты
`m120-paoff.*` (`-sheet.png`, `.mp4`, `-diag.txt`, `-logcat.txt`, `-pre.png`), `m120-paon.*`; `pa_flush_holes_patch.py`; `p422-build-pa-flush.sh`, `build-pa-flush.log`.

## Состояние
- **Moto:** финал `Limes-058-release.apk` vc55/`0.5.8` reinstalled; флаги только `gpu-compositor-active.flag`; Settings.json отсутствует; stayon off/timeout 60000/accel=1/user=0; tenlux; unlocked. `/sdcard/m120-*.mp4` удалены.
- **lb-msaa:** `feat/057-candidate` clean (после моей сборки); затем q4-jit взял под `Limes-059-058thr.apk`.
- **Tecno:** не в `adb devices`; mDNS видит `adb-c00790820530970a5 _adb._tcp 192.168.10.158:5555`, `adb connect` → **unauthorized** (нужно подтвердить отладку на телефоне / включить wireless debugging; без владельца не поднять). `adb disconnect` сделал — в списке снова только Moto.
- Ветка `feat/059-pa-flush-holes` @`f493aacf2c5` (не мержена; тест-фича под флагом).
