# 059-QUICK-CHECKS-q4 — быстрые 0-code/read-only проверки к 0.5.9 (q4-jit-dev)

**Дата:** 28.12.2026, 16:27–17:00 VLAT. **Код:** `/root/lb-sb` @ `3d93b1bb434` (финал 0.5.8; только чтение — ничего не менял). Устройства не трогал (Moto — msaa под матрицу 120; Tecno — владельца). **Единственное изменение:** подготовлен diag-патч для следующей сборки — ветка `feat/059-quadplan-drop` @ `/root/lb-b2`, коммит **`f3d747eeeec`** (от `3d93b1bb434`; `presenting/mod.rs` +34/−6; не собирался).
**Легенда:** «проверено» = прочитано в коде/данных (файл:строка); «предполагаю» = интерпретация.

---

## 1) `from_bytes` / транспорт display list

### Где `from_bytes` в проде
- `grep -rn "from_bytes" Services/Compositor/Rust/src Libraries/LibCompositing/Rust/src` → только:
  - `Libraries/LibCompositing/Rust/src/visual_context/serialize.rs:306` — `VisualContextTree::from_bytes(bytes) -> Result<Self, DecodeError>`;
  - все остальные вызовы (serialize.rs:740, 782, 850, 866, 878, 888, 899, 908, 914, 941, 980, 989, 1010–1232) — **юнит-тесты** (`#[cfg(test)]`, `assert!`/`expect`).
  - (строки `window_server/core_animation/objc.rs:67` и `from_bytes_with_nul` — не про это.)
- **Вывод (проверено):** `from_bytes` — **не прод-транспорт**. `VisualContextTree` в прод приходит IPC-декодом (`PreparedVisualContextTree`), а display list — через **packed chunks в shared memory** (ниже). Т.е. искать Err в `from_bytes` на флинге бессмысленно.

### Кто пишет / кто читает shared memory (проверено)
- **Писатель — WebContent:** `Libraries/LibWeb/Rust/src/paint_stage.rs:133–150` `share_display_list(chunks_in_paint_order, new_chunks, properties, async_scrolling_metadata)`:
  - `self.shared_buffer_with(packed_size_of_chunks(new_chunks), |dst| write_packed_chunks(new_chunks, dst))` — один anonymous shared buffer на список (`size == 0` → `Core_AnonymousBuffer { shared_memory: None }`; `shared_buffer_with` :146+ — «sealed where the platform supports it»);
  - `SharedDisplayList { chunks_in_paint_order: Vec<ChunkId>, packed_chunks: Core_AnonymousBuffer, packed_chunk_sizes: Vec<PackedChunkSize>, properties, async_scrolling_metadata }` (`Libraries/LibCompositing/Rust/src/ipc_types.rs:75`);
  - `write_packed_chunks` (`Libraries/LibCompositing/Rust/src/display_list/storage.rs:602–620`): чанки подряд — `records`, затем `runs` (`DisplayListCommandRun`, zero-padded per run).
- **Читатель — Compositor:**
  - `PreparedDisplayListUpdate::prepare_list` (`Services/Compositor/Rust/src/prepared_web_content.rs:131–155`): `receive(packed_chunks, &packed_chunk_sizes)` → `DisplayListChunkStores::take_in` → `DisplayListStorage::of_chunks`;
  - `PreparedRasterization::new` (:262–270) — тот же путь для `RasterizeDisplayList` (растеризация части/вложенного контекста);
  - `FfiSharedMemoryMapper::receive_display_list_chunks` (`Services/Compositor/Rust/src/raster_host.rs:460–472`) → `map` (:473–498, FFI map(fd/size) → данные+mapped_size; проверка `size <= mapped_size`, иначе `"Display list buffer is smaller than it claims"`) → `receive_packed_chunks_from_shared_memory` (`storage.rs:623–672`).
- **Проверки при приёме (`storage.rs:623–672`):** `try_reserve` (иначе `"too many chunks"`), overflow `record+run`, `end > packed_size_in_bytes` (`"Display list chunks exceed the buffer that holds them"`), `run_count > record_bytes/HEADER_SIZE` (`"more runs than its records allow"`), копирование `copy_nonoverlapping` records+runs из shm в свои буферы, `validate_tape(records, runs)`, `ListChunk::named_copy`; в конце `offset != packed_size_in_bytes` → `"Display list chunks do not fill the buffer that holds them"`. Затем `take_in` (дедуп чанков по ChunkId/стору) и `of_chunks`.
- **Граница кадра:** один `SharedDisplayList` на сообщение `UpdateDisplayList` (один снапшот display list); границы чанков — `packed_chunk_sizes: &[PackedChunkSize]` (record/run byte counts, порядок = порядок чанков в буфере), порядок отрисовки — `chunks_in_paint_order: Vec<ChunkId>`; внутри чанка — record-заголовки (`HEADER_SIZE`) + run-таблица; `packed_size_of_chunks` = сумма. Отдельного «потока кадров» в одном буфере нет — один буфер = один list.

### Err-логи / счётчики (проверено)
- `commit_display_list_update` (`Services/Compositor/Rust/src/core/messages.rs:384–460`):
  - `Buffer(error)` → stderr `"Compositor: Rejecting display list from WebContent: {error}"` + `Err(Misbehavior(...))` (:390–397);
  - `Chunks(error)` → `Err(Misbehavior(error))` — **без своего stderr** (:402);
  - `Storage(error)` → stderr `"Compositor: Dropping display list update from WebContent: {error}"` + `Ok(())` (:403–408);
  - далее дропы (только stderr + `Ok(())`): epoch mismatch (:421), recorded contexts (:428), fonts (:436), image frames (:443), window (:450); `install_display_list_update == false` → `Err(Misbehavior(DISPLAY_LIST_WITH_UNUSABLE_SCROLLING_STATE))` (:454);
  - `commit_staged_rasterization` (:258–300): `Receive(error)` → stderr `"Compositor: Rejecting display list to rasterize..."` + `Misbehavior`; `Misbehavior(reason)` → Err; `Skip(reason)` → stderr `"Not rasterizing display list from WebContent: {reason}"` + `Ok(false)`.
- **Счётчиков нет** (никаких atomic/счётчиков ошибок/дропов дисплей-листа в коде не нашлось — только `writeln!(std::io::stderr())`).
- **Критично:** stderr композитора **не попадает в logcat**: `Services/Compositor/Rust/src/lib.rs:28` — «Compositor-process stderr does not reach logcat on this port, so the file is the record». `DISPLAY_LIST_RECEIVE bytes=… chunks=… sent=… prepare=… queued=… commit=…` (`messages.rs:458–468`) тоже **stderr** и под env `LADYBIRD_DISPLAY_LIST_TIMING` (:72–78, не flag-файл) → в поле не виден.
- Что видно без кода: `DIAG TREE-DROP effect-clip` — `context_scene.rs:280` (`crate::diag_log`, пишется в `files/diag.log` при `gpu-diag.flag`) — только дроп tree-апдейта по несовместимым recorded contexts; для ошибок приёма display list **diag-лога нет**.
- Последствие `Err(Misbehavior(..))`: `did_misbehave(what)` (`Libraries/LibIPC/Rust/src/cpp_connection.rs:173–186`) → peer помечается misbehaving → соединение/процесс WebContent завершается (косвенно: перезапуск вкладки/пустая страница/запись в crash-буфере) — **предполагаю** (сам обработчик did_misbehave — C++-сторона владельца соединения; в прочитанном только регистрация).

### 0-code проверка Err на флинге — что получилось
- **Существующие логи:** grep по 975 файлам в `release-058` (`*.txt|*.log|*.md`, <6 МБ; dirtydom, dirty-moto-regress, отчёты) на `Rejecting display list|Dropping display list|Dropping stale visual|Dropping visual context tree|Not rasterizing display list|DIAG TREE-DROP|DISPLAY_LIST_RECEIVE` → **0 совпадений**. Т.е. в накопленных прогонах следов ошибок приёма/дропа display list и tree-дропов нет (и `DISPLAY_LIST_RECEIVE` тоже нигде не писался — env не включали).
- **На устройстве 0-code сейчас:** полноценно **нельзя** — stderr не в logcat, счётчиков нет. Что можно без кода: grep logcat на косвенные признаки (падение/перезапуск WebContent, `FATAL EXCEPTION`, `ANR in tech.tenlux.ladybird`, crash buffer) после флинг-серии; но это не покажет Err дисплей-листа.
- **Мини-патч на следующую сборку (предложение, ~10 строк, diag-only; НЕ делал — могу добавить к `feat/059-quadplan-drop`):** в `commit_display_list_update` / `commit_staged_rasterization` каждую Err/дроп-ветку дублировать `crate::diag_log("DISPLAYLIST-ERR: kind=buffer|chunks|storage|epoch|contexts|fonts|frames|window|install|raster-receive|raster-skip error=…")` + atomic-счётчик; в конце успешного приёма (под `diag_enabled`) — `DISPLAYLIST-RECV: bytes= chunks= sent= ok= err=`. Тогда 0-code: `gpu-diag.flag` → wiki 6 флингов → `files/diag.log` → `grep -E "DISPLAYLIST-ERR|DISPLAYLIST-RECV"`.

---

## 2) `tile_keys` `write_matrix` / scroll в ключе

- **`write_matrix`:** `Libraries/LibCompositing/Rust/src/display_list/tile_keys.rs:140–146` — пишет 16 f32 `FloatMatrix4x4.elements` в `ContentHasher`.
- **Единственный вызов:** `spatial_content_hash(spatial)` — `tile_keys.rs:1259–1268`:
  `hasher.write_matrix(&self.geometry.world.draw_matrix(spatial)); hasher.write_bool(is_backface_culled(spatial));` → кэш `spatial_content_hashes: RefCell<CachedNodeValues<ContentHash>>` (:1080, :1101) на время жизни `TileKeyingOfList`.
- `spatial_content_hash` подмешивается в хеши: `:1296`, `:1444`, `:1497`, `:1510` (node/run/range/context-хэши → tile keys).
- **Входит ли scroll/offset:** `draw_matrix(spatial)` (`Libraries/LibCompositing/Rust/src/visual_context/world_transforms.rs:322`) считается через `WorldTransformsWorkedOutAsRead`, который создаётся с **`scroll_offsets`** (`:469–493`, `ScrollOffsetsRead`; `:550 tree.local_transform(current, scroll_offsets)`). `raster_scroll_offsets` — снимок scroll offsets кадра (`layers.rs:400+`). → **да: scroll offset влияет на `draw_matrix`, а значит на `spatial_content_hash` и производные tile keys** — но только для тех spatial-узлов, у которых offset входит в world transform (composited-scroll узел/предки в world matrix; `local_transform(node, scroll_offsets)` применяет offsets). Если скролл идёт смещением внутри тайла/raster-пространства (offset не в matrix этого пространства), matrix не меняется → content hash стабилен. Т.е. «scroll в ключе» — **подтверждено для spatial_content_hash через matrix**, но не универсально: зависит от того, какой узел скроллится (root/ancestor composited-scroll vs inner raster space).
- **Что проверить логом (0-code, `gpu-diag.flag` → `files/diag.log`):**
  - `DIAG TILE-REUSE space= anchor= nos= nzy=` (`layers.rs:452`), `DIAG TILE-NEW space= anchor= nos= nzy=` (`:499`), `DIAG TILE-KEY-DELTA space= anchor= n_offsets= delta= first_old_y= first_new_y=` (`:444`);
  - `QUADPLAN-AGG` / `QUADPLAN-PLAN: … raster_runs= raster_multi= raster_multi_ok=` / `QUADPLAN-HYBRID … reasons=`;
  - `QUADPLAN-CACHE: hits/misses/build_avg_us`.
  - **Критерий:** на флинге wiki/tenlux смотреть, `TILE-NEW` каждый ли кадр и растёт ли `TILE-KEY-DELTA delta` (сколько offsets изменилось и на сколько px); если `TILE-NEW` каждый кадр при скролле при `TILE-REUSE`=0 → ключи пересчитываются (в т.ч. из-за matrix/offsets), кэш не переиспользуется; если `TILE-REUSE` с `nzy` ≈ фактическому offset — reuse есть, ключи (по крайней мере для этих пространств) стабильны.
  - Счётчиков именно «scroll в content hash → miss» нет; вывод — из пары `TILE-NEW/REUSE` + `QUADPLAN-PLAN`.

---

## 3) `context_wheel` ветка 337/347/371 — где скейлится `device_pixels_per_css_pixel` (W2a)

**Проверено (`Services/Compositor/Rust/src/context_state/wheel.rs`):**
- `WheelStep::for_wheel_event` (:39–52) кладёт `delta_in_css_pixels: wheel_delta_in_css_pixels(event)` (:11) — **без скейла**.
- `scroll_for_wheel_event` (:308–389): строки **~337/347/371** — три выхода в `self.scroll_for_wheel_step_in_this_context(...)`:
  1. `latch.scroll_node_index.is_some()` — latched-шаг (если listener gate не держит);
  2. `listener_gate.page_let_the_gesture_through` (страница пропустила);
  3. обычный путь (nested-context regions / HandToNestedContext / ByThisPage).
- **Все три идут в одну `scroll_for_wheel_step_in_this_context` (:501)**, которая **сразу** (строки 510–512) делает:
  `let delta = step.delta_in_css_pixels.scaled(self.async_scroll_tree.device_pixels_per_css_pixel() as f32);`
  → скейл применяется **ровно один раз, для всех трёх веток** (и для passed-on-by-nested: `scroll_for_wheel_event_passed_on_by_nested_context` :382+ → та же функция).
- Прочие места скейла в wheel.rs: `:136` (handle_wheel_event, что-то вроде scroll-цепочки/анимации), `:201–203` `wheel_delta_in_css_pixels(event).scaled(dpp).scaled(1.0 / visual_viewport_magnification())`, `:448` (`scroll_for_wheel_event_passed_on_by_nested_context`? — по коду `:440–449` отдельная функция, тоже `.scaled(dpp)`), `:590` `delta.scaled(1.0 / visual_viewport_magnification())`, `:761` (`delta_in_css_pixels.scaled(dpp)` во второй функции — `:714+`), `:919–920` (`take_wheel_step_from_containing_context` → `.scaled(dpp)`).
- **Вывод:** W2a как «в ветке 337/347/371 не скейлится device_pixels_per_css_pixel» — **не подтверждается**: ветки не считают delta сами, они только выбирают scroll node → единая точка скейла в `scroll_for_wheel_step_in_this_context` (:511–512). Контракт «UI шлёт wheel delta в CSS px» явно описан в комментарии :56 («The UI's wheel deltas are in CSS pixels; this scales them for the scroll tree, which works in device pixels»). Если W2a о другом (двойной скейл / скейл на стороне UI / не тот dpp при zoom) — надо смотреть отправителя `wheel_delta` и `device_pixels_per_css_pixel` (async_scroll_tree) — по коду wheel.rs масштабирование консистентно. **0-code на телефоне wheel-ветку не проверить** (на Moto/Tecno колесо не генерируется; тач-скролл идёт через `scrolling.rs`) — только юнит-тест/эмуляция wheel-события.

---

## 4) `QUADPLAN-DROP: rejected=…` / reject-причины — патч подготовлен

**Что есть в 0.5.8 (проверено):**
- `HYBRID_MAX_REJECTED_RUNS: usize = 24` — `Services/Compositor/Rust/src/presenting/mod.rs:417`; комментарий: hybrid выгоден только пока rejected-ранов мало (каждый rejected-ран реплеится ~240 мкс; 70–90 давали ~22 мс/кадр).
- Два места фильтра: `presenting/mod.rs:1313` (основной план) и `:1377` (live-fallback при подмене display list) — `quad_plan_for(...).filter(|plan| plan.rejected.len() <= HYBRID_MAX_REJECTED_RUNS)`. При `rejected > 24` план **отбрасывается целиком** → кадр уходит на old/tiled path.
- `QUADPLAN-HYBRID: n=… accepted_quads=… rejected_runs=… reasons={…}` (`layers.rs:3053–3066`) и `QUADPLAN-PLAN` (`:2690–2700`, `:2672–2684`) печатаются только для **принятых** планов (в draw-шаге). → Если план дропнут wholesale (как в landscape, где гибрид «заморожен» по T3), **причины в diag.log не видны вообще** — только `QUADPLAN: tiles=… reason=…` (reject-reason от `quad_plan_reject_reason` — только для отвергнутых на уровне tree; для `rejected>24` `quad_plan_reject_reason` вернёт `"ok"`/`"rejected-runs"` и счётчик не скажет, сколько).
- `RejectedRun { run_index, reason: &'static str }`, `QuadPlan.rejected: Vec<RejectedRun>` (`quad_plan.rs:87–101`).

**Патч (diag-only): коммит `f3d747eeeec`, ветка `feat/059-quadplan-drop` (`/root/lb-b2`), от `3d93b1bb434`:**
- `presenting/mod.rs` +34/−6: helper `hybrid_plan_or_drop(Option<Arc<QuadPlan>>)`; оба фильтра заменены на `hybrid_plan_or_drop(quad_plan_for(...))`.
- Когда `rejected.len() > 24` и `crate::diag_enabled()`:
  `QUADPLAN-DROP: n=<номер дропа> rejected=<count> max=24 accepted_quads=<quads> reasons={"fill-rounded-ring":9,…}` — BTreeMap по `RejectedRun.reason`; печатается первые 3 дропа и затем каждый 30-й (`DROPPED` atomic), чтобы не раздувать `diag.log`.
- **Поведение не меняется:** планы с `rejected <= 24` возвращаются как раньше, остальные по-прежнему `None`.
- **Не собирал** (Moto занята msaa; «патч для следующей сборки»); сборка/проверка — вместе с landscape-hybrid сборкой: `gpu-diag.flag` → поворот в landscape (2345×960) → скролл → `files/diag.log` → `grep QUADPLAN-DROP` → видно `rejected=N` и разбивку причин; сравнить с `max=24`; также сработает для портретных страниц с `rejected>24` (напр. habr-лента 70–90). Для 0-code достаточно `gpu-diag.flag` на существующей сборке? — нет: в 0.5.8 строки нет, нужна сборка с патчем (next build).
- (Дополнительно, если нужно: тем же патчем можно печатать `QUADPLAN-DROP` и при `rejected==0 && quads.is_empty()`? — не делал; для landscape сейчас `quad_plan_for` либо None (tree reject), либо rejected>24; первое уже видно как `QUADPLAN: reason=…` каждый 30-й кадр.)

---

## 5) `world_transforms` reuse без epoch — есть ли счётчик/лог; что добавить

**Проверено (`Services/Compositor/Rust/src/presenting/layers.rs`):**
- `CachedRasterSpaceGeometry { tree_copy_number: u64, tree_copy_without_animation_samples: u64, geometry: Rc<RasterSpaceGeometry<'static>> }` (:288–292); кэш — `geometry_by_space: Vec<Option<CachedRasterSpaceGeometry>>` (:341), живёт в `Layers` между кадрами.
- `geometries_of_spaces(tree, scroll_offsets)` (:400–497): reuse, если
  `cached.tree_copy_number == tree.copy.number()` **ИЛИ** (`nodes_whose_scroll_offset_geometry_readers_read.is_some()` && `cached.tree_copy_without_animation_samples == tree.copy_without_animation_samples()`),
  и при этом offsets равны: для плановых узлов — сравнение offsets только `nodes_whose_scroll_offset_plan_reads` (:426–437), иначе — полное равенство `raster_scroll_offsets` (:438–448).
  При reuse: `cached.geometry.world.read_tree(tree)` (:450 — переключает `TreeRead` на новое дерево, а `EntriesWorkedOutAsRead` остаются от старого), `geometries.push(cached.geometry.clone())`, `continue`.
- **`structural_epoch` в условии reuse не участвует** — только `copy.number()` / `copy_without_animation_samples()`. `what_every_space_of_tree_shares` кэшируется по `tree_copy_without_animation_samples` (:468–479) — тоже без epoch.
- **Существующая диагностика (только при `gpu-diag.flag`, diag.log):** `DIAG TILE-REUSE space= anchor= nos= nzy=` (:452), `DIAG TILE-NEW space= anchor= nos= nzy=` (:499), `DIAG TILE-KEY-DELTA ...` (:444). **Счётчика/лога «reuse при несовпадающем structural epoch» и счётчиков reuse/new по причинам нет**; `structural_epoch` в `CachedRasterSpaceGeometry` не хранится.
- **Что добавить (предложение, diag-only, ~10–15 строк):**
  1. в `CachedRasterSpaceGeometry` добавить `structural_epoch: u64` (из `tree.structural_epoch`); при reuse сравнивать с `tree.structural_epoch`; при несовпадении — `crate::diag_log(&format!("TILE-REUSE-EPOCH-MISMATCH: space={} cached_epoch={} tree_epoch={} copy_same={} noanim_same={} reason={}", …))` + atomic-счётчик `REUSE_EPOCH_MISMATCH`;
  2. в `DIAG TILE-REUSE` добавить `epoch=ok|mismatch reason=copy|noanim` (какой путь сработал), в `DIAG TILE-NEW` — `epoch=…`;
  3. раз в 60 кадров (или в `QUADPLAN-AGG`-стиле) — `WORLD-REUSE: reuse_copy=… reuse_noanim=… new=… epoch_mismatch=…`;
  4. те же поля для `what_every_space_of_tree_shares` (кэш по `tree_copy_without_animation_samples`).
- **Зачем/как читать (0-code, diag.log):** wiki fast-scroll (структура не меняется) → ожидаем `TILE-REUSE reason=copy epoch=ok`; скролл с анимациями → `reason=noanim epoch=ok`; смена DOM/структуры → `TILE-NEW` (не reuse); если увидим `reason=noanim epoch=mismatch` при reuse → **баг-кандидат** (stale world transforms/geometry после структурного изменения — ровно то, о чём вопрос), тогда чинить (добавить epoch в условие reuse). Пока по коду reuse разрешён только при равенстве `copy_without_animation_samples` (что должно меняться при структурном изменении) — но это **не проверено данными**, нужен счётчик.
- (Замечание: `world.read_tree(tree)` при reuse меняет дерево у `WorldTransformsWorkedOutAsRead`, чьи entries уже посчитаны по старому; корректность держится на том, что offsets читаемых узлов равны и структура не изменилась — тот же инвариант, что проверяем epoch-счётчиком.)

---

## Итоги/что дальше
| # | Вопрос | Вердикт | Действие |
|---|---|---|---|
| 1 | `from_bytes`/транспорт display list | `from_bytes` — не прод-путь (только tree serialize + тесты). Прод: WebContent `write_packed_chunks` → anonymous shared buffer (`SharedDisplayList`) → Compositor `receive_packed_chunks_from_shared_memory` (валидация `validate_tape`, границы по `packed_chunk_sizes`), один буфер = один list. Err — только stderr (в logcat не идёт) + Misbehavior/drop; **счётчиков нет**; в 975 логах совпадений 0. | 0-code на устройстве невозможен без diag-патча; предложить `DISPLAYLIST-ERR/RECV` (могу добавить). |
| 2 | scroll в tile-key content hash | **Да, через `spatial_content_hash` → `write_matrix(draw_matrix)`** (offsets в world transform). Стабильно там, где offset не в matrix (inner raster space). | Лог: `DIAG TILE-NEW/REUSE/KEY-DELTA` + `QUADPLAN-PLAN` на флинге. |
| 3 | wheel 337/347/371 × dpp | **Опровергнуто:** все три ветки → `scroll_for_wheel_step_in_this_context`, скейл один раз на :511–512; прочие места тоже скейлят. | — (если W2a о другом — к отправителю delta/zoom). |
| 4 | `QUADPLAN-DROP` | В 0.5.8 причины дропа `rejected>24` не видны; **патч готов: `f3d747eeeec`** (diag-only; `QUADPLAN-DROP: n/rejected/max/accepted_quads/reasons`). | В следующую сборку; лог в landscape. |
| 5 | world_transforms reuse без epoch | Reuse по `copy.number()`/`copy_without_animation_samples` + offsets; **epoch не проверяется, счётчика нет**; есть только `DIAG TILE-REUSE/NEW`. | Добавить `structural_epoch` + `TILE-REUSE-EPOCH-MISMATCH`/`WORLD-REUSE` (предложение). |

**Артефакты:** этот файл; патч-скрипт `cand058/apply_059_quadplan_drop.py`; ветка `feat/059-quadplan-drop` @ `f3d747eeeec` (`/root/lb-b2`); `/root/lb-sb` не трогал.

---

## Сборка и 0-code прогон diag-ветки (16:34–16:52 VLAT) — СДЕЛАНО

**Коммиты (ветка `feat/059-quadplan-drop`, `/root/lb-b2`, от `3d93b1bb434` = финал 0.5.8):**
- `f3d747eeeec` — `QUADPLAN-DROP` (diag-only), `presenting/mod.rs` +34/−6;
- `a813f388c6d` — `DISPLAYLIST-ERR/RECV` (`core/messages.rs` +63/−…) + `structural_epoch` в `CachedRasterSpaceGeometry`, `TILE-REUSE-EPOCH`/`WORLD-REUSE`, `DIAG TILE-REUSE ... epoch=ok|mismatch reason=copy|noanim` (`presenting/layers.rs` +56/−…). Всё diag-only (только `diag_log`, при `gpu-diag.flag`), поведение не менялось.
- **APK:** `Limes-059-diag.apk` — 95 649 723 Б, sha256 `7b27ae61bc0eb89036abaaf085242d79dd43b4cd50281718b77179a76570fcb5`, vc55 / `0.5.8` (versionName не бампал), `build-059-diag.log` (314 с, gradle rc=0). Собран в lb-msaa; msaa Moto отдала (её матрица 120 ждала Wikipedia; к 16:40 wiki снова 200).
- **Moto (ZY22DZVLMC):** было `Limes-058-batchfix` vc52, флаги gpu-compositor-active+gpu-diag, stayon=7/timeout=1800000; поставлен `install -r` vc55/0.5.8; после прогона: **flags только `gpu-compositor-active.flag`**, stayon=0/timeout=60000, user_rotation=0/accelerometer_rotation=1, unlocked, focus LadybirdActivity (tenlux), **FATAL=0, crash buffer пуст** во всех 4 прогонах. Логи: `dirtydom/059diag-{wiki,tenlux,landscape-wiki,landscape-tenlux}-diag.txt` + скриншоты.

### Результаты (0-code, `gpu-diag.flag` → `files/diag.log`)

| прогон | DISPLAYLIST-RECV (ok/err) | WORLD-REUSE (total: copy/noanim/new, epoch_mismatch) | TILE-REUSE / NEW | QUADPLAN-AGG | QUADPLAN-DROP |
|---|---|---|---|---|---|
| **wiki portrait** (Main_Page, 6 флингов) | n=3: ok=3 **err=0**, bytes=96304 chunks=71 sent=54; `DISPLAYLIST-ERR`=0 | 180: 157/6/17, **mismatch=0** (last_epoch=ok) | 170 (epoch=ok reason=copy) / 17 (epoch=ok reason=new); `TILE-REUSE-EPOCH`=0; `TILE-KEY-DELTA`=0 | frames=60: hybrid=25 oldpath=35, accepted=9070, rejected=436 | **4 линии: rejected=39** (n=1..3; accepted=475, reasons={run-clip-nested:16, fill-rounded-ring:10, effect-mask-or-dead:8, stroke-path:2, inner-box-shadow:1, glyph-run-size:1, paint-scrollbar:1}), позже **rejected=35** (accepted=344, fill-rounded-ring:8…). `QUADPLAN: reason=ok`; `QUADPLAN-EXIT` 54 × reason=no-plan; CACHE hits=3 misses=51 build=40мкс |
| **tenlux portrait** (release-0.5.5, 6 флингов) | n=3: ok=3 **err=0**, bytes=85728 chunks=19 sent=1; ERR=0 | 600: 597/0/3, **mismatch=0** | 642 / 3; EPOCH=0; KEY-DELTA=0 | frames=300: hybrid=16 oldpath=284, accepted=3854, rejected=300 | **13 линий: rejected=27…41** (n=1..3: 27, accepted=303, reasons={fill-rounded-ring:26, paint-scrollbar:1}; later 41={fill-rounded-ring:40, paint-scrollbar:1}; n=300: 41). `QUADPLAN: reason=ok`; CACHE hits=2 misses=4 build=266мкс |
| **wiki landscape** (2345×960; `SWAPCHAIN: rotate → пересоздаём…`, user_rotation=1; 5 флингов) | n=3: ok=3 **err=0**, bytes=12888 chunks=19 sent=18; ERR=0 | 780: 752/9/19, **mismatch=0** | 788 / 19; EPOCH=0; KEY-DELTA=0 | frames=330: hybrid=2 oldpath=328 | **DROP=0** — план вообще None на tree-уровне: `QUADPLAN: tiles=false reason=paint-vector-image` (12×), `QUADPLAN-EXIT` 128 × reason=no-plan |
| **tenlux landscape** (2345×960; 5 флингов) | n=3: ok=3 **err=0**, bytes=85584 chunks=19 sent=19; ERR=0 | 240: 237/0/3, **mismatch=0** | 284 / 3; EPOCH=0; KEY-DELTA=0 | frames=180: hybrid=53 oldpath=127, accepted=13107, rejected=1020 | **7 линий: rejected=27** (n=1..3; accepted=303, **reasons={fill-rounded-ring:26, paint-scrollbar:1}**; n=120: 27) → wholesale drop → oldpath; `QUADPLAN: reason=ok`; EXIT 121 × no-plan |

### Что из этого следует (0-code выводы)
- **Инструмент работает:** `QUADPLAN-DROP` реально печатает `rejected`/`reasons`; `DISPLAYLIST-RECV` считает ok/err; `TILE-REUSE/NEW` получили `epoch=ok reason=copy|new`; `WORLD-REUSE` — итог по 60 событий.
- **Главное для landscape hybrid:** в landscape **tenlux** план есть, но `rejected=27` при `max=24` → wholesale drop; **всего 3 рана сверх порога**, и оба источника — `fill-rounded-ring: 26` и `paint-scrollbar: 1`. Т.е. для tenlux-подобных страниц hybrid в landscape отключается буквально из-за порога 24 и скруглённых прямоугольников. А **wiki в landscape** вообще не доходит до rejected-счёта: `reason=paint-vector-image` (tree-level reject, план=None) → `QUADPLAN-DROP` не печатается (нужен отдельный разбор `paint-vector-image` / vector-image ран в hybrid). Т.е. «landscape hybrid заморожен» — **две разные причины**: (а) wiki — tree-reject `paint-vector-image`; (б) tenlux — `rejected 27 > 24` из-за `fill-rounded-ring` (+scrollbar).
- **Portrait тоже дропается:** wiki portrait — hybrid 25/60 кадров (rejected 35–39: `run-clip-nested` 16, `fill-rounded-ring` 10, `effect-mask-or-dead` 8, `stroke-path` 2…); tenlux portrait — hybrid 16/300 (rejected 27–41, `fill-rounded-ring` 26–40). Т.е. на этих страницах hybrid и в портрете редко используется — рычаг для 0.5.9: `fill-rounded-ring` (добавить в quad-путь/учесть порог), `run-clip-nested`, `effect-mask-or-dead`; или пересмотреть порог 24 (осторожно: rejected-ран ~240 мкс → 27≈6.5 мс, потому и отсечка).
- **DISPLAYLIST:** на всех 4 прогонах (флинг + поворот) ошибок приёма display list **нет**: `ok=3 err=0` в каждом; `DISPLAYLIST-ERR` = 0. Т.е. Err на флинге 0-code не воспроизводится (и не должен на этих страницах); теперь если появится — будет строка в `diag.log` (`DISPLAYLIST-ERR: n=… ok=… kind=buffer|chunks|storage|epoch|contexts|fonts|frames|window|install|raster-… detail=…`).
- **TILE/epoch:** `epoch_mismatch=0` во всех прогонах; reuse идёт `reason=copy` (иногда `reason=noanim`: wiki 6/180, landscape 9/780 — с epoch=ok); `TILE-REUSE-EPOCH` ни разу. Т.е. **world/geometry reuse не пересекает structural epoch** на этих сценариях; `structural_epoch` в `CachedRasterSpaceGeometry` теперь есть и проверяется в diag. `DIAG TILE-KEY-DELTA`=0 — ветка `None` (полное сравнение offsets) не задействована (на обоих сайтах `nodes_…plan_reads` = Some → сравниваются только плановые узлы, delta-лог не пишется); при этом `TILE-NEW` всего 3–19 за прогон при сотнях `TILE-REUSE`: во время флинга offsets плановых узлов не менялись → геометрия/ключи не пересоздаются (согласуется с п.2: scroll на этих страницах идёт не через world matrix spatial-узлов, ключи стабильны, кэш работает).
- **SHA/файлы:** `Limes-059-diag.apk` sha256 `7b27ae61bc0eb89036abaaf085242d79dd43b4cd50281718b77179a76570fcb5`, 95 649 723 Б; коммиты `f3d747eeeec` + `a813f388c6d`; лог `build-059-diag.log`; `dirtydom/059diag-*`; Moto clean/unlocked (см. выше); ветка `feat/059-quadplan-drop` — кандидат на следующую сборку 0.5.9 (diag-only, можно черри-пикнуть в 059-ветку).
