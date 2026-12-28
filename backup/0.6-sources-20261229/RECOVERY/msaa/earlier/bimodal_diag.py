#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""5b-3 Moto bimodality (8.3 vs 33.3 ms) diagnostics: per-rep latency stats + device/display context.

Reuses scroll_probe.py helpers for SurfaceFlinger --latency parsing.
Classifies rep: good (median <= 10) / slow (median >= 25). Saves jsonl per rep.
"""
import argparse, json, os, re, subprocess, sys, time

sys.stdout.reconfigure(encoding="utf-8", errors="replace")
PERF = "/mnt/e/Workspace/_work/release-032/perf"
sys.path.insert(0, PERF)
import scroll_probe as sp  # noqa: E402

PKG = "tech.tenlux.ladybird"
ACT = "tech.tenlux.ladybird/.LadybirdActivity"
DEFAULT_URL = "http://localhost:8091/scroll-probe.html"


def ctx(serial):
    d = {}
    out = sp.shell(serial, "dumpsys display | grep -E 'mActiveRenderFrameRate|mActiveMode|mRenderFrameRate|activeMode' | head -6")
    d["display"] = [x.strip()[:120] for x in out.splitlines()]
    out2 = sp.shell(serial, "dumpsys SurfaceFlinger | grep -iE 'activeMode|refresh rate|DisplayMode' | head -8")
    d["sf"] = [x.strip()[:140] for x in out2.splitlines()]
    out3 = sp.shell(serial, "dumpsys battery | grep -E 'level:|temperature:|status:|AC powered|USB powered' | tr '\\n' ' '")
    d["battery"] = out3.strip()
    out4 = sp.shell(serial, "dumpsys power | grep -m2 -E 'mWakefulness=|mScreenBrightness' | tr '\\n' ' '")
    d["power"] = out4.strip()
    return d


def one_rep(serial, url, mode, wait_load, wait_settle, y1, y2):
    sp.shell(serial, f"am force-stop {PKG}")
    time.sleep(0.4)
    c0 = ctx(serial)
    q = int(time.time() * 1000)
    sp.shell(serial, f"am start -a android.intent.action.VIEW -d '{url}?r={q}' -n {ACT}")
    time.sleep(wait_load)
    layer = sp.find_layer(serial, PKG, ACT.split("/")[1])
    if not layer:
        return {"error": "layer not found"}
    sp.shell(serial, f"dumpsys SurfaceFlinger --latency-clear '{layer}'")
    time.sleep(0.25)
    t0 = time.time()
    sp.shell(serial, f"input swipe 540 {y1} 540 {y2} 80")
    time.sleep(wait_settle)
    raw = sp.shell(serial, f"dumpsys SurfaceFlinger --latency '{layer}'")
    parsed = sp.parse_latency(raw)
    c1 = ctx(serial)
    res = {"layer": layer, "ctx_before": c0, "ctx_after": c1, "started": round(t0, 1)}
    if not parsed:
        res["error"] = "no latency rows"
        return res
    period, nz = parsed
    st = sp.stats_from(nz, period)
    med = st.get("median_ms")
    res.update({k: st.get(k) for k in ["frames", "period_ms", "duration_ms", "median_ms", "mean_ms", "p90_ms", "p95_ms", "p99_ms", "max_ms",
                                       "jank15", "jank15_pct", "jank20", "jank20_pct", "missed_vsync_est", "fps", "first_ts", "last_ts"]})
    res["dts"] = st.get("dts", [])
    if med is None:
        res["verdict"] = "unknown"
    elif med <= 10:
        res["verdict"] = "good"
    elif med >= 25:
        res["verdict"] = "slow"
    else:
        res["verdict"] = "mid"
    return res


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial", default="ZY22DZVLMC")
    ap.add_argument("--url", default=DEFAULT_URL)
    ap.add_argument("--reps", type=int, default=6)
    ap.add_argument("--wait-load", type=float, default=2.8)
    ap.add_argument("--wait-settle", type=float, default=4.5)
    ap.add_argument("--y1", type=int, default=1900)
    ap.add_argument("--y2", type=int, default=900)
    ap.add_argument("--tag", default="moto")
    ap.add_argument("--out", default="")
    a = ap.parse_args()
    out = a.out or f"/mnt/e/Workspace/_work/release-032/release-058/bimodal-{a.tag}.jsonl"
    rows = []
    for i in range(a.reps):
        r = one_rep(a.serial, a.url, "single", a.wait_load, a.wait_settle, a.y1, a.y2)
        r["seq"] = i + 1
        rows.append(r)
        if r.get("error"):
            print(f"[{a.tag}] rep {i + 1}: ERROR {r.get('error')}")
        else:
            print(f"[{a.tag}] rep {i + 1}: {r.get('verdict'):7s} med={r.get('median_ms')} p95={r.get('p95_ms')} max={r.get('max_ms')} frames={r.get('frames')} dur={r.get('duration_ms')} jank15={r.get('jank15_pct')}% fps={r.get('fps')} | rr={r['ctx_before'].get('display')[:1]} sf={r['ctx_before'].get('sf')[:1]} | {r['ctx_before'].get('battery')}")
        time.sleep(0.6)
    with open(out, "w", encoding="utf-8") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    good = [r for r in rows if r.get("verdict") == "good"]
    slow = [r for r in rows if r.get("verdict") == "slow"]
    print(f"SUMMARY: n={len(rows)} good={len(good)} slow={len(slow)} mid={len(rows) - len(good) - len(slow)} -> saved {out}")


if __name__ == "__main__":
    main()
