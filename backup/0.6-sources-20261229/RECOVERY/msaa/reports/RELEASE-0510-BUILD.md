# RELEASE-0510-BUILD — 0.5.10 release (std vc58 + izzy vc1050): W4 ON + FF-флик ON + raster 1.0 + пасхалка

**Дата:** 29.12.2026 00:10–00:30 VLAT. **GO владельца:** RC одобрен («свайп супер приятный») → фиксируем FF default ON + raster 1.0 + W4 + пасхалка. **НЕ ПУБЛИКОВАТЬ самому** — публикация у lead/site-release/writer. **q4-jit-dev.**
**Ветка:** `feat/059-0.5.10-rc` @ **`ddf598ef20b6`** (merge `feat/059-ff-fling` c55dad83f053 + `feat/059-placeholder-easter` 90b4d232499c от `bbbda77f7e2b`; конфликт только `build.gradle.kts`; RC-коммит: FF default ON, raster 1.0 default). Манифест release-чистый (`debuggable`/`profileable` — 0 вхождений на коммите). Сборка в `/root/lb-msaa` (после — clean `feat/057-candidate`).

## Артефакты (в `release-058/release-0510/`)
| | STD | IZZY |
|---|---|---|
| APK | **`Limes-0510-release.apk`** | **`Limes-0510-izzy-release.apk`** |
| Алиас | `limes-0.5.10-arm64.apk` (тот же файл) | `Limes-0510-vc1050-izzy.apk` (тот же файл) |
| Размер | **95 676 951 Б** | **95 676 439 Б** |
| sha256 | **`c3d7862a6506ce0ec3c232db326cdc9bd8cabafd3a09dc76fab104706bd2201c`** | **`7062dc996fc677031af3cfcf2738601f6f1dd179d7c786b78f3ff13cda9cf20f`** |
| aapt | `versionCode='58' versionName='0.5.10'` | `versionCode='1050' versionName='0.5.10-izzy'` |
| Подпись | TenLux cert `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917` | тот же |
| Лог | `build-0510-release.log` (224 с, rc=0) | `build-0510-izzy.log` (327 с, rc=0) |

Сверено `e2/verify-apk.sh` (size/sha/version/cert — совпали). RC-сборка (`Limes-0.5.10-rc.apk`, sha `2acf7ec2…c310c`) — тот же коммит/код, отличается только подписью/таймстампом сборки; release APK — отдельная сборка из `ddf598ef20b6`.

## Состав 0.5.10 (= 0.5.9 + W4 default ON + FF-флик + пасхалка + raster 1.0 default)
- **W4 scrollbar-wait-content (default ON)** — scrollbar-only damage у правого края расширяется до полного растра; scrollbar не убегает вперёд контента (воблинг Tecno).
- **FF-флик 5b-3 (default ON; off: `ff-fling-off.flag`)** — `exp(-k·dt)` k=1.25/с, k_eff по каденции, quad exp 2.33/vref 10000, carry 0.68/пороги 1500/1500/cap 22000, stop 25. A/B: Moto single 1664/1662→3514/3523 (+111%), repeat 2983/3114→12897/12877 (+315%/×3.7); Tecno single 1333→2757–2820 (+107%), repeat 2529/2550→10288/10264 (+305%/×4.1); medium 571–572 (Moto) / 440–448 (Tecno) = коридор FF/Vedalia (586–587 / 433–504); без overshoot.
- **Пасхалка** (vc58, 1× на версию, `last_seen_version_code`): «Помогите, я запер…» / “Help, I am trapped…” — typewriter→hold→backspace→обычный hint; стоп на focus/input/onPause; reduced-motion static.
- **Raster scale 1.0 default** (`AndroidHardwareBufferSurface.cpp`: permille=0; 0.75 только `raster-scale.flag=0.75`; `raster-scale-off.flag` — 1.0). S0: 0.75 vs 1.0 без разницы (Moto 8.34/8.33, Tecno 16.77/16.75); визуал RC одобрен владельцем.
- **0.5.9-база:** security picks #19920 (extension referrer) + #20378 (HSTS trailing dot), 0.5.8.1 hotfix и всё из 0.5.8.

## QA-гейт release APK (Moto; std `Limes-0510-release.apk`; `dirtydom/rc0510/`, `qa-055/tests-rel0510.json`)
- **Install surface:** `install -r` поверх 0.5.9 vc57 → Success; `vc58 / 0.5.10`; cold launch ок.
- **Пасхалка (first-launch):** первый запуск после апгрейда → UI dump: `Помогите, я запер…` (оба поля hint), logcat `PLACEHOLDER-EGG: сценка показана (versionCode=58)`; **второй запуск** → обычный hint «Введите адрес или запрос» → **ровно 1 раз ✓**.
- **13 стр:** **744 pass / 0 fail, crash 0** (13/13; `tests-rel0510.json`).
- **x500 ×3: 104.2 / 104.3 / 104.2 → median 104.2 ≥ 104 ✓**; FENCE чист: created 3628/3605/3502, gpu_waits 3360/3360/3240, timeouts/fallbacks/failures 0, bad=0.
- **scroll_probe:** tenlux median **8.34**, p95 15.89, p99 16.8, max 16.89, jank15 7.2%, fps **112.0**; wiki — median **8.36**, p95 58.71, p99 328.5, max 495.9, jank15 27.7%, fps 63.45 (**в этом прогоне remote-вики поймала load-столл**; на RC-прогоне wiki 8.34/p95 16.69/jank 7.2%; remote-вики нестабильна — честно отметить).
- **W4/FF smoke:** W4-инвариант при FF ON — scrollbar-column 0/0 (Tecno gpu-diag ×2 на `0.5.9-ff`, тот же код); FF ON — single/repeat A/B на RC-коде (выше); pixel/ghost RC vs 0.5.9: mean_abs 0.207, changed 0.13%.
- **0 FATAL/ANR:** crash buffer 0, picks crash 0, x500 bad=0.
- **IZZY:** install → `vc1050 / 0.5.10-izzy` → launch tenlux → OK, crash 0 ✓.
- **Устройства (final):** **Moto — 0.5.9 vc57 clean** (pm clear → install 0.5.9; flags gpu-compositor-active only, unlocked, tenlux, stayon 0/60000, crash 0). **Tecno — 0.5.10 release (vc58; данные сохранены, lastSeen=58 → пасхалка не показывалась; flags gpu-compositor-active only, unlocked, tran=120/peak=120/min=60, stayon=7/timeout=1800000, crash 0).** lb-msaa clean (`feat/057-candidate`); 8091 — qa-055 server (оставлен).

## Notes (RU/EN — см. `release-0510/notes-ru.md`, `notes-en.md`)
- **RU:** воблинг Tecno: скроллбар больше не убегает вперёд контента (W4); флик как Firefox/Vedalia — повторный флик подхватывает импульс (single +111%, repeat ×3.7 на Moto; medium короче — как в FF); raster 1.0 в движении (полное разрешение; 0.75 — флагом); первый запуск после обновления — маленькая пасхалка «Помогите, я запер…».
- **EN:** Tecno wobble fixed — the scrollbar no longer runs ahead of the content (W4); Firefox/Vedalia-like fling — repeat flicks carry momentum (single +111%, repeat ×3.7; medium shorter, like FF); dynamic raster scale 1.0 while scrolling (full resolution; 0.75 via flag); first launch after update — a tiny placeholder easter egg “Help, I am trapped…”.

## Дальше
Публикация (сайт/GitHub/mirror/VK) — lead/site-release/writer. Обновление-манифест (latest.json) — по процедуре релиза. 0.5.10 не выпущена, пока lead не запустит публикацию.
