/*
 * 0.5.10 port: полноэкранный свитчер вкладок «как в Chrome».
 *
 * Перенесено из декомпилированного APK 0.5.10 (TabSwitcherView.java, 1579 строк):
 * три сегмента (Все / Группы / Инкогнито), превью-карточки с миниатюрами, pinned,
 * группы (свернуть/развернуть, цвет, меню), поиск по названию/адресу, «Недавно закрытые»
 * в меню «…», плитка «Новая вкладка» высотой с карточку. View строится кодом целиком,
 * без layout-ресурсов. Зависимости те же, что в 0.5.10: ThemeHelper.Palette, R.drawable,
 * R.string — новых ресурсов не требуется.
 */
package tech.tenlux.ladybird

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import kotlin.math.max

class TabSwitcherView(
    context: Context,
    private val host: Host,
    private val modelProvider: () -> Model,
) : FrameLayout(context) {

    /** Колбэки в Activity — один в один с TabSwitcherView.Host из 0.5.10. */
    interface Host {
        fun onSwitcherClose()
        fun onSwitcherNewTab(private: Boolean)
        fun onSwitcherSwitchTab(index: Int)
        fun onSwitcherCloseTab(index: Int)
        fun onSwitcherOverflow()
        fun onSwitcherTabLongPress(index: Int)
        fun onSwitcherGroupMenu(name: String)
        fun onSwitcherGroupToggle(name: String)
        fun onSwitcherNewGroup()
    }

    data class TabItem(
        val index: Int,
        val title: String,
        val url: String,
        val host: String,
        val isPrivate: Boolean,
        val isPinned: Boolean,
        val group: String?,
        val groupColor: Int,
        val active: Boolean,
        val favicon: Bitmap?,
        val thumb: Bitmap?,
        /** 0.6 (tabs2): в этой вкладке сейчас играет звук (<audio>/<video>). */
        val playing: Boolean = false,
    )

    data class GroupItem(
        val name: String,
        val color: Int,
        val collapsed: Boolean,
        val tabs: List<TabItem>,
    )

    data class Model(
        val regular: List<TabItem>,
        val privateTabs: List<TabItem>,
        val groups: List<GroupItem>,
        val ungrouped: List<TabItem>,
        val pinned: List<TabItem>,
        val recentlyClosedCount: Int,
    )

    companion object {
        const val SEG_COUNT = 0
        const val SEG_GROUPS = 1
        const val SEG_INCOGNITO = 2

        /** Восемь цветов групп — те же int, что в 0.5.10 (синий, красный, зелёный, …). */
        val GROUP_COLORS = intArrayOf(
            -11760138, -1747893, -13326253, -1543752, -7443217, -13913152, -878262, -8747627,
        )

        fun blend(a: Int, b: Int, t: Float): Int {
            val r = Color.red(a)
            val g = Color.green(a)
            val bl = Color.blue(a)
            return Color.rgb(
                (r + (Color.red(b) - r) * t).toInt(),
                (g + (Color.green(b) - g) * t).toInt(),
                (bl + (Color.blue(b) - bl) * t).toInt(),
            )
        }

        private fun luminanceCh(c: Int): Float {
            val f = c / 255.0f
            return if (f <= 0.04045f) f / 12.92f else Math.pow(((f + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        }

        fun luminance(c: Int): Float =
            luminanceCh(Color.red(c)) * 0.2126f + luminanceCh(Color.green(c)) * 0.7152f + luminanceCh(Color.blue(c)) * 0.0722f

        fun contrast(a: Int, b: Int): Float {
            val l1 = luminance(a)
            val l2 = luminance(b)
            return (max(l1, l2) + 0.05f) / (minOf(l1, l2) + 0.05f)
        }

        /** Подтягивает контраст цвета к фону: 16 шагов бинарного поиска, как в 0.5.10. */
        fun ensureContrast(fg: Int, bg: Int, min: Float): Int {
            if (contrast(fg, bg) >= min) return fg
            val target = if (luminance(bg) < 0.5f) Color.WHITE else Color.BLACK
            var low = 0.0f
            var high = 1.0f
            var result = fg
            for (i in 0 until 16) {
                val mid = (low + high) / 2f
                val blended = blend(fg, target, mid)
                if (contrast(blended, bg) >= min) {
                    high = mid
                    result = blended
                } else {
                    low = mid
                }
            }
            return result
        }
    }

    private val palette: ThemeHelper.Palette = ThemeHelper.palette(context)
    private val density: Float = resources.displayMetrics.density
    private val accentAdjusted: Int = ensureContrast(palette.accent, palette.surface, 4.5f)
    private val onAccentText: Int = ensureContrast(palette.bg, accentAdjusted, 4.5f)

    private val column = LinearLayout(context)
    private val searchBox = EditText(context)
    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)
    private val segPill = LinearLayout(context)
    private val segViews = arrayOfNulls<TextView>(3)
    private var plusButton: ImageButton? = null

    private var isOpen = false
    private var segment = SEG_COUNT
    private var query = ""
    private var model: Model? = null
    private var lastGridPadX = 0

    val isOpenNow: Boolean get() = isOpen

    init {
        visibility = View.GONE
        isClickable = true
        setBackgroundColor(palette.bg)
        isFocusable = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES

        column.orientation = LinearLayout.VERTICAL
        addView(column, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // --- Верхняя строка: «+» · сегменты-пилюля · «…» ---
        val top = LinearLayout(context)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = android.view.Gravity.CENTER_VERTICAL
        top.setPadding(dp(6), 0, dp(6), 0)

        val plus = ImageButton(context)
        plus.setImageResource(R.drawable.ic_plus)
        plus.imageTintList = ColorStateList.valueOf(palette.text)
        plus.background = rippleBg()
        plus.scaleType = ImageView.ScaleType.CENTER_INSIDE
        plus.setPadding(dp(9), dp(9), dp(9), dp(9))
        plus.contentDescription = context.getString(R.string.menu_new_tab)
        plus.setOnClickListener { host.onSwitcherNewTab(segment == SEG_INCOGNITO) }
        plusButton = plus
        top.addView(plus, LinearLayout.LayoutParams(dp(44), dp(44)))

        segPill.orientation = LinearLayout.HORIZONTAL
        segPill.gravity = android.view.Gravity.CENTER
        segPill.setPadding(dp(3), dp(3), dp(3), dp(3))
        segPill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = density * 20f
            setColor(palette.field)
            setStroke(max(1, dp(1)), palette.line)
        }
        for (i in 0 until 3) {
            val tv = TextView(context)
            tv.gravity = android.view.Gravity.CENTER
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            tv.typeface = Typeface.DEFAULT_BOLD
            tv.maxLines = 1
            tv.setPadding(dp(11), dp(7), dp(11), dp(7))
            tv.isClickable = true
            tv.isFocusable = true
            tv.setOnClickListener { selectSegment(i) }
            segViews[i] = tv
            segPill.addView(tv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        val segWrap = FrameLayout(context)
        segWrap.addView(segPill, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
        top.addView(segWrap, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val dots = ImageButton(context)
        dots.setImageResource(R.drawable.ic_dots)
        dots.imageTintList = ColorStateList.valueOf(palette.text)
        dots.background = rippleBg()
        dots.scaleType = ImageView.ScaleType.CENTER_INSIDE
        dots.setPadding(dp(9), dp(9), dp(9), dp(9))
        dots.contentDescription = context.getString(R.string.tabs_switcher_overflow_desc)
        dots.setOnClickListener { host.onSwitcherOverflow() }
        top.addView(dots, LinearLayout.LayoutParams(dp(44), dp(44)))

        column.addView(top, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(56)))

        // --- Поиск ---
        val searchWrap = FrameLayout(context)
        searchWrap.setPadding(dp(14), dp(4), dp(14), dp(8))
        searchBox.hint = context.getString(R.string.tabs_search_placeholder)
        searchBox.setHintTextColor(palette.dim)
        searchBox.setTextColor(palette.text)
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        searchBox.isSingleLine = true
        searchBox.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        searchBox.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        searchBox.setPadding(dp(16), 0, dp(12), 0)
        searchBox.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = density * 14f
            setColor(palette.field)
            setStroke(max(1, dp(1)), palette.line)
        }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val text = s?.toString() ?: ""
                if (text == query) return
                query = text
                renderList()
            }
        })
        searchWrap.addView(searchBox, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
        column.addView(searchWrap, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // --- Список ---
        scroll.isFillViewport = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(14), dp(6), dp(14), dp(28))
        scroll.addView(content, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        column.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun show() {
        val m = modelProvider()
        model = m
        segment = if (m.privateTabs.any { it.active }) SEG_INCOGNITO else SEG_COUNT
        query = ""
        searchBox.setText("")
        isOpen = true
        visibility = View.VISIBLE
        bind()
    }

    fun hide() {
        isOpen = false
        visibility = View.GONE
    }

    fun refresh() {
        if (isOpen) bind()
    }

    fun closeKeyboard() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(searchBox.windowToken, 0)
        } catch (_: Throwable) {
        }
        searchBox.clearFocus()
    }

    private fun bind() {
        model = modelProvider()
        updateSegments()
        renderList()
    }

    private fun selectSegment(index: Int) {
        if (segment == index) return
        segment = index
        closeKeyboard()
        updateSegments()
        renderList()
        scroll.scrollTo(0, 0)
    }

    private fun updateSegments() {
        val m = model ?: return
        val labels = arrayOf(
            m.regular.size.toString(),
            context.getString(R.string.tabs_seg_groups),
            if (m.privateTabs.isNotEmpty()) context.getString(R.string.tabs_seg_incognito_n, m.privateTabs.size)
            else context.getString(R.string.tabs_seg_incognito),
        )
        val descriptions = arrayOf(
            context.getString(R.string.tabs_seg_count_desc, m.regular.size),
            context.getString(R.string.tabs_seg_groups_desc),
            context.getString(R.string.tabs_seg_incognito_desc, m.privateTabs.size),
        )
        for (i in 0 until 3) {
            val tv = segViews[i] ?: continue
            tv.text = labels[i]
            tv.contentDescription = descriptions[i]
            tv.isSelected = i == segment
            if (i == segment) {
                tv.setTextColor(onAccentText)
                tv.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = density * 17f
                    setColor(accentAdjusted)
                }
            } else {
                tv.setTextColor(ensureContrast(palette.text, palette.field, 4.5f))
                tv.background = ColorDrawable(0)
            }
        }
        plusButton?.contentDescription =
            context.getString(if (segment == SEG_INCOGNITO) R.string.tabs_new_private_tab else R.string.menu_new_tab)
    }

    private fun renderList() {
        val m = model ?: return
        content.removeAllViews()
        when (segment) {
            SEG_COUNT -> renderCount(m)
            SEG_GROUPS -> renderGroups(m)
            SEG_INCOGNITO -> renderIncognito(m)
        }
    }

    private fun renderCount(m: Model) {
        val q = query.trim()
        val pad = dp(14)
        val cardW = (resources.displayMetrics.widthPixels - pad * 2 - dp(12)) / 2
        lastGridPadX = pad
        if (q.isNotEmpty()) {
            val matched = m.regular.filter { matches(it, q) }
            if (matched.isEmpty()) {
                addEmptyState(content, R.drawable.ic_search, context.getString(R.string.tabs_search_empty), context.getString(R.string.tabs_search_empty_body))
                return
            }
            addGrid(content, matched, cardW, addNewTile = false, newTilePrivate = false)
            return
        }
        if (m.pinned.isNotEmpty()) {
            addSectionHeader(content, context.getString(R.string.tabs_section_pinned), m.pinned.any { it.playing })
            addGrid(content, m.pinned, cardW, addNewTile = false, newTilePrivate = false)
        }
        val rest = m.regular.filter { !it.isPinned }
        if (m.pinned.isNotEmpty() && rest.isNotEmpty()) {
            addSectionHeader(content, context.getString(R.string.tabs_switcher_all_tabs), rest.any { it.playing })
        }
        addGrid(content, rest, cardW, addNewTile = true, newTilePrivate = false)
    }

    private fun renderGroups(m: Model) {
        val q = query.trim()
        val inset = dp(14) * 2
        val cardW = (resources.displayMetrics.widthPixels - inset - dp(12) * 2) / 2
        if (m.groups.isEmpty() && q.isEmpty()) {
            addEmptyState(
                content,
                R.drawable.ic_layers,
                context.getString(R.string.tabs_groups_empty_title),
                context.getString(R.string.tabs_groups_empty_body),
                context.getString(R.string.tabs_groups_create),
            ) { host.onSwitcherNewGroup() }
            return
        }
        var shown = 0
        for (g in m.groups) {
            val nameMatch = q.isNotEmpty() && g.name.contains(q, ignoreCase = true)
            val tabs = if (q.isEmpty() || nameMatch) g.tabs else g.tabs.filter { matches(it, q) }
            if (tabs.isNotEmpty()) {
                shown += tabs.size
                val v = groupContainer(g, tabs, cardW, q.isNotEmpty())
                val lp = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                lp.bottomMargin = dp(10)
                content.addView(v, lp)
            }
        }
        val ungrouped = if (q.isEmpty()) m.ungrouped else m.ungrouped.filter { matches(it, q) }
        if (ungrouped.isNotEmpty()) {
            shown += ungrouped.size
            addSectionHeader(content, context.getString(R.string.tabs_group_ungrouped), ungrouped.any { it.playing })
            addGrid(content, ungrouped, (resources.displayMetrics.widthPixels - inset - dp(12)) / 2, addNewTile = false, newTilePrivate = false)
        }
        if (q.isNotEmpty() && shown == 0) {
            addEmptyState(content, R.drawable.ic_search, context.getString(R.string.tabs_search_empty), context.getString(R.string.tabs_search_empty_body))
            return
        }
        if (q.isEmpty()) {
            addTextButton(content, context.getString(R.string.tabs_groups_create), accent = false) { host.onSwitcherNewGroup() }
        }
    }

    private fun renderIncognito(m: Model) {
        val q = query.trim()
        val cardW = (resources.displayMetrics.widthPixels - dp(14) * 2 - dp(12)) / 2
        var tabs = m.privateTabs
        if (tabs.isEmpty() && q.isEmpty()) {
            addEmptyState(
                content,
                R.drawable.ic_incognito,
                context.getString(R.string.tabs_incognito_empty_title),
                context.getString(R.string.tabs_incognito_empty_body),
                context.getString(R.string.tabs_incognito_new),
            ) { host.onSwitcherNewTab(true) }
            return
        }
        if (q.isNotEmpty()) tabs = tabs.filter { matches(it, q) }
        if (tabs.isEmpty()) {
            addEmptyState(content, R.drawable.ic_search, context.getString(R.string.tabs_search_empty), context.getString(R.string.tabs_search_empty_body))
            return
        }
        addGrid(content, tabs, cardW, addNewTile = true, newTilePrivate = true)
    }

    private fun addSectionHeader(parent: LinearLayout, label: String, playing: Boolean = false) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(10), dp(4), dp(8))
        }
        row.addView(
            TextView(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.dim)
                letterSpacing = 0.06f
            },
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT),
        )
        if (playing) {
            // 0.6 (tabs2): в секции есть вкладка, которая играет звук.
            row.addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_volume_up)
                    imageTintList = ColorStateList.valueOf(palette.dim)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(6) },
            )
        }
        parent.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun addGrid(parent: LinearLayout, items: List<TabItem>, cardW: Int, addNewTile: Boolean, newTilePrivate: Boolean) {
        val views = ArrayList<View>()
        for (item in items) views.add(tabCard(item, cardW))
        if (addNewTile) {
            val label = context.getString(if (newTilePrivate) R.string.tabs_new_private_tab_tile else R.string.tabs_new_tab_tile)
            val tile = newTabTile(cardW, label) { host.onSwitcherNewTab(newTilePrivate) }
            views.add(tile)
        }
        var i = 0
        while (i < views.size) {
            val row = LinearLayout(context)
            row.orientation = LinearLayout.HORIZONTAL
            val left = views[i]
            val lpLeft = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            val j = i + 1
            if (j < views.size) lpLeft.marginEnd = dp(6)
            row.addView(left, lpLeft)
            if (j < views.size) {
                val lpRight = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                lpRight.marginStart = dp(6)
                row.addView(views[j], lpRight)
            } else {
                val spacer = View(context)
                val lpSpacer = LinearLayout.LayoutParams(0, 1, 1f)
                lpSpacer.marginStart = dp(6)
                row.addView(spacer, lpSpacer)
            }
            val lpRow = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            lpRow.bottomMargin = dp(12)
            lpRow.topMargin = dp(2)
            parent.addView(row, lpRow)
            i += 2
        }
    }

    private fun tabCard(item: TabItem, cardW: Int): View {
        val previewH = previewHeight(cardW)
        val card = LinearLayout(context)
        card.orientation = LinearLayout.VERTICAL
        card.clipToOutline = true
        card.elevation = density * 2f
        card.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = density * 14f
            setColor(palette.surface)
            setStroke(
                if (item.active) max(2, dp(2)) else max(1, dp(1)),
                if (item.active) accentAdjusted else palette.line,
            )
        }
        card.isClickable = true
        card.isLongClickable = true
        val desc = StringBuilder()
        desc.append(item.title)
        if (item.active) desc.append(", ").append(context.getString(R.string.tabs_active_suffix))
        if (item.isPinned) {
            desc.append(", ").append(context.getString(R.string.tabs_section_pinned).lowercase(Locale.ROOT))
        }
        if (item.playing) desc.append(", ").append(context.getString(R.string.tabs_playing_audio))
        card.contentDescription = desc.toString()
        card.setOnClickListener { host.onSwitcherSwitchTab(item.index) }
        card.setOnLongClickListener {
            host.onSwitcherTabLongPress(item.index)
            true
        }

        // --- Превью-область: миниатюра страницы или заглушка с фавиконом/хостом ---
        val preview = FrameLayout(context)
        preview.setBackgroundColor(palette.field)
        preview.clipToOutline = true
        val thumb = item.thumb
        if (thumb != null) {
            val iv = ImageView(context)
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.setImageBitmap(thumb)
            iv.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            preview.addView(iv, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        } else {
            val placeholder = LinearLayout(context)
            placeholder.orientation = LinearLayout.VERTICAL
            placeholder.gravity = android.view.Gravity.CENTER
            placeholder.setPadding(dp(10), dp(8), dp(10), dp(8))
            placeholder.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val iv = ImageView(context)
            val fav = item.favicon
            if (fav != null) {
                iv.setImageBitmap(fav)
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
            } else {
                iv.setImageResource(if (item.isPrivate) R.drawable.ic_incognito else R.drawable.ic_globe)
                iv.imageTintList = ColorStateList.valueOf(
                    if (item.isPrivate) accentAdjusted else ensureContrast(palette.dim, palette.field, 3.0f)
                )
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
            }
            placeholder.addView(iv, LinearLayout.LayoutParams(dp(34), dp(34)))
            val hostTv = TextView(context)
            var hostText = item.host
            if (hostText.isEmpty()) hostText = item.url
            hostTv.text = hostText
            hostTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            hostTv.setTextColor(ensureContrast(palette.dim, palette.field, 3.0f))
            hostTv.gravity = android.view.Gravity.CENTER
            hostTv.maxLines = 1
            hostTv.ellipsize = TextUtils.TruncateAt.MIDDLE
            hostTv.setPadding(dp(2), dp(6), dp(2), 0)
            placeholder.addView(hostTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            preview.addView(placeholder, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        if (item.isPinned) {
            val pin = ImageView(context)
            pin.setImageResource(R.drawable.ic_pin)
            pin.imageTintList = ColorStateList.valueOf(accentAdjusted)
            pin.setPadding(dp(5), dp(5), dp(5), dp(5))
            pin.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = density * 9f
                setColor(palette.surface)
            }
            pin.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val lp = FrameLayout.LayoutParams(dp(26), dp(26), android.view.Gravity.TOP or android.view.Gravity.START)
            lp.leftMargin = dp(6)
            lp.topMargin = dp(6)
            preview.addView(pin, lp)
        }
        if (item.playing) {
            // 0.6 (tabs2): значок динамика — в этой вкладке играет звук (радио/видео).
            val sound = ImageView(context)
            sound.setImageResource(R.drawable.ic_volume_up)
            sound.imageTintList = ColorStateList.valueOf(accentAdjusted)
            sound.setPadding(dp(5), dp(5), dp(5), dp(5))
            sound.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = density * 9f
                setColor(palette.surface)
            }
            sound.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val lp = FrameLayout.LayoutParams(dp(26), dp(26), android.view.Gravity.TOP or android.view.Gravity.END)
            lp.rightMargin = dp(6)
            lp.topMargin = dp(6)
            preview.addView(sound, lp)
        }
        card.addView(preview, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, previewH))

        // --- Подпись: точка группы · фавикон · заголовок · «×» ---
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = android.view.Gravity.TOP
        row.setPadding(dp(8), dp(7), dp(4), dp(7))
        if (item.group != null && item.groupColor >= 0) {
            val dot = View(context)
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(groupDotColor(item.groupColor))
            }
            dot.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val lp = LinearLayout.LayoutParams(dp(8), dp(8))
            lp.topMargin = dp(5)
            lp.marginEnd = dp(5)
            row.addView(dot, lp)
        }
        val favIcon = ImageView(context)
        val fav2 = item.favicon
        if (fav2 != null) {
            favIcon.setImageBitmap(fav2)
            favIcon.scaleType = ImageView.ScaleType.FIT_CENTER
        } else {
            favIcon.setImageResource(if (item.isPrivate) R.drawable.ic_incognito else R.drawable.ic_globe)
            favIcon.imageTintList = ColorStateList.valueOf(if (item.isPrivate) accentAdjusted else palette.dim)
            favIcon.scaleType = ImageView.ScaleType.FIT_CENTER
        }
        favIcon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val lpFav = LinearLayout.LayoutParams(dp(20), dp(20))
        lpFav.topMargin = dp(1)
        lpFav.marginEnd = dp(6)
        row.addView(favIcon, lpFav)
        val titleTv = TextView(context)
        titleTv.text = item.title
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        titleTv.setTextColor(palette.text)
        titleTv.maxLines = 2
        titleTv.ellipsize = TextUtils.TruncateAt.END
        titleTv.setLineSpacing(0f, 1.05f)
        if (item.active) titleTv.typeface = Typeface.DEFAULT_BOLD
        titleTv.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        row.addView(titleTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val close = ImageButton(context)
        close.setImageResource(R.drawable.ic_close)
        close.imageTintList = ColorStateList.valueOf(ensureContrast(palette.dim, palette.surface, 3.0f))
        close.background = rippleBg()
        close.scaleType = ImageView.ScaleType.CENTER_INSIDE
        close.setPadding(dp(7), dp(7), dp(7), dp(7))
        close.contentDescription = context.getString(R.string.tabs_close_tab_desc, item.title)
        close.setOnClickListener { host.onSwitcherCloseTab(item.index) }
        row.addView(close, LinearLayout.LayoutParams(dp(30), dp(30)))
        card.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return card
    }

    private fun newTabTile(cardW: Int, label: String, onClick: () -> Unit): View {
        val tile = LinearLayout(context)
        tile.orientation = LinearLayout.VERTICAL
        tile.gravity = android.view.Gravity.CENTER
        tile.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = density * 14f
            setColor(palette.field)
            setStroke(max(1, dp(1)), palette.line)
        }
        tile.isClickable = true
        tile.contentDescription = label
        tile.setOnClickListener { onClick() }
        val plus = ImageView(context)
        plus.setImageResource(R.drawable.ic_plus)
        plus.imageTintList = ColorStateList.valueOf(accentAdjusted)
        plus.scaleType = ImageView.ScaleType.FIT_CENTER
        plus.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        tile.addView(plus, LinearLayout.LayoutParams(dp(28), dp(28)))
        val tv = TextView(context)
        tv.text = label
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        tv.setTextColor(accentAdjusted)
        tv.gravity = android.view.Gravity.CENTER
        tv.setPadding(dp(8), dp(6), dp(8), 0)
        tile.addView(tv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        val h = previewHeight(cardW) + dp(44)
        tile.minimumHeight = h
        tile.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, h)
        return tile
    }

    private fun groupContainer(g: GroupItem, tabs: List<TabItem>, innerCardW: Int, forceOpen: Boolean): View {
        val (bgColor, accentColor) = groupColors(g.color)
        val box = LinearLayout(context)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(8), dp(4), dp(8), dp(8))
        box.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = density * 16f
            setColor(bgColor)
            setStroke(max(1, dp(1)), blend(accentColor, bgColor, 0.62f))
        }
        val expanded = forceOpen || !g.collapsed
        val header = LinearLayout(context)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = android.view.Gravity.CENTER_VERTICAL
        header.setPadding(dp(2), 0, 0, 0)
        header.isClickable = true
        val groupPlaying = tabs.any { it.playing }
        header.contentDescription = context.getString(R.string.tabs_group_desc, g.name, g.tabs.size) +
            (if (groupPlaying) ", " + context.getString(R.string.tabs_playing_audio) else "") + ", " +
            context.getString(if (expanded) R.string.tabs_group_expand_state else R.string.tabs_group_collapse_state)
        header.setOnClickListener {
            if (!forceOpen) host.onSwitcherGroupToggle(g.name)
        }
        val bar = View(context)
        bar.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = density * 2f
            setColor(accentColor)
        }
        bar.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val lpBar = LinearLayout.LayoutParams(dp(4), dp(22))
        lpBar.marginEnd = dp(8)
        header.addView(bar, lpBar)
        val nameTv = TextView(context)
        nameTv.text = g.name
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        nameTv.typeface = Typeface.DEFAULT_BOLD
        nameTv.setTextColor(accentColor)
        nameTv.maxLines = 1
        nameTv.ellipsize = TextUtils.TruncateAt.END
        nameTv.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        header.addView(nameTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val countTv = TextView(context)
        countTv.text = context.getString(R.string.tabs_group_count, g.tabs.size)
        countTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        countTv.setTextColor(ensureContrast(accentColor, bgColor, 3.0f))
        countTv.setPadding(dp(6), 0, dp(2), 0)
        countTv.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        header.addView(countTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        if (!forceOpen) {
            val chevron = ImageView(context)
            chevron.setImageResource(R.drawable.ic_arrow_down)
            chevron.imageTintList = ColorStateList.valueOf(accentColor)
            chevron.rotation = if (expanded) 180f else 0f
            chevron.setPadding(dp(8), dp(8), dp(8), dp(8))
            chevron.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            header.addView(chevron, LinearLayout.LayoutParams(dp(36), dp(36)))
        }
        if (groupPlaying) {
            // 0.6 (tabs2): внутри группы (в т.ч. свёрнутой) играет звук.
            val snd = ImageView(context)
            snd.setImageResource(R.drawable.ic_volume_up)
            snd.imageTintList = ColorStateList.valueOf(accentColor)
            snd.setPadding(dp(6), dp(6), dp(6), dp(6))
            snd.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            header.addView(snd, LinearLayout.LayoutParams(dp(30), dp(30)))
        }
        val menuBtn = ImageButton(context)
        menuBtn.setImageResource(R.drawable.ic_dots)
        menuBtn.imageTintList = ColorStateList.valueOf(accentColor)
        menuBtn.background = rippleBg()
        menuBtn.scaleType = ImageView.ScaleType.CENTER_INSIDE
        menuBtn.setPadding(dp(8), dp(8), dp(8), dp(8))
        menuBtn.contentDescription = context.getString(R.string.tabs_group_menu_desc, g.name)
        menuBtn.setOnClickListener { host.onSwitcherGroupMenu(g.name) }
        header.addView(menuBtn, LinearLayout.LayoutParams(dp(36), dp(36)))
        box.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
        if (expanded) {
            val body = LinearLayout(context)
            body.orientation = LinearLayout.VERTICAL
            body.setPadding(0, dp(4), 0, 0)
            addGrid(body, tabs, innerCardW, addNewTile = false, newTilePrivate = false)
            box.addView(body, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        return box
    }

    private fun addTextButton(parent: LinearLayout, label: String, accent: Boolean, onClick: () -> Unit) {
        val tv = TextView(context)
        tv.text = label
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        tv.typeface = Typeface.DEFAULT_BOLD
        tv.gravity = android.view.Gravity.CENTER
        tv.setPadding(dp(18), dp(11), dp(18), dp(11))
        tv.isClickable = true
        tv.isFocusable = true
        if (accent) {
            tv.setTextColor(onAccentText)
            tv.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = density * 20f
                setColor(accentAdjusted)
            }
        } else {
            tv.setTextColor(accentAdjusted)
            tv.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = density * 20f
                setColor(palette.field)
                setStroke(max(1, dp(1)), palette.line)
            }
        }
        tv.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        lp.gravity = android.view.Gravity.CENTER
        lp.topMargin = dp(6)
        parent.addView(tv, lp)
    }

    private fun addEmptyState(parent: LinearLayout, iconRes: Int, title: String, body: String, button: String? = null, onButton: (() -> Unit)? = null) {
        val box = LinearLayout(context)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = android.view.Gravity.CENTER
        box.setPadding(dp(18), dp(48), dp(18), dp(24))
        val icon = ImageView(context)
        icon.setImageResource(iconRes)
        icon.imageTintList = ColorStateList.valueOf(ensureContrast(palette.dim, palette.bg, 3.0f))
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        icon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        box.addView(icon, LinearLayout.LayoutParams(dp(56), dp(56)))
        val titleTv = TextView(context)
        titleTv.text = title
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        titleTv.typeface = Typeface.DEFAULT_BOLD
        titleTv.setTextColor(palette.text)
        titleTv.gravity = android.view.Gravity.CENTER
        titleTv.setPadding(0, dp(14), 0, 0)
        box.addView(titleTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        val bodyTv = TextView(context)
        bodyTv.text = body
        bodyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        bodyTv.setTextColor(palette.dim)
        bodyTv.gravity = android.view.Gravity.CENTER
        bodyTv.setLineSpacing(0f, 1.15f)
        bodyTv.setPadding(0, dp(8), 0, 0)
        box.addView(bodyTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        parent.addView(box, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (button != null && onButton != null) addTextButton(parent, button, accent = true, onClick = onButton)
    }

    private fun rippleBg(): Drawable? {
        val tv = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true) && tv.resourceId != 0) {
            return context.getDrawable(tv.resourceId)
        }
        return null
    }

    private fun matches(item: TabItem, q: String): Boolean =
        item.title.contains(q, ignoreCase = true) || item.url.contains(q, ignoreCase = true)

    /** Возвращает (фон группы, контрастный акцент, базовый цвет). */
    private fun groupColors(idx: Int): Pair<Int, Int> {
        val base = GROUP_COLORS[idx.coerceIn(0, GROUP_COLORS.lastIndex)]
        val bg = blend(base, palette.surface, if (luminance(palette.bg) < 0.5f) 0.82f else 0.86f)
        return Pair(bg, ensureContrast(base, bg, 4.5f))
    }

    private fun groupDotColor(idx: Int): Int {
        val base = GROUP_COLORS[idx.coerceIn(0, GROUP_COLORS.lastIndex)]
        return ensureContrast(base, palette.surface, 3.0f)
    }

    private fun previewHeight(cardW: Int): Int = (cardW * 0.6f).toInt()

    private fun dp(v: Int): Int = (v * density).toInt()
}
