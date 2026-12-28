# QA-059-SECPICKS-PAGES13 — 13-страничный smoke на Tecno: `0.5.8.1` (vc56) и `0.5.9-secpicks` (vc56)

**Дата:** 28.12.2026 20:04–20:18 VLAT · q4-qa · **Tecno KL7** (`adb-130243749V004997-v7GoAG._adb-tls-connect._tcp`, Android 14, Mali-G57 MC2). Moto в это время у msaa (M3 A/B); по предложению lead (и с подтверждением msaa) 13 стр прогнаны на Tecno дважды: на финале 0.5.8.1 и на secpicks.
**Харнесс:** `qa-055/picks_qa_tecno.py tests <label>` (копия `picks_qa.py` с `SER`=серийник Tecno) + `qa-055/server.py` (ROOT=`_work\media-test`, 127.0.0.1:8091, `/__report`→`qa-055/page.log`) + `adb -s <tecno> reverse tcp:8091 tcp:8091`. Страницы: `http://127.0.0.1:8091/<page>?cb=qa-<label>-<test>`; перед прогоном `clean()` снимает `files/*.flag files/jitdiag.log jitcov`.
**Артефакты:** `qa-055/tests_tecno581.out`, `tests_secpicks_tecno.out`, `tests_secpicks2_tecno.out`, `tests_secpicks3_tecno.out`; JSON+logcat — `release-056/ux-upstream/qa/tests-{tecno581,secpicks,secpicks2,secpicks3}*.{json,-*logcat.txt}`; `qa-055/page.log`.

## 1. `0.5.8.1` — `Limes-0581-release.apk` (vc56, sha `54f515e2…`; 20:04–20:05)
**744 pass / 0 fail / 0 crash**, 0 FATAL/ANR. Все 13 строк — как на vc53 (Moto, 12:40):
r17-array 133 · r22-sort 63 · r23-cssom 52 · r32dom 48 · r33st 51 · splice 55 · ta-semantics 57 · ta-nursery-sem 46 · ta-lazybuf-sem 66 · webgl-texbuf 17 · r29re 59 · r30freeze 60 · r27remove 37. wait 0.3–2.8 с.
Tecno: 0.5.8.1, флаги/настройки не меняла (peak 120/min 60, stayon 7, timeout 1800000), после — возвращена 0.5.8.1 clean.

## 2. `0.5.9-secpicks` — `Limes-059-secpicks.apk` (95 651 035 Б, sha256 `96b66af582121f3720c5c0157ea1c9e0a8f3f7ce45eb62e7c5ebfdfb19a7aede`, vc56/`0.5.9-secpicks`, коммит `f6bcc94c40f5`; 20:11–20:17)
Поставила `-r -d -t` (20:11:06; q4-jit переустановил в 20:11:33) → `versionName=0.5.9-secpicks`, vc56.

| попытка | результат | примечание |
|---|---|---|
| run1 (`secpicks`) | 12/13 pass; **ta-lazybuf-sem = null** (wait 45.1 с), crash 0 | **перебито**: q4-jit в 20:12:18 запустил на той же Tecno `am start … webgl3d.html?n=500&cb=secpicks-t2` (его x500-прогон) → страница закрылась до отчёта |
| run2 (`secpicks2`) | 12/13 pass; **r27remove = null** (wait 40.1 с), crash 0 | отчёт r27remove не пришёл за 40 с; прямой повтор `r27-remove-test` → **37/0** (20:15:57 и 20:16:25; ~5–10 с) — страница на Tecno иногда считается долго (>40 с), не падение |
| **run3 (`secpicks3`)** | **13/13 — 744 pass / 0 fail, crash 0** | чисто: r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, **ta-lazybuf-sem 66**, webgl-texbuf 17, r29re 59, r30freeze 60, **r27remove 37**; wait 0.3–2.8 с |

- **Итог secpicks: 744 pass / 0 fail, 0 crash, 0 FATAL/ANR** (чистый run3; run1/run2 — по одной странице не доехало из-за внешнего `am start`/таймаута, обе страницы затем прошли: ta-lazybuf-sem 66 в run2/run3, r27remove 37 в run1, run3 и в прямых повторах).
- Единственное наблюдение: **r27remove на Tecno может отвечать >40 с** (1 раз из 4: 40.1 с → затем 0.3 с); на Moto/vc53 — 0.3 с. Не краш (crash=0, FATAL/ANR=0), страница в итоге отдаёт 37/0.
- Сравнение: 744/0 — тот же результат, что 0.5.8.1/Tecno (20:04), vc53/Moto (12:40) и прошлые прогоны; secpicks 13 стр — впервые.

## 3. Состояние Tecno после (20:17:51)
**Финал 0.5.8.1 vc56** (lastUpdate 20:17:30; `Limes-0581-release.apk`), флаги только `gpu-compositor-active.flag`, **настройки не тронуты:** peak 120 / min 60, stayon 7, timeout 1800000, acc=1 rot=0; awake/unlocked, приложение на tenlux release-0.5.5; `adb reverse tcp:8091` снят; crash 0, ANR 0. `qa-055/server.py` (8091) оставлен (media-test + `/__report`). Tecno передана msaa (M3-поворот).
