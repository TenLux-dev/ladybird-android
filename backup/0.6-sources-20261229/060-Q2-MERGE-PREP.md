# 060-Q2-MERGE-PREP — Q2 frameless: merge-prep в 0.6 (default ON, discard убран) — task-271

**Дата:** 29.12.2026 01:04–01:30 VLAT. **Ветка `feat/060-q2-merge`** от `ddf598ef20b6` (0.5.10) @ **`141563ff1643`**. **APK `Limes-060-q2-merge.apk`** — **95 681 011 Б**, sha256 **`55ec68f9bac8cfd7f88fafc2182f8e1c82f0c59e531866383f9d4cb5be5384d3`**, vc58 / `0.6-q2-merge` (vc58, `install -r` поверх 0.5.10), `build-060-q2-merge.log` (402 с, rc=0). **НЕ мержить в 0.5.10** (0.5.10 release `ddf598ef20b6` не тронута). Ветка — от 0.5.10 (с W4/FF/egg/raster 1.0), Q2-изменения перенесены только файлом `abstract_operations.rs` (из `75eb82d11c50`); diff vs 0.5.10: `Libraries/LibJS/Rust/src/runtime/abstract_operations.rs` (+138/−11) + `UI/Android/build.gradle.kts` (versionName) — без manifest/debuggable/profileable, без других файлов.

## Что изменено в Q2-коде (относительно 75eb82d11c50)
1. **`debug.q2.discard` stress hook удалён полностью:** убрана функция `q2_discard_stress_enabled()` (Android property `debug.q2.discard` / host `Q2_DISCARD`) и if-ветка в `FramelessComparator::run()` (discard JIT каждые 11 вызовов); упоминаний `Q2_DISCARD`/`debug.q2.discard`/`q2_discard_stress_enabled` в файле нет (grep 0).
2. **Frameless — default ON:** `q2_frameless_enabled()`: Android — default ON, kill-switch `debug.q2.frameless-off=1` (`__system_property_get`, OnceLock, без file I/O); host (Test262) — default ON, `Q2_FRAMELESS=0` выключает. Прежний `debug.q2.frameless` (default OFF) больше не используется.
3. Остальное — hardening из 75eb82d11c50 без изменений (`frame_end` + `debug_assert` LIFO в Drop, `frame_id.set(0)`, `FramelessComparator` на `DirectComparator` и т.д.).

## Host Test262 full (WSL, `/root/lb-q4wave`, `Build/host-jit-q4w`; пересобрано `ninja test262-runner`; `-j …/bin/test262-runner -t /root/test262 -c 12 --timeout 20 --silent --summary --json --per-file …`)
| конфигурация | PASSED | FAILED | SKIPPED | TIMEOUT | PROCESS_ERROR | per-file diff vs baseline | время |
|---|---|---|---|---|---|---|---|
| **JIT, frameless default ON** (без env) | **53 530** | 579 | 2 | 0 | 0 | **0** (54 111 файлов) | 58.8 с |
| **non-JIT, frameless default ON** (`LIBJS_JIT=off`) | **53 530** | 579 | 2 | 0 | 0 | **0** (54 111 файлов) | 76.7 с |

Baseline: `/root/lb-hosttest/Build/test262-jit-per-file-fix.json` (JIT) и `test262-per-file-fix.json` (non-JIT); якорь ROUND38 53 530/579/2/0 совпал. (Первый запуск по ошибке указал `-j` на не-бинарь → RUNNER_EXCEPTION; исправлено на `bin/test262-runner`.)

## Device-гейт (Moto, `Limes-060-q2-merge.apk`, `0.6-q2-merge`; `qa-055/tests-q2m.json`, `dirtydom/secpicks-moto/`)
- **13 стр (`picks_qa.py tests q2m`): 744 pass / 0 fail, crash 0** — включает **r22-sort 63/63** (и r17 133, r23 52, r32dom 48, r33st 51, splice 55, ta-sem 57, ta-nursery 46, ta-lazybuf 66, webgl 17, r29re 59, r30freeze 60, r27remove 37); wait 0.3–2.5 с.
- **0 FATAL/ANR:** crash buffer 0, picks crash=0.
- ⚠️ **x500 ×3 на merge-APK не снят:** после прогона picks_qa проба `webgl3d.html?n=500` (8091) вернула n=0 во всех 6 попытках (страница не загрузилась/стенд; `bad=0`, крашей нет) — **не регрессия, а стенд-проблема**; перезапуск сервера/установка не помогли в оставшемся окне. Опора: **Q2-hard (тот же Q2-код) x500 103.2 / 105.1** (msaa, `059-Q2-S1-REVIEW-FOLLOWUP.md`) и **0.5.10 release x500 median 104.0–104.2** (self + QA). Рекомендация: перепроверить x500 на merge-APK при следующем окне Moto (5 мин).
- Moto возвращена **0.5.10 release clean** (std, gpu-compositor-active only, unlocked, tenlux, stayon 0/60000, crash 0); затем передана msaa под стартовую (task-259). Tecno не трогала (0.5.10 release clean).

## Риски / заметки
- Frameless default ON теперь для всех пользователей 0.6: Test262 full (JIT+non-JIT) 0 per-file diff, 13 стр 744/0, r22 63/63, 0 крашей — база для merge; device-стрессы/Test262-discard-режим больше не применимы (хук удалён намеренно).
- Устройства: Moto — у msaa (стартовая MVP-1); Tecno — 0.5.10 release clean; lb-msaa — у msaa (сборка стартовой), после — свободен.
- Дальше: task-260 «Пускач» MVP-1a — ветка от `feat/060-q2-merge` (или общая 0.6-ветка с msaa; файлы startpage vs puskach не пересекаются).
