# NOCC-ISO + PRESENT-флаги — изоляция no-content-cache по функциям, present-mode=FIFO, gpu-sync · 06:00–06:05 VLAT

**Устройство:** Moto G60s (`Mali-G76 MC4`), нативно 1080×2460, wiki `/wiki/Main_Page`, 6 быстрых fling'ов, `screenrecord 10 c 12 Мбит/с`. Tecno не трогал. Moto в конце — candidate-5 clean.

## Сборка изоляции
`Limes-058-nocc-iso.apk` — 95 639 891 Б, sha256 `0c0b291d00ba213e3e6b771ac291e9903f7221aa95616bb82ac92a47c5c5f79c`, коммит **`9a76f9bfaa4`** (`feat/058-tiled-scratch-h1`, от `69e402fcdc1`; только `SkiaPainter.cpp`). Патч `nocc_iso_patch.py`/`nocc_iso_fix.py`.
Флаги (каждый — только одна cached-функция; `no-content-cache.flag` = все сразу, как раньше):
- `nocc-rect.flag` → `draw_cached_rect_fill` → false
- `nocc-rounded.flag` → `draw_cached_rounded_rect` + `_batch` → false
- `nocc-glyph.flag` → `draw_cached_glyph_run` → false
- `nocc-raster.flag` → `draw_cached_raster_run` → false

## Результаты изоляции (Moto, нативно)

| флаг | файлы | кадры |
|---|---|---|
| `nocc-rounded` | `iso-nocc-rounded.mp4`, `-diag.txt`, `-frames.png` | **ПОРЧА** как контроль (кадры 3–8: полосы/тёмные блоки поверх текста) |
| `nocc-raster` | `iso-nocc-raster.mp4`, `-diag.txt`, `-frames.png` | **ПОРЧА** как контроль (кадры 4–9; spike dark_frac 0.22 на кадре 11) |
| **`nocc-glyph`** | `iso-nocc-glyph.mp4`, `-diag.txt`, `-frames.png` | **битые глифы-штрихи/серые блоки ИСЧЕЗЛИ, текст чистый**, НО кадры **неполные** — большие белые области, пропущенные блоки/картинки (кадры 4–15: от «левая колонка+белое» до «почти пустая страница с отдельными картинками»). Картина та же, что у полного `no-content-cache` (`h5-nocc*`) → эффект даёт именно **glyph-run** cached content |
| `nocc-rect` | — | прогон невалиден (mean 54 — страница не догрузилась; не тестировалось) |
| `tile-no-lcd` | — | не успел (adb daemon упал в конце серии, перезапущен) |

**Вывод по изоляции:** источник «битых глифов/полос/повторов строк» — **cached glyph-run** (`draw_cached_glyph_run` → cached_content_image), а не rounded/raster-fill. При отключении только его текст становится чистым, но `return false` из `draw_cached_glyph_run` = «run не нарисован» (quad/run пропускается) → белые пропуски. То есть **`return false` здесь — НЕ «не кэшировать», а «не обработано/не нарисовано»**; для чистого фикса нужно не отключать, а **рисовать глиф-ран напрямую** (fallback) или исправить ключ/кэш glyph-run (2A: u64-ключ без rect/origin/raster_scale → коллизии/чужая cached-картинка → «столбцы»/повторы). Это согласуется с 2A-ревью («no-content-cache → direct replay с неполным покрытием»: glyph-квады выпадают).

## `no-batched-blits` A/B (доснят ранее на batchfix APK)
`fix-nobatch.mp4` (fix-nobatch-frames.png): никогда не копить (каждый cached-blit сразу `draw_cached_content_image`) → **ПОРЧА** (кадры 4–11, как контроль). Вместе с `fix-default` (flush на границах → порча) это **полностью исключает** batching/queue/порядок блитов как причину (даже если cached-content участвует — дело не в очереди, а в самом cached glyph image/ключе).

## Flag-only тесты на candidate-5 (без пересборки)
| флаг | подтверждение | файлы | результат |
|---|---|---|---|
| `present-mode.flag`=FIFO + `swapchain-images.flag`=2 | logcat: `SWAPCHAIN: готов, 1080x2285, images=5, format=37, presentMode=2` (FIFO; images осталось 5 — видимо caps.min/флаг не применился) | `t-fifo.mp4`, `t-fifo-logcat.txt`, `t-fifo-sheet.png` | **ПОРЧА** (spike dark_frac 0.20/0.21, кадры 10–11) → FIFO-present не лечит |
| `gpu-sync.flag` | logcat: `SWAPCHAIN-DIAG: gpu-sync=on (перед present ждём GPU: GrSyncCpu::kYes)` | `t-gpusync.mp4`, `t-gpusync-logcat.txt`, `t-gpusync-frames.png` | **ПОРЧА** (кадры 4–9) → present-wait GPU (1d) не лечит |

## Итог / что дальше
- **Исключено этим заходом:** batching/queue (nobatch + flush), present-sync (FIFO, gpu-sync), rounded-cache, raster-run-cache. Ранее: tiles (straight-all), damage (full-damage), scratch (H1), spare/held (H2), spans (H4), store flush (H3), scaled (H7), presentable/AHB tiles (H6, флаг no-op), shift (матрица).
- **Зацепка:** **cached glyph-run** — единственная функция, чьё отключение меняет симптом (текст чистый). Дальше: (1) в `draw_cached_glyph_run` при флаге/промахе — **прямая растеризация рана в таргет** (не `return false`), либо в caller при false — fallback direct draw; (2) проверить ключ/кэш: u64 `content_key` (quad_plan: «position-independent content digest + size») — включить rect/origin/raster_scale или отключить lookup/add для glyph-run (например, `key=0` → всегда direct rasterize+blit); (3) `DisplayListRasterCache` glyph-run карта/eviction (250мс)/потоки; (4) `nocc-rect`/`tile-no-lcd` перепроверить при случае.
- **Не сделано:** `tile-full-damage`+`tile-straight-all` вместе; landscape/rotation; `nocc-rect`; `tile-no-lcd`.

## Состояние
Moto: candidate-5 vc52, флаги только `gpu-compositor-active.flag`, unlocked, stayon off, timeout 60000, accel 1/user 0, uimode yes, Settings.json исходный, tenlux. `lb-msaa` — `feat/057-candidate` clean. Ветка `feat/058-tiled-scratch-h1` @`9a76f9bfaa4` (не мержена). Tecno не трогал.
