# RELEASE-059-BUILD — 0.5.9 security patch (std vc57 + izzy vc1049)

**Дата:** 28.12.2026 20:46–21:05 VLAT. **GO владельца:** «выпускай» (0.5.9 — маленький security-патч). **q4-jit-dev, task-246.** Сборка в `/root/lb-msaa` (после — clean `feat/057-candidate`). Объект: ветка `feat/059-security-picks`, FINAL_COMMIT **`88d40078ff45`**.

## Артефакты (лежат в `release-058/release-059/`)

| | STD | IZZY |
|---|---|---|
| APK | **`Limes-059-release.apk`** | **`Limes-059-izzy-release.apk`** |
| Алиас | `limes-0.5.9-arm64.apk` (тот же файл) | `Limes-059-vc1049-izzy.apk` (тот же файл) |
| Размер | **95 651 027 Б** | **95 650 523 Б** |
| sha256 | **`1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20`** | **`453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33`** |
| `aapt dump badging` | `versionCode='57' versionName='0.5.9'` | `versionCode='1049' versionName='0.5.9-izzy'` |
| Подпись | TenLux cert `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917` | тот же |
| Лог | `build-059-release.log` (328 с, gradle rc=0; START 20:48:06 END 20:53:34) | `build-059-izzy.log` (321 с, rc=0; START 20:54:15 END 20:59:36) |

Сверено `e2/verify-apk.sh`: size/sha256/version/cert — совпали. Сборки без diag-флагов/override (тест-версии `0.5.9-secpicks`/`0.5.9-phase0-diag*` в релиз не попали).

## Коммит и состав
**`88d40078ff45`** — `0.5.9 release: versionCode 57, versionName 0.5.9; izzy vc1049 (0.5.9-izzy) — security picks #19920 (extension referrer) + #20378 (HSTS trailing dot) on top of 0.5.8.1`.
Цепочка `feat/059-security-picks` от `5ba3b4cf6d1` (0.5.8.1):
1. `5ba3b4cf6d1` — 0.5.8.1 (база).
2. `d90fa31f3c6c` — **#19920** `LibFetch: Never use the URL of an extension as a referrer` (upstream `55b30e6742aa…`; `Libraries/LibFetch/ReferrerPolicy/AbstractOperations.cpp` + тесты `Tests/LibWeb/Extensions/referrer/*`) — URL расширения больше не утекает как Referer (security/privacy). CLEAN cherry-pick.
3. `0a57ea0c1280` — **#20378** `LibHTTP+LibWeb+LibWebView: Apply HSTS to names with a trailing dot` (upstream `aea78930c382…`; `Libraries/LibHTTP/HSTS/ParsedHSTSPolicy.{cpp,h}`, `Libraries/LibWeb/Loader/ResourceLoader.cpp`, `Libraries/LibWebView/{FetchController.cpp,HSTSStore.cpp}` + тесты `Tests/LibWeb/Text/.../HSTS/*`, `Tests/LibWebView/TestHSTSStore.cpp`) — HSTS применяется к именам с точкой в конце (`example.com.`), закрывает обход HSTS. CLEAN cherry-pick.
4. `f6bcc94c40f5` — `0.5.9-secpicks test build: versionName 0.5.9-secpicks (vc56)` (промежуточная тест-метка).
5. `88d40078ff45` — release bump: std `versionCode 57` / `versionName "0.5.9"`; izzy `versionCode 1049`, `versionNameSuffix "-izzy"` → `0.5.9-izzy` (`UI/Android/build.gradle.kts`).

**В 0.5.9 нет ничего другого:** diff `5ba3b4cf6d1..88d40078ff45` = только 2 cherry-pick (+ их тесты) + `UI/Android/build.gradle.kts` (versionCode/versionName). 0.5.8.1-фиксы (HYBRID_MAX_REJECTED_RUNS 24→0 и всё из 0.5.8) на месте. Не входят: diag-инструментация фазы 0 (T1–T4/Q1), fix-ы, которые не брали (M3 warmup, W1/#5, R1-debounce, Q2 S1, S2-install, #20357, #20512/#20442/#20439/#20523/#20350/#19971/#19791).

## Гейты
**До релиза (на `0.5.9-secpicks`, тот же код кроме version-полей; q4-jit-dev + q4-qa, Tecno):**
- **13 стр:** 744 pass / 0 fail, crash 0, 0 FATAL/ANR (`QA-059-SECPICKS-PAGES13.md`, run `secpicks3`; все 13: r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, ta-lazybuf-sem 66, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37) — как на 0.5.8.1.
- **x500 (Tecno 60 Гц):** median **59.6 fps** (57.5–60.6, n=20), **FENCE чист**: created 2225 / gpu_waits 2160 / timeouts 0 / fallbacks 0 / failures 0; bad=0.
- **wiki fast-scroll (Tecno, локальная wiki-copy, 2 rep):** median **16.77 мс**, p95 16.93/18.20, jank15 2.4%, 62.4 fps — ровный кадр 60 Гц.
- **Сценарий #20378:** `http://github.com./` (trailing dot) → страница GitHub отрисована (HTTPS-ассеты), 0 крашей; прямое «именно HSTS-апгрейд, а не 301» на устройстве не изолировано; host-тесты (`TestHSTSStore`/`hsts-upgrade`) в Android-сборке не запускаются — помечено. **#19920:** extension-referrer на Android UI не воспроизводится (нет установки расширений) — проверено чистым cherry-pick/компиляцией + 0 регрессий — помечено.
- **0 FATAL/ANR / crash 0** на всех прогонах secpicks (Tecno). Полные данные: `059-SECURITY-PICKS-RESULT.md`.

**QA финальных APK 0.5.9 (q4-qa, task-247) — GO ✓** (`release-058/QA-059-FINAL.md`; std `1e5e42b4…` 95 651 027 vc57/`0.5.9` ✓, izzy `453f83b1…` 95 650 523 vc1049/`0.5.9-izzy` ✓, commit `88d40078ff45`):
- **Moto x500 ×3: 105.0 / 100.4 / 107.0 → median 105.0 ≤ 105.1 ✓**; FENCE чист (timeouts 0, fallbacks 0), 0 крашей. (0.5.8.1-база: 104.8.)
- **Moto tenlux ×3 (9 reps): 9/9 good** — 8.33–8.35 мс, p95 16.66–16.71, jank 8.7–13.5%.
- **Moto wiki ru/en: 6/6 good** — 8.33–8.34, p95 8.47–8.55, jank 1.6–3.2%.
- **13 стр (Moto): 744 pass / 0 fail, crash 0** (13/13; r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, ta-lazybuf-sem 66, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37; wait 0.3–2.5 с).
- **IZZY:** install → `vc1049/0.5.9-izzy` → launch ✓ (страница отрисована), 0 FATAL/ANR.
- **Tecno:** x500 ×3 — **59.6 fps** (FENCE чист), **13 стр 744/0**, 0 FATAL/ANR.
- **0 FATAL/ANR** на всех прогонах; отличий от secpicks-гейтов нет, регрессий vs 0.5.8.1 нет. **Вердикт QA: GO.**
- ⚠️ **Нюанс по устройствам:** Tecno осталась на **финале 0.5.9 std (vc57)** — откат на 0.5.8.1 (vc56) не прошёл: `INSTALL_FAILED_VERSION_DOWNGRADE` (vc56<57, `-d` не помогает); настройки/данные сохранены, флаги чистые, reverses сняты. Moto — std 0.5.9 clean (tenlux, unlocked, stayon off/60000, флаги только gpu-compositor-active).

## Устройства (после QA 0.5.9, 21:10)
- **Moto** — std 0.5.9 clean (tenlux, unlocked, stayon off/60000, accel=1/user=0, флаги только gpu-compositor-active).
- **Tecno** — std 0.5.9 (vc57), настройки/данные сохранены, флаги чистые, reverses сняты; откат на 0.5.8.1 не прошёл (`INSTALL_FAILED_VERSION_DOWNGRADE`, vc56<57; `-d` не помогает) — **решение lead: Tecno оставляем на финале 0.5.9 (vc57), это и есть релиз; uninstall/сброс данных не нужен, откат к 0.5.8.1 не планируется**.
- lb-msaa — clean `feat/057-candidate`. Ветка `feat/059-security-picks` @ `88d40078ff45` в `/root/lb-b2` (не мержить/не публиковать — публикация у lead/site-release; апдейт-манифест — release-writer).
