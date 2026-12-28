# -*- coding: utf-8 -*-
import os
ROOT = "/root/lb-q2"
p = "Libraries/LibJS/Rust/src/runtime/abstract_operations.rs"
fp = os.path.join(ROOT, p)
s = open(fp, encoding="utf-8", errors="replace").read()

# Extract the `fn call_direct` associated fn out of the impl block to module level (unqualified calls from compare/compare_typed).
start = s.index("    /// Runs the direct comparator's executable")
end = s.index("    /// `CompareTypedArrayElements` with a comparator:")
call_direct_block = s[start:end]
# strip 4-space indent (module-level free fn)
call_direct_mod = "\n".join(line[4:] if line.startswith("    ") else line for line in call_direct_block.splitlines()).rstrip() + "\n\n"
s = s[:start] + s[end:]

# insert the module-level fn right after the DirectComparatorFrame struct definition block end (before `impl SortComparator {`)
anchor = "impl SortComparator {"
idx = s.index(anchor)
s = s[:idx] + call_direct_mod + s[idx:]

# Now inside compare/compare_typed the calls `call_direct(...)` resolve to the free fn. Leave them.

open(fp, "w", encoding="utf-8").write(s)
print("call_direct moved to module level")