# FULLSRC-REVIEW-PORTER — независимый технический аудит full-source staging Limes 0.5.4

**Дата:** 2026-12-26, 02:37–03:45 VLAT · **Исполнитель:** q4-porter (read-only) · **Задача:** task-133
**Объект:** `/root/limes-src-stage`, ветка `android`, HEAD **`d27668d65d2609a4ccea4a0c381dac3875a5d0bc`** (4 коммита), worktree clean. **Ничего не менял/не пушил/default не трогал; владельцу не писал.** Отчёт `FULLSRC-STAGING.md` использован только как список заявлений — всё ниже проверено заново (команды/выборки — в `q4-team/fullsrc-review/`).

## 0. Вердикт: **GO с правками** (блокеров для push нет; 2 важных правки до публикации/анонса full-source)

Сам staging-репозиторий целостен, чист, без секретов, соответствует `release/0.5.4` (1:1 + overlay), ключевые sha совпадают, портируемость сборки подтверждена частичным configure. **Но перед публикацией/анонсом стоит поправить:**
1. **README ссылается на удалённый workflow и утверждает, что CI работает** (битый badge/ссылка + `upstream/NOTE.md` устарел) — после `d27668d6` (удаление `.github/workflows`) README §CI и бейдж ведут на несуществующий `.github/workflows/patch-series.yml`; `upstream/NOTE.md` всё ещё пишет, что upstream workflows на месте и `patch-series.yml` добавлен.
2. **`limes-src-054.tar.gz` (91.8 МБ) — это НЕ full-source staging**, а `git archive release/0.5.4` без overlay: внутри нет `poc-src/` (исходник VM `wgpu_poc`), `patches/`, Limes `README`/`CHANGELOG`/`NOTICE`, `screenshots/`, `tests/`, `demos/`, `updates/`; README внутри — upstream (2 521 Б). Если архив прикладывается к релизу/сайту как «source», его нужно пересобрать из staging HEAD `d27668d6` (или явно назвать «upstream engine snapshot»).

Всё остальное — мелкие/косметические правки (ниже).

## 1. Git — целостность, чистота, состав коммитов

| проверка | результат |
|---|---|
| `git status --porcelain` | **clean** (0 строк) |
| `git fsck --full --no-dangling` | **OK** (rc=0, вывод пуст) |
| ветка / HEAD | `android` / **`d27668d65d2609a4ccea4a0c381dac3875a5d0bc`** ✔ (совпадает с заданием) |
| ветки/теги | только `refs/heads/android`; тегов нет; remote-origin-refs нет (packed-refs: одна строка `android`) |
| reflog | 4 записи: `508d58c5` (initial) → `a9036fa0` → `3fe8860c` → `d27668d6` ✔ |
| коммиты | 4: `508d58c5` Limes 0.5.4 source snapshot (58 888 файлов); `a9036fa0` Full-source overlay (183 файла, +142 746/−145); `3fe8860c` Docs: fix relative links (2 файла, +23/−23); `d27668d6` Build: make host paths portable; drop upstream CI workflows; clarify quickstart (23 файла, +18/−3 558) ✔ |
| `.git/config` | remote `origin https://github.com/TenLux-dev/ladybird-android.git` (plain URL, **без токена/credentials**); user TenLux Lead <lead@tenlux.local>; иных секций/секретов нет |
| `.git` размер | 117 МБ; pack 1 шт. 107.60 MiB; in-pack 61 057; count 11 / 108 KiB; garbage 0; reflog только 4 записи |
| tracked | **59 065** файлов; worktree 651 МБ (без `.git` 535 МБ); `ls-files` = worktree-файлы (лишних нет) |
| Build/ и артефакты | `Build/`, `build/`, `out/` — **отсутствуют**; APK/AAB/tar.gz/zip — 0; единственные бинарники в tracked: `Services/Compositor/webgpu/libwgpu_poc.a` (49.2 МБ, intended prebuilt), `UI/Android/gradle/wrapper/gradle-wrapper.jar` и `UI/Android/src/asan/jniLibs/arm64-v8a/libclang_rt.asan-aarch64-android.so` (оба в базовом release/0.5.4, не артефакты сборки staging) |
| файлы >50 МБ | **нет** (максимум `libwgpu_poc.a` 49.2 МБ; следующий — `Tests/` ~?) |

## 2. Дерево vs `release/0.5.4` (независимое сравнение `git archive`)

- **`git archive release/0.5.4` из `/root/lb-msaa`** (`release/0.5.4` = `5ddb4ed9225c6d9094e6ab6532672bb6a2119a34`, tree `574cffe4…`) распакован в `/tmp`; staging HEAD tree `84f3536c…`. **Tree коммита `508d58c5` == tree `release/0.5.4` = `574cffe4…`** — снапшот байт-в-байт соответствует релизу.
- Полное сравнение файлов (sha256): **ADDED 176, REMOVED 19, CHANGED 8** (итого 59 045 = 58 888 + 176 − 19).
  - **REMOVED (19):** только `.github/workflows/*` (18 upstream workflows + `actions.lock`).
  - **CHANGED (8):** `.github/FUNDING.yml`, `.github/ISSUE_TEMPLATE/bug_report.yml`, `.github/ISSUE_TEMPLATE/config.yml`, `.gitignore`, `CMakeLists.txt`, `Meta/CMake/vcpkg/overlay-ports/libpsl/portfile.cmake`, `README.md`, `Services/Compositor/CMakeLists.txt` — ровно заявленный overlay/portable-набор; никаких неожиданных изменений в LibWeb/LibJS/UI/Services нет (кроме `Services/Compositor/CMakeLists.txt` — только комментарий про путь к VM-исходнику).
  - **ADDED (176):** docs 56, patches 47 (46 патчей + README), tests 24, fastlane 14, demos 14, screenshots 5, poc-src 6 (`Services/Compositor/webgpu/poc-src/{Cargo.lock,Cargo.toml,README.md,build.sh,src/lib.rs,src/tri.wgsl}`), upstream 6, `updates/latest.json`, `CHANGELOG.md`, `NOTICE`, `feature_request.yml` — всё ожидаемо; лишнего/артефактов нет.
- Top-level: `AK Base Documentation Libraries Meta Services Tests UI demos docs fastlane patches screenshots tests upstream updates` + корневые файлы — `tests/` (24 файла, Limes device-kit) и `Tests/` (49 414, upstream) существуют одновременно; **точных коллизий имён при lower-case нет** (`git ls-files | tr A-Z a-z | sort | uniq -d` пуст), но на case-insensitive ФС (macOS/Windows) каталоги сольются — **README это явно предупреждает** (§Repository layout: «check out the tree on Linux/WSL or a case-sensitive volume»). Для Linux/WSL/CI — ок; для macOS/Windows — «важное» ограничение (альтернатива: переименовать `tests/` → `limes-tests/`, но тогда править 32 ссылки; не блокер).
- `libwgpu_poc.a`: **51 549 000 Б, sha256 `517ac1e851ae7df08f38472e52160e4ae0d375cb6fa9d65f7506d023b9600f2d`** — совпадает с blob `release/0.5.4` и заявленным; исходник `poc-src/src/lib.rs`: **119 265 Б, sha256 `8ea6da749d135a3fd0f9fcbfe35a04ca3568c54b1f0332f1fe430c87c5eba348`** — совпадает с VM-снапшотом, породившим 0.5.4-либу (`q4-team/compute-prod/vm-lib.rs`). `poc-src/Cargo.toml` (wgpu 29 + naga/ash/pollster, staticlib), `build.sh` (настраиваемые NDK/CARGO_TARGET_DIR), README — на месте.
- `updates/latest.json` — валидный JSON, 0.5.4/vc44/izzy vc1040; sha std `3a1d58f7…` 95 297 165 / izzy `d6c3243d…` 95 296 669 — совпадают с `release_054_meta.json`/APK; mirrors — `TenLux-dev/ladybird-site/releases/download/v0.5.4/…`; notes/changelog_url/release_page — ок.

## 3. README/CHANGELOG против 0.5.4

- Размеры: `README.md` 157 025 Б (sha `caef9d51…`), `CHANGELOG.md` 175 999 Б (sha `80d11131…`), `NOTICE` 370 Б, `LICENSE` 1 342 Б (sha `275f1894…` — **идентичен upstream LICENSE**, overlay no-op).
- README: актуальный топ — `# Limes (formerly Ladybird for Android)`, «Latest release: Limes 0.5.4 (26 December 2026)» + APK sizes/sha/vc44/1040 ✓; секции **Full source & building**, **Why Limes is different**, **Screenshots** (реальные `screenshots/01-start.png`, `02-github.png`, `03-fullscreen.png` — есть), **What the numbers say** (Test262 53 530/579/2/0 diff 0; WebGPU 0.5.4 числа совпадают с QA; x500 95.2/87.4/103.2 hot; cold 105.8/101.1/104.1), **Known limitations**, **Building**, **Repository layout**, **Support**. `0.3.x` встречается только в историческом контексте (lineage «up to 0.3.5», список старых release notes, старые записи 0.3.x) — как актуальная версия **не** используется ✓.
- Относительные ссылки: README 51 ссылка — **1 битая: `.github/workflows/patch-series.yml`** (см. §5; это же — бейдж в строке 16 и текст §CI строки 83-88). CHANGELOG: 31 ссылка — 0 битых.
- `patches/README.md` — «Серия патчей Limes **0.4.5**», 46 патчей (`0001`–`0046`), база `6ba5e96cb7fb`; README корня явно поясняет, что `patches/` — историческая серия с `main` «kept for reference», полный 0.5.4 уже в дереве. **Не блокер** (так и задумано), но в `patches/README` стоит добавить строку «для 0.5.4 см. корневой README / `android` branch» (сейчас заголовок «0.4.5» может смутить).
- Мелкое (для смыслового аудита q4-gch): README §0.5.2/0.5.4 пишет про A2 `mapAsync(WRITE)` «emulated in Rust / WRITE mapping is emulated on the Rust side» — в 0.5.2 A2 это реальный wgpu write-mapping (`slice.map_async(MapMode::Write)` → `get_mapped_range_mut` → `unmap`, VM `mapwrite`); формулировка «emulated» неточна (функционально не влияет).

## 4. Секрет-скан (независимо; значения секретов не печатались)

**Вердикт: CLEAN — ключей/keystore/.env/токенов/приватных ключей пользователя в дереве и в `.git` нет.**
- Токен-префиксы (`ghp_`, `github_pat_`, `gho_`, `x-access-token`, `glpat-`, `AIza…`): **0 файлов**. `AKIA` — 1 ложное срабатывание: `Tests/LibWeb/Crash/HTML/many-image-resources.html` (совпадение внутри base64 PNG-данных, смещение 4308 — не ключ).
- `BEGIN … PRIVATE KEY`: 1 файл — `Services/RequestServer/Rust/src/tests/certificate_exceptions.rs` (upstream-фикстуры `SELF_SIGNED_A_KEY` и т.п.); файл присутствует в `release/0.5.4` (blob `d8171daa…`) — **не добавлен staging**.
- `LB_KEYSTORE*`/`LB_KEY_PASSWORD`: только имена env — `UI/Android/build.gradle.kts` (`System.getenv("LB_KEYSTORE"…)`, комментарий «файл лежит в `_private`, в репозиторий не попадает»), `patches/0001` (история), `README` (инструкция). Реальных значений/password в файлах нет.
- Имена файлов: `.env*`, `local.properties`, `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `*.key`, `id_rsa*`, `credentials*` (кроме upstream `CredentialManagement`-исходников), `secrets*` — **0**. `keystore|.jks` — только `UI/Android/.../TenVaultBridgeClient.kt` (строковые имена) и патч 0046; `cacert.pem` — публичный CA-бандл upstream.
- `.git/config`: plain remote, без токена; reflog/packed-refs чистые; в истории 4 коммита, `.env`/key-файлов не добавлялось.
- Внутренние пути: в **рабочем дереве** `/root/lb` встречается **только в `patches/0002`** (строки 3027, 3143 — историческая серия 0.4.5, `git am`-артефакт; `CMakeLists.txt`/`libpsl`/`Services` уже очищены). `/root/limes`, `/root/lb-msaa`, `/root/lb-webgpu`, `/mnt/e`, `C:\Users` в дереве — **0** (кроме upstream тестовых строк типа `/home/…`). В **истории** `/root/lb` был в `508d58c5`/`a9036fa0` (CMakeLists, libpsl, комментарий Compositor) и удалён из build-файлов в `d27668d6`; в `patches/0002` остаётся. Это не секрет (внутренний путь), но при публикации истории он будет виден — допустимо/отметить.
- `_private`: 1 397 вхождений в 253 файлах — C++/Rust идентификаторы `m_private`/`is_private`; путь `_private` — только в комментарии build.gradle.kts/патча (без значения).
- Тарбол `limes-src-054.tar.gz`: 91 845 195 Б, sha256 `161124f4d0bae988e63f434bee70fec0c4e2556b5a84df89b16caff1f767632f`, 63 290 записей — секретов не содержит; но состав — см. §0.2 (без overlay).

## 5. `.github`, CI, ссылки — **важное**

- В дереве от `.github` остались: `FUNDING.yml` (TenLux support), `ISSUE_TEMPLATE/{bug_report,config,feature_request}.yml`, а также upstream `CODEOWNERS`, `actionlint.yaml`, `dependabot.yml`(?); **workflows и `actions.lock` удалены** (19 files) — для source-снимка это нормально (upstream CI не запускается на push).
- **Но:** `README.md` строка 16 — бейдж `.../actions/workflows/patch-series.yml/badge.svg`, строки 83-88 — раздел «## CI»: «Every push runs the [patch series workflow](.github/workflows/patch-series.yml)…» — файла больше нет → **битый относительный линк + неработающий badge + неверное утверждение** (на `android` push ничего не запускает; `patch-series.yml` удалён в `d27668d6`). **Поправить до публикации:** убрать бейдж и раздел CI или переписать («CI workflows удалены из source-снимка; patch-series проверяется на main»); при желании — вернуть `patch-series.yml` только с триггером `push: [main]`.
- `upstream/NOTE.md` — **устарел**: «The rest of the upstream tree (including upstream `.github/workflows/*`, `CODEOWNERS`, etc.) is unchanged … `.github/workflows/patch-series.yml` was added» — после `d27668d6` workflows удалены. Переписать: «upstream workflows удалены из ветки android; patch-series.yml — только в docs-репо/main».
- Мелочь: `CODEOWNERS` ссылается на `/.github/workflows/actions.lock`, `actionlint.yaml` — на `backport.yml` (файлов нет) — безвредные upstream-остатки; можно оставить/почистить.
- `FUNDING.yml`/issue templates — Limes-версии корректны (TenLux support, discussions/issues); upstream-оригиналы — в `upstream/` (NOTE объясняет) ✓.

## 6. Портируемость сборки

- **Фиксы `d27668d6` на месте и работают:**
  - `CMakeLists.txt`: жёсткий `/root/lb/vcpkg_android/arm64-android` убран → `if(DEFINED LIMES_VCPKG_ANDROID_PREFIX) … elseif(VCPKG_ROOT env и $VCPKG_ROOT/installed/arm64-android существует) list(APPEND CMAKE_PREFIX_PATH …)`; иначе ничего → vcpkg-тулчейн сам добавляет prefix.
  - `Meta/CMake/vcpkg/overlay-ports/libpsl/portfile.cmake`: `/root/lb/native.ini` убран → `if(DEFINED ENV{LIMES_MESON_NATIVE_FILE} AND EXISTS …) set(VCPKG_MESON_NATIVE_FILE …)`; по умолчанию не задаётся.
  - `Meta/CMake/environment.cmake` (upstream, не менялся): если `ENV{VCPKG_ROOT}` не задан — toolchain по умолчанию `${LADYBIRD_MAIN_SOURCE_DIR}/Build/vcpkg-release`; **README quickstart экспортирует `VCPKG_ROOT`** — этого достаточно (проверено).
  - README: `git clone -b android …`; `export ANDROID_HOME/ANDROID_NDK_HOME/JAVA_HOME/VCPKG_ROOT=$HOME/vcpkg`; `cd UI/Android && ./gradlew :assembleStandardRelease`; `Build/` gitignored; vcpkg не вендорится; `-DLIMES_VCPKG_ANDROID_PREFIX=/path` для нестандартного prefix; требования: Linux/WSL, JDK 21, NDK 29.0.13599879, ccache, rustup target `aarch64-linux-android`, vcpkg. **Честно:** первая сборка потребует vcpkg manifest install (сеть/время), его README отдельно не расписывает (говорит «your vcpkg checkout»); стоит добавить фразу «первый configure скачает/соберёт зависимости vcpkg (манифест), это долго».
  - Мелочь: `LIMES_MESON_NATIVE_FILE` (env, читается только в libpsl portfile) в README не упомянут — добавить одну строку в Requirements/Building («если meson 1.9 на вашем Linux-хосте требует native compiler — `export LIMES_MESON_NATIVE_FILE=/path/native.ini`»).
- **Лёгкая проверка configure (out-of-tree, `/tmp/fsrc-cfg2`; staging не менялся):** с `VCPKG_ROOT=/root/lb/src/Build/vcpkg-release` (env), `VCPKG_MANIFEST_INSTALL=OFF`, `VCPKG_INSTALLED_DIR=…/vcpkg_installed` (существующий пакет 0.5.4), `VCPKG_TARGET_ANDROID=ON`, `VCPKG_TARGET_TRIPLET=arm64-android`, `-DLIMES_VCPKG_ANDROID_PREFIX=…/vcpkg_installed/arm64-android`, `-DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-30`:
  - `vcpkg_android.cmake` подхватил env `VCPKG_ROOT` → toolchain `…/vcpkg-release/scripts/buildsystems/vcpkg.cmake` + chainload NDK `android.toolchain.cmake` ✔;
  - прошли: toolchain, поиск пакетов (OpenSSL 3.6.5, SQLite3 3.54.1, ZLIB, **libpsl 0.23.3** — через `LIMES_VCPKG_ANDROID_PREFIX`/vcpkg prefix), Git, Python3; **дошли до `Meta/CMake/rust_toolchain.cmake` → «Could not find RUST_CARGO … cargo»** — в моём тестовом PATH не было `/root/.cargo/bin` (в README rustup требуется). Т.е. **configure-путь портируемый (без зашитых `/root/lb`), остановился только на отсутствии cargo в тестовом окружении**, не на ошибке дерева.
  - Полная сборка APK из staging **не прогонялась** (таймбокс; Clean build требует vcpkg install + 5–8 мин) — но `libwgpu_poc.a`/`poc-src` sha совпадают с 0.5.4, а дерево = release/0.5.4 + docs/portable-правки (сборка release/0.5.4 проверена в task-125).
  - **Важно:** мой первый configure **без env `VCPKG_ROOT`** (только `-DVCPKG_ROOT=…`) упал на `Could not find toolchain file: /root/limes-src-stage/Build/vcpkg-release/…` — т.е. **`VCPKG_ROOT` должен быть именно env-переменной**, как в README quickstart (`export VCPKG_ROOT=…`), а не `-D`-аргументом. README это делает правильно; стоит явно подчеркнуть («must be exported, not just -D»).
- `Services/Compositor/CMakeLists.txt`: в коммите — только комментарий (ссылка на `webgpu/poc-src`); линковка `${CMAKE_CURRENT_SOURCE_DIR}/webgpu/libwgpu_poc.a` без изменений ✓.

## 7. Мелкие замечания / что бы поправил (сводно)

| приоритет | что | где |
|---|---|---|
| **важное** | README badge + §CI ссылаются на удалённый `.github/workflows/patch-series.yml` → битый линк/нерабочий badge/неверный текст | `README.md:16`, `README.md:83-88` |
| **важное** | `upstream/NOTE.md` утверждает, что upstream workflows на месте и `patch-series.yml` добавлен — неверно после `d27668d6` | `upstream/NOTE.md:14-16` |
| **важное** | `limes-src-054.tar.gz` — только `git archive release/0.5.4` (без overlay: нет `poc-src`, `patches`, Limes README/CHANGELOG/NOTICE, screenshots/tests/demos/updates); для full-source релиза пересобрать из staging HEAD или переименовать/подписать | `full-source-2026-12-26/limes-src-054.tar.gz` |
| мелкое | README не упоминает опциональный env `LIMES_MESON_NATIVE_FILE`; не говорит, что `VCPKG_ROOT` нужен именно exported env; не предупреждает про долгий первый vcpkg manifest install | `README.md` §Building/Requirements |
| мелкое | `patches/README` озаглавлен «Серия патчей Limes 0.4.5» без явной сноски «см. корневой README (0.5.4)» | `patches/README.md` |
| мелкое | README §0.5.2/0.5.4: A2 `mapAsync(WRITE)` назван «emulated in Rust» — в 0.5.2 это реальный wgpu write-mapping; формулировку поправить (смысловой аудит GCh) | `README.md:143,157,711` |
| мелкое | upstream-остатки `CODEOWNERS`, `actionlint.yaml` ссылаются на удалённые workflow-файлы | `.github/` |
| мелкое | `FULLSRC-STAGING.md` body описывает HEAD `3fe8860c`/3 коммита/README 156 836; `d27668d6` — только в Addendum; после правок обновить основной блок (или пометить, что основной блок = состояние до Addendum) | `FULLSRC-STAGING.md` |
| ок/принято | `tests/` + `Tests/` на case-insensitive ФС сольются — README предупреждает (Linux/WSL); точных lower-case коллизий файлов нет | `README.md:865-868` |
| ок/принято | `patches/0002` с `/root/lb` — только историческая серия 0.4.5 (README: reference); build-файлы очищены; в истории коммитов путь остаётся (не секрет) | `patches/0002` |

## 8. Итог

**GO с правками.** Staging `/root/limes-src-stage` @ `d27668d6` готов к push технически: git целостен (fsck/status/4 коммита/чистый reflog, 59 065 файлов, один pack), дерево = `release/0.5.4` + заявленный overlay (176 added / 19 removed workflows / 8 changed — ничего лишнего), `libwgpu_poc.a` `517ac1e8…` = blob 0.5.4 и `poc-src/src/lib.rs` `8ea6da74…` = VM 0.5.4, README/числа/скрины/Full source актуальны (0.3.x — только история), секрет-скан чистый (фикстуры ключей — upstream; `LB_KEYSTORE` — только env-имена; `.git/config` без токена), build-пути портированы (`LIMES_VCPKG_ANDROID_PREFIX`, `LIMES_MESON_NATIVE_FILE`, `VCPKG_ROOT` env), облегчённый configure со staging-исходником проходит toolchain/зависимости/libpsl и упирается только в отсутствие `cargo` в тестовом PATH. **До публикации/анонса:** починить README CI-бейдж/раздел и `upstream/NOTE.md`; пересобрать full-source tar.gz из staging HEAD (сейчас это архив без overlay — без `poc-src` и Limes-доков); остальное — мелкие правки. q4-gch (смысловой/риск-аудит) может дополнить по формулировкам/фактам.
