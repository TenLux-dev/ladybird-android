#!/usr/bin/env python3
"""Parse LBSwap fps= lines from a Tecno 60Hz A/B logcat and print stats.
Usage: python3 t60_fps.py t60-<tag>-logcat.txt"""
import sys, re
import statistics as st

path = sys.argv[1]
vals = []
for line in open(path, encoding="utf-8", errors="ignore"):
    if "LBSwap" in line and "fps=" in line:
        m = re.search(r"fps=([0-9.]+)", line)
        if m:
            vals.append(float(m.group(1)))
act = [v for v in vals if v >= 20]
print(f"{path}: samples={len(vals)} active(>=20)={len(act)}")
print("  all:", " ".join(f"{v:.1f}" for v in vals))
if act:
    print(f"  active: median={st.median(act):.1f} mean={sum(act)/len(act):.1f} max={max(act):.1f} min={min(act):.1f}")
