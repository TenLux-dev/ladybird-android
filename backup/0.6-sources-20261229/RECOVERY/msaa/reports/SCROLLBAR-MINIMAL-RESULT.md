# SCROLLBAR-MINIMAL-RESULT — третий стиль «Минимал»: канавка 2 px + блик 1 px ВНУТРИ pill-thumb, без длинной линии; Classic не тронут

**Дата:** 28.12.2026, 08:42–09:06 VLAT · Ветка **`feat/058-scrollbar-minimal`** (worktree `/root/lb-sb`), от release-кода `1c33ffd58a7` (0.5.8). **Коммит `49005c8fa69`** (21 файл, +178/−8).
**APK (тест):** `release-058/Limes-058-scrollbar-minimal.apk` — 95 638 099 Б, sha256 `f4cec3bf0d2f28e250f635f8cca47b0f51a2fae643b8baaea4bf3b53cc16d1e2`, **vc55 / versionName 0.5.8-candidate9** (сборка p414, `build-scrollbar-minimal.log`, 595 с). **Финальный 0.5.8 не пересобирался** (на паузе) — при выпуске: код `49005c8fa69` с versionName 0.5.8 (vc55).

## Что изменено
**SkiaPainter::paint_scrollbar** (classic-ветка, `scrollbar.minimal`):
- **Classic** — как раньше (длинная канавка 2 px + блик 1 px по центру gutter, inset 12 от верха/низа gutter → видна над/под pill; pill 12 px).
- **Минимал** — pill-thumb 12 px рисуется первым, затем **канавка 2 px (round-cap, stroke 2) + блик 1 px (cx+1.5, stroke 1) ВНУТРИ pill по центру**, inset 12 px от концов pill; **длинной линии по gutter нет**. Палитра — та же, от фона сайта (auto): тёмный #7e8995 / #46515c / #a6b1bd; светлый #c3ccd4 / #8f9aa5 / #e9edf1; явный CSS `scrollbar-color` уважается (thumb/track/outline; fallback thumb@96/160); fade/opacity множится на все цвета. Горизонтальный вариант — симметрично.

**Настройка «Стиль скроллбара»** — теперь цикл **Системный → Классический → Минимал → Системный** (тап по строке; подзаголовок показывает текущий стиль; тост):
- `SettingsActivity.kt`: `toggleScrollbarStyle()` → `(scrollbarStyle + 1) % 3`; подзаголовок по `EngineSettings.scrollbarStyle()`; строки: RU «Минимал (канавка и блик внутри ползунка)» / «Скроллбар: минимал», EN «Minimal (groove and highlight inside the thumb)» / «Scrollbar: minimal».
- `EngineSettings.kt`: `scrollbarStyle(context)` (0/1/2), `isMinimalScrollbarsEnabled`, `applyScrollbarStyle(context, style)` (live через ScrollbarBridge + persist; при незапущенном движке — пишет JSON); ключи Settings.json: `appearance.scrollbarStyle` (classic, как раньше) + `appearance.scrollbarStyleMinimal` (новый bool).
- `ScrollbarBridge.kt/.cpp`: `applyMinimal`/`nativeApplyMinimal` → `appearance.minimal_scrollbars` (и `classic_scrollbars=true` при minimal).
**Проброс в движок/композитор (новый capability, по образцу classic):**
- `LibWebView/Settings.h/.cpp`: `AppearanceSettings.minimal_scrollbars` (ключ `scrollbarStyleMinimal`; persist/load; при minimal=true → classic=true).
- `LibWebView/Application.h/.cpp`: `platform_minimal_scrollbars()`, `platform_classic_scrollbars_changed()` шлёт и `async_set_minimal_scrollbars(...)`.
- IPC: `CompositorPresentationServer.ipc` — `[RustReceiver] set_minimal_scrollbars(bool minimal_scrollbars) =|` (кодоген → `SetMinimalScrollbars`, `async_set_minimal_scrollbars`).
- Rust: `core/messages.rs` (импорт+handler), `core/mod.rs` (`set_minimal_scrollbars` → `PresentationCapabilities.minimal_scrollbars`), `core/presenting.rs` (поле+агрегация), `ffi.rs` (default), `context_state/mod.rs` (`ScrollCapabilities` + state field/default), `context_state/frames_and_viewport.rs` (forward в `ScrollbarController`), `scrollbar_controller.rs` (поле+setter; `ScrollbarShownByFrame.minimal`), `LibCompositing/.../display_list/replay.rs` (`ScrollbarShownByFrame.minimal`, `presented_scrollbar_with_colors(..., minimal)`, вызов), `host/replay.rs` (`PresentedScrollbar.minimal` + default).

## Проверка (Moto + Tecno; пиксельно; `minimal_sb_analyze.py`; коллаж `SCROLLBAR-MINIMAL-collage.png`)
Настройки включались через Settings.json (Moto) и через UI-цикл (Tecno); alwaysShowScrollbars=true для скриншотов.

| устройство / сайт | pill (x, ширина) | thumb | канавка (2 px) | блик (1 px) | линия вне thumb |
|---|---|---|---|---|---|
| **Moto**, wiki (светлый) `min2-wiki-light.png` | x 1063–1074 (12) | (195,204,212)=#c3ccd4 | (143,154,165)=#8f9aa5 | (233,237,241)=#e9edf1 | **0 строк** |
| **Moto**, tenlux.tech (тёмный) `min2-tenlux-dark.png` | x 1063–1074 (12) | (126,137,149)=#7e8995 | (70,81,92)=#46515c | (166,177,189)=#a6b1bd | **0 строк** |
| **Tecno**, wiki (светлый) `tecno-min-wiki.png` | x 1060–1072 (13 с AA) | (195,204,212) | (143,154,165) (AA 169,179,188) | (214,220,227) AA от #e9edf1 | 0 (только AA-край pill y=114) |
| **Tecno**, tenlux.tech (тёмный) `tecno-min-tenlux.png` | x 1060–1072 | (126,137,149) | (70,81,92) (AA 98,109,121) | (146,157,169) AA от #a6b1bd | **0 строк** |

- **Inset работает:** у Moto wiki/tenlux строки y=124/123 и y=375/380 — только цвет thumb (канавка/блик начинаются ~y=134 и кончаются ~y=369; pill 120..383 → inset 12 ✓).
- **Classic-контроль** (Moto, `scrollbarStyleMinimal=false`, `classic-control-wiki.png`): как раньше — длинная линия вне thumb: LINE-строки y 780..2248 (канавка (143,154,165)+блик (233,237,241)), pill y 120..779 → **Classic не сломан**.
- **Настройка/UI-цикл (Moto, через Настройки → «Стиль скроллбара», тапы):** Классический → тап → подзаголовок «Минимал (канавка и блик внутри ползунка)», Settings.json `scrollbarStyle:true, scrollbarStyleMinimal:true` (движок сам persist'ит) → **live применилось без перезапуска** (`ui-min-wiki.png`: line rows 0, канавка в thumb есть) → тап → «Системный (тонкий, автоскрытие)», JSON `false/false` → тап → «Классический…», JSON `true/false`. ✓ Цикл из 3 состояний и сохранение работают.
- **Tecno (UI, RU):** Классический → тап → «Минимал (канавка и блик внутри ползунка)»; «Всегда показывать скроллбар» → «Всегда виден»; пиксели выше ✓; затем вернул как было: «Классический…» + «Автоскрытие через 1 с».
- **Краши:** `FATAL EXCEPTION` = 0 (Moto `min-logcat.txt`, Tecno `tecno-min-logcat.txt`).

## Состояние
- **Moto:** `Limes-058-scrollbar-minimal.apk` vc55 / 0.5.8-candidate9; тестовый Settings.json удалён (исходное состояние, System), флаги — только `gpu-compositor-active.flag`, unlocked, stayon off, timeout 60000, accel=1/user=0, tenlux.tech.
- **Tecno:** `Limes-058-scrollbar-minimal.apk` vc55 / 0.5.8-candidate9; настройки возвращены (Classic + автоскрытие — как было до теста), флаги — только `gpu-compositor-active.flag`, unlocked, wiki, accel=1/user=0; stayon=7/timeout=1800000 не трогал.
- `lb-msaa` — `feat/057-candidate` clean; ветка `feat/058-scrollbar-minimal` @`49005c8fa69` (не мержена). Worktree `/root/lb-sb`.
- Скрины/зумы: `min2-wiki-light*.png`, `min2-tenlux-dark*.png`, `tecno-min-*.png`, `classic-control-wiki*.png`, `ui-min-wiki*.png`, `SCROLLBAR-MINIMAL-collage.png`; анализ — `minimal_sb_analyze.py`.
- **0.5.8 (когда соберём):** код = `49005c8fa69` (0.5.7 + landscape-fix + scrollbar-«Минимал»), versionName 0.5.8 / vc55; пересборка p414-скриптом с versionName 0.5.8 (или q4-jit).
