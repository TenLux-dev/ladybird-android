# Moto — тестовый телефон (правило владельца, 27.12.2026 ~21:50 VLAT)

- **Moto G60s (`ZY22DZVLMC`) — тестовый телефон.** Между тестами **НЕ откатывать** на owner-state 0.5.5 vc45. Держать на Moto **актуальный тестовый APK** (vc53 / последняя ветка, например `Limes-057-vc53-shiftopt.apk` — v3a) постоянно.
- **Owner-state 0.5.5 vc45 ya.ru — только Tecno** (основной телефон владельца).
- **После каждого теста на Moto:** снять тест-флаги (`perf-stats`, `gpu-sync`, `gpu-diag`, `scroll-shift`, `shift-zero`, `band-clip-bench`, `tiles-cpu-text`, `renderer-v2-off`, `hybrid-bench*`, `diag.log`), оставить только штатный `gpu-compositor-active.flag`; версия/APK **остаётся тестовая**; `svc power stayon false`, `screen_off_timeout 60000`, unlocked.
- В скриптах (`shiftopt/moto-shiftopt.ps1`, `shiftopt/moto-shiftopt-freq.ps1`, `h1/moto-h1.ps1`, будущих moto-*): **не делать restore на vc45**; после прогона — только чистка флагов. Установка тестового APK перед прогоном — как раньше (`install -r -d -t <apk>`).

**Текущее состояние Moto (21:50:54):** `Limes-057-vc53-shiftopt.apk` (v3a, 0.5.7/vc53, sha256 `9e01ab16…`), флаги: только `gpu-compositor-active.flag`, timeout 60000, stayon false, unlocked, открыт tenlux release-0.5.5.
