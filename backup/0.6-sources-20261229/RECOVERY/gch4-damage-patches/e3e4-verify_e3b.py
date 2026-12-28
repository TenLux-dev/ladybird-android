import re
from collections import Counter

RECT = r"IntRect \{ x: (-?\d+), y: (-?\d+), width: (\d+), height: (\d+) \}"
DAM_RE = re.compile(r"^E3-DAM: n=(\d+) t_ms=(\d+) off=(-?\d+) vp=IntSize \{ width: (\d+), height: (\d+) \} raster=" + RECT +
                    r" frame=" + RECT + r" full=(\d) rs_full=(\d) anim_none=(\d) overlay_rep=(\d) r2f=(\d) overlay=" + RECT +
                    r" stale=" + RECT + r" layer_only=" + RECT + r" lu_us=(\d+)")
REP_RE = re.compile(r"^E3-REPAINT: n=(\d+) t_ms=(\d+) off=(-?\d+) bitmap=(-?\d+) store=(\d+)x(\d+) frame_damage=" + RECT +
                    r" repaint=" + RECT + r" painted=" + RECT + r" equal=(\d) ws_all=(\d) changed_nothing=(\d)")


def rect(t):
    return (int(t[0]), int(t[1]), int(t[2]), int(t[3]))


def fmt(r):
    return f"{r[2]}x{r[3]}@{r[0]},{r[1]}"


def analyze(name, path):
    dms, reps = [], []
    for line in open(path, encoding="utf-8", errors="replace"):
        line = line.strip()
        m = DAM_RE.match(line)
        if m:
            g = m.groups()
            dms.append(dict(n=int(g[0]), t=int(g[1]), off=int(g[2]), vp=(int(g[3]), int(g[4])), raster=rect(g[5:9]), frame=rect(g[9:13]),
                            full=int(g[13]), rs_full=int(g[14]), anim_none=int(g[15]), overlay_rep=int(g[16]), r2f=int(g[17]),
                            overlay=rect(g[18:22]), stale=rect(g[22:26]), layer_only=rect(g[26:30]), lu=int(g[30])))
            continue
        m = REP_RE.match(line)
        if m:
            g = m.groups()
            reps.append(dict(n=int(g[0]), t=int(g[1]), off=int(g[2]), bitmap=int(g[3]), store=(int(g[4]), int(g[5])),
                             frame=rect(g[6:10]), repaint=rect(g[10:14]), painted=rect(g[14:18]), equal=int(g[18]),
                             ws_all=int(g[19]), changed_nothing=int(g[20])))
    print(f"===== {name}: E3-DAM={len(dms)} E3-REPAINT={len(reps)} =====")
    vp = dms[0]["vp"] if dms else (1080, 2285)
    fc = Counter()
    for d in dms:
        if d["frame"] == (0, 0, d["vp"][0], d["vp"][1]):
            fc["frame=FULL viewport"] += 1
        elif d["frame"][2] * d["frame"][3] == 0:
            fc["frame=empty"] += 1
        else:
            fc[f"frame=partial {fmt(d['frame'])}"] += 1
    print(" frame:", dict(fc))
    print(" flags: full=1:", sum(d["full"] for d in dms), "rs_full=1:", sum(d["rs_full"] for d in dms), "anim_none=1:", sum(d["anim_none"] for d in dms), "overlay_rep=1:", sum(d["overlay_rep"] for d in dms), "r2f=1:", sum(d["r2f"] for d in dms))
    print(" layer_only:", dict(Counter(fmt(d["layer_only"]) for d in dms).most_common(4)))
    print(" stale:", dict(Counter(fmt(d["stale"]) for d in dms).most_common(5)))
    print(" overlay:", dict(Counter(fmt(d["overlay"]) for d in dms).most_common(4)))
    # among frame=FULL: how many partial-stale etc
    fullst = Counter()
    for d in dms:
        if d["frame"] == (0, 0, d["vp"][0], d["vp"][1]):
            fullst[("stale=" + fmt(d["stale"]), "full=" + str(d["full"]))] += 1
    print(" frame-full breakdown (top):", dict(fullst.most_common(6)))
    rc = Counter()
    for r in reps:
        sw, sh = r["store"]
        if r["repaint"] == (0, 0, sw, sh):
            rc["repaint=FULL store"] += 1
        elif r["repaint"] == r["frame"]:
            rc["repaint==frame"] += 1
        else:
            rc["repaint=other"] += 1
    print(" REPAINT repaint vs store/frame:", dict(rc), " store:", dict(Counter(r["store"] for r in reps).most_common(3)))
    print(" REPAINT frame_damage dist:", dict(Counter(fmt(r["frame"]) for r in reps).most_common(5)))
    print(" REPAINT equal=1:", sum(r["equal"] for r in reps), "ws_all=1:", sum(r["ws_all"] for r in reps), "changed_nothing=1:", sum(r["changed_nothing"] for r in reps))


analyze("tenlux", "moto-e3-tenlux-diag.txt")
analyze("dom", "moto-e3-dom-diag.txt")
print("=== E4 ===")
for l in open("moto-e3-tenlux-logcat.txt", "rb").read().decode("utf-8", "replace").splitlines():
    if "E4-BENCH" in l:
        print(l[l.index("E4-BENCH"):][:240])
