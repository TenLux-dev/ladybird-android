# RELEASE-057-DRAFT — staging-сводка 0.5.7 (release-кандидат: candidate-6, vc53; 28.12.2026)

**Статус:** ✅ **ОПУБЛИКОВАНО 28.12.2026.** Live 0.5.7 (std+izzy): `release-0.5.7/` RU 200 (88 448 Б) / EN 200 (73 008 Б); `latest.json` = 0.5.7/vc53/izzy 1045; sha std `a1f251c4…` / izzy `c74d569f…`; GitHub `v0.5.7` stable — 4 ассета (id 500073389), mirror `db518c1`, docs `c31f878b40a`; `check_live_057.py --all` → `LIVE LIMES 0.5.7 CHECK OK (+ github/mirror/docs)` (site-release, 08:35). **VK-пост опубликован:** `wall.post` → post_id **64**, **https://vk.com/wall-242188499_64** (08:36; readback — публичная страница поста, текст совпал; см. `vk_post_057_result.json`, `vk_post_057_readback.json`). GO владельца получен 28.12 ~07:56. Код/APK/сайт/GitHub — site-release/q4-jit; этим комплектом только тексты и VK-пост.
**Важно про номер:** владелец 28.12 ~07:44 переименовал релиз: это **0.5.7** (попорядку после live 0.5.6), **НЕ 0.5.8**. Внутренние имена артефактов остались «058/candidate-6» (`feat/058-candidate-6`, `CANDIDATE-6.md`, `Limes-058-candidate-6.apk`, `build-release-058.log`) — это нормально, версия в APK/notes = **0.5.7 / vc53**.
**Канон notes/VK — в `release-058/`:** `release-057-notes.ru.md`, `release-057-notes.en.md`, `VK-POST-057.md`. Старые `release-057/release-057-notes.*`, `release-057/VK-POST-057.md`, `release-057/RELEASE-057-DRAFT.md` — **устаревший черновик** (0.5.7-кандидат `vc53-i32-q1` от 27.12, не публиковался) — **не использовать**.
**Дата:** 28.12.2026, ~07:40–08:05 VLAT. **Автор:** release-writer-057 (он же release-writer-058 в этой сессии).

## 0. Комплект

| Файл | Размер | SHA-256 | Плейсхолдеры |
|---|---:|---|---|
| `release-058/release-057-notes.ru.md` | 65 400 Б | `7975e40df3f06fa510b6879f032fb7d8948115df29de4431f0c7b791a4cc8f9f` | **нет** (все подставлены, izzy-смоук вписан) |
| `release-058/release-057-notes.en.md` | 50 628 Б | `f2e08dafaa6b566c61fe8c072a5d16a8fb38a0dc07af9ba1ebdb4f039cb45ea2` | нет |
| `release-058/VK-POST-057.md` | 1584 Б | `90e2b758e29ad5b868a1c68da07e06350f1a73556e7fd8d7424740ed2b0955e6` | нет (4 непустых абзаца, 1 ссылка, без sha/байтов в 1-м абзаце; «две сборки: обычная и izzy») |
| `release-058/RELEASE-057-DRAFT.md` | этот файл | — | — |

Структура notes: H1 → `**Как мерили.**` → дисклеймер → первый H2 `## Что нового в 0.5.7` → 17 H2 всего, последний `## Контрольные суммы` (EN `## Checksums`); 3 таблицы; markdown-ссылки в «Обновлении» — как в 0.5.6/0.5.7-образце.

## 1. Артефакт и плейсхолдеры

| Поле | Значение | Статус |
|---|---|---|
| Версия | **0.5.7**, versionCode **53**, релиз stable (не prerelease) | по слову владельца; lead 07:44 |
| Публикуемые имена | **`limes-0.5.7-arm64.apk`** (std) и **`limes-0.5.7-izzy-arm64.apk`** (izzy, vc1045) | lead/site-release; подтверждено |
| Финальный std APK | `Limes-057-release.apk` — **95 635 039 Б**, SHA-256 `a1f251c4c43ae67ba3b98577d2a3c5ef6e5da445e3289a32d58311b5b7168c27`, vc53 / versionName `0.5.7`, TenLux `340eca92…`, build 07:50:12–07:55:39 (327 с, `build-release-057.log`); проверено `Get-FileHash`/`aapt2`/`apksigner` | ✅ финал; в notes подставлено |
| `{{FINAL_COMMIT}}` | `6b348ef91a9f04b92071cfa047470fed023b32dd` — «0.5.7 release: versionName 0.5.7 (same code as candidate-6; vc53 unchanged)»; ветка `feat/058-candidate-6`; подставлен в notes | ✅ |
| izzy (финал) | `Limes-057-izzy-release.apk` → **`limes-0.5.7-izzy-arm64.apk`** — **95 634 543 Б**, SHA-256 `c74d569fe3e603ad6e72ae38aae8531955b4e28c32af8d0aee3906894242c9bd`, versionName `0.5.7-izzy`, versionCode **1045**, тот же код (`6b348ef91a9`), TenLux, `IZZY_BUILD=true` (без встроенного апдейтера); сборка 08:05:21 (83 с, `build-release-057-izzy.log`); проверено `Get-FileHash`/`aapt2`/`apksigner` | ✅ в notes подставлено |
| izzy — смоук | **ок** (q4-qa/q4-jit, Moto 08:06): install → vc1045/`0.5.7-izzy`, launch ✓, ya.ru открылся, экрана/проверки обновлений нет, **0 FATAL/ANR**; нюанс: первый VIEW после force-stop открыл восстановленную вкладку tenlux, повторный VIEW ya.ru загрузил ya.ru — не блокер | `QA`/q4-qa, q4-jit 08:06–08:08; в notes вписано |
| Кандидат-6 (ориентир, **не публиковать как финал, если sha изменится**) | `release-058/Limes-058-candidate-6.apk` — **95 635 051 Б**, SHA-256 `998bf24892e77abd083a13c7bb97e38e2339d7d17b8bb13ca19e75bbe5728f78`, versionName `0.5.8-candidate`, vc53, TenLux | `CANDIDATE-6.md`; `Get-FileHash` (проверено 07:40: SHA совпал) |
| Коммит кандидата-6 | `015624cbd6c` (`feat/058-candidate-6`, worktree `/root/lb-cand6`; = candidate-5 `cc9df74033e` + inline-clip fix + vc53) | `CANDIDATE-6.md`; `git log` |
| Сборка кандидата-6 | 07:24:28, BUILD=OK 331 с (`build-cand058-6.log`) | `CANDIDATE-6.md` |
| Сборка release (std) | `build-release-057.log`: 07:50:12–07:55:39, BUILD SUCCESSFUL, 327 с; `Limes-058-release.apk` (0.5.8, 07:48:33, sha `ba376a6f…`) и `Limes-058-candidate-6.apk` (`998bf248…`) — **не финал**; в релиз идут только `Limes-057-release.apk` (std) и `Limes-057-izzy-release.apk` | ✅ / старые не публиковать |
| izzy | **возвращён в 0.5.7** (владелец, ~07:56): notes/VK обновлены — intro «две сборки», izzy-строка в «Что нового», пункт в «Обновлении», строка в «Контрольных суммах»; «izzy-сборки в 0.5.7 нет» удалено | ⏳ ждём sha/size/смоук от q4-jit |
| diff 0.5.7-кандидат (`vc53-i32-q1`) → candidate-6 | 31 коммит без merge, 34 файла, +1914/−55 | `git diff --shortstat 737ae94214e..015624cbd6c` (release-writer, 07:41) |
| diff 0.5.6-пререлиз → `vc53-i32-q1` | 40 коммитов без merge (42 с merge), 57 файлов, +7681/−10059 | `git diff` (27.12) |

**Подстановка:** **все плейсхолдеры подставлены** — `Select-String -Path release-057-notes*.md -Pattern '\{\{'` → пусто; в VK плейсхолдеров нет. std: 95 635 039 / `a1f251c4…`; izzy: 95 634 543 / `c74d569f…`; commit `6b348ef91a9`; izzy-смоук — ок. `public-notes-ru.md`/release-страницы/README в staging нужно пересобрать с обновлёнными notes (если staging/deploy собирался до 08:08).

## 2. Что вошло в 0.5.7

**A. Всё, что готовилось в 0.5.7-черновике (кандидат `vc53-i32-q1`; в 0.5.7 без изменений LibJS/LibWeb):**
- UX-пакет из 0.5.6-пререлиза: меню 4×5=20 плиток/один X, вкладки (свитчер, 3 сегмента, группы, поиск, Инкогнито, Recently closed), плавная прокрутка (raster 0.75 → full-res, тумблер ON), верхняя E-flared PTR-шторка, анимации + reduce motion, трей 4 слота+Настройки, crash report + safe mode.
- WebGPU A3 hardening (22/22 ×2, Q3H 15/15, A3 prod 8/8, MSAA 14/14, depth 4/4), Q4 V2 caller-slot (r35 27→24, r41 26→23, exits 30→0, discards 3→0; host 98.8→86.4 / 180.0→167.3 мс), DNS-UX (4 режима), база 0.5.5.
- upstream 2026.53 — 6 пиков (`5a04a14a917`, `a5881174b95`, `1578ede4598`, `d720a28471c`, `84c5b26505d`, `e61bd612d64`; `d720` частично) — `QA-UPSTREAM-PICKS` GO.
- present-auto: shared-continuous `1000111001` только Mali-G57 (Tecno), Moto/Adreno/unknown → FIFO; MAILBOX отклонён.
- DNS-шторка + адаптивная проба (60 с / 5 с / 1.5 с по сети / background priority), компактная ≈150 dp.
- «Закрыть все вкладки» с подтверждением (RU/EN плюралы), «Новая вкладка» = высота карточки.
- Q1 getComputedStyle: `vc53-i32-q1` median **42.2 мс** (41.4–42.9; −10% к 47.0; цель ≤35–40 не взята).
- int32 fast path + p4: `vc53-i32-q1` **75.3 / 74.8 мс**; `vc53-i32` median 75.4 (2/5 — 85–86); Test262 53 530/579/2/0 diff 0; 13 страниц PASS (vc51).
- x500: **candidate-6 — median 105.0** (n=5: 105.0 / 106.1 / 104.2 / 106.2 / 103.3; **4/5 ≥104**) — лучше cand4 102.6, на уровне base 104.8 / b7-base 103.8 (`QA-058-CAND6.md`); `vc53-i32-q1` 103.7 vs `vc53-i32` 103.4; кандидат-4 — 102.6 (n=9).

**B. Новое в 0.5.7 (candidate-6, относительно `vc53-i32-q1`):**
- **rv2off G57-гейт:** на Mali-G57 (Tecno) renderer v2 OFF → старый replay вместо quad-plan; Moto/Adreno/unknown → ON. Override: `renderer-v2-on.flag`/`renderer-v2.flag=1`, `renderer-v2-off.flag`; тест-хук `gpu-gate-fake.txt`; `rv2-gate.txt`.
  - Tecno (60 Гц, full scroll): release **9.56 мс / 58.1 fps**; main **12–17 мс / 42.9 fps**; wiki **6.3–9.5 мс / 59.6 fps**; `partial=0`; 14/14 прогонов, 0 FATAL/ANR (`CANDIDATE-058-INTEGRATION.md` §8.1).
- **inline-clip fix (candidate-6, без флага):** device bounds → local через `inverse(canvas.matrix().extract_2d_affine()).map_rect(device_bounds)`; клипы активны. Tecno: кадры 3–18 чистые (mean 233, dark 0.04), FATAL 0 (`CANDIDATE-6-VERIFY.md`; `INLINE-CLIP-LOCAL-RESULT.md`). Баг pre-existing (0.5.6 vc50 тоже бьётся).
- **scrollbar-groove (Classic):** pill 12 px + канавка 2 px + блик 1 px; палитра от фона сайта (тёмный `#7e8995`/`#46515c`/`#a6b1bd`; светлый `#c3ccd4`/`#8f9aa5`/`#e9edf1`); без рейла/шевронов; явный CSS `scrollbar-color` уважается; Moto: 2 сайта × 2 темы приложения — пиксельно одинаково; 0 крашей (`SCROLLBAR-1B-GROOVE.md`). Вариант с шевронами/стрелками — не вошёл, отложен.
- **shift-opt / dirty-quad — opt-in (по умолчанию OFF):** `scroll-shift.flag` (E2 v2+v3a; на Tecno +`=800`: gpuWait 8.94–9.00 мс vs 9.56, 59.1 fps, band 0–1%, shifted=120, shiftPx 1–23), `shift-zero.flag`, `dirty-quad.flag` (Moto: partial 294/298; x500 dirty≈base 103.2 vs 103.8).
- **multi-rect:** 2 damage-rect в dirty-quad-пути (b7): 10.03% viewport vs 58.3% на 2 кадрах e3-dom; пиксели == full; вставка абзаца — single 54.1% (честно). На G57 dirty только с override rv2on.

**Не вошло в 0.5.7:** extras (Flap/typed_array/style-drain + стиль-порт 54c7+16fd), Q2 sort (−10.5%, цель 2800 не взята), `03fb`, `dbd`, ASurfaceControl, скроллбар-1b с шевронами, DNS-AUTO-RETRY, Android-улучшения из ревью; 120 Гц-гонка на Moto, landscape-фикс (→ 0.5.8), «воблинг» minor; izzy-сборки нет.

## 3. Known issues (как в notes)

1. **120 Гц на Moto:** при быстром скролле возможны полосы/битые глифы — тайминг-гонка; на 60 Гц чисто даже без фикса; `gpu-sync` не лечит; rv2on/rv2off — оба; **обход — 60 Гц**; на Tecno 60 Гц. Root cause — отдельный заход.
2. **Landscape (Tecno):** поворот может дать чёрный/замороженный экран до возврата в портрет; **пока портрет**; фикс (recreate swapchain) — в 0.5.8. msaa пробует; если подтвердят — убрать/обновить пункт.
3. **«Воблинг» (Tecno, minor):** низ страницы слегка отстаёт при быстром скролле; наблюдение владельца, без цифр.
4. **QA на candidate-6:** полного вердикта (как `QA-057-GO.md`) нет; есть быстрый смоук `QA-058-CAND6.md` (Moto: x500 median **105.0**, 4/5 ≥104; scroll 9/9 good 8.34–8.42; 0 FATAL/ANR; сеть работала) и Tecno-верификация (`CANDIDATE-6-VERIFY.md`: wiki fast-scroll чист, 0 FATAL). release-APK 0.5.7 — тот же код, изменён только versionName. Q1/p4/13 страниц/Test262 — с `vc53-i32-q1`; отдельный видео-прогон @120/@60 на cand6 не делался.
5. Прочее — как в 0.5.7-черновике: first-exposure 25–50 мс, CPU-fallback Tecno не воспроизведён (4 попытки), 4 pre-existing unit-теста, 4 краш-страницы внешние, 120 Гц Tecno не обещаем, A3H/DNS-UX/UX-оговорки, Moto scroll_probe би-модален (8.3↔33.3 мс), без паритета с Chrome.

## 4. Фактчек (число → отчёт)

| Утверждение | Число | Отчёт |
|---|---|---|
| rv2off release / main / wiki | 9.56 мс / 58.1 fps; 12–17 мс / 42.9 fps; 6.3–9.5 мс / 59.6 fps; p95 11.7 / 18–27 / 7.6–20.5; n=3/13/11 | `CANDIDATE-058-INTEGRATION.md` §8.1 |
| rv2off гейт на Tecno | `renderer_v2=off … mali_g57=true`; 14/14 прогонов, 0 FATAL | §8, §8.6 |
| fake G57 / override на Moto | off/default/on; `partial 280`; 0 крашей | §2 |
| shift-opt | 8.94–9.00 vs 9.56 мс (−4…−6%); 59.1 vs 58.1 fps; band 0–1%; shifted=120; shiftPx 1–23 | §8.3 |
| dirty на Moto (b7/cand5) | DAM 300 / REP 298, partial 294; x500 dirty 103.2 vs base 103.8 | `DIRTY-DOM-A-RESULT.md` §5e; `CANDIDATE-5-AND-TILED-BUG.md` §1 |
| dirty G57 | partial 977×408@49,798; по умолчанию partial 0 (`not-quadplan`); gpuWait/LBSwap не снялись | `CANDIDATE-058-INTEGRATION.md` §8.2, §8.4 |
| multi-rect | 10.03% vs 58.3% viewport; 1015×206@65,952 + 1043×37@0,2248; вставка 54.1%; пиксели == full | `DIRTY-DOM-A-RESULT.md` §5d–5e |
| inline-clip fix | Tecno кадры 3–18 чистые, mean 207→233/233, dark 0.04, FATAL 0; Moto @60 чисто, @120 порча; pre-existing на vc50 | `INLINE-CLIP-LOCAL-RESULT.md`; `DIAG-NOCLIP-BBOX-RESULT.md`; `MOTO-60HZ-RESULT.md`; `CANDIDATE-6-VERIFY.md`; `CANDIDATE-5-AND-TILED-BUG.md` §15–16 |
| scrollbar groove | `#7e8995` / `#c3ccd4` в обеих темах приложения; канавка/блик AA; 0 FATAL/ANR | `SCROLLBAR-1B-GROOVE.md` §3 |
| x500 cand6 / cand4 | **cand6: median 105.0 (n=5; 4/5 ≥104; 103.3–106.2)**; cand4 102.6 (n=9); cand3 103.7; b7-base 103.8; base 104.8 | `QA-058-CAND6.md`; `QA-058-CAND4.md` |
| scroll cand6 / cand4 / cand3 | cand6: 9/9 good (8.34–8.42; p95 33.3–52.1; jank 15.9–41.4); cand4: 9/9 good; cand3: 7 good / 8 slow; би-модальность 8.34–8.42 ↔ 33.3 | `QA-058-CAND6.md`; `QA-058-CAND4.md`; `CANDIDATE-058-INTEGRATION.md` §3 |
| Q1 | vc51 41.8–42.3; vc53-i32-q1 median 42.2 (41.4–42.9), −10% к 47.0; цель ≤35–40 не взята | `Q1-DEPARTURE-RESULT.md`; `QA-057-GO.md` |
| p4 / int32 | vc53-i32 median 75.4 (75.4/86.3/74.5/85.3/75.1); vc53-i32-q1 75.3/74.8; Test262 53 530/579/2/0 diff 0 | `VC53-ISOLATION.md`; `QA-057-GO.md`; `Q4-P4-REGRESSION.md` |
| 13 страниц | 133/63/52/48/51/55/57/46/66/17/59/60/37 | `QA-057-GO.md`; `QA-TAILS-057.md` §10 |
| Q2 / extras / 03fb / dbd | 3113 vs 3477 (−10.5%); extras 97.3 vs picks 104.2 / 91.8 vs 104.25; p4only 100.6 vs noextras 103.9; vc52-int32 99.1 vs 104.2 | `Q2-SORT-INTEGRATION.md`; `X500-BISECT.md`; `QA-TAILS-057.md` §8, §10–11 |
| candidate-6 APK | 95 635 051 Б; sha `998bf248…`; vc53; 07:24:28; 331 с | `CANDIDATE-6.md`; `CANDIDATE-6-VERIFY.md`; `Get-FileHash` |
| diff stats | 31 коммит / 34 файла / +1914/−55 (vs vc53-i32-q1); 40 / 57 / +7681/−10059 (vc53-i32-q1 vs 0.5.6-pre) | `git diff --shortstat` (release-writer) |

## 5. Чек-лист перед публикацией (только после «выпускай» владельца)

- [x] **GO владельца** («выпускаем со всеми честными ограничениями», 28.12 ~07:56) — публикация разрешена.
- [x] Release-APK std с versionName **0.5.7**, vc53: `Limes-057-release.apk` — 95 635 039 Б, sha `a1f251c4…`, TenLux; в notes подставлены `FINAL_COMMIT`/`FINAL_SIZE`/`FINAL_SHA`.
- [x] Badging std: `versionCode=53`, `versionName=0.5.7`, TenLux, `tech.tenlux.ladybird`. **Не публиковать** `Limes-058-candidate-6.apk` (`0.5.8-candidate`) и `Limes-058-release.apk` (`0.5.8`, sha `ba376a6f…`).
- [ ] URL'ы: `https://tenlux.tech/limes/release-0.5.7/` (+`/en/`), `.../download/limes-0.5.7-arm64.apk`, `https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.7`, `latest.json` → 0.5.7/53, changelog 0.5.7 — 200/соответствие (задачи site-release/GitHub).
- [ ] `0.5.7` **stable**, не prerelease; 0.5.6-пререлиз остаётся пререлизом; в 0.5.7 **две сборки** (std + izzy vc1045/0.5.7-izzy), izzy-ассет публикуется вместе со std.
- [x] **VK** (`VK-POST-057.md`): 4 непустых абзаца, 1 ссылка, без sha/байтов в 1-м абзаце; UTM `utm_source=vk&utm_medium=social&utm_campaign=limes_057`; опубликовано **08:36** после зелёного live-check: `wall.post` → post_id **64**, **https://vk.com/wall-242188499_64**; read-back — публичная страница поста (текст совпал), см. `vk_post_057_result.json` / `vk_post_057_readback.json`.
- [ ] Если msaa подтвердит landscape-фикс: убрать/поправить пункт «landscape» в known issues и строку «ландшафт — в 0.5.8» (в notes 3–4 места, в VK 1 место) — **пингануть release-writer**.
- [x] QA на candidate-6 (`QA-058-CAND6.md`) учтено: x500 105.0, scroll 9/9, 0 FATAL/ANR; notes обновлены.
- [ ] Финальная вычитка: нет «быстрее всех»/«полностью переписали рендер»/«120 Гц на Tecno»/«паритет с Chrome»/«Q1 взята»/«Q2 взята».

## 6. Что осталось уточнить

1. **Оба APK готовы и подставлены:** std `Limes-057-release.apk` — 95 635 039 Б / `a1f251c4…` / vc53/0.5.7; izzy `Limes-057-izzy-release.apk` — 95 634 543 Б / `c74d569f…` / vc1045/0.5.7-izzy; коммит `6b348ef91a9`; izzy-смоук — ок (0 FATAL/ANR). **Осталось: deploy/live-check** (идёт, `deploy_057.log` с 08:06:45) → затем VK.
2. **Landscape-фикс:** msaa пробует (`build-landscape.log`); если успеет и подтвердят до релиза — обновить known issues/VK и, возможно, «не вошло»; сейчас в notes — known issue (портрет; фикс — 0.5.8).
3. **QA на candidate-6:** быстрый смоук `QA-058-CAND6.md` получен (x500 105.0; scroll 9/9; 0 FATAL/ANR) — вписан; полного QA-вердикта (Q1/p4/13 страниц на cand6) нет — это честно указано в notes.
4. **Имена публикуемых APK** — `limes-0.5.7-arm64.apk` (std, 95 635 039 / `a1f251c4…`) и `limes-0.5.7-izzy-arm64.apk` (izzy, vc1045; sha/размер ждём).
5. **izzy-смоук** — получен и вписан (install/launch vc1045/0.5.7-izzy, ya.ru, 0 FATAL/ANR). **Live-check:** после deploy подтвердить `release-0.5.7` 200, `latest.json` = 0.5.7/vc53 + izzy 1045, sha std `a1f251c4…` / izzy `c74d569f…`; затем `vk_post_057.py --send` + read-back.

## 7. История/риски

- **Переименование 0.5.8 → 0.5.7** (владелец, 28.12 ~07:44): все notes/VK переписаны на 0.5.7; «0.5.8» осталось только в планах (landscape-фикс, DNS-auto-retry, Android-улучшения). Внутренние имена файлов/веток `058`/`candidate-6` — не версия продукта.
- **izzy возвращён в 0.5.7** (~07:56) после стоп-паузы: notes/VK обновлены; старые сборки `Limes-058-release.apk` (0.5.8) и `Limes-058-candidate-6.apk` (0.5.8-candidate) в релиз не идут; настоящий izzy `c74d569f…` (vc1045) собран 08:05:21, смоук ок (08:06).
- **Landscape-фикс (vc54, `Limes-058-landscape.apk`)** — отдельная ветка `feat/058-landscape`, в 0.5.7 НЕ входит (known issue: портрет; фикс — 0.5.8), на Tecno не проверялся.
- **x500:** cand6 **105.0** (4/5 ≥104, n=5) — лучше cand4 102.6, на уровне base 104.8; в notes не обещаем ≥104 (шумно).
- **«Переписали рендер»:** формулировка смягчена до «включили быстрый старый replay вместо quad-plan + исправили inline-клипы; возможны артефакты — сообщайте»; main на G57 — 42.9 fps (не 60), это указано.
- **120 Гц Moto и landscape** — known issues, не скрываем; обходы 60 Гц / портрет.
- **Q1 42.2 / p4 75.3–74.8 / 13 страниц** — с `vc53-i32-q1`, не с candidate-6; так и написано.
- **VK** — без «воблинга»/технических деталей; 1 ссылка; «~60 fps release/wiki, main 42.9»; «не полностью переписали рендер»; 0.5.8 — планы.

## 8. Источники (прочитаны)

`release-058/`: `CANDIDATE-6.md`, `CANDIDATE-6-VERIFY.md`, `CANDIDATE-5-AND-TILED-BUG.md` (§1–2, §6, §15–16), `CANDIDATE-058-INTEGRATION.md` (§1, §2, §3, §8), `RV2OFF-FASTSCROLL-MATRIX.md`, `SCROLLBAR-1B-GROOVE.md`, `DIRTY-DOM-A-RESULT.md` (§5d–5f), `MOTO-60HZ-RESULT.md`, `QA-058-CAND4.md`, `QA-058-CAND3.md`, `INLINE-CLIP-LOCAL-RESULT.md` (через сводки), `DIAG-NOCLIP-BBOX-RESULT.md` (через сводки); `release-057/`: `release-057-notes.ru.md`, `release-057-notes.en.md`, `QA-057-GO.md`, `QA-057-IZZY.md`, `VC53-ISOLATION.md`, `Q1-DEPARTURE-RESULT.md`, `Q4-P4-REGRESSION.md`, `Q2-SORT-INTEGRATION.md`, `QA-TAILS-057.md`, `X500-BISECT.md`; git `/root/lb-cand6`, `/root/lb-msaa` (read-only); `Get-FileHash`.
