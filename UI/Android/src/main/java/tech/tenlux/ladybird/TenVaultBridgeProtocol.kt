/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

/**
 * B8b: wire protocol of the Limes ↔ TenVault lease bridge (manual Binder transactions, no AIDL
 * so both apps compile independently with the same small constants).
 *
 * The same constants live in TenVault
 * (`ru.tenlux.tenvault.bridge.TenVaultBridgeProtocol`) and MUST stay in sync.
 *
 * Security model (see `B8B-TENVAULT-BACKEND-240.md`, `B8B-PINNED-CERT-240.md`):
 *  - B8b pinned-cert (option b): Limes (`340eca92…`) and TenVault (`27e03e9d…`) are signed with
 *    DIFFERENT TenLux release keys, so a signature permission cannot work in production; and no
 *    Android permission is used at all (a `normal` one would be auto-grantable and its grant is
 *    install-order dependent). The TenVault service is exported without a permission, and on
 *    every transaction TenVault pins the caller: package `tech.tenlux.ladybird`, its UID equal to
 *    the Binder calling UID, and its single signing cert SHA-256 == the Limes release pin.
 *    Symmetrically Limes only binds a service package signed with the pinned TenVault cert
 *    [TenVaultBridgeClient.TENVAULT_RELEASE_CERT_SHA256] (or, legacy test-only, its own cert);
 *  - a request carries only the requesting https origin, a random request id and the caller
 *    package name — never a password, DEK, master password or a vault dump request;
 *  - TenVault shows its own explicit confirmation (origin + matched entries, FLAG_SECURE);
 *    only after the user approves does the reply carry up to [MAX_ENTRIES] entries that
 *    strictly match that origin, under a lease that expires after [LEASE_TTL_MS];
 *  - nothing is cached or written by Limes: entries live in memory only for the lease TTL.
 */
object TenVaultBridgeProtocol {
    const val ACTION = "ru.tenlux.tenvault.action.BRIDGE"
    const val DESCRIPTOR = "ru.tenlux.tenvault.bridge.ITenVaultBridge"
    const val PROTOCOL_VERSION = 1

    /** Production TenVault package; the test-only side-by-side package also serves the action. */
    const val TENVAULT_PACKAGE = "ru.tenlux.tenvault"

    /** The only Limes caller package accepted by the TenVault bridge service. */
    const val LIMES_PACKAGE = "tech.tenlux.ladybird"

    // Transaction codes (manual Binder protocol; 1..3 are our own, never IBinder built-ins).
    const val TRANSACT_PING = 1
    const val TRANSACT_REQUEST_LEASE = 2
    const val TRANSACT_REVOKE_LEASE = 3

    // Reply status codes.
    const val STATUS_OK = 0
    const val STATUS_DENIED = 1
    const val STATUS_LOCKED = 2
    const val STATUS_NO_VAULT = 3
    const val STATUS_RATE_LIMITED = 4
    const val STATUS_BAD_REQUEST = 5
    const val STATUS_INTERNAL_ERROR = 6

    // Vault state reported by PING.
    const val VAULT_STATE_UNLOCKED = 0
    const val VAULT_STATE_LOCKED = 1
    const val VAULT_STATE_NONE = 2

    /** Lease lifetime granted by TenVault; Limes refuses anything longer (plus small clock skew). */
    const val LEASE_TTL_MS = 60_000L

    /** How long the TenVault confirmation dialog waits for the user before auto-denying. */
    const val CONFIRM_TIMEOUT_MS = 90_000L

    const val MAX_ENTRIES = 5
    const val MAX_ORIGIN_CHARS = 512
    const val MAX_ID_CHARS = 128
    const val MAX_LOGIN_CHARS = 256
    const val MAX_TITLE_CHARS = 200
    const val MAX_URL_CHARS = 2048
    const val MAX_PASSWORD_CHARS = 1024
}
