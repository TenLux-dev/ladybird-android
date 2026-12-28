# Q1-DEPARTURE / Q1 getComputedStyle — recovery-досье q1-perf-dev

_Составлено 29.12.2026 по памяти/контексту и E:-артефактам (в /root не заходил). Timebox-восстановление: только Q1-волна 0.5.7 (task-214, 27.12.2026 08:20–11:10 VLAT). В 0.5.8–0.5.10 (band-clip, Q1 P1 и пр.) я не участвовал — см. §7._

## 0. Что это и что сохранилось

**Задача:** Q1 = `getComputedStyle` на Moto (style-bench-r23, 2000 чтений) 47.0 → цель ≤35–40 мс. Итог: **46.7 → 41.8 мс (−4.9, −10.5%) на vc51** (`Limes-057-vc51-arm64.apk`, sha256 `b093de0c4ed6696550c9fbc2ccb8e7d811d26f0b43b0243dd79f20c40487acc2`), цель не достигнута (осталось 1.8–6.8 мс). Полный отчёт: `release-057\Q1-DEPARTURE-RESULT.md` (копия рядом: `q1-perf-patches\Q1-DEPARTURE-RESULT.md`).

**Всё, что нужно для восстановления, лежит на E: (не в /root):**
- `release-057\q1dep\upstream\<sha>.patch` — **полные upstream-патчи** всех портированных коммитов (git show, 72 шт.; нужные 21 — также разложены по порядку в `RECOVERY\q1-perf-patches\upstream-NN-<sha>.patch`).
- `RECOVERY\q1-perf-patches\q1-perf-apply-manual.py` — **наши ручные правки patch #2** (sharing одинаковых inline-деклараций + opacity fast path + length fast path), применяются к дереву после upstream-патчей, идемпотентно.
- `RECOVERY\q1-perf-patches\orig-*.py|sh` — оригинальные скрипты (31_patch2.py, 32_patch2b.py, 36_opacity2.py, 40_diag.py, 41_diag_cxx.py, q1_run.py, diag_probe.py, picks_qa_q1.py, x500_q1.py, 20_build.sh, 21_restore.sh, 16_commits.sh, 30_up3.sh, 51_apply_arrivals.sh, 60_branch_q1b.sh, 61_vc51.sh).
- `RECOVERY\q1-perf-patches\q1d1.combined.patch` — единый diff patch #1 (10 коммитов) на старую vc47-базу (справочно; для применения — upstream-патчи по порядку).
- `release-057\q1dep\*.json` — сырые замеры (q1-q1base, q1-q1dep, q1-q1d2b, q1-q1d3, q1-vc51), `q1dep\diag\*` — диагностические логкаты/логи, `q1dep\regress*` — 13 страниц/x500.
- `release-057\q1dep\Limes-057-vc48-*.apk` и `release-057\Limes-057-vc51-arm64.apk` (копия в q1dep) — билды (сам APK не пересобрать без кода, но sha/размер для сверки есть).
- `media-test\q1dep-split.html`, `media-test\q1dep-reads.html` — диагностические страницы (живы на E:).

## 1. Ветки и коммиты (как было в /root/lb-q1, для сверки/пересоздания)

SHA старые (репо в /root утрачен) — пересоздаются применением патчей; порядок и сообщения ниже.

| ветка | что | tip |
|---|---|---|
| `feat/q1-departure` | vc48-база (`6a17a57d1ab`) + patch#1 (10) + patch#2 (6) + patch#3 arrival (9). История порта «как есть» | `1232da48610` |
| `feat/vc50-q1` | всё (25 коммитов) rebase на `6dd54850acf` | `38b0f88ac1b` |
| **`feat/vc50-q1b`** | `feat/vc49-noextras-p4` @`6dd54850acf` + **16 коммитов (patch#1+#2, без arrival)** — **из неё собран vc51** | **`fc603b33b09`** |
| `feat/vc51` | `feat/vc49-noflap` @`72905e08d6c` + `q4min\p4-fixes-only.patch` (коммит `129e65972ad`) + 16 Q1; **не использована** (noflap-тест контаминирован QA; extras снимаем полностью) | `06a86ff3c96` |
| теги | `q1-d2` = `3307c61415a` (контент patch#1+#2 до rebase), `q1-diag-1` = `c34de60ecf4`, `q1-diag-2` = `19ff21a7200` (diag-сборки, в прод не шли), `vc51-base` = `129e65972ad` | |

**База vc51:** `feat/vc49-noextras-p4` @`6dd54850acf` = `feat/vc49-noextras` @`7f621320dad` + 3 P4-коммита (`63bebfed49a`, `f80c48ebeef`, `6dd54850acf`). `feat/vc49-noextras` = vc49 `d36213017c3` + revert extras (`f26dc265f44`, `a6ef953d400`, `7a98b20e69c`, `b725e093280`, `7f621320dad`) — т.е. vc49 без extras (Flap/typed-array/style-port), но с present-FIFO-фиксом, DNS-probe, p4-фиксами. Если этих SHA/веток в восстановленном репо нет — см. §5 (рецепт).

## 2. Точный состав правок

### 2.1 Patch #1 — 10 upstream-коммитов (departure/remove + invalidation/projection)
Применять по порядку (файлы `upstream-01…10-*.patch`), затем commit. Все — upstream `LadybirdBrowser/ladybird`, 12-14…12-15, на нашу базу 12-14 легли чисто (`git apply`), конфликтов не было.

| № | SHA | сообщение | файлы |
|---|---|---|---|
| 01 | `bdeaf37dc74` | Read the old parent's state on demand during removal | Rust/src/dom/remove.rs, steps.rs |
| 02 | `1138abd4d3` | Decide whether slots can change once when unlinking a node | remove.rs |
| 03 | `97df95cb5a9` | Leave unstyled descendants out of removal reports | DOM/Node.cpp, css/style/departure_walk.rs |
| 04 | `8f5a4884abb` | Find the next sibling that kept its order in one pass | css/style/pipeline/live.rs (+unit test) |
| 05 | `6b37a154e3b` | Reuse style damage for repeated changes between two records | pipeline/install.rs, style_invalidation.rs (+test) |
| 06 | `f58817f7c8d` | Track style writes in one set until a geometry read | pipeline/projection.rs (+test) |
| 07 | `77da683ac39` | Check the tree scope and slot before editing fact lists | pipeline/projection/writer.rs |
| 08 | `d92181715ae` | Write just the changed link of a neighboring element | projection_writes.rs, writer.rs |
| 09 | `3d589d8d0f0` | Find moved subtree roots in the written style rows | inputs.rs, projection.rs (+test) |
| 10 | `f8f2ed58bce` | Collect retired style nodes once | inputs.rs, ordering.rs |

### 2.2 Patch #2 — 3 upstream + наши ручные правки (именно он дал −4.5 мс)
Upstream (`upstream-11…13-*.patch`), порядок: 250e6d8f930 → 30ff67c900f → 87610cf8c46:
- 11 `250e6d8f930` Reuse an element's matches when revalidating a shared style
- 12 `30ff67c900f` Skip revalidating pseudo-classes covered by style sharing
- 13 `87610cf8c46` Ignore trailing classes no selector tests when sharing styles

Затем **`python3 q1-perf-apply-manual.py`** (из корня дерева; идемпотентно; все old→new строки внутри — точные). Что меняет:
1. **`Libraries/LibWeb/Rust/src/css/resolved_value.rs`** — opacity fast path в ДВУХ местах:
   - `impl ResolvedValueBox::resolved_value` (box-вариант): перед комментарием `// If the border-style…` добавить
     `property_id::OPACITY => number(f64::from(self.style.effects().opacity)).into_arc(),`
   - `rust_resolved_value_of_style` (no-box; основной путь `getComputedStyle().opacity`): перед `_ => computed(),` добавить
     `property_id::OPACITY => number(f64::from(effects.opacity)).into_arc(),`
   - ⚠️ Важно: `number(...)` возвращает `RetainedStyleValueData`, нужен `.into_arc()` (первая сборка падала E0308 — исправлено коммитом «Fix return type…»).
2. **`Libraries/LibWeb/CSS/CSSStyleProperties.cpp`** — `computed_custom_property_names()`: после `auto registration_generation = …` вставить ранний возврат при `!data && registration_generation == 0` (пустой список имён без HashTable/сортировки; для `.length`; в style-bench `.opacity.length` — это JS String.length, т.е. в Q1-бенче путь не участвует).
3. **`Libraries/LibWeb/Rust/src/css/style/element_declarations.rs`** — новый `pub(super) fn same_inline_declarations(&self, left, right) -> bool` после `fn inline_block`: сравнивает inline-блоки по `properties().entries()` и `RetainedStyleValueData::slice_from_shared(values())` без построения cascade data (адаптация upstream `21eaffbe679`+`6f371c5872e`).
4. **`Libraries/LibWeb/Rust/src/css/style/pipeline/sharing.rs`**:
   - doc-комментарий: «…and the same inline declarations»;
   - `key_of`: из bail-списка убрать `ElementDeclarationKind::InlineStyle` (остаются `custom_declarations` и `[PresentationalHint, SvgPresentationAttribute]`);
   - `SharingCache::find`: сигнатура `(state: &RetainedState, node: StyleNodeID, key, facts, revalidate)`, внутри `let projection = &state.projection;` и в `rposition` условие `candidate.key != *key || !state.element_declarations.same_inline_declarations(node, candidate.identity)`.
5. **`Libraries/LibWeb/Rust/src/css/style/pipeline/traversal.rs`** — вызов: `self.sharing.find(context.state, node, key, facts, || {`.

### 2.3 Patch #3 — arrival-серия (8 upstream + 1 fix) — **эффекта не дала, в рекомендацию НЕ входит**
Ставилась на vc48-базу поверх patch#2 (`feat/q1-departure`): `upstream-14…21-*.patch` по порядку:
`abafc740534` (direction once on arrival), `b3d3570a7df` (install host facts when writing arriving element), `e2781addb31` (Publish new text nodes with their style identities), `34bfb44bde2` (share traversal stack), `104cf9587e3` (invalidate cached languages), `4713012987b` (track arriving elements needing publication), `442633d27cd` (skip top-layer scan when empty), `0008fd301de` (walk marked subtrees for large batches of style arrivals).
**Fix после 0008fd301de:** в `Libraries/LibWeb/Rust/src/css/style/arrivals.rs` (функция `common_ancestor`) в нашей базе нет `NodeRef::is_document()` — заменить
`a.is_document()` → `a.class_id().is_a(crate::dom::node_class::NodeClassId::Document)` (и так же для `b`).
Результат: Q1 42.5 vs 42.2 — в шуме; на vc51 не включалось (ветка vc50-q1b без него). Можно не восстанавливать.

### 2.4 Диагностика (временная; в прод-ветки не входила)
`orig-40_diag.py` (таймеры Rust: `flush.rs` → Q1FLUSH/Q1INVAL в `files/q1diag.log`; `CSSStyleProperties.cpp` → Q1READ в logcat) и `orig-41_diag_cxx.py` (таймеры C++ `UpdateStyle.cpp`: Q1UPD — beginInputs/engine/arrivals/prepare/run/install). Нужны только если продолжать Q1-волну (см. §6). Коммиты diag — только теги `q1-diag-1/2`.

## 3. Числа (для проверки после восстановления; Moto G60s, style-bench-r23, 2000 reads, warm-up+median3, n=5, vc48/JIT ON)

| билд | getComputedStyle, мс | median |
|---|---|---:|
| baseline vc48 (`6a17a57d1ab`) | 47.1 / 47.1 / 46.6 / 46.7 / 45.9 | **46.7** |
| patch #1 (10 коммитов) | 45.2 / 44.8 / 45.8 / 45.0 / 45.7 | 45.2 |
| patch #1+#2 (`q1d2b`) | 42.1 / 41.6 / 42.2 / 44.4 / 43.4 | 42.2 |
| patch #3 (`q1d3`, arrival) | 43.4 / 41.6 / 42.5 / 41.8 / 42.8 | 42.5 (нет эффекта) |
| **vc51 (`feat/vc50-q1b`)** | 41.7 / 42.1 / 41.8 / 41.6 / 41.8 | **41.8** |

Регресс на контенте patch#1+#2: 13 страниц ALL PASS (133/63/52/48/51/55/57/46/66/17/59/60/37; fail 0, crash 0); x500 q1d2b 100.8/98.5/104.2 (med 100.8) vs baseline vc48 102.1/92.2 (med 97.2) — без регресса, FENCE чист; unit: `cargo test --lib --features libcompositing_rust/math-stubs` (из `Libraries/LibWeb/Rust`): на vc51-ветке **1464 passed / 4 failed** (те же pre-existing: `css::inline_style_blocks::tests::{a_hit_costs…, own_text_costs…}`, `css::parser::memory_tests::parsed_sheet_bytes_per_unit`, `painting::visual_animation_builder::tests::publishing_keeps_the_anchor…`), на vc48+patch#2 — 1468/4 + 4 стиль-порта PASS. Test262 не гонялся (LibJS не тронут).

Декомпозиция (diag2): первый `getComputedStyle` после flush 24.2 мс = publish arrivals 11.4–11.6 + run_style_update 11.2–14.9 (install_restyled 5.9–6.5, invalidate 1.6–1.9, drain+apply 2.2–2.5) + begin 0.5–1.2 + prepare 0.85; steady `.opacity` getter 5.16 мкс (prep 2.64, value 1.2, get_property_internal 1.08), gcs-объект 1.1–1.2 мкс; 1999 чтений ~13–15 мс.

## 4. Как собрать/проверить (рецепт)

1. Взять базу `feat/vc49-noextras-p4` (или актуальный аналог: vc49−extras + p4-fixes) → ветка (напр. `feat/vc50-q1b` / `feat/vc51`): применить `upstream-01…13` по порядку, затем `python3 q1-perf-apply-manual.py`, `git add -A && git commit`.
   - Если базы с p4 нет: `vc49` @`d36213017c3` + revert extras (или `feat/vc49-noextras`) + p4-фиксы (q4min: `63bebfed49a`, `f80c48ebeef`, `6dd54850acf`; на noflap-базе — `q4min\p4-fixes-only.patch`).
   - Если p4-фиксы не нужны для Q1-проверки — patch#1+#2 работают и на чистом `6a17a57d1ab`/`d36213017c3` (проверено: q1d2b = 42.2 на vc48-базе).
2. Сборка APK (тёплый build-dir): `orig-20_build.sh <ref> <apk-name> <log-name>` — шаблон: `ANDROID_HOME=/root/android-sdk`, `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`, PATH с `/root/.cargo/bin`, signing из `/mnt/e/Workspace/_private/ladybird-signing.txt`, в `UI/Android/build.gradle.kts` добавить `-DENABLE_JS_JIT=ON`, `./gradlew :assembleStandardRelease --max-workers=10 --no-daemon --console=plain`, забрать `build/outputs/apk/standard/release/*.apk`. `orig-21_restore.sh` — как возвращали ветку/чистили JIT-флаг.
3. Замер: `python E:\...\q1dep\q1_run.py q1 5 vc51` (нужен сервер `qa-055/server.py` на 8091 + `adb reverse tcp:8091`; Moto; ждёт `test=stylebench` в `qa-055/page.log`). Ожидание: median ~41.8 (range ~41.6–42.1).
4. Регресс: `picks_qa_q1.py tests q1d2b` (13 страниц; пишет в `q1dep/regress/`), `x500_q1.py 3` (x500; `q1dep/regress-x500/`), unit — команда в §3.

## 5. Что могло потеряться (в /root) и не дублируется на E:
- git-репозиторий/worktree `/root/lb-q1`, ветки/теги/коммиты (§1) — пересоздаются по §4;
- `Build`-артефакты и APK-сборка — пересобрать;
- `q1dep/diag/*` (diag-логкаты), `q1dep/upstream/*`, `q1dep/*.json`, `q1dep/regress*` — **живы на E:** (проверено 29.12);
- `media-test/q1dep-split.html`, `q1dep-reads.html` — живы на E:.

## 6. Что осталось / рычаги (если продолжать Q1)
- **publish pending arrivals 11.4–11.6 мс** — крупнейший остаток; arrival-серия (patch#3) его не сдвинула; нужны таймеры внутри `take_in_pending_style_arrivals`/`record_subtree_arrivals`; не портированы (конфликты): `5326083521` (batch style node registration), `042136da574`, `40dfb09f928`, `cfde81d5dca`, `f9ab91ecfb6`, `da4e00d539f`.
- **install_restyled 5.9–6.5 мс** — кандидаты (применяются чисто, не собраны): `9f0bbe21911`, `37c823821a1`, `614b47ef2aa`, `c6d9741a387`; конфликтуют: `094e1ef2592`, `51f538b147`, `fa515a56371`, `335490ce509`, `a58cd6bad16`, `4a495d067bb`, `45d4116c2c3`.
- **чтения ~13–15 мс**: `.opacity` getter 5.16 мкс (prep 2.64, value 1.2, get_property_internal 1.08) — ускорять `prepare_computed_style_and_layout_for_property`/read fast path; +4.5 мс к чтениям от classList/setAttr прошлого раунда (не объяснено).
- remove-серия (`94126cf1c8`, `cbed8b5eda`, `e70fbdfcc0`, `cc15811539`, `5943a26e3b`, `46d18f6b05`, `0e036754ef`) не портирована (конфликты; зависят от `23a03a3dcc8` inertness) — эффект на Q1 малый (remove ~4–6 мс вне Q1-фазы).

## 7. Что НЕ моё
- 0.5.8–0.5.10 (band-clip, Q1 P1, scrollbar, ASurface и пр.), `q1dep\q1-vc57.json` (кто-то запускал мой `q1_run.py` позже), `q1dep\q1-q1install.json` — не мои правки/замеры; после 27.12 ~11:10 я в задачах не участвовал. Всё моё — в §2–§4.
