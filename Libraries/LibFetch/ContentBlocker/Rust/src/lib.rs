/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#[cfg(feature = "allocator")]
extern crate ladybird_allocator;

#[path = "../../../../RustDemangle.rs"]
mod rust_demangle;

#[path = "../../../../RustPanic.rs"]
mod rust_panic;

use crate::rust_panic::abort_on_panic;
use adblock::resources::{PermissionMask, Resource};
use std::collections::HashMap;
use std::collections::HashSet;

/// The first-party TenLux scriptlet library: JavaScript sources in `resources/own/`, assembled into
/// an adblock-rust `Resource` array by `resources/own/build_resources.py`. See `resources/README.md`.
const SCRIPTLET_RESOURCES_JSON: &str = include_str!("../resources/own-resources.json");

/// Privileged scriptlets, conventionally named `trusted-*`, can change cookies, storage and DOM
/// content in ways that ordinary filter list rules must not be able to ask for. adblock-rust only
/// injects a resource when the permission mask of the list that contains the filter allows it. Our
/// lists are all parsed with an empty mask (`ParseOptions::default()`), so give every `trusted-*`
/// resource a permission bit that those lists do not have. The own library has no such resources
/// today; this keeps a future one from being injected by every list by accident.
const TRUSTED_SCRIPTLET_PERMISSION: u8 = 0b0000_0001;

fn scriptlet_resources() -> Vec<Resource> {
    let Ok(mut resources) = serde_json::from_str::<Vec<Resource>>(SCRIPTLET_RESOURCES_JSON) else {
        return Vec::new();
    };

    for resource in &mut resources {
        if resource.name.starts_with("trusted-") {
            resource.permission = PermissionMask::from_bits(TRUSTED_SCRIPTLET_PERMISSION);
        }
    }

    resources
}

#[repr(C)]
pub struct ContentBlockerString {
    data: *mut u8,
    length: usize,
}

pub struct ContentBlockerEngine {
    engine: adblock::engine::Engine,
    generic_selector_list_rules: GenericSelectorListRules,
}

#[derive(Default)]
struct GenericSelectorListRules {
    always_needed: HashSet<String>,
    by_class: HashMap<String, Vec<String>>,
    by_id: HashMap<String, Vec<String>>,
}

enum SelectorKey {
    Class(String),
    Id(String),
}

/// The bytes as a string, or none where they are not UTF-8.
fn as_str(bytes: ak::Span<'_, u8>) -> Option<&str> {
    std::str::from_utf8(bytes.as_slice()).ok()
}

fn string_to_ffi(string: String) -> ContentBlockerString {
    if string.is_empty() {
        return ContentBlockerString {
            data: std::ptr::null_mut(),
            length: 0,
        };
    }

    let bytes = Box::leak(string.into_bytes().into_boxed_slice());
    let data = bytes.as_mut_ptr();
    let length = bytes.len();

    ContentBlockerString { data, length }
}

fn for_each_selector_list_item(selector: &str, mut callback: impl FnMut(&str)) {
    let mut start = 0;
    let mut parenthesis_depth: u32 = 0;
    let mut bracket_depth: u32 = 0;
    let mut quote = None;
    let mut escaped = false;

    for (index, character) in selector.char_indices() {
        if escaped {
            escaped = false;
            continue;
        }

        if character == '\\' {
            escaped = true;
            continue;
        }

        if let Some(quote_character) = quote {
            if character == quote_character {
                quote = None;
            }
            continue;
        }

        match character {
            '"' | '\'' => quote = Some(character),
            '(' => parenthesis_depth += 1,
            ')' => parenthesis_depth = parenthesis_depth.saturating_sub(1),
            '[' => bracket_depth += 1,
            ']' => bracket_depth = bracket_depth.saturating_sub(1),
            ',' if parenthesis_depth == 0 && bracket_depth == 0 => {
                callback(&selector[start..index]);
                start = index + character.len_utf8();
            }
            _ => {}
        }
    }

    callback(&selector[start..]);
}

fn selector_key_from_start(selector: &str) -> Option<SelectorKey> {
    let selector = selector.trim_start();
    let marker = selector.chars().next()?;
    if marker != '.' && marker != '#' {
        return None;
    }

    let mut end = marker.len_utf8();
    for (offset, character) in selector[end..].char_indices() {
        if character == '\\' {
            return None;
        }
        if !character.is_alphanumeric() && character != '_' && character != '-' {
            break;
        }
        end = marker.len_utf8() + offset + character.len_utf8();
    }

    if end == marker.len_utf8() {
        return None;
    }

    let key = selector[marker.len_utf8()..end].to_string();
    match marker {
        '.' => Some(SelectorKey::Class(key)),
        '#' => Some(SelectorKey::Id(key)),
        _ => None,
    }
}

impl GenericSelectorListRules {
    fn from_rules(rules: &str) -> Self {
        let mut selector_list_rules = Self::default();

        for line in rules.lines() {
            let trimmed_line = line.trim();
            if trimmed_line.is_empty() || trimmed_line.starts_with('!') || trimmed_line.starts_with('[') {
                continue;
            }

            let Ok(filter) = adblock::filters::cosmetic::CosmeticFilter::parse(
                trimmed_line,
                false,
                adblock::resources::PermissionMask::default(),
            ) else {
                continue;
            };

            let generic_filter = if filter.has_hostname_constraint() {
                filter.hidden_generic_rule()
            } else {
                Some(filter)
            };

            let Some(generic_filter) = generic_filter else {
                continue;
            };
            let Some(selector) = generic_filter.plain_css_selector() else {
                continue;
            };
            selector_list_rules.add_selector(selector);
        }

        selector_list_rules
    }

    fn add_selector(&mut self, selector: &str) {
        let mut selector_list_item_count = 0;
        let mut has_unkeyable_item = false;
        let mut class_keys = HashSet::new();
        let mut id_keys = HashSet::new();
        for_each_selector_list_item(selector, |selector_list_item| {
            selector_list_item_count += 1;

            match selector_key_from_start(selector_list_item) {
                Some(SelectorKey::Class(class)) => {
                    class_keys.insert(class);
                }
                Some(SelectorKey::Id(id)) => {
                    id_keys.insert(id);
                }
                None => has_unkeyable_item = true,
            }
        });

        if selector_list_item_count < 2 {
            return;
        }

        let selector = selector.to_string();
        if has_unkeyable_item {
            self.always_needed.insert(selector);
            return;
        }

        for class in class_keys {
            self.by_class.entry(class).or_default().push(selector.clone());
        }
        for id in id_keys {
            self.by_id.entry(id).or_default().push(selector.clone());
        }
    }

    fn hidden_selectors(
        &self,
        classes: impl IntoIterator<Item = impl AsRef<str>>,
        ids: impl IntoIterator<Item = impl AsRef<str>>,
        exceptions: &HashSet<String>,
    ) -> Vec<String> {
        let mut selectors: Vec<_> = self
            .always_needed
            .iter()
            .filter(|selector| !exceptions.contains(*selector))
            .cloned()
            .collect();

        for class in classes {
            if let Some(class_selectors) = self.by_class.get(class.as_ref()) {
                selectors.extend(
                    class_selectors
                        .iter()
                        .filter(|selector| !exceptions.contains(*selector))
                        .cloned(),
                );
            }
        }

        for id in ids {
            if let Some(id_selectors) = self.by_id.get(id.as_ref()) {
                selectors.extend(
                    id_selectors
                        .iter()
                        .filter(|selector| !exceptions.contains(*selector))
                        .cloned(),
                );
            }
        }

        selectors
    }

    fn has_hidden_selectors_for_class_or_id(
        &self,
        classes: impl IntoIterator<Item = impl AsRef<str>>,
        ids: impl IntoIterator<Item = impl AsRef<str>>,
        exceptions: &HashSet<String>,
    ) -> bool {
        for class in classes {
            if let Some(class_selectors) = self.by_class.get(class.as_ref())
                && class_selectors.iter().any(|selector| !exceptions.contains(selector))
            {
                return true;
            }
        }

        for id in ids {
            if let Some(id_selectors) = self.by_id.get(id.as_ref())
                && id_selectors.iter().any(|selector| !exceptions.contains(selector))
            {
                return true;
            }
        }

        false
    }
}

fn cosmetic_css_for_url(engine: &ContentBlockerEngine, url: &str, classes: &[&str], ids: &[&str]) -> String {
    let resources = engine.engine.url_cosmetic_resources(url);
    let mut selectors = resources.hide_selectors;

    if !resources.generichide {
        selectors.extend(engine.engine.hidden_class_id_selectors(
            classes.iter().copied(),
            ids.iter().copied(),
            &resources.exceptions,
        ));
        selectors.extend(engine.generic_selector_list_rules.hidden_selectors(
            classes.iter().copied(),
            ids.iter().copied(),
            &resources.exceptions,
        ));
    }

    let mut selector_styles: Vec<_> = selectors
        .into_iter()
        .map(|selector| (selector, "display: none !important".to_string()))
        .collect();

    for action in resources.procedural_actions {
        let Ok(filter) = serde_json::from_str::<adblock::cosmetic_filter_cache::ProceduralOrActionFilter>(&action)
        else {
            continue;
        };
        if let Some((selector, style)) = filter.as_css() {
            selector_styles.push((selector, style));
        }
    }

    selector_styles.sort_unstable();
    selector_styles.dedup();

    let mut css = String::new();
    for (selector, style) in selector_styles {
        css.push_str(&selector);
        css.push_str(" { ");
        css.push_str(&style);
        if !style.trim_end().ends_with(';') {
            css.push(';');
        }
        css.push_str(" }\n");
    }
    css
}

fn has_generic_cosmetic_selectors_for_url(
    engine: &ContentBlockerEngine,
    url: &str,
    classes: &[&str],
    ids: &[&str],
) -> bool {
    let resources = engine.engine.url_cosmetic_resources(url);
    if resources.generichide {
        return false;
    }

    !engine
        .engine
        .hidden_class_id_selectors(classes.iter().copied(), ids.iter().copied(), &resources.exceptions)
        .is_empty()
        || engine.generic_selector_list_rules.has_hidden_selectors_for_class_or_id(
            classes.iter().copied(),
            ids.iter().copied(),
            &resources.exceptions,
        )
}

/// An engine for `rules`, which C++ frees with `rust_content_blocker_free`, or null where the rules are not UTF-8.
#[unsafe(no_mangle)]
pub extern "C" fn rust_content_blocker_create(rules: ak::Span<'_, u8>) -> *mut ContentBlockerEngine {
    abort_on_panic(|| {
        let Some(rules) = as_str(rules) else {
            return std::ptr::null_mut();
        };

        let mut filter_set = adblock::lists::FilterSet::new(false);
        filter_set.add_filter_list(rules.to_string(), adblock::lists::ParseOptions::default());
        let mut engine = adblock::engine::Engine::new_with_filter_set(filter_set);
        engine.use_resources(scriptlet_resources());
        let generic_selector_list_rules = GenericSelectorListRules::from_rules(rules);
        let engine = ContentBlockerEngine {
            engine,
            generic_selector_list_rules,
        };
        Box::into_raw(Box::new(engine))
    })
}

/// # Safety
/// - `engine` must be null or a valid pointer returned by `rust_content_blocker_create`
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rust_content_blocker_free(engine: *mut ContentBlockerEngine) {
    abort_on_panic(|| {
        if !engine.is_null() {
            drop(unsafe { Box::from_raw(engine) });
        }
    });
}

#[unsafe(no_mangle)]
pub extern "C" fn rust_content_blocker_matches(
    engine: Option<&ContentBlockerEngine>,
    url: ak::Span<'_, u8>,
    source_url: ak::Span<'_, u8>,
    request_type: ak::Span<'_, u8>,
) -> bool {
    abort_on_panic(|| {
        let Some(engine) = engine else {
            return false;
        };
        let Some(url) = as_str(url) else {
            return false;
        };
        let Some(source_url) = as_str(source_url) else {
            return false;
        };
        let Some(request_type) = as_str(request_type) else {
            return false;
        };

        // The content blocker interface does not currently provide the request method.
        let Ok(request) = adblock::request::Request::new(url, source_url, request_type, "") else {
            return false;
        };

        engine.engine.check_network_request(&request).should_block()
    })
}

/// C++ frees the returned string with `rust_content_blocker_free_string`.
#[unsafe(no_mangle)]
pub extern "C" fn rust_content_blocker_cosmetic_css(
    engine: Option<&ContentBlockerEngine>,
    url: ak::Span<'_, u8>,
    classes: ak::Span<'_, u8>,
    ids: ak::Span<'_, u8>,
) -> ContentBlockerString {
    abort_on_panic(|| {
        let Some(engine) = engine else {
            return string_to_ffi(String::new());
        };
        let Some(url) = as_str(url) else {
            return string_to_ffi(String::new());
        };
        let Some(classes) = as_str(classes) else {
            return string_to_ffi(String::new());
        };
        let Some(ids) = as_str(ids) else {
            return string_to_ffi(String::new());
        };

        let classes: Vec<_> = classes.lines().collect();
        let ids: Vec<_> = ids.lines().collect();
        string_to_ffi(cosmetic_css_for_url(engine, url, &classes, &ids))
    })
}

/// The scriptlet code that should run in `url`'s document before any of the document's own scripts,
/// or an empty string when no `##+js(...)` rule for `url` resolves to a resource.
///
/// The code is what `adblock::engine::Engine::url_cosmetic_resources(url).injected_script` produces:
/// the text of the scriptlets' dependencies followed by one invocation per matching rule, each
/// wrapped in `try { ... } catch ( e ) { }`. It is meant to be evaluated in the document's main world.
///
/// C++ frees the returned string with `rust_content_blocker_free_string`.
#[unsafe(no_mangle)]
pub extern "C" fn rust_content_blocker_injected_script(
    engine: Option<&ContentBlockerEngine>,
    url: ak::Span<'_, u8>,
) -> ContentBlockerString {
    abort_on_panic(|| {
        let Some(engine) = engine else {
            return string_to_ffi(String::new());
        };
        let Some(url) = as_str(url) else {
            return string_to_ffi(String::new());
        };

        string_to_ffi(engine.engine.url_cosmetic_resources(url).injected_script)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn rust_content_blocker_has_generic_cosmetic_selectors(
    engine: Option<&ContentBlockerEngine>,
    url: ak::Span<'_, u8>,
    classes: ak::Span<'_, u8>,
    ids: ak::Span<'_, u8>,
) -> bool {
    abort_on_panic(|| {
        let Some(engine) = engine else {
            return false;
        };
        let Some(url) = as_str(url) else {
            return false;
        };
        let Some(classes) = as_str(classes) else {
            return false;
        };
        let Some(ids) = as_str(ids) else {
            return false;
        };

        let classes: Vec<_> = classes.lines().collect();
        let ids: Vec<_> = ids.lines().collect();
        has_generic_cosmetic_selectors_for_url(engine, url, &classes, &ids)
    })
}

/// # Safety
/// - `data` and `length` must match a string returned by `rust_content_blocker_cosmetic_css`
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rust_content_blocker_free_string(data: *mut u8, length: usize) {
    abort_on_panic(|| {
        if !data.is_null() {
            drop(unsafe { Box::from_raw(std::ptr::slice_from_raw_parts_mut(data, length)) });
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    fn engine_for_rules(rules: &str) -> adblock::engine::Engine {
        let mut filter_set = adblock::lists::FilterSet::new(false);
        filter_set.add_filter_list(rules.to_string(), adblock::lists::ParseOptions::default());
        let mut engine = adblock::engine::Engine::new_with_filter_set(filter_set);
        engine.use_resources(scriptlet_resources());
        engine
    }

    fn injected_script(engine: &adblock::engine::Engine, url: &str) -> String {
        engine.url_cosmetic_resources(url).injected_script
    }

    #[test]
    fn own_scriptlet_is_injected_for_matching_host_only() {
        let engine = engine_for_rules("example.com##+js(set-constant, adblockTestValue, true)\n");

        let script = injected_script(&engine, "https://example.com/page");
        assert!(script.contains("var tlScriptletRuntime = "));
        assert!(script.contains("function tlSetConstant("));
        assert!(script.contains("try {\ntlSetConstant(\"adblockTestValue\", \"true\")\n} catch ( e ) { }"));

        assert!(injected_script(&engine, "https://other.example/page").is_empty());
    }

    #[test]
    fn runtime_helper_is_emitted_once_for_several_scriptlets() {
        let engine = engine_for_rules(
            "example.com##+js(set-constant, adblockTestValue, true)\nexample.com##+js(remove-cookie, adblock_state)\n",
        );
        let script = injected_script(&engine, "https://example.com/");
        assert_eq!(script.matches("var tlScriptletRuntime = ").count(), 1);
        assert!(script.contains("tlSetConstant(\"adblockTestValue\", \"true\")"));
        assert!(script.contains("tlRemoveCookie(\"adblock_state\")"));
    }

    #[test]
    fn scriptlet_exception_removes_injection() {
        let engine = engine_for_rules(
            "example.com##+js(set-constant, adblockTestValue, true)\nexample.com#@#+js(set-constant, adblockTestValue, true)\n",
        );
        assert!(injected_script(&engine, "https://example.com/").is_empty());
    }

    #[test]
    fn trusted_prefixed_resources_are_not_part_of_the_own_library() {
        let resources = scriptlet_resources();
        assert!(resources.iter().all(|resource| !resource.name.starts_with("trusted-")));

        // A rule asking for a privileged scriptlet is skipped instead of being injected.
        let engine = engine_for_rules("example.com##+js(trusted-set-cookie, adblockTestCookie, 1, 60)\n");
        assert!(injected_script(&engine, "https://example.com/").is_empty());
    }

    #[test]
    fn scriptlet_rules_do_not_replace_cosmetic_css() {
        let engine = engine_for_rules("example.com##.ad\nexample.com##+js(set-constant, adblockTestValue, true)\n");
        let resources = engine.url_cosmetic_resources("https://example.com/");
        assert!(resources.hide_selectors.contains(".ad"));
        assert!(resources.injected_script.contains("tlSetConstant("));
    }

    #[test]
    fn own_resource_library_is_loaded_without_permission_bits() {
        let resources = scriptlet_resources();
        // 22 scriptlets plus the tl-runtime.fn helper.
        assert_eq!(resources.len(), 23);
        let names: HashSet<&str> = resources.iter().map(|resource| resource.name.as_str()).collect();
        for expected in [
            "tl-runtime.fn",
            "set-constant.js",
            "set-cookie.js",
            "set-cookie-reload.js",
            "abort-current-script.js",
            "json-prune.js",
        ] {
            assert!(names.contains(expected), "missing resource {expected}");
        }
        // Every resource must be injectable by lists parsed with ParseOptions::default() (mask 0).
        assert!(resources.iter().all(|resource| resource.permission.to_bits() == 0));
        for resource in &resources {
            assert!(resource.aliases.iter().all(|alias| alias.ends_with(".js")));
            if resource.name.ends_with(".js") {
                assert_eq!(resource.dependencies, vec!["tl-runtime.fn".to_string()]);
            }
        }
    }

    #[test]
    fn interface_aliases_resolve_to_the_own_implementations() {
        let cases = [
            ("set", "Foo, true", "tlSetConstant(\"Foo\", \"true\")"),
            ("aopr", "foo.bar", "function tlAbortOnPropertyRead("),
            ("aopw", "fooBar", "function tlAbortOnPropertyWrite("),
            ("acs", "Math.floor, AdSense", "function tlAbortCurrentScript("),
            ("acis", "decodeURI, QS02", "function tlAbortCurrentScript("),
            (
                "abort-current-inline-script",
                "setTimeout, succeedscene.com",
                "function tlAbortCurrentScript(",
            ),
            ("aost", "Promise, loadAdvManager", "function tlAbortOnStackTrace("),
            ("aeld", "mouseup, sendClickEvent", "function tlAddEventListenerDefuser("),
            ("nostif", "tick", "function tlNoSetTimeoutIf("),
            ("no-fetch-if", "stella", "function tlPreventFetch("),
            ("ra", "class, div[style*=visibility], stay", "function tlRemoveAttr("),
            ("rc", "noscroll, body.noscroll", "function tlRemoveClass("),
            ("cookie-remover", "dns_cookie", "function tlRemoveCookie("),
        ];
        for (name, args, expected) in cases {
            let rule = format!("example.com##+js({name}, {args})\n");
            let engine = engine_for_rules(&rule);
            let script = injected_script(&engine, "https://example.com/");
            assert!(script.contains(expected), "{name} did not resolve to {expected}");
        }
    }

    #[test]
    fn every_own_scriptlet_name_resolves_with_arguments_from_real_lists() {
        // One realistic invocation per resource file, taken from the enabled filter lists.
        let cases: [(&str, &str); 22] = [
            ("abort-current-script", "$ , .height()"),
            ("abort-on-property-read", "pageVars.itemAc"),
            ("abort-on-property-write", "Ya"),
            ("abort-on-stack-trace", "Promise, loadAdvManager"),
            ("addEventListener-defuser", "DOMContentLoaded, AnalyticsMonitor"),
            ("adjust-setInterval", "countdown, *, 0.02"),
            ("adjust-setTimeout", "antyadb, 5000, 0.001"),
            ("json-prune", "direct rtbAuctionInfo"),
            ("no-setInterval-if", "fab"),
            ("no-setTimeout-if", "checkAds"),
            ("no-window-open-if", ""),
            ("no-xhr-if", "stella"),
            ("prevent-fetch", "www3.doubleclick.net"),
            ("remove-attr", "style, body"),
            ("remove-class", "noscroll, body.noscroll"),
            ("remove-cookie", "adblock_state"),
            ("set-attr", "iframe[data-cmp-src], src, [data-cmp-src]"),
            ("set-constant", "adblockTestValue, true"),
            ("set-cookie-reload", "accept_cookies, true"),
            ("set-cookie", "stcm.chatstyle-v1.consent.marketing, false"),
            ("set-local-storage-item", "hideCookie, 1"),
            ("set-session-storage-item", "acceptCookies, true"),
        ];
        for (name, args) in cases {
            let rule = if args.is_empty() {
                format!("example.com##+js({name})\n")
            } else {
                format!("example.com##+js({name}, {args})\n")
            };
            let engine = engine_for_rules(&rule);
            let script = injected_script(&engine, "https://example.com/");
            assert!(
                script.contains("var tlScriptletRuntime = "),
                "{name}: runtime helper missing from {script}"
            );
            assert!(script.contains("\ntry {\n"), "{name}: invocation missing from {script}");
        }
    }

    #[test]
    fn unknown_scriptlet_names_are_skipped_without_breaking_known_ones() {
        let engine = engine_for_rules(
            "example.com##+js(remove-node-text, script, foo)\nexample.com##+js(set-constant, adblockTestValue, true)\n",
        );
        let script = injected_script(&engine, "https://example.com/");
        assert!(!script.contains("remove-node-text"));
        assert!(script.contains("tlSetConstant(\"adblockTestValue\", \"true\")"));

        let only_unknown = engine_for_rules("example.com##+js(remove-node-text, script, foo)\n");
        assert!(injected_script(&only_unknown, "https://example.com/").is_empty());
    }
}
