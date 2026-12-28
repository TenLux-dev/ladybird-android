#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Probe cadence of the app window when swapchain-present-off.flag (CPU/View path, no SurfaceView BLAST)."""
import sys, time
sys.path.insert(0, "/mnt/e/Workspace/_work/release-032/perf")
import scroll_probe as sp

SER = "adb-130243749V004997-v7GoAG._adb-tls-connect._tcp"
out = sp.shell(SER, "dumpsys SurfaceFlinger --list")
cands = [l.strip() for l in out.splitlines() if "LadybirdActivity" in l and "ActivityRecordInputSink" not in l and "SurfaceView" not in l]
print("candidates:", cands[:6])
layer = None
for c in cands:
    if c.startswith("tech.tenlux.ladybird/"):
        layer = c
if not layer and cands:
    layer = cands[-1]
print("layer:", layer)
if not layer:
    sys.exit(1)
for i in range(3):
    sp.shell(SER, f"am force-stop tech.tenlux.ladybird")
    time.sleep(0.4)
    sp.shell(SER, "am start -a android.intent.action.VIEW -d 'https://tenlux.tech/limes/release-0.5.5/' -n tech.tenlux.ladybird/.LadybirdActivity")
    time.sleep(9)
    # re-find layer (id may change)
    out2 = sp.shell(SER, "dumpsys SurfaceFlinger --list")
    cands2 = [l.strip() for l in out2.splitlines() if "LadybirdActivity" in l and "ActivityRecordInputSink" not in l and "SurfaceView" not in l]
    layer2 = next((c for c in cands2 if c.startswith("tech.tenlux.ladybird/")), None)
    if not layer2:
        print("rep", i + 1, "layer gone"); continue
    sp.shell(SER, f"dumpsys SurfaceFlinger --latency-clear '{layer2}'")
    time.sleep(0.25)
    sp.shell(SER, "input swipe 540 1900 540 900 80")
    time.sleep(3.5)
    raw = sp.shell(SER, f"dumpsys SurfaceFlinger --latency '{layer2}'")
    parsed = sp.parse_latency(raw)
    if not parsed:
        print("rep", i + 1, "no rows"); continue
    period, nz = parsed
    st = sp.stats_from(nz, period)
    print("rep", i + 1, {k: st.get(k) for k in ["frames", "period_ms", "duration_ms", "median_ms", "p95_ms", "max_ms", "jank15_pct", "fps"]})
    time.sleep(1)
