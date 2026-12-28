#!/usr/bin/env bash
Q=/mnt/e/Workspace/_work/release-032/q4-team/q4v2
mkdir -p "$Q/device/logs" "$Q/device/shots"
python3 - <<'PY'
from pathlib import Path
src = Path('/mnt/e/Workspace/_work/release-032/q4-team/v2/v2.py').read_text(encoding='utf-8')
dst = src.replace('D = Path(r"E:\\Workspace\\_work\\release-032\\q4-team\\v2")',
                  'D = Path(r"E:\\Workspace\\_work\\release-032\\q4-team\\q4v2\\device")')
assert dst != src, 'D line not replaced'
Path('/mnt/e/Workspace/_work/release-032/q4-team/q4v2/device/v2.py').write_text(dst, encoding='utf-8')
print('device/v2.py written; D ->', [l for l in dst.splitlines() if l.startswith('D = ')][0])
PY
grep -n '^D = \|^ROOT\|^ADB\|^SER' "$Q/device/v2.py" | head -4
