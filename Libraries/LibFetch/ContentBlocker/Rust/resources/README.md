# Scriptlet resources

This directory holds the **first-party TenLux scriptlet library** for the built-in content blocker.
The scriptlet code is original work written for TenLux; there is no third-party scriptlet code in
this tree.

    Copyright (c) 2026-present, the TenLux developers.
    SPDX-License-Identifier: BSD-2-Clause

The resource *names*, *aliases* and *argument conventions* follow the de-facto filter-list interface
(`set-constant`, `set-cookie`, `abort-on-property-read`, ...) so that existing filter lists which use
`##+js(name, args...)` resolve against this library. Only those interface facts are compatible; the
implementation files in `own/` are TenLux code.

## Layout

| Path | Purpose |
|---|---|
| `own/*.js` | One scriptlet per file. The file name (e.g. `set-constant.js`) is the resource name. **The first line must be `function tlSomething(args) {`**: adblock-rust extracts that function name and emits `tlSomething("arg1", ...)` for each matching rule. |
| `own/*.fn` | Helper resources, concatenated into the page's injected script by adblock-rust before the scriptlet functions. `tl-runtime.fn` is the shared runtime and the automatic dependency of every scriptlet. |
| `own/aliases.json` | Optional interface aliases per scriptlet file, e.g. `"set-constant.js": ["set.js"]`. Aliases keep the `.js` suffix because adblock-rust appends `.js` to the name in a rule before lookup. |
| `own/build_resources.py` | Generator (Python 3, stdlib only). |
| `own/tests/scriptlets.test.mjs` | Behavioural tests on Node.js (`node:test` + `node:vm` fake page, no dependencies). |
| `own-resources.json` | **Generated**, committed output: a JSON array of `adblock::resources::Resource` objects loaded by `rust_content_blocker_create` through `Engine::use_resources`. Do not edit by hand. |

### Adding a scriptlet

1. Create `own/<name>.js` whose first line is `function tlSomething(arg1, ...) {` and whose body
   calls `tlScriptletRuntime.run("<name>", function () { ... });` (see existing files).
2. If the lists know an alias, add it to `own/aliases.json`.
3. Run `python3 own/build_resources.py` and commit `own-resources.json`.
4. Add the name to the tables below and to the Rust tests in `src/lib.rs`; add a Node test if the
   scriptlet has logic beyond a thin wrapper.

`python3 own/build_resources.py --check` verifies that `own-resources.json` matches `own/`.

## Resource JSON format (adblock 0.13.5)

Each entry is:

```json
{
  "name": "set-constant.js",
  "aliases": ["set.js"],
  "kind": { "mime": "application/javascript" },
  "content": "<base64 of the UTF-8 source>",
  "dependencies": ["tl-runtime.fn"],
  "permission": 0
}
```

* `kind` is `application/javascript` for scriptlets and `fn/javascript` for helpers.
* `permission` is `0` for every resource: all of them are injectable by filter lists parsed with
  `ParseOptions::default()` (empty permission mask), which is how `rust_content_blocker_create`
  parses every list. No resource of the own library uses the `trusted-` name prefix. The Rust loader
  still assigns the first permission bit to any resource whose name starts with `trusted-`, so a
  future privileged resource would not be injected by ordinary lists by accident.
* adblock-rust's "function-style" resources: because the source starts with `function <name>(`, the
  crate puts the source (and its dependencies, once each) at the top of `injected_script` and emits
  one `try { <name>("arg1", ...) } catch ( e ) { }` per matching rule. Arguments arrive as strings
  (`""` for an empty argument, `undefined` for a missing one).

## Runtime (`own/tl-runtime.fn`)

`tl-runtime.fn` evaluates to the global `tlScriptletRuntime` object. It captures the natives it
needs before page scripts run (`EventTarget.prototype.addEventListener`, `setTimeout`, `JSON.parse`,
a debug console) and exports:

* `run(name, body)` — wraps a scriptlet body in `try/catch` (unexpected errors are logged, other
  scriptlets continue). adblock-rust also wraps every invocation in try/catch.
* `log(name, detail)` / `warn(name, error)` — `console.debug`/`console.warn` with the prefix
  `[TenLux scriptlets]`. `log` is emitted only when `window.__tenluxScriptletsDebug` is `true` (or
  `"1"`); `warn` is always emitted for unexpected failures.
* `domReady(callback)` — runs at `DOMContentLoaded` or immediately when the document is no longer
  loading; uses the captured native `addEventListener`, so defusers do not break it.
* `matches(pattern, text)` / `isMatchAll(pattern)` — a pattern is `/regexp/flags` when it starts
  and ends with a slash with valid flags (a slash-prefixed string without closing slash/flags falls
  back to a literal substring, as lists contain such values); missing/empty/`*` match all.
* `parseConstant`, `parseStorageValue`, `parseCookieValue` — value-token handling (below).
* `trapChain(chain, makeTrap)` — walks a dot-separated property chain from the global object, treats
  a leading `window.`/`self.`/`globalThis.` as the global object itself, and calls
  `makeTrap(owner, property)` for the last segment. Missing intermediate objects are created as
  empty writable placeholders: when the page assigns a real object there, the trap is installed on
  it too.
* timer helpers (`parseDelay`, `timerMatches`), request-pattern parsing (`url:...`, `method:...`,
  bare URL pattern), fake fetch response, JSON path pruning, cookie read/write/expire helpers.

## Implemented scriptlets (22)

Names are resource names (`<name>.js`); aliases are in parentheses.

| Scriptlet (aliases) | Behaviour and known limits |
|---|---|
| `set-constant` (`set`) | Defines a non-configurable getter on the chain returning the parsed value. Value tokens: `undefined`, `null`, `true`, `false`, `''`, `noopFunc`, `trueFunc`, `falseFunc`, `noopPromiseResolve`, `emptyArr`/`[]`, `emptyObj`/`{}`, numbers, otherwise the literal string. Writes are ignored. Two rules with different values for the same property: the first one wins (rule order inside adblock-rust is unspecified). |
| `abort-on-property-read` (`aopr`) | Getter throws `ReferenceError`; setter keeps the trap. Missing intermediates become placeholders. |
| `abort-on-property-write` (`aopw`) | Getter returns the current value, setter throws `ReferenceError`. |
| `abort-on-stack-trace` (`aost`) | Traps the chain (normally a function such as `Promise` or `document.createElement`) with a Proxy/wrapper; a call or `new` whose `new Error().stack` matches the needle throws `ReferenceError`. Needs the engine's stack to contain the needle (caller function names are included). |
| `abort-current-script` (`acs`, `acis`, `abort-current-inline-script`) | Traps reading the chain; when the currently executing script is an inline script (`document.currentScript`, no `src`) whose text matches the needle, a `ReferenceError` is thrown and the script aborts. With one argument the chain itself is the needle and writes are trapped too. External scripts and inline event handlers are not matched. |
| `addEventListener-defuser` (`aeld`) | `type, listenerPattern`; one argument means `type` only (all listeners of that type). Listener text is the function source or `handleEvent` source. Extended `type, pattern, elements, selector` form only defuses calls made on elements matching the selector. |
| `adjust-setTimeout`, `adjust-setInterval` | `pattern, delay, boost`: when callback source matches the pattern and the delay matches (`*`, empty or missing = any), the delay passed to the native timer is `delay * boost`; `boost` defaults to `0.05`. Wrappers chain over earlier wrappers. |
| `no-setTimeout-if` (`nostif`), `no-setInterval-if` | `pattern[, delay]`: matching timers are not scheduled (returns `0`). |
| `prevent-fetch` (`no-fetch-if`) | Wraps `fetch`: when URL (and `method:` when given) matches, resolves to a fresh empty `200` `Response` (or fake Response-like object); otherwise calls the previous fetch. `url:`/`method:` tokens are understood; other `prop:value` tokens are accepted but ignored. |
| `no-xhr-if` | Wraps `XMLHttpRequest.prototype.open/send`: a matching `open()` marks the instance; `send()` is suppressed and asynchronously delivers `readystatechange`, `error` and `loadend` (readyState 4, status 0). Extra arguments (e.g. `true`) are ignored. |
| `json-prune` | Wraps `JSON.parse`: removes paths from the parsed object. Paths are space separated; segments are property names, `*` (all keys), `[-]` or `[]` (all array indexes). Optional second argument (needle paths): prune only when at least one needle path exists. `[=]`/`[?]` filter operators are not supported. Only `JSON.parse` is patched (not `Response.json`/XHR `responseType=json` internally). |
| `remove-class` (`rc`) | `classes[, selector[, stay]]`; several classes may be separated by whitespace or `|`; selector defaults to `*`. Runs at DOMContentLoaded, rescans on DOM changes (MutationObserver) and removes the classes again when readded. Third argument `stay` is accepted; watching is always on. |
| `remove-attr` (`ra`) | `attributes[, selector[, stay]]`; attributes separated by whitespace/`|`; selector defaults to `*`; removes now and on DOM changes/attribute readdition. |
| `set-attr` | `selector, attribute, value`: at DOMContentLoaded and on DOM changes sets the attribute when missing/different. Value `[other-attr]` copies that attribute's value from the same element; `true`/`false`/anything else is the literal string value. |
| `set-cookie` | `name, value[, path[, domain or reload ...]]`. Value tokens `$remove$` (expire), `emptyArr`, `emptyObj`, `$now$`, `$currentDate$`, `$currentISODate$`; otherwise literal. Writes a session cookie (`path=/` by default). Extra arguments: `reload` triggers reload-on-change (same as `set-cookie-reload`); an argument containing a dot is treated as the cookie domain; other extras are ignored. |
| `set-cookie-reload` | Same argument parsing and cookie writing, and reloads the page once when the cookie did not already hold the value. |
| `set-local-storage-item`, `set-session-storage-item` | `key, value` at document start. Tokens `$remove$` (removeItem), `emptyArr` → `[]`, `emptyObj` → `{}`, `$now$`, `$currentDate$`, `$currentISODate$`; everything else is stored as its string form. Storage access errors are contained. |
| `remove-cookie` (`cookie-remover`) | Expires cookies whose name matches the pattern at document start and at DOMContentLoaded (`path=/`). |
| `no-window-open-if` | Wraps `window.open`; with the pattern missing/empty every call returns `null`, otherwise calls whose URL matches the pattern are suppressed. |

## Not implemented yet (TODO)

The following names occur in the enabled lists (20.12.2026) but have no resource here, so
adblock-rust silently skips those rules. Rule counts in parentheses are from those lists.

| Name | Rules | Notes / rough estimate |
|---|---:|---|
| `remove-node-text` (`rmnt`) | 38 + 4 | Needs DOM text scanning plus interception before dynamic `<script>` insertion runs; ~0.5–1 day. |
| `spoof-css` | 8 | Spoof `getComputedStyle` results for selector/property/value tuples; ~0.5 day. |
| `noeval-if` | 7 | Wrap `eval`/`Function` with a source-pattern check; small (≈1–2 h). |
| `json-prune-fetch-response` | 3 | Needs fetch response interception (clone + json + modify); ~0.5 day together with the next one. |
| `json-prune-xhr-response` | 1 | Needs XHR response interception; see above. |
| `google-ima` | 3 | Large uBO-specific Google IMA stub; several days, low value. |
| `href-sanitizer` | 3 | Rewrite `href` attributes from a query parameter; ~2–4 h. |
| `json-edit` | 1 | Path-based JSON edits on responses; ~0.5 day. |
| `no-requestAnimationFrame-if` | 1 | Same shape as `no-setTimeout-if` for rAF; ~1 h. |
| `prevent-innerHTML` | 1 | Hook `innerHTML`/`outerHTML` setters; ~2–3 h. |
| `prevent-refresh` | 1 | Block `<meta http-equiv=refresh>` / refresh headers; ~1 h. |

Also outside this library: AdGuard's `#%#//scriptlet(...)` syntax is rejected by adblock-rust
0.13.5 (the enabled lists use the `##+js(...)` variant), and `$redirect` resources are not wired
into LibFetch yet.

## Tests

* Rust (engine-level): `cargo test -p libweb_content_blocker_rust` in the workspace — checks that
  `url_cosmetic_resources(url).injected_script` contains our function invocations for the right host,
  every resource name resolves, aliases resolve to the right implementation, permissions are zero,
  and unknown names are skipped without breaking known ones.
* Generator consistency: `python3 Libraries/LibFetch/ContentBlocker/Rust/resources/own/build_resources.py --check`.
* Node syntax + behaviour: `node --test Libraries/LibFetch/ContentBlocker/Rust/resources/own/tests/scriptlets.test.mjs`
  (Node ≥ 18; uses only `node:test`, `node:vm`, `node:assert`). `node --check own/*.js` is not enough
  because the files are function declarations; the Node test loads the runtime plus the scriptlet
  sources into a fake page and exercises them.
