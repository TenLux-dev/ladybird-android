function tlRemoveCookie(pattern) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("remove-cookie", function () {
        var runtime = tlScriptletRuntime;
        var clean = function () {
            var cookieString = "";
            try {
                cookieString = String(document.cookie || "");
            } catch (error) {
                return;
            }
            if (cookieString.length === 0)
                return;
            var parts = cookieString.split(";");
            for (var i = 0; i < parts.length; i++) {
                var part = parts[i].replace(/^\s+/, "");
                var equals = part.indexOf("=");
                var name = equals === -1 ? part : part.slice(0, equals);
                if (name.length === 0)
                    continue;
                if (runtime.isMatchAll(pattern) || runtime.matches(pattern, name)) {
                    runtime.expireCookie(name);
                    runtime.log("remove-cookie", name);
                }
            }
        };
        clean();
        runtime.domReady(clean);
    });
}
