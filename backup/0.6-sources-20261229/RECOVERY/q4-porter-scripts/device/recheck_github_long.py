#!/usr/bin/env python3
import sys, time
from pathlib import Path
D = Path(r"E:\Workspace\_work\release-032\q4-team\q4v2\device")
sys.path.insert(0, str(D))
import v2  # noqa: E402
v2.adb("shell", f"am force-stop {v2.PKG}; sleep 1")
v2.adb("shell", "logcat -c")
v2.adb("shell", f"am start -a android.intent.action.VIEW -d 'https://github.com/' -n {v2.PKG}/.LadybirdActivity")
for s in (20, 25, 25):
    time.sleep(s)
    v2.shot(f"site-github-long-{s}.png")
    lg = v2.adb("logcat", "-d", "-v", "time")
    print("after", s, "s: crash=", len(v2.crash_lines(lg)), "shot=site-github-long-%d.png" % s, flush=True)
(D / "logs" / "site-github-long-logcat.txt").write_text(lg, encoding="utf-8")
print("github long done")
