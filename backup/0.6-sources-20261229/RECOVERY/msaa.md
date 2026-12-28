# RECOVERY / msaa — правки webgpu-msaa-dev за 0.5.5–0.6 (инвентаризация после гибели `/root`, 29.12.2026)

**Кто:** webgpu-msaa-dev. **Источник:** только `E:\Workspace\_work\release-032\release-058\` (+ копии в `RECOVERY\msaa\`); в WSL `/root` не заходила. **Время:** ~04:17–04:35 VLAT.
**Где что:** `RECOVERY\msaa\q2\`, `startpage\`, `egg\`, `moto120\`, `earlier\`, `reports\` (206 отчётов, копия всех `*.md` из release-058). Оригиналы не удалялись — всё это лежит и в `release-058\` (копии = страховка).
**Важно про скрипты:** каждый — python-скрипт, который правит файлы в `/root/lb-sb/...` (абсолютные пути; E:-копии пишутся в `/mnt/e/...`). Для повтора — перенаправить `ROOT` на восстановленное дерево. Часть скриптов — `assert`-замены по точному тексту → применять на ту базу, что указана (иначе assert). Скрипты дают **полный текст вставок/замен**, т.е. по ним правка воспроизводима на подходящей базе.

## 1. Мои темы: ветка / коммит / APK / файлы / отчёт / скрипты

### 1.1 Q2 S1 frameless (task-249, 0.5.9) — `q2\`
- **Ветка:** `feat/059-q2-frameless` от `88d40078ff45` (0.5.9), **коммит `a31cf434b276`**. **APK:** `Limes-059-q2-frameless.apk` (95 661 003 Б). **Отчёт:** `059-Q2-S1-RESULT.md` (+ `GEMINI-Q2-REVIEW-VERIFICATION.md`, `GEMINI-Q2-REVIEW-PACK.md`).
- **Что:** в `Libraries/LibJS/Rust/src/runtime/abstract_operations.rs` — быстрый компаратор для `Array.prototype.sort`/`%TypedArray%.prototype.sort` (`SortComparator`/`DirectComparator`: кадр аллоцируется один раз на сортировку, без per-call downcast/closure), за флагом **`q2-frameless.flag`** (default OFF). Правка в **одном файле** `abstract_operations.rs` (+ флаг-гейт/маркер).
- **Скрипты:** `q2_frameless_patch.py` (8 802 Б — основной, вставляет `SortComparator`/флаг), `q2_build_prep.py` (debuggable/profileable + test versionName + маркер активности флага). **`q2-s1-context.txt`** — выдержки базового файла до правки. **`q2-s1.diff`** — ⚠️ **это diff только hardening-коммита `75eb82d11c50` (181 строка, 1 файл `abstract_operations.rs`), НЕ всего S1**; полный S1 = `q2_frameless_patch.py` на базе `88d40078ff45`.
- QA/стенды: `q2_fps.ps1`, `q2_ab_run.ps1`, `q2_page_run.ps1`, `q2s0_server.py` (8139), `q2s0_analyze.py`, `t60_fps.py`.

### 1.2 Q2 S1 hardening (task-264, 0.5.10-ветка) — `q2\`
- **Ветка:** `feat/059-q2-frameless-hardening` от `a31cf434b276`, **коммит `75eb82d11c50`** (не мержена, в 0.5.10 не входила). **APK:** `Limes-059-q2-hard.apk` (95 654 003 Б, sha `f80df9c8…4afd`). **Отчёт:** `059-Q2-S1-REVIEW-FOLLOWUP.md` (в `q2\` и `reports\`).
- **Что (по Gemini-ревью):** `frame_end` + `debug_assert` в `Drop`, `frame_id=0`, никакого file I/O (флаг через property), фиксы `q2-discard` (`q2-discard-hook`), флаг `q2-frameless` по умолчанию OFF. Всё в `abstract_operations.rs`.
- **Скрипты:** `q2_harden_patch.py` (6 741 Б — основной), `q2_flag_patch.py` (1 257 Б — флаг через `__system_property_get`), `q2_discard_hook_patch.py` (2 497 Б — discard-hook). **`q2-s1.diff`** = итоговый diff hardening-коммита. Тесты: `q2h-test262-perfile-*.json` (5 файлов, full Test262 0-diff: frameless/discard/nonjit) — лежат в release-058 (не копировала, 23 МБ); `q2_stress_run.ps1`.
- ⚠️ База `a31cf434b276` содержит S1 из 1.1 → при повторе: `88d40078ff45` → `q2_frameless_patch.py` (+`q2_build_prep.py`) → `q2_harden_patch.py`/`q2_flag_patch.py`/`q2_discard_hook_patch.py`.

### 1.3 Стартовая Limes MVP-1 (task-259, 0.6) — `startpage\`
- **Ветка:** `feat/059-startpage-mvp` от `ddf598ef20b6` (0.5.10), **коммит `7133376aeb0e`** (APK собран из `2736f27896a1`; после — только фикс хелпера unit-теста). **APK:** `Limes-060-startpage-mvp1.apk` — 95 794 689 Б, sha256 `638b0baa…436d`. **Отчёт:** `060-STARTPAGE-MVP1.md`.
- **Файлы-исходники (финальные, целиком):** `060-StartPageView.kt` (52 847 Б, 1220 строк; маркеры `boundPage`, `start_layout: saved`, `resetToCenter`, `setBottomInset`, `setPrivate`, `exitEditModeIfNeeded`, `searchFieldForEgg` ✓), `060-StartLayout.kt`, `060-FaviconCache.kt`, `060-StartLayoutTest.kt`, `060-start_page.xml`, `060-start_search_field.xml`. Новые: StartLayout/FaviconCache/StartLayoutTest/start_search_field.xml; изменённые: StartPageView.kt, start_page.xml, strings.xml×2 (+36 `start_*`), build.gradle.kts (+viewpager2 1.1.0, recyclerview 1.3.2), LadybirdActivity.kt (+12).
- **Скрипты:** `060_apply.py` (копирует файлы в repo + deps + 4 правки Activity: setPrivate, cancelEditMode, onPause, handleBack шаг 0), `060_patch2.py` (**StartPageView-часть уже в `060-StartPageView.kt`; при повторе нужна ТОЛЬКО Activity-часть** — `resetToCenter()` + `setBottomInset(bottomBar.height)`), `060_startpage_strings.py` (36 строк ×2), `060_unittest.sh`.
- **Как повторить:** база `ddf598ef20b6` → `060_apply.py` → Activity-кусок `060_patch2.py` → `060_startpage_strings.py` → unit-test `StartLayoutTest` (11/11). Тест-стенд: `sp_ui.py`, `sp_dump.py`, `sp_run1/2/3.py`; APK-логи `sp-*` — в release-058.

### 1.4 Пасхалка №1 (task-257, 0.5.10) — `egg\`
- **Ветка:** `feat/059-placeholder-easter` @`90b4d232499c`; **APK:** `Limes-059-easter.apk` (sha `e9845150…9c84`). **Отчёт:** `059-PLACEHOLDER-EGG.md`, `EGG-POOL-MERGED.md`.
- **Файлы/скрипты:** `PlaceholderEgg.kt` (4 504 Б, целиком), `egg_patch.py` (9 646 Б — вставка в `LadybirdActivity.kt`/`WebView.kt`/строки: start()/cancel/initPlaceholderEgg, сценка в hint поля поиска; `versionCode=58` → «Помогите, я запер…»), `egg_pool_patch.py` (2 407 Б — string-array v1-фраз RU/EN), `egg_ui_dump.py`. Правки — Kotlin UI/строки; движок не трогала.

### 1.5 Moto 120 (сегодня; без task-id) — `moto120\`
- **Ветка:** `feat/060-moto120` от `ddf598ef20b6` (0.5.10), **коммит `4fc03633f5da`** (НЕ мержить как фикс — фикса нет). **APK:** `Limes-060-moto120.apk` — 95 680 431 Б, sha256 `fd042d24…be19`, `0.5.10-m120` vc58. **Отчёт:** `060-MOTO120-FIX.md` (+ `060-MOTO120-FOLLOWUP.md` — q4-qa).
- **Файлы:** `060_moto120_patch.py` (9 183 Б; **в E:-копии поправлен `MonotonicTime::nanoseconds()/1000`** — тот фикс, что в коммите): `Services/Compositor/SkiaPainter.cpp` — P-A (`flush_batched_blits()` в `fill_path`/`stroke_path`/`draw_composited_context`) за `moto120-test.flag` + счётчики `MOTO120-BLITS` (queued/flushed/dropped/flush_calls, каждые 60 paintings, `gpu-diag.flag`); `Services/Compositor/AndroidHardwareBufferSurface.cpp` — `SWAPCHAIN-DIAG(acquire)` (wait p50/p95/max, images, reuseDist, reuseGap, каждые 120 acquire), warn на `vkCreateSemaphore != VK_SUCCESS`.
- **Стенд:** `m120_frames.py`, `m120_wiki_server.js` (8137), `p430-build-moto120.sh`; прогоны `release-058/dirty-moto-regress/moto120/m120-sp*`.

## 2. Что я делала раньше (0.5.5–0.5.9): мои темы и скрипты — `earlier\` + отчёты в `reports\`
Точно мои (в заголовках отчётов «Исполнитель: webgpu-msaa-dev» либо мои ветки/APK):
| тема | ветка / коммит | отчёт | скрипты (в `earlier\`) |
|---|---|---|---|
| **5b-3 scroll physics 0.5.7** (1a/1b: каденция, carry, quad+carry, cadence-adapt) | `feat/vc53-scroll-physics` → `d13635b10a1`; `feat/vc53-scroll-1b` @`c6519e25ff4` | `5B3-SCROLL-PLAN/RESULT.md`, `5B3-SCROLL-1B-PLAN/RESULT.md`, `QA-5B3-SCROLL-QA.md` | `scroll_phys_stage1.py`, `scroll_stage1a.py`, `scroll_1b_patch.py`, `scroll_1b_defaults_patch.py`, `scroll_1b_cadence.py`, `scroll_final_default.py`, `scroll_run.py` |
| **Scrollbar 1b** (chevron → groove «Минимал»; в `SkiaPainter.cpp` `paint_scrollbar`) | `feat/scrollbar-1b-chevron` @`a9960e3102f`; `feat/scrollbar-1b-groove` @`86f12bd536b` | `SCROLLBAR-1B-CHEVRON.md`, `SCROLLBAR-1B-GROOVE.md` | `scrollbar_chevron_patch.py`, `scrollbar_groove_patch.py` |
| **Минимал-стиль скроллбара 0.5.8** (21 файл, +178/−8) | `feat/058-scrollbar-minimal` @`49005c8fa69` (от `1c33ffd58a7`) | `SCROLLBAR-MINIMAL-RESULT.md` | `minimal_scrollbar_patch.py`, `minimal_sb_analyze.py` |
| **Landscape fix** (auto-FIFO в landscape + recreate при mismatch/SUBOPTIMAL; `AndroidHardwareBufferSurface.cpp`) | 0.5.8/0.5.8.1 (ветка `feat/058-...` — см. отчёт) | `LANDSCAPE-FIX-RESULT.md` | `landscape_patch.py`, `landscape_fifo_patch.py` |
| **ASurface-120** (0-code-гейт + v2-прототип обхода Vulkan present на Tecno) | `feat/asurface-vc53` | `ASURFACE-120-RESULT.md`, `059-ASURFACE-SPIKE.md` | `asurface_v2_patch.py`, `asurface_v2e_patch.py`, `asurface_v2f_patch.py`, `asurface_v3_patch.py`, `asurface_v3g_patch.py` |
| **E-hybrid / hybrid-bench** (бенч hybrid-пути, upload-стенд) | `feat/hybrid-bench` @`6207bbfb712` / `51c2a61a765` | `EHYBRID-RESULT.md`, `EHYBRID-UPLOAD-RESULT.md` | `ehybrid_convert.py`, `hybrid_bench_patch.py`, `upload_bench_patch.py` |
| **Tecno 120: cadence-диагностика** (0-code: present-сетка 60/120, atrace, PFRAME) | — (0-code) | `TECNO-120-DIAG.md`, `120HZ-SMOOTHNESS-PLAN.md` | `bimodal_diag.py` (5b-3 bimodality) |
| **PA flush holes / P-B warns** 0.5.9 (3 flush + semaphore/SUBOPTIMAL warns + evict-miss diag) | `feat/059-pa-flush-holes` @`f493aacf2c5` (от `3d93b1bb434`) | `PA-FLUSH-HOLES-RESULT.md` | `pa_flush_holes_patch.py` (5 462 Б; файлы `SkiaPainter.cpp` +39/−1, `AndroidHardwareBufferSurface.cpp` +6/−1) |
| **Tiled/dirty/scroll-shift диагностика** (ночные прогоны: Moto rv2off, scroll-shift flag=800, hybrid-h1) | см. отчёты | `NIGHT-MOTO-SHIFT-RV2OFF.md`, `H1-HYBRID-RESULT.md`, `CANDIDATE-5-AND-TILED-BUG.md` | (0-code в основном; скрипты — в общем пуле, см. §3) |

**Чего у меня НЕ было / не моё (чтобы не искали «моего»):** W4 scrollbar-wait-content и FF-флик (5b-3 carry/decay/quad) — q4-jit (`059-W4-SCROLLBAR-FIX.md`, `059-FF-FLING.md`, `RELEASE-060-W4.md`, `RELEASE-0510-RC.md`); Q1 band-clip (`E2-BANDCLIP-RESULT.md`), tiled/dirty/scroll-shift/H1–H6 (`h1_tiles_patch.py`, `h234_patch.py`, `h5_patch.py`, `h6key_patch*.py`, `inline_clip_patch.py`, `batchfix_patch.py`, `glyph_*`, `nocc_*`), bar idle autohide, W2b, Q2-merge (`feat/060-q2-merge` @`141563ff1643`), «Пускач»/радио, bundle — это q4-jit/q4-qa (в `earlier\` эти скрипты тоже есть — из общего пула E:, но авторство по отчётам не моё). **Точный список моих engine-правок по файлам:**
- `Libraries/LibJS/Rust/src/runtime/abstract_operations.rs` — Q2 S1 frameless + hardening + discard/flag (+ весь Q2 связанный код).
- `Services/Compositor/SkiaPainter.cpp` — P-A flush holes (0.5.9), P-A/counters Moto120 (0.6), scrollbar (classic/chevron/groove) в `paint_scrollbar`.
- `Services/Compositor/AndroidHardwareBufferSurface.cpp` — landscape auto-FIFO/recreate, PA P-B warns, Moto120 acquire-диагностика.
- `Services/Compositor/AndroidHardwareBufferSurface.{h,cpp}`/`WebView.kt`/`LadybirdActivity.kt`/`placeholder` — egg, startpage, asurface (v2/v3 — `Services/Compositor`, `UI/Android/src/main/cpp`?), hybrid-bench (см. скрипты).

## 3. Общий пул скриптов на E: (в `earlier\`, 52 файла; авторство уточнять по `reports\`)
`h1_tiles_patch.py`, `h234_patch.py`, `h5_patch.py`, `h6key_patch.py`, `h6key_patch2.py`, `inline_clip_patch.py`, `batchfix_patch.py`, `glyph_direct_patch.py`, `glyph_paths_patch.py`, `glyph_replay_patch.py`, `nocc_patch.py`, `nocc_iso_patch.py`, `nocc_iso_fix.py`, `bar_idle_autohide_patch.py`, `bar_idle_autohide_patch2.py`, `w2b_hybriddiag_patch.py`, `m3_warmup_patch.py`, `m3_analyze.py`, `m3_summary.py`, `diag_patch.py`, `presoff_probe.py`, `h1_analyze.py`, `groove_analyze*.py`, `groove_collage.py`, `q4_ab_1b.py`, `t60_fps.py`, `ui_parse.py`, `prep_moto_shift.py`, `upload_bench_patch.py`, `hybrid_bench_patch.py`, `ehybrid_convert.py`, `asurface_*`, `scroll*`, `scrollbar*`, `minimal_*`, `landscape_*`. Это всё E:-копии; **оригиналы — в `release-058\*.py`**.

## 4. Чего на E: НЕТ (пробелы — важно для восстановления)
- **Полных git-диффов** моих фич нет (git-объекты были только в `/root/lb020-gpu/.git`): есть финальные файлы (стартовая, egg, moto120-патч) или скрипты-патчи (Q2, scrollbar, landscape, asurface, hybrid, PA), но не `git diff` против базы. Для стартовой/egg/moto120 нужна база `ddf598ef20b6` (0.5.10); Q2 — `88d40078ff45` (0.5.9); scroll-physics — `feat/vc53-i32-q1` @`737ae94214e`; scrollbar-minimal — `1c33ffd58a7`; PA-flush — `3d93b1bb434`.
- **Q2 S1 frameless полный diff** отсутствует: `q2-s1.diff` = только hardening (1 файл, 181 строка). Полный S1 воспроизводится `q2_frameless_patch.py` (проверить, что он покрывает всё: `SortComparator`+`DirectComparator`+флаг) на базе `88d40078ff45`.
- **W4 / FF-флик / Q1 band-clip / Q2-merge / «Пускач» / радио / bundle / scroll-shift+tiled+dirty** — кода на E: нет (только отчёты и APK; ветки жили в /root). Т.е. вне моего блока восстановимость хуже.
- **Тулчейны/`Build`/`/root/tmp`/`libjs-test262`** — см. `INCIDENT-ROOT-LOSS-2026-12-29.md`; `/tmp` я не проверяла (не запускала WSL).
- `_sp_StartPageView.kt.txt` в release-058 — ранний черновик 00:48 (не нужен, финал = `060-StartPageView.kt`).

## 5. Быстрый replay-чеклист
1. Восстановить базу `ddf598ef20b6` (0.5.10) и тулчейн.
2. `060_apply.py` → Activity-кусок `060_patch2.py` → `060_startpage_strings.py` → unit-test `StartLayoutTest` (11/11) → собрать стартовую. (Адрес в скриптах `/root/lb-sb` — заменить на новое дерево; E:-пути `/mnt/e/...` — тоже.)
3. `egg_patch.py` + `egg_pool_patch.py` + `PlaceholderEgg.kt` (на `ddf598ef20b6` — в 0.5.10 egg уже был; нужен, только если дерево без него).
4. Q2: на базу `88d40078ff45` → `q2_frameless_patch.py` → `q2_harden_patch.py` → `q2_flag_patch.py` → `q2_discard_hook_patch.py`; сверить с `q2-s1.diff` (hardening). Тесты: `q2h-test262-*.json` в release-058.
5. Moto120: на `ddf598ef20b6` → `060_moto120_patch.py` (E:-копия уже с `nanoseconds()/1000`).
6. Всё остальное: брать скрипты из `earlier\` и отчёты из `reports\` (там указаны база/коммит/APK/флаги/результаты).

**Контакты/источник истины:** отчёты в `release-058\` (не удалять!); эта папка `RECOVERY\msaa\` — только копии для удобства.
