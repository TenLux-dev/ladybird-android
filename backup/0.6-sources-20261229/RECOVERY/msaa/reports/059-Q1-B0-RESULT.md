# 059-Q1-B0-RESULT — Q1 B0 на 0.5.9 (vc57) + A/B S2-install (q4-jit-dev, task-230)

**Дата:** 28.12.2026 21:22–21:42 VLAT. **Бенч:** style-bench-r23 `?autorun`, 3001 узлов, 2000 getComputedStyle, median×5, Moto (`ZY22DZVLMC`, 120 Гц), `q1dep/q1_run.py q1 5 <label>` → `qa-055/page.log` (server.py на 8091), `am force-stop` + cold VIEW перед каждым прогоном.

## 1. B0 — перемер на 0.5.9 (vc57, `Limes-059-release.apk`)

`q1dep/q1-vc57.json`:
| run | getComputedStyle, мс | total, мс | opacityVar | classList | setAttr |
|---|---|---|---|---|---|
| 1 | 41.1 | 420.3 | 39.8 | 83.0 | 13.1 |
| 2 | 41.1 | 418.1 | 43.1 | 84.6 | 15.7 |
| 3 | 41.2 | 419.2 | 42.5 | 61.2 | 14.0 |
| 4 | 42.1 | 441.0 | 39.4 | 90.4 | 13.7 |
| 5 | 42.1 | 418.5 | 41.7 | 64.2 | 14.0 |

**Q1 median = 41.2 мс** (41.1–42.1; total 418–441; 0 crash/ANR; versionName 0.5.9, vc57). **Было 42.2 на vc53** (0.5.7) → −1.0 мс (шум/промежуточные правки). **Цель ≤35–40 не взята**: до 40 нужно ≥1.2 мс, до 35 — ≥6.2 мс.

**Разбиение (phase 0, diag-сборка `Limes-059-phase0-diag3.apk`, Moto, тот же бенч):** arrivals **11.8–12.8 мс**, из них `record_subtree_arrivals` **11.6–12.6 мс**; install (`install_restyled`, rows=3001) **5.8–6.2 мс**; pending=listed=3001 < MAX_LISTED_ARRIVALS=4096 → **large_batch=0**, `took_listed=1`; attr_updates **172 000** (20k classList + 20k setAttr × проходы; «+4.5 мс» к reads 1000..1999 — реальный след); остальные reads ~13–15 мс.

## 2. Рычаг S2 — 4 upstream install-коммита: собран, A/B → НЕ БЕРЁМ

Коммиты (все — CLEAN cherry-pick на 0.5.9 `88d40078ff45`, ветка **`feat/059-q1-install`**):
1. `614b47ef2aa3` — LibWeb: Stop invalidation at the leftmost compound’s own tests (`pipeline/invalidation.rs`, `pipeline/live.rs`)
2. `c6d9741a387a` — LibWeb: Look up a shadow root’s scope group during invalidation (`pipeline/live.rs`)
3. `9f0bbe219110` — LibWeb: Avoid queuing changed style records for installation twice (`pipeline/live.rs`)
4. `37c823821a11` — LibWeb: Append new style nodes directly to the registration table (`style_nodes.rs`)

Тест-билд: **`32edc8856f7f`** (`0.5.9-q1 test build`, versionName `0.5.9-q1`, vc57) → **`Limes-059-q1-install.apk`** — 95 651 971 Б, sha256 `34d10a9e1694d381246b4f7cfa1884873c0ea3443b8bd0d094cb679aec61ed32`, `build-059-q1-install.log` (329 с, rc=0).

**A/B на Moto (`q1dep/q1-q1install.json`):** getComputedStyle = 42.9 / 42.7 / 41.0 / 41.4 / 42.5 → **median 42.5 мс** (total 435–450; classList 76–85; setAttr 13–14) против **41.2** на 0.5.9 → **+1.3 мс (в шуме/хуже), выигрыша нет** → **S2 не берём** (по правилу q4:4 «нет выигрыша → не брать»). Гейты (13 стр/x500/wiki/pixel-diff) не гонялись — фикс отклонён по A/B; ветка остаётся для истории, в релиз не идёт.

## 3. Вердикт B0 и что дальше
- **Q1 на 0.5.9 = 41.2 мс** (цель ≤35–40 не взята; 0.5.8.1/0.5.9 без Q1-изменений — только security picks).
- **S2 install — закрыт: install 5.8–6.2 мс не является рычагом, дающим эффект** (4 upstream-коммита → 42.5 vs 41.2).
- **Остальные рычаги (оценка, не начаты — вне 2–4 ч таймбокса):**
  - **subtree/M1** (arrivals 11.6–12.6 мс — крупнейший кусок): large_batch=0 → порт `5326083521`+`042136da574` бенч НЕ ускорит (нужен отдельный разбор `record_subtree_arrivals`: почему 3001 узлов = 11.6–12.6 мс, ~4 мкс/узел); по Q1-RESIDUE это 1–2 дня с конфликтами. **Первый кандидат, если продолжать** — но сначала B0-разбор внутри subtree (0-code профиль/таймеры по фазам или perf), не слепой порт.
  - **attr-stream 172k / +4.5 мс reads** (S3→S4: fast-path `prepare_computed_style_and_layout_for_property`/`update_style_for_element(OnlyIfNeeded)`) — риск актуальности style flush (средний), эффект ≤4.5 мс.
  - **readings-rest ~13–15 мс** (M2 `.opacity` из Rust-биндинга) — 1–2 дня, потолок ~3–5 мс.
  - **band-clip/P1 — НЕ Q1-рычаг** (Q1-RESIDUE §«Чего не делать» п.3: другой трек rv2off/damage, не подмешивать).
- **Итог по правилу task-230 п.4:** ни один проверенный рычаг не дал ≥5% (S2 = −0%); **честно закрываю Q1-трек в рамках таймбокса с числами**; продолжение возможно только как отдельная задача «subtree/M1 B0-разбор → оптимизация» (1–2 дня) или attr-stream — по решению lead.
- **Устройства:** Moto — возвращён на **0.5.9 release clean** (vc57, gpu-compositor-active only, unlocked, tenlux, stayon 0/60000, crash 0) и передан msaa для Q2 A/B; Tecno — не трогал (0.5.9). lb-msaa — clean после моей сборки, затем msaa собирает Q2-прототип. Ветка `feat/059-q1-install` @ `32edc8856f7f` (не мержить).
