#!/usr/bin/env bash
cd /root/lb-b2 || exit 1
python3 - <<'PY'
from pathlib import Path
p = Path("/root/lb-b2/UI/Android/build.gradle.kts")
s = p.read_text(encoding="utf-8")
i = s.index("<<<<<<< HEAD")
j = s.index(">>>>>>> 90b4d232499c")
j = s.index("\n", j) + 1
s = s[:i] + '        versionCode = 58\n        versionName = "0.5.10"\n' + s[j:]
s = s.replace("            versionCode = 1049\n", "            versionCode = 1050\n", 1)
p.write_text(s, encoding="utf-8")
print("build.gradle.kts resolved: vc58/0.5.10, izzy vc1050")
PY
git add UI/Android/build.gradle.kts
GIT_EDITOR=true git -c user.name="TenLux Lead" -c user.email="lead@tenlux.local" merge --continue >/tmp/eggcont.log 2>&1
echo "merge rc=$? -> $(git log --oneline -1 | cut -c1-90)"
git log --oneline -4 | cat
echo "== raster scale cpp around 1195-1265:"
sed -n "1190,1265p" Services/Compositor/AndroidHardwareBufferSurface.cpp | cut -c1-160
