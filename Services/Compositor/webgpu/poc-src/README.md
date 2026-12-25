# wgpu_poc — WebGPU compositor VM (Rust, wgpu 29)

This crate is the source of `Services/Compositor/webgpu/libwgpu_poc.a`, the static Rust library
that `compositorservice` links (C ABI: `webgpu/wgpu_poc.h`). It implements the WebGPU "VM" behind
the JS WebGPU API on Android: the JS bindings (Rust, `Libraries/LibWeb/Bindings/Rust/src/web_gpu/`)
send line-oriented commands (`canvas`, `texture`, `depthtexture`, `pass`, `endpass`, `buffer`,
`bgl`, `mkbg`, `cpipeline`, `cpass`, `dispatch`, `caps`, `errorscope_pop`, `mapbuffer`, …) and read
answers from a shared readback mailbox.

Version: **Limes 0.5.4** — snapshot of the source that produced the shipped `libwgpu_poc.a`
(51,549,000 bytes, sha256 `517ac1e851ae7df08f38472e52160e4ae0d375cb6fa9d65f7506d023b9600f2d`).
It includes the 0.5.x WebGPU work: zero-copy layer canvases, textures/samplers/bind groups,
readback, error scopes, dynamic offsets, `mapAsync(WRITE/READ)`, MSAA 4× on a per-canvas pool
(multisampled `M` → resolve into each canvas's own `C`), `depth24plus` + MSAA (depth texture with
the same sample count as the color attachment), and the compute path in production: storage
buffers, `atomicAdd`, `dispatchWorkgroups`, `GPUAdapter.limits` / `GPUSupportedLimits` (the
`caps` query: adapter + device limits and MSAA sample counts) and the JS-side kind→usage gate.

## Layout

- `src/lib.rs` — the whole VM (~2.7k lines): text protocol, `GpuState`, `wgpu` device/queue,
  render/compute pass translation, readback mailbox; C ABI `wgpu_poc_*` exported to C++.
- `src/tri.wgsl` — WGSL of the original Q6 cube/triangle spike path (`WebGpuSpike.cpp`).
- `Cargo.toml`, `Cargo.lock` — `wgpu 29` (`vulkan`, `wgsl` features) + `pollster` + `ash 0.38`;
  `crate-type = ["staticlib"]`, `publish = false`.

## How to build `libwgpu_poc.a`

Requirements: Linux/WSL with Rust (rustup), the Android target and NDK 29
(`29.0.13599879`: `aarch64-linux-android29-clang++` as linker, `llvm-ar`). The wgpu/ash crates are
fetched from crates.io by Cargo. The build is a few seconds on a warm target directory (the first
build compiles wgpu and takes minutes).

```bash
cd Services/Compositor/webgpu/poc-src
export PATH="$HOME/.cargo/bin:$PATH"
export ANDROID_NDK_HOME=$HOME/android-sdk/ndk/29.0.13599879
NDK=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin
export CARGO_TARGET_DIR=/tmp/wgpu-poc-target
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=$NDK/aarch64-linux-android29-clang++
export CC_aarch64_linux_android=$NDK/aarch64-linux-android29-clang
export AR_aarch64_linux_android=$NDK/llvm-ar
cargo build --release --target aarch64-linux-android
cp "$CARGO_TARGET_DIR/aarch64-linux-android/release/libwgpu_poc.a" ../libwgpu_poc.a
```

or just `./build.sh` (same steps; `ANDROID_NDK_HOME` and `CARGO_TARGET_DIR` are configurable).

Then build the app from `UI/Android` (`./gradlew :assembleStandardRelease`);
`Services/Compositor/CMakeLists.txt` links `${CMAKE_CURRENT_SOURCE_DIR}/webgpu/libwgpu_poc.a`
into `compositorservice`.

## Notes

- `libwgpu_poc.a` is committed as a prebuilt (the Android Gradle/CMake build does not run Cargo for
  this crate — the checked-in `.a` is linked as-is, so the APK builds without a Rust build of the
  VM). If you change `poc-src/`, rebuild and commit the new `libwgpu_poc.a`.
- The VM source is provided for reading/rebuilding the prebuilt; all of it is needed to link
  (`poc-src/` + `libwgpu_poc.a` replace each other, nothing else in `Services/Compositor/webgpu/`
  changes).
- No credentials or host-specific paths are needed; the original internal build scripts/CI are not
  included. Build logs and the probe reports are not part of this tree.
