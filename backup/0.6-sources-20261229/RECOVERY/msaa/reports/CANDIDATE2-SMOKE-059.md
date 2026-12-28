# CANDIDATE2-SMOKE-059 — смоук `Limes-059-hybridoff.apk` (0.5.9-candidate2, `HYBRID_MAX_REJECTED_RUNS 24→0`, 1 строка) на Moto: tenlux 59.9 fps med, локальная wiki 107.6 (oldpath), 0 FATAL; wiki remote в момент смоука снова лежала

**Дата:** 28.12.2026, 17:27–17:31 VLAT · Moto G60s (120 Гц, 1080×2460) · Tecno не трогал (Tecno 60 Гц A/B — отдельно, `TECNO-60HZ-AB-059.md`).

## APK / коммит
- `Limes-059-hybridoff.apk` — 95 648 563 Б, sha256 `b121a0ad89d549d6bc50e7417cca0833e5c7dad237227bdf5c0c31571f4ab50d`, **vc55 / `0.5.9-candidate2`** (сборка q4-jit: `build-059-hybridoff.log`, 369 с).
- Коммит **`d65c3c76cbd`** (ветка `feat/059-hybrid-off` @ `/root/lb-b2`, от `3d93b1bb434` = 0.5.8-финал, только `presenting/mod.rs`: `HYBRID_MAX_REJECTED_RUNS: usize = 24 → 0` + комментарий; без diag/override/гейтов).

## Смоук (Moto, флаги gpu-compositor-active + gpu-diag, 6 быстрых флингов, `LBSwap fps=` активные ≥20)
| сценарий | fps (active) | hybrid/oldpath (QUADPLAN-AGG) | FATAL | примечание |
|---|---|---|---|---|
| **tenlux** `https://tenlux.tech/` | **med 59.9** (mean 63.7, max 115.9, min 20.9; n=18) | hybrid 3 / oldpath 957–987 (кумулятивно) → **oldpath** | 0 | совпадает с ожиданием q4-jit (~58 fps при flag 0) ✔ |
| **wiki локальная копия** `http://127.0.0.1:8137/en.wikipedia.org/wiki/Main_Page.html` (wiki-copy через `python -m http.server 8137` + `adb reverse tcp:8137`) | **med 107.6** (mean 106.7, 101.2–110.2; n=6) | hybrid 2 / oldpath 418–448 → **oldpath** | 0 | локальная копия лёгкая (без remote-ресурсов) → fps выше, чем remote wiki (~51 ожидаемо) |
| wiki **remote** `en.wikipedia.org/wiki/Main_Page` | — | — | — | **в 17:28–17:30 Wikipedia снова недоступна** (curl 000; `pre mean` 28.3 — тёмная pending-страница) → на candidate2 не перемеряна; 0.5.8-ab flag 0 на том же коде дал **50.8 fps** (q4-jit A/B, `059-AB-058-VS-0-q4.md`) — эквивалент |

- **Вывод:** `HYBRID_MAX_REJECTED_RUNS 24→0` (candidate2) на Moto ведёт себя как «flag 0» из A/B: hybrid почти не используется (2–3 кадра на прогрев), oldpath-кадры → tenlux ~60 fps (vs ~32 при default 24), вики-локально ~108 fps; **0 FATAL/крашей**, регрессий/зависаний не видно.
- Ограничение: remote-wiki fps на candidate2 не снят (Wikipedia снова лежит; локальная копия ≠ по весу remote). Код идентичен 0.5.8-ab + строка 24→0; на 0.5.8-ab с override 0 remote-вики давала 50.8 fps → ожидаемо.
- Артефакты: `c2-tenlux-logcat.txt`, `c2-tenlux-diag.txt`, `c2-tenlux-pre.png`; `c2-wikilocal-*`; `c2-wiki-*` (неудачный remote-прогон); helper `moto_c2_run.ps1`, `t60_fps.py`.

## Состояние
- **Moto:** финал `Limes-058-release.apk` vc55/`0.5.8` reinstalled; флаги только `gpu-compositor-active.flag`; stayon off/timeout 60000/accel=1/user=0; tenlux; unlocked; `adb reverse tcp:8137` снят; локальный http.server 8137 остановлен.
- **Tecno:** после 60 Гц A/B — финал 0.5.8, `tran_refresh_mode=120`, peak 120.0/min 60, флаги чистые, wiki, unlocked (см. `TECNO-60HZ-AB-059.md`).
- **lb-msaa:** `feat/057-candidate` clean (`6a17a57d1ab`).
