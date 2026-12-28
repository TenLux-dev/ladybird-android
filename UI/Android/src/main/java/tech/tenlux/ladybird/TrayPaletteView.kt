package tech.tenlux.ladybird

import android.content.ClipData
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * 0.5.10: палитра действий для настройки трея (12 действий = 3×4, внизу «Убрать»).
 * Тап по действию выбирает его, затем тап по слоту назначает; иконку можно перетащить на слот.
 * Портировано из TrayPaletteView.java.
 */
class TrayPaletteView(context: Context) : FrameLayout(context) {

    var onTileTap: ((String) -> Unit)? = null
    var onDismiss: (() -> Unit)? = null

    private val palette: ThemeHelper.Palette = ThemeHelper.palette(context)
    private val density: Float = resources.displayMetrics.density
    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private val tiles = HashMap<String, TileHolder>()
    private var selectedAction: String? = null

    private class TileHolder(val tile: LinearLayout, val circle: ImageView, val label: TextView)

    init {
        setBackgroundColor(0x99000000.toInt())
        isClickable = true
        isFocusable = true
        setOnClickListener { onDismiss?.invoke() }

        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            elevation = dp(14).toFloat()
            setPadding(dp(14), dp(16), dp(14), dp(14))
            isClickable = true
            setOnClickListener { /* клик по самой палитре не закрывает её */ }
        }

        val title = TextView(context).apply {
            text = context.getString(R.string.tray_palette_title)
            setTextColor(palette.text)
            setTextSize(2, 18f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        sheet.addView(title)

        val hint = TextView(context).apply {
            text = context.getString(R.string.tray_palette_hint)
            setTextColor(palette.dim)
            setTextSize(2, 12f)
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            }
        }
        sheet.addView(hint)

        val actions = BrowserPrefs.TRAY_ACTIONS.filter { it != BrowserPrefs.TRAY_ACTION_NONE } + BrowserPrefs.TRAY_ACTION_NONE
        val grid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            }
        }
        for (r in 0 until 3) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    if (r > 0) topMargin = dp(8)
                }
            }
            for (c in 0 until 4) {
                val action = actions.getOrNull(r * 4 + c) ?: BrowserPrefs.TRAY_ACTION_NONE
                row.addView(buildTile(action), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            grid.addView(row)
        }
        sheet.addView(grid)

        addView(sheet, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            leftMargin = dp(18)
            rightMargin = dp(18)
        })
    }

    fun setSelected(action: String?) {
        selectedAction = action
        for ((key, holder) in tiles) {
            val selected = key == action
            holder.circle.background = circleBackground(selected)
            holder.circle.imageTintList = ColorStateList.valueOf(if (selected) palette.accent else palette.text)
            holder.label.setTextColor(if (selected) palette.accent else palette.dim)
        }
    }

    private fun buildTile(action: String): View {
        val label = TrayActions.paletteLabel(context, action)
        val iconRes = if (action == BrowserPrefs.TRAY_ACTION_NONE) R.drawable.ic_close else TrayActions.iconRes(action)
        val circle = ImageView(context).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(palette.text)
            background = circleBackground(false)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = null
            isClickable = false
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
        }
        val text = TextView(context).apply {
            text = label
            setTextColor(palette.dim)
            setTextSize(2, 10.5f)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
            }
        }
        val tile = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(2), dp(4), dp(2), dp(4))
            contentDescription = label
            isClickable = true
            isFocusable = true
            addView(circle)
            addView(text)
            setOnClickListener { onTileTap?.invoke(action) }
            setOnTouchListener(TileTouchListener(tile = this, icon = circle, action = action))
        }
        tiles[action] = TileHolder(tile, circle, text)
        return tile
    }

    private inner class TileTouchListener(
        private val tile: LinearLayout,
        private val icon: ImageView,
        private val action: String,
    ) : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var dragging = false

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    dragging = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && (abs(event.rawX - downX) > touchSlop || abs(event.rawY - downY) > touchSlop)) {
                        dragging = true
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        val started = tile.startDragAndDrop(
                            ClipData.newPlainText(ActionsTrayView.DRAG_LABEL, action),
                            View.DragShadowBuilder(icon),
                            action,
                            0,
                        )
                        Log.i("LadybirdTray", "palette drag start action=$action started=$started")
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) v.performClick()
                    return true
                }
            }
            return true
        }
    }

    private fun circleBackground(selected: Boolean): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (selected) palette.accentSoft else palette.field)
        if (selected) setStroke(dp(2), palette.accent)
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
