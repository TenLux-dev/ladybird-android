# Серия патчей Limes 0.4.1

Порт распространяется как серия `git am`-патчей поверх конкретного коммита апстрима Ladybird.

## База

**`6ba5e96cb7fb`**, release/2026.51 (18 декабря 2026).

```bash
git clone https://github.com/LadybirdBrowser/ladybird.git
cd ladybird
git checkout 6ba5e96cb7fb
git am /path/to/ladybird-android/patches/*.patch
```

## Серия 0.4.1

Проверено: серия из **26 патчей** применяется на `6ba5e96cb7fb` без конфликтов (`git am --keep-cr`, 26/26).
Дерево после `git am` совпадает с деревом Limes 0.4.1 (`main` = `5d9e68eda92`, полный хэш
`5d9e68eda922419c9b714b25c84b3e72e2c37782`, дерево `8da2e2fac88b2414691bf4abcf6d8cdc1a51d8f7`).

**Как устроена серия.** Серия 0.3.5 (244 патча) была построена на предыдущей базе `d43b0f6e43`
(release/2026.50.2). В 0.4.0 апстрим переехал на release/2026.51 (~2572 коммитов), поэтому старые
пошаговые патчи поверх новой базы не применяются. Публичная серия пересобрана заново: изменения
итогового дерева 0.4.0 относительно `6ba5e96cb7fb` (548 файлов, +65 807/−519 строк) разбиты на 9
логических групп (squash по областям) — это патчи 0001–0009; затем 0010–0026 — пошаговые коммиты
Limes 0.4.1 (TLS, рендер, ввод, VK, аудио, planning, Yandex Market и release-коммит). Вместе они дают
дерево 0.4.1 байт-в-байт. Старая история коммитов и 244-патчевая серия сохранены в истории git (коммит `64cbe9f`).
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

Прежние контрольные точки серии (в истории git): 0.4.0-preview (244 патча, дерево
`d415a8abd48ceb60cbbb904717ed0b77ffd61ef5`, коммит `77b79dbb4c0`); после 0.3.4 (239, `2e8fa183fb…`);
0.3.4 (235, `bb59d84564…`); 0.3.3+B1/B2 (215, `7b67fab698…`); 0.2.11 (`99629287a0…`) и далее.
