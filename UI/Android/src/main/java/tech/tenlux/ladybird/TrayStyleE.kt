package tech.tenlux.ladybird

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageButton
import android.widget.ImageView
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 0.5.10: палитра/стиль нижнего трея (TrayStyleE) — цвета пилюли, активной плитки,
 * ручки-шеврона и контрастный акцент. Портировано из APK 0.5.10.
 */
object TrayStyleE {
    data class Style(
        val mode: String,
        val pill: Int,
        val pillBorder: Int,
        val activeFill: Int,
        val activeLine: Int,
        val inactive: Int,
        val handleBg: Int,
        val handleBorder: Int,
        val accentRaw: Int,
        val accentAdjusted: Int,
        val contrast: Double,
    )

    private const val MODE_LIGHT = "light"
    private const val MODE_AMOLED = "amoled"
    private const val MODE_VELVET = "velvet"

    private fun channelLuminance(c: Int): Double {
        val d = c / 255.0
        return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
    }

    fun relativeLuminance(color: Int): Double =
        channelLuminance((color shr 16) and 255) * 0.2126 +
            channelLuminance((color shr 8) and 255) * 0.7152 +
            channelLuminance(color and 255) * 0.0722

    fun contrastRatio(a: Int, b: Int): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (max(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun mixChannel(from: Int, to: Int, t: Float, shift: Int): Int {
        val a = (from shr shift) and 255
        val b = (to shr shift) and 255
        return (a + (b - a) * t).roundToInt().coerceIn(0, 255)
    }

    private fun mix(from: Int, to: Int, t: Float): Int =
        (mixChannel(from, to, t, 16) shl 16) or 0xFF000000.toInt() or
            (mixChannel(from, to, t, 8) shl 8) or mixChannel(from, to, t, 0)

    fun ensureContrast(fg: Int, bg: Int, minRatio: Float = 4.5f): Int {
        val opaque = fg or 0xFF000000.toInt()
        if (contrastRatio(opaque, bg) >= minRatio) return opaque
        val target = if (relativeLuminance(bg) <= 0.35) -1 else 0xFF000000.toInt()
        for (i in 1 until 41) {
            val mixed = mix(opaque, target, i / 40f)
            if (contrastRatio(mixed, bg) >= minRatio) return mixed
        }
        return target
    }

    fun style(context: Context): Style {
        val mode = ThemeHelper.effectiveMode(context)
        val accent = ThemeHelper.palette(context).accent or 0xFF000000.toInt()
        val pill: Int
        val pillBorder: Int
        val activeFill: Int
        val activeLine: Int
        val inactive: Int
        val handleBg: Int
        val handleBorder: Int
        when (mode) {
            ThemeHelper.MODE_VELVET -> {
                // «Бархат»: винные плитки, золотой акцент.
                pill = 0xFF2C151C.toInt()
                pillBorder = 0xFF3D222B.toInt()
                activeFill = 0xFF3D222B.toInt()
                activeLine = 0xFFC7984B.toInt()
                inactive = 0xFFD0B3AE.toInt()
                handleBg = 0xFF2C151C.toInt()
                handleBorder = 0xFFC7984B.toInt()
            }
            MODE_LIGHT, ThemeHelper.MODE_SAILOR_PAPER, ThemeHelper.MODE_NEU_PAPER -> {
                pill = 0xFFF4F6FA.toInt()
                pillBorder = 0xFFE8EDF5.toInt()
                activeFill = 0xFFDCE3EE.toInt()
                activeLine = 0xFFDCE3EE.toInt()
                inactive = 0xFF63708A.toInt()
                handleBg = 0xFFF8FAFD.toInt()
                handleBorder = 0xFFB4BECD.toInt()
            }
            MODE_AMOLED -> {
                pill = 0xFF090A0C.toInt()
                pillBorder = 0xFF22262C.toInt()
                activeFill = 0xFF1B1E23.toInt()
                activeLine = 0xFF343942.toInt()
                inactive = 0xFF8A92A0.toInt()
                handleBg = 0xFF14161A.toInt()
                handleBorder = 0xFF404650.toInt()
            }
            else -> {
                pill = 0xFF191B1F.toInt()
                pillBorder = 0xFF24282F.toInt()
                activeFill = 0xFF30343C.toInt()
                activeLine = 0xFF424852.toInt()
                inactive = 0xFF96A0AA.toInt()
                handleBg = 0xFF21242A.toInt()
                handleBorder = 0xFF464C56.toInt()
            }
        }
        val adjusted = ensureContrast(accent, activeFill, 4.5f)
        return Style(
            mode, pill, pillBorder, activeFill, activeLine, inactive, handleBg, handleBorder,
            accent, adjusted, contrastRatio(adjusted, activeFill),
        )
    }

    fun applyHandle(handle: ImageButton, style: Style = style(handle.context)) {
        val density = handle.resources.displayMetrics.density
        val lp = handle.layoutParams
        val w = if (lp != null && lp.width > 0) lp.width else (density * 48f).toInt()
        val h = if (lp != null && lp.height > 0) lp.height else (density * 48f).toInt()
        val insetX = max(0, (w - (31f * density).toInt()) / 2)
        val insetY = max(0, (h - (15f * density).toInt()) / 2)
        val radius = 7.3f * density
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(style.handleBg)
            setStroke(max(1, (1f * density).toInt()), style.handleBorder)
        }
        handle.background = InsetDrawable(bg, insetX, insetY, insetX, insetY)
        val content = (11f * density).toInt()
        val padX = max(0, (w - content) / 2)
        val padY = max(0, (h - content) / 2)
        handle.setPadding(padX, padY, padX, padY)
        handle.scaleType = ImageView.ScaleType.FIT_CENTER
        handle.elevation = density * 4f
        handle.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(insetX, insetY, view.width - insetX, view.height - insetY, radius)
            }
        }
        handle.imageTintList = ColorStateList.valueOf(style.accentAdjusted)
    }
}
