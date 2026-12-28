#!/usr/bin/env python3
"""Host checks for the GCh closures gate and caller-slot clearing (IR + exits)."""
import re, subprocess, os, sys
from pathlib import Path
Q = '/mnt/e/Workspace/_work/release-032/q4-team/q4v2'
JS = '/root/lb-porter-host/Build/host-jit-q4p/bin/js'

CASES = {
    'closure': '''var arr = new Array(2000); for (var i=0;i<2000;i++) arr[i]=i;
function runClosure(){ return arr.find(function(v){ return v===1999; }); }
var s=0; for (var k=0;k<400;k++) s += runClosure();
console.log('sink '+s);
''',
    'named': '''var arr = new Array(2000); for (var i=0;i<2000;i++) arr[i]=i;
function isLast(v){ return v===1999; }
function runNamed(){ return arr.find(isLast); }
var s=0; for (var k=0;k<400;k++) s += runNamed();
console.log('sink '+s);
''',
    'alternating': '''var arr = new Array(2000); for (var i=0;i<2000;i++) arr[i]=i;
function isA(v){ return v===1999; }
function isB(v){ return v===1999; }
function runAlt(){ return arr.find(alt ? isA : isB); }
var alt = 0, s=0; for (var k=0;k<400;k++) { alt = k & 1; s += runAlt(); }
console.log('sink '+s);
''',
}
os.makedirs(Q + '/run', exist_ok=True)
for name, src in CASES.items():
    p = f'{Q}/run/gate-{name}.js'
    open(p, 'w').write(src)
    env = dict(os.environ, LIBJS_JIT='dump-ir,log-exits,threshold=100,coverage=/tmp/q4v2cov')
    r = subprocess.run([JS, p], capture_output=True, text=True, env=env, timeout=120)
    Path(Q + f'/run/gate-{name}-ir.txt').write_text(r.stderr)
    blocks = re.findall(r'^JIT code for (.*)$', r.stderr, re.M)
    exits = len(re.findall(r'^JIT exit', r.stderr, re.M))
    discards = len(re.findall(r'^JIT discard', r.stderr, re.M))
    # standalone find block: named "find (BuiltinFile..."
    parts = re.split(r'^JIT code for ', r.stderr, flags=re.M)[1:]
    info = []
    for part in parts:
        head = part.split('\n', 1)[0]
        if head.startswith('find (') or head.startswith('map ('):
            body = part.split('\n', 1)[1]
            info.append((head.split(' (')[0], len(re.findall(r'^  v\d+', body, re.M)), body.count('CallSlowPath Call'),
                         'BranchTaggedEquals' in body, '2999' in body))
    print(f'--- {name}: rc={r.returncode} exits={exits} discards={discards} blocks={len(blocks)} out={r.stdout.strip()}')
    print('    find/map blocks (name, nodes, CallSlowPath.Call, TaggedEq branch, inlined 2999):', info)
