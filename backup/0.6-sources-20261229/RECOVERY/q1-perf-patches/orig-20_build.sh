#!/usr/bin/env bash
# Build StandardRelease APK from /root/lb-msaa warm build dir using a ref of the shared repo.
# usage: 20_build.sh <git-ref> <apk-name> [log-name]
set -o pipefail
REF="${1:?ref}"; APKNAME="${2:?apk name}"; LOGNAME="${3:-$APKNAME}"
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
SRC=/root/lb-msaa
OUT=/mnt/e/Workspace/_work/release-032/release-057/q1dep
SIGNING_FILE=/mnt/e/Workspace/_private/ladybird-signing.txt
export LB_KEYSTORE=$(sed -n 's/^keystore=//p' "$SIGNING_FILE")
export LB_KEYSTORE_PASSWORD=$(sed -n 's/^store_password=//p' "$SIGNING_FILE")
export LB_KEY_ALIAS=$(sed -n 's/^key_alias=//p' "$SIGNING_FILE")
export LB_KEY_PASSWORD=$(sed -n 's/^key_password=//p' "$SIGNING_FILE")

echo "=== pre-state of $SRC"
git -C "$SRC" branch --show-current
git -C "$SRC" log -1 --format="%h %s" | cut -c1-110
git -C "$SRC" status --short | head -5

# keep a backup of whatever build.gradle.kts tweak was in the tree
cp -f "$SRC/UI/Android/build.gradle.kts" "$OUT/msaa-build.gradle.bak" 2>/dev/null || true

# discard local build.gradle change so the checkout is clean
git -C "$SRC" checkout -- UI/Android/build.gradle.kts
# switch to the wanted ref (always detached: feat/q1-departure is checked out in /root/lb-q1 worktree)
git -C "$SRC" checkout -q --detach "$REF" || { echo "CHECKOUT FAILED"; exit 3; }
echo "=== checked out: $(git -C "$SRC" log -1 --format='%h %s' | cut -c1-100)"
echo "branch=$(git -C "$SRC" branch --show-current) detached=$(git -C "$SRC" symbolic-ref -q --short HEAD >/dev/null 2>&1 && echo no || echo yes)"

# add ONLY the JIT flag to build.gradle.kts (uncommitted)
python3 - "$SRC" <<'PY'
import sys
from pathlib import Path
src = Path(sys.argv[1])
p = src / "UI/Android/build.gradle.kts"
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
echo "dirty=$(git -C "$SRC" status --porcelain --untracked-files=no | wc -l) (expect 1: build.gradle.kts)"

cd "$SRC/UI/Android" || exit 3
LOG="$OUT/$LOGNAME.log"; : > "$LOG"
T0=$(date +%s); date '+START %H:%M:%S' | tee -a "$LOG"
./gradlew :assembleStandardRelease --max-workers=10 --no-daemon --console=plain >> "$LOG" 2>&1
RC=$?; T1=$(date +%s); date '+END %H:%M:%S' | tee -a "$LOG"
echo "=== gradle rc=$RC elapsed=$((T1-T0))s ===" | tee -a "$LOG"
if [ "$RC" -ne 0 ]; then
  echo "BUILD=FAIL"
  grep -nE "^e: |error:|error\[|FAILED|What went wrong|CMake Error|undefined reference|^error" "$LOG" | head -30 | cut -c1-300
  tail -12 "$LOG" | cut -c1-240
  exit 4
fi
A1=$(ls -t build/outputs/apk/standard/release/*.apk | head -1)
cp -f "$A1" "$OUT/$APKNAME"
echo "APK=$(basename "$OUT/$APKNAME") size=$(stat -c%s "$OUT/$APKNAME") sha256=$(sha256sum "$OUT/$APKNAME" | cut -d' ' -f1)"
echo "BUILD=OK"
