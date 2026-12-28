#!/usr/bin/env python3
"""NDK clang syntax/type-check for a modified compositor source using lb-msaa's compile_commands.json (read-only)."""
import json, shlex, subprocess, sys
from pathlib import Path

CC = "/root/lb-msaa/UI/Android/.cxx/RelWithDebInfo/661t4f1l/arm64-v8a/compile_commands.json"
REL = sys.argv[1] if len(sys.argv) > 1 else "Services/Compositor/CompositorState.cpp"
SRC = "/root/lb-hybrid-h1/" + REL
entries = json.loads(Path(CC).read_text())
hit = [e for e in entries if e["file"].endswith(REL)]
print("entries:", len(hit))
if not hit:
    sys.exit(2)
e = hit[0]
cmd = shlex.split(e["command"])
out = []
i = 0
while i < len(cmd):
    a = cmd[i]
    if a == "-o":
        i += 2
        continue
    if a == "-c":
        i += 1
        continue
    if a == e["file"]:
        out.append(SRC)
        i += 1
        continue
    out.append(a)
    i += 1
# Our worktree's own headers must win over the lb-msaa ones the include paths of the warm build point to.
out = [out[0], "-I/root/lb-hybrid-h1/Services", "-I/root/lb-hybrid-h1/UI/Android/src/main/cpp", "-I/root/lb-hybrid-h1", "-fsyntax-only"] + out[1:]
r = subprocess.run(out, cwd=e["directory"], capture_output=True, text=True, timeout=300)
print("rc:", r.returncode)
err = r.stderr[-8000:]
print("STDERR:\n" + err if err else "STDERR: (empty)")
