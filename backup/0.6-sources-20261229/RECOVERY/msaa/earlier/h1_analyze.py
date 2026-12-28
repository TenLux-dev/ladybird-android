#!/usr/bin/env python3
"""Analyze a Moto native wiki fast-scroll recording for tiled/replay corruption.
Usage: python3 h1_analyze.py <mp4> <prefix>
Outputs release-058/<prefix>-sheet.png with suspicious frames; prints stats + verdict hint."""
import sys, os, glob, subprocess, shutil
from PIL import Image, ImageDraw
import numpy as np

outdir = "/mnt/e/Workspace/_work/release-032/release-058"
mp4 = sys.argv[1]
prefix = sys.argv[2]
if not os.path.isabs(mp4):
    mp4 = os.path.join(outdir, mp4)
tmp = f"/tmp/{prefix}"
shutil.rmtree(tmp, ignore_errors=True)
os.makedirs(tmp)
subprocess.run(["ffmpeg", "-v", "error", "-i", mp4, "-vf", "fps=6,scale=270:-1", f"{tmp}/f%03d.png"], check=True)
fs = sorted(glob.glob(f"{tmp}/f*.png"))
stats = []
for i, f in enumerate(fs):
    a = np.asarray(Image.open(f).convert("RGB")).astype(int)
    g = a.mean(axis=2)
    stats.append((i, float((g < 60).mean()), float(g.mean())))
print("frames", len(fs), " ".join("%02d:%.2f/%.0f" % s for s in stats))
# baseline = median dark_frac of static frames; suspicious = dark_frac > baseline+0.05 while mean in page range
base = float(np.median([d for _, d, _ in stats]))
sus = [i for i, d, m in stats if d > base + 0.05 and m > 90]
print("baseline_dark_frac %.3f  suspicious_frames %s" % (base, sus))
if sus:
    # take window around first suspicious frame (include neighbours)
    lo = max(0, min(sus) - 2)
    hi = min(len(fs), max(sus) + 3)
    sel = list(range(lo, hi))[:28]
    ims = [Image.open(fs[i]).convert("RGB") for i in sel]
    w, h = ims[0].size
    cols = 7
    rows = (len(ims) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * w, rows * h), (30, 30, 30))
    d = ImageDraw.Draw(sheet)
    for k, (i, im) in enumerate(zip(sel, ims)):
        x = (k % cols) * w
        y = (k // cols) * h
        sheet.paste(im, (x, y))
        d.text((x + 4, y + 4), str(i), fill=(255, 0, 0))
    sheet.save(os.path.join(outdir, f"{prefix}-sheet.png"))
    print("sheet:", f"{prefix}-sheet.png", sheet.size)
else:
    print("no dark-frac spike detected (may still be corrupted subtly - view frames 4-16 if needed)")
