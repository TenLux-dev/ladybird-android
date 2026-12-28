# ACCUM-054 — combined staging 0.5.4-candidate (без бампа): A4-pool+depth + A3 prod + per-site zoom

**Дата:** 2026-12-25, 22:10–22:22 VLAT · **Исполнитель:** q4-porter · **Задача:** task-123 (NIGHT-5)
**Статус: staging-кандидат для 0.5.4, НЕ опубликован и НЕ запушен; версия НЕ бампалась — 0.5.3 / vc43** (утром решить о бампе). `release/0.5.3` и feat-ветки не тронуты; main `/root/lb020-gpu` после сборки — clean `release/0.4.8`.

## 1. Ветка, состав, merge

- **`feat/accum-054` @ `6413a05482c`** — от `feat/compute-prod-054` @ `28529813e61` (release/0.5.3 + A4-pool+depth + A3 prod increment), затем **`git merge --no-ff feat/persite-zoom-054`** (@`605e2553fb4`) → merge-коммит **`6413a05482c`** (родители: `28529813e61` + `605e2553fb4`).
- **Конфликтов не было** (`merge rc=0`, `--diff-filter=U` пуст): compute-prod меняет Rust/IDL/VM/тест (`Libraries/LibWeb/Bindings/Rust/src/web_gpu/*`, `Libraries/LibWeb/WebGPU/*.idl`, `idl_files.cmake`, `libwgpu_poc.a`, `Tests/LibWeb/WebGPU/webgpu-compute-fill-sum.html`), zoom — Kotlin + один JNI-геттер (`SiteZoomStore.kt`, `WebView.kt`, `WebViewImplementation.kt`, `WebViewImplementationNativeJNI.cpp`); пересечений файлов нет — обе стороны сохранены целиком.
- **Сосуществование:** Android-сборка merged-дерева — rc=0 (Rust-биндинги WebGPU/IDL + VM-либа + Kotlin zoom + JNI компилируются/линкуются вместе); host Test262 — см. §3; функциональный смоук zoom + compute/A4 — QA task-124 на Moto.
- **Коммиты `release/0.5.3..feat/accum-054` (4):**

| sha | что |
|---|---|
| `b6235603846` | WebGPU A4-pool + depth24plus+MSAA: MSAA on many canvases, depth with matching sample count (ветка `feat/msaa-pool-054`; 4 файла +19/−26: `gpu_texture.rs`, `gpu_device.rs`, `gpu_command_encoder.rs`, `libwgpu_poc.a` 51 547 078 → 51 547 264) |
| `605e2553fb4` | Android: per-site zoom - remember page zoom per host (W3) (4 файла +225/−17: `SiteZoomStore.kt` новый, `WebView.kt`, `WebViewImplementation.kt`, JNI `nativeGetZoomLevel` +11) |
| `28529813e61` | WebGPU A3 compute prod increment: in-tree fill+sum page, adapter caps, kind→usage gate (11 файлов +542/−5: `GPUSupportedLimits.idl` новый, `gpu_supported_limits.rs` новый 190, `gpu_adapter.rs`, `gpu_bind_group_layout.rs`, `gpu_buffer.rs`, `gpu_command_encoder.rs`, `gpu_device.rs`, `gpu_texture.rs`, `mod.rs`, `GPUAdapter.idl`, `idl_files.cmake`; VM `caps <seq>`, `libwgpu_poc.a` → 51 549 000; in-tree `Tests/LibWeb/WebGPU/webgpu-compute-fill-sum.html` 258 строк) |
| `6413a05482c` | Merge branch 'feat/persite-zoom-054' into feat/accum-054 |

`git diff --stat release/0.5.3..feat/accum-054` = **17 файлов, +786/−48** = A4-pool/depth + A3 prod (13 файлов +561/−31) + per-site zoom (4 файла +225/−17); ничего лишнего (UI/Android только zoom-4; LibJS/CMake/версии/строки не менялись). База `release/0.5.3` @`8f91b776488`; `release/0.5.2` @`04679ec9491` не тронута; feat-ветки: `compute-prod-054` @`28529813e61`, `persite-zoom-054` @`605e2553fb4`, `msaa-pool-054` @`b6235603846`, `unified-053` @`6d817433534` — не менялись.

## 2. Что входит в 0.5.4-candidate (сверх 0.5.3)

- **A4-pool + depth24plus + MSAA** (`b6235603846`; отчёт `q4-team/WEBGPU-A4-POOL-DEPTH.md`, QA `WEBGPU-A4-POOL-QA.md` GO): MSAA 4× теперь **на многих канвасах** (9 MSAA-канвасов 3×3 — PASS 14/14, 9 разных M sampleCount 4, все 9 кадров, пиксель-чек 9/9 плиток); **depth24plus + MSAA 4×** (PASS 4/4: near побеждает far в пересечении); `bgra8unorm` texture → `NotSupportedError` (C всегда rgba8unorm, bgra-resolve не применим); `?samples=2` не поддерживается устройством (wgpu: для rgba8unorm гарантированы 1 и 4; Mali держит 4×) — не баг.
- **A3 compute prod increment** (`28529813e61`; отчёт `q4-team/A3-COMPUTE-PROD.md`): `GPUAdapter.limits` / `GPUSupportedLimits` (ленивый запрос caps через VM-mailbox `caps <seq>`, кэш, до ответа — WebGPU-дефолты), workgroup size по caps (256/128), kind→usage gate для buffer/texture/bind-group-layout, in-tree страница `Tests/LibWeb/WebGPU/webgpu-compute-fill-sum.html` (fill+sum, проверка результата). Ограничения — как в `A3-COMPUTE-PROD.md` / `WEBGPU-A3-COMPUTE-PROBE.md`.
- **Per-site zoom** (`605e2553fb4`; отчёт `q4-team/PERSITE-ZOOM.md`, QA task-120 — идёт/основной сценарий зелёный): SharedPreferences map host→% (50–300, меню шаг 10%; ключ = host в нижнем регистре, без порта/схемы, субдомены раздельно; 100% = нет записи); применяется на завершении загрузки главного фрейма (навигация/reload/back-forward/новая вкладка); меню синхронизировано с фактическим масштабом; per-tab независимость (другие открытые вкладки не меняются до своей загрузки); «Сбросить масштаб (100%)» = 100% + удалить запись сайта; error page — 100%; about:/srcdoc не сохраняются; приватные вкладки — общая карта; отдельной «Очистить данные» в UI нет.
- База: 0.5.3 (`8f91b776488`): bookmarks W1/W2, WebGPU A9/A2/A5/A4 MSAA probe/A3 compute probe, JIT threshold 100.

## 3. APK (vc43/0.5.3, TenLux, JIT ON) — **в `q4-team/accum-054/`**

| | |
|---|---|
| Файл | **`accum-054/Ladybird-053-accum-054.apk`** |
| Размер | **95 297 721 Б** (95.3 МБ) |
| sha256 | **`1e9e6d850b95f39c62c155fb1fbb6fda6934f241336aaa6b2d7c6ead70012697`** |
| badging | `tech.tenlux.ladybird`, **versionCode 43**, **versionName 0.5.3** (без бампа) |
| подпись | apksigner OK: CN=TenLux, cert sha256 `340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917` |
| сборка | `:assembleStandardRelease --max-workers=10 --no-daemon --console=plain` (main-worktree `/root/lb020-gpu`, инкрементально от per-site zoom сборки; Rust LibWeb/IDL + link + Kotlin) → **rc=0, 524 с** (21:59:36→22:08:20); JIT ON (временный `-DENABLE_JS_JIT=ON`, gradle возвращён → tracked-clean); лог `accum-054/build-standard.log` |
| git | ветка `feat/accum-054` @ `6413a05482c`, tracked-clean; main после сборки — `release/0.4.8` clean |

Размер к 0.5.3: 95 287 417 → 95 297 721 (+10 304) — A4-pool/depth + A3 prod + zoom.

## 4. Host Test262 JIT — чистый прогон

Host-дерево `/root/lb-porter-host` (`host-tests/q4-p1b-porter`): было `d58a7967564` (merge release/0.5.3), затем **merge `feat/accum-054` → `1d44fda3291`** (0 конфликтов; host-only; libpsl-workaround сохранён). Прогон **после** Android-сборки, без параллельных ninja/gradle (проверено `ps`).

- `ninja -C Build/host-jit-q4p -j 12 test262-runner` → **rc=0, 0 с, «no work to do»**: host-цель `test262-runner` собирает LibJS/раннер и **не включает LibWeb/WebGPU** (`CMAKE_HOME_DIRECTORY=/root/lb-porter-host`; в дереве нет целей LibWeb-биндингов); в accum-054 нет изменений LibJS (`Libraries/LibJS/**` не менялись — только LibWeb Rust/IDL/VM + Kotlin zoom), поэтому бинарь тот же, что у 0.5.3 (timestamp 20:08:20), пересборка не требовалась. Это ожидаемо, не пропуск: host Test262 проверяет LibJS JIT (и он не изменён), а A3 prod IDL/Rust-биндинги проверены Android-сборкой (rc=0) и QA на Moto (task-122/124).
- full Test262 JIT (`main.py -j … -t /root/test262 -c 12 --timeout 10 --silent --summary --json --per-file`): **45 с** (22:09:04→22:09:49), rc=0, stderr 0 Б, duration **42.96 с** → **53 530 PASSED / 579 FAILED / 2 SKIPPED / 0 TIMEOUT / 0 PROCESS / 0 METADATA / 0 HARNESS / 0 RUNNER**; per-file (54 111) **diff 0** vs baseline-0.4.8-jit и **diff 0** vs ROUND38-jit; non-PASSED set == baseline (581). Артефакты: `accum-054/test262/{host-build.log,results.json,perfile.json,err.txt,compare.txt,binary.txt}`.

## 5. Оговорки (честно, для notes/QA/утреннего решения)

- **A4-pool/depth:** MSAA 4× на 9 канвасах — pool-демо (`webgpu-053-msaa-pool.html`, PASS 14/14) + depth-демо (`webgpu-053-msaa-depth.html`, PASS 4/4); `?samples=2` не поддерживается устройством (wgpu validation: только 1 и 4 для rgba8unorm) — не баг; `bgra8unorm` texture → NotSupportedError (C всегда rgba8unorm); MSAA/depth — в объёме демо/пула, не общий случай WebGPU.
- **A3 prod:** `GPUSupportedLimits` — caps через VM-mailbox (900 мс таймаут), до ответа — дефолты; kind→usage gate; in-tree страница `webgpu-compute-fill-sum.html`; compute/storage — в объёме демо/страницы; полный QA A3 prod — task-122 (q4-qa), здесь combined-смоук — task-124.
- **Per-site zoom:** масштаб применяется на завершении загрузки главного фрейма (во время загрузки кратко 100%); ключ — только host (порт/схема игнорируются, субдомены раздельно); per-tab, не site-live (другие открытые вкладки меняются только при своей загрузке); «Сбросить» = 100% + забыть сайт; error page 100%; about:/srcdoc не сохраняются; приватные вкладки — та же карта; отдельной «Очистить данные» в UI нет; подробно — `PERSITE-ZOOM.md` §5. QA task-120 — см. ниже.
- **Версия не бампалась:** APK — 0.5.3/vc43 (0.5.4-кандидат по коду); утром — решение о бампе 0.5.4/vc44/izzy1040 и публикации (публикацию делает lead).
- **QA task-120 (per-site zoom, `PERSITE-ZOOM-QA.md`): GO с оговорками** для `b4f98ba4…` (`feat/persite-zoom-054` @605e2553fb4) — подтверждены git/APK и сценарии A=127.0.0.1:8091 / B=localhost:8091: 100→120 → reload/nav/порт 8092/BACK/forward/new tab/restart/reset/пересоздание 110; не закрыты в task-120: края 50/300, per-tab независимость, error page→100, about/new-tab→100, EN/light (сбой `uiautomator`, не Limes) и регрессии WebGPU/bookmarks/search на persite-сборке — покрываются task-122 (compute-prod) и **task-124 (accum-054)**; QA по возможности добьёт края/per-tab на accum-054. task-117 закрыт.
- **QA task-124 (`q4-team/ACCUM-054-QA.md`, скрины/логи `accum-054/qa/`): ВЕРДИКТ GO для 0.5.4-candidate** (`1e9e6d85…`, `feat/accum-054` @6413a05482c). Moto возвращён на published 0.5.3/vc43 (22:39:22), лаунчер, flags 0, crash-буфер пуст.
  - Git: accum-054 = merge persite-zoom @605e2553fb4 → compute-prod @28529813e61; diff vs compute-prod = 4 файла +225/−17; vs release/0.5.3 = **17 файлов +786/−48**; release/main не тронуты; APK 95 297 721 Б sha совпал, vc43/0.5.3.
  - **Per-site zoom персистится через установку/перезапуск:** после установки accum поверх данных persite-теста хост `127.0.0.1` остался в сохранённых **70%** → WebGPU-слои отрисовались в 0.7× (pool 560×476, depth 630×630, A3 420×262, i5-two 525×525/945×525), демо при этом PASS; меню «Увеличить» 70→80%, reset→100%; далее 100%.
  - **Всё вместе:** A4-pool **14/14** + pixcheck **9/9** (rect 140,844,800,680); depth **4/4** + pixcheck **PASS** (90,801,900,900; near green (51,217,102), far (242,64,51), AA 1687); **A3 prod 8/8** (WG=256, sum 1578496, caps 384/…/msaa [1,4,8], negative kind3/4, uncaptured 0); A4 1× 5/5 + 4× 6/6 + pixdiff PASS; A5 11/11, A9 4/4, A2 6/6, A1 7/7, i4/i6/i5-two; **bookmarks/search** (Всего 7, `example` → 5 из 7, × → 7); **per-site:** A 100→120, reload 120, B 100, BACK A 120, reset 100, reload 100; r35/r41 186/186·124/123 (27/26); 13 страниц зелёные (r32 48/48, r33 51/51); zoom/recent ок; 0 крашей.
  - **x500 ×3: 82.1 / 104.1 / 102.6** — провал в первом прогоне (lo 74.4), дальше ≥102.6; FENCE все три чисто, bad=0 crash=0. Сводно с compute-prod (104.2/98.8/79.3) и msaa-pool (101.0/103.2/103.6): провалы в разных прогонах, соседние ≥103, FENCE чист → средовой/частотный шум, не код (в отчёте QA §4.1).
  - **Оговорки QA:** края 50/300, per-tab независимость, error page/about, EN/light на accum не добивались (lead: не тратить время при uiautomator-риске) — остаются как в `PERSITE-ZOOM-QA.md` §3; A3 на accum снят при zoom 70% (PASS 8/8), при 100% — на compute-prod (A3-COMPUTE-PROD-QA); пиксель-чеки калиброваны на 100% слой. **Красного нет.**
  - Примечание для QA/демо: сохранённый per-site zoom != 100% масштабирует и WebGPU-слои (canvas backing/CSS), поэтому размеры слоёв в логах могут быть 0.7× — это ожидаемое поведение per-site zoom, не регресс.

## 6. Что осталось

- QA **task-124** (q4-qa, после task-122): combined-смоук — A4-pool 9 MSAA PASS 14/14, depth PASS 4/4, A3 prod compute (in-tree fill+sum, caps/limits), **per-site zoom** (100→120→reload/навигация/back-forward/new tab/restart, per-tab, reset, края 50/300, ключ host), A9/A2/A5/A1, i4/i5/i6, r35/r41, 13 страниц, x500, zoom/recent, 0 крашей; скрины/логи.
- После QA — утреннее решение о 0.5.4-бампе и публикации (не мной); `release/0.5.3` не тронута; `feat/accum-054` @6413a05482c готова; ничего не пушил/не публиковал.
