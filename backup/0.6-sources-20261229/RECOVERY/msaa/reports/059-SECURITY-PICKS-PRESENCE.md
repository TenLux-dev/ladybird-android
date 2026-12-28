# 059-SECURITY-PICKS-RESULT (часть 1: presence-чек + выбранные пики) — q4-jit-dev, task-243

**Дата:** 28.12.2026 19:49–19:58 VLAT. **Дерево проверки:** `/root/lb-b2` (история от `5ba3b4cf6d1` = 0.5.8.1; `git cat-file -e <sha>^{commit}` + `git merge-base --is-ancestor <sha> 5ba3b4cf6d1`). **GitHub API:** `pulls/<N>` → `merge_commit_sha` — `release-058/presence-059-api.json`.

## Presence (все 10 приоритетных PR из 2026.52.1)

| PR | merge-sha | в 0.5.8.1? | заголовок (commit subject) |
|---|---|---|---|
| #20512 | `408f8c355c8c…` | **нет** (объект есть, не ancestor) | LibWebView: Show a page’s own URL while it holds up a load |
| #20442 | `8a047dcb9ac6…` | **нет** | LibWebView: Don’t let web pages open the browser’s own pages |
| #20350 | `d25b083439d6…` | **нет** | UI/Qt: Leave fullscreen when a page asks the user something |
| #20378 | `aea78930c382…` | **нет** | LibHTTP+LibWeb+LibWebView: Apply HSTS to names with a trailing dot |
| #19920 | `55b30e6742aa…` | **нет** | LibFetch: Never use the URL of an extension as a referrer |
| #20439 | `e49a769a5845…` | **нет** | LibWeb+LibWebView+WebContent: Look up blobs only for their own origin |
| #20523 | `40e2b8c35b30…` | **нет** | LibWebView: Keep popups out of processes that have hosted other sites |
| #20357 | `ccfa4e09fa60…` | **нет** | LibFetch: Don’t let cosmetic filter rules load anything |
| #19791 | `533f67bb56dc…` | **нет** (объекта нет в БД — ABSENT) | LibWeb: Don’t run script while visiting a sheet’s @font-face rules |
| #19971 | `a42613450001…` | **нет** | LibWebView: Don’t send input to a page whose process is gone |

**Итог presence: «уже есть» — 0 из 10.** 9 объектов присутствуют в БД (затянуты с upstream), но **ни один не является ancestor `5ba3b4cf6d1`**; #19791 — объекта нет вовсе. → все 10 формально «не внедрены» (не cherry-pick’нуты в 0.5.8.1).

## Выбрано и применено (ветка `feat/059-security-picks` от `5ba3b4cf6d1`)

| # | PR | cherry-pick | файлы | риск/конфликт | гейт (план) |
|---|---|---|---|---|---|
| 1 | **#19920** «Never use the URL of an extension as a referrer» | **CLEAN** → `d90fa31f3c6c` | `Libraries/LibFetch/ReferrerPolicy/AbstractOperations.cpp` (+6) + upstream-тесты `Tests/LibWeb/Extensions/referrer/*` (+expected) | **нет конфликта**; маленький security/privacy фикс (extension URL не утекает в Referer) | upstream тест `Tests/LibWeb/Extensions/referrer` (если extensions-слой собирается на Android/линкуется — проверить наличие пути); иначе — grep/юнит-проверка `AbstractOperations` + 0 регрессий на 13 стр/x500/wiki |
| 2 | **#20378** «Apply HSTS to names with a trailing dot» | **CLEAN** → `0a57ea0c1280` | `Libraries/LibHTTP/HSTS/ParsedHSTSPolicy.{cpp,h}` (+5/+4), `Libraries/LibWeb/Loader/ResourceLoader.cpp` (3), `Libraries/LibWebView/{FetchController.cpp (3), HSTSStore.cpp (22)}` + тесты `Tests/LibWeb/Text/.../HSTS/*`, `Tests/LibWebView/TestHSTSStore.cpp` (+85) | **нет конфликта**; security: HSTS-апгрейд для `example.com.` (trailing dot), закрывает обход HSTS | upstream тест HSTS (`hsts-upgrade`, `TestHSTSStore`) если собирается; на устройстве — функционально: `https://example.com.` / HSTS-хост с точкой (через локальный DNS/прокси или `curl`-эквивалент); 0 FATAL/ANR; 13 стр 100%; x500 ≤105.1 FENCE; wiki fast-scroll |

**Пробовано и отклонено (конфликт):** #20357 (LibFetch cosmetic filter rules) — конфликт в `Libraries/LibFetch/ContentBlocker/Rust/src/lib.rs` (наш форк правил ContentBlocker) + `Tests/LibWeb/TestConfig.ini` → **не берём** (нужен ручной порт; вне S-таймбокса).
**Не брали:** #20350 (Qt UI — не наш Android-шелл), #20512/#20442 (LibWebView — наш форк шелла; выше конфликт-риск), #20439/#20523 (blob origin — большой многофайловый), #19791 (ABSENT), #19971 (LibWebView multi-process — риск).

## Статус
- Коммиты в `feat/059-security-picks`: `d90fa31f3c6c` (#19920), `0a57ea0c1280` (#20378); чисто, без конфликтов; **сборка/тесты ещё не запускались** (lb-msaa занят M3-сборкой msaa; build+гейты — следующий шаг).
- План: собрать `Limes-059-secpicks.apk` (versionName `0.5.9-secpicks`, vc56) → гейты: unit/upstream-тесты для #19920/#20378 (если доступны в сборке), 0 FATAL/ANR на Moto (13 стр / x500 ≤105.1 FENCE / wiki fast-scroll), функциональный сценарий trailing-dot HSTS (по возможности), отчёт дополнить в этот файл.
