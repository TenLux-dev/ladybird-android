#!/usr/bin/env python3
"""0.6 startpage patch 2: keep page on rebuild (notifyItemRangeChanged), dots above bottom bar, search card 64dp, reset-to-center."""
from pathlib import Path

SP = Path("/root/lb-sb/UI/Android/src/main/java/tech/tenlux/ladybird/StartPageView.kt")
A = Path("/root/lb-sb/UI/Android/src/main/java/tech/tenlux/ladybird/LadybirdActivity.kt")
SP_REL = Path("/mnt/e/Workspace/_work/release-032/release-058/060-StartPageView.kt")

s = SP.read_text()


def rep(old, new):
    global s
    assert s.count(old) == 1, (s.count(old), old[:80])
    s = s.replace(old, new, 1)


rep("    private var currentPage = 1\n",
    "    private var currentPage = 1\n    private var bottomInset = 0\n    private val pageRecyclers = ArrayList<RecyclerView>()\n")

rep("            if (::pageAdapter.isInitialized) pageAdapter.notifyDataSetChanged()\n        }\n    }\n\n    /** Поле поиска для пасхалки",
    "            if (::pageAdapter.isInitialized) pageAdapter.notifyItemRangeChanged(0, StartLayout.PAGE_COUNT)\n        }\n    }\n\n    /** Поле поиска для пасхалки")

rep("""    private fun rebuildAll() {
        if (::pageAdapter.isInitialized) pageAdapter.notifyDataSetChanged()
        updateDots()
    }
""",
    """    private fun rebuildAll() {
        // notifyItemRangeChanged (не notifyDataSetChanged): ViewPager2 сохраняет текущую страницу.
        if (::pageAdapter.isInitialized) pageAdapter.notifyItemRangeChanged(0, StartLayout.PAGE_COUNT)
        updateDots()
    }

    /** Сбросить pager на центр (при каждом показе стартовой — «центр всегда первый»). */
    fun resetToCenter() {
        if (!::pager.isInitialized) return
        if (pager.currentItem != 1) pager.setCurrentItem(1, false)
        currentPage = 1
        updateDots()
    }

    /** Высота нижней панели браузера (px): точки страниц сидят над ней (bottom 14dp уже от неё). */
    fun setBottomInset(px: Int) {
        if (bottomInset == px) return
        bottomInset = px
        if (::dots.isInitialized) {
            val lp = dots.layoutParams
            if (lp is ViewGroup.MarginLayoutParams) {
                lp.bottomMargin = px + dp(14)
                dots.layoutParams = lp
            }
        }
        for (recycler in pageRecyclers) recycler.setPadding(dp(10), dp(2), dp(10), px + dp(58))
    }
""")

rep("""        fun bind(page: Int) {
            if (itemsAdapter == null) {
""",
    """        init {
            pageRecyclers.add(recycler)
        }

        fun bind(page: Int) {
            recycler.setPadding(dp(10), dp(2), dp(10), bottomInset + dp(58))
            if (itemsAdapter == null) {
""")

rep("""            private fun setCardLayout(span: String) {
                val lp = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cardHeight(span))
""",
    """            private fun setCardLayout(span: String, itemType: String = "") {
                val lp = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cardHeight(span, itemType))
""")

rep("            private fun bindWidget(item: StartItem) {\n                setCardLayout(item.span)\n",
    "            private fun bindWidget(item: StartItem) {\n                setCardLayout(item.span, item.type)\n")

rep("""    private fun cardHeight(span: String): Int {
        val base = if (StartWidgets.isTall(span)) 216 else 104
        return dp((base * fontScaleK()).roundToInt())
    }
""",
    """    private fun cardHeight(span: String, itemType: String = ""): Int {
        // Поиск — компактная строка 64dp (в edit-mode карточка повыше: название + кнопки).
        val base = when {
            itemType == StartWidgets.SEARCH && !editMode -> 64
            StartWidgets.isTall(span) -> 216
            else -> 104
        }
        return dp((base * fontScaleK()).roundToInt())
    }
""")

SP.write_text(s)
SP_REL.write_text(s)

a = A.read_text()
old = "        startPage.setPrivate(tab.isPrivate)\n        startPage.refresh(visitStore)\n"
new = """        startPage.setPrivate(tab.isPrivate)
        startPage.refresh(visitStore)
        startPage.resetToCenter()
        val barInset = binding.bottomBar.height
        if (barInset > 0) {
            startPage.setBottomInset(barInset)
        } else {
            binding.bottomBar.post { if (::startPage.isInitialized) startPage.setBottomInset(binding.bottomBar.height) }
        }
"""
assert a.count(old) == 1
a = a.replace(old, new, 1)
A.write_text(a)
print("patch2 applied")
