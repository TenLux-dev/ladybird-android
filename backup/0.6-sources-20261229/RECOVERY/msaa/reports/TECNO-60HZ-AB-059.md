# TECNO-60HZ-AB-059 — Tecno 60 Гц A/B: `HYBRID_MAX_REJECTED_RUNS` 0 vs 24 (0.5.8-ab, override-флаг) — разницы нет (в пределах шума); причина: на Tecno `renderer_v2=off` → hybrid/quad-plan не используется

**Дата:** 28.12.2026, 17:27–17:45 VLAT · Tecno KL7 (G57, 60 Гц форсированно на время теста), портрет, владелец смотрел (короткое окно). Moto не трогал в этом блоке.
**APK для A/B:** `Limes-059-058thr.apk` — 95 650 471 Б, sha256 `a2291e2cc16766c81fadfdb888ccf5dee619f95b903b05bc41cf8978402bb417`, vc55 / `0.5.8-ab`, коммит `4cb3ccdd22a` (0.5.8-финал + override `hybrid-max-rejected.flag` 0/24/64 + diag; q4-jit). После теста — reinstalled **финал `Limes-058-release.apk`** vc55/`0.5.8`.

## Как форсировали 60 Гц (важно!)
- `settings put system peak_refresh_rate 60; min_refresh_rate 60` — **на Tecno НЕ липнет**: `peak_refresh_rate` возвращается `120.0` (вендор: `tran_refresh_mode=120`, `tran_need_recovery_refresh_mode=120`, `last_tran_refresh_mode_in_refresh_setting=120` перебивают peak; min=60 и так был).
- **Сработало:** `settings put system tran_refresh_mode 60` → вендор синхронизировал `peak_refresh_rate=60.0`, min=60; `REFRESH-RATE: mode=60.0 legacy=60.0 wm=60.0 -> 60.0` в logcat; `LBSwap fps` ≈ 56–61 → дисплей реально 60 Гц (и в скролле тоже).
- **Восстановлено:** `settings put system tran_refresh_mode 120` → `tran_refresh_mode=120`, `peak_refresh_rate=120.0`, `min_refresh_rate=60`, `tran_need_recovery_refresh_mode=120`, `last_tran_refresh_mode_in_refresh_setting=120` — ровно исходные значения (проверено `settings list system | grep refresh`). stayon=7/timeout=1800000/rot=0/accel=1 не трогал.

## Методика
- Флаги: `gpu-compositor-active.flag` + `gpu-diag.flag` + `hybrid-max-rejected.flag` (содержимое `0` или `24`; пишется до force-stop, читается при старте) — по одному APK, A/B.
- URL: wiki `https://en.wikipedia.org/wiki/Main_Page`; tenlux `https://tenlux.tech/`. force-stop → start → 14 с → 6 быстрых флингов (`input swipe 540 1900 540 700 160`, пауза 0.75 с) → logcat.
- Метрика: `LBSwap fps=` (presented fps, ~1/с) → берём значения ≥20 (активные), медиана/среднее/мин/макс; n — число активных сэмплов.
- Помощники: `t60_run.ps1`, `t60_fps.py`; логи `t60-<tag>-logcat.txt`, `t60-<tag>-diag.txt`, скрины `t60-<tag>-pre.png` (pre mean ~217 wiki / тёмный tenlux — загружено).

## Результаты (Tecno, 60 Гц)
| сценарий | flag 0 (threshold 0 → oldpath) | flag 24 (= 0.5.8-финал default) | разница |
|---|---|---|---|
| **wiki Main_Page** | med **56.2** (mean 56.8, 54.6–61.4; n=6) | med **57.7** (mean 57.7, 53.8–60.7; n=7) | **+1.5 fps — шум** (0.8%) |
| **tenlux** | med **51.6** (mean 49.1, 20.6–99.6; n=15) | med **52.5** (mean 52.1, 23.6–107.8; n=14) | **+0.9 fps — шум** (0.4%) |

- **Вывод:** на Tecno (60 Гц) **0-vs-24 разницы нет** — ни выигрыша, ни регрессии; `24→0` на Tecno безопасно.
- **Почему:** `files/rv2-gate.txt` на Tecno = **`renderer_v2=off explicit_off=false explicit_on=false mali_g57=true`** → renderer_v2/quad-plan/hybrid на G57 не используется; в diag всех 4 прогонов `QUADPLAN-AGG`/`QUADPLAN-DROP` — **0 строк** → `HYBRID_MAX_REJECTED_RUNS` просто не на что влиять. (Согласуется с T3-Tecno: rv2off → oldpath always.)
- **Значит:** выигрыш 24→0 — только там, где rv2/hybrid реально работает (Moto 120: wiki 50.8 vs 30.6 fps; tenlux 58.0 vs 32.2 — q4-jit `059-AB-058-VS-0-q4.md`); на Tecno фикс ничего не меняет (ни хуже, ни лучше).
- **Краши:** `FATAL EXCEPTION` = 0 во всех 4 логах (t60-wiki-0/24, t60-tenlux-0/24).

## Состояние Tecno после теста
- Установлен финал **`0.5.8` vc55** (`Limes-058-release.apk`), unlocked, focus LadybirdActivity (wiki), портрет; флаги только `gpu-compositor-active.flag` (hybrid/gpu-diag сняты); `peak_refresh_rate=120.0`, `min_refresh_rate=60`, `tran_refresh_mode=120`; stayon=7/timeout=1800000/rot=0/accel=1 — как было.
- Файлы: `t60-wiki-0*`, `t60-wiki-24*`, `t60-tenlux-0*`, `t60-tenlux-24*`; скрипты `t60_run.ps1`, `t60_fps.py`.

## Примечание для 0.5.8.1/0.5.9
- `HYBRID_MAX_REJECTED_RUNS 24→0` (коммит `d65c3c76cbd`, ветка `feat/059-hybrid-off`, versionName `0.5.9-candidate2`) — на Tecno 60 Гц регрессии не даёт (эффекта нет — rv2off); на Moto 120 даёт +66%/+80% fps на wiki/tenlux (за счёт отключения hybrid-кадров) — по q4-jit A/B. Решение о включении — за владельцем/lead.
