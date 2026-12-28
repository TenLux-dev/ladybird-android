# DNS-AUTO-RETRY-058 — порт task-218 (ограниченный авто-повтор DoH при SECURE_DNS_DOWN) на код 0.5.8; сборка candidate12; проверка на Moto: короткий обрыв → самовосстановление, длинный → 3 попытки → заглушка → probe-ok → авто-перезагрузка

**Дата:** 28.12.2026, 09:33–09:46 VLAT · Ветка **`feat/058-dns-auto-retry`** от `3f1bde8c9e6` (0.5.8-код + W2b + diag), **коммит `35bbe306fc3`** (2 файла: `LadybirdActivity.kt`, `DnsFailureSupport.kt`, +124/−9).
**APK:** `Limes-058-dns-auto-retry.apk` — 95 643 811 Б, sha256 `4b112d8aadee722f8b742603f134edf3e8ad16c3095bf7340705dd83aa6a6554`, **vc55 / 0.5.8-candidate12** (p416 `p416-build-dns-auto-retry.sh`, `build-dns-auto-retry.log`, 111 с).

## Что не вошло в 0.5.7/0.5.8
- Ветка `feat/dns-auto-retry` @`1ea2de6f22d` (финальная, с CONNECT_FAILED-фиксом) — от старой базы `feat/vc52-int32`; в release-код 0.5.7 (`6b348ef91a9`) и 0.5.8 (`1c33ffd58a7`) не мержилась: в текущем `LadybirdActivity.kt` не было ни `dnsAutoRetry`, ни `DNS-AUTO-RETRY` (проверено grep). Поэтому фича отсутствует и в 0.5.7, и в 0.5.8-кандидатах.
- Порт: `git apply -3` патча `19d5ef64f8e` (первый коммит task-218) + дельта `19d5ef64f8e..1ea2de6f22d` (CONNECT_FAILED → тоже probe DoH; `DnsFailureSupport.decide(CONNECT_FAILED, reachable=false)=SECURE_DNS_DOWN`) — **оба применились чисто (3-way, без конфликтов)**. Итог = полный `1ea2de6f22d` на коде 0.5.8 (база `3f1bde8c9e6`).
- Изменения только Kotlin: `LadybirdActivity.kt` (+128/−9) и `DnsFailureSupport.kt` (+5/−4? — CONNECT_FAILED-решение).

## Содержимое (как в task-218)
- `dnsAutoRetryDelaysMs = [1500, 4000, 8000]` (3 попытки); `dnsAutoRetryAttempt/Active/Web/Runnable`; тег `LadybirdDns`, префикс `DNS-AUTO-RETRY:`.
- `handleKillSwitchLoadFailed` (RESOLVE_FAILED/CONNECT_FAILED → probe → `SECURE_DNS_DOWN`): вместо заглушки — `scheduleDnsAutoRetry()` (reload через 1.5 → 4 → 8 с); `RESOLVE_BLOCKED`/`DOMAIN_BLOCKED` — без ретраев, заглушка сразу.
- `showSecureDnsStub` — цикл завершён; `dnsNotifyOnProbeResult(fail)` — пока `dnsAutoRetryActive`, верхняя шторка отложена (`curtain postponed`); `probe ok` при видимой заглушке `SECURE_DNS_DOWN` → авто-скрытие + `reload` (`probe ok while stub shown — auto reload`).
- Сброс: `page-loaded` (успешная загрузка), `user-retry`/`user-retry-ok`, `pause`, `probe-ok-stub`. «Повторить» на заглушке — одиночная попытка (attempt=3 → при неудаче заглушка сразу).

## Проверка (Moto, candidate12; HaGeZi Root DoH + kill-switch)
Конфиг: `Settings.json` (push): `dnsSettings {mode:custom, server:root.hagezi.org, port:443, type:https, path:/dns-query}`, `dnsFallbackToSystem:false`; после теста Settings.json удалён (default system DNS). Логи: `dns-t0-log.txt`, `dns-t1-log.txt`, `dns-t2-log.txt`, `dns-t2b-log.txt`; скрины `dns-t2-stub.png`, `dns-t2b-recovered.png`.
- **T0 (старт, ya.ru):** `DNS-NOTIFY: probe server=root.hagezi.org:443 ok=true` — DoH жив, kill-switch активен; страница загрузилась.
- **T1 — короткий обрыв Wi-Fi** (`svc wifi disable` → load `ya.ru/?t1=autoretry` → `svc wifi enable` через 1.3 с):
  `DNS-UX probe: kind=CONNECT_FAILED … 'Unable to connect'` → `decide: … reachable=false mode=SECURE_DNS_DOWN` → `attempt 1/3 in 1500ms` → `reload attempt 1/3` → снова CONNECT_FAILED → `attempt 2/3 in 4000ms` → `reload attempt 2/3` → `probe … ok=true` → **`DNS-AUTO-RETRY: reset reason=page-loaded`** → страница загрузилась. Заглушки/шторки не было. ✔
- **T2 — длинный обрыв (~22 с, `ya.ru/?t2=autoretry`):** `attempt 1/3 in 1500ms` → `reload 1/3` → `attempt 2/3 in 4000ms` → `reload 2/3` → `attempt 3/3 in 8000ms` → **`curtain postponed (attempt 3/3, DoH ещё недоступен)`** → `reload 3/3` → **`exhausted (3/3) — показываем заглушку`** → `DNS-UX stub: mode=SECURE_DNS_DOWN`. Скрин `dns-t2-stub.png` — заглушка (mean 23). ✔
- **T2b — Wi-Fi on при видимой заглушке:** `probe … ok=true` → **`DNS-AUTO-RETRY: probe ok while stub shown — auto reload`** → `reset reason=probe-ok-stub` → страница загрузилась (`dns-t2b-recovered.png` mean 207). ✔
- **Краши:** `FATAL EXCEPTION` = 0 в t0/t1/t2/t2b логах; ANR не было. ✔
- **Не перепроверял в этом раунде:** T3 «Повторить» при Wi-Fi off, T4 blocked-домен (`RESOLVE_BLOCKED` → без ретраев) — код тот же, что в `1ea2de6f22d` (там проходили), но на порте не гонял; EN-локаль/поворот — не трогал.

## Прочее этого раунда
- **(1) 6A-кандидат закрыт окончательно:** wiki загрузилась на Moto candidate12 (mean 193): `RT-DIAG`=0 (`rtwiki-moto-diag.txt`; QUADPLAN-EXIT=6 — причина no-plan, см. ниже) → `update_composited_raster_transform` не вызывается ни на wiki, ни на tenlux, ни на Moto/Tecno → composited child contexts нет → 6A-кандидат №1 к вобблингу не применим.
- **(2) Landscape hybrid:** лог rejected-числа при drop ещё не добавлял (следующая сборка — `QUADPLAN-DROP: rejected=…` в `prepare_frame` при отбрасывании фильтром; можно вместе со следующей задачей). Пока факт: `quad_plan_for_frame=None` из-за `rejected.len() > HYBRID_MAX_REJECTED_RUNS (=24)` (mod.rs:1308–1316), а не raster_scale.

## Состояние
- **Moto:** candidate12 (0.5.8-candidate12); флаги только `gpu-compositor-active.flag`; Settings.json удалён (default system DNS); stayon off/timeout 60000/accel=1/user=0; tenlux; unlocked. → свободна, передана q4-jit (B3.2/смоук).
- **Tecno:** candidate10 (не трогал в этом раунде), Минимал-стиль, clean.
- **lb-msaa:** `feat/057-candidate` clean (`6a17a57d1ab`), свободен.
- Ветка `feat/058-dns-auto-retry` @`35bbe306fc3` (не мержена).
