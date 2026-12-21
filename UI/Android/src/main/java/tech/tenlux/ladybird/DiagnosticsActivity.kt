/*
 * Диагностика: показывает последние отчёты о падениях и сведения о сборке, позволяет
 * поделиться отчётом или скопировать его. Нужна, чтобы пользователь мог прислать багрепорт
 * без доступа к filesDir.
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class DiagnosticsActivity : Activity() {

    /** Цвет текущей темы: работает и внутри лямбд-билдеров, где this — уже не активность. */
    private fun themeColor(lightResource: Int, darkResource: Int): Int =
        ThemeHelper.color(this, lightResource, darkResource)

    private lateinit var reportText: TextView
    private var reportBody: String = ""

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeHelper.themeRes(this))
        ThemeHelper.applySystemBars(this)
        super.onCreate(savedInstanceState)

        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val colorBg = ThemeHelper.palette(this).bg
        val colorText = ThemeHelper.palette(this).text
        val colorDim = ThemeHelper.palette(this).dim

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorBg)
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }

        val title = TextView(this).apply {
            text = getString(R.string.diagnostics_title)
            setTextColor(colorText)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
        root.addView(title)

        val hint = TextView(this).apply {
            text = getString(R.string.diagnostics_hint)
            setTextColor(colorDim)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(6), 0, dp(12))
        }
        root.addView(hint)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        reportText = TextView(this).apply {
            text = getString(R.string.diagnostics_loading)
            setTextColor(colorText)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(0, dp(4), 0, dp(12))
        }
        scroll.addView(reportText)
        root.addView(scroll)

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        buttons.addView(actionButton(getString(R.string.diagnostics_share)) { shareReport() })
        buttons.addView(actionButton(getString(R.string.diagnostics_copy)) { copyReport() })
        buttons.addView(actionButton(getString(R.string.diagnostics_refresh)) { loadReport() })
        root.addView(buttons)

        setContentView(root)
        loadReport()
    }

    private fun actionButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

    private fun loadReport() {
        val builder = StringBuilder()
        builder.appendLine("${getString(R.string.app_name)} ${versionName()}")
        builder.appendLine("package: $packageName")
        builder.appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        builder.appendLine("abi: ${Build.SUPPORTED_ABIS.joinToString()}")
        builder.appendLine()

        val crashLogFile = CrashLog.file()
        if (crashLogFile != null && crashLogFile.exists()) {
            // Наш собственный лог падений (Java-исключения и сигналы) — первым в списке.
            val own = runCatching { crashLogFile.readText().take(128 * 1024) }.getOrNull()
            if (!own.isNullOrBlank()) {
                builder.appendLine("=== crashlog.txt ===")
                builder.appendLine(own.take(4000))
                builder.appendLine()
            }
        }
        val reports = CrashReports.recent(this, limit = 5)
        if (reports.isEmpty()) {
            builder.appendLine(getString(R.string.diagnostics_no_reports))
        } else {
            builder.appendLine(getString(R.string.diagnostics_reports_count, reports.size))
            builder.appendLine()
            reports.forEach { (name, text) ->
                builder.appendLine("=== $name ===")
                builder.appendLine(text.take(4000))
                builder.appendLine()
            }
        }
        reportBody = builder.toString()
        reportText.text = reportBody
    }

    private fun shareReport() {
        if (reportBody.isEmpty())
            return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.diagnostics_share_subject))
            putExtra(Intent.EXTRA_TEXT, reportBody)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.diagnostics_share)))
    }

    private fun copyReport() {
        if (reportBody.isEmpty())
            return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.diagnostics_title), reportBody))
        Toast.makeText(this, getString(R.string.diagnostics_copied), Toast.LENGTH_SHORT).show()
    }

    private fun versionName(): String = try {
        val info = packageManager.getPackageInfo(packageName, 0)
        info.versionName ?: "?"
    } catch (_: Exception) {
        "?"
    }
}
