# BAR-IDLE-AUTOHIDE-RESULT — автоскрытие адресной панели по бездействию (6 с), возврат тапом по странице / скроллом вверх; ввод/фокус/поиск не трогаем

**Дата:** 28.12.2026, 09:46–10:05 VLAT · идея владельца (mem.py #3478) · Ветка **`feat/058-bar-idle-autohide`** от `35bbe306fc3` (0.5.8 + W2b + DNS-auto-retry), **коммит `ce5a57e07b6`** (2 файла: `LadybirdActivity.kt` +116/−3, `WebView.kt` +5).
**APK:** `Limes-058-bar-autohide.apk` — 95 647 923 Б, sha256 `7aa8d480fa653f29ef3d853f553eab37ee332041cc9e108a1b3c38c2e5e748aa`, **vc55 / 0.5.8-candidate14** (p417, `build-bar-autohide.log`, 105 с incremental после тёплого кэша). *(Первая сборка `08f3469e…` — без фикса взвода таймера, в итог не идёт.)*

## Поведение
- **Скрытие по бездействию:** если панель видна и пользователь 6 с ничего не делает (и не скроллит) — панель уезжает вниз **тем же путём**, что и после скролла вниз (`setBottomBarHidden(true)`: анимация 180 мс, трей сворачивается, ручка скрывается). Лог: `LBChrome: BOTTOM-BAR: auto-hide idle (delay=6000ms)`.
- **Возврат:** тап по странице (`BOTTOM-BAR: reveal on page tap`) — тап **не потребляется**, клик страницы не подавляется (колбэк только уведомляет Activity; в WebView добавлен `onPageTapped`, вызывается после `touchEvent(2)`; также для тапа, останавливающего флинг); скролл вверх — как раньше (существующий аккумулятор 48 dp).
- **Когда НЕ прячем** (проверка в момент срабатывания + повтор через 6 с, если условие временное): фокус в адресной строке (`urlEditText.hasFocus()`), видимая клавиатура (WindowInsets IME), раскрытый трей/его палитра/драг/доводка, попапы (extension overlay, permission popup), fullscreen-режим, стартовая страница (`atStartPage` — поиск не трогаем), загрузка страницы (`isLoading`), фон/`isFinishing`/`isDestroyed`, панель уже скрыта/невидима/нулевой высоты. Блокирующие причины `tray/url-focus/ime/fullscreen/popup` не спамят лог; временные (`loading` и т.п.) — `BOTTOM-BAR: idle postponed reason=…`.
- **Сброс/перезапуск отсчёта:** любой скролл (`onPageScrolledBy` → `scheduleBottomBarIdleHide`), любое касание/клавиша в окне (`override onUserInteraction` → reschedule), `revealBottomBar`/`showBottomBar` (загрузка, смена вкладки, фокус адресной строки), конец загрузки (`onLoadingStateChanged(false)` → schedule после `hideSoftKeyboard`).
- **Отмена:** `onPause` → `cancelBottomBarIdleHide()`.
- Таймер: `bottomBarIdleHideDelayMs = 6000L`; `Runnable` на `binding.root`.

## Изменения (Kotlin-only)
- **`WebView.kt` (+5):** `var onPageTapped: () -> Unit`; вызов в ветке обычного тапа (после `viewImpl.touchEvent(2, …)`/`scheduleImeCheck()`) и в ветке тапа, останавливающего флинг (soonAfterScroll, после `scheduleImeCheck()`).
- **`LadybirdActivity.kt` (+116/−3):** поля таймера; `wv.onPageTapped` → `onPageTappedForBottomBar()`; `revealBottomBar()` теперь всегда перезапускает отсчёт (и без раннего return при видимой панели); `scheduleBottomBarIdleHide()` в `onPageScrolledBy`, `showBottomBar`, `onLoadingStateChanged(false)`; `onUserInteraction()` override; `onPause` → cancel; `bottomBarIdleBlockReason()`/`canAutoHideBottomBarByIdle()`/`maybeHideBottomBarByIdle()`/`onPageTappedForBottomBar()`/`isImeVisible()`.

## Проверка (Moto, candidate14, wiki; флаги только gpu-compositor-active; логи `bar-log0..8.txt`, скрины `bar-*.png`)
- **Автоскрытие после загрузки:** `10:02:36.807 BOTTOM-BAR: auto-hide idle (delay=6000ms)`; `bar-t1-idle.png` — `bottom220` mean **170** (страница, панель уехала; до этого в первой попытке без фикса было 36 — панель тёмная). ✔
- **Тап по странице возвращает:** `input tap 540 1200` → `10:02:56.756 BOTTOM-BAR: reveal on page tap`; `bar-t2-tap.png` `bottom220` **36.3** (панель видна). Через 6 с снова `auto-hide idle` (10:03:02.757) → `bar-t3-idle2.png` `bottom220` **170** (скрыта). ✔
- **Скролл:** после скрытия — свайпы вверх (скролл вниз) ×2 → панель скрыта (как раньше); свайп вниз (скролл вверх) → `bar-t4-scrollup.png` `bottom220` **36.3** — панель вернулась существующей scroll-логикой. ✔
- **Ввод/фокус:** тап по `urlEditText` (UI dump: `focused="true"`, bounds [308,2280][835,2380]) → ждём 8 с → **`auto-hide idle` НЕ сработал**; `bar-t6-urlfocus-8s.png` mean 150.5, `bottom600` **50.9** (клавиатура + панель видны). ✔
- **Back (клавиатура ушла):** 8 с → панель видна (`bar-t7-afterback-8s.png` `bottom600` 160.6), автоскрытия нет — фокус ещё в поле (блок). ✔
- **Тап по странице после ввода (фокус ушёл):** через 6 с `10:04:49.370 auto-hide idle` → `bar-t8-aftertap-8s.png` `bottom220` **173.8** (скрыта). ✔
- **Краши:** `FATAL EXCEPTION` = 0 во всех `bar-log0..8.txt`. ✔
- **Не перепроверял рантаймом:** стартовая страница/поиск (в коде guard `atStartPage`; открытие новой вкладки не гонял), EN-локаль, landscape, «тап по ссылке продолжает работать» (тап не потребляется; на вики тапы по контенту ссылок не открывали — поведение touchEvent(2) не менял, добавлен только колбэк), живой скролл-флинг с возвратом (скролл-путь не менялся, добавлен только вызов schedule).

## Известные ограничения / риски
- Пока `urlEditText` в фокусе (даже после закрытия клавиатуры кнопкой «Назад») панель не прячется — сознательно; после тапа по странице/загрузки фокус уходит и таймер снова работает.
- Скрытие по таймауту использует тот же `setBottomBarHidden(true)`, что и скролл-автоскрытие → все существующие последствия (сворачивание трея, скрытие ручки, возврат при скролле вверх/загрузке/смене вкладки) уже учтены; инсеты/резерв не меняются (WebView и так full-screen под панелью).
- Таймер перезапускается на `onUserInteraction` (каждое касание) — накладные расходы минимальны (removeCallbacks+postDelayed).

## Состояние
- **Moto:** candidate14 (0.5.8-candidate14); флаги только `gpu-compositor-active.flag`; stayon off/timeout 60000/accel=1/user=0; tenlux; unlocked; Settings.json удалён (system DNS). → передана q4-jit (свободна).
- **lb-msaa:** `feat/057-candidate` clean (`6a17a57d1ab`) — свободен.
- **Tecno:** candidate10 (не трогал в этом раунде), Минимал, clean.
- Ветка `feat/058-bar-idle-autohide` @`ce5a57e07b6` (не мержена; в ней же `35bbe306fc3` DNS + `3f1bde8c9e6` W2b).
