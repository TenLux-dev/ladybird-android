function tlSetConstant(chain, rawValue) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("set-constant", function () {
        var value = tlScriptletRuntime.parseConstant(rawValue);
        tlScriptletRuntime.trapChain(chain, function (owner, property) {
            Object.defineProperty(owner, property, {
                configurable: false,
                enumerable: true,
                get: function () { return value; },
                set: function () { }
            });
            return true;
        });
    });
}
