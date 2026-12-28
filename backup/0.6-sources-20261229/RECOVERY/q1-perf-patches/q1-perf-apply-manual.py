#!/usr/bin/env python3
"""Q1-DEPARTURE: Q1 getComputedStyle patch #2 manual edits (recovery copy, 29.12.2026).

Run from the root of a Ladybird/Limes checkout that already has the upstream patches applied in order:
  patch #1 (10 upstream commits): bdeaf37dc74 1138abd4d3 97df95cb5a9 8f5a4884abb 6b37a154e3b
                                  f58817f7c8d 77da683ac39 d92181715ae 3d589d8d0f0 f8f2ed58bce
  patch #2 (3 upstream commits):  250e6d8f930 30ff67c900f 87610cf8c46
Then:  python3 q1-perf-apply-manual.py
Idempotent: an edit already present is skipped.

What it does (all from the original q1dep/31_patch2.py + 32_patch2b.py + 36_opacity2.py, combined):
 1. resolved_value.rs: fast path for opacity in the box resolved-value match and in the no-box
    rust_resolved_value_of_style match (resolved value = computed number from the effects group).
 2. CSSStyleProperties.cpp: computed_custom_property_names() fast path when no custom properties.
 3. element_declarations.rs: same_inline_declarations() structural comparison of inline blocks.
 4. sharing.rs: allow inline-only declarations in key_of(); compare inline declarations in find().
 5. traversal.rs: pass state + node to SharingCache::find().
"""
from pathlib import Path

R = Path(".")


def edit(rel, pairs):
    p = R / rel
    s = p.read_text(encoding="utf-8")
    changed = False
    for old, new in pairs:
        if s.count(old) == 1:
            s = s.replace(old, new, 1)
            changed = True
        elif s.count(new) == 1:
            print("already applied:", rel)
        else:
            raise AssertionError((rel, s.count(old), s.count(new), old[:90]))
    if changed:
        p.write_text(s, encoding="utf-8", newline="")
        print("edited:", rel)


# ---------------------------------------------------------------- A + F. opacity fast paths (resolved_value.rs)
edit(
    "Libraries/LibWeb/Rust/src/css/resolved_value.rs",
    [
        # (A) box variant (ResolvedValueBox::resolved_value)
        (
            "            property_id::ANIMATION_DURATION => self.resolved_animation_duration(),\n"
            "\n"
            "            // If the border-style corresponding to a given border-width is none or hidden, then the used width is 0.\n",
            "            property_id::ANIMATION_DURATION => self.resolved_animation_duration(),\n"
            "\n"
            "            // OPTIMIZATION: The resolved value of opacity is its computed value, a plain number. Read it\n"
            "            //               from the style view directly instead of asking C++ for the computed style value\n"
            "            //               and resolving it back through the callback (the Q1 read path).\n"
            "            property_id::OPACITY => number(f64::from(self.style.effects().opacity)).into_arc(),\n"
            "\n"
            "            // If the border-style corresponding to a given border-width is none or hidden, then the used width is 0.\n",
        ),
        # (F) no-box variant (rust_resolved_value_of_style) -- the path getComputedStyle().opacity takes
        (
            "        property_id::MAX_HEIGHT | property_id::MAX_WIDTH => resolve_unresolvable_anchor_functions(property, computed()),\n"
            "        _ => computed(),\n"
            "    };\n"
            "    StyleValueArc::into_raw(resolved)\n"
            "}\n",
            "        property_id::MAX_HEIGHT | property_id::MAX_WIDTH => resolve_unresolvable_anchor_functions(property, computed()),\n"
            "        // OPTIMIZATION: opacity's resolved value is its computed value, a plain number. Read it from the\n"
            "        //               group directly instead of asking C++ for the computed style value and resolving it\n"
            "        //               back through the callback (the Q1 read path: getComputedStyle().opacity).\n"
            "        property_id::OPACITY => number(f64::from(effects.opacity)).into_arc(),\n"
            "        _ => computed(),\n"
            "    };\n"
            "    StyleValueArc::into_raw(resolved)\n"
            "}\n",
        ),
    ],
)

# ---------------------------------------------------------------- B. .length fast path
edit(
    "Libraries/LibWeb/CSS/CSSStyleProperties.cpp",
    [
        (
            "    auto data = element.custom_property_data();\n"
            "    auto registration_generation = document.custom_property_registration_generation();\n"
            "    if (m_cached_computed_custom_property_document.ptr().ptr() == &document\n",
            "    auto data = element.custom_property_data();\n"
            "    auto registration_generation = document.custom_property_registration_generation();\n"
            "    // OPTIMIZATION: With no custom properties on the element and none ever registered in the document, there\n"
            "    //               are no names to collect: answer with an empty list without building and sorting a table.\n"
            "    if (!data && registration_generation == 0) {\n"
            "        if (!m_cached_computed_custom_property_names.is_empty())\n"
            "            m_cached_computed_custom_property_names.clear_with_capacity();\n"
            "        m_cached_computed_custom_property_document = document;\n"
            "        m_cached_computed_custom_property_data = nullptr;\n"
            "        m_cached_custom_property_registration_generation = 0;\n"
            "        return m_cached_computed_custom_property_names;\n"
            "    }\n"
            "    if (m_cached_computed_custom_property_document.ptr().ptr() == &document\n",
        )
    ],
)

# ---------------------------------------------------------------- C. declarations comparison helper
edit(
    "Libraries/LibWeb/Rust/src/css/style/element_declarations.rs",
    [
        (
            "    fn inline_block(&self, node: StyleNodeID) -> Option<&SharedDeclarationBlock> {\n"
            "        node.element_index()?;\n"
            "        if self.hidden_inline == Some(node) {\n"
            "            return None;\n"
            "        }\n"
            "        self.inline.get(node.element_slot())?.0.as_ref()\n"
            "    }\n",
            "    fn inline_block(&self, node: StyleNodeID) -> Option<&SharedDeclarationBlock> {\n"
            "        node.element_index()?;\n"
            "        if self.hidden_inline == Some(node) {\n"
            "            return None;\n"
            "        }\n"
            "        self.inline.get(node.element_slot())?.0.as_ref()\n"
            "    }\n"
            "\n"
            "    /// Whether the inline declarations of two elements are the same: the same properties, in the same order,\n"
            "    /// with the same important flags and the same written values. The inline blocks of two elements can be\n"
            "    /// distinct even when the same declarations were set through the CSSOM, so compare what they hold, without\n"
            "    /// building either block's cascade data. Adapted from upstream 21eaffbe679 + 6f371c5872e.\n"
            "    pub(super) fn same_inline_declarations(&self, left: StyleNodeID, right: StyleNodeID) -> bool {\n"
            "        match (self.inline_block(left), self.inline_block(right)) {\n"
            "            (None, None) => true,\n"
            "            (Some(left), Some(right)) => {\n"
            "                if left.as_ptr() == right.as_ptr() {\n"
            "                    return true;\n"
            "                }\n"
            "                let left = left.properties();\n"
            "                let right = right.properties();\n"
            "                left.entries() == right.entries()\n"
            "                    && RetainedStyleValueData::slice_from_shared(left.values())\n"
            "                        == RetainedStyleValueData::slice_from_shared(right.values())\n"
            "            }\n"
            "            _ => false,\n"
            "        }\n"
            "    }\n",
        )
    ],
)

# ---------------------------------------------------------------- D. sharing for equal inline declarations
edit(
    "Libraries/LibWeb/Rust/src/css/style/pipeline/sharing.rs",
    [
        (
            "//! the same tag, namespace, relevant classes and states, no id a selector tests for, and no\n"
            "//! declarations of their own. Rule entries that read anything beyond that, such as attributes or siblings,\n",
            "//! the same tag, namespace, relevant classes and states, no id a selector tests for, and the same\n"
            "//! inline declarations. Rule entries that read anything beyond that, such as attributes or siblings,\n",
        ),
        (
            "/// The key `node` shares under, or none where it cannot share: it has an id a selector tests for,\n"
            "/// declarations of its own, a shadow tree or parts, a composition of its animations over its\n"
            "/// record, or a parent this pass did not style.\n",
            "/// The key `node` shares under, or none where it cannot share: it has an id a selector tests for,\n"
            "/// declarations of its own other than inline style, a shadow tree or parts, a composition of its\n"
            "/// animations over its record, or a parent this pass did not style. Two elements sharing a key must\n"
            "/// also have the same inline declarations, which find() compares.\n",
        ),
        (
            "        || !state.element_declarations.custom_declarations(node).is_empty()\n"
            "        || [\n"
            "            ElementDeclarationKind::InlineStyle,\n"
            "            ElementDeclarationKind::PresentationalHint,\n"
            "            ElementDeclarationKind::SvgPresentationAttribute,\n"
            "        ]\n"
            "        .into_iter()\n"
            "        .any(|kind| !state.element_declarations.declared_properties(node, kind).is_empty())\n",
            "        || !state.element_declarations.custom_declarations(node).is_empty()\n"
            "        // NB: Inline declarations no longer rule sharing out: elements whose inline style is the same\n"
            "        //     share a style, as upstream's \"Share styles of elements with the same declaration blocks\" does.\n"
            "        //     Custom declarations and the declarations in the element's row (presentational hints, SVG\n"
            "        //     presentation attributes) still do.\n"
            "        || [ElementDeclarationKind::PresentationalHint, ElementDeclarationKind::SvgPresentationAttribute]\n"
            "            .into_iter()\n"
            "            .any(|kind| !state.element_declarations.declared_properties(node, kind).is_empty())\n",
        ),
        (
            "    pub(super) fn find(\n"
            "        &mut self,\n"
            "        projection: &super::projection::Projection,\n"
            "        key: &SharingKey,\n"
            "        facts: &ElementFacts,\n"
            "        mut revalidate: impl FnMut() -> Option<Revalidation>,\n"
            "    ) -> Option<(Arc<Record>, StyleNodeID)> {\n"
            "        let mut revalidation = None;\n"
            "        let position = self.candidates.iter().rposition(|candidate| {\n"
            "            if candidate.key != *key {\n"
            "                return false;\n"
            "            }\n",
            "    pub(super) fn find(\n"
            "        &mut self,\n"
            "        state: &RetainedState,\n"
            "        node: StyleNodeID,\n"
            "        key: &SharingKey,\n"
            "        facts: &ElementFacts,\n"
            "        mut revalidate: impl FnMut() -> Option<Revalidation>,\n"
            "    ) -> Option<(Arc<Record>, StyleNodeID)> {\n"
            "        let projection = &state.projection;\n"
            "        let mut revalidation = None;\n"
            "        let position = self.candidates.iter().rposition(|candidate| {\n"
            "            if candidate.key != *key\n"
            "                || !state\n"
            "                    .element_declarations\n"
            "                    .same_inline_declarations(node, candidate.identity)\n"
            "            {\n"
            "                return false;\n"
            "            }\n",
        ),
    ],
)

# ---------------------------------------------------------------- E. traversal: pass state + node to find()
edit(
    "Libraries/LibWeb/Rust/src/css/style/pipeline/traversal.rs",
    [
        (
            "            let shared = self.sharing.find(&context.state.projection, key, facts, || {",
            "            let shared = self.sharing.find(context.state, node, key, facts, || {",
        )
    ],
)
print("Q1 patch #2 manual edits applied.")
