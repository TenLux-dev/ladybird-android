#!/usr/bin/env bash
SRC=/root/lb-msaa
echo "=== restore: discard JIT tweak, back to feat/057-candidate"
git -C "$SRC" checkout -- UI/Android/build.gradle.kts
git -C "$SRC" checkout -q feat/057-candidate || { echo "CHECKOUT FAILED (local changes?)"; git -C "$SRC" status --short | head; exit 3; }
git -C "$SRC" status --short | head -6
echo "branch=$(git -C "$SRC" branch --show-current) head=$(git -C "$SRC" log -1 --format='%h %s' | cut -c1-100)"
echo "feat/057-candidate=$(git -C "$SRC" rev-parse --short feat/057-candidate)"
echo "build.gradle JIT lines: $(grep -c ENABLE_JS_JIT "$SRC/UI/Android/build.gradle.kts" || true)"
echo "=== active build procs: $(ps aux | grep -E 'gradle|ninja|rustc' | grep -v grep | wc -l)"
df -h / | tail -1
