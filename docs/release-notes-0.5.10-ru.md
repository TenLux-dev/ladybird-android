# Limes 0.5.10 — обновление: плавнее скролл (W4 + FF-флик + raster 1.0) и пасхалка; плюс безопасность из 0.5.9

**Limes 0.5.10 — обновление (29 декабря 2026).** Небольшой, но приятный релиз: скроллбар больше не убегает вперёд контента (W4 — «воблинг» на Tecno), флик переработан в духе Firefox/Vedalia (затухание по времени + подхват импульса повторным фликом), в движении сразу полное разрешение (raster 1.0), при первом запуске после обновления — маленькая пасхалка. Безопасность из 0.5.9 (#19920 Referer расширения, #20378 HSTS с точкой) на месте. Перф/UI-состав 0.5.9 больше не менялся.

> **Неофициальная сборка на движке Ladybird. Не связана с Ladybird Browser Initiative.** Это не официальный релиз Ladybird.

**Как мерили.** Moto G60s (Mali-G76 MC4, 1080×2460, 120 Гц) и Tecno KL7 (Mali-G57 MC2, Android 14, 60 Гц), JIT ON, прод-дефолты. **Состав 0.5.10 = 0.5.9 + W4 (default ON) + FF-флик (default ON) + пасхалка + raster 1.0 (default)**; 0.5.9 = 0.5.8.1 + #19920 + #20378. Источники: `RELEASE-0510-BUILD.md` (финальные APK, QA-гейт release APK), `RELEASE-0510-RC.md`, `059-FF-FLING.md`, `059-W4-SCROLLBAR-FIX.md`, `059-PLACEHOLDER-EGG.md`. **QA:** независимый QA q4-qa (Moto, `QA-0510-FINAL.md`) — **OK/GO**; QA-гейт release APK в `RELEASE-0510-BUILD.md` (Moto, self-QA q4-jit) + RC-прогоны; 13 страниц **744 pass / 0 fail**, 0 FATAL/ANR.

## Что нового в 0.5.10

| Что | Результат |
|---|---|
| **W4 — скроллбар ждёт контент (Tecno)** | в быстром флиге полоса прокрутки обновлялась раньше, чем дорисовывался контент — низ «слегка отставал» (воблинг). Теперь scrollbar-only damage у правого края расширяется до полного растра → скроллбар и контент всегда на одной позиции; инвариант прокрутки 0/0; W4 ON по умолчанию. |
| **FF-флик — как в Firefox/Vedalia** | затухание по времени `exp(-k·dt)`, k=1.25/с (одинаково на 60 и 120 Гц); повторный флик подхватывает остаток импульса (carry 0.68). Moto: single **1664→3514 px (+111%)**, repeat **2983→12897 px (×3.7)**; Tecno: single **1333→2757–2820 (+107%)**, repeat **2529→10288 (×4.1)**. **Medium короче на ~22%** (Moto 731→571, Tecno 573→448) — намеренно, в коридор Firefox/Vedalia (586–587 / 433–504). Off: `ff-fling-off.flag`. |
| **Raster 1.0 в движении** | раньше во время скролла кадр рисовался в 0.75 и «дорастал» после остановки; теперь в движении сразу 1.0 — текст и границы резкие. S0: 0.75 vs 1.0 по скорости без разницы (Moto 8.34/8.33, Tecno 16.77/16.75); пиксель RC vs 0.5.9: mean_abs 0.207, changed 0.13%. 0.75 можно вернуть `raster-scale.flag=0.75` (или `raster-scale-off.flag` — 1.0). |
| **Пасхалка при первом запуске после обновления** | «Помогите, я запер…» / “Help, I am trapped…” — сценка на стартовой: typewriter → пауза → backspace → обычный hint; показывается **один раз на версию** (`last_seen_version_code`), отменяется фокусом/вводом/onPause; при reduce motion — статично. У кого данные уже от vc58 (напр. Tecno) — не показывается. |
| **Безопасность (из 0.5.9)** | URL расширения (его уникальный id) больше не уходит сайтам как Referer (#19920); HSTS применяется и к именам с точкой на конце — `example.com.` (#20378). CVE не заявляем; перф/UI-изменений от 0.5.9 нет. |

## Проверка (Moto, release APK; `RELEASE-0510-BUILD.md`, `dirtydom/rc0510/`)

- **Установка:** std `install -r` поверх 0.5.9 (vc57) → **vc58 / 0.5.10**, холодный старт ок.
- **Пасхалка:** первый запуск после апгрейда — UI dump: «Помогите, я запер…» (оба поля hint), logcat `PLACEHOLDER-EGG: сценка показана (versionCode=58)`; второй запуск — обычный hint → **ровно 1 раз**.
- **13 страниц:** **744 pass / 0 fail, crash 0** (13/13).
- **x500 ×3:** **104.2 / 104.3 / 104.2 → median 104.2** (≥104); FENCE чист: timeouts/fallbacks/failures 0, bad 0. (RC: 106.1/104.2/105.2 → 105.2; FF-ON ретест 105.3/104.2/103.6 → 104.2.)
- **scroll_probe:** tenlux — median **8.34 мс**, p95 15.89, p99 16.8, jank15 7.2%, fps **112.0**; wiki — median **8.36**, но **в этом прогоне remote-вики поймала load-столл** (p95 58.71, max 495.9, jank15 27.7%); на RC wiki — 8.34 / p95 16.69 / jank 7.2% / fps 112.0. Это не регресс 0.5.10 (remote-вики нестабильна; на RC — ровно).
- **W4-инвариант при FF ON** (Tecno, gpu-diag ×2): scrollbar-column-с-новым-off = **0 / 0** ✓; **FF ON** — single/repeat A/B на RC-коде (выше); пиксель/ghost RC vs 0.5.9: mean_abs 0.207, changed 0.13% — идентично.
- **IZZY:** `install` → **vc1050 / 0.5.10-izzy** → launch tenlux → OK, crash 0.
- **0 FATAL/ANR:** crash buffer 0, picks crash 0, x500 bad=0. Tecno: 0.5.10 release (vc58, данные сохранены, `lastSeen=58` → пасхалка не показывалась), flags только `gpu-compositor-active`, unlocked; Moto — возвращён 0.5.9 vc57 clean (QA-стенд).

## Ограничения (честно)

- **120 Гц на Moto G60s — по-прежнему known issue:** при быстром скролле на 120 Гц возможны полосы/битые глифы (тайминг-гонка; обход — 60 Гц). 0.5.10 её не исправляет.
- **Landscape на Tecno:** поворот работает (auto-FIFO + recreate из 0.5.8), но fps в ландшафте ниже (20→8 после поворота) — не оптимизировали; портрет 110–114 fps (ref 120).
- **«Воблинг» на Tecno — исправлен (W4):** отставал именно скроллбар; теперь scrollbar = контент. Других «воблингов» в 0.5.10 не заявляем.
- **Флик:** одиночный и серия стали длиннее (single +111%, repeat ×3.7 на Moto; +107% / ×4.1 на Tecno), а **средний — короче на ~22%** — это намеренно, в коридор Firefox/Vedalia. Если средний нужен длиннее — есть ручки (`scroll-quad-exp.flag`, `scroll-quad-off.flag`).
- **x500 шумный** (104.2 median, n=3; без гарантии ≥104); **Q1 42.2 мс** (цель ≤35–40 не взята) и **p4 75.3–74.8 мс** — из 0.5.8, в 0.5.10 не менялись; 13 страниц 744/0.
- **Не Chrome:** Ozon antibot; нет Widevine/DRM; только подписанные Mozilla XPI (Chrome Web Store/CRX нет); PWA без push/background sync; перевод — ML Kit ru↔en, нужен Google Play Services; сравнения с Chrome не было.
- **WebGPU — упрощённый** (MSAA 4×, depth24plus, compute; не весь спектр; проверено на Moto G60s). Флаги `ff-fling-off.flag`, `raster-scale.flag=0.75`, `scroll-quad-*.flag`, `gpu-diag.flag` — тест/override.
- **Независимый QA q4-qa (Moto, `QA-0510-FINAL.md`) — OK/GO:** 13 стр 744 pass / 0 fail, x500 median 104.0 (104.6/101.1/104.0; FENCE чист), tenlux 9/9 good (8.33–8.35, p95 8.68–16.71, jank 4.0–10.5%), wiki fast-scroll ru 3/3 + en 2/3 (+1 промах флинга; p95 8.53–16.58, без load-столлов), пасхалка 1× (после pm clear; на восстановленной вкладке не показывается — by design), izzy vc1050 install/launch ✓, FATAL/ANR 0; self-QA q4-jit (release APK) подтверждён (104.2; 744/0; tenlux 8.34/15.89).

## Сборки и установка

- **Standard APK:** `limes-0.5.10-arm64.apk` — **95 676 951 Б**, versionName `0.5.10`, versionCode **58**, SHA-256 `c3d7862a6506ce0ec3c232db326cdc9bd8cabafd3a09dc76fab104706bd2201c`; JIT ON, TenLux; встроенный апдейтер 0.5.1.
- **izzy-сборка:** `limes-0.5.10-izzy-arm64.apk` — **95 676 439 Б**, versionName `0.5.10-izzy`, versionCode **1050**, SHA-256 `7062dc996fc677031af3cfcf2738601f6f1dd179d7c786b78f3ff13cda9cf20f`; тот же код, `IZZY_BUILD=true`, **без встроенного апдейтера** (обновления через F-Droid), TenLux.
- Обе сборки — arm64, Android 11+ (minSdk 30, targetSdk 35), подпись TenLux (`340eca92…`), пакет `tech.tenlux.ladybird`: **ставится поверх 0.5.9** (vc57 / izzy 1049), 0.5.8.1, 0.5.8, 0.5.7, 0.5.6-пререлиза и более старых 0.5.x с сохранением данных (`Settings.json`, DNS-настройки, карта zoom). izzy — отдельная сборка (vc1050), ставится своим APK.
- Коммит: `ddf598ef20b609ba68921469088dc959ebbed798` (ветка `feat/059-0.5.10-rc`); логи: `build-0510-release.log` (224 с), `build-0510-izzy.log` (327 с). Состав: 0.5.9 + W4 + FF-флик + пасхалка + raster 1.0; ничего другого.
- **Ссылки:** сайт — [tenlux.tech/limes](https://tenlux.tech/limes/); страница релиза — RU: https://tenlux.tech/limes/release-0.5.10/, EN: https://tenlux.tech/limes/release-0.5.10/en/; GitHub — https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.10; changelog — [changelog.json](https://tenlux.tech/limes/changelog.json); бенчи — [Limes Bench](https://tenlux.tech/limes/lab/).

## Контрольные суммы
- `limes-0.5.10-arm64.apk` — 95 676 951 Б, versionCode 58, versionName 0.5.10, SHA-256 `c3d7862a6506ce0ec3c232db326cdc9bd8cabafd3a09dc76fab104706bd2201c`.
- `limes-0.5.10-izzy-arm64.apk` — 95 676 439 Б, versionCode 1050, versionName 0.5.10-izzy, SHA-256 `7062dc996fc677031af3cfcf2738601f6f1dd179d7c786b78f3ff13cda9cf20f`.
