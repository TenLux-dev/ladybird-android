# 059-HOTFIX-PLAN-q4 — план hotfix 0.5.8.1 (или 0.5.9): hybrid threshold 24→0

**Дата:** 28.12.2026 17:28 VLAT. **Статус:** план; сборка/публикация — только по слову владельца (ждём). Кандидат-сборка для смоука готова: **`Limes-059-hybridoff.apk`** (candidate2) — 95 648 563 Б, sha256 **`b121a0ad89d549d6bc50e7417cca0833e5c7dad237227bdf5c0c31571f4ab50d`**, vc55 / `0.5.9-candidate2`, коммит **`d65c3c76cbd`** (ветка `feat/059-hybrid-off`, от `3d93b1bb434` = 0.5.8-финал; `build-059-hybridoff.log`, 369 с; собран в lb-msaa, после — clean; **смоук Moto/Tecno — msaa**).

## Что меняется (1 строка)
`Services/Compositor/Rust/src/presenting/mod.rs`:
`const HYBRID_MAX_REJECTED_RUNS: usize = 24;` → **`= 0;`** (+ комментарий).
Смысл: hybrid (quad-plan) используется только для планов **без rejected-ранов**; если в кадре есть rejected-раны (rejected > 0) — кадр идёт oldpath (tiled replay), как при threshold 0 в A/B. Поведение для rejected==0-планов — как в 0.5.8 (не менялось; отдельные страницы с rejected=0 не проверялись).

## Почему (доказательная база)
- `059-AB-058-VS-0-q4.md`: на 0.5.8-финале (default 24) hybrid включается на 6–17% кадров скролла и стоит **~40–45% fps**: wiki en Main_Page **30.6 → 50.8 fps** (f24→f0), tenlux **32.2 → 58.0 fps**; x500 не затронут (план None: `reason=draw-canvas`, ~102 fps на всех порогах); habr default = oldpath (hybrid 1%; forced hybrid 16 мс/кадр, 6.6 fps). **QA tenlux slow 33.3 мс ≈ 32 fps = f24** (hybrid 17/300; чистый hybrid — 15.2 fps). **QA wiki ru «Россия» 6/6 good 8.33 мс** — там rejected 52–53 ≫ 24 → default и так oldpath → противоречия нет (страница другая: en Main_Page rejected 35–39 → гибрид проскакивает; ru «Россия» — всегда дроп; см. раздел «Сверка с QA-058-FINAL» в отчёте).
- `059-GATES-RESULT-q4.md`: гейты (BG-anim accept, scrollbar вне счёта, PaintVectorImage→per-run) **в default не включать**: vector-image-фикс включает медленный hybrid в landscape wiki (85→9 fps); BG-anim на wiki/tenlux не встретился; scrollbar −1. Diag+override (`a813f388c6d` / `6a82fbf20db`) — оставить в 059-ветках для замеров, не в hotfix.
- per-quad clip / chunked rings — не трогаем.

## Варианты версий (решение — lead/владелец)
| | **A. 0.5.8.1 hotfix (рекомендую)** | **B. 0.5.9** |
|---|---|---|
| Код | `3d93b1bb434` + `d65c3c76cbd` (1 строка) + bump | то же + возможно другие принятые фиксы (сейчас нет) |
| std | `versionCode 55→56`, `versionName "0.5.8.1"` → `Limes-0581-release.apk` / алиас `limes-0.5.8.1-arm64.apk` | vc56 / `0.5.9` |
| izzy | `izzy versionCode 1047→1048`, suffix `-izzy` → `0.5.8.1-izzy`; `Limes-0581-izzy-release.apk` / `Limes-0581-vc1048-izzy.apk` | vc1048 / `0.5.9-izzy` |
| notes | «hotfix: hybrid только без rejected-ранов (24→0): +fps wiki/tenlux, исправлен slow-режим tenlux 33 мс; x500 без изменений» | большой релиз — но реальных фич сверх 0.5.8 сейчас нет, поэтому hotfix предпочтительнее |

**Как собирать (когда GO):**
1. В `feat/059-hybrid-off` (или новой `release/0.5.8.1` от `d65c3c76cbd`): `UI/Android/build.gradle.kts` — std `versionCode = 56`, `versionName = "0.5.8.1"`; izzy `versionCode = 1048`, suffix `-izzy`; commit `0.5.8.1 release: ...` (версионный коммит — только gradle, как `3d93b1bb434`).
2. std: `e2/build-apk.sh <commit> Limes-0581-release.apk build-0581-release.log` (~6 мин, lb-msaa; координировать; после — clean).
3. izzy: `e2/build-izzy.sh <commit> Limes-0581-izzy-release.apk build-0581-izzy.log` (~1.5–2 мин, инкремент после std; проверить `aapt`: vc1048/`0.5.8.1-izzy`).
4. `e2/verify-apk.sh` — size/sha/aapt/cert; алиасы; обновить `RELEASE-058-FINAL-CHECK.md`-стиль чеклист (`RELEASE-0581-CHECK.md`).
5. Смоук: Moto — wiki en/ru, tenlux, x500, habr; 0 FATAL; LBSwap/PERF (ожидаемо = f0: wiki ~51, tenlux ~58, x500 ~102); Tecno 60 Гц (msaa: peak/min 60 → 0-vs-24/кандидат → вернуть 120/60); 0 крашей.
6. Публикация: только по «выпускай» владельца; сайт/GH/миррор — site-release/release-writer; 0.5.7/0.5.8 live не трогать до команды.

## Риски/откат
- Риск минимальный: 1 константа; oldpath — штатный путь (rv2off), 0.5.8-прод уже работает на oldpath на большинстве кадров; A/B f0 = 0 крашей, 0 регрессий визуально (M1: oldpath vs hybrid отличается только AA ±1 и динамическими зонами; f0 — oldpath).
- Откат: вернуть `24` (1 строка) / откатить коммит.
- Не входит: diag/override/гейты/vector-image/per-quad clip/chunked rings.

## Ожидаемые цифры после фикса (Moto 120, по A/B f0)
| сценарий | 0.5.8 (24) | 0.5.8.1 (0) |
|---|---|---|
| wiki en Main_Page | 30.6 fps | **~50.8 fps** |
| tenlux | 32.2 fps (slow 33 мс) | **~58.0 fps** |
| x500 | ~102 fps | ~102 fps (без изменений) |
| habr | oldpath (hybrid 1%) | oldpath (без изменений) |
| wiki ru «Россия» | oldpath (rejected 52–53) | oldpath (без изменений; QA 6/6 good 8.33) |

## Обновление 17:47 — Tecno 60 Гц и смоук candidate2 (msaa)
- **Tecno 60 Гц: 0-vs-24 разницы нет** (wiki 56.2 vs 57.7; tenlux 51.6 vs 52.5; FATAL 0) — на Tecno `renderer_v2=off` (rv2-gate: mali_g57=true), hybrid не используется ⇒ **hotfix на Tecno ничего не меняет** (и не нужен: проблемы fps на Tecno нет). Эффект фикса — на rv2-on устройствах (Moto: wiki en 30.6→~51, tenlux 32.2→~58).
- **Смоук candidate2 (`Limes-059-hybridoff.apk`, sha `b121a0ad…`) на Moto:** tenlux **59.9 fps** (oldpath), локальная wiki-copy **107.6 fps**, **FATAL 0** ✓; remote wiki в 17:28–17:30 лежала (не снят; на 0.5.8-ab f0 было 50.8). Подтверждает фикс.
- Итог: hotfix-план (вариант A: 0.5.8.1, vc56/izzy1048) остаётся; решение владельца (0.5.8.1 vs 0.5.9) ждём.
