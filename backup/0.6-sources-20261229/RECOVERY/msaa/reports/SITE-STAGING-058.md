# SITE-STAGING-058 — Limes 0.5.8 (vc55 std + vc1047 izzy): ОПУБЛИКОВАНО 28.12.2026 ✅

**Статус: РЕЛИЗ 0.5.8 ОПУБЛИКОВАН** (GO владельца ~15:56 VLAT; deploy 15:56–16:11, GitHub 16:12–16:14, mirror 16:15, docs 16:15–16:16, live-check 16:16–16:25, IndexNow 16:26; VK post **65** — https://vk.com/wall-242188499_65, writer). **`check_live_058.py --all` → `LIVE LIMES 0.5.8 (vc55 std + vc1047 izzy) CHECK OK (+ github/mirror/docs)`.** IndexNow: `api.indexnow.org` **200**, `yandex.com/indexnow` **202** (7 URL). Live 0.5.7 / lab / downloads / старые страницы сохранены; ничего из 0.5.7 не удалялось. Всё в **`release-058/stage058/`**; отчёт по 0.5.7 — `SITE-STAGING-057.md` / `RELEASE-057-PUBLISH.md` (выполнен).

> **Итог публикации.** **Live:** `/limes/` 200 (54 939 `aa078485…`), `/limes/en/` 200 (48 283 `c94f01a3…`), `release-0.5.8/` 200 (119 851 `05575aad…`) / EN 200 (97 956 `c8f5e5cb…`), latest 0.5.8/vc55/izzy 1047 (12 846 `6424c163…`), changelog 219 681 `6b683205…` (35–46+53+55), notes 92 462 `8d62e171…`, sitemap 228 `a7a5ddf8…`, root badge 0.5.8 `580dd17d…`; std `5afe4496…` / izzy `175d00bd…` — 200, sha совпали (× limes/ladybird download); **OLD 0.5.7 kept** (release-0.5.7 `fe5684b3…`/`43bec039…`, APK `a1f251c4…`/`c74d569f…`), lab (`24dde2cb…`/`c5434fb9…`), `downloads.json` (живой счётчик, 687 Б) — на месте; 0.5.6 / 0.5.5 — 200. **GitHub:** v0.5.8 id **500432876**, `Limes 0.5.8`, draft=false, prerelease=false, latest=v0.5.8, **4 ассета** (std 95 648 307 `5afe4496…`, izzy 95 647 807 `175d00bd…`, changelog 219 681 `6b683205…`, public-notes 92 462 `8d62e171…`; digests совпали), body 69 404 chars == EN notes; v0.5.7 (`Limes 0.5.7`, 4 ассета, 95635039/95634543) и v0.5.6 не тронуты; `release-058/stage058/release-058-result.json`. **Mirror:** `mirror-git` **`790fa7e`** → `TenLux-dev/ladybird-site` main; ladybird 0.5.8/55/1047 (latest), product/en/release-0.5.8 200; release-0.5.7 200. **Docs:** **`d53e22c1fc1`** → `TenLux-dev/ladybird-android` main (7 файлов: README 187 019, CHANGELOG 226 879, notes 92 462/71 288 == frozen, latest 12 846 == site, templates 0.5.8/vc55); `?? DESIGN.md` не тронут. **Бэкапы сервера:** `pre-058-20261228-155652.tgz` (3.3G; до деплоя) + `pre-057-20261228-081104.tgz` (rollback 0.5.7); pre-056 удалён pre-backup чисткой (квота). **Логи:** `release-058/{deploy_058.log, create_release_058.log, mirror_058.log, update_docs_058.log, check_live_058.log, indexnow_058.log}`, `deploy_058_preflight.log`, `create_release_058_check.log`, `mirror_058_check.log`.
> **Инциденты при публикации (оба — в моих скриптах, не в live):** (1) `create_release_058.py` финальная проверка v0.5.7 ждала старый `Limes 0.5.7 — UX pre-release` (остаток 0.5.7-шаблона) → исправил ожидания (name `Limes 0.5.7`, 4 ассета, 95635039/95634543) и перезапустил (идемпотентно: release уже с 4 ассетами, проверка прошла, `saved release-058-result.json`); (2) `check_live_058.py` сравнивал docs-notes с `site/` вместо `stage058/` → поправил, перепрогон зелёный. Deploy прошёл с первого раза (pre-backup чистка освободила pre-056; remote sha == staging; `grep -c || true` сработал).

**0.5.8 FINAL** = 0.5.7-база + **landscape-fix** (auto-FIFO в landscape + recreate swapchain) + **«Минимал»** (третий стиль скроллбара) + **W2b** (wall-time затухание флинга 120) + **DNS auto-retry** (до 3 перезагрузок 1.5/4/8 с) + **автоскрытие адресной панели (6 с)** + **B3.1 Mutex, B3.4a flush, B3.5 AHB stride/clear scaled** (+inline-clip-local).
**FINAL_COMMIT `3d93b1bb434814db66085440b8b3e9e7ec4d1b47`** (ветка `feat/058-final-integration`; candidate16 `c645e0cf104` = тот же код; цепочка `49005c8fa69` → `3f1bde8c9e6` → `35bbe306fc3` → `ce5a57e07b6` → `50c3e0c69fa` → `88d9d7131c0` → `d7fc18e42b5` → `c645e0cf104` → `3d93b1bb434`).

## 1. Финальные APK (TenLux `340eca92…`, aapt2 OK)
| APK | Байт | SHA-256 | badging | сборка |
|---|---:|---|---|---|
| std `limes-0.5.8-arm64.apk` ← `Limes-058-release.apk` | **95 648 307** | `5afe4496890ca7701e7b6350a62ee82ba83b67b9080939a761464810564f918f` | vc**55** / `0.5.8` | `build-release-058-final2.log`, 110 с, END 10:30:25 |
| izzy `limes-0.5.8-izzy-arm64.apk` ← `Limes-058-izzy-release.apk` | **95 647 807** | `175d00bd397ee6eabe95f858bd17e753269989ecc122604be3fde8812b8631aa` | vc**1047** / `0.5.8-izzy` (без встроенного апдейтера, F-Droid) | `build-release-058-izzy2.log`, 108 с, END 10:32:20 |

- **Frozen notes writer'а** (10:37:56): `release-058-notes.ru.md` — **92 462 Б**, sha `8d62e171af1894dc6def0af6d35921be76498325570d72bd1e31cc7af4308bd6` (283 строки, **23 H2**, 3 таблицы); `release-058-notes.en.md` — **71 288 Б**, sha `551a06da620c538111b69ae60c2a7752733642d845fb27556350b2be000812b6` (284 строки, 23 H2, 3 таблицы); плейсхолдеры подставлены. `VK-POST-058.md` 2 664 Б `e96aab96…` (writer отправит после live-check/«выпускай»).
- **QA:** `QA-058-CAND15.md` (Moto, vc55): x500 median **105.1** (3/3 ≥104; 104.8–105.1), fence чист; scroll tenlux **6/9 good** (8.34–8.38; 2 slow + 1 mid — би-модальность Moto), 0 FATAL/ANR. Финальный смоук (`FINAL-RELEASE-058-RESULT.md`): std — wiki 213 → 2 флинга 216.9, auto-hide idle → reveal on page tap; izzy — запуск ок (vc1047/0.5.8-izzy), tenlux 32.9; landscape ок; **FATAL=0**. Tecno: landscape vc55 подтверждён владельцем; «Минимал» пиксельно (cand9, 0 FATAL).
- **Known issues:** Moto — 120 Гц гонка при быстром скролле (обход 60 Гц; 120 Гц на G76); «воблинг» на Tecno (minor); в landscape fps ниже (не оптимизировали); tiled/replay pre-existing; Q1 цель ≤35–40 не взята; p4 2/5 — 85–86. Не вошло: фикс 120 Гц, Q2 sort, extras, 03fb, dbd, ASurface, полная JIT-волна; B3.2/B3.3/B3.4b/6A.
- **Черновики не используются:** vc1046 izzy `4d00eec0…` (DONT-USE), base `b18bb475…`/`4d00eec0…` (`Limes-058-base-*.apk`), `Limes-058-candidate16.apk` (`34da3b13…`), `Limes-058-scrollbar-minimal.apk` (`f4cec3bf…`), candidate15. В staging/каноне — только финальные sha.

## 2. Staging (`release-058/stage058/site`, 250 файлов, 388 862 028 Б; снапшот live-0.5.7 + правки)
| Файл | Байт | SHA-256 |
|---|---:|---|
| `limes/index.html` | 54 939 | `aa078485306b20651001a3e3df36a29cceebebe80a3eee4d17a358e2d1d50a35` |
| `limes/en/index.html` | 48 283 | `c94f01a3b8264e789441b16e13ee4db05a0776d2aadf44d5201a4b699cab2801` |
| `limes/release-0.5.8/index.html` | 119 851 | `05575aad9d380082048005000286077b349f45524de73259ac16d430ea7e1bdd` |
| `limes/release-0.5.8/en/index.html` | 97 956 | `c8f5e5cbfabe39154d19dce62f8fe5d7c768fac1dda9969d7111ac56dd530b3e` |
| `limes/latest.json` = `ladybird/latest.json` | 12 846 | `6424c163746524236db1018d8eda0e0205a1e5b34476b6114b17966784173fe8` |
| `limes/changelog.json` = `ladybird/changelog.json` | 219 681 | `6b68320545453fc3e3f6062ae0ec766d69da5dbea5058e02ace15fa0f1c12263` |
| `limes/public-notes-ru.md` = `ladybird/public-notes-ru.md` | 92 462 | `8d62e171af1894dc6def0af6d35921be76498325570d72bd1e31cc7af4308bd6` |
| `sitemap.xml` | 99 855 | `a7a5ddf860d099c1d22337a0cad8f0bb8076b9ffe43763f123745fe1b22de021` |
| `sitemap-index.xml` | 228 | `8939af837dd211756e43da6d2206d145f3ec9a7c284bc08d1e247708a1b4edd0` |
| root `index.html` | 66 317 | `580dd17d17143abf1fa20679d89e26955f5d96cde02db44198e151d4b3ee67ed` |
| `limes/download/limes-0.5.8-arm64.apk` ×2 (ladybird copy) | 95 648 307 | `5afe4496…` |
| `limes/download/limes-0.5.8-izzy-arm64.apk` ×2 (ladybird copy) | 95 647 807 | `175d00bd…` |

- **Product 0.5.8 RU/EN:** 5 H2, **12 карточек** (6+6), FAQ 6 == FAQPage, JSON-LD; H1-sub «landscape починен на Tecno, плюс rv2off на G57 и фикс wiki»; title 52 / desc 146 (EN 142); карточки: landscape, rv2off, inline-clip, Classic+«Минимал», W2b, shift/dirty opt-in, upstream+present-auto+x500, DNS auto-retry+автоскрытие, close-all/Q1/int32, B3 reliability, known issues/QA, scope.
- **Release 0.5.8 RU/EN:** H1/H2 = frozen notes (24 H2 на странице = 23 из notes + «Файлы и проверка»; 3 таблицы; Article+BreadcrumbList; архивы 0.5.7 / 0.5.6 / 0.5.5; файлы: std + izzy + sha; ссылки GitHub v0.5.8, lab, audit).
- **latest.json:** 0.5.8 / vc55 / **izzyVersionCode 1047**; `izzy` объект (url/mirrors/size/sha256); stable (без prerelease/plannedStable); `changelog` 10/10; `notes` = короткая сводка.
- **changelog.json:** **35–46 + 53 + 55** (53, 35–46 == live 0.5.7 байт-в-байт; 55 = 10 пунктов: intro, landscape, «Минимал», W2b, DNS auto-retry+autohide, B3, база 0.5.7, QA, known issues, upgrade).
- **sitemap:** 226 → **228** (+release-0.5.8 RU/EN, hreflang, lastmod 2026-12-28); lab и все прежние URL сохранены. **root badge:** Android 0.5.7 → **0.5.8** (diff только бейдж).
- **Baseline-diff (244 → 250):** changed **10** (`index.html`, `limes/index.html`, `limes/en/index.html`, `limes/latest.json`, `ladybird/latest.json`, `limes/changelog.json`, `ladybird/changelog.json`, `limes/public-notes-ru.md`, `ladybird/public-notes-ru.md`, `sitemap.xml`), added **6** (release-0.5.8 RU/EN + 4 APK), unchanged **234**, removed 0.

## 3. Проверки (dry-run)
- **`validate_pages_058.py`** → **`LOCAL 0.5.8 (vc55 std + vc1047 izzy) SITE VALIDATION OK (FINAL)`** (`validate_pages_058.log`): HTML-баланс, SEO, H1==notes, 22 H2 из notes, 12 карточек, FAQ 6, notes==site (subst), latest, changelog 35–46+53+55, APK sha ×4, sitemap 228, baseline-diff, placeholders 0.
- **Chrome** (`chrome_check_058.py`, headless 390×844 + 1440×900): **8/8 overflowX 0**, 0 элементов за краем; release RU/EN scrollH 51280/49902 (390) и 24334/23766 (1440), h1 32/44, main 390/1000, h2 24, tables 3; product RU/EN scrollH 8703/8613 и 4995/4866, cards 12; скрины `chrome-058-*.png`, `chrome_check_058.{json,log}`.
- **`deploy_058.sh`:** `bash -n` OK; **`--preflight-only` OK** (`deploy_058_preflight.log`): 0.5.8/vc55/1047, sitemap 228, latest sha std/izzy OK, live-base files, no placeholders. В скрипте: pre-backup очистка старых `pre-04x`/`pre-05[0-6]` (оставляет `pre-057` rollback 0.5.7) для квоты; `grep -c … || true`; backup `pre-058-<TS>.tgz`; rsync /limes/ (exclude lab/downloads, без --delete), legacy /ladybird/, root; проверки REMOTE SHA (новые + OLD 0.5.7 KEPT + LAB/DOWNLOADS KEPT + sitemap 228); ротация: остаются **pre-057** и fresh **pre-058**.
- **`create_release_058.py --check` OK** (`create_release_058_check.log`): 4 ассета (changelog.cumulative **219 681 `6b683205…`**, public-notes 92 462, std 95 648 307 `5afe4496…`, izzy 95 647 807 `175d00bd…`), EN body 69 404 chars, tag `v0.5.8`, name `Limes 0.5.8`, stable; history 35–46,53 == live; guard против draft; v0.5.7 не тронет.
- **`mirror_058.py --check` OK** (`mirror_058_check.log`): `site latest.json OK: 0.5.8 55 5afe4496890c`.
- **`update_docs_058.py --check` OK**; staging-прогон: `docs-staging-058/` (7 файлов) — **README 187 019 Б**, **CHANGELOG 226 879 Б**, `docs/release-notes-0.5.8-{ru,en}.md` 92 462/71 288 (sha == frozen notes), `updates/latest.json` 12 846 == site, bug_report 0.5.8/vc55, config v0.5.8; реальный docs-репо НЕ изменён (`c31f878b40a`, только `?? DESIGN.md`); `docs_058_staging_run.log`.
- **`indexnow_058.py` dry-run OK** (`indexnow_058_pre.log`): 7 URL + key OK; `--send` НЕ запускался.
- **`check_live_058.py`** — адаптирован (0.5.8/55/1047, 4 ассета, cand15, docs/mirror), `py_compile` OK; НЕ запускался (на live ещё 0.5.7).

## 4. Что выполнено после «выпускай» (15:56–16:26; см. блок выше)
1. `wsl bash -lc "bash .../deploy_058.sh 2>&1 | tee .../release-058/deploy_058.log"` (~5–10 мин; при обрыве — см. §5).
2. `python create_release_058.py` → `release-058/stage058/release-058-result.json` (4 ассета; ~2 мин).
3. `python mirror_058.py` → `git -C mirror-git add -A && commit && push origin HEAD` (mirror-git → `ladybird-site` main; ожидается ~10 файлов + `limes/release-0.5.8/`).
4. `python update_docs_058.py` → `git add` 7 файлов + commit + push (`ladybird-android` main; `?? DESIGN.md` не трогать).
5. `python release-058/stage058/check_live_058.py --all` → `LIVE LIMES 0.5.8 … CHECK OK (+ github/mirror/docs)`.
6. `python release-058/stage058/indexnow_058.py --send` (7 URL: `/`, `/limes/`, `/limes/en/`, `/limes/release-0.5.8/`, `/limes/release-0.5.8/en/`, blog, `/audit/?lang=en`).
7. Сказать writer'у «VK можно» → `VK-POST-058.md` (UTM `limes_058`) + read-back.
8. Отчёт/итог; при желании обновить `SITE-STAGING-058.md` статусом «опубликовано».

## 5. Риски / инциденты 0.5.7 (учтено в 0.5.8)
- **Квота бэкапов:** в 0.5.7 pre-057 бэкап упал по квоте → в `deploy_058.sh` перед бэкапом удаляются старые `pre-04x`/`pre-05[0-6]` (pre-057 rollback сохраняется). Если снова упадёт — удалить `pre-056`/частичный файл вручную, повторить.
- **`grep -c` под `set -e`:** remote-проверки теперь с `|| true`; но если скрипт всё же оборвётся после /limes/-rsync — дозалить корень/sitemap/per-file rsync (шаблон: `release-058/finish_deploy_057.sh`, `fix_paths_057.sh`), сверить sha.
- **Multi-source rsync:** не заливать несколько файлов из разных подпапок в `$ROOT/limes/` (сплющивает) — только directory-sync или по одному файлу.
- **Порядок:** GitHub → mirror → docs → live-check → IndexNow → VK. v0.5.7 (id 500073389) не трогать; `latest.json`/анонсы 0.5.8 — только после деплоя.
- **Откат:** `~/backups/pre-057-20261228-081104.tgz` (0.5.7) / `pre-058-<TS>.tgz`; GitHub — удалить v0.5.8; mirror/docs — revert коммитов; IndexNow/VK необратимы.

## 6. Файлы (`release-058/stage058/` + root)
`stage058/`: `site/` (250, FINAL), `backup-live-057/` (243 + `_before-sha-all.tsv` 244), `_FINAL`, `_snapshot-sha.tsv`, `_live-sitemap.xml`, `snapshot_live.py`, `make_canon_058.py` → `cards-058.json` (12), `changelog-058.json` (55, 10/10), `changelog-cumulative-058.json` (219 681), `release_058_meta.json`, `SEO-058.md`; `build_limes_058.py`; `validate_pages_058.py` (+log); `chrome_check_058.py` (+log/json, `chrome-058-*.png`); `check_live_058.py`; `indexnow_058.py` (+pre log); `release-058-notes.{ru,en}.md` (frozen, 92 462/71 288); `Limes-058-release.apk`, `Limes-058-izzy-release.apk`; `DRAFT-APKS.txt`/`IZZY-PLACEHOLDER.txt` (устарели — см. `_FINAL`), helper-скрипты `_*.py`.
`release-058/`: `SITE-STAGING-058.md`, `RELEASE-058-PUBLISH.md`, `VK-POST-058.md`, `docs-staging-058/` (7 + repo/backup), `docs_058_staging_run.log`, `deploy_058_preflight.log`, `create_release_058_check.log`, `mirror_058_check.log`, `indexnow_058_pre.log`, `FINAL-RELEASE-058-RESULT.md`, `QA-058-CAND15.md`, `SCROLLBAR-MINIMAL-RESULT.md`, `LANDSCAPE-FIX-RESULT.md`, `FINAL-RELEASE-058-CHECKLIST.md`; `release-058-notes.*.md`, `Limes-058-release.apk`, `Limes-058-izzy-release.apk`, `Limes-058-vc1047-izzy.apk`.
root `release-032/`: `deploy_058.sh`, `create_release_058.py`, `mirror_058.py`, `update_docs_058.py` (+ их 057-версии — для 0.5.7).
