#!/usr/bin/env python3
"""task-259: apply 0.6 startpage MVP-1 sources into /root/lb-sb (feat/059-startpage-mvp)."""
import shutil
from pathlib import Path

ROOT = Path("/root/lb-sb")
REL = Path("/mnt/e/Workspace/_work/release-032/release-058")
KOT = ROOT / "UI/Android/src/main/java/tech/tenlux/ladybird"
RES = ROOT / "UI/Android/src/main/res"

shutil.copyfile(REL / "060-StartLayout.kt", KOT / "StartLayout.kt")
shutil.copyfile(REL / "060-FaviconCache.kt", KOT / "FaviconCache.kt")
shutil.copyfile(REL / "060-StartPageView.kt", KOT / "StartPageView.kt")
shutil.copyfile(REL / "060-start_page.xml", RES / "layout/start_page.xml")
shutil.copyfile(REL / "060-start_search_field.xml", RES / "layout/start_search_field.xml")

G = ROOT / "UI/Android/build.gradle.kts"
g = G.read_text()
if "androidx.viewpager2:viewpager2" not in g:
    anchor = '    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")\n'
    assert g.count(anchor) == 1
    g = g.replace(anchor, anchor
                  + '    // 0.6: стартовая Limes — 3 экрана (ViewPager2) и редактируемая сетка (RecyclerView).\n'
                  + '    implementation("androidx.viewpager2:viewpager2:1.1.0")\n'
                  + '    implementation("androidx.recyclerview:recyclerview:1.3.2")\n', 1)
    G.write_text(g)
    print("deps added")

A = KOT / "LadybirdActivity.kt"
s = A.read_text()


def rep(old, new):
    global s
    assert s.count(old) == 1, (s.count(old), old[:90])
    s = s.replace(old, new, 1)


# showStartPage: private filter before refresh
rep("        startPage.visibility = View.VISIBLE\n        startPage.refresh(visitStore)\n",
    "        startPage.visibility = View.VISIBLE\n        startPage.setPrivate(tab.isPrivate)\n        startPage.refresh(visitStore)\n")

# hideStartPage: leave edit-mode / undo / flush note
rep("    private fun hideStartPage(tab: TabState) {\n        cancelPlaceholderEgg()\n        revealBottomBar()\n",
    "    private fun hideStartPage(tab: TabState) {\n        cancelPlaceholderEgg()\n        startPage.cancelEditMode()\n        revealBottomBar()\n")

# onPause: flush note save
rep("    override fun onPause() {\n        cancelPlaceholderEgg()\n        dismissExtensionPopup()\n",
    "    override fun onPause() {\n        cancelPlaceholderEgg()\n        if (::startPage.isInitialized) startPage.onPause()\n        dismissExtensionPopup()\n")

# handleBack: step 0 — leave start-page edit mode first
rep("        val tab = tabs.getOrNull(activeIndex)\n        android.util.Log.i(\n            \"LadybirdNav\",\n            \"back: canGoBack=${view.canGoBack()} стартовая=${tab?.atStartPage} вкладок=${tabs.size}\"\n        )\n",
    "        // 0.6: стартовая в режиме редактирования — Back сначала выходит из edit-mode (шаг 0).\n"
    "        if (::startPage.isInitialized && startPage.visibility == View.VISIBLE && startPage.exitEditModeIfNeeded()) return\n"
    "        val tab = tabs.getOrNull(activeIndex)\n        android.util.Log.i(\n            \"LadybirdNav\",\n            \"back: canGoBack=${view.canGoBack()} стартовая=${tab?.atStartPage} вкладок=${tabs.size}\"\n        )\n")
A.write_text(s)
print("activity patched")
