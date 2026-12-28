import re, subprocess, os, sys, time, json
from pathlib import Path
Q = Path("/mnt/e/Workspace/_work/release-032/q4-team/q4v2")
M = Path("/mnt/e/Workspace/_work/media-test")
JS = "/root/lb-porter-host/Build/host-jit-q4p/bin/js"
SHIM = """
if (typeof performance === 'undefined') { var performance = { now: function () { return 0; } }; }
performance = { now: function () { return Date.now(); } };
var __printed = '';
var document = { getElementById: function () { return { set textContent(v) { __printed = String(v); } }; } };
function fetch() { return { catch: function () {} }; }
"""
def make(name, html, r, tag):
    text = (M / html).read_text(encoding="utf-8")
    body = re.search(r"<script>(.*?)</script>", text, re.S).group(1)
    old = "var N = 3000, R = 200;"
    assert old in body
    body = body.replace(old, f"var N = 3000, R = {r};", 1)
    d = Q / "run"; d.mkdir(exist_ok=True)
    p = d / f"{name}-{tag}.js"
    p.write_text(SHIM + body + "\nconsole.log('OUT ' + __printed.replace(/\\n/g, ' | '));\n", encoding="utf-8")
    return p

def parse_ir(text, jsfile):
    src = jsfile.read_text(encoding="utf-8")
    mlines = set(src.count("\n", 0, m.start()) + 1 for m in re.finditer(r"measure\('[^']+', function", src))
    parts = re.split(r"^JIT code for ", text, flags=re.M)[1:]
    out = []
    for p in parts:
        head, _, body = p.partition("\n")
        mm = re.match(r"(.+?) \((.+):(\d+):(\d+)\):", head)
        name = mm.group(1) if mm else head.split(" (")[0]
        line = int(mm.group(3)) if mm else 0
        col = int(mm.group(4)) if mm else 0
        nodes = len(re.findall(r"^  v\d+", body, re.M))
        calls = len(re.findall(r"CallSlowPath Call", body))
        out.append({"name": name, "line": line, "col": col, "nodes": nodes, "calls": calls})
    wrappers = [b for b in out if b["line"] in mlines and b["col"] < 65]
    builtins = [b for b in out if b["name"] in ("map", "find", "filter", "forEach", "some", "every")]
    return out, wrappers, builtins

def ir(name, html, r=200, tag="r200", extra=""):
    p = make(name, html, r, tag)
    env = dict(os.environ, LIBJS_JIT="dump-ir" + ("," + extra if extra else "") + ",coverage=/tmp/q4v2cov")
    res = subprocess.run([JS, str(p)], capture_output=True, text=True, env=env, timeout=300)
    (Q / "run" / f"{name}-{tag}-ir.txt").write_text(res.stderr, encoding="utf-8")
    (Q / "run" / f"{name}-{tag}-out.txt").write_text(res.stdout, encoding="utf-8")
    blocks, wrappers, builtins = parse_ir(res.stderr, p)
    print(f"=== {name} {tag} rc={res.returncode}: blocks={len(blocks)} wrappers={len(wrappers)} builtins={[(b['name'], b['nodes'], b['calls']) for b in builtins]}")
    for b in wrappers:
        print(f"    wrapper @{b['line']}:{b['col']} nodes={b['nodes']} Call={b['calls']}")
    print("    OUT:", res.stdout.strip()[:220])
    return res

def timing(name, html, r=200, tag="r200", extra="threshold=100", reps=5):
    p = make(name, html, r, tag)
    env = dict(os.environ, LIBJS_JIT=(extra + "," if extra else "") + "coverage=/tmp/q4v2cov")
    times = []
    out = ""
    for _ in range(reps):
        t0 = time.perf_counter()
        res = subprocess.run([JS, str(p)], capture_output=True, text=True, env=env, timeout=300)
        dt = (time.perf_counter() - t0) * 1000
        times.append(dt)
        out = res.stdout.strip()[:200]
        rc = res.returncode
    times_sorted = sorted(times)
    med = times_sorted[len(times)//2]
    print(f"=== timing {name} {tag} opts={extra!r}: rc={rc} ms={[round(x,1) for x in times]} median={med:.1f} min={min(times):.1f} | {out}")
    return {"name": name, "tag": tag, "opts": extra, "times_ms": [round(x, 2) for x in times], "median_ms": round(med, 2), "min_ms": round(min(times), 2), "rc": rc, "out": out}

if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "ir"
    if mode == "ir":
        ir("r35", "r35-find-diag.html", 200, "r200")
        ir("r41", "r41-mapinline-probe.html", 200, "r200")
    elif mode == "timing":
        res = []
        for name, html in [("r35", "r35-find-diag.html"), ("r41", "r41-mapinline-probe.html")]:
            res.append(timing(name, html, 200, "r200", "threshold=100"))
        (Q / "timing.json").write_text(json.dumps(res, indent=1))
        print("wrote timing.json")
