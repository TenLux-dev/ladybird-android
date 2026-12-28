#!/usr/bin/env python3
"""Pixel analysis of the classic/minimal scrollbar on Moto/Tecno native screenshots (1080x2460 or 1080x2436).
For each screenshot: find the scrollbar pixels in the right gutter (x 1040..1079, y 100..2300), classify rows:
  thumb rows (>= 6 differing px), line rows (1..5 differing px, i.e. a stroke outside the thumb).
Minimal style must have NO line rows above/below the thumb and a pill whose centre has the dark groove + light highlight.
"""
import sys
import collections
import numpy as np
from PIL import Image


def analyze(path, zoom_out=None):
    im = Image.open(path).convert("RGB")
    a = np.asarray(im).astype(int)
    H, W, _ = a.shape
    rows = {}
    for y in range(100, min(H - 60, 2300)):
        row = a[y, 1040:1080]
        bg = row[0]
        idx = [i for i in range(40) if np.abs(row[i] - bg).max() > 10]
        if idx:
            rows[y] = (row, idx)
    print("==", path, im.size)
    if not rows:
        print("   no scrollbar pixels")
        return
    ys = sorted(rows)
    thumb_rows = [y for y in ys if len(rows[y][1]) >= 6]
    line_rows = [y for y in ys if len(rows[y][1]) < 6]
    print("   scrollbar rows: y %d..%d; thumb rows: %d; line rows: %d" % (ys[0], ys[-1], len(thumb_rows), len(line_rows)))
    if line_rows:
        # group consecutive line rows
        groups = []
        s = p = line_rows[0]
        for y in line_rows[1:]:
            if y == p + 1:
                p = y
            else:
                groups.append((s, p)); s = p = y
        groups.append((s, p))
        print("   LINE rows outside thumb (groups):", groups[:10])
        row, idx = rows[line_rows[len(line_rows) // 2]]
        print("   line sample at y=%d: x=%d..%d colors=%s" % (line_rows[len(line_rows) // 2], idx[0] + 1040, idx[-1] + 1040,
              collections.Counter(tuple(int(v) for v in row[i]) for i in idx).most_common(4)))
    if thumb_rows:
        t0, t1 = min(thumb_rows), max(thumb_rows)
        ymid = (t0 + t1) // 2
        row, idx = rows[ymid]
        print("   THUMB band y %d..%d (len %d); at y=%d: x=%d..%d" % (t0, t1, t1 - t0 + 1, ymid, idx[0] + 1040, idx[-1] + 1040))
        print("   thumb row colors by x (x:rgb):")
        desc = []
        for i in idx:
            desc.append("%d:(%d,%d,%d)" % (i + 1040, row[i][0], row[i][1], row[i][2]))
        print("     " + " ".join(desc))
        # colours at a row 12 px below the thumb top (inside the groove range) and near top (above inset)
        for yy in [t0 + 4, t0 + 15, ymid, t1 - 15, t1 - 4]:
            if yy in rows:
                r, ix = rows[yy]
                print("   y=%d: n=%d x=%d..%d colors=%s" % (yy, len(ix), ix[0] + 1040, ix[-1] + 1040,
                      collections.Counter(tuple(int(v) for v in r[i]) for i in ix).most_common(3)))
        if zoom_out:
            crop = im.crop((1030, max(0, t0 - 40), 1080, min(H, t1 + 40)))
            crop = crop.resize((crop.width * 5, crop.height * 2), Image.NEAREST)
            crop.save(zoom_out)
            print("   zoom ->", zoom_out)


if __name__ == "__main__":
    for n, z in zip(sys.argv[1::2], sys.argv[2::2]):
        analyze(n, z)
