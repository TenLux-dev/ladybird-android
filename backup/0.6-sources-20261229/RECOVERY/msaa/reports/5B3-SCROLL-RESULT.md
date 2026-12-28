# 5B-3 SCROLL — ЭТАП 1a: снижение торможения (k) + эталон Firefox 162 / Vedalia / vc53; Moto+Tecno

**Исполнитель:** webgpu-msaa-dev · **Дата:** 2026-12-27 16:30–17:25 VLAT · **Решение владельца:** 0.5.7 stable не выпускаем; первым шагом — не FF-like carry, а **просто уменьшить торможение** (`k`), единая физика 60/120, без carry/порогов/repeat-boost; эталон — **оригинальный Firefox 162** (+ Vedalia, если есть).
**Ветка:** `feat/vc53-scroll-physics` (от `feat/vc53-i32-q1` @737ae94214e; не push) → `74a21f35576` (cherry-pick прототипа carry — для 1b) → `b207d5d1c9f` (этап 1 с carry — отменён владельцем) → `8fdadb47454` (этап 1a) → **`d13635b10a1` (финал: default k=1.25/с)**.
**APK (финал):** `release-057/Limes-057-vc53-scroll-physics.apk` — **95 601 583 Б, sha256 `225a5afe6e47a6994a93f40c92990bc949691cd96d3861fd9905274aad903914`**; vc49/0.5.7, TenLux; лог `release-057/build-vc53-scroll-physics.log`; скрипт `ux-5b3/p390-build-vc53-scroll-physics.sh`. (Промежуточные: `2630a018…` k default 3.04; `50da0cd0…` b207 с carry.)
**Устройства:** только **Moto G60s** (Mali-G76 MC4, 120 Гц, FIFO) и **Tecno KL7** (Mali-G57 MC2, 60↔120 Гц, shared-continuous). **Adreno/эмулятора/других телефонов нет** — «проверка на Adreno/других» невозможна (уточнено у q4-qa: «Adreno 104.0» — ошибка, это Moto с MAILBOX); так и фиксируем.

## 0. TL;DR
- **Этап 1a сделан:** только `decay = exp(-k·dt)` (time-based, единая физика 60/120) + `k`; **carry/пороги/repeat-boost полностью убраны**; `stop` 25 как раньше; default **k=1.25/с**; градации `scroll-decay-k.flag` (2.28/−25%, 1.82/−40%, 1.37/−55%, 1.25, 1.55) без пересборки; `scroll-physics-off.flag` — старая формула (контроль 0.5.6). Лог `LadybirdScroll: SCROLL-PHYS: fling v=… k=… stop=…`.
- **FF 162 — главный эталон и он «дальше» всех:** Moto single **3418–3620 px**, medium 586–587, repeat **12520–13141 px (×3.6–3.85)**, rAF dtAvg **8.3–8.4 мс**. Vedalia Moto: 2421 / 560–582 / 8219–8351, rAF 9–11. Limes 0.5.6: 1664 / 728–730 / 2996, rAF 15.6–20.3.
- **k-градации (Moto, single):** 3.04 → 1630–1660; 2.28 → 2097–2100; 1.82 → 2515–2543; 1.37 → 3263–3264; **1.25 → 3514–3539 (финальный APK default: 3543) ≈ FF (3418–3620)** ✔.
- **Tecno при том же k короче на ~18%** (single: k=1.25 → 2865–2900; k=1.37 → 2667–2696); **FF на Tecno тоже короче** (single 2442 = 0.69× Moto; repeat 8000 = 0.62× Moto; medium 433–504 = 0.80×). Т.е. «одинаково на Moto и Tecno» одним k недостижимо: default k=1.25 → Moto≈FF, Tecno +18% к FF Tecno; для Tecno≈FF — `scroll-decay-k.flag=1.55` (оценка single ≈2440).
- **Tecno refresh 60→120 во время скролла подтверждён:** `LBSwap: REFRESH-RATE: 60.0 → 120.00001 → 60.0` (16:53:25→16:53:31); FF на Tecno rAF 8.4 (120 Гц). Наша `exp(-k·dt)` time-based → сама адаптируется; **v0 от герц не зависит** (`VelocityTracker.computeCurrentVelocity(1000,12000)` — px/s по времени; лог на обоих устройствах одинаков: single 9999–10000, medium 3999–4000, repeat 11110–11111) → поправка v0 не нужна; в старом коде `pow(0.975, dt·refresh)` из-за свитча 60→120 `k` прыгал 1.52→3.04 посреди флинга (поэтому vc53 на Tecno single 1333–1365 ≈ наш k=3.04).
- **Чего одним k не получить:** medium у нас 731–1480 px при любом k (FF 586, Vedalia 570) — у FF средний свайп почти не флиит; repeat без carry ×1.44–1.55 (FF ×3.6–3.85, Vedalia ×3.4) → **repeat-разрыв закрывается только этапом 1b (carry/повтор)**.
- **Каденция:** на tenlux-странице наш APK (default k=1.25) — SF median **8.34**, p95 8.59–16.71, fps 109–115, jank15 4.8–9.7% ✔; **на синтетической scroll-probe.html** наш кандидат рисует медленно (SF median 25–50 / rAF dtAvg 17–40; k не при чём — off-flag и старая формула так же), FF на той же синтетике rAF 8.3, Vedalia 9–11, 0.5.6 (recon) rAF 15.6–20.3 → это отдельный вопрос (не k), для дистанций страница валидна, для каденции — tenlux-страница.
- **Би-модальность Moto 8.3↔33.3 в моих сериях на scroll-probe.html не поймал:** 8/8 и 6/6 reps «slow» (median 25–50), good-репов 0; на tenlux-странице 2/2 good (8.34). В slow-репах display 120 Гц (activeMode id=2 fps=120.00001; peak/min=120/120; battery saver off; temp 30–31) → H1 (переключение дисплея) не подтверждён; дело в подаче кадров приложением/движком на этой странице. Требует отдельного разбора с q4-qa.

## 1. Таблицы дистанций (scroll-probe.html, CSS px; adb жесты: single 1000px/100мс, medium 600px/150мс, repeat 90мс→пауза 260→90мс; по 2 прогона)
### Moto G60s (120 Гц, FIFO, `ZY22DZVLMC`)
| k / эталон | single | medium | repeat | rAF dtAvg (single) |
|---|---|---|---|---|
| **FF 162.0.2** (`scroll-moto-ff.jsonl`) | **3418 / 3620** | **586 / 587** | **13141 / 12520** | **8.4 / 8.3**, over20 1/0 |
| **Vedalia 0.4.3.1** (`scroll-moto-vedalia.jsonl`) | 2421 (recon 2373–2377) | 560–582 | 8219 / 8351 | 9.8 (9.4–9.7 recon) |
| Limes 0.5.6 (recon) | 1664 | 728–730 | 2996 (×1.80) | 15.6–20.3 |
| наша база k=3.04 (=0.5.6-поведение) | 1630 / 1660 | 731 / 744 | 2985 (1 валидный; #2 сбой) | 19.4–25.7 |
| k=2.28 (−25%) | 2097 / 2100 | 905 / 905 | 3476 / 3513 | 24.0–27.5 |
| k=1.82 (−40%) | 2515 / 2543 | 1081 / 1082 | 4010 / 4262 | 24.3–26.5 |
| k=1.37 (−55%) | 3264 / 3263 | 1359 / 1368 | 4838 / 4917 | 28.9–29.5 |
| **k=1.25 (default, финал)** | **3514 / 3539**; финальный APK: **3543** | 1471 / 1480; финал 1480 | 5066 / 5075; финал 5462 | 29–32 |

### Tecno KL7 (60↔120 Гц, shared-continuous)
| k / эталон | single | medium | repeat |
|---|---|---|---|
| **FF 162.0.2** (`scroll-tecno-ff*.jsonl`) | **2442** | **433 / 504** | **8013 / 8002** (×3.3) |
| **Vedalia** | не установлена на Tecno | — | — |
| vc53-i32-q1 (старая формула, до APK) | 1333 / 1365 | 596 / 585 | 2615 / 2414 |
| наша база k=3.04 | 1331 (#1 477 — холодный старт, выброс) | 584 / 565 | 2275 / 2319 |
| k=2.28 | 1631 / 1718 | 744 / 745 | 2886 / 2872 |
| k=1.82 | 2070 / 2084 | 865 / 880 | 3422 / 3343 |
| k=1.37 | 2667 / 2696 | 1116 / 1142 | 4045 / 4090 |
| **k=1.25 (default)** | **2865 / 2900** | 1210 / 1236 | 4434 / 4396 |

**Отношения:** Tecno/Moto при одном k: 0.80–0.82 (k=2.28: 0.80; 1.82: 0.82; 1.37: 0.82; 1.25: 0.815). FF Tecno/Moto: single 0.69, medium 0.80, repeat 0.62. FF vs Limes 0.5.6: Moto single ×2.05–2.17, repeat ×4.2–4.4; medium FF **меньше** нас (586 vs 728–730). FF vs vc53 Tecno: single ×1.8, repeat ×3.3, medium ×0.8. rAF: FF Moto 8.3–8.4 / Tecno 8.4–8.5; Vedalia Moto 9–11; наш rAF: Moto 19–40, Tecno 17–30 (на синтетике).

## 2. Refresh-rate / v0 / единая физика (по замечанию владельца о 60↔120 на Tecno)
- **Факт (Tecno):** во время скролла дисплей переключается 60→120→60: logcat `LBSwap : REFRESH-RATE: mode=120.00001 … -> 120.00001` (16:53:25.498, дважды — DisplayListener) → `60.0` (16:53:31.489). В idle `dumpsys display`: active 60.000004; `peak_refresh_rate=120`, `min_refresh_rate=60`. FF на Tecno: rAF dtAvg 8.4 → во время скролла FF идёт на 120 Гц; наш Limes там же rAF dtAvg 17–30 (страница рисуется ~35–55 Гц).
- **Наша физика:** `decay = exp(-k·dt)` — k в 1/с, не зависит от refresh; при 60↔120 меняется только шаг dt → время/дистанция не должны зависеть от герц. **Но фактические дистанции Tecno ~18% короче Moto при том же k** — не из-за формулы: time-based; причина — каденция/потери на Tecno (rAF 17–30, меньше кадров, часть интервалов > 50 мс капа `coerceAtMost(50L)` в dt — потенциальная потеря хода). **FF тоже короче на Tecno (single −31%, repeat −38%)** — т.е. «дистанция не зависит от устройства» не выполняется даже у FF (вероятно frame-based/Scroller-кривая или оценка velocity на устройстве).
- **v0:** `VelocityTracker.computeCurrentVelocity(1000, 12000f)` → px/s по ВРЕМЕНИ жеста; от refresh не зависит. Лог `SCROLL-PHYS: fling v=…` на обоих устройствах совпал: single 9999–10000, medium 3999–4000, repeat 11110–11111 (одинаковые adb-жесты) → **поправка v0 не нужна**. Первый кадр флинга `dt=0.016 c` (фикс) — влияние <1%, задокументировано; далее dt — фактическое время между кадрами (кап 50 мс).
- **Старая формула и свитч:** `pow(0.975, dt·refresh)` ≡ `exp(-k_old·dt)` c `k_old = 0.0253·refresh`: 120 Гц → k=3.04, 60 Гц → k=1.52. Из-за переключения 60→120 во время флинга на Tecno `displayRefreshRate` обновляется DisplayListener'ом → k_old прыгает 1.52→3.04 посреди флинга; поэтому vc53 на Tecno (1333–1365) ≈ наш k=3.04 (1331–1631), а не «длинный 60-Гц флик». Наша `exp(-k·dt)` этот скачок убирает.
- **Что можно добавить (если владелец захочет «Tecno = Moto = FF»):** per-device `k` (файл `scroll-decay-k.flag`; Tecno≈FF при k≈1.55 → single ≈2440) — либо снять кап 50 мс/аккуратно накапливать dt и перепроверить Tecno-потери (кандидат на отдельный шаг; в 1a не менял).

## 3. Каденция (важно для «как Firefox»)
- **tenlux-страница** (https://tenlux.tech/limes/release-0.5.5/, scroll_probe.py, Moto, наш финальный APK default k=1.25, FIFO): rep1 median **8.34**, p95 8.59, jank15 4.8%, fps 114.5; rep2 median 8.34, p95 16.71, jank 9.7%, fps 109.4 → **120 Гц, хорошо** (для сравнения: FF rAF 8.3; в recon 0.5.6 — 8.36/45.79).
- **scroll-probe.html (синтетика 36 000 px, JS scroll-rAF)**: наш APK — SF median 25.04 (k=1.25), 41.66 (k=3.04), 25.04 (off-flag/старая формула), 33.25 (raster off) → **22–33 fps**, rAF dtAvg 17–40; FF на той же странице rAF 8.3–8.5, Vedalia 9–11, 0.5.6 recon 15.6–20.3. То есть **на синтетике наш кандидат рисует медленнее**; от k/нашей физики это не зависит (off-flag то же). Для дистанций страница валидна (один и тот же JS-замер у всех браузеров); для каденции/«плавности» — tenlux/FPS; синтетическая страница — отдельный вопрос (вероятно WebContent/слой/JS-rAF на длинной странице; не k).
- **Вывод:** снижение торможения даёт дистанцию FF, но не даёт «плавности FF»: rAF на tenlux 120fps ок (8.34), на синтетике — 22–33fps; FF держит 8.3 и на синтетике; repeat без carry ×1.5 vs FF ×3.7. Полный «как Firefox» = этап 1b (carry/повтор) + разбор каденции/этап 2 (композитор).

## 4. Moto би-модальность 8.3↔33.3 — что дала диагностика (`bimodal_diag.py`, `bimodal-moto-k125.jsonl`, `bimodal-moto-k304.jsonl`)
- Метод: per-rep force-stop → am start scroll-probe.html → latency-clear → swipe → 4.5 с → `SurfaceFlinger --latency` (как scroll_probe.py) + контекст (display mode, SF DesiredDisplayModeSpecs, battery/temp, power). Классификация: good median ≤10 / slow ≥25.
- **Результат:** k=1.25: 8/8 slow (median **49.94–49.98**, p95 58.5–66.7, frames 93–96, dur ~4.52 с, fps ~20.5); k=3.04: 6/6 slow (median **41.66**, p95 50–88, frames 60–66, dur ~3.9 с, fps ~15.7, max 975–992 мс). **good-репов на синтетике не было**; на tenlux-странице — 8.34/8.59–16.71 (good).
- **Контекст в slow-репах:** `mActiveModeId=2`, `activeMode={id=1, … refreshRate=120.00fps}`, SF `primary range: [120.00fps 120.00fps]`, `peak_refresh_rate=120`, `min_refresh_rate=120`, `low_power=0`, `mScreenBrightnessBoostInProgress=false`, battery 100% USB, temp 30.0–30.7 °C. → **это не переключение дисплея/не battery saver/не температура**; H1 не подтверждён. В slow-репах SF real-time 120 Гц, но приложение отдаёт кадры ~20–33 fps → H3 (engine cadence на синтетике). FIFO vs shared в этих репах не переключал (shared как контроль не гонял в этой серии — по recon: shared 8.33–8.45/0% jank; MAILBOX хуже).
- **Не поймал good/slow-чередование на синтетике** (у q4-qa оно было на её странице/методике) — передаю q4-qa: её классификация и мои наблюдения (синтетика: наш app всегда ~20–33 fps; tenlux: 8.34) → вероятно, би-модальность зависит от страницы/состояния WebContent; нужен совместный разбор (atrace/LBSwap fps/display на её сетапе).
- x500/FIFO не трогал (FIFO остаётся на Moto; shared не включал).

## 5. Рекомендация / вопросы к lead
1. **Default k=1.25** (финальный APK `225a5afe…`): Moto single 3514–3543 = FF 3418–3620 ✔ (в коридоре 3400–3600). Tecno single 2865–2900 = +18% к FF Tecno (2442): **либо оставить так (Moto=FF; Tecno чуть длиннее FF, но FF сам на Tecno короче), либо `scroll-decay-k.flag=1.55` для Tecno (≈2440=FF Tecno)**, либо компромисс k=1.37 (Moto 3264 = −7% FF; Tecno 2681 = +10% FF Tecno) — ровнее между устройствами. Прошу решение.
2. **medium**: у нас при любом k 731–1480 (FF 586, Vedalia 570) → одной k-настройкой «как FF» по всем сценариям не выходит (у FF средний свайп почти не флиит); это порог/кривая — этап 1b или отдельно.
3. **repeat**: без carry ×1.44–1.55 (FF ×3.6–3.85, Vedalia ×3.4) → для repeat-цели нужен **этап 1b (carry/повтор)**: код прототипа уже в ветке (`74a21f35576` / `b207`), вернуть после оценки 1a; пороги Vedalia-like (жест ≥1200–1500, остаток ≥600–1500, same-sign, factor 1.0, cap 18–20k) — но это уже следующий шаг по решению владельца.
4. **Каденция/«плавность»**: tenlux — 8.34 (ок); синтетика — 22–33 fps (не k); FF 8.3; для полного «как FF» — этап 2 (композитор) + разбор синтетической каденции.
5. **Других устройств/Adreno нет** — фиксируем честно.

## 6. Артефакты
- APK: `release-057/Limes-057-vc53-scroll-physics.apk` (sha `225a5afe…`, default k=1.25); история: `2630a018…` (default 3.04), `50da0cd0…` (b207 carry).
- Скрипты: `release-058/scroll_run.py` (сценарии+парсер лога, `--app limes|firefox|vedalia`, `--ui-url` для FF Tecno), `bimodal_diag.py`, `ff_onboarding.py`, `scroll_stage1a.py`, `scroll_final_default.py`, `mk-scroll-phys-build.py`; `ux-5b3/p390-build-vc53-scroll-physics.sh`.
- Данные: `scroll-moto-ff.jsonl`, `scroll-moto-ff-now.jsonl`, `scroll-moto-vedalia.jsonl`, `scroll-tecno-ff.jsonl`, `scroll-tecno-ff2.jsonl`, `scroll-tecno-base.jsonl`, `scroll-{moto,tecno}-k304.jsonl`, `-k228`, `-k182`, `-k137`, `-k125`, `scroll-moto-final-default.jsonl`, `bimodal-moto-k125.jsonl`, `bimodal-moto-k304.jsonl`, `sp-moto-local.json`; скрины `tecno-ff-state*.png`, `moto-state-ff1.png`; `5B3-SCROLL-PLAN.md` (обновлён: 1a/1b/2 + FF-эталон).
- Стенд: `release-056/ux-scroll/serve.py` (8091) + `scroll-probe.html`; `adb reverse tcp:8091 tcp:8091` на Moto и Tecno; WSL-обёртка `/usr/local/bin/adb` → Windows adb (для python-скриптов из WSL).

## 7. Что НЕ сделано / ограничения
- Независимый QA q4-qa (2–3 окна, интерлив baseline↔candidate n≥5–6, критерий good≥80% / median good ≤8.5 / p95 ≤12–15 / jank15 ≤15–20%) — **передано q4-qa** (APK/sha, флаги, метод); сам 2–3 окна не гонял (по 1 серии на k; FF Moto 2+1, Tecno FF 2).
- «Другие телефоны/Adreno» — устройств нет (только Moto Mali-G76 + Tecno Mali-G57); Vedalia на Tecno не установлена.
- Repeat-цель ×3.6–3.85 без carry не достигнута (осознанно, этап 1a); medium > FF; синтетическая каденция 22–33 fps (не k); би-модальность good/slow на синтетике не воспроизвёл (все slow).
- Кап dt 50 мс (возможная причина Tecno-потерь) не менял; v0-поправка не понадобилась (v0 time-based, одинаков на устройствах).
- Moto: **owner-state восстановлен** — 0.5.5 vc45 (17:07:48), ya.ru, HaGeZi+kill-switch, флаг только `gpu-compositor-active`, тест-флаги (`scroll-*`, `smooth-scroll-off`) удалены, stayon off, timeout 600000, awake. (Moto разблокирована паттерном q4-qa; до этого была на lock screen.)
- Tecno: **восстановлен** — vc53-i32-q1 std (vc49, 17:08:16), HaGeZi+kill-switch (probe ok, config 60000/5000), флаг только `gpu-compositor-active`, тест-флаги удалены, release-0.5.5, presentMode 1000111001, awake; `screen_off_timeout=60000`/`stayon=0` — как было до теста (не менял). FF на Tecno: прошёл onboarding-экран (тап «Продолжить»), старые вкладки не трогал.
- `lb-msaa`: возвращён на `feat/057-candidate` @6a17a57d1ab (clean, JIT снят).
- **Бэклог (напоминание):** `_work/release-032/BACKLOG-2026-12-27-LIMES.md` — идеи (заметка/часы/топ-сайтов, кастомизация меню/плиток, drag вкладок в группу, фоновые превью, виджеты) — 1–2 пункта в план следующего захода; спросить владельца, брать ли.
