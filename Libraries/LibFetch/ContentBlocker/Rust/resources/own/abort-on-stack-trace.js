function tlAbortOnStackTrace(chain, needle) {
    // Copyright (c) 2026-present, the TenLux developers.
    // SPDX-License-Identifier: BSD-2-Clause
    "use strict";
    tlScriptletRuntime.run("abort-on-stack-trace", function () {
        var runtime = tlScriptletRuntime;
        var pattern = needle === undefined || needle === null ? "" : String(needle);
        runtime.trapChain(chain, function (owner, property) {
            var raw;
            var wrapped = null;
            var hasRaw = false;
            try {
                raw = owner[property];
                hasRaw = true;
            } catch (error) {
                raw = undefined;
            }
            function wrap(value) {
                if (typeof value !== "function")
                    return value;
                function checkStack() {
                    var stack = "";
                    try {
                        stack = String(new Error().stack || "");
                    } catch (error) {
                    }
                    if (runtime.matches(pattern, stack))
                        throw runtime.referenceError("abort-on-stack-trace");
                }
                if (typeof Proxy === "function") {
                    // A Proxy keeps the function's static properties (Promise.resolve, ...) and its
                    // construct behaviour intact.
                    return new Proxy(value, {
                        apply: function (target, thisArgument, args) {
                            checkStack();
                            return Reflect.apply(target, thisArgument, args);
                        },
                        construct: function (target, args, newTarget) {
                            checkStack();
                            return Reflect.construct(target, args, newTarget);
                        }
                    });
                }
                var wrapper = function () {
                    checkStack();
                    if (new.target)
                        return Reflect.construct(value, arguments, new.target);
                    return Reflect.apply(value, this, arguments);
                };
                try {
                    Object.defineProperty(wrapper, "name", { configurable: true, value: value.name });
                } catch (error) {
                }
                try {
                    Object.defineProperty(wrapper, "length", { configurable: true, value: value.length });
                } catch (error) {
                }
                try {
                    wrapper.prototype = value.prototype;
                } catch (error) {
                }
                return wrapper;
            }
            Object.defineProperty(owner, property, {
                configurable: true,
                enumerable: true,
                get: function () {
                    if (!hasRaw)
                        return undefined;
                    if (typeof raw !== "function")
                        return raw;
                    if (wrapped === null || wrapped.original !== raw) {
                        wrapped = wrap(raw);
                        wrapped.original = raw;
                    }
                    return wrapped;
                },
                set: function (value) {
                    raw = value;
                    hasRaw = true;
                    wrapped = null;
                }
            });
            return true;
        });
    });
}
