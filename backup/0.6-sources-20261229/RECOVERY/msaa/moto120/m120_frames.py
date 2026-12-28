#!/usr/bin/env python3
"""Generic 120Hz fast-scroll recording analyzer (works for dark & light pages).
Usage: python3 m120_frames.py <mp4> <prefix>
Outputs: <prefix>-all.png (all 60 frames, 10 cols, 180 wide), <prefix>-sus.png (anomalous frames, 7 cols, 270 wide).
Prints per-frame stats: mean, dark_frac(<60), bright_frac(>200), diff_vs_prev."""
import sys, os, glob, subprocess, shutil
from PIL import Image, ImageDraw
import numpy as np

outdir = "/mnt/e/Workspace/_work/release-032/release-058"
mp4 = sys.argv[1]
prefix = sys.argv[2]
if not os.path.isabs(mp4):
    mp4 = os.path.join(outdir, mp4)
tmp = f"/tmp/{prefix}_fr"
shutil.rmtree(tmp, ignore_errors=True)
os.makedirs(tmp)
subprocess.run(["ffmpeg", "-v", "error", "-i", mp4, "-vf", "fps=6,scale=270:-1", f"{tmp}/f%03d.png"], check=True)
fs = sorted(glob.glob(f"{tmp}/f*.png"))
stats = []
prev = None
for i, f in enumerate(fs):
    a = np.asarray(Image.open(f).convert("RGB")).astype(np.float32)
    g = a.mean(axis=2)
    d = float(np.abs(g - prev).mean()) if prev is not None else 0.0
    prev = g
    stats.append((i, float(g.mean()), float((g < 60).mean()), float((g > 200).mean()), d))
print("frames", len(fs))
print(" ".join("%02d:%.0f/%.2f/%.0f" % (i, m, dk, d) for i, m, dk, _br, d in stats))
means = np.array([m for _, m, _, _, _ in stats])
diffs = np.array([d for *_, d in stats])
med = float(np.median(means))
sus = []
for i, m, dk, br, d in stats:
    # anomaly heuristics: strong mean deviation from running median OR big frame-to-frame jump
    if abs(m - med) > 14 or d > max(8.0, float(np.median(diffs)) * 3.0):
        sus.append(i)
print(f"mean_med={med:.1f} diff_med={float(np.median(diffs)):.1f} suspicious={sus}")
# full montage (180 wide, 10 cols)
imgs = [Image.open(f).convert("RGB").resize((180, int(180 * Image.open(f).height / Image.open(f).width))) for f in fs]
w, h = imgs[0].size
cols = 10
rows = (len(imgs) + cols - 1) // cols
allm = Image.new("RGB", (cols * w, rows * h), (30, 30, 30))
dr = ImageDraw.Draw(allm)
for k, im in enumerate(imgs):
    x, y = (k % cols) * w, (k // cols) * h
    allm.paste(im, (x, y)); dr.text((x + 3, y + 3), str(k), fill=(255, 60, 60))
allm.save(os.path.join(outdir, f"{prefix}-all.png"))
print("all:", f"{prefix}-all.png", allm.size)
if sus:
    sel = sorted(set(k for s in sus for k in range(max(0, s - 1), min(len(fs), s + 2))))[:24]
    ims = [Image.open(fs[i]).convert("RGB") for i in sel]
    w, h = ims[0].size
    sql = min(7, len(ims)); sr = (len(ims) + sql - 1) // sql
    sh = Image.new("RGB", (sql * w, sr * h), (30, 30, 30)); d = ImageDraw.Draw(sh)
    for k, (i, im) in enumerate(zip(sel, ims)):
        x, y = (k % sql) * w, (k // sql) * h
        sh.paste(im, (x, y)); d.text((x + 4, y + 4), str(i), fill=(255, 0, 0))
    sh.save(os.path.join(outdir, f"{prefix}-sus.png"))
    print("sus:", f"{prefix}-sus.png", sh.size)
