/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <AK/Array.h>
#include <AK/JsonArray.h>
#include <AK/JsonObject.h>
#include <AK/JsonValue.h>
#include <AK/Optional.h>
#include <AK/String.h>
#include <AK/StringBuilder.h>
#include <AK/StringView.h>
#include <AK/Vector.h>
#include <LibURL/Parser.h>
#include <LibURL/URL.h>
#include <LibWebView/WebAppManifest.h>

namespace WebView {

namespace {

constexpr size_t max_manifest_size = 1024 * 1024; // 1 MiB
constexpr size_t max_icon_count = 64;
constexpr size_t max_icon_size = 65536;
constexpr size_t max_warnings = 32;

String ascii(StringView view)
{
    // All callers either pass ASCII literals or valid UTF-8 taken from parsed JSON / URL serializations.
    return String::from_utf8_without_validation(view.bytes());
}

bool is_ascii_whitespace(char ch)
{
    return ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r' || ch == '\f' || ch == '\v';
}

StringView trim_ascii_whitespace(StringView view)
{
    size_t start = 0;
    size_t end = view.length();
    while (start < end && is_ascii_whitespace(view[start]))
        ++start;
    while (end > start && is_ascii_whitespace(view[end - 1]))
        --end;
    return view.substring_view(start, end - start);
}

// Whitespace-separated tokens (or any of the given separators), skipping empty ones.
Vector<StringView> split_tokens(StringView view, StringView extra_separators = {})
{
    Vector<StringView> tokens;
    size_t token_start = 0;
    for (size_t i = 0; i < view.length(); ++i) {
        auto ch = view[i];
        bool is_separator = is_ascii_whitespace(ch) || (!extra_separators.is_empty() && extra_separators.contains(ch));
        if (!is_separator)
            continue;
        if (i > token_start)
            tokens.append(view.substring_view(token_start, i - token_start));
        token_start = i + 1;
    }
    if (view.length() > token_start)
        tokens.append(view.substring_view(token_start, view.length() - token_start));
    return tokens;
}

bool equals_ignoring_ascii_case(StringView lhs, StringView rhs)
{
    if (lhs.length() != rhs.length())
        return false;
    for (size_t i = 0; i < lhs.length(); ++i) {
        char a = lhs[i];
        char b = rhs[i];
        if (a >= 'A' && a <= 'Z')
            a = static_cast<char>(a - 'A' + 'a');
        if (b >= 'A' && b <= 'Z')
            b = static_cast<char>(b - 'A' + 'a');
        if (a != b)
            return false;
    }
    return true;
}

String ascii_lowercase(StringView view)
{
    StringBuilder builder;
    for (char ch : view) {
        if (ch >= 'A' && ch <= 'Z')
            builder.append(static_cast<char>(ch - 'A' + 'a'));
        else
            builder.append(ch);
    }
    return builder.to_string_without_validation();
}

Optional<int> parse_positive_int(StringView view)
{
    if (view.is_empty() || view.length() > 6)
        return {};
    int value = 0;
    for (char ch : view) {
        if (ch < '0' || ch > '9')
            return {};
        value = value * 10 + (ch - '0');
    }
    return value;
}

Optional<u8> parse_hex_digit(char ch)
{
    if (ch >= '0' && ch <= '9')
        return static_cast<u8>(ch - '0');
    if (ch >= 'a' && ch <= 'f')
        return static_cast<u8>(ch - 'a' + 10);
    if (ch >= 'A' && ch <= 'F')
        return static_cast<u8>(ch - 'A' + 10);
    return {};
}

Optional<u32> parse_hex_color(StringView hex)
{
    // hex is the part after '#'.
    auto digit = [&](size_t index) -> Optional<u32> {
        auto value = parse_hex_digit(hex[index]);
        if (!value.has_value())
            return {};
        return static_cast<u32>(*value);
    };
    auto pair = [&](size_t index) -> Optional<u32> {
        auto high = digit(index);
        auto low = digit(index + 1);
        if (!high.has_value() || !low.has_value())
            return {};
        return (*high << 4) | *low;
    };

    switch (hex.length()) {
    case 3:
    case 4: {
        u32 r = 0, g = 0, b = 0, a = 0xFF;
        auto rv = digit(0), gv = digit(1), bv = digit(2);
        if (!rv.has_value() || !gv.has_value() || !bv.has_value())
            return {};
        r = (*rv << 4) | *rv;
        g = (*gv << 4) | *gv;
        b = (*bv << 4) | *bv;
        if (hex.length() == 4) {
            auto av = digit(3);
            if (!av.has_value())
                return {};
            a = (*av << 4) | *av;
        }
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
    case 6:
    case 8: {
        auto rv = pair(0), gv = pair(2), bv = pair(4);
        if (!rv.has_value() || !gv.has_value() || !bv.has_value())
            return {};
        u32 a = 0xFF;
        if (hex.length() == 8) {
            auto av = pair(6);
            if (!av.has_value())
                return {};
            a = *av;
        }
        return (a << 24) | (*rv << 16) | (*gv << 8) | *bv;
    }
    default:
        return {};
    }
}

Optional<u32> parse_color_component(StringView view, bool alpha)
{
    view = trim_ascii_whitespace(view);
    if (view.is_empty())
        return {};
    bool percent = view.ends_with('%');
    if (percent)
        view = view.substring_view(0, view.length() - 1);
    // Parse a non-negative decimal number.
    double value = 0.0;
    bool saw_digit = false;
    double fraction = 0.1;
    bool in_fraction = false;
    for (char ch : view) {
        if (ch == '.' && !in_fraction) {
            in_fraction = true;
            continue;
        }
        if (ch < '0' || ch > '9')
            return {};
        saw_digit = true;
        if (in_fraction) {
            value += (ch - '0') * fraction;
            fraction /= 10.0;
        } else {
            value = value * 10.0 + (ch - '0');
        }
    }
    if (!saw_digit)
        return {};
    double normalized;
    if (alpha) {
        normalized = percent ? value / 100.0 : value;
        if (normalized < 0.0)
            normalized = 0.0;
        if (normalized > 1.0)
            normalized = 1.0;
        return static_cast<u32>(normalized * 255.0 + 0.5);
    }
    if (percent)
        value = value * 255.0 / 100.0;
    if (value < 0.0)
        value = 0.0;
    if (value > 255.0)
        value = 255.0;
    return static_cast<u32>(value + 0.5);
}

Optional<u32> parse_rgb_function(StringView view)
{
    // view is the part between the parentheses.
    // Accept both the legacy comma syntax and the space syntax with an optional "/ alpha".
    StringView alpha_part;
    if (auto slash = view.find('/'); slash.has_value()) {
        alpha_part = view.substring_view(*slash + 1, view.length() - *slash - 1);
        view = view.substring_view(0, *slash);
    }
    auto components = split_tokens(view, ","sv);
    if (components.size() < 3)
        return {};
    if (components.size() > 4)
        return {};
    if (components.size() == 4) {
        if (!alpha_part.is_empty())
            return {};
        alpha_part = components[3];
    }
    auto r = parse_color_component(components[0], false);
    auto g = parse_color_component(components[1], false);
    auto b = parse_color_component(components[2], false);
    if (!r.has_value() || !g.has_value() || !b.has_value())
        return {};
    u32 a = 0xFF;
    if (!alpha_part.is_empty()) {
        auto av = parse_color_component(alpha_part, true);
        if (!av.has_value())
            return {};
        a = *av;
    }
    return (a << 24) | (*r << 16) | (*g << 8) | *b;
}

Optional<u32> parse_css_color(StringView input)
{
    auto view = trim_ascii_whitespace(input);
    if (view.is_empty())
        return {};
    if (view.starts_with('#'))
        return parse_hex_color(view.substring_view(1));

    auto lower = ascii_lowercase(view);
    auto lowered = lower.bytes_as_string_view();

    // A subset of the CSS named colors (the basic ones plus common theme colors), which is enough
    // for real-world manifests; hex and rgb()/rgba() cover everything else.
    struct NamedColor {
        StringView name;
        u32 argb;
    };
    static constexpr NamedColor named_colors[] = {
        { "transparent"sv, 0x00000000 },
        { "black"sv, 0xFF000000 },
        { "silver"sv, 0xFFC0C0C0 },
        { "gray"sv, 0xFF808080 },
        { "grey"sv, 0xFF808080 },
        { "white"sv, 0xFFFFFFFF },
        { "maroon"sv, 0xFF800000 },
        { "red"sv, 0xFFFF0000 },
        { "purple"sv, 0xFF800080 },
        { "fuchsia"sv, 0xFFFF00FF },
        { "magenta"sv, 0xFFFF00FF },
        { "green"sv, 0xFF008000 },
        { "lime"sv, 0xFF00FF00 },
        { "olive"sv, 0xFF808000 },
        { "yellow"sv, 0xFFFFFF00 },
        { "navy"sv, 0xFF000080 },
        { "blue"sv, 0xFF0000FF },
        { "teal"sv, 0xFF008080 },
        { "aqua"sv, 0xFF00FFFF },
        { "cyan"sv, 0xFF00FFFF },
        { "orange"sv, 0xFFFFA500 },
        { "rebeccapurple"sv, 0xFF663399 },
        { "indigo"sv, 0xFF4B0082 },
        { "pink"sv, 0xFFFFC0CB },
        { "brown"sv, 0xFFA52A2A },
        { "gold"sv, 0xFFFFD700 },
        { "tan"sv, 0xFFD2B48C },
        { "coral"sv, 0xFFFF7F50 },
        { "crimson"sv, 0xFFDC143C },
        { "tomato"sv, 0xFFFF6347 },
        { "violet"sv, 0xFFEE82EE },
        { "turquoise"sv, 0xFF40E0D0 },
        { "salmon"sv, 0xFFFA8072 },
        { "khaki"sv, 0xFFF0E68C },
        { "beige"sv, 0xFFF5F5DC },
        { "ivory"sv, 0xFFFFFFF0 },
        { "lavender"sv, 0xFFE6E6FA },
        { "chocolate"sv, 0xFFD2691E },
        { "darkgray"sv, 0xFFA9A9A9 },
        { "darkgrey"sv, 0xFFA9A9A9 },
        { "lightgray"sv, 0xFFD3D3D3 },
        { "lightgrey"sv, 0xFFD3D3D3 },
        { "darkslategray"sv, 0xFF2F4F4F },
        { "darkslategrey"sv, 0xFF2F4F4F },
        { "steelblue"sv, 0xFF4682B4 },
        { "skyblue"sv, 0xFF87CEEB },
        { "royalblue"sv, 0xFF4169E1 },
        { "seagreen"sv, 0xFF2E8B57 },
        { "forestgreen"sv, 0xFF228B22 },
        { "darkgreen"sv, 0xFF006400 },
        { "midnightblue"sv, 0xFF191970 },
        { "whitesmoke"sv, 0xFFF5F5F5 },
        { "slategray"sv, 0xFF708090 },
        { "slategrey"sv, 0xFF708090 },
    };
    for (auto const& named : named_colors) {
        if (equals_ignoring_ascii_case(lowered, named.name))
            return named.argb;
    }

    auto open_paren = lowered.find('(');
    if (open_paren.has_value() && lowered.ends_with(')')) {
        auto function_name = trim_ascii_whitespace(lowered.substring_view(0, *open_paren));
        auto arguments = lowered.substring_view(*open_paren + 1, lowered.length() - *open_paren - 2);
        if (equals_ignoring_ascii_case(function_name, "rgb"sv) || equals_ignoring_ascii_case(function_name, "rgba"sv))
            return parse_rgb_function(arguments);
    }
    return {};
}

void add_warning(WebAppManifest& manifest, String warning)
{
    if (manifest.warnings.size() < max_warnings)
        manifest.warnings.append(move(warning));
}

Optional<String> get_string(JsonObject const& object, StringView key)
{
    auto value = object.get(key);
    if (!value.has_value() || !value->is_string())
        return {};
    return value->as_string();
}

Optional<JsonValue const*> get_member(JsonObject const& object, StringView key)
{
    auto value = object.get(key);
    if (!value.has_value())
        return {};
    return &value.value();
}

WebAppManifestDisplay parse_display(StringView raw)
{
    auto view = trim_ascii_whitespace(raw);
    if (equals_ignoring_ascii_case(view, "minimal-ui"sv))
        return WebAppManifestDisplay::MinimalUI;
    if (equals_ignoring_ascii_case(view, "standalone"sv))
        return WebAppManifestDisplay::Standalone;
    if (equals_ignoring_ascii_case(view, "fullscreen"sv))
        return WebAppManifestDisplay::Fullscreen;
    if (equals_ignoring_ascii_case(view, "window-controls-overlay"sv))
        return WebAppManifestDisplay::WindowControlsOverlay;
    if (equals_ignoring_ascii_case(view, "picture-in-picture"sv))
        return WebAppManifestDisplay::PictureInPicture;
    return WebAppManifestDisplay::Browser;
}

// https://www.w3.org/TR/appmanifest/#dfn-default-scope: start_url with its last path segment removed.
URL::URL default_scope_for(URL::URL const& start_url)
{
    if (start_url.has_an_opaque_path())
        return start_url;
    auto serialized = start_url.serialize();
    auto view = serialized.bytes_as_string_view();
    if (auto query = view.find('?'); query.has_value())
        view = view.substring_view(0, *query);
    if (auto fragment = view.find('#'); fragment.has_value())
        view = view.substring_view(0, *fragment);
    auto last_slash = view.find_last('/');
    if (!last_slash.has_value())
        return start_url;
    auto directory = view.substring_view(0, *last_slash + 1);
    if (auto parsed = URL::Parser::basic_parse(directory); parsed.has_value())
        return parsed.release_value();
    return start_url;
}

bool path_is_within(StringView path, StringView scope_path)
{
    if (scope_path.is_empty() || scope_path == "/"sv)
        return path.starts_with('/');
    return path.starts_with(scope_path);
}

void parse_icon(WebAppManifest& manifest, JsonValue const& value)
{
    if (!value.is_object()) {
        add_warning(manifest, "icons: entry is not an object"_string);
        return;
    }
    auto const& object = value.as_object();
    auto src_value = get_string(object, "src"sv);
    if (!src_value.has_value()) {
        add_warning(manifest, "icons: entry without a string src"_string);
        return;
    }
    auto src_trimmed = trim_ascii_whitespace(*src_value);
    if (src_trimmed.is_empty()) {
        add_warning(manifest, "icons: entry with an empty src"_string);
        return;
    }
    auto resolved_src = URL::Parser::basic_parse(src_trimmed, manifest.manifest_url);
    if (!resolved_src.has_value()) {
        add_warning(manifest, MUST(String::formatted("icons: cannot resolve src '{}'", src_trimmed)));
        return;
    }

    WebAppManifestIcon icon;
    icon.src = resolved_src.release_value();

    if (auto type = get_string(object, "type"sv); type.has_value())
        icon.type = ascii_lowercase(trim_ascii_whitespace(*type));

    if (auto sizes_value = get_member(object, "sizes"sv); sizes_value.has_value()) {
        if ((*sizes_value)->is_string()) {
            auto sizes = trim_ascii_whitespace((*sizes_value)->as_string());
            icon.sizes = ascii(sizes);
            for (auto token : split_tokens(sizes)) {
                if (equals_ignoring_ascii_case(token, "any"sv)) {
                    icon.size_any = true;
                    continue;
                }
                auto separator = token.find_any_of("xX"sv);
                if (!separator.has_value())
                    continue;
                auto width = parse_positive_int(token.substring_view(0, *separator));
                auto height = parse_positive_int(token.substring_view(*separator + 1, token.length() - *separator - 1));
                if (!width.has_value() || !height.has_value())
                    continue;
                if (*width <= 0 || *height <= 0 || static_cast<size_t>(*width) > max_icon_size || static_cast<size_t>(*height) > max_icon_size)
                    continue;
                icon.parsed_sizes.append({ *width, *height });
            }
        } else {
            add_warning(manifest, "icons: sizes is not a string"_string);
        }
    }

    if (auto purpose_value = get_member(object, "purpose"sv); purpose_value.has_value()) {
        if ((*purpose_value)->is_string()) {
            auto purpose = trim_ascii_whitespace((*purpose_value)->as_string());
            icon.purpose = ascii(purpose);
            for (auto token : split_tokens(purpose)) {
                if (equals_ignoring_ascii_case(token, "any"sv))
                    icon.purpose_any = true;
                else if (equals_ignoring_ascii_case(token, "maskable"sv))
                    icon.purpose_maskable = true;
                else if (equals_ignoring_ascii_case(token, "monochrome"sv))
                    icon.purpose_monochrome = true;
            }
        } else {
            add_warning(manifest, "icons: purpose is not a string"_string);
        }
    }
    if (!icon.purpose_any && !icon.purpose_maskable && !icon.purpose_monochrome)
        icon.purpose_any = true;

    manifest.icons.append(move(icon));
}

void parse_icons(WebAppManifest& manifest, JsonObject const& object)
{
    auto icons_value = get_member(object, "icons"sv);
    if (!icons_value.has_value())
        return;
    if (!(*icons_value)->is_array()) {
        add_warning(manifest, "icons is not an array"_string);
        return;
    }
    auto const& array = (*icons_value)->as_array();
    if (array.size() > max_icon_count)
        add_warning(manifest, MUST(String::formatted("icons: only the first {} of {} entries are used", max_icon_count, array.size())));
    for (size_t i = 0; i < array.size() && manifest.icons.size() < max_icon_count; ++i)
        parse_icon(manifest, array.at(i));
}

void parse_color_member(WebAppManifest& manifest, JsonObject const& object, StringView key, String& color_out, Optional<u32>& argb_out)
{
    auto value = get_member(object, key);
    if (!value.has_value())
        return;
    if (!(*value)->is_string()) {
        add_warning(manifest, MUST(String::formatted("{} is not a string", key)));
        return;
    }
    auto trimmed = trim_ascii_whitespace((*value)->as_string());
    if (trimmed.is_empty()) {
        add_warning(manifest, MUST(String::formatted("{} is empty", key)));
        return;
    }
    auto parsed = parse_css_color(trimmed);
    if (!parsed.has_value()) {
        add_warning(manifest, MUST(String::formatted("{} '{}' is not a supported CSS color", key, trimmed)));
        return;
    }
    color_out = ascii(trimmed);
    argb_out = parsed;
}

bool icon_covers_size(WebAppManifestIcon const& icon, int requested_size, bool maskable)
{
    if (maskable && !icon.purpose_maskable)
        return false;
    if (icon.size_any)
        return true;
    for (auto const& size : icon.parsed_sizes) {
        if (size.width >= requested_size && size.height >= requested_size)
            return true;
    }
    return false;
}

bool has_icon_covering(WebAppManifest const& manifest, int requested_size, bool maskable)
{
    for (auto const& icon : manifest.icons) {
        if (icon_covers_size(icon, requested_size, maskable))
            return true;
    }
    return false;
}

Optional<i64> icon_distance(WebAppManifestIcon const& icon, int preferred_size)
{
    if (icon.size_any)
        return 100; // Scalable: usable at any size, but an exact raster icon is preferred.
    Optional<i64> best;
    for (auto const& size : icon.parsed_sizes) {
        if (size.width <= 0 || size.height <= 0)
            continue;
        i64 distance;
        if (size.width == preferred_size && size.height == preferred_size)
            distance = 0;
        else if (size.width >= preferred_size && size.height >= preferred_size)
            distance = 1000 + (size.width - preferred_size) + (size.height - preferred_size);
        else
            distance = 1000000 + (preferred_size - size.width) + (preferred_size - size.height);
        if (!best.has_value() || distance < *best)
            best = distance;
    }
    return best;
}

StringView state_to_string(WebAppManifestState state)
{
    switch (state) {
    case WebAppManifestState::Pending:
        return "pending"sv;
    case WebAppManifestState::None:
        return "none"sv;
    case WebAppManifestState::Ok:
        return "ok"sv;
    case WebAppManifestState::Error:
        return "error"sv;
    case WebAppManifestState::Unsupported:
        return "unsupported"sv;
    }
    VERIFY_NOT_REACHED();
}

WebAppManifestUpdate failure_with_manifest_url(URL::URL const& document_url, Optional<URL::URL> const& manifest_url, String code, String detail)
{
    auto update = WebAppManifestUpdate::failed(document_url, move(code), move(detail));
    if (manifest_url.has_value() && !manifest_url->serialize().is_empty()) {
        update.manifest_url = *manifest_url;
        update.has_manifest_url = true;
    }
    return update;
}

}

StringView web_app_manifest_display_to_string(WebAppManifestDisplay display)
{
    switch (display) {
    case WebAppManifestDisplay::Browser:
        return "browser"sv;
    case WebAppManifestDisplay::MinimalUI:
        return "minimal-ui"sv;
    case WebAppManifestDisplay::Standalone:
        return "standalone"sv;
    case WebAppManifestDisplay::Fullscreen:
        return "fullscreen"sv;
    case WebAppManifestDisplay::WindowControlsOverlay:
        return "window-controls-overlay"sv;
    case WebAppManifestDisplay::PictureInPicture:
        return "picture-in-picture"sv;
    }
    VERIFY_NOT_REACHED();
}

String WebAppManifest::display_name() const
{
    if (!name.is_empty())
        return name;
    return short_name;
}

bool WebAppManifest::start_url_is_same_origin_as_document() const
{
    return start_url.origin().is_same_origin(document_url.origin());
}

bool WebAppManifest::start_url_is_within_scope() const
{
    if (start_url.has_an_opaque_path() || scope.has_an_opaque_path())
        return start_url == scope;
    if (!start_url.origin().is_same_origin(scope.origin()))
        return false;
    return path_is_within(start_url.serialize_path(), scope.serialize_path());
}

Vector<String> WebAppManifest::installability_blockers() const
{
    Vector<String> blockers;
    if (!has_name())
        blockers.append("name"_string);
    if (!start_url_is_same_origin_as_document())
        blockers.append("start_url-origin"_string);
    if (display == WebAppManifestDisplay::Browser)
        blockers.append("display"_string);
    if (!has_icon_covering(*this, 192, false))
        blockers.append("icon-192"_string);
    if (!has_icon_covering(*this, 512, false))
        blockers.append("icon-512"_string);
    return blockers;
}

bool WebAppManifest::is_installable() const
{
    return installability_blockers().is_empty();
}

Optional<WebAppManifestIcon const*> select_web_app_manifest_icon(WebAppManifest const& manifest, int preferred_size, bool maskable_only)
{
    Optional<WebAppManifestIcon const*> best;
    Optional<i64> best_score;
    for (auto const& icon : manifest.icons) {
        if (maskable_only && !icon.purpose_maskable)
            continue;
        auto distance = icon_distance(icon, preferred_size);
        // An icon with no usable size is the last resort, but still better than nothing.
        i64 effective = distance.value_or(500000);
        i64 score = effective * 4;
        if (icon.type == "image/png"sv)
            score -= 2;
        else if (icon.type == "image/svg+xml"sv)
            score -= 1;
        if (!maskable_only && icon.purpose_any && !icon.purpose_maskable && !icon.purpose_monochrome)
            score -= 1;
        if (!best_score.has_value() || score < *best_score) {
            best_score = score;
            best = &icon;
        }
    }
    return best;
}

WebAppManifestUpdate WebAppManifestUpdate::pending(URL::URL const& document_url)
{
    WebAppManifestUpdate update;
    update.state = WebAppManifestState::Pending;
    update.document_url = document_url;
    return update;
}

WebAppManifestUpdate WebAppManifestUpdate::none(URL::URL const& document_url)
{
    WebAppManifestUpdate update;
    update.state = WebAppManifestState::None;
    update.document_url = document_url;
    return update;
}

WebAppManifestUpdate WebAppManifestUpdate::unsupported(URL::URL const& document_url)
{
    WebAppManifestUpdate update;
    update.state = WebAppManifestState::Unsupported;
    update.document_url = document_url;
    return update;
}

WebAppManifestUpdate WebAppManifestUpdate::failed(URL::URL const& document_url, String code, String detail)
{
    WebAppManifestUpdate update;
    update.state = WebAppManifestState::Error;
    update.document_url = document_url;
    update.error = move(code);
    update.detail = move(detail);
    return update;
}

WebAppManifestUpdate parse_web_app_manifest(StringView json_text, URL::URL const& manifest_url, URL::URL const& document_url)
{
    if (json_text.length() > max_manifest_size)
        return failure_with_manifest_url(document_url, manifest_url, "too-large"_string, MUST(String::formatted("manifest body is {} bytes, limit is {} bytes", json_text.length(), max_manifest_size)));

    // The manifest is UTF-8; a leading byte order mark is not JSON.
    if (json_text.starts_with("\xEF\xBB\xBF"sv))
        json_text = json_text.substring_view(3);

    auto parsed_json = JsonValue::from_string(json_text);
    if (parsed_json.is_error())
        return failure_with_manifest_url(document_url, manifest_url, "invalid-json"_string, "manifest body is not valid JSON"_string);
    auto const& root = parsed_json.value();
    if (!root.is_object())
        return failure_with_manifest_url(document_url, manifest_url, "not-an-object"_string, "manifest top-level value is not a JSON object"_string);
    auto const& object = root.as_object();

    WebAppManifest manifest;
    manifest.document_url = document_url;
    manifest.manifest_url = manifest_url;

    auto read_string = [&](StringView key) -> String {
        auto value = get_member(object, key);
        if (!value.has_value())
            return {};
        if (!(*value)->is_string()) {
            add_warning(manifest, MUST(String::formatted("{} is not a string", key)));
            return {};
        }
        return (*value)->as_string();
    };

    manifest.name = read_string("name"sv);
    manifest.short_name = read_string("short_name"sv);
    manifest.description = read_string("description"sv);

    // start_url: resolved against the manifest URL; a missing or invalid value defaults to the document URL.
    {
        bool defaulted = true;
        auto value = get_member(object, "start_url"sv);
        if (value.has_value()) {
            if (!(*value)->is_string()) {
                add_warning(manifest, "start_url is not a string"_string);
            } else {
                auto trimmed = trim_ascii_whitespace((*value)->as_string());
                if (trimmed.is_empty()) {
                    add_warning(manifest, "start_url is empty"_string);
                } else if (auto resolved = URL::Parser::basic_parse(trimmed, manifest_url); resolved.has_value()) {
                    manifest.start_url = resolved.release_value();
                    defaulted = false;
                } else {
                    add_warning(manifest, MUST(String::formatted("start_url '{}' cannot be resolved", trimmed)));
                }
            }
        }
        if (defaulted) {
            manifest.start_url = document_url;
            manifest.start_url_defaulted = true;
        }
    }

    // scope: resolved against the manifest URL; must be same-origin with start_url and contain it,
    // otherwise (and when absent or invalid) the default scope applies.
    auto default_scope = default_scope_for(manifest.start_url);
    manifest.scope = default_scope;
    manifest.scope_defaulted = true;
    {
        auto value = get_member(object, "scope"sv);
        if (value.has_value()) {
            if (!(*value)->is_string()) {
                add_warning(manifest, "scope is not a string"_string);
            } else {
                auto trimmed = trim_ascii_whitespace((*value)->as_string());
                if (trimmed.is_empty()) {
                    add_warning(manifest, "scope is empty"_string);
                } else if (auto resolved = URL::Parser::basic_parse(trimmed, manifest_url); resolved.has_value()) {
                    auto candidate = resolved.release_value();
                    bool same_origin = candidate.origin().is_same_origin(manifest.start_url.origin());
                    bool contains_start_url = same_origin && path_is_within(manifest.start_url.serialize_path(), candidate.serialize_path());
                    if (same_origin && contains_start_url) {
                        manifest.scope = candidate;
                        manifest.scope_defaulted = false;
                    } else {
                        add_warning(manifest, MUST(String::formatted("scope '{}' does not contain start_url or is cross-origin; using the default scope", trimmed)));
                    }
                } else {
                    add_warning(manifest, MUST(String::formatted("scope '{}' cannot be resolved", trimmed)));
                }
            }
        }
    }

    // display: unknown values fall back to "browser".
    {
        auto value = get_member(object, "display"sv);
        if (value.has_value()) {
            if (!(*value)->is_string()) {
                add_warning(manifest, "display is not a string"_string);
            } else {
                auto trimmed = trim_ascii_whitespace((*value)->as_string());
                manifest.display_raw = ascii(trimmed);
                manifest.display = parse_display(trimmed);
                if (manifest.display == WebAppManifestDisplay::Browser && !equals_ignoring_ascii_case(trimmed, "browser"sv) && !trimmed.is_empty())
                    add_warning(manifest, MUST(String::formatted("display '{}' is not a known display mode; using browser", trimmed)));
            }
        }
    }

    parse_color_member(manifest, object, "theme_color"sv, manifest.theme_color, manifest.theme_color_argb);
    parse_color_member(manifest, object, "background_color"sv, manifest.background_color, manifest.background_color_argb);

    parse_icons(manifest, object);

    WebAppManifestUpdate update;
    update.state = WebAppManifestState::Ok;
    update.document_url = document_url;
    update.manifest_url = manifest_url;
    update.has_manifest_url = true;
    update.manifest = move(manifest);
    return update;
}

WebAppManifestUpdate interpret_web_app_manifest_probe(StringView probe_json)
{
    auto parsed_json = JsonValue::from_string(probe_json);
    if (parsed_json.is_error() || !parsed_json.value().is_object())
        return WebAppManifestUpdate::failed({}, "probe-invalid-json"_string, "probe payload is not a JSON object"_string);
    auto const& object = parsed_json.value().as_object();

    URL::URL document_url;
    if (auto doc_value = get_string(object, "doc"sv); doc_value.has_value()) {
        if (auto parsed = URL::Parser::basic_parse(trim_ascii_whitespace(*doc_value)); parsed.has_value())
            document_url = parsed.release_value();
    }
    if (document_url.serialize().is_empty())
        return WebAppManifestUpdate::failed({}, "probe-invalid-document-url"_string, "probe payload has no usable document URL"_string);

    auto state_value = get_string(object, "state"sv);
    if (!state_value.has_value())
        return WebAppManifestUpdate::failed(document_url, "probe-invalid-state"_string, "probe payload has no state"_string);

    Optional<URL::URL> manifest_url;
    if (auto manifest_url_value = get_string(object, "manifest_url"sv); manifest_url_value.has_value()) {
        if (auto parsed = URL::Parser::basic_parse(trim_ascii_whitespace(*manifest_url_value)); parsed.has_value())
            manifest_url = parsed.release_value();
    }

    if (*state_value == "none"sv)
        return WebAppManifestUpdate::none(document_url);

    if (*state_value == "error"sv) {
        auto code = get_string(object, "error"sv).value_or("probe-error"_string);
        auto detail = get_string(object, "detail"sv);
        if (!detail.has_value()) {
            if (auto status = object.get("status"sv); status.has_value() && status->is_number()) {
                auto status_code = status->get_int().value_or(0);
                detail = MUST(String::formatted("HTTP status {}", status_code));
            }
        }
        return failure_with_manifest_url(document_url, manifest_url, move(code), detail.value_or(String {}));
    }

    if (*state_value != "ok"sv)
        return failure_with_manifest_url(document_url, manifest_url, "probe-invalid-state"_string, MUST(String::formatted("unknown probe state '{}'", *state_value)));

    // An HTTP error status is a failure even if the body happens to look like JSON.
    if (auto status = object.get("status"sv); status.has_value() && status->is_number()) {
        auto status_code = status->get_int().value_or(0);
        if (status_code < 200 || status_code >= 300)
            return failure_with_manifest_url(document_url, manifest_url, "http-error"_string, MUST(String::formatted("HTTP status {}", status_code)));
    }

    auto text = get_string(object, "text"sv);
    if (!text.has_value())
        return failure_with_manifest_url(document_url, manifest_url, "probe-missing-body"_string, "probe payload has no manifest body"_string);

    auto effective_manifest_url = manifest_url.value_or(document_url);
    return parse_web_app_manifest(*text, effective_manifest_url, document_url);
}

JsonObject web_app_manifest_icon_to_json(WebAppManifestIcon const& icon)
{
    JsonObject object;
    object.set("src"sv, icon.src.serialize());
    if (!icon.type.is_empty())
        object.set("type"sv, icon.type);
    object.set("sizes"sv, icon.sizes);
    object.set("purpose"sv, icon.purpose);
    object.set("size_any"sv, icon.size_any);
    JsonArray sizes;
    for (auto const& size : icon.parsed_sizes) {
        JsonArray pair;
        pair.must_append(size.width);
        pair.must_append(size.height);
        sizes.must_append(move(pair));
    }
    object.set("sizes_parsed"sv, move(sizes));
    object.set("purpose_any"sv, icon.purpose_any);
    object.set("purpose_maskable"sv, icon.purpose_maskable);
    object.set("purpose_monochrome"sv, icon.purpose_monochrome);
    return object;
}

JsonObject WebAppManifestUpdate::to_json() const
{
    JsonObject object;
    object.set("state"sv, ascii(state_to_string(state)));
    if (!document_url.serialize().is_empty())
        object.set("document_url"sv, document_url.serialize());
    if (has_manifest_url && !manifest_url.serialize().is_empty())
        object.set("manifest_url"sv, manifest_url.serialize());
    if (!error.is_empty())
        object.set("error"sv, error);
    if (!detail.is_empty())
        object.set("detail"sv, detail);

    if (state != WebAppManifestState::Ok || !manifest.has_value())
        return object;

    auto const& manifest = *this->manifest;
    object.set("name"sv, manifest.name);
    object.set("short_name"sv, manifest.short_name);
    object.set("description"sv, manifest.description);
    object.set("display_name"sv, manifest.display_name());
    object.set("start_url"sv, manifest.start_url.serialize());
    object.set("start_url_defaulted"sv, manifest.start_url_defaulted);
    object.set("scope"sv, manifest.scope.serialize());
    object.set("scope_defaulted"sv, manifest.scope_defaulted);
    object.set("display"sv, ascii(web_app_manifest_display_to_string(manifest.display)));
    object.set("display_raw"sv, manifest.display_raw);
    object.set("theme_color"sv, manifest.theme_color);
    if (manifest.theme_color_argb.has_value())
        object.set("theme_color_argb"sv, static_cast<i64>(static_cast<i32>(*manifest.theme_color_argb)));
    object.set("background_color"sv, manifest.background_color);
    if (manifest.background_color_argb.has_value())
        object.set("background_color_argb"sv, static_cast<i64>(static_cast<i32>(*manifest.background_color_argb)));

    JsonArray icons;
    for (auto const& icon : manifest.icons)
        icons.must_append(web_app_manifest_icon_to_json(icon));
    object.set("icons"sv, move(icons));

    auto icon_member = [&](StringView key, int preferred_size, bool maskable) {
        auto selected = select_web_app_manifest_icon(manifest, preferred_size, maskable);
        if (selected.has_value())
            object.set(key, web_app_manifest_icon_to_json(**selected));
        else
            object.set(key, JsonValue {});
    };
    icon_member("icon_192"sv, 192, false);
    icon_member("icon_512"sv, 512, false);
    icon_member("maskable_icon_192"sv, 192, true);
    icon_member("maskable_icon_512"sv, 512, true);
    icon_member("best_icon"sv, 512, false);
    icon_member("best_maskable_icon"sv, 512, true);

    auto blockers = manifest.installability_blockers();
    object.set("installable"sv, blockers.is_empty());
    JsonArray blocker_array;
    for (auto const& blocker : blockers)
        blocker_array.must_append(blocker);
    object.set("installability_blockers"sv, move(blocker_array));

    JsonArray warnings;
    for (auto const& warning : manifest.warnings)
        warnings.must_append(warning);
    object.set("warnings"sv, move(warnings));
    return object;
}

String WebAppManifestUpdate::to_json_string() const
{
    return to_json().serialized();
}

}
