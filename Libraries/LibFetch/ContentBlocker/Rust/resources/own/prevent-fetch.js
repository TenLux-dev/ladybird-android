function tlPreventFetch(pattern) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("prevent-fetch", function () {
        var runtime = tlScriptletRuntime;
        var previous = globalThis.fetch;
        if (typeof previous !== "function")
            return;
        var spec = runtime.parseRequestPattern(pattern);
        globalThis.fetch = function (input, init) {
            try {
                var url = "";
                if (typeof input === "string")
                    url = input;
                else if (input && typeof input.url === "string")
                    url = input.url;
                else if (input !== undefined && input !== null)
                    url = String(input);
                var method = "GET";
                if (init && init.method !== undefined)
                    method = String(init.method);
                else if (input && typeof input === "object" && typeof input.method === "string")
                    method = input.method;
                if (spec.matches(url, method)) {
                    runtime.log("prevent-fetch", url);
                    return Promise.resolve(runtime.fakeFetchResponse());
                }
            } catch (error) {
                runtime.warn("prevent-fetch", error);
            }
            return previous.apply(this, arguments);
        };
    });
}
