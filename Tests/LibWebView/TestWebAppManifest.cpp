/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <AK/JsonArray.h>
#include <AK/JsonObject.h>
#include <AK/JsonValue.h>
#include <LibTest/TestCase.h>
#include <LibURL/Parser.h>
#include <LibURL/URL.h>
#include <LibWebView/WebAppManifest.h>

// Pure unit tests for B6a: Web App Manifest parsing, URL resolution, icon selection,
// installability heuristics and the bridge JSON contract (LibWebView/WebAppManifest.{h,cpp}).
// No network, no application instance; everything here runs under the host TestLibWebView suite.

static URL::URL must_url(StringView text)
{
    auto parsed = URL::Parser::basic_parse(text);
    VERIFY(parsed.has_value());
    return parsed.release_value();
}

static WebView::WebAppManifestUpdate parse(StringView json, StringView manifest_url, StringView document_url)
{
    return WebView::parse_web_app_manifest(json, must_url(manifest_url), must_url(document_url));
}

static WebView::WebAppManifest const& must_manifest(WebView::WebAppManifestUpdate const& update)
{
    VERIFY(update.state == WebView::WebAppManifestState::Ok);
    VERIFY(update.manifest.has_value());
    return *update.manifest;
}

static bool has_warning(WebView::WebAppManifest const& manifest, StringView needle)
{
    for (auto const& warning : manifest.warnings) {
        if (warning.bytes_as_string_view().contains(needle))
            return true;
    }
    return false;
}

static bool has_blocker(WebView::WebAppManifest const& manifest, StringView blocker)
{
    for (auto const& entry : manifest.installability_blockers()) {
        if (entry == blocker)
            return true;
    }
    return false;
}

static String const& icon_src(JsonObject const& object, StringView key)
{
    auto const& value = object.get(key);
    VERIFY(value.has_value());
    VERIFY(value->is_object());
    auto const& src = value->as_object().get("src"sv);
    VERIFY(src.has_value());
    VERIFY(src->is_string());
    return src->as_string();
}

static bool json_member_is_null(JsonObject const& object, StringView key)
{
    auto const& value = object.get(key);
    VERIFY(value.has_value());
    return value->is_null();
}

TEST_CASE(basic_manifest_parsing_and_url_resolution)
{
    auto const json = R"JSON({
        "name": "Example App",
        "short_name": "ExApp",
        "description": "An example application",
        "start_url": "./start.html?source=pwa",
        "scope": "/static/",
        "display": "standalone",
        "theme_color": "#0f172a",
        "background_color": "#ffffff",
        "icons": [
            { "src": "icons/icon-192.png", "sizes": "192x192", "type": "image/png", "purpose": "any" },
            { "src": "/icons/icon-512.png", "sizes": "512x512", "type": "image/png", "purpose": "any" },
            { "src": "icons/icon-maskable-512.png", "sizes": "512x512", "type": "image/png", "purpose": "maskable" }
        ]
    })JSON"sv;

    // The manifest lives in /static/, so relative URLs resolve against the manifest URL, not the document.
    auto update = parse(json, "https://app.example.com/static/manifest.json"sv, "https://app.example.com/app/home?x=1#frag"sv);
    auto const& manifest = must_manifest(update);

    EXPECT_EQ(manifest.name, "Example App"_string);
    EXPECT_EQ(manifest.short_name, "ExApp"_string);
    EXPECT_EQ(manifest.description, "An example application"_string);
    EXPECT_EQ(manifest.display_name(), "Example App"_string);

    EXPECT_EQ(manifest.document_url.serialize(), "https://app.example.com/app/home?x=1#frag"_string);
    EXPECT_EQ(manifest.manifest_url.serialize(), "https://app.example.com/static/manifest.json"_string);
    EXPECT_EQ(manifest.start_url.serialize(), "https://app.example.com/static/start.html?source=pwa"_string);
    EXPECT(!manifest.start_url_defaulted);
    EXPECT_EQ(manifest.scope.serialize(), "https://app.example.com/static/"_string);
    EXPECT(!manifest.scope_defaulted);

    EXPECT_EQ(manifest.display, WebView::WebAppManifestDisplay::Standalone);
    EXPECT_EQ(manifest.display_raw, "standalone"_string);
    EXPECT_EQ(WebView::web_app_manifest_display_to_string(manifest.display), "standalone"sv);

    EXPECT_EQ(manifest.theme_color, "#0f172a"_string);
    VERIFY(manifest.theme_color_argb.has_value());
    EXPECT_EQ(*manifest.theme_color_argb, 0xFF0F172Au);
    EXPECT_EQ(manifest.background_color, "#ffffff"_string);
    VERIFY(manifest.background_color_argb.has_value());
    EXPECT_EQ(*manifest.background_color_argb, 0xFFFFFFFFu);

    VERIFY(manifest.icons.size() == 3);
    EXPECT_EQ(manifest.icons[0].src.serialize(), "https://app.example.com/static/icons/icon-192.png"_string);
    EXPECT_EQ(manifest.icons[1].src.serialize(), "https://app.example.com/icons/icon-512.png"_string);
    EXPECT_EQ(manifest.icons[2].src.serialize(), "https://app.example.com/static/icons/icon-maskable-512.png"_string);
    VERIFY(manifest.icons[0].parsed_sizes.size() == 1);
    EXPECT_EQ(manifest.icons[0].parsed_sizes[0].width, 192);
    EXPECT_EQ(manifest.icons[0].parsed_sizes[0].height, 192);
    EXPECT_EQ(manifest.icons[0].type, "image/png"_string);
    EXPECT(manifest.icons[0].purpose_any);
    EXPECT(!manifest.icons[0].purpose_maskable);
    EXPECT(!manifest.icons[2].purpose_any);
    EXPECT(manifest.icons[2].purpose_maskable);

    EXPECT(manifest.warnings.is_empty());
    EXPECT(manifest.is_installable());
    EXPECT(manifest.installability_blockers().is_empty());

    // Bridge JSON contract.
    auto const object = update.to_json();
    EXPECT_EQ(object.get("state"sv)->as_string(), "ok"_string);
    EXPECT_EQ(object.get("name"sv)->as_string(), "Example App"_string);
    EXPECT_EQ(object.get("short_name"sv)->as_string(), "ExApp"_string);
    EXPECT_EQ(object.get("display"sv)->as_string(), "standalone"_string);
    EXPECT_EQ(object.get("start_url"sv)->as_string(), "https://app.example.com/static/start.html?source=pwa"_string);
    EXPECT_EQ(object.get("scope"sv)->as_string(), "https://app.example.com/static/"_string);
    EXPECT_EQ(object.get("manifest_url"sv)->as_string(), "https://app.example.com/static/manifest.json"_string);
    EXPECT_EQ(object.get("document_url"sv)->as_string(), "https://app.example.com/app/home?x=1#frag"_string);
    EXPECT_EQ(object.get("theme_color"sv)->as_string(), "#0f172a"_string);
    EXPECT_EQ(object.get("theme_color_argb"sv)->get_i64(), static_cast<i64>(static_cast<i32>(0xFF0F172Au)));
    EXPECT_EQ(object.get("background_color_argb"sv)->get_i64(), static_cast<i64>(static_cast<i32>(0xFFFFFFFFu)));
    EXPECT(object.get("installable"sv)->as_bool());
    EXPECT(object.get("installability_blockers"sv)->as_array().is_empty());
    EXPECT(object.get("warnings"sv)->as_array().is_empty());
    EXPECT_EQ(object.get("icon_192"sv)->as_object().get("src"sv)->as_string(), "https://app.example.com/static/icons/icon-192.png"_string);
    EXPECT_EQ(object.get("icon_512"sv)->as_object().get("src"sv)->as_string(), "https://app.example.com/icons/icon-512.png"_string);
    EXPECT_EQ(object.get("best_icon"sv)->as_object().get("src"sv)->as_string(), "https://app.example.com/icons/icon-512.png"_string);
    EXPECT_EQ(object.get("maskable_icon_512"sv)->as_object().get("src"sv)->as_string(), "https://app.example.com/static/icons/icon-maskable-512.png"_string);
    EXPECT_EQ(object.get("best_maskable_icon"sv)->as_object().get("src"sv)->as_string(), "https://app.example.com/static/icons/icon-maskable-512.png"_string);
    EXPECT(object.get("icons"sv)->is_array());
    VERIFY(object.get("icons"sv)->as_array().size() == 3);
    auto const& first_icon = object.get("icons"sv)->as_array().at(0).as_object();
    EXPECT_EQ(first_icon.get("sizes"sv)->as_string(), "192x192"_string);
    EXPECT_EQ(first_icon.get("purpose"sv)->as_string(), "any"_string);
    EXPECT(first_icon.get("purpose_any"sv)->as_bool());
    EXPECT(first_icon.get("purpose_maskable"sv)->as_bool() == false);
    EXPECT_EQ(first_icon.get("type"sv)->as_string(), "image/png"_string);
    EXPECT_EQ(first_icon.get("src"sv)->as_string(), "https://app.example.com/static/icons/icon-192.png"_string);
    auto const& sizes_parsed = first_icon.get("sizes_parsed"sv)->as_array();
    VERIFY(sizes_parsed.size() == 1);
    EXPECT_EQ(sizes_parsed.at(0).as_array().at(0).get_int(), 192);
    EXPECT_EQ(sizes_parsed.at(0).as_array().at(1).get_int(), 192);
}

TEST_CASE(defaults_when_members_are_missing)
{
    auto update = parse("{}"sv, "https://site.test/manifest.webmanifest"sv, "https://site.test/page/sub.html?q=1#frag"sv);
    auto const& manifest = must_manifest(update);

    EXPECT(manifest.name.is_empty());
    EXPECT(manifest.short_name.is_empty());
    EXPECT_EQ(manifest.display_name(), ""_string);
    EXPECT_EQ(manifest.start_url.serialize(), "https://site.test/page/sub.html?q=1#frag"_string);
    EXPECT(manifest.start_url_defaulted);
    // Default scope: start_url with its last path segment removed.
    EXPECT_EQ(manifest.scope.serialize(), "https://site.test/page/"_string);
    EXPECT(manifest.scope_defaulted);
    EXPECT_EQ(manifest.display, WebView::WebAppManifestDisplay::Browser);
    EXPECT(manifest.display_raw.is_empty());
    EXPECT(manifest.theme_color.is_empty());
    EXPECT(!manifest.theme_color_argb.has_value());
    EXPECT(manifest.icons.is_empty());
    EXPECT(manifest.warnings.is_empty());

    EXPECT(!manifest.is_installable());
    EXPECT(has_blocker(manifest, "name"sv));
    EXPECT(has_blocker(manifest, "display"sv));
    EXPECT(has_blocker(manifest, "icon-192"sv));
    EXPECT(has_blocker(manifest, "icon-512"sv));
    // start_url defaulted to the document URL, which is same-origin.
    EXPECT(!has_blocker(manifest, "start_url-origin"sv));
    VERIFY(manifest.installability_blockers().size() == 4);

    auto const object = update.to_json();
    EXPECT_EQ(object.get("state"sv)->as_string(), "ok"_string);
    EXPECT_EQ(object.get("start_url_defaulted"sv)->as_bool(), true);
    EXPECT_EQ(object.get("scope_defaulted"sv)->as_bool(), true);
    EXPECT_EQ(object.get("display"sv)->as_string(), "browser"_string);
    EXPECT_EQ(object.get("installable"sv)->as_bool(), false);
    EXPECT(json_member_is_null(object, "icon_192"sv));
    EXPECT(json_member_is_null(object, "icon_512"sv));
    EXPECT(json_member_is_null(object, "best_icon"sv));
    EXPECT(json_member_is_null(object, "best_maskable_icon"sv));
    EXPECT(json_member_is_null(object, "maskable_icon_192"sv));
    EXPECT(!object.has("theme_color_argb"sv));
    EXPECT(!object.has("error"sv));
}

TEST_CASE(default_scope_is_the_directory_of_start_url)
{
    // Manifest at the site root, start_url without a file name: the scope is the root.
    auto root = must_manifest(parse(R"({"start_url": "/"})"sv, "https://a.test/manifest.json"sv, "https://a.test/x/y.html"sv));
    EXPECT_EQ(root.start_url.serialize(), "https://a.test/"_string);
    EXPECT_EQ(root.scope.serialize(), "https://a.test/"_string);
    EXPECT(root.scope_defaulted);

    // Without start_url the document URL is used, including its directory.
    auto from_document = must_manifest(parse(R"({})"sv, "https://a.test/static/manifest.json"sv, "https://a.test/app/index.html#section"sv));
    EXPECT_EQ(from_document.start_url.serialize(), "https://a.test/app/index.html#section"_string);
    EXPECT_EQ(from_document.scope.serialize(), "https://a.test/app/"_string);

    // Query and fragment do not leak into the default scope.
    auto with_query = must_manifest(parse(R"({"start_url": "./page.html?x=1#frag"})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(with_query.start_url.serialize(), "https://a.test/page.html?x=1#frag"_string);
    EXPECT_EQ(with_query.scope.serialize(), "https://a.test/"_string);
}

TEST_CASE(scope_must_be_same_origin_and_contain_start_url)
{
    // A scope that does not contain start_url falls back to the default scope and warns.
    auto outside = must_manifest(parse(R"({"start_url": "/app/page.html", "scope": "/other/"})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(outside.start_url.serialize(), "https://a.test/app/page.html"_string);
    EXPECT_EQ(outside.scope.serialize(), "https://a.test/app/"_string);
    EXPECT(outside.scope_defaulted);
    EXPECT(has_warning(outside, "scope"sv));

    // A scope that is a path prefix of start_url is accepted, with or without a trailing slash.
    auto contained = must_manifest(parse(R"({"start_url": "/app/sub/page.html", "scope": "/app/"})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(contained.scope.serialize(), "https://a.test/app/"_string);
    EXPECT(!contained.scope_defaulted);
    auto prefix = must_manifest(parse(R"({"start_url": "/application/page.html", "scope": "/app"})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(prefix.scope.serialize(), "https://a.test/app"_string);
    EXPECT(!prefix.scope_defaulted);

    // Cross-origin scope is rejected.
    auto cross_origin = must_manifest(parse(R"({"start_url": "/app/", "scope": "https://evil.test/app/"})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(cross_origin.scope.serialize(), "https://a.test/app/"_string);
    EXPECT(cross_origin.scope_defaulted);

    // Relative scope resolves against the manifest URL.
    auto relative = must_manifest(parse(R"({"start_url": "/b/c.html", "scope": "../b/"})"sv, "https://a.test/manifests/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(relative.start_url.serialize(), "https://a.test/b/c.html"_string);
    EXPECT_EQ(relative.scope.serialize(), "https://a.test/b/"_string);
    EXPECT(!relative.scope_defaulted);

    // Wrong type / unparseable scope → default + warning.
    auto wrong_type = must_manifest(parse(R"({"start_url": "/app/page.html", "scope": 42})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(wrong_type.scope.serialize(), "https://a.test/app/"_string);
    EXPECT(wrong_type.scope_defaulted);
    EXPECT(has_warning(wrong_type, "scope"sv));
    EXPECT(wrong_type.start_url_is_within_scope());
}

TEST_CASE(start_url_rules)
{
    // start_url is relative to the manifest URL, not the document URL.
    auto relative = must_manifest(parse(R"({"start_url": "page.html"})"sv, "https://a.test/assets/manifest.json"sv, "https://a.test/docs/index.html"sv));
    EXPECT_EQ(relative.start_url.serialize(), "https://a.test/assets/page.html"_string);
    EXPECT(!relative.start_url_defaulted);
    EXPECT_EQ(relative.scope.serialize(), "https://a.test/assets/"_string);
    EXPECT(relative.start_url_is_within_scope());

    // Cross-origin start_url is honored as written, but the manifest is not installable.
    auto cross_origin = must_manifest(parse(R"({"name": "X", "start_url": "https://other.test/app/"})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(cross_origin.start_url.serialize(), "https://other.test/app/"_string);
    EXPECT(!cross_origin.start_url_defaulted);
    EXPECT(!cross_origin.start_url_is_same_origin_as_document());
    EXPECT(has_blocker(cross_origin, "start_url-origin"sv));
    EXPECT(!cross_origin.is_installable());

    // Invalid types / values fall back to the document URL with a warning.
    auto missing = must_manifest(parse(R"({"name": "X"})"sv, "https://a.test/manifest.json"sv, "https://a.test/doc.html"sv));
    EXPECT_EQ(missing.start_url.serialize(), "https://a.test/doc.html"_string);
    EXPECT(missing.start_url_defaulted);
    EXPECT(missing.warnings.is_empty());

    auto wrong_type = must_manifest(parse(R"({"name": "X", "start_url": 12})"sv, "https://a.test/manifest.json"sv, "https://a.test/doc.html"sv));
    EXPECT_EQ(wrong_type.start_url.serialize(), "https://a.test/doc.html"_string);
    EXPECT(wrong_type.start_url_defaulted);
    EXPECT(has_warning(wrong_type, "start_url"sv));

    auto empty = must_manifest(parse(R"({"start_url": "   "})"sv, "https://a.test/manifest.json"sv, "https://a.test/doc.html"sv));
    EXPECT_EQ(empty.start_url.serialize(), "https://a.test/doc.html"_string);
    EXPECT(empty.start_url_defaulted);
    EXPECT(has_warning(empty, "start_url"sv));

    // Unresolvable start_url (bad IPv6 host) falls back as well.
    auto unresolvable = must_manifest(parse(R"({"start_url": "http://[::1"})"sv, "https://a.test/manifest.json"sv, "https://a.test/doc.html"sv));
    EXPECT_EQ(unresolvable.start_url.serialize(), "https://a.test/doc.html"_string);
    EXPECT(unresolvable.start_url_defaulted);
    EXPECT(has_warning(unresolvable, "start_url"sv));
}

TEST_CASE(display_mode_values)
{
    struct Case {
        StringView input;
        WebView::WebAppManifestDisplay expected;
        bool warns;
    };
    Case const cases[] = {
        { "browser"sv, WebView::WebAppManifestDisplay::Browser, false },
        { "minimal-ui"sv, WebView::WebAppManifestDisplay::MinimalUI, false },
        { "standalone"sv, WebView::WebAppManifestDisplay::Standalone, false },
        { "fullscreen"sv, WebView::WebAppManifestDisplay::Fullscreen, false },
        { "window-controls-overlay"sv, WebView::WebAppManifestDisplay::WindowControlsOverlay, false },
        { "picture-in-picture"sv, WebView::WebAppManifestDisplay::PictureInPicture, false },
        { "  STANDALONE  "sv, WebView::WebAppManifestDisplay::Standalone, false },
        { "kiosk"sv, WebView::WebAppManifestDisplay::Browser, true },
        { ""sv, WebView::WebAppManifestDisplay::Browser, false },
    };
    for (auto const& test_case : cases) {
        auto json = MUST(String::formatted(R"({{"display": "{}"}})", test_case.input));
        auto manifest = must_manifest(parse(json, "https://a.test/manifest.json"sv, "https://a.test/"sv));
        EXPECT_EQ(manifest.display, test_case.expected);
        EXPECT_EQ(has_warning(manifest, "display"sv), test_case.warns);
    }

    // display_raw keeps the authored value, trimmed.
    EXPECT_EQ(must_manifest(parse(R"({"display": "  STANDALONE  "})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv)).display_raw, "STANDALONE"_string);
    EXPECT_EQ(must_manifest(parse(R"({"display": "kiosk"})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv)).display_raw, "kiosk"_string);
    EXPECT_EQ(must_manifest(parse(R"({"name": "no display"})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv)).display_raw, ""_string);

    EXPECT_EQ(WebView::web_app_manifest_display_to_string(WebView::WebAppManifestDisplay::Browser), "browser"sv);
    EXPECT_EQ(WebView::web_app_manifest_display_to_string(WebView::WebAppManifestDisplay::MinimalUI), "minimal-ui"sv);
    EXPECT_EQ(WebView::web_app_manifest_display_to_string(WebView::WebAppManifestDisplay::Standalone), "standalone"sv);
    EXPECT_EQ(WebView::web_app_manifest_display_to_string(WebView::WebAppManifestDisplay::Fullscreen), "fullscreen"sv);
    EXPECT_EQ(WebView::web_app_manifest_display_to_string(WebView::WebAppManifestDisplay::WindowControlsOverlay), "window-controls-overlay"sv);
    EXPECT_EQ(WebView::web_app_manifest_display_to_string(WebView::WebAppManifestDisplay::PictureInPicture), "picture-in-picture"sv);

    auto wrong_type = must_manifest(parse(R"({"display": ["standalone"]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(wrong_type.display, WebView::WebAppManifestDisplay::Browser);
    EXPECT(wrong_type.display_raw.is_empty());
    EXPECT(has_warning(wrong_type, "display"sv));
}

TEST_CASE(color_parsing)
{
    auto manifest = must_manifest(parse(R"({"theme_color": "#abc", "background_color": "  #11223344  "})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(manifest.theme_color, "#abc"_string);
    VERIFY(manifest.theme_color_argb.has_value());
    EXPECT_EQ(*manifest.theme_color_argb, 0xFFAABBCCu);
    EXPECT_EQ(manifest.background_color, "#11223344"_string);
    VERIFY(manifest.background_color_argb.has_value());
    EXPECT_EQ(*manifest.background_color_argb, 0x44112233u);

    auto short_alpha = must_manifest(parse(R"({"theme_color": "#abcd"})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    VERIFY(short_alpha.theme_color_argb.has_value());
    EXPECT_EQ(*short_alpha.theme_color_argb, 0xDDAABBCCu);

    auto rgb = must_manifest(parse(R"JSON({"theme_color": "rgb(255, 0, 128)"})JSON"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    VERIFY(rgb.theme_color_argb.has_value());
    EXPECT_EQ(*rgb.theme_color_argb, 0xFFFF0080u);

    auto rgba = must_manifest(parse(R"JSON({"theme_color": "rgba(255, 0, 128, 0.5)"})JSON"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    VERIFY(rgba.theme_color_argb.has_value());
    EXPECT_EQ(*rgba.theme_color_argb, 0x80FF0080u);

    auto space_rgb = must_manifest(parse(R"JSON({"background_color": "rgb(100% 0% 0%)"})JSON"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    VERIFY(space_rgb.background_color_argb.has_value());
    EXPECT_EQ(*space_rgb.background_color_argb, 0xFFFF0000u);

    auto named = must_manifest(parse(R"({"theme_color": "RebeccaPurple", "background_color": "white"})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    VERIFY(named.theme_color_argb.has_value());
    EXPECT_EQ(*named.theme_color_argb, 0xFF663399u);
    VERIFY(named.background_color_argb.has_value());
    EXPECT_EQ(*named.background_color_argb, 0xFFFFFFFFu);

    // Invalid or unsupported colors are dropped (the member is ignored per spec) with a warning.
    auto invalid = must_manifest(parse(R"({"theme_color": "not-a-color", "background_color": 17})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(invalid.theme_color.is_empty());
    EXPECT(!invalid.theme_color_argb.has_value());
    EXPECT(invalid.background_color.is_empty());
    EXPECT(!invalid.background_color_argb.has_value());
    EXPECT(has_warning(invalid, "theme_color"sv));
    EXPECT(has_warning(invalid, "background_color"sv));

    auto empty = must_manifest(parse(R"({"theme_color": "  "})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(empty.theme_color.is_empty());
    EXPECT(!empty.theme_color_argb.has_value());
    EXPECT(has_warning(empty, "theme_color"sv));
}

TEST_CASE(icons_parsing)
{
    auto const json = R"JSON({
        "icons": [
            { "src": "multi.png", "sizes": "48x48 72x72 96X96 144x144 192x192 512x512", "type": "IMAGE/PNG", "purpose": "any maskable" },
            { "src": "vector.svg", "sizes": "any", "type": "image/svg+xml" },
            { "src": "mono.png", "sizes": "96x96", "purpose": "monochrome" },
            { "src": "bogus-sizes.png", "sizes": "0x0 -1x5 abc 999999x999999 32x32" },
            { "src": "" },
            { "sizes": "64x64" },
            { "src": 7, "sizes": "64x64" },
            "not an object",
            { "src": "http://[::1", "sizes": "32x32" },
            { "src": "last.png", "sizes": "64x64", "purpose": "bogus" }
        ]
    })JSON"sv;
    auto manifest = must_manifest(parse(json, "https://a.test/assets/manifest.json"sv, "https://a.test/"sv));

    VERIFY(manifest.icons.size() == 5);
    EXPECT_EQ(manifest.icons[0].src.serialize(), "https://a.test/assets/multi.png"_string);
    EXPECT_EQ(manifest.icons[0].type, "image/png"_string);
    EXPECT(manifest.icons[0].purpose_any);
    EXPECT(manifest.icons[0].purpose_maskable);
    EXPECT(!manifest.icons[0].purpose_monochrome);
    EXPECT(!manifest.icons[0].size_any);
    EXPECT_EQ(manifest.icons[0].purpose, "any maskable"_string);
    EXPECT_EQ(manifest.icons[0].sizes, "48x48 72x72 96X96 144x144 192x192 512x512"_string);
    VERIFY(manifest.icons[0].parsed_sizes.size() == 6);
    EXPECT_EQ(manifest.icons[0].parsed_sizes[0].width, 48);
    EXPECT_EQ(manifest.icons[0].parsed_sizes[2].width, 96);
    EXPECT_EQ(manifest.icons[0].parsed_sizes[5].width, 512);
    EXPECT_EQ(manifest.icons[0].parsed_sizes[5].height, 512);

    EXPECT_EQ(manifest.icons[1].src.serialize(), "https://a.test/assets/vector.svg"_string);
    EXPECT(manifest.icons[1].size_any);
    EXPECT(manifest.icons[1].parsed_sizes.is_empty());
    EXPECT(manifest.icons[1].purpose_any);
    EXPECT(manifest.icons[1].purpose.is_empty());

    EXPECT(manifest.icons[2].purpose_monochrome);
    EXPECT(!manifest.icons[2].purpose_any);
    EXPECT(!manifest.icons[2].purpose_maskable);

    // "bogus-sizes.png": only the valid 32x32 token is kept.
    VERIFY(manifest.icons[3].parsed_sizes.size() == 1);
    EXPECT_EQ(manifest.icons[3].parsed_sizes[0].width, 32);
    EXPECT_EQ(manifest.icons[3].parsed_sizes[0].height, 32);

    // Unknown purpose keywords fall back to "any".
    EXPECT(manifest.icons[4].purpose_any);
    EXPECT_EQ(manifest.icons[4].src.serialize(), "https://a.test/assets/last.png"_string);

    // Entries without a usable src are skipped, each with a warning; bad types warn too.
    EXPECT(has_warning(manifest, "empty src"sv));
    EXPECT(has_warning(manifest, "without a string src"sv));
    EXPECT(has_warning(manifest, "cannot resolve src"sv));
    EXPECT(has_warning(manifest, "not an object"sv));

    // Not an array: ignored with a warning, no icons.
    auto not_array = must_manifest(parse(R"({"icons": {"src": "a.png"}})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(not_array.icons.is_empty());
    EXPECT(has_warning(not_array, "icons is not an array"sv));

    // A non-string sizes member is warned about but does not drop the icon.
    auto weird_sizes = must_manifest(parse(R"({"icons": [{"src": "a.png", "sizes": 192}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    VERIFY(weird_sizes.icons.size() == 1);
    EXPECT(weird_sizes.icons[0].parsed_sizes.is_empty());
    EXPECT(has_warning(weird_sizes, "sizes is not a string"sv));
}

TEST_CASE(icon_selection)
{
    auto manifest = must_manifest(parse(R"JSON({
        "icons": [
            { "src": "i96.png", "sizes": "96x96", "type": "image/png", "purpose": "any" },
            { "src": "i192.png", "sizes": "192x192", "type": "image/png", "purpose": "any" },
            { "src": "i512.png", "sizes": "512x512", "type": "image/png", "purpose": "any" },
            { "src": "m192.png", "sizes": "192x192", "type": "image/png", "purpose": "maskable" },
            { "src": "m512.png", "sizes": "512x512", "type": "image/png", "purpose": "maskable" },
            { "src": "vector.svg", "sizes": "any", "type": "image/svg+xml", "purpose": "any" }
        ]
    })JSON"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));

    auto pick = [&](int size, bool maskable) -> String {
        auto selected = WebView::select_web_app_manifest_icon(manifest, size, maskable);
        VERIFY(selected.has_value());
        return (*selected)->src.serialize();
    };

    // Exact matches win over scalable and larger icons.
    EXPECT_EQ(pick(192, false), "https://a.test/i192.png"_string);
    EXPECT_EQ(pick(512, false), "https://a.test/i512.png"_string);
    EXPECT_EQ(pick(96, false), "https://a.test/i96.png"_string);
    // With no exact size, the scalable "any" icon beats non-exact rasters (it is usable at any size).
    EXPECT_EQ(pick(256, false), "https://a.test/vector.svg"_string);
    EXPECT_EQ(pick(128, false), "https://a.test/vector.svg"_string);
    EXPECT_EQ(pick(1024, false), "https://a.test/vector.svg"_string);
    // Maskable-only selections ignore the "any" icons (so the rasters are used here).
    EXPECT_EQ(pick(192, true), "https://a.test/m192.png"_string);
    EXPECT_EQ(pick(512, true), "https://a.test/m512.png"_string);
    EXPECT_EQ(pick(256, true), "https://a.test/m512.png"_string);

    // Raster-only manifest: no exact size -> the smallest icon that still covers the request.
    auto raster = must_manifest(parse(R"JSON({
        "icons": [
            { "src": "r96.png", "sizes": "96x96", "type": "image/png" },
            { "src": "r192.png", "sizes": "192x192", "type": "image/png" },
            { "src": "r512.png", "sizes": "512x512", "type": "image/png" }
        ]
    })JSON"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    auto pick_raster = [&](int size) -> String {
        auto selected = WebView::select_web_app_manifest_icon(raster, size, false);
        VERIFY(selected.has_value());
        return (*selected)->src.serialize();
    };
    EXPECT_EQ(pick_raster(192), "https://a.test/r192.png"_string);
    EXPECT_EQ(pick_raster(256), "https://a.test/r512.png"_string);
    EXPECT_EQ(pick_raster(128), "https://a.test/r192.png"_string);
    // Larger than anything available: the largest icon.
    EXPECT_EQ(pick_raster(1024), "https://a.test/r512.png"_string);
    // Smaller than anything available: the smallest icon (least upscaling).
    EXPECT_EQ(pick_raster(64), "https://a.test/r96.png"_string);

    // Only small icons: the largest one is still returned as a last resort.
    auto small = must_manifest(parse(R"({"icons": [{"src": "s48.png", "sizes": "48x48"}, {"src": "s72.png", "sizes": "72x72"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    auto picked_small = WebView::select_web_app_manifest_icon(small, 512, false);
    VERIFY(picked_small.has_value());
    EXPECT_EQ((*picked_small)->src.serialize(), "https://a.test/s72.png"_string);
    // No maskable icon at all.
    EXPECT(!WebView::select_web_app_manifest_icon(small, 512, true).has_value());
    // No icons at all.
    auto empty = must_manifest(parse("{}"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(!WebView::select_web_app_manifest_icon(empty, 192, false).has_value());

    // An "any"-sized SVG is usable for any target, but an exact raster icon is preferred.
    auto svg_only = must_manifest(parse(R"({"name": "Vector", "display": "standalone", "icons": [{"src": "v.svg", "sizes": "any", "type": "image/svg+xml"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    auto picked_svg = WebView::select_web_app_manifest_icon(svg_only, 512, false);
    VERIFY(picked_svg.has_value());
    EXPECT_EQ((*picked_svg)->src.serialize(), "https://a.test/v.svg"_string);
    EXPECT(svg_only.is_installable()); // an "any" icon covers 192 and 512

    // Icons with no valid size are still returned when nothing else exists.
    auto unsized = must_manifest(parse(R"({"icons": [{"src": "u.png"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    auto picked_unsized = WebView::select_web_app_manifest_icon(unsized, 192, false);
    VERIFY(picked_unsized.has_value());
    EXPECT_EQ((*picked_unsized)->src.serialize(), "https://a.test/u.png"_string);
    EXPECT(!unsized.is_installable());
}

TEST_CASE(installability_rules)
{
    auto const base = R"({"name": "App", "display": "standalone", "icons": [{"src": "a.png", "sizes": "192x192"}, {"src": "b.png", "sizes": "512x512"}]})"sv;

    auto ok = must_manifest(parse(base, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(ok.is_installable());
    EXPECT(ok.installability_blockers().is_empty());

    // short_name alone is enough for the name requirement.
    auto short_only = must_manifest(parse(R"({"short_name": "S", "display": "minimal-ui", "icons": [{"src": "a.png", "sizes": "192x192"}, {"src": "b.png", "sizes": "512x512"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(short_only.has_name());
    EXPECT(short_only.is_installable());

    // Every non-browser display mode counts.
    for (auto display : { "standalone"sv, "minimal-ui"sv, "fullscreen"sv, "window-controls-overlay"sv }) {
        auto json = MUST(String::formatted(R"({{"name": "A", "display": "{}", "icons": [{{"src": "a.png", "sizes": "192x192"}}, {{"src": "b.png", "sizes": "512x512"}}]}})", display));
        auto manifest = must_manifest(parse(json, "https://a.test/manifest.json"sv, "https://a.test/"sv));
        EXPECT(manifest.is_installable());
    }

    auto no_name = must_manifest(parse(R"({"display": "standalone", "icons": [{"src": "a.png", "sizes": "192x192"}, {"src": "b.png", "sizes": "512x512"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(!no_name.is_installable());
    EXPECT(has_blocker(no_name, "name"sv));

    auto browser = must_manifest(parse(R"({"name": "A", "display": "browser", "icons": [{"src": "a.png", "sizes": "192x192"}, {"src": "b.png", "sizes": "512x512"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(!browser.is_installable());
    EXPECT(has_blocker(browser, "display"sv));

    auto only_192 = must_manifest(parse(R"({"name": "A", "display": "standalone", "icons": [{"src": "a.png", "sizes": "192x192"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(!only_192.is_installable());
    EXPECT(has_blocker(only_192, "icon-512"sv));
    EXPECT(!has_blocker(only_192, "icon-192"sv));

    auto only_128 = must_manifest(parse(R"({"name": "A", "display": "standalone", "icons": [{"src": "a.png", "sizes": "128x128"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(!only_128.is_installable());
    EXPECT(has_blocker(only_128, "icon-192"sv));
    EXPECT(has_blocker(only_128, "icon-512"sv));

    // A multi-size icon covers both requirements.
    auto multi = must_manifest(parse(R"({"name": "A", "display": "standalone", "icons": [{"src": "m.png", "sizes": "192x192 512x512"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(multi.is_installable());

    // Oversized icons (e.g. 1024) cover the 192/512 requirements too.
    auto oversized = must_manifest(parse(R"({"name": "A", "display": "standalone", "icons": [{"src": "big.png", "sizes": "1024x1024"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(oversized.is_installable());

    // Maskable icons count towards icon coverage, monochrome-only does not.
    auto maskable = must_manifest(parse(R"({"name": "A", "display": "standalone", "icons": [{"src": "a.png", "sizes": "192x192", "purpose": "maskable"}, {"src": "b.png", "sizes": "512x512", "purpose": "maskable"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(maskable.is_installable());
    auto mono = must_manifest(parse(R"({"name": "A", "display": "standalone", "icons": [{"src": "a.png", "sizes": "192x192", "purpose": "monochrome"}]})"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT(!mono.is_installable());
}

TEST_CASE(invalid_json_and_size_errors)
{
    struct Case {
        StringView body;
        StringView expected_error;
    };
    Case const cases[] = {
        { ""sv, "invalid-json"sv },
        { "{bad"sv, "invalid-json"sv },
        { "[]"sv, "not-an-object"sv },
        { "\"just a string\""sv, "not-an-object"sv },
        { "123"sv, "not-an-object"sv },
        { "null"sv, "not-an-object"sv },
    };
    for (auto const& test_case : cases) {
        auto update = parse(test_case.body, "https://a.test/manifest.json"sv, "https://a.test/page.html"sv);
        EXPECT_EQ(update.state, WebView::WebAppManifestState::Error);
        EXPECT(!update.manifest.has_value());
        EXPECT_EQ(update.error, test_case.expected_error);
        EXPECT(update.has_manifest_url);
        EXPECT_EQ(update.manifest_url.serialize(), "https://a.test/manifest.json"_string);
        EXPECT_EQ(update.document_url.serialize(), "https://a.test/page.html"_string);

        auto const object = update.to_json();
        EXPECT_EQ(object.get("state"sv)->as_string(), "error"_string);
        EXPECT_EQ(object.get("error"sv)->as_string(), test_case.expected_error);
        EXPECT_EQ(object.get("manifest_url"sv)->as_string(), "https://a.test/manifest.json"_string);
        EXPECT_EQ(object.get("document_url"sv)->as_string(), "https://a.test/page.html"_string);
        EXPECT(!object.has("name"sv));
        EXPECT(!object.has("icons"sv));
    }

    // The size cap is enforced before JSON parsing (the limit itself is accepted, one byte more is not).
    constexpr size_t size_limit = 1024 * 1024;
    auto padded_object = "{\"name\": \"x\"}"_string;
    auto filler = MUST(String::repeated(' ', size_limit - padded_object.bytes_as_string_view().length()));
    auto at_limit = MUST(String::formatted("{}{}", padded_object, filler));
    auto limit_update = parse(at_limit.bytes_as_string_view(), "https://a.test/manifest.json"sv, "https://a.test/"sv);
    EXPECT_EQ(limit_update.state, WebView::WebAppManifestState::Ok);
    EXPECT_EQ(limit_update.error, ""_string);

    auto over_limit = MUST(String::formatted("{} ", at_limit));
    auto over_limit_update = parse(over_limit.bytes_as_string_view(), "https://a.test/manifest.json"sv, "https://a.test/"sv);
    EXPECT_EQ(over_limit_update.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(over_limit_update.error, "too-large"_string);
    EXPECT(!over_limit_update.manifest.has_value());
}

TEST_CASE(utf8_bom_and_unicode_names)
{
    auto json = "\xEF\xBB\xBF{\"name\": \"Приложение\", \"short_name\": \"Прил\", \"description\": \"Тест\"}"sv;
    auto manifest = must_manifest(parse(json, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(manifest.name, "Приложение"_string);
    EXPECT_EQ(manifest.short_name, "Прил"_string);
    EXPECT_EQ(manifest.description, "Тест"_string);

    auto object = parse(json, "https://a.test/manifest.json"sv, "https://a.test/"sv).to_json();
    EXPECT_EQ(object.get("name"sv)->as_string(), "Приложение"_string);
    // The serialized bridge payload must round-trip through the JSON parser.
    auto reparsed = JsonValue::from_string(object.serialized());
    VERIFY(!reparsed.is_error());
    EXPECT_EQ(reparsed.value().as_object().get("name"sv)->as_string(), "Приложение"_string);

    // A BOM in the middle is not JSON.
    auto bad = parse("{\"name\": \"\xEF\xBB\xBF\"}"sv, "https://a.test/manifest.json"sv, "https://a.test/"sv);
    EXPECT_EQ(bad.state, WebView::WebAppManifestState::Ok); // BOM is valid UTF-8 inside a string
}

TEST_CASE(unknown_members_and_wrong_types_are_tolerated)
{
    auto const json = R"JSON({
        "name": "App",
        "id": "/app/",
        "lang": "ru",
        "dir": "ltr",
        "orientation": "portrait",
        "prefer_related_applications": false,
        "related_applications": [],
        "shortcuts": [],
        "display_override": ["window-controls-overlay"],
        "scope": "/app/",
        "start_url": "/app/",
        "display": "standalone",
        "icons": "nope",
        "unknown_object": { "nested": [1, 2, 3] }
    })JSON"sv;
    auto manifest = must_manifest(parse(json, "https://a.test/manifest.json"sv, "https://a.test/"sv));
    EXPECT_EQ(manifest.name, "App"_string);
    EXPECT_EQ(manifest.start_url.serialize(), "https://a.test/app/"_string);
    EXPECT_EQ(manifest.scope.serialize(), "https://a.test/app/"_string);
    EXPECT(manifest.icons.is_empty());
    EXPECT(has_warning(manifest, "icons is not an array"sv));
}

TEST_CASE(probe_payload_interpretation)
{
    // No manifest link in the document.
    auto none = WebView::interpret_web_app_manifest_probe(R"({"v":1,"state":"none","doc":"https://a.test/page"})"sv);
    EXPECT_EQ(none.state, WebView::WebAppManifestState::None);
    EXPECT_EQ(none.document_url.serialize(), "https://a.test/page"_string);
    EXPECT(!none.has_manifest_url);
    auto none_json = none.to_json();
    EXPECT_EQ(none_json.get("state"sv)->as_string(), "none"_string);
    EXPECT_EQ(none_json.get("document_url"sv)->as_string(), "https://a.test/page"_string);
    EXPECT(!none_json.has("error"sv));
    EXPECT(!none_json.has("name"sv));

    // Successful fetch + parse: the manifest body is parsed against the response URL and the document URL.
    auto ok = WebView::interpret_web_app_manifest_probe(R"JSON({"v":1,"state":"ok","doc":"https://a.test/app/","manifest_url":"https://a.test/app/manifest.json","status":200,"text":"{\"name\":\"A\",\"start_url\":\"./\",\"display\":\"standalone\",\"icons\":[{\"src\":\"i.png\",\"sizes\":\"192x192\"},{\"src\":\"j.png\",\"sizes\":\"512x512\"}]}"})JSON"sv);
    EXPECT_EQ(ok.state, WebView::WebAppManifestState::Ok);
    auto const& manifest = must_manifest(ok);
    EXPECT_EQ(manifest.name, "A"_string);
    EXPECT_EQ(manifest.start_url.serialize(), "https://a.test/app/"_string);
    EXPECT_EQ(manifest.scope.serialize(), "https://a.test/app/"_string);
    EXPECT_EQ(manifest.icons[0].src.serialize(), "https://a.test/app/i.png"_string);
    EXPECT(manifest.is_installable());
    EXPECT_EQ(ok.manifest_url.serialize(), "https://a.test/app/manifest.json"_string);
    EXPECT_EQ(ok.document_url.serialize(), "https://a.test/app/"_string);

    // Fetch error reported by the probe: code, detail and manifest URL are kept.
    auto http_error = WebView::interpret_web_app_manifest_probe(R"({"v":1,"state":"error","doc":"https://a.test/","manifest_url":"https://a.test/404.json","error":"http-error","status":404})"sv);
    EXPECT_EQ(http_error.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(http_error.error, "http-error"_string);
    EXPECT_EQ(http_error.detail, "HTTP status 404"_string);
    EXPECT(http_error.has_manifest_url);
    EXPECT_EQ(http_error.manifest_url.serialize(), "https://a.test/404.json"_string);
    auto http_error_json = http_error.to_json();
    EXPECT_EQ(http_error_json.get("state"sv)->as_string(), "error"_string);
    EXPECT_EQ(http_error_json.get("error"sv)->as_string(), "http-error"_string);
    EXPECT_EQ(http_error_json.get("detail"sv)->as_string(), "HTTP status 404"_string);
    EXPECT_EQ(http_error_json.get("manifest_url"sv)->as_string(), "https://a.test/404.json"_string);

    auto fetch_failed = WebView::interpret_web_app_manifest_probe(R"({"v":1,"state":"error","doc":"https://a.test/","manifest_url":"https://a.test/manifest.json","error":"fetch-failed","detail":"TypeError: network error"})"sv);
    EXPECT_EQ(fetch_failed.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(fetch_failed.error, "fetch-failed"_string);
    EXPECT_EQ(fetch_failed.detail, "TypeError: network error"_string);

    // A non-2xx "ok" response is still an HTTP error.
    auto bad_status = WebView::interpret_web_app_manifest_probe(R"({"v":1,"state":"ok","doc":"https://a.test/","manifest_url":"https://a.test/m.json","status":503,"text":"{\"name\":\"A\"}"})"sv);
    EXPECT_EQ(bad_status.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(bad_status.error, "http-error"_string);
    EXPECT_EQ(bad_status.detail, "HTTP status 503"_string);

    // 2xx but not JSON: parse error, with the manifest URL kept.
    auto bad_body = WebView::interpret_web_app_manifest_probe(R"({"v":1,"state":"ok","doc":"https://a.test/","manifest_url":"https://a.test/m.json","status":200,"text":"<html>nope</html>"})"sv);
    EXPECT_EQ(bad_body.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(bad_body.error, "invalid-json"_string);
    EXPECT_EQ(bad_body.manifest_url.serialize(), "https://a.test/m.json"_string);

    auto missing_body = WebView::interpret_web_app_manifest_probe(R"({"v":1,"state":"ok","doc":"https://a.test/","manifest_url":"https://a.test/m.json","status":200})"sv);
    EXPECT_EQ(missing_body.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(missing_body.error, "probe-missing-body"_string);

    // Without a manifest URL in the payload (redirects hide it), the document URL is the base.
    auto no_manifest_url = WebView::interpret_web_app_manifest_probe(R"({"v":1,"state":"ok","doc":"https://a.test/app/","status":200,"text":"{\"start_url\":\"./x\"}"})"sv);
    EXPECT_EQ(no_manifest_url.state, WebView::WebAppManifestState::Ok);
    EXPECT_EQ(must_manifest(no_manifest_url).start_url.serialize(), "https://a.test/app/x"_string);

    // Malformed probe payloads.
    auto invalid_json = WebView::interpret_web_app_manifest_probe("not json"sv);
    EXPECT_EQ(invalid_json.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(invalid_json.error, "probe-invalid-json"_string);

    auto not_object = WebView::interpret_web_app_manifest_probe("[1,2]"sv);
    EXPECT_EQ(not_object.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(not_object.error, "probe-invalid-json"_string);

    auto no_document = WebView::interpret_web_app_manifest_probe(R"({"state":"none"})"sv);
    EXPECT_EQ(no_document.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(no_document.error, "probe-invalid-document-url"_string);

    auto bad_document = WebView::interpret_web_app_manifest_probe(R"({"state":"none","doc":"http://[::1"})"sv);
    EXPECT_EQ(bad_document.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(bad_document.error, "probe-invalid-document-url"_string);

    auto unknown_state = WebView::interpret_web_app_manifest_probe(R"({"state":"weird","doc":"https://a.test/"})"sv);
    EXPECT_EQ(unknown_state.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(unknown_state.error, "probe-invalid-state"_string);

    auto missing_state = WebView::interpret_web_app_manifest_probe(R"({"doc":"https://a.test/"})"sv);
    EXPECT_EQ(missing_state.state, WebView::WebAppManifestState::Error);
    EXPECT_EQ(missing_state.error, "probe-invalid-state"_string);

    auto bad_manifest_url = WebView::interpret_web_app_manifest_probe(R"({"state":"ok","doc":"https://a.test/","manifest_url":"http://[::1","status":200,"text":"{}"})"sv);
    EXPECT_EQ(bad_manifest_url.state, WebView::WebAppManifestState::Ok);
    // Falls back to the document URL as the base when the reported manifest URL cannot be parsed.
    EXPECT_EQ(bad_manifest_url.manifest_url.serialize(), "https://a.test/"_string);
}

TEST_CASE(state_helpers_and_json_states)
{
    auto pending = WebView::WebAppManifestUpdate::pending(must_url("https://a.test/next"sv));
    EXPECT_EQ(pending.state, WebView::WebAppManifestState::Pending);
    auto pending_json = pending.to_json();
    EXPECT_EQ(pending_json.get("state"sv)->as_string(), "pending"_string);
    EXPECT_EQ(pending_json.get("document_url"sv)->as_string(), "https://a.test/next"_string);
    EXPECT(!pending_json.has("manifest_url"sv));
    EXPECT(!pending_json.has("name"sv));

    auto unsupported = WebView::WebAppManifestUpdate::unsupported(must_url("about:blank"sv));
    auto unsupported_json = unsupported.to_json();
    EXPECT_EQ(unsupported_json.get("state"sv)->as_string(), "unsupported"_string);
    EXPECT_EQ(unsupported_json.get("document_url"sv)->as_string(), "about:blank"_string);

    auto none = WebView::WebAppManifestUpdate::none(must_url("https://a.test/"sv));
    EXPECT_EQ(none.state, WebView::WebAppManifestState::None);
    EXPECT_EQ(none.to_json().get("state"sv)->as_string(), "none"_string);

    auto failed = WebView::WebAppManifestUpdate::failed(must_url("https://a.test/"sv), "probe-timeout"_string, "no answer"_string);
    EXPECT_EQ(failed.state, WebView::WebAppManifestState::Error);
    auto failed_json = failed.to_json();
    EXPECT_EQ(failed_json.get("state"sv)->as_string(), "error"_string);
    EXPECT_EQ(failed_json.get("error"sv)->as_string(), "probe-timeout"_string);
    EXPECT_EQ(failed_json.get("detail"sv)->as_string(), "no answer"_string);

    // The string form is valid JSON and carries the same state.
    auto reparsed = JsonValue::from_string(pending.to_json_string());
    VERIFY(!reparsed.is_error());
    EXPECT_EQ(reparsed.value().as_object().get("state"sv)->as_string(), "pending"_string);
}
