#!/usr/bin/env bash
set -e
cd /root/lb-q1 || exit 1
U=/mnt/e/Workspace/_work/release-032/release-057/q1dep/upstream
# keep the two diagnostic commits reachable, then return the branch to the clean patch #2 state
git tag -f q1-diag-2 19ff21a7200 >/dev/null
git tag -f q1-diag-1 c34de60ecf4 >/dev/null
git reset --hard 3307c61415a
echo "HEAD after reset: $(git log -1 --format='%h %s' | cut -c1-90)"
git tag -f q1-d2 3307c61415a >/dev/null

commit_one() {
  sha="$1"; msg="$2"
  if git apply --check "$U/$sha.patch" 2>/tmp/q1_apply_err.txt; then
    git apply "$U/$sha.patch"
    git add -A
    git commit -q -m "$msg

Upstream: $sha (LadybirdBrowser/ladybird); port onto feat/q1-departure (0.5.7 vc48 base, upstream 2026-12-14 + Q1b/Q5 rework)."
    echo "COMMITTED $(git rev-parse --short HEAD) $msg"
  else
    echo "CONFLICT $sha :: $(head -c 300 /tmp/q1_apply_err.txt | tr '\n' ' ')"
  fi
}
commit_one abafc740534 "LibWeb: Ask for an element's own direction once on arrival (Q1 arrival port)"
commit_one b3d3570a7df "LibWeb: Install the host facts when writing an arriving element (Q1 arrival port)"
commit_one e2781addb31 "LibWeb: Publish new text nodes with their style identities (Q1 arrival port)"
commit_one 34bfb44bde2 "LibWeb: Share the traversal stack between arriving subtrees (Q1 arrival port)"
commit_one 104cf9587e3 "LibWeb: Invalidate cached languages while assigning style node IDs (Q1 arrival port)"
commit_one 4713012987b "LibWeb: Track which arriving elements need further publication (Q1 arrival port)"
commit_one 442633d27cd "LibWeb: Skip the top layer scan when the top layer is empty (Q1 arrival port)"
commit_one 0008fd301de "LibWeb: Walk marked subtrees for large batches of style arrivals (Q1 arrival port)"
echo "=== log"; git log --oneline -10
