# FINAL-RELEASE-058-CHECKLIST — финальная сборка 0.5.8 (std vc55 + izzy vc1047): шаги, команды, артефакты

**Дата:** 28.12.2026, 10:20 VLAT · обновляется по ходу.

## 0. Код (интеграционная ветка `/root/lb-sb`, `feat/058-final-integration`)
Текущая цепочка:
```
49005c8fa69  scrollbar «Минимал»
3f1bde8c9e6  W2b: fling decay wall-time 120 + diag (QUADPLAN-EXIT/RT-DIAG под gpu-diag.flag)
35bbe306fc3  DNS auto-retry (порт 1ea2de6f22d; CONNECT_FAILED-фикс)
ce5a57e07b6  автоскрытие адресной панели по бездействию (6 с) + тап/скролл вверх
50c3e0c69fa  B3.1 Mutex в DisplayListRasterCache (cherry-pick 18e03c753cd)
88d9d7131c0  B3.4a flush_batched_blits в push_direct_alpha (cherry-pick 2e414d62621)
d7fc18e42b5  B3.5 AHB stride через lockAndGetInfo + clear scaled surface (cherry-pick 83c2f49bfcd)
c645e0cf104  0.5.8-candidate16 (versionName bump; тест-сборка)
```
B3.2 (LCD-ключи) — НЕ включён; B3.3 — кода нет; B3.4b (clear old-replay) — отложено.
Итог B3: B3.1 + B3.4a + B3.5.

## 1. Финальный код (после приёмки candidate16)
1. На `feat/058-final-integration` (или отдельная `feat/058-final-release` от неё):
   - `UI/Android/build.gradle.kts`: `versionName = "0.5.8-candidate16"` → **`"0.5.8"`**; в flavor `izzy` — `versionCode = 1045` → **`1047`** (versionNameSuffix `-izzy` уже даёт `0.5.8-izzy`); standard `versionCode = 55` не трогать.
   - commit: `0.5.8 release: versionCode 55, versionName 0.5.8; izzy vc1047 (0.5.8-izzy) — код = feat/058-final-integration (candidate16 + B3.5)`.
2. Проверить diff: `git diff 49005c8fa69..HEAD --stat` — ожидается: SkiaPainter.cpp (B3.4a), DisplayListRasterCache.h/.cpp (B3.1), AndroidHardwareBufferSurface.cpp (B3.5), presenting/layers.rs + presenting/mod.rs (только diag), WebView.kt, LadybirdActivity.kt, DnsFailureSupport.kt, build.gradle.kts.

## 2. Сборка (lb-msaa; он же тёплый build-dir)
- **STD:** `cd release-058/e2 && ./build-apk.sh <FINAL_COMMIT> Limes-058-release.apk build-release-058-final.log` → `assembleStandardRelease`, vc55, `versionName 0.5.8`, выход `Limes-058-release.apk` (перезапишет старый 0.5.8-APK; старый — `Limes-058-izzy-release.apk`/`build-release-058-final.log` уже были от `1c33ffd58a7`).
  - Альтернатива: `p419`-подобный скрипт `p420-build-release-058.sh` (из p419; заменить имена/лог) — делает то же (sed versionName "0.5.8"→candidateX не сработает, если уже 0.5.8; предусмотреть).
- **IZZY:** `e2/build-izzy.sh <FINAL_COMMIT> Limes-058-izzy-release.apk build-release-058-izzy.log` → `assembleIzzyRelease`, vc1047, `versionName 0.5.8-izzy`, выход из `build/outputs/apk/izzy/release/*.apk`.
- Проверить: `aapt dump badging` (vc/versionName), `sha256sum`, размер; подпись — TenLux cert `340eca92…` (как candidate-сборки).
- (старые артефакты 0.5.8-base `Limes-058-release.apk`/`Limes-058-izzy-release.apk` — сохранить копии как `Limes-058-base-release.apk`/`…-base-izzy.apk` до перезаписи, если нужны для истории.)

## 3. Смоук финала (Moto)
- `adb install -r Limes-058-release.apk` (vc55 = vc55 → поверх candidate16), badging = 0.5.8 / vc55.
- wiki: загрузка, скролл/флинг, 0 FATAL; tenlux: загрузка/скролл; auto-hide (6 с → тап/скролл вверх); поворот (landscape FIFO) — 1 раз; Minimal scrollbar (настройки «Стиль скроллбара» — уже проверено на candidate9; код не менялся).
- izzy: проверить `aapt dump badging` (vc1047, 0.5.8-izzy) + (опц.) install -r → запуск/0 крашей → вернуть standard `-r`.
- DNS auto-retry — уже проверен на candidate15 (код не менялся с 35bbe); в финале — быстрый T1/T2 не обязателен (по времени).
- После: Moto clean (флаги только gpu-compositor-active, Settings.json удалён, stayon off/timeout 60000/accel=1/user=0, tenlux, unlocked).

## 4. Отчётность / объявление состава
- Прислать lead: commit, sha256/размер std+izzy, badging, результаты смоука; объявить состав.
- release-writer-057: финальные `FINAL_*` для `wip-058/release-058-notes.{ru,en}.md` (sha, size, commit, izzy vc1047/sha) + VK-черновик; сайт — site-release/lead.
- `RELEASE-058-PUBLISH.md` / `RELEASE-058-WIP.md` — обновить (или дать writer факты).
- Не публиковать до команды «выпускай» (lead).

## 5. Риски/оговорки для notes
- Moto 120 Гц known issue (быстрый скролл; 60 Гц чисто) — остаётся; landscape fps ниже (quad-plan hybrid отбрасывается по rejected>24; записан как known).
- Tecno: candidate10 — не трогали (владелец смотрит); финальный APK на Tecno не ставился.
- B3.4b (clear old-replay) / B3.5-часть quiesce/semaphore/etc — анализом закрыто/отложено (см. IMPROVEMENTS-058-q4.md).
- 6A-кандидат `painted_frame` — закрыт (RT-DIAG=0 на wiki/tenlux; composited child contexts не вызываются).
- W2b: на 60 Гц флинг длиннее по времени (wall-time константа) — сознательно.
- DNS auto-retry: T3/T4 на порте не перепроверялись (код 1ea2de6f22d, там проходили); T1 в candidate15 восстановился с 3-й попытки (Wi-Fi медленно переподключался).
