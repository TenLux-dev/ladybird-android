function tlJsonPrune(prunePaths, needlePaths) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("json-prune", function () {
        var runtime = tlScriptletRuntime;
        var prune = runtime.jsonPruneText(prunePaths, needlePaths);
        var previous = JSON.parse;
        if (typeof previous !== "function")
            return;
        JSON.parse = function (text, reviver) {
            var result = previous.apply(this, arguments);
            try {
                prune(result);
            } catch (error) {
                runtime.warn("json-prune", error);
            }
            return result;
        };
    });
}
