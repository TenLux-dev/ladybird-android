# SCROLLBAR-1B-GROOVE — финальный скроллбар «C · Минимал»: pill-thumb 12 px + канавка 2 px + блик 1 px, палитра от фона САЙТА

**Дата:** 28.12.2026, 04:06–04:36 VLAT · **Исполнитель:** webgpu-msaa-dev · **Устройство:** только Moto (Tecno не трогал; там owner-vc50). **Скрины/коллаж:** `release-058/SCROLLBAR-1B-GROOVE-*.png`.
**Код:** ветка `feat/scrollbar-1b-groove` в `/root/lb-scrollbar-1b` @ **`86f12bd536b`** (от `feat/scrollbar-1b-chevron` @`a9960e3102f`; меняется только `Services/Compositor/SkiaPainter.cpp`, classic-ветка `paint_scrollbar`).
**Сборка:** candidate-4 = candidate-3 + groove + фикс auto-palette: коммит `994ffc5bae3` (ветка `feat/058-candidate-4`, собрал q4-jit), APK **`release-058/Limes-058-candidate-4.apk`**, 95 635 163 Б, sha256 `87c5899d736914026f71097eab1f2cbdaf58b1e4e8ecf14d690822b4166410d6` (vc51 / 0.5.8-candidate, 04:28:46). Все скрины ниже сняты на нём.
**(Первая groove-сборка `5aefd4f4ca3` имела баг — палитра не применялась; см. §3. В финале исправлено; `5aefd4f4ca3` не использовать.)**

## 1. Что реализовано (финальный макет «C · Минимал, без шевронов, углубление вместо акцента»)
В `SkiaPainter::paint_scrollbar`, classic-режим (System/overlay-путь не тронут):
- **Убраны** рейл/трек-плашка и шевроны — только pill-thumb поверх тонкой канавки.
- **Канавка 2 px** по центру gutter (вертикальная линия, `inset 12 px` сверху и снизу) + **мягкий блик 1 px** справа от канавки (bevel); рисуются stroke'ами 2 px / 1 px с round-cap (суб-пиксельные → AA-сглаживание, «мягкий» блик).
- **Thumb — pill 12 px** (скругление = половина толщины), центрирован по gutter; длина — из геометрии (`thumb_rect`).
- **Палитра от фона САЙТА, не темы приложения:**
  - авто-режим (CSS `scrollbar-color: auto`): LibWeb уже выбирает `white_thumb` для тёмного фона под областью скроллбара и `black_thumb` для светлого (по contrast/relative luminance). В classic детектируем auto как `thumb pure white/black @ alpha 128 + outline @ alpha 64` (у auto: outline — противоположный цвет @64; track в classic приходит alpha 0 при expansion 0) и подменяем на палитру:
    - **тёмный сайт:** thumb **#7e8995**, канавка **#46515c**, блик **#a6b1bd**;
    - **светлый сайт:** thumb **#c3ccd4**, канавка **#8f9aa5**, блик **#e9edf1**.
  - явный CSS `scrollbar-color`: уважается — thumb = заданный thumb, канавка = заданный track (если alpha 0 → thumb@96), блик = существующий lightened outline (если alpha 0 → thumb@160).
  - для пёстрого фона — по той же яркости (LibWeb contrast-выбор white/black → палитра).
- **Клики стрелок** уже отключены в предыдущем коммите (`scrollbar_arrow_hit`→0, arrow-press блок удалён); **track-paging не тронут**. Fade/opacity умножается на все цвета.

## 2. Найденный баг и фикс (auto-palette)
Первая сборка (`5aefd4f4ca3`) на Moto дала старый вид: thumb (131,136,133) на тёмном (полупрозрачный белый) вместо #7e8995. Причина: `auto_colors` детектил auto по `alpha(track_src)==25`, но в classic `track_color` приходит с **alpha=0** (`expansion=0` → track alpha 0) → условие false → explicit-ветка → белый/чёрный @128. **Фикс `86f12bd536b`:** auto = pure white/black thumb @128 + outline @64 (без track); палитра opaque. Проверено — thumb стал ровно (126,137,149).

## 3. Проверка на Moto (кандидат-4, vc51): 2 сайта × 2 темы приложения
Темы приложения переключал системным night mode (тема приложения = «Как в системе»): `cmd uimode night yes` → app dark; `no` → app light. UI-хром реально меняется: status bar **(11,11,11)** vs **(247,247,248)**, нижняя панель **(19,19,19)** vs **(255,255,255)**. При этом **tenlux остаётся тёмным** (page (7,16,10) в обеих темах), **wiki — светлой** (page ~(224,236,226)/(245,255,250)).
**Результат (замер по скринам, `groove_analyze2.py`):**
| сайт | тема приложения | thumb (RGB) | канавка/блик (RGB в центре, AA) | band y | thumb-x |
|---|---|---|---|---|---|
| tenlux.tech (тёмный) | dark | **(126,137,149) = #7e8995** | (62,73,82) / (130,141,153) / (106,117,122) | 207–331 | 1062–1074 |
| tenlux.tech (тёмный) | light | **(126,137,149) = #7e8995** | то же | 205–329 | 1062–1074 |
| en.wikipedia (светлый) | dark | **(195,204,212) = #c3ccd4** | (157,167,176) / (199,206,213) / (241,242,244) | 311–569 | 1062–1074 |
| en.wikipedia (светлый) | light | **(195,204,212) = #c3ccd4** | то же | 303–552 | 1062–1074 |
- **Один и тот же сайт при обеих темах приложения → скроллбар пиксель-в-пиксель одинаков** (значения совпадают) → цвет от фона САЙТА, не темы ✔.
- **Цвета:** thumb — точное попадание в hex (11 сплошных px = 12 px pill с AA-краями). **Канавка/блик — суб-пиксельные AA-штрихи**: центр канавки чуть темнее номинала (тёмный: (62,73,82) vs #46515c (70,81,92); светлый: (157,167,176) vs #8f9aa5 (143,154,165)), блик смешан с канавкой/фоном (тёмный: (130,141,153)/(106,117,122) vs #a6b1bd (166,177,189); светлый: (199,206,213)/(241,242,244) vs #e9edf1 (233,237,241)) → на скрине это «мягкий» bevel; если нужен 1:1 hex — надо рисовать целыми прямоугольниками (сейчас мягко/AA).
- **Геометрия:** scrollbar rows y **125..2248** → канавка с inset 12 сверху/снизу (`gutter` top ~113, bottom ~2260); thumb-pill — 12 px (x 1062–1074: 11 сплошных + AA; без «рейла»/шевронов/плашки трека); tenlux thumb length 125 px, wiki 250–259 px (зависит от длины страницы).
- **Краши:** 0 FATAL/ANR в обоих логах, crash-файлы 0 Б; скролл работает (после свайпа страница прокручена, thumb сдвинут).
- **Скрины/коллаж:** `SCROLLBAR-1B-GROOVE-collage.png` (2×2 зум ×2.2: строки — сайт, столбцы — тема приложения, подписи+палитра), полные: `SCROLLBAR-1B-GROOVE-tenlux-app{dark,light}.png`, `SCROLLBAR-1B-GROOVE-wiki-app{dark,light}.png`; зум-кропы `SCROLLBAR-1B-GROOVE-{tenlux,wiki}-zoom.png`; сырьё `groove2-*.png`, `groove2-{dark,light}-logcat.txt`, `groove2-*-crash.txt`; скрипты `scrollbar_groove_patch.py`, `groove_analyze2.py`, `groove_collage.py`; `settings-groove.json` (Classic+alwaysShow для теста).

## 4. Как включить Classic + «Всегда показывать» на Tecno для показа владельцу
- **UI-путь (безопасно, применяется на лету):** меню браузера (⋮ справа внизу) → **Настройки** → **«Стиль скроллбара»** → **Classic**; **«Всегда показывать скроллбар»** → вкл. (Classic применяется через `ScrollbarBridge.applyClassic`, alwaysShow — через `ScrollbarBridge.apply`; сохраняется в Settings.json.)
- **Settings.json (если удобнее adb):** файл `/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/config/Ladybird/Settings.json` → `appearance.scrollbarStyle: true`, `appearance.alwaysShowScrollbars: true`; **сделать `cp`-бэкап и править только эти два поля** (не пушить чужой/мой settings-файл), затем `am force-stop tech.tenlux.ladybird` + запуск `https://tenlux.tech/limes/release-0.5.5/` (движок читает при старте). После `install -r` candidate-4 (vc51) настройки сохраняются.
- Classic-флаг не зависит от rv2off: `classic_scrollbars` → `ScrollbarShownByFrame.classic` → `presented_scrollbar_with_colors(..., classic)` в `replay.rs` (общий путь replay/quad-plan) → groove будет и на Tecno с G57-гейтом (rv2off default). `alwaysShowScrollbars=true` нужен, чтобы полоса была видна сразу (иначе автоскрытие ~1 с после скролла). На тёмном tenlux ожидаем thumb #7e8995 + канавка/блик; на светлой вики — #c3ccd4.

## 5. Не проверено / ограничения
- Явный CSS `scrollbar-color` на устройстве не проверялся (ветка в коде: thumb/track/blik — из CSS-цветов; fallback при нулевой альфе); пёстрый фон — по той же contrast-логике (не отдельный тест).
- Горизонтальный скроллбар (код симметричный) — на устройстве не проверен; AMOLED/Sailor-темы приложения не проверялись (по дизайну не влияют — палитра от сайта, что и подтверждено парой dark/light).
- Канавка/блик — AA-смешение (см. §3), не 1:1 hex; при желании — целочисленные rect'ы (правка 2–3 строки, пересборка ~2 мин).

## 6. Состояние Moto после теста (04:31–04:33)
APK **`Limes-058-candidate-4.apk`** (vc51 / 0.5.8-candidate, 04:29:04) — оставлен как актуальный тестовый (на 0.5.5 не откатывал); флаги — только `gpu-compositor-active.flag`; `Settings.json` исходный возвращён (`scrollbarStyle=false`, `alwaysShowScrollbars=false`, system); `cmd uimode night yes` (как было); timeout 60000, stayon 0, accel 1/user 0; unlocked; открыт tenlux release-0.5.5; 0 крашей. `lb-msaa` — у q4-jit (я его вернул на `feat/057-candidate` после своих действий). Tecno не трогал.
