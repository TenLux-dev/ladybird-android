from pathlib import Path
p = Path("/root/lb-b2/UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt")
lines = p.read_text(encoding="utf-8").splitlines(keepends=True)
out = []
state = None  # None | ours | base | theirs
for l in lines:
    s = l.rstrip("\n")
    if s.startswith("<<<<<<< "):
        state = "ours"; continue
    if s.startswith("||||||| "):
        state = "base"; continue
    if s == "=======" and state in ("ours", "base"):
        state = "theirs"; continue
    if s.startswith(">>>>>>> "):
        state = None; continue
    if state in (None, "theirs"):
        out.append(l)
txt = "".join(out)
old = """            when {
                java.io.File(dir, "scroll-physics-off.flag").exists() -> false
                java.io.File(dir, "scroll-physics.flag").exists() -> true
                else -> true
            }
"""
new = """            when {
                java.io.File(dir, "ff-fling.flag").exists() -> true
                else -> false
            }
"""
if txt.count(old) == 1:
    txt = txt.replace(old, new, 1)
    print("scrollPhysicsEnabled: gate -> ff-fling.flag (default OFF)")
else:
    print("WARN: scrollPhysicsEnabled when-block not found (%d)" % txt.count(old))
p.write_text(txt, encoding="utf-8")
print("conflicts resolved (theirs): markers left:", txt.count("<<<<<<<"))
