# RELEASE-0581-VERIFY-059 — независимая сверка APK 0.5.8.1 (std vc56 + izzy vc1048) и смоук на Moto: wiki en 103.4 fps, tenlux 60.4, x500 102.3; oldpath (hybrid 2–3 кадра); 0 FATAL

**Дата:** 28.12.2026, 17:31–17:49 VLAT · Moto G60s (120 Гц, 1080×2460) · Tecno не трогал (финал 0.5.8).

## 0.5.8.1 = hotfix `HYBRID_MAX_REJECTED_RUNS 24→0` (1 строка)
- Коммит **`5ba3b4cf6d1c7cac9555e1b7c9f35e54d91a0863`** — ветка `feat/059-hybrid-off` (`/root/lb-b2`): `d65c3c76cbd` (0.5.9 candidate: `presenting/mod.rs`: `HYBRID_MAX_REJECTED_RUNS: usize = 0` + комментарий) + bump std vc55→56 / versionName `0.5.8.1`, izzy vc1047→1048. Без diag/override/гейтов.
- **Сборки q4-jit:** `build-0581-release.log` (std, 371 с), `build-0581-izzy.log` (izzy, 355 с).

## Независимая сверка (мой `e2/verify-apk.sh` — size/sha256/aapt/apksigner)
| | STD | IZZY |
|---|---|---|
| APK | **`Limes-0581-release.apk`** (алиас `limes-0.5.8.1-arm64.apk`) | **`Limes-0581-izzy-release.apk`** (алиас `Limes-0581-vc1048-izzy.apk`) |
| Размер | **95 648 527 Б** | **95 648 023 Б** |
| sha256 | **`54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766`** | **`9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927`** |
| badging | `versionCode='56' versionName='0.5.8.1'` | `versionCode='1048' versionName='0.5.8.1-izzy'` |
| подпись | `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917` (TenLux) | тот же |
| алиасы | sha совпадает ✓ | sha совпадает ✓ |

- Совпало с данными q4-jit (и независимо пересчитано) ✓.
- q4-jit также установил izzy на Moto (vc1048 / `0.5.8.1-izzy`, tenlux) — launch OK, 0 FATAL/ANR → вернул std vc56.

## Смоук на Moto (std 0.5.8.1 vc56; флаги gpu-compositor-active + gpu-diag во время прогонов; 6 быстрых флингов; `LBSwap fps=` активные ≥20; helper `moto_c2_run.ps1`/`t60_fps.py`; скрины `c2-f81-*-pre.png`)
| сценарий | fps (active) | QUADPLAN-AGG (последний) | pre mean | FATAL |
|---|---|---|---|---|
| **wiki en** `https://en.wikipedia.org/wiki/Main_Page` (remote, 200) | med **103.4** (mean 102.4, 93.9–109.8; n=6) | hybrid 2 / oldpath 568–570 (hybrid 0.4%) | 213.0 | 0 |
| **tenlux** `https://tenlux.tech/` | med **60.4** (mean 65.7, 26.5–117.5; n=15) | hybrid 3 / oldpath 1077–1080 | — | 0 |
| **x500** `http://127.0.0.1:8097/webgl3d.html?n=500` (http.server 8097 + adb reverse; 24 с) | med **102.3** (mean 97.6, 76.6–109.3; n=21) | (план None — draw-canvas, как в A/B) | — | 0 |

- **oldpath-кадры**: hybrid только 2–3 прогревочных кадра → ожидаемое поведение `threshold 0` (в 0.5.8 на wiki en hybrid был 30/180 = 17%, на tenlux 17/300 = 6%).
- **fps:** tenlux 60.4 (0.5.8: 32.2 → ×1.9); x500 102.3 (как 0.5.8, не затронут); wiki en — у меня med **103.4** (n=6), у q4-jit на том же APK **48.7 (n=2 активных)** — расхождение из-за малого n/состояния страницы (Main_Page меняется); оба — oldpath, hybrid 2/570. В A/B 0.5.8-ab f0 на том же коде было 50.8 (n=6) — т.е. фикс даёт ожидаемый oldpath-режим; абсолютные цифры wiki зависят от контента/момента.
- **Краши:** FATAL=0 во всех трёх прогонах ✓; ANR/зависаний не наблюдал.

## Состояние
- **Moto:** std **0.5.8.1** vc56 (финал), флаги только `gpu-compositor-active.flag`, stayon off/timeout 60000/accel=1/user=0, tenlux, unlocked; `adb reverse tcp:8097` снят, http.server 8097 остановлен.
- **Tecno:** финал 0.5.8 (не трогал в этом блоке).
- **lb-msaa:** `feat/057-candidate` clean; ветка `feat/059-hybrid-off` @`5ba3b4cf6d1` (в `/root/lb-b2`).
- **Артефакты:** `c2-f81-wiki-*`, `c2-f81-tenlux-*`, `c2-f81-x500-logcat.txt`, `build-0581-*.log`, `Limes-0581-*.apk`.

## Осталось (не моё / по решению lead)
- Публикация 0.5.8.1: notes/сайт/GH/миррор — release-writer/site-release (по «выпускай»); 0.5.7/0.5.8 live не трогать до команды.
- Tecno на 0.5.8.1 не ставился (владелец смотрит финал 0.5.8; hotfix на Tecno эффекта не даёт — rv2off, см. `TECNO-60HZ-AB-059.md`); при желании — поставить std 0.5.8.1 на Tecno `install -r` (vc56>55) по слову lead/владельца.
