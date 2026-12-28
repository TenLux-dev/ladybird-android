#!/usr/bin/env bash
cd /root/lb-b2 || exit 1
python3 /mnt/e/Workspace/_work/release-032/release-058/cand058/resolve_ff.py || exit 1
git add UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt
GIT_EDITOR=true git -c user.name="TenLux Lead" -c user.email="lead@tenlux.local" cherry-pick --continue >/tmp/ffc.log 2>&1
echo "continue rc=$? head=$(git rev-parse --short HEAD)"
for s in 8fdadb474549 d13635b10a1c c6519e25ff4c 5299ef0d6225 7b8e31795b6b; do
  echo "--- pick $s"
  if timeout 25 git -c user.name="TenLux Lead" -c user.email="lead@tenlux.local" cherry-pick -x "$s" >/tmp/ffc2.log 2>&1; then
    echo "CLEAN -> $(git rev-parse --short HEAD)"
  else
    echo "CONFLICT:"; grep -E "CONFLICT|Auto-merging|error:" /tmp/ffc2.log | head -6
    mk=$(grep -c "<<<<<<<" UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt 2>/dev/null)
    echo "markers=$mk"
    exit 0
  fi
done
echo "ALL PICKED: $(git log --oneline -1 | cut -c1-100)"
git log --oneline -8 | cat
