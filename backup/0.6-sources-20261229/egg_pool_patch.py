#!/usr/bin/env python3
"""0.5.10 egg pool: v1 phrases as string-array (RU/EN); chosen by versionCode (vc58 -> first phrase)."""
from pathlib import Path

R = Path("/root/lb-sb/UI/Android/src/main/res")
ru = ["Помогите, я запер…", "Без паники", "Этот текст набран не руками", "Сейчас?", "За дверью ничего нет", "Проверка связи"]
en = ["Help, I am trapped…", "Don\\'t panic", "This text wasn\\'t typed by hands", "Now?", "Nothing behind the door", "Checking the line"]


def arr(items):
    s = "    <!-- 0.5.10: пул пасхалок №1 (v1) — выбор по versionCode; vc58 (0.5.10) → первая фраза -->\n"
    s += '    <string-array name="placeholder_egg_pool">\n'
    for it in items:
        s += "        <item>" + it + "</item>\n"
    s += "    </string-array>\n"
    return s


for rel, items, old in [
    ("values/strings.xml", en, '    <!-- 0.5.10: пасхалка №1 — сценка в hint поиска -->\n    <string name="placeholder_egg_help">Help, I am trapped…</string>\n'),
    ("values-ru/strings.xml", ru, '    <!-- 0.5.10: пасхалка №1 — сценка в hint поиска -->\n    <string name="placeholder_egg_help">Помогите, я запер…</string>\n'),
]:
    p = R / rel
    t = p.read_text()
    assert t.count(old) == 1, (rel, t.count(old))
    p.write_text(t.replace(old, arr(items), 1))

A = Path("/root/lb-sb/UI/Android/src/main/java/tech/tenlux/ladybird/LadybirdActivity.kt")
s = A.read_text()
old = """        placeholderEgg = PlaceholderEgg(
            listOf(searchField, urlEditText),
            getString(R.string.url_edit_default),
            getString(R.string.placeholder_egg_help),
        )
"""
new = """        // Пул пасхалок: 0.5.10 (versionCode 58) → первая фраза «Помогите, я запер…»; следующие версии — по кругу v1.
        val pool = resources.getStringArray(R.array.placeholder_egg_pool)
        val eggText = pool[Math.floorMod(appVersionCode() - 58L, pool.size.toLong()).toInt()]
        placeholderEgg = PlaceholderEgg(
            listOf(searchField, urlEditText),
            getString(R.string.url_edit_default),
            eggText,
        )
"""
assert s.count(old) == 1, s.count(old)
A.write_text(s.replace(old, new, 1))
print("egg pool wired")
