#!/usr/bin/env python3
"""Compact M3 rotation summary from m3-analyze.json."""
import json

REL = "/mnt/e/Workspace/_work/release-032/release-058/"
d = json.load(open(REL + "m3-analyze.json"))
tags = ["m3off1", "m3off2", "m3off3", "m3n1a", "m3n5a", "m3n5b", "m3n30a"]


def b1(r, p):
    a = r[p]["pf_avg"]
    return a[0] if a else 0


def b2(r, p):
    a = r[p]["pf_avg"]
    return a[1] if len(a) > 1 else 0


print("tag       | p1r1: b1 b2 midmax | p2r1: b1 midmax | p1r2: maxavg midmax | p2r2: maxavg midmax")
for t in tags:
    r = d[t]
    print("%-9s | %6d %6d %6d | %6d %6d | %6d %6d | %6d %6d" % (
        t, b1(r, "p1r1"), b2(r, "p1r1"), r["p1r1"]["mid_max"],
        b1(r, "p2r1"), r["p2r1"]["mid_max"],
        r["p1r2"]["pf_max"], r["p1r2"]["mid_max"],
        r["p2r2"]["pf_max"], r["p2r2"]["mid_max"]))
print()
print("p1r1 first 4 PFRAME blocks avg_us / first 3 mid_us:")
for t in tags:
    print(" ", t, d[t]["p1r1"]["pf_avg"][:4], "mid:", d[t]["p1r1"]["mid"][:4])
print()
print("p1r2/p2r2 pf_avg lists:")
for t in tags:
    print(" ", t, "p1r2:", d[t]["p1r2"]["pf_avg"][:4], "p2r2:", d[t]["p2r2"]["pf_avg"][:4])
