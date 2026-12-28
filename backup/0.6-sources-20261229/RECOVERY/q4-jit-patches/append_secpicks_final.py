from pathlib import Path
p = Path(r"E:\Workspace\_work\release-032\release-058\059-SECURITY-PICKS-RESULT.md")
s = p.read_text(encoding="utf-8")
add = """

---

## 6. Финал гейтов (20:15–20:45) — 13 стр на secpicks: 744/0; итог task-243

### 13 стр на secpicks (Tecno, q4-qa `picks_qa_tecno.py`)
- **secpicks3 (20:17:29) — 13/13 PASS: 744 pass / 0 fail, crash 0** (`qa-055/tests_secpicks3_tecno.out`, `tests-secpicks3.json`): r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, ta-lazybuf-sem 66, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37 — как на 0.5.8.1 (744/0), wait ~0.3 c, crash 0 → **регрессий нет**.
- secpicks2 (20:15:35): 12/13 — `r27remove: null wait=40.1s` (ещё одна накладка стенда при переключениях), остальные pass; итоговый чистый прогон — secpicks3.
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
"""
if "## 6. Финал гейтов" not in s:
    p.write_text(s.rstrip() + add, encoding="utf-8")
    print("final appended")
else:
    print("already")
