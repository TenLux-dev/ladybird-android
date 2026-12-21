package tech.tenlux.ladybird

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

/**
 * Язык интерфейса: системный (по умолчанию) или принудительно выбранный.
 *
 * Переопределяем конфигурацию в attachBaseContext, поэтому выбор действует и на ресурсы, и на
 * форматирование дат/чисел, а не только на строки.
 */
object LocaleHelper {
    private const val PREFS = "language"
    private const val KEY_MODE = "mode"

    const val MODE_SYSTEM = "system"
    const val MODE_EN = "en"
    const val MODE_RU = "ru"

    fun mode(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, MODE_SYSTEM) ?: MODE_SYSTEM

    fun setMode(context: Context, mode: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode).apply()
    }

    fun wrap(base: Context): Context {
        val mode = mode(base)
        if (mode == MODE_SYSTEM)
            return base
        val locale = Locale(mode)
        Locale.setDefault(locale)
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(locale)
        configuration.setLocales(LocaleList(locale))
        return base.createConfigurationContext(configuration)
    }
}
