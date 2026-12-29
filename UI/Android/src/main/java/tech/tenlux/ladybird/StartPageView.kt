/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityViewCommand
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.snackbar.Snackbar
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 0.6: стартовая Limes — ViewPager2 на 3 экрана (центр всегда первый), сетка 2 колонки
 * (1×1 / 2×1 / 2×2), модули search / top_sites / clock / note, edit-mode (drag за ручку,
 * ↑/↓ в меню и TalkBack-действиях, ×, «+» каталог, «Сбросить», undo 1 уровня), layout в
 * `filesDir/start_layout.json`.
 *
 * Публичный контракт для LadybirdActivity сохранён: onSearch, refresh(visitStore),
 * searchFieldForEgg() (тот же EditText с id start_search), hideKeyboard(), clearSearchFocus().
 */
class StartPageView(context: Context) : LinearLayout(context) {
    var onSearch: ((String) -> Unit)? = null

    private val palette = Palette()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val resource = context.resources

    private lateinit var pager: ViewPager2
    private lateinit var dots: LinearLayout
    private lateinit var editButton: TextView
    private lateinit var resetButton: TextView
    private lateinit var searchField: EditText
    private lateinit var pageAdapter: PageAdapter

    private var current: StartLayout = StartLayout.default()
    private var editMode = false
    private var privateMode = false
    private var currentPage = 1
    private var bottomInset = 0
    private val pageRecyclers = ArrayList<RecyclerView>()

    private var frequent: List<VisitStore.Visit> = emptyList()
    private var frequentSig = ""

    private data class UndoRecord(val page: Int, val item: StartItem, val index: Int)
    private var undoRecord: UndoRecord? = null
    private var snackbar: Snackbar? = null

    private var saveRunnable: Runnable? = null

    private sealed interface Row {
        data class Widget(val item: StartItem) : Row
        data object AddTile : Row
        data class Empty(val message: String) : Row
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(palette.background)
        applyBackdrop()
        LayoutInflater.from(this.context).inflate(R.layout.start_page, this, true)
        pager = findViewById(R.id.start_pager)
        dots = findViewById(R.id.start_dots)
        editButton = findViewById(R.id.start_edit_button)
        resetButton = findViewById(R.id.start_reset_button)

        current = StartLayoutStore.load(this.context)
        buildSearchField()
        buildDots()
        pageAdapter = PageAdapter()
        pager.adapter = pageAdapter
        pager.offscreenPageLimit = 1
        pager.isUserInputEnabled = true
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                currentPage = position
                updateDots()
                if (::dots.isInitialized) {
                    dots.announceForAccessibility(context.getString(R.string.start_page_announce, position + 1, StartLayout.PAGE_COUNT))
                }
            }
        })
        pager.setCurrentItem(1, false)
        editButton.setOnClickListener { setEditMode(!editMode) }
        resetButton.setOnClickListener { confirmReset() }
        updateEditBar()
        updateDots()
    }

    // ------------------------------------------------------------------
    // Публичный контракт (Activity)
    // ------------------------------------------------------------------

    /** Перечитывает данные для top_sites; перерисовывает только если данные изменились (без removeAllViews). */
    fun refresh(store: VisitStore) {
        val freq = store.frequent(TILE_COUNT)
        frequent = freq
        val sig = freq.joinToString("|") { it.url + "@" + (it.faviconPath ?: "") }
        if (sig != frequentSig) {
            frequentSig = sig
            if (::pageAdapter.isInitialized) pageAdapter.notifyItemRangeChanged(0, StartLayout.PAGE_COUNT)
        }
    }

    /** Поле поиска для пасхалки placeholder (тот же EditText с id start_search). */
    fun searchFieldForEgg(): EditText = searchField

    fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(searchField.windowToken, 0)
    }

    fun clearSearchFocus() {
        searchField.clearFocus()
    }

    /** Приватный режим: личные виджеты (заметка, топ-сайты) скрыты; в каталоге их нет. */
    fun setPrivate(value: Boolean) {
        if (privateMode == value) return
        privateMode = value
        if (editMode) setEditMode(false)
        rebuildAll()
    }

    /** Шаг 0 для Back: если открыт edit-mode — выходим из него. true — Back обработан. */
    fun exitEditModeIfNeeded(): Boolean {
        if (!editMode) return false
        setEditMode(false)
        return true
    }

    /** Уход со стартовой: выйти из edit, спрятать undo-бар, дописать заметку. */
    fun cancelEditMode() {
        if (editMode) setEditMode(false)
        snackbar?.dismiss()
        snackbar = null
        flushSave()
    }

    /** onPause активити: дописать отложенное сохранение заметки. */
    fun onPause() {
        flushSave()
        mainHandler.removeCallbacks(radioTicker)
    }

    // ------------------------------------------------------------------
    // 0.6 «Эфир» как модуль стартовой: живые привязки + тикер (только пока стартовая видима)
    // ------------------------------------------------------------------

    private class RadioBinding(val root: View, val update: () -> Unit)
    private val radioBindings = ArrayList<RadioBinding>()
    private val radioTicker = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            if (visibility == View.VISIBLE && windowVisibility == View.VISIBLE) updateRadioBindings()
            mainHandler.postDelayed(this, 800L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        mainHandler.removeCallbacks(radioTicker)
        mainHandler.postDelayed(radioTicker, 350L)
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(radioTicker)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE && isAttachedToWindow) {
            mainHandler.removeCallbacks(radioTicker)
            mainHandler.postDelayed(radioTicker, 120L)
        }
    }

    private fun registerRadio(root: View, update: () -> Unit) {
        radioBindings.add(RadioBinding(root, update))
        try {
            update()
        } catch (_: Throwable) {
        }
    }

    private fun unregisterRadio(root: View) {
        radioBindings.removeAll { it.root === root }
    }

    private fun updateRadioBindings() {
        if (radioBindings.isEmpty()) return
        for (b in ArrayList(radioBindings)) {
            if (b.root.isAttachedToWindow) {
                try {
                    b.update()
                } catch (_: Throwable) {
                }
            }
        }
    }

    /**
     * Управление «Эфиром» из карточки стартовой — тот же маршрут, что у домашнего виджета:
     *  - радио живо (страница тикает — вкладка/PiP/фон): in-app broadcast -> приёмник LadybirdActivity ->
     *    evaluateJavascript -> window.__radioPip(action); Activity/задача не поднимаются, стартовая остаётся;
     *  - иначе холодный старт: RadioActivity с widget_action (автоплей последней станции).
     */
    private fun radioControl(action: String) {
        try {
            if (RadioWidgetState.isLive(context)) {
                context.sendBroadcast(
                    Intent(RadioWidgetProvider.ACTION_ROUTE).setPackage(context.packageName)
                        .putExtra(RadioWidgetProvider.EXTRA_ROUTE_ACTION, action)
                )
            } else {
                context.startActivity(
                    Intent(context, RadioActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra(RadioWidgetProvider.EXTRA_WIDGET_ACTION, action)
                    }
                )
            }
            mainHandler.postDelayed({ updateRadioBindings() }, 300L)
            mainHandler.postDelayed({ updateRadioBindings() }, 1000L)
        } catch (t: Throwable) {
            android.util.Log.w("StartRadio", "control $action: ${t.message}")
        }
    }

    /** Тап по карточке/заголовку — открыть «Эфир» в текущем окне браузера: переключиться на вкладку радио
     *  (если она уже есть) или открыть её; если контекст не LadybirdActivity — через RadioActivity. */
    private fun radioOpen() {
        try {
            val ctx = context
            if (ctx is LadybirdActivity) {
                ctx.openRadioFromStartPage()
            } else {
                ctx.startActivity(Intent(ctx, RadioActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            }
        } catch (t: Throwable) {
            android.util.Log.w("StartRadio", "open: ${t.message}")
        }
    }

    // ------------------------------------------------------------------
    // Каркас: фон, поиск, точки, верхняя панель
    // ------------------------------------------------------------------

    private fun applyBackdrop() {
        val mode = ThemeHelper.mode(context)
        background = when (mode) {
            ThemeHelper.MODE_SAILOR_DARK -> SailorDotsDrawable(palette.background, 0x1AFFFFFF, resource.displayMetrics.density)
            ThemeHelper.MODE_SAILOR_PAPER -> SailorPaperDrawable(palette.background, 0x0A785A42, resource.displayMetrics.density)
            ThemeHelper.MODE_VELVET, ThemeHelper.MODE_NEU_PAPER -> NeumorphSkin.backdrop(ThemeHelper.palette(context))
            else -> null
        }
        if (background == null) setBackgroundColor(palette.background)
    }

    private fun buildSearchField() {
        searchField = LayoutInflater.from(context).inflate(R.layout.start_search_field, null) as EditText
        if (palette.isNeumorph) {
            searchField.background = NeumorphSkin.inset(resource.displayMetrics.density, ThemeHelper.palette(context), 16f)
            // иконка лупы — в цвет muted темы (в тёмном Бархате/светлой Бумаге)
            searchField.compoundDrawablesRelative.forEach { it?.mutate()?.setTint(palette.dim) }
        }
        searchField.setOnEditorActionListener { textView, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH) {
                submitSearch(textView.text.toString())
                true
            } else {
                false
            }
        }
        searchField.setOnKeyListener { view, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                submitSearch((view as EditText).text.toString())
                true
            } else {
                false
            }
        }
    }

    private fun submitSearch(raw: String) {
        if (raw.isBlank()) return
        searchField.setText("")
        searchField.clearFocus()
        hideKeyboard()
        onSearch?.invoke(raw)
    }

    private fun buildDots() {
        dots.removeAllViews()
        for (i in 0 until StartLayout.PAGE_COUNT) {
            val touch = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                isClickable = true
                isFocusable = true
                contentDescription = context.getString(R.string.start_page_dot_desc, i + 1, StartLayout.PAGE_COUNT)
                setBackgroundResource(themeAttr(android.R.attr.selectableItemBackgroundBorderless))
                setOnClickListener { pager.setCurrentItem(i, android.animation.ValueAnimator.areAnimatorsEnabled()) }
            }
            val dot = View(context).apply {
                layoutParams = FrameLayout.LayoutParams(dp(8), dp(8), Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.dim)
                }
            }
            touch.addView(dot)
            dots.addView(touch)
        }
    }

    private fun updateDots() {
        if (!::dots.isInitialized) return
        for (i in 0 until dots.childCount) {
            val touch = dots.getChildAt(i) as? FrameLayout ?: continue
            val dot = touch.getChildAt(0) as? View ?: continue
            val active = i == currentPage
            touch.isSelected = active
            (dot.background as? GradientDrawable)?.setColor(if (active) palette.accentDim else palette.dim)
            dot.alpha = if (active) 1f else 0.55f
        }
    }

    private fun updateEditBar() {
        editButton.text = context.getString(if (editMode) R.string.start_done else R.string.start_edit)
        editButton.setTextColor(if (editMode) palette.accentDim else palette.text)
        resetButton.visibility = if (editMode) View.VISIBLE else View.GONE
        resetButton.setTextColor(palette.dim)
    }

    // ------------------------------------------------------------------
    // Edit-mode / действия
    // ------------------------------------------------------------------

    private fun setEditMode(on: Boolean) {
        if (editMode == on) return
        editMode = on
        if (on) {
            clearSearchFocus()
            hideKeyboard()
            snackbar?.dismiss()
        } else {
            flushSave()
        }
        updateEditBar()
        rebuildAll()
    }

    private fun rebuildAll() {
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

    private fun saveLayout() {
        val ok = StartLayoutStore.save(context, current)
        android.util.Log.i(
            "LBSwap",
            "start_layout: saved=$ok " + current.pages.joinToString(" | ") { page ->
                page.id.toString() + ":[" + page.items.joinToString(",") { it.id + "/" + it.type + "/" + it.span } + "]"
            },
        )
    }

    private fun scheduleSave() {
        saveRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            saveRunnable = null
            saveLayout()
        }
        saveRunnable = runnable
        mainHandler.postDelayed(runnable, 350L)
    }

    private fun flushSave() {
        val pending = saveRunnable
        if (pending != null) {
            mainHandler.removeCallbacks(pending)
            saveRunnable = null
            saveLayout()
        }
    }

    private fun commit(pages: List<StartPage>) {
        current = StartLayout.normalize(pages)
        saveLayout()
    }

    private fun itemsOf(page: Int): List<StartItem> = current.pages.getOrNull(page)?.items.orEmpty()

    private fun replacePageItems(page: Int, items: List<StartItem>) {
        val pages = current.pages.mapIndexed { index, p ->
            if (index == page) StartPage(page, items.mapIndexed { i, item -> item.copy(order = i) }) else p
        }
        current = StartLayout.normalize(pages)
    }

    private fun uniqueId(type: String): String {
        val used = current.pages.flatMap { it.items }.map { it.id }.toHashSet()
        if (type !in used) return type
        var n = 2
        while ("$type-$n" in used) n++
        return "$type-$n"
    }

    private fun addWidget(page: Int, type: String, span: String) {
        val total = current.pages.sumOf { it.items.size }
        if (total >= StartLayout.MAX_ITEMS) {
            toast(R.string.start_limit_total)
            return
        }
        if (itemsOf(page).size >= StartLayout.MAX_PER_PAGE) {
            toast(R.string.start_limit_page)
            return
        }
        val item = StartItem(uniqueId(type), type, span, itemsOf(page).size, JSONObject())
        replacePageItems(page, itemsOf(page) + item)
        saveLayout()
        rebuildAll()
    }

    private fun deleteItem(page: Int, itemId: String) {
        val list = itemsOf(page)
        val index = list.indexOfFirst { it.id == itemId }
        if (index < 0) return
        val item = list[index]
        if (item.type == StartWidgets.SEARCH) {
            toast(R.string.start_search_locked)
            return
        }
        replacePageItems(page, list.filterIndexed { i, _ -> i != index })
        undoRecord = UndoRecord(page, item, index)
        saveLayout()
        rebuildAll()
        showUndo()
    }

    private fun undoDelete() {
        val record = undoRecord ?: return
        undoRecord = null
        val list = itemsOf(record.page)
        if (list.any { it.id == record.item.id }) return
        if (list.size >= StartLayout.MAX_PER_PAGE || current.pages.sumOf { it.items.size } >= StartLayout.MAX_ITEMS) {
            toast(R.string.start_limit_total)
            return
        }
        val mutable = list.toMutableList()
        mutable.add(record.index.coerceIn(0, mutable.size), record.item)
        replacePageItems(record.page, mutable)
        saveLayout()
        rebuildAll()
    }

    private fun showUndo() {
        snackbar?.dismiss()
        val bar = Snackbar.make(this, context.getString(R.string.start_undo_removed), Snackbar.LENGTH_LONG)
            .setAction(R.string.start_undo) { undoDelete() }
        bar.setDuration(5000)
        bar.show()
        snackbar = bar
    }

    private fun moveItem(page: Int, itemId: String, delta: Int) {
        val list = itemsOf(page)
        val index = list.indexOfFirst { it.id == itemId }
        if (index < 0) return
        val target = index + delta
        if (target < 0 || target >= list.size) return
        val mutable = list.toMutableList()
        val item = mutable.removeAt(index)
        mutable.add(target, item)
        replacePageItems(page, mutable)
        saveLayout()
        rebuildAll()
    }

    private fun moveItemToPage(itemId: String, fromPage: Int, toPage: Int) {
        if (fromPage == toPage) return
        val from = itemsOf(fromPage)
        val index = from.indexOfFirst { it.id == itemId }
        if (index < 0) return
        val targetList = itemsOf(toPage)
        if (targetList.size >= StartLayout.MAX_PER_PAGE) {
            toast(R.string.start_limit_page)
            return
        }
        val item = from[index]
        replacePageItems(fromPage, from.filterIndexed { i, _ -> i != index })
        replacePageItems(toPage, itemsOf(toPage) + item.copy(order = itemsOf(toPage).size))
        saveLayout()
        rebuildAll()
        pager.setCurrentItem(toPage, android.animation.ValueAnimator.areAnimatorsEnabled())
    }

    private fun confirmReset() {
        AlertDialog.Builder(context)
            .setTitle(R.string.start_reset_title)
            .setMessage(R.string.start_reset_message)
            .setPositiveButton(R.string.start_reset) { dialog, _ ->
                dialog.dismiss()
                current = StartLayout.default()
                undoRecord = null
                saveLayout()
                rebuildAll()
                toast(R.string.start_reset_done)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showCatalog(page: Int) {
        val options = ArrayList<Triple<String, String, String>>()
        for (type in listOf(StartWidgets.RADIO, StartWidgets.CLOCK, StartWidgets.NOTE, StartWidgets.TOP_SITES)) {
            if (privateMode && type in StartWidgets.PERSONAL) continue
            for (span in StartWidgets.allowedSpans(type)) {
                if (privateMode && type in StartWidgets.PERSONAL) continue
                options.add(Triple(type, span, context.getString(R.string.start_catalog_item, context.getString(StartWidgets.titleRes(type)), span)))
            }
        }
        if (options.isEmpty()) return
        AlertDialog.Builder(context)
            .setTitle(R.string.start_add_widget)
            .setItems(options.map { it.third }.toTypedArray()) { dialog, which ->
                dialog.dismiss()
                val option = options[which]
                addWidget(page, option.first, option.second)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showItemMenu(anchor: View, page: Int, item: StartItem) {
        val list = itemsOf(page)
        val index = list.indexOfFirst { it.id == item.id }
        val popup = PopupMenu(context, anchor)
        val up = popup.menu.add(0, 1, 0, R.string.start_move_up)
        up.isEnabled = index > 0
        val down = popup.menu.add(0, 2, 1, R.string.start_move_down)
        down.isEnabled = index in 0 until list.size - 1
        if (StartLayout.PAGE_COUNT > 1) popup.menu.add(0, 3, 2, R.string.start_move_to_page)
        if (item.type != StartWidgets.SEARCH) popup.menu.add(0, 4, 3, R.string.start_remove_item)
        popup.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                1 -> moveItem(page, item.id, -1)
                2 -> moveItem(page, item.id, +1)
                3 -> chooseMoveToPage(page, item)
                4 -> deleteItem(page, item.id)
            }
            true
        }
        popup.show()
    }

    private fun chooseMoveToPage(page: Int, item: StartItem) {
        val targets = (0 until StartLayout.PAGE_COUNT).filter { it != page }
        if (targets.isEmpty()) return
        val labels = targets.map { context.getString(R.string.start_move_page_item, context.getString(StartWidgets.titleRes(item.type)), it + 1) }
        AlertDialog.Builder(context)
            .setTitle(R.string.start_move_to_page_title)
            .setItems(labels.toTypedArray()) { dialog, which ->
                dialog.dismiss()
                moveItemToPage(item.id, page, targets[which])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun updateNoteText(page: Int, itemId: String, text: String) {
        val pages = current.pages.map { p ->
            if (p.id != page) p else StartPage(p.id, p.items.map { item ->
                if (item.id == itemId) {
                    val params = JSONObject(item.params.toString())
                    params.put("text", text)
                    item.copy(params = params)
                } else {
                    item
                }
            })
        }
        current = current.copy(pages = pages)
        scheduleSave()
    }

    private fun toast(resId: Int) {
        Toast.makeText(context, resId, Toast.LENGTH_SHORT).show()
    }

    private fun rowsFor(page: Int): List<Row> {
        val all = itemsOf(page).filter { !(privateMode && it.type in StartWidgets.PERSONAL) }
        val rows = ArrayList<Row>()
        if (all.isEmpty() && !editMode) {
            rows.add(Row.Empty(context.getString(if (privateMode) R.string.start_private_empty else R.string.start_page_empty)))
            return rows
        }
        for (item in all) rows.add(Row.Widget(item))
        if (editMode) rows.add(Row.AddTile)
        return rows
    }

    private fun rowsSignature(page: Int): String {
        val all = itemsOf(page).filter { !(privateMode && it.type in StartWidgets.PERSONAL) }
        val sb = StringBuilder()
        sb.append(if (editMode) 'E' else 'N').append(if (privateMode) 'P' else 'p').append('|').append(frequentSig).append('|')
        for (item in all) sb.append(item.id).append(':').append(item.type).append(':').append(item.span).append(',')
        return sb.toString()
    }

    // ------------------------------------------------------------------
    // Страницы: ViewPager2 → RecyclerView-сетка
    // ------------------------------------------------------------------

    private inner class PageAdapter : RecyclerView.Adapter<PageVH>() {
        override fun getItemCount(): Int = StartLayout.PAGE_COUNT

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageVH {
            val recycler = RecyclerView(parent.context).apply {
                // ViewPager2 требует, чтобы страница занимала весь pager (MATCH_PARENT/MATCH_PARENT).
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                layoutManager = GridLayoutManager(parent.context, 2)
                itemAnimator = null
                overScrollMode = View.OVER_SCROLL_NEVER
                clipToPadding = false
                setPadding(dp(10), dp(2), dp(10), dp(58))
                if (palette.isNeumorph) setBackgroundColor(Color.TRANSPARENT) else setBackgroundColor(palette.background)
                isVerticalScrollBarEnabled = false
            }
            return PageVH(recycler)
        }

        override fun onBindViewHolder(holder: PageVH, position: Int) {
            holder.bind(position)
        }

        override fun onViewRecycled(holder: PageVH) {
            holder.stopClocks()
        }
    }

    private inner class PageVH(val recycler: RecyclerView) : RecyclerView.ViewHolder(recycler) {
        private var itemsAdapter: PageItemsAdapter? = null
        private var boundPage = -1
        private var helper: ItemTouchHelper? = null

        init {
            pageRecyclers.add(recycler)
        }

        fun bind(page: Int) {
            recycler.setPadding(dp(10), dp(2), dp(10), bottomInset + dp(58))
            // Один PageVH может быть переиспользован ViewPager2 под другую страницу: адаптер сетки
            // привязан к номеру страницы, поэтому при смене страницы создаём его заново.
            if (itemsAdapter == null || boundPage != page) {
                boundPage = page
                val adapter = PageItemsAdapter(page)
                itemsAdapter = adapter
                val grid = recycler.layoutManager as GridLayoutManager
                grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int = adapter.spanAt(position)
                }
                recycler.adapter = adapter
                helper?.attachToRecyclerView(null)
                helper = ItemTouchHelper(DragCallback(adapter)).also { it.attachToRecyclerView(recycler) }
                adapter.helper = helper
            }
            itemsAdapter?.sync()
        }

        fun stopClocks() {
            // Часы останавливаются сами: их runnable проверяет isAttachedToWindow и не перепланируется.
        }
    }

    private inner class PageItemsAdapter(private val page: Int) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows: List<Row> = emptyList()
        private var lastSig: String? = null
        private var attachedRecycler: RecyclerView? = null
        var helper: ItemTouchHelper? = null

        override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
            attachedRecycler = recyclerView
        }

        override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
            attachedRecycler = null
        }

        fun sync() {
            val sig = rowsSignature(page)
            if (sig == lastSig) return
            lastSig = sig
            rows = rowsFor(page)
            notifyDataSetChanged()
            (attachedRecycler?.layoutManager as? GridLayoutManager)?.spanSizeLookup?.invalidateSpanIndexCache()
        }

        fun spanAt(position: Int): Int {
            return when (rows.getOrNull(position)) {
                is Row.Widget -> if (StartWidgets.spansTwoColumns((rows[position] as Row.Widget).item.span)) 2 else 1
                Row.AddTile -> 1
                else -> 2
            }
        }

        override fun getItemCount(): Int = rows.size

        override fun getItemViewType(position: Int): Int = when (rows[position]) {
            is Row.Widget -> 0
            Row.AddTile -> 1
            is Row.Empty -> 2
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return ItemVH(FrameLayout(parent.context))
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            (holder as ItemVH).bind(rows[position])
        }

        override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
            (holder as? ItemVH)?.stopClock()
        }

        fun isWidgetAt(position: Int): Boolean = position in rows.indices && rows[position] is Row.Widget

        /** Перестановка при drag (только виджеты; «+» не перемещается). */
        fun moveWidget(from: Int, to: Int) {
            if (!isWidgetAt(from) || !isWidgetAt(to) || from == to) return
            val mutableRows = rows.toMutableList()
            val movedRow = mutableRows.removeAt(from)
            mutableRows.add(to, movedRow)
            rows = mutableRows
            notifyItemMoved(from, to)
            val list = itemsOf(page).toMutableList()
            if (from in list.indices && to in list.indices) {
                val item = list.removeAt(from)
                list.add(to, item)
                val pages = current.pages.mapIndexed { index, p ->
                    if (index == page) StartPage(page, list.mapIndexed { i, it -> it.copy(order = i) }) else p
                }
                current = StartLayout.normalize(pages)
                lastSig = rowsSignature(page)
            }
        }

        fun onDrop() {
            saveLayout()
        }

        inner class ItemVH(val root: FrameLayout) : RecyclerView.ViewHolder(root) {
            private var clockStop: (() -> Unit)? = null

            fun stopClock() {
                clockStop?.invoke()
                clockStop = null
            }

            fun bind(row: Row) {
                stopClock()
                unregisterRadio(root)
                root.removeAllViews()
                root.setPadding(0, 0, 0, 0)
                root.background = null
                root.setOnClickListener(null)
                root.setOnLongClickListener(null)
                root.contentDescription = null
                root.isClickable = false
                root.isFocusable = false
                when (row) {
                    is Row.Widget -> bindWidget(row.item)
                    Row.AddTile -> bindAddTile()
                    is Row.Empty -> bindEmpty(row.message)
                }
            }

            private fun setCardLayout(span: String, itemType: String = "") {
                val lp = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cardHeight(span, itemType))
                lp.marginStart = dp(6)
                lp.marginEnd = dp(6)
                lp.topMargin = dp(6)
                lp.bottomMargin = dp(6)
                root.layoutParams = lp
            }

            private fun bindWidget(item: StartItem) {
                setCardLayout(item.span, item.type)
                val editing = editMode
                if (editing) {
                    buildEditCard(item)
                    return
                }
                root.background = cardBackground(palette.sheet, 18)
                when (item.type) {
                    StartWidgets.SEARCH -> bindSearch()
                    StartWidgets.TOP_SITES -> bindTopSites(item)
                    StartWidgets.CLOCK -> bindClock(item)
                    StartWidgets.NOTE -> bindNote(item)
                    StartWidgets.RADIO -> bindRadio(item)
                }
            }

            private fun bindSearch() {
                (searchField.parent as? ViewGroup)?.removeView(searchField)
                root.addView(searchField, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                root.contentDescription = context.getString(R.string.start_widget_search)
            }

            private fun bindAddTile() {
                setCardLayout(StartWidgets.SPAN_1X1)
                root.background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1), palette.line, dp(6).toFloat(), dp(5).toFloat())
                }
                val box = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                val plus = TextView(context).apply {
                    text = "＋"
                    setTextColor(palette.accentDim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                    gravity = Gravity.CENTER
                }
                val caption = TextView(context).apply {
                    text = context.getString(R.string.start_add_widget)
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    gravity = Gravity.CENTER
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                }
                box.addView(plus)
                box.addView(caption)
                root.addView(box)
                root.isClickable = true
                root.isFocusable = true
                root.contentDescription = context.getString(R.string.start_add_widget)
                root.setOnClickListener { showCatalog(page) }
            }

            private fun bindEmpty(message: String) {
                val lp = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp((150 * fontScaleK()).roundToInt()))
                lp.marginStart = dp(6)
                lp.marginEnd = dp(6)
                lp.topMargin = dp(6)
                lp.bottomMargin = dp(6)
                root.layoutParams = lp
                val label = TextView(context).apply {
                    text = message
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    gravity = Gravity.CENTER
                    maxLines = 3
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                root.addView(label)
                root.isClickable = true
                root.isFocusable = true
                root.contentDescription = message
                root.setOnClickListener {
                    if (!editMode) setEditMode(true)
                    showCatalog(page)
                }
            }

            // ----- «Эфир»: мини-плеер интернет-радио (2×1 основной / 2×2 / 1×1) -----

            private fun bindRadio(item: StartItem) {
                val ctx = context
                val mode = ThemeHelper.mode(ctx)
                val velvet = mode == ThemeHelper.MODE_VELVET
                val paper = mode == ThemeHelper.MODE_NEU_PAPER
                val compact = item.span == StartWidgets.SPAN_1X1
                val tall = item.span == StartWidgets.SPAN_2X2

                // Палитра «канала» и кнопок по скину (Бархат: вино+золото; Бумага: бумага+лайм; прочие — акцент темы).
                val tileHi = if (velvet) 0xFF2E7A4C.toInt() else if (paper) 0xFF2F7A46.toInt() else palette.accentDim
                val tileLo = if (velvet) 0xFF143823.toInt() else if (paper) 0xFF174A2A.toInt() else palette.field
                val ringCol = if (velvet) 0xFFFFC66D.toInt() else if (paper) 0xFFB7F26A.toInt() else ThemeHelper.palette(ctx).onAccent
                val eqCol = if (velvet) 0xFFFFC66D.toInt() else if (paper) 0xFF3F6B1B.toInt() else palette.accent
                val playHi = if (velvet) 0xFFFFD98A.toInt() else if (paper) 0xFFB9F36C.toInt() else palette.accent
                val playLo = if (velvet) 0xFFF3B45A.toInt() else if (paper) 0xFF74D62C.toInt() else palette.accentDim
                val onPlay = if (velvet) 0xFF1A0D10.toInt() else if (paper) 0xFF132016.toInt() else ThemeHelper.palette(ctx).onAccent
                val liveCol = if (velvet) 0xFFFF8C7A.toInt() else if (paper) 0xFFB53A30.toInt() else palette.accent
                val liveText = if (velvet) 0xFFFFC66D.toInt() else if (paper) 0xFF2F5A14.toInt() else palette.accentDim
                val roundBg = if (velvet) 0xFF2C151C.toInt() else if (paper) 0xFFF3F2EA.toInt() else palette.surface
                val roundLine = if (velvet) 0xFF3D222B.toInt() else if (paper) 0xFFC7C6B7.toInt() else palette.line

                fun roundBtn(sizeDp: Int, glyph: Int, iconRes: Int, desc: Int, solid: Boolean): android.widget.ImageButton {
                    val b = android.widget.ImageButton(ctx)
                    val sz = dp(sizeDp)
                    b.layoutParams = LinearLayout.LayoutParams(sz, sz)
                    b.setPadding(sz / 5, sz / 5, sz / 5, sz / 5)
                    b.scaleType = ImageView.ScaleType.FIT_CENTER
                    b.setImageResource(iconRes)
                    b.setColorFilter(glyph)
                    b.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        if (solid) {
                            colors = intArrayOf(playHi, playLo)
                            gradientType = GradientDrawable.LINEAR_GRADIENT
                            orientation = GradientDrawable.Orientation.TOP_BOTTOM
                            setStroke(dp(1), if (velvet) 0xFFC7984B.toInt() else if (paper) 0xFF5F8F2A.toInt() else glyph)
                        } else {
                            setColor(roundBg)
                            setStroke(dp(1), roundLine)
                        }
                    }
                    b.contentDescription = ctx.getString(desc)
                    b.isClickable = true
                    b.isFocusable = true
                    return b
                }

                val tileSize = when {
                    tall -> 56
                    compact -> 34
                    else -> 48
                }
                val tile = RadioTileArtView(ctx, tileHi, tileLo, ringCol).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(tileSize), dp(tileSize))
                }

                val liveRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val liveDot = TextView(ctx).apply {
                    text = "●"
                    setTextColor(liveCol)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 6.5f else 8f)
                    includeFontPadding = false
                }
                val liveLabel = TextView(ctx).apply {
                    text = ctx.getString(R.string.start_radio_live).uppercase(Locale.getDefault())
                    setTextColor(liveText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 8f else 9.5f)
                    letterSpacing = 0.08f
                    typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
                    maxLines = 1
                    includeFontPadding = false
                    setPadding(dp(3), 0, 0, 0)
                }
                liveRow.addView(liveDot)
                liveRow.addView(liveLabel)

                val titleView = TextView(ctx).apply {
                    setTextColor(palette.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tall) 20f else if (compact) 11.5f else 15.5f)
                    typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
                    maxLines = if (compact) 2 else 1
                    ellipsize = TextUtils.TruncateAt.END
                    includeFontPadding = false
                }
                val subView = TextView(ctx).apply {
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (tall) 12.5f else if (compact) 9f else 11f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    includeFontPadding = false
                    setPadding(0, dp(if (compact) 1 else 2), 0, 0)
                }
                val textCol = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                if (!tall) textCol.addView(liveRow)
                textCol.addView(titleView)
                textCol.addView(subView)

                val eq = RadioEqView(ctx, eqCol).apply {
                    layoutParams = if (tall) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22))
                    else LinearLayout.LayoutParams(dp(24), dp(22))
                }
                val eqHolder = if (tall) LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    setPadding(dp(2), dp(4), dp(2), dp(2))
                }.also { it.addView(eq) } else null

                val playBtn = roundBtn(if (tall) 56 else if (compact) 34 else 44, onPlay, R.drawable.ic_play, R.string.radio_play, solid = true)
                val prevBtn = roundBtn(44, if (velvet || paper) palette.text else palette.accentDim, R.drawable.ic_radio_prev, R.string.radio_prev, solid = false)
                val nextBtn = roundBtn(44, if (velvet || paper) palette.text else palette.accentDim, R.drawable.ic_radio_next, R.string.radio_next, solid = false)

                if (tall) {
                    val col = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        setPadding(dp(14), dp(10), dp(14), dp(10))
                    }
                    val head = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val brand = TextView(ctx).apply {
                        text = ctx.getString(R.string.radio_app_name).uppercase(Locale.getDefault())
                        setTextColor(liveText)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                        letterSpacing = 0.12f
                        typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        includeFontPadding = false
                    }
                    head.addView(brand)
                    head.addView(liveRow)
                    col.addView(head)
                    val mainRow = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(8), 0, dp(4))
                    }
                    mainRow.addView(tile)
                    (textCol.layoutParams as LinearLayout.LayoutParams).setMargins(dp(12), 0, 0, 0)
                    mainRow.addView(textCol)
                    col.addView(mainRow)
                    col.addView(eqHolder)
                    val ctl = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        setPadding(0, dp(8), 0, 0)
                    }
                    ctl.addView(prevBtn)
                    (playBtn.layoutParams as LinearLayout.LayoutParams).setMargins(dp(24), 0, dp(24), 0)
                    ctl.addView(playBtn)
                    ctl.addView(nextBtn)
                    col.addView(ctl)
                    root.addView(col)
                } else if (compact) {
                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                    }
                    row.addView(tile)
                    (textCol.layoutParams as LinearLayout.LayoutParams).setMargins(dp(7), 0, 0, 0)
                    row.addView(textCol)
                    (playBtn.layoutParams as LinearLayout.LayoutParams).setMargins(dp(3), 0, 0, 0)
                    row.addView(playBtn)
                    root.addView(row)
                } else {
                    // 2×1 (основной): [обложка 48] [В ЭФИРЕ / станция / жанр·битрейт] [эквалайзер] [play 44]
                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        setPadding(dp(12), dp(8), dp(12), dp(8))
                    }
                    row.addView(tile)
                    (textCol.layoutParams as LinearLayout.LayoutParams).setMargins(dp(10), 0, 0, 0)
                    row.addView(textCol)
                    (eq.layoutParams as LinearLayout.LayoutParams).setMargins(dp(4), 0, dp(7), 0)
                    row.addView(eq)
                    row.addView(playBtn)
                    root.addView(row)
                }

                // Make the whole inner content clickable too: some launchers/gesture layers do not deliver
                // plain taps to the ancestor root, while the play button receives them fine.
                (root.getChildAt(root.childCount - 1))?.apply {
                    isClickable = true
                    setOnClickListener { radioOpen() }
                }
                root.isClickable = true
                root.isFocusable = true
                root.setOnClickListener { radioOpen() }
                root.contentDescription = ctx.getString(R.string.radio_widget_desc)
                playBtn.setOnClickListener {
                    val s = RadioWidgetState.snapshot(ctx)
                    radioControl(
                        when {
                            s.live && s.playing -> "pause"
                            s.live && s.cur >= 0 -> "toggle"
                            else -> "resume"
                        }
                    )
                }
                prevBtn.setOnClickListener {
                    if (RadioWidgetState.isLive(ctx)) radioControl("prev") else radioOpen()
                }
                nextBtn.setOnClickListener {
                    if (RadioWidgetState.isLive(ctx)) radioControl("next") else radioOpen()
                }

                fun refreshRadio() {
                    val s = RadioWidgetState.snapshot(ctx)
                    val live = s.live
                    val idx = if (live) s.cur else RadioWidgetState.lastIndex(ctx)
                    val stName = when {
                        live && s.name.isNotBlank() -> s.name
                        idx >= 0 -> RadioWidgetState.stationName(ctx, idx)
                        else -> ""
                    }
                    val meta = if (idx >= 0) RadioWidgetState.stationMeta(ctx, idx) else ""
                    val playingNow = live && s.playing
                    titleView.text = stName.ifBlank { ctx.getString(R.string.radio_widget_idle) }
                    subView.text = when {
                        live && s.playing -> meta.ifBlank { ctx.getString(R.string.radio_widget_playing) }
                        live && s.status == "loading" -> ctx.getString(R.string.radio_widget_loading)
                        live && s.status == "blocked" -> ctx.getString(R.string.radio_widget_blocked)
                        live && s.status == "error" -> ctx.getString(R.string.radio_state_error)
                        live && idx >= 0 -> ctx.getString(R.string.radio_widget_paused)
                        live -> ctx.getString(R.string.radio_state_idle)
                        idx >= 0 -> ctx.getString(R.string.start_radio_tap)
                        else -> ctx.getString(R.string.start_radio_hint)
                    }
                    liveRow.visibility = if (live) View.VISIBLE else View.GONE
                    playBtn.setImageResource(if (playingNow) R.drawable.ic_pause else R.drawable.ic_play)
                    playBtn.contentDescription = ctx.getString(if (playingNow) R.string.radio_pause else R.string.radio_play)
                    eq.visibility = if (live) View.VISIBLE else View.GONE
                    if (live && playingNow) {
                        eq.phase = (eq.phase + 1) % 9
                        eq.invalidate()
                    }
                    tile.alpha = if (live) 1f else 0.82f
                }
                registerRadio(root) { refreshRadio() }
            }

            // ----- виджеты (обычный режим) -----

            private fun bindClock(item: StartItem) {
                val box = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                }
                val time = TextView(context).apply {
                    setTextColor(palette.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (item.span == StartWidgets.SPAN_1X1) 28f else 32f)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    includeFontPadding = false
                    typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
                }
                val date = TextView(context).apply {
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    gravity = Gravity.CENTER
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                }
                box.addView(time)
                box.addView(date)
                root.addView(box)
                root.contentDescription = context.getString(R.string.start_widget_clock)
                startClock(time, date)
            }

            private fun startClock(time: TextView, date: TextView) {
                val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
                val dateFormat = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault())
                val runnable = object : Runnable {
                    override fun run() {
                        if (!time.isAttachedToWindow) return
                        val now = Date()
                        time.text = timeFormat.format(now)
                        val raw = dateFormat.format(now)
                        date.text = raw.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString() }
                        val delay = 60_000L - (System.currentTimeMillis() % 60_000L) + 60L
                        time.postDelayed(this, delay)
                    }
                }
                clockStop = {
                    time.removeCallbacks(runnable)
                    time.text = ""
                }
                time.post(runnable)
            }

            private fun bindTopSites(item: StartItem) {
                val visible = frequent
                val box = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setPadding(dp(10), dp(6), dp(10), dp(4))
                }
                if (visible.isEmpty()) {
                    val hint = TextView(context).apply {
                        text = context.getString(R.string.start_top_sites_empty)
                        setTextColor(palette.dim)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    }
                    box.addView(hint)
                } else {
                    val shown = visible.take(TILE_COUNT)
                    for (visit in shown) {
                        val cell = LinearLayout(context).apply {
                            orientation = VERTICAL
                            gravity = Gravity.CENTER_HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        val size = dp(48)
                        val tile = FrameLayout(context).apply {
                            layoutParams = LinearLayout.LayoutParams(size, size)
                            background = if (palette.isNeumorph)
                                NeumorphSkin.card(resource.displayMetrics.density, ThemeHelper.palette(context), 15f, null, small = true)
                            else GradientDrawable().apply {
                                cornerRadius = dp(15).toFloat()
                                setColor(palette.surface)
                                setStroke(dp(1), palette.line)
                            }
                        }
                        val icon = ImageView(context).apply {
                            layoutParams = FrameLayout.LayoutParams(size - dp(18), size - dp(18), Gravity.CENTER)
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            setImageResource(R.drawable.ic_globe)
                            setColorFilter(palette.dim)
                            alpha = 0.85f
                        }
                        tile.addView(icon)
                        val cached = FaviconCache.cached(visit.faviconPath)
                        if (cached != null) {
                            icon.setImageBitmap(cached)
                            icon.clearColorFilter()
                            icon.alpha = 1f
                        } else if (!visit.faviconPath.isNullOrEmpty()) {
                            icon.tag = visit.faviconPath
                            FaviconCache.load(visit.faviconPath) { bitmap ->
                                if (icon.tag == visit.faviconPath) {
                                    icon.setImageBitmap(bitmap)
                                    icon.clearColorFilter()
                                    icon.alpha = 1f
                                }
                            }
                        }
                        val caption = TextView(context).apply {
                            text = visit.host
                            setTextColor(palette.dim)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                            gravity = Gravity.CENTER
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            setPadding(dp(2), dp(4), dp(2), 0)
                        }
                        cell.addView(tile)
                        cell.addView(caption)
                        cell.isClickable = true
                        cell.contentDescription = visit.host
                        cell.setOnClickListener { onSearch?.invoke(visit.url) }
                        box.addView(cell)
                    }
                }
                root.addView(box)
                root.contentDescription = context.getString(R.string.start_widget_top_sites)
            }

            private fun bindNote(item: StartItem) {
                val small = item.span == StartWidgets.SPAN_1X1
                val edit = EditText(context).apply {
                    setPadding(dp(2), dp(2), dp(2), dp(2))
                    background = null
                    setTextColor(palette.text)
                    setHintTextColor(palette.dim)
                    hint = context.getString(R.string.start_note_hint)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (small) 12.5f else 14f)
                    gravity = Gravity.TOP or Gravity.START
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    isSingleLine = false
                    maxLines = if (small) 4 else 8
                    ellipsize = null
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                root.setPadding(dp(12), dp(10), dp(12), dp(8))
                var guard = true
                val initial = item.params.optString("text", "")
                edit.setText(initial)
                edit.setSelection(initial.length.coerceAtMost(initial.length))
                guard = false
                edit.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        if (guard) return
                        updateNoteText(page, item.id, s?.toString() ?: "")
                    }
                })
                edit.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) flushSave() }
                root.addView(edit)
                root.contentDescription = context.getString(R.string.start_widget_note)
            }

            // ----- edit-mode карточка: название + ручка/меню/× (↑/↓ — в меню и TalkBack-действиях) -----

            private fun buildEditCard(item: StartItem) {
                root.background = cardBackground(palette.sheet, 18, stroke = palette.accentDim)
                root.setPadding(dp(10), dp(6), dp(4), dp(4))
                val column = LinearLayout(context).apply {
                    orientation = VERTICAL
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                val label = TextView(context).apply {
                    text = context.getString(StartWidgets.titleRes(item.type))
                    setTextColor(palette.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(2), 0, 0)
                }
                val controls = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL or Gravity.END
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
                }
                val handle = glyph("⋮⋮", context.getString(R.string.start_move_handle), palette.text)
                handle.setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        helper?.startDrag(this@ItemVH)
                        root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    false
                }
                val menu = glyph("⋮", context.getString(R.string.start_item_menu), palette.text)
                menu.setOnClickListener { showItemMenu(menu, page, item) }
                controls.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
                controls.addView(handle)
                controls.addView(menu)
                if (item.type != StartWidgets.SEARCH) {
                    val remove = glyph("×", context.getString(R.string.start_remove_item), palette.dim)
                    remove.setOnClickListener { deleteItem(page, item.id) }
                    controls.addView(remove)
                }
                column.addView(label)
                column.addView(controls)
                root.addView(column)

                root.isFocusable = true
                root.contentDescription = context.getString(R.string.start_widget_label, context.getString(StartWidgets.titleRes(item.type)))
                ViewCompat.addAccessibilityAction(root, context.getString(R.string.start_move_up), AccessibilityViewCommand { _, _ ->
                    moveItem(page, item.id, -1)
                    true
                })
                ViewCompat.addAccessibilityAction(root, context.getString(R.string.start_move_down), AccessibilityViewCommand { _, _ ->
                    moveItem(page, item.id, +1)
                    true
                })
                if (item.type != StartWidgets.SEARCH) {
                    ViewCompat.addAccessibilityAction(root, context.getString(R.string.start_remove_item), AccessibilityViewCommand { _, _ ->
                        deleteItem(page, item.id)
                        true
                    })
                }
            }

            private fun glyph(glyph: String, description: String, color: Int): TextView {
                return TextView(context).apply {
                    text = glyph
                    setTextColor(color)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                    minWidth = dp(48)
                    minHeight = dp(48)
                    contentDescription = description
                    isClickable = true
                    isFocusable = true
                    setBackgroundResource(themeAttr(android.R.attr.selectableItemBackgroundBorderless))
                }
            }
        }
    }

    private inner class DragCallback(private val adapter: PageItemsAdapter) :
        ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
        override fun isLongPressDragEnabled(): Boolean = false
        override fun isItemViewSwipeEnabled(): Boolean = false

        override fun canDropOver(recyclerView: RecyclerView, current: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            return adapter.isWidgetAt(current.adapterPosition) && adapter.isWidgetAt(target.adapterPosition)
        }

        override fun onMove(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = viewHolder.adapterPosition
            val to = target.adapterPosition
            if (from < 0 || to < 0) return false
            if (!adapter.isWidgetAt(from) || !adapter.isWidgetAt(to)) return false
            adapter.moveWidget(from, to)
            return true
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

        override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(viewHolder, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                viewHolder.itemView.alpha = 0.92f
            }
        }

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            viewHolder.itemView.alpha = 1f
            adapter.onDrop()
        }
    }

    // ------------------------------------------------------------------
    // Хелперы
    // ------------------------------------------------------------------

    private var visitStore: VisitStore? = null

    private fun fontScaleK(): Float {
        val scale = resource.configuration.fontScale
        return if (scale > 1.15f) scale else 1f
    }

    private fun cardHeight(span: String, itemType: String = ""): Int {
        // Поиск — компактная строка 64dp (в edit-mode карточка повыше: название + кнопки).
        val base = when {
            itemType == StartWidgets.SEARCH && !editMode -> 64
            StartWidgets.isTall(span) -> 216
            else -> 104
        }
        return dp((base * fontScaleK()).roundToInt())
    }

    private fun cardBackground(color: Int, radiusDp: Int, stroke: Int = palette.line): android.graphics.drawable.Drawable {
        // 0.6 Neumorphism: мягкая карточка (две тени + градиент); явный stroke (edit-mode accent) остаётся рамкой.
        if (palette.isNeumorph) {
            val explicit = if (stroke != palette.line) stroke else null
            return NeumorphSkin.card(resource.displayMetrics.density, ThemeHelper.palette(context), radiusDp.toFloat(), explicit)
        }
        return GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            setStroke(dp(1), stroke)
        }
    }

    private fun dp(value: Int): Int = (value * resource.displayMetrics.density).toInt()

    private fun dpF(value: Int): Float = value * resource.displayMetrics.density

    private fun themeAttr(attr: Int): Int {
        val typed = TypedValue()
        return if (context.theme.resolveAttribute(attr, typed, true)) typed.resourceId else 0
    }

    private inner class Palette {
        private val pal = ThemeHelper.palette(context)
        val background = pal.bg
        val surface = pal.surface
        val sheet = pal.sheet
        val field = pal.field
        val line = pal.line
        val text = pal.text
        val dim = pal.dim
        val accent = pal.accent
        val accentDim = pal.accentDim
        val accentSoft = pal.accentSoft
        // 0.6 Neumorphism (Velvet / Paper)
        val bgHi = pal.bgHi
        val bgLo = pal.bgLo
        val cardHi = pal.cardHi
        val cardLo = pal.cardLo
        val shadowHi = pal.shadowHi
        val shadowLo = pal.shadowLo
        val edge = pal.edge
        val hairline = pal.hairline
        val live = pal.live
        val isNeumorph = pal.isNeumorph
    }

    private companion object {
        const val TILE_COUNT = 4
    }

    /** Лёгкий точечный паттерн Sailor Dark: точки 1.2px с шагом 18px, alpha ~0.055. */
    private class SailorDotsDrawable(
        private val base: Int,
        private val dotColor: Int,
        private val density: Float,
    ) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint().apply { color = dotColor }
        override fun draw(canvas: android.graphics.Canvas) {
            canvas.drawColor(base)
            val step = (18 * density).toInt().coerceAtLeast(1)
            val r = (1.2f * density).toInt().coerceAtLeast(1)
            val bounds = bounds
            for (y in bounds.top until bounds.bottom step step) {
                for (x in bounds.left until bounds.right step step) {
                    canvas.drawCircle(x + step / 2f, y + step / 2f, r.toFloat(), paint)
                }
            }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** «Бумажная» зернистость Sailor Paper: редкие тёплые точки + мягкая виньетка снизу. */
    private class SailorPaperDrawable(
        private val base: Int,
        private val grainColor: Int,
        private val density: Float,
    ) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint().apply { color = grainColor }
        private val grad = android.graphics.Paint().apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, 0f, 1f,
                intArrayOf(0x0FFFFFFF, 0x0FFFFFFF, 0x30F4EDE3),
                floatArrayOf(0f, 0.7f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }

        override fun draw(canvas: android.graphics.Canvas) {
            canvas.drawColor(base)
            val step = (22 * density).toInt().coerceAtLeast(1)
            val r = (1.0f * density).toInt().coerceAtLeast(1)
            val bounds = bounds
            canvas.drawRect(bounds, grad)
            for (y in bounds.top until bounds.bottom step step) {
                for (x in bounds.left until bounds.right step step) {
                    if ((x + y * 31) % 7 < 2) {
                        canvas.drawCircle(x + step / 3f, y + step / 4f, r.toFloat(), paint)
                    }
                }
            }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }
}
