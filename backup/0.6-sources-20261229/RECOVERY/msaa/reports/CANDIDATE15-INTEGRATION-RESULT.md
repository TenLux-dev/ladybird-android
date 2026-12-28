# CANDIDATE15-INTEGRATION-RESULT — интеграционная тест-сборка 0.5.8-candidate15: `ce5a57e07b6` + B3.1 Mutex + B3.4a flush push_direct_alpha; смоук Moto: wiki/tenlux/флинг, auto-hide, DNS auto-retry (T1/T2/T2b), 0 FATAL

**Дата:** 28.12.2026, 10:06–10:18 VLAT · Ветка **`feat/058-final-integration`** (worktree `/root/lb-sb`), отчёт-план `FINAL-INTEGRATION-PLAN-058.md`.

## Состав интеграции (ветка `feat/058-final-integration`, линейно)
```
49061e11a72  0.5.8-candidate15: versionName bump (тест-сборка)
88d9d7131c0  B3.4a reliability: flush queued batched cached-content blits in SkiaPainter::push_direct_alpha (cherry-pick 2e414d62621)
50c3e0c69fa  B3.1 reliability: DisplayListRasterCache public methods serialised by a recursive mutex (cherry-pick 18e03c753cd)
ce5a57e07b6  chrome: автоскрытие адресной панели по бездействию (6 с) + тап/скролл вверх
35bbe306fc3  task-218: DNS auto-retry (порт 1ea2de6f22d)
3f1bde8c9e6  W2b: fling decay wall-time 120 + diag (QUADPLAN-EXIT/RT-DIAG под gpu-diag.flag)
49005c8fa69  scrollbar «Минимал» (третий стиль)
1c33ffd58a7  0.5.8 release base (vc55 / 0.5.8: 0.5.7 + landscape-fix + inline-clip-local)
```
- **Cherry-pick B3.1 (`18e03c753cd`) — чисто**, без конфликтов (файлы: `DisplayListRasterCache.h/.cpp`, `build.gradle.kts` versionName→candidate11).
- **Cherry-pick B3.4a (`2e414d62621`) — чисто** (файл: `SkiaPainter.cpp`, +3 строки: `flush_batched_blits();` в начале `SkiaPainter::push_direct_alpha` + комментарий).
- **B3.2 (`02fc7164b50`, LCD-ключи glyph-рана) — НЕ включён** (откачен q4-jit: регрессия без выигрыша).
- **B3.3 — кода нет** (закрыт анализом q4-jit: `build_quad_plan` не читает viewport/DPR; `PlanCacheKey` полон; dpr из окна — отложено).
- versionName: `0.5.8-candidate15` (commit `49061e11a72`; vc55). Для финала: `versionName "0.5.8"` тем же кодом.

**APK:** `Limes-058-candidate15.apk` — 95 647 891 Б, sha256 `1b7b57f4f9cfc5c299fa4c2ac2a5e2bae85acbc04701225bf52c7d2423de5673`, **vc55 / 0.5.8-candidate15** (p418 `p418-build-candidate15.sh`, `build-candidate15.log`, 349 с).

## Ревью B3.1 / B3.4a (по диффу)
- **B3.1:** `std::recursive_mutex m_mutex` + `std::lock_guard<std::recursive_mutex>` в 21 публичном методе `DisplayListRasterCache` (используется из потока кадров композитора, raster-потока и forget/keep-колбэков). Рекурсивный — вызовы под локом (create-лямбды `layer_image_filter`/`backdrop_image_filter`, `ensure_*`, вложенные `forget_*`/`keep_*`) допустимы; кросс-потоковая сериализация. Риск низкий; смоук B3.1 (candidate11) у q4-jit — без регрессий/дедлоков. Замечаний нет.
- **B3.4a:** `flush_batched_blits()` перед сменой произведения `m_direct_alpha` — отложенные batched cached-content blits, поставленные в очередь под предыдущей alpha (и порядком рисования), сбрасываются ДО изменения alpha, чтобы сохранить прозрачность/порядок своего рана. Корректно и минимально (лишний flush только на границах push_direct_alpha; вложенных блокировок/новых зависимостей нет; B3.1-мьютекс рекурсивный). Регрессии в смоуке не наблюдал (0 крашей; скролл/флинг ок).

## Смоук на Moto (candidate15; флаги только gpu-compositor-active; логи `c15-*.txt`, скрины `c15-*.png`)
- **wiki:** загрузка mean 213 (bar к этому моменту автоскрылась: `LBChrome: BOTTOM-BAR: auto-hide idle (delay=6000ms)` 10:15:10.027); 3 быстрых флинга → скролл (mean 217, `bottom220` 159.6, панель скрыта); **FATAL=0**.
- **tenlux.tech:** загрузка mean 32.4 (тёмная тема), скролл-флинги ок (29.3); автоскрытие `auto-hide idle` 10:15:34.577; тап по странице → `reveal on page tap` 10:15:45.352; **FATAL=0**.
- **DNS auto-retry (HaGeZi Root DoH + kill-switch через Settings.json; после теста удалён):**
  - **T1 короткий обрыв Wi-Fi** (`svc wifi disable` → ya.ru/?t1 → `svc wifi enable` через 1.3 с): в этот раз Wi-Fi переподключался медленнее (~9 с): `attempt 1/3 in 1500ms` → `reload 1/3` → `attempt 2/3 in 4000ms` → `reload 2/3` → `attempt 3/3 in 8000ms` → `probe ok=true` (10:16:15.307) → `reload attempt 3/3` (10:16:20.133) → **страница загрузилась** (mean 236.2), заглушки/шторки не было. (В candidate12 при быстром возврате Wi-Fi хватало 2-й попытки; поведение то же — восстановление авто-ретраем.)
  - **T2 длинный (~22 с, ya.ru/?t2):** `attempt 1/3` → `reload 1/3` → `attempt 2/3` → `reload 2/3` → `attempt 3/3` → **`curtain postponed (attempt 3/3)`** → `reload 3/3` → **`exhausted (3/3) — показываем заглушку`** → `DNS-UX stub: mode=SECURE_DNS_DOWN`; скрин `c15-dns-t2-stub.png` mean 21.9 (заглушка). ✔
  - **T2b Wi-Fi on при заглушке:** `probe ok=true` (10:16:57.797) → **`probe ok while stub shown — auto reload`** → `reset reason=probe-ok-stub` → страница загрузилась (`c15-dns-t2b-res.png` mean 220.0). ✔
  - **FATAL=0** в T1/T2/T2b логах. ✔
- **B3.4a-регрессий** не замечено: 0 крашей, скролл/флинг/auto-hide/DNS работают. Откат одного коммита (B3.4a) при необходимости — `git revert 88d9d7131c0`/убрать из ветки.
- **Не перепроверял в candidate15** (код этих частей не менялся с проверенных candidate12/14): пиксельный тест «Минимал», поворот/landscape FIFO, дистанцию флинга W2b; Tecno не трогал (candidate10).

## Состояние
- **Moto:** candidate15 (0.5.8-candidate15); флаги только `gpu-compositor-active.flag`; Settings.json удалён (system DNS); stayon off/timeout 60000/accel=1/user=0; tenlux; unlocked.
- **lb-msaa:** `feat/057-candidate` clean (`6a17a57d1ab`) — свободен.
- **Tecno:** candidate10 (не трогал в этом раунде), Минимал, clean.
- Ветка `feat/058-final-integration` @`49061e11a72` (в `/root/lb-sb`); исходные: `feat/058-bar-idle-autohide` @`ce5a57e07b6`, `feat/058-b3-reliability` @`2e414d62621` (`/root/lb-b2`).

## Дальше
- Ждём новые B3-коммиты от q4-jit (B3.4b clear old-replay — рискованно/отдельно; B3.5 quiesce/stride/warn/clear scaled): cherry-pick в `feat/058-final-integration`, пересборка/смоук.
- Финал: `versionName "0.5.8"` (vc55) тем же кодом → `Limes-058-release.apk` (имя уточнить), izzy — пересборка с тем же кодом (vc1046/1047), notes — release-writer-057.
