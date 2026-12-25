/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import tech.tenlux.ladybird.TranslateEngine.Failure
import tech.tenlux.ladybird.TranslateEngine.Phase

/**
 * B7: selection-first translation overlay.
 *
 * Shows the selected text and its on-device (ML Kit) translation in a Lucent-style bottom
 * sheet. The page DOM is never rewritten: the JS bridge is used read-only to fetch the
 * current selection when the user starts from the browser menu; the long-press context
 * menu already hands us the selected text. Everything is rendered app-side, so scripts,
 * Readability and selection on the page stay intact and the page can be closed at any time.
 *
 * States: checking the pack -> translating -> result, or a download/management state when
 * the target-language pack is missing, plus explicit errors (no GMS, no Wi-Fi, offline...).
 * Translation itself is delegated to [TranslateEngine]; this class is only UI + state.
 */
class TranslateOverlay(
    private val activity: Activity,
    rawText: String,
    preferredSource: String? = null,
) {
    private val palette = ThemeHelper.palette(activity)
    private val prepared = TranslateText.prepare(rawText)
    private var direction: TranslateText.Direction = TranslateText.pickDirection(prepared.text, preferredSource)

    private enum class State { IDLE, CHECKING, LOADING, NEEDS_DOWNLOAD, DOWNLOADING, RESULT, ERROR }

    private var state = State.IDLE
    private var resultText = ""
    private var errorFailure: Failure? = null
    private var dialog: Dialog? = null
    private var generation = 0
    private var dismissed = false

    // One instance so add/removeListener match by identity.
    private val modelListener: (String, TranslateEngine.Status) -> Unit = { lang, status ->
        if (!dismissed && lang == direction.target && state == State.DOWNLOADING) {
            when (status.phase) {
                Phase.DOWNLOADED -> doTranslate()
                Phase.ERROR -> fail(status.failure ?: Failure.GENERIC)
                else -> {}
            }
        }
    }

    fun show() {
        if (activity.isFinishing || activity.isDestroyed) return
        val created = Dialog(activity, ThemeHelper.sheetThemeRes(activity))
        dialog = created
        created.setOnDismissListener {
            dismissed = true
            generation++
            TranslateEngine.removeListener(modelListener)
        }
        TranslateEngine.addListener(modelListener)
        render()
        created.show()
        begin()
    }

    fun dismiss() {
        try {
            dialog?.dismiss()
        } catch (_: Throwable) {
        }
    }

    // --- state machine ------------------------------------------------------------------

    /** Checks GMS + the target-language pack, then translates (or offers the download). */
    private fun begin() {
        val gen = ++generation
        errorFailure = null
        resultText = ""
        if (prepared.text.isEmpty()) {
            fail(Failure.GENERIC)
            return
        }
        if (!TranslateEngine.isGmsAvailable(activity)) {
            fail(Failure.GMS_MISSING)
            return
        }
        val target = direction.target
        if (TranslateEngine.status(target).phase == Phase.DOWNLOADING) {
            state = State.DOWNLOADING
            render()
            return
        }
        state = State.CHECKING
        render()
        TranslateEngine.checkModel(activity, target) { status ->
            if (dismissed || gen != generation) return@checkModel
            when (status.phase) {
                Phase.DOWNLOADED -> doTranslate()
                Phase.DOWNLOADING -> {
                    state = State.DOWNLOADING
                    render()
                }
                Phase.ERROR -> fail(status.failure ?: Failure.GENERIC)
                else -> {
                    state = State.NEEDS_DOWNLOAD
                    render()
                }
            }
        }
    }

    private fun doTranslate() {
        val gen = ++generation
        state = State.LOADING
        errorFailure = null
        render()
        TranslateEngine.translate(activity, direction, prepared.text) { outcome ->
            if (dismissed || gen != generation) return@translate
            if (outcome.ok) {
                resultText = outcome.text.ifBlank { prepared.text }
                state = State.RESULT
                render()
            } else if (outcome.failure == Failure.MODEL_NOT_DOWNLOADED) {
                state = State.NEEDS_DOWNLOAD
                render()
            } else {
                fail(outcome.failure ?: Failure.GENERIC)
            }
        }
    }

    private fun startDownload() {
        generation++
        errorFailure = null
        if (!TranslateEngine.isGmsAvailable(activity)) {
            fail(Failure.GMS_MISSING)
            return
        }
        if (!TranslateEngine.isUnmeteredNetwork(activity)) {
            fail(Failure.WIFI_REQUIRED)
            return
        }
        state = State.DOWNLOADING
        render()
        TranslateEngine.download(activity, direction.target)
    }

    /**
     * "Скачать оба (Wi‑Fi)" from the missing-pack prompt: the direction target pack goes first
     * (modelListener calls doTranslate() as soon as it is DOWNLOADED), then the other pack,
     * still strictly over Wi‑Fi. Nothing is downloaded unless the user taps this button.
     */
    private fun startDownloadBoth() {
        generation++
        errorFailure = null
        if (!TranslateEngine.isGmsAvailable(activity)) {
            fail(Failure.GMS_MISSING)
            return
        }
        if (!TranslateEngine.isUnmeteredNetwork(activity)) {
            fail(Failure.WIFI_REQUIRED)
            return
        }
        state = State.DOWNLOADING
        render()
        val order = listOf(direction.target) + TranslateEngine.LANGS.filter { it != direction.target }
        TranslateEngine.downloadSequentially(activity, order)
    }

    private fun fail(failure: Failure) {
        errorFailure = failure
        state = State.ERROR
        render()
    }

    private fun swapDirection() {
        if (state == State.LOADING || state == State.CHECKING) return
        direction = direction.swapped
        generation++
        begin()
    }

    // --- rendering ----------------------------------------------------------------------

    private fun dp(value: Int): Int = dp(activity, value)

    private fun render() {
        val d = dialog ?: return
        if (dismissed || activity.isFinishing || activity.isDestroyed) return
        val ctx = activity
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }

        // Header: title + direction chip (tap to swap) + close.
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            TextView(ctx).apply {
                text = ctx.getString(R.string.translate_overlay_title)
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val swap = TextView(ctx).apply {
            text = TranslateText.directionLabel(direction)
            setTextColor(palette.accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            background = GradientDrawable().apply {
                cornerRadius = 100f
                setColor(palette.accentSoft)
            }
            setPadding(dp(12), dp(6), dp(12), dp(6))
            contentDescription = ctx.getString(R.string.translate_swap)
            isClickable = true
            isFocusable = true
            setOnClickListener { swapDirection() }
        }
        header.addView(swap)
        header.addView(
            ImageView(ctx).apply {
                setImageResource(R.drawable.ic_close)
                setColorFilter(palette.dim)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                contentDescription = ctx.getString(R.string.action_close)
                setOnClickListener { d.dismiss() }
            },
            LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) },
        )
        root.addView(header)

        // Selected text preview (dim, capped at 3 lines).
        root.addView(
            TextView(ctx).apply {
                text = ctx.getString(R.string.translate_selected_label).uppercase()
                setTextColor(palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                letterSpacing = 0.06f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(2), dp(14), 0, dp(4))
            },
        )
        root.addView(
            TextView(ctx).apply {
                text = prepared.text
                setTextColor(palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(0f, 1.1f)
            },
        )
        root.addView(
            View(ctx).apply { setBackgroundColor(palette.line) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(12)
                bottomMargin = dp(12)
            },
        )

        // Body per state.
        when (state) {
            State.IDLE, State.CHECKING -> root.addView(progressRow(ctx.getString(R.string.translate_checking_pack)))
            State.LOADING -> root.addView(progressRow(ctx.getString(R.string.translate_working)))
            State.NEEDS_DOWNLOAD -> {
                // When the other pack is missing too, offer both over Wi‑Fi in one tap; the
                // target pack is fetched first so translation starts automatically when ready.
                val both = TranslateEngine.LANGS.count { TranslateEngine.status(it).phase != Phase.DOWNLOADED } >= 2
                root.addView(
                    message(
                        if (both) ctx.getString(R.string.translate_need_pack_both)
                        else ctx.getString(R.string.translate_need_pack, translatePackName(ctx, direction.target)),
                        palette.text,
                        15f,
                    ),
                )
                root.addView(message(ctx.getString(if (both) R.string.translate_need_pack_hint_both else R.string.translate_need_pack_hint), palette.dim, 13f, top = 8))
                root.addView(
                    translateButtonRow(
                        ctx,
                        listOf(
                            translateActionButton(
                                ctx,
                                ctx.getString(if (both) R.string.languages_btn_download_both else R.string.translate_btn_download),
                                palette.accent,
                            ) { if (both) startDownloadBoth() else startDownload() },
                            translateActionButton(ctx, ctx.getString(R.string.translate_overlay_packs), palette.dim) { openPacks() },
                        ),
                    ),
                )
            }
            State.DOWNLOADING -> {
                root.addView(progressRow(ctx.getString(R.string.translate_downloading_pack), ctx.getString(R.string.translate_downloading_hint)))
            }
            State.RESULT -> {
                root.addView(
                    TextView(ctx).apply {
                        text = ctx.getString(R.string.translate_result_label).uppercase()
                        setTextColor(palette.dim)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                        letterSpacing = 0.06f
                        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                        setPadding(dp(2), 0, 0, dp(4))
                    },
                )
                root.addView(
                    TextView(ctx).apply {
                        text = resultText
                        setTextColor(palette.text)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                        setTextIsSelectable(true)
                        setLineSpacing(0f, 1.2f)
                    },
                )
                if (prepared.truncated) {
                    root.addView(message(ctx.getString(R.string.translate_truncated), palette.dim, 12f, top = 10))
                }
                root.addView(
                    translateButtonRow(
                        ctx,
                        listOf(
                            translateActionButton(ctx, ctx.getString(R.string.translate_btn_copy), palette.accent) { copyResult() },
                        ),
                    ),
                )
                root.addView(message(ctx.getString(R.string.translate_result_note), palette.dim, 11.5f, top = 2))
            }
            State.ERROR -> {
                root.addView(message(translateFailureMessage(ctx, errorFailure), translateErrorColor(ctx), 14.5f))
                val buttons = ArrayList<View>()
                if (errorFailure != Failure.GMS_MISSING) {
                    buttons.add(
                        translateActionButton(ctx, ctx.getString(R.string.translate_btn_retry), palette.accent) { begin() },
                    )
                }
                buttons.add(
                    translateActionButton(ctx, ctx.getString(R.string.action_close), palette.dim) { d.dismiss() },
                )
                root.addView(translateButtonRow(ctx, buttons))
            }
        }

        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            addView(root, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        d.setContentView(scroll)
        d.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val metrics = ctx.resources.displayMetrics
            val widthLimit = metrics.widthPixels - dp(20)
            val heightLimit = (metrics.heightPixels * 0.85f).toInt()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(widthLimit, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST),
            )
            val desiredHeight = root.measuredHeight + dp(16)
            val layoutHeight = if (desiredHeight <= dp(32)) ViewGroup.LayoutParams.WRAP_CONTENT else minOf(desiredHeight, heightLimit)
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, layoutHeight)
            window.setGravity(Gravity.BOTTOM)
            window.setDimAmount(0.6f)
            window.decorView.setPadding(dp(10), 0, dp(10), dp(10))
        }
    }

    private fun message(value: String, color: Int, sizeSp: Float, top: Int = 0): TextView =
        TextView(activity).apply {
            text = value
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setLineSpacing(0f, 1.15f)
            if (top > 0) setPadding(0, dp(top), 0, 0)
        }

    private fun progressRow(label: String, hint: String? = null): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            ProgressBar(activity, null, android.R.attr.progressBarStyle).apply {
                isIndeterminate = true
                indeterminateTintList = ColorStateList.valueOf(palette.accent)
            },
            LinearLayout.LayoutParams(dp(24), dp(24)),
        )
        row.addView(
            TextView(activity).apply {
                text = label
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(10)
            },
        )
        addView(row)
        if (hint != null) addView(message(hint, palette.dim, 12.5f, top = 8))
    }

    // --- actions ------------------------------------------------------------------------

    private fun copyResult() {
        if (resultText.isEmpty()) return
        val manager = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        manager?.setPrimaryClip(ClipData.newPlainText("Limes", resultText))
        Toast.makeText(activity, activity.getString(R.string.copied), Toast.LENGTH_SHORT).show()
    }

    /** Leaves the overlay and opens the language-pack screen; the user can retranslate afterwards. */
    private fun openPacks() {
        dismiss()
        try {
            activity.startActivity(Intent(activity, TranslateActivity::class.java))
        } catch (_: Throwable) {
        }
    }
}
