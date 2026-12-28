#!/usr/bin/env bash
# Q4 V2 Android candidate: branch feat/q4v2-056 from release/0.5.5 (e8747fb868d) in /root/lb-msaa, cherry-pick d34694a98a8,
# build standard APK with ENABLE_JS_JIT=ON (same recipe as RC-055), copy to q4v2/Limes-055-q4v2.apk.
# RUN ONLY after lead's signal that /root/lb-msaa (A3H-2) is free. Does NOT touch release/0.5.5 ref.
set -o pipefail
Q=/mnt/e/Workspace/_work/release-032/q4-team/q4v2
SRC=/root/lb-msaa
OUT="$Q"
LOG="$OUT/android-build.log"
mkdir -p "$OUT"
cd "$SRC" || exit 2

echo "=== preconditions $(date +%H:%M:%S) ==="
BR=$(git branch --show-current)
HEAD=$(git rev-parse --short HEAD)
DIRTY=$(git status --porcelain --untracked-files=no | wc -l)
echo "lb-msaa: branch=$BR head=$HEAD dirty_tracked=$DIRTY release/0.5.5=$(git rev-parse --short release/0.5.5)"
if [ "$DIRTY" -ne 0 ]; then echo "ABORT: lb-msaa has dirty tracked files (A3H still working?)"; git status --porcelain --untracked-files=no | head -10; exit 3; fi
if pgrep -af 'gradle|GradleDaemon|vcpkg|ninja' | grep -q 'lb-msaa\|gradle\|vcpkg'; then echo "WARN: build/vcpkg processes running:"; pgrep -af 'gradle|GradleDaemon|vcpkg|ninja' | grep -v grep | head -8; fi
if git show-ref --verify --quiet refs/heads/feat/q4v2-056; then echo "ABORT: branch feat/q4v2-056 already exists"; exit 4; fi
if [ "$(git rev-parse release/0.5.5)" != "e8747fb868d44909e8fe894e2ee8653c6f3d600a" ]; then echo "ABORT: release/0.5.5 moved: $(git rev-parse release/0.5.5)"; exit 5; fi

echo "=== branch + cherry-pick ==="
git switch -c feat/q4v2-056 e8747fb868d || exit 6
git cherry-pick d34694a98a8 c9f3a5bf6eb || { echo CHERRY_PICK_FAIL; git status --porcelain | head; exit 7; }
echo "Q4V2_HEAD=$(git rev-parse HEAD) $(git log -1 --format=%s)"

echo "=== JIT flag (build.gradle.kts) ==="
python3 - <<'PY'
from pathlib import Path
p = Path('/root/lb-msaa/UI/Android/build.gradle.kts')
s = p.read_text()
if 'ENABLE_JS_JIT' not in s:
    old = '                    "-DCMAKE_EXE_LINKER_FLAGS=-Wl,--allow-multiple-definition"\n'
    new = ('                    "-DCMAKE_EXE_LINKER_FLAGS=-Wl,--allow-multiple-definition",\n'
           '                    // JS-JIT experiment: enable LibJS optimizing JIT on arm64 Android.\n'
           '                    "-DENABLE_JS_JIT=ON"\n')
    assert s.count(old) == 1, s.count(old)
    p.write_text(s.replace(old, new, 1))
    print('JIT flag added')
else:
    print('JIT flag already present')
PY
for CACHE in "$SRC"/UI/Android/.cxx/RelWithDebInfo/*/arm64-v8a/CMakeCache.txt; do
  [ -f "$CACHE" ] && sed -i 's/^ENABLE_JS_JIT:BOOL=OFF/ENABLE_JS_JIT:BOOL=ON/' "$CACHE"
done
[ -e "$SRC/Build/vcpkg-release" ] || ln -s /root/lb-hosttest/Build/vcpkg-release "$SRC/Build/vcpkg-release"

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
SIGNING_FILE=/mnt/e/Workspace/_private/ladybird-signing.txt
export LB_KEYSTORE=$(sed -n 's/^keystore=//p' "$SIGNING_FILE")
export LB_KEYSTORE_PASSWORD=$(sed -n 's/^store_password=//p' "$SIGNING_FILE")
export LB_KEY_ALIAS=$(sed -n 's/^key_alias=//p' "$SIGNING_FILE")
export LB_KEY_PASSWORD=$(sed -n 's/^key_password=//p' "$SIGNING_FILE")

cd "$SRC/UI/Android" || exit 8
: > "$LOG"
T0=$(date +%s); date '+START %H:%M:%S' | tee -a "$LOG"
./gradlew :assembleStandardRelease --max-workers=10 --no-daemon --console=plain >> "$LOG" 2>&1
RC=$?; T1=$(date +%s); date '+END %H:%M:%S' | tee -a "$LOG"
echo "=== standard gradle rc=$RC elapsed=$((T1-T0))s ===" | tee -a "$LOG"
if [ "$RC" -ne 0 ]; then echo "BUILD=FAIL"; grep -nE "^e: |error:|error\[|FAILED:|What went wrong|CMake Error|undefined reference" "$LOG" | head -20 | cut -c1-260; tail -8 "$LOG" | cut -c1-220; exit 9; fi
A1=$(ls -t build/outputs/apk/standard/release/*.apk | head -1)
cp -f "$A1" "$OUT/Limes-055-q4v2.apk" || exit 10
echo "APK=$OUT/Limes-055-q4v2.apk size=$(stat -c%s "$OUT/Limes-055-q4v2.apk") sha256=$(sha256sum "$OUT/Limes-055-q4v2.apk" | cut -d' ' -f1)" | tee "$OUT/APK-INFO.txt"
AAPT=$(ls /root/android-sdk/build-tools/*/aapt2 2>/dev/null | tail -1)
[ -n "$AAPT" ] && "$AAPT" dump badging "$OUT/Limes-055-q4v2.apk" 2>/dev/null | grep -E "^package:|^application-label:" | head -3
echo "HEAD=$(git -C "$SRC" rev-parse HEAD) branch=$(git -C "$SRC" branch --show-current)"
git -C "$SRC" status --porcelain --untracked-files=no | head -6
echo "BUILD=OK"
