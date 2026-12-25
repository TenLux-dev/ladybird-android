/*
 * Экран «Загрузки»: незавершённые загрузки движка (прогресс, скорость, пауза/продолжить/отмена)
 * и список готовых файлов с открытием, отправкой и удалением.
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DownloadsActivity : Activity() {

    /** Цвет текущей темы: работает и внутри лямбд-билдеров, где this — уже не активность. */
    private fun themeColor(lightResource: Int, darkResource: Int): Int =
        ThemeHelper.color(this, lightResource, darkResource)

    private lateinit var listContainer: LinearLayout
    private lateinit var emptyText: TextView

    private val density by lazy { resources.displayMetrics.density }
    private fun dp(value: Int) = (value * density).toInt()

    private val colorBg by lazy { ThemeHelper.palette(this).bg }
    private val colorText by lazy { ThemeHelper.palette(this).text }
    private val colorDim by lazy { ThemeHelper.palette(this).dim }
    private val colorCard by lazy { ThemeHelper.palette(this).sheet }
    private val colorAccent by lazy { ThemeHelper.palette(this).accent }
    private val colorLine by lazy { ThemeHelper.palette(this).line }

    // 0.3.1: строки незавершённых загрузок и ключ структуры, при которой они построены.
    // Пока структура (набор id/статусы/набор кнопок) не меняется, обновляем тексты и прогресс на месте.
    private val activeHolders = LinkedHashMap<Long, ActiveRow>()
    private var renderedActiveKey: String = ""

    private val engineListener: (Boolean) -> Unit = { forceRefresh -> onEngineChanged(forceRefresh) }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeHelper.themeRes(this))
        ThemeHelper.applySystemBars(this)
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorBg)
            setPadding(dp(20), dp(18), dp(20), dp(12))
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = getString(R.string.downloads_title)
            setTextColor(colorText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleRow.addView(title)
        val close = TextView(this).apply {
            text = getString(R.string.downloads_close)
            setTextColor(ThemeHelper.palette(this@DownloadsActivity).accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(8), dp(6), dp(4), dp(6))
            setOnClickListener { finish() }
        }
        titleRow.addView(close)
        root.addView(titleRow)

        val hint = TextView(this).apply {
            text = getString(R.string.downloads_hint)
            setTextColor(colorDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(6), 0, dp(10))
        }
        root.addView(hint)

        emptyText = TextView(this).apply {
            text = getString(R.string.downloads_empty)
            setTextColor(colorDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(0, dp(24), 0, dp(8))
            visibility = View.GONE
        }
        root.addView(emptyText)

        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroll = ScrollView(this).apply {
            addView(listContainer)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(scroll)

        setContentView(root)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (!::listContainer.isInitialized)
            return
        DownloadsRepo.addEngineListener(engineListener)
        // Восстановленные после перезапуска (Paused) и всё, что не попало в колбэки, пока экран был закрыт.
        DownloadsRepo.syncFromEngine()
        refresh()
    }

    override fun onPause() {
        DownloadsRepo.removeEngineListener(engineListener)
        super.onPause()
    }

    /**
     * Каталоги загрузок. Движок пишет в <files>/Downloads (так жёстко задано в нативном коде),
     * а Environment.DIRECTORY_DOWNLOADS на Android исторически равен "Download" — поэтому
     * смотрим оба, чтобы не потерять файлы при смене источника.
     */
    private fun downloadsDirs(): List<File> {
        val engineDir = File(getExternalFilesDir(null) ?: filesDir, "Downloads")
        val platformDir = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: engineDir
        return listOf(engineDir, platformDir).distinctBy { it.absolutePath }
    }

    /** Временный файл движка: <имя>.<id>.<uuid>.download — это ещё не готовая загрузка. */
    private val engineTempName = Regex(""".+\.\d+\.[0-9a-fA-F-]+\.download$""")

    private fun isEngineTempFile(file: File): Boolean = engineTempName.matches(file.name)

    private fun completedFiles(): List<File> =
        downloadsDirs()
            .flatMap { dir -> dir.listFiles()?.filter { it.isFile && !isEngineTempFile(it) } ?: emptyList() }
            .distinctBy { it.absolutePath }
            .sortedByDescending { it.lastModified() }

    private fun activeStructureKey(active: List<DownloadsRepo.EngineDownload>): String =
        active.joinToString(";") {
            "${it.id}:${it.status}:${it.canResume}:${it.waitingRetry}:${it.error.isNotEmpty()}"
        }

    private fun refresh() {
        if (!::listContainer.isInitialized)
            return
        val active = DownloadsRepo.engineDownloads()
        val files = completedFiles()
        listContainer.removeAllViews()
        activeHolders.clear()
        for (entry in active) {
            val holder = ActiveRow(entry)
            activeHolders[entry.id] = holder
            listContainer.addView(holder.root)
        }
        for (file in files)
            listContainer.addView(buildRow(file))
        renderedActiveKey = activeStructureKey(active)
        emptyText.visibility = if (active.isEmpty() && files.isEmpty()) View.VISIBLE else View.GONE
    }

    /**
     * Пришло обновление прогресса/статуса из native (главный поток).
     * forceRefresh=true пришёл от removed/terminal/sync/внешнего удаления файла: ключ активных строк
     * при этом может не меняться, но список готовых файлов обязан пересканироваться сразу, иначе
     * удалённая/новая строка «Загрузок» висит до переоткрытия экрана.
     */
    private fun onEngineChanged(forceRefresh: Boolean = false) {
        if (!::listContainer.isInitialized)
            return
        val active = DownloadsRepo.engineDownloads()
        if (forceRefresh || activeStructureKey(active) != renderedActiveKey) {
            // Загрузка появилась/завершилась/сменила статус или файл удалён/появился — перестраиваем
            // список целиком (завершённая становится обычной строкой файла, удалённая исчезает).
            refresh()
            return
        }
        for (entry in active)
            activeHolders[entry.id]?.bind(entry)
    }

    private fun actionButton(label: String, iconRes: Int, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            setTextColor(colorAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            // Небольшая векторная иконка слева от подписи кнопки.
            val icon = this@DownloadsActivity.resources.getDrawable(iconRes, this@DownloadsActivity.getTheme()).mutate()
            val size = dp(16)
            icon.setBounds(0, 0, size, size)
            icon.setTint(colorAccent)
            setCompoundDrawablesRelative(icon, null, null, null)
            compoundDrawablePadding = dp(4)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun actionButtonParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { marginStart = dp(2) }

    /**
     * Карточка незавершённой загрузки: имя, статус, полоса прогресса, «% · размер · скорость · потоки»,
     * ошибка движка и кнопки. Один экземпляр на id; bind() обновляет только тексты/прогресс/видимость.
     */
    private inner class ActiveRow(entry: DownloadsRepo.EngineDownload) {
        val root: LinearLayout = LinearLayout(this@DownloadsActivity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(colorCard)
                setStroke(dp(1), colorLine)
            }
            setPadding(dp(14), dp(12), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(10) }
        }

        private val nameView: TextView = TextView(this@DownloadsActivity).apply {
            setTextColor(colorText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }

        private val stateView: TextView = TextView(this@DownloadsActivity).apply {
            setTextColor(colorAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(3), 0, 0)
        }

        private val progressView: ProgressBar =
            ProgressBar(this@DownloadsActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                progressTintList = ColorStateList.valueOf(colorAccent)
                indeterminateTintList = ColorStateList.valueOf(colorAccent)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(6),
                ).apply {
                    topMargin = dp(8)
                    bottomMargin = dp(8)
                }
            }

        private val detailView: TextView = TextView(this@DownloadsActivity).apply {
            setTextColor(colorDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 2
        }

        private val errorView: TextView = TextView(this@DownloadsActivity).apply {
            setTextColor(colorDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(4), 0, 0)
            visibility = View.GONE
        }

        private val buttons: LinearLayout = LinearLayout(this@DownloadsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }

        private val pauseButton: TextView = actionButton(getString(R.string.download_action_pause), R.drawable.ic_pause) {
            if (!DownloadsRepo.pauseEngineDownload(entry.id))
                DownloadsRepo.syncFromEngine()
        }

        private val continueButton: TextView = actionButton(getString(R.string.download_action_resume), R.drawable.ic_play) {
            if (DownloadsRepo.continueEngineDownload(entry.id) < 0) {
                Toast.makeText(
                    this@DownloadsActivity,
                    getString(R.string.download_continue_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            DownloadsRepo.syncFromEngine()
        }

        private val cancelButton: TextView = actionButton(getString(R.string.download_action_cancel), R.drawable.ic_close) {
            if (DownloadsRepo.cancelEngineDownload(entry.id)) {
                Toast.makeText(
                    this@DownloadsActivity,
                    getString(R.string.download_cancelled),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            DownloadsRepo.syncFromEngine()
        }

        private val removeButton: TextView = actionButton(getString(R.string.download_action_remove), R.drawable.ic_delete) {
            DownloadsRepo.dismissEngineDownload(entry.id)
            DownloadsRepo.syncFromEngine()
        }

        init {
            root.addView(nameView)
            root.addView(stateView)
            root.addView(progressView)
            root.addView(detailView)
            root.addView(errorView)
            buttons.addView(pauseButton, actionButtonParams())
            buttons.addView(continueButton, actionButtonParams())
            buttons.addView(cancelButton, actionButtonParams())
            buttons.addView(removeButton, actionButtonParams())
            root.addView(buttons)
            bind(entry)
        }

        fun bind(entry: DownloadsRepo.EngineDownload) {
            nameView.text = entry.name.ifEmpty {
                entry.url.substringAfterLast('/').ifEmpty { getString(R.string.downloads_title) }
            }

            stateView.text = when {
                entry.isFailed -> getString(R.string.download_state_failed)
                entry.isPaused -> getString(R.string.download_state_paused)
                entry.waitingRetry -> getString(R.string.download_state_waiting)
                else -> getString(R.string.download_state_downloading)
            }

            // У Failed-загрузки движок мог записать в total_size уже полученный кусок (одиночное соединение
            // при обрыве), поэтому процент и «X из Y» для неё не показываем — только сколько успело скачаться.
            val percent = if (entry.isFailed) null else entry.percent
            val showProgress = percent != null || entry.isInProgress
            progressView.visibility = if (showProgress) View.VISIBLE else View.GONE
            if (percent != null) {
                progressView.isIndeterminate = false
                progressView.progress = (percent * 10).coerceIn(0, 1000)
            } else {
                progressView.progress = 0
                progressView.isIndeterminate = entry.isInProgress
            }

            val parts = mutableListOf<String>()
            if (percent != null)
                parts += "$percent%"
            if (entry.totalBytes > 0 && !entry.isFailed) {
                parts += getString(
                    R.string.download_detail_size_of,
                    formatSize(entry.downloadedBytes),
                    formatSize(entry.totalBytes),
                )
            } else if (entry.downloadedBytes > 0) {
                parts += formatSize(entry.downloadedBytes)
            }
            if (entry.isInProgress) {
                // Скорость: из download_updated (bytes_per_second), иначе оценка по приросту/времени.
                val speed = DownloadsRepo.speedFor(entry)
                if (speed != null && speed > 0)
                    parts += getString(R.string.download_detail_speed, formatSize(speed))
                if (entry.connections > 0)
                    parts += getString(R.string.download_detail_connections, entry.connections)
            }
            detailView.text = parts.joinToString(" · ")
            detailView.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE

            val errorLine = when {
                entry.isFailed -> listOfNotNull(
                    entry.error.takeIf { it.isNotBlank() },
                    getString(R.string.download_restart_note),
                ).joinToString(" · ")
                entry.error.isNotBlank() -> entry.error
                else -> ""
            }
            errorView.text = errorLine
            errorView.visibility = if (errorLine.isEmpty()) View.GONE else View.VISIBLE

            // Пауза возможна только для InProgress, у которого сервер отдал диапазоны с валидатором
            // (can_resume): иначе движковый pause_download — no-op.
            pauseButton.visibility = if (entry.isInProgress && entry.canResume) View.VISIBLE else View.GONE
            // «Продолжить»: Paused (включая зависшие — движок ставит их на паузу с ошибкой) и Failed.
            continueButton.visibility = if (entry.isPaused || entry.isFailed) View.VISIBLE else View.GONE
            cancelButton.visibility = if (entry.isActive) View.VISIBLE else View.GONE
            removeButton.visibility = if (entry.isFailed) View.VISIBLE else View.GONE
        }
    }

    private fun buildRow(file: File): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(colorCard)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { openFile(file) }
            setOnLongClickListener {
                showActions(file)
                true
            }
        }
        // Иконка файла слева, чтобы список не был голым текстом.
        row.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_download)
                setColorFilter(colorAccent)
                alpha = 0.9f
            },
            LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(12) },
        )
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val name = TextView(this).apply {
            text = file.name
            setTextColor(colorText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            maxLines = 2
        }
        val meta = TextView(this).apply {
            text = "${formatSize(file.length())} · ${formatDate(file.lastModified())}"
            setTextColor(colorDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(3), 0, 0)
        }
        texts.addView(name)
        texts.addView(meta)
        row.addView(texts)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(8))
            addView(row)
        }
        return container
    }

    private fun showActions(file: File) {
        val items = listOf(
            LucentDialogs.Item(getString(R.string.download_open), subtitle = file.name, iconRes = R.drawable.ic_download),
            LucentDialogs.Item(getString(R.string.download_share), iconRes = R.drawable.ic_share),
            LucentDialogs.Item(getString(R.string.download_delete), iconRes = R.drawable.ic_close),
        )
        LucentDialogs.sheet(this, file.name, items) { index ->
            when (index) {
                0 -> openFile(file)
                1 -> shareFile(file)
                2 -> deleteFile(file)
            }
        }
    }

    private fun mimeTypeFor(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "zip" -> "application/zip"
            "txt" -> "text/plain"
            "html", "htm" -> "text/html"
            "json" -> "application/json"
            else -> "*/*"
        }
    }

    private fun fileUri(file: File): Uri {
        return FileProvider.getUriForFile(this, "$packageName.files", file)
    }

    private fun openFile(file: File) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(fileUri(file), mimeTypeFor(file.name))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (error: Exception) {
            Log.w("LadybirdDownloads", "не удалось открыть ${file.name}: ${error.message}")
            Toast.makeText(this, getString(R.string.download_no_app), Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareFile(file: File) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeTypeFor(file.name)
                putExtra(Intent.EXTRA_STREAM, fileUri(file))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, getString(R.string.download_share)))
        } catch (error: Exception) {
            Log.w("LadybirdDownloads", "не удалось поделиться ${file.name}: ${error.message}")
        }
    }

    private fun deleteFile(file: File) {
        val removed = try {
            file.delete()
        } catch (error: Exception) {
            Log.w("LadybirdDownloads", "не удалось удалить ${file.name}: ${error.message}")
            false
        }
        Toast.makeText(
            this,
            if (removed) getString(R.string.downloads_deleted) else getString(R.string.downloads_delete_failed),
            Toast.LENGTH_SHORT,
        ).show()
        refresh()
    }

    private fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("КБ", "МБ", "ГБ")
        var value = bytes / 1024.0
        var index = 0
        while (value >= 1024 && index < units.size - 1) {
            value /= 1024
            index++
        }
        return String.format(Locale.US, "%.1f %s", value, units[index])
    }

    private fun formatDate(timestamp: Long): String {
        return SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))
    }
}
