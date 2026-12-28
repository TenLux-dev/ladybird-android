# 059-ASURFACE-SPIKE — Tecno 120 / ASurfaceControl (task-231, приоритет №3): 0-code гейт на 0.5.9 → **ASurface-трек не нужен/не обоснован: present больше не блокирует (0.16 мс), лимитер сейчас — cadence 2-vsync (60 fps на 120-Гц экране); MVP не строил, no-go/known**

**Дата:** 28.12.2026, 22:40–23:05 VLAT · **task-231** · **Tecno KL7** (G57, 120 Гц adaptive 60↔120), **финал 0.5.9 vc57** (`Limes-059-release.apk`), **кода не писал, сборок нет** (0-code гейт).
**Протокол:** `perf/scroll_probe.py` (tenlux `https://tenlux.tech/limes/release-0.5.5/`, single swipe 540 1900→900 80ms; SF `--latency` по слою SurfaceView BLAST), 2 репа; флаги `gpu-compositor-active.flag` + `perf-stats.flag`; после — Tecno возвращена на 0.5.9 clean. Артефакты: `asurface-gate-scrollprobe-base.json` (локальная scroll-probe.html, 2 репа), `asurface-gate-scrollprobe-tenlux-base.json` (tenlux, 2 репа), `perfstats-evidence.txt`, `tr-ates-traces.atrace` (34 МБ, старый 27.12).

## 0. Итог (главное)
1. **На релизном 0.5.9 прежней аномалии `vkQueuePresentKHR` 26–31 мс НЕТ.** `FRAME-COST(present)` на Tecno (tenlux, непрерывный скролл): **presentCall p50 = 155–166 мкс, p95 = 206–227 мкс**; `FRAME-COST(compositor)`: кадр p50 = 710–745 мкс, flush p50 = 548–562 мкс; `DVFS-DIAG tick(comp-main)`: **p50 = 2001–2044 мкс**, p95 6.8–8.8 мс, max 37–58 мс; UI-поток p50 2 мкс. Т.е. **CPU-подготовка/презент кадра — доли миллисекунды**, аномалия 26–31 мс была свойством старого кандидата `vc53-i32-q1` (0.5.7-эра) / тех условий, а не текущего кода.
2. **scroll_probe (tenlux, 0.5.9): median 16.77 мс, p95 17.03, p99 24.73, max 33.55, jank15 1.2%, fps 64.55** (репы: 63.7 и 65.4 fps; SF `period_ms=16.667` — заголовок latency, 60-Гц период, как и у старой базы в TECNO-120-DIAG: «SF median 16.77»). Кадры идут ровно по 16.77 мс — **чистый 60-fps кадэнс** (1 vsync @60 или 2 vsync @120).
3. **Refresh:** в логе `REFRESH-RATE` в окне скролла display momentarily 120 (`mode=120.00001` ~21:55:58.8–21:56:03.8 и 21:56:06.8–08.4), но SF latency period = 16.667, а кадры 16.77 мс. Итого: **60 fps кадэнс; tick 2 мс, present 0.16 мс, кадр 0.7 мс → запас по CPU/GPU огромный**. Что именно держит 16.77 (2-vsync при 120-Гц дисплее vs 1-vsync при 60) и почему нет 8.33 мс (120 fps) — **вопрос cadence/vsync/refresh (R1/T3-трек), а не present и не GPU**. `presentCall исчез`-гейт тут не при чём: present уже 0.16 мс.
4. Лёгкая страница (локальная `scroll-probe.html`): median 16.77, p95 16.82, fps 65.45; presentCall 164–168 мкс, tick p50 1.9 мс → **то же самое**, вес страницы сейчас не при чём.
5. **Вывод: ASurface-bypass (SurfaceControl-слой вместо swapchain-present) ничего не даст** — present уже 0.16 мс (0.2% бюджета 8.33 мс), а кадр укладывается в ≤0.8 мс; гейт «presentCall исчез + scroll_probe ≤20 мс» **уже выполнен без ASurface** (16.77 ≤20), и всё равно это 60 fps. **Smallest-first MVP (1 буфер, acquire=-1, `surface-control.flag`) не строил** — он не адресует актуальный лимитер (2-vsync cadence), а предыдущий спайк показал, что SC-путь сам по себе нестабилен (SIGSEGV/SIGABRT mali-cmar на single-AHB) и на том билде упирался в GPU 35–40 мс. **Решение: ASurface = no-go / known; 120-трек перенаправить в cadence/vsync (R1/T3, task-250), не в ASurface.**

## 1. 0-code гейт: цифры

### 1.1 scroll_probe (Tecno 0.5.9, tenlux release-0.5.5, single swipe, 2 репа)
| реп | frames | median | p95 | max | jank15 | fps |
|---|---|---|---|---|---|---|
| 1 | 126 | 16.77 | 17.24 | 33.55 | 1.6% | 63.7 |
| 2 | 126 | 16.77 | 16.83 | 33.54 | 0.8% | 65.4 |
| **SUMMARY** | 126 | **16.77** | **17.03** | 33.55 | **1.2%** | **64.55** |
(p99 24.73; `period_ms: 16.667`; battery 97%, temp 34.8°C; `asurface-gate-scrollprobe-tenlux-base.json`)

### 1.2 perf-stats (logcat, те же прогоны, 0.5.9)
```
DVFS-DIAG tick(comp-main, весь Rust compositor_core_vsync): n=120 p50=2044мкс p95=6765мкс max=57924мкс
FRAME-COST(present): n=120 waitSem=on presentCall p50=166мкс p95=227мкс
FRAME-COST(present-wait): n=120 submit p50=259мкс p95=529мкс; ... presentCall p50=168мкс p95=234мкс
FRAME-COST(compositor): n=120 кадр p50=745мкс p95=1538мкс; flush p50=562мкс p95=1355мкс; present p50=183мкс
DVFS-DIAG flush(comp-main): n=120 total p50=766 p95=1322мкс; acquire p50=34; snapshot p50=16; drawImage p50=16; present+flush p50=696
FRAME-COST(ui): n=120 среднее=84мкс p50=2мкс p95=6мкс
(повтор: tick p50=2001, presentCall p50=155 p95=206, кадр p50=710 p95=1401, flush p50=548)
```
Локальная scroll-probe.html: `FRAME-COST(present): presentCall p50=164–168мкс p95=215–234мкс`, `tick p50=1872–1968мкс`.
(полностью — `perfstats-evidence.txt`)

### 1.3 Refresh / кадэнс
```
21:55:58.783 REFRESH-RATE: mode=120.00001 ... -> 120.00001
21:56:03.818 REFRESH-RATE: mode=60.0 ... -> 60.0
21:56:06.782 REFRESH-RATE: mode=120.00001 -> 120.00001
21:56:08.392 REFRESH-RATE: mode=60.0 -> 60.0
21:56:08.418 REFRESH-RATE: mode=120.00001 -> 120.00001
21:56:11.678 REFRESH-RATE: mode=60.0 -> 60.0
```
→ display 120 Гц удерживался ~4.6 с во время скролла; median кадров при этом 16.77 мс (2 vsync). Настройки не менялись: tran=120, peak=120.0, min=60.

### 1.4 dumpsys
`SurfaceFlinger --list`: `SurfaceView[tech.tenlux.ladybird/tech.tenlux.ladybird.LadybirdActivity](BLAST)#543220` (+ `SurfaceView[...]#543219`, `Background for SurfaceView[...]`, окно `tech.tenlux.ladybird/...LadybirdActivity#543215`) — present идёт через BLAST-SurfaceView (swapchain), как и раньше.

### 1.5 atrace (старый, 27.12 18:05, shared, билд vc53-эры; для контекста — 34 МБ, `tr-ates-traces.atrace`)
- `QueuePresentKHR` — **145 B-событий**, все на потоке **`ladybird-servic` (tid 18072)** — т.е. present действительно в кадровом потоке композитора; E-событий в буфере нет (длительность из atrace не извлечь), интервалы между вызовами: p50 16.1 / p90 34.9 / max 183.5 мс.
- `queueBuffer` 294 / `dequeueBuffer` 147 / RenderThread 8595 / HWC 1718 строк. Согласуется с тогдашним «present блокирует» на старом кандидате.

## 2. Сопоставление: почему прежде «26–31 мс», а сейчас 0.16 мс
- `TECNO-120-DIAG` §5b (28.12, ~18:55–19:30): `presentCall 22.7 мс`, tick ~26 мс, content 21–29 fps — всё на **`vc53-i32-q1` (0.5.7-кандидат, vc49, 17:52)**.
- `ASURFACE-120-RESULT` v2e/v2f (18:42–18:52): SC-слой создан, кадры идут, `vkQueuePresentKHR` из горячей дороги ушёл, **но tick 35–40 мс** (`SC-TIME gpuSync kYes avg 35–40 мс`), слой-латентность fps 33/jank 91% → 120 не достигнут; `light.html` gpuSync 4.6–5.1 мс (пайплайн/AHB ≈5 мс), tenlux 35–40 мс (Skia-raster ≈30 мс). v3: `raster-scale 0.5` на AHB-сторе → presentCall 0.15–2 мс, `LBSwap fps` 47–90 (60 fps достижимы по цифрам), **но скрин на Tecno битый** (обрезка/наложение; тайловый путь) → фичу не отдавать; v3g root-only scale — без скорости (presentCall 33 мс), потому что raster page-стора (1336×2585).
- **Сейчас (0.5.9 vc57):** present 0.16 мс, кадр 0.7 мс, tick 2 мс — всё быстро; кадэнс 16.77 мс (60 fps), SF period 16.667 (как у старой базы), display по REFRESH-RATE бывал 120 в окне скролла. Между vc53-кандидатом и 0.5.9 код менялся (0.5.8: landscape-FIFO + recreate + B3.x; 0.5.8.1: hybrid 24→0; 0.5.9: security) — и **старая аномалия present на 0.5.9 не воспроизводится**.
- **Гипотеза, почему старая «блокировка present» ушла (согласуется с v2f):** на vc53 `vkQueuePresentKHR` ждал GPU: в v2e/v2f, где present из горячей дороги убрали, `gpuSync(kYes)` всё равно 35–40 мс на кадр (tenlux; light.html — 4.6–5.1 мс), Skia-raster tenlux ≈30 мс. Т.е. 26–31 мс в present были ожиданием тяжёлого GPU-кадра (а не свойством swapchain/BLAST per se). На 0.5.9 кадр стал 0.7 мс (GPU/raster дешёвый — вероятно, ушёл i32/тяжёлый путь кандидата vc53) → present 0.16 мс. То есть ASurface-bypass не мог бы помочь и тогда, пока кадр тяжёлый; а сейчас он не нужен.

## 3. Решение по ASurface (smallest-first MVP)
**Не строить; ASurface-трек закрыть как no-go/known:**
1. **Нет проблемы, которую он решает:** presentCall 0.16 мс (0.2% бюджета 8.33 мс); GPU/кадр 0.7 мс; tick 2 мс. Bypass swapchain-present не может дать ничего значимого.
2. **Гейт MVP уже «взят» без кода:** present в кадровом потоке не блокирует (0.16 мс), scroll_probe median 16.77 ≤20 мс — но это **60 fps**, не 120. То есть даже при «взятом» гейте 120 не появится.
3. **Актуальный вопрос — cadence/refresh:** кадры идут ровно 16.77 мс (60 fps; SF period 16.667), при том что tick 2 мс, present 0.16 мс, кадр 0.7 мс; display по REFRESH-RATE периодически 120 в окне скролла. Т.е. 120 (8.33 мс) не достигается **не из-за стоимости кадра/present**, а из-за пейсинга/refresh — это **R1/T3/vsync-трек** (воблинг, task-250; там же R1-CAD `state=fling` так и не снят — хука в wheel-путь нет, см. `059-PHASE0-Q2S0-msaa.md`). ASurface к этому отношения не имеет.
4. **Риск/цена:** предыдущий SC-спайк (v2e/v2f/v3): single-AHB без acquire-fence → SIGSEGV/SIGABRT `mali-cmar-backend` на обоих устройствах; v2e/v2f работали, но tick 35–40 мс (GPU-bound); v3 raster-scale дал 60–90 fps, но скрин битый (тайловый путь) — доработка >несколько часов + регресс-риск. Для 120 (8.33 мс) **нужен 1-vsync cadence** — т.е. всё равно другой трек.
5. **Что реально могло бы дать 120 на Tecno (если владелец захочет):** сначала разобраться с cadence: почему кадры каждые 16.77 мс, а не 8.33 (request_vsync_rate/reported — R1-CAD diag2=120.0, diag3=60.0 в idle; в флинге не снято; проверить `request_vsync_rate`/SF frame-rate/`present-mode` в момент флинга; `frame-rate.flag` есть только на asurface-ветке — на 0.5.9 флага нет). Если cadence станет 8.33 мс — проверить, уложится ли кадр (сейчас 0.7 мс p50, tick 2 мс p50, но p95 tick 6.8–8.8 мс → на границе 8.33; возможен GPU/tick p95-лимит). **Это отдельный трек (R1/vsync/воблинг), не ASurface.**
6. **ahb-no-cpu-read** не гонял отдельно: он был частичным рычагом при present 30.9→25.9 мс; сейчас present 0.16 мс — рычаг не нужен.

## 4. Ограничения / честно
- 2 репа на конфиг (методика TECNO-120-DIAG — 3 прогона; у меня 1 сессия, 2 репа; повторяемость между репами хорошая: 63.7/65.4 fps, median 16.77 у обоих).
- Замер сделан на **релизном 0.5.9 vc57** без тест-флагов, кроме `perf-stats.flag`; старый atrace — с билда vc53-эры (27.12), не с 0.5.9 (новый atrace не снимал).
- `dumpsys` composition type окна детально не извлекал (список слоёв/окно — есть).
- Не проверял прицельно, почему кадэнс 16.77 мс (1 vsync @60 / 2 vsync @120) и почему display/refresh не даёт стабильные 8.33 мс — для этого нужен R1-хук в wheel-путь / лог request_vsync_rate на каждом тике (к task-250).
- ASurface-MVP не собирался (см. §3) — код не менялся, коммита/APK по task-231 нет.

## 5. Состояние устройств
- **Tecno:** 0.5.9 vc57 (`Limes-059-release.apk`), флаги — только `gpu-compositor-active.flag`, unlocked, tenlux; tran=120, peak=120.0, min=60, stayon=7, timeout=1800000, accel=1, user_rotation=0 — как было; adb reverse 8141 снят; node-сервер 8141 остановлен.
- **Moto:** 0.5.9 vc57 clean (после Q2, `059-Q2-S1-RESULT.md`); **lb-msaa** — у q4-jit (W4 сборка; после — `feat/057-candidate` clean).
- Артефакты: `asurface-gate-scrollprobe-base.json`, `asurface-gate-scrollprobe-tenlux-base.json`, `perfstats-evidence.txt`, `tr-ates-traces.atrace`, `q2scroll_server.js` (сервер ux-scroll на 8141 для scroll-probe; остановлен).
