#!/usr/bin/env bash
# 0.6 startpage: JVM unit tests for StartLayout (host, no device).
set -o pipefail
export ANDROID_HOME=/root/android-sdk
export ANDROID_SDK_ROOT=/root/android-sdk
export ANDROID_NDK_HOME=/root/android-sdk/ndk/29.0.13599879
export ANDROID_NDK=/root/android-sdk/ndk/29.0.13599879
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export PATH="/usr/lib/jvm/java-21-openjdk-amd64/bin:/root/.cargo/bin:$PATH"
export CARGO_HOME=/root/.cargo
export RUSTUP_HOME=/root/.rustup
export TMPDIR=/root/tmp
mkdir -p /root/tmp
cd /root/lb-msaa/UI/Android || exit 3
LOG=/mnt/e/Workspace/_work/release-032/release-058/build-060-startpage-unittest.log
: > "$LOG"
date '+START %H:%M:%S' | tee -a "$LOG"
./gradlew :testStandardReleaseUnitTest --tests "tech.tenlux.ladybird.StartLayoutTest" --max-workers=10 --no-daemon --console=plain >> "$LOG" 2>&1
RC=$?
date '+END %H:%M:%S' | tee -a "$LOG"
echo "=== unittest rc=$RC ===" | tee -a "$LOG"
if [ "$RC" -ne 0 ]; then grep -nE "^e: |FAILED|What went wrong|error:" "$LOG" | head -20 | cut -c1-240; tail -6 "$LOG" | cut -c1-200; exit 4; fi
RES=$(ls -t /root/lb-msaa/UI/Android/build/test-results/testStandardReleaseUnitTest/*.xml 2>/dev/null | head -3)
for f in $RES; do echo "$(basename $f): $(grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' "$f" | head -1)"; done
echo "TEST=OK"
