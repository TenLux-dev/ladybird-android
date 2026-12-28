# SCROLL-SHIFT-MVP — scroll-shift MVP на кандидате vc53-i32-q1

**Дата:** 27.12.2026, 19:29–20:10 VLAT · **Исполнитель:** q4-jit-dev · **Задача lead:** ветка scroll-shift MVP на актуальном кандидате (worktree `/root/lb-scrollshift`, НЕ lb-msaa), аудит пробелов (а)–(д), план теста и оценка, без установки на Tecno/Moto.
**Итог:** ветка **`feat/vc53-scroll-shift` @ `1ac102d07c4`** (worktree `/root/lb-scrollshift`) = `feat/vc53-i32-q1` @`737ae94214e` + 1 коммит. **Прототип scroll-shift (`5d499367403`, `feat/5b3-partial`) уже является предком кандидата** — cherry-pick/rebase не понадобился, конфликтов 0; блок scroll-shift в `AndroidHardwareBufferSurface.cpp` не изменён ни одним из 14 коммитов, тронувших эти файлы после прототипа. Сделан коммит, закрывающий (а) фактический offset из Rust, консервативно (в) sticky, (д) default OFF сохранён + тюнинг/логи; (б) snapshot и (в) fixed — остаются открытыми. Компиляция проверена: `cargo check -p compositor_core` (host) OK, NDK clang `-fsyntax-only` изменённого `.cpp` rc=0. **Android-APK не собирался, на устройствах не проверялось.**

---

## 0. TL;DR

1. **Прототип уже в кандидате.** `git merge-base --is-ancestor 5d499367403 737ae94214e` = YES. `feat/vc53-i32-q1` уже содержит UI-накопление позиции, `raster_scroll_pos` → Compositor, историю кадра в `SwapchainSurface`, shift+clip полосы, гуттер скроллбара, fallback'и; флаг `scroll-shift.flag` default OFF. Мой коммит `1ac102d07c4` (**3 файла, +89/−7**) добавляет поверх: фактический scroll offset из Rust-презентера (вместо UI-дельты), sticky-fallback, настраиваемый `maxDelta` числом в `scroll-shift.flag`, `band=%` в логе.
2. **Главный вывод аудита (важно для ожиданий):** в текущем прототипе клип «новая полоса» действует на **блит AHB-стора в swapchain/масштабированную поверхность** (`PaintingSurface::flush`), а **сам Skia-растр страницы в AHB-стор** (`begin_painting` → `SkiaPainter(surface=store)` → `replay` → `flush`) идёт **полностью**, до `begin_frame`. На Tecno 35–40 мс — это стоимость Skia-растра тяжёлой страницы (GCH4 §0; raster-scale 0.5 «только к swapchain-blit» там же: gpuSync 35–38.9 не меняется). **Значит MVP в текущем виде срежет только store→canvas блит (и то частично), а не основной растр** → на Tecno возможен небольшой выигрыш или ~0; решающий замер — обязателен, и, вероятно, следующий шаг — клип/тайлы **на уровне стора** (или v3g AHB-store scale). Подробно — §2.3, §6.
3. Закрыто кодом: **(а)** фактический offset (viewport scroller `CompositorScrollTable.is_viewport` → `device_offsets` → device px, знак как у UI), **(в)-sticky** (любой `SpatialData::Sticky` → full frame), **(д)** default OFF подтверждён, **(г)** масштаб — разобрано, существующие guard'ы достаточны (ниже). Осталось: **(б)** snapshot вместо блита истории, **(в)-fixed** (и анимации), зум/pinch, overscroll.
4. **Оценка:** APK-сборка в тёплом lb-msaa ~6 мин; функциональный прогон + пиксель-чек ~25–35 мин; перф-интерлив ON/OFF n≥3 ~35–45 мин; итого **~1.5–2 ч** на решение go/no-go по MVP (после того как msaa завершит v3g и освободит Tecno/Moto). Store-level клип/тайлы — следующий этап, ~0.5–1 день + device-итерации.

---

## 1. Ветка, коммит, применимость прототипа

- **Worktree:** `/root/lb-scrollshift` (отдельный; lb-msaa, lb-q4wave, lb020-gpu не тронуты; `git worktree list` — новый worktree от `/root/lb020-gpu`).
- **Ветка:** `feat/vc53-scroll-shift` @ **`1ac102d07c4a6ac6c337dd7d858817c530a93397`**; база — `feat/vc53-i32-q1` @`737ae94214e` (кандидат 0.5.7; APK `f180d771…`). Не push.
- **Состав:** `737ae94214e` (весь кандидат: vc49−extras + int32-only + Q1) + 1 коммит `1ac102d07c4` «5c scroll-shift MVP: actual viewport scroll offset from the presenter, sticky fallback, tunable max shift» (3 файла, +89/−7: `Services/Compositor/AndroidHardwareBufferSurface.cpp`, `.h`, `Services/Compositor/Rust/src/presenting/mod.rs`).
- **Применимость прототипа:** `5d499367403` (`feat/5b3-partial`, «5b-3 partial: scroll-shift prototype behind scroll-shift.flag») — **предок** `737ae94214e` (merge-base = сам `5d499367403`). Cherry-pick/rebase не требовался; **конфликтов 0**. После прототипа 6 файлов прототипа правились **14 коммитами** (present-modes/ASurface/raster-scale v3 и др.), но `git log -S "SCROLL-SHIFT" 5d499367403..737ae94214e -- AndroidHardwareBufferSurface.cpp` пуст, а diff этих коммитов по строкам `SCROLL-SHIFT` = 0 строк → **блок shift/fallback/history не менялся**. `ScrollbarShap`-хук (`SkiaPainter.cpp:235 note_scrollbar_gutter`) на месте.
- Аудит/патч: `release-058/scrollshift/git-audit.txt`, `scroll-shift-mvp.patch`.

---

## 2. Что уже делает MVP (карта кода на ветке)

### 2.1. Путь offset'а

- **UI:** `LadybirdActivity.kt:4552–4578` — `rasterScrollOffsetPx -= dy` (device px, + = скролл вниз; `dy<0` при скролле вниз), `onPageScrolledBy` → `noteRasterScrollOffset` → при наличии `scroll-shift.flag` (проверка файла ≤1/с) шлёт `startService(..., action="raster_scroll_pos", extra offset)`; `rasterScrollOffsetPx` **абсолютная** позиция (не дельта), живёт на Activity (не на вкладку).
- **CompositorService.kt:33–36** → JNI `nativeSetRasterScrollOffset(f)`; **CompositorService.cpp:141–145** → `AndroidVulkan::set_raster_scroll_offset(offset_px)`; **AndroidHardwareBufferSurface.cpp:1145** → `s_scroll_offset_um` (µ-пиксели, `llround(px*1000)`).
- **`begin_frame`** (`.cpp:1610–1712`): `delta = off − m_last_painted_offset_um` (µ), `shift_px = llround((delta+residual)/1000 · scale_now)`; условия shift: есть валидная история того же размера/масштаба, `|delta| ≤ 420 px` (теперь `maxDelta` из флага), пауза с прошлого shift-кадра <150 мс, то же направление; иначе fallback full-frame.
- **Shift-кадр:** `canvas->save(); resetMatrix(); drawImage(history_image, 0, −shift_px, kSrc, nearest)`; затем clip = полоса (`[H−s, H]` вниз / `[0, s]` вверх, +2 px) ∪ гуттер скроллбара (`s_sb_x_um`/`s_sb_opacity_milli`, из `SkiaPainter::paint_scrollbar` → `note_scrollbar_gutter`); painter рисует полный viewport, но в clip проходит только полоса+гуттер; `restore()` — в конце `flush_and_present`.
- **История:** `flush_and_present` (`.cpp:1864–1905`): отдельный `m_history_surface` (`SkSurfaces::RenderTarget`, размер = scaled или full-res), после present — `drawImageRect(snapshot → history, 1:1, kSrc, kNearest)` + `context->flush`; `m_history_scale`/`w/h`/`valid`. Память ~4.5 МБ scaled 0.75 / ~10 МБ full-res.

### 2.2. Флаги

- `scroll-shift.flag` в `files/` приложения; читается лениво один раз в `begin_frame` (`diag_flag_exists`, `.cpp:1596`); **default OFF** — нет файла → `s_scroll_shift_enabled=false`, вся ветка пропускается; UI при отсутствии флага ничего не шлёт. **Нигде не включается по умолчанию** (grep по репо: только эти места).
- `raster-scale-off.flag` / `raster-scale.flag=0` — выключить scaled-режим; `raster-scale.flag=0.5..0.75` — override масштаба; дефолт scaled 0.75 во время скролла (`RASTER-AUTO`, `init_raster_auto_once`), `raster-scale-off.flag` сильнее.

### 2.3. Порядок кадра (важно для ожиданий!) — что реально режется клипом

1. Rust presenting: `replay_with_scroll_offsets` → `env.raster.paint(context_id, target=store, PaintingResources::Page, …)` → `CompositorState::begin_painting` (`CompositorState.cpp:1189`) → `SkiaPainter painter(surface=store, canvas_at_start_of(target_state))` → страница рисуется **в AHB-стор** (`Gfx::PaintingSurface`, `BackingStoreFactory.cpp:34–57`, лог `AHB-STORE: zero-copy AHB store активен … 1336x2542` из `qa-055/expo-p4b.log` на Moto r17).
2. Затем `PaintingSurface::flush()` (`Services/Compositor/PaintingSurface.cpp:562–625`): `shared.begin_frame()` (**здесь** shift + clip на `m_scaled_surface` или `m_current_surface` = swapchain-канвас) → `auto image = impl().surface->makeImageSnapshot()` → `shared.canvas().drawImage(image, 0, 0)` — **вот этот блит и режется клипом** → `shared.flush_and_present()`.
3. `flush_and_present` (`.cpp:1755+`): в scaled-режиме — блит `m_scaled_surface → swapchain` (kLinear, полный экран, фикс. цена); затем history-копия.

**Следствие (гипотеза, подтверждается GCH4 §0/шаг 0):** полный Skia-растр тяжёлой страницы в AHB-стор (1336×2542 на r17/tenlux) **не сокращается** — клип выставлен на другом канвасе и позже. Экономия = (полный store→scaled/full блит) − (history shift блит полного экрана + band-блит + history-копия). На Moto прототип дал **0** (там не GPU-bound: gpuWait p50 5.2→5.2–5.9, present p50 1.0–1.1 оба; 5B3-PARTIAL §3); на Tecno, где 35–40 мс = raster тяжёлой страницы (GCH4 §0: `light.html` 4.6–5.1 мс — пайплайн; raster-scale 0.5 «применяется только к swapchain-blit» — gpuSync 35.0–38.9 не меняется), **выигрыш MVP может быть мал/нулевым**. Это надо мерить первым же прогоном (см. §5, критерий go/no-go). Настоящий рычаг под цель 60 fps — резать сам растр: клип полосы **на сторе** (нужен pre-paint хук) или тайловый кэш/v3g AHB-store scale.

---

## 3. Что добавлено коммитом `1ac102d07c4` (3 файла, +89/−7)

### 3.1. Rust: публикация фактического offset + sticky (`Services/Compositor/Rust/src/presenting/mod.rs`)

- Статики `SCROLL_SHIFT_ACTUAL_OFFSET_UM` (i64 µ, `i64::MIN` = нет данных) и `SCROLL_SHIFT_ACTUAL_STICKY` (bool).
- `publish_scroll_shift_actual_offset(frame_inputs, scroll_offsets)` вызывается в `replay_with_scroll_offsets` **до** `env.raster.paint` (покрывает и `replay_into`, и layer-пути). Берёт `tree.compositor_scroll_table().nodes.iter().find(|r| r.is_viewport)` → `record.scroll_node_index` → `scroll_offsets[idx]` → `(-offset.y * 1000).round()` µ (device px, + = вниз; в snapshot offset = **минус** позиция скролла: `refresh.rs:358` `set_own_offset(slot, -offset)`, `snapshot = offset * device_pixels_per_css_pixel`). Sticky = `tree.spatial_nodes.iter().any(|n| matches!(n.data, SpatialData::Sticky(_)))`.
- Экспорт `#[unsafe(no_mangle)] pub extern "C" fn compositor_scroll_shift_actual_offset_um() -> i64`, `..._actual_sticky() -> u8`. (Модуль `presenting/mod.rs` не входит в список сорсов cbindgen в `Services/Compositor/Rust/build.rs`, поэтому C++ объявляет символы `extern "C"` вручную — см. §3.2; символы C-линковки из staticlib.)
- Почему так: value читается в `begin_frame`, который выполняется синхронно внутри того же `env.raster.paint → … → flush`, т.е. значение всегда относится к рисуемому кадру; если кадр нарисован без replay (напр. только кэш/оверлей), значение остаётся от прошлого кадра → `delta=0` → **full-frame fallback** (безопасно), а не сдвиг по устаревшему.

### 3.2. C++ (`AndroidHardwareBufferSurface.cpp/.h`)

- `extern "C" int64_t compositor_scroll_shift_actual_offset_um(); extern "C" uint8_t compositor_scroll_shift_actual_sticky();` (+ `#include <stdint.h>`).
- В `begin_frame`: `rust_off = …offset_um()`; `rust_off != INT64_MIN` → `m_rust_scroll_seen = true`; `use_rust = m_rust_scroll_seen`; `sticky = use_rust && …sticky() != 0`; `off = use_rust ? rust_off : s_scroll_offset_um.load()`. **Пока Rust не опубликовал ни одного кадра — старое поведение (UI-позиция).** После — только фактический offset (UI-дельта игнорируется: clamp/overscroll/программный скролл/флинг-физика теперь совпадают с движком). `ok` дополнен `off != INT64_MIN && m_last_painted_offset_um != INT64_MIN && !sticky` (защита от `i64::MIN` в арифметике).
- `maxDelta`: `s_scroll_shift_max_delta_px` (default 420); если `scroll-shift.flag` содержит число 64..2000 — берётся оно (напр. `720` для быстрых флингов); лог `SCROLL-SHIFT: enabled (… maxDelta=…px … offset=rust+ui fallback)`.
- Логи: `shifted=… shiftPx=… delta=…мкс scale=… band=…% rust=0|1`; `fallback=… ok= gap= dir= sticky= rust=`.
- `m_rust_scroll_seen { false }` в `SwapchainSurface` (header).

### 3.3. Проверка компиляции (без Android-сборки)

| проверка | результат | лог |
|---|---|---|
| `cargo check -p compositor_core --offline` (host, x86_64; workspace `/root/lb-scrollshift`; `CARGO_TARGET_DIR=Build/rust-check`) | **rc=0** (Checking compositor_core, 0.59 s после прогрева) | `scrollshift/cargo-check.log` |
| NDK clang `-fsyntax-only --target=aarch64-none-linux-android30` для изменённого `AndroidHardwareBufferSurface.cpp` с флагами/инклюдами из `compile_commands.json` тёплой сборки lb-msaa (`661t4f1l`, только чтение) | **rc=0**, stderr пуст | `scrollshift/syntax-check.log` |
| Android-APK / device | **не делалось** (по указанию: код/ветка/план; msaa занят v3g) | — |

---

## 4. Пробелы (а)–(д): было → стало → осталось

### (а) Фактический scroll offset из Rust vs UI-дельта — **закрыто кодом (не проверено на устройстве)**

- **Было:** `delta` = разница накопленных UI-дельт `onPageScrolledBy(dy)` (wheel-event дельты из touch/fling, `WebView.kt:1241,1546`). Врёт на: clamp у верха/низа (палец продолжает двигать, движок не скроллит → shift «уводит» кадр), overscroll/PTR, программном скролле (scrollIntoView, якоря, скроллбар, JS scrollTo), инерции движка (у нас флинг свой — ок), смене вкладки/страницы (позиция Activity общая на вкладки — спасает только то, что история обновляется каждым full-кадром), задержке IPC intent'ов (delta может прийти после кадра).
- **Стало:** Rust-презентер публикует фактический device offset **viewport-скроллера** из `presented_scroll_state_snapshot` (тот же, что использует растеризация). C++ использует его, когда он есть. UI-канал остаётся fallback'ом до первой публикации (стартовая/домашняя страница, страницы без viewport-скроллера).
- **Осталось/риски:** (1) не проверено в рантайме, что в candidate-пайплайне `replay_with_scroll_offsets` вызывается на каждом scroll-кадре (если кадры идут из кэша слоёв/тайлов без replay → значение устаревает → `delta=0` → сплошные fallback'и; тогда `shifted=0` в логе — это первый признак; лечится переносом публикации в более раннюю точку presenting или в `frame_inputs`); (2) **pinch-zoom**: `device_offsets` включают `device_pixels_per_css_pixel` (с zoom), а UI-жест и формула `shift_px = delta*scale_now` предполагают zoom=1; при pinch-zoom возможен неверный сдвиг → **до QA: тестировать без pinch; на pinch/zoom shift отключать** (или добавить guard по visual viewport transform — не сделано); (3) elastic overscroll (rubber-band): `elastic_overscroll_controller.rs:254` тоже пишет device offset → фактический offset включает overscroll-сдвиг; shift будет следовать за ним (полоса покажет растянутый контент — визуально ок?), не проверялось; (4) несколько `begin_frame` на один presented-кадр (напр. промежуточный flush) — второй увидит `delta=0` → full-frame; в логах прототипа такого не было; (5) смена вкладки: Rust публикует offset активного/рисуемого контекста — при переключении возможен один fallback (|delta| большой или delta=0) — безопасно.
- **Оценка:** закрытие (а) — сделано; проверка — 10–15 мин на устройстве по логам (`rust=1`, `delta` совпадает с фактическим движением, clamp-тест).

### (б) Snapshot вместо блита истории — **ОТКРЫТО (не делалось)**

- Сейчас: `m_history_surface` (отдельный Skia RenderTarget) + `drawImageRect(snapshot→history)` + `context->flush` каждый кадр (полный блит; ~4.5 МБ scaled / ~10 МБ full-res). Альтернатива — держать `sk_sp<SkImage>` (snapshot прошлого кадра) и рисовать его в shift-кадре без копии.
- **Почему не в MVP:** `m_current_surface` — поверхность swapchain-изображения (переиспользуется), `m_scaled_surface` — RenderTarget, перерисовывается каждый кадр; `makeImageSnapshot` на таком GPU-канвасе даёт изображение, содержимое которого становится неопределённым/COW при следующей записи в поверхность; надёжность не проверялась, а цена ошибки — «призраки». Прототип уже ловил похожий баг с persist-клипом (5B3-PARTIAL §2).
- **План:** (1) snapshot на `m_scaled_surface`/`m_current_surface` **после** present (перед тем как изображение вернётся в пул) + проверка held==after на Moto/Tecno; (2) сравнить GPU-время history-копии (`perf-stats`/gpu-sync) — если копия <1–2 мс, экономия не стоит риска. **Оценка: 1.5–2.5 ч с device-проверкой.**

### (в) fixed/sticky (и анимации) — **sticky: закрыто консервативно; fixed: ОТКРЫТО**

- **Sticky:** в Rust `tree.spatial_nodes.iter().any(matches!(SpatialData::Sticky(_)))` → флаг → `ok=false` → полный кадр (`sticky=1` в логе). Консервативно: любой sticky-узел в дереве (даже вне экрана) отключает shift на странице. tenlux — sticky нет (`position:fixed/sticky = 0` по 5B3-PARTIAL §4.2), там shift работает.
- **Fixed:** НЕ детектируется. Визуальный контекст — `RasterSpaceAnchorKind::Viewport` / `space_is_a_viewport_anchored_plane` (`LibCompositing/Rust/src/display_list/layers.rs:692`), `box_build.rs` (`positioning::FIXED`); в презентере можно смотреть `layer_plan` (плоскости, привязанные к viewport) или `SpatialData`-узлы. Пока на страницах с fixed-элементами shift будет **некорректен** (fixed уедет вместе с контентом) → **QA только на tenlux/страницах без fixed** до реализации; или добавить в WebContent признак «есть fixed в viewport» и отдавать в presenting.
- **Анимации/трансформы:** scroll-shift по определению не видит изменений контента (анимации, видео, смена стилей) между кадрами — при активных анимациях в зоне истории будет «заморозка»; прототип не детектирует. Рекомендация: на MVP — только статичные страницы/tenlux; в следующем шаге — `has_animations/visual_animations` guard.
- **Оценка fixed+animations: ~0.5–1 день + тесты.**

### (г) Масштаб/raster-scale не смешивать — **разобрано; guard'ы есть**

- `scale_now = m_use_scaled_surface ? m_current_raster_scale : 1.0f`; `cur_w/h` = scaled или full-res. История валидна только при `m_history_scale == scale_now && m_history_width/height == cur_w/h` → при **любой смене масштаба/размера** `ok=0` → full-frame; история пересоздаётся в `flush_and_present` уже под новый масштаб; `m_scroll_residual_um` сбрасывается на fallback.
- Offset теперь **device px** (Rust) и UI — тоже device px; `shift_px = round((delta+residual)/1000 · scale_now)` — residual в device-µ, не в raster-µ; clip-полоса в логических координатах (масштабированный канвас имеет scale-матрицу), сам сдвиг — в surface px (resetMatrix). Смешивания нет.
- Осталось: (1) в scaled-режиме пиксельное сравнение held==after не делалось (5B3-PARTIAL §4.5); (2) при смене масштаба 1–2 кадра fallback (ожидаемо); (3) zoom/pinch — см. (а); (4) `adaptive-scale.flag` (off default) при включении меняет масштаб по времени → чаще fallback — не тестировать в MVP.

### (д) `scroll-shift.flag` default OFF до QA — **подтверждено**

- `s_scroll_shift_enabled = diag_flag_exists("scroll-shift.flag")` — единственное место включения; флаг читается один раз; без файла — ни shift, ни history, ни лишних аллокаций; UI без флага ничего не шлёт. В репозитории/скриптах флаг никто не создаёт. Коммит добавил только опциональное содержимое-число (maxDelta) и логи; default OFF не менялся. **В 0.5.7/кандидате флаг OFF.**
- Для QA: `adb shell touch /sdcard/Android/data/tech.tenlux.ladybird/files/scroll-shift.flag` (или `echo 720 > …` для maxDelta=720); выключить — удалить файл (читается один раз на процесс → перезапуск приложения/процесса).

---

## 5. План теста (после v3g; Tecno — основной, Moto — контроль; ~1.5–2 ч)

**Сборка:** `feat/vc53-scroll-shift` @`1ac102d07c4` → `Limes-057-vc53-scroll-shift.apk` (vc49/0.5.7, TenLux, JIT ON), в тёплом lb-msaa ~5–6 мин (detached `1ac102d07c4`, JIT-флаг, `assembleStandardRelease`, вернуть `feat/057-candidate` @`6a17a57d1ab` clean). **Альтернатива до сборки:** проверить вклад моего коммита нельзя без APK — Rust-изменение входит в `libcompositorservice`/`compositor_core` (пересоберётся Rust-часть, ~1–2 мин сверху). OFF-база — текущий кандидат `f180d771…`.

**5.1. Smoke + логи (5 мин):** поставить APK, `perf-stats.flag` при желании; `scroll-shift.flag` пустой. tenlux, скролл вниз/вверх 3–4 свайпа; `logcat -d | grep -E "SCROLL-SHIFT|RASTER-AUTO|AHB-STORE"`:
- `SCROLL-SHIFT: enabled (… maxDelta=420px … offset=rust+ui fallback)`;
- **`shifted=… rust=1`** должен появиться (если `rust=0` — Rust-хук не сработал/не тот путь; если `shifted=0` и сплошные `fallback … ok=0` — значение устаревает → см. §4(а) риск 1);
- `fallback … sticky=0/1`, `band=4..17%`, `RASTER-AUTO: frame -> scaled/full-res`.
**5.2. Корректность (пиксель + глазами, 15–20 мин):**
- tenlux: медленный драг → скрин `held` (палец на экране) → `UP` → settle → скрин `after`; diff held vs after ≈ 0 (как в 5B3-PARTIAL: mean_abs 0.093, отличия только полоса скроллбара). Призраков/двоения быть не должно.
- **Краевые случаи (новое из-за (а)):** скролл до упора вниз и продолжать тянуть вверх (движок clamp → `delta` фактический 0 → ожидаем `fallback delta=0` или `shifted` с фактическим delta; никакого «уезжания» контента); то же вверху; быстрый флинг (|delta|>420 → fallback; попробовать `scroll-shift.flag`=`720`); реверс направления (fallback → новый знак); пауза/остановка (`delta=0` → full frame); settle-кадр full-res; переключение вкладок; поворот (история сбрасывается — `ok=0`); непрерывный скролл 10–15 с.
- **Sticky:** локальная страница со `position: sticky` шапкой → в логах `fallback … sticky=1`, shift не применяется (0 артефактов). **Fixed:** локальная страница с `position: fixed` — ожидаемо **артефакт** (fixed сдвигается) → зафиксировать как известный gap, на tenlux не проверять; до фикса — не включать флаг на таких страницах.
- **Zoom:** pinch-зум → ожидаемо некорректно (gap) → в MVP не тестировать/не включать.
**5.3. Перф (Tecno, tenlux, n≥3 интерлив ON↔OFF, 20–30 мин):** `perf-stats.flag`/`gpu-sync`/`waitgpu-trace` (как в 5B3-PARTIAL §3 и GCH4): gpuSync/gpuWait p50/p95, `FRAME-COST`, LB fps/интервал; счётчики `shifted/fallback` и `band%`; `shift ON` vs `OFF` (флаг удалить). **Критерий go/no-go MVP:** если gpuSync p50 на Tecno падает хотя бы на ~15–20% при hit-rate shift ≥60% и `rust=1` — MVP полезен; если ~0 — подтверждается §2.3 (клип не режет главный растр) → переходить к store-level клипу/тайлам, не тратя время на полировку (б). На Moto: x500 (≥104) и scroll (8.3) не хуже OFF; 0 крашей/ANR; 0 ghost.
**5.4. Регрессии:** OFF-путь (без флага) = база `f180d771…` 1:1 (флаг OFF не должен ломать ничего; мой Rust-хук пишет 2 атомика на page-replay — наносекунды, но проверить, что OFF-прогон не деградировал: x500/Q1/p4 не хуже базы).

---

## 6. Оценка и что дальше

| шаг | оценка | комментарий |
|---|---|---|
| Сборка APK + smoke/логи | 15–20 мин | тёплый lb-msaa ~6 мин |
| Корректность (пиксель, clamp, флинг, sticky/fixed, поворот) | 25–35 мин | Moto+Tecno |
| Перф-интерлив Tecno ON/OFF n≥3 + вывод | 35–45 мин | решает go/no-go MVP |
| **Итого MVP-решение** | **~1.5–2 ч** | после освобождения устройств |
| (б) snapshot истории | 1.5–2.5 ч | только если history-копия заметна в gpu-sync |
| (в) fixed + анимации guard | 0.5–1 день | `RasterSpaceAnchorKind`/layer_plan или признак из WebContent; тесты |
| **Store-level клип полосы** (реальный выигрыш на Tecno) | **0.5–1 день + device** | нужен pre-paint хук: решить shift до `replay` → клип band на канвасе стора (`with_target_state`/`TargetState.clip_bounds` или clip в SkiaPainter) + сдвиг содержимого стора (история стора); без этого основной растр 35–40 мс остаётся |
| Tile pool 256×256 + LRU + dirty (GCH4 шаги 2–4) | по GCH4: дни | стратегический путь к 60 fps; MVP даёт инфраструктуру (флаг, история, offset из Rust) |

**Рекомендация:** сначала дешёвый замер §5.3 — он либо подтвердит вклад scroll-shift (тогда полируем (б)/(в)), либо покажет, что без store-level клипа/тайлов выигрыша нет (тогда MVP-ценность = инфраструктура: фактический offset из Rust, sticky-guard, тюнинг, логи — уже в ветке; а основные силы — в store-level клип или тайлы). GCH4-план (шаг 0: raster-scale к AHB-стору; шаг 1: scroll-shift) согласуется: без уменьшения/клипа **растра** страницы scroll-shift сам по себе 60 fps не даст.

---

## 7. Что не проверено / ограничения

- **Не собрано и не запущено на устройстве**: ни APK, ни Moto/Tecno (по указанию lead; устройства заняты: msaa v3g до ~20:25). Проверена только компиляция (cargo check host + NDK clang syntax-check).
- **Не проверено в рантайме:** что `replay_with_scroll_offsets` вызывается на каждом scroll-кадре в candidate-пайплайне; корректность `is_viewport`-записи в `CompositorScrollTable` для tenlux/кандидата; совпадение знака/единиц (выведено из кода: `refresh.rs:358` `-offset`, `snapshot* dppx`; UI `-=dy`).
- **Известные функциональные дыры MVP:** fixed-элементы, анимации/видео в зоне истории, pinch-zoom, elastic overscroll; быстрые флинги >maxDelta (420/тюнинг); субпиксельные дельты при 0.75 (shift_px==0 → fallback); при смене масштаба 1–2 fallback-кадра.
- **Ожидание по выигрышу** — гипотеза на основе GCH4/5B3 (не замер): см. §2.3; первым делом мерить gpuSync на Tecno.
- **Прототип не менялся с 0.5.6** никакими фиксами, кроме моих; в 0.5.7 не входил (флаг OFF), в 0.5.8 — под вопросом по результатам замера.

---

## 8. Артефакты

- **Ветка/коммит:** `/root/lb-scrollshift` `feat/vc53-scroll-shift` @`1ac102d07c4` (base `737ae94214e`); патч `release-058/scrollshift/scroll-shift-mvp.patch` (3 файла, +89/−7).
- **Скрипты/логи:** `release-058/scrollshift/{apply_rust_hook.py,apply_cpp_hook.py,cargo-check.sh,cargo-check.log,syntax-check.py,syntax-check.log,audit.sh,git-audit.txt,evidence.sh}`.
- **Отчёты-предшественники:** `release-056/5B3-PARTIAL.md` (§2 held/after 0.093, §3 Moto 0, §4 ограничения), `5B3-RASTER.md` (raster-scale 0.75 default, `RASTER-AUTO`), `5B3-OPT.md`, `5B3-LOAD.md`, `release-058/GCH4-GPU-TILES-aistudio.md` (§0: 35–40 мс raster; шаг 0 raster-scale к AHB; шаг 1 scroll-shift+кэш 1 кадра), `GCH4-GPU-TILES-BRIEF.md`.
- **Кандидат/база:** `release-057/Limes-057-vc53-i32-q1.apk` (`f180d771…`), `feat/vc53-i32-q1` @`737ae94214e`; `feat/5b3-partial` @`5d499367403`; `feat/vc53-i32` @`3e914f5804a`.
- **Свидетельства путей:** `qa-055/expo-p4b.log` (RASTER-SCALE 1080x2285→810x1713, AHB-STORE 1336x2542), `Services/Compositor/CompositorState.cpp:1189` (begin_painting→SkiaPainter(store)), `Services/Compositor/PaintingSurface.cpp:562–625` (flush: begin_frame→drawImage(snapshot)→present), `Services/Compositor/AndroidHardwareBufferSurface.cpp:1610–1712` (shift/fallback), `:1864–1905` (history), `UI/Android/.../LadybirdActivity.kt:4552–4580` (UI-позиция), `Services/Compositor/SkiaPainter.cpp:235` (gutter hook).
