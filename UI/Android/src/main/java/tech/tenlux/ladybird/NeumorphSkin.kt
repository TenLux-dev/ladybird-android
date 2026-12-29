/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * 0.6 «Бархат» (Neumorphism Dark, Bordeaux/Velvet) + Neumorphism Light (Paper).
 *
 * Неоморфный скин стартовой: объём дают две мягкие тени (светлая сверху-слева, тёмная снизу-справа) и
 * градиент карточки — без жёстких рамок. Поиск — «вдавленный» (внутренние тени). Цвета берутся из
 * ThemeHelper.Palette (bgHi/bgLo, cardHi/cardLo, shadowHi/shadowLo, field, hairline, edge).
 * Все Drawable рисуются кодом, без ресурсов и без blur — несколько полупрозрачных скруглённых слоёв
 * дают мягкий ореол; на 120 Гц это дешёвые drawRoundRect.
 */
object NeumorphSkin {
    fun card(density: Float, pal: ThemeHelper.Palette, radiusDp: Float = 18f, edge: Int? = null, small: Boolean = false): Drawable =
        CardDrawable(density, pal, radiusDp, edge, small)

    fun inset(density: Float, pal: ThemeHelper.Palette, radiusDp: Float = 16f): Drawable =
        InsetDrawable(density, pal, radiusDp)

    fun backdrop(pal: ThemeHelper.Palette): Drawable = BackdropDrawable(pal)
}

/** Фон темы: вертикальный градиент bgHi → bgLo + мягкое световое пятно сверху (неоморфный «источник света»). */
private class BackdropDrawable(private val pal: ThemeHelper.Palette) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowUse = Color.argb(if (pal.dark) 0x1C else 0x50, Color.red(pal.shadowHi), Color.green(pal.shadowHi), Color.blue(pal.shadowHi))

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        fill.shader = LinearGradient(b.left.toFloat(), b.top.toFloat(), b.left.toFloat(), b.bottom.toFloat(), pal.bgHi, pal.bgLo, Shader.TileMode.CLAMP)
        canvas.drawRect(b, fill)
        glow.shader = RadialGradient(
            b.left + w * 0.5f, b.top + h * 0.06f, kotlin.math.max(w, h) * 0.62f,
            glowUse, Color.argb(0, Color.red(pal.shadowHi), Color.green(pal.shadowHi), Color.blue(pal.shadowHi)),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(b, glow)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * Неоморфная карточка: две мягкие тени + градиент cardHi→cardLo + тонкий hairline (или явный edge —
 * акцентная рамка в edit-mode). Тени рисуются внутри bounds (inset), чтобы не обрезались RecyclerView.
 */
private class CardDrawable(
    private val density: Float,
    private val pal: ThemeHelper.Palette,
    private val radiusDp: Float,
    private val edge: Int?,
    private val small: Boolean,
) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val u = density
        val b = bounds
        val m = if (small) 3f * u else 5f * u
        rect.set(b.left + m, b.top + m, b.right - m, b.bottom - m)
        val r = radiusDp * u
        // highlight top-left
        softShadow(canvas, rect, r, pal.shadowHi, -1.6f * u, -2.2f * u, (if (small) 3.2f else 5.0f) * u, if (pal.dark) 0.62f else 0.85f, if (small) 4 else 6)
        // dark shadow bottom-right
        softShadow(canvas, rect, r, pal.shadowLo, 2.0f * u, 3.0f * u, (if (small) 3.2f else 5.2f) * u, if (pal.dark) 0.55f else 0.55f, if (small) 4 else 6)
        // body gradient
        fill.shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom, pal.cardHi, pal.cardLo, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, r, r, fill)
        // subtle hairline for definition ("no hard edges")
        line.strokeWidth = 1f * u
        line.color = Color.argb(if (pal.dark) 46 else 40, Color.red(pal.hairline), Color.green(pal.hairline), Color.blue(pal.hairline))
        canvas.drawRoundRect(rect, r, r, line)
        if (edge != null) {
            line.strokeWidth = 1.4f * u
            line.color = edge
            canvas.drawRoundRect(rect, r, r, line)
        }
    }

    private fun softShadow(canvas: Canvas, base: RectF, r: Float, color: Int, dx: Float, dy: Float, spread: Float, alphaMax: Float, steps: Int) {
        val cr = Color.red(color); val cg = Color.green(color); val cb = Color.blue(color)
        for (i in steps downTo 1) {
            val grow = spread * i / steps
            val t = i.toFloat() / (steps + 1)
            val a = (alphaMax * (1f - t) * (1f - t) * 1.8f).coerceIn(0f, 1f)
            shadow.color = Color.argb((255 * a).toInt().coerceIn(0, 255), cr, cg, cb)
            canvas.drawRoundRect(base.left + dx - grow, base.top + dy - grow, base.right + dx + grow, base.bottom + dy + grow, r + grow, r + grow, shadow)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Вдавленное поле (поиск): тёмный градиент + внутренняя тень сверху + мягкий блик снизу. */
private class InsetDrawable(
    private val density: Float,
    private val pal: ThemeHelper.Palette,
    private val radiusDp: Float,
) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val topShadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomLight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val u = density
        val b = bounds
        val m = 3f * u
        rect.set(b.left + m, b.top + m, b.right - m, b.bottom - m)
        val r = radiusDp * u
        fill.shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom, pal.field, pal.cardLo, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, r, r, fill)
        val save = canvas.save()
        val clip = android.graphics.Path()
        clip.addRoundRect(rect, r, r, android.graphics.Path.Direction.CW)
        canvas.clipPath(clip)
        val ih = 7f * u
        topShadow.shader = LinearGradient(0f, rect.top, 0f, rect.top + ih,
            Color.argb(if (pal.dark) 150 else 70, Color.red(pal.shadowLo), Color.green(pal.shadowLo), Color.blue(pal.shadowLo)), pal.cardLo and 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(rect.left, rect.top, rect.right, rect.top + ih, topShadow)
        bottomLight.shader = LinearGradient(0f, rect.bottom - 4f * u, 0f, rect.bottom,
            pal.cardLo and 0x00FFFFFF, Color.argb(if (pal.dark) 70 else 110, Color.red(pal.shadowHi), Color.green(pal.shadowHi), Color.blue(pal.shadowHi)), Shader.TileMode.CLAMP)
        canvas.drawRect(rect.left, rect.bottom - 4f * u, rect.right, rect.bottom, bottomLight)
        canvas.restoreToCount(save)
        line.strokeWidth = 1f * u
        line.color = Color.argb(if (pal.dark) 56 else 52, Color.red(pal.hairline), Color.green(pal.hairline), Color.blue(pal.hairline))
        canvas.drawRoundRect(rect, r, r, line)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
