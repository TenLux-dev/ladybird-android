#!/usr/bin/env python3
"""Q1 diag 2 (temporary): timers in the C++ style-update wrapper (UpdateStyle.cpp) to find the un-timed part of the
first getComputedStyle read after a style change (the ~13ms outside run_style_update)."""
from pathlib import Path

p = Path("/root/lb-q1/Libraries/LibWeb/CSS/UpdateStyle.cpp")
s = p.read_text(encoding="utf-8")


def rep(old, new):
    global s
    assert s.count(old) == 1, (s.count(old), old[:90])
    s = s.replace(old, new, 1)


rep("#include <AK/ScopeGuard.h>\n", "#include <AK/ScopeGuard.h>\n#include <chrono>\n#include <array>\n")

rep(
    "using StyleUpdateMode = DOM::Document::StyleUpdateMode;\n",
    "using StyleUpdateMode = DOM::Document::StyleUpdateMode;\n"
    "\n"
    "namespace {\n"
    "thread_local u64 q1_begin_ns = 0;\n"
    "thread_local u64 q1_prepare_ns = 0;\n"
    "thread_local u64 q1_run_ns = 0;\n"
    "thread_local u64 q1_install_ns = 0;\n"
    "thread_local u64 q1_engine_ns = 0;\n"
    "thread_local u64 q1_arrivals_ns = 0;\n"
    "thread_local u64 q1_chain_ns = 0;\n"
    "u64 q1_cxx_now_ns() { return static_cast<u64>(std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now().time_since_epoch()).count()); }\n"
    "struct Q1CxxScope {\n"
    "    u64 start;\n"
    "    u64* acc;\n"
    "    explicit Q1CxxScope(u64* a) : start(q1_cxx_now_ns()), acc(a) { }\n"
    "    ~Q1CxxScope() { *acc += q1_cxx_now_ns() - start; }\n"
    "};\n"
    "}\n",
)

rep(
    "static void prepare_for_style_engine_transaction(Layout::BegunRead const& read, DOM::Document& document)\n{\n",
    "static void prepare_for_style_engine_transaction(Layout::BegunRead const& read, DOM::Document& document)\n{\n    Q1CxxScope __q1_prepare(&q1_prepare_ns);\n",
)

rep(
    "Optional<StyleUpdateInputs> begin_style_update_inputs(Layout::BegunRead const& read, DOM::Document& document, ContainerLayoutUpToDate)\n{\n",
    "Optional<StyleUpdateInputs> begin_style_update_inputs(Layout::BegunRead const& read, DOM::Document& document, ContainerLayoutUpToDate)\n{\n    Q1CxxScope __q1_begin(&q1_begin_ns);\n",
)

rep(
    "void StyleEngineFFI::web_css_run_style_update(StyleReactionApplication* application, bool flown)\n{\n",
    "void StyleEngineFFI::web_css_run_style_update(StyleReactionApplication* application, bool flown)\n{\n    Q1CxxScope __q1_run(&q1_run_ns);\n",
)

rep(
    "void StyleEngineFFI::web_css_install_styles(StyleReactionApplication* application, StyleSwap const* swaps, size_t swap_count, InstalledElementEffects const* effects, size_t effect_count, u32 const* cleared_descendants, size_t cleared_descendant_count, u32 document_damage)\n{\n",
    "void StyleEngineFFI::web_css_install_styles(StyleReactionApplication* application, StyleSwap const* swaps, size_t swap_count, InstalledElementEffects const* effects, size_t effect_count, u32 const* cleared_descendants, size_t cleared_descendant_count, u32 document_damage)\n{\n    Q1CxxScope __q1_install(&q1_install_ns);\n",
)

rep(
    "static void update_style(Layout::BegunRead const& read, DOM::Document& document, FirstTransaction first_transaction)\n{\n",
    "static void update_style(Layout::BegunRead const& read, DOM::Document& document, FirstTransaction first_transaction)\n{\n    Q1CxxScope __q1_engine(&q1_engine_ns);\n",
)

rep(
    "static bool update_style_for_element(Layout::BegunRead const& read, DOM::Document& document, DOM::AbstractElement const& abstract_element, StyleUpdateMode mode)\n{\n    if (!abstract_element.element().is_connected())\n        return false;\n",
    "static bool update_style_for_element(Layout::BegunRead const& read, DOM::Document& document, DOM::AbstractElement const& abstract_element, StyleUpdateMode mode)\n{\n"
    "    auto __q1_t0 = MonotonicTime::now();\n"
    "    auto __q1_snap = std::array<u64, 6> { q1_begin_ns, q1_prepare_ns, q1_run_ns, q1_install_ns, q1_engine_ns, q1_arrivals_ns };\n"
    "    ScopeGuard __q1_dump = [&] {\n"
    "        auto __q1_total = microseconds_since(__q1_t0);\n"
    "        if (__q1_total > 5000)\n"
    "            warnln(\"Q1UPD total={} begin={} engine={} arrivals={} prepare={} run={} install={}\", __q1_total, q1_begin_ns - __q1_snap[0], q1_engine_ns - __q1_snap[4], q1_arrivals_ns - __q1_snap[5], q1_prepare_ns - __q1_snap[1], q1_run_ns - __q1_snap[2], q1_install_ns - __q1_snap[3]);\n"
    "    };\n"
    "    if (!abstract_element.element().is_connected())\n        return false;\n",
)

rep(
    "    StyleEngineFFI::style_engine_take_in_and_publish_pending_style_arrivals(document.style_computer().style_engine().host(), &document, read_may_need_waiting_children ? StyleEngineFFI::HiddenChildArrivals::TakeIn : StyleEngineFFI::HiddenChildArrivals::MayWait, &read);\n",
    "    { Q1CxxScope __q1_arr(&q1_arrivals_ns);\n"
    "    StyleEngineFFI::style_engine_take_in_and_publish_pending_style_arrivals(document.style_computer().style_engine().host(), &document, read_may_need_waiting_children ? StyleEngineFFI::HiddenChildArrivals::TakeIn : StyleEngineFFI::HiddenChildArrivals::MayWait, &read);\n"
    "    }\n",
)

rep(
    "    auto read_inheritance_chain = [&] {\n        StyleReactionApplication application { read, document };\n",
    "    auto read_inheritance_chain = [&] {\n        Q1CxxScope __q1_chain(&q1_chain_ns);\n        StyleReactionApplication application { read, document };\n",
)

p.write_text(s, encoding="utf-8", newline="")
print("C++ update-style instrumentation applied")
