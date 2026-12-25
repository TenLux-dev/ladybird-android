# Limes 0.5.1 — быстрый апдейтер, читаемые «Что нового» и JIT-колбэки Q4

Патч-релиз от 25 декабря 2026 для Limes 0.5.0. Три вещи: **апдейтер** качает в 6 потоков через HTTP Range с докачкой, зеркалами и прогрессом «МБ/с · осталось ~N с · скачано / всего МБ»; **«Что нового» и описание обновления** понимают `**жирный**`, `` `код` `` и `*курсив*`; **Q4-срез JIT** ускоряет колбэки встроенных функций — `map(String)` **69,9 → 13,8 мс (−80%, ~5×)**, `filter(Boolean)` **74,0 → 15,6 мс (−79%)**, `map(Number)` **82,2 → 25,8 мс (−69%)**. На локальном стенде 2 МиБ/с на соединение 6 потоков дали **11,51 МБ/с против 2,06** у одиночного (×5,6); на реальном Moto→tenlux — **22,45 с / 4,24 МБ/с против 23,36 с** у 0.5.0 (0–2×, зависит от сети). WebGPU и перф-пакет 0.4.9 из 0.5.0 внутри.

> **Неофициальная сборка на движке Ladybird. Не связана с Ladybird Browser Initiative.** Это не официальный релиз Ladybird.

**Как мерили.** Moto G60s (Mali-G76 MC4, 1080×2460, 120 Гц), JIT ON, прод-дефолты. Апдейтер — реальный канал Moto→tenlux (testurl-сборка 0.5.1; baseline — 0.5.0) и локальные throttled-стенды 2 МиБ/с на соединение (Range и без Range); докачка — на debug-сборке. Q4 — A/B в одной сессии на Moto; Test262 — полный tc39/test262 на host-билде LibJS с JIT; V3-QA — независимая проверка кандидата. Tecno не трогали; EN-локаль и izzy-апдейтер не проверялись.

## Что изменилось в 0.5.1

### Коротко

| Что | Было (0.5.0) | Стало (0.5.1) |
|---|---:|---:|
| Апдейтер, стенд 2 МиБ/с на соединение | 2,06 МБ/с (1 поток) | **11,51 МБ/с (6 потоков, ×5,6)** |
| Апдейтер, реальный Moto→tenlux | 23,36 с (~4,07 МБ/с) | **22,45 с / 4,24 МБ/с** (ещё 16,01 / 5,94 и 11,94 / 7,97) |
| «Что нового» / описание обновления | plain-строки | **bold, mono, italic, bold+code** |
| Q4: `map(String)` / `filter(Boolean)` / `map(Number)` | 69,9 / 74,0 / 82,2 мс | **13,8 / 15,6 / 25,8 мс (−80% / −79% / −69%)** |
| x500, Moto | 103,8 (медиана) | **104,6 / 104,3 / 104,5** |
| Built-in Objects ×6 | 24,4–28,2 с | **24 370–27 527 мс, медиана 25 345, все ≤28 с** |
| Test262 JIT | 53 530 / 579 / 2 / 0 | **53 530 / 579 / 2 / 0, per-file diff 0** |

### Апдейтер: 6 потоков, докачка, зеркала, МБ/с и ETA

**Как качает.** `probe`: `HEAD` (Accept-Ranges/Content-Length), если не дал — `GET Range: bytes=0-0` (`206` + `Content-Range: bytes 0-0/total`); иначе одиночный поток. При Range и размере ≥4 МБ — `THREADS=6`: чанки `total/n` в `ladybird-download.tmp.part<i>`, `Range: bytes=start+have-end`. **Докачка:** `have = partFile.length()`, продолжаем с `base+have`; `partinfo` (`total|mod|sha`) сбрасывает parts при смене манифеста. До **3 ретраев** на чанк с backoff, проверка `Content-Range` и длины; при ошибке — `shutdownNow`, очистка частей, **fallback на одиночный поток**; в конце склейка, проверка длины и SHA-256.

**Зеркала.** `candidateUrls = [update.url] + update.mirrors` (dedupe). По каждому кандидату: скачать → проверить **SHA-256**; ошибка/несовпадение — очистка и **следующий URL**; все упали — ошибка. SHA-mismatch → toast «Обновление повреждено», файл удалён, установщик не открывается. `mirrors` читаются из `latest.json` (top-level, `apk`, `izzy`); старый манифест без зеркал совместим. В 0.5.1 `url` — site-primary (`https://tenlux.tech/limes/download/…`), `apk.mirrors` — GitHub-ассет.

**Прогресс.** Скорость — окно 0,5 с (в parallel — по суммарному `AtomicLong`), ETA = `ceil(remain/speed)`; строка: `42% · 2,42 МБ/с · осталось ~18 с · 38,2 / 95,2 МБ`. **МБ = 10⁶** (не МиБ); скорость до 10 МБ/с — два знака, выше — один; обновление раз в 0,5 с, финал — 100% и «проверка». Средняя скорость — только в logcat; при докачке она считается как total/время попытки и завышена (лог, не UI).

**Замеры (МБ = 10⁶):**

| Сценарий | Результат |
|---|---|
| A. Реальный primary (tenlux, 95 182 993 Б), 6 потоков | **22,45 с → 4,24 МБ/с**, SHA ok |
| B. primary 404 → `mirrors[0]` (tenlux) | **16,01 с → 5,94 МБ/с**, SHA ok |
| A′. Реальный primary, ещё прогон | 11,94 с → 7,97 МБ/с |
| G. Старый 0.5.0, один поток, тот же tenlux | **23,36 с** (~4,07 МБ/с) — база |
| E. Локальный Range, 2 МиБ/с на соединение, 6 потоков | **8,27 с → 11,51 МБ/с** |
| F. Локальный без Range, 2 МиБ/с, один поток | **46,27 с → 2,06 МБ/с** |
| H. Докачка: kill через 3,4 с, 6 частей = 41 418 752 Б | перезапуск → **добито 4,80 с**, SHA ok |
| C. Битый SHA в манифесте | ~11,9 с → `SHA-256 mismatch` → toast «Обновление повреждено», файл удалён, в установщик не ушло |

**Честно:** ×5,6 — локальный стенд, где каждый сокет ограничен 2 МиБ/с. На реальном канале Moto→tenlux суммарно ~4–8 МБ/с, и шесть потоков дают **0–2×** (22,45 / 16,01 / 11,94 с против 23,36 с у одиночного) — зависит от канала и сервера. Докачка проверена на **debug**-сборке (release не debuggable); логика та же, но в release её стоит проверить после релиза. Полная установка не подтверждалась: проверено «до установщика» — загрузка → SHA → `install()`/системный экран. Обратный порядок зеркал не проверялся; EN-локаль не проверялась; izzy-билд апдейтер отключает (`IZZY_BUILD`).

### Markdown в «Что нового» и описании обновления

`LucentDialogs.kt` (+100/−1): общий `changelogSheet()` (шит обновления, «Что нового» из `assets/changelog.json`, проверка из настроек) рисует строки через `changelogMarkdown`/`changelogBullet`: `**bold**` → жирный, `` `code` `` → моно, `*italic*` → курсив, `**жирный `код`**` → bold+mono, `*a **b** c*` → курсив с жирным; строки без разметки — как раньше (plain-TextView, «•  » и переносы не тронуты). Внутри `` `код` `` разметка не разбирается; незакрытые маркеры и одиночная `*` («2 * 3») остаются текстом; `****` не спанит; `***` и bold-в-bold не поддерживаются.

Проверено на testurl-сборке (vc42): скрин `round44/shots/md1-update-sheet.png` — жирный заголовок, моно-код, bold+mono, курсив+жирный, plain-строка с «•  »; ui_dump подтверждает отсутствие `**` и `` ` ``; **0 крашей**; парсер — зеркальным Python-тестом (10 кейсов). Живой шит на релизном APK 0.5.1 не показывался: прод `latest.json` был 0.5.0/vc40 < vc41; после публикации 0.5.1 станет актуальным. EN-локаль не проверялась; отдельный прогон «Что нового» из `assets/changelog.json` не делался — тот же `changelogSheet()`.

### Q4 / JIT-колбэки: минимальный срез

В 0.5.1 вошёл **минимальный Q4-срез** (не вся волна): 9 коммитов + pilot floor поверх 0.5.1-базы, **47 файлов, +4502/−491** (Q4-дельта; 51 файл, +4541/−548 с floor), только `Libraries/LibJS/**` и `Tests/LibJS/**` (+ `JIT/ARCHITECTURE.md`). Merge `perf/jitcb3-050` в `feat/0.5.1-q4` — без конфликтов. Пилотные Intrinsic (Map/TypedArray) + `c30 → b71 → 469 → afa5`; **afa5** — вызов колбэка инлайненного builtin'а как известного callee.

**A/B в одной сессии на Moto (0.5.1-база → Q4-кандидат, release, JIT):**

| Вызов | 0.5.1 | Q4 | Δ |
|---|---:|---:|---:|
| `map(String)` | 69,9 мс | **13,8 мс** | **−80% (~5×)** |
| `filter(Boolean)` | 74,0 мс | **15,6 мс** | **−79%** |
| `map(Number)` | 82,2 мс | **25,8 мс** | **−69%** |

**Честно:** выигрыш — для `String`/`Boolean`/`Number`-колбэков встроенных `map`/`filter`; **user-defined callbacks без изменений**. **`r35/r41 CallSlowPath.Call 1→0` НЕ достигнут:** afa5 чинит callback инлайненного builtin'а, а не холодную обёртку; r35/r41 на Q4 — как на baseline (map len=108 nodes=124 … Call:1 остаётся). `r31-cb-bench` — линия 0.5.0 (find 12, findIndex 13, map 27, filter 27, forEach 21–22, some 14–15, every 15, reduce 14, early 1, closure 33, map.closure 47, thisArg 34, bound 53–54, native 0 мс). Built-in Objects — без изменений: 6 прогонов **24 370 / 25 127 / 25 177 / 25 513 / 25 747 / 27 527 мс**, медиана **25 345**, все ≤28 с (baseline 0.5.1 — 24,85–25,50 с, медиана 25,31). Ограничения среза: dynamic fast-path только для `FunctionPrototypeCall`; `known_apply_arguments` опущен; пробелы — 5 IR CHECK, collection-lookup-hoisting (LICM), `GetPrototypeOf`, typed-memory-builtins (нет `jit.helperDeclineCount`). О паритете с Chrome не заявляем; сравнения не было.

**Test262 и тесты.** Host Test262 JIT (0.5.1+Q4): 54 111 → **53 530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT**, PROCESS/METADATA/HARNESS/RUNNER — 0; per-file diff **0** против baseline 0.4.8-JIT и ROUND38-JIT; non-PASSED set == baseline. V3-QA на Moto (кандидат `feat/0.5.1-q4 @ 755d137d55b`): `r32-dom` **48/48**, `r33-style` **51/51**, `r19-array` **133/133**, `r22-sort` **63/63**, `r23-cssom` **52/52**, `r27-remove` **37/37**, `r29-regexp` **59/59**, `r30-freeze` **60/60**, `splice-test` **55/55**, TA **57/46/66/17**, `webgl-texbuf` **17/17**; **x500 104,6 / 104,3 / 104,5** (все ≥103; `WEBGL-FENCE`: timeouts=0, fallbacks=0, cpu_waits=0); **0 FATAL/SIGSEGV/ANR**.

### Что ещё проверяли

| Проверка | Результат |
|---|---|
| Test262 JIT (0.5.1+Q4) | **53 530 / 579 / 2 / 0**, 0 timeout/crash, per-file diff 0 |
| V3-QA device (кандидат 0.5.1+Q4) | r32-dom 48/48, r33-style 51/51, r19-array 133/133, r22-sort 63/63, r23-cssom 52/52, r27-remove 37/37, r29-regexp 59/59, r30-freeze 60/60, splice 55/55, TA 57/46/66/17, webgl-texbuf 17/17 |
| x500 ×3 / Built-in ×6 | **104,6 / 104,3 / 104,5**; Built-in 24 370–27 527 мс, медиана **25 345**, все ≤28 с; `WEBGL-FENCE` чистый (timeouts=0, fallbacks=0) |
| izzy-APK на Moto | `install -r` поверх standard (vc1037): WebGPU auto — куб, readback `MATCH=true`, rAF 119–120 fps; x500 **105,0**; 0 крашей |
| Апдейтер / markdown | A/B/C/E/F/G/H — ок; testurl-скрин + ui_dump, 0 крашей; EN-локаль и релизный шит не проверялись |
| Краши | **0** FATAL EXCEPTION / Fatal signal / SIGSEGV / ANR |

## Ограничения

- **Патч-релиз:** 0.5.1 = 0.5.0 (WebGPU zero-copy, перф 0.4.9, up052) + 6-поточный апдейтер + markdown + Q4-срез JIT; новых функций сверх этого нет. Регрессии 0.5.0 в V3-QA перегонялись и зелёные (см. выше).
- **Скорость апдейтера зависит от канала.** ×5,6 (11,51 против 2,06 МБ/с) — локальный throttled-стенд 2 МиБ/с на соединение. На реальном Moto→tenlux: 22,45 / 16,01 / 11,94 с (4,24 / 5,94 / 7,97 МБ/с) против 23,36 с у 0.5.0 → **0–2×**, нестабильно; канал даёт ~4–8 МБ/с. «В 6 раз быстрее» на реальном канале не заявляем.
- **Докачка/установка:** докачка проверена на debug-сборке (release не debuggable): 41 418 752 Б уже было → добито 4,80 с, SHA ok; в release логика та же, но отдельно не проверялась. Полная установка не подтверждена — проверено до системного экрана установщика. `average` в logcat при resume завышена.
- **Зеркала:** проверен fallback primary→mirror (404 → mirrors[0], 16,01 с / 5,94 МБ/с); обратный порядок не проверялся; izzy-билд апдейтер отключает (`IZZY_BUILD`); EN-локаль не проверялась (на устройстве ru).
- **Markdown:** проверен на testurl-сборке (скрин + ui_dump, 0 крашей); живой шит на релизном APK не показывался, т.к. прод `latest.json` был 0.5.0/vc40 < vc41; EN-локаль не проверялась; `***`/bold-в-bold и незакрытые маркеры остаются текстом.
- **Q4:** A/B `map(String)` 69,9→13,8 (−80%, ~5×), `filter(Boolean)` 74,0→15,6 (−79%), `map(Number)` 82,2→25,8 (−69%); user-defined callbacks без изменений. `Call:1→0`/r35/r41 **не достигнуты**; r31/Built-in — линия 0.5.0. Минимальный срез (9 коммитов + pilot floor, 47 файлов, +4502/−491), не вся волна; dynamic fast-path только `FunctionPrototypeCall`; `known_apply_arguments` опущен; пробелы: 5 IR CHECK, LICM, `GetPrototypeOf`, typed-memory-builtins.
- **Test262:** host JIT 0.5.1+Q4 — 53 530 / 579 / 2 / 0, 0 timeout/crash, per-file diff 0; non-PASSED == baseline. Только ECMAScript; WebGPU/апдейтер/markdown/LibWebView/Android не покрываются; host x86_64, не Android; 579 FAILED — штатные неподдержанные фичи.
- **Охват:** Moto G60s (Mali-G76 MC4); Tecno не трогали; izzy-APK — проверен на Moto (`install -r` поверх standard): WebGPU I5 auto — куб, readback `MATCH=true`, rAF 119–120 fps, x500 **105,0**, 0 крашей; отдельная установка/обновление через F-Droid не проверялись; PSS/соак не измерялись; x500 — 3 прогона; 0 крашей/FATAL/ANR. Функциональные ограничения 0.4.5–0.5.0 остаются (Ozon antibot, нет Widevine/DRM, только подписанные Mozilla XPI, GMS для перевода, PWA без push/background sync/WebAPK, TenVault read-only); WebGPU-ограничения 0.5.0 без изменений.
- **Неофициальная сборка.** Limes 0.5.1 — неофициальная сборка на движке Ladybird (BSD-2-Clause); не связана с Ladybird Browser Initiative; не официальный релиз Ladybird.

## Обновление

- **Standard APK:** `limes-0.5.1-arm64.apk` — 95 188 321 Б (95,2 МБ), versionName `0.5.1`, versionCode **41**, SHA-256 `f0642d8c051f6a767e96eeaaa97ad0c1bb03ebcebcf72184517c70e2a9d3bf85`. Встроенный апдейтер (6 потоков, докачка, зеркала, МБ/с и ETA).
- **izzy-сборка:** `limes-0.5.1-izzy-arm64.apk` — 95 187 829 Б (95,2 МБ), versionName `0.5.1-izzy`, versionCode **1037**, SHA-256 `b32a431e00ab24a92aded74583957d87959687b9ee66194a13be6f8515875e3d`; `IZZY_BUILD=true`, без встроенного апдейтера, обновления через F-Droid. **Проверен на Moto** (`install -r` поверх standard): WebGPU auto — куб, readback `MATCH=true`, rAF 119–120 fps, x500 **105,0**, 0 крашей; отдельная установка и обновление через F-Droid не проверялись.
- Обе сборки — arm64, Android 11+ (minSdk 30, targetSdk 35), подписаны тем же сертификатом TenLux (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); пакет `tech.tenlux.ladybird` не меняется, поэтому 0.5.1 ставится поверх 0.5.0 с сохранением данных.
- **Манифест:** `https://tenlux.tech/limes/latest.json` (`url` — site-primary `https://tenlux.tech/limes/download/limes-0.5.1-arm64.apk`, `apk.mirrors` — GitHub-ассет, `izzy.mirrors`, `notes_url`/`changelog_url` на сайте) и `https://tenlux.tech/ladybird/latest.json` указывают на 0.5.1 (vc41); апдейтер 0.5.1 ходит по `mirrors`, если primary недоступен.
- **Что внутри:** 0.5.1 — JIT-сборка с прод-дефолтами; новых настроек и флагов нет. Исходники: ветка `feat/0.5.1-q4`, коммит `755d137d55b9725e1035638fd2b923deddfe3a16` (merge `perf/jitcb3-050` → `fix/changelog-markdown-051`, 0 конфликтов; база — `release/0.5.0` @ `810c09cadd9` + 4 коммита апдейтера/markdown/bump). Сборка: standard 365 с, izzy 56 с; `apksigner` OK оба; `aapt2`: 41/0.5.1, 1037/0.5.1-izzy.
- **Ссылки:** сайт — [tenlux.tech/limes](https://tenlux.tech/limes/) (EN: [tenlux.tech/limes/en](https://tenlux.tech/limes/en/)); страница релиза — [tenlux.tech/limes/release-0.5.1](https://tenlux.tech/limes/release-0.5.1/); GitHub — [release v0.5.1](https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.5.1); бенчи — [Limes Bench](https://tenlux.tech/limes/lab/); changelog — [changelog.json](https://tenlux.tech/limes/changelog.json).
- **Спасибо** всем, кто тестировал ночные сборки и присылал отчёты.

## Контрольные суммы
- `limes-0.5.1-arm64.apk` — 95 188 321 Б, versionCode 41, versionName 0.5.1, SHA-256 `f0642d8c051f6a767e96eeaaa97ad0c1bb03ebcebcf72184517c70e2a9d3bf85`.
- `limes-0.5.1-izzy-arm64.apk` — 95 187 829 Б, versionCode 1037, versionName 0.5.1-izzy, SHA-256 `b32a431e00ab24a92aded74583957d87959687b9ee66194a13be6f8515875e3d`.
