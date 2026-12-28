#!/usr/bin/env python3
"""M3 rotation A/B analyzer: per-phase (p0 baseline, p1r1, p2r1, p1r2, p2r2) stats from cumulative diag.log snapshots.
Usage: python3 m3_analyze.py <tag> [more tags...]"""
import sys, re, json, os

REL = "/mnt/e/Workspace/_work/release-032/release-058"
PHASES = ["p0", "p1r1", "p2r1", "p1r2", "p2r2"]


def segments(tag):
    prev = []
    out = {}
    for ph in PHASES:
        p = os.path.join(REL, f"m3-{tag}-{ph}.txt")
        if not os.path.exists(p):
            out[ph] = []
            continue
        lines = open(p, encoding="utf-8", errors="ignore").read().splitlines()
        # snapshots are cumulative: new lines = lines[len(prev):] if prefix matches, else fall back to last diff by suffix
        if lines[:len(prev)] == prev:
            new = lines[len(prev):]
        else:
            # snapshot may be truncated/partial: use longest common prefix
            k = 0
            while k < min(len(prev), len(lines)) and prev[k] == lines[k]:
                k += 1
            new = lines[k:]
        out[ph] = new
        prev = lines
    return out


def analyze(tag):
    seg = segments(tag)
    res = {}
    for ph in PHASES:
        lines = seg[ph]
        pf = [(int(m.group(1)), int(m.group(2))) for l in lines if (m := re.search(r"PFRAME: n=30 avg_us=(\d+) last_interval_us=(\d+)", l))]
        pp = []
        for l in lines:
            m = re.search(r"PFRAME-PHASES: n=60 inputs_us=(\d+) prepare_us=(\d+) mid_us=(\d+) handoff_us=(\d+) total_us=(\d+) publish_us=(\d+) pre_submit_us=(\d+) submit_us=(\d+) post_us=(\d+)", l)
            if m:
                pp.append({"mid": int(m.group(3)), "total": int(m.group(5)), "submit": int(m.group(8)), "inputs": int(m.group(1)), "prepare": int(m.group(2)), "handoff": int(m.group(4))})
        vs = []
        for l in lines:
            m = re.search(r"VSYNC-SKIPS: n=120 no_display=(\d+) not_to_client=(\d+) no_pending=(\d+) presents=(\d+) blocked=(\d+) empty=(\d+) block_rendering=(\d+) block_frame_without_store=(\d+) block_no_store=(\d+)", l)
            if m:
                vs.append({"presents": int(m.group(4)), "blocked": int(m.group(5)), "no_pending": int(m.group(3)), "block_rendering": int(m.group(7)), "block_no_store": int(m.group(9)), "block_frame_without_store": int(m.group(8))})
        warm = [l for l in lines if "WARMUP-M3" in l]
        avg = [a for a, _ in pf]
        mid = [x["mid"] for x in pp]
        res[ph] = {
            "pf_n": len(pf), "pf_avg": avg, "pf_last": [b for _, b in pf],
            "pf_max": max(avg) if avg else 0, "pf_mean": round(sum(avg) / len(avg), 0) if avg else 0,
            "pf_heavy_10ms": sum(1 for a in avg if a >= 10000), "pf_heavy_15ms": sum(1 for a in avg if a >= 15000),
            "mid": mid, "mid_max": max(mid) if mid else 0, "mid_mean": round(sum(mid) / len(mid), 0) if mid else 0,
            "pp": pp[:4], "vs": vs, "warm": warm[:4], "warm_n": len(warm),
        }
    return res


def main():
    tags = sys.argv[1:] or ["off1", "off2", "n5a", "n5b"]
    allres = {}
    for tag in tags:
        r = analyze(tag)
        allres[tag] = r
        print(f"\n===== {tag}")
        for ph in PHASES:
            x = r[ph]
            print(f" {ph:4s} PFRAME n={x['pf_n']:2d} avg_us=[{','.join(str(a) for a in x['pf_avg'][:10])}{'…' if len(x['pf_avg'])>10 else ''}] "
                  f"max={x['pf_max']} mean={x['pf_mean']:.0f} heavy10={x['pf_heavy_10ms']} heavy15={x['pf_heavy_15ms']}")
            print(f"      mid_us=[{','.join(str(m) for m in x['mid'][:10])}{'…' if len(x['mid'])>10 else ''}] max={x['mid_max']} mean={x['mid_mean']:.0f} "
                  f"VSYNC presents={[v['presents'] for v in x['vs']]} blocked={[v['blocked'] for v in x['vs']]} warm={x['warm_n']}")
            if x["warm"][:1]:
                print("       warm:", x["warm"][0][:140])
    with open(os.path.join(REL, "m3-analyze.json"), "w", encoding="utf-8") as fh:
        json.dump(allres, fh, ensure_ascii=False, indent=1)
    print("\nsaved m3-analyze.json")


if __name__ == "__main__":
    main()
