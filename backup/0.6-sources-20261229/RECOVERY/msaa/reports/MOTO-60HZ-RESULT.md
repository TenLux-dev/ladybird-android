# MOTO-60HZ-RESULT — Moto: при 60 Гц чисто даже БЕЗ clip-фикса (120 Гц → порча); rv2off+no-clip на Moto = порча осталась → на Moto баг не в клипах, а в 120 Гц/тайминге

**Дата:** 28.12.2026, 07:17–07:22 VLAT · Moto G60s. wiki `/wiki/Main_Page`, 6 быстрых fling'ов, запись нативно.

## Факты
1. **Moto `renderer-v2-off.flag` + `no-clip.flag`** (APK `Limes-058-diag.apk`, rv2off подтверждён: `rv2-gate.txt`: `renderer_v2=off explicit_off=true explicit_on=false mali_g57=false`): `moto-noclip-rv2off.mp4` → **порча осталась** (spikes dark_frac 0.22/0.25 на кадрах 10–11). Т.е. на Moto oldpath-путь не лечится ни `no-clip`, ни `inline-clip-local` (см. INLINE-CLIP-LOCAL-RESULT) → **на Moto дело не в inline-клипах**.
2. **Moto на 60 Гц** (`settings put system peak_refresh_rate 60; min_refresh_rate 60`; после теста восстановлено 120/120):
   - `inline-clip-local.flag` (`Limes-058-cliplocal.apk`, rv2 on): `moto-cliplocal-60hz.mp4` → **ЧИСТО** (кадры 3–18, текст читаемый, без полос/блоков; mean 207→228; `moto-cliplocal-60hz-frames.png`).
   - **контроль без clip-фикса** (тот же APK, только `gpu-compositor-active.flag`; rv2 on): `moto-60hz-ctrl.mp4` → **тоже ЧИСТО** (кадры 3–18; `moto-60hz-ctrl-frames.png`).
   → **при 60 Гц Moto чист даже без фикса; при 120 Гц — порча (с фиксом и без, rv2on и rv2off).** ⇒ На Moto причина = **120 Гц / тайминг-гонка** (кадр/буфер/GPU-очередь не успевает на 120 Гц; 60 Гц — успевает), а не геометрия/клипы/шрифты.
3. Tecno (60 Гц): baseline candidate-5 бьётся, `inline-clip-local` лечит → у Tecno отдельный баг (inline-clip device/local). Т.е. **две независимые причины**: Tecno/G57 — inline-clips (фикс есть); Moto — 120 Гц-тайминг (фикса нет; обход — 60 Гц/тайминг).
4. DPR/refresh: Moto — `Physical density: 400`, size 1080×2460, peak/min refresh 120 (до теста 120/120). Tecno — 1080×2436, 60 Гц (по прошлым данным). (wm density Tecno в этот заход не снимал.)

## Что не успел
- `glyph-quad-nomatrix.flag`: патч готов и закоммичен в ветке (`/root/lb-cand4`, коммит **`d4d3a0030f0`**), но **APK не собран** — `lb-msaa` занят сборкой candidate-6 (q4-jit), мой checkout отменился. На Moto при 120 Гц это уже неактуально как «hybrid double-scroll»: при 60 Гц всё чисто и с hybrid (rv2 on), т.е. hybrid-геометрия верна — порча 120 Гц-зависима. Тест `glyph-quad-nomatrix` можно не делать.
- `inline-clip-local + gpu-sync` на Moto (идея q4-jit: sync-гонка) — не успел; но 60 Гц-результат уже указывает на тайминг (sync/очередь/частота). Стоит проверить `gpu-sync` + 120 Гц: если чисто → подтверждение «sync», фикс = ждать GPU/очередь (или images/режим).
- `raster-scale-off` + cliplocal на Moto — не успел.

## Состояние
- Moto: candidate-5 vc52, только `gpu-compositor-active.flag`, unlocked, stayon off, timeout 60000, accel 1/user 0, refresh 120/120 (восстановлено), uimode yes, Settings.json исходный, tenlux.
- Tecno: candidate-5 vc52, только `gpu-compositor-active.flag`, unlocked, лаунчер, stayon=7/timeout=1800000/rotation=1 — не трогал (с прошлого restore).
- `lb-msaa` — у q4-jit (сборка candidate-6); я его не трогал. Ветка `feat/058-tiled-scratch-h1` @`d4d3a0030f0` (не мержена).
