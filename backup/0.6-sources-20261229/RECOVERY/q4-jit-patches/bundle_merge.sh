#!/usr/bin/env bash
cd /root/lb-b2 || exit 1
git checkout -B feat/060-bundle feat/060-puskach 2>&1 | tail -1
git log --oneline -1 | cut -c1-70
if timeout 40 git -c user.name="TenLux Lead" -c user.email="lead@tenlux.local" merge --no-edit -m "merge feat/059-startpage-mvp (7133376aeb0e) into 0.6 bundle" 7133376aeb0e >/tmp/bundlemerge.log 2>&1; then
  echo "MERGE CLEAN -> $(git log --oneline -1 | cut -c1-80)"
else
  echo "CONFLICT:"
  grep -E "CONFLICT|Auto-merging|error:" /tmp/bundlemerge.log | head -14
  for f in $(git diff --name-only --diff-filter=U); do echo "  $f markers=$(grep -c '^<<<<<<<' "$f")"; done
fi
