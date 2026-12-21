function tlNoWindowOpenIf(pattern) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("no-window-open-if", function () {
        var runtime = tlScriptletRuntime;
        var previous = globalThis.open;
        if (typeof previous !== "function")
            return;
        globalThis.open = function (url) {
            try {
                var target = url === undefined || url === null ? "" : String(url);
                if (runtime.isMatchAll(pattern) || runtime.matches(pattern, target)) {
                    runtime.log("no-window-open-if", target);
                    return null;
                }
            } catch (error) {
                runtime.warn("no-window-open-if", error);
            }
            return previous.apply(this, arguments);
        };
    });
}
