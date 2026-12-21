function tlAbortOnPropertyRead(chain) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("abort-on-property-read", function () {
        tlScriptletRuntime.trapChain(chain, function (owner, property) {
            Object.defineProperty(owner, property, {
                configurable: true,
                enumerable: true,
                get: function () {
                    throw tlScriptletRuntime.referenceError("abort-on-property-read");
                },
                set: function () { }
            });
            return true;
        });
    });
}
