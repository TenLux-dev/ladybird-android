# Limes 0.5.2 — zoom в меню, «Недавно закрытые» и WebGPU onuncapturederror

Патч-релиз от 25 декабря 2026 для Limes 0.5.1. Три новые вещи: **масштаб страницы в меню** — «МАСШТАБ: N%», «Увеличить», «Уменьшить», «Сбросить масштаб (100%)», шаг 10%, границы 50–300%, per-tab; **«Недавно закрытые»** — список закрытых вкладок с reopen, очисткой и сохранением между запусками; **WebGPU `GPUDevice.onuncapturederror`** — необработанные ошибки вне scope приходят событием (`event.error.message`), вложенные scopes работают. База 0.5.1 (6-поточный апдейтер, markdown, Q4-срез JIT) внутри.

> **Неофициальная сборка на движке Ladybird. Не связана с Ladybird Browser Initiative.** Это не официальный релиз Ladybird.

**Как мерили.** Moto G60s (Mali-G76 MC4, 1080×2460, 120 Гц), JIT ON, прод-дефолты. QA — на кандидатах vc41; финальная 0.5.2/vc42 — тот же код + bump, смоук QA-052. Tecno не трогали.

## Что нового в 0.5.2

| Что | Результат |
|---|---|
| Zoom в меню | **50–300%**, шаг 10%, per-tab, disabled на границах; 100→300, 300→50, reset→100; RU/EN |
| «Недавно закрытые» | **ДАННЫЕ → после «История»**; reopen в новой вкладке, persist, дедуп, «Очистить список», пустое состояние; лимит 25 |
| WebGPU `onuncapturederror` | демо **PASS 7/7**; `.error.message`, `addEventListener`, вложенные scopes, render+readback; без handler'а не роняет |
| Регрессии | r32-dom **48/48**, r33-style **51/51**, все 13 страниц; x500 **106,5 / 103,7 / 103,6**, FENCE чистый; 0 крашей* |

\* Известный pre-existing PW-138 — см. «Ограничения»; финальный QA-052 — 0 крашей.

## Zoom в меню

В главном меню между «Навигацией» и «Данными» — секция **«МАСШТАБ: N%»** (EN «ZOOM: N%»): «Увеличить» (+10%), «Уменьшить» (−10%), «Сбросить масштаб (100%)». На **50%** и **300%** кнопка disabled (тап — no-op); на 100% disabled сброс. Масштаб применяется к активной вкладке и реально меняет страницу: `iw 432@100 → 392@110 → 288@150 → … → 864@50`, `dpr 2.5 → 3.75@150 → 1.25@50`; reset → 432/2.5.

**Per-tab:** tab1 150% → новая вкладка 100% → tab2 130% → переключение на tab1 показывает 150%, обратно 130%. На стартовой новой вкладки секция есть (100%, «Увеличить» работает). Поворот zoom не сбрасывает (portrait 110% → landscape → portrait 110%). RU/EN проверены сменой языка.

**WebGPU при zoom** (`webgpu-i5-test.html`): @100% — auto zero-copy; **@130%** — rect 1365×845, canvas не уезжает, HUD **120,6 fps**, layer stats 95–118, `readback=done`; **@150%** — stats 91–94 fps, rAF 120, readback done; reset→100 ~102 fps. 0 крашей.

**Исправлено в QA:** двойной `%` в «Сбросить масштаб (100%%)» (r1); рассинхрон после reload/навигации (страница 100%, меню 150%) → rev3 сбрасывает `currentZoom` при новом документе/reload/навигации. Сохранение через навигацию (per-host) — возможное развитие, не в 0.5.2.

**Оговорка:** pinch→меню **на устройстве не автоматизирован** (adb `input` одно-пальцевый, multitouch без root недоступен). Code review: pinch и меню пишут один `currentZoom`/`setZoomLevel`, меню читает `zoomPercent`; после rev3 новый документ сбрасывает zoom и для pinch. Рекомендуем pinch-смоук при приёмке.

## Недавно закрытые

**Где.** Меню → **ДАННЫЕ** → **«Недавно закрытые»** сразу после «История» (`ic_history`). Шторка «НЕДАВНО ЗАКРЫТЫЕ»: «заголовок» + «домен · время» («только что», «N мин назад»), последняя закрытая сверху. Пусто: «Пока пусто. Закройте вкладку — она появится здесь.» , без «Очистить список».

**Что умеет.** Тап → страница в **новой вкладке**, шторка закрыта, запись исчезла. Закрытие крестиком/меню, «Закрыть все вкладки» (включая активную) и последней (window.close → onClosed → closeTab → finish) — всё попадает в список. Список переживает force-stop/перезапуск (`commit()` вместо `apply()`). **Дедуп по URL**: повторно закрытый URL — одна строка сверху; reopen удаляет запись, повторное закрытие возвращает. **«Очистить список»** очищает; после повторного открытия — пусто. Лимит **25** — по коду (UI 25+ нет). Приватные/стартовая не пишутся; только http(s). RU/EN, тёмная/светлая — проверены.

**Исправлено в rev2:** close-all теряла активную вкладку (теперь и она `recordRecentlyClosed`); `apply()` → `commit()`, чтобы последняя вкладка пережила `finish()`.

**PW-138 — pre-existing краш (не регрессия).** В длинном прогоне (≈15 мин работы с вкладками) — 1 `SIGTRAP`: `ak_verification_failed` → `VERIFICATION FAILED: m_ref_count at AK/RefCounted.h:51`, стек `WebViewImplementationNative::evaluate_javascript` / `m_js_result_timer`. Код PW-138 (`b5edda25cd7`, 0.4.x) в diff zoom/recent не менялся. 4 репро — не воспроизвёлся; после перезапуска crash-буфер пуст. Отдельный тикет; в 0.5.2 не исправлялся.

## WebGPU: onuncapturederror

**Что добавлено.** `GPUDevice.onuncapturederror` и `addEventListener('uncapturederror')`: ошибки validation/OOM/internal **вне** error scope (или не обработанные scope'ом) приходят событием `GPUUncapturedErrorEvent` с `.error` (`.error.message`). Вложенные `pushErrorScope`/`popErrorScope` работают: ошибка уходит в ближайший подходящий scope. 7 файлов, +183/−13 (Rust-биндинги WebGPU, IDL, новый `gpu_uncaptured_error_event.rs`); ключевой фикс последней итерации — `GetTheParent for GPUDevice` → `None` (как у EventSource/ServiceWorkerContainer), иначе event loop умирал после первой ошибки.

**Демо `webgpu-051-uncaptured.html`: PASS 7/7** (auto, без флагов):
- **T1** scope + невалидная операция + pop → `GPUError`, uncaptured 0;
- **T2** невалидная операция вне scope → `onuncapturederror`, `event.error.message` — validation;
- **T3** `addEventListener('uncapturederror')` — listener срабатывает, `.error.message` есть;
- **T4/T5** вложенные scopes: validation×2 → inner GPUError, outer null; validation снаружи + internal внутри → inner null, outer GPUError(validation); uncaptured 0;
- **T6** рендер + readback → `readback=MATCH`, uncaptured 0 (треугольник в zero-copy, HUD 119,9 fps);
- **T7** без handler'а невалидная операция вне scope → не бросает, событий 0, canvas alive.

**Честные оговорки:** (1) одна невалидная операция может дать **2 события** — encoder- и submit/queue-уровня (каждое ровно один раз); (2) **stale-доставка**: ошибки до установки handler'а остаются в VM-логе и приходят при следующем drain (или уходят в следующий `popErrorScope`); (3) `event.error` — единый `GPUError` без подклассов; конструктор `new GPUUncapturedErrorEvent` не экспонирован; `preventDefault`/`cancelable` не заявлялись и не проверялись; (4) VM-ошибки вне scope диспатчатся в конце `submit()`/`popErrorScope()`, не мгновенно; (5) демо проверяет **validation**; OOM/internal — тот же механизм, принудительно не форсировались (T5 — фильтр internal на validation-ошибке); (6) auto-режим без `webgpu-layer.flag`; legacy-слой с флагом на rev4 отдельно не гонялся.

**Финальный QA-052 (0.5.2/vc42):** A1 **PASS 7/7** (auto, без флагов; T2/T3 — по 2 события на операцию), i6 error scopes как baseline, i5/i4 ок, zoom 100→110→reset, recent reopen ок; **r32-dom 48/48, r33-style 51/51**, r19-array 133/133, r22-sort 63/63, r23-cssom 52/52, r27-remove 37/37, r29-regexp 59/59, r30-freeze 60/60, splice 55/55, TA 57/46/66/17, webgl-texbuf 17/17; все 13 страниц; **x500 106,5 / 103,7 / 103,6** (все ≥103); `WEBGL-FENCE` все 3 чисто; **0 FATAL/SIGSEGV/ANR**; izzy install/launch — ок.

## Ограничения и известные пробелы

- **Zoom — per-tab/per-document:** reload/навигация сбрасывают к 100% (меню синхронно); per-host сохранение не входит. Pinch→меню — **code-reviewed, не проверено пальцами** (adb не умеет multitouch); рекомендуем pinch-смоук при приёмке. Шаг 10%, границы 50–300%.
- **«Недавно закрытые»:** лимит 25 — по коду (UI 25+ нет); дедуп по URL проверен; тост «Список очищен» — по коду; заголовок — последний известный.
- **PW-138 — pre-existing:** 1 `SIGTRAP` (`m_ref_count`, `evaluate_javascript`/`m_js_result_timer`) в длинном recent-прогоне; не из diff 0.5.2; 4 репро нет; отдельный тикет; в 0.5.2 не исправлялся. Остальные прогоны — 0 крашей/FATAL/ANR.
- **WebGPU A1:** 2 события на невалидную операцию; stale-доставка до handler'а; единый `GPUError` без подклассов; конструктор не экспонирован; `preventDefault`/`cancelable` не заявлялись; OOM/internal не форсировались; диспатч в конце `submit()`/`popErrorScope()`; проверен только validation; legacy-флаг отдельно не гонялся. Остальные ограничения WebGPU 0.5.0 — без изменений (см. заметки 0.5.0).
- **x500:** финальный QA-052 — **106,5 / 103,7 / 103,6** (все ≥103); `WEBGL-FENCE` чист; 0 крашей.
- **База:** 0.5.2 = 0.5.1 + zoom + recently closed + A1; отдельных изменений апдейтера/markdown/Q4 в 0.5.2 нет. Host Test262 JIT 0.5.2: **53 530 / 579 / 2 / 0**, per-file diff 0. Сравнения с Chrome не было; о паритете не заявляем.
- **Охват:** Moto G60s; Tecno не трогали; PSS/соак не измерялись. Функциональные ограничения 0.4.5–0.5.1 остаются.
- **Неофициальная сборка.** Limes 0.5.2 — неофициальная сборка на движке Ladybird (BSD-2-Clause); не связана с Ladybird Browser Initiative; не официальный релиз Ladybird.

## Обновление

- **Standard APK:** `limes-0.5.2-arm64.apk` — 95 223 277 Б (95,2 МБ), versionName `0.5.2`, versionCode **42**, SHA-256 `80bc5ac46fb6326977db956c683e9188f8d5b38fb799cfa6ff03e3c1dd1af549`. Встроенный апдейтер 0.5.1 (6 потоков, докачка, зеркала, МБ/с и ETA).
- **izzy-сборка:** `limes-0.5.2-izzy-arm64.apk` — 95 222 785 Б (95,2 МБ), versionName `0.5.2-izzy`, versionCode **1038**, SHA-256 `afcd72f0eceb189abcff8cbb89173ffaa71d6498ce0fe02c537f08f0aee8f55a`; `IZZY_BUILD=true`, без встроенного апдейтера, обновления через F-Droid. Сборка подписана TenLux; **на Moto (QA-052):** `install -r` поверх standard → vc1038/0.5.2-izzy, запуск ок (вкладка восстановилась); фич-прогон на izzy не делался.
- Обе сборки — arm64, Android 11+ (minSdk 30, targetSdk 35), подписаны тем же сертификатом TenLux (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); пакет `tech.tenlux.ladybird` не меняется, поэтому 0.5.2 ставится поверх 0.5.1 (и 0.5.0) с сохранением данных.
- **Манифест:** `https://tenlux.tech/limes/latest.json` (`url` — site-primary `https://tenlux.tech/limes/download/limes-0.5.2-arm64.apk`, `apk.mirrors` — GitHub-ассет, `izzy.mirrors`, `notes_url`/`changelog_url` на сайте) и `https://tenlux.tech/ladybird/latest.json` указывают на 0.5.2 (vc42); апдейтер 0.5.1 ходит по `mirrors`, если primary недоступен.
- **Что внутри:** 0.5.2 — JIT-сборка с прод-дефолтами; новых настроек и флагов нет. Исходники: ветка `release/0.5.2`, коммит `04679ec94913606c385b0f9546d62514167b61ab` (стек `755d137d55b` → zoom → recent → A1 → bump; 17 файлов, +502/−15). Сборка: standard 409 с, izzy 81 с; `apksigner` OK; JIT ON; `aapt2`: 42/0.5.2, 1038/0.5.2-izzy.
- **Ссылки:** сайт — [tenlux.tech/limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); страница релиза — [tenlux.tech/limes/release-0.5.2](https://tenlux.tech/limes/release-0.5.2/); GitHub — [release v0.5.2](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.2); бенчи — [Limes Bench](https://tenlux.tech/limes/lab/); changelog — [changelog.json](https://tenlux.tech/limes/changelog.json).
- **На сайте:** EN-версия лендинга аудита — [tenlux.tech/audit/?lang=en](https://tenlux.tech/audit/?lang=en) (RU — [/audit/](https://tenlux.tech/audit/)); live-проверка 68/68 PASS.

## Контрольные суммы
- `limes-0.5.2-arm64.apk` — 95 223 277 Б, versionCode 42, versionName 0.5.2, SHA-256 `80bc5ac46fb6326977db956c683e9188f8d5b38fb799cfa6ff03e3c1dd1af549`.
- `limes-0.5.2-izzy-arm64.apk` — 95 222 785 Б, versionCode 1038, versionName 0.5.2-izzy, SHA-256 `afcd72f0eceb189abcff8cbb89173ffaa71d6498ce0fe02c537f08f0aee8f55a`.
