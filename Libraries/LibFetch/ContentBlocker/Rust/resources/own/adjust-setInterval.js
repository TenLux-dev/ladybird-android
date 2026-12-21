function tlAdjustSetInterval(pattern, delay, boost) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("adjust-setInterval", function () {
        var runtime = tlScriptletRuntime;
        var previous = globalThis.setInterval;
        if (typeof previous !== "function")
            return;
        var wantedDelay = runtime.parseDelay(delay);
        var factor = Number(boost);
        if (!Number.isFinite(factor) || factor <= 0)
            factor = 0.05;
        globalThis.setInterval = function (handler, timeout) {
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
                    runtime.log("adjust-setInterval", "delay " + numeric + " -> " + adjusted);
                }
            } catch (error) {
                runtime.warn("adjust-setInterval", error);
            }
            return previous.apply(this, args);
        };
    });
}
