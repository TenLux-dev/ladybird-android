# RELEASE-058-DRAFT — 0.5.8 финал: notes/VK заморожены, ждём live-check + «выпускай» (не опубликовано)

**Статус на 28.12.2026 16:18 VLAT:** ✅ **0.5.8 ОПУБЛИКОВАН.** GO владельца; deploy завершён 16:14 (`LIMES 0.5.8 DEPLOY DONE`), live-check OK: `release-0.5.8` RU 200 (119 851 Б) / EN 200 (97 956 Б), `limes/latest.json` и `ladybird/latest.json` = **0.5.8 / vc55 / izzy 1047**, sha std `5afe4496…` / izzy `175d00bd…` (сервер), `public-notes-ru.md` sha `8d62e171…` (= frozen notes); GitHub `v0.5.8` — 4 ассета (id см. API), mirror `ladybird.tenlux.tech` → 0.5.8/55/1047; docs обновлён (`update_docs_058.log`). **site-release: `check_live_058.py --all` → `LIVE LIMES 0.5.8 (vc55 std + vc1047 izzy) CHECK OK (+ github/mirror/docs)`; IndexNow: api.indexnow.org 200, yandex 202 (7 URL).** **VK-пост опубликован 16:17:** `wall.post` → **post_id 65**, **https://vk.com/wall-242188499_65** (канон. vk.ru/wall-242188499_65); readback — публичная страница (vk.ru), все 4 абзаца совпали с `VK-POST-058.md`; API `wall.get` с групповым токеном недоступен (error 27). Файлы: `vk_post_058_result.json`, `vk_post_058_readback.json`. 0.5.7 — VK post_id 64 (https://vk.com/wall-242188499_64).

## Комплект (frozen)

| Файл | Размер | SHA-256 | Примечание |
|---|---:|---|---|
| `release-058/release-058-notes.ru.md` | **92 462 Б** | `8d62e171af1894dc6def0af6d35921be76498325570d72bd1e31cc7af4308bd6` | 283 строки, **23 H2**, 3 таблицы, плейсхолдеров нет |
| `release-058/release-058-notes.en.md` | **71 288 Б** | `551a06da620c538111b69ae60c2a7752733642d845fb27556350b2be000812b6` | 284 строки, 23 H2, 3 таблицы |
| `release-058/VK-POST-058.md` | **2 664 Б** | `e96aab96233d1b796b8688f3004418c2c9bc7ecbc077c71de597e4791c4f49f9` | 4 абзаца, 1 ссылка (UTM `limes_058`), 🧩; не отправлен |
| `release-058/vk_post_058.py` | — | — | dry-run ok; `--send` после live-check (сам проверяет live); `--readback` |
| `release-058/RELEASE-058-WIP.md` | — | — | **устарел** (черновик; оставлен для истории) |

Структура notes: H1 → `**Как мерили.**` → `## Что нового в 0.5.8` → 6 новых разделов (`landscape починен`, `скроллбар «Минимал»`, `DNS-auto-retry`, `автоскрытие адресной панели через 6 с`, `W2b`, `B3.1/B3.4a/B3.5`) → перенесённые 0.5.7-разделы (отрисовка на Tecno/rv2off, inline-clip, Classic-скроллбар, shift-opt/dirty/multi-rect, 0.5.6-pre UX, 0.5.6-pre A3H/Q4V2/DNS-UX, upstream, present-auto/x500, DNS-шторка, close-all/new-tab, Q1, p4/int32) → `Что не вошло`, `Ограничения и известные пробелы`, `Обновление`, `Контрольные суммы`. 3 таблицы; md-ссылки в «Обновлении». 0.5.7-исторические упоминания сохранены где уместно.

## Артефакты 0.5.8 (финал; проверено release-writer 10:34 + q4-jit/msaa)

| | STD | IZZY |
|---|---|---|
| APK | `Limes-058-release.apk` → `limes-0.5.8-arm64.apk` | `Limes-058-izzy-release.apk` → `limes-0.5.8-izzy-arm64.apk` |
| Размер | **95 648 307 Б** | **95 647 807 Б** |
| SHA-256 | **`5afe4496890ca7701e7b6350a62ee82ba83b67b9080939a761464810564f918f`** | **`175d00bd397ee6eabe95f858bd17e753269989ecc122604be3fde8812b8631aa`** |
| Badging | vc **55** / versionName **0.5.8** | vc **1047** / versionName **0.5.8-izzy** |
| Подпись | TenLux `340eca92…` | TenLux `340eca92…` |
| Коммит | `3d93b1bb434814db66085440b8b3e9e7ec4d1b47` (`feat/058-final-integration`) | тот же |
| Сборка | `build-release-058-final2.log` (110 с) | `build-release-058-izzy2.log` (108 с) |

**Не использовать:** `Limes-058-base-release.apk` / `Limes-058-base-izzy-release.apk` (от `1c33ffd58a7`, izzy vc1046), `Limes-058-candidate15/16`, `Limes-058-scrollbar-minimal.apk` и прочие тестовые — только финальные std/izzy. (vc1046/`4d00eec0…` — DONT-USE; в notes не упоминается.)

## Состав 0.5.8

- База **0.5.7** (UX-пакет из 0.5.6-pre, A3H, Q4 V2, DNS-UX, 0.5.5, upstream 2026.53, present-auto, DNS-шторка, close-all/new-tab, Q1 42.2, p4 75.3/74.8, rv2off-гейт + inline-clip fix, shift-opt/dirty/multi-rect opt-in) + **landscape-fix** (`f1b1c92e358` recreate + `525760ba416` FIFO; подтверждено владельцем, Tecno vc55; 2 цикла; портрет 110–114 fps; landscape 20→8 — не оптимизировали; причина — hybrid `rejected>24`).
- **«Минимал»** (`49005c8fa69`): третий стиль; цикл Системный→Классический→Минимал; pill 12 px + канавка 2 px + блик 1 px ВНУТРИ по центру (inset 12), длинной линии нет; Classic не тронут; пиксельно Moto+Tecno; UI live/persist; 0 FATAL.
- **W2b** (`3f1bde8c9e6`): decay `0.975^(dt·120)`, wall-time, не зависит от скачков refresh rate; Moto 120 Гц +31.2 px (~1%) — в шуме; Tecno fling ok; строгое до/после на Tecno не снято.
- **DNS-auto-retry** (`35bbe306fc3`): при SECURE_DNS_DOWN до 3 автоперезагрузок 1.5/4/8 с до заглушки; probe ok на заглушке → авто-перезагрузка; T1/T2/T2b ок (Moto candidate12); T3/T4 на порте не перепроверялись.
- **Автоскрытие адресной панели** (`ce5a57e07b6`): 6 с бездействия; тап по странице / скролл вверх; не прячется при фокусе URL/IME/трее/попапах/fullscreen/стартовой/загрузке; Moto candidate14; часть кейсов не перепроверялась (стартовая/EN/landscape/тап по ссылке/живой флинг).
- **B3.1** (`18e03c753cd`→`50c3e0c69fa`): mutex `DisplayListRasterCache`; **B3.4a** (`2e414d62621`→`88d9d7131c0`): `flush_batched_blits()` в `push_direct_alpha`; **B3.5** (`83c2f49bfcd`→`d7fc18e42b5`): AHB stride `lockAndGetInfo` + `clear` scaled.
- **Не вошло:** B3.2 (откачен, +49% DRAW), B3.3 (анализ, кода нет), B3.4b (отложено), 6A-кандидат (закрыт), dpr из окна (отложено); extras/Q2/`03fb`/`dbd`/ASurfaceControl/1b шевроны/DNS-хвосты — как в 0.5.7-«не вошло».

## QA / смоук

- **candidate15** (`QA-058-CAND15.md`, Moto, vc55): **x500 median 105.1** (104.8/105.1/105.1; 3/3 ≥104; fence чист); **scroll 6/9 good** (good 8.34–8.38, +8.58; p95 41.6–49.2; jank 19–48; 2 slow 33.40/33.43 + 1 mid 16.66 — би-модальность Moto в том окне); 0 FATAL/ANR. `QA-058-CAND6.md`: 0.5.7/cand6 x500 105.0, scroll 9/9 good.
- **Финал:** `FINAL-RELEASE-058-RESULT.md` — смоук Moto candidate16 (wiki/tenlux/landscape/auto-hide; FATAL=0); **финальные std и izzy** установлены/проверены (0.5.8 / 0.5.8-izzy; izzy: запуск ok, tenlux mean 32.9, FATAL=0); **Tecno — на финале 0.5.8 (vc55)** (установлен; отдельного смоука финала на Tecno не было; landscape/«Минимал» — на тестовых vc55).
- Known issues: Moto 120 Гц-гонка (обход 60 Гц); лёгкий «воблинг» (Tecno, minor); landscape fps ниже (20→8; hybrid rejected>24; не оптимизировали). Q1/p4/13 страниц на 0.5.8 не перемерялись (как 0.5.7: Q1 42.2, p4 75.3/74.8, 13 PASS). Отдельного полного QA-вердикта на 0.5.8 нет.

## Что осталось (выполнено 16:14–16:17)

**✓ Сделано:** deploy (`LIMES 0.5.8 DEPLOY DONE` 16:14) → live check OK (моя проверка 16:14; release RU/EN 200, latest 0.5.8/55/1047, sha std/izzy на сервере совпали, public-notes sha = frozen) → GitHub v0.5.8 4 ассета → mirror 0.5.8/55/1047 → docs → **VK `vk_post_058.py --send` 16:17 → post_id 65, https://vk.com/wall-242188499_65**, readback публичной страницы (vk.ru) — 4 абзаца совпали; ссылка с UTM `limes_058` на live release-0.5.8 (200).

1. ~~**site-release:** staging → validate → Chrome → docs → deploy/GitHub/mirror/docs → check_live~~ ✓
2. **«Выпускай» владельца.**
3. После live-check — **VK:** `python release-058/vk_post_058.py --send` (внутри сам проверяет live: release-0.5.8 200, latest 0.5.8/55), затем readback публичной страницы, id/URL в state; обновить этот DRAFT (`vk_post_058_result.json`, `vk_post_058_readback.json`).
4. 0.5.7-артефакты не трогать.

## Источники (прочитаны)

`FINAL-RELEASE-058-RESULT.md`, `QA-058-CAND15.md`, `QA-058-CAND6.md`, `SCROLLBAR-MINIMAL-RESULT.md`, `LANDSCAPE-FIX-RESULT.md`, `W2B-RESULT.md`, `DNS-AUTO-RETRY-058.md`, `BAR-IDLE-AUTOHIDE-RESULT.md`, `IMPROVEMENTS-058-q4.md` (B3.1/B3.4a/B3.5/B3.2), `CANDIDATE15-INTEGRATION-RESULT.md`, `CANDIDATE-6-VERIFY.md`, `CANDIDATE-058-INTEGRATION.md`, `QA-057-GO.md`, `SCROLLBAR-1B-GROOVE.md`, `MOTO-60HZ-RESULT.md`, `INLINE-CLIP-LOCAL-RESULT.md`; `release-057-notes.*`; `Get-FileHash`/`aapt2` (release-writer, 10:34).
