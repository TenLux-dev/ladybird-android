/*
 * «Песочница на виду»: экран для опытных — какие процессы браузера живы, как они защищены
 * (seccomp / W^X), сколько памяти и времени работает каждый, демо-кнопка «Убить» у WebContent
 * и блок «Нарушения» (188): счётчики fatal / W^X / deny и последние записи ring из общего файла
 * sandbox-stats.bin, который sandbox-процессы пишут атомиками из обработчика SIGSYS.
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class SandboxActivity : Activity() {

    private enum class Role { UI, WEB_CONTENT, COMPOSITOR, REQUEST_SERVER, IMAGE_DECODER, MEDIA_SERVER, AUDIO_SERVER, CAMERA_SERVER, OTHER }

    private data class EngineTabInfo(val title: String, val url: String)

    /** Сведения движка о процессе (из ProcessSnapshot через JNI): вкладки/URL/private. */
    private data class EngineInfo(
        val serviceName: String,
        val isPrivate: Boolean,
        val tabs: List<EngineTabInfo>,
        val frames: List<String>,
    )

    private data class ProcRow(
        val pid: Int,
        val processName: String,
        val slotName: String,
        val role: Role,
        val pssKb: Int,
        val uptimeSeconds: Long?,
        val engine: EngineInfo? = null,
    )

    /** 188: запись ring из sandbox-stats.bin (файл общий для всех sandbox-процессов приложения). */
    private data class ViolationRecord(
        val slotLabel: String,
        val timestampNs: Long,
        val syscallNr: Int,
        val error: Int,
        val pid: Int,
        val kind: Int,
        val syscallName: String,
    )

    /** 188: слот процесса в sandbox-stats.bin: роль, pid, фактическое состояние фильтра и счётчики. */
    private data class SlotStats(
        val label: String,
        val pid: Int,
        val state: Int,
        val profile: Int,
        val total: Long,
        val fatal: Long,
        val wx: Long,
        val deny: Long,
    )

    private data class SandboxStats(
        val slots: List<SlotStats>,
        val records: List<ViolationRecord>,
    )

    private val colorBg by lazy { ThemeHelper.palette(this).bg }
    private val colorCard by lazy { ThemeHelper.palette(this).sheet }
    private val colorLine by lazy { ThemeHelper.palette(this).line }
    private val colorText by lazy { ThemeHelper.palette(this).text }
    private val colorDim by lazy { ThemeHelper.palette(this).dim }
    private val colorAccent by lazy { ThemeHelper.palette(this).accent }
    private val colorAccentSoft by lazy { ThemeHelper.palette(this).accentSoft }

    private lateinit var summaryContainer: LinearLayout
    private lateinit var processesContainer: LinearLayout
    private lateinit var emptyText: TextView
    private lateinit var violationsTotals: TextView
    private lateinit var violationsCounting: TextView
    private lateinit var violationsBreakdown: TextView
    private lateinit var violationsLog: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val refreshExecutor = Executors.newSingleThreadExecutor()
    private val refreshRunning = AtomicBoolean(false)
    private var started = false

    /** Когда экран впервые увидел pid — запасной uptime, если /proc недоступен. */
    private val seenAt = HashMap<Int, Long>()
    private val cards = HashMap<Int, ProcessCard>()
    private var currentRows: List<ProcRow> = emptyList()

    private val refreshRunnable = object : Runnable {
        override fun run() {
            refreshProcesses()
            if (started)
                handler.postDelayed(this, REFRESH_INTERVAL_MS)
        }
    }

    private inner class ProcessCard(val pid: Int) {
        val root: LinearLayout = card()
        val title: TextView = TextView(this@SandboxActivity).apply {
            setTextColor(colorText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
        val badge: TextView = TextView(this@SandboxActivity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
        val meta: TextView = TextView(this@SandboxActivity).apply {
            setTextColor(colorDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(4), 0, 0)
        }
        val tabs: TextView = TextView(this@SandboxActivity).apply {
            setTextColor(colorText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(0f, 1.15f)
            visibility = View.GONE
        }
        val kill: TextView = TextView(this@SandboxActivity).apply {
            setTextColor(colorAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(colorAccentSoft)
                setStroke(dp(1), colorAccent)
            }
            isClickable = true
            isFocusable = true
        }

        init {
            val header = LinearLayout(this@SandboxActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            header.addView(
                badge,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(8)
                },
            )
            root.addView(header)
            root.addView(meta)
            root.addView(tabs)
            root.addView(
                kill,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(10)
                },
            )
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(ThemeHelper.wrap(LocaleHelper.wrap(newBase)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeHelper.themeRes(this))
        super.onCreate(savedInstanceState)
        ThemeHelper.applySystemBars(this)
        window.statusBarColor = colorBg
        window.navigationBarColor = colorBg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorBg)
        }
        root.addView(buildTopBar())

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(28))
        }
        val scroll = ScrollView(this).apply { addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        body.addView(
            TextView(this).apply {
                text = getString(R.string.sandbox_hint)
                setTextColor(colorDim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(6), dp(4), dp(6), dp(8))
                setLineSpacing(0f, 1.15f)
            },
        )

        body.addView(section(getString(R.string.sandbox_section_protection)))
        summaryContainer = card()
        body.addView(summaryContainer)

        body.addView(section(getString(R.string.sandbox_section_processes)))
        processesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(processesContainer)

        emptyText = TextView(this).apply {
            text = getString(R.string.sandbox_empty)
            setTextColor(colorDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(6), dp(4), dp(6), dp(8))
            visibility = View.GONE
        }
        body.addView(emptyText)

        // 188: блок «Нарушения» — счётчики из sandbox-stats.bin и последние записи ring.
        body.addView(section(getString(R.string.sandbox_section_violations)))
        val violationsCard = card()
        violationsTotals = TextView(this).apply {
            setTextColor(colorText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
        violationsCounting = TextView(this).apply {
            setTextColor(colorDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(0f, 1.15f)
        }
        violationsBreakdown = TextView(this).apply {
            setTextColor(colorText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(10), 0, 0)
            setLineSpacing(0f, 1.2f)
        }
        violationsLog = TextView(this).apply {
            setTextColor(colorText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(10), 0, 0)
            setLineSpacing(0f, 1.2f)
            setTypeface(Typeface.MONOSPACE)
        }
        violationsCard.addView(violationsTotals)
        violationsCard.addView(violationsCounting)
        violationsCard.addView(violationsBreakdown)
        violationsCard.addView(violationsLog)
        body.addView(violationsCard)

        setContentView(root)
        rebuildSummary()
        renderViolations(null)
    }

    override fun onStart() {
        super.onStart()
        started = true
        handler.removeCallbacks(refreshRunnable)
        handler.post(refreshRunnable)
    }

    override fun onStop() {
        started = false
        handler.removeCallbacks(refreshRunnable)
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacks(refreshRunnable)
        refreshExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(16), dp(8))
            setBackgroundColor(colorBg)
        }
        val back = ImageView(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            setColorFilter(colorText)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            alpha = 0.9f
            contentDescription = getString(R.string.settings_back)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { finish() }
        }
        bar.addView(back)
        bar.addView(
            TextView(this).apply {
                text = getString(R.string.sandbox_title)
                setTextColor(colorText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            },
        )
        return bar
    }

    private fun section(title: String): TextView = TextView(this).apply {
        text = title.uppercase(Locale.getDefault())
        setTextColor(colorDim)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        letterSpacing = 0.06f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(6), dp(18), dp(6), dp(8))
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(colorCard)
            setStroke(dp(1), colorLine)
        }
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun flagsDir(): File = getExternalFilesDir(null) ?: filesDir

    private fun rebuildSummary() {
        summaryContainer.removeAllViews()
        val dir = flagsDir()
        val webContentOn = !File(dir, WEB_CONTENT_OFF_FLAG).exists()
        addSummaryLine(
            if (webContentOn) getString(R.string.sandbox_summary_webcontent_on) else getString(R.string.sandbox_summary_webcontent_off),
            if (webContentOn) colorText else colorDim,
        )
        for ((name, flag) in WX_SERVICES) {
            val on = !File(dir, flag).exists()
            val line = if (on)
                getString(R.string.sandbox_summary_wx_on, name)
            else
                getString(R.string.sandbox_summary_wx_off, name, flag)
            addSummaryLine(line, if (on) colorText else colorDim)
        }
        addSummaryLine(getString(R.string.sandbox_summary_note), colorDim, topPadding = 10, sizeSp = 12.5f)
    }

    private fun addSummaryLine(text: String, color: Int, topPadding: Int = 0, sizeSp: Float = 14f) {
        summaryContainer.addView(
            TextView(this).apply {
                this.text = text
                setTextColor(color)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
                setPadding(0, dp(topPadding), 0, 0)
                setLineSpacing(0f, 1.15f)
            },
        )
    }

    private fun refreshProcesses() {
        if (!refreshRunning.compareAndSet(false, true))
            return
        // JNI-снимок движка (вкладки/URL) — ТОЛЬКО с main-потока: там живёт event loop ProcessManager
        // (ProcessManager::verify_event_loop). Сам обход view/процессов быстрый.
        val snapshotJson = try {
            SandboxBridge.nativeSnapshotJson()
        } catch (_: Throwable) {
            "[]"
        }
        // Private-вкладки в этом порте — только Kotlin-флаг (engine-сессия не private): берём их URL
        // у LadybirdActivity (main-поток), чтобы замаскировать карточки таких процессов.
        val privateUrls = try {
            LadybirdActivity.sandboxPrivateTabUrls()
        } catch (_: Throwable) {
            emptySet()
        }
        refreshExecutor.execute {
            val rows = try {
                collectProcesses(snapshotJson, privateUrls)
            } catch (_: Throwable) {
                emptyList()
            }
            // 188: общий файл статистики нарушений читаем в фоне вместе со списком процессов.
            val stats = try {
                readSandboxStats()
            } catch (_: Throwable) {
                null
            }
            handler.post {
                refreshRunning.set(false)
                if (!isFinishing && !isDestroyed) {
                    render(rows)
                    renderViolations(stats)
                }
            }
        }
    }

    /** JSON от SandboxBridge.nativeSnapshotJson(): [{serviceName, isPrivate, tabs:[{title,url}], frames:[{url}]}]. */
    private fun parseEngineSnapshot(snapshotJson: String): HashMap<String, EngineInfo> {
        val result = HashMap<String, EngineInfo>()
        try {
            val array = org.json.JSONArray(snapshotJson)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val serviceName = obj.optString("serviceName", "")
                if (serviceName.isEmpty())
                    continue
                val tabs = ArrayList<EngineTabInfo>()
                obj.optJSONArray("tabs")?.let { tabsArray ->
                    for (j in 0 until tabsArray.length()) {
                        val tab = tabsArray.optJSONObject(j) ?: continue
                        tabs.add(EngineTabInfo(tab.optString("title", ""), tab.optString("url", "")))
                    }
                }
                val frames = ArrayList<String>()
                obj.optJSONArray("frames")?.let { framesArray ->
                    for (j in 0 until framesArray.length()) {
                        val frame = framesArray.optJSONObject(j) ?: continue
                        val url = frame.optString("url", "")
                        if (url.isNotEmpty())
                            frames.add(url)
                    }
                }
                result[serviceName] = EngineInfo(
                    serviceName = serviceName,
                    isPrivate = obj.optBoolean("isPrivate", false),
                    tabs = tabs,
                    frames = frames,
                )
            }
        } catch (_: Throwable) {
        }
        return result
    }

    private fun collectProcesses(snapshotJson: String, privateUrls: Set<String>): List<ProcRow> {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return emptyList()
        val infos = try {
            am.getRunningAppProcesses()
        } catch (_: Throwable) {
            null
        } ?: return emptyList()
        val pids = infos.map { it.pid }.toIntArray()
        val memInfos = if (pids.isNotEmpty()) {
            try {
                am.getProcessMemoryInfo(pids)
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        val serviceSince = HashMap<String, Long>()
        try {
            for (service in am.getRunningServices(Int.MAX_VALUE)) {
                val procName = service.process ?: continue
                val since = service.activeSince
                if (since > 0L) {
                    val prev = serviceSince[procName]
                    if (prev == null || since < prev)
                        serviceSince[procName] = since
                }
            }
        } catch (_: Throwable) {
        }
        val nowMs = SystemClock.elapsedRealtime()
        val hz = try {
            android.system.Os.sysconf(android.system.OsConstants._SC_CLK_TCK)
        } catch (_: Throwable) {
            100L
        }
        val engineByService = parseEngineSnapshot(snapshotJson)
        if (privateUrls.isNotEmpty()) {
            for ((name, info) in engineByService) {
                if (info.isPrivate)
                    continue
                if (info.tabs.any { it.url in privateUrls })
                    engineByService[name] = info.copy(isPrivate = true)
            }
        }
        val alive = pids.toSet()
        seenAt.keys.retainAll(alive)
        val rows = ArrayList<ProcRow>(infos.size)
        infos.forEachIndexed { index, info ->
            val slot = slotNameOf(info.processName)
            val role = roleForSlot(slot)
            val pssKb = memInfos?.getOrNull(index)?.totalPss ?: -1
            val seen = seenAt.getOrPut(info.pid) { nowMs }
            // /proc/<pid>/stat другого pid приложению на Android 12 не читается (hidepid):
            // для helper-процессов uptime берём из RunningServiceInfo.activeSince (elapsedRealtime).
            val since = serviceSince[info.processName]
            val uptime = when {
                since != null && nowMs >= since -> (nowMs - since) / 1000L
                else -> readProcUptimeSeconds(info.pid, nowMs, hz) ?: ((nowMs - seen) / 1000L)
            }
            val engine = if (slot.isEmpty()) null else engineByService[slot]
            rows.add(ProcRow(info.pid, info.processName, slot, role, pssKb, uptime, engine))
        }
        return rows.sortedWith(
            compareBy(
                { ROLE_ORDER[it.role] ?: 50 },
                { if (it.role == Role.WEB_CONTENT) (it.slotName.removePrefix("WebContent").toIntOrNull() ?: 0) else 0 },
                { it.pid },
            ),
        )
    }

    /** starttime (поле 22) из /proc/<pid>/stat, вычитая из uptime системы. null — если /proc недоступен. */
    private fun readProcUptimeSeconds(pid: Int, nowMs: Long, hz: Long): Long? {
        return try {
            val stat = File("/proc/$pid/stat").readText()
            val close = stat.lastIndexOf(')')
            if (close < 0)
                return null
            val fields = stat.substring(close + 2).trim().split(' ')
            val startTicks = fields.getOrNull(19)?.toLongOrNull() ?: return null
            val startSeconds = startTicks.toDouble() / (if (hz > 0L) hz else 100L).toDouble()
            val uptime = nowMs / 1000.0 - startSeconds
            if (uptime < 0) 0L else uptime.toLong()
        } catch (_: Throwable) {
            null
        }
    }

    private fun render(rows: List<ProcRow>) {
        currentRows = rows
        rebuildSummary()

        val livePids = rows.map { it.pid }.toSet()
        val iterator = cards.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key !in livePids) {
                processesContainer.removeView(entry.value.root)
                iterator.remove()
            }
        }

        emptyText.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE

        for (row in rows) {
            val card = cards.getOrPut(row.pid) { ProcessCard(row.pid) }
            bindCard(card, row)
            if (card.root.parent == null)
                processesContainer.addView(card.root)
        }

        for (i in rows.indices) {
            val card = cards.getValue(rows[i].pid)
            if (processesContainer.getChildAt(i) !== card.root) {
                processesContainer.removeAllViews()
                for (r in rows)
                    processesContainer.addView(cards.getValue(r.pid).root)
                break
            }
        }
        while (processesContainer.childCount > rows.size)
            processesContainer.removeViewAt(processesContainer.childCount - 1)
    }

    private fun bindCard(card: ProcessCard, row: ProcRow) {
        val name = displayNameFor(row)
        card.title.text = name

        val dir = flagsDir()
        val wxFlag = wxFlagFor(row.role)
        val badgeText: String
        val badgeAccent: Boolean
        when {
            row.role == Role.WEB_CONTENT -> {
                val on = !File(dir, WEB_CONTENT_OFF_FLAG).exists()
                badgeText = getString(if (on) R.string.sandbox_badge_seccomp_on else R.string.sandbox_badge_seccomp_off)
                badgeAccent = on
            }
            wxFlag != null -> {
                val on = !File(dir, wxFlag).exists()
                badgeText = getString(if (on) R.string.sandbox_badge_wx_on else R.string.sandbox_badge_wx_off)
                badgeAccent = on
            }
            else -> {
                badgeText = getString(R.string.sandbox_badge_none)
                badgeAccent = false
            }
        }
        card.badge.text = badgeText
        card.badge.setTextColor(if (badgeAccent) colorAccent else colorDim)

        card.meta.text = getString(
            R.string.sandbox_process_meta,
            row.pid,
            memoryText(row.pssKb),
            uptimeText(row.uptimeSeconds),
        )

        val engine = row.engine
        if (row.role == Role.WEB_CONTENT && engine != null) {
            card.tabs.visibility = View.VISIBLE
            card.tabs.text = engineTabsText(engine)
        } else {
            card.tabs.visibility = View.GONE
            card.tabs.text = ""
        }

        val canKill = row.role == Role.WEB_CONTENT
        card.kill.visibility = if (canKill) View.VISIBLE else View.GONE
        if (canKill) {
            card.kill.text = getString(R.string.sandbox_kill)
            card.kill.contentDescription = getString(R.string.sandbox_kill_content_desc, name)
            card.kill.setOnClickListener { confirmKill(row.pid, name) }
        } else {
            card.kill.setOnClickListener(null)
        }
    }

    /** Текст «какая вкладка/сайт в процессе» для карточки WebContent. Private не раскрываем. */
    private fun engineTabsText(engine: EngineInfo): String {
        if (engine.isPrivate)
            return getString(R.string.sandbox_private_tab)
        val lines = ArrayList<String>()
        val shown = engine.tabs.take(3)
        for (tab in shown) {
            val host = hostOf(tab.url)
            val title = tab.title.trim().ifEmpty { host.ifEmpty { tab.url } }
            lines.add(if (host.isNotEmpty() && title != host) getString(R.string.sandbox_tab_line, title, host) else title)
        }
        if (engine.tabs.size > shown.size)
            lines.add(getString(R.string.sandbox_more_tabs, engine.tabs.size - shown.size))
        if (lines.isEmpty() && engine.frames.isNotEmpty()) {
            val hosts = engine.frames.map { hostOf(it).ifEmpty { it } }.distinct().take(3)
            lines.add(getString(R.string.sandbox_frames_line, hosts.joinToString(", ")))
        }
        if (lines.isEmpty())
            lines.add(getString(R.string.sandbox_spare))
        return lines.joinToString("\n")
    }

    private fun hostOf(url: String): String {
        if (url.isEmpty())
            return ""
        val scheme = url.indexOf("://")
        val start = if (scheme >= 0) scheme + 3 else 0
        var end = url.length
        for (sep in charArrayOf('/', '?', '#')) {
            val at = url.indexOf(sep, start)
            if (at in start until end)
                end = at
        }
        var host = url.substring(start, end)
        val at = host.lastIndexOf('@')
        if (at >= 0)
            host = host.substring(at + 1)
        if (host.startsWith("www."))
            host = host.removePrefix("www.")
        return host
    }

    private fun slotNameOf(processName: String): String =
        if (processName == packageName) "" else processName.substringAfter(':', missingDelimiterValue = processName)

    private fun roleForSlot(slot: String): Role {
        if (slot.isEmpty())
            return Role.UI
        if (slot == "WebContent" || (slot.startsWith("WebContent") && slot.length > "WebContent".length && slot.substring("WebContent".length).all { it.isDigit() }))
            return Role.WEB_CONTENT
        return when (slot) {
            "Compositor" -> Role.COMPOSITOR
            "RequestServer" -> Role.REQUEST_SERVER
            "ImageDecoder" -> Role.IMAGE_DECODER
            "MediaServer" -> Role.MEDIA_SERVER
            "AudioServer" -> Role.AUDIO_SERVER
            "CameraServer" -> Role.CAMERA_SERVER
            else -> Role.OTHER
        }
    }

    private fun roleForProcessName(processName: String): Role = roleForSlot(slotNameOf(processName))

    private fun displayNameFor(row: ProcRow): String = when (row.role) {
        Role.UI -> getString(R.string.sandbox_role_ui)
        Role.WEB_CONTENT -> if (row.slotName == "WebContent") "WebContent" else "WebContent " + row.slotName.removePrefix("WebContent")
        else -> row.slotName
    }

    private fun wxFlagFor(role: Role): String? = when (role) {
        Role.COMPOSITOR -> "sandbox-compositor-wx-off.flag"
        Role.REQUEST_SERVER -> "sandbox-requestserver-wx-off.flag"
        Role.IMAGE_DECODER -> "sandbox-imagedecoder-wx-off.flag"
        Role.MEDIA_SERVER -> "sandbox-mediaserver-wx-off.flag"
        Role.AUDIO_SERVER -> "sandbox-audioserver-wx-off.flag"
        Role.CAMERA_SERVER -> "sandbox-cameraserver-wx-off.flag"
        else -> null
    }

    private fun memoryText(pssKb: Int): String {
        if (pssKb <= 0)
            return getString(R.string.sandbox_value_unknown)
        val mb = pssKb / 1024.0
        return if (mb >= 1024.0)
            getString(R.string.sandbox_memory_gb, String.format(Locale.getDefault(), "%.1f", mb / 1024.0))
        else
            getString(R.string.sandbox_memory_mb, Math.round(mb).toInt().coerceAtLeast(1))
    }

    private fun uptimeText(seconds: Long?): String {
        val total = seconds?.coerceAtLeast(0L) ?: return getString(R.string.sandbox_value_unknown)
        return when {
            total < 60L -> getString(R.string.sandbox_uptime_sec, total.toInt())
            total < 3600L -> getString(R.string.sandbox_uptime_min, (total / 60L).toInt())
            else -> getString(R.string.sandbox_uptime_hm, (total / 3600L).toInt(), ((total % 3600L) / 60L).toInt())
        }
    }

    private fun confirmKill(pid: Int, displayName: String) {
        val row = currentRows.firstOrNull { it.pid == pid } ?: return
        if (row.role != Role.WEB_CONTENT || pid == android.os.Process.myPid())
            return
        LucentDialogs.confirm(
            this,
            getString(R.string.sandbox_kill_confirm_title, displayName),
            getString(R.string.sandbox_kill_confirm_message),
            getString(R.string.sandbox_kill_confirm_positive),
        ) { killWebContent(pid, displayName, row.processName) }
    }

    private fun killWebContent(pid: Int, displayName: String, expectedProcessName: String) {
        if (pid == android.os.Process.myPid())
            return
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        // Перечитываем список прямо перед kill: pid мог умереть или переиспользоваться.
        val live = try {
            am.getRunningAppProcesses()
        } catch (_: Throwable) {
            null
        } ?: return
        val info = live.firstOrNull { it.pid == pid }
        if (info == null || info.processName != expectedProcessName || roleForProcessName(info.processName) != Role.WEB_CONTENT) {
            Toast.makeText(this, getString(R.string.sandbox_kill_failed_toast, displayName), Toast.LENGTH_SHORT).show()
            return
        }
        try {
            android.os.Process.sendSignal(pid, android.system.OsConstants.SIGKILL)
            // 187: это демо для опытных — LadybirdActivity покажет шторку «Страница упала»,
            // даже если она сейчас на паузе под экраном песочницы (а не тихий фоновый путь).
            LadybirdActivity.sandboxDemoKillAtMs = SystemClock.elapsedRealtime()
            Toast.makeText(this, getString(R.string.sandbox_killed_toast, displayName), Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
            Toast.makeText(this, getString(R.string.sandbox_kill_failed_toast, displayName), Toast.LENGTH_SHORT).show()
        }
        handler.postDelayed({ if (started) refreshProcesses() }, 300L)
        // Вернуть браузер на передний план: если умер процесс активной вкладки, там уже шторка;
        // если резервный/скрытый — просто браузер, как и было (тихо).
        handler.postDelayed({ bringBrowserToFront() }, 700L)
    }

    private fun bringBrowserToFront() {
        if (isFinishing || isDestroyed)
            return
        try {
            val intent = android.content.Intent(this, LadybirdActivity::class.java).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 188: статистика нарушений песочницы. Файл sandbox-stats.bin лежит во внутреннем filesDir и
    // пишется всеми sandbox-процессами через MAP_SHARED (LibSandbox/SandboxStats.h — та же раскладка).
    // ---------------------------------------------------------------------------------------------

    private fun readSandboxStats(): SandboxStats? {
        val file = File(filesDir, STATS_FILE_NAME)
        if (!file.isFile)
            return null
        val bytes = try {
            file.readBytes()
        } catch (_: Throwable) {
            return null
        }
        if (bytes.size < STATS_HEADER_SIZE)
            return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (buffer.getLong(0) != STATS_MAGIC || buffer.getInt(8) != STATS_VERSION)
            return null
        val slotCount = buffer.getInt(12)
        val ringSize = buffer.getInt(16)
        if (slotCount <= 0 || slotCount > MAX_SLOTS || ringSize <= 0 || ringSize > MAX_RING_SIZE)
            return null
        if (bytes.size < STATS_HEADER_SIZE + slotCount * STATS_SLOT_SIZE)
            return null
        val slots = ArrayList<SlotStats>()
        val records = ArrayList<ViolationRecord>()
        for (index in 0 until slotCount) {
            val base = STATS_HEADER_SIZE + index * STATS_SLOT_SIZE
            val ownerPid = buffer.getInt(base)
            if (ownerPid == 0)
                continue
            val state = buffer.getInt(base + 4)
            if (state == STATE_EMPTY)
                continue
            val profile = buffer.getInt(base + 8)
            val label = readFixedString(buffer, base + STATS_LABEL_OFFSET, STATS_LABEL_SIZE).ifEmpty { "PID $ownerPid" }
            val total = buffer.getLong(base + 24)
            val fatal = buffer.getLong(base + 32)
            val wx = buffer.getLong(base + 40)
            val deny = buffer.getLong(base + 48)
            slots.add(SlotStats(label, ownerPid, state, profile, total, fatal, wx, deny))
            for (ringIndex in 0 until ringSize) {
                val entryBase = base + STATS_RING_OFFSET + ringIndex * STATS_ENTRY_SIZE
                val seq = buffer.getLong(entryBase)
                if (seq == 0L || (seq and 1L) != 0L)
                    continue
                val timestampNs = buffer.getLong(entryBase + 8)
                val syscallNr = buffer.getInt(entryBase + 16)
                val error = buffer.getInt(entryBase + 20)
                val pid = buffer.getInt(entryBase + 24)
                val kind = buffer.getInt(entryBase + 28)
                val name = readFixedString(buffer, entryBase + STATS_ENTRY_NAME_OFFSET, STATS_ENTRY_NAME_SIZE)
                // seqlock: пока читали поля, запись не должна была начаться заново.
                if (buffer.getLong(entryBase) != seq)
                    continue
                records.add(ViolationRecord(label, timestampNs, syscallNr, error, pid, kind, name))
            }
        }
        records.sortByDescending { it.timestampNs }
        return SandboxStats(slots, records)
    }

    private fun readFixedString(buffer: ByteBuffer, offset: Int, maxLength: Int): String {
        val bytes = ByteArray(maxLength)
        var length = 0
        while (length < maxLength) {
            val value = buffer.get(offset + length)
            if (value == 0.toByte())
                break
            bytes[length] = value
            length++
        }
        return String(bytes, 0, length, Charsets.UTF_8)
    }

    private fun renderViolations(stats: SandboxStats?) {
        if (!::violationsTotals.isInitialized)
            return
        val countingOn = File(flagsDir(), COUNT_FLAG).exists()
        val countingText = getString(if (countingOn) R.string.sandbox_violations_counting_on else R.string.sandbox_violations_counting_off)
        if (stats == null) {
            violationsTotals.text = getString(R.string.sandbox_violations_empty)
            violationsTotals.setTextColor(colorDim)
            violationsCounting.text = countingText
            violationsBreakdown.text = ""
            violationsBreakdown.visibility = View.GONE
            violationsLog.text = getString(R.string.sandbox_violations_empty_hint)
            violationsLog.setTextColor(colorDim)
            return
        }
        var total = 0L
        var fatal = 0L
        var wx = 0L
        var deny = 0L
        for (slot in stats.slots) {
            total += slot.total
            fatal += slot.fatal
            wx += slot.wx
            deny += slot.deny
        }
        violationsTotals.text = getString(R.string.sandbox_violations_totals, total, fatal, wx, deny)
        violationsTotals.setTextColor(if (fatal > 0) colorAccent else colorText)
        violationsCounting.text = countingText

        val alive = currentRows.map { it.pid }.toSet()
        val shownSlots = stats.slots
            .filter { it.total > 0 || alive.contains(it.pid) || it.state == STATE_FAILED || it.state == STATE_INSTALLING }
            .sortedWith(compareByDescending<SlotStats> { it.total }.thenBy { it.pid })
        if (shownSlots.isEmpty()) {
            violationsBreakdown.text = ""
            violationsBreakdown.visibility = View.GONE
        } else {
            val text = StringBuilder(getString(R.string.sandbox_violations_by_process))
            for (slot in shownSlots) {
                text.append('\n')
                text.append(
                    getString(
                        R.string.sandbox_violations_process_line,
                        slotDisplayName(slot.label),
                        slot.pid,
                        slotStateText(slot, alive.contains(slot.pid)),
                        slot.fatal,
                        slot.wx,
                        slot.deny,
                    ),
                )
            }
            violationsBreakdown.text = text.toString()
            violationsBreakdown.visibility = View.VISIBLE
        }

        if (stats.records.isEmpty()) {
            violationsLog.text = getString(R.string.sandbox_violations_none)
            violationsLog.setTextColor(colorDim)
            return
        }
        val log = StringBuilder(getString(R.string.sandbox_violations_recent))
        for (record in stats.records.take(MAX_LOG_RECORDS)) {
            log.append('\n')
            log.append(formatViolationRecord(record))
        }
        violationsLog.text = log.toString()
        violationsLog.setTextColor(colorText)
    }

    private fun slotDisplayName(label: String): String {
        if (label.startsWith("WebContent") && label.length > "WebContent".length && label.substring("WebContent".length).all { it.isDigit() })
            return "WebContent " + label.removePrefix("WebContent")
        return label
    }

    private fun slotStateText(slot: SlotStats, alive: Boolean): String {
        val stateText = when (slot.state) {
            STATE_ACTIVE -> getString(R.string.sandbox_violations_state_active)
            STATE_INSTALLING -> getString(R.string.sandbox_violations_state_installing)
            STATE_DISABLED -> getString(R.string.sandbox_violations_state_disabled)
            STATE_FAILED -> getString(R.string.sandbox_violations_state_failed)
            else -> getString(R.string.sandbox_value_unknown)
        }
        if (alive)
            return stateText
        // Слот умершего процесса остаётся с его счётчиками: это важно для фатальных нарушений (exit 159).
        return getString(R.string.sandbox_violations_state_exited) + " (" + stateText + ")"
    }

    private fun formatViolationRecord(record: ViolationRecord): String {
        val time = if (record.timestampNs > 0L) TIME_FORMAT.format(Date(record.timestampNs / 1_000_000L)) else "--:--:--"
        val syscall = if (record.syscallName.isNotEmpty() && record.syscallName != "unknown") {
            getString(R.string.sandbox_violations_syscall, record.syscallName, record.syscallNr)
        } else {
            getString(R.string.sandbox_violations_syscall_unknown, record.syscallNr)
        }
        val kind = when (record.kind) {
            KIND_FATAL -> getString(R.string.sandbox_violations_kind_fatal)
            KIND_WX -> getString(R.string.sandbox_violations_kind_wx)
            else -> getString(R.string.sandbox_violations_kind_deny, record.error)
        }
        return getString(R.string.sandbox_violations_log_line, time, slotDisplayName(record.slotLabel), record.pid, syscall, kind)
    }

    private companion object {
        const val REFRESH_INTERVAL_MS = 1500L
        const val WEB_CONTENT_OFF_FLAG = "sandbox-webcontent-off.flag"
        // 188: раскладка sandbox-stats.bin (LibSandbox/SandboxStats.h) и имя флага подсчёта errno-отказов.
        const val STATS_FILE_NAME = "sandbox-stats.bin"
        const val COUNT_FLAG = "sandbox-count.flag"
        const val STATS_MAGIC = 0x4C42535354415431L
        const val STATS_VERSION = 1
        const val STATS_HEADER_SIZE = 32
        const val STATS_SLOT_SIZE = 2128
        const val STATS_LABEL_OFFSET = 56
        const val STATS_LABEL_SIZE = 24
        const val STATS_RING_OFFSET = 80
        const val STATS_ENTRY_SIZE = 64
        const val STATS_ENTRY_NAME_OFFSET = 32
        const val STATS_ENTRY_NAME_SIZE = 24
        const val STATE_EMPTY = 0
        const val STATE_INSTALLING = 1
        const val STATE_ACTIVE = 2
        const val STATE_DISABLED = 3
        const val STATE_FAILED = 4
        const val KIND_FATAL = 0
        const val KIND_WX = 1
        const val MAX_SLOTS = 64
        const val MAX_RING_SIZE = 256
        const val MAX_LOG_RECORDS = 15
        val TIME_FORMAT = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val WX_SERVICES = listOf(
            "Compositor" to "sandbox-compositor-wx-off.flag",
            "RequestServer" to "sandbox-requestserver-wx-off.flag",
            "ImageDecoder" to "sandbox-imagedecoder-wx-off.flag",
            "MediaServer" to "sandbox-mediaserver-wx-off.flag",
            "AudioServer" to "sandbox-audioserver-wx-off.flag",
            "CameraServer" to "sandbox-cameraserver-wx-off.flag",
        )
        val ROLE_ORDER = mapOf(
            Role.UI to 0,
            Role.WEB_CONTENT to 1,
            Role.COMPOSITOR to 20,
            Role.REQUEST_SERVER to 21,
            Role.IMAGE_DECODER to 22,
            Role.MEDIA_SERVER to 23,
            Role.AUDIO_SERVER to 24,
            Role.CAMERA_SERVER to 25,
            Role.OTHER to 40,
        )
    }
}
