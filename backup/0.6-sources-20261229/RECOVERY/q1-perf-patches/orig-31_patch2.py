#!/usr/bin/env python3
"""Q1 patch #2: fast computed-style reads (opacity, custom-property length) + style sharing for
elements with equal inline declarations (adapted from upstream 21eaffbe679 + 6f371c5872e)."""
from pathlib import Path

R = Path("/root/lb-q1")


def edit(rel, pairs):
    p = R / rel
    s = p.read_text(encoding="utf-8")
    for old, new in pairs:
        n = s.count(old)
        assert n == 1, (rel, n, old[:80])
        s = s.replace(old, new, 1)
    p.write_text(s, encoding="utf-8", newline="")


# ---------------------------------------------------------------- A. opacity fast path (Rust)
edit(
    "Libraries/LibWeb/Rust/src/css/resolved_value.rs",
    [
        (
            "            property_id::ANIMATION_DURATION => self.resolved_animation_duration(),\n"
            "\n"
            "            // If the border-style corresponding to a given border-width is none or hidden, then the used width is 0.\n",
            "            property_id::ANIMATION_DURATION => self.resolved_animation_duration(),\n"
            "\n"
            "            // OPTIMIZATION: The resolved value of opacity is its computed value, a plain number. Read it\n"
            "            //               from the style view directly instead of asking C++ for the computed style value\n"
            "            //               and resolving it back through the callback (the Q1 read path).\n"
            "            property_id::OPACITY => number(f64::from(self.style.effects().opacity)),\n"
            "\n"
            "            // If the border-style corresponding to a given border-width is none or hidden, then the used width is 0.\n",
        )
    ],
)


# ---------------------------------------------------------------- B. .length fast path when there are no custom properties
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
            "//! the same tag, namespace, classes and states, no id a selector tests for, and no declarations of\n"
            "//! their own. Rule entries that read anything beyond that, such as attributes or siblings,\n",
            "//! the same tag, namespace, classes and states, no id a selector tests for, and the same inline\n"
            "//! declarations. Rule entries that read anything beyond that, such as attributes or siblings,\n",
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

edit(
    "Libraries/LibWeb/Rust/src/css/style/pipeline/traversal.rs",
    [
        (
            "            let shared = self.sharing.find(&context.state.projection, key, facts, || {",
            "            let shared = self.sharing.find(&context.state, node, key, facts, || {",
        )
    ],
)
print("patch #2 applied")
