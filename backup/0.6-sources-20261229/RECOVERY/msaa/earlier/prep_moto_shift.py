from PIL import Image
import numpy as np, os
os.chdir("/mnt/e/Workspace/_work/release-032/release-058/dirtydom")
for n in ["moto-c4-shifton.png", "moto-c4-fakeg57.png", "moto-c4-dirtyon.png"]:
    im = Image.open(n).convert("RGB")
    a = np.asarray(im).astype(int)
    print(n, im.size, "mean %.0f" % a.mean())
    im.resize((340, 765)).save("/mnt/e/Workspace/_work/release-032/release-058/" + n.replace(".png", "-s.png"))
