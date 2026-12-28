#!/usr/bin/env python3
"""Q1 patch #2b: style sharing with equal inline declarations (sharing.rs + traversal.rs)."""
from pathlib import Path

R = Path("/root/lb-q1")


def edit(rel, pairs):
    p = R / rel
    s = p.read_text(encoding="utf-8")
    for old, new in pairs:
        if s.count(old) == 1:
            s = s.replace(old, new, 1)
        elif s.count(new) == 1:
            print("already applied:", rel)
        else:
            raise AssertionError((rel, s.count(old), s.count(new), old[:80]))
    p.write_text(s, encoding="utf-8", newline="")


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

edit(
    "Libraries/LibWeb/Rust/src/css/style/pipeline/traversal.rs",
    [
        (
            "            let shared = self.sharing.find(&context.state.projection, key, facts, || {",
            "            let shared = self.sharing.find(&context.state, node, key, facts, || {",
        )
    ],
)
print("patch #2b applied")
