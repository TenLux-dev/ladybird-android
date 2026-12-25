function tlRemoveClass(classes, selector) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("remove-class", function () {
        var runtime = tlScriptletRuntime;
        var names = String(classes === undefined || classes === null ? "" : classes).split(/[\s|]+/).filter(function (name) {
            return name.length > 0;
        });
        if (names.length === 0)
            return;
        var query = selector === undefined || selector === null || selector === "" ? "*" : String(selector);
        var tracked = new WeakSet();

        function scrub(element) {
            if (!element || !element.classList)
                return;
            for (var i = 0; i < names.length; i++) {
                try {
                    if (element.classList.contains(names[i]))
                        element.classList.remove(names[i]);
                } catch (error) {
                }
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
                scrub(found[i]);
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
                        if (tracked.has(target))
                            scrub(target);
                        else if (runtime.matchesSelector(target, query)) {
                            tracked.add(target);
                            scrub(target);
                        }
                    } else {
                        for (var j = 0; j < record.addedNodes.length; j++) {
                            var node = record.addedNodes[j];
                            if (!node || node.nodeType !== 1)
                                continue;
                            if (tracked.has(node) || runtime.matchesSelector(node, query)) {
                                tracked.add(node);
                                scrub(node);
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
                    attributes: true,
                    attributeFilter: ["class"]
                });
            } catch (error) {
                runtime.warn("remove-class", error);
            }
        });
    });
}
