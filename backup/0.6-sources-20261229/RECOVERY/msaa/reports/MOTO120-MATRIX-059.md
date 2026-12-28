# MOTO120-MATRIX-059 — быстрая 0-code матрица Moto 120 Гц (wiki fast-scroll, 6 флингов): control и T1/T2/T3/T5/T6-прокси — ПОРЧА ВЕЗДЕ; ни один рычаг не разделил (M-B1 / M-A3 / M-A1-batching / M-B2 как «главный» не подтверждены)

**Дата:** 28.12.2026, 16:33–16:50 VLAT · Moto G60s (Mali-G76 MC4), нативно 1080×2460 · **Tecno не трогал**.
**APK:** `Limes-058-batchfix.apk` — 95 639 667 Б, sha256 `f1ae3b2c70b320c6ddaa885660a09b532dc3ec85c8092765c217b7bd6b1d471b`, vc52 / `0.5.8-candidate` (база h5exp `4ec6885c5e6` + `no-batched-blits`; **в нём есть все нужные флаги**: `tile-full-damage`, `tile-straight-all`, `no-batched-blits`, `raster-scale-off`, `gpu-sync`, `no-lcd`, `no-content-cache`, `tile-one-layer`, `gpu-diag`, `perf-stats` — проверено бинарным grep по `lib/arm64-v8a/*.so`).
*Почему не финал 0.5.8: в финальном коде этих experiment-флагов уже нет (`tile_full_damage`/`straight_all`/`no_batched_blits`/`no_content_cache`/`no_lcd`/`tile_one_layer` — 0 вхождений; остались только `raster-scale-off` и `gpu-sync`); поэтому матрица — на batchfix APK (как и просили: «старые тест-APK»).*

## Методика
- wiki `https://en.wikipedia.org/wiki/Main_Page` **remote** (Wikipedia вернулась ≈16:40; curl 200; `pre mean` = 201 во всех прогонах — страница загружена).
- Флаги: `gpu-compositor-active.flag` + `gpu-diag.flag` + extras; перед прогоном `force-stop` → `am start wiki` → 14 с.
- `screenrecord --time-limit 10 --bit-rate 12M` (1080×2460), во время записи **6 быстрых флингов** `input swipe 540 1900 540 700 160` (пауза 0.75 с).
- Анализ: `h1_analyze.py` (fps=6 → 47–55 кадров; dark_frac = доля пикселей <60; baseline = медиана; suspicious = dark_frac > baseline+0.05 при mean>90) + листы `m120-<tag>-sheet.png` (глазами).
- Помощники: `m120_run.ps1`, `m120_post.sh`, `m120_frames.py`. Артефакты: `m120-<tag>.mp4`, `m120-<tag>-diag.txt`, `m120-<tag>-logcat.txt`, `m120-<tag>-pre.png`, `m120-<tag>-sheet.png`.

## Результаты

| # | Прогон | Флаги (extras) | Эхо флагов (diag/logcat) | suspicious (dark_frac) | Вердикт |
|---|---|---|---|---|---|
| — | **cached-контроль** | — | `TILE-EXP-FLAG: tile_straight_all=false tile_redraw_all=false tile_full_damage=false h4_nospans=false h3_flush_composite=false h2_no_reuse=false` | **[6, 29, 30, 31]** (baseline 0.095; 0.14–0.16) | **ПОРЧА**: кадры 2–10, 12–20, 21–32 — тёмные блоки/полосы/дубли строк |
| T1 | `tile-full-damage`+`tile-straight-all` | те же + оба | `tile_straight_all=true`, `tile_full_damage=true` ✔ | **[6, 26–32]** (0.28/0.27) | **ПОРЧА осталась** (кадры 2–10, 11–20, 21–32) → **M-B1 НЕ подтверждён** |
| T2 | `gpu-sync` | + | `SWAPCHAIN-DIAG: gpu-sync=on`, `FRAME-COST(gpu-sync): gpuWait p50=6911 p95=35132 мкс` ✔ | **[5, 6, 25, 26, 36]** (0.19) | **ПОРЧА осталась** → **M-A3 (present sync) не главный** |
| T3 | `no-batched-blits`+`tile-straight-all` | + | `tile_straight_all=true` ✔; эха `no-batched-blits` нет (флага нет в diag; строка `no-batched-blits.flag` в .so есть, файл создан) | **[5, 26–29]** (0.19) | **ПОРЧА осталась** → **M-A1-batching не главный** (очередь off не лечит) |
| T5 | `raster-scale-off`+`tile-straight-all` | + | `tile_straight_all=true` ✔, `RASTER-AUTO: setting smoothScroll=on -> scale=0` ✔ | **[27–31]** (0.22) | **ПОРЧА осталась** → **M-B2/scaled не главный** (scaled выключен — порча та же) |
| T6-прокси | `no-content-cache` | + | (echo только tile-*) | **[0–10, 12, 25–30]** (0.25) | **ПОРЧА другого вида**: крупные белые пропуски/блоки, текст местами цел — согласуется с h5-nocc; **M-A2 (eviction/cached-content) не единственная причина** |
| T4 | semaphore-null | лог | — | — | **в коде нет warn на `vkCreateSemaphore != VK_SUCCESS`** (`AndroidHardwareBufferSurface.cpp:829–830`: молча `VK_NULL_HANDLE`); есть warn `SWAPCHAIN-SURFACE: семафор кадра не отправлен, показываем без синхронизации` (1873) — в логах **всех 6 прогонов 0 вхождений** → present шёл с валидным семафором; «семафор не создался» 0-code не видно (нужен P-B warn-лог) |
| T6 | eviction miss-лог | лог | — | — | **в коде нет miss/evict-лога** (`cached_content_image`/счётчиков в diag нет) → напрямую 0-code не снять; нужна тест-сборка с miss-count (P-C), либо прокси `no-content-cache` (выше — не чистит) |

## Выводы
1. **Ни один из проверенных рычагов не убирает порчу**: control, T1 (damage-clip → full-damage+straight-all), T2 (gpu-sync kYes), T3 (очередь batched-blits off + straight-all), T5 (scaled off + straight-all), T6-прокси (no-content-cache) — **порча во всех** (разного рисунка: тёмные блоки/полосы/дубли строк; при no-content-cache — белые пропуски).
2. Матрица **не разделила** M-A/M-B в пользу одного главного механизма: **M-B1 (damage-clip) не подтверждён** (T1 не помог), **M-A3 (present-sync/semaphore) не подтверждён** (T2 не помог; семафор-варн не срабатывал), **M-A1-batching не подтверждён** (T3 не помог), **M-B2 (scaled) не подтверждён** (T5 не помог). Это согласуется с GLYPH-REPLAY (бьются оба пути: hybrid и oldpath) → **общий знаменатель — SkiaPainter glyph-путь** (рендер глифов/атлас/temp-surface), а не компоновочные слои по отдельности.
3. **Косвенно по таймингу:** `FRAME-COST(gpu-sync): gpuWait p50 6.9 мс, p95 35 мс` → GPU-работа на кадр существенно больше 8.3 мс (120 Гц) → кадр не успевает; при 16.6 мс (60 Гц) — успевает (согласуется с «рамка = время на кадр»).
4. **Что дальше по плану анализа** (матрица не дала «GO» на S-фикс как гарантированный фикс):
   - **P-A (тест-сборка, 1–2 ч):** три недостающие `flush_batched_blits()` (2B:3.1) — проверить M-A1-«дыры» (три прямые точки) A/B без флага; 
   - **P-B (0.5 ч):** warn на `vkCreateSemaphore` null + SUBOPTIMAL-recreate — диагностика M-A3 (T4 сейчас не видно);
   - **P-C (условно):** eviction-fallback/one-rebuild в `flush_batched_blits` — если P-A не даст; 
   - **M-A2-прокси-вывод:** no-content-cache даёт белые пропуски — отдельный симптом (нужен осторожный fallback, не «отключить кэш»);
   - 60 Гц — рабочий обход (проверен ранее); честный статус в 0.5.9: known issue.

## Ограничения
- batchfix APK — база **до B3.1/B3.4a/B3.5** (0.5.8-candidate vc52, ~05:45); на финальном 0.5.8 флагов эксперимента нет. T1–T5 на нём — валидные дискриминаторы для тех же механизмов, но с оговоркой: B3.5 (`clear` scaled) в batchfix отсутствует — T5 всё равно выключает scaled (`scale=0`), так что вывод «scaled не главный» устойчив; B3.4a (flush в push_direct_alpha) в batchfix тоже нет — T3 (no-batched-blits) обходит очередь целиком, так что вывод «очередь не главная» тоже устойчив.
- Wikipedia была недоступна 16:30–16:40; прогоны — 16:43–16:49 (remote 200). Локальная копия `release-058/wiki-copy/` не понадобилась.
- Один прогон = ~45 с; T1–T5 + control + T6-прокси — 6 записей по 10 с.
- Видео/листы: `m120-cached-sheet.png`, `m120-t1-sheet.png`, `m120-t2-sheet.png`, `m120-t3-sheet.png`, `m120-t5-sheet.png`, `m120-t6-sheet.png` (+ mp4, diag, logcat).

## Состояние
- **Moto:** финал `Limes-058-release.apk` vc55/`0.5.8` reinstalled; флаги только `gpu-compositor-active.flag`; Settings.json отсутствует (system DNS); stayon off/timeout 60000/accel=1/user=0; tenlux; unlocked. `/sdcard/m120-*.mp4` удалены.
- **Tecno:** не трогал (candidate10-финал как оставил lead).
- **lb-msaa:** `feat/057-candidate` clean (сборка q4-jit `Limes-059-diag.apk` завершена).
- 0 FATAL во всех прогонах.
