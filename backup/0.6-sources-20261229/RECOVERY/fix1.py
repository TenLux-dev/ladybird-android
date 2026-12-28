# -*- coding: utf-8 -*-
import os, sys
ROOT = "/root/lb-q2"
p = "Libraries/LibJS/Rust/src/runtime/abstract_operations.rs"
fp = os.path.join(ROOT, p)
s = open(fp, encoding="utf-8", errors="replace").read()

# 1) add direct_frame field to struct definition
old_struct = """pub(crate) struct SortComparator {
    vm: *const Vm,
    comparefn: Gc<FunctionObject>,
    direct: Option<DirectComparator>,
}"""
new_struct = """pub(crate) struct SortComparator {
    vm: *const Vm,
    comparefn: Gc<FunctionObject>,
    direct: Option<DirectComparator>,
    direct_frame: Option<DirectComparatorFrame>,
}"""
assert s.count(old_struct) == 1, s.count(old_struct)
s = s.replace(old_struct, new_struct)

# 2) fix ExecutionContext import path
old_imp = "use crate::interpreter::execution_context::ExecutionContext;"
new_imp = "use crate::layout::execution_context::ExecutionContext;"
assert s.count(old_imp) == 1, s.count(old_imp)
s = s.replace(old_imp, new_imp)

open(fp, "w", encoding="utf-8").write(s)
print("fixes applied")