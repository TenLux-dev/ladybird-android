#!/bin/bash
# NIGHT-5: build signed APK from feat/accum-054 (vc43/0.5.3, TenLux, JIT ON) in main repo, incremental.
set -o pipefail
export ANDROID_HOME=/root/android-sdk
export ANDROID_SDK_ROOT=/root/android-sdk
export ANDROID_NDK_HOME=/root/android-sdk/ndk/29.0.13599879
export ANDROID_NDK=/root/android-sdk/ndk/29.0.13599879
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export PATH="/usr/lib/jvm/java-21-openjdk-amd64/bin:/root/.cargo/bin:$PATH"
export CARGO_HOME=/root/.cargo
export RUSTUP_HOME=/root/.rustup
export VCPKG_ROOT=/root/lb/src/Build/vcpkg-release
export VCPKG_INSTALLED_DIR=/root/lb/vcpkg_android
export VCPKG_DISABLE_METRICS=1
export D1_DIRECT_ASSETS=1
export TMPDIR=/root/tmp
mkdir -p /root/tmp
SRC=/root/lb020-gpu
OUT=/mnt/e/Workspace/_work/release-032/q4-team/accum-054
mkdir -p "$OUT"
SIGNING_FILE=/mnt/e/Workspace/_private/ladybird-signing.txt
export LB_KEYSTORE=$(sed -n 's/^keystore=//p' "$SIGNING_FILE")
export LB_KEYSTORE_PASSWORD=$(sed -n 's/^store_password=//p' "$SIGNING_FILE")
export LB_KEY_ALIAS=$(sed -n 's/^key_alias=//p' "$SIGNING_FILE")
export LB_KEY_PASSWORD=$(sed -n 's/^key_password=//p' "$SIGNING_FILE")
cd "$SRC" || exit 1
echo "HEAD=$(git rev-parse --short HEAD) branch=$(git branch --show-current) dirty=$(git status --porcelain --untracked-files=no | wc -l)"
cp -f "$SRC/UI/Android/build.gradle.kts" /root/tmp/q4-accum054-build.gradle.kts.orig
python3 - <<'PY'
from pathlib import Path
p = Path("/root/lb020-gpu/UI/Android/build.gradle.kts")
s = p.read_text()
if "ENABLE_JS_JIT" not in s:
    old = '                    "-DCMAKE_EXE_LINKER_FLAGS=-Wl,--allow-multiple-definition"\n'
    new = ('                    "-DCMAKE_EXE_LINKER_FLAGS=-Wl,--allow-multiple-definition",\n'
           '                    // JS-JIT experiment: enable LibJS optimizing JIT on arm64 Android.\n'
           '                    "-DENABLE_JS_JIT=ON"\n')
    assert s.count(old) == 1, s.count(old)
    p.write_text(s.replace(old, new, 1))
    print("JIT flag added")
PY
for CACHE in "$SRC"/UI/Android/.cxx/RelWithDebInfo/*/arm64-v8a/CMakeCache.txt; do
  [ -f "$CACHE" ] && sed -i 's/^ENABLE_JS_JIT:BOOL=OFF/ENABLE_JS_JIT:BOOL=ON/' "$CACHE"
done
cd "$SRC/UI/Android" || exit 3
LOG="$OUT/build-standard.log"; : > "$LOG"
T0=$(date +%s); date '+START %H:%M:%S' | tee -a "$LOG"
./gradlew :assembleStandardRelease --max-workers=10 --no-daemon --console=plain >> "$LOG" 2>&1
RC=$?; T1=$(date +%s); date '+END %H:%M:%S' | tee -a "$LOG"
echo "=== gradle rc=$RC elapsed=$((T1-T0))s ===" | tee -a "$LOG"
cp -f /root/tmp/q4-accum054-build.gradle.kts.orig "$SRC/UI/Android/build.gradle.kts"
if [ "$RC" -ne 0 ]; then
  echo "BUILD=FAIL"; grep -nE "^e: |error:|FAILED:|What went wrong|Unresolved reference|overload resolution|undefined reference|error\[" "$LOG" | head -25 | cut -c1-280; tail -8 "$LOG" | cut -c1-200; exit 4
fi
APK=$(ls -t "$SRC/UI/Android/build/outputs/apk/standard/release/"*.apk | head -1)
cp -f "$APK" "$OUT/Ladybird-053-accum-054.apk"
echo "BUILD=OK size=$(stat -c%s "$OUT/Ladybird-053-accum-054.apk") sha256=$(sha256sum "$OUT/Ladybird-053-accum-054.apk" | cut -d' ' -f1)"
