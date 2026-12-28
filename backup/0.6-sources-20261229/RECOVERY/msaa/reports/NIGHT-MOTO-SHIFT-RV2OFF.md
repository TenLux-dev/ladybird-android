# NIGHT-MOTO-SHIFT-RV2OFF — scroll-shift fix2 + rv2off на Moto (только Moto; Tecno не трогал)

**Исполнитель:** webgpu-msaa-dev · **Дата:** 2026-12-27 20:36–20:45 VLAT · **Устройство:** Moto G60s (`ZY22DZVLMC`, G76), **Tecno не трогал** (у владельца/q4-jit). **Артефакты:** `release-058/night-moto/`.
**Итог:** (1) **scroll-shift fix2 на Moto — РАБОТАЕТ**: shifted=690, реверс ок (fallback→отрицательные shiftPx), ghost/обрезки не видно на 5 скринах, 0 крашей; (2) **rv2off на Moto**: tenlux ✔, wikipedia ✔ (скрины чистые, 0 крашей); **habr — пустая страница и в rv2off, и в baseline** (не регрессия rv2off; сеть/DNS/antibot на Moto) → rv2off на Moto — только G57-гейт (подтверждаю q4-qa: x500 −2.5–3%, scroll не лучше base); (3) Moto возвращён owner: 0.5.5 vc45 ya.ru, флаг только gpu-compositor-active, timeout 600000, accel 1/user 0, unlocked (20:44:40).

## 1. scroll-shift fix2 (`Limes-057-vc53-bandclip3.apk` sha `6c0a3fdf…`, ветка `feat/vc53-scroll-shift` @`6882f6edda0`)
**Флаги:** `scroll-shift.flag=800` + `gpu-diag.flag` + `perf-stats.flag`. **`band-clip-bench.flag` НЕ ставил**: в коде при `band_state.band_px > 0` ветка статического band-clip срабатывает раньше shift (`else if (shift_state.enabled …)`) → с ним shift не работает; для shift-теста он не нужен (это же было в shift4 у q4-jit).
**Накладка и повтор:** первые два прогона (20:36 и 20:39) пересеклись с прогонами q4-qa (force-stop 20:36:33/20:36:47 и её swipes/навигация ~20:39) → отброшены. **Чистый прогон `clean2`** (20:40:42–20:41:08; в логе только мой launch, внешних force-stop/стартов нет): tenlux, 1 свайп вверх → 2 свайпа вверх → 1 свайп вниз; скрины в середине флайта / после / после реверса.
**Результаты (`clean2-shift-logcat.txt`, `clean2-shift-diag.txt`, `clean2-shift-crash.txt`, `clean2-shot*.png`):**
- `STORE-SHIFT: enabled (store-level band shift; maxDelta=800px; gap<150ms; same direction; offset=rust)` — 1 раз (без перезапусков).
- **`shifted=690`** (26 лог-строк: первые 3 + каждые 30): shiftPx **+104, +297, +256, …, +1** → после реверса **−147, −68, −15, −6, −3, −2, −1**; положительных 19, отрицательных 7 (в лог-выборке); **band 0–13%** (пик 13% при shiftPx=297; большинство 0–3%; band=0% — мелкие сдвиги 1–3 px).
- **fallback=10** — только инициализация/нулевой сдвиг: `fallback=1..5 ok=0 rust=0` (снапшот ещё не заполнен), `fallback=30 delta=341мкс ok=1 gap=1 dir=1` → shiftPx=round(0.34)=0 → fallback; `fallback=120 delta=0` (off не менялся); ошибок ok=0/gap=0 в установившемся режиме нет.
- `SCROLL-SHIFT-RUST` (diag.log): **n растёт до 900+** → публикация offset каждый кадр (fix2 работает); off: 0 → 193k → 958k → 2.45M → … → 10.3M (px×1000 → до ~10 300 px); на реверсе убывает 10.31M → 10.10M → …; `y_snap` меняется каждый кадр.
- **Реверс:** после смены направления первый кадр — fallback (dir-проверка: delta другого знака; в лог-выборке fallback'ы это скрывают из-за лимита 5/30, но shiftPx отрицательные появились сразу), затем shift продолжается в новом направлении ✔. **Clamp:** shiftPx ≤297 ≪ высоты стора (2542); прямоугольник band обрезается по границам в коде; визуально обрезки/артефактов нет.
- **Краши/ANR:** 0 (crash-файл 0 байт; FATAL/ANR в logcat нет).
- **Скрины:** `clean2-shot1-midfling.png` (середина флайта, верх страницы) — чисто; `shot2-after.png`, `shot3-after3.png` (середина документа) — чисто; `shot4-midrev.png`, `shot5-afterrev.png` (после реверса, страница у верха) — чисто. **Ghost/полос/наложений/обрезки не видно** (это скриншоты, не видео — промежуточные кадры не проверены попиксельно; но сдвиг/band-логика и 5 стоп-кадров чистые).
- **Вывод:** **shift fix2 корректен** (сдвиг, реверс, fallback-семантика, 0 крашей, скрин чистый). По скорости Moto не показательна; по q4-jit на Tecno shift хуже band-clip/rv2off (gpuWait 12.9 vs 7.9–10.3 / 9.6–10.5 мс) → как основной путь не выглядит.

## 2. `renderer-v2-off.flag` на Moto — 3 страницы
**Методика:** `Limes-057-vc53-bandclip3.apk` (vc49; = vc53 std), флаги `renderer-v2-off.flag` + `perf-stats.flag`; **каждая страница — fresh launch** (`am force-stop` → `am start -a VIEW -d URL`), т.к. повторный `am start` в тот же activity лишь доставляет intent и страница не меняется (см. также §3). Скрины после загрузки + после свайпа; logcat/crash по каждой.
| страница | результат (rv2off) | скрин | FATAL/ANR |
|---|---|---|---|
| **tenlux release-0.5.5** | ✔ корректно: тёмная тема, заголовок/текст/таблицы/код-спаны, скролл ок | `rv2off-p1-tenlux.png` (mean 25.1, std 48.4) | 0 |
| **en.wikipedia.org/wiki/Main_Page** | ✔ корректно: белая тема, текст/картинки/ссылки, скролл ок | `rv2off-p3-wiki.png` (mean 214.6, std 74.4) | 0 |
| **habr.com/ru/articles/** | ✘ **пустая тёмная страница** (адресная строка habr; main doc loadURL/manifest pending, куча `ResourceLoader: … Unable to resolve host` для внешних CDN/ads) | `rv2off-p2-habr.png` (mean 28.0, std 11.2) | 0 |
**Контроль habr на baseline** (vc53-i32-q1, без rv2off, fresh launch, 14 с): **тоже пустая тёмная страница** (`base-p2-habr.png`, mean 28.5 std 16.2; `base-habr-logcat.txt`, 0 FATAL/ANR) → **habr blank — НЕ регрессия rv2off**, воспроизводится на базе (сеть/DNS/antibot Moto; в логах много «Unable to resolve host»). → rv2off на habr не оценить (нужен др. момент/сеть или Tecno).
**Итог rv2off на Moto:** где страница грузится (tenlux, wiki) — вёрстка/цвет корректны, 0 крашей/ANR; habr — blank в обоих режимах. Согласуется с q4-qa: x500 rv2off −2.5–3% (102.2→101.8 vs 104.8 base), scroll_probe rv2off не лучше base → **rv2off — только G57-гейт (Moto OFF)**; для Moto оставлять v2 ON.
**Замечание для q4-qa:** `e2/moto-rv2off/page-habr.png` и `page-tenlux.png` — одинаковый размер (476229 Б) → вероятно habr-скрин фактически tenlux (повторный `am start` в то же activity не навигирует — нужен fresh launch); habr на Moto в baseline тоже blank.

## 3. Прочее / состояние
- `am start` в уже запущенное activity с другим URL — intent доставляется, но страница не меняется (наблюдал на Moto); для смены страницы — `am force-stop` + fresh `am start`.
- **Tecno не трогал** (по lead — у владельца/q4-jit). Upload-стенд на G57 не снимался (только Moto, см. `EHYBRID-UPLOAD-RESULT.md`).
- **Moto возвращён owner-state:** 0.5.5 vc45 ya.ru, флаг только `gpu-compositor-active`, timeout 600000, accel 1/user 0, deviceLocked=0 (20:44:40).
- Артефакты `release-058/night-moto/`: `clean2-*` (shift: logcat/diag/crash/5 скринов), `rv2off-*` (p1/p2/p3 + logcat/crash), `base-p2-habr.png`, `base-habr-logcat.txt`, `clean-shift-*`/`shift-*` (первые загрязнённые прогоны — оставлены для истории).


---
**Правило (lead, 21:50, от владельца):** Moto — тестовый телефон, на 0.5.5 между тестами **НЕ откатываем**: держим актуальный тестовый APK (vc53/последняя ветка) постоянно; owner-state 0.5.5 vc45 возвращать только на Tecno. После теста Moto: последний рабочий тестовый APK + флаги чистые. (На момент записи: Moto — `Limes-057-vc53-shiftopt.apk` vc49/0.5.7, 21:51:12, флаг только gpu-compositor-active.)
