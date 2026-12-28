package tech.tenlux.ladybird

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * 0.5.10: верхняя шторка pull-to-refresh (TopPtrDrawer) — «язык» с акцентной обводкой,
 * спиннер и подпись «Обновление…». Портировано из TopPtrDrawer.java.
 */
class TopPtrDrawer(context: Context) : FrameLayout(context) {
    private val density: Float = resources.displayMetrics.density
    val fullHeightPx: Int = (57f * density).toInt()
    private val backgroundView: TopFlareBackgroundView = TopFlareBackgroundView(context, null)
    private val spinner: ProgressBar = ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
        tag = "ptr_spinner"
        isIndeterminate = true
        visibility = View.GONE
    }
    private val label: TextView = TextView(context).apply {
        tag = "ptr_label"
        text = context.getString(R.string.ptr_refreshing)
        textSize = 14f
        visibility = View.VISIBLE
        maxLines = 1
    }
    private var refreshing: Boolean = false

    init {
        tag = "ptr_top_drawer"
        isClickable = false
        isFocusable = false
        isEnabled = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        clipChildren = true
        addView(backgroundView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(spinner, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = (density * 8f).toInt()
            })
            addView(label, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        visibility = View.GONE
        translationY = -fullHeightPx.toFloat()
    }

    fun applyTheme() {
        val style = TrayStyleE.style(context)
        backgroundView.style = style
        label.setTextColor(ThemeHelper.palette(context).text)
        spinner.indeterminateTintList = ColorStateList.valueOf(style.accentAdjusted)
        label.text = context.getString(R.string.ptr_refreshing)
    }

    private fun setBusy(busy: Boolean) {
        refreshing = busy
        spinner.visibility = if (busy) View.VISIBLE else View.GONE
        label.visibility = View.VISIBLE
    }

    fun showPull(pullPx: Float, thresholdPx: Float) {
        if (parent == null) return
        val fraction = if (thresholdPx > 0f) (pullPx / thresholdPx).coerceIn(0f, 1f) else 0f
        animate().cancel()
        visibility = View.VISIBLE
        translationY = fullHeightPx * fraction - fullHeightPx
        alpha = 0.65f * fraction + 0.35f
        label.alpha = fraction
        setBusy(false)
    }

    fun showRefreshing() {
        if (parent == null) return
        animate().cancel()
        visibility = View.VISIBLE
        translationY = 0f
        alpha = 1f
        label.alpha = 1f
        setBusy(true)
    }

    fun hide(animate: Boolean) {
        animate().cancel()
        if (animate && visibility == View.VISIBLE && ValueAnimator.areAnimatorsEnabled()) {
            animate().translationY(-fullHeightPx.toFloat()).alpha(0.85f).setDuration(220L)
                .withEndAction { finishHide() }.start()
            return
        }
        finishHide()
    }

    private fun finishHide() {
        visibility = View.GONE
        translationY = -fullHeightPx.toFloat()
        alpha = 1f
        setBusy(false)
    }
}
