# -*- coding: utf-8 -*-
import os, sys
ROOT = "/root/lb-q2"

class Patcher:
    def __init__(self, path):
        self.path = os.path.join(ROOT, path)
        self.text = open(self.path, encoding="utf-8", errors="replace").read()

    def rep(self, old, new, label, count=1):
        if old not in self.text:
            if new in self.text:
                print(f"skip (already applied): {label}")
                return
            print(f"FAIL {label} ({self.path}): old text not found:\n{old[:240]!r}")
            sys.exit(1)
        if count == 1 and self.text.count(old) != 1:
            print(f"FAIL {label} ({self.path}): expected 1 occurrence, got {self.text.count(old)}")
            sys.exit(1)
        self.text = self.text.replace(old, new, count)

    def write(self):
        open(self.path, "w", encoding="utf-8").write(self.text)
        print("patched", self.path)

# ---------------- PART B: array_prototype.rs signatures (4-space indents, body 8) ----------------
B = Patcher("Libraries/LibJS/Rust/src/runtime/array_prototype.rs")

B.rep(
'''pub fn array_merge_sort<'vm>(
    vm: &'vm Vm,
    compare_func: &dyn Fn(Value, Value) -> ThrowCompletionOr<f64>,
    arr_to_sort: &MarkedVec<'vm, Value>,
) -> ThrowCompletionOr<()> {''',
'''pub fn array_merge_sort<'vm, F: Fn(Value, Value) -> ThrowCompletionOr<f64>>(
    vm: &'vm Vm,
    compare_func: F,
    arr_to_sort: &MarkedVec<'vm, Value>,
) -> ThrowCompletionOr<()> {''',
    "B1 array_merge_sort generic",
)

B.rep(
'''fn binary_insertion_sort_range(
    arr: &MarkedVec<'_, Value>,
    start: usize,
    sorted_end: usize,
    end: usize,
    compare: &dyn Fn(Value, Value) -> ThrowCompletionOr<f64>,
) -> ThrowCompletionOr<()> {''',
'''fn binary_insertion_sort_range<F: Fn(Value, Value) -> ThrowCompletionOr<f64>>(
    arr: &MarkedVec<'_, Value>,
    start: usize,
    sorted_end: usize,
    end: usize,
    compare: &F,
) -> ThrowCompletionOr<()> {''',
    "B2 binary_insertion_sort_range generic",
)

B.rep(
'''fn merge_runs(
    source: &MarkedVec<'_, Value>,
    destination: &MarkedVec<'_, Value>,
    start: usize,
    middle: usize,
    end: usize,
    compare: &dyn Fn(Value, Value) -> ThrowCompletionOr<f64>,
) -> ThrowCompletionOr<()> {''',
'''fn merge_runs<F: Fn(Value, Value) -> ThrowCompletionOr<f64>>(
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

# ---------------- PART C: array.rs ----------------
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

# ---------------- PART D: typed_array_prototype.rs ----------------
D = Patcher("Libraries/LibJS/Rust/src/runtime/typed_array_prototype.rs")

D.rep(
'''use crate::runtime::abstract_operations::{call_function_object, checked_js_string_length_sum, species_constructor};''',
'''use crate::runtime::abstract_operations::{call_function_object, checked_js_string_length_sum, species_constructor, SortComparator};''',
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
        // OPTIMIZATION: the typed-array items are already Numbers or BigInts, so the `undefined` branches of
        // CompareArrayElements are unreachable, and a plain JS comparator already keeps a pre-allocated direct
        // frame for the whole sort through SortComparator.
        let comparator = SortComparator::new(vm, comparefn);
        array_merge_sort(vm, |x, y| comparator.compare_typed(x, y), &items)?;
    } else {
        array_merge_sort(vm, |x, y| compare_typed_array_elements(vm, x, y, None), &items)?;
    }''',
    "D2 typed array comparator fast path",
)
D.write()

print("B/C/D PATCHES APPLIED")