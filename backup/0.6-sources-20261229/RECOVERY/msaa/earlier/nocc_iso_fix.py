#!/usr/bin/env python3
from pathlib import Path
p = Path("/root/lb-cand4/Services/Compositor/SkiaPainter.cpp")
s = p.read_text()
old = '''bool nocc_flag(char const* name)
{
    char path[256];
    snprintf(path, sizeof(path), "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/%s", name);
    if (FILE* f = fopen(path, "r")) {
        fclose(f);
        return true;
    }
    return false;
}
'''
new = '''bool nocc_flag(int which)
{
    char const* path = nullptr;
    switch (which) {
    case 0: path = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/nocc-rect.flag"; break;
    case 1: path = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/nocc-rounded.flag"; break;
    case 2: path = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/nocc-glyph.flag"; break;
    case 3: path = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/nocc-raster.flag"; break;
    default: return false;
    }
    if (FILE* f = fopen(path, "r")) {
        fclose(f);
        return true;
    }
    return false;
}
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)
for name, idx in [("nocc-rect.flag", 0), ("nocc-rounded.flag", 1), ("nocc-glyph.flag", 2), ("nocc-raster.flag", 3)]:
    o = 'nocc_flag("%s")' % name
    assert s.count(o) == 1, o
    s = s.replace(o, "nocc_flag(%d)" % idx, 1)
p.write_text(s)
print("nocc_flag simplified without snprintf")
