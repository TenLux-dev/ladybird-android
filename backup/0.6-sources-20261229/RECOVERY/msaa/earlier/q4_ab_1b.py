#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""q4-qa 5b-3 1b: interleaved 1b(tuned) <-> 1a(no scroll flags) on Moto. Distances (scroll_run) + cadence on tenlux (scroll_probe)."""
import subprocess, time, json, os, re, sys

R = "/mnt/e/Workspace/_work/release-032"
D = os.path.join(R, "release-058")
SER = "ZY22DZVLMC"
F = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files"
TENLUX = "https://tenlux.tech/limes/release-0.5.5/"


def adb(*a, timeout=90):
    return subprocess.run(["adb", "-s", SER, *a], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=timeout).stdout


def set_flags(cond):
    adb("shell", f"cd {F}; rm -f scroll-decay-k.flag scroll-physics-off.flag scroll-quad.flag scroll-carry.flag scroll-quad-exp.flag scroll-carry-factor.flag scroll-cadence-off.flag")
    if cond == "1b":
        adb("shell", f"cd {F}; touch scroll-quad.flag scroll-carry.flag; echo 2.33 > scroll-quad-exp.flag; echo 0.68 > scroll-carry-factor.flag")
    adb("shell", "am force-stop tech.tenlux.ladybird; sleep 1")
    fl = adb("shell", f"ls {F}/scroll-*.flag 2>/dev/null | xargs -n1 basename 2>/dev/null").split()
    return fl


def run_dist(tag):
    subprocess.run(["python3", "scroll_run.py", "--tag", tag, "--scenarios", "single,medium", "--reps", "1"], cwd=D, capture_output=True, timeout=200)
    subprocess.run(["python3", "scroll_run.py", "--tag", tag + "-rep", "--scenarios", "repeat", "--reps", "1", "--wait-settle", "9"], cwd=D, capture_output=True, timeout=200)
    rows = {}
    for suf in ("", "-rep"):
        p = os.path.join(D, f"scroll-{tag}{suf}.jsonl")
        try:
            for l in open(p, encoding="utf-8"):
                o = json.loads(l)
                rows[o["kind"]] = o.get("dist")
        except Exception as e:
            rows["err"] = str(e)
    return rows


def run_cad(tag):
    out = os.path.join(D, f"q4-cad-{tag}.json")
    r = subprocess.run(["python3", os.path.join(R, "perf", "scroll_probe.py"), "--serial", SER, "--browser", "limes", "--url", TENLUX, "--reps", "3", "--out", out],
                       cwd=R, capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=200)
    reps = []
    for l in r.stdout.splitlines():
        m = re.search(r"'frames': (\d+).*?'median_ms': ([0-9.]+).*?'p95_ms': ([0-9.]+).*?'jank15_pct': ([0-9.]+)", l)
        if m and "rep " in l:
            reps.append((int(m.group(1)), float(m.group(2)), float(m.group(3)), float(m.group(4))))
    return reps


print("start", time.strftime("%H:%M:%S"), flush=True)
# 1) distances interleave: 2 rounds x [1b, 1a]
for i in (1, 2):
    for cond in ("1b", "1a"):
        fl = set_flags(cond)
        r = run_dist(f"q40-ab-{cond}-r{i}")
        print(f"[dist r{i} {cond}] flags={fl} -> {r}", flush=True)
# 2) cadence interleave: 5 rounds x [1b, 1a] on tenlux
for i in range(1, 6):
    for cond in ("1b", "1a"):
        set_flags(cond)
        reps = run_cad(f"q40-ab-{cond}-c{i}")
        print(f"[cad c{i} {cond}] reps={reps}", flush=True)
    adb("shell", "am force-stop tech.tenlux.ladybird; sleep 0.6")
print("done", time.strftime("%H:%M:%S"), flush=True)
print("Q4 AB 1B DONE", flush=True)
