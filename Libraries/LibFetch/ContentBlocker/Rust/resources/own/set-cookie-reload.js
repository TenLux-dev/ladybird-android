function tlSetCookieReload(name, rawValue, path) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    var extraArgs = tlScriptletRuntime.sliceArgs(arguments, 3);
    tlScriptletRuntime.run("set-cookie-reload", function () {
        tlScriptletRuntime.applyCookie(name, rawValue, path, extraArgs, true);
    });
}
