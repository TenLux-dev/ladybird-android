package tech.tenlux.ladybird

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * 0.5.10: фон трея — скруглённая «пилюля» с тонкой акцентной обводкой.
 * Путь повторяет TrayBackgroundView.java из APK 0.5.10 (13dp радиус, 11dp выступ).
 */
class TrayBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    var style: TrayStyleE.Style = TrayStyleE.style(context)
        set(value) {
            field = value
            invalidate()
        }

    private val density: Float = resources.displayMetrics.density
    private val fillPath = Path()
    private val accentPath = Path()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 2f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    constructor(context: Context, style: TrayStyleE.Style) : this(context, null as AttributeSet?) {
        this.style = style
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildPaths(w.toFloat(), h.toFloat())
    }

    private fun rebuildPaths(w: Float, h: Float) {
        val d = density
        val stroke = 1f * d
        val inset = 13f * d
        val bulge = 11f * d
        val corner = inset - stroke
        val bottom = h - stroke
        fillPath.reset()
        val startY = stroke + bulge
        fillPath.moveTo(inset, startY)
        val span = 2f * bulge
        val arcBottom = stroke + span
        fillPath.arcTo(RectF(inset, stroke, inset + span, arcBottom), 180f, 90f, false)
        val right = w - inset
        fillPath.lineTo(right - bulge, stroke)
        fillPath.arcTo(RectF(right - span, stroke, right, arcBottom), 270f, 90f, false)
        val lower = h - inset
        fillPath.lineTo(right, lower)
        val rightEdge = w - stroke
        val arcTop = lower - corner
        val arcBottom2 = lower + corner
        fillPath.arcTo(RectF(rightEdge - corner, arcTop, rightEdge + corner, arcBottom2), 180f, -90f, false)
        fillPath.lineTo(stroke, bottom)
        fillPath.arcTo(RectF(stroke - corner, arcTop, stroke + corner, arcBottom2), 90f, -90f, false)
        fillPath.lineTo(inset, startY)
        fillPath.close()
        accentPath.reset()
        accentPath.set(fillPath)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        fillPaint.color = style.pill
        accentPaint.color = style.accentAdjusted
        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(accentPath, accentPaint)
    }
}
