# 059-WARMUP-M3-RESULT — M3 прогрев после resize (oldpath 1–N кадров, `oldpath-after-resize.flag`): РЕАЛИЗОВАНО, НО НЕ ПОМОГАЕТ — не брать; тяжёлое окно после поворота не сокращается (оно не в plan build)

**Дата:** 28.12.2026, 19:50–20:35 VLAT · **Moto G60s** (120 Гц) — A/B · **Tecno KL7** — контроль поворота · **task-244** (0.5.9 фаза M3).
**Ветка:** `feat/059-warmup-m3` от `5ba3b4cf6d1` (0.5.8.1); **коммит `ba4d70d3ec1e105974ce47dc7e6c73931ca01454`** (`presenting/mod.rs` +42/−2, `build.gradle.kts` versionName → `0.5.9-warmup-m3`).
**APK:** `Limes-059-warmup-m3.apk` — 95 646 267 Б, sha256 `a35978196da302d7dca670e7adb0626296c982b7e1b206ffc91c3829659e910f`, vc56 / `0.5.9-warmup-m3` (JIT ON, TenLux cert); сборка 404 с (`p425-build-warmup-m3.sh`, `build-059-warmup-m3.log`).
**Итог:** M3 **не даёт выигрыша** — ни по PFRAME avg/last_interval/PFRAME-PHASES mid на первом блоке после поворота, ни по fps/scroll/x500; N=5/30 местами чуть хуже (перенос стоимости во 2-й блок); N=1 = OFF. **НЕ БРАТЬ** (флаг default OFF; ветка остаётся тест-веткой, не мержена).

---

## 1. Что реализовано (M3, флаг `oldpath-after-resize.flag`, default OFF)
`Services/Compositor/Rust/src/presenting/mod.rs` (от 0.5.8.1, `5ba3b4cf6d1`):
- Поле `ContextPresenting::oldpath_after_resize_left: u32` (init 0).
- `oldpath_after_resize_frames()` — читает `files/oldpath-after-resize.flag` (fallback `/sdcard/Download/…`, `/sdcard/…`); **содержимое = N** (напр. `5`), пусто/не число → 5, `0`/нет файла → OFF; читается один раз на процесс. Один APK для A/B (N=1/5/30).
- В `resize_backing_stores_if_needed`: при `outcome != Unchanged` (realloc после resize/поворота; там же `painted_frame=None`, `store_damage.forget_every_store()`) → `oldpath_after_resize_left = N` (+ diag `WARMUP-M3: resize -> oldpath на N кадров`).
- В `prepare_frame` (до построения плана): если `oldpath_after_resize_left > 0` → декремент и **`force_oldpath_after_resize=true`** → `quad_plan_for_frame = None` (пропускается `quad_plan_for(...)` в обоих местах: основной и live-fallback) — кадр идёт oldpath (tiled replay). Diag `WARMUP-M3: frame forced oldpath (left=…)`.
- Идея: на первых N кадрах после resize не строить quad-plan (он «не успевает/пере-планируется»), oldpath-путь быстрее; N=1..5/30.

**Флаг подтверждён в логах:** в N-прогонах diag содержит `WARMUP-M3: resize -> oldpath на N кадров` и N× `frame forced oldpath (left=…)` на каждое событие resize; в OFF — 0 строк. За один поворот бывает несколько resize-событий (напр. в tenlux-флинге: 51 resize → 398 forced кадров, в т.ч. авто-скрытие адресной панели). `QUADPLAN-AGG`: в OFF-прогонах hybrid=0–3 кадра; в N5 hybrid=0 → M3 реально заменял hybrid на oldpath (на wiki/tenlux это ~0–3 кадра).

## 2. A/B на Moto: поворот 0→1→0→1→0 (×2), remote wiki Main_Page

**Методика:** Moto G60s, APK `Limes-059-warmup-m3` (vc56); флаги `gpu-compositor-active.flag` + `gpu-diag.flag` (+ `oldpath-after-resize.flag`=N для ON); `accelerometer_rotation=0`, `user_rotation` 0↔1 (`settings put system user_rotation 1/0`); cold start `https://en.wikipedia.org/wiki/Main_Page` → 6 с покой → [user_rotation 1 → 6 с → 2 вертикальных флинга (`input swipe 1200 800 1200 300 160` ×2) → 2 с] → [user_rotation 0 → 6 с → 2 флинга (`540 1900→700`) → 2 с] → повторить 0→1→0 (итого p0, p1r1, p2r1, p1r2, p2r2; после каждой фазы — снимок `files/diag.log` → сегмент). Анализ: `m3_analyze.py` (PFRAME n=30 avg_us/last_interval_us; PFRAME-PHASES mid_us/…; VSYNC-SKIPS presents/120; WARMUP-M3), сводка `m3_summary.py`, JSON `m3-analyze.json`. Скрипты: `m3_rot.ps1`, `m3_analyze.py`, `m3_summary.py`.
**Прогоны:** OFF ×3 (`m3off1/2/3`), N=1 (`m3n1a`), N=5 ×2 (`m3n5a/b`), N=30 (`m3n30a`); wiki 200 во всех; `FATAL EXCEPTION` = 0.
**Метрика «тяжёлое окно»:** первый 30-кадровый блок PFRAME (`avg_us` первого `PFRAME:` после поворота) и max `PFRAME-PHASES mid_us`; 2-й блок — куда «переезжает» отложенная стоимость.

| прогон | p1r1 (0→1): b1 / b2 (avg_us) | p1r1 mid max | p2r1 (1→0): b1 / mid max | p1r2 (0→1): max avg / mid max | p2r2 (1→0): max avg / mid max |
|---|---|---|---|---|---|
| OFF-1 | **38176** / 3635 | 20171 | 8495 / 6334 | 11884 / 6017 | 6308 / 10913 |
| OFF-2 | **37874** / 8606 | 23206 | 13861 / 10414 | 9994 / 4507 | 6446 / 9549 |
| OFF-3 | **39674** / 7153 | 23214 | 10126 / 9543 | 10595 / 7398 | 5950 / 6572 |
| N=1 | 38449 / 6711 | 22366 | 12341 / 9020 | 9924 / 6750 | 5773 / 6555 |
| N=5 a | 36241 / 8531 | 22309 | 11364 / 7643 | 9910 / 8886 | **7528** / 6459 |
| N=5 b | 30927 / **12772** | 22327 | 14376 / 11090 | 10355 / 7262 | **7471** / 6673 |
| N=30 | 37626 / 8486 | 23049 | 15118 / 11445 | 10012 / 6777 | **7332** / 6306 |

**Что видно:**
- **Первый (самый тяжёлый) блок p1r1:** OFF 37.9–39.7 мс (среднее 38.6) · N1 38.4 · N5 36.2/30.9 (среднее 33.6, −13% — но в одном прогоне) · N30 37.6. **mid max ~22.2–23.2 мс одинаков во ВСЕХ условиях** (20.2–23.2 OFF; 22.3 N1/N5; 23.0 N30) → сам «тяжёлый» mid не изменился.
- **N5 просто переносит стоимость:** в N5 второй блок p1r1 = 8.5–12.8 мс против 3.6–8.6 у OFF (отложенное построение плана на кадре N+1). Сумма первых двух блоков: OFF 41.8/46.5/46.8 (ср. 45.0) vs N5 44.8/43.7 (ср. 44.2) → **−1.8% (шум)**.
- **p2r1 (1→0):** OFF 8.5–13.9; N1 12.3; N5 11.4–14.4; N30 15.1 → **не лучше** (N5/N30 чуть хуже).
- **p1r2:** OFF max avg 10.0–11.9; N1 9.9; N5 9.9–10.4; N30 10.0 → −5–6% (шум).
- **p2r2:** OFF max avg 6.0–6.4; N1 5.8; N5 **7.5**; N30 **7.3** → N5/N30 **хуже на ~1.1 мс** (в обоих прогонах) — отложенный plan build.
- **VSYNC-SKIPS presents:** p1r1 91–98/120 во всех; p2r1 20–33/120 (short window, idle после); p1r2 ~46/120; p2r2 82–101/120; blocked=0–3 (единичные, как в базе); без различий по условию.

**Вывод A/B (Moto): M3 не сокращает тяжёлое окно и не улучшает fps; N=1 эквивалентен OFF, N=5/30 слегка хуже (перенос plan-build в следующий блок).**

## 3. Почему M3 не помогает (механизм, подтверждён данными)
- В 0.5.8.1 (`HYBRID_MAX_REJECTED_RUNS=0`) на wiki/tenlux quad-plan **и так не применяется**: `QUADPLAN-AGG: hybrid=0–3 / oldpath≈все` (3 прогревочных кадра), `QUADPLAN-EXIT reason=no-plan` (126–141 на фазу), `QUADPLAN-PLAN rejected_runs=0` — это только служебный контекст; план main-страницы отбрасывается (rejected>0).
- План кэшируется по content-hash (`plan_cache_key`/`CACHED_PLAN` в `quad_plan.rs`); после поворота новый display list → **одно** построение (cache miss), затем hits. Стоимость построения, по diag (`QUADPLAN-CACHE build_avg_us=6`), невелика; тяжёлое окно — это **первая отрисовка нового списка после resize** (oldpath paint/replay + submit: `PFRAME avg 38 мс`, `PFRAME-PHASES: mid 22 мс, submit 22 мс`, `raster 1–2.3 мс`) — его M3 не трогает.
- M3 лишь откладывает единственный plan build на кадр N+1 → виден перенос стоимости (b2 8.5–12.8 vs 3.6–8.6 мс) при неизменном mid max.
- Следовательно, гипотеза «план не успевает/пере-планируется каждый кадр» для 0.5.8.1 не подтверждается: план строится один раз; «прогрев» — не plan build.

## 4. Проверка регрессий (портрет, флинг-LBSwap fps; Moto, та же APK; OFF vs N=5; 6 быстрых флингов, `LBSwap fps=` активные ≥20; 2–3 прогона)
| сценарий | OFF | N=5 | вывод |
|---|---|---|---|
| wiki en (remote) | med 107.2, 104.9 (ср. 106.1) | med 97.3, 108.6 (ср. 103.0) | шум, регрессии нет |
| tenlux | med 66.2, 64.0, 50.0 (медиана 64.0) | med 58.4, 59.8, 59.2 (медиана 59.2) | в пределах разброса (OFF 50–66, N5 58–60); N5 при этом hybrid 0 vs 3 (M3 заменял hybrid→oldpath) — не хуже |
| x500 (media-test, `webgl3d.html?n=500`, 22 с) | med 102.2 / 103.0 | med 103.1 | без изменений (порог QA ≥104 — у QA 104.8; наши 102–103 как в прежних замерах) |

- **0 крашей:** `FATAL EXCEPTION` = 0 во всех прогонах (rotation + fps + x500); logcat чистый; ANR не наблюдались.
- **Пиксель-контроль статики:** сравнение pre-скриншотов (один и тот же статический контент, OFF vs N5): wiki remote — 99.82% пикселей идентичны (0.18% отличий — динамический контент Main_Page «On this day»/картинка, maxdiff 244); tenlux — 30% отличий (анимация/hero), x500 — анимация; на статической локальной wiki-copy — см. §5 (Tecno/локальная копия). Поскольку в 0.5.8.1 на этих страницах path и так oldpath (hybrid 0–3), M3 не меняет отрисовку; статический пиксель не страдает.

## 5. Tecno (контроль поворота; короткое окно ~5 мин) — без регрессий, без эффекта (rv2off → M3 = no-op)

**Условия:** Tecno KL7 (G57, rv2off), `Limes-059-warmup-m3.apk` (vc56) поверх финала 0.5.8.1; флаги `gpu-compositor-active` + `gpu-diag` (+ `oldpath-after-resize`=5 для ON); remote wiki Main_Page (200); `m3_rot.ps1 -Dev T`: та же последовательность 0→1→0→1→0 (6 с + 2 флинга + 2 с на фазу); OFF (`toff1`) и N=5 (`tn5a`); `accelerometer_rotation=0` только на время теста → возвращён 1, user_rotation 0; stayon=7/timeout=1800000/peak=120/min=60/tran=120 не трогались.
| фаза | OFF: b1 avg_us / mid max | N=5: b1 avg_us / mid max |
|---|---|---|
| p1r1 (0→1) | 27719 / 16582 | 27883 / 16922 |
| p2r1 (1→0) | 4407 / 4139 | 5087 / 4105 |
| p1r2 (0→1) | 7101 / 5665 | 7471 / 4776 |
| p2r2 (1→0) | 6768 / 4967 | 6860 / 6156 |
- **Идентично в пределах шума** (p1r1 27.7 vs 27.9 мс; mid 16.6 vs 16.9 мс) → **ни выигрыша, ни регрессии**; на Tecno hybrid не используется никогда (`rv2off`), поэтому M3 — no-op (как и ожидалось). `WARMUP-M3` строки в diag есть (25 в сегменте p1r1) → флаг активен. `FATAL EXCEPTION` = 0; VSYNC presents ~те же (98/12, 9/117/8, 33/68, 87/21 vs 98/14, 6/116/5, 24/95, 82/52 — 60↔120 churn Tecno).
- Прогоны: `m3-toff1-*`, `m3-tn5a-*` (p0/p1r1/p2r1/p1r2/p2r2 + logcat + rest.png).

**Пиксель-контроль статики (Moto, локальная wiki-copy `wiki-copy`, статический контент, 12 с после загрузки, OFF vs N=5):**
- Контентная область (y 110..2340): **0 отличий** (maxdiff 0, 0 px).
- Единственное отличие — известная динамическая зона **x 85..323, y 50..82** (1955 px, max 244; лого/баннер, ср. 059-GATES:38); т.е. статика по пикселям не изменилась.
- Артефакты: `m3fps-static-off-pre.png`, `m3fps-static-n5-pre.png`.

**Состояние после работы:** Tecno — финал `0.5.8.1` vc56, флаги только `gpu-compositor-active.flag`, `peak_refresh_rate=120.0`, `min_refresh_rate=60`, `tran_refresh_mode=120`, stayon=7, timeout=1800000, accel=1, user_rotation=0, unlocked; Moto — финал `0.5.8.1` vc56, только `gpu-compositor-active.flag`, stayon off/timeout 60000, accel=1/user=0, tenlux, unlocked; `adb reverse` сняты; node-серверы 8138/8139/8140 остановлены; lb-msaa clean `feat/057-candidate`.

## 6. Артефакты
`m3_warmup_patch.py` (патч), `p425-build-warmup-m3.sh`, `build-059-warmup-m3.log`, `Limes-059-warmup-m3.apk`; `m3_rot.ps1`, `m3_fps.ps1`, `m3_analyze.py`, `m3_summary.py`, `m3-analyze.json`; `m3-m3off{1..3}-*`, `m3-m3n1a-*`, `m3-m3n5a/b-*`, `m3-m3n30a-*` (p0/p1r1/p2r1/p1r2/p2r2 + logcat + rest.png); `m3fps-*` (fps-прогоны + pre.png), `m3-pilot*` (пилоты 0.5.8.1: local wiki/remote wiki).

## 7. Итог
- **M3 не помогает** на 0.5.8.1: тяжёлый первый блок после поворота остаётся ~38 мс avg / mid max ~22 мс при любом N (1/5/30); выигрыш N5 в первом блоке (−5 мс в среднем) компенсируется ростом второго блока; p2r2 N5/N30 хуже на ~1 мс. Причина — в 0.5.8.1 hybrid и так выключен на wiki/tenlux (rejected>0), а тяжёлое окно = первая отрисовка нового display list, не plan build.
- **Рекомендация: НЕ БРАТЬ** (флаг default OFF, ветка `feat/059-warmup-m3` @`ba4d70d3ec1e` — только тест; в 0.5.9 не мержить). Для прогрева нужен другой рычаг (M1 условный сброс store_damage / M4 fill-rounded-ring → hybrid и т.п.) — отдельные треки.
