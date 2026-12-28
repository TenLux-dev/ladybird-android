# 059-GATES-RESULT-q4 — шаг 0+1+2: сборка, A/B oldpath-vs-hybrid (флаг 0/24/64), M1-дифф, вердикт

**Дата:** 28.12.2026, 16:47–17:02 VLAT. **Moto** (ZY22DZVLMC; 120 Гц refresh, msaa освободила в 16:47). **Код:** `feat/059-quadplan-drop` @ `/root/lb-b2`, коммит **`6a82fbf20db`** (от `a813f388c6d`; +54/−10).
**APK:** `Limes-059-gates.apk` — 95 650 739 Б, sha256 **`873edfd662218bcbc2dd8e5490e228b360294201caef75c9742410b55a3780ff`**, vc55 / **`0.5.9-candidate1`**; `build-059-gates.log` (362 с, gradle rc=0). Собран в lb-msaa; после сборки lb-msaa clean (отдан msaa под P-A).

## Что вошло в `6a82fbf20db`
- **(0) diag-override** `files/hybrid-max-rejected.flag` (или /sdcard/Download): целое; читается один раз, только при `gpu-diag.flag`; 0 = oldpath only, 24 = default (без override), 64/999 = hybrid почти всегда. `QUADPLAN-DROP` теперь печатает `rejected=… counted=… max=…`.
- **(1)** `quad_plan.rs`: `EffectNodeData::BackgroundColorAnimation` больше не reject (no-op в replay, `replay.rs:1677 => {}`); `Mask` → отдельный reason **`effect-mask`**, `Dead` → **`effect-dead`** (оба reject). `paint-scrollbar`: **не считается в пороге** (`counted = rejected без "paint-scrollbar"`), но ран по-прежнему replay-ится (рисуется через `ReplayFrame.scrollbars`). `HYBRID_MAX_REJECTED_RUNS` остался 24 по умолчанию.
- **(2)** `PaintVectorImage` убран из `command_is_hard_reject` → per-run reject `"paint-vector-image"` (replay в порядке рана, как `DrawCompositedContext`).
- versionName `0.5.9-candidate1` (vc55) для тест-сборки.

## Смоук (Moto, `0.5.9-candidate1`, 12 прогонов A/B + 6 fps-прогонов)
- install -r OK (vc55=vc55), **FATAL=0 и crash buffer пуст** во всех прогонах; страницы рендерятся (idle mean/std: wiki 200.9/…, tenlux 31.9/…, landscape wiki 201.0, landscape tenlux 31.9). После — Moto clean (только `gpu-compositor-active.flag`, stayon=0/timeout=60000, user=0/accel=1, unlocked, tenlux).
- **Гейты работают:**
  - `QUADPLAN-DROP` причины теперь раздельные: wiki portrait `effect-mask 8` (все 8 — **Mask**, BG-anim на вики не встретился → принятие BG-anim тут ничего не дало; `effect-dead` 0), `fill-rounded-ring 8–9`, `run-clip-nested 16`, `glyph-run-size 1`, `inner-box-shadow 1`, `paint-scrollbar 1`; `counted` = rejected−1 (скроллбар не считается): 39→35/34.
  - tenlux portrait: `rejected=36 counted=35` (`fill-rounded-ring 35 + paint-scrollbar 1`) → default 24 всё ещё дропает; hybrid 17–18/300 кадров.
  - **landscape wiki: план ПОЯВИЛСЯ** (был None из-за PaintVectorImage): rejected 26 = effect-mask 12, fill-rounded-ring 7, inner-box-shadow 1, paint-scrollbar 1, **paint-vector-image 1**, run-clip-nested 2, stroke-path 2; counted 25 → default 24: **hybrid 90/90 кадров**; M1-дифф idle oldpath-vs-hybrid **maxdiff=1** (42486 px отличаются на 1/255) → vector-image replay визуально идентичен, 0 крашей.
  - wiki portrait default 24: AGG hybrid 46/60 (в этом прогоне; в 059-diag было 25/60 — зависит от состояния страницы/скролла; DROP `rejected=35–36 counted=34–35` на части кадров).

## ⚠️ A/B: oldpath vs hybrid — fps (LBSwap, perf-stats.flag; Moto 120 Гц) и PERF

| сценарий (портрет, если не указано) | **флаг 0 = oldpath only** | **флаг 24 = default (гейты)** | **флаг 64 = hybrid always** |
|---|---|---|---|
| **wiki** | LBSwap med **72.2** (n=6; lo 0.9 hi 109) · PERF total 399 µs (raster 20) · AGG hybrid 1/300 | LBSwap med **27.4** · AGG hybrid 60/240 (25%) · PERF last (oldpath-окно) 319 µs | LBSwap med **18.9** · AGG hybrid 90/90 · PERF total 4339 µs (raster 4169) |
| **tenlux** | LBSwap med **87.8** · PERF total 300 µs (raster 15) · hybrid 2/330 | LBSwap med **37.0** · AGG hybrid 18/300 (6%) · PERF last 362 | LBSwap med **14.3** · hybrid 60/60 · PERF total 2611 µs (raster 2356) |
| **landscape wiki** (2345×960) | LBSwap med **84.6** · PERF total 330 µs (raster 17) · hybrid 2/330 | **hybrid 90/90** (после PaintVectorImage-фикса) → **LBSwap med 8.7** · PERF total 1967 µs (raster 1856) | LBSwap med **3.0** · PERF total 1919 µs (raster 1817) |
| **landscape tenlux** | PERF total 359 µs (raster 22); hybrid 2/300 | hybrid 46/180 → PERF last 362 (oldpath-окно) | hybrid 60/60 → PERF total 2320 µs (raster 2195) |

(tenlux f0: PERF raster 15–22 µs; wiki f0: raster 20 µs; oldpath total 300–400 µs. Hybrid: `QUADPLAN-DRAW`/raster.paint 1.2–4.2 мс; `QUADPLAN-REPLAY us_avg` 43–76 мкс × 20–40 rejected.)

**Вывод: hybrid (quad-plan / rv2) сейчас в разы МЕДЛЕННЕЕ oldpath (tiled replay) на всех проверенных страницах — и в портрете, и в landscape.** oldpath-кадр по PERF 0.30–0.40 мс (тайлы уже в кэше, raster 15–22 мкс); hybrid-кадр — raster.paint 1.2–4.2 мс (отрисовка ~50–350 квадов + replay 20–40 rejected-ранов) → LBSwap fps падает: wiki 72→27 (default) / 19 (forced); tenlux 88→37 / 14; **landscape wiki после фикса PaintVectorImage: 85→8.7 (default, hybrid 90/90)**. Т.е.:
- **Порог НЕ надо поднимать** — наоборот, hybrid при 24 уже портит fps (wiki 25% hybrid-кадров → 27 fps vs 72; tenlux 6% → 37 vs 88 — hybrid-кадры приходятся на скролл).
- **PaintVectorImage-фикс корректен (M1 maxdiff=1), но по умолчанию его включать НЕЛЬЗЯ**: он «разблокирует» hybrid в landscape wiki (было oldpath 85 fps → стало hybrid 8.7 fps). Держать за флагом/под адаптивным гейтом.
- **BG-anim accept** на этих страницах ничего не дал (все 8 effect-* — Mask), но фикс безопасен (no-op в replay); `paint-scrollbar` вне счёта — −1 к counted (сам по себе порог не переводит).
- **Адаптивный гейт (по стоимости), а не по числу rejected:** включать hybrid, только если оценка hybrid (draw ~1–4 мс + replay ~50 мкс×N) меньше оценки oldpath (PERF raster/total прошлых oldpath-кадров ~0.3–0.4 мс на этих страницах); проще: **гибрид только для страниц, где oldpath дорогой (raster_us большой) или где мало rejected и много квадов** — проверить x500 / habr / Tecno 60 Гц (там hybrid, возможно, и выигрывает; на wiki/tenlux/landscape — нет). До этого дефолт 24 (как в 0.5.8) не повышать; кандидат на 0.5.9 — **снизить дефолт / отключить hybrid на этих профилях** после A/B на x500.

## M1 (idle-скриншоты, один и тот же момент загрузки страницы)
- **hybrid f24 vs f64: идентичны** для tenlux portrait, landscape wiki, landscape tenlux; wiki portrait — отличаются только в верхней зоне x[83..323] y[50..82] (2444 px, max 244) — динамический/анимированный элемент (лого/баннер; f24 vs f64 — разные по времени кадры).
- **oldpath f0 vs hybrid:** landscape wiki — **maxdiff=1** (42486 px на 1/255: AA текста); landscape tenlux / wiki portrait — maxdiff 244 в верхней динамической зоне (y50–82 / y145–244) + текстовые полосы с maxdiff ≤1 (кэшированные глифы grayscale vs LCD — ±1); tenlux portrait — верхняя зона maxdiff 50 + ±1 текст. **Грубых/структурных отличий нет; vector-image идентичен (landscape: maxdiff=1).**
- (Скриншоты: `dirtydom/ab059-{mode}-{page}-f{0,24,64}-{idle,after}.png`; логи `ab059-*`, `ab059fps-*`.)

## Вердикт и что дальше
1. `6a82fbf20db` — **экспериментальный** (override + раздельные reason + scrollbar-count + vector-image per-run). В таком виде в 0.5.9 **не шипить**: PaintVectorImage-фикс включает медленный hybrid в landscape wiki; порог 24 и так даёт hybrid на 6–25% кадров (wiki/tenlux) с падением fps.
2. **Что оставить безопасно (M1-нейтрально, без включения hybrid):** diag-строки/override (для дальнейших A/B), `BackgroundColorAnimation`-accept, `paint-scrollbar` вне счёта, раздельные `effect-mask`/`effect-dead`, **и adaptive/cost-gate** (гибрид только когда он быстрее oldpath) — вот это и есть ответ на «нужен ли порог»: **нужен не порог по rejected, а гейт по стоимости/профилю**.
3. **Следующие измерения (0-code, флаг 64 vs 0):** x500 (`webgl3d.html?n=500`, сервер 8097), habr, Tecno 60 Гц (rv2off vs rv2on уже мерили: rv2off быстрее) — найти, где hybrid реально выигрывает; если нигде — кандидат на 0.5.9: hybrid off/порог-в-0 по умолчанию (проверить, что 0.5.8-прод не хуже). Затем — ревизия: возможно, hybrid оставить только для «много квадов без rejected» (x500) с бюджетом.
4. per-quad clip (run-clip-nested) и chunked rings — **не трогать** (на этих страницах hybrid не выигрывает; подтверждено A/B).
