import json, re, statistics, subprocess, time
from pathlib import Path
ADB = r"C:\Users\cjdarklord\AppData\Local\Android\Sdk\platform-tools\adb.exe"
SER = "adb-130243749V004997-v7GoAG._adb-tls-connect._tcp"
PKG = "tech.tenlux.ladybird"
D = Path(r"E:\Workspace\_work\release-032\release-058\dirtydom\secpicks-tecno")
D.mkdir(parents=True, exist_ok=True)


def adb(*a, timeout=180):
    r = subprocess.run([ADB, "-s", SER, *a], capture_output=True, timeout=timeout)
    return r.stdout.decode("utf-8", "replace") + r.stderr.decode("utf-8", "replace")


runs = 2
out = []
for i in range(1, runs + 1):
    adb("shell", f"am force-stop {PKG}; sleep 1; logcat -c")
    adb("reverse", "tcp:8091", "tcp:8091")
    url = f"http://127.0.0.1:8091/webgl3d.html?n=500&cb=secpicks-t{i}"
    adb("shell", f"am start -a android.intent.action.VIEW -d '{url}' -n {PKG}/.LadybirdActivity")
    time.sleep(16)
    adb("shell", "logcat -c")
    time.sleep(20)
    txt = adb("logcat", "-d", "-v", "time")
    (D / f"x500-{i}.log").write_text(txt, encoding="utf-8")
    fps = [float(x) for x in re.findall(r"LBSwap\s*\(\s*\d+\):\s*fps=([0-9.]+)", txt)]
    stats = [l for l in txt.splitlines() if "WEBGL-FENCE: stats" in l]
    last = stats[-1] if stats else ""
    kv = dict(re.findall(r"(\w+)=(\d+)", last))
    bad = [l for l in txt.splitlines() if "WEBGL-FENCE: stats" not in l and re.search(r"FATAL EXCEPTION|SIGSEGV|ANR in tech|Fatal signal|GPU context was lost", l)]
    r = {"run": i, "url": url, "n_fps": len(fps), "median": round(statistics.median(fps), 1) if fps else None,
         "mean": round(sum(fps) / len(fps), 1) if fps else None, "lo": min(fps) if fps else None, "hi": max(fps) if fps else None,
         "fps": fps, "fence": kv, "fence_raw": last[:200], "bad_lines": len(bad), "bad_sample": bad[:2]}
    out.append(r)
    print(f"--- x500 tecno run{i}: n={r['n_fps']} median={r['median']} mean={r['mean']} lo={r['lo']} hi={r['hi']} fence={kv} bad={r['bad_lines']}", flush=True)
    time.sleep(3)
(D / "x500-results.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
print("X500 TECNO DONE", flush=True)
