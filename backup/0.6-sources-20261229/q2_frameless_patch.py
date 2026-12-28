#!/usr/bin/env python3
"""Q2 S1 prototype (task-249): frameless-lite comparator call for SortComparator (flag `q2-frameless.flag`, default OFF).
Persistent per-sort frame: allocated + function/env set ONCE per sort; per call only: reset the fresh-frame fields,
fill the 2 arguments, push the execution context, run_executable (JIT entry as before), pop.
Removes the per-call with_callee_context allocate/initialize_at + prepare_for_ordinary_call field work + deallocate.
Fallbacks intact: no flag / not a direct plain comparator / stack exhausted -> old path; Err (throw) propagates as before."""
from pathlib import Path

S = Path("/root/lb-sb/Libraries/LibJS/Rust/src/runtime/abstract_operations.rs")
s = S.read_text()


def rep(old, new, count=1):
    global s
    c = s.count(old)
    assert c == count, (c, old[:100])
    s = s.replace(old, new, count)


# A) import ExecutionContext
rep("use crate::layout::execution_context::ScriptOrModule;\n",
    "use crate::layout::execution_context::{ExecutionContext, ScriptOrModule};\n")

# B) SortComparator: add frameless field
rep("""pub(crate) struct SortComparator {
    vm: *const Vm,
    comparefn: Gc<FunctionObject>,
    direct: Option<DirectComparator>,
}
""",
    """pub(crate) struct SortComparator {
    vm: *const Vm,
    comparefn: Gc<FunctionObject>,
    direct: Option<DirectComparator>,
    /// Q2 S1 prototype (flag `q2-frameless.flag`, default OFF): a frame allocated and set up once for the sort,
    /// reset and reused per comparator call (see `FramelessComparator`). None -> the per-call allocate path above.
    frameless: Option<FramelessComparator>,
}
""")

# C) new(): create the persistent frame when the flag is on and the comparator is a direct plain function
rep("""                DirectComparator { function, callee, executable, info }
            });
        Self { vm: core::ptr::from_ref(vm), comparefn, direct }
    }
""",
    """                DirectComparator { function, callee, executable, info }
            });
        let frameless = if q2_frameless_enabled() {
            direct.as_ref().and_then(|direct| FramelessComparator::new(vm, &direct.callee, &direct.executable, direct.info))
        } else {
            None
        };
        Self { vm: core::ptr::from_ref(vm), comparefn, direct, frameless }
    }
""")

# D) compare(): use the persistent frame when available
rep("""        let value = match &self.direct {
            Some(direct) => {
                let arguments = [x, y];
                with_callee_context(vm, &direct.function, &arguments, direct.info, |context| {
                    direct.callee.prepare_for_ordinary_call(vm, context, None);
                    let result = vm.run_executable(NonNull::from(context), direct.executable, 0);
                    vm.pop_execution_context();
                    result.map_err(Throw::new)
                })?
            }
            None => call_function_object(vm, self.comparefn, Value::UNDEFINED, &[x, y])?,
        };
""",
    """        let value = match &self.direct {
            Some(direct) => {
                if let Some(frameless) = &self.frameless {
                    frameless.run(vm, x, y)?
                } else {
                    let arguments = [x, y];
                    with_callee_context(vm, &direct.function, &arguments, direct.info, |context| {
                        direct.callee.prepare_for_ordinary_call(vm, context, None);
                        let result = vm.run_executable(NonNull::from(context), direct.executable, 0);
                        vm.pop_execution_context();
                        result.map_err(Throw::new)
                    })?
                }
            }
            None => call_function_object(vm, self.comparefn, Value::UNDEFINED, &[x, y])?,
        };
""")

# E) flag + FramelessComparator + Drop, inserted before the Construct section
rep("// 7.3.15 Construct ( F [ , argumentsList [ , newTarget ] ] ), https://tc39.es/ecma262/#sec-construct\n",
    """/// Q2 S1 prototype flag `q2-frameless.flag` (default OFF): reuse one frame for all comparator calls of a sort.
/// Read once per process.
fn q2_frameless_enabled() -> bool {
    static ENABLED: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *ENABLED.get_or_init(|| {
        let paths = [
            "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q2-frameless.flag",
            "/sdcard/Download/q2-frameless.flag",
        ];
        paths.iter().any(|path| std::fs::exists(path).unwrap_or(false))
    })
}

/// Q2 S1 prototype: the frame of the direct comparator, allocated once per sort and reused for every call.
///
/// A fresh frame is otherwise allocated (and initialized) per call by `with_callee_context`, set up by
/// `prepare_for_ordinary_call`, entered via `run_executable` and freed when the call returns. Here the parts that are
/// the same for every call of one sort (the slot layout, the function, its closure environment) are done once, and a
/// call only restores the fields a fresh frame has, fills the two arguments, pushes the execution context and runs
/// the executable — the same `run_executable` as before, so JIT entry, interpreter fallback, exceptions and discarded
/// code all keep their existing contract. The frame is freed by `SortComparator`'s `Drop`.
struct FramelessComparator {
    stack_mark: *mut u8,
    context: NonNull<ExecutionContext>,
    executable: Gc<Executable>,
    lexical_environment: Option<Gc<Environment>>,
}

impl FramelessComparator {
    fn new(
        vm: &Vm,
        callee: &Gc<EcmascriptFunctionObject>,
        executable: &Gc<Executable>,
        info: StackFrameInfo,
    ) -> Option<Self> {
        let stack = vm.interpreter_stack();
        let stack_mark = stack.top.get();
        let context = stack.allocate(info.registers_and_locals_count, info.constant_count, info.argument_count)?;
        // SAFETY: the frame was just allocated and is not freed until this value is dropped.
        let context_ref = unsafe { context.as_ref() };
        context_ref.function.set(Some(callee.as_function_object_gc()));
        let lexical_environment = callee.environment();
        context_ref.lexical_environment.set(lexical_environment);
        Some(Self { stack_mark, context, executable: *executable, lexical_environment })
    }

    #[inline]
    fn run(&self, vm: &Vm, x: Value, y: Value) -> ThrowCompletionOr<Value> {
        // SAFETY: the frame lives in the interpreter stack until the sort's comparator is dropped.
        let context_ref = unsafe { self.context.as_ref() };
        // Restore what a fresh frame has (see ExecutionContext::initialize_at) that a previous call may have changed.
        // The JIT code's lazy frame initialization re-initializes the registers/locals because frame_initialized is
        // false here, as it is on a fresh frame.
        context_ref.frame_initialized.set(false);
        context_ref.program_counter.set(0);
        context_ref.new_target.set(Value::UNDEFINED);
        context_ref.this_value.set(Value::EMPTY);
        context_ref.lexical_environment.set(self.lexical_environment);
        context_ref.variable_environment_in_frame.set(None);
        context_ref.private_environment_in_frame.set(None);
        context_ref.returns_to_native_caller.set(false);
        context_ref.runs_jit_code.set(false);
        context_ref.yield_continuation.set(ExecutionContext::NO_YIELD_CONTINUATION);
        context_ref.yield_is_await.set(false);
        context_ref.yield_value_is_iterator_result.set(false);
        for slot in context_ref.slots().iter().take(libjs_abi::register::RESERVED_REGISTER_COUNT as usize) {
            slot.set(Value::EMPTY);
        }
        let arguments = context_ref.arguments();
        arguments[0].set(x);
        arguments[1].set(y);
        for slot in &arguments[2..] {
            slot.set(Value::UNDEFINED);
        }
        context_ref.passed_argument_count.set(2);
        vm.push_execution_context_in_realm(self.context, context_ref.realm());
        let result = vm.run_executable(self.context, self.executable, 0);
        vm.pop_execution_context();
        result.map_err(Throw::new)
    }
}

impl Drop for SortComparator {
    fn drop(&mut self) {
        if let Some(frameless) = &self.frameless {
            // SAFETY: the comparator is used inside the sort that created it, while the VM is alive.
            let vm = unsafe { &*self.vm };
            vm.interpreter_stack().deallocate(frameless.stack_mark);
        }
    }
}

// 7.3.15 Construct ( F [ , newTarget ] ), https://tc39.es/ecma262/#sec-construct
""")

assert s.count("FramelessComparator") >= 5, s.count("FramelessComparator")
S.write_text(s)
print("Q2 frameless patch applied; FramelessComparator mentions:", s.count("FramelessComparator"))
