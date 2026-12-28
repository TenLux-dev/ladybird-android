# CANDIDATE-6-VERIFY — candidate-6 (vc53) на Tecno: wiki fast-scroll ЧИСТ, 0 крашей; Moto @120/@60 не проверен — сеть Moto перестала грузить страницы (не краш)

**Дата:** 28.12.2026, 07:24–07:36 VLAT.

## APK
`release-058/Limes-058-candidate-6.apk` — 95 635 051 Б, sha256 `998bf24892e77abd083a13c7bb97e38e2339d7d17b8bb13ca19e75bbe5728f78`, vc **53**, versionName `0.5.8-candidate`, коммит **`015624cbd6c`** (`feat/058-candidate-6`, worktree `/root/lb-cand6`, сборка q4-jit) = candidate-5 (`cc9df74033e`) + inline-clip-local **без флага** (в `replay_records`: device inline-clip bounds → `local = inverse(canvas.matrix().extract_2d_affine()).map_rect(device)` → `push_clip`/`push_clip_path_bytes`) + vc52→53. Эксперимент-флагов/`tile-*` в cand6 нет.

## Tecno KL7 (G57, rv2off default, 60 Гц) — ПРОВЕРЕНО
Установка `install -r` поверх candidate-5 (vc52) → `Success`; `dumpsys package`: `versionCode=53`, `versionName=0.5.8-candidate`.
Флаги: только `gpu-compositor-active.flag` (owner-state; stayon=7/timeout=1800000/rotation=1 не трогал).
- Первый запуск: страница не загрузилась — экран «СТРАНИЦА НЕ ОТВЕЧАЕТ» (сетевой таймаут, не краш; `FATAL EXCEPTION` = 0). Перезапуск → загрузилась (mean 209).
- **`tecno-cand6.mp4` (`tecno-cand6-frames.png`): кадры 3–18 ЧИСТЫЕ** — текст читаемый, без полос/серых блоков/повторов, страница полная (mean 209→233, dark_frac 0.04, без spike). `FATAL EXCEPTION` в logcat = **0** (`tecno-cand6-logcat.txt`).
- Клипы активны (фикс не отключает клипы, только маппит bounds device→local).
- Оставлено: **candidate-6 vc53**, флаги — только `gpu-compositor-active.flag`, unlocked, приложение открыто на wiki (после теста), stayon=7/timeout=1800000/rotation=1 — не трогал. Владелец может смотреть.

## Moto G60s — cand6 установлен, но прогон не удался из-за сети
- `install -r -d -t` cand6 → `Success`; `versionCode=53`.
- Прогоны @120 Гц и @60 Гц: страница wiki **не загружается** — «СТРАНИЦА НЕ ОТВЕЧАЕТ»/тёмный экран загрузки (mean 28→13), хотя `ping en.wikipedia.org` и `ping 8.8.8.8` с Moto идут (0% loss, ~150 мс), Wi-Fi CONNECTED, airplane off, deviceLocked=0. После нескольких рестартов/перезагрузок вкладки и даже `https://example.com/` (mean 34) — **та же картина**: на Moto сейчас не грузятся страницы вообще (сетевой сбой/троттлинг на устройстве, не приложение: у Tecno в это же время wiki открылась). Поэтому **cand6 на Moto @120/@60 не проверен**; ранее (на `Limes-058-cliplocal.apk` с тем же кодом фикса, но через флаг) на Moto получено: @120 Гц — порча (known), @60 Гц — ЧИСТО даже без фикса (`MOTO-60HZ-RESULT.md`). cand6 = тот же код фикса, так что ожидание то же; перепроверить Moto при живой сети.
- Moto оставлен: **candidate-6 vc53**, флаги — только `gpu-compositor-active.flag`, refresh 120/120 (восстановлено), stayon off, timeout 60000, accel 1/user 0, uimode yes, лаунчер (HOME), unlocked.

## Доп. A/B на Moto @120 Гц (cliplocal APK, до cand6)
- `inline-clip-local + gpu-sync.flag`: `moto-inline-clip-local-gpu-sync.mp4` → **порча осталась** (кадры 4–10, полосы/блоки) → gpu-sync (ожидание GPU перед present) 120 Гц-гонку НЕ лечит.
- `raster-scale-off + inline-clip-local`: mean 28 → прогон невалиден (страница не загрузилась; сеть Moto), вывода нет.

## Итог
- **candidate-6 валиден для Tecno/G57**: wiki fast-scroll чист (с активными клипами), 0 крашей, vc53/0.5.8-candidate, флаги owner-state. Tecno оставлена на cand6 — владелец может смотреть.
- Moto: cand6 стоит (vc53, clean, 120/120); проверить @120 (known порча) / @60 (ожидается чисто) — после восстановления сети Moto.
- 120 Гц-гонка Moto остаётся открытой (gpu-sync не лечит; 60 Гц — обход; кандидаты: буфер/present-режим/число images, raster-scale, тайминг кадрового потока).
