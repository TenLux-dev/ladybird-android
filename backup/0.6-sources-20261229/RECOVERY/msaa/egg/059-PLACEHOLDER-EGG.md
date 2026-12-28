# 059-PLACEHOLDER-EGG — пасхалка №1 Limes (0.5.10, task-257): сценка в hint поиска на первом запуске после обновления

**Дата:** 28.12.2026, 23:00–23:55 VLAT · **task-257** (owner: «давай хелп будет первой пасхалкой)») · **Moto G60s** (основные тесты) · **Tecno KL7** (EN-локаль/стартовая).
**Ветка:** `feat/059-placeholder-easter` от `bbbda77f7e2b` (0.5.9+W4 default ON), **коммит `90b4d232499cad4c3c73105e06bef1d1c5dbdb1a`** (не мержена; в 0.5.9 не идёт).
**APK:** `Limes-059-easter.apk` — **95 661 587 Б**, sha256 **`e984515017ea02dd12914df9f4148cd7a33d18b2e2bd93ae9f8f7f92e9f39c84`**, **vc58 / `0.5.10-egg`** (JIT ON; тест-сборка 0.5.10). Сборка p427 (`p427-build-easter.sh`, `build-059-easter.log`, 23:27:42–23:33:36 = 354 с).

## 0. Итог
- **Пасхалка работает:** первый запуск после обновления (0.5.9 vc57 → vc58) на стартовой в обоих полях поиска (большое поле `start_search` + нижняя адресная строка `urlEditText`) посимвольно печатается **«Помогите, я запер…»** → пауза с мигающим курсором `▌` → backspace → возвращается обычный hint **«Введите адрес или запрос»**. Второй запуск — сценки нет. Фокус/тап, ввод, HOME (onPause), поворот (onConfigurationChanged) — немедленно отменяют и возвращают обычный hint. 0 FATAL/ANR.
- **EN-локаль (Tecno):** “Help, I am trapped…” → backspace → “Enter URL...”. Локаль сброшена, RU-UI вернулся.
- **Пул фраз (`EGG-POOL-MERGED.md` v1) заведён** (`placeholder_egg_pool`, RU+EN, 6 фраз); выбор `(versionCode − 58) mod 6` → vc58 = первая «Помогите, я запер…». Следующие версии — «Без паники» и т.д. по кругу v1; для другого релизного vc поправить базовую константу **58**.
- **Важно про текст:** реальный текущий hint в коде — **«Введите адрес или запрос» / “Enter URL...”** (`url_edit_default`, `values-ru`/`values`), а не «Поиск или адрес» / “Search or address”. Сценка возвращает именно реальный hint (в отчёте/спеке — поправить ссылку).
- **Оговорки:** (1) **Tecno остаётся на `0.5.10-egg` (vc58)** — решение lead: данные/настройки не трогать, uninstall не делать (откат на vc57 система блокирует: `INSTALL_FAILED_VERSION_DOWNGRADE`, `adb install -r -d` / `pm install -r -d` не помогли; uninstall стёр бы данные владельца); (2) на Tecno `last_seen_version_code=58` уже записан → сценка там больше не покажется; (3) на Moto `pm clear` → данные сброшены (тестовый телефон), после тестов — 0.5.9 vc57 clean; (4) **versionCode/pool:** база пула = 58 (`(versionCode − 58) mod 6`). Если релизный vc = **58** → на Tecno просто обновление без сценки (lastSeen=58), на Moto/новых установках — 1-я фраза «Помогите, я запер…». Если релизный vc = **59** → на Tecno покажется 2-я фраза пула **«Без паники»** (и на новых установках/после сброса тоже 2-я!) — по lead это ок; но если для 0.5.10 обязательна именно 1-я фраза при vc59 — поправить базовую константу на 59 (тогда Tecno с lastSeen=58 увидит 1-ю ещё раз). **Рекомендация: релизный 0.5.10 = vc58** — тогда пул и lastSeen согласованы (Moto после pm clear — 0, Tecno — 58 → у владельца уже показано).
- **Гейты регрессии на egg-APK:** 13 стр **744/0** (crash 0) ✓; **x500: med 103.3 / 101.3** (в пределах дрейфа: база вечером 103.7–106.2; egg-код вне рендер-пути) — см. §7; FATAL/ANR 0.

## 1. Где код (файлы и логика)
| файл | что |
|---|---|
| **`UI/Android/src/main/java/tech/tenlux/ladybird/PlaceholderEgg.kt`** (новый, ~135 строк) | Контроллер сценки: `start(): Boolean`, `cancel()`, `isRunning`. Меняет **только `EditText.hint`** у списка полей; значение, фокус, IME, autofill не трогает. Свой `Handler(Looper.getMainLooper())`, `generation` для отмены, один `Runnable`-шаг за раз. Reduced motion: `ValueAnimator.areAnimatorsEnabled()==false` → статичный текст `HOLD_STATIC_MS=2200` без печати/backspace, потом обычный hint. |
| `UI/Android/src/main/java/tech/tenlux/ladybird/LadybirdActivity.kt` | +73 строки: поля `placeholderEgg/placeholderEggPending/placeholderEggScheduler/placeholderEggRunnable`; `PLACEHOLDER_EGG_DELAY_MS = 700L`; `initPlaceholderEgg()` (создаёт контроллер для `[startPage.searchFieldForEgg(), urlEditText]`, обычный hint `R.string.url_edit_default`, фраза из пула; вешает TextWatcher'ы (непустой текст → cancel) и focus-listener на `start_search`); `schedulePlaceholderEgg()`; `cancelPlaceholderEgg()` (лог `PLACEHOLDER-EGG: отменена …`, если сценка шла); вызовы: `initPlaceholderEgg()` в `onCreate`; `schedulePlaceholderEgg()` в конце `showStartPage()`; `cancelPlaceholderEgg()` в `onPause()`, `onDestroy()`, `hideStartPage()`, `onConfigurationChanged()` (поворот: activity НЕ пересоздаётся — `configChanges` в манифесте, поэтому отдельный хук), в существующем `urlEditText.setOnFocusChangeListener` (hasFocus → cancel). `appVersionCode()` = `packageManager.getPackageInfo(packageName,0).longVersionCode`. |
| `StartPageView.kt` | +3 строки: `internal fun searchFieldForEgg(): EditText = searchField`. |
| `BrowserPrefs.kt` | +10 строк: `KEY_LAST_SEEN_VERSION_CODE = "last_seen_version_code"` в `browser_prefs`; `lastSeenVersionCode(context): Long` (default 0) / `setLastSeenVersionCode(context, code)`. |
| `res/values/strings.xml`, `res/values-ru/strings.xml` | `string-array placeholder_egg_pool` (6 v1-фраз; EN: Help, I am trapped… / Don't panic / This text wasn't typed by hands / Now? / Nothing behind the door / Checking the line; RU: Помогите, я запер… / Без паники / Этот текст набран не руками / Сейчас? / За дверью ничего нет / Проверка связи). |
| `UI/Android/build.gradle.kts` | тестовая версия: `versionCode 57→58`, `versionName "0.5.9-w4d"→"0.5.10-egg"`. |

Патч-скрипты: `egg_patch.py` (основные правки), `egg_pool_patch.py` (пул), `PlaceholderEgg.kt` (исходник, копируется в ветку).

## 2. Сценарий и тайминги
- **RU** «Помогите, я запер…» (18 символов): печать **60 мс/символ** (1080 мс) → **hold 1700 мс** с мигающим курсором `▌` (425 мс вкл/выкл, `"…▌"` ↔ `"…"`) → **backspace 30 мс/символ** (540 мс, удаляет по одному) → 200 мс пусто → обычный hint. **Итого ≈ 3.5 с** (плюс задержка старта 700 мс после `showStartPage` — «после первого кадра», старт не блокируется).
- **EN** “Help, I am trapped…” (19 символов) ≈ 3.6 с.
- **Reduced motion** (аниматоры выключены в системе): статичный текст 2.2 с → обычный hint (без печати/backspace).
- Только hint: `EditText.hint`; `text` не меняется; клавиатура не вызывается; IME/autofill не трогаются; звука нет. TalkBack: не live-region, hint просто меняется (каждую букву не зачитывает); после — обычный hint.
- Контраст: используется штатный `android:textColorHint="?attr/lucent_dim"` — как у обычного hint.

## 3. Триггер и «1 раз на версию»
- `BrowserPrefs.lastSeenVersionCode(this) != appVersionCode()` (в `browser_prefs`, ключ `last_seen_version_code`, default 0). **Первая установка** (ключа нет → 0) и **первый запуск после обновления** (0.5.9 vc57 ключ не писал → 0) → показываем. **Версия записывается в момент фактического старта сценки** (`setLastSeenVersionCode(this, code)`) — второй запуск/повторный `showStartPage` в том же процессе не повторяют.
- Условия показа (в `schedulePlaceholderEgg`): стартовая показана (`showStartPage`), оба поля пусты, ни одно не в фокусе; на страницах не показываем (там `showStartPage` не вызывается; address bar с URL заполнен). Если при запуске восстановлена сессия со страницей — сценки нет и версия НЕ записывается → сценка появится при первом открытии стартовой (новой вкладки/Home) в этой версии; один раз.
- Задержка: `postDelayed(…, 700 мс)` от `showStartPage`; в runnable повторно проверяются `isFinishing/isDestroyed`, `startPage.visibility==VISIBLE && isShown`, `lastSeen != code`, а `PlaceholderEgg.start()` — что все поля видны/пусты/без фокуса. `isShown` в `showStartPage` (вызывается из `onCreate` до прикрепления к окну) не проверяется намеренно — только в отложенном runnable (иначе всегда false; поймано тестом и исправлено в `5fb7df5`).
- Пул: `resources.getStringArray(R.array.placeholder_egg_pool)`, индекс `Math.floorMod(appVersionCode() - 58L, pool.size)`.

## 4. Стоп-хуки (немедленный возврат обычного hint + снятие таймеров)
- **Фокус/тап** в `start_search` → `setOnFocusChangeListener { hasFocus -> cancel }`; в `urlEditText` → существующий `setOnFocusChangeListener` дополнен `cancelPlaceholderEgg()` в ветке `hasFocus`.
- **Начало ввода**: `TextWatcher.afterTextChanged` на обоих полях — непустой текст → cancel. (Сценка меняет только hint → watcher не срабатывает.)
- **onPause** (HOME/уход в фон) → cancel; **onDestroy** → cancel; **hideStartPage** (переход на страницу) → cancel; **onConfigurationChanged** (поворот/смена конфигурации — activity не пересоздаётся из-за `configChanges`) → cancel.
- `cancel()`: `generation++`, `removeCallbacks(step)`, `running=false`, всем полям возвращается `ordinaryHint`. `schedulePlaceholderEgg()` в начале тоже зовёт `cancelPlaceholderEgg()` (сброс старого pending).
- Логи (тег `LBSwap`): `PLACEHOLDER-EGG: сценка показана (versionCode=58)`; `PLACEHOLDER-EGG: отменена (фокус/ввод/фон/скрытие стартовой)`.

## 5. Тесты Moto (0.5.9 vc57 → `Limes-059-easter.apk` vc58; RU; `deviceLocked=0`)
| сценарий | что делал | результат / evidence |
|---|---|---|
| **T1 первый запуск после обновления** | install -r — поверх 0.5.9 (данные после pm clear — «первая установка»-путь; ключа last_seen не было); `am start -n …/.LadybirdActivity`; серия скриншотов каждые ~0.42–0.6 с; `egg_t1.ps1 -Tag t1` | **✓** OCR по кадрам: `t1-00/01` пусто/ещё нет → `t1-02` **«Помоги»** (идёт печать) → `t1-03`, `t1-04` **«Помогите, я запер…»** + курсор `▌` (в ОБОИХ полях; см. `egg-t1-04.png`) → `t1-05` **«Помогит»** (backspace) → `t1-06…13` **«Введите адрес или запрос»** (обычный hint). Лог: `PLACEHOLDER-EGG: сценка показана (versionCode=58)`. FATAL/ANR 0. |
| **T2 второй запуск** | force-stop → `am start`; `egg_t1.ps1 -Tag t2` | **✓** сценки нет: OCR всех кадров — «Введите адрес или запрос»; в логе `PLACEHOLDER-EGG` отсутствует. |
| **T3 фокус/тап во время сценки** | pm clear → запуск → через 2.3 с `input tap 540 250` (поле поиска) | **✓** лог: `показана` 23:26:01.586 → `отменена` 23:26:02.346 (через ~0.76 с после показа, до конца печати); `mInputShown=true` (клавиатура), hint обычный «Введите адрес или запрос» (`egg-t3-focus.png`). |
| **T4 фон / HOME** | pm clear → запуск → через 2.6 с HOME | **✓** лог: `показана` 23:26:35.413 → `отменена` 23:26:36.552; повторный `am start` (та же task) — новой «показана» нет, hint обычный (`egg-t4-relaunch.png`). |
| **T5 поворот** | pm clear → запуск → 2.6 с → `accelerometer_rotation=0; user_rotation=1` (ROTATION_90) | **✓** (после фикса `onConfigurationChanged`): лог `показана` 23:34:10.456 → `отменена` 23:34:11.225; в landscape — обычный hint (`egg-t5b-rotate.png`, OCR «Введите адрес или запрос»). Настройки возвращены (accel=1, user=0). |
| **T1/T2 повторно на финальной сборке** (`e98451…`) | pm clear → запуск → скриншот на ~3.4 с и ~6.6 с; затем force-stop → запуск → ~4.2 с | **✓** `egg-final-t1a.png` — «Помогите, я запер…», `egg-final-t1b.png` — обычный; 2-й запуск `egg-final-t2.png` — обычный, лога `PLACEHOLDER-EGG` нет. |
| FATAL/ANR | все `egg-*-logcat.txt` | **0** |

## 6. Tecno (0.5.10-egg vc58; стартовая; EN-локаль)
- `cmd locale set-app-locales tech.tenlux.ladybird --locales en` → get-app-locales `[en]`. Install `Limes-059-easter.apk` (vc58) поверх 0.5.9.
- Запуск восстановил вкладку (страница tenlux) → сценки нет (корректно: не стартовая). Тап по кнопке «Домой» (нижняя панель; сработал тап ~(95, 2350)) → стартовая → **сценка EN**: OCR `egg-tecno-tap2.png`: **“Help, I am trapped…”** (с курсором), лог `PLACEHOLDER-EGG: сценка показана (versionCode=58)` 23:36:30.950 → после сценки OCR `egg-tecno-en-c.png`: **“Enter URL...”** (обычный hint EN), стартовая с плитками/недавно.
- Повторно (Home/перезапуск) не показывается.
- Локаль сброшена: `cmd locale set-app-locales tech.tenlux.ladybird` → `[]`; RU-UI: «Введите адрес или запрос» (`egg-tecno-after-restore.png`). Настройки не трогала: tran=120, peak=120.0, min=60, stayon=7, timeout=1800000; флаги — только `gpu-compositor-active.flag`.
- **Откат на 0.5.9 (vc57) на Tecno не удался:** `adb install -r -d` и `pm install -r -d` → `INSTALL_FAILED_VERSION_DOWNGRADE: Update version code 57 is older than current 58` (на Moto `-d` сработал). Uninstall + 0.5.9 стёр бы данные владельца. **Решение lead: оставляем Tecno на `0.5.10-egg` (vc58), данные/настройки не трогать, uninstall не делать** (это 0.5.9+W4 default ON+пасхалка; работает). `last_seen_version_code=58` на Tecno записан → сценка там больше не покажется. **Предупреждение:** если релизный versionCode будет 58 — на Tecno просто обновление без сценки; если 59 — на Tecno покажется 2-я фраза пула «Без паники» (по lead — ок). `Limes-059-ff.apk` (vc57) на Tecno не встанет без uninstall.

## 7. Гейты регрессии на egg-APK (Moto, `Limes-059-easter.apk` vc58)
| гейт | результат | evidence |
|---|---|---|
| **13 стр** (`picks_qa_msaa.py tests egg`, 13 страниц: r17-array 133, r22-sort 63, r23-cssom 52, r32dom 48, r33st 51, splice 55, ta-semantics 57, ta-nursery-sem 46, ta-lazybuf-sem 66, webgl-texbuf 17, r29re 59, r30freeze 60, r27remove 37) | **744 pass / 0 fail, crash 0** ✓ | `qa-q2/tests-egg.json`, `qa-q2/tests-egg-*-logcat.txt` |
| **x500** (`webgl3d.html?n=500`, 22 с, LBSwap fps; 2 набора) | **med 103.3** (mean 102.5, max 110.0) и **med 101.3** (mean 100.1, max 105.9) — **формально ниже 104 на 0.7–2.7**; в тот же вечер база 0.5.9 OFF давала 106.2, ON 105.1, FF-сборка у q4-jit — 103.7–104.1 → **в пределах дрейфа/шума**; egg-код не в рендер-пути (сценка при старте с URL не запускается, hint-анимация только на стартовой) | `q2fps-x500-egg-logcat.txt`, `q2fps-x500-egg2-logcat.txt`, `q2fps-x500-egg*-pre.png` |
| **FATAL/ANR** | 0 (x500, 13 стр, все egg-логи) | `q2fps-x500-egg*-logcat.txt` |
| **Старт/сценка** | не влияет: задержка 700 мс после `showStartPage`; при старте с URL стартовая не показывается → egg не запускается | код: `schedulePlaceholderEgg()` только из `showStartPage` |

**Вывод по гейтам:** 13 стр 744/0 ✓; x500 — в пределах шума (101–103 vs база 103.7–106.2); для формального «≥104» можно перемерить x500 на остывшем телефоне после RC-сборки (egg-код не затрагивает этот путь).

## 8. Как проверить руками
```
# обновление 0.5.9 (vc57) → тест-APK (vc58), данные сохраняются; ключа last_seen ещё нет → покажет
adb -s ZY22DZVLMC install -r Limes-059-easter.apk
adb -s ZY22DZVLMC logcat -c
adb -s ZY22DZVLMC shell "am force-stop tech.tenlux.ladybird; am start -n tech.tenlux.ladybird/.LadybirdActivity"
# смотреть ~4 с: «Помогите, я запер…» печатается → курсор ▌ → backspace → «Введите адрес или запрос»
adb -s ZY22DZVLMC logcat -d -v time | grep PLACEHOLDER-EGG   # показана/отменена
# повторный запуск — сценки нет; сброс «первого запуска» — pm clear (Moto) → покажет снова
```
Артефакты: `egg_t1.ps1` (запуск + серия скриншотов + лог), `egg-*.png`, `egg-*-logcat.txt`, `egg-*.mp4` (screenrecord, если записался), `egg_ui_dump.py`, `egg_ui*.xml`.

## 9. Ограничения / оговорки
- Тест-сборка `0.5.10-egg` = 0.5.9 + W4 default ON + пасхалка; **не мержить в 0.5.9**; версия 0.5.10.
- Реальный hint — «Введите адрес или запрос»/“Enter URL...” (не «Поиск или адрес»); в спеке/отчётах поправить.
- `versionCode=58` зашит базой для пула (`versionCode − 58`): если релизный 0.5.10 получит другой vc — поправить константу, иначе первая фраза не гарантирована.
- Tecno: осталась на `0.5.10-egg` vc58 (откат на 0.5.9 блокируется; uninstall = потеря данных владельца). `last_seen=58` → на Tecno сценка больше не появится; `Limes-059-ff.apk` vc57 на Tecno не встанет.
- Moto: данные приложения сброшены (`pm clear`) в ходе тестов; после тестов — 0.5.9 vc57 clean (last_seen сброшен → на 0.5.10 покажет).
- Поворот: activity не пересоздаётся (`configChanges`), поэтому отмена — через `onConfigurationChanged` (добавлено после первого теста, где сценка продолжалась в landscape).
- First launch после обновления при восстановленной сессии со страницей — сценки нет (только стартовая/пустое поле); покажется при первом открытии стартовой в этой версии (1 раз).
- EN-локаль проверена на Tecno (per-app locale); на Moto — RU (системная ru). RTL/длинные фразы пула — не проверялись (v1: 7–29 символов; max «Этот текст набран не руками»/“This text wasn't typed by hands” — 29/31, влезает в 1 строку при 15sp; не тестировал).
- Reduced motion: код-путь `ValueAnimator.areAnimatorsEnabled()==false` не проверял на устройстве (нужно вкл. «Убрать анимации» в настройках). Логика: статичный текст 2.2 с → обычный hint.
- x500 на egg-APK: med 103.3 / 101.3 — формально ниже 104 (на 0.7–2.7), но в тот же вечер база давала 103.7–106.2 (дрейф); egg-код не в рендер-пути. Для формального ≥104 — перемерить x500 после остывания/на RC.
- В `versionName` тест-сборки `0.5.10-egg`; для релиза 0.5.10 собрать с обычным именем `0.5.10` и нужным versionCode (см. §0 про пул/58/59).

## 10. Артефакты и состояние
Артефакты в `release-058`: `Limes-059-easter.apk`, `059-PLACEHOLDER-EGG.md`, `PlaceholderEgg.kt`, `egg_patch.py`, `egg_pool_patch.py`, `egg_t1.ps1`, `egg_ui_dump.py`, `egg-t1-*.png`, `egg-t1-logcat.txt`, `egg-t1.mp4`, `egg-t2-*.png`, `egg-t2-logcat.txt`, `egg-t3-focus.png`, `egg-t4-relaunch.png`, `egg-t5b-rotate.png`, `egg-final-t1a/t1b/t2.png`, `egg-tecno-*.png`, `egg-tecno-launch.png`, `egg_ui_tecno.xml`, `build-059-easter.log`, `p427-build-easter.sh`.
**Состояние:** ветка `feat/059-placeholder-easter` @`90b4d232499c` (не мержена; ветка/коммит готовы к merge в RC); lb-msaa — `feat/057-candidate` (q4-jit); **Tecno** — `0.5.10-egg` vc58 (решение lead: оставить; RU-стартовая, флаги `gpu-compositor-active` only, настройки 120/120/60/stayon7/1800000 не тронуты, EN-локаль сброшена; lastSeen=58); **Moto** — 0.5.9 vc57 clean (pm clear + `install -r -d`, флаги сняты/`gpu-compositor-active`, unlocked); передан q4-jit для FF/x500/wiki; мой node-сервер 8139 остановлен, reverse 8091/8139 сняты.
