# RELEASE-0581-PUBLISH — Limes 0.5.8.1 hotfix (vc56 std + vc1048 izzy, commit 5ba3b4cf6d1c7cac9555e1b7c9f35e54d91a0863): ВЫПОЛНЕН ✅ (28.12.2026, 17:48–18:23 VLAT)

**Статус: ОПУБЛИКОВАНО** (GO владельца «ну лей фикс»). `check_live_0581.py --all` → **`LIVE LIMES 0.5.8.1 … CHECK OK (+ github/mirror/docs)`**. IndexNow: `api.indexnow.org` 200, `yandex.com/indexnow` 200 (7 URL). VK post **66** — https://vk.com/wall-242188499_66 (writer, 18:17; readback ок). 0.5.8 / 0.5.7 / 0.5.6, lab и downloads на месте. Детали — `SITE-STAGING-0581.md`.

## Входы
| Файл | Байт | SHA-256 |
|---|---:|---|
| `Limes-0581-release.apk` → `limes-0.5.8.1-arm64.apk` | 95 648 527 | `54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766` (vc56/0.5.8.1) |
| `Limes-0581-izzy-release.apk` → `limes-0.5.8.1-izzy-arm64.apk` | 95 648 023 | `9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927` (vc1048/0.5.8.1-izzy) |
| FINAL_COMMIT | — | `5ba3b4cf6d1c7cac9555e1b7c9f35e54d91a0863` (= 0.5.8 `3d93b1bb434` + `d65c3c76cbd` hybrid off + bump) |
| frozen notes RU / EN | 10 526 / 8 404 | `9e86a97d…` / `84d8a915…` (обновлены дважды в ходе деплоя — финал 17:52) |
| `changelog-cumulative-0581.json` | 222 228 | `9a41aa39…` (35–46 + 53 + 55 + **56**, 1 пункт) |

## Что выполнено
| Шаг | Команда/лог | Результат |
|---|---|---|
| deploy | `deploy_0581.sh` → `deploy_0581.log` | pre-backup чистка удалила pre-057; backup `pre-0581-20261228-174805.tgz` (3.3G); rsync /limes/ + /ladybird/ + root: new std/izzy sha, product `721fb356…`/`7b69b19d…`, latest `26fd554d…` (0.5.8.1/56/1048), changelog `9a41aa39…`, sitemap `99a78596…` (230), root `bb94a67a…` (badge 0.5.8.1); OLD 0.5.8 KEPT; LAB/DOWNLOADS KEPT |
| fix notes | `fix_notes_0581.sh` → `fix_notes_0581.log` | rsync подхватил notes «смешанно» (limes — старый черновик 9 366, ladybird — новый) → точечно перезалиты notes (limes+ladybird) и release-0.5.8.1 RU/EN: remote == staging (`9e86a97d…` 10 526; `e895923a…` 29 141; `5b02b621…` 25 635) |
| GitHub | `create_release_0581.py` → `create_release_0581.log`, `release-0581-result.json` | **v0.5.8.1** id **500534771**, `Limes 0.5.8.1`, stable, latest, **4 ассета** (std/izzy/changelog/public-notes; digests совпали), body 8 201 chars == EN frozen notes; v0.5.8/v0.5.7/v0.5.6 не тронуты |
| mirror | `mirror_0581.py` → `mirror_0581.log`; commit+push | **`823e39b`** → main; ladybird 0.5.8.1/56/1048, release-0.5.8.1 200, release-0.5.8 200 |
| docs | `update_docs_0581.py` → `update_docs_0581.log`; commit+push | **`7af2a5160b3`** → main: README 193 094, CHANGELOG 232 691, notes 10 526/8 404 == frozen, updates/latest.json 5 457 == site, bug_report 0.5.8.1/vc56, config; `?? DESIGN.md` не тронут |
| live-check | `check_live_0581.py --all` → `check_live_0581.log` | **`LIVE LIMES 0.5.8.1 (vc56 std + vc1048 izzy) CHECK OK (+ github/mirror/docs)`** — финальный перепрогон 18:26 (лейбл был `vc55/vc1047` от 0.5.8-шаблона — исправлен; добавлен явный assert meta 0.5.8.1/56/1048; сверки всегда шли по meta: latest 56/1048, izzy sha/size, GH assets, docs) |
| IndexNow | `indexnow_0581.py --send` → `indexnow_0581.log` | 7 URL; api.indexnow.org **200**, yandex.com/indexnow **200** |
| VK | `VK-POST-0581.md` (writer, `vk_post_0581.py --send`) | post **66** https://vk.com/wall-242188499_66 |

## Инциденты (все — в скриптах/процессе, не в live)
- **Notes менялись во время деплоя** (9 366 → 10 054 → 10 526): staging пересобран с финальными frozen (10 526/8 404), после deploy — `fix_notes_0581.sh`; проверено remote sha == staging; GH body/страницы/доки — с финальными notes.
- **Бейдж 0.5.8→0.5.8.1:** префикс-баг повторной сборки (`0.5.8.1.1`) — исправлен regex; root восстановлен из baseline и пересобран (`bb94a67a…`, 66 319).
- **deploy_0581.sh:** guard izzy-sha был от 0.5.8 (`175d00bd…`) → заменён на `9e73dd08…`; preflight OK.
- **check_live_0581:** ожидания от 0.5.8 (GH v0.5.8 sizes 95635039/95634543 → 95648307/95647807; v0.5.7 name `Limes 0.5.7`; docs izzy 1048; bug_report vc56; README sha `54f515e2…`; GH body == EN frozen) → исправлены; финальный прогон зелёный.

## Откат
`~/backups/pre-058-20261228-155652.tgz` (0.5.8, rollback), `pre-0581-20261228-174805.tgz` (до 0.5.8.1); GitHub — удалить v0.5.8.1 (id 500534771); mirror/docs — revert `823e39b` / `7af2a5160b3`; pre-057 удалён (не нужен).
