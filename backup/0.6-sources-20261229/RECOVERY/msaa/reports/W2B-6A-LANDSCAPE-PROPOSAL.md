# W2B / 6A-тест / landscape-hybrid — предложения и оценки (0-code, по коду release `1c33ffd58a7`)

**Дата:** 28.12.2026 · `/root/lb-sb` (release-код, без изменений).

## 1. W2b — `startFling` decay от `displayRefreshRate` (Kotlin, `WebView.kt:1210–1258`)

Код сейчас:
```kotlin
val dtSeconds = if (last == 0L) 0.016f else ((now - last).coerceAtMost(50L)) / 1000f
...
val decay = Math.pow(0.975, dtSeconds * displayRefreshRate.toDouble()).toFloat()
flingVelocityX *= decay; flingVelocityY *= decay
```
- `displayRefreshRate` = последнее значение из `readSystemDisplayRefreshRate()` (maxOf(mode,legacy,wm)), обновляется `DisplayListener.onDisplayChanged` только если `rate != displayRefreshRate`; на Tecno `REFRESH-RATE` скачет 60↔120 (покой 60, касание/скролл 120, в переходах — серии 60/60/120…).
- Если `displayRefreshRate` в момент флинга не равен фактической частоте кадров:
  - reported 120, фактически 60 (dt≈16.7 мс): decay/кадр = 0.975^(0.0167·120) = 0.975² = 0.9506 → затухание вдвое быстрее по числу кадров → флинг короче;
  - reported 60, фактически 120 (dt≈8.3 мс): decay/кадр = 0.975^(0.0083·60) = 0.9874 → медленнее → флинг длиннее.
- **Минимальный фикс (предложение):** сделать затухание по **wall-time**, не зависящим от reported refresh:
  `val decay = Math.pow(0.975, dtSeconds * 120.0).toFloat()` — при 120 Гц как сейчас (0.975/кадр), при 60 Гц 0.9506/кадр (тот же тайм-констант), при 60↔120 churn не зависит от displayRefreshRate вовсе; поведение на Moto (120) не меняется.
  Альтернатива (если хочется «0.975 за кадр при любой частоте»): `val decay = 0.975f` (без dt) — но тогда флинг по времени на 60 Гц вдвое дольше; не рекомендую.
  Ещё вариант: debounce в `onDisplayChanged` (применять новый rate только если он стабилен 2 чтения/через 80–100 мс) — лечит и R1-часть (engine `display_refresh_rate`/`request_vsync`), но больше кода.
- Патч 1 строка в `WebView.kt` (W2b) + (опц.) debounce. Проверка: Tecno wiki/tenlux флинг — одинаковый «доезд» при 60/120, 0 крашей; Moto — без изменений.

## 2. 6A-кандидат: `painted_frame` при translation-only (`presenting/mod.rs:834–929`)

- Факт: `if self.raster_scale == scale && self.raster_region == region { if self.raster_translation != translation { self.raster_translation = translation; } return; }` — `painted_frame` НЕ инвалидируется; `composited_surface()` пересчитывает `content_rect` из `raster_translation`.
- **Тест-сборка (diag-лог, флаг `diag-raster-translation.flag`):** в `update_composited_raster_transform` при изменении/удержании `painted_frame` писать (throttle 1/30 или при изменении): `RT-DIAG n=<…> scale={:?} region={:?} tr_old={:?} tr_new={:?} painted={} composited={}` — где `painted = self.painted_frame.is_some()`; плюс в `composited_surface()`/`live_frame_for` — `Err`-причины (`no-painted-frame`, `plan-scroll-offsets`). A/B: флаг `invalidate-translation.flag` — при смене `raster_translation` ставить `painted_frame=None` (пере-растеризация) → если «вобблинг» уходит — кандидат подтверждён.
- Где смотреть: `presents_to_client`-контексты (композитные контексты: WebGL/canvas/iframe-композиты); на wiki/tenlux их может не быть (main-страница идёт другим путём) — **сначала проверить, есть ли `presents_to_client` контексты на нашем репро** (иначе тест бессмысленный): grep diag/`composited` или лог в `update_composited_raster_transform` (вызов только для них). Если их нет — 6A-кандидат №1 к wiki-вобблингу не применим.
- Оценка: патч ~30–40 строк (2 флага + diag), сборка ~6–10 мин (Rust+cmake, зависит от занятости lb-msaa), прогон Moto/Tecno ~5 мин. **Согласовать с q4-jit** (lb-msaa у него на B2; Moto по договорённости) — сообщение отправлено.

## 3. Landscape fps: почему hybrid-quad-plan не растёт в landscape (Moto T3)

- В `draw_quad_plan` (layers.rs:2646–2720) ранние выходы: `!renderer_v2_enabled` → None; `quad_plan_for_frame.take()` None → None; `plan.quads.is_empty()` → None (лог `QUADPLAN-HYBRID n=0`); `sorts_planes_by_depth()` → None; `layer_update.shown_by_window_server()` → None; `overlays.compositor_layers.is_some()` → None; **`raster_scale != 1.0 || raster_translation != 0.0` → None** (2718–2722).
- **RASTER-AUTO (smooth-scroll 0.75):** в T3-логах Moto `RASTER-AUTO: frame -> scaled (scale=0.75)` на каждом флинге (09:08:09–12 landscape#1; 09:08:28–32 portrait#1; 09:08:45–49 landscape#2; 09:08:55–59 portrait#2) и `full-res (scale=1)` через ~3.5 с после. Во время scaled-кадров quad-plan заведомо отключён (гейт 2718) → на флинге oldpath. **Но** после full-res (09:08:12.6) в landscape hybrid всё равно не вырос (hybrid=2 frozen до конца S1) — значит сработал ещё один гейт/причина (кандидаты: `quad_plan_for_frame` не заполнен после resize/нового extent; `plan.quads.is_empty()`; `sorts_planes_by_depth`; в diag дельте S1 `QUADPLAN-HYBRID` строк нет, `QUADPLAN: tiles=false reason=ok` — сэмпл 1/30; нужно смотреть первые кадры после поворота чаще).
- **Оценка:** диагноз 20–40 мин (1 diag-прогон с частым `QUADPLAN-HYBRID/PLAN` или добавить лог причины выхода в draw_quad_plan по флагу) → фикс либо «не сбрасывать план при resize/новом extent» (если plan cache сбрасывается), либо разрешить hybrid при `raster_scale != 1` (аккуратно: план строит матрицы под identity-трансформ — не тривиально, M), либо просто вернуть full-res после поворота быстрее. Риск: средний/высокий (трогает quad-plan путь); для 0.5.8-накопления — можно как отдельную задачу.

## 4. Moto 120Гц-гонка
Отдельный known issue (60 Гц — чисто; gpu-sync/80 не лечат; Moto refresh постоянно 120; после поворота Moto — тяжёлый прогрев/oldpath). Не трогаю.
