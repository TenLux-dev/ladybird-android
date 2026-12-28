#!/usr/bin/env python3
"""Q4 V2 device smoke: basic sites render, no crash, resolved activity = LadybirdActivity."""
import sys, time, json
from pathlib import Path

D = Path(r"E:\Workspace\_work\release-032\q4-team\q4v2\device")
sys.path.insert(0, str(D))
import v2  # noqa: E402

SITES = [
    ("example", "https://example.com/"),
    ("github", "https://github.com/"),
    ("wikipedia", "https://www.wikipedia.org/"),
]
out = []
for name, url in SITES:
    v2.adb("shell", f"am force-stop {v2.PKG}; sleep 1")
    v2.adb("shell", "logcat -c")
    v2.adb("shell", f"am start -a android.intent.action.VIEW -d '{url}' -n {v2.PKG}/.LadybirdActivity")
    time.sleep(10)
    v2.shot(f"site-{name}.png")
    res = v2.adb("shell", "dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | head -2")
    lg = v2.adb("logcat", "-d", "-v", "time")
    (D / "logs" / f"site-{name}-logcat.txt").write_text(lg, encoding="utf-8")
    crash = v2.crash_lines(lg)
    out.append({"site": name, "url": url, "resumed": res.strip()[:300], "crash": crash})
    print(f"--- {name}: resumed={res.strip()[:160]} crash={len(crash)}", flush=True)
    if crash:
        print("   ", crash[:3])
# crash buffer
cb = v2.adb("shell", "logcat -b crash -d")
(D / "logs" / "crash-buffer.txt").write_text(cb, encoding="utf-8")
print("crash-buffer bytes:", len(cb.strip()))
(D / "basic-sites.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
print("basic sites done")
