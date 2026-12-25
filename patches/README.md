# Серия патчей Limes 0.4.5

> **Note:** this patch series covers **0.4.5**. The full, current **0.5.4** source tree (Ladybird engine + Limes patches + Android UI) is on the `android` branch of this repository — see the root README, section “Full source & building”.

Порт распространяется как серия `git am`-патчей поверх конкретного коммита апстрима Ladybird.

## База

**`6ba5e96cb7fb`**, release/2026.51 (18 декабря 2026).

```bash
git clone https://github.com/LadybirdBrowser/ladybird.git
cd ladybird
git checkout 6ba5e96cb7fb
git am /path/to/ladybird-android/patches/*.patch
```

## Серия 0.4.5

Проверено: серия из **46 патчей** применяется на `6ba5e96cb7fb` без конфликтов (`git am --keep-cr`, 46/46).
После 0001–0034 дерево совпадает с деревом Limes 0.4.4 (`fbfd512877f`, полный хэш
`fbfd512877f1be62f3981639856bf2daae8412fc`, дерево `538b523ff4ba867fa8b48ae2ad7b658dd4d5bf5b`).
После всех 46 патчей дерево — production-дерево Limes 0.4.5:
`b1a56b96a1ea0ffdbc6451d9cb43b1803968ad86`. Оно совпадает с деревом ветки Limes 0.4.5 (`main` =
`8cfd22793b2`, полный хэш `8cfd22793b252c8e8362ed5ea5b73f653d4f1e42`, дерево
`32240767768c0dbfca3d4054cd7f56d7aea03190`) во всех 74 production-путях байт-в-байт и отличается
ровно 8 тестовыми путями, которые в публичную серию не входят (см. «Тесты» ниже).

**Как устроена серия.** Серия 0.3.5 (244 патча) была построена на предыдущей базе `d43b0f6e43`
(release/2026.50.2). В 0.4.0 апстрим переехал на release/2026.51 (~2572 коммитов), поэтому старые
пошаговые патчи поверх новой базы не применяются. Публичная серия пересобрана заново: изменения
итогового дерева 0.4.0 относительно `6ba5e96cb7fb` (548 файлов, +65 807/−519 строк) разбиты на 9
логических групп (squash по областям) — это патчи 0001–0009; затем 0010–0026 — пошаговые коммиты
Limes 0.4.1 (TLS, рендер, ввод, VK, аудио, planning, Yandex Market и release-коммит), 0027–0030 —
WebExtensions на Android (пилот, Phase 1, 16 слотов WebContent + pending cleanup + bump 0.4.2/vc32/izzy1028,
маршрутизация prompt'ов), 0031–0032 — полировка расширений 0.4.3 (AMO-карточка, dev-тумблер
неподписанных, иконки/описания из manifest, __MSG__/raster, bump 0.4.3/vc33/izzy1029), 0033–0034 — полировка браузера 0.4.4
(UA Limes/0.4.4 + ENGINE_NAME Limes, безопасный resume-reconcile helper'ов без орфана WebContent1, CMake VERSION 0.4.4,
bump 0.4.4/vc34/izzy1030), а 0035–0046 — пошаговые изменения Limes 0.4.5 по темам (12 патчей: i18n-промпты
расширений, автообновление через AMO, Share/тосты, импорт/экспорт закладок, поиск и группы вкладок, force-dark,
popup расширений, PWA/офлайн, tenlux-mediacodec 0.5.0-alpha.3, release-бамп 0.4.5, ML Kit перевод, TenVault bridge).
Вместе они дают production-дерево 0.4.5 байт-в-байт. Старая история коммитов и 244-патчевая серия сохранены в истории git (коммит `64cbe9f`).
Публичная серия 0001–0046 — канонический источник сборки. Полный чистый снапшот исходников Limes 0.4.5
(production, без тестов и экспериментов) лежит в ветке
[`source`](https://github.com/TenLux-dev/ladybird-android/tree/source) и приложен к релизу v0.4.5 архивом
[`limes-0.4.5-source.tar.gz`](https://github.com/TenLux-dev/ladybird-site/releases/download/v0.4.5/limes-0.4.5-source.tar.gz).
Полная пошаговая история разработки остаётся приватной.

**Тесты.** По решению владельца публичная серия 0.4.5 несёт только production-изменения, без новых
тестов. В патчи 0035–0046 не входят 8 путей, которые ветка 0.4.5 добавляет или меняет в тестовой части:
`Tests/LibWebView/CMakeLists.txt`, `Tests/LibWebView/TestWebAppManifest.cpp` и шесть новых Kotlin-тестов
`UI/Android/src/test/java/tech/tenlux/ladybird/{ExtensionUpdatesTest,PwaModelsTest,TabGroupsTest,TabSearchTest,TenVaultBackendTest,TranslateTextTest}.kt`.
Эти файлы остаются в ветке `renderer-v2`. Тесты, уже опубликованные в 0001–0034 (включая `Tests/` и
старые Kotlin-тесты), не переписывались и после `git am` на месте. Поэтому публичное дерево 0.4.5 —
это дерево ветки 0.4.5 минус перечисленные 8 путей; сборка production-кода от них не зависит
(Android unit-тесты и `Tests/LibWebView` в `assembleRelease` не входят). Внутрикрэйтные Rust-тесты
адаптеров `Libraries/LibMediaCodecs/Rust/src/mediacodec/{audio,core_compat,video}_adapter_tests.rs`
— часть исходников crate `tenlux-mediacodec` и оставлены в 0043.

| # | Патч | Что внутри |
|---|---|---|
| 0001 | Android app | Limes branding и иконка, UI, JNI, ресурсы (`UI/Android`, 241 файл) |
| 0002 | build system | CMake, vcpkg, зависимости, тулинг (18 файлов) |
| 0003 | engine port | LibWeb, LibWebView, LibJS, базовые библиотеки под release/2026.51 (108 файлов) |
| 0004 | compositing / adblock / sandbox | LibCompositing (renderer-v2), LibFetch (скриплеты/адблок), LibSandbox (56 файлов) |
| 0005 | media libraries | LibMedia, LibMediaCodecs, LibCamera — Rust MediaCodec, blacklist/fallback (22 файла) |
| 0006 | Compositor service | renderer-v2, 6 backing stores, Skia payload fix (42 файла) |
| 0007 | media services | MediaServer, AudioServer, VideoDecoderServer, CameraServer, ImageDecoder (34 файла) |
| 0008 | WebContent / RequestServer / WebRTC | сервисные процессы (16 файлов) |
| 0009 | tests | 11 файлов |
| 0010–0026 | 0.4.1 fixes | 17 пошаговых патчей: TLS Russian Trusted Root/Sub CA 2024, guard первого quad, Skia surfaces/swapchain на кадровом потоке, flush batched blits (VK modal), OTP-ввод Yandex/Gboard, ALooper notifier UAF guard, audio output-error fallback + fault injection, planning reorder/tests, Yandex Market scriptlet exception, release 0.4.1 (vc 31 / izzy 1027) |
| 0027–0030 | 0.4.2 WebExtensions | 4 пошаговых патча: pilot (auto-accept prompts, scan pending XPI, force profile Owner), Phase 1 (ownership predicate, JNI ExtensionsBridge, ExtensionsActivity, SAF install, prompts), Phase 1 final (16 WebContent slots без busy reuse, pending XPI cleanup, version 0.4.2 / vc32 / izzy1028), prompt routing со страниц в ExtensionsActivity |
| 0031–0032 | 0.4.3 extensions polish | 2 пошаговых патча: AMO catalog card + open AMO in new Limes tab via EXTRA_OPEN_URL_NEW_TAB (onNewIntent/onCreate), unsigned-extension developer toggle (AlertDialog, isAllowUnsigned/setAllowUnsigned, extensions.allow_unsigned, registry.set_allow_unsigned; off by default), icons/descriptions from XPI manifest.json, bump 0.4.3 / vc33 / izzy1029; resolve __MSG__ via _locales/messages.json and prefer raster icons over SVG (uBO red shield and description) |
| 0033–0034 | 0.4.4 browser polish | 2 пошаговых патча: Limes UA/version (ENGINE_NAME `Limes`, CMake project VERSION 0.4.4 → BROWSER_VERSION, Chrome/159.0.0.0 Mobile kept) and safe resume helper reconcile (inactive bindings released, only Process::spawn creates helpers → no orphan WebContent1 after long SAF), bump 0.4.4 / vc34 / izzy1030 |
| 0035 | 0.4.5 i18n extension prompts | `lb240`: русские промпты расширений — install/update/permission/notice через `ExtensionRegistry` и Rust `ui_localization.rs` (точные RU-строки, fallback на английский), `permission_text`, ExtensionsActivity/ExtensionsBridge, ru/en strings (13 файлов) |
| 0036 | 0.4.5 extension auto-update | `lb245`: проверка addons.mozilla.org (AMO API v5) при открытии экрана (throttled) и по кнопке «Check for updates»; «Update available» → скачивание Mozilla-signed XPI в штатный install/update prompt; статусы `can_review`/review с причиной и кнопкой «Check»; `ExtensionUpdates.kt` (4 файла) |
| 0037 | 0.4.5 share & toasts | `lb241`: Share отправляет title + URL, новый пункт «Copy page address», тост на пустой странице, уведомление о неудачной загрузке со снятием progress-card и фиксом утечки таймера, короткий тост ошибки загрузки страницы для активной вкладки (3 файла) |
| 0038 | 0.4.5 bookmarks import/export | `lb247`: Settings → «Bookmarks» и «Import and export…» в шторке закладок — список с удалением, Import/Export через SAF; форматы JSON v1 (lossless) и Netscape HTML, merge/replace с подтверждением и отчётом added/updated/skipped; `BookmarksActivity.kt`, `BookmarkTransfer.kt`, `BookmarksStore.kt` (8 файлов) |
| 0039 | 0.4.5 tab search & groups | `lb246`: поиск по подстроке title или URL (case-insensitive, private не попадают, lazy/restored вкладки ищутся без загрузки); секции Pinned → groups → Others, создание/переименование/удаление групп, перенос вкладки, pin, персист в SessionStore; `TabGroups.kt`, `TabSearch.kt`, `ic_pin.xml` (8 файлов) |
| 0040 | 0.4.5 force-dark | `lb243`: движковый force-dark до первой отрисовки, без перезапуска; глобальный тумблер в Settings (off by default) + per-site «Same as settings / Always dark / Always light»; фото не инвертируются, страницы со своей тёмной темой не трогаются; `ForceDarkBridge.cpp/.kt`, `EngineSettings.kt` (8 файлов) |
| 0041 | 0.4.5 extension action popup | `lb248`: кнопка расширения в нижней панели, когда enabled+loaded расширение имеет `browser_action`/`action` с popup; popup открывается оверлеем над страницей, закрывается Back или тапом по scrim, страница под ним остаётся живой; `ExtensionActions.kt`, native/JNI-проводка (11 файлов) |
| 0042 | 0.4.5 PWA & offline | `lb254`: парсер `WebAppManifest` в LibWebView; «Install app» для валидного manifest или честный «Add to home screen» (shortcut); standalone-окно без адресной строки (theme/icons/maskable, minimal-ui, scope, splash), helper-слоты WebContent8..15, офлайн-фолбэк «No connection to the site» с Retry/Open in Limes, переустановка shortcut; `PwaActivity.kt`, `PwaInstaller.kt`, `PwaModels.kt`, `OfflineSupport.kt`, `OfflineFallbackView.kt` (22 файла; без `Tests/LibWebView/*` и `PwaModelsTest.kt`) |
| 0043 | 0.4.5 tenlux-mediacodec 0.5.0-alpha.3 | `lb255`: in-tree Rust-ядро MediaCodec заменено крейтом `tenlux-mediacodec 0.5.0-alpha.3` за тонкими адаптерами; MediaServer, registry/blacklist/продюсеры и FFmpeg fallback на месте, набор кодеков тот же (H.264, H.265, VP9, AAC); 80 adapter-тестов и 211 MediaServer-тестов в составе crate; старые `audio_pcm.rs`, `ffi.rs`, `video_config.rs`, `video_pixels.rs` удалены (13 файлов) |
| 0044 | 0.4.5 release bump | CMake project VERSION 0.4.5 → BROWSER_VERSION → UA `Limes/0.4.5` (Chrome/159.0.0.0 Mobile сохранён); Android versionCode 35 / versionName 0.4.5, izzy versionCode 1031; User-Agent клиента обновлений расширений `Limes-Android-Extensions/0.4.5` (3 файла) |
| 0045 | 0.4.5 ML Kit translator | `lb244+lb258`: on-device перевод выделенного текста ru ↔ en (ML Kit, нужен GMS) — long-press → «Translate selection» или пункт меню, оверлей с переводом, сменой направления и копированием; Settings → «Languages»: язык интерфейса (System/English/Русский) и два языковых пакета со статусами, «Download the missing one» / «Download both (Wi‑Fi)» (по Wi‑Fi, по одному, стоп на первой ошибке), офлайн после загрузки; `TranslateActivity.kt`, `TranslateEngine.kt`, `TranslateOverlay.kt`, `TranslateText.kt`, `TranslateUi.kt` (11 файлов) |
| 0046 | 0.4.5 TenVault bridge | `B8b`: Settings → «Password source for websites»: Local storage (по умолчанию) или TenVault (off by default, нужен TenVault 0.1.15+); release-сертификат TenVault закреплён в `resolve()` (без Android-разрешения), origin policy показывает только логины своего сайта (чужие домены, похожие адреса и Android-app записи отфильтрованы); «Allow for 60 s» → заполнение подходящих логинов без авто-сабмита, lease отзывается после заполнения; read-only, сохранение из форм — по-прежнему в локальный vault; `TenVaultBridgeClient.kt`, `TenVaultBridgeProtocol.kt`, `TenVaultOriginPolicy.kt`, `PasswordBackend.kt`, `PasswordBackendPrefs.kt` (11 файлов) |

**Контрольные точки серии на базе `6ba5e96cb7fb`:**

* 0.4.4 — 34 патча: дерево `538b523ff4ba867fa8b48ae2ad7b658dd4d5bf5b` (совпадает с `fbfd512877f`; хэш
  HEAD после `git am` отличается, т.к. `git am` создаёт коммиты с текущей датой коммиттера, но
  `git diff` против `fbfd512877f` пуст);
* 0.4.5 — 46 патчей: production-дерево `b1a56b96a1ea0ffdbc6451d9cb43b1803968ad86` = ветка `8cfd22793b2`
  (полное дерево `32240767768c0dbfca3d4054cd7f56d7aea03190`) минус 8 тестовых путей из раздела «Тесты».

Прежние контрольные точки серии (в истории git): 0.4.0-preview (244 патча, дерево
`d415a8abd48ceb60cbbb904717ed0b77ffd61ef5`, коммит `77b79dbb4c0`); после 0.3.4 (239, `2e8fa183fb…`);
0.3.4 (235, `bb59d84564…`); 0.3.3+B1/B2 (215, `7b67fab698…`); 0.2.11 (`99629287a0…`) и далее.
