package tech.tenlux.ladybird

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * 0.5.10: экран отчёта о падении «Limes остановился в прошлый раз».
 * Заголовок, пояснение, моноширинный выделяемый текст отчёта, примечание «отчёт остаётся
 * в Настройки → Диагностика» и три кнопки: Поделиться / Сообщить на GitHub / Продолжить.
 * Ничего не отправляется само — только по явному выбору пользователя.
 */
class CrashReportActivity : Activity() {
    private var report: String = ""

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeHelper.themeRes(this))
        ThemeHelper.applySystemBars(this)
        super.onCreate(savedInstanceState)
        report = intent?.getStringExtra(EXTRA_REPORT) ?: ""
        val palette = ThemeHelper.palette(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
            setPadding(dp(20), dp(18), dp(20), dp(14))
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.crash_screen_title)
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = getString(R.string.crash_screen_hint)
            setTextColor(palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(8), 0, dp(10))
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(palette.surface)
                setStroke(dp(1), palette.line)
            }
        }
        scroll.addView(TextView(this).apply {
            text = report.ifEmpty { getString(R.string.crash_screen_empty) }
            setTextColor(palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(12), dp(10), dp(12), dp(12))
        })
        root.addView(scroll)

        root.addView(TextView(this).apply {
            text = getString(R.string.crash_screen_stays)
            setTextColor(palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(8), 0, dp(6))
        })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(actionButton(getString(R.string.crash_screen_share)) { shareReport() })
        actions.addView(actionButton(getString(R.string.crash_screen_github)) { openGithubIssue() })
        actions.addView(actionButton(getString(R.string.crash_screen_continue)) { finish() })
        root.addView(actions)

        setContentView(root)
    }

    private fun actionButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setOnClickListener { onClick() }
            val margin = (4 * resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMarginStart(margin)
                setMarginEnd(margin)
            }
        }

    private fun shareReport() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, CrashReport.issueTitle(this@CrashReportActivity))
            putExtra(Intent.EXTRA_TEXT, report)
        }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.crash_screen_share)))
        } catch (_: Throwable) {
        }
    }

    private fun openGithubIssue() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CrashReport.githubIssueUrl(this, report))))
        } catch (_: Exception) {
            Toast.makeText(this, R.string.crash_screen_github_failed, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val EXTRA_REPORT = "report"

        fun intent(context: Context, report: String): Intent =
            Intent(context, CrashReportActivity::class.java).putExtra(EXTRA_REPORT, report)
    }
}
