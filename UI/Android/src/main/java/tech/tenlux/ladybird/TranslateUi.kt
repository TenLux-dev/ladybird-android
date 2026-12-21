/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import tech.tenlux.ladybird.TranslateEngine.Failure

/**
 * B7: read-only JS evaluated in the page's main world via the existing evaluateJavascript
 * bridge (PW-138) to read the current selection when the user starts from the browser menu.
 * It never writes to the DOM; the long-press context menu already receives the selection
 * from the engine and does not need this script.
 */
internal const val TRANSLATE_SELECTION_JS =
    "(function(){try{var s=window.getSelection?window.getSelection().toString():'';return String(s||'');}catch(e){return '';}})()"

/** B7: small presentation helpers shared by the language-pack screen and the translation overlay. */

/** User-facing explanation for an engine failure. Never contains raw exception text. */
fun translateFailureMessage(context: Context, failure: Failure?): String = when (failure) {
    Failure.GMS_MISSING -> context.getString(R.string.translate_err_gms)
    Failure.WIFI_REQUIRED -> context.getString(R.string.translate_err_wifi)
    Failure.MODEL_NOT_DOWNLOADED -> context.getString(R.string.translate_err_model_missing)
    Failure.NETWORK -> context.getString(R.string.translate_err_network)
    Failure.STORAGE -> context.getString(R.string.translate_err_storage)
    else -> context.getString(R.string.translate_err_generic)
}

/** Error color that stays readable on both the light and the dark palette. */
internal fun translateErrorColor(context: Context): Int =
    if (ThemeHelper.isDark(context)) 0xFFFF8A80.toInt() else 0xFFC62828.toInt()

/** Full display name of a language ("Английский язык" / "English"). */
internal fun translateLanguageTitle(context: Context, lang: String): String =
    context.getString(if (lang == TranslateText.LANG_RU) R.string.translate_lang_russian else R.string.translate_lang_english)

/**
 * Direction title of a pack, as shown in the "Языки" screen:
 * the English target pack is "Русский → Английский" (RU → EN); the Russian target pack is
 * "Английский → Русский" (EN → RU).
 */
internal fun translatePackTitle(context: Context, lang: String): String =
    context.getString(if (lang == TranslateText.LANG_EN) R.string.translate_pack_title_en else R.string.translate_pack_title_ru)

/** Lower-case pack name for sentences ("Нужен языковой пакет: английский."). */
internal fun translatePackName(context: Context, lang: String): String =
    context.getString(if (lang == TranslateText.LANG_RU) R.string.translate_pack_russian else R.string.translate_pack_english)

/** Direction line under a pack title: "Перевод на английский · RU → EN". */
internal fun translateModelSubtitle(context: Context, lang: String): String =
    context.getString(if (lang == TranslateText.LANG_RU) R.string.translate_model_sub_ru else R.string.translate_model_sub_en)

/** Palette-tinted pill used for the state ("скачан", "не скачан", ...). */
internal fun translateBadge(
    context: Context,
    text: String,
    accent: Boolean,
    palette: ThemeHelper.Palette,
): TextView = TextView(context).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    setTextColor(if (accent) palette.onAccent else palette.dim)
    background = GradientDrawable().apply {
        cornerRadius = 100f
        setColor(if (accent) palette.accent else palette.field)
    }
    setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4))
}

/** Flat text action button in the Lucent style (accent or dim, no Material chrome). */
internal fun translateActionButton(
    context: Context,
    label: String,
    color: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
): TextView = TextView(context).apply {
    text = label
    setTextColor(color)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
    alpha = if (enabled) 1f else 0.4f
    isClickable = enabled
    isFocusable = enabled
    contentDescription = label
    if (enabled) setOnClickListener { onClick() }
}

/** Filled accent pill for the main action on the Languages screen ("Скачать оба (Wi‑Fi)"). */
internal fun translatePrimaryButton(
    context: Context,
    label: String,
    palette: ThemeHelper.Palette,
    enabled: Boolean = true,
    onClick: () -> Unit,
): TextView = TextView(context).apply {
    text = label
    setTextColor(palette.onAccent)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    gravity = Gravity.CENTER
    background = GradientDrawable().apply {
        cornerRadius = dp(context, 100).toFloat()
        setColor(palette.accent)
    }
    setPadding(dp(context, 18), dp(context, 12), dp(context, 18), dp(context, 12))
    alpha = if (enabled) 1f else 0.4f
    isClickable = enabled
    isFocusable = enabled
    contentDescription = label
    if (enabled) setOnClickListener { onClick() }
}

internal fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

/** Rounded card background matching the rest of Limes. */
internal fun translateCardBackground(context: Context, palette: ThemeHelper.Palette, radiusDp: Int = 18): GradientDrawable =
    GradientDrawable().apply {
        cornerRadius = dp(context, radiusDp).toFloat()
        setColor(palette.sheet)
        setStroke(dp(context, 1), palette.line)
    }

/** A horizontal wrapping row of action buttons. */
internal fun translateButtonRow(context: Context, vars: List<View>): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    setPadding(0, dp(context, 6), 0, 0)
    for (v in vars) addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
}
