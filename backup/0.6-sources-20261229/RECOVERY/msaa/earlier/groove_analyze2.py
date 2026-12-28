from PIL import Image
import numpy as np, collections

files = [
    ("groove2-tenlux-appdark.png", "tenlux (dark site) / app dark"),
    ("groove2-tenlux-applight.png", "tenlux (dark site) / app light"),
    ("groove2-wiki-appdark.png", "wiki (light site) / app dark"),
    ("groove2-wiki-applight.png", "wiki (light site) / app light"),
]
palette = {
    "tenlux": {"thumb": (0x7e, 0x89, 0x95), "groove": (0x46, 0x51, 0x5c), "highlight": (0xa6, 0xb1, 0xbd)},
    "wiki": {"thumb": (0xc3, 0xcc, 0xd4), "groove": (0x8f, 0x9a, 0xa5), "highlight": (0xe9, 0xed, 0xf1)},
}

for n, desc in files:
    a = np.asarray(Image.open(n).convert("RGB")).astype(int)
    H, W, _ = a.shape
    print("==", n, "(" + desc + ") size", (W, H))
    print("   app theme: status(540,60)=", tuple(int(x) for x in a[60, 540]), " toolbar(540,2380)=", tuple(int(x) for x in a[2380, 540]), " page(540,1200)=", tuple(int(x) for x in a[1200, 540]))
    # scan rows for scrollbar pixels (x 1040..1080)
    rows = {}
    for y in range(100, 2300):
        row = a[y, 1040:1080]
        bg = row[0]
        idx = [i for i in range(40) if np.abs(row[i] - bg).max() > 10]
        if idx:
            rows[y] = (row, idx)
    if not rows:
        print("   no scrollbar pixels"); continue
    ys = sorted(rows)
    print("   scrollbar rows: y %d..%d" % (ys[0], ys[-1]))
    # thumb rows = rows where >6 pixels differ
    thumb_rows = [y for y in ys if len(rows[y][1]) >= 6]
    if thumb_rows:
        t0, t1 = min(thumb_rows), max(thumb_rows)
        ymid = (t0 + t1) // 2
        row, idx = rows[ymid]
        cols = collections.Counter(tuple(int(v) for v in row[i]) for i in idx)
        print("   thumb band y %d..%d (len %d), at y=%d: x=%d..%d" % (t0, t1, t1 - t0 + 1, ymid, idx[0] + 1040, idx[-1] + 1040), "colors:", cols.most_common(5))
    # groove rows = non-thumb rows in the middle
    g_y = [y for y in ys if (not thumb_rows or y < min(thumb_rows) - 5 or y > max(thumb_rows) + 5)]
    if g_y:
        ymid = g_y[len(g_y) // 2]
        row, idx = rows[ymid]
        cols = [(i + 1040, tuple(int(v) for v in row[i])) for i in idx]
        print("   groove-only row y=%d: " % ymid, cols)
        print("   groove top=%d bottom=%d" % (min(g_y), max(g_y)))
    site = "tenlux" if "tenlux" in n else "wiki"
    print("   expected palette", site, palette[site])
