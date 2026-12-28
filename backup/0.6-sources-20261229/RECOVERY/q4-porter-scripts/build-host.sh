#!/bin/bash
export PATH=/root/.cargo/bin:/root/lb-hosttest/Build/vcpkg-release/downloads/tools/cmake-4.5.1-linux/cmake-4.5.1-linux-x86_64/bin:/root/android-sdk/cmake/3.30.4/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export CCACHE_DIR=/root/lb-hosttest/Build/ccache
export VCPKG_ROOT=/root/lb-hosttest/Build/vcpkg-release
export LADYBIRD_MAIN_SOURCE_DIR=/root/lb-hosttest
cd /root/lb-porter-host || exit 1
T0=$(date +%s)
ninja -C Build/host-jit-q4p -j 12 test262-runner > /tmp/q4v2-build.log 2>&1
RC=$?
T1=$(date +%s)
echo "ninja rc=$RC elapsed=$((T1-T0))s"
if [ "$RC" -ne 0 ]; then grep -nE 'error(\[|:)|FAILED:|panicked|error\[' /tmp/q4v2-build.log | head -20 | cut -c1-260; tail -12 /tmp/q4v2-build.log | cut -c1-240; else tail -4 /tmp/q4v2-build.log; fi
