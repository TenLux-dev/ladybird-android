function tlAddEventListenerDefuser(typePattern, listenerPattern) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    var allArgs = tlScriptletRuntime.sliceArgs(arguments, 0);
    tlScriptletRuntime.run("addEventListener-defuser", function () {
        var runtime = tlScriptletRuntime;
        var previous = EventTarget.prototype.addEventListener;
        if (typeof previous !== "function")
            return;
        // Extended form: `type, listenerPattern, elements, selector` only defuses listeners added
        // on elements matching the selector.
        var elementsMode = allArgs[2] === "elements" && allArgs[3] !== undefined && allArgs[3] !== "";
        var selector = elementsMode ? String(allArgs[3]) : "";
        EventTarget.prototype.addEventListener = function (type, listener, options) {
            try {
                var typeText = String(type);
                if (runtime.isMatchAll(typePattern) || runtime.matches(typePattern, typeText)) {
                    var text;
                    if (typeof listener === "function") {
                        text = Function.prototype.toString.call(listener);
                    } else if (listener && typeof listener.handleEvent === "function") {
                        text = Function.prototype.toString.call(listener.handleEvent);
                    } else {
                        text = String(listener);
                    }
                    var listenerOk = runtime.isMatchAll(listenerPattern) || runtime.matches(listenerPattern, text);
                    var elementsOk = !elementsMode || (this && this.nodeType === 1 && runtime.matchesSelector(this, selector));
                    if (listenerOk && elementsOk) {
                        runtime.log("addEventListener-defuser", typeText);
                        return undefined;
                    }
                }
            } catch (error) {
                runtime.warn("addEventListener-defuser", error);
            }
            return previous.apply(this, arguments);
        };
    });
}
