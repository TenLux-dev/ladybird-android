# RELEASE-058-FINAL-CHECK — независимая финальная сверка 0.5.8 (std + izzy), q4-jit-dev

**Проверено:** 28.12.2026 10:36–10:40 VLAT инструментом `e2/verify-apk.sh` (size, sha256, `aapt dump badging`, `apksigner --print-certs`), `git` по `/root/lb-sb`, чтением `FINAL-RELEASE-058-RESULT.md`. **Публикация — только по «выпускай» владельца (ждём; 0.5.8 не опубликован).**

## ФИНАЛ — сверено ✓

| | STD | IZZY |
|---|---|---|
| APK | **`Limes-058-release.apk`** | **`Limes-058-izzy-release.apk`** |
| Алиас (обновлён мной) | `limes-0.5.8-arm64.apk` = **тот же файл** (sha `5afe4496…`, 95 648 307 Б) | `Limes-058-vc1047-izzy.apk` = **тот же файл** (sha `175d00bd…`, 95 647 807 Б) |
| Размер | **95 648 307 Б** | **95 647 807 Б** |
| sha256 | **`5afe4496890ca7701e7b6350a62ee82ba83b67b9080939a761464810564f918f`** | **`175d00bd397ee6eabe95f858bd17e753269989ecc122604be3fde8812b8631aa`** |
| `aapt dump badging` | `versionCode='55' versionName='0.5.8'` ✓ | `versionCode='1047' versionName='0.5.8-izzy'` ✓ |
| Подпись | TenLux cert SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917` ✓ | тот же ✓ |
| Коммит | **`3d93b1bb434814db66085440b8b3e9e7ec4d1b47`** (`feat/058-final-integration`, `/root/lb-sb`) | он же (izzy flavor: vc1047, suffix `-izzy`) |

Совпадает с цифрами msaa/lead (`FINAL-RELEASE-058-RESULT.md`): sha std `5afe4496…`/izzy `175d00bd…`, размеры, badging, cert.

## Состав финала — сверено по `git log` (линейная цепочка)

`3d93b1bb434` (release-bump: **только** `UI/Android/build.gradle.kts`: `versionName "0.5.8-candidate16"→"0.5.8"`, izzy `versionCode 1045→1047`; std vc55 не менялся)
← `c645e0cf104` candidate16 (интеграция + B3.5)
← `d7fc18e42b5` B3.5 (cherry-pick `83c2f49bfcd`: copy_into_bitmap stride lockAndGetInfo; clear scaled surface)
← `49061e11a72` candidate15
← `88d9d7131c0` B3.4a (cherry-pick `2e414d62621`: flush в push_direct_alpha)
← `50c3e0c69fa` B3.1 (cherry-pick `18e03c753cd`: Mutex DisplayListRasterCache)
← `ce5a57e07b6` auto-hide адресной панели
← `35bbe306fc3` DNS auto-retry
← `3f1bde8c9e6` W2b fling + diag
← `49005c8fa69` «Минимал» (0.5.7-код + landscape + groove/Classic + rv2off G57-гейт + shift opt-in + dirty opt-in)

**Не вошло (сверено с FINAL-RELEASE):** B3.2 LCD-ключ (откат), B3.3 (кода нет), B3.4b clear old-replay, AHB headroom/usage, B2 opt#1, эксперименты tiled-scratch-h1.

## Артефакты/алиасы
- `limes-0.5.8-arm64.apk` — **перезаписан финальным std** (был черновик `b18bb475…` от `1c33ffd58a7`) → теперь sha `5afe4496…` ✓.
- `Limes-058-vc1047-izzy.apk` — создан из финального izzy (sha `175d00bd…`) ✓.
- Черновой izzy vc1046 (`4d00eec0…`, commit `56595e022b5`) переименован в `DRAFT-Limes-058-izzy-vc1046-DONT-USE.apk`, чтобы не попал в раздачу.
- Базовые/тестовые: `Limes-058-base-release.apk`/`Limes-058-base-izzy-release.apk` (от `1c33ffd58a7`), `Limes-058-candidate15.apk` (`1b7b57f4…`), `Limes-058-candidate16.apk` (`34da3b13…`), `Limes-058-b3mutex.apk` (`885d2a09…`), `Limes-058-b3glyphlcd.apk` (`cbd849fb…`, откачен), `Limes-058-scrollbar-minimal.apk` (`f4cec3bf…`).

## Устройства (read-only, 10:38)
- **Moto ZY22DZVLMC:** `versionCode=55 versionName=0.5.8`, флаги только `gpu-compositor-active.flag` — финал std установлен и смоукнут (msaa: wiki/tenlux/auto-hide/DNS/0 FATAL; `FINAL-RELEASE-058-RESULT.md`).
- **Tecno (телефон владельца):** сейчас **`versionCode=55 versionName=0.5.8-candidate10`** (W2b-кандидат, НЕ финал 0.5.8; flags только gpu-compositor-active, unlocked, stayon=7/timeout=1800000, rot=0) — **финальный 0.5.8 на Tecno не установлен**; надо поставить `Limes-058-release.apk` (`install -r`, vc55=vc55, данные сохраняются) по слову lead/владельца (телефон не трогал). После установки — проверить vc55/0.5.8, флаги, 0 крашей.

## Известные ограничения 0.5.8 (в notes)
- **Moto 120 Гц** быстрый скролл — тайминг-гонка (60 Гц чисто; 120 Гц — порча; rv2on/rv2off; gpu-sync не лечит). Tecno 60 Гц — чисто.
- **Landscape** — исправлен в 0.5.8 (recreate swapchain при mismatch/SUBOPTIMAL + FIFO presentMode в landscape); fps в landscape не оптимизировали.
- «Воблинг» низа страницы на Tecno при быстром скролле — minor, не исправлен.
- Состав 0.5.8: 0.5.7-код + landscape + «Минимал» + W2b + DNS-auto-retry + auto-hide + B3 (Mutex/flush/stride/clear).
