# RELEASE-0581-DRAFT — 0.5.8.1 hotfix: опубликован (VK post 66)

**Статус на 28.12.2026 18:25 VLAT:** ✅ **0.5.8.1 ОПУБЛИКОВАН; live-check site-release ЗЕЛЁНЫЙ** (`LIVE LIMES 0.5.8.1 … CHECK OK (+ github/mirror/docs)`; 4 прежних пункта были ожиданиями чекера — исправлены: GH v0.5.8 sizes, v0.5.7 name, docs 1047→1048, bug_report vc55→56; README sha 54f515e2); IndexNow: 7 URL, api 200 / yandex 200; VK 66 подтверждён финалом; отчёты `SITE-STAGING-0581.md`, `RELEASE-0581-PUBLISH.md`; frozen notes 10 526/8 404 на live (notes/страницы/GH body/docs). GO владельца «ну лей фикс»; deploy 17:48–18:03:59 (`LIMES 0.5.8.1 DEPLOY DONE`); `fix_notes_0581` 18:04:12 (дозалиты обновлённые notes/страницы); live: `release-0.5.8.1/` RU 200 (29 141 Б) / EN 200 (25 635 Б); `latest.json` = **0.5.8.1 / vc56 / izzy 1048**; sha std `54f515e2…` (95 648 527 Б), izzy `9e73dd08…` (95 648 023 Б); `public-notes-ru.md` live = 10 526 Б sha `9e86a97d…` (= frozen); GitHub `v0.5.8.1` — 4 ассета (id 500534771: changelog 222 228, std, izzy, public-notes 10 526); mirror → 0.5.8.1/56/1048; docs `release-notes-0.5.8.1-{ru,en}.md` == frozen (10 526/8 404). **VK-пост опубликован 18:17:** `wall.post` → **post_id 66**, **https://vk.com/wall-242188499_66**; readback — публичная страница vk.ru/wall-242188499_66, 3 абзаца 1:1 с `VK-POST-0581.md`; `vk_post_0581_result.json`, `vk_post_0581_readback.json`.

## Комплект (frozen, release-058/)

| Файл | Размер | SHA-256 | Примечание |
|---|---:|---|---|
| `release-0581-notes.ru.md` | **10 526 Б** | `9e86a97dcbec3a6e5e0353121c5e969bf52b4ee68415a20f868005c20d92b8e6` | 4 H2, 1 таблица, плейсхолдеров нет |
| `release-0581-notes.en.md` | **8 404 Б** | `84d8a915f67e6c6e55b221ba1e12995c2fc56462d01762c9faba31a0ee55990a` | то же |
| `VK-POST-0581.md` | **1 149 Б** | `3346e1063d57d974b05431fe0659494bcc470c6cf3b7e943920f954d029d9afb` | 3 абзаца, 1 ссылка UTM `limes_0581`; опубликован |
| `vk_post_0581.py` | — | — | `--send` выполнен (live-check внутри OK) |
| `RELEASE-0581-DRAFT.md` | этот файл | — | — |

## Артефакты 0.5.8.1

| | STD | IZZY |
|---|---|---|
| APK | `Limes-0581-release.apk` → `limes-0.5.8.1-arm64.apk` | `Limes-0581-izzy-release.apk` → `limes-0.5.8.1-izzy-arm64.apk` |
| Размер | **95 648 527 Б** | **95 648 023 Б** |
| SHA-256 | **`54f515e2b0b50b39edfa95a59397ae845681325b25586e4d8639b3723e9f2766`** | **`9e73dd08401cd45fc3ba37bc219234a975ac849607ae995de20b2a588b13b927`** |
| Badging | vc **56** / `0.5.8.1` | vc **1048** / `0.5.8.1-izzy` |
| Подпись | TenLux `340eca92…` | TenLux `340eca92…` |
| Коммит | `5ba3b4cf6d1c7cac9555e1b7c9f35e54d91a0863` (`feat/059-hybrid-off`; = 0.5.8-финал `3d93b1bb434` + 1 строка `HYBRID_MAX_REJECTED_RUNS 24→0` + release-bump; без diag/гейтов) | тот же |
| Логи | `build-0581-release.log` (371 с) | `build-0581-izzy.log` (355 с) |

## Суть hotfix

- 1 строка: `presenting/mod.rs` `HYBRID_MAX_REJECTED_RUNS: usize = 24 → 0`: hybrid (quad-plan) только для планов **без rejected-ранов**; rejected>0 → oldpath.
- A/B Moto 120 Гц: wiki en 30.6→**50.8** fps (n=6), tenlux 32.2→**58.0** (n=6); x500 101.3→102.2 (план None — draw-canvas; hybrid не участвует), habr oldpath, ru «Россия» oldpath (rejected 52–53), Tecno 60 Гц 0-vs-24 без разницы (rv2off; wiki 57.7→56.2, tenlux 52.5→51.6).
- Финальный смоук (Moto; q4-jit + msaa): wiki en oldpath **~50–103 fps** (n=2–6: 48.7 / 103.4; контент/окно), tenlux **57.8–60.4** (n=1–15), x500 **102.3–103.2** (n=20–21), ru «Россия» 78.2; FATAL=0, ANR=0. izzy vc1048: install -r → tenlux launch ok (mean 28.5), FATAL/ANR=0.
- Состав = 0.5.8 (0.5.7-база + landscape + «Минимал» + W2b + DNS-auto-retry + автоскрытие панели + B3.1/B3.4a/B3.5); установка поверх 0.5.8; known issues те же; полного QA на 0.5.8.1 нет.

## Примечания

- **Правки notes:** 17:32 черновик (9 125/7 208) → 17:49 финальный смоук (10 054/8 061) → **17:52 уточнение цифр по msaa/q4-jit (10 526/8 404 — frozen)**. Staging был пересобран site-release под 10 526 до завершения rsync; после deploy `fix_notes_0581.sh` дозалил notes + release-страницы RU/EN (18:04:12) — live `public-notes-ru.md` = 10 526 `9e86a97d…`, страницы RU 29 141 / EN 25 635.
- `check_live_0581.log` site-release сначала (18:10:56, 18:15:21) показывал `PROBLEMS (4)`: `GH v0.5.8 changed` / `GH v0.5.7 name changed` / `docs updates/latest.json missing izzyVersionCode 1047` / `docs bug_report not 0.5.8.1/vc55` — **это были ожидания чекера/доков, не live-страница** (site-release: GH v0.5.8 sizes, v0.5.7 name, docs 1047→1048, bug_report vc55→56; README sha 54f515e2). Исправлено, перепрогон **OK**: `LIVE LIMES 0.5.8.1 … CHECK OK (+ github/mirror/docs)`; IndexNow 7 URL (api 200 / yandex 200); VK 66 подтверждён финалом; frozen notes 10 526/8 404 — на live (notes/страницы/GH body/docs).
- 0.5.7 — VK 64; 0.5.8 — VK 65; 0.5.8.1 — VK 66.
