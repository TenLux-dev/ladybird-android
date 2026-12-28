from PIL import Image
import numpy as np

D = "/mnt/e/Workspace/_work/release-032/release-058/"
for dev in ["tecno", "moto"]:
    ims = {}
    for k in ["cpu-aa", "cpu-lcd", "gpu"]:
        d = open(D + f"{dev}-hybrid-bench-{k}-512x256.rgba", "rb").read()
        im = Image.frombytes("RGBA", (512, 256), d).convert("RGB")
        im.save(D + f"ehybrid-{dev}-{k}-512.png")
        ims[k] = np.asarray(im).astype(int)
    a = ims["cpu-aa"]; g = ims["gpu"]; l = ims["cpu-lcd"]
    print(dev, "cpu-aa vs gpu: meanabs %.4f max %d | cpu-lcd vs gpu: meanabs %.4f max %d" % (abs(a - g).mean(), abs(a - g).max(), abs(l - g).mean(), abs(l - g).max()))
    comp = Image.new("RGB", (512, 256 * 2 + 8), (40, 40, 40))
    comp.paste(Image.fromarray(ims["cpu-aa"].astype("uint8")), (0, 0))
    comp.paste(Image.fromarray(ims["gpu"].astype("uint8")), (0, 264))
    comp.save(D + f"ehybrid-{dev}-cpu-vs-gpu.png")
    # 256 too
    for k in ["cpu-aa", "gpu"]:
        d = open(D + f"{dev}-hybrid-bench-{k}-256x256.rgba", "rb").read()
        Image.frombytes("RGBA", (256, 256), d).convert("RGB").save(D + f"ehybrid-{dev}-{k}-256.png")
