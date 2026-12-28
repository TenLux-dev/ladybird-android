# FINAL-INTEGRATION-PLAN-058 — финальная сборка 0.5.8: что с чем мержить

**Дата:** 28.12.2026, 10:06–… VLAT · черновик (обновляется по мере B3.3/B3.4).

## Цепочка коммитов (линейно, от release-кода 0.5.8)
```
1c33ffd58a7  0.5.8 release base (vc55 / 0.5.8): 0.5.7 + landscape-fix (525760ba416, f1b1c92e358) + inline-clip-local
└─ 49005c8fa69  scrollbar «Минимал» (третий стиль) — принят, в финале
   ├─ 3f1bde8c9e6  W2b: fling decay wall-time 120 + diag (QUADPLAN-EXIT/RT-DIAG, под gpu-diag.flag)
   │  └─ 35bbe306fc3  DNS auto-retry (порт 1ea2de6f22d; CONNECT_FAILED fix)
   │     └─ ce5a57e07b6  chrome: автоскрытие адресной панели по бездействию (6 с) + тап/скролл-вверх
   └─ 18e03c753cd  B3.1 reliability: recursive_mutex в DisplayListRasterCache (+ build.gradle versionName→candidate11)
      ├─ (B3.2 02fc7164b50 — ОТКАЧЕН: LCD-ключи glyph-рана, регрессия; НЕ включать)
      ├─ B3.3 ??? (CACHED_PLAN viewport/DPR + dpr из окна) — ждём коммит
      └─ B3.4 ??? — ждём
```
- Ветка B3: `feat/058-b3-reliability` в `/root/lb-b2` (сейчас @`18e03c753cd`).
- Моя цепочка: `feat/058-bar-idle-autohide` @`ce5a57e07b6` (`/root/lb-sb`).

## Интеграционная ветка (черновик уже создан в `/root/lb-sb`)
`feat/058-final-integration` = `ce5a57e07b6` + cherry-pick `18e03c753cd` (B3.1) → **`50c3e0c69fa`** — применился ЧИСТО (файлы B3.1: `DisplayListRasterCache.h/.cpp`, `build.gradle.kts`; с моими не пересекаются; `git cherry-pick -x`).
Осталось: cherry-pick B3.3, B3.4 (по мере готовности; возможно конфликты, если трогают `presenting/*`, `SkiaPainter.cpp` — у меня в `presenting/mod.rs`+`layers.rs` только diag-строки под `gpu-diag.flag`).

## Что сделать перед финальной сборкой
1. В интеграционной ветке выставить `UI/Android/build.gradle.kts`: `versionCode = 55`, `versionName = "0.5.8"` (сейчас там `candidate11` от B3.1; для тестовой сборки — `0.5.8-candidate15`). Проверить izzy-вариант (`versionCode 1046/1047`) — отдельно.
2. (опц.) Решить судьбу тест-диагностики из `3f1bde8c9e6`: `QUADPLAN-EXIT` (layers.rs) и `RT-DIAG` (presenting/mod.rs) — под `gpu-diag.flag`, на поведение не влияют; для чистоты релиза можно оставить (полезно для будущих замеров) или выкинуть отдельным коммитом (тогда W2b-часть — только `WebView.kt` строка decay). Рекомендую оставить под флагом.
3. Сборка: `p418-build-final.sh` (по образцу p417) → `Limes-058-final.apk`; versionName 0.5.8; vc55.
4. Смоук на Moto (Tecno не трогаем — candidate10): wiki/tenlux — скролл/флинг, автoскрытие панели (6 с → тап/скролл вверх), DNS-авторетрай (T1 короткий обрыв / T2 длинный → stub → T2b восстановление), Minimal scrollbar, landscape FIFO (поворот), 0 FATAL. B3.1 (mutex) — смоук B3.1 уже был (q4-jit).
5. Проверить, что после merge нет регрессий: `git diff 49005c8fa69..50c3e0c69fa --stat` (ожидается: LadybirdActivity/WebView/DisplayListRasterCache/SkiaPainter(+B3.3)/build.gradle + diag).
6. Финальный APK + sha → отчёт/notes (release-writer-057), izzy — пересборка с тем же кодом.

## Кто собирает
Предложение: интеграционную ветку/сборку делает webgpu-msaa-dev (ветка уже в `/root/lb-sb`, B3.1 cherry-pickнут); q4-jit присылает B3.3/B3.4 коммиты и, если нужно, ревьюит итоговый diff. Либо q4-jit собирает — тогда я отдаю готовые хэши/ветку. Ждём ответ q4-jit.

## Открытые вопросы
- B3.3/B3.4: хэши, файлы, нужен ли отдельный билд/смоук до интеграции.
- Нужна ли отдельная проверка B3.3 на Moto до merge (q4-jit уже будет гонять).
- Точное имя финального APK (`Limes-058-release.apk` / `Limes-058-final.apk`) и izzy-версии (vc1046→1047?).
