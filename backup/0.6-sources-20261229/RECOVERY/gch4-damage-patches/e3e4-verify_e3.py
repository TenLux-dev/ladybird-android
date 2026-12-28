import re
from collections import Counter

R = re.compile(r"E3-DAM: n=(\d+) t_ms=(-?\d+) off=(-?\d+) .*? raster=IntRect \{ x: (\d+), y: (\d+), width: (\d+), height: (\d+) \} frame=IntRect \{ x: (\d+), y: (\d+), width: (\d+), height: (\d+) \} full=(\d) rs_full=(\d) anim_none=(\d) overlay_rep=(\d) r2f=(\d) overlay=IntRect \{ x: (\d+), y: (\d+), width: (\d+), height: (\d+) \} stale=IntRect \{ x: (\d+), y: (\d+), width: (\d+), height: (\d+) \} layer_only=IntRect \{ x: (\d+), y: (\d+), width: (\d+), height: (\d+) \}")
RP = re.compile(r"E3-REPAINT: n=(\d+) t_ms=(-?\d+) off=(-?\d+) bitmap=(\d+) store=(\d+)x(\d+) frame_damage=IntRect \{ x: (\d+), y: (\d+), width: (\d+), height: (\d+) \} repaint=IntRect \{ x: (\d+), y: (\d+), width: (\d+), height: (\d+) \} painted=IntRect \{ x: (\d+), y: (\d+), width: (\d+), height: (\d+) \} equal=(\d) ws_all=(\d) changed_nothing=(\d)")


def analyze(fn, name):
    s = open(fn, "rb").read().decode("utf-8", "replace")
    dam = [m for m in (R.search(l) for l in s.splitlines() if "E3-DAM:" in l) if m]
    rep = [m for m in (RP.search(l) for l in s.splitlines() if "E3-REPAINT:" in l) if m]
    print("==", name, ": DAM parsed", len(dam), "REPAINT parsed", len(rep))
    print(" full:", dict(Counter(m.group(12) for m in dam)))
    part = []
    for m in dam:
        if m.group(12) == "0":
            fr = tuple(int(m.group(i)) for i in (8, 9, 10, 11))
            st = tuple(int(m.group(i)) for i in (21, 22, 23, 24))
            lo = tuple(int(m.group(i)) for i in (25, 26, 27, 28))
            ovr = tuple(int(m.group(i)) for i in (17, 18, 19, 20))
            part.append((fr, st, lo, ovr, m.group(15), m.group(14), m.group(16)))
    print(" non-full frames:", len(part), "examples:", part[:8])
    print(" stale dist (top):", Counter(tuple(m.group(i) for i in (21, 22, 23, 24)) for m in dam).most_common(5))
    print(" layer_only nonzero:", sum(1 for m in dam if m.group(27) != "0" or m.group(28) != "0"))
    print(" overlay_rep=1:", sum(1 for m in dam if m.group(15) == "1"), "anim_none=1:", sum(1 for m in dam if m.group(14) == "1"), "rs_full:", dict(Counter(m.group(13) for m in dam)))
    fullrep = sum(1 for m in rep if (int(m.group(17)), int(m.group(18)), int(m.group(19)), int(m.group(20))) == (0, 0, int(m.group(6)), int(m.group(7))))
    print(" REPAINT repaint==store:", fullrep, "/", len(rep), " bitmap ids top:", Counter(m.group(4) for m in rep).most_common(4))
    print(" REPAINT equal=1:", sum(1 for m in rep if m.group(29) == "1"), "ws_all=1:", sum(1 for m in rep if m.group(30) == "1"), "changed_nothing=1:", sum(1 for m in rep if m.group(31) == "1"))
    print(" REPAINT repaint dist (top):", Counter((m.group(17), m.group(18), m.group(19), m.group(20)) for m in rep).most_common(5))


analyze("moto-e3-tenlux-diag.txt", "tenlux")
analyze("moto-e3-dom-diag.txt", "dom")
print("=== E4 ===")
for l in open("moto-e3-tenlux-logcat.txt", "rb").read().decode("utf-8", "replace").splitlines():
    if "E4-BENCH" in l:
        print(l[l.index("E4-BENCH"):][:240])
