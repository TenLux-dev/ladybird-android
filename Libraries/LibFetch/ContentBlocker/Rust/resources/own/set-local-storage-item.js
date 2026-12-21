function tlSetLocalStorageItem(key, rawValue) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("set-local-storage-item", function () {
        var storage;
        try {
            storage = globalThis.localStorage;
        } catch (error) {
            return;
        }
        tlScriptletRuntime.setStorageItem(storage, key, rawValue);
    });
}
