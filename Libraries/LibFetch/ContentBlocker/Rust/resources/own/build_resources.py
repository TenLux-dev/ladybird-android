#!/usr/bin/env python3
# Copyright (c) 2026-present, the TenLux developers.
# SPDX-License-Identifier: BSD-2-Clause
"""Assemble `../own-resources.json` (an adblock-rust `Resource` array) from this directory.

Layout
------
* ``*.fn``         helper resources: resource name = file name, kind ``fn/javascript``.
                   The text is prepended to the page's scriptlet bundle by adblock-rust.
* ``*.js``         scriptlets: resource name = file name, kind ``application/javascript``.
                   The file MUST start with ``function <name>(``: adblock-rust extracts that
                   function name and emits ``<name>("arg1", "arg2", ...)`` for each rule.
                   Every scriptlet automatically depends on ``tl-runtime.fn``.
* ``aliases.json`` optional interface aliases: ``{"set-constant.js": ["set.js"]}``.
                   Aliases use the ``.js`` suffix because adblock-rust appends it to names in
                   filter rules before looking the resource up.

Adding a scriptlet
------------------
1. Put ``<name>.js`` here (first line: ``function tlSomething(...args) {``).
2. Optionally add its aliases to ``aliases.json``.
3. Run ``python3 build_resources.py`` and commit ``../own-resources.json``.
4. Add it to the table in ``resources/README.md`` and to the Rust test covering all names.

Usage
-----
    python3 build_resources.py            # rewrite ../own-resources.json
    python3 build_resources.py --check    # exit 1 when ../own-resources.json is stale
"""

from __future__ import annotations

import base64
import json
import pathlib
import re
import sys

HERE = pathlib.Path(__file__).resolve().parent
OUTPUT = HERE.parent / "own-resources.json"
RUNTIME_RESOURCE = "tl-runtime.fn"
FUNCTION_RE = re.compile(r"^function\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*\(")
ALIAS_RE = re.compile(r"^[A-Za-z0-9_.-]+\.js$")


def encode(text: str) -> str:
    return base64.b64encode(text.encode("utf-8")).decode("ascii")


def build_resources() -> list[dict]:
    aliases_path = HERE / "aliases.json"
    aliases = json.loads(aliases_path.read_text(encoding="utf-8")) if aliases_path.is_file() else {}

    resources: list[dict] = []
    names: dict[str, str] = {}

    def add_resource(name: str, kind: str, text: str, alias_list: list[str], dependencies: list[str]) -> None:
        if name in names:
            raise SystemExit(f"{name}: resource name used twice ({names[name]} and {name})")
        names[name] = kind
        for alias in alias_list:
            if not ALIAS_RE.match(alias):
                raise SystemExit(f"{name}: alias {alias!r} must end in .js and contain only [A-Za-z0-9_.-]")
            if alias in names:
                raise SystemExit(f"{name}: alias {alias!r} collides with resource {names[alias]!r}")
            names[alias] = name
        resources.append(
            {
                "name": name,
                "aliases": alias_list,
                "kind": {"mime": kind},
                "content": encode(text),
                "dependencies": dependencies,
                "permission": 0,
            }
        )
        # Aliases are also registered as taken names, so a later resource cannot claim them.
        for alias in alias_list:
            names.setdefault(alias, name)

    helper_files = sorted(HERE.glob("*.fn"))
    if not any(path.name == RUNTIME_RESOURCE for path in helper_files):
        raise SystemExit(f"missing {RUNTIME_RESOURCE}")
    for path in helper_files:
        add_resource(path.name, "fn/javascript", path.read_text(encoding="utf-8"), [], [])

    scriptlet_files = sorted(HERE.glob("*.js"))
    scriptlet_names = {path.name for path in scriptlet_files}
    unknown_aliases = sorted(set(aliases) - scriptlet_names)
    if unknown_aliases:
        raise SystemExit(f"aliases.json mentions resources without a .js file: {unknown_aliases}")

    functions: dict[str, str] = {}
    for path in scriptlet_files:
        text = path.read_text(encoding="utf-8")
        match = FUNCTION_RE.match(text)
        if match is None:
            raise SystemExit(
                f"{path.name}: scriptlet must start with a top-level `function <name>(` declaration "
                "(adblock-rust extracts the function name from the start of the resource text)"
            )
        function_name = match.group(1)
        if function_name in functions:
            raise SystemExit(f"{path.name}: function {function_name} already defined in {functions[function_name]}")
        functions[function_name] = path.name
        alias_list = aliases.get(path.name, [])
        add_resource(path.name, "application/javascript", text, list(alias_list), [RUNTIME_RESOURCE])

    resources.sort(key=lambda resource: resource["name"])
    return resources


def render(resources: list[dict]) -> str:
    return json.dumps(resources, indent=2, ensure_ascii=False) + "\n"


def main() -> int:
    resources = build_resources()
    text = render(resources)
    check_only = "--check" in sys.argv[1:]
    current = OUTPUT.read_text(encoding="utf-8") if OUTPUT.is_file() else ""
    scriptlets = sum(1 for resource in resources if resource["name"].endswith(".js"))
    helpers = sum(1 for resource in resources if resource["name"].endswith(".fn"))
    aliases = sum(len(resource["aliases"]) for resource in resources)
    if check_only:
        if current != text:
            print(f"{OUTPUT} is stale: run `python3 {pathlib.Path(__file__).name}`")
            return 1
        print(f"{OUTPUT.name} is up to date: {scriptlets} scriptlets, {helpers} helpers, {aliases} aliases")
        return 0
    OUTPUT.write_text(text, encoding="utf-8")
    print(f"wrote {OUTPUT.name}: {scriptlets} scriptlets, {helpers} helpers, {aliases} aliases, {len(text.encode('utf-8'))} bytes")
    return 0


if __name__ == "__main__":
    sys.exit(main())
