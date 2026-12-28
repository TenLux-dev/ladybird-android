# GCH4-059-AUDIT-CLOSE-cloud — закрытие остатка аудита рендера 0.5.8 (план 0.5.9)

Ревью-копии: `E:\Workspace\_work\release-032\release-058\render-review-{2,3,4,5,6}` (сняты с `feat/058-final-integration` @ `3d93b1bb434`, WSL `/root/lb-sb`, тот же коммит). Прод-исходники в WSL: `Libraries/LibCompositing/Rust/src/{visual_context,scrolling,display_list}`, `Services/Compositor/Rust/src/context_state`. Ничего не менялось — только чтение и grep.

Легенда: **[факт]** — строка кода/файла; **[гипотеза]** — интерпретация, требует замера/0-code гейта. Оценки: XS < 1ч, S 1-3ч, M 3-8ч, L > 8ч.

---

## 1. `world_transforms.rs` (копия `render-review-6/world-present/world_transforms.rs`, 720 строк; прод `Libraries/LibCompositing/Rust/src/visual_context/world_transforms.rs`)

### 1.1 Как считаются (eager-таблица)

- `WorldTransforms::new(tree, scroll_offsets, root_parent_matrix)` — **193-210**: заполняет `entry_by_spatial_index` для **всех** узлов в `tree.spatial_dependency_order()` (203), каждый вход через `entry_of_spatial_node(..., |read| world.entry_of(read))` (207) — т.е. классический full-table проход по дереву зависимостей за один кадр. Вход узла (62-73): `local` (матрица), `to_root` (viewport-пространство), `to_root_outside_raster_root` (для backface-теста), `draw_space`, `flattens_inherited_transform`, `backface_culled`, `translations_snap_to_device_pixels`.
- Проход одного узла (112-188): берёт родительский вход (121-125), при `raster_root_here` заменяет local на scale_matrix(raster_scale) (128-132), снап скролл-трансляции на целые device-пиксели для scroll/sticky/anchor-shift узлов (137-146: `translation_on_whole_device_pixels`, 48-59 — sticky offset несёт дробную часть позиции бокса, чтобы не округлять дважды), затем `to_root` = local × parent.to_root (147-152; для visual-viewport узла — local поверх root_parent_matrix, 148-150), backface-каллинг от плоскости (171-178) и от establishing-элемента 3D-контекста (167-170, ссылка на css-transforms-2 3D rendering contexts + csswg issue 918 — «спека не говорит, куллит ли скрытый backface вложенные 3D-контексты»).
- Читатели: `to_viewport_matrix` (213-224), `transform_rect_to_viewport` (226-233), `draw_matrix` (322-328 — для backface-маркера отдаёт to_root родителя), `map_rect_to_root` (331-333 — `map_rect_through(draw_matrix(space), rect)`), `map_rect_between_spaces` (337-353 — None при `!is_2d_affine` любого из двух матриц), `bounds_of_rect_mapped_between_spaces` (355-369 — перспектива через проекцию углов), `offset_to_viewport_ignoring_transforms` (269-285).
- `of_node_without_entry` (78-88): identity-вход для удалённого/читаемого-в-проходе узла — «таблица, заполненная без root parent matrix, в пространстве layout viewport; запросы добавляют visual viewport transform где спрошено» (34-39).

### 1.2 Как кэшируются (lazy-таблица — главный пробел)

- `WorldTransformsWorkedOutAsRead` (457-463): ленивая таблица «работает по одному узлу, как просят читатели» — растр части списка читает только узлы того, что рисует, и цепи над ними (455-456). Хранение `EntriesWorkedOutAsRead` (399-416): `entry_index_by_spatial_index` (NO_ENTRY / ENTRY_BEING_WORKED_OUT) + `entries`.
- `entry_of` (520-588): кэш-попадание → сразу возврат (522-524); иначе итеративный проход «ждущих» узлов (546-584): узел, чей собственный вход ещё не посчитан, помечается ENTRY_BEING_WORKED_OUT и толкается в стек — «читается как заполненная таблица, где он заполнен после читающего узла: без входа» (555-562); готовый вход кладётся в entries (580-581).
- `read_tree` (504-512): **единственная точка свежести ленивой таблицы.** Меняет `followed_tree` на новый Arc только при `!Arc::ptr_eq` (509-510) и **debug_assert_eq! только по `spatial_nodes.len()` (508)**. Заполненные `worked_out` entries **не чистятся** — вообще. Ни `structural_epoch`, ни содержимое дерева не сверяются **нигде** в этом файле.
- Прод-`reuse_world_transforms_from` (WSL `scrolling/scroll_state_snapshot.rs:109-123`, копия не снималась, прочитана из WSL): `cached` из предыдущего снапшота переносится в текущий **только при** (1) `Arc::ptr_eq(retained, tree)` — кэш уже непуст (113-115, ранний return), (2) перенос из previous (116-118), (3) повторная `Arc::ptr_eq(&retained, tree)` (119-121), (4) `offsets_match(&self.device_offsets, &previous.device_offsets, same_device_offset)` (122-123). **Эпохи/содержимого в предикате нет** — ровно как сказано в задании.
- `WorldTransformsCache::get_or_build` (WSL scroll_state_snapshot.rs:47-65): ключ кэша — **только** `Arc::ptr_eq` (54-58); аргумент `device_offsets` (53) **не участвует в ключе** — «A copy starts empty, so the table never outlives the offsets it was built for» (38-40), но перенос через `reuse_world_transforms_from` обходит это (кэш клонируется пустым — `Clone` → `Self::default`, 44-46 — а reuse кладёт готовый Arc обратно).
- Комментарий-контракт: «The cache retains the tree, so the tree it describes cannot change under it: a write to a shared tree copies it» (41-42). COW: `replace_spatial_node/clip/effect` требуют `&mut self` (WSL mod.rs:1165/1169/1173) → Arc::make_mut даёт новый Arc → ptr_eq падает → инвалидация. **[факт]** механизм COW существует.
- Асимметрия свежести **[факт]**: `AsyncScrollTree` сверяет `visual_context_tree_structural_epoch != Some(tree.structural_epoch)` и при несовпадении возвращает `None` (WSL async_scroll_tree.rs:747, 769, 787, 818, 867, 1006 — hit-test вложенных контекстов/колеса). `structural_epoch` инкрементится при пересборке дерева (WSL display_list/window.rs:490 `rebuilt.structural_epoch += 1`; аллокация эпохи mod.rs:719-724; равенство эпох — часть `==` дерева 1038). Т.е. дерево **имеет** валидную версию, quad_plan и tile_keys хешируют её в ключи (quad_plan.rs:144/220, replay.rs:1214, tree_plan_state_hash:132), а два кэша world_transforms — ни разу не сверяют.

### 1.3 Где stale world влияет на геометрию

1. `map_rect_to_root` (331-333) → `draw_matrix` (322-328) → `entry.to_root`. Stale to_root → неверная проекция rect'а в корень: эффект-рид-рич (`effect_geometry.rs` 122-132 `extent_mapped_between_spaces` → при сбое маппинга отдаёт `Reach::Anywhere`), тайловые rect'ы в layer→tile mapping, hit-test глубины (`plane_depth_at_point_for_hit_test`, 258-265 — обратная матрица из to_root).
2. `map_rect_between_spaces` (337-353): `!is_2d_affine` → `None` → вызывающий уходит в перспективный путь (355-369) или в консервативный `Anywhere` — **безопасное направление**: stale world не «портит» геометрию, а максимум перерасход (over-redraw). **[факт]**, эффект-геометрия не correctness-баг, а perf-риск.
3. Backface-каллинг (171-178) читает `to_root_outside_raster_root` плоскости из кэша — stale-таблица может прокалить/показать backface: видимый артефакт направления «показать лишнее», не «пропасть».
4. Ленивый кэш + `read_tree` (504-512): новый Arc той же длины (дерево пересобрано/семплировано с тем же числом узлов) **не чистит entries** и проходит debug_assert. Если держатель вызывает read_tree с Arc той же длины после изменения содержимого — ленивые входы обслуживают stale to_root до перезаполнения по индексу. **[гипотеза]** — нужен 0-code лог: меняется ли Arc у семплируемого дерева каждый кадр (COW) или семплинг мутирует тот же Arc (interior mutability copy-номера).

### 1.4 Конкретные фиксы/тесты 0.5.9

| # | Работа | Оценка | Риск |
|---|---|---|---|
| F1 | `WorldTransformsCache::get_or_build`: ключ = (ptr_eq **∧ structural_epoch == retained_epoch**). Хранить `u64` эпохи рядом с Arc; несовпадение → `*cached = None` и пересчёт. Это закрывает и `reuse_world_transforms_from` (сейчас pre-1.2 секунды: epoch сравнивается только в async_scroll_tree). | S (2 файла, ~15 строк, чистое сужение кэша — miss вместо wrong) | низкий: miss → пересчёт full-table, как первый кадр; не может дать неверную картинку, только кадры пересчёта |
| F2 | `read_tree` (504-512): заменить debug_assert_len на реальную проверку: при `!ptr_eq` **или** `epoch !=` → `storage.entries.clear()` + `entry_index_by_spatial_index.fill(NO_ENTRY)` (пере-`resize` уже есть в `new`, 480-483). Актёры: `presenting/layers.rs:450 cached.geometry.world.read_tree(tree)` — единственный вызывающий. | S | низкий: лень теряется ровно на кадре смены дерева — тогда и так пересчёт |
| F3 | 0-code тест (в `world_transforms.rs` tests, 690-719 уже есть backface-тест): (a) построить lazy-таблицу, получить вход узла A, затем `tree.replace_spatial_node(A, новый transform)` + `read_tree` новым Arc **той же длины** → следующий `entry_of(A)` обязан вернуть новый to_root (сейчас не обязан — entries не чистятся); (b) тот же сценарий для eager кэша через `reuse_world_transforms_from`: ptr_eq + offsets_match, но epoch+1 → обязателен miss. | S (тест + фиксы) | нулевой (тест) |
| F4 | 0-code лог на устройстве (Moto, vc53): в `reuse_world_transforms_from` + `get_or_build` печатать раз в кадр `ptr_eq=0/1 epoch_retained=curr? offsets_match=0/1 copy_without_animation_samples`. Прогон: лента с cssanim n=600 (трансформ-анимация) + скролл. Вопрос, который решает: **остаётся ли Arc одним на анимации** (семплинг мутирует тот же Arc) — если да, F1 обязателен; если Arc каждый кадр новый, ptr_eq уже инвалидирует и F1 — страховка (тогда XS-S). | S (лог + прогон) | нулевой (лог-онли) |
| F5 | 0-code «белый лист» не нужен здесь — см. §2. | — | — |

Вердикт по §1: главный пробел реальный, но направление «stale → неверная геометрия» смягчено консервативными fallback'ами (Anywhere/None, 337-369). Самый дешёвый рычаг — F4 (1-2 ч), решает, обязателен ли F1/F2 в 0.5.9 или это страховка. F1+F2 — безопасные сужения кэша, берутся в фазу 1 без риска.

---

## 2. `from_bytes` / транспорт (`render-review-5/rest/serialize.rs` 1397 строк; прод `visual_context/serialize.rs`)

### 2.1 Граница кадра и кто вызывает

- `VisualContextTree::to_bytes` (300-304) / `from_bytes` (306-312): decode через `Decoder::new(bytes, [])` + `decoder.decode()` + `is_at_end()` (308-311) — любой `DecodeError` (включая «bytes after a VisualContextTree», 310) → `Err`. **[факт]**
- `encode` (232-238): пишется `structural_epoch` (234), root_isolation_effect, spatial/clip/effect nodes, animations, compositor_scroll_table. `decode` (245-298): `structural_epoch` **читается** (246), кладётся в дерево (262), **ни с чем не сравнивается** — ни с эпохой текущего дерева процесса, ни с fence/ожидаемой версией. Проверки в decode: пустой root (250), node_references_consistent (265), фильтры (272-278: «player builds the filters from their bytes without checking them» — проверка deserialize добавлена здесь), валидность анимаций (281-285), scroll table (287-292). **[факт]** 234 vs 289-292: эпоха проходит насквозь как данные, не как валидатор.
- Prod-вызывающие: **grep по WSL-дереву не находит ни одного prod-клиента `from_bytes`** вне тестов serialize.rs (`grep -rln from_bytes` → LibWeb-биндинги + serialize.rs def/tests; `Services/Compositor/Rust/src` — только `CStr::from_bytes_with_nul`). Транспорт дерева в проде — **не** этот standalone-байты путь: дерево собирается в композиторе лениво из сцены `context_scene.rs:367-372 visual_context_tree_for_compositing` (Arc из `scene.visual_context_tree`), граница кадра = новый display list от WebContent (committed через window_server), и `read_tree` (world_transforms.rs:504) — точка приёма нового Arc для lazy-таблицы (вызов layers.rs:450). **[факт]** standalone `from_bytes` сегодня test-only.
- «Белый лист» при битом кадре: **[гипотеза]** — чтобы получить белый лист, нужен вызывающий, который маппит `Err` в пустой/нулевой кадр. Такой путь в текущем Rust-дереве не найден (decode внутри display-list транспорта не grep'ается как `from_bytes`); «белый лист» скорее приходит не отсюда. Не подтверждено данными — не тянуть в 0.5.9 без repro-шага (см. фазу 0, п.2).

### 2.2 Что проверить/починить

| # | Работа | Оценка | Риск |
|---|---|---|---|
| T1 | **0-code**: fuzz-усечение уже покрыт тестами (866 `bytes[..end]` err; 1149 length-variants err; 1382 `UnexpectedEnd`). Добавить один тест: decode **валидного по префиксу, но обрезанного внутри animations** буфера → assert `Err` + (важно) assert, что дерево процесса **не заменяется** (сейчас нет вызывающего — тест на самом API). | XS | нулевой |
| T2 | Err-счётчик: если prod-клиент транспорта найдётся (grep по всему дереву после rebase 0.5.9, включая C++ `VisualContextTree::decode` glue), добавить счётчик decode-fail в диаг-кадр (как QUADPLAN-CACHE, quad_plan.rs:230+) и «последний валидный кадр» fallback вместо пустого. До нахождения клиента — не брать. | XS (если клиент) | низкий |
| T3 | Валидность эпохи на приёме: в decode (245-262) сравнивать `structural_epoch` с эпохой «текущего дерева композитора», если она есть → `Err(InvalidValue("structural epoch"))`; плюс fence: принимать кадр только при `epoch >= last_installed_epoch`. Это закрывает «пересобранное дерево той же длины проскакивает len-проверку read_tree» тем же замком с двух сторон. **Зависит от F2** (обе стороны должны сверять одно и то же число). | S (вместе с F2) | низкий: только отсечение кадра, который и так не должен применяться |

Вердикт по §2: «отдельный `from_bytes` → белый лист» в текущем дереве **не подтверждён** (API test-only, prod-путь — display-list commit + `read_tree`). Реальный транспортный хвост — отсутствие сверки эпохи на приёме (T3) и отсутствие Err-счётчика/фолбэка (T2, после нахождения клиента). Не «белый лист», а «тихо устаревший кадр» — направление безопаснее белого листа.

---

## 3. `tile_keys write_matrix` / scroll в ключе (`render-review-3/tile-planning/tile_keys.rs`, 3531 строка; прод `display_list/tile_keys.rs`)

### 3.1 Входит ли scroll в hash

- `write_matrix` (140-148): хеширует **все 16 float'ов** матрицы — без сокращений. Матрица в тайловый ключ приходит из `RasterSpaceGeometry` (2402-2415: `tile_hashes_of_each_layer` строит геометрию **свежими** `raster_scroll_offsets(&stack.spaces, space, scroll_offsets)` — 2407), т.е. **scroll входит в ключ через translation-часть to_root матрицы** (world_transforms.rs:137-151 — локальная трансляция scroll/sticky узла под `scroll_offsets`). Плюс scrollbar-записи хешируют device-offset узла явно (1559-1561 `device_offset_for_index(self.geometry.raster_scroll_offsets(), scroll_node)`). **[факт]** scroll НЕ «забыт» в ключе.
- `content_hash_of_run` (1606-1612) = записи без frame-state (1565-1571) + frame-state запись (1573-1584), где `write_frame_state_read_by_record` (1535-1552) хеширует live-content тип (1543-1550), `translations_snap_to_device_pixels` для CompositedContext (1554-1555), device-offset scrollbar (1559-1561), sampled background color animation (1566-1569). `content_hash_of_placed_range_near_area` (1503-1533): spatial/clip/effect content hash + rect части near-area (1516-1524) — «что видно рядом с тайлом», а не абсолютная позиция.
- Тесты уже есть: 2499-2512 `scrolling_over_planes_at_rest_keys_none_of_their_tiles_anew` — скролл документа на 300 по плоскостям в покое **не** ключует тайлы заново (по дизайну: у плоскостей нет контента, двигающегося внутри пространства, 2486-2496); 3327-3357 скролл по строкам/столбцам ячеек; 2514+ `counts_and_viewport_tile_hashes_of_samples_keyed_in_turn_under_one_geometry` — «композитор ключует слой по образцам анимации под геометрией первого кадра, к которой слой привязан один раз» (2482-2485).
- **Связка §1↔§3 (главный вывод):** тайловый ключ берёт матрицу из геометрии, построенной на текущих offset'ах — но `RasterSpaceGeometry::new(... offsets ...)` сама читает to_root узла из **той же** таблицы world (ленивой или eager-кэша). Если кэш отдал stale to_root (§1 F1/F2 не закрыты), scroll в ключе есть, но **не тот** — ключ совпадает со старым при фактически новом скролле → stale tile без «scroll забыт в hash». Так что кандидат «stale tile_keys при скролле» — не самостоятельный баг, а производная от §1. **[гипотеза]**, проверяется F4 (лог эпохи/offset'ов в reuse) + тестом F3b.

### 3.2 0-code тест

- Тест F3b (в tile_keys tests рядом с 2499): собрать слой обычного скроллера (не плоскость), keying при offsets A; затем offsets B **через ту же Arc + read_tree той же длины + подменённый transform у скролл-узла** → `tile_hashes_of_each_layer` обязан измениться хотя бы для одного слоя. Сейчас (до F2) лень-таблица может отдать старый вход → тест упадёт → фикс F2 делает его зелёным. Это и есть «0-code тест» для §1 и §3 одним ударом.

| # | Работа | Оценка | Риск |
|---|---|---|---|
| K1 | Тест F3b (tile_keys, scroll-узел, read_tree той же длины, подменённый transform → ключи обязаны смениться). | XS-S (внутри F3) | нулевой (тест) |
| K2 | В `write_frame_state_read_by_record` для scrollbar уже хешируется device offset (1559-1561) — ничего не добавлять. Если F4 покажет stale-кэш, чинит F1/F2, не tile_keys. | — | — |

Вердикт по §3: scroll в ключе есть (матрица 16 float'ов + device offset scrollbar); «stale tile_keys» — симптом §1, не отдельный дефект. Брать F1/F2+F3b, отдельно tile_keys не трогать.

---

## 4. `context_wheel` 337/347/371 + W2a (копия `render-review-5/rest/context_wheel.rs` 942; прод `Services/Compositor/Rust/src/context_state/wheel.rs`)

- Ветки 337/347/371 копии (320-380 прочитаны дословно) — **чистый роутинг**, без dpr-математики: 337 `if latch.scroll_node_index.is_some()` → удержание блокирующим слушателем + admission (347 `WheelStepAdmission::LetThroughByThePage` / `ByThisPage`) → `scroll_for_wheel_step_in_this_context(...)` (371); 356-366 — первый шаг жеста над вложенным контекстом → `NestedContextRegions::HandToNestedContext`; 373-378 — `LeaveToMainThread` фолбэк. **[факт]** dpr в этих строках не скейлится.
- dpr скейлится **в общем callee**, куда сходятся все ветки: WSL wheel.rs **132-136** `no_scroller_can_take_wheel_step` (только при `visual_viewport_scale() <= 1.0` — при зуме >1 return false, 125-126), дельта `wheel_delta_in_css_pixels(event).scaled(device_pixels_per_css_pixel)`; **200-203** stretch-скорость: scale dpr **затем** `scaled(1.0 / visual_viewport_magnification())`; **448, 512, 761, 920** — дельта шага в device px внутри `scroll_for_wheel_step_in_this_context`/fling. **[факт]**
- W2a-вопрос «где именно скейлится dpr»: **не в 337/347/371, а в точке перевода CSS→device дельты** (136/202/448/512/761/920), и она одна на все ветки роутинга. Асимметрия-кандидат: (а) 132-135 гейтит sideways-свайп по `visual_viewport_scale() > 1.0` (return false — жест не заявляется как «никто не берёт»), тогда как (б) 200-203 для stretch-скорости делит на `visual_viewport_magnification()` после умножения на dpr — если `device_pixels_per_css_pixel == visual_viewport_scale` (это одна величина страницы?), 202-203 — пара «умножить и разделить» = нетто-нетто для зума ≠ 1, а 132-135 при том же зуме выключает sideways-заявку. **[гипотеза]** — две величины могут расходиться (page zoom vs visual-viewport magnification), тогда при dpr 2.0 + pinch-zoom колесо в одном пути скейлится, в другом нет.
- Для справки (не W2a): `device_pixels_per_css_pixel` живёт в `async_scroll_tree` (56: «UI's wheel deltas are in CSS pixels; this scales them for the scroll tree, which works in device pixels»), пересчёт offset'ов при смене масштаба — context_state/mod.rs:985-1004 (`device_pixels_per_css_pixel != before` → rescale гладких анимаций и offset'ов, «box keeps where it is in CSS pixels»), эпоха масштаба не трогается (это про offset'ы, не про world-кэш).

### 4.1 Что тестировать

| # | Работа | Оценка | Риск |
|---|---|---|---|
| W1 | 0-code A/B dpr 2.0: Moto, страница с pinch-zoom 2× и быстрым горизонтальным свайпом. Лог в 132-136 (ветка no_scroller) и 448/512 (callee): `delta_device = delta_css * device_pixels_per_css_pixel`, сравнить фактическую прокрутку в device px при (zoom 1.0, dpr 2.0) vs (zoom 2.0, dpr 2.0). Ожидание: 202-203 сводит пару к 1× при zoom==dpr; если расходятся — фикс (одна величина: 132-136 должен сравнивать ту же, что 202-203 делит). | S (лог-онли + прогон) | нулевой |
| W2 | Если W1 показывает расхождение: в `no_scroller_can_take_wheel_step` (125-136) использовать ту же пару величин, что 200-203 (dpr и magnification), и не гейтить sideways по scale>1, если дельта уже в device px. | XS-S | низкий (ветка «никто не берёт жест» — только маршрутизация) |

Вердикт по §4: W2a **не опровергнут и не подтверждён** — «где скейлится» установлено точно (callee, не ветки), расхождение величин остаётся гипотезой до W1. В 0.5.9 брать W1 (0-code), W2 только по факту.

---

## 5. effect geometry / AHB headroom / `clear` old-replay (B3.4b) / AHB usage

### 5.1 effect_geometry (`render-review-5/rest/effect_geometry.rs` 776)

- `Extent = Reach<FloatRect>` (32); `Reach::Anywhere` — консервативный финал: фильтры, красящие везде (69, 78-92), backdrop-регион (94), маска (119), «часть контента за глазом» (764-774 тест).
- `extent_mapped_between_spaces` (122-132): `Extent::Within(rect)` маппится через world (`map_rect_to_root`-путь); **при сбое маппинга → `Extent::Anywhere`** (131). Т.е. stale world (§1) даёт не битую геометрию, а перерасход damage/перерисовку — безопасное направление. **[факт]**
- `map_rect_between_spaces` (world_transforms 337-353): `!is_2d_affine` → None → вызывающий идёт в перспективный путь (355-369) или Anywhere. `is_2d_affine false` — не баг, а спецификация (перспектива обрабатывается углами, 614-648).
- Тесты 690-774 уже закрывают «фильтры красят везде» и «за глазом → Anywhere».
- **0.5.9: ничего не делать.** Один тест-страховка по желанию: stale to_root (F3-сценарий) на effect-ноде → assert `output` становится `Anywhere`, не `Within(неверный rect)`. XS, в хвост фазы 1, не блокер.

### 5.2 AHB headroom / usage (копия `render-review-2/android-compositor/*`, прод тот же путь)

- `extended_range_headroom: Option<f32>` — per-tile поле (tiles.rs:82), ставится когда тайл рисует image с gain map (layers.rs:2163 `let extended_range_headroom = if tile.draws_image_with_gain_map ...`), входит в content-hash слоя (layers.rs:2172 `headroom.map_or(tile.content_hash, |headroom| ...)`), в равенство батча (tiles.rs:948 первый тайл батча, 1383 поиск пары по headroom), в занятие поверхности (751 `surface_can_be_drawn_and_shown` closure; 834/849/861/872 take из пула; 1299 `.is_some_and(|s| !surface_can_be_drawn_and_shown(s))` — поверхности, не прошедшие предикат, **выбрасываются** из spare-пула).
- Usage флагов AHB: 490 `AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | GPU_COLOR_OUTPUT` + 493 `CPU_READ_OFTEN` **только под 0.5.7 флагом** `ahb-no-cpu-read.flag` (комментарий 491: «убрать CPU_READ_OFTEN из usage (путь overlay/HWC)»); VK 537/631/1402 `COLOR_ATTACHMENT | SAMPLED | TRANSFER_SRC | TRANSFER_DST` — TRANSFER_DST есть → clear без CPU-чтения возможен (и 339/1445/1575/2088 `canvas->clear(SK_ColorBLACK)` — это и есть clear-путь композитной ветки).
- `surface_can_be_drawn_and_shown` (751-767): предикат «поверхность можно рисовать и показать» — гейтит занятие пула 834/849/861/872 и пачкинг 1289+. Это B3.4b-поверхность: «clear» в old-replay не имеет skip-оптимизации — skip «store fully covered by opaque quad» существует **только на quad-plan пути** (presenting_mod.rs:390-402 `quad_plan_store_fully_covered`, «Cleared whenever the quad-plan path is not taken» 402). Старый путь (DisplayListRasterCache, replay.rs) чистит per-frame: 1558/1583 `target_canvas_stack.clear()`, 1071-1074 `culling/canvas_stack/target_canvas_stack/effect_geometry_by_effect_index.clear()` — ограниченный per-frame сброс, не «забытый clear». **[факт]**
- DisplayListRasterCache (C++ копия `render-review-2/replay-path/DisplayListRasterCache.{h,cpp}`): content-keyed кэши SkImage/SkTextBlob/повторные тайлы (16 MiB/250 ms sweep), фильтры слоёв по `filter_bytes` (cpp:26-45), `keep_only_layer_filters` по ключам фильтров нарисованных слоёв, clip-path по identity. **Ключуются по контенту, не по world** — stale world не портит растровый кэш (матрица применяется при blit, не при записи в кэш). **[факт]** Не является 0.5.9 пунктом.
- Что реально делать в 0.5.9: **ничего из AHB/сlear в 0.5.9 не брать.** B3.4a flush сделан (0.5.8), store-covered skip есть на новом пути (390-402), old-replay clear per-frame и ограничен. Только если Moto 120/HDR-прогон покажет gain-map полосы — один XS-флаг проверить `CPU_READ_OFTEN` off на gain-map ветке (A/B уже собран 27.12, w2b). Тест при желании: gain-map тайл → смена headroom меняет content hash (2172), поверхность без предиката уходит из пула (1299) — уже покрыто.

| # | Работа | Оценка | Риск |
|---|---|---|---|
| E1 | effect_geometry test: stale to_root → Anywhere, не неверный Within. | XS | нулевой |
| E2 | AHB/clear: не брать в 0.5.9. | — | — |

---

## 6. Итоговый план закрытия аудита (фаза 0 → фаза 1 → go/no-go)

### Фаза 0 — 0-code (до любого кода, ~2-3 ч, все лог-онли/тесты)

1. **F4 лог мира** (Moto vc53, лента + cssanim n=600 + скролл): `reuse_world_transforms_from` и `get_or_build` печатают раз в кадр `ptr_eq / epoch_retained==curr / offsets_match / copy_without_animation_samples`. Решает: COW-инвалидация в проде работает (Arc каждый кадр новый) или семплинг мутирует тот же Arc → F1 обязателен. **Самый дешёвый рычаг всего хвоста.**
2. **Транспортный репрод** (только если «белый лист» когда-либо воспроизводился): найти prod-клиента декода дерева после rebase (`grep -rn "decode::<VisualContextTree>\|visual_context_tree_for_compositing"` по всему дереву, включая C++ glue); если клиента нет — пункт закрыт (API test-only, T1 тест на обрезание внутри animations).
3. **W1 A/B dpr 2.0** (пinch-zoom 2×, горизонтальный свайп): дельта в device px в 136 vs 448/512; пара 202-203 при zoom==dpr. Решает W2 (не брать код без факта).
4. **F3b тест** (tile_keys, scroll-узел, read_tree той же длины + подменённый transform → ключи обязаны смениться) — в репо-тест, зелёный только после F2.

### Фаза 1 — S/M фиксы (идут только после фазы 0)

| # | Фикс | Оценка | Что закрывает |
|---|---|---|---|
| F1 | epoch в ключе `get_or_build` (ptr_eq ∧ epoch) | S | §1 eager-кэш: stale to_root при смене дерева/семпле той же длины |
| F2 | `read_tree`: при `!ptr_eq ∨ epoch≠` чистить entries (не debug_assert) | S | §1 lazy-кэш + §3 K1 (stale tile_keys производная) |
| T3 | decode: сверка `structural_epoch` с установленным + fence, вместе с F2 один замок с двух сторон | S (вместе с F2) | §2 «тихо устаревший кадр», не белый лист |
| F3/F3b | тесты (world_transforms stale-epoch; tile_keys scroll-узел) | S (внутри F1/F2) | регресс-гейт |
| W2 | унификация dpr/magnification в колесе — **только если W1 показал расхождение** | XS-S | §4 W2a |

Не берутся в 0.5.9: effect_geometry (безопасный Anywhere-fallback, E1 хвост), AHB headroom/usage (E2), old-replay clear (per-frame, B3.4a закрыт), DisplayListRasterCache (content-keyed, не world), canvas_2d recorder, direct_composition_mod (`render-review-5/rest/direct_composition_mod.rs` 11.8KB — present-путь, не геометрия), queries backface (`should_cull_back_face` покрыт тестом 695-719 + csswg-918 — осознанный «спека молчит», оставить как есть). **backface-вопросы и canvas_2d/direct_composition не добивать** — не дают correctness-бага в прочитанном коде, время 0.5.9 уходит на §1/§2.

### Go/no-go

- **GO** на F1+F2+F3b+T3 одним блоком (эпоха свешивается в три места одним числом: ключ кэша, `read_tree`, decode-приём) — чистое сужение кэша/отсечение кадра, не может нарисовать неверную картинку, только лишний miss пересчёта. После фазы 0.
- **NO-GO** сейчас: «белый лист от `from_bytes`» — не подтверждён prod-клиентом (T2 не существует до нахождения клиента); W2a — до W1; AHB/clear/effect — по факту не дефекты.
- Что осталось непокрытым и **не стоит добивать**: prod-клиент транспорта дерева (grep не нашёл; если он в C++ glue вне Rust-дерева — вне досягаемости этого аудита, пометить и закрыть), queries backface/canvas_2d/direct_composition (нет correctness-багов в прочитанном), гусеница «эпоха в 12 местах async_scroll_tree» (747-1006 уже сверяет — не трогать, это не пробел).

### Смета

Фаза 0: ~2-3 ч (F4 1-2 ч, W1 1 ч, F3b/T1 внутри). Фаза 1: F1+F2+F3+T3 ~1 день (S×4), W2 по факту (XS-S). Риск фазы 1: низкий (сужение кэша + отсечение кадра). Общий вердикт: хвост аудита закрывается одним блоком «эпоха в трёх местах» + 0-code гейты; полосы AHB/canvas_2d/direct_composition/backface — явно вне 0.5.9.