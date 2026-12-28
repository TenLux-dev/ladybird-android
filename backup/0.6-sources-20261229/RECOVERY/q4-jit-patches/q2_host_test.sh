#!/usr/bin/env bash
cp /root/lb-b2/Libraries/LibJS/Rust/src/runtime/abstract_operations.rs /root/lb-q4wave/Libraries/LibJS/Rust/src/runtime/abstract_operations.rs || exit 1
cd /root/lb-q4wave || exit 1
echo "== ninja test262-runner:"
ninja -C Build/host-jit-q4w test262-runner 2>&1 | tail -3
cd /root/libjs-test262 || exit 1
echo "== JIT (frameless default ON), timeout 20:"
.venv/bin/python main.py -j /root/lb-q4wave/Build/host-jit-q4w/test262-runner -t /root/test262 -c 12 --timeout 20 --silent --summary --json --per-file /tmp/q2m-jit.json 2>&1 | tail -6
echo "== non-JIT (LIBJS_JIT=off, frameless default ON), timeout 20:"
LIBJS_JIT=off .venv/bin/python main.py -j /root/lb-q4wave/Build/host-jit-q4w/test262-runner -t /root/test262 -c 12 --timeout 20 --silent --summary --json --per-file /tmp/q2m-nojit.json 2>&1 | tail -6
echo "== baselines:"
find /root /mnt/e/Workspace/_work/release-032/release-058 -maxdepth 4 -name '*test262*per-file*.json' 2>/dev/null | head -8
python3 - <<'PY'
import json, glob, os
def load(p):
    o = json.load(open(p, encoding='utf-8'))
    if isinstance(o, dict):
        for k in ('results', 'tests', 'per_file', 'files'):
            if k in o and isinstance(o[k], (dict, list)): return o[k]
    return o
def norm(x):
    if isinstance(x, dict): return x
    if isinstance(x, list):
        d = {}
        for e in x:
            if isinstance(e, dict):
                k = e.get('file') or e.get('path') or e.get('name')
                if k: d[k] = e
        return d
    return {}
new = norm(load('/tmp/q2m-jit.json'))
print('new jit entries', len(new))
cands = glob.glob('/mnt/e/Workspace/_work/release-032/release-058/**/test262-jit-per-file-fix.json', recursive=True)[:3]
print('baseline candidates', cands)
if new and cands:
    base = norm(load(cands[0]))
    print('base entries', len(base))
    diff = []
    for k in set(new) | set(base):
        a, b = new.get(k), base.get(k)
        sa = json.dumps(a, sort_keys=True) if a is not None else None
        sb = json.dumps(b, sort_keys=True) if b is not None else None
        if sa != sb: diff.append(k)
    print('per-file DIFF count:', len(diff), diff[:5])
PY
