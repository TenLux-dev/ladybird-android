# Limes 0.4.5 — full source snapshot

**Limes** is TenLux's Android browser built on the [Ladybird](https://ladybird.org) engine.
This branch, `source`, is a complete, self-contained snapshot of the source code used to build
**Limes 0.4.5** (21 December 2026), published as open source under the BSD-2-Clause licence.

> **Unofficial port.** Limes is an independent build based on the Ladybird engine. It is **not**
> affiliated with, endorsed by, or connected to the Ladybird Browser Initiative. The Limes name,
> icon, UI and website are TenLux originals; see [NOTICE](https://github.com/TenLux-dev/ladybird-android/blob/main/NOTICE)
> and the [brand book](https://github.com/TenLux-dev/ladybird-android/blob/main/docs/brandbook.md) on `main`.

This is an **alpha** browser. It is not the official Ladybird browser and we do not speak for the
Ladybird developers.

## What this branch is

* A full product tree: the Android app (`UI/Android` — C++/JNI services plus the Kotlin UI) and the
  engine/libraries it links against (`AK`, `Base`, `Libraries`, `Services`, `UI`, `Utilities`),
  together with the build system (`CMakeLists.txt`, `CMakePresets.json`, `Cargo.*`, `vcpkg*`,
  `Meta/`), licences and upstream documentation.
* Derived from a clean working tree of the `renderer-v2` branch at commit
  `8cfd22793b252c8e8362ed5ea5b73f653d4f1e42` ("merge: B8b pinned TenVault bridge client into release
  0.4.5", tree `32240767768c0dbfca3d4054cd7f56d7aea03190`, 58,798 tracked files), which is the
  Android port on top of upstream Ladybird commit
  `6ba5e96cb7fbc75ae4035f74a63fa1b402059fb9`.
* An **orphan** branch: the snapshot is a single commit with no upstream history. That keeps the
  repository small; the complete Ladybird history is at
  [LadybirdBrowser/ladybird](https://github.com/LadybirdBrowser/ladybird). Every file in this
  branch is a plain file of the 0.4.5 tree, except for the clean-up described below, this file and
  the short banner at the top of `README.md`.

## Clean public snapshot: what was removed

Per the project owner's request, the public source is a **clean version without tests and
experiments**. Compared with the build tree (`32240767768c…`), the following were removed:

* `Tests/` — the upstream Ladybird test suite, WPT imports, test assets and fixtures (49,387 files).
* Android tests: `UI/Android/src/test/`, `UI/Android/src/androidTest/`.
* Further test-only files outside `Tests/` (373 files): Rust `tests.rs` / `*_tests.rs` / `tests/`
  directories / `test_fixtures.rs` and other `#[cfg(test)]`-only modules, `Libraries/LibWasm/Tests/`
  fixtures (the capital-T directory), `Libraries/LibWebView/Rust/src/web_extensions/testdata/`,
  C++/JS test pages under `Libraries/` and `Services/`, WebAssembly fixtures, `Meta/RustLints/tests/`,
  the dev-only `webrtc-test` smoke binary (`Libraries/LibWebRTC/Rust` `test-tools` feature) and
  `Utilities/test262-runner.cpp`.
* CI and developer-only files: `.github/`, `.devcontainer/`, `.clang-tidy`, `.clangd`, `.gdbinit`,
  `.lldbinit`, `.ycm_extra_conf.py`, `.pre-commit-config.yaml`, `.clang-format`, `.prettierrc`,
  `.prettierignore`.
* Fuzzing and CI-container tooling: `Meta/Fuzzers/`, `Meta/Docker/`.
* Diagnostic / experimental prototypes of the Android port (the parts that were driven by magic
  flag files or `adb` and were not needed for a production build):
  * `UI/Android/src/asan/` (bundled AddressSanitizer runtime `.so`) and the `LB_ASAN` /
    `LB_DEBUGGABLE` Gradle/CMake switches; the test dependencies and instrumentation runner in
    `UI/Android/build.gradle.kts` were dropped as well;
  * `UI/Android/src/main/cpp/VulkanProbe.{cpp,h}`, `VulkanRenderTest.{cpp,h}`,
    `VulkanSwapchainTest.{cpp,h}` and their call sites in `LadybirdActivity.cpp`, `CMakeLists.txt`
    and `LadybirdActivity.kt`;
  * the flag-driven `ahb-share-test` demo (`maybeRunHardwareBufferShareTest()` in
    `LadybirdActivity.kt`, `paint_buffer` handling / `nativePaintIntoHardwareBuffer` in
    `CompositorService.kt` and `CompositorService.cpp`);
  * the `run_skia_vulkan_test()` prototype and its `run_hardware_buffer_surface_smoke_test()` helper
    (and the `run_hardware_buffer_render_test()` prototype);
  * MediaCodec debug fault injection (`Libraries/LibMediaCodecs/Rust/src/mediacodec/fault_injection.rs`)
    and its four hooks in `audio_decoder.rs` / `video_decoder.rs`.
* Build-machine-specific absolute paths: the hard-coded `/root/lb/vcpkg_android/arm64-android` prefix
  in `CMakeLists.txt` and `/root/lb/native.ini` in the `libpsl` overlay port are gone. They are
  replaced by optional environment variables `LIMES_ANDROID_PREFIX_PATH` and
  `LIMES_VCPKG_MESON_NATIVE_FILE` (see below).
* Test wiring in the root `CMakeLists.txt`: the `add_subdirectory(Tests)` block (it was already
  skipped for `ANDROID`, but would break a non-Android build once `Tests/` is absent) and the
  `Meta/Fuzzers` block were removed.

What was **kept** on purpose:

* All product code: `AK`, `Base`, `Libraries`, `Services`, `UI` (including the whole Android app),
  `Utilities`, and `Meta/` (CMake modules, generators, linters, Rust build support, `Meta/RustLints`,
  `Meta/ClangPlugins`).
* Build and toolchain files: `CMakeLists.txt`, `CMakePresets.json`, `Cargo.toml`, `Cargo.lock`,
  `vcpkg.json`, `vcpkg-configuration.json`, `rust-toolchain.toml`, `rustfmt.toml`, `clippy.toml`,
  `.cargo/`, `pyproject.toml`, `requirements.txt`.
* Licences and project documents: `LICENSE` (BSD-2-Clause), `README.md`, `SECURITY.md`,
  `CODE_OF_CONDUCT.md`, `CONTRIBUTING.md`, `ACCESSIBILITY.md`, `ISSUES.md`, and upstream
  `Documentation/`.
* A few upstream **test-support** sources that are compiled into production libraries and are part
  of the build graph, so removing them would break the build — they are **not** test artifacts:
  `Libraries/LibTest/` (added unconditionally by `Libraries/CMakeLists.txt` and listed in the root
  `Cargo.toml` workspace; the engine libraries link against it), `Libraries/LibWebView/TestSpellChecker.*`,
  `Libraries/LibWebView/TestTranslator.*`, `Services/WebContent/TestConnection.*`, the
  `test_support` / `test_stubs` / `ffi_test_stubs` / `*_testing` helper modules that production
  crates enable through the Cargo `test-support` feature (e.g. LibMedia, LibAudio, LibMediaCodecs,
  LibCore, Services/MediaServer, Services/Compositor), and the testing hooks
  `Libraries/LibGC/Testing.h`, `Libraries/LibWeb/Bindings/Testing.{cpp,h}` and the `testing.rs`
  modules they call. Inline `#[cfg(test)] mod tests` blocks inside production source files also
  remain; they are ordinary upstream unit tests embedded in the files and are not compiled into a
  release build.
* `Services/Compositor/SkiaVulkanTest.{cpp,h}` keeps its historical name but now contains only the
  **production** GPU compositor backend `AndroidVulkan::create_backend_context()`; the prototype
  entry points were removed. `AndroidHardwareBufferSurface.*` and the Vulkan compositor path are
  production zero-copy presentation machinery and stay as well.

After the clean-up the branch has **8,944 files** instead of 58,798 (49,855 removed, 1 added — this
file; 32 product/build files updated, mostly the removals of prototype call sites and two
build-machine path hooks); the source archive `limes-0.4.5-source.tar.gz` (see below) is
correspondingly much smaller than the raw build-tree archive (about 24 MiB instead of about 80 MiB).

## How to build

The shipping target is Android arm64. Requirements are the same as described in the `Building`
section of the [main-branch README](https://github.com/TenLux-dev/ladybird-android/blob/main/README.md#building):

* Linux (WSL works), JDK 21, Android SDK with **NDK 29 (`29.0.13599879`)**, `ccache`,
  `rustup` with the `aarch64-linux-android` target, and vcpkg (the Ladybird tree vendors it under
  `Build/vcpkg-release`).
* `export ANDROID_HOME=$HOME/android-sdk`, `export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/29.0.13599879`,
  `export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`, `export VCPKG_ROOT=$PWD/Build/vcpkg-release`.

From this snapshot:

```bash
git clone --branch source --depth 1 https://github.com/TenLux-dev/ladybird-android.git limes-0.4.5
cd limes-0.4.5
rustup target add aarch64-linux-android

cd UI/Android
./gradlew assembleStandardRelease   # standard flavour  (or assembleIzzyRelease for the F-Droid flavour)
```

The APK lands in `UI/Android/build/outputs/apk/release/`. Gradle calls the root CMake build
(`externalNativeBuild`), which configures vcpkg and the NDK toolchain as described in
`UI/Android/vcpkg_android.cmake`.

* **Signing** is optional: export `LB_KEYSTORE`, `LB_KEYSTORE_PASSWORD`, `LB_KEY_ALIAS`,
  `LB_KEY_PASSWORD` to sign a release with your own key; without them the build uses the debug key.
  No signing keys are stored in this repository.
* **Build-machine hooks** (optional, only needed if your vcpkg setup is unusual):
  * `LIMES_ANDROID_PREFIX_PATH` — appended to `CMAKE_PREFIX_PATH` (on the TenLux build machine this
    was the arm64 vcpkg prefix `…/vcpkg_android/arm64-android`; vcpkg normally sets the prefix path
    itself).
  * `LIMES_VCPKG_MESON_NATIVE_FILE` — path to a Meson native file for the `libpsl` overlay port on
    Linux hosts where Meson 1.9 insists on an explicit build-machine compiler.
* **No tests / ASan here.** This branch does not ship `Tests/`, Android unit tests or the
  diagnostic ASan build; `ctest` and the Gradle `test` tasks are not part of the clean snapshot.
  The root `CMakeLists.txt` builds only product targets.

## Documentation, patch series, releases

The `main` branch of this repository remains the home of the project documentation and of the
canonical patch series:

* [README on `main`](https://github.com/TenLux-dev/ladybird-android/blob/main/README.md) — features,
  how it is built, repository layout, credits.
* [`patches/` on `main`](https://github.com/TenLux-dev/ladybird-android/tree/main/patches) — the
  Android port as a `git am`-able patch series on top of a pinned upstream Ladybird commit
  (`patches/README.md` explains the series).
* [`docs/` on `main`](https://github.com/TenLux-dev/ladybird-android/tree/main/docs) — architecture
  notes, brand book, update policy, release notes (English and Russian).
* `CHANGELOG.md`, `NOTICE`, `screenshots/`, `updates/latest.json` on `main`.
* Release **v0.4.5**: <https://github.com/TenLux-dev/ladybird-site/releases/tag/v0.4.5> — APKs
  `limes-0.4.5-arm64.apk` and `limes-0.4.5-izzy-arm64.apk`, release notes, and the source archive
  **`limes-0.4.5-source.tar.gz`** attached as an asset (same content as this branch, plus this
  file; SHA-256 is listed on the release page / in the asset summary).
* Product page: <https://tenlux.tech/limes/> (English: <https://tenlux.tech/limes/en/>).

## Licence

The Ladybird engine and the port's patches are distributed under the **BSD-2-Clause** licence — see
[`LICENSE`](LICENSE) (Copyright (c) 2018-present, the Ladybird developers; Limes-specific additions
© TenLux). The Limes name, icon, visual identity and website are TenLux originals and are not
covered by the upstream Ladybird trademarks; see `NOTICE` and `docs/brandbook.md` on `main`.

## Provenance

| | |
|---|---|
| Product | Limes 0.4.5 (versionCode 35; izzy flavour 1031), 21 December 2026 |
| Original build tree | `renderer-v2` @ `8cfd22793b252c8e8362ed5ea5b73f653d4f1e42`, tree `32240767768c0dbfca3d4054cd7f56d7aea03190`, 58,798 files |
| Upstream base | [LadybirdBrowser/ladybird](https://github.com/LadybirdBrowser/ladybird) `6ba5e96cb7fbc75ae4035f74a63fa1b402059fb9` |
| This branch | `source` — orphan snapshot commit; clean product tree + `LIMES_SOURCE.md` + README banner |

---

**Коротко по-русски.** Ветка `source` — чистый публичный снимок исходников Limes 0.4.5: код
движка Ladybird и Android-приложения TenLux, сборочные файлы и лицензии, без тестов (включая
`Tests/` и Android-тесты), без CI/докер-обвязки, без ASan-рантайма и диагностических
Vulkan/MediaCodec-прототипов. База — upstream Ladybird `6ba5e96cb7fb`; исходное дерево сборки
0.4.5 — `8cfd22793b2` (tree `32240767768c…`). Документация, патч-серия и релизные заметки живут в
ветке `main`; архив `limes-0.4.5-source.tar.gz` приложен к релизу v0.4.5. Лицензия BSD-2-Clause.
Это неофициальный порт, не связанный с Ladybird Browser Initiative. Как собрать — раздел
«How to build» выше и `Building` в README ветки `main`.
