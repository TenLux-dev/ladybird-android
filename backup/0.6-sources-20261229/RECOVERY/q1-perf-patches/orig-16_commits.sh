#!/usr/bin/env bash
set -e
cd /root/lb-q1 || exit 1
U=/mnt/e/Workspace/_work/release-032/release-057/q1dep/upstream
OUT=/mnt/e/Workspace/_work/release-032/release-057/q1dep
git diff > "$OUT/q1d1.combined.patch"
echo "backup saved: $(wc -l < "$OUT/q1d1.combined.patch") lines"
git checkout -- .
git status --short | head -5
echo "user: $(git config user.name) <$(git config user.email)>"

commit_one() {
  sha="$1"; msg="$2"
  git apply "$U/$sha.patch"
  git add -A
  git commit -q -m "$msg

Upstream: $sha (LadybirdBrowser/ladybird); ports onto feat/q1-departure (0.5.7 base, upstream 2026-12-14 + Q1b/Q5 rework)." 
  echo "COMMITTED $(git rev-parse --short HEAD) $msg"
}

commit_one bdeaf37dc74 "LibWeb: Read the old parent's state on demand during removal (Q1 departure port)"
commit_one 1138abd4d3 "LibWeb: Decide whether slots can change once when unlinking a node (Q1 departure port)"
commit_one 97df95cb5a9 "LibWeb: Leave unstyled descendants out of removal reports (Q1 departure port)"
commit_one 8f5a4884abb "LibWeb: Find the next sibling that kept its order in one pass (Q1 departure port)"
commit_one 6b37a154e3b "LibWeb: Reuse style damage for repeated changes between two records (Q1 departure port)"
commit_one f58817f7c8d "LibWeb: Track style writes in one set until a geometry read (Q1 departure port)"
commit_one 77da683ac39 "LibWeb: Check the tree scope and slot before editing fact lists (Q1 departure port)"
commit_one d92181715ae "LibWeb: Write just the changed link of a neighboring element (Q1 departure port)"
commit_one 3d589d8d0f0 "LibWeb: Find moved subtree roots in the written style rows (Q1 departure port)"
commit_one f8f2ed58bce "LibWeb: Collect retired style nodes once (Q1 departure port)"
echo "=== log"
git log --oneline -12
echo "=== diff vs backup check"
git diff 868eccae8d1 --stat | tail -3
