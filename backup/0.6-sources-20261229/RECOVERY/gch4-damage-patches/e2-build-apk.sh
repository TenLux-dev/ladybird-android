#!/usr/bin/env bash
# Build an Android APK from an arbitrary commit in the shared repo using the warm /root/lb-msaa build dir.
# Usage: build-apk.sh <commit-ish> <out-apk-name> <log-name>
set -o pipefail
COMMIT="$1"; OUTNAME="${2:-Limes-057-vc53-bandclip.apk}"; LOGNAME="${3:-build-vc53-bandclip.log}"
export ANDROID_HOME=/root/android-sdk
export ANDROID_SDK_ROOT=/root/android-sdk
export ANDROID_NDK_HOME=/root/android-sdk/ndk/29.0.13599879
export ANDROID_NDK=/root/android-sdk/ndk/29.0.13599879
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export PATH="/usr/lib/jvm/java-21-openjdk-amd64/bin:/root/.cargo/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
export CARGO_HOME=/root/.cargo
export RUSTUP_HOME=/root/.rustup
export VCPKG_ROOT=/root/lb/src/Build/vcpkg-release
export VCPKG_INSTALLED_DIR=/root/lb/vcpkg_android
export VCPKG_DISABLE_METRICS=1
export D1_DIRECT_ASSETS=1
export TMPDIR=/root/tmp
mkdir -p /root/tmp
SRC=/root/lb-msaa
OUT=/mnt/e/Workspace/_work/release-032/release-058
SIGNING_FILE=/mnt/e/Workspace/_private/ladybird-signing.txt
export LB_KEYSTORE=$(sed -n 's/^keystore=//p' "$SIGNING_FILE")
export LB_KEYSTORE_PASSWORD=$(sed -n 's/^store_password=//p' "$SIGNING_FILE")
export LB_KEY_ALIAS=$(sed -n 's/^key_alias=//p' "$SIGNING_FILE")
export LB_KEY_PASSWORD=$(sed -n 's/^key_password=//p' "$SIGNING_FILE")
[ -e "$SRC/Build/vcpkg-release" ] || ln -s /root/lb-hosttest/Build/vcpkg-release "$SRC/Build/vcpkg-release"

cd "$SRC" || exit 3
echo "PRE-HEAD=$(git rev-parse --short HEAD) branch=$(git branch --show-current) dirty=$(git status --porcelain --untracked-files=no | wc -l)"
if [ -n "$(git status --porcelain --untracked-files=no)" ]; then echo "lb-msaa DIRTY — refusing"; exit 4; fi
git checkout -- UI/Android/build.gradle.kts 2>/dev/null || true
git checkout --detach "$COMMIT" 2>&1 | tail -1 || exit 3
echo "BUILD-HEAD=$(git rev-parse --short HEAD) $(git log --oneline -1)"
if [ "$(git rev-parse --short HEAD)" != "$(git -C /root/lb020-gpu rev-parse --short "$COMMIT")" ]; then echo "WRONG HEAD"; exit 3; fi

python3 - <<'PY'
from pathlib import Path
p = Path("/root/lb-msaa/UI/Android/build.gradle.kts")
s = p.read_text()
if "ENABLE_JS_JIT" not in s:
    old = '                    "-DCMAKE_EXE_LINKER_FLAGS=-Wl,--allow-multiple-definition"\n'
    new = ('                    "-DCMAKE_EXE_LINKER_FLAGS=-Wl,--allow-multiple-definition",\n'
           '                    // JS-JIT experiment: enable LibJS optimizing JIT on arm64 Android.\n'
           '                    "-DENABLE_JS_JIT=ON"\n')
    assert s.count(old) == 1, s.count(old)
    p.write_text(s.replace(old, new, 1))
    print("JIT flag added")
else:
    print("JIT flag already present")
PY
for CACHE in "$SRC"/UI/Android/.cxx/RelWithDebInfo/*/arm64-v8a/CMakeCache.txt; do
  [ -f "$CACHE" ] && sed -i 's/^ENABLE_JS_JIT:BOOL=OFF/ENABLE_JS_JIT:BOOL=ON/' "$CACHE"
done
cd "$SRC/UI/Android" || exit 3
LOG="$OUT/$LOGNAME"; : > "$LOG"
T0=$(date +%s); date '+START %H:%M:%S' | tee -a "$LOG"
./gradlew :assembleStandardRelease --max-workers=10 --no-daemon --console=plain >> "$LOG" 2>&1
RC=$?; T1=$(date +%s); date '+END %H:%M:%S' | tee -a "$LOG"
echo "=== gradle rc=$RC elapsed=$((T1-T0))s ===" | tee -a "$LOG"
if [ "$RC" -ne 0 ]; then
  echo "BUILD=FAIL"
  grep -nE "^e: |error:|error\[|FAILED|What went wrong|CMake Error|undefined reference|^error|ninja: build stopped" "$LOG" | head -25 | cut -c1-320
  tail -10 "$LOG" | cut -c1-260
else
  A1=$(ls -t build/outputs/apk/standard/release/*.apk | head -1)
  cp -f "$A1" "$OUT/$OUTNAME"
  F="$OUT/$OUTNAME"
  echo "APK=$(basename "$F") size=$(stat -c%s "$F") sha256=$(sha256sum "$F" | cut -d' ' -f1)"
  echo "BUILD=OK"
fi
cd "$SRC" || exit 3
git checkout -- UI/Android/build.gradle.kts 2>/dev/null || true
git checkout feat/057-candidate 2>&1 | tail -1
echo "POST-HEAD=$(git rev-parse --short HEAD) branch=$(git branch --show-current) dirty=$(git status --porcelain --untracked-files=no | wc -l)"
