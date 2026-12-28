# Tecno KL7 — батарея и нагрев: 120 Гц vs 60 Гц (Limes 0.5.10)

**Устройство:** Tecno KL7 (Mali-G57), Android 14 · **Limes 0.5.10 (vc58)** · **Дата:** 29.12.2026
**Сценарий:** 10 минут непрерывного быстрого скролла **локальной wiki-copy** (`The_X-Files.html`, HTTP 8137, **без сети**) в каждом режиме. Телефон **отключён от зарядки**, экран включён, яркость 16/255 (не менялась), `stayon=7/1800000`. 120 Гц: 541 свайп / 600.5 с; 60 Гц: 542 свайпа / 600.4 с. `dumpsys batterystats --reset` перед каждой фазой.

| Метрика | 120 Гц | 60 Гц | Δ / комментарий |
|---|---:|---:|---|
| Заряд (level, %) | 99 → 97 (**−2**) | 97 → 95 (**−2**) | Одинаково; шаг счётчика 1–2% — в пределах округления |
| Charge counter (мА·ч) | 4950 → 4850 (**−100**) | 4850 → 4750 (**−100**) | Одинаково |
| batterystats Discharge (mAh, screen on) | **100** | **100** | Одинаково (screen on 100) |
| Батарея, °C (start → end) | 34.6 → **38.5** (**+3.9**) | 38.5 → **37.3** (−1.2) | 120 греет; 60-фаза стартовала уже тёплой |
| CPU / GPU, °C (dynamic) | 40.0 → **53.9** (**+13.9**) | 47.1 → **46.2** (−0.9) | 120 греет заметно сильнее; 60 остывал |
| SKIN, °C (корпус) | 36.9 → **44.7** (**+7.8**) | 42.8 → **40.7** (−2.1) | 120: +7.8 °C; 60: −2.1 °C |
| Voltage (обе фазы) | 4381 мВ (01:29) → 4275 мВ (01:57) | — | Падение за весь тест ~106 мВ |

**Вывод.** По расходу за 10 минут разницы не видно: **−2% и 100 мА·ч в обоих режимах**. **120 Гц заметно сильнее греет:** батарея до **38.5 °C**, CPU/GPU до **53.9 °C**, корпус до **44.7 °C**, тогда как 60 Гц остывал (37.3 / 46.2 / 40.7 °C). 60-фаза стартовала уже тёплой после 120 — поэтому ΔT несимметричен; конечные температуры и динамика говорят в пользу «120 греет заметнее».

**Оговорки.**
- 10-минутная выборка мала для процентов: шаг счётчика 1–2%, 2% в обоих режимах — в пределах округления; для точного расхода нужен длинный тест (30–60 мин, лучше с полного заряда).
- 60-фаза стартовала тёплой (38.5 °C после 120) — нагрев 60 в начале мог быть остаточным; сравнивать стоит конечные температуры и динамику.
- Один прогон на режим, один телефон, яркость 16/255; сеть не участвовала (локальная wiki-copy); Wi-Fi/радиомодуль не изолировались.
- Настройки после теста восстановлены: `tran=120/peak=120/min=60`.

**Методика.** `input swipe 540 1900 540 700 160` + 0.8 с (ping-pong), 10 мин; 120 Гц: `tran=120/peak=120/min=60`; 60 Гц: `tran=60/peak=60/min=60`, затем восстановлено `120/120/60`. Замеры: `dumpsys battery`, `dumpsys batterystats`, `dumpsys thermalservice` / dynamic-датчик, `/sys/class/thermal`. Отчёт: `060-TECNO-BATTERY.md`; QA: q4-qa.

---

## EN — Tecno KL7 battery & thermals: 120 Hz vs 60 Hz (Limes 0.5.10)

**Device:** Tecno KL7 (Mali-G57), Android 14 · **Limes 0.5.10 (vc58)** · **Date:** 29 Dec 2026
**Scenario:** 10 minutes of continuous fast scrolling of a **local wiki copy** (`The_X-Files.html`, HTTP 8137, **offline**) in each mode. **Unplugged**, screen on, brightness 16/255 (unchanged), `stayon=7/1800000`. 120 Hz: 541 swipes / 600.5 s; 60 Hz: 542 swipes / 600.4 s. `dumpsys batterystats --reset` before each phase.

| Metric | 120 Hz | 60 Hz | Δ / note |
|---|---:|---:|---|
| Battery level | 99 → 97% (**−2**) | 97 → 95% (**−2**) | Same; 1–2% counter step — within rounding |
| Charge counter (mAh) | 4950 → 4850 (**−100**) | 4850 → 4750 (**−100**) | Same |
| batterystats Discharge (mAh, screen on) | **100** | **100** | Same |
| Battery temp, °C | 34.6 → **38.5** (**+3.9**) | 38.5 → **37.3** (−1.2) | 120 heats; 60 phase started warm |
| CPU / GPU, °C (dynamic) | 40.0 → **53.9** (**+13.9**) | 47.1 → **46.2** (−0.9) | 120 heats much more; 60 cooled |
| SKIN, °C | 36.9 → **44.7** (**+7.8**) | 42.8 → **40.7** (−2.1) | 120: +7.8 °C; 60: −2.1 °C |
| Voltage | 4381 mV (01:29) → 4275 mV (01:57) | — | ~106 mV over the whole test |

**Conclusion.** 10-minute drain is the same (**−2% / 100 mAh in both modes**). **120 Hz runs noticeably hotter:** battery up to **38.5 °C**, CPU/GPU **53.9 °C**, skin **44.7 °C**, while 60 Hz was cooling down (37.3 / 46.2 / 40.7 °C). Caveat: the 60 Hz phase started warm after 120 Hz, so ΔT is asymmetric; final temperatures and trend still favour "120 Hz heats more".

**Caveats.** Short 10-min window for % (1–2% counter step; 100 mAh both); 60 Hz started warm; single run per mode, one device, brightness 16/255; no network involved; settings restored to `tran=120/peak=120/min=60`.

*Rendered card for GitHub: `design/tecno-battery-060.png` (attach/upload to an issue or release).*
