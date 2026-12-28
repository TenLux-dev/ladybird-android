#!/usr/bin/env python3
"""0.5.10 easter egg #1 (task-257): placeholder scene «Помогите, я запер…» on first launch after update."""
import shutil
from pathlib import Path

ROOT = Path("/root/lb-sb")
REL = Path("/mnt/e/Workspace/_work/release-032/release-058")
KOT = ROOT / "UI/Android/src/main/java/tech/tenlux/ladybird"

# 0) new file
shutil.copyfile(REL / "PlaceholderEgg.kt", KOT / "PlaceholderEgg.kt")


def patch(path, old, new, count=1):
    s = path.read_text()
    c = s.count(old)
    assert c == count, (path.name, c, old[:80])
    path.write_text(s.replace(old, new, count))


# 1) BrowserPrefs: last_seen_version_code
P = KOT / "BrowserPrefs.kt"
patch(P,
    '    const val START_PAGE_FULL = "full"\n',
    '    const val START_PAGE_FULL = "full"\n'
    '    // 0.5.10: пасхалка №1 — версия, на которой уже показали сценку в hint поиска (1 раз на версию).\n'
    '    private const val KEY_LAST_SEEN_VERSION_CODE = "last_seen_version_code"\n')

s = P.read_text()
anchor = "    fun startPageStyle(context: Context): String =\n"
assert s.count(anchor) == 1
s = s.replace(anchor,
    "    fun lastSeenVersionCode(context: Context): Long =\n"
    "        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_SEEN_VERSION_CODE, 0L)\n\n"
    "    fun setLastSeenVersionCode(context: Context, code: Long) {\n"
    "        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)\n"
    "            .edit().putLong(KEY_LAST_SEEN_VERSION_CODE, code).apply()\n"
    "    }\n\n"
    + anchor, 1)
P.write_text(s)

# 2) StartPageView: expose the search field for the egg
S = KOT / "StartPageView.kt"
patch(S,
    "    fun hideKeyboard() {\n",
    "    /** Поле поиска стартовой — для пасхалки hint (0.5.10). */\n"
    "    internal fun searchFieldForEgg(): EditText = searchField\n\n"
    "    fun hideKeyboard() {\n")

# 3) strings: egg text (default = EN, values-ru = RU)
for rel, text in [("UI/Android/src/main/res/values/strings.xml", "Help, I am trapped…"),
                  ("UI/Android/src/main/res/values-ru/strings.xml", "Помогите, я запер…")]:
    sp = ROOT / rel
    t = sp.read_text()
    assert "placeholder_egg_help" not in t
    assert t.rstrip().endswith("</resources>"), rel
    idx = t.rindex("</resources>")
    t = t[:idx] + f'    <!-- 0.5.10: пасхалка №1 — сценка в hint поиска -->\n    <string name="placeholder_egg_help">{text}</string>\n' + t[idx:]
    sp.write_text(t)

# 4) LadybirdActivity
A = KOT / "LadybirdActivity.kt"
s = A.read_text()


def rep(old, new, count=1):
    global s
    c = s.count(old)
    assert c == count, (c, old[:90])
    s = s.replace(old, new, count)


rep("private var lastBackgroundedAtMs = 0L\n",
    "private var lastBackgroundedAtMs = 0L\n"
    "// 0.5.10: пасхалка №1 — задержка сценки в hint поиска после показа стартовой (после первого кадра).\n"
    "private const val PLACEHOLDER_EGG_DELAY_MS = 700L\n")

rep("    private lateinit var startPage: StartPageView\n",
    "    private lateinit var startPage: StartPageView\n"
    "    // 0.5.10: пасхалка №1 — сценка в hint поиска на первом запуске после обновления (1 раз на версию).\n"
    "    private var placeholderEgg: PlaceholderEgg? = null\n"
    "    private var placeholderEggPending = false\n"
    "    private val placeholderEggScheduler = android.os.Handler(android.os.Looper.getMainLooper())\n"
    "    private var placeholderEggRunnable: Runnable? = null\n")

rep("        startPage = StartPageView(this)\n        startPage.onSearch = { raw -> navigateToUserInput(raw) }\n",
    "        startPage = StartPageView(this)\n        startPage.onSearch = { raw -> navigateToUserInput(raw) }\n"
    "        initPlaceholderEgg()\n")

# focus on the address bar stops the egg (existing listener)
rep("        urlEditText.setOnFocusChangeListener { field, hasFocus ->\n            if (hasFocus) {\n                showBottomBar()\n",
    "        urlEditText.setOnFocusChangeListener { field, hasFocus ->\n            if (hasFocus) {\n                cancelPlaceholderEgg()\n                showBottomBar()\n")

# schedule at the end of showStartPage
rep("        if (tab === tabs.getOrNull(activeIndex))\n            syncReaderBar()\n    }\n\n    /** Прячет стартовую страницу и возвращает web-view вкладки. */\n",
    "        if (tab === tabs.getOrNull(activeIndex))\n            syncReaderBar()\n"
    "        schedulePlaceholderEgg()\n    }\n\n    /** Прячет стартовую страницу и возвращает web-view вкладки. */\n")

# hideStartPage cancels
rep("    private fun hideStartPage(tab: TabState) {\n        revealBottomBar()\n",
    "    private fun hideStartPage(tab: TabState) {\n        cancelPlaceholderEgg()\n        revealBottomBar()\n")

# onPause cancels
rep("    override fun onPause() {\n        dismissExtensionPopup()\n",
    "    override fun onPause() {\n        cancelPlaceholderEgg()\n        dismissExtensionPopup()\n")

# onDestroy cancels
rep("    override fun onDestroy() {\n        // Пересоздание (recreate) не финиширует активити",
    "    override fun onDestroy() {\n        cancelPlaceholderEgg()\n        // Пересоздание (recreate) не финиширует активити")

# methods: insert before onPause()
METHODS = """    // ------------------------------------------------------------------
    // 0.5.10: пасхалка №1 — сценка в hint поиска на первом запуске после обновления
    // ------------------------------------------------------------------

    private fun appVersionCode(): Long = packageManager.getPackageInfo(packageName, 0).longVersionCode

    /** Создаёт контроллер сценки (hint обоих полей поиска: стартовая + адресная строка) и вешает стоп-хуки. */
    private fun initPlaceholderEgg() {
        val searchField = startPage.searchFieldForEgg()
        placeholderEgg = PlaceholderEgg(
            listOf(searchField, urlEditText),
            getString(R.string.url_edit_default),
            getString(R.string.placeholder_egg_help),
        )
        val stopOnInput = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (!s.isNullOrEmpty()) cancelPlaceholderEgg()
            }
        }
        searchField.addTextChangedListener(stopOnInput)
        urlEditText.addTextChangedListener(stopOnInput)
        searchField.setOnFocusChangeListener { _, hasFocus -> if (hasFocus) cancelPlaceholderEgg() }
    }

    /** Планирует сценку после первого кадра стартовой, если версия ещё не «видела» пасхалку. */
    private fun schedulePlaceholderEgg() {
        cancelPlaceholderEgg()
        val code = appVersionCode()
        if (BrowserPrefs.lastSeenVersionCode(this) == code) return
        val egg = placeholderEgg ?: return
        val searchField = startPage.searchFieldForEgg()
        if (!startPage.isShown || searchField.text.isNotEmpty() || urlEditText.text.isNotEmpty()) return
        if (searchField.hasFocus() || urlEditText.hasFocus()) return
        placeholderEggPending = true
        val runnable = Runnable {
            placeholderEggPending = false
            placeholderEggRunnable = null
            if (isFinishing || isDestroyed) return@Runnable
            if (startPage.visibility != View.VISIBLE) return@Runnable
            if (BrowserPrefs.lastSeenVersionCode(this) == code) return@Runnable
            if (egg.start()) {
                // Записываем версию только после фактического показа — второй запуск сценку не повторит.
                BrowserPrefs.setLastSeenVersionCode(this, code)
                android.util.Log.i("LBSwap", "PLACEHOLDER-EGG: сценка показана (versionCode=$code)")
            }
        }
        placeholderEggRunnable = runnable
        placeholderEggScheduler.postDelayed(runnable, PLACEHOLDER_EGG_DELAY_MS)
    }

    /** Немедленно отменяет сценку (фокус/ввод/onPause/hideStartPage) и возвращает обычный hint. */
    private fun cancelPlaceholderEgg() {
        placeholderEggPending = false
        placeholderEggRunnable?.let { placeholderEggScheduler.removeCallbacks(it) }
        placeholderEggRunnable = null
        placeholderEgg?.cancel()
    }

"""
rep("    override fun onPause() {\n        cancelPlaceholderEgg()\n", METHODS + "    override fun onPause() {\n        cancelPlaceholderEgg()\n")
A.write_text(s)

# 5) version bump for the test APK: vc57 -> 58, 0.5.9-w4d -> 0.5.10-egg
G = ROOT / "UI/Android/build.gradle.kts"
g = G.read_text()
assert '        versionCode = 57\n' in g and '        versionName = "0.5.9-w4d"\n' in g
g = g.replace('        versionCode = 57\n', '        versionCode = 58\n', 1).replace('        versionName = "0.5.9-w4d"\n', '        versionName = "0.5.10-egg"\n', 1)
G.write_text(g)
print("egg patch applied OK")
