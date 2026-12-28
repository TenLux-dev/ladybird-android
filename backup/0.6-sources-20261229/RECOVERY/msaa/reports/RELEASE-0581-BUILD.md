# RELEASE-0581-BUILD — 0.5.8.1 hotfix (std vc56 + izzy vc1048)

**Дата:** 28.12.2026 17:32–17:58 VLAT. **GO владельца:** «ну лей фикс» (через lead). **q4-jit-dev.** Сборка в `/root/lb-msaa` (после — clean `feat/057-candidate`), ветка кода `feat/059-hybrid-off` @ `/root/lb-b2`.

## Артефакты

| | STD | IZZY |
|---|---|---|
| APK | **`Limes-0581-release.apk`** | **`Limes-0581-izzy-release.apk`** |
| Алиас | `limes-0.5.8.1-arm64.apk` (тот же файл) | `Limes-0581-vc1048-izzy.apk` (тот же файл) |
| Размер | **95 648 527 Б** | **95 648 023 Б** |
| sha256 | **`54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766`** | **`9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927`** |
| `aapt dump badging` | `versionCode='56' versionName='0.5.8.1'` | `versionCode='1048' versionName='0.5.8.1-izzy'` |
| Подпись | TenLux cert `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917` | тот же |
| Лог | `build-0581-release.log` (371 с, gradle rc=0) | `build-0581-izzy.log` (355 с, gradle rc=0) |

Сверено через `e2/verify-apk.sh` (q4-jit) + независимо release-writer-057 (sha/размер/commit совпали) + msaa (независимая сверка APK/смоук — см. её отчёт).

## Коммит
**`5ba3b4cf6d1c7cac9555e1b7c9f35e54d91a0863`** — `0.5.8.1 release: versionCode 56, versionName 0.5.8.1; izzy vc1048 (0.5.8.1-izzy) — hotfix: HYBRID_MAX_REJECTED_RUNS 24 -> 0 (hybrid only for plans without rejected runs; oldpath otherwise)`.
Цепочка: `3d93b1bb434` (0.5.8 финал) → `d65c3c76cbd` (hotfix, 1 строка в `Services/Compositor/Rust/src/presenting/mod.rs`: `HYBRID_MAX_REJECTED_RUNS: usize = 24 → 0` + комментарий) → `5ba3b4cf6d1` (release-bump: `UI/Android/build.gradle.kts`: std vc55→56/0.5.8.1, izzy vc1047→1048).
**В 0.5.8.1 НЕТ:** diag-строк/override/гейтов (BG-anim, scrollbar-count, PaintVectorImage per-run, per-quad clip, chunked rings) — только 1 строка порога; никаких других изменений относительно 0.5.8.

## Почему (A/B, подробно — `059-AB-058-VS-0-q4.md`)
0.5.8-финал (default 24) включал hybrid (quad-plan) на 6–17% кадров скролла на rv2-on (Moto 120 Гц), и это стоило ~40–45% fps: wiki **en Main_Page 30.6 → 50.8** fps, tenlux **32.2 → 58.0** fps (QA slow 33.3 мс = f24; чистый hybrid 15.2 fps). x500 — hybrid не участвует (`reason=draw-canvas`, ~102 fps), habr default=oldpath, ru «Россия» — rejected 52–53 → oldpath и так (QA 6/6 good 8.33 мс), Tecno — `renderer_v2=off` по rv2-gate (mali_g57) → 0-vs-24 разницы нет (56.2 vs 57.7). Фикс: hybrid только для планов без rejected-ранов → oldpath для rejected>0 (проверено flag 0 на 0.5.8-ab).

## Смоук Moto (q4-jit; 17:50–17:56; флаги `gpu-compositor-active` + `perf-stats` на время замеров, потом сняты; stayon 7/timeout 1800000 на время, возвращены 0/60000)
- **std `Limes-0581-release.apk`** (vc56/`0.5.8.1`): `install -r` поверх 0.5.8 vc55 — Success.
  - wiki **en Main_Page**: загрузилась (mean 223.8); LBSwap fps: активные n=2, med **48.7** (32.8–64.6) — 0.5.8 было 30.6.
  - wiki **ru «Россия»**: mean 221.1; n=3, med **78.2** (28.0–91.5).
  - **tenlux** (`https://tenlux.tech/`): mean 27.7; n=1 активный **57.8** (0.5.8 было 32.2; slow 33 мс ушёл).
  - **x500** (`webgl3d.html?n=500`, http 8097 + adb reverse): mean 95.7; **n=20, med 103.2** (96–112).
  - **FATAL=0, ANR=0, crash buffer пуст**; версия vc56/0.5.8.1.
- **izzy `Limes-0581-izzy-release.apk`** (vc1048/`0.5.8.1-izzy`): `install -r` Success; запуск tenlux ок (mean 28.5); **FATAL=0, ANR=0**; затем возвращён std vc56 (`install -r -d` Success).
- **Moto после:** финал **std 0.5.8.1 vc56**, unlocked, tenlux, флаги только `gpu-compositor-active.flag`, stayon=0/timeout=60000, user=0/accel=1, crash=0. Сервер 8097 остановлен, reverse снят.
- Логи: `dirtydom/0581-{wiki-en,wiki-ru,tenlux,x500}-logcat.txt`/+png, `0581-izzy-tenlux.png`.
- **msaa** — независимая сверка APK + свой смоук 0.5.8.1 (см. её отчёт); **release-writer-057** — notes (`{{FINAL_IZZY_SMOKE}}` заполнен фактами выше), **site-release-057** — staging/деплой по слову lead/владельца.

## Известные ограничения (без изменений с 0.5.8)
- Moto 120 Гц быстрый скролл — тайминг-гонка (не исправлялась; P-A не лечит); Tecno 60 — чисто.
- Landscape hybrid — не включаем (гейты/vector-image не входят); v2 off для rejected>0.
- «Воблинг» Tecno — minor.

## Независимая сверка и смоук (msaa, `RELEASE-0581-VERIFY-059.md`; 17:50–18:00) — всё сошлось
- **verify (`e2/verify-apk.sh`, независимо):** STD 95 648 527 Б / `54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766` / vc56/`0.5.8.1` / cert 340eca92… ✓; IZZY 95 648 023 Б / `9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927` / vc1048/`0.5.8.1-izzy` / cert ✓; алиасы = те же sha ✓.
- **Смоук Moto (std 0.5.8.1, независимо):** wiki en med **103.4 fps** (n=6; hybrid 2/570 → oldpath, pre mean 213), tenlux med **60.4** (n=15; hybrid 3/1080), x500 med **102.3** (n=21) — **FATAL=0**. Moto после: 0.5.8.1 vc56, clean, unlocked, tenlux; reverse 8097 снят, http.server остановлен.
- **Про wiki en: 48.7 (q4-jit, n=2 активных сэмпла в коротком окне сразу после загрузки) vs 103.4 (msaa, n=6)** — оба oldpath (hybrid 2/570), разница в окне/контенте/выборке; главное — hybrid на en Main_Page больше не включается (0.5.8: hybrid 30/180 → 30.6 fps). Для notes корректнее ориентир msaa n=6 (103.4) и/или диапазон ~50–103 (oldpath), а не 48.7 как «типичное»; tenlux 57.8–60.4 (0.5.8: 32.2).
- **Итог:** 0.5.8.1 подтверждён двумя независимыми сверками/смоуками; Moto clean; публикация — по слову lead/владельца (release-writer-057 / site-release-057).
