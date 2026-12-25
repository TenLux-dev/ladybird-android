#!/usr/bin/env bash
# Build libwgpu_poc.a for aarch64 Android (NDK 29) and place it at ../libwgpu_poc.a.
# Usage: ./build.sh   (ANDROID_NDK_HOME / CARGO_TARGET_DIR are optional overrides)
set -e
cd "$(dirname "$0")"
export PATH="$HOME/.cargo/bin:$PATH"
NDK_HOME="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-$HOME/android-sdk/ndk/29.0.13599879}}"
NDK="$NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
if [ ! -x "$NDK/aarch64-linux-android29-clang++" ]; then
  echo "NDK clang++ not found under $NDK — set ANDROID_NDK_HOME (NDK 29)" >&2
  exit 1
fi
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-/tmp/wgpu-poc-target}"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$NDK/aarch64-linux-android29-clang++"
export CC_aarch64_linux_android="$NDK/aarch64-linux-android29-clang"
export AR_aarch64_linux_android="$NDK/llvm-ar"
rustup target add aarch64-linux-android >/dev/null 2>&1 || true
cargo build --release --target aarch64-linux-android
cp -f "$CARGO_TARGET_DIR/aarch64-linux-android/release/libwgpu_poc.a" ../libwgpu_poc.a
echo "copied ../libwgpu_poc.a: $(stat -c '%s bytes' ../libwgpu_poc.a) sha256=$(sha256sum ../libwgpu_poc.a | cut -d' ' -f1)"
