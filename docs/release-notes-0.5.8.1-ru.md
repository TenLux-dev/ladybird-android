# Limes 0.5.8.1 — hotfix: hybrid только для планов без rejected-ранов

**Limes 0.5.8.1 — hotfix к 0.5.8 (28 декабря 2026).** Одна строка в композиторе: `HYBRID_MAX_REJECTED_RUNS: usize = 24 → 0` — hybrid (quad-plan) используется только для планов **без rejected-ранов**; если в кадре есть rejected-раны (`rejected > 0`) — кадр идёт oldpath (tiled replay). В 0.5.8 дефолт включал hybrid на 6–17% кадров скролла и терял на них ~40–45% fps. Состав 0.5.8 тот же, других изменений кода нет.

> **Неофициальная сборка на движке Ladybird. Не связана с Ladybird Browser Initiative.** Это не официальный релиз Ladybird.

**Как мерили.** Moto G60s (Mali-G76 MC4, 1080×2460, 120 Гц) и Tecno KL7 (Mali-G57 MC2, Android 14, 60 Гц), JIT ON, прод-дефолты. **A/B 0.5.8-финал (порог 24) vs порог 0** — `059-AB-058-VS-0-q4.md` (Moto, LBSwap fps; `Limes-059-058thr.apk` = 0.5.8-финал + diag), **Tecno 60 Гц** — `TECNO-60HZ-AB-059.md`, **смоук фикс-кода** — `CANDIDATE2-SMOKE-059.md` (`Limes-059-hybridoff.apk`, vc55 / 0.5.9-candidate2, коммит `d65c3c76cbd`). **Отдельного полного QA-вердикта на 0.5.8.1 нет**; x500/scroll/Q1/p4/13 страниц на 0.5.8.1 не перемерялись — ожидаемо как 0.5.8 (x500 фикс не затронут: hybrid там не участвует).

## Что исправлено

- **1 строка:** `Services/Compositor/Rust/src/presenting/mod.rs`: `const HYBRID_MAX_REJECTED_RUNS: usize = 24;` → **`= 0;`** (+ комментарий). Коммит `d65c3c76cbd` (ветка `feat/059-hybrid-off`, от 0.5.8-финала `3d93b1bb434`; без diag/override/гейтов); релизный коммит — `5ba3b4cf6d1c7cac9555e1b7c9f35e54d91a0863`.
- **Смысл:** hybrid (quad-plan) — только для планов без rejected-ранов; планы с `rejected > 0` → oldpath (tiled replay), как rv2off. Поведение для `rejected == 0`-планов — как в 0.5.8 (не менялось; отдельные страницы с `rejected == 0` не проверялись).
- **Почему:** hybrid-кадр — raster.paint 1.2–16 мс (draw ~50–350 квадов + replay rejected-ранов) против oldpath 0.30–0.40 мс (тайлы в кэше). В 0.5.8 hybrid включался на 6–17% кадров скролла, но это стоило ~40–45% fps.

| Сценарий (Moto 120 Гц) | 0.5.8 (порог 24) | 0.5.8.1 (порог 0) | Что |
|---|---:|---:|---|
| wiki en Main_Page | 30.6 fps | **50.8 fps** (A/B, n=6); финальный смоук — oldpath, **~50–103 fps** (n=2–6: 48.7 / 103.4) | hybrid 30/180 (17%) → 1/330 (2/570) |
| tenlux.tech | 32.2 fps | **58.0 fps** (A/B, n=6); финальный смоук 57.8–60.4 (n=1–15) | hybrid 17/300 (6%) → 2/360 (3/1080) |
| x500 | 101.3 fps | 102.2 fps (A/B); финальный смоук 102.3–103.2 (n=20–21) | **без изменений**: план None (`reason=draw-canvas`), hybrid не участвует |
| habr | oldpath (hybrid 1%) | oldpath (без изменений) | forced hybrid 16 мс/кадр, 6.6 fps — не используется |
| wiki ru «Россия» | oldpath | oldpath (без изменений) | rejected 52–53 ≫ 24 → и в 0.5.8 уже oldpath; QA 6/6 good 8.33 мс |
| Tecno (60 Гц) | wiki 57.7 / tenlux 52.5 | wiki 56.2 / tenlux 51.6 | **разницы нет**: `rv2-gate` = off (`mali_g57=true`), hybrid не используется |

- **Смоук фикс-кода (Moto, candidate2, `d65c3c76cbd`):** tenlux **med 59.9 fps** (oldpath; hybrid 3/990), локальная wiki-копия **107.6 fps** (oldpath; hybrid 2/450), **FATAL 0**; remote-вики в 17:28–17:30 лежала → на candidate2 не перемеряна; на 0.5.8-ab с порогом 0 remote-вики давала 50.8 fps (тот же код + строка 24→0).
- **Финальный смоук 0.5.8.1 (Moto; q4-jit + msaa):** std vc56/`0.5.8.1` — `install -r` поверх 0.5.8: wiki en Main_Page — oldpath, **~50–103 fps** (n=2–6: med 48.7 у q4-jit, 103.4 у msaa; контент/окно; на 0.5.8 — 30.6 из-за hybrid 30/180), tenlux **57.8–60.4** (n=1–15; на 0.5.8 — 32.2), x500 **102.3–103.2** (n=20–21; как 0.5.8), ru «Россия» 78.2 (n=3, oldpath); **FATAL=0, ANR=0**, crash buffer пуст. izzy vc1048/`0.5.8.1-izzy`: `install -r` → запуск tenlux ок (mean 28.5), **FATAL/ANR=0**; затем возвращён std.
- **Эффект — на rv2-on устройствах (Moto: wiki en, tenlux).** На Tecno (`rv2off`), x500, habr и ru-«Россия» — без изменений.
- **Честно:** `rejected == 0`-страницы отдельно не проверялись (там hybrid как в 0.5.8); remote-wiki fps на candidate2 не снят (Wikipedia лежала; эквивалент — 50.8 fps на том же коде с порогом 0; финальный смоук wiki en — ~50–103 fps, n=2–6, зависит от контента/окна); Tecno-замер — косвенный (0-vs-24 без разницы, hybrid выключен гейтом).

## Сборки и установка

- **Standard APK:** `limes-0.5.8.1-arm64.apk` — 95 648 527 Б, versionName `0.5.8.1`, versionCode **56**, SHA-256 `54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766`; JIT ON, TenLux; встроенный апдейтер 0.5.1 (как в 0.5.8).
- **izzy-сборка:** `limes-0.5.8.1-izzy-arm64.apk` — 95 648 023 Б, versionName `0.5.8.1-izzy`, versionCode **1048**, SHA-256 `9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927`; тот же код, `IZZY_BUILD=true`, **без встроенного апдейтера** (обновления через F-Droid), подписан TenLux; ставится как отдельная сборка; смоук — Moto: `install -r` → vc1048 / `0.5.8.1-izzy`, запуск tenlux ок (mean 28.5), **FATAL/ANR=0**; std-смоук — см. bullet «Финальный смоук 0.5.8.1» (wiki en oldpath ~50–103 fps, tenlux 57.8–60.4, x500 102.3–103.2, FATAL/ANR=0).
- Обе сборки — arm64, Android 11+ (minSdk 30, targetSdk 35), подпись TenLux (`340eca92…`), пакет `tech.tenlux.ladybird`: ставится **поверх 0.5.8** (vc55 / izzy 1047), 0.5.7 (vc53 / 1045), 0.5.6-пререлиза (vc46 / 1042), 0.5.5 и более старых 0.5.x с сохранением данных (`Settings.json`, DNS-настройки, карта per-site zoom). izzy — отдельная сборка (versionCode 1048).
- **Состав — тот же, что 0.5.8:** 0.5.7-база (UX-пакет, A3H, Q4 V2, DNS-UX, upstream 2026.53, present-auto, DNS-шторка, Q1 42.2, p4 75.3/74.8, rv2off + inline-clip) + landscape-фикс (auto-FIFO в landscape + recreate swapchain), скроллбар «Минимал» (цикл Системный → Классический → Минимал; Classic не тронут), DNS-auto-retry (1.5/4/8 с), автоскрытие адресной панели через 6 с, W2b (затухание флинга по wall-time 120), B3.1/B3.4a/B3.5. Новых настроек нет; флаги `dirty-quad`/`scroll-shift`/`renderer-v2-*`/`rotate-recreate-off`/`gpu-diag` — только тест/override.
- **Ссылки:** сайт — [tenlux.tech/limes](https://tenlux.tech/limes/); страница релиза — RU: https://tenlux.tech/limes/release-0.5.8.1/, EN: https://tenlux.tech/limes/release-0.5.8.1/en/; GitHub — https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.8.1; changelog — [changelog.json](https://tenlux.tech/limes/changelog.json). 0.5.8 остаётся доступным; 0.5.9 — следующий.

## Ограничения (те же, что у 0.5.8)

- **120 Гц на Moto — known issue:** при быстром скролле возможны полосы/битые глифы (тайминг-гонка; на 60 Гц чисто; обход — 60 Гц). **Лёгкий «воблинг» на Tecno** (minor, без цифр) — не исправлялся. **Landscape fps ниже** — 20→8 после поворота (экран 60 Гц; hybrid на `rejected > 0` теперь не включается; не оптимизировали); портрет не просел (110–114 fps, ref 120).
- **QA 0.5.8:** cand15 x500 median **105.1** (3/3 ≥104; fence чист), scroll **6/9 good** (8.34–8.38; 2 slow + 1 mid — би-модальность Moto); 0 FATAL/ANR. 0.5.7/cand6: x500 105.0, scroll 9/9 good. Финал 0.5.8: смоук Moto (wiki/tenlux/landscape/auto-hide; FATAL 0); финальные std/izzy установлены и проверены; Tecno — на финальном 0.5.8 (vc55). Q1/p4/13 страниц на 0.5.8/0.5.8.1 не перемерялись (как 0.5.7: Q1 42.2, p4 75.3/74.8, 13 PASS).
- **0.5.8.1:** полного QA нет; смоук candidate2 (tenlux 59.9 fps, wiki local 107.6, FATAL 0); x500/habr/ru-wiki/Tecno — по A/B без изменений; known issues — те же.
- Прочее — как в 0.5.8: возможны артефакты при быстром скролле на G57 (сообщайте); `rejected == 0`-страницы не проверялись; DNS-auto-retry T3/T4 на порте не перепроверялись; автоскрытие панели — часть кейсов не перепроверялась; B3.2 откачен, B3.3 без кода, B3.4b отложено; ASurfaceControl/1b-шевроны/DNS-retry-хвосты/Android-улучшения — не в 0.5.8.1. Подробности — в notes 0.5.8.

## Контрольные суммы
- `limes-0.5.8.1-arm64.apk` — 95 648 527 Б, versionCode 56, versionName 0.5.8.1, SHA-256 `54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766`.
- `limes-0.5.8.1-izzy-arm64.apk` — 95 648 023 Б, versionCode 1048, versionName 0.5.8.1-izzy, SHA-256 `9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927`.
