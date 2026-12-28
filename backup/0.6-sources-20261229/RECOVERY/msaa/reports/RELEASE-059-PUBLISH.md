# RELEASE-059-PUBLISH — Limes 0.5.9 (security patch: #19920 Referer + #20378 HSTS trailing dot; vc57 std + vc1049 izzy, FINAL_COMMIT 88d40078ff45) — ОПУБЛИКОВАНО ✅

**Статус: ОПУБЛИКОВАНО 28.12.2026** (GO владельца «выпускай», 20:47; QA OK от q4-qa ~21:10; deploy 21:10–21:24; GitHub 21:19; mirror 21:20; docs 21:21; live-check 21:25; IndexNow 21:26; VK post **67** 21:27 — https://vk.com/wall-242188499_67, readback OK). **`check_live_059.py` → `LIVE LIMES 0.5.9 (vc57 std + vc1049 izzy) CHECK OK (42 checks; live == staging; old pages kept; + mirror/docs)`**. IndexNow: 5 URL → `api.indexnow.org` 200, `yandex.com/indexnow` 200. Рабочая папка: **`release-058/stage059/`**.

## 1. Входы (финальные)
| Артефакт | Байт | SHA-256 | Примечание |
|---|---:|---|---|
| std `Limes-059-release.apk` → `limes-0.5.9-arm64.apk` | **95 651 027** | `1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20` | vc**57** / `0.5.9`, aapt2 ✓, `build-059-release.log` (328 с, rc=0); cert TenLux `340eca92…` |
| izzy `Limes-059-izzy-release.apk` → `limes-0.5.9-izzy-arm64.apk` | **95 650 523** | `453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33` | vc**1049** / `0.5.9-izzy` (без апдейтера), aapt2 ✓, `build-059-izzy.log` (321 с, rc=0) |
| FINAL_COMMIT | — | **`88d40078ff45`** (`feat/059-security-picks`) | = 0.5.8.1 `5ba3b4cf6d1` + `d90fa31f3c6c` (#19920) + `0a57ea0c1280` (#20378) + `f6bcc94c40f5` (test-versionName) + `88d40078ff45` (release bump) |
| changelog 57 | 225 750 Б (cumulative 35–46,53,55,56,**57**) | `ee6c6fb4b0135537ce370a9e20694be3f7196b6ea8329d3ea6acdec01740f65c` | 1 пункт RU / 1 EN; старые ключи байт-в-байт |
| notes (после подстановок) | RU 7 029 / EN 5 263 Б | RU `1d18a82d96be392417e6fd25c1db5e57568bb912640403b1419b9c5ee33cc500` | `stage059/notes-{ru,en}.md` |
| QA 0.5.9 (q4-qa, GO) | — | — | 13 стр 744 pass / 0 fail (Moto и Tecno); x500 105.0 fps Moto / 59.6 fps Tecno; tenlux scroll 9/9 good (8.33–8.35 мс, p95 16.7); wiki fast-scroll 6/6 (8.33–8.34, p95 8.47–8.55); izzy install/launch ✓; FATAL/ANR 0, crash 0 |

**Состав:** ровно 0.5.8.1 + 2 cherry-pick (#19920 «LibFetch: Never use the URL of an extension as a referrer»; #20378 «LibHTTP+LibWeb+LibWebView: Apply HSTS to names with a trailing dot») + version bump. Перф/UI не менялись. CVE не заявляем. **Тексты notes/VK:** GigaChat-черновик отредактирован (убрано непроверенное: «upstream 2026.52.1», цитаты «crashes a lot less, browsing safer», upstream-парафразы; переписано по PR-заголовкам; добавлены sha/size, QA-строка q4-qa, «CVE не заявляем»; «Ссылки»→«Полезные ссылки»; «Контрольные суммы»/«Checksums»; VK — по пожеланиям writer'а: «Два патча из upstream Ladybird», формулировки Referer/HSTS, izzy vc1049/0.5.9-izzy, QA (тот же код, Tecno)).

## 2. Staging (`release-058/stage059/site`, 254 файла; baseline live-0.5.8.1 — 248)
Baseline-diff: **changed 10**, **added 6** (release-0.5.9 RU/EN + 4 APK-копии), removed 0, unchanged 238.
| URL/файл | Байт | SHA-256 |
|---|---:|---|
| `/limes/` | 68 353 | `bca2e371d48696148ba771c074d885417a8d707a24e51e594c2afc4adf01c574` |
| `/limes/en/` | 57 268 | `3f41ea7b4e20633973af26543a26b4d674c8b42950ab4fd3b8a6a4dd35e29598` |
| `/limes/release-0.5.9/` | 20 253 | `4ab763b181c20a53583ed70c24da0b111489a2c34618e5293cdae2d832e09b30` |
| `/limes/release-0.5.9/en/` | 17 811 | `c34e755cbf8f53443d26d42ce87d7f49732d91a9afa9429d923deae5364c366a` |
| `limes/latest.json` = `ladybird/latest.json` | 6 093 | `fcad2b135d955a86d0238d427d988aadf6627ca43a779756f610fc3f59a33631` — 0.5.9 / vc57 / izzyVersionCode 1049 |
| `limes/changelog.json` = `ladybird/changelog.json` | 225 750 | `ee6c6fb4…` — 35–46,53,55,56,57 |
| `limes/public-notes-ru.md` = `ladybird/…` | 7 029 | `1d18a82d…` |
| `sitemap.xml` | 103 334 | `4584500d8728144ee5cb16c4dcd8abc672c59216eebd3e77372e25f45368d0d0` — **232 loc** (230 + release-0.5.9 RU/EN) |
| root `index.html` | 65 544 | `070ddc61ea7478f0d3b06debbfc4383ace1eb105d031235dc592528324da85f0` — badge «Android 0.5.9», больше ничего |
| APK std / izzy (× limes/download и ladybird/download) | 95 651 027 / 95 650 523 | `1e5e42b4…` / `453f83b1…` |

### Что изменено на product-страницах
- **«Что нового в 0.5.9»**: 2 новые карточки 🛡 сверху — **#19920 Referer** (URL расширения больше не уходит как Referer/`document.referrer`; раньше сайт получал адрес с уникальным ID профиля; локальные схемы и раньше не были referrer'ом; `webRequest` может задать Referer сам; `Libraries/LibFetch/ReferrerPolicy/AbstractOperations.cpp` +6 строк, upstream-тесты) и **#20378 HSTS trailing dot** (`example.com.` == `example.com`; `http://example.com./` больше не обходит HSTS; точка отбрасывается до lookup/store, политики мигрируют, cookie не затронуты; `ParsedHSTSPolicy`/`ResourceLoader`/`HSTSStore`/`FetchController`) + **12 старых карточек 0.5.8.1** (история, «⚡ 0.5.8.1: hybrid…»), итого **24** (2+12+10 features); «Ещё 8 изменений 0.5.9».
- **Hero**: eyebrow 0.5.9; h1-sub «0.5.9: security-патч — HSTS для имён с точкой + без URL расширения в Referer; перф/UI без изменений»; новый lead (0.5.8.1 + 2 фикса, состав 0.5.8.1, честно: перф/UI не менялись, CVE не заявляем, known issues те же).
- **LIMITS**: первый li — 0.5.9 security-патч / vc1049; 0.5.8.1-содержимое сохранено как история; QA-блок — QA 0.5.9 (q4-qa, Moto/Tecno) с финальными цифрами.
- **«Честные ограничения»**: последний li — «0.5.9 — патч безопасности, полного QA-цикла на нём нет…» + QA 0.5.9; строка «После 0.5.8.1 (и в 0.5.9): …».
- **FAQ (7)**: Q3 — версии/установка поверх 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 и 0.5.6; Q6 — «В 0.5.9 120 Гц-гонка не исправлялась»; Q7 — APK 0.5.9, release v0.5.9, latest. FAQPage пересобран из видимого FAQ 1:1.
- **JSON-LD**: SoftwareApplication — `softwareVersion` 0.5.9, `downloadUrl`/`releaseNotes` 0.5.9, `fileSize` `95,651,027 bytes`, `datePublished` 2026-12-28; остальное без изменений; Organization; FAQPage 7; без aggregateRating/review.
- **Скачать/Ссылки**: новые APK-имена/размеры/sha, versionCode 57/1049, latest→0.5.9 (vc57), GitHub-ссылки v0.5.9, release-0.5.9 RU/EN, «Предыдущие релизы» + заметки 0.5.8.1.
- **release-0.5.9 RU/EN** (новые, из release-шаблона + notes): title «Limes 0.5.9 — обновление безопасности» / «… security update», eyebrow «Патч безопасности · 28 декабря 2026 · TenLux», 4 раздела notes (Что исправлено / Установка / Полезные ссылки / Ограничения) + «Файлы и проверка» + «Ссылки» (6 уникальных H2), JSON-LD Article+BreadcrumbList (`about` SoftwareApplication 0.5.9), файлы: APK-ссылки/sha/size, install over 0.5.8.1/0.5.8/0.5.7/0.5.6, архив-ссылка на 0.5.8.1.
- **Не тронуты:** release-0.5.8.1/0.5.8/0.5.7, старые APK, lab, downloads.json, features-карточки, дисклеймер.

## 3. Проверки (до деплоя)
- **`validate_pages_059.py` → `LOCAL 0.5.9 (vc57 std + vc1049 izzy) SITE VALIDATION OK (169 checks)`** (`validate_pages_059.log`).
- **Chrome 390×844 / 1440×900 → OK, 8/8 overflowX 0** (`chrome_check_059.log/json`): product RU/EN 390 — scrollH 13 464/13 022, 1440 — 7 149/6 927; release-0.5.9 RU/EN 390 — 5 880/5 691, 1440 — 3 639/3 643. Скриншот hero 390 проверен.
- **Docs staging** (`docs-staging/`): README 196 510 → **202 618**, CHANGELOG 232 691 → **239 044**, notes 7 029 / 5 263, latest 6 093; `--check` OK.
- **create_release --check** OK; **mirror --check** OK; **deploy --preflight-only** OK; `indexnow` dry OK; `vk_post_059.py` dry OK.

## 4. Публикация (GO lead 21:10, после QA OK q4-qa)
| Шаг | Команда/лог | Результат |
|---|---|---|
| deploy | `deploy_059.sh` → `stage059/deploy_059.log` | бэкап **`~/backups/pre-059-20261228-211047.tgz`** (только 11 перезаписываемых файлов — без 3.3G); залиты product RU/EN, release-0.5.9 RU/EN, latest×2, changelog×2, notes×2, sitemap, root; **APK — 1 раз в limes/download + cp на сервере в ladybird/download**; remote sha == staging (все 16 позиций); old 0.5.8.1/0.5.8/0.5.7 pages+APK на месте |
| GitHub | `create_release_059.py` → `stage059/create_release_059.log`, `release-059-result.json` | **v0.5.9** id **500754753**, `Limes 0.5.9`, draft=false, prerelease=false, **latest=v0.5.9**, **4 ассета** (std `1e5e42b4…`, izzy `453f83b1…`, changelog 225 750 `ee6c6fb4…`, public-notes 7 029 `1d18a82d…`; digests совпали), body = EN notes; **v0.5.8.1, v0.5.8, v0.5.7, v0.5.6 — не тронуты** |
| mirror | `mirror_059.py` → `stage059/mirror_059.log`; commit **`8f24203`** → ladybird-site main | limes/index 68 690 `054c2e94…`, en 57 605 `2b9c6a05…`, release-0.5.9 20 484 `ef806dd4…` / 18 042 `cffddd5d…` + root/en root; latest 6 093, changelog 225 750; release-0.5.8.1/0.5.8 на месте |
| docs | `update_docs_059.py` → `stage059/update_docs_059.log`; commit **`24a306f232a`** → ladybird-android main | README 196 510 → **202 618**, CHANGELOG 232 691 → **239 044**, notes 7 029 / 5 263, latest 6 093, bug_report 0.5.9/vc57, config v0.5.9; `?? DESIGN.md` не тронут |
| live-check | `check_live_059.py` → `stage059/check_live_059.log` | **`LIVE LIMES 0.5.9 (vc57 std + vc1049 izzy) CHECK OK (42 checks; live == staging; old pages kept; + mirror/docs)`**: 10 changed + 2 release + 2 APK (sha) == staging; 6 old pages + 4 old APK sizes; mirror 8 URL == mirror-git; docs 5 файлов == local repo |
| IndexNow | `indexnow_059.py --send` → `stage059/indexnow_059.log` | 5 URL (`/`, `/limes/`, `/limes/en/`, `/limes/release-0.5.9/`, `/limes/release-0.5.9/en/`); api.indexnow.org **200**, yandex.com/indexnow **200** |
| VK | `vk_post_059.py --send` → `vk_post_059.log`, `vk_post_059_result.json`, `vk_post_059_readback.json` | **post 67** — https://vk.com/wall-242188499_67 (канон. https://vk.ru/wall-242188499_67); readback: og:description публичной страницы (cp1251) == `VK-POST-059.md` после нормализации; фрагменты и UTM `limes_059` на месте. (wall.get по group-токену недоступен — error 27; readback через публичную страницу.) |

## 5. Откат
- **Live:** `~/backups/pre-059-20261228-211047.tgz` (11 перезаписываемых файлов: product RU/EN, latest×2, changelog×2, notes×2, sitemap, sitemap-index, root) → распаковать в `$ROOT`; новые файлы (`limes/release-0.5.9/`, 4 APK-копии 0.5.9) удалить. Старые 0.5.8.1/0.5.8 — не тронуты.
- **GitHub:** удалить release v0.5.9 (id 500754753). **Mirror:** `git revert 8f24203`; **docs:** `git revert 24a306f232a`; **IndexNow/VK** необратимы.

## 6. Инциденты/решения (не в live)
- **GigaChat-черновик notes/VK** содержал непроверенное: «upstream Ladybird 2026.52.1 (релиз 28.12 „crashes a lot less, browsing safer“)», upstream-цитаты, «sha/size подставит site-release», «13 страниц не перемерялись» — отредактировано site-release по фактам PR-заголовков и QA q4-qa; CVE не заявляем. VK-текст дополнительно поправлен по пожеланиям writer'а.
- **Sitemap: 230 → 232** (+release-0.5.9 RU/EN), а не 231 из ранней оценки: как у 0.5.8.1 (+2 на релиз). Проверено: старые 230 loc сохранены.
- **QA-тексты:** до QA-подтверждения в staging стояли промежуточные формулировки (secpicks/QA-059-FINAL); после QA GO (21:10) заменены финальными цифрами (Moto/Tecno) и staging пересобран/перевалидирован до деплоя.
- **`build_059.py` не идемпотентен по sitemap** (повторный запуск на уже собранном site падал на assert 232→232) → build теперь начинает с `rm -rf site; copytree(baseline-live, site)`; baseline-tsv вынесен из `baseline-live/` в `stage059/_before-sha-all.tsv`.
- **Снапшот sitemap** однажды пришёл с edge-вариантом (лишние пустые строки, те же 230 loc) — для baseline взят канонический live-sitemap (`99a78596…`, 102 507, проверен no-cache GET); live sitemap не менялся до нашего +2.
- **VK readback:** `wall.get` по group-токену → error 27 (Group authorization failed); readback сделан по публичной странице (`og:description`, страница в cp1251) — текст совпал с файлом 1:1 после нормализации.
- **Git push:** использован PAT-пуш (как в AI-SEO; GCM-хелпер зависал) — токен не логирован.
- **Веб-хук `release-writer` синхронизирован:** VK 0.5.9 отправлял site-release (writer не дублировала; её пожелания по тексту учтены).

## 7. Файлы
`stage059/`: `site/` (254), `baseline-live/` (248), `_before-sha-all.tsv`, `notes-{ru,en}.md`, `release_059_meta.json`, `build_059.py`, `validate_pages_059.py` (+log), `chrome_check_059.py` (+log/json, `chrome-059-*.png`), `check_live_059.py` (+log), `indexnow_059.py` (+log), `make_deploy_059.py`, `deploy_059.sh` (root), `deploy_059.log`, `deploy_059_preflight.log`, `create_release_059.py` (root) + `create_release_059.log`, `release-059-result.json`, `mirror_059.py` (root) + `mirror_059.log`, `update_docs_059.py` (root) + `update_docs_059.log`, `docs-staging/`, `docs_staging_run.log`, `_*.py`.
`release-058/`: `RELEASE-059-PUBLISH.md` (этот), `VK-POST-059.md` (site-release final), `vk_post_059.py` (+log/result/readback), `RELEASE-059-BUILD.md` (q4-jit), `QA-059-FINAL.md` (q4-qa), `release-059/` (APK/notes-черновики), `059-SECURITY-PICKS-RESULT.md`, `QA-059-SECPICKS-PAGES13.md`.
