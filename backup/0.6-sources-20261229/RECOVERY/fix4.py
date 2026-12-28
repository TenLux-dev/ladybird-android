# -*- coding: utf-8 -*-
import os
ROOT = "/root/lb-q2"
p = "Libraries/LibJS/Rust/src/runtime/abstract_operations.rs"
fp = os.path.join(ROOT, p)
s = open(fp, encoding="utf-8", errors="replace").read()

# remove `function` field from DirectComparator struct
s = s.replace(
'''struct DirectComparator {
    function: Gc<Object>,
    callee: Gc<EcmascriptFunctionObject>,
    executable: Gc<Executable>,
    info: StackFrameInfo,
}''',
'''struct DirectComparator {
    callee: Gc<EcmascriptFunctionObject>,
    executable: Gc<Executable>,
    info: StackFrameInfo,
}''',
)
# remove the field from the struct literal in new()
s = s.replace(
'''                DirectComparator { function, callee, executable, info }''',
'''                DirectComparator { callee, executable, info }''',
)
open(fp, "w", encoding="utf-8").write(s)
print("field removed")