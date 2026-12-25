/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray

/**
 * 0.3.1 «Права сайтов»: все сайты обычной сессии, у каждого — четыре разрешения
 * (камера, геолокация, микрофон, уведомления) с текущим состоянием. Решение меняется
 * шторкой LucentDialogs, отдельное право можно отозвать, все — сбросить подтверждением.
 *
 * Список и изменения идут через движок (PermissionManager обычной сессии), поэтому
 * экран не зависит от того, какая вкладка активна и открыта ли приватная.
 */
class SitePermissionsActivity : Activity() {
    private lateinit var listContainer: LinearLayout
    private lateinit var searchInput: EditText

    private var sites: List<SiteAccess> = emptyList()
    private var pendingGrant: PendingGrant? = null

    private val palette by lazy { ThemeHelper.palette(this) }

    private data class SiteAccess(val origin: String, val states: Map<String, String>)
    private data class PendingGrant(val origin: String, val name: String)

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

        searchInput = buildSearchField()
        root.addView(
            searchInput,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(16), dp(2), dp(16), dp(6))
            },
        )

        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(28))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(listContainer, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        sites = loadSites()
        renderList()
    }

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(16), dp(8))
            setBackgroundColor(palette.bg)
        }
        val back = ImageView(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            setColorFilter(palette.text)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            alpha = 0.9f
            contentDescription = getString(R.string.site_permissions_back)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { finish() }
        }
        bar.addView(back)
        bar.addView(
            TextView(this).apply {
                text = getString(R.string.site_permissions_title)
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            },
        )
        return bar
    }

    private fun buildSearchField(): EditText = EditText(this).apply {
        hint = getString(R.string.site_permissions_search_hint)
        setHintTextColor(palette.dim)
        setTextColor(palette.text)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(palette.sheet)
            setStroke(dp(1), palette.line)
        }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        contentDescription = getString(R.string.site_permissions_search_hint)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                renderList()
            }
        })
        setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                true
            } else {
                false
            }
        }
    }

    private fun hideKeyboard() {
        val manager = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        manager.hideSoftInputFromWindow(searchInput.windowToken, 0)
        searchInput.clearFocus()
    }

    // Результат системного запроса разрешения (requestPermissions): только после него
    // можно записывать сайту Allow, иначе движок выдаст доступ, а система его отберёт.
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_SYSTEM_PERMISSION)
            return
        val pending = pendingGrant ?: return
        pendingGrant = null
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (granted) {
            applyDecision(pending.origin, pending.name, WebViewImplementation.SITE_PERMISSION_ALLOW)
        } else {
            Toast.makeText(this, getString(R.string.site_permissions_os_permission_denied), Toast.LENGTH_LONG).show()
            reloadSites()
        }
    }

    // Движок отдаёт плоский список {origin, name, state}; собираем по сайту, чтобы
    // у каждого сайта всегда было ровно четыре строки в постоянном порядке.
    private fun loadSites(): List<SiteAccess> {
        val grouped = LinkedHashMap<String, MutableMap<String, String>>()
        try {
            val array = JSONArray(WebViewImplementation.allSitePermissionsJson())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val origin = item.optString("origin")
                val name = item.optString("name")
                if (origin.isEmpty() || name.isEmpty())
                    continue
                val states = grouped.getOrPut(origin) { LinkedHashMap() }
                states[name] = item.optString("state", STATE_ASK)
            }
        } catch (_: Throwable) {
        }
        return grouped.map { (origin, states) ->
            SiteAccess(origin, PERMISSION_NAMES.associateWith { states[it] ?: STATE_ASK })
        }
    }

    private fun reloadSites() {
        sites = loadSites()
        renderList()
    }

    private fun renderList() {
        if (!::listContainer.isInitialized)
            return
        listContainer.removeAllViews()

        if (sites.isEmpty()) {
            listContainer.addView(
                buildEmptyState(
                    getString(R.string.site_permissions_empty),
                    getString(R.string.site_permissions_empty_body),
                    R.drawable.ic_permissions,
                ),
            )
            return
        }

        val query = searchInput.text?.toString()?.trim()?.lowercase().orEmpty()
        val visible = if (query.isEmpty()) sites else sites.filter { it.origin.lowercase().contains(query) }
        if (visible.isEmpty()) {
            listContainer.addView(
                buildEmptyState(
                    getString(R.string.site_permissions_search_empty),
                    getString(R.string.site_permissions_search_empty_body),
                    R.drawable.ic_search,
                ),
            )
        } else {
            visible.forEach { site -> listContainer.addView(buildSiteCard(site)) }
        }
        listContainer.addView(buildResetAllRow())
    }

    private fun buildEmptyState(title: String, body: String, iconRes: Int): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(64), dp(24), dp(24))
            addView(
                ImageView(this@SitePermissionsActivity).apply {
                    setImageResource(iconRes)
                    setColorFilter(palette.dim)
                    alpha = 0.7f
                },
                LinearLayout.LayoutParams(dp(40), dp(40)),
            )
            addView(
                TextView(this@SitePermissionsActivity).apply {
                    text = title
                    setTextColor(palette.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(14), 0, 0)
                },
            )
            addView(
                TextView(this@SitePermissionsActivity).apply {
                    text = body
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, 0)
                    setLineSpacing(0f, 1.15f)
                },
            )
        }

    private fun buildSiteCard(site: SiteAccess): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            setPadding(dp(14), dp(6), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        card.addView(
            TextView(this).apply {
                text = site.origin
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(2), dp(12), dp(2), dp(6))
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
        )
        PERMISSION_NAMES.forEachIndexed { index, name ->
            val state = site.states[name] ?: STATE_ASK
            card.addView(buildPermissionRow(site.origin, name, state))
            if (index < PERMISSION_NAMES.lastIndex) {
                card.addView(
                    View(this).apply { setBackgroundColor(palette.line) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                        setMargins(dp(2), 0, dp(2), 0)
                    },
                )
            }
        }
        return card
    }

    private fun buildPermissionRow(origin: String, name: String, state: String): LinearLayout {
        val label = permissionLabel(name)
        val current = stateLabel(state)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(11), dp(2), dp(11))
            isClickable = true
            isFocusable = true
            contentDescription = "$label: $current"
            setOnClickListener { showPermissionChooser(origin, name, state) }
        }
        row.addView(
            ImageView(this).apply {
                setImageResource(permissionIconFor(name))
                setColorFilter(if (state == STATE_ALLOW || state == STATE_ONCE) palette.accent else palette.dim)
                alpha = 0.9f
            },
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(12) },
        )
        row.addView(
            TextView(this).apply {
                text = label
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        row.addView(
            TextView(this).apply {
                text = current
                setTextColor(stateColor(state))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(Typeface.DEFAULT, if (state == STATE_ALLOW || state == STATE_BLOCK) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.END
                setPadding(dp(8), 0, 0, 0)
            },
        )
        row.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron_right)
                setColorFilter(palette.dim)
                scaleType = ImageView.ScaleType.FIT_CENTER
            },
            LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(6) },
        )
        return row
    }

    private fun buildResetAllRow(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(palette.sheet)
                setStroke(dp(1), palette.line)
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.site_permissions_reset_all)
            setOnClickListener { confirmResetAll() }
            addView(
                TextView(this@SitePermissionsActivity).apply {
                    text = getString(R.string.site_permissions_reset_all)
                    setTextColor(palette.accent)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                },
            )
            addView(
                TextView(this@SitePermissionsActivity).apply {
                    text = getString(R.string.site_permissions_reset_all_sub)
                    setTextColor(palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(0, dp(4), 0, 0)
                },
            )
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
                bottomMargin = dp(10)
            }
        }

    private fun showPermissionChooser(origin: String, name: String, state: String) {
        val label = permissionLabel(name)
        val current = stateLabel(state)
        val body = buildString {
            append(label)
            append(": ")
            append(current)
            if (state == STATE_EMBARGO) {
                append('\n')
                append(getString(R.string.site_permissions_embargo_hint))
            }
        }
        val items = ArrayList<LucentDialogs.Item>()
        items.add(LucentDialogs.Item(getString(R.string.perm_ask), iconRes = R.drawable.ic_help, checked = state == STATE_ASK))
        items.add(
            LucentDialogs.Item(
                getString(R.string.perm_allow),
                subtitle = if (state == STATE_ONCE) getString(R.string.site_permissions_allow_permanent) else null,
                iconRes = R.drawable.ic_check_circle,
                checked = state == STATE_ALLOW,
            ),
        )
        items.add(LucentDialogs.Item(getString(R.string.perm_block), iconRes = R.drawable.ic_block, checked = state == STATE_BLOCK))
        val revokeIndex = if (state != STATE_ASK) items.size else -1
        if (revokeIndex >= 0)
            items.add(LucentDialogs.Item(getString(R.string.site_permissions_revoke), iconRes = R.drawable.ic_delete, accent = true))
        val cancelIndex = items.size
        items.add(LucentDialogs.Item(getString(R.string.action_cancel), iconRes = R.drawable.ic_close))

        LucentDialogs.sheet(this, origin, items, body = body) { index ->
            when (index) {
                0 -> applyDecision(origin, name, WebViewImplementation.SITE_PERMISSION_ASK)
                1 -> requestAllow(origin, name)
                2 -> applyDecision(origin, name, WebViewImplementation.SITE_PERMISSION_BLOCK)
                revokeIndex -> if (applyDecision(origin, name, WebViewImplementation.SITE_PERMISSION_ASK)) {
                    Toast.makeText(this, getString(R.string.site_permissions_revoked), Toast.LENGTH_SHORT).show()
                }
                cancelIndex -> Unit
            }
        }
    }

    // Allow для геолокации и уведомлений (и на всякий случай камеры/микрофона) сначала
    // спрашивает системное runtime-разрешение Android: без него движок выдаст доступ,
    // но сайт всё равно получит отказ от системы.
    private fun requestAllow(origin: String, name: String) {
        val systemPermission = systemPermissionFor(name)
        if (systemPermission == null ||
            checkSelfPermission(systemPermission) == PackageManager.PERMISSION_GRANTED
        ) {
            applyDecision(origin, name, WebViewImplementation.SITE_PERMISSION_ALLOW)
            return
        }
        pendingGrant = PendingGrant(origin, name)
        requestPermissions(arrayOf(systemPermission), REQUEST_SYSTEM_PERMISSION)
    }

    private fun systemPermissionFor(name: String): String? = when (name) {
        "geolocation" -> Manifest.permission.ACCESS_FINE_LOCATION
        "microphone" -> Manifest.permission.RECORD_AUDIO
        "camera" -> Manifest.permission.CAMERA
        "notifications" -> if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
        else -> null
    }

    private fun applyDecision(origin: String, name: String, decision: Int): Boolean {
        val ok = try {
            WebViewImplementation.setSitePermission(origin, name, decision)
        } catch (_: Throwable) {
            false
        }
        if (!ok) {
            Toast.makeText(this, getString(R.string.site_permissions_update_failed), Toast.LENGTH_SHORT).show()
            reloadSites()
            return false
        }
        // Движок держит «система запретила геолокацию», пока мы не сообщим об изменении.
        if (name == "geolocation")
            LocationBridge.notifyAuthorizationChanged()
        reloadSites()
        return true
    }

    private fun confirmResetAll() {
        if (sites.isEmpty())
            return
        LucentDialogs.confirm(
            this,
            getString(R.string.site_permissions_reset_all_confirm),
            getString(R.string.site_permissions_reset_all_body),
            getString(R.string.site_permissions_reset),
        ) {
            val ok = try {
                WebViewImplementation.resetAllSitePermissions()
            } catch (_: Throwable) {
                false
            }
            if (ok) {
                LocationBridge.notifyAuthorizationChanged()
                Toast.makeText(this, getString(R.string.site_permissions_reset_done), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, getString(R.string.site_permissions_update_failed), Toast.LENGTH_SHORT).show()
            }
            reloadSites()
        }
    }

    private fun permissionLabel(name: String): String = when (name) {
        "camera" -> getString(R.string.perm_label_camera)
        "geolocation" -> getString(R.string.perm_label_geolocation)
        "microphone" -> getString(R.string.perm_label_microphone)
        "notifications" -> getString(R.string.perm_label_notifications)
        else -> name
    }

    private fun stateLabel(state: String): String = when (state) {
        STATE_ALLOW -> getString(R.string.site_permissions_state_allow)
        STATE_ONCE -> getString(R.string.site_permissions_state_once)
        STATE_BLOCK -> getString(R.string.site_permissions_state_block)
        STATE_EMBARGO -> getString(R.string.site_permissions_state_embargo)
        else -> getString(R.string.site_permissions_state_ask)
    }

    private fun stateColor(state: String): Int = when (state) {
        STATE_ALLOW, STATE_ONCE -> palette.accent
        STATE_BLOCK -> palette.text
        else -> palette.dim
    }

    private fun permissionIconFor(name: String): Int = when (name) {
        "geolocation" -> R.drawable.ic_perm_location
        "microphone", "camera" -> R.drawable.ic_perm_mic
        "notifications" -> R.drawable.ic_perm_bell
        else -> R.drawable.ic_perm_location
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        init {
            // Обычно библиотека уже загружена браузером в этом же процессе. Если процесс
            // пересоздан сразу на этом экране, грузим её до обращения к WebViewImplementation.
            try {
                System.loadLibrary("Ladybird")
            } catch (_: Throwable) {
            }
        }

        const val STATE_ASK = "ask"
        const val STATE_ALLOW = "allow"
        const val STATE_ONCE = "once"
        const val STATE_BLOCK = "block"
        const val STATE_EMBARGO = "embargo"
        const val REQUEST_SYSTEM_PERMISSION = 4101
        val PERMISSION_NAMES = listOf("camera", "geolocation", "microphone", "notifications")
    }
}
