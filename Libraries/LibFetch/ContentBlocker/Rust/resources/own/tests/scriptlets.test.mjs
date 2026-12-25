// Copyright (c) 2026-present, the TenLux developers.
// SPDX-License-Identifier: BSD-2-Clause
//
// Behavioural tests for the first-party TenLux scriptlet library, using a small fake page
// environment on top of node:vm. Run from anywhere:
//
//     node --test Libraries/LibFetch/ContentBlocker/Rust/resources/own/tests/scriptlets.test.mjs
//     node Libraries/LibFetch/ContentBlocker/Rust/resources/own/tests/scriptlets.test.mjs
//
// No dependencies besides Node.js (tested with v24).

import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import test from "node:test";
import vm from "node:vm";
import { fileURLToPath } from "node:url";

const TESTS_DIR = path.dirname(fileURLToPath(import.meta.url));
const LIB_DIR = path.resolve(TESTS_DIR, "..");
const runtimeSource = fs.readFileSync(path.join(LIB_DIR, "tl-runtime.fn"), "utf8");

function sourceOf(fileName) {
    return fs.readFileSync(path.join(LIB_DIR, fileName), "utf8");
}

function createPage({ cookies = "" } = {}) {
    const timers = [];
    const microtasks = [];
    const reloads = { count: 0 };
    const cookieJar = new Map();
    for (const pair of cookies.split(";")) {
        const piece = pair.trim();
        if (!piece) continue;
        const eq = piece.indexOf("=");
        cookieJar.set(eq < 0 ? piece : piece.slice(0, eq), eq < 0 ? "" : piece.slice(eq + 1));
    }

    class FakeEvent {
        constructor(type) { this.type = type; }
    }
    class FakeEventTarget {
        constructor() { this.__listeners = []; }
        addEventListener(type, listener, options) {
            this.__listeners.push({ type, listener, options });
        }
        dispatchEvent(event) {
            for (const entry of this.__listeners) {
                if (entry.type !== event.type) continue;
                const handler = typeof entry.listener === "function" ? entry.listener : entry.listener.handleEvent;
                handler.call(this, event);
            }
            const propertyHandler = this["on" + event.type];
            if (typeof propertyHandler === "function") propertyHandler.call(this, event);
            return true;
        }
    }
    class FakeResponse {
        constructor(body, init = {}) {
            this.body = body;
            this.status = init.status ?? 200;
            this.ok = this.status >= 200 && this.status < 300;
            this.headers = init.headers ?? {};
        }
        async text() { return String(this.body); }
        async json() { return JSON.parse(String(this.body || "null")); }
    }
    class FakeXMLHttpRequest extends FakeEventTarget {
        constructor() {
            super();
            this.readyState = 0;
            this.status = 0;
            this.sent = [];
        }
        open(method, url) {
            this.method = method;
            this.url = url;
            this.readyState = 1;
        }
        send(body) {
            this.sent.push(body);
            this.readyState = 4;
            this.status = 200;
        }
    }
    const storage = (map) => ({
        getItem(key) { return map.has(String(key)) ? map.get(String(key)) : null; },
        setItem(key, value) { map.set(String(key), String(value)); },
        removeItem(key) { map.delete(String(key)); },
    });
    const localMap = new Map();
    const sessionMap = new Map();

    const document = {
        readyState: "complete",
        currentScript: null,
        addEventListener() {},
        documentElement: { querySelectorAll() { return []; } },
        querySelectorAll() { return []; },
        createElement(tag) { return { tagName: String(tag).toUpperCase() }; },
    };
    Object.defineProperty(document, "cookie", {
        configurable: true,
        get() { return [...cookieJar].map(([key, value]) => key + "=" + value).join("; "); },
        set(value) {
            const parts = String(value).split(";").map((part) => part.trim());
            const first = parts[0];
            const eq = first.indexOf("=");
            const name = eq < 0 ? first : first.slice(0, eq);
            const val = eq < 0 ? "" : first.slice(eq + 1);
            const expired = parts.some((part) => /^max-age=0$/i.test(part) || /^expires=Thu, 01 Jan 1970/i.test(part));
            if (!name) return;
            if (expired) cookieJar.delete(name);
            else cookieJar.set(name, val);
        },
    });

    let nextTimerId = 1;
    const sandbox = {
        console: { debug() {}, warn() {}, log() {} },
        EventTarget: FakeEventTarget,
        Event: FakeEvent,
        Response: FakeResponse,
        XMLHttpRequest: FakeXMLHttpRequest,
        document,
        localStorage: storage(localMap),
        sessionStorage: storage(sessionMap),
        location: { reload() { reloads.count++; } },
        setTimeout(handler, delay, ...args) {
            timers.push({ kind: "timeout", handler, delay, args });
            return nextTimerId++;
        },
        setInterval(handler, delay, ...args) {
            timers.push({ kind: "interval", handler, delay, args });
            return nextTimerId++;
        },
        async fetch(input) {
            return "network:" + (typeof input === "string" ? input : input.url);
        },
        open(url) { return { opened: url }; },
        queueMicrotask(callback) { microtasks.push(callback); },
        Promise, JSON, Object, Array, String, Number, Boolean, Date, RegExp, Math, Error, ReferenceError, TypeError, Symbol,
        Map, WeakMap, WeakSet, Function, Reflect, isFinite, isNaN, ArrayBuffer,
    };
    sandbox.Blob = class Blob {};
    sandbox.globalThis = sandbox;
    sandbox.window = sandbox;
    sandbox.self = sandbox;
    const context = vm.createContext(sandbox);
    return {
        sandbox, context, timers, microtasks, reloads, document, cookieJar, localMap, sessionMap,
        run(code) { return vm.runInContext(code, context); },
    };
}

function loadScriptlets(page, ...files) {
    page.run(runtimeSource + "\n" + files.map(sourceOf).join("\n"));
}

test("set-constant: tokens, nested chains and writes", () => {
    const page = createPage();
    loadScriptlets(page, "set-constant.js");
    page.run('tlSetConstant("adblockTestValue", "true")');
    assert.equal(page.sandbox.adblockTestValue, true);
    page.run('adblockTestValue = 5');
    assert.equal(page.sandbox.adblockTestValue, true);

    page.run('tlSetConstant("tlTestNumber", "-1")');
    assert.equal(page.sandbox.tlTestNumber, -1);
    page.run('tlSetConstant("tlTestNoop", "noopFunc")');
    assert.equal(typeof page.sandbox.tlTestNoop, "function");
    assert.equal(page.sandbox.tlTestNoop(), undefined);
    page.run('tlSetConstant("tlTestString", "\'\'")');
    assert.equal(page.sandbox.tlTestString, "");

    // Missing intermediate objects become writable placeholders that keep trapping.
    page.run('tlSetConstant("Ya.Context", "emptyObj")');
    assert.equal(typeof page.sandbox.Ya.Context, "object");
    page.run('Ya = { other: 1 }');
    assert.equal(page.sandbox.Ya.other, 1);
    assert.equal(typeof page.sandbox.Ya.Context, "object");
    page.run('Ya.Context = 42');
    assert.equal(typeof page.sandbox.Ya.Context, "object");
});

test("abort-on-property-read / abort-on-property-write", () => {
    const page = createPage();
    loadScriptlets(page, "abort-on-property-read.js", "abort-on-property-write.js");
    page.run('tlAbortOnPropertyRead("pageVars.itemAc")');
    assert.throws(() => page.run("pageVars.itemAc"), /TenLux scriptlet/);
    page.run("pageVars = { itemAc: 1 }");
    assert.throws(() => page.run("pageVars.itemAc"), /TenLux scriptlet/);

    page.run('tlAbortOnPropertyWrite("yaads")');
    assert.equal(page.sandbox.yaads, undefined);
    assert.throws(() => page.run("yaads = 123"), ReferenceError);
    assert.equal(page.sandbox.yaads, undefined);
});

test("abort-current-script: aborts only the matching inline script", () => {
    const page = createPage();
    loadScriptlets(page, "abort-current-script.js");
    page.run('tlAbortCurrentScript("document.createElement", "AdBlock")');
    assert.equal(page.run('document.createElement("div").tagName'), "DIV");

    page.document.currentScript = { src: "", text: "var e = document.createElement('div'); // AdBlock check" };
    assert.throws(() => page.run('document.createElement("div")'), /TenLux scriptlet/);
    page.document.currentScript = { src: "", text: "document.createElement('div'); // something else" };
    assert.equal(page.run('document.createElement("div").tagName'), "DIV");
    // External scripts have no inline text and are never matched.
    page.document.currentScript = { src: "https://example.com/app.js", text: "" };
    assert.equal(page.run('document.createElement("div").tagName'), "DIV");
    page.document.currentScript = null;

    // One-argument form traps writes from the inline script that mentions the chain.
    page.run('tlAbortCurrentScript("document.oncontextmenu")');
    page.document.currentScript = { src: "", text: "document.oncontextmenu = function () { return false; };" };
    assert.throws(() => page.run("document.oncontextmenu = function () {}"), /TenLux scriptlet/);
    page.document.currentScript = null;
    page.run("document.oncontextmenu = function () {}");
});

test("set-local-storage-item / set-session-storage-item", () => {
    const page = createPage();
    loadScriptlets(page, "set-local-storage-item.js", "set-session-storage-item.js");
    page.run('tlSetLocalStorageItem("hideCookie", "1")');
    page.run('tlSetLocalStorageItem("user_consents", "emptyArr")');
    page.run('tlSetLocalStorageItem("browser-ids", "$remove$")');
    assert.equal(page.localMap.get("hideCookie"), "1");
    assert.equal(page.localMap.get("user_consents"), "[]");
    assert.equal(page.localMap.has("browser-ids"), false);
    page.run('tlSetLocalStorageItem("fdx_enable_new_detail_page", "true")');
    assert.equal(page.localMap.get("fdx_enable_new_detail_page"), "true");

    page.run('tlSetSessionStorageItem("acceptCookies", "true")');
    page.run('tlSetSessionStorageItem("countPageSeen", "$remove$")');
    assert.equal(page.sessionMap.get("acceptCookies"), "true");
    assert.equal(page.sessionMap.has("countPageSeen"), false);
});

test("set-cookie / set-cookie-reload", () => {
    const page = createPage();
    loadScriptlets(page, "set-cookie.js", "set-cookie-reload.js");
    page.run('tlSetCookie("aabtesting", "1")');
    assert.equal(page.cookieJar.get("aabtesting"), "1");
    page.run('tlSetCookie("cookie_config", "emptyObj", "/", "alipay.com")');
    assert.equal(page.cookieJar.get("cookie_config"), "{}");
    page.document.__lastCookie = page.sandbox.document.cookie;
    page.run('tlSetCookie("old_cookie", "$remove$")');
    assert.equal(page.cookieJar.has("old_cookie"), false);

    // The domain argument is passed through to document.cookie.
    let written = "";
    Object.defineProperty(page.document, "cookie", {
        configurable: true,
        get() { return "other=1"; },
        set(value) { written = value; },
    });
    page.run('tlSetCookie("mx_consent", "denied", "/", "mixcloud.com")');
    assert.equal(written, "mx_consent=denied; path=/; domain=mixcloud.com");

    // set-cookie-reload reloads once, then sees the cookie and stops.
    const second = createPage();
    loadScriptlets(second, "set-cookie-reload.js");
    second.run('tlSetCookieReload("accept_cookies", "true")');
    assert.equal(second.cookieJar.get("accept_cookies"), "true");
    assert.equal(second.reloads.count, 1);
    second.run('tlSetCookieReload("accept_cookies", "true")');
    assert.equal(second.reloads.count, 1);
});

test("no-setTimeout-if / adjust-setTimeout / no-setInterval-if / adjust-setInterval", () => {
    const page = createPage();
    loadScriptlets(page, "no-setTimeout-if.js", "adjust-setTimeout.js", "no-setInterval-if.js", "adjust-setInterval.js");
    page.run('tlAdjustSetInterval("countdown", "*", "0.02")');
    page.run('tlAdjustSetTimeout("antyadb", "5000", "0.001")');
    page.run('tlNoSetTimeoutIf("checkAds", "2000")');
    page.run('tlNoSetIntervalIf("fab")');

    page.run('setInterval(function countdown() {}, 1000)');
    page.run('setTimeout(function antyadb() {}, 5000)');
    page.run('setTimeout(function other() {}, 5000)');
    page.run('setTimeout(function checkAds() {}, 2000)');
    page.run('setTimeout(function checkAds() {}, 1000)');
    page.run('setInterval(function fab() {}, 500)');

    const delays = page.timers.map((timer) => `${timer.kind}:${timer.delay}`);
    assert.deepEqual(delays, ["interval:20", "timeout:5", "timeout:5000", "timeout:1000"]);
    assert.equal(page.run('setTimeout(function checkAds() {}, 2000)'), 0);
});

test("prevent-fetch / no-fetch-if alias behaviour and method matching", async () => {
    const page = createPage();
    loadScriptlets(page, "prevent-fetch.js");
    page.run('tlPreventFetch("www3.doubleclick.net")');
    const blocked = await page.run('fetch("https://www3.doubleclick.net/ads.js")');
    assert.equal(blocked.ok, true);
    assert.equal(await blocked.text(), "");
    assert.equal(await page.run('fetch("https://example.org/app.js")'), "network:https://example.org/app.js");

    const headPage = createPage();
    loadScriptlets(headPage, "prevent-fetch.js");
    headPage.run('tlPreventFetch("/example\\\\.com/ method:HEAD")');
    const headBlocked = await headPage.run('fetch("https://stats.example.com/ping", { method: "HEAD" })');
    assert.equal(headBlocked.status, 200);
    assert.equal(await headPage.run('fetch("https://stats.example.com/ping", { method: "POST" })'), "network:https://stats.example.com/ping");
});

test("no-xhr-if suppresses matching requests and fires error events", () => {
    const page = createPage();
    loadScriptlets(page, "no-xhr-if.js");
    page.run('tlNoXhrIf("pagead2.googlesyndication.com")');
    const events = [];
    page.run('var xhr = new XMLHttpRequest(); xhr.onerror = function () { globalThis.__xhrError = true; }; xhr.onloadend = function () { globalThis.__xhrLoadEnd = true; }; xhr.open("GET", "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"); xhr.send();');
    const pendingXhr = page.run("xhr");
    // send() returned without reaching the native implementation; the error events are delivered
    // asynchronously.
    assert.equal(pendingXhr.sent.length, 0);
    assert.equal(pendingXhr.readyState, 4);
    assert.equal(pendingXhr.status, 0);
    assert.equal(page.sandbox.__xhrError, undefined);
    page.microtasks.splice(0).forEach((callback) => callback());
    assert.equal(page.sandbox.__xhrError, true);
    assert.equal(page.sandbox.__xhrLoadEnd, true);
    assert.equal(pendingXhr.sent.length, 0);

    page.run('var ok = new XMLHttpRequest(); ok.open("GET", "https://example.org/data.json"); ok.send();');
    const okXhr = page.run("ok");
    assert.equal(okXhr.readyState, 4);
    assert.equal(okXhr.status, 200);
    assert.equal(okXhr.sent.length, 1);
    assert.deepEqual(events, []);
});

test("json-prune removes paths, honours needle paths and keeps JSON.parse behaviour", () => {
    const page = createPage();
    loadScriptlets(page, "json-prune.js");
    page.run('tlJsonPrune("direct rtbAuctionInfo")');
    const parsed = page.run('JSON.parse(\'{"direct":1,"rtbAuctionInfo":{"a":1},"keep":{"direct":2},"list":[1,2]}\')');
    assert.equal(parsed.direct, undefined);
    assert.equal(parsed.rtbAuctionInfo, undefined);
    assert.deepEqual(parsed.keep, { direct: 2 });
    assert.equal(JSON.stringify(parsed.list), "[1,2]");
    assert.equal(page.run('JSON.parse("42")'), 42);

    const page2 = createPage();
    loadScriptlets(page2, "json-prune.js");
    page2.run('tlJsonPrune("adt", "flags.[=].adt")');
    // Without a matching needle path nothing is pruned.
    assert.equal(page2.run('JSON.parse(\'{"adt":1,"x":2}\').adt'), 1);

    const page3 = createPage();
    loadScriptlets(page3, "json-prune.js");
    page3.run('tlJsonPrune("recs_group.*.tiles", "recs_group")');
    const wildcard = page3.run('JSON.parse(\'{"recs_group":{"a":{"tiles":[1],"keep":2},"b":{"tiles":[2]}}}\')');
    assert.equal(wildcard.recs_group.a.tiles, undefined);
    assert.equal(wildcard.recs_group.b.tiles, undefined);
    assert.equal(wildcard.recs_group.a.keep, 2);
});

test("addEventListener-defuser: type, listener source, single argument, elements mode", () => {
    const page = createPage();
    loadScriptlets(page, "addEventListener-defuser.js");
    page.run('tlAddEventListenerDefuser("DOMContentLoaded", "AnalyticsMonitor")');
    const target = new page.sandbox.EventTarget();
    const allowed = () => {};
    const blocked = function AnalyticsMonitorInit() {};
    target.addEventListener("DOMContentLoaded", allowed);
    target.addEventListener("DOMContentLoaded", blocked);
    target.addEventListener("click", blocked);
    assert.equal(target.__listeners.length, 2);
    assert.equal(target.__listeners[0].listener, allowed);
    assert.equal(target.__listeners[1].type, "click");

    const page2 = createPage();
    loadScriptlets(page2, "addEventListener-defuser.js");
    page2.run('tlAddEventListenerDefuser("mouseleave")');
    const target2 = new page2.sandbox.EventTarget();
    target2.addEventListener("mouseleave", allowed);
    target2.addEventListener("click", allowed);
    assert.equal(target2.__listeners.length, 1);
    assert.equal(target2.__listeners[0].type, "click");
});

test("remove-cookie / no-window-open-if / abort-on-stack-trace", async () => {
    const page = createPage({ cookies: "adblock_state=1; other=2" });
    loadScriptlets(page, "remove-cookie.js");
    page.run('tlRemoveCookie("adblock_state")');
    assert.equal(page.cookieJar.has("adblock_state"), false);
    assert.equal(page.cookieJar.get("other"), "2");

    const page2 = createPage();
    loadScriptlets(page2, "no-window-open-if.js");
    assert.deepEqual(page2.run('open("https://example.com/")'), { opened: "https://example.com/" });
    page2.run("tlNoWindowOpenIf()");
    assert.equal(page2.run('open("https://example.com/")'), null);

    const page3 = createPage();
    loadScriptlets(page3, "abort-on-stack-trace.js");
    page3.run('tlAbortOnStackTrace("Promise", "loadAdvManager")');
    page3.run('function loadAdvManager() { return Promise.resolve("ads"); }');
    assert.throws(() => page3.run("loadAdvManager()"), /TenLux scriptlet/);
    assert.equal(await page3.run("Promise.resolve(7)"), 7);
});
