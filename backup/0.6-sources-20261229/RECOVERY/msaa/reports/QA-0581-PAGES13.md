# QA-0581-PAGES13 — 13-страничный smoke на `0.5.8.1` (vc56) — Tecno KL7

**Дата:** 28.12.2026 20:04–20:05 VLAT · q4-qa · **Tecno KL7** (`adb-130243749V004997-v7GoAG._adb-tls-connect._tcp`, Android 14, Mali-G57 MC2). Moto в это время у msaa (M3 A/B) — по предложению lead прогнала 13 стр на Tecno (короткое окно, ~70 с + setup).
**APK:** `Limes-0581-release.apk` — vc56 / **0.5.8.1** (lastUpdate 19:47:28); на Tecno стоял финал. Флаги: только `gpu-compositor-active.flag` (харнесс `picks_qa.clean()` сносит `files/*.flag` перед прогоном — тест-флагов не было). **Настройки Tecno не трогала:** peak 120 / min 60 (tran — не меняла), stayon 7, timeout 1800000; unlocked/awake.
**Харнесс:** `qa-055/picks_qa_tecno.py tests tecno581` (= `picks_qa.py`, у которого `SER` = серийник Tecno) + `qa-055/server.py` (ROOT=`_work\media-test`, 127.0.0.1:8091, `/__report`→`qa-055/page.log`) + `adb -s <tecno> reverse tcp:8091 tcp:8091`. 13 локальных страниц `http://127.0.0.1:8091/<page>?cb=qa-tecno581-<test>`.
**Результаты (`qa-055/tests_tecno581.out`, `release-056/ux-upstream/qa/tests-tecno581.json` + logcat-ы):**

| # | page | test | pass | fail | wait | crash |
|---|---|---|---:|---:|---:|---:|
| 1 | r19-array-test.html | r17-array | 133 | 0 | 2.8 с | 0 |
| 2 | r22-sort-test.html | r22-sort | 63 | 0 | 0.3 с | 0 |
| 3 | r23-cssom-test.html | r23-cssom | 52 | 0 | 0.3 с | 0 |
| 4 | r32-dom-test.html | r32dom | 48 | 0 | 0.3 с | 0 |
| 5 | r33-style-test.html | r33st | 51 | 0 | 0.3 с | 0 |
| 6 | splice-test.html | splice | 55 | 0 | 0.3 с | 0 |
| 7 | ta-semantics.html | ta-semantics | 57 | 0 | 0.3 с | 0 |
| 8 | ta-nursery-sem.html | ta-nursery-sem | 46 | 0 | 0.5 с | 0 |
| 9 | ta-lazybuf-sem.html | ta-lazybuf-sem | 66 | 0 | 0.3 с | 0 |
| 10 | webgl-texbuf.html | webgl-texbuf | 17 | 0 | 0.3 с | 0 |
| 11 | r29-regexp-test.html | r29re | 59 | 0 | 0.3 с | 0 |
| 12 | r30-freeze-test.html | r30freeze | 60 | 0 | 0.3 с | 0 |
| 13 | r27-remove-test.html | r27remove | 37 | 0 | 0.3 с | 0 |
| | **ИТОГО** | | **744** | **0** | | **0** |

- **744 pass / 0 fail / 0 crash** — тот же результат, что на vc53 (Moto, 12:40: 744/0) и в предыдущих прогонах; на Tecno 13 стр гоняются впервые (ранее 13 стр были на Moto).
- **0 FATAL/ANR** (crash=0, ANR=0; `picks_qa` crash=0 по каждой странице). Сеть/страницы грузились (локальный сервер).
- После: Tecno — финал 0.5.8.1 (vc56), флаги только `gpu-compositor-active.flag`, настройки не менялись (peak 120/min 60, stayon 7, timeout 1800000), unlocked/awake, приложение на tenlux release-0.5.5; reverse 8091 снят. `qa-055/server.py` (pid 16456) оставлен на 8091 (media-test + `/__report`); 8091 больше не занимаю.
- **Осталось:** 13 стр на Moto `Limes-059-secpicks.apk` — по сигналу q4-jit «Moto free for q4-qa 13 pages» (тот же `picks_qa.py tests secpicks`, ~70 с).
- **Дополнение (20:11–20:18):** 13 стр на `Limes-059-secpicks.apk` прогнаны на **Tecno** — **744/0, crash 0** (чистый run `secpicks3`) → см. `QA-059-SECPICKS-PAGES13.md`. (Moto-прогон secpicks не потребовался: q4-jit закрыл task-243.)
