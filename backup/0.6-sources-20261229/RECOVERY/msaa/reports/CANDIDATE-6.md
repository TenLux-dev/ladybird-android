# CANDIDATE-6 — 0.5.8-candidate-6 (versionCode 53): candidate-5 + фикс inline-клипов (Tecno/G57 old-replay)

**Дата:** 28.12.2026, 07:25 VLAT · **Статус:** собран, проверка на устройствах — msaa (Tecno/Moto) сразу после сборки; **0.5.8 не публикуем без слова владельца.**

## 1. Что вошло

| | |
|---|---|
| **APK** | `Limes-058-candidate-6.apk` — 95 635 051 Б |
| **sha256** | `998bf24892e77abd083a13c7bb97e38e2339d7d17b8bb13ca19e75bbe5728f78` |
| **versionName / versionCode** | `0.5.8-candidate` / **53** (cand5 был 52) |
| **Коммит** | **`015624cbd6c`** — ветка `feat/058-candidate-6`, worktree `/root/lb-cand6` (от `cc9df74033e` = candidate-5) |
| **Сборка** | `build-cand058-6.log` — `gradle rc=0 elapsed=331s`, `BUILD=OK`, 07:24:28; lb-msaa после сборки снова clean (`feat/057-candidate` @ `6a17a57d1ab`) |

**Состав = candidate-5 (`cc9df74033e`) + один фикс + vc53:**
- candidate-5 = candidate-4 без shift-default-ON на G57: **shift-opt снова opt-in** (`scroll-shift.flag`; `scroll-shift-off.flag`/legacy off работают; `STORE-SHIFT: disabled (opt-in only…)` по умолчанию), **rv2off-гейт на Mali-G57** (Tecno default rv2off), **scrollbar-1b groove** (Classic-стиль с канавкой, без шевронов; System/Classic+always-show), **dirty-quad opt-in** (`dirty-quad.flag`), **multi-rect**, **dirty-quad diff** (b7-базa не входит), **vc52**.
- **Фикс candidate-6 (inline-clip-local, без флага):** `Libraries/LibCompositing/Rust/src/display_list/replay.rs`, `replay_records`: записанные inline-clip bounds (`clip.clip_rect_or_path_device_bounds` — в device-пикселях) перед передачей в `ReplayCanvas::push_clip` / `push_clip_path_bytes` переводятся в координаты текущей canvas-матрицы: `local = inverse(canvas.matrix().extract_2d_affine()).map_rect(device_bounds)` (NaN/необратимая матрица → как раньше). Для Path — в `clip_to` идёт local-bbox, painter клипует по path bytes (они и так в local-координатах).
- **Никаких экспериментальных флагов** (`tile-*`, `glyph-*`, `nocc-*`, `no-clip`, `inline-clip-local` и т.п.) в candidate-6 нет — только постоянный фикс.

## 2. Причина (root cause) и подтверждение

**Баг (old-replay, §14–15 `CANDIDATE-5-AND-TILED-BUG.md`):** inline-клипы записаны в **device-пикселях**, а `ReplayCanvas::push_clip` + `SkiaPainter::push_clip` трактовали тот же rect как **local** под текущей матрицей (со scroll-трансляцией). При скролле клип уезжал на дельту скролла → текст/контент в клипнутых контейнерах резался не там (столбцы/фрагменты глифов, «повторные строки», белые пропуски, серые блоки). При offset=0 (первый экран) совпадало → статика чистая; pure quad-plan страницы без таких клипов/квадов (tenlux) чисты; на Tecno (G57) rv2off = old-replay.

**Доказательства:**
- `no-clip.flag` (SkiaPainter push_clip* = просто save без клипа): **Tecno — кадры 3–18 ЧИСТЫЕ** (`tecno2-no-clip.*`), baseline candidate-5 бьётся. `DIAG-NOCLIP-BBOX-RESULT.md`.
- `inline-clip-local.flag` (ровно фикс): **Tecno (G57, rv2off) — кадры 3–18 ЧИСТЫЕ, клипы активны** (`tecno3-cliplocal.*`, mean 207→233, dark 0.04). `INLINE-CLIP-LOCAL-RESULT.md`, коммит `252614bdd31`.
- `glyph-bbox-fill` (Tecno): бары на местах строк, едут со страницей (геометрия ок).
- Исключено по пути (все — отрицательно): H1 scratch (cached/unique/flush/direct), H2 spare-пул, H3a/H3b flush, H4 record_spans, H6/keying (redraw-all, presentable), H7 RASTER-AUTO/scaled-store, H5 damage/straight, tile-straight-all (без тайлов), batched cached-content blits, cached glyph-run key/образ, glyph-direct, glyph-replay, text_blob-кэш (noblob), LCD-текст (nolcd), glyph-атлас (glyph-as-paths), present FIFO/gpu-sync (на Tecno), scroll-offset в payload (offsets идут матрицей).

## 3. Вторая, независимая причина: Moto на 120 Гц (known issue, НЕ входит в candidate-6)

- **Moto G60s (Mali-G76, Android 12, DPR 2.0, 1080×2285, 120 Гц, presentMode FIFO):** на **60 Гц** wiki fast scroll — **ЧИСТО даже БЕЗ clip-фикса** (`moto-60hz-ctrl.mp4`, `moto-cliplocal-60hz.mp4`); на **120 Гц** — порча и **rv2on (hybrid)**, и **rv2off (oldpath)**, и с inline-clip-local, и без (`MOTO-60HZ-RESULT.md`); `no-clip` на Moto rv2off не лечит; `inline-clip-local + gpu-sync.flag` на 120 Гц — порча осталась; `raster-scale-off`+cliplocal — прогон невалиден (mean 28). → **Moto = 120 Гц-гонка/тайминг** (кадр/буфер/GPU-очередь; 60 Гц успевает), не клипы. При 60 Гц hybrid чист → «double-scroll glyph-квадов» не нужна.
- **Обход:** на Moto выставить 60 Гц (`settings put system peak_refresh_rate 60` / `min_refresh_rate 60`; после тестов вернуть 120/120). Владельцу Moto не критично (тестовый телефон), но для релиза это known issue.
- **Осталось:** root cause 120 Гц-гонки (present/acquire/буфер/GPU-очередь на G76/FIFO; проверить images/режим/`gpu-sync`-эквивалент, `raster-scale-off` на 60/120, 120 Гц на G57), **landscape-баг** (Tecno: замороженный/чёрный кадр при повороте до возврата в портрет; 2B/4B: swapchain не пересоздаётся при повороте — отдельный заход), 120 Гц на G76.

## 4. Проверка candidate-6 (заполняется по результатам msaa)

- **Tecno KL7 (G57, rv2off default, 60 Гц) — ПРОВЕРЕНО (msaa, `CANDIDATE-6-VERIFY.md`):** `install -r` → vc53/0.5.8-candidate; флаги только `gpu-compositor-active.flag`; первый запуск «СТРАНИЦА НЕ ОТВЕЧАЕТ» (сеть), retry → mean 209; **`tecno-cand6.mp4`: кадры 3–18 ЧИСТЫЕ** (текст без полос/блоков; mean 233, dark 0.04), клипы активны; `FATAL EXCEPTION`=0. Оставлено владельцу: **candidate-6**, только gpu-compositor-active, unlocked, приложение на wiki; stayon=7/timeout=1800000/rotation=1 не трогали.
- **Moto (G76):** **cand6 установлен** (vc53, только gpu-compositor-active, refresh 120/120, stayon off/timeout 60000, accel 1, uimode yes, HOME, unlocked). **Прогоны @120/@60 НЕ удались из-за сети Moto** («СТРАНИЦА НЕ ОТВЕЧАЕТ»/тёмный экран mean 28→13 на wiki и даже example.com, mean 34; ping en.wikipedia.org/8.8.8.8 OK, Wi-Fi connected) → перепроверить Moto при живой сети. Ранее на `cliplocal`-APK (тот же код фикса): Moto @120 — порча (known), @60 — ЧИСТО даже без фикса (`MOTO-60HZ-RESULT.md`). A/B @120 (до cand6): `inline-clip-local+gpu-sync.flag` → порча осталась; `raster-scale-off+cliplocal` — невалиден (сеть).
- Ожидание по перфу: фикс — только математика клипа (inverse матрицы на inline-clip), перф-нейтрально; rv2off G57 ≈ 9.56 мс / 58 fps (окно 03:40, cand3-конфиг без shift).
- Предыдущие замеры q4-qa (cand4): x500 median 102.6 (n=9), scroll 9/9 good (8.34–8.42) — в пределах ночного разброса.

## 5. Состояние устройств и откаты

- **Tecno KL7** (телефон владельца): **на candidate-6** (поставлен msaa 07:26, проверен: clean, 0 крашей); флаги чистые (только `gpu-compositor-active.flag`), stayon=7/timeout=1800000, DNS off/one.one.one.one (не менять). Откат owner-0.5.7: **`Limes-057-vc53-i32-q1-vc51.apk`** (`caa7f73b254a43805b67e19a213601805d09f5727a3de3dac2684f5b29f841bc`, vc51; `install -r`; проверен 04:44:32 OWNER-STATE OK). Owner-vc50: `Limes-057-vc53-i32-q1-vc50.apk` (`4439890f…`).
- **Moto ZY22DZVLMC** (тестовый): **на candidate-6** (установлен msaa); флаги чистые, refresh 120/120, stayon off, timeout 60000; сеть Moto на момент проверки не возила (wiki/example не грузились) — перепроверка @120/@60 отложена.
- **0.5.8 не публикуем** без слова владельца. Решение: выпускать ли 0.5.8 = candidate-6 (Tecno/G57 oldpath-фикс; Moto 120 Гц known issue; landscape отдельно) — за владельцем.

## 6. Артефакты

- APK/лог: `Limes-058-candidate-6.apk`, `build-cand058-6.log`; предыдущие: `Limes-058-candidate-5.apk` (`b8362537…`), `-candidate-4.apk` (`87c5899d…`), `Limes-057-vc53-i32-q1-vc51.apk`.
- Отчёты: `CANDIDATE-5-AND-TILED-BUG.md` (полная история, §1–16), `RV2OFF-FASTSCROLL-MATRIX.md`, `TILED-SCRATCH-FIX.md`, `TILED-H234-RESULT.md`, `H6KEY-RESULT.md`, `H5-STRAIGHT-RESULT.md`, `NOCC-ISO-PRESENT-RESULT.md`, `GLYPH-DIRECT-RESULT.md`, `GLYPH-REPLAY-RESULT.md`, `NOBLOB-NOLCD-RESULT.md`, `GLYPH-PATHS-RESULT.md`, `DIAG-NOCLIP-BBOX-RESULT.md`, `INLINE-CLIP-LOCAL-RESULT.md`, `MOTO-60HZ-RESULT.md`, `GCH4-RENDER-REVIEW-4B-cloud.md`, `-4C-aistudio.md`, `-5B-cloud.md`.
- Код фикса: `/root/lb-cand6` (`015624cbd6c`) — `Libraries/LibCompositing/Rust/src/display_list/replay.rs`; скрипт `cand058/apply_c6.py`.
