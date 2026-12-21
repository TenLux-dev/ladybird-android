function tlSetAttr(selector, attribute, value) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("set-attr", function () {
        var runtime = tlScriptletRuntime;
        if (!selector || !attribute)
            return;
        var query = String(selector);
        var attr = String(attribute);
        var wanted = value === undefined || value === null ? "" : String(value);
        var tracked = new WeakSet();

        // `[data-src]` copies the value of another attribute of the same element; anything else is
        // the literal attribute value.
        function desiredValue(element) {
            if (wanted.length >= 3 && wanted.charAt(0) === "[" && wanted.charAt(wanted.length - 1) === "]")
                return element.getAttribute(wanted.slice(1, -1));
            return wanted;
        }

        function apply(element) {
            if (!element || typeof element.getAttribute !== "function")
                return;
            try {
                var valueToSet = desiredValue(element);
                if (valueToSet === null)
                    return;
                if (element.getAttribute(attr) !== valueToSet)
                    element.setAttribute(attr, valueToSet);
            } catch (error) {
            }
        }

        function scan(root) {
            var found;
            try {
                found = root.querySelectorAll(query);
            } catch (error) {
                return;
            }
            for (var i = 0; i < found.length; i++) {
                tracked.add(found[i]);
                apply(found[i]);
            }
        }

        runtime.domReady(function () {
            scan(document);
            if (typeof MutationObserver !== "function")
                return;
            var observer = new MutationObserver(function (records) {
                for (var i = 0; i < records.length; i++) {
                    var record = records[i];
                    if (record.type === "attributes") {
                        var target = record.target;
                        if (record.attributeName === attr || tracked.has(target))
                            apply(target);
                    } else {
                        for (var j = 0; j < record.addedNodes.length; j++) {
                            var node = record.addedNodes[j];
                            if (!node || node.nodeType !== 1)
                                continue;
                            if (runtime.matchesSelector(node, query)) {
                                tracked.add(node);
                                apply(node);
                            }
                            scan(node);
                        }
                    }
                }
            });
            try {
                observer.observe(document.documentElement || document, {
                    subtree: true,
                    childList: true,
                    attributes: true
                });
            } catch (error) {
                runtime.warn("set-attr", error);
            }
        });
    });
}
