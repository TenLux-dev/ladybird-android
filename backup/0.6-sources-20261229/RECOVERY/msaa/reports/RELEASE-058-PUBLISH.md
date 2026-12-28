# RELEASE-058-PUBLISH — Limes 0.5.8 FINAL (vc55 std + vc1047 izzy, commit 3d93b1bb434): runbook ВЫПОЛНЕН ✅ (28.12.2026, 15:56–16:26 VLAT)

**Статус: ОПУБЛИКОВАНО** (GO владельца «Ну тогда выпускай 😏», ~15:56 VLAT). `check_live_058.py --all` → **`LIVE LIMES 0.5.8 (vc55 std + vc1047 izzy) CHECK OK (+ github/mirror/docs)`**. IndexNow: `api.indexnow.org` 200, `yandex.com/indexnow` 202 (7 URL). VK post **65** — https://vk.com/wall-242188499_65 (writer, 16:17; readback ок). Живой 0.5.7/lab/downloads/старые страницы сохранены.
**Фактические результаты:** **deploy** — pre-backup чистка освободила pre-056; `pre-058-20261228-155652.tgz` (3.3G) + pre-057 (rollback) оставлены; remote sha == staging (std `5afe4496…`, izzy `175d00bd…`, product `aa078485…`/`c94f01a3…`, release-0.5.8 `05575aad…`/`c8f5e5cb…`, latest `6424c163…`, changelog `6b683205…`, notes `8d62e171…`, root `580dd17d…`, sitemap 228 `a7a5ddf8…`); OLD 0.5.7 KEPT; LAB/DOWNLOADS KEPT; `deploy_058.log`. **GitHub** — v0.5.8 id **500432876**, 4 ассета, stable, latest; v0.5.7/v0.5.6 kept; `create_release_058.log`, `release-058-result.json`. **Mirror** — `790fa7e` push; ladybird 0.5.8/55/1047; `mirror_058.log`. **Docs** — `d53e22c1fc1` push (7 файлов); `update_docs_058.log`. **Live-check** — `check_live_058.log` OK. **IndexNow** — `indexnow_058.log` (200/202). **Инциденты (мои скрипты, не live):** create_release финальная проверка v0.5.7 ждала старый «UX pre-release» → поправил ожидания на `Limes 0.5.7` (4 ассета, 95635039/95634543), перезапуск идемпотентный → OK; check_live путал каталог notes для docs → поправил, перепрогон зелёный.
Детали/числа — `SITE-STAGING-058.md`.

## 0. Входы
| Файл | Байт | SHA-256 |
|---|---:|---|
| `Limes-058-release.apk` → `limes-0.5.8-arm64.apk` | **95 648 307** | `5afe4496890ca7701e7b6350a62ee82ba83b67b9080939a761464810564f918f` (vc55 / 0.5.8) |
| `Limes-058-izzy-release.apk` → `limes-0.5.8-izzy-arm64.apk` | **95 647 807** | `175d00bd397ee6eabe95f858bd17e753269989ecc122604be3fde8812b8631aa` (vc1047 / 0.5.8-izzy, без апдейтера) |
| FINAL_COMMIT | — | `3d93b1bb434814db66085440b8b3e9e7ec4d1b47` (`feat/058-final-integration`; candidate16 `c645e0cf104` = тот же код) |
| `release-058-notes.ru.md` / `.en.md` (frozen) | 92 462 / 71 288 | `8d62e171…` / `551a06da…` (23 H2, 3 таблицы, плейсхолдеров нет) |
| `changelog-cumulative-058.json` | 219 681 | `6b683205…` (35–46 + 53 + 55) |
| `stage058/release_058_meta.json` | 8 277 | final: 0.5.8/vc55/izzy1047, landscape, Минимал, W2b, DNS-retry, autohide, B3 |
| `VK-POST-058.md` | 2 664 | `e96aab96…` (UTM `limes_058`; writer отправит после live-check) |

**DRAFT-артефакты НЕ использовать:** vc1046 izzy `4d00eec0…`, base `b18bb475…`/`4d00eec0…`, candidate16 `34da3b13…`, scrollbar-minimal `f4cec3bf…`, candidate15.

## 1. Чек-лист публикации (после «выпускай»; ~15–25 мин)
```powershell
cd E:\Workspace\_work\release-032
# 0) read-only
python release-058\stage058\validate_pages_058.py      # LOCAL 0.5.8 (vc55 std + vc1047 izzy) SITE VALIDATION OK (FINAL)
python create_release_058.py --check                   # 4 assets; body 69404; cumulative 219681 6b683205…
python mirror_058.py --check                           # site latest.json OK: 0.5.8 55 5afe4496890c
python update_docs_058.py --check                      # anchors 0.5.7 present, latest 0.5.8 final

# 1) DEPLOY (WSL; ~5–10 мин)
wsl bash -lc "bash /mnt/e/Workspace/_work/release-032/deploy_058.sh 2>&1 | tee /mnt/e/Workspace/_work/release-032/release-058/deploy_058.log"

# 2) GITHUB RELEASE v0.5.8 (stable; 4 ассета)
python create_release_058.py 2>&1 | tee release-058\create_release_058.log      # -> release-058/stage058/release-058-result.json

# 3) MIRROR
python mirror_058.py 2>&1 | tee release-058\mirror_058.log
git -C mirror-git add -A ; git -C mirror-git commit -m "Limes 0.5.8: mirror site pages, manifests, notes (std + izzy)" ; git -C mirror-git push origin HEAD

# 4) DOCS
python update_docs_058.py 2>&1 | tee release-058\update_docs_058.log
git -C "E:\Workspace\work\23-ladybird-android-repo" add README.md CHANGELOG.md updates/latest.json docs/release-notes-0.5.8-ru.md docs/release-notes-0.5.8-en.md .github/ISSUE_TEMPLATE/bug_report.yml .github/ISSUE_TEMPLATE/config.yml
git -C "E:\Workspace\work\23-ladybird-android-repo" commit -m "docs: Limes 0.5.8 release notes, README/CHANGELOG, bug report (vc55, std + izzy)"
git -C "E:\Workspace\work\23-ladybird-android-repo" push origin HEAD
#    ?? DESIGN.md не трогать

# 5) LIVE-CHECK (сайт + GH + mirror + docs)
python release-058\stage058\check_live_058.py --all 2>&1 | tee release-058\check_live_058.log

# 6) INDEXNOW (7 URL; только после live-check)
python release-058\stage058\indexnow_058.py            # dry: 7 URL + key OK
python release-058\stage058\indexnow_058.py --send 2>&1 | tee release-058\indexnow_058.log

# 7) VK: writer -> VK-POST-058.md (UTM; после live-check и «выпускай»)
# 8) Итог; при желании обновить SITE-STAGING-058.md статусом «опубликовано»
```

## 2. Ожидаемые SHA на live после деплоя (== staging)
| Файл | Байт | SHA-256 |
|---|---:|---|
| `limes/index.html` | 54 939 | `aa078485306b20651001a3e3df36a29cceebebe80a3eee4d17a358e2d1d50a35` |
| `limes/en/index.html` | 48 283 | `c94f01a3b8264e789441b16e13ee4db05a0776d2aadf44d5201a4b699cab2801` |
| `limes/release-0.5.8/index.html` | 119 851 | `05575aad9d380082048005000286077b349f45524de73259ac16d430ea7e1bdd` |
| `limes/release-0.5.8/en/index.html` | 97 956 | `c8f5e5cbfabe39154d19dce62f8fe5d7c768fac1dda9969d7111ac56dd530b3e` |
| `limes/latest.json` = `ladybird/latest.json` | 12 846 | `6424c163746524236db1018d8eda0e0205a1e5b34476b6114b17966784173fe8` |
| `limes/changelog.json` = `ladybird/changelog.json` | 219 681 | `6b68320545453fc3e3f6062ae0ec766d69da5dbea5058e02ace15fa0f1c12263` |
| `limes/public-notes-ru.md` = `ladybird/…` | 92 462 | `8d62e171af1894dc6def0af6d35921be76498325570d72bd1e31cc7af4308bd6` |
| `sitemap.xml` | 99 855 (**228**) | `a7a5ddf860d099c1d22337a0cad8f0bb8076b9ffe43763f123745fe1b22de021` |
| `sitemap-index.xml` | 228 | `8939af837dd211756e43da6d2206d145f3ec9a7c284bc08d1e247708a1b4edd0` |
| root `index.html` (badge 0.5.8) | 66 317 | `580dd17d17143abf1fa20679d89e26955f5d96cde02db44198e151d4b3ee67ed` |
| APK std / izzy (× `ladybird/download`) | 95 648 307 / 95 647 807 | `5afe4496…` / `175d00bd…` |
| **не трогать:** `/limes/lab/*`, живой `/limes/downloads.json`, старые APK/страницы 0.5.7→0.4.3, `/en/blog/*`, `/audit/`, `/ladybird/mediacodec/` | — | deploy: `--exclude 'lab/' --exclude 'downloads.json'`, без `--delete` |

## 3. `deploy_058.sh` (новый, из 0.5.7-шаблона с фиксами)
- Preflight: 0.5.8/vc55/1047, sitemap **228**, latest sha std/izzy, `izzyVersionCode 1047`, changelog `"55"`, root badge 0.5.8, live-base files, no placeholders — `--preflight-only` OK.
- Pre-backup cleanup: удаляет старые `pre-04[0-9]-*` и `pre-05[0-6]-*` (оставляет `pre-057` = rollback 0.5.7) — чтобы не упасть по квоте, как в 0.5.7.
- Backup: `~/backups/pre-058-<TS>.tgz` (`limes ladybird index.html sitemap.xml sitemap-index.xml`, без download/).
- Upload: rsync /limes/ (exclude lab, downloads.json, chmod D755/F644, no --delete); legacy /ladybird/ manifests/notes/changelog + APK copies; root index.html/sitemap/sitemap-index.
- Remote verify: `=== REMOTE SHA256 (new 0.5.8) ===`; OLD 0.5.7 pages + APK KEPT; LAB/DOWNLOADS KEPT; sitemap 228. **`grep -c … || true`** (в 0.5.7 был обрыв на `grep -c` под `set -e` — исправлено).
- Rotation: оставляет fresh `pre-058` и `pre-057`; удаляет pre-04x/pre-05[0-6].
- `bash -n` OK; `--preflight-only` OK (`release-058/deploy_058_preflight.log`); НЕ запускался.

## 4. Что изменится в docs / mirror
- **Mirror (`mirror-git` → `TenLux-dev/ladybird-site` main):** product RU/EN, `release-0.5.8/` RU/EN (+`release-0.5.7/` остаётся), `latest.json`, `changelog.json`, `public-notes-ru.md`, root; APK-ссылки → GitHub assets v0.5.8; lab → абсолютный tenlux.tech; ожидается ~10 изменённых + `limes/release-0.5.8/` (как в 0.5.7: `db518c1`).
- **Docs (`23-ladybird-android-repo` → `TenLux-dev/ladybird-android` main, HEAD `c31f878b40a`):** README 187 019 Б, CHANGELOG 226 879 Б, `docs/release-notes-0.5.8-{ru,en}.md` (92 462/71 288; sha == frozen notes), `updates/latest.json` 12 846 == site, bug_report 0.5.8/vc55, config v0.5.8; 7 файлов; реальный репо НЕ изменён (dry-run на `docs-staging-058/repo`; копии — `docs-staging-058/`).

## 5. Откат
- Сайт: `~/backups/pre-057-20261228-081104.tgz` (0.5.7), `pre-058-<TS>.tgz` (до 0.5.8). Новые `limes/release-0.5.8/`, `limes-0.5.8-*.apk` при откате удалить.
- GitHub: удалить v0.5.8 (id из `release-058-result.json`); v0.5.7 (500073389) не трогать. Mirror/docs: `git revert <commit>` + push. IndexNow/VK необратимы.
- Инциденты 0.5.7, учтённые здесь: квота бэкапов (фикс — pre-backup cleanup), `grep -c` под `set -e` (`|| true`), multi-source rsync (не использовать; при обрыве — `finish_deploy_057.sh`/`fix_paths_057.sh` как шаблон), сверка sha после деплоя.

## 6. Проверки (dry-run, всё зелёное)
`validate_pages_058.py` → `LOCAL 0.5.8 (vc55 std + vc1047 izzy) SITE VALIDATION OK (FINAL)`; Chrome 8/8 overflowX 0 (release 24 H2 / 3 tables; product 12 cards / 5 H2); `create_release_058.py --check` OK (4 assets, body 69 404 chars); `mirror_058.py --check` OK; `update_docs_058.py --check` OK + staging-прогон; `deploy_058.sh --preflight-only` OK; `indexnow_058.py` dry OK; `check_live_058.py` py_compile OK (ещё не запускался).
