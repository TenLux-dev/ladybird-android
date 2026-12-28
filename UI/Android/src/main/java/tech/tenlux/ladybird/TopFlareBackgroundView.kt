package tech.tenlux.ladybird

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * 0.5.10: фон верхней шторки pull-to-refresh — «язык» сверху с акцентной обводкой
 * и тонкой линией-акцентом у нижнего края. Портировано из TopFlareBackgroundView.java.
 */
class TopFlareBackgroundView @JvmOverloads constructor(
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
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val bottomLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 1.5f
        strokeCap = Paint.Cap.ROUND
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
        val startY = bottom - bulge
        val span = 2f * bulge
        val arcTop = bottom - span
        fillPath.moveTo(inset, startY)
        fillPath.arcTo(RectF(inset, arcTop, inset + span, bottom), 180f, -90f, false)
        val right = w - inset
        fillPath.lineTo(right - bulge, bottom)
        fillPath.arcTo(RectF(right - span, arcTop, right, bottom), 90f, -90f, false)
        fillPath.lineTo(right, inset)
        val rightEdge = w - stroke
        val arcTop2 = inset - corner
        val arcBottom2 = inset + corner
        fillPath.arcTo(RectF(rightEdge - corner, arcTop2, rightEdge + corner, arcBottom2), 180f, 90f, false)
        fillPath.lineTo(stroke, stroke)
        fillPath.arcTo(RectF(stroke - corner, arcTop2, stroke + corner, arcBottom2), 270f, 90f, false)
        fillPath.lineTo(inset, startY)
        fillPath.close()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        fillPaint.color = style.pill
        outlinePaint.color = style.accentAdjusted
        bottomLinePaint.color = style.accentAdjusted
        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(fillPath, outlinePaint)
        val d = density
        val lineY = height - 1f * d - 1.4f * d
        val lineStart = 13f * d + 11f * d + 5f * d
        if (width > 2f * lineStart) {
            canvas.drawLine(lineStart, lineY, width - lineStart, lineY, bottomLinePaint)
        }
    }
}
