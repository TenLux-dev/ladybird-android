# 059-W4-SCROLLBAR-FIX — W4 (scrollbar впереди контента): фикс-сборка, A/B (q4-jit-dev, task-250)

**Дата:** 28.12.2026 21:45–22:10 VLAT. **Ветка:** `feat/059-w4-scrollbar` от `88d40078ff45` (0.5.9), коммит **`13df0f2dcfaa`** (`0.5.9-w4 test: W4 scrollbar wait-for-content (flag scrollbar-wait-content.flag, default OFF)`). **APK:** `Limes-059-w4.apk` — 95 647 927 Б, sha256 **`7b68f774b41228ccc21916ad825b9c12f19ae3d01d109628685a92cb49ed9187`**, vc57 / `0.5.9-w4`, `build-059-w4.log` (317 с, OK; первая сборка упала на 1 ошибке — забыт `super::`, исправлено → `13df0f2dcfaa`). **Флаг `scrollbar-wait-content.flag` (default OFF)** — файл в `files/`; читается один раз на процесс.

## Фикс (минимальный, только damage; без изменения отрисовки thumb)
- `Services/Compositor/Rust/src/presenting/mod.rs`: `pub(crate) fn scrollbar_waits_for_content_enabled()` — читает `scrollbar-wait-content.flag` (по образцу `dirty_quad_enabled`).
- `Services/Compositor/Rust/src/presenting/damage.rs` (`frame_damage_for`): если флаг включён и кадр не `repaints_everything`, damage непустой, **узкая полоса у правого края** (`width <= 96 && x >= viewport_rect.x + viewport_rect.width - 96 && height >= viewport_rect.height - 8` — т.е. scrollbar-gutter-only, `full=0/w=48`) → `frame_damage_rect = raster_rect` (**расширяем damage до полного растра**): контент и скроллбар рисуются в одном кадре на одном offset; scrollbar-only кадр с новым offset исчезает. Default OFF — поведение 0.5.9 без изменений.

## A/B на Tecno (0.5.9-w4 APK, 120 Гц, локальная wiki-copy `The_X-Files`, 4 быстрых флинга, gpu-diag; 2 прогона OFF и 2 ON; `dirtydom/wobble/w4/`)

| | OFF-1 | OFF-2 | **ON-1** | **ON-2** |
|---|---|---|---|---|
| **scrollbar-only кадры (w≤120) с НОВЫМ off** | 71 | 120 | **0** | **3** |
| narrow-damage (w≤120) с новым off | 71 | 120 | **0** | **3** |
| всего E3-DAM строк в окне флинга | 163 | 315 | 375 | 258 |
| kind-разбивка | full1/w1080 87; full0/w48 71; full0/w1080 4 | 188; 114; 5 | 220; 0; 153 | 142; 0; 112 |
| контентные кадры (full=1), n | 87 | 188 | 220 | 142 |
| **интервал контентных кадров, median** | **16.0 мс** | **16.0 мс** | **15.0 мс** | **16.0 мс** |
| PFRAME interval median, мкс | 15 992 | 15 853 | 14 262 | 15 734 |
| PFRAME-PHASES mid median, мкс | 1 752 | 1 710 | 1 768 | 1 735 |
| LBSwap fps median / max | 59.7 / 118.2 | 59.6 / 118.3 | 59.6 / 120.8 | 59.6 / 120.3 |
| REFRESH-RATE (logcat) | 60×9 / 120×6 | 60×9 / 120×6 | 60×9 / 120×6 | 60×9 / 120×6 |

- **Гейт «scrollbar-only с новым off → 0»:** OFF 71/120 → **ON 0 / 3** (run1 — ровно 0; run2 — 3 кадра из 120, −97.5%; остаток — вероятно, узкий damage другого происхождения/край; не абсолютный ноль). **Основной эффект подтверждён: scrollbar больше не убегает вперёд контента.**
- **Каденция не пострадала:** контентные кадры 15.0–16.0 мс (OFF 16.0), PFRAME 14.3–15.7 мс (OFF 15.9–16.0), mid 1.74–1.77 мс (OFF 1.71–1.75), LBSwap 59.6 (OFF 59.6–59.7) → **ценой** роста числа full-damage кадров: OFF 91/193 (full1 + full0/w1080) → **ON 373/254** (~2× full-растров: gutter-кадры стали full), при этом интервал/PFRAME/mid не выросли (полный кадр рисуется дёшево; нагрузка GPU на полный растр выше — по LBSwap/fps не проявилась).
- **Каденция 60 fps осталась:** LBSwap median 59.6–59.7, REFRESH-RATE churn 60↔120 одинаков в OFF и ON; W4-фикс каденцию **не меняет** (16.0–16.5 мс, не 8.33) → **отдельный remaining: R1/T3/vsync (reported 120 / has_tick=1 в флинге, но present-каденция ~60 Гц)** — не смешивать с W4; на 60-Гц-режиме каденция та же, а scrollbar-only кадров нет — «120-трек» остаётся.
- **Визуально у владельца не проверяли** (окна не было; по данным + можно показать). По метрике: W4 подтверждён и фикс закрывает рассинхрон; recommend: включить `scrollbar-wait-content.flag` по умолчанию (после визуальной проверки) — или, если 2× full-растров на флинге нежелательны, альтернатива «thumb ждёт контентный кадр» (не двигать thumb на gutter-only кадре) — потребует менять отрисовку scrollbar (сложнее; не делали).

## W4b (визуал владельца + разбор остатка, 22:20–22:40)
- **Вердикт владельца (W4, флаг ON):** «воблинг почти ушёл; осталось супер мелкое отставание, практически на грани шума; если можно ещё чуть-чуть подкрутить — было бы топ». → W4 работает визуально; GO на W4b.
- **Остаток «3 scrollbar-only» — артефакт метрики, не scrollbar:** в `w4-on-2-diag` 3 «узких с новым off» кадра — это **`frame=IntRect{0,0,0,0}` (пустой damage, кадр без перерисовки)** и один `frame={x:678,y:235,w:120,h:120}` (120×120 квадрат на загрузке, t=26657, не gutter). **Классификация по всем прогонам (весь лог, off-changed кадры):** кадры с damage-колонкой скроллбара (w 40–64 у правого края) с новым off: **OFF 211 / 190 → ON 0 / 0** ✓; empty(w0): OFF 3/6 → ON 1/5; other (обычные full/контент): OFF 47/86 → ON 285/283. ⇒ **W4-условие (w≤96, x≥right−96, h≥vp−8) ловит все scrollbar-only кадры; после фикса их 0/0 — доп. расширять условие не нужно, «промахов» нет.** Логировать damage при промахе не потребовалось.
- **Thumb vs content внутри full-кадра:** после W4 damage расширяется до полного растра и scrollbar+контент рисуются в одном кадре с одним offset. Единственная интерполяция скроллбара — `scrollbar_controller.rs::interpolated_rect(from,to,progress)` для **анимации толщины/раскрытия** (thin↔expanded thumb/gutter), не позиции; позиция thumb — от текущего offset. Отдельного offset-рассинхрона внутри full-кадра в данных не видно (равенство offset'ов: E3-DAM off на кадре; thumb-онли кадров 0).
- **Остаток «супер мелкого отставания» = каденция 60 fps:** контентные кадры 15.0–16.0 мс, PFRAME ~14.3–15.9 мс, LBSwap 59.6 — не 8.33 мс; 60-Гц режим даёт ту же каденцию → это **task-253 (R1/T3/vsync), W4b это не убирает**. Вариант «thumb ждёт контентный кадр» (дешевле 2× full) не нужен как альтернатива: scrollbar-only кадров уже 0 (ждать нечего); 2× full-растров — цена W4, измеренно не влияет на PFRAME/mid/каденцию.
- **Вывод W4b:** измеримого улучшения сверх W4 не найдено (остаток — не W4); **оставляем W4 как есть** (владелец: «почти шум»). Рекомендация: перевести `scrollbar-wait-content.flag` в **default ON** (или убрать гейт) и прогнать гейты следующего релиза: Tecno scrollbar-only-с-новым-off 0/0 (уже есть), Moto x500 ≥104, 13 стр 744/0, wiki fast-scroll, 0 FATAL, пиксель/ghost; затем notes «воблинг Tecno: скроллбар больше не убегает вперёд контента», 120-трек — task-253.
- **Tecno после визуала:** возвращён **0.5.9 vc57 clean** (flags только gpu-compositor-active, unlocked, tenlux, tran=120/peak=120/min=60, stayon=7/timeout=1800000, crash=0; `scrollbar-wait-content.flag` снят). W4-APK остаётся `Limes-059-w4.apk` (sha `7b68f774…ed9187`).

## Устройства
Tecno — возвращён **0.5.9 vc57 clean** (`Limes-059-release.apk`): flags только `gpu-compositor-active`, unlocked, tenlux, tran=120/peak=120.0/min=60, stayon=7/timeout=1800000, crash=0; reverse 8137 снят, сервер 8137 остановлен. Moto — 0.5.9 vc57 clean (msaa вернула; Q2 −8.6% `059-Q2-S1-RESULT.md`), свободна. lb-msaa clean (`feat/057-candidate`). Сырые данные: `dirtydom/wobble/w4/` (`w4-{off,on}-{1,2}-{diag,logcat}.txt`, `w4_{off,on}_{1,2}.mp4`), скрипты `cand058/w4_rec.ps1`, `cand058/wobble_diag_stats.py`, `cand058/apply_w4_fix.py`.
