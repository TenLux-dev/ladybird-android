#!/bin/bash
# Q4 V2: full Test262 JIT on patched host runner.
OUT=/mnt/e/Workspace/_work/release-032/q4-team/q4v2/test262
mkdir -p "$OUT"
P=/root/lb-porter-host
BIN="$P/Build/host-jit-q4p/bin/test262-runner"
ls -la "$P/Build/host-jit-q4p/bin/"
export PATH=/root/.cargo/bin:/root/lb-hosttest/Build/vcpkg-release/downloads/tools/cmake-4.5.1-linux/cmake-4.5.1-linux-x86_64/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
cd /root/libjs-test262 || exit 1
t2=$(date +%s)
.venv/bin/python main.py -j "$BIN" -t /root/test262 -c 12 --timeout 10 --silent --summary --json --per-file "$OUT/perfile.json" > "$OUT/results.json" 2> "$OUT/err.txt"
rrc=$?
t3=$(date +%s)
echo "[$(date +%H:%M:%S)] full Test262 rc=$rrc elapsed=$((t3-t2))s stderr_bytes=$(stat -c %s "$OUT/err.txt")"
python3 - "$OUT" <<'PY'
import json, collections, sys
out=sys.argv[1]
def load(p):
    d=json.load(open(p))
    if isinstance(d,dict) and 'results' in d and isinstance(d['results'],dict): return d['results']
    return d
def cnt(r): return dict(collections.Counter(r.values()))
base=load('/mnt/e/Workspace/_work/release-032/host-test262-2026-12-24/test262-jit-per-file-fix.json')
r38=load('/root/lb-hosttest/Build/artifacts-round38/test262-05-jit-perfile.json')
pf=load(out+'/perfile.json')
res=json.load(open(out+'/results.json'))
lines=['duration: %s' % res.get('duration'), 'totals: %s' % json.dumps(res['results']['test']['results']), 'perfile n=%d %s' % (len(pf), cnt(pf))]
for nm,ref in [('baseline-0.4.8-jit',base),('ROUND38-jit',r38)]:
    diffs=sorted(k for k in set(pf)|set(ref) if pf.get(k)!=ref.get(k))
    lines.append(f'diff vs {nm}: {len(diffs)}')
    for k in diffs[:30]: lines.append('   %s %s -> %s' % (k,ref.get(k),pf.get(k)))
non=sorted(k for k,v in pf.items() if v!='PASSED'); bnon=sorted(k for k,v in base.items() if v!='PASSED')
lines.append('non-PASSED: %d; same set as baseline: %s' % (len(non), non==bnon))
txt='\n'.join(lines)+'\n'
open(out+'/compare.txt','w').write(txt); print(txt)
PY
