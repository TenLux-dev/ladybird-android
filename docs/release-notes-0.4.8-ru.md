# Limes 0.4.8 — вставка в середину массива быстрее в 20 раз, style-бенчмарк на 44% быстрее и Test262 без расхождений

Релиз от 24 декабря 2026. `splice` в середину массива перестал двигать хвост поэлементно, CSSOM/style получили разбор значений в Rust и ранний выход для `cssText`, а впервые поднятый host-билд LibJS прошёл полный Test262 без единого пофайлового расхождения с эталоном. В микробенчмарке `splice_mid_insert200` (200 вставок в середину) — 5,4–5,8 → **0,2–0,3 мс** (×~20); весь p5 — 7,1–8,0 → **2,3 мс (Moto) / 1,9 мс (Tecno)**. Style-бенчмарк на Moto: **1361 → 758 мс (−44%)**, `cssText` — 352,8 → 55,0 мс (−84%), dom-bench — 373,5 → 329,3 мс (−12%). В боковом меню — пункт «Тесты и замеры» → Limes Bench. Честно: цифры GPUScore-цикла искажены багом харнесса, bitwise/built-in не ускорены, WebGPU в 0.4.8 нет. Всё из 0.4.7, 0.4.6 и 0.4.5 на месте.

> **Неофициальная сборка на движке Ladybird. Не связана с Ladybird Browser Initiative.** Это не официальный релиз Ladybird.

**Как мерили.** Moto G60s (1080×2460, 120 Гц) и Tecno. Array — `r17-search` (N=3500) и `splice_mid_insert200` (200 вставок), до/после на одном устройстве. Style — `style-bench` (20 тыс. set-операций на фазу; baseline — 6 прогонов 0.4.7, финал — 4), `dom-bench` — 3 прогона; **только Moto**, Tecno в этом раунде не трогали. Test262 — полный tc39/test262 (HEAD `3bdf15a6e251`) на host-билде LibJS под x86_64 Linux, два раннера: без JIT и с JIT. Chrome 159 — ориентир на том же Moto, где указано; style-Chrome снят на Tecno и с Moto напрямую не сравнивается.

## Что изменилось в 0.4.8

### Коротко

| Что | Было (0.4.7) | Стало (0.4.8) |
|---|---|---|
| `splice(mid,0,…)` 200 вставок, мс | 5,4–5,8 | **0,2–0,3** |
| `p5` итого, мс | 7,1–8,0 | **2,3 (Moto) / 1,9 (Tecno)** |
| style-bench total, Moto | 1361 мс | **758 мс (−44%)** |
| `cssText`, Moto | 352,8 мс | **55,0 мс (−84%)** |
| dom-bench total / style, Moto | 373,5 / 124,5 мс | **329,3 / 90,4 мс (−12% / −27%)** |
| Test262: passed / failed / skipped / timeout | — | **53 530 / 579 / 2 / 0** из 54 111 |
| Расхождений с upstream `libjs-data` пофайлово | — | **0 из 54 111** (JIT и не-JIT) |
| x500, Moto | 103–105 | **103,2 / 104,8** |

### Array: `splice` в середину — bulk-перенос

**Что было.** В packed-фаст-пути `splice` ветка роста (`item_count > delete_count`, вставка с увеличением длины) сдвигала хвост **поэлементно** через `indexed_put`: 200 вставок в середину занимали 5,4–5,8 мс.

**Что сделано.** Вставка идёт через тот же `splice_packed_indexed_elements`, что и удаление: собираются `items: Vec<Value>` из аргументов, один `core::ptr::copy` сдвигает хвост вправо (перекрытие допустимо), `copy_nonoverlapping` кладёт вставленные элементы, размер выставляется один раз. Условия входа прежние (simple packed, дефолтные прототипы, `size == initial_length`, extensible, writable length, размеры ≤ `u32::MAX`); holey/sparse, frozen/preventExtensions, non-writable length и subclass идут старым generic-путём. В `object.rs` снят `#[cfg(feature = "jit")]` с `splice_packed_indexed_elements` — метод доступен и не-JIT сборке.

**Цифры (`r17-search`, мс; «до» — 0.4.7/r17, r19-билд):**

| Операция | до (r17) | 0.4.8, Moto | 0.4.8, Tecno |
|---|---|---|---|
| `p5_splice_mid_insert200` | 5,4–5,8 | **0,2–0,3** | **0,2–0,3** |
| `iso_splice_mid200` | 6,0–6,5 | **0,2–0,3** | **0,2–0,3** |
| `p5_splice_from_end` | 0,4 | 0,3–0,4 | 0,3–0,4 |
| `p5_unshift500` / `shift500` | 0,7–0,8 / 0,6–0,7 | 0,7 / 0,6–0,7 | 0,6 / 0,5 |
| **p5 итого** | **7,1–8,0** | **1,9–2,3** | **1,9** |

Цель p5 ≤ 4 мс выполнена. **p4 не изменился:** 117,0 мс (Moto) / 112,0 мс (Tecno) — основная его часть это `find` + `findIndex` (58–62 мс), а они остались JS-реализацией, которую компилирует JIT. Нативный `find`/`findIndex` пробовали — он оказался **медленнее** JIT-JS (70,3 против 58,0 мс на Tecno; 74,6 против 62–64 на Moto) и был откачен. Ускорять `find` нужно через call-путь/инлайн (B2), а не нативным циклом.

**Семантика:** `r19-array` — **133/133** (67 старых + 66 новых: `find`/`findIndex` и `splice-mid` — от basic/at0/negative до holey/sparse/frozen/preventExtensions/non-writable length/subclass, 3500 элементов, 12 аргументов, 50 вставок), `splice-test` — **55/55**, `ta-semantics` 57/57, `ta-nursery-sem` 46/46, `ta-lazybuf-sem` 66/66, `webgl-texbuf` 17/17 — на финальной сборке (Moto); r19-набор также на Tecno. 0 крашей.

### CSSOM и style: разбор значений в Rust и cssText early-out

**Что было.** Сеттеры `CSSStyleProperties` ходили в C++ `web_css_style_map_parse` → `parse_css_value` round-trip через FFI-границу.

**Что сделано — два шага:**

1. **Upstream `f2e11677c7` «Parse CSSOM property values directly in Rust»** (чистый cherry-pick, 9 файлов, +86/−76). Сеттер `set_declared_property` больше не ходит в C++ `web_css_style_map_parse` → `parse_css_value` round-trip: Rust `CSSStyleDeclaration::parse_value()` берёт `web_css_declaration_in_quirks_mode()` и вызывает `parse_declaration_value()` → `parse_standalone_property_value()` — тот же парсер, что у атрибутов, но без FFI-обёртки. Typed OM parse-пути идут через `parse_value_for_property`/`declaration.parse_value`; `web_css_style_map_parse` убран. Upstream-тест `style-property-owner-quirks` (quirks-mode unitless width + relative url в `backgroundImage`) воспроизведён в нашем наборе.
2. **Своя F2 — `cssText` string early-out** (4 файла, +45). `CSSStyleProperties` запоминает последний текст, присвоенный через `cssText`; если присваивается тот же текст и декларации с тех пор не менялись — `set_css_text` сразу возвращает `Ok(())`, не запуская prepare/parse/replace/changed. Кэш сбрасывается на **любом** другом изменении: `declarations_changed()`, `set_declarations_from_text()`, `set_declarations_from()` (`setAttribute('style')`, adopt/копии); invalid-сеттер ничего не меняет — кэш остаётся. No-op только когда текст совпал с последним `cssText` и декларации не трогали другим путём.

**Почему F2 понадобился.** Один upstream-фикс ускорил parse-фазы на 9–27%, но `cssText` стал хуже: 352,8 → 415,0 мс (+18%), а total — 1361 → 1293 мс (−5%, шум). Early-out переломил картину: `cssText` 54–60 мс во всех 4 финальных прогонах (было 325–455).

**Style-bench, Moto (мс, медианы; 20k set-операций на фазу):**

| Фаза | 0.4.7 | +f2e | **+f2e+F2 (0.4.8)** | Δ к 0.4.7 |
|---|---:|---:|---:|---:|
| opacityVar | 141,8 | 120,4 | **94,9** | −33% |
| opacitySame | 101,6 | 74,1 | **64,4** | −37% |
| opacityDetached | 127,7 | 115,9 | **84,9** | −34% |
| opacityOneEl | 84,5 | 84,8 | **53,0** | −37% |
| colorVar | 118,9 | 96,2 | **72,8** | −39% |
| displayToggle | 93,2 | 74,6 | **57,5** | −38% |
| cssText | 352,8 | 415,0 | **55,0** | −84% |
| setProperty | 112,5 | 96,5 | **69,0** | −39% |
| getComputedStyle | 126,2 | 125,9 | **126,7** | 0% |
| classList | 86,0 | 77,0 | 69,0 | шум |
| setAttr | 13,9 | 18,4 | 12,8 | шум |
| **total** | **1361,1** | **1293,5** | **758,2** | **−44%** |

**dom-bench, Moto (3 прогона):** total **373,5 → 329,3 мс (−12%)**, style-фаза **124,5 → 90,4 мс (−27%)**; остальные фазы (`create`, `innerHTML`, `getById`, `qsa`, `qs`, `classList`, `setAttr`, `events`) — в шуме.

**Что осталось.** `getComputedStyle` не тронут: **126,7 против 11,5 мс у Chrome-ориентира** (10×, другой класс задач). Основной оставшийся разрыв — он и per-set prepare/invalidation (`opacityVar` 94,9 против 22,4 мс). Это 0.4.9. Разброс style-bench большой (baseline 1229–1481, финал 735–894), поэтому смотрим и на отдельные фазы.

**Проверки CSSOM:** `r23-cssom-test` — **52/52** на 0.4.7 и на финальной 0.4.8-сборке (26 новых проверок F2: same-text no-op, сброс после `style.opacity`/`setAttribute('style')`/`removeProperty`, `cssText=''`, invalid setter, смена текста, detached→attach, `getComputedStyle`). x500: **103,2 / 104,8** (2 окна), 0 крашей; FATAL/SIGSEGV/ANR нет.

### Test262: первый полный прогон на host-билде LibJS

**Что сделано.** В отдельном worktree `host-tests/0.4.8` (ветка от `release/0.4.7`) впервые поднят **host-билд LibJS** под x86_64 Linux (clang 20.1.8, без GUI) и собран `test262-runner`. Прогнан **весь tc39/test262** (HEAD `3bdf15a6e251`): 54 406 `.js`-файлов минус 295 фикстур = **54 111 тестов**. Дополнительно собран второй раннер с `ENABLE_JS_JIT=ON` — на нём прогнан тот же полный набор.

**Результат после включения фикса (0.4.8):**

| Прогон | Total | PASSED | FAILED | SKIPPED | TIMEOUT | Process / metadata / harness / runner |
|---|---:|---:|---:|---:|---:|---:|
| host, `ENABLE_JS_JIT=OFF` | 54 111 | **53 530** | **579** | **2** | **0** | 0 / 0 / 0 / 0 |
| host, `ENABLE_JS_JIT=ON` | 54 111 | **53 530** | **579** | **2** | **0** | 0 / 0 / 0 / 0 |
| upstream `libjs-data` (тот же test262) | 54 111 | 53 530 | 579 | 2 | 0 | 0 / 0 / 0 / 0 |

**Пофайловое сравнение с эталоном upstream `libjs-data`:** **0 расхождений из 54 111** — и на не-JIT, и на JIT-раннере.

**Единственный таймаут и что исправлено.** До фикса было 53 529 / 579 / 2 / **1**: `test/staging/sm/String/replace-math.js` уходил в `TIMEOUT_ERROR` (10 с, и >60 с даже при `-t 60`), хотя у upstream проходил. Причина — старая разница ветки с master: тест делает `x.replace(/(.+)/g, rep)` на строках в миллионы символов и ждёт длину ~68 млрд; LibJS уходил в гигантскую аллокацию/копирование до проверки размера. В 0.4.8 включён upstream-фикс **`2281b50a873` «LibJS: Check the size of expanded replacements before allocation»** — после него тест проходит за **0,0155 с**, итог — 53 530 / 579 / 2 / 0. JIT-раннер даёт идентичный результат.

**Из чего состоят 579 FAILED (до фикса — 580 с таймаутом):**

| Кол-во | Категория |
|---:|---|
| 163 | source-phase imports / import attributes (`import.source(...)`, import bytes) — синтаксис/API не поддержаны |
| 99 | `import defer` — синтаксис не поддержан |
| 87 | Promise keyed combinators (`Promise.allKeyed` / `allSettledKeyed`) не реализованы |
| 65 | ArrayBuffer immutability (immutable buffers, `sliceToImmutable`, `transferToImmutable`) |
| 64 | ShadowRealm не реализован |
| 34 | переполнение стека (TCO / proper tail calls) |
| 20 | decorators — синтаксис не поддержан |
| 8 | RegExp v/u-mode `buffer-boundaries` |
| 8 | AbstractModuleSource не реализован |
| 32 | прочее (мелкие Test262Error/SyntaxError; до фикса сюда входил и таймаут `replace-math`) |

Это штатный профиль неподдержанных proposals/фич (пробелы `test/language` — 323, `test/built-ins` — 250, остальное staging/intl402), а не падения host-сборки. **2 SKIPPED** — `Atomics.wait`-тесты с метаданными `CanBlockIsFalse` (как и у upstream).

**Что это значит.** Появился воспроизводимый conformance-оракул: регрессии LibJS теперь ловятся на полном Test262, а не только на своих on-device наборах. Но Test262 проверяет JS-семантику, а не DOM/CSS/Android; гонялся **host x86_64**, не Android-сборка; `test262-parser-tests` и `test-js`/`test-wasm` не запускались. 579 падений — отсутствующие фичи языка, не регрессии; в 0.4.8 они не чинились.

### Боковое меню: «Тесты и замеры» → Limes Bench

В боковое меню браузера добавлен пункт **«Тесты и замеры»** (EN: **«Benchmarks & tests»**) с иконкой `ic_article`. Он открывает **`https://tenlux.tech/limes/lab/`** — публичные бенч-страницы Limes (WebGL, TypedArray, Array и другие). Строки — RU и EN; пункт доступен из меню на любой странице; lab — обычный сайт, без специальных прав.

### Честно про GPUScore: где баг харнесса, а где — мы

Мы сняли Chrome 159 через CDP на том же Moto и том же `/run/`, чтобы не гадать. **`TypeError: Cannot read properties of null (reading 'appendChild')` в `_addTiming`/`benchmarkHelpers.js:173` — баг самого GPUScore, а не Limes.** Top-level страница `/run/tests/.../?bmQueueIndex=…` — wrapper (title, `BenchmarkHelpers`, но `#bm-dashboard` нет, `window === window.top`); она-то и бросает исключение, а настоящий тест грузится в **iframe** `content.html` (`window !== window.top`, дашборд есть). Chrome бросает то же исключение с тем же стеком, и iframe-тест при этом проходит. Наши `iframe`, `blob:`-iframe, `srcdoc`, `about:blank`+`document.write` и sandbox-фреймы работают. **Фикса нет и не нужно.**

Поэтому **цифры GPUScore core-тестов (Array/Bitwise) искажены харнессом и не годятся для сравнения**: цикл wrapper→iframe→навигация у Limes 9,39 / 7,39 / 43,0 с против Chrome 4,1 / 3,86 / 18,3 с — это время обвязки и загрузки, а не время JS-теста. Честные локальные ориентиры (одинаковые страницы, один Moto):

| Локальная страница | Limes 0.4.8 | Chrome 159 | Отношение |
|---|---:|---:|---:|
| Bitwise content в iframe (3 итерации) | **375 мс** | 272 мс | 1,38× |
| Built-in (локальная копия, 3 итерации) | **32,29 с** | 16,47 с | 1,96× |

То есть реальный разрыв — примерно **1,4× на Bitwise и 2× на Built-in**, а не «8×» и не «в 3 раза быстрее». Мы всё ещё медленнее — и не обещаем обратного.

**Что пробовали и не вошло.** Для Built-in пробовали natural-run adaptive merge sort + packed-фаст-путь `Array.prototype.reverse`: `reverse` 412 → 10 мс, `sort2` 2227 → ~1476 мс, но итог Built-in 30,88 → 30,54 с — **1–4%, в пределах разброса baseline и ниже порога 10–15%** → откатили, в 0.4.8 не вошло. B2 (call feedback → CallDirect) и B3 не вошли. **WebGPU-спайк** (wgpu-native + naga, `WGPU_TRI_PASS` на Tecno) — не в 0.4.8, только планы 0.4.9+; WebGPU в браузере по-прежнему нет (в GPUScore тест Skipped).

### Что ещё проверяли

| Проверка | Результат |
|---|---|
| `r23-cssom-test` | **52/52** (0.4.7 и финальная 0.4.8; 26 новых проверок F2) |
| `r19-array` | **133/133** (67 старых + 66 новых) |
| `splice-test` | **55/55** |
| `ta-semantics` / `ta-nursery-sem` / `ta-lazybuf-sem` / `webgl-texbuf` | **57/57**, **46/46**, **66/66**, **17/17** |
| Test262 (host, JIT OFF и ON) | **53 530 / 579 / 2 / 0**, 0 расхождений с upstream из 54 111 |
| x500, Moto | **103,2 / 104,8** (2 окна; база 103–105) |
| Краши/ANR | **0** (FATAL/SIGSEGV/ANR в logcat нет) |

### Чего в 0.4.8 нет

- **Bitwise и Built-in не ускорены** (локально 375 против 272 мс и 32,29 против 16,47 с; «в 3 раза» из GPUScore — артефакт харнесса); Built-in-оптимизация (natural-run sort) дала 1–4% и откачена.
- **`find`/`findIndex` не ускорены** (нативный вариант медленнее JIT-JS, откачен; p4 117/112 мс); **`getComputedStyle`** — 126,7 против 11,5 мс, это 0.4.9.
- **WebGPU нет** (спайк wgpu-native+naga — только исследование, 0.4.9+); Test262-парсер-тесты и `test-js`/`test-wasm` не запускались; Test262 — host x86_64, не Android; Tecno в CSSOM-раунде не участвовал; 5-мин соак и полный набор 0.4.7 не повторялись.

## Ограничения

- **«В 20 раз» — это `splice_mid_insert200`:** 200 вставок в середину, 5,4–5,8 → 0,2–0,3 мс на Moto и Tecno; весь p5 — 7,1–8,0 → 2,3 (Moto) / 1,9 (Tecno) мс. Выигрыш зависит от доли вставок в середину; p4 не изменился.
- **Style/dom — только Moto.** style-bench total 1361 → 758 мс (−44%) — медианы; разброс большой (baseline 1229–1481, финал 735–894), поэтому есть и отдельные фазы, и 4/4 прогона с `cssText` 54–60. Chrome-ориентир 162 мс снят на Tecno — другое устройство, не сравнение один-в-один. На Tecno 0.4.8 в этом раунде не мерили.
- **`getComputedStyle` остался медленным:** 126,7 против 11,5 мс у Chrome-ориентира; per-set prepare/invalidation — 94,9 против 22,4 мс. Это 0.4.9.
- **GPUScore:** `_timingsEl` — баг харнесса (Chrome в top-wrapper ловит тот же), iframe/blob работают; цифры core-тестов искажены обвязкой и для публичных обещаний не годятся. Локальные ориентиры — Bitwise 375 vs 272 мс (1,38×), Built-in 32,29 vs 16,47 с (1,96×): мы всё ещё медленнее; «быстрее Built-in/Bitwise» в 0.4.8 нет.
- **Не вошло:** Built-in-оптимизация (natural-run sort + reverse, 1–4%, шум), B2/B3, `find`/`findIndex` native (откачен), WebGPU-спайк (0.4.9+).
- **Test262:** 53 530 / 579 / 2 / 0 и 0 расхождений с upstream — host-билд LibJS (x86_64), не Android-раннер; `test262-parser-tests`, `test-js`, `test-wasm` не запускались. 579 падений — неподдержанные фичи (source-phase imports, import defer, Promise keyed, ArrayBuffer immutability, ShadowRealm, TCO, decorators и др.), не регрессии; 2 skipped — `Atomics.wait` с `CanBlockIsFalse`, как у upstream.
- **Меню:** пункт «Тесты и замеры» открывает `https://tenlux.tech/limes/lab/` — отдельный сайт; без сети страница, как и любой сайт, не откроется.
- **Охват:** финальная 0.4.8-сборка проверена на Moto (CSSOM 52/52, r19-array 133/133, splice 55/55, TA 57/46/66/17, x500 103,2/104,8); Tecno в r23 не трогали; 10-минутный соак, свайп-матрица и WAM-смоук 0.4.7 не повторялись; 0 крашей/FATAL/ANR.
- **Функциональные ограничения 0.4.5–0.4.7 остаются:** Ozon antibot, нет Widevine/DRM, только подписанные Mozilla XPI, перевод требует GMS, PWA без push/background sync/WebAPK, TenVault read-only.
- **Неофициальная сборка.** Limes 0.4.8 — неофициальная сборка на движке Ladybird (BSD-2-Clause); не связана с Ladybird Browser Initiative и не является официальным релизом Ladybird.

## Обновление

- **Standard APK:** `limes-0.4.8-arm64.apk` — 93 036 965 Б (88.7 МиБ), versionName `0.4.8`, versionCode **38**, SHA-256 `e05f441030e0279825a7d10cb9d8e1b00beb69f4d38e1dee6e8d615802ea1e39`. Встроенный апдейтер.
- **izzy-сборка:** `limes-0.4.8-izzy-arm64.apk` — 93 036 493 Б (88.7 МиБ), versionName `0.4.8-izzy`, versionCode **1034**, SHA-256 `23c85d683afb3c1ac2a9b04e2fb34d0b2e0ec79c029a130dfa9e4b8f50912d1b`; `IZZY_BUILD=true`, без встроенного апдейтера, обновления через F-Droid.
- Обе сборки — arm64, Android 11+ (minSdk 30, targetSdk 35), подписаны тем же сертификатом TenLux (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); пакет `tech.tenlux.ladybird` не меняется, поэтому 0.4.8 ставится поверх 0.4.7 с сохранением данных.
- **Манифест обновлений:** `https://tenlux.tech/limes/latest.json` (канонический) и `https://tenlux.tech/ladybird/latest.json` (старый URL, продолжает работать) указывают на 0.4.8 (versionCode 38).
- **Что внутри:** релизные сборки 0.4.8 — JIT-сборка с продуктовыми дефолтами; новых пользовательских настроек и флагов нет: пункт меню «Тесты и замеры» и все оптимизации работают по умолчанию. Исходники: ветка `release/0.4.8`, коммит `e8da06cbebd573c3791ecb97cc4ddd8674e1e110`.
- **Неофициальная сборка:** Limes 0.4.8 — неофициальная сборка на движке Ladybird (BSD-2-Clause). Не связана с Ladybird Browser Initiative; не официальный релиз Ladybird.

## Контрольные суммы
- `limes-0.4.8-arm64.apk` — 93 036 965 Б, versionCode 38, versionName 0.4.8, SHA-256 `e05f441030e0279825a7d10cb9d8e1b00beb69f4d38e1dee6e8d615802ea1e39`.
- `limes-0.4.8-izzy-arm64.apk` — 93 036 493 Б, versionCode 1034, versionName 0.4.8-izzy, SHA-256 `23c85d683afb3c1ac2a9b04e2fb34d0b2e0ec79c029a130dfa9e4b8f50912d1b`.
