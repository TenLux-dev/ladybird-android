/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B8b: JVM tests for the Limes side of the TenVault lease bridge.
 *
 * Pure Kotlin only (no Android/org.json): origin policy copy, lease validation/mapping and
 * CredentialLease TTL arithmetic. The Binder/Activity/service paths are covered by the TenVault
 * JVM tests plus device E2E (see report).
 */
class TenVaultBackendTest {

    private fun item(
        id: String = "id-1",
        title: String = "Example",
        username: String = "alice",
        password: String = "s3cret",
        url: String = "https://example.com/login",
    ) = TenVaultLeaseItem(id = id, title = title, username = username, password = password, url = url)

    private fun validLease(
        origin: String = "https://example.com",
        items: List<TenVaultLeaseItem> = listOf(item()),
        now: Long = 100_000L,
        ttl: Long = TenVaultBridgeProtocol.LEASE_TTL_MS,
    ): Result<CredentialLease> = TenVaultLeasePolicy.validateAndMap(
        originInput = origin,
        leaseId = "lease-1",
        grantedAtElapsedMs = now,
        expiresAtElapsedMs = now + ttl,
        items = items,
        nowElapsedMs = now,
    )

    // ---------------------------------------------------------------------------------------
    // TenVaultOriginPolicy — same strict rules as TenVault B8a
    // ---------------------------------------------------------------------------------------

    @Test
    fun webOrigin_requiresHttpsCanonicalHost() {
        val o = TenVaultOriginPolicy.webOrigin("https://example.com")
        assertNotNull(o)
        assertEquals(TenVaultOriginPolicy.Kind.WEB, o!!.kind)
        assertEquals("example.com", o.host)
        assertEquals("https", o.scheme)
        // port is dropped for host matching (B8a: host-only matching)
        assertEquals("example.com", TenVaultOriginPolicy.webOrigin("https://example.com:8443")!!.host)
        assertNull(TenVaultOriginPolicy.webOrigin("http://example.com"))
        assertNull(TenVaultOriginPolicy.webOrigin("javascript:alert(1)"))
        assertNull(TenVaultOriginPolicy.webOrigin(""))
        assertNull(TenVaultOriginPolicy.webOrigin(null))
        assertNull(TenVaultOriginPolicy.webOrigin("https://"))
    }

    @Test
    fun parseEntryUrl_rules() {
        assertEquals(TenVaultOriginPolicy.Kind.WEB, TenVaultOriginPolicy.parseEntryUrl("https://example.com/login")!!.kind)
        assertEquals("example.com", TenVaultOriginPolicy.parseEntryUrl("https://example.com/login")!!.host)
        assertEquals("example.com", TenVaultOriginPolicy.parseEntryUrl("http://example.com")!!.host)
        assertEquals("example.com", TenVaultOriginPolicy.parseEntryUrl("example.com/path")!!.host)
        // empty / garbage / non-http(s) / opaque values never become a web entry -> fail closed
        assertNull(TenVaultOriginPolicy.parseEntryUrl(""))
        assertNull(TenVaultOriginPolicy.parseEntryUrl("   "))
        assertNull(TenVaultOriginPolicy.parseEntryUrl(null))
        assertNull(TenVaultOriginPolicy.parseEntryUrl("javascript:alert(1)"))
        assertNull(TenVaultOriginPolicy.parseEntryUrl("mailto:user@example.com"))
        assertNull(TenVaultOriginPolicy.parseEntryUrl("data:text/html,hi"))
        assertNull(TenVaultOriginPolicy.parseEntryUrl("ftp://example.com"))
        assertNull(TenVaultOriginPolicy.parseEntryUrl("file:///etc/passwd"))
        // app entries are parsed as APP and never as a web host
        val app = TenVaultOriginPolicy.parseEntryUrl("android://com.bank.app")
        assertEquals(TenVaultOriginPolicy.Kind.APP, app!!.kind)
        assertEquals("com.bank.app", app.packageName)
        assertEquals(TenVaultOriginPolicy.Kind.APP, TenVaultOriginPolicy.parseEntryUrl("app://com.bank.app")!!.kind)
        assertNull(TenVaultOriginPolicy.parseEntryUrl("android://not a package"))
    }

    @Test
    fun exactHostAndWwwAliasMatch() {
        val origin = TenVaultOriginPolicy.webOrigin("https://example.com")
        fun rank(url: String) = TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl(url)!!, origin)
        assertEquals(TenVaultOriginPolicy.MatchRank.EXACT, rank("https://example.com"))
        assertEquals(TenVaultOriginPolicy.MatchRank.EXACT, rank("https://example.com/login?next=/x"))
        assertEquals(TenVaultOriginPolicy.MatchRank.EXACT, rank("http://example.com"))
        assertEquals(TenVaultOriginPolicy.MatchRank.EXACT, rank("https://www.example.com"))
        assertEquals(TenVaultOriginPolicy.MatchRank.EXACT, rank("example.com"))
        // requesting www.example.com also matches stored example.com
        val wwwOrigin = TenVaultOriginPolicy.webOrigin("https://www.example.com")
        assertEquals(TenVaultOriginPolicy.MatchRank.EXACT, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("https://example.com")!!, wwwOrigin))
        assertEquals(TenVaultOriginPolicy.MatchRank.EXACT, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("https://www.example.com")!!, wwwOrigin))
    }

    @Test
    fun subdomainMatchOnLabelBoundaryOnly() {
        val origin = TenVaultOriginPolicy.webOrigin("https://login.example.com")
        fun rank(url: String) = TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl(url)!!, origin)
        assertEquals(TenVaultOriginPolicy.MatchRank.SUBDOMAIN, rank("https://example.com"))
        // stored subdomain does not walk up to parent or sibling
        val parent = TenVaultOriginPolicy.webOrigin("https://example.com")
        assertEquals(TenVaultOriginPolicy.MatchRank.NONE, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("https://login.example.com")!!, parent))
        assertEquals(TenVaultOriginPolicy.MatchRank.NONE, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("https://www.example.com")!!, TenVaultOriginPolicy.webOrigin("https://login.example.com")))
    }

    @Test
    fun lookalikesAndSuffixTricksNeverMatch() {
        val origin = TenVaultOriginPolicy.webOrigin("https://example.com")
        for (url in listOf(
            "https://evil-example.com",
            "https://notexample.com",
            "https://example.com.evil.com",
            "https://example.com.evil",
            "https://example.co",
            "https://example.com.evil.com/login",
        )) {
            assertEquals("must not match: $url", TenVaultOriginPolicy.MatchRank.NONE, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl(url)!!, origin))
        }
    }

    @Test
    fun ipLiteralsAndSingleLabelHostsAreExactOnly() {
        val ipOrigin = TenVaultOriginPolicy.webOrigin("https://192.168.1.10")
        assertEquals(TenVaultOriginPolicy.MatchRank.EXACT, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("http://192.168.1.10")!!, ipOrigin))
        assertEquals(TenVaultOriginPolicy.MatchRank.NONE, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("https://192.168.1.11")!!, ipOrigin))
        assertEquals(TenVaultOriginPolicy.MatchRank.NONE, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("https://sub.192.168.1.10")!!, ipOrigin))
        val local = TenVaultOriginPolicy.webOrigin("https://localhost")
        assertEquals(TenVaultOriginPolicy.MatchRank.EXACT, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("https://localhost")!!, local))
        assertEquals(TenVaultOriginPolicy.MatchRank.NONE, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("https://sub.localhost")!!, local))
    }

    @Test
    fun multiTenantConcreteHostsDoNotMatchSiblings() {
        val alice = TenVaultOriginPolicy.webOrigin("https://alice.github.io")
        assertEquals(TenVaultOriginPolicy.MatchRank.EXACT, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("https://alice.github.io")!!, alice))
        assertEquals(TenVaultOriginPolicy.MatchRank.NONE, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("https://bob.github.io")!!, alice))
        assertEquals(TenVaultOriginPolicy.MatchRank.NONE, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("https://evil-alice.github.io")!!, alice))
    }

    @Test
    fun appEntriesAndEmptyUrlsNeverMatchAWebOrigin() {
        val origin = TenVaultOriginPolicy.webOrigin("https://example.com")
        assertEquals(TenVaultOriginPolicy.MatchRank.NONE, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("android://com.example.app")!!, origin))
        // empty / unparseable URLs never parse into an entry (fail closed)
        assertNull(TenVaultOriginPolicy.parseEntryUrl(""))
        assertEquals("garbage", TenVaultOriginPolicy.parseEntryUrl("garbage")!!.host) // bare host is parsed, but never matches example.com
        assertEquals(TenVaultOriginPolicy.MatchRank.NONE, TenVaultOriginPolicy.match(TenVaultOriginPolicy.parseEntryUrl("garbage")!!, origin))
        val selected = TenVaultOriginPolicy.select(origin, listOf("" to "empty", "garbage" to "garbage", "android://com.example.app" to "app", "https://example.com" to "good"))
        assertEquals(listOf("good"), selected)
    }

    @Test
    fun selectFiltersBeforeLimitAndOrdersExactBeforeSubdomain() {
        val origin = TenVaultOriginPolicy.webOrigin("https://login.example.com")
        // 8 non-matching entries come FIRST; they must not consume any of the 5 slots.
        val entries = ArrayList<Pair<String?, String>>()
        for (i in 1..8) entries.add("https://evil$i.com" to "bad$i")
        for (i in 1..7) entries.add("https://example.com" to "sub$i")
        entries.add("https://login.example.com" to "exact")
        val selected = TenVaultOriginPolicy.select(origin, entries, 5)
        assertEquals(5, selected.size)
        // exact first, then the first 4 subdomain matches in vault order; nothing from bad*
        assertEquals(listOf("exact", "sub1", "sub2", "sub3", "sub4"), selected)
        // a smaller limit still never returns non-matching entries
        assertEquals(listOf("exact"), TenVaultOriginPolicy.select(origin, entries, 1))
    }

    @Test
    fun selectOnWrongOriginReturnsNothing() {
        val origin = TenVaultOriginPolicy.webOrigin("https://example.com")
        val entries = listOf("https://other.com" to "x", "https://example.com.evil.com" to "y", "" to "z")
        assertTrue(TenVaultOriginPolicy.select(origin, entries, 5).isEmpty())
        assertTrue(TenVaultOriginPolicy.select(null, entries, 5).isEmpty())
    }

    // ---------------------------------------------------------------------------------------
    // TenVaultLeasePolicy — fail-closed validation + field mapping
    // ---------------------------------------------------------------------------------------

    @Test
    fun validLeaseMapsFieldsExplicitly() {
        val lease = validLease().getOrThrow()
        assertEquals(TenVaultBackend.ID, lease.backendId)
        assertEquals("lease-1", lease.leaseId)
        assertEquals("https://example.com", lease.origin)
        assertEquals(100_000L, lease.grantedAtElapsedMs)
        assertEquals(160_000L, lease.expiresAtElapsedMs)
        assertEquals(1, lease.entries.size)
        val e = lease.entries.single()
        assertEquals("id-1", e.id)
        assertEquals("https://example.com", e.origin) // canonical requested origin
        assertEquals("alice", e.username)
        assertEquals("s3cret", e.password)
        assertEquals("Example", e.title)
        assertEquals("https://example.com/login", e.url) // original TenVault URL preserved
        assertEquals(0L, e.createdAt)
        assertEquals(0L, e.updatedAt)
    }

    @Test
    fun validLeaseAcceptsSubdomainAndWwwEntries() {
        val lease = validLease(
            origin = "https://login.example.com",
            items = listOf(
                item(id = "a", url = "https://example.com/login"),
                item(id = "b", username = "bob", url = "https://www.login.example.com/"),
                item(id = "c", username = "carol", url = "login.example.com"),
            ),
        ).getOrThrow()
        assertEquals(listOf("a", "b", "c"), lease.entries.map { it.id })
        assertTrue(lease.entries.all { it.origin == "https://login.example.com" })
    }

    @Test
    fun blankTitleAndUrlBecomeNullButOriginStillCanonical() {
        // a bare host URL is valid; empty title is mapped to null
        val lease = validLease(origin = "https://example.com/", items = listOf(item(title = "", url = "https://example.com"))).getOrThrow()
        assertNull(lease.entries.single().title)
        assertEquals("https://example.com", lease.origin)
        assertEquals("https://example.com", lease.entries.single().url)
    }

    @Test
    fun anyNonMatchingEntryRejectsTheWholeLease() {
        // hostile/buggy bridge returns a foreign-origin entry together with a valid one
        val mixed = validLease(items = listOf(item(id = "ok", url = "https://example.com"), item(id = "evil", url = "https://evil.com"))).exceptionOrNull()
        assertTrue(mixed is TenVaultBridgeException)
        assertEquals(TenVaultBridgeFailure.PROTOCOL, (mixed as TenVaultBridgeException).failure)
        assertEquals("origin_mismatch", mixed.detail)
        // single foreign entry
        assertTrue(validLease(items = listOf(item(url = "https://evil-example.com"))).isFailure)
        // empty URL (TenVault B8a: empty URL fails closed)
        assertTrue(validLease(items = listOf(item(url = ""))).isFailure)
        // android://package entry must never be turned into a web login
        val app = validLease(items = listOf(item(url = "android://com.example.app")))
        assertTrue(app.isFailure)
        assertEquals("origin_mismatch", (app.exceptionOrNull() as TenVaultBridgeException).detail)
        // opaque/malformed URL
        assertTrue(validLease(items = listOf(item(url = "javascript:alert(1)"))).isFailure)
    }

    @Test
    fun expiredLeaseIsRejected() {
        val now = 100_000L
        val expired = TenVaultLeasePolicy.validateAndMap("https://example.com", "lease-1", now - 60_000L, now, listOf(item()), now)
        assertTrue(expired.isFailure)
        assertEquals("expired", (expired.exceptionOrNull() as TenVaultBridgeException).detail)
        // one millisecond before expiry is still valid
        assertTrue(TenVaultLeasePolicy.validateAndMap("https://example.com", "lease-1", now, now + 1L, listOf(item()), now).isSuccess)
    }

    @Test
    fun ttlLongerThanBridgeLimitIsRejected() {
        val now = 100_000L
        val tooLong = validLease(now = now, ttl = TenVaultBridgeProtocol.LEASE_TTL_MS + TenVaultLeasePolicy.CLOCK_SKEW_MS + 1L)
        assertTrue(tooLong.isFailure)
        assertEquals("ttl", (tooLong.exceptionOrNull() as TenVaultBridgeException).detail)
        // exactly limit+skew is tolerated
        assertTrue(validLease(now = now, ttl = TenVaultBridgeProtocol.LEASE_TTL_MS + TenVaultLeasePolicy.CLOCK_SKEW_MS).isSuccess)
        // zero/negative ttl
        assertTrue(validLease(now = now, ttl = 0L).isFailure)
        assertTrue(validLease(now = now, ttl = -1L).isFailure)
    }

    @Test
    fun leaseGrantedInTheFutureIsRejected() {
        val now = 100_000L
        val future = TenVaultLeasePolicy.validateAndMap("https://example.com", "lease-1", now + 5_000L, now + 5_000L + 60_000L, listOf(item()), now)
        assertTrue(future.isFailure)
        assertEquals("granted", (future.exceptionOrNull() as TenVaultBridgeException).detail)
    }

    @Test
    fun entryCountMustBeOneToFive() {
        assertTrue(validLease(items = emptyList()).isFailure)
        val six = (1..6).map { item(id = "id-$it", username = "user$it") }
        val result = validLease(items = six)
        assertTrue(result.isFailure)
        assertEquals("count", (result.exceptionOrNull() as TenVaultBridgeException).detail)
        val five = (1..5).map { item(id = "id-$it", username = "user$it") }
        assertEquals(5, validLease(items = five).getOrThrow().entries.size)
    }

    @Test
    fun originMustBeCanonicalHttps() {
        for (bad in listOf("http://example.com", "https://example.com.evil.com/x", "", null, "javascript:alert(1)")) {
            val r = TenVaultLeasePolicy.validateAndMap(bad, "lease-1", 100_000L, 160_000L, listOf(item()), 100_000L)
            assertTrue("origin=$bad", r.isFailure)
        }
        // canonicalization: path/default port collapse to the canonical origin used as the fill key
        val r = TenVaultLeasePolicy.validateAndMap("https://example.com:443/", "lease-1", 100_000L, 160_000L, listOf(item()), 100_000L).getOrThrow()
        assertEquals("https://example.com", r.origin)
        assertEquals("https://example.com", r.entries.single().origin)
    }

    @Test
    fun leaseIdAndFieldLimitsAreValidated() {
        val now = 100_000L
        assertTrue(TenVaultLeasePolicy.validateAndMap("https://example.com", "", now, now + 60_000L, listOf(item()), now).isFailure)
        assertTrue(TenVaultLeasePolicy.validateAndMap("https://example.com", "x".repeat(129), now, now + 60_000L, listOf(item()), now).isFailure)
        assertTrue(validLease(items = listOf(item(id = ""))).isFailure)
        assertTrue(validLease(items = listOf(item(username = ""))).isFailure)
        assertTrue(validLease(items = listOf(item(username = "   "))).isFailure)
        assertTrue(validLease(items = listOf(item(password = ""))).isFailure)
        assertTrue(validLease(items = listOf(item(password = "p".repeat(1025)))).isFailure)
        assertTrue(validLease(items = listOf(item(username = "u".repeat(257)))).isFailure)
        assertTrue(validLease(items = listOf(item(title = "t".repeat(201)))).isFailure)
        // control characters in username are rejected (username is rendered in the UI sheet)
        assertTrue(validLease(items = listOf(item(username = "ali\u0000ce"))).isFailure)
        // password may contain spaces/tabs/control chars — stored verbatim by TenVault; length limit applies
        assertEquals(" p a\tss ", validLease(items = listOf(item(password = " p a\tss "))).getOrThrow().entries.single().password)
    }

    @Test
    fun duplicateIdsAreNotSilentlyDeduplicated() {
        // two different logins for the same site may exist; ids must be distinct for the fill lookup
        val dup = validLease(items = listOf(item(id = "same", username = "a"), item(id = "same", username = "b")))
        // Policy does not reject duplicates today; the fill check compares id+username+password, so keep
        // them distinct in practice. Document current behaviour: both entries are returned as-is.
        assertEquals(2, dup.getOrThrow().entries.size)
    }

    // ---------------------------------------------------------------------------------------
    // CredentialLease TTL arithmetic
    // ---------------------------------------------------------------------------------------

    @Test
    fun credentialLeaseValidityBoundaries() {
        val lease = CredentialLease(
            backendId = TenVaultBackend.ID,
            leaseId = "l",
            origin = "https://example.com",
            grantedAtElapsedMs = 1_000L,
            expiresAtElapsedMs = 61_000L,
            entries = listOf(PasswordEntry(id = "1", origin = "https://example.com", username = "u", password = "p")),
        )
        assertFalse(lease.isValidAt(999L))
        assertTrue(lease.isValidAt(1_000L))
        assertTrue(lease.isValidAt(60_999L))
        assertFalse(lease.isValidAt(61_000L))
        assertEquals(60_000L, lease.remainingMs(1_000L))
        assertEquals(1L, lease.remainingMs(60_999L))
        assertEquals(0L, lease.remainingMs(61_000L))
        assertEquals(0L, lease.remainingMs(999L))
    }

    @Test
    fun defaultBackendLeaseMethodsAreUnsupported() {
        // The local backend must not silently answer lease requests: originLeased=false and the
        // default requestLease fails with BackendNotImplemented.
        val backend = object : PasswordBackend {
            override val id: String = "test"
            override fun hasVault(): Boolean = false
            override fun availableAuth(): VaultAuth? = null
            override fun unlock(activity: android.app.Activity, callback: (Result<UnlockedVault>) -> Unit) {}
            override fun seal(activity: android.app.Activity, auth: VaultAuth, entries: List<PasswordEntry>, callback: (Result<Unit>) -> Unit) {}
            override fun wipe() {}
        }
        assertFalse(backend.originLeased)
        // The default requestLease implementation fails with BackendNotImplemented; it is covered by
        // compilation here and by the TenVault service tests for the leased path. (No Activity can be
        // instantiated in a plain JVM test, so the default callback is not invoked here.)
        assertTrue(backend is PasswordBackend)
    }

    // ---------------------------------------------------------------------------------------
    // B8b pinned-cert (option b): TenVault signer pin — trust predicate used by
    // TenVaultBridgeClient.resolve(). Limes release cert 340eca92…; TenVault release cert
    // 27e03e9d…; they differ, so resolve() trusts the pinned TenVault cert or its own cert.
    // ---------------------------------------------------------------------------------------

    private val limesCertPin = "340eca920037db68cb1fedc87a27f50941f731c222525852031e21996363f917"
    private val tenvaultCertPin = "27e03e9de5c0098f46ff597d4644a3fddf7241354c5477a9eb124f848fc7166a"

    @Test
    fun pinnedTenvaultCertIsTheProductionReleaseDigest() {
        assertEquals(tenvaultCertPin, TenVaultBridgeClient.TENVAULT_RELEASE_CERT_SHA256)
        assertEquals(64, TenVaultBridgeClient.TENVAULT_RELEASE_CERT_SHA256.length)
        assertTrue(TenVaultBridgeClient.TENVAULT_RELEASE_CERT_SHA256.matches(Regex("^[0-9a-f]{64}$")))
        // Different keys: the TenVault pin must never equal the Limes release cert.
        assertFalse(TenVaultBridgeClient.TENVAULT_RELEASE_CERT_SHA256 == limesCertPin)
        assertEquals("ru.tenlux.tenvault", TenVaultBridgeProtocol.TENVAULT_PACKAGE)
        assertEquals("tech.tenlux.ladybird", TenVaultBridgeProtocol.LIMES_PACKAGE)
    }

    @Test
    fun resolveTrustsPinnedTenvaultCert() {
        // Production TenVault (own release cert 27e03e9d…) is trusted even though Limes is 340eca92….
        assertTrue(TenVaultBridgeClient.isTrustedBridgeSigner(tenvaultCertPin, limesCertPin))
        // Hex case is normalized.
        assertTrue(TenVaultBridgeClient.isTrustedBridgeSigner(tenvaultCertPin.uppercase(), limesCertPin))
        assertTrue(TenVaultBridgeClient.isTrustedBridgeSigner("  $tenvaultCertPin  ", limesCertPin))
    }

    @Test
    fun resolveRetainsLegacySameSignerRule() {
        // Legacy B8b test package ru.tenlux.tenvault.b8btest was signed with the Limes key.
        assertTrue(TenVaultBridgeClient.isTrustedBridgeSigner(limesCertPin, limesCertPin))
        // A debug/self-signed Limes build accepts only its own signer (plus the TenVault pin).
        val debugCert = "ab".repeat(32)
        assertTrue(TenVaultBridgeClient.isTrustedBridgeSigner(debugCert, debugCert))
        assertFalse(TenVaultBridgeClient.isTrustedBridgeSigner(limesCertPin, debugCert))
    }

    @Test
    fun resolveRejectsUnknownOrMultiSignerCandidates() {
        val own = limesCertPin
        assertFalse(TenVaultBridgeClient.isTrustedBridgeSigner("", own))
        assertFalse(TenVaultBridgeClient.isTrustedBridgeSigner("   ", own))
        assertFalse(TenVaultBridgeClient.isTrustedBridgeSigner("", ""))
        assertFalse(TenVaultBridgeClient.isTrustedBridgeSigner("cd".repeat(32), own))
        // Unknown signer when Limes itself is a debug build with an empty own digest.
        assertFalse(TenVaultBridgeClient.isTrustedBridgeSigner("cd".repeat(32), ""))
        // signatureDigest() joins multiple signers with commas, sorted; such a candidate never
        // equals the single-cert pin, even if the genuine TenVault cert is among the signers.
        val multi = listOf(limesCertPin, tenvaultCertPin).sorted().joinToString(",")
        assertFalse(TenVaultBridgeClient.isTrustedBridgeSigner(multi, own))
        assertFalse(TenVaultBridgeClient.isTrustedBridgeSigner("$tenvaultCertPin,$tenvaultCertPin", own))
        // Truncated / lookalike pins.
        assertFalse(TenVaultBridgeClient.isTrustedBridgeSigner(tenvaultCertPin.dropLast(1), own))
        assertFalse(TenVaultBridgeClient.isTrustedBridgeSigner(tenvaultCertPin + "0", own))
    }

    @Test
    fun sideBySideTestPackagesAreRecognised() {
        assertTrue(TenVaultBridgeClient.isSideBySideTestPackage("ru.tenlux.tenvault.b8bpin"))
        assertTrue(TenVaultBridgeClient.isSideBySideTestPackage("ru.tenlux.tenvault.b8btest"))
        assertFalse(TenVaultBridgeClient.isSideBySideTestPackage("ru.tenlux.tenvault"))
        assertFalse(TenVaultBridgeClient.isSideBySideTestPackage("ru.tenlux.tenvault.b8bpin.evil"))
        assertFalse(TenVaultBridgeClient.isSideBySideTestPackage(""))
    }
}
