/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context

/**
 * B8b: user-visible switch for the password autofill source.
 *
 * Default is [TenVaultBackend.ID] disabled — the existing local store
 * (`LocalVaultBackend` + `PasswordSession`) is used for everything, exactly as in 0.4.4.
 * When the user explicitly enables TenVault in Настройки → «Автозаполнение паролей»:
 *  - the in-page pill asks TenVault for an origin-scoped, confirmed, 60-second lease
 *    ([TenVaultBackend.requestLease]) instead of reading the local vault;
 *  - the local vault file, keys, index and the Passwords screen stay untouched (rollback =
 *    switch the setting back; nothing is migrated or deleted);
 *  - saving new/changed web passwords from Limes forms into the local vault is disabled in
 *    this slice (read-only fill; TenVault remains the single source of truth). Save UI/flow
 *    is not silently redirected to local storage.
 *
 * Stored in its own tiny SharedPreferences file (no secrets — one boolean).
 */
object PasswordBackendPrefs {
    private const val PREFS = "password_backend_prefs"
    private const val KEY_TENVAULT = "tenvault_fill_enabled"

    /** true — use TenVault leases for in-page autofill; false (default) — local vault. */
    fun isTenVaultEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_TENVAULT, false)

    fun setTenVaultEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_TENVAULT, enabled).apply()
    }
}
