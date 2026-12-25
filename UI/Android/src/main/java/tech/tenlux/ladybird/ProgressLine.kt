/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * Полоса загрузки в стиле Lucent.
 *
 * Пока движок не сообщил, сколько запросов страницы уже готово, по полосе плавно
 * едет акцентный сегмент. Как только приходит реальный прогресс — полоса растёт
 * от левого края, а в конце плавно гаснет.
 */
class ProgressLine @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeHelper.palette(context).accent
    }

    private var phase = 0f
    private var running = false
    private var determinate: Float? = null
    private var displayed = 0f

    private val slidingAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100L
        interpolator = LinearInterpolator()
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    private var growAnimator: ValueAnimator? = null

    fun startLoading() {
        if (running)
            return
        running = true
        determinate = null
        displayed = 0f
        animate().alpha(1f).setDuration(120L).start()
        slidingAnimator.start()
        invalidate()
    }

    /** Реальный прогресс: 0f — только начали, 1f — всё загрузилось. */
    fun setProgress(fraction: Float) {
        if (!running)
            return
        val target = fraction.coerceIn(0.04f, 0.97f)
        val current = determinate ?: 0.02f
        if (target <= current)
            return
        determinate = target
        slidingAnimator.cancel()
        growAnimator?.cancel()
        growAnimator = ValueAnimator.ofFloat(displayed, target).apply {
            duration = 280L
            interpolator = LinearInterpolator()
            addUpdateListener {
                displayed = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun finishLoading() {
        if (!running)
            return
        running = false
        slidingAnimator.cancel()
        growAnimator?.cancel()
        determinate = 1f
        displayed = 1f
        invalidate()
        animate().alpha(0f).setDuration(240L).setStartDelay(140L).start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val barHeight = height.toFloat().coerceAtLeast(1f)
        val radius = barHeight / 2f

        val progress = determinate
        if (progress != null) {
            val width = width * displayed.coerceIn(0f, 1f)
            if (width <= 0f)
                return
            canvas.drawRoundRect(0f, 0f, width, barHeight, radius, radius, paint)
            return
        }

        if (!running)
            return
        val segment = width * 0.32f
        val offset = -segment + (width + segment) * phase
        canvas.drawRoundRect(offset, 0f, offset + segment, barHeight, radius, radius, paint)
    }

    override fun onDetachedFromWindow() {
        slidingAnimator.cancel()
        growAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
