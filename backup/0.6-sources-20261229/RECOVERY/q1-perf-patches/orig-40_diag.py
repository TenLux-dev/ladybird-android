#!/usr/bin/env python3
"""Q1 diagnostics (temporary): timers in style flush (Rust), invalidation (Rust), and the computed-style read
path (C++). Writes Q1FLUSH / Q1INVAL lines to files/q1diag.log; Q1READ lines via warnln (logcat)."""
from pathlib import Path

R = Path("/root/lb-q1")


def edit(rel, pairs):
    p = R / rel
    s = p.read_text(encoding="utf-8")
    for old, new in pairs:
        assert s.count(old) == 1, (rel, s.count(old), old[:90])
        s = s.replace(old, new, 1)
    p.write_text(s, encoding="utf-8", newline="")


# ------------------------------------------------------------------ flush.rs
edit(
    "Libraries/LibWeb/Rust/src/css/style/flush.rs",
    [
        (
            "        clock: &mut TransactionClock,\n"
            "    ) {\n"
            "        self.reclaim_unreachable_computed_records();\n",
            "        clock: &mut TransactionClock,\n"
            "    ) {\n"
            "        let __q1_t0 = std::time::Instant::now();\n"
            "        let mut __q1_m = [0u128; 9];\n"
            "        self.reclaim_unreachable_computed_records();\n",
        ),
        (
            "        let mut transaction = self.drain_transaction();\n",
            "        __q1_m[0] = __q1_t0.elapsed().as_micros();\n"
            "        let mut transaction = self.drain_transaction();\n",
        ),
        (
            "        self.apply_staged_transaction(&mut transaction, note_changes);\n",
            "        self.apply_staged_transaction(&mut transaction, note_changes);\n"
            "        __q1_m[2] = __q1_t0.elapsed().as_micros();\n",
        ),
        (
            "            self.retained.live_style = Some(live);\n"
            "        }\n",
            "            self.retained.live_style = Some(live);\n"
            "        }\n"
            "        __q1_m[3] = __q1_t0.elapsed().as_micros();\n",
        ),
        (
            "            .share_rule_storage(process_style.as_deref().map(|style| &style.rule_indexes));\n",
            "            .share_rule_storage(process_style.as_deref().map(|style| &style.rule_indexes));\n"
            "        __q1_m[4] = __q1_t0.elapsed().as_micros();\n",
        ),
        (
            "        self.own_from_the_start(root);\n"
            "        let rows = self.install_restyled(root);\n"
            "        self.release_transaction_and_sweep_atoms(transaction);\n",
            "        self.own_from_the_start(root);\n"
            "        __q1_m[5] = __q1_t0.elapsed().as_micros();\n"
            "        let rows = self.install_restyled(root);\n"
            "        __q1_m[6] = __q1_t0.elapsed().as_micros();\n"
            "        self.release_transaction_and_sweep_atoms(transaction);\n"
            "        __q1_m[7] = __q1_t0.elapsed().as_micros();\n",
        ),
        (
            "        clock.enter(Counter::TransactionRemainderMicroseconds, &self.retained.counters);\n"
            "    }\n"
            "}\n"
            "\n"
            "impl StyleEngine {\n"
            "    pub fn run_style_update(",
            "        __q1_m[8] = rows.len() as u128;\n"
            "        if __q1_m[7] > 3000 {\n"
            "            use std::io::Write;\n"
            "            if let Ok(mut __f) = std::fs::OpenOptions::new().create(true).append(true).open(\"/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q1diag.log\") {\n"
            "                let _ = writeln!(__f, \"Q1FLUSH total={} beforeDrain={} drain={} apply={} note={} share={} own={} install={} release={} rows={}\", __q1_m[7], __q1_m[0], __q1_m[1]-__q1_m[0], __q1_m[2]-__q1_m[1], __q1_m[3]-__q1_m[2], __q1_m[4]-__q1_m[3], __q1_m[5]-__q1_m[4], __q1_m[6]-__q1_m[5], __q1_m[7]-__q1_m[6], __q1_m[8]);\n"
            "            }\n"
            "        }\n"
            "        clock.enter(Counter::TransactionRemainderMicroseconds, &self.retained.counters);\n"
            "    }\n"
            "}\n"
            "\n"
            "impl StyleEngine {\n"
            "    pub fn run_style_update(",
        ),
    ],
)

# ------------------------------------------------------------------ live.rs invalidate_in
edit(
    "Libraries/LibWeb/Rust/src/css/style/pipeline/live.rs",
    [
        (
            "        } = scratch;\n"
            "        // NB: A fact only a `:has()` argument tests is kept until the anchors it reaches are found.\n",
            "        } = scratch;\n"
            "        let __q1_t0 = std::time::Instant::now();\n"
            "        let mut __q1_m = [0u128; 5];\n"
            "        // NB: A fact only a `:has()` argument tests is kept until the anchors it reaches are found.\n",
        ),
        (
            "        let mut follower = Follower::new(state, map, index, &mut serial_memo);\n",
            "        __q1_m[0] = __q1_t0.elapsed().as_micros();\n"
            "        let mut follower = Follower::new(state, map, index, &mut serial_memo);\n",
        ),
        (
            "        let (mut visits, mut tests) = (follower.visits, follower.tests);\n"
            "        drop(serial_memo);\n",
            "        __q1_m[1] = __q1_t0.elapsed().as_micros();\n"
            "        let (mut visits, mut tests) = (follower.visits, follower.tests);\n"
            "        drop(serial_memo);\n",
        ),
        (
            "        let needs_pool = moves.len() > MOVES_PER_TASK\n"
            "            || new_previous_siblings.len() > MOVES_PER_TASK\n"
            "            || changes.len() > CHANGES_PER_TASK;\n",
            "        __q1_m[2] = __q1_t0.elapsed().as_micros();\n"
            "        let needs_pool = moves.len() > MOVES_PER_TASK\n"
            "            || new_previous_siblings.len() > MOVES_PER_TASK\n"
            "            || changes.len() > CHANGES_PER_TASK;\n",
        ),
        (
            "        self.bump(LiveField::InvalidationTests, tests);\n"
            "        self.bump(LiveField::InvalidationVisits, visits);\n"
            "    }\n"
            "\n"
            "    /// Whether a transaction restyles no element, which leaves nothing to follow: it names no\n",
            "        __q1_m[3] = __q1_t0.elapsed().as_micros();\n"
            "        if __q1_m[3] > 1500 {\n"
            "            use std::io::Write;\n"
            "            if let Ok(mut __f) = std::fs::OpenOptions::new().create(true).append(true).open(\"/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q1diag.log\") {\n"
            "                let _ = writeln!(__f, \"Q1INVAL total={} prep={} preFollow={} followPrep={} follow={} changes={} moves={} sibs={} byElement={} visits={} tests={}\", __q1_m[3], __q1_m[0], __q1_m[1]-__q1_m[0], __q1_m[2]-__q1_m[1], __q1_m[3]-__q1_m[2], element_changes.len(), moves.len(), new_previous_siblings.len(), by_element.len(), visits, tests);\n"
            "            }\n"
            "        }\n"
            "        self.bump(LiveField::InvalidationTests, tests);\n"
            "        self.bump(LiveField::InvalidationVisits, visits);\n"
            "    }\n"
            "\n"
            "    /// Whether a transaction restyles no element, which leaves nothing to follow: it names no\n",
        ),
    ],
)

# ------------------------------------------------------------------ CSSStyleProperties.cpp read timers
edit(
    "Libraries/LibWeb/CSS/CSSStyleProperties.cpp",
    [
        (
            "#include <AK/QuickSort.h>\n",
            "#include <AK/QuickSort.h>\n#include <chrono>\n",
        ),
        (
            "namespace Web::CSS {\n\nGC_DEFINE_ALLOCATOR(CSSStyleProperties);\n",
            "namespace Web::CSS {\n\n"
            "namespace {\n"
            "thread_local u64 q1_get_calls = 0;\n"
            "thread_local u64 q1_len_calls = 0;\n"
            "thread_local u64 q1_get_ns = 0;\n"
            "thread_local u64 q1_len_ns = 0;\n"
            "thread_local u64 q1_supported_ns = 0;\n"
            "thread_local u64 q1_direct_ns = 0;\n"
            "thread_local u64 q1_prep_ns = 0;\n"
            "thread_local u64 q1_names_ns = 0;\n"
            "u64 q1_now_ns() { return static_cast<u64>(std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now().time_since_epoch()).count()); }\n"
            "struct Q1Scope {\n"
            "    u64 start;\n"
            "    u64* acc;\n"
            "    explicit Q1Scope(u64* a) : start(q1_now_ns()), acc(a) { }\n"
            "    ~Q1Scope() { *acc += q1_now_ns() - start; }\n"
            "};\n"
            "}\n\n"
            "GC_DEFINE_ALLOCATOR(CSSStyleProperties);\n",
        ),
        (
            "Vector<Utf16FlyString> const& CSSStyleProperties::computed_custom_property_names() const\n{\n",
            "Vector<Utf16FlyString> const& CSSStyleProperties::computed_custom_property_names() const\n{\n    Q1Scope __q1_names(&q1_names_ns);\n",
        ),
        (
            "size_t CSSStyleProperties::length() const\n{\n",
            "size_t CSSStyleProperties::length() const\n{\n    Q1Scope __q1_len(&q1_len_ns);\n    ++q1_len_calls;\n",
        ),
        (
            "static Optional<Layout::NodeWithStyle*> prepare_computed_style_and_layout_for_property(DOM::AbstractElement abstract_element, PropertyID property_id, CSSStyleProperties const* style_properties = nullptr)\n{\n",
            "static Optional<Layout::NodeWithStyle*> prepare_computed_style_and_layout_for_property(DOM::AbstractElement abstract_element, PropertyID property_id, CSSStyleProperties const* style_properties = nullptr)\n{\n    Q1Scope __q1_prep(&q1_prep_ns);\n",
        ),
        (
            "Utf16String CSSStyleProperties::get_property_value(PropertyID property_id) const\n{\n    return get_supported_property_value(PropertyNameAndID::from_id(property_id));\n}\n",
            "Utf16String CSSStyleProperties::get_property_value(PropertyID property_id) const\n{\n    Q1Scope __q1_get(&q1_get_ns);\n    ++q1_get_calls;\n    if (q1_get_calls % 500 == 0)\n        warnln(\"Q1READ gets={} lens={} get_ns={} len_ns={} supported_ns={} direct_ns={} prep_ns={} names_ns={}\", q1_get_calls, q1_len_calls, q1_get_ns, q1_len_ns, q1_supported_ns, q1_direct_ns, q1_prep_ns, q1_names_ns);\n    return get_supported_property_value(PropertyNameAndID::from_id(property_id));\n}\n",
        ),
        (
            "Utf16String CSSStyleProperties::get_supported_property_value(PropertyNameAndID const& property) const\n{\n",
            "Utf16String CSSStyleProperties::get_supported_property_value(PropertyNameAndID const& property) const\n{\n    Q1Scope __q1_supported(&q1_supported_ns);\n",
        ),
        (
            "Optional<StyleProperty> CSSStyleProperties::get_direct_property(PropertyNameAndID const& property_name_and_id) const\n{\n    auto const property_id = property_name_and_id.id();\n",
            "Optional<StyleProperty> CSSStyleProperties::get_direct_property(PropertyNameAndID const& property_name_and_id) const\n{\n    Q1Scope __q1_direct(&q1_direct_ns);\n    auto const property_id = property_name_and_id.id();\n",
        ),
    ],
)
print("diag instrumentation applied")
