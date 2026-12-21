/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import java.net.IDN
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/**
 * B8b: Limes-side copy of TenVault's strict origin policy (B8a `AutofillOriginPolicy`,
 * `work/16-tenvault/android/.../autofill/AutofillOriginPolicy.kt`). Deliberately has no
 * Android imports so the plain JVM tests cover every rule.
 *
 * Why a copy on the Limes side:
 *  - the URL filter happens BEFORE any `take(5)` limit — entries that do not match the
 *    requesting origin never consume a slot and are never offered;
 *  - Limes validates every entry returned by the bridge again (defense in depth): a
 *    compromised/buggy bridge cannot make Limes fill a credential into a foreign origin;
 *  - same rules as TenVault: empty/unparseable/non-http(s) URL never matches; bare
 *    `host/...` is https; `android://<package>` / `app://<package>` are app entries and
 *    never match a web origin; exact host, one `www.` alias, or requesting host being a
 *    subdomain of the stored host on a label boundary; IP literals / single labels exact
 *    only; `www.` does not cover siblings; lookalikes/suffix tricks never match.
 *
 * Limes only ever asks for canonical https origins (`PasswordOrigins.httpsOrigin`), so the
 * app-entry branch exists to fail closed on `android://` items returned for a web origin.
 */
object TenVaultOriginPolicy {

    enum class Kind { WEB, APP }

    /** Resolved requesting origin. For WEB, [host] is normalized lowercase. */
    data class Origin(
        val kind: Kind,
        val host: String? = null,
        val scheme: String? = null,
        val packageName: String? = null,
    )

    /** Parsed vault entry URL. */
    data class Entry(
        val kind: Kind,
        val host: String? = null,
        val packageName: String? = null,
        val rawUrl: String,
    )

    enum class MatchRank { NONE, EXACT, SUBDOMAIN, APP }

    private const val APP_SCHEME_ANDROID = "android://"
    private const val APP_SCHEME_APP = "app://"

    private val SCHEME_PREFIX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
    private val LABEL = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?$")
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    /** Normalizes a host name (or a URL-ish value) to lowercase ASCII/punycode; null if invalid. */
    fun normalizeHost(raw: String?): String? {
        var h = raw?.trim()?.lowercase(Locale.ROOT) ?: return null
        if (h.isEmpty()) return null

        if (h.contains("://")) {
            h = h.substringAfter("://")
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('@')
        }
        if (h.isEmpty()) return null

        if (h.startsWith("[")) {
            if (!h.endsWith("]")) return null
            val inner = h.substring(1, h.length - 1)
            if (inner.isEmpty() || !inner.contains(':') || !inner.all { it in "0123456789abcdef:." }) return null
            return h
        }

        if (h.endsWith(".")) h = h.dropLast(1)
        if (h.isEmpty() || h.length > 253) return null

        val colon = h.indexOf(':')
        if (colon >= 0) {
            val port = h.substring(colon + 1)
            if (port.isEmpty() || port.length > 5 || !port.all { it.isDigit() }) return null
            h = h.substring(0, colon)
        }

        if (h.isEmpty()) return null
        if (h.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f }) return null
        if (h.any { it == '/' || it == '\\' || it == '@' || it == '?' || it == '#' || it == '*' || it == ':' || it == '[' || it == ']' }) {
            return null
        }

        if (h.any { it.code > 127 }) {
            h = try {
                IDN.toASCII(h, IDN.ALLOW_UNASSIGNED).lowercase(Locale.ROOT)
            } catch (_: IllegalArgumentException) {
                return null
            }
        }
        if (h.isEmpty() || h.length > 253) return null
        val labels = h.split('.')
        if (labels.any { it.isEmpty() || it.length > 63 || !LABEL.matches(it) }) return null
        return h
    }

    fun isIpLiteral(host: String): Boolean =
        host.startsWith("[") || IPV4.matches(host)

    fun isValidPackageName(pkg: String?): Boolean =
        !pkg.isNullOrEmpty() && pkg.length <= 255 && PACKAGE.matches(pkg)

    /**
     * Resolves the Limes requesting origin (canonical `https://host[:port]`) into a WEB
     * [Origin]. Only https is accepted; null for anything else (fail closed).
     */
    fun webOrigin(rawOrigin: String?): Origin? {
        val text = rawOrigin?.trim() ?: return null
        if (text.isEmpty() || text.length > 512) return null
        val lower = text.lowercase(Locale.ROOT)
        if (!lower.startsWith("https://")) return null
        if (text.any { it.isWhitespace() || it.isISOControl() }) return null
        val host = normalizeHost(text) ?: return null
        return Origin(kind = Kind.WEB, host = host, scheme = "https")
    }

    /**
     * Parses a vault entry URL:
     *  - `android://<package>` / `app://<package>` -> [Kind.APP];
     *  - `http(s)://host/...` or a bare `host/...` (https assumed) -> [Kind.WEB].
     * Anything else (blank, mailto:, ftp:, javascript:, garbage) returns null.
     */
    fun parseEntryUrl(raw: String?): Entry? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val lower = s.lowercase(Locale.ROOT)
        val appPrefix = when {
            lower.startsWith(APP_SCHEME_ANDROID) -> APP_SCHEME_ANDROID
            lower.startsWith(APP_SCHEME_APP) -> APP_SCHEME_APP
            else -> null
        }
        if (appPrefix != null) {
            val rest = s.substring(appPrefix.length)
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .trim()
            if (!isValidPackageName(rest)) return null
            return Entry(kind = Kind.APP, packageName = rest, rawUrl = s)
        }

        val hasScheme = SCHEME_PREFIX.containsMatchIn(s)
        if (!hasScheme) {
            // Bare host: only a numeric port may contain ':' before the path, so opaque values
            // like `javascript:alert(1)` or `mailto:user@example.com` are never accepted.
            val beforePath = s.substringBefore('/').substringBefore('?').substringBefore('#')
            val colon = beforePath.indexOf(':')
            if (colon >= 0) {
                val port = beforePath.substring(colon + 1)
                if (port.isEmpty() || port.length > 5 || !port.all { it.isDigit() }) return null
            }
        }
        val withScheme = if (hasScheme) s else "https://$s"
        val uri = try {
            URI(withScheme)
        } catch (_: URISyntaxException) {
            return null
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host ?: run {
            val authority = uri.rawAuthority ?: return null
            val noUser = authority.substringAfterLast('@')
            val hostPart = if (noUser.startsWith("[")) {
                noUser.substringBefore("]") + "]"
            } else {
                noUser.substringBefore(":")
            }
            try {
                IDN.toASCII(hostPart, IDN.ALLOW_UNASSIGNED)
            } catch (_: IllegalArgumentException) {
                return null
            }
        }
        val normalized = normalizeHost(host) ?: return null
        return Entry(kind = Kind.WEB, host = normalized, rawUrl = s)
    }

    /** Rank of a vault entry against the requesting origin; NONE means "must not be shown". */
    fun match(entry: Entry, origin: Origin?): MatchRank {
        if (origin == null) return MatchRank.NONE
        return when (origin.kind) {
            Kind.APP -> {
                val pkg = origin.packageName
                if (entry.kind == Kind.APP && pkg != null && entry.packageName == pkg) MatchRank.APP else MatchRank.NONE
            }
            Kind.WEB -> {
                val req = origin.host
                val stored = entry.host
                if (entry.kind == Kind.WEB && req != null && stored != null) hostMatch(req, stored) else MatchRank.NONE
            }
        }
    }

    /** Host-only matching for web origins (both hosts normalized). */
    fun hostMatch(requestHost: String, storedHost: String): MatchRank {
        if (requestHost.isEmpty() || storedHost.isEmpty()) return MatchRank.NONE
        if (requestHost == storedHost) return MatchRank.EXACT
        if (isIpLiteral(requestHost) || isIpLiteral(storedHost)) return MatchRank.NONE
        if (storedHost == "www.$requestHost" || requestHost == "www.$storedHost") return MatchRank.EXACT
        if (storedHost.contains('.') && requestHost.endsWith(".$storedHost")) return MatchRank.SUBDOMAIN
        return MatchRank.NONE
    }

    /**
     * Filters entries for [origin] BEFORE applying [limit]: exact/app matches first, then
     * subdomains; original order preserved inside each group. Empty or invalid URL never
     * matches. There is no "last N" fallback.
     */
    fun <T> select(origin: Origin?, entries: List<Pair<String?, T>>, limit: Int = 5): List<T> {
        if (origin == null || limit <= 0) return emptyList()
        return entries.mapNotNull { (url, value) ->
            val entry = parseEntryUrl(url) ?: return@mapNotNull null
            val rank = match(entry, origin)
            if (rank == MatchRank.NONE) null else rank to value
        }.sortedBy { if (it.first == MatchRank.SUBDOMAIN) 1 else 0 }
            .take(limit)
            .map { it.second }
    }

    /** Human-readable label for a resolved web origin. */
    fun displayLabel(origin: Origin): String = when (origin.kind) {
        Kind.WEB -> (origin.scheme ?: "https") + "://" + (origin.host ?: "?")
        Kind.APP -> origin.packageName ?: "?"
    }
}
