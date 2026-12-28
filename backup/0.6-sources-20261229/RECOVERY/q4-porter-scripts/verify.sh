#!/bin/bash
cd /mnt/e/Workspace/_work/release-032/q4-team/q4v2 || exit 1
JS=/root/lb-porter-host/Build/host-jit-q4p/bin/js
echo "=== IR ==="
python3 run_r.py ir > run/ir-final.txt 2>&1
cut -c1-240 run/ir-final.txt | head -24
echo "=== exits ==="
for n in r35 r41; do
  LIBJS_JIT=log-exits,threshold=100,coverage=/tmp/q4v2cov "$JS" "run/$n-r200.js" > "/tmp/q4v2-$n-exit3.out" 2> "/tmp/q4v2-$n-exit3.err"
  rc=$?
  echo "$n rc=$rc exits=$(grep -c 'JIT exit' /tmp/q4v2-$n-exit3.err) discards=$(grep -c 'JIT discard' /tmp/q4v2-$n-exit3.err) stderr_bytes=$(wc -c < /tmp/q4v2-$n-exit3.err)"
done
echo "=== timing ==="
python3 run_r.py timing 2>&1 | cut -c1-260
