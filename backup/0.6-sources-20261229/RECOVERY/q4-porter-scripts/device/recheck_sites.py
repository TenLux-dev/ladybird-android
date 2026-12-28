#!/usr/bin/env python3
"""Re-check github/wikipedia with a longer wait (initial 10 s shot was still loading)."""
import sys, time, json
from pathlib import Path
D = Path(r"E:\Workspace\_work\release-032\q4-team\q4v2\device")
sys.path.insert(0, str(D))
import v2  # noqa: E402

out = []
for name, url in [("github", "https://github.com/"), ("wikipedia", "https://www.wikipedia.org/")]:
    v2.adb("shell", f"am force-stop {v2.PKG}; sleep 1")
    v2.adb("shell", "logcat -c")
    v2.adb("shell", f"am start -a android.intent.action.VIEW -d '{url}' -n {v2.PKG}/.LadybirdActivity")
    time.sleep(22)
    v2.shot(f"site-{name}-2.png")
    res = v2.adb("shell", "dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | head -2")
    lg = v2.adb("logcat", "-d", "-v", "time")
    (D / "logs" / f"site-{name}-2-logcat.txt").write_text(lg, encoding="utf-8")
    crash = v2.crash_lines(lg)
    out.append({"site": name, "url": url, "resumed": res.strip()[:300], "crash": crash})
    print(f"--- {name}-2: resumed={res.strip()[:150]} crash={len(crash)}", flush=True)
(D / "basic-sites-recheck.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
print("recheck done")
