package tech.tenlux.ladybird

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.util.TypedValue

/**
 * Тема интерфейса: системная, всегда светлая, всегда тёмная или AMOLED.
 *
 * Цвета выбираются здесь, а не ночными ресурсами: наши экраны строятся кодом, и Activity
 * не всегда получает переопределённую конфигурацию до первого layout. Явный выбор цвета
 * одинаково работает на всех экранах.
 *
 * Акцент — глобальная настройка, отдельная от темы: выбранный пользователем цвет (пресет или
 * свой) хранится в prefs и применяется во всех темах, включая светлую. «Авто (по теме)»
 * возвращает дефолтный акцент текущей темы.
 */
object ThemeHelper {
    private const val PREFS = "theme"
    private const val KEY_MODE = "mode"
    private const val KEY_ACCENT = "accent"
    private const val KEY_REVISION = "revision"

    const val MODE_SYSTEM = "system"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"
    const val MODE_AMOLED = "amoled"
    const val MODE_SAILOR_DARK = "sailor_dark"
    const val MODE_SAILOR_PAPER = "sailor_paper"
    /** 0.6 «Бархат» — Neumorphism Dark, Bordeaux (вино + золото). */
    const val MODE_VELVET = "velvet"
    /** 0.6 Neumorphism Light (Paper) — светлая бумага с мягкими тенями. */
    const val MODE_NEU_PAPER = "neu_paper"

    const val ACCENT_AUTO = 0
    const val ACCENT_CYAN = 0xFF35C2E8.toInt()
    const val ACCENT_BLUE = 0xFF3F88E4.toInt()
    const val ACCENT_VIOLET = 0xFFA78BFA.toInt()
    const val ACCENT_GREEN = 0xFF48D17A.toInt()
    const val ACCENT_AMBER = 0xFFF5B942.toInt()
    const val ACCENT_ROSE = 0xFFF472B6.toInt()
    const val ACCENT_CORAL = 0xFFE8564B.toInt()

    /** «Авто (по теме)» (нет выбора) или конкретный цвет. */
    fun accent(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_ACCENT, ACCENT_AUTO)

    fun setAccent(context: Context, color: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_ACCENT, color).apply()
        bumpRevision(context)
    }

    fun mode(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, MODE_SYSTEM) ?: MODE_SYSTEM

    /**
     * Ревизия темы: увеличивается при смене темы или акцента. Активности запоминают ревизию при
     * создании и в onResume пересоздаются, если она изменилась: иначе браузер, открытый до похода в
     * настройки, оставался бы в старой теме (XML-атрибуты и палитра — от старой).
     */
    fun revision(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_REVISION, 0)

    private fun bumpRevision(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_REVISION, prefs.getInt(KEY_REVISION, 0) + 1).apply()
    }

    fun setMode(context: Context, mode: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode).apply()
        bumpRevision(context)
    }

    /** Тёмная ли тема сейчас: выбор пользователя важнее системной настройки. */
    fun isDark(context: Context): Boolean = when (mode(context)) {
        MODE_LIGHT, MODE_SAILOR_PAPER, MODE_NEU_PAPER -> false
        MODE_DARK, MODE_AMOLED, MODE_SAILOR_DARK, MODE_VELVET -> true
        else -> {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            night == Configuration.UI_MODE_NIGHT_YES
        }
    }

    /**
     * Переопределяет ночной режим в конфигурации, если тема выбрана принудительно: так XML-темы и
     * диалоги-шторки получают правильные значения атрибутов. AMOLED — тоже тёмная (night YES).
     */
    fun wrap(base: Context): Context {
        // 0.5.10: один раз за процесс пишем GL/Vulkan renderer в gpu-renderer.txt (rv2off G57-гейт).
        // GpuGate не перетирает значение, уже записанное нашим C++-гейтом (см. GpuGate.kt).
        GpuGate.writeRenderer(base)
        val mode = mode(base)
        if (mode == MODE_SYSTEM)
            return base
        val configuration = Configuration(base.resources.configuration)
        val nightMode = when (mode) {
            MODE_LIGHT, MODE_SAILOR_PAPER, MODE_NEU_PAPER -> Configuration.UI_MODE_NIGHT_NO
            else -> Configuration.UI_MODE_NIGHT_YES
        }
        if (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == nightMode)
            return base
        configuration.uiMode = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
        return base.createConfigurationContext(configuration)
    }

    /**
     * Режим, который реально действует: «системная» тема разрешается в светлую или тёмную по
     * ночной настройке Android. Без этого палитра для MODE_SYSTEM всегда была светлой: в системной
     * тёмной теме статус-бар и фон окна становились белыми, а страница — тёмной.
     */
    fun effectiveMode(context: Context): String = when (val current = mode(context)) {
        MODE_SYSTEM -> if (isDark(context)) MODE_DARK else MODE_LIGHT
        else -> current
    }

    /** Дефолтный акцент текущей темы (когда пользователь не выбрал свой). */
    fun defaultAccent(context: Context): Int = when (effectiveMode(context)) {
        MODE_LIGHT -> 0xFF2C6CB8.toInt()
        MODE_DARK -> 0xFF3F88E4.toInt()
        MODE_AMOLED -> 0xFF35C2E8.toInt()
        MODE_SAILOR_DARK -> 0xFFE8564B.toInt()
        MODE_SAILOR_PAPER -> 0xFFD9483C.toInt()
        MODE_VELVET -> 0xFFFFC66D.toInt()
        MODE_NEU_PAPER -> 0xFF2F5A14.toInt()
        else -> if (isDark(context)) 0xFF3F88E4.toInt() else 0xFF2C6CB8.toInt()
    }

    /** Действующий акцент: выбор пользователя либо дефолт темы. */
    fun effectiveAccent(context: Context): Int {
        val chosen = accent(context)
        return if (chosen == ACCENT_AUTO) defaultAccent(context) else chosen
    }

    /** Подсветка выбранного: accent с alpha ~0.16. */
    fun accentSoft(context: Context): Int = argbWithAlpha(effectiveAccent(context), 0.16f)

    /** Текст на акценте: #0B0B0B при высокой яркости акцента, иначе #FFFFFF (порог ~0.55). */
    fun onAccent(context: Context): Int = if (luminance(effectiveAccent(context)) > 0.55f) 0xFF0B0B0B.toInt() else Color.WHITE

    /** accentDim для colorPrimaryVariant: сам акцент или чуть темнее для светлой темы. */
    fun accentDim(context: Context): Int {
        val accent = effectiveAccent(context)
        if (effectiveMode(context) == MODE_LIGHT)
            return darken(accent, 0.22f)
        return accent
    }

    /** Дефолтная (не выбранная пользователем) палитра текущей темы — для строкового доступа. */
    fun defaultPalette(mode: String): Palette = when (mode) {
        MODE_AMOLED -> AMOLED_PALETTE
        MODE_DARK -> DARK_PALETTE
        MODE_SAILOR_DARK -> SAILOR_DARK_PALETTE
        MODE_SAILOR_PAPER -> SAILOR_PAPER_PALETTE
        MODE_VELVET -> VELVET_PALETTE
        MODE_NEU_PAPER -> NEU_PAPER_PALETTE
        else -> LIGHT_PALETTE
    }

    /** Полная палитра для текущей темы + выбранного акцента. */
    fun palette(context: Context): Palette {
        val base = defaultPalette(effectiveMode(context))
        val accent = effectiveAccent(context)
        return Palette(
            bg = base.bg,
            surface = base.surface,
            sheet = base.sheet,
            field = base.field,
            line = base.line,
            text = base.text,
            dim = base.dim,
            accent = accent,
            accentSoft = argbWithAlpha(accent, 0.16f),
            onAccent = if (luminance(accent) > 0.55f) 0xFF0B0B0B.toInt() else Color.WHITE,
            accentDim = if (effectiveMode(context) == MODE_LIGHT || effectiveMode(context) == MODE_NEU_PAPER) darken(accent, 0.22f) else accent,
            ripple = base.ripple,
            bgHi = base.bgHi, bgLo = base.bgLo, cardHi = base.cardHi, cardLo = base.cardLo,
            shadowHi = base.shadowHi, shadowLo = base.shadowLo, edge = base.edge, hairline = base.hairline,
            live = base.live, isNeumorph = base.isNeumorph, dark = base.dark,
        )
    }

    fun bg(context: Context): Int = palette(context).bg
    fun surface(context: Context): Int = palette(context).surface
    fun sheet(context: Context): Int = palette(context).sheet
    fun field(context: Context): Int = palette(context).field
    fun line(context: Context): Int = palette(context).line
    fun text(context: Context): Int = palette(context).text
    fun dim(context: Context): Int = palette(context).dim

    /** Один хелпер вместо пары «светлый/тёмный ресурс»: существующая сигнатура продолжает работать. */
    fun color(context: Context, lightResource: Int, darkResource: Int): Int =
        context.getColor(if (isDark(context)) darkResource else lightResource)

    /** Ресурс темы: amoled — собственная тема, тёмная — ночная конфигурация. */
    fun themeRes(context: Context): Int = when (mode(context)) {
        MODE_AMOLED -> R.style.Theme_Ladybird_Amoled
        MODE_SAILOR_DARK -> R.style.Theme_Ladybird_SailorDark
        MODE_SAILOR_PAPER -> R.style.Theme_Ladybird_SailorPaper
        MODE_VELVET -> R.style.Theme_Ladybird_Velvet
        MODE_NEU_PAPER -> R.style.Theme_Ladybird_NeuPaper
        else -> R.style.Theme_Ladybird
    }

    fun sheetThemeRes(context: Context): Int = when (mode(context)) {
        MODE_AMOLED -> R.style.Theme_Ladybird_Amoled_Sheet
        MODE_SAILOR_DARK -> R.style.Theme_Ladybird_SailorDark_Sheet
        MODE_SAILOR_PAPER -> R.style.Theme_Ladybird_SailorPaper_Sheet
        MODE_VELVET -> R.style.Theme_Ladybird_Velvet_Sheet
        MODE_NEU_PAPER -> R.style.Theme_Ladybird_NeuPaper_Sheet
        else -> R.style.Theme_Ladybird_Sheet
    }

    /** Иконки в системных панелях должны быть контрастны фону темы. */
    fun applySystemBars(activity: Activity) {
        val pal = palette(activity)
        val light = !isDark(activity)
        activity.window?.let { window ->
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
            window.statusBarColor = pal.bg
            window.navigationBarColor = pal.bg
        }
    }

    data class Palette(
        val bg: Int,
        val surface: Int,
        val sheet: Int,
        val field: Int,
        val line: Int,
        val text: Int,
        val dim: Int,
        val accent: Int,
        val accentSoft: Int,
        val onAccent: Int,
        val accentDim: Int,
        val ripple: Int,
        // 0.6 Neumorphism (Velvet / Paper): градиенты фона и карточки, две мягкие тени, hairline/edge/live.
        val bgHi: Int = bg,
        val bgLo: Int = bg,
        val cardHi: Int = surface,
        val cardLo: Int = surface,
        val shadowHi: Int = 0,
        val shadowLo: Int = 0,
        val edge: Int = 0,
        val hairline: Int = line,
        val live: Int = accent,
        val isNeumorph: Boolean = false,
        val dark: Boolean = false,
    )

    // 0.6 «Бархат» (Neumorphism Dark, Bordeaux/Velvet): вино + золото, мягкий объём.
    private val VELVET_PALETTE = Palette(
        bg = 0xFF1B0D11.toInt(),
        surface = 0xFF2C151C.toInt(),
        sheet = 0xFF2C151C.toInt(),
        field = 0xFF190B10.toInt(),
        line = 0xFF9A757C.toInt(),
        text = 0xFFFFF1EA.toInt(),
        dim = 0xFFD0B3AE.toInt(),
        accent = 0xFFFFC66D.toInt(),
        accentSoft = 0x29FFC66D,
        onAccent = 0xFF1A0D10.toInt(),
        accentDim = 0xFFFFC66D.toInt(),
        ripple = 0x33FFC66D,
        bgHi = 0xFF221016.toInt(),
        bgLo = 0xFF150A0E.toInt(),
        cardHi = 0xFF2C151C.toInt(),
        cardLo = 0xFF1C0E13.toInt(),
        shadowHi = 0xFF3D222B.toInt(),
        shadowLo = 0xFF0A0507.toInt(),
        edge = 0xFFC7984B.toInt(),
        hairline = 0xFF9A757C.toInt(),
        live = 0xFFFF8C7A.toInt(),
        isNeumorph = true,
        dark = true,
    )

    // 0.6 Neumorphism Light (Paper): бумага + зелёный акцент, мягкие тени.
    private val NEU_PAPER_PALETTE = Palette(
        bg = 0xFFECEBE1.toInt(),
        surface = 0xFFF3F2EA.toInt(),
        sheet = 0xFFF3F2EA.toInt(),
        field = 0xFFE4E2D5.toInt(),
        line = 0xFF6F8272.toInt(),
        text = 0xFF132016.toInt(),
        dim = 0xFF4A5E50.toInt(),
        accent = 0xFF2F5A14.toInt(),
        accentSoft = 0x292F5A14,
        onAccent = Color.WHITE,
        accentDim = 0xFF3F6B1B.toInt(),
        ripple = 0x14000000,
        bgHi = 0xFFECEBE1.toInt(),
        bgLo = 0xFFF2F0E4.toInt(),
        cardHi = 0xFFF3F2EA.toInt(),
        cardLo = 0xFFE8E7DC.toInt(),
        shadowHi = 0xFFFFFFFF.toInt(),
        shadowLo = 0xFFC7C6B7.toInt(),
        edge = 0xFF5F8F2A.toInt(),
        hairline = 0xFF6F8272.toInt(),
        live = 0xFFB53A30.toInt(),
        isNeumorph = true,
        dark = false,
    )

    private val LIGHT_PALETTE = Palette(
        bg = 0xFFF7F7F8.toInt(),
        surface = 0xFFFFFFFF.toInt(),
        sheet = 0xFFFFFFFF.toInt(),
        field = 0xFFF1F1F3.toInt(),
        line = 0xFFE2E2E5.toInt(),
        text = 0xFF16171A.toInt(),
        dim = 0xFF6F7276.toInt(),
        accent = 0xFF2C6CB8.toInt(),
        accentSoft = 0x292C6CB8,
        onAccent = Color.WHITE,
        accentDim = 0xFF2259A0.toInt(),
        ripple = 0x14000000,
    )

    private val DARK_PALETTE = Palette(
        bg = 0xFF0B0B0B.toInt(),
        surface = 0xFF131313.toInt(),
        sheet = 0xFF161616.toInt(),
        field = 0xFF1B1B1B.toInt(),
        line = 0xFF262626.toInt(),
        text = 0xFFE8E8E8.toInt(),
        dim = 0xFF8A8A8A.toInt(),
        accent = 0xFF3F88E4.toInt(),
        accentSoft = 0x293F88E4,
        onAccent = Color.WHITE,
        accentDim = 0xFF3F88E4.toInt(),
        ripple = 0x33FFFFFF,
    )

    private val AMOLED_PALETTE = Palette(
        bg = Color.BLACK,
        surface = 0xFF0C0C0C.toInt(),
        sheet = 0xFF111111.toInt(),
        field = 0xFF161616.toInt(),
        line = 0xFF1F1F1F.toInt(),
        text = 0xFFEDEDED.toInt(),
        dim = 0xFF9A9A9A.toInt(),
        accent = 0xFF35C2E8.toInt(),
        accentSoft = 0x2935C2E8,
        onAccent = Color.WHITE,
        accentDim = 0xFF35C2E8.toInt(),
        ripple = 0x33FFFFFF,
    )

    private val SAILOR_DARK_PALETTE = Palette(
        bg = 0xFF0E0D0C.toInt(),
        surface = 0xFF161413.toInt(),
        sheet = 0xFF1A1817.toInt(),
        field = 0xFF1D1A19.toInt(),
        line = 0xFF2E2927.toInt(),
        text = 0xFFF2EDE7.toInt(),
        dim = 0xFFA39A92.toInt(),
        accent = 0xFFE8564B.toInt(),
        accentSoft = 0x29E8564B,
        onAccent = Color.WHITE,
        accentDim = 0xFFE8564B.toInt(),
        ripple = 0x33FFFFFF,
    )

    private val SAILOR_PAPER_PALETTE = Palette(
        bg = 0xFFF4EDE3.toInt(),
        surface = 0xFFFBF7EF.toInt(),
        sheet = 0xFFFFFBF4.toInt(),
        field = 0xFFEFE6D8.toInt(),
        line = 0xFFE0D3C0.toInt(),
        text = 0xFF241F1B.toInt(),
        dim = 0xFF7A6F63.toInt(),
        accent = 0xFFD9483C.toInt(),
        accentSoft = 0x1FD9483C,
        onAccent = 0xFF0B0B0B.toInt(),
        accentDim = 0xFFD9483C.toInt(),
        ripple = 0x14000000,
    )

    private fun argbWithAlpha(color: Int, alphaFraction: Float): Int {
        val a = (Color.alpha(color) * alphaFraction).toInt().coerceIn(0, 255)
        return (a shl 24) or (color and 0x00FFFFFF)
    }

    private fun luminance(color: Int): Float {
        val r = Color.red(color) / 255f
        val g = Color.green(color) / 255f
        val b = Color.blue(color) / 255f
        val lin = { c: Float -> if (c <= 0.04045f) c / 12.92f else Math.pow((c + 0.055) / 1.055, 2.4).toFloat() }
        return 0.2126f * lin(r) + 0.7152f * lin(g) + 0.0722f * lin(b)
    }

    private fun darken(color: Int, fraction: Float): Int {
        val r = (Color.red(color) * (1f - fraction)).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * (1f - fraction)).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * (1f - fraction)).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }
}