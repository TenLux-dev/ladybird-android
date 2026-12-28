# GCH4-SKIAPAINTRE-REVIEW-cloud — глубокий code-review `SkiaPainter.cpp`

- Файл: `E:\Workspace\_work\release-032\release-058\skiapainter-review\SkiaPainter.cpp` (2327 строк, 114 КБ)
- Копия: candidate-5 + эксперимент `69e402fcdc1` (flush batched cached-content blits на границах clip/transform/layer/pop/set_matrix/direct-команд + `no-batched-blits.flag`)
- Автор ревью: GigaChat 4 Ultra (Cloud.ru), субагент `gch4-skia-cloud`, делегировано от `lead`
- Метод: файл прочитан **целиком, в 4 прохода** (1–600, 601–1200, 1201–1800, 1801–2327). Все номера строк ниже — по этому файлу. Файлы `tiles.rs`/`layers.rs`/`CompositorState.cpp` и пр. **не читались** — раздел 4 помечен как «по опыту/по именам», фактов о них нет.
- Статус: ТОЛЬКО отчёт. В коде/репо/устройствах ничего не менялось.

Условные пометки:
- **[ФАКТ]** — прочитано в файле дословно.
- **[ГИПОТЕЗА]** — интерпретация, требует проверки на Moto (не подавать как факт).
- **[НЕ ЧИТАЛ]** — файл не открывался, направление поиска по опыту.

---

## 1. Корректность батчинга/кэша

### 1.1 Механизм (как задумано)

**[ФАКТ]** `queue_or_draw_cached_blit` (1179–1209):
- `no_batched_blits` (1181–1187): static-флаг из файла `/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/no-batched-blits.flag` — A/B, при котором каждый блит рисуется сразу через `draw_cached_content_image` (1190), минуя очередь.
- Если матрица translate-only (1195): при смене `m_batched_blit_key != key || m_batched_blit_size != size` (1198) → `flush_batched_blits()` (1199), затем `m_batched_blit_origins.append({ rect.x() + tx, rect.y() + ty })` (1204) — **origin считается в device-пространстве в момент постановки в очередь**, `tx/ty` берутся из `canvas.getTotalMatrix()` (1194–1197).
- Если матрица не translate (1207) → flush + прямой draw.

**[ФАКТ]** `flush_batched_blits` (1211–1238): перемещает origins, `raster_cache().cached_content_image(key, size)` (1219), строит `Vector<SkRSXform,64>`/`Vector<SkRect,64>` (1223–1230), `canvas.save()` (1234), `canvas.resetMatrix()` (1235), один `canvas.drawAtlas(image, xforms, texs, ..., kSrcOver, SkSamplingOptions(), nullptr, &paint)` (1236), `restoreToCount(save_count)` (1237).

Ключевое свойство: **origin уже device-пространство**, поэтому `resetMatrix()` при флаше корректен для *геометрии* блита. Геометрия не портится от того, что матрица поменялась между queue и flush. **Портится только CLIP** (и, реже, direct-alpha/paint): блит обязан быть отрисован под тем клипом, который был активен в момент queue. Поэтому вся суть эксперимента — flush на границах, где клип/матрица/alpha меняются. Это правильная ось фикса.

**[ФАКТ]** Кто flush'ит (сводка по всему файлу):

| Путь | Строки | flush перед работой? |
|---|---|---|
| `play_command_bytes` (вход replay-команд) | 190–208, flush 194 | ДА (все команды, включая DrawGlyphRun/DrawCanvas/DrawVideoFrame/градиенты/тени/FillPath/StrokePath/DrawRect/Ellipse/Line/FillRoundedRectRing/BackdropFilterRegion — они идут через switch 197–202) |
| `push_clip` | 2095–2103 | ДА (2099) |
| `push_clip_path` | 2105–2113 | ДА (2109) |
| `push_clip_path_bytes` | 2115–2124 | ДА (2119) |
| `push_transform` | 2126–2134 | ДА (2130) |
| `push_layer` | 2140–2208 | ДА (2144) |
| `pop` | 2284–2295 | ДА (2288) |
| `push_direct_alpha` | 1615–1622 | ДА (1619) |
| `push_device_space_plane_clip` | 2297–2311 | ДА (2301) |
| `set_matrix` | 2313–2319 | ДА (2317) |
| `fill_rect` | 452–478 | ДА (454) |
| `draw_cached_glyph_run` | 1475–1512 | ДА (1479) |
| `draw_cached_raster_run` | 1516–1591 | ДА (1520) |
| `draw_cached_rect_fill` | 1256–1291 | через queue (1265) — key/size-смена или non-translate флашит |
| `draw_cached_rounded_rect` | 1398–1431 | через queue (1408) |
| `~SkiaPainter` | 119–125 | ДА (123) |

| Путь | Строки | flush? | Класс ошибки |
|---|---|---|---|
| `fill_rect_with_rounded_corners` | 1624–1635 | **НЕТ** | прямой `canvas.drawRRect` (1634) поверх ещё не отрисованной очереди; блиты позже лягут поверх скруглённого заполнения с чужим клипом |
| `paint_scrollbar` | 235–364 | **НЕТ** | прямые drawLine/drawRRect (311–315, 334) — скроллбар рисуется ДО pending-блитов; затем блиты флашатся на следующей границе (clip/transform) уже под другим клипом → «цветные прямоугольники»/полосы поверх текста |
| `draw_composited_context` | 489–501 | **НЕТ** | прямой `drawImageRect` (500) |
| `draw_surface` | 505–513 | **НЕТ** | прямой `draw_tile_image_rect` (512) — путь копирования тайла вне replay |
| `draw_image_quad` | 1293–1351 | **НЕТ** | прямые `drawImageRect`/`drawRect` (1335, 1343, 1349); gain_map_shader-ветка тоже (1335) |
| `draw_vector_image_from_raster` → `draw_raster` | 2008–2093, lambda 2046–2057 | **НЕТ** | lambda делает `canvas.save(); canvas.setMatrix(SkMatrix::I()); drawImageRect; canvas.restore()` (2053–2056) — **смена матрицы посреди очереди без flush**. Геометрия блитов не портится (origin device-space + resetMatrix при флаше), но clip на момент флаша — не тот, что при queue, если между queue и этим вызовом был clip-переход без границы (см. 1.3) |
| `draw_cached_rounded_rect_batch` (memo-hit ветка) | 1464–1470 | key/size-флаш есть (1464), НО origin считается иначе | **см. 1.2 — origin-parity** |
| `raster_of_tile`/`paint_raster` | 871–897 | не требуется | вложенный `SkiaPainter` (874) — **свой собственный** `m_batched_blit_origins` (пустой), деструктор вложенного флашит в tile-surface, а не в родительский canvas. Родительская очередь не трогается. Корректно. |

**Вывод 1 (главный, [ФАКТ]+[ГИПОТЕЗА]):** эксперимент `69e402fcdc1` закрыл границы *состояния* (clip/transform/layer/pop/set_matrix/direct-alpha и вход `play_command_bytes`), но **не закрыл прямые рисующие пути, которые вызываются из Rust не через `play_command_bytes`**, а через отдельные callback-и в `PainterCallbacks` (152–182): `fill_rect` (167 — флашит), но `fill_rect_with_rounded_corners` (168), `paint_scrollbar` (169), `draw_composited_context` (170), `draw_surface` (173), `draw_image_quad` (177), `draw_vector_image_from_raster` (172). Это ровно тот же класс ошибки, что и расследуемый: «отложенные cached-блиты рисуются позже прямых команд и с чужим клипом». Симптом «цветные прямоугольники на прогреве» — прямое попадание: прогрев = много `draw_cached_rect_fill`/`draw_cached_rounded_rect` (попадают в очередь), затем прямой `paint_scrollbar`/`draw_image_quad` без flush → блиты флашатся на *следующей* границе (например, следующем `push_clip` начала следующего тайла) под клипом уже другого тайла → цветной блок/полоса в чужом месте.

Это **не выдумка про код, которого не читал**: отсутствие вызова `flush_batched_blits()` в телах 1624–1635, 235–364, 489–501, 505–513, 1293–1351 проверено дословно (единственный flush в этих функциях отсутствует; grep по `flush_batched_blits` в файле даёт вызовы только на 194, 454, 1190, 1207, 1211(определение), 1479, 1520, 1619, 2099, 2109, 2119, 2130, 2144, 2288, 2301, 2317).

### 1.2 Origin-parity баг в `draw_cached_rounded_rect_batch` [ГИПОТЕЗА, проверить на Moto]

**[ФАКТ]** Две ветки вычисляют origin по-разному:
- Одиночный путь (1204): `rect.x() + matrix.getTranslateX()` — живой total-matrix canvas.
- Memo-hit ветка батча (1470): `item.rect.x() + item.translate_x` — **без чтения живой матрицы**. При этом на cache-miss ветке того же батча canvas-матрица принудительно ставится в `SkM44::Translate(item.translate_x, item.translate_y)` (1454), и дальше идёт одиночный путь (1456 → 1204), где `tx == item.translate_x` — совпадает.

Расхождение: memo-hit ветка не ставит матрицу (1454 только в miss-ветке) и не читает её. Пока replay-матрица в момент батча ровно `Translate(item.translate)`, обе формулы дают одинаковый device-origin — совпадает. Но любой *дополнительный* translate поверх (вложенный `push_transform`, скролл-композиция, translate от `start_canvas` растра) даёт сдвиг ровно на `matrix.tx − item.translate_x` по каждой оси — **систематическая per-tile ошибка позиционирования, без единого flush, без краша**. Это в точности сигнатура «вертикальные полосы / растянутые / повторяющиеся строки» при быстром скролле: один ряд тайлов сдвинут на N пикселей относительно соседнего, шов виден как полоса. (Альтернатива — недостача строк — от того же сдвига, когда блит уходит за край клипа и подрезается.)

Нормальный фикс — одна формула: memo-hit ветка должна брать translate из живой матрицы (как 1204), либо обе ветки должны использовать item.translate (но тогда надо гарантировать, что canvas-матрица при одиночном пути равна item.translate — сейчас это гарантируется только принудительным setMatrix в miss-ветке, а не в общем случае). Патч P2 ниже.

### 1.3 Достаточно ли «boundary-flush» как дизайна, или нужен clip-снапшот

**[ГИПОТЕЗА]** Boundary-flush корректен тогда и только тогда, когда **всякое изменение клипа проходит через `push_clip/push_clip_path/push_layer/pop`** (все флашат). Внутри файла это так. Но:
- `draw_raster` (2053–2056) делает save/setMatrix(I)/restore — матрицу, не клип. Клип не трогает → очередь не портит (геометрия блитов device-space). Безопасно по геометрии, но **не флашит перед сменой матрицы** — если бы origin считался не в device-space, это был бы баг; сейчас — нет. Отметить как хрупкое: любой будущий queue-путь, считающий origin в local-space, сломается об этот setMatrix(I). Стоит оставить комментарий/flush.
- `draw_cached_rounded_rect_batch` cache-miss ветка (1454) `canvas.setMatrix(...)` — **без flush перед setMatrix** (1454 идёт после 1451-lookup; flush был бы только на key/size смене в 1464, которая в miss-ветке не выполняется — miss-ветка идёт через 1456, а 1464 в hit-ветке). Т.е. посреди очереди может выполниться setMatrix без flush. Опять же геометрия блитов device-space → не ломает текущую очередь, но это второй «тихий» setMatrix. Правило «перед любым setMatrix — flush» нарушено в двух местах (1454, 2054); оба сейчас безвредны из-за device-space origin, но это инвариант, который не зафиксирован комментарием и легко сломать.

**Дизайн-недостаток (важно, [ГИПОТЕЗА]):** boundary-flush на каждом `push_clip` **убивает батчинг при быстром скролле**: clip-границ много (каждый тайл/слой), очередь флашится по 1–2 origin'а за раз → `drawAtlas` с 1–2 записями ≈ дороже прямого `drawImageRect` (atlas-обвязка + resetMatrix + save/restore на каждый чих). Т.е. фикс корректности может стоить perf. Лечится не отказом от flush, а (а) порогом «1 origin → прямой draw вместо atlas» (P3), (б) ограничением роста очереди (P6: flush при `size() >= 256` — bounds memory и число вызовов), (в) НЕ флашить на `push_clip`, если новый клип **не уже** (не сужает) — но это требует сравнения clip-bounds, дороже, отложить.

Правильный «полный» дизайн (на будущее, L): при queue запоминать device-clip-bounds origin'а (или индекс группы), при флаше рисовать группами по клипу с `canvas.save(); clipRect(group_clip); drawAtlas(group); restore()`. Тогда flush нужен только на frame-границе, а не на каждом push_clip. Это и есть ответ на «достаточно ли no-batched-blits как A/B» — см. 1.5.

### 1.4 Прочие места с тем же классом ошибки (запрошенный список)

- **Матрица (translate/scale/rotate):** `set_matrix` (2313) — флашит ✔; `push_transform` (2126) — флашит ✔; `start_canvas` (127) — до любой очереди ✔. **НЕТ flush:** `draw_cached_rounded_rect_batch`→setMatrix (1454), `draw_raster`→setMatrix(I) (2054). Оба сейчас безвредны (device-space origin), но инвариант не зафиксирован.
- **clip/clipPath/clipRRect:** `push_clip` (2095, clipRect/clipRRect 2102) ✔ флашит; `push_clip_path` (2105) ✔; `push_clip_path_bytes` (2115, clipPath 2123) ✔; `push_device_space_plane_clip` (2297, setMatrix(I)+clipPath 2309-2310) ✔ флашит. Внутри прямых команд clip не меняется (нет canvas.clip* вне этих путей — проверено: clip* только в 2102, 2123, 2124, 2185/2188/2199/2207 saveLayer, 2310).
- **layer/save/restore:** `push_layer` (2140) ✔ флашит (saveLayer 2186/2188/2200/2207); `pop` (2284) ✔ флашит + restore (2289) и восстановление `m_direct_alpha` (2290–2294). **`canvas.save()` без слоя** — `draw_glyph_run` (387, save/concat/restore 387–390) — не флашит, но это *внутри* `play_command(DrawGlyphRun)`, который вызывается только через `play_command_bytes`→flush 194 ✔. `paint_scrollbar` использует `canvas` напрямую без save — тоже прямой путь без flush (см. 1.1).
- **`restoreToCount` посреди батча:** `flush_batched_blits` (1234–1237) save/restoreToCount вокруг resetMatrix — **безопасно**: restore возвращает клип/матрицу, которые были до флаша; но сам флаш происходит под *текущим* клипом — а он должен быть клипом момента queue. Boundary-flush это обеспечивает для всех clip-путей. Единственная дыра — прямые рисующие пути (1.1), где клип «момента queue» уже сменился *без* границы (потому что прямой путь сам не граница).
- **`drawAtlas` vs `drawImageRect`:** flush использует `drawAtlas` (1236) — один draw-call на группу key/size, RSXform translate-only. Корректно при device-space origin'ах. Риски: (а) `SkSamplingOptions()` = nearest — для cached-content (текст/rect/rounded) 1:1 ок, но если raster_scale != 1 (0.75 в H7!) tex-rect = size×size при origin в device-координатах растра → **масштабное несоответствие**: блит рисуется 1:1 к экрану, хотя тайл отрендерен в 0.75×. **[ГИПОТЕЗА]** Это кандидат на «растянутые строки»: `raster_size_of` (866–869) `tile.size.scaled(max(tile.raster_scale,1))` — при raster_scale<1 размер растра меньше, а `queue_or_draw_cached_blit` получает `size` от вызывающей стороны. Если вызывающая сторона передаёт `size` = размер *тайла* (не растра) и rect = device-rect, то tex (size) и dst (rect) расходятся → растяжение. Проверить, кто зовёт queue с каким size при raster_scale 0.75 (H7 исключён из расследования, но сам путь в коде остался).
- **paint/alpha/blend:** `m_direct_alpha` применяется в `fill_rect` (460–461) и `fill_rect_with_rounded_corners` (1630–1631) **до** queue — нет, queue-path (draw_cached_rect_fill) рисует через `draw_cached_content_image` с opacity 1.0 (1288/1289) — direct-alpha уже применён к surface-рисунку? Нет: `draw_cached_rect_fill` при hit зовёт queue (1265) с opacity 1.0 — а `m_direct_alpha < 1` НЕ применяется к блиту! **[ГИПОТЕЗА]** Прямой alpha стек (push_direct_alpha, 1615) влияет на прямые fill (460), но queue-путь (1265, 1408) и memo-hit батч (1464–1470) **не применяют m_direct_alpha к отрисованному блиту** — при флаше paint всегда kSrcOver/alpha 1.0 (1231–1232, 1356–1359 применяется только в draw_cached_content_image). Т.е. под полупрозрачным direct-alpha слоем cached-блиты рисуются fully-opaque. Это не «порча», но видимый артефакт (ярче/темнее полоса под fade-слоем). Стоит проверить на fade-анимации thumb/scrollbar.
- **`m_batched_blit_key/size`:** смена key/size флашит (1198) ✔; memo-ветка батча сверяет key/size (1464) ✔. Но **нет flush при смене clip**, как обсуждалось — теперь boundary-flush закрывает (push_clip флашит), но прямой путь — нет.
- **memo/`m_cached_content`:** one-entry memo в батче (1440–1462) — ок по замыслу (600 quads одного shape → один lookup). Двойной lookup на miss в `draw_cached_raster_run` (1533 + 1581) — см. 2/P5.
- **`flush_batched_blits` при деструкторе** (123) ✔; **при `clear`/`begin_frame`** — в этом файле нет ни `clear` (кроме `raster_of_tile` 891 и `paint_video_only_frame` 1372 — это surface.clear, не очередь), ни `begin_frame`. **[НЕ ЧИТАЛ]** `begin_frame`/`clear` живут вне этого файла (вероятно SkiaPainter.h / rasterizer / CompositorState). Обязательно проверить: флашится ли очередь в начале кадра (иначе остаток прошлого кадра доносится в следующий — «повторяющиеся строки» между кадрами). Это третий кандидат на «повторяющиеся строки из прошлого кадра».
- **Сброс canvas-стейта посреди батча:** `start_canvas` (127–135) — только в конструкторе, до очереди ✔. Внутри жизни: только два setMatrix из 1.4 + `flush_batched_blits` сам resetMatrix (1235) в save/restore-обёртке ✔.
- **Правильный ли flush в push_*/pop/play_command_bytes/DrawGlyphRun:** push_* / pop / play_command_bytes — да (таблица выше). **DrawGlyphRun (402) — НЕ флашит сам**, но вызывается только из `play_command_bytes` (switch 197–202), а тот флашит на входе (194) ✔. Дыра — НЕ `DrawGlyphRun`, а прямые callback-и (1.1).

### 1.5 Достаточно ли `no-batched-blits` как A/B

**Нет, одного флага недостаточно.** **[ФАКТ]** флаг (1181–1187) полностью выключает очередь: каждый блит рисуется сразу в `queue_or_draw_cached_blit` (1188–1191). Положительный результат («порча исчезла») доказывает только «очередь виновата», но **не различает три разных дефекта**:
1. пропущенные flush на прямых путях (1.1) — реальные, найдены;
2. origin-parity в memo-hit ветке батча (1.2) — при выключенной очереди ветка 1464–1470 вообще не выполняется (memo-hit идёт в 1464 только при непустой очереди... нет: 1464 `if (!m_batched_blit_origins.is_empty() && ...)` — при no-batched-blits очередь всегда пуста → memo-hit ветка не флашит и не добавляет origin, а `draw_cached_rounded_rect` (1408) идёт в queue → 1188 → прямой draw). Т.е. **флаг маскирует и origin-parity тоже** — положительный результат не доказывает, что это flush-баг;
3. clip-снапшот/сброс очереди в `begin_frame` (1.4) — флаг тоже маскирует.

Чистый A/B-план (для Moto):
- **A0**: текущий код + `no-batched-blits.flag` → исчезло? (да = очередь в игре).
- **A1**: вернуть очередь, применить только P1 (flush на прямых путях) → исчезло? (да = дефект #1).
- **A2**: A1 + P2 (origin-parity) → исчезло? (да = дефект #2, A1 недостаточен).
- **A3**: A2 + flush в `begin_frame` (если найдётся вне файла) → «повторяющиеся строки между кадрами» (дефект #3).
- Держать `no-batched-blits` как аварийный рубильник, но не как диагноз.

---

## 2. Производительность/ускорение (tiled/replay, и quad-plan где применимо)

Горячее в порядке стоимости на кадр (tiled/replay — основной путь rv2off на G57, 9.56 мс/58 fps tenlux; quad-plan 120 fps Moto).

### Ранжированный список (8 пунктов: что, где, эффект, риск, сложность)

**O1. Прямые пути без flush → «случайный» порядок draw = лишний churn + баг. (P1)**
Строки: 1624–1635, 235–364, 489–501, 505–513, 1293–1351, 2046–2057.
Эффект: не perf-выигрыш, а *устранение недетерминированного порядка* (блиты поверх текста/скроллбара) — первопричина расследования. На perf: очередь флашится чаще (ближе к моменту queue) → меньше пиковый размер очереди, меньше «догоняющих» atlas-вызовов в конце кадра.
Риск: L по числу мест, но механическая правка (один вызов в начале каждой функции); регрессии только в порядке отрисовки (пиксель-тест).
Сложность: M (6–8 точек, нужен внимательный проход по всем callback-веткам).

**O2. drawAtlas с 1–2 origin'ами дороже прямого drawImageRect. (P3)**
Строки: 1211–1238 (flush), 1198 (key/size-смена), границы push_* (2099–2317).
Эффект: при boundary-flush (O1 фикс) флашей становится много и каждый — 1–2 блита; `drawAtlas` + `save/restoreToCount/resetMatrix` + 2 vector-аллокации ≈ 3–5× дороже одного `drawImageRect`. Порог `origins.size() == 1 → draw_cached_content_image` (а size==0 уже отсечено 1213). Для 2–4 — тоже можно прямой цикл, но atlas начинает окупаться ~≥8. Конфигурируемый порог `--batched-blits-min-atlas` (дефолт 8).
Риск: S/M; при пороге 8 поведение идентично (тот же kSrcOver, те же пиксели), только число draw-calls. Проверить: 120fps Moto не проседает на scroll (draw-call count), tenlux x500.
Сложность: S (одно ветвление в flush).

**O3. Аллокации в flush: `Vector<SkRSXform,64>`/`Vector<SkRect,64>` на каждый флаш. (P4)**
Строки: 1223–1230.
Эффект: при 100+ флашах/кадр (быстрый скролл, boundary-flush) — 200+ heap-аллокаций/кадр. Сделать членами класса `m_flush_xforms`/`m_flush_texs`, `clear()` после флаша (данные живут до следующего флаша — содержимое не используется). Выигрыш на G57 (heap, 58fps→ближе к 60), на Moto меньше.
Риск: S (состояние между флашами; `move(origins)` уже опустошает очередь — не путать).
Сложность: S.

**O4. `canvas.getTotalMatrix()` на каждый queue (1194). (P4')**
Эффект: queue зовётся на каждый cached-блит (текст/rect) — при 600 quads/кадр 600 getTotalMatrix. Заменить на член `m_queue_tx/m_queue_ty`, обновляемый на каждой границе (push_transform/set_matrix/pop/start_canvas — все и так флашат; после flush можно не обновлять, т.к. flush не меняет матрицу... flush делает resetMatrix внутри save/restore — матрица восстанавливается, член не сбивается). Убирает syscall-обвязку Skia на hot path.
Риск: M (инвариант «член == реальная матрица в момент queue» — легко сломать будущим прямым setMatrix; обе точки 1454/2054 должны обновлять член или флашить). Связать с 1.4.
Сложность: S.

**O5. Двойной cache-lookup на miss в `draw_cached_raster_run`. (P5)**
Строки: 1533 (`cached_image` lookup) → 1580 (`add_cached_content`) → 1581 (второй `cached_content_image` lookup) → 1582–1590.
Эффект: на каждом *miss* (а miss — это и есть дорогой путь: rasterize только что сделан) второй lookup повторяет хэш/таймстемп/eviction-обвязку DisplayListRasterCache. Тривиально: после 1580 `blit_image` == тот же `image` (snapshot), использовать его; lookup нужен только при hit (1534). Минор, но miss-путь — горячий при скролле (новые тайлы).
Риск: S (пиксельно идентично; только меньше работы в кэше).
Сложность: S.

**O6. `raster_of_tile` (879–897): surface-аллокация + makeImageSnapshot на каждый non-cacheable тайл; cache-hit только для `tile.cacheable`.**
Эффект: для Wikipedia (много мелких тайлов фона) — если `cacheable` false или кэш не попадает (ключ = tile.key+raster_size; при скролле key тот же, raster_size тот же → hit должен быть). Если hit есть — 883 early-return. Значит горячее — *промахи*: либо `record_spans=None` уже исключён (H3), либо ключ не учитывает *содержимое* (scroll-независимый ключ при том же содержимом — ок), либо кэш мал и evict'ится. **[НЕ ЧИТАЛ]** DisplayListRasterCache: политика eviction, cap, ключ (key+size без device-clip — ок). Направление: проверить hit-rate счётчиком (cache hit/miss в perf-stats), а не глазом.
Риск: — (анализ).
Сложность: M (если менять eviction/размер).

**O7. `draw_vector_image_from_raster` (2008–2093): per-paint вывод `getTotalMatrix`/`mapRect`/`RectToRect`/`invert` (2012–2034) + на miss — surface + `paint_raster` вложенным painter'ом + snapshot (2081–2091).**
Эффект: SVG-иконки при скролле — каждый новый visible-rect → miss → полный re-raster (`rasterize_whole_image` после первого paint — 2071, cap 16 MiB/16384). На быстром скролле Wikipedia (много SVG-иконок в DOM) это видимый churn. Проверить hit-rate `vector_image_raster` (2060); кэшировать placement (device-rect+inverse) по (vector_image_id, raster_scale, visible_rect_hash) — не в этом файле.
Риск: M (пиксельная идентичность при hit).
Сложность: M/L.

**O8. `raster_perf_stats_enabled()` (68–72): `FileSystem::exists` на каждый вызов `log_raster_timing` (74) — syscall при каждом snapshot/draw-логе (544–547, 559–562).**
Эффект: мелочь, но лог зовётся на каждый DrawCanvas/snapshot при включённом флаге; поднять `static bool` из функции (вычислить один раз при старте) или гейтить размер вектора до вызова функции. Сейчас `static bool enabled` уже static — но инициализируется при первом вызове *с* `FileSystem::exists`; после первого вызова — только чтение. Реальный cost — первый кадр с логом. Низкий приоритет.
Риск: S.
Сложность: S.

Не попали в топ (второстепенно): градиентные `Vector<SkColor4f>` per paint (1003–1009, 1943) — повторяющиеся selection-highlight градиенты можно мемоизировать по (colors,positions) хэшу (L, низкий выигрыш); `paint_style_to_skia_paint` pattern `makeShader` per paint (1799) — мало паттернов; `clip_path` memo (2112) — уже мемо по path_identity (ок, проверить eviction в [НЕ ЧИТАЛ] DisplayListRasterCache).

### «Сделать первыми» (минимальные патчи, 2–4)
1. **P1** — flush на прямых путях (6 точек). Корректность > perf. Механический, но требует пиксель-проверки.
2. **P3** — порог atlas (size==1 → прямой draw; дефолт ≥8). Чистый win на boundary-flush, ноль риска.
3. **P4** — члены-векторы flush + `m_queue_tx/ty`. S, убирает аллокации hot-path.
4. **P5** — убрать второй lookup на miss. S, одна строка.
(P2 — origin-parity — это корректность, не perf; делать вместе с P1, тест A2.)

---

## 3. Конкретные патчи (unified-diff snippets, по строкам этого файла)

> Применять только после A0 (no-batched-blits baseline на Moto: wiki fast-scroll, tenlux x500/scroll, 0 крашей, LBSwap/gpuWait). Все диффы — порядок отрисовки, пиксель-чувствительны.

### P1. flush на прямых путях

```diff
--- a/SkiaPainter.cpp
+++ b/SkiaPainter.cpp
@@ fill_rect_with_rounded_corners (1624)
 void SkiaPainter::fill_rect_with_rounded_corners(RustFFI::ResolvedFillRectWithRoundedCorners const& fill)
 {
+    // Batched cached-content blits were queued under whatever clip/transform/direct-alpha was
+    // current when they were queued; flush them before a direct command draws.
+    flush_batched_blits();
     auto& canvas = surface().canvas();
@@ paint_scrollbar (235)
 void SkiaPainter::paint_scrollbar(PresentedScrollbar const& scrollbar)
 {
+    flush_batched_blits();
     auto opacity = scrollbar.opacity;
@@ draw_composited_context (489)
 void SkiaPainter::draw_composited_context(RustFFI::CompositedContextDraw const& command)
 {
+    flush_batched_blits();
     auto image = static_cast<Gfx::PaintingSurface*>(command.surface)->sk_image_snapshot<sk_sp<SkImage>>();
@@ draw_surface (505)
 void SkiaPainter::draw_surface(RustFFI::SurfaceDraw const& draw)
 {
+    flush_batched_blits();
     auto image = static_cast<Gfx::PaintingSurface*>(draw.surface)->sk_image_snapshot<sk_sp<SkImage>>();
@@ draw_image_quad (1293)
 bool SkiaPainter::draw_image_quad(u64 frame_id, bool has_src, ...)
 {
+    flush_batched_blits();
     if (m_resources.image_frames == nullptr)
@@ draw_vector_image_from_raster lambda (2046)
     auto draw_raster = [&](SkImage& image, Gfx::IntRect raster_rect) {
+        // Device-space origins make the queued blit geometry matrix-independent, but the queue
+        // must still be drawn under the clip that was current at queue time.
+        flush_batched_blits();
         auto source_rect = ...
         canvas.save();
         canvas.setMatrix(SkMatrix::I());
```

Плюс комментарий-инвариант у `queue_or_draw_cached_blit` (1179): «origins are recorded in device space; every canvas clip/matrix/direct-alpha change must flush before it takes effect; direct draw paths must flush before drawing (see fill_rect_with_rounded_corners/paint_scrollbar/...)».

### P2. origin-parity в memo-hit ветке батча

```diff
@@ draw_cached_rounded_rect_batch (1464)
         if (!m_batched_blit_origins.is_empty() && (m_batched_blit_key != memo_key || m_batched_blit_size != memo_size))
             flush_batched_blits();
+        // Mirror queue_or_draw_cached_blit's device-space origin math (line 1204): the live
+        // canvas translate, not item.translate_x — the two paths must agree under any extra
+        // translate (nested push_transform, scroll composition).
+        auto const& matrix = canvas.getTotalMatrix();
+        float tx = matrix.getTranslateX();
+        float ty = matrix.getTranslateY();
         if (m_batched_blit_origins.is_empty()) {
             m_batched_blit_key = memo_key;
             m_batched_blit_size = memo_size;
         }
-        m_batched_blit_origins.append(Gfx::FloatPoint { item.rect.x() + item.translate_x, item.rect.y() + item.translate_y });
+        m_batched_blit_origins.append(Gfx::FloatPoint { item.rect.x() + tx, item.rect.y() + ty });
```

Проверка на Moto (A2): при A1 фикс порчи остался → origin-parity был виноват; при A1 порча ушла → P2 всё равно влить (симметрия, страховка от вложенных translate), но не ждать эффекта.

### P3. порог atlas в flush

```diff
@@ flush_batched_blits (1211)
 void SkiaPainter::flush_batched_blits()
 {
     if (m_batched_blit_origins.is_empty())
         return;
+    if (m_batched_blit_origins.size() == 1) {
+        auto origin = m_batched_blit_origins.first();
+        m_batched_blit_origins.clear();
+        auto image = raster_cache().cached_content_image(m_batched_blit_key, m_batched_blit_size, m_resources.skia_backend_context);
+        if (image) {
+            Gfx::IntRect rect { static_cast<int>(origin.x()), static_cast<int>(origin.y()), m_batched_blit_size.width(), m_batched_blit_size.height() };
+            draw_cached_content_image(*image, rect, 1.0f);
+        }
+        m_batched_blit_key = 0;
+        return;
+    }
     auto origins = move(m_batched_blit_origins);
```

(Порог >1 — конфиг после измерений; 1 — безусловный win: atlas на одном блите не имеет смысла.)

### P4. zero-alloc flush + кэш translate

```diff
 (в классе: SkiaPainter.h — [НЕ ЧИТАЛ], декларация членов)
+    Vector<SkRSXform, 64> m_flush_xforms;
+    Vector<SkRect, 64> m_flush_texs;
+    float m_queue_translate_x { 0 };
+    float m_queue_translate_y { 0 };
@@ flush_batched_blits (1223)
-    Vector<SkRSXform, 64> xforms;
-    Vector<SkRect, 64> texs;
-    xforms.ensure_capacity(origins.size());
-    texs.ensure_capacity(origins.size());
+    m_flush_xforms.clear();
+    m_flush_texs.clear();
+    m_flush_xforms.ensure_capacity(origins.size());
+    m_flush_texs.ensure_capacity(origins.size());
     for (auto const& origin : origins) {
-        xforms.unchecked_append(SkRSXform::Make(1, 0, origin.x(), origin.y()));
-        texs.unchecked_append(tex);
+        m_flush_xforms.unchecked_append(SkRSXform::Make(1, 0, origin.x(), origin.y()));
+        m_flush_texs.unchecked_append(tex);
     }
     ...
-    canvas.drawAtlas(image.get(), SkSpan<const SkRSXform>(xforms.data(), xforms.size()), SkSpan<const SkRect>(texs.data(), texs.size()), ...);
+    canvas.drawAtlas(image.get(), SkSpan<const SkRSXform>(m_flush_xforms.data(), m_flush_xforms.size()), SkSpan<const SkRect>(m_flush_texs.data(), m_flush_texs.size()), ...);
@@ queue_or_draw_cached_blit (1194)
-    auto const matrix = canvas.getTotalMatrix();
-    if (matrix.isTranslate()) {
-        auto tx = matrix.getTranslateX();
-        auto ty = matrix.getTranslateY();
+    if (m_current_matrix_is_translate) {   // обновляется на границах (push_transform/set_matrix/pop/start_canvas) после flush
+        auto tx = m_queue_translate_x;
+        auto ty = m_queue_translate_y;
```

(Член-флаг `m_current_matrix_is_translate` — чтобы не звать getTotalMatrix на hot path; обновлять в 2132, 2318, 2289, 129 — все уже флашат перед сменой. Точка 1454 и 2054 обязаны либо флашить, либо обновлять член — связать с P1: 2054 уже флашит после P1; 1454 — добавить flush или обновление члена.)

### P5. убрать второй lookup на miss

```diff
@@ draw_cached_raster_run (1580)
     raster_cache().add_cached_content(key, size, m_resources.skia_backend_context, image);
-    auto blit_image = raster_cache().cached_content_image(key, size, m_resources.skia_backend_context);
-    if (!blit_image)
-        return draw_cached_content_image(*image, rect, clamped_opacity);
-    if (opaque_enough) {
-        queue_or_draw_cached_blit(key, size, rect, blit_image);
+    if (opaque_enough) {
+        queue_or_draw_cached_blit(key, size, rect, image);
         return true;
     }
-    return draw_cached_content_image(*blit_image, rect, clamped_opacity);
+    return draw_cached_content_image(*image, rect, clamped_opacity);
```

(1286–1288 в `draw_cached_rect_fill` и 1426–1428 в `draw_cached_rounded_rect` — та же пара «add затем lookup»; та же правка, по одной строке на место.)

### P6. потолок очереди (bounds memory + число флашей)

```diff
@@ queue_or_draw_cached_blit (1204)
         m_batched_blit_origins.append(Gfx::FloatPoint { rect.x() + tx, rect.y() + ty });
+        if (m_batched_blit_origins.size() >= 256)
+            flush_batched_blits();
     return;
```

(256 — произвол первого приближения; на Moto подобрать по wiki fast-scroll: число atlas-call/кадр vs память. Вместе с P3 это даёт «много мелких флашей по 1 origin → прямой draw», т.е. очередь никогда не копит тысячи записей при скролле без границ.)

---

## 4. Что ещё проверить из «ненаших» файлов рендера [НЕ ЧИТАЛ — по опыту/по именам из отчётов]

Порядок важности (первый — самый вероятный источник «повторяющихся строк между кадрами»):

1. **`tiles.rs`** (Rust tile cache / replay driver). Искать: (а) *когда вызывается `begin_frame`/`clear` относительно `~SkiaPainter`* — если между кадрами очередь не флашится (наш 1.4, в файле нет begin_frame), блиты прошлого кадра доносятся в следующий — «повторяющиеся строки». (б) Ключи тайла: включает ли `tile.key` scroll-offset-квантование/banding и `raster_scale`; ключ без offset при том же содержимом — hit (правильно), но *stale-serving*: если содержимое тайла изменилось (анимация цвета, скролл-независимый кэш), а кэш отдан по старому key → «повторяющаяся строка из прошлого кадра». (в) `record_spans=None` уже исключён (H3) — перепроверить, что именно исключили: сам флаг или весь путь записи spans (в коде 1516–1576 replay-loop читает record_bytes — если spans не пишутся, replay-loop не при чём). (г) Вызывает ли replay-driver прямые callback-и (`fill_rect_with_rounded_corners`, `paint_scrollbar`, `draw_surface`) в том же кадре, где есть cached-блиты — это наш P1, но подтверждать надо тут: если драйвер НЕ зовёт эти пути во время tiled-реплея, приоритет P1 ниже.

2. **`layers.rs`** — `layer_update_of_stack` fast-path (28.12 finding: quad-plan не считает tile keying → stale=full из пустого пула было ложным диагнозом). Искать: (а) считает ли fast-path *clip-bounds* при отсечении тайла (если клип сужен, а tile отрисован старым — полоса); (б) damage/`rects_painted_straight` для tiled-пути (не только quad-plan); (в) не путает ли `draws_reaching_into` слой и тайл при pop (наш flush на pop 2288 — проверить, что pop в Rust зовётся ровно один раз на каждый push_layer, иначе flush на pop флашит не ту очередь... flush не зависит от баланса, он просто рисует — но restore (2289) обязан балансировать save: если pop без push — restore падаёт/лишний restore на *следующем* кадре. Проверить парность push/pop в драйвере.)

3. **`CompositorState.cpp`** — `submit_frame`/`raster.flush`, fence/синхронизация (D2 AHB fence 526–528 note в DrawCanvas). Искать: (а) не флашится ли Skia *после* present (очередь, флашенная в деструкторе, vs submit — порядок); (б) `with_tile_border`/clip (1.4: border расширяет clip — если border применяется после queue cached-блита без границы, блит подрезается border'ом → «полоса» ровно в 1 px на шве тайла — очень похоже на симптом!). (в) `draws_reaching_into` для AHB-поверхностей.

4. **`AndroidHardwareBufferSurface.cpp`** — даже при исключённых H1–H7: (а) `scoped_write_pin`/AHB close/open lifecycles — не делает ли open/close `canvas.restoreToCount` между queue и flush (наш 1.3: restoreToCount посреди очереди безопасен только внутри flush-обёртки); (б) порядок EGL fence vs flush_batched_blits (флаш рисует в *сurface* — если AHB уже unlocked/переиспользован, блит в чужой буфер → «цветной блок» в случайном месте — это НЕ клип-баг, а use-after-unlock, и симптом «цветные прямоугольники на прогреве» подходит: прогрев = быстрое переиспользование spare/held-пула). Проверить: есть ли между queue (1204) и flush (1211) точка, где surface может быть unlock'нута (спare-пул). Это H-вариант, не исключённый ранее: H8 «AHB unlock между queue и flush».

5. **`presenting/mod.rs`** — present scheduling, LBSwap/gpuWait, frame pacing. Искать: (а) не вызывает ли present `SkiaPainter`-деструктор/`begin_frame` *между* replay-командами одного кадра (если кадр режется на несколько painter'ов — очередь одного флашится в деструкторе посреди кадра другого → блиты в чужом surface! Это объясняет «блиты с чужим клипом» буквально: клип *чужого surface*.); (б) gpuWait порядок vs flush.

6. **`SkiaBackend/DisplayListRasterCache`** (DisplayListRasterCache.h/cpp) — `cached_content_image`/`add_cached_content`: (а) eviction-политика и cap (O6: miss-churn при скролле); (б) ключ `cached_content` = key+size — без raster_scale/clip (ок для 1:1, но при raster_scale 0.75 tex=size, а отрисован в 0.75 — растяжение, см. 1.4 drawAtlas-абзац); (в) `clip_path` memo eviction; (г) `vector_image_raster` hit-rate (O7); (д) `text_blob` key (font_id+scale+smoothing+lcd) — LCD vs non-LCD блит не должен переиспользоваться (1.4 paint/alpha).

7. **`SkiaPainter.h`** — члены `m_batched_blit_origins/key/size`, `m_direct_alpha_stack`, `m_opaque_text_background`, `m_surface`; **`begin_frame`/`clear`/`end_painting`** — где живут, флашят ли очередь (1.4 — главный открытый вопрос для «повторяющихся строк»); деструктор (119) флашит — а `begin_frame`?

8. **`SkiaUtils.cpp`/`Gfx::draw_tile_image_rect`** (512) — `draw_surface` путь: не батчится, на каждый тайл отдельный drawImageRect; при rv2off-скролле — кандидат на 9.56 мс (не очередь, а сам путь). Искать: mipmap при minification (670–677 есть только в DrawScaledDecodedImageFrame), sampling по умолчанию (512 — `draw_tile_image_rect`, дефолт в Gfx), `kStrict_SrcRectConstraint`.

---

## 5. Риски / чек-лист регрессий (для фикса flush + оптимизаций)

### Корректность (обязательно до мержа)
- [ ] **A0/A1/A2/A3 на Moto** (wiki fast-scroll 30 с, tenlux x500 + scroll, 0 крашей). A0: `no-batched-blits.flag` — чистая база; A1: +P1; A2: +P2; A3: +flush в begin_frame (если найдётся). Без A0 «исчезло» не доказывает ничего (1.5).
- [ ] Пиксель-равенство (до/после P1) на: quad-plan статичная страница, tenlux release rv2off, Wikipedia Main Page (tiled), страница с SVG-иконками (draw_raster путь 2046), страница с видео (draw_image_quad 1293, paint_video_only_frame 1366), WebGL (DrawCanvas 515 + AHB fence note 526–528), canvas 2D (play_command_bytes 190 путь — уже флашит, регрессия маловероятна), скроллбар (paint_scrollbar — теперь флашит ДО отрисовки: порядок скроллбар→блиты меняется, проверить на тёмной теме: thumb не должен «всплывать» над блитом текста — раньше рисовался до блита, теперь после? НЕТ: flush рисует блиты *немедленно*, затем прямой draw — т.е. блиты уходят ПОД прямой draw, как и задумано (блиты = cached content «раньше в кадре»). Это и есть фикс порядка.)
- [ ] Fade/alpha: direct-alpha слой над cached-блитом (1.4 paint/alpha) — после P1 блит рисуется при queue-time alpha (1.0), НЕ при flush-time alpha. Проверить fade-анимацию (scrollbar opacity 286, layer opacity 2155) — не должно быть «яркой полосы» под fade. Если есть — нужен alpha в queue (позже, L).
- [ ] 0 крашей: `flush_batched_blits` при пустой очереди (1213 guard) — ок; P3 size==1 ветка: `m_batched_blit_key=0` после — следующая key/size-смена (1198) сравнит с 0 — ок (key=0 валиден? если key может быть 0 — sentinel выбрать `None`/`Optional<u64>`).
- [ ] `restoreToCount` баланс: P1-флаши в прямых путях не должны оставлять лишний save (flush сам save/restore — баланс сохранён). Проверить save-count на frame (Moto: `canvas.getSaveCount()` до/после кадра).

### Perf (Moto 120fps / G57 tenlux x500, 9.56→<8.5 мс цель-ориентир)
- [ ] P3 (порог atlas): число draw-calls/кадр до/после (perf-stats флаг уже есть — 68–84; добавить счётчик флашей/origin'ов в flush: `s_flush_counts` по аналогии с 544–562).
- [ ] P4: аллокации/кадр (Android Studio profiler, heap churn на scroll vs статика).
- [ ] P6 (потолок 256): пиковый размер очереди/кадр был/стал (логировать в 1234 ветку max).
- [ ] Не вернуть батчинг к «1 drawAtlas на каждый блит»: boundary-flush + порог 1 = по сути выключенная очередь в худшем случае (много границ × 1 блит). Мерить: если среднее origins/flush < 4 после P1 — батчинг мёртв, переходить к clip-групповому дизайну (1.3, L) вместо boundary-flush. Это решение по данным, не сейчас.

### Сценарии (каждый: wiki fast-scroll + tenlux x500/scroll + 0 крашей + LBSwap/gpuWait)
- [ ] quad-plan (Moto 120fps): P1 не должен менять порядок (там границ мало, прямые пути редки) — статичный скриншот до/после.
- [ ] tiled/replay rv2off (G57): основной — полосы/растянутые строки/пропуски/белые листы/цветные прямоугольники на прогреве.
- [ ] scroll (плавный, резкий, flick): «повторяющиеся строки из прошлого кадра» (A3/begin_frame + tiles.rs stale-serving + presenting 5a).
- [ ] WebGL (AHB fence vs flush порядок — 4б, H8 use-after-unlock).
- [ ] video (PiP: `paint_video_only_frame` 1366 — свой painter? своя очередь? surface.clear 1372 не флашит очередь — если это ТОТ ЖЕ painter, что и основной кадр — блиты кадра флашатся в PiP-surface → цветной блок в PiP! Проверить, кто зовёт paint_video_only_frame и с каким `this`.)
- [ ] canvas 2D (play_command_bytes путь — уже boundary-flush, регрессий не ждём).
- [ ] landscape (clip-bounds на повороте: `start_canvas` 130–133 clipIRect — до очереди, ок).
- [ ] память: P6 потолок + P4 члены (не растут ли векторы между флашами; clear после каждого флаша).
- [ ] `no-batched-blits` A/B остаётся рубильником для Moto-диагностики (не удалять).

### Открытые вопросы (владельцу/lead, до кода)
1. Где живёт `begin_frame`/`clear` для SkiaPainter (в файле нет)? Флашится ли очередь в начале кадра — главный кандидат на «повторяющиеся строки между кадрами» (1.4).
2. Вызывает ли Rust-драйвер `fill_rect_with_rounded_corners`/`paint_scrollbar`/`draw_surface`/`draw_image_quad` внутри tiled-реплея того же кадра, где есть cached-блиты? (Если нет — P1 приоритет ниже, но 1454/2054 остаются.)
3. `queue_or_draw_cached_blit` вызывается при `raster_scale` 0.75 с каким `size` — тайла или растра? (1.4 drawAtlas: tex=size vs dst=rect — растяжение при 0.75.)
4. `paint_video_only_frame` — тот же `SkiaPainter`, что основной кадр, или свой? (5, video-сценарий.)
5. Парность push/pop в драйвере (2б — restore баланс).

---

## Итог ревью (для сводки lead'у, 6 строк)

1. Механизм подтверждён дословным чтением всего файла: flush стоит на всех границах состояния (push_clip/path/transform/layer/pop/set_matrix/direct_alpha и входе play_command_bytes — строки 194, 2099–2317) и в деструкторе (123), но **не стоит на прямых рисующих callback-путях**: `fill_rect_with_rounded_corners` (1624), `paint_scrollbar` (235), `draw_composited_context` (489), `draw_surface` (505), `draw_image_quad` (1293), `draw_raster` lambda (2046–2057) — это ровно класс «блиты позже прямых команд с чужим клипом», симптом «цветные прямоугольники на прогреве». DrawGlyphRun сам не флашит, но вызывается только через play_command_bytes (194) — дыры там нет.
2. Найден второй дефект того же класса: **origin-parity в memo-hit ветке `draw_cached_rounded_rect_batch`** (1470 считает `item.translate_x`, одиночный путь 1204 — живой matrix.tx) — систематический per-tile сдвиг при вложенном translate, без краша, в точности сигнатура «вертикальные полосы/растянутые строки». И третий открытый кандидат: **в файле нет `begin_frame`/`clear` — если очередь не флашится в начале кадра, блиты прошлого кадра доносятся в следующий («повторяющиеся строки»)**; проверить SkiaPainter.h/CompositorState.
3. `no-batched-blits` как единственный A/B **недостаточен**: флаг маскирует и flush-дыры, и origin-parity (memo-hit ветка при пустой очереди не выполняется). Чистый план A0→A1(P1)→A2(P2)→A3(begin_frame) на Moto.
4. Perf-топ: P1 (корректность, L), P3 порог atlas 1→прямой draw (S, boundary-flush иначе убивает батчинг — мерить среднее origins/flush, при <4 переходить к clip-групповому дизайну 1.3), P4 zero-alloc flush + кэш translate (S), P5 второй lookup на miss (S), P6 потолок очереди 256 (S, память+число флашей), O6/O7 кэш hit-rate (DisplayListRasterCache, [НЕ ЧИТАЛ]). Плюс кандидат H8: AHB unlock между queue и flush (use-after-unlock → «цветной блок в случайном месте») — проверить в AndroidHardwareBufferSurface/presenting, не исключён ранее.
5. Риски: порядок «блиты ПОД прямым draw» после P1 (пиксель-проверка fade/скроллбар/тёмная тема), alpha в queue не применяется (1.4, яркая полоса под fade — L позже), 1454/2054 тихие setMatrix (связать с P4-инвариантом), video/PiP «блиты в чужом surface» если paint_video_only_frame делит `this`, WebGL fence vs flush, парность push/pop.
6. Всё — только отчёт; в коде/репо/устройствах ничего не менялось. Диффы P1–P6 в разделе 3 (по строкам этого файла), чек-лист регрессий в разделе 5, открытые вопросы — 5 пунктов владельцу.

---
*Примечание: раздел 4 — направления по именам из отчётов/кода (tiles.rs, layers.rs, CompositorState.cpp, AndroidHardwareBufferSurface.cpp, presenting/mod.rs, DisplayListRasterCache, SkiaPainter.h, SkiaUtils.cpp); сами файлы не открывались, факты о них не утверждаются.*