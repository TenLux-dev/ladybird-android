#!/usr/bin/env bash
cd /root/lb-b2 || exit 1
git checkout -B feat/059-ff-fling bbbda77f7e2b 2>&1 | tail -1
for s in b207d5d1c9f7 8fdadb474549 d13635b10a1c c6519e25ff4c 5299ef0d6225 7b8e31795b6b; do
  echo "--- cherry-pick $s"
  if timeout 25 git -c user.name="TenLux Lead" -c user.email="lead@tenlux.local" cherry-pick -x "$s" >/tmp/ffcp.log 2>&1; then
    echo "CLEAN -> $(git rev-parse --short HEAD)"
  else
    echo "FAIL:"; grep -E "CONFLICT|error:|Auto-merging|hint: after" /tmp/ffcp.log | head -8
    git cherry-pick --abort 2>/dev/null
    echo "ABORTED at $s"
    break
  fi
done
echo "== HEAD: $(git log --oneline -1 | cut -c1-100)"
git log --oneline -8 | cat
git status --porcelain --untracked-files=no | head -3
