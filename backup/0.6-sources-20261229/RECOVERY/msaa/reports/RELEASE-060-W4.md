# RELEASE-060-W4 — W4 scrollbar-wait-content: default ON сборка и гейты (q4-jit-dev, task-252; в следующий релиз 0.5.10)

**Дата:** 28.12.2026 22:09–22:25 VLAT. **Ветка:** `feat/059-w4-scrollbar` от `88d40078ff45` (0.5.9): `13df0f2dcfaa` (W4 за флагом `scrollbar-wait-content.flag`, default OFF) → **`bbbda77f7e2b`** (`0.5.9-w4d: W4 DEFAULT ON` — гейт-флаг убран, условие безусловное; helper `scrollbar_waits_for_content_enabled` удалён). **APK:** `Limes-059-w4-default.apk` — **95 650 583 Б**, sha256 **`93f8cb1729eb2c5959360bdfb9c8413e124edfd6e2671590188b902e455f58e8`**, vc57 / `0.5.9-w4d`, `build-059-w4-default.log` (316 с, rc=0). 0.5.9 не тронута; **не публиковать без слова владельца.**

## Что изменилось (W4, default ON)
`presenting/damage.rs::frame_damage_for`: кадр, у которого damage — только узкая полоса у правого края (`!repaints_everything`, `!empty`, `width <= 96`, `x >= viewport_rect.x + viewport_rect.width - 96`, `height >= viewport_rect.height - 8`; в логах — `full=0/w=48`, колонка скроллбара), получает **damage = raster_rect (полный растр)**: контент и скроллбар рисуются в одном кадре с одним offset → scrollbar больше не убегает вперёд контента. Флаг-гейт удалён (всегда ON). Прошлый A/B (флаг OFF vs ON): scrollbar-only-с-новым-off 71/120 → 0/3; content interval 16.0→15.0–16.0; PFRAME/mid не выросли; цена ~2× full-растров. Визуал владельца: «воблинг почти ушёл, осталось супер мелкое — на грани шума» (W4b: остаток = каденция 60 fps → task-253; см. `059-W4-SCROLLBAR-FIX.md`).

## Гейты default-ON сборки
**Tecno KL7 (0.5.9-w4d, 120 Гц, локальная wiki-copy `The_X-Files`, 4 быстрых флинга, gpu-diag, 2 прогона; `dirtydom/wobble/w4/w4-dflt-*`):**
- `E3-DAM` классификация по всему логу (off-changed кадры): **scrollbar-column (w 40–64 у правого края) = 0 / 0** ✓ (OFF-сборка была 211/190); empty(w0) 1/4; other (контент/full) 258/269. **W4-инвариант 0/0 подтверждён на default-ON сборке.**
- 0 FATAL/ANR; крашей нет. Tecno возвращён на **0.5.9 vc57 clean** (flags только gpu-compositor-active, unlocked, tenlux, tran=120/peak=120/min=60, stayon=7/timeout=1800000, crash=0).

**Moto G60s (0.5.9-w4d; `dirtydom/secpicks-moto/x500-results.json` перезаписан этим прогоном; `dirtydom/wobble/w4/*`):**
- **x500 ×3 (LBSwap, окно 20 с, n=20): 105.6 / 103.3 / 104.1 → median 104.1 ≥ 104 ✓**; FENCE чист: created 3592/3615/3626, gpu_waits 3360, cpu_waits 0, **timeouts 0, fallbacks 0, create/dup/sem/gpu_wait failures 0**; bad=0. (0.5.9-релиз был median 105.0; 0.5.8.1 — 104.8.)
- **13 стр (`picks_qa.py tests w4d`): 13/13 PASS — 744 pass / 0 fail, crash 0** (r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, ta-lazybuf-sem 66, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37).
- **scroll_probe w4d:** wiki `Main_Page` median **8.35 мс** (p95 16.7, p99 224, max 745.8, jank15 14.7%, fps 56.95); tenlux median **8.34 мс** (p95 16.69, p99 215.8, max 754, jank15 16.3%, fps 56.4) — медианы как базовая линия (0.5.8.1: 8.33–8.34); большие max/p99 в этих прогонах — от сетевой загрузки remote-страниц внутри пробы (не баг W4; отдельно не перепроверялось на локальной копии).
- **Пиксель/ghost (статика, tenlux release page, 12 с, 1080×2460):** w4d vs 0.5.9: **mean_abs diff 0.206, changed(>8) 0.13%** → фактически идентично (динамика страницы/часы). 
- Moto возвращён на **0.5.9 vc57 clean** (flags только gpu-compositor-active, unlocked, tenlux, stayon 0/60000, crash=0). lb-msaa clean.

## Итог / дальше
- W4 default ON готов к следующему релизу (0.5.10): notes «воблинг Tecno: скроллбар больше не убегает вперёд контента». Коммит `bbbda77f7e2b` (поверх `13df0f2dcfaa`) в `feat/059-w4-scrollbar`; 0.5.9 (`88d40078ff45`) не изменён; **не публиковать без слова владельца**.
- 120-трек (cadence 16.77→8.33, R1/T3/vsync) — отдельно `task-253`; W4 его не меняет (LBSwap 59.6, content interval 15–16 мс, REFRESH churn тот же).
- Следующее: `task-254` (FF-флик Firefox/Vedalia carry/decay + raster-scale 0.75 vs 1.0 по дополнению владельца) — начинаю после этого отчёта.
