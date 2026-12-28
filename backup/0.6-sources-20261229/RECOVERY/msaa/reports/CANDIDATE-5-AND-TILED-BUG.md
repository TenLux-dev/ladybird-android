# CANDIDATE-5 + разбор порчи кадров wiki при быстром скролле (tiled/replay, pre-existing) — 28.12.2026 04:30–05:15 VLAT

**Контекст:** владелец увидел «баг рендера Wikipedia» на Tecno с candidate-4 (rv2off-гейт default). Сначала это выглядело как «неверный масштаб ×1.4» (`tecno-cand4-owner-wiki-repro.png`), затем — как порча кадров при быстром скролле (полосы/столбцы повторяющихся глифов, белые пропуски; `tecno-wiki-mid-a.png`, `tecno-wiki-rec-scroll.mp4`). Разбор (lead + msaa + я) показал: **это pre-existing баг tiled/replay-пути (есть и на 0.5.7), не регрессия 0.5.8; rv2off-гейт не виноват; shift-default-ON на G57 (candidate-4) добавлял отдельную порчу — убран в candidate-5.**

## 1. candidate-5 — что это

**Ветка:** `feat/058-candidate-4` в `/root/lb-cand4`, коммит **`cc9df74033e`** (от candidate-4 `c21b8122ff3`/`994ffc5bae3`: + откат shift-default-ON на G57 → shift снова **opt-in на всех GPU**; `scroll-shift-off.flag`/legacy off-value работают; scrollbar-1b groove, rv2off G57-гейт, dirty-quad opt-in, multi-rect — на месте).
**APK:** **`Limes-058-candidate-5.apk`** — 95 634 423 Б, sha256 **`b836253760a80336ef2b40155fc705e1c285aae94c7e48c8f65b4cfb95946109`**, versionName `0.5.8-candidate`, **versionCode 52** (`build-cand058-5.log`).
**Что изменено относительно candidate-4:** только `Services/Compositor/CompositorState.cpp` (убран G57-default у STORE-SHIFT: `STORE-SHIFT: enabled … source=g57-default` больше не бывает; при отсутствии `scroll-shift.flag` — `STORE-SHIFT: disabled (opt-in only: set scroll-shift.flag; opt_out=0; legacy_off=0)`; `scroll-shift.flag`/`=800` — как раньше, source=flag) + versionCode 51→52. `shift-zero.flag` — по-прежнему opt-in (v3a-nozero).

**Moto-смоук candidate-5 (Moto G60s, Mali-G76; `dirtydom/moto-c5-*`, `cand058/cand-smoke.ps1`):**
| сценарий | флаги/условия | результат |
|---|---|---|
| default (`e3-dom`, 9 с) | — (Mali-G76) | `rv2-gate`: `renderer_v2=on … mali_g57=false`; `STORE-SHIFT: disabled (opt-in only: set scroll-shift.flag; opt_out=0; legacy_off=0)`; DAM 298/REP 298, **partial 0**, reasons off=298 → rv2 ON, shift OFF, dirty OFF ✓ |
| dirtyon (`e3-dom`, 16 с) | `dirty-quad.flag` | DAM 301/REP 299, **partial 295**, reasons diff 297/first 1/unchanged 1; DIRTY-QUAD enabled ✓ |
| shifton (tenlux scroll) | `scroll-shift.flag` | DAM 200/REP 200, partial 0, off=200; `STORE-SHIFT: enabled (… maxDelta=420 … source=flag)`, `shifted=1 shiftPx=10`, `shifted=2 shiftPx=18`; crash 0 ✓ |
| **fake G57** (`e3-dom`, 9 с) | `gpu-gate-fake.txt`=Mali-G57 MC2 | `rv2-gate`: **`renderer_v2=off … mali_g57=true`**; **`STORE-SHIFT: disabled (opt-in only: set scroll-shift.flag; opt_out=0; legacy_off=0)`**; DAM 156/REP 152, partial 0, reasons **off=152**; crash 0 → **ключевое: shift default OFF на G57 ✓** (в candidate-4 здесь был `enabled … source=g57-default`) |
| g57over | fake G57 + `renderer-v2-on.flag` + `dirty-quad.flag` | `rv2-gate`: `renderer_v2=on explicit_on=true mali_g57=true`; DAM 298/296, **partial 293**, diff 294; `STORE-SHIFT: disabled (opt-in only…)`; crash 0 ✓ |
| все | | **0 крашей/FATAL**; `src=1`/no-prev 0 |

**Ожидание от candidate-5:** дефолт на G57 = rv2off + shift OFF + dirty OFF (+ groove-скроллбар). Перфоманс G57: rv2off real full ≈ 9.56 мс / 58 fps (замер окна 03:40 на candidate-3 — без shift); shift-opt — opt-in (`scroll-shift.flag=800`; ожидание 9–11 мс, замер окна: 8.94–9.00 мс при shift ON).
**Статус Tecno:** по слову владельца (он «сам ищет баги») lead в 04:46:40 переустановил **candidate-4** (vc51) поверх owner-vc51; Tecno сейчас = candidate-4 (rv2off + shift-default ON; флаги чистые, stayon 7/timeout 1800000, unlocked). candidate-5 на Tecno **не ставил** (ставить только по слову владельца; vc52>51 → `install -r` встанет без потери данных). Для отката на owner-0.5.7 готов `Limes-057-vc53-i32-q1-vc51.apk` (sha `caa7f73b254a43805b67e19a213601805d09f5727a3de3dac2684f5b29f841bc`, owner-код vc53-i32-q1 + versionCode 51; проверен: install -r 04:44:32 поверх candidate-4, OWNER-STATE OK — versionName 0.5.7/vc51, флаги чистые, gate-файлы удалены, DNS probe ok, presentMode 1000111001, FATAL 0, stayon 7/timeout 1800000).

## 2. Причина порчи wiki при быстром скролле — pre-existing tiled/replay баг

**Матрица msaa (`release-058/RV2OFF-FASTSCROLL-MATRIX.md`, `mx-a..d.*`; Moto, нативные screenrecord 1080×2460, en.wikipedia, 6–8 быстрых fling'ов):**
| прогон | конфиг | результат |
|---|---|---|
| A | candidate-4 + `scroll-shift.flag` (shift ON, rv2on; STORE-SHIFT enabled 420, RASTER-SCALE 810×1713) | **ПОРЧА** (кадры 4–13) |
| B | candidate-4 + fake G57 (rv2off + shift default ON 800 — как Tecno) | **ПОРЧА** (4–11) |
| D | candidate-4 + `renderer-v2-off.flag` ONLY (shift OFF, `STORE-SHIFT: disabled`) | **ПОРЧА** при нативной записи (5–15); 540×960 запись была чистой → артефакт низкой нагрузки |
| **C** | **base vc50** (`Limes-057-vc53-i32-q1-vc50.apk`, 0.5.7, **без shift-кода**, rv2 on) | **ПОРЧА** (4–15) → **pre-existing 0.5.7** |

**Вывод:** порча = **tiled/replay-путь при быстром скролле** (wiki идёт tiled независимо от rv2: под rv2on `not-quadplan` из-за `paint-vector-image`/`raster`-ранов; quad-plan-страницы (tenlux) чисты, т.к. рисуют стор напрямую без тайлов/scratch). rv2off-гейт не причина; shift ON и fake-G57 добавляют своих артефактов; **base 0.5.7 (owner-код) тоже бьётся** → не регрессия 0.5.8 (но блокер качества для wiki/сложных страниц). Первый «неверный масштаб ×1.4» в `tecno-cand4-owner-wiki-repro.png` — **не масштаб**: измерения (band x-extents совпадают с rv2on/scroll1: title 156..926, subtitle 107..968; высоты строк 41 px) показали, что это обычная страница + **промо-баннер Wikipedia «has an app»** сверху (сдвиг контента на +951 px), которого не было в rv2on-снимке; порча проявилась позже на быстром скролле.

**Где копать (от msaa, H1..H4):**
- **H1 (главная):** `tiles.rs:927–1000` `raster_layer`: общий кэш `raster_scratch_surfaces[2]` + `replay_into_scratch_and_copy_into_tiles` (`raster.clear(scratch)` → replay → для каждого тайла `raster.draw_surface(target, scratch, …)`); C++ `surface_draw_surface` (`CompositorState.cpp:2300`) = `source->sk_image_snapshot()` (**GPU-view на текстуру scratch**) + `Gfx::draw_tile_image_rect`; следующий батч/кадр перезаписывает scratch, пока GPU ещё читает его → тайлы из «чужого» scratch (рваные блоки/полосы/повторы).
- H2: spare-пул tile-поверхностей (`take_surface_of_spare_tile` tiles.rs:236, `spare_own_surface`, presentable AHB) — переиспользование под новый контент, пока прошлый кадр читает текстуру.
- H3: `copy_from_surface` делает `flush_gpu_work()`, а `surface_draw_surface` — нет; AHB-store / RASTER-AUTO scaled.
- H4: `record_spans_of_tiles`/`raster_scroll_offsets` (replay spans при скролле).

## 3. H1-эксперимент (msaa; ветка `feat/058-tiled-scratch-h1` от `cc9df74033e`, только `tiles.rs`)

Режимы через `files/tile-scratch.flag`: **`unique`** (свежий scratch на каждый батч, без кэша), **`flush`** (`raster.flush(scratch)`/GPU-wait до переиспользования), **`direct`** (все тайлы прямо в свои поверхности, без scratch); без флага — старое поведение. Лог `TILE-SCRATCH-MODE: mode=…` (diag). APK `Limes-058-h1-tilescratch.apk` (vc52, candidate-5 + H1). План: (0) cached — контроль порчи; (1) unique; (2) flush; (3) direct — нативно 1080×2460, wiki, 6–8 флингов.

_(результат H1 — заполняется по сообщению msaa / отчёту `H1-TILED-SCRATCH-RESULT.md`; если фикс подтвердится → candidate-6 = candidate-5 + фикс, Moto-проверка, отчёт; установка на Tecno — по слову владельца.)_

## 4. Что осталось

- **H1-результат** → если unique/flush/direct убирает порчу: минимальный фикс в `tiles.rs`/`surface_draw_surface` (flush или уникальный scratch / запрет reuse до GPU-чтения), затем candidate-6, нативный Moto-прогон (wiki fast scroll чист), решение по release с владельцем.
- **0.5.8 не выпускаем** до решения владельца: даже с candidate-5 (shift default OFF) pre-existing порча wiki на быстром скролле остаётся (как и в 0.5.7).
- Tecno сейчас = candidate-4 (у владельца, он тестирует); candidate-5 — по слову владельца (`install -r`, vc52); откат на owner-0.5.7 — `Limes-057-vc53-i32-q1-vc51.apk`.
- x500/scroll cand4 (q4-qa): x500 median 102.6 (n=9 валидных; 93.1–105.0), scroll 9/9 good (8.34–8.42) — в пределах ночного разброса (cand3 103.7, b7-base 103.8).
- `scrollbarStyle`/`alwaysShowScrollbars` в Settings.json Tecno: после candidate-4 owner-тестов могут остаться включёнными (Classic+always) — при откате на owner-vc53 always-show надо выключить (UI), `scrollbarStyle` старым кодом игнорируется.

## 5. Артефакты

- APK: `Limes-058-candidate-5.apk` (sha `b8362537…`, vc52), `Limes-058-candidate-4.apk` (vc51), `Limes-057-vc53-i32-q1-vc51.apk` (owner-0.5.7 rollback, vc51), `Limes-057-vc53-i32-q1-vc50.apk`.
- Логи: `dirtydom/moto-c5-*` (cand5 smoke), `dirtydom/moto-c4-*` (cand4), `rep-off-*.png`, `wiki-rv2off-*`, `tecno-cand4-*`.
- Матрица msaa: `RV2OFF-FASTSCROLL-MATRIX.md`, `mx-a..d.*`; H1 — `H1-TILED-SCRATCH-RESULT.md` (если создан).
- Патчи: `cand058/apply_c4.py`, `apply_c5.py`, `cand-smoke.ps1`, `sheet.py`.

## 6. Отдельный баг (landscape, Tecno candidate-4) — в очереди после H1

**Симптом (lead, 04:58):** после поворота в ландшафт на Tecno (candidate-4) внутренний скролл работает (адресная строка реагирует, screencap показывает актуальный контент), но **физический экран показывает замороженный/чёрный кадр до возврата в портрет** («картинка не вывелась и висит до переворота»); после возврата в портрет — оживает. Т.е. рендер идёт, а на панель кадры не выводятся/не обновляются в landscape.
**Подозрения:** презентация/SurfaceFlinger после смены ориентации — swapchain/presentMode shared-continuous (1000111001, images=1) на G57, геометрия/transform SurfaceView, refresh rate, композитор не пересоздаёт поверхность при config change; m_scaled_surface stale; нет кадра после поворота.
**План проверки (после H1; Tecno не трогать до слова владельца):** (1) Moto portrait↔landscape на candidate-5 (rv2on, FIFO) — есть ли баг; (2) Tecno candidate-5 vs 0.5.7 (shared-continuous в обоих) — регрессия или pre-existing G57-present-mode; (3) логи SWAPCHAIN: готов … presentMode при повороте (пересоздаётся ли swapchain/extent: в портрете 1080x2328; в landscape ожидается ~2328×1080 — если extent не меняется/нет нового SWAPCHAIN → композитор не пересоздаёт поверхность), SurfaceView/onConfigurationChanged, AndroidHardwareBufferSurface::resize; (4) флаги present-mode (FIFO vs shared) на Tecno для изоляции.

## 7. Эксперименты H1–H7 (Moto, нативно 1080×2460, en.wikipedia, 6–8 быстрых fling'ов) — сводка

| тест | что делали | артефакты/отчёт | результат |
|---|---|---|---|
| H1 cached | контроль: старый кэш scratch | h1-cached.*, TILED-SCRATCH-FIX.md | ПОРЧА |
| H1 unique | свежий scratch на каждый батч | h1-unique.* | ПОРЧА |
| H1 flush | 
aster.flush(scratch) (GPU-wait) после копирования | h1-flush.* | ПОРЧА |
| H1 direct | все тайлы прямо в свои поверхности, scratch не используется | h1-direct.* | ПОРЧА |
| H7 | candidate-5 + 
aster-scale-off.flag (RASTER-AUTO off, full-res; RASTER-AUTO … scale=0, нет RASTER-SCALE) | 
soff-c5.* | ПОРЧА → scaled-store НЕ причина |
| H2 | 	ile-no-reuse.flag: не брать spare/held tile-поверхности | h234-h2.*, TILED-H234-RESULT.md | ПОРЧА |
| H4 | 	ile-nospans.flag: 
ecord_spans=None, replay всего листа в тайл | h234-h4.* | ПОРЧА |
| H3a | 	ile-flush-comp.flag: nv.raster.flush(surface) (стор) после композита тайлов | h234-h3a.* | ПОРЧА |
| H3b | 	ile-draw-flush.flag: sync lush_and_submit после каждого surface_draw_surface | h234-h3b.* | ПОРЧА |
| (H7) | см. H7 | | |

Итого исключены: scratch-reuse/H1 (вкл. direct), spare-пул/H2, record spans/H4, flush после композита (H3a) и после каждого draw (H3b), scaled-store/RASTER-AUTO (H7). **Не проверены пока:** keying/pixel-reuse (перерисовывать все тайлы каждый кадр — 	ile-redraw-all.flag), H6 presentable/AHB-тайлы (	ile-no-window-server.flag), H5 
ects_painted_straight/damage, glyph/raster-кэш, draws_reaching_into/clip. **Следующий прогон msaa:** Limes-058-h6key.apk (коммит 88a13c6a77e, ветка eat/058-tiled-scratch-h1 от 1546e64b44): cached-контроль → redraw-all → no-window-server.
**Важно про H1-«unique»:** на листах h1-*-sheet.png (7 кадров) unique выглядел чистым, но по полным h1-*-frames.png msaa подтвердил порчу кадров 3–12 во всех режимах — верить полным кадрам/TILED-SCRATCH-FIX.md.
**candidate-5 default** (без флагов, rv2on, shift OFF): порча кадров 9–12 (h1-cand5-default.*) — ожидаемо, candidate-5 не лечит tiled-баг.

## 8. Найденный механизм (гипотеза код-уровня, 05:42): batched cached-content blits в SkiaPainter не сбрасываются при clip/transform/pop и перед прямыми draw-командами

**Код (Services/Compositor/SkiaPainter.cpp, candidate-5; такой же код есть в owner-vc50 0.5.7 → pre-existing):**
- queue_or_draw_cached_blit(key,size,rect,image) (стр. ~1176): если матрица — translate, блит **не рисуется**, а копится m_batched_blit_origins (origin = rect + tx); потом lush_batched_blits() (стр. ~1196) делает canvas.resetMatrix(); drawAtlas(...) с **текущими на момент flush матрицей/клипом**.
- lush_batched_blits() вызывается только из ill_rect (451), draw_cached_glyph_run/draw_cached_raster_run/draw_cached_rounded_rect (1440/1479/1464/1505), смены key/size (1184/1428), деструктора ~SkiaPainter (123).
- **НЕ вызывается** в: push_clip (2077), push_clip_path (2084), push_clip_path_bytes (2091), push_transform (2099), push_layer (2110), pop (2251), push_device_space_plane_clip (~2268), play_command_bytes/play_command(DrawGlyphRun) (399–430).
**Следствие:** отложенные cached-блиты (cached rect fill / rounded rect / raster run) рисуются **позже прямых команд** (прямые глифы/пути уже нарисованы → блиты ложатся поверх них) и **без clip/transform, действовавших при постановке в очередь** → поверх правильного текста битые фрагменты/тонкие штрихи/серые и цветные блоки (h1-corrupt-t2.png; у владельца на старте — цветные квадраты/блоки вместо картинок). Tiled-путь wiki реплеит с множеством clip/transform push/pop → массово; quad-plan (tenlux) — редко; pre-existing (код в owner-vc50: 15 совпадений queue_or_draw_cached_blit|m_batched_blit_origins); H1–H7/redraw-all/unique его не лечат (кэш cached-content тот же).
**Проверка (msaa, Limes-058-h5exp.apk, коммит 4ec6885c5e6):** 
o-content-cache.flag (cached-content callbacks → сразу 
eturn false, direct rasterize) → если ЧИСТО, cached-content/батчинг подтверждён. + флаги H5 (	ile-full-damage.flag), 	ile-straight-all.flag (без тайлов, straight replay), 	ile-no-lcd.flag.
**Фикс-кандидат:** lush_batched_blits(); в начало push_clip, push_clip_path, push_clip_path_bytes, push_transform, push_layer, push_device_space_plane_clip, pop, play_command_bytes (прямые команды; cached-команды идут своими callback'ами и сами флашат). Если подтвердится — candidate-6 = candidate-5 + минимальный фикс в SkiaPainter.cpp, Moto-нативный прогон wiki (должен стать чист), затем решение по выпуску/установке на Tecno (по слову владельца).

## 9. Итог по §8 и последние тесты (05:47)

- **§8 (batched cached-content blits) — ИСКЛЮЧЕНО.** msaa применил фикс (flush на 10 границах: push_clip/push_clip_path/push_transform/push_layer/pop/push_device_space_plane_clip/play_command_bytes/set_matrix/push_direct_alpha + A/B 
o-batched-blits.flag), собрал Limes-058-batchfix.apk (05:45) и прогнал нативно wiki: ix-default.mp4/ix-default-sheet.png — **порча осталась** (кадры 5–10). Причина: tiled/old replay **не вызывает** cached-content callbacks (draw_cached_* — только в quad-plan layers.rs:2836–2990; в LibCompositing/display_list/replay.rs вызовов нет) → батчинг блитов к tiled-порче отношения не имеет. (
o-content-cache.flag в h5exp → h5-nocc-sheet.png — тоже порча, ожидаемо no-op для tiled.)
- **Последние тесты (в Limes-058-h5exp.apk, коммит 4ec6885c5e6, флаги):** 	ile-full-damage.flag (H5: полный damage + clear), 	ile-straight-all.flag/	ile-one-layer.flag (без тайлов — весь лист straight в стор, как quad-plan; **потенциальный обходной путь**), 	ile-no-lcd.flag (allows_lcd_text=false). Результаты — по сообщению msaa; вписать сюда.
- **Итоговая картина на 05:47:** причина порчи tiled/replay-пути на быстром скролле **не найдена**; исключены H1 (scratch: cached/unique/flush/direct), H2 (spare-пул), H3a/H3b (flush стора/после draw), H4 (record_spans), H6/keying (redraw-all, presentable/AHB), H7 (RASTER-AUTO/scaled-store), cached-content/batched blits. Порча **pre-existing** (base vc50 0.5.7 без shift/rv2off-гейта тоже бьётся нативно; mx-c), не регрессия 0.5.8; на quad-plan-страницах (tenlux, lenta, example) чисто; rv2off-гейт и shift-default-ON не виноваты (shift убран в candidate-5). **0.5.8 не выпускаем до решения владельца;** candidate-5 готов (rv2off G57-гейт + shift opt-in + groove, vc52); Tecno — candidate-4 у владельца (не трогали); landscape-баг — в очереди (не проверялся).

## 10. Финальные результаты h5exp/batchfix (05:55) и итог

**msaa, H5-STRAIGHT-RESULT.md; Moto нативно 1080×2460, wiki, 6 флингов:**
- 	ile-straight-all.flag (тайлы не рисуются, **весь лист straight в стор**) → **ПОРЧА** (кадры 4–11, h5-straight-frames.png) → **корень НЕ в тайлах**: бьётся общий replay/SkiaPainter/композит стора; практического обходного пути «без тайлов» нет.
- 	ile-full-damage.flag (полный damage + clear) → **ПОРЧА** (4–9) → H5/damage исключён.
- batchfix (flush на 10 границах) → **ПОРЧА** (5–10, ix-default-frames.png) → batched cached-content снят (old-replay cached content не зовёт; 
eplay.rs:1835 — fast-path удалён).
- 
o-content-cache.flag → **не чистый фикс, но симптом другой** (×2): битых глифов/штрихов/серых блоков поверх текста НЕТ (текст читаемый), но кадры **неполные** — большие белые области, пропущенные блоки/картинки (h5-nocc*-frames.png: только левая колонка / почти пустая страница с отдельными картинками). Механизм неясен (old-replay cached callbacks не вызывает; возможно 
eturn false в old-replay = «не нарисовано» либо флаг повлиял на первые quad-plan кадры). В фикс не пишем.
- 	ile-no-lcd не успели; 
o-batched-blits записан, не разбирали.

**ИТОГ (05:55): причина порчи tiled/replay-пути на быстром скролле НЕ НАЙДЕНА.** Исключено 11+ гипотез: H1 scratch (cached/unique/flush/direct), H2 spare-пул, H3a/H3b flush, H4 record_spans, H6/keying (redraw-all, presentable/AHB — на Android и так false), H7 RASTER-AUTO/scaled-store, H5 damage/straight-области, tile-straight-all (без тайлов — тоже бьётся), batched cached-content blits. Порча **pre-existing** (base owner-vc50 0.5.7 без shift/rv2off-гейта тоже бьётся нативно — mx-c), **не регрессия 0.5.8**; rv2off-гейт и shift-default не виноваты; на quad-plan-страницах (tenlux/lenta/example) чисто; wiki идёт old-replay (
ot-quadplan, 
eason=paint-vector-image) в обоих режимах rv2. Из непроверенного: 	ile-no-lcd; изоляция 
o-content-cache (какая из функций: rect_fill/rounded/glyph/raster); общий old-replay/Skia — glyph/raster-кэш, clip/матрицы/start_canvas, 
eplay_with_scroll_offsets, 	ext_blob/LCD-текст; paint-vector-image/raster-кэш; tenlux под rv2off (не проверяли отдельно); landscape-баг (§6) — не проверялся (нужен отдельный заход: Moto rotation, Tecno по слову владельца).
**Состояние:** 0.5.8 **не выпускаем** до решения владельца. **candidate-5** (Limes-058-candidate-5.apk, sha 836253760a80336ef2b40155fc705e1c285aae94c7e48c8f65b4cfb95946109, vc52, cc9df74033e = candidate-4 без shift-default-ON на G57; rv2off G57-гейт + shift opt-in + groove + dirty opt-in) — готов, Moto-смоук пройден; лежит на Moto (clean: только gpu-compositor-active, unlocked). **Tecno** — candidate-4 (vc51) у владельца (он тестирует; не трогали); откат owner-0.5.7 готов: Limes-057-vc53-i32-q1-vc51.apk (caa7f73b…, vc51). Тестовые ветки: eat/058-tiled-scratch-h1 @ 69e402fcdc1 (H1–H5/keying/batchfix эксперименты, не мержена); eat/058-candidate-4 @ cc9df74033e (candidate-5); owner-057-vc50 @ 426eb39f522; owner-057-vc51 @ 7ca52b923bb.
**Рекомендация:** (а) если владелец готов выпускать 0.5.8 с pre-existing tiled-багом (как в 0.5.7) — candidate-5 как есть (rv2off G57-гейт даёт 9.56 мс/58 fps на Tecno, shift по флагу opt-in, groove-скроллбар); (б) если нет — 0.5.8 на паузе, отдельный заход в old-replay/SkiaPainter (с GCH4-ревью GCH4-SKIAPAINTRE-REVIEW-aistudio.md), + landscape-баг.

## 11. Глиф-раны и смешанные кадры (06:25–06:35): новая картина

**msaa, NOCC-ISO-PRESENT-RESULT.md, GLYPH-DIRECT-RESULT.md, GLYPH-REPLAY-RESULT.md; APK Limes-058-nocc-iso.apk, -glyph-direct.apk, -glyph-replay.apk:**
- Изоляция 
o-content-cache по функциям: 
occ-rounded → порча; 
occ-raster → порча; **
occ-glyph → битые глифы/штрихи/блоки ИСЧЕЗЛИ (текст чистый), но кадры неполные** (белые пропуски — 
eturn false в hybrid = «квад пропущен», fallback-replay для glyph_run не было). → источник порчи связан с отрисовкой glyph-ранов (hybrid-кадры).
- **glyph-direct.flag** (в draw_cached_glyph_run без lookup/add: rasterize в temp-surface → immediate blit; флаг активен: QUADPLAN-DRAW rects=54–60 vs контроль 5) → **ПОРЧА** (кадры 4–9). → cached-образ/ключ/eviction не виноваты; портится сам путь отрисовки glyph-run квада.
- **glyph-replay.flag** (reject DrawGlyphRun в quad_plan → runs в rejected_runs → oldpath replay; + fallback-replay для glyph_run) → **ПОРЧА** (5–10). Диагностика QUADPLAN-AGG: reject делает план невалидным → скролл-кадры уходят в oldpath — и **oldpath тоже бьётся**.
- **КЛЮЧЕВОЕ (исправление прежней картины): кадры СМЕШАННЫЕ** — QUADPLAN-AGG в обычных прогонах: hybrid ~16–26 кадров + **oldpath ~34–44 кадров** (не «всё hybrid»; QUADPLAN-HYBRID логируется и для попыток, что падают в oldpath). Поэтому tile-* тесты были не мимо (они oldpath-кадры затрагивали, но не лечили), а hybrid-эффекты (nocc-glyph/glyph-direct) — отдельно.
- **Общий знаменатель обоих путей = отрисовка глифов в SkiaPainter:** oldpath play_command(DrawGlyphRun) → 
aster_cache().text_blob(...) → draw_glyph_run(canvas, blob, command.rect, command.translation, ...); hybrid draw_cached_glyph_run → temp-surface → тот же play_command(DrawGlyphRun). В oldpath нет cached-content/батчинга → **подозрение №1: 	ext_blob-кэш / glyph-атлас / draw_glyph_run, либо подстановка scroll offsets в DrawGlyphRun (rect/translation) при replay**. 
oblob.flag (не брать text_blob; строить заново/drawGlyphs) — следующий тест msaa; плюс проверка, как 
eplay_with_scroll_offsets/quad_plan применяют scroll offsets к glyph-ранам (в 
eplay.rs есть только PaintScrollBar offset shift; DrawGlyphRun-спец. подстановки не видно; в quad_plan 
ect = command.rect, glyph_payload = payload.to_vec() — raw).
- **Состояние:** 0.5.8 не выпускаем; candidate-5 (8362537…, vc52, cc9df74033e) готов/проверен; Tecno — candidate-4 у владельца (не трогали); Moto — candidate-5 clean (после тестов msaa). Ветка экспериментов eat/058-tiled-scratch-h1 @ 473c1982d73 (не мержена).

## 12. noblob / nolcd отрицательны; ревью 4B/4C; следующая гипотеза — Skia GPU glyph-атлас (06:50)

- **`glyph-no-textblob.flag`** (`Limes-058-noblob.apk`, коммит `bcb1394bc2a`; `text_blob` без кэша — строит заново): AGG hybrid=23 oldpath=37 → **ПОРЧА** (4–10) → text_blob-кэш НЕ причина.
- **`glyph-no-lcd.flag`** (`Limes-058-glyph-nolcd.apk`, коммит `bf2f80f48dd`; `uses_lcd_text=false`): AGG 18/42 → **ПОРЧА** (4–10) → LCD-текст НЕ причина.
- Scroll offsets в glyph-ранах применяются **матрицей** (old-replay `ensure_canvas_matrix_in_draw_space_of`/`set_matrix`; hybrid `painter.set_matrix(&matrix)` перед каждым квадом); в `replay.rs` тест `PainterEvent::SetMatrix(base.multiplied(translation_matrix(0,-31,0)))` — т.е. «stale payload» по коду не подтверждается.
- **Ревью GCH4 4B (Cloud, gpu-frame) / 4C (AI Studio, replay/layers/presenting/glyph-path):** `GCH4-RENDER-REVIEW-4B-cloud.md`, `GCH4-RENDER-REVIEW-4C-aistudio.md`. 4C: 5 механизмов-кандидатов (culling по ink_bounds; set_matrix при switch; ключ кэша; inline clips в device-space; translation/rect) — ключ кэша и text_blob уже исключены тестами. 4B: оба пути сходятся в SkiaPainter glyph-рендер; «К2 — glyph-рендер без fence до present / атлас»; зацепка: Skia snapshot-кэш (`drop any snapshot Skia cached of it`), «цветные прямоугольники = мусор текстурной памяти при первых кадрах»; `gpu-sync.flag` не помог → sync после submit не решает; остаётся **glyph-атлас (GrAtlasManager / GrGlyphCache)** или canvas-state (`m_direct_alpha`/`m_opaque_text_background`/save_count).
- **Следующий тест (msaa): `glyph-paths.flag`** — рисовать текст **путями** (`SkFont::getPath`→`drawPath`) в обход glyph-атласа. Если ЧИСТО → причина в Skia GPU glyph-атласе; фикс: настройки/патч атласа, flush глиф-работы до snapshot/present, либо (обход) текст путями. Если и paths бьются → canvas-state/paint/матрица.
- Состояние: 0.5.8 не выпускаем; candidate-5 (`b8362537…`, vc52, `cc9df74033e`) готов/проверен; Tecno — candidate-4 у владельца; Moto — candidate-5 clean; ветка экспериментов `feat/058-tiled-scratch-h1` @ `bf2f80f48dd` (не мержена). План: если glyph-paths/фикс подтвердится — **candidate-6** = candidate-5 + чистый фикс (vc53), Moto-проверка (wiki fast scroll чист + x500/scroll), затем установка Tecno по слову владельца.

## 13. glyph-as-paths отрицателен (06:50): не текст-рендер → геометрия/матрица/клип/порядок

- **`glyph-as-paths.flag`** (`Limes-058-glyph-paths.apk`, sha `488fa676771a…`, коммит `d3ea7ed0829`): `SkFont::getPath(glyph_id)` → SkPathBuilder → `canvas.translate(translation)` → `drawPath`, без `drawTextBlob`/атласа. AGG `hybrid=20 oldpath=40` → **ПОРЧА** (кадры 4–10; `glyph-paths-frames.png`). → **атлас/drawTextBlob исключены**; текст как таковой (blob/кэш/LCD/атлас/paths) исключён.
- **Остаётся геометрия/матрица/клип/порядок** в общем драйвере replay/quad-plan при скролле: часть контента рисуется не там / не с тем offset / клипом, либо перекрывается. Кандидаты: `inline_clips_of` (device-space клипы без пересчёта под scroll, 4C-канд. 5), `hides()`/culling по ink_bounds (4C-канд. 2), clip-стек/save-restore при `switch_to_context`/`pop`, `m_direct_alpha`/`m_opaque_text_background`/save_count, `mapped.matrix`/`base_matrix` квадов, `set_matrix`/`m_surface` swap, порядок rejected-runs vs quads.
- **Следующие A/B (msaa):** `no-clip.flag` (отключить inline clips/culling/клипы в replay+hybrid — если порча уходит → клипы/каллинг), `glyph-bbox.flag` (рисовать bbox глифов вместо текста — где прямоугольники), лог rect/translation/matrix/clip/saveCount на clean vs corrupt кадре.
- **Состояние:** 0.5.8 не выпускаем; candidate-5 (`b8362537…`, vc52, `cc9df74033e`) готов/проверен; Tecno — candidate-4 у владельца; Moto — candidate-5 clean; ветка экспериментов `feat/058-tiled-scratch-h1` @ `d3ea7ed0829` (не мержена). candidate-6 = candidate-5 + чистый фикс, как только фикс подтвердится.

## 14. Код-ревью (read-only, 07:00–07:15): главный оставшийся подозреваемый — inline-clips в replay (смешение device-bounds и local-координат)

**Кандидат (replay.rs:1007–1024, 246–320; SkiaPainter::push_clip):**
- `inline_clips_of(header)` даёт `clip.clip_rect_or_path_device_bounds` (device-bounds, записаны при построении display list; `builder.rs` `recorded_clip_rect`), затем `ReplayCanvas::push_clip(&ReplayClip{rect: clip.clip_rect_or_path_device_bounds})` → `self.clip_to(clip.rect)` **проецирует этот rect ещё раз текущей матрицей** (`bounds_of_projected_rect_if_corners_in_front_of_eye(self.level.matrix, rect)`), а `SkiaPainter::push_clip` кладёт тот же device-rect в canvas-координаты под матрицей со scroll-трансляцией (`clip_to_rounded_rect(canvas, clip.rect, ...)`). Для path: `push_clip_path_bytes(..., bounds=device_bounds)` → `clip_to(bounds)` тоже проецирует device-bounds, при этом Skia клипует по path в local-координатах.
- Т.е. **device-bounds и local-координаты смешаны**: при скролле `level.clip_bounds` (и Skia-клип) уезжают на дельту скролла → текст в клипнутых контейнерах режется/перекрывается «фрагментами/столбцами»; culling `hides()` по `clip_bounds` тоже врёт; контент без inline-клипов цел (большинство текста ок); oldpath и hybrid (rejected-runs реплеятся с теми же inline-клипами) — оба бьются; при offset=0 (первый экран) совпадает.
**A/B-флаги (переданы msaa):**
1. `no-inline-clip.flag` — в `replay_records` пропустить цикл `for clip in inline_clips_of(...)` → если порча уходит/меняет характер → клипы подтверждены.
2. `inline-clip-local.flag` — трактовать bounds как local: в `push_clip` не проецировать device-rect повторно; painter получает local-rect = `inverse(level.matrix).map(device_rect)`; для path — `clip_to(local path bbox)`, painter — path bytes (local). Если ЧИСТО → фикс в `ReplayCanvas::push_clip`/`push_clip_path_bytes` (1–2 строки).
3. `glyph-state.flag` — лог rect/translation/matrix/saveCount/clipBounds в `play_command(DrawGlyphRun)`/`draw_cached_glyph_run`; проверить `m_opaque_text_background` (сбрасывается ли на pop/новом fill; при nolcd не влияет).
**Если no-inline-clip НЕ чисто:** `m_direct_alpha`/`push_layer` direct-путь (`can_draw_directly_for_lcd_text && !m_opaque_text_background.is_empty()` → `m_direct_alpha=1.0; save; return` без слоя), `set_matrix` при switch draw-space, порядок rejected-runs/quads (`run_replayed`), `mapped.matrix`/`base_matrix` в `draw_quad_plan`.

## 15. ПРОРЫВ (07:08): old-replay-баг = inline-клипы; hybrid quad-plan — отдельный механизм

**msaa, `DIAG-NOCLIP-BBOX-RESULT.md`, `Limes-058-diag.apk` (sha `efbbf4e08dc1…`, коммит `f21e4ba42b4`):**
- **Tecno KL7 (G57, rv2off → old-replay): `no-clip.flag` → ЧИСТО!** `tecno2-no-clip.mp4` — кадры 3–18 чистые (текст читаемый, без полос/блоков; `tecno2-no-clip-frames.png`); baseline candidate-5 битый. (`no-clip`: `SkiaPainter::push_clip`/`push_clip_path`/`push_clip_path_bytes`/`push_device_space_plane_clip` = просто `canvas.save()` без клипа.) → **§14-гипотеза (inline-clip bounds device vs local под scroll-матрицей / clip-стек) ПОДТВЕРЖДЕНА для old-replay.**
- **Moto (rv2 on → hybrid + oldpath): `no-clip` → порча ОСТАЛАСЬ** (`diag-no-clip-frames.png`, кадры 4–9) → **hybrid quad-plan — отдельный механизм** (квады: их матрица/клип/`mapped.matrix`/`base_matrix`/`set_matrix`, rejected-runs-реплей, `draw_cached_glyph_run` temp-surface/blit).
- `glyph-bbox-fill` на Tecno: бары на местах строк, едут со страницей; в footer-кадрах 8–10 плотные перекрывающиеся полосы (возможно дубли квадов — не разбирали).

**Фикс-кандидат (a) для oldpath (передан msaa):** в `replay_records` (replay.rs:1007–1024) `clip.clip_rect_or_path_device_bounds` — device-rect (пиксели канваса), а `ReplayCanvas::push_clip` кладёт его в `clip_to()` (проекция ещё раз matrix) и в `SkiaPainter::push_clip` (Skia трактует как local под matrix) → при scroll-трансляции клип уезжает. **Fix:** `local = inverse(level.matrix) · device_bounds`; для Rect — painter'у local-rect и `clip_to(local)`; для Path — painter'у path bytes (local ✓), `clip_to` по local bbox пути (или inverse bounds). Ожидание: Tecno → oldpath-кадры чистые (как no-clip, но с клипами).
**Гипотезы для hybrid (Moto):** (1) **double-scroll у glyph-квадов** — payload.translation/rect уже с scroll-offset, и `mapped.matrix` тоже несёт scroll-трансляцию → glyph-квад рисуется со сдвигом ×2 (статика offset=0 ок; rejected-runs через matrix-only чисты; nocc-glyph/glyph-direct/glyph-replay согласуются) → тест `glyph-quad-nomatrix.flag` (в `draw_cached_glyph_run` блит по абсолютному cached_rect без текущей canvas-матрицы) или reject glyph-квадов + fallback-replay + clip-фикс → на Moto всё oldpath+клипы → если ЧИСТО, фикс = reject glyph_run в quad_plan (с fallback) — просто и надёжно; (2) `mapped.matrix`/`base_matrix`/`spatial` квадов.
**Состояние:** Tecno — candidate-5 clean, free (msaa); Moto — candidate-5 clean; 0.5.8 не выпускаем до подтверждения фикса; candidate-6 = candidate-5 + фикс (vc53), как только фикс подтвердится. Ветка экспериментов @`f21e4ba42b4`.

## 16. ИТОГ (07:25): две независимые причины; candidate-6 = candidate-5 + inline-clip-local (vc53)

**Причина №1 — inline-clips в old-replay (Tecno/G57, 60 Гц) — ИСПРАВЛЕНО в candidate-6.**
- `no-clip` → Tecno кадры 3–18 чистые (`DIAG-NOCLIP-BBOX-RESULT.md`); `inline-clip-local` (device bounds → `local = inverse(canvas.matrix().extract_2d_affine()).map_rect(device)` → `push_clip`/`push_clip_path_bytes`) → **Tecno кадры 3–18 чистые, клипы активны** (`INLINE-CLIP-LOCAL-RESULT.md`, `tecno3-cliplocal.*`, коммит `252614bdd31`).
**Причина №2 — Moto на 120 Гц (Mali-G76, FIFO, 120 Гц) — тайминг-гонка, НЕ исправлена, known issue.**
- На 60 Гц Moto чист **даже без clip-фикса** (`moto-60hz-ctrl.mp4`), на 120 Гц — порча и rv2on (hybrid), и rv2off (oldpath), и с фиксом, и без (`MOTO-60HZ-RESULT.md`); `no-clip` на Moto rv2off не лечит; `inline-clip-local + gpu-sync.flag` на 120 Гц — порча осталась; `raster-scale-off`+cliplocal — невалидный прогон (mean 28). → **обход: 60 Гц на Moto**; root cause 120 Гц-гонки — отдельный заход. При 60 Гц hybrid чист → «double-scroll glyph-квадов» не нужна.
**Landscape-баг (Tecno, поворот):** не исправлен, отдельный; 2B/4B: swapchain не пересоздаётся при повороте (см. `GCH4-RENDER-REVIEW-4B-cloud.md` §3 / 2B-находка).

**candidate-6:** `Limes-058-candidate-6.apk`, 95 635 051 Б, sha256 **`998bf24892e77abd083a13c7bb97e38e2339d7d17b8bb13ca19e75bbe5728f78`**, `0.5.8-candidate`, **versionCode 53**; коммит **`015624cbd6c`** (`feat/058-candidate-6`, `/root/lb-cand6`) = candidate-5 (`cc9df74033e`) + inline-clip fix без флага + vc53; `build-cand058-6.log` OK (elapsed 331s, 07:24:28); lb-msaa clean. Подробности — **`CANDIDATE-6.md`**. Проверку на устройствах (Tecno → оставить cand6 clean; Moto → @120 known/@60 clean, оставить cand6) делает msaa.
**Состояние:** 0.5.8 **не публикуем** без слова владельца; кандидат — candidate-6. Tecno не трогал (candidate-5 → cand6 ставит msaa). Откат owner-0.5.7 — `Limes-057-vc53-i32-q1-vc51.apk` (`caa7f73b…`, vc51). Ветка экспериментов `feat/058-tiled-scratch-h1` @ `d4d3a0030f0` (не мержена).
**Осталось:** (1) root cause 120 Гц-гонки на G76/FIFO (present/acquire/буфер/GPU-очередь; `raster-scale-off` на 60/120, 120 Гц на G57); (2) landscape-баг (swapchain при повороте); (3) 120 Гц на G76; (4) проверка cand6 на устройствах (msaa) + возможные замеры x500/scroll на cand6; (5) решение владельца о выпуске 0.5.8.
**Верификация candidate-6 (msaa, CANDIDATE-6-VERIFY.md):** Tecno — cand6 установлен (vc53), wiki fast scroll 	ecno-cand6.mp4 кадры 3–18 ЧИСТЫЕ (mean 233, dark 0.04), клипы активны, FATAL=0, оставлен владельцу (флаги только gpu-compositor-active). Moto — cand6 установлен (vc53, clean, refresh 120/120), но прогоны сорваны сетью Moto (wiki/example не грузятся, ping OK) → перепроверка @120 known/@60 clean при живой сети; ранее на cliplocal-APK @60 чисто даже без фикса, @120 порча.
