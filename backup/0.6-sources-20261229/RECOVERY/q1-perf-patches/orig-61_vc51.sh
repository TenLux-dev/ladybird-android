#!/usr/bin/env bash
set -e
cd /root/lb-q1 || exit 1
P4=/mnt/e/Workspace/_work/release-032/release-057/q4min/p4-fixes-only.patch
echo "=== create feat/vc51 from feat/vc49-noflap + p4-fixes-only.patch"
git checkout -q -B feat/vc51 feat/vc49-noflap
git log -1 --format="base: %h %s" | cut -c1-110
if git apply --check "$P4" 2>/tmp/q1_p4_err.txt; then
  git apply "$P4"
  git add -A
  git commit -q -m "Q4 P4 fixes only (q4min/p4-fixes-only.patch: caller-slot inlining + object.rs)"
  echo "P4 applied+committed: $(git log -1 --format='%h %s' | cut -c1-100)"
else
  echo "P4 CONFLICT: $(head -c 400 /tmp/q1_p4_err.txt | tr '\n' ' ')"
  exit 2
fi
git tag -f vc51-base >/dev/null
echo "=== rebase the 16 Q1 commits (vc50-q1b) onto feat/vc51"
git checkout -q -B q1-on-vc51 feat/vc50-q1b
git rebase --onto feat/vc51 6dd54850acf q1-on-vc51 2>&1 | tail -4
echo "=== result"
git log --oneline -3 | cut -c1-110
echo "commits: $(git rev-list --count vc51-base..q1-on-vc51)"
git diff --stat vc51-base q1-on-vc51 | tail -2
