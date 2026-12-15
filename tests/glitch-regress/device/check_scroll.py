#!/usr/bin/env python3
"""Checks scroll-capture runs (caprun.sh / capslow.sh tars) for the ad-over-header glitch.

Usage: python check_scroll.py runN.tar [runN.tar ...]

A frame is flagged when the 5-18% band is very bright (>= 0.25) or the top
strip is bright (>= 0.5). On rutube these mark the giant ad / pinned promo
block over the header (clean frames are 0.02..0.17). Note: for the PREMIER
branding block, wait ~25 s before capturing; is_premier.py detects the state.
"""
import pathlib, sys, tarfile, tempfile
import numpy as np
from PIL import Image

def metrics(px):
    g = 0.299 * px[:, :, 0] + 0.587 * px[:, :, 1] + 0.114 * px[:, :, 2]
    band = g[22:338, :]
    strip = g[0:8, :]
    return float((band > 180).mean()), float((strip > 180).mean()), float(band.mean())

def main(tars):
    bad = 0
    for path in tars:
        path = pathlib.Path(path)
        with tempfile.TemporaryDirectory() as tmp:
            with tarfile.open(path) as tf:
                tf.extractall(tmp)
            tmp = pathlib.Path(tmp)
            hot = []
            for p in sorted(tmp.glob("*.top")):
                raw = p.read_bytes()
                px = np.frombuffer(raw[16:16 + 999 * 1080 * 4], dtype=np.uint8).reshape(999, 1080, 4)[:, :, :3].astype(np.float32)
                b, s, m = metrics(px)
                if b >= 0.25 or s >= 0.5:
                    hot.append((p.stem, round(b, 2), round(s, 2), round(m)))
            final = tmp / "final.png"
            fb = fs = 0.0
            if final.exists():
                im = np.array(Image.open(final).convert("RGB")).astype(np.float32)
                fb, fs, _ = metrics(im)
            print(f"{path.name}: GLITCH={hot} final(b={fb:.2f},s={fs:.2f})")
            bad += len(hot)
    print("TOTAL GLITCH FRAMES:", bad)
    return 1 if bad else 0

if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
