/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import tech.tenlux.ladybird.TranslateEngine.Failure
import tech.tenlux.ladybird.TranslateEngine.Phase

/**
 * B7 (lang tab): "Языки" — the single settings screen for languages.
 *
 * Combines the interface language (system / English / Russian, the same LocaleHelper logic
 * that used to live in a separate Settings sheet) with the on-device ML Kit translator:
 * ru<->en is the only pair and is managed as two target-language packs:
 *   - "Русский → Английский" (RU → EN) needs the English target pack;
 *   - "Английский → Русский" (EN → RU) needs the Russian target pack.
 *
 * Packs are downloaded only on explicit user action, always over Wi-Fi, one after another
 * ("Скачать оба (Wi‑Fi)" when neither is present, "Скачать недостающий" when one is). Nothing
 * is auto-downloaded on install or first run. Once both are on the device the screen says
 * "готово офлайн".
 */
class TranslateActivity : Activity() {
    private val palette by lazy { ThemeHelper.palette(this) }
    private lateinit var body: LinearLayout

    // One listener instance so add/remove match by identity.
    private val statusListener: (String, TranslateEngine.Status) -> Unit = { _, _ -> render() }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(ThemeHelper.wrap(LocaleHelper.wrap(newBase)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeHelper.themeRes(this))
        super.onCreate(savedInstanceState)
        ThemeHelper.applySystemBars(this)
        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
        }
        root.addView(buildTopBar())
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@TranslateActivity, 16), dp(this@TranslateActivity, 4), dp(this@TranslateActivity, 16), dp(this@TranslateActivity, 28))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(body, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        render()
    }

    override fun onStart() {
        super.onStart()
        TranslateEngine.addListener(statusListener)
        TranslateEngine.refresh(this)
        render()
    }

    override fun onStop() {
        super.onStop()
        TranslateEngine.removeListener(statusListener)
    }

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this@TranslateActivity, 8), dp(this@TranslateActivity, 12), dp(this@TranslateActivity, 16), dp(this@TranslateActivity, 8))
            setBackgroundColor(palette.bg)
        }
        bar.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_arrow_back)
                setColorFilter(palette.text)
                setPadding(dp(this@TranslateActivity, 12), dp(this@TranslateActivity, 12), dp(this@TranslateActivity, 12), dp(this@TranslateActivity, 12))
                alpha = 0.9f
                contentDescription = getString(R.string.languages_back)
                layoutParams = LinearLayout.LayoutParams(dp(this@TranslateActivity, 48), dp(this@TranslateActivity, 48))
                setOnClickListener { finish() }
            },
        )
        bar.addView(
            TextView(this).apply {
                text = getString(R.string.settings_languages)
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            },
        )
        return bar
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = translateCardBackground(this@TranslateActivity, palette, 18)
        setPadding(dp(this@TranslateActivity, 16), dp(this@TranslateActivity, 14), dp(this@TranslateActivity, 16), dp(this@TranslateActivity, 14))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(this@TranslateActivity, 12)
        }
    }

    private fun text(value: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }

    private fun render() {
        if (!::body.isInitialized || isFinishing || isDestroyed) return
        body.removeAllViews()
        val gms = TranslateEngine.isGmsAvailable(this)

        // 1. Interface language: Системный / English / Русский (replaces the old "Язык" row).
        body.addView(interfaceLanguageCard())

        // 2. Translation status + one primary action for the whole ru<->en pair.
        body.addView(sectionHeader(getString(R.string.languages_translate_section)))
        body.addView(translationStateCard(gms))
        if (!gms) {
            body.addView(
                card().apply {
                    addView(text(getString(R.string.translate_gms_warning_title), 15f, translateErrorColor(this@TranslateActivity), bold = true))
                    addView(
                        text(getString(R.string.translate_gms_warning), 13.5f, palette.text).apply {
                            setPadding(0, dp(this@TranslateActivity, 6), 0, 0)
                            setLineSpacing(0f, 1.15f)
                        },
                    )
                },
            )
        }

        // 3. Both packs, in reading order: RU -> EN (English pack), then EN -> RU (Russian pack).
        for (lang in listOf(TranslateText.LANG_EN, TranslateText.LANG_RU)) {
            body.addView(modelCard(lang, gms))
        }

        // 4. Privacy / offline intro and where the packs live.
        body.addView(
            card().apply {
                addView(text(getString(R.string.translate_intro), 14f, palette.text).apply { setLineSpacing(0f, 1.15f) })
            },
        )
        body.addView(
            text(getString(R.string.translate_pack_footnote), 12f, palette.dim).apply {
                setPadding(dp(this@TranslateActivity, 6), dp(this@TranslateActivity, 2), dp(this@TranslateActivity, 6), 0)
                setLineSpacing(0f, 1.15f)
            },
        )
    }

    private fun sectionHeader(title: String): TextView = TextView(this).apply {
        text = title.uppercase()
        setTextColor(palette.dim)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.08f
        setPadding(dp(this@TranslateActivity, 6), dp(this@TranslateActivity, 8), 0, dp(this@TranslateActivity, 8))
    }

    /** Interface language card: same three modes and LocaleHelper logic as the old Settings sheet. */
    private fun interfaceLanguageCard(): LinearLayout {
        val mode = LocaleHelper.mode(this)
        val card = card()
        card.addView(text(getString(R.string.languages_interface_section), 16f, palette.text, bold = true))
        card.addView(
            text(getString(R.string.languages_interface_hint), 12.5f, palette.dim).apply {
                setPadding(0, dp(this@TranslateActivity, 4), 0, dp(this@TranslateActivity, 8))
            },
        )
        val options = listOf(
            Triple(LocaleHelper.MODE_SYSTEM, getString(R.string.settings_language_system), getString(R.string.settings_language_system_sub)),
            Triple(LocaleHelper.MODE_EN, "English", null),
            Triple(LocaleHelper.MODE_RU, "Русский", null),
        )
        for ((value, label, hint) in options) {
            val selected = mode == value
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    cornerRadius = dp(this@TranslateActivity, 12).toFloat()
                    setColor(if (selected) palette.accentSoft else Color.TRANSPARENT)
                }
                setPadding(dp(this@TranslateActivity, 12), dp(this@TranslateActivity, 9), dp(this@TranslateActivity, 12), dp(this@TranslateActivity, 9))
                isClickable = true
                isFocusable = true
                contentDescription = if (hint != null) "$label, $hint" else label
                setOnClickListener {
                    if (LocaleHelper.mode(this@TranslateActivity) != value) {
                        LocaleHelper.setMode(this@TranslateActivity, value)
                        recreate()
                    }
                }
            }
            val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            column.addView(text(label, 15f, if (selected) palette.accent else palette.text, bold = selected))
            if (hint != null) {
                column.addView(
                    text(hint, 12f, palette.dim).apply {
                        setPadding(0, dp(this@TranslateActivity, 2), 0, 0)
                    },
                )
            }
            row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(
                ImageView(this).apply {
                    setImageResource(R.drawable.ic_check)
                    setColorFilter(palette.accent)
                    alpha = if (selected) 1f else 0f
                    layoutParams = LinearLayout.LayoutParams(dp(this@TranslateActivity, 22), dp(this@TranslateActivity, 22))
                },
            )
            card.addView(
                row,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(this@TranslateActivity, 2)
                },
            )
        }
        return card
    }

    /** Packs that are not on the device yet (includes ERROR and still-checking packs). */
    private fun missingPacks(): List<String> =
        TranslateEngine.LANGS.filter { TranslateEngine.status(it).phase != Phase.DOWNLOADED }

    /**
     * Summary for the ru<->en pair and the one primary action:
     *  - neither pack downloaded -> "Скачать оба (Wi‑Fi)" (downloads both sequentially);
     *  - one pack missing          -> "Скачать недостающий" (that pack only);
     *  - both packs downloaded     -> no button, "Готово офлайн".
     * The button is hidden while a check or a download is already running.
     */
    private fun translationStateCard(gms: Boolean): LinearLayout {
        val card = card()
        val phases = TranslateEngine.LANGS.map { TranslateEngine.status(it).phase }
        val checking = phases.any { it == Phase.UNKNOWN || it == Phase.CHECKING }
        val downloading = phases.any { it == Phase.DOWNLOADING }
        val missing = missingPacks()
        val allReady = missing.isEmpty()
        val anyReady = phases.any { it == Phase.DOWNLOADED }

        val stateText = when {
            !gms -> getString(R.string.languages_sub_no_gms)
            downloading -> getString(R.string.languages_sub_downloading)
            checking -> getString(R.string.languages_sub_checking)
            allReady -> getString(R.string.languages_sub_ready)
            anyReady -> getString(R.string.languages_sub_partial)
            else -> getString(R.string.languages_sub_off)
        }
        val ready = gms && allReady && !downloading && !checking

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            text(stateText.replaceFirstChar { it.uppercase() }, 17f, if (ready) palette.accent else palette.text, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        head.addView(
            TextView(this).apply {
                text = getString(R.string.languages_pair_badge)
                setTextColor(palette.accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                background = GradientDrawable().apply {
                    cornerRadius = 100f
                    setColor(palette.accentSoft)
                }
                setPadding(dp(this@TranslateActivity, 12), dp(this@TranslateActivity, 5), dp(this@TranslateActivity, 12), dp(this@TranslateActivity, 5))
            },
        )
        card.addView(head)

        val note = when {
            !gms -> null
            downloading -> getString(R.string.languages_state_downloading_hint)
            checking -> null
            allReady -> getString(R.string.languages_ready_note)
            anyReady -> getString(R.string.languages_pair_hint_partial)
            else -> getString(R.string.languages_pair_hint_off)
        }
        if (note != null) {
            card.addView(
                text(note, 13f, palette.dim).apply {
                    setPadding(0, dp(this@TranslateActivity, 6), 0, 0)
                    setLineSpacing(0f, 1.15f)
                },
            )
        }

        if (downloading) {
            val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = true
                indeterminateTintList = ColorStateList.valueOf(palette.accent)
            }
            card.addView(
                progress,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(this@TranslateActivity, 8)).apply {
                    topMargin = dp(this@TranslateActivity, 12)
                },
            )
        }

        if (gms && !downloading && !checking && !allReady) {
            val both = missing.size >= 2
            val label = getString(if (both) R.string.languages_btn_download_both else R.string.languages_btn_download_missing)
            card.addView(
                translatePrimaryButton(this, label, palette) {
                    // Explicit action only; sequential over Wi-Fi (RU target, then EN target when both are missing).
                    TranslateEngine.downloadSequentially(this@TranslateActivity, missing)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(this@TranslateActivity, 14)
                },
            )
        }
        if (gms && !allReady) {
            card.addView(
                text(getString(R.string.translate_download_wifi_note), 12f, palette.dim).apply {
                    setPadding(0, dp(this@TranslateActivity, 8), 0, 0)
                },
            )
        }
        return card
    }

    private fun modelCard(lang: String, gms: Boolean): LinearLayout {
        val status = TranslateEngine.status(lang)
        val card = card()

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            text(translatePackTitle(this@TranslateActivity, lang), 16f, palette.text, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val badge = when (status.phase) {
            Phase.DOWNLOADED -> translateBadge(this, getString(R.string.translate_state_downloaded), true, palette)
            Phase.DOWNLOADING -> translateBadge(this, getString(R.string.translate_state_downloading), false, palette)
            Phase.CHECKING -> translateBadge(this, getString(R.string.translate_state_checking), false, palette)
            Phase.ERROR -> translateBadge(this, getString(R.string.translate_state_error), false, palette)
            Phase.NOT_DOWNLOADED -> translateBadge(this, getString(R.string.translate_state_not_downloaded), false, palette)
            Phase.UNKNOWN -> translateBadge(this, getString(R.string.translate_state_unknown), false, palette)
        }
        head.addView(badge)
        card.addView(head)

        card.addView(
            text(translateModelSubtitle(this@TranslateActivity, lang), 12.5f, palette.dim).apply {
                setPadding(0, dp(this@TranslateActivity, 4), 0, 0)
            },
        )

        if (status.phase == Phase.DOWNLOADING) {
            val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = true
                indeterminateTintList = ColorStateList.valueOf(palette.accent)
            }
            card.addView(
                progress,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(this@TranslateActivity, 8)).apply {
                    topMargin = dp(this@TranslateActivity, 12)
                },
            )
        }

        if (status.phase == Phase.ERROR) {
            val reason = if (status.failure == null || status.failure == Failure.GENERIC) {
                getString(R.string.translate_err_download_generic)
            } else {
                translateFailureMessage(this, status.failure)
            }
            card.addView(
                text(reason, 13f, translateErrorColor(this@TranslateActivity)).apply {
                    setPadding(0, dp(this@TranslateActivity, 10), 0, 0)
                    setLineSpacing(0f, 1.15f)
                },
            )
        }

        if (gms) {
            val actions = ArrayList<View>()
            when (status.phase) {
                Phase.NOT_DOWNLOADED, Phase.UNKNOWN -> actions.add(
                    translateActionButton(this, getString(R.string.translate_btn_download), palette.accent) {
                        TranslateEngine.download(this@TranslateActivity, lang)
                    },
                )
                Phase.ERROR -> actions.add(
                    translateActionButton(this, getString(R.string.translate_btn_retry), palette.accent) {
                        TranslateEngine.download(this@TranslateActivity, lang)
                    },
                )
                Phase.DOWNLOADED -> actions.add(
                    translateActionButton(this, getString(R.string.action_delete), palette.dim) {
                        LucentDialogs.confirm(
                            this@TranslateActivity,
                            getString(R.string.translate_delete_title),
                            getString(R.string.translate_delete_message, translatePackTitle(this@TranslateActivity, lang)),
                            getString(R.string.action_delete),
                        ) { TranslateEngine.delete(this@TranslateActivity, lang) }
                    },
                )
                else -> {}
            }
            if (actions.isNotEmpty()) {
                card.addView(
                    translateButtonRow(this, actions).apply {
                        setPadding(0, dp(this@TranslateActivity, 4), 0, 0)
                    },
                )
            }
            if (status.phase == Phase.NOT_DOWNLOADED || status.phase == Phase.UNKNOWN ||
                status.phase == Phase.DOWNLOADING || status.phase == Phase.ERROR
            ) {
                card.addView(
                    text(getString(R.string.translate_download_wifi_note), 12f, palette.dim).apply {
                        setPadding(0, dp(this@TranslateActivity, 4), 0, 0)
                    },
                )
            }
        }
        return card
    }
}
