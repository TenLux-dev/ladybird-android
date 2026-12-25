function tlAbortCurrentScript(chain, needle) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("abort-current-script", function () {
        var runtime = tlScriptletRuntime;
        var hasNeedle = needle !== undefined && needle !== null && String(needle).length > 0;
        // One-argument form: the chain itself is the needle of the inline script to abort, and both
        // reads and writes of the property are trapped.
        var pattern = hasNeedle ? String(needle) : String(chain);
        var abortOnWrite = !hasNeedle;
        runtime.trapChain(chain, function (owner, property) {
            var current;
            try {
                current = owner[property];
            } catch (error) {
                current = undefined;
            }
            Object.defineProperty(owner, property, {
                configurable: true,
                enumerable: true,
                get: function () {
                    runtime.abortIfCurrentScriptMatches(pattern);
                    return current;
                },
                set: function (value) {
                    if (abortOnWrite)
                        runtime.abortIfCurrentScriptMatches(pattern);
                    current = value;
                }
            });
            return true;
        });
    });
}
