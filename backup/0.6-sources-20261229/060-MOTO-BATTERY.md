# 060-MOTO-BATTERY — Moto G60s: батарея/нагрев 120 Гц vs 60 Гц (10+10 мин, локальная wiki-copy, unplugged, Wi-Fi ADB)

**Дата:** 29.12.2026 02:22–02:43 VLAT · q4-qa · task-274 · Moto G60s (Mali-G76 MC4, 1080×2460, 120 Гц) · **0.5.10 release vc58** (`Limes-0510-release.apk`, sha `c3d7862a…`).
**Unplugged — честно:** Moto переключена владельцем на Wi-Fi (ADB `192.168.10.129:5555`, `adb tcpip 5555`), USB выдернут; **каждый замер: `AC powered/USB powered/Wireless powered = false`, `status: 3` (discharging)**. Питание во время обоих циклов — только батарея ✓. Wi‑Fi не отваливался (ADB по Wi-Fi держался весь блок).
**Страница:** **локальная wiki-copy** `http://127.0.0.1:8137/en.wikipedia.org/wiki/The_X-Files.html` (сервер на PC, `adb reverse tcp:8137` по Wi-Fi ADB; сеть на страницу не шла). Загружена (focus LadybirdActivity).
**Скролл (одинаковый):** `input swipe 540 1900 540 700 160` + sleep 0.8 c; ping-pong каждые 20 свайпов; скрипт `qa-055/tecnobatt_moto.py` (SER через `Q4_SER`), `dumpsys batterystats --reset` перед каждой фазой.
**Режимы:** 120 Гц — `peak_refresh_rate 120; min_refresh_rate 120` (подтверждено: `mActiveModeId=2`, `REFRESH-RATE: mode=120.00001`); 60 Гц — `peak_refresh_rate 60; min_refresh_rate 60` → `mActiveModeId=1`, `REFRESH-RATE: mode=60.0`; после — **120/120 восстановлено** (`tran_refresh_mode` на Moto нет — Motorola).
**Яркость:** `settings screen_brightness=53` в обоих циклах (не меняла; владелец поправил при переключении Wi‑Fi: 52→58→53; зафиксировано 53 на старте каждой фазы).
**Артефакты:** `release-058/dirty-moto-regress/motobatt/motobatt-m120.json`, `motobatt-m60.json`; `qa-055/motobatt-m120.out`, `motobatt-m60.out`.
**Оговорка:** за ~2–3 мин до старта 120-фазы владелец ещё был в Settings (переключал Wi‑Fi) — старт фазы сделан после возврата фокуса в LadybirdActivity; темп 120/60 подтверждён логами.

## Таблица 120 vs 60 (Moto)
| Метрика | **120 Гц** (02:22:12 → 02:32:14) | **60 Гц** (02:32:40 → 02:42:42) | Δ / вывод |
|---|---|---|---|
| Свайпов / время | **566** / 600.9 с | **568** / 600.7 с | одинаково |
| Level % | 100 → **98** (−2) | 98 → **96** (−2) | **−2% в обоих** |
| Charge counter (мА·ч) | 5064.0 → 4962.72 (**−101.28**) | 4962.72 → 4861.44 (**−101.28**) | **−101.3 мА·ч в обоих** (шаг счётчика ~50.64 мА·ч → ровно 2 шага) |
| batterystats Discharge | **101 mAh** | **101 mAh** | одинаково (screen on) |
| Time on battery (bstats) | 10m 3s | 10m 18s | ≈10 мин |
| Батарея, °C | 31.8 → **35.2** (+3.4) | 35.7 → **35.4** (−0.3, остывала) | 120 греет |
| CPU / GPU, °C (dynamic блок) | 40.3 → **50.0** (+9.6) | 44.0 → 44.5 (+0.5) | 120 греет сильнее |
| SKIN (корпус), °C | 37.0 → **45.0** (+8.0) | 41.0 → 41.0 (0) | 120: +8.0; 60: 0 |
| POWER_AMPLIFIER, °C | 33.0 → 39.0 | 38.0 → 37.0 | — |
| NPU, °C | 40.3 → 50.0 | 44.0 → 44.5 | — |
| Voltage | 4298 → 4217 мВ | 4288 → 4244 мВ | — |
| CPU0 freq | 1.175 → 1.666 ГГц | 0.875 → 1.666 ГГц | — |
| Brightness | 53 | 53 | не менялась |
| Plugged | AC/USB/Wireless=false, status 3 | то же | unplugged ✓ |
| Режим (display) | mActiveModeId=2, REFRESH-RATE 120.00001 | mActiveModeId=1, REFRESH-RATE 60.0 | подтверждено |

Термосервис Moto тоже отдаёт два блока: первый — статичный (CPU/GPU/NPU 55.468, SKIN 40.0, BATTERY 30.0, POWER_AMPLIFIER 33.0), второй — динамический (в таблице).

## Вывод
- **Расход заряда за 10 мин одинаковый: −2% и 101 мА·ч в обоих режимах** (charge counter −101.28 мА·ч и batterystats Discharge 101 mAh в обоих) — как на Tecno (там −2% / 100 мА·ч).
- **Нагрев: 120 Гц греет заметно сильнее:** батарея 31.8 → 35.2 °C (+3.4), CPU/GPU до 50.0 °C, корпус 37.0 → 45.0 °C (+8.0); на 60 Гц (старт тёплый 35.7) батарея 35.4 °C (−0.3), CPU/GPU ~44.5, корпус 41.0 (0).
- **Оговорки:** 60-фаза стартовала тёплой (после 120) — ΔT несимметричен (как и на Tecno); один прогон на режим; 10-мин окно (шаг счётчика 1–2%, charge counter шаг 50.64 мА·ч → оба ровно 2 шага); яркость 53 (у Tecno 16 — яркость разная, сравнение «по знаку», не абсолют); Wi‑Fi ADB/радио не изолировались; Moto 120 Гц known issue (порча при быстром скролле) не мешал замеру — скролл тот же.

## Сравнение с Tecno (для единой EN-таблицы)
| | Tecno (120 / 60) | Moto (120 / 60) |
|---|---|---|
| Level | 99→97 / 97→95 (−2 / −2) | 100→98 / 98→96 (−2 / −2) |
| charge counter Δ | −100 / −100 мА·ч | −101.3 / −101.3 мА·ч |
| batterystats Discharge | 100 / 100 mAh | 101 / 101 mAh |
| батарея °C | 34.6→38.5 / 38.5→37.3 | 31.8→35.2 / 35.7→35.4 |
| CPU/GPU °C | 40.0→53.9 / 47.1→46.2 | 40.3→50.0 / 44.0→44.5 |
| SKIN °C | 36.9→44.7 / 42.8→40.7 | 37.0→45.0 / 41.0→41.0 |
| яркость | 16 | 53 |
| свайпы | 541 / 542 | 566 / 568 |
| plugged | unplugged | unplugged (Wi‑Fi ADB) |

## Состояние Moto после (02:43:10)
0.5.10 release vc58; флаги только `gpu-compositor-active.flag`; **peak/min 120/120 восстановлено**; stayon=off, timeout=60000; acc=1 rot=0; brightness 53 (как оставил владелец); unlocked; открыт tenlux release page; crash 0, ANR 0; reverse 8137 снят; сервер 8137 остановлен; `/sdcard/wiki-copy` убран; `adb usb` — возвращён USB-режим adbd (после всех замеров). Moto — clean.
