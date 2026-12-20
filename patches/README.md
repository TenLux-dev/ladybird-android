# Серия патчей Limes 0.4.4

Порт распространяется как серия `git am`-патчей поверх конкретного коммита апстрима Ladybird.

## База

**`6ba5e96cb7fb`**, release/2026.51 (18 декабря 2026).

```bash
git clone https://github.com/LadybirdBrowser/ladybird.git
cd ladybird
git checkout 6ba5e96cb7fb
git am /path/to/ladybird-android/patches/*.patch
```

## Серия 0.4.4

Проверено: серия из **34 патчей** применяется на `6ba5e96cb7fb` без конфликтов (`git am --keep-cr`, 34/34).
Дерево после `git am` совпадает с деревом Limes 0.4.4 (`main` = `fbfd512877f`, полный хэш
`fbfd512877f1be62f3981639856bf2daae8412fc`, дерево `538b523ff4ba867fa8b48ae2ad7b658dd4d5bf5b`).

**Как устроена серия.** Серия 0.3.5 (244 патча) была построена на предыдущей базе `d43b0f6e43`
(release/2026.50.2). В 0.4.0 апстрим переехал на release/2026.51 (~2572 коммитов), поэтому старые
пошаговые патчи поверх новой базы не применяются. Публичная серия пересобрана заново: изменения
итогового дерева 0.4.0 относительно `6ba5e96cb7fb` (548 файлов, +65 807/−519 строк) разбиты на 9
логических групп (squash по областям) — это патчи 0001–0009; затем 0010–0026 — пошаговые коммиты
Limes 0.4.1 (TLS, рендер, ввод, VK, аудио, planning, Yandex Market и release-коммит), 0027–0030 —
WebExtensions на Android (пилот, Phase 1, 16 слотов WebContent + pending cleanup + bump 0.4.2/vc32/izzy1028,
маршрутизация prompt'ов), а 0031–0032 — полировка расширений 0.4.3 (AMO-карточка, dev-тумблер
неподписанных, иконки/описания из manifest, __MSG__/raster, bump 0.4.3/vc33/izzy1029), а 0033–0034 — полировка браузера 0.4.4
(UA Limes/0.4.4 + ENGINE_NAME Limes, безопасный resume-reconcile helper'ов без орфана WebContent1, CMake VERSION 0.4.4,
bump 0.4.4/vc34/izzy1030). Вместе они дают дерево 0.4.4 байт-в-байт. Старая история коммитов и 244-патчевая серия сохранены в истории git (коммит `64cbe9f`).
Полная пошаговая история порта по-прежнему доступна в ветке `renderer-v2` (закрытый репозиторий
разработки); публичная серия — канонический источник для сборки.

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

Прежние контрольные точки серии (в истории git): 0.4.0-preview (244 патча, дерево
`d415a8abd48ceb60cbbb904717ed0b77ffd61ef5`, коммит `77b79dbb4c0`); после 0.3.4 (239, `2e8fa183fb…`);
0.3.4 (235, `bb59d84564…`); 0.3.3+B1/B2 (215, `7b67fab698…`); 0.2.11 (`99629287a0…`) и далее.
