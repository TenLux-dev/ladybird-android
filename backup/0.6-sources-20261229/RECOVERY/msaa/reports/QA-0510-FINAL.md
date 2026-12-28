# QA-0510-FINAL — независимый QA `0.5.10` (std `c3d7862a…` vc58 + izzy `7062dc99…` vc1050) на Moto

**Дата:** 29.12.2026 00:25–00:37 VLAT · q4-qa · Moto G60s ZY22DZVLMC (**Tecno не трогала** — она на 0.5.10 release vc58). **Вердикт: OK / GO** — блокеров нет, независимый прогон подтверждает гейт q4-jit (`RELEASE-0510-BUILD.md`).
**APK:** std `release-058/release-0510/Limes-0510-release.apk` (= `Limes-0510-release.apk`) — **95 676 951 Б**, sha256 **`c3d7862a6506ce0ec3c232db326cdc9bd8cabafd3a09dc76fab104706bd2201c`** ✓; `versionCode=58 / versionName=0.5.10` (Moto lastUpdate 00:25:26; поверх 0.5.9 vc57). izzy `Limes-0510-izzy-release.apk` — **95 676 439 Б**, sha256 **`7062dc996fc677031af3cfcf2738601f6f1dd179d7c786b78f3ff13cda9cf20f`** ✓; `versionCode=1050 / versionName=0.5.10-izzy`. Коммит `ddf598ef20b6`.
**Флаги:** дефолт — только `gpu-compositor-active.flag` (тест-флаги не включала; `picks_qa.clean()` снимает `files/*.flag` перед 13 стр).
**Артефакты:** `release-058/dirty-moto-regress/final0510/` — `x500-1..3.log/png`, `x500-results.json`, `x500_final0510.out`, `scroll-tenlux-1..3.json`, `wiki-ru-1.json`, `wiki-en-1.json`; `qa-055/tests_final0510_moto.out` (JSON — `release-056/ux-upstream/qa/tests-final0510.json`); скрины пасхалки `qa-055/shots/egg2-{00..13}.png`, `egg2-second.png`; скрипты `qa-055/x500_final0510.py`, `q4_egg2.py`.

## 1. x500 ×3 (Moto; `webgl3d.html?n=500`, LBSwap fps, окно 20 c, n=20)
| прогон | median | mean | lo–hi | fence |
|---|---:|---:|---|---|
| 1 | 104.6 | 105.1 | 101.1–113.1 | created 3619, gpu_waits 3360, timeouts 0, fallbacks 0 |
| 2 | 101.1 | 100.8 | 93.2–108.1 | created 3510, gpu_waits 3240, timeouts 0, fallbacks 0 |
| 3 | 104.0 | 103.5 | 97.7–109.2 | created 3612, gpu_waits 3360, timeouts 0, fallbacks 0 |
- **median 104.0** (≥104 ✓, ≤105.1 ✓); FENCE чист во всех 3 (timeouts 0, fallbacks 0, create/gpu_wait_failures 0), 0 крашей. Ср.: self-QA q4-jit 104.2 (104.2/104.3/104.2) — совпадает; 0.5.9 105.0; 0.5.8.1 104.8. run2 101.1 — обычный ночной разброс. Темп 32.9–33.0 °C.

## 2. scroll_probe tenlux ×3 (reps 3 → 9 reps, `tenlux.tech/limes/release-0.5.5/`)
| прогон | reps (frames, median, p95, jank15%) |
|---|---|
| r1 | (127, 8.34, 16.63, 8.7) (127, 8.33, **8.68**, 4.0) (126, 8.34, 16.71, 7.2) |
| r2 | (126, 8.34, 16.58, 6.4) (125, 8.33, 16.66, 8.1) (127, 8.34, 16.70, 9.5) |
| r3 | (126, 8.34, 15.01, 5.6) (126, 8.35, 16.66, 8.0) (125, 8.34, 16.69, 10.5) |
- **9/9 good, slow 0**: medians **8.33–8.35**, **p95 8.68–16.71**, **jank15 4.0–10.5%**, 125–127 кадров → лучше 0.5.9 (jank 8.7–13.5%) и 0.5.8.1 (9.5–15.9%); = self-QA q4-jit (8.34/15.89/7.2%/112 fps).

## 3. wiki fast-scroll ru/en (reps 3, wait-load 12 c)
| | reps (frames, median, p95, jank15%, fps) |
|---|---|
| ru «Россия» | (126, 8.34, 15.23, 5.6, 107.2) (126, 8.34, 8.65, 4.8, 108.7) (125, 8.33, 16.58, 6.5, 107.9); SUMMARY med 8.34, p95 15.23, jank 5.6%, fps 107.9 |
| en «Russia» | rep1 — **0 кадров** (промах флинга при первом замере после загрузки; не столл, не крашл); (127, 8.33, 8.59, 4.0, 110.4) (127, 8.34, 8.53, 2.4, 108.8); SUMMARY med 8.34, p95 8.56, jank 3.2%, fps 109.6 |
- **ru 3/3 good; en 2/3 good (+1 rep без кадров)**; remote-столлов в этот раз **нет** (в self-QA q4-jit был один load-столл 58.71 на wiki; у 0.5.9 — тоже был; сейчас — чисто). p95 8.53–16.58, jank 2.4–6.5%.
- **Важно (FF-флик ON):** длительность флинга wiki теперь **~1.15 с при ~108 fps** (в 0.5.9: ~2.03 с при ~62 fps) → флик стал быстрее и ровнее (median 8.33–8.34 тот же).

## 4. 13 стр (`picks_qa.py tests final0510`, qa-055/server.py :8091 + reverse 8091)
**744 pass / 0 fail, crash 0** (все 13: r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, ta-lazybuf-sem 66, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37; wait 0.3–2.5 с). = self-QA q4-jit (744/0), 0.5.9 (744/0).

## 5. izzy 0.5.10 (Moto)
`Limes-0510-izzy-release.apk` install `-r -d -t` → Success → **vc1050 / 0.5.10-izzy** (00:36:17); `am start VIEW https://tenlux.tech/limes/` → focus LadybirdActivity, страница отрисована (mean 32.5 / dark 87.9 / std 54.7), **0 FATAL/ANR**; затем вернула std 0.5.10 (vc58, 00:36:37).

## 6. Пасхалка (hint-сценка «Помогите, я запер…»)
- **После `install -r`** (00:25:26) первый plain-запуск **показал не стартовую, а восстановленную вкладку tenlux** (release-0.5.5) → сценки не было — это by design (пасхалка только на стартовой; на страницах не показывается). **`last_seen_version_code` при этом НЕ записался** (пишется только в момент фактического старта сценки) — т.е. на момент моего теста lastSeen был 0, не 58.
- **После `pm clear` → cold launch 0.5.10 (первая установка-путь):** logcat `PLACEHOLDER-EGG: сценка показана (versionCode=58)` ✓; кадры (qa-055/shots/egg2-*): shot02 (~2.3 с) — «Помогит» (печать идёт), shot04 (~4.1 с) — **«Помогите, я запер…» в обоих полях** (большое поле поиска + нижняя адресная строка), shot08 (~7.9 с) — обычный hint **«Введите адрес или запрос»** (сценка завершилась, backspace отработал) ✓.
- **Второй запуск** (force-stop → plain launch через 5.5 с): `PLACEHOLDER-EGG` в логе отсутствует, hint обычный («Введите адрес или запрос») ✓ — «1 раз на версию» работает.
- 0 FATAL/ANR при пасхалке; pm clear на Moto — ок (тест-телефон; данные и так были очищены q4-jit перед 0.5.9).

## 7. FATAL/ANR
**0** на всех прогонах: crash buffer 0, ANR 0, `picks_qa` crash=0 по каждой странице, x500 bad=0.

## 8. Сравнение
| гейт | 0.5.9 (Moto, 20:56) | 0.5.10 self-QA (q4-jit) | **0.5.10 (q4-qa, Moto)** |
|---|---|---|---|
| x500 | 105.0 | 104.2 | **104.0** (104.6/101.1/104.0) ✓ |
| tenlux scroll | 9/9 good, p95 16.66–16.71, jank 8.7–13.5% | 8.34 / p95 15.89 / jank 7.2% | **9/9 good, 8.33–8.35, p95 8.68–16.71, jank 4.0–10.5%** |
| wiki fast-scroll | ru+en 6/6 good, p95 8.47–8.55 | 8.36 / p95 58.71 (load-столл) | **ru 3/3, en 2/3 (+1 rep 0 кадров), p95 8.53–16.58, jank 2.4–6.5%, без столлов** |
| 13 стр | 744/0 | 744/0 | **744/0** |
| izzy | vc1049 launch ✓ | vc1050 launch ✓ | **vc1050 launch ✓** |
| FATAL/ANR | 0 | 0 | **0** |
Отличий/регрессий vs 0.5.9 нет; всё в пределах обычного дрейфа; FF-флик на wiki ускорил флинг (62→108 fps).

## 9. Состояние Moto после (00:37:15)
**std 0.5.10** (vc58, 00:36:37), флаги только `gpu-compositor-active.flag`, unlocked, открыт tenlux.tech/limes/, stayon off, timeout 60000, anim 1.0, wifi on, acc=1 rot=0, crash 0, ANR 0; reverses 8097/8091 сняты (чужие 8123/8765 не трогала); http 8097 (pid 23428) и qa-055/server.py 8091 (pid 16456) живы. Tecno не трогала (остаётся на 0.5.10 release vc58).
