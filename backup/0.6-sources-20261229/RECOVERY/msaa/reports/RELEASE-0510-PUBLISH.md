# RELEASE-0510-PUBLISH — Limes 0.5.10 (update: W4 + FF fling 5b-3 + raster 1.0 + пасхалка; vc58 std + vc1050 izzy; commit ddf598ef20b6) — ОПУБЛИКОВАНО ✅

**Статус: ОПУБЛИКОВАНО 29.12.2026** (GO владельца 00:2x; QA: self-QA q4-jit → независимый q4-qa **OK/GO** 00:37 (`QA-0510-FINAL.md`) → deploy 00:41–00:52 → GitHub 00:49 → mirror 00:50 → docs 00:51 → **`LIVE LIMES 0.5.10 (vc58 std + vc1050 izzy) CHECK OK (48 checks; live == staging; old pages kept; + mirror/docs)`** 00:57 → IndexNow 200/200 → **VK post 68** — https://vk.com/wall-242188499_68, readback OK). **Ведущий — site-release-057** (task-266); старый `site-release` был остановлен lead'ом (его параллельные файлы в stage0510 перезаписаны/учтены). Рабочая папка: **`release-058/stage0510/`**.

## 1. Входы (финальные)
| Артефакт | Байт | SHA-256 | Примечание |
|---|---:|---|---|
| std `Limes-0510-release.apk` → `limes-0.5.10-arm64.apk` | **95 676 951** | `c3d7862a6506ce0ec3c232db326cdc9bd8cabafd3a09dc76fab104706bd2201c` | vc**58** / `0.5.10`, aapt2 ✓ (q4-jit; QA q4-qa ✓), `build-0510-release.log` (224 с, rc=0); cert TenLux `340eca92…` |
| izzy `Limes-0510-izzy-release.apk` → `limes-0.5.10-izzy-arm64.apk` | **95 676 439** | `7062dc996fc677031af3cfcf2738601f6f1dd179d7c786b78f3ff13cda9cf20f` | vc**1050** / `0.5.10-izzy` (без апдейтера), aapt2 ✓, `build-0510-izzy.log` (327 с, rc=0) |
| FINAL_COMMIT | — | **`ddf598ef20b6`** (`ddf598ef20b609ba68921469088dc959ebbed798`, ветка `feat/059-0.5.10-rc`) | = 0.5.9 `88d40078ff45` + merge `feat/059-ff-fling` c55dad83f053 + merge `feat/059-placeholder-easter` 90b4d232499c от `bbbda77f7e2b` + RC-коммит (FF default ON, raster 1.0 default) |
| Notes writer **frozen v2** | RU **11 093** `a508461555b8d8b3e22879db02696fd7278e2929446c0a29c943f31d5f0908f0` / EN **8 803** `166a2192d9bf1b7684bfe924702ddd38b520800ebfea4f63b61c5d664d539186` | `release-0510/notes-{ru,en}.md` | 5 H2: Что нового в 0.5.10 / Проверка / Ограничения (честно) / Сборки и установка / Контрольные суммы; EN зеркально; v2 = добавлен независимый QA q4-qa OK/GO (вместо «нет полного QA-вердикта») |
| changelog 58 | 229 594 Б (cumulative 35–46,53,55,56,57,**58**) | `82a7891d95234a1796057d0fa9cee5790e123133d783bff94c985f611b065144` | 1 пункт RU / 1 EN; старые ключи байт-в-байт; в 58 включены оба QA (независимый q4-qa + self-QA q4-jit) |
| VK (writer frozen) | 2 103 Б `a22425f7…` | `release-058/VK-POST-0510.md`, `vk_post_0510.py` | 4 абзаца, 1 ссылка UTM `limes_0510`, 🧩; отправлен site-release, readback OK |

**Состав 0.5.10** = 0.5.9 + **W4 scrollbar-wait-content (default ON)** + **FF-флик 5b-3 (default ON; off `ff-fling-off.flag`)** + **raster 1.0 default** (`raster-scale.flag=0.75` — вернуть 0.75) + **пасхалка** (1× на версию, `last_seen_version_code`) + version bump (vc58/1050). В базе — 0.5.9 (security #19920 Referer, #20378 HSTS trailing dot), 0.5.8.1, 0.5.8. Q2/темы не входят; 120 Гц на Moto и landscape не менялись; воблинг Tecno исправлен (W4).

## 2. QA (оба на Moto, сходятся)
- **Независимый q4-qa — OK/GO** (`QA-0510-FINAL.md`, 00:37): 13 стр **744 pass / 0 fail**, crash 0; x500 ×3 **104.6 / 101.1 / 104.0 → median 104.0** (FENCE чист: timeouts/fallbacks 0); tenlux ×3 (9 reps) **9/9 good — 8.33–8.35, p95 8.68–16.71, jank 4.0–10.5%**; wiki fast-scroll ru 3/3 + en 2/3 (+1 промах флинга), p95 8.53–16.58, **без load-столлов**; FF-флик на wiki ускорил флинг (62→~108 fps); пасхалка ✓ (после pm clear: «Помогите, я запер…» в обоих полях → обычный hint; второй запуск — без сценки; на восстановленной вкладке не показывается — by design); izzy vc1050 install/launch ✓; **0 FATAL/ANR**.
- **Self-QA q4-jit (release APK, `RELEASE-0510-BUILD.md`):** 13 стр 744/0; x500 104.2/104.3/104.2 → 104.2 (FENCE чист); tenlux scroll_probe 8.34 / p95 15.89 / fps 112; wiki 8.36, p95 58.71 (load-столл remote-вики в том прогоне; RC 8.34 / 16.69); пасхалка 1×; izzy OK; FATAL/ANR 0.

## 3. Staging (`release-058/stage0510/site`, 256 файлов; baseline live-0.5.9 — 250)
Baseline-diff: **changed 11** (product RU/EN, root, latest×2, changelog×2, notes×2, sitemap.xml, sitemap-index.xml), **added 6** (release-0.5.10 RU/EN + 4 APK-копии), removed 0.
| URL/файл | Байт | SHA-256 |
|---|---:|---|
| `/limes/` | 71 144 | `d2b4b3e26e9d664a61121d24e55ac813847a902a2d83e787b15100cf099a675a` |
| `/limes/en/` | 59 393 | `ff36ff550bf290cb1997bf863a51e148fa3c7bf6db8d910b3db8fb15fc86b65f` |
| `/limes/release-0.5.10/` | 26 294 | `7b07456879d7befc6a50bf47b695dbf93277caab06f93ab0723f05314beaa253` |
| `/limes/release-0.5.10/en/` | 23 173 | `10299d4ef118a32b1a60d08a7b25eb1cf6ac1019809f1690f5c513a093686592` |
| `limes/latest.json` = `ladybird/latest.json` | 6 484 | `0ebbf5e253373add1ef49c540bf90b5f48504b17fee1d5e2a678eff529173d81` — 0.5.10 / vc58 / izzyVersionCode 1050 |
| `limes/changelog.json` = `ladybird/changelog.json` | 229 594 | `82a7891d…` — 35–46,53,55,56,57,58 |
| `limes/public-notes-ru.md` = `ladybird/…` | 11 093 | `a5084615…` (= writer notes-ru v2 байт-в-байт) |
| `sitemap.xml` | 104 169 | `0a51aba0294fcfff928396a69302a43032090e5ba81318d3ba3d9faec472e6cc` — **234 loc** (232 + release-0.5.10 RU/EN); lastmod 2026-12-29 |
| `sitemap-index.xml` | 228 | `b6a234011cfdf0375b5d8bb310a92a5fb01ceffc9bcae0f9f881c86148838f14` — lastmod 2026-12-29 |
| root `index.html` | 65 545 | `5cc8ea80a988eee23da73259521df6f612d5f9bd8930e11ef0f9e2ad0ef17218` — badge «Android 0.5.10», больше ничего |
| APK std / izzy (× limes/download и ladybird/download) | 95 676 951 / 95 676 439 | `c3d7862a…` / `7062dc99…` |

### Что на product-страницах
- **«Что нового в 0.5.10»**: 4 новые карточки сверху — 🧲 W4 (scrollbar-wait-content default ON; scrollbar не убегает вперёд контента; W4-инвариант 0/0), 🖱 FF-флик 5b-3 (default ON; off `ff-fling-off.flag`; exp(−k·dt) k=1.25/с; A/B Moto single 1664→3514 (+111%), repeat 2983→12897 (+315%, ×3.7); Tecno +107% / ×4.1; medium ~−22% в коридоре FF/Vedalia; без overshoot), 🖼 raster 1.0 в движении (default; 0.75 — флагом; S0 0.75 vs 1.0 без разницы; пиксель mean_abs 0.207 / 0.13%), 🐣 пасхалка (1× на версию) + 2 security-карточки 0.5.9 (история) + 12 старых (0.5.8.1) + 10 features = **28 карточек**; «Ещё 12 изменений 0.5.10».
- **Hero**: eyebrow 0.5.10 · 29 декабря 2026; h1-sub «0.5.10: плавнее скролл — W4 …, FF-флик, raster 1.0, пасхалка; + безопасность 0.5.9»; новый lead (0.5.9 + W4/FF/raster/пасхалка; в базе 0.5.9/0.5.8.1/0.5.8; честно: 120 Гц Moto known issue, landscape fps ниже, Q2/темы не входят; две сборки vc58/vc1050).
- **LIMITS**: первый li — 0.5.10 update / vc1050; «0.5.9 (в базе): security-фикс…», «0.5.8.1 (в базе): hybrid…»; воблинг Tecno — «исправлен в 0.5.10 (W4)»; QA-блок — **QA 0.5.10: независимый q4-qa (Moto, QA-0510-FINAL.md, OK/GO)** + self-QA q4-jit; 120 Гц/landscape — не менялись.
- **«Честные ограничения»**: 120 Гц Moto (обход 60 Гц), landscape, «воблинг исправлен (W4)»; последний li — «0.5.10 — обновление; независимый QA q4-qa (Moto, QA-0510-FINAL.md) — OK/GO» (независимые цифры + self-QA) + пояснение про пасхалку (после pm clear; на восстановленной вкладке не показывается — by design).
- **FAQ (7)**: Q3 — версии 58/1050 и «0.5.10 ставится поверх 0.5.9 (vc57/1049), 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 и 0.5.6»; Q6 — «В 0.5.10 120 Гц-гонка не исправлялась»; Q7 — APK 0.5.10, release v0.5.10, latest. FAQPage = видимый FAQ 1:1.
- **JSON-LD**: SoftwareApplication `softwareVersion` 0.5.10, `downloadUrl`/`releaseNotes` 0.5.10, `fileSize` 95,676,951, `datePublished` 2026-12-29; FAQPage 7; Organization.
- **Скачать/Ссылки**: новые APK-имена/размеры/sha, versionCode 58/1050, latest→0.5.10, GitHub v0.5.10, release-0.5.10 RU/EN, «Предыдущие релизы» + заметки 0.5.9.
- **release-0.5.10 RU/EN** (новые, из release-шаблона + frozen v2 notes): title «Limes 0.5.10 — обновление: плавнее скролл (W4 + FF-флик + raster 1.0) и пасхалка» / EN, eyebrow «Обновление · 29 декабря 2026 · TenLux» / «Update · 29 December 2026 · TenLux», 5 разделов notes (backticks в H2 «Проверка (Moto…)» убраны при рендере; notes-файлы не менялись) + «Файлы и проверка» + «Ссылки» = 6 уникальных H2, Article+BreadcrumbList, файлы: APK-ссылки/sha/size, install over 0.5.9/0.5.8.1/0.5.8/0.5.7/0.5.6, архив-ссылки на 0.5.9 и 0.5.8.1.
- **Не тронуты**: release-0.5.9/0.5.8.1/0.5.8/0.5.7, старые APK, lab, downloads.json, features-карточки (10), дисклеймер.

## 4. Проверки (до деплоя)
- **`validate_pages_0510.py` → `LOCAL 0.5.10 (vc58 std + vc1050 izzy) SITE VALIDATION OK (179 checks)`** (`validate_pages_0510.log`, после frozen v2 notes и QA-final правок): diff 11/6/0, JSON-LD, FAQ 7, 28 карточек, 7 H2, honest-limits (x500 median 104.0 + QA-0510-FINAL.md), воблинг-fix, sha/size, latest/changelog 58/sitemap 234, root, APK sha.
- **Chrome 390×844 / 1440×900 → OK, 8/8 overflowX 0** (`chrome_check_0510.log`): release-0.5.10 RU/EN 390 — scrollH 8 193/8 024 (h2 6, tables 1), 1440 — 4 876/4 849; product RU/EN 390 — 14 629/14 118 (h2 7, cards 28), 1440 — 7 462/7 245. Hero 390 просмотрен (`chrome-0510-product-ru-390.png`).
- **Docs staging**: README 202 618 → **210 413**, CHANGELOG 239 044 → **246 494**, notes 11 093/8 803, latest 6 484, шаблоны 0.5.10/vc58; `--check` OK.
- **create_release --check** OK (4 ассета, changelog …57,58; EN notes 8 198 chars); **mirror --check** OK; **deploy --preflight-only** OK; `indexnow` dry OK; `vk_post_0510.py` dry OK.

## 5. Публикация
| Шаг | Команда/лог | Результат |
|---|---|---|
| deploy | `deploy_0510.sh` → `stage0510/deploy_0510.log` (00:41–00:52) | бэкап **`~/backups/pre-0510-20261229-003919.tgz`** (11 перезаписываемых файлов; без 3.3G); 13 changed-файлов + 2 APK (APK 1 раз в limes/download + `cp` на сервере в ladybird/download); remote sha == staging (все 17 позиций); old 0.5.9/0.5.8.1/0.5.8/0.5.7 pages+APK на месте |
| GitHub | `create_release_0510.py` → `stage0510/create_release_0510.log`, `release-0510-result.json` | **v0.5.10** id **501019162**, `Limes 0.5.10`, draft=false, prerelease=false, **latest=v0.5.10**, **4 ассета** (std `c3d7862a…` 95 676 951, izzy `7062dc99…` 95 676 439, changelog 229 594 `82a7891d…`, public-notes 11 093 `a5084615…`; digests совпали), body = EN notes; v0.5.9/v0.5.8.1/v0.5.8/v0.5.7/v0.5.6 — не тронуты |
| mirror | `mirror_0510.py` → `stage0510/mirror_0510.log`; commit **`595e533`** → ladybird-site main | limes/index 71 487 `1effa737…`, en 59 736 `4599aebb…`, release-0.5.10 26 529 `edbf2b0d…` / 23 408 `05d4dd90…` + root/en root; latest 6 484, changelog 229 594; release-0.5.9/0.5.8.1/0.5.8 на месте. (Инц.: в скрипте остался assert `izzyVersionCode == 1049` — файлы уже были записаны, assert упал после; поправлен на 1050, перезапуск чистый, `git diff` пуст → пушнутый `595e533` корректен.) |
| docs | `update_docs_0510.py` → `stage0510/update_docs_0510.log`; commit **`d849399c586`** → ladybird-android main | README 210 413, CHANGELOG 246 494, notes 11 093/8 803, latest 6 484, bug_report/config 0.5.10/vc58; `?? DESIGN.md` не тронут |
| live-check | `check_live_0510.py` → `stage0510/check_live_0510.log` | **`LIVE LIMES 0.5.10 (vc58 std + vc1050 izzy) CHECK OK (48 checks; live == staging; old pages kept; + mirror/docs)`**: 11 changed + 2 release + 2 APK (sha) == staging; 8 old pages + 6 old APK sizes; mirror 8 URL == mirror-git; docs 5 файлов == local repo |
| IndexNow | `indexnow_0510.py --send` → `stage0510/indexnow_0510.log` | 5 URL (`/`, `/limes/`, `/limes/en/`, `/limes/release-0.5.10/`, `/limes/release-0.5.10/en/`); api.indexnow.org **200**, yandex.com/indexnow **200** |
| VK | `vk_post_0510.py --send` → `vk_post_0510.log`, `vk_post_0510_result.json`, `vk_post_0510_readback.json` | **post 68** — https://vk.com/wall-242188499_68 (канон. https://vk.ru/wall-242188499_68); readback: page JSON `post.text` (1364 симв.) после раскрытия VK-алиасов ссылок (1329) == `VK-POST-0510.md` 1:1 (normalised); UTM `limes_0510` на месте. (wall.get по group-токену недоступен — error 27, как в 0.5.9; readback через публичную страницу vk.ru.) |

## 6. Откат
- **Live:** `~/backups/pre-0510-20261229-003919.tgz` (11 файлов: product RU/EN, latest×2, changelog×2, notes×2, sitemap.xml, sitemap-index.xml, root) → распаковать в `$ROOT`; новые файлы (`limes/release-0.5.10/`, 4 APK-копии 0.5.10) удалить. Старые 0.5.9/0.5.8.1/0.5.8 — не тронуты.
- **GitHub:** удалить release v0.5.10 (id 501019162). **Mirror:** `git revert 595e533`; **docs:** `git revert d849399c586`; **IndexNow/VK** необратимы.

## 7. Инциденты/решения (не в live)
- **Дублирование агентов:** старый `site-release` параллельно начал staging 0.5.10 (snapshot, своя meta-схема, own `build_0510.py`, EN notes 6 120 `96fd899b…`). Lead остановил его, task-266 переназначен site-release-057. Я пересобрал baseline от live-0.5.9 заново, восстановил frozen notes writer'а (RU 10 639 → v2 11 093; EN 8 403 → v2 8 803), перегенерировал свой `build_0510.py`/meta; чужие файлы не удалял (notes-en заменён frozen).
- **QA-тексты:** изначально QA-гейт = self-QA q4-jit (независимого не было). После `QA-0510-FINAL.md` (независимый OK/GO, 00:37) writer выпустила **frozen v2 notes** (убрано «нет полного QA-вердикта», добавлен независимый QA + цифры), а я обновил QA-строки в product (KNOWN/LIMITS/«Честные ограничения»), changelog 58, latest notes, docs и пересобрал staging до деплоя — в live нет формулировки «независимый QA не проводился».
- **Backticks в H2 release-страницы:** writer notes H2 «Проверка (Moto, release APK; `RELEASE-0510-BUILD.md`, …)» — в HTML H2 backticks убраны post-обработкой; notes-файлы не менялись (sha frozen совпадают).
- **mirror assert 1049:** устаревший `== 1049` в mirror_0510.py (файлы уже записаны до assert); поправлен, перезапуск чистый, `git diff` пуст, pushed commit `595e533` корректен; живой mirror == mirror-git (8 URL) ✓.
- **VK readback:** как и 0.5.9 — `wall.get` по group-токену error 27; readback через `vk.ru/wall-242188499_68` page JSON `post.text` + раскрытие `[#alias|…|href]` → 1:1 с файлом.
- **`build_0510.py`** идемпотентен (сброс site из baseline-live); meta `final:true` (моя схема: apk/izzy/…); `check_live` печать исправлена на vc58/vc1050 (лог чистый).

## 8. Файлы
`stage0510/`: `site/` (256), `baseline-live/` (250), `_before-sha-all.tsv`, `notes-{ru,en}.md` (frozen v2), `release_0510_meta.json`, `build_0510.py` (+`_make_build_0510.py`, `_qa_final_0510.py`, `build_0510.log`), `validate_pages_0510.py` (+`_make_validator_0510.py`, log), `chrome_check_0510.py` (+log, `chrome-0510-*.png`), `make_deploy_0510.py`, `deploy_0510.log`, `deploy_0510_preflight.log`, `check_live_0510.py` (+log), `indexnow_0510.py` (+log), `docs-staging/`, `docs_staging_run.log`, `_make_publish_0510.py`, `_stats_0510.py`.
root `release-032/`: `deploy_0510.sh`, `create_release_0510.py` (+`create_release_0510.log`), `mirror_0510.py` (+`mirror_0510.log`), `update_docs_0510.py` (+`update_docs_0510.log`).
`release-058/`: `RELEASE-0510-PUBLISH.md` (этот), `QA-0510-FINAL.md` (q4-qa), `RELEASE-0510-BUILD.md` (q4-jit), `RELEASE-0510-DRAFT.md` (writer), `VK-POST-0510.md`, `vk_post_0510.py` (+log/result/readback), `release-0510/` (APK, notes frozen v2), `release-0510-result.json` (лежит в stage0510).
