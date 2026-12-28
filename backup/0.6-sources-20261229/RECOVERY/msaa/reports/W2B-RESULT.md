# W2B-RESULT — Kotlin fling decay: wall-time константа 120 вместо displayRefreshRate (+ diag QUADPLAN-EXIT / RT-DIAG) — тест-сборка candidate10, проверка Moto/Tecno; landscape-hybrid: причина `no-plan` (порог rejected=24), не raster_transform

**Дата:** 28.12.2026, 09:19–09:34 VLAT · ветка **`feat/058-w2b-fling`** (worktree `/root/lb-sb`) от `49005c8fa69`; **коммит `3f1bde8c9e6`** (первый `6205c715ef2` был с ошибкой компиляции helper'а → исправлен amend'ом; в сборку пошёл `3f1bde8c9e6`).
**APK:** `Limes-058-w2b-fling.apk` — 95 640 995 Б, sha256 `e4f1c57a98eb9385aebfa985a3fe793d1e3c1c62d7166599b048c3254cea5ac2`, **vc55 / 0.5.8-candidate10** (p415 `p415-build-w2b.sh`, `build-w2b.log`, 99 с incremental; полная — 288 с с ошибкой). 0.5.8 не выпускается.

## Что в коммите (3 файла, +43/−3)
1. **W2b (прод-фикс, 1 строка + комментарий) — `UI/Android/.../WebView.kt` `startFling`:**
   ```kotlin
   // было: val decay = Math.pow(0.975, dtSeconds * displayRefreshRate.toDouble()).toFloat()
   val decay = Math.pow(0.975, dtSeconds * 120.0).toFloat()
   ```
   Затухание по wall-time, не зависит от `displayRefreshRate` (на Tecno он скачет 60↔120: reported 120/факт 60 → 0.9506/кадр — флинг короче; reported 60/факт 120 → 0.9874/кадр — длиннее). На 120 Гц — как раньше (0.975/кадр); на 60 Гц — 0.975²/кадр (wall-time constant; флинг на 60 Гц длиннее по времени, чем в старой формуле — ок, как договорились).
2. **Diag (только для тест-сборки, всё под `diag_enabled()` = `gpu-diag.flag`):**
   - `presenting/layers.rs`: `QUADPLAN-EXIT: n=… reason=… scale=… tr=…` на каждом раннем выходе `draw_quad_plan` (renderer-off / no-plan / empty-plan / sort-by-depth / window-server / overlays / raster-transform), первые 120 + каждый 30-й.
   - `presenting/mod.rs` `update_composited_raster_transform`: `RT-DIAG: n=… scale=… tr=… region=… painted=… old_scale=… old_tr=…` (первые 20 + каждый 30-й вызов) — канал для 6A-кандидата.
   (Diag-строки можно выкинуть/оставить — на поведение не влияют.)

## Проверка устройств
- **Moto (120 Гц, candidate9→candidate10, gpu-diag):** wiki в этот момент не грузилась (сеть; пустой тёмный экран), поэтому мерил на **tenlux.tech**: одинаковый свайп `input swipe 540 1900 540 700 200`, ждём 4 с, финальный `SCROLL-SHIFT-RUST y_snap`:
  - old candidate9: **−3152.77 px**; new candidate10: **−3184.01 px** → разница **+31.2 px (~1.0%)** — в пределах разброса скорости свайпа (формула на 120 Гц идентична: dt·120 ≈ dt·120.00001). FATAL=0. ⇒ на 120 Гц поведение не изменилось.
  - `QUADPLAN-EXIT` (tenlux, портрет): 139× `no-plan`, `scale=1.0 tr=0.0`; `RT-DIAG`=0.
  - Landscape (user_rotation 1, WiFi фактически): `QUADPLAN-EXIT` 181× `no-plan`, все `scale=1.0 tr=0.0`; `QUADPLAN-AGG`: `hybrid=3 oldpath=1857`; `RT-DIAG`=0; FATAL=0; RASTER-AUTO scaled 0.75→full-res 1 как обычно.
- **Tecno (candidate9→candidate10, candidate10 ОСТАВЛЕН — не откатывали по слову владельца; Минимал-стиль не трогал):** wiki тоже не загрузилась (сеть) → tenlux.tech: fixed swipe → финальный `y_snap` **−2955.70 px**; FATAL=0; REFRESH-RATE как обычно 120→60 (покой); `RT-DIAG`=0; `QUADPLAN-EXIT`=0 (rv2off). ⇒ флинг работает, крашей нет.
  - ⚠️ **Ограничение:** строгое «до/после» по дистанции на Tecno не снял: wiki не загрузилась, а откатывать на old candidate9 (baseline −3106.28 px, wiki) владелец запретил. Косвенно: на момент флинга reported=120 → формула идентична старой; эффект W2b проявляется только в окне 60↔120 (тогда флинг станет длиннее/короче по новой формуле). Для точного замера нужно: загрузить wiki/tenlux на старом и новом (или сравнить с симуляцией decay).
- **6A 0-code (по этой же сборке):** `RT-DIAG`=0 и на Moto (tenlux, portrait+landscape), и на Tecno (tenlux) → `update_composited_raster_transform` не вызывается → **composited child contexts (`presents_to_client=false`) на tenlux нет** → 6A-кандидат №1 (`painted_frame` при translation-only) к tenlux-вобблингу не применим. Wiki проверить не удалось (не грузилась); по коду wiki (текст без canvas/WebGL) тоже вряд ли имеет child contexts — проверить при случае (1 diag-прогон).
- **Landscape hybrid — причина найдена:** `QUADPLAN-EXIT … reason=no-plan`, `scale=1.0 tr=0.0` ⇒ гейт `raster_scale/translation` (layers.rs:2718) **НЕ** причина в этом прогоне. `quad_plan_for_frame` = None, потому что в `prepare_frame` (presenting/mod.rs:1308–1316): `quad_plan_for(...).filter(|plan| plan.rejected.len() <= HYBRID_MAX_REJECTED_RUNS)`; **`HYBRID_MAX_REJECTED_RUNS = 24`** (mod.rs:417). Т.е. план отбрасывается по числу rejected-ранов (или `quad_plan_for` вернул None). На tenlux hybrid почти не живёт (hybrid=3/1860), на wiki (candidate9 T3) в портрете hybrid рос, а в landscape — замер. **Вывод:** «landscape fps» — не raster_scale, а rejected runs > 24 (в landscape layout другой → больше rejected). Фикс-кандидаты: (a) лог `rejected` при drop (ещё 1 сборка — подтвердить число), (b) поднять порог/адаптивно принимать hybrid при rejected>24 в landscape (осторожно: комментарий в коде — при 70–90 rejected habr давал 8–11 fps), (c) уменьшить rejected-раны в landscape (что именно rejected — `QUADPLAN-HYBRID reasons={…}` в старом diag wiki-портрета: см. `t3-diag*.txt`).

## Состояние
- **Tecno:** candidate10 (0.5.8-candidate10) — НЕ откатывал; флаги только `gpu-compositor-active.flag`; Минимал-стиль / stayon=7 / timeout=1800000 не трогал; unlocked, accel=1/user=0, tenlux, портрет.
- **Moto:** candidate9 vc55 (Limes-058-scrollbar-minimal.apk) — возвращена; только `gpu-compositor-active.flag`, stayon off/timeout 60000, accel=1/user=0, tenlux, unlocked; `gpu-diag` снят.
- **lb-msaa:** `feat/057-candidate` clean (`6a17a57d1ab`), свободен — передан q4-jit под B3.1.
- Ветка `feat/058-w2b-fling` @`3f1bde8c9e6` (не мержена; от `49005c8fa69`).
- Файлы: `w2b-old-moto-diag.txt`, `w2b-new-moto-diag.txt`, `w2b-new-moto-tenlux-diag.txt`, `w2b-old-moto-tenlux-diag.txt`, `w2b-new-moto-land-diag.txt`, `w2b-old-tecno-diag.txt`, `w2b-new-tecno-tenlux-diag.txt`, логи `w2b-new-*.txt`.
