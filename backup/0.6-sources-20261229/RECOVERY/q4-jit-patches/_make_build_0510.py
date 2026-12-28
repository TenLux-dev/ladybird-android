# -*- coding: utf-8 -*-
"""Generate stage0510/build_0510.py from stage059/build_059.py (0.5.9 -> 0.5.10)."""
import pathlib, sys
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
ROOT = pathlib.Path(r"E:\Workspace\_work\release-032"); D = ROOT / "release-058" / "stage0510"
t = (ROOT / "release-058" / "stage059" / "build_059.py").read_text(encoding="utf-8")

def between(t, a, b, new):
    i = t.find(a); assert i >= 0, "start not found: " + a[:70]
    j = t.find(b, i); assert j >= 0, "end not found: " + b[:70]
    return t[:i] + new + t[j:]

# ---- header ----
i = t.find('"""'); j = t.find('"""', i + 3) + 3
t = t[:i] + '''"""Build Limes 0.5.10 site staging from the LIVE 0.5.9 baseline (which carries the AI-SEO layer).
0.5.10 = 0.5.9 + W4 (scrollbar-wait-content, default ON) + FF fling 5b-3 (default ON) + raster 1.0 default + easter egg + version bump (vc58 / izzy 1050).
Inputs:  stage0510/baseline-live/ (copy of live 0.5.9), stage0510/notes-{ru,en}.md (writer frozen), release_0510_meta.json
Run: python release-058/stage0510/build_0510.py
"""''' + t[j:]
t = t.replace('M = json.loads((D / "release_059_meta.json").read_text(encoding="utf-8"))', 'M = json.loads((D / "release_0510_meta.json").read_text(encoding="utf-8"))')
t = t.replace('VER = "0.5.9"; VC = 57; IVC = 1049; ISO = "2026-12-28"', 'VER = "0.5.10"; VC = 58; IVC = 1050; ISO = "2026-12-29"')
t = t.replace('APK = "limes-0.5.9-arm64.apk"; IZZY = "limes-0.5.9-izzy-arm64.apk"', 'APK = "limes-0.5.10-arm64.apk"; IZZY = "limes-0.5.10-izzy-arm64.apk"')
# notes substitution: robust leftover check (regex placeholders only)
t = t.replace('    assert "__" not in t and "{{" not in t, [x for x in re.findall(r"__[A-Z_]+__", t)]', '    left = re.findall(r"__[A-Z_]+__", t); assert not left and "{{" not in t and "@@" not in t, left')

# ---- copy block ----
COPY = r'''# ---------------- copy: 0.5.10 ----------------
TITLE_RU = f"Limes {VER} — обновление: плавнее скролл (W4 + FF-флик + raster 1.0) и пасхалка"
TITLE_EN = f"Limes {VER} — update: smoother scrolling (W4 + FF fling + raster 1.0) and an easter egg"
DESC_RU = f"Limes {VER} — обновление: скроллбар больше не убегает вперёд контента (W4), флик как в Firefox/Vedalia, raster 1.0 в движении, пасхалка 1×, безопасность 0.5.9. Android 11+."
DESC_EN = f"Limes {VER} — update: the scrollbar no longer runs ahead of the content (W4), Firefox/Vedalia-like fling, raster 1.0 in motion, a first-launch easter egg, 0.5.9 security. Android 11+."
RU_N = "Неофициальная сборка на движке Ladybird. Не связана с Ladybird Browser Initiative."
EN_N = "Unofficial build based on the Ladybird engine. Not affiliated with the Ladybird Browser Initiative."
LEAD_RU_REL = f"<strong>{RU_N}</strong> Обновление от 29 декабря 2026: <strong>Limes {VER}</strong> — 0.5.9 + W4 (скроллбар не убегает вперёд контента), FF-флик, raster 1.0, пасхалка; безопасность 0.5.9 в базе."
LEAD_EN_REL = f"<strong>{EN_N}</strong> Update of 29 December 2026: <strong>Limes {VER}</strong> — 0.5.9 + W4 (scrollbar no longer runs ahead of content), FF fling, raster 1.0, an easter egg; 0.5.9 security in the base."

LEAD_RU = ("Обновление от 29 декабря 2026: <strong>Limes 0.5.10</strong> — 0.5.9 + плавнее скролл. "
           "<strong>W4 scrollbar-wait-content</strong> (default ON): scrollbar-only damage у правого края расширяется до полного растра — скроллбар больше не убегает вперёд контента (воблинг Tecno исправлен). "
           "<strong>FF-флик 5b-3</strong> (default ON; off: <code>ff-fling-off.flag</code>): затухание по времени, повторный флик подхватывает остаток импульса — single +111% (Moto) / +107% (Tecno), repeat ×3.7 / ×4.1; medium-флик короче (~−22%) — намеренно, в коридоре Firefox/Vedalia; без overshoot. "
           "<strong>Raster 1.0 в движении</strong> (default; <code>raster-scale.flag=0.75</code> возвращает 0.75): текст и границы резкие во время скролла. "
           "<strong>Пасхалка</strong> «Помогите, я запер…» / “Help, I am trapped…” — 1× на версию при первом запуске после обновления. "
           "<strong>В базе — 0.5.9:</strong> security-фиксы #19920 (URL расширения больше не уходит как Referer) и #20378 (HSTS применяется к именам с точкой в конце); <strong>0.5.8.1:</strong> hybrid 24→0, landscape-фикс, «Минимал», W2b, DNS auto-retry, автоскрытие панели, B3; <strong>0.5.8 и раньше:</strong> rv2off G57-гейт, inline-clip, upstream 2026.53, present-auto, DNS-шторка, close-all, new-tab, Q1 42.2 мс, int32, UX-пакет 0.5.6/0.5.7. "
           "<strong>Честно:</strong> 120 Гц на Moto — known issue (обход 60 Гц; 120 Гц на G76); landscape fps ниже; Q2 и темы не входят; две сборки — standard (vc58) и izzy (vc1050 / 0.5.10-izzy, без встроенного апдейтера). Неофициальная сборка на движке Ladybird, не связана с Ladybird Browser Initiative.")
LEAD_EN = ("Update of 29 December 2026: <strong>Limes 0.5.10</strong> — 0.5.9 + smoother scrolling. "
           "<strong>W4 scrollbar-wait-content</strong> (default ON): scrollbar-only damage at the right edge expands to the full raster — the scrollbar no longer runs ahead of the content (the Tecno wobble is fixed). "
           "<strong>FF fling 5b-3</strong> (default ON; off: <code>ff-fling-off.flag</code>): time-based decay, a repeat flick carries the remaining momentum — single +111% (Moto) / +107% (Tecno), repeat ×3.7 / ×4.1; medium flicks are shorter (~−22%) — intentional, inside the Firefox/Vedalia corridor; no overshoot. "
           "<strong>Raster 1.0 in motion</strong> (default; <code>raster-scale.flag=0.75</code> restores 0.75): text and edges stay sharp while scrolling. "
           "<strong>Easter egg</strong> “Help, I am trapped…” — once per version on the first launch after an update. "
           "<strong>In the base — 0.5.9:</strong> security fixes #19920 (an extension's URL is no longer sent as the Referer) and #20378 (HSTS applies to trailing-dot names); <strong>0.5.8.1:</strong> hybrid 24→0, landscape fix, “Минимал”, W2b, DNS auto-retry, address-bar auto-hide, B3; <strong>0.5.8 and earlier:</strong> rv2off G57 gate, inline-clip, upstream 2026.53, present-auto, DNS curtain, close-all, new-tab, Q1 42.2 ms, int32, 0.5.6/0.5.7 UX package. "
           "<strong>Honest:</strong> 120 Hz on the Moto — known issue (60 Hz workaround; 120 Hz on G76); landscape fps is lower; Q2 and themes are not included; two builds — standard (vc58) and izzy (vc1050 / 0.5.10-izzy, no built-in updater). Unofficial build based on the Ladybird engine, not affiliated with the Ladybird Browser Initiative.")

H1SUB_RU = f"{VER}: плавнее скролл — W4 (скроллбар не убегает вперёд контента), FF-флик, raster 1.0, пасхалка; + безопасность 0.5.9"
H1SUB_EN = f"{VER}: smoother scrolling — W4 (scrollbar no longer runs ahead of content), FF fling, raster 1.0, easter egg; plus 0.5.9 security"

CARD_NEW_RU = [
 '<div class="card"><h3>🧲 W4: скроллбар больше не убегает вперёд контента (воблинг Tecno)</h3><p><code>W4 scrollbar-wait-content</code> (default ON): scrollbar-only damage у правого края расширяется до полного растра — полоса прокрутки и контент всегда показывают одну и ту же позицию. Раньше в быстром флинге скроллбар обновлялся раньше, чем дорисовывался контент на новом смещении, и низ «слегка отставал». Инвариант W4 при FF ON: scrollbar-column 0/0 (Tecno, gpu-diag ×2).</p></div>',
 '<div class="card"><h3>🖱 FF-флик: как в Firefox/Vedalia (5b-3, default ON)</h3><p>Затухание по времени <code>exp(−k·dt)</code>, k=1.25/с; повторный флик подхватывает остаток импульса (carry 0.68). A/B (Moto): single 1664/1662→3514/3523 (+111%), repeat 2983/3114→12897/12877 (+315%, ×3.7); Tecno: single +107%, repeat ×4.1. Medium-флик короче W2b (~−22%) — намеренно, в коридоре Firefox/Vedalia (586–587 / 433–504); без overshoot. Выключается <code>ff-fling-off.flag</code>.</p></div>',
 '<div class="card"><h3>🖼 Raster 1.0 в движении (default)</h3><p>Раньше во время скролла кадр рисовался в 0.75 разрешения и «доростал» после остановки; теперь в движении <strong>1.0</strong> — текст и границы резкие. 0.75 возвращается флагом <code>raster-scale.flag=0.75</code> (<code>raster-scale-off.flag</code> — 1.0). S0: 0.75 vs 1.0 без разницы (Moto 8.34/8.33, Tecno 16.77/16.75); пиксель RC vs 0.5.9: mean_abs 0.207, changed 0.13%.</p></div>',
 '<div class="card"><h3>🐣 Пасхалка при первом запуске — 1× на версию</h3><p>«Помогите, я запер…» / “Help, I am trapped…” — маленькая сценка на стартовой (typewriter→hold→backspace→обычный hint), показывается один раз на версию (<code>last_seen_version_code</code>); стоп на focus/input/onPause; reduced-motion — статично. Проверено: первый запуск после апгрейда → сценка, второй → обычный hint.</p></div>',
]
CARD_NEW_EN = [
 '<div class="card"><h3>🧲 W4: the scrollbar no longer runs ahead of the content (Tecno wobble)</h3><p><code>W4 scrollbar-wait-content</code> (default ON): scrollbar-only damage at the right edge expands to the full raster — the scrollbar and the content always show the same position. Before, during a fast fling the scrollbar strip refreshed before the content at the new offset was drawn, so the bottom seemed to lag slightly. W4 invariant with FF ON: scrollbar-column 0/0 (Tecno, gpu-diag ×2).</p></div>',
 '<div class="card"><h3>🖱 FF fling: Firefox/Vedalia-like (5b-3, default ON)</h3><p>Time-based decay <code>exp(−k·dt)</code>, k=1.25/s; a repeat flick carries the remaining momentum (carry 0.68). A/B (Moto): single 1664/1662→3514/3523 (+111%), repeat 2983/3114→12897/12877 (+315%, ×3.7); Tecno: single +107%, repeat ×4.1. Medium flicks are shorter than W2b (~−22%) — intentional, inside the Firefox/Vedalia corridor (586–587 / 433–504); no overshoot. Disable with <code>ff-fling-off.flag</code>.</p></div>',
 '<div class="card"><h3>🖼 Raster 1.0 in motion (default)</h3><p>The frame used to be drawn at 0.75 raster scale during scrolling and settled afterwards; now it stays at <strong>1.0</strong> in motion — text and edges stay sharp. 0.75 can be restored with <code>raster-scale.flag=0.75</code> (<code>raster-scale-off.flag</code> — 1.0). S0: 0.75 vs 1.0 makes no difference (Moto 8.34/8.33, Tecno 16.77/16.75); RC vs 0.5.9 pixels: mean_abs 0.207, changed 0.13%.</p></div>',
 '<div class="card"><h3>🐣 First-launch easter egg — once per version</h3><p>“Help, I am trapped…” — a tiny scene on the start page (typewriter→hold→backspace→normal hint), shown once per version (<code>last_seen_version_code</code>); stops on focus/input/onPause; reduced-motion — static. Verified: first launch after the upgrade → the scene, second launch → the normal hint.</p></div>',
]
KNOWN_RU = ('<div class="card"><h3>⚠️ Known issues 0.5.10 и QA</h3><p><strong>Moto G60s:</strong> гонка/порча при быстром скролле на <strong>120 Гц</strong> (и rv2on, и rv2off; gpu-sync не лечит; 120 Гц на G76); <strong>60 Гц — обход</strong> (<code>settings put system peak_refresh_rate 60</code> / <code>min_refresh_rate 60</code>, потом вернуть 120/120). <strong>Landscape:</strong> fps ниже (не оптимизировали). Tiled/replay — pre-existing. <strong>Воблинг Tecno</strong> (скроллбар убегал вперёд контента) — <strong>исправлен в 0.5.10 (W4)</strong>. '
              '<strong>QA-гейт 0.5.10 (q4-jit, release APK):</strong> 13 стр 744 pass / 0 fail, x500 median 104.2 (FENCE чист), tenlux scroll_probe 8.34 мс / p95 15.89 / fps 112, wiki 8.36 мс (p95 58.71 — load-столл remote-вики в этом прогоне; на RC 8.34 / p95 16.69), пасхалка 1×, izzy install/launch OK, FATAL/ANR 0. Независимый прогон q4-qa на 0.5.10 не проводился (последний независимый — 0.5.9, GO).</p></div>')
KNOWN_EN = ('<div class="card"><h3>⚠️ Known issues 0.5.10 and QA</h3><p><strong>Moto G60s:</strong> a race/corruption on fast scroll at <strong>120 Hz</strong> (both rv2on and rv2off; gpu-sync does not cure it; 120 Hz on G76); <strong>60 Hz is the workaround</strong> (<code>settings put system peak_refresh_rate 60</code> / <code>min_refresh_rate 60</code>, then restore 120/120). <strong>Landscape:</strong> fps is lower (not optimised). Tiled/replay is pre-existing. <strong>The Tecno wobble</strong> (the scrollbar running ahead of the content) — <strong>fixed in 0.5.10 (W4)</strong>. '
            '<strong>QA gate 0.5.10 (q4-jit, release APK):</strong> 13 pages 744 pass / 0 fail, x500 median 104.2 (FENCE clean), tenlux scroll_probe 8.34 ms / p95 15.89 / fps 112, wiki 8.36 ms (p95 58.71 — remote wiki load stall in that run; RC 8.34 / p95 16.69), easter egg 1×, izzy install/launch OK, FATAL/ANR 0. No independent q4-qa run on 0.5.10 (the last independent one was 0.5.9, GO).</p></div>')
SCOPE_RU = ('<div class="card"><h3>🚫 Состав 0.5.10: 0.5.9 + W4/FF-флик/raster 1.0/пасхалка, standard + izzy, что не вошло</h3><p><strong>0.5.10 = 0.5.9 + W4 scrollbar-wait-content (default ON) + FF-флик 5b-3 (default ON) + raster 1.0 default + пасхалка + version bump.</strong> <strong>Две сборки: standard + izzy.</strong> <code>limes-0.5.10-arm64.apk</code> (vc<strong>58</strong>, <code>0.5.10</code>, встроенный апдейтер) и <code>limes-0.5.10-izzy-arm64.apk</code> (vc<strong>1050</strong>, <code>0.5.10-izzy</code>, без встроенного апдейтера, обновления через F-Droid); тот же код (libs == standard), TenLux. Ставится поверх 0.5.9 (vc57/1049), 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 (vc53/1045) и 0.5.6 (vc46) с сохранением данных. <strong>В базе — 0.5.9:</strong> security-фиксы #19920 Referer, #20378 HSTS trailing dot; <strong>0.5.8.1/0.5.8:</strong> landscape-fix, «Минимал», W2b, DNS auto-retry, автоскрытие панели (6 с), B3.1/B3.4a/B3.5, rv2off G57-гейт, inline-clip, upstream 2026.53, present-auto, DNS-шторка, close-all, new-tab, Q1 42.2 мс, int32, UX-пакет 0.5.6/0.5.7. Не вошло: фикс 120 Гц на Moto, Q2 sort, темы, extras, 03fb, dbd, ASurface, полная JIT-волна; гейты BG-anim/scrollbar/vector-image, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A.</p></div>')
SCOPE_EN = ('<div class="card"><h3>🚫 0.5.10 scope: 0.5.9 + W4/FF fling/raster 1.0/easter egg, standard + izzy, what is not included</h3><p><strong>0.5.10 = 0.5.9 + W4 scrollbar-wait-content (default ON) + FF fling 5b-3 (default ON) + raster 1.0 default + an easter egg + a version bump.</strong> <strong>Two builds: standard + izzy.</strong> <code>limes-0.5.10-arm64.apk</code> (vc<strong>58</strong>, <code>0.5.10</code>, built-in updater) and <code>limes-0.5.10-izzy-arm64.apk</code> (vc<strong>1050</strong>, <code>0.5.10-izzy</code>, no built-in updater, updates via F-Droid); the same code (libs == standard), TenLux. Installs over 0.5.9 (vc57/1049), 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 (vc53/1045) and 0.5.6 (vc46) with data kept. <strong>In the base — 0.5.9:</strong> security fixes #19920 Referer, #20378 HSTS trailing dot; <strong>0.5.8.1/0.5.8:</strong> landscape fix, “Минимал”, W2b, DNS auto-retry, address-bar auto-hide (6 s), B3.1/B3.4a/B3.5, rv2off G57 gate, inline-clip, upstream 2026.53, present-auto, DNS curtain, close-all, new-tab, Q1 42.2 ms, int32, 0.5.6/0.5.7 UX package. Not included: the Moto 120 Hz fix, Q2 sort, themes, extras, 03fb, dbd, ASurface, the full JIT wave; the BG-anim/scrollbar/vector-image gates, diag/override, per-quad clip/chunked rings; B3.2/B3.3/B3.4b/6A.</p></div>')

def sub1(s, old, new, must=True, multi=False):
    if old not in s:
        if must: raise AssertionError("anchor not found: " + old[:90].replace("\n", " "))
        return s
    if not multi: assert s.count(old) == 1, (s.count(old), old[:80])
    return s.replace(old, new)

def rng(s, start, end, new):
    i = s.find(start); assert i >= 0, "start not found: " + start[:90]
    j = s.find(end, i); assert j >= 0, "end not found: " + end[:60]
    return s[:i] + new + s[j + len(end):]

FAQVisible = None
def rebuild_faq_ld(s):
    # parse visible FAQ and replace FAQPage.mainEntity in JSON-LD (keeps visible == JSON-LD 1:1)
    pairs = re.findall(r'<details class="faq-item"><summary>(.*?)</summary><div class="faq-a"><p>(.*?)</p></div></details>', s, re.S)
    items = [{"q": html.unescape(q).strip(), "a": html.unescape(re.sub(r"<[^>]+>", "", a)).strip()} for q, a in pairs]
    i = s.find('<script type="application/ld+json">'); j = s.find("</script>", i)
    g = json.loads(s[i + len('<script type="application/ld+json">'):j])
    fq = next(x for x in g["@graph"] if x.get("@type") == "FAQPage")
    fq["mainEntity"] = [{"@type": "Question", "name": it["q"], "acceptedAnswer": {"@type": "Answer", "text": it["a"]}} for it in items]
    return s[:i + len('<script type="application/ld+json">')] + json.dumps(g, ensure_ascii=False) + s[j:], len(items)

'''
t = between(t, '# ---------------- copy: 0.5.9 ----------------', '# ================= PRODUCT PAGES =================', COPY)

# ---- product pages block ----
PROD = r'''# ================= PRODUCT PAGES =================
PROD = {"ru": ("index.html", dict(lead=LEAD_RU, h1sub=H1SUB_RU, cards=CARD_NEW_RU, known=KNOWN_RU, scope=SCOPE_RU)), "en": ("en/index.html", dict(lead=LEAD_EN, h1sub=H1SUB_EN, cards=CARD_NEW_EN, known=KNOWN_EN, scope=SCOPE_EN))}
assert M["prev"] == "0.5.9" and M["prev_vc"] == 57 and M["prev_ivc"] == 1049
for lang, (rel, p) in PROD.items():
    s = (BL / "limes" / rel).read_text(encoding="utf-8"); orig = s
    # 1) global version token 0.5.9 -> 0.5.10 (historical 0.5.8.1 / 0.5.8 mentions untouched)
    s = s.replace("0.5.9", VER)
    assert "0.5.9" not in s
    if lang == "ru":
        # A) history: LIMITS first bullet prefix
        new_pref = ("<li><strong>0.5.10 — обновление (29.12.2026), standard + izzy (vc1050 / 0.5.10-izzy; иззи — без встроенного апдейтера, обновления через F-Droid).</strong> "
                    "0.5.10 = 0.5.9 + W4 scrollbar-wait-content (default ON) + FF-флик 5b-3 (default ON) + raster 1.0 default + пасхалка + version bump; 120 Гц на Moto и landscape не менялись. "
                    "<strong>0.5.9 (в базе):</strong> security-фикс: 2 cherry-pick (#19920 Referer, #20378 HSTS trailing dot) + version bump; перф/UI не менялись. "
                    "<strong>0.5.8.1 (в базе):</strong> 0.5.8 + hotfix hybrid (HYBRID_MAX_REJECTED_RUNS 24→0: hybrid только для планов без rejected-ранов; rejected>0 → oldpath; A/B Moto: wiki en 30.6 → 50.8 fps, tenlux 32.2 → 58.0 fps; x500/habr/ru-wiki/Tecno без изменений; смоук candidate2: tenlux 59.9 fps, локальная wiki-copy 107.6 fps, FATAL 0). ")
        s = rng(s, "<li><strong>0.5.10 — патч безопасности (28.12.2026), standard + izzy (vc1049 / 0.5.10-izzy", "FATAL 0). ", new_pref)
        # B) wobbling: fixed in 0.5.10 (W4) — LIMITS + honest-limits
        s = sub1(s, "<strong>Tecno</strong> — лёгкий «воблинг» (minor); в landscape fps ниже (флинг 20→8 после поворота — не оптимизировали; портрет 110–114 fps, ref 120). Tiled/replay-путь — pre-existing.",
                    "<strong>Tecno</strong> — воблинг (скроллбар убегал вперёд контента) исправлен в 0.5.10 (W4); в landscape fps ниже (флинг 20→8 после поворота — не оптимизировали; портрет 110–114 fps, ref 120). Tiled/replay-путь — pre-existing.")
        s = sub1(s, "Плюс лёгкий «воблинг» на Tecno (minor, без цифр).", "Воблинг на Tecno (скроллбар убегал вперёд контента) — исправлен в 0.5.10 (W4).")
        s = sub1(s, "После 0.5.8.1 (и в 0.5.10): tenlux 57.8–60.4 fps, wiki en (oldpath) ~50–103 fps (n=2–6; зависит от контента/окна), x500 102.3–103.2.",
                    "0.5.10 (release APK, Moto): x500 median 104.2 (FENCE чист), tenlux scroll_probe 8.34 мс / p95 15.89 / fps 112, wiki 8.36 мс (p95 58.71 — load-столл remote-вики; на RC 8.34 / p95 16.69), пасхалка 1×, FATAL/ANR 0.")
        QA_BLOCK = ("<strong>QA-гейт 0.5.10 (q4-jit, release APK; независимый q4-qa на 0.5.10 не проводился):</strong> 13 стр 744 pass / 0 fail, x500 median 104.2 (FENCE чист), tenlux scroll_probe 8.34 мс / p95 15.89 / fps 112, wiki 8.36 мс (p95 58.71 — load-столл remote-вики; на RC 8.34 / p95 16.69), пасхалка 1×, izzy install/launch OK, FATAL/ANR 0.</li>")
    else:
        new_pref = ("<li><strong>0.5.10 — update (29 Dec 2026), standard + izzy (vc1050 / 0.5.10-izzy; izzy — without the built-in updater, updates via F-Droid).</strong> "
                    "0.5.10 = 0.5.9 + W4 scrollbar-wait-content (default ON) + FF fling 5b-3 (default ON) + raster 1.0 default + an easter egg + a version bump; 120 Hz on the Moto and landscape are unchanged. "
                    "<strong>0.5.9 (in the base):</strong> security fixes: 2 cherry-picks (#19920 Referer, #20378 HSTS trailing dot) + a version bump; performance/UI unchanged. "
                    "<strong>0.5.8.1 (in the base):</strong> 0.5.8 + the hybrid hotfix (HYBRID_MAX_REJECTED_RUNS 24→0: hybrid only for plans without rejected runs; rejected>0 → oldpath; A/B Moto: wiki en 30.6 → 50.8 fps, tenlux 32.2 → 58.0 fps; x500/habr/ru-wiki/Tecno unchanged; candidate2 smoke: tenlux 59.9 fps, local wiki copy 107.6 fps, FATAL 0). ")
        s = rng(s, "<li><strong>0.5.10 — security patch (28 Dec 2026), standard + izzy (vc1049 / 0.5.10-izzy", "FATAL 0). ", new_pref)
        s = sub1(s, "<strong>Tecno:</strong> a slight “wobbling” (minor); landscape fps is lower (not optimised). Tiled/replay is pre-existing.",
                    "<strong>Tecno:</strong> the wobble (the scrollbar ran ahead of the content) was fixed in 0.5.10 (W4); landscape fps is lower (not optimised). Tiled/replay is pre-existing.")
        s = sub1(s, "Plus light “wobbling” on the Tecno (minor, no numbers).", "The Tecno wobble (the scrollbar ran ahead of the content) was fixed in 0.5.10 (W4).")
        s = sub1(s, "After the 0.5.8.1 hotfix (and in 0.5.10): tenlux 57.8–60.4 fps, wiki en (oldpath) ~50–103 fps (n=2–6; depends on content/window), x500 102.3–103.2.",
                    "0.5.10 (release APK, Moto): x500 median 104.2 (FENCE clean), tenlux scroll_probe 8.34 ms / p95 15.89 / fps 112, wiki 8.36 ms (p95 58.71 — remote wiki load stall; RC 8.34 / p95 16.69), easter egg 1×, FATAL/ANR 0.")
        QA_BLOCK = ("<strong>QA gate 0.5.10 (q4-jit, release APK; no independent q4-qa run on 0.5.10):</strong> 13 pages 744 pass / 0 fail, x500 median 104.2 (FENCE clean), tenlux scroll_probe 8.34 ms / p95 15.89 / fps 112, wiki 8.36 ms (p95 58.71 — remote wiki load stall; RC 8.34 / p95 16.69), easter egg 1×, izzy install/launch OK, FATAL/ANR 0.</li>")
    s = rng(s, "<strong>QA:</strong> 0.5.10 — q4-qa", "</li>", QA_BLOCK)
    # 3) FAQ: version codes + install-over line (visible + JSON-LD -> multi=True)
    if lang == "ru":
        s = sub1(s, "0.5.10 ставится поверх 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 и 0.5.6", "0.5.10 ставится поверх 0.5.9 (vc57/1049), 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 и 0.5.6", multi=True)
    else:
        s = sub1(s, "0.5.10 installs over 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 and 0.5.6", "0.5.10 installs over 0.5.9 (vc57/1049), 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 and 0.5.6", multi=True)
    # 4) hero lead + h1-sub
    i = s.find('<p class="lead">'); assert i > 0 and s.find('<p class="lead">', i + 1) == -1
    s = re.sub(r'<p class="lead">.*?</p>', lambda m: f'<p class="lead">{p["lead"]}</p>', s, count=1, flags=re.S)
    s = re.sub(r'<span class="h1-sub">.*?</span>', lambda m: f'<span class="h1-sub">{p["h1sub"]}</span>', s, count=1)
    # 5) cards: insert 4 new after the grid opens of "what's new"
    m = re.search(r'(<h2>[^<]*0\.5\.10</h2>\s*<div class="grid">\s*)', s); assert m, "whats-new grid anchor"
    s = s[:m.end()] + "\n".join(p["cards"]) + "\n" + s[m.end():]
    # known issues card + scope card replace
    s, n1 = re.subn(r'<div class="card"><h3>[^<]*(?:Known issues|Известные)[^<]*</h3>.*?</p></div>', lambda _: p["known"], s, count=1, flags=re.S); assert n1 == 1
    s, n2 = re.subn(r'<div class="card"><h3>[^<]*(?:Состав|scope)[^<]*</h3>.*?</p></div>', lambda _: p["scope"], s, count=1, flags=re.S); assert n2 == 1
    # more summary
    if lang == "ru":
        s = sub1(s, '<span class="more-title">Ещё 8 изменений 0.5.10</span><span class="more-hint">security-фиксы (#19920 Referer, #20378 HSTS), hotfix hybrid, landscape, «Минимал», W2b, DNS auto-retry, автоскрытие панели, B3 и честные оговорки</span>',
                '<span class="more-title">Ещё 12 изменений 0.5.10</span><span class="more-hint">W4, FF-флик, raster 1.0, пасхалка; security-фиксы (#19920 Referer, #20378 HSTS), hotfix hybrid, landscape, «Минимал», W2b, DNS auto-retry, автоскрытие панели, B3 и честные оговорки</span>')
    else:
        s = sub1(s, '<span class="more-title">8 more changes in 0.5.10</span><span class="more-hint">security fixes (#19920 Referer, #20378 HSTS), hybrid hotfix, landscape, “Минимал”, W2b, DNS auto-retry, auto-hide, B3 and honest caveats</span>',
                '<span class="more-title">12 more changes in 0.5.10</span><span class="more-hint">W4, FF fling, raster 1.0, easter egg; security fixes (#19920 Referer, #20378 HSTS), hybrid hotfix, landscape, “Минимал”, W2b, DNS auto-retry, auto-hide, B3 and honest caveats</span>')
    # 6) honest-limits last bullet
    if lang == "ru":
        hnew = ("<li><strong>0.5.10 — обновление, независимый QA-прогон на 0.5.10 не проводился.</strong> Меняются: W4 (default ON), FF-флик 5b-3 (default ON), raster 1.0 default, пасхалка (1× на версию) + version bump; состав — 0.5.9 (security #19920/#20378), 0.5.8.1, 0.5.8. QA-гейт release APK — q4-jit: 13 стр 744 pass / 0 fail, x500 median 104.2 (FENCE чист), tenlux scroll_probe 8.34 мс / p95 15.89 / fps 112, wiki 8.36 мс (p95 58.71 — load-столл remote-вики; на RC 8.34 / p95 16.69), пасхалка 1×, izzy install/launch OK, FATAL/ANR 0; последний независимый q4-qa — 0.5.9 (GO). Неофициальная сборка на движке Ladybird, не связана с Ladybird Browser Initiative.</li>")
    else:
        hnew = ("<li><strong>0.5.10 is an update with no independent QA run of its own.</strong> Changing: W4 (default ON), FF fling 5b-3 (default ON), raster 1.0 default, an easter egg (once per version) + a version bump; the composition is 0.5.9 (security #19920/#20378), 0.5.8.1, 0.5.8. QA gate of the release APK — q4-jit: 13 pages 744 pass / 0 fail, x500 median 104.2 (FENCE clean), tenlux scroll_probe 8.34 ms / p95 15.89 / fps 112, wiki 8.36 ms (p95 58.71 — remote wiki load stall; RC 8.34 / p95 16.69), easter egg 1×, izzy install/launch OK, FATAL/ANR 0; the last independent q4-qa run was 0.5.9 (GO). Unofficial build on the Ladybird engine, not affiliated with the Ladybird Browser Initiative.</li>")
    s = rng(s, "<li><strong>0.5.10 — патч безопасности, полного QA-цикла на нём нет.</strong>" if lang == "ru" else "<li><strong>0.5.10 is a security patch with no full QA cycle of its own.</strong>", "</li>", hnew)
    # 7) numeric fixes
    s = s.replace("versionCode 57 (izzy 1049)", "versionCode 58 (izzy 1050)")
    s = s.replace("versionCode 57", "versionCode 58").replace("versionCode 1049", "versionCode 1050")
    s = s.replace("95 651 027", APK_SHORT).replace("95 650 523", IZZY_SHORT).replace("95,651,027", tc(APK_SIZE)).replace("95,650,523", tc(IZZY_SIZE))
    s = s.replace("95,7 МБ", f"{APK_MIB_RU} МБ").replace("95.7 MB", f"{APK_MIB_EN} MB")
    s = s.replace("1e5e42b4623e5e605b5edcee0e1582029d4fb70ec2619f3844d42511c5829f20", APK_SHA)
    s = s.replace("453f83b11d099073bb8672a68b935d466d9696a357e05b95b75a37f2529cdf33", IZZY_SHA)
    s = s.replace("1e5e42b4623e…", APK_SHA[:12] + "…")
    s = s.replace('"datePublished": "2026-12-28"', '"datePublished": "2026-12-29"')
    for stale in ("1e5e42b4", "453f83b1", "95 651 027", "95 650 523", "95,651,027", "95,650,523", "versionCode 57", "versionCode 1049", "izzy 1049", "vc1049"):
        if stale in s:
            i = s.find(stale); print("STALE", rel, stale, repr(s[max(0, i - 150):i + 90])); raise SystemExit(1)
    assert "0.5.8.1" in s and "0.5.9" in s and "0.5.10" in s
    # 8) FAQ JSON-LD 1:1 with visible
    s, nfaq = rebuild_faq_ld(s); assert nfaq == 7, nfaq
    ncards = s.count('<div class="card"><h3>')
    assert len(re.findall(r"<h2", s)) == 7 and ncards == 18 + 10, (len(re.findall(r"<h2", s)), ncards)
    assert s.count("<li>") == s.count("</li>"), (s.count("<li>"), s.count("</li>"))
    (SITE / "limes" / rel).write_text(s, encoding="utf-8", newline="\n")
    print(f"product {lang}: {len(orig)} -> {len(s)} chars; cards {ncards} (4 new + 2 security + 12 old + 10 features); FAQ 7; H2 7")

'''
t = between(t, '# ================= PRODUCT PAGES =================', '# ================= root badge =================', PROD)

# ---- root badge ----
ROOT = r'''# ================= root badge =================
r = (BL / "index.html").read_text(encoding="utf-8")
assert r.count("Android 0.5.9") == 1
r = r.replace("Android 0.5.9", "Android 0.5.10")
(SITE / "index.html").write_text(r, encoding="utf-8", newline="\n")

'''
t = between(t, '# ================= root badge =================', '# ================= changelog =================', ROOT)

# ---- changelog ----
CL = r'''# ================= changelog =================
CL = {
 "ru": "**0.5.10 — обновление: плавнее скролл (W4 + FF-флик + raster 1.0) и пасхалка; безопасность из 0.5.9.** **W4 scrollbar-wait-content** (default ON): scrollbar-only damage у правого края расширяется до полного растра — скроллбар больше не убегает вперёд контента (воблинг Tecno исправлен). **FF-флик 5b-3** (default ON; off: `ff-fling-off.flag`): затухание по времени exp(−k·dt), k=1.25/с; повторный флик подхватывает остаток импульса (carry 0.68): A/B Moto single 1664/1662→3514/3523 (+111%), repeat 2983/3114→12897/12877 (+315%, ×3.7); Tecno single +107%, repeat ×4.1; medium-флик короче (~−22%) — намеренно, в коридоре Firefox/Vedalia; без overshoot. **Raster 1.0 в движении** (default; `raster-scale.flag=0.75` возвращает 0.75). **Пасхалка** «Помогите, я запер…» / “Help, I am trapped…” — 1× на версию (`last_seen_version_code`). **Безопасность (из 0.5.9):** #19920 Referer, #20378 HSTS trailing dot. **QA-гейт release APK — q4-jit:** 13 стр 744 pass / 0 fail, x500 median 104.2 (FENCE чист), tenlux scroll_probe 8.34 мс / p95 15.89 / fps 112, wiki 8.36 мс (p95 58.71 — load-столл remote-вики; на RC 8.34 / p95 16.69), пасхалка 1×, izzy install/launch OK, FATAL/ANR 0; независимый прогон q4-qa на 0.5.10 не проводился (последний — 0.5.9, GO). 120 Гц на Moto и landscape fps не менялись. standard vc**58** (`limes-0.5.10-arm64.apk`) + izzy vc**1050** (`limes-0.5.10-izzy-arm64.apk`, без апдейтера); ставится поверх 0.5.9 (vc57/1049), 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 и 0.5.6.",
 "en": "**0.5.10 — update: smoother scrolling (W4 + FF fling + raster 1.0) and an easter egg; security from 0.5.9.** **W4 scrollbar-wait-content** (default ON): scrollbar-only damage at the right edge expands to the full raster — the scrollbar no longer runs ahead of the content (the Tecno wobble is fixed). **FF fling 5b-3** (default ON; off: `ff-fling-off.flag`): time-based decay exp(−k·dt), k=1.25/s; a repeat flick carries the remaining momentum (carry 0.68): A/B Moto single 1664/1662→3514/3523 (+111%), repeat 2983/3114→12897/12877 (+315%, ×3.7); Tecno single +107%, repeat ×4.1; medium flicks are shorter (~−22%) — intentional, inside the Firefox/Vedalia corridor; no overshoot. **Raster 1.0 in motion** (default; `raster-scale.flag=0.75` restores 0.75). **Easter egg** “Help, I am trapped…” — once per version (`last_seen_version_code`). **Security (from 0.5.9):** #19920 Referer, #20378 HSTS trailing dot. **QA gate of the release APK — q4-jit:** 13 pages 744 pass / 0 fail, x500 median 104.2 (FENCE clean), tenlux scroll_probe 8.34 ms / p95 15.89 / fps 112, wiki 8.36 ms (p95 58.71 — remote wiki load stall; RC 8.34 / p95 16.69), easter egg 1×, izzy install/launch OK, FATAL/ANR 0; no independent q4-qa run on 0.5.10 (the last one was 0.5.9, GO). 120 Hz on the Moto and landscape fps are unchanged. standard vc**58** (`limes-0.5.10-arm64.apk`) + izzy vc**1050** (`limes-0.5.10-izzy-arm64.apk`, no updater); installs over 0.5.9 (vc57/1049), 0.5.8.1 (vc56/1048), 0.5.8 (vc55/1047), 0.5.7 and 0.5.6.",
}
CLJSON = {"ru": [CL["ru"]], "en": [CL["en"]]}
old_cl = json.loads((BL / "limes/changelog.json").read_text(encoding="utf-8"))
assert list(old_cl.keys()) == [str(x) for x in range(35, 47)] + ["53", "55", "56", "57"], list(old_cl.keys())
cum = dict(old_cl); cum["58"] = CLJSON
cb = (json.dumps(cum, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
for pth in (SITE / "limes/changelog.json", SITE / "ladybird/changelog.json"):
    pth.write_bytes(cb)
print("changelog:", list(cum.keys()), "bytes", len(cb))

'''
t = between(t, '# ================= changelog =================', '# ================= latest.json =================', CL)

# ---- latest SHORT ----
SHORT = '''SHORT = ("Limes 0.5.10 — обновление (29.12.2026): 0.5.9 + W4 (скроллбар больше не убегает вперёд контента — воблинг Tecno исправлен), FF-флик 5b-3 (single +111% / repeat ×3.7 на Moto; medium ~−22%, как в FF/Vedalia), raster 1.0 в движении (0.75 — флагом), пасхалка 1× на версию; безопасность 0.5.9 (#19920 Referer, #20378 HSTS). "
         "QA-гейт release APK (q4-jit): 13 стр 744 pass / 0 fail, x500 median 104.2 (FENCE чист), tenlux scroll_probe 8.34 мс / p95 15.89 / fps 112, wiki 8.36 мс (p95 58.71 — load-столл remote-вики; на RC 8.34 / p95 16.69), пасхалка 1×, izzy install/launch OK, FATAL/ANR 0; независимый q4-qa на 0.5.10 не проводился. "
         "standard (vc58) + izzy (vc1050). Known issues: Moto 120 Гц гонка (обход 60 Гц), landscape fps ниже, tiled/replay pre-existing; воблинг Tecno исправлен (W4). APK 0.5.10 (vc 58) + izzy (vc 1050). Неофициальная сборка на движке Ladybird, не связана с Ladybird Browser Initiative.")
lat = json.loads((BL / "limes/latest.json").read_text(encoding="utf-8"))
'''
t = between(t, 'SHORT = ("Limes 0.5.9', 'lat = json.loads((BL / "limes/latest.json").read_text(encoding="utf-8"))', SHORT)

# ---- APK copies ----
t = t.replace('D / "Limes-059-release.apk"', 'D / "Limes-0510-release.apk"').replace('D / "Limes-059-izzy-release.apk"', 'D / "Limes-0510-izzy-release.apk"')

# ---- release pages block ----
REL = r'''# ================= release-0.5.10 pages (via the 0.5.8.1 release_page template machinery) =================
spec = importlib.util.spec_from_file_location("b0581", str(D.parent / "stage0581" / "build_limes_0581.py"))
m0581 = importlib.util.module_from_spec(spec); spec.loader.exec_module(m0581)
m0581.SITE = SITE; m0581.VER = VER; m0581.VC = VC; m0581.IVC = IVC; m0581.ISO = ISO
m0581.APK = APK; m0581.IZZY = IZZY; m0581.APK_SHA = APK_SHA; m0581.IZZY_SHA = IZZY_SHA; m0581.APK_SIZE = APK_SIZE; m0581.IZZY_SIZE = IZZY_SIZE
m0581.APK_BYTES = tc(APK_SIZE); m0581.APK_BYTES_RU = APK_SHORT; m0581.APK_MIB = APK_MIB_EN; m0581.APK_MIB_RU = APK_MIB_RU
m0581.IZZY_BYTES = tc(IZZY_SIZE); m0581.IZZY_BYTES_RU = IZZY_SHORT; m0581.IZZY_MIB = IZZY_MIB_EN; m0581.IZZY_MIB_RU = IZZY_MIB_RU
m0581.GH = GH; m0581.NOTES = NOTES; m0581.TITLE_RU = TITLE_RU; m0581.TITLE_EN = TITLE_EN; m0581.DESC_RU = DESC_RU; m0581.DESC_EN = DESC_EN
m0581.LEAD_RU = LEAD_RU_REL; m0581.LEAD_EN = LEAD_EN_REL
m0581.DATE_EN = "29 December 2026"; m0581.DATE_RU = "29 декабря 2026"
m0581.RU_N = RU_N; m0581.EN_N = EN_N
for en in (False, True):
    dst, ns = m0581.release_page(en)
    s = dst.read_text(encoding="utf-8")
    if en:
        s = s.replace("Stable release · 29 December 2026 · TenLux", "Update · 29 December 2026 · TenLux")
        s = re.sub(r"<li><strong>0\.5\.8\.1 — hotfix release \(28 Dec 2026\):</strong>.*?</li>", lambda _: f'<li><strong>{VER} — update (29 Dec 2026):</strong> {EN_N} 0.5.9 + W4 scrollbar-wait-content (default ON; the Tecno wobble is fixed), FF fling 5b-3 (default ON; off: ff-fling-off.flag), raster 1.0 in motion (raster-scale.flag=0.75 to restore), a first-launch easter egg (once per version); 0.5.9 security (#19920 Referer, #20378 HSTS trailing dot) is in the base; 120 Hz on the Moto and landscape are unchanged. Not an official Ladybird release.</li>', s, count=1, flags=re.S)
        s = sub1(s, '· <a href="/limes/release-0.5.8/en/">Limes 0.5.8 notes (archive)</a>', '· <a href="/limes/release-0.5.9/en/">Limes 0.5.9 notes (archive)</a> · <a href="/limes/release-0.5.8.1/en/">Limes 0.5.8.1 notes (archive)</a> · <a href="/limes/release-0.5.8/en/">Limes 0.5.8 notes (archive)</a>')
    else:
        s = s.replace("Стабильный релиз · 29 декабря 2026 · TenLux", "Обновление · 29 декабря 2026 · TenLux")
        s = re.sub(r"<li><strong>0\.5\.8\.1 — горячий фикс \(28\.12\.2026\):</strong>.*?</li>", lambda _: f'<li><strong>{VER} — обновление (29.12.2026):</strong> {RU_N} 0.5.9 + W4 scrollbar-wait-content (default ON; воблинг Tecno исправлен), FF-флик 5b-3 (default ON; off: ff-fling-off.flag), raster 1.0 в движении (raster-scale.flag=0.75 — вернуть 0.75), пасхалка при первом запуске (1× на версию); безопасность 0.5.9 (#19920 Referer, #20378 HSTS trailing dot) — в базе; 120 Гц на Moto и landscape не менялись. Не официальный релиз Ladybird.</li>', s, count=1, flags=re.S)
        s = sub1(s, '· <a href="/limes/release-0.5.8/">Заметки Limes 0.5.8 (архив)</a>', '· <a href="/limes/release-0.5.9/">Заметки Limes 0.5.9 (архив)</a> · <a href="/limes/release-0.5.8.1/">Заметки Limes 0.5.8.1 (архив)</a> · <a href="/limes/release-0.5.8/">Заметки Limes 0.5.8 (архив)</a>')
    assert "0.5.8.1" in s and "0.5.9" in s
    dst.write_text(s, encoding="utf-8", newline="\n")
    print("release page", "en" if en else "ru", len(s), "chars; H2:", len(re.findall(r"<h2", s)))
print("BUILD LIMES 0.5.10 SITE OK", "(TEMP)" if not M.get("final") else "")
'''
i = t.find('# ================= release-0.5.9 pages')
assert i > 0
t = t[:i] + REL
(D / "build_0510.py").write_text(t, encoding="utf-8", newline="\n")
print("build_0510.py written:", len(t), "chars")
