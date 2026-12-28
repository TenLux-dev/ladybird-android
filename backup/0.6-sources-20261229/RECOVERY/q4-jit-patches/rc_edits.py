from pathlib import Path
ROOT = Path("/root/lb-b2")
w = ROOT / "UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt"
s = w.read_text(encoding="utf-8")
old = '''            when {
                java.io.File(dir, "ff-fling.flag").exists() -> true
                else -> false
            }
'''
new = '''            when {
                java.io.File(dir, "ff-fling-off.flag").exists() -> false
                else -> true
            }
'''
assert s.count(old) == 1, s.count(old)
w.write_text(s.replace(old, new, 1), encoding="utf-8")
print("WebView.kt: FF fling default ON (ff-fling-off.flag to disable)")

c = ROOT / "Services/Compositor/AndroidHardwareBufferSurface.cpp"
t = c.read_text(encoding="utf-8")
old1 = '''    int permille = 750;
    if (diag_flag_exists("raster-scale-off.flag") || diag_flag_exists("smooth-scroll-off.flag"))
'''
new1 = '''    // 0.5.10 RC: raster scale 1.0 by default (0.75 only via raster-scale.flag override).
    int permille = 0;
    if (diag_flag_exists("raster-scale-off.flag") || diag_flag_exists("smooth-scroll-off.flag"))
'''
assert t.count(old1) == 1, t.count(old1)
t = t.replace(old1, new1, 1)
old2 = '''    if (enabled && !diag_flag_exists("raster-scale-off.flag")) {
        permille = 750;
        int override = parse_raster_flag_permille();
'''
new2 = '''    if (enabled && !diag_flag_exists("raster-scale-off.flag")) {
        // 0.5.10 RC: полное разрешение в движении (1.0); 0.75 — только через raster-scale.flag.
        permille = 0;
        int override = parse_raster_flag_permille();
'''
assert t.count(old2) == 1, t.count(old2)
t = t.replace(old2, new2, 1)
c.write_text(t, encoding="utf-8")
print("AndroidHardwareBufferSurface.cpp: raster scale default 1.0 (override raster-scale.flag)")
