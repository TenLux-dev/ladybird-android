# Ladybird для Android 0.2.11

Хайп-пакет: тёмная тема для сайтов (Force Dark), Global Privacy Control (GPC) и автозапуск видео и звука — плюс скорость 2D из 0.2.10. Ядро остаётся на апстриме 2026.50.2. APK 224 МБ.

Что нового
- **Тёмная тема для сайтов (Force Dark).** Настройки → «Тёмная тема для сайтов»: движок перекрашивает светлые страницы в тёмные (картинки/видео не инвертируются). Проверено на example.com: по умолчанию страница светлая, после включения — тёмная. По умолчанию выключено.
- **Global Privacy Control (GPC).** Настройки → «Global Privacy Control (GPC)»: сайт видит `navigator.globalPrivacyControl = true` и получает заголовок `Sec-GPC`. По умолчанию выключено; проверено на локальной странице (false → true после включения и перезапуска).
- **Автозапуск видео и звука.** Настройки → «Автозапуск видео и звука»: по умолчанию звук заблокирован (`block-audio`), можно разрешить (`allow-audio-and-video`).
- **Как применяется:** все три настройки пишутся в `Settings.json` движка (`config/Ladybird/Settings.json`) и вступают в силу после перезапуска браузера — в настройках показывается подсказка.
- **Скорость 2D из 0.2.10 входит:** CSS-анимации с opacity 57–60 FPS вместо 22–24, CPU WebContent −33% на transform/opacity-only изменениях (подробности — в заметках 0.2.10).
- Проверено на Moto G60s (signed 0.2.11): Force Dark off→on (example.com светлый → тёмный), GPC off→on (`navigator.globalPrivacyControl` false → true), автозапуск (block-audio → allow-audio-and-video), CSS-анимации 59 FPS, rAF divs 20 FPS; крашей нет.

Известные ограничения
- Force Dark — движковый, а не ручная тема сайта: на цветных/градиентных страницах возможны странные цвета и тени; это опция, по умолчанию выключена — включайте на сайтах, которые вас слепят.
- GPC — это сигнал сайту («не продавайте/не делитесь данными»), а не гарантия: сайт может его игнорировать; заголовок и JS-свойство уходят/видны, проверено на локальной странице.
- Автозапуск: проверены запись политики и её применение после перезапуска; поведение конкретных видеоплееров (YouTube и т. п.) отдельно не тестировалось.
- Всё остальное как в 0.2.10: 2D canvas ~23 FPS, тяжёлые 3D медленнее Chrome (WebGL через ANGLE с readback), rAF-transform ~20 FPS; retained-raster и composited-слои не входили; GPU-canvas, GPU-WebGL zero-copy и полная песочница (isolatedProcess + Landlock) — в 0.3.
- Песочница: seccomp для WebContent по умолчанию + процессная изоляция сайтов (0.2.7/0.2.9), без Landlock/isolatedProcess.
- APK 224 МБ, arm64, Android 11+; DRM/Widevine нет; менеджера загрузок с паузой/докачкой пока нет.

Артефакты
- ladybird-0.2.11-standard-arm64.apk, 224 МБ, versionCode 23, sha256 ecf488a37ce0d0b34c20fc612f41e988250f780ffcfa9bc8750b335205410006
- ladybird-0.2.11-izzy-arm64.apk, 224 МБ, versionCode 1023, sha256 019ff227d3ed5a7b29a43424ab9dc320a6363c2246c8b68eb44b8ae3916b1808

Android 11+, arm64, подпись TenLux. Исходники: https://github.com/TenLux-dev/ladybird-android