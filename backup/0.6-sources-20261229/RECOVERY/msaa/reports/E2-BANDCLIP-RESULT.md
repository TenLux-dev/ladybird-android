# E2-BANDCLIP-RESULT — store-level band-clip (E2-minimal) + scroll-shift fix + находка `renderer-v2-off.flag`

**Дата:** 27.12.2026, 20:04–20:42 VLAT · **Исполнитель:** q4-jit-dev · **Задача lead:** E2 (MVP-1 store-level band-clip) в ветке `feat/vc53-scroll-shift` (worktree `/root/lb-scrollshift`), замер на Tecno; параллельно msaa-dev — E-hybrid.
**Статус:** **E2-minimal ПОДТВЕРЖДЁН** (клип полосы на канвасе page-стора режет GPU-растр: `gpuWait p50 36.5 → 7.9–10.3 мс`, `LBSwap 15–21 → 56–72 fps`). Побочная находка: **`renderer-v2-off.flag` (старый replay вместо quad-plan) один даёт `gpuWait 9.6–10.5 мс`, `LBSwap 48–69 fps`**; rv2off+band-clip — `7.1 мс`, `57–90 fps`; на Moto rv2off x500 median 102.2 vs base 104.8 (−2.5%) → только G57-гейт. scroll-shift (store-level) реализован; fix2 проверен на Tecno (§4a): `shifted` ≥150, band 0–29%, rust=1, 0 крашей, скрины чистые, но gpuWait 12.9 мс / LBSwap 30–54 — хуже band-clip-без-shift и rv2off. Tecno возвращена в owner-state (20:39:10: vc53 std, только gpu-compositor-active, timeout 60000/stayon 0, unlocked, HaGeZi probe ok); Moto — контроль q4-qa/msaa.

---

## 0. TL;DR

| Конфиг (Tecno KL7, tenlux, 3 свайпа, флаги `perf-stats`+`gpu-sync`, vc53-база) | gpuWait p50 / p95 | кадр p50 | tick p95 | presentCall p50 | LBSwap fps (скролл) |
|---|---:|---:|---:|---:|---:|
| **base** (vc53-i32-q1 std; renderer-v2 ON = quad-plan) | **36.5 / 56.2 мс** | 38.5 мс | 54.9 мс | 0.14 мс | **15–21** |
| **E2 band-clip 10%** (v2 ON; клип page-стора `bandPx=258 из 1336×2584`) | **7.9–10.3 / 11.4–12.0 мс** | 8.6–11.2 мс | 13.7 мс | 0.14 мс | **56–72** |
| **rv2off** (`renderer-v2-off.flag`, старый replay, без клипа) | **9.6–10.5 / 12.3–13.0 мс** | 10.4–11.2 мс | 11.9 мс | 0.14 мс | **48–69** |
| **rv2off + band-clip** | **7.1–7.2 / 9.7–9.9 мс** | 7.7 мс | 8.4–9.1 мс | 0.14 мс | **57–90** |
| shift3 (`rv2off`+`scroll-shift.flag`, fix1; shifted=2 / fallback≈450) | 10.4–11.7 / 13.9–17.7 мс | 11.1–12.4 мс | 11.3–13.2 мс | 0.15 мс | 44–63 |
| **fix2** (bandclip3, v2 ON, `scroll-shift.flag=800`, slow drag + 2 флинга) | **12.9 / 60.5 мс** (одно окно n=120, весь run) | 13.7 мс | 15.1 p50 / 65.7 p95 | 0.15 мс | **30–54** (LBSwap: 14.9, 44.7, 29.8, 35.4, 53.9) |
| shift4 (fix2, ранний невалидный заход до команды стоп) | невалиден — приложение стартовало поздно (20:32:58), лог снят 20:33:18 до загрузки (diag: snap_len=0) | — | — | — | — |

- **E2-minimal:** клип полосы **на канвасе page-стора до пейнта** реально уменьшает работу Skia/GPU, а не только блит: gpuWait 36.5 → 8–10 мс (≈4×), кадр 38.5 → 8.6–11.2, LBSwap 15–21 → 56–72 fps, 0 крашей. Скрин `e2/rv2off-bench.png` (полоса) показывает, что перерисована только нижняя полоса (остальное — старый кадр) — клип работает буквально.
- **Находка:** «30 мс» на дефолтном кандидате — это **quad-plan hybrid (renderer v2)** (`renderer_v2_enabled()` ON по умолчанию): `QUADPLAN-HYBRID accepted_quads≈274–295`, `QUADPLAN-DRAW rects=30–50, draw_us 6–112 мс` (diag.log). При `renderer-v2-off.flag` (старый replay) полный кадр стоит **~10 мс** → quad-plan на G57 **~3.5× дороже**. `rv2off + band-clip` — 7.1 мс, 57–90 fps.
- **Кандидат в «быстрый 60 fps»:** `renderer-v2-off.flag` (или девайс-гейт только для Mali-G57) — если качество/страницы ок и Moto-контроль приемлем. **Moto x500 (q4-qa, финал, 3 прогона):** base (vc53 std, та же сессия) = 105.0 / 102.6 / 104.8 → **median 104.8**; **rv2off = 101.8 / 95.2 / 103.0 → median 101.8** (−2.9%, min 95.2) → **ниже цели ≥104**; fence чист, 0 крашей. **scroll_probe (tenlux, rv2off ×3=9 репов):** medians **8.33–8.46**, все good; p95 16.67–16.76 (6), 8.62, 22.96, 56.07; jank15 12.7–19.0 (6), 3.2, 27.8, 46.0; base same-session: medians 8.34–8.44, p95 16.77–41.88, jank 15.1–43.1 → **хвосты шумные в обоих**, «rv2off хуже по каденции» не утверждаем, медиана 8.34 ✓. → для релиза разумно **только Mali-G57 гейт** (как present-mode vc48), не глобально; на Moto rv2off = −2.9% x500 (в пределах, но ниже цели).
- **fix2 (scroll-shift) — сработал, но не быстрее band-clip/rv2off:** `shifted` ≥150 (в логе 1,2,3,30,60,90,120,150), `band` 29% → 13% → 12% → 0–3%, `delta` 1.7–673 px, `rust=1`, 0 крашей; **`gpuWait p50=12.9 мс` p95 60.5** (одно окно n=120 на весь run), кадр 13.7, tick p50 15.1, **LBSwap 30–54 fps** — хуже, чем band-clip без shift (7.9–10.3 мс / 56–72) и rv2off (9.6–10.5 / 48–69): shift-путь добавляет полный копир истории стора (snapshot→history+flush) и полный shift-блит (~3–5 мс), а p95 60 мс — fallback-полные кадры (реверс/пауза `delta=0`, первый кадр с band 29%). Детали — §4a.
- **Почему quad-plan дорог — гипотезы** (не доказано): 30–50 отдельных draw-вызовов (quad-блиты из content-cache + glyph/raster runs) vs один replay-проход; `QUADPLAN-REPLAY runs=60, us_avg=31 µs` (CPU дёшево) → дорого на GPU: много мелких текстур/блендинга/glyph-quads; `QUADPLAN-SPLIT glyph_us` до 14 мс; rejected runs `fill-rounded-ring` 18–22 + scrollbar. Проверять: atrace/perfetto GPU + `QUADPLAN-DRAW`/`SPLIT` разбивка, A/B `renderer-v2` части (content-cache vs quad-blit), возможно `tiles` путь (`QUADPLAN: tiles=false` — тилы в candidate есть, но не активны на Android-пути).

---

## 1. Что сделано (ветка, коммиты, APK)

**Ветка `feat/vc53-scroll-shift`** (worktree `/root/lb-scrollshift`, от `feat/vc53-i32-q1` @`737ae94214e`):
| коммит | что |
|---|---|
| `1ac102d07c4` | (до E2) offset из Rust: `compositor_scroll_shift_actual_offset_um()/_actual_sticky()`, C++ использует в `begin_frame` (прототипный blit-shift) |
| `29ddae4ca8b` | **E2:** `band-clip-bench.flag` + **scroll-shift MVP на уровне стора** в `CompositorState::begin_painting`/`end_painting`: (а) delta из Rust (snapshot), (б) history-копия page-стора (в `end_painting`: snapshot→RenderTarget history + flush), сдвиг `drawImage(history, 0, −shiftPx, kSrc)` в стор, (в) `clipRect` полосы (+2 px) **на канвасе стора до SkiaPainter**, save/restore (после уничтожения painter — `restoreToCount`), (г) fallback: нет истории/размер/`rust_off==INT64_MIN`/sticky/delta=0/gap≥150 мс/реверс/`|delta|>maxDelta`; `maxDelta` — числом в `scroll-shift.flag` (default 420); логи `STORE-SHIFT: shifted/fallback band=% rust=`; флаги default OFF |
| `281ff61efba` | **fix1:** offset брать из `presented_scroll_state_snapshot` (а не из `scroll_offsets` реплея — `placement::raster_scroll_offsets` обнуляет anchor viewport-скроллера → публиковался 0); логи `SCROLL-SHIFT-RUST` в diag.log + `off=/last=` в fallback |
| `6882f6edda0` | **fix2:** публиковать offset на **каждом `prepare_frame`** (страница рисуется quad-plan'ом; `replay_with_scroll_offsets` зовётся редко — 3 раза за прогон; offset «стоял» ступеньками 13337→14133→14575 px → fallback) |

**APK (все — vc53/0.5.7, TenLux, JIT ON, собраны в lb-msaa):**
- `Limes-057-vc53-bandclip.apk` — 95 602 167 Б, sha256 `223f35f58db4c0b8162c71330c294bb3933c59feaf748671bf798db95726ace3` (bench, до fix1)
- `Limes-057-vc53-bandclip2.apk` — 95 602 383 Б, sha256 `0f4ecce164912dd6e1f38e2eedbe295da43a1ee2f7d11ec3567908576219515e` (fix1+diag; на нём сняты **все цифры таблицы**, кроме shift4)
- `Limes-057-vc53-bandclip3.apk` — 95 602 387 Б, sha256 `6c0a3fdf5b972a41ebc25dc6c88fe0d4803783ed8937d55546ff79f1455e774b` (fix2; **не проверен** — shift4 невалиден)
- База для сравнения: `release-057/Limes-057-vc53-i32-q1.apk` (`f180d771…`), на устройстве — stock-кандидат.

Все прогоны: Tecno KL7, `https://tenlux.tech/limes/release-0.5.5/`, `am force-stop` → launch → sleep 11 → `input swipe 540 1900 540 900 80` ×3 (паузы 3 с) → sleep 4 → `logcat -d`. Флаги: `perf-stats.flag`, `gpu-sync.flag` (+ extras). Скрипт: `release-058/e2/e2-test.ps1`, логи `release-058/e2/e2-<tag>-{logcat,diag,crash}.txt`, скрины `e2-<tag>.png`.

---

## 2. Метрики (сырые окна, Tecno)

Все значения — из `FRAME-COST(gpu-sync) gpuWait p50/p95`, `FRAME-COST(compositor)`, `FRAME-COST(present)`, `DVFS-DIAG tick p95`, `LBSwap fps=` (значения в скролле, без idle-выбросов).

| run | флаги | gpu-sync окна (p50/p95, мкс) | кадр p50 (мкс) | LBSwap fps (скролл) |
|---|---|---|---:|---|
| base | perf+gpu-sync | 36539/56175 | 38504 | 18.7, 21.1, 17.2, 15.4, 16.4 |
| bench | +band-clip-bench.flag (empty → 258 px) | 10283/11427; 8517/11228; 7887/12041 | 11171; 9333; 8592 | 56.4, 59.1, 70.5, 63.8, 71.6, 65.2 |
| rv2off | +renderer-v2-off.flag | 9646/12318; 10465/13032; 10481/12923 | 10366; 11192; 11199 | 55.4, 47.9, 69.4, 55.1, 68.9, 49.9 |
| rv2off-bench | +renderer-v2-off.flag,band-clip-bench.flag | (первое окно не попало в вывод); 7140/9711; 7172/9878 | 7674; 7732; 7770 | 58, 57.6, 89.8, 66.2, 89, 65, 89(?) |
| shift3 | +scroll-shift.flag,renderer-v2-off.flag,gpu-diag.flag | 11677/17663; 10404/14364; 11040/13904 | 12387; 11078; 11680 | 43.9, 50.7, 60.0, 62.1, 63.3, 57.8, 44.8 |
| shift2 | +scroll-shift.flag,gpu-diag.flag (v2 ON, fix1) | 42991/63489 (все fallback) | 44114 | — |
| shift4 | +scroll-shift.flag(800),gpu-diag.flag, **renderer-v2-off** (остался от shift3!) | — (невалиден: приложение стартовало поздно) | — | — |

Примечания: base снят в 20:05, bench 20:10, rv2off 20:25, rv2off-bench 20:26, shift3 20:24 — т.е. **не интерлив**; разброс gpuWait между окнами одного run ±1–2 мс; rv2off-окна стабильны 9.6–10.5. `presentCall p50` во всех run — 0.14–0.17 мс (swapchain shared, как и раньше; не изменился). `LBSwap fps` — мгновенные окна по 1 с; в скролле беру значения >30.

**Вывод по E2:** единственное отличие bench от base — клип page-стора на нижние 258 px (10%) до пейнта → gpuWait −72…−78%, кадр −71…−78%, LBSwap ×3–4. Т.е. **растр страницы реально режется клипом на канвасе стора** (SkiaPainter/quad-plan рисуют только полосу; `clipIRect` в `SkiaPainter::start_canvas` пересекается с нашим клипом; save/restore отработал — ghost нет, 0 крашей). Это и есть главный результат E2-minimal.

**Почему rv2off+band-clip лучше bench (7.1 vs 8–10 мс):** старый replay-путь дешевле quad-plan; band-clip поверх него даёт 7.1 мс / tick p95 8.4–9.1 / LBSwap до 90.

---

## 3. Диагностика: quad-plan hybrid (renderer v2) — что отключает `renderer-v2-off.flag`

`diag.log` (флаг `gpu-diag.flag`) на дефолтном кандидате (shift2, v2 ON):
```
QUADPLAN-HYBRID: n=2 accepted_quads=123 rejected_runs=11 reasons={"fill-rounded-ring": 10, "paint-scrollbar": 1}
QUADPLAN-PLAN: n=1 quads=122 rejected_runs=11 raster_runs=84 ...
QUADPLAN-DRAW: n=1 rects=30 draw_us=112104
QUADPLAN-SPLIT: ... glyph_us=14459 ...
QUADPLAN-REPLAY: runs=60 us_sum=3169 us_avg=52
QUADPLAN: tiles=false reason=ok
```
(на прокрученной странице: `accepted_quads=274–295`, `rejected_runs=19–23` (`fill-rounded-ring` 18–22, `paint-scrollbar` 1), `QUADPLAN-DRAW rects=30–50`, `draw_us` 6–112 мс, `QUADPLAN-DEVEL: QUADPLAN-CACHE hits=2 misses…`, `QUADPLAN-REPLAY runs=60 us_avg=31`.)

- `renderer_v2_enabled()` (`Libraries/LibCompositing/Rust/src/lib.rs:47`) — «MVP-1 content-cache + quad-blit fast path of renderer v2. **On by default**»; `renderer-v2-off.flag` (или `renderer-v2.flag`=0/off/false) выключает → падение на старый replay (`display_list::replay`).
- `renderer_v2_enabled` есть уже в тегах **0.4.9 / 0.5.5 / 0.5.6** (`git grep` в `release/0.4.9` и др. — 1 вхождение) → **это не новая фича 0.5.7**: «старый рендер» = путь без renderer v2; quad-plan — часть renderer v2 (коммит `a1281429bd4` «renderer v2: restored from full patch 075…»). Т.е. флаг-выключатель существует давно; на G57 просто выяснилось, что дефолт (v2) дорог.
- `QUADPLAN: tiles=false` — upstream-тилы (`presenting/tiles.rs` + `TileKeying`) в кандидате есть, но на Android-пути не активны (`window_server` нет; путь `draw_quad_plan` возвращает `Some` → tiles-ветка не идёт). Это отдельный возможный рычаг (см. DIRTY-RASTER-PLAN §4).
- **Почему quad-plan ~3.5× дороже (гипотезы, не доказано):** (1) 30–50 draw-вызовов (quad-блиты content-cache + glyph/raster runs) vs один replay-pass — на Mali-G57 выше fixed cost draw/блендинга; (2) glyph/raster runs (`QUADPLAN-SPLIT glyph_us` до 14 мс) + `QUADPLAN-REPLAY` rejected-раны; (3) возможный overdraw/blending мелких квадов; CPU-часть дешева (`us_avg` 31–52 µs). Как проверить: atrace/perfetto GPU (gpu freq/util), A/B части renderer-v2 (content-cache vs quad-blit), счётчики `QUADPLAN-CACHE/DRAW/SPLIT` в скролле, размеры/число квадов; на Moto quad-plan, судя по всему, не проблема (x500 base 105), т.е. это G57-специфичная стоимость draw/блендинга — вероятно, лечится уменьшением числа draw/слиянием квадов или device-гейтом.

---

## 4. scroll-shift (store-level) — что вышло, что осталось

**Реализация (ветка, коммиты выше):**
- `band-clip-bench.flag` — E2-minimal: статический клип нижней полосы (`bandPx` = число из файла или 10% высоты стора) на канвасе page-стора в `CompositorState::begin_painting` (до `make<SkiaPainter>`), `save`; в `end_painting` после `adopt_own(painter)` — `restoreToCount(saved)`. Только `resources==Page`, самый внешний пейнт (`m_painting_context_ids.size()==1`), AHB-стор. Без истории/сдвига — measurement-only (картинка вне полосы stale, см. `e2/rv2off-bench.png`).
- `scroll-shift.flag` (MVP-1): тот же хук: `rust_off = compositor_scroll_shift_actual_offset_um()` из Rust (snapshot), `delta = off − last_painted`; условия shift: history valid, `off/last` валидны, `!sticky`, `delta≠0`, `|delta|≤maxDelta` (число из флага, default 420), gap<150 мс, то же направление; `shift_px = llround((delta+residual)/1000)` (device px); сдвиг стора: `drawImage(history_snapshot, 0, −shift_px, kSrc, nearest)`; клип = полоса (`[H−s, H]` вниз / `[0, s]` вверх, +2 px запас) на канвасе стора; `SkiaPainter` рисует только полосу; после пейнта — `restoreToCount`, затем history: `store snapshot → RenderTarget history` (`drawImageRect` 1:1 kSrc) + `flush`. Логи: `STORE-SHIFT: shifted=N shiftPx=… delta=…мкс band=…% rust=…` / `fallback=… ok= gap= dir= sticky= rust= off= last=`. OFF = база 1:1.
- Rust: `publish_scroll_shift_actual_offset(frame_inputs)` — viewport-запись `compositor_scroll_table().nodes.find(is_viewport)` → `presented_scroll_state_snapshot.device_offsets()[scroll_node_index]` → `off_um = round(−y*1000)`; sticky = любой `SpatialData::Sticky`; вызывается в `replay_with_scroll_offsets` и (fix2) в `prepare_frame` каждого кадра; `SCROLL-SHIFT-RUST` в diag.log.

**Что выяснилось (диагностика):**
1. **fix1:** `scroll_offsets` внутри `replay_with_scroll_offsets` — это raster-space offsets; `placement::raster_scroll_offsets` **обнуляет anchor пространства** (viewport-скроллер) → публиковался 0 → delta=0. Перешёл на `presented_scroll_state_snapshot` — offset пошёл (diag: `y_snap=-13337.778`, nz=[(1,−13337.778)]).
2. **fix2:** страница в кандидате рисуется **quad-plan'ом** (`draw_quad_plan`), `replay_with_scroll_offsets` зовётся редко (3 publish за прогон) → offset «стоял»; публикация перенесена в `prepare_frame` (каждый кадр). cargo check ок; **проверено на устройстве** (bandclip3, §4a): `shifted` ≥150, delta 1.7–673 px, band 0–29%, `rust=1`, 0 крашей; gpuWait p50 12.9 мс, LBSwap 30–54. Ранний заход shift4 (20:32:58, до команды стоп) был невалиден — заменён этим прогоном.
3. **Trajectory offset'а (shift3, v2-off, publish per replay):** `SCROLL-SHIFT-RUST` n=1..10: 0 → 468.8 → 1801.8 → 2380.4 → 2838.4 → 3341.4 → 3837.7 → 4380.6 → 4843.2 → … → 9960.6 px (n=20). Дельты при флинге **460–580 px/кадр** (и стартовый 1333 px) → **> maxDelta 420 → fallback**; на медленных участках delta=374 px → shift срабатывал: `shifted=1/2 shiftPx=374 band=14% rust=1`. `fallback` ≈450; `delta=0` — кадры без изменения snapshot (паузы/остановка) → fallback; `rust=1`, `sticky=0`.
   → **maxDelta 420 мал для флинга** (460–580 px/кадр): в shift4 передал `scroll-shift.flag=800`; с ним hit-rate должен вырасти (band ~18–22%), но замер не состоялся.
4. **Честно:** в shift3 (v2-off) gpuWait 10.4–11.7 ≈ rv2off без shift (9.6–10.5) — потому что shift'ов было всего 2. С fix2+maxDelta 800 (v2 ON, §4a): shift'ов ≥150, но gpuWait p50 12.9 мс / LBSwap 30–54 — **хуже band-clip-без-shift (7.9–10.3 / 56–72) и rv2off (9.6–10.5 / 48–69)** из-за полного копира истории + полного shift-блита и fallback-полных кадров (реверс/пауза). Механизм работает, но в текущем виде не конкурент rv2off. Held-vs-after пиксель-диф не снимался (только визуальная проверка скринов: ghost/швов не видно). Известные ограничения MVP: гуттер скроллбара в клип не добавлен в store-варианте (скроллбар может пропадать при shift-кадрах), fixed не детектируется (только sticky), анимации/WebGL — fallback не автоматический (только sticky/размер/история), context/tab switch не сбрасывает историю, при `band-clip-bench.flag` одновременно shift не идёт (bench перекрывает).

---

## 4a. fix2 — финальный замер scroll-shift на Tecno (20:38–20:39, bandclip3)

**Флаги:** `perf-stats.flag`, `gpu-sync.flag`, `gpu-diag.flag`, `scroll-shift.flag=800` (**без** `band-clip-bench.flag` — в коде bench-ветка `if (band_state.band_px>0)` перекрывает shift; если нужны оба, shift не пойдёт; band-clip без shift снят ранее (bench)). Сценарий: install bandclip3 (`6c0a3fdf…`) → force-stop → tenlux → sleep 15 → **медленный драг** (DOWN 540 1400 → MOVE 1300/1200/1100/1000/900/800 по 120 мс) → скрин `e2-fix2-drag.png` → UP → sleep 2.5 → **2 флинга** `input swipe 540 1900 540 900 80` (паузы 2.2/2.8 с) → скрин `e2-fix2.png` → logcat/diag.

**STORE-SHIFT (лог):** `enabled (maxDelta=800px; gap<150ms; same direction; offset=rust)`;
`shifted=1 shiftPx=673 delta=673px band=29%`; `shifted=2 shiftPx=303 band=13%`; `shifted=3 shiftPx=274 band=12%`; `shifted=30 shiftPx=20 band=1%`; `shifted=60 shiftPx=2 band=0%`; `shifted=90 shiftPx=76 band=3%`; `shifted=120 shiftPx=4 band=0%`; `shifted=150 shiftPx=2 band=0%` → **shifted ≥150**, `rust=1`, `sticky=0`; fallback: только старт (`ok=0`, rust=0→1, off=0) и `fallback=30 delta=0 dir=0` (смена направления/реверс → fallback, как задумано), остальные — паузы `delta=0`. Т.е. **maxDelta=800 действительно нужен**: первый/флинговые шаги 274–673 px > дефолтных 420; с 420 они бы падали в fallback.
**Метрики (одно окно `gpu-sync` n=120 на весь run — включает загрузку/драг/флинг; не чистый A/B):** `gpuWait p50=12.9 мс` (p95 60.5), `кадр p50=13.7 мс`, `flush p50=13.6`, `presentCall p50=0.15 мс`, `tick p50=15.1 / p95=65.7 / max 117.7 мс`; `LBSwap fps` 0.7/0.3/3.6/2.3 (load) → **14.9, 44.7, 29.8, 35.4, 53.9** (скролл ~30–54).
**Скрины:** `e2-fix2-drag.png` (середина драга, страница у верха): полная вёрстка, заголовок/типографика/код-спаны/скроллбар — корректны, **ghost/швов не видно**; `e2-fix2.png` (после флингов, прокрученная таблица «DNS-проверка / DoH: холодный старт / Скроллбар: дефолт»): вёрстка/текст/цвета корректны, **ghost/швов не видно**, скроллбар на месте. 0 крашей/ANR.
**Вывод:** fix2 **работает** (store-level shift на quad-plan пути: реальный delta из Rust, band/%, rust=1, 0 крашей), но **не даёт выигрыша vs band-clip-без-shift и rv2off**: 12.9 мс p50 / 30–54 fps против 7.9–10.3 мс / 56–72 (bench) и 9.6–10.5 мс / 48–69 (rv2off). Причины: (1) shift-путь платит **полный копир истории** (store snapshot→history RenderTarget + flush, 3.4 Мп) и **полный shift-блит** (3.4 Мп) каждый shift-кадр (~+3–5 мс к GPU); (2) band после первых кадров маленький (0–3% при delta 2–76 px), т.е. экономия растра уже небольшая, а копиры остаются; (3) p95 60 мс — fallback-полные кадры (реверс/пауза/первый кадр с band 29%) — они дорогие (quad-plan 36 мс); (4) одно окно n=120 на весь run (включая load) — p50/p95 смешанные; LBSwap-окна короткие.
**Что это значит для MVP-1:** механизм (клип+сдвиг на канвасе стора) валиден и проверен; для реального выигрыша shift-путь нужно удешевить: (а) **не копировать историю целиком каждый кадр** (self-snapshot/два стора ping-pong, или копировать только полосу/изменённое), (б) **не делать полный shift-блит** (рисовать историю частями/по полосам, либо отказаться от shift в пользу band-clip+тайлов), (в) убрать fallback-полные кадры на реверсе/паузе (band-clip при delta=0 не нужен shift — можно просто перерисовать полосу/ничего), (г) увеличить maxDelta по умолчанию (≥800) или бандить флинг. Ср. с `rv2off`: он даёт 60 fps без всей этой механики — поэтому как «быстрый 60 fps» shift сейчас **не конкурент** rv2off; как основа dirty-raster (band/tile) — подтверждён.

---

## 5. `renderer-v2-off.flag`: корректность / качество (что успел)

- **Tecno, tenlux:** скрин `e2/rv2off.png` — страница корректна: тёмная тема, таблица (2 колонки), заголовок «Secure DNS: HaGeZi Root и AdGuard DNS…», текст/код-спаны/иконки — без обрезки/наложений/цветовых артефактов; скролл работает. Сравнение с base-скрином (`e2-base.png`) — визуально то же (разные позиции скролла).
- **shift3 (rv2off+shift, fallback'и):** `e2/rv2off.png`/`e2-shift3.png` — корректно (после падений shift'ов полный кадр восстанавливает).
- **Moto (q4-qa, финал):** x500: base **105.0 / 102.6 / 104.8 → median 104.8**; rv2off **101.8 / 95.2 / 103.0 → median 101.8** → **−2.9%** (ниже цели ≥104), fence чист, 0 крашей. scroll_probe (tenlux, rv2off ×3): medians **8.33–8.46** все good; p95 16.67–16.76 (6 репов), 8.62, 22.96, 56.07; jank15 12.7–19.0 (6), 3.2, 27.8, 46.0; base same-session medians 8.34–8.44, p95 16.77–41.88, jank 15.1–43.1 → **хвосты шумные у обоих**; медиана 8.34 ✓. **Скрины rv2off (Moto):** `e2/moto-rv2off/page-tenlux.png` ✓ (тёмная тема, зелёные акценты, код-чипы, вёрстка корректна), `page-wiki.png` ✓ (ru.wikipedia — вёрстка/цвета/шрифты корректны, но попала на «нет статьи»; переснять статью — в работе), **habr — не снялся** (скрин = tenlux, VIEW не сработал; переснимается q4-qa после Moto free). → **на Moto rv2off чуть хуже по x500 (−2.9%)** → для релиза — только Mali-G57 гейт (флаг/девайс-гейт по Vulkan deviceName, как present-mode в vc48), не глобально; др. страницы — частично (tenlux/wiki ✓, habr — нет).
- **Другие страницы (habr/wikipedia/…):** на Tecno **не проверял** (Tecno возвращена); на Moto — за q4-qa (если успеет) / остаётся на следующий шаг. Риск: старый replay-путь — это проверенный upstream путь (был дефолтом до renderer v2, в 0.4.x/0.5.5), но на текущем кандидате его давно не гоняли как основной; нужны 2–3 страницы + 10-мин стабильность + память.
- **Moto-подтверждение fix2 (msaa-dev, `NIGHT-MOTO-SHIFT-RV2OFF.md`, прогон `clean2`, bandclip3, `scroll-shift.flag=800`, v2 ON, без band-clip-bench):** **shifted=690** (shiftPx +104…+297 → после реверса −147…−1; band 0–13%, пик 13%; fallback=10 — только init/нулевой сдвиг), `SCROLL-SHIFT-RUST` n до **900+** (публикация каждый кадр), 0 крашей, 5 скринов чистые (midfling/after/after3/midrev/afterrev — ghost/обрезок нет) → **fix2 корректен и на Moto** (реверс/fallback-семантика ок). rv2off на Moto (3 страницы, fresh launch): **tenlux ✓, en.wikipedia Main_Page ✓** (чисто, 0 крашей), **habr — пустая тёмная страница, но и на baseline (без rv2off) тоже пустая → не регрессия rv2off** (сеть/DNS); у q4-qa habr-скрин был фактически tenlux (повторный `am start` в ту же activity не навигирует). Moto возвращена owner 0.5.5. (**Новое правило владельца с 21:50:** Moto — тестовый телефон, на 0.5.5 между тестами не откатываем; см. `MOTO-TEST-RULE.md`.)

---

## 6. Что не успел / что дальше

1. **fix2 shift-замер — ВЫПОЛНЕН** (bandclip3, v2 ON, `scroll-shift.flag=800`, §4a): `shifted` ≥150 (delta 1.7–673 px, band 0–29%), rust=1, 0 крашей, скрины чистые; gpuWait p50 12.9 мс / p95 60.5, LBSwap 30–54 → **хуже band-clip-без-shift и rv2off**. Осталось: (а) удешевить shift-путь (history copy/blit, self-snapshot/2-стора, без полного копира), (б) held-vs-after пиксель-диф, (в) при желании — Moto-повтор (2–3 мин) для проверки, что механизм не ломает Moto (не делал — Moto у msaa/q4-qa).
2. **rv2off на Moto (q4-qa, финал):** x500 rv2off median **101.8** vs base 104.8 → −2.9%; scroll_probe medians **8.33–8.46** (хвосты шумные у обоих); скрины tenlux ✓, wiki ✓ (но «нет статьи»), **habr не снялся** (переснимается q4-qa после Moto free); 0 крашей. Осталось: habr/статья wiki + память/10-мин стабильность.
3. **rv2off на Tecno:** другие страницы + 10 мин стабильность/память — не делал.
4. **Почему quad-plan дорог** — гипотезы §3; нужен atrace/perfetto и разбивка `QUADPLAN-SPLIT/REPLAY/CACHE`; если окажется «много draw/glyph квадов» — оптимизировать (слияние/меньше квадов) или оставить rv2off для G57.
5. **Решение по «быстрому 60 fps»:** rv2off (только Mali-G57 флагом/девайс-гейтом — по аналогии с present-mode vc48; глобально — только если Moto/др. страницы ок) — **кандидат**: Tecno 48–69 fps (rv2off) / 57–90 (rv2off+band-clip), 0 крашей; но проверить Moto x500/scroll, качество на 2–3 страницах, память/нагрев. Альтернатива/дополнение: E2 band-clip (при v2 ON даёт 56–72 fps) — но это MVP-1 без полной корректности (нужна история/сдвиг); rv2off проще и уже даёт ~60 без нового рендера.
6. **E2 band-clip как основа dirty raster:** подтверждено, что клип на канвасе page-стора работает; следующий шаг — довести store-level shift (fix2, maxDelta, gutter, held/after) и/или перейти к tile-кэшу (DIRTY-RASTER-PLAN §3–4); но с учётом находки — **сначала проверить, не решается ли 60 fps дешёвым rv2off**, а dirty-raster/tile — для 120/тяжёлых страниц.

---

## 7. Артефакты

- Ветка `/root/lb-scrollshift` `feat/vc53-scroll-shift` @`6882f6edda0`; коммиты `1ac102d07c4`, `29ddae4ca8b`, `281ff61efba`, `6882f6edda0`. Не push.
- APK: `release-058/Limes-057-vc53-bandclip.apk` (`223f35f5…`), `…bandclip2.apk` (`0f4ecce1…`), `…bandclip3.apk` (`6c0a3fdf…`); логи сборок `release-058/build-vc53-bandclip{,2,3}.log`.
- Скрипты: `release-058/e2/{e2-test.ps1,restore-tecno.ps1,build-apk.sh,apply_e2_bench.py,apply_e2_shift.py,apply_diag.py,apply_diag2.py,apply_diag3.py,apply_fix2.py,syntax-check-cs.py}`.
- Логи: `release-058/e2/e2-<base|bench|shift|shift2|shift3|shift4|rv2off|rv2off-bench>-logcat.txt`, `-diag.txt`, `-crash.txt`; скрины `e2-<tag>.png`. Moto: `release-058/e2/moto-rv2off/`, `moto-base/` (q4-qa).
- `release-058/DIRTY-RASTER-PLAN.md`, `SCROLL-SHIFT-MVP.md`, `ASURFACE-120-RESULT.md` §7–§8b, `TECNO-120-DIAG.md`.
