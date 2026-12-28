import re, sys
s = open(sys.argv[1] if len(sys.argv) > 1 else "egg_ui.xml", encoding="utf-8", errors="ignore").read()
for m in re.finditer(r"<node[^>]*>", s):
    t = m.group(0)
    cd = re.search(r'content-desc="([^"]*)"', t)
    txt = re.search(r'text="([^"]*)"', t)
    rid = re.search(r'resource-id="([^"]*)"', t)
    b = re.search(r'bounds="([^"]*)"', t)
    if (cd and cd.group(1)) or (txt and txt.group(1)) or (rid and ("url" in rid.group(1).lower() or "start" in rid.group(1).lower() or "search" in rid.group(1).lower())):
        print((rid.group(1) if rid else "")[-30:], "|", (cd.group(1) if cd else "")[:28], "|", (txt.group(1) if txt else "")[:34], "|", b.group(1) if b else "")
