package tech.tenlux.ladybird

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * 0.6 «Пускач» MVP-1a: минимальный экран-плеер (Velvet dark).
 * Список 10 пресетов, тап по станции = play; кнопки «Играть/Пауза» и «Стоп»; статус.
 * SAF / «+ Добавить» / виджет — шаг (B) / 1b.
 */
class RadioActivity : AppCompatActivity() {
    private lateinit var stations: List<RadioStation>
    private val rows = HashMap<String, Pair<TextView, TextView>>()
    private val activeMap = HashMap<String, Boolean>()
    private lateinit var status: TextView
    private lateinit var toggleBtn: Button
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refreshUi()
            handler.postDelayed(this, 500)
        }
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics,
    ).toInt()

    private val colBg = Color.parseColor("#0B0B10")
    private val colCard = Color.parseColor("#1A1A24")
    private val colCardActive = Color.parseColor("#241E3A")
    private val colText = Color.parseColor("#F2F0FA")
    private val colDim = Color.parseColor("#9A98B0")
    private val colAccent = Color.parseColor("#C9B6FF")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        stations = RadioStations.presets(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colBg)
            setPadding(dp(18), dp(18), dp(18), dp(12))
        }
        val title = TextView(this).apply {
            text = getString(R.string.radio_app_name)
            setTextColor(colText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            setTypeface(typeface, Typeface.BOLD)
        }
        val subtitle = TextView(this).apply {
            text = getString(R.string.radio_subtitle)
            setTextColor(colDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, 0, 0, dp(10))
        }
        root.addView(title)
        root.addView(subtitle)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(scroll)

        if (stations.isEmpty()) {
            val empty = TextView(this).apply {
                text = getString(R.string.radio_no_stations)
                setTextColor(colDim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding(dp(4), dp(12), dp(4), dp(12))
            }
            list.addView(empty)
        }
        for (st in stations) list.addView(buildRow(st))

        status = TextView(this).apply {
            setTextColor(colDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(2), dp(10), dp(2), dp(6))
            minHeight = dp(20)
        }
        root.addView(status)

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        toggleBtn = makeButton(getString(R.string.radio_play), colAccent, Color.parseColor("#1B1530"))
        toggleBtn.setOnClickListener {
            val s = RadioPlaybackService.state
            if (s == RadioPlayer.State.PLAYING || s == RadioPlayer.State.CONNECTING)
                RadioPlaybackService.send(this, RadioPlaybackService.ACTION_TOGGLE)
            else
                RadioPlaybackService.send(this, RadioPlaybackService.ACTION_TOGGLE)
        }
        val stopBtn = makeButton(getString(R.string.radio_stop), Color.parseColor("#2A2A3A"), colText)
        stopBtn.setOnClickListener { RadioPlaybackService.send(this, RadioPlaybackService.ACTION_STOP) }
        bar.addView(toggleBtn, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) })
        bar.addView(stopBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(bar)

        setContentView(root)
        window.statusBarColor = colBg
        window.navigationBarColor = colBg
    }

    private fun makeButton(label: String, bg: Int, fg: Int): Button = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(fg)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        backgroundTintList = ColorStateList.valueOf(bg)
        minHeight = dp(48)
        minWidth = dp(48)
        stateListAnimator = null
    }

    private fun buildRow(st: RadioStation): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(14), dp(11), dp(14), dp(11))
            minimumHeight = dp(56)
            contentDescription = st.name
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) }
        }
        val name = TextView(this).apply {
            text = st.name
            setTextColor(colText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }
        val sub = TextView(this).apply {
            text = st.subtitle
            setTextColor(colDim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(2), 0, 0)
        }
        card.addView(name)
        card.addView(sub)
        card.setOnClickListener { RadioPlaybackService.send(this, RadioPlaybackService.ACTION_PLAY, st.id) }
        rows[st.id] = name to sub
        return card
    }

    private fun refreshUi() {
        val s = RadioPlaybackService.state
        val cur = RadioPlaybackService.currentStationId
        for ((id, pair) in rows) {
            val active = id == cur
            if (activeMap[id] != active) {
                activeMap[id] = active
                pair.first.setTextColor(if (active) colAccent else colText)
                pair.first.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                val parent = pair.first.parent as? LinearLayout
                val bg = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(if (active) colCardActive else colCard)
                    if (active) setStroke(dp(1), colAccent)
                }
                parent?.background = bg
            }
            val base = pair.second.text.toString().removePrefix("▶ ")
            val subText = if (active && (s == RadioPlayer.State.PLAYING || s == RadioPlayer.State.CONNECTING)) "▶ $base" else base
            if (pair.second.text.toString() != subText) pair.second.text = subText
        }
        val stateStr = when (s) {
            RadioPlayer.State.CONNECTING -> getString(R.string.radio_state_connecting)
            RadioPlayer.State.PLAYING -> getString(R.string.radio_state_playing)
            RadioPlayer.State.PAUSED -> getString(R.string.radio_state_paused)
            RadioPlayer.State.ERROR -> getString(R.string.radio_state_error)
            RadioPlayer.State.STOPPED -> getString(R.string.radio_state_stopped)
            RadioPlayer.State.IDLE -> getString(R.string.radio_state_idle)
        }
        val name = RadioPlaybackService.nowPlayingName
        val statusStr = if (name.isNotEmpty()) "$name — $stateStr" else stateStr
        if (status.text.toString() != statusStr) status.text = statusStr
        val toggleStr = if (s == RadioPlayer.State.PLAYING || s == RadioPlayer.State.CONNECTING)
            getString(R.string.radio_pause) else getString(R.string.radio_play)
        if (toggleBtn.text.toString() != toggleStr) toggleBtn.text = toggleStr
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }
}
