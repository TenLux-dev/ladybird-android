# 0.5.7 release build record (std + izzy) — 28.12.2026 08:10 VLAT

**Код:** `6b348ef91a9` = candidate-6 (`015624cbd6c`: candidate-5 `cc9df74033e` + inline-clip fix) + только versionName `0.5.7` (diff 1 строка; ветка `feat/058-candidate-6`, worktree `/root/lb-cand6`). Landscape-фикс msaa (`f1b1c92e358`, vc54/0.5.8) в 0.5.7 НЕ входит — это следующий релиз 0.5.8.

## STD

| | |
|---|---|
| APK | `Limes-057-release.apk` (алиас `limes-0.5.7-arm64.apk`, тот же файл) |
| Размер | **95 635 039 Б** |
| sha256 | **`a1f251c4c43ae67ba3b98577d2a3c5ef6e5da445e3289a32d58311b5b7168c27`** |
| badging | `package: name='tech.tenlux.ladybird' versionCode='53' versionName='0.5.7'` |
| Подпись | TenLux cert SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917` (= candidate-6) |
| Сборка | `build-release-057.log` — gradle rc=0 elapsed 327s, BUILD=OK, 07:55:39 (`build-apk.sh 6b348ef91a9`) |

**Tecno KL7 `install -r`:** Success 07:56:38 (vc53=vc53, данные сохранены): было 0.5.8-candidate/vc53 → **0.5.7 / vc53**; флаги: только `gpu-compositor-active.flag`; stayon=7 / timeout=1800000 не трогал; unlocked; GPU-GATE Mali-G57 → rv2off (mali_g57=true); SWAPCHAIN 1080×2328 images=1 presentMode=1000111001; **FATAL/ANR=0, crash пуст**; focus LadybirdActivity; страница release-0.5.5 отрисована (`tecno-057-release-first.png`). Оставлено владельцу.

## IZZY

| | |
|---|---|
| APK | `Limes-057-izzy-release.apk` (алиас `Limes-057-vc53-izzy.apk`, тот же файл) |
| Размер | **95 634 543 Б** |
| sha256 | **`c74d569fe3e603ad6e72ae38aae8531955b4e28c32af8d0aee3906894242c9bd`** |
| badging | `package: name='tech.tenlux.ladybird' versionCode='1045' versionName='0.5.7-izzy'` |
| Подпись | TenLux cert `340eca92…639f917` (тот же) |
| Сборка | `build-release-057-izzy.log` — `assembleIzzyRelease` (`e2/build-izzy.sh 6b348ef91a9`), elapsed 83s, BUILD=OK, 08:05:21; `AndroidHardwareBufferSurface.cpp.o` пересобран 08:04:10 после checkout → release-код, без landscape-фикса |
| Флавор | `izzy`: `versionCode=1045`, `versionNameSuffix="-izzy"`, `BuildConfig.IZZY_BUILD=true` (без встроенного апдейтера и разрешения на установку APK) |

**Moto G60s смоук:** до — landscape APK vc54; `install -r -t` izzy → Success 08:06:15; запуск tenlux → **vc1045 / 0.5.7-izzy**; флаги только `gpu-compositor-active.flag`; unlocked; focus LadybirdActivity; **FATAL/ANR=0, crash пуст**; GPU-GATE Mali-G76 → rv2on; SWAPCHAIN 1080×2285 images=5 presentMode=2; `moto-izzy-first.png` (mean 31.9 — тёмная тема tenlux). (Прим.: ложные «FATAL=1» в подсчёте — совпадение строки adbd с текстом grep-команды; crash buffer пуст.)
**Moto после:** uninstall izzy → install **std `Limes-057-release.apk`** → vc53/0.5.7, флаги чистые, unlocked, focus LadybirdActivity, 0 FATAL, crash пуст; stayon 0 / timeout 60000 / accel 1 / rot 0; `moto-057-std-first.png`.

## Кому передано
- `lead`, `site-release-057` (staging std+izzy), `release-writer-057` (notes/VK цифры) — sha/размер/commit/смоук отправлены 08:06–08:11.
- `q4-qa` (candidate-6 смоук, FYI): x500 median 105.0 (n=5; 103.3–106.2), scroll 9/9 good (8.35), 0 крашей — `QA-058-CAND6.md`.

## Артефакты
`Limes-057-release.apk`, `limes-0.5.7-arm64.apk`, `Limes-057-izzy-release.apk`, `Limes-057-vc53-izzy.apk`, `build-release-057.log`, `build-release-057-izzy.log`, `e2/build-izzy.sh`, `cand058/{apply_c6.py,make_izzy_script.py}`, `tecno-057-release-first.png`, `moto-izzy-first.png`, `moto-057-std-first.png`.
