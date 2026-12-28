"""Q1 measurement runner for task-214 (q1-perf-dev). Uses qa-055/page.log (server.py on 8091, started by QA)."""
import json, os, sys, time, subprocess
from pathlib import Path
from urllib.parse import parse_qs

ADB = r"C:\Users\cjdarklord\AppData\Local\Android\Sdk\platform-tools\adb.exe"
SER = os.environ.get("Q1_SER", "ZY22DZVLMC")
PKG = "tech.tenlux.ladybird"
QA = Path(r"E:\Workspace\_work\release-032\qa-055")
LOG = QA / "page.log"
OUT = Path(r"E:\Workspace\_work\release-032\release-057\q1dep")


def adb(*a, timeout=60):
    r = subprocess.run([ADB, "-s", SER, *a], capture_output=True, timeout=timeout)
    return r.stdout.decode("utf-8", "replace") + r.stderr.decode("utf-8", "replace")


def reports():
    return LOG.read_text(encoding="utf-8", errors="replace").splitlines() if LOG.exists() else []


def parse(line):
    i = line.find("/__report?")
    return {k: v[0] for k, v in parse_qs(line[i + len("/__report?"):], keep_blank_values=True).items()}


def crash():
    c = adb("shell", "logcat -b crash -d | grep -c 'FATAL EXCEPTION\\|Fatal signal'").strip()
    a = adb("shell", "logcat -d | grep 'ANR in' | grep -vc adbd").strip()
    return f"crash={c} anr={a}"


def version():
    out = adb("shell", "dumpsys package tech.tenlux.ladybird | grep -E 'versionName=|versionCode=|lastUpdateTime=' | head -3")
    return " ".join(x.strip() for x in out.splitlines() if x.strip())


def run_one(url, test, wait, extra_key=None):
    adb("shell", f"am force-stop {PKG}; sleep 1; logcat -c")
    adb("reverse", "tcp:8091", "tcp:8091")
    since = len(reports())
    adb("shell", f"am start -a android.intent.action.VIEW -d '{url}' -n {PKG}/.LadybirdActivity")
    t0 = time.time()
    rep = None
    while time.time() - t0 < wait:
        for l in reports()[since:]:
            if f"test={test}" in l and (extra_key is None or f"{extra_key}=" in l):
                rep = parse(l)
                break
        if rep:
            break
        time.sleep(0.5)
    return rep, round(time.time() - t0, 1)


def main():
    kind = sys.argv[1]  # q1 | split
    n = int(sys.argv[2]) if len(sys.argv) > 2 else 5
    label = sys.argv[3] if len(sys.argv) > 3 else "cand"
    q = sys.argv[4] if len(sys.argv) > 4 else ""
    wait = 110
    res = {"kind": kind, "label": label, "q": q, "version": version(), "runs": []}
    print(f"[{label}] {kind} {q}: {res['version']}", flush=True)
    for i in range(1, n + 1):
        ts = int(time.time() * 1000)
        if kind == "q1":
            url = f"http://127.0.0.1:8091/style-bench-r23.html?autorun&cb=q1-{label}-{ts}"
            test, extra = "stylebench", None
        else:
            url = f"http://127.0.0.1:8091/q1dep-split.html?autorun&cb=sp-{label}-{ts}&{q}"
            test, extra = "q1split", f"cb=sp-{label}"
            if extra not in reports()[-1:] if False else False:
                pass
        rep, dt = run_one(url, test, wait, None)
        if rep is None:
            print(f"  run{i}: TIMEOUT ({dt}s) {crash()}", flush=True)
            res["runs"].append({"i": i, "timeout": True, "wait_s": dt})
        else:
            keep = {k: v for k, v in rep.items() if k not in ("ua",)}
            res["runs"].append({"i": i, "wait_s": dt, **keep})
            if kind == "q1":
                print(f"  run{i}: getComputedStyle={rep.get('getComputedStyle')} total={rep.get('total')} opacityVar={rep.get('opacityVar')} classList={rep.get('classList')} setAttr={rep.get('setAttr')} (wait {dt}s) {crash()}", flush=True)
            else:
                print("  run%d: %s (wait %ss) %s" % (i, " ".join(f"{k}={v}" for k, v in rep.items() if k in ("mode", "gcs", "gcsFirst", "gcsRest", "sets", "attrs", "create", "remove", "total")), dt, crash()), flush=True)
        time.sleep(1.0)
    (OUT / f"q1-{label}.json").write_text(json.dumps(res, ensure_ascii=False, indent=1), encoding="utf-8")


if __name__ == "__main__":
    main()
