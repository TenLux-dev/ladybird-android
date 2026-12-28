# RELEASE-057-PUBLISH — Limes 0.5.7 (vc53 std + vc1045 izzy): runbook ВЫПОЛНЕН ✅

**Статус: ОПУБЛИКОВАНО 28.12.2026** (владелец: «давай ладно выпускаем со всеми честными ограничениями» → GO). `check_live_057.py --all` → **`LIVE LIMES 0.5.7 (vc53) CHECK OK (+ github/mirror/docs)`**. Всё в `release-058/`; старый `release-057/` (vc49) не использовался. Отчёт по staging/итогам — `SITE-STAGING-057.md`.

## 1. Итоговые входы
| Файл | Байт | SHA-256 |
|---|---:|---|
| `Limes-057-release.apk` → `limes-0.5.7-arm64.apk` | **95 635 039** | `a1f251c4c43ae67ba3b98577d2a3c5ef6e5da445e3289a32d58311b5b7168c27` (vc53 / 0.5.7; TenLux; build 07:55:39) |
| `Limes-057-izzy-release.apk` → `limes-0.5.7-izzy-arm64.apk` | **95 634 543** | `c74d569fe3e603ad6e72ae38aae8531955b4e28c32af8d0aee3906894242c9bd` (vc1045 / 0.5.7-izzy; TenLux; IZZY_BUILD=true; build 08:05:21) |
| commit (оба) | — | `6b348ef91a9` (= candidate-6 `015624cbd6c` + versionName 0.5.7) |
| `release-057-notes.ru.md` / `.en.md` | 65 400 / 50 628 | `7975e40d…` / `f2e08daf…` (writer, 08:11:20; плейсхолдеров нет; izzy-смоук внесён) |
| `changelog-cumulative-057.json` | 210 089 | `1071e8cb…` (35–46 + 53; без 49) |
| `VK-POST-057.md` | 1 584 | `90e2b758…` (writer; отправила после live-check) |

## 2. Что выполнено (фактические статусы)
| Шаг | Команда | Результат |
|---|---|---|
| Бэкап + deploy | `wsl bash -lc "bash .../deploy_057.sh"` → `deploy_057.log`; дозаливка `finish_deploy_057.sh` → `finish_deploy_057.log`; правка путей `fix_paths_057.sh` → `fix_paths_057.log` | сайт `/limes/` 200 (48 977), `/limes/en/` 200 (43 226), `release-0.5.7/` 200 (88 448) / EN 200 (73 008), latest 0.5.7/53/izzy 1045 (16 888), changelog 210 089, notes 65 400, sitemap 226, root Android 0.5.7; pre-057 бэкап 3.3G; старые 0.5.6/lab/downloads сохранены; sha remote == staging |
| GitHub release | `python create_release_057.py` → `create_release_057.log`, `release-057-result.json` | **v0.5.7**, id **500073389**, `Limes 0.5.7`, stable (draft=false, prerelease=false), latest; **4 ассета** uploaded+digest: std `a1f251c4…`, izzy `c74d569f…`, changelog `1071e8cb…`, public-notes `7975e40d…`; v0.5.6 не тронут |
| Mirror | `python mirror_057.py` → `mirror_057.log`; `git commit` + `git push origin HEAD` | `mirror-git` **`db518c1`** → `TenLux-dev/ladybird-site` main; ladybird.tenlux.tech 0.5.7/53/1045, release-0.5.7 200 |
| Docs | `python update_docs_057.py` → `update_docs_057.log`; git add 7 файлов + commit + push | **`c31f878b40a`** → `TenLux-dev/ladybird-android` main: README 175 584, CHANGELOG 213 341, notes `7975e40d…`/`f2e08daf…`, updates/latest.json 16 888, bug_report 0.5.7/vc53, config v0.5.7; `?? DESIGN.md` не тронут |
| Live check | `python release-058/check_live_057.py --all` → `check_live_057.log` | **`LIVE LIMES 0.5.7 (vc53) CHECK OK (+ github/mirror/docs)`** — сайт (страницы/SEO/JSON-LD/redirects/старые страницы/лаба/downloads/sitemap 226/манифесты/скачивания sha std+izzy/старые ассеты), GitHub (4 ассета, body=EN notes, latest, v0.5.6), mirror, docs |
| IndexNow | `python release-058/indexnow_057.py --send` → `indexnow_057.log` | 7 URL; `api.indexnow.org` **200**, `yandex.com/indexnow` **200** |
| VK | `release-058/VK-POST-057.md` (writer, `vk_post_057.py --send`) | сказано «можно» после зелёного live-check |

## 3. Инциденты (подробно в SITE-STAGING-057.md §4)
- Квота на сервере: удалены частичный pre-057 (2.9G) + pre-055 (3.3G, старый); pre-056 сохранён → бэкап pre-057 создан.
- `deploy_057.sh` оборвался на remote `grep -c 'limes/lab/</loc>'` (0 → exit 1 под set -e) после /limes/-rsync → root/sitemap/rotation дозалито `finish_deploy_057.sh`.
- Multi-source rsync сплющил release-страницы на product-пути → `fix_paths_057.sh` (4 точечных rsync), sha == staging.
- Notes: писатель дважды поправил изи-смоук-строку; финал 08:11:20 (`7975e40d…`/`f2e08daf…`) на live.
- `check_live`: 2 ложных (product desc канон без слова «стабильный релиз») → условие поправлено; mirror-ассерт lab-ссылок → `>=`.

## 4. Откат
`~/backups/pre-056-20261227-025645.tgz` (0.5.6) / `pre-057-20261228-081104.tgz` (до деплоя 0.5.7); GitHub — удалить v0.5.7 (id 500073389); mirror/docs — `git revert db518c1` / `c31f878b40a` + push; IndexNow/VK необратимы. Удалены pre-055 и более старые (ротация; в `~/backups` — только pre-056 и pre-057).

## 5. Известные ограничения 0.5.7 (в текстах, не менялись)
Moto: 120 Гц при быстром скролле (60 Гц — обход); Tecno: landscape — замороженный кадр до возврата в портрет (фикс — 0.5.8); tiled/replay pre-existing; лёгкий «воблинг» на Tecno (minor); Q1 цель ≤35–40 не взята; p4 2/5 — 85–86; x500 нестабилен; Q2 sort/extras/03fb/dbd/ASurface/DNS-auto-retry не вошли; landscape vc54 (`Limes-058-landscape.apk`) — НЕ в 0.5.7.
