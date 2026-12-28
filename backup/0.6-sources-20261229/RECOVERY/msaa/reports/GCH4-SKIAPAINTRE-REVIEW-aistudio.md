# GCH4 SkiaPainter.cpp — глубокий code-review (AI Studio)

**Файл:** `E:\Workspace\_work\release-032\release-058\skiapainter-review\SkiaPainter.cpp` (2327 строк, прочитан целиком, чанками 1–1023, 1024–2083, 2084–2327)
**Сопровождение:** `SkiaPainter.h` (`_work\release-032\_stage2-198\candidate\SkiaPainter.h`), `DisplayListRasterCache.h/.cpp` (`_work\gch\out\`)
**Контекст:** Limes Android-порт Ladybird; quad-plan (renderer v2) vs tiled/replay (Wikipedia/Main Page, rv2off-гейт на G57). Порча при быстром скролле tiled/replay: вертикальные полосы/растянутые-повторяющиеся строки/пропуски/белые листы, цветные прямоугольники на прогреве. H1–H7 исключены. Главный подозреваемый — `queue_or_draw_cached_blit`/`flush_batched_blits`.
**Статус:** только отчёт, ничего не менял. Git-репо в review-папке нет (detached copy), коммиты `69e402fcdc1` / `91cef856e6d` не проверял по истории — только по коду.

---

## 1. Корректность батчинга/кэша

### 1.1. Механизм подтверждён (это реальный класс ошибок, не фантом)

`queue_or_draw_cached_blit` (1179–1209) ставит в очередь (`m_batched_blit_origins.append`) **только** когда `canvas.getTotalMatrix().isTranslate()` (1195). При любом другом matrix — `flush_batched_blits()` + прямой `draw_cached_content_image` (1207–1208). При смене key/size внутри очереди — flush (1198–1199) до append.

`flush_batched_blits` (1211–1238):
- берёт `move(m_batched_blit_origins)` + `clear` (1215–1216) — состояние сбрасывается всегда, даже если `cached_content_image` вернул nullptr (1220–1221: `return` без восстановления очереди). **Это потеря кадра, а не просто неоптимальность:** если image выпал из кэша между постановкой и flush (250 ms eviction в `DisplayListRasterCache.cpp:375`, 64 MiB cap), origins выбрасываются и контент не рисуется вообще — белый/пропущенный фрагмент, ровно класс «белые листы при быстром скролле», когда eviction-churn максимален. Гипотеза, помечаю: не подтверждено логом, но механизм даёт именно такой симптом.
- `canvas.save()` → `resetMatrix()` → `drawAtlas` → `restoreToCount(save_count)` (1234–1237). **restoreToCount корректен** — возвращает canvas ровно на уровень до flush, матрица/клипы вызывающей стороны не портятся. Это плюс: посреди батча состояние canvas не «застревает».
- **Но:** flush происходит под *текущим* клипом/матрицей вызывающего контекста только в точке вызова. Проблема lead'а точная: до эксперимента `flush_batched_blits` не вызывался в `push_clip/push_clip_path/push_transform/push_layer/pop/set_matrix/play_command_bytes/push_direct_alpha` → отложенные blits рисовались позже, когда клип/матрица уже сменились → «битые фрагменты поверх текста/цветные блоки». Эксперимент `69e402fcdc1` закрывает ровно эти точки (2099/2109/2119/2130/2144/2288/2317/194/1619). **Покрытие по матрице/клипу/слою теперь полное по всем `push_*`/`pop`/`set_matrix`/`play_command_bytes`.**

### 1.2. Где всё ещё пропущено (дыры после эксперимента)

1. **`play_command(DrawGlyphRun)` (402–433) напрямую НЕ вызывает flush.** Он достижим только через `play_command_bytes` (190–208), который flush'ит на входе (194). Безопасно *пока* единственный вход — replay. Но `draw_cached_glyph_run` (1475) вызывает flush (1479) **до** подмены `m_surface` на temp-surface (1500–1503), а сам replay `play_command_bytes(DrawGlyphRun)` внутри temp-surface снова flush'ит на входе (194) — пустая операция, origins уже пусты. **Дыра не в flush, а в другом:** `draw_cached_glyph_run` рисует результат через `draw_cached_content_image` (1511) — прямой draw, не очередь — правильно для непрозрачного glyph-blit. Но `draw_cached_raster_run` (1516) для `opaque_enough` (≥0.999) идёт в `queue_or_draw_cached_blit` (1585), а для полупрозрачного — в прямой `draw_cached_content_image` с alpha в paint (1590). **Разделение корректно по alpha, но см. 1.3 про key.**
2. **`fill_rect_with_rounded_corners` (1624–1635) НЕ flush'ит и НЕ ставит в очередь.** Это прямой `canvas.drawRRect` (1634). Если перед ним в очереди висят origins — они останутся висеть до следующего flush и нарисуются под чужим клипом. **Это единственная `draw_*`/`play_*` точка с контентом, которая не flush'ит на входе.** `fill_rect` flush'ит (454), `draw_cached_rounded_rect` идёт через `queue_or_draw_cached_blit` (1408) — тот flush'ит при key-смене/non-translate. `fill_rect_with_rounded_corners` — прямой draw без flush. **Пропуск №1 (реальный, не гипотеза — по коду).**
3. **`paint_scrollbar` (235–364)** — прямой canvas-draw, без flush на входе. Скроллбар рисуется поверх; если в очереди висит cached-blit, он отложится и нарисуется после скроллбара под матрицей/клипом следующего состояния. На быстром скролле (именно scrollbar-пафты) это даёт «цветные прямоугольники поверх». **Пропуск №2.**
4. **`draw_composited_context` (489–501), `draw_surface` (505–513), `play_command(DrawCanvas)` (515–564), `play_command(DrawVideoFrame)` (566–585), `play_command(DrawScaledDecodedImageFrame)` (659–729), `play_command(DrawRepeatedDecodedImageFrame)` (731–757), `draw_repeated_tile` (759–791), `play_command(DrawTiledDecodedImageFrame)` (793–864)** — все прямые `canvas.drawImageRect`/`drawRect`/`drawPaint`, **ни один не flush'ит**. Это «direct-команды» из комментария (192–194) — но flush стоит только в `play_command_bytes` (общий вход replay), а не в самих `play_command`. Любой *будущий* прямой вызов `play_command(DrawCanvas)` в обход `play_command_bytes` (например из `draw_cached_raster_run` replay-loop 1553–1569, который идёт через `play_command_bytes` — ок) воспроизведёт баг. **Не текущая дыра, но хрупкая инвариантность: «flush перед direct-draw» держится только на единственном входе `play_command_bytes`, а не на каждом прямом draw.** Стоит один `flush_batched_blits()` в начале каждой `play_command(Draw*)` — или макрос/обёртка.
5. **`push_device_space_plane_clip` (2297–2311)** flush'ит (2301), потом `canvas.setMatrix(SkM44())` (2309). Порядок правильный. Но `clip_path` (2321–2325) — низкоуровневый, без flush; вызывается только из `push_clip_path*` (которые flush'ят до). Ок.
6. **Деструктор (119–125):** `flush_batched_blits()` (123) + `restoreToCount(m_save_count_of_canvas_before_painting)` (124). Корректно: последний queued-батч не теряется. **Но** если `cached_content_image` в flush вернул nullptr (eviction), деструктор молча теряет origins — та же потеря, что 1.2.1, в самом конце кадра.
7. **`clear`/`begin_frame`:** в этом файле их нет. `canvas.clear` встречается только в `paint_video_only_frame` (1372/1385) — там flush не нужен (video-only путь не использует content-cache очередь; это PiP-ветка A, отдельный painter). Если `begin_frame`/`clear` живут в CompositorState.cpp (не читал — WSL), **там должен быть `flush_batched_blits()` при сбросе поверхности** — иначе при re-attach painter'а origins переживают clear. Помечаю как «проверить в следующем файле», не утверждаю.
8. **`no-batched-blits.flag` (1181–1192):** A/B выключает очередь полностью — каждый blit рисуется сразу `draw_cached_content_image` (1190). **Достаточно как A/B для гипотезы «очередь → порча»**: если с флагом порча исчезает, виноват именно batching-тайминг (не кэш, не eviction). Но НЕ различает «flush на границах недостаточен» vs «очередь в принципе несовместима с tiled/replay clip-стеком» — для этого нужен второй A/B: флаг + принудительный flush в `fill_rect_with_rounded_corners`/`paint_scrollbar` (1.2.2–3). Если с ними порча уходит даже без no-batched-blits — виноваты пропущенные точки, не сам батч.

### 1.3. Матрица/clip/layer — другие места того же класса

- **`set_matrix` (2313–2318)** flush'ит (2317) до `setMatrix`. Ок после эксперимента. Но `push_transform` (2126–2134) flush'ит (2130) до `save`+`concat` — ок; **`pop` (2284–2295)** flush'ит (2288) до `restore` — ок; **`push_layer` (2140–2208)** flush'ит (2144) до `saveLayer` — ок.
- **`draw_vector_image_from_raster` (2008–2093):** внутри `draw_raster` lambda (2046–2057) делает `canvas.save()` → `setMatrix(I)` → `drawImageRect` → `canvas.restore()` (2053–2056). **Это прямой drawImageRect под сброшенной матрицей — но очередь не flush'ится перед ним.** Если в момент входа в `draw_vector_image_from_raster` в висят origins — они нарисуются ПОСЛЕ restore, под матрицей, которая была до save. **Пропуск №3 (реальный, по коду).** Причём это путь прогрева SVG-растров — «цветные прямоугольники на прогреве» ровно сюда ложатся.
- **`raster_of_tile` (879–897)** создаёт temp `tile_surface`, `paint_raster` → новый `SkiaPainter` (874) со своим canvas/`m_batched_blit_origins` (пустой). Очередь родителя не затрагивается. Ок. Но `draw_cached_raster_run` (1516) подменяет `m_surface` (1546–1547) на temp-surface **после** flush (1520) — origins родителя пусты в этот момент, replay идёт в temp-surface, потом `m_surface` восстанавливается (1576). **Корректно по flush, но `m_batched_blit_origins` — член painter'а, не surface: если replay внутри `draw_cached_raster_run` поставит в очередь (через `queue_or_draw_cached_blit` из `draw_cached_rect_fill`/`draw_cached_rounded_rect` в replay-loop 1553–1569) — origins попадут в РОДИТЕЛЬСКУЮ очередь, а нарисуются в конце кадра под матрицей родителя, не temp-surface.** Гипотеза, помечаю: replay-loop вызывает `draw_cached_*` только когда record cacheable (1593–1613) и `no_content_cache_flag()` off; `draw_cached_rect_fill` (1256) при cache-hit идёт в `queue_or_draw_cached_blit` → **да, это реальный канал: кэш-hit внутри raster-run replay попадает в родительскую batched-очередь и рисуется не там.** Это, а не только clip/transform-тайминг, — второй кандидат на «растянутые/повторяющиеся строки»: origin'ы родительского кадра получают координаты, посчитанные для temp-surface.
- **`m_batched_blit_key/size` (1198):** смена key/size flush'ит перед append — ок. Но **`draw_cached_rounded_rect_batch` (1433–1473)** имеет собственный one-entry memo (1440–1463) и вручную синхронизирует `m_batched_blit_key/size` (1466–1469) — дублирование логики flush-on-change из 1198, два места, которые должны совпадать. Расхождение memo-ключа vs queue-ключа (1448 vs 1464) — будущий баг. Унифицировать (см. 3.4).
- **`cached_content_image` key:** `m_cached_contents` — `HashMap<u64>` (DisplayListRasterCache.h:146), size — *value*-check (cpp:360), не часть ключа. Два разных контента с одним key, но разным size → второй затирает первый (`add_cached_content` cpp:376 `take(content_key)`). В `queue_or_draw_cached_blit` key+size группируются (1198), но кэш этого не различает. **Если два size одного key реально встречаются — флус/потеря.** Помечаю гипотезой: ключ должен быть `pair<u64,IntSize>` (или size в hash), не только u64.
- **restoreToCount посреди батча:** в `flush_batched_blits` save/restore вокруг drawAtlas (1234–1237) — корректно, не «сбрасывает состояние canvas посреди батча» в плохом смысле: origins уже move'нуты, очередь пуста. Единственный риск — если flush вызван из `push_layer` (2144) внутри saveLayer-пафты: drawAtlas рисуется под *открытым* слоем → blit попадает в layer's offscreen, а не в main canvas. **Это не баг (blit и должен быть под слоем), но это объясняет «цветные блоки поверх текста» при неправильном порядке flush-vs-saveLayer — эксперимент flush'ит ДО saveLayer (2144 до 2148/2186), порядок правильный.**

### 1.4. Итог по корректности

- Механизм lead'а **подтверждён** и эксперимент закрывает основные границы (push/pop/set_matrix/play_command_bytes/direct_alpha).
- **Реальные оставшиеся дыры (по коду, не гипотезы):** `fill_rect_with_rounded_corners` (1624), `paint_scrollbar` (235), `draw_vector_image_from_raster`→`draw_raster` (2046–2057). Все три — прямые canvas-draw без flush на входе.
- **Второй независимый кандидат (гипотеза, но код даёт канал):** `draw_cached_raster_run` replay-loop → `draw_cached_rect_fill`/`draw_cached_rounded_rect` cache-hit → `queue_or_draw_cached_blit` пишет в *родительскую* `m_batched_blit_origins` под temp-surface-координатами; flush в конце кадра рисует их под родителем.
- **Eviction-потеря:** flush при nullptr-image выбрасывает origins без fallback-рисунка (1220–1221) — белые листы под eviction-churn (быстрый скролл).
- **`no-batched-blits` достаточно как A/B для «очередь→порча», но не различает тайминг vs несовместимость; нужен второй A/B с тремя flush'ами.**

---

## 2. Производительность/ускорение — горячие места tiled/replay (и quad-plan)

Ранжировано по эффекту на tiled/replay (58fps/9.56мс tenlux, Wikipedia fast-scroll), с учётом того, что это *не наш* файл — правки только через upstream PR, риск регрессий высокий.

### 2.1. `flush_batched_blits` — drawAtlas per-origin Vector-аллокации (строки 1211–1238, эффект HIGH, риск LOW, сложность S)

Каждый flush делает `Vector<SkRSXform,64>` + `Vector<SkRect,64>` (1223–1226) с `ensure_capacity` (1225–1226) — но `origins` уже move'нут, размер известен. При 600 quads батча (комментарий 1439) это 600 append'ов в hot path. **Что:** зарезервировать по `origins.size()` до цикла (уже есть), но главное — **группировать flush по (key,size) один раз за кадр, а не per-call**: сейчас `queue_or_draw_cached_blit` flush'ит на каждой смене key/size (1198), а `draw_cached_rounded_rect_batch` — ещё раз (1465). Для 600 quad одного key это 1 flush; для чередующихся key — до 600 flush'ей по 1 origin. **Патч 3.1.**

### 2.2. `draw_cached_content_image` (1353–1364) — per-blit `SkPaint` + `drawImageRect` вне батча (эффект HIGH для no-batched-blits path, риск LOW, S)

При `no_batched_blits` (1188) каждый blit — отдельный `canvas.drawImageRect` (1362) с fresh `SkPaint` (1356). Это A/B-флаг, не production-путь, но на Moto это «медленный» режим — если A/B подтвердит порчу, production path всё равно платит per-blit при key-смене (1207–1208). **Что:** при key-смене внутри одного clip-level копить в малый Vector (≤8) и flush'ить группой — micro-batch вместо per-blit.

### 2.3. `raster_of_tile` (879–897) — `try_create_with_size` + `makeImageSnapshot` per tile per frame (эффект HIGH на tiled/replay, риск MED, M)

Каждый non-cacheable tile: аллокация surface (887), clear (891), `paint_raster` (новый `SkiaPainter`, 874 — save/restore/матрица), `makeImageSnapshot` (893), cache-add (895). На Wikipedia fast-scroll (десятки-сотни тайлов/кадр) это главный аллокационный источник. **Что:** пул surfaces по размеру (AK ObjectPool/`try_create_with_size` reuse), snapshot один раз на (key,size) не на tile. **Проверить:** `repeated_tile_raster` уже кэширует (883–884) — churn именно от cache-miss тайлов при скролле (размер меняется → новый key? нет, key тот же, size тот же — но `raster_scale`/translation меняют `raster_size` (866–868) → size в key меняется → cache-miss). **Корень: `raster_size_of` включает `translation` через `raster_scale`? нет — только `tile.size.scaled(max(tile.raster_scale,1))` (868). Translation не в size. Ок — но `raster_scale` меняется на каждый скролл-шаг → size меняется → cache churn.** Гипотеза: зафиксировать raster_scale для тайла на время кадра (в replay, не здесь).

### 2.4. `draw_vector_image_from_raster` (2008–2093) — `SkPictureRecorder`/`makeShader` per visible-rect (эффект MED-HIGH на прогреве SVG, риск MED, M)

`rasterize_whole_image` false → `raster_rect = visible_rect_in_raster_pixels` (2075) → каждый кадр новая surface (2081), clear (2088), `paint_raster` (2089), snapshot (2090). Плюс `draw_raster` lambda делает save/setMatrix(I)/restore per draw (2053–2056). **Что:** кэшировать `raster_rect` между кадрами (уже есть `vector_image_raster` cache 2060), но `visible_rect_in_raster_pixels` меняется при скролле → churn. **Патч 3.3:** стабилизировать raster-rect на (image_id, raster_scale) без per-pixel visible-rect в ключе — платить один раз за изображение, не за видимую часть.

### 2.5. `play_command(DrawTiledDecodedImageFrame)` (793–864) — `SkPictureRecorder`+`makeShader` per tile per frame (эффект MED, риск MED, M)

Каждый tiled-image: `beginRecording` (808), `drawImageRect` (813), `finishRecordingAsPicture` (820), `makeShader` (843) — **на каждый кадр**, даже когда tile не меняется. `raster_cache` не используется здесь (в отличие от `raster_of_tile`). **Что:** кэшировать `tile_picture`/`shader` по (frame_id, tile_rect, src_rect) в `DisplayListRasterCache` (новый tier, как `m_repeated_tile_rasters`). **Сложность M** (новый cache tier), эффект на повторяющихся фонах Wikipedia — высокий.

### 2.6. clip-стек: `push_clip`/`push_clip_path*`/`push_transform`/`push_layer`/`pop` — save/restore per state-change (эффект MED на tiled/replay, риск LOW-MED, S-M)

Каждый `push_*` = `canvas.save()` (2101/2110/2132/2148/2186/2198/2203), каждый `pop` = `restore()` (2289). На tiled/replay Wikipedia clip-глубина ~20–40 → 40–80 save/restore за кадр, каждый — Skia clip-stack push (не бесплатен на GPU). **Что:** батчить consecutive `push_*` без intervening draw в один save+concat-clip (replay уже даёт упорядоченный поток — слить в Rust-стороне, не здесь). Здесь — только micro: не делать `save()` когда clip-rect == device-clip (2102 можно пропустить при равенстве, как `start_canvas` 132–133). **Патч 3.4.**

### 2.7. `raster_command_type_is_cacheable` (1593–1613) — linear switch per record в replay-loop (1553–1569) (эффект LOW-MED, риск LOW, S)

Hot loop `draw_cached_raster_run` вызывает switch на каждую запись (1556). 18 case'ов — компилятор уже jump-table, но `record_type` — `u8` из байта (1555), не из enum: **`command_type >= Canvas2DFillPath` reject (1524) до switch** — ок. Микро: вынести в `constexpr` таблицу `bool cacheable[256]`, заполнять один раз — дешевле switch на горячий путь. Эффект малый, риск нулевой.

### 2.8. `m_direct_alpha` — per-fill multiply (460–461, 1630–1631) (эффект LOW, риск LOW, S)

`fill_rect` и `fill_rect_with_rounded_corners` умножают alpha каждый раз, хотя `m_direct_alpha` меняется только на `push_direct_alpha`/`pop`. Не горячее (fill не на каждый тайл). Оставить.

### 2.9. `to_skia_gradient_colors` (1003–1010) — `Vector<SkColor4f>` + `ensure_capacity` per gradient (эффект LOW, риск LOW, S)

Gradients не на горячем скролл-пути (фон/текст — solid). Пропустить.

### 2.10. `draw_cached_rounded_rect_batch` memo (1440–1463) — one-entry memo дублирует cache-lookup (эффект LOW, риск MED, S)

Memo экономит lookup при 600 quad одного key (комментарий 1439), но рассинхрон с `m_batched_blit_key` (1464–1469) — два места. Унифицировать в один flush-on-change (см. 1.3.6, 3.4).

### Ранжированный список (5–10, для отчёта владельцу)

| # | Что | Где (строки) | Эффект | Риск | Сложн |
|---|---|---|---|---|---|
| 1 | Группировать flush по (key,size) за кадр, не per-call; зарезервировать xforms/texs по размеру | 1198–1237 | HIGH (tiled/replay 600-quad батчи) | LOW | S |
| 2 | Пул surfaces для `raster_of_tile` + стабилизация raster_scale в replay | 879–897 | HIGH (Wikipedia fast-scroll churn) | MED | M |
| 3 | Кэш tier для `DrawTiledDecodedImageFrame` tile_picture/shader | 793–864 | MED-HIGH (повторяющиеся фоны) | MED | M |
| 4 | Стабилизировать `raster_rect` в `draw_vector_image_from_raster` (без per-pixel visible-rect в key) | 2040–2093 | MED (прогрев SVG, «цветные прямоугольники») | MED | M |
| 5 | Пропустить `save()` когда clip==device-clip в `push_clip` | 2095–2103 | MED (clip-стек 40–80/кадр) | LOW | S |
| 6 | `constexpr` cacheable-table вместо switch в replay-loop | 1553–1613 | LOW-MED | LOW | S |
| 7 | Micro-batch per-blit при key-смене (не 1 flush на origin) | 1207–1208, 1353–1364 | MED только no-batched path | LOW | S |
| 8 | Унифицировать memo+queue key/size flush (одно место) | 1433–1473 | LOW (будущий баг) | LOW | S |
| 9 | Per-fill direct-alpha: кэшировать продукт, не multiply каждый раз | 460–461, 1630–1631 | LOW | LOW | S |
| 10 | `draw_cached_content_image`: re-use SkPaint (stack-allocated уже) — ничего | 1353–1364 | — | — | — |

### «Сделать первыми» (минимальные патчи, 2–4)

- **P-A (S, LOW):** добавить `flush_batched_blits()` в начало `fill_rect_with_rounded_corners` (1624), `paint_scrollbar` (235), `draw_vector_image_from_raster` (перед 2046 lambda). Это закрывает три реальные дыры 1.2 — минимальный correctness-патч, отдельно от оптимизаций.
- **P-B (S, LOW):** `constexpr` cacheable-table (2.7) — нулевой риск, горячий loop.
- **P-C (S, LOW):** пропустить `canvas.save()` в `push_clip` при clip==device-clip (2.6/патч 3.4) — измеримый clip-cost на tiled/replay.
- **P-D (M, MED):** surface-pool для `raster_of_tile` (2.3) — самый большой аллокационный эффект, но менять replay-сторону (raster_scale стабилизация) — только после A/B что churn реален.

---

## 3. Конкретные патчи (unified diff snippets, топ-3–5)

> Проверять на Moto: wiki fast-scroll (порча), tenlux x500 + scroll (fps/краши), 0 крашей, LBSwap/gpuWait. Каждый патч — отдельно, с no-batched-blits A/B рядом.

### 3.1. P-A: flush в трёх пропущенных точках (correctness, минимальный)

```diff
--- a/SkiaPainter.cpp
+++ b/SkiaPainter.cpp
@@ // paint_scrollbar (235)
 void SkiaPainter::paint_scrollbar(PresentedScrollbar const& scrollbar)
 {
+    // Batched cached-content blits were queued under whatever clip/transform was current;
+    // flush before a direct canvas draw, or they land under the next state (scrollbar glitches).
+    flush_batched_blits();
     auto opacity = scrollbar.opacity;
@@ // fill_rect_with_rounded_corners (1624)
 void SkiaPainter::fill_rect_with_rounded_corners(RustFFI::ResolvedFillRectWithRoundedCorners const& fill)
 {
+    // Same invariant as fill_rect (454): direct draw must not follow queued cached blits.
+    flush_batched_blits();
     auto& canvas = surface().canvas();
@@ // draw_vector_image_from_raster (2008), inside draw_raster lambda — flush BEFORE save/setMatrix
     auto draw_raster = [&](SkImage& image, Gfx::IntRect raster_rect) {
+        flush_batched_blits();
         auto source_rect = visible_rect_in_raster_pixels.translated(-raster_rect.location());
```

**Проверка на Moto:** wiki fast-scroll с `no-batched-blits.flag` OFF (production path) — порча должна уйти без A/B-флага. Если ушла — виноваты пропущенные точки, не сам батч. Если осталась — второй кандидат (1.3.4, raster-run replay в родительскую очередь).

### 3.2. Eviction-fallback: не терять origins при cache-miss (correctness, белый лист)

```diff
@@ // flush_batched_blits (1211)
 void SkiaPainter::flush_batched_blits()
 {
     if (m_batched_blit_origins.is_empty())
         return;
     auto origins = move(m_batched_blit_origins);
     m_batched_blit_origins.clear();
     ...
     auto image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
     if (!image) {
-        return;
+        // The cache evicted the image between queue and flush (250 ms / 64 MiB). Re-rasterize
+        // the content for this key/size on demand so the batch is not silently dropped (white
+        // tiles on fast scroll). Fall back to per-origin direct blits; the queue is already empty.
+        for (auto const& origin : origins) {
+            Gfx::IntRect rect { (int)origin.x(), (int)origin.y(), size.width(), size.height() };
+            if (auto re_raster = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context))
+                draw_cached_content_image(*re_raster, rect, 1.0f);
+        }
+        return;
     }
```

**Осторожно:** re-raster per-origin в цикле — дорого; правильнее один `add_cached_content`-rebuild. Пометить как HOTFIX-если-A/B-подтвердит eviction-потерю; иначе не вносить (риск: бесконечный re-raster churn). **Сначала A/B:** `no-content-cache.flag` (1243) OFF + лог `cached_content_image` miss-count при fast-scroll — если misses коррелируют с белыми листами, патч оправдан.

### 3.3. P-B: constexpr cacheable-table (2.7)

```diff
@@ // top of file (after 1613)
+static constexpr bool s_cacheable_command[] = {
+    [DisplayListCommandType::FillPath] = true,
+    [DisplayListCommandType::StrokePath] = true,
+    ... // 18 entries, one initializer per line
+};
@@ // draw_cached_raster_run (1556)
-        if (!raster_command_type_is_cacheable(record_type)) {
+        if (record_type >= array_size(s_cacheable_command) || !s_cacheable_command[record_type]) {
```

**Проверка:** compile-time `static_assert` полноту таблицы; Moto — zero crash, fps unchanged (ожидаемо <0.5%).

### 3.4. P-C: пропустить save при clip==device-clip (2.6)

```diff
@@ // push_clip (2095)
 void SkiaPainter::push_clip(ReplayClip const& clip)
 {
     flush_batched_blits();
     auto& canvas = surface().canvas();
-    canvas.save();
-    clip_to_rounded_rect(canvas, clip.rect, clip.corner_radii, ...);
+    auto const& matrix = canvas.getTotalMatrix();
+    auto device_clip = canvas.getDeviceClipBounds();
+    auto clipped = to_skia_rect(clip.rect);
+    if (matrix.isTranslate() && clipped == device_clip) {
+        // The clip does not narrow the current device clip; skip the save/restore pair.
+        return;
+    }
+    canvas.save();
+    clip_to_rounded_rect(canvas, clip.rect, clip.corner_radii, ...);
```

**Проверка:** любой страница с overflow-clip (Wikipedia) — clip-depth в perf-stats; Moto — скролл/рендер идентичен (pixel-diff), 0 крашей. Риск: `clip.anti_aliased`/`mode==Difference` — при равенстве rect'ов разница не имеет эффекта, безопасно; но `Difference` с translate-only матрицей и равным device-clip — пустой clip-op, ок.

### 3.5. P-D (условный): surface-pool для raster_of_tile (2.3) — НЕ писать до A/B

Не даю diff: сначала B0-гейт (log-only) — счётчик `raster_of_tile` cache-miss по `raster_scale`/size за кадр при wiki fast-scroll. Если miss-rate >10% кадра и коррелирует с аллокациями — пул (AK ObjectPool по IntSize), стабилизация raster_scale в replay-стороне. Если miss-rate <2% — не трогать (риск регрессий quad-plan не оправдан).

---

## 4. Что ещё проверить из «ненаших» файлов рендера (следующие по важности)

Не читал WSL/ререpo — по именам из отчётов и коду `SkiaPainter.cpp` (вызовы, которые видно: `raster_cache()`, `m_resources.skia_backend_context`, `OpenGLContext::note_webgl_surface_sampled`, `CompositorState::submit_frame` упоминание в 526–528). Предлагаю по опыту, не как факт:

1. **`tiles.rs` (Rust replay/тайлинг)** — №1. Здесь живёт `raster_scale`/`translation` per tile (наш 2.3 churn-корень) и порядок `play_command_with_tile` (900) vs `queue_or_draw_cached_blit`. Искать: где ставится `raster_scale` при скролле (меняется ли каждый скролл-шаг → size-churn), где вызывается `flush_batched_blits` из Rust-стороны (180 — есть callback, но кто и когда его дёргает между тайлами), утечки `TileRaster` ключей, лишние `flush` на каждый тайл.
2. **`CompositorState.cpp`** — №2. В комментарии 526–528: «D2 fence v2 … ожидание в CompositorState::submit_frame / raster.flush». Искать: порядок `flush_batched_blits` vs `submit_frame` (если submit_frame идёт до flush — blits рисуются после present → порча ровно на быстром скролле), AHB-fence ожидание до/после drawAtlas (gpuWait/LBSwap — наш сигнал), `begin_frame`/`clear` здесь (наш 1.2.7 — должен быть flush при сбросе поверхности).
3. **`AndroidHardwareBufferSurface.cpp`** — №3. AHB-поверхности WebGL-канвасов (526–528), `sk_image_snapshot` (491, 507, 542) — аллокации/копии SkImage из AHB, синхронизация fence (не ждёт ли GPU readback до present — цветные блоки на прогреве могут быть AHB-racing, не только batching).
4. **`presenting/mod.rs`** — №4. Кто вызывает `raster_painter().flush_batched_blits` (180) на present-границе; порядок present vs flush последнего кадра (деструктор 123 — последний painter умирает, но кто flush'ит *последний* кадр до swap). Утечки: `m_batched_blit_origins` не сброшен между кадрами если painter живёт >1 кадра (проверить время жизни painter'а — создаётся per `paint_raster` 874, умирает в деструкторе; но top-level painter живёт кадр? — если да, очередь должна flush'иться на begin_frame, которого в файле нет).
5. **`layers.rs`** — №5. `push_layer`/`pop` баланс (2140–2208 vs 2284–2295): если replay даёт unbalanced save/restore — `restoreToCount` в flush (1237) маскирует, но `m_direct_alpha_stack` (1620/2290) рассинхронизируется → alpha-потеря на следующих blits (цветные блоки). Искать: гарантию баланса в replay, не здесь.
6. **`DisplayListRasterCache.cpp`** — №6 (уже читал .h/.cpp частично). `m_cached_contents` keyed by u64 без size (1.3.5) — `pair<u64,IntSize>`; eviction 250ms/64MiB при fast-scroll churn; `cached_content_image` const-проверка size (360) — при коллизии key+size разных контентов затирание. Искать: кто генерирует key (не в этом файле — в replay/tiles), вероятность коллизии при скролле.
7. **`SkiaBackend/DisplayList` (player/rasterizer)** — №7. `play_command_bytes` — единственный flush-вход для direct-draw (1.2.4); искать другие прямые вызовы `play_command(Draw*)` в обход `play_command_bytes` (если есть — дыра не закрыта экспериментом).
8. **`raster_cache` tier для tiled-image** — №8 (связано с 2.5): добавить `tile_picture` cache в `DisplayListRasterCache` (как `m_repeated_tile_rasters`), не в SkiaPainter.

---

## 5. Риски / чек-лист регрессий

### 5.1. Для flush-фикса (P-A + 3.2)

- **quad-plan (renderer v2, Moto 120fps):** flush в `paint_scrollbar`/`fill_rect_with_rounded_corners` не должен добавляться на hot path quad-plan (там свои `draw_cached_*` через очередь — flush пустая операция при пустой очереди, но `flush_batched_blits` делает save/restore/resetMatrix **даже когда origins пуст**? Нет — ранний return 1213–1214. Безопасно. Проверить: quad-plan fps не упал (120→≥118), 0 крашей.
- **tenlux x500 + scroll:** pixel-diff до/после P-A на фиксированном скролл-сценарии (не глазами — `screen-verify`/скриншот+hash); порча должна уйти с флагом OFF.
- **0 крашей:** `raster_of_tile` temp-surface пул не вводится в P-A (это P-D отдельно) — крашей от P-A не ожидается; деструктор 123 уже flush'ит.
- **LBSwap/gpuWait:** порядок flush vs submit_frame — НЕ менять в P-A (только точки внутри painter'а). Проверить, что gpuWait не вырос (flush не добавляет fence-ожиданий — drawAtlas без fence).
- **WebGL/canvas/video:** `play_command(DrawCanvas)` 515, `DrawVideoFrame` 566, `paint_video_only_frame` 1366 — не трогаются P-A; video-only путь не использует очередь — регрессий не должно быть. Проверить: WebGL-канвас (AHB) — `note_webgl_surface_sampled` (528) не зависит от flush.
- **скроллбар:** P-A добавляет flush в `paint_scrollbar` — самый рискованный (частые вызовы). Проверить: скроллбар не мигает/не пропадает при fast-scroll, 0 крашей.
- **landscape:** clip-стек другой (широкий device-clip) — P-C (skip save) может срезать clip при landscape-overflow; pixel-diff landscape Wikipedia.
- **память:** P-A не добавляет аллокаций (flush при пустой очереди — ранний return). 3.2 (eviction-fallback) — добавляет re-raster churn при miss; включать только если A/B подтвердит.

### 5.2. Для оптимизаций (2.x / 3.3–3.5)

- **P-B (constexpr table):** zero-risk, но `static_assert` полнота + Moto build.
- **P-C (skip save):** риск — `Difference` clip-op при равенстве rect'ов (безопасно, но проверить canvas2D `clip` с anti-alias), SVG clip-path (не `push_clip` — не затронут). Проверить: canvas2D clip-тесты, SVG-страницы.
- **P-D (surface-pool):** риск — reuse surface без clear (891 clear обязателен), memory-pool рост на разных size. Проверить: память не растёт за 5 мин скролла, 0 крашей (surface-pool thread-safety — replay однопоточный, ок), quad-plan не затронут (свой путь).
- **2.5 tile-picture cache:** риск — key (frame_id,tile_rect,src_rect) не включает `scaling_mode`/`force_dark` → stale cache при смене режима. Проверить: смена scaling_mode (0.75 raster-scale-off) не даёт битых тайлов.
- **Общее:** все оптимизации — только после A/B correctness (P-A). Порядок: P-A → tenlux wiki fast-scroll → P-B/P-C → P-D (если A/B churn).

### 5.3. Чек-лист «не выдумывать»

- Строки — по этому файлу (прочитан целиком 1–2327), `SkiaPainter.h` (1–210), `DisplayListRasterCache.h/.cpp` (частично). Git-коммиты `69e402fcdc1`/`91cef856e6d` — не проверял (нет репо в review-папке), опираюсь на код и описание lead'а.
- «Дыры» 1.2.2/1.2.3/1.2.5 — факты по коду (нет вызова flush в начале функций). Канал 1.3.4 (raster-run replay → родительская очередь) — гипотеза, помечена; требует проверки `draw_cached_rect_fill` cache-hit внутри `draw_cached_raster_run` replay-loop.
- Eviction-потеря 1.2.1/3.2 — факт по коду (1220–1221 return без fallback), симптом «белые листы» — интерпретация, помечена.
- `begin_frame`/`clear` вне файла — не читал, помечено как «проверить в CompositorState», не утверждаю.

---

## Краткий итог (3–6 строк)

Механизм lead'а подтверждён чтением всего файла: `queue_or_draw_cached_blit` копит origins, а до эксперимента flush был только в `fill_rect`/части `draw_cached_*` — эксперимент `69e402fcdc1` закрывает границы push/pop/set_matrix/play_command_bytes, и `restoreToCount` в flush корректен (не портит canvas). Но три прямые draw-точки **без flush остались**: `fill_rect_with_rounded_corners` (1624), `paint_scrollbar` (235), `draw_vector_image_from_raster→draw_raster` (2046) — это реальные дыры по коду, и второй кандидат (raster-run replay пишет cache-hit blits в родительскую очередь под temp-surface-координатами, 1.3.4) даёт ровно «растянутые/повторяющиеся строки». Плюс eviction-потеря origins без fallback (1220–1221) — «белые листы» при churn. Оптимизации ранжированы: топ — группировка flush по (key,size) за кадр (S), surface-pool+стабилизация raster_scale (M, только после A/B), кэш tier для tiled-image shader (M), стабилизация raster_rect SVG (M), skip-save при clip==device (S). Патчи P-A (3 flush-точки + eviction-fallback), P-B (constexpr table), P-C (skip save) даны diff'ами; P-D не писать до B0-гейта. Следующие файлы: tiles.rs → CompositorState.cpp → AndroidHardwareBufferSurface.cpp → presenting/mod.rs → layers.rs → DisplayListRasterCache.cpp (key u64 без size — коллизия) → SkiaBackend/DisplayList (прямые play_command в обход play_command_bytes). На Moto проверять: wiki fast-scroll (порча уходит с флагом OFF), tenlux x500/scroll fps, 0 крашей, LBSwap/gpuWait, landscape pixel-diff, память за 5 мин.