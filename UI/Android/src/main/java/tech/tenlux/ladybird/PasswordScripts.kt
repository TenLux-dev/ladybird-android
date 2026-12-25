/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

/**
 * PW-138 (M2): JS-скрипты менеджера паролей. Выполняются в main world верхнего документа через
 * `WebView.evaluateJavascript` (ViewImplementation::js_console_input → DevToolsConsoleClient).
 *
 * Каждый скрипт — IIFE с try/catch, возвращает JSON-строку `{rid, ...}`; `rid` сверяется в
 * PasswordBridge с тем, что был передан при запуске. При исключении движок не присылает
 * результат вовсе — запрос снимается таймаутом очереди в WebView.kt.
 *
 * DETECT — только читает DOM (никаких значений полей): видимые password-поля, username-кандидаты
 *          по autocomplete/type/name/id/placeholder/подписи и близости, классификация формы
 *          login/registration/change. Origin — только https (location.origin).
 * ARM    — capture-слушатели submit/click/keydown(Enter); при отправке формы шлёт кандидата
 *          {origin, username, password} через prompt-транспорт `__ladybird_pw__:<nonce>:<json>`
 *          и до 8 с следит за SPA-признаками успеха (URL без # изменился / password-поля исчезли).
 * FILL   — подставляет сохранённые username (первым) и password нативным setter'ом
 *          HTMLInputElement.prototype.value, шлёт focus/input/change (bubbles), submit НЕ жмёт.
 * GEN_FILL (PW-145) — подставляет СГЕНЕРИРОВАННЫЙ пароль только в новые password-поля формы
 *          регистрации/смены (main + confirm; в change-форме поле текущего пароля не трогает),
 *          username не трогает; тот же нативный setter + focus/input/change, без submit. Нужен,
 *          чтобы ARM при отправке формы прочитал фактическое value поля и отправил пароль в pending.
 *
 * Секреты не попадают в DOM-атрибуты, логи, заголовки и историю: только значения input'ов и
 * JSON в служебном prompt. Строки экранируются [jsStringLiteral] (в т.ч. U+2028/U+2029).
 */
object PasswordScripts {
    /** Префикс служебного prompt-сообщения; native перехватывает только пару префикс+nonce. */
    const val PROMPT_PREFIX = "__ladybird_pw__:"

    /** Верхняя граница размера скрипта/сообщения — защита от случайного раздувания. */
    const val MAX_MESSAGE_CHARS = 8192

    /** JS-строковый литерал для безопасной вставки произвольного текста (логины/пароли/JSON). */
    fun jsStringLiteral(value: String): String {
        val out = StringBuilder(value.length + 16)
        out.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> out.append("\\\\")
                '"' -> out.append("\\\"")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\u2028' -> out.append("\\u2028")
                '\u2029' -> out.append("\\u2029")
                else -> {
                    if (ch < ' ') {
                        out.append("\\u")
                        out.append(String.format("%04x", ch.code))
                    } else {
                        out.append(ch)
                    }
                }
            }
        }
        out.append('"')
        return out.toString()
    }

    fun detectScript(rid: Int): String = DETECT_JS.replace("__RID__", rid.toString())

    fun armScript(nonce: String, rid: Int): String =
        ARM_JS.replace("__RID__", rid.toString()).replace("__NONCE__", jsStringLiteral(nonce))

    fun fillScript(rid: Int, payloadJson: String): String =
        FILL_JS.replace("__RID__", rid.toString()).replace("__PAYLOAD__", jsStringLiteral(payloadJson))

    /**
     * PW-145: скрипт подстановки сгенерированного пароля только в password-поля формы
     * регистрации/смены пароля. Payload: `{origin, password, kind, pwIdx, confirmIdx, currentIdx,
     * formIndex}`; `pwIdx` — основное новое поле, `currentIdx` — поле текущего пароля (change,
     * только для исключения), `confirmIdx` — подтверждение (информативно). Username не трогается.
     */
    fun generateFillScript(rid: Int, payloadJson: String): String =
        GEN_FILL_JS.replace("__RID__", rid.toString()).replace("__PAYLOAD__", jsStringLiteral(payloadJson))

    // ---------------------------------------------------------------------------------------

    private val DETECT_JS = """
(function () {
    var rid = __RID__;
    try {
        var origin = "";
        try { origin = (location.protocol === "https:") ? String(location.origin) : ""; } catch (e0) { origin = ""; }
        if (origin === "") {
            return JSON.stringify({ rid: rid, origin: "", url: "", title: "", forms: [], error: "not_https" });
        }
        var USER_RE = /(user|login|log-in|email|e-mail|account|phone|mobile|nick|имя|логин|почт|телефон)/i;
        var SKIP_AUTO = /(one-time-code|new-password|current-password|cc-|credit-card)/i;
        var NEW_PW_RE = /(^|\s)new-password(\s|${'$'})/;
        var CUR_PW_RE = /(^|\s)current-password(\s|${'$'})/;
        var all = [];
        try { all = Array.prototype.slice.call(document.querySelectorAll("input")); } catch (e1) { all = []; }
        function isVisible(el) {
            if (!el || !el.isConnected || el.hidden) return false;
            var rect;
            try { rect = el.getBoundingClientRect(); } catch (e2) { return false; }
            if (!rect || rect.width < 4 || rect.height < 4) return false;
            var style = null;
            try { style = window.getComputedStyle(el); } catch (e3) { style = null; }
            if (style && (style.display === "none" || style.visibility === "hidden" || style.visibility === "collapse" || style.opacity === "0")) return false;
            return true;
        }
        function inputType(el) { return String((el.getAttribute("type") || "text")).toLowerCase(); }
        function autoOf(el) { return String(el.getAttribute("autocomplete") || "").toLowerCase(); }
        function labelOf(el) {
            var parts = [];
            try {
                parts.push(el.getAttribute("name") || "");
                parts.push(el.getAttribute("id") || "");
                parts.push(el.getAttribute("placeholder") || "");
                parts.push(el.getAttribute("aria-label") || "");
                parts.push(el.getAttribute("autocomplete") || "");
            } catch (e4) {}
            if (parts.join(" ").trim() === "") {
                try {
                    var id = el.getAttribute("id");
                    if (id) {
                        var lab = document.querySelector('label[for="' + id.replace(/"/g, '\\"') + '"]');
                        if (lab && lab.textContent) parts.push(lab.textContent.slice(0, 80));
                    }
                } catch (e5) {}
                try {
                    var parentLabel = el.closest ? el.closest("label") : null;
                    if (parentLabel && parentLabel.textContent) parts.push(parentLabel.textContent.slice(0, 80));
                } catch (e6) {}
            }
            return parts.join(" ");
        }
        function isUsernameCandidate(el) {
            if (!isVisible(el) || el.disabled || el.readOnly) return false;
            var t = inputType(el);
            if (t !== "" && t !== "text" && t !== "email" && t !== "tel" && t !== "number") return false;
            var auto = autoOf(el);
            if (SKIP_AUTO.test(auto)) return false;
            if (/(^|\s)(username|email|tel|tel-national|tel-local)(\s|${'$'})/.test(auto)) return true;
            return USER_RE.test(labelOf(el));
        }
        var pw = [];
        for (var i = 0; i < all.length; i++) {
            var el = all[i];
            if (isVisible(el) && !el.disabled && !el.readOnly && inputType(el) === "password") pw.push(i);
        }
        if (pw.length === 0) {
            return JSON.stringify({ rid: rid, origin: origin, url: String(location.href).slice(0, 2048), title: String(document.title || "").slice(0, 200), forms: [] });
        }
        var groups = [];
        var groupForms = [];
        for (var k = 0; k < pw.length; k++) {
            var formOfPw = all[pw[k]].form || null;
            var gi = -1;
            for (var g = 0; g < groupForms.length; g++) {
                if (groupForms[g] === formOfPw) { gi = g; break; }
            }
            if (gi < 0) { gi = groups.length; groupForms.push(formOfPw); groups.push({ form: formOfPw, pw: [] }); }
            groups[gi].pw.push(pw[k]);
        }
        var docForms = [];
        try { docForms = Array.prototype.slice.call(document.forms || []); } catch (e7) { docForms = []; }
        // PW-145: какая форма содержит password-поле в фокусе (только индекс, без значений) —
        // на странице с несколькими формами пилюля выбирает login-подстановку или генерацию.
        var activeIdx = -1;
        try { activeIdx = all.indexOf(document.activeElement); } catch (e7b) { activeIdx = -1; }
        var out = [];
        for (var g2 = 0; g2 < groups.length; g2++) {
            var grp = groups[g2];
            var form = grp.form;
            var formIndex = -1;
            if (form) {
                try { formIndex = docForms.indexOf(form); } catch (e8) { formIndex = -1; }
            }
            var actionOrigin = origin;
            if (form) {
                var rawAction = "";
                try { rawAction = form.getAttribute("action") || ""; } catch (e9) { rawAction = ""; }
                if (rawAction.trim() !== "") {
                    try {
                        var abs = new URL(rawAction, location.href);
                        if (abs.origin !== origin) continue;
                        actionOrigin = abs.origin;
                    } catch (e10) { continue; }
                }
            }
            var pwIdxs = grp.pw;
            var focused = activeIdx >= 0 && pwIdxs.indexOf(activeIdx) >= 0;
            var newIdxs = [];
            var curIdxs = [];
            for (var p = 0; p < pwIdxs.length; p++) {
                var a = autoOf(all[pwIdxs[p]]);
                if (NEW_PW_RE.test(a)) newIdxs.push(pwIdxs[p]);
                else if (CUR_PW_RE.test(a)) curIdxs.push(pwIdxs[p]);
            }
            var kind = "login";
            if (pwIdxs.length >= 3 || (curIdxs.length > 0 && newIdxs.length > 0)) kind = "change";
            else if (pwIdxs.length >= 2 || newIdxs.length > 0) kind = "registration";
            var pwIdx = -1;
            var newPwIdx = -1;
            var confirmIdx = -1;
            if (kind === "login") {
                pwIdx = pwIdxs[0];
            } else if (kind === "registration") {
                newPwIdx = newIdxs.length > 0 ? newIdxs[0] : pwIdxs[0];
                if (pwIdxs.length >= 2) {
                    var lastReg = pwIdxs[pwIdxs.length - 1];
                    confirmIdx = lastReg !== newPwIdx ? lastReg : -1;
                }
                pwIdx = newPwIdx;
            } else {
                pwIdx = curIdxs.length > 0 ? curIdxs[0] : pwIdxs[0];
                newPwIdx = newIdxs.length > 0 ? newIdxs[0] : (pwIdxs.length >= 2 ? pwIdxs[1] : -1);
                if (pwIdxs.length >= 2) {
                    var lastChg = pwIdxs[pwIdxs.length - 1];
                    if (lastChg !== pwIdx && lastChg !== newPwIdx) confirmIdx = lastChg;
                }
            }
            var firstPwIdx = pwIdxs[0];
            var firstRect = all[firstPwIdx].getBoundingClientRect();
            var userIdx = -1;
            for (var u = 0; u < firstPwIdx; u++) {
                var ue = all[u];
                if (!isUsernameCandidate(ue)) continue;
                if (form && ue.form !== form) continue;
                if (!form) {
                    var ur = ue.getBoundingClientRect();
                    if (firstRect.top - ur.bottom > 420) continue;
                    if (ur.top > firstRect.bottom) continue;
                }
                userIdx = u;
            }
            if (userIdx < 0 && form) {
                for (var u2 = firstPwIdx + 1; u2 < all.length; u2++) {
                    var ue2 = all[u2];
                    if (ue2.form !== form) continue;
                    if (isUsernameCandidate(ue2)) { userIdx = u2; break; }
                }
            }
            if (userIdx < 0) {
                for (var u3 = firstPwIdx - 1; u3 >= 0; u3--) {
                    var ue3 = all[u3];
                    if (!isUsernameCandidate(ue3)) continue;
                    var ur3 = ue3.getBoundingClientRect();
                    if (firstRect.top - ur3.bottom > 420) break;
                    if (ur3.top > firstRect.bottom) continue;
                    userIdx = u3;
                    break;
                }
            }
            var fields = [];
            function pushField(index, role) {
                if (index < 0 || index >= all.length) return;
                var f = all[index];
                fields.push({
                    index: index,
                    role: role,
                    type: inputType(f),
                    name: String(f.getAttribute("name") || "").slice(0, 64),
                    id: String(f.getAttribute("id") || "").slice(0, 64),
                    autocomplete: autoOf(f).slice(0, 64),
                    placeholder: String(f.getAttribute("placeholder") || "").slice(0, 64)
                });
            }
            pushField(userIdx, "username");
            pushField(pwIdx, "password");
            pushField(newPwIdx, "new-password");
            pushField(confirmIdx, "confirm");
            out.push({
                kind: kind,
                formIndex: formIndex,
                actionOrigin: actionOrigin,
                userIdx: userIdx,
                pwIdx: pwIdx,
                newPwIdx: newPwIdx,
                confirmIdx: confirmIdx,
                focused: focused,
                fields: fields
            });
        }
        return JSON.stringify({
            rid: rid,
            origin: origin,
            url: String(location.href).slice(0, 2048),
            title: String(document.title || "").slice(0, 200),
            forms: out
        });
    } catch (e) {
        return JSON.stringify({ rid: rid, origin: "", url: "", title: "", forms: [], error: String((e && e.message) || e).slice(0, 200) });
    }
})()
""".trimIndent()

    // ---------------------------------------------------------------------------------------

    private val ARM_JS = """
(function () {
    var rid = __RID__;
    var nonce = __NONCE__;
    var PREFIX = "__ladybird_pw__:";
    try {
        if (location.protocol !== "https:") return JSON.stringify({ rid: rid, armed: false, error: "not_https" });
        // Идемпотентность на документ: nonce в window не кладём (он остаётся только в замыкании
        // обработчиков). Повторная инъекция в тот же документ просто возвращает already.
        if (window.__ladybirdPwArm) return JSON.stringify({ rid: rid, armed: true, already: true });
        window.__ladybirdPwArm = true;
        var state = { nonce: nonce, lastKey: "", lastAt: 0, watchTimer: 0, watchSid: "", watchStart: 0 };

        var USER_RE = /(user|login|log-in|email|e-mail|account|phone|mobile|nick|имя|логин|почт|телефон)/i;
        var SKIP_AUTO = /(one-time-code|new-password|current-password|cc-|credit-card)/i;
        var NEW_PW_RE = /(^|\s)new-password(\s|${'$'})/;
        var CUR_PW_RE = /(^|\s)current-password(\s|${'$'})/;
        function autoOf(el) { return String(el.getAttribute("autocomplete") || "").toLowerCase(); }
        function inputType(el) { return String((el.getAttribute("type") || "text")).toLowerCase(); }
        function visible(el) {
            if (!el || !el.isConnected || el.hidden) return false;
            var r;
            try { r = el.getBoundingClientRect(); } catch (e1) { return false; }
            if (!r || r.width < 4 || r.height < 4) return false;
            var s = null;
            try { s = window.getComputedStyle(el); } catch (e2) { s = null; }
            if (s && (s.display === "none" || s.visibility === "hidden" || s.visibility === "collapse" || s.opacity === "0")) return false;
            return true;
        }
        function labelOf(el) {
            var v = "";
            try {
                v += " " + (el.getAttribute("name") || "") + " " + (el.getAttribute("id") || "") + " " + (el.getAttribute("placeholder") || "") + " " + (el.getAttribute("aria-label") || "") + " " + (el.getAttribute("autocomplete") || "");
                if (v.trim() === "") {
                    var p = el.closest ? el.closest("label") : null;
                    if (p && p.textContent) v += " " + p.textContent.slice(0, 80);
                }
            } catch (e3) {}
            return v;
        }
        function isUser(el) {
            if (!visible(el) || el.disabled || el.readOnly) return false;
            var t = inputType(el);
            if (t !== "" && t !== "text" && t !== "email" && t !== "tel" && t !== "number") return false;
            var a = autoOf(el);
            if (SKIP_AUTO.test(a)) return false;
            if (/(^|\s)(username|email|tel|tel-national|tel-local)(\s|${'$'})/.test(a)) return true;
            return USER_RE.test(labelOf(el));
        }
        function findUserField(all, pwEl) {
            if (!pwEl) return -1;
            var pwIdx = all.indexOf(pwEl);
            if (pwIdx < 0) return -1;
            var form = pwEl.form || null;
            var firstRect = pwEl.getBoundingClientRect();
            for (var u = pwIdx - 1; u >= 0; u--) {
                var ue = all[u];
                if (!isUser(ue)) continue;
                if (form && ue.form !== form) continue;
                if (!form) {
                    var ur = ue.getBoundingClientRect();
                    if (firstRect.top - ur.bottom > 420) break;
                    if (ur.top > firstRect.bottom) continue;
                }
                return u;
            }
            for (var u2 = pwIdx - 1; u2 >= 0; u2--) {
                var ue2 = all[u2];
                if (!isUser(ue2)) continue;
                var ur2 = ue2.getBoundingClientRect();
                if (firstRect.top - ur2.bottom > 420) break;
                if (ur2.top > firstRect.bottom) continue;
                return u2;
            }
            return -1;
        }
        function collect() {
            var all = [];
            try { all = Array.prototype.slice.call(document.querySelectorAll("input")); } catch (e4) { all = []; }
            var pws = [];
            for (var i = 0; i < all.length; i++) {
                var el = all[i];
                if (visible(el) && !el.disabled && !el.readOnly && inputType(el) === "password") pws.push(i);
            }
            if (pws.length === 0) return null;
            var firstPwIdx = pws[0];
            var form = all[firstPwIdx].form || null;
            var group = [];
            for (var j = 0; j < pws.length; j++) {
                if ((all[pws[j]].form || null) === form) group.push(pws[j]);
            }
            if (group.length === 0) group.push(firstPwIdx);
            var newIdxs = [];
            var curIdxs = [];
            for (var p = 0; p < group.length; p++) {
                var a = autoOf(all[group[p]]);
                if (NEW_PW_RE.test(a)) newIdxs.push(group[p]);
                else if (CUR_PW_RE.test(a)) curIdxs.push(group[p]);
            }
            var kind = "login";
            if (group.length >= 3 || (curIdxs.length > 0 && newIdxs.length > 0)) kind = "change";
            else if (group.length >= 2 || newIdxs.length > 0) kind = "registration";
            var userIdx = findUserField(all, all[firstPwIdx]);
            var username = "";
            if (userIdx >= 0) username = String(all[userIdx].value || "").trim();
            var password = "";
            if (kind === "login") {
                password = String(all[group[0]].value || "");
            } else {
                var newIdx = newIdxs.length > 0 ? newIdxs[0] : group[0];
                if (kind === "change") newIdx = newIdxs.length > 0 ? newIdxs[0] : (group.length >= 2 ? group[1] : group[0]);
                var confirmIdx = -1;
                var curIdx = curIdxs.length > 0 ? curIdxs[0] : -1;
                for (var c = 0; c < group.length; c++) {
                    if (group[c] !== newIdx && group[c] !== curIdx) confirmIdx = group[c];
                }
                if (kind === "registration" && group.length >= 2) {
                    var last = group[group.length - 1];
                    confirmIdx = last !== newIdx ? last : -1;
                }
                if (confirmIdx >= 0) {
                    var confirmValue = String(all[confirmIdx].value || "");
                    var newValue = String(all[newIdx].value || "");
                    if (confirmValue !== newValue) {
                        return { kind: kind, username: username, password: "", formIndex: -1, href: String(location.href).slice(0, 2048), title: String(document.title || "").slice(0, 200) };
                    }
                }
                password = String(all[newIdx].value || "");
            }
            var formIndex = -1;
            if (form) {
                try { formIndex = Array.prototype.indexOf.call(document.forms || [], form); } catch (e5) { formIndex = -1; }
            }
            return {
                kind: kind,
                username: username,
                password: password,
                formIndex: formIndex,
                href: String(location.href).slice(0, 2048),
                title: String(document.title || "").slice(0, 200)
            };
        }
        function send(obj) {
            try {
                if (typeof window.prompt !== "function") return false;
                var msg = PREFIX + nonce + ":" + JSON.stringify(obj);
                window.prompt.call(window, msg, "");
                return true;
            } catch (e6) { return false; }
        }
        function newSid() {
            try {
                if (window.crypto && window.crypto.getRandomValues) {
                    var buf = new Uint8Array(8);
                    window.crypto.getRandomValues(buf);
                    var out = "";
                    for (var i = 0; i < buf.length; i++) out += ("0" + buf[i].toString(16)).slice(-2);
                    return out + Date.now().toString(36);
                }
            } catch (e7) {}
            return Math.random().toString(36).slice(2) + Date.now().toString(36);
        }
        function stopWatch() {
            if (state.watchTimer) {
                try { clearInterval(state.watchTimer); } catch (e8) {}
                state.watchTimer = 0;
            }
            state.watchSid = "";
        }
        function watch(sid, startHref) {
            stopWatch();
            state.watchSid = sid;
            state.watchStart = Date.now();
            state.watchTimer = setInterval(function () {
                try {
                    if (state.watchSid !== sid) return;
                    if (Date.now() - state.watchStart > 8000) { stopWatch(); return; }
                    var hrefNow = String(location.href);
                    var changed = false;
                    try {
                        var a = new URL(startHref);
                        var b = new URL(hrefNow);
                        changed = (a.origin !== b.origin) || (a.pathname !== b.pathname) || (a.search !== b.search);
                    } catch (e9) {
                        changed = hrefNow.split("#")[0] !== startHref.split("#")[0];
                    }
                    var inputs = [];
                    try { inputs = Array.prototype.slice.call(document.querySelectorAll("input[type=password]")); } catch (e10) { inputs = []; }
                    var anyVisible = false;
                    for (var i = 0; i < inputs.length; i++) {
                        if (visible(inputs[i])) { anyVisible = true; break; }
                    }
                    if (changed || !anyVisible) {
                        var originNow = (location.protocol === "https:") ? String(location.origin) : "";
                        if (originNow !== "") {
                            send({ t: "success", sid: sid, origin: originNow, href: hrefNow.slice(0, 2048), title: String(document.title || "").slice(0, 200) });
                        }
                        stopWatch();
                    }
                } catch (e11) {}
            }, 300);
        }
        function submitCandidate() {
            try {
                if (location.protocol !== "https:") return;
                var origin = String(location.origin);
                var c = collect();
                if (!c) return;
                if (!c.password || !c.username) return;
                if (c.password.length > 1024 || c.username.length > 256) return;
                var key = c.kind + "|" + c.username + "|" + c.password + "|" + String(location.href).split("#")[0];
                var now = Date.now();
                if (state.lastKey === key && now - state.lastAt < 1200) return;
                state.lastKey = key;
                state.lastAt = now;
                var sid = newSid();
                var payload = {
                    t: "submit",
                    sid: sid,
                    origin: origin,
                    href: c.href,
                    title: c.title,
                    kind: c.kind,
                    username: c.username,
                    password: c.password,
                    formIndex: c.formIndex
                };
                if (send(payload)) watch(sid, String(location.href));
            } catch (e12) {}
        }
        function isSubmitLike(el) {
            if (!el || !el.closest) return false;
            var btn = el.closest("button, input[type=submit], input[type=image], input[type=button], [role=button]");
            if (!btn || btn.disabled) return false;
            var type = String(btn.getAttribute("type") || "").toLowerCase();
            if (type === "submit" || type === "image") return true;
            if (btn.tagName === "BUTTON" && (type === "" || type === "submit")) return true;
            var form = btn.form || (btn.closest ? btn.closest("form") : null);
            if (form) {
                try { if (form.querySelector("input[type=password]")) return true; } catch (e13) {}
            }
            var text = String(btn.textContent || btn.value || btn.getAttribute("aria-label") || "").trim().toLowerCase();
            if (text.length > 60) text = text.slice(0, 60);
            return /(sign\s*in|log\s*in|login|submit|continue|next|войти|вход|продолжить|далее|авториз)/i.test(text);
        }
        document.addEventListener("submit", function () {
            try { submitCandidate(); } catch (e14) {}
        }, true);
        document.addEventListener("click", function (ev) {
            try {
                var target = ev.target;
                if (target && target.nodeType === 3) target = target.parentElement;
                if (!isSubmitLike(target)) return;
                submitCandidate();
            } catch (e15) {}
        }, true);
        document.addEventListener("keydown", function (ev) {
            try {
                if (ev.key !== "Enter" && ev.keyCode !== 13) return;
                var target = ev.target;
                if (!target || !target.tagName) return;
                if (String(target.tagName).toLowerCase() !== "input") return;
                submitCandidate();
            } catch (e16) {}
        }, true);
        return JSON.stringify({ rid: rid, armed: true });
    } catch (e) {
        return JSON.stringify({ rid: rid, armed: false, error: String((e && e.message) || e).slice(0, 200) });
    }
})()
""".trimIndent()

    // ---------------------------------------------------------------------------------------

    private val FILL_JS = """
(function () {
    var rid = __RID__;
    try {
        var payload = JSON.parse(__PAYLOAD__);
        if (!payload || typeof payload !== "object") return JSON.stringify({ rid: rid, ok: false, reason: "bad_payload" });
        var origin = (location.protocol === "https:") ? String(location.origin) : "";
        if (origin === "" || origin !== payload.origin) return JSON.stringify({ rid: rid, ok: false, reason: "origin" });
        var all = [];
        try { all = Array.prototype.slice.call(document.querySelectorAll("input")); } catch (e1) { all = []; }
        function autoOf(el) { return String(el.getAttribute("autocomplete") || "").toLowerCase(); }
        function inputType(el) { return String((el.getAttribute("type") || "text")).toLowerCase(); }
        function visible(el) {
            if (!el || !el.isConnected || el.hidden) return false;
            var r;
            try { r = el.getBoundingClientRect(); } catch (e2) { return false; }
            if (!r || r.width < 4 || r.height < 4) return false;
            var s = null;
            try { s = window.getComputedStyle(el); } catch (e3) { s = null; }
            if (s && (s.display === "none" || s.visibility === "hidden" || s.visibility === "collapse" || s.opacity === "0")) return false;
            return true;
        }
        function isPw(el) {
            if (!el || !visible(el) || el.disabled || el.readOnly) return false;
            return inputType(el) === "password";
        }
        function isUserInput(el) {
            if (!el || !visible(el) || el.disabled || el.readOnly) return false;
            var t = inputType(el);
            if (t !== "" && t !== "text" && t !== "email" && t !== "tel" && t !== "number") return false;
            var a = autoOf(el);
            if (/(one-time-code|new-password|current-password|cc-|credit-card)/i.test(a)) return false;
            return true;
        }
        var pw = null;
        var pwIdx = (typeof payload.pwIdx === "number") ? payload.pwIdx : -1;
        if (pwIdx >= 0 && pwIdx < all.length && isPw(all[pwIdx])) {
            pw = all[pwIdx];
        }
        if (pw && payload.kind === "login" && /(^|\s)new-password(\s|${'$'})/.test(autoOf(pw))) {
            return JSON.stringify({ rid: rid, ok: false, reason: "form_changed" });
        }
        if (!pw) {
            for (var i = 0; i < all.length; i++) {
                if (isPw(all[i])) { pw = all[i]; pwIdx = i; break; }
            }
            if (!pw) return JSON.stringify({ rid: rid, ok: false, reason: "no_password_field" });
            if (payload.kind && payload.kind !== "login") return JSON.stringify({ rid: rid, ok: false, reason: "form_changed" });
        }
        if (pw && payload.kind === "login") {
            var sameFormPw = 0;
            for (var c = 0; c < all.length; c++) {
                if (isPw(all[c]) && ((all[c].form || null) === (pw.form || null))) sameFormPw++;
            }
            if (sameFormPw > 1) return JSON.stringify({ rid: rid, ok: false, reason: "form_changed" });
        }
        var user = null;
        var wantedUser = (typeof payload.userIdx === "number") ? payload.userIdx : -1;
        if (wantedUser >= 0 && wantedUser < all.length) {
            var candidate = all[wantedUser];
            if (isUserInput(candidate) && (!pw.form || !candidate.form || candidate.form === pw.form)) user = candidate;
        }
        if (!user) {
            var start = all.indexOf(pw);
            for (var k = start - 1; k >= 0; k--) {
                var ue = all[k];
                if (!isUserInput(ue)) continue;
                if (pw.form && ue.form && ue.form !== pw.form) continue;
                user = ue;
                break;
            }
        }
        var proto = window.HTMLInputElement ? window.HTMLInputElement.prototype : null;
        var desc = null;
        try { desc = proto ? Object.getOwnPropertyDescriptor(proto, "value") : null; } catch (e4) { desc = null; }
        function fire(el, name) {
            try { el.dispatchEvent(new Event(name, { bubbles: true })); return; } catch (e5) {}
            try {
                var ev = document.createEvent("Event");
                ev.initEvent(name, true, true);
                el.dispatchEvent(ev);
            } catch (e6) {}
        }
        function setNative(el, value) {
            try { el.focus(); } catch (e7) {}
            if (desc && desc.set) desc.set.call(el, value);
            else el.value = value;
            fire(el, "input");
            fire(el, "change");
        }
        var filledUser = false;
        if (user && typeof payload.username === "string") {
            setNative(user, payload.username);
            filledUser = true;
        }
        if (typeof payload.password === "string") {
            setNative(pw, payload.password);
        }
        return JSON.stringify({
            rid: rid,
            ok: true,
            filledUser: filledUser,
            userIdx: user ? all.indexOf(user) : -1,
            pwIdx: pwIdx
        });
    } catch (e) {
        return JSON.stringify({ rid: rid, ok: false, reason: String((e && e.message) || e).slice(0, 200) });
    }
})()
""".trimIndent()

    // ---------------------------------------------------------------------------------------

    private val GEN_FILL_JS = """
(function () {
    var rid = __RID__;
    try {
        var payload = JSON.parse(__PAYLOAD__);
        if (!payload || typeof payload !== "object") return JSON.stringify({ rid: rid, ok: false, reason: "bad_payload" });
        var origin = (location.protocol === "https:") ? String(location.origin) : "";
        if (origin === "" || origin !== payload.origin) return JSON.stringify({ rid: rid, ok: false, reason: "origin" });
        // PW-145: генерация допустима только для регистрации/смены пароля; login-форму скрипт не трогает.
        if (payload.kind !== "registration" && payload.kind !== "change") return JSON.stringify({ rid: rid, ok: false, reason: "kind" });
        if (typeof payload.password !== "string" || payload.password.length < 8 || payload.password.length > 128) return JSON.stringify({ rid: rid, ok: false, reason: "bad_password" });
        var all = [];
        try { all = Array.prototype.slice.call(document.querySelectorAll("input")); } catch (e1) { all = []; }
        function autoOf(el) { return String(el.getAttribute("autocomplete") || "").toLowerCase(); }
        function inputType(el) { return String((el.getAttribute("type") || "text")).toLowerCase(); }
        function visible(el) {
            if (!el || !el.isConnected || el.hidden) return false;
            var r;
            try { r = el.getBoundingClientRect(); } catch (e2) { return false; }
            if (!r || r.width < 4 || r.height < 4) return false;
            var s = null;
            try { s = window.getComputedStyle(el); } catch (e3) { s = null; }
            if (s && (s.display === "none" || s.visibility === "hidden" || s.visibility === "collapse" || s.opacity === "0")) return false;
            return true;
        }
        function isPw(el) {
            if (!el || !visible(el) || el.disabled || el.readOnly) return false;
            return inputType(el) === "password";
        }
        var NEW_PW_RE = /(^|\s)new-password(\s|${'$'})/;
        var CUR_PW_RE = /(^|\s)current-password(\s|${'$'})/;
        var wantedIdx = (typeof payload.pwIdx === "number") ? payload.pwIdx : -1;
        var currentIdx = (typeof payload.currentIdx === "number") ? payload.currentIdx : -1;
        var main = null;
        var indexTrusted = false;
        if (wantedIdx >= 0 && wantedIdx < all.length && isPw(all[wantedIdx])) {
            main = all[wantedIdx];
            indexTrusted = true;
        }
        if (!main) {
            // Индекс устарел (DOM успел перестроиться) — ищем видимое new-password поле в документе.
            for (var i = 0; i < all.length; i++) {
                if (isPw(all[i]) && NEW_PW_RE.test(autoOf(all[i]))) { main = all[i]; wantedIdx = i; break; }
            }
        }
        if (!main) return JSON.stringify({ rid: rid, ok: false, reason: "no_new_password_field" });
        if (CUR_PW_RE.test(autoOf(main))) return JSON.stringify({ rid: rid, ok: false, reason: "form_changed" });
        if (payload.kind === "change" && indexTrusted && wantedIdx === currentIdx) return JSON.stringify({ rid: rid, ok: false, reason: "form_changed" });
        var form = main.form || null;
        var group = [];
        var anyNew = false;
        for (var g = 0; g < all.length; g++) {
            if (isPw(all[g]) && (all[g].form || null) === form) {
                group.push(all[g]);
                if (NEW_PW_RE.test(autoOf(all[g]))) anyNew = true;
            }
        }
        // Защита от устаревшего payload: одиночное password-поле без new-password — это login,
        // генерация там запрещена (ТЗ: login-формы не трогаем, только подстановка сохранённых).
        if (group.length < 2 && !anyNew) return JSON.stringify({ rid: rid, ok: false, reason: "form_changed" });
        var targets = [main];
        function addTarget(el) {
            if (!el || el === main || !isPw(el) || targets.indexOf(el) >= 0) return;
            if ((el.form || null) !== form) return;
            if (payload.kind === "change" && indexTrusted && all.indexOf(el) === currentIdx) return;
            if (CUR_PW_RE.test(autoOf(el))) return;
            targets.push(el);
        }
        // Confirm и любые другие новые password-поля той же формы получают тот же пароль.
        // Поле текущего пароля (change) и поля других форм не трогаем.
        if (indexTrusted) {
            var confirmIdx = (typeof payload.confirmIdx === "number") ? payload.confirmIdx : -1;
            if (confirmIdx >= 0 && confirmIdx < all.length) addTarget(all[confirmIdx]);
        }
        for (var k = 0; k < all.length; k++) addTarget(all[k]);
        var proto = window.HTMLInputElement ? window.HTMLInputElement.prototype : null;
        var desc = null;
        try { desc = proto ? Object.getOwnPropertyDescriptor(proto, "value") : null; } catch (e4) { desc = null; }
        function fire(el, name) {
            try { el.dispatchEvent(new Event(name, { bubbles: true })); return; } catch (e5) {}
            try {
                var ev = document.createEvent("Event");
                ev.initEvent(name, true, true);
                el.dispatchEvent(ev);
            } catch (e6) {}
        }
        function setNative(el, value) {
            try { el.focus(); } catch (e7) {}
            if (desc && desc.set) desc.set.call(el, value);
            else el.value = value;
            fire(el, "input");
            fire(el, "change");
        }
        // Только password-поля (main первым, затем confirm/остальные новые той же формы);
        // username и прочие input'ы не трогаем, submit не жмём.
        for (var t = 0; t < targets.length; t++) setNative(targets[t], payload.password);
        return JSON.stringify({
            rid: rid,
            ok: true,
            filled: targets.length,
            pwIdx: wantedIdx,
            confirmIdx: (typeof payload.confirmIdx === "number") ? payload.confirmIdx : -1,
            formIndex: (typeof payload.formIndex === "number") ? payload.formIndex : -1
        });
    } catch (e) {
        return JSON.stringify({ rid: rid, ok: false, reason: String((e && e.message) || e).slice(0, 200) });
    }
})()
""".trimIndent()
}
