# INLINE-CLIP-LOCAL-RESULT — фикс `inline-clip-local` ЧИСТО на Tecno (G57/oldpath); на Moto (G76) и oldpath(rv2off), и hybrid остаются битыми

**Дата:** 28.12.2026, 07:07–07:18 VLAT · Moto G60s (rv2 on / rv2off по флагу) и Tecno KL7 (G57, rv2off). wiki `/wiki/Main_Page`, 6 быстрых fling'ов, запись нативно.

## Сборка
`release-058/Limes-058-cliplocal.apk` — 95 642 031 Б, sha256 `d3cc045448ede7e62a67287b52de3a47d5495b8c3968b54052dc1e3385f455b3`, коммит **`252614bdd31`** (`feat/058-tiled-scratch-h1`, от `f21e4ba42b4`; `Libraries/LibCompositing/Rust/src/display_list/replay.rs`; `inline_clip_patch.py`).
Флаги:
- **`inline-clip-local.flag`** — в `replay_records`: `clip.clip_rect_or_path_device_bounds` (device-space) → local = `inverse(canvas.matrix().extract_2d_affine()).map_rect(device_bounds)`; local-rect передаётся в `push_clip` (Rect/RoundedRect) и в `push_clip_path_bytes` (bounds для `clip_to`; path bytes и так local). Т.е. `clip_to(local)` проецирует local→device текущей матрицей (корректно под scroll), Skia клипует local-rect под матрицей.
- **`no-inline-clip.flag`** — контроль/обход: пропустить inline-клипы в `replay_records` (и их pop).

## Результаты
| устройство / флаги | файл | итог |
|---|---|---|
| **Tecno** `inline-clip-local` | `tecno3-cliplocal.mp4`, `tecno3-cliplocal-frames.png` | **ЧИСТО**: кадры 3–18 — текст читаемый, без полос/блоков (mean 207→233, dark 0.04; как `no-clip`). Клипы при этом работают (не отключены) → **фикс подтверждён для Tecno/G57 oldpath** |
| **Moto** `inline-clip-local` (rv2 on → hybrid+oldpath) | `moto-inline-clip-local.mp4`, `-frames.png` | **порча осталась** (spike dark_frac 0.20 на кадре 12) |
| **Moto** `inline-clip-local` + `renderer-v2-off.flag` (rv2off подтверждён: `renderer_v2=off explicit_off=true explicit_on=false mali_g57=false`, `gpu-renderer.txt=Mali-G76 MC4`) | `moto-inline-clip-local-renderer-v2-off.mp4`, `-frames.png` | **порча осталась** (spikes 0.18/0.23/0.22 на кадрах 9–11; полосы/блоки поверх текста как в контроле) |

## Вывод
- **Tecno/G57 (old-replay):** причина = inline-clip device/local (q4-jit §14) → `inline-clip-local` **лечит** (без отключения клипов; `no-clip` тоже лечил).
- **Moto/G76:** `no-clip` НЕ лечил (см. DIAG-NOCLIP-BBOX-RESULT), и `inline-clip-local` НЕ лечит ни hybrid (rv2 on), ни oldpath (rv2off) → **на Moto другой/дополнительный механизм**, не (только) inline-clips. Что ещё отличается на Moto: Mali-G76/Adreno-путь, 120 Гц, 1080×2460; возможно — тайлы/`tile-*`-инфраструктура (rv2off-кадры), `STORE-SHIFT`, scaled-store (RASTER-AUTO), либо отдельный клип/матрица-баг в SkiaPainter (не push_clip*).
- **candidate-6:** Tecno-only фикс `inline-clip-local` валиден для G57; на Moto он ничего не меняет (порча остаётся) — выпускать как «фикс для Moto» нельзя. Для Moto нужно продолжать (кандидаты: `mapped.matrix`/`base_matrix`, `set_matrix`/temp-surface/blit под matrix, tile-store path при rv2off, 120 Гц/present; гипотеза q4-jit «double-scroll у glyph-квадов» — `glyph-quad-nomatrix` тест не успел).
- **Tecno-итог:** `inline-clip-local` можно брать как фикс для Tecno/G57 (проверено: oldpath clean).

## Состояние
- **Tecno**: candidate-5 vc52, только `gpu-compositor-active.flag`, unlocked, лаунчер (KEYCODE_HOME), stayon=7/timeout=1800000/rotation=1 — не трогал.
- **Moto**: candidate-5 vc52, только `gpu-compositor-active.flag`, stayon off, timeout 60000, accel 1/user 0, uimode yes, tenlux; после рестора заблокирована по timeout 60 с (разбудил).
- `lb-msaa` — `feat/057-candidate` clean; ветка `feat/058-tiled-scratch-h1` @`252614bdd31` (не мержена). Tecno-прогон: `tecno3-cliplocal.*`; Moto: `moto-inline-clip-local*`.
