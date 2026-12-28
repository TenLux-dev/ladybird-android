import re, collections

RECT = r"IntRect \{ x: (-?\d+), y: (-?\d+), width: (\d+), height: (\d+) \}"
DAM = re.compile(r"^E3-DAM: n=(\d+) t_ms=(\d+) off=(-?\d+) vp=IntSize \{ width: (\d+), height: (\d+) \} raster=" + RECT + r" frame=" + RECT + r" full=(\d) rs_full=(\d) anim_none=(\d) overlay_rep=(\d) r2f=(\d) overlay=" + RECT + r" stale=" + RECT + r" layer_only=" + RECT + r" lu_us=(\d+)")


def r(t):
    return tuple(int(x) for x in t)


ds = []
for l in open("moto-e3-tenlux-diag.txt", encoding="utf-8", errors="replace"):
    m = DAM.match(l.strip())
    if not m:
        continue
    g = m.groups()
    ds.append(dict(n=int(g[0]), t=int(g[1]), off=int(g[2]), frame=r(g[9:13]), full=int(g[13]), anim=int(g[15]), stale=r(g[22:26])))

print("n range:", ds[0]["n"], ds[-1]["n"])


def kind(d):
    if d["frame"] == (0, 0, 1080, 2285):
        return "FULL"
    if d["frame"][2] * d["frame"][3] == 0:
        return "empty"
    return "partial %dx%d@%d,%d" % (d["frame"][2], d["frame"][3], d["frame"][0], d["frame"][1])


for lo in range(0, 282, 40):
    blk = [d for d in ds if lo <= d["n"] < lo + 40]
    c = collections.Counter(kind(d) for d in blk)
    print("n %d..%d: %s anim_none=%d fullflag=%d" % (lo, lo + len(blk) - 1, dict(c), sum(d["anim"] for d in blk), sum(d["full"] for d in blk)))

prev = None
sc = collections.Counter()
st = collections.Counter()
for d in ds:
    changed = d["off"] != prev and d["off"] != -9223372036854775808
    (sc if changed else st)[kind(d)] += 1
    prev = d["off"]
print("off-changed frames:", dict(sc), "total", sum(sc.values()))
print("off-same frames:", dict(st), "total", sum(st.values()))
# time of first/last of kinds
for k in ["empty"]:
    ns = [d["n"] for d in ds if kind(d) == k]
    print(k, "n's:", ns[:20], "..." if len(ns) > 20 else "", "count", len(ns))
partn = [d["n"] for d in ds if kind(d).startswith("partial")]
print("partial n's:", partn)
