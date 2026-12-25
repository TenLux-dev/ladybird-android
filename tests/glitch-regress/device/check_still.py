#!/usr/bin/env python3
"""Checks a still-capture run (capstill.sh tar) for the ad-over-header glitch.

Usage: python check_still.py runN.tar [runN.tar ...]

A frame is flagged when the 5-18% band of the screen is almost all bright
(bright ratio >= 0.5, i.e. the ad covers the band) or when the top strip
(y 100..108, where the sticky header or the glitched ad's title sits) is
bright (>= 0.5). Clean frames of the top-of-page repro have band ~0.01.
"""
import pathlib, sys, tarfile, tempfile
import numpy as np
from PIL import Image

def metrics(px):
    g = 0.299 * px[:, :, 0] + 0.587 * px[:, :, 1] + 0.114 * px[:, :, 2]
    band = g[22:338, :]      # full screen y 122..438
    strip = g[0:8, :]        # full screen y 100..108
    return float((band > 180).mean()), float((strip > 180).mean())

def main(tars):
    bad = 0
    for path in tars:
        path = pathlib.Path(path)
        with tempfile.TemporaryDirectory() as tmp:
            with tarfile.open(path) as tf:
                tf.extractall(tmp)
            tmp = pathlib.Path(tmp)
            hot = []
            frames = sorted(tmp.glob("*.top"))
            for p in frames:
                raw = p.read_bytes()
                px = np.frombuffer(raw[16:16 + 999 * 1080 * 4], dtype=np.uint8).reshape(999, 1080, 4)[:, :, :3].astype(np.float32)
                b, s = metrics(px)
                if b >= 0.5 or s >= 0.5:
                    hot.append((p.stem, round(b, 2), round(s, 2)))
            final = tmp / "final.png"
            fb = fs = 0.0
            if final.exists():
                im = np.array(Image.open(final).convert("RGB")).astype(np.float32)
                fb, fs = metrics(im)
            print(f"{path.name}: frames={len(frames)} GLITCH={hot} final(b={fb:.2f},s={fs:.2f})")
            bad += len(hot)
    print("TOTAL GLITCH FRAMES:", bad)
    return 1 if bad else 0

if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
