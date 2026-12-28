package tech.tenlux.ladybird

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.AttributeSet
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * 0.5.10: нижний трей действий — 4 слота + кнопка «настроить», с перетаскиванием
 * действий из палитры (TrayPaletteView). Портировано из ActionsTrayView.java.
 */
class ActionsTrayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    companion object {
        const val DRAG_LABEL = "tray_action"
    }

    var onSlotTap: ((Int, String) -> Unit)? = null
    var onAssign: ((Int, String) -> Unit)? = null
    var onSettingsTap: (() -> Unit)? = null

    private val density: Float = resources.displayMetrics.density
    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private val style: TrayStyleE.Style = TrayStyleE.style(context)
    private val segments = ArrayList<Segment>()
    private val row: LinearLayout
    private var editing: Boolean = false
    private var pressedIndex: Int = -1
    private var dropTargetIndex: Int = -1

    private class Segment(
        val index: Int,
        val action: String,
        val view: FrameLayout,
        val backing: View,
        val glowWide: ImageView,
        val glowTight: ImageView,
        val icon: ImageView,
        var enabled: Boolean = true,
        var isSettings: Boolean = false,
    )

    init {
        setClipChildren(false)
        setClipToPadding(false)
        isClickable = true
        addView(TrayBackgroundView(context, style), FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(18), 0, dp(18), 0)
        }
        addView(row, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    fun setSlots(actions: List<String>) {
        row.removeAllViews()
        segments.clear()
        for (i in 0 until 4) {
            val action = actions.getOrNull(i) ?: BrowserPrefs.TRAY_ACTION_NONE
            val segment = buildSegment(i, action, false)
            segments.add(segment)
            row.addView(segment.view, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        val settings = buildSegment(4, BrowserPrefs.TRAY_ACTION_NONE, true)
        segments.add(settings)
        row.addView(settings.view, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        for (segment in segments) {
            if (!segment.isSettings) {
                segment.view.isEnabled = segment.enabled || editing
                segment.view.isClickable = segment.enabled || editing
            }
        }
        applyStates()
    }

    fun setSlotEnabled(index: Int, enabled: Boolean) {
        val segment = segments.getOrNull(index) ?: return
        if (segment.isSettings || segment.action == BrowserPrefs.TRAY_ACTION_NONE) return
        segment.enabled = enabled
        segment.view.isEnabled = enabled || editing
        segment.view.isClickable = enabled || editing
        applyStates()
    }

    fun setEditing(editing: Boolean) {
        this.editing = editing
        for (segment in segments) {
            if (!segment.isSettings) {
                segment.view.isEnabled = segment.enabled || editing
                segment.view.isClickable = segment.enabled || editing
            }
        }
        applyStates()
    }

    fun setSlotHighlight(index: Int, active: Boolean) {
        if (active) dropTargetIndex = index
        else if (dropTargetIndex == index) dropTargetIndex = -1
        applyStates()
    }

    private fun buildSegment(index: Int, action: String, settings: Boolean): Segment {
        val empty = !settings && action == BrowserPrefs.TRAY_ACTION_NONE
        val label = when {
            settings -> context.getString(R.string.tray_settings_button)
            empty -> context.getString(R.string.tray_empty_slot_description, index + 1)
            else -> TrayActions.label(context, action)
        }
        val iconRes = when {
            settings -> R.drawable.ic_settings
            empty -> R.drawable.ic_plus
            else -> TrayActions.iconRes(action)
        }

        val backing = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = density * 17f
                setColor(style.activeFill)
            }
            visibility = View.INVISIBLE
            layoutParams = FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(34), Gravity.CENTER).apply {
                leftMargin = dp(4)
                rightMargin = dp(4)
            }
        }
        val glowWide = glowView(iconRes, 10f)
        val glowTight = glowView(iconRes, 3f)
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(style.inactive)
            layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
            contentDescription = null
            isClickable = false
            isFocusable = false
        }
        val tile = FrameLayout(context).apply {
            clipChildren = false
            isClickable = true
            isFocusable = true
            contentDescription = label
            addView(backing)
            addView(glowWide)
            addView(glowTight)
            addView(icon)
        }
        val segment = Segment(index, if (empty) BrowserPrefs.TRAY_ACTION_NONE else action, tile, backing, glowWide, glowTight, icon)
        segment.isSettings = settings
        tile.setOnClickListener {
            if (settings) {
                onSettingsTap?.invoke()
            } else if (editing || segment.enabled) {
                onSlotTap?.invoke(index, segment.action)
            }
        }
        tile.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressedIndex = index
                    applyStates()
                    false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (pressedIndex == index) {
                        pressedIndex = -1
                        applyStates()
                    }
                    false
                }
                else -> false
            }
        }
        if (!settings) attachDropTarget(tile, index)
        return segment
    }

    private fun glowView(iconRes: Int, blurDp: Float): ImageView = ImageView(context).apply {
        setImageResource(iconRes)
        imageTintList = ColorStateList.valueOf(style.accentRaw)
        scaleType = ImageView.ScaleType.FIT_CENTER
        alpha = 0f
        layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                setRenderEffect(RenderEffect.createBlurEffect(blurDp * density, blurDp * density, Shader.TileMode.CLAMP))
            } catch (_: Throwable) {
                // На некоторых GPU/эмуляторах RenderEffect недоступен — свечение просто без blur.
            }
        }
    }

    private fun applyStates() {
        for (segment in segments) {
            val highlighted = segment.index == pressedIndex || segment.index == dropTargetIndex ||
                (segment.isSettings && editing)
            segment.backing.visibility = if (highlighted) View.VISIBLE else View.INVISIBLE
            segment.glowWide.alpha = if (highlighted) 0.55f else 0f
            segment.glowTight.alpha = if (highlighted) 0.5f else 0f
            segment.icon.imageTintList = ColorStateList.valueOf(if (highlighted) style.accentAdjusted else style.inactive)
            val full = segment.isSettings || segment.action == BrowserPrefs.TRAY_ACTION_NONE || segment.enabled || editing
            segment.icon.alpha = if (full) 1f else 0.35f
            segment.view.alpha = 1f
            val scaled = if (segment.index == dropTargetIndex) 1.06f else 1f
            segment.view.scaleX = scaled
            segment.view.scaleY = scaled
        }
    }

    private fun attachDropTarget(view: View, index: Int) {
        view.setOnDragListener { _, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> {
                    val desc: ClipDescription? = event.clipDescription
                    desc?.label == DRAG_LABEL
                }
                DragEvent.ACTION_DRAG_ENTERED -> {
                    setSlotHighlight(index, true)
                    true
                }
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
                    setSlotHighlight(index, false)
                    true
                }
                DragEvent.ACTION_DROP -> {
                    val text = event.clipData?.getItemAt(0)?.text?.toString()
                    setSlotHighlight(index, false)
                    if (text != null) onAssign?.invoke(index, text)
                    true
                }
                else -> true
            }
        }
    }
}
