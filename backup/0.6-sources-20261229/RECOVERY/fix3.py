# -*- coding: utf-8 -*-
import os
ROOT = "/root/lb-q2"
p = "Libraries/LibJS/Rust/src/runtime/abstract_operations.rs"
fp = os.path.join(ROOT, p)
s = open(fp, encoding="utf-8", errors="replace").read()

# remove duplicate `let vm` in compare (first occurrence)
s = s.replace(
'''    pub(crate) fn compare(&self, x: Value, y: Value) -> ThrowCompletionOr<f64> {
        // SAFETY: the comparator is used inside the sort that created it, while the VM is alive.
        let vm = unsafe { &*self.vm };
        // 1. If x and y are both undefined, return +0.''',
'''    pub(crate) fn compare(&self, x: Value, y: Value) -> ThrowCompletionOr<f64> {
        // 1. If x and y are both undefined, return +0.''',
)
# fix else arm of call_direct: return the Result directly (no trailing ?)
s = s.replace(
'''    } else {
        call_function_object(vm, comparefn, Value::UNDEFINED, &[x, y])?
    }
}''',
'''    } else {
        call_function_object(vm, comparefn, Value::UNDEFINED, &[x, y])
    }
}''',
)

open(fp, "w", encoding="utf-8").write(s)
print("fix3 applied")