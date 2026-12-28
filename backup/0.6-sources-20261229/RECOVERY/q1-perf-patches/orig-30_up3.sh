#!/usr/bin/env bash
set -e
cd /root/lb-q1 || exit 1
U=/mnt/e/Workspace/_work/release-032/release-057/q1dep/upstream
commit_one() {
  sha="$1"; msg="$2"
  git apply "$U/$sha.patch"
  git add -A
  git commit -q -m "$msg

Upstream: $sha (LadybirdBrowser/ladybird); ports onto feat/q1-departure (0.5.7 vc48 base, upstream 2026-12-14 + Q1b/Q5 rework)."
  echo "COMMITTED $(git rev-parse --short HEAD) $msg"
}
commit_one 250e6d8f930 "LibWeb: Reuse an element's matches when revalidating a shared style (Q1 departure port)"
commit_one 30ff67c900f "LibWeb: Skip revalidating pseudo-classes covered by style sharing (Q1 departure port)"
commit_one 87610cf8c46 "LibWeb: Ignore trailing classes no selector tests when sharing styles (Q1 departure port)"
echo "=== find EffectsValues"
grep -rn "struct EffectsValues" Libraries/LibWeb/Rust/src/ | head -5
