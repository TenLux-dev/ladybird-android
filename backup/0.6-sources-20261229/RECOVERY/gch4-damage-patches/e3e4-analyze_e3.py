#!/usr/bin/env python3
"""Parse E3-DAM / E3-REPAINT lines from the E3 diag logs and summarize what damage actually arrives."""
import re, sys, collections

RECT = r"IntRect \{ x: (-?\d+), y: (-?\d+), width: (\d+), height: (\d+) \}"
DAM_RE = re.compile(r"^E3-DAM: n=(\d+) t_ms=(\d+) off=(-?\d+) vp=IntSize \{ width: (\d+), height: (\d+) \} raster=" + RECT +
                    r" frame=" + RECT + r" full=(\d) rs_full=(\d) anim_none=(\d) overlay_rep=(\d) r2f=(\d) overlay=" + RECT +
                    r" stale=" + RECT + r" layer_only=" + RECT + r" lu_us=(\d+)")
REP_RE = re.compile(r"^E3-REPAINT: n=(\d+) t_ms=(\d+) off=(-?\d+) bitmap=(-?\d+) store=(\d+)x(\d+) frame_damage=" + RECT +
                    r" repaint=" + RECT + r" painted=" + RECT + r" equal=(\d) ws_all=(\d) changed_nothing=(\d)")


def rect(t):
    return (int(t[0]), int(t[1]), int(t[2]), int(t[3]))


def area(r):
    return r[2] * r[3]


def fmt(r):
    return f"{r[2]}x{r[3]}@{r[0]},{r[1]}"


def analyze(name, path, vp=(1080, 2285)):
    dms, reps = [], []
    for line in open(path, encoding="utf-8", errors="replace"):
        line = line.strip()
        m = DAM_RE.match(line)
        if m:
            g = m.groups()
            d = dict(n=int(g[0]), t=int(g[1]), off=int(g[2]), vp=(int(g[3]), int(g[4])), raster=rect(g[5:9]), frame=rect(g[9:13]),
                     full=int(g[13]), rs_full=int(g[14]), anim_none=int(g[15]), overlay_rep=int(g[16]), r2f=int(g[17]),
                     overlay=rect(g[18:22]), stale=rect(g[22:26]), layer_only=rect(g[26:30]), lu=int(g[30]))
            dms.append(d)
            continue
        m = REP_RE.match(line)
        if m:
            g = m.groups()
            r = dict(n=int(g[0]), t=int(g[1]), off=int(g[2]), bitmap=int(g[3]), store=(int(g[4]), int(g[5])),
                     frame=rect(g[6:10]), repaint=rect(g[10:14]), painted=rect(g[14:18]), equal=int(g[18]), ws_all=int(g[19]),
                     changed_nothing=int(g[20]))
            reps.append(r)
    vpa = vp[0] * vp[1]
    print(f"\n===== {name}: E3-DAM={len(dms)} E3-REPAINT={len(reps)} =====")
    if dms:
        print("vp sizes:", collections.Counter(d["vp"] for d in dms))
        print("raster:", collections.Counter(d["raster"] for d in dms))
        # frame rect distribution
        c = collections.Counter()
        for d in dms:
            if d["frame"] == (0, 0, d["vp"][0], d["vp"][1]):
                c["frame=FULL viewport"] += 1
            elif area(d["frame"]) == 0:
                c["frame=empty"] += 1
            else:
                c[f"frame=partial {fmt(d['frame'])} ({100*area(d['frame'])//vpa}% vp)"] += 1
        print("frame rect (E3-DAM):")
        for k, v in c.most_common(12):
            print(f"   {v:4d}  {k}")
        print("flags full=1:", sum(d["full"] for d in dms), " rs_full=1:", sum(d["rs_full"] for d in dms),
              " anim_none=0:", sum(1 for d in dms if not d["anim_none"]), " overlay_rep=1:", sum(d["overlay_rep"] for d in dms),
              " r2f=1:", sum(d["r2f"] for d in dms))
        print("layer_only rects:", collections.Counter(fmt(d["layer_only"]) for d in dms).most_common(6))
        print("stale rects:", collections.Counter(fmt(d["stale"]) for d in dms).most_common(4))
        print("overlay rects:", collections.Counter(fmt(d["overlay"]) for d in dms).most_common(4))
        # classify by off changes (off is um; sentinel INT64_MIN)
        scroll = 0; stat = 0
        prev = None
        for d in dms:
            if d["off"] != prev and d["off"] != -9223372036854775808:
                scroll += 1
            else:
                stat += 1
            prev = d["off"]
        print(f"off-changed frames: {scroll}; off-same/sentinel frames: {stat}")
        # among off-changed: frame full or partial?
        prev = None
        cc = collections.Counter()
        for d in dms:
            changed = d["off"] != prev and d["off"] != -9223372036854775808
            k = "scroll" if changed else "stationary"
            if d["frame"] == (0, 0, d["vp"][0], d["vp"][1]):
                cc[k + "/frame=FULL"] += 1
            elif area(d["frame"]) == 0:
                cc[k + "/frame=empty"] += 1
            else:
                cc[k + "/frame=partial"] += 1
            prev = d["off"]
        print("by motion:", dict(cc))
        # timeline of stationary frames with partial frame rects (DOM/animation candidates)
        print("stationary frames with non-full frame rect (first 20):")
        prev = None; k = 0
        for d in dms:
            changed = d["off"] != prev and d["off"] != -9223372036854775808
            if not changed and d["frame"] != (0, 0, d["vp"][0], d["vp"][1]):
                print(f"   n={d['n']} t={d['t']}ms frame={fmt(d['frame'])} full={d['full']} anim_none={d['anim_none']} layer_only={fmt(d['layer_only'])} stale={fmt(d['stale'])} overlay={fmt(d['overlay'])}")
                k += 1
                if k >= 20:
                    break
            prev = d["off"]
    if reps:
        print("store sizes:", collections.Counter(r["store"] for r in reps))
        print("bitmaps:", collections.Counter(r["bitmap"] for r in reps).most_common(12))
        print("repaint rects (StoreDamage::take):")
        for k, v in collections.Counter(("FULL store" if r["repaint"] == (0, 0, r["store"][0], r["store"][1]) else
                                          ("FULL frame/viewport" if r["repaint"] == r["frame"] else fmt(r["repaint"])))
                                         for r in reps).most_common(10):
            print(f"   {v:4d}  {k}")
        print("painted rects:", collections.Counter(fmt(r["painted"]) for r in reps).most_common(8))
        print("equal(painted==repaint):", sum(r["equal"] for r in reps), " changed_nothing=1:", sum(r["changed_nothing"] for r in reps))
        # repaint vs store size relation: count repaint==full store
        c = collections.Counter()
        for r in reps:
            sw, sh = r["store"]
            if r["repaint"] == (0, 0, sw, sh):
                c["repaint=FULL store"] += 1
            elif r["repaint"] == r["frame"]:
                c["repaint==frame_damage"] += 1
            else:
                c["repaint=other"] += 1
        print("repaint vs store/frame:", dict(c))
        # timeline sample: first 20 & around transitions
        print("repaint timeline (first 16):")
        for r in reps[:16]:
            print(f"   n={r['n']} t={r['t']}ms off={r['off']} bitmap={r['bitmap']} store={r['store']} frame={fmt(r['frame'])} repaint={fmt(r['repaint'])} painted={fmt(r['painted'])} equal={r['equal']} changed_nothing={r['changed_nothing']}")
    return dms, reps


if __name__ == "__main__":
    base = r"E:\Workspace\_work\release-032\release-058\e3e4"
    analyze("TENLUX (scroll)", base + r"\moto-e3-tenlux-diag.txt")
    analyze("DOM/ANIM page", base + r"\moto-e3-dom-diag.txt")
