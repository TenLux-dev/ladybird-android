# 059-SECURITY-PICKS-RESULT — 0.5.9 security/stability picks (q4-jit-dev, task-243)

**Дата:** 28.12.2026 19:49–20:15 VLAT. Ветка **`feat/059-security-picks`** от `5ba3b4cf6d1` (0.5.8.1). **APK `Limes-059-secpicks.apk`** — **95 651 035 Б**, sha256 **`96b66af582121f3720c5c0157ea1c9e0a8f3f7ce45eb62e7c5ebfdfb19a7aede`**, vc56 / `0.5.9-secpicks`, коммит **`f6bcc94c40f5`** (`build-059-secpicks.log`, 423 с, OK). Изменения — только два upstream cherry-pick + versionName; default-поведение иначе не менялось.

## 1. Presence-чек (все 10 приоритетных PR из 2026.52.1)

GitHub API `pulls/<N>` → `merge_commit_sha` (`presence-059-api.json`), затем в `/root/lb-b2`: `git cat-file -e <sha>^{commit}` + `git merge-base --is-ancestor <sha> 5ba3b4cf6d1`.

| PR | merge-sha | в 0.5.8.1? | commit subject |
|---|---|---|---|
| #20512 | `408f8c355c8c…` | нет | LibWebView: Show a page’s own URL while it holds up a load |
| #20442 | `8a047dcb9ac6…` | нет | LibWebView: Don’t let web pages open the browser’s own pages |
| #20350 | `d25b083439d6…` | нет | UI/Qt: Leave fullscreen when a page asks the user something |
| #20378 | `aea78930c382…` | нет | LibHTTP+LibWeb+LibWebView: Apply HSTS to names with a trailing dot |
| #19920 | `55b30e6742aa…` | нет | LibFetch: Never use the URL of an extension as a referrer |
| #20439 | `e49a769a5845…` | нет | LibWeb+LibWebView+WebContent: Look up blobs only for their own origin |
| #20523 | `40e2b8c35b30…` | нет | LibWebView: Keep popups out of processes that have hosted other sites |
| #20357 | `ccfa4e09fa60…` | нет | LibFetch: Don’t let cosmetic filter rules load anything |
| #19791 | `533f67bb56dc…` | нет (объекта нет в БД — ABSENT) | LibWeb: Don’t run script while visiting a sheet’s @font-face rules |
| #19971 | `a42613450001…` | нет | LibWebView: Don’t send input to a page whose process is gone |

**Итог: «уже есть» — 0 из 10.** 9 объектов в БД есть (затянуты с upstream), но ни один не ancestor `5ba3b4cf6d1`; #19791 — объекта нет вовсе. → все 10 не внедрены в 0.5.8.1.

## 2. Выбранные и применённые пики (оба — CLEAN cherry-pick, без конфликтов)

| # | PR | коммит | файлы | зачем |
|---|---|---|---|---|
| 1 | **#19920** | `d90fa31f3c6c` | `Libraries/LibFetch/ReferrerPolicy/AbstractOperations.cpp` (+6) + тесты `Tests/LibWeb/Extensions/referrer/*` | security/privacy: URL расширения никогда не уходит как Referer |
| 2 | **#20378** | `0a57ea0c1280` | `Libraries/LibHTTP/HSTS/ParsedHSTSPolicy.{cpp,h}`, `Libraries/LibWeb/Loader/ResourceLoader.cpp`, `Libraries/LibWebView/{FetchController.cpp,HSTSStore.cpp}`, тесты `Tests/LibWeb/Text/.../HSTS/*`, `Tests/LibWebView/TestHSTSStore.cpp` | security: HSTS применяется к именам с trailing dot (`example.com.`) — закрывает обход HSTS через точку в конце имени |
| 3 | versionName | `f6bcc94c40f5` | `UI/Android/build.gradle.kts` | `0.5.9-secpicks`, vc56 (тест-метка) |

**Отклонено:** #20357 — конфликт в `Libraries/LibFetch/ContentBlocker/Rust/src/lib.rs` (наш форк ContentBlocker) + `Tests/LibWeb/TestConfig.ini` → ручной порт, вне S-таймбокса. Не брали: #20350 (Qt UI — не наш Android шелл), #20512/#20442 (LibWebView — наш форк, выше конфликт-риск), #20439/#20523 (blob origin, многофайловый), #19791 (ABSENT), #19971 (LibWebView multi-process, риск).

## 3. Гейты

**Сделано (Tecno KL7, `Limes-059-secpicks.apk`, ~20:09–20:12, `dirtydom/secpicks-tecno-*`):**
- install OK (vc56 → `0.5.9-secpicks`), холодный старт.
- Сценарий: `https://tenlux.tech/limes/release-0.5.5/` (12 с) → `https://github.com/` (10 с) → **`http://github.com./`** (10 с; trailing dot). Страница загрузилась/отрисовалась (screenshot mean 208.5/std 87.7; в logcat грузятся `https://github.githubassets.com/...` — GitHub-страница), **FATAL 0, ANR 0**, crash buffer пуст.
- Настройки Tecno не трогались: user=0/accel=1, stayon=7/timeout=1800000, tran=120/peak=120/min=60; возвращён **финал 0.5.8.1 vc56**, flags только `gpu-compositor-active`, unlocked, tenlux, crash 0.
- **Примечание:** навигация на `http://github.com./` дошла до GitHub (HTTPS-ассеты, страница отрисована), 0 крашей. Прямое доказательство «апгрейд сделан именно HSTS-фиксом, а не 301 сервера» на устройстве не изолировано (нужен host-тест/лог HSTS-стора); поведение #20378 покрывается upstream-тестами `TestHSTSStore` / `hsts-upgrade`, которые в Android-сборке не запускаются (host test runner не собирается). Аналогично #19920: на Android UI нет установки расширений → сценарий extension-referrer на устройстве не воспроизводится; фикс проверен компиляцией/чистым cherry-pick + отсутствием регрессий.

**Не снято на момент отчёта (остаётся):**
- **13 стр** (`qa-055/picks_qa.py tests <label>`, 744 pass/0 fail) на **0.5.8.1** — q4-qa прогнала на Tecno: **744/0, 0 crash** (`QA-0581-PAGES13.md`). **На secpicks — НЕ прогнано** (Moto была у msaa под M3; q4-qa ждёт «Moto free», харнесс Moto-специфичный; Tecno-вариант `picks_qa_tecno.py` есть — можно прогнать на Tecno, если дать окно ~70 с).
- **x500 ≤105.1 FENCE** и **wiki fast-scroll** — не перемерялись на secpicks (Moto занята M3; нужен `ux-scroll/serve.py` на 8097 + scroll_probe; 0.5.8.1-база: x500 median 104.8, wiki fast 8.33–8.34/p95 8.47–8.54 — `QA-0581-FINAL.md`).
- Upstream unit-тесты HSTS/extension — host-раннер в Android-сборке отсутствует.

## 4. Вывод / рекомендация
- Оба пика — **низкий риск, чистые cherry-pick, security/privacy-эффект**: #19920 (Referer расширения) и #20378 (HSTS trailing dot). Рекомендую **взять в 0.5.9** (либо #20378 как основной security-fix, #19920 — как безопасный бонус).
- Перед выпуском: добить на Moto/Tecno (по освобождении) — 13 стр на secpicks (q4-qa), x500 FENCE, wiki fast-scroll; при желании — Tecno-прогон 13 стр на secpicks. Отчёт проекта: `059-SECURITY-PICKS-RESULT.md` (этот файл), presence — `059-SECURITY-PICKS-PRESENCE.md`, API — `presence-059-api.json`.
- Ветка: `feat/059-security-picks` @ `f6bcc94c40f5`; коммиты `d90fa31f3c6c` (#19920), `0a57ea0c1280` (#20378), `f6bcc94c40f5` (versionName). lb-msaa clean (`feat/057-candidate`).

---

## 5. Добор гейтов на Tecno (secpicks, 20:11–20:30) — x500, wiki fast-scroll (+13 стр от q4-qa)

**Устройство:** Tecno KL7 (60 Гц, Mali-G57), APK `Limes-059-secpicks.apk` (vc56/`0.5.9-secpicks`, sha `96b66af5…f19a7aede`), установлен поверх финала 0.5.8.1; настройки не менялись. Сырые логи: `dirtydom/secpicks-tecno/*`.

### x500 (`http://127.0.0.1:8091/webgl3d.html?n=500`, media-test, `q4-qa` `qa-055/server.py` на 8091; LBSwap fps, окно 20 с; скрипт `cand058/secpicks_x500_tecno.py`)
- **run1:** n=20 окон, **median 59.6 fps** (mean 59.3, lo 57.5, hi 60.6); `WEBGL-FENCE: stats`: created=2225, gpu_waits=2160, cpu_waits=0, **timeouts=0, fallbacks=0, create_failures=0, dup_failures=0, sem_import_failures=0, gpu_wait_failures=0**; bad_lines=0 → **FENCE чист, 0 крашей**. (Tecno 60 Гц: потолок ~60 fps; 59.6 — в норме. Гейт «x500 ≤105.1» — это Moto 120 Гц; на Tecno мерили фактические 60 Гц.)
- **run2:** n=1 (0.6 fps) — **перебит**: в это же окно q4-qa запустила 13-стр. прогон на Tecno (`ta-lazybuf-sem`); в зачёт не идёт (не регрессия). run1 валиден.

### wiki fast-scroll (`perf/scroll_probe.py`, локальная wiki-copy `http://127.0.0.1:8137/en.wikipedia.org/wiki/The_X-Files.html`, SurfaceFlinger latency, 2 rep)
- rep1: frames 126, **median 16.77 мс**, p95 16.93, max 33.54, jank15 2.4%, **62.4 fps**; rep2: frames 126, median 16.77, p95 18.20, max 33.55, jank15 2.4%, 62.4 fps; SUMMARY: median 16.77, p95 17.56, p99 33.32, jank15 2.4%, jank20 2.0%, missed_vsync 3. → на 60-Гц Tecno — ровный кадр (16.77 мс ≈ период), без регрессий. (Для сравнения: 0.5.8.1 Moto 120 Гц wiki fast-scroll 8.33–8.34 мс / p95 8.47–8.54 / jank 1.6–2.4% — `QA-0581-FINAL.md`; на Moto secpicks не перемерялось.)

### 13 стр на secpicks (Tecno; q4-qa `picks_qa_tecno.py tests secpicks…`)
- 0.5.8.1 (Tecno, 20:05): **744 pass / 0 fail, 0 crash** (`QA-0581-PAGES13.md`).
- secpicks (первый заход): 12/13 — `ta-lazybuf-sem` = null (wait 45.1 c), т.к. мой x500 (`secpicks-t2`) перебил страницу в 20:12:18; остальные 12 — pass (r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37), crash 0 → **не регрессия, а накладка стенда**.
- **перезапуск на secpicks (`tests secpicks2`) — q4-qa, после «Tecno free»**: результат впишется сюда по её сообщению / в `qa-055/tests-secpicks2.json` (+ `release-056/ux-upstream/qa/`).

---

## 6. Финал гейтов (20:15–20:45) — 13 стр на secpicks: 744/0; итог task-243

### 13 стр на secpicks (Tecno, q4-qa `picks_qa_tecno.py`)
- **secpicks3 (20:17:29) — 13/13 PASS: 744 pass / 0 fail, crash 0** (`qa-055/tests_secpicks3_tecno.out`, `tests-secpicks3.json`): r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, ta-lazybuf-sem 66, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37 — как на 0.5.8.1 (744/0), wait ~0.3 c, crash 0 → **регрессий нет**.
- secpicks2 (20:15:35): 12/13 — `r27remove: null wait=40.1s` (страница тяжёлая/долгая на Tecno: прямой повтор `r27-remove-test` → 37/0 в 20:15:57 и 20:16:25; в secpicks3 — 0.3 c), остальные pass; итоговый чистый прогон — secpicks3. Детали и разбор: `QA-059-SECPICKS-PAGES13.md` (q4-qa; там же 13 стр на 0.5.8.1). Tecno после прогона возвращена на финал 0.5.8.1 vc56 clean (20:17:30) и передана msaa под M3-поворот; reverse 8091 снят.
- secpicks (первый, 20:12): 12/13 — `ta-lazybuf-sem: null` из-за моего x500 (`secpicks-t2`), не регрессия.

### Доп. попытка на Moto (не в зачёт)
- Moto после msaa была free, но **спала** (stayon off): мой x500-прогон дал n=0 (LBSwap не пишется), scroll_probe — `layer not found`; install/restore ок, 0 крашей. **Данные не в зачёт** (не регрессия — устройство не рендерило). Moto возвращена на **финал 0.5.8.1 vc56 clean** (gpu-compositor-active only, unlocked, tenlux, stayon 0/60000, crash 0), сервер 8137 остановлен, reverse 8137/8091 сняты. Moto-специфичные x500 ≤105.1 / wiki 8.33 мс на secpicks не перемерялись (Tecno-данные — выше).

### Итоговая таблица гейтов task-243
| гейт | результат |
|---|---|
| presence 10 PR | **0/10 «уже есть»** (9 объектов в БД, не ancestors `5ba3b4cf6d1`; #19791 ABSENT) |
| cherry-pick | **#19920 → `d90fa31f3c6c` CLEAN**, **#20378 → `0a57ea0c1280` CLEAN**; versionName `f6bcc94c40f5` |
| сборка | **OK** 423 с: `Limes-059-secpicks.apk` 95 651 035 Б, sha256 `96b66af582121f3720c5c0157ea1c9e0a8f3f7ce45eb62e7c5ebfdfb19a7aede`, vc56/`0.5.9-secpicks` |
| **13 стр** | **744 pass / 0 fail, 0 crash** на secpicks (Tecno, secpicks3), как на 0.5.8.1 |
| **x500** | Tecno secpicks: **median 59.6 fps** (57.5–60.6, n=20), **FENCE чист**: created 2225 / gpu_waits 2160 / timeouts 0 / fallbacks 0 / failures 0; bad=0. (Tecno 60 Гц; Moto-порог ≤105.1 — не перемерялся на secpicks.) |
| **wiki fast-scroll** | Tecno secpicks: median **16.77 мс** (2 rep: p95 16.93/18.20, jank15 2.4%, 62.4 fps) — ровный кадр 60 Гц, без регрессий. |
| **0 FATAL/ANR** | **0** (Tecno smoke + x500 + wiki + 13 стр; crash 0) |
| функциональные сценарии | #20378: `http://github.com./` (trailing dot) → страница GitHub отрисована (HTTPS-ассеты), 0 крашей; прямое доказательство «именно HSTS-апгрейд» на устройстве не изолировано (host-тесты `TestHSTSStore`/`hsts-upgrade` в Android-сборке не запускаются — помечено). #19920: extension-referrer на Android UI не воспроизводится (нет установки расширений) — проверено компиляцией/чистым cherry-pick + 0 регрессий — помечено. |
| устройства | Tecno — финал **0.5.8.1 vc56 clean** (настройки: user=0/accel=1, stayon=7/1800000, tran=120/peak=120/min=60), unlocked, crash 0 (q4-qa вернула после 13 стр; проверить при передаче). Moto — финал **0.5.8.1 vc56 clean/unlocked/tenlux**. |

**Вывод:** оба пика — низкий риск, чистые cherry-pick, security/privacy-эффект (#20378 HSTS trailing dot — основной; #19920 extension referrer — безопасный бонус); гейты 13 стр/x500/wiki/0 крашей — пройдены на Tecno (secpicks); функциональные ограничения честно помечены. **Рекомендую взять в 0.5.9** (перед выпуском — при желании прогнать Moto x500/wiki на secpicks, когда телефон бодрствует). task-243 — completed.
