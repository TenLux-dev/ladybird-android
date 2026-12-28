import re, sys, os

p = sys.argv[1] if len(sys.argv) > 1 else "/tmp/ui.xml"
s = open(p, encoding="utf-8", errors="replace").read()
nodes = re.findall(r'text="([^"]+)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', s)
print("nodes", len(nodes), "file", p)
for t, x1, y1, x2, y2 in nodes:
    if t.strip():
        print(repr(t[:44]), "center", (int(x1) + int(x2)) // 2, (int(y1) + int(y2)) // 2)
