# SITE-STAGING-0581 — Limes 0.5.8.1 hotfix (vc56 std + vc1048 izzy): ОПУБЛИКОВАНО 28.12.2026 ✅

**Статус: РЕЛИЗ 0.5.8.1 ОПУБЛИКОВАН** (GO владельца «ну лей фикс»; deploy 17:48–18:03, GitHub 18:05–18:06, mirror 18:07, docs 18:07–18:08, live-check 18:15–18:22, IndexNow 18:23; VK post **66** — https://vk.com/wall-242188499_66, writer, 18:17). **`check_live_0581.py --all` → `LIVE LIMES 0.5.8.1 … CHECK OK (+ github/mirror/docs)`**. IndexNow: `api.indexnow.org` **200**, `yandex.com/indexnow` **200** (7 URL). Всё в **`release-058/stage0581/`**; предыдущие отчёты — `SITE-STAGING-058.md`, `SITE-STAGING-057.md`.

**0.5.8.1 = 0.5.8 FINAL + `HYBRID_MAX_REJECTED_RUNS 24 → 0`** (`Services/Compositor/Rust/src/presenting/mod.rs`): hybrid (quad-plan) только для планов **без rejected-ранов**; rejected>0 → oldpath (tiled replay). **FINAL_COMMIT `5ba3b4cf6d1c7cac9555e1b7c9f35e54d91a0863`** = 0.5.8 `3d93b1bb434` + `d65c3c76cbd` (feat/059-hybrid-off) + version bump vc56 / `0.5.8.1`. Состав = 0.5.8 (landscape-fix, «Минимал», W2b, DNS auto-retry, автоскрытие адресной панели 6 с, B3.1/B3.4a/B3.5, rv2off, inline-clip-local, shift/dirty opt-in, upstream 2026.53, present-auto, DNS-шторка, close-all, new-tab, Q1, int32, 0.5.6-пререлиз).

## 1. Финальные APK (TenLux `340eca92…`, aapt2 OK)
| APK | Байт | SHA-256 | badging | сборка |
|---|---:|---|---|---|
| std `limes-0.5.8.1-arm64.apk` ← `Limes-0581-release.apk` | **95 648 527** | `54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766` | vc**56** / `0.5.8.1` | `build-0581-release.log`, 371 с, END 17:39:00 |
| izzy `limes-0.5.8.1-izzy-arm64.apk` ← `Limes-0581-izzy-release.apk` | **95 648 023** | `9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927` | vc**1048** / `0.5.8.1-izzy` (без апдейтера) | `build-0581-izzy.log`, 355 с, END 17:45:38 |

- **Frozen notes writer'а (финал 17:52:02):** `release-0581-notes.ru.md` — **10 526 Б**, sha `9e86a97dcbec3a6e5e0353121c5e969bf52b4ee68415a20f868005c20d92b8e6` (4 H2, 1 таблица); `release-0581-notes.en.md` — **8 404 Б**, sha `84d8a915f67e6c6e55b221ba1e12995c2fc56462d01762c9faba31a0ee55990a`; плейсхолдеры подставлены (включая финальный смоук). VK-POST-0581.md 1 149 Б `3346e106…` (отправлен writer'ом, post 66).
- **QA/смоук:** A/B f0 vs f24 (Moto): wiki en Main_Page **30.6 → 50.8 fps**, tenlux **32.2 → 58.0 fps**; x500 (~102), habr, wiki ru «Россия», Tecno 60 Гц — без изменений. Смоук 0.5.8.1: std (Moto) — wiki en ~50–103 fps (n=2–6: 48.7/103.4), tenlux 57.8–60.4, x500 102.3–103.2, ru «Россия» 78.2, FATAL/ANR 0; izzy — vc1048, tenlux ok (mean 28.5), FATAL/ANR 0. QA 0.5.8/cand15 — x500 105.1, scroll 6/9 good, 0 FATAL/ANR.
- **Frozen notes обновлялись дважды во время деплоя** (9 125→10 054→10 526 Б): финальные 10 526/8 404 подхвачены, staging пересобран и **дозалит после deploy** (`fix_notes_0581.sh`), remote sha == staging.
- **Черновики не используются:** vc55-сборки 0.5.8.1 (`Limes-059-hybridoff.apk` `b121a0ad…`), `Limes-058-candidate16.apk` и пр.

## 2. Live (после деплоя + дозаливки; sha == staging)
| URL/файл | Байт | SHA-256 |
|---|---:|---|
| `/limes/` | 57 850 | `721fb356bcd9fde8b743d3e812f7f8a94923c8ce89effda25b0cc667e7402e60` |
| `/limes/en/` | 50 812 | `7b69b19d58e963ac09256ff1d18f720d89df51fa155dfd50b24c564f789cbe7d` |
| `/limes/release-0.5.8.1/` | 29 141 | `e895923a35b4072cca83bb96f42b87a435ae22962da5e5a5b06b7de9c3ef8fab` |
| `/limes/release-0.5.8.1/en/` | 25 635 | `5b02b621ab1f29ec4f3f3a1260acc35b9dfad75072ad2f3787d8946dd95b5e3e` |
| `limes/latest.json` = `ladybird/latest.json` | 5 457 | `26fd554db530a4b49bd6c00c52ff68064b8bfceaea59ddb7f24336eeb81a2de5` — 0.5.8.1 / vc56 / **izzyVersionCode 1048**, `izzy` объект, stable |
| `limes/changelog.json` = `ladybird/changelog.json` | 222 228 | `9a41aa392cade68c3228c6f782b2b50fffec33434da59e4516970e1734e22944` — **35–46 + 53 + 55 + 56** (56 = 1 пункт: hotfix hybrid 24→0) |
| `limes/public-notes-ru.md` = `ladybird/…` | 10 526 | `9e86a97dcbec3a6e5e0353121c5e969bf52b4ee68415a20f868005c20d92b8e6` |
| `sitemap.xml` | 102 507 | `99a785963ef7238abe3308d87781173d980e7ca067db78f72fac9e12511640a9` — **230** URL (+release-0.5.8.1 RU/EN) |
| `sitemap-index.xml` | 228 | `8939af837dd211756e43da6d2206d145f3ec9a7c284bc08d1e247708a1b4edd0` |
| root `index.html` | 66 319 | `bb94a67a64135e9624a2ac00f742d46f800944d37a1e754b74c882e2eade5bef` — badge **Android 0.5.8.1** |
| APK std/izzy × `limes/download` и `ladybird/download` | 95 648 527 / 95 648 023 | `54f515e2…` / `9e73dd08…` |

- **Baseline-diff (246 → 252):** changed **10** (`index.html`, `limes/index`, `limes/en/index`, latest×2, changelog×2, public-notes×2, sitemap), added **6** (release-0.5.8.1 RU/EN + 4 APK), unchanged **236**, removed 0.
- **Сохранено:** 0.5.8 (`release-0.5.8/` 119 851 `05575aad…` / 97 956 `c8f5e5cb…`; APK std 95648307 `5afe4496…` / izzy 95647807 `175d00bd…`), 0.5.7, 0.5.6, lab (`24dde2cb…`/`c5434fb9…`), живой `downloads.json` (счётчик, 701 Б), старые APK/страницы. Бэкапы сервера: **pre-0581-20261228-174805.tgz** (3.3G, до деплоя) + **pre-058-20261228-155652.tgz** (rollback 0.5.8); pre-057 удалён pre-backup чисткой.

## 3. GitHub / mirror / docs / IndexNow / VK
- **GitHub:** v0.5.8.1 id **500534771**, `Limes 0.5.8.1`, draft=false, prerelease=false, latest=v0.5.8.1; **4 ассета** (std 95 648 527 `54f515e2…`, izzy 95 648 023 `9e73dd08…`, changelog 222 228 `9a41aa39…`, public-notes 10 526 `9e86a97d…`); body 8 201 chars == EN frozen notes; **v0.5.8 (500432876), v0.5.7 (500073389), v0.5.6 — не тронуты**. `release-0581-result.json`.
- **Mirror:** `mirror-git` **`823e39b`** → `ladybird-site` main; ladybird 0.5.8.1/56/1048, release-0.5.8.1 200, release-0.5.8 200 (kept).
- **Docs:** **`7af2a5160b3`** → `ladybird-android` main (7 файлов: README 193 094, CHANGELOG 232 691, `docs/release-notes-0.5.8.1-{ru,en}.md` 10 526/8 404 == frozen, updates/latest.json 5 457 == site, bug_report 0.5.8.1/vc56, config v0.5.8.1); `?? DESIGN.md` не тронут.
- **IndexNow:** `indexnow_0581.py --send` — 7 URL (включая `/limes/release-0.5.8.1/` RU/EN), `api.indexnow.org` 200, `yandex.com/indexnow` 200. **VK:** post 66 (writer).
- **Проверки до деплоя:** `validate_pages_0581.py` → `LOCAL 0.5.8.1 (vc56 std + vc1048 izzy) SITE VALIDATION OK (FINAL)`; Chrome 8/8 overflowX 0 (release 5 H2/1 таблица; product 12 карточек/5 H2); create_release --check (4 ассета, 1/1 пункт), mirror --check, update_docs --check + staging, deploy --preflight-only (230), indexnow dry.

## 4. Инциденты при публикации и как исправлено
1. **Frozen notes дважды обновились во время деплоя** (9 366→10 054→10 526 Б; финальный смоук, потом уточнение цифр по n): deploy rsync стартовал со старым/промежуточным notes и подхватил **смешанное** состояние (limes/public-notes 9 366 `1ba1a1de…`, ladybird/public-notes уже 10 526). → Пересобрал staging с финальными 10 526/8 404 (`validate` OK) и сразу после deploy выполнил **`fix_notes_0581.sh`**: точечно перезалил notes (limes+ladybird) и release-0.5.8.1 RU/EN; remote sha == staging (`9e86a97d…`, `e895923a…`, `5b02b621…`).
2. **Префикс-баг бейджа:** `Android 0.5.8` — префикс `Android 0.5.8.1`; при повторном build `replace` дал `Android 0.5.8.1.1`. → Фикс в `build_limes_0581.py` (regex `(?!\.)` + идемпотентность), root восстановлен из baseline и пересобран.
3. **`deploy_0581.sh`:** забытый guard izzy-sha (остался `175d00bd…` от 0.5.8) → заменил на `9e73dd08401cd45f`; preflight OK. Doп. фиксы: чистка старых бэкапов `pre-05[0-7]` (оставляет pre-058), `grep -c || true`, per-file дозаливка.
4. **`check_live_0581.py`:** ожидания от 0.5.8 (GH v0.5.8 sizes, v0.5.7 name, docs izzy 1047, bug_report vc55, README sha) → поправил на 0.5.8.1 (v0.5.8 std 95648307/izzy 95647807; v0.5.7 name `Limes 0.5.7`; docs 1048; vc56; README `54f515e2…`; GH body == EN frozen notes — 8 201 chars); перепрогон зелёный. **Финальный перепрогон 18:26 VLAT:** исправлен косметический лейбл в строке CHECK OK (был `vc55/vc1047` от 0.5.8-шаблона → теперь печатает из VER/VC/IVC), добавлен явный `chk(VER == "0.5.8.1" and VC == 56 and IVC == 1048, ...)`; сверки шли по meta 0.5.8.1/56/1048 (latest fields, izzy sha/size, GH assets, docs) — **`LIVE LIMES 0.5.8.1 (vc56 std + vc1048 izzy) CHECK OK (+ github/mirror/docs)`**, `check_live_0581.log`.

## 5. Файлы
`release-058/stage0581/`: `site/` (252, FINAL), `backup-live-058/` (246 baseline), `_FINAL`, `_snapshot-sha.tsv`, `_live-sitemap.xml`, `snapshot_live.py`, `make_canon_0581.py` → `cards-0581.json` (12), `changelog-0581.json` (56, 1/1), `changelog-cumulative-0581.json` (222 228), `release_0581_meta.json` (5 671), `SEO-0581.md`, `build_limes_0581.py`, `validate_pages_0581.py` (+log), `chrome_check_0581.py` (+json/log, `chrome-0581-*.png`), `check_live_0581.py`, `indexnow_0581.py`, `release-0581-notes.{ru,en}.md` (frozen), `Limes-0581-release.apk`, `Limes-0581-izzy-release.apk`, `release-0581-result.json`, helper `_*.py`.
`release-058/`: `SITE-STAGING-0581.md`, `RELEASE-0581-PUBLISH.md`, `docs-staging-0581/` (7 файлов + repo/backup), логи: `deploy_0581.log`, `fix_notes_0581.log`, `create_release_0581.log`, `mirror_0581.log`, `update_docs_0581.log`, `check_live_0581.log`, `indexnow_0581.log`, `deploy_0581_preflight.log`, `create_release_0581_check.log`, `mirror_0581_check.log`, `docs_0581_staging_run.log`, `indexnow_0581_pre.log`.
root `release-032/`: `deploy_0581.sh`, `create_release_0581.py`, `mirror_0581.py`, `update_docs_0581.py`.
