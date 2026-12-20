# Limes 0.4.4 — полировка браузера: без орфана WebContent1, User-Agent Limes/0.4.4

Релиз от 21 декабря 2026. Компактный полировочный релиз поверх Limes 0.4.3: исправлен орфан WebContent1, остававшийся после долгой сессии SAF DocumentsUI (~200 МБ), а браузер теперь сообщает продуктовый токен `Limes/0.4.4`, сохраняя совместимостный токен `Chrome/159.0.0.0 Mobile`. Всё из 0.4.3, 0.4.2 и 0.4.1 включено.

> **Неофициальная сборка на движке Ladybird. Не связана с Ladybird Browser Initiative.** Это не официальный релиз Ladybird.

## Что изменилось в 0.4.4

### Нет орфана WebContent1 после долгой SAF-сессии
- **Причина:** устаревший `boundName` плюс resume-rebind, который спавнил helper без IPC-транспорта. Теперь неактивные привязки освобождаются, и только `Process::spawn` создаёт helper'ы; путь восстановления при реальной смерти процесса не изменён.
- **Результат:** после долгой сессии SAF DocumentsUI (например, выбор `.xpi` в системном пикере) лишний helper WebContent1 больше не остаётся — орфан ~200 МБ из ограничений 0.4.3 исправлен.
- **Проверено на Moto G60s:** после долгого SAF-сценария лишнего процесса WebContent1 нет; VK, Google AI Mode и example.com проходят.

### User-Agent: `Limes/0.4.4`, Chrome/159 Mobile сохранён
- Продуктовый токен User-Agent теперь **`Limes/0.4.4`**: `ENGINE_NAME` — `Limes`, а версия сборки выровнена на 0.4.4 (`CMakeLists.txt` project VERSION 0.4.4 → `BROWSER_VERSION`), поэтому версия в UA совпадает с релизом.
- Совместимостный токен **`Chrome/159.0.0.0 Mobile`** (вместе с токеном Safari) сохранён без изменений; Google AI Mode и другие сайты, которые на него полагаются, продолжают работать.

### Всё из 0.4.3 / 0.4.2 / 0.4.1 включено
- **Полировка расширений (0.4.3):** карточка каталога addons.mozilla.org и ссылка на uBlock Origin на экране «Расширения» (AMO открывается в новой вкладке Limes), подсказка по установке и предупреждение; dev-тумблер «Разрешить неподписанные расширения (для разработчиков)» с `AlertDialog` (по умолчанию выключен; `extensions.allow_unsigned`, `registry.set_allow_unsigned`); иконки и описания из `manifest.json` установленных XPI (`__MSG_key__` через `_locales/messages.json`, raster-иконки приоритетнее SVG, fallback — буква в круге); у uBlock Origin красный щит и «Finally, an efficient blocker…».
- **WebExtensions на Android (0.4.2):** Настройки → Расширения → **«Установить из файла»** (SAF) ставит подписанный Mozilla `.xpi`; включить / выключить / удалить / перезапустить; реальный **uBlock Origin 1.77.4** блокирует запросы script, image и subdocument через `webRequest` / EasyList; **16 слотов WebContent** (было 8); prompt'ы расширений со страниц уходят в `ExtensionsActivity`; pending XPI-файлы чистятся.
- **Фиксы 0.4.1:** российский TLS (Russian Trusted Root CA + Sub CA 2024); фиксы рендера (guard первого quad, Skia-поверхности и swapchain только на кадровом потоке, сброс батча rounded-блитов — видимая VK-модалка); ввод OTP с Yandex Keyboard и Gboard; защита от устаревшего ALooper notifier; fallback при ошибке аудиовыхода; reorder тестов планирования; исключение Yandex Market для скриплета `adSystem`.

## Ограничения
- **Ozon antibot-заглушка остаётся известным ограничением.** TLS, сеть и рендер в порядке; challenge-скрипт Ozon загружается и исполняется, но Ozon всё равно отвечает incident-заглушкой «Looks like there is no connection… Refresh page». Это отдельная задача по anti-bot/fingerprint.
- **RuStore:** заявка 0.1.2 всё ещё на модерации; 0.4.4 распространяется через GitHub и tenlux.tech.
- **Расширения по умолчанию ограничены подписанными Mozilla XPI.** Неподписанные ставятся только при включённом dev-тумблере «Разрешить неподписанные расширения (для разработчиков)» (по умолчанию выключен; показывает предупреждение). Chrome Web Store и CRX-пакеты не поддерживаются. Живой prompt разрешений, поток `can_review` / review и pending cleanup инструментально не проверялись.
- **Widevine/DRM не поддерживается.** Netflix и платная часть Кинопоиска не проигрываются.
- **Не в этом релизе:** работы по кодекам H.264/H.265/VP9/AAC и кодек-прототип деда в 0.4.4 не входят.
- **Без изменений с 0.4.3 / 0.4.2 / 0.4.1 / 0.4.0:** MediaCodec покрывает видео H.264/H.265/VP9 и аудио AAC (остальное — через FFmpeg fallback); покрытие скриплетов ~98,65%; режим чтения эвристический и сохраняется только для не-приватных вкладок; подсчёт нарушений песочницы выключен по умолчанию; шесть backing stores стоят +29,7 МБ Graphics / +27,7 МБ total PSS относительно 4-store сборки; ICU урезана до root/en/ru; сервис ImageDecoder на устройстве не стартует (seccomp-фильтр проверен только компиляцией); ограничения паролей, нет лимита скорости загрузок, Failed-загрузки начинаются заново, pull-to-refresh — оценка по прокрутке, `Temporal.Duration.round()` бросает `RangeError` у перехода часового пояса с пропуском целого дня.

## Обновление
- **Standard APK:** `limes-0.4.4-arm64.apk` — 82 744 143 Б (78,9 МиБ), versionName `0.4.4`, versionCode **34**, SHA-256 `c38da765f4301455d9e25f56cb180fbdfbca08b920181c034b40731052ec210f`. Встроенный апдейтер.
- **izzy-сборка:** `limes-0.4.4-izzy-arm64.apk` — 81 222 703 Б (77,5 МиБ), versionName `0.4.4-izzy`, versionCode **1030**, SHA-256 `404b2bbd4a9adf3a99411a3c79ba512f9bd13098e845076ad14b25e99e9dbec1`; `IZZY_BUILD=true`, без встроенного апдейтера, обновления через F-Droid.
- Обе сборки — arm64, Android 11+ (minSdk 30, targetSdk 35), подписаны тем же сертификатом TenLux (SHA-256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917`); пакет `tech.tenlux.ladybird` не меняется, поэтому 0.4.4 ставится поверх 0.4.3 с сохранением данных.
- **Манифест обновлений:** `https://tenlux.tech/limes/latest.json` (канонический) и `https://tenlux.tech/ladybird/latest.json` (остаётся рабочим для установленных сборок) теперь указывают на 0.4.4 (versionCode 34).
- **Неофициальная сборка:** Limes 0.4.4 — неофициальная сборка на движке Ladybird (BSD-2-Clause). Не связана с Ladybird Browser Initiative; не официальный релиз Ladybird.

## Контрольные суммы
- `limes-0.4.4-arm64.apk` — 82 744 143 Б, versionCode 34, versionName 0.4.4, SHA-256 `c38da765f4301455d9e25f56cb180fbdfbca08b920181c034b40731052ec210f`.
- `limes-0.4.4-izzy-arm64.apk` — 81 222 703 Б, versionCode 1030, versionName 0.4.4-izzy, SHA-256 `404b2bbd4a9adf3a99411a3c79ba512f9bd13098e845076ad14b25e99e9dbec1`.
