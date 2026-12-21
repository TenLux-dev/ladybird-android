function tlAdjustSetTimeout(pattern, delay, boost) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("adjust-setTimeout", function () {
        var runtime = tlScriptletRuntime;
        var previous = globalThis.setTimeout;
        if (typeof previous !== "function")
            return;
        var wantedDelay = runtime.parseDelay(delay);
        var factor = Number(boost);
        if (!Number.isFinite(factor) || factor <= 0)
            factor = 0.05;
        globalThis.setTimeout = function (handler, timeout) {
            var args = runtime.sliceArgs(arguments, 0);
            try {
                if (runtime.timerMatches(pattern, handler, timeout, wantedDelay)) {
                    var numeric = Number(timeout);
                    if (!Number.isFinite(numeric) || numeric < 0)
                        numeric = 0;
                    var adjusted = numeric * factor;
                    if (adjusted < 0)
                        adjusted = 0;
                    if (adjusted > 2147483647)
                        adjusted = 2147483647;
                    args[1] = adjusted;
                    runtime.log("adjust-setTimeout", "delay " + numeric + " -> " + adjusted);
                }
            } catch (error) {
                runtime.warn("adjust-setTimeout", error);
            }
            return previous.apply(this, args);
        };
    });
}
