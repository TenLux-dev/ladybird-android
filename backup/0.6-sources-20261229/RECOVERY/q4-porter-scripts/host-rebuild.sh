#!/bin/bash
# Reconfigure + build host JIT runner after host build dir cache was invalidated (VCPKG_ROOT env missing during ninja regen).
export PATH=/root/.cargo/bin:/root/lb-hosttest/Build/vcpkg-release/downloads/tools/cmake-4.5.1-linux/cmake-4.5.1-linux-x86_64/bin:/root/android-sdk/cmake/3.30.4/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export CCACHE_DIR=/root/lb-hosttest/Build/ccache
export VCPKG_ROOT=/root/lb-hosttest/Build/vcpkg-release
export LADYBIRD_MAIN_SOURCE_DIR=/root/lb-hosttest
cd /root/lb-porter-host || exit 1
T0=$(date +%s)
cmake --preset Release -B Build/host-jit-q4p \
  -DCMAKE_C_COMPILER=clang -DCMAKE_CXX_COMPILER=clang++ \
  -DCMAKE_BUILD_TYPE=Release -DLADYBIRD_BASELINE_CPU_TARGET=ON \
  -DENABLE_GUI_TARGETS=OFF -DENABLE_JS_JIT=ON -DENABLE_VAAPI=OFF -DBUILD_TESTING=OFF -DENABLE_CLANG_PLUGINS=OFF \
  -DVCPKG_INSTALLED_DIR=/root/lb-hosttest/Build/host/vcpkg_installed > /tmp/q4v2-cfg.log 2>&1
RC=$?
T1=$(date +%s)
echo "cmake rc=$RC elapsed=$((T1-T0))s"
if [ "$RC" -ne 0 ]; then tail -20 /tmp/q4v2-cfg.log | cut -c1-240; exit 1; fi
grep -E 'ENABLE_JS_JIT:BOOL|CMAKE_BUILD_TYPE:|VCPKG_INSTALLED_DIR:' Build/host-jit-q4p/CMakeCache.txt | head -4
T2=$(date +%s)
ninja -C Build/host-jit-q4p -j 12 js test262-runner > /tmp/q4v2-build.log 2>&1
RC2=$?
T3=$(date +%s)
echo "ninja rc=$RC2 elapsed=$((T3-T2))s total=$((T3-T0))s"
if [ "$RC2" -ne 0 ]; then grep -nE 'error(\[|:)|FAILED:|panicked|error\[' /tmp/q4v2-build.log | head -20 | cut -c1-300; tail -10 /tmp/q4v2-build.log | cut -c1-240; else tail -4 /tmp/q4v2-build.log; ls -la Build/host-jit-q4p/bin/; fi
