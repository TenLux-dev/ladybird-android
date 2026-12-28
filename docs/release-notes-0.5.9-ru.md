# Limes 0.5.9 — обновление безопасности (28 декабря 2026)

**Limes 0.5.9 — патч безопасности: два cherry-pick из upstream Ladybird (#19920, #20378) и больше ничего.** Производительность и интерфейс не менялись, состав 0.5.8.1 не тронут: 0.5.8.1 + два security-фикса + version bump. Цифры 0.5.8.1 (wiki/tenlux/x500, FATAL 0) пересчитывать незачем — там ничего не изменилось.

> **Неофициальная сборка на движке Ladybird. Не связана с Ladybird Browser Initiative.** Это не официальный релиз Ladybird.

## Что исправлено

- **Расширения больше не «представляются» сайтам своим адресом (#19920, «LibFetch: Never use the URL of an extension as a referrer»).** Если запрос или переход делает страница или воркер расширения, его URL больше не уходит сайтам как Referer, и `document.referrer` его не получает. Раньше каждый сайт, куда расширение что-то запрашивало, открывало или ссылалось, получал адрес расширения с уникальным ID профиля — по нему сайт мог опознавать пользователя и отклонять запросы с незнакомым Referer. Локальные схемы (blob:, data:) не были referrer'ом и раньше; теперь к ним добавлена схема расширения. Расширение по-прежнему может само задать Referer через `webRequest`. Изменение — `Libraries/LibFetch/ReferrerPolicy/AbstractOperations.cpp` (+6 строк) и upstream-тесты `LibWeb/Extensions/referrer/*`.
- **HSTS применяется и к именам с точкой на конце (#20378, «LibHTTP+LibWeb+LibWebView: Apply HSTS to names with a trailing dot»).** `example.com.` и `example.com` — одно имя (точка лишь помечает fully-qualified name), но HSTS-политика (заголовок Strict-Transport-Security и HSTS preload-список) применялась к ним по-разному: после запроса HTTPS-only сайт всё ещё получал plain-HTTP-запрос, если URL писал имя с точкой в конце — `http://example.com./` обходил HSTS-апгрейд, и соединение шло без шифрования. Теперь точка в конце отбрасывается перед lookup и сохранением, а сохранённые политики под именем с точкой переносятся на каноническое имя. Cookie не затронуты. Изменение — `ParsedHSTSPolicy`, `ResourceLoader`, `HSTSStore`, `FetchController` + тесты.

**Обновление безопасности; перф-изменений нет.** CVE не заявляем: в upstream-PR их нет.

## Установка

- Ставится **поверх 0.5.8.1 / 0.5.8** (версии 0.5.x — с сохранением данных: `Settings.json`, DNS-настройки, per-site zoom). База та же: Android 11+ (minSdk 30, targetSdk 35), arm64-v8a, JIT ON, подпись TenLux, пакет `tech.tenlux.ladybird`; две сборки как в 0.5.8.1 — стандартная (встроенный апдейтер 0.5.1) и izzy (без апдейтера, обновления через F-Droid).
- **Standard APK:** `limes-0.5.9-arm64.apk` — 95 651 027 Б (95,7 МБ), versionName `0.5.9`, versionCode **57**, встроенный апдейтер, SHA-256 `1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20`. **izzy:** `limes-0.5.9-izzy-arm64.apk` — 95 650 523 Б (95,7 МБ), versionName `0.5.9-izzy`, versionCode **1049**, без встроенного апдейтера (обновления через F-Droid), SHA-256 `453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33`.

## Полезные ссылки

- Сайт: [tenlux.tech/limes](https://tenlux.tech/limes/)
- Релиз: RU https://tenlux.tech/limes/release-0.5.9/ · EN https://tenlux.tech/limes/release-0.5.9/en/
- GitHub: https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.9 (та же схема, что v0.5.8.1)
- Changelog: [changelog.json](https://tenlux.tech/limes/changelog.json)
- 0.5.8.1 остаётся доступной; что входит в состав 0.5.8/0.5.8.1 (landscape-фикс, «Минимал», DNS-auto-retry, автоскрытие панели, W2b, B3.1/3.4a/3.5, hybrid-off) — см. notes 0.5.8.1, не повторяем.

## Ограничения (те же, что у 0.5.8.1)

- **120 Гц на Moto — known issue:** при быстром скролле возможны полосы/битые глифы (тайминг-гонка; на 60 Гц чисто; обход — 60 Гц). **Лёгкий «воблинг» на Tecno** (minor, без цифр) — не исправлялся. **Landscape fps ниже** после поворота (не оптимизировали). 0.5.9 ничего из этого не меняет и не пересчитывает.
- Честно: перф/воблинг/120 в 0.5.9 не мерили — патч только про безопасность; 0.5.8.1-смоук (tenlux ~60 fps, wiki ~50–103, x500 ~102–103, FATAL/ANR=0) остаётся версией для цифр. QA 0.5.9 (q4-qa, Moto/Tecno): 13 стр 744 pass / 0 fail (Moto и Tecno), x500 105.0 fps на Moto / 59.6 fps на Tecno, tenlux scroll 9/9 good (8.33–8.35 мс, p95 16.7), wiki fast-scroll 6/6 (8.33–8.34, p95 8.47–8.55), izzy install/launch ✓, FATAL/ANR 0.
- Возможны артефакты при быстром скролле на G57 (сообщайте); `rejected == 0`-страницы hybrid отдельно не проверялись (поведение как в 0.5.8.1); DNS-auto-retry T3/T4 на порте не перепроверялись (ожидаемо как в 0.5.8.1).

## Контрольные суммы

| Файл | Размер | SHA-256 |
|---|---:|---|
| `limes-0.5.9-arm64.apk` | 95 651 027 Б | `1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20` |
| `limes-0.5.9-izzy-arm64.apk` | 95 650 523 Б | `453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33` |

Подпись TenLux (`340eca92…`), пакет `tech.tenlux.ladybird`; ставится поверх 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 и 0.5.6 с сохранением данных. Неофициальная сборка на движке Ladybird, не связана с Ladybird Browser Initiative.
