/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import org.json.JSONObject

/**
 * Reader mode (v186): извлечение статьи из текущей страницы (Mozilla Readability 0.6.0,
 * Apache-2.0, res/raw/readability.js) и сборка HTML для показа через WebView.loadHtml
 * (about:srcdoc в той же вкладке).
 *
 * Извлечение выполняется в main world страницы через WebView.evaluateJavascript. Скрипт —
 * самодостаточная IIFE: читает клон документа (Readability мутирует переданный документ),
 * чистит результат по белому списку тегов/атрибутов, резолвит URL и возвращает JSON-строку
 * с rid. CSP страницы консольному вводу не мешает (ClassicScript запускается напрямую).
 */
object ReaderMode {
    /** Таймаут evaluateJavascript для извлечения (нативный guard канала = +300 мс). */
    const val EVAL_TIMEOUT_MS = 12_000L

    /** Таймаут короткой JS-подстройки шрифта/темы на странице читалки. */
    const val STYLE_TIMEOUT_MS = 1_000L

    const val READER_THEME_AUTO = "auto"
    const val READER_THEME_LIGHT = "light"
    const val READER_THEME_SEPIA = "sepia"
    const val READER_THEME_DARK = "dark"

    private const val MAX_ELEMENTS = 60_000
    private const val MIN_TEXT_LENGTH = 400
    private const val MAX_DATA_IMAGE_LENGTH = 60_000

    private var readabilitySource: String? = null

    @Synchronized
    private fun source(context: Context): String {
        readabilitySource?.let { return it }
        val text = context.resources.openRawResource(R.raw.readability)
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        readabilitySource = text
        return text
    }

    /** Полный скрипт извлечения: readability.js + обёртка с rid. Возвращает JSON-строку. */
    fun buildExtractionScript(context: Context, rid: Int): String {
        val body = EXTRACT_JS
            .replace("__MAX_ELEMS__", MAX_ELEMENTS.toString())
            .replace("__MIN_TEXT__", MIN_TEXT_LENGTH.toString())
            .replace("__MAX_DATA_IMAGE__", MAX_DATA_IMAGE_LENGTH.toString())
        return "(function(rid){\nvar module;\n" + source(context) + "\n" + body + "\n})(" + rid + ")"
    }

    /** Тема, которую реально показываем: auto — по теме приложения. */
    fun resolvedTheme(context: Context): String {
        return when (BrowserPrefs.readerTheme(context)) {
            READER_THEME_LIGHT -> READER_THEME_LIGHT
            READER_THEME_SEPIA -> READER_THEME_SEPIA
            READER_THEME_DARK -> READER_THEME_DARK
            else -> if (ThemeHelper.isDark(context)) READER_THEME_DARK else READER_THEME_LIGHT
        }
    }

    /** Следующая тема по кругу: auto → light → sepia → dark → auto. */
    fun nextTheme(context: Context): String {
        return when (BrowserPrefs.readerTheme(context)) {
            READER_THEME_AUTO -> READER_THEME_LIGHT
            READER_THEME_LIGHT -> READER_THEME_SEPIA
            READER_THEME_SEPIA -> READER_THEME_DARK
            else -> READER_THEME_AUTO
        }
    }

    fun themeLabel(context: Context, theme: String): String = context.getString(
        when (theme) {
            READER_THEME_LIGHT -> R.string.reader_theme_light
            READER_THEME_SEPIA -> R.string.reader_theme_sepia
            READER_THEME_DARK -> R.string.reader_theme_dark
            else -> R.string.reader_theme_auto
        }
    )

    /**
     * v189: превращает JSON извлечения в запись для сессии. null — контента нет, сохранять нечего.
     * Лимиты и чистку метаданных дополнительно применяет SessionStore (normalize/parse).
     */
    fun entryFromArticle(article: JSONObject, sourceUrl: String): SessionStore.ReaderEntry? {
        val content = article.optString("content", "")
        if (content.isEmpty())
            return null
        return SessionStore.ReaderEntry(
            content = content,
            title = article.optString("title", "").trim(),
            byline = article.optString("byline", "").trim(),
            siteName = article.optString("siteName", "").trim(),
            lang = article.optString("lang", "").trim().lowercase(),
            dir = article.optString("dir", "").trim().lowercase(),
            url = sourceUrl,
        )
    }

    /**
     * v189: HTML читалки из сохранённой статьи (восстановление после холодного старта).
     * Шрифт и тема берутся из текущих BrowserPrefs — как при обычном открытии статьи.
     */
    fun buildReaderHtml(context: Context, doc: SessionStore.ReaderEntry): String {
        val article = JSONObject()
        article.put("title", doc.title)
        article.put("byline", doc.byline)
        article.put("siteName", doc.siteName)
        article.put("lang", doc.lang)
        article.put("dir", doc.dir)
        article.put("content", doc.content)
        return buildReaderHtml(context, article)
    }

    /** Шаблон страницы читалки. article — JSON из buildExtractionScript. */
    fun buildReaderHtml(context: Context, article: JSONObject): String {
        val title = article.optString("title", "").trim()
        val byline = article.optString("byline", "").trim()
        val siteName = article.optString("siteName", "").trim()
        val rawLang = article.optString("lang", "").trim().lowercase()
        val lang = rawLang.filter { it.isLetterOrDigit() || it == '-' }.take(20)
        val dir = article.optString("dir", "").trim().lowercase().let { if (it == "rtl" || it == "ltr") it else "" }
        val content = article.optString("content", "")
        val theme = resolvedTheme(context)
        val fontSize = BrowserPrefs.readerFontPx(context)

        val htmlLang = if (lang.isNotEmpty()) " lang=\"$lang\"" else ""
        val htmlDir = if (dir.isNotEmpty()) " dir=\"$dir\"" else ""
        val metaParts = ArrayList<String>(2)
        if (byline.isNotEmpty()) metaParts.add(escapeHtml(byline))
        if (siteName.isNotEmpty()) metaParts.add(escapeHtml(siteName))
        val metaHtml = if (metaParts.isEmpty()) "" else "<div class=\"lb-meta\">" + metaParts.joinToString(" · ") + "</div>"
        val titleHtml = if (title.isEmpty()) "" else "<h1 class=\"lb-title\">" + escapeHtml(title) + "</h1>"
        val headHtml = if (titleHtml.isEmpty() && metaHtml.isEmpty()) "" else "<header class=\"lb-head\">" + titleHtml + metaHtml + "</header>"
        val docTitle = escapeHtml(title.ifEmpty { siteName.ifEmpty { "Reader" } })

        return buildString(READER_CSS.length + content.length + 512) {
            append("<!DOCTYPE html>\n<html")
            append(htmlLang)
            append(htmlDir)
            append(" style=\"font-size:")
            append(fontSize)
            append("px\">\n<head>\n<meta charset=\"utf-8\">\n")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
            append("<title>")
            append(docTitle)
            append("</title>\n<style>\n")
            append(READER_CSS)
            append("\n</style>\n</head>\n<body data-theme=\"")
            append(theme)
            append("\">\n")
            append(headHtml)
            append("\n<article class=\"lb-reader\" id=\"lb-reader\">\n")
            append(content)
            append("\n</article>\n</body>\n</html>\n")
        }
    }

    private fun escapeHtml(value: String): String {
        val sb = StringBuilder(value.length + 16)
        for (ch in value) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private val READER_CSS = """
html { -webkit-text-size-adjust: 100%; }
body {
  margin: 0;
  background: var(--lb-bg);
  color: var(--lb-fg);
  font-family: Georgia, "Noto Serif", "DejaVu Serif", serif;
  font-size: 1rem;
  line-height: 1.65;
  overflow-wrap: break-word;
  word-wrap: break-word;
}
body[data-theme="light"] { --lb-bg: #ffffff; --lb-fg: #1a1a1a; --lb-dim: #666666; --lb-accent: #2c6cb8; --lb-code-bg: #f1f1f1; --lb-rule: #dddddd; }
body[data-theme="sepia"] { --lb-bg: #f4ecd8; --lb-fg: #3b3328; --lb-dim: #7a6f5d; --lb-accent: #9a5b2f; --lb-code-bg: #ebe2cb; --lb-rule: #d8cdb4; }
body[data-theme="dark"] { --lb-bg: #121212; --lb-fg: #d6d6d6; --lb-dim: #9a9a9a; --lb-accent: #6aa9f0; --lb-code-bg: #222222; --lb-rule: #2e2e2e; }
.lb-head { max-width: 720px; margin: 0 auto; padding: 22px 18px 0; }
.lb-title { font-size: 1.65rem; line-height: 1.25; margin: 0 0 0.4rem; font-weight: 700; }
.lb-meta { color: var(--lb-dim); font-size: 0.82rem; margin: 0 0 0.2rem; }
.lb-reader { max-width: 720px; margin: 0 auto; padding: 14px 18px calc(110px + env(safe-area-inset-bottom, 0px)); }
.lb-reader p, .lb-reader ul, .lb-reader ol, .lb-reader dl, .lb-reader table, .lb-reader pre, .lb-reader blockquote { margin: 0 0 1.05em; }
.lb-reader h1, .lb-reader h2, .lb-reader h3, .lb-reader h4, .lb-reader h5, .lb-reader h6 { line-height: 1.28; margin: 1.5em 0 0.55em; font-weight: 700; }
.lb-reader h1 { font-size: 1.5rem; }
.lb-reader h2 { font-size: 1.35rem; }
.lb-reader h3 { font-size: 1.18rem; }
.lb-reader h4, .lb-reader h5, .lb-reader h6 { font-size: 1.05rem; }
.lb-reader a { color: var(--lb-accent); text-decoration: underline; text-underline-offset: 2px; }
.lb-reader img, .lb-reader picture { max-width: 100%; height: auto; }
.lb-reader img { display: block; margin: 0 auto; border-radius: 4px; }
.lb-reader figure { margin: 1.3em 0; }
.lb-reader figcaption { color: var(--lb-dim); font-size: 0.82rem; line-height: 1.4; margin-top: 0.45em; text-align: center; }
.lb-reader blockquote { padding: 0.1em 0 0.1em 1em; border-left: 3px solid var(--lb-accent); color: var(--lb-dim); font-style: italic; }
.lb-reader pre { background: var(--lb-code-bg); padding: 0.8em 1em; border-radius: 6px; overflow-x: auto; font-size: 0.85rem; line-height: 1.45; white-space: pre; }
.lb-reader code { background: var(--lb-code-bg); padding: 0.08em 0.28em; border-radius: 3px; font-family: "DejaVu Sans Mono", monospace; font-size: 0.88em; }
.lb-reader pre code { background: transparent; padding: 0; font-size: inherit; }
.lb-reader hr { border: 0; border-top: 1px solid var(--lb-rule); margin: 1.8em 0; }
.lb-reader table { border-collapse: collapse; width: 100%; display: block; overflow-x: auto; font-size: 0.9rem; }
.lb-reader th, .lb-reader td { border: 1px solid var(--lb-rule); padding: 0.4em 0.55em; text-align: left; }
.lb-reader ul, .lb-reader ol { padding-left: 1.4em; }
.lb-reader li { margin: 0.25em 0; }
.lb-reader sup, .lb-reader sub { font-size: 0.72em; line-height: 0; }
""".trimIndent()

    /** Тело обёртки после исходника readability.js. Никаких глобальных имён не создаёт. */
    private const val EXTRACT_JS = """
try {
  var proto = location.protocol;
  if (proto !== "http:" && proto !== "https:") return JSON.stringify({ ok: false, rid: rid, error: "scheme" });
  var totalElements = document.getElementsByTagName("*").length;
  if (totalElements > __MAX_ELEMS__) return JSON.stringify({ ok: false, rid: rid, error: "too_large" });

  var t0 = (window.performance && performance.now) ? performance.now() : Date.now();
  var clone = document.cloneNode(true);
  // v189: на Habr Readability втягивает в тело статьи мелкие мета-строки шапки
  // («Простой · 4 мин · 18K · Дайджест»). Вырезаем их из КЛОНА до парсинга: после
  // Readability классы уже стёрты (keepClasses:false), а узлы — часть шапки, не текста.
  // Только домены habr.com и только известные классы метаданных: другие сайты не затронуты.
  try {
    var host = String(location.hostname || "").toLowerCase();
    if (host === "habr.com" || host.endsWith(".habr.com")) {
      var HABR_META_SELECTORS = [
        ".tm-article-presenter__header .stats",
        ".tm-article-presenter__header .tm-article-labels",
        ".tm-article-presenter__header .tm-publication-hubs__container",
        ".tm-article-snippet__stats",
        ".tm-article-snippet__hubs",
        ".tm-article-snippet__labels",
        ".tm-article-snippet__lept"
      ];
      for (var hq = 0; hq < HABR_META_SELECTORS.length; hq++) {
        var junkNodes = clone.querySelectorAll(HABR_META_SELECTORS[hq]);
        for (var hi = junkNodes.length - 1; hi >= 0; hi--) {
          var junkNode = junkNodes[hi];
          if (junkNode && junkNode.parentNode) junkNode.parentNode.removeChild(junkNode);
        }
      }
    }
  } catch (e) {}
  var article = new Readability(clone, {
    charThreshold: __MIN_TEXT__,
    keepClasses: false,
    maxElemsToParse: __MAX_ELEMS__
  }).parse();
  if (!article || !article.content) return JSON.stringify({ ok: false, rid: rid, error: "no_article" });

  var text = (article.textContent || "").replace(/\s+/g, " ").trim();
  if (text.length < __MIN_TEXT__) return JSON.stringify({ ok: false, rid: rid, error: "too_short" });

  var base = document.baseURI;
  var pageBase = location.href.split("#")[0];
  function absolute(value) {
    try { return new URL(value, base).href; } catch (e) { return ""; }
  }
  function absolutizeSrcset(value) {
    var out = [];
    var parts = value.split(",");
    for (var pi = 0; pi < parts.length; pi++) {
      var part = parts[pi].trim();
      if (!part || part.toLowerCase().indexOf("data:") === 0) continue;
      var bits = part.split(/\s+/);
      var u = absolute(bits[0]);
      if (!u || !/^https?:/i.test(u)) continue;
      bits[0] = u;
      out.push(bits.join(" "));
    }
    return out.join(", ");
  }

  var holder = document.createElement("div");
  holder.innerHTML = article.content;

  var ALLOWED_TAGS = { A:1, ABBR:1, ARTICLE:1, ASIDE:1, B:1, BLOCKQUOTE:1, BR:1, CAPTION:1, CITE:1, CODE:1, COL:1, COLGROUP:1, DD:1, DEL:1, DFN:1, DIV:1, DL:1, DT:1, EM:1, FIGCAPTION:1, FIGURE:1, H1:1, H2:1, H3:1, H4:1, H5:1, H6:1, HR:1, I:1, IMG:1, INS:1, KBD:1, LI:1, MARK:1, OL:1, P:1, PICTURE:1, PRE:1, Q:1, RP:1, RT:1, RUBY:1, S:1, SAMP:1, SECTION:1, SMALL:1, SOURCE:1, SPAN:1, STRONG:1, SUB:1, SUP:1, TABLE:1, TBODY:1, TD:1, TFOOT:1, TH:1, THEAD:1, TIME:1, TR:1, U:1, UL:1, VAR:1, WBR:1, HEADER:1, FOOTER:1, MAIN:1, NAV:1 };
  var DROP_TAGS = { SCRIPT:1, STYLE:1, NOSCRIPT:1, IFRAME:1, FRAME:1, FRAMESET:1, OBJECT:1, EMBED:1, APPLET:1, FORM:1, INPUT:1, BUTTON:1, SELECT:1, OPTION:1, OPTGROUP:1, TEXTAREA:1, LABEL:1, LINK:1, META:1, BASE:1, SVG:1, MATH:1, CANVAS:1, VIDEO:1, AUDIO:1, TRACK:1, TEMPLATE:1, DIALOG:1, SLOT:1, PORTAL:1 };
  var ALLOWED_ATTRS = { href:1, src:1, srcset:1, sizes:1, alt:1, width:1, height:1, title:1, colspan:1, rowspan:1, scope:1, start:1, reversed:1, type:1, cite:1, datetime:1, lang:1, dir:1, id:1 };
  var LAZY_ATTRS = ["data-src", "data-original", "data-lazy-src", "data-url", "data-image", "data-original-src", "data-actualsrc", "data-echo", "data-lazy"];

  // 1) Опасные/интерактивные поддеревья — вон; незнакомые теги — развернуть (текст сохранить).
  var work = [];
  var initialNodes = holder.getElementsByTagName("*");
  for (var wi = 0; wi < initialNodes.length; wi++) work.push(initialNodes[wi]);
  for (var i = 0; i < work.length; i++) {
    var el = work[i];
    if (!el.parentNode) continue;
    var tag = el.tagName ? el.tagName.toUpperCase() : "";
    if (DROP_TAGS[tag]) { el.parentNode.removeChild(el); continue; }
    if (!ALLOWED_TAGS[tag]) {
      while (el.firstChild) el.parentNode.insertBefore(el.firstChild, el);
      el.parentNode.removeChild(el);
    }
  }

  // 2) Атрибуты: только белый список (никаких on*, style, class, data-*, formaction, srcdoc).
  for (var j = 0; j < work.length; j++) {
    var node2 = work[j];
    if (!node2.parentNode) continue;
    var attrs = node2.attributes;
    for (var a = attrs.length - 1; a >= 0; a--) {
      var an = attrs[a].name.toLowerCase();
      if (!ALLOWED_ATTRS[an]) node2.removeAttribute(attrs[a].name);
    }
  }

  // 3) Ссылки: абсолютные; javascript:/vbscript:/data: — вон; якоря на эту же страницу — в "#...".
  var anchors = holder.getElementsByTagName("a");
  for (var k = 0; k < anchors.length; k++) {
    var aEl = anchors[k];
    var href = aEl.getAttribute("href");
    if (href === null) continue;
    var h = href.trim();
    if (h.charAt(0) === "#") continue;
    var lower = h.toLowerCase();
    if (!h || lower.indexOf("javascript:") === 0 || lower.indexOf("vbscript:") === 0 || lower.indexOf("data:") === 0) {
      aEl.removeAttribute("href");
      continue;
    }
    var absHref = absolute(h);
    if (!absHref) { aEl.removeAttribute("href"); continue; }
    if (absHref.indexOf(pageBase + "#") === 0) {
      aEl.setAttribute("href", absHref.substring(pageBase.length));
    } else if (/^(https?:|mailto:|tel:)/i.test(absHref)) {
      aEl.setAttribute("href", absHref);
    } else {
      aEl.removeAttribute("href");
    }
  }

  // 4) Картинки: lazy-атрибуты → src/srcset, абсолютные URL, без гигантских data:.
  var imgList = [];
  var gotImgs = holder.getElementsByTagName("img");
  for (var gi = 0; gi < gotImgs.length; gi++) imgList.push(gotImgs[gi]);
  for (var m = 0; m < imgList.length; m++) {
    var img = imgList[m];
    if (!img.parentNode) continue;
    var src = img.getAttribute("src");
    var srcGood = false;
    if (src) {
      var st = src.trim();
      var stLower = st.toLowerCase();
      if (st.length > 0 && !(stLower.indexOf("data:") === 0 && st.length < 400)) srcGood = true;
    }
    if (!srcGood) {
      for (var li = 0; li < LAZY_ATTRS.length; li++) {
        var cand = img.getAttribute(LAZY_ATTRS[li]);
        if (!cand) continue;
        var candTrim = cand.trim();
        if (!candTrim || candTrim.toLowerCase().indexOf("javascript:") === 0) continue;
        var absSrc = absolute(candTrim);
        if (absSrc && /^https?:/i.test(absSrc)) {
          img.setAttribute("src", absSrc);
          src = absSrc;
          srcGood = true;
          break;
        }
      }
    }
    if (srcGood && src && src.toLowerCase().indexOf("data:") !== 0) {
      var absS = absolute(src.trim());
      if (absS && /^https?:/i.test(absS)) img.setAttribute("src", absS);
    }
    if (!srcGood && !img.getAttribute("src")) {
      var ds = img.getAttribute("data-srcset") || img.getAttribute("data-lazy-srcset");
      if (ds) img.setAttribute("srcset", ds);
    }
    var ss = img.getAttribute("srcset");
    if (ss) {
      var fixed = absolutizeSrcset(ss);
      if (fixed) img.setAttribute("srcset", fixed); else img.removeAttribute("srcset");
    }
    var finalSrc = img.getAttribute("src");
    if (finalSrc && finalSrc.toLowerCase().indexOf("data:") === 0 && finalSrc.length > __MAX_DATA_IMAGE__) {
      img.removeAttribute("src");
    }
    if (!img.getAttribute("src") && !img.getAttribute("srcset")) {
      img.parentNode.removeChild(img);
      continue;
    }
    img.setAttribute("loading", "lazy");
    img.setAttribute("decoding", "async");
    img.setAttribute("referrerpolicy", "no-referrer");
  }

  // 5) <source> внутри <picture>: только абсолютный srcset.
  var sourceList = [];
  var gotSources = holder.getElementsByTagName("source");
  for (var gs = 0; gs < gotSources.length; gs++) sourceList.push(gotSources[gs]);
  for (var s = 0; s < sourceList.length; s++) {
    var so = sourceList[s];
    if (!so.parentNode) continue;
    var ss2 = so.getAttribute("srcset") || so.getAttribute("data-srcset");
    if (ss2) { var fixed2 = absolutizeSrcset(ss2); if (fixed2) so.setAttribute("srcset", fixed2); else so.removeAttribute("srcset"); }
    else so.removeAttribute("srcset");
    so.removeAttribute("src");
    so.setAttribute("referrerpolicy", "no-referrer");
  }

  var t1 = (window.performance && performance.now) ? performance.now() : Date.now();
  return JSON.stringify({
    ok: true,
    rid: rid,
    title: String(article.title || ""),
    byline: String(article.byline || ""),
    siteName: String(article.siteName || ""),
    lang: String(article.lang || ""),
    dir: String(article.dir || ""),
    excerpt: String(article.excerpt || ""),
    length: text.length,
    ms: Math.round(t1 - t0),
    elements: totalElements,
    url: location.href,
    content: holder.innerHTML
  });
} catch (e) {
  return JSON.stringify({ ok: false, rid: rid, error: String((e && e.message) || e) });
}
"""
}
