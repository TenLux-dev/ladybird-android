function tlAbortOnPropertyWrite(chain) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("abort-on-property-write", function () {
        tlScriptletRuntime.trapChain(chain, function (owner, property) {
            var current;
            try {
                current = owner[property];
            } catch (error) {
                current = undefined;
            }
            Object.defineProperty(owner, property, {
                configurable: true,
                enumerable: true,
                get: function () { return current; },
                set: function () {
                    throw tlScriptletRuntime.referenceError("abort-on-property-write");
                }
            });
            return true;
        });
    });
}
