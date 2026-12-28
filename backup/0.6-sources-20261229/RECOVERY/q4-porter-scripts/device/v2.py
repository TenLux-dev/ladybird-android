#!/usr/bin/env python3
"""Q4 V2 Moto harness (q4-qa): jitdiag r35/r41, r31-cb-bench, Built-in, x500+WEBGL-FENCE, regression tests.
Usage: python v2.py state|jit|bench|x500|tests|all [--install APK] [--runs N]
ADB = Windows adb; Moto ZY22DZVLMC; HTTP server on 127.0.0.1:8091 (serves media-test, logs /__report to v2/page.log).
"""
import argparse, http.server, json, re, statistics, socketserver, subprocess, sys, threading, time
try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass
from datetime import datetime
from pathlib import Path
from urllib.parse import parse_qs

ADB = r"C:\Users\cjdarklord\AppData\Local\Android\Sdk\platform-tools\adb.exe"
SER = "ZY22DZVLMC"
PKG = "tech.tenlux.ladybird"
D = Path(r"E:\Workspace\_work\release-032\q4-team\q4v2\device")
ROOT = r"E:\Workspace\_work\media-test"
LOG = D / "page.log"
F = "/sdcard/Android/data/tech.tenlux.ladybird/files"
F0 = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files"
PORT = 8091
(D / "logs").mkdir(parents=True, exist_ok=True)
(D / "shots").mkdir(parents=True, exist_ok=True)


def adb(*a, timeout=180):
    try:
        r = subprocess.run([ADB, "-s", SER, *a], capture_output=True, timeout=timeout)
        return r.stdout.decode("utf-8", "replace") + r.stderr.decode("utf-8", "replace")
    except subprocess.TimeoutExpired:
        return "ADB_TIMEOUT " + " ".join(a)


def adb_bytes(*a, timeout=180):
    return subprocess.run([ADB, "-s", SER, *a], capture_output=True, timeout=timeout).stdout


mutex = threading.Lock()


class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **kw):
        super().__init__(*a, directory=ROOT, **kw)

    def log_message(self, fmt, *args):
        pass

    def do_GET(self):
        if self.path.startswith("/__report") or self.path.startswith("/__ping"):
            with mutex:
                with open(LOG, "a", encoding="utf-8") as fh:
                    fh.write(datetime.now().strftime("%H:%M:%S ") + self.path + "\n")
            self.send_response(204)
            self.send_header("Access-Control-Allow-Origin", "*")
            self.end_headers()
            return
        super().do_GET()


class Server(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


HTTPD = None


def start_server():
    global HTTPD
    if HTTPD is None:
        HTTPD = Server(("127.0.0.1", PORT), Handler)
        threading.Thread(target=HTTPD.serve_forever, daemon=True).start()
    return HTTPD


def report_count():
    return len(LOG.read_text(encoding="utf-8", errors="replace").splitlines()) if LOG.exists() else 0


def read_reports(since):
    lines = LOG.read_text(encoding="utf-8", errors="replace").splitlines() if LOG.exists() else []
    return lines[since:]


def parse_report(line):
    i = line.find("/__report?")
    if i < 0:
        return {}
    q = line[i + len("/__report?"):]
    return {k: v[0] for k, v in parse_qs(q, keep_blank_values=True).items()}


def launch(page, tag="v2", fresh=True):
    adb("reverse", "tcp:8091", "tcp:8091")
    if fresh:
        adb("shell", f"am force-stop {PKG}; sleep 1")
    url = f"http://127.0.0.1:8091/{page}"
    url += ("&" if "?" in page else "?") + f"cb={tag}"
    adb("shell", f"am start -a android.intent.action.VIEW -d '{url}' -n {PKG}/.LadybirdActivity")
    return url


def wait_report(since, test, timeout):
    t0 = time.time()
    while time.time() - t0 < timeout:
        reps = [parse_report(l) for l in read_reports(since) if f"test={test}" in l]
        if reps:
            return reps[-1], time.time() - t0
        time.sleep(0.25)
    return None, time.time() - t0


def shot(name):
    data = adb_bytes("exec-out", "screencap", "-p")
    p = D / "shots" / name
    p.write_bytes(data)
    return str(p)


def crash_lines(txt):
    return [l for l in txt.splitlines() if re.search(r"FATAL EXCEPTION|SIGSEGV|ANR in tech|Fatal signal|VERIFIER|crash-", l)]


def clean_flags():
    adb("shell", f"am force-stop {PKG}; rm -f {F}/*.flag {F}/jitdiag.log; rm -rf {F}/jitcov")


def strip_prefix(line):
    """'12-25 02:42:20.568 W/xxx (14878): text' -> 'text'"""
    i = line.find("): ")
    return line[i + 3:] if i >= 0 else line


# ---------------- state ----------------
def cmd_state():
    print("== package")
    print(adb("shell", 'dumpsys package tech.tenlux.ladybird | grep -E "versionName=|versionCode=|lastUpdateTime=" | head -4').strip())
    print("== activity")
    print(adb("shell", "dumpsys activity activities | grep -m1 mResumedActivity").strip())
    print("== flags/files")
    print(adb("shell", f"ls -la {F}/*.flag 2>/dev/null; ls -la {F}/jitdiag.log 2>/dev/null; ls -d {F}/jitcov 2>/dev/null").strip() or "(none)")
    print("== reverse/forward")
    print(adb("reverse", "--list").strip() or "(none)")
    print(adb("forward", "--list").strip() or "(none)")


# ---------------- jitdiag ----------------
def analyze_diag(diag):
    rows = []
    for l in diag.splitlines():
        m = re.search(r"JIT-DIAG compiled len=(\d+) nodes=(\d+) generic=(\d+) call_slow_path=(\d+) slow_ops=(\S*) name=(\S+)", l)
        if m:
            slow = m.group(5)
            rows.append({
                "len": int(m.group(1)), "nodes": int(m.group(2)), "call_slow_path": int(m.group(4)),
                "slow_ops": slow, "name": m.group(6), "has_Call": "CallSlowPath.Call" in slow,
            })
    return rows


def cmd_jit():
    start_server()
    clean_flags()
    adb("shell", f"touch {F}/js-jit-diag.flag")
    adb("shell", f"echo 'coverage={F0}/jitcov' > {F}/js-jit-opts.flag")
    print("flags:", adb("shell", f"ls {F}/js-jit-*.flag; cat {F}/js-jit-opts.flag").strip().replace("\n", " | "))
    out = {}
    for name, page, test, timeout in [
        ("r35", "r35-find-diag.html", "r35fd", 25),
        ("r41", "r41-mapinline-probe.html", "r41mi", 40),
    ]:
        adb("shell", f"rm -f {F}/jitdiag.log; rm -rf {F}/jitcov")
        since = report_count()
        adb("shell", "logcat -c")
        url = launch(page, tag=f"v2{name}")
        rep, dt = wait_report(since, test, timeout)
        time.sleep(1.5)
        diag = adb("shell", f"cat {F}/jitdiag.log 2>/dev/null")
        (D / f"jitdiag-{name}.log").write_text(diag, encoding="utf-8")
        lg = adb("logcat", "-d", "-v", "time")
        (D / "logs" / f"{name}-logcat.txt").write_text(lg, encoding="utf-8")
        shot(f"{name}.png")
        rows = analyze_diag(diag)
        out[name] = {"url": url, "report": rep, "wait_s": round(dt, 1), "diag_rows": rows,
                     "diag_lines": len(diag.splitlines()), "crash": crash_lines(lg)}
        print(f"--- {name} report (wait {dt:.1f}s): {json.dumps(rep, ensure_ascii=False)}")
        for r in rows:
            if r["name"] in ("map", "filter", "find") or r["name"].startswith("one"):
                print(f"    {r['name']}: len={r['len']} nodes={r['nodes']} call_slow_path={r['call_slow_path']} has_Call={r['has_Call']} slow_ops={r['slow_ops']}")
        print(f"    diag lines={len(diag.splitlines())} crash={len(out[name]['crash'])}")
        # copy jitcov file list (names only)
        cov = adb("shell", f"ls {F}/jitcov 2>/dev/null")
        (D / f"jitcov-{name}.txt").write_text(cov, encoding="utf-8")
    adb("shell", f"rm -f {F}/js-jit-diag.flag {F}/js-jit-opts.flag {F}/jitdiag.log; rm -rf {F}/jitcov")
    (D / "jitdiag-results.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    print("jit done")


# ---------------- bench ----------------
def cmd_bench():
    start_server()
    clean_flags()
    out = {"r31": [], "builtin": []}
    for i in (1, 2):
        since = report_count()
        adb("shell", "logcat -c")
        url = launch("r31-cb-bench.html", tag=f"v2r31-{i}")
        rep, dt = wait_report(since, "r31cb", 20)
        time.sleep(0.6)
        lg = adb("logcat", "-d", "-v", "time")
        (D / "logs" / f"r31-{i}-logcat.txt").write_text(lg, encoding="utf-8")
        out["r31"].append({"report": rep, "wait_s": round(dt, 1), "crash": crash_lines(lg)})
        print(f"--- r31 run{i} (wait {dt:.1f}s): {json.dumps(rep, ensure_ascii=False)}")
        time.sleep(3)
    for i in (1, 2):
        since = report_count()
        adb("shell", "logcat -c")
        url = launch("r22-builtin-prof.html", tag=f"v2builtin-{i}")
        rep, dt = wait_report(since, "bwbuiltinprof", 110)
        time.sleep(0.6)
        lg = adb("logcat", "-d", "-v", "time")
        (D / "logs" / f"builtin-{i}-logcat.txt").write_text(lg, encoding="utf-8")
        shot(f"builtin-{i}.png")
        out["builtin"].append({"report": rep, "wait_s": round(dt, 1), "crash": crash_lines(lg)})
        print(f"--- builtin run{i} (wait {dt:.1f}s): {json.dumps(rep, ensure_ascii=False)[:500]}")
        time.sleep(3)
    (D / "bench-results.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    print("bench done")


# ---------------- x500 ----------------
def cmd_x500(runs=2):
    start_server()
    clean_flags()
    out = []
    for i in range(1, runs + 1):
        adb("shell", f"am force-stop {PKG}; sleep 1; logcat -c")
        url = launch("webgl3d.html?n=500", tag=f"x500-{i}", fresh=False)
        time.sleep(16)
        adb("shell", "logcat -c")
        time.sleep(20)
        txt = adb("logcat", "-d", "-v", "time")
        (D / f"x500-{i}.log").write_text(txt, encoding="utf-8")
        shot(f"x500-{i}.png")
        fps = [float(x) for x in re.findall(r"LBSwap\s*\(\s*\d+\):\s*fps=([0-9.]+)", txt)]
        stats = [strip_prefix(l) for l in txt.splitlines() if "WEBGL-FENCE: stats" in l]
        last = stats[-1] if stats else ""
        kv = dict(re.findall(r"(\w+)=(\d+)", last))
        bad = [l for l in txt.splitlines() if "WEBGL-FENCE: stats" not in l and re.search(r"FATAL EXCEPTION|SIGSEGV|ANR in tech|Fatal signal|GPU context was lost|WEBGL-FENCE: wait |WEBGL-FENCE: eglCreateSync|WEBGL-FENCE: .*fallback|WEBGL-SHARED: fallback|fallback ->|failed ->", l)]
        r = {
            "run": i, "url": url, "n_fps": len(fps),
            "median": round(statistics.median(fps), 1) if fps else None,
            "mean": round(sum(fps) / len(fps), 1) if fps else None,
            "lo": min(fps) if fps else None, "hi": max(fps) if fps else None,
            "fps": fps,
            "fence_stats_raw": last, "fence": kv,
            "bad_lines": len(bad), "bad_sample": bad[:3], "crash": len(crash_lines(txt)),
        }
        out.append(r)
        print(f"--- x500 run{i}: n={r['n_fps']} median={r['median']} mean={r['mean']} lo={r['lo']} hi={r['hi']}")
        print(f"    fence: {last or '(no stats)'}")
        print(f"    bad={r['bad_lines']} crash={r['crash']} {ascii(bad[:2])}")
        time.sleep(3)
    (D / "x500-results.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    print("x500 done")


# ---------------- regression tests ----------------
TESTS = [
    ("r19-array-test.html", "r17-array", 40),
    ("r22-sort-test.html", "r22-sort", 40),
    ("r23-cssom-test.html", "r23-cssom", 30),
    ("r32-dom-test.html", "r32dom", 40),
    ("r33-style-test.html", "r33st", 40),
    ("splice-test.html", "splice", 30),
    ("ta-semantics.html", "ta-semantics", 40),
    ("ta-nursery-sem.html", "ta-nursery-sem", 40),
    ("ta-lazybuf-sem.html", "ta-lazybuf-sem", 45),
    ("webgl-texbuf.html", "webgl-texbuf", 40),
    ("r29-regexp-test.html", "r29re", 40),
    ("r30-freeze-test.html", "r30freeze", 40),
    ("r27-remove-test.html", "r27remove", 40),
]


def parse_test_rep(rep):
    if rep is None:
        return None
    if "d" in rep:
        try:
            j = json.loads(rep["d"])
            if isinstance(j, dict) and "pass" in j:
                return {"pass": j.get("pass"), "fail": j.get("fail"), "failed": j.get("failed")}
            return {"raw_keys": list(j)[:15] if isinstance(j, dict) else type(j).__name__}
        except Exception as e:
            return {"parse_error": str(e), "raw": rep["d"][:200]}
    if "pass" in rep:
        return {"pass": int(rep.get("pass", -1)), "fail": int(rep.get("fail", -1)),
                "failed": rep.get("failed", ""), "threw": rep.get("threw", "")}
    return {"raw": rep}


def cmd_tests():
    start_server()
    clean_flags()
    out = []
    for page, test, timeout in TESTS:
        since = report_count()
        adb("shell", "logcat -c")
        url = launch(page, tag=f"v2t-{test}")
        rep, dt = wait_report(since, test, timeout)
        time.sleep(0.8)
        lg = adb("logcat", "-d", "-v", "time")
        (D / "logs" / f"test-{test}-logcat.txt").write_text(lg, encoding="utf-8")
        shot(f"test-{test}.png")
        parsed = parse_test_rep(rep)
        r = {"page": page, "test": test, "wait_s": round(dt, 1), "result": parsed, "crash": crash_lines(lg)}
        out.append(r)
        print(f"--- {test}: wait={dt:.1f}s {json.dumps(parsed, ensure_ascii=False)} crash={len(r['crash'])}")
        time.sleep(2)
    (D / "tests-results.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    print("tests done")


def cmd_cleanup():
    adb("shell", f"am force-stop {PKG}; rm -f {F}/*.flag {F}/jitdiag.log; rm -rf {F}/jitcov; input keyevent KEYCODE_HOME")
    adb("reverse", "--remove", "tcp:8091")
    time.sleep(2)
    cmd_state()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("mode", choices=["state", "jit", "bench", "x500", "tests", "all", "cleanup", "install"])
    ap.add_argument("--install", default=None)
    ap.add_argument("--runs", type=int, default=2)
    a = ap.parse_args()
    if a.mode == "install" or a.install:
        if a.install:
            print("install:", a.install)
            r = adb("install", "-r", a.install, timeout=400)
            print(r.strip()[-500:])
        cmd_state()
        if a.mode == "install":
            return
    if a.mode == "state":
        cmd_state()
    elif a.mode == "jit":
        cmd_jit()
    elif a.mode == "bench":
        cmd_bench()
    elif a.mode == "x500":
        cmd_x500(a.runs)
    elif a.mode == "tests":
        cmd_tests()
    elif a.mode == "all":
        cmd_state()
        cmd_jit()
        cmd_bench()
        cmd_x500(a.runs)
        cmd_tests()
    elif a.mode == "cleanup":
        cmd_cleanup()


if __name__ == "__main__":
    main()
