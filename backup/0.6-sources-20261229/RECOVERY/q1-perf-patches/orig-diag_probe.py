"""Run a page on Moto with the diag APK, capturing q1diag.log + Q1READ logcat lines."""
import json, os, re, subprocess, sys, time
from pathlib import Path
from urllib.parse import parse_qs

ADB = r"C:\Users\cjdarklord\AppData\Local\Android\Sdk\platform-tools\adb.exe"
SER = "ZY22DZVLMC"
PKG = "tech.tenlux.ladybird"
QA = Path(r"E:\Workspace\_work\release-032\qa-055")
LOG = QA / "page.log"
OUT = Path(r"E:\Workspace\_work\release-032\release-057\q1dep\diag")
OUT.mkdir(parents=True, exist_ok=True)


def adb(*a, timeout=60):
    r = subprocess.run([ADB, "-s", SER, *a], capture_output=True, timeout=timeout)
    return r.stdout.decode("utf-8", "replace") + r.stderr.decode("utf-8", "replace")


def reports():
    return LOG.read_text(encoding="utf-8", errors="replace").splitlines() if LOG.exists() else []


def run(kind, label, runs, q=""):
    for i in range(1, runs + 1):
        adb("shell", f"am force-stop {PKG}; rm -f /storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q1diag.log; logcat -c; sleep 1")
        adb("reverse", "tcp:8091", "tcp:8091")
        since = len(reports())
        ts = int(time.time() * 1000)
        if kind == "bench":
            url = f"http://127.0.0.1:8091/style-bench-r23.html?autorun&cb=q1diag-{ts}"
            test = "stylebench"
        else:
            url = f"http://127.0.0.1:8091/q1dep-split.html?autorun&cb=q1diag-{ts}&{q}"
            test = "q1split"
        adb("shell", f"am start -a android.intent.action.VIEW -d '{url}' -n {PKG}/.LadybirdActivity")
        t0 = time.time()
        rep = None
        while time.time() - t0 < 110:
            for l in reports()[since:]:
                if f"test={test}" in l:
                    rep = {k: v[0] for k, v in parse_qs(l[l.find('/__report?') + len('/__report?'):], keep_blank_values=True).items()}
                    break
            if rep:
                break
            time.sleep(0.5)
        time.sleep(1.0)
        lc = adb("logcat", "-d", "-v", "time")
        (OUT / f"{label}-{i}-logcat.txt").write_text(lc, encoding="utf-8")
        dl = adb("shell", "cat /storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q1diag.log 2>/dev/null")
        (OUT / f"{label}-{i}-q1diag.log").write_text(dl, encoding="utf-8")
        reads = [l for l in lc.splitlines() if "Q1READ" in l]
        print(f"== {label} run{i}: rep={ {k: rep.get(k) for k in ('getComputedStyle','gcsFirst','gcsRestA','gcsRestB','gcsRest','gcs','total') if rep and k in rep} }")
        for l in dl.splitlines():
            print("   ", l[:260])
        for l in reads[-3:]:
            print("   ", l[l.find("Q1READ"):][:240])


if __name__ == "__main__":
    kind, label, n = sys.argv[1], sys.argv[2], int(sys.argv[3])
    q = sys.argv[4] if len(sys.argv) > 4 else ""
    run(kind, label, n, q)
