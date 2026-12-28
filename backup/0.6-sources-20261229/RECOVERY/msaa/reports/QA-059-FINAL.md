# QA-059-FINAL — финальный QA `0.5.9` (std `1e5e42b4…` vc57 + izzy `453f83b1…` vc1049) — Moto + Tecno

**Дата:** 28.12.2026 20:56–21:10 VLAT · q4-qa · task-247 · Moto G60s ZY22DZVLMC + Tecno KL7 (Android 14, Mali-G57). **Вердикт: GO** — все гейты пройдены, блокеров нет, отличий от secpicks-гейтов нет (те же 2 фикса: #19920 extension referrer + #20378 HSTS trailing dot; FINAL_COMMIT `88d40078ff45`).
**APK:**
- std `release-058/release-059/Limes-059-release.apk` (= `release-058/Limes-059-release.apk`) — **95 651 027 Б**, sha256 **`1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20`** ✓; `versionCode=57 / versionName=0.5.9` (Moto lastUpdate 20:56:42; Tecno 21:05:18).
- izzy `release-058/release-059/Limes-059-izzy-release.apk` — **95 650 523 Б**, sha256 **`453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33`** ✓; `versionCode=1049 / versionName=0.5.9-izzy` (Moto 21:04:08).
**Флаги:** дефолт — только `gpu-compositor-active.flag` (dirty-quad / shift / diag / scroll-* не включала); `picks_qa.clean()` снимает `files/*.flag` перед 13 стр.
**Артефакты:** `release-058/dirty-moto-regress/final059/` (`x500-*.log/png`, `x500-results.json`, `x500_final059.out`, `scroll-tenlux-1..3.json`, `wiki-ru-1.json`, `wiki-en-1.json`, `tecno/x500-*.log`, `x500_final059_tecno.out`); `qa-055/tests_final059_moto.out`, `tests_final059_tecno.out`, `x500_final059*.out`; JSON — `release-056/ux-upstream/qa/tests-final059*.json`.

## 1. Moto — std 0.5.9
### x500 ×3 (`http://127.0.0.1:8097/webgl3d.html?n=500`, media-test; LBSwap fps, окно 20 c)
| прогон | median | mean | lo–hi | fence |
|---|---:|---:|---|---|
| 1 | 105.0 | 102.2 | 72.6–112.0 | created 3637, gpu_waits 3360, timeouts 0, fallbacks 0 |
| 2 | 100.4 | 100.0 | 94.3–105.2 | created 3611, gpu_waits 3360, timeouts 0, fallbacks 0 |
| 3 | 107.0 | 106.9 | 102.0–114.0 | created 3715, gpu_waits 3480, timeouts 0, fallbacks 0 |
- **median 105.0** (≤105.1 ✓; 2/3 ≥104); FENCE чист во всех (timeouts 0, fallbacks 0, create/gpu_wait_failures 0), 0 крашей. Разброс: run1 mean 102.2 (lo 72.6 — просадка в начале после установки), run2 100.4 — медиана в цели; ср. 0.5.8.1: 104.8 (100.8/104.8/105.8), 0.5.8: 104.2. Темп 32.4 °C.

### scroll_probe tenlux ×3 (reps 3 → 9 reps, `https://tenlux.tech/limes/release-0.5.5/`)
| прогон | reps (frames, median, p95, jank15%) |
|---|---|
| r1 | (127, 8.34, 16.67, 10.3) (127, 8.33, 16.67, 8.7) (127, 8.33, 16.69, 11.9) |
| r2 | (127, 8.34, 16.66, 10.3) (127, 8.34, 16.67, 11.9) (127, 8.33, 16.68, 9.5) |
| r3 | (127, 8.33, 16.66, 11.1) (127, 8.34, 16.71, 11.1) (127, 8.35, 16.66, 13.5) |
- **9/9 good**: medians 8.33–8.35, **p95 16.66–16.71**, **jank15 8.7–13.5%**, 127 кадров/3 с → как 0.5.8.1 (8.33–8.34, p95 16.68–16.73, jank 9.5–15.9%) ✓; slow 0.

### wiki fast-scroll (ru/en, reps 3, wait-load 12 c)
| | reps (frames, median, p95, jank15%) |
|---|---|
| ru «Россия» | (127, 8.33, 8.49, 1.6) (127, 8.33, 8.52, 2.4) (127, 8.33, 8.49, 1.6) |
| en «Russia» | (127, 8.34, 8.55, 3.2) (127, 8.33, 8.47, 1.6) (127, 8.33, 8.50, 1.6) |
- **6/6 good**: median 8.33–8.34, p95 8.47–8.55, jank 1.6–3.2% → как 0.5.8.1 (8.33–8.34, p95 8.47–8.54, jank 1.6–2.4%) ✓.

### 13 стр (`picks_qa.py tests final059`, qa-055/server.py :8091 + reverse 8091)
**744 pass / 0 fail, crash 0** (r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, ta-lazybuf-sem 66, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37; wait 0.3–2.5 с).

### izzy 0.5.9 (Moto)
`Limes-059-izzy-release.apk` install `-r -d -t` → Success → **vc1049 / 0.5.9-izzy** (21:04:08); `am start VIEW https://tenlux.tech/limes/` → focus LadybirdActivity, страница отрисована (mean 32.4 / dark 87.9 / std 55.0 — как тёмный tenlux), **0 FATAL/ANR**; затем вернула std 0.5.9 (vc57). (uiautomator-дамп лейблов в этот раз пустой — как бывало на отдельных экранах; не блокер; раньше izzy-смоуки с лейблами проходили.)

### 0 FATAL/ANR — на всех Moto-прогонах 0.

## 2. Tecno — std 0.5.9 (коротко)
- install `Limes-059-release.apk` → **vc57 / 0.5.9** (21:05:18).
- **x500 ×3: 59.6 / 59.6 / 59.6 fps** (n=19/20/20; lo–hi 58.7–59.7) — ровно как у q4-jit на secpicks (59.6); FENCE чист: created 2063–2078, gpu_waits 2040, timeouts 0, fallbacks 0; 0 крашей.
- **13 стр: 744 pass / 0 fail, crash 0** (все 13, 0.3–2.8 с; r27remove 37 без таймаута).
- 0 FATAL/ANR.

## 3. Сравнение с предыдущими гейтами
| гейт | 0.5.8.1 (Moto, 18:39) | secpicks (Tecno, 20:17) | **0.5.9 final (Moto)** |
|---|---|---|---|
| x500 | 104.8 | — (59.6 у q4-jit) | **105.0** (≤105.1 ✓) |
| tenlux scroll | 9/9 good, 8.33–8.34, p95 16.7 | — | **9/9 good, 8.33–8.35, p95 16.7** |
| wiki fast-scroll | 12/12 good, 8.33–8.34 | — | **6/6 good, 8.33–8.34** |
| 13 стр | 744/0 (Tecno) | 744/0 (Tecno) | **744/0 (Moto + Tecno)** |
| FATAL/ANR | 0 | 0 | **0** |
Отличий от secpicks-гейтов нет; регрессий vs 0.5.8.1 нет.

## 4. Состояние устройств после
- **Moto (21:09:37):** std **0.5.9** (vc57, 21:05:04); флаги только `gpu-compositor-active.flag`; unlocked, открыт tenlux.tech/limes/; stayon off, timeout 60000, anim 1.0, wifi on, acc=1 rot=0; crash 0, ANR 0; reverse 8097/8091 сняты (остались чужие 8123/8765); мой http 8097 (pid 23428) и `qa-055/server.py` 8091 (pid 16456) — живы (media-test).
- **Tecno:** std **0.5.9** (vc57, 21:05:18); флаги только `gpu-compositor-active.flag`; настройки не тронуты (peak 120/min 60, stayon 7, timeout 1800000, acc=1 rot=0); awake, приложение на tenlux release-0.5.5; reverses 8091/8097 сняты; crash 0, ANR 0. ⚠️ **даунгрейд до 0.5.8.1 заблокирован системой**: `INSTALL_FAILED_VERSION_DOWNGRADE` (vc56 < 57; `-d` не помогает — release non-debuggable). Оставила Tecno на финале **0.5.9** (install -r сохранил настройки/данные). Если обязательно нужно вернуть 0.5.8.1 — только `uninstall` + install (потеря настроек/вкладок) по согласованию с lead/владельцем; иначе — финал 0.5.9 на Tecno.
