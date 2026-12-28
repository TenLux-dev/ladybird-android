# E3-E4-RESULT — damage при скролле/DOM (E3) и цена draw-вызовов (E4) на Moto

**Дата:** 27.12.2026, 22:52–23:10 VLAT (ночная смена) · **Исполнитель:** q4-jit-dev · **Ветка:** `feat/e3e4` в `/root/lb-e3e4` (от `feat/vc53-scroll-shift` @`4a387364fb7`; shift/band-флаги OFF → поведение = vc53-база) · **Коммит:** `35495527231` · **APK:** `release-058/Limes-057-vc53-e3e4.apk` (95 605 175 Б, sha256 `166f35abc8c90572d84326c288cf16be519e6c9e72f293ddf329e8fc9fcdd2e0`; собрана в lb-msaa, `feat/057-candidate` clean).
**Устройство:** Moto G60s (тестовый, G76; новое правило — не откатывать на 0.5.5; стоит e3e4 APK, флаги чистые). **Tecno не трогал.**
**Метод:** флаги `gpu-diag.flag` + `perf-stats.flag` + `e4-bench.flag`; свежий запуск на каждую страницу; 0 крашей/ANR (crash 0 Б). tenlux: загрузка + 2 флинга вверх; затем локальная `e3-dom.html` (adb reverse tcp:8123→127.0.0.1:8123, python http.server): timeline 2.5 с — точечная мутация текста (`#mut`) ; 5 с — CSS-анимация блока `#anim` (2.5 с, translate/scale/background, 60 fps); 8 с — вставка нового абзаца (локальный layout shift); 10.5 с — смена фона body (полная перекраска). Логи: `E3-DAM:` (FrameDamage + ингредиенты) и `E3-REPAINT:` (StoreDamage::take / repaint_rect / painted_rect) в diag.log; `E4-BENCH:` в logcat. Артефакты/скрипты: `release-058/e3e4/` (`apply_e3e4.py`, `moto-e3.ps1`, `e3-dom.html`, `analyze_e3.py`, `moto-e3-*-diag.txt`, `moto-e3-*-logcat.txt`, `moto-e3-crash.txt`).

## 0. TL;DR

- **E3 (скролл tenlux):** `FrameDamage.rect_in_raster_device_pixels` = **полный viewport 1080×2285** на скролл-кадрах (217 из 251 «движущихся»; 33 — пустые, 1 частичный). `StoreDamage::take` → **`repaint_rect` = полный viewport или полный стор** (181 = frame, 64 = FULL store 1336×2542 при первом пейнте в стор, 20 = 1080×2285); painted = 1080×2285 (247), 40×2285@1040 (15), 1336×2542 (3). **Dirty из Rust для скролла не даёт ничего** — скролл закрывается shift/band/тайлами.
- **E3 (DOM/анимация, e3-dom.html):** **все 290 кадров — `frame` = полный viewport 1080×2285**, `stale` = 1080×2285 на всех 290, `layer_only` = 0, `repaint` = FULL store на всех 290. **Точечная DOM-мутация/анимация/вставка/смена фона НЕ дают частичного damage** в текущем кандидате: single-Painted-layer straight-путь помечает `stale_rect` = весь viewport каждый кадр → `FrameDamage` = full. Т.е. dirty-тайлы сейчас нечего сокращать и для DOM/анимаций; нужна отдельная работа по гранулярности layer-damage (сейчас её нет).
- **Единственный частичный damage, который реально приходит:** `40×2285@1040,0` (3% viewport, правая полоса-гуттер скроллбара) на **стационарных кадрах fade скроллбара** после остановки скролла (18 DAM / 15 painted; t≈17.3–17.5 с) — и это overlay-полоса, не контент. `overlay=0×0` во всех кадрах; `stale` = 40×2285 (79) / 1080×2285 (66) / 0 (136).
- **E3-вывод для плана:** damage-путь в кандидате — full-viewport на каждый кадр (и скролл, и DOM); **dirty из Rust бесполезен, пока damage не станет частичным**; скролл — только shift (E2-opt v3a-nozero) / band-clip / тайлы; для DOM/анимаций — то же (полный кадр), если не переделать layer-damage/квад-план. Плюс: **6 сторов** → `StoreDamage::take` объединяет пропущенный damage нескольких кадров → даже частичный damage раздувается до full store (64/265 кадров repaint=FULL store; остальные = full viewport).
- **E4 (Moto, store 1336×2541, tile 512×256, nearest, SrcOver, `flushAndSubmit(kYes)` на итерацию, n=20):** issue-CPU p50: `full1` **41 µs**, `bands10` **65 µs**, `tiles10` **58 µs**, `tiles30` **109 µs**, `full1_again` 40 µs; total (draw+flush+wait) p50: **1496 / 1550 / 944 / 1556 / 1473 µs** (p95 1842 / 2108 / 1299 / 1880 / 2821). → на Moto draw-call overhead мал (~2–3 µs/вызов; 30 тайлов ≈ +68 µs к issue, 2.6× от 1 full), а total доминируется flush/wait (~0.9–1.5 мс) и **пропорционален площади** (tiles10 = полэкрана → 944 µs vs 1496). 10 полос ≈ 1 full (та же площадь, +24 µs issue). **Число drawImageRect само по себе не проблема; выигрыш тайлов — только через сокращение перерисовываемой площади (dirty), а его нет (E3).** На G57 порядок не мерился (Tecno у владельца): E2 показал area-bound (band 10% → 8–10 мс vs 36.5 мс), так что 30 тайлов на полный экран ≈ стоимость полного кадра; для G57 надо перемерить E4.

---

## 1. E3 — что реально приходит в damage

**Логи:** `E3-DAM: n=… t_ms=… off=… vp=IntSize{…} raster=IntRect{…} frame=IntRect{…} full=… rs_full=… anim_none=… overlay_rep=… r2f=… overlay=IntRect{…} stale=IntRect{…} layer_only=IntRect{…} lu_us=…`; `E3-REPAINT: n=… t_ms=… off=… bitmap=… store=WxH frame_damage=… repaint=… painted=… equal=… ws_all=… changed_nothing=…`. Разбор: `e3e4/analyze_e3.py` (полные сводки воспроизводятся из diag-файлов).

### 1.1. tenlux (скролл; 282 E3-DAM, 265 E3-REPAINT; viewport 1080×2285)

| что | значения |
|---|---|
| `frame` (FrameDamage) | **230 FULL viewport 1080×2285**; 34 empty; **18 partial = 40×2285@1040,0 (3% vp)** |
| по движению (`off` меняется) | scroll: **217 FULL** + 33 empty + 1 partial; stationary: 13 FULL + **17 partial (40×2285 gutter)** + 1 empty |
| `full=1` / `rs_full=1` | 174 / 4 |
| `anim_none=0` | 109 |
| `overlay_rep=1` / `r2f=1` | 0 / 0 |
| `overlay` | 0×0 во всех 282 |
| `stale` | 40×2285 ×79; 1080×2285 ×66; 0×0 ×136; 1080×5@0,2280 ×1 |
| `layer_only` (damage без stale/overlay) | **0×0 во всех 282** |
| `store` (E3-REPAINT) | **1336×2542 ×206** (скролл-сторы; bitmap 24/25 — 99+97 кадров), 1080×2285 ×56 (bitmap 18/19/20 — 18+18+15 и др.), 1336×2541 ×3 (первые кадры) |
| `repaint` (StoreDamage::take) | **181 = frame (full viewport)**; **64 = FULL store** (первый пейнт в стор: store_rect 1336×2542); 20 = 1080×2285 |
| `painted` | 1080×2285 ×247; 40×2285@1040 ×15; 1336×2542 ×3 |
| `equal` | 260 / 265 (5 не равны — painted меньше repaint: painted=1080×2285 при store 1336×2542) |

Скролл-кадры: `frame` = full viewport; `stale` на части кадров = 1080×2285 (66) — отсюда full; на части — 40×2285, но frame всё равно full ⇒ damage дорастает (damage_grown_over_what_composited_effects_read / layer damage). `layer_only=0` — т.е. собственный layer-damage пуст, всё определяет `stale_rect` (для straight-пути это, по сути, «весь слой»). **Частичный `40×2285@1040,0`** — только fade скроллбара (overlay-гуттер) после остановки: t=17.3–17.5 с, 17 stationary-кадров; `repaint` при этом всё равно 1080×2285 (full frame). `E3-REPAINT` shows 6 stores rotate: bitmap 24/25 (1336×2542) → **каждый стор пропускает несколько кадров → missed damage union = full**.

### 1.2. e3-dom.html (DOM-мутация 2.5 с, анимация 5–7.5 с, вставка 8 с, фон 10.5 с; 290 E3-DAM, 290 E3-REPAINT)

| что | значения |
|---|---|
| `frame` | **290/290 = FULL viewport 1080×2285** (никаких partial) |
| `full=1` / `rs_full=1` | 4 / 4 (только старт) |
| `anim_none=0` | 288 (анимационный путь) |
| `stale` | **1080×2285 ×290** (full viewport на каждом кадре) |
| `layer_only` / `overlay` | 0×0 / 0×0 |
| `store` | 1080×2285 ×287 (bitmap 18/19/20 — 103/100/82), 1336×2541 ×3 (старт) |
| `repaint` | **FULL store ×290** (1080×2285) |
| `painted` / `equal` | 1080×2285 ×290 / 287 из 290 |

**Вывод:** ни точечная DOM-мутация (текст в `#mut`), ни CSS-анимация, ни вставка абзаца, ни смена фона **не дают частичного damage**: `stale_rect` = весь viewport на каждом кадре (single Painted layer идёт straight-путём → слой помечается stale целиком), `FrameDamage` = full, `StoreDamage::take` = full store. **E3: dirty из Rust в текущем виде не даёт выигрыша ни для скролла, ни для DOM/анимаций**; единственный частичный rect — scrollbar gutter (40×2285, 3%) на fade-кадрах, и тот overlay-полоса.
**Что это значит:** чтобы dirty заработал, нужно сначала получить частичный layer_damage (per-layer/per-quad dirty в layout/presenting, а не «stale = весь слой»); отдельная задача, не в MVP-1/2. До этого: скролл — shift/band (E2-opt/E2), обычные обновления — полный кадр.

---

## 2. E4 — цена draw-вызовов (Moto)

`E4-BENCH` (C++ в `CompositorState.cpp`, флаг `e4-bench.flag`, один раз на процесс на первом Page-пейнте; **отдельные GPU-поверхности, стор не трогается**; target = размер стора **1336×2541**; source full = 1336×2541, tile = 512×256; nearest, SrcOver; каждая итерация `flushAndSubmit(kYes)`; WARM=3, N=20; issue = CPU-время постановки draw-вызовов; total = draw+flushAndSubmit(kYes)):

| паттерн | issue p50 / p95 (µs) | total p50 / p95 (µs) | площадь |
|---|---:|---:|---:|
| **full1** — 1× `drawImageRect` полного source (1336×2541) | **41 / 55** | **1496 / 1842** | 100% (3.4 Мп) |
| **bands10** — 10 полос W×(H/10), source sub-rect | 65 / 97 | 1550 / 2108 | 100% |
| **tiles10** — 10 тайлов 512×256 (source tile 512×256, sub-rect) | 58 / 88 | **944 / 1299** | ~50% (1.3 Мп) |
| **tiles30** — 30 тайлов 512×256 (сетка 3×10, обрезана по W/H) | **109 / 137** | **1556 / 1880** | 100% (3.4 Мп) |
| full1_again (контроль) | 40 / 47 | 1473 / 2821 | 100% |

**Выводы (Moto, G76):**
- CPU-цена постановки draw-вызовов мала: 1 full = 41 µs; 10 полос +24 µs; 10 тайлов +17 µs; **30 тайлов = 109 µs (~2.6× от 1 full, +68 µs)**. Пер-вызов ~2–3 µs.
- `total` (с flushAndSubmit kYes) доминируется flush/wait (~0.9–1.5 мс) и **пропорционален площади**: tiles10 (полэкрана) = 944 µs vs full1 1496 µs; tiles30 = 1556 µs ≈ full1 1496 µs (та же площадь); bands10 = 1550 µs ≈ full1. Т.е. **разбиение на 30 drawImageRect не ускоряет компоновку полного экрана**: стоимость ≈ площадь, не число вызовов (на Moto).
- Следствие: **MVP-2 tile pool даст выигрыш только если реально сокращается перерисовываемая площадь (dirty/cache hits), а E3 показал, что damage = full viewport на каждом кадре** → на текущем кандидате tile-pool сам по себе (без dirty/без ограничения площади) выигрыша не даст; на G57 нужно ещё проверить, что 30 drawImageRect не дороже (E2: стоимость ∝ площади — значит 30 тайлов на весь экран ≈ 1 full).
- `full1` total 1496 µs на 3.4 Мп = ориентир стоимости полного store-блица на Moto (~1.5 мс с flush) — согласуется с оценкой shift-блита (1–2.5 мс).

---

## 3. Что осталось / ограничения

- E4 — только Moto; на Tecno (G57) не мерилось (у владельца). Относительный порядок «число draw не важно, важна площадь» на G57 ожидаем (E2 area-bound), но требует подтверждения.
- E3 — один прогон на tenlux + один на локальной странице; DOM-мутация точечная (~1 абзац), анимация CSS transform; вывод «full» совпадает по всем 290 кадрам (устойчиво).
- `layer_only=0` во всех кадрах — механизм, почему damage полный: `stale_rect` (full) + `damage_grown_over_what_composited_effects_read`; точную внутреннюю причину (что именно помечает слой stale целиком) не разбирал — для вывода «dirty бесполезен сейчас» достаточно факта full-frame damage.
- MVP-2 tile-pool skeleton — см. `DIRTY-MOTO-CHECKLIST.md` / отдельную ветку (если успел).

## 4. Артефакты

- `release-058/e3e4/`: `apply_e3e4.py` (патч), `e3-dom.html`, `moto-e3.ps1`, `analyze_e3.py`, `syntax-check-cs.py`, `cargo-check.sh`;
  `moto-e3-tenlux-diag.txt` (2324 строки: 282 E3-DAM + 265 E3-REPAINT), `moto-e3-tenlux-logcat.txt`, `moto-e3-dom-diag.txt` (290+290), `moto-e3-dom-logcat.txt`, `moto-e3-crash.txt` (0 Б).
- Ветка `/root/lb-e3e4` `feat/e3e4` @`35495527231`; APK `release-058/Limes-057-vc53-e3e4.apk` (sha `166f35ab…`).
- Связанные: `DIRTY-RASTER-PLAN.md` §5–6, `E2-BANDCLIP-RESULT.md`, `SHIFT-OPT-RESULT.md`, `H1-HYBRID-RESULT.md`.
