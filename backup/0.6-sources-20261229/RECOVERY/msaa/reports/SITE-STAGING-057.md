# SITE-STAGING-057 — Limes 0.5.7 (vc53, standard + izzy) — ОПУБЛИКОВАНО 28.12.2026 ✅

**Статус: РЕЛИЗ 0.5.7 ОПУБЛИКОВАН** (владелец: «давай ладно выпускаем со всеми честными ограничениями»; 28.12.2026, deploy 08:11–08:26, GitHub 08:30, mirror/docs 08:31–08:33, `check_live_057.py --all` зелёный 08:34, IndexNow 08:36 VLAT). `check_live_057.py --all` → **`LIVE LIMES 0.5.7 (vc53) CHECK OK (+ github/mirror/docs)`**.
**Всё новое — в `release-058/`** (рабочий каталог; там `site/`, notes, канон, скрипты, отчёты). **Старый `release-057/` (staging vc49, ранний 0.5.7-черновик) устарел, не использовался.** По слову владельца релиз назван **0.5.7** (попорядку после live 0.5.6; ранний 0.5.7-черновик + работа 0.5.8/candidate-6 вошли в него). **Две сборки: standard (vc53 / 0.5.7) + izzy (vc1045 / 0.5.7-izzy)** — izzy добавлен владельцем в последний момент.

## 1. Финальные APK (оба — TenLux `340eca92…`, commit `6b348ef91a9`, код candidate-6 `015624cbd6c` + versionName; landscape vc54 в 0.5.7 НЕ входит)
| APK | Байт | SHA-256 | aapt2 |
|---|---:|---|---|
| `limes-0.5.7-arm64.apk` ← `Limes-057-release.apk` | **95 635 039** | `a1f251c4c43ae67ba3b98577d2a3c5ef6e5da445e3289a32d58311b5b7168c27` | vc53 / `0.5.7` / Limes; build 07:50:12–07:55:39 (327 с) |
| `limes-0.5.7-izzy-arm64.apk` ← `Limes-057-izzy-release.apk` | **95 634 543** | `c74d569fe3e603ad6e72ae38aae8531955b4e28c32af8d0aee3906894242c9bd` | vc1045 / `0.5.7-izzy` / Limes; IZZY_BUILD=true (без апдейтера); build 08:05:21 (83 с) |

- **izzy-смоук (Moto, q4-qa/q4-jit, 08:06):** install/launch `vc1045/0.5.7-izzy`, ya.ru открылся, экрана/проверки обновлений нет, **0 FATAL/ANR** — в notes (writer, 08:11:20).
- **QA candidate-6 (`QA-058-CAND6.md`, Moto):** x500 median **105.0** (4/5 ≥104; 103.3–106.2), scroll_probe **9/9 good** (8.34–8.42), fence чист, 0 FATAL/ANR; **Tecno (`CANDIDATE-6-VERIFY.md`):** wiki fast-scroll чисто (кадры 3–18, 0 FATAL). Known issues: Moto 120 Гц при быстром скролле (60 Гц — обход); Tecno landscape — замороженный кадр до возврата в портрет (отдельный заход, фикс — 0.5.8); tiled/replay pre-existing; лёгкий «воблинг» на Tecno (minor); Q1 цель ≤35–40 не взята.

## 2. Что на live (проверено `check_live_057.py --all`; sha на remote == staging)
| URL/файл | Байт | SHA-256 |
|---|---:|---|
| `/limes/` | 48 977 | `66d3c772a8e9f152657db45051f6a0ab106c272f2c7ba19e313ba5747b9967f5` |
| `/limes/en/` | 43 226 | `facbe6018a009548dd05c702d2c3c40abba55b40f06559c88fe506ce050e7b00` |
| `/limes/release-0.5.7/` | 88 448 | `fe5684b37e16be1368918a2f80b590451b99e62dcef58b4a20f2497db8f93e33` |
| `/limes/release-0.5.7/en/` | 73 008 | `43bec039fe44f68b94dc6f33c03fc61376fe15ce5a6e27b36dda8c76edc14282` |
| `limes/latest.json` = `ladybird/latest.json` | 16 888 | `50155136ed462c73aab5f9dc496dc28c5d8cb4fe2631ef7607386cc828f7a2c7` — 0.5.7 / vc53 / izzyVersionCode 1045, `izzy`{url,mirrors,size,sha256}, stable (без `prerelease`/`plannedStable`) |
| `limes/changelog.json` = `ladybird/changelog.json` | 210 089 | `1071e8cba97725a4d439e049c0b8e8f1e10852fafb407503968511365af3643e` — cumulative **35–46 + 53** (без 49) |
| `limes/public-notes-ru.md` = `ladybird/…` | 65 400 | `7975e40df3f06fa510b6879f032fb7d8948115df29de4431f0c7b791a4cc8f9f` |
| `sitemap.xml` | 97 233 | `7ed3d170f1abafcb136bc9e3480d647ec7fa1fae0dae48c254a06a58d28cc02f` — **226** URL (+release-0.5.7 RU/EN, hreflang, lastmod 2026-12-28) |
| `sitemap-index.xml` | 228 | `8939af837dd211756e43da6d2206d145f3ec9a7c284bc08d1e247708a1b4edd0` — lastmod 2026-12-28 |
| root `index.html` | 66 317 | `ff3435d560d86730f4fe291cf2a4b0a8861c89279d8179eb15fc5e0c2f1814a4` — badge **Android 0.5.7** (diff только бейдж) |
| APK std/izzy × `limes/download` и `ladybird/download` | 95 635 039 / 95 634 543 | `a1f251c4…` / `c74d569f…` |

- **Live-база 0.5.6 сохранена:** 231 из 242 live-файлов байт-в-байт (10 изменены: product×2, latest×2, changelog×2, public-notes×2, sitemap, sitemap-index, root), +2 release-страницы +4 APK-копии = **248 файлов** (388 512 292 Б). `/limes/lab/*` (bench 0.5.4), `/limes/downloads.json` (живой, обновляется), старые release-0.5.6→0.4.3 и все старые APK (0.5.6 `f55f0b08…`/`8f955264…` и т.д.) — на месте (проверено HEAD 200/size + sha).
- **Sitemap:** 224→226; lab и все прежние URL сохранены; новые — `release-0.5.7/` RU/EN с hreflang ru/en/x-default.
- **Staging:** `release-058/site/` 248 файлов; `backup-site-pre-058/` 23; `_snapshot-sha.tsv` (242); `validate_pages_057.py --final` → `LOCAL 0.5.7 (vc53, standard + izzy) SITE VALIDATION OK (FINAL; all final texts)`; Chrome (headless, 390×844 + 1440×900): **8/8 overflowX 0**, 0 элементов за краем.

## 3. GitHub / mirror / docs / IndexNow — ВЫПОЛНЕНО
- **GitHub release v0.5.7:** id **500073389**, name `Limes 0.5.7`, **draft=false, prerelease=false**, latest=v0.5.7; **4 ассета** (uploaded, digest сверены): `limes-0.5.7-arm64.apk` 95 635 039 `a1f251c4…`, `limes-0.5.7-izzy-arm64.apk` 95 634 543 `c74d569f…`, `changelog.json` 210 089 `1071e8cb…`, `public-notes-ru.md` 65 400 `7975e40d…`; body = EN notes (49 406 chars). v0.5.6 не тронут. `release-058/release-057-result.json`, `create_release_057.log`.
- **Mirror:** `mirror-git` → `TenLux-dev/ladybird-site` main, коммит **`db518c1`**; `ladybird.tenlux.tech` отдаёт 0.5.7/53/izzy 1045 (`latest.json`), `release-0.5.7/` 200, product/EN обновлены; APK-ссылки → GitHub assets, lab → абсолютный tenlux.tech.
- **Docs:** `23-ladybird-android-repo` → `TenLux-dev/ladybird-android` main, коммит **`c31f878b40a`** (7 файлов: README 175 584 Б, CHANGELOG 213 341 Б, `docs/release-notes-0.5.7-{ru,en}.md` = `7975e40d…`/`f2e08daf…`, `updates/latest.json` 16 888 == site, bug_report 0.5.7/vc53, config v0.5.7); `?? DESIGN.md` не тронут. Копии — `release-058/docs-staging/`.
- **IndexNow:** `indexnow_057.py --send` — 7 URL, `https://api.indexnow.org/indexnow` → **HTTP 200**, `https://yandex.com/indexnow` → **HTTP 200** (`indexnow_057.log`).
- **VK:** writer публикует `release-058/VK-POST-057.md` (UTM) — сказано «можно» после зелёного live-check.

## 4. Инциденты при публикации и как исправлено
1. **Pre-deploy бэкап pre-057 упал по квоте** (`gzip: Disk quota exceeded`): удалён частичный `pre-057-20261228-080719.tgz` (2.9G) и устаревший `pre-055-20261226-151547.tgz` (3.3G; rollback 0.5.6 = `pre-056-20261227-025645.tgz` сохранён); перезапуск → `pre-057-20261228-081104.tgz` создан (3.3G). Итог: в `~/backups` остаются **pre-056** и **pre-057**.
2. **Основной `deploy_057.sh` оборвался на remote `grep -c 'limes/lab/</loc>'`** (0 совпадений → exit 1 под `set -e`) уже ПОСЛЕ заливки `/limes/`: корень/sitemap/rotation не выполнились → дозалито `finish_deploy_057.sh` (root, sitemap 226, sitemap-index, notes/страницы; ротация).
3. **Multi-source rsync сплющил release-страницы на product-пути** (public-notes + release RU/EN → `limes/index.html`, `limes/en/index.html`): сразу исправлено `fix_paths_057.sh` (4 точечных rsync), sha сверены == staging.
4. Notes: writer дважды поправил изи-строку (08:07:59 → «смоук — смоук…» → 08:11:20 финал `7975e40d…`/`f2e08daf…`); staging пересобран, на live/страницах финальная версия без дубля.
5. `check_live` первый прогон: 2 ложных замечания (product meta desc не содержит «стабильный релиз» — канон такой) → условие поправлено, перепрогон зелёный.
6. Mirror: ассерт `abs_links == lab_counts` не учитывал уже абсолютную markdown-ссылку на lab в release-странице → `>=`, перезапуск OK.
7. `create_release` --check: после izzy-guard — запрет публиковать placeholder `998bf248…` как izzy (сработал на временной копии; финальный izzy `c74d569f…` прошёл).

## 5. Откат
- Сайт: `~/backups/pre-057-20261228-081104.tgz` (откат к 0.5.7-состоянию до деплоя) / `pre-056-20261227-025645.tgz` (0.5.6). Новые `limes/release-0.5.7/`, `limes-0.5.7-*.apk` при откате удалить/оставить.
- GitHub: удалить release v0.5.7 (id 500073389); v0.5.6 не трогать. Mirror/docs: `git revert db518c1` / `c31f878b40a` + push. IndexNow/VK необратимы.

## 6. Файлы (release-058/)
`site/` (248), `backup-site-pre-058/` (23), `_snapshot-sha.tsv`, `snapshot_live_058.py`, `build_limes_057.py` (+`assemble_build_057.py`), `validate_pages_057.py`, `check_live_057.py`, `chrome_check_057.py`, `make_canon_057.py`, `make_report_057.py`, `cards-057.json` (12), `SEO-057.md`, `changelog-057.json` (12/12, `"53"`), `changelog-cumulative-057.json` (35–46+53, 210 089), `release_057_meta.json`, `release-057-notes.{ru,en}.md` (writer: 65 400 / 50 628; `7975e40d…`/`f2e08daf…`), `VK-POST-057.md`, `QA-058-CAND6.md`, `CANDIDATE-6*.md`, `docs-staging/` (7 — финальные копии), `docs-staging-repo/`, `docs-staging-backup/`, логи: `deploy_057.log`, `finish_deploy_057.log`, `fix_paths_057.log`, `create_release_057.log`, `mirror_057.log`, `update_docs_057.log`, `check_live_057.log`, `indexnow_057.log`, `validate_pages_057.log`, `chrome_check_057.{log,json}`, `release-057-result.json`, `SITE-STAGING-057.md`, `RELEASE-057-PUBLISH.md`; в корне `release-032/`: `deploy_057.sh`, `create_release_057.py`, `mirror_057.py`, `update_docs_057.py`; в `release-058/`: `indexnow_057.py`.
