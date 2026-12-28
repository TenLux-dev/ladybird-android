#!/usr/bin/env python3
"""After restoring owner-state 0.5.5: check github.com loads the same way (regression comparison, not a gate)."""
import sys, time, json
from pathlib import Path
D = Path(r"E:\Workspace\_work\release-032\q4-team\q4v2\device")
sys.path.insert(0, str(D))
import v2  # noqa: E402
v2.adb("shell", f"am force-stop {v2.PKG}; sleep 1")
v2.adb("shell", "logcat -c")
v2.adb("shell", f"am start -a android.intent.action.VIEW -d 'https://github.com/' -n {v2.PKG}/.LadybirdActivity")
time.sleep(70)
v2.shot("owner-github-70.png")
lg = v2.adb("logcat", "-d", "-v", "time")
(D / "logs" / "owner-github-logcat.txt").write_text(lg, encoding="utf-8")
crash = v2.crash_lines(lg)
print("owner github after 70s: crash=", len(crash))
(D / "owner-github.json").write_text(json.dumps({"site": "github", "url": "https://github.com/", "wait_s": 70, "crash": crash}, ensure_ascii=False, indent=1), encoding="utf-8")
