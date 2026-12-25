function tlNoSetTimeoutIf(pattern, delay) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("no-setTimeout-if", function () {
        var runtime = tlScriptletRuntime;
        var previous = globalThis.setTimeout;
        if (typeof previous !== "function")
            return;
        var wantedDelay = runtime.parseDelay(delay);
        globalThis.setTimeout = function (handler, timeout) {
            try {
                if (runtime.timerMatches(pattern, handler, timeout, wantedDelay)) {
                    runtime.log("no-setTimeout-if", typeof handler === "function" ? "function" : handler);
                    return 0;
                }
            } catch (error) {
                runtime.warn("no-setTimeout-if", error);
            }
            return previous.apply(this, arguments);
        };
    });
}
