#!/usr/bin/env python3
"""Detects whether a rutube screenshot shows the PREMIER branding block.

Usage: python is_premier.py shot.png [...]
Prints the count of brand-yellow pixels in the header row (glitched block
over the header) and in the in-flow title row (clean block below the tabs).
A count above ~3000 means the PREMIER branding creative is on screen.
"""
import sys
import numpy as np
from PIL import Image

def ycount(im, y0, y1):
    reg = im[y0:y1, 40:1040]
    return int(((reg[:, :, 0] > 190) & (reg[:, :, 1] > 160) & (reg[:, :, 2] < 110)).sum())

for path in sys.argv[1:]:
    im = np.array(Image.open(path).convert("RGB"), dtype=np.int16)
    a = ycount(im, 120, 215)
    b = ycount(im, 520, 665)
    print(path, "top_yellow=", a, "mid_yellow=", b, "PREMIER=", (a > 3000 or b > 3000))
