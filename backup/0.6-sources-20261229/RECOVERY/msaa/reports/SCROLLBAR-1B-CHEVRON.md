# SCROLLBAR-1B-CHEVRON — кастомный скроллбар Limes 1b: шеврон вместо ▲/▼, слим-трек, клики стрелок off

**Дата:** 28.12.2026, 02:56–03:29 VLAT (timebox ~30 мин) · **Исполнитель:** webgpu-msaa-dev · **Устройство:** только Moto (Tecno не трогал, в 03:24 Moto возвращена на candidate-3).
**Ветка:** `feat/scrollbar-1b-chevron` в `/root/lb-scrollbar-1b` (от `feat/scrollbar-1b` @`6975d717cab`), коммит **`a9960e3102f`** (один коммит: визуал + отключение кликов + починка сборки базы).
**APK:** `release-057/Limes-057-vc53-scrollbar-chevron.apk` — **95 615 027 Б**, sha256 **`79b41027490135fc858389c91bad889975db82f6124643125744570d64dd7842`** (vc47/0.5.7; сборка 03:16:50–03:22:18, `build-vc53-scrollbar-chevron.log`, скрипт `release-056/ux-5b3/p396-build-vc53-scrollbar-chevron.sh`).
**Скрины владельцу:** `release-058/SCROLLBAR-1B-CHEVRON-collage.png` (dark+light, кроп ×3), `SCROLLBAR-1B-CHEVRON-dark.png` (tenlux release-0.5.5, Classic dark, полный), `SCROLLBAR-1B-CHEVRON-light.png` (light page, полный). Источники: `chevron-dark*.png`, `chevron-light-wiki*.png`, лог/краш — `chevron-dark-logcat.txt`, `chevron-light-wiki-logcat.txt`, `*-crash.txt`.

## Что сделано
1. **`SkiaPainter::paint_scrollbar` (classic-режим)** — отдельная ветка с ранним `return` (System/overlay-путь не тронут):
   - **Трек/рейл:** слим-«пилюля» (скругление = половина толщины), центрирована по thumb, толщина ≈ thumb+8 (≤22 px; на Moto ~22 при gutter ~21 и thumb 14), отступ 1 px от краёв gutter. Цвет: `thumb_color` с низкой альфой (`max(alpha(track_color), 34)`) — потому что в classic `track_color` приходит с alpha≈0 (expansion=0) и старый «фон трека» на устройстве был не виден; теперь рейл видимый и тематический.
   - **Thumb:** скруглённая «пилюля» (радиус = пол-ширины), клипается в рейл; заливка `thumb_color`, кант 1 px `thumb_outline_color` (как было, но вписан в рейл).
   - **Шевроны вместо ▲/▼:** геометрия 1-в-1 с `UI/Android/src/main/res/drawable/ic_tray_chevron.xml` — `M5,15 L12,8 L19,15` (14×7 в viewport 24), stroke 2.7 (19.3% ширины), `round` cap/join. Масштаб: ширина `clamp(0.45·span, 14, 20)` → на Moto **16×9 px, stroke ~3.1**; верхний — ⌃ вверх, нижний — ⌄ вниз (для горизонтального скроллбара — ‹ / ›). Цвет — `thumb_color` на 85% opacity: **белый на тёмной/AMOLED-странице, чёрный на светлой**, уважает CSS `scrollbar-color`. Позиция — по центру рейла, зона = min(gutter/3, span·0.9) от края.
2. **Клики стрелок отключены (декоративные):** `scrollbar_arrow_hit()` возвращает 0 (`ARROW_CLICKS_ENABLED=false`); из `keys_and_pointer.rs` удалён блок arrow-press (шаг/автоповтор). Нажатие в зону шеврона теперь — обычный track-press (paging/drag). `scrollbar_arrow_press`/`hit_test_scrollbar_arrow`/`scrollbar_arrow_rects_for` оставлены с `#[allow(dead_code)]`.
3. **Починка сборки базы (без этого ветка не собиралась — в ней были и Rust-, и C++-ошибки):** `ScrollbarBridge.cpp` — добавлен forward-прототип `nativeApplyClassic` (было `-Werror,-Wmissing-prototypes`); `scrollbar_controller.rs` — `IntRect::height()/width()` → поля `.height/.width`, `near.intersects(far)` → `!near.intersected(far).is_empty()`; `SkiaPainter.cpp` — `SkPath::moveTo/lineTo` → `SkPathBuilder` (+ `detach()`); `#[allow(dead_code)]` для ставших неиспользуемыми arrow-хелперов.

## Проверка на Moto (Classic)
Настройки: `files/config/Ladybird/Settings.json` — `appearance.scrollbarStyle=true`, `alwaysShowScrollbars=true` (чтобы полоса не гасла для скрина), тема dark / light; установка APK, force-stop, fresh launch tenlux release-0.5.5, свайпы, скриншоты (`chevron-dark.png`, `chevron-dark2.png` — после 1-го и 2-го свайпа, страница скроллится), затем light-страница.
- **Dark (tenlux release-0.5.5):** рейл — тёмно-серый скруглённый, thumb — светло-серый pill, верхний шеврон — белый ⌃ (bbox x1061–1076 × y120–129 = 16×9), выровнен с thumb (thumb x~1061–1074, центр 1067.5). Нижний ⌄ — у нижнего края (y~2313–2346). Пустой рейл уходит под thumb.
- **Light:** tenlux при `websiteColorScheme=light` остался тёмным (сайт/движок не переключил страницу) → light-вариант снят на светлой странице **en.wikipedia Main Page**: рейл светло-серый, thumb тёмно-серый, шеврон **чёрный** ⌃ — тема соблюдена.
- **0 крашей/FATAL/ANR** в обоих прогонах (crash-файлы 0 Б); скролл работает.
- **AMOLED-скрин не успел:** UI-тема AMOLED хранится в SharedPreferences `theme` (`ThemeHelper`), снаружи недоступна (APK не debuggable, run-as нельзя), а переключать её через UI-шит Settings — не осталось времени; для страницы AMOLED-вид = тёмный скрин (белый шеврон на почти чёрном фоне).

## Что не проверено / дальше
- Светлая тема именно tenlux (сайт остался тёмным при websiteColorScheme=light; возможно нужен force-dark/тема приложения или сайт всегда dark) — light-скрин на вики.
- Горизонтальный скроллбар (код симметричный: ‹/›) — на устройстве не проверен; fade/opacity-анимация (на скрине alwaysShowScrollbars=true → opacity=1) — не снимал; нажатие в зону шеврона (должно работать как track-press) — не проверял отдельно; hover-курсор — не применимо на Moto.
- Владелец прислал мокапы C·Минимал с акцентом — этот вариант показываем как код-вариант с шевроном; акцентный цвет можно добавить, когда будет ясен канон (сейчас цвет = thumb_color темы).

## Состояние Moto после теста (03:24:22)
Возвращена **`Limes-058-candidate-3.apk`** (vc50 / 0.5.8-candidate, sha `dc2c83fc…`), флаги чистые (только `gpu-compositor-active.flag`), `settings-chevron-orig.json` (исходный Settings.json: scrollbarStyle=false, alwaysShowScrollbars=false, interfaceTheme/websiteColorScheme=system) возвращён, unlocked (ya.ru), stayon off, timeout 60000, accel 1/user 0. `lb-msaa` возвращён на `feat/057-candidate` clean. Tecno не трогал.
**Артефакты:** `scrollbar_chevron_patch.py` (патч к базе), `settings-chevron-{orig,dark,light}.json`, `SCROLLBAR-1B-CHEVRON-*.png`, `chevron-*`, `release-057/build-vc53-scrollbar-chevron.log`; ветка `feat/scrollbar-1b-chevron` @`a9960e3102f` (не push).
