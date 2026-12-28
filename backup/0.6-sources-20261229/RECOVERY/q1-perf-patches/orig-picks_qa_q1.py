#!/usr/bin/env python3
"""Independent QA harness for Q4 V2 (q4-qa, task-151): jitdiag r35/r41, 13 pages, stress page."""
import json, re, subprocess, sys, time
from pathlib import Path
from urllib.parse import parse_qs

ADB = r"C:\Users\cjdarklord\AppData\Local\Android\Sdk\platform-tools\adb.exe"
SER = "ZY22DZVLMC"
PKG = "tech.tenlux.ladybird"
QA = Path(r"E:\Workspace\_work\release-032\qa-055")
D = Path(r"E:\Workspace\_work\release-032\release-057\q1dep\regress")
D.mkdir(parents=True, exist_ok=True)
LOG = QA / "page.log"
F = "/sdcard/Android/data/tech.tenlux.ladybird/files"
F0 = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files"

TESTS = [
    ("r19-array-test.html", "r17-array", 40), ("r22-sort-test.html", "r22-sort", 40), ("r23-cssom-test.html", "r23-cssom", 30),
    ("r32-dom-test.html", "r32dom", 40), ("r33-style-test.html", "r33st", 40), ("splice-test.html", "splice", 30),
    ("ta-semantics.html", "ta-semantics", 40), ("ta-nursery-sem.html", "ta-nursery-sem", 40), ("ta-lazybuf-sem.html", "ta-lazybuf-sem", 45),
    ("webgl-texbuf.html", "webgl-texbuf", 40), ("r29-regexp-test.html", "r29re", 40), ("r30-freeze-test.html", "r30freeze", 40),
    ("r27-remove-test.html", "r27remove", 40),
]


def adb(*a, timeout=120):
    r = subprocess.run([ADB, "-s", SER, *a], capture_output=True, timeout=timeout)
    return r.stdout.decode("utf-8", "replace") + r.stderr.decode("utf-8", "replace")


def shot(name):
    data = subprocess.run([ADB, "-s", SER, "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout
    (D / name).write_bytes(data)


def reports():
    return LOG.read_text(encoding="utf-8", errors="replace").splitlines() if LOG.exists() else []


def parse_report(line):
    i = line.find("/__report?")
    if i < 0:
        return {}
    return {k: v[0] for k, v in parse_qs(line[i + len("/__report?"):], keep_blank_values=True).items()}


def launch(page, tag):
    adb("reverse", "tcp:8091", "tcp:8091")
    url = f"http://127.0.0.1:8091/{page}" + ("&" if "?" in page else "?") + f"cb={tag}"
    adb("shell", f"am start -a android.intent.action.VIEW -d '{url}' -n {PKG}/.LadybirdActivity")
    return url


def wait_report(since, test, timeout):
    t0 = time.time()
    while time.time() - t0 < timeout:
        reps = [parse_report(l) for l in reports()[since:] if f"test={test}" in l]
        if reps:
            return reps[-1], time.time() - t0
        time.sleep(0.25)
    return None, time.time() - t0


def crash_lines(txt):
    return [l for l in txt.splitlines() if re.search(r"FATAL EXCEPTION|SIGSEGV|ANR in tech|Fatal signal|VERIFIER|crash-", l)]


def clean():
    adb("shell", f"am force-stop {PKG}; rm -f {F}/*.flag {F}/jitdiag.log; rm -rf {F}/jitcov")


def parse_diag(diag):
    rows = []
    for l in diag.splitlines():
        m = re.search(r"JIT-DIAG (compiled|refuse|failure) ?(.*)", l)
        if not m:
            continue
        kind, rest = m.group(1), m.group(2)
        d = {"kind": kind}
        mm = re.search(r"len=(\d+) nodes=(\d+) generic=(\d+) call_slow_path=(\d+) slow_ops=(\S*) name=(.*)$", rest)
        if mm:
            d.update({"len": int(mm.group(1)), "nodes": int(mm.group(2)), "generic": int(mm.group(3)), "csp": int(mm.group(4)),
                      "slow_ops": mm.group(5), "name": mm.group(6), "has_Call": "CallSlowPath.Call:" in mm.group(5)})
        rows.append(d)
    return rows


def run_jit(label):
    clean()
    adb("shell", f"touch {F}/js-jit-diag.flag; echo 'coverage={F0}/jitcov' > {F}/js-jit-opts.flag")
    print("flags:", adb("shell", f"ls {F}/js-jit-*.flag; cat {F}/js-jit-opts.flag").strip().replace("\n", " | "), flush=True)
    out = {"label": label, "runs": {}}
    for i in (1, 2):
        for name, page, test, timeout in [("r35", "r35-find-diag.html", "r35fd", 25), ("r41", "r41-mapinline-probe.html", "r41mi", 40)]:
            adb("shell", f"rm -f {F}/jitdiag.log; rm -rf {F}/jitcov")
            since = len(reports())
            adb("shell", "logcat -c")
            url = launch(page, f"qa-{label}-{name}-{i}")
            rep, dt = wait_report(since, test, timeout)
            time.sleep(1.5)
            diag = adb("shell", f"cat {F}/jitdiag.log 2>/dev/null")
            (D / f"jit-{label}-{name}-{i}-diag.log").write_text(diag, encoding="utf-8")
            lg = adb("logcat", "-d", "-v", "time")
            (D / f"jit-{label}-{name}-{i}-logcat.txt").write_text(lg, encoding="utf-8")
            shot(f"jit-{label}-{name}-{i}.png")
            rows = parse_diag(diag)
            comp = [r for r in rows if r["kind"] == "compiled"]
            mff = [r for r in comp if re.match(r"(map|filter|find) \(BuiltinFile", r.get("name", ""))]
            report_sum = None
            if rep:
                vals = [int(v) for k, v in rep.items() if k != "test" and str(v).isdigit()]
                report_sum = sum(vals)
            rec = {"url": url, "report": rep, "report_sum_ms": report_sum, "wait_s": round(dt, 1),
                   "compiled": len(comp), "url_rows": len([r for r in comp if "(http" in r.get("name", "")]),
                   "diag_lines": len(diag.splitlines()), "diag_kinds": {k: sum(1 for r in rows if r["kind"] == k) for k in ("compiled", "refuse", "failure")},
                   "mff": [{"name": r["name"].split(" (")[0], "len": r["len"], "nodes": r["nodes"], "csp": r["csp"], "has_Call": r["has_Call"], "slow_ops": r["slow_ops"]} for r in mff],
                   "crash": crash_lines(lg)}
            out["runs"][f"{name}_{i}"] = rec
            print(f"[{label}] {name} #{i}: compiled={rec['compiled']} url_rows={rec['url_rows']} report_sum={report_sum}ms wait={rec['wait_s']}s mff={[(m['name'], m['len'], m['nodes'], m['csp'], m['has_Call']) for m in rec['mff']]} crash={len(rec['crash'])}", flush=True)
    adb("shell", f"rm -f {F}/js-jit-diag.flag {F}/js-jit-opts.flag {F}/jitdiag.log; rm -rf {F}/jitcov")
    (D / f"jit-{label}.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    return out


def parse_test(rep):
    if rep is None:
        return None
    if "d" in rep:
        try:
            j = json.loads(rep["d"])
            if isinstance(j, dict) and "pass" in j:
                return {"pass": j.get("pass"), "fail": j.get("fail")}
        except Exception:
            pass
    if "pass" in rep:
        return {"pass": int(rep.get("pass", -1)), "fail": int(rep.get("fail", -1))}
    return {"raw": rep}


def run_tests(label):
    clean()
    out = []
    for page, test, timeout in TESTS:
        since = len(reports())
        adb("shell", "logcat -c")
        launch(page, f"qa-{label}-{test}")
        rep, dt = wait_report(since, test, timeout)
        time.sleep(0.8)
        lg = adb("logcat", "-d", "-v", "time")
        (D / f"tests-{label}-{test}-logcat.txt").write_text(lg, encoding="utf-8")
        parsed = parse_test(rep)
        r = {"page": page, "test": test, "wait_s": round(dt, 1), "result": parsed, "crash": crash_lines(lg)}
        out.append(r)
        print(f"[{label}] {test}: {json.dumps(parsed)} wait={r['wait_s']}s crash={len(r['crash'])}", flush=True)
        time.sleep(1.5)
    (D / f"tests-{label}.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    return out


def run_stress(label):
    clean()
    since = len(reports())
    adb("shell", "logcat -c")
    launch("qa055-q4v2-stress.html", f"qa-{label}-stress")
    rep, dt = wait_report(since, "q4stress", 60)
    time.sleep(1.0)
    lg = adb("logcat", "-d", "-v", "time")
    (D / f"stress-{label}-logcat.txt").write_text(lg, encoding="utf-8")
    shot(f"stress-{label}.png")
    lines = [l for l in lg.splitlines() if "[Q4S]" in l]
    out = {"report": rep, "wait_s": round(dt, 1), "crash": crash_lines(lg), "q4s_lines": [l[l.find("[Q4S]"):][:300] for l in lines[:12]]}
    print(f"[{label}] stress report={json.dumps(rep)} wait={dt:.1f}s crash={len(out['crash'])} lines={out['q4s_lines']}", flush=True)
    (D / f"stress-{label}.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    return out


if __name__ == "__main__":
    mode, label = sys.argv[1], sys.argv[2]
    if mode == "jit":
        run_jit(label)
    elif mode == "tests":
        run_tests(label)
    elif mode == "stress":
        run_stress(label)
    elif mode == "clean":
        clean()
        print("cleaned")
    print("DONE", mode, label, flush=True)

