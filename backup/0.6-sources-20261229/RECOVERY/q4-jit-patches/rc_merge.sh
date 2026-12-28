#!/usr/bin/env bash
cd /root/lb-b2 || exit 1
echo "== easter commits:"
git log --oneline bbbda77f7e2b..90b4d232499c | cat
echo "== easter diffstat vs bbbda77f7e2b:"
git diff --stat bbbda77f7e2b 90b4d232499c | tail -14
git checkout -B feat/059-0.5.10-rc bbbda77f7e2b 2>&1 | tail -1
git merge --no-edit -m "merge feat/059-ff-fling into 0.5.10 RC" feat/059-ff-fling 2>&1 | tail -2
echo "after ff merge: $(git log --oneline -1 | cut -c1-80)"
if timeout 30 git -c user.name="TenLux Lead" -c user.email="lead@tenlux.local" merge --no-edit -m "merge feat/059-placeholder-easter into 0.5.10 RC" 90b4d232499c >/tmp/eggmerge.log 2>&1; then
  echo "EGG MERGE CLEAN -> $(git log --oneline -1 | cut -c1-80)"
else
  echo "EGG MERGE CONFLICT:"; grep -E "CONFLICT|Auto-merging|error:" /tmp/eggmerge.log | head -8
  echo "conflicted files:"; git diff --name-only --diff-filter=U
  for f in $(git diff --name-only --diff-filter=U); do echo "markers $f: $(grep -c '^<<<<<<<' "$f" 2>/dev/null)"; done
fi
git status --porcelain --untracked-files=no | head -8
