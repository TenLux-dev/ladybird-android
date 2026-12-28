#!/usr/bin/env bash
cd /root/lb-b2 || exit 1
git cherry-pick --abort 2>/dev/null
echo "after abort: $(git log --oneline -1 | cut -c1-70)"
for s in 5299ef0d6225 c6519e25ff4c 7b8e31795b6b; do
  echo "--- pick $s"
  if timeout 25 git -c user.name="TenLux Lead" -c user.email="lead@tenlux.local" cherry-pick -x "$s" >/tmp/ffc3.log 2>&1; then
    echo "CLEAN -> $(git rev-parse --short HEAD)"
  else
    echo "CONFLICT:"; grep -E "CONFLICT|Auto-merging|error:" /tmp/ffc3.log | head -5
    echo "markers=$(grep -c '^<<<<<<<' UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt 2>/dev/null)"
    exit 0
  fi
done
echo "ALL PICKED: $(git log --oneline -1 | cut -c1-100)"
git log --oneline -9 | cat
