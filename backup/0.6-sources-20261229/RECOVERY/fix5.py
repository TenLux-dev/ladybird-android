# -*- coding: utf-8 -*-
import os
ROOT = "/root/lb-q2"
p = "Libraries/LibJS/Rust/src/runtime/abstract_operations.rs"
fp = os.path.join(ROOT, p)
s = open(fp, encoding="utf-8", errors="replace").read()

# Per-call frame reset: re-initialize the reused frame to the exact fresh-frame state (program_counter 0,
# frame_initialized false, runs_jit_code false, caller/yield/this/new_target/exception/argument cells and
# preserved registers all as allocate_below left them), then re-establish the constant identity (function,
# lexical environment). Fixes enter_jit_code assert program_counter == 0 (and the interpreter's stale pc)
# when a comparator is called more than once (e.g. compiled comparator keeps pc from the previous run).
old = '''    if let Some(frame) = direct_frame {
        // SAFETY: the frame was allocated in `new` and stays allocated until `Drop`; the VM outlives the sort.
        let context = unsafe { frame.context.as_ref() };
        let (passed, missing) = context.arguments().split_at(2);'''
new = '''    if let Some(frame) = direct_frame {
        // Per call, reset the reused frame to the exact state a fresh `allocate_below` frame has: program_counter 0,
        // frame_initialized/runs_jit_code false, caller/yield/this/new_target/argument cells zeroed and preserved
        // registers cleared (no stale GC slots; fixes `enter_jit_code` asserting program_counter == 0 and the
        // interpreter restarting from the previous run's pc). The function/realm/environment are constant per sort.
        unsafe {
            ExecutionContext::initialize_at(
                frame.context.as_ptr(),
                direct.info.registers_and_locals_count,
                direct.info.registers_and_locals_count + direct.info.constant_count + direct.info.argument_count,
                direct.info.argument_count,
            );
        }
        // SAFETY: the frame was allocated in `new` and stays allocated until `Drop`; the VM outlives the sort.
        let context = unsafe { frame.context.as_ref() };
        context.function.set(Some(direct.callee.as_function_object_gc()));
        if !direct.callee.function_environment_needed() {
            context.lexical_environment.set(direct.callee.environment());
        }
        context.new_target.set(Value::UNDEFINED);
        let (passed, missing) = context.arguments().split_at(2);'''
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new)
open(fp, "w", encoding="utf-8").write(s)
print("reset patch applied")