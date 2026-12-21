function tlNoXhrIf(pattern) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("no-xhr-if", function () {
        var runtime = tlScriptletRuntime;
        if (typeof XMLHttpRequest !== "function" || !XMLHttpRequest.prototype)
            return;
        var previousOpen = XMLHttpRequest.prototype.open;
        var previousSend = XMLHttpRequest.prototype.send;
        if (typeof previousOpen !== "function" || typeof previousSend !== "function")
            return;
        var spec = runtime.parseRequestPattern(pattern);
        var blocked = new WeakMap();

        XMLHttpRequest.prototype.open = function (method, url) {
            var hit = false;
            try {
                hit = spec.matches(url, method);
            } catch (error) {
                hit = false;
            }
            if (hit)
                blocked.set(this, true);
            else
                blocked.delete(this);
            return previousOpen.apply(this, arguments);
        };

        XMLHttpRequest.prototype.send = function () {
            if (blocked.get(this) !== true)
                return previousSend.apply(this, arguments);
            var xhr = this;
            runtime.log("no-xhr-if", "suppressed send()");
            try {
                Object.defineProperty(xhr, "readyState", { configurable: true, get: function () { return 4; } });
                Object.defineProperty(xhr, "status", { configurable: true, get: function () { return 0; } });
                Object.defineProperty(xhr, "statusText", { configurable: true, get: function () { return ""; } });
                Object.defineProperty(xhr, "responseText", { configurable: true, get: function () { return ""; } });
                Object.defineProperty(xhr, "response", { configurable: true, get: function () { return ""; } });
            } catch (error) {
            }
            var fire = function (type) {
                try {
                    if (typeof Event === "function" && typeof xhr.dispatchEvent === "function") {
                        xhr.dispatchEvent(new Event(type));
                    } else {
                        var handler = xhr["on" + type];
                        if (typeof handler === "function")
                            handler.call(xhr, { type: type, target: xhr });
                    }
                } catch (error) {
                }
            };
            var deliver = function () {
                fire("readystatechange");
                fire("error");
                fire("loadend");
            };
            try {
                if (typeof queueMicrotask === "function")
                    queueMicrotask(deliver);
                else
                    runtime.nativeSetTimeout(deliver, 0);
            } catch (error) {
                deliver();
            }
            return undefined;
        };
    });
}
