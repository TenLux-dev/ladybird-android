from PIL import Image
import numpy as np, collections

exp = {
    "groove-tenlux-appdark.png": "dark site / dark app",
    "groove-wiki-appdark.png": "light site / dark app",
    "groove-tenlux-applight.png": "dark site / light app",
    "groove-wiki-applight.png": "light site / light app",
}
for n, site in exp.items():
    a = np.asarray(Image.open(n).convert("RGB")).astype(int)
    print("==", n, "(" + site + ")")
    for y in [150, 300, 500, 900, 1500, 2100, 2300]:
        row = a[y, 1040:1080]
        bg = row[0]
        idx = [i for i in range(40) if np.abs(row[i] - bg).max() > 10]
        if idx:
            xs = [i + 1040 for i in idx]
            cols = collections.Counter(tuple(int(v) for v in row[i]) for i in idx)
            print("  y", y, "bg", tuple(int(v) for v in bg), "x", xs[0], "..", xs[-1], "colors:", cols.most_common(5))
        else:
            print("  y", y, "bg", tuple(int(v) for v in bg), "- no sb pixels")
