# -*- coding: utf-8 -*-
import os, sys
ROOT = "/root/lb-q2"

class Patcher:
    def __init__(self, path):
        self.path = os.path.join(ROOT, path)
        self.text = open(self.path, encoding="utf-8", errors="replace").read()

    def rep(self, old, new, label, count=1):
        n = self.text.count(old)
        if n != count:
            sys.stdout.write(f"FAIL {label} ({self.path}): expected {count} occurrence(s), got {n}\nOLD:\n{old[:300]}\n")
            sys.exit(1)
        self.text = self.text.replace(old, new, count)

    def write(self):
        open(self.path, "w", encoding="utf-8").write(self.text)
        print("patched", self.path)

# ---------------- PART A: abstract_operations.rs ----------------
A = Patcher("Libraries/LibJS/Rust/src/runtime/abstract_operations.rs")

A.rep(
'''struct DirectComparator {
    function: Gc<Object>,
    callee: Gc<EcmascriptFunctionObject>,
    executable: Gc<Executable>,
    info: StackFrameInfo,
}

impl SortComparator {
    /// `vm` must outlive the comparator; sort holds both for the duration of the sort.
    pub(crate) fn new(vm: &Vm, comparefn: Gc<FunctionObject>) -> Self {
        let function = function_object_as_object(comparefn);
        let direct = function
            .downcast::<EcmascriptFunctionObject>()
            .filter(|callee| callee.can_inline_call() && !callee.function_environment_needed() && !callee.uses_this())
            .map(|callee| {
                let executable = callee.inline_call_executable();
                let info = callee.frame_info_for_executable(&executable, 2);
                DirectComparator { function, callee, executable, info }
            });
        Self { vm: core::ptr::from_ref(vm), comparefn, direct }
    }''',
'''struct DirectComparator {
    function: Gc<Object>,
    callee: Gc<EcmascriptFunctionObject>,
    executable: Gc<Executable>,
    info: StackFrameInfo,
}

/// The callee frame a direct comparator keeps for the whole sort, instead of allocating and freeing one per call.
struct DirectComparatorFrame {
    context: NonNull<ExecutionContext>,
    stack_mark: *mut u8,
}

impl SortComparator {
    /// `vm` must outlive the comparator; sort holds both for the duration of the sort.
    pub(crate) fn new(vm: &Vm, comparefn: Gc<FunctionObject>) -> Self {
        let function = function_object_as_object(comparefn);
        let direct = function
            .downcast::<EcmascriptFunctionObject>()
            .filter(|callee| callee.can_inline_call() && !callee.function_environment_needed() && !callee.uses_this())
            .map(|callee| {
                let executable = callee.inline_call_executable();
                let info = callee.frame_info_for_executable(&executable, 2);
                DirectComparator { function, callee, executable, info }
            });
        let direct_frame = direct.as_ref().and_then(|direct| {
            let stack = vm.interpreter_stack();
            let stack_mark = stack.top.get();
            let Some(context) = stack.allocate(direct.info.registers_and_locals_count, direct.info.constant_count, direct.info.argument_count) else {
                return None;
            };
            // SAFETY: the frame was just allocated and stays allocated until the comparator is dropped at the end of the
            // sort; the VM outlives the comparator.
            let context_ref = unsafe { context.as_ref() };
            context_ref.function.set(Some(direct.callee.as_function_object_gc()));
            context_ref.new_target.set(Value::UNDEFINED);
            if !direct.callee.function_environment_needed() {
                context_ref.lexical_environment.set(direct.callee.environment());
            }
            context_ref.passed_argument_count.set(0);
            Some(DirectComparatorFrame { context, stack_mark })
        });
        Self { vm: core::ptr::from_ref(vm), comparefn, direct, direct_frame }
    }''',
    "A1 new frame prep",
)

A.rep(
'''        let value = match &self.direct {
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
        let value_number = value.to_number(vm)?;
        if value_number.is_nan() {
            return Ok(0.0);
        }
        Ok(value_number.as_f64())
    }''',
'''        let vm = unsafe { &*self.vm };
        let value = if let Some(direct) = &self.direct {
            call_direct(self.comparefn, direct, &self.direct_frame, vm, x, y)?
        } else {
            call_function_object(vm, self.comparefn, Value::UNDEFINED, &[x, y])?
        };
        let value_number = value.to_number(vm)?;
        if value_number.is_nan() {
            return Ok(0.0);
        }
        Ok(value_number.as_f64())
    }

    /// Runs the direct comparator's executable in the callee frame the sort prepared once: the per-call cost left is
    /// two argument writes, the running-context push, the (JIT or interpreter) entry and the pop. `comparefn` and the
    /// three frame fields are disjoint parts of the `SortComparator`; they are passed explicitly so no whole-`self`
    /// borrow competes with the direct lookup.
    #[inline]
    fn call_direct(
        comparefn: Gc<FunctionObject>,
        direct: &DirectComparator,
        direct_frame: &Option<DirectComparatorFrame>,
        vm: &Vm,
        x: Value,
        y: Value,
    ) -> ThrowCompletionOr<Value> {
        if let Some(frame) = direct_frame {
            // SAFETY: the frame was allocated in `new` and stays allocated until `Drop`; the VM outlives the sort.
            let context = unsafe { frame.context.as_ref() };
            let (passed, missing) = context.arguments().split_at(2);
            for (slot, argument) in passed.iter().zip([x, y]) {
                slot.set(argument);
            }
            for slot in missing {
                slot.set(Value::UNDEFINED);
            }
            context.passed_argument_count.set(2);
            // The function, realm and environment of the context are constant for the whole sort and were set once in `new`.
            vm.push_execution_context_in_realm(NonNull::from(context), Some(direct.callee.shape().realm()));
            let result = vm.run_executable(NonNull::from(context), direct.executable, 0);
            vm.pop_execution_context();
            result.map_err(Throw::new)
        } else {
            call_function_object(vm, comparefn, Value::UNDEFINED, &[x, y])?
        }
    }

    /// `CompareTypedArrayElements` with a comparator: the operands are already Numbers or BigInts, so the `undefined`
    /// checks of `compare` are unreachable, and a direct comparator keeps using its pre-allocated frame.
    #[inline]
    pub(crate) fn compare_typed(&self, x: Value, y: Value) -> ThrowCompletionOr<f64> {
        debug_assert!((x.is_number() && y.is_number()) || (x.is_bigint() && y.is_bigint()));
        let vm = unsafe { &*self.vm };
        let value = if let Some(direct) = &self.direct {
            call_direct(self.comparefn, direct, &self.direct_frame, vm, x, y)?
        } else {
            call_function_object(vm, self.comparefn, Value::UNDEFINED, &[x, y])?
        };
        let value_number = value.to_number(vm)?;
        if value_number.is_nan() {
            return Ok(0.0);
        }
        Ok(value_number.as_f64())
    }''',
    "A2 compare + call_direct + compare_typed",
)

A.rep(
'''// 7.3.15 Construct ( F [ , argumentsList [ , newTarget ] ] ), https://tc39.es/ecma262/#sec-construct''',
'''impl Drop for SortComparator {
    fn drop(&mut self) {
        if let Some(frame) = self.direct_frame.take() {
            // SAFETY: the comparator is created and dropped inside a sort while the VM is alive, and the mark was
            // taken from the VM's interpreter stack right before the frame was allocated in `new`.
            unsafe { &*self.vm }.interpreter_stack().deallocate(frame.stack_mark);
        }
    }
}

// 7.3.15 Construct ( F [ , argumentsList [ , newTarget ] ] ), https://tc39.es/ecma262/#sec-construct''',
    "A3 Drop impl",
)

A.rep(
'''use crate::interpreter::run::should_dump_bytecode;''',
'''use crate::interpreter::execution_context::ExecutionContext;
use crate::interpreter::run::should_dump_bytecode;''',
    "A4 ExecutionContext import",
)

if "use crate::runtime::realm::Realm;" not in A.text:
    A.rep(
        '''use crate::runtime::promise_capability::{new_promise_capability, try_or_reject};''',
        '''use crate::runtime::promise_capability::{new_promise_capability, try_or_reject};
use crate::runtime::realm::Realm;''',
        "A5 Realm import",
    )
A.write()

# ---------------- PART B: array_prototype.rs signatures ----------------
B = Patcher("Libraries/LibJS/Rust/src/runtime/array_prototype.rs")

B.rep(
'''    pub fn array_merge_sort<'vm>(
        vm: &'vm Vm,
        compare_func: &dyn Fn(Value, Value) -> ThrowCompletionOr<f64>,
        arr_to_sort: &MarkedVec<'vm, Value>,
    ) -> ThrowCompletionOr<()> {''',
'''    pub fn array_merge_sort<'vm, F: Fn(Value, Value) -> ThrowCompletionOr<f64>>(
        vm: &'vm Vm,
        compare_func: F,
        arr_to_sort: &MarkedVec<'vm, Value>,
    ) -> ThrowCompletionOr<()> {''',
    "B1 array_merge_sort generic",
)

B.rep(
'''    fn binary_insertion_sort_range(
        arr: &MarkedVec<'_, Value>,
        start: usize,
        sorted_end: usize,
        end: usize,
        compare: &dyn Fn(Value, Value) -> ThrowCompletionOr<f64>,
    ) -> ThrowCompletionOr<()> {''',
'''    fn binary_insertion_sort_range<F: Fn(Value, Value) -> ThrowCompletionOr<f64>>(
        arr: &MarkedVec<'_, Value>,
        start: usize,
        sorted_end: usize,
        end: usize,
        compare: &F,
    ) -> ThrowCompletionOr<()> {''',
    "B2 binary_insertion_sort_range generic",
)

B.rep(
'''    fn merge_runs(
        source: &MarkedVec<'_, Value>,
        destination: &MarkedVec<'_, Value>,
        start: usize,
        middle: usize,
        end: usize,
        compare: &dyn Fn(Value, Value) -> ThrowCompletionOr<f64>,
    ) -> ThrowCompletionOr<()> {''',
'''    fn merge_runs<F: Fn(Value, Value) -> ThrowCompletionOr<f64>>(
        source: &MarkedVec<'_, Value>,
        destination: &MarkedVec<'_, Value>,
        start: usize,
        middle: usize,
        end: usize,
        compare: &F,
    ) -> ThrowCompletionOr<()> {''',
    "B3 merge_runs generic",
)

B.rep(
'''    array_merge_sort(vm, compare_func, &arr_to_sort)?;''',
'''    array_merge_sort(vm, compare_func, &arr_to_sort)?;''',
    "B4 noop (guard)",
    count=0,
)
# helper call sites: pass by reference now that compare_func: F
B.rep(
'''            binary_insertion_sort_range(arr_to_sort, start, end, extended_end, compare_func)?;''',
'''            binary_insertion_sort_range(arr_to_sort, start, end, extended_end, &compare_func)?;''',
    "B5 binary call by ref",
)
B.rep(
'''            merge_runs(source, destination, run_start, middle, end, compare_func)?;''',
'''            merge_runs(source, destination, run_start, middle, end, &compare_func)?;''',
    "B6 merge_runs call by ref",
)

B.write()

# ---------------- PART C: array.rs signature + typed-array wiring ----------------
C = Patcher("Libraries/LibJS/Rust/src/runtime/array.rs")

C.rep(
'''pub fn sort_indexed_properties<'vm>(
    vm: &'vm Vm,
    object: &Object,
    length: u64,
    sort_compare: &dyn Fn(Value, Value) -> ThrowCompletionOr<f64>,
    holes: Holes,
) -> ThrowCompletionOr<MarkedVec<'vm, Value>> {''',
'''pub fn sort_indexed_properties<'vm, F: Fn(Value, Value) -> ThrowCompletionOr<f64>>(
    vm: &'vm Vm,
    object: &Object,
    length: u64,
    sort_compare: F,
    holes: Holes,
) -> ThrowCompletionOr<MarkedVec<'vm, Value>> {''',
    "C1 sort_indexed_properties generic",
)
C.write()

D = Patcher("Libraries/LibJS/Rust/src/runtime/typed_array_prototype.rs")

D.rep(
'''    use crate::runtime::abstract_operations::{call_function_object, checked_js_string_length_sum, species_constructor};''',
'''    use crate::runtime::abstract_operations::{call_function_object, checked_js_string_length_sum, species_constructor, SortComparator};''',
    "D1 import SortComparator",
)

D.rep(
'''    } else {
        // NB: This is the SortCompare that sort and toSorted make.
        let sort_compare = |x: Value, y: Value| -> ThrowCompletionOr<f64> {
            // a. Return ? CompareTypedArrayElements(x, y, comparefn).
            compare_typed_array_elements(vm, x, y, comparefn)
        };
        array_merge_sort(vm, &sort_compare, &items)?;
    }''',
'''    } else if let Some(comparefn) = comparefn {
        // OPTIMIZATION: the typed array items are already Numbers or BigInts, and a plain JS comparator reuses the
        // pre-allocated direct frame for the whole sort (the undefined branches of CompareArrayElements are unreachable).
        let comparator = SortComparator::new(vm, comparefn);
        array_merge_sort(vm, |x, y| comparator.compare_typed(x, y), &items)?;
    } else {
        array_merge_sort(vm, |x, y| compare_typed_array_elements(vm, x, y, None), &items)?;
    }''',
    "D2 typed array comparator fast path",
)
D.write()

print("ALL PATCHES APPLIED")