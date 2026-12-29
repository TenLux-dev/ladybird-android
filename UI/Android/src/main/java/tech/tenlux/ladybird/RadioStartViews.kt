/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * 0.6 «Эфир» как модуль стартовой: маленькие Canvas-вью для карточки радио.
 *  - RadioTileArtView — «обложка канала»: зелёный градиент, диагональные штрихи, кольцо с точкой (золото в Бархате,
 *    лайм в Бумаге, акцент темы в остальных скинах);
 *  - RadioEqView — золотые/зелёные «полосы эквалайзера»; phase сдвигает рисунок, пока радио играет.
 */
class RadioTileArtView(context: Context, private val hi: Int, private val lo: Int, private val ring: Int) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stripe = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val u = resources.displayMetrics.density
        val r = min(w, h) * 0.24f
        rect.set(0f, 0f, w, h)
        fill.shader = LinearGradient(0f, 0f, w, h, hi, lo, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, r, r, fill)
        // лёгкие диагональные штрихи (как на макете «канала»), не выходя за скругление
        val save = canvas.save()
        val clip = android.graphics.Path()
        clip.addRoundRect(rect, r, r, android.graphics.Path.Direction.CW)
        canvas.clipPath(clip)
        stripe.strokeWidth = max(1f * u, w * 0.035f)
        stripe.color = (ring and 0x00FFFFFF) or (0x22 shl 24)
        var x = -h
        while (x < w + h) {
            canvas.drawLine(x, h, x + h, 0f, stripe)
            x += w * 0.26f
        }
        canvas.restoreToCount(save)
        val cx = w / 2f
        val cy = h / 2f
        ringPaint.strokeWidth = max(1.6f * u, w * 0.055f)
        ringPaint.color = ring
        canvas.drawCircle(cx, cy, w * 0.235f, ringPaint)
        dotPaint.color = ring
        canvas.drawCircle(cx, cy, w * 0.095f, dotPaint)
    }
}

/** Мини-эквалайзер: 9 столбиков с «живым» сдвигом рисунка (phase). */
class RadioEqView(context: Context, private val color: Int) : View(context) {
    var phase: Int = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val base = floatArrayOf(0.34f, 0.62f, 0.95f, 0.52f, 0.78f, 0.44f, 0.88f, 0.58f, 0.30f)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val n = base.size
        val gap = w * 0.06f
        val bw = (w - gap * (n - 1)) / n
        paint.color = color
        for (i in 0 until n) {
            val v = base[(i + phase) % n]
            val bh = max(h * 0.22f, h * v)
            val left = i * (bw + gap)
            rect.set(left, (h - bh) / 2f, left + bw, (h + bh) / 2f)
            canvas.drawRoundRect(rect, bw / 2f, bw / 2f, paint)
        }
    }
}
