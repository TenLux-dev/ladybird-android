/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/JsonObject.h>
#include <AK/Optional.h>
#include <AK/String.h>
#include <AK/StringView.h>
#include <AK/Vector.h>
#include <LibURL/URL.h>
#include <LibWebView/Export.h>

namespace WebView {

// B6a: Web App Manifest support for the browser chrome (PWA "Install app" / standalone mode).
//
// This module owns the data model, the JSON parser, URL resolution and icon selection of a
// Web App Manifest (https://www.w3.org/TR/appmanifest/). Discovery and fetching of the manifest
// are driven by the view (see WebViewImplementationNative on Android): the page fetches the
// <link rel="manifest"> document, and its raw JSON body is handed to parse_web_app_manifest()
// together with the manifest (response) URL and the document URL. Everything below is pure and
// host-testable; it does not touch the network.

struct WebAppManifestIconSize {
    int width { 0 };
    int height { 0 };
};

struct WebAppManifestIcon {
    URL::URL src;
    String type;        // Lower-cased MIME type as authored ("image/png"); may be empty.
    String sizes;       // The "sizes" member as authored (trimmed); may be empty.
    String purpose;     // The "purpose" member as authored (trimmed); may be empty.
    bool size_any { false }; // "sizes": "any" (scalable, e.g. SVG).
    Vector<WebAppManifestIconSize> parsed_sizes;
    bool purpose_any { false };
    bool purpose_maskable { false };
    bool purpose_monochrome { false };
};

enum class WebAppManifestDisplay : u8 {
    Browser,
    MinimalUI,
    Standalone,
    Fullscreen,
    WindowControlsOverlay,
    PictureInPicture,
};

WEBVIEW_API StringView web_app_manifest_display_to_string(WebAppManifestDisplay);

struct WEBVIEW_API WebAppManifest {
    URL::URL document_url;
    URL::URL manifest_url;

    String name;
    String short_name;
    String description;

    // start_url and scope are always resolved, absolute URLs: a missing or invalid member falls
    // back to the default the specification defines (the document URL / start_url's directory).
    URL::URL start_url;
    bool start_url_defaulted { false };
    URL::URL scope;
    bool scope_defaulted { false };

    WebAppManifestDisplay display { WebAppManifestDisplay::Browser };
    String display_raw; // The "display" member as authored (trimmed); may be empty.

    String theme_color;              // Normalized CSS color as authored (trimmed); may be empty.
    Optional<u32> theme_color_argb;  // Parsed 0xAARRGGBB, when the color could be parsed.
    String background_color;
    Optional<u32> background_color_argb;

    Vector<WebAppManifestIcon> icons;
    Vector<String> warnings; // Non-fatal problems met while parsing (wrong types, invalid members, ...).

    bool has_name() const { return !name.is_empty() || !short_name.is_empty(); }
    String display_name() const;
    bool start_url_is_same_origin_as_document() const;
    bool start_url_is_within_scope() const;

    // Manifest-level installability signal (name + same-origin start_url + non-browser display +
    // 192px and 512px icons). This is what the shell uses to decide whether a site offers a real
    // app install; it is NOT a full browser installability verdict (no service-worker check yet,
    // see B6c).
    bool is_installable() const;
    Vector<String> installability_blockers() const; // Unmet requirements; empty when installable.
};

enum class WebAppManifestState : u8 {
    Pending,     // A navigation started; the probe has not answered yet.
    None,        // The document has no usable <link rel="manifest">.
    Ok,          // A manifest was found, fetched and parsed.
    Error,       // Discovery/fetch/parse failed; see WebAppManifestUpdate::error.
    Unsupported, // The document URL cannot have a manifest (about:, data:, ...).
};

// The document state of the Web App Manifest of one page, as delivered to the browser chrome.
struct WEBVIEW_API WebAppManifestUpdate {
    WebAppManifestState state { WebAppManifestState::None };
    Optional<WebAppManifest> manifest;
    String error;  // Machine-readable error code for State::Error.
    String detail; // Optional human-readable detail.
    URL::URL document_url;
    URL::URL manifest_url; // Valid when the manifest URL is known (Ok / some Errors).
    bool has_manifest_url { false };

    static WebAppManifestUpdate pending(URL::URL const& document_url);
    static WebAppManifestUpdate none(URL::URL const& document_url);
    static WebAppManifestUpdate unsupported(URL::URL const& document_url);
    static WebAppManifestUpdate failed(URL::URL const& document_url, String code, String detail = {});

    // Bridge payload delivered to Kotlin (and returned by the getter). Stable JSON contract.
    JsonObject to_json() const;
    String to_json_string() const;
};

// Parses a manifest JSON body. `manifest_url` is the URL the body was fetched from (the final
// response URL, after redirects) and `document_url` is the page's URL; relative URLs inside the
// manifest (start_url, scope, icon src) are resolved against the manifest URL per the spec.
// Returns State::Ok with a manifest, or State::Error (invalid-json / not-an-object / too-large).
WEBVIEW_API WebAppManifestUpdate parse_web_app_manifest(StringView json_text, URL::URL const& manifest_url, URL::URL const& document_url);

// Interprets the JSON payload of the in-page discovery probe (see WebViewImplementationNative.cpp)
// and runs parse_web_app_manifest() on a successful fetch. Pure function: host-testable.
WEBVIEW_API WebAppManifestUpdate interpret_web_app_manifest_probe(StringView probe_json);

// Picks the best icon for a target size. A purpose match is required only when maskable_only is
// true. Exact size wins; otherwise the smallest icon that still covers the requested size; smaller
// icons are used only when nothing large enough exists; "sizes": "any" counts as scalable and wins.
WEBVIEW_API Optional<WebAppManifestIcon const*> select_web_app_manifest_icon(WebAppManifest const&, int preferred_size, bool maskable_only = false);

// JSON shape of one icon as exposed to the shell.
WEBVIEW_API JsonObject web_app_manifest_icon_to_json(WebAppManifestIcon const&);

}
