from PIL import Image, ImageDraw, ImageFont
import os, shutil

os.chdir(os.path.dirname(os.path.abspath(__file__)))
files = {
    ("tenlux", "dark"): "groove2-tenlux-appdark.png",
    ("tenlux", "light"): "groove2-tenlux-applight.png",
    ("wiki", "dark"): "groove2-wiki-appdark.png",
    ("wiki", "light"): "groove2-wiki-applight.png",
}
for (site, theme), fn in files.items():
    shutil.copyfile(fn, f"SCROLLBAR-1B-GROOVE-{site}-app{theme}.png")
    Image.open(fn).convert("RGB").crop((1035, 100, 1080, 560)).resize((225, 2300), Image.NEAREST).save(f"SCROLLBAR-1B-GROOVE-{site}-zoom.png")

CROP = (1035, 100, 1080, 560)  # 45 x 460
SC = 2.2
pw, ph = int(45 * SC), int(460 * SC)
W = 760
LEFT = 30
COLX = [285, 285 + pw + 85]
ROWY = [150, 150 + ph + 100]
H = ROWY[1] + ph + 84
col = Image.new("RGB", (W, H), (26, 28, 33))
d = ImageDraw.Draw(col)
try:
    f_title = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 19)
    f_head = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 15)
    f = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 12)
except Exception:
    f_title = f_head = f = ImageFont.load_default()

d.text((LEFT, 14), "Limes 0.5.8 · Classic scrollbar «C · Минимал» (groove)", font=f_title, fill=(240, 242, 246))
d.text((LEFT, 42), "12 px pill thumb · 2 px groove + 1 px soft highlight (inset 12 top/bottom) · no rail, no chevrons", font=f, fill=(165, 172, 184))
d.text((LEFT, 58), "Palette follows the SITE background, not the app theme. App theme switched by system night mode:", font=f, fill=(165, 172, 184))
d.text((LEFT, 74), "status bar dark (11,11,11) vs light (247,247,248); menu bar dark (19,19,19) vs light (255,255,255).", font=f, fill=(165, 172, 184))

for ci, theme in enumerate(["dark", "light"]):
    x = COLX[ci]
    sw = (11, 11, 11) if theme == "dark" else (247, 247, 248)
    d.rectangle([x, 108, x + 24, 126], fill=sw, outline=(110, 116, 126))
    d.text((x + 32, 107), f"app {theme}", font=f_head, fill=(228, 231, 236))

rows = [
    ("tenlux", "tenlux.tech — dark site", "thumb #7e8995 · groove #46515c · highlight #a6b1bd"),
    ("wiki", "en.wikipedia.org — light site", "thumb #c3ccd4 · groove #8f9aa5 · highlight #e9edf1"),
]
for ri, (site, label, pal) in enumerate(rows):
    y = ROWY[ri]
    d.text((LEFT, y - 48), label, font=f_head, fill=(235, 238, 242))
    d.text((LEFT, y - 27), pal, font=f, fill=(165, 172, 184))
    for ci, theme in enumerate(["dark", "light"]):
        im = Image.open(files[(site, theme)]).convert("RGB").crop(CROP).resize((pw, ph), Image.NEAREST)
        col.paste(im, (COLX[ci], y))
        d.rectangle([COLX[ci] - 1, y - 1, COLX[ci] + pw, y + ph], outline=(72, 78, 88))

d.text((LEFT, H - 58), "Measured: identical scrollbar pixels under both app themes per site. Thumb RGB exact — dark site (126,137,149),", font=f, fill=(155, 162, 174))
d.text((LEFT, H - 42), "light site (195,204,212). Groove/highlight = sub-pixel AA (soft bevel): dark ≈ (62,73,82)/(130,141,153)/(106,117,122);", font=f, fill=(155, 162, 174))
d.text((LEFT, H - 26), "light ≈ (157,167,176)/(199,206,213)/(241,242,244). Moto G60s 1080×2460; app dark vs light = status bar 11 vs 247.", font=f, fill=(155, 162, 174))
col.save("SCROLLBAR-1B-GROOVE-collage.png")
print("collage", col.size)
