# 6B-W2-W3-NOTES — W2 (dpr/единица дельты флинга) и W3 (snap) по коду release 0.5.8 (`/root/lb-sb` = `1c33ffd58a7`), 0-code

**Дата:** 28.12.2026 · только чтение кода; устройства не трогал.

## W2 (dpr/единица дельты) — что реально в коде

1. **Android-флинг и drag синтезируются в Kotlin (`WebView.kt`), а не в движке:**
   - `startFling(velocityX, velocityY)` (WebView.kt:1210–1258): Choreographer FrameCallback; `dx = flingVelocityX * dtSeconds` (device px), `dy = …`; отправка: `viewImpl.wheelEvent(centerX, centerY, -dx / cssPixelDensity, -dy / cssPixelDensity, 1)`; `decay = pow(0.975, dtSeconds * displayRefreshRate)`; при `hypot(v) < 25f` → `wheelEvent(…, 0, 0, 3)` (Ended).
   - Touch-drag (WebView.kt:1529): `viewImpl.wheelEvent(event.x, event.y, -dx / cssPixelDensity, -dy / cssPixelDensity, 1)`.
   - `cssPixelDensity = resources.displayMetrics.density` (WebView.kt:1034).
   - JNI `wheel_event` (WebViewImplementationNative.cpp:1272–1301): `wheel_delta_x/y = delta` (комментарий: «Дельта — в CSS-пикселях и может быть дробной»), **`wheel_delta_precision = Precise`**, gesture_phase 1→Ongoing, 2→Momentum, 3→Ended.
2. **Движок:** `wheel_delta_in_css_pixels(event)` = `event.wheel_delta_x/y` как есть (context_state/wheel.rs:11–16), затем `.scaled(async_scroll_tree.device_pixels_per_css_pixel())` (wheel.rs:136, 202, 448, 512, 761, 920; scrolling.rs:656, 722, 913) → offset в device px.
3. **`wheel_tick_120ths_*` для скролла НЕ используется:** единственные чтения — валидация (`core/messages.rs:182–183`), коалесценция в WebContent (`ConnectionFromClient.cpp:1189–1190`), обнуление в gesture_end, и запись в `event_of_active_fling`. В wheel-пути дистанция считается только из `wheel_delta_x/y`.
   ⇒ **«×3 Precise» из 6B (input_event.rs:39–46) в пути скролла не участвует** — множителя ×3 нет (он только в `wheel_tick_120ths`-полях, которые движок для дистанции не читает). W2-часть «×3 × dpr» — **неверна**.
4. **Реальный W2-остаток — два места:**
   - **(W2a) dpr дерева:** `device_pixels_per_css_pixel()` должен совпадать с `cssPixelDensity` (density): drag/fling дельты уже в CSS px (device/density), движок умножает на dpr дерева. Если dpr дерева устарел (1.0 до первого viewport/dpr-update, или не обновился после чего-то) → недокрут/перекрут на каждом шаге; ошибка копится к низу длинной страницы. A/B: лог `device_pixels_per_css_pixel()` vs `cssPixelDensity` на кадрах флинга; проверить, когда dpr обновляется (`ViewportSizeUpdated`/`device_pixel_ratio`).
   - **(W2b) `decay` зависит от `displayRefreshRate` (Kotlin):** `pow(0.975, dt*displayRefreshRate)` — константа затухания **на секунду** = 0.975^displayRefreshRate. Если `displayRefreshRate` не равен фактическому (R1: на Tecno `LBSwap REFRESH-RATE` скачет 60↔120; при фактическом 60 и записанном 120 → на кадр 0.975^2 → флинг затухает вдвое быстрее по времени → короче; наоборот — длиннее). На Moto refresh постоянно 120 (`t3`-прогон) → там decay корректен. ⇒ **W2b сцеплен с R1 (Tecno)** — это может быть частью «вобблинга/недокрута» на Tecno.
5. **Двойного флинга нет:** движок стартует свой fling только если `presentation_synthesizes_scroll_momentum` (core/input.rs:153–157; на Android capability false — momentum шлёт Kotlin) → `start_scroll_fling_if_flicked` не срабатывает; `is_touchpad_step` (Precise && Ongoing) только копит velocity tracker (не запускает fling без capability).
6. **Как проверить (нужна сборка/diag или существующие логи):** в diag нет сырых wheel-делт; для T2 нужен лог: `event.wheel_delta_y` (CSS px), `device_pixels_per_css_pixel`, `applied delta` (px) на кадрах drag/fling; + A/B dpr (напр. временно `device_pixel_ratio` иной / `wm density`). 0-code: визуально — флинг до низа страницы: недокрут ~dpr× (если dpr=1.0 при density 2.5 → в 2.5× меньше); на Moto/Tecno можно проверить «один флик → сколько px проехало» против ожидания velocity·0.4с.

## W3 (snap пере-таргетинг при флинге) — низкий приоритет

- `scroll_snap_controller::decide_momentum_delta` (494–520) и `decide_discrete_step` (348–350) начинают от `state.unsnapped_scroll_destination` / `scroll_in_flight_destination` (опубликованная «куда летит»), но это работает **только если у страницы есть CSS scroll-snap контейнеры**: `snap_target_for` (277–296) возвращает `None`, если для узла нет snap-геометрии; в `decide_momentum_delta` при `None` — обычный шаг (510: `let Some(target) = … else { … }`).
- **wiki / tenlux.tech scroll-snap не используют** → W3 к нашим репро (wiki fast-scroll, tenlux scroll) **не применим**; остаётся кандидатом только для сайтов с `scroll-snap-type` (секции/карусели). Проверять T4 (estimate vs step) имеет смысл только на snap-странице.
- `MomentumFlingEstimator::estimate_remaining_displacement` (libcompositing) — только в snap-пути; вне snap не вызывается.

## Связка с R1/T3/W1
- T3 (Moto): refresh постоянно 120 → W2b на Moto не активен; R1-часть (60↔120 churn) — Tecno (`cyc-final-logcat.txt`). Там же W2b может давать недокрут/перекрут флинга.
- W1 (snapshot vs live) по коду не подтверждён (snapshot=live один объект; см. `6B-T1-T3-FINDINGS.md`); «низ отстаёт» на Moto скорее пост-поворотный прогрев/oldpath (T3) и/или 6A-кандидат `painted_frame` при translation-only (composited child context).
